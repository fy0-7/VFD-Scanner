package com.faisal.vfdscanner.scan

/**
 * Pure-Kotlin logic that turns what the camera sees (OCR text lines + decoded barcodes)
 * into a model + serial number, and decides how far the serial number can be trusted.
 *
 * Rule for serial numbers: the BARCODE is the source of truth (it has a checksum),
 * the printed S/N text is the witness. Only when both agree is a scan "MATCHED".
 */

/** One OCR text line with its box in image coordinates. */
data class TextLine(
    val text: String,
    val left: Int = 0,
    val top: Int = 0,
    val right: Int = 0,
    val bottom: Int = 0,
) {
    val centerY get() = (top + bottom) / 2
    val height get() = (bottom - top).coerceAtLeast(1)
}

enum class SerialCheck {
    /** Barcode and printed S/N agree. Safe. */
    MATCHED,
    /** Barcode found, printed S/N not readable. Barcode used, user must confirm. */
    BARCODE_ONLY,
    /** Printed S/N read, no barcode. Text only, user must check every character. */
    TEXT_ONLY,
    /** Barcode and printed S/N disagree. Not saved until the user decides. */
    MISMATCH,
    /** No serial number found. */
    NONE,
}

data class LabelRead(
    val model: String?,
    /** The serial number to save (barcode value when available). */
    val serial: String?,
    /** Serial number as read from the printed text. */
    val textSerial: String?,
    /** Barcode values that look like serial numbers. */
    val barcodeSerials: List<String>,
    val check: SerialCheck,
)

object LabelParser {

    private val MODEL_KEY = Regex(
        """^\s*(?:PRODUCT\s+)?(?:M[O0]DEL|TYPE)(?:\s*(?:NO|N[O0]\.?))?\s*[:：.]?\s*(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val SERIAL_KEY = Regex(
        """^\s*(?:S\s*[/I1l|\\]\s*N|S\.?\s*N\.?|SERIAL(?:\s*(?:NO\.?|NUMBER|N[O0]))?)\s*[:：.]?\s*(.*)$""",
        RegexOption.IGNORE_CASE,
    )
    /** Other keys printed on VFD labels; used to stop a value search running into them. */
    private val OTHER_KEY = Regex(
        """^\s*(PRODUCT|POWER|INPUT|OUTPUT|RATED|FREQ|VOLT|CURRENT|MADE|MFG|DATE|WEIGHT|IP\d)""",
        RegexOption.IGNORE_CASE,
    )

    // ---------- cleaning ----------

    fun cleanSerial(raw: String?): String? {
        if (raw == null) return null
        val s = raw.uppercase().replace(Regex("""[^A-Z0-9\-]"""), "").trim('-')
        return s.ifEmpty { null }
    }

    fun cleanModel(raw: String?): String? {
        if (raw == null) return null
        var s = raw.trim()
            .replace('—', '-').replace('–', '-').replace('_', '-')
            .replace(Regex("""\s*-\s*"""), "-")
            .replace(Regex("""\s+"""), "")
            .replace(Regex("""[^A-Za-z0-9\-./+]"""), "")
            .trim('-', '.', '/')
        if (s.length < 3) return null
        // Keys sometimes bleed in when the OCR merges columns.
        s = s.replace(Regex("""^(M[O0]DEL|TYPE)[:：]?""", RegexOption.IGNORE_CASE), "")
        return s.ifEmpty { null }
    }

    /** Plausible serial: 6–32 chars, letters/digits, at least 4 digits. */
    fun isPlausibleSerial(s: String?): Boolean {
        if (s == null) return false
        if (s.length !in 6..32) return false
        if (!s.all { it.isLetterOrDigit() || it == '-' }) return false
        return s.count { it.isDigit() } >= 4
    }

    /**
     * Maps characters that OCR commonly confuses onto one symbol, so the printed text
     * can witness the barcode even when the OCR reads 0 as O or 1 as I.
     * Length is preserved (1:1 map), so indexes line up with the original string.
     */
    fun loose(s: String): String = buildString(s.length) {
        for (c in s.uppercase()) append(
            when (c) {
                'O', 'Q', 'D' -> '0'
                'I', 'L', '|', '!' -> '1'
                'Z' -> '2'
                'S' -> '5'
                'G' -> '6'
                'T' -> '7'
                'B' -> '8'
                else -> c
            }
        )
    }

    // ---------- extraction ----------

    /** Finds the value printed for a key: same line after the key, else the box to its right, else the line below. */
    private fun valueFor(key: Regex, lines: List<TextLine>, accept: (String) -> Boolean): String? {
        val sorted = lines.sortedWith(compareBy({ it.top }, { it.left }))
        for ((i, line) in sorted.withIndex()) {
            val m = key.find(line.text) ?: continue
            val inline = m.groupValues[1].trim()
            if (inline.isNotEmpty() && accept(inline)) return inline

            // Value in a separate box on the same row, to the right of the key.
            val sameRow = sorted
                .filter { it !== line && it.left >= line.right - line.height &&
                        kotlin.math.abs(it.centerY - line.centerY) <= line.height * 0.7 }
                .minByOrNull { it.left }
            if (sameRow != null && !OTHER_KEY.containsMatchIn(sameRow.text) && accept(sameRow.text)) return sameRow.text

            // Value on the next line.
            val next = sorted.getOrNull(i + 1)
            if (next != null && !OTHER_KEY.containsMatchIn(next.text) &&
                key.find(next.text) == null && accept(next.text)) return next.text
        }
        return null
    }

    fun extractModel(lines: List<TextLine>): String? =
        valueFor(MODEL_KEY, lines) { cleanModel(it) != null }?.let(::cleanModel)

    fun extractTextSerial(lines: List<TextLine>): String? =
        valueFor(SERIAL_KEY, lines) { isPlausibleSerial(cleanSerial(it)) }?.let(::cleanSerial)

    // ---------- the decision ----------

    fun parse(lines: List<TextLine>, barcodes: List<String>): LabelRead {
        val model = extractModel(lines)
        val textSerial = extractTextSerial(lines)

        val codes = barcodes.mapNotNull(::cleanSerial).distinct()
            // A barcode that just repeats the model is not a serial number.
            .filter { model == null || loose(it) != loose(model) }
            .filter(::isPlausibleSerial)

        if (textSerial != null) {
            val lt = loose(textSerial)
            for (b in codes) {
                val lb = loose(b)
                if (lb == lt) return LabelRead(model, b, textSerial, codes, SerialCheck.MATCHED)
            }
            // Barcode carries extra characters around the serial (prefix/suffix).
            if (lt.length >= 8) for (b in codes) {
                val idx = loose(b).indexOf(lt)
                if (idx >= 0) {
                    val serial = b.substring(idx, idx + lt.length)
                    return LabelRead(model, serial, textSerial, codes, SerialCheck.MATCHED)
                }
            }
            return if (codes.isEmpty())
                LabelRead(model, textSerial, textSerial, codes, SerialCheck.TEXT_ONLY)
            else
                LabelRead(model, null, textSerial, codes, SerialCheck.MISMATCH)
        }

        return when (codes.size) {
            0 -> LabelRead(model, null, null, codes, SerialCheck.NONE)
            1 -> LabelRead(model, codes[0], null, codes, SerialCheck.BARCODE_ONLY)
            else -> LabelRead(model, null, null, codes, SerialCheck.NONE) // several barcodes, can't tell which
        }
    }

    // ---------- helpers for model sheets ----------

    fun levenshtein(a: String, b: String): Int {
        val x = a.uppercase(); val y = b.uppercase()
        var prev = IntArray(y.length + 1) { it }
        for (i in 1..x.length) {
            val cur = IntArray(y.length + 1); cur[0] = i
            for (j in 1..y.length) {
                cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            }
            prev = cur
        }
        return prev[y.length]
    }

    /** Existing models that are probably the same as [model] but read slightly differently. */
    fun similarModels(model: String, existing: Collection<String>): List<String> =
        existing.filter { !it.equals(model, ignoreCase = true) &&
                (loose(it) == loose(model) || levenshtein(it, model) <= 2) }
            .sortedBy { levenshtein(it, model) }
}

/**
 * Locks a scan only after the same MATCHED model + serial is seen in [needed]
 * consecutive frames, so a single bad frame can never be captured automatically.
 */
class StabilityTracker(private val needed: Int = 3) {
    private var last: Pair<String, String>? = null
    private var count = 0

    /** Returns how many consecutive agreeing frames we have (0 if this frame doesn't qualify). */
    fun push(read: LabelRead): Int {
        val key = if (read.check == SerialCheck.MATCHED && read.serial != null && read.model != null)
            read.model.uppercase() to read.serial else null
        if (key == null) { last = null; count = 0; return 0 }
        count = if (key == last) count + 1 else 1
        last = key
        return count
    }

    fun isLocked() = count >= needed
    fun reset() { last = null; count = 0 }
}
