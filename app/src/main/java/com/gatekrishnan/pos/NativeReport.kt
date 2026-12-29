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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The web's Reports screen (finance-frontend src/veg/VegReports.jsx), native: every Vegetables report comes from the server as { title, columns, rows, totals }
// (GET /veg/reports/<key>), so one screen shows, searches, adds up, prints and exports them all, with the web's filters for each report, its views
// (day by day / combined…), a status line opening its party's Pattis or bills, and a bill line opening that bill. The menu pages that are a report
// (Farmer Patti status, Customer statement, Collection report…) open this screen on their report; Reports (/veg/reports) lists them all.

/** The menu pages that are one report of the Reports screen (Vegetables.jsx `fixed`), and the Reports list itself (key ""). */
val REPORT_PAGES = mapOf("/veg/farmer-status" to "farmerstatus", "/veg/vyapari-status" to "vyaparistatus", "/veg/all-pattis" to "allpattis", "/veg/split-pattis" to "splitpattis",
    "/veg/owner-sales" to "ownersales", "/veg/load-invoice-report" to "loadinvoices", "/veg/arrival-report" to "arrivalorder", "/veg/rate-fixing-report" to "ratefixing",
    "/veg/order-bills-report" to "orderbillsdaily", "/veg/retail-bills-report" to "retailbillsdaily", "/veg/retail-bills-list" to "retailbilllist",
    "/veg/customer-statement" to "customerstatement", "/veg/farmer-summary" to "farmersummary", "/veg/farmer-statement" to "farmerstatement",
    "/veg/credit-stopped" to "stoppedbuying", "/veg/collection-report" to "receipts", "/veg/reports" to "")

private val PAID = listOf("unpaid", "part", "paid"); private val SETTLE = listOf("pending", "partial", "paid"); private val ENTRY = listOf("submitted", "approved", "billed", "draft", "discarded")
private val STATUS_WORD = mapOf("unpaid" to "Unpaid", "part" to "Part paid", "paid" to "Paid", "pending" to "Pending", "partial" to "Part paid", "submitted" to "Submitted",
    "approved" to "Approved (not billed)", "billed" to "Billed", "draft" to "Draft", "discarded" to "Discarded", "open" to "Open", "cancelled" to "Cancelled",
    "fixed" to "Fixed (in a Patti)", "waiting" to "Waiting for Patti", "confirmed" to "Confirmed", "posted" to "Posted", "reversed" to "Reversed",
    "dispatched" to "Dispatched", "arrived" to "Arrived", "received" to "Received", "delivered" to "Delivered", "invoiced" to "Invoiced")
private val ARR = listOf("arrivals", "vendorarrivals", "itemarrivals", "shoparrivals", "arrivaltrays", "vendorbills")
private val LI = listOf("loadinvoices", "loadinvoicetotals"); private val FI = listOf("arrivalorder", "farmeritemdaily", "farmeritemtotals"); private val RF = listOf("ratefixing", "ratefixingtotals")
private val OB = listOf("orderbillsdaily", "orderbills"); private val RB = listOf("retailbillsdaily", "retailbilllist", "retailbills", "retailcashbills", "retailsalesmode")
private val VR = listOf("vehiclerent", "vehiclerentdaily")
private val PAIRS = listOf(LI, FI, RF, OB, RB, VR)
private fun pairOf(k: String) = PAIRS.firstOrNull { k in it }
private fun viewNames(p: List<String>) = when (p) {
    RB -> listOf("By date", "Each bill (all)", "Each bill to customers", "No-name sales", "By payment mode")
    OB -> listOf("By date", "Each bill"); VR -> listOf("Each load", "By date")
    FI -> listOf("In entry order (one by one)", "Farmer-wise day by day", "Combined over the days")
    else -> listOf("Day by day", "Combined over the days")
}
private val DAY_TOTALS = listOf("farmeritemdaily"); private val ONE_DAY = listOf("farmeritemdaily")
private object F {
    val item = ARR + LI + FI + RF + listOf("purchases", "quality", "stock", "allbatches", "valuation", "carryover", "wastage", "distribution", "sales", "margin")
    val vendor = ARR + LI + FI + RF + listOf("arrivalcheck", "pattisettlement", "vendoroutstanding", "purchases", "vendors", "transport", "quality", "stock", "allbatches", "collections", "trayledger", "traystatement", "farmerstatus", "farmerpattis", "allpattis", "splitpattis", "ownersales", "farmerstatement", "farmersummary")
    val customer = ARR + FI + listOf("distribution", "sales", "collections", "outstanding", "followup", "stoppedbuying", "orderbills", "orderbillsdaily", "retailbills", "retailbilllist", "retailsalesmode", "retailbillsdaily", "trays", "trayledger", "traystatement", "vyaparistatus", "vyaparidaily", "vyaparibills", "customerstatement")
    val shop = ARR + FI + listOf("distribution", "sales", "outstanding", "followup", "stoppedbuying")
    val area = ARR + FI
    val grade = LI + listOf("purchases", "quality", "stock", "allbatches")
    val letters = listOf("vyaparidaily")
    val noDates = listOf("stock", "valuation", "outstanding", "followup", "stoppedbuying", "trays", "vendoroutstanding")
    val status: Map<String, List<String>> = mapOf("purchases" to listOf("confirmed", "draft", "cancelled"), "transport" to listOf("dispatched", "arrived", "received", "cancelled"),
        "distribution" to listOf("dispatched", "delivered", "invoiced", "cancelled"), "sales" to listOf("posted", "cancelled"), "allbatches" to listOf("open", "cancelled"),
        "collections" to listOf("posted", "reversed"), "farmerpattis" to PAID, "allpattis" to PAID, "vyaparibills" to PAID, "orderbills" to PAID, "retailbills" to PAID,
        "retailbilllist" to PAID, "retailsalesmode" to PAID, "pattisettlement" to SETTLE) + RF.associateWith { listOf("fixed", "waiting") } +
        (listOf("arrivals", "vendorarrivals", "itemarrivals", "shoparrivals", "arrivaltrays") + FI).associateWith { ENTRY }
    /** A status line opens its party's Pattis or bills: report, and which id of the row. */
    val drill = mapOf("stoppedbuying" to ("customerstatement" to "customerId"), "farmerstatus" to ("farmerpattis" to "vendorId"), "vyaparistatus" to ("vyaparibills" to "customerId"),
        "vyaparidaily" to ("customerstatement" to "customerId"), "vendorarrivals" to ("arrivals" to "vendorId"), "shoparrivals" to ("arrivals" to "customerId"), "vendoroutstanding" to ("pattisettlement" to "vendorId"))
}

/** The filters of a report (the web's URL params). */
data class RepF(val from: String, val to: String, val itemId: String = "", val vendorId: String = "", val customerId: String = "", val shopNo: String = "", val area: String = "",
    val grade: String = "", val status: String = "", val company: String = "", val days: String = "3", val nameFrom: String = "", val nameTo: String = "")

/** The filters last used on each report, kept while the app runs (the web keeps them for the day). */
private val kept = mutableMapOf<String, RepF>()
private fun rToday() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun dmy(d: String) = if (d.length >= 10) d.take(10).split("-").reversed().joinToString("/") else d
private fun startFilters(key: String): RepF { val t = rToday(); return RepF(if (key in OB || key in RB || key in VR) t.take(8) + "01" else t, t) }

/** A table column: the field, its heading, its kind (text, num, qty in milli-kg, money in paise, date, pct), and optionally its own text. */
class TCol(val key: String, val label: String, val type: String = "text", val text: ((JSONObject) -> String)? = null)
private class Rep(val title: String, val cols: List<TCol>, val rows: List<JSONObject>, val totals: JSONObject?)

private val MODE_WORDS = mapOf("cash" to "Cash", "upi" to "UPI", "bank" to "Bank", "other" to "Other", "cheque" to "Cheque")
/** A cell as the web shows it: money in ₹, kg with 3 decimals, dates dd/mm/yyyy, % on percentages, payment modes in words. */
fun cell(c: TCol, o: JSONObject?): String {
    if (o == null) return ""
    c.text?.let { if (!o.has("_total")) return it(o) }
    if (!o.has(c.key) || o.isNull(c.key)) return ""
    return when (c.type) {
        "money" -> rupeesSign(o.optLong(c.key))
        "qty" -> kgText(o.optLong(c.key))
        "date" -> dmy(o.optString(c.key))
        "pct" -> o.optString(c.key) + "%"
        "num" -> o.optDouble(c.key).let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() }
        else -> o.optString(c.key).let { if (c.key == "mode") MODE_WORDS[it] ?: it else it }
    }
}
fun numeric(c: TCol) = c.type in listOf("money", "qty", "num")

/** A total line under each day (the web's withDayTotals), the grand total stays at the foot. */
private fun withDayTotals(r: Rep): List<JSONObject> {
    val keys = r.totals?.keys()?.asSequence()?.toList().orEmpty()
    val label = r.cols.firstOrNull { it.key !in listOf("date", "code") && it.type == "text" }
    val out = mutableListOf<JSONObject>()
    r.rows.groupBy { it.optString("date") }.forEach { (d, rows) ->
        out += rows
        val t = JSONObject().put("date", d).put("_dayTotal", true)
        keys.forEach { k -> t.put(k, rows.sumOf { it.optDouble(k).takeIf { v -> !v.isNaN() } ?: 0.0 }.let { v -> if (v == Math.floor(v)) v.toLong() else v }) }
        if (r.cols.any { it.key == "avgRatePaise" } && t.has("valuePaise")) { val q = t.optLong("qtyMilli"); if (q != 0L) t.put("avgRatePaise", Math.round(t.optLong("valuePaise") * 1000.0 / q)) }
        label?.let { t.put(it.key, "Total of ${dmy(d)} (${rows.size})") }
        out += t
    }
    return out
}

/** One report of the Reports screen (key), or the list of reports (key ""). Back goes to the report this one was opened from. */
@Composable
fun NativeReportScreen(vm: PosViewModel, startKey: String) {
    val stack = remember { mutableStateListOf(startKey) }
    val key = stack.last()
    androidx.activity.compose.BackHandler(stack.size > 1) { stack.removeAt(stack.lastIndex) }
    val title = REPORT_PAGES.entries.firstOrNull { it.value == startKey }?.let { pageOf(it.key) }?.let { pageTitle(it) } ?: tr("Reports")
    Frame(vm, title, wide = 1600.dp) {
        if (key.isEmpty()) ReportList(vm) { stack.add(it) }
        else androidx.compose.runtime.key(key, stack.size) {
            OneReport(vm, key, back = if (stack.size > 1) ({ stack.removeAt(stack.lastIndex) }) else null, open = { k, f -> kept[k] = f; stack.add(k) },
                switchView = { k -> stack[stack.lastIndex] = k })
        }
    }
}

@Composable
private fun ReportList(vm: PosViewModel, open: (String) -> Unit) {
    var cats by remember { mutableStateOf<List<Pair<String, List<Pair<String, String>>>>?>(null) }
    var err by remember { mutableStateOf("") }
    LaunchedEffect(vm.refreshTick) {
        try { val j = vm.api.get("/veg/reports"); val a = j.getJSONArray("categories")
            cats = (0 until a.length()).map { i -> val c = a.getJSONObject(i); val r = c.getJSONArray("reports"); c.optString("name") to (0 until r.length()).map { r.getJSONObject(it).let { x -> x.optString("key") to x.optString("title") } } } }
        catch (e: Exception) { err = e.message ?: "Could not load" }
    }
    Text(tr("Choose a report. Each one has its filters, totals, and Print, PDF and Excel."), color = Color(0xFF4A5A50))
    ErrorLine(err)
    val c = cats ?: run { if (err.isBlank()) Text(tr("Loading…")); return }
    c.chunked(3).forEach { row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            row.forEach { (name, reps) ->
                Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column(Modifier.padding(14.dp)) {
                        Text(name, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Color(0xFF0F3D2A))
                        reps.forEach { (k, t) -> Text(t, Modifier.fillMaxWidth().clickable { open(k) }.padding(vertical = 7.dp), color = Color(0xFF1565C0), fontSize = 16.sp) }
                    }
                }
            }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OneReport(vm: PosViewModel, key: String, back: (() -> Unit)?, open: (String, RepF) -> Unit, switchView: (String) -> Unit) {
    var f by remember { mutableStateOf(kept[key] ?: startFilters(key)) }
    fun set(n: RepF) { f = n; kept[key] = n }
    var rep by remember { mutableStateOf<Rep?>(null) }
    var err by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var q by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(100) }
    val oneDay = key in ONE_DAY; val dated = key !in F.noDates
    val enc = { s: String -> java.net.URLEncoder.encode(s, "UTF-8") }
    val from = if (oneDay) f.to else f.from
    val qs = "from=$from&to=${f.to}&itemId=${f.itemId}&vendorId=${f.vendorId}&customerId=${f.customerId}&shopNo=${enc(f.shopNo)}&area=${enc(f.area)}&grade=${enc(f.grade)}&status=${f.status}&companyId=${f.company}" +
        (if (key == "stoppedbuying") "&days=" + f.days.ifBlank { "3" } else "") + (if (key in F.letters) "&nameFrom=${f.nameFrom}&nameTo=${f.nameTo}" else "")
    LaunchedEffect(qs, vm.refreshTick) {
        loading = true; err = ""
        try {
            val j = vm.api.get("/veg/reports/$key?$qs")
            val ca = j.getJSONArray("columns"); val ra = j.getJSONArray("rows")
            rep = Rep(j.optString("title"), (0 until ca.length()).map { ca.getJSONObject(it).let { c -> TCol(c.optString("key"), c.optString("label"), c.optString("type")) } },
                (0 until ra.length()).map { ra.getJSONObject(it) }, j.optJSONObject("totals")); shown = 100
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = e.message ?: "Could not load" }
        loading = false
    }
    val r = rep
    // search: the rows with the words in any column; the totals then add up what is shown
    val rows = remember(r, q) { if (r == null) emptyList() else if (q.isBlank()) r.rows else r.rows.filter { x -> r.cols.any { cell(it, x).contains(q.trim(), true) } } }
    val totals = remember(r, rows, q) { if (r?.totals == null || r.totals.length() == 0) null else if (q.isBlank()) r.totals else JSONObject().also { t -> r.totals.keys().forEach { k -> t.put(k, rows.sumOf { it.optDouble(k).takeIf { v -> !v.isNaN() } ?: 0.0 }.let { v -> if (v == Math.floor(v)) v.toLong() else v }) } } }
    val all = remember(r, rows) { if (r != null && key in DAY_TOTALS && rows.isNotEmpty()) withDayTotals(Rep(r.title, r.cols, rows, r.totals)) else rows }
    val area = vm.farmers.map { it.place.trim() }.filter { it.isNotBlank() }.distinctBy { it.uppercase() }.sortedBy { it.uppercase() }
    val sub = (if (oneDay) dmy(f.to) else if (dated) (if (key == "ownersales") "Patti details during the period from ${dmy(f.from)} to ${dmy(f.to)}" else "${dmy(f.from)} to ${dmy(f.to)}") else "As of ${dmy(rToday())}") +
        (if (key in F.area && f.area.isNotBlank()) " · Area: ${f.area}" else "") + (if (key in F.letters && (f.nameFrom.isNotBlank() || f.nameTo.isNotBlank())) " · Names ${f.nameFrom.ifBlank { "A" }}–${f.nameTo.ifBlank { "Z" }}" else "")

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (back != null) OutlinedButton(back) { Text("‹ " + tr("Back")) }
        Column(Modifier.weight(1f)) {
            Text(r?.title ?: tr("Report"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F3D2A))
            Text(sub, color = Color(0xFF4A5A50))
        }
        if (loading) Text(tr("Updating…"), color = Color.Gray)
    }
    pairOf(key)?.let { p -> Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        p.forEachIndexed { i, k -> FilterChip(k == key, { if (k != key) { kept[k] = f.copy(customerId = if (k in F.customer) f.customerId else "", status = if (F.status[k] != null) f.status else ""); switchView(k) } }, { Text(tr(viewNames(p)[i])) }) }
    } }
    // the filters this report takes
    if (dated && oneDay) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        val t = rToday(); val y = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 86_400_000))
        FilterChip(f.to == t, { set(f.copy(from = t, to = t)) }, { Text(tr("Today")) }); FilterChip(f.to == y, { set(f.copy(from = y, to = y)) }, { Text(tr("Yesterday")) })
        DayPicker("Date", f.to) { set(f.copy(from = it, to = it)) }
    } else if (dated) DateRangeBar(f.from, f.to) { a, b -> set(f.copy(from = a, to = b)) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (key in F.item) Picker(tr("All vegetables"), vm.items.firstOrNull { it.id == f.itemId }?.name.orEmpty(), listOf(Item("", "", tr("All vegetables"), "", "", "")) + vm.items,
            { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.width(260.dp), code = { it.code }) { set(f.copy(itemId = it.id)) }
        if (key in F.vendor && key != "transport") Picker(tr("All farmers"), vm.farmers.firstOrNull { it.id == f.vendorId }?.label().orEmpty(),
            listOf(Party("", tr("All farmers"), "", "", "", null, true)) + vm.farmers, { it.label() }, Modifier.width(280.dp)) { set(f.copy(vendorId = it.id)) }
        if (key in F.customer) Picker(tr("All customers"), vm.customers.firstOrNull { it.id == f.customerId }?.label().orEmpty(),
            listOf(Party("", tr("All customers"), "", "", "", null)) + vm.customers, { it.label() }, Modifier.width(280.dp)) { set(f.copy(customerId = it.id)) }
        if (key in F.area) Picker(tr("All areas"), f.area, listOf("") + area, { it.ifBlank { tr("All areas") } }, Modifier.width(220.dp)) { set(f.copy(area = it)) }
        if (key in F.shop) OutlinedTextField(f.shopNo, { set(f.copy(shopNo = it.trim().take(20))) }, Modifier.width(150.dp), singleLine = true, label = { Text(tr("Shop no.")) }, keyboardOptions = NoSuggest)
        if (key in F.grade && vm.settings.grades.isNotEmpty()) Picker(tr("Quality"), f.grade, listOf("") + vm.settings.grades, { it.ifBlank { tr("All") } }, Modifier.width(180.dp)) { set(f.copy(grade = it)) }
        if (key == "stoppedbuying") Num(tr("Days without buying (more than)"), f.days, Modifier.width(260.dp), decimal = false) { set(f.copy(days = it.take(3).let { v -> if (v.isBlank()) v else minOf(365, v.toInt()).toString() })) }
        if (key in F.letters) {
            val az = ('A'..'Z').map { it.toString() }
            Picker(tr("Names from"), f.nameFrom.ifBlank { "A" }, az, { it }, Modifier.width(150.dp)) { set(f.copy(nameFrom = if (it == "A") "" else it)) }
            Picker(tr("to"), f.nameTo.ifBlank { "Z" }, az, { it }, Modifier.width(150.dp)) { set(f.copy(nameTo = if (it == "Z") "" else it)) }
        }
        F.status[key]?.let { st -> Picker(tr("Status"), f.status.let { STATUS_WORD[it] ?: it }, listOf("") + st,
            { if (it.isBlank()) tr(if (st == PAID || key == "allbatches" || key in RF) "All" else "Default") else tr(STATUS_WORD[it] ?: it) }, Modifier.width(220.dp)) { set(f.copy(status = it)) } }
        OutlinedTextField(q, { q = it }, Modifier.width(240.dp), singleLine = true, placeholder = { Text(tr("Search these rows")) }, keyboardOptions = NoSuggest)
        if (listOf(f.itemId, f.vendorId, f.customerId, f.shopNo, f.area, f.grade, f.status, f.nameFrom, f.nameTo, f.company).any { it.isNotBlank() })
            TextButton({ set(RepF(f.from, f.to)) }) { Text(tr("Clear filters")) }
    }
    ErrorLine(err)
    if (r == null) { if (err.isBlank()) Text(tr("Loading…")); return }
    val table = { ExportTable(r.title, sub, r.cols.map { it.label }, all.map { x -> r.cols.map { cell(it, x) } }, totals?.let { t -> r.cols.map { c -> if (t.has(c.key)) cell(c, t) else "" } }, r.cols.indices.filter { numeric(r.cols[it]) }.toSet()) }
    if (all.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        PrintA4Button(vm, table); ExportButtons(vm, true, table)
        val ctx = LocalContext.current
        OutlinedButton({ vm.toast = try { Export.csv(ctx, table()) + " saved in Downloads / Gate Krishnan" } catch (e: Exception) { e.message ?: "Could not save" } }) { Text("CSV") }
    }
    if (all.isEmpty()) { Text(tr(if (key == "arrivalcheck") "No faults: every arrival in these dates agrees with its bills, stock and Pattis." else "No records for these filters."), color = Color.Gray, modifier = Modifier.padding(12.dp)); return }
    val drill = F.drill[key]
    DataGrid(r.cols, all.take(shown), totals, onRow = { x: JSONObject ->
        when {
            drill != null && x.optString(drill.second).isNotBlank() -> open(drill.first, RepF(f.from, f.to).let { b -> if (drill.second == "vendorId") b.copy(vendorId = x.optString("vendorId")) else b.copy(customerId = x.optString("customerId")) })
            x.optString("invoiceNo").isNotBlank() && x.optString("id").isNotBlank() -> { vm.openInvoice(x.optString("id")) }
        }
    }.takeIf { drill != null || all.any { it.optString("invoiceNo").isNotBlank() && it.optString("id").isNotBlank() } })
    if (all.size > shown) OutlinedButton({ shown += 200 }) { Text(tr("Show more") + " (${all.size - shown})") }
}

/** The report's table: a heading row, the rows (a tap opens what the row stands for), the totals row; scrolls sideways when wide. */
@Composable
fun DataGrid(cols: List<TCol>, rows: List<JSONObject>, totals: JSONObject?, onRow: ((JSONObject) -> Unit)?, strike: (JSONObject) -> Boolean = { false },
             action: (@Composable (JSONObject) -> Unit)? = null) {
    val widths = remember(cols, rows) { cols.map { c -> (listOf(c.label.length) + rows.take(300).map { cell(c, it).length } + listOf(totals?.let { cell(c, it).length } ?: 0)).max().coerceIn(3, 40) * 11 + 26 } }
    val ownSl = cols.any { it.label.trim().lowercase().trimEnd('.') in listOf("sl", "#", "s.no", "sno") }   // the report numbers its rows itself: no SL column of ours
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp)) {
            @Composable fun line(x: JSONObject?, head: Boolean, bold: Boolean, bg: Color, click: (() -> Unit)?, sl: String = "") {
                Row(Modifier.background(bg).let { if (click != null) it.clickable { click() } else it }.padding(vertical = 7.dp)) {
                    if (!ownSl) Text(if (head) "SL" else sl, Modifier.width(56.dp), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color(0xFF4A5A50), maxLines = 1, softWrap = false)
                    cols.forEachIndexed { i, c ->
                        val s = if (head) c.label else if (ownSl && i == 0 && sl == "Total") "Total" else cell(c, x)
                        val neg = !head && c.type == "money" && (x?.optLong(c.key) ?: 0) < 0
                        Text(s, Modifier.width(widths[i].dp).padding(horizontal = 5.dp), fontSize = 15.sp, maxLines = 6, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                            textAlign = if (numeric(c)) TextAlign.End else TextAlign.Start, color = if (neg) Color(0xFFC62828) else if (head) Color(0xFF0F3D2A) else if (x != null && strike(x)) Color.Gray else Color.Black,
                            textDecoration = if (!head && x != null && c.type == "money" && strike(x)) androidx.compose.ui.text.style.TextDecoration.LineThrough else null)
                    }
                    if (action != null && !head && x != null && sl != "Total") Row(Modifier.padding(start = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) { action(x) }
                }
            }
            line(null, true, true, Color(0xFFE8F3EC), null)
            var n = 0
            rows.forEach { x ->
                val dayTotal = x.optBoolean("_dayTotal")
                if (!dayTotal) n++
                line(x, false, dayTotal, if (dayTotal) Color(0xFFFFF3C4) else if (n % 2 == 0) Color(0xFFF7FAF8) else Color.White, onRow?.let { { it(x) } }, if (dayTotal) "" else "$n")
                HorizontalDivider(color = Color(0xFFE5ECE7))
            }
            if (totals != null) line(JSONObject(totals.toString()).put("_total", true), false, true, Color(0xFFE8F3EC), null, "Total")
        }
    }
}

/** Print on A4 (the Android print screen, to any printer or Save as PDF): the same paper as the PDF button. */
@Composable
fun PrintA4Button(vm: PosViewModel, table: () -> ExportTable) {
    val ctx = LocalContext.current
    OutlinedButton({ vm.toast = try { Export.printA4(ctx, table()); "" } catch (e: Exception) { e.message ?: "Could not print" } }) { Text("🖨 " + tr("Print")) }
}

/** Opens a report of the Reports screen with these dates (the Daily summary's "Day by day (table)", a statement's report). */
fun PosViewModel.openReport(key: String, from: String, to: String) { kept[key] = RepF(from, to); error = ""; screen = "rep:$key" }
