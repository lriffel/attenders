package org.lauderdalebaptist.attenders

import org.json.JSONObject
import java.time.Instant
import java.util.UUID

class Repository(
    private val store: LocalStore,
    private val api: ApiClient,
    private val prefs: Prefs,
) {
    var helper: Helper? = null
        private set

    fun state(): AppState = store.loadState()

    fun pendingCount(): Int = store.pendingCount()

    fun refreshHelpers(): List<Helper> {
        return try {
            val helpers = api.helpers()
            store.saveHelpers(helpers)
            helpers
        } catch (_: Exception) {
            store.loadState().helpers
        }
    }

    fun login(name: String, password: String): Helper {
        if (password.length < 4) {
            throw ApiException("Password must be at least four characters")
        }
        return try {
            val (token, helper) = api.login(name, password)
            api.token = token
            this.helper = helper
            val (salt, hash) = Passwords.createVerifier(password)
            prefs.saveVerifier(helper.name, salt, hash)
            pullAndReplay()
            syncNow()
            helper
        } catch (error: Exception) {
            val verifier = prefs.verifier(name)
            if (verifier != null && Passwords.matches(password, verifier.first, verifier.second)) {
                val local = store.loadState().helpers.firstOrNull { it.name.equals(name, true) }
                    ?: Helper(name.lowercase(), name)
                helper = local
                api.token = null
                local
            } else if (error is ApiException) {
                throw error
            } else {
                throw ApiException("Cannot connect to the computer")
            }
        }
    }

    fun logout() {
        helper = null
        api.token = null
    }

    fun pullAndReplay() {
        if (api.token == null) return
        val json = api.bootstrap()
        store.replaceFromServer(json)
        store.reapplyQueue()
    }

    fun syncNow(): Boolean {
        if (api.token == null) {
            return store.pendingCount() == 0
        }
        return try {
            val ops = store.queuedOps()
            if (ops.isNotEmpty()) {
                val response = api.sync(ops)
                val results = response.getJSONArray("results")
                val done = mutableListOf<String>()
                for (i in 0 until results.length()) {
                    val row = results.getJSONObject(i)
                    if (row.optBoolean("ok") || row.optBoolean("duplicate")) {
                        done.add(row.getString("id"))
                    }
                }
                store.removeOps(done)
                store.replaceFromServer(response.getJSONObject("state"))
                store.reapplyQueue()
            } else {
                pullAndReplay()
            }
            store.pendingCount() == 0
        } catch (_: Exception) {
            false
        }
    }

    fun addPerson(
        churchId: String,
        first: String,
        last: String,
        group: String,
        serviceId: String,
        serviceDate: String,
    ) {
        val firstName = first.trim()
        val lastName = last.trim()
        val personId = UUID.randomUUID().toString()
        val addPayload = JSONObject()
            .put("id", personId)
            .put("church_id", churchId)
            .put("first_name", firstName)
            .put("family_name", Names.familyNameFor(firstName, lastName, group))
            .put("last_name", lastName)
        val markPayload = JSONObject()
            .put("church_id", churchId)
            .put("service_id", serviceId)
            .put("service_date", serviceDate)
            .put("person_id", personId)
            .put("helper_id", helper?.id ?: "")
            .put("marked_at", Instant.now().toString())
        store.enqueue(QueuedOp(UUID.randomUUID().toString(), "add_person", addPayload.toString()))
        store.enqueue(QueuedOp(UUID.randomUUID().toString(), "mark", markPayload.toString()))
        syncNow()
    }

    fun renamePerson(person: Person, first: String, last: String, group: String) {
        val firstName = first.trim()
        val lastName = last.trim()
        val payload = JSONObject()
            .put("id", person.id)
            .put("first_name", firstName)
            .put("family_name", Names.familyNameFor(firstName, lastName, group))
            .put("last_name", lastName)
        enqueue("rename_person", payload)
    }

    fun removePerson(person: Person) {
        enqueue("remove_person", JSONObject().put("id", person.id))
    }

    fun setPresent(
        churchId: String,
        serviceId: String,
        serviceDate: String,
        personId: String,
        present: Boolean,
    ) {
        val payload = JSONObject()
            .put("church_id", churchId)
            .put("service_id", serviceId)
            .put("service_date", serviceDate)
            .put("person_id", personId)
            .put("helper_id", helper?.id ?: "")
            .put("marked_at", Instant.now().toString())
        enqueue(if (present) "mark" else "unmark", payload)
    }

    fun closeService(churchId: String, serviceId: String, serviceDate: String) {
        val payload = JSONObject()
            .put("church_id", churchId)
            .put("service_id", serviceId)
            .put("service_date", serviceDate)
            .put("closed_at", Instant.now().toString())
        enqueue("close_service", payload)
    }

    fun changePassword(current: String, newPassword: String) {
        if (api.token == null) throw ApiException("Cannot connect to the computer")
        api.changePassword(current, newPassword)
        helper?.let {
            val (salt, hash) = Passwords.createVerifier(newPassword)
            prefs.saveVerifier(it.name, salt, hash)
        }
    }

    fun resetPassword(helperId: String, helperName: String, adminPassword: String, newPassword: String) {
        if (api.token == null) throw ApiException("Cannot connect to the computer")
        api.resetPassword(helperId, adminPassword, newPassword)
        val (salt, hash) = Passwords.createVerifier(newPassword)
        prefs.saveVerifier(helperName, salt, hash)
    }

    private fun enqueue(type: String, payload: JSONObject) {
        store.enqueue(QueuedOp(UUID.randomUUID().toString(), type, payload.toString()))
        syncNow()
    }
}
