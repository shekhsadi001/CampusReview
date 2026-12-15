package com.campusreview;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Background jobs run by ScheduledExecutorService (every 2 minutes):
 *  1. expire forms whose deadline has passed and tell the Department Head who is still pending
 *  2. send invitations that are still missing (e.g. students who registered after publishing)
 *  3. reminders 3 days and 1 day before the deadline (only to students who have not submitted)
 *  4. retry emails waiting in data/outbox/
 *  5. delete old sessions
 */
public final class Scheduler {
    private Scheduler() { }

    private static ScheduledExecutorService timer;
    private static ExecutorService worker;

    public static synchronized void start() {
        if (timer != null) return;
        timer = Executors.newSingleThreadScheduledExecutor(r -> daemon(r, "campusreview-scheduler"));
        worker = Executors.newSingleThreadExecutor(r -> daemon(r, "campusreview-worker"));
        timer.scheduleWithFixedDelay(Scheduler::safeTick, 15, 120, TimeUnit.SECONDS);
    }

    public static synchronized void stop() {
        if (timer != null) timer.shutdownNow();
        if (worker != null) worker.shutdownNow();
        timer = null;
        worker = null;
    }

    private static Thread daemon(Runnable r, String name) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        return t;
    }

    /** Run something in the background (used to send many invitation emails). */
    public static void async(Runnable job) {
        Runnable safe = () -> {
            try { job.run(); } catch (Throwable e) { System.err.println("CampusReview background job failed: " + e.getClass().getSimpleName()); }
        };
        ExecutorService w = worker;
        if (w == null) safe.run(); else w.submit(safe);
    }

    private static void safeTick() {
        try { tick(); } catch (Throwable e) { System.err.println("CampusReview scheduler error: " + e.getClass().getSimpleName()); }
    }

    /** One round of all jobs (also called directly by the tests). */
    public static void tick() {
        expireForms();
        sendMissingInvites();
        sendReminders();
        EmailService.retryOutbox();
        SessionManager.purgeExpired();
    }

    // ------------------------------------------------------------ 1. expiry
    public static void expireForms() {
        List<Map<String, Object>> due = Database.query("SELECT id FROM forms WHERE status='PUBLISHED' AND deadline <= ?", Utils.now());
        for (Map<String, Object> f : due) {
            Database.exec("UPDATE forms SET status='EXPIRED' WHERE id=?", Database.l(f, "id"));
        }
        // notify once per expired form
        List<Map<String, Object>> toNotify = Database.query("SELECT id FROM forms WHERE status='EXPIRED' AND expiry_notified=0");
        for (Map<String, Object> f : toNotify) {
            long id = Database.l(f, "id");
            if (Database.exec("UPDATE forms SET expiry_notified=1 WHERE id=? AND expiry_notified=0", id) == 1) notifyHeads(id);
        }
    }

    @SuppressWarnings("unchecked")
    private static void notifyHeads(long formId) {
        Map<String, Object> form = Database.one("SELECT title, deadline FROM forms WHERE id=?", formId);
        if (form == null) return;
        Map<String, Object> p = AnalyticsManager.participation(formId);
        StringBuilder sb = new StringBuilder();
        sb.append("The evaluation form \"").append(Database.s(form, "title")).append("\" closed at ")
                .append(Database.s(form, "deadline")).append(".\n\n")
                .append("Assigned students: ").append(p.get("assigned")).append('\n')
                .append("Submitted: ").append(p.get("submitted")).append('\n')
                .append("Pending: ").append(p.get("pending")).append('\n')
                .append("Participation: ").append(p.get("percent")).append("%\n\n");
        List<String> pending = AnalyticsManager.pendingStudentIds(formId);
        sb.append("Students who did not submit (").append(pending.size()).append("):\n");
        sb.append(pending.isEmpty() ? "None - everyone submitted.\n" : String.join(", ", pending) + "\n");
        for (Map<String, Object> h : Database.query("SELECT email FROM users WHERE role='DEPARTMENT_HEAD' AND status='ACTIVE'")) {
            EmailService.send(Database.s(h, "email"), "CampusReview: form closed - " + Database.s(form, "title"), sb.toString(), "EXPIRY");
        }
    }

    // ------------------------------------------------------------ 2. invitations
    public static void sendMissingInvites() {
        for (Map<String, Object> f : Database.query("SELECT id FROM forms WHERE status='PUBLISHED'")) {
            FormManager.sendInvites(Database.l(f, "id"));
        }
    }

    // ------------------------------------------------------------ 3. reminders
    public static void sendReminders() {
        String now = Utils.now();
        for (Map<String, Object> f : Database.query(
                "SELECT id, title, deadline, published_at FROM forms WHERE status='PUBLISHED' AND opens_at <= ? AND deadline > ?", now, now)) {
            long id = Database.l(f, "id");
            java.time.LocalDateTime deadline = Utils.toLocal(Database.s(f, "deadline"));
            java.time.LocalDateTime nowT = Utils.toLocal(now);
            String kind;
            java.time.LocalDateTime boundary;
            if (!nowT.isBefore(deadline.minusDays(1))) { kind = "1D"; boundary = deadline.minusDays(1); }
            else if (!nowT.isBefore(deadline.minusDays(3))) { kind = "3D"; boundary = deadline.minusDays(3); }
            else continue;
            // Only if the form was published before that point (otherwise the invitation itself is the reminder).
            String published = Database.s(f, "published_at");
            if (!published.isEmpty() && Utils.toLocal(published).isAfter(boundary)) continue;

            List<Map<String, Object>> pending = Database.query(
                    "SELECT u.student_id, u.full_name, u.email FROM users u WHERE u.role='STUDENT' AND u.status='ACTIVE' "
                            + "AND u.batch_id IN (SELECT batch_id FROM form_batches WHERE form_id=?) "
                            + "AND NOT EXISTS (SELECT 1 FROM participation p WHERE p.student_id=u.student_id AND p.form_id=?)", id, id);
            for (Map<String, Object> s : pending) {
                // INSERT OR IGNORE returns 1 only the first time => nobody gets the same reminder twice
                int fresh = Database.exec("INSERT OR IGNORE INTO reminder_log(student_id, form_id, kind, sent_at) VALUES(?,?,?,?)",
                        Database.s(s, "student_id"), id, kind, now);
                if (fresh == 0) continue;
                String when = kind.equals("1D") ? "tomorrow" : "in about 3 days";
                EmailService.send(Database.s(s, "email"), "Reminder: evaluation \"" + Database.s(f, "title") + "\" closes " + when,
                        "Hello " + Database.s(s, "full_name") + ",\n\n"
                                + "You have not yet completed the teacher evaluation \"" + Database.s(f, "title") + "\".\n"
                                + "It closes on " + Database.s(f, "deadline") + ".\n\n"
                                + "Use your personal link from the invitation email, or log in here:\n"
                                + App.baseUrl() + "/login.html\n", "REMINDER");
            }
        }
    }
}
