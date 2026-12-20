package org.lauderdalebaptist.attenders

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class ApiClient(private val prefs: Prefs) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    var token: String? = null

    fun baseUrl(): String {
        val address = prefs.serverAddress.trim().removePrefix("http://").removePrefix("https://")
        val host = if (address.contains(":")) address else "$address:8080"
        return "http://$host"
    }

    fun health(): Boolean {
        return try {
            val request = Request.Builder().url("${baseUrl()}/api/health").get().build()
            client.newCall(request).execute().use { it.isSuccessful }
        } catch (_: Exception) {
            false
        }
    }

    fun helpers(): List<Helper> {
        val json = get("/api/helpers")
        val array = json.getJSONArray("helpers")
        return buildList {
            for (i in 0 until array.length()) {
                val row = array.getJSONObject(i)
                add(Helper(row.getString("id"), row.getString("name")))
            }
        }
    }

    fun login(name: String, password: String): Pair<String, Helper> {
        val json = post("/api/login", JSONObject().put("name", name).put("password", password), auth = false)
        val helper = json.getJSONObject("helper")
        return json.getString("token") to Helper(helper.getString("id"), helper.getString("name"))
    }

    fun bootstrap(): JSONObject = get("/api/bootstrap")

    fun sync(ops: List<QueuedOp>): JSONObject {
        val operations = JSONArray()
        ops.forEach { op ->
            operations.put(
                JSONObject()
                    .put("id", op.id)
                    .put("type", op.type)
                    .put("payload", JSONObject(op.payloadJson))
            )
        }
        return post("/api/sync", JSONObject().put("operations", operations))
    }

    fun changePassword(current: String, newPassword: String) {
        post(
            "/api/password/change",
            JSONObject().put("current_password", current).put("new_password", newPassword),
        )
    }

    fun resetPassword(helperId: String, adminPassword: String, newPassword: String) {
        post(
            "/api/password/reset",
            JSONObject()
                .put("helper_id", helperId)
                .put("admin_password", adminPassword)
                .put("new_password", newPassword),
        )
    }

    private fun get(path: String): JSONObject {
        val builder = Request.Builder().url("${baseUrl()}$path").get()
        token?.let { builder.header("Authorization", "Bearer $it") }
        client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(errorMessage(body, response.code))
            }
            return JSONObject(body)
        }
    }

    private fun post(path: String, payload: JSONObject, auth: Boolean = true): JSONObject {
        val builder = Request.Builder()
            .url("${baseUrl()}$path")
            .post(payload.toString().toRequestBody(jsonType))
        if (auth) token?.let { builder.header("Authorization", "Bearer $it") }
        client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw ApiException(errorMessage(body, response.code))
            }
            return if (body.isBlank()) JSONObject() else JSONObject(body)
        }
    }

    private fun errorMessage(body: String, code: Int): String {
        return try {
            JSONObject(body).optString("error").ifBlank { "Request failed ($code)" }
        } catch (_: Exception) {
            "Request failed ($code)"
        }
    }
}

class ApiException(message: String) : Exception(message)
