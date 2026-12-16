package com.faisal.vfdscanner.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Red = Color(0xFFE3261C)
val Green = Color(0xFF1B7F3B)
val Amber = Color(0xFFB86E00)
val Ink = Color(0xFF111111)

fun formatDate(ms: Long): String = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(Date(ms))

/** Decodes a photo, downsampled to about [maxSide] px, rotated upright from its EXIF data. */
fun loadBitmap(file: File, maxSide: Int): Bitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
    val bmp = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })
        ?: return null
    val deg = when (ExifInterface(file.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
    }
    if (deg == 0f) bmp else Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(deg) }, true)
}.getOrNull()

@Composable
fun rememberPhoto(file: File?, maxSide: Int): ImageBitmap? {
    val state by produceState<ImageBitmap?>(null, file, maxSide) {
        value = if (file == null) null else withContext(Dispatchers.IO) { loadBitmap(file, maxSide)?.asImageBitmap() }
    }
    return state
}

/**
 * Serial number split into groups of 4 for reading aloud/checking, with letters that
 * are easily confused with digits (O, I, B, S, Z, D, Q, G) highlighted so the user
 * looks at them twice.
 */
fun serialForChecking(serial: String, highlight: Boolean): AnnotatedString = buildAnnotatedString {
    serial.forEachIndexed { i, c ->
        if (i > 0 && i % 4 == 0) append("  ")
        if (highlight && c.uppercaseChar() in "OIBSZDQG") {
            withStyle(SpanStyle(color = Amber, fontWeight = FontWeight.Black, background = Color(0x22B86E00))) { append(c) }
        } else append(c)
    }
}

/** File-name-safe version of a model or serial. */
fun safeName(s: String): String = s.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(80).ifEmpty { "_" }

/** Full-screen photo with pinch to zoom, for checking the sticker against the read values. */
@Composable
fun ZoomPhotoDialog(file: File, onClose: () -> Unit) {
    val img = rememberPhoto(file, 2400)
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (img != null) Image(
                img, contentDescription = "Sticker photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 8f)
                            offset = if (scale == 1f) Offset.Zero else offset + pan
                        }
                    }
                    .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
            )
            TextButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                Text("Close", color = Color.White)
            }
        }
    }
}
