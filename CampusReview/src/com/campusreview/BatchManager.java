package com.campusreview;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Batches and the approved Student ID / email lists. */
public final class BatchManager {
    private BatchManager() { }

    public static List<Map<String, Object>> list(boolean activeOnly) {
        return Database.query("SELECT b.*, "
                + "(SELECT COUNT(*) FROM approved_students a WHERE a.batch_id = b.id) AS approved_count, "
                + "(SELECT COUNT(*) FROM users u WHERE u.batch_id = b.id AND u.status = 'ACTIVE') AS registered_count "
                + "FROM batches b " + (activeOnly ? "WHERE b.active = 1 " : "") + "ORDER BY b.year DESC, b.name");
    }

    public static Map<String, Object> get(long id) {
        return Database.one("SELECT * FROM batches WHERE id = ?", id);
    }

    public static long create(String name, String year) {
        name = Utils.clean(name, 60);
        if (name.length() < 2) throw new Utils.UserError("Batch name is required.");
        int y = (int) Utils.toLong(year, 0);
        if (y != 0 && (y < 1990 || y > 2100)) throw new Utils.UserError("Year must be between 1990 and 2100.");
        if (Database.one("SELECT id FROM batches WHERE name = ?", name) != null)
            throw new Utils.UserError("A batch with this name already exists.");
        return Database.insert("INSERT INTO batches(name, year, active, created_at) VALUES(?,?,1,?)",
                name, y == 0 ? null : (Object) y, Utils.now());
    }

    public static void update(long id, String name, String year) {
        name = Utils.clean(name, 60);
        if (name.length() < 2) throw new Utils.UserError("Batch name is required.");
        int y = (int) Utils.toLong(year, 0);
        if (Database.one("SELECT id FROM batches WHERE name = ? AND id <> ?", name, id) != null)
            throw new Utils.UserError("A batch with this name already exists.");
        Database.exec("UPDATE batches SET name=?, year=? WHERE id=?", name, y == 0 ? null : (Object) y, id);
    }

    public static void setActive(long id, boolean active) {
        Database.exec("UPDATE batches SET active=? WHERE id=?", active ? 1 : 0, id);
    }

    public static void delete(long id) {
        if (Database.one("SELECT 1 AS x FROM approved_students WHERE batch_id=?", id) != null
                || Database.one("SELECT 1 AS x FROM form_batches WHERE batch_id=?", id) != null)
            throw new Utils.UserError("This batch still has students or forms. Deactivate it instead.");
        Database.exec("DELETE FROM batches WHERE id=?", id);
    }

    public static List<Map<String, Object>> students(long batchId) {
        return Database.query("SELECT a.id, a.student_id, a.email, a.registered, u.full_name, u.status "
                + "FROM approved_students a LEFT JOIN users u ON u.student_id = a.student_id "
                + "WHERE a.batch_id = ? ORDER BY a.student_id", batchId);
    }

    public static void removeStudent(long approvedId) {
        Map<String, Object> a = Database.one("SELECT registered FROM approved_students WHERE id=?", approvedId);
        if (a == null) return;
        if (Database.b(a, "registered")) throw new Utils.UserError("This student already has an account and cannot be removed.");
        Database.exec("DELETE FROM approved_students WHERE id=?", approvedId);
    }

    /**
     * CSV-style import. One student per line: "StudentID,email" (comma, semicolon, tab or space).
     * Returns counts and up to 15 problem lines.
     */
    public static Map<String, Object> importStudents(long batchId, String text) {
        if (get(batchId) == null) throw new Utils.UserError("Batch not found.");
        if (text == null || text.isBlank()) throw new Utils.UserError("Paste at least one line: StudentID,email");
        if (text.length() > 200_000) throw new Utils.UserError("The pasted text is too large.");
        int added = 0, updated = 0, skipped = 0, lineNo = 0;
        List<String> problems = new ArrayList<>();
        for (String raw : text.split("\\r?\\n")) {
            lineNo++;
            String line = raw.trim();
            if (line.isEmpty() || line.startsWith("#")) continue;
            String[] parts = line.split("[,;\\t ]+");
            if (parts.length < 2) { skipped++; addProblem(problems, lineNo, "need StudentID and email"); continue; }
            String sid = parts[0].trim();
            String email = parts[1].trim().toLowerCase();
            if (lineNo == 1 && !Utils.isEmail(email) && sid.toLowerCase().contains("student")) continue;   // header line
            if (!Utils.isStudentId(sid)) { skipped++; addProblem(problems, lineNo, "invalid Student ID"); continue; }
            if (!Utils.isEmail(email)) { skipped++; addProblem(problems, lineNo, "invalid email"); continue; }
            Map<String, Object> bySid = Database.one("SELECT id, registered FROM approved_students WHERE student_id=?", sid);
            Map<String, Object> byEmail = Database.one("SELECT student_id FROM approved_students WHERE email=?", email);
            if (byEmail != null && !Database.s(byEmail, "student_id").equals(sid)) {
                skipped++; addProblem(problems, lineNo, "email already belongs to another Student ID"); continue;
            }
            if (bySid == null) {
                Database.insert("INSERT INTO approved_students(batch_id, student_id, email, registered, added_at) VALUES(?,?,?,0,?)",
                        batchId, sid, email, Utils.now());
                added++;
            } else if (Database.b(bySid, "registered")) {
                skipped++; addProblem(problems, lineNo, "already registered, not changed");
            } else {
                Database.exec("UPDATE approved_students SET batch_id=?, email=? WHERE id=?", batchId, email, Database.l(bySid, "id"));
                updated++;
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("added", added);
        r.put("updated", updated);
        r.put("skipped", skipped);
        r.put("problems", problems);
        return r;
    }

    private static void addProblem(List<String> problems, int line, String msg) {
        if (problems.size() < 15) problems.add("Line " + line + ": " + msg);
    }
}
