package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The web's Arrival register (Vegetables → Arrival register): every arrival of the dates, one row per arrival with its vegetables inside, the weight, sold, left,
// value, boxes, bags, trays issued and returned, and its status; the same lines By vegetable, By customer, and the Box statement. Status tabs, From / To dates
// and a search as on the web. A tap opens the arrival in Arrival entry (to finish a draft or correct it); a draft can be submitted or discarded from here.

private val RegGreen = Color(0xFF1B6B45)
private val RegRed = Color(0xFFC62828)
private val RegHead = Color(0xFF55655B)
private val RegLine = Color(0xFFF1F5F2)

private fun regToday() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun regShift(d: String, by: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); return f.format(java.util.Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(java.util.Calendar.DAY_OF_MONTH, by) }.time) }
private fun dmy(d: String) = d.split("-").reversed().joinToString("/")
/** When an arrival was entered, in the shop's time: 14/11/2026, 1:30 pm. */
private fun enteredAt(iso: String): String = try {
    val p = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }.parse(iso.take(19)) ?: throw Exception()
    SimpleDateFormat("dd/MM/yyyy, h:mm a", Locale.US).format(p).replace("AM", "am").replace("PM", "pm")
} catch (_: Exception) { "" }

/** Boxes sold: all its boxes once billed, else those sold on Retail bills; boxes left: the rest while it is still to be sold (as on the web). */
private val ArrivalLine.soldBoxesOf get() = if (billStatus == "billed") trays else minOf(trays, soldBoxes)
private val ArrivalLine.boxesLeftOf get() = if (billStatus.isNotBlank() || status == "discarded") 0 else maxOf(0, trays - soldBoxesOf)

/** The quality tag of a line: Good, Mudakku (a load's Average or Poor comes in as Poor), Rejected. */
@Composable
private fun QualityTag(q: String) {
    if (q.isBlank()) return
    Text(if (q == "poor") "Mudakku" else q.replaceFirstChar { it.uppercase() }, Modifier.clip(RoundedCornerShape(6.dp)).background(when (q) { "good" -> Color(0xFFC8E6C9); "rejected" -> Color(0xFFFFCDD2); else -> Color(0xFFFFE082) })
        .padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black)
}

/** One arrival on its own slip: its number, date, farmer, each vegetable numbered (buyer, kg, price, value, boxes) and the totals. */
private fun onePrint(vm: PosViewModel, r: RegArrival): List<RLine> = buildList {
    val a = r.a
    add(RLine.Row("Arrival", a.no, true)); add(RLine.Row("Date", dmy(a.date) + if (a.time.isNotBlank()) " ${a.time}" else "", true))
    add(RLine.Row("Farmer", listOf(a.vendorCode, a.farmer).filter { it.isNotBlank() }.joinToString(" · "), true)); add(RLine.Row("Status", statusWord(r.status)))
    if (a.createdBy.isNotBlank()) add(RLine.Row("Entered by", a.createdBy)); add(RLine.Rule)
    r.lines.forEachIndexed { i, l ->
        add(RLine.Row((vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.item) + (if (l.buyer.isNotBlank()) " → ${l.buyer}" else if (l.cashPayMode.isNotBlank()) " → CASH BILL" else ""), if (l.valuePaise > 0) rupees(l.valuePaise) else "", true, sl = i + 1))
        add(RLine.Row("   ${kgText(l.qtyMilli)} kg" + (if (l.ratePaise > 0) " × ${rupees(l.ratePaise)}" else "") + (if (l.trays > 0) " · ${l.trays} box" else "") + (if (l.bags > 0) " · ${l.bags} bag" else "")))
        if (l.traysIssued > 0 || l.returnsCount > 0) add(RLine.Row("   Trays issued ${l.traysIssued} · returned ${l.returnsCount}"))
        if (l.invoiceNo.isNotBlank()) add(RLine.Row("   Bill ${l.invoiceNo}"))
    }
    add(RLine.Rule); add(RLine.Row("Total", "${kgText(r.kg)} kg", true))
    if (r.boxes > 0) add(RLine.Row("Boxes", "${r.boxes}")); if (r.bags > 0) add(RLine.Row("Bags", "${r.bags}")); if (r.value > 0) add(RLine.Row("Value", rupees(r.value), true))
}

/** One arrival of the register: its lines and the sums, and its billing (Billed / Part billed / Approved) worked out from all its lines. */
private class RegArrival(val lines: List<ArrivalLine>) {
    val a = lines.first()
    val kg = lines.sumOf { it.qtyMilli }; val sold = lines.sumOf { it.soldMilli }; val left = lines.sumOf { it.leftMilli }; val value = lines.sumOf { it.valuePaise }
    val soldBoxes = lines.sumOf { it.soldBoxesOf }; val boxesLeft = lines.sumOf { it.boxesLeftOf }
    val boxes = lines.sumOf { it.trays }; val bags = lines.sumOf { it.bags }; val issued = lines.sumOf { it.traysIssued }; val returned = lines.sumOf { it.returnsCount }
    val invoices = lines.filter { it.billStatus == "billed" && it.invoiceNo.isNotBlank() }.map { it.invoiceNo }.distinct()
    val status: String = run {
        val st = lines.map { it.status }
        if (st.all { it == "approved" || it == "billed" }) { val b = lines.count { it.billStatus == "billed" }; val open = lines.count { it.billStatus.isBlank() }
            if (b > 0 && open > 0) "partbilled" else if (b > 0) "billed" else "approved" } else a.status
    }
}

private fun statusWord(s: String) = when (s) { "draft" -> "Draft"; "submitted" -> "Submitted"; "approved" -> "Approved"; "billed" -> "Billed"; "partbilled" -> "Part billed"; "discarded" -> "Discarded"
    "patti" -> "Patti"; "load" -> "Receive load"; "sales" -> "Sales entry"; else -> s.replaceFirstChar { it.uppercase() } }
private fun statusColor(s: String) = when (s) { "draft" -> Color(0xFF6B7280); "submitted" -> Color(0xFFB7791F); "approved" -> RegGreen; "billed" -> Color(0xFF1D4ED8); "partbilled" -> Color(0xFF7C3AED); "discarded" -> RegRed; else -> RegHead }

@Composable
private fun StatusChip(s: String) = Text(statusWord(s), Modifier.clip(RoundedCornerShape(50)).background(statusColor(s).copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 3.dp),
    color = statusColor(s), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)

/** A table header row: labels with weights; numbers (from index numFrom) right aligned. */
@Composable
private fun HeadRow(labels: List<String>, w: List<Float>, numFrom: Int) = Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    labels.forEachIndexed { i, t -> Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = RegHead, textAlign = if (i >= numFrom) TextAlign.End else TextAlign.Start, maxLines = 2, lineHeight = 13.sp) }
}
@Composable
private fun RNum(t: String, w: Float, scope: RowScope, bold: Boolean = false, color: Color = Color.Unspecified) = with(scope) {
    Text(t, Modifier.weight(w), textAlign = TextAlign.End, fontSize = 15.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = color, maxLines = 1)
}
private fun n(x: Int) = if (x > 0) "$x" else ""
private fun k(m: Long) = if (m > 0) "${kgText(m)} kg" else ""

@Composable
fun ArrivalRegisterScreen(vm: PosViewModel) = Frame(vm, "📒 Arrival register", 1500.dp) { snack ->
    val scope = rememberCoroutineScope()
    var from by remember { mutableStateOf(regToday()) }; var to by remember { mutableStateOf(regToday()) }
    var view by remember { mutableStateOf("farmer") }
    var status by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<ArrivalLine>?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var allOpen by remember { mutableStateOf(false) }
    var opened by remember { mutableStateOf(setOf<String>()) }
    var discarding by remember { mutableStateOf<RegArrival?>(null) }
    var checking by remember { mutableStateOf(false) }   // the customer check view
    var deletingArr by remember { mutableStateOf<RegArrival?>(null) }
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }
    // the Box statement counts submitted, approved and billed arrivals of every user (the counter sees only the boxes), without the status filter
    LaunchedEffect(from, to, status, q, view, tick, vm.refreshTick) {
        list = null; err = ""
        // the server adds the drafts of every day; only the Draft tab lists those of other days
        list = try { vm.api.arrivalRegister(from, to, if (view == "boxes") "" else status, q, boxes = view == "boxes").filter { it.date.isBlank() || it.date in from..to /* every tab is of the dates chosen only, drafts too (as the web) */ } } catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() }
    }
    fun act(f: suspend () -> Unit, msg: String) = scope.launch { try { f(); vm.toast = msg; tick++ } catch (e: Exception) { err = e.message ?: "Could not do it" } }
    fun open(id: String) { vm.openArrival = id; vm.screen = "arrival" }

    // ------------------------------------------------ the filters: dates, search, views, status
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Arrival register", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = RegGreen)
            Text("Every arrival entered at the counter, one row per arrival, its vegetables inside. Every tab shows the dates chosen only, drafts too.", fontSize = 14.sp, color = Color.Gray)
        }
        Button({ vm.openArrival = null; vm.screen = "arrival" }, colors = ButtonDefaults.buttonColors(containerColor = RegGreen)) { Text("+ Arrival entry") }
        // the web register's customer check (tick the lines checked with each customer, Take check off) and its other views
        // the web register's "By customer: check" view: Mark checked / Take check off, customer by customer
        if (vm.can("vegarrivalapprove")) FilterChip(checking, { checking = !checking }, { Text("By customer: check") })
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        @Composable fun DateBox(label: String, d: String, set: (String) -> Unit) {
            Text(label, color = RegHead, fontSize = 14.sp)
            OutlinedButton({ set(regShift(d, -1)) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("◀") }
            Text(dmy(d), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            OutlinedButton({ set(regShift(d, 1)) }, enabled = d < regShift(regToday(), 1), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("▶") }
        }
        DateBox("From", from) { from = it; if (to < it) to = it }
        Spacer(Modifier.width(8.dp))
        DateBox("To", to) { to = it; if (from > it) from = it }
        TextButton({ from = regToday(); to = regToday() }) { Text("Today") }
        TextButton({ from = regShift(regToday(), -6); to = regToday() }) { Text("7 days") }
        OutlinedTextField(q, { q = it }, Modifier.width(320.dp), singleLine = true, placeholder = { Text("Arrival no., vendor, vegetable, buyer, shop") })
        if (status.isNotEmpty() || q.isNotEmpty() || from != regToday() || to != regToday()) TextButton({ status = ""; q = ""; from = regToday(); to = regToday() }) { Text("Clear filters") }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        listOf("farmer" to "By farmer (arrival)", "veg" to "By vegetable", "bycust" to "By customer", "boxes" to "Box statement").forEach { (v, t) ->
            FilterChip(view == v, { view = v; opened = emptySet(); allOpen = false }, { Text(t, fontWeight = if (view == v) FontWeight.Bold else FontWeight.Normal) })
        }
    }
    if (view != "boxes") Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        listOf("" to "All", "draft" to "Draft", "submitted" to "Submitted", "approved" to "Approved", "billed" to "Billed").forEach { (v, t) ->
            FilterChip(status == v, { status = v }, { Text(t) })
        }
    }
    if (checking) { CustomerCheck(vm, from, to) { id -> open(id) }; return@Frame }
    ErrorLine(err)
    val rows = list
    if (rows == null) { Text("Loading…", color = Color.Gray); return@Frame }
    // newest first: the arrival just entered is always on top
    val arrivals = remember(rows) { (rows.filter { it.id.isNotBlank() }.groupBy { it.id }.values.map { RegArrival(it) } + rows.filter { it.id.isBlank() }.map { RegArrival(listOf(it)) }).sortedByDescending { newestKey(it.a) } }
    val sub = "${dmy(from)} – ${dmy(to)}"
    // PDF / Excel of the register, as the web's: the arrivals shown (dates and filters), one row per vegetable line, boxes, bags, kg and value added up
    fun registerTable(): ExportTable {
        val ls = rows.filter { it.id.isNotBlank() }.sortedWith(compareBy<ArrivalLine> { it.date }.thenBy { it.no })
        fun k(m: Long) = if (m > 0) kgText(m) else ""
        fun r(p: Long) = if (p > 0) rupees(p) else ""
        return ExportTable("Arrival register", listOf(if (from == to) dmy(from) else sub, status, q.trim().let { if (it.isNotEmpty()) "\"$it\"" else "" }).filter { it.isNotBlank() }.joinToString(" · "),
            listOf("Date", "Arrival", "Farmer", "Vegetable", "Buyer", "Boxes", "Bags", "Kg", "Rejected kg", "Price ₹/kg", "Value", "Bill / status"),
            ls.map { l -> listOf(dmy(l.date), l.no + if (l.time.isNotBlank()) " · ${l.time}" else "", listOf(l.vendorCode, l.farmer).filter { it.isNotBlank() }.joinToString(" · "),
                l.item + if (l.quality.isNotBlank() && l.quality != "good") " · ${l.quality}" else "", listOf(l.shopNo, l.buyer).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { if (l.cashPayMode.isNotBlank()) "Cash" else "" },
                if (l.trays > 0) "${l.trays}" else "", if (l.bags > 0) "${l.bags}" else "", k(l.qtyMilli), k(l.rejectedMilli), r(l.ratePaise), r(l.valuePaise),
                l.invoiceNo.ifBlank { if (l.paidPattiNo.isNotBlank()) "Patti ${l.paidPattiNo}" else l.status }) },
            listOf("Total", "", "", "", "", "${ls.sumOf { it.trays }}", "${ls.sumOf { it.bags }}", k(ls.sumOf { it.qtyMilli }), k(ls.sumOf { it.rejectedMilli }), "", r(ls.sumOf { it.valuePaise }), ""),
            setOf(5, 6, 7, 8, 9, 10))
    }

    when (view) {
        // ------------------------------------------------ By farmer (arrival): one row per arrival, its vegetables inside
        "farmer" -> {
            val w = listOf(1.25f, 1.3f, 3.6f, 0.9f, 0.85f, 0.85f, 1f, 0.6f, 0.55f, 0.7f, 0.75f, 1.6f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { TotalsStrip(listOf(Triple("${arrivals.size}", "arrivals", false), Triple(kgText(arrivals.sumOf { it.kg }), "kg", false), Triple("${arrivals.sumOf { it.boxes }}", "boxes", false),
                    Triple("${arrivals.sumOf { it.bags }}", "bags", false), Triple(rupees(arrivals.sumOf { it.value }), "value ₹", false), Triple("${arrivals.count { it.status == "draft" }}", "drafts", arrivals.any { it.status == "draft" }))) }
                if (arrivals.any { it.lines.size > 3 }) OutlinedButton({ allOpen = !allOpen; opened = emptySet() }) { Text(if (allOpen) "Show fewer vegetables" else "Show all vegetables") }
                ExportButtons(vm, arrivals.isNotEmpty()) { registerTable() }
                PrintView(vm, "ARRIVAL REGISTER", arrivals.isNotEmpty()) { farmerPrint(arrivals, sub) }
            }
            if (arrivals.isEmpty()) { Text("No arrivals for these filters.", color = Color.Gray); return@Frame }
            HeadRow(listOf("ARRIVAL NO. · DATE", "VENDOR", "VEGETABLES", "WEIGHT", "SOLD (RETAIL)", "LEFT TO SELL", "VALUE", "BOXES", "BAGS", "TRAYS ISSUED", "TRAYS RETURNED", "STATUS"), w, 3)
            arrivals.forEach { r ->
                val a = r.a; val open = allOpen || a.id in opened
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(RegLine).clickable(enabled = a.id.isNotBlank() && r.status !in listOf("discarded", "sales", "patti", "load")) { open(a.id) }.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(w[0])) {
                        Text(a.no, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(dmy(a.date) + if (a.time.isNotBlank()) " · ${a.time}" else "", fontSize = 13.sp, color = Color.Gray)
                        if (a.createdBy.isNotBlank()) Text("by ${a.createdBy}" + enteredAt(a.createdAt).let { if (it.isNotBlank()) " · $it" else "" }, fontSize = 12.sp, color = Color.Gray, lineHeight = 13.sp)
                    }
                    Text(listOf(a.vendorCode, a.farmer).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(w[1]), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Column(Modifier.weight(w[2])) {
                        val sum = r.lines.groupBy { it.item }.map { (nm, ls) -> "$nm ${kgText(ls.sumOf { it.qtyMilli })} kg" }.joinToString(" · ")
                        Text("${r.lines.size} vegetables · $sum", fontSize = 13.sp, color = RegHead, maxLines = if (open) 6 else 2, overflow = TextOverflow.Ellipsis)
                        (if (open) r.lines else r.lines.take(3)).forEach { l ->
                            val bill = if (r.status in listOf("approved", "billed", "partbilled")) (if (l.billStatus == "billed" && l.invoiceNo.isNotBlank()) "[${l.invoiceNo}] " else if (l.billStatus.isBlank()) (if (l.paidPattiNo.isNotBlank()) "[In Patti ${l.paidPattiNo}] " else "[to bill] ") else "") else ""
                            Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            VegThumb(vm, l.itemId, 30.dp)
                            QualityTag(l.quality)
                            // the farmer, the vegetable, how much, the price, then the buyer last
                            Text(bill + listOf(listOf(l.vendorCode, l.farmer).filter { it.isNotBlank() }.joinToString(" "), vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.item, "${kgText(l.qtyMilli)} kg",
                                    if (l.trays > 0) "${l.trays} boxes" else "", if (l.bags > 0) "${l.bags} bags" else "", if (l.ratePaise > 0) "${rupees(l.ratePaise)}/kg · ${rupees(l.valuePaise)}" else "",
                                    if (l.traysIssued > 0) "${l.traysIssued} trays issued" else "", if (l.returnsCount > 0) "${l.returnsCount} trays returned" else "", if (l.rejectedMilli > 0) "${kgText(l.rejectedMilli)} kg rejected" else "")
                                .filter { it.isNotBlank() }.joinToString(" · ") + "  →  " + l.buyer.ifBlank { if (l.cashPayMode.isNotBlank()) "CASH BILL" else "stock" },
                                fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (r.lines.size > 3 && !allOpen) Text(if (open) "Show fewer" else "Show all ${r.lines.size}", Modifier.clickable { opened = if (open) opened - a.id else opened + a.id }.padding(vertical = 4.dp), color = RegGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    RNum(kgText(r.kg), w[3], this, bold = true); RNum(k(r.sold), w[4], this); RNum(k(r.left), w[5], this, true, RegRed)
                    RNum(if (r.value > 0) rupees(r.value) else "", w[6], this); Column(Modifier.weight(w[7]), horizontalAlignment = Alignment.End) {
                        Text(n(r.boxes), fontSize = 15.sp)
                        if (r.soldBoxes > 0) Text("sold ${r.soldBoxes}", fontSize = 12.sp, color = Color.Gray)
                        if (r.boxesLeft > 0) Text("left ${r.boxesLeft}", fontSize = 12.sp, color = RegRed, fontWeight = FontWeight.Bold)
                    }; RNum(n(r.bags), w[8], this); RNum(n(r.issued), w[9], this); RNum(n(r.returned), w[10], this)
                    Column(Modifier.weight(w[11]), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        StatusChip(r.status)
                        if (a.correction == "open") Text("Fix asked", color = Color(0xFFB7791F), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        r.invoices.forEach { Text(it, fontSize = 13.sp, color = Color(0xFF1D4ED8), fontWeight = FontWeight.SemiBold) }
                        // this one arrival on its own slip
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            TextButton({ vm.viewDoc("ARRIVAL", onePrint(vm, r)) }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(34.dp)) { Text("👁", fontSize = 15.sp) }
                            TextButton({ vm.printReport("ARRIVAL", onePrint(vm, r)) }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.height(34.dp)) { Text("🖨", fontSize = 15.sp) }
                        }
                        if (r.status == "draft") {
                            OutlinedButton({ open(a.id) }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) { Text("Edit", fontSize = 13.sp) }
                            OutlinedButton({ act({ vm.api.submitArrival(a.id) }, "Arrival ${a.no} submitted") }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) { Text("Submit", fontSize = 13.sp) }
                            TextButton({ discarding = r }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) { Text("Discard", color = RegRed, fontSize = 13.sp) }
                        }
                        // a submitted / approved / billed arrival: Edit opens it in Arrival entry (corrected, or sent to the admin); Delete as the web (admin at once,
                        // the collector their own of today at once, otherwise a request)
                        if (a.id.isNotBlank() && r.status !in listOf("draft", "discarded", "cancelled", "sales", "patti", "load")) {
                            val own = vm.ownToday(a.createdBy, a.date)
                            OutlinedButton({ open(a.id) }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) { Text("✏ Edit", fontSize = 13.sp) }
                            TextButton({ deletingArr = r }, contentPadding = PaddingValues(horizontal = 10.dp), modifier = Modifier.height(34.dp)) { Text(if (vm.approver || own) "🗑 Delete" else "🗑 Ask delete", color = RegRed, fontSize = 13.sp) }
                        }
                    }
                }
            }
            // the totals, as the web table's foot
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFDCEFE2)).padding(horizontal = 10.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("TOTAL · ${arrivals.size} arrivals", Modifier.weight(w[0] + w[1] + w[2]), fontWeight = FontWeight.Bold)
                RNum(kgText(arrivals.sumOf { it.kg }), w[3], this, true); RNum(k(arrivals.sumOf { it.sold }), w[4], this, true); RNum(k(arrivals.sumOf { it.left }), w[5], this, true, RegRed)
                RNum(rupees(arrivals.sumOf { it.value }), w[6], this, true); RNum(n(arrivals.sumOf { it.boxes }), w[7], this, true); RNum(n(arrivals.sumOf { it.bags }), w[8], this, true)
                RNum(n(arrivals.sumOf { it.issued }), w[9], this, true); RNum(n(arrivals.sumOf { it.returned }), w[10], this, true); Spacer(Modifier.weight(w[11]))
            }
        }
        // ------------------------------------------------ By vegetable: one row per vegetable, its arrivals and farmers inside
        "veg" -> {
            class V(val name: String, val itemId: String, val lines: List<ArrivalLine>) {
                val kg = lines.sumOf { it.qtyMilli }; val value = lines.sumOf { it.valuePaise }; val boxes = lines.sumOf { it.trays }; val left = lines.sumOf { it.leftMilli }
                val farmers = lines.map { it.farmer }.filter { it.isNotBlank() }.distinct(); val arrivalCount = lines.map { it.id }.distinct().size
                val avg = if (kg > 0) Math.round(value * 1000.0 / kg) else 0L
                val custBoxes = lines.groupBy { it.customerId }.map { (_, ls) -> (ls.first().buyer.ifBlank { "No buyer" }) to ls.sumOf { it.trays } }.filter { it.second > 0 }.sortedByDescending { it.second }
            }
            val vs = rows.groupBy { it.itemId.ifBlank { it.item } }.map { (_, ls) -> V(ls.first().item, ls.first().itemId, ls) }.sortedByDescending { it.kg }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${vs.size} vegetables · ${kgText(vs.sumOf { it.kg })} kg", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExportButtons(vm, vs.isNotEmpty()) { registerTable() }
                PrintView(vm, "ARRIVALS BY VEGETABLE", vs.isNotEmpty()) { buildList {
                    add(RLine.Row("Dates", sub, true)); add(RLine.Rule)
                    vs.forEachIndexed { i, v -> add(RLine.Row(vm.items.firstOrNull { it.id == v.itemId }?.title ?: v.name, "${kgText(v.kg)} kg", true, sl = i + 1))
                        add(RLine.Row("   ${v.arrivalCount} arrivals · ${v.farmers.size} farmers" + if (v.boxes > 0) " · ${v.boxes} boxes" else "", if (v.value > 0) rupees(v.value) else ""))
                        v.custBoxes.forEach { (c, b) -> add(RLine.Row("   $c", "$b boxes")) }
                        if (v.left > 0) add(RLine.Row("   Left to sell", "${kgText(v.left)} kg")) }
                    add(RLine.Rule); add(RLine.Row("Total", "${kgText(vs.sumOf { it.kg })} kg", true)) } }
            }
            if (vs.isEmpty()) { Text("No arrivals for these filters.", color = Color.Gray); return@Frame }
            val w = listOf(1.4f, 3.6f, 0.7f, 0.9f, 0.8f, 1f, 0.8f, 1.7f, 0.9f)
            HeadRow(listOf("VEGETABLE", "ARRIVALS · FARMERS", "FARMERS", "WEIGHT", "AVG ₹/KG", "VALUE", "BOXES RECEIVED", "BOXES FOR EACH CUSTOMER", "LEFT TO SELL"), w, 2)
            vs.forEach { v ->
                val open = allOpen || v.name in opened
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(RegLine).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.weight(w[0]), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        VegThumb(vm, v.itemId, 40.dp); Text(vm.items.firstOrNull { it.id == v.itemId }?.title ?: v.name, fontWeight = FontWeight.Bold, fontSize = 15.sp) }
                    Column(Modifier.weight(w[1])) {
                        Text("${v.lines.size} lines · ${v.arrivalCount} arrival(s) · ${v.farmers.joinToString(", ")}", fontSize = 13.sp, color = RegHead, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        (if (open) v.lines else v.lines.take(3)).forEach { l ->
                            Text("${l.no} · ${l.farmer} · ${kgText(l.qtyMilli)} kg" + (if (l.ratePaise > 0) " · ${rupees(l.ratePaise)}/kg · ${rupees(l.valuePaise)}" else "") + (if (l.buyer.isNotBlank()) " · ${l.buyer}" else "") + " · ${statusWord(l.status)}",
                                Modifier.clickable(enabled = l.id.isNotBlank() && l.status !in listOf("discarded", "sales", "patti", "load")) { open(l.id) }, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (v.lines.size > 3) Text(if (open) "Show fewer" else "Show all ${v.lines.size}", Modifier.clickable { opened = if (open) opened - v.name else opened + v.name }.padding(vertical = 4.dp), color = RegGreen, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    RNum("${v.farmers.size}", w[2], this); RNum(kgText(v.kg), w[3], this, true); RNum(if (v.avg > 0) rupees(v.avg) else "", w[4], this); RNum(if (v.value > 0) rupees(v.value) else "", w[5], this); RNum(n(v.boxes), w[6], this)
                    Column(Modifier.weight(w[7])) { v.custBoxes.forEach { (c, b) -> Text("$c: $b", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                    RNum(k(v.left), w[8], this, true, RegRed)
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFDCEFE2)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("TOTAL", Modifier.weight(w[0] + w[1] + w[2]), fontWeight = FontWeight.Bold); RNum(kgText(vs.sumOf { it.kg }), w[3], this, true); Spacer(Modifier.weight(w[4]))
                RNum(rupees(vs.sumOf { it.value }), w[5], this, true); RNum(n(vs.sumOf { it.boxes }), w[6], this, true); Spacer(Modifier.weight(w[7])); RNum(k(vs.sumOf { it.left }), w[8], this, true, RegRed)
            }
        }
        // ------------------------------------------------ By customer: each buyer's lines together; no buyer is "into stock"
        "bycust" -> {
            val cs = rows.groupBy { it.customerId }.map { (cid, ls) -> Triple(cid, if (cid.isBlank()) "No buyer (into stock)" else ls.first().buyer, ls) }
                .sortedWith(compareBy<Triple<String, String, List<ArrivalLine>>> { it.first.isBlank() }.thenByDescending { t -> t.third.sumOf { it.qtyMilli } })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${cs.size} customers · ${kgText(rows.sumOf { it.qtyMilli })} kg", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                ExportButtons(vm, cs.isNotEmpty()) { registerTable() }
                PrintView(vm, "ARRIVALS BY CUSTOMER", cs.isNotEmpty()) { buildList {
                    add(RLine.Row("Dates", sub, true)); add(RLine.Rule)
                    cs.forEachIndexed { i, (_, name, ls) -> add(RLine.Row(name, "${kgText(ls.sumOf { it.qtyMilli })} kg", true, sl = i + 1))
                        ls.forEachIndexed { j, l -> add(RLine.Row("${l.no} · ${vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.item} · ${l.farmer}" + if (l.trays > 0) " · ${l.trays} boxes" else "", "${kgText(l.qtyMilli)} kg", item = "${i + 1}.${j + 1}")) } }
                    add(RLine.Rule); add(RLine.Row("Total", "${kgText(rows.sumOf { it.qtyMilli })} kg", true)) } }
            }
            if (cs.isEmpty()) { Text("No arrivals for these filters.", color = Color.Gray); return@Frame }
            val w = listOf(1.6f, 5f, 1f, 1.1f, 0.8f)
            HeadRow(listOf("CUSTOMER", "LINES · ARRIVALS · FARMERS", "WEIGHT", "VALUE", "BOXES"), w, 2)
            cs.forEach { (_, name, ls) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(RegLine).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(name, Modifier.weight(w[0]), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Column(Modifier.weight(w[1])) {
                        Text("${ls.size} lines · ${ls.map { it.id }.distinct().size} arrival(s) · ${ls.map { it.farmer }.distinct().joinToString(", ")}", fontSize = 13.sp, color = RegHead, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        ls.forEach { l -> Row(Modifier.padding(vertical = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            VegThumb(vm, l.itemId, 30.dp)
                            Text("${l.no} · ${l.farmer} · ${vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.item} · ${kgText(l.qtyMilli)} kg" + (if (l.ratePaise > 0) " · ${rupees(l.ratePaise)}/kg · ${rupees(l.valuePaise)}" else "") + (if (l.trays > 0) " · ${l.trays} boxes" else "") + " · ${statusWord(l.status)}",
                                Modifier.clickable(enabled = l.id.isNotBlank() && l.status !in listOf("discarded", "sales", "patti", "load")) { open(l.id) }, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                    RNum(kgText(ls.sumOf { it.qtyMilli }), w[2], this, true); RNum(ls.sumOf { it.valuePaise }.let { if (it > 0) rupees(it) else "" }, w[3], this); RNum(n(ls.sumOf { it.trays }), w[4], this)
                }
            }
        }
        // ------------------------------------------------ Box statement: received = issued to customers + sold on Retail bills + remaining
        else -> {
            class B(val farmer: String, val itemId: String, val item: String) { var received = 0; var issued = 0; var sold = 0; var remaining = 0; val cust = LinkedHashMap<String, Pair<String, Int>>() }
            val m = LinkedHashMap<String, B>()
            rows.filter { it.status in listOf("submitted", "approved", "billed") }.forEach { r ->
                val x = m.getOrPut((r.vendorId.ifBlank { r.farmer }) + "|" + (r.itemId.ifBlank { r.item })) { B(r.farmer, r.itemId, r.item) }
                val got = r.trays; val sold = minOf(got, r.soldBoxes); val rest = got - sold
                x.received += got; x.sold += sold
                if (r.customerId.isNotBlank()) { x.issued += rest; val c = x.cust[r.customerId]; x.cust[r.customerId] = (r.buyer) to ((c?.second ?: 0) + rest) } else x.remaining += rest
            }
            val bs = m.values.filter { it.received > 0 }.sortedWith(compareBy<B> { it.farmer }.thenBy { it.item })
            Text("Boxes received from each farmer, issued to customers (lines with a buyer), sold on Retail bills, and what remains (lines with no buyer, not yet sold). Received = issued + sold + remaining. Drafts and discarded arrivals are not counted.",
                fontSize = 14.sp, color = Color.Gray)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${bs.sumOf { it.received }} boxes received", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                PrintView(vm, "BOX STATEMENT", bs.isNotEmpty()) { buildList {
                    add(RLine.Row("Dates", sub, true)); add(RLine.Rule)
                    bs.forEachIndexed { i, b -> add(RLine.Row("${b.farmer} · ${vm.items.firstOrNull { it.id == b.itemId }?.title ?: b.item}", "${b.received}", true, sl = i + 1))
                        add(RLine.Row("   Issued ${b.issued} · Sold ${b.sold} · Remaining ${b.remaining}"))
                        b.cust.values.filter { it.second > 0 }.forEach { (c, n) -> add(RLine.Row("     $c", "$n")) } }
                    add(RLine.Rule); add(RLine.Row("Received", "${bs.sumOf { it.received }}", true)); add(RLine.Row("Issued to customers", "${bs.sumOf { it.issued }}"))
                    add(RLine.Row("Sold (Retail bills)", "${bs.sumOf { it.sold }}")); add(RLine.Row("Remaining", "${bs.sumOf { it.remaining }}", true)) } }
            }
            if (bs.isEmpty()) { Text("No boxes received in these dates.", color = Color.Gray); return@Frame }
            val w = listOf(1.5f, 1.5f, 0.9f, 1f, 2f, 0.9f, 0.9f)
            HeadRow(listOf("FARMER", "VEGETABLE", "BOXES RECEIVED", "ISSUED TO CUSTOMERS", "ISSUED TO", "SOLD (RETAIL BILLS)", "REMAINING"), w, 2)
            bs.forEach { b ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(RegLine).padding(horizontal = 10.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(b.farmer, Modifier.weight(w[0]), fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    Row(Modifier.weight(w[1]), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        VegThumb(vm, b.itemId, 32.dp); Text(vm.items.firstOrNull { it.id == b.itemId }?.title ?: b.item, fontSize = 15.sp) }
                    RNum("${b.received}", w[2], this, true); RNum("${b.issued}", w[3], this)
                    Column(Modifier.weight(w[4])) { b.cust.values.filter { it.second > 0 }.sortedByDescending { it.second }.forEach { (c, n) -> Text("$c: $n", fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                    RNum("${b.sold}", w[5], this); RNum(if (b.remaining > 0) "${b.remaining}" else "0", w[6], this, b.remaining > 0, if (b.remaining > 0) RegRed else Color.Unspecified)
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFDCEFE2)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("TOTAL", Modifier.weight(w[0] + w[1]), fontWeight = FontWeight.Bold); RNum("${bs.sumOf { it.received }}", w[2], this, true); RNum("${bs.sumOf { it.issued }}", w[3], this, true)
                Spacer(Modifier.weight(w[4])); RNum("${bs.sumOf { it.sold }}", w[5], this, true); RNum("${bs.sumOf { it.remaining }}", w[6], this, true, RegRed)
            }
        }
    }

    deletingArr?.let { r -> DeleteDialog(vm, "arrival", r.a.id, r.a.no, vm.ownToday(r.a.createdBy, r.a.date), onDone = { vm.toast = it; tick++ }) { deletingArr = null } }
    discarding?.let { r ->
        var why by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { discarding = null }, title = { Text("Discard draft ${r.a.no}") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("The draft is kept, marked discarded. Give the reason."); OutlinedTextField(why, { why = it }, Modifier.fillMaxWidth(), label = { Text("Reason") }) } },
            confirmButton = { Button({ act({ vm.api.discardArrival(r.a.id, why) }, "Draft ${r.a.no} discarded"); discarding = null }, enabled = why.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = RegRed)) { Text("Discard") } },
            dismissButton = { TextButton({ discarding = null }) { Text("Cancel") } })
    }
}

/** The register By farmer on paper: each arrival with its vegetables, then the totals. */
private fun farmerPrint(arrivals: List<RegArrival>, sub: String): List<RLine> = buildList {
    add(RLine.Row("Dates", sub, true)); add(RLine.Rule)
    arrivals.forEachIndexed { i, r ->
        add(RLine.Row("${r.a.no} · ${listOf(r.a.vendorCode, r.a.farmer).filter { it.isNotBlank() }.joinToString(" · ")}", statusWord(r.status), true, sl = i + 1))
        r.lines.forEachIndexed { j, l -> add(RLine.Row(l.item + (if (l.buyer.isNotBlank()) " → ${l.buyer}" else ""), "${kgText(l.qtyMilli)} kg", item = "${i + 1}.${j + 1}"))
            val extra = listOf(if (l.ratePaise > 0) "× ${rupees(l.ratePaise)} = ${rupees(l.valuePaise)}" else "", if (l.trays > 0) "${l.trays} boxes" else "", if (l.bags > 0) "${l.bags} bags" else "",
                if (l.traysIssued > 0) "${l.traysIssued} trays issued" else "", if (l.returnsCount > 0) "${l.returnsCount} trays returned" else "").filter { it.isNotBlank() }
            if (extra.isNotEmpty()) add(RLine.Row("      " + extra.joinToString(" · "))) }
        add(RLine.Row("   Weight ${kgText(r.kg)} kg" + (if (r.sold > 0) " · sold ${kgText(r.sold)}" else "") + if (r.left > 0) " · left ${kgText(r.left)}" else "", if (r.value > 0) rupees(r.value) else ""))
    }
    add(RLine.Rule)
    add(RLine.Row("Total ${arrivals.size} arrivals", "${kgText(arrivals.sumOf { it.kg })} kg", true))
    if (arrivals.sumOf { it.value } > 0) add(RLine.Row("Value", rupees(arrivals.sumOf { it.value })))
    add(RLine.Row("Boxes ${arrivals.sumOf { it.boxes }} · Bags ${arrivals.sumOf { it.bags }}"))
    add(RLine.Row("Trays issued ${arrivals.sumOf { it.issued }} · returned ${arrivals.sumOf { it.returned }}"))
}

/** The day's totals as a strip of chips at the top of a register: number big, word small; a chip with tone (drafts) stands out. */
@Composable
fun TotalsStrip(items: List<Triple<String, String, Boolean>>) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (n, word, tone) ->
            Column(Modifier.clip(RoundedCornerShape(10.dp)).background(if (tone) Color(0xFFFFF3E0) else Color(0xFFE8F3EC)).padding(horizontal = 14.dp, vertical = 6.dp)) {
                Text(n, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (tone) Color(0xFF7A3E00) else Color(0xFF0F3D2A), maxLines = 1)
                Text(word, fontSize = 13.sp, color = if (tone) Color(0xFF7A3E00) else Color(0xFF55655B), maxLines = 1)
            }
        }
    }
}
/** Newest first: by when it was entered; rows that came in without an Arrival entry (no entry time) go to the bottom. */
fun newestKey(l: ArrivalLine) = l.createdAt
