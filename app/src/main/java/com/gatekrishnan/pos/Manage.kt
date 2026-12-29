package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import kotlinx.coroutines.async
import androidx.compose.foundation.clickable
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Bills of every day (Retail, Order and the rest) with Edit, Delete and Print; Load stock; and the Delete / Request edit dialogs shared with the
// Arrival register and Today's bills. Who may do what is the server's rule (as on the web):
//  - the Vegetable Admin (approver) edits and deletes at once (a bill can be changed on its own day and the next day; earlier needs the Super Admin);
//  - the collector edits and deletes their own bill or arrival of today at once; anything else is sent to the admin as a request (Edit & delete requests).

private val MGreen = Color(0xFF1B6B45)
private val MRed = Color(0xFFC62828)
private val MHead = Color(0xFF55655B)
private val MLine = Color(0xFFF1F5F2)
private val MDeep = Color(0xFF0F3D2A)

private fun mToday() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun mShift(d: String, by: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); return f.format(java.util.Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(java.util.Calendar.DAY_OF_MONTH, by) }.time) }
private fun mDmy(d: String) = d.split("-").reversed().joinToString("/")
private fun monthStart(d: String) = d.take(8) + "01"

/** From / To with ◀ ▶ and quick ranges: Today, Yesterday, 7 days, This month, 30 days, 1 year. */
@Composable
fun DateRangeBar(from: String, to: String, onChange: (String, String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        @Composable fun DateBox(label: String, d: String, set: (String) -> Unit) {
            Text(label, color = MHead, fontSize = 14.sp)
            OutlinedButton({ set(mShift(d, -1)) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("◀") }
            Text(mDmy(d), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            OutlinedButton({ set(mShift(d, 1)) }, enabled = d < mShift(mToday(), 1), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("▶") }
        }
        DateBox("From", from) { onChange(it, if (to < it) it else to) }
        Spacer(Modifier.width(8.dp))
        DateBox("To", to) { onChange(if (from > it) it else from, it) }
        val t = mToday()
        listOf("Today" to (t to t), "Yesterday" to (mShift(t, -1) to mShift(t, -1)), "7 days" to (mShift(t, -6) to t), "This month" to (monthStart(t) to t),
            "30 days" to (mShift(t, -29) to t), "1 year" to (mShift(t, -364) to t)).forEach { (label, r) ->
            FilterChip(from == r.first && to == r.second, { onChange(r.first, r.second) }, { Text(label) })
        }
    }
}

// ------------------------------------------------------------------ Delete / Request edit dialogs

/** Deletes a bill (kind "invoice") or an arrival, with a reason. The admin sees first what goes with it (bills, Pattis, money) and deletes at once;
 *  the collector deletes their own of today at once, anything else goes to the admin as a request. */
@Composable
fun DeleteDialog(vm: PosViewModel, kind: String, id: String, no: String, own: Boolean, onDone: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var why by remember { mutableStateOf("") }
    var plan by remember { mutableStateOf<List<String>?>(null) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val what = if (kind == "invoice") "bill" else "arrival"
    val asks = !vm.approver && !own   // the collector, not their own of today: a request
    LaunchedEffect(id) { if (vm.approver) plan = try { vm.api.deletePlan(kind, id) } catch (e: Exception) { err = e.message.orEmpty(); emptyList() } }
    AlertDialog(onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (asks) "Ask to delete $what $no" else "Delete $what $no") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(when {
                asks -> "This is not your own $what of today, so the admin decides. Give the reason: the admin sees it under Edit & delete requests."
                vm.approver -> "It is kept, marked deleted, with the reason; the activity log lists it." + if (kind == "arrival") " The bills and Pattis made from it go with it." else ""
                else -> "Your own $what of today: it is deleted at once (kept, marked deleted, with the reason)."
            }, fontSize = 15.sp)
            if (vm.approver) when (val p = plan) {
                null -> Text("Checking what goes with it…", color = Color.Gray)
                else -> if (p.isNotEmpty()) Column(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFFFEBEE)).padding(8.dp)) {
                    Text("This also deletes:", color = MRed, fontWeight = FontWeight.Bold); p.forEach { Text("• $it", fontSize = 14.sp) } }
            }
            OutlinedTextField(why, { why = it }, Modifier.fillMaxWidth(), label = { Text("Reason") })
            ErrorLine(err)
        } },
        confirmButton = { Button({
            busy = true; err = ""
            scope.launch {
                try { onDone(vm.deleteEntry(kind, id, no, why.trim())); onClose() } catch (e: Exception) { err = e.message ?: "Could not delete" }
                busy = false
            }
        }, enabled = why.isNotBlank() && !busy && (plan != null || !vm.approver), colors = ButtonDefaults.buttonColors(containerColor = MRed)) { Text(if (asks) "Send delete request" else "Delete") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

/** The collector asks the admin to allow changing a bill that is not their own of today (once approved, Edit opens it). */
@Composable
fun AskEditDialog(vm: PosViewModel, kind: String, id: String, no: String, onDone: (String) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var why by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Ask to edit ${if (kind == "invoice") "bill" else "arrival"} $no") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Only your own bill of today is changed without asking. Say what is wrong; once the admin approves, Edit opens the bill here.", fontSize = 15.sp)
            OutlinedTextField(why, { why = it }, Modifier.fillMaxWidth(), label = { Text("What should change") })
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; scope.launch { try { onDone(vm.askEdit(kind, id, no, why.trim())); onClose() } catch (e: Exception) { err = e.message ?: "Could not send" }; busy = false } },
            enabled = why.isNotBlank() && !busy, colors = ButtonDefaults.buttonColors(containerColor = MGreen)) { Text("Send request") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

val KIND_WORD = mapOf("retail" to "Retail bill", "arrival" to "From arrival", "order" to "Order bill", "other" to "Other bill", "mixed" to "Merged bill")

/** The bill's buttons by who is signed in, exactly as the web's invoice page shows them (as the iMin app):
 *  - the Vegetable Admin (approver): Edit (its own form, or the invoice page) on the bill's day and the next (the Super Admin / head any day; an older
 *    bill opens on the web, where the Super Admin is asked), and Delete;
 *  - anyone else who sells or works the desk: their own bill of today (any bill of today with 'edit and delete the day's entries'): Edit (a Retail or
 *    Order bill) and Delete at once; otherwise Request edit / Request delete, and Edit now once the admin allowed it.
 *  kind: retail, order, arrival, other or mixed ("" when not known yet). */
@Composable
fun BillActions(vm: PosViewModel, b: BillSummary, date: String, requests: List<ChangeReq>, onEdit: () -> Unit, onMessage: (String) -> Unit, onChanged: () -> Unit, kind: String = "") {
    var deleting by remember { mutableStateOf<Boolean?>(null) }   // true: delete at once (own), false: ask
    var asking by remember { mutableStateOf(false) }
    val t = mToday(); val me = (vm.rights?.username ?: vm.username).lowercase()
    val vegHead = vm.rights?.isAdmin == true || vm.can("vegsuperedit")
    val pastOk = b.date.ifBlank { date } >= mShift(t, -1) || vegHead
    val ownForm = kind == "retail" || kind == "order" || kind == ""
    val ownT = vm.ownToday(b.by, b.date.ifBlank { date })
    val sells = vm.can("veg") || vm.can("vegsell") || vm.can("vegdesk")
    val mine = requests.filter { it.kind == "invoice" && it.targetId == b.id && it.by.lowercase() == me }
    val asked = mine.firstOrNull { it.status == "open" }
    val allowedEdit = mine.any { it.action == "edit" && it.status == "approved" }
    val pad = PaddingValues(horizontal = 10.dp)
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton({ vm.viewBill(b.id) }, Modifier.height(40.dp), contentPadding = pad) { Text("👁 View", fontSize = 14.sp) }
            if (!b.live) Text("Deleted", color = MRed, fontWeight = FontWeight.Bold)
            else if (vm.approver) {
                if (pastOk) OutlinedButton({ if (kind.isEmpty() || ownForm) onEdit() else vm.editBill(b.id, kind) }, Modifier.height(40.dp), enabled = !vm.busy, contentPadding = pad) { Text("✏ Edit", fontSize = 14.sp) }
                else OutlinedButton({ vm.screen = "web:/veg/invoices/${b.id}" }, Modifier.height(40.dp), contentPadding = pad) { Text("Ask Super Admin to edit", fontSize = 13.sp) }
                OutlinedButton({ deleting = true }, Modifier.height(40.dp), contentPadding = pad, border = androidx.compose.foundation.BorderStroke(1.dp, MRed)) { Text("🗑 Delete", color = MRed, fontSize = 14.sp) }
            } else {
                val today = b.date.ifBlank { date } == t && (b.by.lowercase() == me || vm.can("vegdayedit"))
                if (ownForm && today) OutlinedButton(onEdit, Modifier.height(40.dp), enabled = !vm.busy, contentPadding = pad) { Text("✏ Edit", fontSize = 14.sp) }
                if (sells && ownT) OutlinedButton({ deleting = true }, Modifier.height(40.dp), contentPadding = pad, border = androidx.compose.foundation.BorderStroke(1.dp, MRed)) { Text("🗑 Delete", color = MRed, fontSize = 14.sp) }
                if (sells && !ownT && asked == null && !allowedEdit) {
                    OutlinedButton({ asking = true }, Modifier.height(40.dp), contentPadding = pad) { Text("Request edit", fontSize = 14.sp) }
                    OutlinedButton({ deleting = false }, Modifier.height(40.dp), contentPadding = pad, border = androidx.compose.foundation.BorderStroke(1.dp, MRed)) { Text("Request delete", color = MRed, fontSize = 14.sp) }
                }
                if (allowedEdit) Button({ if (ownForm) onEdit() else vm.editBill(b.id, kind) }, Modifier.height(40.dp), colors = ButtonDefaults.buttonColors(containerColor = MGreen), contentPadding = pad) { Text("Edit now (allowed)", fontSize = 14.sp) }
            }
            OutlinedButton({ vm.reprint(b.id) }, Modifier.height(40.dp), contentPadding = pad) { Text("🖨 Print", fontSize = 14.sp) }
        }
        asked?.let { Text("Waiting for the admin: you asked to ${it.action} · “${it.reason}”", fontSize = 13.sp, color = Color(0xFF7A3E00)) }
    }
    deleting?.let { own -> DeleteDialog(vm, "invoice", b.id, b.no, own, onDone = { onMessage(it); onChanged() }) { deleting = null } }
    if (asking) AskEditDialog(vm, "invoice", b.id, b.no, onDone = { onMessage(it); onChanged() }) { asking = false }
}

// ------------------------------------------------------------------ Invoices: every day, by kind

/** Invoices of every day, newest first, kept apart by kind (as the iMin app): Retail bills, bills from arrivals, Order bills (and any other), with the web's
 *  Edit / Delete / Request buttons for this login, View and Print; two live bills of one customer on one date are marked Double (merge them on the web). */
@Composable
fun BillsScreen(vm: PosViewModel) = Frame(vm, "🧾 Invoices · all days", 1500.dp) { snack ->
    val scope = rememberCoroutineScope()
    var from by remember { mutableStateOf(mToday()) }; var to by remember { mutableStateOf(mToday()) }
    var q by remember { mutableStateOf("") }
    var show by remember { mutableStateOf("posted") }   // posted (live), cancelled (deleted) or all
    var kind by remember { mutableStateOf("") }          // retail, arrival, order, other; "" all
    var list by remember { mutableStateOf<List<BillSummary>?>(null) }
    var reqs by remember { mutableStateOf<List<ChangeReq>>(emptyList()) }
    val kinds = remember { mutableStateMapOf<String, String>() }   // bill id -> kind (kept for the screen's life)
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }
    LaunchedEffect(vm.error) { if (vm.error.isNotEmpty()) { err = vm.error; vm.error = "" } }
    LaunchedEffect(from, to, q, tick, vm.refreshTick) {
        list = null; err = ""
        val l = try { vm.api.billsBetween(from, to, q) } catch (e: Exception) { err = e.message ?: "Could not load the bills"; emptyList() }
        list = l
        reqs = try { vm.api.changeRequests() } catch (_: Exception) { emptyList() }
        // each bill's kind, a few at a time
        l.filter { it.id !in kinds }.chunked(6).forEach { part ->
            kotlinx.coroutines.coroutineScope { part.map { b -> async { b.id to try { vm.api.billKind(b.id) } catch (_: Exception) { "other" } } }.map { it.await() } }.forEach { (id, k) -> kinds[id] = k }
        }
    }
    Column {
        Text("Invoices", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MGreen)
        Text(if (vm.approver) "Every bill of the dates chosen, by kind, newest first. Edit, Delete, View or Print any of them."
            else "Your bills of the dates chosen, newest first. A bill of today: Edit and Delete at once. An older one: ask the admin.", fontSize = 14.sp, color = Color.Gray)
    }
    DateRangeBar(from, to) { f, t -> from = f; to = t }
    val all = list
    fun ofKind(b: BillSummary, k: String) = k.isEmpty() || kinds[b.id] == k || (k == "other" && kinds[b.id] == "mixed")
    fun count(k: String) = all.orEmpty().count { (show.isEmpty() || it.status == show) && ofKind(it, k) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        listOf("" to "All", "retail" to "Retail", "arrival" to "From arrival", "order" to "Order", "other" to "Other").filter { it.first != "other" || count("other") > 0 }.forEach { (k, t) ->
            FilterChip(kind == k, { kind = k }, { Text(if (all == null) t else "$t ${count(k)}") }) }
        Spacer(Modifier.width(12.dp))
        OutlinedTextField(q, { q = it }, Modifier.width(340.dp), singleLine = true, placeholder = { Text("Bill no., customer, shop, vegetable") })
        listOf("posted" to "Live", "cancelled" to "Deleted", "" to "All").forEach { (v, t) -> FilterChip(show == v, { show = v }, { Text(t) }) }
        if (all != null && kind.isNotEmpty() && all.any { it.id !in kinds }) Text("sorting…", color = Color.Gray, fontSize = 13.sp)
    }
    ErrorLine(err)
    if (all == null) { Text("Loading…", color = Color.Gray); return@Frame }
    val rows = all.filter { (show.isEmpty() || it.status == show) && ofKind(it, kind) }
    val live = rows.filter { it.live }
    // double bills (the web's doubleBillGroups): two live bills of one customer on one date, not CASH BILL
    val doubles = all.filter { it.live && it.customerId.isNotBlank() && it.shopNo.uppercase() != "CASH" }.groupBy { it.customerId + "|" + it.date }.values.filter { it.size > 1 }.flatten().map { it.id }.toSet()
    val title = if (kind.isEmpty()) "BILLS" else (KIND_WORD[kind] ?: "BILLS").uppercase()
    fun who(b: BillSummary) = listOf(b.shopNo, b.customer).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "CASH BILL" }
    fun paper(): List<RLine> = buildList {
        add(RLine.Row("Dates", if (from == to) mDmy(from) else "${mDmy(from)} – ${mDmy(to)}", true)); if (kind.isNotEmpty()) add(RLine.Row("Bills", KIND_WORD[kind] ?: kind, true)); add(RLine.Rule)
        rows.forEachIndexed { i, b ->
            add(RLine.Row("${b.no} · ${mDmy(b.date)} ${b.time}", if (b.live) rupees(b.totalPaise) else "DELETED", true, sl = i + 1))
            add(RLine.Row("   " + who(b) + if (kind.isEmpty() && kinds[b.id] != null) " · ${KIND_WORD[kinds[b.id]]}" else ""))
            b.items.split(", ").filter { it.isNotBlank() }.forEachIndexed { j, t -> add(RLine.Row(t, item = "${i + 1}.${j + 1}")) }
            if (b.live && b.balancePaise > 0) add(RLine.Row("   Balance", rupees(b.balancePaise)))
        }
        add(RLine.Rule); add(RLine.Row("${live.size} bills", rupees(live.sumOf { it.totalPaise }), true))
        add(RLine.Row("Paid", rupees(live.sumOf { it.paidPaise }))); add(RLine.Row("Balance", rupees(live.sumOf { it.balancePaise }), true))
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { TotalsStrip(listOf(Triple("${live.size}", "bills", false), Triple(rupees(live.sumOf { it.totalPaise }), "total ₹", false),
            Triple(rupees(live.sumOf { it.paidPaise }), "paid ₹", false), Triple(rupees(live.sumOf { it.balancePaise }), "balance ₹", live.any { it.balancePaise > 0 }))) }
        OutlinedButton({ vm.viewDoc(title, paper()) }, enabled = rows.isNotEmpty()) { Text("👁 View list") }
        OutlinedButton({ vm.printReport(title, paper()) }, enabled = rows.isNotEmpty()) { Text("🖨 Print list") }
    }
    if (rows.isEmpty()) { Text(if (kind.isNotEmpty() && all.any { it.id !in kinds }) "Sorting the bills…" else "No bills for these dates.", color = Color.Gray); return@Frame }
    val w = listOf(0.4f, 1.7f, 2.4f, 3.2f, 1.1f, 1.1f, 1.1f)
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf("SL", "BILL · DATE", "CUSTOMER", "VEGETABLES", "BILL ₹", "PAID ₹", "BALANCE ₹").forEachIndexed { i, t ->
            Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MHead, textAlign = if (i >= 4) TextAlign.End else TextAlign.Start, maxLines = 1) }
    }
    rows.forEachIndexed { i, b ->
        val k = kinds[b.id].orEmpty()
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (b.live) MLine else Color(0xFFFBE9E9)).padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${i + 1}", Modifier.weight(w[0]), fontSize = 15.sp, color = MHead)
                Column(Modifier.weight(w[1])) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(b.no, fontWeight = FontWeight.Bold, fontSize = 16.sp, textDecoration = if (b.live) null else androidx.compose.ui.text.style.TextDecoration.LineThrough)
                        if (b.id in doubles) Text("Double · merge", Modifier.padding(start = 6.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFFFFE082)).clickable { vm.screen = "web:/veg/invoices" }.padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    if (k.isNotEmpty()) Text(KIND_WORD[k] ?: k, Modifier.clip(RoundedCornerShape(6.dp)).background(when (k) { "retail" -> Color(0xFFFFE9C7); "order" -> Color(0xFFD6E6F7); "arrival" -> Color(0xFFD7EBDD); else -> Color(0xFFE0E0E0) }).padding(horizontal = 6.dp, vertical = 1.dp), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(mDmy(b.date) + (if (b.time.isNotBlank()) " · ${b.time}" else "") + if (b.by.isNotBlank()) " · by ${b.by}" else "", fontSize = 12.sp, color = Color.Gray)
                }
                Text(who(b), Modifier.weight(w[2]), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(b.items, Modifier.weight(w[3]), fontSize = 14.sp, color = MHead, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(if (b.live) rupees(b.totalPaise) else "", Modifier.weight(w[4]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                Text(if (b.live) rupees(b.paidPaise) else "", Modifier.weight(w[5]), textAlign = TextAlign.End)
                Text(if (b.live) rupees(b.balancePaise) else "", Modifier.weight(w[6]), textAlign = TextAlign.End, color = if (b.balancePaise > 0) MRed else Color.Unspecified)
            }
            Box(Modifier.fillMaxWidth().padding(start = 40.dp)) {
                BillActions(vm, b, b.date, reqs, onEdit = { vm.editBill(b.id, k) }, onMessage = { m -> scope.launch { snack.say(m) } }, onChanged = { tick++ }, kind = k)
            }
        }
    }
}

// ------------------------------------------------------------------ Load stock
// As the web's Load stock (VegLoadInvoice.jsx LoadStock): every load line with what came, sold and is left; lines kept too long (red) and older lines
// with stock are counted on top; Open bag / Open box (weighed now, sold by the kg), Closing stock (boxes / bags left weighed, sold tomorrow), and for
// the Vegetable admin Wastage of one line, of the ticked lines, or of every line kept too long. A tap on a line opens its load invoice.

@Composable
fun LoadStockScreen(vm: PosViewModel) = Frame(vm, "📦 Load stock", 1500.dp) { snack ->
    var dated by remember { mutableStateOf(false) }   // false: the latest loads (as the web Load stock opens); true: the dates chosen
    var from by remember { mutableStateOf(mToday()) }; var to by remember { mutableStateOf(mToday()) }
    var all by remember { mutableStateOf(false) }       // also the lines sold out
    var q by remember { mutableStateOf("") }
    var data by remember { mutableStateOf<LoadStockData?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var opening by remember { mutableStateOf<Pair<LoadStockLine, Boolean>?>(null) }      // the line, box (true) or bag
    var windUp by remember { mutableStateOf<Pair<List<LoadStockLine>, Boolean>?>(null) }  // the lines, closing (true) or wastage
    var editing by remember { mutableStateOf<Pair<LoadStockLine, Boolean>?>(null) }   // Edit open bag (false) / box (true)
    val scope = rememberCoroutineScope()
    val mayWaste = vm.can("vegapprove")
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }
    LaunchedEffect(dated, from, to, all, vm.refreshTick, tick) {
        data = null; err = ""
        data = try { vm.api.loadStockPage(if (dated) from else "", if (dated) to else "", all) } catch (e: Exception) { err = e.message ?: "Could not load the stock"; LoadStockData(emptyList(), 0, 0, 3) }
    }
    fun title(l: LoadStockLine) = (vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.itemName) + if (l.grade.isNotBlank()) " · ${l.grade}" else ""
    fun farmer(l: LoadStockLine) = listOf(l.farmerCode, l.farmer).filter { it.isNotBlank() }.joinToString(" · ")
    fun came(l: LoadStockLine) = listOf(if (l.boxes > 0) "${l.boxes} box" else "", if (l.bags > 0) "${l.bags} bag" else "", if (l.kgMilli > 0) "${kgText(l.kgMilli)} kg" else "").filter { it.isNotBlank() }.joinToString(" · ")
    // sold, without what went to wastage (shown on its own), as the web
    fun sold(l: LoadStockLine) = listOf((l.soldBoxes - l.wastedBoxes).let { if (it > 0) "$it box" else "" }, (l.soldBags - l.wastedBags).let { if (it > 0) "$it bag" else "" },
        (l.soldMilli - l.wastedMilli).let { if (it > 0) "${kgText(it)} kg" else "" }, (l.soldLooseMilli - l.wastedLooseMilli).let { if (it > 0) "${kgText(it)} kg loose" else "" }).filter { it.isNotBlank() }.joinToString(" · ")
    fun wasted(l: LoadStockLine) = listOf(if (l.wastedBoxes > 0) "${l.wastedBoxes} boxes" else "", if (l.wastedBags > 0) "${l.wastedBags} bags" else "", if (l.wastedMilli > 0) "${kgText(l.wastedMilli)} kg" else "",
        if (l.wastedLooseMilli > 0) "${kgText(l.wastedLooseMilli)} kg loose" else "", if (l.wastedPackMilli > 0) "(${kgText(l.wastedPackMilli)} kg)" else "").filter { it.isNotBlank() }.joinToString(" · ")
    Column {
        Text("Load stock", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MGreen)
        Text("Each load invoice line is stock: what came, what is sold and what is left, in boxes, bags and kg. Older loads still with stock are marked. Tap a line to open its load invoice.", fontSize = 14.sp, color = Color.Gray)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        FilterChip(dated && from == mToday() && to == mToday(), { dated = true; from = mToday(); to = mToday() }, { Text("Today") })
        FilterChip(dated && from == mShift(mToday(), -1) && to == from, { dated = true; from = mShift(mToday(), -1); to = from }, { Text("Yesterday") })
        FilterChip(dated && from == mShift(mToday(), -6) && to == mToday(), { dated = true; from = mShift(mToday(), -6); to = mToday() }, { Text("Last 7 days") })
        FilterChip(!dated, { dated = false }, { Text("All with stock") })
        FilterChip(dated && !(to == mToday() && (from == mToday() || from == mShift(mToday(), -6))) && !(from == mShift(mToday(), -1) && to == from), { dated = true }, { Text("From / To…") })
        Spacer(Modifier.width(8.dp))
        FilterChip(!all, { all = false }, { Text("Left to sell") }); FilterChip(all, { all = true }, { Text("Show sold-out lines too") })
        OutlinedTextField(q, { q = it }, Modifier.width(320.dp), singleLine = true, placeholder = { Text("Farmer, vegetable, load no.") })
        OutlinedButton({ vm.screen = "loads" }) { Text("Load invoices") }
    }
    if (dated) DateRangeBar(from, to) { f, t -> from = f; to = t }
    ErrorLine(err)
    val got = data
    if (got == null) { Text("Loading…", color = Color.Gray); return@Frame }
    // newest load first (as the web sorts it)
    val rows = got.rows.filter { l -> q.isBlank() || listOf(l.no, l.loadNo, l.farmer, l.farmerCode, title(l)).joinToString(" ").contains(q.trim(), true) }
        .sortedWith(compareByDescending<LoadStockLine> { it.date }.thenByDescending { it.no })
    val serial = rows.groupBy { it.loadId }.values.flatten().withIndex().associate { (k, l) -> l.key to k + 1 }
    val pickable = if (mayWaste) rows.filter { it.hasLeft } else emptyList()
    val chosen = pickable.filter { it.key in picked }
    if (got.dueLines > 0) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFE0DD)).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${got.dueLines} line(s) are ${got.wastageDays} or more days old and still unsold (in red).", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = MRed)
        if (mayWaste) Button({ windUp = got.rows.filter { it.due } to false }, colors = ButtonDefaults.buttonColors(containerColor = MRed)) { Text("Move all ${got.dueLines} to wastage") }
        else Text("The Vegetable admin moves them to wastage.", color = Color.Gray, fontSize = 14.sp)
    }
    if (got.oldLines > 0) Text("${got.oldLines} line(s) of earlier days still have stock (highlighted). Sell them first.", Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFF3E0)).padding(10.dp), color = Color(0xFF7A3E00))
    val packLines = rows.filter { it.closable }
    if (packLines.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ windUp = packLines to true }) { Text("Closing stock: weigh the boxes / bags left (${packLines.size} lines)") }
        Text("Not sold today? Keep it as closing stock to sell tomorrow, instead of wastage.", fontSize = 14.sp, color = Color.Gray)
    }
    if (pickable.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val allOn = chosen.size == pickable.size
        Row(Modifier.clickable { picked = if (allOn) emptySet() else pickable.map { it.key }.toSet() }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(allOn, { picked = if (allOn) emptySet() else pickable.map { it.key }.toSet() }); Text("Select all (${pickable.size})") }
        Button({ windUp = chosen to false }, enabled = chosen.isNotEmpty(), colors = ButtonDefaults.buttonColors(containerColor = MRed)) {
            Text(if (chosen.isNotEmpty()) "Move ${chosen.size} selected to wastage" else "Tick lines to move to wastage") }
        if (chosen.isNotEmpty()) TextButton({ picked = emptySet() }) { Text("Clear") }
    }
    fun loadStockPaper(): List<RLine> = buildList {
            add(RLine.Row("Loads", if (dated) (if (from == to) mDmy(from) else "${mDmy(from)} – ${mDmy(to)}") else "Latest", true)); add(RLine.Rule)
            rows.groupBy { it.loadId }.values.forEach { g ->
                val x = g.first(); add(RLine.Head("${x.no} · ${mDmy(x.date)}" + if (x.loadNo.isNotBlank()) " · Load ${x.loadNo}" else ""))
                g.forEach { l ->
                    add(RLine.Row("${farmer(l)} · ${title(l)}", l.leftText.ifBlank { "sold out" }, true, sl = serial[l.key] ?: 0))
                    add(RLine.Row("   Came ${came(l)}" + sold(l).let { if (it.isNotBlank()) " · sold $it" else "" } + wasted(l).let { if (it.isNotBlank()) " · wastage $it" else "" }))
                }
            }
            add(RLine.Rule); add(RLine.Row("Boxes left", "${rows.sumOf { it.leftBoxes }}", true)); add(RLine.Row("Bags left", "${rows.sumOf { it.leftBags }}", true))
            add(RLine.Row("Kg left", kgText(rows.sumOf { it.leftMilli ?: 0L }) + " kg", true)); add(RLine.Row("Loose kg left", kgText(rows.sumOf { it.leftLooseMilli }) + " kg", true))
        }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { TotalsStrip(listOf(Triple("${rows.size}", "lines", false), Triple("${rows.sumOf { it.leftBoxes }}", "boxes left", false), Triple("${rows.sumOf { it.leftBags }}", "bags left", false),
            Triple(kgText(rows.sumOf { it.leftMilli ?: 0L }), "kg left", false), Triple(kgText(rows.sumOf { it.leftLooseMilli }), "loose kg left", false), Triple("${rows.count { it.due }}", "kept too long", rows.any { it.due }))) }
        OutlinedButton({ vm.viewDoc("LOAD STOCK", loadStockPaper()) }, enabled = rows.isNotEmpty()) { Text("👁 View") }
        OutlinedButton({ vm.printReport("LOAD STOCK", loadStockPaper()) }, enabled = rows.isNotEmpty()) { Text("🖨 Print") }
        // PDF / Excel as the web's: the lines shown, most recent load first, the boxes, bags and kg added up, the dates at the top
        ExportButtons(vm, rows.isNotEmpty()) {
            fun k(m: Long?) = if (m == null || m == 0L) "" else kgText(m)
            ExportTable("Load stock", listOf(if (dated) (if (from == to) mDmy(from) else "${mDmy(from)} – ${mDmy(to)}") else "Every load with stock left", if (all) "sold-out lines too" else "", q.trim().let { if (it.isNotEmpty()) "\"$it\"" else "" }).filter { it.isNotBlank() }.joinToString(" · "),
                listOf("Load", "Date", "Farmer", "Vegetable", "Boxes", "Boxes left", "Bags", "Bags left", "Kg", "Kg left", "Loose kg left", "Sold", "Wastage"),
                rows.map { l -> listOf(l.no + if (l.loadNo.isNotBlank()) " · ${l.loadNo}" else "", mDmy(l.date), farmer(l), title(l), if (l.boxes > 0) "${l.boxes}" else "", if (l.boxes > 0) "${l.leftBoxes}" else "",
                    if (l.bags > 0) "${l.bags}" else "", if (l.bags > 0) "${l.leftBags}" else "", k(l.kgMilli), if (l.kgMilli > 0) k(l.leftMilli) else "", k(l.leftLooseMilli), sold(l), wasted(l)) },
                listOf("Total", "", "", "", "${rows.sumOf { it.boxes }}", "${rows.sumOf { it.leftBoxes }}", "${rows.sumOf { it.bags }}", "${rows.sumOf { it.leftBags }}", k(rows.sumOf { it.kgMilli }), k(rows.sumOf { it.leftMilli ?: 0L }), k(rows.sumOf { it.leftLooseMilli }), "", ""),
                setOf(4, 5, 6, 7, 8, 9, 10))
        }
    }
    if (rows.isEmpty()) { Text(if (all) "No load lines for these dates." else "No load stock left.", color = Color.Gray) }
    else {
        val w = listOf(0.4f, 2.0f, 2.4f, 1.6f, 1.9f, 1.8f, 0.7f)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (pickable.isNotEmpty()) Spacer(Modifier.width(40.dp))
            listOf("SL", "FARMER", "VEGETABLE", "CAME", "SOLD", "LEFT", "DAYS").forEachIndexed { i, t ->
                Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MHead, textAlign = if (i >= 3) TextAlign.End else TextAlign.Start, maxLines = 1) }
        }
        rows.groupBy { it.loadId }.values.forEach { g ->
            val x = g.first()
            Text("${x.no} · ${mDmy(x.date)}" + (if (x.loadNo.isNotBlank()) " · Load ${x.loadNo}" else "") + " · ${g.size} lines", Modifier.padding(top = 6.dp), fontWeight = FontWeight.Bold, color = MDeep, fontSize = 16.sp)
            g.forEach { l ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (l.due) Color(0xFFFFE0DD) else if (l.old && l.hasLeft) Color(0xFFFFF3E0) else MLine)
                    .clickable { vm.openLoadId = l.loadId; vm.screen = "loads" }.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (pickable.isNotEmpty()) Box(Modifier.width(40.dp)) { if (mayWaste && l.hasLeft) Checkbox(l.key in picked, { on -> picked = if (on) picked + l.key else picked - l.key }) }
                        Text("${serial[l.key] ?: ""}", Modifier.weight(w[0]), color = MHead)
                        Text(farmer(l), Modifier.weight(w[1]), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Row(Modifier.weight(w[2]), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            VegThumb(vm, l.itemId, 30.dp); Text(title(l), fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                        Text(came(l), Modifier.weight(w[3]), textAlign = TextAlign.End, fontSize = 14.sp)
                        Column(Modifier.weight(w[4]), horizontalAlignment = Alignment.End) {
                            Text(sold(l).ifBlank { "–" }, textAlign = TextAlign.End, fontSize = 14.sp, color = MHead)
                            wasted(l).let { if (it.isNotBlank()) Text("Wastage: $it", textAlign = TextAlign.End, fontSize = 12.sp, color = MRed) } }
                        Column(Modifier.weight(w[5]), horizontalAlignment = Alignment.End) {
                            Text(l.leftText.ifBlank { "sold out" }, textAlign = TextAlign.End, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = if (l.hasLeft) MRed else Color.Gray)
                            if (l.openedBoxes + l.openedBags > 0) Text(listOf(if (l.openedBoxes > 0) "${l.openedBoxes} box(es)" else "", if (l.openedBags > 0) "${l.openedBags} bag(s)" else "").filter { it.isNotBlank() }.joinToString(", ") + " opened", fontSize = 12.sp, color = Color.Gray)
                            if (l.closingNowMilli > 0) Text("Closing ${kgText(l.closingNowMilli)} kg" + if (l.closingDate.isNotBlank()) " · ${mDmy(l.closingDate)}" else "", fontSize = 12.sp, color = Color.Gray) }
                        Column(Modifier.weight(w[6]), horizontalAlignment = Alignment.End) {
                            Text(when { !l.old -> "today"; l.ageDays == 1 -> "Yesterday's"; else -> "${l.ageDays} days old" }, textAlign = TextAlign.End, fontSize = 13.sp,
                                color = if (l.due) MRed else MHead, fontWeight = if (l.due) FontWeight.Bold else FontWeight.Normal)
                            // paid to the farmer on a Patti already: still in stock to sell (as the web's badge)
                            if (l.paid) Text("Paid on Patti", Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFDDF3E4)).padding(horizontal = 6.dp), fontSize = 12.sp, color = MGreen, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (l.leftBags > 0 || l.leftBoxes > 0 || l.openedBags + l.openedBoxes > 0 || (mayWaste && l.hasLeft)) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End)) {
                        val pad = PaddingValues(horizontal = 12.dp, vertical = 2.dp)
                        if (l.leftBags > 0) OutlinedButton({ opening = l to false }, Modifier.height(36.dp), contentPadding = pad) { Text("Open bag", fontSize = 13.sp) }
                        if (l.leftBoxes > 0) OutlinedButton({ opening = l to true }, Modifier.height(36.dp), contentPadding = pad) { Text("Open box", fontSize = 13.sp) }
                        if (l.openedBags > 0) OutlinedButton({ editing = l to false }, Modifier.height(36.dp), contentPadding = pad) { Text("Edit open bag", fontSize = 13.sp) }
                        if (l.openedBoxes > 0) OutlinedButton({ editing = l to true }, Modifier.height(36.dp), contentPadding = pad) { Text("Edit open box", fontSize = 13.sp) }
                        if (l.closable) OutlinedButton({ windUp = listOf(l) to true }, Modifier.height(36.dp), contentPadding = pad) { Text("Closing stock", fontSize = 13.sp) }
                        if (mayWaste && l.hasLeft) OutlinedButton({ windUp = listOf(l) to false }, Modifier.height(36.dp), contentPadding = pad) { Text("Wastage", fontSize = 13.sp, color = MRed) }
                    }
                }
            }
        }
    }
    opening?.let { (l, box) -> OpenPackDialog(vm, l, box, onClose = { opening = null }) { m -> opening = null; tick++; scope.launch { snack.say(m) } } }
    editing?.let { (l, box) -> EditOpenedDialog(vm, l, box, onClose = { editing = null }) { m -> editing = null; tick++; scope.launch { snack.say(m) } } }
    windUp?.let { (list, closing) -> WindUpDialog(vm, list, closing, onClose = { windUp = null }) { m -> windUp = null; picked = emptySet(); tick++; scope.launch { snack.say(m) } } }
}

/** Open bag / Open box (the web's OpenBagSheet): bags or boxes of a load line weighed now; their kg is sold by the kg (unit Loose kg). */
@Composable
private fun OpenPackDialog(vm: PosViewModel, l: LoadStockLine, box: Boolean, onClose: () -> Unit, onDone: (String) -> Unit) {
    var n by remember { mutableStateOf("1") }; var kgs by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val whole = if (box) l.leftBoxes else l.leftBags
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("${if (box) "Open box" else "Open bag"} · ${l.itemName}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${if (l.farmerCode.isNotBlank()) l.farmerCode + " · " else ""}${l.farmer} · ${l.no}${if (l.loadNo.isNotBlank()) " (${l.loadNo})" else ""} · $whole ${if (box) "box(es)" else "bag(s)"} left whole", fontSize = 14.sp, color = Color.Gray)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(n, { v -> n = v.filter { it.isDigit() }.take(4) }, Modifier.weight(1f), singleLine = true, label = { Text("${if (box) "Boxes" else "Bags"} opened") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                OutlinedTextField(kgs, { v -> kgs = v.filter { it.isDigit() || it == '.' }.take(9) }, Modifier.weight(1.4f), singleLine = true, label = { Text("Their weight (kg), weighed now") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
            }
            Text(if (box) "The opened boxes are no longer whole boxes: their kg is sold by the kg to one or more buyers (Retail bill and Arrival entry: unit Loose kg), e.g. 30 kg to one and 9 kg to another."
                else "The opened bags are no longer whole bags: their kg is sold by the kg (Retail bill and Arrival entry: unit Loose kg).", fontSize = 13.sp, color = Color.Gray)
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; scope.launch {
            try { vm.api.openPack(l.loadId, l.lineId, box, n, kgs); onDone("$n ${if (box) "box(es)" else "bag(s)"} opened: $kgs kg loose") } catch (e: Exception) { err = e.message ?: "Could not open"; busy = false }
        } }, enabled = !busy && (kgs.toDoubleOrNull() ?: 0.0) > 0) { Text(if (busy) "Saving…" else "Open") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

/** Closing stock (closing = true) or Wastage (the web's WastageSheet): the boxes and bags left of each line weighed and their total kg typed.
 *  Closing stock stays in Load stock to sell tomorrow; wastage writes off everything left. The Super Admin and the Vegetable Head may leave the kg out for wastage. */
@Composable
private fun WindUpDialog(vm: PosViewModel, list: List<LoadStockLine>, closing: Boolean, onClose: () -> Unit, onDone: (String) -> Unit) {
    val kgOf = remember { mutableStateMapOf<String, String>().apply { list.filter { it.closingNowMilli > 0 }.forEach { put(it.key, kgText(it.closingNowMilli)) } } }
    var note by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val kgOptional = !closing && vm.can("vegsuperedit")
    fun milli(l: LoadStockLine) = if (l.packsLeft) ((kgOf[l.key]?.toDoubleOrNull() ?: 0.0) * 1000).toLong() else 0L
    fun whole(l: LoadStockLine) = milli(l) + if (closing) 0L else (l.leftMilli ?: 0L) + l.leftLooseMilli
    val missing = if (kgOptional) emptyList() else list.filter { it.packsLeft && milli(it) <= 0 }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, modifier = Modifier.widthIn(max = 900.dp),
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text(if (closing) "Closing stock · " + (if (list.size == 1) "${list[0].itemName} of ${list[0].no}" else "${list.size} load lines")
            else if (list.size == 1) "${list[0].itemName} of ${list[0].no} to wastage" else "${list.size} load lines to wastage") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (closing) "Weigh the boxes and bags left and enter their total kg. Nothing is written off: they stay in Load stock and can be sold tomorrow. The farmer's Patti takes this kg for the boxes and bags still unsold. Weigh again any evening to replace it."
                else "Everything left of these lines (boxes, bags, kg, loose kg) is written off as unsold: it can no longer be sold. Weigh the boxes and bags left and enter their total kg: the farmer's Patti is made on the whole kg. The Vegetable admin can reverse it from the Wastage page.", fontSize = 14.sp, color = Color.Gray)
            if (kgOptional) Text("You may leave the kg and the note empty: the boxes and bags are then written off without their kg.", fontSize = 14.sp, color = MDeep)
            list.forEach { l ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("${l.no}${if (l.loadNo.isNotBlank()) " · " + l.loadNo else ""} · ${listOf(l.farmerCode, l.farmer).filter { it.isNotBlank() }.joinToString(" · ")} · ${l.itemName}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                        Text("Left: " + listOf(l.packText, if ((l.leftMilli ?: 0) > 0) "${kgText(l.leftMilli ?: 0)} kg" else "", if (l.leftLooseMilli > 0) "${kgText(l.leftLooseMilli)} kg loose" else "").filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "–" }, fontSize = 13.sp, color = Color.Gray)
                    }
                    if (l.packsLeft) OutlinedTextField(kgOf[l.key].orEmpty(), { v -> kgOf[l.key] = v.filter { it.isDigit() || it == '.' }.take(9) }, Modifier.width(150.dp), singleLine = true,
                        isError = err.isNotBlank() && milli(l) <= 0 && !kgOptional, label = { Text(if (kgOptional) "kg (optional)" else "kg") },
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
                    Text(if (whole(l) > 0) "${kgText(whole(l))} kg" else "–", Modifier.width(90.dp), textAlign = TextAlign.End)
                }
            }
            Text((if (closing) "Total kg kept as closing stock: " else "Total kg written off: ") + kgText(list.sumOf { whole(it) }) + " kg", fontWeight = FontWeight.Bold)
            if (!closing) OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Note (optional)") }, keyboardOptions = NoSuggest)
            ErrorLine(err)
        } },
        confirmButton = { Button({
            if (missing.isNotEmpty()) { val l = missing[0]; err = "${l.itemName} (${l.no}): enter the total kg of the ${l.packText} left"; return@Button }
            busy = true; err = ""
            scope.launch { try { val n = vm.api.windUp(list.map { it to kgOf[it.key].orEmpty() }, closing, note); onDone(if (closing) "Closing stock saved for $n line(s)" else "$n moved to wastage") }
                catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } }
        }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = if (closing) MGreen else MRed)) { Text(if (busy) "Saving…" else if (closing) "Save closing stock" else "Move to wastage") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Back") } })
}

/** Edit open bag / Edit open box (the web's EditOpenedSheet): the bags (boxes) opened in all and their weight in all, prefilled, with a reason.
 *  Never below the loose kg already sold; 0 and 0 undoes the opening while none of it is sold. */
@Composable
private fun EditOpenedDialog(vm: PosViewModel, l: LoadStockLine, box: Boolean, onClose: () -> Unit, onDone: (String) -> Unit) {
    val was = if (box) l.openedBoxes else l.openedBags; val other = if (box) l.openedBags else l.openedBoxes
    val mine = if (other > 0) Math.round(l.looseMilli.toDouble() * was / (was + other)) else l.looseMilli
    val soldLoose = maxOf(0L, l.looseMilli - l.leftLooseMilli)
    var n by remember { mutableStateOf("$was") }; var kgs by remember { mutableStateOf(kgText(mine)) }; var why by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val word = if (box) "box(es)" else "bag(s)"
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("${if (box) "Edit open box" else "Edit open bag"} · ${l.itemName}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${if (l.farmerCode.isNotBlank()) l.farmerCode + " · " else ""}${l.farmer} · ${l.no}${if (l.loadNo.isNotBlank()) " (${l.loadNo})" else ""} · $was $word opened, ${kgText(mine)} kg loose; ${if (box) l.leftBoxes else l.leftBags} still whole" +
                if (soldLoose > 0) "; ${kgText(soldLoose)} kg of the loose kg sold" else "", fontSize = 14.sp, color = Color.Gray)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(n, { v -> n = v.filter { it.isDigit() }.take(4) }, Modifier.weight(1f), singleLine = true, label = { Text(if (box) "Boxes opened in all" else "Bags opened in all") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number))
                OutlinedTextField(kgs, { v -> kgs = v.filter { it.isDigit() || it == '.' }.take(9) }, Modifier.weight(1.2f), singleLine = true, label = { Text("Their weight in all (kg)") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal))
            }
            OutlinedTextField(why, { why = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Reason") }, placeholder = { Text("e.g. weighed wrong") }, keyboardOptions = NoSuggest)
            Text("The totals, not what to add. Not below the loose kg already sold. 0 $word and 0 kg undoes the opening (they are whole again) while none of it is sold.", fontSize = 13.sp, color = Color.Gray)
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; scope.launch {
            try { vm.api.editOpened(l.loadId, l.lineId, box, n, kgs, why.trim()); onDone("Opened $word corrected: $n, ${kgs.ifBlank { "0" }} kg loose") } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false }
        } }, enabled = !busy && why.trim().length >= 5) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}
