-- Sample data, loaded once on first start (set CAMPUS_LOAD_SEED=false to skip).
-- No user accounts are created here: the Department Head account is created from
-- CAMPUS_HEAD_EMAIL / CAMPUS_HEAD_PASSWORD so no password is stored in this file.

INSERT OR IGNORE INTO batches (id, name, year, active, created_at) VALUES
  (1, 'CSE-2022', 2022, 1, datetime('now','localtime')),
  (2, 'CSE-2023', 2023, 1, datetime('now','localtime'));

INSERT OR IGNORE INTO teachers (id, name, designation, department, email, active, created_at) VALUES
  (1, 'Dr. Rahim Uddin',  'Professor',          'CSE', 'rahim@example.edu',  1, datetime('now','localtime')),
  (2, 'Ms. Nusrat Jahan', 'Assistant Professor','CSE', 'nusrat@example.edu', 1, datetime('now','localtime')),
  (3, 'Mr. Kamal Hossain','Lecturer',           'CSE', 'kamal@example.edu',  1, datetime('now','localtime'));

-- Sample approved students (use any of these to try registration in a demo).
INSERT OR IGNORE INTO approved_students (batch_id, student_id, email, registered, added_at) VALUES
  (1, '2022001', 'student1@example.com', 0, datetime('now','localtime')),
  (1, '2022002', 'student2@example.com', 0, datetime('now','localtime')),
  (1, '2022003', 'student3@example.com', 0, datetime('now','localtime')),
  (2, '2023001', 'student4@example.com', 0, datetime('now','localtime')),
  (2, '2023002', 'student5@example.com', 0, datetime('now','localtime'));
