package com.gatekrishnan.pos

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONObject

// The web's Stock & batches, Wastage (finance-frontend src/veg/VegStock.jsx Stock / Wastage / WastageSheet) and Returns (VegSelling.jsx ReturnList), native.
// A batch's own page, moving a batch, the opening stock and a new return / a return's page open the web page inside the app.

private val WASTE_REASONS = listOf("spoilage" to "Spoilage", "damage" to "Damage", "transit" to "Lost in transit", "other" to "Other")
private fun reasonWord(r: String) = WASTE_REASONS.firstOrNull { it.first == r }?.second ?: when (r) { "count" -> "Day-end count"; "customer_return" -> "Damaged return"; "unsold" -> "Unsold load"; else -> r }
private fun batchLabel(b: JSONObject) = "${b.s("batchNo")} · ${b.s("itemName")}${if (b.s("grade").isNotBlank()) " · " + b.s("grade") else ""} · ${kgText(b.optLong("availableMilli"))} kg · bought ${b.s("date")} · ${rupeesSign(b.optLong("unitCostPaise"))}/kg"

// ------------------------------------------------------------------ Stock & batches

@Composable
fun StockScreen(vm: PosViewModel) {
    var itemId by remember { mutableStateOf("") }; var view by remember { mutableStateOf("items") }
    val (d, err, reload) = rememberLoad(vm, itemId) { vm.api.get("/veg/stock" + if (itemId.isNotBlank()) "?itemId=$itemId" else "") }
    var waste by remember { mutableStateOf<JSONObject?>(null) }; var wasteAny by remember { mutableStateOf(false) }; var opening by remember { mutableStateOf(false) }
    val ops = vm.can("veg")
    Frame(vm, tr("Stock & batches"), wide = 1600.dp) {
        val t = d?.optJSONObject("totals")
        Head(tr("Stock"), if (t == null) "" else "${kgText(t.optLong("availableMilli"))} kg in ${t.optInt("batches")} batches · worth ${rupeesSign(t.optLong("valuePaise"))} at cost") {
            if (ops) OutlinedButton({ wasteAny = true }) { Text(tr("Write off wastage")) }
            if (vm.can("vegapprove")) OutlinedButton({ opening = true }) { Text(tr("Opening stock")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(view == "items", { view = "items" }, { Text(tr("By vegetable")) }); FilterChip(view == "batches", { view = "batches" }, { Text(tr("By batch")) })
            Picker(tr("All vegetables"), vm.items.firstOrNull { it.id == itemId }?.name.orEmpty(), listOf(Item("", "", tr("All vegetables"), "", "", "")) + vm.items, { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.width(300.dp), code = { it.code }) { itemId = it.id }
        }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        if (view == "items") {
            val rows = d.optJSONArray("items").objs()
            val cols = listOf(TCol("itemName", "Vegetable", text = { it.s("itemName") + if (it.optBoolean("low")) "  · Low" else "" }), TCol("availableMilli", "In stock", "qty"),
                TCol("batches", "Batches", "num"), TCol("oldestDate", "Oldest", "date"), TCol("valuePaise", "Value at cost", "money"))
            if (rows.isEmpty()) Text(tr("No stock. Confirm a Patti to bring stock in."), color = Muted)
            else DataGrid(cols, rows, null, onRow = { x -> itemId = x.s("itemId"); view = "batches" })
        } else {
            val rows = d.optJSONArray("batches").objs()
            val cols = listOf(TCol("batchNo", "Batch / load"), TCol("itemName", "Vegetable"), TCol("grade", "Quality"), TCol("date", "Bought", "date"),
                TCol("ageDays", "Days", "num", text = { if (it.optInt("ageDays") == 0) "today" else "${it.optInt("ageDays")}" }), TCol("location", "Location"), TCol("vendor", "Vendor"),
                TCol("availableMilli", "In stock", "qty"), TCol("unitCostPaise", "Cost ₹/kg", "money"), TCol("valuePaise", "Value", "money"))
            if (rows.isEmpty()) Text(tr("No stock."), color = Muted)
            else DataGrid(cols, rows, null, onRow = { b -> vm.openBatch(b.s("id")) }, action = { b ->
                if (ops) { OutlinedButton({ waste = b }) { Text(tr("Wastage")) }; OutlinedButton({ vm.openBatch(b.s("id")) }) { Text(tr("Move")) } }
            })
        }
        if (wasteAny) WastageDialog(vm, null, d.optJSONArray("batches").objs(), { wasteAny = false }) { wasteAny = false; reload() }
    }
    waste?.let { b -> WastageDialog(vm, b, emptyList(), { waste = null }) { waste = null; reload() } }
    if (opening) OpeningStockDialog(vm, { opening = false }) { opening = false; reload() }
}

/** The web's WastageSheet: a batch (chosen, or the one given), kg, date, reason and note; the cost written off is shown. */
@Composable
fun WastageDialog(vm: PosViewModel, batch: JSONObject?, batches: List<JSONObject>, onClose: () -> Unit, onDone: () -> Unit) {
    var batchId by remember { mutableStateOf(batch?.s("id").orEmpty()) }; var qty by remember { mutableStateOf("") }; var reason by remember { mutableStateOf("spoilage") }
    var note by remember { mutableStateOf("") }; var date by remember { mutableStateOf(nToday()) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; val scope = rememberCoroutineScope()
    val b = batch ?: batches.firstOrNull { it.s("id") == batchId }
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Write off wastage")) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (batch != null) Text(batchLabel(batch), color = Muted)
            else Picker(tr("Batch"), b?.let { batchLabel(it) }.orEmpty(), batches.filter { it.optLong("availableMilli") > 0 }, { batchLabel(it) }) { batchId = it.s("id") }
            Num(tr("kg"), qty, Modifier.fillMaxWidth()) { qty = it }
            DayPicker("Date", date) { date = minOf(it, nToday()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { WASTE_REASONS.forEach { (k, w) -> FilterChip(reason == k, { reason = k }, { Text(tr(w)) }) } }
            OutlinedTextField(note, { note = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Note")) }, keyboardOptions = NoSuggest)
            val m = parseMilli(qty)
            if (b != null && m != null && m > 0) Text("Cost written off ≈ " + rupeesSign(Math.round(b.optLong("unitCostPaise") * m / 1000.0)), color = Muted)
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""
            scope.launch { try { val w = vm.api.send("/veg/wastage", "POST", JSONObject().put("batchId", batchId).put("qty", qty).put("reason", reason).put("note", note).put("date", date))
                vm.toast = "${w.s("no")} · ${kgText(w.optLong("qtyMilli"))} kg · ${rupeesSign(w.optLong("costPaise"))}"; onDone() } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false } }
        }, enabled = !busy && batchId.isNotBlank() && (parseMilli(qty) ?: 0) > 0 && (reason != "other" || note.isNotBlank())) { Text(tr("Write off")) } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

// ------------------------------------------------------------------ Wastage

@Composable
fun WastageScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday().take(8) + "01") }; var to by remember { mutableStateOf(nToday()) }
    val (d, err, reload) = rememberLoad(vm, from, to) { vm.api.get("/veg/wastage?from=$from&to=$to") }
    val (stock, _, stockReload) = rememberLoad(vm) { vm.api.get("/veg/stock") }
    var add by remember { mutableStateOf(false) }; var rev by remember { mutableStateOf<JSONObject?>(null) }
    Frame(vm, tr("Wastage"), wide = 1500.dp) {
        val t = d?.optJSONObject("totals")
        Head(tr("Wastage"), if (t == null) "" else "${kgText(t.optLong("qtyMilli"))} kg written off, costing ${rupeesSign(t.optLong("costPaise"))}") {
            if (vm.can("veg")) Button({ add = true }) { Text("+ " + tr("Write off")) }
        }
        DateRangeBar(from, to) { a, b -> from = a; to = b }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val rows = d.optJSONArray("wastage").objs().map { w -> if (w.s("status") != "posted") JSONObject(w.toString()).put("costPaise", 0) else w }
        val cols = listOf(TCol("no", "No."), TCol("date", "Date", "date"), TCol("itemName", "Vegetable"), TCol("batchNo", "Batch"),
            TCol("qtyMilli", "kg", "qty", text = { w -> listOfNotNull(w.optInt("boxes").takeIf { it > 0 }?.let { "$it boxes" }, w.optInt("bags").takeIf { it > 0 }?.let { "$it bags" },
                if (w.optLong("qtyMilli") != 0L || (w.optInt("boxes") == 0 && w.optInt("bags") == 0)) kgText(w.optLong("qtyMilli")) + " kg" else null).joinToString(" · ") }),
            TCol("costPaise", "Cost", "money"), TCol("reason", "Reason", text = { reasonWord(it.s("reason")) + if (it.s("note").isNotBlank()) " · " + it.s("note") else "" }),
            TCol("by", "By"), TCol("status", "Status", text = { it.s("status").replaceFirstChar { c -> c.uppercase() } }))
        val total = JSONObject().put("costPaise", rows.sumOf { it.optLong("costPaise") })
        val table = { ExportTable("Wastage", "${dmyOf(from)} to ${dmyOf(to)}", cols.map { it.label }, rows.map { x -> cols.map { cell(it, x) } }, cols.map { c -> if (total.has(c.key)) cell(c, JSONObject(total.toString()).put("_total", true)) else "" }, setOf(4, 5)) }
        if (rows.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { PrintA4Button(vm, table); ExportButtons(vm, true, table) }
        if (rows.isEmpty()) Text(tr("No wastage in these dates."), color = Muted)
        else DataGrid(cols, rows, total, null, strike = { it.s("status") != "posted" }, action = { w -> if (vm.can("vegapprove") && w.s("status") == "posted") OutlinedButton({ rev = w }) { Text(tr("Reverse")) } })
        if (add) WastageDialog(vm, null, stock?.optJSONArray("batches").objs(), { add = false }) { add = false; reload(); stockReload() }
    }
    rev?.let { w -> ReasonDialog("Reverse ${w.s("no")}", "", "Why?", "Reverse", true, { rev = null }) { why -> vm.api.send("/veg/wastage/${w.s("id")}/reverse", "POST", JSONObject().put("reason", why)); rev = null; reload() } }
}

// ------------------------------------------------------------------ Returns

@Composable
fun ReturnsScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(nToday().take(8) + "01") }; var to by remember { mutableStateOf(nToday()) }; var kind by remember { mutableStateOf("") }
    val (d, err, _) = rememberLoad(vm, from, to, kind) { vm.api.get("/veg/returns?from=$from&to=$to&kind=$kind") }
    Frame(vm, tr("Returns"), wide = 1500.dp) {
        Head(tr("Returns"), "Customer returns wait for inspection; vendor returns leave stock at once.") {
            if (listOf("veg", "vegsell", "vegpurchase").any { vm.can(it) }) Button({ vm.returnFor = ""; vm.error = ""; vm.screen = "newreturn" }) { Text("+ " + tr("Goods returned")) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { listOf("" to "All", "customer" to "Customer", "vendor" to "Vendor").forEach { (k, w) -> FilterChip(kind == k, { kind = k }, { Text(tr(w)) }) } }
        DateRangeBar(from, to) { a, b -> from = a; to = b }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val rows = d.optJSONArray("returns").objs().map { r -> if (r.s("status") != "posted") JSONObject(r.toString()).put("amountPaise", 0) else r }
        val cols = listOf(TCol("no", "No."), TCol("date", "Date", "date"), TCol("kind", "Kind", text = { if (it.s("kind") == "customer") "Customer" else "Vendor" }), TCol("party", "Who"),
            TCol("items", "Vegetables"), TCol("amountPaise", "Credit / debit", "money"),
            TCol("status", "Status", text = { it.s("status").replaceFirstChar { c -> c.uppercase() } + if (it.optInt("pendingInspection") > 0) " · to inspect" else "" }))
        if (rows.isEmpty()) Text(tr("No returns."), color = Muted)
        else DataGrid(cols, rows, JSONObject().put("amountPaise", rows.sumOf { it.optLong("amountPaise") }), onRow = { r -> vm.openReturn(r.s("id")) })
    }
}

fun PosViewModel.openBatch(id: String) { batchId = id; error = ""; screen = "batch" }
