package com.faisal.vfdscanner.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.faisal.vfdscanner.data.Device
import com.faisal.vfdscanner.data.DeviceStore
import com.faisal.vfdscanner.data.RemoteEntry
import com.faisal.vfdscanner.data.Settings
import com.faisal.vfdscanner.data.UpdateCode
import com.faisal.vfdscanner.scan.Families
import com.faisal.vfdscanner.data.Verified
import com.faisal.vfdscanner.scan.LabelParser
import com.faisal.vfdscanner.scan.SerialCheck
import java.io.File

/**
 * Shows the captured photo and what was read, lets the user correct it, and saves it.
 * A serial number that is not fully verified (barcode + printed S/N + photo) can only be
 * saved after the user ticks that they compared it character by character.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConfirmScreen(
    capture: Capture,
    batchCode: String,
    store: DeviceStore,
    settings: Settings,
    existingModels: List<String>,
    onRescan: () -> Unit,
    onSaved: (serial: String, message: String) -> Unit,
    onOpenExisting: (Device) -> Unit,
) {
    val read = capture.read
    val autoSerial = read.serial
    var serial by remember { mutableStateOf(autoSerial ?: read.textSerial ?: "") }
    var model by remember { mutableStateOf(read.model ?: "") }
    var sheet by remember { mutableStateOf(read.model?.let { Families.sheetOrModel(it) } ?: "") }
    /** The sheet follows the model until the user types their own. */
    var sheetAuto by remember { mutableStateOf(true) }
    var code by remember { mutableStateOf(UpdateCode.parse(batchCode)) }
    var checked by remember { mutableStateOf(false) }
    var zoom by remember { mutableStateOf(false) }
    var duplicate by remember { mutableStateOf<Device?>(null) }
    var remoteDuplicate by remember { mutableStateOf<RemoteEntry?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    val clean = LabelParser.cleanSerial(serial) ?: ""
    val untouched = autoSerial != null && clean == autoSerial
    val fullyVerified = read.check == SerialCheck.MATCHED && untouched && capture.photoConfirms != false
    val verified = when {
        fullyVerified -> Verified.BARCODE_AND_TEXT
        untouched && (read.check == SerialCheck.MATCHED || read.check == SerialCheck.BARCODE_ONLY) -> Verified.BARCODE_CONFIRMED
        clean.isNotEmpty() && clean == read.textSerial && read.check == SerialCheck.TEXT_ONLY -> Verified.TEXT_CONFIRMED
        else -> Verified.MANUAL_CONFIRMED
    }
    val needsTick = !fullyVerified
    val canSave = clean.isNotEmpty() && model.isNotBlank() && sheet.isNotBlank() && code.isValid && (!needsTick || checked)

    fun newDevice(id: Long = 0) = Device(
        id = id, serial = clean, model = LabelParser.cleanModel(model) ?: model.trim(), code = code.joined(),
        scannedAt = System.currentTimeMillis(), photo = null, verified = verified,
        by = settings.name, city = settings.city, sheet = sheet.trim(),
    )

    /** Moves the pending photo into the app's photo folder and returns its file name. */
    fun keepPhoto(): String? {
        val name = "${safeName(clean)}_${System.currentTimeMillis()}.jpg"
        val dest = File(store.photoDir, name)
        val ok = capture.photo.renameTo(dest) || runCatching { capture.photo.copyTo(dest, true); capture.photo.delete() }.isSuccess
        return if (ok) name else null
    }

    fun save() {
        val existing = store.findBySerial(clean)
        if (existing != null) { duplicate = existing; return }
        val inSheet = store.findRemote(clean)
        if (inSheet != null) { remoteDuplicate = inSheet; return }
        val d = newDevice().copy(photo = keepPhoto())
        if (store.insert(d)) onSaved(clean, "Saved $clean to sheet ${d.sheetName}")
        else problem = "Couldn't save: this serial number is already in the log."
    }

    Column(
        Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Check the scan", fontSize = 26.sp, fontWeight = FontWeight.Black)

        // Photo
        val img = rememberPhoto(capture.photo, 1400)
        Box(
            Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEEEEEE))
                .clickable { zoom = true },
            contentAlignment = Alignment.Center,
        ) {
            if (img != null) Image(img, "Sticker photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            Text("Tap to zoom", fontSize = 12.sp, color = Color.White,
                modifier = Modifier.align(Alignment.BottomEnd).padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
        }

        VerificationPanel(capture, untouched)

        // Serial number
        Column {
            Text("Serial number", fontWeight = FontWeight.SemiBold)
            Text(
                serialForChecking(clean.ifEmpty { "—" }, highlight = !fullyVerified),
                fontFamily = FontFamily.Monospace, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(vertical = 6.dp),
            )
            OutlinedTextField(
                value = serial, onValueChange = { serial = it; checked = false },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                label = { Text("Edit if needed") },
            )
            if (read.check == SerialCheck.MISMATCH) {
                Spacer(Modifier.height(8.dp))
                Text("Pick the value that matches the sticker:", color = Red, fontWeight = FontWeight.SemiBold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    read.barcodeSerials.forEach { b ->
                        AssistChip(onClick = { serial = b; checked = false }, label = { Text("Barcode: $b", fontFamily = FontFamily.Monospace) })
                    }
                    read.textSerial?.let { t ->
                        AssistChip(onClick = { serial = t; checked = false }, label = { Text("Printed: $t", fontFamily = FontFamily.Monospace) })
                    }
                }
            }
            if (clean.isNotEmpty() && !LabelParser.isPlausibleSerial(clean))
                Text("This doesn't look like a full serial number. Check it.", color = Amber, fontSize = 14.sp)
        }

        // Model (full, with size) and the sheet (device family) it goes on
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = model,
                onValueChange = { model = it; if (sheetAuto) sheet = Families.sheetOrModel(it) },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                label = { Text("Model (with size)") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
            )
            OutlinedTextField(
                value = sheet, onValueChange = { sheet = it; sheetAuto = false }, singleLine = true,
                modifier = Modifier.fillMaxWidth(), label = { Text("Sheet (device family)") },
            )
            val family = Families.sheetFor(model)
            val similar = remember(sheet, existingModels, family) {
                if (sheet.isBlank() || family != null) emptyList()
                else LabelParser.similarModels(sheet.trim(), existingModels).take(3)
            }
            when {
                family != null && sheet == family ->
                    Text("Known device family", fontSize = 13.sp, color = Green)
                similar.isNotEmpty() -> {
                    Text("Close to an existing sheet, did you mean:", fontSize = 13.sp, color = Amber)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        similar.forEach { m -> AssistChip(onClick = { sheet = m; sheetAuto = false }, label = { Text(m) }) }
                    }
                }
                sheet.isNotBlank() && existingModels.none { it.equals(sheet.trim(), true) } ->
                    Text("New sheet: \"${sheet.trim()}\" will be created.", fontSize = 13.sp, color = Color.Gray)
            }
        }

        UpdateCodeFields(code, { code = it })

        if (needsTick) {
            Surface(color = Color(0xFFFFF4E0), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Amber)) {
                Row(Modifier.fillMaxWidth().clickable { checked = !checked }.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { checked = it })
                    Text("I compared every character of the serial number with the sticker", fontSize = 15.sp)
                }
            }
        }

        problem?.let { Text(it, color = Red) }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = { capture.photo.delete(); onRescan() }, modifier = Modifier.weight(1f).height(52.dp)) {
                Text("Rescan")
            }
            Button(
                onClick = { save() }, enabled = canSave, modifier = Modifier.weight(1f).height(52.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Red),
            ) { Text("Save", fontWeight = FontWeight.Bold) }
        }
    }

    if (zoom) ZoomPhotoDialog(capture.photo) { zoom = false }

    duplicate?.let { old ->
        DuplicateDialog(
            store = store, existing = old, newDevice = newDevice(), newPhoto = capture.photo,
            onKeepExisting = {
                duplicate = null; capture.photo.delete()
                onSaved(clean, "Kept the saved entry for $clean")
            },
            onReplace = {
                val oldPhoto = old.photo
                val replaced = newDevice(id = old.id).copy(photo = keepPhoto(), remoteSerial = old.remoteSerial)
                if (store.update(replaced)) {
                    if (oldPhoto != null && oldPhoto != replaced.photo) File(store.photoDir, oldPhoto).delete()
                    duplicate = null
                    onSaved(clean, "Replaced $clean (sheet ${replaced.sheetName})")
                } else problem = "Couldn't replace the entry."
            },
            onEditNew = { duplicate = null },
            onEditExisting = { duplicate = null; capture.photo.delete(); onOpenExisting(old) },
        )
    }

    remoteDuplicate?.let { other ->
        RemoteDuplicateDialog(
            other = other, newDevice = newDevice(), newPhoto = capture.photo,
            onKeepExisting = {
                remoteDuplicate = null; capture.photo.delete()
                onSaved(clean, "Kept the Sheet entry for $clean")
            },
            onReplace = {
                val d = newDevice().copy(photo = keepPhoto(), force = true)
                remoteDuplicate = null
                if (store.insert(d)) onSaved(clean, "Will replace $clean in the Sheet (sheet ${d.sheetName})")
                else problem = "Couldn't save."
            },
            onEditNew = { remoteDuplicate = null },
        )
    }
}

@Composable
private fun RemoteDuplicateDialog(
    other: RemoteEntry, newDevice: Device, newPhoto: File,
    onKeepExisting: () -> Unit, onReplace: () -> Unit, onEditNew: () -> Unit,
) {
    Dialog(onDismissRequest = onEditNew) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Already in the team Sheet", fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text(other.serial, fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("In the Sheet", fontWeight = FontWeight.Bold)
                        Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFEEEEEE)),
                            contentAlignment = Alignment.Center) { Text("Photo in Drive", color = Color.Gray, fontSize = 12.sp) }
                        Text("Model", fontSize = 11.sp, color = Color.Gray); Text(other.model, fontSize = 14.sp)
                        Text("Scanned by", fontSize = 11.sp, color = Color.Gray); Text(other.by.ifBlank { "—" }, fontSize = 14.sp)
                        Text("City", fontSize = 11.sp, color = Color.Gray); Text(other.city.ifBlank { "—" }, fontSize = 14.sp)
                    }
                    EntryColumn("New scan", newPhoto, newDevice, Modifier.weight(1f),
                        compareTo = newDevice.copy(model = other.model, code = newDevice.code))
                }
                HorizontalDivider()
                Button(onClick = onKeepExisting, modifier = Modifier.fillMaxWidth()) { Text("Keep the Sheet entry") }
                Button(onClick = onReplace, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Replace it with my scan") }
                OutlinedButton(onClick = onEditNew, modifier = Modifier.fillMaxWidth()) { Text("Edit my scan") }
            }
        }
    }
}

@Composable
private fun VerificationPanel(capture: Capture, untouched: Boolean) {
    val read = capture.read
    val rows = buildList {
        when (read.check) {
            SerialCheck.MATCHED -> add(true to "Barcode and printed S/N match")
            SerialCheck.BARCODE_ONLY -> add(false to "Barcode read, but printed S/N couldn't be read to confirm it")
            SerialCheck.TEXT_ONLY -> add(false to "No barcode found. S/N read from printed text only")
            SerialCheck.MISMATCH -> add(false to "Barcode and printed S/N are DIFFERENT")
            SerialCheck.NONE -> add(false to "No serial number found. Type it in")
        }
        when (capture.photoConfirms) {
            true -> add(true to "Barcode confirmed again on the full photo")
            false -> add(false to "Barcode on the full photo is different. Check carefully")
            null -> if (read.check == SerialCheck.MATCHED) add(false to "Barcode not visible on the full photo (blurred?)")
        }
        if (!untouched && read.serial != null) add(false to "Serial number was edited by hand")
        if (read.model == null) add(false to "Model not found. Type it in")
    }
    val allOk = rows.all { it.first }
    Surface(
        color = if (allOk) Color(0xFFE8F5EC) else Color(0xFFFFF4E0),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(if (allOk) "Verified" else "Needs your check", fontWeight = FontWeight.Bold, color = if (allOk) Green else Amber)
            rows.forEach { (ok, t) ->
                Row { Text(if (ok) "✓  " else "!  ", color = if (ok) Green else Amber, fontWeight = FontWeight.Bold); Text(t, fontSize = 14.sp) }
            }
        }
    }
}

@Composable
private fun DuplicateDialog(
    store: DeviceStore,
    existing: Device,
    newDevice: Device,
    newPhoto: File,
    onKeepExisting: () -> Unit,
    onReplace: () -> Unit,
    onEditNew: () -> Unit,
    onEditExisting: () -> Unit,
) {
    Dialog(onDismissRequest = onEditNew) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.White) {
            Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Serial number already logged", fontSize = 20.sp, fontWeight = FontWeight.Black)
                Text(existing.serial, fontFamily = FontFamily.Monospace, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    EntryColumn("Saved", store.photoFile(existing), existing, Modifier.weight(1f))
                    EntryColumn("New scan", newPhoto, newDevice, Modifier.weight(1f), compareTo = existing)
                }
                HorizontalDivider()
                Button(onClick = onKeepExisting, modifier = Modifier.fillMaxWidth()) { Text("Keep saved entry") }
                Button(onClick = onReplace, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Replace with new scan") }
                OutlinedButton(onClick = onEditNew, modifier = Modifier.fillMaxWidth()) { Text("Edit new scan") }
                OutlinedButton(onClick = onEditExisting, modifier = Modifier.fillMaxWidth()) { Text("Edit saved entry") }
            }
        }
    }
}

@Composable
private fun EntryColumn(title: String, photo: File?, d: Device, modifier: Modifier, compareTo: Device? = null) {
    val img = rememberPhoto(photo, 600)
    @Composable fun field(label: String, value: String, other: String?) {
        val differs = other != null && !other.equals(value, ignoreCase = true)
        Text(label, fontSize = 11.sp, color = Color.Gray)
        Text(value.ifBlank { "—" }, fontSize = 14.sp, fontWeight = if (differs) FontWeight.Bold else FontWeight.Normal,
            color = if (differs) Red else Ink)
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontWeight = FontWeight.Bold)
        Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFEEEEEE))) {
            if (img != null) Image(img, title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        field("Model", d.model, compareTo?.model)
        field("Update code", d.code, compareTo?.code)
        field("Date", formatDate(d.scannedAt), null)
        field("Scanned by", listOf(d.by, d.city).filter { it.isNotBlank() }.joinToString(", "), null)
        field("Checked by", d.verified.label, null)
    }
}
