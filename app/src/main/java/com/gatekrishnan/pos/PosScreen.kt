package com.gatekrishnan.pos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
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

private val Green = Color(0xFF1B6B45)
private val DeepGreen = Color(0xFF0F3D2A)
private val Mint = Color(0xFFDCEFE2)
private val Field = Color(0xFFD3EAD9)
private val Yellow = Color(0xFFFFEB3B)
private val Orange = Color(0xFFEF6C00)
private val Red = Color(0xFFC62828)

@Composable
fun PosScreen(vm: PosViewModel) {
    var vegFor by remember { mutableStateOf<Long?>(null) }        // row choosing its vegetable (pictures)
    var farmerFor by remember { mutableStateOf<Long?>(null) }     // row choosing its farmer (arrival)
    var customerDialog by remember { mutableStateOf<Boolean?>(null) }   // null = closed, false = pick, true = add new
    var menu by remember { mutableStateOf(false) }
    var billsOpen by remember { mutableStateOf(false) }
    val snack = remember { SnackbarHostState() }
    LaunchedEffect(vm.toast) { if (vm.toast.isNotEmpty()) { snack.say(vm.toast); vm.toast = "" } }

    Scaffold(snackbarHost = { SnackbarHost(snack) }, containerColor = Mint,
        topBar = {
            Row(Modifier.fillMaxWidth().background(DeepGreen).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.screen = "home" }) { Text("← Home", color = Color.White) }
                Text("🥬 Retail bill", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text(vm.printerState, color = Color(0xFFB7DCC4), fontSize = 14.sp)
                Spacer(Modifier.width(8.dp))
                TextButton({ billsOpen = true; vm.loadTodayBills() }) { Text("📋 Today's bills", color = Color.White) }
                TextButton({ vm.refresh() }) { Text(if (vm.busy) "Loading…" else "↻ Refresh", color = Color.White) }
                Box {
                    TextButton({ menu = true }) { Text("⚙ Settings", color = Color.White) }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(if (vm.paperPx == 384) "✔ 58 mm paper" else "58 mm paper") }, { vm.setPaper(384); menu = false })
                        DropdownMenuItem({ Text(if (vm.paperPx == 576) "✔ 80 mm paper" else "80 mm paper") }, { vm.setPaper(576); menu = false })
                        DropdownMenuItem({ Text("Copies: ${vm.copies} (tap to change)") }, { vm.setCopyCount(if (vm.copies >= 3) 1 else vm.copies + 1) })
                        DropdownMenuItem({ Text("Test print") }, { vm.testPrint(); menu = false })
                        DropdownMenuItem({ Text("Sign out") }, { menu = false; vm.signOut() })
                    }
                }
            }
        }) { pad ->
        PullRefresh(vm.refreshing, { vm.pullRefresh() }, Modifier.padding(pad).fillMaxSize()) {
        Row(Modifier.fillMaxSize().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // ------------------------------------------------ left: header, grid, number pad
            Column(Modifier.weight(0.70f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                vm.editing?.let { EditBanner("Editing bill ${it.no}: change the vegetables, load, boxes, bags, kg, price, trays or less, then Save. It keeps the number ${it.no}; the customer and money received stay.") { vm.stopEdit() } }
                HeaderStrip(vm, onCustomer = { if (vm.editing == null) customerDialog = false }, onAdd = { if (vm.editing == null) customerDialog = true })
                StoppedAlert(vm)
                GridHeader(vm.showKg)
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    itemsIndexed(vm.rows, key = { _, r -> r.id }) { i, r -> LineRow(vm, i, r, { vegFor = r.id }, { farmerFor = r.id }) }
                }
                NumPad(vm)
            }
            // ------------------------------------------------ right: totals
            Totals(vm, Modifier.weight(0.30f).fillMaxHeight())
        }
        }
    }

    vegFor?.let { id -> VegPicker(vm, onPick = { vm.pickItem(id, it); vegFor = null; farmerFor = if (vm.rows.firstOrNull { r -> r.id == id }?.arrival == null) id else null }, onClose = { vegFor = null }) }
    farmerFor?.let { id -> vm.rows.firstOrNull { it.id == id }?.let { r -> if (r.item != null) FarmerPicker(vm, r, onClose = { farmerFor = null }) } }
    if (billsOpen) BillsDialog(vm) { billsOpen = false }
    customerDialog?.let { adding -> CustomerDialog(vm, adding) { customerDialog = null } }
}

// ---------------------------------------------------------------------- header: Bill No., Date, Viyabari, Add Customer
@Composable
private fun HeaderStrip(vm: PosViewModel, onCustomer: () -> Unit, onAdd: () -> Unit) {
    val today = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
    fun show(d: String) = d.split("-").reversed().joinToString("/")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.width(90.dp)) { Label("Bill No."); Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(Color.White).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) { Text(vm.editing?.no ?: "New", fontSize = 16.sp, maxLines = 1) } }
        // the date: today, or the latest load invoice date (tomorrow's load): "Bill 15/11's load"
        Column(Modifier.width(150.dp)) {
            Label("Date")
            val latest = vm.latestLoad
            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(if (vm.billDate > today) Color(0xFFFFE0B2) else Field)
                .clickable(enabled = vm.editing == null && latest > today) { vm.billDate = if (vm.billDate == latest) today else latest; vm.clearBillLines() }.padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
                Text(show(vm.billDate) + if (vm.editing == null && latest > today) "  ⇄" else "", fontSize = 16.sp, fontWeight = if (vm.billDate > today) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
        Column(Modifier.weight(1f)) {
            Label(if (vm.editing != null) "Viyabari (customer)" else "Viyabari (customer) · leave empty for an unknown buyer")
            val c = vm.customer
            Row(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(10.dp)).background(Field).border(1.dp, Green, RoundedCornerShape(10.dp)).clickable(onClick = onCustomer).padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(when { c != null -> c.name; vm.editing != null -> vm.editing?.customerName?.ifBlank { "CASH BILL" } ?: "CASH BILL"; else -> "CASH BILL · tap to choose the customer" }, Modifier.weight(1f), fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (c == null) Color(0xFF555555) else Color.Black, fontWeight = if (c == null) FontWeight.Normal else FontWeight.Bold)
                if (c != null && vm.editing == null) Text("✕", Modifier.clickable { vm.clearCustomer() }.padding(horizontal = 14.dp, vertical = 10.dp), color = Red, fontSize = 18.sp)
            }
        }
        Button(onAdd, Modifier.height(48.dp), enabled = vm.editing == null, colors = ButtonDefaults.buttonColors(containerColor = Green), shape = RoundedCornerShape(10.dp)) { Text("+ Add Customer") }
    }
    if (vm.editing == null && vm.latestLoad > today && vm.billDate != vm.latestLoad) TextButton({ vm.billDate = vm.latestLoad; vm.clearBillLines() }) { Text("Bill ${show(vm.latestLoad)}'s load", color = Green, fontWeight = FontWeight.Bold) }
    if (vm.billDate > today) Text("Tomorrow's load: this bill is dated tomorrow", color = Red, fontSize = 14.sp)
    if (vm.walkIn) Text(if (vm.cashParty) "CASH BILL: paid in full now, no old balance." else "No customer: billed as CASH BILL and paid in full now.", color = Color(0xFF55655B), fontSize = 14.sp)
}

/** A customer who stopped buying: the red alert of the web Retail bill. */
@Composable
private fun StoppedAlert(vm: PosViewModel) {
    val c = vm.customer ?: return; val st = c.stopped ?: return
    fun show(d: String) = d.split("-").reversed().joinToString("/")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFFFEBEE)).border(2.dp, Red, RoundedCornerShape(10.dp)).padding(10.dp)) {
        Text(if (st.stopOn) "CREDIT BILLING STOPPED" else "HIGH ALERT · stopped buying", color = Red, fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text("${c.name} has no bill for ${st.days} days (last ${st.lastBillNo} on ${show(st.lastBill)}) and has paid nothing since; owes ${rupeesSign(vm.oldBalance)}. " +
            if (st.stopOn) "Collect a payment first (any amount), or make this bill Paid in full." else "Collect the old balance.", fontSize = 14.sp, color = Color(0xFF7F1D1D))
    }
}

@Composable private fun Label(t: String) = Text(t, fontSize = 14.sp, color = Color(0xFF33443A), modifier = Modifier.padding(bottom = 2.dp, start = 2.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Column widths: #, code, vegetable, load · farmer, boxes, bags, kg (when shown), total kg, price, value. */
private fun widths(kg: Boolean) = listOfNotNull(0.35f, 0.75f, 2.3f, 3.3f, 0.8f, 0.8f, if (kg) 0.85f else null, 0.85f, 0.95f, 1.05f)

@Composable
private fun GridHeader(kg: Boolean) = Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
    val w = widths(kg)
    listOfNotNull("#", "CODE", "VEGETABLE NAME", "FARMER · LOAD (LEFT)", "BOXES", "BAGS", if (kg) "KG" else null, "TOT. KG", "PRICE", "VALUE").forEachIndexed { i, t ->
        Text(t, Modifier.weight(w[i]), fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color(0xFF33443A), textAlign = if (i >= 4) TextAlign.End else TextAlign.Start, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------------- one line of the bill
@Composable
private fun LineRow(vm: PosViewModel, index: Int, r: BillRow, onVeg: () -> Unit, onFarmer: () -> Unit) {
    val item = r.item; val a = r.arrival; val w = widths(vm.showKg)
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(64.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${index + 1}", Modifier.weight(w[0]), fontSize = 15.sp)
        // code: a number, typed with the number pad below
        Entry(r.code, vm.focus == Focus(r.id, 3), true, Modifier.weight(w[1])) { vm.focus = Focus(r.id, 3) }
        // vegetable: picture + name, tap to choose from pictures
        Row(Modifier.weight(w[2]).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(Field).clickable(onClick = onVeg), verticalAlignment = Alignment.CenterVertically) {
            if (item != null) {
                Box(Modifier.padding(5.dp).size(44.dp).clip(RoundedCornerShape(8.dp))) { VegImage(item, emojiSize = 24) }
                Column(Modifier.weight(1f)) {
                    Text(item.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 17.sp, maxLines = if (item.localName.isNotBlank()) 2 else 3, overflow = TextOverflow.Ellipsis)
                    if (item.localName.isNotBlank()) Text(item.english, fontSize = 12.sp, lineHeight = 14.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("✕", color = Red, fontSize = 18.sp, modifier = Modifier.clickable { vm.removeRow(r.id) }.padding(horizontal = 10.dp, vertical = 8.dp))
            } else Text("Vegetable…", Modifier.padding(horizontal = 10.dp), color = Color(0xFF555555), fontSize = 15.sp, maxLines = 1)
        }
        // load invoice · farmer (left)
        Box(Modifier.weight(w[3]).fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(if (item == null) Color(0xFFE8F1EA) else if (a?.old == true) Color(0xFFFFEBEE) else Color.White)
            .border(1.dp, if (item != null && a == null) Red else Color(0xFFB9D3C2), RoundedCornerShape(8.dp))
            .clickable(enabled = item != null, onClick = onFarmer).padding(horizontal = 10.dp), contentAlignment = Alignment.CenterStart) {
            when {
                item == null -> Text("Vegetable first", fontSize = 15.sp, color = Color(0xFF777777), maxLines = 1)
                a == null -> Column {
                    Text(if (vm.arrivalsFor(item).isEmpty()) "No load has this vegetable left" else "Load invoice · farmer…", fontSize = 15.sp, color = Red, maxLines = 1)
                    // what is left of it, GOOD lots and MUDAKKU lots apart
                    vm.stockByQ(item, r.id).take(2).forEach { (mud, t) -> Row(verticalAlignment = Alignment.CenterVertically) { LotTag(mud); Spacer(Modifier.width(4.dp)); Text(t, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) } }
                }
                else -> Column {
                    // the lot (GOOD / MUDAKKU), the farmer, then the load invoice; an earlier load's age goes on the second line with what is left
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        LotTag(a.mudakku); Spacer(Modifier.width(6.dp))
                        Text(listOf(listOf(a.farmerCode, a.farmer).filter { it.isNotBlank() }.joinToString(" "), a.no + if (a.loadNo.isNotBlank()) " (${a.loadNo})" else "").filter { it.isNotBlank() }.joinToString(" · "), fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (a.old) Red else Color.Unspecified)
                    }
                    Text(a.oldMark + vm.leftText(a, r.id), fontSize = 14.sp, color = if (a.old) Red else Green, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // boxes, bags (and kg): the count is typed in the unit the line is sold by; a box the load line does not have is off
        listOfNotNull(2, 5, if (vm.showKg) 6 else null).forEachIndexed { k, col ->
            val has = a != null && when (col) { 5 -> "bag" in a.units; 6 -> "kg" in a.units || "loose" in a.units; else -> "box" in a.units }
            val mine = a != null && vm.unitCol(r.unitNow) == col
            val u = when (col) { 5 -> "bag"; 6 -> if (a != null && "kg" in a.units) "kg" else "loose"; else -> "box" }
            val lf = if (has) vm.leftFor(a!!, u, r.id) else null
            val overNow = mine && vm.overLeft(r) != null
            Entry(if (mine) r.boxes else "", vm.focus == Focus(r.id, col), has, Modifier.weight(w[4 + k]), hint = if (has && lf != null && !(mine && r.boxes.isNotEmpty())) "of ${if (u == "box" || u == "bag") "${lf / 1000}" else kgText(lf)}" else "",
                error = if (overNow) "Only ${lf?.let { if (u == "box" || u == "bag") "${it / 1000}" else kgText(it) }} left" else "") { vm.focusUnit(r.id, col) }
        }
        // Total kg: on a box or bag line, prices it per kg (the boxes or bags are still taken from the load)
        val kgCol = if (vm.showKg) 7 else 6
        val ko = vm.kgOver(r)
        Entry(if (!r.byKg) r.qty else "", vm.focus == Focus(r.id, 0), a != null && !r.byKg, Modifier.weight(w[kgCol]), error = if (ko != null) "Only ${kgText(ko)} kg left" else "") { vm.focus = Focus(r.id, 0) }
        Entry(r.rate, vm.focus == Focus(r.id, 1), item != null, Modifier.weight(w[kgCol + 1]), Color(0xFFFFF59D), hint = if (a == null) "" else if (r.kgPriced || r.byKg) "/kg" else "/" + unitWord(r.unitNow, false)) { vm.focus = Focus(r.id, 1) }
        Text(if (r.amountPaise > 0) rupees(r.amountPaise) else "0.00", Modifier.weight(w[kgCol + 2]), textAlign = TextAlign.End, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun Entry(value: String, active: Boolean, enabled: Boolean, modifier: Modifier, bg: Color = Field, hint: String = "", error: String = "", onClick: () -> Unit) =
    Box(modifier.fillMaxHeight().clip(RoundedCornerShape(8.dp)).background(if (!enabled) Color(0xFFE8F1EA) else if (error.isNotEmpty()) Color(0xFFFFEBEE) else bg)
        .border(if (active) 2.5.dp else if (error.isNotEmpty()) 1.5.dp else 0.dp, if (active) Orange else if (error.isNotEmpty()) Red else Color.Transparent, RoundedCornerShape(8.dp))
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp), contentAlignment = Alignment.CenterEnd) {
        Column(horizontalAlignment = Alignment.End) {
            if (value.isNotEmpty()) Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            else if (hint.isNotEmpty()) Text(hint, fontSize = 13.sp, color = Color.Gray, maxLines = 1)
            if (error.isNotEmpty()) Text(error, fontSize = 11.sp, lineHeight = 12.sp, color = Red, maxLines = 1, fontWeight = FontWeight.Bold)
        }
    }

// ---------------------------------------------------------------------- number pad (types into the highlighted box)
@Composable
private fun NumPad(vm: PosViewModel) {
    val on = vm.focus != null
    val label = when (val f = vm.focus) { null -> "Tap a Code / Boxes / Bags / Kg / Total kg / Price box to type"; else -> when (f.rowId) { Focus.LESS -> "Typing: Less amount"; Focus.COLLECTION -> "Typing: Collection"
        Focus.TRAYS_IN -> "Typing: Trays issued"; Focus.TRAYS_OUT -> "Typing: Trays returned"
        else -> "Typing: Line ${vm.rows.indexOfFirst { it.id == f.rowId } + 1} · " + listOf("Total kg", "Price", "Boxes", "Code", "", "Bags", "Kg")[f.col] } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.White).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, fontSize = 14.sp, color = if (on) Orange else Color.Gray, fontWeight = FontWeight.Bold)
        val row1 = listOf("1", "2", "3", "4", "5", "6", "7", "⌫")
        val row2 = listOf("8", "9", "0", ".")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row1.forEach { k -> PadKey(k, Modifier.weight(1f), on) { vm.key(k) } } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            row2.forEach { k -> PadKey(k, Modifier.weight(1f), on) { vm.key(k) } }
            PadKey("Clear box", Modifier.weight(1.3f), on, Color(0xFFFFE0DD)) { vm.clearFocused() }
            PadKey("Next ➜", Modifier.weight(1.7f), on, Orange, Color.White) { vm.next() }
        }
    }
}

@Composable
private fun PadKey(t: String, modifier: Modifier, enabled: Boolean, bg: Color = Color(0xFFE6F2EA), fg: Color = Color.Black, onClick: () -> Unit) =
    Box(modifier.height(52.dp).clip(RoundedCornerShape(10.dp)).background(if (enabled) bg else Color(0xFFF0F0F0)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(t, fontSize = 22.sp, fontWeight = FontWeight.Medium, color = if (enabled) fg else Color.LightGray)
    }

// ---------------------------------------------------------------------- right side: Veg. Value … Bill Amount, Save, Save & Print
@Composable
private fun Totals(vm: PosViewModel, modifier: Modifier) {
    fun choose(v: String) { vm.payKind = v; if (v == "part") vm.focus = Focus(Focus.COLLECTION, 0) else if (vm.focus?.rowId == Focus.COLLECTION) vm.focus = null }
    var asking by remember { mutableStateOf(false) }
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color(0xFFEAF6EE)).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // the figures scroll when they do not fit; Save / Save & Print always stay in view at the bottom
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (vm.totalKg > 0) Fig("Total kg", "${kgText(vm.totalKg)} kg")
            Fig("Veg. Value", rupeesSign(vm.vegValue))
            if (!vm.walkIn) Fig("Old Balance", if (vm.customer == null) "—" else rupeesSign(vm.oldShown), if (vm.oldShown > 0) Red else Color.Unspecified)
            Label("Less Amount"); Entry(vm.less, vm.focus == Focus(Focus.LESS, 0), true, Modifier.fillMaxWidth().height(46.dp)) { vm.focus = Focus(Focus.LESS, 0) }
            // trays given with this bill and brought back (a customer only)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.weight(1f)) { Label("Trays issued"); Entry(if (vm.walkIn) "" else vm.traysIssued, vm.focus == Focus(Focus.TRAYS_IN, 0), !vm.walkIn, Modifier.fillMaxWidth().height(46.dp)) { vm.focus = Focus(Focus.TRAYS_IN, 0) } }
                Column(Modifier.weight(1f)) { Label("Trays returned"); Entry(if (vm.walkIn) "" else vm.traysReturned, vm.focus == Focus(Focus.TRAYS_OUT, 0), !vm.walkIn, Modifier.fillMaxWidth().height(46.dp)) { vm.focus = Focus(Focus.TRAYS_OUT, 0) } }
            }
            vm.editing?.let { e -> Fig("Received on this bill", rupeesSign(e.paidPaise)); Text("Changing bill ${e.no}: what was received on it stays (the new total cannot be less).", fontSize = 13.sp, color = Color.Gray) }
            if (vm.editing == null) {
                Label("Payment")
                // the web's Payment choice: Credit bill (pay later) / Paid in full / Part payment; a CASH BILL is always paid in full
                listOf("credit" to "Credit bill (pay later)", "full" to "Paid in full", "part" to "Part payment").forEach { (v, t) ->
                    val on = vm.effPay == v; val ok = !vm.walkIn || v == "full"
                    Row(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) Color(0xFFC8E6C9) else Color.White)
                        .clickable(enabled = ok) { choose(v) }.padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(on, { choose(v) }, enabled = ok)
                        Text(t, Modifier.weight(1f), fontSize = 16.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (ok) Color.Unspecified else Color.Gray)
                    }
                }
                if (vm.effPay == "part") { Label("Paid now"); Entry(vm.collection, vm.focus == Focus(Focus.COLLECTION, 0), true, Modifier.fillMaxWidth().height(46.dp)) { vm.focus = Focus(Focus.COLLECTION, 0) } }
                if (vm.effPay == "full") Fig("Paid now", rupeesSign(vm.collectionPaise), Green)
                if (vm.effPay != "credit") Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("cash" to "Cash", "upi" to "UPI", "bank" to "Bank").forEach { (v, t) ->
                        FilterChip(vm.mode == v, { vm.mode = v }, label = { Text(t, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1) }, modifier = Modifier.weight(1f))
                    }
                }
            }
            if (!vm.walkIn && vm.collectionPaise > 0) Fig("Balance after collection", rupeesSign(vm.balanceAfter), if (vm.balanceAfter > 0) Red else Green)
            vm.lastBill?.let { b -> Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton({ vm.viewReceipt(b) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("👁") }
                OutlinedButton({ vm.printLast() }, Modifier.weight(1f)) { Text("🖨 Last bill ${b.invoiceNo} · ${rupeesSign(b.totalPaise)}", maxLines = 1, overflow = TextOverflow.Ellipsis) } } }
        }
        // the bill amount always stays in view, above Save
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Yellow).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Bill Amount", Modifier.weight(1f), fontSize = 16.sp, maxLines = 2)
            Text(rupeesSign(vm.grandTotal), fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
        }
        if (vm.error.isNotEmpty()) Text(vm.error, color = MaterialTheme.colorScheme.error, fontSize = 15.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
        // a line short of stock: the Vegetable admin may ask the Super Admin to sell more (once approved, save again)
        vm.over?.let { Button({ asking = true }, Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Text("Ask the Super Admin", maxLines = 1) } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ vm.clearBill() }, Modifier.weight(0.8f).height(52.dp), enabled = vm.hasLines || vm.customer != null, contentPadding = PaddingValues(horizontal = 4.dp)) { Text("Clear", maxLines = 1) }
            Button({ vm.save(false) }, Modifier.weight(1.2f).height(52.dp), enabled = !vm.busy && vm.hasLines, colors = ButtonDefaults.buttonColors(containerColor = Green), contentPadding = PaddingValues(horizontal = 4.dp)) { Text(if (vm.busy) "Saving…" else if (vm.editing != null) "Save changes" else "Save", fontSize = 17.sp, maxLines = 1) }
        }
        Button({ vm.save(true) }, Modifier.fillMaxWidth().height(56.dp), enabled = !vm.busy && vm.hasLines, colors = ButtonDefaults.buttonColors(containerColor = Orange)) { Text(if (vm.editing != null) "🖨  Save changes & Print" else "🖨  Save & Print", fontSize = 18.sp, maxLines = 1) }
    }
    if (asking) {
        var why by remember { mutableStateOf("") }
        val o = vm.over
        AlertDialog(onDismissRequest = { asking = false }, title = { Text("Ask the Super Admin") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (o != null) Text("Selling ${o.optLong("over").let { if (o.optString("unit") == "kg" || o.optString("unit") == "loose") kgText(it) + " kg" else "$it " + unitWord(o.optString("unit")) }} more of ${o.optString("itemName")} (load ${o.optString("loadNo")}) than is left needs the Super Admin's approval.")
                Text("Once approved, save this bill again: the approval is used by it, today only.", color = Color.Gray, fontSize = 14.sp)
                OutlinedTextField(why, { why = it }, Modifier.fillMaxWidth(), label = { Text("Reason") }) } },
            confirmButton = { Button({ vm.askOversell(why); asking = false }, enabled = why.isNotBlank()) { Text("Ask") } },
            dismissButton = { TextButton({ asking = false }) { Text("Cancel") } })
    }
}

/** A label and its figure on one line: the label takes the room left and may wrap; the figure never breaks. */
@Composable
private fun Fig(label: String, value: String, color: Color = Color.Unspecified) =
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 6.dp), color = Color(0xFF33443A), fontSize = 15.sp, lineHeight = 17.sp)
        Text(value, fontWeight = FontWeight.Bold, fontSize = 17.sp, color = color, maxLines = 1, softWrap = false)
    }

// ---------------------------------------------------------------------- choose the vegetable from pictures
/** Choose a vegetable from pictures (search by Tamil / English name or code). stock: show what is left in the arrivals (retail bill). */
@Composable
fun VegPicker(vm: PosViewModel, onPick: (Item) -> Unit, onClose: () -> Unit, stock: Boolean = true) {
    var q by remember { mutableStateOf("") }
    // the top 10 vegetables that came in and sold most often (last 30 days), most first, each with a star; the rest by name. A typed code that matches exactly comes before all.
    val top = remember(vm.items, vm.vegUse) { vm.items.filter { (vm.vegUse[it.id] ?: 0) > 0 }.sortedWith(compareByDescending<Item> { vm.vegUse[it.id] ?: 0 }.thenBy { it.title }).take(10).map { it.id } }
    val list = vm.items.filter { q.isBlank() || (it.title + " " + it.english + " " + it.code + " " + it.localName).lowercase().contains(q.trim().lowercase()) }
        .sortedWith(compareBy<Item> { top.indexOf(it.id).let { r -> if (r < 0) Int.MAX_VALUE else r } }.thenBy { it.title })
        .let { l -> if (q.isBlank()) l else l.sortedBy { if (it.code.equals(q.trim(), true)) 0 else 1 } }
    // a typed code that is exactly one vegetable's code picks it at once, unless another code starts the same way (4 and 48)
    // nothing is picked by itself: the user taps the vegetable
    Dialog(onClose) {
        Card(Modifier.fillMaxWidth(0.92f).fillMaxHeight(0.9f), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(q, { q = it }, placeholder = { Text("Search vegetable / code / தமிழ்") }, singleLine = true, keyboardOptions = NoSuggest, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp))
                    OutlinedButton(onClose, Modifier.height(54.dp)) { Text("Close") }
                }
                if (list.isEmpty()) Text(if (vm.busy) "Loading…" else "No vegetables found", color = Color.Gray)
                LazyVerticalGrid(GridCells.Adaptive(135.dp), verticalArrangement = Arrangement.spacedBy(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(list, key = { it.id }) { it ->
                        val arrs = if (stock) vm.arrivalsFor(it).filter { a -> vm.available(a, -1L) } else emptyList()
                        val boxSum = arrs.sumOf { a -> a.leftBoxes ?: 0 }; val bagSum = arrs.sumOf { a -> a.leftBags ?: 0 }; val kgSum = arrs.sumOf { a -> (if ((a.arrivedMilli ?: 0) > 0) a.leftMilli ?: 0 else 0) + (a.leftLooseMilli ?: 0) }
                        val left = listOfNotNull(if (boxSum > 0) "$boxSum boxes" else null, if (bagSum > 0) "$bagSum bags" else null, if (kgSum > 0) "${kgText(kgSum)} kg" else null).joinToString(" · ")
                        Card(Modifier.fillMaxWidth().clickable { onPick(it) }, shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFF4FAF6)), elevation = CardDefaults.cardElevation(2.dp)) {
                            Column {
                                Box(Modifier.fillMaxWidth().height(96.dp).clip(RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp))) {
                                    VegImage(it)
                                    if (it.id in top) Text("★", Modifier.align(Alignment.TopStart).padding(6.dp).clip(RoundedCornerShape(50)).background(Color(0xFFFFC107)).padding(horizontal = 8.dp, vertical = 2.dp),
                                        color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                }
                                Column(Modifier.padding(8.dp)) {
                                    Text(it.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 17.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text(if (it.localName.isBlank()) " " else it.english, fontSize = 14.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (stock) Text(if (arrs.isNotEmpty()) left.ifEmpty { "in loads" } + " left" else "no load left", fontSize = 14.sp, color = if (arrs.isNotEmpty()) Green else Red, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    else if (it.code.isNotBlank()) Text("Code ${it.code}", fontSize = 14.sp, color = Green, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- choose the load invoice and farmer for a line (with what is left)
@Composable
private fun FarmerPicker(vm: PosViewModel, row: BillRow, onClose: () -> Unit) {
    val item = row.item!!
    val options = vm.arrivalsFor(item)
    val head = Color(0xFF55655B)
    val cw = listOf(2.8f, 1f, 1f, 1.2f)
    Dialog(onClose) {
        Card(Modifier.width(880.dp).heightIn(max = 640.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))) { VegImage(item, emojiSize = 30) }
                    Column { Text("Load invoice · farmer", fontSize = 20.sp, fontWeight = FontWeight.Bold); Text("${item.title} — today's loads first; earlier loads in red (sell them first)", color = Color.Gray, fontSize = 15.sp) }
                }
                if (options.isEmpty()) Text("No load has this vegetable left", color = Red)
                else Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    listOf("FARMER · LOAD INVOICE", "BOXES LEFT", "BAGS LEFT", "KG LEFT").forEachIndexed { k, t ->
                        Text(t, Modifier.weight(cw[k]), fontSize = 13.sp, fontWeight = FontWeight.Bold, color = head, textAlign = if (k == 0) TextAlign.Start else TextAlign.End, maxLines = 1)
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(options, key = { it.key }) { a ->
                        val ok = vm.available(a, row.id)
                        val bx = vm.leftFor(a, "box", row.id); val bg = vm.leftFor(a, "bag", row.id)
                        val kg = listOfNotNull(vm.leftFor(a, "kg", row.id)?.let { "${kgText(it)} kg" }, vm.leftFor(a, "loose", row.id)?.let { "${kgText(it)} loose" }).joinToString(" · ")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (row.arrival?.key == a.key) Color(0xFFC8E6C9) else if (a.old) Color(0xFFFFEBEE) else Color(0xFFF1F5F2))
                            .clickable(enabled = ok) { vm.pickArrival(row.id, a); onClose() }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            VegThumb(vm, a.itemId, 44.dp); Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(cw[0])) {
                                Row(verticalAlignment = Alignment.CenterVertically) { LotTag(a.mudakku); if (a.loadNo.isNotBlank()) Text("  Load ${a.loadNo}", fontSize = 13.sp, color = Color.Gray) }
                                Text(listOf(listOf(a.farmerCode, a.farmer).filter { it.isNotBlank() }.joinToString(" "), a.no).filter { it.isNotBlank() }.joinToString("  ·  "), fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (a.old) Red else Color.Unspecified)
                                Text(listOf(a.oldMark.removeSuffix(" · "), a.date.split("-").reversed().joinToString("/"), if (a.spPaise > 0) "SP ${rupees(a.spPaise)}" else "").filter { it.isNotBlank() }.joinToString(" · "), fontSize = 14.sp, color = if (a.old) Red else Color.Gray)
                            }
                            Text(bx?.let { "${it / 1000}" + (a.boxes?.let { b -> " of $b" } ?: "") } ?: "—", Modifier.weight(cw[1]), textAlign = TextAlign.End, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (ok) Green else Red)
                            Text(bg?.let { "${it / 1000} of ${a.bags}" } ?: "—", Modifier.weight(cw[2]), textAlign = TextAlign.End, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (ok) Green else Red)
                            Text(kg.ifEmpty { "—" }, Modifier.weight(cw[3]), textAlign = TextAlign.End, fontSize = 15.sp, color = if (ok) Green else Red, maxLines = 1)
                        }
                    }
                }
                OutlinedButton(onClose, Modifier.fillMaxWidth()) { Text("Cancel") }
            }
        }
    }
}

// ---------------------------------------------------------------------- choose / add the customer
@Composable
private fun CustomerDialog(vm: PosViewModel, startAdding: Boolean, onClose: () -> Unit) {
    var q by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(startAdding) }
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    Dialog(onClose) {
        Card(Modifier.width(560.dp).heightIn(max = 620.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!adding) {
                    Text("Viyabari (customer)", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(q, { q = it }, placeholder = { Text("Type name or phone…") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    val list = vm.customers.filter { it.startsWithQuery(q) }   // names / shop nos. / phones starting with what is typed
                    LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(list, key = { it.id }) { p ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFF1F5F2)).clickable { vm.pickCustomer(p); onClose() }.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                                Column(Modifier.weight(1f)) {
                                    Text(p.name, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                    Text(listOf(p.place, p.phone).filter { it.isNotBlank() }.joinToString(" · "), fontSize = 14.sp, color = Color.Gray)
                                }
                                p.duePaise?.takeIf { it != 0L }?.let { Text(rupees(it), color = Red, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClose, Modifier.weight(1f)) { Text("Cancel") }
                        Button({ adding = true }, Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("+ Add Customer") }
                    }
                } else {
                    Text("Add Customer", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(phone, { phone = it.filter(Char::isDigit).take(10) }, label = { Text("Mobile (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton({ if (startAdding) onClose() else adding = false }, Modifier.weight(1f)) { Text("Back") }
                        Button({ vm.addCustomer(name, phone); onClose() }, Modifier.weight(1f), enabled = name.isNotBlank(), colors = ButtonDefaults.buttonColors(containerColor = Green)) { Text("Save customer") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Dialog(onClose: () -> Unit, content: @Composable () -> Unit) =
    androidx.compose.ui.window.Dialog(onClose, androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) { content() }


// ---------------------------------------------------------------------- today's bills, with a reprint button on each
@Composable
fun BillsDialog(vm: PosViewModel, onClose: () -> Unit) {
    Dialog(onClose) {
        Card(Modifier.width(1000.dp).heightIn(max = 640.dp), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White)) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val today = remember { java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Today's bills", Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    OutlinedButton({ onClose(); vm.screen = "bills" }) { Text("🗂 Bills of all days") }
                }
                val list = vm.todayBills
                when {
                    list == null -> Text("Loading…", color = Color.Gray)
                    list.isEmpty() -> Text("No bills yet today.", color = Color.Gray)
                    else -> {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                            Text("BILL / SHOP", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.Gray)
                            Text("BILL", Modifier.width(110.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.Gray, textAlign = TextAlign.End)
                            Text("BALANCE", Modifier.width(110.dp), fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.Gray, textAlign = TextAlign.End)
                            Spacer(Modifier.width(330.dp))
                        }
                        LazyColumn(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            itemsIndexed(list, key = { _, b -> b.id }) { sl, b ->
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(Color(0xFFF1F5F2)).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        // the bill number, then the shop (shop no. · name) in bold; the time under it
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("${sl + 1}.  ", fontSize = 15.sp, color = Color.Gray)
                                            Text(b.no, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                                            val shop = b.customer   // the customer's name only
                                            if (shop.isNotBlank()) Text("  ·  $shop", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = Green, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(b.time, fontSize = 14.sp, color = Color.Gray, maxLines = 1)
                                        // the bill's vegetables: picture, farmer, vegetable, qty × rate
                                        b.lines.forEach { l ->
                                            val n = Math.round(l.qtyMilli / 1000.0)
                                            Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                VegThumb(vm, l.itemId, 28.dp)
                                                Text(listOf(l.farmer, l.name, if (l.byBox) "$n ${if (l.unit == "bag") "bags" else "boxes"}" else "${kgText(l.qtyMilli)} kg").filter { it.isNotBlank() }.joinToString(" · ") +
                                                    " × ${rupees(l.ratePaise)} = ${rupees(l.netPaise)}", fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                            }
                                        }
                                    }
                                    Text(rupees(b.totalPaise), Modifier.width(110.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
                                    Text(rupees(b.balancePaise), Modifier.width(110.dp), textAlign = TextAlign.End, color = if (b.balancePaise > 0) Red else Color.Unspecified)
                                    Spacer(Modifier.width(8.dp))
                                    BillActions(vm, b, today, emptyList(), onEdit = { onClose(); vm.startEdit(b.id, "") }, onMessage = { vm.toast = it }, onChanged = { vm.loadTodayBills() })
                                }
                            }
                        }
                    }
                }
                OutlinedButton(onClose, Modifier.fillMaxWidth()) { Text("Close") }
            }
        }
    }
}

/** The vegetable box of the arrival and order screens: shows the chosen vegetable's picture and full name; tap to choose from pictures. */
@Composable
fun VegChooser(vm: PosViewModel, item: Item?, modifier: Modifier = Modifier, onPick: (Item) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current   // opening drops the box being typed in, so closing does not jump back to it
    Row(modifier.heightIn(min = 56.dp).clip(RoundedCornerShape(8.dp)).background(Color.White).border(1.dp, Color(0xFF8A9A90), RoundedCornerShape(8.dp)).clickable { focus.clearFocus(true); open = true }.padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (item != null) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(6.dp))) { VegImage(item, emojiSize = 22) }
            Spacer(Modifier.width(6.dp))
            Column(Modifier.weight(1f)) {
                Text(item.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (item.localName.isNotBlank()) Text(item.english, fontSize = 12.sp, lineHeight = 14.sp, color = Color.Gray, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else Text("Vegetable…", Modifier.weight(1f), color = Color(0xFF555555), fontSize = 15.sp, maxLines = 1)
        Text("▾", color = Color.Gray)
    }
    if (open) VegPicker(vm, onPick = { onPick(it); open = false }, onClose = { open = false }, stock = false)
}

/** The lot of a load line: GOOD, or MUDAKKU (a load line keyed Average or Poor). */
@Composable
fun LotTag(mud: Boolean) = Text(if (mud) "MUDAKKU" else "GOOD", Modifier.clip(RoundedCornerShape(6.dp)).background(if (mud) Color(0xFFFFE082) else Color(0xFFC8E6C9)).padding(horizontal = 6.dp, vertical = 1.dp),
    fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.Black, maxLines = 1)
