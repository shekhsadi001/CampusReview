package com.campusreview;

import jakarta.servlet.ServletContext;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import java.util.Map;

/** Endpoint api/head.jsp : everything the Department Head can do (and nothing a student can). */
public final class ApiHead {
    private ApiHead() { }

    public static String handle(HttpServletRequest req, HttpServletResponse res, ServletContext app) throws IOException {
        String early = Api.begin(req, res, app);
        if (early != null) return early;
        Map<String, Object> me = Web.user(req);
        if (me == null) return Api.fail(res, 401, "Please log in.");
        if (!Web.hasRole(me, "DEPARTMENT_HEAD")) return Api.fail(res, 403, "This area is for the Department Head only.");
        String a = Web.p(req, "a");
        try {
            if ("POST".equals(req.getMethod())) {
                if (!Web.csrfOk(req)) return Api.fail(res, 403, "Security token missing or wrong. Reload the page.");
                return post(a, req, res, Database.l(me, "id"));
            }
            return get(a, req, res);
        } catch (Utils.UserError e) {
            return Api.err(e.getMessage());
        } catch (RuntimeException e) {
            return Api.err(Api.GENERIC_ERROR);
        }
    }

    // ============================================================ reading
    private static String get(String a, HttpServletRequest req, HttpServletResponse res) {
        long id = Web.lng(req, "id");
        long formId = Web.lng(req, "form");
        switch (a) {
            case "overview":
                return Api.ok("overview", AnalyticsManager.overview(),
                        "summary", AnalyticsManager.formParticipationSummary(),
                        "mails", EmailService.recent(15),
                        "smtp", EmailService.smtpConfigured());
            case "teachers":
                return Api.ok("teachers", TeacherManager.list(false));
            case "batches":
                return Api.ok("batches", BatchManager.list(false));
            case "batch": {
                Map<String, Object> b = BatchManager.get(id);
                if (b == null) throw new Utils.UserError("Batch not found.");
                return Api.ok("batch", b, "students", BatchManager.students(id));
            }
            case "forms":
                return Api.ok("forms", FormManager.listForms());
            case "form": {
                Object form = null;
                if (formId > 0) {
                    Map<String, Object> f = FormManager.get(formId);
                    if (f == null) throw new Utils.UserError("Form not found.");
                    f.put("opens_input", Utils.toInputDateTime(Database.s(f, "opens_at")));
                    f.put("deadline_input", Utils.toInputDateTime(Database.s(f, "deadline")));
                    form = f;
                }
                return Api.ok("form", form, "allTeachers", TeacherManager.list(true), "allBatches", BatchManager.list(true),
                        "defaultOpens", Utils.toInputDateTime(Utils.now()),
                        "defaultDeadline", Utils.toInputDateTime(Utils.nowPlusHours(24 * 14)),
                        "types", typeList());
            }
            case "results": {
                Map<String, Object> f = FormManager.get(formId);
                if (f == null || Database.s(f, "status").equals("DRAFT")) throw new Utils.UserError("Choose a published form.");
                // Two separate reads: who submitted (participation) and what was answered (responses). Never joined.
                return Api.ok("form", Api.shortForm(f),
                        "participation", AnalyticsManager.participation(formId),
                        "teachers", AnalyticsManager.teacherResults(formId),
                        "canRelink", Database.s(f, "state").equals("ACTIVE"));
            }
            case "export": {
                if (FormManager.get(formId) == null) throw new Utils.UserError("Form not found.");
                res.setContentType("text/csv;charset=UTF-8");
                res.setHeader("Content-Disposition", "attachment; filename=\"participation-form-" + formId + ".csv\"");
                return AnalyticsManager.participationCsv(formId);     // participation only, never answers
            }
            default:
                return Api.fail(res, 400, "Unknown action.");
        }
    }

    private static List<Map<String, Object>> typeList() {
        List<Map<String, Object>> out = new java.util.ArrayList<>();
        for (String t : FormManager.TYPES) {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("value", t);
            m.put("label", FormManager.typeLabel(t));
            out.add(m);
        }
        return out;
    }

    // ============================================================ changing things
    @SuppressWarnings("unchecked")
    private static String post(String a, HttpServletRequest req, HttpServletResponse res, long myId) {
        switch (a) {
            // ---- profile
            case "profile_update":
                Auth.updateProfile(myId, req.getParameter("full_name"), req.getParameter("email"));
                return Api.ok("message", "Profile updated.");
            case "profile_password":
                Auth.changePassword(myId, req.getParameter("current"), req.getParameter("next"));
                Web.logout(req, res);
                return Api.ok("redirect", "login.html");

            // ---- teachers
            case "teacher_add":
                TeacherManager.add(req.getParameter("name"), req.getParameter("designation"), req.getParameter("department"), req.getParameter("email"));
                return Api.ok("message", "Teacher added.");
            case "teacher_update":
                TeacherManager.update(Web.lng(req, "id"), req.getParameter("name"), req.getParameter("designation"), req.getParameter("department"), req.getParameter("email"));
                return Api.ok("message", "Teacher updated.", "goto", "#teachers");
            case "teacher_toggle":
                TeacherManager.setActive(Web.lng(req, "id"), Web.flag(req, "active"));
                return Api.ok("message", "Teacher status changed.");

            // ---- batches and students
            case "batch_create": {
                long nb = BatchManager.create(req.getParameter("name"), req.getParameter("year"));
                return Api.ok("message", "Batch created. Now import its students.", "goto", "#batches/" + nb);
            }
            case "batch_update":
                BatchManager.update(Web.lng(req, "id"), req.getParameter("name"), req.getParameter("year"));
                return Api.ok("message", "Batch updated.");
            case "batch_toggle":
                BatchManager.setActive(Web.lng(req, "id"), Web.flag(req, "active"));
                return Api.ok("message", "Batch status changed.");
            case "batch_delete":
                BatchManager.delete(Web.lng(req, "id"));
                return Api.ok("message", "Batch deleted.", "goto", "#batches");
            case "students_import": {
                Map<String, Object> r = BatchManager.importStudents(Web.lng(req, "batch_id"), req.getParameter("csv"));
                String msg = "Import finished: " + r.get("added") + " added, " + r.get("updated") + " updated, " + r.get("skipped") + " skipped.";
                List<String> probs = (List<String>) r.get("problems");
                if (!probs.isEmpty()) msg += " Problems: " + String.join("; ", probs);
                return Api.ok("message", msg, "type", ((Integer) r.get("skipped")) > 0 ? "info" : "success");
            }
            case "student_remove":
                BatchManager.removeStudent(Web.lng(req, "id"));
                return Api.ok("message", "Student removed from the approved list.");

            // ---- forms
            case "form_save": {
                long id = Web.lng(req, "id");
                String msg;
                if (id == 0) {
                    id = FormManager.create(req.getParameter("title"), req.getParameter("description"), req.getParameter("opens_at"),
                            req.getParameter("deadline"), Web.flag(req, "mandatory"), Web.ids(req, "teacher_ids"), Web.ids(req, "batch_ids"), myId);
                    msg = "Form created. Add questions, then publish it.";
                } else {
                    FormManager.update(id, req.getParameter("title"), req.getParameter("description"), req.getParameter("opens_at"),
                            req.getParameter("deadline"), Web.flag(req, "mandatory"), Web.ids(req, "teacher_ids"), Web.ids(req, "batch_ids"));
                    msg = "Form saved.";
                }
                return Api.ok("message", msg, "goto", "#forms/" + id);
            }
            case "form_reopen":
                FormManager.reopen(Web.lng(req, "id"), req.getParameter("deadline"));
                return Api.ok("message", "Form re-opened. Students who have not submitted are receiving a new personal link.", "goto", "#forms/" + Web.lng(req, "id"));
            case "form_delete":
                FormManager.delete(Web.lng(req, "id"));
                return Api.ok("message", "Form deleted together with its participation records and anonymous responses.", "goto", "#forms");
            case "form_publish":
                FormManager.publish(Web.lng(req, "id"));
                return Api.ok("message", "Form published. Personal links are being emailed to registered students.");
            case "invites_send": {
                final long formId = Web.lng(req, "id");
                Scheduler.async(() -> FormManager.sendInvites(formId));
                return Api.ok("message", "Missing invitations are being sent.");
            }
            case "q_add":
                FormManager.addQuestion(Web.lng(req, "form"), req.getParameter("qtype"), req.getParameter("qtext"), req.getParameter("options"), Web.flag(req, "required"));
                return Api.ok("message", "Question added.");
            case "q_update":
                FormManager.updateQuestion(Web.lng(req, "qid"), req.getParameter("qtype"), req.getParameter("qtext"), req.getParameter("options"), Web.flag(req, "required"));
                return Api.ok("message", "Question updated.");
            case "q_delete":
                FormManager.deleteQuestion(Web.lng(req, "qid"));
                return Api.ok("message", "Question deleted.");
            case "q_move":
                FormManager.moveQuestion(Web.lng(req, "qid"), Web.lng(req, "dir") < 0 ? -1 : 1);
                return Api.ok();

            // ---- personal links
            case "link_regen":
                FormManager.regenerateLink(Web.lng(req, "form"), req.getParameter("student_id"));
                return Api.ok("message", "Old links revoked and a new personal link was emailed.");
            case "link_revoke":
                FormManager.revokeStudentLinks(Web.lng(req, "form"), req.getParameter("student_id"));
                return Api.ok("message", "Personal links of this student were revoked.");

            default:
                return Api.fail(res, 400, "Unknown action.");
        }
    }
}
