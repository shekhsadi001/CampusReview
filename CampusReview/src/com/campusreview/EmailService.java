package com.campusreview;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Sends email with a hand-written SMTP client on a raw Socket / SSLSocket.
 * If SMTP is not configured or sending fails, the message is saved in data/outbox/
 * and the scheduler retries it later.
 */
public final class EmailService {
    private EmailService() { }

    private static final int MAX_ATTEMPTS = 10;

    // ---------------------------------------------------------------- public API
    public static boolean smtpConfigured() {
        return Config.get("SMTP_HOST") != null && Config.get("SMTP_FROM") != null;
    }

    /** Try to send now. On any problem keep the mail in data/outbox/. Returns SENT or QUEUED. */
    public static String send(String to, String subject, String body, String kind) {
        to = clean(to);
        subject = clean(subject);
        if (!Utils.isEmail(to)) return "FAILED";
        long logId = Database.insert("INSERT INTO email_log(recipient, subject, kind, status, attempts, created_at) VALUES(?,?,?, 'QUEUED', 0, ?)",
                to, subject, kind, Utils.now());
        if (!smtpConfigured()) {
            writeOutbox(logId, to, subject, kind, body);
            Database.exec("UPDATE email_log SET error=? WHERE id=?", "SMTP not configured - saved in data/outbox", logId);
            return "QUEUED";
        }
        try {
            sendSmtp(to, subject, body);
            Database.exec("UPDATE email_log SET status='SENT', attempts=1, last_attempt=?, error=NULL WHERE id=?", Utils.now(), logId);
            return "SENT";
        } catch (Exception e) {
            writeOutbox(logId, to, subject, kind, body);
            Database.exec("UPDATE email_log SET attempts=1, last_attempt=?, error=? WHERE id=?",
                    Utils.now(), shortError(e), logId);
            return "QUEUED";
        }
    }

    /** Called by the scheduler: try to send everything waiting in data/outbox/. */
    public static void retryOutbox() {
        if (!smtpConfigured()) return;
        File[] files = outboxDir().listFiles((d, n) -> n.startsWith("mail-") && n.endsWith(".txt"));
        if (files == null) return;
        for (File f : files) {
            try {
                List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
                String to = "", subject = "", kind = "", logIdText = "";
                int i = 0;
                for (; i < lines.size() && !lines.get(i).isEmpty(); i++) {
                    String l = lines.get(i);
                    if (l.startsWith("To: ")) to = l.substring(4);
                    else if (l.startsWith("Subject: ")) subject = l.substring(9);
                    else if (l.startsWith("Kind: ")) kind = l.substring(6);
                    else if (l.startsWith("LogId: ")) logIdText = l.substring(7);
                }
                StringBuilder body = new StringBuilder();
                for (i = i + 1; i < lines.size(); i++) body.append(lines.get(i)).append('\n');
                long logId = Utils.toLong(logIdText, 0);
                try {
                    sendSmtp(to, subject, body.toString());
                    Files.deleteIfExists(f.toPath());
                    if (logId > 0) Database.exec("UPDATE email_log SET status='SENT', attempts=attempts+1, last_attempt=?, error=NULL WHERE id=?", Utils.now(), logId);
                } catch (Exception e) {
                    if (logId > 0) {
                        Database.exec("UPDATE email_log SET attempts=attempts+1, last_attempt=?, error=? WHERE id=?", Utils.now(), shortError(e), logId);
                        Map<String, Object> r = Database.one("SELECT attempts FROM email_log WHERE id=?", logId);
                        if (r != null && Database.i(r, "attempts") >= MAX_ATTEMPTS) {
                            Database.exec("UPDATE email_log SET status='FAILED' WHERE id=?", logId);
                            Files.move(f.toPath(), new File(f.getPath() + ".failed").toPath());
                        }
                    }
                }
            } catch (Exception e) {
                System.err.println("CampusReview: could not process outbox file " + f.getName());
            }
        }
    }

    public static int outboxCount() {
        File[] files = outboxDir().listFiles((d, n) -> n.startsWith("mail-") && n.endsWith(".txt"));
        return files == null ? 0 : files.length;
    }

    // ---------------------------------------------------------------- outbox files
    private static File outboxDir() {
        File d = new File(Config.home(), "data/outbox");
        if (!d.isDirectory()) d.mkdirs();
        return d;
    }

    private static void writeOutbox(long logId, String to, String subject, String kind, String body) {
        try {
            String text = "To: " + to + "\nSubject: " + subject + "\nKind: " + kind + "\nLogId: " + logId + "\n\n" + body;
            Files.write(new File(outboxDir(), "mail-" + logId + ".txt").toPath(), text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.err.println("CampusReview: cannot write outbox file");
        }
    }

    private static String clean(String s) {
        return s == null ? "" : s.replace("\r", " ").replace("\n", " ").trim();   // stops header injection
    }

    private static String shortError(Exception e) {
        String m = e.getClass().getSimpleName() + ": " + (e.getMessage() == null ? "" : e.getMessage());
        return m.length() > 200 ? m.substring(0, 200) : m;
    }

    // ---------------------------------------------------------------- raw SMTP
    private static BufferedReader in;
    private static BufferedWriter out;

    /** One SMTP conversation. Synchronized because the helper streams above are shared. */
    private static synchronized void sendSmtp(String to, String subject, String body) throws IOException {
        String host = Config.get("SMTP_HOST");
        int port = Config.getInt("SMTP_PORT", 587);
        String security = Config.get("SMTP_SECURITY", port == 465 ? "SSL" : "STARTTLS").toUpperCase();
        String user = Config.get("SMTP_USER");
        String pass = Config.get("SMTP_PASS");
        String from = clean(Config.get("SMTP_FROM"));
        if (!Utils.isEmail(from)) throw new IOException("SMTP_FROM is not a valid address");

        Socket socket = new Socket();
        try {
            socket.connect(new InetSocketAddress(host, port), 15000);
            socket.setSoTimeout(20000);
            if (security.equals("SSL")) socket = tls(socket, host, port);
            open(socket);
            expect(220);
            String helo = "campusreview.local";
            ehlo(helo);
            if (security.equals("STARTTLS")) {
                command("STARTTLS");
                expect(220);
                socket = tls(socket, host, port);
                open(socket);
                ehlo(helo);
            }
            if (user != null && pass != null) {
                command("AUTH LOGIN");
                expect(334);
                command(b64(user));
                expect(334);
                command(b64(pass));
                expect(235);
            }
            command("MAIL FROM:<" + from + ">");
            expect(250);
            command("RCPT TO:<" + to + ">");
            expect(250, 251);
            command("DATA");
            expect(354);
            out.write(buildMessage(from, to, subject, body));
            out.write("\r\n.\r\n");
            out.flush();
            expect(250);
            command("QUIT");
        } finally {
            try { socket.close(); } catch (IOException ignore) { /* closing */ }
        }
    }

    private static Socket tls(Socket plain, String host, int port) throws IOException {
        SSLSocket ssl = (SSLSocket) ((SSLSocketFactory) SSLSocketFactory.getDefault()).createSocket(plain, host, port, true);
        SSLParameters p = ssl.getSSLParameters();
        p.setEndpointIdentificationAlgorithm("HTTPS");   // check the certificate belongs to this host
        ssl.setSSLParameters(p);
        ssl.startHandshake();
        return ssl;
    }

    private static void open(Socket s) throws IOException {
        in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
        out = new BufferedWriter(new OutputStreamWriter(s.getOutputStream(), StandardCharsets.UTF_8));
    }

    private static void ehlo(String name) throws IOException {
        command("EHLO " + name);
        expect(250);
    }

    private static void command(String line) throws IOException {
        out.write(line + "\r\n");
        out.flush();
    }

    /** Reads one (possibly multi-line) reply and checks the status code. */
    private static void expect(int... okCodes) throws IOException {
        int code;
        String line;
        while (true) {
            line = in.readLine();
            if (line == null) throw new IOException("SMTP connection closed");
            if (line.length() < 3) throw new IOException("Bad SMTP reply");
            code = Integer.parseInt(line.substring(0, 3));
            if (line.length() == 3 || line.charAt(3) != '-') break;   // last line of the reply
        }
        for (int ok : okCodes) if (code == ok) return;
        throw new IOException("SMTP replied " + code);
    }

    private static String b64(String s) {
        return Base64.getEncoder().encodeToString(s.getBytes(StandardCharsets.UTF_8));
    }

    private static String buildMessage(String from, String to, String subject, String body) {
        StringBuilder m = new StringBuilder();
        m.append("From: CampusReview <").append(from).append(">\r\n");
        m.append("To: <").append(to).append(">\r\n");
        m.append("Subject: =?UTF-8?B?").append(b64(subject)).append("?=\r\n");
        m.append("Date: ").append(ZonedDateTime.now().format(DateTimeFormatter.RFC_1123_DATE_TIME)).append("\r\n");
        m.append("Message-ID: <").append(Utils.token(12)).append("@campusreview.local>\r\n");
        m.append("MIME-Version: 1.0\r\n");
        m.append("Content-Type: text/plain; charset=UTF-8\r\n");
        m.append("Content-Transfer-Encoding: base64\r\n\r\n");
        // base64 body, 76 characters per line (also makes "dot stuffing" unnecessary)
        String enc = Base64.getEncoder().encodeToString(body.getBytes(StandardCharsets.UTF_8));
        for (int i = 0; i < enc.length(); i += 76) {
            m.append(enc, i, Math.min(enc.length(), i + 76));
            if (i + 76 < enc.length()) m.append("\r\n");
        }
        return m.toString();
    }

    /** Last emails, for the Department Head "email status" panel. */
    public static List<Map<String, Object>> recent(int limit) {
        List<Map<String, Object>> rows = Database.query(
                "SELECT id, recipient, subject, kind, status, attempts, created_at, error FROM email_log ORDER BY id DESC LIMIT ?", limit);
        return rows == null ? new ArrayList<>() : rows;
    }
}
