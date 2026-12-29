package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * The box report inside Arrival entry: for each farmer's arrival, the boxes received, the trays returned, the boxes issued to customers (sold on Retail bills,
 * or the whole line when it was billed to its shop) and the boxes remaining, next to the kg arrived, sold and left, so the counter can check them against each other.
 */
private class BoxLine(val l: ArrivalLine, openSoldBoxes: Int?) {
    val received = l.trays
    val returned = l.returnsCount
    val net = maxOf(0, received - returned)
    private val billed = l.billStatus == "billed"
    // boxes sold on Retail bills: from the register line, or from the lines still on sale (an older server sends them only there);
    // a line with nothing left that sold kg but has no box count went out whole
    private val sold = maxOf(l.soldBoxes, openSoldBoxes ?: 0)
    val issued = when { billed -> net; sold > 0 -> minOf(sold, net); openSoldBoxes == null && l.leftMilli == 0L && l.soldMilli > 0 -> net; else -> 0 }
    val remaining = net - issued
    val kgArrived = l.qtyMilli
    val kgSold = if (billed) maxOf(0, l.qtyMilli - l.rejectedMilli) else l.soldMilli
    val kgLeft = if (billed) 0 else l.leftMilli
    /** Something to look at: boxes left but no kg left, or kg left but no boxes left (when it came in boxes). */
    val check = received > 0 && ((remaining > 0 && kgLeft == 0L) || (remaining == 0 && kgLeft > 0))
}

private class BoxSum(val title: String, val sub: String, val lines: List<BoxLine>) {
    val received = lines.sumOf { it.received }; val returned = lines.sumOf { it.returned }; val issued = lines.sumOf { it.issued }; val remaining = lines.sumOf { it.remaining }
    val kgArrived = lines.sumOf { it.kgArrived }; val kgSold = lines.sumOf { it.kgSold }; val kgLeft = lines.sumOf { it.kgLeft }
    val check = lines.any { it.check }
}

private val Head = Color(0xFF33443A)
private val Line = Color(0xFF7FA58C)
private val Warn = Color(0xFFC62828)
private val Left = Color(0xFFEF6C00)
private val Deep = Color(0xFF0F3D2A)
private val COLS = listOf("BOXES RECEIVED", "RETURNED", "ISSUED (SOLD)", "REMAINING", "KG ARRIVED", "KG SOLD", "KG LEFT")
private val CW = listOf(3f, 1.1f, 1f, 1.1f, 1.1f, 1.1f, 1.1f, 1.1f)

@Composable
fun BoxReport(vm: PosViewModel) {
    val f = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }
    val today = remember { f.format(Date()) }
    fun shift(d: String, by: Int) = f.format(Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(Calendar.DAY_OF_MONTH, by) }.time)
    var to by remember { mutableStateOf(today) }
    var days by remember { mutableStateOf(1) }                 // 1 = one day, 7 = the 7 days up to "to"
    var byVeg by remember { mutableStateOf(false) }
    var lines by remember { mutableStateOf<List<ArrivalLine>?>(null) }
    var err by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }   // arrival|line -> boxes sold, for the lines still on sale
    val from = shift(to, -(days - 1))
    LaunchedEffect(from, to, vm.refreshTick) {
        lines = null; err = ""
        lines = try { vm.api.arrivalsBetween(from, to).filter { it.status != "discarded" && it.status != "cancelled" } } catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() }
        open = try { vm.api.arrivals().associate { it.key to it.soldBoxes } } catch (_: Exception) { emptyMap() }
    }
    val show = { d: String -> d.split("-").reversed().joinToString("/") }
    val name = { l: ArrivalLine -> vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.item }

    // the day(s), the grouping, print
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ to = shift(to, -1) }) { Text("◀") }
        Text(if (days == 1) show(to) else "${show(from)} – ${show(to)}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Deep)
        OutlinedButton({ to = shift(to, 1) }, enabled = to < today) { Text("▶") }
        FilterChip(days == 1, { days = 1 }, { Text("One day") })
        FilterChip(days == 7, { days = 7 }, { Text("7 days") })
        Spacer(Modifier.weight(1f))
        FilterChip(!byVeg, { byVeg = false }, { Text("By farmer") })
        FilterChip(byVeg, { byVeg = true }, { Text("By vegetable") })
    }
    ErrorLine(err)
    val all = lines?.map { BoxLine(it, open["${it.id}|${it.lineId}"]) }
    if (all == null) { Text("Loading…", color = Color.Gray); return }
    if (all.isEmpty()) { Text("No arrivals on these days.", color = Color.Gray); return }

    val groups = if (byVeg) all.groupBy { it.l.itemId }.values.map { g -> BoxSum(name(g.first().l), g.map { it.l.farmer }.distinct().size.let { n -> if (n == 1) "1 farmer" else "$n farmers" }, g) }.sortedBy { it.title }
        else all.groupBy { it.l.id }.values.map { g -> val a = g.first().l; BoxSum(listOf(a.no, listOf(a.vendorCode, a.farmer).filter { s -> s.isNotBlank() }.joinToString(" · ")).joinToString("  ·  "), show(a.date), g) }
    val total = BoxSum("TOTAL", "", all)

    // the totals in big figures, so the day can be checked at a glance
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        @Composable fun Big(label: String, v: String, c: Color = Deep) = Column(Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).background(Color.White).padding(12.dp)) {
            Text(label, fontSize = 14.sp, color = Color.Gray, maxLines = 1); Text(v, fontSize = 26.sp, fontWeight = FontWeight.Bold, color = c, maxLines = 1)
        }
        Big("Boxes received", "${total.received}")
        Big("Trays returned", "${total.returned}")
        Big("Issued to customers", "${total.issued}")
        Big("Boxes remaining", "${total.remaining}", if (total.remaining > 0) Left else Deep)
        Big("Kg left", "${kgText(total.kgLeft)} kg", if (total.kgLeft > 0) Left else Deep)
    }

    // the table: a header, then each farmer's arrival (or each vegetable) with its lines under it, lines between rows
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.5.dp, Line, RoundedCornerShape(10.dp)).background(Color.White)) {
        Row(Modifier.fillMaxWidth().background(Color(0xFFDCEFE2)).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (byVeg) "VEGETABLE · FARMER" else "ARRIVAL · FARMER · VEGETABLE", Modifier.weight(CW[0]), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Head)
            COLS.forEachIndexed { k, t -> Text(t, Modifier.weight(CW[k + 1]), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Head, textAlign = TextAlign.End, maxLines = 2) }
        }
        groups.forEach { g ->
            HorizontalDivider(thickness = 1.5.dp, color = Line)
            Figures(g.title + if (g.sub.isNotBlank()) "  ·  ${g.sub}" else "", g.received, g.returned, g.issued, g.remaining, g.kgArrived, g.kgSold, g.kgLeft, bold = true, bg = Color(0xFFF2F7F3), check = g.check)
            g.lines.forEach { b ->
                HorizontalDivider(color = Color(0xFFDDE7E1))
                val label = if (byVeg) listOf(b.l.vendorCode, b.l.farmer).filter { it.isNotBlank() }.joinToString(" · ") + "  ·  ${b.l.no}" else name(b.l)
                Figures("    " + label + if (b.l.buyer.isNotBlank()) "  →  ${b.l.buyer}" else "", b.received, b.returned, b.issued, b.remaining, b.kgArrived, b.kgSold, b.kgLeft, bold = false, bg = Color.White, check = b.check)
            }
        }
        HorizontalDivider(thickness = 2.dp, color = Deep)
        Figures("TOTAL", total.received, total.returned, total.issued, total.remaining, total.kgArrived, total.kgSold, total.kgLeft, bold = true, bg = Color(0xFFFFF59D), check = false)
    }
    Text("Remaining boxes = boxes received − trays returned − boxes issued to customers (sold on Retail bills, or the whole line when it was billed to its shop). " +
        "A row marked ⚠ has boxes left with no kg left, or kg left with no boxes left: check it.", fontSize = 14.sp, color = Color.Gray)
    BigButton("🖨  Print box report") {
        vm.printReport("BOX REPORT", buildList {
            add(RLine.Row("Date", if (days == 1) show(to) else "${show(from)} – ${show(to)}", true)); add(RLine.Rule)
            groups.forEachIndexed { gi, g ->
                add(RLine.Row(g.title, "", true, sl = gi + 1))
                add(RLine.Row("   Boxes received · returned", "${g.received} · ${g.returned}"))
                add(RLine.Row("   Issued to customers", "${g.issued}"))
                add(RLine.Row("   Boxes remaining", "${g.remaining}", true))
                add(RLine.Row("   Kg arrived · sold · left", "${kgText(g.kgArrived)} · ${kgText(g.kgSold)} · ${kgText(g.kgLeft)}"))
            }
            add(RLine.Rule)
            add(RLine.Row("Boxes received", "${total.received}", true)); add(RLine.Row("Trays returned", "${total.returned}"))
            add(RLine.Row("Issued to customers", "${total.issued}", true)); add(RLine.Row("Boxes remaining", "${total.remaining}", true))
            add(RLine.Row("Kg left", "${kgText(total.kgLeft)} kg", true))
        })
    }
}

@Composable
private fun Figures(label: String, received: Int, returned: Int, issued: Int, remaining: Int, kgArrived: Long, kgSold: Long, kgLeft: Long, bold: Boolean, bg: Color, check: Boolean) =
    Row(Modifier.fillMaxWidth().background(bg).padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        val w = if (bold) FontWeight.Bold else FontWeight.Normal
        Text((if (check) "⚠ " else "") + label, Modifier.weight(CW[0]), fontSize = 15.sp, fontWeight = w, color = if (check) Warn else Color.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)
        listOf("$received", "$returned", "$issued").forEachIndexed { k, v -> Text(v, Modifier.weight(CW[k + 1]), fontSize = 16.sp, fontWeight = w, textAlign = TextAlign.End) }
        Text("$remaining", Modifier.weight(CW[4]), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (remaining > 0) Left else Deep, textAlign = TextAlign.End)
        Text(kgText(kgArrived), Modifier.weight(CW[5]), fontSize = 16.sp, fontWeight = w, textAlign = TextAlign.End)
        Text(kgText(kgSold), Modifier.weight(CW[6]), fontSize = 16.sp, fontWeight = w, textAlign = TextAlign.End)
        Text(kgText(kgLeft), Modifier.weight(CW[7]), fontSize = 16.sp, fontWeight = FontWeight.Bold, color = if (kgLeft > 0) Left else Deep, textAlign = TextAlign.End)
    }
