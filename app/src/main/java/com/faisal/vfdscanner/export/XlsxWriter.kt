package com.faisal.vfdscanner.export

import java.io.ByteArrayOutputStream
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** One row of the Excel file. [photoPath] is relative to the .xlsx file, e.g. "photos/MODEL/SN.jpg". */
data class XRow(
    val model: String,
    val serial: String,
    val code: String,
    val checkedBy: String,
    val dateMs: Long,
    val photoPath: String?,
    val by: String = "",
    val city: String = "",
)

/**
 * Minimal, dependency-free .xlsx writer: one worksheet per model, header row frozen with
 * filters, serial numbers stored as text (leading zeros kept), real Excel dates, and a
 * clickable link to each sticker photo.
 */
object XlsxWriter {

    private val HEADERS = listOf("Model", "Serial number", "Update code", "Date scanned", "Scanned by", "City", "Checked by", "Photo")
    private val WIDTHS = listOf(26, 24, 16, 18, 18, 12, 26, 14)

    fun sheetName(raw: String, used: MutableSet<String>): String {
        var base = raw.replace(Regex("""[\[\]:*?/\\]"""), "-").trim('\'', ' ').ifEmpty { "Sheet" }.take(31)
        var name = base
        var i = 2
        while (name.uppercase() in used) {
            val suffix = " ($i)"
            name = base.take(31 - suffix.length) + suffix
            i++
        }
        used += name.uppercase()
        return name
    }

    private fun esc(s: String) = buildString {
        for (c in s) when (c) {
            '&' -> append("&amp;"); '<' -> append("&lt;"); '>' -> append("&gt;")
            '"' -> append("&quot;"); '\'' -> append("&apos;")
            else -> if (c.code >= 0x20 || c == '\t' || c == '\n' || c == '\r') append(c)
        }
    }

    private fun col(i: Int) = ('A' + i).toString()

    private fun excelDate(ms: Long, tz: TimeZone) = (ms + tz.getOffset(ms)) / 86_400_000.0 + 25569.0

    private fun strCell(ref: String, v: String, style: Int = 0) =
        """<c r="$ref" t="inlineStr" s="$style"><is><t xml:space="preserve">${esc(v)}</t></is></c>"""

    private fun sheetXml(rows: List<XRow>, tz: TimeZone): Pair<String, List<Pair<String, String>>> {
        val links = mutableListOf<Pair<String, String>>() // cell ref -> target
        val sb = StringBuilder()
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">""")
        sb.append("""<sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""")
        sb.append("<cols>")
        WIDTHS.forEachIndexed { i, w -> sb.append("""<col min="${i + 1}" max="${i + 1}" width="$w" customWidth="1"/>""") }
        sb.append("</cols><sheetData>")
        sb.append("""<row r="1">""")
        HEADERS.forEachIndexed { i, h -> sb.append(strCell("${col(i)}1", h, 1)) }
        sb.append("</row>")
        rows.forEachIndexed { idx, r ->
            val n = idx + 2
            sb.append("""<row r="$n">""")
            sb.append(strCell("A$n", r.model))
            sb.append(strCell("B$n", r.serial, 4))
            sb.append(strCell("C$n", r.code, 4))
            sb.append("""<c r="D$n" s="2"><v>${excelDate(r.dateMs, tz)}</v></c>""")
            sb.append(strCell("E$n", r.by))
            sb.append(strCell("F$n", r.city))
            sb.append(strCell("G$n", r.checkedBy))
            if (r.photoPath != null) {
                sb.append(strCell("H$n", "Open photo", 3))
                links += "H$n" to r.photoPath
            }
            sb.append("</row>")
        }
        sb.append("</sheetData>")
        sb.append("""<autoFilter ref="A1:H${rows.size + 1}"/>""")
        if (links.isNotEmpty()) {
            sb.append("<hyperlinks>")
            links.forEachIndexed { i, (ref, _) -> sb.append("""<hyperlink ref="$ref" r:id="rId${i + 1}"/>""") }
            sb.append("</hyperlinks>")
        }
        sb.append("</worksheet>")
        return sb.toString() to links
    }

    private fun linkTarget(path: String) = path.split('/').joinToString("/") {
        java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")
    }

    /** Builds the .xlsx file. [sheets] = (sheet title, rows) in display order. */
    fun build(sheets: List<Pair<String, List<XRow>>>, tz: TimeZone = TimeZone.getDefault()): ByteArray {
        val used = mutableSetOf<String>()
        val named = (if (sheets.isEmpty()) listOf("Log" to emptyList()) else sheets)
            .map { (title, rows) -> sheetName(title, used) to rows }

        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun put(path: String, text: String) {
                zip.putNextEntry(ZipEntry(path)); zip.write(text.toByteArray(Charsets.UTF_8)); zip.closeEntry()
            }
            put("[Content_Types].xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
                append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
                append("""<Default Extension="xml" ContentType="application/xml"/>""")
                append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
                append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
                named.indices.forEach {
                    append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
                }
                append("</Types>")
            })
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                named.forEachIndexed { i, (name, _) -> append("""<sheet name="${esc(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
                append("</sheets><definedNames>")
                named.forEachIndexed { i, (name, rows) ->
                    val q = "'" + name.replace("'", "''") + "'"
                    append("""<definedName name="_xlnm._FilterDatabase" localSheetId="$i" hidden="1">${esc(q)}!${'$'}A${'$'}1:${'$'}H${'$'}${rows.size + 1}</definedName>""")
                }
                append("</definedNames></workbook>")
            })
            put("xl/_rels/workbook.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                named.indices.forEach { append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""") }
                append("""<Relationship Id="rId${named.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
                append("</Relationships>")
            })
            put("xl/styles.xml", STYLES)
            named.forEachIndexed { i, (_, rows) ->
                val (xml, links) = sheetXml(rows, tz)
                put("xl/worksheets/sheet${i + 1}.xml", xml)
                if (links.isNotEmpty()) put("xl/worksheets/_rels/sheet${i + 1}.xml.rels", buildString {
                    append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                    links.forEachIndexed { j, (_, target) ->
                        append("""<Relationship Id="rId${j + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/hyperlink" Target="${esc(linkTarget(target))}" TargetMode="External"/>""")
                    }
                    append("</Relationships>")
                })
            }
        }
        return out.toByteArray()
    }

    // Styles: 0 normal, 1 header (bold, grey fill), 2 date, 3 hyperlink, 4 text (keeps leading zeros)
    private const val STYLES = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
<numFmts count="1"><numFmt numFmtId="164" formatCode="dd/mm/yyyy hh:mm"/></numFmts>
<fonts count="3">
<font><sz val="11"/><name val="Calibri"/></font>
<font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
<font><u/><sz val="11"/><color rgb="FF0563C1"/><name val="Calibri"/></font>
</fonts>
<fills count="3">
<fill><patternFill patternType="none"/></fill>
<fill><patternFill patternType="gray125"/></fill>
<fill><patternFill patternType="solid"><fgColor rgb="FF404040"/><bgColor indexed="64"/></patternFill></fill>
</fills>
<borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>
<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
<cellXfs count="5">
<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
<xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1"/>
<xf numFmtId="164" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/>
<xf numFmtId="49" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>
</cellXfs>
<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
</styleSheet>"""
}
