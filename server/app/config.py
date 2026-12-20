import os
from pathlib import Path


def _path(name: str, default: str) -> Path:
    return Path(os.environ.get(name, default)).expanduser()


DATA_DIR = _path("DATA_DIR", "/data")
DATABASE_PATH = _path("DATABASE_PATH", str(DATA_DIR / "attenders.db"))
BACKUP_DIR = _path("BACKUP_DIR", "/backup")

HOST = os.environ.get("HOST", "0.0.0.0")
PORT = int(os.environ.get("PORT", "8080"))

SMTP_HOST = os.environ.get("SMTP_HOST", "").strip()
SMTP_PORT = os.environ.get("SMTP_PORT", "").strip()
SMTP_PASSWORD = os.environ.get("SMTP_PASSWORD", "")
SMTP_USERNAME = os.environ.get("SMTP_USERNAME", "").strip()
SMTP_USE_TLS = os.environ.get("SMTP_USE_TLS", "true").strip().lower() in {
    "1",
    "true",
    "yes",
    "on",
}

MAIL_FROM = os.environ.get("MAIL_FROM", "streaming@lauderdalebaptist.org")
MAIL_RECIPIENTS = [
    addr.strip()
    for addr in os.environ.get(
        "MAIL_RECIPIENTS",
        "lriffel@gmail.com,pastor@lauderdalebaptist.org",
    ).split(",")
    if addr.strip()
]

# Used only on first database creation. After that the hash lives in SQLite.
ADMIN_OVERRIDE_PASSWORD = os.environ.get("ADMIN_OVERRIDE_PASSWORD", "")

TIMEZONE = "America/New_York"
MIN_CLOSE_COUNT = 3
WARN_CLOSE_COUNT = 5
MIN_PASSWORD_LENGTH = 4
