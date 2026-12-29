package com.gatekrishnan.pos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.verticalScroll
import org.json.JSONArray
import org.json.JSONObject

// The web's Masters pages (finance-frontend src/veg/VegMasters.jsx PartyList / PartySheet, ItemList / ItemSheet, Rates, Settings), native.
// Bulk edits (opening balances, credit limits), Excel upload, a farmer's Advance and vegetable pictures stay on the party's / web page.

private fun kindWord(k: String) = when (k) { "customer" -> "customer"; "supplier" -> "farmer"; else -> "transport company" }
private fun money(p: Long) = if (p == 0L) "" else java.math.BigDecimal(p).movePointLeft(2).stripTrailingZeros().toPlainString()

// ------------------------------------------------------------------ Farmers, Customers & shops, Transport companies

@Composable
fun PartyListScreen(vm: PosViewModel, kind: String) {
    var q by remember { mutableStateOf("") }; var all by remember { mutableStateOf(false) }
    val (d, err, reload) = rememberLoad(vm, kind, all) { vm.api.get("/veg/parties?kind=$kind${if (all) "&all=1" else ""}") }
    var edit by remember { mutableStateOf<JSONObject?>(null) }; var adding by remember { mutableStateOf(false) }; var del by remember { mutableStateOf<JSONObject?>(null) }
    var bulk by remember { mutableStateOf("") }; var adv by remember { mutableStateOf<JSONObject?>(null) }
    val mayAdd = vm.can("veg") || vm.can(if (kind == "customer") "vegsell" else "vegpurchase")
    val title = when (kind) { "customer" -> "Customers & shops"; "supplier" -> "Farmers"; else -> "Transport companies" }
    val ctx = LocalContext.current
    Frame(vm, tr(title), wide = 1600.dp) {
        val rows = d?.optJSONArray("parties").objs().filter { p -> q.isBlank() || listOf(p.s("name"), p.s("partyNo"), p.s("shopNo"), p.s("place"), p.s("phone"), p.s("address"),
            p.optJSONArray("vehicles")?.let { a -> (0 until a.length()).joinToString(" ") { a.optString(it) } }.orEmpty()).joinToString(" ").lowercase().contains(q.trim().lowercase()) }
        val total = rows.sumOf { maxOf(0, it.optLong("duePaise")) }
        val cols = listOf(TCol("shopNo", if (kind == "customer") "Shop" else if (kind == "supplier") "Code" else "Transport no.", text = { it.s("shopNo").ifBlank { "–" } }),
            TCol("name", "Name", text = { it.s("name") + if (!it.optBoolean("active", true)) "  (Inactive)" else "" }),
            TCol("place", if (kind == "supplier") "Area" else "Place"), TCol("phone", "Phone")) +
            (if (kind != "transport") listOf(TCol("trays", "Trays", "num")) else listOf(TCol("vehicles", "Vehicles", text = { p -> p.optJSONArray("vehicles")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } }.orEmpty().ifBlank { "–" } }),
                TCol("address", "Details", text = { it.s("address").ifBlank { "–" } }))) +
            listOf(TCol("duePaise", if (kind == "customer") "Outstanding" else "We owe", "money")) +
            (if (kind == "customer") listOf(TCol("creditLimitPaise", "Credit limit", "money", text = { p -> if (p.optLong("creditLimitPaise") > 0) rupeesSign(p.optLong("creditLimitPaise")) + if (p.optBoolean("premium")) " · Premium +${p.optInt("premiumGracePct")}%" else "" else "–" })) else emptyList())
        Head(tr(title), (if (kind == "customer") "They owe " else "We owe ") + rupeesSign(total) + " in all") {
            if (d != null) OutlinedButton({ vm.toast = try { Export.excel(ctx, ExportTable(title, dmyOf(nToday()), cols.map { it.label }, rows.map { x -> cols.map { cell(it, x) } }, null, cols.indices.filter { numeric(cols[it]) }.toSet())) + " saved in Downloads / Gate Krishnan" } catch (e: Exception) { e.message ?: "" } }) { Text(tr("Download Excel")) }
            if (kind == "customer" && vm.can("vegapprove") && bulk.isBlank()) OutlinedButton({ bulk = "cl" }) { Text(tr("Edit credit limits")) }
            if (vm.can("vegapprove") && bulk.isBlank()) OutlinedButton({ bulk = "ob" }) { Text(tr("Edit opening balances")) }
            if (mayAdd) OutlinedButton({ vm.uploadKind = kind; vm.error = ""; vm.screen = "upload" }) { Text(tr("Upload Excel")) }
            if (kind != "transport" && vm.can("vegapprove")) OutlinedButton({ vm.uploadKind = "trays:$kind"; vm.error = ""; vm.screen = "upload" }) { Text(tr("Upload opening trays")) }
            if (mayAdd) Button({ adding = true }) { Text("+ Add " + kindWord(kind)) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.width(420.dp), singleLine = true, keyboardOptions = NoSuggest,
                placeholder = { Text(tr(when (kind) { "supplier" -> "Search name, code, area or phone"; "transport" -> "Search transport no., name, place or phone"; else -> "Search name, shop no., place or phone" })) })
            Row(Modifier.clickable { all = !all }, verticalAlignment = Alignment.CenterVertically) { Checkbox(all, { all = it }); Text(tr("Show inactive")) }
        }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        if (bulk == "ob") { OpeningBalancesEditor(vm, kind, rows) { saved -> bulk = ""; if (saved) reload() }; return@Frame }
        if (bulk == "cl") { CreditLimitsEditor(vm, rows) { saved -> bulk = ""; if (saved) reload() }; return@Frame }
        if (rows.isEmpty()) Text(tr("Nobody here yet."), color = Muted)
        else DataGrid(cols, rows, null, onRow = { p -> vm.openParty(p.s("id")) }, strike = { false }, action = { p ->
            if (mayAdd) {
                if (kind == "supplier" && p.optBoolean("active", true) && vm.can("vegapprove")) Button({ adv = p }) { Text(tr("Advance")) }
                OutlinedButton({ edit = p }) { Text(tr("Edit")) }
                OutlinedButton({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/parties/" + p.s("id"), "PUT", JSONObject().put("active", !p.optBoolean("active", true))); reload(); vm.refresh() } catch (e: Exception) { vm.toast = e.message ?: "" } } }) {
                    Text(tr(if (p.optBoolean("active", true)) "Make inactive" else "Make active")) }
                TextButton({ del = p }) { Text(tr("Delete"), color = Bad) }
            }
        })
    }
    if (adding || edit != null) PartyDialog(vm, kind, edit, { adding = false; edit = null }) { adding = false; edit = null; reload(); vm.refresh() }
    adv?.let { f -> AdvanceDialog(vm, f, { adv = null }) { reload() } }
    del?.let { p -> AlertDialog(onDismissRequest = { del = null }, title = { Text("Delete ${p.s("name")}?") }, text = { Text(tr("This cannot be undone.")) },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/parties/" + p.s("id"), "DELETE", null); vm.toast = "Deleted"; reload(); vm.refresh() } catch (e: Exception) { vm.toast = e.message ?: "" }; del = null } }) { Text(tr("Delete")) } },
        dismissButton = { TextButton({ del = null }) { Text(tr("Cancel")) } }) }
}

/** The web's PartySheet: name, code / shop no., area / place, phone, address, delivery, opening balance (and trays when new), the credit limit (the Vegetable admin),
 *  a transport company's vehicles. A vehicle's papers (owned, model, expiry dates) are kept as they are. */
@Composable
internal fun PartyDialog(vm: PosViewModel, kind0: String, party: JSONObject?, onClose: () -> Unit, onDone: () -> Unit) {
    val isNew = party == null; val k = party?.s("kind")?.ifBlank { null } ?: kind0
    val counter = !vm.can("veg") && !vm.can("vegapprove") && (vm.can("vegcounter") || vm.can("vegdesk"))
    var name by remember { mutableStateOf(party?.s("name").orEmpty()) }; var shopNo by remember { mutableStateOf(party?.s("shopNo").orEmpty()) }
    var phone by remember { mutableStateOf(party?.s("phone").orEmpty()) }; var place by remember { mutableStateOf(party?.s("place").orEmpty()) }
    var address by remember { mutableStateOf(party?.s("address").orEmpty()) }; var delivery by remember { mutableStateOf(party?.s("delivery").orEmpty()) }
    var opening by remember { mutableStateOf(money(party?.optLong("openingBalancePaise") ?: 0)) }; var openingTrays by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf(money(party?.optLong("creditLimitPaise") ?: 0)) }; var premium by remember { mutableStateOf(party?.optBoolean("premium") == true) }
    var grace by remember { mutableStateOf(party?.optInt("premiumGracePct")?.takeIf { it > 0 }?.toString().orEmpty()) }
    val vehicles = remember { mutableStateListOf<Pair<String, String>>().also { l -> party?.optJSONArray("vehicles")?.let { a -> (0 until a.length()).forEach { i -> val no = a.optString(i); l += no to (party.optJSONObject("vehicleBrands")?.optString(no).orEmpty()) } }; if (l.isEmpty()) l += "" to "" } }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    var dup by remember { mutableStateOf(false) }   // the same mobile number is on another of the same kind: saved only when confirmed (the web's addParty)
    val approver = vm.can("vegapprove")
    AlertDialog(onDismissRequest = onClose, title = { Text(if (isNew) "+ Add ${kindWord(k)}" else "Edit " + party!!.s("name")) },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable fun F(label: String, v: String, max: Int, enabled: Boolean = true, set: (String) -> Unit) = OutlinedTextField(v, { set(it.take(max)) }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled, label = { Text(tr(label)) }, keyboardOptions = NoSuggest)
            F("Name", name, 80) { name = it }
            if (k == "customer") F("Shop number", shopNo, 20) { shopNo = it }
            if (k == "supplier") { F("Farmer code", shopNo, 20) { shopNo = it.uppercase() }; F("Area", place, 80) { place = it } }
            F("Phone", phone, 15) { phone = it }
            if (k != "supplier") F("Place", place, 80) { place = it }
            if (k == "transport") F("Transport no.", shopNo, 20) { shopNo = it.uppercase() }
            F(if (k == "transport") "Details (route, contact…)" else "Address", address, 200) { address = it }
            if (k == "customer") F("Delivery details", delivery, 200) { delivery = it }
            if (!counter) Num(tr(if (k == "customer") "Opening balance (they owe us, ₹)" else "Opening balance (we owe them, ₹)"), opening, Modifier.fillMaxWidth()) { if (isNew || approver) opening = it }
            if (k == "customer" && !counter && approver) {
                Num(tr("Credit limit (₹, empty = no limit)"), limit, Modifier.fillMaxWidth()) { limit = it }
                Row(verticalAlignment = Alignment.CenterVertically) { Checkbox(premium, { premium = it }); Text(tr("Premium customer (an allowance over the limit)")) }
                if (premium) Num(tr("Allowance over the limit (%)"), grace, Modifier.fillMaxWidth()) { grace = it }
            }
            if (isNew && !counter && k != "transport") Num(tr("Opening trays with them"), openingTrays, Modifier.fillMaxWidth(), decimal = false) { openingTrays = it }
            if (k == "transport") {
                Text(tr("Vehicles"), fontWeight = FontWeight.Bold)
                vehicles.forEachIndexed { i, (no, brand) -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(no, { vehicles[i] = it.uppercase().take(20) to brand }, Modifier.weight(3f), singleLine = true, placeholder = { Text("TN 58 AB 1234") }, keyboardOptions = NoSuggest)
                    OutlinedTextField(brand, { vehicles[i] = no to it.take(40) }, Modifier.weight(2f), singleLine = true, placeholder = { Text(tr("Brand (Tata, Eicher…)")) }, keyboardOptions = NoSuggest)
                    TextButton({ if (vehicles.size > 1) vehicles.removeAt(i) else vehicles[0] = "" to "" }) { Text("✕") }
                } }
                TextButton({ vehicles += "" to "" }) { Text("+ " + tr("Add vehicle")) }
            }
            ErrorLine(err)
        } },
        confirmButton = { Button({
            busy = true; err = ""
            val docs = party?.optJSONObject("vehicleDocs")
            val body = JSONObject().put("name", name).put("shopNo", shopNo).put("phone", phone).put("place", place).put("address", address).put("delivery", delivery)
                .put("vehicles", JSONArray().also { a -> vehicles.filter { it.first.isNotBlank() }.forEach { (no, brand) -> val v = JSONObject().put("no", no.trim()).put("brand", brand.trim()).put("owned", false)
                    docs?.optJSONObject(no)?.let { dd -> v.put("owned", true); dd.keys().forEach { key -> v.put(key, dd.get(key)) } }; a.put(v) } })
            if (!counter && (isNew || (toPaise(opening) ?: 0) != (party?.optLong("openingBalancePaise") ?: 0))) body.put("openingBalance", opening)
            if (k == "customer" && approver) body.put("creditLimit", limit).put("premium", premium).put("premiumGracePct", if (premium) grace.ifBlank { "0" } else "0")
            if (isNew && !counter) body.put("openingTrays", openingTrays)
            scope.launch {
                try { if (isNew) vm.api.send("/veg/parties", "POST", body.put("kind", k).also { if (dup) it.put("confirmDuplicate", true) }) else vm.api.send("/veg/parties/" + party!!.s("id"), "PUT", body); vm.toast = "Saved"; vm.refresh(); onDone() }
                catch (e: Exception) { err = e.message ?: "Could not save"; busy = false; if (isNew && Regex("phone|mobile", RegexOption.IGNORE_CASE).containsMatchIn(err)) dup = true }
            }
        }, enabled = !busy && name.isNotBlank()) { Text(if (busy) "Saving…" else if (dup) "Save anyway" else "Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

/** A dialog's long form scrolls. */
@Composable
internal fun Modifier.verticalScrollable() = this.heightIn(max = 560.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())

/** Runs a server step from a button (in the view model's scope, so it finishes when the dialog closes). */
fun PosViewModel.viewModelScopeLaunch(block: suspend () -> Unit) { viewModelScope.launch { block() } }

// ------------------------------------------------------------------ Vegetables

@Composable
fun ItemListScreen(vm: PosViewModel) {
    var q by remember { mutableStateOf("") }
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/items?all=1") }
    var edit by remember { mutableStateOf<JSONObject?>(null) }; var adding by remember { mutableStateOf(false) }; var del by remember { mutableStateOf<JSONObject?>(null) }
    var pic by remember { mutableStateOf<JSONObject?>(null) }
    val mayEdit = vm.can("veg") || vm.can("vegpurchase"); val ctx = LocalContext.current
    Frame(vm, tr("Vegetables"), wide = 1500.dp) {
        val words = q.trim().lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        val all = d?.optJSONArray("items").objs()
        val items = all.filter { i -> val t = listOf(i.s("code"), i.s("name"), i.s("variety"), i.s("localName")).joinToString(" ").lowercase(); words.all { t.contains(it) } }
        val cols = listOf(TCol("code", "Code", text = { it.s("code").ifBlank { "–" } }), TCol("name", "Vegetable"), TCol("variety", "Variety"), TCol("localName", "Local name"),
            TCol("active", "Status", text = { if (it.optBoolean("active", true)) "Active" else "Inactive" }))
        Head(tr("Vegetables"), "Each vegetable and variety once. Rates are entered on each Patti and invoice.") {
            if (d != null) OutlinedButton({ vm.toast = try { Export.excel(ctx, ExportTable("Vegetables", dmyOf(nToday()), cols.map { it.label }, items.map { x -> cols.map { cell(it, x) } }, null, emptySet())) + " saved in Downloads / Gate Krishnan" } catch (e: Exception) { e.message ?: "" } }) { Text(tr("Download Excel")) }
            if (mayEdit) OutlinedButton({ vm.uploadKind = "items"; vm.error = ""; vm.screen = "upload" }) { Text(tr("Upload Excel")) }
            if (mayEdit) Button({ adding = true }) { Text("+ " + tr("Add vegetable")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(q, { q = it }, Modifier.width(460.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text(tr("Search by code, name, variety or local name")) })
            Text("${items.size} of ${all.size}", color = Muted)
        }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        if (items.isEmpty()) Text(tr(if (words.isEmpty()) "No vegetables yet. Add the ones you buy and sell." else "No vegetable matches."), color = Muted)
        else DataGrid(cols, items, null, onRow = if (mayEdit) ({ i -> edit = i }) else null, action = { i ->
            OutlinedButton({ pic = i }) { Text(if (i.optLong("imageAt") > 0) "🖼 " + tr("Picture") else tr("+ Picture")) }
            if (mayEdit) {
                OutlinedButton({ edit = i }) { Text(tr("Edit")) }
                OutlinedButton({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/items/" + i.s("id"), "PUT", JSONObject().put("active", !i.optBoolean("active", true))); reload(); vm.refresh() } catch (e: Exception) { vm.toast = e.message ?: "" } } }) {
                    Text(tr(if (i.optBoolean("active", true)) "Make inactive" else "Make active")) }
                TextButton({ del = i }) { Text(tr("Delete"), color = Bad) }
            }
        })
    }
    if (adding || edit != null) ItemDialog(vm, edit, { adding = false; edit = null }) { adding = false; edit = null; reload(); vm.refresh() }
    pic?.let { i -> ItemPictureDialog(vm, i, mayEdit, { pic = null }) { reload(); vm.refresh() } }
    del?.let { i -> AlertDialog(onDismissRequest = { del = null }, title = { Text("Delete ${i.s("name")}${if (i.s("variety").isNotBlank()) " · " + i.s("variety") else ""}?") }, text = { Text(tr("This cannot be undone.")) },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/items/" + i.s("id"), "DELETE", null); vm.toast = "Deleted"; reload(); vm.refresh() } catch (e: Exception) { vm.toast = e.message ?: "" }; del = null } }) { Text(tr("Delete")) } },
        dismissButton = { TextButton({ del = null }) { Text(tr("Cancel")) } }) }
}

@Composable
private fun ItemDialog(vm: PosViewModel, item: JSONObject?, onClose: () -> Unit, onDone: () -> Unit) {
    val isNew = item == null
    var code by remember { mutableStateOf(item?.s("code").orEmpty()) }; var name by remember { mutableStateOf(item?.s("name").orEmpty()) }
    var variety by remember { mutableStateOf(item?.s("variety").orEmpty()) }; var localName by remember { mutableStateOf(item?.s("localName").orEmpty()) }
    var category by remember { mutableStateOf(item?.s("category").orEmpty()) }
    var lowStock by remember { mutableStateOf(item?.optLong("lowStockMilli")?.takeIf { it > 0 }?.let { java.math.BigDecimal(it).movePointLeft(3).stripTrailingZeros().toPlainString() }.orEmpty()) }
    var box by remember { mutableStateOf(money(item?.optLong("basicBoxPaise") ?: 0)) }; var bag by remember { mutableStateOf(money(item?.optLong("basicBagPaise") ?: 0)) }; var kg by remember { mutableStateOf(money(item?.optLong("basicKgPaise") ?: 0)) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    AlertDialog(onDismissRequest = onClose, title = { Text(if (isNew) tr("Add vegetable") else "Edit " + item!!.s("name")) },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Num(tr("Code"), code, Modifier.fillMaxWidth(), decimal = false) { code = it }
            listOf(Triple("Name", name) { v: String -> name = v }, Triple("Variety", variety) { v: String -> variety = v }, Triple("Local name (Tamil)", localName) { v: String -> localName = v },
                Triple("Category", category) { v: String -> category = v }).forEach { (l, v, set) -> OutlinedTextField(v, { set(it.take(80)) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr(l)) }, keyboardOptions = NoSuggest) }
            Num(tr("Low stock alert (kg)"), lowStock, Modifier.fillMaxWidth()) { lowStock = it }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Num(tr("Basic rate / box"), box, Modifier.weight(1f)) { box = it }; Num(tr("Basic rate / bag"), bag, Modifier.weight(1f)) { bag = it }; Num(tr("Basic rate / kg"), kg, Modifier.weight(1f)) { kg = it }
            }
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""
            val f = JSONObject().put("code", code).put("name", name).put("variety", variety).put("localName", localName).put("category", category).put("lowStock", lowStock).put("basicBox", box).put("basicBag", bag).put("basicKg", kg)
            scope.launch { try { if (isNew) vm.api.send("/veg/items", "POST", f) else vm.api.send("/veg/items/" + item!!.s("id"), "PUT", f); vm.toast = "Saved"; vm.refresh(); onDone() } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } }
        }, enabled = !busy && name.isNotBlank()) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

// ------------------------------------------------------------------ Today's rates

@Composable
fun RatesScreen(vm: PosViewModel) {
    var date by remember { mutableStateOf(nToday()) }
    val (r, err, reload) = rememberLoad(vm, date) { vm.api.get("/veg/rates?date=$date") }
    val typed = remember(date) { mutableStateMapOf<String, String>() }
    var busy by remember { mutableStateOf(false) }
    val edit = vm.can("veg") || vm.can("vegsell") || vm.can("vegapprove")
    Frame(vm, tr("Today's rates"), wide = 1400.dp) {
        Head(tr("Today's selling rates"), "Fills the rate on new invoice lines. Every invoice keeps the rate it was billed at.") {
            if (edit) Button({ busy = true
                vm.viewModelScopeLaunch { try { vm.api.send("/veg/rates", "PUT", JSONObject().put("date", date).put("rates", JSONArray().also { a -> typed.forEach { (id, v) -> a.put(JSONObject().put("itemId", id).put("rate", v)) } }))
                    typed.clear(); reload(); vm.toast = "Rates saved" } catch (e: Exception) { vm.toast = e.message ?: "" }; busy = false }
            }, enabled = !busy && typed.isNotEmpty()) { Text(tr("Save rates")) }
        }
        DayPicker("Date", date) { date = minOf(it, nToday()) }
        ErrorLine(err)
        val rates = r?.optJSONObject("rates") ?: run { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        vm.items.chunked(4).forEach { row -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            row.forEach { i ->
                val v = typed[i.id] ?: if (rates.has(i.id) && !rates.isNull(i.id)) money(rates.optLong(i.id)).ifBlank { "0" } else ""
                Num(i.name + if (i.variety.isNotBlank()) " · " + i.variety else "", v, Modifier.weight(1f)) { if (edit) typed[i.id] = it }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        } }
    }
}

// ------------------------------------------------------------------ Settings

@Composable
fun VegSettingsScreen(vm: PosViewModel) {
    val (d, err, reload) = rememberLoad(vm) { vm.api.get("/veg/settings") }
    val f = remember { mutableStateMapOf<String, Any>() }
    var busy by remember { mutableStateOf(false) }
    val edit = vm.can("vegapprove"); val admin = vm.rights?.isAdmin == true
    Frame(vm, tr("Settings"), wide = 1300.dp) {
        val s0 = d?.optJSONObject("settings")
        fun str(k: String): String = (f[k] as? String) ?: s0?.let { s -> s.optJSONArray(k)?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } } ?: s.s(k) }.orEmpty()
        fun bool(k: String): Boolean = (f[k] as? Boolean) ?: (s0?.optBoolean(k) == true)
        Head(tr("Vegetable settings"), if (edit) "" else "Only an approver can change these.") {
            if (edit) Button({ busy = true
                val body = JSONObject(s0.toString()); listOf("locations", "grades", "expenseCategories").forEach { k -> body.put(k, str(k)) }
                f.forEach { (k, v) -> if (k == "packTypes") body.put(k, JSONArray().also { a -> (v as List<*>).filterIsInstance<Triple<String, String, String>>().filter { it.second.isNotBlank() }.forEach { (id, n, c) -> a.put(JSONObject().put("id", id).put("name", n.trim()).put("cooly", c)) } }) else body.put(k, v) }
                vm.viewModelScopeLaunch { try { vm.api.send("/veg/settings", "PUT", body); f.clear(); reload(); vm.refresh(); vm.toast = "Settings saved" } catch (e: Exception) { vm.toast = e.message ?: "" }; busy = false }
            }, enabled = !busy && f.isNotEmpty() && s0 != null) { Text(tr("Save")) }
        }
        ErrorLine(err)
        if (s0 == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        @Composable fun T(k: String, label: String, enabled: Boolean = edit) = OutlinedTextField(str(k), { f[k] = it }, Modifier.fillMaxWidth(), singleLine = true, enabled = enabled, label = { Text(tr(label)) }, keyboardOptions = NoSuggest)
        @Composable fun B(k: String, label: String, hint: String, enabled: Boolean = edit) = Row(verticalAlignment = Alignment.Top) {
            Checkbox(bool(k), { f[k] = it }, enabled = enabled); Column { Text(tr(label), fontWeight = FontWeight.Bold); Text(hint, color = Muted, fontSize = 14.sp) }
        }
        @Composable fun Part(title: String, content: @Composable ColumnScope.() -> Unit) = Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { Text(tr(title), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink); content() }
        }
        Part("Invoices") {
            listOf("businessName" to "Name on invoices", "wastageDays" to "Days before unsold vegetables are written off", "wasteRate" to "Rate paid to the farmer for unsold vegetables (₹ per kg)",
                "commissionPct" to "Commission % (farmer's Patti)", "shopTagline" to "Line under the name (bill and Patti)", "shopAddress" to "Shop address (bill and Patti)",
                "shopPhone" to "Mobile numbers (bill and Patti)", "proprietor" to "Proprietor (bill and Patti)", "shopBlessing" to "Top line, e.g. blessing (bill)", "shopNameTa" to "Name in Tamil (bill)",
                "shopTaglineTa" to "Line under the name in Tamil (bill)", "shopNo" to "Shop number (bill)", "invoiceFooter" to "Invoice footer", "taxLabel" to "Tax name", "taxRatePct" to "Tax rate %").chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { pair.forEach { (k, l) -> Box(Modifier.weight(1f)) { T(k, l) } }; if (pair.size == 1) Spacer(Modifier.weight(1f)) }
            }
            LogoPicker(str("shopLogo"), edit) { f["shopLogo"] = it }
            B("taxEnabled", "Charge tax on invoices", "Off for exempt produce. Old invoices keep what they were billed with.")
            B("roundOff", "Round invoice totals to the rupee", "Half up; the difference is shown as its own line.")
        }
        // Pack types (tray, small box, big box, bag…) with their cooly each: chosen on each Load invoice line; the Farmer Patti's cooly is each pack's count × its rate.
        // Postage: one amount per Patti (saved as both the box and bag rate, as the web).
        Part("Pack types and their cooly (₹ each, Farmer Patti)") {
            val pts = (f["packTypes"] as? List<*>)?.filterIsInstance<Triple<String, String, String>>() ?: s0.optJSONArray("packTypes").objs().map { Triple(it.s("id"), it.s("name"), it.s("cooly")) }
            fun setPts(n: List<Triple<String, String, String>>) { f["packTypes"] = n }
            pts.forEachIndexed { i, (id, name, cooly) -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { v -> setPts(pts.mapIndexed { j, x -> if (j == i) Triple(id, v.take(30), x.third) else x }) }, Modifier.width(320.dp), singleLine = true, enabled = edit, label = { Text(tr("Pack type")) }, placeholder = { Text("Tray, Small box, Big box, Bag…") }, keyboardOptions = NoSuggest)
                Num(tr("Cooly ₹ each"), cooly, Modifier.width(160.dp)) { v -> if (edit) setPts(pts.mapIndexed { j, x -> if (j == i) Triple(id, x.second, v) else x }) }
                if (edit) TextButton({ setPts(pts.filterIndexed { j, _ -> j != i }) }) { Text("✕", color = Bad) }
            } }
            if (edit) OutlinedButton({ setPts(pts + Triple("", "", "")) }) { Text("+ " + tr("Add pack type")) }
            Text(tr("Choose the box type (Tray, Box…) on each Load invoice line; its bags are at the Bag rate. A line with none chosen counts as Box. The Farmer Patti's cooly is the total of the farmer's loads of the day."), color = Muted, fontSize = 14.sp)
            Box(Modifier.width(360.dp)) { Num(tr("Postage per Patti (₹, Farmer Patti)"), str("postageBoxRate"), Modifier.fillMaxWidth()) { v -> if (edit) { f["postageBoxRate"] = v; f["postageBagRate"] = v } } }
            Text(tr("blank: as on the load"), color = Muted, fontSize = 13.sp)
        }
        Part("Stop billing customers who stopped buying") {
            B("stopStoppedBuyers", "Stop credit bills for HIGH alert customers", "A customer who owes, has no bill for more than the days below and has paid nothing since their last bill gets no bill left owing. Once they pay any amount they can be billed again. Only the Super Admin turns this on or off.", edit && admin)
            Box(Modifier.width(360.dp)) { T("stopStoppedDays", "Days without buying (more than)", edit && admin) }
            if (!admin) Text(tr("Only the Super Admin can change these."), color = Muted)
        }
        Part("Stock") {
            B("loadStock", "Sell from load stock", "Load invoice lines are the stock (boxes, bags, kg). Arrival entry and Retail bill pick from them, never more than is left." + if (s0.s("loadStockFrom").isNotBlank()) " On since ${dmyOf(s0.s("loadStockFrom"))}." else "")
            B("oneBillPerDay", "One bill per customer per day", "A customer's bill made later in the day goes into their bill made earlier that day, so the customer has one bill. Not for CASH BILL, delivery bills, or bills with charges or goods returned.")
            B("allowNegativeStock", "Allow an approver to sell more than is in stock", "Off by default. Every such sale needs a reason and is marked.")
            B("requireInspection", "Inspect every Patti line before confirming", "Quality first: rejected produce never becomes stock unless an approver lets it in.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Picker(tr("Batch selection"), if (str("batchAllocation") == "manual") "Always choose the batch" else "Oldest first (FIFO), or the batch chosen", listOf("fifo", "manual"),
                    { if (it == "manual") "Always choose the batch" else "Oldest first (FIFO), or the batch chosen" }, Modifier.weight(1f)) { if (edit) f["batchAllocation"] = it }
                Picker(tr("Pay vendors on"), if (str("pattiAmountOn") == "received") "Received weight" else "Accepted weight", listOf("accepted", "received"),
                    { if (it == "received") "Received weight" else "Accepted weight" }, Modifier.weight(1f)) { if (edit) f["pattiAmountOn"] = it }
            }
            T("locations", "Locations (comma separated)"); T("grades", "Qualities"); T("expenseCategories", "Expense categories")
        }
    }
}
