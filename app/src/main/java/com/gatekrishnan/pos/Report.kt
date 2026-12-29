package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ data
data class ArrivalLine(val id: String, val no: String, val farmer: String, val item: String, val qtyMilli: Long, val trays: Int, val createdBy: String, val status: String,
    val itemId: String = "", val ratePaise: Long = 0, val valuePaise: Long = 0, val shopNo: String = "", val buyer: String = "",
    /** For the box report: trays returned to the farmer, boxes and kg sold on Retail bills, kg left, rejected kg, and "billed" when the line went whole to its shop. */
    val returnsCount: Int = 0, val soldBoxes: Int = 0, val soldMilli: Long = 0, val leftMilli: Long = 0, val rejectedMilli: Long = 0, val billStatus: String = "", val date: String = "", val vendorCode: String = "", val lineId: String = "",
    /** For the Arrival register: bags, trays issued to the buyer, the buyer's and farmer's ids, CASH BILL payment, the line's bill, when it was entered, an open correction request, quality. */
    val bags: Int = 0, val traysIssued: Int = 0, val customerId: String = "", val vendorId: String = "", val cashPayMode: String = "", val invoiceNo: String = "",
    val time: String = "", val createdAt: String = "", val correction: String = "", val quality: String = "", val paidPattiNo: String = "")
data class CollectionRow(val no: String, val party: String, val mode: String, val amountPaise: Long, val by: String, val status: String)
data class TrayRow(val label: String, val type: String, val party: String, val qty: Int, val by: String, val status: String)

/** One day's work by one user. A section is null when the server did not allow it (its message is in notes). */
data class DayReport(
    val date: String, val username: String, val name: String,
    val arrivals: List<ArrivalLine>?, val retail: List<BillSummary>?, val order: List<BillSummary>?, val otherBills: List<BillSummary>?,
    val trays: List<TrayRow>?, val collections: List<CollectionRow>?, val notes: Map<String, String>, val deductions: List<CollectionRow> = emptyList(),
) {
    val arrivalGroups get() = arrivals.orEmpty().groupBy { it.id }.values.toList()
    val arrivalKg get() = arrivals.orEmpty().sumOf { it.qtyMilli }
    val retailTotal get() = retail.orEmpty().sumOf { it.totalPaise }
    val orderTotal get() = order.orEmpty().sumOf { it.totalPaise }
    val otherTotal get() = otherBills.orEmpty().sumOf { it.totalPaise }
    val collectionTotal get() = collections.orEmpty().sumOf { it.amountPaise }
    /** Trays that went out (to customers or to farmers) and came back (from customers or farmers). */
    val traysOut get() = trays.orEmpty().filter { it.type == "to_customer" || it.type == "to_vendor" }.sumOf { it.qty }
    val traysIn get() = trays.orEmpty().filter { it.type == "from_customer" || it.type == "from_vendor" }.sumOf { it.qty }
}

// ------------------------------------------------------------------ what the report prints (also what the screen is built from)
sealed class RLine {
    data class Head(val text: String) : RLine()
    data class Row(val left: String, val right: String = "", val bold: Boolean = false, val sl: Int = 0, val item: String = "") : RLine()   // item: an item's SL under its group (1.1, 1.2)   // sl > 0: printed in the SL No. column
    data class Note(val text: String) : RLine()
    object Rule : RLine()
}

private fun plural(n: Int, one: String) = if (n == 1) "$n $one" else "$n ${one}s"
private fun dateDisplay(d: String) = d.split("-").reversed().joinToString("/")

fun DayReport.section(which: String): List<RLine> = buildList {
    fun missing(k: String) = add(RLine.Note(notes[k] ?: "Not available"))
    when (which) {
        "arrivals" -> {
            add(RLine.Head("ARRIVALS ENTERED"))
            if (arrivals == null) missing("arrivals") else if (arrivals.isEmpty()) add(RLine.Note("None")) else {
                arrivalGroups.forEachIndexed { gi, g ->
                    add(RLine.Row("${g[0].no} · ${g[0].farmer}", kgText(g.sumOf { it.qtyMilli }) + " kg", true, sl = gi + 1))
                    g.forEachIndexed { i, l ->
                        add(RLine.Row(l.item + (if (l.buyer.isNotBlank()) " → ${l.buyer}" else ""), if (l.valuePaise > 0) rupees(l.valuePaise) else "", item = "${gi + 1}.${i + 1}"))
                        add(RLine.Row("     ${kgText(l.qtyMilli)} kg" + (if (l.ratePaise > 0) " × ${rupees(l.ratePaise)}" else "") + (if (l.trays > 0) " · ${l.trays} trays" else "")))
                    }
                    if (g.sumOf { it.valuePaise } > 0) add(RLine.Row("   Total", rupees(g.sumOf { it.valuePaise }), true))
                }
                add(RLine.Rule); add(RLine.Row(plural(arrivalGroups.size, "arrival") + " · " + kgText(arrivalKg) + " kg", rupees(arrivals.sumOf { it.valuePaise }), true))
            }
        }
        "retail", "order", "other" -> {
            val (title, list) = when (which) { "retail" -> "RETAIL BILLS" to retail; "order" -> "ORDER BILLS" to order; else -> "OTHER BILLS (made elsewhere)" to otherBills }
            if (which == "other" && otherBills.isNullOrEmpty()) return@buildList
            add(RLine.Head(title))
            if (list == null) missing("bills") else if (list.isEmpty()) add(RLine.Note("None")) else {
                list.forEachIndexed { bi, b ->
                    add(RLine.Row("${b.no} ${b.time}", rupees(b.totalPaise), true, sl = bi + 1))
                    add(RLine.Row("  " + b.customer))
                    b.lines.forEachIndexed { i, l -> add(RLine.Row("${l.name} ${kgText(l.qtyMilli)} kg × ${rupees(l.ratePaise)}", rupees(l.netPaise), item = "${bi + 1}.${i + 1}")) }
                    add(RLine.Row("  Total", rupees(b.totalPaise), true))
                    add(RLine.Row("  Paid", rupees(b.paidPaise)))
                    add(RLine.Row("  Balance", rupees(b.balancePaise), b.balancePaise > 0))
                    add(RLine.Rule)
                }
                add(RLine.Row(plural(list.size, "bill") + " · " + kgText(list.sumOf { b -> b.lines.sumOf { it.qtyMilli } }) + " kg", rupees(list.sumOf { it.totalPaise }), true))
                add(RLine.Row("Paid", rupees(list.sumOf { it.paidPaise }), true))
                add(RLine.Row("Balance", rupees(list.sumOf { it.balancePaise }), true))
            }
        }
        "trays" -> {
            add(RLine.Head("TRAYS"))
            if (trays == null) missing("trays") else if (trays.isEmpty()) add(RLine.Note("None")) else {
                trays.forEachIndexed { i, it -> add(RLine.Row("${it.label} · ${it.party}", "${it.qty}", sl = i + 1)) }
                add(RLine.Rule); add(RLine.Row("Issued", "$traysOut", true)); add(RLine.Row("Returned / received", "$traysIn", true))
            }
        }
        "collections" -> {
            add(RLine.Head("COLLECTIONS"))
            if (collections == null) missing("collections") else if (collections.isEmpty()) add(RLine.Note("None")) else {
                collections.forEachIndexed { i, it -> add(RLine.Row("${it.no} · ${it.party} · ${it.mode.uppercase()}", rupees(it.amountPaise), sl = i + 1)) }
                add(RLine.Rule)
                collections.groupBy { it.mode }.forEach { (m, l) -> add(RLine.Row(m.uppercase(), rupees(l.sumOf { it.amountPaise }))) }
                add(RLine.Row(plural(collections.size, "receipt"), rupees(collectionTotal), true))
                if (deductions.isNotEmpty()) add(RLine.Row("Deduction (no money)", rupees(deductions.sumOf { it.amountPaise }), true))
            }
        }
    }
}

/** The whole report, for the screen's summary and for printing. */
fun DayReport.all(): List<RLine> = buildList {
    add(RLine.Row("User", name.ifBlank { username }, true)); add(RLine.Row("Date", dateDisplay(date), true)); add(RLine.Rule)
    add(RLine.Row("Arrivals", "${arrivalGroups.size} · ${kgText(arrivalKg)} kg")); add(RLine.Row("Retail bills", "${retail?.size ?: 0} · ${rupees(retailTotal)}"))
    add(RLine.Row("Order bills", "${order?.size ?: 0} · ${rupees(orderTotal)}"))
    if (!otherBills.isNullOrEmpty()) add(RLine.Row("Other bills", "${otherBills.size} · ${rupees(otherTotal)}"))
    add(RLine.Row("Trays issued", "$traysOut")); add(RLine.Row("Trays returned", "$traysIn")); add(RLine.Row("Collections", rupees(collectionTotal), true))
    for (s in listOf("arrivals", "retail", "order", "other", "trays", "collections")) { val l = section(s); if (l.isNotEmpty()) { add(RLine.Rule); addAll(l) } }
}

// ------------------------------------------------------------------ the screen
private val DeepGreen = Color(0xFF0F3D2A)
private val Mint = Color(0xFFDCEFE2)
private fun shiftDay(d: String, by: Int): String {
    val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val c = Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(Calendar.DAY_OF_MONTH, by) }
    return f.format(c.time)
}

@Composable
fun ReportScreen(vm: PosViewModel) {
    val scope = rememberCoroutineScope()
    val todayStr = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()) }
    var date by remember { mutableStateOf(todayStr) }
    var report by remember { mutableStateOf<DayReport?>(null) }
    var loading by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }

    fun load() {
        loading = true
        scope.launch {
            val notes = mutableMapOf<String, String>()
            val (user, name) = try { vm.api.me() } catch (e: Exception) { vm.username to vm.username }
            suspend fun <T> part(key: String, f: suspend () -> T): T? = try { f() } catch (e: Exception) { notes[key] = e.message ?: "Not available"; null }
            val arrivals = part("arrivals") { vm.api.arrivalsOn(date).filter { it.createdBy == user }.map { l -> l.copy(item = (vm.items.firstOrNull { it.id == l.itemId } ?: vm.items.firstOrNull { it.english.equals(l.item, true) })?.title ?: l.item) } }
            val bills = part("bills") { vm.api.billsOn(date).filter { it.by == user && it.status == "posted" }
                .map { b -> b.copy(lines = try { vm.api.invoice(b.id).lines } catch (_: Exception) { emptyList() }) } }
            val trays = part("trays") { vm.api.trayLedgerOn(date).filter { it.by == user && it.status != "reversed" } }
            val pays = part("collections") { vm.api.collectionsOn(date).filter { it.by == user && it.status != "reversed" } }
            report = DayReport(date, user, name, arrivals, bills?.filter { vm.billKind(it.no) == "retail" }, bills?.filter { vm.billKind(it.no) == "order" },
                bills?.filter { vm.billKind(it.no) !in listOf("retail", "order") }, trays, pays?.filter { it.mode != "deduction" }, notes, pays?.filter { it.mode == "deduction" }.orEmpty())
            loading = false
        }
    }
    LaunchedEffect(date) { load() }
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }

    Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = Mint, topBar = {
        Row(Modifier.fillMaxWidth().background(DeepGreen).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.screen = "home" }) { Text("← Home", color = Color.White) }
            Text("📊 My report", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(vm.printerState, color = Color(0xFFB7DCC4), fontSize = 14.sp)
        }
    }, bottomBar = {
        Surface(shadowElevation = 8.dp, color = Color.White) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(if (loading) "Loading…" else report?.let { "${it.name.ifBlank { it.username }} · ${dateDisplay(it.date)}" }.orEmpty(), Modifier.weight(1f), fontSize = 16.sp, color = Color.Gray)
                OutlinedButton({ load() }, enabled = !loading, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(12.dp)) { Text("↻ Refresh") }
                OutlinedButton({ report?.let { vm.viewDoc("MY REPORT", it.all()) } }, Modifier.height(56.dp), enabled = report != null && !loading) { Text("👁 View") }
                BigButton("🖨  Print full report", report != null && !loading) { report?.let { vm.printReport("DAILY REPORT", it.all()) } }
            }
        }
    }) { pad ->
        PullRefresh(loading || vm.refreshing, { vm.pullRefresh(); load() }, Modifier.padding(pad).fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 1100.dp).fillMaxWidth().padding(16.dp).then(Modifier), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                // day chooser
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ date = shiftDay(date, -1) }, Modifier.height(52.dp)) { Text("◀") }
                    Text(dateDisplay(date) + if (date == todayStr) "  (today)" else "", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
                    OutlinedButton({ date = shiftDay(date, 1) }, Modifier.height(52.dp), enabled = date < todayStr) { Text("▶") }
                    if (date != todayStr) TextButton({ date = todayStr }) { Text("Today") }
                }
                val r = report
                if (r == null) Text("Loading…", color = Color.Gray) else {
                    // summary cards
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SummaryCard("Arrivals", "${r.arrivalGroups.size}", "${kgText(r.arrivalKg)} kg", Color(0xFFD7EBDD), Modifier.weight(1f))
                        SummaryCard("Retail bills", "${r.retail?.size ?: 0}", rupeesSign(r.retailTotal), Color(0xFFFFE9C7), Modifier.weight(1f))
                        SummaryCard("Order bills", "${r.order?.size ?: 0}", rupeesSign(r.orderTotal), Color(0xFFD6E6F7), Modifier.weight(1f))
                        SummaryCard("Trays out / in", "${r.traysOut} / ${r.traysIn}", "", Color(0xFFE6DDF3), Modifier.weight(1f))
                        SummaryCard("Collections", "${r.collections?.size ?: 0}", rupeesSign(r.collectionTotal), Color(0xFFFBE0E0), Modifier.weight(1f))
                    }
                    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(listOf("arrivals", "retail", "order", "other", "trays", "collections")) { s ->
                            val lines = r.section(s)
                            if (lines.isNotEmpty()) SectionCard(lines) { vm.printReport(titleOf(s), listOf(RLine.Row("User", r.name.ifBlank { r.username }, true), RLine.Row("Date", dateDisplay(r.date), true), RLine.Rule) + lines) }
                        }
                    }
                }
            }
        }
        }
    }
}

private fun titleOf(s: String) = when (s) { "arrivals" -> "ARRIVAL REPORT"; "retail" -> "RETAIL BILLS REPORT"; "order" -> "ORDER BILLS REPORT"; "other" -> "BILLS REPORT"; "trays" -> "TRAY REPORT"; else -> "COLLECTION REPORT" }

@Composable
private fun SummaryCard(title: String, big: String, small: String, color: Color, modifier: Modifier) =
    Card(modifier, colors = CardDefaults.cardColors(containerColor = color), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, fontSize = 15.sp, color = Color(0xFF33443A))
            Text(big, fontSize = 28.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
            if (small.isNotEmpty()) Text(small, fontSize = 15.sp, color = Color(0xFF33443A))
        }
    }

@Composable
private fun SectionCard(lines: List<RLine>, onPrint: () -> Unit) =
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            lines.forEach { l ->
                when (l) {
                    is RLine.Head -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(l.text, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
                        OutlinedButton(onPrint, Modifier.height(44.dp)) { Text("🖨 Print") }
                    }
                    is RLine.Row -> Row(Modifier.fillMaxWidth()) {
                        if (l.sl > 0 || l.item.isNotBlank()) Text(if (l.sl > 0) "${l.sl}." else l.item, Modifier.width(48.dp), fontSize = 16.sp, color = Color.Gray)
                        Text(l.left, Modifier.weight(1f), fontSize = 16.sp, fontWeight = if (l.bold) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(l.right, fontSize = 16.sp, fontWeight = if (l.bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.End)
                    }
                    is RLine.Note -> Text(l.text, fontSize = 15.sp, color = Color.Gray)
                    RLine.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
                }
            }
        }
    }
