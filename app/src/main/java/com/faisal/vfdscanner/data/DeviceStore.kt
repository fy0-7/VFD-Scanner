package com.faisal.vfdscanner.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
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

data class Device(
    val id: Long = 0,
    val serial: String,
    val model: String,
    val code: String,
    val scannedAt: Long,
    /** File name inside the app's photos folder, or null. */
    val photo: String?,
    val verified: Verified,
)

/**
 * Local SQLite store. The serial number column is UNIQUE (case-insensitive),
 * so the same serial number can never be written twice, whatever the model.
 */
class DeviceStore(private val context: Context) :
    SQLiteOpenHelper(context, "devices.db", null, 1) {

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
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    private fun Cursor.toDevice() = Device(
        id = getLong(0), serial = getString(1), model = getString(2), code = getString(3),
        scannedAt = getLong(4), photo = getString(5), verified = Verified.of(getString(6)),
    )

    private val cols = "id, serial, model, code, scanned_at, photo, verified"

    fun all(): List<Device> = readableDatabase
        .rawQuery("SELECT $cols FROM devices ORDER BY scanned_at DESC", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.toDevice()) } }

    fun findBySerial(serial: String): Device? = readableDatabase
        .rawQuery("SELECT $cols FROM devices WHERE serial = ? COLLATE NOCASE", arrayOf(serial))
        .use { c -> if (c.moveToFirst()) c.toDevice() else null }

    fun models(): List<String> = readableDatabase
        .rawQuery("SELECT DISTINCT model FROM devices ORDER BY model COLLATE NOCASE", null)
        .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun values(d: Device) = ContentValues().apply {
        put("serial", d.serial); put("model", d.model); put("code", d.code)
        put("scanned_at", d.scannedAt); put("photo", d.photo); put("verified", d.verified.name)
    }

    /** Inserts; returns false if the serial number already exists (UNIQUE constraint). */
    fun insert(d: Device): Boolean =
        writableDatabase.insertWithOnConflict("devices", null, values(d), SQLiteDatabase.CONFLICT_IGNORE) != -1L

    /** Updates the row with [d].id. Returns false if the new serial clashes with another row. */
    fun update(d: Device): Boolean = try {
        writableDatabase.updateWithOnConflict(
            "devices", values(d), "id = ?", arrayOf(d.id.toString()), SQLiteDatabase.CONFLICT_ABORT
        ) == 1
    } catch (e: android.database.sqlite.SQLiteConstraintException) { false }

    fun delete(d: Device) {
        writableDatabase.delete("devices", "id = ?", arrayOf(d.id.toString()))
        d.photo?.let { File(photoDir, it).delete() }
    }

    fun photoFile(d: Device): File? = d.photo?.let { File(photoDir, it) }?.takeIf { it.exists() }
}
