package com.faisal.vfdscanner.data

/**
 * Update code in three parts, saved joined as "V00.00-F00.00-L00.00".
 */
data class UpdateCode(val v: String = "", val f: String = "", val l: String = "") {

    val isEmpty get() = v.isBlank() && f.isBlank() && l.isBlank()
    val isComplete get() = listOf(v, f, l).all { PART.matches(it.trim()) }
    /** Empty, or all three parts filled correctly. */
    val isValid get() = isEmpty || isComplete

    fun joined(): String = if (isEmpty) "" else "V${v.trim()}-F${f.trim()}-L${l.trim()}"

    companion object {
        val PART = Regex("""\d{1,3}(\.\d{1,3})?""")
        private val FULL = Regex("""^\s*V\s*([^-]*?)\s*-\s*F\s*([^-]*?)\s*-\s*L\s*(.*?)\s*$""", RegexOption.IGNORE_CASE)

        fun parse(s: String?): UpdateCode {
            if (s.isNullOrBlank()) return UpdateCode()
            val m = FULL.find(s) ?: return UpdateCode()
            return UpdateCode(m.groupValues[1], m.groupValues[2], m.groupValues[3])
        }
    }
}
