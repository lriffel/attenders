import uuid
from functools import wraps

from flask import Flask, g, jsonify, request

from . import config
from .backup import maybe_monthly_backup
from .db import connect, get_setting, init_db
from .guess import guess_church_and_service
from .mailer import send_attendance_email
from .passwords import hash_password, verify_password
from .rosters import family_name_for
from .timeutil import now_iso


def create_app(db_path=None) -> Flask:
    app = Flask(__name__)
    app.config["DB_PATH"] = db_path or config.DATABASE_PATH
    app.config["BACKUP_DIR"] = config.BACKUP_DIR

    with connect(app.config["DB_PATH"]) as conn:
        init_db(conn)

    def get_db():
        if "db" not in g:
            g.db = connect(app.config["DB_PATH"])
        return g.db

    @app.teardown_appcontext
    def close_db(_exc):
        conn = g.pop("db", None)
        if conn is not None:
            conn.close()

    def require_auth(fn):
        @wraps(fn)
        def wrapper(*args, **kwargs):
            helper = current_helper()
            if helper is None:
                return jsonify({"error": "Login required"}), 401
            g.helper = helper
            return fn(*args, **kwargs)

        return wrapper

    def current_helper():
        header = request.headers.get("Authorization", "")
        token = ""
        if header.startswith("Bearer "):
            token = header[7:].strip()
        if not token:
            token = request.headers.get("X-Auth-Token", "").strip()
        if not token:
            return None
        row = get_db().execute(
            """
            SELECT helpers.* FROM auth_tokens
            JOIN helpers ON helpers.id = auth_tokens.helper_id
            WHERE auth_tokens.token = ?
            """,
            (token,),
        ).fetchone()
        return dict(row) if row else None

    def admin_matches(password: str) -> bool:
        stored = get_setting(get_db(), "admin_override_hash")
        return bool(stored) and verify_password(password, stored)

    def password_ok(password: str) -> bool:
        return isinstance(password, str) and len(password) >= config.MIN_PASSWORD_LENGTH

    @app.get("/api/health")
    def health():
        return jsonify({"ok": True, "timezone": config.TIMEZONE})

    @app.get("/api/helpers")
    def helpers():
        rows = get_db().execute(
            "SELECT id, name FROM helpers ORDER BY name COLLATE NOCASE"
        ).fetchall()
        return jsonify({"helpers": [dict(row) for row in rows]})

    @app.post("/api/login")
    def login():
        payload = request.get_json(silent=True) or {}
        name = (payload.get("name") or "").strip()
        password = payload.get("password") or ""
        helper = get_db().execute(
            "SELECT * FROM helpers WHERE name = ? COLLATE NOCASE",
            (name,),
        ).fetchone()
        if helper is None or not verify_password(password, helper["password_hash"]):
            return jsonify({"error": "Name or password is incorrect"}), 401
        token = uuid.uuid4().hex
        get_db().execute(
            "INSERT INTO auth_tokens (token, helper_id, created_at) VALUES (?, ?, ?)",
            (token, helper["id"], now_iso()),
        )
        get_db().commit()
        return jsonify(
            {
                "token": token,
                "helper": {"id": helper["id"], "name": helper["name"]},
            }
        )

    @app.post("/api/logout")
    @require_auth
    def logout():
        header = request.headers.get("Authorization", "")
        token = header[7:].strip() if header.startswith("Bearer ") else ""
        if token:
            get_db().execute("DELETE FROM auth_tokens WHERE token = ?", (token,))
            get_db().commit()
        return jsonify({"ok": True})

    @app.post("/api/password/change")
    @require_auth
    def change_password():
        payload = request.get_json(silent=True) or {}
        current = payload.get("current_password") or ""
        new_password = payload.get("new_password") or ""
        if not password_ok(new_password):
            return jsonify({"error": "Password must be at least four characters"}), 400
        helper = g.helper
        if not (
            verify_password(current, helper["password_hash"]) or admin_matches(current)
        ):
            return jsonify({"error": "Current password is incorrect"}), 401
        get_db().execute(
            "UPDATE helpers SET password_hash = ? WHERE id = ?",
            (hash_password(new_password), helper["id"]),
        )
        get_db().commit()
        return jsonify({"ok": True})

    @app.post("/api/password/reset")
    @require_auth
    def reset_password():
        payload = request.get_json(silent=True) or {}
        helper_id = payload.get("helper_id") or ""
        admin_password = payload.get("admin_password") or ""
        new_password = payload.get("new_password") or ""
        if not password_ok(new_password):
            return jsonify({"error": "Password must be at least four characters"}), 400
        if not admin_matches(admin_password):
            return jsonify({"error": "Admin override password is incorrect"}), 401
        helper = get_db().execute(
            "SELECT id FROM helpers WHERE id = ?", (helper_id,)
        ).fetchone()
        if helper is None:
            return jsonify({"error": "Helper not found"}), 404
        get_db().execute(
            "UPDATE helpers SET password_hash = ? WHERE id = ?",
            (hash_password(new_password), helper_id),
        )
        get_db().commit()
        return jsonify({"ok": True})

    @app.get("/api/guess")
    @require_auth
    def guess():
        return jsonify(guess_church_and_service())

    @app.get("/api/bootstrap")
    @require_auth
    def bootstrap():
        return jsonify(load_bootstrap(get_db()))

    @app.post("/api/sync")
    @require_auth
    def sync():
        payload = request.get_json(silent=True) or {}
        operations = payload.get("operations") or []
        results = []
        conn = get_db()
        for operation in operations:
            results.append(
                apply_operation(
                    conn,
                    g.helper,
                    operation,
                    db_path=app.config["DB_PATH"],
                    backup_dir=app.config["BACKUP_DIR"],
                )
            )
        conn.commit()
        return jsonify({"results": results, "state": load_bootstrap(conn)})

    return app


def load_bootstrap(conn) -> dict:
    churches = [dict(row) for row in conn.execute("SELECT * FROM churches ORDER BY code")]
    services = [
        dict(row)
        for row in conn.execute(
            "SELECT * FROM services ORDER BY church_id, sort_order"
        )
    ]
    helpers = [
        dict(row)
        for row in conn.execute(
            "SELECT id, name FROM helpers ORDER BY name COLLATE NOCASE"
        )
    ]
    people = [
        dict(row)
        for row in conn.execute(
            """
            SELECT id, church_id, first_name, family_name, last_name
            FROM people
            WHERE removed_at IS NULL
            ORDER BY family_name COLLATE NOCASE, first_name COLLATE NOCASE
            """
        )
    ]
    sessions = [
        dict(row)
        for row in conn.execute(
            """
            SELECT id, church_id, service_id, service_date, closed_at, closed_by_helper_id
            FROM attendance_sessions
            """
        )
    ]
    marks = [
        dict(row)
        for row in conn.execute(
            "SELECT session_id, person_id, helper_id, marked_at FROM marks"
        )
    ]
    return {
        "churches": churches,
        "services": services,
        "helpers": helpers,
        "people": people,
        "sessions": sessions,
        "marks": marks,
        "guess": guess_church_and_service(),
        "timezone": config.TIMEZONE,
    }


def apply_operation(
    conn,
    helper: dict,
    operation: dict,
    db_path=None,
    backup_dir=None,
) -> dict:
    op_id = (operation.get("id") or "").strip()
    op_type = (operation.get("type") or "").strip()
    payload = operation.get("payload") or {}
    if not op_id or not op_type:
        return {"id": op_id, "ok": False, "error": "Operation id and type are required"}

    already = conn.execute(
        "SELECT op_id FROM processed_ops WHERE op_id = ?", (op_id,)
    ).fetchone()
    if already:
        return {"id": op_id, "ok": True, "duplicate": True}

    try:
        if op_type == "add_person":
            apply_add_person(conn, payload)
        elif op_type == "rename_person":
            apply_rename_person(conn, payload)
        elif op_type == "remove_person":
            apply_remove_person(conn, payload)
        elif op_type == "mark":
            apply_mark(conn, helper, payload)
        elif op_type == "unmark":
            apply_unmark(conn, payload)
        elif op_type == "close_service":
            apply_close(conn, helper, payload, db_path=db_path, backup_dir=backup_dir)
        else:
            return {"id": op_id, "ok": False, "error": f"Unknown operation {op_type}"}
    except ValueError as exc:
        return {"id": op_id, "ok": False, "error": str(exc)}

    conn.execute(
        "INSERT INTO processed_ops (op_id, helper_id, processed_at) VALUES (?, ?, ?)",
        (op_id, helper["id"], now_iso()),
    )
    return {"id": op_id, "ok": True}


def require_text(payload: dict, key: str) -> str:
    value = (payload.get(key) or "").strip()
    if not value:
        raise ValueError(f"{key} is required")
    return value


def resolved_family_name(payload: dict, first_name: str, last_name: str | None) -> str:
    family_name = (payload.get("family_name") or "").strip()
    if family_name:
        return family_name
    return family_name_for(first_name, last_name)


def apply_add_person(conn, payload: dict) -> None:
    person_id = require_text(payload, "id")
    church_id = require_text(payload, "church_id")
    first_name = require_text(payload, "first_name")
    last_name = (payload.get("last_name") or "").strip() or None
    family_name = resolved_family_name(payload, first_name, last_name)
    church = conn.execute("SELECT id FROM churches WHERE id = ?", (church_id,)).fetchone()
    if church is None:
        raise ValueError("Unknown church")
    existing = conn.execute("SELECT id FROM people WHERE id = ?", (person_id,)).fetchone()
    if existing:
        return
    conn.execute(
        """
        INSERT INTO people (id, church_id, first_name, family_name, last_name, created_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        (person_id, church_id, first_name, family_name, last_name, now_iso()),
    )


def apply_rename_person(conn, payload: dict) -> None:
    person_id = require_text(payload, "id")
    first_name = require_text(payload, "first_name")
    last_name = (payload.get("last_name") or "").strip() or None
    family_name = resolved_family_name(payload, first_name, last_name)
    person = conn.execute(
        "SELECT id FROM people WHERE id = ? AND removed_at IS NULL",
        (person_id,),
    ).fetchone()
    if person is None:
        raise ValueError("Person not found")
    conn.execute(
        """
        UPDATE people
        SET first_name = ?, family_name = ?, last_name = ?
        WHERE id = ?
        """,
        (first_name, family_name, last_name, person_id),
    )


def apply_remove_person(conn, payload: dict) -> None:
    person_id = require_text(payload, "id")
    conn.execute(
        "UPDATE people SET removed_at = ? WHERE id = ? AND removed_at IS NULL",
        (now_iso(), person_id),
    )
    conn.execute("DELETE FROM marks WHERE person_id = ?", (person_id,))


def get_or_create_session(conn, church_id: str, service_id: str, service_date: str):
    service = conn.execute(
        "SELECT id, church_id FROM services WHERE id = ?", (service_id,)
    ).fetchone()
    if service is None or service["church_id"] != church_id:
        raise ValueError("Unknown service")
    row = conn.execute(
        """
        SELECT * FROM attendance_sessions
        WHERE church_id = ? AND service_id = ? AND service_date = ?
        """,
        (church_id, service_id, service_date),
    ).fetchone()
    if row:
        return row
    session_id = str(uuid.uuid4())
    conn.execute(
        """
        INSERT INTO attendance_sessions (id, church_id, service_id, service_date)
        VALUES (?, ?, ?, ?)
        """,
        (session_id, church_id, service_id, service_date),
    )
    return conn.execute(
        "SELECT * FROM attendance_sessions WHERE id = ?", (session_id,)
    ).fetchone()


def apply_mark(conn, helper: dict, payload: dict) -> None:
    church_id = require_text(payload, "church_id")
    service_id = require_text(payload, "service_id")
    service_date = require_text(payload, "service_date")
    person_id = require_text(payload, "person_id")
    person = conn.execute(
        "SELECT id, church_id FROM people WHERE id = ? AND removed_at IS NULL",
        (person_id,),
    ).fetchone()
    if person is None:
        raise ValueError("Person not found")
    if person["church_id"] != church_id:
        raise ValueError("Person is not on this church roster")
    session = get_or_create_session(conn, church_id, service_id, service_date)
    existing = conn.execute(
        "SELECT person_id FROM marks WHERE session_id = ? AND person_id = ?",
        (session["id"], person_id),
    ).fetchone()
    if existing:
        return
    conn.execute(
        """
        INSERT INTO marks (session_id, person_id, helper_id, marked_at)
        VALUES (?, ?, ?, ?)
        """,
        (session["id"], person_id, helper["id"], now_iso()),
    )


def apply_unmark(conn, payload: dict) -> None:
    church_id = require_text(payload, "church_id")
    service_id = require_text(payload, "service_id")
    service_date = require_text(payload, "service_date")
    person_id = require_text(payload, "person_id")
    session = conn.execute(
        """
        SELECT id FROM attendance_sessions
        WHERE church_id = ? AND service_id = ? AND service_date = ?
        """,
        (church_id, service_id, service_date),
    ).fetchone()
    if session is None:
        return
    conn.execute(
        "DELETE FROM marks WHERE session_id = ? AND person_id = ?",
        (session["id"], person_id),
    )


def apply_close(conn, helper: dict, payload: dict, db_path=None, backup_dir=None) -> None:
    church_id = require_text(payload, "church_id")
    service_id = require_text(payload, "service_id")
    service_date = require_text(payload, "service_date")
    session = get_or_create_session(conn, church_id, service_id, service_date)
    if session["closed_at"]:
        return

    attendees = [
        dict(row)
        for row in conn.execute(
            """
            SELECT people.first_name, people.family_name, people.last_name
            FROM marks
            JOIN people ON people.id = marks.person_id
            WHERE marks.session_id = ? AND people.removed_at IS NULL
            """,
            (session["id"],),
        )
    ]
    if len(attendees) < config.MIN_CLOSE_COUNT:
        raise ValueError("A service cannot be marked complete with fewer than three people")

    conn.execute(
        """
        UPDATE attendance_sessions
        SET closed_at = ?, closed_by_helper_id = ?, email_attempted_at = ?
        WHERE id = ?
        """,
        (now_iso(), helper["id"], now_iso(), session["id"]),
    )
    conn.commit()

    church = conn.execute("SELECT name FROM churches WHERE id = ?", (church_id,)).fetchone()
    service = conn.execute("SELECT name FROM services WHERE id = ?", (service_id,)).fetchone()
    send_attendance_email(
        church["name"],
        service["name"],
        service_date,
        attendees,
    )
    maybe_monthly_backup(conn, service_date, db_path=db_path, backup_dir=backup_dir)
