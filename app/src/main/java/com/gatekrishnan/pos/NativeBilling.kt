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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// The web's Billing (finance-frontend src/veg/VegArrivalEntry.jsx ArrivalBilling: ToBill and BilledLines; billPlan / billKey in veg.js), native.

/** What is chosen for one arrival line: ticked, price, rejected kg price, not billed, the shop for a line with no buyer, CASH BILL and how it is paid. */
private data class Pick(val on: Boolean = false, val rate: String? = null, val rejectedRate: String = "", val noBill: Boolean = false, val customerId: String = "", val cashBill: Boolean? = null, val payMode: String = "")
private fun billKey(r: JSONObject) = r.s("id") + "|" + r.s("lineId")
private class Plan(val lines: JSONArray, val groups: List<JSONObject>, val decided: Boolean, val errors: List<String>, val valuePaise: Long)
private val PAYS = listOf("cash", "upi", "bank", "other")

/** The web's billPlan: the lines to bill, one bill per buyer (and per CASH BILL payment mode), the errors, and whether a price / rejected-kg decision needs a reason. */
private fun billPlan(rows: List<JSONObject>, pick: Map<String, Pick>, modes: Map<String, String>): Plan {
    val lines = JSONArray(); val groups = linkedMapOf<String, JSONObject>(); val errors = mutableListOf<String>(); var decided = false
    for (r in rows) {
        val p = pick[billKey(r)] ?: Pick(); if (!p.on) continue
        val name = "${r.s("itemName").substringBefore(" · ")} (${r.s("no")})"; val acc = r.optLong("acceptedMilli"); val rej = r.optLong("rejectedMilli")
        if (p.noBill) { if (acc > 0) { errors += "$name: only a line all rejected can be marked not billed"; continue }
            decided = true; lines.put(JSONObject().put("id", r.s("id")).put("lineId", r.s("lineId")).put("noBill", true)); continue }
        val rateText = p.rate.orEmpty(); val ratePaise = if (rateText.isNotBlank()) toPaise(rateText) else r.optLong("ratePaise")
        if (rateText.isNotBlank() && (ratePaise ?: 0) <= 0) { errors += "$name: enter the price"; continue }
        val rejPaise = if (p.rejectedRate.isNotBlank()) toPaise(p.rejectedRate) else 0L
        if (p.rejectedRate.isNotBlank() && (rejPaise ?: 0) <= 0) { errors += "$name: enter the price of the rejected kg"; continue }
        if (acc <= 0 && (rejPaise ?: 0) == 0L) { errors += "$name: all rejected: bill the rejected kg or mark it not billed"; continue }
        val cashBill = r.s("customerId").isBlank() && (p.cashBill ?: (r.s("cashPayMode").isNotBlank() && p.customerId.isBlank()))
        val payMode = if (p.payMode in PAYS) p.payMode else if (r.s("cashPayMode") in PAYS) r.s("cashPayMode") else "cash"
        val cid = r.s("customerId").ifBlank { if (cashBill) "CASH" else p.customerId }
        if (cid.isBlank()) { errors += "$name: choose the shop to bill, or tick CASH BILL"; continue }
        if (ratePaise != r.optLong("ratePaise") || (rejPaise ?: 0) > 0) decided = true
        val mode = if (cashBill || modes[r.s("customerId").ifBlank { "-" }] == "cash") "cash" else "credit"
        val value = lineAmount(acc, ratePaise!!) + if ((rejPaise ?: 0) > 0) lineAmount(rej, rejPaise!!) else 0
        val k = "$cid|$mode" + if (cashBill) "|$payMode" else ""
        val g = groups.getOrPut(k) { JSONObject().put("customerId", cid).put("buyer", if (cashBill) "CASH BILL" else r.s("buyer")).put("mode", mode).put("lines", 0).put("qtyMilli", 0L).put("valuePaise", 0L) }
        g.put("lines", g.optInt("lines") + 1).put("qtyMilli", g.optLong("qtyMilli") + acc + if ((rejPaise ?: 0) > 0) rej else 0).put("valuePaise", g.optLong("valuePaise") + value)
        val l = JSONObject().put("id", r.s("id")).put("lineId", r.s("lineId")).put("mode", mode)
        if (rateText.isNotBlank() && ratePaise != r.optLong("ratePaise")) l.put("rate", rateText)
        if ((rejPaise ?: 0) > 0) l.put("rejectedRate", p.rejectedRate)
        if (r.s("customerId").isBlank()) { if (cashBill) l.put("cashBill", true).put("payMode", payMode) else l.put("customerId", cid) }
        lines.put(l)
    }
    val gs = groups.values.toList()
    return Plan(lines, gs, decided, errors, gs.sumOf { it.optLong("valuePaise") })
}

@Composable
fun BillingScreen(vm: PosViewModel) {
    var tab by remember { mutableStateOf(vm.billingTab) }
    Frame(vm, tr("Billing"), wide = 1600.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(tab == "", { tab = "" }, { Text(tr("To bill")) }); FilterChip(tab == "billed", { tab = "billed" }, { Text(tr("Billed")) }) }
        if (tab == "billed") BilledLines(vm) else ToBill(vm)
    }
}

@Composable
private fun ColumnScope.ToBill(vm: PosViewModel) {
    val arrival = vm.billArrival
    var vendorId by remember { mutableStateOf(vm.pattiVendor) }; var customerId by remember { mutableStateOf("") }; var itemId by remember { mutableStateOf("") }
    val pick = remember { mutableStateMapOf<String, Pick>() }; val modes = remember { mutableStateMapOf<String, String>() }
    var reason by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }
    var done by remember { mutableStateOf<JSONObject?>(null) }; var billDate by remember { mutableStateOf(nToday()) }; var dateSet by remember { mutableStateOf(false) }; var allDays by remember { mutableStateOf(false) }
    var ask by remember { mutableStateOf(false) }
    val qs = "vendorId=$vendorId&customerId=$customerId&itemId=$itemId&arrivalId=$arrival"
    val (data, dErr, reload) = rememberLoad(vm, qs) { vm.api.get("/veg/arrival-entries/to-bill?$qs") }
    val approver = vm.can("vegapprove")
    val rowsAll = data?.optJSONArray("rows").objs()
    // the lines that can be billed start ticked (a buyer, or a CASH BILL chosen at the counter), as on the web
    LaunchedEffect(data) { if (data != null) { pick.clear(); rowsAll.filter { it.optLong("acceptedMilli") > 0 && (if (it.s("customerId").isNotBlank()) it.optBoolean("buyerActive", true) else it.s("cashPayMode").isNotBlank()) }.forEach { pick[billKey(it)] = Pick(on = true) }
        // billing one arrival: the bill date starts as the arrival's date (an earlier day's arrival is billed on its own day), unless a date was chosen
        if (arrival.isNotBlank() && !arrival.contains(',') && !dateSet) rowsAll.firstOrNull()?.s("date")?.takeIf { it.isNotBlank() }?.let { billDate = minOf(it, nToday()) } } }
    Head(tr("Billing"), "Approved arrivals not billed yet. One bill per buyer per day, at the arrival's price (billed again later the same day, it goes into that buyer's bill); nothing is typed again.") {
        if (arrival.isNotBlank()) OutlinedButton({ vm.billArrival = "" }) { Text(tr("All arrivals")) }
    }
    done?.let { r -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F7E9))) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("✓ Bills made", fontWeight = FontWeight.Bold, color = Good)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { r.optJSONArray("invoices").objs().forEach { i ->
            OutlinedButton({ vm.reprint(i.s("id")) }) { Text("🖨 ${i.s("invoiceNo")} · ${i.optJSONObject("customer")?.s("name").orEmpty()} · ${rupeesSign(i.optLong("totalPaise"))}" + if (i.s("payStatus") == "paid") " · cash" else "") } } }
        val m = r.optJSONArray("merged").objs(); if (m.isNotEmpty()) Text("One bill per customer per day: " + m.joinToString(" · ") { "${it.s("from")} added to ${it.s("into")}" }, color = Muted)
    } } }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        DayPicker("Bill date", billDate) { billDate = minOf(it, nToday()); dateSet = true }
        if (arrival.isBlank()) Row(Modifier.clickable { allDays = !allDays }, verticalAlignment = Alignment.CenterVertically) { Checkbox(allDays, { allDays = it }); Text(tr("Show arrivals of all days")) }
    }
    if (billDate < nToday()) Text(tr("An earlier day: the Super Admin or Vegetable Admin can bill it; others need a past-date approval for this date."), color = Bad, fontSize = 14.sp)
    if (arrival.isBlank()) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Picker(tr("All farmers"), vm.farmers.firstOrNull { it.id == vendorId }?.label().orEmpty(), listOf(Party("", tr("All farmers"), "", "", "", null, true)) + vm.farmers, { it.label() }, Modifier.weight(1f)) { vendorId = it.id }
        Picker(tr("All buyers"), vm.customers.firstOrNull { it.id == customerId }?.label().orEmpty(), listOf(Party("", tr("All buyers"), "", "", "", null)) + vm.customers, { it.label() }, Modifier.weight(1f)) { customerId = it.id }
        Picker(tr("All vegetables"), vm.items.firstOrNull { it.id == itemId }?.name.orEmpty(), listOf(Item("", "", tr("All vegetables"), "", "", "")) + vm.items, { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.weight(1f), code = { it.code }) { itemId = it.id }
    }
    ErrorLine(dErr)
    if (data == null) { if (dErr.isBlank()) Text(tr("Loading…")); return }
    // only the arrivals of the bill date (one arrival opened: all its lines), unless every day is asked for; lines not shown are not billed
    val dayRows = if (arrival.isNotBlank() || allDays) rowsAll else rowsAll.filter { it.s("date") == billDate }
    val otherDays = rowsAll.size - dayRows.size
    if (arrival.isBlank() && !allDays && otherDays > 0) Text("Showing the arrivals of ${dmyOf(billDate)} only. $otherDays line(s) of other days are waiting too: change the bill date or tick Show arrivals of all days.", color = Muted)
    val plan = billPlan(dayRows, pick, modes)
    if (dayRows.isEmpty()) Text(tr("Nothing waiting to be billed. Approve submitted arrivals in the arrival register."), color = Muted)
    dayRows.groupBy { it.s("customerId").ifBlank { "-" } }.forEach { (cid, rows) -> val first = rows.first()
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(first.s("buyer").ifBlank { "No buyer" }, Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                if (!first.optBoolean("buyerActive", true) && first.s("customerId").isNotBlank()) Text("Inactive", color = Bad)
                FilterChip((modes[cid] ?: "credit") == "credit", { modes[cid] = "credit" }, { Text(tr("Credit")) }); FilterChip(modes[cid] == "cash", { modes[cid] = "cash" }, { Text(tr("Cash (received now)")) })
            }
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 6.dp)) {
                    listOf("" to 50, "Arrival" to 130, "Vendor" to 160, "Vegetable" to 260, "Kg to bill" to 110, "Price ₹/kg" to 150, "Rejected kg" to 230, "Value" to 120).forEach { (h, w) ->
                        Text(h, Modifier.width(w.dp).padding(horizontal = 4.dp), fontWeight = FontWeight.Bold, color = Ink, textAlign = if (h in listOf("Kg to bill", "Value")) TextAlign.End else TextAlign.Start) }
                }
                rows.forEach { r -> val k = billKey(r); val p = pick[k] ?: Pick(); fun set(np: Pick) { pick[k] = np }
                    val cb = r.s("customerId").isBlank() && (p.cashBill ?: (r.s("cashPayMode").isNotBlank() && p.customerId.isBlank()))
                    val rate = p.rate ?: rupeeField(r.optLong("ratePaise")); val one = billPlan(listOf(r), mapOf(k to p.copy(on = true)), emptyMap())
                    Row(Modifier.background(if (p.on) Color.White else Color(0xFFF2F2F2)).padding(vertical = 6.dp), verticalAlignment = Alignment.Top) {
                        Box(Modifier.width(50.dp)) { Checkbox(p.on, { set(p.copy(on = it)) }) }
                        Column(Modifier.width(130.dp).padding(horizontal = 4.dp)) { Text(r.s("no"), Modifier.clickable { vm.openArrival = r.s("id"); vm.error = ""; vm.screen = "arrival" }, color = Color(0xFF1565C0), fontWeight = FontWeight.Bold); Text(dmyOf(r.s("date")), fontSize = 13.sp, color = Muted) }
                        Text(r.s("vendor"), Modifier.width(160.dp).padding(horizontal = 4.dp))
                        Column(Modifier.width(260.dp).padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(r.s("itemName"))
                            r.optJSONObject("deletedBill")?.let { db -> Text("${db.s("invoiceNo")} deleted" + (if (db.optLong("ratePaise") > 0) " · was ${rupeesSign(db.optLong("ratePaise"))}/kg" else "") + if (db.s("reason").isNotBlank()) " · ${db.s("reason")}" else "", color = Bad, fontSize = 13.sp) }
                            if (r.s("customerId").isBlank()) {
                                if (r.s("badBuyer").isNotBlank()) Text("Buyer entered: ${r.s("badBuyer")}", color = Bad, fontSize = 13.sp)
                                if (!cb) Picker(tr("Shop to bill"), vm.customers.firstOrNull { it.id == p.customerId }?.label().orEmpty(), vm.customers, { it.label() }) { set(p.copy(customerId = it.id, on = true)) }
                                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(cb, { set(p.copy(cashBill = it, on = it || p.on)) }); Text("CASH BILL (paid now)", fontWeight = FontWeight.Bold) }
                                if (cb) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { PAYS.forEach { m -> FilterChip((p.payMode.ifBlank { r.s("cashPayMode").ifBlank { "cash" } }) == m, { set(p.copy(payMode = m)) }, { Text(modeWord(m)) }) } }
                                Text(tr("or Patti without bill ›"), Modifier.clickable { vm.openFarmerPatti(r.s("vendorId")); vm.pattiArrivals = r.s("id") + "|" + r.s("lineId") }, color = Color(0xFF1565C0), fontSize = 13.sp)
                            }
                        }
                        Text(kgText(r.optLong("acceptedMilli")), Modifier.width(110.dp).padding(horizontal = 4.dp), textAlign = TextAlign.End)
                        Column(Modifier.width(150.dp).padding(horizontal = 4.dp)) {
                            if (approver && r.optLong("acceptedMilli") > 0) Num("₹/kg", rate, Modifier.fillMaxWidth()) { set(p.copy(rate = it)) }
                            else Text(if (r.optLong("acceptedMilli") > 0) rupeesSign(r.optLong("ratePaise")) else "–")
                            if (rate != rupeeField(r.optLong("ratePaise"))) Text("arrival ${rupeesSign(r.optLong("ratePaise"))}", fontSize = 12.sp, color = Muted)
                        }
                        Column(Modifier.width(230.dp).padding(horizontal = 4.dp)) {
                            if (r.optLong("rejectedMilli") > 0) { Text("${kgText(r.optLong("rejectedMilli"))} kg not billed")
                                if (approver) { if (!p.noBill) Num("bill at ₹/kg", p.rejectedRate, Modifier.fillMaxWidth()) { set(p.copy(rejectedRate = it)) }
                                    if (r.optLong("acceptedMilli") <= 0) Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(p.noBill, { set(p.copy(noBill = it, rejectedRate = "")) }); Text(tr("Mark not billed")) } } }
                            else Text("–")
                        }
                        Text(if (p.noBill || one.errors.isNotEmpty()) "–" else rupeesSign(one.valuePaise), Modifier.width(120.dp).padding(horizontal = 4.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                    }
                    HorizontalDivider(color = Color(0xFFE5ECE7))
                }
            }
        } }
    }
    if (dayRows.isNotEmpty()) {
        if (plan.decided) OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = NoSuggest, label = { Text(tr("Reason for the price or rejected-kg decision")) }, placeholder = { Text(tr("Why? (at least 5 letters)")) })
        ErrorLine(err.ifBlank { plan.errors.firstOrNull().orEmpty() })
        val trays = dayRows.filter { pick[billKey(it)]?.on == true }.sumOf { it.optInt("trays") }
        Row(Modifier.fillMaxWidth().background(Color(0xFFFFF8E1)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${plan.lines.length()} lines · ${plan.groups.size} bills · ${kgText(plan.groups.sumOf { it.optLong("qtyMilli") })} kg" + (if (trays > 0) " · $trays trays / bags" else "") + " · ${rupeesSign(plan.valuePaise)}", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Button({ err = ""; done = null
                if (plan.errors.isNotEmpty()) { err = plan.errors[0]; return@Button }
                if (plan.lines.length() == 0) { err = "Tick the lines to bill"; return@Button }
                if (plan.decided && reason.trim().length < 5) { err = "Give the reason for the price or rejected-kg decision (at least 5 letters)"; return@Button }
                ask = true }, enabled = !busy && plan.lines.length() > 0, modifier = Modifier.height(56.dp)) { Text(if (busy) "Billing…" else "Bill", fontSize = 19.sp) }
        }
    }
    if (ask) AlertDialog(onDismissRequest = { ask = false }, title = { Text("Make ${plan.groups.size} bill(s) for ${rupeesSign(plan.valuePaise)}, dated ${dmyOf(billDate)}?") },
        confirmButton = { Button({ ask = false; busy = true
            vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/arrival-entries/bill", "POST", JSONObject().put("date", billDate).put("lines", plan.lines).put("reason", reason.trim()))
                done = r; reason = ""; modes.clear(); reload()
                val joined = r.optJSONArray("merged").objs()
                vm.toast = if (joined.isNotEmpty()) "${r.optJSONArray("invoices")?.length() ?: 0} bill(s): " + joined.joinToString(", ") { "${it.s("from")} added to ${it.s("into")}" } + " (one bill per customer per day)" else "${r.optJSONArray("invoices")?.length() ?: 0} bill(s) made" }
                catch (x: Exception) { err = x.message ?: "Could not bill"; reload() }; busy = false } }) { Text(tr("Bill")) } },
        dismissButton = { TextButton({ ask = false }) { Text(tr("Cancel")) } })
}

@Composable
private fun ColumnScope.BilledLines(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday()) }; var to by remember { mutableStateOf(nToday()) }; var q by remember { mutableStateOf("") }
    val (d, err, _) = rememberLoad(vm, from, to, q) { vm.api.get("/veg/arrival-entries?status=billed&from=$from&to=$to&q=" + java.net.URLEncoder.encode(q, "UTF-8")) }
    Head(tr("Billing"), "Arrivals already billed: open the bill to see or print it.")
    DateRangeBar(from, to) { a, b -> from = a; to = b }
    OutlinedTextField(q, { q = it }, Modifier.width(420.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text(tr("Arrival no., vendor, vegetable, buyer, shop")) })
    ErrorLine(err)
    if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return }
    // one row per bill: the lines that went into the same bill together
    val bills = d.optJSONArray("rows").objs().filter { it.s("billStatus") == "billed" }.groupBy { it.s("invoiceId").ifBlank { it.s("id") + it.s("lineId") } }.values.map { ls ->
        JSONObject(ls.first().toString()).put("qtyMilli", ls.sumOf { it.optLong("qtyMilli") }).put("valuePaise", ls.sumOf { it.optLong("valuePaise") })
            .put("vegs", ls.joinToString("\n") { "${it.s("itemName")} · ${kgText(it.optLong("qtyMilli"))} kg" + if (it.optLong("ratePaise") > 0) " · ${rupeesSign(it.optLong("ratePaise"))}/kg · ${rupeesSign(it.optLong("valuePaise"))}" else "" }) }
    if (bills.isEmpty()) { Text(tr("Nothing billed in these dates."), color = Muted); return }
    DataGrid(listOf(TCol("invoiceNo", "Bill", text = { it.s("invoiceNo").ifBlank { if (it.s("invoiceId").isNotBlank()) "Open" else "–" } }), TCol("no", "Arrival no. · date", text = { it.s("no") + " · " + dmyOf(it.s("date")) }),
        TCol("vendor", "Vendor"), TCol("vegs", "Vegetables"), TCol("qtyMilli", "Weight", "qty"), TCol("valuePaise", "Value", "money"), TCol("buyer", "Buyer", text = { it.s("buyer").ifBlank { "–" } })),
        bills, null, onRow = { r -> if (r.s("invoiceId").isNotBlank()) { vm.openInvoice(r.s("invoiceId")) } },
        action = { r -> if (r.s("invoiceId").isNotBlank()) OutlinedButton({ vm.reprint(r.s("invoiceId")) }) { Text("🖨") } })
}
