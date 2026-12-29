package com.gatekrishnan.pos

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import java.io.ByteArrayOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// PDF and Excel of a POS screen's table, as the web's Print / PDF / Excel bar (exportTable): the title, the dates and filters under it, an SL column,
// the rows, and the totals row. Saved in Downloads / Gate Krishnan, like the web pages' downloads in the app.

/** A table to export: column names, rows (cells as shown), the totals row (blank cells for columns not added up), which columns are numbers. */
class ExportTable(val title: String, val sub: String, val columns: List<String>, val rows: List<List<String>>, val totals: List<String>?, val numeric: Set<Int>)

object Export {
    private fun stamp() = SimpleDateFormat("yyyy-MM-dd-HHmm", Locale.US).format(Date())
    private fun fileName(title: String, ext: String) = title.replace(Regex("[^\\w\\- ]+"), "").trim().replace(Regex("\\s+"), "-").ifBlank { "report" } + "-" + stamp() + "." + ext

    /** Saves in Downloads / Gate Krishnan; returns the file name, or throws with the reason. */
    fun save(ctx: Context, name: String, mime: String, bytes: ByteArray): String {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val cv = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, name); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mime)
                put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Gate Krishnan")
            }
            val u = ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv) ?: error("Could not save $name")
            ctx.contentResolver.openOutputStream(u)?.use { it.write(bytes) } ?: error("Could not save $name")
        } else java.io.File(ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS), name).writeBytes(bytes)
        return name
    }

    fun excel(ctx: Context, t: ExportTable): String {
        val rows = buildList {
            add(listOf(t.title)); if (t.sub.isNotBlank()) add(listOf(t.sub)); add(emptyList())
            add(listOf("SL") + t.columns)
            t.rows.forEachIndexed { i, r -> add(listOf("${i + 1}") + r) }
            t.totals?.let { add(listOf("") + it) }
        }
        val head = if (t.sub.isNotBlank()) 3 else 2
        val bold = setOf(0, head) + (t.totals?.let { setOf(rows.lastIndex) } ?: emptySet())
        return save(ctx, fileName(t.title, "xlsx"), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Xlsx.build(t.title.take(30), rows, bold))
    }

    /** A4 landscape, 10 mm margins, 13 px table text (the web's prints), columns sized to their text, pages as needed with the header again. */
    fun pdf(ctx: Context, t: ExportTable): String = save(ctx, fileName(t.title, "pdf"), "application/pdf", pdfBytes(t))

    /** The same A4 paper, to the Android print screen (any printer, or Save as PDF). */
    fun printA4(ctx: Context, t: ExportTable) {
        val bytes = pdfBytes(t)
        val pm = ctx.getSystemService(Context.PRINT_SERVICE) as android.print.PrintManager
        pm.print(t.title.ifBlank { "Report" }, object : android.print.PrintDocumentAdapter() {
            override fun onLayout(o: android.print.PrintAttributes?, n: android.print.PrintAttributes?, c: android.os.CancellationSignal?, cb: LayoutResultCallback, e: android.os.Bundle?) {
                cb.onLayoutFinished(android.print.PrintDocumentInfo.Builder(fileName(t.title, "pdf")).setContentType(android.print.PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).build(), true)
            }
            override fun onWrite(pages: Array<out android.print.PageRange>?, dest: android.os.ParcelFileDescriptor, c: android.os.CancellationSignal?, cb: WriteResultCallback) {
                try { java.io.FileOutputStream(dest.fileDescriptor).use { it.write(bytes) }; cb.onWriteFinished(arrayOf(android.print.PageRange.ALL_PAGES)) } catch (e: Exception) { cb.onWriteFailed(e.message) }
            }
        }, android.print.PrintAttributes.Builder().setMediaSize(android.print.PrintAttributes.MediaSize.ISO_A4.asLandscape()).build())
    }

    /** CSV of the table (the web's CSV button). */
    fun csv(ctx: Context, t: ExportTable): String {
        fun q(s: String) = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s
        val lines = buildList { add(listOf("SL") + t.columns); t.rows.forEachIndexed { i, r -> add(listOf("${i + 1}") + r) }; t.totals?.let { add(listOf("Total") + it) } }
        return save(ctx, fileName(t.title, "csv"), "text/csv", ("\uFEFF" + lines.joinToString("\r\n") { l -> l.joinToString(",") { q(it) } }).toByteArray())
    }

    private fun pdfBytes(t: ExportTable): ByteArray {
        val pw = 842; val ph = 595; val m = 28f
        val body = Paint().apply { textSize = 9.5f; isAntiAlias = true; typeface = Typeface.DEFAULT }
        val bold = Paint(body).apply { typeface = Typeface.DEFAULT_BOLD }
        val cols = listOf("SL") + t.columns
        val all = t.rows.mapIndexed { i, r -> listOf("${i + 1}") + r }
        val tot = t.totals?.let { listOf("") + it }
        // each column as wide as its widest text, then scaled to the page
        val want = cols.indices.map { c -> (listOf(bold.measureText(cols[c])) + all.map { body.measureText(it.getOrElse(c) { "" }) } + listOfNotNull(tot?.let { bold.measureText(it.getOrElse(c) { "" }) })).max() + 8f }
        val scale = minOf(1f, (pw - 2 * m) / want.sum()); val w = want.map { it * scale }
        if (scale < 1f) { body.textSize *= maxOf(scale, 0.75f); bold.textSize = body.textSize }
        val rowH = body.textSize + 6f
        val doc = PdfDocument(); var page: PdfDocument.Page? = null; var y = 0f; var n = 0
        fun cell(c: android.graphics.Canvas, row: List<String>, p: Paint) {
            var x = m
            cols.indices.forEach { i ->
                var s = row.getOrElse(i) { "" }
                while (s.isNotEmpty() && p.measureText(s) > w[i] - 4) s = s.dropLast(1)
                val num = (i - 1) in t.numeric || i == 0
                c.drawText(s, if (num) x + w[i] - 3 - p.measureText(s) else x + 3, y + rowH - 4, p); x += w[i]
            }
            c.drawLine(m, y + rowH, pw - m, y + rowH, Paint().apply { strokeWidth = 0.4f; color = 0xFFBBBBBB.toInt() })
            y += rowH
        }
        fun newPage() {
            page?.let { doc.finishPage(it) }; n++
            page = doc.startPage(PdfDocument.PageInfo.Builder(pw, ph, n).create()); val c = page!!.canvas; y = m
            c.drawText(t.title, m, y + 14, Paint(bold).apply { textSize = 15f }); y += 20
            if (t.sub.isNotBlank()) { c.drawText(t.sub, m, y + 11, body); y += 16 }
            cell(c, cols, bold)
        }
        newPage()
        all.forEach { r -> if (y + rowH > ph - m) newPage(); cell(page!!.canvas, r, body) }
        tot?.let { if (y + rowH > ph - m) newPage(); cell(page!!.canvas, it.toMutableList().also { l -> l[0] = ""; if (l.size > 1 && l[1].isBlank()) l[1] = "Total" }, bold) }
        doc.finishPage(page)
        val out = ByteArrayOutputStream(); doc.writeTo(out); doc.close()
        return out.toByteArray()
    }
}

/** The PDF and Excel buttons of a POS screen (beside its View and Print): the file goes to Downloads / Gate Krishnan and a note says where. */
@androidx.compose.runtime.Composable
fun ExportButtons(vm: PosViewModel, enabled: Boolean, table: () -> ExportTable) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    fun go(pdf: Boolean) { vm.toast = try { (if (pdf) Export.pdf(ctx, table()) else Export.excel(ctx, table())) + " saved in Downloads / Gate Krishnan" } catch (e: Exception) { e.message ?: "Could not save" } }
    androidx.compose.material3.OutlinedButton({ go(true) }, enabled = enabled) { androidx.compose.material3.Text("PDF") }
    androidx.compose.material3.OutlinedButton({ go(false) }, enabled = enabled) { androidx.compose.material3.Text("Excel") }
}
