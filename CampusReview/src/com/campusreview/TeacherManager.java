package com.campusreview;

import java.util.List;
import java.util.Map;

/** Add, edit, activate/deactivate teachers. Teachers never log in. */
public final class TeacherManager {
    private TeacherManager() { }

    public static List<Map<String, Object>> list(boolean activeOnly) {
        return Database.query("SELECT t.*, (SELECT COUNT(*) FROM form_teachers ft WHERE ft.teacher_id = t.id) AS form_count "
                + "FROM teachers t " + (activeOnly ? "WHERE t.active = 1 " : "") + "ORDER BY t.name");
    }

    public static Map<String, Object> get(long id) {
        return Database.one("SELECT * FROM teachers WHERE id = ?", id);
    }

    private static String[] validate(String name, String designation, String department, String email) {
        name = Utils.clean(name, 100);
        designation = Utils.clean(designation, 100);
        department = Utils.clean(department, 100);
        email = Utils.clean(email, 254);
        if (name.length() < 2) throw new Utils.UserError("Teacher name is required (at least 2 characters).");
        if (!email.isEmpty() && !Utils.isEmail(email)) throw new Utils.UserError("Teacher email is not valid.");
        return new String[]{name, designation, department, email};
    }

    public static long add(String name, String designation, String department, String email) {
        String[] v = validate(name, designation, department, email);
        return Database.insert("INSERT INTO teachers(name, designation, department, email, active, created_at) VALUES(?,?,?,?,1,?)",
                v[0], v[1], v[2], v[3], Utils.now());
    }

    public static void update(long id, String name, String designation, String department, String email) {
        String[] v = validate(name, designation, department, email);
        if (Database.exec("UPDATE teachers SET name=?, designation=?, department=?, email=? WHERE id=?",
                v[0], v[1], v[2], v[3], id) == 0) throw new Utils.UserError("Teacher not found.");
    }

    public static void setActive(long id, boolean active) {
        Database.exec("UPDATE teachers SET active=? WHERE id=?", active ? 1 : 0, id);
    }
}
