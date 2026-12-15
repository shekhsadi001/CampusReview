package com.campusreview;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** Small helper methods used everywhere. */
public final class Utils {
    private Utils() { }

    /** A message that is safe to show to the user (validation problems etc.). */
    public static class UserError extends RuntimeException {
        public UserError(String message) { super(message); }
    }

    private static final SecureRandom RNG = new SecureRandom();
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final Pattern EMAIL = Pattern.compile("^[A-Za-z0-9._%+'-]{1,64}@[A-Za-z0-9.-]{1,190}\\.[A-Za-z]{2,24}$");
    private static final Pattern STUDENT_ID = Pattern.compile("^[A-Za-z0-9_-]{3,30}$");

    // ---------- time ----------
    public static String now() { return LocalDateTime.now().format(TS); }
    public static String today() { return now().substring(0, 10); }
    public static String nowPlusMinutes(long m) { return LocalDateTime.now().plusMinutes(m).format(TS); }
    public static String nowPlusHours(long h) { return LocalDateTime.now().plusHours(h).format(TS); }

    /** Accepts "2026-12-20T23:59" (datetime-local) or "2026-12-20 23:59[:00]". Returns "yyyy-MM-dd HH:mm:ss". */
    public static String parseDateTime(String s) {
        if (s == null) throw new UserError("Date and time are required.");
        String t = s.trim().replace('T', ' ');
        if (t.length() == 16) t = t + ":00";
        try {
            return LocalDateTime.parse(t, TS).format(TS);
        } catch (Exception e) {
            throw new UserError("Invalid date/time. Use the date picker.");
        }
    }

    /** Value for an <input type="datetime-local">. */
    public static String toInputDateTime(String ts) {
        return ts == null || ts.length() < 16 ? "" : ts.substring(0, 16).replace(' ', 'T');
    }

    public static LocalDateTime toLocal(String ts) { return LocalDateTime.parse(ts, TS); }

    // ---------- output encoding ----------
    /** HTML-encode everything that is printed into a page. */
    public static String esc(Object o) {
        if (o == null) return "";
        String s = String.valueOf(o);
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '&': sb.append("&amp;"); break;
                case '<': sb.append("&lt;"); break;
                case '>': sb.append("&gt;"); break;
                case '"': sb.append("&quot;"); break;
                case '\'': sb.append("&#39;"); break;
                default: sb.append(c);
            }
        }
        return sb.toString();
    }

    public static String urlEnc(String s) { return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8); }

    // ---------- randomness and hashing ----------
    /** Random token as hex text, 'bytes' random bytes long. */
    public static String token(int bytes) {
        byte[] b = new byte[bytes];
        RNG.nextBytes(b);
        return hex(b);
    }

    public static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static String sha256(String s) {
        try {
            return hex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static String hmac(String key, String msg) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return hex(mac.doFinal(msg.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) { throw new IllegalStateException(e); }
    }

    public static boolean safeEquals(String a, String b) {
        if (a == null || b == null) return false;
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    public static int randomInt(int bound) { return RNG.nextInt(bound); }

    // ---------- validation ----------
    public static boolean isEmail(String s) { return s != null && EMAIL.matcher(s).matches(); }
    public static boolean isStudentId(String s) { return s != null && STUDENT_ID.matcher(s).matches(); }

    /** Trim, drop control characters (keeps new lines), limit length. */
    public static String clean(String s, int max) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < s.length() && sb.length() < max; i++) {
            char c = s.charAt(i);
            if (c == '\n' || c == '\t' || (c >= 32 && c != 127)) sb.append(c);
        }
        return sb.toString().trim();
    }

    public static long toLong(String s, long def) {
        try { return Long.parseLong(s.trim()); } catch (Exception e) { return def; }
    }

    public static void checkPassword(String pw) {
        if (pw == null || pw.length() < 8 || pw.length() > 128)
            throw new UserError("Password must be 8 to 128 characters long.");
        boolean letter = false, digit = false;
        for (char c : pw.toCharArray()) {
            if (Character.isLetter(c)) letter = true;
            if (Character.isDigit(c)) digit = true;
        }
        if (!letter || !digit) throw new UserError("Password must contain at least one letter and one digit.");
    }

    // ---------- CSV ----------
    /** Quote one CSV cell; also stops spreadsheet formula injection. */
    public static String csvCell(Object o) {
        String s = o == null ? "" : String.valueOf(o);
        if (!s.isEmpty() && "=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
