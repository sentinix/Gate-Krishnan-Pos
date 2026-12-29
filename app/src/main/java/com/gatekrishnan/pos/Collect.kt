package com.gatekrishnan.pos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.SnapshotStateMap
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
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

// ------------------------------------------------------------------ data (the web's Payments page: collect-plan, collect, day-collection, collect-summary)
/** lines: the invoice's vegetables, for a vegetable-wise less (₹ per kg) on Receive invoice-wise. */
data class PlanInvoice(val id: String, val no: String, val date: String, val totalPaise: Long, val balancePaise: Long, val lines: List<PlanLine> = emptyList())
data class PlanLine(val lineId: String, val itemName: String, val qtyMilli: Long, val ratePaise: Long)
data class CollectPlan(val customerName: String, val totalDuePaise: Long, val pastPaise: Long, val invoices: List<PlanInvoice>)
data class CollectResult(val totalPaise: Long, val nos: List<String>, val invoicesLeftPaise: Long, val pastLeftPaise: Long, val carriedPaise: Long, val lessPaise: Long = 0)
data class AccountLine(val date: String, val text: String, val amountPaise: Long)
data class AccountSummary(
    val name: String, val shopNo: String, val date: String, val openingPaise: Long, val bills: List<AccountLine>, val returns: List<AccountLine>, val earlier: List<AccountLine>,
    val outstandingPaise: Long, val receivedTodayPaise: Long, val deductionTodayPaise: Long, val pendingPaise: Long,
)

private val DeepGreen = Color(0xFF0F3D2A)
private val COLLECT_MODES = listOf("cash", "upi", "bank", "other")
private fun todayText() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun shift(d: String, by: Int): String {
    val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); val c = Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(Calendar.DAY_OF_MONTH, by) }; return f.format(c.time)
}
private fun show(d: String) = d.split("-").reversed().joinToString("/")

/** ◀ date ▶ : any day up to today. */
@Composable
private fun DateRow(date: String, onChange: (String) -> Unit) {
    val today = remember { todayText() }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedButton({ onChange(shift(date, -1)) }, Modifier.height(48.dp)) { Text("◀") }
        Text(show(date) + if (date == today) "  (today)" else "", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
        OutlinedButton({ onChange(shift(date, 1)) }, Modifier.height(48.dp), enabled = date < today) { Text("▶") }
        if (date != today) TextButton({ onChange(today) }) { Text("Today") }
    }
}

@Composable
private fun ModeChips(mode: String, onChange: (String) -> Unit) =
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { COLLECT_MODES.forEach { m -> FilterChip(mode == m, { onChange(m) }, { Text(m.uppercase()) }) } }

private fun amountOf(t: String): Long? = if (t.isBlank()) 0L else parsePaise(t.trim())

// ------------------------------------------------------------------ the screen: Receive money and Customer account
@Composable
fun PaymentScreen(vm: PosViewModel) {
    val tab = vm.paymentTab
    // three tabs (as the iMin app): Receive money, Customer account, and the day's receipts (Report)
    Frame(vm, "💰 Payment received", 980.dp) { snack ->
        LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            // Receive invoice-wise (the web's Collect sheet): what is received spread over the invoices, with a less ₹ per kg on each vegetable
            listOf(0 to "Receive money", 3 to "Receive invoice-wise", 1 to "Customer account", 2 to "Report").forEach { (i, t) -> FilterChip(tab == i, { vm.paymentTab = i }, { Text(t, fontSize = 16.sp) }) }
            Spacer(Modifier.weight(1f))
            // the customer's statement and the dues, on the web
            listOf("/veg/customer-statement", "/veg/dues").mapNotNull { pageOf(it) }.filter { vm.mayOpen(it) }.forEach { pg -> TextButton({ vm.openPage(pg) }) { Text(pageTitle(pg)) } }
        }
        when (tab) {
            0 -> ReceiveMoney(vm, snack)
            1 -> CustomerAccount(vm)
            3 -> InvoiceWise(vm, snack)
            else -> DayReceipts(vm, snack)
        }
    }
}

/** The payment receipt: main details only, without the list of pending invoices (that stays on the screen): the total outstanding, what was paid (and any deduction), then the balance left. */
private fun receiptLines(no: String, date: String, c: Party, mode: String, duePaise: Long, paidPaise: Long, deductionPaise: Long): List<RLine> = buildList {
    add(RLine.Row("Receipt", no.ifBlank { "—" }, true)); add(RLine.Row("Date", show(date))); add(RLine.Row("Customer", c.label())); if (paidPaise > 0) add(RLine.Row("Mode", mode.uppercase()))
    add(RLine.Rule); add(RLine.Row("TOTAL OUTSTANDING", rupees(duePaise), true))
    add(RLine.Row("Paid amount", rupees(paidPaise), true))
    if (deductionPaise > 0) add(RLine.Row("Deduction (no money)", rupees(deductionPaise), true))
    add(RLine.Rule); add(RLine.Row("REMAINING BALANCE", rupees(duePaise - paidPaise - deductionPaise), true))
}

// ------------------------------------------------------------------ 1. Receive money (one customer, the amount starts as the whole amount owed; a deduction can be taken off too)
@Composable
private fun ReceiveMoney(vm: PosViewModel, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var customer by remember { mutableStateOf<Party?>(null) }
    var due by remember { mutableStateOf(0L) }
    var plan by remember { mutableStateOf<CollectPlan?>(null) }
    var amount by remember { mutableStateOf("") }
    var ded by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("cash") }
    var date by remember { mutableStateOf(todayText()) }
    var ref by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var requestId by remember { mutableStateOf(Api.newRequestId()) }
    Picker("Customer", customer?.label().orEmpty(), vm.customers, { it.label() }) { c ->
        customer = c; due = c.duePaise ?: 0L; amount = ""; ded = ""; plan = null; err = ""   // the amount is typed by hand: never filled in by itself (Full due fills it on a tap)
        // another customer chosen meanwhile: this answer is not theirs (it would fill in someone else's due as the amount)
        scope.launch {
            try { val x = vm.api.customerDue(c.id); if (customer?.id == c.id) due = x } catch (_: Exception) {}
            try { val x = vm.api.collectPlan(c.id); if (customer?.id == c.id) plan = x } catch (_: Exception) {}
        }
    }
    val p = parsePaise(amount) ?: 0L; val d = if (vm.mayDeductOn(date)) parsePaise(ded) ?: 0L else 0L
    if (customer != null) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            plan?.let { pl ->
                Text("PENDING INVOICES", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.Gray)
                if (pl.pastPaise > 0) Fig2("Past balance", rupees(pl.pastPaise))
                pl.invoices.forEach { Fig2(listOf(it.no, if (it.date.isNotBlank()) show(it.date) else "").filter { s -> s.isNotBlank() }.joinToString(" · "), rupees(it.balancePaise)) }
                if (pl.pastPaise <= 0 && pl.invoices.isEmpty()) Text("No pending invoices", color = Color.Gray)
                HorizontalDivider(Modifier.padding(vertical = 4.dp))
            }
            Fig2("TOTAL OUTSTANDING", rupeesSign(due), true)
            Fig2("Paid amount", rupeesSign(p))
            if (d > 0) Fig2("Deduction (no money)", rupeesSign(d))
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Fig2("REMAINING BALANCE", rupeesSign(due - p - d), true, if (due - p - d > 0) Color(0xFFC62828) else DeepGreen)
        }
    }
    DateRow(date) { date = it }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Num("Amount received", amount, Modifier.weight(1f)) { amount = it }
        // as the web (mayDeductOn): the Super Admin and the Vegetable Head any day; the Vegetable Admin / Manager on the day itself only; nobody else
        if (vm.mayDeductOn(date)) Num("Deduction ₹ (optional)", ded, Modifier.weight(1f)) { ded = it }
        if (due > 0) TextButton({ amount = rateField(maxOf(0L, due - d)) }) { Text("Full due") }
    }
    ModeChips(mode) { mode = it }
    if (mode != "cash") OutlinedTextField(ref, { ref = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Reference (UPI / cheque no.)") })
    OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Note (optional)") })
    ErrorLine(err)
    fun save(print: Boolean) {
        err = when {
            customer == null -> "Choose the customer"
            p <= 0 && d <= 0 -> "Enter the amount or the deduction"
            d > 0 && p + d > maxOf(0L, due) -> "Received + deduction is more than what is owed"
            else -> ""
        }
        if (err.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                val c = customer!!
                // with a deduction: one save of both, as the web's Receive money does (the deduction is not money)
                val no = if (d > 0) vm.api.receiveWithDeduction(c.id, date, p, d, mode, ref, note, requestId) else vm.api.receivePayment(c.id, date, p, mode, ref, requestId, note)
                var msg = listOfNotNull(if (p > 0) "Receipt $no · ${rupeesSign(p)}" else null, if (d > 0) "${rupeesSign(d)} deducted" else null).joinToString(" · ")
                if (print) vm.printer.printDoc("PAYMENT RECEIPT", receiptLines(no, date, c, mode, due, p, d), vm.paperPx, tall = true, logo = true)?.let { msg += " (not printed: $it)" }
                launch { snack.say(msg) }
                customer = null; due = 0; plan = null; amount = ""; ded = ""; ref = ""; note = ""; mode = "cash"; date = todayText()
                requestId = Api.newRequestId()
                vm.refresh()
            } catch (e: Exception) { err = e.message ?: "Could not save" }
            busy = false
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BigButton("Save", !busy) { save(false) }
        BigButton(if (busy) "Saving…" else "Save & Print", !busy) { save(true) }
    }
}

@Composable
private fun Fig2(label: String, value: String, bold: Boolean = false, color: Color = Color.Unspecified) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp), fontSize = 17.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
        Text(value, fontSize = if (bold) 20.sp else 17.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold, color = color, maxLines = 1, softWrap = false)
    }

// ------------------------------------------------------------------ 2. Receive invoice-wise: spread what is received over the past balance and the invoices
@Composable
private fun InvoiceWise(vm: PosViewModel, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var customer by remember { mutableStateOf<Party?>(null) }
    var plan by remember { mutableStateOf<CollectPlan?>(null) }
    val amounts = remember { mutableStateMapOf<String, String>() }          // "past" or an invoice id -> rupee text
    val less = remember { mutableStateMapOf<String, String>() }             // "invoiceId|lineId" -> less ₹ per kg (the vegetable-wise less)
    var spread by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf("cash") }
    var date by remember { mutableStateOf(todayText()) }
    var ref by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<CollectResult?>(null) }
    var requestId by remember { mutableStateOf(Api.newRequestId()) }
    fun load(c: Party) { plan = null; amounts.clear(); less.clear(); err = ""; result = null; scope.launch { try { plan = vm.api.collectPlan(c.id) } catch (e: Exception) { err = e.message ?: "Could not load" } } }
    Picker("Customer", customer?.label().orEmpty(), vm.customers, { it.label() }) { customer = it; load(it) }
    val p = plan
    // the vegetable-wise less: ₹ per kg off each vegetable of an invoice, kg × ₹ per kg (to the paisa); taken off what the invoice owes with no money (on the day itself)
    val mayLess = vm.mayDeductOn(date)
    fun lineLess(i: PlanInvoice, l: PlanLine) = if (!mayLess) 0L else Math.round(l.qtyMilli * (toPaise(less["${i.id}|${l.lineId}"].orEmpty()) ?: 0L) / 1000.0)
    fun lessOf(i: PlanInvoice) = i.lines.sumOf { lineLess(i, it) }
    fun owesAfter(i: PlanInvoice) = i.balancePaise - lessOf(i)
    if (p != null) {
        Text("Owes in all ${rupeesSign(p.totalDuePaise)}", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Num("Amount received (₹): spread it", spread, Modifier.weight(1f)) { spread = it }
            OutlinedButton({
                // the past balance first, then the oldest invoice first, never more than each owes
                var left = parsePaise(spread) ?: 0L; amounts.clear(); err = ""
                if (p.pastPaise > 0 && left > 0) { val k = minOf(left, p.pastPaise); amounts["past"] = rateField(k); left -= k }
                for (inv in p.invoices) { if (left <= 0) break; val k = minOf(left, maxOf(0L, owesAfter(inv))); amounts[inv.id] = rateField(k); left -= k }
                if (left > 0) err = "${rupeesSign(left)} is more than what is owed"
            }, Modifier.height(56.dp), enabled = (parsePaise(spread) ?: 0L) > 0) { Text("Fill: past balance, then oldest invoice first", fontSize = 15.sp) }
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text("Invoice", Modifier.weight(1.4f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp)
                    Text("Total", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.End)
                    Text("Owes", Modifier.weight(0.8f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.End)
                    Text("Pay now (₹)", Modifier.weight(1.1f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.End)
                }
                @Composable fun line(key: String, title: String, total: Long?, owes: Long) =
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(title, Modifier.weight(1.4f), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(total?.let { rupees(it) } ?: "", Modifier.weight(0.8f), textAlign = TextAlign.End, fontSize = 17.sp)
                        Text(rupees(owes), Modifier.weight(0.8f), textAlign = TextAlign.End, fontSize = 17.sp, color = Color(0xFFC62828))
                        Num("₹", amounts[key].orEmpty(), Modifier.weight(1.1f).padding(start = 8.dp)) { amounts[key] = it }
                    }
                if (p.pastPaise > 0) line("past", "Past balance", null, p.pastPaise)
                p.invoices.forEach { inv -> line(inv.id, listOf(inv.no, if (inv.date.isNotBlank()) show(inv.date) else "").filter { s -> s.isNotBlank() }.joinToString(" · "), inv.totalPaise, inv.balancePaise)
                    val paid = parsePaise(amounts[inv.id].orEmpty()) ?: 0L
                    if (paid > 0 && paid + lessOf(inv) < inv.balancePaise) Text("${rupeesSign(inv.balancePaise - paid - lessOf(inv))} → past balance", color = Color.Gray, fontSize = 14.sp)
                    if (mayLess && inv.lines.isNotEmpty()) Column(Modifier.padding(start = 18.dp).background(Color(0xFFF7FAF8)).padding(6.dp)) {
                        inv.lines.forEach { l -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(l.itemName, Modifier.width(220.dp), fontSize = 15.sp); Text("${kgText(l.qtyMilli)} kg @ ${rupeesSign(l.ratePaise)}", Modifier.width(200.dp), fontSize = 15.sp, color = Color.Gray)
                            Num("Less ₹/kg", less["${inv.id}|${l.lineId}"].orEmpty(), Modifier.width(150.dp)) { less["${inv.id}|${l.lineId}"] = it }
                            if (lineLess(inv, l) > 0) Text("− ${rupeesSign(lineLess(inv, l))}", color = Color(0xFFC62828), fontWeight = FontWeight.Bold) } }
                        if (lessOf(inv) > 0) Text("Less on ${inv.no}: − ${rupeesSign(lessOf(inv))} · owes after less ${rupeesSign(maxOf(0L, owesAfter(inv)))}", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    } }
                if (!mayLess && p.invoices.any { it.lines.isNotEmpty() } && vm.can("vegapprove")) Text("A less per vegetable is entered on the day itself only (today): set the date to today, or ask the Super Admin or the Vegetable Head.", color = Color.Gray, fontSize = 14.sp)
                if (p.invoices.isEmpty() && p.pastPaise <= 0) Text("Nothing is owed.", color = Color.Gray)
            }
        }
        val total = amounts.values.sumOf { parsePaise(it) ?: 0L }
        DateRow(date) { date = it }
        ModeChips(mode) { mode = it }
        if (mode != "cash") OutlinedTextField(ref, { ref = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Reference (UPI / cheque no.)") })
        OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Note (optional)") })
        val lessTotal = p.invoices.sumOf { lessOf(it) }
        Text("Total ${rupeesSign(total)}" + if (lessTotal > 0) " · Less ${rupeesSign(lessTotal)}" else "", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
        ErrorLine(err)
        fun save(print: Boolean) {
            if (total <= 0 && lessTotal <= 0) { err = "Enter what is paid (or a less) on at least one invoice or the past balance"; return }
            p.invoices.firstOrNull { (parsePaise(amounts[it.id].orEmpty()) ?: 0L) + lessOf(it) > it.balancePaise }?.let { bad -> err = "${bad.no} owes only ${rupeesSign(bad.balancePaise)} (paid and less together)"; return }
            if (amounts.values.any { it.isNotBlank() && parsePaise(it) == null }) { err = "Pay now: enter an amount"; return }
            busy = true; err = ""
            scope.launch {
                try {
                    val c = customer!!
                    val r = vm.api.collect(c.id, date, mode, ref, note, requestId, amounts["past"].orEmpty(), p.invoices.filter { !amounts[it.id].isNullOrBlank() || lessOf(it) > 0 }.map { it.id to amounts[it.id].orEmpty() },
                        p.invoices.associate { inv -> inv.id to inv.lines.filter { lineLess(inv, it) > 0 }.map { it.lineId to less["${inv.id}|${it.lineId}"].orEmpty() } }.filterValues { it.isNotEmpty() })
                    result = r; requestId = Api.newRequestId()
                    var msg = "${rupeesSign(r.totalPaise)}" + (if (r.lessPaise > 0) " · less ${rupeesSign(r.lessPaise)}" else "") + " · ${r.nos.joinToString(", ")}"
                    if (print) vm.printer.printDoc("PAYMENT RECEIPT", receiptLines(r.nos.joinToString(", "), date, c, mode, p.totalDuePaise, r.totalPaise, 0L), vm.paperPx)?.let { e -> msg += " (not printed: $e)" }
                    launch { snack.say(msg) }
                    vm.refresh()
                } catch (e: Exception) { err = e.message ?: "Could not save" }
                busy = false
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BigButton("Save", !busy && result == null) { save(false) }
            BigButton(if (busy) "Saving…" else "Save & Print", !busy && result == null) { save(true) }
        }
        result?.let { r ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFD9F2E1))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Received ${rupeesSign(r.totalPaise)}" + (if (r.lessPaise > 0) " · less ${rupeesSign(r.lessPaise)}" else "") + " · ${customer?.name.orEmpty()}", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(r.nos.joinToString(", "), color = Color.Gray)
                    Text("Still owing on invoices: ${rupeesSign(r.invoicesLeftPaise)} · Past balance now: ${rupeesSign(r.pastLeftPaise)}", fontSize = 16.sp)
                    if (r.carriedPaise > 0) Text("${rupeesSign(r.carriedPaise)} left on invoices paid in part was carried into the past balance.", fontSize = 15.sp, color = Color.Gray)
                    OutlinedButton({ customer = null; plan = null; amounts.clear(); less.clear(); spread = ""; ref = ""; note = ""; result = null; mode = "cash"; date = todayText() }) { Text("New receipt") }
                }
            }
        }
    }
    if (p == null) ErrorLine(err)
}

// ------------------------------------------------------------------ 3. Day collection: what each customer paid, and any deduction, in one sheet
@Composable
private fun DayCollection(vm: PosViewModel, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(todayText()) }
    var mode by remember { mutableStateOf("cash") }
    var ref by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    val paid = remember { mutableStateMapOf<String, String>() }              // partyId -> collected now (rupee text)
    val ded = remember { mutableStateMapOf<String, String>() }               // partyId -> deduction (rupee text)
    var paidToday by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var requestId by remember { mutableStateOf(Api.newRequestId()) }
    LaunchedEffect(date, vm.customers) { paidToday = try { vm.api.paidOn(date) } catch (_: Exception) { emptyMap() } }
    DateRow(date) { date = it }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        ModeChips(mode) { mode = it }
        OutlinedTextField(ref, { ref = it }, Modifier.weight(1f), singleLine = true, label = { Text("Reference") })
        OutlinedTextField(search, { search = it }, Modifier.weight(1f), singleLine = true, label = { Text("Search") }, placeholder = { Text("Name or phone") })
    }
    val keys = (paid.keys + ded.keys).filter { !paid[it].isNullOrBlank() || !ded[it].isNullOrBlank() }
    val byId = vm.customers.associateBy { it.id }
    fun bad(id: String): Boolean {
        val a = amountOf(paid[id].orEmpty()); val d = amountOf(ded[id].orEmpty())
        return a == null || d == null || a + d > maxOf(0L, byId[id]?.duePaise ?: 0L)
    }
    val totalCollected = keys.sumOf { amountOf(paid[it].orEmpty()) ?: 0L }; val totalDed = keys.sumOf { amountOf(ded[it].orEmpty()) ?: 0L }
    val q = search.trim().lowercase()
    val shown = vm.customers.filter { it.startsWithQuery(q) || !paid[it.id].isNullOrBlank() || !ded[it.id].isNullOrBlank() }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Text("Customer", Modifier.weight(2.2f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp)
                Text("Owes", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.End)
                Text("Paid this day", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.End)
                Text("Collected now ₹", Modifier.weight(1.3f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.Center)
                Text("Deduction ₹", Modifier.weight(1.3f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.Center)
                Text("Left to pay", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = TextAlign.End)
            }
            HorizontalDivider()
            shown.forEach { c ->
                val a = amountOf(paid[c.id].orEmpty()) ?: 0L; val d = amountOf(ded[c.id].orEmpty()) ?: 0L
                val dueP = maxOf(0L, c.duePaise ?: 0L); val isBad = !paid[c.id].isNullOrBlank() && bad(c.id) || !ded[c.id].isNullOrBlank() && bad(c.id)
                Row(Modifier.fillMaxWidth().background(if (isBad) Color(0xFFFFE0DD) else Color.Transparent), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.name, Modifier.weight(2.2f), fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(rupees(dueP), Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 17.sp, color = if (dueP > 0) Color(0xFFC62828) else Color.Unspecified)
                    Text(rupees(paidToday[c.id] ?: 0L), Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 17.sp)
                    Num("₹", paid[c.id].orEmpty(), Modifier.weight(1.3f).padding(horizontal = 4.dp)) { paid[c.id] = it }
                    Num("₹", ded[c.id].orEmpty(), Modifier.weight(1.3f).padding(horizontal = 4.dp)) { ded[c.id] = it }
                    Text(rupees(maxOf(0L, dueP - a - d)), Modifier.weight(1f), textAlign = TextAlign.End, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (shown.size > 60) Text("Showing 60 of ${shown.size}: type in Search to narrow.", color = Color.Gray, fontSize = 15.sp)
            if (shown.isEmpty()) Text("No customers found.", color = Color.Gray)
        }
    }
    ErrorLine(err)
    fun save(print: Boolean) {
        if (keys.isEmpty()) { err = "Enter what at least one customer paid"; return }
        val wrong = keys.filter { bad(it) }
        if (wrong.isNotEmpty()) { err = "Check ${wrong.joinToString(", ") { byId[it]?.name.orEmpty() }}: more than they owe (collected and deduction together), or not an amount"; return }
        busy = true; err = ""
        scope.launch {
            try {
                val rows = keys.map { Triple(it, paid[it].orEmpty(), ded[it].orEmpty()) }
                val (tot, dd) = vm.api.dayCollection(date, mode, ref, requestId, rows)
                var msg = "${rupeesSign(tot)} collected on ${show(date)}" + if (dd > 0) " · ${rupeesSign(dd)} deducted" else ""
                if (print) vm.printReport("COLLECTION REPORT", buildList {
                    add(RLine.Row("Date", show(date), true)); add(RLine.Row("Mode", mode.uppercase())); add(RLine.Rule)
                    rows.forEachIndexed { i, (id, a, d) -> add(RLine.Row(byId[id]?.name.orEmpty(), rupees(amountOf(a) ?: 0L), sl = i + 1)); if ((amountOf(d) ?: 0L) > 0) add(RLine.Row("   Deduction", rupees(amountOf(d) ?: 0L))) }
                    add(RLine.Rule); add(RLine.Row("Collections", rupees(tot), true)); if (dd > 0) add(RLine.Row("Deduction", rupees(dd), true))
                })
                launch { snack.say(msg) }
                paid.clear(); ded.clear(); ref = ""; requestId = Api.newRequestId(); vm.refresh()
            } catch (e: Exception) { err = e.message ?: "Could not save" }
            busy = false
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        BigButton(if (busy) "Saving…" else "Save collection (${rupeesSign(totalCollected)}${if (totalDed > 0) " + ${rupeesSign(totalDed)} deduction" else ""})", !busy && keys.isNotEmpty() && keys.none { bad(it) }) { save(false) }
        BigButton("🖨  Save & Print", !busy && keys.isNotEmpty() && keys.none { bad(it) }) { save(true) }
    }
    Text("Both come off what they owe; the money shows as Cash Received on that day's bill, the deduction as a Deduction line (it is not counted as money received).", fontSize = 14.sp, color = Color.Gray)
}

// ------------------------------------------------------------------ 4. Customer account: opening balance, bills, collections, what is pending
@Composable
private fun CustomerAccount(vm: PosViewModel) {
    val scope = rememberCoroutineScope()
    var customer by remember { mutableStateOf<Party?>(null) }
    var date by remember { mutableStateOf(todayText()) }
    var acc by remember { mutableStateOf<AccountSummary?>(null) }
    var err by remember { mutableStateOf("") }
    fun load() { val c = customer ?: return; val d = date; acc = null; err = ""
        scope.launch { try { val x = vm.api.accountOn(c.id, d); if (customer?.id == c.id && date == d) acc = x } catch (e: Exception) { if (customer?.id == c.id && date == d) err = e.message ?: "Could not load" } } }
    Picker("Customer", customer?.label().orEmpty(), vm.customers, { it.label() }) { customer = it; load() }
    DateRow(date) { date = it; load() }
    ErrorLine(err)
    val a = acc
    if (a != null) {
        val lines = buildList<RLine> {
            add(RLine.Row("Opening balance", rupees(a.openingPaise), true))
            add(RLine.Head("BILLS AFTER THE OPENING BALANCE, UP TO TODAY"))
            (a.bills + a.returns).forEachIndexed { i, it -> add(RLine.Row("${show(it.date)} ${it.text}", rupees(it.amountPaise), sl = i + 1)) }
            add(RLine.Head("COLLECTED ON EARLIER DAYS"))
            if (a.earlier.isEmpty()) add(RLine.Note("Nothing collected before today")) else a.earlier.forEachIndexed { i, it -> add(RLine.Row("${show(it.date)} ${it.text}", rupees(it.amountPaise), sl = i + 1)) }
            add(RLine.Rule); add(RLine.Row("TOTAL OUTSTANDING (before today's collection)", rupees(a.outstandingPaise), true))
            add(RLine.Row("Collected today", rupees(a.receivedTodayPaise))); add(RLine.Row("Deduction today", rupees(a.deductionTodayPaise)))
            add(RLine.Rule); add(RLine.Row("PENDING BALANCE", rupees(a.pendingPaise), true))
        }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(a.name + " · " + show(a.date), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
                    OutlinedButton({ vm.printReport("CUSTOMER ACCOUNT", listOf(RLine.Row("Customer", a.name, true), RLine.Row("Date", show(a.date), true), RLine.Rule) + lines) }, Modifier.height(48.dp)) { Text("🖨 Print") }
                }
                lines.forEach { l ->
                    when (l) {
                        is RLine.Head -> Text(l.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.Gray, modifier = Modifier.padding(top = 8.dp))
                        is RLine.Row -> Row(Modifier.fillMaxWidth()) {
                            if (l.sl > 0 || l.item.isNotBlank()) Text(if (l.sl > 0) "${l.sl}." else l.item, Modifier.width(48.dp), fontSize = 16.sp, color = Color.Gray)
                            Text(l.left, Modifier.weight(1f), fontSize = 16.sp, fontWeight = if (l.bold) FontWeight.Bold else FontWeight.Normal)
                            Text(l.right, fontSize = 16.sp, fontWeight = if (l.bold) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.End)
                        }
                        is RLine.Note -> Text(l.text, fontSize = 15.sp, color = Color.Gray)
                        RLine.Rule -> HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ 3. Report: the day's receipts, CASH BILL and day collection apart (as the iMin app and the web)
@Composable
private fun DayReceipts(vm: PosViewModel, snack: SnackbarHostState) {
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(todayText()) }
    var who by remember { mutableStateOf("") }   // collected by (as the web's "Collected by"): "" everyone
    var payMode by remember { mutableStateOf("") }   // the web's Mode filter: "" all modes, cash, upi, bank, other or deduction
    var rows by remember { mutableStateOf<List<PayRow>?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var acting by remember { mutableStateOf<PayRow?>(null) }
    LaunchedEffect(date, tick, vm.refreshTick) { rows = null; rows = try { vm.api.receiptsOn(date).also { err = "" } } catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() } }
    val me = (vm.rights?.username ?: vm.username).lowercase()
    val users = rows.orEmpty().map { it.by }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }
    val all = rows.orEmpty().filter { it.status != "reversed" && (who.isBlank() || it.by == who) && (payMode.isBlank() || it.mode == payMode) }
    // the first and last time the chosen one keyed in a payment (India time on the phone), as the web shows with who collected
    val span = all.map { localStamp(it.createdAt).takeLast(5) }.filter { it.contains(':') }.sorted().let { t -> if (t.isEmpty()) "" else if (t.first() == t.last()) t.first() else "${t.first()} – ${t.last()}" }
    val list = all.filter { it.mode != "deduction" }; val ded = all.filter { it.mode == "deduction" }
    val cash = list.filter { it.cashBill }; val coll = list.filter { !it.cashBill }
    fun sum(l: List<PayRow>) = l.sumOf { it.amountPaise }
    fun part(head: String, l: List<PayRow>): List<RLine> = buildList {
        add(RLine.Head(head)); if (l.isEmpty()) add(RLine.Note("None"))
        l.forEachIndexed { k, p ->
            add(RLine.Row("${p.no} · ${p.party}", rupees(p.amountPaise), sl = k + 1))
            add(RLine.Row("   " + p.mode.uppercase() + (if (p.invoiceNo.isNotBlank()) " · ${p.invoiceNo}" else "") + (if (p.by.isNotBlank()) " · ${p.by}" else ""), ""))
        }
        if (l.isNotEmpty()) { add(RLine.Rule); l.groupBy { it.mode }.forEach { (m, ps) -> add(RLine.Row(m.uppercase(), rupees(sum(ps)))) }; add(RLine.Row("${l.size} receipt${if (l.size == 1) "" else "s"}", rupees(sum(l)), true)) }
    }
    fun report(): List<RLine> = buildList {
        add(RLine.Row("Date", show(date), true)); if (payMode.isNotBlank()) add(RLine.Row("Mode", payMode.uppercase(), true)); if (who.isNotBlank()) { add(RLine.Row("Collected by", who, true)); if (span.isNotBlank()) add(RLine.Row("Time", span)) }; add(RLine.Rule)
        add(RLine.Row("Day collection", rupees(sum(coll)), true)); add(RLine.Row("CASH BILL", rupees(sum(cash)), true)); add(RLine.Row("Total received", rupees(sum(coll) + sum(cash)), true))
        if (ded.isNotEmpty()) add(RLine.Row("Deduction (no money)", rupees(sum(ded))))
        addAll(part("DAY COLLECTION", coll)); addAll(part("CASH BILL", cash))
    }
    /** As the web: the approver, the one who took it (entered today), or a 'day's entries' login for today's. */
    fun mayChange(p: PayRow) = vm.can("vegapprove") || (p.by.lowercase() == me && p.createdAt.take(10) >= todayText()) || (vm.can("vegdayedit") && p.date == todayText())
    DateRow(date) { date = it }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Collected by", color = Color.Gray)
        Row(Modifier.weight(3f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilterChip(who.isBlank(), { who = "" }, { Text("Everyone") })
            (users + listOfNotNull(who.takeIf { it.isNotBlank() && it !in users })).forEach { u -> FilterChip(who == u, { who = u }, { Text(u + if (u.lowercase() == me) " (me)" else "") }) }
        }
        Spacer(Modifier.weight(1f))
        val empty = rows == null || (list.isEmpty() && ded.isEmpty())
        OutlinedButton({ vm.viewDoc("PAYMENT REPORT", report(), tall = true, logo = true) }, Modifier.height(50.dp), enabled = !empty) { Text("👁 View") }
        BigButton("🖨  Print payment report", !empty) { vm.toast = vm.printer.printDoc("PAYMENT REPORT", report(), vm.paperPx, tall = true, logo = true) ?: "Payment report printed" }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Mode", color = Color.Gray); FilterChip(payMode.isBlank(), { payMode = "" }, { Text("All modes") })
        listOf("cash", "upi", "bank", "other", "deduction").forEach { m -> FilterChip(payMode == m, { payMode = m }, { Text(if (m == "upi") "UPI / GPAY" else m.uppercase()) }) }
    }
    if (payMode.isNotBlank()) Text("${payMode.uppercase()} only · ${all.size} entries · " + (if (payMode == "deduction") "deductions ₹${rupees(sum(ded))}" else "received ₹${rupees(sum(list))}"), fontWeight = FontWeight.SemiBold, color = DeepGreen)
    // the one chosen: when they collected, and what they received by mode (as the web)
    if (who.isNotBlank()) Text("$who" + (if (span.isNotBlank()) " · $span" else "") + " · ${list.size} entries · received ₹${rupees(sum(list))}" +
        list.groupBy { it.mode }.entries.joinToString(" · ", " (", ")") { (m, ps) -> "${m.uppercase()} ₹${rupees(sum(ps))}" }.takeIf { list.isNotEmpty() }.orEmpty(), fontWeight = FontWeight.SemiBold, color = DeepGreen)
    ErrorLine(err)
    @Composable fun section(head: String, l: List<PayRow>) = Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column {
            Row(Modifier.fillMaxWidth().background(Color(0xFFDCEFE2)).padding(horizontal = 12.dp, vertical = 8.dp)) {
                Text("$head · ${l.size}", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = DeepGreen); Text("₹${rupees(sum(l))}", fontWeight = FontWeight.Bold, color = DeepGreen)
            }
            if (l.isEmpty()) Text("None", Modifier.padding(12.dp), color = Color.Gray)
            l.forEachIndexed { k, p ->
                Row(Modifier.fillMaxWidth().clickable(enabled = mayChange(p)) { acting = p }.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${k + 1}", Modifier.width(34.dp), color = Color.Gray)
                    Column(Modifier.weight(1f)) {
                        Text("${p.no} · ${p.party}", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        Text(p.mode.uppercase() + (if (p.invoiceNo.isNotBlank()) " · ${p.invoiceNo}" else "") + " · ${p.by}", fontSize = 14.sp, color = Color.Gray)
                    }
                    Text("₹${rupees(p.amountPaise)}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    if (mayChange(p)) Text("  ✏", color = Color(0xFF1B6B45))
                }
                HorizontalDivider()
            }
        }
    }
    when {
        rows == null -> Text("Loading…", color = Color.Gray)
        list.isEmpty() && ded.isEmpty() -> Text("No receipts on this day.", color = Color.Gray)
        else -> {
            section("Day collection", coll); section("CASH BILL", cash)
            Fig2("Total received", rupeesSign(sum(list)), true)
            if (ded.isNotEmpty()) Fig2("Deduction (no money)", rupeesSign(sum(ded)))
        }
    }
    acting?.let { p -> ReceiptChange(vm, p, { acting = null }) { m -> acting = null; tick++; scope.launch { snack.say(m) } } }
}

/** Change (money received, not against a bill) or delete (reverse) one receipt, with the reason. */
@Composable
private fun ReceiptChange(vm: PosViewModel, p: PayRow, onClose: () -> Unit, onDone: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(!p.editable) }
    var amount by remember { mutableStateOf(rateField(p.amountPaise)) }; var date by remember { mutableStateOf(p.date.ifBlank { todayText() }) }
    var mode by remember { mutableStateOf(p.mode.ifBlank { "cash" }) }; var ref by remember { mutableStateOf(p.reference) }; var note by remember { mutableStateOf(p.note) }
    var why by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onClose() },
        title = { Text(if (deleting) "Delete ${p.no}" else "Change payment ${p.no}") },
        text = { Column(Modifier.verticalScrollSafe(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${p.party} · ₹${rupees(p.amountPaise)}" + if (!deleting) ". To delete it, use Delete (reverse)." else "", fontSize = 15.sp)
            if (p.editable) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!deleting, { deleting = false }, { Text("Edit") }); FilterChip(deleting, { deleting = true }, { Text("Delete (reverse)") })
            }
            if (!deleting) {
                OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Amount (₹)") })
                DateRow(date) { date = it }
                ModeChips(mode) { mode = it }
                OutlinedTextField(ref, { ref = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Reference (UPI / cheque)") })
                OutlinedTextField(note, { note = it }, Modifier.fillMaxWidth(), singleLine = true, label = { Text("Note") })
            }
            OutlinedTextField(why, { why = it }, Modifier.fillMaxWidth(), label = { Text(if (deleting) "Why is it wrong?" else "Why is it changed?") })
            ErrorLine(err)
        } },
        confirmButton = { Button({
            if (why.trim().length < 3) { err = if (deleting) "Say why it is wrong" else "Say why it is changed"; return@Button }
            if (!deleting && parsePaise(amount.trim()).let { it == null || it <= 0 }) { err = "Enter the amount"; return@Button }
            busy = true; err = ""
            scope.launch {
                try {
                    if (deleting) vm.api.reversePayment(p.id, why.trim()) else vm.api.editPayment(p.id, amount.trim(), date, mode, ref.trim(), note.trim(), why.trim())
                    onDone(if (deleting) "${p.no} deleted" else "${p.no} changed"); vm.refresh()
                } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false }
            }
        }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = if (deleting) Color(0xFFC62828) else Color(0xFF1B6B45))) { Text(if (deleting) "Delete" else "Save") } },
        dismissButton = { TextButton({ onClose() }, enabled = !busy) { Text("Cancel") } })
}

@Composable private fun Modifier.verticalScrollSafe() = this.verticalScroll(androidx.compose.foundation.rememberScrollState())
