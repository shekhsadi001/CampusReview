package com.campusreview;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads settings. Real environment variables win; a ".env" file in the project
 * folder is used as a fallback so students can run the project easily.
 */
public final class Config {
    private static File home = new File(System.getProperty("user.dir"));
    private static final Map<String, String> DOTENV = new HashMap<>();

    private Config() { }

    /** Decide the project folder and load .env. */
    public static synchronized void init(String webappRealPath) {
        String h = System.getProperty("campusreview.home");
        if (h == null || h.isBlank()) h = System.getenv("CAMPUS_HOME");
        if ((h == null || h.isBlank()) && webappRealPath != null) {
            File parent = new File(webappRealPath).getAbsoluteFile().getParentFile();
            if (parent != null) h = parent.getPath();
        }
        if (h != null && !h.isBlank()) home = new File(h).getAbsoluteFile();
        loadDotEnv();
    }

    public static File home() { return home; }

    private static void loadDotEnv() {
        DOTENV.clear();
        File f = new File(home, ".env");
        if (!f.isFile()) return;
        try {
            for (String line : Files.readAllLines(f.toPath(), StandardCharsets.UTF_8)) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                int eq = line.indexOf('=');
                if (eq <= 0) continue;
                String k = line.substring(0, eq).trim();
                String v = line.substring(eq + 1).trim();
                if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'")))) {
                    v = v.substring(1, v.length() - 1);
                }
                DOTENV.put(k, v);
            }
        } catch (Exception e) {
            System.err.println("CampusReview: could not read .env file");
        }
    }

    /** Returns the setting or null when it is missing or blank. */
    public static String get(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) v = DOTENV.get(name);
        return (v == null || v.isBlank()) ? null : v;
    }

    public static String get(String name, String def) {
        String v = get(name);
        return v == null ? def : v;
    }

    public static int getInt(String name, int def) {
        try { return Integer.parseInt(get(name, String.valueOf(def)).trim()); }
        catch (Exception e) { return def; }
    }

    public static boolean getBool(String name, boolean def) {
        String v = get(name);
        return v == null ? def : v.equalsIgnoreCase("true") || v.equals("1");
    }

    /** Names of required settings that are missing (never returns the values). */
    public static List<String> missingRequired() {
        List<String> missing = new ArrayList<>();
        String secret = get("CAMPUS_APP_SECRET");
        if (secret == null) missing.add("CAMPUS_APP_SECRET");
        else if (secret.length() < 32) missing.add("CAMPUS_APP_SECRET (must be at least 32 characters)");
        return missing;
    }

    public static String appSecret() { return get("CAMPUS_APP_SECRET"); }

    /** Minimum number of responses before written feedback and statistics are shown. */
    public static int minResponses() { return Math.max(1, getInt("CAMPUS_MIN_RESPONSES", 3)); }
}
