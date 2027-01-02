package org.lauderdalebaptist.attenders

import android.content.Context

class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("attenders", Context.MODE_PRIVATE)

    var serverAddress: String
        get() = prefs.getString("server_address", "") ?: ""
        set(value) {
            prefs.edit().putString("server_address", value.trim()).apply()
        }

    var churchId: String
        get() = prefs.getString("church_id", "") ?: ""
        set(value) {
            prefs.edit().putString("church_id", value.trim()).apply()
        }

    fun saveVerifier(helperName: String, saltHex: String, hashHex: String) {
        prefs.edit()
            .putString("verifier_salt_$helperName", saltHex)
            .putString("verifier_hash_$helperName", hashHex)
            .apply()
    }

    fun verifier(helperName: String): Pair<String, String>? {
        val salt = prefs.getString("verifier_salt_$helperName", null) ?: return null
        val hash = prefs.getString("verifier_hash_$helperName", null) ?: return null
        return salt to hash
    }
}
