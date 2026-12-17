package com.faisal.vfdscanner.scan

/**
 * Device families: drives that are the same device in different sizes (and rebadged
 * versions of the same drive) share one sheet. The full model, with its size, is still
 * saved in the Model column.
 *
 * To add a family, add a line here: the sheet name, then every model prefix that belongs to it.
 */
object Families {

    data class Family(val sheet: String, val prefixes: List<String>)

    val ALL = listOf(
        Family("DLIFT-N1000G1 (NICE-L-H)", listOf("DLIFT-N1000G1", "NICE-L-H")),
        Family("DLIFT-N1000G2", listOf("DLIFT-N1000G2")),
        Family("ME320-V320", listOf("ME320", "V320")),
        Family("ME500-V500", listOf("ME500", "V500")),
    )

    private fun key(s: String) = LabelParser.loose(s.uppercase().replace(Regex("""[\s\-_–—.]"""), ""))

    /** The family sheet for a model read from a sticker, or null if it isn't a known family. */
    fun sheetFor(model: String?): String? {
        if (model.isNullOrBlank()) return null
        val m = key(model)
        // Longest prefix first, so a more specific family always wins.
        return ALL.flatMap { f -> f.prefixes.map { it to f.sheet } }
            .sortedByDescending { it.first.length }
            .firstOrNull { (p, _) -> m.startsWith(key(p)) }?.second
    }

    /** Sheet for a model: its family, or the model itself when no family matches. */
    fun sheetOrModel(model: String): String = sheetFor(model) ?: model.trim()
}
