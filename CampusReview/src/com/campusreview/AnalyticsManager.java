package com.campusreview;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Statistics for the Department Head.
 *
 * Two separate worlds, never mixed in one query:
 *   participation(...)  -> who submitted / who is pending
 *   teacherResults(...) -> anonymous answers only (reads the "responses" table, never "participation")
 */
public final class AnalyticsManager {
    private AnalyticsManager() { }

    // ============================================================ overview
    public static Map<String, Object> overview() {
        Map<String, Object> m = new LinkedHashMap<>();
        int total = 0, active = 0, expired = 0, draft = 0, scheduled = 0;
        for (Map<String, Object> f : FormManager.listForms()) {
            total++;
            switch (Database.s(f, "state")) {
                case "ACTIVE": active++; break;
                case "EXPIRED": expired++; break;
                case "DRAFT": draft++; break;
                default: scheduled++;
            }
        }
        m.put("totalForms", total);
        m.put("activeForms", active);
        m.put("expiredForms", expired);
        m.put("draftForms", draft);
        m.put("scheduledForms", scheduled);
        m.put("teachers", Database.l(Database.one("SELECT COUNT(*) AS n FROM teachers WHERE active=1"), "n"));
        m.put("batches", Database.l(Database.one("SELECT COUNT(*) AS n FROM batches WHERE active=1"), "n"));
        m.put("students", Database.l(Database.one("SELECT COUNT(*) AS n FROM users WHERE role='STUDENT' AND status='ACTIVE'"), "n"));
        m.put("approved", Database.l(Database.one("SELECT COUNT(*) AS n FROM approved_students"), "n"));
        m.put("queuedEmails", EmailService.outboxCount());
        return m;
    }

    /** Participation numbers for every published form (for the dashboard chart). */
    public static List<Map<String, Object>> formParticipationSummary() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> f : FormManager.listForms()) {
            if (Database.s(f, "state").equals("DRAFT")) continue;
            Map<String, Object> p = participation(Database.l(f, "id"));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", Database.l(f, "id"));
            row.put("title", Database.s(f, "title"));
            row.put("state", Database.s(f, "state"));
            row.put("deadline", Database.s(f, "deadline"));
            row.put("assigned", p.get("assigned"));
            row.put("submitted", p.get("submitted"));
            row.put("pending", p.get("pending"));
            row.put("percent", p.get("percent"));
            out.add(row);
        }
        return out;
    }

    // ============================================================ participation (who submitted)
    /**
     * Assigned = active students in the assigned batches. The list shows Student ID, name, batch,
     * status and submit time. It says nothing about the answers.
     */
    public static Map<String, Object> participation(long formId) {
        List<Map<String, Object>> students = Database.query(
                "SELECT u.student_id, u.full_name, b.name AS batch, b.id AS batch_id, p.status, p.submitted_at "
                        + "FROM users u JOIN batches b ON b.id = u.batch_id "
                        + "LEFT JOIN participation p ON p.student_id = u.student_id AND p.form_id = ? "
                        + "WHERE u.role='STUDENT' AND u.status='ACTIVE' "
                        + "AND u.batch_id IN (SELECT batch_id FROM form_batches WHERE form_id = ?) "
                        + "ORDER BY b.name, u.student_id", formId, formId);
        int submitted = 0;
        Map<String, int[]> perBatch = new LinkedHashMap<>();
        for (Map<String, Object> s : students) {
            boolean done = !Database.s(s, "submitted_at").isEmpty();
            s.put("state", done ? "SUBMITTED" : "PENDING");
            if (done) submitted++;
            int[] c = perBatch.computeIfAbsent(Database.s(s, "batch"), k -> new int[2]);
            c[0]++;
            if (done) c[1]++;
        }
        List<Map<String, Object>> batches = new ArrayList<>();
        for (Map.Entry<String, int[]> e : perBatch.entrySet()) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("name", e.getKey());
            b.put("assigned", e.getValue()[0]);
            b.put("submitted", e.getValue()[1]);
            b.put("pending", e.getValue()[0] - e.getValue()[1]);
            b.put("percent", percent(e.getValue()[1], e.getValue()[0]));
            batches.add(b);
        }
        Map<String, Object> approvedRow = Database.one(
                "SELECT COUNT(*) AS n FROM approved_students WHERE batch_id IN (SELECT batch_id FROM form_batches WHERE form_id = ?)", formId);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assigned", students.size());
        m.put("submitted", submitted);
        m.put("pending", students.size() - submitted);
        m.put("percent", percent(submitted, students.size()));
        m.put("approvedTotal", Database.l(approvedRow, "n"));
        m.put("batches", batches);
        m.put("students", students);
        return m;
    }

    public static List<String> pendingStudentIds(long formId) {
        List<String> ids = new ArrayList<>();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> students = (List<Map<String, Object>>) participation(formId).get("students");
        for (Map<String, Object> s : students) if (Database.s(s, "state").equals("PENDING")) ids.add(Database.s(s, "student_id"));
        return ids;
    }

    public static int percent(int part, int whole) {
        return whole == 0 ? 0 : (int) Math.round(part * 100.0 / whole);
    }

    /** CSV of the participation list (Student ID, name, batch, status, time). No answers. */
    @SuppressWarnings("unchecked")
    public static String participationCsv(long formId) {
        Map<String, Object> form = FormManager.get(formId);
        StringBuilder sb = new StringBuilder("﻿");
        sb.append("Student ID,Full Name,Batch,Status,Submitted At\r\n");
        for (Map<String, Object> s : (List<Map<String, Object>>) participation(formId).get("students")) {
            sb.append(Utils.csvCell(Database.s(s, "student_id"))).append(',')
                    .append(Utils.csvCell(Database.s(s, "full_name"))).append(',')
                    .append(Utils.csvCell(Database.s(s, "batch"))).append(',')
                    .append(Utils.csvCell(Database.s(s, "state"))).append(',')
                    .append(Utils.csvCell(Database.s(s, "submitted_at"))).append("\r\n");
        }
        return sb.toString();
    }

    // ============================================================ anonymous results
    /**
     * Results per teacher. Reads only the anonymous "responses" table.
     * If a teacher has fewer than CAMPUS_MIN_RESPONSES responses the details are hidden,
     * because with very few answers people could guess who wrote what.
     */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> teacherResults(long formId) {
        Map<String, Object> form = FormManager.get(formId);
        List<Map<String, Object>> out = new ArrayList<>();
        if (form == null) return out;
        List<Map<String, Object>> questions = (List<Map<String, Object>>) form.get("questions");
        int min = Config.minResponses();

        for (Map<String, Object> t : (List<Map<String, Object>>) form.get("teachers")) {
            long teacherId = Database.l(t, "id");
            List<Map<String, Object>> rows = Database.query("SELECT answers FROM responses WHERE form_id=? AND teacher_id=?", formId, teacherId);
            List<Map<String, Object>> parsed = new ArrayList<>();
            for (Map<String, Object> r : rows) parsed.add(JsonUtil.parseMap(Database.s(r, "answers")));

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("teacherId", teacherId);
            res.put("name", Database.s(t, "name"));
            res.put("designation", Database.s(t, "designation"));
            res.put("count", parsed.size());
            res.put("min", min);
            boolean hidden = parsed.size() < min;
            res.put("hidden", hidden);
            res.put("avgRating", null);
            res.put("ratingDist", new int[]{0, 0, 0, 0, 0});
            res.put("questions", new ArrayList<Map<String, Object>>());
            if (hidden || parsed.isEmpty()) { out.add(res); continue; }

            int[] overall = new int[5];
            double sum = 0;
            int nRatings = 0;
            List<Map<String, Object>> qResults = new ArrayList<>();
            for (Map<String, Object> q : questions) {
                String qid = String.valueOf(Database.l(q, "id"));
                String type = Database.s(q, "qtype");
                Map<String, Object> qr = new LinkedHashMap<>();
                qr.put("id", qid);
                qr.put("text", Database.s(q, "qtext"));
                qr.put("type", type);
                int answered = 0;
                if (type.equals("SHORT_TEXT") || type.equals("LONG_TEXT")) {
                    List<String> texts = new ArrayList<>();
                    for (Map<String, Object> a : parsed) {
                        Object v = a.get(qid);
                        if (v != null && !String.valueOf(v).isBlank()) { texts.add(String.valueOf(v)); answered++; }
                    }
                    Collections.shuffle(texts);      // random order: no hint about who wrote first
                    qr.put("texts", texts);
                } else if (type.equals("RATING")) {
                    int[] dist = new int[5];
                    double qsum = 0;
                    for (Map<String, Object> a : parsed) {
                        Object v = a.get(qid);
                        if (v == null) continue;
                        int n = (int) Utils.toLong(String.valueOf(v), 0);
                        if (n < 1 || n > 5) continue;
                        dist[n - 1]++;
                        overall[n - 1]++;
                        qsum += n;
                        sum += n;
                        nRatings++;
                        answered++;
                    }
                    qr.put("dist", dist);
                    qr.put("avg", answered == 0 ? null : (Object) (Math.round(qsum / answered * 100.0) / 100.0));
                } else {
                    Map<String, Integer> counts = new LinkedHashMap<>();
                    for (String o : (List<String>) q.get("optionList")) counts.put(o, 0);
                    for (Map<String, Object> a : parsed) {
                        Object v = a.get(qid);
                        if (v == null) continue;
                        answered++;
                        if (v instanceof List) for (Object x : (List<Object>) v) counts.merge(String.valueOf(x), 1, Integer::sum);
                        else counts.merge(String.valueOf(v), 1, Integer::sum);
                    }
                    qr.put("counts", counts);
                }
                qr.put("answered", answered);
                qResults.add(qr);
            }
            res.put("questions", qResults);
            res.put("ratingDist", overall);
            res.put("avgRating", nRatings == 0 ? null : (Object) (Math.round(sum / nRatings * 100.0) / 100.0));
            out.add(res);
        }
        return out;
    }
}
