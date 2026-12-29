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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject

// A Patti's own page (finance-frontend src/veg/VegPurchase.jsx PattiDetail, PattiPaper, CorrectSheet, LetInSheet, EditFarmerPattiSheet, PattiTrace;
// VegPattiSales.jsx PattiSalesTools, AddSalesSheet, CloseSheet; VegChanges.jsx deleteWithLinks), native. Splitting a Patti opens the web page.

fun PosViewModel.openPatti(id: String, print: Boolean = false) { pattiId = id; pattiPrint = print; error = ""; screen = "patti" }

private val EDIT_DEDUCTIONS = listOf(Triple("freight", "Freight", "Freight"), Triple("cooly", "Cooly", "Cooly"), Triple("koni", "Koni", "Koni"), Triple("postage", "Postage", "Postage"), Triple("other", "Advance", "Others"), Triple("cottonBox", "Cotton box", "Cotton box"))
private fun deductionKind(c: JSONObject): String { val l = c.s("label"); return when {
    c.s("type") == "commission" -> "commission"; Regex("freight|வாடகை", RegexOption.IGNORE_CASE).containsMatchIn(l) -> "freight"; Regex("cool|hamali|கூலி", RegexOption.IGNORE_CASE).containsMatchIn(l) -> "cooly"
    Regex("koni|gunny|கோணி", RegexOption.IGNORE_CASE).containsMatchIn(l) -> "koni"; Regex("postage|தபால்", RegexOption.IGNORE_CASE).containsMatchIn(l) -> "postage"; Regex("cotton|காட்டன்", RegexOption.IGNORE_CASE).containsMatchIn(l) -> "cottonBox"; else -> "advance" } }
/** On the printed Patti a vegetable sold at one rate is one line (the web's pattiPrintLines). */
private fun pattiPrintLines(lines: List<JSONObject>): List<JSONObject> { val out = mutableListOf<JSONObject>(); val at = mutableMapOf<String, JSONObject>()
    for (l in lines) { if (l.optLong("splitMilli") > 0 && l.optLong("receivedMilli") <= 0) continue
        val kg = if (l.has("payableMilli") && !l.isNull("payableMilli")) l.optLong("payableMilli") else l.optLong("acceptedMilli")
        val k = l.s("itemId").ifBlank { l.s("itemName") } + "|" + l.optLong("ratePaise") + if (l.optBoolean("mudakku")) "|mud" else ""
        val g = at[k]; if (g == null) { val n = JSONObject(l.toString()).put("itemName", l.s("itemName").replace(Regex(" · leftover \\([^)]*\\)$"), "")).put("payableMilli", kg).put("trays", l.optInt("trays")).put("boxes", l.optInt("boxes")).put("amountPaise", l.optLong("amountPaise")); at[k] = n; out += n }
        else g.put("payableMilli", g.optLong("payableMilli") + kg).put("trays", g.optInt("trays") + l.optInt("trays")).put("boxes", g.optInt("boxes") + l.optInt("boxes")).put("amountPaise", g.optLong("amountPaise") + l.optLong("amountPaise")) }
    return out }
private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
private fun m2(p: Long) = String.format(java.util.Locale.US, "%,.2f", p / 100.0)

/** The Farmer's Patti paper (the web's PattiPaper) as a page, printed from a WebView (any printer, or Save as PDF to send on WhatsApp). */
fun pattiPaperHtml(p: JSONObject, landscape: Boolean): String {
    val f = p.optJSONObject("figures") ?: JSONObject(); val shop = p.optJSONObject("shop") ?: JSONObject(); val v = p.optJSONObject("vendor") ?: JSONObject()
    val sum = linkedMapOf("commission" to 0L, "freight" to 0L, "cooly" to 0L, "koni" to 0L, "postage" to 0L, "advance" to 0L, "cottonBox" to 0L)
    p.optJSONArray("charges").objs().filter { it.s("type") != "our_expense" }.forEach { c -> val k = deductionKind(c); sum[k] = (sum[k] ?: 0) + c.optLong("amountPaise") }
    val lines = p.optJSONArray("lines").objs(); val pl = pattiPrintLines(lines)
    val bags = lines.sumOf { it.optInt("trays") }; val boxes = lines.sumOf { it.optInt("boxes") }; val totalKg = pl.sumOf { it.optLong("payableMilli") }
    val deduction = f.optLong("goodsPaise") - f.optLong("netPayablePaise"); val paid = p.optLong("paidPaise"); val adv = p.optJSONObject("advance")
    val advLine = if (adv != null && adv.optLong("beforePaise") > 0) (if (adv.optLong("takenPaise") > 0) "Advance <b>${m2(adv.optLong("beforePaise"))}</b> − Collected <b>${m2(adv.optLong("takenPaise"))}</b> = Pending <b>${m2(adv.optLong("afterPaise"))}</b>" else "Pending Advance <b>${m2(adv.optLong("afterPaise"))}</b>") else ""
    val remaining = if (p.s("status") == "confirmed") p.optLong("balancePaise") else f.optLong("netPayablePaise") - p.optLong("advancePaise") - paid
    val rows = pl.mapIndexed { i, l -> "<tr><td>${i + 1}</td><td><b>${esc(l.s("itemName"))}${if (l.optBoolean("mudakku")) " Mudakku" else ""}</b>${if (l.s("localName").isNotBlank() || l.optBoolean("mudakku")) "<div class=ta>${esc(listOf(l.s("localName"), if (l.optBoolean("mudakku")) "முடக்கு" else "").filter { it.isNotBlank() }.joinToString(" "))}</div>" else ""}</td>" +
        "<td class=r>${if (l.optInt("trays") > 0) l.optInt("trays") else ""}</td><td class=r>${if (l.optInt("boxes") > 0) l.optInt("boxes") else ""}</td><td class=r>${kgText(l.optLong("payableMilli"))}</td><td class=r>${m2(l.optLong("ratePaise"))}</td><td class=r>${m2(l.optLong("amountPaise"))}</td></tr>" }.joinToString("")
    val ded = listOf("commission" to "Commission", "freight" to "Freight", "cooly" to "Cooly", "koni" to "Koni", "postage" to "Postage", "advance" to "Others", "cottonBox" to "Cotton box").joinToString("") { (k, l) -> "<div><span>$l</span><span>${m2(sum[k] ?: 0)}</span></div>" }
    val name = shop.s("nameTa").ifBlank { shop.s("name") }
    return """<!doctype html><html><head><meta charset="utf-8"><style>@page{size:A4 ${if (landscape) "landscape" else "portrait"};margin:10mm}body{font-family:sans-serif;font-size:14px;color:#000}
h1{margin:0;font-size:24px;text-align:center}.c{text-align:center}.meta{display:flex;justify-content:space-between;margin:10px 0;border-top:2px solid #000;border-bottom:2px solid #000;padding:6px 0}
table{width:100%;border-collapse:collapse}th,td{border:1px solid #000;padding:4px 6px}th{background:#eee}.r{text-align:right}.ta{font-size:12px}.sum{display:flex;gap:20px;margin-top:10px}
.sum>div{flex:1;border:1px solid #000;padding:6px}.sum div div{display:flex;justify-content:space-between;padding:2px 0}.tot{border-top:1px solid #000;font-weight:bold}.for{text-align:right;margin-top:24px}</style></head><body>
${if (shop.s("blessing").isNotBlank()) "<div class=c>${esc(shop.s("blessing"))}</div>" else ""}<h1>${esc(name)}</h1>${if (shop.s("nameTa").isNotBlank() && shop.s("name").isNotBlank()) "<div class=c><b>${esc(shop.s("name"))}</b></div>" else ""}
${listOf(shop.s("tagline"), listOf(shop.s("shopNo"), shop.s("address")).filter { it.isNotBlank() }.joinToString(", "), shop.s("phone")).filter { it.isNotBlank() }.joinToString("") { "<div class=c>${esc(it)}</div>" }}
<div class=meta><div>Party <b>${esc(v.s("name"))}</b> ${if (v.s("place").isNotBlank()) "<b>${esc(v.s("place"))}</b>" else ""}${if (advLine.isNotBlank()) "<div>$advLine</div>" else ""}</div><div>Patti No <b>${esc(p.s("pattiNo"))}</b><br>Patti Date <b>${dmyOf(p.s("date"))}</b></div></div>
<table><thead><tr><th>No.</th><th>Vegetable Name</th><th>Bags</th><th>Boxes</th><th>Kgs.</th><th>Rate</th><th>Amount</th></tr></thead><tbody>$rows</tbody>
<tfoot><tr><td colspan=2><b>TOTAL</b></td><td class=r>${if (bags > 0) bags else ""}</td><td class=r>${if (boxes > 0) boxes else ""}</td><td class=r>${kgText(totalKg)}</td><td>Value</td><td class=r><b>${m2(f.optLong("goodsPaise"))}</b></td></tr></tfoot></table>
<div class=sum><div>$ded<div class=tot><span>Total Deduction</span><span>${m2(deduction)}</span></div></div><div><div><span>Total Deduction</span><span>${m2(deduction)}</span></div><div class=tot><span>Patti Amount</span><b>${m2(f.optLong("netPayablePaise"))}</b></div>
${if (p.optLong("advancePaise") > 0) "<div><span>Less Advance</span><span>${m2(p.optLong("advancePaise"))}</span></div><div><span>Amount to Pay</span><b>${m2(f.optLong("netPayablePaise") - p.optLong("advancePaise"))}</b></div>" else ""}
<div><span>Paid Amount</span><span>${m2(paid)}</span></div><div class=tot><span>Remaining Balance</span><b>${m2(remaining)}</b></div></div></div><p class=for>for <b>${esc(shop.s("name"))}</b></p></body></html>"""
}

/** Prints a page of HTML on A4 through the Android print screen (a printer, or Save as PDF). */
fun printHtmlA4(ctx: android.content.Context, html: String, title: String, landscape: Boolean) {
    val w = android.webkit.WebView(ctx)
    w.webViewClient = object : android.webkit.WebViewClient() {
        override fun onPageFinished(v: android.webkit.WebView, url: String) {
            val pm = ctx.getSystemService(android.content.Context.PRINT_SERVICE) as android.print.PrintManager
            pm.print(title, v.createPrintDocumentAdapter(title), android.print.PrintAttributes.Builder().setMediaSize(if (landscape) android.print.PrintAttributes.MediaSize.ISO_A4.asLandscape() else android.print.PrintAttributes.MediaSize.ISO_A4).build())
        }
    }
    w.loadDataWithBaseURL(null, html, "text/html", "utf-8", null)
}

@Composable
fun PattiPageScreen(vm: PosViewModel) {
    val id = vm.pattiId; val ctx = LocalContext.current
    val (p, err, reload) = rememberLoad(vm, id) { vm.api.get("/veg/pattis/$id") }
    val (trace, _, _) = rememberLoad(vm, id) { try { vm.api.get("/veg/pattis/$id/trace") } catch (e: Exception) { JSONObject() } }
    var sheet by remember { mutableStateOf(vm.pattiPrint) }; var land by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf("") }
    val buy = vm.can("veg") || vm.can("vegpurchase"); val ap = vm.can("vegapprove")
    Frame(vm, p?.let { "Patti ${it.s("pattiNo")}" } ?: tr("Loading…"), wide = 1600.dp) {
        ErrorLine(err)
        if (p == null) { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        val f = p.optJSONObject("figures") ?: JSONObject(); val sales = p.s("source") == "sales"; val draft = p.s("status") == "draft"; val confirmed = p.s("status") == "confirmed"
        val lines = p.optJSONArray("lines").objs(); val v = p.optJSONObject("vendor") ?: JSONObject()
        if (sheet) {   // the Farmer's Patti paper: Portrait / Landscape and Print (or Save as PDF to send it on WhatsApp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton({ sheet = false }) { Text("‹ " + tr("Back")) }
                FilterChip(!land, { land = false }, { Text(tr("Portrait")) }); FilterChip(land, { land = true }, { Text(tr("Landscape")) })
                Button({ printHtmlA4(ctx, pattiPaperHtml(p, land), "Patti-${p.s("pattiNo")}", land) }) { Text("🖨 " + tr("Print / PDF")) }
            }
            Text(tr("Print, or choose Save as PDF in the print screen to send it on WhatsApp."), color = Muted)
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                androidx.compose.ui.viewinterop.AndroidView({ c -> android.webkit.WebView(c).apply { settings.useWideViewPort = true; settings.loadWithOverviewMode = true } },
                    Modifier.fillMaxWidth().height(900.dp)) { it.loadDataWithBaseURL(null, pattiPaperHtml(p, land), "text/html", "utf-8", null) }
            }
            return@Frame
        }
        OutlinedButton({ vm.error = ""; vm.screen = "pattis" }) { Text("‹ " + tr("Purchase · Patti")) }
        Head("Patti ${p.s("pattiNo")}", "${dmyOf(p.s("date"))} · ${v.s("name")}" + (p.optJSONObject("transport")?.let { t -> " · ${t.s("no")}" + if (t.s("lrNo").isNotBlank()) " LR ${t.s("lrNo")}" else "" } ?: "") +
            (if (p.s("confirmedBy").isNotBlank()) " · confirmed by ${p.s("confirmedBy")}" else "") + " · " + p.s("status").replaceFirstChar { it.uppercase() }) {
            Button({ sheet = true }) { Text("🖨 " + tr("Farmer's Patti")) }
            if (draft && buy) OutlinedButton({ vm.go("/veg/pattis/${p.s("id")}/edit") }) { Text(tr("Edit")) }
            if (draft && buy) Button({ dialog = "confirm" }) { Text(tr("Confirm into stock")) }
            if (confirmed && buy && p.optLong("balancePaise") > 0) Button({ dialog = "pay" }) { Text(tr("Pay vendor")) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (confirmed && ap && !sales) OutlinedButton({ dialog = "correct" }) { Text(tr("Correct rates")) }
            if (confirmed && ap && !sales && lines.any { it.optLong("rejectedMilli") - it.optLong("rejectApprovedMilli") > 0 }) OutlinedButton({ dialog = "letin" }) { Text(tr("Let rejected in")) }
            if (confirmed && sales && p.s("wasteOf").isBlank() && buy) OutlinedButton({ dialog = "edit" }) { Text(tr("Edit")) }
            if (confirmed && sales && p.s("wasteOf").isBlank() && buy && lines.any { !it.optBoolean("fromStock") && it.optLong("receivedMilli") > 0 }) OutlinedButton({ vm.screen = "web:/veg/pattis/${p.s("id")}" }) { Text(tr("Split Patti (web)")) }
            if (confirmed && sales && p.s("wasteOf").isBlank() && buy) TextButton({ dialog = "cancel" }) { Text(tr("Delete"), color = Bad) }
            if (confirmed && ap) TextButton({ dialog = "deletelinks" }) { Text(tr(if (sales) "Delete (payments reversed)" else "Delete")) }
            if (draft && buy) TextButton({ dialog = "cancel" }) { Text(tr("Cancel")) }
        }
        val bg = lines.sumOf { it.optInt("trays") }; val bx = lines.sumOf { it.optInt("boxes") }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(tr("Accepted"), kgText(f.optLong("acceptedMilli")) + " kg", "received ${kgText(f.optLong("receivedMilli"))} · short ${kgText(f.optLong("shortageMilli"))} · rejected ${kgText(f.optLong("rejectedMilli"))}", modifier = Modifier.weight(1f))
            Stat(tr("Total kg · bags"), kgText(f.optLong("receivedMilli")) + " kg" + if (bg > 0) " · $bg bags" else "", if (bx > 0) "$bx boxes" else "", modifier = Modifier.weight(1f))
            Stat(tr("Goods"), rupeesSign(f.optLong("goodsPaise")), modifier = Modifier.weight(1f))
            Stat(tr("Net payable to vendor"), rupeesSign(f.optLong("netPayablePaise")), if (confirmed) (if (p.optLong("advancePaise") > 0) "advance collected ${rupeesSign(p.optLong("advancePaise"))} · " else "") + "paid ${rupeesSign(p.optLong("paidPaise"))}" else "", modifier = Modifier.weight(1f))
            if (confirmed) Stat(tr("Balance payable"), rupeesSign(p.optLong("balancePaise")) + " · " + when (p.s("payStatus")) { "paid" -> "Paid"; "partial" -> "Part paid"; else -> "Pending" }, modifier = Modifier.weight(1f))
            if (!sales) Stat(tr("Landed cost"), rupeesSign(f.optLong("landedCostPaise")), modifier = Modifier.weight(1f))
        }
        p.optJSONObject("splitFrom")?.let { s -> Text("Split from Patti ${s.s("pattiNo")} (${s.s("vendorName")}). Its kg, boxes and bags stay as split: delete this Patti to give them back.", Modifier.clickable { vm.openPatti(s.s("id")) }, color = Muted) }
        val splits = p.optJSONArray("splits").objs()
        if (splits.isNotEmpty()) { Text(tr("Split to other farmers"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("pattiNo", "Patti"), TCol("vendorName", "Farmer"), TCol("lines", "Vegetables", text = { x -> x.optJSONArray("lines").objs().joinToString(", ") { "${it.s("itemName")} ${kgText(it.optLong("receivedMilli"))} @ ${rupeesSign(it.optLong("ratePaise"))}" } }),
                TCol("netPayablePaise", "Patti amount", "money")), splits, null, onRow = { vm.openPatti(it.s("id")) }) }
        if (sales && p.s("wasteOf").isBlank() && p.s("status") != "cancelled") PattiSalesTools(vm, p) { reload() }
        DataGrid(listOf(TCol("itemName", "Vegetable", text = { it.s("itemName") + (if (it.optBoolean("mudakku")) " Mudakku" else "") + (if (it.optBoolean("fromStock")) " · paid before billing" else "") + if (it.optLong("splitMilli") > 0) " · split to others ${kgText(it.optLong("splitMilli"))}" else "" }),
            TCol("grade", "Quality"), TCol("billedMilli", "Vendor's kg", "qty", text = { kgText(if (it.optLong("billedMilli") != 0L) it.optLong("billedMilli") else it.optLong("receivedMilli")) }), TCol("receivedMilli", "Received", "qty"),
            TCol("shortageMilli", "Short", "qty", text = { if (it.optLong("shortageMilli") != 0L) kgText(it.optLong("shortageMilli")) else "–" }), TCol("rejectedMilli", "Rejected", "qty", text = { if (it.optLong("rejectedMilli") != 0L) kgText(it.optLong("rejectedMilli")) else "–" }),
            TCol("acceptedMilli", "Accepted", "qty"), TCol("ratePaise", "Rate ₹/kg", "money"), TCol("amountPaise", "Amount", "money"), TCol("costPaise", "Landed cost", "money")), lines,
            JSONObject().put("receivedMilli", lines.sumOf { it.optLong("receivedMilli") }).put("acceptedMilli", lines.sumOf { it.optLong("acceptedMilli") }).put("amountPaise", lines.sumOf { it.optLong("amountPaise") }).put("costPaise", lines.sumOf { it.optLong("costPaise") }), null)
        val arrs = p.optJSONArray("arrivals").objs()
        if (arrs.isNotEmpty()) { Text(tr("From the arrivals"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { arrs.forEach { a -> OutlinedButton({ vm.openArrival = a.s("id"); vm.error = ""; vm.screen = "arrival" }) { Text("${a.s("no")} · ${dmyOf(a.s("date"))}") } } } }
        val charges = p.optJSONArray("charges").objs()
        if (charges.isNotEmpty()) { Text(tr("Charges"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("label", "Charge"), TCol("type", "Who bears it", text = { when (it.s("type")) { "our_expense" -> "Our expense (adds to cost)"; "vendor_expense" -> "Vendor's expense (taken off vendor)"; "commission" -> "Commission (taken off vendor)"; else -> it.s("type") } }),
                TCol("amountPaise", "Amount", "money")), charges, null, null) }
        val batches = p.optJSONArray("batches").objs()
        if (batches.isNotEmpty()) { Text(tr("Stock from this Patti"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("batchNo", "Batch"), TCol("itemName", "Vegetable"), TCol("grade", "Quality"), TCol("inMilli", "In", "qty"), TCol("availableMilli", "In stock", "qty"), TCol("unitCostPaise", "Cost ₹/kg", "money"), TCol("status", "Status")),
                batches, null, onRow = { vm.openBatch(it.s("id")) }) }
        val pays = p.optJSONArray("payments").objs()
        if (pays.isNotEmpty()) { Text(tr("Paid against this Patti"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            DataGrid(listOf(TCol("no", "No."), TCol("date", "Date", "date"), TCol("mode", "Mode", text = { modeWord(it.s("mode")) }), TCol("reference", "Reference", text = { listOf(it.s("reference"), it.s("note")).filter { s -> s.isNotBlank() }.joinToString(" · ").ifBlank { "–" } }),
                TCol("amountPaise", "Amount", "money", text = { rupeesSign(if (it.s("status") == "posted") it.optLong("amountPaise") else 0) }), TCol("by", "By"), TCol("status", "Status", text = { it.s("status") + if (it.s("reverseReason").isNotBlank()) " · " + it.s("reverseReason") else "" })),
                pays, null, null, strike = { it.s("status") != "posted" }) }
        val hist = p.optJSONArray("history").objs()
        if (hist.isNotEmpty()) { Text(tr("Corrections"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            hist.forEach { h -> Text("${localStamp(h.s("at"))} · ${h.s("by")} · ${h.s("reason")}: " + h.optJSONArray("changes").objs().joinToString("; ") { "${it.s("field")} ${it.opt("from")} → ${it.opt("to")}" }, color = Muted) } }
        if (p.s("status") == "cancelled") Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Deleted by ${p.s("cancelledBy")}" + (if (p.s("cancelledAt").isNotBlank()) " · " + localStamp(p.s("cancelledAt")) else "") + ": ${p.s("cancelReason")}", Modifier.weight(1f), color = Bad)
            if (buy && p.s("wasteOf").isBlank()) Button({ dialog = "restore" }) { Text(tr("Bring back")) }
        }
        // where it came from
        if (sales && trace != null && (trace.optJSONArray("arrivals").objs().isNotEmpty() || trace.optJSONArray("bills").objs().isNotEmpty() || trace.optJSONArray("daySales").objs().isNotEmpty())) {
            Text(tr("Where it came from"), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Ink)
            val farmer = trace.optJSONObject("farmer") ?: JSONObject(); val who = { x: JSONObject? -> (x?.s("code")?.takeIf { it.isNotBlank() }?.let { "$it · " } ?: "") + (x?.s("name") ?: "") }
            val odd = trace.optJSONArray("arrivals").objs().count { it.optBoolean("otherFarmer") } + trace.optJSONArray("daySales").objs().count { it.optBoolean("otherFarmer") }
            if (odd > 0) Text("$odd of these are not ${who(farmer)}'s now (marked below). Check the arrival's farmer.", color = Bad)
            val ar = trace.optJSONArray("arrivals").objs()
            if (ar.isNotEmpty()) DataGrid(listOf(TCol("no", "Arrival", text = { it.s("no").ifBlank { "?" } + if (it.s("status") == "discarded") " · deleted" else "" }), TCol("date", "Date", "date"),
                TCol("farmer", "Farmer now", text = { (if (it.optBoolean("otherFarmer")) "⚠ " else "") + who(it.optJSONObject("farmer")) + it.optJSONArray("vendorChanges").objs().joinToString("") { h -> "\n" + (h.optJSONArray("changes")?.let { c -> (0 until c.length()).joinToString(", ") { i -> c.optString(i) } } ?: "") + " · ${h.s("by")}" } }),
                TCol("itemName", "Vegetable"), TCol("qtyMilli", "Kg", "qty", text = { kgText(if (it.optLong("qtyMilli") != 0L) it.optLong("qtyMilli") else it.optLong("kgMilli")) }),
                TCol("how", "How", text = { it.optJSONArray("how")?.let { a -> (0 until a.length()).joinToString(", ") { i -> a.optString(i) } }.orEmpty() }), TCol("createdBy", "Entered by")),
                ar, null, onRow = { a -> vm.openArrival = a.s("arrivalId"); vm.error = ""; vm.screen = "arrival" })
            val bills = trace.optJSONArray("bills").objs(); if (bills.isNotEmpty()) Text("Bills: " + bills.joinToString(", ") { "${it.s("invoiceNo")} (${it.s("customer")}${if (it.s("status") != "posted") " · " + it.s("status") else ""})" }, color = Muted)
            val ds = trace.optJSONArray("daySales").objs(); if (ds.isNotEmpty()) Text("Retail bill / Sales entry lines: " + ds.joinToString("; ") { "${dmyOf(it.s("date"))} ${it.s("itemName")} ${kgText(it.optLong("qtyMilli"))} → ${it.s("customer")}" + if (it.optBoolean("otherFarmer")) " (${who(it.optJSONObject("farmer"))}!)" else "" }, color = Muted)
        }
        if (p.s("note").isNotBlank()) Text(p.s("note"), color = Muted)
    }
    val p0 = p ?: return
    val done = { dialog = ""; reload() }
    when (dialog) {
        "pay" -> PayDialog(vm, p0.optJSONObject("vendor") ?: JSONObject(), "out", p0.optLong("balancePaise"), pattiId = p0.s("id"), onClose = { dialog = "" }) { done() }
        "confirm" -> AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Confirm ${p0.s("pattiNo")} into stock?") }, confirmButton = { Button({ vm.viewModelScopeLaunch { try {
            if (p0.optInt("pendingInspection") > 0) vm.api.send("/veg/pattis/${p0.s("id")}/inspect", "POST", JSONObject().put("lines", JSONArray().also { a -> p0.optJSONArray("lines").objs().filter { it.optJSONObject("inspection")?.s("status") == "pending" }.forEach { l -> a.put(JSONObject().put("lineId", l.s("lineId")).put("status", "passed")) } }))
            vm.api.send("/veg/pattis/${p0.s("id")}/confirm", "POST", JSONObject()); vm.toast = "Confirmed into stock" } catch (e: Exception) { vm.toast = e.message ?: "" }; done() } }) { Text(tr("Confirm")) } }, dismissButton = { TextButton({ dialog = "" }) { Text(tr("Cancel")) } })
        "correct" -> CorrectRatesDialog(vm, p0, { dialog = "" }, done)
        "letin" -> LetInDialog(vm, p0, { dialog = "" }, done)
        "edit" -> EditFarmerPattiDialog(vm, p0, { dialog = "" }, done)
        "cancel" -> ReasonDialog((if (p0.s("status") == "draft") "Cancel " else "Delete ") + p0.s("pattiNo"), if (p0.s("status") == "draft") "The draft is kept, marked cancelled." else "The Patti is deleted: its sales and unsold stock are freed to go in a new Patti. Not possible while money is paid on it: reverse that payment first. The reason is kept.",
            "Why?", if (p0.s("status") == "draft") "Cancel Patti" else "Delete Patti", true, { dialog = "" }) { why -> vm.api.send("/veg/pattis/${p0.s("id")}/cancel", "POST", JSONObject().put("reason", why)); vm.toast = "Patti deleted"; done() }
        "restore" -> ReasonDialog("Bring back ${p0.s("pattiNo")}", "The Patti is confirmed again with what it had: its bills and Retail bill lines, the arrivals it paid, and the unsold stock it bought. Not possible if any of it is in another Patti now, was billed or changed, or is another farmer's now. The reason is kept.",
            "Why?", "Bring back", false, { dialog = "" }) { why -> vm.api.send("/veg/pattis/${p0.s("id")}/restore", "POST", JSONObject().put("reason", why)); vm.toast = "${p0.s("pattiNo")} brought back"; done() }
        "deletelinks" -> DeleteWithLinksDialog(vm, "patti", p0.s("id"), p0.s("pattiNo"), { dialog = "" }) { done() }
    }
}

/** An approver deletes an arrival, a bill or a Patti with what was made from it (the web's deleteWithLinks): first what goes with it, then the reason. */
@Composable
fun DeleteWithLinksDialog(vm: PosViewModel, kind: String, id: String, no: String, onClose: () -> Unit, onDone: () -> Unit) {
    val (plan, pErr, _) = rememberLoad(vm, kind, id) { vm.api.get("/veg/delete-plan?kind=$kind&id=$id") }
    var keepStock by remember { mutableStateOf(false) }
    val superAdmin = kind == "arrival" && (vm.rights?.isAdmin == true || vm.can("vegsuperedit"))
    val note = buildString {
        if (plan != null) {
            val bills = plan.optJSONArray("invoices").objs().filter { kind != "invoice" || it.s("id") != id }; val pattis = plan.optJSONArray("pattis").objs().filter { kind != "patti" || it.s("id") != id }
            val received = plan.optJSONArray("invoices").objs().sumOf { it.optLong("receivedPaise") }; val paid = plan.optJSONArray("pattis").objs().sumOf { it.optLong("paidPaise") }
            if (pattis.isNotEmpty()) append("Pattis deleted with it: " + pattis.joinToString(", ") { "${it.s("pattiNo")} (${rupeesSign(it.optLong("netPayablePaise"))})" } + "\n")
            if (bills.isNotEmpty()) append("Bills deleted with it: " + bills.joinToString(", ") { "${it.s("invoiceNo")} (${rupeesSign(it.optLong("totalPaise"))})" } + "\n")
            if (received > 0) append("Money received on the bills (${rupeesSign(received)}) is reversed.\n")
            if (paid > 0) append("Money paid to the farmer on the Patti (${rupeesSign(paid)}) is reversed.\n")
            if (kind == "patti") append("Only this Patti is deleted. Its bills and arrivals stay as they are.\n")
            if (kind == "invoice") append("Only this bill is deleted. Its arrival is not deleted: its vegetables go back to Billing.\n")
            append("Stock goes back and nothing is owed for what is deleted. It stays in the history, marked deleted, with your reason.")
        } else append(pErr.ifBlank { "Loading…" })
    }
    var why by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, title = { Text("Delete ${if (kind == "patti") "Patti" else kind} $no") },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (superAdmin) Row(Modifier.clickable { keepStock = !keepStock }, verticalAlignment = Alignment.Top) { Checkbox(keepStock, { keepStock = it })
                Column { Text(tr("Delete the bills and keep its stock in stock"), fontWeight = FontWeight.Bold); Text(tr("Super Admin only: the arrival and its bills are deleted, but the stock it made is not taken back, even if it was used."), color = Muted, fontSize = 13.sp) } }
            Text(note, color = Muted)
            OutlinedTextField(why, { why = it.take(300) }, Modifier.fillMaxWidth(), label = { Text(tr("Why is it wrong?")) }, keyboardOptions = NoSuggest)
            ErrorLine(err) } },
        confirmButton = { Button({ busy = true; err = ""; vm.viewModelScopeLaunch { try {
            val r = vm.api.send("/veg/delete", "POST", JSONObject().put("kind", kind).put("id", id).put("reason", why.trim()).also { if (keepStock) it.put("keepStock", true) })
            vm.toast = "Deleted: " + (r.optJSONArray("pattis").objs().map { it.s("pattiNo") } + (r.optJSONArray("invoices")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()) + listOfNotNull(r.s("arrival").ifBlank { null })).joinToString(", ")
            onDone() } catch (e: Exception) { err = e.message ?: ""; busy = false } } }, enabled = !busy && plan != null && why.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = Bad)) { Text(if (busy) "Deleting…" else "Delete") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text(tr("Cancel")) } })
}

@Composable
private fun CorrectRatesDialog(vm: PosViewModel, p: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val lines = p.optJSONArray("lines").objs(); val rates = remember { mutableStateMapOf<String, String>().also { m -> lines.forEach { m[it.s("lineId")] = rupeeField(it.optLong("ratePaise")) } } }
    var why by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text("Correct rates · ${p.s("pattiNo")}") }, text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("What the vendor is owed and the stock's cost follow. Sales keep their prices. The change is kept in the Patti's history."), color = Muted)
        lines.forEach { l -> Num("${l.s("itemName")} · ${kgText(l.optLong("acceptedMilli"))} kg · ₹/kg", rates[l.s("lineId")].orEmpty(), Modifier.fillMaxWidth()) { rates[l.s("lineId")] = it } }
        OutlinedTextField(why, { why = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reason (optional)")) }, keyboardOptions = NoSuggest); ErrorLine(err) } },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/pattis/${p.s("id")}/correct", "POST", JSONObject().put("reason", why).put("lines", JSONArray().also { a -> lines.forEach { l -> a.put(JSONObject().put("lineId", l.s("lineId")).put("rate", rates[l.s("lineId")])) } }))
            vm.toast = "Patti corrected"; onDone() } catch (e: Exception) { err = e.message ?: "" } } }) { Text(tr("Save correction")) } }, dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

@Composable
private fun LetInDialog(vm: PosViewModel, p: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val lines = p.optJSONArray("lines").objs().filter { it.optLong("rejectedMilli") - it.optLong("rejectApprovedMilli") > 0 }
    var lineId by remember { mutableStateOf(lines.firstOrNull()?.s("lineId").orEmpty()) }; var qty by remember { mutableStateOf("") }; var reason by remember { mutableStateOf("") }; var err by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = onClose, title = { Text(tr("Let rejected produce into stock")) }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("It becomes its own batch, grade \"Rejected\", at no cost."), color = Muted)
        lines.forEach { l -> Row(Modifier.clickable { lineId = l.s("lineId") }, verticalAlignment = Alignment.CenterVertically) { RadioButton(lineId == l.s("lineId"), { lineId = l.s("lineId") }); Text("${l.s("itemName")} · rejected ${kgText(l.optLong("rejectedMilli") - l.optLong("rejectApprovedMilli"))} kg") } }
        Num(tr("kg to let in"), qty, Modifier.fillMaxWidth()) { qty = it }
        OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Reason")) }, keyboardOptions = NoSuggest); ErrorLine(err) } },
        confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/pattis/${p.s("id")}/approve-rejected", "POST", JSONObject().put("lineId", lineId).put("qty", qty).put("reason", reason)); vm.toast = "Let into stock"; onDone() } catch (e: Exception) { err = e.message ?: "" } } },
            enabled = qty.isNotBlank() && reason.trim().length >= 5) { Text(tr("Let in")) } }, dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

/** The web's EditFarmerPattiSheet: date, farmer, each row's kg / rate / bags / boxes (or taken out), commission, deductions, advance collected, remarks, reason. */
@Composable
private fun EditFarmerPattiDialog(vm: PosViewModel, p: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val lines = p.optJSONArray("lines").objs(); val charges = p.optJSONArray("charges").objs(); val approver = vm.can("vegapprove")
    val taken = { label: String -> charges.firstOrNull { it.s("type") == "vendor_expense" && it.s("label") == label }?.let { rupeeField(it.optLong("amountPaise")) }.orEmpty() }
    var date by remember { mutableStateOf(p.s("date")) }; var vendorId by remember { mutableStateOf(p.s("vendorId")) }; var pct by remember { mutableStateOf(p.opt("commissionPct")?.toString() ?: "10") }
    var advance by remember { mutableStateOf(rupeeField(p.optLong("advancePaise")).let { if (it == "0") "" else it }) }; var note by remember { mutableStateOf(p.s("note")) }; var why by remember { mutableStateOf("") }
    val ded = remember { mutableStateMapOf<String, String>().also { m -> EDIT_DEDUCTIONS.forEach { (k, label, _) -> m[k] = taken(label) } } }
    val rows = remember { mutableStateMapOf<String, List<String>>().also { m -> lines.forEach { l -> m[l.s("lineId")] = listOf(kgText(l.optLong("receivedMilli")).replace(",", ""), rupeeField(l.optLong("ratePaise")), if (l.optInt("trays") > 0) "${l.optInt("trays")}" else "", if (l.optInt("boxes") > 0) "${l.optInt("boxes")}" else "") } } }
    val gone = remember { mutableStateMapOf<String, Boolean>() }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val kept = lines.filter { gone[it.s("lineId")] != true }
    val amt = { r: List<String> -> lineAmount(parseMilli(r[0]) ?: 0, parsePaise(r[1]) ?: 0) }
    val goods = kept.sumOf { amt(rows[it.s("lineId")]!!) }
    val bp = pct.trim().toDoubleOrNull()?.takeIf { it in 0.0..100.0 }?.let { Math.round(it * 100) } ?: 0L
    val commission = Math.floorDiv(goods * bp + 5000, 10000)
    val other = charges.filter { c -> c.s("type") != "commission" && EDIT_DEDUCTIONS.none { it.second == c.s("label") } }.sumOf { it.optLong("amountPaise") }
    val net = (goods - commission - other - EDIT_DEDUCTIONS.sumOf { toPaise(ded[it.first].orEmpty()) ?: 0 }).let { if (it > 0) Math.floorDiv(it + 50, 100) * 100 else it }
    fun overOf(l: JSONObject): String? { if (l.s("splitLineId").isNotBlank() && approver) return null; val r = rows[l.s("lineId")]!!
        val maxMilli = if (l.optBoolean("fromStock") || l.optBoolean("fromLeftover")) 0L else maxOf(0, l.optLong("saleQtyMilli") - l.optLong("splitMilli")).let { if (it == 0L && l.optLong("splitMilli") > 0) -1 else it }
        val q = parseMilli(r[0]) ?: 0
        if (maxMilli < 0 && q != l.optLong("receivedMilli")) return "All of it is split to other farmers"
        if (maxMilli > 0 && q > maxMilli && q != l.optLong("receivedMilli")) return "Only ${kgText(maxMilli)} kg came in"
        val mb = if (l.optBoolean("limits")) maxOf(0, l.optInt("maxBags") - l.optInt("splitBags")) else if (l.optInt("maxBags") > 0) l.optInt("maxBags") else null
        val mx = if (l.optBoolean("limits")) maxOf(0, l.optInt("maxBoxes") - l.optInt("splitBoxes")) else if (l.optInt("maxBoxes") > 0) l.optInt("maxBoxes") else null
        val bg = r[2].toIntOrNull() ?: 0; val bx = r[3].toIntOrNull() ?: 0
        if (mb != null && bg > mb && bg != l.optInt("trays")) return if (mb > 0) "Only $mb bags came in" else "No bags came in"
        if (mx != null && bx > mx && bx != l.optInt("boxes")) return if (mx > 0) "Only $mx boxes came in" else "No boxes came in"
        return null }
    AlertDialog(onDismissRequest = onClose, modifier = Modifier.fillMaxWidth(0.9f), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Edit Patti ${p.s("pattiNo")}") },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Change the kg and rate of a row, or remove a vegetable that is wrong (its sales then wait for the next Patti). What the farmer is owed is worked out again. Every change is kept with your name and the reason."), color = Muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DayPicker("Patti date", date) { date = minOf(it, nToday()) }
                Picker(tr("Farmer"), vm.farmers.firstOrNull { it.id == vendorId }?.label() ?: (p.optJSONObject("vendor")?.s("name") ?: ""), vm.farmers, { it.label() }, Modifier.width(360.dp)) { vendorId = it.id; if (it.id != p.s("vendorId")) advance = "" }
            }
            if (vendorId != p.s("vendorId")) Text(tr("The farmer changes on this Patti and on every arrival it paid for, with their stock, Retail bill lines, load invoice lines and load charges. The advance collected must be 0, and nothing may be paid on this Patti yet."), color = Bad)
            lines.forEach { l -> val k = l.s("lineId"); val r = rows[k]!!; val fixed = { i: Int -> l.s("splitLineId").isNotBlank() && i != 1 && !approver }
                if (gone[k] == true) Row(verticalAlignment = Alignment.CenterVertically) { Text("${l.s("itemName")} · ${kgText(l.optLong("receivedMilli"))} kg will be taken out of this Patti; its sales wait for the next Patti", Modifier.weight(1f), color = Muted); TextButton({ gone[k] = false }) { Text(tr("Keep it")) } }
                else Column { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1.4f)) { Text(l.s("itemName") + (if (l.optBoolean("mudakku")) " Mudakku" else "") + if (l.optBoolean("fromStock")) " · unsold stock" else "", fontWeight = FontWeight.Bold)
                        if (l.optLong("saleQtyMilli") != 0L) Text("sold ${kgText(l.optLong("saleQtyMilli"))} kg @ ${rupeesSign(l.optLong("saleRatePaise"))}", fontSize = 13.sp, color = Muted)
                        if (l.optLong("splitMilli") > 0) Text("split to others ${kgText(l.optLong("splitMilli"))} kg", fontSize = 13.sp, color = Muted) }
                    listOf("Kg", "Rate ₹/kg", "Bags", "Boxes").forEachIndexed { i, lab -> if (fixed(i)) Text(r[i], Modifier.weight(1f)) else Num(lab, r[i], Modifier.weight(1f), decimal = i < 2) { nv -> rows[k] = r.toMutableList().also { it[i] = nv } } }
                    Text(rupeesSign(amt(r)), Modifier.weight(0.9f), fontWeight = FontWeight.Bold)
                    if (!l.optBoolean("fromStock") && l.optLong("splitMilli") <= 0 && kept.size > 1) TextButton({ gone[k] = true }) { Text("✕") }
                }; overOf(l)?.let { Text(it, color = Bad, fontSize = 12.sp) } }
            }
            Text("Total: ${kgText(kept.sumOf { parseMilli(rows[it.s("lineId")]!![0]) ?: 0 })} kg · ${rupeesSign(goods)}", fontWeight = FontWeight.Bold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Num(tr("Commission %"), pct, Modifier.weight(1f)) { pct = it }; Num(tr("Advance collected (₹)"), advance, Modifier.weight(1f)) { advance = it } }
            EDIT_DEDUCTIONS.chunked(3).forEach { ch -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { ch.forEach { (k, _, en) -> Num("$en (₹)", ded[k].orEmpty(), Modifier.weight(1f)) { ded[k] = it } } } }
            OutlinedTextField(note, { note = it.take(300) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Remarks")) }, keyboardOptions = NoSuggest)
            Text("Patti amount: ${rupeesSign(net)} · commission ${rupeesSign(commission)}" + if (p.optLong("paidPaise") > 0) " · already paid ${rupeesSign(p.optLong("paidPaise"))}" else "", fontWeight = FontWeight.Bold)
            OutlinedTextField(why, { why = it.take(200) }, Modifier.fillMaxWidth(), singleLine = true, label = { Text(tr("Why is it changed?")) }, placeholder = { Text(tr("Optional")) }, keyboardOptions = NoSuggest)
            ErrorLine(err)
        } },
        confirmButton = { Button({ err = ""; kept.firstOrNull { overOf(it) != null }?.let { err = "${it.s("itemName")}: ${overOf(it)}"; return@Button }
            busy = true; val body = JSONObject().put("reason", why).put("date", date).put("commissionPct", pct).put("advance", advance).put("note", note)
            if (vendorId != p.s("vendorId")) body.put("vendorId", vendorId); EDIT_DEDUCTIONS.forEach { body.put(it.first, ded[it.first].orEmpty()) }
            body.put("remove", JSONArray(lines.filter { gone[it.s("lineId")] == true }.map { it.s("lineId") }))
            body.put("rows", JSONArray().also { a -> kept.forEach { l -> val r = rows[l.s("lineId")]!!; a.put(JSONObject().put("lineId", l.s("lineId")).put("qty", r[0]).put("rate", r[1]).put("bags", r[2]).put("boxes", r[3])) } })
            vm.viewModelScopeLaunch { try { vm.api.send("/veg/farmer-patti/${p.s("id")}", "PUT", body); vm.toast = "Patti saved"; onDone() } catch (e: Exception) { err = e.message ?: ""; busy = false } } }, enabled = !busy) { Text(if (busy) "Saving…" else "Save changes") } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}

/** The web's PattiSalesTools: open / closed, Add more sales (this Patti's day), Close Patti, Reopen, and the farmer's stock by vegetable. */
@Composable
private fun PattiSalesTools(vm: PosViewModel, p: JSONObject, reload: () -> Unit) {
    val open = p.s("phase") == "open" && p.s("status") == "confirmed"; val buy = vm.can("veg") || vm.can("vegpurchase")
    val (more, mErr, again) = rememberLoad(vm, p.s("id"), p.optJSONObject("figures")?.optLong("goodsPaise"), p.s("phase")) { vm.api.get("/veg/farmer-patti/${p.s("id")}/more") }
    var dialog by remember { mutableStateOf("") }
    val refresh = { dialog = ""; reload(); again() }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) { Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("This Patti: " + if (open) "Open" else "Closed", Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (open) Good else Color(0xFF8A6100))
            val n = (more?.optJSONArray("sales")?.length() ?: 0) + (more?.optJSONArray("leftover")?.length() ?: 0)
            if (open && buy) Button({ dialog = "add" }) { Text(tr("Add more sales") + if (n > 0) " ($n)" else "") }
            if (open && buy && more != null) OutlinedButton({ dialog = "close" }) { Text(tr("Close Patti")) }
            if (!open && p.s("status") == "confirmed" && vm.can("vegapprove")) OutlinedButton({ dialog = "reopen" }) { Text(tr("Reopen")) }
        }
        Text(if (open) "It stays open until you close it. Later sales of this farmer, to any customer, can be added." else (if (p.s("closedBy").isNotBlank()) "Closed by ${p.s("closedBy")}" else "Closed") + if (p.s("closedAt").isNotBlank()) " · " + dmyOf(p.s("closedAt").take(10)) else "", color = Muted)
        Text(tr("Farmer stock"), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
        ErrorLine(mErr)
        val st = more?.optJSONObject("stock")?.optJSONArray("rows").objs()
        if (more != null) { if (st.isEmpty()) Text(tr("No stock was received from this farmer."), color = Muted)
            else DataGrid(listOf(TCol("itemName", "Vegetable"), TCol("receivedMilli", "Received", "qty"), TCol("soldMilli", "Sold", "qty"), TCol("remainingMilli", "Remaining", "qty"),
                TCol("load", "Left in loads", text = { r -> r.optJSONObject("load")?.let { o -> listOfNotNull(o.optInt("boxes").takeIf { it > 0 }?.let { "$it boxes" }, o.optInt("bags").takeIf { it > 0 }?.let { "$it bags" }, o.optLong("kgMilli").takeIf { it > 0 }?.let { kgText(it) + " kg" }).joinToString(" · ") }.orEmpty() }),
                TCol("notInPattiMilli", "Not in Patti", "qty"), TCol("status", "Status", text = { when (it.s("status")) { "finished" -> "Finished"; "check" -> "Check"; else -> it.s("status").replaceFirstChar { c -> c.uppercase() } } })), st, null, null) }
    } }
    when (dialog) {
        "reopen" -> ReasonDialog("Reopen ${p.s("pattiNo")}", "More of the farmer's sales can then be added. Payments and advances already made stay as they are.", "Why?", "Reopen", false, { dialog = "" }) { why ->
            vm.api.send("/veg/farmer-patti/${p.s("id")}/reopen", "POST", JSONObject().put("reason", why)); vm.toast = "Patti reopened"; refresh() }
        "close" -> { val f = p.optJSONObject("figures") ?: JSONObject(); val ch = p.optJSONArray("charges").objs(); val unsold = more?.optJSONObject("stock")?.optJSONArray("rows").objs().filter { it.optLong("remainingMilli") > 0 }; val waiting = more?.optJSONArray("sales").objs()
            AlertDialog(onDismissRequest = { dialog = "" }, title = { Text("Close Patti ${p.s("pattiNo")}") }, text = { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("Sold goods" to rupeesSign(f.optLong("goodsPaise")), "Quantity" to kgText(p.optJSONArray("lines").objs().sumOf { it.optLong("receivedMilli") }) + " kg",
                    "Commission" to "−" + rupeesSign(ch.filter { it.s("type") == "commission" }.sumOf { it.optLong("amountPaise") }), "Other deductions" to "−" + rupeesSign(ch.filter { it.s("type") != "commission" }.sumOf { it.optLong("amountPaise") }),
                    "Advance collected" to "−" + rupeesSign(p.optLong("advancePaise")), "Final payable" to rupeesSign(f.optLong("netPayablePaise") - p.optLong("advancePaise"))).forEach { (a, b) -> Row { Text(a, Modifier.weight(1f)); Text(b, fontWeight = FontWeight.Bold) } }
                if (unsold.isNotEmpty()) Text("Unsold stock is still left: " + unsold.joinToString(", ") { "${it.s("itemName")} ${kgText(it.optLong("remainingMilli"))} kg" }, color = Bad)
                if (waiting.isNotEmpty()) Text("Sales not in this Patti: ${waiting.size} · ${kgText(waiting.sumOf { it.optLong("qtyMilli") })} kg · ${rupeesSign(waiting.sumOf { it.optLong("valuePaise") })}. They stay out unless you add them first.", color = Bad)
                Text(tr("After closing, no more sales can be added. An approver can reopen it with a reason."), color = Muted) } },
                confirmButton = { Button({ vm.viewModelScopeLaunch { try { vm.api.send("/veg/farmer-patti/${p.s("id")}/close", "POST", JSONObject()); vm.toast = "Patti ${p.s("pattiNo")} closed"; refresh() } catch (e: Exception) { vm.toast = e.message ?: "" } } }) { Text(tr("Close Patti")) } },
                dismissButton = { TextButton({ dialog = "" }) { Text(tr("Back")) } }) }
        "add" -> AddSalesDialog(vm, p, { dialog = "" }) { refresh() }
    }
}

/** Add more sales to an open Patti: this farmer's sales of this Patti's day that no Patti paid yet, and that day's load leftover at a rate per box / bag / kg. */
@Composable
private fun AddSalesDialog(vm: PosViewModel, p: JSONObject, onClose: () -> Unit, onDone: () -> Unit) {
    val (d, dErr, reload) = rememberLoad(vm, p.s("id")) { vm.api.get("/veg/farmer-patti/${p.s("id")}/more") }
    val pick = remember { mutableStateMapOf<String, Boolean>() }; val lo = remember { mutableStateMapOf<String, Map<String, String>>() }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val sales = d?.optJSONArray("sales").objs(); val left = d?.optJSONArray("leftover").objs()
    val k = { r: JSONObject -> r.s("loadId") + "|" + r.s("lineId") }; val rs = { p0: Long -> if (p0 != 0L) rupeeField(p0) else "" }
    val chosen = sales.filter { pick[it.s("key")] == true }; val loOn = left.filter { lo[k(it)]?.get("on") == "1" }
    val num = { v: String -> toPaise(v) ?: 0 }
    val loVal = { r: JSONObject -> val e = lo[k(r)] ?: emptyMap(); r.optInt("boxes") * num(e["box"] ?: rs(r.optLong("boxRatePaise"))) + r.optInt("bags") * num(e["bag"] ?: rs(r.optLong("bagRatePaise"))) + Math.round(r.optLong("kgMilli") * num(e["kg"] ?: rs(r.optLong("kgRatePaise"))) / 1000.0) }
    AlertDialog(onDismissRequest = onClose, modifier = Modifier.fillMaxWidth(0.85f), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Add more sales to ${p.s("pattiNo")}") },
        text = { Column(Modifier.verticalScrollable(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("This farmer's sales of this Patti's day (its load invoices, arrivals and bills) that no Patti has paid yet, and that day's load leftover. Another day's are paid on that day's Patti. Tick the ones to add."), color = Muted)
            ErrorLine(dErr)
            if (d != null && sales.isEmpty()) Text(tr("No sales are waiting to be added."), color = Muted)
            if (sales.isNotEmpty()) Row(Modifier.clickable { val all = chosen.size == sales.size; sales.forEach { pick[it.s("key")] = !all } }, verticalAlignment = Alignment.CenterVertically) { Checkbox(chosen.size == sales.size, null); Text(tr("Select all")) }
            sales.forEach { s -> Row(Modifier.fillMaxWidth().clickable { pick[s.s("key")] = pick[s.s("key")] != true }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Checkbox(pick[s.s("key")] == true, null); Text(dmyOf(s.s("date")) + if (s.s("time").isNotBlank()) " " + s.s("time") else "", Modifier.width(150.dp)); Text(s.s("customer"), Modifier.weight(1f)); Text(s.s("itemName"), Modifier.weight(1f))
                Text("${kgText(s.optLong("qtyMilli"))} kg"); Text(rupeesSign(s.optLong("ratePaise"))); Text(rupeesSign(s.optLong("valuePaise")), fontWeight = FontWeight.Bold); Text(s.s("invoiceNo"), Modifier.width(110.dp)) } }
            if (left.isNotEmpty()) { Text(tr("Load leftover (not sold): pay it on this Patti"), color = Bad, fontWeight = FontWeight.Bold)
                left.forEach { r -> val e = lo[k(r)] ?: emptyMap(); val on = e["on"] == "1"
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Checkbox(on, { lo[k(r)] = e + ("on" to if (it) "1" else "") })
                        Column(Modifier.weight(1f)) { Text(r.s("itemName"), fontWeight = FontWeight.Bold); Text("${r.s("no")}${if (r.s("loadNo").isNotBlank()) " (Load ${r.s("loadNo")})" else ""} · ${dmyOf(r.s("date"))}", fontSize = 13.sp, color = Muted) }
                        Text(listOfNotNull(r.optInt("boxes").takeIf { it > 0 }?.let { "$it boxes" }, r.optInt("bags").takeIf { it > 0 }?.let { "$it bags" }, r.optLong("kgMilli").takeIf { it > 0 }?.let { kgText(it) + " kg" }).joinToString(" · "), color = Bad)
                        if (r.optInt("boxes") > 0) Num("₹ / box", e["box"] ?: rs(r.optLong("boxRatePaise")), Modifier.width(120.dp)) { lo[k(r)] = e + ("box" to it) }
                        if (r.optInt("bags") > 0) Num("₹ / bag", e["bag"] ?: rs(r.optLong("bagRatePaise")), Modifier.width(120.dp)) { lo[k(r)] = e + ("bag" to it) }
                        if (r.optLong("kgMilli") > 0) Num("₹ / kg", e["kg"] ?: rs(r.optLong("kgRatePaise")), Modifier.width(120.dp)) { lo[k(r)] = e + ("kg" to it) }
                        Text(rupeesSign(loVal(r)), fontWeight = FontWeight.Bold)
                    } } }
            Text("${chosen.size} selected · ${kgText(chosen.sumOf { it.optLong("qtyMilli") })} kg · ${rupeesSign(chosen.sumOf { it.optLong("valuePaise") })}" + if (loOn.isNotEmpty()) " · leftover ${loOn.size} · ${rupeesSign(loOn.sumOf { loVal(it) })}" else "", fontWeight = FontWeight.Bold)
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; vm.viewModelScopeLaunch { try {
            if (chosen.isNotEmpty()) vm.api.send("/veg/farmer-patti/${p.s("id")}/add-sales", "POST", JSONObject().put("sales", JSONArray(chosen.map { it.s("key") })))
            if (loOn.isNotEmpty()) vm.api.send("/veg/farmer-patti/${p.s("id")}/add-leftover", "POST", JSONObject().put("lines", JSONArray().also { a -> loOn.forEach { r -> val e = lo[k(r)] ?: emptyMap()
                a.put(JSONObject().put("loadId", r.s("loadId")).put("lineId", r.s("lineId")).put("box", e["box"] ?: rs(r.optLong("boxRatePaise"))).put("bag", e["bag"] ?: rs(r.optLong("bagRatePaise"))).put("kg", e["kg"] ?: rs(r.optLong("kgRatePaise")))) } }))
            vm.toast = "Added to the Patti"; onDone() } catch (e: Exception) { err = e.message ?: ""; pick.clear(); lo.clear(); reload() }; busy = false } }, enabled = !busy && (chosen.isNotEmpty() || loOn.isNotEmpty())) { Text(if (busy) "Adding…" else "Add to Patti") } },
        dismissButton = { TextButton(onClose) { Text(tr("Cancel")) } })
}
