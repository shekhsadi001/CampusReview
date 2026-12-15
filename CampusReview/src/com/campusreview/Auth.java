package com.campusreview;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Passwords, registration, email verification, login, rate limiting and personal links. */
public final class Auth {
    private Auth() { }

    private static final int ITERATIONS = 210_000;
    private static final SecureRandom RNG = new SecureRandom();

    // ====================================================== passwords (PBKDF2WithHmacSHA256)
    public static String hashPassword(String password) {
        byte[] salt = new byte[16];
        RNG.nextBytes(salt);
        byte[] hash = pbkdf2(password, salt, ITERATIONS);
        return "pbkdf2_sha256$" + ITERATIONS + "$" + Base64.getEncoder().encodeToString(salt)
                + "$" + Base64.getEncoder().encodeToString(hash);
    }

    public static boolean verifyPassword(String password, String stored) {
        try {
            String[] parts = stored.split("\\$");
            if (parts.length != 4 || !parts[0].equals("pbkdf2_sha256")) return false;
            int iterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getDecoder().decode(parts[2]);
            byte[] expected = Base64.getDecoder().decode(parts[3]);
            return MessageDigest.isEqual(expected, pbkdf2(password, salt, iterations));
        } catch (Exception e) {
            return false;
        }
    }

    private static byte[] pbkdf2(String password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException("PBKDF2 not available", e);
        }
    }

    /** Used when the account does not exist, so the answer takes the same time. */
    private static final String DUMMY_HASH = hashPassword("dummy-password-for-timing-1");

    // ====================================================== Department Head account
    /** Creates the Department Head from CAMPUS_HEAD_EMAIL / CAMPUS_HEAD_PASSWORD on first start. */
    public static void ensureHead() {
        Map<String, Object> existing = Database.one("SELECT id FROM users WHERE role='DEPARTMENT_HEAD'");
        if (existing != null) return;
        String email = Config.get("CAMPUS_HEAD_EMAIL");
        String password = Config.get("CAMPUS_HEAD_PASSWORD");
        if (email == null || password == null)
            throw new IllegalStateException("CAMPUS_HEAD_EMAIL and CAMPUS_HEAD_PASSWORD are required for the first start");
        if (!Utils.isEmail(email)) throw new IllegalStateException("CAMPUS_HEAD_EMAIL is not a valid email address");
        Utils.checkPassword(password);
        Database.insert("INSERT INTO users(role, full_name, email, password_hash, status, created_at) "
                + "VALUES('DEPARTMENT_HEAD', ?, ?, ?, 'ACTIVE', ?)",
                Utils.clean(Config.get("CAMPUS_HEAD_NAME", "Department Head"), 100), email.trim(),
                hashPassword(password), Utils.now());
    }

    // ====================================================== registration
    /** Student registration. Sends a verification email. Returns a message for the user. */
    public static String register(String fullName, String studentId, String email, String password, String baseUrl) {
        fullName = Utils.clean(fullName, 100);
        studentId = Utils.clean(studentId, 30);
        email = Utils.clean(email, 254).toLowerCase();
        if (fullName.length() < 2) throw new Utils.UserError("Please enter your full name.");
        if (!Utils.isStudentId(studentId)) throw new Utils.UserError("Student ID may contain letters, digits, - and _ only.");
        if (!Utils.isEmail(email)) throw new Utils.UserError("Please enter a valid email address.");
        Utils.checkPassword(password);

        Map<String, Object> approved = Database.one(
                "SELECT * FROM approved_students WHERE student_id = ? AND email = ?", studentId, email);
        if (approved == null)
            throw new Utils.UserError("This Student ID and email are not on the approved list. "
                    + "Use the email address registered with your department.");
        if (Database.b(approved, "registered"))
            throw new Utils.UserError("This Student ID is already registered. Please log in.");

        long userId;
        Map<String, Object> existing = Database.one("SELECT id, status FROM users WHERE student_id = ?", studentId);
        String hash = hashPassword(password);
        if (existing != null) {
            // An earlier registration that was never verified: replace it.
            userId = Database.l(existing, "id");
            Database.exec("UPDATE users SET full_name=?, email=?, password_hash=?, batch_id=? WHERE id=?",
                    fullName, email, hash, Database.l(approved, "batch_id"), userId);
            Database.exec("DELETE FROM email_tokens WHERE user_id=? AND purpose='VERIFY'", userId);
        } else {
            if (Database.one("SELECT id FROM users WHERE email = ?", email) != null)
                throw new Utils.UserError("This email address is already in use.");
            userId = Database.insert("INSERT INTO users(role, full_name, student_id, email, password_hash, status, batch_id, created_at) "
                    + "VALUES('STUDENT', ?, ?, ?, ?, 'PENDING', ?, ?)",
                    fullName, studentId, email, hash, Database.l(approved, "batch_id"), Utils.now());
        }
        sendVerification(userId, fullName, email, baseUrl);
        return "Registration received. We sent a verification link to " + email + ". Open it to activate your account.";
    }

    private static void sendVerification(long userId, String name, String email, String baseUrl) {
        String raw = Utils.token(32);
        Database.insert("INSERT INTO email_tokens(user_id, token_hash, purpose, expires_at) VALUES(?, ?, 'VERIFY', ?)",
                userId, Utils.sha256(raw), Utils.nowPlusHours(24));
        String link = baseUrl + "/register.html?verify=" + raw;
        EmailService.send(email, "CampusReview: verify your email",
                "Hello " + name + ",\n\nPlease verify your email address to activate your CampusReview account:\n\n"
                        + link + "\n\nThis link works once and expires in 24 hours.\n"
                        + "If you did not register, ignore this message.\n", "VERIFY");
    }

    /** Resend the verification email (same answer whether or not the account exists). */
    public static void resendVerification(String email, String baseUrl) {
        email = Utils.clean(email, 254).toLowerCase();
        Map<String, Object> u = Database.one("SELECT id, full_name FROM users WHERE email=? AND status='PENDING' AND role='STUDENT'", email);
        if (u == null) return;
        Database.exec("DELETE FROM email_tokens WHERE user_id=? AND purpose='VERIFY'", Database.l(u, "id"));
        sendVerification(Database.l(u, "id"), Database.s(u, "full_name"), email, baseUrl);
    }

    /** Activate the account that belongs to this email token. */
    public static boolean verifyEmail(String rawToken) {
        if (rawToken == null || rawToken.length() < 20) return false;
        Map<String, Object> t = Database.one(
                "SELECT id, user_id FROM email_tokens WHERE token_hash=? AND purpose='VERIFY' AND used=0 AND expires_at > ?",
                Utils.sha256(rawToken), Utils.now());
        if (t == null) return false;
        long userId = Database.l(t, "user_id");
        Map<String, Object> u = Database.one("SELECT student_id FROM users WHERE id=?", userId);
        if (u == null) return false;
        Database.tx()
                .add("UPDATE email_tokens SET used=1 WHERE id=?", Database.l(t, "id"))
                .add("UPDATE users SET status='ACTIVE' WHERE id=?", userId)
                .add("UPDATE approved_students SET registered=1 WHERE student_id=?", Database.s(u, "student_id"))
                .commit();
        return true;
    }

    // ====================================================== login + rate limiting
    private static final Map<String, long[]> ATTEMPTS = new ConcurrentHashMap<>();  // key -> {failures, windowStartMillis}
    private static final long WINDOW_MS = 15 * 60 * 1000L;

    private static void checkLimit(String key, int max) {
        long[] a = ATTEMPTS.get(key);
        if (a == null) return;
        long now = System.currentTimeMillis();
        if (now - a[1] > WINDOW_MS) { ATTEMPTS.remove(key); return; }
        if (a[0] >= max) {
            long mins = Math.max(1, (WINDOW_MS - (now - a[1])) / 60000 + 1);
            throw new Utils.UserError("Too many failed attempts. Please try again in " + mins + " minute(s).");
        }
    }

    private static void recordFailure(String key) {
        long now = System.currentTimeMillis();
        ATTEMPTS.merge(key, new long[]{1, now}, (old, fresh) -> {
            if (now - old[1] > WINDOW_MS) return fresh;
            old[0]++;
            return old;
        });
    }

    /** Normal login with email + password. Returns the user row, or throws UserError. */
    public static Map<String, Object> login(String email, String password, String ip) {
        email = Utils.clean(email, 254).toLowerCase();
        String keyUser = "u:" + email, keyIp = "i:" + ip;
        checkLimit(keyUser, 5);
        checkLimit(keyIp, 25);
        Map<String, Object> u = Database.one("SELECT * FROM users WHERE email = ?", email);
        return finishLogin(u, password, keyUser, keyIp);
    }

    /** Login from a personal email link: the link only tells us WHICH student, the password proves WHO. */
    public static Map<String, Object> loginWithLink(String rawToken, String password, String ip) {
        Map<String, Object> link = findLink(rawToken);
        if (link == null || link.get("problem") != null)
            throw new Utils.UserError("This personal link is not valid any more. Log in with your email and password.");
        String sid = Database.s(link, "student_id");
        String keyUser = "s:" + sid, keyIp = "i:" + ip;
        checkLimit(keyUser, 5);
        checkLimit(keyIp, 25);
        Map<String, Object> u = Database.one("SELECT * FROM users WHERE student_id = ? AND role='STUDENT'", sid);
        Map<String, Object> user = finishLogin(u, password, keyUser, keyIp);
        Database.exec("UPDATE personal_links SET last_used=? WHERE id=?", Utils.now(), Database.l(link, "id"));
        user.put("link_form_id", Database.l(link, "form_id"));
        return user;
    }

    private static Map<String, Object> finishLogin(Map<String, Object> u, String password, String keyUser, String keyIp) {
        boolean ok = verifyPassword(password == null ? "" : password, u == null ? DUMMY_HASH : Database.s(u, "password_hash"));
        if (u == null || !ok) {
            recordFailure(keyUser);
            recordFailure(keyIp);
            throw new Utils.UserError("Invalid email or password.");
        }
        String status = Database.s(u, "status");
        if (status.equals("PENDING"))
            throw new Utils.UserError("Please verify your email address first. Check your inbox for the verification link.");
        if (!status.equals("ACTIVE")) throw new Utils.UserError("This account is disabled.");
        ATTEMPTS.remove(keyUser);
        Database.exec("UPDATE users SET last_login=? WHERE id=?", Utils.now(), Database.l(u, "id"));
        return u;
    }

    // ====================================================== profile
    public static void updateProfile(long userId, String fullName, String email) {
        fullName = Utils.clean(fullName, 100);
        email = Utils.clean(email, 254).toLowerCase();
        if (fullName.length() < 2) throw new Utils.UserError("Please enter your name.");
        if (!Utils.isEmail(email)) throw new Utils.UserError("Please enter a valid email address.");
        if (Database.one("SELECT id FROM users WHERE email=? AND id<>?", email, userId) != null)
            throw new Utils.UserError("This email address is already in use.");
        Database.exec("UPDATE users SET full_name=?, email=? WHERE id=?", fullName, email, userId);
    }

    // ====================================================== forgotten password
    /** Sends a reset link if an active account has this email. The caller always shows the same answer. */
    public static void requestPasswordReset(String email, String ip, String baseUrl) {
        email = Utils.clean(email, 254).toLowerCase();
        String keyMail = "r:" + email, keyIp = "ri:" + ip;
        try { checkLimit(keyMail, 3); checkLimit(keyIp, 10); }
        catch (Utils.UserError e) { throw new Utils.UserError("Too many reset requests. Please try again in a few minutes."); }
        recordFailure(keyMail);      // every request counts, whether or not the account exists
        recordFailure(keyIp);
        if (!Utils.isEmail(email)) return;
        Map<String, Object> u = Database.one("SELECT id, full_name FROM users WHERE email=? AND status='ACTIVE'", email);
        if (u == null) return;
        long userId = Database.l(u, "id");
        Database.exec("DELETE FROM email_tokens WHERE user_id=? AND purpose='RESET'", userId);
        String raw = Utils.token(32);
        Database.insert("INSERT INTO email_tokens(user_id, token_hash, purpose, expires_at) VALUES(?, ?, 'RESET', ?)",
                userId, Utils.sha256(raw), Utils.nowPlusHours(1));
        EmailService.send(email, "CampusReview: reset your password",
                "Hello " + Database.s(u, "full_name") + ",\n\nSomeone asked to reset the password of your CampusReview account.\n"
                        + "To choose a new password open this link:\n\n" + baseUrl + "/forgot.html?reset=" + raw
                        + "\n\nThe link works once and expires in 1 hour.\nIf this was not you, ignore this message: your password stays the same.\n", "RESET");
    }

    /** Is this reset token still usable? */
    public static boolean resetTokenValid(String raw) {
        if (raw == null || raw.length() < 20) return false;
        return Database.one("SELECT id FROM email_tokens WHERE token_hash=? AND purpose='RESET' AND used=0 AND expires_at > ?",
                Utils.sha256(raw), Utils.now()) != null;
    }

    /** Sets the new password, burns the token and logs the account out everywhere. */
    public static void resetPassword(String raw, String next) {
        if (!resetTokenValid(raw)) throw new Utils.UserError("This reset link is invalid, already used or expired. Request a new one.");
        Utils.checkPassword(next);
        Map<String, Object> t = Database.one("SELECT id, user_id FROM email_tokens WHERE token_hash=? AND purpose='RESET'", Utils.sha256(raw));
        long userId = Database.l(t, "user_id");
        Database.tx()
                .add("UPDATE email_tokens SET used=1 WHERE user_id=? AND purpose='RESET'", userId)
                .add("UPDATE users SET password_hash=? WHERE id=? AND status='ACTIVE'", hashPassword(next), userId)
                .add("DELETE FROM sessions WHERE user_id=?", userId)
                .commit();
    }

    public static void changePassword(long userId, String current, String next) {
        Map<String, Object> u = Database.one("SELECT password_hash FROM users WHERE id=?", userId);
        if (u == null || !verifyPassword(current == null ? "" : current, Database.s(u, "password_hash")))
            throw new Utils.UserError("Current password is wrong.");
        Utils.checkPassword(next);
        Database.exec("UPDATE users SET password_hash=? WHERE id=?", hashPassword(next), userId);
        Database.exec("DELETE FROM sessions WHERE user_id=?", userId);   // log out everywhere
    }

    // ====================================================== personal links
    /** Creates a link token for one student and one form. Only the hash is stored. */
    public static String createPersonalLink(String studentId, long formId, String expiresAt) {
        String raw = Utils.token(32);
        Database.insert("INSERT INTO personal_links(student_id, form_id, token_hash, expires_at, revoked, created_at) VALUES(?,?,?,?,0,?)",
                studentId, formId, Utils.sha256(raw), expiresAt, Utils.now());
        return raw;
    }

    /**
     * Looks a link up. Returns null when the token is unknown. Otherwise returns the row;
     * key "problem" is null for a usable link, or a short reason (revoked, expired, closed).
     */
    public static Map<String, Object> findLink(String rawToken) {
        if (rawToken == null || rawToken.length() < 20 || rawToken.length() > 200) return null;
        Map<String, Object> row = Database.one(
                "SELECT l.id, l.student_id, l.form_id, l.expires_at, l.revoked, f.status AS form_status, f.deadline "
                        + "FROM personal_links l JOIN forms f ON f.id = l.form_id WHERE l.token_hash = ?",
                Utils.sha256(rawToken));
        if (row == null) return null;
        String problem = null;
        if (Database.b(row, "revoked")) problem = "revoked";
        else if (Database.s(row, "expires_at").compareTo(Utils.now()) <= 0) problem = "expired";
        else if (!Database.s(row, "form_status").equals("PUBLISHED")) problem = "closed";
        row.put("problem", problem);
        return row;
    }

    public static void revokeLinks(String studentId, long formId) {
        Database.exec("UPDATE personal_links SET revoked=1 WHERE student_id=? AND form_id=?", studentId, formId);
    }

    public static void revokeAllLinks(long formId) {
        Database.exec("UPDATE personal_links SET revoked=1 WHERE form_id=?", formId);
    }
}
