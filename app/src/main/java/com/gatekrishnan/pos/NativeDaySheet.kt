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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// The web's day sheet (finance-frontend src/veg/VegDaySheet.jsx): Sales entry (DaySalesEntry), Patti rate fixing (RateFixing, OwnerLink, fixPreview in veg.js)
// and Credit bill (CreditBill), native: the same server calls, sums and rules.

private fun qtyField(m: Long) = if (m == 0L) "" else kgText(m).replace(",", "")
private fun has(v: String?) = !v.isNullOrBlank()

// ------------------------------------------------------------------ Sales entry

private data class SaleLine(val customerId: String = "", val itemId: String = "", val qty: String = "", val rate: String = "", val vendorId: String = "", val mode: String = "credit", val boxes: String = "")

@Composable
fun SalesEntryScreen(vm: PosViewModel) {
    var date by remember { mutableStateOf(vm.dayFor.ifBlank { nToday() }) }
    var f by remember { mutableStateOf(SaleLine()) }; var edit by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var del by remember { mutableStateOf<JSONObject?>(null) }
    var tray by remember { mutableStateOf<Triple<String, String, Pair<String, String>>?>(null) }   // type, farmer, qty + note
    val (day, dErr, reload) = rememberLoad(vm, date) { vm.api.get("/veg/day-sales?date=$date") }
    val mayEdit = vm.can("veg") || vm.can("vegsell")
    val custs = vm.customers; val farmers = vm.farmers
    val q = parseMilli(f.qty); val r = parsePaise(f.rate); val amount = if ((q ?: 0) > 0 && (r ?: 0) > 0) lineAmount(q!!, r!!) else 0L
    fun save() {
        err = ""
        if (f.customerId.isBlank() && f.mode != "cash") { err = "Choose the vyapari: a credit bill needs the customer (leave it blank only for a cash bill)"; return }
        if (f.itemId.isBlank()) { err = "Choose the vegetable"; return }
        if ((q ?: 0) <= 0 || (r ?: 0) <= 0) { err = "Enter the weight and the rate"; return }
        if (f.vendorId.isBlank()) { err = "Choose the farmer"; return }
        busy = true
        val body = JSONObject().put("customerId", f.customerId).put("itemId", f.itemId).put("qty", f.qty).put("rate", f.rate).put("vendorId", f.vendorId).put("mode", f.mode).put("boxes", f.boxes)
        vm.viewModelScopeLaunch {
            try {
                val e = edit
                if (e != null) vm.api.send("/veg/day-sales/" + e.s("id"), "PUT", body.put("reason", "Edited in Sales entry")) else vm.api.send("/veg/day-sales", "POST", body.put("date", date))
                vm.toast = if (e != null) "Line ${e.optInt("lineNo")} changed" else "Line added"
                // the same farmer's lot goes on to the next customer (as the web): the farmer, vegetable, rate and type stay; New lot clears them
                f = if (e != null) SaleLine() else SaleLine(vendorId = f.vendorId, itemId = f.itemId, rate = f.rate, mode = f.mode); edit = null; reload()
            } catch (x: Exception) { err = x.message ?: "Could not save" }
            busy = false
        }
    }
    Frame(vm, tr("Sales entry"), wide = 1600.dp) {
        Head(tr("Sales entry"), "One line per sale: vyapari, vegetable, weight, rate, farmer, credit or cash, boxes. No load needs to be received first. Bills are made once for the day in Credit bill; the farmers' Pattis in Patti rate fixing.") {
            OutlinedButton({ vm.dayFor = date; vm.error = ""; vm.screen = "ratefix" }) { Text(tr("Patti rate fixing")) }
            OutlinedButton({ vm.dayFor = date; vm.error = ""; vm.screen = "creditbill" }) { Text(tr("Credit bill")) }
        }
        DayPicker("Date", date) { date = minOf(it, nToday()); edit = null; f = SaleLine() }
        if (mayEdit) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(edit?.let { "Change line ${it.optInt("lineNo")}" } ?: tr("New line"), Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                    if (edit != null) OutlinedButton({ edit = null; f = SaleLine() }) { Text(tr("Cancel change")) }
                    else if (f.vendorId.isNotBlank() || f.itemId.isNotBlank()) OutlinedButton({ f = SaleLine() }) { Text(tr("New lot")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Picker(if (f.mode == "cash") "Vyapari (blank = cash bill)" else "Vyapari (customer, required for credit)", custs.firstOrNull { it.id == f.customerId }?.label().orEmpty(),
                        listOf(Party("", "— none (cash bill) —", "", "", "", null)) + custs, { it.label() }, Modifier.weight(2f)) { f = f.copy(customerId = it.id) }
                    Picker(tr("Vegetable (code or name)"), vm.items.firstOrNull { it.id == f.itemId }?.let { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }.orEmpty(), vm.items,
                        { (if (it.code.isNotBlank()) it.code + " · " else "") + it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.weight(2f), code = { it.code }) { f = f.copy(itemId = it.id) }
                    Picker(tr("Farmer"), farmers.firstOrNull { it.id == f.vendorId }?.label().orEmpty(), farmers, { it.label() }, Modifier.weight(2f)) { f = f.copy(vendorId = it.id) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Num(tr("Weight (kg)"), f.qty, Modifier.weight(1f)) { f = f.copy(qty = it) }
                    Num(tr("Rate ₹/kg"), f.rate, Modifier.weight(1f)) { f = f.copy(rate = it) }
                    Row(Modifier.weight(1.2f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(f.mode == "credit", { f = f.copy(mode = "credit") }, { Text(tr("1 · Credit")) }); FilterChip(f.mode == "cash", { f = f.copy(mode = "cash") }, { Text(tr("2 · Cash")) })
                    }
                    Num(tr("Boxes"), f.boxes, Modifier.weight(0.8f), decimal = false) { f = f.copy(boxes = it) }
                    Column(Modifier.weight(1f)) { Text(tr("Amount"), color = Muted); Text(if (amount > 0) rupeesSign(amount) else "–", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                    Button({ save() }, enabled = !busy, modifier = Modifier.height(56.dp)) { Text(if (busy) "Saving…" else if (edit != null) "Save change" else "Add line", fontSize = 18.sp) }
                }
                val lot = if (f.vendorId.isNotBlank() && f.itemId.isNotBlank()) day?.optJSONArray("farmers").objs().firstOrNull { it.s("vendorId") == f.vendorId && it.s("itemId") == f.itemId } else null
                if (lot != null && edit == null) Text("This lot so far today: ${kgText(lot.optLong("qtyMilli"))} kg to ${lot.optInt("customers")} customer(s) · ${rupeesSign(lot.optLong("amountPaise"))} · ${lot.optInt("boxes")} boxes. Add the next customer: the farmer, vegetable and rate stay.", color = Muted)
                ErrorLine(err)
            }
        }
        ErrorLine(dErr)
        val d = day ?: run { if (dErr.isBlank()) Text(tr("Loading…")); return@Frame }
        val rows = d.optJSONArray("rows").objs(); val t = d.optJSONObject("totals") ?: JSONObject()
        val cols = listOf(TCol("lineNo", "Line", "num"), TCol("customer", "Vyapari"), TCol("itemName", "Vegetable"), TCol("qtyMilli", "Weight", "qty"), TCol("ratePaise", "Rate", "money"),
            TCol("farmer", "Farmer"), TCol("mode", "Type", text = { if (it.s("mode") == "cash") "2 Cash" else "1 Credit" }), TCol("amountPaise", "Amount", "money"),
            TCol("boxes", "Boxes", "num", text = { if (it.optInt("boxes") == 0) "" else "${it.optInt("boxes")}" }), TCol("bill", "Bill · Patti", text = { listOf(it.s("invoiceNo"), it.s("pattiNo")).filter { s -> s.isNotBlank() }.joinToString(" · ") }))
        if (rows.isEmpty()) Text(tr("No sales entered for this day."), color = Muted)
        else DataGrid(cols, rows, JSONObject().put("qtyMilli", t.optLong("qtyMilli")).put("amountPaise", t.optLong("amountPaise")).put("boxes", t.optInt("boxes"))
            .put("mode", "credit ${rupeesSign(t.optLong("creditPaise"))} · cash ${rupeesSign(t.optLong("cashPaise"))}"), null, action = { x ->
                if (mayEdit && x.s("invoiceId").isBlank() && x.s("pattiId").isBlank()) {
                    OutlinedButton({ edit = x; f = SaleLine(x.s("customerId"), x.s("itemId"), qtyField(x.optLong("qtyMilli")), rupeeField(x.optLong("ratePaise")), x.s("vendorId"), x.s("mode"), if (x.optInt("boxes") > 0) "${x.optInt("boxes")}" else "") }) { Text(tr("Edit")) }
                    TextButton({ del = x }) { Text(tr("Delete"), color = Bad) }
                }
            })
        if (rows.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { Text(tr("By farmer (total kg)"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                DataGrid(listOf(TCol("farmer", "Farmer", text = { listOf(it.s("farmerCode"), it.s("farmer")).filter { s -> s.isNotBlank() }.joinToString(" · ") }), TCol("itemName", "Vegetable"),
                    TCol("qtyMilli", "Total kg", "qty"), TCol("amountPaise", "Value", "money"), TCol("boxes", "Boxes", "num"), TCol("customers", "Buyers", "num")), d.optJSONArray("farmers").objs(),
                    JSONObject().put("qtyMilli", t.optLong("qtyMilli")).put("amountPaise", t.optLong("amountPaise")).put("boxes", t.optInt("boxes")), null) }
            Column(Modifier.weight(1f)) { Text(tr("By customer (billable)"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                DataGrid(listOf(TCol("customer", "Customer"), TCol("qtyMilli", "Kg", "qty"), TCol("creditPaise", "Credit", "money"), TCol("cashPaise", "Cash", "money"), TCol("amountPaise", "Billable", "money"), TCol("boxes", "Boxes", "num")),
                    d.optJSONArray("customers").objs(), JSONObject().put("qtyMilli", t.optLong("qtyMilli")).put("creditPaise", t.optLong("creditPaise")).put("cashPaise", t.optLong("cashPaise")).put("amountPaise", t.optLong("amountPaise")).put("boxes", t.optInt("boxes")), null) }
        }
        // farmers' trays of the day
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Farmers' trays"), Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                    if (listOf("veg", "vegpurchase", "vegsell").any { vm.can(it) }) { OutlinedButton({ tray = Triple("from_vendor", f.vendorId, "" to "") }) { Text(tr("+ Trays received")) }; Spacer(Modifier.width(8.dp))
                        OutlinedButton({ tray = Triple("to_vendor", f.vendorId, "" to "") }) { Text(tr("+ Trays given back")) } }
                }
                val ft = d.optJSONArray("farmerTrays").objs()
                if (ft.isEmpty()) Text(tr("No farmer trays for this day."), color = Muted)
                else DataGrid(listOf(TCol("farmer", "Farmer", text = { listOf(it.s("farmerCode"), it.s("farmer")).filter { s -> s.isNotBlank() }.joinToString(" · ") }), TCol("before", "With us before", "num"),
                    TCol("received", "Received today", "num", text = { if (it.optInt("received") == 0) "" else "${it.optInt("received")}" }), TCol("given", "Given back today", "num", text = { if (it.optInt("given") == 0) "" else "${it.optInt("given")}" }),
                    TCol("after", "With us now", "num")), ft, null, null)
                Text(tr("'With us' is the farmer's trays we hold: received from them less given back (Trays ledger)."), color = Muted, fontSize = 14.sp)
            }
        }
    }
    del?.let { x -> ReasonDialog("Delete line ${x.optInt("lineNo")}", "", "Why?", "Delete", true, { del = null }) { why -> vm.api.send("/veg/day-sales/${x.s("id")}/delete", "POST", JSONObject().put("reason", why)); vm.toast = "Line deleted"; del = null; reload() } }
    tray?.let { (type, vid, qn) ->
        var vendor by remember { mutableStateOf(vid) }; var qty by remember { mutableStateOf(qn.first) }; var note by remember { mutableStateOf(qn.second) }; var e by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { tray = null }, title = { Text(if (type == "from_vendor") "Trays received from the farmer today" else "Trays given back to the farmer today") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Picker(tr("Farmer"), farmers.firstOrNull { it.id == vendor }?.label().orEmpty(), farmers, { it.label() }) { vendor = it.id }
                Num(tr("Trays"), qty, Modifier.fillMaxWidth(), decimal = false) { qty = it }
                OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest)
                ErrorLine(e)
            } },
            confirmButton = { Button({
                if (vendor.isBlank() || (qty.toIntOrNull() ?: 0) <= 0) { e = "Choose the farmer and enter the trays"; return@Button }
                vm.viewModelScopeLaunch { try { vm.api.send("/veg/trays", "POST", JSONObject().put("type", type).put("partyId", vendor).put("qty", qty).put("date", date).put("note", note))
                    vm.toast = if (type == "from_vendor") "Trays received noted" else "Trays given back noted"; tray = null; reload() } catch (x: Exception) { e = x.message ?: "" } }
            }) { Text(tr("Save")) } },
            dismissButton = { TextButton({ tray = null }) { Text(tr("Cancel")) } })
    }
}

// ------------------------------------------------------------------ Patti rate fixing

/** The typed boxes of a row: qty1, rate1, qty2, rate2, amount, each pair's boxes; own = the owner's figures from the link; auto = a weight filled in by itself (not typed). */
private data class Fx(val qty1: String = "", val rate1: String = "", val qty2: String = "", val rate2: String = "", val amount: String = "", val own: Pair<String, String>? = null,
                      val boxes1: String = "", val boxes2: String = "", val auto: String = "")

/** The Patti amount typed (rate 1 left blank, no second pair): rate 1 is the amount ÷ weight 1 (blank weight: the kg sold). The web's eff. */
private fun eff(e: Fx?, kgMilli: Long): Fx { val x = e ?: Fx(); val q = if (has(x.qty1)) parseMilli(x.qty1) ?: 0 else kgMilli; val a = toPaise(x.amount) ?: 0
    return if (has(x.amount) && !has(x.rate1) && !has(x.qty2) && !has(x.rate2) && q > 0 && a > 0) x.copy(rate1 = String.format(java.util.Locale.US, "%.2f", a * 10.0 / q)) else x }

private fun pk(b: Int, g: Int) = listOfNotNull(b.takeIf { it > 0 }?.let { "$it box" }, g.takeIf { it > 0 }?.let { "$it bag" }).joinToString(" + ")
private fun rowGroup(r: JSONObject) = r.s("vendorId") + "|" + r.s("itemId") + if (r.optBoolean("mudakku")) "|mud" else ""

@Composable
fun RateFixingScreen(vm: PosViewModel) {
    var saleDate by remember { mutableStateOf(vm.dayFor.ifBlank { nToday() }) }; var pattiDate by remember { mutableStateOf(saleDate) }
    var pct by remember { mutableStateOf("") }; val ed = remember { mutableStateMapOf<String, Fx>() }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var peek by remember { mutableStateOf("") }   // the row whose Patti weight / rate box is in use: its arrivals and sales of the day are listed under it
    val (data, dErr, reload) = rememberLoad(vm, saleDate) { vm.api.get("/veg/rate-fixing?date=$saleDate") }
    LaunchedEffect(data) { if (data != null) { pct = data.opt("commissionPct")?.toString().orEmpty(); ed.clear(); peek = ""
        // each unsold line's Patti weight starts from its closing stock weighed on Load stock and the loose kg left in opened bags (auto: not counted as typed)
        data.optJSONArray("left").objs().forEach { x -> val w = x.optLong("weighedMilli") + x.optLong("looseLeftMilli"); if (w > 0) { val q = qtyField(w); ed["lf:" + x.s("key")] = Fx(qty1 = q, auto = q) } }
        // the weights and rates saved before (Save rates) are in the boxes again
        data.optJSONArray("saved").objs().forEach { x -> val p = x.optJSONArray("pairs").objs(); val p1 = p.getOrNull(0); val p2 = p.getOrNull(1)
            ed[x.s("key")] = Fx(qty1 = p1?.let { qtyField(it.optLong("qtyMilli")) }.orEmpty(), rate1 = p1?.let { rupeeField(it.optLong("ratePaise")) }.orEmpty(), boxes1 = p1?.optInt("boxes")?.takeIf { it > 0 }?.toString().orEmpty(),
                qty2 = p2?.let { qtyField(it.optLong("qtyMilli")) }.orEmpty(), rate2 = p2?.let { rupeeField(it.optLong("ratePaise")) }.orEmpty(), boxes2 = p2?.optInt("boxes")?.takeIf { it > 0 }?.toString().orEmpty()) }
    } }
    val buy = vm.can("veg") || vm.can("vegpurchase")
    Frame(vm, tr("Patti rate fixing"), wide = 1700.dp) {
        Head(tr("Patti rate fixing"), "One line per farmer and vegetable sold that day: the kg sold, the sale value and the average rate. Enter the Patti weight and rate (left blank: the kg sold at the average rate; a second pair when part is at another rate), then Save rates: each farmer's Farmer Patti fills them in.") {
            if (listOf("vegreports", "veg", "vegapprove").any { vm.can(it) }) OutlinedButton({ vm.openReport("ratefixing", saleDate, saleDate) }) { Text(tr("Report · every day")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            DayPicker("Sale date", saleDate) { saleDate = minOf(it, nToday()); pattiDate = saleDate }
            DayPicker("Patti date", pattiDate) { pattiDate = minOf(it, nToday()) }
            Num(tr("Commission %"), pct, Modifier.width(160.dp)) { pct = it }
        }
        ErrorLine(dErr)
        val d = data ?: run { if (dErr.isBlank()) Text(tr("Loading…")); return@Frame }
        val rows = d.optJSONArray("rows").objs(); val fixed = d.optJSONArray("fixed").objs(); val left = d.optJSONArray("left").objs()
        val returned = d.optJSONArray("returned").objs(); val loadStock = d.optJSONArray("loadStock").objs()
        if (buy) OwnerLinkPanel(vm, saleDate, d, current = {
            // the figures now on the sheet (Patti weight / rate 1 as the office left them), for Send again to owner
            (rows.map { r -> val e = ed[r.s("key")] ?: Fx(); JSONObject().put("kind", "row").put("key", r.s("key")).put("weight", e.qty1).put("rate", e.rate1) } +
                left.map { x -> val e = ed["lf:" + x.s("key")] ?: Fx(); JSONObject().put("kind", "left").put("key", x.s("key")).put("weight", if (has(e.qty1) && e.qty1 != e.auto) e.qty1 else "").put("rate", e.rate1) })
                .filter { it.s("weight").isNotBlank() || it.s("rate").isNotBlank() }
        }) { rates -> rates.forEach { r -> val k = (if (r.s("kind") == "left") "lf:" else "") + r.s("key"); val cur = ed[k] ?: Fx()
            ed[k] = cur.copy(qty1 = if (r.s("weight").isNotBlank()) r.s("weight") else cur.qty1, rate1 = if (r.s("rate").isNotBlank()) r.s("rate") else cur.rate1, amount = if (r.s("rate").isNotBlank()) "" else cur.amount, own = r.s("weight") to r.s("rate")) } }
        if (rows.isEmpty() && fixed.isEmpty() && left.isEmpty()) { Text(tr("Nothing sold that day is waiting for a Patti."), color = Muted); return@Frame }

        // Goods returned within two days of the bill (one per farmer and vegetable): split off the sale. The sale keeps the rest (weight 1: the kg sold less the
        // returned kg, at the average of the rest) and the returned kg is the second pair (at the billed rate unless the office adjusts it). All of it returned: one pair.
        val rtOf = { r: JSONObject -> returned.firstOrNull { it.s("key") == r.s("key") } }
        fun withRet(r: JSONObject, e: Fx): Fx { val rt = rtOf(r) ?: return e; var n = e; val rk = rt.optLong("kgMilli"); val net = r.optLong("qtyMilli") - rk; val brate = rt.optLong("billedRatePaise")
            if (net > 0) {
                if (!has(n.qty1)) n = n.copy(qty1 = qtyField(net))
                if (!has(n.rate1) && !has(n.amount)) n = n.copy(rate1 = rupeeField(maxOf(0L, Math.round((r.optLong("valuePaise") - lineAmount(rk, brate)) * 1000.0 / net))))
                if (!has(n.qty2)) n = n.copy(qty2 = qtyField(rk)); if (!has(n.rate2)) n = n.copy(rate2 = rupeeField(brate))
            } else {
                if (!has(n.qty1)) n = n.copy(qty1 = if (has(n.qty2)) n.qty2 else qtyField(rk)); if (!has(n.rate1)) n = n.copy(rate1 = if (has(n.rate2)) n.rate2 else rupeeField(brate))
                n = n.copy(qty2 = "", rate2 = "")
            }
            return n }
        // A vegetable sold at two rates (30 boxes at ₹80, 20 boxes at ₹85): weight / rate 1 and 2 start as the kg sold at each rate. More than two: the average.
        fun withRates(r: JSONObject, e: Fx): Fx { val t = if (!r.optBoolean("byBox")) r.optJSONArray("rates").objs().takeIf { it.size == 2 } else null
            if (t == null || has(e.amount)) return e
            if (e.own != null && !has(e.qty2) && !has(e.rate2)) return e   // the owner's weight / rate (from the link) are for the whole row
            val second = !has(e.qty1) || has(e.qty2) || has(e.rate2)
            var n = e.copy(qty1 = if (has(e.qty1)) e.qty1 else qtyField(t[0].optLong("qtyMilli")), rate1 = if (has(e.rate1)) e.rate1 else rupeeField(t[0].optLong("ratePaise")))
            if (second) { n = n.copy(qty2 = if (has(e.qty2)) e.qty2 else qtyField(t[1].optLong("qtyMilli")), rate2 = if (has(e.rate2)) e.rate2 else rupeeField(t[1].optLong("ratePaise")))
                if (!has(e.qty1) && !has(e.qty2) && t[0].optInt("boxes") + t[1].optInt("boxes") == r.optInt("boxes")) n = n.copy(boxes1 = "${t[0].optInt("boxes")}", boxes2 = "${t[1].optInt("boxes")}") }
            return n }
        fun filled(r: JSONObject, e: Fx? = null): Fx = (e ?: Fx()).let { if (rtOf(r) != null) withRet(r, it) else withRates(r, it) }
        // the preview (the web's fixPreview): each row's Patti value, the commission and what the farmers are paid
        val edEff = rows.associate { r -> r.s("key") to eff(filled(r, ed[r.s("key")]), r.optLong("qtyMilli")) }
        val bp = pct.trim().takeIf { Regex("^\\d+(\\.\\d{1,2})?$").matches(it) && it.toDouble() <= 100 }?.let { Math.round(it.toDouble() * 100) }
        val errors = mutableListOf<String>(); if (bp == null) errors += "The commission is a percentage from 0 to 100"
        val byKey = mutableMapOf<String, Long>(); val byFarmer = linkedMapOf<String, Long>()
        rows.forEach { r -> val e = edEff[r.s("key")] ?: Fx(); val name = "${r.s("farmer")} · ${r.s("itemName").substringBefore(" · ")}"
            val q1 = if (has(e.qty1)) parseMilli(e.qty1) ?: 0 else r.optLong("qtyMilli"); val p1 = if (has(e.rate1)) parsePaise(e.rate1) else r.optLong("avgRatePaise")
            if (q1 <= 0) errors += "$name: enter the Patti weight 1"; if (has(e.rate1) && p1 == null) errors += "$name: the Patti rate 1 is not a number"
            var v = if (q1 > 0 && (p1 ?: -1) >= 0) lineAmount(q1, p1!!) else 0L
            if (has(e.qty2) || has(e.rate2)) { val q2 = parseMilli(e.qty2) ?: 0; val p2 = parsePaise(e.rate2)
                if (q2 <= 0) errors += "$name: enter the Patti weight 2" else if (p2 == null) errors += "$name: enter the Patti rate 2" else v += lineAmount(q2, p2) }
            byKey[r.s("key")] = v; byFarmer[r.s("vendorId")] = (byFarmer[r.s("vendorId")] ?: 0) + v }
        val goods = byFarmer.values.sum(); val commission = if (bp == null) 0 else byFarmer.values.sumOf { Math.floorDiv(it * bp + 5000, 10000) }
        val deductions = d.optJSONObject("deductions"); val ded = byFarmer.keys.sumOf { deductions?.optLong(it) ?: 0 }
        val net = (goods - commission - ded).let { if (it > 0) Math.floorDiv(it + 50, 100) * 100 else it }
        val lfKey = { x: JSONObject -> "lf:" + x.s("key") }
        val lfVal = { x: JSONObject -> val e = eff(ed[lfKey(x)], 0); val q = parseMilli(e.qty1) ?: 0; val p = parsePaise(e.rate1) ?: 0; if (q > 0 && p > 0) lineAmount(q, p) else 0L }
        val lfTyped = left.filter { x -> ed[lfKey(x)]?.let { (has(it.qty1) && it.qty1 != it.auto) || has(it.rate1) || has(it.amount) } == true }
        val leftOf = { r: JSONObject -> left.firstOrNull { it.s("vendorId") == r.s("vendorId") && it.s("itemId") == r.s("itemId") && it.optBoolean("mudakku") == r.optBoolean("mudakku") } }
        val leftText = { x: JSONObject? -> if (x == null) "" else listOfNotNull(x.optInt("boxes").takeIf { it > 0 }?.let { "$it boxes" }, x.optInt("bags").takeIf { it > 0 }?.let { "$it bags" },
            x.optLong("kgMilli").takeIf { it > 0 }?.let { kgText(it) + " kg" }, x.optLong("weighedMilli").takeIf { it > 0 }?.let { "(${kgText(it)} kg weighed)" }).joinToString(" · ") }
        val vegName = { r: JSONObject -> r.s("itemName") + if (r.optBoolean("mudakku")) " Mudakku" else "" }
        val fxKey = { r: JSONObject -> "fx:" + r.s("key") }
        val fxEdited = fixed.filter { r -> (r.optJSONArray("pattiLines")?.length() ?: 0) > 0 && ed[fxKey(r)]?.let { listOf(it.qty1, it.rate1, it.qty2, it.rate2, it.amount).any { s -> s.isNotBlank() } } == true }
        // a vegetable's rows: sold by the box, whole sold by weight, the loose kg (in that order); the unsold and load stock lines go under the last of them
        val firstOfGroup = { r: JSONObject -> rows.firstOrNull { rowGroup(it) == rowGroup(r) } === r }
        val lastOfGroup = { r: JSONObject -> rows.lastOrNull { rowGroup(it) == rowGroup(r) } === r }
        val leftAt = { r: JSONObject -> if (!lastOfGroup(r)) emptyList() else left.filter { it.s("key") == rowGroup(r) } }
        val lsOf = { k: String -> loadStock.firstOrNull { it.s("key") == k } }
        val soldKeys = (rows + fixed).map { rowGroup(it) }.toSet()
        val rowsNote = { r: JSONObject -> listOfNotNull(
            if (r.optBoolean("byBox")) "By the box · Patti wt: boxes · rate: ₹ per box" else null,
            if (r.optBoolean("whole")) "Sold whole · whole boxes / bags sold by their weight" else null,
            if (!r.optBoolean("byBox") && !r.optBoolean("whole") && !firstOfGroup(r)) "Loose kg" else null,
            r.optJSONArray("rates").objs().takeIf { !r.optBoolean("byBox") && it.size > 1 }?.let { rs -> "Sold at: " + rs.joinToString("; ") { x -> (if (x.optInt("boxes") > 0) "${x.optInt("boxes")} box · " else "") + "${kgText(x.optLong("qtyMilli"))} kg @ ${rupeesSign(x.optLong("ratePaise"))}" } +
                if (rs.size > 2) " · more than 2 rates: blank boxes pay the average" else "" }).joinToString("\n") }

        // the sheet: a row per farmer and vegetable sold, the rows already in a Patti (read only), and the unsold stock rows
        @Composable fun Box(k: String, field: String, hint: String, w: Int = 110) {
            val e = ed[k] ?: Fx(); val v = when (field) { "qty1" -> e.qty1; "rate1" -> e.rate1; "qty2" -> e.qty2; "rate2" -> e.rate2; else -> e.amount }
            val own = e.own?.let { (field == "qty1" && it.first == v && v.isNotBlank()) || (field == "rate1" && it.second == v && v.isNotBlank()) } == true
            val auto = field == "qty1" && v.isNotBlank() && v == e.auto
            Box(Modifier.width(w.dp).background(if (own) Color(0xFFFFE9A8) else if (v.isNotBlank() && !auto) Color(0xFFE3F7E9) else Color.White)) {
                Num(hint, v, Modifier.fillMaxWidth(), onPick = { if (rows.any { it.s("key") == k }) peek = k }) { nv -> ed[k] = when (field) { "qty1" -> e.copy(qty1 = nv); "rate1" -> e.copy(rate1 = nv); "qty2" -> e.copy(qty2 = nv); "rate2" -> e.copy(rate2 = nv); else -> e.copy(amount = nv) } }
            }
        }
        @Composable fun C(s: String, w: Int, bold: Boolean = false, color: Color = Color.Black, end: Boolean = true) = Text(s, Modifier.width(w.dp).padding(horizontal = 4.dp), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = color, textAlign = if (end) TextAlign.End else TextAlign.Start, fontSize = 15.sp)
        val farmerName = { r: JSONObject -> listOf(r.s("farmerCode"), r.s("farmer")).filter { it.isNotBlank() }.joinToString(" · ") }
        @Composable fun LeftRow(x: JSONObject) { val k = lfKey(x)
            Row(Modifier.background(Color(0x0DB42318)).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                C("↳ " + farmerName(x), 200, end = false)
                Column(Modifier.width(170.dp).padding(horizontal = 4.dp)) { Text(vegName(x) + " · Unsold", color = Color(0xFF7A5A00))
                    val loads = x.optJSONArray("loads"); if (loads != null && loads.length() > 0) Text((0 until loads.length()).joinToString(", ") { loads.optString(it) }, fontSize = 12.sp, color = Muted) }
                C("", 100); C("", 110); C(if (x.optLong("avgRatePaise") != 0L) rupeesSign(x.optLong("avgRatePaise")) else "", 90); C(if (x.optInt("boxes") == 0) "" else "${x.optInt("boxes")}", 60)
                C(leftText(x), 170, true, Bad)
                if (buy) { Box(k, "qty1", qtyField(if (x.optLong("weighedMilli") != 0L) x.optLong("weighedMilli") else x.optLong("kgMilli"))); Box(k, "rate1", if (has(ed[k]?.amount)) eff(ed[k], 0).rate1 else "")
                    C("", 110); C("", 110); Box(k, "amount", "", 120); C(if (lfVal(x) != 0L) rupeesSign(lfVal(x)) else "", 120, true) }
            }
            HorizontalDivider(color = Color(0xFFE5ECE7)) }
        // a return within two days of the bill: its own line under the sale, its Patti weight and rate in the row's second pair
        @Composable fun ReturnedRow(r: JSONObject, rt: JSONObject) { val e = edEff[r.s("key")] ?: Fx(); val two = r.optLong("qtyMilli") - rt.optLong("kgMilli") > 0
            val q = parseMilli(if (two) e.qty2 else e.qty1) ?: 0; val p0 = parsePaise(if (two) e.rate2 else e.rate1) ?: -1
            Row(Modifier.background(Color(0x17C88A00)).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                C("↳ " + farmerName(r), 200, end = false)
                Column(Modifier.width(170.dp).padding(horizontal = 4.dp)) { Text(vegName(r) + " · Returned", color = Color(0xFF7A5A00))
                    Text((rt.optJSONArray("nos").objsOrStrings() + rt.optJSONArray("invoices").objsOrStrings()).joinToString(", "), fontSize = 12.sp, color = Muted) }
                C("− " + kgText(rt.optLong("kgMilli")), 100, color = Bad); C("− " + rupeesSign(rt.optLong("creditPaise")), 110, color = Bad); C(rupeesSign(rt.optLong("billedRatePaise")), 90)
                C(listOfNotNull(rt.optInt("boxes").takeIf { it > 0 }?.let { "$it box" }, rt.optInt("bags").takeIf { it > 0 }?.let { "$it bag" }).joinToString(" · "), 60); C("", 170)
                if (two) { C("", 110); C("", 110); Box(r.s("key"), "qty2", qtyField(rt.optLong("kgMilli"))); Box(r.s("key"), "rate2", rupeeField(rt.optLong("billedRatePaise"))) }
                else Text("all of it came back: enter its Patti weight and adjusted rate on the line above (weight 1, rate 1)", Modifier.width(440.dp).padding(horizontal = 4.dp), color = Muted, fontSize = 13.sp)
                C("", 120); C(if (q > 0 && p0 >= 0) rupeesSign(lineAmount(q, p0)) else "", 120, true)
            }
            HorizontalDivider(color = Color(0xFFE5ECE7)) }
        // the day's load stock of the farmer's vegetable: whole packs sold (and their kg), packs opened (their kg, loose kg sold), whole packs left, loose kg left
        @Composable fun LoadRow(g: JSONObject) {
            val sold = g.optInt("soldBoxes") + g.optInt("soldBags"); val leftN = g.optInt("leftBoxes") + g.optInt("leftBags")
            val s = "Load stock ${g.optJSONArray("loads").objsOrStrings().joinToString(", ")}:   " +
                "1. Sold whole ${pk(g.optInt("soldBoxes"), g.optInt("soldBags")).ifBlank { "0" }}" + (if (sold > 0) " = ${kgText(g.optLong("soldPackMilli"))} kg" + (if (g.optBoolean("estimated")) " (kg per pack, estimated)" else "") else "") +
                "   2. Opened ${pk(g.optInt("openedBoxes"), g.optInt("openedBags")).ifBlank { "0" }}" + (if (g.optLong("looseMilli") > 0) " · total ${kgText(g.optLong("looseMilli"))} kg · sold ${kgText(g.optLong("soldLooseMilli"))} kg" else "") +
                "   3. Pending whole ${pk(g.optInt("leftBoxes"), g.optInt("leftBags")).ifBlank { "0" }}" + (if (leftN > 0) " = ${kgText(g.optLong("leftPackMilli"))} kg (" + (if (g.optBoolean("weighed")) "closing stock weighed" else "estimated: enter the closing stock on Load stock") + ")" else "") +
                "   4. Opened, pending ${kgText(g.optLong("looseLeftMilli"))} kg"
            Row(Modifier.background(Color(0xFFF3F7FC)).padding(vertical = 6.dp)) { Spacer(Modifier.width(200.dp)); Text(s, Modifier.width(1400.dp).padding(horizontal = 4.dp), fontSize = 14.sp, color = Ink) }
            HorizontalDivider(color = Color(0xFFE5ECE7)) }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp)) {
                Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    C("Farmer", 200, true, Ink, false); C("Vegetable", 170, true, Ink, false); C("Sale kg", 100, true, Ink); C("Sale value", 110, true, Ink); C("Average", 90, true, Ink); C("Boxes", 60, true, Ink)
                    C("Left in stock", 170, true, Bad); C("Patti wt 1", 110, true, Ink); C("Patti rate 1", 110, true, Ink); C("Patti wt 2", 110, true, Ink); C("Patti rate 2", 110, true, Ink); C("Patti amount", 120, true, Ink); C("Patti value", 120, true, Ink)
                }
                rows.forEach { r -> val k = r.s("key"); val e = ed[k]; val f = filled(r, e); val rt = rtOf(r); val box = r.optBoolean("byBox"); val sub = !firstOfGroup(r)
                    Row(Modifier.background(if (box || r.optBoolean("whole")) Color(0x0F1F6FD1) else Color.Transparent).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        C((if (sub) "↳ " else "") + farmerName(r), 200, end = false)
                        Column(Modifier.width(170.dp).padding(horizontal = 4.dp)) { Text(vegName(r), fontSize = 15.sp); rowsNote(r).takeIf { it.isNotBlank() }?.let { Text(it, fontSize = 12.sp, color = Color(0xFF1F5FA8)) } }
                        C(if (box) "${r.optInt("boxes")} box" else kgText(r.optLong("qtyMilli")), 100); C(rupeesSign(r.optLong("valuePaise")), 110)
                        C(rupeesSign(r.optLong("avgRatePaise")) + if (box) "/box" else "", 90); C(if (r.optInt("boxes") == 0) "" else "${r.optInt("boxes")}", 60)
                        C(if (!lastOfGroup(r)) "" else leftText(leftOf(r)), 170, color = Bad)
                        Box(k, "qty1", f.qty1.ifBlank { qtyField(r.optLong("qtyMilli")) }); Box(k, "rate1", if (has(e?.amount)) edEff[k]?.rate1.orEmpty() else f.rate1.ifBlank { rupeeField(r.optLong("avgRatePaise")) })
                        if (rt != null) Text(if (r.optLong("qtyMilli") - rt.optLong("kgMilli") > 0) "returned goods: on the line below" else "", Modifier.width(220.dp).padding(horizontal = 4.dp), color = Muted, fontSize = 13.sp)
                        else { Box(k, "qty2", if (has(e?.amount)) "" else f.qty2); Box(k, "rate2", if (has(e?.amount)) "" else f.rate2) }
                        Box(k, "amount", "", 120); C(rupeesSign(byKey[k] ?: 0), 120, true)
                    }
                    HorizontalDivider(color = Color(0xFFE5ECE7))
                    if (peek == k) RowDetail(vm, saleDate, r) { peek = "" }
                    if (rt != null) ReturnedRow(r, rt)
                    leftAt(r).forEach { LeftRow(it) }
                    if (lastOfGroup(r)) lsOf(rowGroup(r))?.let { LoadRow(it) }
                }
                fixed.forEach { r -> Row(Modifier.background(Color(0x09000000)).padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.width(200.dp).padding(horizontal = 4.dp)) { Text(farmerName(r))
                            Text("Patti ${r.s("pattiNo")} ✓", Modifier.clickable { vm.go("/veg/pattis/" + r.s("pattiId")) }, color = Color(0xFF1565C0), fontSize = 13.sp) }
                        C(vegName(r), 170, end = false); C(kgText(r.optLong("qtyMilli")), 100); C(rupeesSign(r.optLong("valuePaise")), 110); C(rupeesSign(r.optLong("avgRatePaise")), 90); C(if (r.optInt("boxes") == 0) "" else "${r.optInt("boxes")}", 60)
                        C(leftText(leftOf(r)), 170, color = Bad)
                        // already in a Patti: read only here (as made); changed on the Patti itself
                        Column(Modifier.width(110.dp).padding(horizontal = 4.dp), horizontalAlignment = Alignment.End) { Text(if (r.optLong("qty1Milli") != 0L) kgText(r.optLong("qty1Milli")) else "")
                            if (r.s("pattiId").isNotBlank() && buy) Text(tr("Change on the Patti"), Modifier.clickable { vm.go("/veg/pattis/" + r.s("pattiId")) }, color = Color(0xFF1565C0), fontSize = 12.sp) }
                        C(if (r.optLong("qty1Milli") != 0L) rupeesSign(r.optLong("rate1Paise")) else "", 110); C(if (r.optLong("qty2Milli") != 0L) kgText(r.optLong("qty2Milli")) else "", 110)
                        C(if (r.optLong("qty2Milli") != 0L) rupeesSign(r.optLong("rate2Paise")) else "", 110); C("", 120)
                        C(if (r.optLong("qty1Milli") != 0L) rupeesSign(lineAmount(r.optLong("qty1Milli"), r.optLong("rate1Paise")) + lineAmount(r.optLong("qty2Milli"), r.optLong("rate2Paise"))) else "", 120, true)
                    }
                    HorizontalDivider(color = Color(0xFFE5ECE7))
                    if (rows.none { it.s("key") == rowGroup(r) }) left.filter { it.s("key") == rowGroup(r) }.forEach { LeftRow(it) } }
                left.filter { it.s("key") !in soldKeys }.forEach { x -> LeftRow(x); lsOf(x.s("key"))?.let { LoadRow(it) } }
                val dt = d.optJSONObject("day") ?: d.optJSONObject("totals") ?: JSONObject()
                Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 8.dp)) {
                    C("Total sales amount", 370, true, Ink, false); C(kgText(dt.optLong("qtyMilli")), 100, true); C(rupeesSign(dt.optLong("valuePaise")), 110, true); C("", 90); C(if (dt.optInt("boxes") == 0) "" else "${dt.optInt("boxes")}", 60, true)
                    C("", 170 + 110 * 4 + 120); C(rupeesSign((if (rows.isNotEmpty()) goods else 0) + left.sumOf { lfVal(it) }), 120, true)
                }
            }
        }
        // by vegetable, all farmers (kg and average from the loose kg only: box sales leave their kg out)
        val byVeg = linkedMapOf<String, LongArray>()   // kg, value, boxes, kg value
        (rows + fixed).forEach { r -> val a = byVeg.getOrPut(vegName(r)) { LongArray(4) }; val bx = r.optBoolean("byBox")
            a[0] += if (bx) 0 else r.optLong("qtyMilli"); a[1] += r.optLong("valuePaise"); a[2] += r.optInt("boxes").toLong(); a[3] += if (bx) 0 else r.optLong("valuePaise") }
        val leftByVeg = mutableMapOf<String, JSONObject>(); left.forEach { lt -> val o = leftByVeg.getOrPut(vegName(lt)) { JSONObject() }
            listOf("boxes", "bags", "kgMilli", "weighedMilli").forEach { k -> o.put(k, o.optLong(k) + lt.optLong(k)) }; byVeg.getOrPut(vegName(lt)) { LongArray(4) } }
        if (byVeg.isNotEmpty()) { Text(tr("By vegetable (all farmers)"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("name", "Vegetable"), TCol("kg", "Total kg sold", "qty", text = { if (it.optLong("kg") == 0L) "" else kgText(it.optLong("kg")) }),
                TCol("value", "Sale value", "money", text = { if (it.optLong("kg") == 0L) "" else rupeesSign(it.optLong("value")) }),
                TCol("avg", "Average price / kg", "money", text = { if (it.optLong("kg") == 0L) "" else rupeesSign(Math.round(it.optLong("kgValue") * 1000.0 / it.optLong("kg"))) }),
                TCol("boxes", "Boxes", "num", text = { if (it.optLong("boxes") == 0L) "" else "${it.optLong("boxes")}" }), TCol("left", "Left in stock", text = { leftText(leftByVeg[it.s("name")]) })),
                byVeg.entries.sortedBy { it.key }.map { (n, a) -> JSONObject().put("name", n).put("kg", a[0]).put("value", a[1]).put("boxes", a[2]).put("kgValue", a[3]) }, null, null) }
        // Print: the list exactly as on screen (all its columns, the box / whole / loose / returned / unsold / load stock lines)
        val printTable = { val out = mutableListOf<List<String>>(); val blank = List(6) { "" }
            fun ed6(e: Fx?, k: String) = (e ?: Fx()).let { listOf(it.qty1, it.rate1, it.qty2, it.rate2, it.amount, rupeeField(byKey[k] ?: 0)) }
            fun leftLine(x: JSONObject) = listOf("↳ " + farmerName(x), vegName(x) + " · Unsold", "", "", if (x.optLong("avgRatePaise") != 0L) rupeeField(x.optLong("avgRatePaise")) else "", if (x.optInt("boxes") == 0) "" else "${x.optInt("boxes")}", leftText(x)) +
                (ed[lfKey(x)] ?: Fx()).let { e -> listOf(e.qty1, eff(e, 0).rate1, "", "", e.amount, if (lfVal(x) != 0L) rupeeField(lfVal(x)) else "") }
            fun loadLine(g: JSONObject) = listOf("", "Load stock ${g.optJSONArray("loads").objsOrStrings().joinToString(", ")}: sold whole ${pk(g.optInt("soldBoxes"), g.optInt("soldBags")).ifBlank { "0" }} · opened ${pk(g.optInt("openedBoxes"), g.optInt("openedBags")).ifBlank { "0" }} · pending whole ${pk(g.optInt("leftBoxes"), g.optInt("leftBags")).ifBlank { "0" }} · opened, pending ${kgText(g.optLong("looseLeftMilli"))} kg") + List(11) { "" }
            rows.forEach { r -> val k = r.s("key"); val e = edEff[k]; val box = r.optBoolean("byBox")
                out += listOf((if (!firstOfGroup(r)) "↳ " else "") + farmerName(r), vegName(r) + rowsNote(r).takeIf { it.isNotBlank() }?.let { " · " + it.replace("\n", " · ") }.orEmpty(),
                    if (box) "${r.optInt("boxes")} box" else kgText(r.optLong("qtyMilli")), rupeeField(r.optLong("valuePaise")), rupeeField(r.optLong("avgRatePaise")), if (r.optInt("boxes") == 0) "" else "${r.optInt("boxes")}",
                    if (!lastOfGroup(r)) "" else leftText(leftOf(r))) + ed6(e, k)
                rtOf(r)?.let { rt -> out += listOf("↳ " + farmerName(r), vegName(r) + " · Returned", "− " + kgText(rt.optLong("kgMilli")), "− " + rupeeField(rt.optLong("creditPaise")), rupeeField(rt.optLong("billedRatePaise")), "", "") + blank }
                leftAt(r).forEach { out += leftLine(it) }
                if (lastOfGroup(r)) lsOf(rowGroup(r))?.let { out += loadLine(it) } }
            fixed.forEach { r -> out += listOf(farmerName(r) + " · Patti ${r.s("pattiNo")} ✓", vegName(r), kgText(r.optLong("qtyMilli")), rupeeField(r.optLong("valuePaise")), rupeeField(r.optLong("avgRatePaise")), if (r.optInt("boxes") == 0) "" else "${r.optInt("boxes")}", leftText(leftOf(r)),
                if (r.optLong("qty1Milli") != 0L) kgText(r.optLong("qty1Milli")) else "", if (r.optLong("qty1Milli") != 0L) rupeeField(r.optLong("rate1Paise")) else "", if (r.optLong("qty2Milli") != 0L) kgText(r.optLong("qty2Milli")) else "",
                if (r.optLong("qty2Milli") != 0L) rupeeField(r.optLong("rate2Paise")) else "", "", if (r.optLong("qty1Milli") != 0L) rupeeField(lineAmount(r.optLong("qty1Milli"), r.optLong("rate1Paise")) + lineAmount(r.optLong("qty2Milli"), r.optLong("rate2Paise"))) else "")
                if (rows.none { it.s("key") == rowGroup(r) }) left.filter { it.s("key") == rowGroup(r) }.forEach { out += leftLine(it) } }
            left.filter { it.s("key") !in soldKeys }.forEach { x -> out += leftLine(x); lsOf(x.s("key"))?.let { out += loadLine(it) } }
            val dt = d.optJSONObject("day") ?: d.optJSONObject("totals") ?: JSONObject()
            ExportTable("PATTI RATE FIXING FOR THE DATE OF ${dmyOf(saleDate)}", d.optJSONObject("shop")?.let { it.s("nameTa").ifBlank { it.s("name") } }.orEmpty(),
                listOf("Farmer", "Vegetable", "Sale kg", "Sale value", "Average", "Boxes", "Left in stock", "Patti wt 1", "Patti rate 1", "Patti wt 2", "Patti rate 2", "Patti amount", "Patti value"), out,
                listOf("Total sales amount", "", kgText(dt.optLong("qtyMilli")), rupeeField(dt.optLong("valuePaise")), "", if (dt.optInt("boxes") == 0) "" else "${dt.optInt("boxes")}", "", "", "", "", "", "", rupeeField((if (rows.isNotEmpty()) goods else 0) + left.sumOf { lfVal(it) })),
                setOf(2, 3, 4, 5, 7, 8, 9, 10, 11, 12)) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PrintA4Button(vm, printTable); ExportButtons(vm, true, printTable) }
        if (rows.isNotEmpty()) Text("Commission $pct%: ${rupeesSign(commission)}" + (if (ded > 0) " · load charges (freight, cooly, postage…): ${rupeesSign(ded)}" else "") + " · the farmers are paid ${rupeesSign(net)}", color = Muted)
        ErrorLine(err)
        // Save rates: the weights and rates of the rows waiting for a Patti are kept for the day; no Patti is made here. Each farmer's Farmer Patti fills them in.
        fun submit() {
            err = ""
            vm.viewModelScopeLaunch {
                busy = true
                try {
                    if (fxEdited.isNotEmpty()) {   // rows already in a Patti: the weight and rate typed are saved on that Patti
                        val byPatti = linkedMapOf<String, JSONArray>()
                        fxEdited.forEach { r -> val e = eff(ed[fxKey(r)], r.optLong("qty1Milli")); val pl = r.optJSONArray("pattiLines").objs(); val a = byPatti.getOrPut(r.s("pattiId")) { JSONArray() }
                            listOf(Triple(pl.getOrNull(0), e.qty1, e.rate1), Triple(pl.getOrNull(1), e.qty2, e.rate2)).forEach { (l, q, rt) -> if (l != null && (q.isNotBlank() || rt.isNotBlank())) a.put(JSONObject().put("lineId", l.s("lineId")).put("qty", q.trim()).put("rate", rt.trim())) } }
                        byPatti.forEach { (id, a) -> if (a.length() > 0) vm.api.send("/veg/farmer-patti/$id", "PUT", JSONObject().put("reason", "Patti rate fixing ${dmyOf(saleDate)}").put("rows", a)) }
                        vm.toast = "${byPatti.size} Patti(s) saved"
                    }
                    if (rows.isNotEmpty()) {
                        val body = JSONObject().put("saleDate", saleDate).put("rows", JSONArray().also { a -> rows.forEach { r -> val e = edEff[r.s("key")] ?: Fx(); val pairs = JSONArray()
                            if (has(e.qty1) || has(e.rate1)) pairs.put(JSONObject().put("qty", if (has(e.qty1)) e.qty1 else qtyField(r.optLong("qtyMilli"))).put("rate", if (has(e.rate1)) e.rate1 else rupeeField(r.optLong("avgRatePaise"))).put("boxes", e.boxes1))
                            if (has(e.qty2) || has(e.rate2)) pairs.put(JSONObject().put("qty", e.qty2).put("rate", e.rate2).put("boxes", e.boxes2))
                            a.put(JSONObject().put("key", r.s("key")).put("pairs", pairs)) } })
                        val out = vm.api.send("/veg/rate-fixing/save", "POST", body)
                        vm.toast = "Rates saved for ${out.optInt("farmers")} farmer(s). Open Farmer Patti to make each Patti: the rates are filled in there."
                        if (lfTyped.isNotEmpty()) err = "The unsold stock rows are not saved here: pay them on the Farmer Patti (Load leftover)."
                    }
                    reload()
                } catch (x: Exception) { err = x.message ?: "Could not save" }
                busy = false
            }
        }
        if ((fxEdited.isNotEmpty() || rows.isNotEmpty() || lfTyped.isNotEmpty()) && buy) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button({ err = ""; if (rows.isNotEmpty() && errors.isNotEmpty()) { err = errors[0]; return@Button }; submit() }, enabled = !busy, modifier = Modifier.height(56.dp)) {
                Text(if (busy) "Saving…" else tr("Save rates (for Farmer Patti)"), fontSize = 18.sp) }
            Text(tr("No Patti is made here: open Farmer Patti for each farmer, the weights and rates are filled in there."), color = Muted)
        }
        val pattis = d.optJSONArray("pattis").objs()
        if (pattis.isNotEmpty()) { Text(tr("Pattis made from this day"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { pattis.forEach { p -> OutlinedButton({ vm.go("/veg/pattis/" + p.s("id")) }) { Text("${p.s("pattiNo")} · ${p.s("farmer")} · ${rupeesSign(p.optLong("netPayablePaise"))}") } } } }
    }
}

/** A JSON array of strings (or numbers) as a list of strings. */
private fun JSONArray?.objsOrStrings(): List<String> = if (this == null) emptyList() else (0 until length()).map { optString(it) }.filter { it.isNotBlank() }

/** Under a rate fixing row, while its Patti weight or rate is typed: every arrival and sale of that farmer and vegetable on the sale date (the web's RowDetail). */
@Composable
private fun RowDetail(vm: PosViewModel, date: String, r: JSONObject, onClose: () -> Unit) {
    val (data, e, _) = rememberLoad(vm, date + r.s("key")) { vm.api.get("/veg/rate-fixing/detail?date=$date&vendorId=${r.s("vendorId")}&itemId=${r.s("itemId")}" + if (r.optBoolean("mudakku")) "&mud=1" else "") }
    Column(Modifier.width(1150.dp).background(Color(0xFFFDF1D6)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${r.s("farmer")} · ${r.s("itemName")}${if (r.optBoolean("mudakku")) " (Mudakku)" else ""} · ${dmyOf(date)}: every arrival and sale", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            OutlinedButton(onClose) { Text(tr("Close")) }
        }
        ErrorLine(e)
        val d = data ?: run { if (e.isBlank()) Text(tr("Loading the arrivals and sales…"), color = Muted); return@Column }
        val rows = d.optJSONArray("rows").objs(); val t = d.optJSONObject("totals") ?: JSONObject()
        if (rows.isEmpty()) { Text("No arrival or sale of it entered on this date (it may be from a load: see the load stock line).", color = Muted); return@Column }
        val kind = mapOf("arrival" to "Arrival", "sale" to "Sales entry", "retail-box" to "Retail (by box)")
        val bb = { x: JSONObject -> listOfNotNull(x.optInt("boxes").takeIf { it > 0 }?.let { "$it box" }, x.optInt("bags").takeIf { it > 0 }?.let { "$it bag" }).joinToString(" · ") }
        DataGrid(listOf(TCol("kind", "From", text = { kind[it.s("kind")] ?: it.s("kind") }),
            TCol("ref", "No. · time", text = { it.s("ref") + (if (it.s("time").isNotBlank()) " · " + it.s("time") else "") + (if (it.s("soldOn").isNotBlank() && it.s("soldOn") != date) " · sold " + dmyOf(it.s("soldOn")) else "") }),
            TCol("buyer", "Buyer", text = { it.s("buyer") + if (it.s("shopNo").isNotBlank()) " (${it.s("shopNo")})" else "" }),
            TCol("kgMilli", "Kg", "qty", text = { if (it.optBoolean("byBox")) "" else kgText(it.optLong("kgMilli")) }),
            TCol("rejectedMilli", "Rejected", "qty", text = { if (it.optLong("rejectedMilli") == 0L) "" else kgText(it.optLong("rejectedMilli")) }),
            TCol("boxes", "Boxes / bags", text = bb), TCol("ratePaise", "Price", text = { rupeesSign(it.optLong("ratePaise")) + if (it.optBoolean("byBox")) "/box" else "" }),
            TCol("amountPaise", "Amount", "money"), TCol("invoiceNo", "Bill", text = { it.s("invoiceNo").ifBlank { if (it.s("billStatus") == "not_billed") "not billed" else "—" } })), rows,
            JSONObject().put("kind", "Total · ${rows.size} entries").put("kgMilli", t.optLong("kgMilli")).also { o -> if (t.optLong("rejectedMilli") > 0) o.put("rejectedMilli", t.optLong("rejectedMilli")) }.put("boxes", bb(t)).put("ratePaise", "avg " + rupeesSign(t.optLong("avgRatePaise"))).put("amountPaise", t.optLong("amountPaise")), null)
    }
}

/** The owner's rate link for the sale date (the web's OwnerLink): made and sent by WhatsApp; the owner enters the rates on the phone and submits; the submitted rates fill the sheet. */
@Composable
private fun OwnerLinkPanel(vm: PosViewModel, saleDate: String, data: JSONObject, current: () -> List<JSONObject> = { emptyList() }, onFill: (List<JSONObject>) -> Unit) {
    var resent by remember(saleDate) { mutableStateOf(false) }
    var link by remember(saleDate) { mutableStateOf<JSONObject?>(null) }; var url by remember(saleDate) { mutableStateOf("") }; var hours by remember { mutableStateOf("24") }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; var open by remember { mutableStateOf(false) }; var confirm by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current
    suspend fun get() { try { link = vm.api.get("/veg/rate-fixing/link?date=$saleDate").optJSONObject("link") } catch (e: Exception) { err = e.message ?: "" } }
    LaunchedEffect(saleDate) { err = ""; get() }
    // while open, look every 30 seconds for the owner's submission
    LaunchedEffect(link?.s("id"), link?.s("status")) { val l = link; if (l != null && l.s("status") == "active" && !l.optBoolean("expired")) while (true) { kotlinx.coroutines.delay(30_000); get() } }
    LaunchedEffect(link?.s("id"), link?.s("submittedAt"), data) { val l = link; if (l != null && l.s("status") == "submitted" && (l.optJSONArray("rates")?.length() ?: 0) > 0) { onFill(l.optJSONArray("rates").objs()); open = true } }
    fun act(path: String, body: JSONObject?, done: () -> Unit = {}) { busy = true; err = ""; vm.viewModelScopeLaunch { try { val r = vm.api.send(path, "POST", body); link = r.optJSONObject("link")
        if (r.s("token").isNotBlank()) url = BuildConfig.WEB_URL.trimEnd('/') + "/owner/rates/" + r.s("token"); done() } catch (e: Exception) { err = e.message ?: "" }; busy = false } }
    val l = link
    val st = when { l == null -> ""; l.s("status") == "revoked" -> "Revoked"; l.s("status") == "submitted" -> "Submitted by the owner"; l.optBoolean("expired") -> "Run out"; else -> "Open: waiting for the owner" }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Owner link"), fontWeight = FontWeight.Bold); if (st.isNotBlank()) Text(st, color = if (l?.s("status") == "submitted") Good else Color(0xFF8A6100))
                Spacer(Modifier.weight(1f)); Text(tr("Lasts"), color = Muted)
                listOf("6", "12", "24", "48", "72").forEach { h -> FilterChip(hours == h, { hours = h }, { Text("$h h") }) }
                Button({ if (l != null && l.s("status") in listOf("active", "submitted")) confirm = "new" else { act("/veg/rate-fixing/link", JSONObject().put("date", saleDate).put("hours", hours)); open = true } }, enabled = !busy) {
                    Text(if (l != null && l.s("status") != "revoked") "Regenerate Owner Link" else "Generate Owner Link") }
                // Send again to owner (after the owner submitted and the office changed some figures): a fresh link starting from the figures now on the sheet
                if (l != null && l.s("status") == "submitted") OutlinedButton({ confirm = "resend" }, enabled = !busy) { Text(tr("Send again to owner")) }
                if (l != null) TextButton({ open = !open }) { Text(if (open) "Hide" else "Details") }
            }
            ErrorLine(err)
            if (url.isNotBlank() && l?.s("status") == "active") {
                Text(url, color = Color(0xFF1565C0))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ (ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager).setPrimaryClip(android.content.ClipData.newPlainText("Owner link", url)); vm.toast = "Link copied" }) { Text(tr("Copy Link")) }
                    OutlinedButton({ ctx.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, if (resent) "Patti rates for ${dmyOf(saleDate)} were updated by the office: please check, fill the rest and submit again here $url" else "Patti rates for ${dmyOf(saleDate)}: please enter and submit the rates here $url").setPackage(null), "Share").addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text(tr("Share on WhatsApp")) }
                }
                Text(tr("This link is shown only now. To send it again later, regenerate it (the rates typed so far carry over)."), color = Muted, fontSize = 13.sp)
            }
            if (open && l != null) {
                Text("Made ${localStamp(l.s("createdAt"))} by ${l.s("createdBy")} · open until ${localStamp(l.s("expiresAt"))}", color = Muted)
                if (l.s("submittedAt").isNotBlank()) Text("Submitted ${localStamp(l.s("submittedAt"))} · ${l.optJSONArray("rates")?.length() ?: 0} row(s): filled in the sheet below. Edit them as needed and press Save rates.", color = Muted)
                if (l.s("status") == "revoked") Text("Revoked ${localStamp(l.s("revokedAt"))} ${l.s("revokedBy")}", color = Muted)
                if (l.s("reopenedAt").isNotBlank()) Text("Reopened ${localStamp(l.s("reopenedAt"))} ${l.s("reopenedBy")}", color = Muted)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if ((l.optJSONArray("rates")?.length() ?: 0) > 0) OutlinedButton({ onFill(l.optJSONArray("rates").objs()); vm.toast = "The owner's rates are filled in" }) { Text(tr("Fill in the owner's rates")) }
                    if (l.s("status") == "submitted") OutlinedButton({ confirm = "reopen" }, enabled = !busy) { Text(tr("Reopen for changes")) }
                    if (l.s("status") in listOf("active", "submitted")) OutlinedButton({ confirm = "revoke" }, enabled = !busy) { Text(tr("Revoke"), color = Bad) }
                }
            }
        }
    }
    confirm?.let { c -> AlertDialog(onDismissRequest = { confirm = null },
        title = { Text(when (c) { "new" -> "Make a new link? The link sent before stops working (the rates typed so far carry over)."; "resend" -> "Send the sheet again to the owner? A new link is made with the figures now on the sheet (your changes included); the link sent before stops working."; "reopen" -> "Reopen the link so the owner can change the rates?"; else -> "Revoke the link? It stops working at once." }) },
        confirmButton = { Button({ confirm = null; when (c) { "new" -> { resent = false; act("/veg/rate-fixing/link", JSONObject().put("date", saleDate).put("hours", hours)); open = true }
            "resend" -> act("/veg/rate-fixing/link", JSONObject().put("date", saleDate).put("hours", hours).put("rates", JSONArray(current()))) { resent = true; open = true; vm.toast = "New link made: send it to the owner" }
            "reopen" -> act("/veg/rate-fixing/link/${l!!.s("id")}/reopen", JSONObject().put("hours", hours)); else -> { act("/veg/rate-fixing/link/${l!!.s("id")}/revoke", null); url = "" } } }) { Text(tr("Yes")) } },
        dismissButton = { TextButton({ confirm = null }) { Text(tr("No")) } }) }
}

// ------------------------------------------------------------------ Credit bill

@Composable
fun CreditBillScreen(vm: PosViewModel) {
    var date by remember { mutableStateOf(vm.dayFor.ifBlank { nToday() }) }
    val (d, dErr, reload) = rememberLoad(vm, date) { vm.api.get("/veg/day-bills?date=$date") }
    var busy by remember { mutableStateOf(false) }; var err by remember { mutableStateOf("") }; var ask by remember { mutableStateOf(false) }; var del by remember { mutableStateOf<JSONObject?>(null) }
    val sell = vm.can("veg") || vm.can("vegsell")
    Frame(vm, tr("Credit bill"), wide = 1400.dp) {
        Head(tr("Credit bill"), "One bill per customer for the day, from the Sales entry lines: veg value + opening balance − today's collection = bill amount. Cash lines get a cash bill, received in full.")
        DayPicker("Enter the date", date) { date = minOf(it, nToday()) }
        ErrorLine(err); ErrorLine(dErr)
        val x = d ?: run { if (dErr.isBlank()) Text(tr("Loading…")); return@Frame }
        val waiting = x.optJSONArray("waiting").objs(); val bills = x.optJSONArray("bills").objs()
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(tr("To bill"), Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
            if (waiting.isNotEmpty() && sell) Button({ ask = true }, enabled = !busy, modifier = Modifier.height(54.dp)) { Text(if (busy) "Creating…" else "Create bills", fontSize = 18.sp) }
        }
        if (waiting.isEmpty()) Text(tr("Every line of this day is billed."), color = Muted)
        else DataGrid(listOf(TCol("customer", "Customer"), TCol("mode", "Type", text = { if (it.s("mode") == "cash") "Cash" else "Credit" }), TCol("valuePaise", "Veg. value", "money"),
            TCol("openingPaise", "Ope. balance", "money", text = { if (it.s("mode") == "cash") "–" else rupeesSign(it.optLong("openingPaise")) }),
            TCol("collectionPaise", "Today's collection", "money", text = { if (it.s("mode") == "cash") "–" else rupeesSign(it.optLong("collectionPaise")) }), TCol("billPaise", "Bill amount", "money")), waiting, null, null)
        Text(tr("Bills of the day"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        if (bills.isEmpty()) Text(tr("No bills yet for this day."), color = Muted)
        else DataGrid(listOf(TCol("invoiceNo", "Bill no.", text = { it.s("invoiceNo") + if (it.s("status") == "cancelled") " · deleted" else if (it.optBoolean("cash")) " · cash" else "" }), TCol("customer", "Customer"),
            TCol("valuePaise", "Veg. value", "money"), TCol("openingPaise", "Ope. balance", "money", text = { if (it.optBoolean("cash")) "–" else rupeesSign(it.optLong("openingPaise")) }),
            TCol("collectionPaise", "Today's collection", "money", text = { if (it.optBoolean("cash")) "–" else rupeesSign(it.optLong("collectionPaise")) }),
            TCol("billPaise", "Bill amount", "money", text = { rupeesSign(if (it.optBoolean("cash")) it.optLong("valuePaise") else it.optLong("billPaise")) })), bills, null,
            onRow = { b -> vm.openInvoice(b.s("id")) }, strike = { it.s("status") == "cancelled" }, action = { b ->
                if (b.s("status") == "posted") { OutlinedButton({ vm.reprint(b.s("id")) }) { Text("🖨 " + tr("Print")) }
                    if (listOf("veg", "vegsell", "vegapprove").any { vm.can(it) }) TextButton({ del = b }) { Text(tr("Bill delete"), color = Bad) } }
            })
    }
    if (ask) AlertDialog(onDismissRequest = { ask = false }, title = { Text("Create the bills of ${dmyOf(date)}: one per customer?") },
        confirmButton = { Button({ ask = false; busy = true; err = ""
            vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/day-bills", "POST", JSONObject().put("date", date)); val held = r.optJSONArray("held").objs()
                vm.toast = "${r.optJSONArray("bills")?.length() ?: 0} bill(s) created" + if (held.isNotEmpty()) " · not billed, over the credit limit: " + held.joinToString(", ") { it.s("customer") } else ""; reload() }
                catch (e: Exception) { err = e.message ?: "" }; busy = false } }) { Text(tr("Create bills")) } },
        dismissButton = { TextButton({ ask = false }) { Text(tr("Cancel")) } })
    del?.let { b -> ReasonDialog("Delete bill ${b.s("invoiceNo")}", "The bill is cancelled (kept, with the reason); its lines can be billed again. Money received with it is reversed.", "Why?", "Delete bill", true, { del = null }) { why ->
        vm.api.send("/veg/invoices/${b.s("id")}/cancel", "POST", JSONObject().put("reason", why)); vm.toast = "Bill deleted"; del = null; reload() } }
}
