package com.campusreview;

import java.util.Map;

/**
 * Server-side sessions kept in the database. The browser only holds a random token in a cookie;
 * the database holds just the SHA-256 hash of that token.
 */
public final class SessionManager {
    private SessionManager() { }

    public static final String COOKIE_NAME = "CR_SESSION";
    private static final int IDLE_MINUTES = 120;
    private static final int MAX_HOURS = 8;

    /** Create a session. Returns the raw token (goes into the cookie). */
    public static String create(long userId) {
        String raw = Utils.token(32);
        String now = Utils.now();
        Database.insert("INSERT INTO sessions(token_hash, user_id, csrf_token, created_at, last_seen, expires_at) VALUES(?,?,?,?,?,?)",
                Utils.sha256(raw), userId, Utils.token(24), now, now, Utils.nowPlusHours(MAX_HOURS));
        return raw;
    }

    /** Find the logged-in user for this cookie token, or null. Keys: sid, csrf, id, role, full_name, ... */
    public static Map<String, Object> lookup(String rawToken) {
        if (rawToken == null || rawToken.length() < 20 || rawToken.length() > 200) return null;
        Map<String, Object> s = Database.one(
                "SELECT s.id AS sid, s.csrf_token AS csrf, s.last_seen, s.expires_at, "
                        + "u.id AS id, u.role, u.full_name, u.email, u.student_id, u.batch_id, u.status "
                        + "FROM sessions s JOIN users u ON u.id = s.user_id WHERE s.token_hash = ?",
                Utils.sha256(rawToken));
        if (s == null) return null;
        String now = Utils.now();
        boolean expired = Database.s(s, "expires_at").compareTo(now) <= 0
                || Database.s(s, "last_seen").compareTo(Utils.nowPlusMinutes(-IDLE_MINUTES)) < 0
                || !Database.s(s, "status").equals("ACTIVE");
        if (expired) {
            Database.exec("DELETE FROM sessions WHERE id=?", Database.l(s, "sid"));
            return null;
        }
        // update "last seen" at most once a minute
        if (Database.s(s, "last_seen").compareTo(Utils.nowPlusMinutes(-1)) < 0)
            Database.exec("UPDATE sessions SET last_seen=? WHERE id=?", now, Database.l(s, "sid"));
        return s;
    }

    public static void destroy(String rawToken) {
        if (rawToken != null) Database.exec("DELETE FROM sessions WHERE token_hash=?", Utils.sha256(rawToken));
    }

    public static void purgeExpired() {
        Database.exec("DELETE FROM sessions WHERE expires_at <= ? OR last_seen < ?", Utils.now(), Utils.nowPlusMinutes(-IDLE_MINUTES));
        Database.exec("DELETE FROM email_tokens WHERE expires_at <= ? OR used = 1", Utils.now());
    }

    /** Cookie header text. 'secure' only when the site runs on https. */
    public static String cookieHeader(String name, String value, int maxAgeSeconds) {
        StringBuilder sb = new StringBuilder(name).append('=').append(value)
                .append("; Path=/; HttpOnly; SameSite=Lax");
        if (maxAgeSeconds >= 0) sb.append("; Max-Age=").append(maxAgeSeconds);
        if (Config.getBool("CAMPUS_COOKIE_SECURE", false)) sb.append("; Secure");
        return sb.toString();
    }
}
