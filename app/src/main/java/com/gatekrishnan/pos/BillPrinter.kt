package com.gatekrishnan.pos

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.text.TextUtils
import com.sunmi.peripheral.printer.InnerPrinterCallback
import com.sunmi.peripheral.printer.InnerPrinterManager
import com.sunmi.peripheral.printer.InnerResultCallback
import com.sunmi.peripheral.printer.SunmiPrinterService

/**
 * Prints the bill on the Sunmi built-in thermal printer using Sunmi's printer SDK.
 * The bill is drawn as one bitmap, so Tamil shop names / vegetable names print exactly as on screen
 * (thermal fonts have no Tamil), and the layout is the same on 58 mm and 80 mm paper.
 */
class BillPrinter(private val context: Context) {
    /** Blank paper under the last line of every print: 1/2 inch (the Sunmi thermal head is 203 dots per inch, on 58 mm and 80 mm paper alike). */
    private val halfInch = 102
    private var service: SunmiPrinterService? = null
    var onState: (String) -> Unit = {}

    private val callback = object : InnerPrinterCallback() {
        override fun onConnected(s: SunmiPrinterService) { service = s; onState("Printer ready") }
        override fun onDisconnected() { service = null; onState("Printer disconnected") }
    }

    fun connect() {
        try {
            val ok = InnerPrinterManager.getInstance().bindService(context, callback)
            if (!ok) onState("No Sunmi printer found on this device")
        } catch (e: Exception) { onState("No Sunmi printer found on this device") }
    }

    fun disconnect() { try { InnerPrinterManager.getInstance().unBindService(context, callback) } catch (_: Exception) {}; service = null }

    val ready get() = service != null

    /** widthPx: 384 for 58 mm paper, 576 for 80 mm paper. */
    fun print(r: Receipt, widthPx: Int, copies: Int = 1): String? {
        val bmp = render(r, widthPx)
        try { context.getExternalFilesDir(null)?.let { java.io.File(it, "last-bill.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } } } catch (_: Exception) {}
        val s = service ?: return "Printer is not connected. Check the Sunmi print service."
        return try {
            s.printerInit(null)
            repeat(copies) {
                s.setAlignment(1, null)
                sendBitmap(s, bmp)
                s.lineWrap(4, null)
            }
            null
        } catch (e: Exception) { "Print failed: ${e.message}" }
    }

    /** A short slip (payment receipt, tray slip): a title, then label/value rows. */
    fun printSlip(title: String, rows: List<Pair<String, String>>, widthPx: Int): String? {
        val s = service ?: return "Printer is not connected. Check the Sunmi print service."
        return try {
            val sc = widthPx / 384f
            val bmp = Bitmap.createBitmap(widthPx, ((60 + rows.size * 40 + 90) * sc).toInt() + halfInch, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp); c.drawColor(Color.WHITE)
            var y = 40f * sc
            c.drawText(tr(title), widthPx / 2f, y, paint(28f * sc, true, Paint.Align.CENTER)); y += 20f * sc
            rows.forEach { (l, v) ->
                y += 30f * sc
                c.drawText(tr(l), 6f, y, paint(21f * sc))
                c.drawText(tr(v), widthPx - 6f, y, paint(21f * sc, true, Paint.Align.RIGHT))
            }
            y += 40f * sc
            c.drawText(tr("Thank you!"), widthPx / 2f, y, paint(19f * sc, false, Paint.Align.CENTER))
            val out = Bitmap.createBitmap(bmp, 0, 0, widthPx, ((y + 20f * sc).toInt() + halfInch).coerceAtMost(bmp.height))
            s.printerInit(null); s.setAlignment(1, null); s.printBitmap(out, null); s.lineWrap(4, null)
            null
        } catch (e: Exception) { "Print failed: ${e.message}" }
    }

    /** A report: the shop name and title, then rows (left text, right figure), headings and rules, on the thermal paper. Also kept as last-report.png. */
    /** tall: more room between lines (the payment receipt and report); logo: the KK logo at the top. */
    fun printDoc(title: String, lines: List<RLine>, widthPx: Int, tall: Boolean = false, logo: Boolean = false): String? {
        val bmp = renderDoc(title, lines, widthPx, tall, logo)
        try { context.getExternalFilesDir(null)?.let { java.io.File(it, "last-report.png").outputStream().use { o -> bmp.compress(Bitmap.CompressFormat.PNG, 100, o) } } } catch (_: Exception) {}
        val s = service ?: return "Printer is not connected. Check the Sunmi print service."
        return try { s.printerInit(null); s.setAlignment(1, null); sendBitmap(s, bmp); s.lineWrap(4, null); null } catch (e: Exception) { "Print failed: ${e.message}" }
    }

    /** A tall bill or report goes to the printer in strips: one very tall bitmap can be refused by the print service. */
    private fun sendBitmap(s: SunmiPrinterService, bmp: Bitmap) {
        val strip = 1000
        if (bmp.height <= strip) { s.printBitmap(bmp, null); return }
        var top = 0
        while (top < bmp.height) {
            val h = minOf(strip, bmp.height - top)
            s.printBitmap(Bitmap.createBitmap(bmp, 0, top, bmp.width, h), null)
            top += h
        }
    }

    /** The bill as a picture, exactly as it prints (View on the screen, Share). */
    fun receiptBitmap(r: Receipt, widthPx: Int): Bitmap = render(r, widthPx)
    /** A document as a picture, exactly as it prints. */
    fun docBitmap(title: String, lines: List<RLine>, widthPx: Int, tall: Boolean = false, logo: Boolean = false): Bitmap = renderDoc(title, lines, widthPx, tall, logo)

    fun renderDoc(title: String, lines: List<RLine>, w: Int, tall: Boolean = false, withLogo: Boolean = false): Bitmap {
        val scale = w / 384f
        val body = 21f * scale; val big = 28f * scale; val small = 18f * scale
        val pad = (if (tall) 8f else 4f) * scale; val gap = 8f * scale
        val lead = if (tall) 1.25f else 1f   // the room a line takes
        // pass 0 only measures; the bitmap is made the report's own height (a fixed size cut long reports off)
        var bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        var height = 0
        for (pass in 0..1) {
            if (pass == 1) { bmp.recycle(); bmp = Bitmap.createBitmap(w, maxOf(height, 1), Bitmap.Config.ARGB_8888) }
            val canvas = Canvas(bmp); if (pass == 1) canvas.drawColor(Color.WHITE)
            var y = pad
            fun fit(t: String, pn: Paint, room: Float) = TextUtils.ellipsize(t, android.text.TextPaint(pn), room, TextUtils.TruncateAt.END).toString()
            fun center(t: String, pn: Paint) {
                y += pn.fontSpacing * 0.85f
                if (pass == 1) canvas.drawText(fit(t, pn, w - 2 * pad), w / 2f, y, Paint(pn).apply { textAlign = Paint.Align.CENTER })
                y += pn.fontSpacing * 0.15f
            }
            fun rule(thick: Boolean = false) { y += gap / 2; if (pass == 1) canvas.drawLine(pad, y, w - pad, y, paint(2f).apply { strokeWidth = if (thick) 3f else 2f; if (!thick) pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f) }); y += gap / 2 }
            // SL No.: a fixed column on the left for numbered rows (RLine.Row.sl), with its heading over the first of each list
            val slW = paint(body).measureText("00.00 ")
            fun row(l: String, r: String, pn: Paint, sl: Int = 0, item: String = "") {
                if (sl == 1) { y += small * 1.05f; if (pass == 1) { canvas.drawText(tr("SL"), pad, y, paint(small, true)); canvas.drawText(tr("Details"), pad + slW, y, paint(small, true)) } }
                y += pn.fontSpacing * 0.85f * lead
                val x0 = if (sl > 0 || item.isNotBlank()) pad + slW else pad
                if (pass == 1) {
                    if (sl > 0) canvas.drawText("$sl", pad, y, Paint(pn).apply { typeface = Typeface.DEFAULT })
                    else if (item.isNotBlank()) canvas.drawText(item, pad, y, Paint(pn).apply { typeface = Typeface.DEFAULT; textSize = pn.textSize * 0.86f })
                    canvas.drawText(r, w - pad, y, Paint(pn).apply { textAlign = Paint.Align.RIGHT })
                    canvas.drawText(fit(l, pn, w - x0 - pad - pn.measureText(r) - gap), x0, y, pn)
                }
                y += pn.fontSpacing * 0.15f
            }
            if (withLogo) kkLogo((w * 0.6f).toInt())?.let { lg -> if (pass == 1) canvas.drawBitmap(lg, (w - lg.width) / 2f, y, null); y += lg.height + gap }
            center(tr(title), paint(big, true)); center(tr("Gate Krishnan & Son"), paint(body))
            rule(true)
            for (ln in lines) when (ln) {
                is RLine.Head -> { y += gap; center(tr(ln.text), paint(body + 1f * scale, true)); rule(true) }
                is RLine.Row -> row(tr(ln.left), tr(ln.right), paint(body, ln.bold), ln.sl, ln.item)
                is RLine.Note -> row(tr(ln.text), "", paint(small))
                RLine.Rule -> rule()
            }
            rule(true)
            center(tr("Printed") + " " + java.text.SimpleDateFormat("dd/MM/yyyy HH:mm", java.util.Locale.US).format(java.util.Date()), paint(small))
            y += pad + (if (tall) 40f * scale else 0f) + halfInch   // 1/2 inch of blank paper at the end
            if (pass == 0) height = y.toInt() + 1
        }
        return bmp
    }

    fun printTest(widthPx: Int): String? = print(
        Receipt("TEST-0001", "01/01/2026", "Test Customer", "", listOf(PrintLine("Tomato", "", 2500, 3000, 7500)), 0, 7500, 0, 0, 7500,
            "Veg Shop", "", "", "", "", "", ""), widthPx)

    // ---------------------------------------------------------------- drawing
    private fun paint(size: Float, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK; textSize = size; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; textAlign = align
    }

    /** The shop's logo as a dithered black-and-white picture, so the colour photo prints clearly on a thermal printer. */
    private val logoCache = HashMap<Int, Bitmap?>()
    private fun logo(size: Int): Bitmap? = logoCache.getOrPut(size) {
        try {
            val src = BitmapFactory.decodeResource(context.resources, R.drawable.logo) ?: return@getOrPut null
            val sw = src.width; val sh = src.height
            val px = IntArray(sw * sh); src.getPixels(px, 0, sw, 0, 0, sw, sh)
            // box-average down to size x size (grey), then raise the contrast, then Floyd-Steinberg error diffusion to pure black / white
            val g = FloatArray(size * size)
            val sx = sw.toFloat() / size; val sy = sh.toFloat() / size
            for (y in 0 until size) for (x in 0 until size) {
                var tot = 0f; var n = 0
                for (yy in (y * sy).toInt() until minOf(sh, ((y + 1) * sy).toInt().coerceAtLeast((y * sy).toInt() + 1)))
                    for (xx in (x * sx).toInt() until minOf(sw, ((x + 1) * sx).toInt().coerceAtLeast((x * sx).toInt() + 1))) {
                        val c = px[yy * sw + xx]; tot += 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c); n++
                    }
                val v = if (n > 0) tot / n else 255f
                g[y * size + x] = ((v - 128f) * 1.6f + 128f - 10f).coerceIn(0f, 255f)
            }
            val out = IntArray(size * size)
            for (y in 0 until size) for (x in 0 until size) {
                val i = y * size + x
                val old = g[i]; val nw = if (old < 128f) 0f else 255f; val e = old - nw
                if (x + 1 < size) g[i + 1] += e * 7f / 16f
                if (y + 1 < size) {
                    if (x > 0) g[i + size - 1] += e * 3f / 16f
                    g[i + size] += e * 5f / 16f
                    if (x + 1 < size) g[i + size + 1] += e * 1f / 16f
                }
                out[i] = if (nw == 0f) Color.BLACK else Color.WHITE
            }
            Bitmap.createBitmap(out, size, size, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) { null }
    }

    /** The KK logo for the paper: its black background stays white paper, the gold, diamonds and leaves are dithered to dots (as the iMin app). */
    private val kkCache = HashMap<Int, Bitmap?>()
    private fun kkLogo(width: Int): Bitmap? = kkCache.getOrPut(width) {
        try {
            val src = BitmapFactory.decodeResource(context.resources, R.drawable.kk_logo) ?: return@getOrPut null
            val sw = src.width; val sh = src.height
            val px = IntArray(sw * sh); src.getPixels(px, 0, sw, 0, 0, sw, sh)
            fun lum(x: Int, y: Int): Float { val c = px[y * sw + x]; return 0.299f * Color.red(c) + 0.587f * Color.green(c) + 0.114f * Color.blue(c) }
            // crop the empty black margins
            var x0 = sw; var x1 = 0; var y0 = sh; var y1 = 0
            for (y in 0 until sh step 2) for (x in 0 until sw step 2) if (lum(x, y) > 30) { if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
            if (x1 <= x0 || y1 <= y0) return@getOrPut null
            val cw = x1 - x0 + 1; val ch = y1 - y0 + 1
            val tw = width; val th = Math.round(ch * tw.toFloat() / cw)
            val g = FloatArray(tw * th)
            for (y in 0 until th) for (x in 0 until tw) {
                val sx0 = x0 + (x * cw / tw); val sx1 = x0 + ((x + 1) * cw + tw - 1) / tw
                val sy0 = y0 + (y * ch / th); val sy1 = y0 + ((y + 1) * ch + th - 1) / th
                var tot = 0f; var n = 0
                for (yy in sy0 until minOf(sy1, sh)) for (xx in sx0 until minOf(sx1, sw)) { tot += lum(xx, yy); n++ }
                val a = if (n == 0) 0f else tot / n
                // black background -> white paper; the lit parts print as ink (brighter = darker dots)
                g[y * tw + x] = if (a < 45f) 255f else 200f - ((a - 45f) / 210f).coerceIn(0f, 1f) * 170f
            }
            val out = IntArray(tw * th)
            for (y in 0 until th) for (x in 0 until tw) {
                val i = y * tw + x; val o = g[i]; val nw = if (o < 128f) 0f else 255f; val e = o - nw
                if (x + 1 < tw) g[i + 1] += e * 7f / 16f
                if (y + 1 < th) { if (x > 0) g[i + tw - 1] += e * 3f / 16f; g[i + tw] += e * 5f / 16f; if (x + 1 < tw) g[i + tw + 1] += e / 16f }
                out[i] = if (nw == 0f) Color.BLACK else Color.WHITE
            }
            Bitmap.createBitmap(out, tw, th, Bitmap.Config.ARGB_8888)
        } catch (e: Exception) { null }
    }

    /** The paper bill, laid out like the web bill (BillSheet): heading, buyer + bill no/date, Vegetables | Kgs | Rate | Amount, then the totals. */
    private fun render(r: Receipt, w: Int): Bitmap {
        val scale = w / 384f
        val body = 22f * scale; val big = 30f * scale; val small = 19f * scale
        val pad = 4f * scale; val gap = 8f * scale
        // table columns (right edges) as shares of the width: name | kgs | rate | amount
        val cKgs = w * 0.54f; val cRate = w * 0.73f; val cAmt = w - pad
        // pass 0 only measures; the bitmap is made the bill's own height (a fixed 6000 px cut the end off a long bill)
        var bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        var height = 0
        for (pass in 0..1) {
            if (pass == 1) { bmp.recycle(); bmp = Bitmap.createBitmap(w, maxOf(height, 1), Bitmap.Config.ARGB_8888) }
            val canvas = Canvas(bmp); if (pass == 1) canvas.drawColor(Color.WHITE)
            var y = pad
            fun line(p: Paint) = p.fontSpacing
            fun fit(t: String, p: Paint, room: Float) = TextUtils.ellipsize(t, android.text.TextPaint(p), room, TextUtils.TruncateAt.END).toString()
            fun center(t: String, p: Paint) {
                if (t.isBlank()) return
                y += line(p) * 0.85f
                val q = Paint(p).apply { textAlign = Paint.Align.CENTER }
                val room = w - 2 * pad
                while (q.measureText(t) > room && q.textSize > p.textSize * 0.6f) q.textSize -= 1f   // shrink to fit before cutting
                if (pass == 1) canvas.drawText(fit(t, q, room), w / 2f, y, q)
                y += line(p) * 0.15f
            }
            fun leftRight(l: String, rt: String, p: Paint, pr: Paint = p) {
                y += line(maxOf(p, pr, compareBy { it.textSize })) * 0.85f
                if (pass == 1) {
                    canvas.drawText(rt, w - pad, y, Paint(pr).apply { textAlign = Paint.Align.RIGHT })
                    canvas.drawText(fit(l, p, w - 2 * pad - pr.measureText(rt) - gap), pad, y, p)
                }
                y += line(maxOf(p, pr, compareBy { it.textSize })) * 0.15f
            }
            fun rule(thick: Boolean = false) { y += gap / 2; if (pass == 1) canvas.drawLine(pad, y, w - pad, y, paint(2f).apply { strokeWidth = if (thick) 3f else 2f; if (!thick) pathEffect = android.graphics.DashPathEffect(floatArrayOf(6f, 5f), 0f) }); y += gap / 2 }
            val slW = paint(body).measureText("00 ")   // the SL No. column
            fun row(sl: String, name: String, kgs: String, rate: String, amt: String, p: Paint) {
                y += line(p) * 0.85f
                if (pass == 1) {
                    val pr = Paint(p).apply { textAlign = Paint.Align.RIGHT }
                    canvas.drawText(sl, pad, y, p)
                    canvas.drawText(kgs, cKgs, y, pr); canvas.drawText(rate, cRate, y, pr); canvas.drawText(amt, cAmt, y, pr)
                    val room = cKgs - pad - slW - p.measureText(kgs) - gap
                    val q = Paint(p)
                    while (q.measureText(name) > room && q.textSize > p.textSize * 0.72f) q.textSize -= 1f   // shrink long (Tamil) names before cutting
                    canvas.drawText(fit(name, q, room), pad + slW, y, q)
                }
                y += line(p) * 0.15f
            }

            // logo, centred above the heading
            val lg = logo((w * 0.34f).toInt())
            if (lg != null) { if (pass == 1) canvas.drawBitmap(lg, (w - lg.width) / 2f, y, null); y += lg.height + gap / 2 }
            // heading
            center(r.blessing, paint(small))
            center(r.shopNameTa.ifBlank { r.shopName }, paint(big, true))
            if (r.shopNameTa.isNotBlank()) center(r.shopName, paint(body))
            center(r.taglineTa, paint(small))
            center(r.tagline, paint(small))
            center(listOf(r.stallNo.takeIf { it.isNotBlank() }?.let { tr("Shop No. $it") }, r.address.takeIf { it.isNotBlank() }).filterNotNull().joinToString(", "), paint(small))
            if (r.phone.isNotBlank()) center(tr("Mobile No.:- ${r.phone}"), paint(small))
            if (r.proprietor.isNotBlank()) center(tr("Proprietor:- ${r.proprietor}"), paint(small, true))
            rule(true)
            // buyer, bill no, date
            leftRight(tr("Invoice No"), r.invoiceNo, paint(body, true), paint(big - 2f * scale, true))
            leftRight(tr("Date"), r.date.split("-").reversed().joinToString("/"), paint(body), paint(body, true))
            leftRight(tr("Buyer"), r.customer, paint(body), paint(body, true))
            rule(true)
            // table
            // a line sold by the box (or bag) shows its count and the rate per box; only kg lines add to the total kg (as the web bill)
            val counted = r.lines.any { it.byBox }
            row(tr("SL"), tr("Vegetables"), tr(if (counted) "Qty" else "Kgs."), tr("Rate"), tr("Amount"), paint(small, true))
            rule()
            var totalMilli = 0L; var totalBoxes = 0L; var totalBags = 0L
            r.lines.forEachIndexed { i, l ->
                val n = Math.round(l.qtyMilli / 1000.0)
                if (!l.byBox) totalMilli += l.qtyMilli else if (l.unit == "bag") totalBags += n else totalBoxes += n
                row("${i + 1}", l.name, if (l.byBox) "$n " + tr(if (l.unit == "bag") "bag" else "box") else kgText(l.qtyMilli), rupees(l.ratePaise), rupees(l.netPaise), paint(body))
                if (l.farmer.isNotBlank()) { y += small * 1.05f; if (pass == 1) canvas.drawText("· " + fit(l.farmer, paint(small), cKgs - 2 * pad - slW), pad + slW, y, paint(small)) }
                // a vegetable-wise less on its line: ₹ per kg and what it came to
                if (l.lessPaise > 0) { y += small * 1.05f; if (pass == 1) canvas.drawText("· " + tr("Less") + " ${rupees(l.lessPerKgPaise)}/kg = ${rupees(l.lessPaise)}", pad + slW, y, paint(small, true)) }
            }
            rule(true)
            // totals: the kg and value, the less, THIS bill, what was owed before, the total due, what was paid, and what is still outstanding
            val qtyText = listOfNotNull(if (totalMilli > 0 || !counted) kgText(totalMilli) + " kg" else null, if (totalBoxes > 0) "$totalBoxes " + tr("box") else null, if (totalBags > 0) "$totalBags " + tr("bag") else null).joinToString(" · ")
            leftRight("$qtyText   ${tr("Value")}", rupees(r.totalPaise + r.lessPaise - r.lineLessPaise), paint(body))
            if (r.lessPaise > 0) leftRight(tr("LESS AMOUNT"), "-" + rupees(r.lessPaise), paint(body))
            rule()
            leftRight(tr("This Bill Amount"), rupees(r.totalPaise), paint(body, true), paint(big - 2f * scale, true))
            // a CASH BILL / counter sale (paid at the counter): no old balance and no balance left, as on the web's bill
            val settled = r.customer == "CASH BILL" || r.shopNo.uppercase() == "CASH"
            if (!settled) leftRight(tr("Old Balance"), rupees(r.oldBalancePaise), paint(body))
            if (!settled) leftRight(tr("Total Due"), rupees(r.oldBalancePaise + r.totalPaise), paint(body, true))
            leftRight(tr("Cash Received"), rupees(r.cashPaise), paint(body))
            if (r.deductionPaise > 0) leftRight(tr("Deduction"), rupees(r.deductionPaise), paint(body))
            // goods the customer brought back on this bill: taken off it (a credit note each)
            if (r.returnsPaise > 0) leftRight(tr("Less: goods returned") + if (r.returnNos.isNotBlank()) " (${r.returnNos})" else "", "-" + rupees(r.returnsPaise), paint(body))
            if (r.returnsPaise > 0 && settled) leftRight(tr("Net bill"), rupees(r.totalPaise - r.returnsPaise), paint(body, true))
            if (!settled) { rule(true); leftRight(tr("Outstanding"), rupees(r.netBalancePaise), paint(body, true), paint(big, true)) }
            if (r.trayBalance > 0) leftRight(tr("Trays pending"), "${r.trayBalance}", paint(body, true))
            leftRight(tr("Trays issued"), "${r.traysGiven}", paint(body))
            if (r.traysReturned > 0) leftRight(tr("Trays returned"), "${r.traysReturned}", paint(body))
            rule()
            center(tr(r.footer.ifBlank { "Thank you! Visit again" }), paint(small))
            y += pad + halfInch   // 1/2 inch of blank paper at the end
            if (pass == 0) height = y.toInt() + 1
        }
        return bmp
    }
}
