package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// The web's Farmer Patti (finance-frontend src/veg/VegLoads.jsx FarmerPatti, CashSaleAdd, LoadCheck), native: the farmers waiting for a Patti, then one farmer's
// Patti: the sold rows (Patti kg, rate, bags, boxes), the arrivals and the load leftover to pay whole, the deductions, the advance taken back, and Save Patti.
// The same server calls (/veg/farmer-patti/queue, /prepare, POST /veg/farmer-patti) and the same sums (commission, rounded to the rupee) and checks.

/** Typed boxes of a row: kg, rate, bags, boxes, ticked. */
private data class PRow(val on: Boolean = false, val qty: String = "", val rate: String = "", val bags: String = "", val boxes: String = "", val more: List<MoreL> = emptyList())
/** A line more of a row: a further Patti weight and rate saved on Patti rate fixing (and its boxes). */
private data class MoreL(val qty: String = "", val rate: String = "", val boxes: String = "")
private fun whole(v: String) = v.trim().toIntOrNull()?.takeIf { it > 0 } ?: 0
private fun q3(o: JSONObject?) = if (o == null) "–" else listOfNotNull(o.optInt("boxes").takeIf { it != 0 }?.let { "$it boxes" }, o.optInt("bags").takeIf { it != 0 }?.let { "$it bags" },
    o.optLong("kgMilli").takeIf { it != 0L }?.let { kgText(it) + " kg" }).joinToString(" · ").ifBlank { "–" }

@Composable
fun FarmerPattiScreen(vm: PosViewModel) {
    var vendorId by remember { mutableStateOf(vm.pattiVendor) }
    val wanted = remember { vm.pattiArrivals.split(',').filter { it.isNotBlank() } }; val wantedFor = remember { vm.pattiVendor }
    var date by remember { mutableStateOf(vm.pattiDay.ifBlank { nToday() }) }; var only by remember { mutableStateOf(true) }; var tick by remember { mutableStateOf(0) }
    var made by remember { mutableStateOf<JSONObject?>(null) }
    val (queue, qErr, qReload) = rememberLoad(vm, date, only) { vm.api.get("/veg/farmer-patti/queue?date=$date" + if (only) "&only=1" else "") }
    var d by remember { mutableStateOf<JSONObject?>(null) }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val rows = remember { mutableStateListOf<PRow>() }; val arr = remember { mutableStateMapOf<String, PRow>() }; val lo = remember { mutableStateMapOf<String, PRow>() }
    val ded = remember { mutableStateMapOf<String, String>() }; var pct by remember { mutableStateOf("10") }; var note by remember { mutableStateOf("") }; var advance by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf("") }
    val typedDed = remember { mutableStateListOf<String>() }   // cooly / postage typed over on this Patti (not worked out from the pack rates)
    val keyOf = { a: JSONObject -> a.s("arrivalId") + "|" + a.s("lineId") }
    val ticked = arr.filter { it.value.on }.keys.sorted().joinToString(",")
    LaunchedEffect(vendorId, date, only, tick, ticked) {
        if (vendorId.isBlank()) { d = null; loaded = ""; return@LaunchedEffect }
        err = ""
        val at = "$vendorId|$date|$only|$tick"; val again = loaded == at   // again: only the arrivals ticked changed (their sales leave the rows); the typed figures stay
        try {
            val r = vm.api.get("/veg/farmer-patti/prepare?vendorId=$vendorId&date=$date" + (if (only) "&only=1" else "") + if (again && ticked.isNotBlank()) "&arrivals=" + java.net.URLEncoder.encode(ticked, "UTF-8") else "")
            val old = if (again) d?.optJSONArray("rows").objs().map { it.s("key") }.zip(rows.toList()).toMap() else emptyMap()
            d = r; loaded = at
            // x.fixed: the weights and rates saved on Patti rate fixing (Save rates): the first is this row's Patti kg and rate, each further one a line more
            val nr = r.optJSONArray("rows").objs().map { x -> old[x.s("key")] ?: run { val fx = x.optJSONArray("fixed").objs(); val split = fx.size > 1 && fx.all { it.optInt("boxes") > 0 }
                PRow(true, kgText(fx.firstOrNull()?.optLong("qtyMilli") ?: x.optLong("saleQtyMilli")).replace(",", ""), rupeeField(fx.firstOrNull()?.optLong("ratePaise") ?: x.optLong("saleRatePaise")),
                    if (x.optInt("bags") > 0) "${x.optInt("bags")}" else "", if (split) "${fx[0].optInt("boxes")}" else if (x.optInt("boxes") > 0) "${x.optInt("boxes")}" else "",
                    fx.drop(1).map { y -> MoreL(kgText(y.optLong("qtyMilli")).replace(",", ""), rupeeField(y.optLong("ratePaise")), if (split) "${y.optInt("boxes")}" else "") }) } }
            rows.clear(); rows.addAll(nr)
            if (!again) {
                lo.clear(); pct = r.opt("commissionPct")?.toString() ?: "10"
                val mine = wantedFor == vendorId
                arr.clear(); r.optJSONArray("arrivals").objs().forEach { a -> arr[keyOf(a)] = PRow(mine && (keyOf(a) in wanted || a.s("arrivalId") in wanted), kgText(a.optLong("qtyMilli")).replace(",", ""),
                    if (a.optLong("ratePaise") > 0) rupeeField(a.optLong("ratePaise")) else "", if (a.optInt("bags") > 0) "${a.optInt("bags")}" else "", if (a.optInt("trays") > 0) "${a.optInt("trays")}" else "") }
                val c = r.optJSONObject("charges") ?: JSONObject()
                ded.clear(); ded["freight"] = rupeeField(c.optLong("freightPaise")).let { if (it == "0") "" else it }; ded["cooly"] = rupeeField(c.optLong("coolyPaise")).let { if (it == "0") "" else it }; ded["koni"] = ""
                ded["postage"] = rupeeField(c.optLong("postagePaise")).let { if (it == "0") "" else it }; ded["other"] = rupeeField(c.optLong("otherPaise")).let { if (it == "0") "" else it }; ded["cottonBox"] = rupeeField(c.optLong("cottonBoxPaise")).let { if (it == "0") "" else it }
                advance = ""; typedDed.clear()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = e.message ?: "Could not load"; d = null }
    }
    val farmers = queue?.optJSONArray("farmers").objs()
    Frame(vm, tr("Farmer Patti"), wide = 1600.dp) {
        Head(tr("Farmer's Patti"), "Made from what was sold of the farmer's loads. Change the Patti kg or rate only where it differs from the sale.") {
            OutlinedButton({ vm.go("/veg/pattis?status=cancelled&from=$date&to=$date") }) { Text(tr("Deleted Pattis")) }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Picker(tr("Farmers with sales waiting…"), farmers.firstOrNull { it.s("vendorId") == vendorId }?.let { (if (it.s("farmerCode").isNotBlank()) it.s("farmerCode") + " · " else "") + it.s("farmer") }
                ?: vm.farmers.firstOrNull { it.id == vendorId }?.label().orEmpty(), farmers, { f -> (if (f.s("farmerCode").isNotBlank()) f.s("farmerCode") + " · " else "") + f.s("farmer") + " · ${kgText(f.optLong("qtyMilli"))} kg · ${rupeesSign(f.optLong("valuePaise"))}" +
                    if (f.optLong("arrivalsMilli") != 0L) " · arrivals ${kgText(f.optLong("arrivalsMilli"))} kg" else "" }, Modifier.width(520.dp)) { made = null; vendorId = it.s("vendorId") }
            DayPicker("Patti date", date) { date = minOf(it, nToday()) }
        }
        Row(Modifier.clickable { only = !only }, verticalAlignment = Alignment.CenterVertically) { Checkbox(!only, { only = !it }); Text(tr("Add more sales: include this farmer's unpaid sales, arrivals and unsold stock of the other days too, each day at its own average (by default only the Patti date's sales, Retail bills, arrivals and stock)")) }
        made?.let { m -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFE3F7E9))) { Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("✓ ${m.s("pattiNo")} saved", fontWeight = FontWeight.Bold, color = Good); Text("${m.s("farmer")} · ${rupeesSign(m.optLong("netPaise"))}", Modifier.weight(1f), color = Muted)
            Button({ vm.go("/veg/pattis/${m.s("id")}?print=1") }) { Text(tr("Open & print")) }; TextButton({ made = null }) { Text(tr("Close")) } } } }
        ErrorLine(qErr)
        if (vendorId.isBlank()) {
            if (farmers.isNotEmpty()) {
                Text(if (only) "Sales of ${dmyOf(date)} waiting for a Patti (${farmers.size})" else "Waiting for a Patti up to ${dmyOf(date)} (${farmers.size})", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
                DataGrid(listOf(TCol("farmerCode", "Code"), TCol("farmer", "Farmer"), TCol("place", "Place"), TCol("qtyMilli", "Sold kg", "qty", text = { if (it.optLong("qtyMilli") == 0L) "" else kgText(it.optLong("qtyMilli")) }),
                    TCol("valuePaise", "Sold value", "money", text = { if (it.optLong("valuePaise") == 0L) "" else rupeesSign(it.optLong("valuePaise")) }),
                    TCol("arrivalsMilli", "Arrivals not in a Patti (kg)", "qty", text = { f -> (if (f.optLong("arrivalsMilli") == 0L) "" else kgText(f.optLong("arrivalsMilli"))) + f.optJSONArray("arrivals").objs().joinToString("") { x ->
                        "\n${x.s("no")} · ${x.s("itemName")} ${kgText(x.optLong("qtyMilli"))}" + (if (x.optInt("trays") > 0) " · ${x.optInt("trays")} boxes" else "") + (if (x.optInt("bags") > 0) " · ${x.optInt("bags")} bags" else "") +
                            (if (x.s("loadInvoiceNo").isNotBlank()) " · from ${x.s("loadInvoiceNo")}" + (if (x.s("loadNo").isNotBlank()) " (Load ${x.s("loadNo")})" else "") else " · no load invoice picked") +
                            if (x.s("billStatus").isBlank()) " · not billed" else if (x.s("invoiceNo").isNotBlank()) " · ${x.s("invoiceNo")}" else "" } }),
                    TCol("loadCheck", "Load check", text = { f -> val lc = f.optJSONObject("loadCheck"); if (lc == null || lc.optInt("vegetables") == 0) "No load that day" else { val p = lc.optJSONArray("problems"); if (p != null && p.length() > 0) "✗ Does not match: " + (0 until p.length()).joinToString(", ") { p.optString(it) } else "✓ Matches the load" } }),
                    TCol("lastDate", "Last sale", "date")), farmers, null, onRow = { f -> made = null; vendorId = f.s("vendorId") },
                    action = { f -> Button({ made = null; vendorId = f.s("vendorId") }) { Text(tr("Make Patti")) } })
            } else if (queue != null) Text(tr("No sales are waiting for a Patti. Sell a farmer's load first (Sales entry lines are put in a Patti from Patti rate fixing)."), color = Muted)
            return@Frame
        }
        OutlinedButton({ vendorId = ""; d = null }) { Text("‹ " + tr("All farmers waiting")) }
        ErrorLine(err)
        val p = d ?: run { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val loadCheck = p.optJSONArray("loadCheck").objs(); val loadBad = loadCheck.filter { !it.optBoolean("matches") }.map { it.s("itemName") }
        if (loadCheck.isNotEmpty()) LoadCheckCard(loadCheck, date)
        CashSales(vm, vendorId, date, tick) { tick++; qReload() }
        // the sold rows
        val lines = p.optJSONArray("rows").objs()
        fun over(qty: String, maxMilli: Long, bags: String, maxBags: Int?, boxes: String, maxBoxes: Int?, byBox: Boolean): Map<String, String> = buildMap {
            if (maxMilli > 0 && (parseMilli(qty) ?: 0) > maxMilli) put("qty", if (byBox) "Only ${Math.round(maxMilli / 1000.0)} box(es) sold" else "Only ${kgText(maxMilli)} kg came in")
            if (maxBags != null && whole(bags) > maxBags) put("bags", if (maxBags > 0) "Only $maxBags bags came in" else "No bags came in")
            if (maxBoxes != null && whole(boxes) > maxBoxes) put("boxes", if (maxBoxes > 0) "Only $maxBoxes boxes came in" else "No boxes came in") }
        val amountOf = { r: PRow -> val q = parseMilli(r.qty) ?: 0; val pr = parsePaise(r.rate) ?: 0; (if (q > 0 && pr > 0) lineAmount(q, pr) else 0L) +
            r.more.sumOf { m -> val mq = parseMilli(m.qty) ?: 0; val mp = parsePaise(m.rate) ?: 0; if (mq > 0 && mp > 0) lineAmount(mq, mp) else 0L } }
        val rowMilli = { r: PRow -> (parseMilli(r.qty) ?: 0) + r.more.sumOf { parseMilli(it.qty) ?: 0 } }
        // with the lines more (rates from Patti rate fixing): all of them together
        val rowOver = { i: Int -> val l = lines[i]; val r = rows.getOrNull(i) ?: PRow()
            over(if (r.more.isNotEmpty()) java.math.BigDecimal(rowMilli(r)).movePointLeft(3).toPlainString() else r.qty, l.optLong("saleQtyMilli"), r.bags, l.optInt("bags"),
                if (r.more.isNotEmpty()) "${whole(r.boxes) + r.more.sumOf { whole(it.boxes) }}" else r.boxes, l.optInt("boxes"), l.optBoolean("byBox")) }
        @Composable fun Cell(s: String, w: Int, bold: Boolean = false, end: Boolean = false, color: Color = Color.Black) = Text(s, Modifier.width(w.dp).padding(horizontal = 4.dp), fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal, textAlign = if (end) TextAlign.End else TextAlign.Start, color = color)
        @Composable fun In(label: String, v: String, w: Int, decimal: Boolean, warn: String?, enabled: Boolean = true, set: (String) -> Unit) = Column(Modifier.width(w.dp).padding(horizontal = 3.dp)) {
            if (enabled) Num(label, v, Modifier.fillMaxWidth(), decimal = decimal, onChange = set) else Text(v, color = Muted)
            if (warn != null) Text(warn, color = Bad, fontSize = 11.sp) }
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.horizontalScroll(rememberScrollState()).padding(8.dp)) {
            Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 6.dp)) { Cell("Veg. name", 280, true); Cell("Sale qty", 110, true, true); Cell("Day's average rate", 130, true, true); Cell("Sale value", 120, true, true)
                Cell("Patti qty", 130, true); Cell("Patti rate", 120, true); Cell("Bags", 90, true); Cell("Boxes", 90, true); Cell("Patti value", 130, true, true) }
            if (lines.isEmpty()) Text(tr("Nothing waiting for a Patti."), Modifier.padding(8.dp), color = Muted)
            lines.forEachIndexed { i, l -> val r = rows.getOrNull(i) ?: PRow(); val o = rowOver(i)
                Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val fxN = l.optJSONArray("fixed")?.length() ?: 0
                    Cell(l.s("itemName") + (if (l.optBoolean("mudakku")) " Mudakku" else "") + (if (l.s("saleDate").isNotBlank()) " · ${dmyOf(l.s("saleDate"))}" else "") +
                        (if (l.s("source") == "daysale") (if (l.optBoolean("byBox")) " · Retail bill, by the box" else " · Sales entry / Cash") else "") +
                        (if (fxN > 0) "\nRates from Patti rate fixing" + (if (fxN > 1) " · $fxN lines on the Patti" else "") else ""), 280)
                    Cell(if (l.optBoolean("byBox")) "${Math.round(l.optLong("saleQtyMilli") / 1000.0)} box" else kgText(l.optLong("saleQtyMilli")), 110, end = true)
                    Cell(rupeesSign(l.optLong("saleRatePaise")), 130, end = true); Cell(rupeesSign(l.optLong("saleValuePaise")), 120, end = true)
                    // the lines more of a row (a further weight and rate from Patti rate fixing) under the row's own boxes, one under the other
                    fun setM(k: Int, m: MoreL) { rows[i] = r.copy(more = r.more.mapIndexed { n, x -> if (n == k) m else x }) }
                    Column { In("kg", r.qty, 130, true, o["qty"]) { rows[i] = r.copy(qty = it) }; r.more.forEachIndexed { k, m -> In("kg ${k + 2}", m.qty, 130, true, null) { setM(k, m.copy(qty = it)) } } }
                    Column { In("₹/kg", r.rate, 120, true, null) { rows[i] = r.copy(rate = it) }; r.more.forEachIndexed { k, m -> In("₹/kg ${k + 2}", m.rate, 120, true, null) { setM(k, m.copy(rate = it)) } } }
                    In("bags", r.bags, 90, false, o["bags"]) { rows[i] = r.copy(bags = it) }
                    Column { In("boxes", r.boxes, 90, false, o["boxes"]) { rows[i] = r.copy(boxes = it) }; r.more.forEachIndexed { k, m -> In("boxes ${k + 2}", m.boxes, 90, false, null) { setM(k, m.copy(boxes = it)) } } }
                    Cell(rupeesSign(amountOf(r)), 130, true, true)
                }
                HorizontalDivider(color = Color(0xFFE5ECE7)) }
        } }
        // the arrivals chosen (Patti now) that this farmer no longer has waiting
        val arrList = p.optJSONArray("arrivals").objs()
        val missing = if (wantedFor == vendorId) wanted.filter { w -> arrList.none { keyOf(it) == w || it.s("arrivalId") == w } } else emptyList()
        if (missing.isNotEmpty()) Text("${missing.size} of the arrivals chosen are not waiting for a Patti: already paid in a Patti (or their sales are), or not approved.", color = Bad)
        val arrOver = { a: JSONObject -> val e = arr[keyOf(a)] ?: PRow(); if (e.on) over(e.qty, a.optLong("qtyMilli"), e.bags, a.optInt("bags"), e.boxes, a.optInt("trays"), false) else emptyMap() }
        if (arrList.isNotEmpty()) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(10.dp)) {
            Text(tr("Arrivals of this farmer not in a Patti yet"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            Text(tr("Tick an arrival to pay the farmer for it whole on this Patti: its kg (less rejected) at the arrival price; change them if needed. Billed or not, whatever is left in stock: its bill and Retail bill sales are paid with it (they leave the rows above), and a bill made of it later goes into this Patti, not paid to the farmer again."), color = Muted, fontSize = 14.sp)
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.background(Color(0xFFE8F3EC)).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    val all = arrList.all { arr[keyOf(it)]?.on == true }
                    Box(Modifier.width(50.dp)) { Checkbox(all, { v -> arrList.forEach { a -> arr[keyOf(a)] = (arr[keyOf(a)] ?: PRow()).copy(on = v) } }) }
                    Cell("Arrival", 130, true); Cell("Vegetable", 200, true); Cell("Bill", 130, true); Cell("Kg", 130, true); Cell("Rate ₹/kg", 120, true); Cell("Bags", 90, true); Cell("Boxes", 90, true); Cell("Value", 120, true, true) }
                arrList.forEach { a -> val k = keyOf(a); val e = arr[k] ?: PRow(); val o = arrOver(a)
                    Row(Modifier.background(if (e.on) Color.White else Color(0xFFF4F4F4)).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(50.dp)) { Checkbox(e.on, { arr[k] = e.copy(on = it) }) }
                        Column(Modifier.width(130.dp).padding(horizontal = 4.dp)) { Text(a.s("no"), fontWeight = FontWeight.Bold); Text(dmyOf(a.s("date")), fontSize = 13.sp, color = Muted) }
                        Cell(a.s("itemName") + if (a.optBoolean("mudakku")) " Mudakku" else "", 200); Cell(a.s("invoiceNo").ifBlank { a.s("billStatus").ifBlank { "to bill" } }, 130)
                        In("kg", e.qty, 130, true, o["qty"], e.on) { arr[k] = e.copy(qty = it) }; In("rate", e.rate, 120, true, null, e.on) { arr[k] = e.copy(rate = it) }
                        In("bags", e.bags, 90, false, o["bags"], e.on) { arr[k] = e.copy(bags = it) }; In("boxes", e.boxes, 90, false, o["boxes"], e.on) { arr[k] = e.copy(boxes = it) }
                        Cell(if (e.on) rupeesSign(amountOf(e)) else "", 120, true, true)
                    }
                    HorizontalDivider(color = Color(0xFFE5ECE7)) }
            }
        } }
        // the load leftover of this farmer: paid on this Patti like an arrival row
        val loList = p.optJSONArray("leftover").objs()
        val loKg = { x: JSONObject -> x.optLong("kgMilli") + x.optLong("packMilli") }
        // starting values as the web: its unsold boxes and bags, and the whole kg
        val loStart = { x: JSONObject -> PRow(false, if (loKg(x) != 0L) java.math.BigDecimal(loKg(x)).movePointLeft(3).stripTrailingZeros().toPlainString() else "", "", if (x.optInt("bags") > 0) "${x.optInt("bags")}" else "", if (x.optInt("boxes") > 0) "${x.optInt("boxes")}" else "") }
        val loRow = { x: JSONObject -> lo[x.s("key")] ?: loStart(x) }
        val loOver = { x: JSONObject -> val e = loRow(x); over(e.qty, if (x.optInt("boxes") > 0 || x.optInt("bags") > 0) 0 else x.optLong("kgMilli"), e.bags, x.optInt("bags"), e.boxes, x.optInt("boxes"), false) }
        // the whole Load leftover panel in red (edge, ground, heading, table header), its leftover and kg / bags / boxes in red
        if (loList.isNotEmpty()) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF1F0)), border = androidx.compose.foundation.BorderStroke(2.dp, Color(0xFFC62828))) { Column(Modifier.padding(10.dp)) {
            Text(tr("Load leftover of this farmer"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFFC62828))
            Text(tr("What was written off to wastage and what is still unsold of his loads. Tick a line to pay it on this Patti, like an arrival: its kg, the rate per kg, the bags and boxes (no more than are left): the line is then closed, the unsold stock is the shop's (sell it on an Order bill) and nothing is paid twice. Deleting the Patti gives it back."), color = Muted, fontSize = 14.sp)
            Column(Modifier.horizontalScroll(rememberScrollState())) {
                Row(Modifier.background(Color(0xFFC62828)).padding(vertical = 4.dp)) { Spacer(Modifier.width(50.dp)); Cell("Load", 150, true, color = Color.White); Cell("Vegetable", 180, true, color = Color.White)
                    Cell("Leftover", 220, true, color = Color.White); Cell("Kg", 130, true, color = Color.White); Cell("Rate ₹/kg", 120, true, color = Color.White); Cell("Bags", 90, true, color = Color.White); Cell("Boxes", 90, true, color = Color.White); Cell("Value", 120, true, true, Color.White) }
                loList.forEach { x -> val e = loRow(x); val o = loOver(x); val u = x.optJSONObject("unsold") ?: JSONObject(); val w = x.optJSONObject("wasted") ?: JSONObject()
                    fun part(ob: JSONObject, pack: Long, txt: String) = listOfNotNull(ob.optInt("boxes").takeIf { it > 0 }?.let { "$it boxes" }, ob.optInt("bags").takeIf { it > 0 }?.let { "$it bags" },
                        (ob.optLong("kgMilli") + ob.optLong("looseMilli") + pack).takeIf { it > 0 }?.let { kgText(it) + " kg" }).joinToString(" · ").let { if (it.isBlank()) null else "$txt: $it" }
                    Row(Modifier.background(if (e.on) Color.White else Color(0xFFF4F4F4)).padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(50.dp)) { Checkbox(e.on, { lo[x.s("key")] = e.copy(on = it) }) }
                        Column(Modifier.width(150.dp).padding(horizontal = 4.dp)) { Text(x.s("no") + if (x.s("loadNo").isNotBlank()) " · " + x.s("loadNo") else "", fontWeight = FontWeight.Bold); Text(dmyOf(x.s("date")), fontSize = 13.sp, color = Muted) }
                        Cell(x.s("itemName") + if (x.optBoolean("mudakku")) " Mudakku" else "", 180)
                        Cell(listOfNotNull(part(u, x.optLong("closingMilli"), "unsold"), part(w, 0, "wasted")).joinToString("\n"), 220, true, color = Color(0xFFC62828))
                        In("kg", e.qty, 130, true, o["qty"], e.on) { lo[x.s("key")] = e.copy(qty = it) }; In("rate", e.rate, 120, true, null, e.on) { lo[x.s("key")] = e.copy(rate = it) }
                        In("bags", e.bags, 90, false, o["bags"], e.on) { lo[x.s("key")] = e.copy(bags = it) }; In("boxes", e.boxes, 90, false, o["boxes"], e.on) { lo[x.s("key")] = e.copy(boxes = it) }
                        Cell(if (e.on) rupeesSign(amountOf(e)) else "", 120, true, true)
                    }
                    HorizontalDivider(color = Color(0xFFE5ECE7)) }
            }
        } }
        // the sums (the web's): goods, commission, deductions, the Patti amount rounded to the rupee, the advance taken back
        val chosenArr = arrList.filter { arr[keyOf(it)]?.on == true }; val chosenLo = loList.filter { loRow(it).on }
        val soldMilli = rows.sumOf { rowMilli(it) }
        val totalMilli = soldMilli + chosenArr.sumOf { parseMilli(arr[keyOf(it)]!!.qty) ?: 0 } + chosenLo.sumOf { parseMilli(loRow(it).qty) ?: 0 }
        val totalBags = rows.sumOf { whole(it.bags) } + chosenArr.sumOf { whole(arr[keyOf(it)]!!.bags) } + chosenLo.sumOf { whole(loRow(it).bags) }
        val totalBoxes = rows.sumOf { whole(it.boxes) + it.more.sumOf { m -> whole(m.boxes) } } + chosenArr.sumOf { whole(arr[keyOf(it)]!!.boxes) } + chosenLo.sumOf { whole(loRow(it).boxes) }
        val goods = rows.sumOf { amountOf(it) } + chosenArr.sumOf { amountOf(arr[keyOf(it)]!!) } + chosenLo.sumOf { amountOf(loRow(it)) }
        val bp = pct.trim().toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.let { Math.round(it * 100) } ?: 0L
        val commission = Math.floorDiv(goods * bp + 5000, 10000)
        // Cooly by pack type (Settings): each of the farmer's load lines of the Patti date, its boxes at its pack type's cooly (none chosen: Box), its bags at the Bag
        // pack type; no pack types: the older per box / big box / bag rates. Postage: the Settings amount once per Patti. Worked out until typed over.
        val pr = p.optJSONObject("packRates") ?: JSONObject(); val rateOf = { v: String -> toPaise(v) ?: 0L }; val hasS = { v: String -> v.trim().isNotEmpty() }
        val big = minOf(totalBoxes, p.optInt("bigBoxes")); val bigRate = if (hasS(pr.s("coolyBigBox"))) pr.s("coolyBigBox") else pr.s("coolyBox")
        val coolyAuto = if (hasS(pr.s("coolyBox")) || hasS(pr.s("coolyBag")) || hasS(pr.s("coolyBigBox"))) (totalBoxes - big) * rateOf(pr.s("coolyBox")) + big * rateOf(bigRate) + totalBags * rateOf(pr.s("coolyBag")) else null
        val pts = p.optJSONArray("packTypes").objs(); val plines = p.optJSONArray("packLines").objs()
        val packs = linkedMapOf<String, Triple<String, Int, String>>()
        fun addPack(label: String, n: Int, rate: String) { if (n <= 0) return; val k = "$label|$rate"; val x = packs[k]; packs[k] = Triple(label, (x?.second ?: 0) + n, rate) }
        val isBag = { x: JSONObject -> x.s("name").contains("bag", true) }; val bagPt = pts.firstOrNull(isBag)
        val boxPt = pts.firstOrNull { it.s("name").trim().equals("box", true) } ?: pts.firstOrNull { !isBag(it) }
        plines.forEach { l -> val pt = l.s("packType").takeIf { it.isNotBlank() }?.let { id -> pts.firstOrNull { it.s("id") == id } } ?: boxPt
            if (pt != null) { if (isBag(pt)) addPack(pt.s("name"), l.optInt("boxes") + l.optInt("bags"), pt.s("cooly")) else { addPack(pt.s("name"), l.optInt("boxes"), pt.s("cooly")); if (bagPt != null) addPack(bagPt.s("name"), l.optInt("bags"), bagPt.s("cooly")) } }
            else { addPack(if (l.s("boxSize") == "big") "big box" else "box", l.optInt("boxes"), if (l.s("boxSize") == "big") bigRate else pr.s("coolyBox")); addPack("bag", l.optInt("bags"), pr.s("coolyBag")) } }
        val packList = packs.values.filter { it.second > 0 }
        val byPacks = if (plines.isNotEmpty() && (pts.any { hasS(it.s("cooly")) } || hasS(pr.s("coolyBox")) || hasS(pr.s("coolyBag")) || hasS(pr.s("coolyBigBox")))) packList.sumOf { it.second * rateOf(it.third) } else null
        val postageFlat = if (hasS(pr.s("postageBox"))) rateOf(pr.s("postageBox")) else null
        val autoDed = mapOf("cooly" to (byPacks ?: coolyAuto), "postage" to postageFlat)
        val dedOf = { k: String -> autoDed[k]?.takeIf { k !in typedDed }?.let { rupeeField(it) } ?: ded[k].orEmpty() }
        val autoNote = { k: String -> if (autoDed[k] == null || k in typedDed) null else when {
            k == "cooly" && byPacks != null -> packList.joinToString(" + ") { "${it.second} ${it.first} × ₹${it.third.ifBlank { "0" }}" } + " (loads of the day)"
            k == "cooly" && big > 0 -> "${totalBoxes - big} small box × ₹${pr.s("coolyBox").ifBlank { "0" }} + $big big box × ₹${bigRate.ifBlank { "0" }} + $totalBags bag × ₹${pr.s("coolyBag").ifBlank { "0" }}"
            k == "postage" -> "₹${pr.s("postageBox").ifBlank { "0" }} per Patti (Settings)"
            else -> "$totalBoxes box × ₹${pr.s(k + "Box").ifBlank { "0" }} + $totalBags bag × ₹${pr.s(k + "Bag").ifBlank { "0" }}" } }
        val money = { k: String -> toPaise(dedOf(k)) ?: 0 }
        val taken = commission + listOf("freight", "cooly", "koni", "postage", "other", "cottonBox").sumOf { money(it) }
        val net = (goods - taken).let { if (it > 0) Math.floorDiv(it + 50, 100) * 100 else it }; val deduction = goods - net
        val adv = toPaise(advance) ?: 0; val outstanding = p.optLong("advanceOutstandingPaise"); val balance = p.optLong("balancePaise")
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Row(Modifier.padding(14.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Total kg: ${kgText(totalMilli)} kg" + (if (chosenArr.isNotEmpty() && lines.isNotEmpty()) " (sold ${kgText(soldMilli)} + arrivals ${kgText(totalMilli - soldMilli)})" else "") +
                    (if (totalBags > 0) " · Bags $totalBags" else "") + if (totalBoxes > 0) " · Boxes $totalBoxes" else "", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text("Total vegetable value: ${rupeesSign(goods)}", color = Muted)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { Num(tr("Commission %"), pct, Modifier.width(170.dp)) { pct = it }; Text("Commission: ${rupeesSign(commission)}") }
                p.optJSONObject("charges")?.takeIf { it.optLong("rentPaise") > 0 }?.let { c -> Text("Freight includes the vehicle rent of the farmer's loads ${rupeesSign(c.optLong("rentPaise"))} (" + c.optJSONArray("rentShares").objs().joinToString(", ") { "${it.s("no")} ${rupeesSign(it.optLong("amountPaise"))}" } + ")", color = Muted, fontSize = 14.sp) }
                listOf(listOf("freight" to "Freight (₹)", "cooly" to "Cooly (₹)", "koni" to "Koni (₹)"), listOf("postage" to "Postage (₹)", "cottonBox" to "Cotton box (₹)", "other" to "Others (₹)")).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pair.forEach { (k, l) -> Column(Modifier.weight(1f)) { Num(tr(l), dedOf(k), Modifier.fillMaxWidth()) { if (k !in typedDed) typedDed.add(k); ded[k] = it }
                        autoNote(k)?.let { Text(it, color = Muted, fontSize = 12.sp) } } } } }
                if (outstanding > 0) Num("Advance (₹) · up to ${rupeesSign(minOf(outstanding, maxOf(0, net)))}", advance, Modifier.fillMaxWidth()) { advance = it }
                else Text(tr("Advance: no advance outstanding"), color = Muted)
                if ((p.optJSONObject("charges")?.optInt("count") ?: 0) > 0) Text("Freight, cooly, postage, cotton box and others are from ${p.optJSONObject("charges")!!.optInt("count")} load(s) of this farmer; change them if the vehicle's charges are shared with other farmers.", color = Muted, fontSize = 14.sp)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Deduction total: ${rupeesSign(deduction)}", color = Muted)
                Text("Patti amount: ${rupeesSign(net)}", fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Row(verticalAlignment = Alignment.CenterVertically) { Text("Advance outstanding (paid to the farmer earlier): ${rupeesSign(outstanding)}", Modifier.weight(1f), color = Muted)
                    if (vm.can("vegapprove")) TextButton({ vm.openParty(vendorId) }) { Text("+ " + tr("Give advance")) } }
                Text("Balance payable on this Patti: ${rupeesSign(net - adv)}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Opening balance (owed to the farmer, advance aside): ${rupeesSign(balance + outstanding)}", color = Muted)
                Text("Amount to be paid: ${rupeesSign(balance + outstanding + net - adv)}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                if (outstanding - adv > 0) Text("${rupeesSign(outstanding - adv)} of the advance stays outstanding, for a later Patti.", color = Muted)
                OutlinedTextField(note, { note = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Remarks")) }, keyboardOptions = NoSuggest)
            }
        } }
        ErrorLine(err)
        fun save() {
            err = ""
            lines.indices.firstOrNull { rowOver(it).isNotEmpty() }?.let { i -> err = "${lines[i].s("itemName")}: ${rowOver(i).values.first()}"; return }
            chosenArr.firstOrNull { arrOver(it).isNotEmpty() }?.let { a -> err = "${a.s("itemName")} (${a.s("no")}): ${arrOver(a).values.first()}"; return }
            chosenArr.firstOrNull { (parseMilli(arr[keyOf(it)]!!.qty) ?: 0) <= 0 || (parsePaise(arr[keyOf(it)]!!.rate) ?: 0) <= 0 }?.let { a ->
                err = if ((parsePaise(arr[keyOf(a)]!!.rate) ?: 0) <= 0) "Enter the rate for ${a.s("itemName")} (${a.s("no")})" else "${a.s("itemName")} (${a.s("no")}): enter the kg"; return }
            chosenLo.firstOrNull { (parseMilli(loRow(it).qty) ?: 0) <= 0 || (parsePaise(loRow(it).rate) ?: 0) <= 0 }?.let { x -> err = "${x.s("itemName")} leftover (${x.s("no")}): enter the kg and the rate per kg"; return }
            chosenLo.firstOrNull { loOver(it).isNotEmpty() }?.let { x -> err = "${x.s("itemName")} (${x.s("no")}): ${loOver(x).values.first()}"; return }
            if (lines.isEmpty() && chosenArr.isEmpty() && chosenLo.isEmpty()) { err = "Nothing to put in the Patti: tick an arrival to pay"; return }
            if (rows.any { (parseMilli(it.qty) ?: 0) <= 0 }) { err = "Enter the Patti kg on every row"; return }   // the row's own kg (the lines more apart)
            if (net < 0) { err = "The deductions are more than the goods are worth"; return }
            if (adv > outstanding) { err = "The advance collected is more than the advance outstanding"; return }
            if (adv > net) { err = "The advance collected is more than the Patti amount"; return }
            busy = true
            val body = JSONObject().put("vendorId", vendorId).put("date", date).put("commissionPct", pct).put("note", note).put("advance", advance)
            if (only) body.put("only", true)
            listOf("freight", "cooly", "koni", "postage", "other", "cottonBox").forEach { body.put(it, dedOf(it)) }
            body.put("rows", JSONArray().also { a -> lines.forEachIndexed { i, l -> val r = rows[i]; val o = JSONObject().put("key", l.s("key")).put("qty", r.qty).put("rate", r.rate).put("bags", r.bags).put("boxes", r.boxes)
                if (r.more.isNotEmpty()) o.put("more", JSONArray().also { m -> r.more.forEach { x -> m.put(JSONObject().put("qty", x.qty).put("rate", x.rate).put("boxes", x.boxes)) } }); a.put(o) } })
            body.put("arrivals", JSONArray().also { a -> chosenArr.forEach { x -> val e = arr[keyOf(x)]!!; a.put(JSONObject().put("arrivalId", x.s("arrivalId")).put("lineId", x.s("lineId")).put("qty", e.qty).put("rate", e.rate).put("bags", e.bags).put("boxes", e.boxes)) } })
            body.put("leftover", JSONArray().also { a -> chosenLo.forEach { x -> val e = loRow(x); a.put(JSONObject().put("loadId", x.s("loadId")).put("lineId", x.s("lineId")).put("qty", e.qty).put("rate", e.rate).put("bags", e.bags).put("boxes", e.boxes)) } })
            vm.viewModelScopeLaunch {
                try { val r = vm.api.send("/veg/farmer-patti", "POST", body); vm.toast = "${r.s("pattiNo")} made"
                    made = JSONObject().put("id", r.s("id")).put("pattiNo", r.s("pattiNo")).put("farmer", p.optJSONObject("farmer")?.s("name").orEmpty()).put("netPaise", r.optJSONObject("figures")?.optLong("netPayablePaise") ?: 0)
                    vendorId = ""; d = null; qReload() }
                catch (e: Exception) { err = e.message ?: "Could not save" }
                busy = false
            }
        }
        Row(Modifier.fillMaxWidth().background(Color(0xFFFFF8E1)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${kgText(totalMilli)} kg" + (if (totalBags > 0) " · $totalBags bags" else "") + (if (totalBoxes > 0) " · $totalBoxes boxes" else "") + " · Patti amount ${rupeesSign(net)}", Modifier.weight(1f), fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (loadBad.isNotEmpty()) Text("✗ Not saved until the Load check matches: ${loadBad.joinToString(", ")}", color = Bad, modifier = Modifier.padding(end = 10.dp))
            Button({ save() }, enabled = !busy && loadBad.isEmpty() && (lines.isNotEmpty() || chosenArr.isNotEmpty() || chosenLo.isNotEmpty()), modifier = Modifier.height(56.dp)) { Text(if (busy) "Saving…" else "Save Patti", fontSize = 19.sp) }
        }
    }
}

/** The Patti's Load check: for each vegetable loaded on the Patti date, loaded / sold on arrivals and Retail bills / wasted / opened / left; a row that does not add up stops Save Patti. */
@Composable
private fun LoadCheckCard(rows: List<JSONObject>, date: String) {
    val bad = rows.filter { !it.optBoolean("matches") }
    fun why(r: JSONObject): String { val o = r.optJSONObject("over") ?: JSONObject(); val d = r.optJSONObject("drift") ?: JSONObject()
        return listOfNotNull(if (o.optInt("boxes") != 0 || o.optInt("bags") != 0) "${q3(JSONObject().put("boxes", o.optInt("boxes")).put("bags", o.optInt("bags")))} more sold than loaded" + if (r.optBoolean("unlinked")) " (an arrival did not pick its load)" else "" else null,
            if (d.optInt("boxes") != 0 || d.optInt("bags") != 0 || d.optLong("kgMilli") != 0L) "the load's stock count differs from its bills by ${q3(JSONObject().put("boxes", Math.abs(d.optInt("boxes"))).put("bags", Math.abs(d.optInt("bags"))).put("kgMilli", Math.abs(d.optLong("kgMilli"))))} (a bill or arrival deleted or changed?)" else null).joinToString("; ") }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Load check · loads of ${dmyOf(date)}  " + if (bad.isNotEmpty()) "✗ ${bad.size} do not match" else "✓ All match the load", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (bad.isNotEmpty()) Bad else Good)
        DataGrid(listOf(TCol("itemName", "Vegetable"), TCol("loads", "Load", text = { it.optJSONArray("loads")?.let { a -> (0 until a.length()).joinToString(", ") { i -> a.optString(i) } }.orEmpty() }),
            TCol("loaded", "Loaded", text = { q3(it.optJSONObject("loaded")) }),
            TCol("arrivals", "Sold on arrivals", text = { q3(it.optJSONObject("arrivals")) + (it.optJSONObject("arrivals")?.optJSONArray("nos")?.let { a -> if (a.length() > 0) "\n" + (0 until a.length()).joinToString(", ") { i -> a.optString(i) } else "" } ?: "") }),
            TCol("retail", "Sold on Retail bills", text = { q3(it.optJSONObject("retail")) + (it.optJSONObject("retail")?.optJSONArray("nos")?.let { a -> if (a.length() > 0) "\n" + (0 until a.length()).joinToString(", ") { i -> a.optString(i) } else "" } ?: "") }),
            TCol("wasted", "Wastage", text = { q3(it.optJSONObject("wasted")) }), TCol("opened", "Opened (loose kg)", text = { q3(it.optJSONObject("opened")) }),
            TCol("left", "Left", text = { q3(it.optJSONObject("left")) + (it.optJSONObject("kept")?.takeIf { k -> k.optInt("boxes") != 0 || k.optInt("bags") != 0 }?.let { k -> "\n${q3(k)} kept by the shop (Patti)" } ?: "") }),
            TCol("check", "Check", text = { if (it.optBoolean("matches")) "✓ Matches" else "✗ " + why(it) })), rows, null, null)
        if (bad.isNotEmpty()) Text(tr("The Patti cannot be saved until every row matches: open the arrivals and Retail bills listed, and Load stock, and correct the one that is wrong."), color = Bad, fontSize = 14.sp)
    } }
}

/** Add cash sale (the web's CashSaleAdd): a cash sale of this farmer's vegetable on the Patti date, saved as a Sales entry line and added to this Patti; Edit / Remove. */
@Composable
private fun CashSales(vm: PosViewModel, vendorId: String, date: String, tick: Int, onChanged: () -> Unit) {
    val (mine, _, _) = rememberLoad(vm, vendorId, tick) { vm.api.get("/veg/farmer-patti/cash-sales?vendorId=$vendorId") }
    var open by remember { mutableStateOf(false) }; var customerId by remember { mutableStateOf("") }; var itemId by remember { mutableStateOf("") }; var qty by remember { mutableStateOf("") }; var rate by remember { mutableStateOf("") }
    var fix by remember { mutableStateOf<JSONObject?>(null) }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }; var rm by remember { mutableStateOf<JSONObject?>(null) }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Button({ open = !open }) { Text((if (open) "− " else "+ ") + tr("Add cash sale")) }
        val rows = mine?.optJSONArray("rows").objs()
        if (rows.isNotEmpty()) DataGrid(listOf(TCol("date", "Date", "date"), TCol("customer", "Customer"), TCol("itemName", "Vegetable"), TCol("qtyMilli", "kg", "qty"), TCol("ratePaise", "Rate", "money"), TCol("amountPaise", "Amount", "money")),
            rows, null, null, action = { r -> OutlinedButton({ fix = JSONObject().put("id", r.s("id")).put("itemId", r.s("itemId")).put("qty", kgText(r.optLong("qtyMilli")).replace(",", "")).put("rate", rupeeField(r.optLong("ratePaise"))) }) { Text(tr("Edit")) }
                TextButton({ rm = r }) { Text(tr("Remove"), color = Bad) } })
        if (open) {
            Text("A cash sale of this farmer's vegetable, dated ${dmyOf(date)}. No customer name is needed. It is saved as a Sales entry line and added to this Patti.", color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Picker(tr("Customer (blank = cash bill)"), vm.customers.firstOrNull { it.id == customerId }?.label().orEmpty(), listOf(Party("", "— cash bill —", "", "", "", null)) + vm.customers, { it.label() }, Modifier.weight(1.5f)) { customerId = it.id }
                Picker(tr("Vegetable"), vm.items.firstOrNull { it.id == itemId }?.name.orEmpty(), vm.items, { (if (it.code.isNotBlank()) it.code + " · " else "") + it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, Modifier.weight(1.5f), code = { it.code }) { itemId = it.id }
                Num(tr("Kg"), qty, Modifier.weight(1f)) { qty = it }; Num(tr("Rate ₹/kg"), rate, Modifier.weight(1f)) { rate = it }
                Button({ err = ""
                    if (itemId.isBlank() || (parseMilli(qty) ?: 0) <= 0 || parsePaise(rate) == null) { err = "Choose the vegetable and enter the kg and the rate"; return@Button }
                    busy = true; vm.viewModelScopeLaunch { try { vm.api.send("/veg/farmer-patti/cash-sale", "POST", JSONObject().put("vendorId", vendorId).put("date", date).put("customerId", customerId).put("itemId", itemId).put("qty", qty).put("rate", rate))
                        vm.toast = "Cash sale added"; itemId = ""; qty = ""; rate = ""; onChanged() } catch (e: Exception) { err = e.message ?: "" }; busy = false } }, enabled = !busy) { Text(if (busy) "Adding…" else "Add to this Patti") }
            }
        }
        ErrorLine(err)
    } }
    fix?.let { f -> var itemF by remember(f) { mutableStateOf(f.s("itemId")) }; var qF by remember(f) { mutableStateOf(f.s("qty")) }; var rF by remember(f) { mutableStateOf(f.s("rate")) }
        AlertDialog(onDismissRequest = { fix = null }, title = { Text(tr("Correct the cash sale")) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Picker(tr("Vegetable"), vm.items.firstOrNull { it.id == itemF }?.name.orEmpty(), vm.items, { it.name + if (it.variety.isNotBlank()) " · ${it.variety}" else "" }, code = { it.code }) { itemF = it.id }
            Num(tr("Kg"), qF, Modifier.fillMaxWidth()) { qF = it }; Num(tr("Rate ₹/kg"), rF, Modifier.fillMaxWidth()) { rF = it }; ErrorLine(err) } },
            confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/farmer-patti/cash-sales/${f.s("id")}", "PUT", JSONObject().put("itemId", itemF).put("qty", qF).put("rate", rF)); vm.toast = "Cash sale corrected"; fix = null; onChanged() } catch (e: Exception) { err = e.message ?: "" } } }) { Text(tr("Save")) } },
            dismissButton = { TextButton({ fix = null }) { Text(tr("Cancel")) } }) }
    rm?.let { r -> AlertDialog(onDismissRequest = { rm = null }, title = { Text("Remove this cash sale: ${r.s("itemName")} ${kgText(r.optLong("qtyMilli"))} kg, ${rupeesSign(r.optLong("amountPaise"))}?") },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/farmer-patti/cash-sales/${r.s("id")}/delete", "POST", JSONObject()); vm.toast = "Cash sale removed"; onChanged() } catch (e: Exception) { err = e.message ?: "" }; rm = null } }) { Text(tr("Remove")) } },
        dismissButton = { TextButton({ rm = null }) { Text(tr("Cancel")) } }) }
}

// ------------------------------------------------------------------ Purchase & Patti (the web's PattiList, VegPurchase.jsx)
// The list is native; a Patti's own page, a new Patti, Buy & deliver, editing a Farmer's Patti and printing many at once open the web page inside the app.

@Composable
fun PattiListScreen(vm: PosViewModel) {
    var from by remember { mutableStateOf(vm.dayFor.ifBlank { nToday() }) }; var to by remember { mutableStateOf(vm.dayFor.ifBlank { nToday() }) }; var status by remember { mutableStateOf(vm.pattiStatus) }; var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.pattiStatus = "" }
    val pay = if (status in listOf("pending", "partial", "paid")) status else ""; val st = if (pay.isNotBlank()) "confirmed" else status
    val (d, err, reload) = rememberLoad(vm, from, to, status, q) { vm.api.get("/veg/pattis?from=$from&to=$to&status=$st&payStatus=$pay&q=" + java.net.URLEncoder.encode(q, "UTF-8")) }
    val buyer = vm.can("veg") || vm.can("vegpurchase")
    var ask by remember { mutableStateOf<Pair<String, JSONObject>?>(null) }
    Frame(vm, tr("Purchase & Patti"), wide = 1600.dp) {
        Head(tr("Purchase · Patti"), "Drafts stay at the top until they are confirmed into stock.") {
            if (buyer) Button({ vm.go("/veg/pattis/new") }) { Text("+ " + tr("New Patti")) }
            if (vm.can("veg") || (vm.can("vegpurchase") && vm.can("vegsell"))) OutlinedButton({ vm.go("/veg/buy-deliver") }) { Text("+ " + tr("Buy & deliver")) }
            OutlinedButton({ vm.error = ""; vm.screen = "web:/veg/pattis" }) { Text(tr("Print many (web)")) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("" to "All", "draft" to "Drafts", "confirmed" to "Confirmed", "cancelled" to "Cancelled", "pending" to "Payment pending", "partial" to "Part paid", "paid" to "Paid").forEach { (k, w) -> FilterChip(status == k, { status = k }, { Text(tr(w)) }) }
        }
        DateRangeBar(from, to) { a, b -> from = a; to = b }
        OutlinedTextField(q, { q = it }, Modifier.width(380.dp), singleLine = true, keyboardOptions = NoSuggest, placeholder = { Text(tr("Patti, vendor, vegetable")) })
        ErrorLine(err)
        val list = d?.optJSONArray("pattis").objs() ?: run { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        if (list.isEmpty()) { Text(tr("No Pattis in these dates."), color = Muted); return@Frame }
        val live = list.filter { it.s("status") != "cancelled" }
        val tot = JSONObject().put("receivedMilli", live.sumOf { it.optLong("receivedMilli") }).put("acceptedMilli", live.sumOf { it.optLong("acceptedMilli") }).put("bags", live.sumOf { it.optInt("bags") })
            .put("boxes", live.sumOf { it.optInt("boxes") }).put("netPayablePaise", live.sumOf { it.optLong("netPayablePaise") }).put("balancePaise", live.sumOf { it.optLong("balancePaise") })
        DataGrid(listOf(TCol("pattiNo", "Patti"), TCol("date", "Date", "date"), TCol("vendor", "Vendor"), TCol("items", "Vegetables"), TCol("receivedMilli", "Received", "qty"), TCol("acceptedMilli", "Accepted", "qty"),
            TCol("bags", "Bags", "num", text = { if (it.optInt("bags") == 0) "" else "${it.optInt("bags")}" }), TCol("boxes", "Boxes", "num", text = { if (it.optInt("boxes") == 0) "" else "${it.optInt("boxes")}" }),
            TCol("netPayablePaise", "Net payable", "money"), TCol("balancePaise", "Balance payable", "money"),
            TCol("status", "Status", text = { p -> p.s("status").replaceFirstChar { it.uppercase() } + (when (p.s("payStatus")) { "pending" -> " · Pending"; "partial" -> " · Part paid"; "paid" -> " · Paid"; else -> "" }) +
                if (p.optInt("pendingInspection") > 0 && p.s("status") == "draft") " · ${p.optInt("pendingInspection")} to inspect" else "" })),
            list, tot, onRow = { p -> vm.go("/veg/pattis/" + p.s("id")) }, strike = { it.s("status") == "cancelled" }, action = { p ->
                if (buyer && p.s("wasteOf").isBlank()) when {
                    p.s("status") == "cancelled" -> { OutlinedButton({ ask = "restore" to p }) { Text(tr("Edit")) }; TextButton({ ask = "purge" to p }) { Text(tr("Delete"), color = Bad) } }
                    else -> {
                        if (p.s("status") == "draft") OutlinedButton({ vm.go("/veg/pattis/${p.s("id")}/edit") }) { Text(tr("Edit")) }
                        if (p.s("status") == "confirmed") OutlinedButton({ vm.go("/veg/pattis/" + p.s("id")) }) { Text(tr(if (p.s("source") == "sales") "Edit" else "Open")) }
                        if (p.s("status") == "draft" || (p.s("status") == "confirmed" && p.s("source") == "sales")) TextButton({ ask = "cancel" to p }) { Text(tr("Delete"), color = Bad) }
                    }
                }
            })
    }
    ask?.let { (what, p) -> when (what) {
        "restore" -> ReasonDialog("Bring back ${p.s("pattiNo")}", "A cancelled Patti is brought back so its date and figures can be corrected. A draft goes back to draft; a Farmer's Patti is confirmed again with its sales (not possible if one of them is in another Patti now). The reason is kept.",
            "Why?", "Bring back and edit", false, { ask = null }) { why -> val r = vm.api.send("/veg/pattis/${p.s("id")}/restore", "POST", JSONObject().put("reason", why)); ask = null; reload()
                vm.go(if (r.s("status") == "draft") "/veg/pattis/${p.s("id")}/edit" else "/veg/pattis/${p.s("id")}") }
        "purge" -> ReasonDialog("Delete ${p.s("pattiNo")} for good", "The cancelled Patti is removed from the list for good. It holds nothing now. Not possible if a payment was ever linked to it. The reason is kept in the activity log.",
            "Why?", "Delete for good", true, { ask = null }) { why -> vm.api.send("/veg/pattis/${p.s("id")}?reason=" + java.net.URLEncoder.encode(why, "UTF-8"), "DELETE", null); vm.toast = "Patti deleted"; ask = null; reload() }
        else -> ReasonDialog("Delete ${p.s("pattiNo")}", if (p.s("status") == "draft") "The draft is kept, marked cancelled." else "The Patti is deleted: its sales and unsold stock are freed to go in a new Patti. Not possible while money is paid on it: reverse that payment first.",
            "Why?", "Delete Patti", true, { ask = null }) { why -> vm.api.send("/veg/pattis/${p.s("id")}/cancel", "POST", JSONObject().put("reason", why)); vm.toast = "Patti deleted"; ask = null; reload() }
    } }
}
