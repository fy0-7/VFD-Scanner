package com.faisal.vfdscanner.data

import android.content.Context

val CITIES = listOf("Riyadh", "Jeddah", "Dammam")

/** Per-phone settings, chosen once. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var name: String
        get() = p.getString("name", "") ?: ""
        set(v) = p.edit().putString("name", v.trim()).apply()

    var city: String
        get() = p.getString("city", "") ?: ""
        set(v) = p.edit().putString("city", v).apply()

    var batchCode: String
        get() = p.getString("batch_code", "") ?: ""
        set(v) = p.edit().putString("batch_code", v.trim()).apply()

    /** "https://script.google.com/macros/s/…/exec#TOKEN" from the Sheet's VFD Scanner menu. */
    var connectionCode: String
        get() = p.getString("connection", "") ?: ""
        set(v) = p.edit().putString("connection", v.trim()).apply()

    var lastSync: Long
        get() = p.getLong("last_sync", 0)
        set(v) = p.edit().putLong("last_sync", v).apply()

    var lastSyncError: String?
        get() = p.getString("last_sync_error", null)
        set(v) = p.edit().putString("last_sync_error", v).apply()

    val isProfileSet get() = name.isNotBlank() && city in CITIES

    data class Connection(val url: String, val token: String)

    val connection: Connection? get() = parseConnection(connectionCode)

    companion object {
        fun parseConnection(code: String): Connection? = if (connectionProblem(code) == null) split(code) else null

        private fun split(code: String): Connection? {
            val c = code.replace(Regex("""\s+"""), "")
            val i = c.lastIndexOf('#')
            if (i <= 0) return null
            var url = c.substring(0, i)
            if (url.contains("/exec?")) url = url.substringBefore("/exec?") + "/exec"
            return Connection(url, c.substring(i + 1))
        }

        /** Why a connection code isn't usable, in plain words, or null if it's fine. */
        fun connectionProblem(code: String): String? {
            val c = code.replace(Regex("""\s+"""), "")
            if (c.isEmpty()) return null
            if (!c.startsWith("https://script.google.com/")) return "It must start with https://script.google.com/"
            if (!c.contains('#')) return "The # and the code after it are missing. Copy the whole code from the Sheet menu VFD Scanner › Show connection code."
            val conn = split(c) ?: return "The # and the code after it are missing."
            if (conn.url.endsWith("/dev")) return "This is the test link (/dev). Use the Web app URL ending in /exec from Deploy › Manage deployments."
            if (!conn.url.endsWith("/exec")) return "The link before the # must end with /exec."
            if (conn.token.length < 16) return "The part after the # is too short. Copy it again from the Sheet menu."
            return null
        }
    }
}
