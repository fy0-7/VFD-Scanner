package com.faisal.vfdscanner.scan

import org.junit.Assert.assertEquals
import org.junit.Test

/** Runs the label-reading rules against the real Inovance DLIFT sticker and tricky cases. */
class LabelParserTest {
    private var fails = 0
    private val messages = mutableListOf<String>()
    private fun check(name: String, cond: Boolean, info: Any? = null) {
        if (!cond) { fails++; messages += "$name -> $info" }
    }
    private fun L(t: String, l: Int, top: Int, r: Int, b: Int) = TextLine(t, l, top, r, b)

    @Test
    fun labelCases() {
    // 1. The real Inovance DLIFT sticker, OCR returns one line per row
    val inov = listOf(
        L("INOVANCE", 10, 10, 200, 40),
        L("PRODUCT: Integrated Elevator Controller AC Drive", 10, 50, 600, 75),
        L("MODEL: DLIFT-N1000G2-055-4", 10, 80, 500, 105),
        L("POWER: 5.5kW", 10, 110, 300, 135),
        L("S/N: 0103D4644T510175", 10, 140, 450, 165),
        L("Suzhou Inovance Technology Co., Ltd.", 10, 220, 500, 245),
    )
    var r = LabelParser.parse(inov, listOf("0103D4644T510175"))
    check("inovance model", r.model == "DLIFT-N1000G2-055-4", r)
    check("inovance serial matched", r.check == SerialCheck.MATCHED && r.serial == "0103D4644T510175", r)

    // 2. Same, but OCR misreads D as 0 and O for 0 -> still witnessed, barcode value wins
    val inovBad = inov.map { if (it.text.startsWith("S/N")) it.copy(text = "S/N: O1030464AT51O175".replace("A","4")) else it }
    r = LabelParser.parse(inovBad, listOf("0103D4644T510175"))
    check("ocr confusions still match, barcode value saved", r.check == SerialCheck.MATCHED && r.serial == "0103D4644T510175", r)

    // 3. Key and value in separate boxes (column layout)
    val cols = listOf(
        L("MODEL:", 10, 80, 90, 105), L("NICE-L-C-4015", 120, 82, 400, 104),
        L("S/N:", 10, 140, 60, 165), L("01039876543210AB", 120, 141, 450, 164),
        L("POWER:", 10, 110, 90, 135), L("15kW", 120, 111, 200, 134),
    )
    r = LabelParser.parse(cols, listOf("01039876543210AB"))
    check("column layout model", r.model == "NICE-L-C-4015", r)
    check("column layout serial", r.serial == "01039876543210AB" && r.check == SerialCheck.MATCHED, r)

    // 4. Barcode disagrees with printed S/N by a real digit -> MISMATCH, nothing chosen
    r = LabelParser.parse(inov, listOf("0103D4644T510176"))
    check("real difference -> mismatch", r.check == SerialCheck.MISMATCH && r.serial == null, r)

    // 5. No barcode -> text only
    r = LabelParser.parse(inov, emptyList())
    check("no barcode -> TEXT_ONLY", r.check == SerialCheck.TEXT_ONLY && r.serial == "0103D4644T510175", r)

    // 6. Barcode only, text unreadable
    val noSn = inov.filterNot { it.text.startsWith("S/N") }
    r = LabelParser.parse(noSn, listOf("0103D4644T510175"))
    check("barcode only", r.check == SerialCheck.BARCODE_ONLY && r.serial == "0103D4644T510175", r)

    // 7. Barcode has prefix around serial
    r = LabelParser.parse(inov, listOf("SN0103D4644T510175X1"))
    check("barcode with prefix", r.check == SerialCheck.MATCHED && r.serial == "0103D4644T510175", r)

    // 8. Model barcode + serial barcode on same label
    r = LabelParser.parse(inov, listOf("DLIFT-N1000G2-055-4", "0103D4644T510175"))
    check("ignores model barcode", r.check == SerialCheck.MATCHED && r.serial == "0103D4644T510175", r)

    // 9. Monarch style, 'S/N' read as 'SIN', 'MODEL' as 'M0DEL'
    val mon = listOf(
        L("MONARCH", 10, 10, 200, 40),
        L("M0DEL NICE3000new-4011", 10, 80, 500, 105),
        L("SIN 2103A1234567", 10, 140, 450, 165),
    )
    r = LabelParser.parse(mon, listOf("2103A1234567"))
    check("monarch model", r.model == "NICE3000new-4011", r)
    check("monarch serial", r.serial == "2103A1234567" && r.check == SerialCheck.MATCHED, r)

    // 10. Similar model suggestions
    check("similar models", LabelParser.similarModels("DLIFT-N1000G2-O55-4", listOf("DLIFT-N1000G2-055-4", "NICE-L-C-4015")) == listOf("DLIFT-N1000G2-055-4"))

    // 11. Stability: needs 3 identical matched frames
    val t = StabilityTracker(3)
    val good = LabelParser.parse(inov, listOf("0103D4644T510175"))
    t.push(good); t.push(good); check("not locked after 2", !t.isLocked())
    t.push(good); check("locked after 3", t.isLocked())
    t.push(LabelParser.parse(inov, emptyList())); check("reset on weaker frame", !t.isLocked())

            assertEquals(messages.joinToString("\n"), 0, fails)
    }
}
