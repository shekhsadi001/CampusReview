package com.campusreview;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Student side: dashboard, filling a form, anonymous submission and history.
 *
 * ANONYMITY RULE: submit() writes two kinds of rows that are never joined by this program:
 *   participation  (student_id, form_id, status, submitted_at)  - WHO submitted
 *   responses      (id, form_id, teacher_id, answers, date)     - WHAT was answered
 * The only bridge is a random "history key" held by the student (student_receipts) while the
 * responses side stores just an HMAC of it (response_keys).
 */
public final class ReviewManager {
    private ReviewManager() { }

    // ============================================================ dashboard
    /** All forms assigned to the student's batch, each with a "category" for the dashboard. */
    public static List<Map<String, Object>> dashboard(String studentId, long batchId) {
        List<Map<String, Object>> rows = Database.query(
                "SELECT f.id, f.title, f.description, f.opens_at, f.deadline, f.mandatory, f.status, p.submitted_at, "
                        + "(SELECT COUNT(*) FROM form_teachers ft WHERE ft.form_id = f.id) AS teacher_count "
                        + "FROM forms f JOIN form_batches fb ON fb.form_id = f.id AND fb.batch_id = ? "
                        + "LEFT JOIN participation p ON p.form_id = f.id AND p.student_id = ? "
                        + "WHERE f.status IN ('PUBLISHED','EXPIRED') ORDER BY f.deadline DESC", batchId, studentId);
        for (Map<String, Object> r : rows) {
            String state = FormManager.state(r);
            boolean done = !Database.s(r, "submitted_at").isEmpty();
            String cat;
            if (done) cat = "COMPLETED";
            else if (state.equals("EXPIRED")) cat = "EXPIRED";
            else if (state.equals("SCHEDULED")) cat = "SCHEDULED";
            else cat = "AVAILABLE";
            r.put("category", cat);
        }
        return rows;
    }

    // ============================================================ loading a form for answering
    /** Returns the form if this student may fill it in right now, otherwise throws UserError. */
    public static Map<String, Object> formForAnswering(String studentId, long batchId, long formId) {
        Map<String, Object> f = formIfAssigned(batchId, formId);
        if (Database.one("SELECT 1 AS x FROM participation WHERE student_id=? AND form_id=?", studentId, formId) != null)
            throw new Utils.UserError("You have already submitted this form.");
        String state = FormManager.state(f);
        if (state.equals("EXPIRED")) throw new Utils.UserError("The deadline for this form has passed. Late submissions are not accepted.");
        if (state.equals("SCHEDULED")) throw new Utils.UserError("This form opens on " + Database.s(f, "opens_at") + ".");
        return f;
    }

    private static Map<String, Object> formIfAssigned(long batchId, long formId) {
        Map<String, Object> f = FormManager.get(formId);
        if (f == null || Database.s(f, "status").equals("DRAFT")
                || Database.one("SELECT 1 AS x FROM form_batches WHERE form_id=? AND batch_id=?", formId, batchId) == null)
            throw new Utils.UserError("This form was not found for your batch.");
        return f;
    }

    // ============================================================ submit
    /** parameters: request parameter map. Answer fields are named a_<teacherId>_<questionId>. */
    @SuppressWarnings("unchecked")
    public static void submit(String studentId, long batchId, long formId, Map<String, String[]> parameters) {
        Map<String, Object> f = formForAnswering(studentId, batchId, formId);   // checks duplicate + deadline
        List<Map<String, Object>> teachers = (List<Map<String, Object>>) f.get("teachers");
        List<Map<String, Object>> questions = (List<Map<String, Object>>) f.get("questions");

        // 1. read and validate every answer
        List<Map<String, Object>> perTeacher = new ArrayList<>();
        for (Map<String, Object> t : teachers) {
            Map<String, Object> answers = new LinkedHashMap<>();
            int number = 0;
            for (Map<String, Object> q : questions) {
                number++;
                String name = "a_" + Database.l(t, "id") + "_" + Database.l(q, "id");
                String[] raw = parameters.get(name);
                Object value = checkAnswer(q, raw, "Teacher " + Database.s(t, "name") + ", question " + number);
                if (value != null) answers.put(String.valueOf(Database.l(q, "id")), value);
            }
            perTeacher.add(answers);
        }

        // 2. build all rows. Participation knows the student, responses do not.
        String secret = Config.appSecret();
        String historyKey = Utils.token(24);          // random, shown to nobody, kept in the student's receipt
        String date = Utils.today();                  // date only: no time of day in anonymous data
        Database.Tx tx = Database.tx();
        tx.add("INSERT INTO participation(student_id, form_id, status, submitted_at) VALUES(?,?, 'SUBMITTED', ?)",
                studentId, formId, Utils.now());
        tx.add("INSERT INTO student_receipts(student_id, form_id, history_key) VALUES(?,?,?)", studentId, formId, historyKey);
        for (int i = 0; i < teachers.size(); i++) {
            long teacherId = Database.l(teachers.get(i), "id");
            String responseId = Utils.token(16);      // random id: row order does not reveal submission order
            tx.add("INSERT INTO responses(id, form_id, teacher_id, answers, submission_date) VALUES(?,?,?,?,?)",
                    responseId, formId, teacherId, JsonUtil.toJson(perTeacher.get(i)), date);
            tx.add("INSERT INTO response_keys(key_hash, response_id) VALUES(?,?)",
                    Utils.hmac(secret, historyKey + ":" + formId + ":" + teacherId), responseId);
        }

        // 3. one transaction: all rows or nothing. UNIQUE(student_id, form_id) stops double submission.
        try {
            tx.commit();
        } catch (Database.DbException e) {
            if (e.isConstraintViolation()) throw new Utils.UserError("You have already submitted this form.");
            throw e;
        }
    }

    /** Validates one answer. Returns the value to store (String or List) or null when optional and empty. */
    private static Object checkAnswer(Map<String, Object> q, String[] raw, String where) {
        String type = Database.s(q, "qtype");
        boolean required = Database.b(q, "required");
        @SuppressWarnings("unchecked") List<String> options = (List<String>) q.get("optionList");
        List<String> values = new ArrayList<>();
        if (raw != null) for (String r : raw) if (r != null && !r.trim().isEmpty()) values.add(r.trim());
        if (values.isEmpty()) {
            if (required) throw new Utils.UserError(where + " is required.");
            return null;
        }
        switch (type) {
            case "SHORT_TEXT":
                return limit(values.get(0), 200, where);
            case "LONG_TEXT":
                return limit(values.get(0), 2000, where);
            case "RATING": {
                long n = Utils.toLong(values.get(0), 0);
                if (n < 1 || n > 5) throw new Utils.UserError(where + ": choose a rating from 1 to 5.");
                return values.get(0).trim();
            }
            case "YES_NO":
            case "RADIO":
            case "MULTIPLE_CHOICE":
                if (!options.contains(values.get(0))) throw new Utils.UserError(where + ": invalid choice.");
                return values.get(0);
            case "CHECKBOX": {
                List<String> picked = new ArrayList<>();
                for (String v : values) {
                    if (!options.contains(v)) throw new Utils.UserError(where + ": invalid choice.");
                    if (!picked.contains(v)) picked.add(v);
                }
                return picked;
            }
            default:
                throw new Utils.UserError("Unknown question type.");
        }
    }

    private static String limit(String s, int max, String where) {
        String c = Utils.clean(s, max + 1);
        if (c.length() > max) throw new Utils.UserError(where + " is too long (maximum " + max + " characters).");
        return c;
    }

    // ============================================================ history (read-only)
    public static List<Map<String, Object>> history(String studentId) {
        return Database.query("SELECT p.form_id, p.submitted_at, f.title, f.deadline FROM participation p "
                + "JOIN forms f ON f.id = p.form_id WHERE p.student_id = ? ORDER BY p.submitted_at DESC", studentId);
    }

    /**
     * The student's own previous answers, found through the secret history key (not through any
     * link between student and response). Returns one entry per teacher: teacher name + answers.
     */
    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> previousAnswers(String studentId, long batchId, long formId) {
        Map<String, Object> f = formIfAssigned(batchId, formId);
        Map<String, Object> receipt = Database.one("SELECT history_key FROM student_receipts WHERE student_id=? AND form_id=?", studentId, formId);
        if (receipt == null) throw new Utils.UserError("You have not submitted this form.");
        String key = Database.s(receipt, "history_key");
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> t : (List<Map<String, Object>>) f.get("teachers")) {
            String hash = Utils.hmac(Config.appSecret(), key + ":" + formId + ":" + Database.l(t, "id"));
            Map<String, Object> r = Database.one("SELECT r.answers FROM response_keys k JOIN responses r ON r.id = k.response_id "
                    + "WHERE k.key_hash = ?", hash);
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("teacher", Database.s(t, "name"));
            entry.put("answers", r == null ? new LinkedHashMap<String, Object>() : JsonUtil.parseMap(Database.s(r, "answers")));
            result.add(entry);
        }
        return result;
    }
}
