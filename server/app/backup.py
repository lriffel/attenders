import shutil
import sqlite3
from pathlib import Path

from . import config
from .timeutil import now_iso


BACKUP_FILENAME = "attenders-backup.db"


def backup_database(
    conn: sqlite3.Connection,
    backup_dir: Path | None = None,
    db_path: Path | None = None,
) -> Path:
    destination_dir = Path(backup_dir or config.BACKUP_DIR)
    destination_dir.mkdir(parents=True, exist_ok=True)
    destination = destination_dir / BACKUP_FILENAME
    temp_path = destination_dir / f".{BACKUP_FILENAME}.tmp"

    source = sqlite3.connect(db_path or config.DATABASE_PATH)
    try:
        dest = sqlite3.connect(temp_path)
        try:
            source.backup(dest)
        finally:
            dest.close()
    finally:
        source.close()

    temp_path.replace(destination)

    for leftover in destination_dir.iterdir():
        if leftover.name == BACKUP_FILENAME:
            continue
        if leftover.is_file() and leftover.name.startswith("attenders"):
            leftover.unlink()
        elif leftover.is_file() and leftover.name.startswith(f".{BACKUP_FILENAME}"):
            leftover.unlink()

    return destination


def maybe_monthly_backup(
    conn: sqlite3.Connection,
    service_date: str,
    db_path: Path | None = None,
    backup_dir: Path | None = None,
) -> Path | None:
    year_month = service_date[:7]
    existing = conn.execute(
        "SELECT year_month FROM monthly_backups WHERE year_month = ?",
        (year_month,),
    ).fetchone()
    if existing is not None:
        return None

    path = backup_database(conn, backup_dir=backup_dir, db_path=db_path)
    conn.execute(
        """
        INSERT INTO monthly_backups (year_month, backed_up_at, path)
        VALUES (?, ?, ?)
        """,
        (year_month, now_iso(), str(path)),
    )
    conn.commit()
    return path


def copy_folder_backup(source_db: Path, destination_dir: Path) -> Path:
    destination_dir.mkdir(parents=True, exist_ok=True)
    destination = destination_dir / BACKUP_FILENAME
    shutil.copy2(source_db, destination)
    return destination
