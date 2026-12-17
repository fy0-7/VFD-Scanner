package com.faisal.vfdscanner.export

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.faisal.vfdscanner.data.Device
import com.faisal.vfdscanner.data.DeviceStore
import com.faisal.vfdscanner.ui.safeName
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Export layout (same for a folder and a ZIP):
 *
 *   VFD Log <date>/
 *     VFD Log.xlsx              one sheet per model, "Open photo" links
 *     photos/<MODEL>/<SERIAL>.jpg
 *
 * Links in Excel are relative, so keep the .xlsx and the photos folder together.
 */
object Exporter {

    private fun stamp() = SimpleDateFormat("yyyy-MM-dd HHmm", Locale.US).format(Date())

    private fun photoPath(d: Device) = "photos/${safeName(d.sheetName)}/${safeName(d.serial)}.jpg"

    private fun workbook(devices: List<Device>, store: DeviceStore): ByteArray {
        val sheets = devices.groupBy { it.sheetName.uppercase() }
            .toSortedMap()
            .map { (_, list) ->
                list.first().sheetName to list.sortedBy { it.scannedAt }.map { d ->
                    XRow(d.model, d.serial, d.code, d.verified.label, d.scannedAt,
                        if (store.photoFile(d) != null) photoPath(d) else null, by = d.by, city = d.city)
                }
            }
        return XlsxWriter.build(sheets)
    }

    private fun interface Sink { fun put(path: String, mime: String, write: (OutputStream) -> Unit) }

    private fun writeAll(devices: List<Device>, store: DeviceStore, sink: Sink) {
        sink.put("VFD Log.xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet") { it.write(workbook(devices, store)) }
        devices.forEach { d ->
            val f = store.photoFile(d) ?: return@forEach
            sink.put(photoPath(d), "image/jpeg") { out -> f.inputStream().use { it.copyTo(out) } }
        }
    }

    /** Writes into a folder the user picked with the system folder picker. Returns the new folder name. */
    fun toFolder(context: Context, treeUri: Uri, devices: List<Device>, store: DeviceStore): String {
        val root = DocumentFile.fromTreeUri(context, treeUri) ?: error("Can't open that folder")
        val name = "VFD Log ${stamp()}"
        val top = root.createDirectory(name) ?: error("Can't create a folder there")
        val dirs = mutableMapOf<String, DocumentFile>("" to top)
        fun dir(path: String): DocumentFile = dirs.getOrPut(path) {
            val parent = dir(path.substringBeforeLast('/', ""))
            val leaf = path.substringAfterLast('/')
            parent.findFile(leaf) ?: parent.createDirectory(leaf) ?: error("Can't create $path")
        }
        writeAll(devices, store) { path, mime, write ->
            val parent = dir(path.substringBeforeLast('/', ""))
            val file = parent.createFile(mime, path.substringAfterLast('/')) ?: error("Can't create $path")
            context.contentResolver.openOutputStream(file.uri)?.use(write) ?: error("Can't write $path")
        }
        return name
    }

    /** Builds a ZIP in the app cache for sharing (WhatsApp, email, Drive…). */
    fun toZip(context: Context, devices: List<Device>, store: DeviceStore): File {
        val dir = File(context.cacheDir, "exports").apply { deleteRecursively(); mkdirs() }
        val name = "VFD Log ${stamp()}"
        val zipFile = File(dir, "$name.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zip ->
            writeAll(devices, store) { path, _, write ->
                zip.putNextEntry(ZipEntry("$name/$path"))
                write(zip)
                zip.closeEntry()
            }
        }
        return zipFile
    }
}
