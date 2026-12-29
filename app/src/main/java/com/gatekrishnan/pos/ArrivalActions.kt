package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

// The arrival's approval work, as on the web's arrival page (VegArrivalEntry.jsx entryActions / restoreArrival / TraysToFarmerSheet):
//  - the checker (vegarrivalapprove): Save kg & prices, Approve (every vegetable priced; its stock is made);
//  - the approver (vegapprove): Undo approval (while nothing is billed), Answer the counter's request without a change, Restore a deleted arrival;
//  - the counter (not an approver): Ask for correction;
//  - anyone who buys or sells: Send trays to farmer; Bill, Patti now / Make Patti open those pages;
//  - the History of the arrival.
// The kg and prices typed on the form (prices()) go with Approve and Save kg & prices, as the web sends them.

private val AGreen = Color(0xFF1B6B3A)
private val ARed = Color(0xFFB42318)
private val AGold = Color(0xFFB7791F)

/** ISO time from the server in this device's time: 18/11/2026 08:56. */
fun localStamp(iso: String): String = try {
    val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(f.parse(iso.take(19))!!)
} catch (_: Exception) { iso.take(16).replace('T', ' ') }

private val HISTORY_WORDS = mapOf("discarded" to "Deleted / discarded", "restored" to "Brought back after a delete", "priced" to "Prices entered", "approved" to "Approved (stock made)",
    "corrected" to "Corrected", "approval_undone" to "Approval undone (stock taken back)", "correction_asked" to "Correction asked", "request_dismissed" to "Request answered, not changed",
    "billed" to "Billed", "bill_cancelled" to "Bill cancelled (lines free again)", "submitted" to "Submitted", "created" to "Entered", "draft" to "Saved as draft")

/** A reason asked before a step (the web's askReason). */
@Composable
fun ReasonDialog(title: String, note: String, field: String, confirm: String, danger: Boolean, onClose: () -> Unit, onConfirm: suspend (String) -> Unit) {
    var why by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text(title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (note.isNotBlank()) Text(note, fontSize = 14.sp, color = Color.Gray)
            OutlinedTextField(why, { why = it.take(300) }, Modifier.fillMaxWidth(), keyboardOptions = NoSuggest, label = { Text(field) })
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; scope.launch { try { onConfirm(why.trim()); onClose() } catch (e: Exception) { err = e.message ?: "Could not do it"; busy = false } } },
            enabled = (why.isNotBlank() || field.contains("optional")) && !busy, colors = ButtonDefaults.buttonColors(containerColor = if (danger) ARed else AGreen)) { Text(if (busy) "Saving…" else confirm) } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

/** Send trays to the farmer of an arrival (the web's TraysToFarmerSheet): a tray movement "to_vendor" noted "Sent with <arrival no.>". */
@Composable
fun TraysToFarmerDialog(vm: PosViewModel, a: ArrivalInfo, onClose: () -> Unit, onDone: (String) -> Unit) {
    val came = a.lines.sumOf { it.trays }
    var qty by remember { mutableStateOf(if (came > 0) "$came" else "") }; var date by remember { mutableStateOf(aToday()) }; var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Send trays to the farmer · ${a.no}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(listOf(a.vendor, if (came > 0) "$came trays came with this lot" else "").filter { it.isNotBlank() }.joinToString(" · "), color = Color.Gray, fontSize = 14.sp)
            OutlinedTextField(qty, { v -> qty = v.filter { it.isDigit() }.take(5) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Trays sent") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            DayPicker("Date", date) { date = it }
            OutlinedTextField(note, { note = it.take(120) }, Modifier.fillMaxWidth(), singleLine = true, keyboardOptions = NoSuggest, label = { Text("Note (optional)") })
            ErrorLine(err)
        } },
        confirmButton = { Button({
            val n = qty.toIntOrNull() ?: 0
            if (n <= 0) { err = "Enter the number of trays"; return@Button }
            busy = true; err = ""
            scope.launch { try { vm.api.tray("to_vendor", a.vendorId, n, date, ("Sent with " + a.no + if (note.isNotBlank()) " · $note" else "").take(200)); onDone("$n trays sent to ${a.vendor.ifBlank { "the farmer" }}") }
                catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } }
        }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = AGreen)) { Text(if (busy) "Saving…" else "Send trays") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Back") } })
}

/** A date with ◀ ▶ (today at most), as the web's date box with max = today. */
@Composable
fun DayPicker(label: String, date: String, onDate: (String) -> Unit) {
    fun shift(d: String, n: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); val c = java.util.Calendar.getInstance(); c.time = f.parse(d)!!; c.add(java.util.Calendar.DATE, n); return f.format(c.time) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, color = Color.Gray)
        OutlinedButton({ onDate(shift(date, -1)) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("◀") }
        Text(date.split("-").reversed().joinToString("/"), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        OutlinedButton({ onDate(shift(date, 1)) }, enabled = date < aToday(), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("▶") }
        if (date != aToday()) TextButton({ onDate(aToday()) }) { Text("Today") }
    }
}

/**
 * The approval panel of an arrival opened in Arrival entry (or a deleted one). prices(): the kg and price typed on each saved line ({ lineId: (rate, qty) }).
 * onChanged(info): after a step, with the arrival as it is now (null when it should be closed); onCorrect: open it to correct (the form).
 */
@Composable
fun ArrivalActionPanel(vm: PosViewModel, id: String, correcting: Boolean, prices: () -> Map<String, Pair<String, String>>, onChanged: (ArrivalInfo?, String) -> Unit, onCorrect: () -> Unit) {
    var a by remember(id) { mutableStateOf<ArrivalInfo?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var dialog by remember { mutableStateOf("") }   // approve, unapprove, ask, dismiss, restore, trays
    var busy by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(id, tick) { a = try { vm.api.arrivalInfo(id) } catch (e: Exception) { err = e.message ?: "Could not load the arrival"; a } }
    val x = a ?: return
    val mayEnter = listOf("veg", "vegpurchase", "vegcounter", "vegdesk").any { vm.can(it) }
    val mayApprove = vm.can("vegapprove") || vm.can("vegsuperedit"); val mayCheck = vm.can("vegarrivalapprove")   // the Vegetable Head corrects like the Super Admin
    val asked = x.asked
    val ownToday = x.isSub && (x.createdBy == (vm.rights?.username ?: vm.username) || vm.can("vegdayedit")) && x.date == aToday()
    fun done(msg: String, close: Boolean = false) { scope.launch { val now = try { vm.api.arrivalInfo(id) } catch (_: Exception) { null }; a = now ?: a; onChanged(if (close) null else now, msg) } }
    fun step(path: String, body: JSONObject, msg: String, close: Boolean = false) {
        busy = true; err = ""
        scope.launch { try { vm.api.arrivalStep(id, path, body); done(msg, close) } catch (e: Exception) { err = e.message ?: "Could not do it" }; busy = false }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Arrival ${x.no}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = AGreen)
                val word = if (!x.live) "deleted" else x.entryStatus
                Text(word, Modifier.clip(RoundedCornerShape(6.dp)).background(when (word) { "deleted" -> Color(0xFFFFE0DD); "submitted" -> Color(0xFFFFF3C4); "draft" -> Color(0xFFE3E7EA); else -> Color(0xFFDDF3E4) }).padding(horizontal = 8.dp, vertical = 2.dp), fontWeight = FontWeight.SemiBold)
                Text(listOf(x.date.split("-").reversed().joinToString("/"), x.vendor, if (x.createdBy.isNotBlank()) "entered by ${x.createdBy}" else "").filter { it.isNotBlank() }.joinToString(" · "), color = Color.Gray, fontSize = 14.sp)
            }
            // the buttons, in the web's order
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (mayCheck && x.isSub) Button({ dialog = "approve" }, enabled = asked == null && !busy, colors = ButtonDefaults.buttonColors(containerColor = AGreen)) { Text("Approve") }
                if (((x.isSub && (mayCheck || ownToday)) || (x.isAppr && mayApprove)) && !correcting) OutlinedButton(onCorrect) { Text("Correct…") }
                if (x.live && x.entryStatus != "draft" && listOf("veg", "vegpurchase", "vegsell", "vegdesk").any { vm.can(it) }) OutlinedButton({ dialog = "trays" }) { Text("Send trays to farmer") }
                if (x.isAppr && listOf("veg", "vegsell", "vegapprove").any { vm.can(it) } && x.lines.any { it.billStatus.isBlank() })
                    Button({ vm.billArrival = x.id; vm.billingTab = ""; vm.screen = "billing" }, colors = ButtonDefaults.buttonColors(containerColor = AGreen)) { Text("Bill") }
                if (x.isAppr && x.lines.any { it.billStatus.isBlank() && it.paidPattiId.isBlank() } && (vm.can("veg") || vm.can("vegpurchase")))
                    OutlinedButton({ vm.openFarmerPatti(x.vendorId); vm.pattiArrivals = x.id }) { Text("Patti now (bill later)") }
                if (x.lines.any { it.billStatus == "billed" && it.pattiNo.isBlank() } && (vm.can("veg") || vm.can("vegpurchase")))
                    OutlinedButton({ vm.openFarmerPatti(x.vendorId); vm.pattiArrivals = x.id }) { Text("Make Patti") }
                if (mayApprove && x.isAppr && !x.anyBilled) OutlinedButton({ dialog = "unapprove" }) { Text("Undo approval", color = ARed) }
                if (mayEnter && !mayApprove && (x.isSub || x.isAppr) && asked == null) OutlinedButton({ dialog = "ask" }) { Text("Ask for correction") }
                if (x.history.isNotEmpty()) TextButton({ showHistory = !showHistory }) { Text(if (showHistory) "Hide history" else "History (${x.history.size})") }
            }
            // a deleted arrival: who deleted it and why; the Vegetable admin brings it back
            if (!x.live) Column(Modifier.fillMaxWidth().border(2.dp, ARed, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val h = x.history.lastOrNull { it.kind == "discarded" }
                Text("This arrival was deleted", color = ARed, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("by ${x.cancelledBy.ifBlank { h?.by ?: "?" }}" + (h?.at?.let { " · " + localStamp(it) } ?: ""), color = Color.Gray)
                Text("Reason: ${x.cancelReason.ifBlank { h?.reason ?: "—" }}")
                if (mayApprove) Button({ dialog = "restore" }, colors = ButtonDefaults.buttonColors(containerColor = AGreen)) { Text("Restore this arrival") }
            }
            // the counter's open request
            if (asked != null) Column(Modifier.fillMaxWidth().border(1.dp, AGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Correction asked · ${asked.first} · ${localStamp(asked.second)}", fontWeight = FontWeight.Bold)
                Text(asked.third)
                if (if (x.isSub) mayCheck else mayApprove) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!correcting) OutlinedButton(onCorrect) { Text("Correct…") }
                    TextButton({ dialog = "dismiss" }) { Text("Answer without a change") }
                }
            }
            // the checker prices the counter's list
            if (x.isSub && mayCheck) Column(Modifier.fillMaxWidth().border(1.dp, AGold, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Check the list: correct the kg and enter the prices", fontWeight = FontWeight.Bold)
                Text("The counter gives only the receiving and delivery. Correct the kg where needed and enter the price of each vegetable below, then Approve.", fontSize = 14.sp, color = Color.Gray)
                OutlinedButton({ step("prices", vm.api.pricesBody(prices()), "Kg and prices saved") }, enabled = !busy) { Text("Save kg & prices") }
            }
            if (showHistory) Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                x.history.reversed().forEach { h ->
                    Text((HISTORY_WORDS[h.kind] ?: h.kind.replace('_', ' ')) + " · ${h.by} · ${localStamp(h.at)}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (h.reason.isNotBlank()) Text("Reason: ${h.reason}", fontSize = 13.sp)
                    if (h.changes.isNotEmpty()) Text(h.changes.joinToString(" · "), fontSize = 13.sp, color = Color.Gray)
                }
            }
            ErrorLine(err)
        }
    }
    when (dialog) {
        "approve" -> {
            val typed = prices()
            val missing = x.lines.filter { it.ratePaise <= 0 && typed[it.lineId]?.first.isNullOrBlank() }
            if (missing.isNotEmpty()) AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Enter the price of every vegetable first") },
                text = { Text("No price yet: " + missing.joinToString(", ") { it.itemName }) }, confirmButton = { TextButton({ dialog = "" }) { Text("OK") } })
            else AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Approve arrival ${x.no}?") }, text = { Text("Its stock is made now (kg less rejected kg).") },
                confirmButton = { Button({ dialog = ""; step("approve", vm.api.pricesBody(typed), "Arrival ${x.no} approved", close = true) }, colors = ButtonDefaults.buttonColors(containerColor = AGreen)) { Text("Approve") } },
                dismissButton = { TextButton({ dialog = "" }) { Text("Cancel") } })
        }
        "unapprove" -> ReasonDialog("Undo the approval of ${x.no}", "Its stock is taken back and the arrival is submitted again, to be corrected and approved. Only while none of its stock is billed, moved or written off.",
            "Reason", "Undo approval", true, { dialog = "" }) { r -> vm.api.arrivalStep(id, "unapprove", JSONObject().put("reason", r)); done("Approval of ${x.no} undone") }
        "ask" -> ReasonDialog("Ask to correct ${x.no}", "An approver corrects it, or answers you.", "What should be corrected?", "Send request", false, { dialog = "" }) { r ->
            vm.api.arrivalStep(id, "request-correction", JSONObject().put("reason", r)); done("Correction asked") }
        "dismiss" -> ReasonDialog("Answer the request on ${x.no}", "", "Answer for the counter", "Answer without a change", false, { dialog = "" }) { r ->
            vm.api.arrivalStep(id, "dismiss-request", JSONObject().put("reason", r)); done("Request answered") }
        "restore" -> ReasonDialog("Restore arrival ${x.no}", "It comes back as it was before the delete: a draft as a draft; an approved arrival as submitted, to approve again (its stock is made again) and bill again. Bills and Pattis deleted with it stay deleted.",
            "Why bring it back?", "Restore", false, { dialog = "" }) { r -> vm.api.arrivalStep(id, "restore", JSONObject().put("reason", r)); done("Arrival ${x.no} restored") }
        "trays" -> TraysToFarmerDialog(vm, x, { dialog = "" }) { m -> dialog = ""; tick++; onChanged(a, m) }
    }
}
private fun aToday(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())

/** Check & approve by customer (the web register's "By customer: check" view): every submitted arrival line grouped by the customer it goes to. The checker corrects
 *  the kg or price if needed and presses Mark checked; an arrival is approved (its stock made) once every customer on it is checked. Take check off undoes it. */
@Composable
fun CustomerCheck(vm: PosViewModel, from: String, to: String, onOpen: (String) -> Unit) {
    var rows by remember { mutableStateOf<List<CheckLine>?>(null) }
    var err by remember { mutableStateOf("") }; var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }; var hideDone by remember { mutableStateOf(true) }
    var tick by remember { mutableStateOf(0) }
    val edits = remember { mutableStateMapOf<String, Pair<String?, String?>>() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(from, to, tick) { rows = try { vm.api.submittedLines(from, to) } catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() } }
    val got = rows ?: run { Text("Loading…", color = Color.Gray); return }
    fun qty(l: CheckLine) = edits[l.key]?.first ?: kgText(l.qtyMilli)
    fun rate(l: CheckLine) = edits[l.key]?.second ?: if (l.ratePaise > 0) rateField(l.ratePaise) else ""
    val groups = got.groupBy { it.customerId }.map { (cid, ls) -> Triple(cid, ls, ls.count { !it.checked }) }
        .filter { (_, ls, open) -> (!hideDone || open > 0) && (q.isBlank() || (ls[0].shopNo + " " + ls[0].buyer).contains(q.trim(), true)) }
        .sortedWith(compareByDescending<Triple<String, List<CheckLine>, Int>> { it.third > 0 }.thenBy { it.second[0].buyer })
    val leftOn = got.filter { !it.checked }.groupBy { it.id }.mapValues { (_, v) -> v.map { it.customerId }.toSet().size }
    Text("Every submitted arrival line, customer by customer. Check a customer's lines (correct the kg or price here if needed) and press Mark checked. An arrival is approved, and its stock made, once every customer on it is checked.", fontSize = 14.sp, color = Color.Gray)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(q, { q = it }, Modifier.width(320.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text("Customer or shop no.") })
        Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(hideDone, { hideDone = it }); Text("Only customers still to check") }
    }
    if (msg.isNotBlank()) Text(msg, color = AGreen, fontWeight = FontWeight.SemiBold)
    ErrorLine(err)
    if (groups.isEmpty()) Text(if (got.isNotEmpty()) "Every customer in these dates is checked. Untick \"Only customers still to check\" to see them." else "No arrival is waiting for approval in these dates: only submitted arrivals are checked here.", color = Color.Gray)
    groups.forEach { (cid, ls, open) ->
        val name = ls[0].buyer.ifBlank { "No buyer (into stock)" }
        Column(Modifier.fillMaxWidth().border(1.dp, Color(0xFFD0D7D2), RoundedCornerShape(10.dp)).background(Color.White, RoundedCornerShape(10.dp)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text((if (ls[0].shopNo.isNotBlank()) ls[0].shopNo + " · " else "") + name, Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("${ls.size} lines · ${kgText(ls.sumOf { it.qtyMilli })} kg · ${rupeesSign(ls.sumOf { it.valuePaise })}", color = Color.Gray)
                Text(if (open > 0) "$open to check" else "✓ checked", color = if (open > 0) ARed else AGreen, fontWeight = FontWeight.SemiBold)
                fun go(uncheck: Boolean) {
                    busy = cid + if (uncheck) "-" else "+"; err = ""; msg = ""
                    scope.launch {
                        try {
                            val sel = ls.filter { if (uncheck) it.checked else true }.map { Triple(it, qty(it), rate(it)) }
                            val (ap, wt) = vm.api.checkCustomer(cid, uncheck, sel)
                            msg = if (uncheck) "$name: check taken off" else "$name checked." + (if (ap.isNotEmpty()) " Approved: ${ap.joinToString(", ")}." else "") + (if (wt.isNotEmpty()) " Waiting for other customers: ${wt.joinToString(", ")}." else "")
                            edits.clear(); tick++
                        } catch (e: Exception) { err = e.message ?: "Could not save" }
                        busy = ""
                    }
                }
                if (open > 0) Button({ go(false) }, enabled = busy.isEmpty(), colors = ButtonDefaults.buttonColors(containerColor = AGreen)) { Text(if (busy == "$cid+") "Saving…" else "Mark checked (${ls.size})") }
                if (ls.any { it.checked }) OutlinedButton({ go(true) }, enabled = busy.isEmpty()) { Text("Take check off") }
            }
            ls.forEach { l ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({ onOpen(l.id) }, Modifier.width(110.dp)) { Text(l.no) }
                    Text(l.vendor, Modifier.weight(1.2f)); Text(l.itemName, Modifier.weight(1.2f), fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(qty(l), { v -> edits[l.key] = v.filter { it.isDigit() || it == '.' } to edits[l.key]?.second }, Modifier.width(120.dp), enabled = !l.checked, singleLine = true, label = { Text("Kg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(rate(l), { v -> edits[l.key] = edits[l.key]?.first to v.filter { it.isDigit() || it == '.' } }, Modifier.width(120.dp), enabled = !l.checked, singleLine = true, label = { Text("₹/kg") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Text(rupeesSign(l.valuePaise), Modifier.width(110.dp))
                    Text(l.quality, Modifier.width(80.dp), color = Color.Gray)
                    Text(when { l.checked -> "✓ ${l.checkedBy}"; (leftOn[l.id] ?: 0) > 1 -> "${(leftOn[l.id] ?: 1) - 1} other customer(s) on ${l.no} to check"; else -> "approves ${l.no}" },
                        Modifier.weight(1.3f), fontSize = 13.sp, color = if (l.checked) AGreen else Color.Gray)
                }
            }
        }
    }
}
