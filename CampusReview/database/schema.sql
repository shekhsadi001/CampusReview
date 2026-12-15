-- CampusReview database schema (SQLite).
-- Safe to run many times: every statement uses IF NOT EXISTS.

PRAGMA foreign_keys = ON;

CREATE TABLE IF NOT EXISTS settings (
    key   TEXT PRIMARY KEY,
    value TEXT
);

CREATE TABLE IF NOT EXISTS batches (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    name       TEXT NOT NULL UNIQUE,
    year       INTEGER,
    active     INTEGER NOT NULL DEFAULT 1,
    created_at TEXT NOT NULL
);

-- Student IDs + emails imported by the Department Head. Only these can register.
CREATE TABLE IF NOT EXISTS approved_students (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    batch_id   INTEGER NOT NULL REFERENCES batches(id) ON DELETE CASCADE,
    student_id TEXT NOT NULL UNIQUE,
    email      TEXT NOT NULL UNIQUE COLLATE NOCASE,
    registered INTEGER NOT NULL DEFAULT 0,
    added_at   TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS users (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    role          TEXT NOT NULL CHECK (role IN ('DEPARTMENT_HEAD','STUDENT')),
    full_name     TEXT NOT NULL,
    student_id    TEXT UNIQUE,
    email         TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password_hash TEXT NOT NULL,
    status        TEXT NOT NULL CHECK (status IN ('PENDING','ACTIVE','DISABLED')),
    batch_id      INTEGER REFERENCES batches(id),
    created_at    TEXT NOT NULL,
    last_login    TEXT
);

CREATE TABLE IF NOT EXISTS email_tokens (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    purpose    TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    used       INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS sessions (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    token_hash TEXT NOT NULL UNIQUE,
    user_id    INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    csrf_token TEXT NOT NULL,
    created_at TEXT NOT NULL,
    last_seen  TEXT NOT NULL,
    expires_at TEXT NOT NULL,
    flash      TEXT
);

CREATE TABLE IF NOT EXISTS teachers (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    name        TEXT NOT NULL,
    designation TEXT,
    department  TEXT,
    email       TEXT,
    active      INTEGER NOT NULL DEFAULT 1,
    created_at  TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS forms (
    id              INTEGER PRIMARY KEY AUTOINCREMENT,
    title           TEXT NOT NULL,
    description     TEXT,
    opens_at        TEXT NOT NULL,
    deadline        TEXT NOT NULL,
    mandatory       INTEGER NOT NULL DEFAULT 1,
    status          TEXT NOT NULL CHECK (status IN ('DRAFT','PUBLISHED','EXPIRED')),
    created_by      INTEGER REFERENCES users(id),
    created_at      TEXT NOT NULL,
    published_at    TEXT,
    expiry_notified INTEGER NOT NULL DEFAULT 0
);

CREATE TABLE IF NOT EXISTS form_batches (
    form_id  INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    batch_id INTEGER NOT NULL REFERENCES batches(id) ON DELETE CASCADE,
    PRIMARY KEY (form_id, batch_id)
);

CREATE TABLE IF NOT EXISTS form_teachers (
    form_id    INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    teacher_id INTEGER NOT NULL REFERENCES teachers(id),
    PRIMARY KEY (form_id, teacher_id)
);

-- The same questions are asked about every teacher in the form.
CREATE TABLE IF NOT EXISTS questions (
    id       INTEGER PRIMARY KEY AUTOINCREMENT,
    form_id  INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    position INTEGER NOT NULL,
    qtype    TEXT NOT NULL CHECK (qtype IN
             ('SHORT_TEXT','LONG_TEXT','YES_NO','MULTIPLE_CHOICE','RADIO','CHECKBOX','RATING')),
    qtext    TEXT NOT NULL,
    options  TEXT,                       -- JSON array of option strings
    required INTEGER NOT NULL DEFAULT 1
);

-- Personal email links. Only the SHA-256 hash of the token is stored.
CREATE TABLE IF NOT EXISTS personal_links (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    student_id TEXT NOT NULL,
    form_id    INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    token_hash TEXT NOT NULL UNIQUE,
    expires_at TEXT NOT NULL,
    revoked    INTEGER NOT NULL DEFAULT 0,
    created_at TEXT NOT NULL,
    last_used  TEXT
);

-- ---------------------------------------------------------------------------
-- PARTICIPATION TRACKING  (who submitted)  -- knows the student, NOT the answers
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS participation (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    student_id TEXT NOT NULL,
    form_id    INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    status     TEXT NOT NULL CHECK (status IN ('SUBMITTED')),
    submitted_at TEXT NOT NULL,
    UNIQUE (student_id, form_id)
);

-- ---------------------------------------------------------------------------
-- ANONYMOUS RESPONSES  (what was answered) -- knows the answers, NOT the student
-- The id is random and the table is WITHOUT ROWID, so row order does not reveal
-- the order in which students submitted. Only the DATE is stored, not the time.
-- ---------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS responses (
    id              TEXT PRIMARY KEY,
    form_id         INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    teacher_id      INTEGER NOT NULL REFERENCES teachers(id),
    answers         TEXT NOT NULL,
    submission_date TEXT NOT NULL
) WITHOUT ROWID;

-- HMAC-SHA256 hash of the random history key, kept apart from the responses.
CREATE TABLE IF NOT EXISTS response_keys (
    key_hash    TEXT PRIMARY KEY,
    response_id TEXT NOT NULL REFERENCES responses(id) ON DELETE CASCADE
) WITHOUT ROWID;

-- The student's own copy of the random history key (student side only).
-- It is never read by any Department Head page, API or export.
CREATE TABLE IF NOT EXISTS student_receipts (
    student_id  TEXT NOT NULL,
    form_id     INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    history_key TEXT NOT NULL,
    PRIMARY KEY (student_id, form_id)
);

CREATE TABLE IF NOT EXISTS email_log (
    id           INTEGER PRIMARY KEY AUTOINCREMENT,
    recipient    TEXT NOT NULL,
    subject      TEXT NOT NULL,
    kind         TEXT NOT NULL,
    status       TEXT NOT NULL,          -- SENT, QUEUED, FAILED
    attempts     INTEGER NOT NULL DEFAULT 0,
    error        TEXT,
    created_at   TEXT NOT NULL,
    last_attempt TEXT
);

CREATE TABLE IF NOT EXISTS reminder_log (
    student_id TEXT NOT NULL,
    form_id    INTEGER NOT NULL REFERENCES forms(id) ON DELETE CASCADE,
    kind       TEXT NOT NULL,            -- '3D' or '1D'
    sent_at    TEXT NOT NULL,
    PRIMARY KEY (student_id, form_id, kind)
);

CREATE INDEX IF NOT EXISTS idx_users_batch     ON users(batch_id);
CREATE INDEX IF NOT EXISTS idx_questions_form  ON questions(form_id, position);
CREATE INDEX IF NOT EXISTS idx_links_student   ON personal_links(student_id, form_id);
CREATE INDEX IF NOT EXISTS idx_resp_form       ON responses(form_id, teacher_id);
CREATE INDEX IF NOT EXISTS idx_part_form       ON participation(form_id);
