package com.faisal.vfdscanner.scan

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await
import java.io.File

private fun newBarcodeScanner(): BarcodeScanner = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        // Linear and 2D codes used on drive labels. EAN/UPC are left out on purpose:
        // they are retail codes and could be mistaken for a serial number.
        .setBarcodeFormats(
            Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_CODE_93,
            Barcode.FORMAT_CODABAR, Barcode.FORMAT_ITF,
            Barcode.FORMAT_QR_CODE, Barcode.FORMAT_DATA_MATRIX, Barcode.FORMAT_PDF417,
        )
        .build()
)

private fun newTextRecognizer(): TextRecognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)

private fun Text.toLines(): List<TextLine> = textBlocks.flatMap { block ->
    block.lines.map { l ->
        val r = l.boundingBox
        TextLine(l.text, r?.left ?: 0, r?.top ?: 0, r?.right ?: 0, r?.bottom ?: 0)
    }
}

/** Runs barcode + text recognition on every camera frame and reports a [LabelRead]. */
class LabelAnalyzer(private val onRead: (LabelRead) -> Unit) : ImageAnalysis.Analyzer {
    private val barcodes = newBarcodeScanner()
    private val text = newTextRecognizer()

    @Volatile var paused = false

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(proxy: ImageProxy) {
        val media = proxy.image
        if (media == null || paused) { proxy.close(); return }
        val image = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
        val bt = barcodes.process(image)
        val tt = text.process(image)
        Tasks.whenAllComplete(bt, tt).addOnCompleteListener {
            try {
                if (!paused) {
                    val codes = if (bt.isSuccessful) bt.result.mapNotNull { it.rawValue } else emptyList()
                    val lines = if (tt.isSuccessful) tt.result.toLines() else emptyList()
                    onRead(LabelParser.parse(lines, codes))
                }
            } finally {
                proxy.close()
            }
        }
    }

    fun close() { barcodes.close(); text.close() }
}

/** Reads the full-resolution photo (sharper than preview frames). */
suspend fun analyzePhoto(context: Context, file: File): LabelRead {
    val image = InputImage.fromFilePath(context, Uri.fromFile(file)) // applies EXIF rotation
    val bs = newBarcodeScanner()
    val tr = newTextRecognizer()
    return try {
        val codes = runCatching { bs.process(image).await().mapNotNull { it.rawValue } }.getOrDefault(emptyList())
        val lines = runCatching { tr.process(image).await().toLines() }.getOrDefault(emptyList())
        LabelParser.parse(lines, codes)
    } finally {
        bs.close(); tr.close()
    }
}

private fun SerialCheck.rank() = when (this) {
    SerialCheck.MATCHED -> 4
    SerialCheck.BARCODE_ONLY -> 3
    SerialCheck.TEXT_ONLY -> 2
    SerialCheck.MISMATCH -> 1
    SerialCheck.NONE -> 0
}

/**
 * Combines the live read that triggered the capture with the read of the saved photo.
 * Returns the read to use and whether the photo confirms the serial (null = no barcode on photo).
 */
fun combineReads(live: LabelRead?, photo: LabelRead): Pair<LabelRead, Boolean?> {
    val liveSerial = live?.serial
    if (live != null && live.check == SerialCheck.MATCHED && liveSerial != null) {
        val photoCodes = photo.barcodeSerials
        val confirmed: Boolean? = when {
            photoCodes.isEmpty() -> null
            photoCodes.any { it == liveSerial || it.contains(liveSerial) } -> true
            else -> false
        }
        return live.copy(model = live.model ?: photo.model) to confirmed
    }
    // Manual capture or weaker live read: take whichever read is stronger (photo wins ties).
    val best = if (live != null && live.check.rank() > photo.check.rank()) live else photo
    val model = best.model ?: live?.model ?: photo.model
    val confirmed = if (best === photo && best.check == SerialCheck.MATCHED) true else null
    return best.copy(model = model) to confirmed
}
