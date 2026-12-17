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
        fun parseConnection(code: String): Connection? {
            val c = code.trim()
            val i = c.lastIndexOf('#')
            if (i <= 0) return null
            val url = c.substring(0, i)
            val token = c.substring(i + 1)
            if (!url.startsWith("https://script.google.com/") || !url.endsWith("/exec") || token.length < 16) return null
            return Connection(url, token)
        }
    }
}
