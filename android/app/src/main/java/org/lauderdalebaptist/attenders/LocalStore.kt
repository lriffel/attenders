package org.lauderdalebaptist.attenders

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

class LocalStore(context: Context) : SQLiteOpenHelper(context, "attenders-local.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE helpers (
              id TEXT PRIMARY KEY,
              name TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE churches (
              id TEXT PRIMARY KEY,
              code TEXT NOT NULL,
              name TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE services (
              id TEXT PRIMARY KEY,
              church_id TEXT NOT NULL,
              name TEXT NOT NULL,
              weekday INTEGER NOT NULL,
              start_time TEXT NOT NULL,
              sort_order INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE people (
              id TEXT PRIMARY KEY,
              church_id TEXT NOT NULL,
              first_name TEXT NOT NULL,
              last_name TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE sessions (
              id TEXT PRIMARY KEY,
              church_id TEXT NOT NULL,
              service_id TEXT NOT NULL,
              service_date TEXT NOT NULL,
              closed_at TEXT
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE marks (
              session_id TEXT NOT NULL,
              person_id TEXT NOT NULL,
              helper_id TEXT NOT NULL,
              marked_at TEXT NOT NULL,
              PRIMARY KEY (session_id, person_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE queue (
              id TEXT PRIMARY KEY,
              type TEXT NOT NULL,
              payload TEXT NOT NULL,
              created_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        seedCatalog(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL(
                """
                CREATE TABLE people_without_family (
                  id TEXT PRIMARY KEY,
                  church_id TEXT NOT NULL,
                  first_name TEXT NOT NULL,
                  last_name TEXT
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO people_without_family (id, church_id, first_name, last_name)
                SELECT id, church_id, first_name, last_name FROM people
                """.trimIndent()
            )
            db.execSQL("DROP TABLE people")
            db.execSQL("ALTER TABLE people_without_family RENAME TO people")
        }
    }

    private fun seedCatalog(db: SQLiteDatabase) {
        val churches = listOf(
            Church("flbc", "FLBC", "Fort Lauderdale Baptist Church"),
            Church("mbbc", "MBBC", "Miami Beach Baptist Church"),
        )
        churches.forEach { church ->
            db.insert("churches", null, ContentValues().apply {
                put("id", church.id)
                put("code", church.code)
                put("name", church.name)
            })
        }
        val services = listOf(
            ChurchService("flbc-sunday-school", "flbc", "Sunday School", 6, "10:00", 1),
            ChurchService("flbc-sunday-morning", "flbc", "Sunday Morning", 6, "11:00", 2),
            ChurchService("flbc-sunday-evening", "flbc", "Sunday Evening", 6, "18:00", 3),
            ChurchService("flbc-wednesday-evening", "flbc", "Wednesday Evening", 2, "19:00", 4),
            ChurchService("mbbc-sunday-afternoon", "mbbc", "Sunday Afternoon", 6, "14:30", 1),
            ChurchService("mbbc-sunday-school", "mbbc", "Sunday School", 6, "15:45", 2),
            ChurchService("mbbc-sunday-evening", "mbbc", "Sunday Evening", 6, "17:00", 3),
            ChurchService("mbbc-thursday-evening", "mbbc", "Thursday Evening", 3, "19:00", 4),
        )
        services.forEach { service ->
            db.insert("services", null, ContentValues().apply {
                put("id", service.id)
                put("church_id", service.churchId)
                put("name", service.name)
                put("weekday", service.weekday)
                put("start_time", service.startTime)
                put("sort_order", service.sortOrder)
            })
        }
        listOf("Alice", "Leigh", "Matthew", "Luke", "Andrew", "Melissa", "Angela").forEach { name ->
            db.insert("helpers", null, ContentValues().apply {
                put("id", name.lowercase())
                put("name", name)
            })
        }
    }

    fun loadState(): AppState {
        val db = readableDatabase
        return AppState(
            churches = queryChurches(db),
            services = queryServices(db),
            helpers = queryHelpers(db),
            people = queryPeople(db),
            sessions = querySessions(db),
            marks = queryMarks(db),
        )
    }

    fun replaceFromServer(json: JSONObject) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("helpers", null, null)
            db.delete("churches", null, null)
            db.delete("services", null, null)
            db.delete("people", null, null)
            db.delete("sessions", null, null)
            db.delete("marks", null, null)
            json.getJSONArray("helpers").forEachObject { row ->
                db.insert("helpers", null, ContentValues().apply {
                    put("id", row.getString("id"))
                    put("name", row.getString("name"))
                })
            }
            json.getJSONArray("churches").forEachObject { row ->
                db.insert("churches", null, ContentValues().apply {
                    put("id", row.getString("id"))
                    put("code", row.getString("code"))
                    put("name", row.getString("name"))
                })
            }
            json.getJSONArray("services").forEachObject { row ->
                db.insert("services", null, ContentValues().apply {
                    put("id", row.getString("id"))
                    put("church_id", row.getString("church_id"))
                    put("name", row.getString("name"))
                    put("weekday", row.getInt("weekday"))
                    put("start_time", row.getString("start_time"))
                    put("sort_order", row.getInt("sort_order"))
                })
            }
            json.getJSONArray("people").forEachObject { row ->
                db.insert("people", null, ContentValues().apply {
                    put("id", row.getString("id"))
                    put("church_id", row.getString("church_id"))
                    put("first_name", row.getString("first_name"))
                    put("last_name", row.optionalString("last_name"))
                })
            }
            json.getJSONArray("sessions").forEachObject { row ->
                db.insert("sessions", null, ContentValues().apply {
                    put("id", row.getString("id"))
                    put("church_id", row.getString("church_id"))
                    put("service_id", row.getString("service_id"))
                    put("service_date", row.getString("service_date"))
                    put("closed_at", row.optionalString("closed_at"))
                })
            }
            json.getJSONArray("marks").forEachObject { row ->
                db.insert("marks", null, ContentValues().apply {
                    put("session_id", row.getString("session_id"))
                    put("person_id", row.getString("person_id"))
                    put("helper_id", row.getString("helper_id"))
                    put("marked_at", row.getString("marked_at"))
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun saveHelpers(helpers: List<Helper>) {
        val db = writableDatabase
        db.delete("helpers", null, null)
        helpers.forEach { helper ->
            db.insert("helpers", null, ContentValues().apply {
                put("id", helper.id)
                put("name", helper.name)
            })
        }
    }

    fun enqueue(op: QueuedOp) {
        writableDatabase.insert("queue", null, ContentValues().apply {
            put("id", op.id)
            put("type", op.type)
            put("payload", op.payloadJson)
            put("created_at", System.currentTimeMillis())
        })
        applyLocally(op)
    }

    fun queuedOps(): List<QueuedOp> {
        val ops = mutableListOf<QueuedOp>()
        readableDatabase.rawQuery(
            "SELECT id, type, payload FROM queue ORDER BY created_at, rowid",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                ops.add(QueuedOp(cursor.getString(0), cursor.getString(1), cursor.getString(2)))
            }
        }
        return ops
    }

    fun removeOps(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        ids.forEach { id -> db.delete("queue", "id = ?", arrayOf(id)) }
    }

    fun pendingCount(): Int {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM queue", null).use { cursor ->
            cursor.moveToFirst()
            return cursor.getInt(0)
        }
    }

    fun reapplyQueue() {
        queuedOps().forEach { applyLocally(it) }
    }

    private fun applyLocally(op: QueuedOp) {
        val payload = JSONObject(op.payloadJson)
        val db = writableDatabase
        when (op.type) {
            "add_person" -> {
                val firstName = payload.getString("first_name")
                val lastName = payload.optionalString("last_name")
                db.insertWithOnConflict(
                    "people",
                    null,
                    ContentValues().apply {
                        put("id", payload.getString("id"))
                        put("church_id", payload.getString("church_id"))
                        put("first_name", firstName)
                        put("last_name", lastName)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            "rename_person" -> {
                val firstName = payload.getString("first_name")
                val lastName = payload.optionalString("last_name")
                db.update(
                    "people",
                    ContentValues().apply {
                        put("first_name", firstName)
                        put("last_name", lastName)
                    },
                    "id = ?",
                    arrayOf(payload.getString("id")),
                )
            }
            "remove_person" -> {
                val personId = payload.getString("id")
                db.delete("people", "id = ?", arrayOf(personId))
                db.delete("marks", "person_id = ?", arrayOf(personId))
            }
            "mark" -> {
                val session = localSession(
                    payload.getString("church_id"),
                    payload.getString("service_id"),
                    payload.getString("service_date"),
                )
                val existing = db.rawQuery(
                    "SELECT person_id FROM marks WHERE session_id = ? AND person_id = ?",
                    arrayOf(session.id, payload.getString("person_id")),
                ).use { it.moveToFirst() }
                if (!existing) {
                    db.insert("marks", null, ContentValues().apply {
                        put("session_id", session.id)
                        put("person_id", payload.getString("person_id"))
                        put("helper_id", payload.optString("helper_id"))
                        put("marked_at", payload.optString("marked_at"))
                    })
                }
            }
            "unmark" -> {
                val session = findSession(
                    payload.getString("church_id"),
                    payload.getString("service_id"),
                    payload.getString("service_date"),
                ) ?: return
                db.delete(
                    "marks",
                    "session_id = ? AND person_id = ?",
                    arrayOf(session.id, payload.getString("person_id")),
                )
            }
            "close_service" -> {
                val session = localSession(
                    payload.getString("church_id"),
                    payload.getString("service_id"),
                    payload.getString("service_date"),
                )
                db.update(
                    "sessions",
                    ContentValues().apply { put("closed_at", payload.optString("closed_at")) },
                    "id = ?",
                    arrayOf(session.id),
                )
            }
        }
    }

    fun findSession(churchId: String, serviceId: String, serviceDate: String): AttendanceSession? {
        readableDatabase.rawQuery(
            """
            SELECT id, church_id, service_id, service_date, closed_at
            FROM sessions
            WHERE church_id = ? AND service_id = ? AND service_date = ?
            """.trimIndent(),
            arrayOf(churchId, serviceId, serviceDate),
        ).use { cursor ->
            if (!cursor.moveToFirst()) return null
            return AttendanceSession(
                cursor.getString(0),
                cursor.getString(1),
                cursor.getString(2),
                cursor.getString(3),
                cursor.getString(4),
            )
        }
    }

    fun localSession(churchId: String, serviceId: String, serviceDate: String): AttendanceSession {
        findSession(churchId, serviceId, serviceDate)?.let { return it }
        val session = AttendanceSession(
            id = "local-$churchId-$serviceId-$serviceDate",
            churchId = churchId,
            serviceId = serviceId,
            serviceDate = serviceDate,
            closedAt = null,
        )
        writableDatabase.insert("sessions", null, ContentValues().apply {
            put("id", session.id)
            put("church_id", session.churchId)
            put("service_id", session.serviceId)
            put("service_date", session.serviceDate)
        })
        return session
    }

    fun presentIds(churchId: String, serviceId: String, serviceDate: String): Set<String> {
        val session = findSession(churchId, serviceId, serviceDate) ?: return emptySet()
        val ids = mutableSetOf<String>()
        readableDatabase.rawQuery(
            "SELECT person_id FROM marks WHERE session_id = ?",
            arrayOf(session.id),
        ).use { cursor ->
            while (cursor.moveToNext()) ids.add(cursor.getString(0))
        }
        return ids
    }

    private fun queryHelpers(db: SQLiteDatabase): List<Helper> {
        val rows = mutableListOf<Helper>()
        db.rawQuery("SELECT id, name FROM helpers ORDER BY name COLLATE NOCASE", null).use { cursor ->
            while (cursor.moveToNext()) rows.add(Helper(cursor.getString(0), cursor.getString(1)))
        }
        return rows
    }

    private fun queryChurches(db: SQLiteDatabase): List<Church> {
        val rows = mutableListOf<Church>()
        db.rawQuery("SELECT id, code, name FROM churches ORDER BY code", null).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(Church(cursor.getString(0), cursor.getString(1), cursor.getString(2)))
            }
        }
        return rows
    }

    private fun queryServices(db: SQLiteDatabase): List<ChurchService> {
        val rows = mutableListOf<ChurchService>()
        db.rawQuery(
            "SELECT id, church_id, name, weekday, start_time, sort_order FROM services ORDER BY church_id, sort_order",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    ChurchService(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getInt(3),
                        cursor.getString(4),
                        cursor.getInt(5),
                    )
                )
            }
        }
        return rows
    }

    private fun queryPeople(db: SQLiteDatabase): List<Person> {
        val rows = mutableListOf<Person>()
        db.rawQuery(
            """
            SELECT id, church_id, first_name, last_name
            FROM people
            ORDER BY last_name COLLATE NOCASE, first_name COLLATE NOCASE
            """.trimIndent(),
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    Person(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                    )
                )
            }
        }
        return rows
    }

    private fun querySessions(db: SQLiteDatabase): List<AttendanceSession> {
        val rows = mutableListOf<AttendanceSession>()
        db.rawQuery(
            "SELECT id, church_id, service_id, service_date, closed_at FROM sessions",
            null,
        ).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    AttendanceSession(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                        cursor.getString(4),
                    )
                )
            }
        }
        return rows
    }

    private fun queryMarks(db: SQLiteDatabase): List<Mark> {
        val rows = mutableListOf<Mark>()
        db.rawQuery("SELECT session_id, person_id, helper_id, marked_at FROM marks", null).use { cursor ->
            while (cursor.moveToNext()) {
                rows.add(
                    Mark(
                        cursor.getString(0),
                        cursor.getString(1),
                        cursor.getString(2),
                        cursor.getString(3),
                    )
                )
            }
        }
        return rows
    }
}

private fun JSONArray.forEachObject(block: (JSONObject) -> Unit) {
    for (index in 0 until length()) block(getJSONObject(index))
}

private fun JSONObject.optionalString(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return optString(key).ifBlank { null }
}
