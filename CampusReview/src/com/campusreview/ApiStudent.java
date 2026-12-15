package com.campusreview;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Endpoint api/student.jsp : everything a logged-in student can do. */
public final class ApiStudent {
    private ApiStudent() { }

    @SuppressWarnings("unchecked")
    public static String handle(HttpServletRequest req, HttpServletResponse res, ServletContext app) throws IOException {
        String early = Api.begin(req, res, app);
        if (early != null) return early;
        Map<String, Object> me = Web.user(req);
        if (me == null) return Api.fail(res, 401, "Please log in.");
        if (!Web.hasRole(me, "STUDENT")) return Api.fail(res, 403, "This area is for students only.");

        String sid = Database.s(me, "student_id");
        long batchId = Database.l(me, "batch_id");
        String a = Web.p(req, "a");
        try {
            if ("POST".equals(req.getMethod())) {
                if (!Web.csrfOk(req)) return Api.fail(res, 403, "Security token missing or wrong. Reload the page.");
                switch (a) {
                    case "submit":
                        ReviewManager.submit(sid, batchId, Web.lng(req, "form"), req.getParameterMap());
                        return Api.ok("message", "Your evaluation was submitted.");
                    case "password":
                        Auth.changePassword(Database.l(me, "id"), req.getParameter("current"), req.getParameter("next"));
                        Web.logout(req, res);
                        return Api.ok("redirect", "login.html");
                    default:
                        return Api.fail(res, 400, "Unknown action.");
                }
            }
            switch (a) {
                case "dashboard":
                    return Api.ok("forms", ReviewManager.dashboard(sid, batchId));
                case "history":
                    return Api.ok("history", ReviewManager.history(sid));
                case "form":
                    return form(sid, batchId, Web.lng(req, "form"));
                default:
                    return Api.fail(res, 400, "Unknown action.");
            }
        } catch (Utils.UserError e) {
            return Api.err(e.getMessage());
        } catch (RuntimeException e) {
            return Api.err(Api.GENERIC_ERROR);
        }
    }

    /** A form either to fill in ("answer") or, when already submitted, to look at ("view"). */
    @SuppressWarnings("unchecked")
    private static String form(String sid, long batchId, long formId) {
        boolean submitted = Database.one("SELECT 1 AS x FROM participation WHERE student_id=? AND form_id=?", sid, formId) != null;
        Map<String, Object> f;
        List<Map<String, Object>> previous = null;
        if (submitted) {
            f = FormManager.get(formId);
            if (f == null || Database.one("SELECT 1 AS x FROM form_batches WHERE form_id=? AND batch_id=?", formId, batchId) == null)
                throw new Utils.UserError("This form was not found for your batch.");
            previous = ReviewManager.previousAnswers(sid, batchId, formId);
        } else {
            f = ReviewManager.formForAnswering(sid, batchId, formId);   // checks batch, deadline, duplicates
        }
        List<Map<String, Object>> questions = new ArrayList<>();
        for (Map<String, Object> q : (List<Map<String, Object>>) f.get("questions")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", Database.l(q, "id"));
            m.put("type", Database.s(q, "qtype"));
            m.put("text", Database.s(q, "qtext"));
            m.put("required", Database.b(q, "required"));
            m.put("options", q.get("optionList"));
            questions.add(m);
        }
        List<Map<String, Object>> teachers = new ArrayList<>();
        for (Map<String, Object> t : (List<Map<String, Object>>) f.get("teachers")) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", Database.l(t, "id"));
            m.put("name", Database.s(t, "name"));
            m.put("designation", Database.s(t, "designation"));
            m.put("department", Database.s(t, "department"));
            teachers.add(m);
        }
        return Api.ok("mode", submitted ? "view" : "answer", "id", formId,
                "title", Database.s(f, "title"), "description", Database.s(f, "description"),
                "deadline", Database.s(f, "deadline"), "teachers", teachers, "questions", questions,
                "previous", previous);
    }
}
