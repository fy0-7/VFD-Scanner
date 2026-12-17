package com.faisal.vfdscanner.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import com.faisal.vfdscanner.data.Device
import com.faisal.vfdscanner.data.DeviceStore
import com.faisal.vfdscanner.data.Verified
import com.faisal.vfdscanner.data.SyncState
import com.faisal.vfdscanner.sync.SheetEntry
import androidx.compose.ui.platform.LocalUriHandler
import com.faisal.vfdscanner.scan.LabelParser
import com.faisal.vfdscanner.scan.Families
import com.faisal.vfdscanner.data.UpdateCode
import java.io.File

@Composable
fun LogScreen(
    store: DeviceStore,
    devices: List<Device>,
    busy: String?,
    /** null = not connected to a Sheet. */
    syncStatus: String?,
    onSyncNow: () -> Unit,
    onSettings: () -> Unit,
    onBack: () -> Unit,
    onOpen: (Device) -> Unit,
    onExportFolder: () -> Unit,
    onShareZip: () -> Unit,
) {
    val models = remember(devices) { devices.map { it.sheetName }.distinctBy { it.uppercase() }.sortedBy { it.uppercase() } }
    var tab by remember { mutableIntStateOf(0) }
    if (tab > models.size) tab = 0
    var q by remember { mutableStateOf("") }

    val shown = remember(devices, tab, q, models) {
        val byTab = if (tab == 0) devices else devices.filter { it.sheetName.equals(models[tab - 1], true) }
        val nq = q.trim().uppercase().replace(" ", "")
        if (nq.isEmpty()) byTab else byTab.filter { (it.serial + it.model + it.code).uppercase().contains(nq) }
    }

    Column(Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Scan", fontSize = 16.sp) }
            Text("Log", fontSize = 24.sp, fontWeight = FontWeight.Black, modifier = Modifier.weight(1f))
            Text("${devices.size} devices", color = Color.Gray, modifier = Modifier.padding(end = 8.dp))
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onExportFolder, enabled = devices.isNotEmpty() && busy == null, modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Export to folder") }
            OutlinedButton(onClick = onShareZip, enabled = devices.isNotEmpty() && busy == null, modifier = Modifier.weight(1f)) {
                Text("Share as ZIP")
            }
        }
        busy?.let { Text(it, color = Color.Gray, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(syncStatus ?: "Not connected to the team Sheet", fontSize = 13.sp,
                color = if (syncStatus == null) Amber else Color.Gray, modifier = Modifier.weight(1f))
            if (syncStatus != null) TextButton(onClick = onSyncNow) { Text("Sync now") }
            else TextButton(onClick = onSettings) { Text("Settings") }
        }
        OutlinedTextField(
            value = q, onValueChange = { q = it }, singleLine = true, placeholder = { Text("Search serial, model or code") },
            modifier = Modifier.fillMaxWidth().padding(12.dp),
        )
        if (models.isNotEmpty()) {
            ScrollableTabRow(selectedTabIndex = tab, edgePadding = 8.dp, containerColor = Color.White, contentColor = Red) {
                Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("All (${devices.size})") })
                models.forEachIndexed { i, m ->
                    val n = devices.count { it.sheetName.equals(m, true) }
                    Tab(selected = tab == i + 1, onClick = { tab = i + 1 }, text = { Text("$m ($n)") })
                }
            }
        }
        if (shown.isEmpty()) {
            Text(if (devices.isEmpty()) "No devices yet. Scan a sticker to start." else "No matches.",
                color = Color.Gray, modifier = Modifier.padding(24.dp))
        }
        LazyColumn(Modifier.weight(1f)) {
            items(shown, key = { it.id }) { d ->
                LogRow(store, d) { onOpen(d) }
                HorizontalDivider(color = Color(0xFFEEEEEE))
            }
        }
    }
}

@Composable
private fun LogRow(store: DeviceStore, d: Device, onClick: () -> Unit) {
    val img = rememberPhoto(store.photoFile(d), 200)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFFEEEEEE))) {
            if (img != null) Image(img, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Spacer(Modifier.size(12.dp))
        Column(Modifier.weight(1f)) {
            Text(d.serial, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            val sub = listOfNotNull(d.model, d.code.ifBlank { null }, formatDate(d.scannedAt))
            Text(sub.joinToString("  ·  "), color = Color.Gray, fontSize = 13.sp)
        }
        Column(horizontalAlignment = Alignment.End) {
            val (t, c) = when (d.sync) {
                SyncState.SYNCED -> "In Sheet ✓" to Green
                SyncState.PENDING -> "Waiting to upload" to Color.Gray
                SyncState.CONFLICT -> "Already in Sheet!" to Red
                SyncState.ERROR -> "Upload problem" to Red
            }
            Text(t, fontSize = 11.sp, color = c, fontWeight = FontWeight.SemiBold)
            if (d.verified != Verified.BARCODE_AND_TEXT) Text("checked by hand", fontSize = 10.sp, color = Amber)
        }
    }
}

/** View, edit or delete one saved entry. */
@Composable
fun DetailScreen(
    store: DeviceStore,
    device: Device,
    existingModels: List<String>,
    onBack: () -> Unit,
    onChanged: (String) -> Unit,
) {
    val uri = LocalUriHandler.current
    var serial by remember { mutableStateOf(device.serial) }
    var model by remember { mutableStateOf(device.model) }
    var sheet by remember { mutableStateOf(device.sheetName) }
    var code by remember { mutableStateOf(UpdateCode.parse(device.code)) }
    var zoom by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val photo = store.photoFile(device)
    val img = rememberPhoto(photo, 1400)
    val clean = LabelParser.cleanSerial(serial) ?: ""
    val serialChanged = clean != device.serial

    Column(
        Modifier.fillMaxSize().background(Color.White).statusBarsPadding().navigationBarsPadding().imePadding()
            .verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Log", fontSize = 16.sp) }
            Text("Entry", fontSize = 24.sp, fontWeight = FontWeight.Black)
        }
        Box(Modifier.fillMaxWidth().height(240.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFEEEEEE))
            .clickable(enabled = photo != null) { zoom = true }, contentAlignment = Alignment.Center) {
            if (img != null) Image(img, "Sticker photo", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
            else Text("No photo", color = Color.Gray)
        }
        Text("Saved ${formatDate(device.scannedAt)}  ·  ${device.verified.label}", color = Color.Gray, fontSize = 13.sp)
        Text("Scanned by ${device.by.ifBlank { "—" }}  ·  ${device.city.ifBlank { "—" }}", color = Color.Gray, fontSize = 13.sp)
        when (device.sync) {
            SyncState.CONFLICT -> {
                val other = SheetEntry.parse(device.syncMsg)
                androidx.compose.material3.Surface(color = Color(0xFFFFEBEE), shape = RoundedCornerShape(12.dp)) {
                    Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("This serial number is already in the team Sheet", fontWeight = FontWeight.Bold, color = Red)
                        if (other != null) {
                            Text("Tab ${other.tab}  ·  model ${other.model}  ·  code ${other.code.ifBlank { "—" }}", fontSize = 14.sp)
                            Text("Scanned by ${other.by.ifBlank { "—" }} (${other.city.ifBlank { "—" }})" +
                                    (other.date?.let { " on ${formatDate(it)}" } ?: ""), fontSize = 14.sp)
                            other.photoUrl?.let { url -> TextButton(onClick = { runCatching { uri.openUri(url) } }) { Text("Open their photo") } }
                        }
                        Button(onClick = {
                            store.update(device.copy(force = true, sync = SyncState.PENDING, syncMsg = null)); onChanged("Will replace the Sheet entry")
                        }, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Red)) {
                            Text("Replace the Sheet entry with mine")
                        }
                        OutlinedButton(onClick = { store.delete(device); onChanged("Kept the Sheet entry, removed mine") },
                            modifier = Modifier.fillMaxWidth()) { Text("Keep theirs, delete mine") }
                        Text("Or correct the serial number below and save.", fontSize = 13.sp, color = Color.Gray)
                    }
                }
            }
            SyncState.ERROR -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Upload problem: ${device.syncMsg ?: ""}", color = Red, fontSize = 14.sp, modifier = Modifier.weight(1f))
                TextButton(onClick = { store.update(device.copy(sync = SyncState.PENDING, syncMsg = null)); onChanged("Retrying upload") }) { Text("Retry") }
            }
            else -> {}
        }
        Text(serialForChecking(clean.ifEmpty { "—" }, highlight = true), fontFamily = FontFamily.Monospace,
            fontSize = 24.sp, fontWeight = FontWeight.Bold)
        OutlinedTextField(serial, { serial = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Serial number") },
            textStyle = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 18.sp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
        OutlinedTextField(model, { model = it; Families.sheetFor(it)?.let { f -> sheet = f } }, singleLine = true,
            modifier = Modifier.fillMaxWidth(), label = { Text("Model (with size)") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters))
        OutlinedTextField(sheet, { sheet = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            label = { Text("Sheet (device family)") })
        val similar = remember(sheet, existingModels) {
            if (Families.sheetFor(model) != null) emptyList()
            else LabelParser.similarModels(sheet.trim(), existingModels.filterNot { it.equals(device.sheetName, true) }).take(3)
        }
        if (similar.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            similar.forEach { m -> OutlinedButton(onClick = { sheet = m }) { Text(m, fontSize = 12.sp) } }
        }
        UpdateCodeFields(code, { code = it })
        if (serialChanged) Text("You are changing the serial number. It will be marked as typed by hand.", color = Amber, fontSize = 14.sp)
        problem?.let { Text(it, color = Red) }

        Button(
            onClick = {
                if (clean.isEmpty() || model.isBlank() || sheet.isBlank()) { problem = "Serial number, model and sheet are required."; return@Button }
                if (!code.isValid) { problem = "Fill all three update code boxes, or leave them all empty."; return@Button }
                val clash = store.findBySerial(clean)
                if (clash != null && clash.id != device.id) {
                    problem = "Serial number $clean is already in the log (sheet ${clash.model})."
                    return@Button
                }
                val updated = device.copy(
                    serial = clean, model = LabelParser.cleanModel(model) ?: model.trim(), code = code.joined(), sheet = sheet.trim(),
                    verified = if (serialChanged) Verified.MANUAL_CONFIRMED else device.verified,
                    sync = SyncState.PENDING, syncMsg = null,
                )
                if (store.update(updated)) onChanged("Saved changes") else problem = "Couldn't save changes."
            },
            modifier = Modifier.fillMaxWidth().height(50.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Red),
        ) { Text("Save changes") }
        OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) { Text("Delete entry", color = Red) }
    }

    if (zoom && photo != null) ZoomPhotoDialog(photo) { zoom = false }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete this entry?") },
        text = { Text("${device.serial} (${device.model}) and its photo will be removed from this phone" +
            (if (device.remoteSerial != null) " and from the team Sheet" else "") + ". This can't be undone.") },
        confirmButton = { TextButton(onClick = { store.delete(device); confirmDelete = false; onChanged("Deleted ${device.serial}") }) { Text("Delete", color = Red) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
