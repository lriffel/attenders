import os
import sqlite3
import tempfile
import unittest
from datetime import datetime
from pathlib import Path
from unittest.mock import patch
from zoneinfo import ZoneInfo

from app import config
from app.api import create_app
from app.cli import main as cli_main
from app.db import connect, init_db
from app.guess import guess_church_and_service
from app.mailer import build_message, format_person
from app.passwords import hash_password, verify_password
from app.rosters import load_rosters, load_seed


EASTERN = ZoneInfo("America/New_York")


class GuessTests(unittest.TestCase):
    def test_sunday_morning_flbc(self):
        when = datetime(2026, 12, 20, 10, 5, tzinfo=EASTERN)
        guess = guess_church_and_service(when)
        self.assertEqual(guess["church_id"], "flbc")
        self.assertEqual(guess["service_id"], "flbc-sunday-school")

    def test_sunday_afternoon_mbbc(self):
        when = datetime(2026, 12, 20, 14, 40, tzinfo=EASTERN)
        guess = guess_church_and_service(when)
        self.assertEqual(guess["church_id"], "mbbc")
        self.assertEqual(guess["service_id"], "mbbc-sunday-afternoon")

    def test_wednesday_flbc(self):
        when = datetime(2026, 12, 23, 19, 0, tzinfo=EASTERN)
        guess = guess_church_and_service(when)
        self.assertEqual(guess["service_id"], "flbc-wednesday-evening")

    def test_thursday_mbbc(self):
        when = datetime(2026, 12, 24, 19, 0, tzinfo=EASTERN)
        guess = guess_church_and_service(when)
        self.assertEqual(guess["service_id"], "mbbc-thursday-evening")

    def test_saturday_looks_ahead_to_sunday(self):
        when = datetime(2026, 12, 19, 18, 0, tzinfo=EASTERN)
        guess = guess_church_and_service(when)
        self.assertEqual(guess["service_id"], "flbc-sunday-school")
        self.assertEqual(guess["service_date"], "2026-12-20")


class PasswordTests(unittest.TestCase):
    def test_round_trip(self):
        stored = hash_password("Alice")
        self.assertTrue(verify_password("Alice", stored))
        self.assertFalse(verify_password("alice", stored))


class MailFormatTests(unittest.TestCase):
    def test_last_name_only_when_present(self):
        self.assertEqual(
            format_person({"first_name": "Ann", "last_name": ""}),
            "Ann",
        )
        self.assertEqual(
            format_person({"first_name": "Ann", "last_name": "Lee"}),
            "Ann Lee",
        )

    def test_message_omits_marker_and_sorts_by_last_name(self):
        message = build_message(
            "Fort Lauderdale Baptist Church",
            "Sunday Morning",
            "2026-12-20",
            [
                {"first_name": "Bea", "last_name": None},
                {"first_name": "Al", "last_name": "P"},
                {"first_name": "Ann", "last_name": "Adams"},
            ],
        )
        body = message.get_content()
        self.assertIn("Headcount: 3", body)
        self.assertLess(body.index("Ann Adams"), body.index("Al P"))
        self.assertLess(body.index("Al P"), body.index("Bea"))
        self.assertNotIn("Alice", body)
        self.assertNotIn("family", body.lower())
        self.assertEqual(message["From"], "streaming@lauderdalebaptist.org")
        self.assertIn("lriffel@gmail.com", message["To"])
        self.assertIn("pastor@lauderdalebaptist.org", message["To"])


class ServerTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmp.name) / "attenders.db"
        self.backup_dir = Path(self.tmp.name) / "backup"
        config.DATABASE_PATH = self.db_path
        config.BACKUP_DIR = self.backup_dir
        config.ADMIN_OVERRIDE_PASSWORD = "override"
        config.SMTP_HOST = ""
        config.SMTP_PORT = ""
        config.SMTP_PASSWORD = ""
        self.app = create_app(self.db_path)
        self.app.config["BACKUP_DIR"] = self.backup_dir
        self.client = self.app.test_client()

    def tearDown(self):
        self.tmp.cleanup()

    def login(self, name="Alice", password=None):
        response = self.client.post(
            "/api/login",
            json={"name": name, "password": password if password is not None else name},
        )
        self.assertEqual(response.status_code, 200, response.get_json())
        return response.get_json()["token"]

    def auth(self, token):
        return {"Authorization": f"Bearer {token}"}

    def test_health_and_seeded_helpers(self):
        health = self.client.get("/api/health")
        self.assertEqual(health.status_code, 200)
        helpers = self.client.get("/api/helpers").get_json()["helpers"]
        names = [row["name"] for row in helpers]
        self.assertEqual(
            names,
            ["Alice", "Andrew", "Angela", "Leigh", "Luke", "Matthew", "Melissa"],
        )

    def test_first_password_equals_username(self):
        token = self.login("Leigh")
        boot = self.client.get("/api/bootstrap", headers=self.auth(token))
        self.assertEqual(boot.status_code, 200)
        churches = {row["code"] for row in boot.get_json()["churches"]}
        self.assertEqual(churches, {"FLBC", "MBBC"})
        self.assertEqual(boot.get_json()["people"], [])

    def test_change_password_and_admin_override(self):
        token = self.login("Alice")
        changed = self.client.post(
            "/api/password/change",
            headers=self.auth(token),
            json={"current_password": "Alice", "new_password": "secret"},
        )
        self.assertEqual(changed.status_code, 200)
        bad = self.client.post("/api/login", json={"name": "Alice", "password": "Alice"})
        self.assertEqual(bad.status_code, 401)
        token = self.login("Alice", "secret")
        override = self.client.post(
            "/api/password/change",
            headers=self.auth(token),
            json={"current_password": "override", "new_password": "newer"},
        )
        self.assertEqual(override.status_code, 200)

        helpers = self.client.get("/api/helpers").get_json()["helpers"]
        matthew = next(row for row in helpers if row["name"] == "Matthew")
        token = self.login("Alice", "newer")
        reset = self.client.post(
            "/api/password/reset",
            headers=self.auth(token),
            json={
                "helper_id": matthew["id"],
                "admin_password": "override",
                "new_password": "matt",
            },
        )
        self.assertEqual(reset.status_code, 200)
        self.login("Matthew", "matt")

    def add_people(self, token, church_id, names):
        operations = []
        ids = []
        for index, (first, last) in enumerate(names):
            person_id = f"{church_id}-p{index}"
            ids.append(person_id)
            operations.append(
                {
                    "id": f"add-{person_id}",
                    "type": "add_person",
                    "payload": {
                        "id": person_id,
                        "church_id": church_id,
                        "first_name": first,
                        "last_name": last,
                    },
                }
            )
        response = self.client.post(
            "/api/sync",
            headers=self.auth(token),
            json={"operations": operations},
        )
        self.assertEqual(response.status_code, 200)
        self.assertTrue(all(item["ok"] for item in response.get_json()["results"]))
        return ids

    def test_mark_first_helper_wins_and_close_requires_three(self):
        alice = self.login("Alice")
        ids = self.add_people(
            alice,
            "flbc",
            [("Ann", "Adams"), ("Bea", "Cole"), ("Cal", "Clark")],
        )
        first = self.client.post(
            "/api/sync",
            headers=self.auth(alice),
            json={
                "operations": [
                    {
                        "id": "mark-1",
                        "type": "mark",
                        "payload": {
                            "church_id": "flbc",
                            "service_id": "flbc-sunday-morning",
                            "service_date": "2026-12-20",
                            "person_id": ids[0],
                        },
                    }
                ]
            },
        )
        self.assertTrue(first.get_json()["results"][0]["ok"])

        leigh = self.login("Leigh")
        duplicate = self.client.post(
            "/api/sync",
            headers=self.auth(leigh),
            json={
                "operations": [
                    {
                        "id": "mark-2",
                        "type": "mark",
                        "payload": {
                            "church_id": "flbc",
                            "service_id": "flbc-sunday-morning",
                            "service_date": "2026-12-20",
                            "person_id": ids[0],
                        },
                    }
                ]
            },
        )
        self.assertTrue(duplicate.get_json()["results"][0]["ok"])
        marks = duplicate.get_json()["state"]["marks"]
        self.assertEqual(len(marks), 1)
        helpers = {
            row["id"]: row["name"]
            for row in self.client.get("/api/helpers").get_json()["helpers"]
        }
        self.assertEqual(helpers[marks[0]["helper_id"]], "Alice")

        too_few = self.client.post(
            "/api/sync",
            headers=self.auth(alice),
            json={
                "operations": [
                    {
                        "id": "close-few",
                        "type": "close_service",
                        "payload": {
                            "church_id": "flbc",
                            "service_id": "flbc-sunday-morning",
                            "service_date": "2026-12-20",
                        },
                    }
                ]
            },
        )
        self.assertFalse(too_few.get_json()["results"][0]["ok"])

        more_marks = []
        for index, person_id in enumerate(ids[1:], start=3):
            more_marks.append(
                {
                    "id": f"mark-{index}",
                    "type": "mark",
                    "payload": {
                        "church_id": "flbc",
                        "service_id": "flbc-sunday-morning",
                        "service_date": "2026-12-20",
                        "person_id": person_id,
                    },
                }
            )
        self.client.post(
            "/api/sync", headers=self.auth(alice), json={"operations": more_marks}
        )

        with patch("app.api.send_attendance_email", return_value=False) as send:
            closed = self.client.post(
                "/api/sync",
                headers=self.auth(alice),
                json={
                    "operations": [
                        {
                            "id": "close-ok",
                            "type": "close_service",
                            "payload": {
                                "church_id": "flbc",
                                "service_id": "flbc-sunday-morning",
                                "service_date": "2026-12-20",
                            },
                        }
                    ]
                },
            )
        self.assertTrue(closed.get_json()["results"][0]["ok"])
        send.assert_called_once()
        attendees = send.call_args.args[3]
        self.assertEqual(len(attendees), 3)
        session = closed.get_json()["state"]["sessions"][0]
        self.assertIsNotNone(session["closed_at"])

        backup = self.backup_dir / "attenders-backup.db"
        self.assertTrue(backup.exists())
        copied = sqlite3.connect(backup)
        count = copied.execute("SELECT COUNT(*) FROM helpers").fetchone()[0]
        copied.close()
        self.assertEqual(count, 7)

        with patch("app.api.send_attendance_email") as send_again:
            again = self.client.post(
                "/api/sync",
                headers=self.auth(alice),
                json={
                    "operations": [
                        {
                            "id": "close-again",
                            "type": "close_service",
                            "payload": {
                                "church_id": "flbc",
                                "service_id": "flbc-sunday-morning",
                                "service_date": "2026-12-20",
                            },
                        }
                    ]
                },
            )
        self.assertTrue(again.get_json()["results"][0]["ok"])
        send_again.assert_not_called()

        still_editable = self.client.post(
            "/api/sync",
            headers=self.auth(alice),
            json={
                "operations": [
                    {
                        "id": "unmark-after-close",
                        "type": "unmark",
                        "payload": {
                            "church_id": "flbc",
                            "service_id": "flbc-sunday-morning",
                            "service_date": "2026-12-20",
                            "person_id": ids[0],
                        },
                    }
                ]
            },
        )
        self.assertTrue(still_editable.get_json()["results"][0]["ok"])
        self.assertEqual(len(still_editable.get_json()["state"]["marks"]), 2)

    def test_rename_and_remove_person(self):
        token = self.login("Andrew")
        person_id = self.add_people(token, "mbbc", [("Pat", "")])[0]
        renamed = self.client.post(
            "/api/sync",
            headers=self.auth(token),
            json={
                "operations": [
                    {
                        "id": "rename-1",
                        "type": "rename_person",
                        "payload": {
                            "id": person_id,
                            "first_name": "Patricia",
                            "last_name": "Diaz",
                        },
                    }
                ]
            },
        )
        person = renamed.get_json()["state"]["people"][0]
        self.assertEqual(person["first_name"], "Patricia")
        self.assertEqual(person["last_name"], "Diaz")
        self.assertNotIn("family_name", person)
        removed = self.client.post(
            "/api/sync",
            headers=self.auth(token),
            json={
                "operations": [
                    {
                        "id": "remove-1",
                        "type": "remove_person",
                        "payload": {"id": person_id},
                    }
                ]
            },
        )
        self.assertEqual(removed.get_json()["state"]["people"], [])

    def test_last_name_is_optional(self):
        token = self.login("Alice")
        added = self.client.post(
            "/api/sync",
            headers=self.auth(token),
            json={
                "operations": [
                    {
                        "id": "add-default-last",
                        "type": "add_person",
                        "payload": {
                            "id": "person-lee",
                            "church_id": "flbc",
                            "first_name": "Ann",
                            "last_name": "Lee",
                        },
                    },
                    {
                        "id": "add-default-missing-last",
                        "type": "add_person",
                        "payload": {
                            "id": "person-bahava",
                            "church_id": "flbc",
                            "first_name": "Bahava",
                            "last_name": "",
                        },
                    },
                    {
                        "id": "add-ignores-family-name",
                        "type": "add_person",
                        "payload": {
                            "id": "person-visitor",
                            "church_id": "flbc",
                            "first_name": "Kim",
                            "family_name": "Visitors",
                            "last_name": "Ng",
                        },
                    },
                ]
            },
        )
        self.assertTrue(all(item["ok"] for item in added.get_json()["results"]))
        people = {row["id"]: row for row in added.get_json()["state"]["people"]}
        self.assertEqual(people["person-lee"]["last_name"], "Lee")
        self.assertIsNone(people["person-bahava"]["last_name"])
        self.assertEqual(people["person-visitor"]["last_name"], "Ng")
        for person in people.values():
            self.assertNotIn("family_name", person)

        renamed = self.client.post(
            "/api/sync",
            headers=self.auth(token),
            json={
                "operations": [
                    {
                        "id": "rename-default-last",
                        "type": "rename_person",
                        "payload": {
                            "id": "person-lee",
                            "first_name": "Ann",
                            "last_name": "",
                        },
                    }
                ]
            },
        )
        person = next(
            row
            for row in renamed.get_json()["state"]["people"]
            if row["id"] == "person-lee"
        )
        self.assertIsNone(person["last_name"])
        self.assertNotIn("family_name", person)

    def test_duplicate_operation_is_idempotent(self):
        token = self.login("Luke")
        op = {
            "id": "same-op",
            "type": "add_person",
            "payload": {
                "id": "person-1",
                "church_id": "flbc",
                "first_name": "Sam",
                "last_name": "",
            },
        }
        first = self.client.post(
            "/api/sync", headers=self.auth(token), json={"operations": [op]}
        )
        second = self.client.post(
            "/api/sync", headers=self.auth(token), json={"operations": [op]}
        )
        self.assertTrue(first.get_json()["results"][0]["ok"])
        self.assertTrue(second.get_json()["results"][0]["duplicate"])
        self.assertEqual(len(second.get_json()["state"]["people"]), 1)

    def test_monthly_backup_keeps_only_latest_copy(self):
        token = self.login("Melissa")
        ids = self.add_people(
            token,
            "flbc",
            [("A", "One"), ("B", "Two"), ("C", "Three")],
        )
        marks = [
            {
                "id": f"m-{person_id}",
                "type": "mark",
                "payload": {
                    "church_id": "flbc",
                    "service_id": "flbc-wednesday-evening",
                    "service_date": "2026-12-23",
                    "person_id": person_id,
                },
            }
            for person_id in ids
        ]
        self.client.post("/api/sync", headers=self.auth(token), json={"operations": marks})
        leftover = self.backup_dir / "attenders-old.db"
        self.backup_dir.mkdir(parents=True, exist_ok=True)
        leftover.write_text("old")
        with patch("app.api.send_attendance_email", return_value=False):
            self.client.post(
                "/api/sync",
                headers=self.auth(token),
                json={
                    "operations": [
                        {
                            "id": "close-month",
                            "type": "close_service",
                            "payload": {
                                "church_id": "flbc",
                                "service_id": "flbc-wednesday-evening",
                                "service_date": "2026-12-23",
                            },
                        }
                    ]
                },
            )
        names = sorted(path.name for path in self.backup_dir.iterdir())
        self.assertEqual(names, ["attenders-backup.db"])


class RosterSeedTests(unittest.TestCase):
    def test_seed_files_keep_churches_separate(self):
        flbc = load_seed("flbc")
        mbbc = load_seed("mbbc")
        self.assertEqual(len(flbc), 81)
        self.assertEqual(len(mbbc), 44)
        self.assertTrue(any(row["first_name"] == "Brie" for row in flbc))
        self.assertFalse(any(row["first_name"] == "Brie" for row in mbbc))
        bahava = next(row for row in flbc if row["first_name"] == "Bahava")
        self.assertIsNone(bahava["last_name"])
        self.assertNotIn("family_name", bahava)
        sunshine = next(row for row in mbbc if row["first_name"] == "Sunshine")
        self.assertIsNone(sunshine["last_name"])
        self.assertNotIn("family_name", sunshine)


class RosterLoadTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmp.name) / "attenders.db"
        config.DATABASE_PATH = self.db_path
        config.ADMIN_OVERRIDE_PASSWORD = "override"

    def tearDown(self):
        self.tmp.cleanup()

    def counts(self, conn):
        return {
            row["church_id"]: row["n"]
            for row in conn.execute(
                """
                SELECT church_id, COUNT(*) AS n
                FROM people
                WHERE removed_at IS NULL
                GROUP BY church_id
                """
            )
        }

    def test_load_into_new_database(self):
        conn = connect(self.db_path)
        init_db(conn)
        results = {row["church_id"]: row for row in load_rosters(conn)}
        self.assertEqual(results["flbc"]["loaded"], 81)
        self.assertEqual(results["mbbc"]["loaded"], 44)
        self.assertEqual(self.counts(conn), {"flbc": 81, "mbbc": 44})
        bahava = conn.execute(
            "SELECT last_name FROM people WHERE first_name = 'Bahava'"
        ).fetchone()
        self.assertIsNone(bahava["last_name"])
        columns = {row[1] for row in conn.execute("PRAGMA table_info(people)")}
        self.assertNotIn("family_name", columns)
        conn.close()

    def test_reload_skips_existing_and_keeps_attendance(self):
        conn = connect(self.db_path)
        init_db(conn)
        helper = conn.execute("SELECT id FROM helpers WHERE name = 'Alice'").fetchone()
        conn.execute(
            """
            INSERT INTO people (id, church_id, first_name, last_name, created_at)
            VALUES ('existing-brie', 'flbc', 'Brie', 'Anderson', '2026-12-01T00:00:00')
            """
        )
        conn.execute(
            """
            INSERT INTO attendance_sessions (id, church_id, service_id, service_date)
            VALUES ('session-1', 'flbc', 'flbc-sunday-morning', '2026-12-20')
            """
        )
        conn.execute(
            """
            INSERT INTO marks (session_id, person_id, helper_id, marked_at)
            VALUES ('session-1', 'existing-brie', ?, '2026-12-20T11:00:00')
            """,
            (helper["id"],),
        )
        conn.commit()

        first = {row["church_id"]: row for row in load_rosters(conn)}
        self.assertEqual(first["flbc"]["loaded"], 80)
        self.assertEqual(first["flbc"]["skipped"], 1)
        self.assertEqual(first["mbbc"]["loaded"], 44)

        second = {row["church_id"]: row for row in load_rosters(conn)}
        self.assertEqual(second["flbc"]["loaded"], 0)
        self.assertEqual(second["flbc"]["skipped"], 81)
        self.assertEqual(second["mbbc"]["loaded"], 0)
        self.assertEqual(second["mbbc"]["skipped"], 44)

        mark = conn.execute(
            "SELECT person_id FROM marks WHERE session_id = 'session-1'"
        ).fetchone()
        self.assertEqual(mark["person_id"], "existing-brie")
        people = conn.execute("SELECT COUNT(*) FROM people").fetchone()[0]
        self.assertEqual(people, 125)
        conn.close()

    def test_cli_load_rosters_on_existing_database(self):
        conn = connect(self.db_path)
        init_db(conn)
        conn.close()
        self.assertEqual(cli_main(["load-rosters"]), 0)
        conn = connect(self.db_path)
        self.assertEqual(self.counts(conn), {"flbc": 81, "mbbc": 44})
        conn.close()
        self.assertEqual(cli_main(["load-rosters"]), 0)
        conn = connect(self.db_path)
        self.assertEqual(self.counts(conn), {"flbc": 81, "mbbc": 44})
        conn.close()

    def test_migration_drops_family_name_and_keeps_attendance(self):
        conn = sqlite3.connect(self.db_path)
        conn.row_factory = sqlite3.Row
        conn.executescript(
            """
            CREATE TABLE helpers (
              id TEXT PRIMARY KEY,
              name TEXT NOT NULL UNIQUE,
              password_hash TEXT NOT NULL,
              created_at TEXT NOT NULL
            );
            CREATE TABLE churches (
              id TEXT PRIMARY KEY,
              code TEXT NOT NULL UNIQUE,
              name TEXT NOT NULL
            );
            CREATE TABLE services (
              id TEXT PRIMARY KEY,
              church_id TEXT NOT NULL,
              name TEXT NOT NULL,
              weekday INTEGER NOT NULL,
              start_time TEXT NOT NULL,
              sort_order INTEGER NOT NULL
            );
            CREATE TABLE people (
              id TEXT PRIMARY KEY,
              church_id TEXT NOT NULL,
              first_name TEXT NOT NULL,
              family_name TEXT NOT NULL,
              last_name TEXT,
              created_at TEXT NOT NULL,
              removed_at TEXT
            );
            CREATE TABLE attendance_sessions (
              id TEXT PRIMARY KEY,
              church_id TEXT NOT NULL,
              service_id TEXT NOT NULL,
              service_date TEXT NOT NULL,
              closed_at TEXT,
              closed_by_helper_id TEXT,
              email_attempted_at TEXT
            );
            CREATE TABLE marks (
              session_id TEXT NOT NULL,
              person_id TEXT NOT NULL,
              helper_id TEXT NOT NULL,
              marked_at TEXT NOT NULL,
              PRIMARY KEY (session_id, person_id)
            );
            INSERT INTO churches (id, code, name)
            VALUES ('flbc', 'FLBC', 'Fort Lauderdale Baptist Church');
            INSERT INTO helpers (id, name, password_hash, created_at)
            VALUES ('helper-alice', 'Alice', 'hash', '2026-12-01T00:00:00');
            INSERT INTO people (id, church_id, first_name, family_name, last_name, created_at)
            VALUES
              ('existing-brie', 'flbc', 'Brie', 'Anderson', 'Anderson', '2026-12-01T00:00:00'),
              ('existing-bahava', 'flbc', 'Bahava', '(Bahava)', NULL, '2026-12-01T00:00:00');
            INSERT INTO attendance_sessions (id, church_id, service_id, service_date)
            VALUES ('session-1', 'flbc', 'flbc-sunday-morning', '2026-12-20');
            INSERT INTO marks (session_id, person_id, helper_id, marked_at)
            VALUES ('session-1', 'existing-bahava', 'helper-alice', '2026-12-20T11:00:00');
            """
        )
        conn.commit()
        conn.close()

        conn = connect(self.db_path)
        init_db(conn)
        columns = {row[1] for row in conn.execute("PRAGMA table_info(people)")}
        self.assertNotIn("family_name", columns)
        bahava = conn.execute(
            "SELECT first_name, last_name FROM people WHERE id = 'existing-bahava'"
        ).fetchone()
        self.assertEqual(bahava["first_name"], "Bahava")
        self.assertIsNone(bahava["last_name"])
        mark = conn.execute(
            "SELECT person_id FROM marks WHERE session_id = 'session-1'"
        ).fetchone()
        self.assertEqual(mark["person_id"], "existing-bahava")
        conn.close()


if __name__ == "__main__":
    unittest.main()
