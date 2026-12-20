CREATE TABLE IF NOT EXISTS helpers (
  id TEXT PRIMARY KEY,
  name TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS settings (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS churches (
  id TEXT PRIMARY KEY,
  code TEXT NOT NULL UNIQUE,
  name TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS services (
  id TEXT PRIMARY KEY,
  church_id TEXT NOT NULL,
  name TEXT NOT NULL,
  weekday INTEGER NOT NULL,
  start_time TEXT NOT NULL,
  sort_order INTEGER NOT NULL,
  FOREIGN KEY (church_id) REFERENCES churches(id)
);

CREATE TABLE IF NOT EXISTS people (
  id TEXT PRIMARY KEY,
  church_id TEXT NOT NULL,
  first_name TEXT NOT NULL,
  family_name TEXT NOT NULL,
  last_name TEXT,
  created_at TEXT NOT NULL,
  removed_at TEXT,
  FOREIGN KEY (church_id) REFERENCES churches(id)
);

CREATE TABLE IF NOT EXISTS attendance_sessions (
  id TEXT PRIMARY KEY,
  church_id TEXT NOT NULL,
  service_id TEXT NOT NULL,
  service_date TEXT NOT NULL,
  closed_at TEXT,
  closed_by_helper_id TEXT,
  email_attempted_at TEXT,
  UNIQUE (church_id, service_id, service_date),
  FOREIGN KEY (church_id) REFERENCES churches(id),
  FOREIGN KEY (service_id) REFERENCES services(id)
);

CREATE TABLE IF NOT EXISTS marks (
  session_id TEXT NOT NULL,
  person_id TEXT NOT NULL,
  helper_id TEXT NOT NULL,
  marked_at TEXT NOT NULL,
  PRIMARY KEY (session_id, person_id),
  FOREIGN KEY (session_id) REFERENCES attendance_sessions(id),
  FOREIGN KEY (person_id) REFERENCES people(id),
  FOREIGN KEY (helper_id) REFERENCES helpers(id)
);

CREATE TABLE IF NOT EXISTS auth_tokens (
  token TEXT PRIMARY KEY,
  helper_id TEXT NOT NULL,
  created_at TEXT NOT NULL,
  FOREIGN KEY (helper_id) REFERENCES helpers(id)
);

CREATE TABLE IF NOT EXISTS processed_ops (
  op_id TEXT PRIMARY KEY,
  helper_id TEXT,
  processed_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS monthly_backups (
  year_month TEXT PRIMARY KEY,
  backed_up_at TEXT NOT NULL,
  path TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_people_church ON people(church_id, family_name, first_name);
CREATE INDEX IF NOT EXISTS idx_marks_session ON marks(session_id);
