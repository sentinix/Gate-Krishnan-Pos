package com.gatekrishnan.pos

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
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The web's Stock balance (VegLoadInvoice.jsx StockBalance), Recent arrivals (VegArrivalEntry.jsx RecentArrivals) and Edit & delete requests
// (VegChanges.jsx ChangeRequests), native.

private fun shiftDay(d: String, n: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); return f.format(Date(f.parse(d)!!.time + n * 86_400_000L)) }

// ------------------------------------------------------------------ Stock balance

@Composable
fun StockBalanceScreen(vm: PosViewModel) {
    val t = nToday()
    var day by remember { mutableStateOf(t) }; var q by remember { mutableStateOf("") }
    val (today, e1, _) = rememberLoad(vm, day) { vm.api.get("/veg/load-stock?from=$day&to=$day&all=1") }
    val (open, e2, _) = rememberLoad(vm, day) { vm.api.get("/veg/load-stock") }
    val match = { r: JSONObject -> q.isBlank() || listOf(r.s("no"), r.s("loadNo"), r.s("farmer"), r.s("farmerCode"), r.s("itemName")).joinToString(" ").lowercase().contains(q.trim().lowercase()) }
    val nums = listOf("boxes", "soldBoxes", "leftBoxes", "bags", "soldBags", "leftBags", "kgMilli", "soldMilli", "leftMilli", "leftLooseMilli")
    val kgKeys = setOf("kgMilli", "soldMilli", "leftMilli", "leftLooseMilli")
    val cols = listOf(TCol("load", "Load", text = { it.s("no") + (if (it.s("loadNo").isNotBlank()) " · " + it.s("loadNo") else "") + " · " + dmyOf(it.s("date")) }),
        TCol("farmer", "Farmer", text = { listOf(it.s("farmerCode"), it.s("farmer")).filter { s -> s.isNotBlank() }.joinToString(" · ") }),
        TCol("itemName", "Vegetable", text = { it.s("itemName") + if (it.s("grade").isNotBlank()) " · " + it.s("grade") else "" })) +
        listOf("Boxes came", "Boxes sold", "Boxes left", "Bags came", "Bags sold", "Bags left", "Kg came", "Kg sold", "Kg left", "Loose kg left").mapIndexed { i, l ->
            val k = nums[i]; TCol(k, l, if (k in kgKeys) "qty" else "num", text = { r -> r.optLong(k).let { v -> if (v == 0L) "" else if (k in kgKeys) kgText(v) else "$v" } }) }
    fun sum(rows: List<JSONObject>) = JSONObject().also { o -> nums.forEach { k -> o.put(k, rows.sumOf { it.optLong(k) }) } }
    Frame(vm, tr("Stock balance"), wide = 1600.dp) {
        Head(tr("Stock balance"), "The load invoices of a day: what came (boxes, bags, kg), what is sold and what is left over, not sold; then the earlier days' loads still in stock.") {
            OutlinedButton({ vm.error = ""; vm.screen = "loadstock" }) { Text(tr("Load stock")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(day == t, { day = t }, { Text(tr("Today")) }); FilterChip(day == shiftDay(t, -1), { day = shiftDay(t, -1) }, { Text(tr("Yesterday")) })
            DayPicker("Date", day) { day = minOf(it, shiftDay(t, 1)) }
            OutlinedTextField(q, { q = it }, Modifier.width(320.dp), singleLine = true, placeholder = { Text(tr("Farmer, vegetable, load no.")) }, keyboardOptions = NoSuggest)
        }
        ErrorLine(e1.ifBlank { e2 })
        if (today == null) { if (e1.isBlank()) Text(tr("Loading…")); return@Frame }
        val dayRows = today.optJSONArray("rows").objs().filter(match)
        val earlier = open?.optJSONArray("rows").objs().filter { it.s("date") < day && it.optBoolean("hasLeft") }.filter(match)
        val s = sum(dayRows)
        fun parts(b: String, g: String, k: String, extra: String = "") = listOfNotNull(s.optLong(b).takeIf { it > 0 }?.let { "$it boxes" }, s.optLong(g).takeIf { it > 0 }?.let { "$it bags" },
            s.optLong(k).takeIf { it > 0 }?.let { kgText(it) + " kg" }, extra.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { "–" }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat(tr("Came"), parts("boxes", "bags", "kgMilli"), modifier = Modifier.weight(1f))
            Stat(tr("Sold"), parts("soldBoxes", "soldBags", "soldMilli"), modifier = Modifier.weight(1f))
            Stat(tr("Left over (not sold)"), parts("leftBoxes", "leftBags", "leftMilli", s.optLong("leftLooseMilli").takeIf { it > 0 }?.let { kgText(it) + " kg loose" }.orEmpty()), tone = Bad, modifier = Modifier.weight(1f))
        }
        @Composable fun Block(rows: List<JSONObject>, title: String, empty: String, sub: String) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(title, Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                if (rows.isNotEmpty()) { val tot = sum(rows).put("_total", true); val table = { ExportTable(title, sub, cols.map { it.label }, rows.map { x -> cols.map { cell(it, x) } }, cols.map { c -> if (c.key in nums) cell(c, tot).let { v -> if (v == "0") "" else v } else "" }, (3 until cols.size).toSet()) }
                    PrintA4Button(vm, table); ExportButtons(vm, true, table) }
            }
            if (rows.isEmpty()) Text(tr(empty), color = Muted)
            else DataGrid(cols, rows, sum(rows), onRow = { r -> vm.openLoadId = r.s("loadId"); vm.error = ""; vm.screen = "loads" })
        }
        Block(dayRows, "Loads of ${dmyOf(day)}", "No load invoice on this day.", dmyOf(day))
        if (open != null) Block(earlier, "Earlier days' loads still in stock", "Nothing left from earlier days.", "Before ${dmyOf(day)}")
        Text(tr("Sold and left are as they stand now: an earlier load sold later counts as sold. Leftover can be moved to wastage from Load stock."), color = Muted)
    }
}

// ------------------------------------------------------------------ Recent arrivals

@Composable
fun RecentArrivalsScreen(vm: PosViewModel) {
    var date by remember { mutableStateOf(nToday()) }; var vendorId by remember { mutableStateOf("") }
    val (d, err, reload) = rememberLoad(vm, date) { vm.api.get("/veg/arrival-entries?from=$date&to=$date") }
    val priceUser = listOf("veg", "vegapprove", "vegpurchase", "vegsell", "vegreports").any { vm.can(it) }
    Frame(vm, tr("Recent arrivals"), wide = 1400.dp) {
        Head(tr("Recent arrivals"), "Every save of the day, newest first: how many arrivals (one per farmer), vegetables and kg it made. Check that everything entered is here.") {
            OutlinedButton({ reload() }) { Text(tr("Refresh")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DayPicker("Date", date) { date = minOf(it, shiftDay(nToday(), 1)) }
            Picker(tr("All farmers"), vm.farmers.firstOrNull { it.id == vendorId }?.label().orEmpty(), listOf(Party("", tr("All farmers"), "", "", "", null, true)) + vm.farmers, { it.label() }, Modifier.width(320.dp)) { vendorId = it.id }
        }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        // one arrival per id (its lines added up), the day chosen only, drafts too; then grouped by each save (date, time, who)
        val arrivals = d.optJSONArray("rows").objs().groupBy { it.s("id") }.values.map { ls -> Triple(ls.first(), ls.size, ls.sumOf { it.optLong("qtyMilli") } to ls.sumOf { it.optLong("valuePaise") }) }
            .filter { it.first.s("date") == date && (vendorId.isBlank() || it.first.s("vendorId") == vendorId) }
        val saves = arrivals.groupBy { "${it.first.s("date")}|${it.first.s("time")}|${it.first.s("createdBy")}" }.values.toList()
        val all = "${arrivals.size} arrivals · ${arrivals.sumOf { it.second }} vegetables · ${kgText(arrivals.sumOf { it.third.first })} kg" + if (priceUser) " · " + rupeesSign(arrivals.sumOf { it.third.second }) else ""
        Text((if (vendorId.isBlank()) "Day total: " else "Farmer total: ") + all, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (saves.isEmpty()) Text(tr("Nothing saved on this day."), color = Muted)
        saves.forEach { list ->
            val a0 = list.first().first
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row {
                        Text("Saved ${dmyOf(a0.s("date"))} · ${a0.s("time")}${if (a0.s("createdBy").isNotBlank()) " · " + a0.s("createdBy") else ""}", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Ink)
                        Text("${list.size} arrival(s) · ${list.sumOf { it.second }} vegetables · ${kgText(list.sumOf { it.third.first })} kg" + if (priceUser) " · " + rupeesSign(list.sumOf { it.third.second }) else "")
                    }
                    list.forEach { (a, n, qv) ->
                        Row(Modifier.fillMaxWidth().clickable { vm.openArrival = a.s("id"); vm.error = ""; vm.screen = "arrival" }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(a.s("no"), Modifier.width(140.dp), fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                            Text(listOf(a.s("vendorCode"), a.s("vendor")).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1f))
                            Text("$n veg", Modifier.width(80.dp)); Text(kgText(qv.first) + " kg", Modifier.width(120.dp))
                            if (priceUser) Text(rupeesSign(qv.second), Modifier.width(130.dp))
                            Text(a.s("status").replaceFirstChar { it.uppercase() }, Modifier.width(110.dp), color = Muted)
                        }
                        HorizontalDivider(color = Color(0xFFE5ECE7))
                    }
                }
            }
        }
    }
}

// ------------------------------------------------------------------ Edit & delete requests

@Composable
fun ChangeRequestsScreen(vm: PosViewModel) {
    val approver = vm.can("vegapprove")
    var tab by remember { mutableStateOf("open") }
    val (d, err, reload) = rememberLoad(vm, tab) { vm.api.get("/veg/change-requests" + if (tab == "open") "?status=open" else "") }
    var act by remember { mutableStateOf<Pair<JSONObject, Boolean>?>(null) }
    val status = mapOf("open" to "Waiting for the admin", "approved" to "Approved: you may edit once", "rejected" to "Refused", "done" to "Done")
    fun openTarget(r: JSONObject) { vm.error = ""; if (r.s("kind") == "arrival") { vm.openArrival = r.s("targetId"); vm.screen = "arrival" } else vm.openInvoice(r.s("targetId")) }
    Frame(vm, tr("Edit & delete requests"), wide = 1400.dp) {
        Head(tr("Edit & delete requests"), if (approver) "Staff ask to edit or delete a bill or an arrival; you approve or refuse." else "Your requests to the admin.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilterChip(tab == "open", { tab = "open" }, { Text(tr("Open")) }); FilterChip(tab == "all", { tab = "all" }, { Text(tr("Answered")) }) }
        ErrorLine(err)
        if (d == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val rows = d.optJSONArray("rows").objs().filter { tab == "open" || it.s("status") != "open" }
        val cols = listOf(TCol("at", "Asked", text = { dmyOf(it.s("at").take(10)) + " " + it.s("at").drop(11).take(5) + " · " + it.s("by") }),
            TCol("targetNo", "For", text = { it.s("targetNo") + " · " + (if (it.s("kind") == "arrival") "Arrival" else "Bill") }),
            TCol("action", "Ask", text = { if (it.s("action") == "delete") "Delete" else "Edit" }), TCol("reason", "Reason"),
            TCol("status", "Status", text = { (status[it.s("status")] ?: it.s("status")) + if (it.s("answer").isNotBlank()) " · ${it.s("answeredBy")}: ${it.s("answer")}" else "" }))
        if (rows.isEmpty()) Text(tr(if (tab == "open") "No open requests." else "Nothing answered yet."), color = Muted)
        else DataGrid(cols, rows, null, onRow = { openTarget(it) }, action = { r ->
            if (approver && r.s("status") == "open") { Button({ act = r to true }) { Text(tr("Approve")) }; OutlinedButton({ act = r to false }) { Text(tr("Refuse")) } }
            else if (r.s("status") == "approved" && r.s("kind") == "invoice" && r.s("action") == "edit" && !approver) Button({ vm.error = ""; vm.screen = "web:/veg/invoices/${r.s("targetId")}?edit=1" }) { Text(tr("Edit now")) }
        })
    }
    act?.let { (r, yes) ->
        val what = (if (r.s("kind") == "arrival") "Arrival " else "Bill ") + r.s("targetNo")
        val note = (if (r.s("action") == "delete") (if (yes) "It is deleted now." else "It stays as it is.") else (if (yes) "The one who asked can change it once." else "It stays as it is.")) + "\n“${r.s("reason")}” · ${r.s("by")}"
        ReasonDialog((if (yes) "Approve " else "Refuse ") + what, note, if (yes) "Note (optional)" else "Answer", if (yes) "Approve" else "Refuse", !yes, { act = null }) { why ->
            vm.api.send("/veg/change-requests/${r.s("id")}/" + (if (yes) "approve" else "reject"), "POST", JSONObject().put("answer", why)); vm.toast = if (yes) "Approved" else "Refused"; act = null; reload()
        }
    }
}
