import json
import uuid
from pathlib import Path

from .timeutil import now_iso


ROSTER_DIR = Path(__file__).with_name("rosters")
CHURCH_FILES = {
    "flbc": "flbc.json",
    "mbbc": "mbbc.json",
}


def family_name_for(first_name: str, last_name: str | None) -> str:
    last = (last_name or "").strip()
    if last:
        return last
    return f"({first_name.strip()})"


def normalize_person(row: dict) -> dict | None:
    first_name = (row.get("first_name") or "").strip()
    if not first_name:
        return None
    last_raw = row.get("last_name")
    last_name = (last_raw or "").strip() or None
    family_name = (row.get("family_name") or "").strip() or family_name_for(
        first_name, last_name
    )
    return {
        "first_name": first_name,
        "last_name": last_name,
        "family_name": family_name,
    }


def load_seed(church_id: str, roster_dir: Path | None = None) -> list[dict]:
    path = (roster_dir or ROSTER_DIR) / CHURCH_FILES[church_id]
    rows = json.loads(path.read_text(encoding="utf-8"))
    people = []
    for row in rows:
        person = normalize_person(row)
        if person is not None:
            people.append(person)
    return people


def person_on_roster(conn, church_id: str, person: dict) -> bool:
    row = conn.execute(
        """
        SELECT id FROM people
        WHERE church_id = ?
          AND removed_at IS NULL
          AND first_name = ?
          AND family_name = ?
          AND IFNULL(last_name, '') = IFNULL(?, '')
        """,
        (
            church_id,
            person["first_name"],
            person["family_name"],
            person["last_name"],
        ),
    ).fetchone()
    return row is not None


def load_church_roster(conn, church_id: str, roster_dir: Path | None = None) -> dict:
    church = conn.execute(
        "SELECT id FROM churches WHERE id = ?", (church_id,)
    ).fetchone()
    if church is None:
        raise ValueError(f"Unknown church {church_id}")

    loaded = 0
    skipped = 0
    created = now_iso()
    for person in load_seed(church_id, roster_dir):
        if person_on_roster(conn, church_id, person):
            skipped += 1
            continue
        conn.execute(
            """
            INSERT INTO people (id, church_id, first_name, family_name, last_name, created_at)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            (
                str(uuid.uuid4()),
                church_id,
                person["first_name"],
                person["family_name"],
                person["last_name"],
                created,
            ),
        )
        loaded += 1
    return {"church_id": church_id, "loaded": loaded, "skipped": skipped}


def load_rosters(conn, roster_dir: Path | None = None) -> list[dict]:
    results = []
    for church_id in CHURCH_FILES:
        results.append(load_church_roster(conn, church_id, roster_dir))
    conn.commit()
    return results
