import sqlite3
import uuid
from pathlib import Path

from . import config
from .passwords import hash_password
from .timeutil import now_iso


SCHEMA_PATH = Path(__file__).with_name("schema.sql")

INITIAL_HELPERS = [
    "Alice",
    "Leigh",
    "Matthew",
    "Luke",
    "Andrew",
    "Melissa",
    "Angela",
]

CHURCHES = [
    ("flbc", "FLBC", "Fort Lauderdale Baptist Church"),
    ("mbbc", "MBBC", "Miami Beach Baptist Church"),
]

# weekday: Monday=0 ... Sunday=6
SERVICES = [
    ("flbc-sunday-school", "flbc", "Sunday School", 6, "10:00", 1),
    ("flbc-sunday-morning", "flbc", "Sunday Morning", 6, "11:00", 2),
    ("flbc-sunday-evening", "flbc", "Sunday Evening", 6, "18:00", 3),
    ("flbc-wednesday-evening", "flbc", "Wednesday Evening", 2, "19:00", 4),
    ("mbbc-sunday-afternoon", "mbbc", "Sunday Afternoon", 6, "14:30", 1),
    ("mbbc-sunday-school", "mbbc", "Sunday School", 6, "15:45", 2),
    ("mbbc-sunday-evening", "mbbc", "Sunday Evening", 6, "17:00", 3),
    ("mbbc-thursday-evening", "mbbc", "Thursday Evening", 3, "19:00", 4),
]


def connect(db_path: Path | None = None) -> sqlite3.Connection:
    path = Path(db_path or config.DATABASE_PATH)
    path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(path, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA foreign_keys = ON")
    conn.execute("PRAGMA journal_mode = WAL")
    return conn


def init_db(conn: sqlite3.Connection) -> None:
    conn.executescript(SCHEMA_PATH.read_text(encoding="utf-8"))
    seed_if_needed(conn)
    conn.commit()


def seed_if_needed(conn: sqlite3.Connection) -> None:
    church_count = conn.execute("SELECT COUNT(*) FROM churches").fetchone()[0]
    if church_count == 0:
        conn.executemany(
            "INSERT INTO churches (id, code, name) VALUES (?, ?, ?)",
            CHURCHES,
        )
        conn.executemany(
            """
            INSERT INTO services (id, church_id, name, weekday, start_time, sort_order)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            SERVICES,
        )

    helper_count = conn.execute("SELECT COUNT(*) FROM helpers").fetchone()[0]
    if helper_count == 0:
        created = now_iso()
        for name in INITIAL_HELPERS:
            conn.execute(
                """
                INSERT INTO helpers (id, name, password_hash, created_at)
                VALUES (?, ?, ?, ?)
                """,
                (str(uuid.uuid4()), name, hash_password(name), created),
            )

    existing = conn.execute(
        "SELECT value FROM settings WHERE key = 'admin_override_hash'"
    ).fetchone()
    if existing is None and config.ADMIN_OVERRIDE_PASSWORD:
        if len(config.ADMIN_OVERRIDE_PASSWORD) < config.MIN_PASSWORD_LENGTH:
            raise RuntimeError(
                "ADMIN_OVERRIDE_PASSWORD must be at least "
                f"{config.MIN_PASSWORD_LENGTH} characters"
            )
        conn.execute(
            "INSERT INTO settings (key, value) VALUES ('admin_override_hash', ?)",
            (hash_password(config.ADMIN_OVERRIDE_PASSWORD),),
        )


def get_setting(conn: sqlite3.Connection, key: str) -> str | None:
    row = conn.execute("SELECT value FROM settings WHERE key = ?", (key,)).fetchone()
    return None if row is None else row["value"]


def set_setting(conn: sqlite3.Connection, key: str, value: str) -> None:
    conn.execute(
        """
        INSERT INTO settings (key, value) VALUES (?, ?)
        ON CONFLICT(key) DO UPDATE SET value = excluded.value
        """,
        (key, value),
    )
