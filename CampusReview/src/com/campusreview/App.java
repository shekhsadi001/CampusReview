package com.campusreview;

import java.io.File;
import java.util.List;

/**
 * Start-up. There is no servlet or listener: every JSP page calls Web.begin(), which calls
 * ensureStarted() (it only does real work the first time).
 */
public final class App {
    private App() { }

    private static boolean started = false;

    /** Returns null when the application is running, or a safe message describing what is wrong. */
    public static synchronized String ensureStarted(String webappRealPath) {
        if (started) return null;
        try {
            Config.init(webappRealPath);
            List<String> missing = Config.missingRequired();
            if (!missing.isEmpty())
                return "Missing configuration: " + String.join(", ", missing) + ". Copy .env.example to .env and fill it in.";
            File home = Config.home();
            Database.init(new File(home, "database/campusreview.db"),
                    new File(home, "database/schema.sql"), new File(home, "database/seed.sql"));
            Auth.ensureHead();
            Scheduler.start();
            started = true;
            return null;
        } catch (Database.DbException e) {
            return e.getMessage();
        } catch (IllegalStateException e) {
            return e.getMessage();
        } catch (Utils.UserError e) {
            return e.getMessage();
        } catch (RuntimeException e) {
            System.err.println("CampusReview start-up failed: " + e.getClass().getSimpleName());
            return "Start-up failed. See the Tomcat console for details.";
        }
    }

    /** Public address used in emailed links. Never taken from request headers (Host header attacks). */
    public static String baseUrl() {
        String u = Config.get("CAMPUS_BASE_URL");
        if (u == null) u = "http://localhost:8080";
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    /** For tests: forget the start state. */
    static synchronized void reset() {
        Scheduler.stop();
        started = false;
    }
}
