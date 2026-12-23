import argparse
import getpass
import sys
import uuid

from . import config
from .db import connect, init_db, set_setting
from .passwords import hash_password
from .rosters import load_rosters
from .timeutil import now_iso


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Attenders database tools")
    sub = parser.add_subparsers(dest="command", required=True)

    sub.add_parser("list-helpers", help="List helper names")

    add = sub.add_parser("add-helper", help="Add a helper whose first password is the username")
    add.add_argument("name")

    remove = sub.add_parser("remove-helper", help="Remove a helper")
    remove.add_argument("name")

    admin = sub.add_parser(
        "set-admin-password",
        help="Set the admin override password stored in the database",
    )
    admin.add_argument(
        "--password",
        help="New admin override password. If omitted, you will be prompted.",
    )

    sub.add_parser(
        "load-rosters",
        help="Add FLBC and MBBC roster names that are not already on each church list",
    )

    args = parser.parse_args(argv)
    conn = connect()
    init_db(conn)

    if args.command == "list-helpers":
        for row in conn.execute("SELECT name FROM helpers ORDER BY name COLLATE NOCASE"):
            print(row["name"])
        return 0

    if args.command == "add-helper":
        name = args.name.strip()
        if not name:
            print("Name is required", file=sys.stderr)
            return 1
        existing = conn.execute(
            "SELECT id FROM helpers WHERE name = ? COLLATE NOCASE", (name,)
        ).fetchone()
        if existing:
            print(f"Helper {name} already exists", file=sys.stderr)
            return 1
        conn.execute(
            "INSERT INTO helpers (id, name, password_hash, created_at) VALUES (?, ?, ?, ?)",
            (str(uuid.uuid4()), name, hash_password(name), now_iso()),
        )
        conn.commit()
        print(f"Added {name}. First password is the username.")
        return 0

    if args.command == "remove-helper":
        name = args.name.strip()
        cur = conn.execute("DELETE FROM helpers WHERE name = ? COLLATE NOCASE", (name,))
        conn.commit()
        if cur.rowcount == 0:
            print(f"Helper {name} was not found", file=sys.stderr)
            return 1
        print(f"Removed {name}.")
        return 0

    if args.command == "set-admin-password":
        password = args.password or getpass.getpass("Admin override password: ")
        if len(password) < config.MIN_PASSWORD_LENGTH:
            print("Password must be at least four characters", file=sys.stderr)
            return 1
        set_setting(conn, "admin_override_hash", hash_password(password))
        conn.commit()
        print("Admin override password saved in the database.")
        return 0

    if args.command == "load-rosters":
        results = load_rosters(conn)
        for result in results:
            print(
                f"{result['church_id'].upper()}: loaded {result['loaded']}, "
                f"skipped {result['skipped']}"
            )
        return 0

    return 1


if __name__ == "__main__":
    raise SystemExit(main())
