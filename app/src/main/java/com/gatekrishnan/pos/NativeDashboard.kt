package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONObject

// The web's Vegetables Dashboard (finance-frontend src/veg/VegReports.jsx VegDashboard, PattiOverdue, ArrivalDashboard), native: each figure opens the page behind it.

/** Opens a web path: its native POS screen when there is one, else the web page inside the app. */
fun PosViewModel.go(path: String) {
    error = ""; val base = path.substringBefore('?')
    val q = path.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
    when {
        base == "/veg/reports" && q["r"] != null -> openReport(q["r"]!!, q["from"] ?: nToday(), q["to"] ?: nToday())
        base.startsWith("/veg/parties/") -> openParty(base.removePrefix("/veg/parties/"))
        Regex("^/veg/pattis/[^/]+$").matches(base) && base != "/veg/pattis/new" -> openPatti(base.removePrefix("/veg/pattis/"), q["print"] == "1")
        base.startsWith("/veg/stock/") -> openBatch(base.removePrefix("/veg/stock/"))
        base == "/veg/returns/new" -> { returnFor = q["invoice"].orEmpty(); screen = "newreturn" }
        base.startsWith("/veg/returns/") -> openReturn(base.removePrefix("/veg/returns/"))
        Regex("^/veg/invoices/[^/]+$").matches(base) && base != "/veg/invoices/new" && q["edit"] == null -> openInvoice(base.removePrefix("/veg/invoices/"))
        base == "/veg/pattis/new" -> openPattiForm("")
        Regex("^/veg/pattis/[^/]+/edit$").matches(base) -> openPattiForm(base.removePrefix("/veg/pattis/").removeSuffix("/edit"))
        base == "/veg/buy-deliver" -> screen = "buydeliver"
        base == "/veg/pattis" -> { pattiStatus = q["status"].orEmpty(); dayFor = q["from"].orEmpty(); screen = "pattis" }
        q.isEmpty() || base == "/veg/arrival-register" -> screen = NATIVE_OF[base] ?: ("web:$path")
        else -> screen = "web:$path"   // a page with its own filters in the address (e.g. ?status=cancelled): the web page as asked
    }
}

@Composable
fun DashboardScreen(vm: PosViewModel) {
    val (data, err, _) = rememberLoad(vm) { vm.api.get("/veg/dashboard") }
    val (over, _, _) = rememberLoad(vm) { try { vm.api.get("/veg/farmer-patti/overdue") } catch (e: Exception) { JSONObject() } }
    var from by remember { mutableStateOf(nToday()) }; var to by remember { mutableStateOf(nToday()) }
    val (arr, _, _) = rememberLoad(vm, from, to) { vm.api.get("/veg/arrival-dashboard?from=$from&to=$to&vendorId=&itemId=&shopNo=&status=") }
    var allOver by remember { mutableStateOf(false) }
    val buy = vm.can("veg") || vm.can("vegpurchase"); val sell = vm.can("veg") || vm.can("vegsell"); val reports = listOf("vegreports", "veg", "vegapprove").any { vm.can(it) }
    Frame(vm, tr("Dashboard"), wide = 1600.dp) {
        ErrorLine(err)
        val d = data ?: run { if (err.isBlank()) Text(tr("Loading…")); return@Frame }
        Head(tr("Vegetables"), dmyOf(d.s("date"))) {
            if (buy) OutlinedButton({ vm.go("/veg/pattis/new") }) { Text(tr("+ New Patti")) }
            if (sell) OutlinedButton({ vm.go("/veg/distribution/new") }) { Text(tr("+ Delivery")) }
            if (sell) Button({ vm.go("/veg/invoices/new") }) { Text(tr("+ New invoice")) }
        }
        // earlier days' sales not yet in a Patti
        over?.optJSONArray("farmers").objs().takeIf { it.isNotEmpty() }?.let { f ->
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFDECEA))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row { Text("Patti not done for earlier days: ${f.size} farmer(s), ${rupeesSign(f.sumOf { it.optLong("valuePaise") })} of sales up to ${dmyOf(over?.s("upTo").orEmpty())}.", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = Bad)
                        TextButton({ vm.go("/veg/farmer-patti") }) { Text(tr("Open Farmer Patti")) } }
                    (if (allOver) f else f.take(5)).forEach { x -> Text("• ${if (x.s("farmerCode").isNotBlank()) x.s("farmerCode") + " · " else ""}${x.s("farmer")}${if (x.s("place").isNotBlank()) " (${x.s("place")})" else ""} — from ${dmyOf(x.s("oldestDate"))}${if (x.optInt("days") > 1) " · ${x.optInt("days")} days" else ""} · ${kgText(x.optLong("qtyMilli"))} kg · ${rupeesSign(x.optLong("valuePaise"))}") }
                    if (f.size > 5) TextButton({ allOver = !allOver }) { Text(if (allOver) "Show fewer" else "Show all ${f.size}") }
                }
            }
        }
        // arrivals from the counter
        Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Arrivals from the counter"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                DateRangeBar(from, to) { a, b -> from = a; to = b }
                arr?.let { a ->
                    val ta = a.optJSONObject("todayArrivals") ?: JSONObject(); val pa = a.optJSONObject("pendingApprovals") ?: JSONObject(); val pb = a.optJSONObject("pendingBills") ?: JSONObject()
                    val pp = a.optJSONObject("pendingPatti") ?: JSONObject(); val v = a.optJSONObject("value") ?: JSONObject(); val pay = a.optJSONObject("payments") ?: JSONObject(); val vo = a.optJSONObject("vendorsOutstanding") ?: JSONObject()
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat(tr("Today's arrivals"), "${ta.optInt("arrivals")}", "${kgText(ta.optLong("qtyMilli"))} kg · ${rupeesSign(ta.optLong("valuePaise"))}", modifier = Modifier.weight(1f)) { vm.go("/veg/arrival-register") }
                        Stat(tr("Waiting for approval"), "${pa.optInt("arrivals")}", if (pa.s("oldest").isNotBlank()) "oldest ${dmyOf(pa.s("oldest"))}" else "", if (pa.optInt("arrivals") > 0) Bad else Ink, Modifier.weight(1f)) { vm.go("/veg/arrival-register") }
                        Stat(tr("Waiting to be billed"), "${pb.optInt("lines")}", "lines of ${pb.optInt("arrivals")} arrivals · ${rupeesSign(pb.optLong("valuePaise"))}", if (pb.optInt("lines") > 0) Bad else Ink, Modifier.weight(1f)) { vm.go("/veg/arrival-billing") }
                        Stat(tr("Waiting for a Patti"), "${pp.optInt("lines")}", "billed lines of ${pp.optInt("vendors")} farmers · ${rupeesSign(pp.optLong("billedPaise"))}", if (pp.optInt("lines") > 0) Bad else Ink, Modifier.weight(1f)) { vm.go("/veg/farmer-patti") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Stat(tr("Vegetable value"), rupeesSign(v.optLong("valuePaise")), "${v.optInt("arrivals")} arrivals · ${kgText(v.optLong("qtyMilli"))} kg · billed ${rupeesSign(v.optLong("billedValuePaise"))}", modifier = Modifier.weight(1f)) {
                            if (reports) vm.openReport("arrivals", from, to) else vm.go("/veg/arrival-register") }
                        Stat(tr("Payments"), rupeesSign(pay.optLong("receivedPaise") + pay.optLong("paidPaise")), "received ${rupeesSign(pay.optLong("receivedPaise"))} · paid ${rupeesSign(pay.optLong("paidPaise"))}", modifier = Modifier.weight(1f)) {
                            if (reports) vm.openReport("collections", from, to) else vm.go("/veg/payments") }
                        Stat(tr("Owed to vendors"), rupeesSign(vo.optLong("duePaise")), "${vo.optInt("vendors")} vendors", modifier = Modifier.weight(1f)) { if (reports) vm.openReport("vendoroutstanding", from, to) else vm.go("/veg/dues") }
                    }
                }
            }
        }
        val t = d.getJSONObject("today"); val s = d.getJSONObject("stock"); val w = d.optJSONObject("waiting") ?: JSONObject(); val dues = d.getJSONObject("dues"); val trays = d.getJSONObject("trays")
        val col = t.optJSONObject("collected") ?: JSONObject()
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(tr("Sold today"), rupeesSign(t.optLong("salesPaise")), "${t.optInt("invoices")} invoices · ${kgText(t.optLong("soldMilli"))} kg", modifier = Modifier.weight(1f)) { vm.go("/veg/invoices") }
            Stat(tr("Received today"), rupeesSign(col.optLong("total")), PAY_MODES.filter { col.optLong(it.first) != 0L }.joinToString(" · ") { "${it.second} ${rupeesSign(col.optLong(it.first))}" }, Good, Modifier.weight(1f)) { vm.go("/veg/payments") }
            Stat(tr("Bought today"), rupeesSign(t.optLong("purchasePaise")), "${t.optInt("pattis")} Pattis · ${kgText(t.optLong("acceptedMilli"))} kg · vendors ${rupeesSign(t.optLong("payablePaise"))}", modifier = Modifier.weight(1f)) { vm.go("/veg/pattis") }
            Stat(tr("Paid out · expenses"), rupeesSign(t.optLong("paidOutPaise") + t.optLong("expensesPaise")), "paid ${rupeesSign(t.optLong("paidOutPaise"))} · expenses ${rupeesSign(t.optLong("expensesPaise"))}", modifier = Modifier.weight(1f)) { vm.go("/veg/expenses") }
            Stat(tr("Wastage today"), kgText(t.optLong("wastageMilli")) + " kg", rupeesSign(t.optLong("wastagePaise")) + " at cost", if (t.optLong("wastageMilli") > 0) Bad else Ink, Modifier.weight(1f)) { vm.go("/veg/wastage") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Stat(tr("Stock on hand"), kgText(s.optLong("availableMilli")) + " kg", "${s.optInt("batches")} batches · ${rupeesSign(s.optLong("valuePaise"))} at cost", modifier = Modifier.weight(1f)) { vm.go("/veg/stock") }
            Stat(tr("Carried from earlier days"), kgText(s.optLong("carriedMilli")) + " kg", "", if (s.optLong("carriedMilli") > 0) Bad else Ink, Modifier.weight(1f)) { vm.go("/veg/dayend") }
            Stat(tr("Customers owe us"), rupeesSign(dues.optLong("receivablePaise")), "", Bad, Modifier.weight(1f)) { vm.go("/veg/dues") }
            Stat(tr("We owe vendors · transport"), rupeesSign(dues.optLong("vendorsPaise") + dues.optLong("transportPaise")), "${rupeesSign(dues.optLong("vendorsPaise"))} · ${rupeesSign(dues.optLong("transportPaise"))}", modifier = Modifier.weight(1f)) { vm.go("/veg/dues") }
            Stat(tr("Trays"), "${trays.optInt("physical")} in hand", "${trays.optInt("withCustomers")} with customers", modifier = Modifier.weight(1f)) { vm.go("/veg/trays") }
        }
        @Composable fun Alert(title: String, lines: List<Pair<String, String>>, extra: String, link: String, linkText: String) =
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color(0xFFFDECEA))) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, fontWeight = FontWeight.Bold, color = Bad); if (extra.isNotBlank()) Text(extra, fontWeight = FontWeight.Bold, color = Bad)
                    lines.forEach { (id, l) -> Text("• $l", Modifier.clickable { vm.openParty(id) }) }
                    TextButton({ vm.go(link) }) { Text(linkText) }
                }
            }
        d.optJSONObject("followUp")?.takeIf { it.optInt("high") > 0 }?.let { f ->
            Alert("HIGH ALERT · ${f.optInt("high")} customer(s) to follow up for money · owing ${rupeesSign(f.optLong("highDuePaise"))}",
                f.optJSONArray("top").objs().map { x -> x.s("customerId") to "${x.s("customer")}${if (x.s("phone").isNotBlank()) " · " + x.s("phone") else ""} — ${rupeesSign(x.optLong("duePaise"))} · ${x.s("why")}" }, "", "/veg/reports?r=followup", "Open the full follow-up list ›")
        }
        d.optJSONObject("stopped")?.takeIf { it.optInt("high") > 0 }?.let { f ->
            Alert("HIGH ALERT · ${f.optInt("high")} credit customer(s) stopped buying: no bill for over ${f.optInt("days")} days and nothing paid since · owing ${rupeesSign(f.optLong("highDuePaise"))}",
                f.optJSONArray("top").objs().map { x -> x.s("customerId") to "${x.s("customer")}${if (x.s("phone").isNotBlank()) " · " + x.s("phone") else ""} — ${rupeesSign(x.optLong("duePaise"))} · last bill ${dmyOf(x.s("lastBill"))} (${x.optInt("daysSinceBill")} days)" },
                if (f.optBoolean("stopOn")) "Credit billing is stopped for them until they pay." else "", "/veg/credit-stopped", "Open Credit stopped buying ›")
        }
        val todo = listOf(Triple(w.optInt("draftPattis"), "${w.optInt("draftPattis")} Patti drafts to confirm", "/veg/pattis"), Triple(w.optInt("dispatched"), "${w.optInt("dispatched")} deliveries on the way", "/veg/distribution"),
            Triple(w.optInt("toInvoice"), "${w.optInt("toInvoice")} deliveries to bill", "/veg/distribution"), Triple(w.optInt("returnsToInspect"), "${w.optInt("returnsToInspect")} returns to inspect", "/veg/returns")).filter { it.first > 0 }
        if (todo.isNotEmpty()) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp)) { Text(tr("Waiting for you"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                todo.forEach { (_, txt, p) -> Text("$txt ›", Modifier.clickable { vm.go(p) }.padding(vertical = 6.dp), color = Color(0xFF1565C0)) } }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Stock by vegetable (Load stock)"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                    val ls = d.optJSONObject("loadStock"); val items = ls?.optJSONArray("items").objs()
                    if (items.isEmpty()) { Text(tr("Nothing left in Load stock."), color = Muted); TextButton({ vm.go("/veg/load-invoices") }) { Text(tr("Load invoice")) } }
                    else {
                        Text("Left: ${ls!!.optInt("boxes")} boxes · ${ls.optInt("bags")} bags · ${kgText(ls.optLong("kgMilli"))} kg" + if (ls.optLong("valuePaise") != 0L) " · at basic price ${rupeesSign(ls.optLong("valuePaise"))}" else "", color = Muted)
                        DataGrid(listOf(TCol("itemName", "Vegetable", text = { it.s("itemName") + if (it.optBoolean("mudakku")) " Mudakku" else "" }),
                            TCol("boxes", "Boxes", "num", text = { if (it.optInt("boxes") == 0) "" else "${it.optInt("boxes")}" }), TCol("bags", "Bags", "num", text = { if (it.optInt("bags") == 0) "" else "${it.optInt("bags")}" }),
                            TCol("kgMilli", "Kg", "qty", text = { (it.optLong("kgMilli") + it.optLong("looseMilli")).let { m -> if (m == 0L) "" else kgText(m) } }),
                            TCol("oldest", "Oldest load", "date", text = { dmyOf(it.s("oldest")) + if (it.optInt("ageDays") > 0) " (${it.optInt("ageDays")}d)" else "" }), TCol("valuePaise", "At basic price", "money")),
                            items.take(10), null, null)
                        TextButton({ vm.go("/veg/load-stock") }) { Text(tr("Open Load stock ›")) }
                    }
                }
            }
            Card(Modifier.weight(1f), colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Needs attention"), fontSize = 19.sp, fontWeight = FontWeight.Bold, color = Ink)
                    val low = s.optJSONArray("low").objs(); val old = s.optJSONArray("old").objs()
                    if (low.isEmpty() && old.isEmpty()) Text(tr("No low or old stock."), color = Muted)
                    low.forEach { x -> Text("Low · ${x.s("itemName")}: ${kgText(x.optLong("availableMilli"))} kg (minimum ${kgText(x.optLong("lowStockMilli"))} kg)", color = Bad) }
                    old.forEach { x -> Text("${x.optInt("ageDays")} days · ${x.s("batchNo")} · ${x.s("itemName")}: ${kgText(x.optLong("availableMilli"))} kg", Modifier.clip(RoundedCornerShape(6.dp)).clickable { vm.go("/veg/stock/" + x.s("id")) }.background(Color(0x14C88A00)).padding(4.dp)) }
                }
            }
        }
    }
}
