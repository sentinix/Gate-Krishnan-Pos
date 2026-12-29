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
import org.json.JSONArray
import org.json.JSONObject

// A customer's, farmer's or transport company's own page (finance-frontend src/veg/VegMasters.jsx PartyDetail, OpeningTraysSheet, OpeningBalancesEdit,
// CreditLimitsEdit; parts.jsx AdvanceSheet), native.

/** Opens a party's own page. */
fun PosViewModel.openParty(id: String) { partyId = id; error = ""; screen = "party" }

private fun kindWord(k: String) = when (k) { "customer" -> "Customer"; "supplier" -> "Farmer"; else -> "Transport company" }

@Composable
fun PartyPageScreen(vm: PosViewModel) {
    val id = vm.partyId
    val (d, err, reload) = rememberLoad(vm, id) { vm.api.get("/veg/parties/$id") }
    var tab by remember { mutableStateOf("ledger") }; var showDel by remember { mutableStateOf(false) }; var vehicle by remember { mutableStateOf<String?>(null) }
    var pay by remember { mutableStateOf(false) }; var adv by remember { mutableStateOf(false) }; var trays by remember { mutableStateOf(false) }; var edit by remember { mutableStateOf(false) }
    var merge by remember { mutableStateOf<List<JSONObject>?>(null) }
    val p = d?.optJSONObject("party")
    Frame(vm, p?.let { (if (it.s("shopNo").isNotBlank()) it.s("shopNo") + " · " else "") + it.s("name") } ?: tr("Loading…"), wide = 1600.dp) {
        ErrorLine(err)
        if (d == null || p == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val kind = p.s("kind"); val cust = kind == "customer"
        val mayPay = if (cust) listOf("veg", "vegsell", "vegcollect", "vegdesk").any { vm.can(it) } else vm.can("veg") || vm.can("vegpurchase")
        val mayEdit = vm.can("veg") || vm.can(if (cust) "vegsell" else "vegpurchase")
        OutlinedButton({ vm.error = ""; vm.screen = when (kind) { "customer" -> "m:customer"; "supplier" -> "m:supplier"; else -> "m:transport" } }) {
            Text("‹ " + tr(when (kind) { "customer" -> "Customers"; "supplier" -> "Farmers"; else -> "Transport companies" })) }
        Head((if (p.s("shopNo").isNotBlank()) p.s("shopNo") + " · " else "") + p.s("name"), listOf(kindWord(kind), p.s("partyNo"), p.s("place"), p.s("phone"), p.s("address"), p.s("delivery")).filter { it.isNotBlank() }.joinToString(" · ")) {
            if (mayPay && p.optLong("duePaise") > 0) Button({ pay = true }) { Text(tr(if (cust) "Receive money" else "Pay")) }
            if (cust && mayPay && p.optLong("duePaise") > 0) Button({ vm.paymentTab = 3; vm.error = ""; vm.screen = "payment" }) { Text(tr("Receive invoice-wise")) }
            if (cust && (vm.can("veg") || vm.can("vegsell")) && p.optBoolean("active", true)) OutlinedButton({ vm.go("/veg/invoices/new?customer=$id") }) { Text(tr("New invoice")) }
            if (kind == "supplier" && p.optBoolean("active", true) && vm.can("vegapprove")) Button({ adv = true }) { Text(tr("Give advance")) }
            if (kind != "transport" && vm.can("vegapprove")) OutlinedButton({ trays = true }) { Text(tr("Opening trays")) }
            if (mayEdit) OutlinedButton({ edit = true }) { Text(tr("Edit")) }
            if (mayEdit) TextButton({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/parties/$id", "PUT", JSONObject().put("active", !p.optBoolean("active", true))); reload() } catch (e: Exception) { vm.toast = e.message ?: "" } } }) {
                Text(tr(if (p.optBoolean("active", true)) "Make inactive" else "Make active")) }
        }
        val due = p.optLong("duePaise")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(tr("Balance"), if (due < 0) "Advance " + rupeesSign(-due) else rupeesSign(due), tone = if (due > 0 && cust) Bad else Ink, modifier = Modifier.weight(1f))
            Stat(tr("Opening"), rupeesSign(p.optLong("openingPaise")), modifier = Modifier.weight(1f))
            when (kind) {
                "customer" -> { Stat(tr("Billed"), rupeesSign(p.optLong("billedPaise")), modifier = Modifier.weight(1f)); Stat(tr("Received"), rupeesSign(p.optLong("receivedPaise")), modifier = Modifier.weight(1f))
                    Stat(tr("Returns credited"), rupeesSign(p.optLong("returnsPaise")), modifier = Modifier.weight(1f)) }
                "supplier" -> { Stat(tr("Bought (net payable)"), rupeesSign(p.optLong("purchasedPaise")), modifier = Modifier.weight(1f)); Stat(tr("Paid"), rupeesSign(p.optLong("paidPaise")), modifier = Modifier.weight(1f))
                    Stat(tr("Sent back"), rupeesSign(p.optLong("returnsPaise")), modifier = Modifier.weight(1f)) }
                else -> { Stat(tr("Charges"), rupeesSign(p.optLong("chargesPaise")), modifier = Modifier.weight(1f)); Stat(tr("Paid"), rupeesSign(p.optLong("paidPaise")), modifier = Modifier.weight(1f)) }
            }
            if (kind != "transport") Stat(tr("Trays with them"), "${p.optInt("trays")}", modifier = Modifier.weight(1f))
        }
        // double bills of this customer: two or more on one date, merged into one (an approver)
        val invoices = d.optJSONArray("invoices").objs(); val live = invoices.filter { it.s("status") == "posted" }
        val dups = if (cust) live.groupBy { it.s("date") }.values.filter { it.size > 1 } else emptyList(); val dupIds = dups.flatten().map { it.s("id") }.toSet()
        if (dups.isNotEmpty()) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3C4))) { Column(Modifier.padding(12.dp)) {
            Text("⚠ " + tr("Two or more bills on the same date: merge them into one bill."), fontWeight = FontWeight.Bold)
            dups.forEach { g -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${dmyOf(g.first().s("date"))} · " + g.joinToString(", ") { it.s("invoiceNo") }); if (vm.can("vegapprove")) Button({ merge = g }) { Text("Merge ${g.size} into one bill") } } }
        } }
        val ledger = d.optJSONArray("ledger").objs(); val delLedger = ledger.count { !it.optBoolean("live", true) }
        val tabs = listOf("ledger" to "Statement") + (if (cust) listOf("invoices" to "Invoices (${live.size})", "buys" to "Purchases", "deliveries" to "Deliveries (${d.optJSONArray("deliveries")?.length() ?: 0})", "returns" to "Returns (${d.optJSONArray("returns")?.length() ?: 0})") else emptyList()) +
            (if (kind != "transport") listOf("trays" to "Trays (${p.optInt("trays")})") else listOf("vehicles" to "Vehicles (${d.optJSONArray("vehicles")?.length() ?: 0})", "trips" to "Trips (${d.optJSONArray("trips")?.length() ?: 0})"))
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { tabs.forEach { (k, w) -> FilterChip(tab == k, { tab = k }, { Text(tr(w)) }) } }
        if ((tab == "ledger" && delLedger > 0) || (tab == "invoices" && invoices.size > live.size)) TextButton({ showDel = !showDel }) { Text(if (showDel) "Hide deleted" else "Show deleted (${if (tab == "ledger") delLedger else invoices.size - live.size})") }
        val openRef = { r: JSONObject -> when (r.s("type")) { "invoice" -> vm.go("/veg/invoices/" + r.s("id")); "patti" -> vm.go("/veg/pattis/" + r.s("id")); "return" -> vm.go("/veg/returns/" + r.s("id")); else -> {} } }
        when (tab) {
            "ledger" -> DataGrid(listOf(TCol("date", "Date", "date"), TCol("ref", "Ref"), TCol("note", "Details", text = { it.s("note") + if (!it.optBoolean("live", true)) " · deleted" else "" }),
                TCol("debitPaise", if (cust) "Billed" else "Owed", "money", text = { if (!it.optBoolean("live", true) || it.optLong("debitPaise") == 0L) "" else rupeesSign(it.optLong("debitPaise")) }),
                TCol("creditPaise", if (cust) "Received / credited" else "Paid / returned", "money", text = { if (!it.optBoolean("live", true) || it.optLong("creditPaise") == 0L) "" else rupeesSign(it.optLong("creditPaise")) }),
                TCol("balancePaise", "Balance", "money")), ledger.filter { showDel || it.optBoolean("live", true) }, null, onRow = openRef, strike = { !it.optBoolean("live", true) })
            "invoices" -> DataGrid(listOf(TCol("invoiceNo", "Invoice", text = { it.s("invoiceNo") + if (it.s("id") in dupIds) " · Double" else "" }), TCol("date", "Date", "date"), TCol("items", "Items"),
                TCol("totalPaise", "Total", "money", text = { if (it.s("status") == "posted") rupeesSign(it.optLong("totalPaise")) else rupeesSign(0) }), TCol("status", "Status", text = { if (it.s("status") == "cancelled") "Deleted" else it.s("status").replaceFirstChar { c -> c.uppercase() } })),
                if (showDel) invoices else live, null, onRow = { vm.go("/veg/invoices/" + it.s("id")) }, strike = { it.s("status") != "posted" })
            "buys" -> DataGrid(listOf(TCol("item", "Vegetable"), TCol("qtyMilli", "kg", "qty"), TCol("amountPaise", "Amount", "money")), d.optJSONArray("purchases").objs(), null, null)
            "deliveries" -> DataGrid(listOf(TCol("no", "Delivery"), TCol("date", "Date", "date"), TCol("items", "Items"), TCol("status", "Status")), d.optJSONArray("deliveries").objs(), null, onRow = { vm.go("/veg/distribution/" + it.s("id")) })
            "returns" -> DataGrid(listOf(TCol("no", "Return"), TCol("date", "Date", "date"), TCol("amountPaise", "Credit", "money"), TCol("status", "Status")), d.optJSONArray("returns").objs(), null, onRow = { vm.go("/veg/returns/" + it.s("id")) })
            "vehicles" -> DataGrid(listOf(TCol("vehicleNo", "Vehicle", text = { it.s("vehicleNo").ifBlank { "No vehicle number" } }), TCol("brand", "Brand", text = { it.s("brand").ifBlank { "–" } }),
                TCol("model", "Model", text = { it.optJSONObject("docs")?.s("model")?.ifBlank { null } ?: "–" })) +
                listOf("insurance" to "Insurance", "fc" to "FC", "pollution" to "Pollution", "tax" to "Tax", "permit" to "Permit").map { (k, l) -> TCol(k, l, text = { v -> v.optJSONObject("docs")?.s(k)?.takeIf { it.isNotBlank() }?.let { d0 -> dmyOf(d0) + if (d0 < nToday()) " ⚠" else "" } ?: "–" }) } +
                listOf(TCol("trips", "Trips", "num"), TCol("kgMilli", "kg brought", "qty"), TCol("freightPaise", "Freight", "money"), TCol("lastDate", "Last trip", "date")),
                d.optJSONArray("vehicles").objs(), null, onRow = { v -> vehicle = v.s("vehicleNo"); tab = "trips" })
            "trips" -> { if (vehicle != null) Row(verticalAlignment = Alignment.CenterVertically) { Text("Vehicle ${vehicle!!.ifBlank { "No vehicle number" }}", fontWeight = FontWeight.Bold); TextButton({ vehicle = null }) { Text(tr("Show all vehicles")) } }
                DataGrid(listOf(TCol("date", "Date", "date"), TCol("vehicleNo", "Vehicle", text = { it.s("vehicleNo").ifBlank { "–" } }), TCol("farmer", "Farmer"), TCol("pattiNo", "Patti", text = { it.s("pattiNo").ifBlank { "–" } }),
                    TCol("kgMilli", "kg", "qty"), TCol("freightPaise", "Freight", "money")), d.optJSONArray("trips").objs().filter { vehicle == null || it.s("vehicleNo") == vehicle }, null,
                    onRow = { t -> if (t.s("pattiId").isNotBlank()) vm.go("/veg/pattis/" + t.s("pattiId")) }) }
            else -> DataGrid(listOf(TCol("date", "Date", "date"), TCol("type", "What"), TCol("ref", "Ref", text = { it.optJSONObject("ref")?.s("no")?.ifBlank { null } ?: it.s("note") }),
                TCol("partyDelta", "Trays ±", "num", text = { (if (it.optInt("partyDelta") > 0) "+" else "") + it.optInt("partyDelta") }), TCol("status", "Status")),
                d.optJSONArray("trayLedger").objs(), null, null, strike = { it.s("status") != "posted" })
        }
    }
    if (p != null) {
        if (pay) PayDialog(vm, p, if (p.s("kind") == "customer") "in" else "out", p.optLong("duePaise"), onClose = { pay = false }) { pay = false; reload() }
        if (adv) AdvanceDialog(vm, p, { adv = false }) { reload() }
        if (trays) OpeningTraysDialog(vm, p, { trays = false }) { trays = false; reload() }
        if (edit) PartyDialog(vm, p.s("kind"), p, { edit = false }) { edit = false; reload(); vm.refresh() }
    }
    merge?.let { g -> AlertDialog(onDismissRequest = { merge = null }, title = { Text("Merge ${g.joinToString(", ") { it.s("invoiceNo") }} of ${dmyOf(g.first().s("date"))} into one bill?") },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { val m = vm.api.send("/veg/invoices/merge", "POST", JSONObject().put("ids", JSONArray(g.map { it.s("id") })))
            vm.toast = "Merged into ${m.s("invoiceNo")} · ${rupeesSign(m.optLong("totalPaise"))}"; reload() } catch (e: Exception) { vm.toast = e.message ?: "" }; merge = null } }) { Text(tr("Merge")) } },
        dismissButton = { TextButton({ merge = null }) { Text(tr("Cancel")) } }) }
}

/** The web's AdvanceSheet: the advances given (each changed or deleted with a reason) and Give advance. */
@Composable
fun AdvanceDialog(vm: PosViewModel, farmer: JSONObject, onClose: () -> Unit, onChanged: () -> Unit) {
    var tick by remember { mutableStateOf(0) }
    val (list, lErr, _) = rememberLoad(vm, tick) { vm.api.get("/veg/parties/${farmer.s("id")}/advances") }
    var amount by remember { mutableStateOf("") }; var mode by remember { mutableStateOf("cash") }; var date by remember { mutableStateOf(nToday()) }
    var reference by remember { mutableStateOf("") }; var note by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var edit by remember { mutableStateOf<JSONObject?>(null) }; val reqId = remember { rid() }
    AlertDialog(onDismissRequest = onClose, modifier = Modifier.fillMaxWidth(0.8f), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Advance · " + farmer.s("name")) },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ErrorLine(lErr)
            val advs = list?.optJSONArray("advances").objs()
            if (advs.isNotEmpty()) {
                Text("Given ${rupeesSign(list!!.optLong("givenPaise"))} · taken back on Pattis ${rupeesSign(list.optLong("collectedPaise"))} · pending ${rupeesSign(list.optLong("pendingPaise"))}", color = Muted)
                advs.forEach { a -> Row(Modifier.fillMaxWidth().background(if (edit?.s("id") == a.s("id")) Color(0xFFFDF1D6) else Color.Transparent), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button({ err = ""; edit = JSONObject().put("id", a.s("id")).put("no", a.s("no")).put("amount", rupeeField(a.optLong("amountPaise"))).put("date", a.s("date")).put("mode", a.s("mode"))
                        .put("reference", a.s("reference")).put("note", if (a.s("note") == "Advance") "" else a.s("note")).put("reason", "") }) { Text(tr("Edit")) }
                    Text("${dmyOf(a.s("date"))} · ${a.s("no")}" + listOf(a.s("reference"), if (a.s("note") != "Advance") a.s("note") else "").filter { it.isNotBlank() }.joinToString(" · ").let { if (it.isBlank()) "" else " · $it" } +
                        if (a.s("editedBy").isNotBlank()) " · changed by ${a.s("editedBy")}" else "", Modifier.weight(1f))
                    Text(rupeesSign(a.optLong("amountPaise")), fontWeight = FontWeight.Bold); Text(modeWord(a.s("mode")), Modifier.width(80.dp))
                } }
                edit?.let { e -> var ea by remember(e) { mutableStateOf(e.s("amount")) }; var ed by remember(e) { mutableStateOf(e.s("date")) }; var em by remember(e) { mutableStateOf(e.s("mode")) }
                    var er by remember(e) { mutableStateOf(e.s("reference")) }; var en by remember(e) { mutableStateOf(e.s("note")) }; var why by remember(e) { mutableStateOf("") }; var askDel by remember(e) { mutableStateOf(false) }
                    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("Change advance ${e.s("no")}", fontWeight = FontWeight.Bold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Num(tr("Advance (₹)"), ea, Modifier.width(220.dp)) { ea = it }; DayPicker("Date", ed) { ed = minOf(it, nToday()) } }
                        ModePicker(em) { em = it }
                        OutlinedTextField(er, { er = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reference (optional)")) }, keyboardOptions = NoSuggest)
                        OutlinedTextField(en, { en = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note (optional)")) }, keyboardOptions = NoSuggest)
                        OutlinedTextField(why, { why = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reason")) }, placeholder = { Text(tr("Why? (at least 5 letters)")) }, keyboardOptions = NoSuggest)
                        fun save(del: Boolean) { err = ""; if (why.trim().length < 5) { err = "Give the reason (at least 5 letters)"; return }; busy = true
                            vm.viewModelScopeLaunch { try {
                                if (del) { vm.api.send("/veg/payments/${e.s("id")}/reverse", "POST", JSONObject().put("reason", why)); vm.toast = "Advance ${e.s("no")} deleted" }
                                else { vm.api.send("/veg/payments/${e.s("id")}/advance", "PUT", JSONObject().put("amount", ea).put("date", ed).put("mode", em).put("reference", er).put("note", en).put("reason", why)); vm.toast = "Advance ${e.s("no")} changed: ₹$ea" }
                                edit = null; tick++; onChanged() } catch (x: Exception) { err = x.message ?: "" }; busy = false } }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Button({ save(false) }, enabled = !busy) { Text(tr("Save change")) }; OutlinedButton({ askDel = true }, enabled = !busy) { Text(tr("Delete advance"), color = Bad) }; TextButton({ edit = null }) { Text(tr("Back")) } }
                        if (askDel) AlertDialog(onDismissRequest = { askDel = false }, title = { Text("Delete advance ${e.s("no")}?") }, confirmButton = { Button({ askDel = false; save(true) }) { Text(tr("Delete")) } }, dismissButton = { TextButton({ askDel = false }) { Text(tr("Cancel")) } })
                    } }
                }
            }
            Text(tr("Give advance"), fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Text(tr("Paid to the farmer ahead of their Pattis. Each Patti can take some or all of it back; what is left stays pending."), color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) { Num(tr("Advance (₹)"), amount, Modifier.width(220.dp)) { amount = it }; DayPicker("Date", date) { date = minOf(it, nToday()) } }
            ModePicker(mode) { mode = it }
            OutlinedTextField(reference, { reference = it.take(60) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reference (optional)")) }, keyboardOptions = NoSuggest)
            OutlinedTextField(note, { note = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note (optional)")) }, keyboardOptions = NoSuggest)
            ErrorLine(err)
        } },
        confirmButton = { Button({ err = ""
            if ((toPaise(amount) ?: 0) <= 0) { err = "Enter the advance amount"; return@Button }
            busy = true; vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/payments", "POST", JSONObject().put("kind", "out").put("partyId", farmer.s("id")).put("amount", amount).put("mode", mode).put("date", date)
                .put("reference", reference).put("note", note.ifBlank { "Advance" }).put("advance", true).put("requestId", reqId)); vm.toast = "Advance ${r.s("no")} · ₹$amount to ${farmer.s("name")}"; onChanged(); onClose() }
                catch (e: Exception) { err = e.message ?: "" }; busy = false } }, enabled = !busy) { Text(if (busy) "Saving…" else "Give advance") } },
        dismissButton = { TextButton(onClose) { Text(tr("Close")) } })
}

/** Opening trays with a customer or farmer (an approver): a tray movement "party_opening". */
@Composable
private fun OpeningTraysDialog(vm: PosViewModel, party: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    var qty by remember { mutableStateOf("") }; var date by remember { mutableStateOf(nToday()) }; var note by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Opening trays · " + party.s("name")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("The trays they already had when the business started using the system. Kept as a tray movement; a wrong count is corrected by another movement."), color = Muted)
            Num(tr("Trays"), qty, Modifier.fillMaxWidth(), decimal = false) { qty = it }; DayPicker("Date", date) { date = minOf(it, nToday()) }
            OutlinedTextField(note, { note = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest); ErrorLine(err) } },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/trays", "POST", JSONObject().put("type", "party_opening").put("partyId", party.s("id")).put("qty", qty).put("date", date).put("note", note.ifBlank { "Opening trays" }))
            vm.toast = "Opening trays saved"; onDone() } catch (e: Exception) { err = e.message ?: "" } } }) { Text(tr("Save")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

// ------------------------------------------------------------------ bulk edits of the party lists

/** Opening balances of everyone in the list at once (an approver): a box each, then one Save with one reason; only the changed ones are saved. A minus amount: we owe them. */
@Composable
fun OpeningBalancesEditor(vm: PosViewModel, kind: String, rows: List<JSONObject>, onDone: (Boolean) -> Unit) {
    val vals = remember { mutableStateMapOf<String, String>() }; var reason by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    fun signed(v: String): Long? { val t = v.trim(); if (t.isEmpty()) return 0; val neg = t.startsWith("-"); val x = toPaise(if (neg) t.drop(1) else t) ?: return null; return if (neg) -x else x }
    fun was(p: JSONObject) = p.optLong("openingBalancePaise").let { if (it < 0) "-" + rupeeField(-it) else rupeeField(it) }
    val bad = rows.filter { vals[it.s("id")] != null && signed(vals[it.s("id")]!!) == null }
    val changed = rows.filter { p -> vals[p.s("id")]?.let { v -> signed(v)?.let { it != p.optLong("openingBalancePaise") } } == true }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Edit opening balances"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(tr("Type the opening balance into each box, then Save all with the reason. Only the changed ones are saved. A minus amount means we owe them."), color = Muted)
        rows.forEach { p -> val ch = p in changed
            Row(Modifier.fillMaxWidth().background(if (ch) Color(0xFFF1F5F2) else Color.Transparent), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.s("shopNo").ifBlank { "–" }, Modifier.width(90.dp)); Text(p.s("name") + if (!p.optBoolean("active", true)) " · inactive" else "", Modifier.weight(1f))
                OutlinedTextField(vals[p.s("id")] ?: was(p), { vals[p.s("id")] = it.take(14) }, Modifier.width(180.dp), singleLine = true, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone, autoCorrectEnabled = false), label = { Text("₹") })
                Text(if (ch) "was ${rupeesSign(p.optLong("openingBalancePaise"))}" else "", Modifier.width(150.dp), color = Muted, fontSize = 13.sp)
                Text(rupeesSign(p.optLong("duePaise")), Modifier.width(130.dp))
            }
        }
        OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reason")) }, placeholder = { Text(tr("e.g. Balances from the old book")) }, keyboardOptions = NoSuggest)
        if (bad.isNotEmpty()) Text("Check the amount of ${bad.joinToString(", ") { it.s("name") }}", color = Bad)
        ErrorLine(err)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ busy = true; err = ""; vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/parties/opening-balances", "POST", JSONObject().put("kind", kind).put("reason", reason)
                .put("rows", JSONArray().also { a -> changed.forEach { p -> a.put(JSONObject().put("id", p.s("id")).put("openingBalance", java.math.BigDecimal(signed(vals[p.s("id")]!!)!!).movePointLeft(2).toPlainString())) } }))
                vm.toast = "${r.optInt("changed")} opening balance(s) saved"; onDone(true) } catch (e: Exception) { err = e.message ?: ""; busy = false } } },
                enabled = !busy && changed.isNotEmpty() && bad.isEmpty() && reason.trim().length >= 5) { Text("Save all (${changed.size} changed)") }
            TextButton({ onDone(false) }) { Text(tr("Cancel")) }
        }
    } }
}

/** Credit limits of all the customers shown (the Vegetable admin): limit, Premium and allowance per customer, or one limit for everyone shown; one reason. */
@Composable
fun CreditLimitsEditor(vm: PosViewModel, rows: List<JSONObject>, onDone: (Boolean) -> Unit) {
    data class CL(val limit: String, val premium: Boolean, val pct: String)
    val vals = remember { mutableStateMapOf<String, CL>() }; var reason by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf("") }; var onlyEmpty by remember { mutableStateOf(true) }
    fun was(p: JSONObject) = CL(if (p.optLong("creditLimitPaise") > 0) rupeeField(p.optLong("creditLimitPaise")) else "", p.optBoolean("premium"), if (p.optBoolean("premium") && p.optInt("premiumGracePct") > 0) "${p.optInt("premiumGracePct")}" else "")
    fun now(p: JSONObject) = vals[p.s("id")] ?: was(p)
    fun limitOf(v: CL) = if (v.limit.isBlank()) 0L else toPaise(v.limit)
    fun pctOf(v: CL) = if (v.pct.isBlank()) 0.0 else v.pct.toDoubleOrNull()?.takeIf { it in 0.0..100.0 }
    val bad = rows.filter { vals[it.s("id")] != null && (limitOf(now(it)) == null || pctOf(now(it)) == null) }
    val changed = rows.filter { p -> vals[p.s("id")] != null && p !in bad && now(p).let { v -> limitOf(v) != p.optLong("creditLimitPaise") || v.premium != p.optBoolean("premium") || (if (v.premium) pctOf(v) else 0.0) != (if (p.optBoolean("premium")) p.optInt("premiumGracePct").toDouble() else 0.0) } }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Edit credit limits"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
        Text(tr("Type each customer's credit limit (empty = no limit). Tick Premium and give the % they may go over it. Then Save all with the reason: only the changed ones are saved."), color = Muted)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Num(tr("One limit for every customer shown (₹)"), all, Modifier.width(320.dp)) { all = it }
            Row(Modifier.clickable { onlyEmpty = !onlyEmpty }, verticalAlignment = Alignment.CenterVertically) { Checkbox(onlyEmpty, { onlyEmpty = it }); Text(tr("Only those with no limit yet")) }
            OutlinedButton({ if (all.isNotBlank() && toPaise(all) == null) { err = "Type the limit like 5000"; return@OutlinedButton }; err = ""
                rows.forEach { p -> if (!onlyEmpty || (limitOf(now(p)) ?: 0) == 0L) vals[p.s("id")] = now(p).copy(limit = all.trim()) } }) { Text(tr("Fill")) }
        }
        rows.forEach { p -> val v = now(p)
            Row(Modifier.fillMaxWidth().background(if (p in changed) Color(0xFFF1F5F2) else Color.Transparent), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(p.s("shopNo").ifBlank { "–" }, Modifier.width(90.dp)); Text(p.s("name"), Modifier.weight(1f)); Text(rupeesSign(p.optLong("duePaise")), Modifier.width(130.dp))
                OutlinedTextField(v.limit, { vals[p.s("id")] = v.copy(limit = it.take(12)) }, Modifier.width(170.dp), singleLine = true, label = { Text(tr("Limit ₹")) }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal, autoCorrectEnabled = false))
                Checkbox(v.premium, { vals[p.s("id")] = v.copy(premium = it) }); Text(tr("Premium"))
                if (v.premium) OutlinedTextField(v.pct, { vals[p.s("id")] = v.copy(pct = it.take(5)) }, Modifier.width(110.dp), singleLine = true, label = { Text("%") }, keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal, autoCorrectEnabled = false))
            }
        }
        OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reason")) }, keyboardOptions = NoSuggest)
        if (bad.isNotEmpty()) Text("Check ${bad.joinToString(", ") { it.s("name") }}", color = Bad)
        ErrorLine(err)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ busy = true; err = ""; vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/parties/credit-limits", "POST", JSONObject().put("reason", reason)
                .put("rows", JSONArray().also { a -> changed.forEach { p -> val x = now(p); a.put(JSONObject().put("id", p.s("id")).put("creditLimit", java.math.BigDecimal(limitOf(x)!!).movePointLeft(2).toPlainString())
                    .put("premium", x.premium).put("premiumGracePct", if (x.premium) pctOf(x)!!.let { if (it == Math.floor(it)) it.toLong().toString() else it.toString() } else "0")) } }))
                vm.toast = "${r.optInt("changed")} credit limit(s) saved"; onDone(true) } catch (e: Exception) { err = e.message ?: ""; busy = false } } },
                enabled = !busy && changed.isNotEmpty() && bad.isEmpty() && reason.trim().length >= 5) { Text("Save all (${changed.size} changed)") }
            TextButton({ onDone(false) }) { Text(tr("Cancel")) }
        }
    } }
}
