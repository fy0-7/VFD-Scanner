package com.faisal.vfdscanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.faisal.vfdscanner.data.Device
import com.faisal.vfdscanner.data.DeviceStore
import com.faisal.vfdscanner.data.Settings
import com.faisal.vfdscanner.data.SyncState
import com.faisal.vfdscanner.export.Exporter
import com.faisal.vfdscanner.sync.SheetSync
import com.faisal.vfdscanner.ui.Capture
import com.faisal.vfdscanner.ui.ConfirmScreen
import com.faisal.vfdscanner.ui.DetailScreen
import com.faisal.vfdscanner.ui.LogScreen
import com.faisal.vfdscanner.ui.Red
import com.faisal.vfdscanner.ui.ScanScreen
import com.faisal.vfdscanner.ui.SettingsScreen
import com.faisal.vfdscanner.ui.formatDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private sealed interface Screen {
    data object Scan : Screen
    data class Confirm(val capture: Capture) : Screen
    data object Log : Screen
    data class Detail(val device: Device) : Screen
    data object Setup : Screen
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = Red)) { App() }
        }
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val store = remember { DeviceStore.get(context) }
    val settings = remember { Settings(context) }
    val scope = rememberCoroutineScope()
    val snackbar = remember { SnackbarHostState() }

    var screen by remember { mutableStateOf<Screen>(if (settings.isProfileSet) Screen.Scan else Screen.Setup) }
    var settingsVersion by remember { mutableStateOf(0) }
    val version by store.changes.collectAsState()
    val devices = remember(version) { store.all() }
    val remote = remember(version) { store.remote() }
    var batchCode by remember { mutableStateOf(settings.batchCode) }
    var skipSerial by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }

    fun toast(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }
    fun sync() = SheetSync.request(context)

    // Upload anything waiting when the app opens, after settings change, and after each save/edit/delete.
    LaunchedEffect(settingsVersion) { if (settings.connection != null) sync() }

    var hasCamera by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasCamera = it }
    LaunchedEffect(screen == Screen.Scan) { if (screen == Screen.Scan && !hasCamera) askCamera.launch(Manifest.permission.CAMERA) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Exporting…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Exporter.toFolder(context, uri, devices, store) } }
            busy = null
            result.onSuccess { toast("Exported to folder \"$it\"") }.onFailure { toast("Export failed: ${it.message}") }
        }
    }

    fun shareZip() {
        busy = "Preparing ZIP…"
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { Exporter.toZip(context, devices, store) } }
            busy = null
            result.onSuccess { file ->
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "application/zip"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(send, "Share VFD log"))
            }.onFailure { toast("Couldn't make the ZIP: ${it.message}") }
        }
    }

    val models = remember(devices) {
        (com.faisal.vfdscanner.scan.Families.ALL.map { it.sheet } + devices.map { it.sheetName }).distinctBy { it.uppercase() }
    }
    val known = remember(devices, remote) {
        buildMap {
            remote.forEach { put(it.serial.uppercase(), "team Sheet, ${it.model}, by ${it.by.ifBlank { "?" }} (${it.city.ifBlank { "?" }})") }
            devices.forEach { put(it.serial.uppercase(), "this phone, sheet ${it.sheetName}") }
        }
    }
    val syncStatus: String? = remember(devices, version, settingsVersion) {
        if (settings.connection == null) null else {
            val waiting = devices.count { it.sync == SyncState.PENDING }
            val problems = devices.count { it.sync == SyncState.CONFLICT || it.sync == SyncState.ERROR }
            buildList {
                add(if (waiting == 0) "All uploaded" else "$waiting waiting to upload")
                if (problems > 0) add("$problems need attention")
                settings.lastSyncError?.let { add(it) }
                    ?: settings.lastSync.takeIf { it > 0 }?.let { add("last sync ${formatDate(it)}") }
            }.joinToString("  ·  ")
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (val s = screen) {
            Screen.Setup -> {
                if (settings.isProfileSet) BackHandler { screen = Screen.Scan }
                SettingsScreen(settings, firstRun = !settings.isProfileSet) {
                    settingsVersion++
                    screen = Screen.Scan
                }
            }

            Screen.Scan -> if (hasCamera) ScanScreen(
                batchCode = batchCode,
                onBatchCode = { batchCode = it; settings.batchCode = it },
                known = known,
                logCount = devices.size,
                skipSerial = skipSerial,
                onClearSkip = { skipSerial = null },
                onCaptured = { screen = Screen.Confirm(it) },
                onOpenLog = { screen = Screen.Log },
                onSettings = { screen = Screen.Setup },
            ) else NoCamera { askCamera.launch(Manifest.permission.CAMERA) }

            is Screen.Confirm -> {
                BackHandler { s.capture.photo.delete(); skipSerial = s.capture.read.serial; screen = Screen.Scan }
                ConfirmScreen(
                    capture = s.capture, batchCode = batchCode, store = store, settings = settings, existingModels = models,
                    onRescan = { skipSerial = null; screen = Screen.Scan },
                    onSaved = { serial, msg -> skipSerial = serial; screen = Screen.Scan; toast(msg); sync() },
                    onOpenExisting = { screen = Screen.Detail(it) },
                )
            }

            Screen.Log -> {
                BackHandler { screen = Screen.Scan }
                LogScreen(
                    store = store, devices = devices, busy = busy,
                    syncStatus = syncStatus, onSyncNow = { sync(); toast("Syncing…") }, onSettings = { screen = Screen.Setup },
                    onBack = { screen = Screen.Scan },
                    onOpen = { screen = Screen.Detail(it) },
                    onExportFolder = { pickFolder.launch(null) },
                    onShareZip = { shareZip() },
                )
            }

            is Screen.Detail -> {
                BackHandler { screen = Screen.Log }
                DetailScreen(
                    store = store, device = store.byId(s.device.id) ?: s.device, existingModels = models,
                    onBack = { screen = Screen.Log },
                    onChanged = { msg -> screen = Screen.Log; toast(msg); sync() },
                )
            }
        }
        SnackbarHost(snackbar, Modifier.align(Alignment.BottomCenter).padding(bottom = 120.dp))
    }
}

@Composable
private fun NoCamera(onAsk: () -> Unit) {
    Column(
        Modifier.fillMaxSize().background(Color.White).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("VFD Scanner needs the camera to read stickers.")
        Button(onClick = onAsk, colors = ButtonDefaults.buttonColors(containerColor = Red)) { Text("Allow camera") }
        Text("If you chose \"Don't allow\" before, enable it in Settings › Apps › VFD Scanner › Permissions.", color = Color.Gray)
    }
}
