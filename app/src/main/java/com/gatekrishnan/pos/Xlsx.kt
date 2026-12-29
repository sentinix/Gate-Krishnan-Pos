package com.gatekrishnan.pos

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** A plain Excel file (.xlsx) of one sheet: the first row bold (the headings), money and numbers as numbers, the rest as text.
 *  Used for a web report's Excel in the POS, made from the report's printed table (with its SL column). */
object Xlsx {
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
    private fun col(i: Int): String { var n = i + 1; val sb = StringBuilder(); while (n > 0) { val r = (n - 1) % 26; sb.insert(0, ('A' + r)); n = (n - 1) / 26 }; return sb.toString() }
    /** "₹1,500.00", "1,200", "-40" → a number; anything else (a date, a name, "12 kg") stays text. */
    private fun number(s: String): Double? {
        val t = s.trim().replace("₹", "").replace(",", "").replace("Rs.", "").trim()
        // a phone or code with a leading 0 ("09876543210") and long digit runs (phones, account numbers) stay text, as typed
        if (Regex("^-?0\\d").containsMatchIn(t) || Regex("^\\d{11,}$").matches(t)) return null
        return if (Regex("^-?\\d+(\\.\\d+)?$").matches(t)) t.toDoubleOrNull() else null
    }

    fun build(sheet: String, rows: List<List<String>>, boldRows: Set<Int>): ByteArray {
        val data = StringBuilder()
        rows.forEachIndexed { r, cells ->
            data.append("<row r=\"${r + 1}\">")
            cells.forEachIndexed { c, v ->
                val ref = col(c) + (r + 1); val st = if (r in boldRows) " s=\"1\"" else ""
                val n = if (r in boldRows && r == 0) null else number(v)
                if (v.isBlank()) data.append("<c r=\"$ref\"$st/>")
                else if (n != null) data.append("<c r=\"$ref\"$st><v>${if (n % 1.0 == 0.0 && Math.abs(n) < 1e15) n.toLong().toString() else n.toString()}</v></c>")
                else data.append("<c r=\"$ref\" t=\"inlineStr\"$st><is><t xml:space=\"preserve\">${esc(v)}</t></is></c>")
            }
            data.append("</row>")
        }
        // each column as wide as its longest text (8 to 50 characters)
        val nCols = rows.maxOfOrNull { it.size } ?: 0
        val cols = if (nCols == 0) "" else "<cols>" + (0 until nCols).joinToString("") { c -> val w = (rows.maxOfOrNull { it.getOrNull(c)?.length ?: 0 } ?: 0).coerceIn(6, 48) + 2; "<col min=\"${c + 1}\" max=\"${c + 1}\" width=\"$w\" customWidth=\"1\"/>" } + "</cols>"
        val name = esc(sheet.replace(Regex("[\\\\/?*\\[\\]:]"), " ").take(30).ifBlank { "Report" })
        val files = linkedMapOf(
            "[Content_Types].xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/></Types>""",
            "_rels/.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""",
            "xl/workbook.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="$name" sheetId="1" r:id="rId1"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>""",
            "xl/styles.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs></styleSheet>""",
            "xl/worksheets/sheet1.xml" to """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">$cols<sheetData>$data</sheetData></worksheet>""",
        )
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> files.forEach { (path, text) -> z.putNextEntry(ZipEntry(path)); z.write(text.toByteArray(Charsets.UTF_8)); z.closeEntry() } }
        return out.toByteArray()
    }
}
