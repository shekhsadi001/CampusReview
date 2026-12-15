package com.campusreview;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Small helpers for the API classes: cookies, logged-in user, CSRF tokens, request parameters.
 * (No HTML is produced anywhere in the Java code: the pages are plain HTML + JavaScript.)
 */
public final class Web {
    private Web() { }

    private static final String PRE_COOKIE = "CR_PRE";
    private static final String ATTR_USER = "cr.user";
    private static final String ATTR_PRE = "cr.pre";

    // ================================================================= cookies and login state
    private static String cookie(HttpServletRequest req, String name) {
        Cookie[] cs = req.getCookies();
        if (cs == null) return null;
        for (Cookie c : cs) if (c.getName().equals(name)) return c.getValue();
        return null;
    }

    /** The logged-in user (map with sid, csrf, id, role, full_name, email, student_id, batch_id) or null. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> user(HttpServletRequest req) {
        Object cached = req.getAttribute(ATTR_USER);
        if (cached instanceof Map) return (Map<String, Object>) cached;
        Map<String, Object> u = SessionManager.lookup(cookie(req, SessionManager.COOKIE_NAME));
        if (u != null) req.setAttribute(ATTR_USER, u);
        return u;
    }

    public static boolean hasRole(Map<String, Object> user, String role) {
        return user != null && Database.s(user, "role").equals(role);
    }

    public static String homeFor(Map<String, Object> u) {
        return Database.s(u, "role").equals("DEPARTMENT_HEAD") ? "head.html" : "student.html";
    }

    /** Create a brand-new session (the old one is destroyed: no session fixation). */
    public static void loginAs(HttpServletRequest req, HttpServletResponse res, long userId) {
        SessionManager.destroy(cookie(req, SessionManager.COOKIE_NAME));
        String raw = SessionManager.create(userId);
        res.addHeader("Set-Cookie", SessionManager.cookieHeader(SessionManager.COOKIE_NAME, raw, 8 * 3600));
    }

    public static void logout(HttpServletRequest req, HttpServletResponse res) {
        SessionManager.destroy(cookie(req, SessionManager.COOKIE_NAME));
        res.addHeader("Set-Cookie", SessionManager.cookieHeader(SessionManager.COOKIE_NAME, "", 0));
    }

    // ================================================================= CSRF
    /** Logged-in requests: the "_csrf" field must equal the token of the session. */
    public static boolean csrfOk(HttpServletRequest req) {
        Map<String, Object> u = user(req);
        return u != null && Utils.safeEquals(Database.s(u, "csrf"), req.getParameter("_csrf"));
    }

    /** Token for the page to send back: the session token when logged in, else the pre-login token. */
    public static String csrfToken(HttpServletRequest req, HttpServletResponse res) {
        Map<String, Object> u = user(req);
        return u != null ? Database.s(u, "csrf") : preToken(req, res);
    }

    /** For login/registration (nobody is logged in yet): token kept in a cookie and repeated in the request. */
    public static String preToken(HttpServletRequest req, HttpServletResponse res) {
        Object cached = req.getAttribute(ATTR_PRE);
        if (cached != null) return (String) cached;
        String t = cookie(req, PRE_COOKIE);
        if (t == null || !t.matches("[0-9a-f]{32}")) {
            t = Utils.token(16);
            res.addHeader("Set-Cookie", SessionManager.cookieHeader(PRE_COOKIE, t, 3600));
        }
        req.setAttribute(ATTR_PRE, t);
        return t;
    }

    public static boolean preCsrfOk(HttpServletRequest req) {
        String c = cookie(req, PRE_COOKIE);
        return c != null && c.matches("[0-9a-f]{32}") && Utils.safeEquals(c, req.getParameter("_csrf"));
    }

    // ================================================================= request parameters
    /** Trimmed parameter, never null. */
    public static String p(HttpServletRequest req, String name) {
        String v = req.getParameter(name);
        return v == null ? "" : v.trim();
    }

    public static long lng(HttpServletRequest req, String name) {
        return Utils.toLong(p(req, name), 0);
    }

    public static boolean flag(HttpServletRequest req, String name) {
        String v = req.getParameter(name);
        return v != null && !v.equals("0") && !v.equalsIgnoreCase("false");
    }

    /** All values of a multi-value parameter as numbers (invalid ones are skipped). */
    public static List<Long> ids(HttpServletRequest req, String name) {
        List<Long> out = new ArrayList<>();
        String[] vals = req.getParameterValues(name);
        if (vals != null) for (String v : vals) {
            long n = Utils.toLong(v, 0);
            if (n > 0 && !out.contains(n)) out.add(n);
        }
        return out;
    }

    public static String ip(HttpServletRequest req) { return req.getRemoteAddr(); }
}
