package com.faisal.vfdscanner.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** How the serial number of a saved entry was confirmed. */
enum class Verified(val label: String) {
    BARCODE_AND_TEXT("Barcode + printed S/N"),
    BARCODE_CONFIRMED("Barcode, checked by user"),
    TEXT_CONFIRMED("Printed S/N, checked by user"),
    MANUAL_CONFIRMED("Typed/edited, checked by user");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: MANUAL_CONFIRMED
    }
}

/** Upload state of an entry to the team's Google Sheet. */
enum class SyncState { PENDING, SYNCED, CONFLICT, ERROR;
    companion object { fun of(s: String?) = entries.firstOrNull { it.name == s } ?: PENDING }
}

data class Device(
    val id: Long = 0,
    val serial: String,
    val model: String,
    val code: String,
    val scannedAt: Long,
    /** File name inside the app's photos folder, or null. */
    val photo: String?,
    val verified: Verified,
    val by: String = "",
    val city: String = "",
    val sync: SyncState = SyncState.PENDING,
    /** Serial number as last uploaded to the Sheet (null = never uploaded). */
    val remoteSerial: String? = null,
    val photoUploaded: Boolean = false,
    /** Conflict details (JSON from the Sheet) or the last error. */
    val syncMsg: String? = null,
    /** Next upload replaces an existing Sheet row with the same serial. */
    val force: Boolean = false,
    /** Sheet (device family) this entry goes on; the model keeps the full size. */
    val sheet: String = "",
) {
    val sheetName: String get() = sheet.ifBlank { model }
}

/** A serial number that is in the team's Sheet (from any phone). */
data class RemoteEntry(val serial: String, val model: String, val by: String, val city: String)

/**
 * Local SQLite store. The serial number column is UNIQUE (case-insensitive),
 * so the same serial number can never be written twice on this phone.
 * The team-wide check happens in the Google Sheet script.
 */
class DeviceStore private constructor(private val context: Context) :
    SQLiteOpenHelper(context, "devices.db", null, 3) {

    companion object {
        @Volatile private var instance: DeviceStore? = null
        fun get(context: Context): DeviceStore =
            instance ?: synchronized(this) { instance ?: DeviceStore(context.applicationContext).also { instance = it } }
    }

    private val _changes = MutableStateFlow(0)
    /** Increments after every write, so screens can reload. */
    val changes: StateFlow<Int> = _changes
    private fun changed() { _changes.value++ }

    val photoDir: File get() = File(context.filesDir, "photos").apply { mkdirs() }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE devices(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                serial TEXT NOT NULL UNIQUE COLLATE NOCASE,
                model TEXT NOT NULL,
                code TEXT NOT NULL DEFAULT '',
                scanned_at INTEGER NOT NULL,
                photo TEXT,
                verified TEXT NOT NULL
            )"""
        )
        db.execSQL("CREATE INDEX idx_model ON devices(model COLLATE NOCASE)")
        onUpgrade(db, 1, 3)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE devices ADD COLUMN scanned_by TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE devices ADD COLUMN city TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE devices ADD COLUMN sync TEXT NOT NULL DEFAULT 'PENDING'")
            db.execSQL("ALTER TABLE devices ADD COLUMN remote_serial TEXT")
            db.execSQL("ALTER TABLE devices ADD COLUMN photo_up INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE devices ADD COLUMN sync_msg TEXT")
            db.execSQL("ALTER TABLE devices ADD COLUMN force INTEGER NOT NULL DEFAULT 0")
            db.execSQL("CREATE TABLE tombstones(serial TEXT PRIMARY KEY COLLATE NOCASE)")
            db.execSQL("CREATE TABLE remote(serial TEXT PRIMARY KEY COLLATE NOCASE, model TEXT, who TEXT, city TEXT)")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE devices ADD COLUMN sheet TEXT NOT NULL DEFAULT ''")
            // Group existing entries into family sheets and re-upload them so the team Sheet moves them too.
            db.rawQuery("SELECT id, model FROM devices", null).use { c ->
                while (c.moveToNext()) {
                    db.execSQL("UPDATE devices SET sheet = ?, sync = 'PENDING' WHERE id = ?",
                        arrayOf<Any>(com.faisal.vfdscanner.scan.Families.sheetOrModel(c.getString(1)), c.getLong(0)))
                }
            }
        }
    }

    private val cols = "id, serial, model, code, scanned_at, photo, verified, scanned_by, city, sync, remote_serial, photo_up, sync_msg, force, sheet"

    private fun Cursor.toDevice() = Device(
        id = getLong(0), serial = getString(1), model = getString(2), code = getString(3),
        scannedAt = getLong(4), photo = getString(5), verified = Verified.of(getString(6)),
        by = getString(7), city = getString(8), sync = SyncState.of(getString(9)),
        remoteSerial = getString(10), photoUploaded = getInt(11) == 1, syncMsg = getString(12), force = getInt(13) == 1,
        sheet = getString(14),
    )

    private fun query(where: String = "", args: Array<String>? = null, order: String = "scanned_at DESC") =
        readableDatabase.rawQuery("SELECT $cols FROM devices $where ORDER BY $order", args)
            .use { c -> buildList { while (c.moveToNext()) add(c.toDevice()) } }

    fun all(): List<Device> = query()
    fun pending(): List<Device> = query("WHERE sync = 'PENDING'", order = "scanned_at ASC")
    fun byId(id: Long): Device? = query("WHERE id = ?", arrayOf(id.toString())).firstOrNull()
    fun findBySerial(serial: String): Device? = query("WHERE serial = ? COLLATE NOCASE", arrayOf(serial)).firstOrNull()

    private fun values(d: Device) = ContentValues().apply {
        put("serial", d.serial); put("model", d.model); put("code", d.code)
        put("scanned_at", d.scannedAt); put("photo", d.photo); put("verified", d.verified.name)
        put("scanned_by", d.by); put("city", d.city); put("sync", d.sync.name)
        put("remote_serial", d.remoteSerial); put("photo_up", if (d.photoUploaded) 1 else 0)
        put("sync_msg", d.syncMsg); put("force", if (d.force) 1 else 0)
        put("sheet", d.sheetName)
    }

    /** Inserts; returns false if the serial number already exists (UNIQUE constraint). */
    fun insert(d: Device): Boolean =
        (writableDatabase.insertWithOnConflict("devices", null, values(d), SQLiteDatabase.CONFLICT_IGNORE) != -1L)
            .also { if (it) changed() }

    /** Updates the row with [d].id. Returns false if the new serial clashes with another row. */
    fun update(d: Device): Boolean = try {
        (writableDatabase.updateWithOnConflict(
            "devices", values(d), "id = ?", arrayOf(d.id.toString()), SQLiteDatabase.CONFLICT_ABORT
        ) == 1).also { if (it) changed() }
    } catch (e: android.database.sqlite.SQLiteConstraintException) { false }

    /** Deletes locally; if it was uploaded, also queues removal from the Sheet. */
    fun delete(d: Device) {
        writableDatabase.delete("devices", "id = ?", arrayOf(d.id.toString()))
        d.remoteSerial?.let {
            writableDatabase.insertWithOnConflict("tombstones", null, ContentValues().apply { put("serial", it) }, SQLiteDatabase.CONFLICT_IGNORE)
            writableDatabase.delete("remote", "serial = ?", arrayOf(it))
        }
        d.photo?.let { File(photoDir, it).delete() }
        changed()
    }

    fun photoFile(d: Device): File? = d.photo?.let { File(photoDir, it) }?.takeIf { it.exists() }

    // ---- Sheet sync bookkeeping ----

    fun tombstones(): List<String> = readableDatabase.rawQuery("SELECT serial FROM tombstones", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    fun clearTombstone(serial: String) { writableDatabase.delete("tombstones", "serial = ?", arrayOf(serial)) }

    fun replaceRemote(items: List<RemoteEntry>) {
        if (items.toSet() == remote().toSet()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("remote", null, null)
            items.forEach {
                db.insertWithOnConflict("remote", null, ContentValues().apply {
                    put("serial", it.serial); put("model", it.model); put("who", it.by); put("city", it.city)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
        changed()
    }

    fun remote(): List<RemoteEntry> = readableDatabase.rawQuery("SELECT serial, model, who, city FROM remote", null)
        .use { c -> buildList { while (c.moveToNext()) add(RemoteEntry(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "")) } }

    fun findRemote(serial: String): RemoteEntry? =
        readableDatabase.rawQuery("SELECT serial, model, who, city FROM remote WHERE serial = ? COLLATE NOCASE", arrayOf(serial))
            .use { c -> if (c.moveToFirst()) RemoteEntry(c.getString(0), c.getString(1) ?: "", c.getString(2) ?: "", c.getString(3) ?: "") else null }
}
