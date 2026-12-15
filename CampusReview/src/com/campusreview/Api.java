package com.campusreview;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Shared parts of the JSON API. The browser pages (plain HTML + JavaScript) call the small
 * api/*.jsp endpoints with fetch(); each endpoint hands the request to one of the Api* classes
 * and prints the JSON text that the class returns.
 */
public final class Api {
    private Api() { }

    /** Run first in every endpoint. Returns null when all is fine, or an error JSON to send back. */
    public static String begin(HttpServletRequest req, HttpServletResponse res, ServletContext app) throws IOException {
        req.setCharacterEncoding("UTF-8");
        res.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
        res.setHeader("Pragma", "no-cache");
        res.setHeader("X-Content-Type-Options", "nosniff");
        res.setHeader("Referrer-Policy", "no-referrer");
        String problem = App.ensureStarted(app.getRealPath("/"));
        if (problem != null) {
            res.setStatus(503);
            return err("CampusReview cannot start. " + problem);
        }
        return null;
    }

    /** {"ok":true, key:value, ...}  - arguments are key, value, key, value ... */
    public static String ok(Object... keyValues) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", Boolean.TRUE);
        for (int i = 0; i + 1 < keyValues.length; i += 2) m.put(String.valueOf(keyValues[i]), keyValues[i + 1]);
        return JsonUtil.toJson(m);
    }

    /** {"ok":false,"error":"..."} with HTTP status 200 (a normal "please fix your input" answer). */
    public static String err(String message) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", Boolean.FALSE);
        m.put("error", message);
        return JsonUtil.toJson(m);
    }

    /** Error with a real HTTP status (401 not logged in, 403 not allowed, 405 wrong method ...). */
    public static String fail(HttpServletResponse res, int status, String message) {
        res.setStatus(status);
        return err(message);
    }

    /** The few form fields the results page needs. */
    public static Map<String, Object> shortForm(Map<String, Object> f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", Database.l(f, "id"));
        m.put("title", Database.s(f, "title"));
        m.put("state", Database.s(f, "state"));
        m.put("deadline", Database.s(f, "deadline"));
        return m;
    }

    public static final String GENERIC_ERROR = "The request could not be completed. Please check your input and try again.";
}
