# CampusReview – Anonymous University Teacher Review System

A university web application where students evaluate their teachers **anonymously**, and the Department Head can see **who took part** but never **who wrote what**.

Built only with raw technologies: a Java backend on Apache Tomcat 10.1 (Java classes reached through four-line JSON `.jsp` endpoints), SQLite through the `sqlite3` command-line program (`ProcessBuilder`, no JDBC), a frontend of **pure HTML/CSS/JavaScript (no Java in any page)**, hand-written SMTP and JSON code. No framework, no third-party JAR, no Maven/Gradle/Node, no CDN.

> **Honest status:** see [Testing status](#testing-status) – the code was compiled and tested on Linux with JDK 21, real `sqlite3` and a small test server that runs the real Java API classes and a headless Chromium browser. It was **not** run inside a real Tomcat 10.1 or on Windows 11 by the author of this package. Read that section before your demo.

---

## 1. Features

**Department Head** – login/logout/profile · add, edit, activate/deactivate teachers · create batches · import Student IDs + emails (CSV text) · create, edit, publish, delete evaluation forms · assign a form to several batches · dynamic teacher dropdown · opening date, deadline, mandatory/optional · add, edit, delete, reorder questions · participation monitoring · anonymous feedback and rating analytics · CSV export of participation · regenerate / revoke a student's personal link.

**Question types** – Short Text, Long Text, Yes/No, Multiple Choice (dropdown), Radio, Checkbox, Rating 1–5 (custom options, required/optional, ordering).

**Student** – registration (Full Name, Student ID, Email, Password), only approved IDs with the matching e-mail, e-mail verification before activation, login with e-mail + password, dashboard (available / completed / expired), submission history, read-only view of previous answers.

**Personal email links** – one unique link per student and form, sent automatically when the form is published. The link opens a login page with the **Student ID locked**; the student types only the password. The link alone never logs anybody in. Links can expire, be revoked and be regenerated.

**Automation** (`ScheduledExecutorService`, every 2 minutes) – reminders 3 days and 1 day before the deadline (only to students who have not submitted, never twice) · automatic expiry · report e-mail to the Department Head with pending Student IDs and participation statistics · retry of e-mails saved in `data/outbox/`.

**Analytics** – total/active/expired forms, assigned/submitted/pending students, participation %, batch-wise participation, average rating per teacher, rating distribution, question-wise distributions, anonymous written feedback. Charts are plain HTML/CSS/canvas.

---

## 2. Requirements (Windows 11)

| Software | Version | Notes |
|---|---|---|
| JDK | 17 or newer | e.g. Eclipse Temurin 17/21. `javac` must work in Command Prompt. |
| Apache Tomcat | **10.1.x** (zip, "Core") | Needs Jakarta Servlet 6.0. Tomcat 9 will **not** work. |
| SQLite tools | any recent | Download **sqlite-tools-win-x64** from <https://sqlite.org/download.html>, put `sqlite3.exe` in a folder on `PATH`. |

### Installation steps

1. Install the JDK, then check: `java -version` and `javac -version` (both 17+).
2. Unzip Tomcat 10.1, for example to `C:\apache-tomcat-10.1.34`.
3. Set the environment variable (Command Prompt, then **open a new window**):
   ```
   setx CATALINA_HOME "C:\apache-tomcat-10.1.34"
   ```
4. Unzip `sqlite-tools`, e.g. to `C:\sqlite`, and add `C:\sqlite` to `PATH` (Start → "Edit the system environment variables" → Environment Variables → Path → New). Check with `sqlite3 -version`. If you prefer not to change PATH, set `SQLITE3_PATH=C:\sqlite\sqlite3.exe` in `.env`.
5. Unzip `CampusReview.zip` to a folder, e.g. `C:\CampusReview`.

---

## 3. Configuration (`.env`)

```
copy .env.example .env
notepad .env
```

Required (the application **refuses to start** without them):

| Setting | Meaning |
|---|---|
| `CAMPUS_APP_SECRET` | ≥ 32 random characters. Protects response-history keys. **Do not change it later**, or students lose access to their previous answers. |
| `CAMPUS_HEAD_EMAIL`, `CAMPUS_HEAD_PASSWORD` | The Department Head account is created from these on the first start (password ≥ 8 characters with a letter and a digit). |

Generate a secret in PowerShell:
```
-join ((48..57)+(65..90)+(97..122) | Get-Random -Count 48 | % {[char]$_})
```
Real Windows environment variables override `.env`. No password or SMTP credential is stored in the ZIP – `.env` is created by you.

---

## 4. Database setup

Nothing to do by hand. On the first start `Database.java` creates `database\campusreview.db`, runs `database\schema.sql`, and loads `database\seed.sql` once (sample batches `CSE-2022`, `CSE-2023`, 3 teachers and 5 approved students such as `2022001 / student1@example.com`). Set `CAMPUS_LOAD_SEED=false` for an empty system. To start again from scratch, stop the server and delete `database\campusreview.db`.

`seed.sql` contains **no passwords**. The Department Head comes from `.env`.

---

## 5. E-mail setup

* **No SMTP configured (default)** – every e-mail (verification links, invitations, reminders) is saved as a text file in `data\outbox\mail-N.txt`. Open the file and copy the link. This is perfect for a classroom demo.
* **With SMTP** – fill these in `.env`: `SMTP_HOST`, `SMTP_PORT` (587 = STARTTLS, 465 = SSL), `SMTP_SECURITY` (`STARTTLS`, `SSL`, `NONE`), `SMTP_USER`, `SMTP_PASS`, `SMTP_FROM`. For Gmail/Outlook use an *app password*.
* If sending fails, the message stays in `data\outbox\` and the scheduler retries every 2 minutes (up to 10 attempts). Delivery status is visible on the Department Head dashboard ("Recent emails").
* Set `CAMPUS_BASE_URL` to the address students use (default `http://localhost:8080`); it is used inside e-mailed links.

---

## 6. Build and run

```
cd C:\CampusReview
build.bat
run.bat
```

Open <http://localhost:8080>. Stop with **Ctrl+C**. `build.bat` checks the required files, compiles `src\com\campusreview\*.java` against `%CATALINA_HOME%\lib\servlet-api.jar` into `webapp\WEB-INF\classes`. `run.bat` prepares a private Tomcat instance in the `tomcat\` folder (nothing is installed into your Tomcat folder) and starts it. To use another port: `set CAMPUS_PORT=9090` before `run.bat` (and update `CAMPUS_BASE_URL`).

By default Tomcat listens on `127.0.0.1` only. Edit `tomcat\conf\server.xml` to expose it on a network – and then put HTTPS in front and set `CAMPUS_COOKIE_SECURE=true`.

---

## 7. Quick demo script (5 minutes)

1. Log in as the Department Head (`CAMPUS_HEAD_EMAIL` / `CAMPUS_HEAD_PASSWORD`).
2. **Registration:** open `/register.html`, register `2022001` with `student1@example.com` (and 2022002, 2022003). Open the verification link from `data\outbox\`. (To use real IDs, import them under *Batches & Students*.)
3. **Form:** *Evaluation Forms → New form*: pick batch `CSE-2022`, add teachers with the dropdown, set a deadline, add questions, **Publish**.
4. Open `data\outbox\` – each student has an invitation with a personal link. Open it: the Student ID is locked, enter the password.
5. Submit the evaluation as three students, then look at *Participation & Results*: participation shows **who** submitted; the anonymous tab shows the answers **without any identity**. Results of a teacher stay hidden until `CAMPUS_MIN_RESPONSES` (default 3) responses exist.

---

## 8. How anonymity works

| Table | Contains | Never contains |
|---|---|---|
| `participation` | `student_id`, `form_id`, `status`, `submitted_at` | answers |
| `responses` | random `id`, `form_id`, `teacher_id`, `answers`, **date only** | student id, e-mail, user id, IP, session id, link token |
| `response_keys` | `HMAC-SHA256(secret, historyKey:form:teacher)` → response id | the key itself, any identity |
| `student_receipts` | `student_id`, `form_id`, random `history_key` – **read only by the student's own pages** | – |

* Department Head pages, JSON/CSV exports and analytics read `participation` **or** `responses` – never both in one query. The participation CSV contains no answers.
* Answers are written in one transaction with the participation row; a `UNIQUE(student_id, form_id)` constraint blocks double submission; the deadline is checked on the server.
* A student sees previous answers by computing the HMAC of their own random key – the `responses` table has no student reference to follow.
* Answers are shown to the Head in random order; `responses` uses random ids and `WITHOUT ROWID` so row order does not reveal submission order.
* No request parameters, tokens or answers are written to logs; Tomcat access logging is not enabled in `tomcat\conf\server.xml`.

### Limitations of the anonymity (please read)

Anonymity here is **strong against the Department Head using the application**, but it is not absolute:

1. **Whoever controls the server can de-anonymise.** The database file plus `CAMPUS_APP_SECRET` is enough to join `student_receipts` → `response_keys` → `responses`. The Department Head account is an application user; the person who administers the computer is a different (and more powerful) role.
2. **Small groups leak.** If only one or two students of a batch submit, or a teacher has few reviewers, the Head can guess. The 3-response threshold reduces this but cannot remove it.
3. **Participation timestamps vs. response dates.** `participation.submitted_at` has the exact time, `responses.submission_date` only the day. With very few submissions per day they can still be correlated by elimination.
4. **Writing style and content.** Free text can identify its author ("as the only left-handed student…"). Students should be told not to include identifying details.
5. **Database forensics.** SQLite free pages and backups may reveal insertion order; the random ids only hide order inside normal queries.
6. **Personal-link tokens** appear in the invitation e-mail and in the browser URL while the login page is open (never in the anonymous tables). Mail servers see who received which invitation.
7. **Who participated is intentionally visible** to the Head (required by the specification).

---

## 9. Security summary

PBKDF2WithHmacSHA256 (210,000 iterations, random 16-byte salt) · random 256-bit session and link tokens, only **SHA-256 hashes stored** · `HttpOnly; SameSite=Lax` cookies (`Secure` when `CAMPUS_COOKIE_SECURE=true`) · database-backed sessions (2 h idle, 8 h max), new session at every login · CSRF token on every POST (separate pre-login token for login/registration) · role checks on every protected page · login rate limiting (5 failures per account and 25 per IP per 15 minutes) with a constant-time answer for unknown accounts · all output HTML-escaped; strict Content-Security-Policy (no inline script or style), `X-Frame-Options`, `X-Content-Type-Options`, `Referrer-Policy` · SQL values are bound by `Database.bind()` (quotes doubled, numbers checked) – no user text is ever concatenated into SQL · CSV export protects against formula injection · e-mail header injection blocked · generic error pages (no stack traces, no SQL errors) · refuses to start without `CAMPUS_APP_SECRET`.

---

### Forgot password
*Log in -> Forgot your password?* Enter the account e-mail (student or Department Head). If the account exists, a one-hour, single-use link is e-mailed (saved in `data\outbox` when SMTP is not set). The page never reveals whether an e-mail has an account. After the new password is set, every session of that account is logged out. Reset requests are rate limited.

### Re-opening an expired form
*Evaluation forms -> (expired form) -> Re-open*: choose a new deadline. The form becomes active again, students who have **not** submitted receive a new personal link by e-mail (old links stop working), students who already submitted are not contacted, and the 3-day / 1-day reminders start again.

---

## 10. Project structure

**Frontend = pure `.html` + `.css` + `.js`. Backend = Java.** Pages contain no Java code. They load JSON from the backend with `fetch()` and draw it in the browser.

```
CampusReview/
  src/com/campusreview/   BACKEND (Java only)
                          Api, ApiAuth, ApiHead, ApiStudent      -> JSON request handlers
                          Database, Auth, SessionManager, Utils, JsonUtil, EmailService, Scheduler,
                          TeacherManager, BatchManager, FormManager, ReviewManager, AnalyticsManager
                          Config, App, AppListener, Web
  webapp/                 FRONTEND
    index.html login.html register.html head.html student.html review.html error.html
    css/style.css
    js/common.js dashboard.js auth.js head.js student.js review.js
    api/auth.jsp head.jsp student.jsp   (one line each: calls the Java class, prints its JSON)
    WEB-INF/web.xml
  database/               schema.sql  seed.sql   (campusreview.db is created on first start)
  data/outbox/            e-mails waiting to be sent / saved when SMTP is not configured
  tomcat/conf/server.xml  private Tomcat instance configuration used by run.bat
  build.bat  run.bat  .env.example  README.md
```

How a request flows: `login.html` (HTML) -> `js/auth.js` -> `fetch("api/auth.jsp")` -> `ApiAuth.java` -> `Database.java` -> `sqlite3`. No custom servlet class is written: Tomcat itself turns each one-line `api/*.jsp` into the entry point.

`AppListener` is a standard lifecycle **listener** declared in `web.xml` (not a servlet; it handles no requests). It starts the database and the scheduler when Tomcat starts, so reminders run without anyone visiting a page. If your teacher objects to it, delete the `<listener>` block: the app then starts on the first API call instead (reminders only run after that first visit).

---

## 11. Testing status

**Tested by the package author (Linux, JDK 21, `sqlite3` 3.45.1, compiled also with `--release 17`):**
* 74 backend checks (`CoreTest`): registration rules, e-mail verification, PBKDF2 hashes, rate limiting, sessions, teachers/batches/CSV import, form + question lifecycle, personal links, validation, duplicate and late submission, atomic submission, anonymity of stored rows, history through the HMAC key, participation numbers, CSV, expiry notification (once), reminders without duplicates, cascading delete, SQL-injection strings, Unicode.
* 45 browser checks (headless Chromium against a test server running the real Java API classes): head login, all head views, teacher add/edit with XSS text, batch + CSV import, student registration and e-mail verification, form builder with the teacher dropdown (add/remove chips), 5 question types, publish, personal-link login with locked Student ID, wrong password, required-answer validation, submit, read-only own answers, history, role protection (student -> head page/API), CSRF rejection, participation 3/3, CSV with no answers, anonymous results with escaped text, no student IDs in the anonymous tab, phone-width layout, logout, re-opening an expired form from the UI, forgot/reset password from the login page. No JavaScript or CSP errors were logged.
* Earlier (previous package version, same backend): raw SMTP client against a local fake SMTP server (AUTH LOGIN, UTF-8) and outbox retry after an outage.

* Re-open scenario (13 API checks): after the deadline nobody can submit; the Head re-opens with a new deadline; only students who have not submitted get a new link by e-mail (old link revoked); those who submitted are not contacted; reminders restart.

* Forgot-password scenario (13 API checks): same answer for known and unknown e-mails, reset mail only for real accounts, bad/weak/reused token refused, old sessions logged out, old password stops working, rate limit (3 requests per e-mail / 15 min).

**NOT tested – please check these yourself:**
* Running inside a real **Tomcat 10.1**. The test server is my own stand-in, so the four-line `api/*.jsp` files were never compiled by Tomcat's Jasper here (they are tiny and use the same syntax as the earlier version that you ran successfully, but this is unverified).
* **Windows 11**: `build.bat`, `run.bat` and `sqlite3.exe` (the earlier version of these scripts did run on your PC).
* **STARTTLS / SSL** SMTP against a real provider.
* Browsers other than headless Chromium; the Student pages on a real phone.
* Load/concurrency beyond a single user; the scheduler's 2-minute timer itself (its jobs were called directly).

---

## 12. Troubleshooting

| Problem | Fix |
|---|---|
| HTTP 503 "CampusReview cannot start" | Read the message: missing `.env` value, or `sqlite3` not found. |
| `sqlite3 program was not found` | Add `sqlite3.exe` to `PATH` or set `SQLITE3_PATH` in `.env`. |
| `javac` errors about `jakarta.servlet` | `CATALINA_HOME` must point to **Tomcat 10.1** (not 9). |
| "Too many failed attempts" | Wait 15 minutes or restart the server (limits are in memory). |
| Student cannot register | Their Student ID **and** e-mail must be in the batch list (Batches & Students). |
| No e-mail arrives | Look in `data\outbox\` (SMTP not configured, or sending failed). |
