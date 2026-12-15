package com.campusreview;

import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletContextListener;

/**
 * Starts the database and the scheduler when Tomcat starts the web application, and stops the
 * scheduler on shutdown. It is a lifecycle listener (declared in web.xml), NOT a servlet:
 * it handles no requests. Without it the scheduler would only start at the first page visit.
 */
public class AppListener implements ServletContextListener {
    @Override
    public void contextInitialized(ServletContextEvent e) {
        String problem = App.ensureStarted(e.getServletContext().getRealPath("/"));
        if (problem != null) System.err.println("CampusReview: " + problem);
        else System.out.println("CampusReview started. Data folder: " + Config.home());
    }

    @Override
    public void contextDestroyed(ServletContextEvent e) {
        Scheduler.stop();
    }
}
