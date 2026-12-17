package com.faisal.vfdscanner.ui

import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.faisal.vfdscanner.data.UpdateCode
import com.faisal.vfdscanner.scan.Families
import com.faisal.vfdscanner.scan.LabelAnalyzer
import android.media.AudioManager
import android.media.ToneGenerator
import com.faisal.vfdscanner.scan.LabelRead
import com.faisal.vfdscanner.scan.SerialCheck
import com.faisal.vfdscanner.scan.StabilityTracker
import com.faisal.vfdscanner.scan.analyzePhoto
import com.faisal.vfdscanner.scan.combineReads
import kotlinx.coroutines.launch
import java.io.File

/** What the scan screen hands to the confirm screen. */
data class Capture(val read: LabelRead, val photo: File, val photoConfirms: Boolean?)

private const val FRAMES_TO_LOCK = 3

@Composable
fun ScanScreen(
    batchCode: String,
    onBatchCode: (String) -> Unit,
    /** Serial (upper-case) -> where it is already logged, for this phone and the team Sheet. */
    known: Map<String, String>,
    logCount: Int,
    /** A serial that was just handled; it is not auto-captured again until another label is seen. */
    skipSerial: String?,
    onClearSkip: () -> Unit,
    onCaptured: (Capture) -> Unit,
    onOpenLog: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val executor = remember { ContextCompat.getMainExecutor(context) }

    var live by remember { mutableStateOf<LabelRead?>(null) }
    var stable by remember { mutableIntStateOf(0) }
    var capturing by remember { mutableStateOf(false) }
    var torch by remember { mutableStateOf(false) }
    var editCode by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val tracker = remember { StabilityTracker(FRAMES_TO_LOCK) }
    val beeper = remember { runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 100) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { beeper?.release() } }

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            // Analyse at ~1080p: small serial text needs the resolution.
            @Suppress("DEPRECATION")
            imageAnalysisTargetSize = CameraController.OutputSize(Size(1920, 1080))
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
        }
    }
    val analyzer = remember {
        LabelAnalyzer { read ->
            live = read
            stable = tracker.push(read)
        }
    }

    DisposableEffect(lifecycleOwner) {
        controller.setImageAnalysisAnalyzer(executor, analyzer)
        controller.bindToLifecycle(lifecycleOwner)
        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            analyzer.close()
        }
    }

    val onCapturedNow by rememberUpdatedState(onCaptured)

    fun capture(trigger: LabelRead?) {
        if (capturing) return
        capturing = true
        analyzer.paused = true
        val file = File(context.cacheDir, "pending_${System.currentTimeMillis()}.jpg")
        controller.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            executor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    scope.launch {
                        val photoRead = runCatching { analyzePhoto(context, file) }.getOrNull()
                        val (read, confirms) = if (photoRead != null) combineReads(trigger, photoRead)
                            else (trigger ?: LabelRead(null, null, null, emptyList(), SerialCheck.NONE)) to null
                        capturing = false
                        tracker.reset(); stable = 0
                        if (read.check == SerialCheck.MATCHED && confirms != false)
                            runCatching { beeper?.startTone(ToneGenerator.TONE_PROP_BEEP2, 250) }
                        onCapturedNow(Capture(read, file, confirms))
                    }
                }
                override fun onError(e: ImageCaptureException) {
                    capturing = false
                    analyzer.paused = false
                    error = "Couldn't take the photo: ${e.message}"
                }
            }
        )
    }

    // Auto-capture once the same verified model + serial has been seen in several frames.
    LaunchedEffect(stable, live?.serial) {
        val r = live ?: return@LaunchedEffect
        if (skipSerial != null && r.serial != null && !r.serial.equals(skipSerial, true)) onClearSkip()
        if (stable >= FRAMES_TO_LOCK && !capturing && !r.serial.equals(skipSerial, true)) capture(r)
    }

    LaunchedEffect(torch) { controller.enableTorch(torch) }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Aiming frame
        Box(
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 24.dp)
                .fillMaxWidth()
                .aspectRatio(1.6f)
                .border(BorderStroke(3.dp, Color.White.copy(alpha = 0.85f)), RoundedCornerShape(14.dp))
        )

        // Top bar
        Row(
            Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = { editCode = true },
                shape = RoundedCornerShape(50),
                color = Color.Black.copy(alpha = 0.6f),
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    if (batchCode.isBlank()) "Batch update code: tap to set" else "Batch: $batchCode",
                    color = if (batchCode.isBlank()) Color(0xFFFFD54F) else Color.White, fontSize = 15.sp, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            Surface(onClick = { torch = !torch }, shape = RoundedCornerShape(50),
                color = if (torch) Color(0xFFFFD54F) else Color.Black.copy(alpha = 0.6f)) {
                Text("Light", color = if (torch) Ink else Color.White, fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
            }
            Surface(onClick = onSettings, shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.6f)) {
                Text("⚙", color = Color.White, fontSize = 18.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
            }
            Surface(onClick = onOpenLog, shape = RoundedCornerShape(50), color = Red) {
                Text("Log ($logCount)", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp))
            }
        }

        // Bottom status + capture
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            StatusCard(live, stable, known, skipSerial)
            Spacer(Modifier.height(12.dp))
            Surface(
                onClick = { capture(live) },
                enabled = !capturing,
                shape = CircleShape,
                color = Color.White,
                border = BorderStroke(5.dp, Red),
                modifier = Modifier.size(76.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (capturing) CircularProgressIndicator(color = Red, modifier = Modifier.size(36.dp))
                }
            }
            Text("Captures automatically when verified. Tap to capture now.",
                color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
        }
    }

    if (editCode) {
        var v by remember { mutableStateOf(UpdateCode.parse(batchCode)) }
        AlertDialog(
            onDismissRequest = { editCode = false },
            title = { Text("New batch") },
            text = {
                Column {
                    Text("Every device you scan from now on gets this update code, until you start another batch.",
                        fontSize = 14.sp, color = Color.Gray)
                    Spacer(Modifier.height(10.dp))
                    UpdateCodeFields(v, { v = it })
                }
            },
            confirmButton = { Button(onClick = { onBatchCode(v.joined()); editCode = false }, enabled = v.isValid) { Text("Start batch") } },
            dismissButton = { TextButton(onClick = { editCode = false }) { Text("Cancel") } },
        )
    }
    error?.let {
        AlertDialog(onDismissRequest = { error = null }, title = { Text("Camera") }, text = { Text(it) },
            confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } })
    }
}

@Composable
private fun StatusCard(read: LabelRead?, stable: Int, known: Map<String, String>, skipSerial: String?) {
    val (msg, color) = when (read?.check) {
        SerialCheck.MATCHED ->
            if (read!!.serial.equals(skipSerial, true)) "Just handled. Point at the next sticker" to Color.White
            else if (read.model == null) "Barcode and S/N match. Looking for MODEL…" to Color(0xFFFFD54F)
            else "Barcode ✓  Printed S/N ✓  Hold steady… ${stable.coerceAtMost(FRAMES_TO_LOCK)}/$FRAMES_TO_LOCK" to Color(0xFF7CE38B)
        SerialCheck.BARCODE_ONLY -> "Barcode read. Printed S/N not readable yet. Move closer" to Color(0xFFFFD54F)
        SerialCheck.TEXT_ONLY -> "No barcode found. Move closer or tap capture to check by hand" to Color(0xFFFFD54F)
        SerialCheck.MISMATCH -> "Barcode and printed S/N DIFFER. Tap capture to check" to Color(0xFFFF8A80)
        else -> "Fit the whole sticker inside the frame" to Color.White
    }
    val existing = read?.serial?.let { known[it.uppercase()] }
    Surface(color = Color.Black.copy(alpha = 0.72f), shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp)) {
            Row {
                Text("MODEL", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.width(56.dp))
                Text(read?.model ?: "—", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            read?.model?.let { m ->
                Row {
                    Text("SHEET", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.width(56.dp))
                    Text(Families.sheetFor(m) ?: "new: $m", color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
                }
            }
            Row {
                Text("S/N", color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.width(56.dp))
                Text(read?.serial ?: read?.textSerial ?: "—", color = Color.White, fontSize = 18.sp,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(6.dp))
            Text(msg, color = color, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (existing != null && !read?.serial.equals(skipSerial, true))
                Text("Already logged: $existing", color = Color(0xFFFF8A80), fontSize = 14.sp)
        }
    }
}
