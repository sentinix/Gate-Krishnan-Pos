package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val VRed = Color(0xFFC62828)
private val VGreen = Color(0xFF1B6B45)
private val VHead = Color(0xFF55655B)
private fun vToday() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun vDmy(d: String) = d.split("-").reversed().joinToString("/")

/** Shop numbers in number order (A2 before A10). */
private val shopOrder = Comparator<String> { a, b ->
    val re = Regex("^(\\D*)(\\d*)(.*)$")
    val ra = re.find(a.trim().uppercase())!!.groupValues; val rb = re.find(b.trim().uppercase())!!.groupValues
    val p = ra[1].compareTo(rb[1]); if (p != 0) return@Comparator p
    val na = ra[2].toIntOrNull() ?: -1; val nb = rb[2].toIntOrNull() ?: -1
    if (na != nb) na.compareTo(nb) else ra[3].compareTo(rb[3])
}

/** Vyapari daily status in the app (as the iMin app): the server's report (opening, sales, collection, less, balance), in alphabetical order or by
 *  shop no., with a shop filter (shop no. or name), a name-letter range and "owing only", printed on the Sunmi paper with SL numbers. */
@Composable
fun VyapariScreen(vm: PosViewModel) = Frame(vm, "🏪 " + tr("Vyapari daily status"), 1280.dp) { snack ->
    var from by remember { mutableStateOf(vToday()) }; var to by remember { mutableStateOf(vToday()) }
    var shop by remember { mutableStateOf("") }; var lo by remember { mutableStateOf("") }; var hi by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf("name") }; var owing by remember { mutableStateOf(false) }
    var rows by remember { mutableStateOf<List<VyapariRow>?>(null) }; var err by remember { mutableStateOf("") }
    var letterFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }
    LaunchedEffect(from, to, vm.refreshTick) {
        rows = null; err = ""
        rows = try { val shops = vm.customers.associate { it.id to it.shopNo }; vm.api.vyapariDaily(from, to).map { it.copy(shop = shops[it.id].orEmpty()) } }
            catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() }
    }
    val q = shop.trim().lowercase()
    val shown = rows.orEmpty().filter { r ->
        val c = r.name.trim().take(1).uppercase()
        (q.isEmpty() || r.shop.lowercase().startsWith(q) || r.name.lowercase().startsWith(q) || r.name.lowercase().split(" ").any { it.startsWith(q) }) &&
            (!owing || r.balance > 0) && (lo.isEmpty() || c >= lo) && (hi.isEmpty() || c <= hi)
    }.sortedWith(if (sortBy == "shop") compareBy(shopOrder) { it: VyapariRow -> it.shop }.thenBy { it.name.lowercase() } else compareBy<VyapariRow> { it.name.lowercase() }.thenBy(shopOrder) { it.shop })
    fun sum(f: (VyapariRow) -> Long) = shown.sumOf(f)
    fun paper(): List<RLine> = buildList {
        add(RLine.Row("Dates", if (from == to) vDmy(from) else "${vDmy(from)} – ${vDmy(to)}", true))
        if (shop.isNotBlank()) add(RLine.Row("Shop", shop.trim(), true))
        if (lo.isNotEmpty() || hi.isNotEmpty()) add(RLine.Row("Names", "${lo.ifEmpty { "A" }} – ${hi.ifEmpty { "Z" }}", true))
        add(RLine.Rule)
        shown.forEachIndexed { i, r ->
            add(RLine.Row((if (r.shop.isNotEmpty()) "${r.shop} · " else "") + r.name, rupees(r.balance), true, sl = i + 1))
            add(RLine.Row("   Open ${rupees(r.opening)} · Sale ${rupees(r.sales)}", ""))
            add(RLine.Row("   Coll ${rupees(r.coll)}" + if (r.less > 0) " · Less ${rupees(r.less)}" else "", ""))
        }
        add(RLine.Rule)
        add(RLine.Row("Opening", rupees(sum { it.opening }))); add(RLine.Row("Sales", rupees(sum { it.sales }))); add(RLine.Row("Collection", rupees(sum { it.coll })))
        add(RLine.Row("Less", rupees(sum { it.less }))); add(RLine.Row("Balance", rupees(sum { it.balance }), true))
    }
    DateRangeBar(from, to) { f, t -> from = f; to = t }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
        OutlinedTextField(shop, { shop = it }, Modifier.width(300.dp), singleLine = true, label = { Text(tr("Shop no. or name")) })
        FilterChip(sortBy == "name", { sortBy = "name" }, { Text(tr("A–Z by name")) })
        FilterChip(sortBy == "shop", { sortBy = "shop" }, { Text(tr("By shop no.")) })
        AssistChip({ letterFor = "from" }, { Text(tr("From") + " " + lo.ifEmpty { "A" }) })
        AssistChip({ letterFor = "to" }, { Text(tr("To") + " " + hi.ifEmpty { "Z" }) })
        FilterChip(owing, { owing = !owing }, { Text(tr("Owing only")) })
    }
    ErrorLine(err)
    if (rows != null && shown.isNotEmpty()) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${shown.size} vyaparis · Sales ₹${rupees(sum { it.sales })}", Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 17.sp)
        Text("Bal ₹${rupees(sum { it.balance })}", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = VRed)
        OutlinedButton({ vm.viewDoc("VYAPARI DAILY STATUS", paper()) }, Modifier.height(50.dp)) { Text("👁 " + tr("View")) }
        BigButton("🖨  " + tr("Print")) { vm.printReport("VYAPARI DAILY STATUS", paper()) }
    }
    val w = listOf(0.4f, 2.6f, 1f, 1f, 1f, 0.9f, 1.1f)
    when {
        rows == null -> Text(tr("Loading…"), color = Color.Gray)
        shown.isEmpty() -> Text(tr("No vyaparis for these filters."), color = Color.Gray)
        else -> Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
                    listOf("SL", "SHOP · VYAPARI", "OPENING", "SALES", "COLLECTION", "LESS", "BALANCE").forEachIndexed { k, t ->
                        Text(tr(t), Modifier.weight(w[k]), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = VHead, textAlign = if (k >= 2) TextAlign.End else TextAlign.Start, maxLines = 1) }
                }
                shown.forEachIndexed { i, r ->
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (i % 2 == 0) Color(0xFFF1F5F2) else Color.White).padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}", Modifier.weight(w[0]), color = VHead)
                        Column(Modifier.weight(w[1])) {
                            Text((if (r.shop.isNotEmpty()) "${r.shop} · " else "") + r.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (r.phone.isNotBlank()) Text(r.phone, fontSize = 13.sp, color = Color.Gray)
                        }
                        listOf(r.opening, r.sales, r.coll, r.less).forEachIndexed { k, v -> Text(rupees(v), Modifier.weight(w[k + 2]), textAlign = TextAlign.End, fontSize = 15.sp) }
                        Text(rupees(r.balance), Modifier.weight(w[6]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = if (r.balance > 0) VRed else VGreen)
                    }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(tr("TOTAL"), Modifier.weight(w[0] + w[1]), fontWeight = FontWeight.Bold)
                    listOf(sum { it.opening }, sum { it.sales }, sum { it.coll }, sum { it.less }, sum { it.balance }).forEachIndexed { k, v -> Text(rupees(v), Modifier.weight(w[k + 2]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold) }
                }
            }
        }
    }
    letterFor?.let { which ->
        AlertDialog(onDismissRequest = { letterFor = null }, confirmButton = { TextButton({ letterFor = null }) { Text(tr("Close")) } },
            title = { Text(tr(if (which == "from") "Names from" else "Names to")) },
            text = { Column {
                val letters = listOf("") + ('A'..'Z').map { "$it" }
                letters.chunked(9).forEach { row -> Row { row.forEach { l -> TextButton({ if (which == "from") lo = l else hi = l; letterFor = null }) { Text(l.ifEmpty { tr("Any") }, fontSize = 17.sp) } } } }
            } })
    }
}
