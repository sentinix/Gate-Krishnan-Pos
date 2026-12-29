package com.gatekrishnan.pos

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val DeepGreen = Color(0xFF0F3D2A)
private val Mint = Color(0xFFDCEFE2)
private val Yellow = Color(0xFFFFEB3B)
private fun today() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

// ------------------------------------------------------------------ shared pieces
@Composable
fun Frame(vm: PosViewModel, title: String, wide: androidx.compose.ui.unit.Dp = 1280.dp, bottom: (@Composable () -> Unit)? = null, scroll: androidx.compose.foundation.ScrollState? = null, content: @Composable ColumnScope.(snack: SnackbarHostState) -> Unit) {
    val snack = remember { SnackbarHostState() }
    val pad = remember { PadState() }
    pad.view = androidx.compose.ui.platform.LocalView.current
    CompositionLocalProvider(LocalPad provides pad) {
    Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = Mint, bottomBar = { if (pad.target != null) Surface(shadowElevation = 8.dp) { DockedPad(pad) } else bottom?.invoke() }, topBar = {
        Row(Modifier.fillMaxWidth().background(DeepGreen).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.screen = "home" }) { Text("← Home", color = Color.White) }
            Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(vm.printerState, color = Color(0xFFB7DCC4), fontSize = 14.sp)
        }
    }) { pad -> PullRefresh(vm.refreshing, { vm.pullRefresh() }, Modifier.padding(pad).fillMaxSize()) { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = wide).fillMaxWidth().fillMaxHeight().padding(16.dp).verticalScroll(scroll ?: rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) { content(snack) }
    } } }
    }
}

/** Search boxes: no keyboard word suggestions (user 2026-11-18: no auto suggestions). */
val NoSuggest = androidx.compose.foundation.text.KeyboardOptions(autoCorrectEnabled = false)

/** A button that opens a searchable list; shows the chosen label. */
@Composable
fun <T> Picker(label: String, chosen: String, options: List<T>, text: (T) -> String, modifier: Modifier = Modifier, code: ((T) -> String)? = null, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current   // opening drops the box being typed in, so closing does not jump back to it
    OutlinedButton({ focus.clearFocus(true); open = true }, modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
        Text(if (chosen.isBlank()) label else chosen.substringBefore(" ("), Modifier.weight(1f), maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = if (chosen.isBlank()) Color.Gray else Color.Black)
        Text("▾")
    }
    if (open) {
        var q by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { open = false }, confirmButton = { TextButton({ open = false }) { Text("Close") } },
            title = { Text(label) },
            text = {
                Column {
                    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search") }, keyboardOptions = NoSuggest)
                    // a typed code that is exactly one option's code comes first in the list
                    // a customer or farmer list matches the start of the name or shop no. ("i" lists names starting with i)
                    val shown = options.filter { o -> if (o is Party) o.startsWithQuery(q) else labelStartsWith(text(o), q) || text(o).contains(q.trim(), true) && code != null }.let { l -> if (code == null || q.isBlank()) l else l.sortedBy { if (code(it).equals(q.trim(), true)) 0 else 1 } }
                    // nothing is picked by itself: the user taps the name (no auto-fill)
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(shown) { o ->
                            Text(text(o), Modifier.fillMaxWidth().clickable { onPick(o); open = false }.padding(vertical = 12.dp), fontSize = 17.sp)
                            HorizontalDivider()
                        }
                    }
                }
            })
    }
}

/** A number box: typed with the on-screen number pad, like the retail bill (no Android keyboard). */
@Composable
fun Num(label: String, v: String, modifier: Modifier = Modifier, decimal: Boolean = true, onPick: (() -> Unit)? = null, onChange: (String) -> Unit) =
    PadField(label, v, modifier, Regex(if (decimal) "^\\d{0,7}(\\.\\d{0,3})?$" else "^\\d{0,5}$"), decimal, onPick, onChange)

/** The shop's logo, round. */
@Composable
fun Logo(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) =
    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.logo), "Gate Krishnan & Son",
        modifier.size(size).clip(androidx.compose.foundation.shape.CircleShape), contentScale = androidx.compose.ui.layout.ContentScale.Crop)

/** The CODE box: a vegetable's number code, typed with the number pad; typing it picks the vegetable. onChange gets the code and the vegetable it matches (or null). */
@Composable
fun CodeField(code: String, items: List<Item>, modifier: Modifier = Modifier, onChange: (String, Item?) -> Unit) =
    PadField("Code", code, modifier, Regex("^\\d{0,8}$"), false) { x -> onChange(x, items.byCode(x)) }

/** A farmer: "code · name (place)"; a customer: "name (place)", no serial / shop number. */
fun Party.label() = (if (farmer) listOf(shopNo, name).filter { it.isNotBlank() }.joinToString(" · ") else name) + if (place.isNotBlank()) " ($place)" else ""

/** "Editing …" strip at the top of a form that is correcting a saved bill or arrival. */
@Composable
fun EditBanner(text: String, onStop: (() -> Unit)? = null) =
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFE0B2)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("✏ $text", Modifier.weight(1f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Color(0xFF7A3E00))
        if (onStop != null) TextButton(onStop) { Text("Stop editing") }
    }

@Composable
fun ErrorLine(msg: String) { if (msg.isNotBlank()) Text(msg, color = Color(0xFFC62828), fontWeight = FontWeight.Medium) }

@Composable
fun BigButton(text: String, enabled: Boolean = true, modifier: Modifier = Modifier, onClick: () -> Unit) =
    Button(onClick, enabled = enabled, modifier = modifier.height(56.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1B6B45))) { Text(text, fontSize = 17.sp) }

private val MODES = listOf("cash", "upi", "bank", "other")

// ------------------------------------------------------------------ home
@Composable
fun HomeScreen(vm: PosViewModel) {
    // Daily work as tiles, by section (as the iMin app), each shown only to the logins the web shows its page to. A tile with 🖨 is a POS screen
    // (prints on the Sunmi printer); the others open the web page inside the app.
    class Tile(val icon: String, val title: String, val path: String, val color: Color)
    val sections = listOf(
        "Arrivals" to listOf(Tile("🚚", "Load invoice", "/veg/load-invoices", Color(0xFFFFF3C4)), Tile("📦", "Load stock", "/veg/load-stock", Color(0xFFFFE8D6)),
            Tile("📥", "Arrival entry", "/veg/arrival-entry", Color(0xFFD7EBDD)), Tile("📒", "Arrival register", "/veg/arrival-register", Color(0xFFDDEBF7)),
            Tile("📈", "Arrival report", "/veg/arrival-report", Color(0xFFDDF1F3)), Tile("🕘", "Recent arrivals", "/veg/recent-arrivals", Color(0xFFE8E1F5)),
            Tile("🧮", "Billing", "/veg/arrival-billing", Color(0xFFF8E0EA)), Tile("📑", "Load invoice report", "/veg/load-invoice-report", Color(0xFFEFE7E3))),
        "Sales" to listOf(Tile("🧾", "Retail bill", "/veg/retail-bill", Color(0xFFFFE9C7)), Tile("📝", "Order bill", "/veg/order-bill", Color(0xFFD6E6F7)),
            Tile("🗂", "Invoices", "/veg/invoices", Color(0xFFE3EEF9)), Tile("📋", "Retail bills list", "/veg/retail-bills-list", Color(0xFFEDE1F3)),
            Tile("🏷", "Today's rates", "/veg/rates", Color(0xFFDDF1EC)),   // Credit bill: off the web's menu (open by link from Patti rate fixing / Sales entry)
            Tile("↩", "Returns", "/veg/returns", Color(0xFFEFE7E3))),
        "Money" to listOf(Tile("💰", "Payments", "/veg/payments", Color(0xFFDDEFE0)), Tile("👤", "Customer account", "/veg/payments#account", Color(0xFFDDEBF7)),
            Tile("📕", "Dues", "/veg/dues", Color(0xFFFBE0E0)), Tile("⛔", "Credit stopped buying", "/veg/credit-stopped", Color(0xFFF9DADA)),
            Tile("🌾", "Farmer payments", "/veg/farmer-payments", Color(0xFFE6F0DA)), Tile("⛽", "Vehicle rent", "/veg/vehicle-rent", Color(0xFFFFE8D6)),
            Tile("💸", "Expenses", "/veg/expenses", Color(0xFFEFE7E3)), Tile("🧺", "Trays", "/veg/trays", Color(0xFFE6DDF3))),
        "Patti" to listOf(Tile("🛒", "Purchase & Patti", "/veg/pattis", Color(0xFFDDEFE0)), Tile("📄", "Farmer Patti", "/veg/farmer-patti", Color(0xFFDDEBF7)),
            Tile("⏳", "Pending Pattis", "/veg/pending-pattis", Color(0xFFFFE8D6)), Tile("💲", "Patti rate fixing", "/veg/rate-fixing", Color(0xFFF8E0EA)),
            Tile("📚", "All Pattis", "/veg/all-pattis", Color(0xFFEFE7E3)), Tile("✂", "Split Patti report", "/veg/split-pattis", Color(0xFFF3E6DA)), Tile("✅", "Farmer Patti status", "/veg/farmer-status", Color(0xFFDDF1F3))),
        "Stock" to listOf(Tile("🏬", "Stock & batches", "/veg/stock", Color(0xFFEFE7E3)), Tile("⚖", "Stock balance", "/veg/stock-balance", Color(0xFFDDEBF7)),
            Tile("🗑", "Wastage", "/veg/wastage", Color(0xFFFBE0E0))),
        "Reports" to listOf(Tile("📋", "Daily summary", "/veg/daily-summary", Color(0xFFDDF1EC)), Tile("🏪", "Vyapari daily status", "/veg/vyapari-daily", Color(0xFFFFE8D6)), Tile("🔎", "Customer statement", "/veg/customer-statement", Color(0xFFDDEBF7)),
            Tile("👥", "Vyapari status", "/veg/vyapari-status", Color(0xFFEDE1F3)), Tile("🧾", "Farmer statement", "/veg/farmer-statement", Color(0xFFDDEFE0)),
            Tile("🏦", "All farmers balance", "/veg/farmer-summary", Color(0xFFE6F0DA)), Tile("💵", "Collection report", "/veg/collection-report", Color(0xFFDDF1EC)),
            Tile("📊", "Owner sales report", "/veg/owner-sales", Color(0xFFF8E0EA)), Tile("📉", "Reports", "/veg/reports", Color(0xFFE3E7EA))),
    )
    fun allowed(path: String) = vm.rights != null && pageOf(path.substringBefore('#'))?.let { vm.mayOpen(it) } == true
    fun native(path: String) = path == "/veg/payments#account" || path in NATIVE_OF
    fun open(t: Tile) { vm.error = ""; if (t.path == "/veg/payments#account") { vm.paymentTab = 1; vm.screen = "payment" } else { vm.paymentTab = 0; vm.openNative(t.path) } }
    val shown = sections.map { (name, ts) -> name to ts.filter { allowed(it.path) } }.filter { it.second.isNotEmpty() }
    Scaffold(containerColor = Mint, topBar = {
        Row(Modifier.fillMaxWidth().background(DeepGreen).padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(44.dp); Spacer(Modifier.width(12.dp))
            Text("Gate Krishnan & Son", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            Text(vm.rights?.name?.ifBlank { null } ?: vm.username, color = Color(0xFFB7DCC4), fontSize = 15.sp, maxLines = 1)
            Spacer(Modifier.width(12.dp))
            LangToggle(); Spacer(Modifier.width(12.dp))
            // the printer's state takes the room left (cut short in Tamil), so the buttons never wrap
            Text(vm.printerState, Modifier.weight(1f), color = Color(0xFFB7DCC4), fontSize = 14.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            TextButton({ vm.refresh() }) { Text(if (vm.busy) "Loading…" else "↻ Refresh", color = Color.White, maxLines = 1, softWrap = false) }
            TextButton({ vm.signOut() }) { Text("Sign out", color = Color.White, maxLines = 1, softWrap = false) }
        }
    }) { pad ->
        // the web's menu on the left (every Vegetables page this login has on the web, opened as on the web); the day's work as tiles on the right
        Row(Modifier.padding(pad).fillMaxSize()) {
        WebRail(vm, Modifier.width(290.dp).fillMaxHeight())
        PullRefresh(vm.refreshing, { vm.pullRefresh() }, Modifier.weight(1f).fillMaxHeight()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ErrorLine(vm.error)
            if (vm.rights == null) Text("Loading the menu…", color = Color.Gray)
            if (vm.allClosed()) OutOfHours(vm.rights!!.access)
            Text("🖨 = prints on the Sunmi printer", fontSize = 14.sp, color = Color(0xFF4A5A50))
            shown.forEach { (name, ts) ->
                Text(tr(name).uppercase(), fontWeight = FontWeight.Bold, color = DeepGreen, fontSize = 15.sp, letterSpacing = 0.5.sp, modifier = Modifier.padding(top = 6.dp))
                ts.chunked(6).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { t ->
                            Card(Modifier.weight(1f).height(118.dp).clickable { open(t) }, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = t.color), elevation = CardDefaults.cardElevation(1.dp)) {
                                Box(Modifier.fillMaxSize()) {
                                    Column(Modifier.fillMaxSize().padding(8.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                        Text(t.icon, fontSize = 34.sp)
                                        Spacer(Modifier.height(4.dp))
                                        val pg = pageOf(t.path)
                                        Text(if (Lang.ta && pg != null && pg.en == t.title) pg.ta else t.title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = DeepGreen, maxLines = 2,
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center, lineHeight = 18.sp)
                                    }
                                    if (native(t.path)) Text("🖨", Modifier.align(Alignment.TopEnd).padding(6.dp), fontSize = 14.sp)
                                }
                            }
                        }
                        repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
            // the signed-in user's own work of today
            Card(Modifier.fillMaxWidth().padding(top = 8.dp).clickable { vm.error = ""; vm.screen = "report" }, shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("📊", fontSize = 30.sp)
                    Column(Modifier.weight(1f)) { Text("My report", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = DeepGreen); Text("Today's work: print or view", fontSize = 15.sp, color = Color(0xFF4A5A50)) }
                    Text("🖨", fontSize = 16.sp)
                }
            }
        }
        }
        }
    }
}

/** The web's OutOfHours notice: outside office hours, and no menu enabled for home access. */
@Composable
fun OutOfHours(a: Access) {
    val days = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF3E0))) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Access denied"), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB71C1C))
            Text(tr("This menu is open during your office hours only. Outside them only the menus your administrator enabled for home access are open."), fontSize = 16.sp)
            Text(tr("Office hours") + ": " + a.days.mapNotNull { days.getOrNull(it) }.joinToString(", ") + " · ${a.start}–${a.end} (${a.tz})", fontSize = 15.sp, color = Color(0xFF4A5A50))
        }
    }
}

// ------------------------------------------------------------------ arrival entry
private val QUALITIES = listOf("good" to "Good", "average" to "Average", "poor" to "Poor", "rejected" to "Rejected")

/** + Add Farmer: name, code, phone, place. + Add Customer: name, phone, place (no serial / shop number). */
@Composable
fun AddPartyDialog(kind: String, vm: PosViewModel, onDone: (Party) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }; var phone by remember { mutableStateOf("") }; var place by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val farmer = kind == "supplier"
    AlertDialog(onDismissRequest = onClose, title = { Text(if (farmer) "Add Farmer" else "Add Customer") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            // a farmer has a code; a customer is known by name only (no serial / shop number)
            if (farmer) OutlinedTextField(code, { code = it.uppercase() }, label = { Text("Code") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(phone, { phone = it }, label = { Text("Phone") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            OutlinedTextField(place, { place = it }, label = { Text("Place") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            ErrorLine(err)
        } },
        confirmButton = { TextButton(onClick = {
            if (name.isBlank()) { err = "Enter the name"; return@TextButton }
            busy = true
            scope.launch {
                try { val p = vm.api.addParty(kind, name.trim(), code.trim(), phone.trim(), place.trim()); onDone(p) }
                catch (e: Exception) { err = e.message ?: "Could not add"; busy = false }
            }
        }, enabled = !busy) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ArrivalScreen(vm: PosViewModel) {
    val scope = rememberCoroutineScope()
    val rows = remember { mutableStateListOf(ArrivalRow(1)) }
    var next by remember { mutableStateOf(2L) }
    var note by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<List<String>>(emptyList()) }
    var savedHow by remember { mutableStateOf("submitted for approval") }
    var busy by remember { mutableStateOf(false) }
    // selling from load stock (the Super Admin's switch): each line picks the load line it came from; and the buyers who stopped buying (warned)
    var lsOn by remember { mutableStateOf(false) }
    var lsRows by remember { mutableStateOf<List<LoadStockLine>>(emptyList()) }
    var stopped by remember { mutableStateOf<Pair<Boolean, Map<String, StoppedBuyer>>>(false to emptyMap()) }
    var loadFor by remember { mutableStateOf<Int?>(null) }
    var addFor by remember { mutableStateOf<Pair<String, Int>?>(null) }     // kind, row index
    var editArr by remember { mutableStateOf<EditArrival?>(null) }
    var deletedArr by remember { mutableStateOf<String?>(null) }         // a deleted arrival opened: its panel (who deleted it, Restore)
    var reason by remember { mutableStateOf("") }                          // why a submitted / approved arrival is corrected (optional)
    var arrDate by remember { mutableStateOf(today()) }                    // the arrival's date: may be corrected when editing
    var tab by remember { mutableStateOf(0) }                               // 0 = arrival entry, 1 = box report
    var regDate by remember { mutableStateOf(today()) }                    // the day the register below the form shows
    // layout B, several farmers at once: each farmer section has its farmer at the top and that farmer's vegetables below (one arrival per farmer)
    val sections = remember { mutableStateListOf(FarmerSection(0, null)) }
    var nextSec by remember { mutableStateOf(1L) }
    fun farmerOf(sec: Long) = sections.firstOrNull { it.id == sec }?.farmer
    /** Back to one empty farmer section (after a save, or when editing stops). */
    fun resetSections(farmer: Party? = null): Long { val id = nextSec++; sections.clear(); sections.add(FarmerSection(id, farmer)); return id }
    val snack = remember { SnackbarHostState() }
    val used = rows.filter { it.used }
    val totalMilli = used.sumOf { it.qtyMilli }
    val value = used.sumOf { it.valuePaise }

    /** The next row copies the buyer, farmer and quality of this one while it is still empty, like the web screen. */
    fun carry(i: Int, r: ArrivalRow) {
        val n = rows.getOrNull(i + 1)
        if (n != null && !n.used && n.section == r.section) rows[i + 1] = n.copy(farmer = r.farmer)   // only the section's farmer: quality, buyer, load are chosen on each row (not carried)
    }
    /** A section's farmer changed: every row of it is that farmer's; a load line of another farmer comes off its row. */
    fun setSectionFarmer(sec: Long, p: Party?) {
        val k = sections.indexOfFirst { it.id == sec }; if (k >= 0) sections[k] = sections[k].copy(farmer = p)
        for (j in rows.indices) if (rows[j].section == sec) rows[j] = rows[j].copy(farmer = p).let { x -> if (x.load != null && p != null && x.load.vendorId != p.id) x.copy(load = null, loadUnit = "") else x }
    }
    /** A vegetable chosen with no farmer in its section yet: the farmer is the one who sent its load when only one did. */
    // (user 2026-11-18: nothing is filled by itself; the farmer is chosen by the user)
    fun withLoadFarmer(r: ArrivalRow): ArrivalRow = r.copy(farmer = farmerOf(r.section))
    fun set(i: Int, r00: ArrivalRow, newVeg: Boolean = false) {
        val r0 = r00.copy(farmer = farmerOf(r00.section) ?: r00.farmer)   // every row is its section's farmer's
        // a load line of another vegetable or farmer no longer fits the row
        val r = if (r0.load != null && ((r0.item != null && r0.load.itemId != r0.item.id) || (r0.farmer != null && r0.load.vendorId != r0.farmer.id))) r0.copy(load = null, loadUnit = "") else r0
        rows[i] = r
        // a vegetable on the last row of a section opens the next row of that section
        if (newVeg && rows.getOrNull(i + 1)?.section != r.section) rows.add(i + 1, ArrivalRow(next++, farmer = r.farmer, section = r.section)) else carry(i, r)
    }
    /** The load line's unit for a row: loose (kg of opened bags) when chosen, else what the load line was loaded with. */
    /** The rows above this one on the form (they take from a load line first: a later row that goes over is the one warned). */
    fun above(id: Long): List<ArrivalRow> { val k = rows.indexOfFirst { it.id == id }; return if (k < 0) rows.toList() else rows.take(k) }
    fun lsUnit(r: ArrivalRow): String { val x = r.load ?: return ""; return if (r.loadUnit == "loose" && x.looseMilli > 0) "loose" else x.unit }
    /** Never more than the load lot has left: { box | bag | kg : left } for each box that is over, less what the other rows here take of the same lot. */
    fun lsOver(r: ArrivalRow): Map<String, String> {
        val x = r.load ?: return emptyMap(); val out = mutableMapOf<String, String>(); val others = above(r.id).filter { it.load?.key == x.key }
        fun num(v: String) = v.trim().toDoubleOrNull() ?: 0.0
        fun chk(k: String, left: Double?, used: Double, mine: Double) { if (left == null) return; val lf = maxOf(0.0, Math.round((left - used) * 1000) / 1000.0); if (mine > lf) out[k] = if (lf % 1.0 == 0.0) "${lf.toLong()}" else "$lf" }
        val loose = lsUnit(r) == "loose"
        if (x.boxes > 0) chk("box", x.leftBoxes.toDouble(), others.sumOf { num(it.trays) }, num(r.trays))
        if (x.bags > 0 && !loose) chk("bag", x.leftBags.toDouble(), others.filter { lsUnit(it) != "loose" }.sumOf { num(it.bags) }, num(r.bags))
        if (loose) chk("kg", x.leftLooseMilli / 1000.0, others.filter { lsUnit(it) == "loose" }.sumOf { num(it.qty) }, num(r.qty))
        else if (x.kgMilli > 0 && x.leftMilli != null) chk("kg", x.leftMilli / 1000.0, others.filter { lsUnit(it) != "loose" }.sumOf { num(it.qty) }, num(r.qty))
        return out
    }
    /** What a load line has left for this row: the server's figure less what the other rows of this form take of it (boxes, bags, kg, loose kg). */
    fun lsLeft(x: LoadStockLine, exceptId: Long): List<Pair<String, Double>> {
        val others = above(exceptId).filter { it.load?.key == x.key }
        fun num(v: String) = v.trim().toDoubleOrNull() ?: 0.0
        fun left(v: Double) = maxOf(0.0, Math.round(v * 1000) / 1000.0)
        return buildList {
            if (x.boxes > 0) add("box" to left(x.leftBoxes - others.sumOf { num(it.trays) }))
            if (x.bags > 0) add("bag" to left(x.leftBags - others.filter { lsUnit(it) != "loose" }.sumOf { num(it.bags) }))
            if (x.kgMilli > 0 && x.leftMilli != null) add("kg" to left(x.leftMilli / 1000.0 - others.filter { lsUnit(it) != "loose" }.sumOf { num(it.qty) }))
            if (x.looseMilli > 0) add("kg loose" to left(x.leftLooseMilli / 1000.0 - others.filter { lsUnit(it) == "loose" }.sumOf { num(it.qty) }))
        }
    }
    fun lsLeftText(x: LoadStockLine, exceptId: Long) = lsLeft(x, exceptId).joinToString(" · ") { (w, v) -> (if (v % 1.0 == 0.0) "${v.toLong()}" else "$v") + " " + (if (v != 1.0 && (w == "box" || w == "bag")) (if (w == "box") "boxes" else "bags") else w) }
    /** Something is still left for this row (a line the row already took stays in the list). */
    fun lsHas(x: LoadStockLine, exceptId: Long) = lsLeft(x, exceptId).let { l -> if (l.isEmpty()) x.hasLeft else l.any { it.second > 0 } }
    // ---- GOOD and MUDAKKU lots (as the iMin app): a load line keyed Average or Poor is the Mudakku lot; the row's quality picks the lot
    fun gq(g: String) = g.trim().lowercase().let { if (it == "poor" || it == "average") "poor" else if (it == "good") "good" else "" }
    fun lotOf(x: LoadStockLine) = if (gq(x.grade) == "poor") "mud" else "good"
    fun wantOf(r: ArrivalRow) = when (r.quality) { "good" -> "good"; "poor", "average" -> "mud"; else -> "" }
    fun lotWord(c: String) = if (c == "mud") "MUDAKKU" else "GOOD"
    /** Which farmers' load lines a row may take: every farmer's (user 2026-11-18: a second line of the same vegetable lists the loads of all farmers who sent it,
     *  not only the farmer of the load taken above); an arrival being edited is one farmer's, so only that farmer's. */
    fun fitsFarmer(r: ArrivalRow, x: LoadStockLine) = editArr == null || farmerOf(r.section) == null || x.vendorId == farmerOf(r.section)?.id
    /** The load lines of this vegetable with something left, of every farmer who sent it. */
    fun lotsOf(r: ArrivalRow) = if (r.item == null) emptyList() else lsRows.filter { x -> fitsFarmer(r, x) && x.itemId == r.item.id && (lsHas(x, r.id) || r.load?.key == x.key) }
    /** Under the vegetable: what is left of it in the loads, GOOD and MUDAKKU apart. */
    fun stockByQuality(r: ArrivalRow): String {
        val by = linkedMapOf("good" to LongArray(3), "mud" to LongArray(3))
        lotsOf(r).forEach { x -> val t = by[lotOf(x)]!!; lsLeft(x, r.id).forEach { (w, v) -> when (w) { "box" -> t[0] += v.toLong(); "bag" -> t[1] += v.toLong(); "kg" -> t[2] += Math.round(v) } } }
        fun w(t: LongArray) = listOfNotNull(if (t[0] > 0) "${t[0]} boxes" else null, if (t[1] > 0) "${t[1]} bags" else null, if (t[2] > 0) "${t[2]} kg" else null).joinToString(" · ")
        return by.filter { w(it.value).isNotEmpty() }.map { "${lotWord(it.key)} ${w(it.value)}" }.joinToString("   ")
    }
    /** A load line taken for a row: its vegetable, the farmer when none is chosen, whole or loose, and the quality from the load's grade. */
    fun takeLoad(r: ArrivalRow, x: LoadStockLine): ArrivalRow {
        val item = vm.items.firstOrNull { it.id == x.itemId }; val f = vm.farmers.firstOrNull { it.id == x.vendorId }
        if (farmerOf(r.section) == null && f != null) setSectionFarmer(r.section, f)
        val whole = (if (x.boxes > 0) x.leftBoxes else 0) + (if (x.bags > 0) x.leftBags else 0)
        val q = gq(x.grade)
        return r.copy(load = x, loadUnit = if (whole <= 0 && x.leftLooseMilli > 0 && (x.boxes > 0 || x.bags > 0)) "loose" else "", item = item ?: r.item, code = item?.code ?: r.code,
            farmer = f ?: r.farmer, quality = if (q.isNotEmpty() && r.quality != "rejected") q else r.quality)
    }
    /** A load line picked for a row: another farmer's load moves the row into that farmer's section (one arrival per farmer), made when there is none;
     *  a section whose only vegetable is this row just becomes that farmer's. */
    fun pickLoad(idx: Int, r: ArrivalRow, x: LoadStockLine) {
        val f = vm.farmers.firstOrNull { it.id == x.vendorId }; val cur = farmerOf(r.section)
        if (f == null || cur == null || cur.id == f.id || editArr != null) { set(idx, takeLoad(r, x), newVeg = r.item == null); return }
        if (rows.none { it.section == r.section && it.id != r.id && it.used }) { setSectionFarmer(r.section, f); set(idx, takeLoad(rows[idx], x), newVeg = r.item == null); return }
        val target = sections.firstOrNull { it.farmer?.id == f.id }?.id ?: nextSec++.also { id -> sections.add(FarmerSection(id, f)); rows.add(ArrivalRow(next++, farmer = f, section = id)) }
        val moved = takeLoad(r.copy(section = target, farmer = f), x)
        rows.removeAt(idx)
        // the section it left keeps an empty last row for the next vegetable
        if (rows.none { it.section == r.section && !it.used }) rows.add(rows.indexOfLast { it.section == r.section } + 1, ArrivalRow(next++, farmer = cur, section = r.section))
        val empty = rows.indexOfLast { it.section == target && !it.used }
        rows.add(if (empty >= 0) empty else rows.indexOfLast { it.section == target } + 1, moved)
        if (rows.none { it.section == target && !it.used }) rows.add(rows.indexOfLast { it.section == target } + 1, ArrivalRow(next++, farmer = f, section = target))
        scope.launch { snack.showSnackbar("${r.item?.title ?: "The vegetable"} moved to ${f.name}'s arrival (Farmer ${sections.indexOfFirst { it.id == target } + 1})") }
    }
    /** The quality (or the vegetable) picks the lot: one of the other quality is let go; the only lot of this quality is taken. */
    fun autoLoad(r: ArrivalRow): ArrivalRow {
        if (!lsOn) return r
        val cur = r.load; val want = wantOf(r)
        var x = r
        if (cur != null && (cur.itemId != r.item?.id || (want.isNotEmpty() && lotOf(cur) != want) || (farmerOf(r.section) != null && cur.vendorId != farmerOf(r.section)?.id))) x = x.copy(load = null, loadUnit = "")
        // the lot is never taken by itself: the user picks it (Load invoice · farmer…)
        return x
    }
    fun overText(k: String, lf: String) = when (k) { "box" -> "Only $lf ${if (lf == "1") "box" else "boxes"} left in this lot"; "bag" -> "Only $lf ${if (lf == "1") "bag" else "bags"} left in this lot"; else -> "Only $lf kg left in this lot" }
    fun check(submit: Boolean): String {
        if (used.isEmpty()) return "Add at least one vegetable"
        /** The line as the form shows it: its number inside its farmer section, with the section when there are several farmers. */
        fun lineName(r: ArrivalRow): String {
            val n = rows.filter { it.section == r.section }.indexOfFirst { it.id == r.id } + 1
            val s = sections.indexOfFirst { it.id == r.section } + 1
            return if (sections.size > 1 && s > 0) "Farmer $s, line $n" else "Line $n"
        }
        used.forEach { r -> lsOver(r).entries.firstOrNull()?.let { (key, lf) -> return lineName(r) + ": " + overText(key, lf) } }
        if (stopped.first) used.firstOrNull { it.buyer?.id in stopped.second }?.let { r -> val c = stopped.second[r.buyer!!.id]!!
            return "Credit billing is stopped for ${c.customer}: no bill for ${c.days} days, nothing paid since (owes ${rupeesSign(c.duePaise)}). Collect a payment first." }
        used.forEach { r ->
            val n = lineName(r)
            val q = parseMilli(r.qty) ?: 0L
            when {
                r.item == null -> return "$n: choose the vegetable"
                q <= 0L -> return "$n: enter the kg"
                r.rate.isNotBlank() && parsePaise(r.rate) == null -> return "$n: the price is not an amount"
                r.farmer == null -> return "Choose the farmer of every farmer section, or + Add Farmer"
                r.rejected.isNotBlank() && (parseMilli(r.rejected) ?: Long.MAX_VALUE) > q -> return "$n: the rejected kg is more than the kg"
                submit && r.quality.isBlank() -> return "$n: choose the quality"
            }
        }
        return ""
    }
    fun stopEdit() { editArr = null; reason = ""; arrDate = today(); val sid = resetSections(); rows.clear(); rows.add(ArrivalRow(next++, section = sid)); note = "" }
    /** Fills the form with a saved arrival: every line with its buyer, vegetable, kg, price, farmer, quality, trays, returns, rejected kg and remarks. */
    fun open(a: EditArrival) {
        val farmer = vm.farmers.firstOrNull { it.id == a.vendorId }
        val sid = resetSections(farmer)
        rows.clear()
        a.lines.forEach { l ->
            val item = vm.items.firstOrNull { it.id == l.itemId }
            val allRejected = l.quality == "rejected" && l.rejectedMilli == l.qtyMilli
            rows.add(ArrivalRow(next++, l.lineId, item?.code.orEmpty(), item, kgText(l.qtyMilli), if (l.ratePaise > 0) rateField(l.ratePaise) else "", vm.customers.firstOrNull { it.id == l.customerId }, farmer,
                l.quality, if (l.trays > 0) "${l.trays}" else "", if (l.returns > 0) "${l.returns}" else "", if (l.rejectedMilli > 0 && !allRejected) kgText(l.rejectedMilli) else "", l.remarks,
                bags = if (l.bags > 0) "${l.bags}" else "", traysIssued = if (l.traysIssued > 0) "${l.traysIssued}" else "", cashPayMode = l.cashPayMode,
                load = lsRows.firstOrNull { x -> x.loadId == l.loadId && x.lineId == l.loadLineId }, loadUnit = l.loadUnit, section = sid))
        }
        rows.add(ArrivalRow(next++, farmer = farmer, quality = rows.lastOrNull()?.quality.orEmpty(), section = sid))
        note = a.note; reason = ""; err = ""; saved = emptyList(); arrDate = a.date.ifBlank { today() }; editArr = a
    }
    /** Saves the changes to the arrival being edited: a draft is changed (and may be submitted); a submitted or approved one is corrected with the reason.
     *  When this user may not correct it (only an approver may), the change is sent to the admin as a correction request instead. */
    fun saveEdit(a: EditArrival, submit: Boolean, print: Boolean) {
        val draft = a.status == "draft"
        err = check(submit || !draft); saved = emptyList()
        if (err.isEmpty() && used.map { it.farmer?.id }.distinct().size > 1) err = "An arrival is from one farmer: choose the same farmer on every line"
        if (err.isNotEmpty()) return
        val fid = used.first().farmer!!.id
        busy = true
        scope.launch {
            try {
                val no = if (draft) vm.api.updateArrival(a.id, fid, arrDate, note, used, submit) else vm.api.correctArrival(a.id, fid, arrDate, note, used, reason.trim())
                var msg = if (draft) (if (submit) "${no.ifBlank { a.no }} submitted" else "${no.ifBlank { a.no }} saved as draft") else "Arrival ${no.ifBlank { a.no }} corrected"
                if (print) vm.printer.printDoc(if (draft && !submit) "ARRIVAL (DRAFT)" else "ARRIVAL", arrivalSlip(no.ifBlank { a.no }, arrDate, used), vm.paperPx)?.let { e -> msg += " (not printed: $e)" }
                saved = listOf(no.ifBlank { a.no }); savedHow = if (draft) (if (submit) "submitted for approval" else "saved as draft") else "corrected"
                launch { snack.say(msg) }
                stopEdit()
            } catch (e: ApiError) {
                if (e.status == 403 && !draft) {
                    // not an approver: ask the admin to make the change, with what it should become
                    try {
                        val want = used.joinToString("; ") { r -> "${r.item?.title} ${r.qty} kg" + (if (r.rate.isNotBlank()) " @ ${r.rate}" else "") + (r.buyer?.let { b -> " → " + b.name } ?: "") }
                        vm.api.askArrivalCorrection(a.id, (reason.trim().ifBlank { "Correct" } + (if (arrDate != a.date) " · date ${arrDate}" else "") + " · Change to: " + want).take(480))
                        launch { snack.say("Only an approver can correct ${a.no}: your change is sent to the admin") }
                        stopEdit()
                    } catch (x: Exception) { err = x.message ?: "Could not send the request" }
                } else err = e.message.orEmpty()
            } catch (e: Exception) { err = e.message ?: "Could not save" }
            busy = false
        }
    }
    fun save(submit: Boolean, print: Boolean = false) {
        editArr?.let { saveEdit(it, submit, print); return }
        err = check(submit); saved = emptyList()
        if (err.isNotEmpty()) return
        val groups = used.groupBy { it.farmer!!.id }
        busy = true
        scope.launch {
            val made = mutableListOf<String>()
            val done = mutableSetOf<String>()
            val cashMade = mutableListOf<String>(); val cashNotes = mutableListOf<String>()
            val slips = mutableListOf<List<RLine>>()
            try {
                for ((fid, list) in groups) {
                    val no = vm.api.saveArrival(fid, arrDate, note, list, submit)
                    made.add(no); done.add(fid); cashMade += vm.api.lastCashBills; if (vm.api.lastCashNote.isNotBlank()) cashNotes += vm.api.lastCashNote
                    slips.add(arrivalSlip(no, arrDate, list))
                }
                saved = made; savedHow = if (submit) "submitted for approval" else "saved as draft"
                if (cashNotes.isNotEmpty()) err = cashNotes.joinToString(" ")
                var msg = if (submit) "${made.joinToString(", ")} submitted" else "${made.joinToString(", ")} saved as draft"
                if (cashMade.isNotEmpty()) { msg += " · CASH BILL ${cashMade.joinToString(", ")} made"; savedHow += " · CASH BILL ${cashMade.joinToString(", ")} made" }
                if (print) { slips.forEach { vm.printer.printDoc(if (submit) "ARRIVAL" else "ARRIVAL (DRAFT)", it, vm.paperPx)?.let { e -> msg += " (not printed: $e)" } } }
                launch { snack.say(msg) }
                val sid = resetSections(); rows.clear(); rows.add(ArrivalRow(next++, section = sid)); note = ""   // ready for the next farmers
            } catch (e: Exception) {
                // farmers already saved come off the form; the rest stay to try again
                val keep = rows.filter { !(it.used && it.farmer?.id in done) }
                rows.clear(); rows.addAll(keep)
                sections.removeAll { s -> s.farmer?.id in done }
                if (sections.isEmpty()) resetSections()
                sections.forEach { s -> if (rows.none { it.section == s.id && !it.used }) rows.add(ArrivalRow(next++, farmer = s.farmer, section = s.id)) }
                saved = made
                err = (if (made.isNotEmpty()) "Saved ${made.joinToString(", ")}. " else "") + (e.message ?: "Could not save")
            }
            busy = false
        }
    }
    val formScroll = rememberScrollState()   // an arrival opened from the register below scrolls the screen back up to the form
    Frame(vm, "📥 Arrival entry", 1280.dp, scroll = formScroll, bottom = if (tab != 0) null else ({
        Surface(shadowElevation = 8.dp, color = Color.White) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f)) {
                    // the totals as the web's bar: kg, then boxes, bags, trays issued and returned (only those typed)
                    fun sumOf(f: (ArrivalRow) -> String) = used.sumOf { f(it).trim().toIntOrNull() ?: 0 }
                    Text("${used.size} vegetables · ${kgText(totalMilli)} kg" + listOf(sumOf { it.trays } to "boxes", sumOf { it.bags } to "bags", sumOf { it.traysIssued } to "trays issued", sumOf { it.returns } to "trays returned")
                        .filter { it.first > 0 }.joinToString("") { " · ${it.first} ${it.second}" }, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                    if (used.any { it.qtyMilli <= 0 }) Text("Enter the Total kg on every line: the value is kg × price per kg", fontSize = 14.sp, color = Color(0xFFC62828))
                    if (value > 0) Text("Value ${rupeesSign(value)}", fontSize = 15.sp, color = Color.Gray)
                    if (editArr == null && used.map { it.farmer?.id }.distinct().size > 1) Text("${used.map { it.farmer?.id }.distinct().size} farmers → one arrival each", fontSize = 15.sp, color = Color(0xFF1B6B45))
                }
                val ea = editArr
                if (ea != null && ea.status != "draft") {
                    OutlinedButton({ save(false) }, enabled = !busy, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(12.dp)) { Text("Save correction", fontSize = 16.sp) }
                    BigButton(if (busy) "Saving…" else "🖨  Save & Print", !busy) { save(false, true) }
                } else {
                    OutlinedButton({ save(false) }, enabled = !busy, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(12.dp)) { Text("Save as draft", fontSize = 16.sp) }
                    OutlinedButton({ save(true) }, enabled = !busy, modifier = Modifier.height(56.dp), shape = RoundedCornerShape(12.dp)) { Text("Submit arrival", fontSize = 16.sp) }
                    BigButton(if (busy) "Saving…" else "🖨  Submit & Print", !busy) { save(true, true) }
                }
            }
        }
    })) { _ ->
        // no Box report tab here (the Arrival register has the Box statement)
        if (saved.isNotEmpty()) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFD9F2E1))) {
            Text("✓ " + saved.joinToString(", ") + " " + savedHow, Modifier.padding(12.dp), fontWeight = FontWeight.SemiBold, color = Color(0xFF0F5132))
        }
        // an arrival tapped in the register below opens here: the screen scrolls back up to the form
        LaunchedEffect(editArr?.id) { if (editArr != null) { kotlinx.coroutines.delay(150); formScroll.animateScrollTo(0) } }
        editArr?.let { a -> EditBanner("Editing arrival ${a.no} (${a.status}): change any field, then " + if (a.status == "draft") "save or submit" else "Save correction", { stopEdit() }) }
        // the arrival's approval work, as on the web's arrival page: Approve, Save kg & prices, Undo approval, Ask for correction, Answer the counter,
        // Send trays to farmer, Bill / Patti, History (and Restore for a deleted one). The kg and prices typed below go with Approve.
        (editArr?.takeIf { it.status != "draft" }?.id ?: deletedArr)?.let { aid ->
            ArrivalActionPanel(vm, aid, correcting = editArr != null,
                prices = { rows.filter { it.lineId.isNotBlank() && (it.rate.isNotBlank() || it.qty.isNotBlank()) }.associate { it.lineId to (it.rate.trim() to it.qty.trim()) } },
                onChanged = { info, msg ->
                    scope.launch { snack.say(msg) }
                    when {
                        info == null -> { stopEdit(); deletedArr = null }
                        info.live && deletedArr != null -> { deletedArr = null; scope.launch { try { open(vm.api.arrivalEntry(aid)) } catch (_: Exception) {} } }
                        info.live -> scope.launch { try { open(vm.api.arrivalEntry(aid)) } catch (_: Exception) {} }
                    }
                }, onCorrect = {})
            if (deletedArr != null) TextButton({ deletedArr = null }) { Text("Close") }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // the arrival date, as on the web: today by default, an earlier day may be chosen (the server checks who may key in an earlier day); corrected too when editing
            val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            fun shift(by: Int) = f.format(java.util.Calendar.getInstance().apply { time = f.parse(arrDate) ?: Date(); add(java.util.Calendar.DAY_OF_MONTH, by) }.time)
            Text("Arrival date", fontSize = 15.sp, color = Color.Gray)
            OutlinedButton({ arrDate = shift(-1) }) { Text("◀") }
            Text(arrDate.split("-").reversed().joinToString("/"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
            OutlinedButton({ arrDate = shift(1) }, enabled = arrDate < today()) { Text("▶") }
        }
        // several farmers at once: one section per farmer, its farmer at the top and its vegetables below
        val line = Color(0xFF7FA58C)
        sections.toList().forEachIndexed { si, sec ->
        val secUsed = rows.count { it.section == sec.id && it.used }
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).border(1.5.dp, if (sec.farmer == null) Color(0xFFC62828) else line, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFFFFB74D)).padding(horizontal = 10.dp, vertical = 4.dp)) { Text("Farmer ${si + 1}", fontWeight = FontWeight.Bold, color = Color(0xFF4A2A00)) }
            FarmerChoice(vm, null, sec.farmer, Modifier.width(440.dp)) { setSectionFarmer(sec.id, it) }
            OutlinedButton({ addFor = "supplier" to sec.id.toInt() }) { Text("+ Add Farmer") }
            Spacer(Modifier.weight(1f))
            Text(if (sec.farmer == null) "Choose the farmer" else "$secUsed vegetables of ${sec.farmer.name}", fontSize = 15.sp, color = if (sec.farmer == null) Color(0xFFC62828) else Color.Gray)
            if (sections.size > 1 && editArr == null) TextButton({ rows.removeAll { it.section == sec.id }; sections.remove(sec) }) { Text("✕ Remove", color = Color(0xFFC62828)) }
        }
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.5.dp, line, RoundedCornerShape(10.dp))) {
        rows.forEachIndexed { i, r ->
            if (r.section != sec.id) return@forEachIndexed
            val pos = rows.take(i + 1).count { it.section == sec.id }
            val last = rows.getOrNull(i + 1)?.section != sec.id && !r.used
            if (pos > 1) HorizontalDivider(thickness = 1.5.dp, color = line)
            val ov = lsOver(r)
            Column(Modifier.fillMaxWidth().background(if (last) Color(0xFFEAF3EC) else if (pos % 2 == 1) Color.White else Color(0xFFF2F7F3))) {
                Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        // the row number in a green box, like a table's first column
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(DeepGreen), contentAlignment = Alignment.Center) { Text("$pos", color = Color.White, fontWeight = FontWeight.Bold) }
                        // the farmer is chosen once at the top (layout B): the row is code, vegetable, boxes, bags, kg, price, buyer
                        CodeField(r.code, vm.items, Modifier.width(80.dp)) { x, hit -> if (hit != null) set(i, withLoadFarmer(r.copy(item = hit, code = x)), newVeg = r.item == null) else rows[i] = if (x.isEmpty()) r.copy(code = "", item = null) else r.copy(code = x) }
                        VegChooser(vm, r.item, Modifier.weight(1.3f)) { set(i, autoLoad(withLoadFarmer(r.copy(item = it, code = it.code))), newVeg = true) }
                        // boxes, bags and the total kg, typed as they are (as the web: no kg per box)
                        Num("Boxes", r.trays, Modifier.width(80.dp), decimal = false) { rows[i] = r.copy(trays = it) }
                        Num("Bags", r.bags, Modifier.width(76.dp), decimal = false) { rows[i] = r.copy(bags = it) }
                        Num("Total kg", r.qty, Modifier.width(96.dp)) { rows[i] = r.copy(qty = it) }
                        Num("Price ₹", r.rate, Modifier.width(100.dp)) { rows[i] = r.copy(rate = it) }
                        Picker("Buyer", r.buyer?.label().orEmpty(), vm.customers, { it.label() }, Modifier.weight(1f)) { set(i, r.copy(buyer = it)) }
                        TextButton({ addFor = "customer" to i }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(36.dp)) { Text("＋", fontSize = 22.sp) }
                        // the value is Total kg × price per kg (as the web and the server): with boxes, bags or a price but no kg, ask for the kg
                        val noKg = r.item != null && r.qtyMilli <= 0 && (r.trays.isNotBlank() || r.bags.isNotBlank() || r.rate.isNotBlank())
                        Text(if (noKg) "Enter Total kg" else if (r.valuePaise > 0) rupees(r.valuePaise) else "–", Modifier.width(100.dp), fontWeight = FontWeight.SemiBold,
                            textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 2, fontSize = if (noKg) 13.sp else 16.sp, color = if (noKg) Color(0xFFC62828) else Color.Unspecified, lineHeight = 15.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(30.dp))
                        QUALITIES.forEach { (k, t) -> FilterChip(r.quality == k, { set(i, autoLoad(r.copy(quality = if (r.quality == k) "" else k))) }, { Text(t) }) }
                        Num("Trays issued", r.traysIssued, Modifier.width(120.dp), decimal = false) { rows[i] = r.copy(traysIssued = it) }
                        Num("Trays returned", r.returns, Modifier.width(130.dp), decimal = false) { rows[i] = r.copy(returns = it) }
                        Num("Rejected kg", r.rejected, Modifier.width(120.dp)) { rows[i] = r.copy(rejected = it) }
                        // no buyer: a CASH BILL (paid now) and how it is paid; it is billed as soon as the arrival is submitted
                        Box {
                            var open by remember { mutableStateOf(false) }
                            OutlinedButton({ open = true }, enabled = r.buyer == null, shape = RoundedCornerShape(10.dp)) {
                                Text(if (r.buyer != null) "Bill to the buyer" else if (r.cashPayMode.isBlank()) "Bill later" else "CASH BILL · " + r.cashPayMode.uppercase(), maxLines = 1); Text(" ▾") }
                            DropdownMenu(open, { open = false }) {
                                DropdownMenuItem({ Text("Bill later") }, { rows[i] = r.copy(cashPayMode = ""); open = false })
                                listOf("cash" to "Cash", "upi" to "UPI", "bank" to "Bank", "other" to "Other").forEach { (v, t) -> DropdownMenuItem({ Text("CASH BILL · $t") }, { rows[i] = r.copy(cashPayMode = v); open = false }) }
                            }
                        }
                        Spacer(Modifier.weight(1f))   // no Remarks box on a row: an arrival being edited keeps each row's saved remark
                        if (!last) TextButton({ if (rows.count { it.section == r.section } > 1) rows.removeAt(i) else rows[i] = ArrivalRow(r.id, farmer = r.farmer, section = r.section) }) { Text("✕", fontSize = 18.sp) }
                    }
                    // selling from load stock: the load line this vegetable came from (picking it sets the vegetable and the farmer)
                    if (lsOn) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Spacer(Modifier.width(30.dp))
                        val x = r.load
                        OutlinedButton({ loadFor = i }, enabled = r.item != null || lsRows.isNotEmpty(), shape = RoundedCornerShape(10.dp)) {
                            Text(if (x != null) lotWord(lotOf(x)) + " · " + (if (x.old) (if (x.ageDays == 1) "Yesterday's · " else "${x.ageDays} days old · ") else "") + "${listOf(x.farmerCode, x.farmer).filter { it.isNotBlank() }.joinToString(" ")} · ${x.no}${if (x.loadNo.isNotBlank()) " (${x.loadNo})" else ""} · ${lsLeftText(x, r.id)} left"
                                else if (r.item == null) "Load invoice · farmer…" else "Load invoice · farmer…", maxLines = 1, color = if (x?.old == true) Color(0xFFC62828) else Color.Unspecified); Text(" ▾") }
                        if (x != null && x.looseMilli > 0 && (x.unit == "bag" || x.unit == "box")) {
                            FilterChip(r.loadUnit != "loose", { rows[i] = r.copy(loadUnit = "") }, { Text(if (x.unit == "box") "Whole boxes" else "Whole bags") })
                            FilterChip(r.loadUnit == "loose", { rows[i] = r.copy(loadUnit = "loose") }, { Text(if (x.unit == "box") "Loose kg (opened boxes)" else "Loose kg (opened bags)") })
                        }
                        // no load line chosen yet: what is left of this vegetable in the loads, GOOD and MUDAKKU apart
                        if (x == null && r.item != null) stockByQuality(r).let { t -> Text(if (t.isEmpty()) "No load has this vegetable left" else "Load stock: $t", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (t.isEmpty()) Color(0xFFC62828) else Color(0xFF1B6B45)) }
                        if (x != null) Text(when (lsUnit(r)) { "loose" -> "Total kg is taken from the loose kg"; "bag" -> "Enter the bags: they are taken from the load"; "kg" -> "The kg is taken from the load"; else -> "Enter the boxes: they are taken from the load" }, fontSize = 13.sp, color = Color.Gray)
                    }
                    if (ov.isNotEmpty()) Text(ov.entries.joinToString(" · ") { (k, lf) -> overText(k, lf) }, color = Color(0xFFC62828), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 38.dp))
                    r.buyer?.let { b -> stopped.second[b.id]?.let { c -> Text(if (stopped.first) "Credit billing is stopped for ${c.customer}: no bill for ${c.days} days, nothing paid since (owes ${rupeesSign(c.duePaise)}). Collect a payment first."
                        else "HIGH ALERT: ${c.customer} stopped buying: no bill for ${c.days} days, nothing paid since (owes ${rupeesSign(c.duePaise)}).", color = Color(0xFFC62828), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 38.dp)) } }
                }
            }
        }
        }
        OutlinedButton({ val k = rows.indexOfLast { it.section == sec.id }; rows.add(k + 1, ArrivalRow(next++, farmer = sec.farmer, section = sec.id)) }) { Text("+ Add vegetable") }
        }
        // another farmer's arrival on the same screen (saved together: one arrival per farmer)
        if (editArr == null) Button({ val id = nextSec++; sections.add(FarmerSection(id, null)); rows.add(ArrivalRow(next++, section = id)) },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00)), shape = RoundedCornerShape(10.dp)) { Text("+ Add another farmer", fontSize = 17.sp) }
        Text("Choose the farmer at the top of each farmer section (+ Add another farmer for more farmers at once), then each vegetable: boxes, bags, total kg and price, then the buyer (or leave it empty: the vegetable then goes into stock, for a Retail bill, Billing or the farmer's Patti), quality, trays issued, trays returned, rejected kg and payment. With no buyer, Payment can make it a CASH BILL: it is billed (paid now) as soon as you submit. The next row opens with the same farmer. One arrival is made for each farmer when you save.",
            fontSize = 15.sp, color = Color.Gray)
        ErrorLine(err)
        // the register of the day right under the form: every arrival saved stays in view, and a tap opens it in the form above to change it
        LaunchedEffect(arrDate) { regDate = arrDate }
        LaunchedEffect(editArr?.id, saved, vm.refreshTick) {
            try { val (on, ls) = vm.api.loadStock(editArr?.id.orEmpty()); lsOn = on; lsRows = ls } catch (_: Exception) {}
            try { val (on, list) = vm.api.stoppedBuyers(); stopped = on to list.associateBy { it.customerId } } catch (_: Exception) {}
        }
        loadFor?.let { idx -> rows.getOrNull(idx)?.let { r ->
            val want = wantOf(r)
            val opts = lsRows.filter { (r.item == null || it.itemId == r.item.id) && fitsFarmer(r, it) && (lsHas(it, r.id) || r.load?.key == it.key)
                    && (want.isEmpty() || lotOf(it) == want || r.load?.key == it.key) }
                .sortedWith(compareBy<LoadStockLine> { if (it.vendorId == farmerOf(r.section)?.id) 0 else 1 }.thenBy { it.old }.thenByDescending { it.date }.thenBy { if (lotOf(it) == "good") 0 else 1 })
            AlertDialog(onDismissRequest = { loadFor = null }, confirmButton = { TextButton({ loadFor = null }) { Text("Close") } },
                title = { Text(if (r.item != null) "Load invoice · farmer: ${r.item.title}" else "Load invoice · farmer") },
                text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (opts.isEmpty()) Text("No load has this vegetable left", color = Color(0xFFC62828))
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                        items(opts.size) { k -> val x = opts[k]
                            Row(Modifier.fillMaxWidth().clickable {
                                loadFor = null
                                pickLoad(idx, r, x)
                            }.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                VegThumb(vm, x.itemId, 44.dp)
                                Column {
                                Row(verticalAlignment = Alignment.CenterVertically) { LotTag(lotOf(x) == "mud"); if (x.grade.isNotBlank()) Text("  ${x.grade}", fontSize = 13.sp, color = Color.Gray) }
                                Text((if (x.old) (if (x.ageDays == 1) "Yesterday's · " else "${x.ageDays} days old · ") else "") + "${listOf(x.farmerCode, x.farmer).filter { it.isNotBlank() }.joinToString(" ")} · ${x.no}${if (x.loadNo.isNotBlank()) " (${x.loadNo})" else ""}" +
                                    (if (r.item == null) " · " + (vm.items.firstOrNull { it.id == x.itemId }?.title ?: "") else ""), fontWeight = FontWeight.Bold, color = if (x.old) Color(0xFFC62828) else Color.Unspecified)
                                Text("${lsLeftText(x, r.id)} left", color = Color(0xFF1B6B45), fontSize = 14.sp)
                                }
                            }
                            HorizontalDivider()
                        }
                    }
                    if (r.load != null) TextButton({ rows[idx] = r.copy(load = null, loadUnit = ""); loadFor = null }) { Text("No load line") }
                } })
        } }
        // the Arrival register asked to open one (to finish a draft or correct it)
        // (cleared only after it is fetched: clearing it first restarts this effect and cancels the call)
        LaunchedEffect(vm.openArrival) {
            val id = vm.openArrival ?: return@LaunchedEffect
            busy = true; err = ""
            try { val a = vm.api.arrivalEntry(id); if (a.status == "cancelled") { stopEdit(); deletedArr = a.id } else { deletedArr = null; open(a) } }
            catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = e.message ?: "Could not open the arrival" }
            busy = false; vm.openArrival = null
        }
        ArrivalRegister(vm, regDate, { regDate = it }, reload = !busy, editingId = editArr?.id) { id ->
            busy = true; err = ""
            scope.launch {
                try { val a = vm.api.arrivalEntry(id); if (a.status == "cancelled") { stopEdit(); deletedArr = a.id } else { deletedArr = null; open(a) } }
                catch (e: Exception) { err = e.message ?: "Could not open the arrival" }
                busy = false
            }
        }
        Spacer(Modifier.height(8.dp))
    }
    addFor?.let { (kind, idx) ->
        AddPartyDialog(kind, vm, onDone = { p ->
            if (kind == "customer") { vm.customers = (vm.customers + p).sortedBy { it.name }; rows.getOrNull(idx)?.let { set(idx, it.copy(buyer = p)) } }
            else { vm.farmers = (vm.farmers + p).sortedBy { it.name }; setSectionFarmer(idx.toLong(), p) }
            addFor = null
        }, onClose = { addFor = null })
    }
}

// ------------------------------------------------------------------ order bill
@Composable
fun OrderBillScreen(vm: PosViewModel) = Frame(vm, "📝 Order bill") { snack ->
    val scope = rememberCoroutineScope()
    var customer by remember { mutableStateOf<Party?>(null) }
    var old by remember { mutableStateOf(0L) }
    val rows = remember { mutableStateListOf(OrderRow(1), OrderRow(2), OrderRow(3)) }
    var next by remember { mutableStateOf(4L) }
    var less by remember { mutableStateOf("") }
    var paid by remember { mutableStateOf("") }
    var payKind by remember { mutableStateOf("credit") }
    var mode by remember { mutableStateOf("cash") }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var requestId by remember { mutableStateOf(Api.newRequestId()) }
    var editRef by remember { mutableStateOf<Pair<EditBill, String>?>(null) }   // the saved order bill being corrected, and the reason
    var billsOpen by remember { mutableStateOf(false) }
    fun reset() { customer = null; old = 0; rows.clear(); repeat(3) { rows.add(OrderRow(next++)) }; less = ""; paid = ""; payKind = "credit"; mode = "cash"; requestId = Api.newRequestId(); editRef = null }
    // a saved order bill opened for editing (from Today's bills): fill the form with it
    LaunchedEffect(vm.orderEdit) {
        val (b, reason) = vm.orderEdit ?: return@LaunchedEffect
        reset()
        customer = vm.customers.firstOrNull { it.id == b.customerId }
        // the customer's balance now (the list loaded at sign-in can be old), less what this bill still owes. vm.orderEdit is cleared only after this:
        // clearing it first restarts this effect and cancels the call, and the old balance of sign-in was shown.
        val due = customer?.let { c -> try { vm.api.customerDue(c.id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { c.duePaise ?: 0L } }
        vm.orderEdit = null
        if (due != null) old = maxOf(0L, due - (b.totalPaise - b.paidPaise))
        rows.clear()
        b.lines.forEach { l -> val itm = vm.items.firstOrNull { x -> x.id == l.itemId }; rows.add(OrderRow(next++, itm?.code.orEmpty(), itm, kgText(l.qtyMilli), rateField(l.ratePaise))) }
        rows.add(OrderRow(next++))
        less = if (b.lessPaise > 0) rateField(b.lessPaise) else ""
        payKind = "credit"   // money received on the bill stays as it is
        editRef = b to reason
    }
    if (billsOpen) BillsDialog(vm) { billsOpen = false }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        editRef?.let { (b, _) -> Box(Modifier.weight(1f)) { EditBanner("Editing bill ${b.no}: change the vegetables, kg, rate or less, then Save. It keeps the number ${b.no}; the customer and money received stay.") { reset() } } } ?: Spacer(Modifier.weight(1f))
        OutlinedButton({ billsOpen = true; vm.loadTodayBills() }, Modifier.height(48.dp)) { Text("📋 Today's bills") }
    }
    val veg = rows.sumOf { it.amountPaise }
    val lessP = parsePaise(less) ?: 0L
    val total = (veg - lessP).coerceAtLeast(0)
    // the shop's CASH BILL customer (shop no. CASH): paid in full now, no old balance (as on the web)
    val cashParty = customer?.shopNo?.uppercase() == "CASH"
    val pay = if (cashParty && editRef == null) "full" else payKind
    val oldShown = if (cashParty) 0L else old
    val paidP = when (pay) { "full" -> total; "part" -> parsePaise(paid) ?: 0L; else -> 0L }
    fun save(print: Boolean) {
        val used = rows.filter { it.item != null }
        err = when {
            customer == null -> "Choose the customer (Viyabari)"
            pay == "part" && paidP <= 0 -> "Enter the amount paid now (a part payment)"
            used.isEmpty() -> "Add at least one vegetable"
            used.any { (parseMilli(it.qty) ?: 0L) <= 0L } -> "Enter the kgs for every vegetable"
            used.any { (parsePaise(it.rate) ?: 0L) <= 0L } -> "Enter the rate for every vegetable"
            lessP > veg -> "The less amount is more than the bill"
            editRef != null && total < editRef!!.first.paidPaise -> "The bill cannot be less than the ${rupeesSign(editRef!!.first.paidPaise)} already received on it"
            else -> ""
        }
        if (err.isNotEmpty()) return
        busy = true
        scope.launch {
            try {
                val ed = editRef
                val r = if (ed != null) vm.api.editOrderBill(ed.first.id, used, lessP, ed.second) else vm.api.orderBill(customer!!.id, today(), used, lessP, paidP, mode, requestId)
                var msg = (if (ed != null) "Bill ${r.invoiceNo} corrected" else "Bill ${r.invoiceNo} saved") + " · ${rupeesSign(r.totalPaise)}"
                vm.rememberBill(r.invoiceNo, "order")
                if (print) vm.printer.print(r, vm.paperPx, vm.copies)?.let { msg += " (not printed: $it)" }
                launch { snack.say(msg) }
                reset()
            } catch (e: Exception) { err = e.message ?: "Could not save" }
            busy = false
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(0.66f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (editRef != null) Text("Viyabari: ${customer?.label().orEmpty()}", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
            else Picker("Viyabari (customer)", customer?.label().orEmpty(), vm.customers, { it.label() }) { c ->
                customer = c; old = c.duePaise ?: 0L
                scope.launch { try { val x = vm.api.customerDue(c.id); if (customer?.id == c.id) old = x } catch (_: Exception) {} }   // not a customer chosen before this one
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("#", Modifier.width(24.dp), fontWeight = FontWeight.Bold, color = Color.Gray)
                Text("CODE", Modifier.width(90.dp), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp)
                Text("VEGETABLE", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp)
                Text("KGS", Modifier.width(100.dp), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp)
                Text("RATE", Modifier.width(100.dp), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp)
                Text("VALUE", Modifier.width(96.dp), fontWeight = FontWeight.Bold, color = Color.Gray, fontSize = 15.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            rows.forEachIndexed { i, r ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", Modifier.width(24.dp), fontWeight = FontWeight.Bold)
                    CodeField(r.code, vm.items, Modifier.width(90.dp)) { x, hit ->
                        if (hit != null) { val wasEmpty = r.item == null; rows[i] = r.copy(item = hit, code = x); if (wasEmpty && i == rows.lastIndex) rows.add(OrderRow(next++)) }
                        else rows[i] = if (x.isEmpty()) r.copy(code = "", item = null) else r.copy(code = x)
                    }
                    VegChooser(vm, r.item, Modifier.weight(1f)) {
                        rows[i] = r.copy(item = it, code = it.code); if (i == rows.lastIndex) rows.add(OrderRow(next++))
                    }
                    Num("Kgs", r.qty, Modifier.width(100.dp)) { rows[i] = r.copy(qty = it) }
                    Num("Rate", r.rate, Modifier.width(100.dp)) { rows[i] = r.copy(rate = it) }
                    Text(rupees(r.amountPaise), Modifier.width(96.dp), fontWeight = FontWeight.SemiBold, fontSize = 17.sp, textAlign = androidx.compose.ui.text.style.TextAlign.End)
                }
            }
        }
        Column(Modifier.weight(0.34f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFEAF5EE))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SumRow("Veg. value", rupeesSign(veg))
                    if (!cashParty) SumRow("Old balance", if (customer == null) "—" else rupeesSign(oldShown))
                }
            }
            Num("Less amount", less, Modifier.fillMaxWidth()) { less = it }
            editRef?.let { (b, _) -> SumRow("Received on this bill", rupeesSign(b.paidPaise)) }
            if (cashParty && editRef == null) Text("CASH BILL: paid in full now, no old balance.", fontSize = 14.sp, color = Color(0xFF55655B))
            if (editRef == null && !cashParty) Text("Payment", fontWeight = FontWeight.SemiBold, color = DeepGreen)
            if (editRef == null && !cashParty) listOf("credit" to "Credit bill (pay later)", "full" to "Paid in full", "part" to "Part payment").forEach { (k, t) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (payKind == k) Color(0xFFC8E6C9) else Color.White).clickable { payKind = k }.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(payKind == k, { payKind = k }); Text(t, fontSize = 17.sp, fontWeight = if (payKind == k) FontWeight.Bold else FontWeight.Normal)
                }
            }
            if (pay == "part") Num("Paid now", paid, Modifier.fillMaxWidth()) { paid = it }
            if (pay != "credit") Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { MODES.forEach { m -> FilterChip(mode == m, { mode = m }, { Text(m.uppercase()) }) } }
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Yellow)) {
                Column(Modifier.padding(14.dp)) {
                    Text("Bill amount", fontSize = 15.sp)
                    Text(rupeesSign(total), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                    if (!cashParty) Text("Balance after: ${rupeesSign(oldShown + total - paidP)}", fontSize = 15.sp)
                }
            }
            ErrorLine(err)
            BigButton(if (busy) "Saving…" else "🖨  Save & Print", !busy, Modifier.fillMaxWidth()) { save(true) }
            OutlinedButton({ save(false) }, Modifier.fillMaxWidth().height(48.dp), enabled = !busy, shape = RoundedCornerShape(12.dp)) { Text("Save only") }
        }
    }
}

@Composable
fun SumRow(label: String, value: String) = Row(Modifier.fillMaxWidth()) {
    Text(label, Modifier.weight(1f), fontSize = 16.sp); Text(value, fontWeight = FontWeight.Bold, fontSize = 18.sp)
}

// ------------------------------------------------------------------ trays
/** The arrival slip for one farmer: arrival number, date, farmer, then each vegetable (Tamil name) with kg, price, buyer and trays. */
fun arrivalSlip(no: String, date: String, rows: List<ArrivalRow>): List<RLine> = buildList {
    add(RLine.Row("Arrival", no, true)); add(RLine.Row("Date", date.split("-").reversed().joinToString("/"), true))
    add(RLine.Row("Farmer", rows.first().farmer?.let { listOf(it.shopNo, it.name).filter { s -> s.isNotBlank() }.joinToString(" · ") }.orEmpty(), true)); add(RLine.Rule)
    var kg = 0L; var value = 0L
    rows.forEachIndexed { i, r ->
        kg += r.qtyMilli; value += r.valuePaise
        add(RLine.Row(r.item?.title.orEmpty() + (r.buyer?.let { " → " + it.name } ?: ""), if (r.valuePaise > 0) rupees(r.valuePaise) else "", sl = i + 1))
        add(RLine.Row("   ${kgText(r.qtyMilli)} kg" + (if ((parsePaise(r.rate) ?: 0L) > 0) " × ${rupees(parsePaise(r.rate)!!)}" else "") + (if (r.trays.isNotBlank()) " · ${r.trays} boxes" else "") + (if (r.bags.isNotBlank() && r.bags != "0") " · ${r.bags} bags" else "") + (if (r.traysIssued.isNotBlank() && r.traysIssued != "0") " · ${r.traysIssued} trays issued" else "") + (if (r.returns.isNotBlank() && r.returns != "0") " · ${r.returns} trays returned" else "") + (if (r.quality.isNotBlank()) " · ${r.quality}" else "")))
    }
    add(RLine.Rule); add(RLine.Row("Total ${kgText(kg)} kg", if (value > 0) rupees(value) else "", true))
}

/** The arrival register of a day under the Arrival entry form: one card per arrival (number, farmer, status), its vegetables inside with kg, price and the shop;
 *  a tap opens it in the form above to change it. It loads again after every save (reload turns true when a save ends). */
@Composable
fun ArrivalRegister(vm: PosViewModel, date: String, onDate: (String) -> Unit, reload: Boolean, editingId: String?, onEdit: (String) -> Unit) {
    var list by remember { mutableStateOf<List<ArrivalLine>?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var deleting by remember { mutableStateOf<ArrivalLine?>(null) }
    deleting?.let { a -> DeleteDialog(vm, "arrival", a.id, a.no, vm.ownToday(a.createdBy, a.date), onDone = { vm.toast = it; tick++ }) { deleting = null } }
    LaunchedEffect(date, reload, vm.refreshTick, tick) { if (reload) { err = ""; list = try { vm.api.arrivalsOn(date).filter { it.date.isBlank() || it.date == date } } catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() } } }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val groups = list?.groupBy { it.id }?.values?.toList().orEmpty()
                Column(Modifier.weight(1f)) {
                    Text("Arrival register", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
                    if (groups.isNotEmpty()) Text("Newest first · tap one to change it", fontSize = 14.sp, color = Color.Gray)
                }
                val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
                fun shift(by: Int) = f.format(java.util.Calendar.getInstance().apply { time = f.parse(date) ?: Date(); add(java.util.Calendar.DAY_OF_MONTH, by) }.time)
                OutlinedButton({ onDate(shift(-1)) }) { Text("◀") }
                Text(date.split("-").reversed().joinToString("/"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = DeepGreen)
                OutlinedButton({ onDate(shift(1)) }, enabled = date < today()) { Text("▶") }
            }
            ErrorLine(err)
            // newest first: the arrival just saved is always on top
            val groups = list?.groupBy { it.id }?.values?.toList()?.sortedByDescending { newestKey(it.first()) }
            // the day's totals in one strip: arrivals, kg, boxes, bags, value and drafts waiting
            if (!groups.isNullOrEmpty()) { val all = list.orEmpty(); val drafts = groups.count { it.first().status == "draft" }
                TotalsStrip(listOf(Triple("${groups.size}", "arrivals", false), Triple(kgText(all.sumOf { it.qtyMilli }), "kg", false), Triple("${all.sumOf { it.trays }}", "boxes", false),
                    Triple("${all.sumOf { it.bags }}", "bags", false), Triple(rupees(all.sumOf { it.valuePaise }), "value ₹", false), Triple("$drafts", "drafts", drafts > 0))) }
            when {
                groups == null -> Text("Loading…", color = Color.Gray)
                groups.isEmpty() -> Text("No arrivals on this day.", color = Color.Gray)
                else -> {
                    // a table: one row per vegetable, in the order farmer, vegetable, kg, boxes, bags, price, buyer; each arrival's number and status on its first row
                    val w = listOf(1.15f, 1.6f, 2.1f, 0.8f, 0.7f, 0.6f, 0.95f, 1.7f, 1.05f)
                    val head = Color(0xFF55655B)
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("ARRIVAL", "FARMER", "VEGETABLE", "KG", "BOXES", "BAGS", "PRICE", "BUYER", "STATUS").forEachIndexed { k, t ->
                            Text(t, Modifier.weight(w[k]).padding(start = if (k == 7) 14.dp else 0.dp), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = head, maxLines = 1,
                                textAlign = if (k in 3..6) androidx.compose.ui.text.style.TextAlign.End else androidx.compose.ui.text.style.TextAlign.Start) }
                    }
                    groups.forEachIndexed { gi, g ->
                        val a = g.first(); val mine = a.id == editingId
                        // a row that came in without an Arrival entry (Sales entry, Patti, Receive load) is shown, not opened here
                        val live = a.id.isNotBlank() && a.status !in listOf("cancelled", "discarded", "sales", "patti", "load")
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (mine) Color(0xFFFFE0B2) else if (gi % 2 == 0) Color(0xFFF1F5F2) else Color.White)
                            .border(1.dp, Color(0xFFDCE6DF), RoundedCornerShape(8.dp)).clickable(enabled = live && !mine) { onEdit(a.id) }.padding(horizontal = 10.dp, vertical = 4.dp)) {
                            g.forEachIndexed { li, l ->
                                Row(Modifier.fillMaxWidth().heightIn(min = 36.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(w[0])) {
                                        if (li == 0) { Text(a.no, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1); if (a.time.isNotBlank()) Text(a.time, fontSize = 12.sp, color = Color.Gray, maxLines = 1) }
                                    }
                                    Text(listOf(l.vendorCode, l.farmer).filter { it.isNotBlank() }.joinToString(" "), Modifier.weight(w[1]), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    Row(Modifier.weight(w[2]), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        VegThumb(vm, l.itemId, 28.dp)
                                        Text(vm.items.firstOrNull { x -> x.id == l.itemId }?.title ?: l.item, fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                    }
                                    val end = androidx.compose.ui.text.style.TextAlign.End
                                    Text(kgText(l.qtyMilli), Modifier.weight(w[3]), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = end, maxLines = 1)
                                    Text(if (l.trays > 0) "${l.trays}" else "", Modifier.weight(w[4]), fontSize = 15.sp, textAlign = end, maxLines = 1)
                                    Text(if (l.bags > 0) "${l.bags}" else "", Modifier.weight(w[5]), fontSize = 15.sp, textAlign = end, maxLines = 1)
                                    Text(if (l.ratePaise > 0) rupees(l.ratePaise) else "", Modifier.weight(w[6]), fontSize = 15.sp, textAlign = end, maxLines = 1)
                                    Text(l.buyer.ifBlank { if (l.cashPayMode.isNotBlank()) "CASH BILL" else "stock" }, Modifier.weight(w[7]).padding(start = 14.dp), fontSize = 15.sp, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        color = if (l.buyer.isBlank()) Color.Gray else Color.Unspecified)
                                    Row(Modifier.weight(w[8]), verticalAlignment = Alignment.CenterVertically) {
                                        Text(if (li != 0) "" else if (mine) "editing ✏" else a.status + if (live) " ✏" else "", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                            color = if (mine) Color(0xFF7A3E00) else if (live) Color(0xFF1B6B45) else Color.Gray)
                                        // Delete (the admin; the collector their own of today) or Ask delete: drafts are discarded in the Arrival register
                                        if (li == 0 && live && !mine && a.status != "draft") Text("🗑", Modifier.clickable { deleting = a }.padding(horizontal = 6.dp, vertical = 4.dp), fontSize = 18.sp, color = Color(0xFFC62828))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** The Farmer box of the arrival entry: once the vegetable is chosen, it lists only the farmers who sent a load of that vegetable (last 7 days);
 *  "Show all farmers" opens the whole list (a farmer with no load invoice yet). Before a vegetable is chosen, or when no load has it, every farmer is listed. */
@Composable
fun FarmerChoice(vm: PosViewModel, item: Item?, chosen: Party?, modifier: Modifier = Modifier, onPick: (Party) -> Unit) {
    var open by remember { mutableStateOf(false) }
    var all by remember { mutableStateOf(false) }
    val sent = vm.loadFarmersFor(item)
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    OutlinedButton({ focus.clearFocus(true); all = false; open = true }, modifier.fillMaxWidth(), shape = RoundedCornerShape(10.dp)) {
        Text(chosen?.let { listOf(it.shopNo, it.name).filter { s -> s.isNotBlank() }.joinToString(" · ") } ?: if (sent.isNotEmpty()) "Farmer · ${sent.size}" else "Farmer", Modifier.weight(1f),
            maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = if (chosen == null) Color.Gray else Color.Black)
        Text("▾")
    }
    if (open) {
        var q by remember { mutableStateOf("") }
        val showAll = all || sent.isEmpty()
        val list = (if (showAll) vm.farmers else sent).filter { it.startsWithQuery(q) }
        AlertDialog(onDismissRequest = { open = false }, confirmButton = { TextButton({ open = false }) { Text("Close") } },
            title = { Text(if (showAll || item == null) "Farmer" else "Farmers who sent ${item.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth(), singleLine = true, placeholder = { Text("Search") }, keyboardOptions = NoSuggest)
                    if (sent.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!all, { all = false }, { Text("Sent this vegetable (${sent.size})") })
                        FilterChip(all, { all = true }, { Text("Show all farmers") })
                    } else if (item != null) Text("No load of ${item.title} in the last 7 days: all farmers are listed.", fontSize = 14.sp, color = Color.Gray)
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(list, key = { it.id }) { p ->
                            Text(p.label(), Modifier.fillMaxWidth().clickable { onPick(p); open = false }.padding(vertical = 12.dp), fontSize = 17.sp,
                                fontWeight = if (!showAll || sent.any { it.id == p.id }) FontWeight.SemiBold else FontWeight.Normal)
                            HorizontalDivider()
                        }
                    }
                }
            })
    }
}

/** One farmer's part of the Arrival entry: its id (the rows carry it) and its farmer. */
data class FarmerSection(val id: Long, val farmer: Party?)
