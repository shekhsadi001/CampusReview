package com.campusreview;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Evaluation forms, their questions, publishing and personal-link invitations. */
public final class FormManager {
    private FormManager() { }

    public static final List<String> TYPES = Arrays.asList(
            "SHORT_TEXT", "LONG_TEXT", "YES_NO", "MULTIPLE_CHOICE", "RADIO", "CHECKBOX", "RATING");

    public static String typeLabel(String t) {
        switch (t) {
            case "SHORT_TEXT": return "Short Text";
            case "LONG_TEXT": return "Long Text";
            case "YES_NO": return "Yes / No";
            case "MULTIPLE_CHOICE": return "Multiple Choice (dropdown)";
            case "RADIO": return "Radio";
            case "CHECKBOX": return "Checkbox";
            case "RATING": return "Rating (1-5)";
            default: return t;
        }
    }

    // ============================================================ reading
    /** DRAFT, SCHEDULED (published, not open yet), ACTIVE or EXPIRED. */
    public static String state(Map<String, Object> f) {
        String status = Database.s(f, "status");
        if (status.equals("DRAFT")) return "DRAFT";
        String now = Utils.now();
        if (status.equals("EXPIRED") || Database.s(f, "deadline").compareTo(now) <= 0) return "EXPIRED";
        if (Database.s(f, "opens_at").compareTo(now) > 0) return "SCHEDULED";
        return "ACTIVE";
    }

    public static List<Map<String, Object>> listForms() {
        List<Map<String, Object>> rows = Database.query("SELECT f.*, "
                + "(SELECT COUNT(*) FROM questions q WHERE q.form_id = f.id) AS q_count, "
                + "(SELECT COUNT(*) FROM form_teachers t WHERE t.form_id = f.id) AS t_count, "
                + "(SELECT COUNT(*) FROM form_batches b WHERE b.form_id = f.id) AS b_count, "
                + "(SELECT COUNT(*) FROM participation p WHERE p.form_id = f.id) AS submitted "
                + "FROM forms f ORDER BY f.id DESC");
        for (Map<String, Object> r : rows) r.put("state", state(r));
        return rows;
    }

    /** One form with its teachers, batches and questions. Null if not found. */
    public static Map<String, Object> get(long id) {
        Map<String, Object> f = Database.one("SELECT * FROM forms WHERE id = ?", id);
        if (f == null) return null;
        f.put("state", state(f));
        f.put("teachers", Database.query("SELECT t.id, t.name, t.designation, t.department FROM form_teachers ft "
                + "JOIN teachers t ON t.id = ft.teacher_id WHERE ft.form_id = ? ORDER BY t.name", id));
        f.put("batches", Database.query("SELECT b.id, b.name FROM form_batches fb "
                + "JOIN batches b ON b.id = fb.batch_id WHERE fb.form_id = ? ORDER BY b.name", id));
        f.put("questions", questions(id));
        return f;
    }

    public static List<Map<String, Object>> questions(long formId) {
        List<Map<String, Object>> qs = Database.query("SELECT * FROM questions WHERE form_id = ? ORDER BY position, id", formId);
        for (Map<String, Object> q : qs) {
            List<String> opts = new ArrayList<>();
            for (Object o : JsonUtil.parseList(Database.s(q, "options"))) opts.add(String.valueOf(o));
            q.put("optionList", opts);
        }
        return qs;
    }

    // ============================================================ create / update / delete
    private static String[] checkBasics(String title, String description, String opensAt, String deadline) {
        title = Utils.clean(title, 150);
        description = Utils.clean(description, 1000);
        if (title.length() < 3) throw new Utils.UserError("Form title is required (at least 3 characters).");
        String o = Utils.parseDateTime(opensAt);
        String d = Utils.parseDateTime(deadline);
        if (d.compareTo(o) <= 0) throw new Utils.UserError("The deadline must be after the opening date.");
        return new String[]{title, description, o, d};
    }

    public static long create(String title, String description, String opensAt, String deadline, boolean mandatory,
                              List<Long> teacherIds, List<Long> batchIds, long createdBy) {
        String[] v = checkBasics(title, description, opensAt, deadline);
        if (v[3].compareTo(Utils.now()) <= 0) throw new Utils.UserError("The deadline must be in the future.");
        long id = Database.insert("INSERT INTO forms(title, description, opens_at, deadline, mandatory, status, created_by, created_at) "
                + "VALUES(?,?,?,?,?, 'DRAFT', ?, ?)", v[0], v[1], v[2], v[3], mandatory, createdBy, Utils.now());
        try {
            setAssignments(id, teacherIds, batchIds);
        } catch (RuntimeException e) {
            Database.exec("DELETE FROM forms WHERE id=?", id);
            throw e;
        }
        return id;
    }

    private static void setAssignments(long formId, List<Long> teacherIds, List<Long> batchIds) {
        Set<Long> teachers = new LinkedHashSet<>(teacherIds == null ? new ArrayList<Long>() : teacherIds);
        Set<Long> batches = new LinkedHashSet<>(batchIds == null ? new ArrayList<Long>() : batchIds);
        if (teachers.isEmpty()) throw new Utils.UserError("Select at least one teacher.");
        if (batches.isEmpty()) throw new Utils.UserError("Select at least one batch.");
        int okT = Database.query("SELECT id FROM teachers WHERE active=1 AND id IN " + Database.inList(teachers)).size();
        int okB = Database.query("SELECT id FROM batches WHERE active=1 AND id IN " + Database.inList(batches)).size();
        if (okT != teachers.size()) throw new Utils.UserError("One of the selected teachers is not available (inactive or missing).");
        if (okB != batches.size()) throw new Utils.UserError("One of the selected batches is not available (inactive or missing).");
        Database.Tx tx = Database.tx();
        tx.add("DELETE FROM form_teachers WHERE form_id=?", formId);
        tx.add("DELETE FROM form_batches WHERE form_id=?", formId);
        for (Long t : teachers) tx.add("INSERT INTO form_teachers(form_id, teacher_id) VALUES(?,?)", formId, t);
        for (Long b : batches) tx.add("INSERT INTO form_batches(form_id, batch_id) VALUES(?,?)", formId, b);
        tx.commit();
    }

    /**
     * Draft forms can change everything. Published or expired forms can only change
     * title, description, deadline and the mandatory flag (so students' answers stay meaningful).
     */
    public static void update(long id, String title, String description, String opensAt, String deadline, boolean mandatory,
                              List<Long> teacherIds, List<Long> batchIds) {
        Map<String, Object> f = Database.one("SELECT * FROM forms WHERE id=?", id);
        if (f == null) throw new Utils.UserError("Form not found.");
        boolean draft = Database.s(f, "status").equals("DRAFT");
        String[] v = checkBasics(title, description, draft ? opensAt : Database.s(f, "opens_at"), deadline);
        if (!draft && v[3].compareTo(Database.s(f, "opens_at")) <= 0) throw new Utils.UserError("The deadline must be after the opening date.");
        if (draft) {
            setAssignments(id, teacherIds, batchIds);
            Database.exec("UPDATE forms SET title=?, description=?, opens_at=?, deadline=?, mandatory=? WHERE id=?",
                    v[0], v[1], v[2], v[3], mandatory, id);
            return;
        }
        Database.exec("UPDATE forms SET title=?, description=?, deadline=?, mandatory=? WHERE id=?", v[0], v[1], v[3], mandatory, id);
        if (v[3].compareTo(Utils.now()) > 0) {
            // deadline moved into the future: links follow it, an expired form re-opens
            Database.exec("UPDATE personal_links SET expires_at=? WHERE form_id=? AND revoked=0", v[3], id);
            if (state(f).equals("EXPIRED")) {
                Database.exec("UPDATE forms SET status='PUBLISHED', expiry_notified=0 WHERE id=?", id);
                afterReopen(id);
            }
        }
    }

    /**
     * Head action: re-open an EXPIRED form with a new deadline. Students who have not submitted get a
     * fresh personal link by email; students who already submitted are not contacted. Reminders restart.
     */
    public static void reopen(long id, String newDeadline) {
        Map<String, Object> f = Database.one("SELECT * FROM forms WHERE id=?", id);
        if (f == null) throw new Utils.UserError("Form not found.");
        if (!state(f).equals("EXPIRED")) throw new Utils.UserError("Only an expired form can be re-opened.");
        String d = Utils.parseDateTime(newDeadline);
        if (d.compareTo(Utils.now()) <= 0) throw new Utils.UserError("The new deadline must be in the future.");
        if (d.compareTo(Database.s(f, "opens_at")) <= 0) throw new Utils.UserError("The deadline must be after the opening date.");
        Database.exec("UPDATE forms SET deadline=?, status='PUBLISHED', expiry_notified=0 WHERE id=?", d, id);
        Database.exec("UPDATE personal_links SET expires_at=? WHERE form_id=? AND revoked=0", d, id);
        afterReopen(id);
    }

    private static void afterReopen(long id) {
        // reminders (3 days / 1 day) must be allowed again for the new deadline
        Database.exec("DELETE FROM reminder_log WHERE form_id=?", id);
        Scheduler.async(() -> notifyReopened(id));
    }

    private static void notifyReopened(long id) {
        synchronized (INVITE_LOCK) {
            Map<String, Object> f = Database.one("SELECT * FROM forms WHERE id=?", id);
            if (f == null || !Database.s(f, "status").equals("PUBLISHED")) return;
            List<Map<String, Object>> pending = Database.query(
                    "SELECT u.student_id, u.full_name, u.email FROM users u WHERE u.role='STUDENT' AND u.status='ACTIVE' "
                            + "AND u.batch_id IN (SELECT batch_id FROM form_batches WHERE form_id=?) "
                            + "AND NOT EXISTS (SELECT 1 FROM participation p WHERE p.student_id=u.student_id AND p.form_id=?)", id, id);
            for (Map<String, Object> s : pending) {
                String sid = Database.s(s, "student_id");
                Auth.revokeLinks(sid, id);
                sendInviteTo(f, sid, Database.s(s, "full_name"), Database.s(s, "email"), true);
            }
        }
    }

    public static void delete(long id) {
        // foreign keys remove questions, links, participation and anonymous responses of this form
        Database.exec("DELETE FROM forms WHERE id=?", id);
    }

    // ============================================================ questions (draft forms only)
    private static void requireDraft(long formId) {
        Map<String, Object> f = Database.one("SELECT status FROM forms WHERE id=?", formId);
        if (f == null) throw new Utils.UserError("Form not found.");
        if (!Database.s(f, "status").equals("DRAFT"))
            throw new Utils.UserError("Questions can only be changed while the form is a draft.");
    }

    private static String checkedOptions(String type, String optionsText) {
        if (!TYPES.contains(type)) throw new Utils.UserError("Unknown question type.");
        boolean needs = type.equals("MULTIPLE_CHOICE") || type.equals("RADIO") || type.equals("CHECKBOX");
        if (type.equals("YES_NO")) return JsonUtil.toJson(Arrays.asList("Yes", "No"));
        if (!needs) return "[]";
        List<String> opts = new ArrayList<>();
        for (String line : (optionsText == null ? "" : optionsText).split("\\r?\\n")) {
            String o = Utils.clean(line, 100);
            if (!o.isEmpty() && !opts.contains(o)) opts.add(o);
        }
        if (opts.size() < 2) throw new Utils.UserError("Enter at least two different options (one per line).");
        if (opts.size() > 12) throw new Utils.UserError("Use at most 12 options.");
        return JsonUtil.toJson(opts);
    }

    public static long addQuestion(long formId, String type, String text, String optionsText, boolean required) {
        requireDraft(formId);
        text = Utils.clean(text, 300);
        if (text.length() < 3) throw new Utils.UserError("Question text is required.");
        String options = checkedOptions(type, optionsText);
        Map<String, Object> m = Database.one("SELECT COALESCE(MAX(position), 0) AS p FROM questions WHERE form_id=?", formId);
        return Database.insert("INSERT INTO questions(form_id, position, qtype, qtext, options, required) VALUES(?,?,?,?,?,?)",
                formId, Database.l(m, "p") + 1, type, text, options, required);
    }

    public static void updateQuestion(long qid, String type, String text, String optionsText, boolean required) {
        Map<String, Object> q = Database.one("SELECT form_id FROM questions WHERE id=?", qid);
        if (q == null) throw new Utils.UserError("Question not found.");
        requireDraft(Database.l(q, "form_id"));
        text = Utils.clean(text, 300);
        if (text.length() < 3) throw new Utils.UserError("Question text is required.");
        Database.exec("UPDATE questions SET qtype=?, qtext=?, options=?, required=? WHERE id=?",
                type, text, checkedOptions(type, optionsText), required, qid);
    }

    public static void deleteQuestion(long qid) {
        Map<String, Object> q = Database.one("SELECT form_id FROM questions WHERE id=?", qid);
        if (q == null) return;
        long formId = Database.l(q, "form_id");
        requireDraft(formId);
        Database.exec("DELETE FROM questions WHERE id=?", qid);
        renumber(formId);
    }

    /** direction -1 = up, +1 = down. */
    public static void moveQuestion(long qid, int direction) {
        Map<String, Object> q = Database.one("SELECT form_id FROM questions WHERE id=?", qid);
        if (q == null) return;
        long formId = Database.l(q, "form_id");
        requireDraft(formId);
        renumber(formId);
        List<Map<String, Object>> qs = Database.query("SELECT id, position FROM questions WHERE form_id=? ORDER BY position", formId);
        for (int i = 0; i < qs.size(); i++) {
            if (Database.l(qs.get(i), "id") != qid) continue;
            int j = i + (direction < 0 ? -1 : 1);
            if (j < 0 || j >= qs.size()) return;
            Database.tx()
                    .add("UPDATE questions SET position=? WHERE id=?", Database.l(qs.get(j), "position"), qid)
                    .add("UPDATE questions SET position=? WHERE id=?", Database.l(qs.get(i), "position"), Database.l(qs.get(j), "id"))
                    .commit();
            return;
        }
    }

    private static void renumber(long formId) {
        List<Map<String, Object>> qs = Database.query("SELECT id FROM questions WHERE form_id=? ORDER BY position, id", formId);
        Database.Tx tx = Database.tx();
        int pos = 1;
        for (Map<String, Object> q : qs) tx.add("UPDATE questions SET position=? WHERE id=?", pos++, Database.l(q, "id"));
        tx.commit();
    }

    // ============================================================ publishing and invitations
    /** Publish a draft: the form becomes visible to students and invitations go out in the background. */
    public static void publish(long formId) {
        Map<String, Object> f = get(formId);
        if (f == null) throw new Utils.UserError("Form not found.");
        if (!Database.s(f, "status").equals("DRAFT")) throw new Utils.UserError("This form is already published.");
        if (((List<?>) f.get("questions")).isEmpty()) throw new Utils.UserError("Add at least one question before publishing.");
        if (((List<?>) f.get("teachers")).isEmpty()) throw new Utils.UserError("Select at least one teacher before publishing.");
        if (((List<?>) f.get("batches")).isEmpty()) throw new Utils.UserError("Select at least one batch before publishing.");
        if (Database.s(f, "deadline").compareTo(Utils.now()) <= 0) throw new Utils.UserError("The deadline has already passed. Edit the form first.");
        Database.exec("UPDATE forms SET status='PUBLISHED', published_at=? WHERE id=? AND status='DRAFT'", Utils.now(), formId);
        Scheduler.async(() -> sendInvites(formId));
    }

    private static final Object INVITE_LOCK = new Object();

    /**
     * Sends a personal link to every registered student in the assigned batches who has not been
     * invited yet (and has not submitted). Safe to call again: nobody gets two invitations.
     */
    public static int sendInvites(long formId) {
        synchronized (INVITE_LOCK) {
            Map<String, Object> f = Database.one("SELECT * FROM forms WHERE id=?", formId);
            if (f == null || !Database.s(f, "status").equals("PUBLISHED")) return 0;
            if (Database.s(f, "deadline").compareTo(Utils.now()) <= 0) return 0;
            List<Map<String, Object>> students = Database.query(
                    "SELECT u.student_id, u.full_name, u.email FROM users u WHERE u.role='STUDENT' AND u.status='ACTIVE' "
                            + "AND u.batch_id IN (SELECT batch_id FROM form_batches WHERE form_id=?) "
                            + "AND NOT EXISTS (SELECT 1 FROM personal_links l WHERE l.student_id=u.student_id AND l.form_id=?) "
                            + "AND NOT EXISTS (SELECT 1 FROM participation p WHERE p.student_id=u.student_id AND p.form_id=?)",
                    formId, formId, formId);
            int n = 0;
            for (Map<String, Object> s : students) {
                sendInviteTo(f, Database.s(s, "student_id"), Database.s(s, "full_name"), Database.s(s, "email"));
                n++;
            }
            return n;
        }
    }

    private static void sendInviteTo(Map<String, Object> form, String studentId, String name, String email) {
        sendInviteTo(form, studentId, name, email, false);
    }

    private static void sendInviteTo(Map<String, Object> form, String studentId, String name, String email, boolean reopened) {
        String raw = Auth.createPersonalLink(studentId, Database.l(form, "id"), Database.s(form, "deadline"));
        String link = App.baseUrl() + "/login.html?t=" + raw;
        EmailService.send(email, (reopened ? "CampusReview: evaluation re-opened - " : "CampusReview: teacher evaluation ") + "\"" + Database.s(form, "title") + "\"",
                "Hello " + name + ",\n\n"
                        + (reopened ? "The teacher evaluation \"" + Database.s(form, "title") + "\" has been re-opened with a new deadline. You have not submitted it yet.\n"
                                : "You are invited to complete the anonymous teacher evaluation \"" + Database.s(form, "title") + "\".\n")
                        + (Database.b(form, "mandatory") ? "This evaluation is mandatory.\n" : "This evaluation is optional.\n")
                        + "Deadline: " + Database.s(form, "deadline") + "\n\n"
                        + "Your personal link (it only opens the login page - you still need your password):\n"
                        + link + "\n\n"
                        + "Do not forward this link. Your answers are stored without your name.\n", "INVITE");
    }

    /** Head action: revoke old links of one student and send a fresh one. */
    public static void regenerateLink(long formId, String studentId) {
        Map<String, Object> f = Database.one("SELECT * FROM forms WHERE id=?", formId);
        if (f == null || !Database.s(f, "status").equals("PUBLISHED")) throw new Utils.UserError("The form is not open.");
        Map<String, Object> s = Database.one("SELECT student_id, full_name, email FROM users WHERE student_id=? AND status='ACTIVE' "
                + "AND batch_id IN (SELECT batch_id FROM form_batches WHERE form_id=?)", studentId, formId);
        if (s == null) throw new Utils.UserError("Student not found in the assigned batches.");
        if (Database.one("SELECT 1 AS x FROM participation WHERE student_id=? AND form_id=?", studentId, formId) != null)
            throw new Utils.UserError("This student has already submitted.");
        Auth.revokeLinks(studentId, formId);
        sendInviteTo(f, studentId, Database.s(s, "full_name"), Database.s(s, "email"));
    }

    public static void revokeStudentLinks(long formId, String studentId) {
        Auth.revokeLinks(studentId, formId);
    }
}
