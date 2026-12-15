package com.campusreview;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Endpoint api/auth.jsp : who am I, login, logout, registration, e-mail verification, personal links. */
public final class ApiAuth {
    private ApiAuth() { }

    public static String handle(HttpServletRequest req, HttpServletResponse res, ServletContext app) throws IOException {
        String early = Api.begin(req, res, app);
        if (early != null) return early;
        String a = Web.p(req, "a");
        try {
            // ---------- reading (GET)
            if (a.equals("me")) return me(req, res);
            if (a.equals("linkinfo")) return linkInfo(req);

            // ---------- changing things (POST only)
            if (!"POST".equals(req.getMethod())) return Api.fail(res, 405, "POST required.");

            if (a.equals("logout")) {
                if (!Web.csrfOk(req)) return Api.fail(res, 403, "Security token missing or wrong. Reload the page.");
                Web.logout(req, res);
                return Api.ok();
            }
            // login, register, resend, verify: nobody is logged in, so the pre-login token is used
            if (!Web.preCsrfOk(req)) return Api.fail(res, 403, "Your page expired. Reload the page and try again.");

            switch (a) {
                case "login": return login(req, res);
                case "register":
                    return Api.ok("message", Auth.register(req.getParameter("full_name"), req.getParameter("student_id"),
                            req.getParameter("email"), req.getParameter("password"), App.baseUrl()));
                case "resend":
                    Auth.resendVerification(req.getParameter("email"), App.baseUrl());
                    return Api.ok("message", "If this email has a pending registration, a new verification link was sent.");
                case "forgot":
                    Auth.requestPasswordReset(req.getParameter("email"), Web.ip(req), App.baseUrl());
                    return Api.ok("message", "If an account with this email exists, a password reset link has been sent. It is valid for 1 hour.");
                case "reset":
                    Auth.resetPassword(Web.p(req, "token"), req.getParameter("password"));
                    return Api.ok("message", "Your password was changed. Please log in with the new password.");
                case "verify":
                    return Auth.verifyEmail(Web.p(req, "token"))
                            ? Api.ok("message", "Your email is verified. You can now log in.")
                            : Api.err("This verification link is invalid, already used or expired. Register again to get a new one.");
                default:
                    return Api.fail(res, 400, "Unknown action.");
            }
        } catch (Utils.UserError e) {
            return Api.err(e.getMessage());
        } catch (RuntimeException e) {
            return Api.err(Api.GENERIC_ERROR);
        }
    }

    private static String me(HttpServletRequest req, HttpServletResponse res) {
        Map<String, Object> u = Web.user(req);
        Map<String, Object> user = null;
        if (u != null) {
            user = new LinkedHashMap<>();
            user.put("role", Database.s(u, "role"));
            user.put("name", Database.s(u, "full_name"));
            user.put("email", Database.s(u, "email"));
            user.put("studentId", Database.s(u, "student_id"));
            user.put("home", Web.homeFor(u));
        }
        return Api.ok("user", user, "csrf", Web.csrfToken(req, res));
    }

    /** What the login page needs to know about a personal link (never logs anybody in). */
    private static String linkInfo(HttpServletRequest req) {
        String token = Web.p(req, "t");
        if (token.isEmpty()) return Api.ok("personal", false);
        Map<String, Object> link = Auth.findLink(token);
        if (link == null)
            return Api.ok("personal", false, "message", "This personal link is not valid. You can still log in with your email and password.");
        String problem = link.get("problem") == null ? null : String.valueOf(link.get("problem"));
        if (problem != null) {
            String msg = problem.equals("revoked")
                    ? "This personal link was cancelled. Log in with your email and password, or ask your Department Head for a new link."
                    : "This personal link has expired or the form is closed. You can still log in to see your dashboard.";
            return Api.ok("personal", false, "message", msg);
        }
        Map<String, Object> f = Database.one("SELECT title, deadline FROM forms WHERE id=?", Database.l(link, "form_id"));
        String title = f == null ? "" : Database.s(f, "title") + " (closes " + Database.s(f, "deadline").substring(0, 16) + ")";
        return Api.ok("personal", true, "studentId", Database.s(link, "student_id"),
                "formId", Database.l(link, "form_id"), "formTitle", title);
    }

    private static String login(HttpServletRequest req, HttpServletResponse res) {
        String token = Web.p(req, "t");
        Map<String, Object> user;
        String redirect;
        if (!token.isEmpty()) {
            // the link only says WHICH student; the password still has to be right
            user = Auth.loginWithLink(token, req.getParameter("password"), Web.ip(req));
            redirect = "review.html?form=" + Database.l(user, "link_form_id");
        } else {
            user = Auth.login(req.getParameter("email"), req.getParameter("password"), Web.ip(req));
            redirect = Web.homeFor(user);
        }
        Web.loginAs(req, res, Database.l(user, "id"));
        return Api.ok("redirect", redirect);
    }
}
