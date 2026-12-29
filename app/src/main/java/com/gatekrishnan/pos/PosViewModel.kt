package com.gatekrishnan.pos

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Which box the number pad is typing into: a row's total kg (0) / price (1) / boxes (2) / code (3) / bags (5) / kg (6), or the Less / Collection / trays boxes. */
data class Focus(val rowId: Long, val col: Int) {
    companion object { const val LESS = -1L; const val COLLECTION = -2L; const val TRAYS_IN = -3L; const val TRAYS_OUT = -4L }
}

class PosViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("pos", 0)
    val printer = BillPrinter(app)
    init { Lang.init(prefs) }
    val api = Api(Api.normalize(BuildConfig.SERVER_URL), prefs.getString("token", "") ?: "") { signOut("Session expired. Sign in again.") }
    init { VegPics.api = api; VegPics.dir = java.io.File(app.cacheDir, "vegpics") }

    val server = BuildConfig.SERVER_URL
    var username by mutableStateOf(prefs.getString("username", "") ?: "")
    var signedIn by mutableStateOf(!prefs.getString("token", "").isNullOrEmpty())
    var paperPx by mutableStateOf(prefs.getInt("paperPx", 576))      // 384 = 58 mm, 576 = 80 mm
    var copies by mutableStateOf(prefs.getInt("copies", 1))
    var busy by mutableStateOf(false)
    var error by mutableStateOf("")
    var toast by mutableStateOf("")
    var printerState by mutableStateOf("Printer: connecting…")

    var items by mutableStateOf<List<Item>>(emptyList())
    var arrivals by mutableStateOf<List<Arrival>>(emptyList())
    var customers by mutableStateOf<List<Party>>(emptyList())
    var farmers by mutableStateOf<List<Party>>(emptyList())
    var screen by mutableStateOf("home")
    var settings by mutableStateOf(Settings(0, false))

    var customer by mutableStateOf<Party?>(null)
    var rates by mutableStateOf<Rates?>(null)
    var oldBalance by mutableStateOf(0L)
    val rows = mutableStateListOf<BillRow>()
    var focus by mutableStateOf<Focus?>(null)
    var less by mutableStateOf("")
    var collection by mutableStateOf("")           // the amount paid now, for a part payment
    var payKind by mutableStateOf("credit")        // credit (pay later), full (paid in full) or part (part payment)
    var mode by mutableStateOf("cash")
    private var nextRowId = 1L
    private var requestId = Api.newRequestId()

    init {
        repeat(3) { rows.add(BillRow(nextRowId++)) }
        printer.onState = { printerState = it }
        printer.connect()
        if (signedIn) refresh()
    }

    override fun onCleared() { printer.disconnect() }

    // ------------------------------------------------------------- sign in / out
    fun signIn(user: String, pass: String) = viewModelScope.launch {
        error = ""; busy = true
        try {
            val s = Api.normalize(server)
            api.configure(s, "")
            val token = api.login(user, pass)
            api.configure(s, token)
            prefs.edit().putString("token", token).putString("username", user.trim().lowercase()).apply(); username = user.trim().lowercase()
            signedIn = true
            refresh()
        } catch (e: ApiError) { error = e.message.orEmpty() } catch (e: Exception) { error = e.message ?: "Sign in failed" }
        busy = false
    }

    fun signOut(msg: String = "") {
        prefs.edit().remove("token").apply(); api.configure(server, ""); signedIn = false; rights = null
        clearBill(); customer = null; error = msg
    }

    // ------------------------------------------------------------- data
    /** Pull down to refresh: loads everything again; screens with their own lists reload when refreshTick changes. */
    var refreshing by mutableStateOf(false)
    var refreshTick by mutableStateOf(0)
    /** A load invoice to open on the Load invoice screen (a tap on a Load stock line). */
    var openLoadId by mutableStateOf("")
    /** Farmer Patti opened on a farmer and a day (Pending Pattis' Make Patti, an arrival's Patti now). */
    var pattiVendor by mutableStateOf("")
    var pattiDay by mutableStateOf("")
    /** The day Sales entry / Patti rate fixing / Credit bill open on, when one opens another (the web's ?date=). */
    var dayFor by mutableStateOf("")
    /** Billing opened on one arrival (its Bill button) and on a tab; Farmer Patti opened with these arrival lines ticked ("id" or "id|lineId", comma separated). */
    var billArrival by mutableStateOf("")
    var billingTab by mutableStateOf("")
    var pattiArrivals by mutableStateOf("")
    /** A party's own page, and the kind of list an Excel upload is for. */
    var partyId by mutableStateOf("")
    var uploadKind by mutableStateOf("")
    /** A Patti's own page (opened on its Farmer's Patti paper when pattiPrint), a stock batch's page, a return's page. */
    var pattiId by mutableStateOf("")
    var pattiPrint by mutableStateOf(false)
    var batchId by mutableStateOf("")
    var returnId by mutableStateOf("")
    var invoiceId by mutableStateOf("")
    /** Goods returned opened on an invoice. */
    var returnFor by mutableStateOf("")
    /** The Patti list opened on a status (Deleted Pattis: cancelled). */
    var pattiStatus by mutableStateOf("")
    fun pullRefresh() { if (refreshing) return; refreshing = true; viewModelScope.launch { refresh().join(); refreshTick++; refreshing = false } }

    fun refresh() = viewModelScope.launch {
        busy = true; error = ""
        launch { try { rights = api.rights() } catch (_: Exception) {} }
        // while a bill is being corrected, its own boxes count as left again (else every line shows "only N left")
        // each list on its own: one that fails (a login without that right, a slow call) no longer leaves the others unloaded (customers, farmers, settings
        // were all skipped when the stock call failed, so pickers showed an old or empty list)
        suspend fun <T> one(load: suspend () -> T, keep: (T) -> Unit) { try { keep(load()) } catch (e: ApiError) { if (error.isBlank()) error = e.message.orEmpty() } catch (e: Exception) { if (error.isBlank()) error = e.message ?: "Could not load" } }
        one({ api.items() }) { items = it; launch { VegPics.loadThumbs(it) } }
        one({ api.customers() }) { customers = it }
        one({ api.farmers() }) { farmers = it }
        one({ api.settings() }) { settings = it }
        one({ api.arrivals(editing?.id.orEmpty()) }) { arrivals = it }
        busy = false
        loadVegetableUse()
    }

    // ------------------------------------------------------------- who may delete / change at once
    /** The signed-in user: the Vegetable Admin (approver) deletes and changes at once; the collector deletes their own of today, and asks for the rest. */
    var rights by mutableStateOf<Rights?>(null)
    val approver get() = rights?.approver == true
    /** Their own entry of today: the collector changes or deletes it without asking (the server checks again). */
    fun ownToday(by: String, date: String) = date == today() && ((by.isNotBlank() && by == (rights?.username ?: username)) || can("vegdayedit"))
    /** The web's can(key): the signed-in user holds this permission (the Super Admin: every one). */
    /** A deduction (taken off what a customer owes, no money) on that date, as the web's mayDeductOn: the Super Admin and the Vegetable Head any day,
     *  the Vegetable Admin / Manager (approve right) on the day itself only. The server checks the same. */
    fun mayDeductOn(date: String) = can("vegsuperedit") || (can("vegapprove") && date == java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()))
    /** Office hours and home access again (every minute): the menus follow; a page closed now goes back to the home screen with the reason. */
    suspend fun recheckAccess() {
        val r = try { api.rights() } catch (_: Exception) { return }
        if (r != rights) rights = r
        val path = if (screen.startsWith("web:")) screen.removePrefix("web:").substringBefore('?') else if (screen == "payment") "/veg/payments" else NATIVE_OF.entries.firstOrNull { it.value == screen }?.key
        if (path != null && pageOf(path) != null && !homeOk(path)) { screen = "home"; error = "Access denied: this menu is open during your office hours only (${r.access.start}–${r.access.end})." }
    }
    fun can(key: String) = rights?.let { it.isAdmin || it.permissions.contains(key) } == true
    /** The sign-in token, for the web pages opened inside the app. */
    fun webToken(): String = prefs.getString("token", "") ?: ""

    /** Deletes a bill (kind "invoice") or an arrival. The admin: at once, with what was made from it. The collector: their own of today at once (the server does it),
     *  anything else is sent to the admin as a delete request. Returns what happened. */
    suspend fun deleteEntry(kind: String, id: String, no: String, reason: String): String {
        val what = if (kind == "invoice") "Bill $no" else "Arrival $no"
        if (approver) { api.deleteNow(kind, id, reason); return "$what deleted" }
        return if (api.changeRequest(kind, id, "delete", reason) == "done") "$what deleted" else "Delete request for $no sent to the admin"
    }
    /** Asks the admin to allow changing a bill or an arrival; once approved, Edit opens it. */
    suspend fun askEdit(kind: String, id: String, no: String, reason: String): String { api.changeRequest(kind, id, "edit", reason); return "Edit request for $no sent to the admin" }

    /** How often each vegetable came in and was sold over the last 30 days: the picture screens list the most frequent first. */
    var vegUse by mutableStateOf<Map<String, Int>>(emptyMap())
    private fun loadVegetableUse() = viewModelScope.launch {
        val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); val c = java.util.Calendar.getInstance()
        val to = f.format(c.time); c.add(java.util.Calendar.DAY_OF_MONTH, -30); val from = f.format(c.time)
        try { vegUse = api.vegetableUse(from, to, items) } catch (_: Exception) {}
        val c7 = java.util.Calendar.getInstance(); c7.add(java.util.Calendar.DAY_OF_MONTH, -7)
        try { loadFarmerIds = api.loadFarmers(f.format(c7.time), to) } catch (_: Exception) {}
    }

    /** Who sent a load of each vegetable in the last 7 days (load invoices): vegetable id -> farmer ids. */
    var loadFarmerIds by mutableStateOf<Map<String, List<String>>>(emptyMap())
    /** The farmers who sent a load of this vegetable (latest first); empty when none did. */
    fun loadFarmersFor(item: Item?): List<Party> = item?.let { i -> loadFarmerIds[i.id].orEmpty().mapNotNull { id -> farmers.firstOrNull { it.id == id } } }.orEmpty()

    fun pickCustomer(p: Party) = viewModelScope.launch {
        customer = p; oldBalance = p.duePaise ?: 0L; rates = null
        // what they owe now, and whether they stopped buying (a red alert on the bill)
        // another customer chosen meanwhile: this answer is not theirs (it would show the wrong balance)
        try { val x = api.customerInfo(p.id); if (customer?.id != p.id) return@launch; oldBalance = x.duePaise ?: 0L; customer = p.copy(stopped = x.stopped) } catch (_: Exception) {}
        if (customer?.id != p.id) return@launch
        // editing this customer's saved bill: the old balance is before it (take off what it still leaves owing)
        editing?.takeIf { it.customerId == p.id }?.let { b -> oldBalance = maxOf(0L, oldBalance - (b.totalPaise - minOf(b.paidPaise, b.totalPaise))) }
        try { val r = api.rates(p.id); if (customer?.id == p.id) rates = r } catch (_: Exception) {}
    }

    fun addCustomer(name: String, phone: String) = viewModelScope.launch {
        try { val p = api.addCustomer(name.trim(), phone.trim()); customers = (customers + p).sortedBy { it.name }; pickCustomer(p) }
        catch (e: Exception) { error = e.message ?: "Could not add customer" }
    }

    // ------------------------------------------------------------- the grid (the web Retail bill: sold from load invoices by the box, bag or kg)
    /** The bill's date: today, or the latest load invoice date (tomorrow's load written in the evening). */
    var billDate by mutableStateOf(today())
    var traysIssued by mutableStateOf("")
    var traysReturned by mutableStateOf("")
    /** A line short of stock, as the server answered it (code short_…): what may be asked of the Super Admin. */
    var over by mutableStateOf<org.json.JSONObject?>(null)

    private fun update(id: Long, f: (BillRow) -> BillRow) {
        val i = rows.indexOfFirst { it.id == id }; if (i < 0) return
        rows[i] = f(rows[i])
        if (i == rows.lastIndex && rows[i].item != null) rows.add(BillRow(nextRowId++))   // a fresh empty line, like the web screen
    }

    private fun shiftDay(d: String, by: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); return f.format(java.util.Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(java.util.Calendar.DAY_OF_MONTH, by) }.time) }
    /** How far back a Retail bill offers load invoices with something left. */
    private val loadDays = 7
    /** The load lines the bill can sell from: up to its date, the last 7 days. */
    val loads: List<Arrival> get() { val from = shiftDay(billDate, -loadDays); return arrivals.filter { it.date <= billDate && it.date >= from } }
    /** The latest load invoice date, up to tomorrow: a Retail bill may be dated up to it. */
    val latestLoad: String get() { val t = today(); val tm = shiftDay(t, 1); return arrivals.map { it.date }.filter { it > t && it <= tm }.maxOrNull() ?: t }
    /** Whether the Kg column is shown: some load has kg or opened bags. */
    val showKg get() = loads.any { (it.arrivedMilli ?: 0) > 0 || it.looseMilli > 0 }

    /** Every load line of a vegetable with something left: today's first, earlier loads below (marked). */
    fun arrivalsFor(item: Item) = loads.filter { it.itemId == item.id }.sortedWith(compareBy<Arrival> { it.old }.thenByDescending { it.date }.thenBy { it.mudakku }.thenBy { it.no })
    /** What is left of a vegetable by quality (GOOD lots, then MUDAKKU), less what the other lines take: (mudakku, "12 boxes left + 3 boxes left"). */
    fun stockByQ(item: Item, exceptRow: Long): List<Pair<Boolean, String>> = listOf(false, true).map { mud -> mud to arrivalsFor(item).filter { it.mudakku == mud }.joinToString(" + ") { leftText(it, exceptRow) } }.filter { it.second.isNotEmpty() }
    /** What the other lines of this bill take of a load line in a unit (thousandths: a box is 1000). */
    private fun usedOf(a: Arrival, unit: String, exceptRow: Long) = above(exceptRow).filter { it.arrival?.key == a.key && it.unitNow == unit }.sumOf { it.countMilli }
    /** The lines above this one: they take from a load line first, so a later line that goes over is the one warned (all lines for a new pick). */
    private fun above(id: Long): List<BillRow> { val k = rows.indexOfFirst { it.id == id }; return if (k < 0) rows.toList() else rows.take(k) }
    /** What the load line has left in a unit (thousandths), or null when it is not counted in that unit. */
    private fun leftIn(a: Arrival, unit: String): Long? = when (unit) { "bag" -> a.leftBags?.let { it * 1000L }; "kg" -> a.leftMilli; "loose" -> a.leftLooseMilli; else -> a.leftBoxes?.let { it * 1000L } }
    /** What is really left for this row in a unit (thousandths), less the other lines of this bill. */
    fun leftFor(a: Arrival, unit: String, exceptRow: Long): Long? = leftIn(a, unit)?.let { (it - usedOf(a, unit, exceptRow)).coerceAtLeast(0) }
    /** The kg left on a load line that has kg, less what the other lines take of it (Total kg on box or bag lines, and kg lines). */
    fun kgLeftFor(a: Arrival, exceptRow: Long): Long? = if ((a.arrivedMilli ?: 0) <= 0 || a.leftMilli == null) null else (a.leftMilli - above(exceptRow).filter { it.arrival?.key == a.key }.sumOf { it.kgTaken }).coerceAtLeast(0)
    /** "12 boxes · 3 bags · 40 kg left" for a load line. */
    fun leftText(a: Arrival, exceptRow: Long): String = a.units.mapNotNull { u -> leftFor(a, u, exceptRow)?.let { m -> if (u == "box" || u == "bag") "${m / 1000} ${unitWord(u, m != 1000L)}" else "${kgText(m)} ${unitWord(u)}" } }.joinToString(" · ") + " left"
    fun available(a: Arrival, exceptRow: Long) = a.units.any { (leftFor(a, it, exceptRow) ?: 1L) > 0 }
    /** The line's count is more than is left: the amount left in its unit, else null. */
    fun overLeft(r: BillRow): Long? { val a = r.arrival ?: return null; val lf = leftFor(a, r.unitNow, r.id) ?: return null; return if (r.countMilli > lf) lf else null }
    fun kgOver(r: BillRow): Long? { val a = r.arrival ?: return null; if (!r.kgPriced) return null; val lf = kgLeftFor(a, r.id) ?: return null; return if (r.qtyMilli > lf) lf else null }

    private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    /** The load's selling price as the rate per unit, when it has one. */
    private fun spOf(a: Arrival?) = if (a != null && a.spPaise > 0) rateField(a.spPaise) else ""
    /** The load line for a vegetable: its only line in the loads, else the user chooses. */
    @Suppress("UNUSED_PARAMETER") private fun autoArrival(item: Item): Arrival? = null   // user 2026-11-18: never filled by itself, the farmer / load is chosen
    fun pickItem(rowId: Long, item: Item) {
        val cur = rows.firstOrNull { it.id == rowId }
        val auto = if (cur?.item?.id == item.id && cur.arrival != null) cur.arrival else autoArrival(item)
        update(rowId) { it.copy(item = item, code = item.code, arrival = auto, unit = auto?.units?.firstOrNull() ?: "", boxes = if (it.item?.id == item.id) it.boxes else "", qty = if (it.item?.id == item.id) it.qty else "",
            rate = it.rate.takeIf { r -> r.isNotBlank() && it.item?.id == item.id } ?: spOf(auto)) }
        focus = if (auto != null) Focus(rowId, unitCol(auto.units.firstOrNull() ?: "box")) else null
    }
    /** Typing a vegetable code in the CODE box picks that vegetable; a code that matches none clears the line's vegetable and rate. */
    fun setCode(rowId: Long, text: String) {
        val t = text.uppercase().replace(" ", "").take(20)
        val hit = items.byCode(t)
        val cur = rows.firstOrNull { it.id == rowId } ?: return
        when {
            hit != null && hit.id != cur.item?.id -> {
                pickItem(rowId, hit)
                update(rowId) { it.copy(code = t) }
                // another code starts the same way (4 and 48): stay on the code box so the next digit can be typed
                if (items.any { it.id != hit.id && it.code.startsWith(t, true) }) focus = Focus(rowId, 3)
            }
            hit != null -> update(rowId) { it.copy(code = t) }
            else -> update(rowId) { it.copy(code = t, item = null, arrival = null, qty = "", rate = "", boxes = "", unit = "") }
        }
    }
    /** A load line chosen: its vegetable fills the line, its first unit, and the load's selling price as the rate when the line has none. */
    fun pickArrival(rowId: Long, a: Arrival) {
        val it0 = items.firstOrNull { it.id == a.itemId }
        update(rowId) { it.copy(arrival = a, item = it0 ?: it.item, code = it0?.code ?: it.code, unit = a.units.firstOrNull() ?: "box", boxes = "", qty = "", rate = it.rate.ifBlank { spOf(a) }) }
        focus = Focus(rowId, unitCol(a.units.firstOrNull() ?: "box")); over = null
    }
    /** The number pad column of a unit: Boxes 2, Bags 5, Kg 6. */
    fun unitCol(u: String) = when (u) { "bag" -> 5; "kg", "loose" -> 6; else -> 2 }
    /** Tapping the Boxes, Bags or Kg box of a line: the line is sold in that unit (the count is typed again when the unit changes). */
    fun focusUnit(rowId: Long, col: Int) {
        val r = rows.firstOrNull { it.id == rowId } ?: return; val a = r.arrival ?: return
        val u = when (col) { 5 -> "bag"; 6 -> if ("kg" in a.units) "kg" else "loose"; else -> "box" }
        if (u !in a.units) return
        if (r.unitNow != u) update(rowId) { it.copy(unit = u, boxes = "", qty = if (u == "kg" || u == "loose") "" else it.qty) }
        focus = Focus(rowId, col)
    }
    fun removeRow(id: Long) { if (rows.size > 1) rows.removeAll { it.id == id } else update(id) { BillRow(it.id) }; if (rows.last().item != null) rows.add(BillRow(nextRowId++)) }

    fun key(k: String) {
        val f = focus ?: return
        fun edit(cur: String, re: String, allowDot: Boolean): String {
            val next = when (k) {
                "⌫" -> cur.dropLast(1)
                "." -> if (!allowDot || cur.contains('.')) cur else if (cur.isEmpty()) "0." else "$cur."
                else -> cur + k
            }
            return if (Regex(re).matches(next)) next else cur
        }
        when (f.rowId) {
            Focus.LESS -> less = edit(less, "^\\d{0,7}(\\.\\d{0,2})?$", true)
            Focus.COLLECTION -> collection = edit(collection, "^\\d{0,7}(\\.\\d{0,2})?$", true)
            Focus.TRAYS_IN -> traysIssued = edit(traysIssued, "^\\d{0,4}$", false)
            Focus.TRAYS_OUT -> traysReturned = edit(traysReturned, "^\\d{0,4}$", false)
            else -> if (f.col == 3) rows.firstOrNull { it.id == f.rowId }?.let { setCode(it.id, edit(it.code, "^\\d{0,8}$", false)) } else update(f.rowId) { r -> when (f.col) {
                0 -> r.copy(qty = edit(r.qty, "^\\d{0,5}(\\.\\d{0,3})?$", true))
                1 -> r.copy(rate = edit(r.rate, "^\\d{0,6}(\\.\\d{0,2})?$", true))
                6 -> r.copy(boxes = edit(r.boxes, "^\\d{0,5}(\\.\\d{0,3})?$", true))
                else -> r.copy(boxes = edit(r.boxes, "^\\d{0,4}$", false))
            } }
        }
        if (f.rowId >= 0) over = null
    }
    fun clearFocused() {
        val f = focus ?: return
        when (f.rowId) { Focus.LESS -> less = ""; Focus.COLLECTION -> collection = ""; Focus.TRAYS_IN -> traysIssued = ""; Focus.TRAYS_OUT -> traysReturned = ""
            else -> if (f.col == 3) setCode(f.rowId, "") else update(f.rowId) { r -> when (f.col) { 0 -> r.copy(qty = ""); 1 -> r.copy(rate = ""); else -> r.copy(boxes = "") } } }
    }
    /** Next box: code → boxes / bags / kg → total kg (box and bag lines) → price → the next line's code. */
    fun next() {
        val f = focus ?: return
        when (f.rowId) {
            Focus.LESS -> { focus = if (effPay == "part") Focus(Focus.COLLECTION, 0) else null; return }
            Focus.COLLECTION -> { focus = null; return }
            Focus.TRAYS_IN -> { focus = Focus(Focus.TRAYS_OUT, 0); return }
            Focus.TRAYS_OUT -> { focus = Focus(Focus.LESS, 0); return }
        }
        val row = rows.firstOrNull { it.id == f.rowId }
        val i = rows.indexOfFirst { it.id == f.rowId }
        focus = when (f.col) {
            3 -> if (row?.item != null && row.arrival != null) Focus(f.rowId, unitCol(row.unitNow)) else null
            2, 5 -> Focus(f.rowId, 0)
            6 -> Focus(f.rowId, 1)
            0 -> Focus(f.rowId, 1)
            else -> rows.getOrNull(i + 1)?.let { Focus(it.id, 3) }
        }
    }

    // ------------------------------------------------------------- figures (the server works the same out)
    /** No customer chosen: an unknown buyer at the counter, billed as CASH BILL and paid in full now. */
    /** The shop's CASH BILL customer (shop no. CASH): a counter sale, paid in full now, no old balance. */
    val cashParty get() = customer?.shopNo?.uppercase() == "CASH"
    val walkIn get() = editing == null && (customer == null || cashParty)
    val oldShown get() = if (cashParty) 0L else oldBalance
    val effPay get() = if (walkIn) "full" else payKind
    val lessPaise get() = parsePaise(less) ?: 0L
    val collectionPaise get() = when (effPay) { "full" -> billTotal; "part" -> parsePaise(collection) ?: 0L; else -> 0L }
    val vegValue get() = rows.sumOf { it.amountPaise }
    private val taxable get() = (vegValue - lessPaise).coerceAtLeast(0)
    private val tax get() = if (settings.taxBp > 0) Math.round(taxable * settings.taxBp / 10000.0) else 0L
    val billTotal: Long get() { val b = taxable + tax; return if (settings.roundOff) Math.round(b / 100.0) * 100 else b }
    val grandTotal get() = oldShown + billTotal
    val balanceAfter get() = grandTotal - collectionPaise
    val hasLines get() = rows.any { it.item != null }
    /** Total kg of the bill: Total kg of box / bag lines and kg of kg / loose lines. */
    val totalKg get() = rows.filter { it.arrival != null }.sumOf { if (it.kgPriced) it.qtyMilli else if (it.byKg) it.countMilli else 0L }

    /** The first thing wrong with the bill, in the web screen's words, or "". */
    private fun problem(): String {
        val used = rows.filter { it.item != null }
        if (used.isEmpty()) return "Add at least one vegetable"
        used.forEach { r ->
            val no = rows.indexOf(r) + 1
            when {
                r.arrival == null -> return "Line $no: choose the load invoice and farmer"
                r.countMilli <= 0 -> return "Line $no: enter how many (boxes, bags or kg)"
                r.ratePaise <= 0 -> return "Line $no: enter the price"
            }
            // never more than the load line has left (less the other lines of this bill), in its unit and in kg
            overLeft(r)?.let { lf -> val u = r.unitNow; return "Line $no: only " + (if (u == "box" || u == "bag") "${lf / 1000} ${unitWord(u, lf != 1000L)}" else "${kgText(lf)} ${unitWord(u)}") + " left of ${r.arrival?.farmer.orEmpty()}'s load" }
            kgOver(r)?.let { lf -> return "Line $no: only ${kgText(lf)} kg left of ${r.arrival?.farmer.orEmpty()}'s load" }
        }
        val c = customer
        if (editing == null && c?.stopped?.stopOn == true && effPay != "full") return "Credit billing is stopped for ${c.name}: collect a payment first, or make this bill Paid in full."
        if (editing == null && effPay == "part" && collectionPaise <= 0) return "Enter the amount paid now (a part payment)"
        editing?.let { e -> if (billTotal < e.paidPaise) return "The bill cannot be less than the ${rupeesSign(e.paidPaise)} already received on it" }
        if (lessPaise > vegValue) return "The less amount is more than the bill"
        return ""
    }

    fun save(print: Boolean) = viewModelScope.launch {
        val p = problem(); if (p.isNotEmpty()) { error = p; return@launch }
        val c = customer
        busy = true; error = ""; over = null
        try {
            val ed = editing
            val r = if (ed != null) api.editRetailBill(ed.id, rows.filter { it.item != null }, lessPaise, editReason, traysIssued, traysReturned)
                else api.saveBill(c?.id.orEmpty(), billDate, rows.filter { it.item != null }, lessPaise, collectionPaise, mode, requestId, traysIssued, traysReturned)
            toast = (if (ed != null) "Bill ${r.invoiceNo} corrected" else "Bill ${r.invoiceNo} saved") + " · ${rupeesSign(r.totalPaise)}"; rememberBill(r.invoiceNo, "retail")
            lastBill = r
            if (print) printer.print(r, paperPx, copies)?.let { error = "Bill saved, but $it" }
            clearBill(); requestId = Api.newRequestId()
            arrivals = api.arrivals()
            if (c != null) { val x = try { api.customerInfo(c.id) } catch (_: Exception) { null }; oldBalance = x?.duePaise ?: oldBalance; if (x != null) customer = c.copy(stopped = x.stopped) }
        } catch (e: ApiError) { error = e.message.orEmpty(); over = e.data?.takeIf { it.optString("code").startsWith("short_") && it.optString("lineId").isNotBlank() } }
        catch (e: Exception) { error = e.message ?: "Could not save" }
        busy = false
    }
    /** The last bill saved on this screen, to print again. */
    var lastBill by mutableStateOf<Receipt?>(null)
    fun printLast() { lastBill?.let { r -> printer.print(r, paperPx, copies)?.let { error = it } ?: run { toast = "Bill ${r.invoiceNo} sent to printer" } } }

    /** Asks the Super Admin to allow selling more of the line than is left (once approved, save the bill again). */
    fun askOversell(reason: String) = viewModelScope.launch {
        val o = over ?: return@launch
        val unit = o.optString("unit"); val extra = o.optLong("over").let { if (unit == "kg" || unit == "loose") kgText(it) else "$it" }
        try { api.askOversell(o.optString("loadId"), o.optString("lineId"), unit, extra, reason); toast = "Asked: waiting for the Super Admin"; over = null }
        catch (e: Exception) { error = e.message ?: "Could not ask" }
    }

    // ------------------------------------------------------------- editing a saved bill (every field), keeping its number
    // The bill is opened in the form (vegetables, load, boxes / bags / kg, price, trays, less). Nothing changes on the server until Save: then the server gives the old
    // lines back to their loads and takes the new ones, under the same number. The customer and the money received stay. While editing, the bill's own boxes count as left again.
    /** The retail bill being corrected, or null. */
    var editing by mutableStateOf<EditBill?>(null)
    private var editReason = ""
    /** An order bill to correct, handed to the Order bill screen with the reason. */
    var orderEdit by mutableStateOf<Pair<EditBill, String>?>(null)

    fun startEdit(id: String, reason: String) = viewModelScope.launch {
        busy = true; error = ""
        try {
            val b = api.billForEdit(id)
            if (!b.retail) { orderEdit = b to reason; screen = "order"; busy = false; return@launch }
            screen = "retail"
            clearBill(); requestId = Api.newRequestId()
            arrivals = api.arrivals(b.id)   // what this bill took counts as left again (the server works it out, as on the web)
            billDate = b.date.ifBlank { today() }
            editing = b
            customers.firstOrNull { it.id == b.customerId }?.let { pickCustomer(it).join() }
            rows.clear()
            b.lines.forEach { l ->
                val item = items.firstOrNull { it.id == l.itemId }
                val a = arrivals.firstOrNull { it.arrivalId == l.arrivalId && it.lineId == l.arrivalLineId }
                val unit = when { l.unit == "bag" -> "bag"; l.unit == "loose" -> "loose"; l.byBox || l.boxes > 0 -> "box"; else -> "kg" }
                val count = when (unit) { "bag" -> "${if (l.bags > 0) l.bags else l.qtyMilli / 1000}"; "box" -> if (l.boxes > 0) "${l.boxes}" else ""; else -> kgText(l.qtyMilli) }
                rows.add(BillRow(nextRowId++, item?.code.orEmpty(), item, a, if (l.kgPriced) kgText(l.qtyMilli) else "", rateField(l.ratePaise), count, unit))
            }
            rows.add(BillRow(nextRowId++))
            less = if (b.lessPaise > 0) rateField(b.lessPaise) else ""
            traysIssued = if (b.traysIssued > 0) "${b.traysIssued}" else ""; traysReturned = if (b.traysReturned > 0) "${b.traysReturned}" else ""
            payKind = "credit"   // money received on the bill stays as it is (receive more on the Payment screen)
            editing = b; editReason = reason
        } catch (e: ApiError) { if (e.status == 409) screen = "web:/veg/invoices/$id?edit=1" else error = e.message.orEmpty() }   // not a Retail or Order bill: its invoice page
        catch (e: Exception) { error = e.message ?: "Could not open the bill" }
        busy = false
    }
    /** Opens a saved bill to change it: a Retail or Order bill in its own form; any other bill (billed from arrivals, credit bill, merged) on the web invoice page, as the web does. */
    fun editBill(id: String, kind: String) { if (kind == "arrival" || kind == "other" || kind == "mixed") { error = ""; screen = "web:/veg/invoices/$id?edit=1" } else startEdit(id, "") }
    /** Leaves the bill as it was. */
    fun stopEdit() { clearBill(); customer = null; oldBalance = 0; viewModelScope.launch { try { arrivals = api.arrivals() } catch (_: Exception) {} } }

    /** The Payment screen's tab to open: 0 Receive money, 1 Customer account, 2 Report. */
    var paymentTab by mutableStateOf(0)
    /** A bill or document shown as it prints (View), with Print and Share. */
    var paper by mutableStateOf<Paper?>(null)

    /** An arrival the register asked the Arrival entry to open (to finish a draft or correct it). */
    var openArrival by mutableStateOf<String?>(null)

    var todayBills by mutableStateOf<List<BillSummary>?>(null)
    fun loadTodayBills() = viewModelScope.launch {
        try {
            val list = api.billsOn(today()); todayBills = list
            // each bill's lines (farmer, vegetable, qty, rate), to show them with their pictures
            todayBills = kotlinx.coroutines.coroutineScope {
                list.map { b -> async { if (b.status != "posted") b else try { b.copy(lines = withFarmers(b.id, api.invoice(b.id).lines)) } catch (_: Exception) { b } } }.map { it.await() }
            }
        } catch (e: Exception) { error = e.message ?: "Could not load today's bills"; todayBills = emptyList() }
    }
    /** A Retail bill sold from loads does not name the farmer on its printed lines: they are taken from the bill's own lines (vegetable -> its farmers). */
    private suspend fun withFarmers(id: String, lines: List<PrintLine>): List<PrintLine> {
        if (lines.none { it.farmer.isBlank() }) return lines
        val byItem = try { api.billForEdit(id).lines.groupBy { it.itemId }.mapValues { (_, ls) -> ls.mapNotNull { l -> farmers.firstOrNull { it.id == l.vendorId }?.let { listOf(it.shopNo, it.name).filter { s -> s.isNotBlank() }.joinToString(" ") } }.distinct().joinToString(", ") } }
            catch (_: Exception) { return lines }
        return lines.map { if (it.farmer.isBlank()) it.copy(farmer = byItem[it.itemId].orEmpty()) else it }
    }
    fun reprint(id: String) = viewModelScope.launch {
        try { val r = api.invoice(id); printer.print(r, paperPx, copies)?.let { error = it } ?: run { toast = "Bill ${r.invoiceNo} sent to printer" } }
        catch (e: Exception) { error = e.message ?: "Could not print" }
    }

    // which kind of bill (retail / order) this device saved, by bill number: the server numbers them together
    // kept in order as one text (a string set has no order, so keeping "the last 800" dropped random bills)
    fun rememberBill(no: String, kind: String) {
        val list = prefs.getString("billKindsList", null)?.split('\n')?.filter { it.isNotBlank() }
            ?: (prefs.getStringSet("billKinds", emptySet()) ?: emptySet()).toList()
        val kept = (list.filter { !it.startsWith("$no|") } + "$no|$kind").takeLast(800)
        prefs.edit().putString("billKindsList", kept.joinToString("\n")).remove("billKinds").apply()
    }
    fun billKind(no: String): String = (prefs.getString("billKindsList", null)?.split('\n') ?: (prefs.getStringSet("billKinds", emptySet()) ?: emptySet()).toList())
        .lastOrNull { it.startsWith("$no|") }?.substringAfter('|').orEmpty()

    fun printReport(title: String, lines: List<RLine>) { toast = printer.printDoc(title, lines, paperPx) ?: "Report sent to printer" }   // the report screens show the toast (an error too)

    fun testPrint() { printer.printTest(paperPx)?.let { error = it } ?: run { toast = "Test sent to printer" } }
    fun setPaper(px: Int) { paperPx = px; prefs.edit().putInt("paperPx", px).apply() }
    fun setCopyCount(n: Int) { copies = n; prefs.edit().putInt("copies", n).apply() }
    fun clearBill() { editing = null; rows.clear(); repeat(3) { rows.add(BillRow(nextRowId++)) }; less = ""; collection = ""; payKind = "credit"; mode = "cash"; focus = null; traysIssued = ""; traysReturned = ""; over = null
        if (billDate < today()) billDate = today() }
    /** Another date: the loads change, so the lines start again. */
    fun clearBillLines() { rows.clear(); repeat(3) { rows.add(BillRow(nextRowId++)) }; focus = null; over = null }
    /** No customer: back to an unknown buyer at the counter (CASH BILL). */
    fun clearCustomer() { customer = null; oldBalance = 0; rates = null }
}
