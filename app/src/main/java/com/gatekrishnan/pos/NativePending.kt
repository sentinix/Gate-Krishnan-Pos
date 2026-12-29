package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

// The web's Pending Pattis (finance-frontend src/veg/VegPendingPattis.jsx: Patti not made yet, Patti made not paid, Double entries with Double bills,
// Pay farmers) and paying farmers (VegFarmerPay.jsx: PayFarmerSheet, FarmerPayout, PayoutSlip), native.

internal fun rid() = "r" + System.currentTimeMillis().toString(36) + (100000..999999).random().toString(36)
internal fun rupeeField(p: Long) = java.math.BigDecimal(p).movePointLeft(2).stripTrailingZeros().toPlainString()
/** "" is 0; not an amount is null (the web's paiseOf). */
internal fun paiseOf(v: String?) = if (v.isNullOrBlank()) 0L else toPaise(v)
/** One amount over the Pattis, oldest first, each up to its balance (the web's spread). */
internal fun spread(pattis: List<JSONObject>, paise: Long): Map<String, String> { var left = paise; val out = mutableMapOf<String, String>()
    pattis.forEach { x -> val a = minOf(left, x.optLong("balancePaise")); if (a > 0) out[x.s("id")] = rupeeField(a); left -= a }; return out }

@Composable
fun PendingPattisScreen(vm: PosViewModel) {
    var tab by remember { mutableStateOf("notmade") }
    val mayPay = vm.can("veg") || vm.can("vegpurchase")
    Frame(vm, tr("Pending Pattis"), wide = 1600.dp) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            (listOf("notmade" to "Patti not made yet", "unpaid" to "Patti made, not paid", "double" to "Double entries") + if (mayPay) listOf("pay" to "Pay farmers") else emptyList())
                .forEach { (k, w) -> FilterChip(tab == k, { tab = k }, { Text(tr(w)) }) }
        }
        androidx.compose.runtime.key(tab) {
            when (tab) { "notmade" -> NotMade(vm); "unpaid" -> MadeNotPaid(vm); "double" -> DoubleEntries(vm)
                else -> { Head(tr("Pay farmers"), "Pay one farmer over all their Pattis, or many farmers in one go."); FarmerPayout(vm) } }
        }
    }
}

// ------------------------------------------------------------------ Patti not made yet

@Composable
private fun ColumnScope.NotMade(vm: PosViewModel) {
    var find by remember { mutableStateOf("") }
    val mayMark = listOf("veg", "vegpurchase", "vegapprove").any { vm.can(it) }; val mayPay = vm.can("veg") || vm.can("vegpurchase")
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/pending-pattis/not-made") }
    val (pay, _, payReload) = rememberLoad(vm) { if (mayPay) vm.api.get("/veg/farmer-payout") else JSONObject().put("farmers", JSONArray()) }
    var payId by remember { mutableStateOf<String?>(null) }; var mark by remember { mutableStateOf<Pair<JSONObject, JSONObject>?>(null) }
    val oldOf = pay?.optJSONArray("farmers").objs().filter { it.optLong("openingPaise") > 0 }.associateBy { it.s("id") }
    val t = find.trim().lowercase()
    val all = d?.optJSONArray("farmers").objs()
    val list = all.filter { f -> t.isBlank() || (listOf(f.s("vendor"), f.s("vendorCode")) + f.optJSONArray("lines").objs().flatMap { listOf(it.s("arrivalNo"), it.s("itemName")) }).any { it.lowercase().contains(t) } }
    val onlyOld = oldOf.values.filter { o -> all.none { it.s("vendorId") == o.s("id") } }.filter { o -> t.isBlank() || listOf(o.s("name"), o.s("shopNo")).any { it.lowercase().contains(t) } }
    val value = list.sumOf { it.optLong("valuePaise") }; val stock = list.sumOf { it.optLong("inStockMilli") }; val lines = list.sumOf { it.optJSONArray("lines")?.length() ?: 0 }
    fun billWord(l: JSONObject) = if (l.s("invoiceNo").isNotBlank()) l.s("invoiceNo") else if (l.s("billStatus") == "not_billed") "Not billed" else "Not billed yet"
    Head(tr("Pending Pattis"), "Vegetables arrived (billed, or still in stock) that are in no Patti yet, one farmer and day at a time, the newest day first. Make Patti opens Farmer Patti on that farmer and day: a Patti is of one day.") {
        OutlinedButton({ reload() }) { Text(tr("Refresh")) }
        if (list.isNotEmpty()) { val table = { ExportTable("Patti not made yet", "${list.size} farmers · ${rupeesSign(value)}", listOf("Farmer", "Arrival", "Arrival date", "Vegetable", "Kg", "Price/kg", "Value", "Buyer", "Bill", "In stock"),
            list.flatMap { f -> f.optJSONArray("lines").objs().mapIndexed { i, l -> listOf(if (i == 0) f.s("vendor") else "", l.s("arrivalNo"), dmyOf(l.s("arrivalDate")), l.s("itemName") + if (l.optBoolean("mudakku")) " (Mudakku)" else "",
                kgText(l.optLong("qtyMilli")), rupeesSign(l.optLong("ratePaise")), rupeesSign(l.optLong("valuePaise")), l.s("buyer"), billWord(l), if (l.optLong("inStockMilli") != 0L) kgText(l.optLong("inStockMilli")) else "") } },
            listOf("Total", "", "", "", "", "", rupeesSign(value), "", "", kgText(stock)), setOf(4, 5, 6, 9)) }; PrintA4Button(vm, table); ExportButtons(vm, true, table) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(find, { find = it }, Modifier.width(380.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text(tr("Farmer, arrival no. or vegetable")) })
        if (d != null) Text("${list.size} farmers · $lines arrival lines · value ${rupeesSign(value)}" + if (stock > 0) " · in stock ${kgText(stock)} kg" else "", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    }
    ErrorLine(err)
    if (onlyOld.isNotEmpty()) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp)) {
            Text(tr("Old balance to pay (no Patti yet)"), fontWeight = FontWeight.Bold, fontSize = 17.sp)
            onlyOld.forEach { o -> Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text((if (o.s("shopNo").isNotBlank()) o.s("shopNo") + " · " else "") + o.s("name") + if (o.s("place").isNotBlank()) " · " + o.s("place") else "", Modifier.weight(1f))
                Text(rupeesSign(o.optLong("openingPaise")), fontWeight = FontWeight.Bold); Spacer(Modifier.width(10.dp)); Button({ payId = o.s("id") }) { Text(tr("Pay")) } } }
        }
    }
    if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return }
    if (list.isEmpty()) Text(tr("Every approved arrival is in a Patti."), color = Muted)
    list.forEach { f ->
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text((if (f.s("vendorCode").isNotBlank()) f.s("vendorCode") + " · " else "") + f.s("vendor") + (if (f.s("place").isNotBlank()) " (${f.s("place")})" else "") + " · " + dmyOf(f.s("day").ifBlank { f.s("oldestDate") }),
                        Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                    Text("${kgText(f.optLong("qtyMilli"))} kg · ${rupeesSign(f.optLong("valuePaise"))}" + if (f.optLong("inStockMilli") > 0) " · in stock ${kgText(f.optLong("inStockMilli"))} kg" else "")
                    Button({ vm.openFarmerPatti(f.s("vendorId"), f.s("day")) }) { Text(tr("Make Patti")) }
                    oldOf[f.s("vendorId")]?.let { o -> Text("old balance ${rupeesSign(o.optLong("openingPaise"))}", color = Bad); OutlinedButton({ payId = f.s("vendorId") }) { Text(tr("Pay old balance")) } }
                }
                DataGrid(listOf(TCol("arrivalNo", "Arrival"), TCol("arrivalDate", "Arrival date", "date"), TCol("itemName", "Vegetable", text = { it.s("itemName") + if (it.optBoolean("mudakku")) " Mudakku" else "" }),
                    TCol("qtyMilli", "Kg", "qty"), TCol("ratePaise", "Price/kg", "money"), TCol("valuePaise", "Value", "money"), TCol("trays", "Boxes", "num", text = { if (it.optInt("trays") == 0) "" else "${it.optInt("trays")}" }),
                    TCol("buyer", "Buyer", text = { it.s("buyer").ifBlank { "-" } }), TCol("bill", "Bill", text = { billWord(it) }), TCol("inStockMilli", "In stock", "qty", text = { if (it.optLong("inStockMilli") != 0L) kgText(it.optLong("inStockMilli")) else "–" })),
                    f.optJSONArray("lines").objs(), null, onRow = { l -> vm.openArrival = l.s("arrivalId"); vm.error = ""; vm.screen = "arrival" },
                    action = { l -> if (mayMark && l.s("billStatus").isBlank()) TextButton({ mark = l to f }) { Text(tr("Double entry"), color = Bad) } })
            }
        }
    }
    payId?.let { id -> PayFarmerDialog(vm, id, { payId = null }) { payId = null; payReload(); reload() } }
    mark?.let { (l, f) -> ReasonDialog("${l.s("itemName")} of ${l.s("arrivalNo")}: a double entry?", "${f.s("vendor")} · ${dmyOf(l.s("arrivalDate"))} · ${kgText(l.optLong("qtyMilli"))} kg · ${rupeesSign(l.optLong("valuePaise"))}\nIt leaves Patti not made yet, Farmer Patti and Billing, and is listed under Double entries, where it can be unmarked. The stock and the arrival stay: to take them out, delete the arrival.",
        "Why?", "Mark double entry", true, { mark = null }) { why -> vm.api.send("/veg/arrival-entries/${l.s("arrivalId")}/lines/${l.s("lineId")}/double-entry", "POST", JSONObject().put("reason", why)); vm.toast = "Marked a double entry: see Double entries"; mark = null; reload() } }
}

/** Opens Farmer Patti on a farmer and (optionally) the Patti's day. */
fun PosViewModel.openFarmerPatti(vendorId: String, day: String = "") { pattiVendor = vendorId; pattiDay = day; pattiArrivals = ""; error = ""; screen = "farmerpatti" }

// ------------------------------------------------------------------ Double entries and double bills

@Composable
private fun ColumnScope.DoubleEntries(vm: PosViewModel) {
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/pending-pattis/double-entries") }
    val mayMark = listOf("veg", "vegpurchase", "vegapprove").any { vm.can(it) }
    var unmark by remember { mutableStateOf<JSONObject?>(null) }
    Head(tr("Double entries"), "Arrival lines marked as entered twice: kept out of Patti not made yet, Farmer Patti and Billing. Unmark one to bring it back; to take its stock out, delete the arrival (open it from its number).") {
        OutlinedButton({ reload() }) { Text(tr("Refresh")) }
    }
    DoubleBills(vm)
    ErrorLine(err)
    if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return }
    val rows = d.optJSONArray("rows").objs(); val value = rows.sumOf { it.optLong("valuePaise") }
    if (rows.isEmpty()) { Text(tr("No arrival line is marked a double entry."), color = Muted); return }
    val cols = listOf(TCol("vendor", "Farmer", text = { listOf(it.s("vendorCode"), it.s("vendor")).filter { s -> s.isNotBlank() }.joinToString(" · ") }), TCol("arrivalNo", "Arrival"), TCol("arrivalDate", "Arrival date", "date"),
        TCol("itemName", "Vegetable"), TCol("qtyMilli", "Kg", "qty"), TCol("valuePaise", "Value", "money"), TCol("buyer", "Buyer", text = { it.s("buyer").ifBlank { "-" } }),
        TCol("inStockMilli", "In stock", "qty", text = { if (it.optLong("inStockMilli") != 0L) kgText(it.optLong("inStockMilli")) else "–" }),
        TCol("marked", "Marked", text = { it.s("markedBy") + " · " + dmyOf(it.s("markedAt").take(10)) }), TCol("reason", "Reason"))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${rows.size} line(s) · value ${rupeesSign(value)}", Modifier.weight(1f), fontSize = 16.sp, fontWeight = FontWeight.Bold)
        val table = { ExportTable("Double entries", "${rows.size} · ${rupeesSign(value)}", cols.map { it.label }, rows.map { x -> cols.map { cell(it, x) } }, listOf("Total", "", "", "", "", rupeesSign(value), "", "", "", ""), setOf(4, 5, 7)) }
        PrintA4Button(vm, table); ExportButtons(vm, true, table)
    }
    DataGrid(cols, rows, null, onRow = { r -> vm.openArrival = r.s("arrivalId"); vm.error = ""; vm.screen = "arrival" }, action = { r -> if (mayMark) OutlinedButton({ unmark = r }) { Text(tr("Unmark")) } })
    unmark?.let { r -> ReasonDialog("Unmark ${r.s("itemName")} of ${r.s("arrivalNo")}", "It goes back to Patti not made yet, Farmer Patti and Billing.", "Why?", "Unmark", false, { unmark = null }) { why ->
        vm.api.send("/veg/arrival-entries/${r.s("arrivalId")}/lines/${r.s("lineId")}/double-entry", "POST", JSONObject().put("undo", true).put("reason", why)); vm.toast = "Unmarked"; unmark = null; reload() } }
}

/** A customer with two or more bills on one date in the last 30 days (CASH BILL aside), to merge into one bill (an approver). */
@Composable
fun DoubleBills(vm: PosViewModel) {
    val t = nToday(); val from = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() - 30L * 86_400_000))
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/invoices?from=$from&to=$t") }
    var busy by remember { mutableStateOf("") }; var ask by remember { mutableStateOf<Triple<String, List<String>, List<String>>?>(null) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Double bills"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(tr("A customer with two or more bills on the same date (last 30 days). Merge them into one bill."), color = Muted)
            ErrorLine(err)
            val live = d?.optJSONArray("invoices").objs().filter { it.s("status") == "posted" }
            val groups = live.filter { it.s("customerId").isNotBlank() && it.s("shopNo") != "CASH" }.groupBy { it.s("customerId") + "|" + it.s("date") }.values.filter { it.size > 1 }
                .sortedWith(compareBy({ it.first().s("date") }, { it.first().s("customer") })).reversed()
            if (d == null) Text(tr("Loading…")) else if (groups.isEmpty()) Text(tr("No double bills."), color = Muted)
            groups.forEach { g -> val key = g.first().s("customerId") + g.first().s("date")
                Row(Modifier.fillMaxWidth().background(Color(0xFFFFF3C4)).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(dmyOf(g.first().s("date")), Modifier.width(120.dp)); Text(g.first().s("customer"), Modifier.weight(1f))
                    Row(Modifier.weight(1f)) { g.forEachIndexed { k, i -> Text((if (k > 0) ", " else "") + i.s("invoiceNo"), Modifier.clickable { vm.openInvoice(i.s("id")) }, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold) } }
                    Text(rupeesSign(g.sumOf { it.optLong("totalPaise") }), Modifier.width(130.dp))
                    if (vm.can("vegapprove")) Button({ ask = Triple(key, g.map { it.s("id") }, g.map { it.s("invoiceNo") } + g.first().s("customer") + g.first().s("date")) }, enabled = busy.isBlank()) {
                        Text(if (busy == key) "Merging…" else "Merge ${g.size} into one bill") }
                }
            }
        }
    }
    ask?.let { (key, ids, nos) -> AlertDialog(onDismissRequest = { ask = null }, title = { Text(tr("Merge bills")) },
        text = { Text("Merge ${nos.dropLast(2).joinToString(", ")} of ${nos[nos.size - 2]} (${dmyOf(nos.last())}) into one bill?") },
        confirmButton = { Button({ ask = null; busy = key; vm.viewModelScopeLaunch { try { val m = vm.api.send("/veg/invoices/merge", "POST", JSONObject().put("ids", JSONArray(ids)))
            vm.toast = "Merged into ${m.s("invoiceNo")} · ${rupeesSign(m.optLong("totalPaise"))}"; reload() } catch (e: Exception) { vm.toast = e.message ?: "" }; busy = "" } }) { Text(tr("Merge")) } },
        dismissButton = { TextButton({ ask = null }) { Text(tr("Cancel")) } }) }
}

// ------------------------------------------------------------------ Patti made, not paid

@Composable
private fun ColumnScope.MadeNotPaid(vm: PosViewModel) {
    var find by remember { mutableStateOf("") }; var onlyLater by remember { mutableStateOf(false) }
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/pending-pattis") }
    var payId by remember { mutableStateOf<String?>(null) }
    val t = find.trim().lowercase()
    val list = d?.optJSONArray("rows").objs().filter { p -> (t.isBlank() || (listOf(p.s("vendor"), p.s("vendorCode"), p.s("pattiNo")) + p.optJSONArray("arrivals").objs().map { it.s("arrivalNo") }).any { it.lowercase().contains(t) }) && (!onlyLater || p.optInt("laterArrivals") > 0) }
    val total = list.sumOf { it.optLong("balancePaise") }; val later = list.sumOf { it.optInt("laterArrivals") }
    Head(tr("Pending Pattis"), "Farmer's Pattis not fully paid yet, with the arrivals each one pays for. An arrival dated after its Patti is marked in red.") {
        OutlinedButton({ reload() }) { Text(tr("Refresh")) }
        if (list.isNotEmpty()) { val table = { ExportTable("Pending Pattis", "${list.size} Pattis · balance ${rupeesSign(total)}", listOf("Patti", "Patti date", "Farmer", "Balance", "Arrival", "Arrival date", "Vegetable", "Kg", "Price/kg", "Buyer", "Bill", "Note"),
            list.flatMap { p -> val ar = p.optJSONArray("arrivals").objs(); (if (ar.isEmpty()) listOf<JSONObject?>(null) else ar).mapIndexed { i, a -> listOf(if (i == 0) p.s("pattiNo") else "", if (i == 0) dmyOf(p.s("date")) else "", if (i == 0) p.s("vendor") else "",
                if (i == 0) rupeesSign(p.optLong("balancePaise")) else "", a?.s("arrivalNo") ?: "No arrival", a?.let { dmyOf(it.s("arrivalDate")) }.orEmpty(), a?.s("itemName").orEmpty(), a?.let { kgText(it.optLong("qtyMilli")) }.orEmpty(),
                a?.let { rupeesSign(it.optLong("ratePaise")) }.orEmpty(), a?.s("buyer").orEmpty(), a?.s("invoiceNo").orEmpty(), if (a?.optBoolean("laterThanPatti") == true) "Arrival later than Patti" else "") } },
            listOf("", "", "Total", rupeesSign(total), "", "", "", "", "", "", "", ""), setOf(3, 7, 8)) }; PrintA4Button(vm, table); ExportButtons(vm, true, table) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(find, { find = it }, Modifier.width(360.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text(tr("Farmer, Patti or arrival no.")) })
        Row(Modifier.clickable { onlyLater = !onlyLater }, verticalAlignment = Alignment.CenterVertically) { Checkbox(onlyLater, { onlyLater = it }); Text(tr("Only Pattis with an arrival later than the Patti")) }
    }
    if (d != null) Text("${list.size} Pattis · balance to pay ${rupeesSign(total)}" + if (later > 0) " · $later arrival(s) later than their Patti" else "", fontSize = 16.sp, fontWeight = FontWeight.Bold)
    ErrorLine(err)
    if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return }
    if (list.isEmpty()) Text(tr("No pending Pattis."), color = Muted)
    list.forEach { p ->
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.s("pattiNo"), Modifier.clickable { vm.openPatti(p.s("id")) }, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                    Text(" · ${dmyOf(p.s("date"))} · ${if (p.s("vendorCode").isNotBlank()) p.s("vendorCode") + " · " else ""}${p.s("vendor")}${if (p.s("place").isNotBlank()) " (${p.s("place")})" else ""}", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                    if (vm.can("veg") || vm.can("vegpurchase")) Button({ payId = p.s("vendorId") }) { Text(tr("Pay farmer")) }
                }
                Text("Net ${rupeesSign(p.optLong("netPayablePaise"))}" + (if (p.optLong("advancePaise") > 0) " · advance ${rupeesSign(p.optLong("advancePaise"))}" else "") +
                    " · paid ${rupeesSign(p.optLong("paidPaise"))} · balance ${rupeesSign(p.optLong("balancePaise"))} · " + when (p.s("payStatus")) { "partial" -> "Part paid"; "paid" -> "Paid"; else -> "Pending" }, fontSize = 16.sp)
                val ar = p.optJSONArray("arrivals").objs()
                if (ar.isEmpty()) Text(tr("No arrival: made from Sales entry / Retail bill lines or load leftover."), color = Muted)
                else DataGrid(listOf(TCol("arrivalNo", "Arrival"), TCol("arrivalDate", "Arrival date", text = { dmyOf(it.s("arrivalDate")) + if (it.optBoolean("laterThanPatti")) "  · After Patti date" else "" }),
                    TCol("itemName", "Vegetable"), TCol("qtyMilli", "Kg", "qty"), TCol("ratePaise", "Price/kg", "money"), TCol("buyer", "Buyer", text = { it.s("buyer").ifBlank { "-" } }),
                    TCol("invoiceNo", "Bill", text = { it.s("invoiceNo").ifBlank { "-" } }), TCol("link", "In Patti as", text = { if (it.s("link") == "whole") "Paid whole on Patti" else "Bill paid in Patti" })),
                    ar, null, onRow = { a -> vm.openArrival = a.s("arrivalId"); vm.error = ""; vm.screen = "arrival" }, strike = { false })
            }
        }
    }
    payId?.let { id -> PayFarmerDialog(vm, id, { payId = null }) { payId = null; reload() } }
}

// ------------------------------------------------------------------ paying farmers

/** One farmer, many Pattis (the web's PayFarmerSheet): the unpaid Pattis oldest first; one amount spread over them (Fill) or typed per Patti; the opening balance. */
@Composable
fun PayFarmerDialog(vm: PosViewModel, vendorId: String, onClose: () -> Unit, onDone: () -> Unit) {
    val (d, err0, reload) = rememberLoad(vm, vendorId) { vm.api.get("/veg/farmer-payout?vendorId=" + java.net.URLEncoder.encode(vendorId, "UTF-8")) }
    val vals = remember { mutableStateMapOf<String, String>() }
    var fill by remember { mutableStateOf("") }; var opening by remember { mutableStateOf("") }; var date by remember { mutableStateOf(nToday()) }; var mode by remember { mutableStateOf("cash") }
    var reference by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val reqId = remember { rid() }; var done by remember { mutableStateOf<JSONObject?>(null) }; var askAll by remember { mutableStateOf(false) }
    done?.let { r -> PayoutSlipDialog(vm, r) { done = null; onDone() }; return }
    val f = d?.optJSONArray("farmers").objs().firstOrNull(); val pattis = f?.optJSONArray("pattis").objs()
    val openOwed = f?.optLong("openingPaise") ?: 0; val max = f?.optLong("maxPaise") ?: 0
    val total = pattis.sumOf { paiseOf(vals[it.s("id")]) ?: 0 } + (paiseOf(opening) ?: 0)
    fun send(vv: Map<String, String>, op: String) {
        err = ""
        val opP = paiseOf(op); val tot = pattis.sumOf { paiseOf(vv[it.s("id")]) ?: 0 } + (opP ?: 0); val bad = pattis.filter { (paiseOf(vv[it.s("id")]) ?: Long.MAX_VALUE) > it.optLong("balancePaise") }
        if (opP == null || opP > openOwed) { err = "Opening balance: not an amount, or more than ${rupeesSign(openOwed)}"; return }
        if (bad.isNotEmpty()) { err = "${bad[0].s("pattiNo")}: not an amount, or more than its balance ${rupeesSign(bad[0].optLong("balancePaise"))}"; return }
        if (tot <= 0) { err = "Enter what is paid"; return }
        if (tot > max + openOwed) { err = "${f!!.s("name")} can be paid only ${rupeesSign(max + openOwed)} now"; return }
        busy = true
        vm.viewModelScopeLaunch {
            try { val row = JSONObject().put("partyId", vendorId).put("pattis", JSONArray().also { a -> pattis.filter { (paiseOf(vv[it.s("id")]) ?: 0) > 0 }.forEach { x -> a.put(JSONObject().put("pattiId", x.s("id")).put("amount", vv[x.s("id")])) } })
                if ((opP) > 0) row.put("openingAmount", op)
                val r = vm.api.send("/veg/payments/farmer-payout", "POST", JSONObject().put("date", date).put("mode", mode).put("reference", reference).put("note", note).put("requestId", reqId).put("rows", JSONArray().put(row)))
                vm.toast = "${rupeesSign(r.optLong("totalPaise"))} paid to ${f!!.s("name")}"; done = r }
            catch (e: Exception) { err = e.message ?: "Could not pay"; reload(); busy = false }
        }
    }
    AlertDialog(onDismissRequest = onClose, modifier = Modifier.fillMaxWidth(0.88f), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(tr("Pay farmer") + (f?.let { " · " + (if (it.s("shopNo").isNotBlank()) it.s("shopNo") + " · " else "") + it.s("name") } ?: "")) },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ErrorLine(err0)
            if (d == null) { Text(tr("Loading…")); return@Column }
            if (f == null) { Text(tr("No Patti of this farmer is waiting to be paid.")); return@Column }
            Text("To pay on their Pattis: ${rupeesSign(f.optLong("balancePaise"))}" + (if (openOwed > 0 || f.optLong("openingBalancePaise") > 0) " · opening balance ${rupeesSign(f.optLong("openingBalancePaise"))}" + if (openOwed in 1 until f.optLong("openingBalancePaise")) " (${rupeesSign(openOwed)} still to pay)" else if (openOwed == 0L && f.optLong("openingBalancePaise") > 0) " (all paid)" else "" else "") +
                " · ${pattis.size} Patti(s)" + if (max < f.optLong("balancePaise")) " · at most ${rupeesSign(max)} now" else "", fontWeight = FontWeight.Bold)
            Num(tr("Amount paid (₹): spread it"), fill, Modifier.width(300.dp)) { fill = it }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ vals.clear(); vals.putAll(spread(pattis, minOf(toPaise(fill) ?: 0, f.optLong("balancePaise")))) }, enabled = (toPaise(fill) ?: 0) > 0) { Text(tr("Fill: oldest Patti first")) }
                Button({ askAll = true }, enabled = !busy && max + openOwed > 0) { Text(tr("Pay all (save now)")) }
                TextButton({ vals.clear(); vals.putAll(spread(pattis, max)) }) { Text(tr("Fill all")) }
            }
            if (openOwed > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Opening balance (owed before the Pattis): ${rupeesSign(openOwed)}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Num(tr("Pay"), opening, Modifier.width(160.dp)) { opening = it }; TextButton({ opening = rupeeField(openOwed) }) { Text(tr("Full")) }
            }
            pattis.forEach { x -> val v = paiseOf(vals[x.s("id")]); val over = v == null || v > x.optLong("balancePaise")
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(x.s("pattiNo"), Modifier.width(110.dp), fontWeight = FontWeight.Bold); Text(dmyOf(x.s("date")), Modifier.width(110.dp))
                    Text("Net ${rupeesSign(x.optLong("netPaise"))}" + (if (x.optLong("advancePaise") > 0) " · adv ${rupeesSign(x.optLong("advancePaise"))}" else "") + (if (x.optLong("paidPaise") > 0) " · paid ${rupeesSign(x.optLong("paidPaise"))}" else ""), Modifier.weight(1f))
                    Text(rupeesSign(x.optLong("balancePaise")), Modifier.width(120.dp), fontWeight = FontWeight.Bold)
                    Num(tr("Pay now (₹)"), vals[x.s("id")].orEmpty(), Modifier.width(150.dp)) { vals[x.s("id")] = it }
                    if (over) Text("!", color = Bad, fontWeight = FontWeight.Bold)
                    TextButton({ vals[x.s("id")] = rupeeField(x.optLong("balancePaise")) }) { Text(tr("Full")) }
                } }
            Text("Total paid: ${rupeesSign(total)}", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            PayHow(date, { date = it }, mode, { mode = it }, reference, { reference = it }, note, { note = it })
            ErrorLine(err)
        } },
        confirmButton = { Button({ send(vals.toMap(), opening) }, enabled = !busy && f != null && total > 0) { Text(if (busy) "Saving…" else "Pay ${rupeesSign(total)}") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
    if (askAll && f != null) AlertDialog(onDismissRequest = { askAll = false }, title = { Text("Pay all ${rupeesSign(max + openOwed)} to ${f.s("name")}?") },
        confirmButton = { Button({ askAll = false; val v = spread(pattis, max); vals.clear(); vals.putAll(v); val op = if (openOwed > 0) rupeeField(openOwed) else ""; opening = op; send(v, op) }) { Text(tr("Pay all")) } },
        dismissButton = { TextButton({ askAll = false }) { Text(tr("Cancel")) } })
}

@Composable
private fun PayHow(date: String, setDate: (String) -> Unit, mode: String, setMode: (String) -> Unit, reference: String, setRef: (String) -> Unit, note: String, setNote: (String) -> Unit) {
    ModePicker(mode, setMode)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DayPicker("Date", date) { setDate(minOf(it, nToday())) }
        OutlinedTextField(reference, { setRef(it.take(80)) }, Modifier.width(260.dp), singleLine = true, label = { Text(tr("Reference (UPI / cheque)")) }, keyboardOptions = NoSuggest)
        OutlinedTextField(note, { setNote(it.take(150)) }, Modifier.width(260.dp), singleLine = true, label = { Text(tr("Note")) }, placeholder = { Text(tr("Optional")) }, keyboardOptions = NoSuggest)
    }
}

/** Many farmers in one save (the web's FarmerPayout): an amount per farmer, spread over their Pattis oldest first; all or nothing; then the payment slip. */
@Composable
private fun ColumnScope.FarmerPayout(vm: PosViewModel) {
    val (d, err0, reload) = rememberLoad(vm) { vm.api.get("/veg/farmer-payout") }
    val vals = remember { mutableStateMapOf<String, String>() }
    var q by remember { mutableStateOf("") }; var date by remember { mutableStateOf(nToday()) }; var mode by remember { mutableStateOf("cash") }
    var reference by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var reqId by remember { mutableStateOf(rid()) }; var slip by remember { mutableStateOf<JSONObject?>(null) }; var one by remember { mutableStateOf<String?>(null) }; var ask by remember { mutableStateOf(false) }
    val farmers = d?.optJSONArray("farmers").objs(); val t = q.trim().lowercase()
    val shown = farmers.filter { t.isBlank() || "${it.s("shopNo")} ${it.s("name")} ${it.s("place")}".lowercase().contains(t) }
    val typed = farmers.filter { vals[it.s("id")].orEmpty().isNotBlank() }; val total = typed.sumOf { paiseOf(vals[it.s("id")]) ?: 0 }
    val over = typed.filter { (paiseOf(vals[it.s("id")]) ?: Long.MAX_VALUE) > it.optLong("maxPaise") }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Pay many farmers at once"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(tr("Each amount is spread over that farmer's unpaid Pattis, oldest first. One Save pays them all (all or nothing), then the payment slip can be printed."), color = Muted)
            ErrorLine(err0)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(q, { q = it }, Modifier.width(320.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text(tr("Farmer code, name, place")) })
                if (d != null) Text("${shown.size} farmers · to pay ${rupeesSign(shown.sumOf { it.optLong("balancePaise") })}", fontWeight = FontWeight.Bold)
                if (shown.isNotEmpty()) TextButton({ shown.forEach { vals[it.s("id")] = rupeeField(it.optLong("maxPaise")) } }) { Text(tr("Fill all in full")) }
            }
            if (d == null) Text(tr("Loading…")) else if (shown.isEmpty()) Text(tr("No farmer has a Patti waiting to be paid."), color = Muted)
            shown.forEach { f -> val v = paiseOf(vals[f.s("id")]); val bad = v == null || v > f.optLong("maxPaise"); val split = if ((v ?: 0) > 0 && !bad) spread(f.optJSONArray("pattis").objs(), v!!) else emptyMap()
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1.3f)) { Text((if (f.s("shopNo").isNotBlank()) f.s("shopNo") + " · " else "") + f.s("name") + if (f.s("place").isNotBlank()) " · " + f.s("place") else "", fontWeight = FontWeight.Bold)
                        Text(f.optJSONArray("pattis").objs().joinToString(", ") { "${it.s("pattiNo")} ${rupeesSign(it.optLong("balancePaise"))}" }, fontSize = 13.sp, color = Muted) }
                    Column(Modifier.width(170.dp)) { Text(rupeesSign(f.optLong("balancePaise")), fontWeight = FontWeight.Bold)
                        if (f.optLong("openingPaise") > 0) Text("+ opening balance ${rupeesSign(f.optLong("openingPaise"))}", fontSize = 13.sp, color = Muted)
                        if (f.optLong("maxPaise") < f.optLong("balancePaise")) Text("at most ${rupeesSign(f.optLong("maxPaise"))}", fontSize = 13.sp, color = Bad) }
                    Num(tr("Pay now (₹)"), vals[f.s("id")].orEmpty(), Modifier.width(150.dp)) { vals[f.s("id")] = it }
                    if (bad && vals[f.s("id")].orEmpty().isNotBlank()) Text("!", color = Bad, fontWeight = FontWeight.Bold)
                    TextButton({ vals[f.s("id")] = rupeeField(f.optLong("maxPaise")) }) { Text(tr("Full")) }
                    TextButton({ one = f.s("id") }) { Text(tr("Patti-wise")) }
                    Text(f.optJSONArray("pattis").objs().filter { split[it.s("id")] != null }.joinToString(", ") { "${it.s("pattiNo")}: ${rupeesSign(toPaise(split[it.s("id")]!!) ?: 0)}" }, Modifier.weight(1f), fontSize = 13.sp)
                }
                HorizontalDivider(color = Color(0xFFE5ECE7))
            }
            Text("Total paid: ${rupeesSign(total)} · ${typed.size} farmer(s)", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            PayHow(date, { date = it }, mode, { mode = it }, reference, { reference = it }, note, { note = it })
            ErrorLine(err)
            Button({ err = ""
                if (over.isNotEmpty()) { err = "Check ${over.joinToString(", ") { it.s("name") }}: more than can be paid, or not an amount"; return@Button }
                if (typed.isEmpty()) { err = "Enter what is paid to at least one farmer"; return@Button }
                ask = true }, enabled = !busy && typed.isNotEmpty()) { Text(if (busy) "Saving…" else "Pay ${rupeesSign(total)}") }
        }
    }
    if (ask) AlertDialog(onDismissRequest = { ask = false }, title = { Text("Pay ${rupeesSign(total)} to ${typed.size} farmer(s)?") },
        confirmButton = { Button({ ask = false; busy = true
            vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/payments/farmer-payout", "POST", JSONObject().put("date", date).put("mode", mode).put("reference", reference).put("note", note).put("requestId", reqId)
                    .put("rows", JSONArray().also { a -> typed.forEach { f -> a.put(JSONObject().put("partyId", f.s("id")).put("amount", vals[f.s("id")])) } }))
                vm.toast = "${rupeesSign(r.optLong("totalPaise"))} paid to ${r.optJSONArray("farmers")?.length() ?: 0} farmer(s)"; vals.clear(); reqId = rid(); reload(); slip = r }
                catch (e: Exception) { err = e.message ?: "Could not pay"; reload() }; busy = false } }) { Text(tr("Pay")) } },
        dismissButton = { TextButton({ ask = false }) { Text(tr("Cancel")) } })
    one?.let { id -> PayFarmerDialog(vm, id, { one = null }) { one = null; reload() } }
    slip?.let { r -> PayoutSlipDialog(vm, r) { slip = null } }
}

/** The payment slip: what was paid to each farmer, Patti by Patti (Print / PDF / Excel). */
@Composable
fun PayoutSlipDialog(vm: PosViewModel, r: JSONObject, onClose: () -> Unit) {
    val modeText = modeWord(r.s("mode"))
    val farmers = r.optJSONArray("farmers").objs()
    val sub = "${dmyOf(r.s("date"))} · $modeText${if (r.s("reference").isNotBlank()) " · " + r.s("reference") else ""} · total ${rupeesSign(r.optLong("totalPaise"))}"
    val table = { ExportTable("Farmer payment", sub, listOf("Farmer", "Patti", "Patti date", "Balance before", "Paid now", "Balance after"),
        farmers.flatMap { f -> val nm = (if (f.s("shopNo").isNotBlank()) f.s("shopNo") + " · " else "") + f.s("name"); val ps = f.optJSONArray("pattis").objs()
            ps.mapIndexed { i, x -> listOf(if (i == 0) nm else "", x.s("pattiNo"), dmyOf(x.s("date")), rupeesSign(x.optLong("balanceBeforePaise")), rupeesSign(x.optLong("amountPaise")), rupeesSign(x.optLong("balanceAfterPaise"))) } +
                if (f.optLong("openingPaidPaise") > 0) listOf(listOf(if (ps.isEmpty()) nm else "", "Opening balance", "", "", rupeesSign(f.optLong("openingPaidPaise")), "")) else emptyList() },
        listOf("Total", "", "", "", rupeesSign(r.optLong("totalPaise")), ""), setOf(3, 4, 5)) }
    AlertDialog(onDismissRequest = onClose, modifier = Modifier.fillMaxWidth(0.8f), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Paid: " + rupeesSign(r.optLong("totalPaise"))) },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("$sub · ${farmers.size} farmer(s) · ${r.optJSONArray("payments")?.length() ?: 0} payment(s)", color = Muted)
            farmers.forEach { f ->
                Text((if (f.s("shopNo").isNotBlank()) f.s("shopNo") + " · " else "") + f.s("name") + (if (f.s("place").isNotBlank()) " (${f.s("place")})" else "") + ": " + rupeesSign(f.optLong("totalPaise")), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                if (f.optLong("openingPaidPaise") > 0) Text("Opening balance · paid ${rupeesSign(f.optLong("openingPaidPaise"))}")
                f.optJSONArray("pattis").objs().forEach { x -> Text("${x.s("pattiNo")} · ${dmyOf(x.s("date"))} · before ${rupeesSign(x.optLong("balanceBeforePaise"))} · paid ${rupeesSign(x.optLong("amountPaise"))} · " +
                    if (x.optLong("balanceAfterPaise") != 0L) "after ${rupeesSign(x.optLong("balanceAfterPaise"))}" else "Paid") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PrintA4Button(vm, table); ExportButtons(vm, true, table) }
        } },
        confirmButton = { Button(onClose) { Text(tr("Done")) } })
}

