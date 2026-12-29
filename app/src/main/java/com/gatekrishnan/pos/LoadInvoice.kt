package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// The web's Load invoice (Vegetables → Load invoice): before the arrival, the paper of a load: each farmer, the vegetable, its quality, the boxes and bags as
// written ("11+1" is counted as 12) and the kg, with the totals. No stock, price or money. The list of the dates (Saved / Deleted), + New load invoice,
// and each one opened as its paper with Print, Edit and Delete.

private val LiGreen = Color(0xFF1B6B45)
private val LiRed = Color(0xFFC62828)
private val LiHead = Color(0xFF55655B)
private fun liToday() = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
private fun liShift(d: String, by: Int): String { val f = SimpleDateFormat("yyyy-MM-dd", Locale.US); return f.format(java.util.Calendar.getInstance().apply { time = f.parse(d) ?: Date(); add(java.util.Calendar.DAY_OF_MONTH, by) }.time) }
private fun liDmy(d: String) = d.split("-").reversed().joinToString("/")

/** One row of the form, as typed. */
private data class LiRow(val key: Long, val lineId: String = "", val farmer: Party? = null, val item: Item? = null, val grade: String = "", val boxes: String = "", val bags: String = "", val kg: String = "", val remarks: String = "",
                        val packType: String = "", val boxSize: String = "", val rent: String = "") {
    val typed get() = item != null || boxes.isNotBlank() || bags.isNotBlank() || kg.isNotBlank()
    val kgMilli get() = if (kg.isBlank()) 0L else parseMilli(kg)
    val ok get() = farmer != null && item != null && boxesOf(boxes) != null && boxesOf(bags) != null && kgMilli != null && ((boxesOf(boxes) ?: 0) + (boxesOf(bags) ?: 0) > 0 || (kgMilli ?: 0) > 0)
}

@Composable
fun LoadInvoiceScreen(vm: PosViewModel) = Frame(vm, "🚚 Load invoice", 1400.dp) { snack ->
    val scope = rememberCoroutineScope()
    var from by remember { mutableStateOf(liToday()) }; var to by remember { mutableStateOf(liToday()) }
    var status by remember { mutableStateOf("") }
    var q by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<LoadInvoice>?>(null) }
    var err by remember { mutableStateOf("") }
    var tick by remember { mutableStateOf(0) }
    var form by remember { mutableStateOf<LoadInvoice?>(null) }   // the invoice being edited
    var adding by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf<LoadInvoice?>(null) }  // the paper opened
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }
    // opened from a Load stock line: that load invoice's paper
    // (cleared only after it is fetched: clearing it first restarts this effect and cancels the call)
    LaunchedEffect(vm.openLoadId) { val id = vm.openLoadId; if (id.isNotBlank()) {
        try { shown = vm.api.loadInvoice(id) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { err = e.message ?: "Could not open the load invoice" }
        vm.openLoadId = "" } }
    LaunchedEffect(from, to, status, q, tick, vm.refreshTick) {
        err = ""; list = try { vm.api.loadInvoices(from, to, status, q) } catch (e: Exception) { err = e.message ?: "Could not load"; emptyList() }
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text("Load invoice", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = LiGreen)
            Text("Before the arrival: each farmer, the vegetable and the boxes of a load, as on the paper.", fontSize = 14.sp, color = Color.Gray)
        }
        if (!adding && form == null) Button({ shown = null; adding = true }, colors = ButtonDefaults.buttonColors(containerColor = LiGreen)) { Text("+ New load invoice", fontSize = 17.sp) }
    }
    if (adding || form != null) {
        LoadInvoiceForm(vm, form) { x, print ->
            adding = false; form = null
            if (x != null) {
                vm.toast = "${x.no} · ${x.totalBoxes} boxes" + (if (x.totalBags > 0) " · ${x.totalBags} bags" else "") + if (x.totalKgMilli > 0) " · ${kgText(x.totalKgMilli)} kg" else ""
                if (print) vm.printReport("LOAD INVOICE", loadPaper(vm, x))
                if (x.date < from) from = x.date; if (x.date > to) to = x.date
                shown = x; tick++
            }
        }
        return@Frame
    }
    // ------------------------------------------------ the list
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
        // only saved load invoices are listed (no Deleted tab)
        Text("From", color = LiHead); OutlinedButton({ from = liShift(from, -1) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("◀") }
        Text(liDmy(from), fontWeight = FontWeight.Bold, fontSize = 17.sp); OutlinedButton({ from = liShift(from, 1); if (to < from) to = from }, enabled = from < liShift(liToday(), 1), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("▶") }
        Text("To", color = LiHead); OutlinedButton({ to = liShift(to, -1); if (from > to) from = to }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("◀") }
        Text(liDmy(to), fontWeight = FontWeight.Bold, fontSize = 17.sp); OutlinedButton({ to = liShift(to, 1) }, enabled = to < liShift(liToday(), 1), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("▶") }
        TextButton({ from = liToday(); to = liToday() }) { Text("Today") }
        OutlinedTextField(q, { q = it }, Modifier.width(300.dp), singleLine = true, placeholder = { Text("Number, load, farmer, vegetable") })
    }
    ErrorLine(err)
    shown?.let { x -> LoadPaper(vm, x, onClose = { shown = null }, onEdit = { shown = null; form = x }, onDeleted = { shown = null; tick++ }) }
    val rows = list
    when {
        rows == null -> Text("Loading…", color = Color.Gray)
        rows.isEmpty() -> Text("No load invoices in these dates.", color = Color.Gray)
        else -> {
            val w = listOf(0.8f, 1f, 1.2f, 0.6f, 3.8f, 0.8f, 0.7f, 0.6f, 0.8f, 1f)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("", "NO.", "DATE", "LOAD", "FARMERS · VEGETABLES", "FARMERS", "BOXES", "BAGS", "KG", "BY").forEachIndexed { i, t ->
                    Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LiHead, textAlign = if (i in 5..8) TextAlign.End else TextAlign.Start) }
            }
            rows.forEach { x ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (shown?.id == x.id) Color(0xFFC8E6C9) else Color(0xFFF1F5F2)).clickable { shown = x }.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(w[0])) { if (x.status == "posted" && !(vm.settings.loadStock && x.date < liToday())) OutlinedButton({ shown = null; form = x }, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.height(34.dp)) { Text("Edit", fontSize = 13.sp) } }
                    Text(x.no, Modifier.weight(w[1]), fontWeight = FontWeight.Bold)
                    Text(liDmy(x.date), Modifier.weight(w[2]))
                    Text(x.loadNo, Modifier.weight(w[3]))
                    // each farmer's vegetable with its picture from the vegetable master (the first 4, then how many more)
                    Column(Modifier.weight(w[4]), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        x.lines.take(4).forEach { l ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                VegThumb(vm, l.itemId, 28.dp)
                                Text("${l.farmerCode.ifBlank { l.farmer }} ${vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.itemName}${if (l.grade.isNotBlank()) " " + l.grade else ""} " +
                                    listOf(l.boxesText, if (l.bagsText.isNotBlank()) l.bagsText + " bags" else "", if (l.kgMilli > 0) kgText(l.kgMilli) + " kg" else "").filter { it.isNotBlank() }.joinToString(" + "),
                                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                        if (x.lines.size > 4) Text("+${x.lines.size - 4} more", fontSize = 13.sp, color = Color.Gray)
                    }
                    Text("${x.lines.map { it.vendorId }.distinct().size}", Modifier.weight(w[5]), textAlign = TextAlign.End)
                    Text("${x.totalBoxes}", Modifier.weight(w[6]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                    Text("${x.totalBags}", Modifier.weight(w[7]), textAlign = TextAlign.End)
                    Text(if (x.totalKgMilli > 0) kgText(x.totalKgMilli) else "–", Modifier.weight(w[8]), textAlign = TextAlign.End)
                    Text(x.by, Modifier.weight(w[9]), fontSize = 14.sp, color = Color.Gray, maxLines = 1)
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFDCEFE2)).padding(10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("TOTAL · ${rows.size} load invoices", Modifier.weight(w[0] + w[1] + w[2] + w[3] + w[4] + w[5]), fontWeight = FontWeight.Bold)
                Text("${rows.sumOf { it.totalBoxes }}", Modifier.weight(w[6]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                Text("${rows.sumOf { it.totalBags }}", Modifier.weight(w[7]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                Text(kgText(rows.sumOf { it.totalKgMilli }), Modifier.weight(w[8]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(w[9]))
            }
        }
    }
}

/** The load invoice on paper (thermal): date, load no., each farmer and vegetable with boxes, bags and kg, then the totals. */
private fun loadPaper(vm: PosViewModel, x: LoadInvoice): List<RLine> = buildList {
    add(RLine.Row("Load invoice", x.no, true)); add(RLine.Row("Date", liDmy(x.date), true))
    if (x.loadNo.isNotBlank()) add(RLine.Row("Load", x.loadNo, true)); if (x.vehicle.isNotBlank()) add(RLine.Row("Vehicle", x.vehicle))
    add(RLine.Rule)
    x.lines.forEachIndexed { i, l ->
        add(RLine.Row(listOf(l.farmerCode, l.farmer).filter { it.isNotBlank() }.joinToString(" · "), "", true, sl = i + 1))
        add(RLine.Row("   ${vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.itemName}" + (if (l.grade.isNotBlank()) " · ${l.grade}" else ""),
            listOf(if (l.boxesText.isNotBlank()) l.boxesText + (if (l.boxesText.contains('+')) "=${l.boxes}" else "") + " box" else "", if (l.bagsText.isNotBlank()) l.bagsText + (if (l.bagsText.contains('+')) "=${l.bags}" else "") + " bag" else "",
                if (l.kgMilli > 0) "${kgText(l.kgMilli)} kg" else "").filter { it.isNotBlank() }.joinToString(" + ")))
        if (l.remarks.isNotBlank()) add(RLine.Row("   ${l.remarks}"))
    }
    add(RLine.Rule)
    add(RLine.Row("Total boxes", "${x.totalBoxes}", true)); if (x.totalBags > 0) add(RLine.Row("Total bags", "${x.totalBags}", true)); if (x.totalKgMilli > 0) add(RLine.Row("Total kg", kgText(x.totalKgMilli), true))
    add(RLine.Row("Farmers", "${x.lines.map { it.vendorId }.distinct().size}"))
    if (x.note.isNotBlank()) add(RLine.Note(x.note))
}

/** One load invoice opened: the paper, with Print, Edit and Delete (a deleted one shows why). */
@Composable
private fun LoadPaper(vm: PosViewModel, x0: LoadInvoice, onClose: () -> Unit, onEdit: () -> Unit, onDeleted: () -> Unit) {
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    var settingRent by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf("") }
    // the list has no rent or history: the whole load invoice is fetched (GET /veg/load-invoices/:id), again after the rent is changed
    var full by remember(x0.id) { mutableStateOf<LoadInvoice?>(null) }
    var rentTick by remember { mutableStateOf(0) }
    LaunchedEffect(x0.id, rentTick) { full = try { vm.api.loadInvoice(x0.id) } catch (_: Exception) { full } }
    val x = full ?: x0
    val live = x.status == "posted"
    // selling from load stock: a load invoice is changed or deleted on its own day only (the Super Admin and the Vegetable Head always), as the web
    val locked = vm.settings.loadStock && x.date < liToday() && !vm.can("vegsuperedit")
    // Edit as the web: the approver, the one who made it, or a 'day's entries' login for today's
    val mayEdit = vm.can("vegapprove") || (x.by.isNotBlank() && x.by == (vm.rights?.username ?: vm.username)) || (vm.can("vegdayedit") && x.date == liToday())
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(3.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Load invoice ${x.no}", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = LiGreen)
                    Text(listOf(liDmy(x.date), if (x.loadNo.isNotBlank()) "Load ${x.loadNo}" else "", x.vehicle, if (x.by.isNotBlank()) "by ${x.by}" else "").filter { it.isNotBlank() }.joinToString(" · "), color = Color.Gray)
                }
                Text(if (live) "Saved" else "Deleted", color = if (live) LiGreen else LiRed, fontWeight = FontWeight.Bold)
                PrintView(vm, "LOAD INVOICE", true) { loadPaper(vm, x) }
                if (live && locked) Text("Its day is over: not changed now", fontSize = 13.sp, color = Color.Gray)
                if (live && !locked && mayEdit) Button({ onEdit() }, colors = ButtonDefaults.buttonColors(containerColor = LiGreen)) { Text("Edit") }
                if (live && !locked) TextButton({ deleting = true }) { Text("Delete", color = LiRed) }
                TextButton(onClose) { Text("Close") }
            }
            val w = listOf(0.4f, 2.2f, 2.2f, 0.9f, 1f, 1f, 0.9f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("#", "FARMER", "VEGETABLE", "QUALITY", "BOXES", "BAGS", "KG").forEachIndexed { i, t -> Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LiHead, textAlign = if (i >= 4) TextAlign.End else TextAlign.Start) }
            }
            HorizontalDivider()
            x.lines.forEachIndexed { i, l ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${i + 1}", Modifier.weight(w[0]))
                    Text(listOf(l.farmerCode, l.farmer).filter { it.isNotBlank() }.joinToString(" "), Modifier.weight(w[1]), fontWeight = FontWeight.SemiBold)
                    Row(Modifier.weight(w[2]), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        VegThumb(vm, l.itemId, 32.dp); Text((vm.items.firstOrNull { it.id == l.itemId }?.title ?: l.itemName) + if (l.remarks.isNotBlank()) " · ${l.remarks}" else "") }
                    Text(l.grade.ifBlank { "–" }, Modifier.weight(w[3]))
                    Text(l.boxesText.ifBlank { "–" } + if (l.boxesText.contains('+')) " = ${l.boxes}" else "", Modifier.weight(w[4]), textAlign = TextAlign.End)
                    Text(l.bagsText.ifBlank { "–" } + if (l.bagsText.contains('+')) " = ${l.bags}" else "", Modifier.weight(w[5]), textAlign = TextAlign.End)
                    Text(if (l.kgMilli > 0) kgText(l.kgMilli) else "–", Modifier.weight(w[6]), textAlign = TextAlign.End)
                }
            }
            HorizontalDivider()
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Total", Modifier.weight(w[0] + w[1] + w[2] + w[3]), fontWeight = FontWeight.Bold)
                Text("${x.totalBoxes}", Modifier.weight(w[4]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                Text("${x.totalBags}", Modifier.weight(w[5]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                Text(if (x.totalKgMilli > 0) kgText(x.totalKgMilli) else "–", Modifier.weight(w[6]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
            }
            if (x.note.isNotBlank()) Text(x.note, color = Color.Gray)
            if (!live) Text("Deleted: ${x.cancelReason} · ${x.cancelledBy}", color = LiRed)
            ErrorLine(err)
        }
    }
    // Vehicle rent (as the web's load invoice page): rent, paid, due, the rent of each vegetable, the payments, and Set / Change rent
    val rent = x.rent
    if (live && rent != null) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Vehicle rent", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = LiGreen)
            if (rent.rentPaise > 0 || rent.paidPaise > 0) Text("Rent ${rupeesSign(rent.rentPaise)} · paid ${rupeesSign(rent.paidPaise)} · due ${rupeesSign(rent.duePaise)}", fontWeight = FontWeight.SemiBold, color = if (rent.duePaise > 0) LiRed else Color.Unspecified)
            else Text("No rent paid yet.", color = Color.Gray)
            if (rent.byLine) Text("For each vegetable: " + rent.lines.filter { it.rentPaise > 0 }.joinToString(" · ") { "${it.itemName} (${it.farmer}) ${rupeesSign(it.rentPaise)}" }, fontSize = 14.sp, color = Color.Gray)
            rent.payments.forEach { e -> Text("${e.no} · ${liDmy(e.date)} · ${rupeesSign(e.amountPaise)}" + (if (e.fromRetailCash) " · from retail cash sales" else "") + " · ${e.by}", fontSize = 14.sp, color = Color.Gray) }
            if (listOf("veg", "vegpurchase", "vegcounter", "vegdesk", "vegcollect", "vegapprove").any { vm.can(it) })
                Button({ settingRent = true }, colors = ButtonDefaults.buttonColors(containerColor = LiGreen)) { Text(if (rent.rentPaise > 0) "Change rent" else "Set rent") }
        }
    }
    // History (who made and changed it, with the reasons), as the web shows it when changed
    if (x.history.size > 1) Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("History", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = LiGreen)
            x.history.reversed().forEach { h ->
                Column {
                    Text(h.kind.replace('_', ' ') + "  · ${h.by} · " + localTime(h.at), fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    if (h.reason.isNotBlank()) Text("Reason: ${h.reason}", fontSize = 13.sp)
                    if (h.changes.isNotEmpty()) Text(h.changes.joinToString(" · "), fontSize = 13.sp, color = Color.Gray)
                }
            }
        }
    }
    if (settingRent && rent != null) SetRentDialog(vm, x, rent, onClose = { settingRent = false }) { settingRent = false; vm.toast = "Rent saved"; rentTick++ }
    if (deleting) {
        var why by remember { mutableStateOf("") }
        AlertDialog(onDismissRequest = { deleting = false }, title = { Text("Delete load invoice ${x.no}?") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { Text("It is kept, marked deleted, with your reason."); OutlinedTextField(why, { why = it }, Modifier.fillMaxWidth(), label = { Text("Reason") }, keyboardOptions = NoSuggest) } },
            confirmButton = { Button({ deleting = false; scope.launch { try { vm.api.cancelLoadInvoice(x.id, why); vm.toast = "Deleted"; onDeleted() } catch (e: Exception) { err = e.message ?: "Could not delete" } } },
                enabled = why.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = LiRed)) { Text("Delete") } },
            dismissButton = { TextButton({ deleting = false }) { Text("Cancel") } })
    }
}

/** New load invoice, or a saved one changed (edit): date, load no., vehicle, remarks, and a row per farmer's vegetable. onDone(saved, print) — null when cancelled. */
@Composable
private fun LoadInvoiceForm(vm: PosViewModel, edit: LoadInvoice?, onDone: (LoadInvoice?, Boolean) -> Unit) {
    val scope = rememberCoroutineScope()
    val grades = vm.settings.grades
    var date by remember { mutableStateOf(edit?.date ?: liToday()) }
    var loadNo by remember { mutableStateOf(edit?.loadNo.orEmpty()) }
    var vehicle by remember { mutableStateOf(edit?.vehicle.orEmpty()) }
    var vehicles by remember { mutableStateOf<List<VehicleOpt>?>(null) }
    var typeVehicle by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { vehicles = runCatching { vm.api.vehicles(liShift(liToday(), -180), liToday()) }.getOrDefault(emptyList()) }
    var note by remember { mutableStateOf(edit?.note.orEmpty()) }
    var reason by remember { mutableStateOf("") }
    var next by remember { mutableStateOf(1L) }
    val rows = remember {
        mutableStateListOf<LiRow>().apply {
            edit?.lines?.forEach { l -> add(LiRow(next++, l.lineId, vm.farmers.firstOrNull { it.id == l.vendorId } ?: Party(l.vendorId, l.farmer, l.farmerCode, "", "", null, farmer = true),
                vm.items.firstOrNull { it.id == l.itemId } ?: Item(l.itemId, "", l.itemName, "", "", ""), l.grade, l.boxesText, l.bagsText, if (l.kgMilli > 0) kgText(l.kgMilli) else "", l.remarks,
                l.packType, l.boxSize, edit.rent?.lines?.firstOrNull { it.lineId == l.lineId }?.rentPaise?.takeIf { it > 0 }?.let { money2(it) }.orEmpty())) }
            add(LiRow(next++))
        }
    }
    var err by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    // The vehicle rent: for the whole load (one amount, shared by the farmers' boxes and bags) or for each vegetable (a rent on every row; each farmer's Patti takes its own)
    var rentMode by remember { mutableStateOf(if (edit?.rent?.byLine == true) "line" else "whole") }
    var rent by remember { mutableStateOf(edit?.rent?.takeIf { !it.byLine && it.rentPaise > 0 }?.let { money2(it.rentPaise) }.orEmpty()) }
    val packTypes = vm.settings.packTypes   // pack types (Settings): each line's box type, for its cooly
    // opened from the list (no rent there): the rent is fetched, so a rent for each vegetable is not lost when the invoice is changed
    LaunchedEffect(edit?.id) { if (edit != null && edit.rent == null) runCatching { vm.api.loadInvoice(edit.id) }.getOrNull()?.rent?.let { rr ->
        rentMode = if (rr.byLine) "line" else "whole"; if (!rr.byLine && rr.rentPaise > 0 && rent.isBlank()) rent = money2(rr.rentPaise)
        if (rr.byLine) rows.indices.forEach { i -> val r = rows[i]; val lr = rr.lines.firstOrNull { it.lineId == r.lineId }?.rentPaise ?: 0L; if (r.lineId.isNotBlank() && lr > 0 && r.rent.isBlank()) rows[i] = r.copy(rent = money2(lr)) } } }
    var addFarmerFor by remember { mutableStateOf<Int?>(null) }
    var addItemFor by remember { mutableStateOf<Int?>(null) }
    // filling the last row opens the next one, empty (user 2026-11-18: nothing is filled by itself)
    fun set(i: Int, r: LiRow) { rows[i] = r; if (i == rows.lastIndex && r.item != null) rows.add(LiRow(next++)) }
    val used = rows.filter { it.typed }
    val lineRents = used.sumOf { toPaise(it.rent) ?: 0L }
    val total = used.sumOf { boxesOf(it.boxes) ?: 0 }; val totalBags = used.sumOf { boxesOf(it.bags) ?: 0 }; val totalKg = used.sumOf { it.kgMilli ?: 0L }
    fun save(print: Boolean) {
        err = ""
        if (used.isEmpty()) { err = "Add at least one farmer with the vegetable and boxes"; return }
        val bad = rows.indexOfFirst { it.typed && !it.ok }
        if (bad >= 0) { err = "Line ${bad + 1}: choose the farmer and the vegetable, and enter the boxes, the bags (like 11 or 11+1) or the kg"; return }
        busy = true
        scope.launch {
            try {
                val lines = used.map { r -> LoadLine(r.lineId, r.farmer!!.id, "", "", r.item!!.id, "", r.grade.ifBlank { grades.firstOrNull().orEmpty() }, r.boxes.trim(), 0, r.bags.trim(), 0, r.kgMilli ?: 0L, r.remarks.trim(), r.packType, r.boxSize) }
                val x = vm.api.saveLoadInvoice(edit?.id, date, loadNo.trim(), vehicle.trim(), note.trim(), reason.trim(), lines, if (rentMode == "whole") rent.trim() else null)
                // rent for each vegetable: set on the saved lines (their ids, in the same order); back to one rent for the whole load when that is chosen again
                try {
                    if (rentMode == "line" && lineRents > 0) vm.api.setLoadRent(x.id, null, used.mapIndexed { i, r -> r.lineId.ifBlank { x.lines.getOrNull(i)?.lineId.orEmpty() } to r.rent.ifBlank { "0" } }.filter { it.first.isNotBlank() }.toMap())
                    else if (rentMode == "whole" && edit?.rent?.byLine == true) vm.api.setLoadRent(x.id, rent.ifBlank { "0" }, null)
                } catch (e2: Exception) { if (!(e2.message ?: "").contains("Nothing was changed", true)) vm.toast = "Saved; the rent was not: ${e2.message}" }
                onDone(x, print)
            } catch (e: Exception) { err = e.message ?: "Could not save"; busy = false }
        }
    }
    Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (edit != null) "Change load invoice ${edit.no}" else "New load invoice", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = LiGreen)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                Column { Text("Date", fontSize = 13.sp, color = LiHead)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedButton({ date = liShift(date, -1) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("◀") }
                        Text(liDmy(date), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = if (date > liToday()) LiRed else Color.Unspecified)
                        OutlinedButton({ date = liShift(date, 1) }, enabled = date < liShift(liToday(), 1), contentPadding = PaddingValues(horizontal = 8.dp)) { Text("▶") }
                    } }
                OutlinedTextField(loadNo, { loadNo = it.take(20) }, Modifier.width(140.dp), label = { Text("Load no.") }, singleLine = true)
                // The vehicle: chosen from the transport companies' vehicles (Masters → Transport), like the web; ✎ types one that is not on the list.
                Row(Modifier.width(260.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (typeVehicle) OutlinedTextField(vehicle, { vehicle = it.take(40) }, Modifier.weight(1f), label = { Text("Vehicle (optional)") }, singleLine = true)
                    else Picker(if (vehicles == null) "Loading vehicles…" else "Vehicle (optional)", vehicle,
                        listOf(VehicleOpt("", "No vehicle")) + (if (vehicle.isNotBlank() && vehicles.orEmpty().none { it.value.equals(vehicle.trim(), true) }) listOf(VehicleOpt(vehicle, vehicle)) else emptyList()) + vehicles.orEmpty(),
                        { it.label }, Modifier.weight(1f), code = { it.value }) { vehicle = it.value }
                    TextButton({ typeVehicle = !typeVehicle }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text(if (typeVehicle) "▾" else "✎", fontSize = 18.sp) }
                }
                Column(Modifier.width(250.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) { FilterChip(rentMode == "whole", { rentMode = "whole" }, { Text("Whole load") }); FilterChip(rentMode == "line", { rentMode = "line" }, { Text("Each vegetable") }) }
                    if (rentMode == "whole") OutlinedTextField(rent, { rent = it.filter { c -> c.isDigit() || c == '.' }.take(10) }, Modifier.fillMaxWidth(), label = { Text("Vehicle rent ₹ (optional)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    else Text("Vehicle rent: on each row below · total ${rupeesSign(lineRents)}", fontSize = 13.sp, color = Color.Gray)
                }
                OutlinedTextField(note, { note = it.take(200) }, Modifier.weight(1f), label = { Text("Remarks (optional)") }, singleLine = true)
            }
            if (date > liToday()) Text("Tomorrow's load", color = LiRed, fontSize = 14.sp)
            val byLine = rentMode == "line"
            val w = listOf(0.35f, 2.3f, 2.5f, 0.9f, if (packTypes.isNotEmpty()) 1.7f else 1f, 0.9f, 0.9f, 1.4f, 0.9f, 0.9f)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val heads = listOf("#", "FARMER", "VEGETABLE", "QUALITY", "BOXES", "BAGS", "KG", "REMARKS", "", "RENT ₹")
                (listOf(0, 1, 2, 3, 4, 5, 6, 7) + (if (byLine) listOf(9) else emptyList()) + 8).forEach { i -> Text(heads[i], Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = LiHead) }
            }
            rows.forEachIndexed { i, r -> androidx.compose.runtime.key(r.key) {
                val last = i == rows.lastIndex && !r.typed
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("${i + 1}", Modifier.weight(w[0]), color = if (last) Color.Gray else Color.Unspecified)
                    Row(Modifier.weight(w[1]), verticalAlignment = Alignment.CenterVertically) {
                        Picker("Code or name…", r.farmer?.label().orEmpty(), vm.farmers, { it.label() }, Modifier.weight(1f), code = { it.shopNo }) { p -> set(i, r.copy(farmer = p)) }
                        TextButton({ addFarmerFor = i }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                    }
                    Row(Modifier.weight(w[2]), verticalAlignment = Alignment.CenterVertically) {
                        VegChooser(vm, r.item, Modifier.weight(1f)) { it2 -> set(i, r.copy(item = it2)) }
                        TextButton({ addItemFor = i }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("+", fontSize = 20.sp, fontWeight = FontWeight.Bold) }
                    }
                    Box(Modifier.weight(w[3])) {
                        var open by remember { mutableStateOf(false) }
                        OutlinedButton({ open = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 6.dp)) { Text(r.grade.ifBlank { grades.firstOrNull() ?: "–" }, maxLines = 1) }
                        DropdownMenu(open, { open = false }) { (if (r.grade.isNotBlank() && r.grade !in grades) listOf(r.grade) + grades else grades).forEach { g -> DropdownMenuItem({ Text(g) }, { set(i, r.copy(grade = g)); open = false }) } }
                    }
                    Column(Modifier.weight(w[4])) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(r.boxes, { v -> set(i, r.copy(boxes = v.filter { c -> c.isDigit() || c == '+' }.take(30))) }, Modifier.weight(1f), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            isError = boxesOf(r.boxes) == null)
                        // the box type (its cooly on the Patti; bags at the Bag rate); none chosen: Box
                        if (packTypes.isNotEmpty()) Box(Modifier.weight(1f)) {
                            val isBox = { n: String -> n.trim().equals("box", true) }
                            val shown = packTypes.firstOrNull { it.first == r.packType }?.takeIf { !isBox(it.second) }?.second ?: if (r.packType.isNotBlank() && packTypes.none { it.first == r.packType }) r.packType else "Box"
                            var open by remember { mutableStateOf(false) }
                            OutlinedButton({ open = true }, Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(shown, maxLines = 1, fontSize = 13.sp) }
                            DropdownMenu(open, { open = false }) {
                                DropdownMenuItem({ Text("Box") }, { set(i, r.copy(packType = "")); open = false })
                                packTypes.filter { !isBox(it.second) }.forEach { (id, n) -> DropdownMenuItem({ Text(n) }, { set(i, r.copy(packType = id)); open = false }) }
                            }
                        }
                        }
                        val n = boxesOf(r.boxes); if (r.boxes.contains('+') && n != null) Text("= $n", fontSize = 12.sp, color = Color.Gray) else if (n == null) Text("like 11 or 11+1", fontSize = 12.sp, color = LiRed)
                    }
                    Column(Modifier.weight(w[5])) {
                        OutlinedTextField(r.bags, { v -> set(i, r.copy(bags = v.filter { c -> c.isDigit() || c == '+' }.take(30))) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                            isError = boxesOf(r.bags) == null)
                        val n = boxesOf(r.bags); if (r.bags.contains('+') && n != null) Text("= $n", fontSize = 12.sp, color = Color.Gray) else if (n == null) Text("like 4 or 4+1", fontSize = 12.sp, color = LiRed)
                    }
                    Column(Modifier.weight(w[6])) {
                        OutlinedTextField(r.kg, { v -> set(i, r.copy(kg = v.filter { c -> c.isDigit() || c == '.' }.take(10))) }, singleLine = true, placeholder = { Text("kg") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = r.kgMilli == null)
                        if (r.kgMilli == null) Text("like 120.5", fontSize = 12.sp, color = LiRed)
                    }
                    OutlinedTextField(r.remarks, { v -> set(i, r.copy(remarks = v.take(100))) }, Modifier.weight(w[7]), singleLine = true)
                    if (byLine) OutlinedTextField(r.rent, { v -> set(i, r.copy(rent = v.filter { c -> c.isDigit() || c == '.' }.take(10))) }, Modifier.weight(w[9]), singleLine = true, placeholder = { Text("₹") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    Row(Modifier.weight(w[8]), verticalAlignment = Alignment.CenterVertically) {
                        // Split (as the web): a bulk load one farmer brought for several farmers; a new line below, same vegetable and quality, for the other farmer
                        if (!last && r.item != null) TextButton({ rows.add(i + 1, LiRow(next++, item = r.item, grade = r.grade, remarks = "Split from " + (r.farmer?.label() ?: "line ${i + 1}"))) },
                            contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Split", fontSize = 13.sp) }
                        if (!last) Text("✕", Modifier.clickable { if (rows.size > 1) rows.removeAt(i) else rows[0] = LiRow(next++) }.padding(8.dp), color = LiRed, fontSize = 18.sp) }
                }
            } }
            Text("Total · ${used.size} lines · $total boxes · $totalBags bags · ${kgText(totalKg)} kg", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Text("Choose the farmer (type the code), the vegetable, its quality, the boxes or bags (11+1 is counted as 12) as on the paper. The next row opens empty. A bulk load one farmer brought for several farmers: Split a line and choose the other farmer.", fontSize = 14.sp, color = Color.Gray)
            if (edit != null) OutlinedTextField(reason, { reason = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Why is it changed? (optional)") }, singleLine = true)
            ErrorLine(err)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ save(false) }, enabled = !busy, colors = ButtonDefaults.buttonColors(containerColor = LiGreen), modifier = Modifier.height(52.dp)) {
                    Text(if (busy) "Saving…" else if (edit != null) "Save changes" else "Save load invoice ($total boxes" + (if (totalBags > 0) ", $totalBags bags" else "") + ")", fontSize = 17.sp) }
                OutlinedButton({ save(true) }, enabled = !busy, modifier = Modifier.height(52.dp)) { Text("🖨 Save & print", fontSize = 17.sp) }
                TextButton({ onDone(null, false) }) { Text("Cancel") }
            }
        }
    }
    addFarmerFor?.let { idx ->
        AddPartyDialog("supplier", vm, onDone = { p -> vm.farmers = (vm.farmers + p).sortedBy { it.name }; rows.getOrNull(idx)?.let { set(idx, it.copy(farmer = p)) }; addFarmerFor = null }, onClose = { addFarmerFor = null })
    }
    addItemFor?.let { idx -> AddItemDialog(vm, onDone = { it2 -> vm.items = (vm.items + it2).sortedBy { x -> x.title }; rows.getOrNull(idx)?.let { set(idx, it.copy(item = it2)) }; addItemFor = null }, onClose = { addItemFor = null }) }
}

/** + Add vegetable: name, variety, Tamil name and code (the web's Add vegetable sheet). */
@Composable
fun AddItemDialog(vm: PosViewModel, onDone: (Item) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }; var variety by remember { mutableStateOf("") }; var local by remember { mutableStateOf("") }; var code by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onClose, title = { Text("Add vegetable") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name, { name = it.uppercase() }, label = { Text("Name (English)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(variety, { variety = it }, label = { Text("Variety (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(local, { local = it }, label = { Text("Tamil name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(code, { code = it.filter { c -> c.isLetterOrDigit() }.take(8) }, label = { Text("Code (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            ErrorLine(err)
        } },
        confirmButton = { TextButton({
            if (name.isBlank()) { err = "Enter the name"; return@TextButton }
            busy = true
            scope.launch { try { onDone(vm.api.addItem(name.trim(), variety.trim(), local.trim(), code.trim())) } catch (e: Exception) { err = e.message ?: "Could not add"; busy = false } }
        }, enabled = !busy) { Text(if (busy) "Saving…" else "Save") } },
        dismissButton = { TextButton(onClose) { Text("Cancel") } })
}

/** Set / Change the vehicle rent of a load (the web's SetRentSheet): the whole load, or a rent for each vegetable (each farmer's Patti takes the rent of their own). */
@Composable
private fun SetRentDialog(vm: PosViewModel, x: LoadInvoice, cur: LoadRent, onClose: () -> Unit, onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    var byLine by remember { mutableStateOf(cur.byLine) }
    var rent by remember { mutableStateOf(if (cur.rentPaise > 0) money2(cur.rentPaise) else "") }
    val lineRent = remember { mutableStateMapOf<String, String>().apply { if (cur.byLine) cur.lines.forEach { put(it.lineId, if (it.rentPaise > 0) money2(it.rentPaise) else "") } } }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    fun paise(v: String?) = ((v?.toDoubleOrNull() ?: 0.0) * 100).let { Math.round(it) }
    val lineTotal = cur.lines.sumOf { paise(lineRent[it.lineId]) }
    val ok = if (byLine) lineTotal > 0 else paise(rent) > 0
    AlertDialog(onDismissRequest = { if (!busy) onClose() }, modifier = Modifier.widthIn(max = 820.dp), properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        title = { Text("Vehicle rent") },
        text = { Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(listOf(x.no, if (x.loadNo.isNotBlank()) "Load ${x.loadNo}" else "", liDmy(x.date), x.vehicle, if (cur.paidPaise > 0) "already paid ${rupeesSign(cur.paidPaise)}" else "").filter { it.isNotBlank() }.joinToString(" · "), color = Color.Gray)
            if (cur.lines.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!byLine, { byLine = false }, { Text("Whole load") }); FilterChip(byLine, { byLine = true }, { Text("Each vegetable") }) }
            if (byLine) {
                Text("A rent for each vegetable. The load's rent is their total; each farmer's Patti takes the rent of their own vegetables.", fontSize = 14.sp, color = Color.Gray)
                cur.lines.forEach { l ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(listOf(l.farmerCode, l.farmer).filter { it.isNotBlank() }.joinToString(" · "), Modifier.weight(1.4f), fontWeight = FontWeight.SemiBold)
                        Text(l.itemName + if (l.grade.isNotBlank()) " · ${l.grade}" else "", Modifier.weight(1.4f))
                        Text(listOf(if (l.boxes > 0) "${l.boxes} boxes" else "", if (l.bags > 0) "${l.bags} bags" else "").filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "–" }, Modifier.weight(1f), textAlign = TextAlign.End)
                        OutlinedTextField(lineRent[l.lineId].orEmpty(), { v -> lineRent[l.lineId] = v.filter { it.isDigit() || it == '.' }.take(10) }, Modifier.width(130.dp), singleLine = true, label = { Text("Rent (₹)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    }
                }
                Text("Total rent ${rupeesSign(lineTotal)}", fontWeight = FontWeight.Bold)
            } else OutlinedTextField(rent, { v -> rent = v.filter { it.isDigit() || it == '.' }.take(10) }, Modifier.width(240.dp), singleLine = true, label = { Text("Rent (₹)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
            Text("The rent is paid from Money → Expenses → Pay vehicle rent.", fontSize = 13.sp, color = Color.Gray)
            ErrorLine(err)
        } },
        confirmButton = { Button({ busy = true; err = ""; scope.launch {
            try { if (byLine) vm.api.setLoadRent(x.id, null, cur.lines.associate { it.lineId to lineRent[it.lineId].orEmpty() }) else vm.api.setLoadRent(x.id, rent, null); onDone() }
            catch (e: Exception) { err = e.message ?: "Could not save the rent"; busy = false } } }, enabled = !busy && ok, colors = ButtonDefaults.buttonColors(containerColor = LiGreen)) { Text(if (busy) "Saving…" else "Save rent") } },
        dismissButton = { TextButton(onClose, enabled = !busy) { Text("Cancel") } })
}

/** Paise as the rupees typed in a box: 1500 for ₹1500, 1500.5 for ₹1500.50. */
private fun money2(paise: Long): String = java.math.BigDecimal(paise).movePointLeft(2).stripTrailingZeros().toPlainString()

/** An ISO time from the server (UTC) in this device's time, as the web shows it: 18/11/2026 08:56. */
private fun localTime(iso: String): String = try {
    val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
    SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US).format(f.parse(iso.take(19))!!)
} catch (_: Exception) { iso.take(16).replace('T', ' ') }
