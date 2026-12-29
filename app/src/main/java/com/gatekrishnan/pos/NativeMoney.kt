package com.gatekrishnan.pos

import androidx.compose.foundation.relocation.bringIntoViewRequester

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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The web's Money pages and the Daily summary, native (finance-frontend src/veg/VegMoney.jsx Dues / FarmerPayments / Expenses,
// VegVehicleRent.jsx, VegDailyStatement.jsx): the same server calls, columns, totals, buttons and rules.

internal val Ink = Color(0xFF0F3D2A)
internal val Muted = Color(0xFF4A5A50)
internal val Bad = Color(0xFFC62828)
internal val Good = Color(0xFF1F7A4D)
internal fun nToday() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
internal fun dmyOf(d: String) = if (d.length >= 10) d.take(10).split("-").reversed().joinToString("/") else d
internal fun JSONArray?.objs(): List<JSONObject> = if (this == null) emptyList() else (0 until length()).map { getJSONObject(it) }
internal fun JSONObject.s(k: String) = optString(k, "").let { if (it == "null") "" else it }
internal val PAY_MODES = listOf("cash" to "Cash", "upi" to "UPI", "bank" to "Bank", "other" to "Other")
internal fun modeWord(m: String) = if (m == "deduction") "Deduction" else PAY_MODES.firstOrNull { it.first == m }?.second ?: m
internal fun ruppeeText(p: Long) = rupeesSign(p)
/** Money typed as on the web (toPaise): "120", "120.50"; null when not a number. */
internal fun toPaise(s: String): Long? = s.trim().replace(",", "").takeIf { Regex("^\\d{1,9}(\\.\\d{0,2})?$").matches(it) }?.let { java.math.BigDecimal(it).movePointRight(2).toLong() }

/** The web's mayReverse: the approver; or their own entry made today; or the day-edit right on today's entry. */
internal fun PosViewModel.mayReverse(x: JSONObject) = can("vegapprove") || (x.s("by") == (rights?.username ?: username) && x.s("createdAt").take(10) >= nToday()) || (can("vegdayedit") && x.s("date") == nToday())

/** A heading with its line under it, and buttons on the right (the web's FinHead). */
@Composable
internal fun Head(title: String, sub: String = "", buttons: @Composable RowScope.() -> Unit = {}) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = Ink)
            if (sub.isNotBlank()) Text(sub, color = Muted, fontSize = 15.sp)
        }
        buttons()
    }
}

/** A figure on a card (the web's Stat). */
@Composable
internal fun Stat(label: String, value: String, hint: String = "", tone: Color = Ink, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) =
    Card(modifier.let { if (onClick != null) it.clickable { onClick() } else it }, colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Text(label, color = Muted, fontSize = 14.sp)
            Text(value, fontSize = 24.sp, fontWeight = FontWeight.Bold, color = tone)
            if (hint.isNotBlank()) Text(hint, color = Muted, fontSize = 13.sp)
        }
    }

@Composable
internal fun ModePicker(mode: String, onMode: (String) -> Unit) = Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    PAY_MODES.forEach { (k, w) -> FilterChip(mode == k, { onMode(k) }, { Text(tr(w)) }) }
}

/** Loads a server page and keeps it, reloading on pull-down and when `keys` change. */
@Composable
internal fun rememberLoad(vm: PosViewModel, vararg keys: Any?, load: suspend () -> JSONObject): Triple<JSONObject?, String, () -> Unit> {
    var data by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(*keys, tick, vm.refreshTick) {
        err = ""
        try { data = load() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = e.message ?: "Could not load" }
    }
    return Triple(data, err, { tick++ })
}

// ------------------------------------------------------------------ Daily summary

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun DailySummaryScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday()) }; var to by remember { mutableStateOf(nToday()) }
    val (d, err, _) = rememberLoad(vm, from, to) { vm.api.get("/veg/daily-statement?from=$from&to=$to") }
    val days = if (from == to) dmyOf(from) else "${dmyOf(from)} – ${dmyOf(to)}"
    val lines = remember { mutableListOf<List<String>>() }
    // a tile's press jumps to its section of the statement
    val jump = remember { mapOf("sales" to androidx.compose.foundation.relocation.BringIntoViewRequester(), "patti" to androidx.compose.foundation.relocation.BringIntoViewRequester(),
        "margin" to androidx.compose.foundation.relocation.BringIntoViewRequester(), "exp" to androidx.compose.foundation.relocation.BringIntoViewRequester(),
        "profit" to androidx.compose.foundation.relocation.BringIntoViewRequester(), "money" to androidx.compose.foundation.relocation.BringIntoViewRequester()) }
    val scope = rememberCoroutineScope()
    Frame(vm, tr("Daily summary"), wide = 1500.dp) {
        lines.clear()
        Head(tr("Daily summary"), "Profit and loss of $days: sales, what the farmers are paid on their Pattis, expenses and profit.") {
            if (d != null) { PrintA4Button(vm) { ExportTable("Daily summary", days, listOf("Particulars", "Amount ₹", "Total ₹"), lines.toList(), null, setOf(1, 2)) }
                ExportButtons(vm, true) { ExportTable("Daily summary", days, listOf("Particulars", "Amount ₹", "Total ₹"), lines.toList(), null, setOf(1, 2)) } }
            OutlinedButton({ vm.openReport("dailysummary", from, to) }) { Text(tr("Day by day (table)")) }
        }
        DateRangeBar(from, to) { a, b -> from = a; to = minOf(b, nToday()) }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val sales = d.getJSONObject("sales"); val patti = d.getJSONObject("patti"); val margin = d.getJSONObject("margin"); val exp = d.getJSONObject("expenses")
        val profit = d.getJSONObject("profit"); val waiting = d.getJSONObject("waiting"); val money = d.getJSONObject("money")
        val net = profit.optLong("netPaise")
        val C = mapOf("sales" to Color(0xFF1F6FD1), "patti" to Color(0xFFB8336A), "margin" to Color(0xFF7A3FC0), "exp" to Color(0xFFC2410C), "profit" to if (net >= 0) Color(0xFF1F7A4D) else Color(0xFFB42318), "money" to Color(0xFF0E7490))
        val byMode = money.optJSONArray("receivedByMode").objs().joinToString(" · ") { "${it.s("mode").uppercase()} ${rupeesSign(it.optLong("amountPaise"))}" }
        // the tiles: the figures at a glance, each jumps to its section
        @Composable fun Tile(to: String, label: String, value: String, sub: String, tone: Color? = null, modifier: Modifier) =
            Card(modifier.clickable { scope.launch { jump[to]?.bringIntoView() } }, colors = CardDefaults.cardColors(containerColor = Color.White), border = androidx.compose.foundation.BorderStroke(2.dp, C[to]!!)) {
                Column(Modifier.padding(12.dp)) { Text(tr(label), color = C[to]!!, fontWeight = FontWeight.Bold, fontSize = 14.sp); Text(value, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = tone ?: Color.Black)
                    if (sub.isNotBlank()) Text(sub, color = Muted, fontSize = 12.sp, maxLines = 2) } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Tile("profit", "Net profit", rupeesSign(net), if (profit.optBoolean("final")) "Final" else "Not final yet", if (net >= 0) Good else Bad, Modifier.weight(1f))
            Tile("sales", "Net sales", rupeesSign(sales.optLong("netPaise")), "${sales.optInt("bills")} bills", null, Modifier.weight(1f))
            Tile("money", "Collected", rupeesSign(money.optLong("receivedPaise")), byMode, null, Modifier.weight(1f))
            Tile("patti", "Still to pay farmers", rupeesSign(patti.optLong("duePaise")), "Patti ${rupeesSign(patti.optLong("payablePaise"))} · paid ${rupeesSign(patti.optLong("paidPaise"))}", if (patti.optLong("duePaise") > 0) Bad else null, Modifier.weight(1f))
            Tile("margin", "Margin on Patti sales", rupeesSign(margin.optLong("totalPaise")), if (margin.optLong("inPattiPaise") != 0L) "${profit.opt("marginPct")}%" else "", null, Modifier.weight(1f))
            Tile("exp", "Expenses", rupeesSign(exp.optLong("totalPaise")), "${exp.optJSONArray("heads")?.length() ?: 0} head(s)", null, Modifier.weight(1f))
            Tile("money", "Net money", rupeesSign(money.optLong("netPaise")), "in − out", if (money.optLong("netPaise") >= 0) Good else Bad, Modifier.weight(1f))
        }
        if (!profit.optBoolean("final")) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF4E0))) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Profit not final: ${rupeesSign(waiting.optLong("salesPaise"))} of sales from ${waiting.optInt("farmers")} farmer(s) still wait for a Patti. Their margin comes in when the Pattis are made.", Modifier.weight(1f), color = Color(0xFF8A4B00))
                OutlinedButton({ vm.dayFor = to; vm.error = ""; vm.screen = "ratefix" }) { Text(tr("Open Patti rate fixing")) } } }
        // the statement, line by line as the accounts write it: each deduction on its own "Less:" line in brackets, the section's result in the right column
        val fig = { p: Long, br: Boolean -> if (br || p < 0) "(${rupeesSign(Math.abs(p))})" else rupeesSign(p) }
        @Composable fun Sec(id: String, n: String, title: String) { lines += listOf("$n. $title", "", "")
            Row(Modifier.fillMaxWidth().bringIntoViewRequester(jump[id]!!).background(C[id]!!.copy(alpha = 0.12f)).padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(C[id]!!, androidx.compose.foundation.shape.CircleShape).padding(horizontal = 9.dp, vertical = 2.dp)) { Text(n, color = Color.White, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(10.dp)); Text(tr(title), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = C[id]!!) } }
        @Composable fun Row2(label: String, amt: Long? = null, tot: Long? = null, sub: String = "", less: Boolean = false, memo: Boolean = false, band: Boolean = false, big: Boolean = false, warn: Boolean = false, signed: Boolean = false) {
            val a = amt?.let { if (less) (if (it != 0L) fig(it, true) else rupeesSign(0)) else if (signed) fig(it, false) else rupeesSign(it) }.orEmpty()
            val t = tot?.let { fig(it, false) }.orEmpty()
            lines += listOf((if (less) "Less: " else if (memo) "   " else "") + label, a, t)
            Row(Modifier.fillMaxWidth().background(if (band) Color(0xFFF2F6F3) else Color.Transparent).padding(start = if (memo) 28.dp else 10.dp, end = 10.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row { if (less) Text(tr("Less:") + " ", color = Bad, fontWeight = FontWeight.Bold); Text(tr(label), fontSize = if (memo) 13.sp else if (big) 19.sp else 16.sp, color = if (memo) Muted else Color.Black, fontWeight = if (band || big) FontWeight.Bold else FontWeight.Normal) }
                    if (sub.isNotBlank()) Text(sub, color = Muted, fontSize = 13.sp) }
                Text(a, Modifier.width(180.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End, color = if (less) Bad else if (memo) Muted else Color.Black, fontSize = if (memo) 13.sp else 16.sp)
                Text(t, Modifier.width(200.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Bold, fontSize = if (big) 21.sp else 16.sp,
                    color = if (tot != null && (tot < 0 || warn)) Bad else if ((tot ?: 0) > 0 && band) Good else Color.Black)
            }
            HorizontalDivider(color = Color(0x10000000)) }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(12.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) { Text(tr("Particulars"), Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Muted)
                Text(tr("Amount ₹"), Modifier.width(180.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Bold, color = Muted); Text(tr("Total ₹"), Modifier.width(200.dp), textAlign = androidx.compose.ui.text.style.TextAlign.End, fontWeight = FontWeight.Bold, color = Muted) }
            Sec("sales", "A", "Sales")
            Row2("Billing (arrival bills)", sales.optLong("billingPaise")); Row2("Retail bills", sales.optLong("retailPaise"))
            if (sales.optLong("orderPaise") != 0L) Row2("Order bills", sales.optLong("orderPaise"), sub = "no farmer or Patti behind them")
            Row2("Total sales (${sales.optInt("bills")} bills)", tot = sales.optLong("totalPaise"))
            Row2("goods returned", sales.optLong("returnsPaise"), less = true)
            if (sales.optLong("lessPaise") != 0L) Row2("less given on the bills (vegetable-wise less / deduction)", sales.optLong("lessPaise"), less = true)
            Row2("Net sales", tot = sales.optLong("netPaise"), band = true)
            Sec("patti", "B", "Farmers' Pattis (${patti.optInt("count")} Pattis, ${patti.optInt("farmers")} farmers)")
            Row2("Farmers' goods", patti.optLong("goodsPaise")); Row2("commission (ours)", patti.optLong("commissionPaise"), less = true)
            Row2("charges recovered (freight, cooly, …)", patti.optLong("chargesPaise"), less = true)
            patti.optLong("roundOffPaise").let { if (it != 0L) Row2(if (it > 0) "rounded to the rupee" else "Add: rounded to the rupee", Math.abs(it), less = it > 0) }
            Row2("Patti to pay the farmers", tot = patti.optLong("payablePaise"))
            if (patti.optLong("advancePaise") != 0L) Row2("advance taken back", patti.optLong("advancePaise"), less = true)
            Row2("paid so far", patti.optLong("paidPaise"), less = true)
            Row2("Still to pay the farmers (${patti.optInt("closed")} of ${patti.optInt("count")} Pattis closed)", tot = patti.optLong("duePaise"), band = true, warn = patti.optLong("duePaise") > 0)
            Sec("margin", "C", "Our margin on the sales in Pattis")
            Row2("Sales of the goods in these Pattis", margin.optLong("inPattiPaise"))
            if (margin.optLong("lessPaise") != 0L) Row2("less given on the bills", margin.optLong("lessPaise"), less = true)
            Row2("Patti to pay the farmers", patti.optLong("payablePaise"), less = true)
            Row2("Margin", tot = margin.optLong("totalPaise"), band = true)
            Row2("made of: rate difference (sold above the Patti rate)", margin.optLong("rateDiffPaise"), memo = true, signed = true)
            Row2("made of: commission", margin.optLong("commissionPaise"), memo = true, signed = true); Row2("made of: charges recovered", margin.optLong("chargesPaise"), memo = true, signed = true)
            if (margin.optLong("roundOffPaise") != 0L) Row2("made of: Patti round-off", margin.optLong("roundOffPaise"), memo = true, signed = true)
            if (margin.optLong("lessPaise") != 0L) Row2("made of: less given on the bills", -margin.optLong("lessPaise"), memo = true, signed = true)
            Sec("exp", "D", "Expenses")
            val heads = exp.optJSONArray("heads").objs()
            if (heads.isEmpty()) Row2("No expenses entered.") else heads.forEach { Row2(it.s("head"), it.optLong("amountPaise")) }
            Row2("Total expenses", tot = exp.optLong("totalPaise"), band = true)
            Sec("profit", "E", "Net profit")
            Row2("Margin on the sales in Pattis (C)", margin.optLong("totalPaise"), signed = true); Row2("expenses (D)", exp.optLong("totalPaise"), less = true)
            Row2("Net profit" + if (profit.optBoolean("final")) " · final" else " · not final yet", tot = net, band = true, big = true)
            if (!profit.optBoolean("final")) Row2("Sales still waiting for a Patti (${waiting.optInt("farmers")} farmers), not in the margin yet", waiting.optLong("salesPaise"), memo = true)
            if (sales.optLong("orderPaise") != 0L) Row2("Order bills are not in the margin (no Patti cost behind them)", memo = true)
            Sec("money", "F", "Money in and out")
            Row2("Collected from customers", money.optLong("receivedPaise"), sub = byMode)
            if (money.optLong("deductionsPaise") != 0L) Row2("Deductions given (no money)", money.optLong("deductionsPaise"), memo = true)
            Row2("paid to farmers (on Pattis)", money.optLong("paidFarmersPaise"), less = true)
            if (money.optLong("paidOtherPaise") != 0L) Row2("other payments (advances, transport, …)", money.optLong("paidOtherPaise"), less = true)
            Row2("expenses paid", money.optLong("expensesPaise"), less = true)
            Row2("Net money of these days", tot = money.optLong("netPaise"), band = true, big = true)
        } }
    }
}

// ------------------------------------------------------------------ Dues

@Composable
fun DuesScreen(vm: PosViewModel) {
    var tab by remember { mutableStateOf("customers") }
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/dues") }
    var pay by remember { mutableStateOf<JSONObject?>(null) }
    val inn = tab == "customers"
    val mayIn = vm.can("veg") || vm.can("vegsell") || vm.can("vegcollect"); val mayOut = vm.can("veg") || vm.can("vegpurchase")
    Frame(vm, tr("Dues"), wide = 1500.dp) {
        Head(tr("Dues"), "Balances are worked out from the invoices, Pattis, returns and payments every time.")
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val t = d.getJSONObject("totals")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat(tr("Customers owe us"), rupeesSign(t.optLong("receivablePaise")), tone = Bad, modifier = Modifier.weight(1f))
            Stat(tr("We owe vendors"), rupeesSign(t.optLong("vendorsPaise")), modifier = Modifier.weight(1f))
            Stat(tr("We owe transport"), rupeesSign(t.optLong("transportPaise")), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("customers" to "Customers", "vendors" to "Vendors", "transport" to "Transport").forEach { (k, w) -> FilterChip(tab == k, { tab = k }, { Text(tr(w) + " (${d.optJSONArray(k)?.length() ?: 0})") }) }
        }
        val rows = d.optJSONArray(tab).objs()
        val cols = listOf(TCol("name", if (inn) "Customer" else "Name", text = { p -> listOf(p.s("shopNo"), p.s("name")).filter { it.isNotBlank() }.joinToString(" · ") + if (p.s("place").isNotBlank()) " (${p.s("place")})" else "" }),
            TCol("phone", "Phone")) + (if (tab == "transport") emptyList() else listOf(TCol("trays", "Trays", "num"))) +
            listOf(TCol("duePaise", if (inn) "Owes" else "We owe", "money", text = { p -> p.optLong("duePaise").let { if (it < 0) "Advance " + rupeesSign(-it) else rupeesSign(it) } }))
        val total = JSONObject().put("duePaise", rows.sumOf { it.optLong("duePaise") }).also { if (tab != "transport") it.put("trays", rows.sumOf { r -> r.optLong("trays") }) }
        val table = { ExportTable("Dues · ${tab.replaceFirstChar { it.uppercase() }}", "${dmyOf(nToday())} · ${rows.size}", cols.map { it.label }, rows.map { x -> cols.map { cell(it, x) } }, cols.map { c -> if (total.has(c.key)) cell(c, total.put("_total", true)) else "" }, cols.indices.filter { numeric(cols[it]) }.toSet()) }
        if (rows.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PrintA4Button(vm, table); ExportButtons(vm, true, table) }
        if (rows.isEmpty()) Text(tr("Nothing is due."), color = Muted)
        else DataGrid(cols, rows, total, onRow = { p -> vm.openParty(p.s("id")) }, action = { p ->
            if (p.optLong("duePaise") > 0 && (if (inn) mayIn else mayOut)) Button({ pay = p }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(tr(if (inn) "Receive" else "Pay")) }
        })
    }
    pay?.let { p -> PayDialog(vm, p, if (inn) "in" else "out", p.optLong("duePaise"), onClose = { pay = null }) { pay = null; reload() } }
}

/** The web's PaySheet: money received from a customer or paid to a farmer / transport company, up to what is owed (the approver may record the extra as an advance);
 *  a customer's receipt may carry a deduction (who may deduct on that date: vm.mayDeductOn). */
@Composable
fun PayDialog(vm: PosViewModel, party: JSONObject, kind: String, max: Long, pattiId: String = "", invoiceId: String = "", onClose: () -> Unit, onDone: () -> Unit) {
    val inn = kind == "in"; val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf(if (max > 0) java.math.BigDecimal(max).movePointLeft(2).stripTrailingZeros().toPlainString() else "") }
    var mode by remember { mutableStateOf("cash") }; var date by remember { mutableStateOf(nToday()) }
    var reference by remember { mutableStateOf("") }; var deduction by remember { mutableStateOf("") }; var advance by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val rid = remember { "pos-" + System.currentTimeMillis() + "-" + (1000..9999).random() }
    val customer = inn && pattiId.isBlank() && invoiceId.isBlank() && (party.s("kind") == "customer" || party.has("trays"))
    val mayDeduct = customer && vm.mayDeductOn(date)
    val dd = if (mayDeduct && deduction.isNotBlank()) toPaise(deduction) else 0L
    val p = if (amount.isNotBlank()) toPaise(amount) else if (dd != null && dd > 0) 0L else null
    val over = p != null && (p + (dd ?: 0)) > max
    AlertDialog(onDismissRequest = onClose, title = { Text((if (inn) "Receive from " else "Pay ") + party.s("name")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text((if (inn) "Still to pay: " else "We owe: ") + rupeesSign(max), fontWeight = FontWeight.Bold)
            Num(tr("Amount (₹)"), amount, Modifier.fillMaxWidth()) { amount = it }
            if (mayDeduct) Num(tr("Deduction (₹, optional)"), deduction, Modifier.fillMaxWidth()) { deduction = it }
            ModePicker(mode) { mode = it }
            DayPicker("Date", date) { date = minOf(it, nToday()) }
            OutlinedTextField(reference, { reference = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reference (UPI / cheque)")) }, keyboardOptions = NoSuggest)
            if (over && (dd ?: 0) > 0) Text(tr("Money and deduction together are more than is owed."), color = Bad)
            else if (over) { if (vm.can("vegapprove")) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(advance, { advance = it }); Text(tr("Record the extra as an advance")) } else Text(tr("That is more than is owed."), color = Bad) }
            ErrorLine(err)
        } },
        confirmButton = { Button({
            busy = true; err = ""
            scope.launch {
                try {
                    if ((dd ?: 0) > 0) vm.api.send("/veg/payments/day-collection", "POST", JSONObject().put("date", date).put("mode", mode).put("reference", reference).put("note", "Receipt").put("requestId", rid)
                        .put("rows", JSONArray().put(JSONObject().put("partyId", party.s("id")).put("amount", if ((p ?: 0) > 0) amount else "").put("deduction", deduction))))
                    else { val r = vm.api.send("/veg/payments", "POST", JSONObject().put("kind", kind).put("partyId", party.s("id")).put("amount", amount).put("mode", mode).put("date", date)
                        .put("reference", reference).put("note", "").put("advance", advance).put("requestId", rid).also { if (pattiId.isNotBlank()) it.put("pattiId", pattiId); if (invoiceId.isNotBlank()) it.put("invoiceId", invoiceId) }); vm.toast = "${r.s("no")} · ${rupeesSign(r.optLong("amountPaise"))}" }
                    onDone()
                } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false }
            }
        }, enabled = !busy && dd != null && (p ?: 0) + (dd ?: 0) > 0 && !(over && ((dd ?: 0) > 0 || !advance))) { Text(if (busy) "Saving…" else if (inn) "Save receipt" else "Save payment") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

// ------------------------------------------------------------------ Farmer payments

@Composable
fun FarmerPaymentsScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday()) }; var to by remember { mutableStateOf(nToday()) }
    var q by remember { mutableStateOf("") }; var showRev by remember { mutableStateOf(false) }
    val (d, err, reload) = rememberLoad(vm, from, to) { vm.api.get("/veg/payments?from=$from&to=$to&kind=out") }
    var edit by remember { mutableStateOf<JSONObject?>(null) }; var rev by remember { mutableStateOf<JSONObject?>(null) }
    Frame(vm, tr("Farmer payments"), wide = 1500.dp) {
        Head(tr("Farmer payments"), "Every payment made to a farmer. Edit a wrong amount, date or mode, or delete (reverse) it, with a reason.")
        DateRangeBar(from, to) { a, b -> from = a; to = b }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.width(360.dp), singleLine = true, placeholder = { Text(tr("Farmer, payment no., amount…")) }, keyboardOptions = NoSuggest)
            Row(Modifier.clickable { showRev = !showRev }, verticalAlignment = Alignment.CenterVertically) { Checkbox(showRev, { showRev = it }); Text(tr("Show deleted")) }
        }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val rows = d.optJSONArray("payments").objs().filter { it.s("kind") == "out" && !it.optBoolean("expense") && it.s("partyKind") == "supplier" && (showRev || it.s("status") == "posted") }
            .filter { p -> words.isEmpty() || words.all { w -> listOf(p.s("party"), p.s("shopNo"), p.s("no"), p.s("pattiNo"), p.s("pattiDate"), p.s("reference"), p.s("note"), modeWord(p.s("mode")), (p.optLong("amountPaise") / 100.0).toString()).joinToString(" ").lowercase().contains(w) } }
        val live = rows.filter { it.s("status") == "posted" }
        Text("${live.size} payments · ${rupeesSign(live.sumOf { it.optLong("amountPaise") })}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
        val cols = listOf(TCol("date", "Date", "date"), TCol("no", "No."), TCol("party", "Farmer", text = { listOf(it.s("shopNo"), it.s("party")).filter { s -> s.isNotBlank() }.joinToString(" · ") }),
            TCol("pattiNo", "Patti", text = { if (it.s("pattiNo").isBlank()) "–" else it.s("pattiNo") + " · " + dmyOf(it.s("pattiDate")) }),
            TCol("mode", "Mode", text = { modeWord(it.s("mode")) + if (it.s("reference").isNotBlank()) " · " + it.s("reference") else "" }),
            TCol("amountPaise", "Paid", "money"), TCol("note", "Note"), TCol("by", "Added by"), TCol("status", "Status", text = { it.s("status").replaceFirstChar { c -> c.uppercase() } }))
        if (rows.isEmpty()) Text(tr("No farmer payment in these dates."), color = Muted)
        else DataGrid(cols, rows, null, null, strike = { it.s("status") != "posted" }, action = { p ->
            if (p.s("status") == "posted" && vm.mayReverse(p)) {
                if (!p.optBoolean("advance") && p.s("partyId").isNotBlank()) OutlinedButton({ edit = p }) { Text(tr("Edit")) }
                OutlinedButton({ rev = p }) { Text(tr("Delete")) }
            }
        })
    }
    edit?.let { p -> EditPaymentDialog(vm, p, { edit = null }) { edit = null; reload() } }
    rev?.let { p -> ReasonDialog("Delete ${p.s("no")}?", "${p.s("party")} · ${rupeesSign(p.optLong("amountPaise"))} · the payment is cancelled and the amount goes back onto the farmer's balance. It stays in the history, marked reversed.",
        "Why?", "Delete payment", true, { rev = null }) { reason -> vm.api.send("/veg/payments/${p.s("id")}/reverse", "POST", JSONObject().put("reason", reason)); vm.toast = "Deleted"; rev = null; reload() } }
}

/** The web's EditPaymentSheet: amount, date, mode, reference and note put right, with a reason. */
@Composable
fun EditPaymentDialog(vm: PosViewModel, p: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var amount by remember { mutableStateOf(java.math.BigDecimal(p.optLong("amountPaise")).movePointLeft(2).stripTrailingZeros().toPlainString()) }
    var date by remember { mutableStateOf(p.s("date")) }; var mode by remember { mutableStateOf(p.s("mode")) }
    var reference by remember { mutableStateOf(p.s("reference")) }; var note by remember { mutableStateOf(p.s("note")) }; var reason by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onClose, title = { Text("Change payment ${p.s("no")}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${p.s("party")}${if (p.s("pattiNo").isNotBlank()) " · " + p.s("pattiNo") else ""} · was ${rupeesSign(p.optLong("amountPaise"))}. To delete it, use Delete.", color = Muted)
            Num(tr("Amount (₹)"), amount, Modifier.fillMaxWidth()) { amount = it }
            DayPicker("Date", date) { date = minOf(it, nToday()) }
            ModePicker(mode) { mode = it }
            OutlinedTextField(reference, { reference = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reference (UPI / cheque)")) }, keyboardOptions = NoSuggest)
            OutlinedTextField(note, { note = it.take(150) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest)
            OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Why is it changed?")) }, keyboardOptions = NoSuggest)
            ErrorLine(err)
        } },
        confirmButton = { Button({
            if (reason.trim().length < 3) { err = "Say why it is changed"; return@Button }
            busy = true
            scope.launch { try { vm.api.send("/veg/payments/${p.s("id")}", "PUT", JSONObject().put("amount", amount).put("date", date).put("mode", mode).put("reference", reference).put("note", note).put("reason", reason)); vm.toast = "${p.s("no")} changed"; onDone() }
                catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } }
        }, enabled = !busy) { Text(if (busy) "Saving…" else "Save change") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

// ------------------------------------------------------------------ Expenses

@Composable
fun ExpensesScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday().take(8) + "01") }; var to by remember { mutableStateOf(nToday()) }; var category by remember { mutableStateOf("") }
    val (d, err, reload) = rememberLoad(vm, from, to, category) { vm.api.get("/veg/expenses?from=$from&to=$to&category=${java.net.URLEncoder.encode(category, "UTF-8")}") }
    var add by remember { mutableStateOf(false) }; var payRent by remember { mutableStateOf(false) }; var rev by remember { mutableStateOf<JSONObject?>(null) }
    Frame(vm, tr("Expenses"), wide = 1500.dp) {
        val t = d?.optJSONObject("totals")
        Head(tr("Expenses"), if (t == null) "" else rupeesSign(t.optLong("amountPaise")) + " · " + t.optJSONArray("byCategory").objs().joinToString(" · ") { "${it.s("category")} ${rupeesSign(it.optLong("amountPaise"))}" }) {
            if (vm.can("veg") && d != null) Button({ add = true }) { Text(tr("+ Add expense")) }
            if (listOf("veg", "vegpurchase", "vegcounter", "vegdesk", "vegcollect", "vegapprove").any { vm.can(it) }) OutlinedButton({ payRent = true }) { Text(tr("Pay vehicle rent")) }
        }
        DateRangeBar(from, to) { a, b -> from = a; to = b }
        val cats = d?.optJSONArray("categories")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        if (cats.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(category == "", { category = "" }, { Text(tr("All")) }); cats.forEach { c -> FilterChip(category == c, { category = c }, { Text(c) }) }
        }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val rows = d.optJSONArray("expenses").objs()
        val cols = listOf(TCol("date", "Date", "date"), TCol("no", "No."), TCol("category", "Category"), TCol("payee", "Paid to"), TCol("mode", "Mode", text = { modeWord(it.s("mode")) }),
            TCol("note", "Note"), TCol("amountPaise", "Amount", "money"), TCol("status", "Status", text = { it.s("status").replaceFirstChar { c -> c.uppercase() } }))
        val total = JSONObject().put("amountPaise", t?.optLong("amountPaise") ?: 0)
        val table = { ExportTable("Expenses", "${dmyOf(from)} to ${dmyOf(to)}", cols.map { it.label }, rows.map { x -> cols.map { cell(it, x) } }, cols.map { c -> if (total.has(c.key)) cell(c, JSONObject(total.toString()).put("_total", true)) else "" }, cols.indices.filter { numeric(cols[it]) }.toSet()) }
        if (rows.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PrintA4Button(vm, table); ExportButtons(vm, true, table) }
        if (rows.isEmpty()) Text(tr("No expenses in these days."), color = Muted)
        else DataGrid(cols, rows, total, null, strike = { it.s("status") != "posted" }, action = { x ->
            if (x.s("status") == "posted" && (vm.can("veg") || vm.can("vegapprove")) && vm.mayReverse(x)) OutlinedButton({ rev = x }) { Text(tr("Reverse")) }
        })
        if (add) ExpenseDialog(vm, cats, { add = false }) { add = false; reload() }
        if (payRent) PayRentDialog(vm, { payRent = false }) { payRent = false; reload() }
    }
    rev?.let { x -> ReasonDialog("Reverse ${x.s("no")}?", "${x.s("category")} · ${rupeesSign(x.optLong("amountPaise"))}", "Why?", "Reverse expense", true, { rev = null }) { reason ->
        vm.api.send("/veg/expenses/${x.s("id")}/reverse", "POST", JSONObject().put("reason", reason)); vm.toast = "Reversed"; rev = null; reload() } }
}

@Composable
private fun ExpenseDialog(vm: PosViewModel, cats: List<String>, onClose: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope(); val rid = remember { "pos-" + System.currentTimeMillis() }
    var category by remember { mutableStateOf("") }; var amount by remember { mutableStateOf("") }; var mode by remember { mutableStateOf("cash") }
    var date by remember { mutableStateOf(nToday()) }; var payee by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Add expense")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { cats.forEach { c -> FilterChip(category == c, { category = c }, { Text(c) }) } }
            Num(tr("Amount (₹)"), amount, Modifier.fillMaxWidth()) { amount = it }
            ModePicker(mode) { mode = it }
            DayPicker("Date", date) { date = minOf(it, nToday()) }
            OutlinedTextField(payee, { payee = it.take(80) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Paid to")) }, keyboardOptions = NoSuggest)
            OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest)
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""
            scope.launch { try { val x = vm.api.send("/veg/expenses", "POST", JSONObject().put("date", date).put("category", category).put("amount", amount).put("mode", mode).put("payee", payee).put("note", note).put("requestId", rid))
                vm.toast = "${x.s("no")} · ${rupeesSign(x.optLong("amountPaise"))}"; onDone() } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } }
        }, enabled = !busy && (toPaise(amount) ?: 0) > 0 && category.isNotBlank()) { Text(if (busy) "Saving…" else "Save expense") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

// ------------------------------------------------------------------ Vehicle rent

@Composable
fun VehicleRentScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday().take(8) + "01") }; var to by remember { mutableStateOf(nToday()) }; var show by remember { mutableStateOf("") }
    val (d, err, reload) = rememberLoad(vm, from, to) { vm.api.get("/veg/vehicle-rent?from=$from&to=$to&date=${nToday()}") }
    val may = listOf("veg", "vegpurchase", "vegcounter", "vegdesk", "vegcollect", "vegapprove").any { vm.can(it) }
    var payRent by remember { mutableStateOf(false) }
    Frame(vm, tr("Vehicle rent"), wide = 1500.dp) {
        Head(tr("Vehicle rent"), "Set the rent of each load. It is paid from Money → Expenses → Pay vehicle rent.") { if (may) OutlinedButton({ payRent = true }) { Text(tr("Pay vehicle rent")) } }
        DateRangeBar(from, to) { a, b -> from = a; to = b }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("due" to "Rent due", "paid" to "Paid", "none" to "No rent set", "" to "All loads").forEach { (k, w) -> FilterChip(show == k, { show = k }, { Text(tr(w)) }) } }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val t = d.getJSONObject("totals"); val cash = d.getJSONObject("retailCash")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat(tr("Rent"), rupeesSign(t.optLong("rentPaise")), modifier = Modifier.weight(1f)); Stat(tr("Paid"), rupeesSign(t.optLong("paidPaise")), tone = Good, modifier = Modifier.weight(1f))
            Stat(tr("Due"), rupeesSign(t.optLong("duePaise")), tone = if (t.optLong("duePaise") > 0) Bad else Ink, modifier = Modifier.weight(1f))
            Stat(tr("Retail cash left today"), rupeesSign(cash.optLong("availablePaise")), "received ${rupeesSign(cash.optLong("receivedPaise"))} · used for rent ${rupeesSign(cash.optLong("usedPaise"))}", Good, Modifier.weight(1f))
        }
        val rows = d.optJSONArray("rows").objs().filter { r -> val g = r.optJSONObject("group"); when (show) { "due" -> r.optLong("duePaise") > 0; "paid" -> r.optLong("rentPaise") > 0 && r.optLong("duePaise") == 0L
            "none" -> r.optLong("rentPaise") == 0L && !(g != null && g.optLong("rentPaise") > 0); else -> true } }
        val cols = listOf(TCol("date", "Date", "date"), TCol("no", "Load invoice", text = { it.s("no") + if (it.s("loadNo").isNotBlank()) " · " + it.s("loadNo") else "" }), TCol("vehicle", "Vehicle", text = { it.s("vehicle").ifBlank { "–" } }),
            TCol("boxes", "Boxes", "num"), TCol("rentPaise", "Rent", "money", text = { r -> val g = r.optJSONObject("group"); if (r.optLong("rentPaise") != 0L) rupeesSign(r.optLong("rentPaise")) + (g?.optJSONArray("nos")?.length()?.let { " · $it loads" } ?: "") else if (g != null && g.s("rentOn").isNotBlank()) "with " + g.s("rentOn") else "not set" }),
            TCol("paidPaise", "Paid", "money", text = { if (it.optLong("paidPaise") != 0L) rupeesSign(it.optLong("paidPaise")) else "–" }),
            TCol("duePaise", "Due", "money", text = { r -> if (r.optLong("duePaise") != 0L) rupeesSign(r.optLong("duePaise")) else if (r.optJSONObject("group")?.s("rentOn")?.isNotBlank() == true) "–" else if (r.optLong("rentPaise") != 0L) "Paid" else "–" }))
        if (rows.isEmpty()) Text(tr(if (show == "due") "No rent is due." else "No loads here."), color = Muted)
        // a load opens its Load invoice, where its rent is set (whole load or each vegetable) as on the web's Set rent
        else DataGrid(cols, rows, null, onRow = { r -> vm.openLoadId = r.s("id"); vm.error = ""; vm.screen = "loads" }, action = { r ->
            if (may) Button({ vm.openLoadId = r.s("id"); vm.error = ""; vm.screen = "loads" }) { Text(tr(if (r.optLong("rentPaise") != 0L || (r.optJSONObject("group")?.optLong("rentPaise") ?: 0) > 0) "Change rent" else "Set rent")) }
        })
    }
    if (payRent) PayRentDialog(vm, { payRent = false }) { payRent = false; reload() }
}

/** Money → Expenses → Pay vehicle rent: each vehicle with the rent due on all its loads together; one payment, shared over its loads oldest first,
 *  by cash from the day's retail cash sales, UPI, bank or other. */
@Composable
fun PayRentDialog(vm: PosViewModel, onClose: () -> Unit, onDone: () -> Unit) {
    val t = nToday(); val from = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(System.currentTimeMillis() - 365L * 86_400_000))
    val (d, err0, _) = rememberLoad(vm) { vm.api.get("/veg/vehicle-rent?from=$from&to=$t&date=$t") }
    var v by remember { mutableStateOf<JSONObject?>(null) }
    var amount by remember { mutableStateOf("") }; var mode by remember { mutableStateOf("cash") }; var useRetail by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Pay vehicle rent")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            ErrorLine(err0)
            val cash = d?.optJSONObject("retailCash")
            if (d == null) Text(tr("Loading…"))
            else if (v == null) {
                val rows = d.optJSONArray("vehicles").objs().filter { it.optLong("duePaise") > 0 }
                if (rows.isEmpty()) Text(tr("No rent is due. Set the rent of a load on the Vehicle rent page first."), color = Muted)
                else { Text("The rent of the same vehicle is added together. Choose the vehicle to pay. Retail cash left today ${rupeesSign(cash?.optLong("availablePaise") ?: 0)}", color = Muted)
                    rows.forEach { x -> OutlinedButton({ v = x; amount = java.math.BigDecimal(x.optLong("duePaise")).movePointLeft(2).stripTrailingZeros().toPlainString() }, Modifier.fillMaxWidth()) {
                        Text("${x.s("vehicle")} · ${x.optInt("loads")} loads", Modifier.weight(1f)); Text("due " + rupeesSign(x.optLong("duePaise")), fontWeight = FontWeight.Bold) } } }
            } else {
                Text("${v!!.s("vehicle")} · due ${rupeesSign(v!!.optLong("duePaise"))}", fontWeight = FontWeight.Bold)
                Num(tr("Amount (₹)"), amount, Modifier.fillMaxWidth()) { amount = it }
                ModePicker(mode) { mode = it }
                if (mode == "cash") Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(useRetail, { useRetail = it }); Text("From today's retail cash sales (left ${rupeesSign(cash?.optLong("availablePaise") ?: 0)})") }
                ErrorLine(err)
            }
        } },
        confirmButton = { if (v != null) Button({ busy = true; err = ""
            scope.launch { try { vm.api.send("/veg/vehicle-rent/pay", "POST", JSONObject().put("vehicle", v!!.s("vehicle")).put("date", t).put("amount", amount).put("mode", mode).put("fromRetailCash", mode == "cash" && useRetail))
                vm.toast = "Rent paid"; onDone() } catch (e: Exception) { err = e.message ?: "Could not pay"; busy = false } }
        }, enabled = !busy && (toPaise(amount) ?: 0) > 0) { Text(if (busy) "Paying…" else "Pay rent") } },
        dismissButton = { TextButton(onClose) { Text("Close") } })
}
