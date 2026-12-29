package com.gatekrishnan.pos

import androidx.compose.foundation.rememberScrollState

import androidx.compose.foundation.horizontalScroll

import androidx.compose.foundation.background

import androidx.compose.foundation.clickable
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

// An invoice's own page (finance-frontend src/veg/VegSelling.jsx InvoiceDetail, LinePaySheet, SplitSheet, BillDateSheet), a stock batch's page (VegStock.jsx
// BatchDetail, TransferSheet, OpeningSheet), Goods returned and a return's page (ReturnForm, ReturnDetail, InspectReturnSheet), native.
// Editing an arrival / mixed bill's lines in place (the web's InvoiceEdit) opens the web page; Retail and Order bills are edited on their POS screens.

fun PosViewModel.openInvoice(id: String) { invoiceId = id; error = ""; screen = "invoice" }
fun PosViewModel.openReturn(id: String) { returnId = id; error = ""; screen = "return" }

private fun billKind(i: JSONObject): String { val n = i.s("note"); return when { n == "Retail bill" -> "retail"; n == "Order bill" -> "order"; n.startsWith("Arrival") || n.startsWith("CASH BILL lines") -> "arrival"; else -> "other" } }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun InvoicePageScreen(vm: PosViewModel) {
    val id = vm.invoiceId
    val (i, err, reload) = rememberLoad(vm, id) { vm.api.get("/veg/invoices/$id") }
    val (reqs, _, reqReload) = rememberLoad(vm, id) { vm.api.get("/veg/change-requests?kind=invoice&targetId=$id") }
    val vegHead = vm.rights?.isAdmin == true || vm.can("vegsuperedit"); val askable = !vegHead && (vm.can("veg") || vm.can("vegapprove"))
    val (unlocks, _, unReload) = rememberLoad(vm, askable) { if (askable) vm.api.get("/date-unlocks?business=veg") else JSONObject() }
    var dialog by remember { mutableStateOf("") }; var revPay by remember { mutableStateOf<JSONObject?>(null) }
    Frame(vm, i?.let { "Invoice ${it.s("invoiceNo")}" } ?: tr("Loading…"), wide = 1400.dp) {
        ErrorLine(err)
        if (i == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val live = i.s("status") == "posted"; val c = i.optJSONObject("customer") ?: JSONObject(); val approver = vm.can("vegapprove")
        val seller = vm.can("veg") || vm.can("vegsell"); val yday = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date(System.currentTimeMillis() - 86_400_000)); val old = i.s("date") < yday
        val mine = unlocks?.optJSONArray("rows").objs().filter { it.s("date") == i.s("date") }; val allowed = mine.any { it.optBoolean("usable") }; val waiting = mine.firstOrNull { it.s("state") == "pending" }
        val pastOk = !old || vegHead || allowed
        val rq = reqs?.optJSONArray("rows").objs(); val open = rq.firstOrNull { it.s("status") == "open" }; val allowedEdit = rq.firstOrNull { it.s("action") == "edit" && it.s("status") == "approved" }
        val ownToday = vm.ownToday(i.s("by"), i.s("date")); val kind = billKind(i)
        OutlinedButton({ vm.error = ""; vm.screen = "bills" }) { Text("‹ " + tr("Invoices")) }
        Head("Invoice ${i.s("invoiceNo")}", "${dmyOf(i.s("date"))} ${i.s("time")} · by ${i.s("by")}" + (if (i.s("distributionId").isNotBlank()) " · from a delivery" else "") + " · " + (if (live) i.s("payStatus") else "cancelled").replaceFirstChar { it.uppercase() }) {
            Button({ vm.reprint(i.s("id")) }) { Text("🖨 " + tr("Print")) }
            if (live && i.optLong("balancePaise") > 0 && listOf("veg", "vegsell", "vegcollect", "vegdesk").any { vm.can(it) }) Button({ dialog = "pay" }) { Text(tr("Receive money")) }
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val lines = i.optJSONArray("lines").objs()
            if (live && i.optLong("balancePaise") > 0 && lines.size > 1 && lines.any { it.s("paidBy").isBlank() } && listOf("veg", "vegsell", "vegcollect", "vegdesk").any { vm.can(it) }) OutlinedButton({ dialog = "linepay" }) { Text(tr("Pay for vegetables")) }
            if (live && seller) OutlinedButton({ vm.returnFor = i.s("id"); vm.error = ""; vm.screen = "newreturn" }) { Text(tr("Goods returned")) }
            if (live && approver && pastOk) OutlinedButton({ vm.editBill(i.s("id"), kind) }) { Text(tr("Edit")) }
            if (live && approver && !pastOk && askable && waiting == null) OutlinedButton({ dialog = "askpast" }) { Text(tr("Ask Super Admin to edit")) }
            if (live && !approver && kind in listOf("retail", "order") && ownToday) OutlinedButton({ vm.editBill(i.s("id"), kind) }) { Text(tr("Edit")) }
            if (live && approver && lines.size > 1) OutlinedButton({ dialog = "split" }) { Text(tr("Split")) }
            if (live && vegHead) OutlinedButton({ dialog = "date" }) { Text(tr("Change date")) }
            if (live && approver) TextButton({ dialog = "delete" }) { Text(tr("Delete"), color = Bad) }
            if (live && !approver && (seller || vm.can("vegdesk")) && ownToday) TextButton({ dialog = "owndelete" }) { Text(tr("Delete"), color = Bad) }
            if (live && !approver && (seller || vm.can("vegdesk")) && !ownToday && open == null && allowedEdit == null) { OutlinedButton({ dialog = "reqedit" }) { Text(tr("Request edit")) }; TextButton({ dialog = "reqdel" }) { Text(tr("Request delete")) } }
            if (live && !approver && allowedEdit != null) Button({ vm.editBill(i.s("id"), kind) }) { Text(tr("Edit now (allowed)")) }
        }
        if (live && old && askable && waiting != null) Text("Waiting for the Super Admin to allow bills of ${dmyOf(i.s("date"))} to be edited · “${waiting.s("reason")}”", color = Muted)
        if (live && old && askable && allowed) Text("The Super Admin allowed bills of ${dmyOf(i.s("date"))} to be edited today.", color = Good)
        if (live && open != null) Text("Waiting for the admin: you asked to ${if (open.s("action") == "delete") "delete" else "edit"} · “${open.s("reason")}”", color = Muted)
        // the bill
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(listOf(c.s("shopNo"), c.s("name")).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "CASH BILL" } + if (c.s("place").isNotBlank()) " (${c.s("place")})" else "", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("itemName", "Vegetable", text = { it.s("itemName") + (if (it.s("grade").isNotBlank()) " · ${it.s("grade")}" else "") + (if (it.s("paidBy").isNotBlank()) " · paid (${it.s("paidBy")})" else "") +
                    // a vegetable-wise less (Receive invoice-wise, ₹ per kg) on its line
                    if (it.optLong("lessPaise") > 0) " · Less ${rupeesSign(it.optLong("lessPerKgPaise"))}/kg = ${rupeesSign(it.optLong("lessPaise"))}" else "" }),
                TCol("qtyMilli", "Qty", "qty", text = { l -> if (l.optBoolean("byBox")) "${Math.round(l.optLong("qtyMilli") / 1000.0)} ${if (l.s("unit") == "bag") "bag" else "box"}" else kgText(l.optLong("qtyMilli")) }),
                TCol("ratePaise", "Rate", "money"), TCol("netPaise", "Amount", "money", text = { rupeesSign(if (it.has("netPaise") && !it.isNull("netPaise")) it.optLong("netPaise") else lineAmount(it.optLong("qtyMilli"), it.optLong("ratePaise"))) })),
                i.optJSONArray("lines").objs(), null, null)
            listOf("Less" to i.optLong("discountPaise") + i.optLong("lineLessPaise"), "Less: goods returned" to i.optLong("returnsPaise"), "Bill total" to i.optLong("totalPaise"), "Old balance" to i.optLong("oldBalancePaise"),
                "Paid" to i.optLong("paidPaise"), "Balance" to i.optLong("balancePaise")).filter { it.second != 0L || it.first in listOf("Bill total", "Balance") }.forEach { (l, v) ->
                Row { Text(tr(l), Modifier.weight(1f), fontWeight = if (l in listOf("Bill total", "Balance")) FontWeight.Bold else FontWeight.Normal); Text(rupeesSign(v), fontWeight = if (l in listOf("Bill total", "Balance")) FontWeight.Bold else FontWeight.Normal) } }
            if (i.s("status") == "cancelled") Text("Cancelled by ${i.s("cancelledBy")}: ${i.s("cancelReason")}", color = Bad)
        } }
        // the goods returned on this bill (each a credit note), and the bill after them
        val rets = i.optJSONArray("returns").objs()
        if (rets.isNotEmpty()) { Text(tr("Goods returned on this bill"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("no", "Return"), TCol("date", "Date", "date"),
                TCol("items", "What came back", text = { r -> r.optJSONArray("lines").objs().joinToString(", ") { l -> l.s("itemName") + " " + listOfNotNull(l.optInt("boxes").takeIf { it > 0 }?.let { "$it box" }, l.optInt("bags").takeIf { it > 0 }?.let { "$it bag" }, kgText(l.optLong("qtyMilli")) + " kg").joinToString(" · ") } }),
                TCol("amountPaise", "Credited", "money", text = { rupeesSign(if (it.s("status") == "posted") it.optLong("amountPaise") else 0) }), TCol("status", "Status")), rets, null, onRow = { vm.openReturn(it.s("id")) })
            Text("Bill ${rupeesSign(i.optLong("totalPaise"))} − goods returned ${rupeesSign(i.optLong("returnsPaise"))} = ${rupeesSign(i.optLong("totalPaise") - i.optLong("returnsPaise"))}", color = Muted) }
        val pays = i.optJSONArray("payments").objs()
        if (pays.isNotEmpty()) { Text(tr("Money received"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("no", "Receipt"), TCol("date", "Date", "date"), TCol("mode", "Mode", text = { modeWord(it.s("mode")) }), TCol("reference", "Ref"),
                TCol("amountPaise", "Amount", "money", text = { rupeesSign(if (it.s("status") == "posted") it.optLong("amountPaise") else 0) }), TCol("status", "Status")), pays, null, null,
                strike = { it.s("status") != "posted" }, action = { p -> if (p.s("status") == "posted") TextButton({ revPay = p }) { Text(tr("Reverse")) } }) }
    }
    val x = i ?: return
    val done = { dialog = ""; reload(); reqReload(); unReload() }
    when (dialog) {
        "pay" -> PayDialog(vm, x.optJSONObject("customer") ?: JSONObject(), "in", x.optLong("balancePaise"), invoiceId = x.s("id"), onClose = { dialog = "" }) { done() }
        "linepay" -> LinePayDialog(vm, x, { dialog = "" }) { done() }
        "split" -> SplitBillDialog(vm, x, { dialog = "" }) { madeId -> dialog = ""; vm.openInvoice(madeId) }
        "date" -> BillDateDialog(vm, x, { dialog = "" }) { done() }
        "delete" -> DeleteWithLinksDialog(vm, "invoice", x.s("id"), x.s("invoiceNo"), { dialog = "" }) { done() }
        "owndelete" -> DeleteDialog(vm, "invoice", x.s("id"), x.s("invoiceNo"), true, { msg -> vm.toast = msg; done() }) { dialog = "" }
        "reqedit" -> AskEditDialog(vm, "invoice", x.s("id"), x.s("invoiceNo"), { msg -> vm.toast = msg; done() }) { dialog = "" }
        "reqdel" -> DeleteDialog(vm, "invoice", x.s("id"), x.s("invoiceNo"), false, { msg -> vm.toast = msg; done() }) { dialog = "" }
        "askpast" -> ReasonDialog("Ask the Super Admin to edit ${x.s("invoiceNo")}", "This bill is of ${dmyOf(x.s("date"))}: bills are changed on their own day and the next day only. Once the Super Admin allows ${dmyOf(x.s("date"))} (Approvals · Vegetables), you can edit its bills today.", "Why?", "Ask", false, { dialog = "" }) { why ->
            vm.api.send("/date-unlocks", "POST", JSONObject().put("business", "veg").put("date", x.s("date")).put("reason", "Edit ${x.s("invoiceNo")}: $why".take(200))); vm.toast = "Asked the Super Admin"; done() }
    }
    revPay?.let { p -> ReasonDialog("Reverse ${p.s("no")}", "", "Why?", "Reverse", true, { revPay = null }) { why -> vm.api.send("/veg/payments/${p.s("id")}/reverse", "POST", JSONObject().put("reason", why)); revPay = null; reload() } }
}

@Composable
private fun LinePayDialog(vm: PosViewModel, i: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val lines = i.optJSONArray("lines").objs(); val open = lines.filter { it.s("paidBy").isBlank() }; val pick = remember { mutableStateMapOf<String, Boolean>() }
    var mode by remember { mutableStateOf("cash") }; var typed by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val reqId = remember { rid() }
    val amt = { l: JSONObject -> if (l.has("netPaise") && !l.isNull("netPaise")) l.optLong("netPaise") else lineAmount(l.optLong("qtyMilli"), l.optLong("ratePaise")) }
    val chosen = open.filter { pick[it.s("lineId")] == true }; val sum = chosen.sumOf { amt(it) }; val p = if (typed.isNotBlank()) toPaise(typed) ?: 0 else sum; val over = p > i.optLong("balancePaise")
    AlertDialog(onDismissRequest = onClose, title = { Text("Pay for vegetables · ${i.s("invoiceNo")}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Tick the vegetables the customer pays for now. The rest of the bill stays on credit. Bill still owes ${rupeesSign(i.optLong("balancePaise"))}", color = Muted)
        lines.forEach { l -> Row(Modifier.clickable(enabled = l.s("paidBy").isBlank()) { pick[l.s("lineId")] = pick[l.s("lineId")] != true; typed = "" }, verticalAlignment = Alignment.CenterVertically) {
            Checkbox(l.s("paidBy").isNotBlank() || pick[l.s("lineId")] == true, null, enabled = l.s("paidBy").isBlank())
            Text("${l.s("itemName")} · ${kgText(l.optLong("qtyMilli"))} kg · ${rupeesSign(amt(l))}" + if (l.s("paidBy").isNotBlank()) " · paid (${l.s("paidBy")})" else "") } }
        Num(tr("Amount (₹)"), if (typed.isNotBlank()) typed else if (sum > 0) rupeeField(sum) else "", Modifier.fillMaxWidth()) { typed = it }
        ModePicker(mode) { mode = it }; ErrorLine(err) } },
        confirmButton = { Button({ err = ""
            if (chosen.isEmpty()) { err = "Tick the vegetables paid now"; return@Button }; if (p <= 0 || over) { err = if (over) "That is more than the bill still owes (${rupeesSign(i.optLong("balancePaise"))})" else "Enter the amount"; return@Button }
            busy = true; vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/payments", "POST", JSONObject().put("kind", "in").put("partyId", i.s("customerId")).put("invoiceId", i.s("id")).put("lineIds", JSONArray(chosen.map { it.s("lineId") }))
                .put("amount", java.math.BigDecimal(p).movePointLeft(2).toPlainString()).put("mode", mode).put("date", nToday()).put("requestId", reqId)); vm.toast = "${r.s("no")} · ${rupeesSign(r.optLong("amountPaise"))}"; onDone() } catch (e: Exception) { err = e.message ?: ""; busy = false } } },
            enabled = !busy && chosen.isNotEmpty()) { Text("Receive ${rupeesSign(p)}") } }, dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

@Composable
private fun SplitBillDialog(vm: PosViewModel, i: JSONObject, onClose: () -> Unit, onMade: (String) -> Unit) {
    val lines = i.optJSONArray("lines").objs(); val pick = remember { mutableStateMapOf<String, Boolean>() }; var why by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    val n = lines.count { pick[it.s("lineId")] == true }
    AlertDialog(onDismissRequest = onClose, title = { Text("Split ${i.s("invoiceNo")}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Tick the vegetables that go to a new bill (same customer and date). The money received, the less amount and the trays stay on this bill."), color = Muted)
        lines.forEach { l -> Row(Modifier.clickable { pick[l.s("lineId")] = pick[l.s("lineId")] != true }, verticalAlignment = Alignment.CenterVertically) { Checkbox(pick[l.s("lineId")] == true, null); Text("${l.s("itemName")} · ${kgText(l.optLong("qtyMilli"))} kg") } }
        OutlinedTextField(why, { why = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reason")) }, keyboardOptions = NoSuggest); ErrorLine(err) } },
        confirmButton = { Button({ err = ""; if (n == 0) { err = "Tick the vegetables for the new bill"; return@Button }; if (n == lines.size) { err = "Leave at least one vegetable on this bill"; return@Button }
            vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/invoices/${i.s("id")}/split", "POST", JSONObject().put("lineIds", JSONArray(lines.filter { pick[it.s("lineId")] == true }.map { it.s("lineId") })).put("reason", why))
                vm.toast = "${r.optJSONObject("made")?.s("invoiceNo")} made · ${i.s("invoiceNo")} now ${rupeesSign(r.optJSONObject("kept")?.optLong("totalPaise") ?: 0)}"; onMade(r.optJSONObject("made")?.s("id").orEmpty()) } catch (e: Exception) { err = e.message ?: "" } } }) { Text("Make a new bill of $n row(s)") } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

@Composable
private fun BillDateDialog(vm: PosViewModel, i: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    var date by remember { mutableStateOf(i.s("date")) }; var why by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Change the date of ${i.s("invoiceNo")}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Now: ${dmyOf(i.s("date"))}. The stock, trays and the money received with the bill on its day move with it. Not after money received on a later day or a goods return, nor before the arrival came.", color = Muted)
        DayPicker("New bill date", date) { date = minOf(it, nToday()) }
        OutlinedTextField(why, { why = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Why is the date wrong?")) }, keyboardOptions = NoSuggest); ErrorLine(err) } },
        confirmButton = { Button({ if (date == i.s("date")) { err = "Choose another date"; return@Button }
            vm.viewModelScopeLaunch { try { vm.api.send("/veg/invoices/${i.s("id")}/date", "POST", JSONObject().put("date", date).put("reason", why)); vm.toast = "Bill date changed"; onDone() } catch (e: Exception) { err = e.message ?: "" } } }, enabled = why.isNotBlank()) { Text(tr("Change date")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

// ------------------------------------------------------------------ stock batch

@Composable
fun BatchPageScreen(vm: PosViewModel) {
    val id = vm.batchId
    val (d, err, reload) = rememberLoad(vm, id) { vm.api.get("/veg/batches/$id") }
    var move by remember { mutableStateOf(false) }; var waste by remember { mutableStateOf(false) }
    val MOVE = mapOf("opening" to "Opening stock", "purchase" to "Purchase (Patti)", "return_in" to "Returned into stock", "transfer_in" to "Transfer in", "adjust_in" to "Count: more", "dispatch" to "Dispatched (delivery)", "sale" to "Sold (invoice)",
        "return_out" to "Returned to vendor", "transfer_out" to "Transfer out", "wastage" to "Wastage", "adjust_out" to "Count: less")
    Frame(vm, d?.optJSONObject("batch")?.let { "${it.s("batchNo")} · ${it.s("itemName")}" } ?: tr("Loading…"), wide = 1400.dp) {
        ErrorLine(err)
        val b = d?.optJSONObject("batch") ?: run { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        OutlinedButton({ vm.error = ""; vm.screen = "stock" }) { Text("‹ " + tr("Stock")) }
        Head("${b.s("batchNo")} · ${b.s("itemName")}", "Bought ${dmyOf(b.s("date"))} · ${b.s("grade")} · ${b.s("location")} · cost ${rupeesSign(b.optLong("unitCostPaise"))}/kg") {
            if (b.s("pattiId").isNotBlank()) OutlinedButton({ vm.openPatti(b.s("pattiId")) }) { Text(tr("Open Patti")) }
            if (vm.can("veg")) { OutlinedButton({ waste = true }) { Text(tr("Wastage")) }; OutlinedButton({ move = true }) { Text(tr("Move")) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(tr("Came in"), kgText(b.optLong("inMilli")) + " kg", modifier = Modifier.weight(1f)); Stat(tr("In stock"), kgText(b.optLong("availableMilli")) + " kg", modifier = Modifier.weight(1f))
            Stat(tr("Value at cost"), rupeesSign(b.optLong("valuePaise")), modifier = Modifier.weight(1f))
            Stat(tr("Ledger check"), if (d.optBoolean("matches")) "Movements add up" else "Mismatch", tone = if (d.optBoolean("matches")) Good else Bad, modifier = Modifier.weight(1f))
        }
        Text(tr("Every movement"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
        DataGrid(listOf(TCol("date", "Date", "date"), TCol("type", "What", text = { (MOVE[it.s("type")] ?: it.s("type")) + (if (it.optBoolean("override")) " · below zero" else "") + if (it.s("reversedBy").isNotBlank()) " · undone" else "" }),
            TCol("ref", "Ref", text = { it.optJSONObject("ref")?.s("no").orEmpty() }), TCol("qtyMilli", "kg ±", "qty", text = { (if (it.optLong("qtyMilli") > 0) "+" else "") + kgText(it.optLong("qtyMilli")) }),
            TCol("runningMilli", "Stock after", "qty"), TCol("reason", "Note"), TCol("by", "By")), d.optJSONArray("moves").objs(), null, null)
        if (move) MoveDialog(vm, b, { move = false }) { move = false; reload() }
        if (waste) WastageDialog(vm, b, emptyList(), { waste = false }) { waste = false; reload() }
    }
}

@Composable
private fun MoveDialog(vm: PosViewModel, b: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val (s, _, _) = rememberLoad(vm) { vm.api.get("/veg/settings") }
    val to = s?.optJSONObject("settings")?.optJSONArray("locations")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { it != b.s("location") }
    var qty by remember { mutableStateOf(kgText(b.optLong("availableMilli")).replace(",", "")) }; var dest by remember(to) { mutableStateOf(to.firstOrNull().orEmpty()) }; var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Move to another location")) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("${b.s("batchNo")} · ${b.s("itemName")} · ${kgText(b.optLong("availableMilli"))} kg · ${b.s("location")}", color = Muted)
        if (s != null && to.isEmpty()) Text(tr("Add another location in Settings first."), color = Bad)
        else { Num(tr("kg"), qty, Modifier.fillMaxWidth()) { qty = it }; Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { to.forEach { l -> FilterChip(dest == l, { dest = l }, { Text(l) }) } } }
        ErrorLine(err) } },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/transfers", "POST", JSONObject().put("batchId", b.s("id")).put("qty", qty).put("toLocation", dest)); vm.toast = "Moved"; onDone() } catch (e: Exception) { err = e.message ?: "" } } }, enabled = to.isNotEmpty()) { Text(tr("Move")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

/** Opening stock (an approver): stock already in hand when the system started, at its cost. */
@Composable
fun OpeningStockDialog(vm: PosViewModel, onClose: () -> Unit, onDone: () -> Unit) {
    val (s, _, _) = rememberLoad(vm) { vm.api.get("/veg/settings") }
    val st = s?.optJSONObject("settings"); val grades = st?.optJSONArray("grades")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty(); val locs = st?.optJSONArray("locations")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
    var itemId by remember { mutableStateOf("") }; var qty by remember { mutableStateOf("") }; var rate by remember { mutableStateOf("") }; var grade by remember(grades) { mutableStateOf(grades.firstOrNull().orEmpty()) }; var loc by remember(locs) { mutableStateOf(locs.firstOrNull().orEmpty()) }
    var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Opening stock")) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Stock already in hand when you start using the system, at what it cost."), color = Muted)
        Picker(tr("Vegetable"), vm.items.firstOrNull { it.id == itemId }?.name.orEmpty(), vm.items, { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, code = { it.code }) { itemId = it.id }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Num(tr("kg"), qty, Modifier.weight(1f)) { qty = it }; Num(tr("Cost ₹/kg"), rate, Modifier.weight(1f)) { rate = it } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { grades.forEach { g -> FilterChip(grade == g, { grade = g }, { Text(g) }) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { locs.forEach { g -> FilterChip(loc == g, { loc = g }, { Text(g) }) } }
        ErrorLine(err) } },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/opening", "POST", JSONObject().put("itemId", itemId).put("qty", qty).put("rate", rate).put("grade", grade).put("location", loc).put("date", nToday())); vm.toast = "Opening stock entered"; onDone() } catch (e: Exception) { err = e.message ?: "" } } }, enabled = itemId.isNotBlank()) { Text(tr("Save")) } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

// ------------------------------------------------------------------ returns

@Composable
fun ReturnFormScreen(vm: PosViewModel) {
    var kind by remember { mutableStateOf("customer") }; var partyId by remember { mutableStateOf("") }; var invoice by remember { mutableStateOf<JSONObject?>(null) }
    var reason by remember { mutableStateOf("") }; var trays by remember { mutableStateOf("") }; val rows = remember { mutableStateMapOf<String, Triple<String, String, String>>() }   // kg, boxes, bags back
    val free = remember { mutableStateListOf(Triple("", "", "")) }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val (stock, _, _) = rememberLoad(vm) { vm.api.get("/veg/stock?all=1") }
    val yearAgo = nToday().let { (it.take(4).toInt() - 1).toString() + it.drop(4) }
    val (invs, _, _) = rememberLoad(vm, partyId, kind) { if (partyId.isNotBlank() && kind == "customer") vm.api.get("/veg/invoices?customerId=$partyId&from=$yearAgo") else JSONObject() }
    LaunchedEffect(Unit) { val inv = vm.returnFor; vm.returnFor = ""; if (inv.isNotBlank()) try { val i = vm.api.get("/veg/invoices/$inv"); kind = "customer"; partyId = i.s("customerId"); invoice = i } catch (_: Exception) {} }
    val batches = stock?.optJSONArray("batches").objs().filter { if (kind == "vendor") it.s("vendorId") == partyId && it.optLong("availableMilli") > 0 else true }
    Frame(vm, tr("Goods returned"), wide = 1300.dp) {
        OutlinedButton({ vm.error = ""; vm.screen = "returns" }) { Text("‹ " + tr("Returns")) }
        Head(tr("Goods returned"), if (kind == "customer") "Credited at the billed rate; inspected before anything goes back into stock." else "Sent back to the vendor out of a batch; taken off what we owe at the Patti rate.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("customer" to "From a customer", "vendor" to "To a vendor").forEach { (k, w) -> FilterChip(kind == k, { kind = k; partyId = ""; invoice = null }, { Text(tr(w)) }) } }
        val list = if (kind == "customer") vm.customers else vm.farmers
        Picker(tr(if (kind == "customer") "Customer" else "Farmer"), list.firstOrNull { it.id == partyId }?.label().orEmpty(), list, { it.label() }, Modifier.width(420.dp)) { partyId = it.id; invoice = null }
        if (kind == "customer" && partyId.isNotBlank() && invs != null) Picker(tr("Invoice"), invoice?.let { "${it.s("invoiceNo")} · ${dmyOf(it.s("date"))}" }.orEmpty(),
            listOf(JSONObject().put("id", "")) + invs.optJSONArray("invoices").objs().filter { it.s("status") == "posted" },
            { if (it.s("id").isBlank()) "No invoice (choose the batch below)" else "${it.s("invoiceNo")} · ${dmyOf(it.s("date"))} · ${it.s("items")} · ${rupeesSign(it.optLong("totalPaise"))}" }, Modifier.width(560.dp)) { x ->
            if (x.s("id").isBlank()) invoice = null else vm.viewModelScopeLaunch { try { invoice = vm.api.get("/veg/invoices/${x.s("id")}") } catch (e: Exception) { err = e.message ?: "" } } }
        val inv = invoice
        if (inv != null) InvoiceReturnLines(inv, rows)
        else { free.forEachIndexed { idx, (bid, q, r) -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Picker(tr("Batch…"), batches.firstOrNull { it.s("id") == bid }?.let { "${it.s("batchNo")} · ${it.s("itemName")} · ${kgText(it.optLong("availableMilli"))} kg" }.orEmpty(), batches,
                    { "${it.s("batchNo")} · ${it.s("itemName")} · ${kgText(it.optLong("availableMilli"))} kg · bought ${it.s("date")} · ${rupeesSign(it.optLong("unitCostPaise"))}/kg" }, Modifier.weight(2f)) { free[idx] = Triple(it.s("id"), q, r) }
                Num("kg", q, Modifier.weight(1f)) { free[idx] = Triple(bid, it, r) }; Num(if (kind == "vendor") "₹/kg (Patti rate)" else "Credit ₹/kg", r, Modifier.weight(1f)) { free[idx] = Triple(bid, q, it) }
                TextButton({ if (free.size > 1) free.removeAt(idx) }) { Text("✕") } } }
            TextButton({ free += Triple("", "", "") }) { Text("+ " + tr("Add row")) } }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(reason, { reason = it.take(200) }, Modifier.weight(2f), singleLine = true, label = { Text(tr("Why")) }, keyboardOptions = NoSuggest)
            Num(tr(if (kind == "customer") "Trays brought back" else "Trays sent back"), trays, Modifier.weight(1f), decimal = false) { trays = it }
        }
        ErrorLine(err)
        Button({ err = ""; busy = true
            val lines = JSONArray().also { a -> if (inv != null) inv.optJSONArray("lines").objs().filter { rows[it.s("lineId")]?.first.orEmpty().isNotBlank() }.forEach { l -> val x = rows[l.s("lineId")]!!
                    a.put(JSONObject().put("invoiceLineId", l.s("lineId")).put("itemId", l.s("itemId")).put("qty", x.first).put("boxes", x.second).put("bags", x.third)) }
                else free.filter { it.first.isNotBlank() && it.second.isNotBlank() }.forEach { (bid, q, r) -> a.put(JSONObject().put("batchId", bid).put("itemId", batches.firstOrNull { it.s("id") == bid }?.s("itemId")).put("qty", q).put("rate", r)) } }
            val body = JSONObject().put("kind", kind).put("partyId", partyId).put("lines", lines).put("reason", reason).put("trays", trays).also { if (inv != null) it.put("invoiceId", inv.s("id")) }
            vm.viewModelScopeLaunch { try { val r = vm.api.send("/veg/returns", "POST", body); vm.toast = "${r.s("no")} saved"; vm.openReturn(r.s("id")) } catch (e: Exception) { err = e.message ?: ""; busy = false } } },
            enabled = !busy && partyId.isNotBlank() && reason.trim().length >= 3, modifier = Modifier.height(54.dp)) { Text(tr("Save return"), fontSize = 18.sp) }
    }
}

@Composable
fun ReturnPageScreen(vm: PosViewModel) {
    val id = vm.returnId
    val (r, err, reload) = rememberLoad(vm, id) { vm.api.get("/veg/returns/$id") }
    var inspect by remember { mutableStateOf(false) }; var cancel by remember { mutableStateOf(false) }
    Frame(vm, r?.let { "Return ${it.s("no")}" } ?: tr("Loading…"), wide = 1300.dp) {
        ErrorLine(err)
        if (r == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        OutlinedButton({ vm.error = ""; vm.screen = "returns" }) { Text("‹ " + tr("Returns")) }
        Head("Return ${r.s("no")}", "${dmyOf(r.s("date"))} · ${r.optJSONObject("party")?.s("name").orEmpty()}" + (r.optJSONObject("invoice")?.let { " · " + it.s("invoiceNo") } ?: "") + (r.optJSONObject("patti")?.let { " · " + it.s("pattiNo") } ?: "") + " · ${r.s("reason")} · ${r.s("status")}") {
            if (r.optInt("pendingInspection") > 0 && (vm.can("veg") || vm.can("vegsell"))) Button({ inspect = true }) { Text(tr("Inspect")) }
            if (r.s("status") == "posted" && vm.can("vegapprove")) TextButton({ cancel = true }) { Text(tr("Cancel"), color = Bad) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(tr(if (r.s("kind") == "customer") "Credited to customer" else "Taken off what we owe"), rupeesSign(r.optLong("amountPaise")), modifier = Modifier.weight(1f)); Stat(tr("Trays"), "${r.optInt("trays")}", modifier = Modifier.weight(1f))
        }
        DataGrid(listOf(TCol("itemName", "Vegetable"), TCol("batchNo", "Batch"), TCol("packs", "Boxes / bags", text = { l -> listOfNotNull(l.optInt("boxes").takeIf { it > 0 }?.let { "$it box" }, l.optInt("bags").takeIf { it > 0 }?.let { "$it bag" }).joinToString(" · ") }),
            TCol("qtyMilli", "kg", "qty"), TCol("ratePaise", "Rate", "money"), TCol("amountPaise", "Amount", "money")) +
            if (r.s("kind") == "customer") listOf(TCol("inspected", "Inspection", text = { if (it.optBoolean("inspected")) "saleable ${kgText(it.optLong("saleableMilli"))} · damaged ${kgText(it.optLong("damagedMilli"))}\nIn the shop's own stock; the farmer is paid on Patti rate fixing (within two days of the bill: adjusted there; later: as billed, the company's loss)" + (if (it.optLong("damagedMilli") > 0) " · damaged: the shop's loss" else "") else "Pending" })) else emptyList(),
            r.optJSONArray("lines").objs(), null, null)
    }
    val x = r ?: return
    if (cancel) ReasonDialog("Cancel ${x.s("no")}", "", "Why?", "Cancel return", true, { cancel = false }) { why -> vm.api.send("/veg/returns/${x.s("id")}/cancel", "POST", JSONObject().put("reason", why)); cancel = false; reload() }
    if (inspect) { val todo = x.optJSONArray("lines").objs().filter { !it.optBoolean("inspected") }
        val v = remember { mutableStateMapOf<String, Pair<String, String>>().also { m -> todo.forEach { m[it.s("lineId")] = kgText(it.optLong("qtyMilli")).replace(",", "") to "" } } }; var e by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { inspect = false }, title = { Text("Inspect returned goods · ${x.s("no")}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("The goods go into the shop's own stock (sell them again from Invoices; for a cash sale choose CASH). Damaged is written off. The farmer is paid on Patti rate fixing: a return within two days of the bill is its own line there, with the Patti weight and an adjusted rate; after two days the farmer is paid as billed (the company's loss)."), color = Muted)
            todo.forEach { l -> val (s0, d0) = v[l.s("lineId")]!!; Text("${l.s("itemName")} · ${kgText(l.optLong("qtyMilli"))} kg", fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Num(tr("Saleable kg"), s0, Modifier.weight(1f)) { v[l.s("lineId")] = it to d0 }; Num(tr("Damaged kg"), d0, Modifier.weight(1f)) { v[l.s("lineId")] = s0 to it } } }
            ErrorLine(e) } },
            confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/returns/${x.s("id")}/inspect", "POST", JSONObject().put("lines", JSONArray().also { a -> todo.forEach { l -> val (s0, d0) = v[l.s("lineId")]!!; a.put(JSONObject().put("lineId", l.s("lineId")).put("saleable", s0).put("damaged", d0)) } }))
                vm.toast = "Inspected"; inspect = false; reload() } catch (ex: Exception) { e = ex.message ?: "" } } }) { Text(tr("Save inspection")) } },
            dismissButton = { TextButton({ inspect = false }) { Text(tr("Cancel")) } }) }
}

/** A bill's lines on Goods returned (the web's InvoiceReturnLines): what was billed (boxes / bags, kg, price per kg, amount) and what already came back, the boxes,
 *  bags and kg coming back now, and the credit worked out as it is typed (kg × the price billed per kg after the line's discount, as the server credits it). */
@Composable
private fun InvoiceReturnLines(inv: JSONObject, rows: MutableMap<String, Triple<String, String, String>>) {
    val lines = inv.optJSONArray("lines").objs()
    val net = { l: JSONObject -> if (l.has("netPaise") && !l.isNull("netPaise")) l.optLong("netPaise") else lineAmount(l.optLong("qtyMilli"), l.optLong("ratePaise")) }
    val billedRate = { l: JSONObject -> if (l.optLong("qtyMilli") > 0) Math.floorDiv(net(l) * 1000, l.optLong("qtyMilli")) else 0L }
    val back = { l: JSONObject -> inv.optJSONArray("returns").objs().filter { it.s("status") == "posted" }.flatMap { it.optJSONArray("lines").objs() }
        .filter { x -> x.s("invoiceLineId") == l.s("lineId") || (x.s("invoiceLineId").isBlank() && x.s("itemId") == l.s("itemId")) }.sumOf { it.optLong("qtyMilli") } }
    val credit = { l: JSONObject -> val q = rows[l.s("lineId")]?.first?.toDoubleOrNull() ?: 0.0; if (q > 0) Math.round(q * billedRate(l)) else 0L }
    val pack = { l: JSONObject -> listOfNotNull(l.optInt("boxes").takeIf { it > 0 }?.let { "$it box" }, l.optInt("bags").takeIf { it > 0 }?.let { "$it bag" }).joinToString(" · ") }
    @Composable fun C(t: String, w: Int, bold: Boolean = false, color: Color = Color.Black) = Text(t, Modifier.width(w.dp).padding(horizontal = 4.dp), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, color = color)
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp)) {
        Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 6.dp)) { C("Vegetable", 240, true); C("Billed", 180, true); C("Price / kg", 110, true); C("Amount", 110, true); C("Boxes back", 110, true); C("Bags back", 110, true); C("Kg back", 140, true); C("Credit", 110, true) }
        lines.forEach { l -> val b = back(l); val left = l.optLong("qtyMilli") - b; val r = rows[l.s("lineId")] ?: Triple("", "", ""); val counted = l.optBoolean("byBox")
            Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(240.dp).padding(horizontal = 4.dp)) { Text(l.s("itemName") + if (l.s("grade") == "Mudakku") " · Mudakku" else "", fontWeight = FontWeight.Bold)
                    if (l.s("vendor").isNotBlank()) Text(l.s("vendor"), fontSize = 13.sp, color = Muted)
                    if (b > 0) Text("already returned ${kgText(b)} kg · can return ${kgText(left)} kg", fontSize = 13.sp, color = Color(0xFFA1281B)) }
                C(listOf(pack(l), if (counted) "" else kgText(l.optLong("qtyMilli")) + " kg").filter { it.isNotBlank() }.joinToString(" · "), 180)
                C(if (counted) "" else rupeesSign(billedRate(l)), 110); C(rupeesSign(net(l)), 110)
                if (counted) Text("Sold by the box: return it on its Retail bill", Modifier.width(470.dp).padding(horizontal = 4.dp), color = Muted)
                else {
                    Box(Modifier.width(110.dp).padding(horizontal = 3.dp)) { if (left > 0) Num("boxes", r.second, Modifier.fillMaxWidth(), decimal = false) { rows[l.s("lineId")] = r.copy(second = it) } }
                    Box(Modifier.width(110.dp).padding(horizontal = 3.dp)) { if (left > 0) Num("bags", r.third, Modifier.fillMaxWidth(), decimal = false) { rows[l.s("lineId")] = r.copy(third = it) } }
                    Box(Modifier.width(140.dp).padding(horizontal = 3.dp)) { if (left > 0) Num("kg · max ${kgText(left)}", r.first, Modifier.fillMaxWidth()) { rows[l.s("lineId")] = r.copy(first = it) } }
                    C(if (credit(l) > 0) rupeesSign(credit(l)) else "", 110, true)
                }
            }
            HorizontalDivider(color = Color(0xFFE5ECE7)) }
        val totKg = lines.sumOf { rows[it.s("lineId")]?.first?.toDoubleOrNull() ?: 0.0 }; val totCredit = lines.sumOf { credit(it) }
        Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 6.dp)) { C("Total coming back", 860, true); C(if (totKg > 0) kgText(Math.round(totKg * 1000)) + " kg" else "", 140, true); C(rupeesSign(totCredit), 110, true) }
        Row(Modifier.padding(vertical = 6.dp)) { C("Bill ${inv.s("invoiceNo")}: ${rupeesSign(inv.optLong("totalPaise"))}" + (if (inv.optLong("returnsPaise") > 0) " − returned before ${rupeesSign(inv.optLong("returnsPaise"))}" else "") + " − this return ${rupeesSign(totCredit)} = bill after the return", 1000, true)
            C(rupeesSign(inv.optLong("totalPaise") - inv.optLong("returnsPaise") - totCredit), 110, true) }
    } }
}
