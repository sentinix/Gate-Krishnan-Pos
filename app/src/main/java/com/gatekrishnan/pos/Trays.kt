package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Locale

// Trays, as the web's Trays page (VegStock.jsx Trays / TraySheet / OfficeTraysSheet / OpeningTraysSheet): the counts (with us, with customers, the farmers'
// trays we hold, damaged / missing / written off); Issue to customer, Return from customer, Send to farmer, Receive from farmer (each with Save & Print on the
// Sunmi printer); + Other movement (any type, a transfer between two customers too); Office trays and Opening trays (an approver); "Who has them" with
// Issue / Return / Send / Receive / Detail on each; the Ledger of the dates with Reverse (an approver); Tray statement.

private val TGreen = Color(0xFF1B6B3A)
private val TRed = Color(0xFFB42318)
private fun tToday(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
private fun tShift(d: String, n: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); val c = java.util.Calendar.getInstance(); c.time = f.parse(d)!!; c.add(java.util.Calendar.DATE, n); return f.format(c.time) }
private fun tDmy(d: String) = d.split("-").reversed().joinToString("/")
private val QUICK = mapOf("to_customer" to "Issue to customer", "from_customer" to "Return from customer", "to_vendor" to "Send to farmer", "from_vendor" to "Receive from farmer")

@Composable
fun TrayScreen(vm: PosViewModel) = Frame(vm, "🧺 Trays", 1400.dp) { snack ->
    val scope = rememberCoroutineScope()
    var from by remember { mutableStateOf(tToday().take(8) + "01") }; var to by remember { mutableStateOf(tToday()) }
    var page by remember { mutableStateOf<TrayPage?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var tab by remember { mutableStateOf("balances") }
    var sheet by remember { mutableStateOf<Pair<String, String>?>(null) }   // (type, partyId): a movement to enter; type "" = Other movement
    var office by remember { mutableStateOf(false) }; var opening by remember { mutableStateOf(false) }
    var reversing by remember { mutableStateOf<TrayEntry?>(null) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(from, to, tick, vm.refreshTick) { err = ""; page = try { vm.api.trayPage(from, to) } catch (e: Exception) { err = e.message ?: "Could not load the trays"; page } }
    val mayMove = listOf("veg", "vegsell", "vegpurchase", "vegdesk").any { vm.can(it) }
    val ap = vm.can("vegapprove")
    Column {
        Text("Trays", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = TGreen)
        Text("Every balance is worked out from the tray ledger, never typed over.", fontSize = 14.sp, color = Color.Gray)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (mayMove) {
            Button({ sheet = "to_customer" to "" }, colors = ButtonDefaults.buttonColors(containerColor = TGreen)) { Text("Issue to customer") }
            Button({ sheet = "from_customer" to "" }, colors = ButtonDefaults.buttonColors(containerColor = TGreen)) { Text("Return from customer") }
            OutlinedButton({ sheet = "to_vendor" to "" }) { Text("Send to farmer") }
            OutlinedButton({ sheet = "from_vendor" to "" }) { Text("Receive from farmer") }
            TextButton({ sheet = "" to "" }) { Text("+ Other movement") }
        }
        if (ap) OutlinedButton({ office = true }) { Text("Office trays") }
        if (ap) OutlinedButton({ opening = true }) { Text("Opening trays") }
        OutlinedButton({ vm.screen = "web:/veg/reports?r=traystatement" }) { Text("Tray statement") }
    }
    ErrorLine(err)
    val p = page ?: run { Text("Loading…", color = Color.Gray); return@Frame }
    TotalsStrip(listOf(Triple("${p.physical}", "with us now", false), Triple("${p.withCustomers}", "with customers", false), Triple("${p.ownedByVendors}", "vendors' trays we hold", false),
        Triple("${p.lost}", "damaged, missing, written off", p.lost > 0)))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        FilterChip(tab == "balances", { tab = "balances" }, { Text("Who has them") }); FilterChip(tab == "ledger", { tab = "ledger" }, { Text("Ledger") })
        if (tab == "balances") OutlinedTextField(q, { q = it }, Modifier.width(300.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text("Shop, code or name") })
        // Print / PDF / Excel of the tray balance (Who has them): the totals, then each shop's trays (shop, name, trays; no Who column), with the total
        if (tab == "balances" && p.balances.isNotEmpty()) {
            val bal = { ExportTable("Tray balance", "${dmyOf(tToday())} · With us ${p.physical} · With customers ${p.withCustomers}", listOf("Shop", "Name", "Trays"),
                p.balances.map { listOf(it.shopNo, it.name, "${it.trays}") }, listOf("Total", "", "${p.balances.sumOf { it.trays }}"), setOf(2)) }
            PrintA4Button(vm, bal); ExportButtons(vm, true, bal)
        }
    }
    if (tab == "ledger") DateRangeBar(from, to) { f, t -> from = f; to = t }
    if (tab == "balances") {
        val rows = p.balances.filter { q.isBlank() || "${it.shopNo} ${it.name}".contains(q.trim(), true) }
        if (rows.isEmpty()) Text("Nobody holds trays.", color = Color.Gray)
        rows.forEach { b ->
            val cust = b.kind == "customer"; val sup = b.kind == "supplier"
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(b.shopNo.ifBlank { "–" }, Modifier.width(90.dp), fontWeight = FontWeight.SemiBold)
                Text(b.name, Modifier.weight(1f), fontSize = 16.sp)
                Text(if (cust) "Customer" else if (sup) "Vendor" else b.kind, Modifier.width(100.dp), color = Color.Gray)
                Text("${b.trays}", Modifier.width(70.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                val pad = PaddingValues(horizontal = 10.dp, vertical = 2.dp)
                if (mayMove && cust) { OutlinedButton({ sheet = "to_customer" to b.partyId }, Modifier.height(36.dp), contentPadding = pad) { Text("Issue") }; OutlinedButton({ sheet = "from_customer" to b.partyId }, Modifier.height(36.dp), contentPadding = pad) { Text("Return") } }
                if (mayMove && sup) { OutlinedButton({ sheet = "to_vendor" to b.partyId }, Modifier.height(36.dp), contentPadding = pad) { Text("Send") }; OutlinedButton({ sheet = "from_vendor" to b.partyId }, Modifier.height(36.dp), contentPadding = pad) { Text("Receive") } }
                if (cust || sup) TextButton({ vm.screen = "web:/veg/reports?r=trayledger&${if (cust) "customer" else "vendor"}=${b.partyId}" }, contentPadding = pad) { Text("Detail") }
            }
        }
    } else {
        if (p.ledger.isEmpty()) Text("No tray entries in these dates.", color = Color.Gray)
        val w = listOf(1f, 2.4f, 2f, 0.7f, 1.4f, 1f, 0.9f, 0.9f)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("DATE", "WHAT", "PARTY", "TRAYS", "REF", "BY", "STATUS", "").forEachIndexed { i, t -> Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.Gray, textAlign = if (i == 3) TextAlign.End else TextAlign.Start) }
        }
        p.ledger.forEach { e ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (e.status == "posted") Color.White else Color(0xFFF1F1F1)).padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tDmy(e.date), Modifier.weight(w[0])); Text(e.label, Modifier.weight(w[1]), fontSize = 14.sp); Text(e.party, Modifier.weight(w[2]), fontSize = 14.sp)
                Text("${e.qty}", Modifier.weight(w[3]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold); Text(e.ref.ifBlank { e.note }, Modifier.weight(w[4]), fontSize = 13.sp, color = Color.Gray, maxLines = 2)
                Text(e.by, Modifier.weight(w[5]), fontSize = 13.sp); Text(if (e.status == "posted") "posted" else e.status, Modifier.weight(w[6]), fontSize = 13.sp, color = if (e.status == "posted") TGreen else TRed)
                Box(Modifier.weight(w[7])) { if (ap && e.status == "posted") TextButton({ reversing = e }, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Reverse", color = TRed, fontSize = 13.sp) } }
            }
        }
    }
    sheet?.let { (type, party) -> TraySheet(vm, p.types, type, party, onClose = { sheet = null }) { m -> sheet = null; tick++; scope.launch { snack.say(m) } } }
    if (office) OfficeTraysDialog(vm, p.physical, { office = false }) { m -> office = false; tick++; scope.launch { snack.say(m) } }
    if (opening) OpeningTraysDialog(vm, p.physical, { opening = false }) { tick++ }
    reversing?.let { e -> ReasonDialog("Reverse tray entry", "${tDmy(e.date)} · ${e.label} · ${e.party} · ${e.qty} trays", "Reason", "Reverse", true, { reversing = null }) { r -> vm.api.reverseTray(e.id, r); tick++; scope.launch { snack.say("Tray entry reversed") } } }
}

/** A tray movement (the web's TraySheet): what happened, who (a transfer: from and to customer), trays, date, note. The four quick ones also Save & Print a slip. */
@Composable
private fun TraySheet(vm: PosViewModel, types: List<Pair<String, String>>, type0: String, party0: String, onClose: () -> Unit, onDone: (String) -> Unit) {
    val ap = vm.can("vegapprove")
    val choices = types.filter { it.first !in listOf("transfer_out", "transfer_in") && (ap || it.first !in listOf("opening", "party_opening", "written_off")) } + ("transfer" to "Transfer between customers")
    var type by remember { mutableStateOf(type0.ifBlank { "from_customer" }) }
    var party by remember { mutableStateOf((vm.customers + vm.farmers).firstOrNull { it.id == party0 }) }
    var toParty by remember { mutableStateOf<Party?>(null) }
    var qty by remember { mutableStateOf("") }; var date by remember { mutableStateOf(tToday()) }; var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    val kind = when (type) { "to_customer", "from_customer", "transfer", "written_off", "party_opening" -> "customer"; "from_vendor", "to_vendor" -> "supplier"; else -> "" }
    LaunchedEffect(party?.id) { held = party?.let { c -> try { vm.api.trayBalances()[c.id] ?: 0 } catch (_: Exception) { null } } }
    var typeOpen by remember { mutableStateOf(false) }
    fun save(print: Boolean) {
        err = when { kind.isNotEmpty() && party == null -> "Choose the ${if (kind == "customer") "customer" else "farmer"}"; type == "transfer" && toParty == null -> "Choose the customer the trays go to"; (qty.toIntOrNull() ?: 0) <= 0 -> "Enter the number of trays"; else -> "" }
        if (err.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                vm.api.trayMove(type, party?.id.orEmpty(), toParty?.id.orEmpty(), qty, date, note)
                val label = choices.firstOrNull { it.first == type }?.second ?: type
                var msg = "Saved: $label · $qty trays" + (party?.let { " · ${it.name}" } ?: "")
                if (print && type in QUICK) {
                    val n = qty.toInt(); val after = (held ?: 0) + if (type in listOf("to_customer", "from_vendor")) n else -n
                    vm.printer.printSlip(when (type) { "to_customer" -> "TRAY ISSUE"; "from_customer" -> "TRAY RETURN"; "to_vendor" -> "TRAYS TO FARMER"; else -> "TRAY RECEIVED" },
                        listOf("Date" to tDmy(date), (if (kind == "supplier") "Farmer" else "Customer") to party!!.label(), "Trays" to qty, (if (kind == "supplier") "Farmer's trays we hold" else "Now with customer") to "$after"), vm.paperPx)?.let { msg += " (not printed: $it)" }
                }
                onDone(msg)
            } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false }
        }
    }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, modifier = Modifier.widthIn(max = 760.dp), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(QUICK[type0] ?: "Tray movement") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (type0.isBlank()) Box {
                OutlinedButton({ typeOpen = true }, Modifier.fillMaxWidth()) { Text("What happened: " + (choices.firstOrNull { it.first == type }?.second ?: type)) }
                DropdownMenu(typeOpen, { typeOpen = false }) { choices.forEach { (k, l) -> DropdownMenuItem({ Text(l) }, { type = k; party = null; toParty = null; typeOpen = false }) } }
            }
            if (kind.isNotEmpty()) Picker(if (type == "transfer") "From customer" else if (kind == "customer") "Customer" else "Farmer", party?.label().orEmpty(), if (kind == "customer") vm.customers else vm.farmers, { it.label() }, code = { it.shopNo }) { party = it }
            if (party != null && held != null && type in QUICK) Text(if (kind == "supplier") "Farmer's trays we hold: $held" else "Trays with customer: $held", fontWeight = FontWeight.Bold, color = TGreen, fontSize = 18.sp)
            if (type == "transfer") Picker("To customer", toParty?.label().orEmpty(), vm.customers, { it.label() }, code = { it.shopNo }) { toParty = it }
            OutlinedTextField(qty, { v -> qty = v.filter { it.isDigit() }.take(6) }, Modifier.width(220.dp), singleLine = true, label = { Text("Trays") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            DayPicker("Date", date) { date = it }
            OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = NoSuggest, label = { Text("Note") })
            ErrorLine(err)
        } },
        confirmButton = { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (type in QUICK) OutlinedButton({ save(true) }, enabled = !busy) { Text("🖨 Save & Print") }
            Button({ save(false) }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = TGreen)) { Text(if (busy) "Saving…" else "Save") } } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

/** Office trays (the web's OfficeTraysSheet): the trays really counted; the difference from the book is saved as one correction (an approver). */
@Composable
private fun OfficeTraysDialog(vm: PosViewModel, physical: Int, onClose: () -> Unit, onDone: (String) -> Unit) {
    var count by remember { mutableStateOf("$physical") }; var date by remember { mutableStateOf(tToday()) }; var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val n = count.trim().toIntOrNull(); val diff = n?.minus(physical)
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Office trays") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("The book says $physical trays are with us. Enter the number really counted; the difference is saved as one correction (not a customer's or a farmer's), and can be reversed from the Ledger.", fontSize = 14.sp, color = Color.Gray)
            OutlinedTextField(count, { v -> count = v.filter { it.isDigit() }.take(6) }, Modifier.width(220.dp), singleLine = true, label = { Text("Trays counted") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            DayPicker("Date", date) { date = it }
            if (diff != null) Text(when { diff == 0 -> "Same as the book: nothing to correct."; diff > 0 -> "$diff more than the book"; else -> "${-diff} fewer than the book" }, color = when { diff == 0 -> Color.Gray; diff > 0 -> TGreen; else -> TRed }, fontWeight = FontWeight.SemiBold)
            OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = NoSuggest, label = { Text("Note") }, placeholder = { Text("e.g. recounted the godown") })
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; scope.launch { try { vm.api.officeTrayCount(count.trim(), date, note); onDone("Office trays corrected") } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } } },
            enabled = !busy && n != null && diff != 0, colors = ButtonDefaults.buttonColors(containerColor = TGreen)) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

/** Opening trays (the web's OpeningTraysSheet): add to the office tray stock; and each customer's / farmer's opening trays typed in a table, Save all with one reason. */
@Composable
private fun OpeningTraysDialog(vm: PosViewModel, physical: Int, onClose: () -> Unit, onChanged: () -> Unit) {
    var kind by remember { mutableStateOf("customer") }
    var people by remember { mutableStateOf<List<TrayParty>?>(null) }
    var opens by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    val vals = remember { mutableStateMapOf<String, String>() }
    var q by remember { mutableStateOf("") }; var reason by remember { mutableStateOf("") }; var date by remember { mutableStateOf(tToday()) }
    var officeQty by remember { mutableStateOf("") }; var officeDate by remember { mutableStateOf(tToday()) }
    var err by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(kind, tick) { people = null; try { people = vm.api.partiesWithTrays(kind); opens = vm.api.trayOpenings(kind) } catch (e: Exception) { err = e.message ?: "Could not load"; people = emptyList() } }
    fun isNum(v: String) = Regex("^\\d{0,6}$").matches(v.trim())
    val all = people.orEmpty()
    val changed = all.filter { p -> vals[p.id]?.let { isNum(it) && (it.trim().toIntOrNull() ?: 0) != (opens[p.id] ?: 0) } == true }
    val bad = all.filter { p -> vals[p.id]?.let { !isNum(it) } == true }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, modifier = Modifier.widthIn(max = 900.dp).fillMaxHeight(0.92f), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Opening trays") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Tray stock in the office · now $physical", fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(officeQty, { v -> officeQty = v.filter { it.isDigit() }.take(6) }, Modifier.width(220.dp), singleLine = true, label = { Text("Trays in the office to add") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                DayPicker("Date", officeDate) { officeDate = it }
            }
            Button({
                err = ""; msg = ""
                if ((officeQty.toIntOrNull() ?: 0) <= 0) { err = "Enter the number of trays in the office"; return@Button }
                busy = true
                scope.launch { try { vm.api.trayMove("opening", "", "", officeQty, officeDate, "Tray stock in the office"); msg = "$officeQty trays added to the office stock"; officeQty = ""; onChanged() } catch (e: Exception) { err = e.message ?: "Could not save" }; busy = false }
            }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = TGreen)) { Text("Add to office stock") }
            HorizontalDivider()
            Text("Customer-wise / farmer-wise trays", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                FilterChip(kind == "customer", { kind = "customer"; vals.clear(); q = "" }, { Text("Customers (ours they hold)") })
                FilterChip(kind == "supplier", { kind = "supplier"; vals.clear(); q = "" }, { Text("Farmers (theirs we hold)") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DayPicker("As on", date) { date = it }
                OutlinedTextField(q, { q = it }, Modifier.width(260.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text("Code, name or place") })
            }
            if (people == null) Text("Loading…", color = Color.Gray)
            all.filter { q.isBlank() || "${it.shopNo} ${it.name} ${it.place}".contains(q.trim(), true) }.forEach { p ->
                val ch = p in changed
                Row(Modifier.fillMaxWidth().background(if (ch) Color(0xFFEFF6EF) else Color.Transparent).padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(p.shopNo.ifBlank { "–" }, Modifier.width(80.dp)); Text(p.name, Modifier.weight(1f))
                    OutlinedTextField(vals[p.id] ?: opens[p.id]?.toString().orEmpty(), { v -> vals[p.id] = v.take(6) }, Modifier.width(120.dp), singleLine = true, placeholder = { Text("0") },
                        isError = vals[p.id]?.let { !isNum(it) } == true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                    Text(if (ch) "was ${opens[p.id] ?: 0}" else "", Modifier.width(70.dp), fontSize = 12.sp, color = Color.Gray)
                    Text("now ${p.trays}", Modifier.width(80.dp), textAlign = TextAlign.End, color = Color.Gray)
                }
            }
            OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = NoSuggest, label = { Text("Reason") }, placeholder = { Text("e.g. Trays from the old book") })
            Button({
                err = ""; msg = ""
                when {
                    bad.isNotEmpty() -> err = "Check the trays of ${bad.joinToString(", ") { it.name }}: a whole number"
                    changed.isEmpty() -> err = "Nothing was changed"
                    reason.trim().length < 5 -> err = "Give the reason (at least 5 letters)"
                    else -> { busy = true; scope.launch { try { val r = vm.api.openingTraysBulk(kind, date, reason.trim(), changed.associate { it.id to vals[it.id]!!.trim() }); msg = "${r.size} saved: ${r.joinToString(", ")}"; vals.clear(); tick++; onChanged() } catch (e: Exception) { err = e.message ?: "Could not save" }; busy = false } }
                }
            }, enabled = !busy && changed.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = TGreen)) { Text("Save all (${changed.size} changed)") }
            Text("Type each one's opening trays. Only the changed ones are saved; a number set again replaces the old opening entry (it is reversed, with the reason, and kept in the history).", fontSize = 13.sp, color = Color.Gray)
            if (msg.isNotBlank()) Text(msg, color = TGreen, fontWeight = FontWeight.SemiBold)
            ErrorLine(err)
        } },
        confirmButton = { TextButton(onClose, enabled = !busy) { Text("Close") } })
}
