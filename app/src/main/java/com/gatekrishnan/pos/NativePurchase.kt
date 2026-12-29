package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// New Patti / edit a draft Patti (finance-frontend src/veg/VegPurchase.jsx PattiForm, with pattiPreview in veg.js) and Buy & deliver (BuyDeliverForm, deliveryCheck), native.

private data class PRowF(val key: String = java.util.UUID.randomUUID().toString(), val lineId: String = "", val itemId: String = "", val grade: String = "", val billed: String = "", val received: String = "",
    val rejected: String = "", val rate: String = "", val trays: String = "", val drops: List<Triple<String, String, String>> = listOf(Triple("", "", "")))
private data class Charge(val label: String, val type: String, val amount: String)
private val CHARGE_TYPES = listOf("our_expense" to "Our expense (adds to cost)", "vendor_expense" to "Vendor's expense (taken off vendor)", "commission" to "Commission (taken off vendor)")

/** The web's pattiPreview: each row's kg (received blank = the vendor's kg), the amount, and the totals; errors as the web gives them. */
private class Preview(val amounts: Map<String, Long>, val errors: List<String>, val goods: Long, val commission: Long, val vendorExp: Long, val ourExp: Long, val net: Long, val landed: Long, val received: Long, val accepted: Long, val rejected: Long, val shortage: Long)
private fun preview(rows: List<PRowF>, charges: List<Charge>, amountOn: String): Preview {
    val errors = mutableListOf<String>(); val amounts = mutableMapOf<String, Long>(); var recv = 0L; var acc = 0L; var rej = 0L; var short = 0L
    rows.filter { it.itemId.isNotBlank() || it.received.isNotBlank() || it.rate.isNotBlank() }.forEachIndexed { i, r ->
        val received = (parseMilli(r.received) ?: 0).takeIf { it > 0 } ?: parseMilli(r.billed) ?: 0; val rejected = parseMilli(r.rejected) ?: 0; val billed = (parseMilli(r.billed) ?: 0).takeIf { it > 0 } ?: received; val rate = parsePaise(r.rate)
        if (r.itemId.isBlank()) errors += "Row ${i + 1}: choose the vegetable"
        if (received <= 0) errors += "Row ${i + 1}: enter the weight received"
        if (rejected > received) errors += "Row ${i + 1}: rejected is more than received"
        if (r.billed.isNotBlank() && billed < received) errors += "Row ${i + 1}: received is more than the vendor's weight"
        if (rate == null && r.rate.isNotBlank()) errors += "Row ${i + 1}: the rate is not an amount"
        val accepted = received - rejected; val payable = if (amountOn == "received") received else accepted
        amounts[r.key] = lineAmount(maxOf(0, payable), rate ?: 0); recv += received; acc += accepted; rej += rejected; short += maxOf(0, billed - received)
    }
    val of = { t: String -> charges.filter { it.type == t }.sumOf { toPaise(it.amount) ?: 0 } }
    val goods = amounts.values.sum(); val commission = of("commission"); val vendorExp = of("vendor_expense"); val ourExp = of("our_expense")
    if (amounts.isEmpty()) errors += "Add at least one vegetable"
    if (goods - commission - vendorExp < 0) errors += "The charges taken off are more than the goods are worth"
    val n = goods - commission - vendorExp
    return Preview(amounts, errors, goods, commission, vendorExp, ourExp, if (n > 0) Math.floorDiv(n + 50, 100) * 100 else n, goods - commission + ourExp, recv, acc, rej, short)
}

/** Opens New Patti (no id) or a draft Patti to edit. */
fun PosViewModel.openPattiForm(id: String = "") { pattiId = id; error = ""; screen = "pattiform" }

@Composable
fun PattiFormScreen(vm: PosViewModel) {
    val id = vm.pattiId; val isNew = id.isBlank()
    val (st, _, _) = rememberLoad(vm) { vm.api.get("/veg/settings") }; val (comps, _, _) = rememberLoad(vm) { vm.api.get("/veg/parties?kind=transport") }
    val s = st?.optJSONObject("settings"); val grades = s?.optJSONArray("grades")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    var vendorId by remember { mutableStateOf("") }; var date by remember { mutableStateOf(nToday()) }; var traysIn by remember { mutableStateOf("") }; var traysBack by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    var pattiNo by remember { mutableStateOf("") }; var transportId by remember { mutableStateOf("") }; var txLoaded by remember { mutableStateOf<Pair<String, String>?>(null) }
    val rows = remember { mutableStateListOf(PRowF(), PRowF()) }; val charges = remember { mutableStateListOf<Charge>() }
    val tx = remember { mutableStateMapOf("companyId" to "", "vehicleNo" to "", "lrNo" to "", "freight" to "", "cooly" to "", "postage" to "", "cottonBox" to "", "other" to "") }; var deduct by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var tried by remember { mutableStateOf(false) }
    LaunchedEffect(id) { if (!isNew) try { val p = vm.api.get("/veg/pattis/$id")
        if (p.s("status") != "draft") { vm.openPatti(p.s("id")); return@LaunchedEffect }
        vendorId = p.s("vendorId"); transportId = p.s("transportId"); date = p.s("date"); traysIn = if (p.optInt("traysIn") > 0) "${p.optInt("traysIn")}" else ""; traysBack = if (p.optInt("traysBack") > 0) "${p.optInt("traysBack")}" else ""; note = p.s("note"); pattiNo = p.s("pattiNo")
        rows.clear(); p.optJSONArray("lines").objs().forEach { l -> rows += PRowF(l.s("lineId"), l.s("lineId"), l.s("itemId"), l.s("grade"), kgText(l.optLong("billedMilli")).replace(",", ""), kgText(l.optLong("receivedMilli")).replace(",", ""),
            if (l.optLong("rejectedMilli") > 0) kgText(l.optLong("rejectedMilli")).replace(",", "") else "", rupeeField(l.optLong("ratePaise")), if (l.optInt("trays") > 0) "${l.optInt("trays")}" else "") }; rows += PRowF()
        charges.clear(); p.optJSONArray("charges").objs().forEach { c -> charges += Charge(c.s("label"), c.s("type"), rupeeField(c.optLong("amountPaise"))) }
        if (transportId.isNotBlank()) { val t = vm.api.get("/veg/transports/$transportId"); txLoaded = t.s("id") to t.s("companyId")
            tx["companyId"] = t.s("companyId"); tx["vehicleNo"] = t.s("vehicleNo"); tx["lrNo"] = t.s("lrNo"); tx["freight"] = rupeeField(t.optLong("freightPaise")); tx["cooly"] = rupeeField(t.optLong("coolyPaise"))
            tx["postage"] = rupeeField(t.optLong("postagePaise")); tx["cottonBox"] = rupeeField(t.optLong("cottonBoxPaise")); tx["other"] = rupeeField(t.optLong("otherPaise")) }
    } catch (e: Exception) { err = e.message ?: "" } }
    val txCharges = listOf("freight" to "Freight", "cooly" to "Cooly", "postage" to "Postage", "cottonBox" to "Cotton box", "other" to "Others").filter { (toPaise(tx[it.first].orEmpty()) ?: 0) > 0 }
        .map { (k, label) -> Charge(label, if (deduct) "vendor_expense" else "our_expense", tx[k].orEmpty()) }
    val txOn = tx["companyId"].orEmpty().isNotBlank() || tx["vehicleNo"].orEmpty().isNotBlank() || tx["lrNo"].orEmpty().isNotBlank() || txCharges.isNotEmpty()
    val pv = preview(rows, charges + txCharges, s?.s("pattiAmountOn").orEmpty().ifBlank { "accepted" })
    fun save(confirmToo: Boolean) {
        tried = true
        if (vendorId.isBlank()) { err = "Choose the vendor (or + Add Vendor)"; return }
        if (pv.errors.isNotEmpty()) { err = ""; return }
        if (txOn && tx["companyId"].orEmpty().isBlank()) { err = "Choose the transport company (or clear the transport details)"; return }
        busy = true; err = ""
        vm.viewModelScopeLaunch { try {
            var tid = transportId
            if (txOn) { val payload = JSONObject().put("companyId", tx["companyId"]).put("vendorId", vendorId).put("vehicleNo", tx["vehicleNo"]).put("lrNo", tx["lrNo"]).put("freight", tx["freight"]).put("cooly", tx["cooly"])
                    .put("postage", tx["postage"]).put("cottonBox", tx["cottonBox"]).put("other", tx["other"]).put("dispatchDate", date).put("arrivalDate", date)
                if (tid.isNotBlank() && txLoaded != null && txLoaded!!.second != tx["companyId"]) { vm.api.send("/veg/transports/$tid/cancel", "POST", JSONObject().put("reason", "Transport company changed on the Patti")); tid = "" }
                val t = if (tid.isNotBlank()) vm.api.send("/veg/transports/$tid", "PUT", payload) else vm.api.send("/veg/transports", "POST", payload)
                tid = t.s("id"); txLoaded = tid to tx["companyId"].orEmpty(); transportId = tid
            } else if (tid.isNotBlank()) { vm.api.send("/veg/transports/$tid/cancel", "POST", JSONObject().put("reason", "Transport removed from the Patti")); tid = ""; txLoaded = null; transportId = "" }
            val body = JSONObject().put("vendorId", vendorId).put("transportId", tid).put("date", date).put("traysIn", traysIn).put("traysBack", traysBack).put("note", note)
                .put("lines", JSONArray().also { a -> rows.filter { it.itemId.isNotBlank() || it.received.isNotBlank() || it.billed.isNotBlank() || it.rate.isNotBlank() }.forEach { r ->
                    a.put(JSONObject().put("lineId", r.lineId).put("itemId", r.itemId).put("grade", r.grade.ifBlank { grades.firstOrNull().orEmpty() }).put("billed", r.billed).put("received", r.received.ifBlank { r.billed })
                        .put("rejected", r.rejected).put("rate", r.rate).put("trays", r.trays).put("inspection", JSONObject().put("status", "passed").put("reason", "").put("condition", ""))) } })
                .put("charges", JSONArray().also { a -> (charges.map { it to "" } + txCharges.map { it to tid }).filter { it.first.amount.isNotBlank() }.forEach { (c, t) -> a.put(JSONObject().put("label", c.label).put("type", c.type).put("amount", c.amount).put("transportId", t)) } })
            var p = if (isNew) vm.api.send("/veg/pattis", "POST", body) else vm.api.send("/veg/pattis/$id", "PUT", body)
            if (confirmToo) p = vm.api.send("/veg/pattis/${p.s("id")}/confirm", "POST", JSONObject())
            vm.toast = if (confirmToo) "${p.s("pattiNo")} confirmed into stock" else "${p.s("pattiNo")} saved as draft"; vm.openPatti(p.s("id"))
        } catch (e: Exception) { err = e.message ?: ""; busy = false } }
    }
    Frame(vm, if (isNew) tr("New Patti") else "Edit draft $pattiNo", wide = 1400.dp) {
        OutlinedButton({ vm.error = ""; vm.screen = "pattis" }) { Text("‹ " + tr("Purchase · Patti")) }
        Head(if (isNew) tr("New Patti") else "Edit draft $pattiNo", "The Patti number is given when it is saved. Rates are this Patti's own.")
        if (s == null) { Text(tr("Loading…")); return@Frame }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker(tr("Vendor / farmer"), vm.farmers.firstOrNull { it.id == vendorId }?.label().orEmpty(), vm.farmers, { it.label() }, Modifier.weight(1f)) { vendorId = it.id }
                DayPicker("Purchase date", date) { date = minOf(it, nToday()) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { Num(tr("Trays received"), traysIn, Modifier.weight(1f), decimal = false) { traysIn = it }; Num(tr("Trays sent back now"), traysBack, Modifier.weight(1f), decimal = false) { traysBack = it } }
        } }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Transport (if a vehicle brought this load)"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            val cs = comps?.optJSONArray("parties").objs(); val vehicles = cs.firstOrNull { it.s("id") == tx["companyId"] }?.optJSONArray("vehicles")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker(tr("Transport company"), cs.firstOrNull { it.s("id") == tx["companyId"] }?.s("name").orEmpty(), listOf(JSONObject().put("id", "").put("name", "— none —")) + cs, { it.s("name") }, Modifier.weight(1f)) { tx["companyId"] = it.s("id") }
                OutlinedTextField(tx["vehicleNo"].orEmpty(), { tx["vehicleNo"] = it.uppercase().take(20) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Vehicle no.")) }, placeholder = { Text("TN 58 AB 1234") }, keyboardOptions = NoSuggest)
                OutlinedTextField(tx["lrNo"].orEmpty(), { tx["lrNo"] = it.take(40) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("LR no.")) }, keyboardOptions = NoSuggest)
            }
            if (vehicles.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { vehicles.forEach { v -> FilterChip(tx["vehicleNo"] == v, { tx["vehicleNo"] = v }, { Text(v) }) } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("freight" to "Freight (₹)", "cooly" to "Cooly / unloading (₹)", "postage" to "Postage (₹)", "cottonBox" to "Cotton box (₹)", "other" to "Others (₹)").forEach { (k, l) -> Num(tr(l), tx[k].orEmpty(), Modifier.weight(1f)) { tx[k] = it } } }
            Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(deduct, { deduct = it }); Text(tr("Take these charges off this farmer's payment")) }
            Text(tr("We pay the transport company the whole; the farmer is charged his share on this Patti."), color = Muted, fontSize = 14.sp)
        } }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Vegetables"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            rows.forEachIndexed { i, r -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker("Vegetable ${i + 1}", vm.items.firstOrNull { it.id == r.itemId }?.let { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }.orEmpty(), vm.items,
                    { (if (it.code.isNotBlank()) it.code + " · " else "") + it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.weight(1.6f), code = { it.code }) { rows[i] = r.copy(itemId = it.id) }
                Picker(tr("Quality"), r.grade.ifBlank { grades.firstOrNull().orEmpty() }, grades, { it }, Modifier.weight(0.8f)) { rows[i] = r.copy(grade = it) }
                Num(tr("Vendor's kg"), r.billed, Modifier.weight(1f)) { rows[i] = r.copy(billed = it) }
                Num(if (r.billed.isNotBlank()) "Recd kg (${r.billed} same)" else tr("Received kg"), r.received, Modifier.weight(1f)) { rows[i] = r.copy(received = it) }
                Num(tr("Rate ₹/kg"), r.rate, Modifier.weight(1f)) { rows[i] = r.copy(rate = it) }
                Text(pv.amounts[r.key]?.let { rupeesSign(it) } ?: "–", Modifier.weight(0.9f), fontWeight = FontWeight.Bold)
                TextButton({ if (rows.size > 1) rows.removeAt(i) else rows[0] = PRowF() }) { Text("✕") }
            } }
            OutlinedButton({ rows += PRowF() }) { Text("+ " + tr("Add row")) }
            Text(tr("Leave Received kg blank when it is the same as the vendor's kg."), color = Muted, fontSize = 13.sp)
        } }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Charges"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            charges.forEachIndexed { i, c -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(c.label, { charges[i] = c.copy(label = it.take(40)) }, Modifier.weight(1.4f), singleLine = true, placeholder = { Text(tr("Freight, coolie, advance, cotton box…")) }, keyboardOptions = NoSuggest)
                Picker(tr("Who bears it"), CHARGE_TYPES.firstOrNull { it.first == c.type }?.second.orEmpty(), CHARGE_TYPES, { it.second }, Modifier.weight(1.6f)) { charges[i] = c.copy(type = it.first) }
                Num("₹", c.amount, Modifier.weight(0.8f)) { charges[i] = c.copy(amount = it) }; TextButton({ charges.removeAt(i) }) { Text("✕") } } }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton({ charges += Charge("", "our_expense", "") }) { Text("+ " + tr("Add charge")) }
                OutlinedButton({ charges += Charge("Advance", "vendor_expense", "") }) { Text("+ " + tr("Advance")) }; OutlinedButton({ charges += Charge("Cotton box", "vendor_expense", "") }) { Text("+ " + tr("Cotton box")) } }
        } }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            listOf("Received" to kgText(pv.received) + " kg", "Short" to kgText(pv.shortage) + " kg", "Rejected" to kgText(pv.rejected) + " kg", "Accepted" to kgText(pv.accepted) + " kg", "Goods" to rupeesSign(pv.goods),
                "Commission" to rupeesSign(pv.commission), "Vendor's expenses" to rupeesSign(pv.vendorExp), "Our expenses" to rupeesSign(pv.ourExp), "Net payable to vendor" to rupeesSign(pv.net), "Landed cost of the stock" to rupeesSign(pv.landed)).chunked(5).forEach { ch ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { ch.forEach { (a, b) -> Column(Modifier.weight(1f)) { Text(tr(a), color = Muted, fontSize = 13.sp); Text(b, fontWeight = FontWeight.Bold) } } } }
            OutlinedTextField(note, { note = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest)
            ErrorLine(err.ifBlank { if (tried) pv.errors.firstOrNull().orEmpty() else "" })
        } }
        Row(Modifier.fillMaxWidth().background(Color(0xFFFFF8E1)).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Net payable ${rupeesSign(pv.net)} · accepted ${kgText(pv.accepted)} kg", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            OutlinedButton({ save(false) }, enabled = !busy, modifier = Modifier.height(54.dp)) { Text(if (busy) "Saving…" else "Save draft") }
            Button({ save(true) }, enabled = !busy, modifier = Modifier.height(54.dp)) { Text(tr("Save & confirm into stock")) }
        }
    }
}

@Composable
fun BuyDeliverScreen(vm: PosViewModel) {
    val (st, _, _) = rememberLoad(vm) { vm.api.get("/veg/settings") }; val (comps, _, _) = rememberLoad(vm) { vm.api.get("/veg/parties?kind=transport") }
    val s = st?.optJSONObject("settings"); val grades = s?.optJSONArray("grades")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    var vendorId by remember { mutableStateOf("") }; var date by remember { mutableStateOf(nToday()) }; var traysIn by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }
    var company by remember { mutableStateOf("") }; var freight by remember { mutableStateOf("") }; var vehicleNo by remember { mutableStateOf("") }
    val rows = remember { mutableStateListOf(PRowF()) }; val charges = remember { mutableStateListOf<Charge>() }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var tried by remember { mutableStateOf(false) }
    val used = rows.filter { it.itemId.isNotBlank() || it.billed.isNotBlank() || it.rate.isNotBlank() }
    val pv = preview(rows, charges + if (freight.isNotBlank()) listOf(Charge("Freight", "our_expense", freight)) else emptyList(), s?.s("pattiAmountOn").orEmpty().ifBlank { "accepted" })
    // the web's deliveryCheck: each delivery a customer and kg; never more delivered than received; at least one delivery
    val dErrors = mutableListOf<String>(); val dLines = used.mapIndexed { i, r -> val received = (parseMilli(r.received) ?: 0).takeIf { it > 0 } ?: parseMilli(r.billed) ?: 0
        val drops = r.drops.filter { it.first.isNotBlank() || it.second.isNotBlank() }; var delivered = 0L
        drops.forEachIndexed { j, d -> val q = parseMilli(d.second) ?: 0; if (d.first.isBlank()) dErrors += "Row ${i + 1}, delivery ${j + 1}: choose the customer"; if (q <= 0) dErrors += "Row ${i + 1}, delivery ${j + 1}: enter the kg delivered"; delivered += q }
        if (delivered > received) dErrors += "Row ${i + 1}: ${kgText(delivered)} kg delivered is more than the ${kgText(received)} kg received"
        Triple(received, delivered, drops.size) }
    if (used.any { it.itemId.isNotBlank() } && dLines.none { it.third > 0 }) dErrors += "Enter at least one delivery: the customer and the kg"
    Frame(vm, tr("Buy & deliver"), wide = 1400.dp) {
        OutlinedButton({ vm.error = ""; vm.screen = "pattis" }) { Text("‹ " + tr("Purchase · Patti")) }
        Head(tr("Buy & deliver"), "Taken from the farmer and delivered at once: the Patti and the deliveries are made together. Bill the deliveries later from Distribution.")
        if (s == null) { Text(tr("Loading…")); return@Frame }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker(tr("Farmer / vendor"), vm.farmers.firstOrNull { it.id == vendorId }?.label().orEmpty(), vm.farmers, { it.label() }, Modifier.weight(1f)) { vendorId = it.id }
                DayPicker("Date", date) { date = minOf(it, nToday()) }; Num(tr("Trays received from the farmer"), traysIn, Modifier.width(260.dp), decimal = false) { traysIn = it }
            }
            val cs = comps?.optJSONArray("parties").objs(); val vehicles = cs.firstOrNull { it.s("id") == company }?.optJSONArray("vehicles")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker(tr("Transport company (optional)"), cs.firstOrNull { it.s("id") == company }?.s("name").orEmpty(), listOf(JSONObject().put("id", "").put("name", "— none —")) + cs, { it.s("name") }, Modifier.weight(1f)) { company = it.s("id"); vehicleNo = "" }
                Num(tr("Freight ₹ (our expense)"), freight, Modifier.weight(1f)) { freight = it }
                OutlinedTextField(vehicleNo, { vehicleNo = it.uppercase().take(20) }, Modifier.weight(1f), singleLine = true, label = { Text(tr("Vehicle no. (optional)")) }, keyboardOptions = NoSuggest)
            }
            if (vehicles.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { vehicles.forEach { v -> FilterChip(vehicleNo == v, { vehicleNo = v }, { Text(v) }) } }
        } }
        rows.forEachIndexed { i, r -> val d = used.indexOf(r).takeIf { it >= 0 }?.let { dLines[it] }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Vegetable ${i + 1}", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink); TextButton({ if (rows.size > 1) rows.removeAt(i) else rows[0] = PRowF() }) { Text("✕") } }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Picker(tr("Vegetable"), vm.items.firstOrNull { it.id == r.itemId }?.name.orEmpty(), vm.items, { (if (it.code.isNotBlank()) it.code + " · " else "") + it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.weight(1.6f), code = { it.code }) { rows[i] = r.copy(itemId = it.id) }
                    Picker(tr("Quality"), r.grade.ifBlank { grades.firstOrNull().orEmpty() }, grades, { it }, Modifier.weight(0.8f)) { rows[i] = r.copy(grade = it) }
                    Num(tr("Farmer's kg"), r.billed, Modifier.weight(1f)) { rows[i] = r.copy(billed = it) }; Num(tr("Received kg"), r.received, Modifier.weight(1f)) { rows[i] = r.copy(received = it) }
                    Num(tr("Rate ₹/kg"), r.rate, Modifier.weight(1f)) { rows[i] = r.copy(rate = it) }; Text(pv.amounts[r.key]?.let { rupeesSign(it) } ?: "–", Modifier.weight(0.9f), fontWeight = FontWeight.Bold)
                }
                Text(tr("Delivered to"), fontWeight = FontWeight.Bold)
                r.drops.forEachIndexed { n, x -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Picker(tr("Customer…"), vm.customers.firstOrNull { it.id == x.first }?.label().orEmpty(), vm.customers, { it.label() }, Modifier.weight(2f)) { c -> rows[i] = r.copy(drops = r.drops.toMutableList().also { it[n] = Triple(c.id, x.second, x.third) }) }
                    Num(tr("kg"), x.second, Modifier.weight(1f)) { v -> rows[i] = r.copy(drops = r.drops.toMutableList().also { it[n] = Triple(x.first, v, x.third) }) }
                    Num(tr("Trays"), x.third, Modifier.weight(1f), decimal = false) { v -> rows[i] = r.copy(drops = r.drops.toMutableList().also { it[n] = Triple(x.first, x.second, v) }) }
                    TextButton({ rows[i] = r.copy(drops = if (r.drops.size > 1) r.drops.filterIndexed { m, _ -> m != n } else listOf(Triple("", "", ""))) }) { Text("✕") } } }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ rows[i] = r.copy(drops = r.drops + Triple("", "", "")) }) { Text("+ " + tr("Customer")) }
                    d?.let { (rec, del, _) -> Text("Received ${kgText(rec)} kg · delivered ${kgText(del)} kg · " + if (rec - del >= 0) "left in stock ${kgText(rec - del)} kg" else "too much by ${kgText(del - rec)} kg", color = if (rec - del < 0) Bad else Muted) }
                }
            } }
        }
        OutlinedButton({ rows += PRowF() }) { Text("+ " + tr("Another vegetable")) }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Charges"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            charges.forEachIndexed { i, c -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(c.label, { charges[i] = c.copy(label = it.take(40)) }, Modifier.weight(1.4f), singleLine = true, placeholder = { Text(tr("Coolie, commission…")) }, keyboardOptions = NoSuggest)
                Picker(tr("Who bears it"), CHARGE_TYPES.firstOrNull { it.first == c.type }?.second.orEmpty(), CHARGE_TYPES, { it.second }, Modifier.weight(1.6f)) { charges[i] = c.copy(type = it.first) }
                Num("₹", c.amount, Modifier.weight(0.8f)) { charges[i] = c.copy(amount = it) }; TextButton({ charges.removeAt(i) }) { Text("✕") } } }
            OutlinedButton({ charges += Charge("", "commission", "") }) { Text("+ " + tr("Add charge")) }
            val delivered = dLines.sumOf { it.second }; val left = dLines.sumOf { maxOf(0, it.first - it.second) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf("Received" to kgText(pv.received) + " kg", "Delivered" to kgText(delivered) + " kg", "Left in stock" to kgText(left) + " kg", "Goods" to rupeesSign(pv.goods), "Net payable to farmer" to rupeesSign(pv.net)).forEach { (a, b) ->
                Column(Modifier.weight(1f)) { Text(tr(a), color = Muted, fontSize = 13.sp); Text(b, fontWeight = FontWeight.Bold) } } }
            OutlinedTextField(note, { note = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest)
            ErrorLine(err.ifBlank { if (tried) (pv.errors + dErrors).firstOrNull().orEmpty() else "" })
        } }
        Row(Modifier.fillMaxWidth().background(Color(0xFFFFF8E1)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Farmer ${rupeesSign(pv.net)} · delivered ${kgText(dLines.sumOf { it.second })} kg", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Button({ tried = true
                if (vendorId.isBlank()) { err = "Choose the farmer (or + Add Farmer)"; return@Button }
                if (freight.isNotBlank() && company.isBlank()) { err = "Choose the transport company the freight is for"; return@Button }
                (pv.errors + dErrors).firstOrNull()?.let { err = it; return@Button }
                busy = true; err = ""
                val body = JSONObject().put("vendorId", vendorId).put("date", date).put("traysIn", traysIn).put("note", note).put("transportCompanyId", company).put("freight", freight).put("vehicleNo", vehicleNo)
                    .put("lines", JSONArray().also { a -> used.forEach { r -> a.put(JSONObject().put("itemId", r.itemId).put("grade", r.grade.ifBlank { grades.firstOrNull().orEmpty() }).put("billed", r.billed).put("received", r.received).put("rate", r.rate).put("trays", r.trays)
                        .put("deliveries", JSONArray().also { b -> r.drops.filter { it.first.isNotBlank() || it.second.isNotBlank() }.forEach { d -> b.put(JSONObject().put("customerId", d.first).put("qty", d.second).put("trays", d.third)) } })) } })
                    .put("charges", JSONArray().also { a -> charges.filter { it.amount.isNotBlank() }.forEach { c -> a.put(JSONObject().put("label", c.label).put("type", c.type).put("amount", c.amount)) } })
                vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/buy-deliver", "POST", body); vm.toast = "${r.optJSONObject("patti")?.s("pattiNo")} bought and ${r.optJSONArray("deliveries")?.length() ?: 0} deliveries made"
                    vm.openPatti(r.optJSONObject("patti")?.s("id").orEmpty()) } catch (e: Exception) { err = e.message ?: ""; busy = false } }
            }, enabled = !busy, modifier = Modifier.height(54.dp)) { Text(if (busy) "Saving…" else "Save: buy & deliver", fontSize = 18.sp) }
        }
    }
}
