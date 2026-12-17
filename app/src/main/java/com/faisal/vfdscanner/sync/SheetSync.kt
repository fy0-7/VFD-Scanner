package com.faisal.vfdscanner.sync

import android.content.Context
import android.graphics.Bitmap
import android.util.Base64
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.faisal.vfdscanner.data.Device
import com.faisal.vfdscanner.data.DeviceStore
import com.faisal.vfdscanner.data.RemoteEntry
import com.faisal.vfdscanner.data.Settings
import com.faisal.vfdscanner.data.SyncState
import com.faisal.vfdscanner.ui.loadBitmap
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** What the Sheet already holds for a serial number (sent back on a conflict). */
data class SheetEntry(
    val serial: String, val model: String, val code: String, val date: Long?,
    val by: String, val city: String, val photoUrl: String?, val tab: String,
) {
    fun toJson(): String = JSONObject().apply {
        put("serial", serial); put("model", model); put("code", code); put("date", date ?: JSONObject.NULL)
        put("by", by); put("city", city); put("photoUrl", photoUrl ?: JSONObject.NULL); put("tab", tab)
    }.toString()

    companion object {
        fun from(o: JSONObject) = SheetEntry(
            serial = o.optString("serial"), model = o.optString("model"), code = o.optString("code"),
            date = if (o.isNull("date")) null else o.optLong("date"),
            by = o.optString("by"), city = o.optString("city"),
            photoUrl = if (o.isNull("photoUrl")) null else o.optString("photoUrl"), tab = o.optString("tab"),
        )
        fun parse(json: String?): SheetEntry? = json?.let { runCatching { from(JSONObject(it)) }.getOrNull() }
    }
}

class AuthException : Exception("Wrong connection code")

/** Talks to the Google Sheet's Apps Script web app. */
class SheetClient(private val conn: Settings.Connection) {

    /** POSTs [body] (+ token) and returns the JSON reply. Follows Apps Script's redirect to the result. */
    fun call(body: JSONObject): JSONObject {
        body.put("token", conn.token)
        val bytes = body.toString().toByteArray(Charsets.UTF_8)
        var http = (URL(conn.url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            instanceFollowRedirects = false
            connectTimeout = 20_000; readTimeout = 90_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setFixedLengthStreamingMode(bytes.size)
        }
        http.outputStream.use { it.write(bytes) }
        var code = http.responseCode
        var hops = 0
        while (code in 300..399 && hops++ < 5) {
            val next = http.getHeaderField("Location") ?: break
            http.disconnect()
            http = (URL(next).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"; instanceFollowRedirects = false
                connectTimeout = 20_000; readTimeout = 90_000
            }
            code = http.responseCode
        }
        if (code !in 200..299) throw IOException("HTTP $code")
        val text = http.inputStream.bufferedReader().use { it.readText() }
        http.disconnect()
        val json = runCatching { JSONObject(text) }.getOrElse {
            // An HTML page instead of JSON usually means the web app is not shared with "Anyone".
            throw IllegalStateException("The Sheet didn't answer as expected. Check the deployment is set to \"Anyone\".")
        }
        if (json.optBoolean("auth")) throw AuthException()
        return json
    }

    fun ping(): String = call(JSONObject().put("action", "ping")).let {
        if (it.optBoolean("ok")) it.optString("sheet") else throw IllegalStateException(it.optString("error"))
    }
}

object SheetSync {

    private const val WORK = "sheet-sync"

    /** Queues an upload that runs as soon as there is internet (also after the app is closed). */
    fun request(context: Context) {
        val work = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(WORK, ExistingWorkPolicy.APPEND_OR_REPLACE, work)
    }

    private fun photoBase64(file: java.io.File): String? {
        val bmp = loadBitmap(file, 1600) ?: return null
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 85, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    enum class Outcome { DONE, RETRY, NOT_SET_UP }

    /** Uploads everything waiting, then refreshes the team's serial list. */
    fun run(context: Context): Outcome {
        val settings = Settings(context)
        val conn = settings.connection ?: return Outcome.NOT_SET_UP
        val store = DeviceStore.get(context)
        val client = SheetClient(conn)
        try {
            for (serial in store.tombstones()) {
                val r = client.call(JSONObject().put("action", "delete").put("serial", serial))
                if (r.optBoolean("ok")) store.clearTombstone(serial) else if (r.optBoolean("retry")) return Outcome.RETRY
            }
            for (d in store.pending()) {
                if (!upload(context, client, store, d)) return Outcome.RETRY
            }
            val r = client.call(JSONObject().put("action", "serials"))
            if (r.optBoolean("ok")) {
                val arr = r.optJSONArray("items") ?: JSONArray()
                store.replaceRemote((0 until arr.length()).map { i ->
                    val a = arr.getJSONArray(i)
                    RemoteEntry(a.optString(0), a.optString(1), a.optString(2), a.optString(3))
                })
            }
            settings.lastSync = System.currentTimeMillis()
            settings.lastSyncError = null
            return Outcome.DONE
        } catch (e: AuthException) {
            settings.lastSyncError = "Wrong connection code. Check Settings."
            return Outcome.DONE // retrying won't help until the code is fixed
        } catch (e: Exception) {
            settings.lastSyncError = e.message ?: e.javaClass.simpleName
            return Outcome.RETRY
        }
    }

    /** Returns false if the upload should be retried later (network / busy). */
    private fun upload(context: Context, client: SheetClient, store: DeviceStore, d: Device): Boolean {
        val photoFile = store.photoFile(d)
        val body = JSONObject()
            .put("action", "upsert").put("serial", d.serial).put("model", d.model).put("code", d.code)
            .put("date", d.scannedAt).put("by", d.by).put("city", d.city).put("force", d.force)
            .put("sheet", d.sheetName)
        d.remoteSerial?.let { body.put("oldSerial", it) }
        val sendingPhoto = !d.photoUploaded && photoFile != null
        if (sendingPhoto) photoBase64(photoFile!!)?.let { body.put("photo", it) }

        val r = client.call(body)
        val latest = store.byId(d.id) ?: return true // deleted meanwhile
        if (latest != d) return true // edited meanwhile: it is still PENDING and goes in the next round
        when {
            r.optBoolean("ok") -> store.update(d.copy(
                sync = SyncState.SYNCED, remoteSerial = d.serial, photoUploaded = d.photoUploaded || sendingPhoto,
                syncMsg = null, force = false,
            ))
            r.has("conflict") -> {
                val other = SheetEntry.from(r.getJSONObject("conflict"))
                // An earlier upload of this same entry may have reached the Sheet without us hearing back.
                val isOurs = other.serial.equals(d.serial, true) && other.by == d.by &&
                        other.date != null && kotlin.math.abs(other.date - d.scannedAt) < 2_000
                if (isOurs) {
                    val mine = d.copy(remoteSerial = d.serial)
                    store.update(mine)
                    return upload(context, client, store, mine) // now updates our own row
                }
                store.update(d.copy(sync = SyncState.CONFLICT, syncMsg = other.toJson()))
            }
            r.optBoolean("retry") -> return false
            else -> store.update(d.copy(sync = SyncState.ERROR, syncMsg = r.optString("error", "Upload failed")))
        }
        return true
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = when (SheetSync.run(applicationContext)) {
        SheetSync.Outcome.RETRY -> if (runAttemptCount < 8) Result.retry() else Result.failure()
        else -> Result.success()
    }
}
