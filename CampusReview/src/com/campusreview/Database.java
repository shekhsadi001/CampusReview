package com.campusreview;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Talks to SQLite by starting the "sqlite3" command-line program with ProcessBuilder.
 * (No JDBC, no driver.)  SQL goes in through stdin, results come back as JSON (-json).
 *
 * SQL injection protection: SQL text written in the code uses "?" placeholders.
 * Values are never glued into the SQL by the callers. bind() turns each value into a
 * properly quoted SQLite literal (text is wrapped in '...' with every ' doubled,
 * numbers must really be numbers, NUL characters are removed).
 */
public final class Database {
    private Database() { }

    /** Database problem. The message is generic; details are only written to the server log. */
    public static class DbException extends RuntimeException {
        private final boolean constraint;
        public DbException(String message, boolean constraint) { super(message); this.constraint = constraint; }
        public boolean isConstraintViolation() { return constraint; }
    }

    private static final int TIMEOUT_SECONDS = 20;
    private static final Object LOCK = new Object();   // one sqlite3 process at a time inside this JVM
    private static File dbFile;
    private static String exe = "sqlite3";
    private static boolean ready = false;

    // ------------------------------------------------------------------ setup
    /** Create the database file and tables if needed, then load the sample data once. */
    public static synchronized void init(File db, File schemaSql, File seedSql) {
        dbFile = db.getAbsoluteFile();
        File dir = dbFile.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs())
            throw new DbException("Cannot create database folder", false);
        String custom = Config.get("SQLITE3_PATH");
        if (custom != null) exe = custom;
        checkExecutable();
        ready = true;

        String schema = readFile(schemaSql);
        run(schema);

        boolean wantSeed = Config.getBool("CAMPUS_LOAD_SEED", true);
        if (wantSeed && seedSql != null && seedSql.isFile() && one("SELECT value FROM settings WHERE key='seeded'") == null) {
            run(readFile(seedSql));
            exec("INSERT OR REPLACE INTO settings(key, value) VALUES('seeded', '1')");
        }
    }

    public static boolean isReady() { return ready; }
    public static File file() { return dbFile; }

    private static void checkExecutable() {
        try {
            Process p = new ProcessBuilder(exe, "-version").redirectErrorStream(true).start();
            p.getOutputStream().close();
            p.getInputStream().readAllBytes();
            if (!p.waitFor(10, TimeUnit.SECONDS) || p.exitValue() != 0) throw new RuntimeException("bad exit");
        } catch (Exception e) {
            throw new DbException("The sqlite3 program was not found. Install sqlite-tools and add it to PATH "
                    + "(or set SQLITE3_PATH in .env).", false);
        }
    }

    private static String readFile(File f) {
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new DbException("Cannot read " + f.getName(), false);
        }
    }

    // ------------------------------------------------------------------ public API
    /** SELECT. Returns the rows as maps (column name -> String, Long, Double or null). */
    public static List<Map<String, Object>> query(String sql, Object... params) {
        return lastRows(run(bind(sql, params) + ";"));
    }

    /** SELECT that returns the first row or null. */
    public static Map<String, Object> one(String sql, Object... params) {
        List<Map<String, Object>> rows = query(sql, params);
        return rows.isEmpty() ? null : rows.get(0);
    }

    /** INSERT. Returns the new row id. */
    public static long insert(String sql, Object... params) {
        List<Map<String, Object>> rows = lastRows(run(bind(sql, params) + ";\nSELECT last_insert_rowid() AS id;"));
        return rows.isEmpty() ? 0 : l(rows.get(0), "id");
    }

    /** UPDATE / DELETE / INSERT. Returns how many rows were changed. */
    public static int exec(String sql, Object... params) {
        List<Map<String, Object>> rows = lastRows(run(bind(sql, params) + ";\nSELECT changes() AS n;"));
        return rows.isEmpty() ? 0 : (int) l(rows.get(0), "n");
    }

    /** A group of statements that either all succeed or all fail (one transaction). */
    public static final class Tx {
        private final StringBuilder sb = new StringBuilder("BEGIN IMMEDIATE;\n");
        public Tx add(String sql, Object... params) {
            sb.append(bind(sql, params)).append(";\n");
            return this;
        }
        public void commit() {
            sb.append("COMMIT;\n");
            run(sb.toString());   // with -bail, an error stops the script before COMMIT => rollback
        }
    }

    public static Tx tx() { return new Tx(); }

    // ------------------------------------------------------------------ value helpers
    public static String s(Map<String, Object> row, String col) {
        Object v = row.get(col);
        return v == null ? "" : String.valueOf(v);
    }

    public static long l(Map<String, Object> row, String col) {
        Object v = row.get(col);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v == null) return 0;
        try { return Long.parseLong(String.valueOf(v).trim()); } catch (Exception e) { return 0; }
    }

    public static int i(Map<String, Object> row, String col) { return (int) l(row, col); }

    public static boolean b(Map<String, Object> row, String col) { return l(row, col) != 0; }

    /** "(1,2,3)" for an IN (...) list. Only real numbers can get in. */
    public static String inList(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) return "(NULL)";
        StringBuilder sb = new StringBuilder("(");
        for (Long id : ids) {
            if (sb.length() > 1) sb.append(',');
            sb.append(id.longValue());
        }
        return sb.append(')').toString();
    }

    // ------------------------------------------------------------------ binding
    /** Replace each ? (outside quotes) by a safe SQL literal. */
    static String bind(String sql, Object[] params) {
        StringBuilder out = new StringBuilder(sql.length() + 32);
        int p = 0;
        boolean inQuote = false;
        String t = sql.trim();
        while (t.endsWith(";")) t = t.substring(0, t.length() - 1).trim();
        for (int k = 0; k < t.length(); k++) {
            char c = t.charAt(k);
            if (c == '\'') inQuote = !inQuote;
            if (c == '?' && !inQuote) {
                if (p >= params.length) throw new IllegalArgumentException("Too few SQL parameters");
                out.append(literal(params[p++]));
            } else {
                out.append(c);
            }
        }
        if (p != params.length) throw new IllegalArgumentException("Too many SQL parameters");
        return out.toString();
    }

    static String literal(Object v) {
        if (v == null) return "NULL";
        if (v instanceof Boolean) return ((Boolean) v) ? "1" : "0";
        if (v instanceof Integer || v instanceof Long || v instanceof Short || v instanceof Byte)
            return String.valueOf(((Number) v).longValue());
        if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            if (Double.isNaN(d) || Double.isInfinite(d)) throw new IllegalArgumentException("Bad number");
            return String.valueOf(d);
        }
        String s = String.valueOf(v);
        StringBuilder sb = new StringBuilder(s.length() + 2).append('\'');
        for (int k = 0; k < s.length(); k++) {
            char c = s.charAt(k);
            if (c == 0) continue;                 // NUL would cut the text
            if (c == '\'') sb.append("''");
            else sb.append(c);
        }
        return sb.append('\'').toString();
    }

    // ------------------------------------------------------------------ running sqlite3
    private static List<Map<String, Object>> lastRows(String output) {
        List<Object> chunks = JsonUtil.parseMany(output);
        if (chunks.isEmpty()) return new ArrayList<>();
        Object last = chunks.get(chunks.size() - 1);
        List<Map<String, Object>> rows = new ArrayList<>();
        if (last instanceof List) {
            for (Object o : (List<?>) last) {
                @SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) o;
                rows.add(m);
            }
        }
        return rows;
    }

    /** Runs a script through "sqlite3 -bail -batch -json database.db" and returns stdout. */
    static String run(String script) {
        if (dbFile == null) throw new DbException("Database is not initialised", false);
        synchronized (LOCK) {
            List<String> cmd = new ArrayList<>();
            cmd.add(exe);
            cmd.add("-bail");
            cmd.add("-batch");
            cmd.add("-json");
            cmd.add("-cmd");
            cmd.add(".timeout 8000");
            cmd.add(dbFile.getPath());   // ProcessBuilder passes the path as one argument: spaces are fine on Windows
            Process p = null;
            try {
                p = new ProcessBuilder(cmd).start();
                final ByteArrayOutputStream out = new ByteArrayOutputStream();
                final ByteArrayOutputStream err = new ByteArrayOutputStream();
                Thread tOut = pump(p.getInputStream(), out);
                Thread tErr = pump(p.getErrorStream(), err);
                try (OutputStream in = p.getOutputStream()) {
                    in.write(("PRAGMA foreign_keys = ON;\n" + script + "\n").getBytes(StandardCharsets.UTF_8));
                } catch (java.io.IOException ignore) {
                    // sqlite3 may exit early on an error; the exit code below tells the story
                }
                if (!p.waitFor(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    throw new DbException("Database timeout", false);
                }
                tOut.join(5000);
                tErr.join(5000);
                if (p.exitValue() != 0) {
                    String e = new String(err.toByteArray(), StandardCharsets.UTF_8);
                    boolean constraint = e.contains("constraint failed");
                    // Log the first line only: it never contains the submitted values.
                    String first = e.lines().findFirst().orElse("unknown error");
                    System.err.println("CampusReview DB error: " + first);
                    throw new DbException("Database error", constraint);
                }
                return new String(out.toByteArray(), StandardCharsets.UTF_8);
            } catch (DbException e) {
                throw e;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new DbException("Database interrupted", false);
            } catch (Exception e) {
                throw new DbException("Cannot run sqlite3", false);
            } finally {
                if (p != null && p.isAlive()) p.destroyForcibly();
            }
        }
    }

    private static Thread pump(final InputStream in, final ByteArrayOutputStream sink) {
        Thread t = new Thread(() -> {
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) sink.write(buf, 0, n);
            } catch (Exception ignore) { /* process ended */ }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }
}
