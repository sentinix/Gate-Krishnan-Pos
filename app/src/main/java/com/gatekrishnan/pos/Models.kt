package com.gatekrishnan.pos

/** imageAt: when its picture was last set in the vegetable master (0 = no picture). */
data class Item(val id: String, val code: String, val name: String, val variety: String, val localName: String, val category: String, val imageAt: Long = 0) {
    /** English name with variety (used for searching and as the second line). */
    val english get() = name + if (variety.isNotBlank()) " · $variety" else ""
    /** What the shop sees everywhere: the Tamil name, or the English name when no Tamil name is set. */
    val title get() = localName.ifBlank { english }
    /** Pick-list label: Tamil name, then English name and the code, so any of them can be searched. */
    val pickLabel get() = title + (if (localName.isNotBlank()) " · $english" else "") + (if (code.isNotBlank()) "  [$code]" else "")
}

/** farmer: a supplier (shown with its code); a customer is shown by name only (its shop no. is a serial number, not shown). */
data class Party(val id: String, val name: String, val shopNo: String, val place: String, val phone: String, val duePaise: Long?, val farmer: Boolean = false, val stopped: Stopped? = null)

/** A credit customer who stopped buying: no bill for [days] days and nothing paid since. stopOn: credit billing is stopped (Super Admin switch). */
data class Stopped(val stopOn: Boolean, val days: Int, val lastBill: String, val lastBillNo: String)

/** today: the day's rate per vegetable; lastForCustomer: the customer's last rate per vegetable as (date, paise). */
data class Rates(val today: Map<String, Long>, val lastForCustomer: Map<String, Pair<String, Long>>)

data class BillSummary(val id: String, val no: String, val time: String, val customer: String, val shopNo: String, val totalPaise: Long, val paidPaise: Long, val balancePaise: Long, val status: String, val by: String = "", val lines: List<PrintLine> = emptyList(),
    val date: String = "", val items: String = "", val qtyMilli: Long = 0, val customerId: String = "") {
    val live get() = status == "posted"
}

/** Who is signed in: approver = the Vegetable Admin or the Super Admin (deletes and changes at once); anyone else (the collector) asks. */
data class Rights(val username: String, val name: String, val role: String, val approver: Boolean, val permissions: List<String> = emptyList(), val isAdmin: Boolean = false, val access: Access = Access())
/** Office hours and home access (the server's services/officeHours accessNow, sent with /auth/me): open = every menu the role allows; outside office hours
 *  only the menus (areas such as "veg.sales") or single sub-menus ("page:/veg/retail-bill") in homeAreas. The server refuses everything else whatever the app shows. */
data class Access(val open: Boolean = true, val homeAreas: List<String> = emptyList(), val days: List<Int> = emptyList(), val start: String = "", val end: String = "", val tz: String = "")
/** A request to edit or delete a bill (kind "invoice") or an arrival. status: open, approved (edit allowed once), rejected or done. */
data class ChangeReq(val id: String, val kind: String, val targetId: String, val targetNo: String, val action: String, val status: String, val reason: String, val answer: String, val by: String, val at: String)

/** packTypes: Settings → pack types (id to name), chosen on each Load invoice line for its cooly on the Farmer Patti. */
data class Settings(val taxBp: Long, val roundOff: Boolean, val grades: List<String> = emptyList(), val loadStock: Boolean = false, val packTypes: List<Pair<String, String>> = emptyList())

/** One arrival line with kg left to sell: a farmer's lot of one vegetable (the web "Farmer (arrival · left)"). */
data class Arrival(
    val arrivalId: String, val lineId: String, val date: String, val farmer: String, val farmerCode: String,
    val itemId: String, val itemName: String, val leftMilli: Long?, val vendorId: String = "",
    /** "load" for a load counted in boxes (no kg limit, boxes are the limit); empty for an arrival (kg are the limit). */
    val source: String = "", val no: String = "", val boxes: Int? = null, val leftBoxes: Int? = null,
    /** For the register-like list: kg arrived (less rejected; null for a load with no kg), kg sold on Retail bills, and whether the arrival is approved yet. */
    val arrivedMilli: Long? = null, val soldMilli: Long = 0, val approved: Boolean = true, val soldBoxes: Int = 0,
    /** A load line: its bags (and bags left), the loose kg of opened bags (and left), the selling price per unit, and how many days old the load is. */
    val bags: Int = 0, val leftBags: Int? = null, val looseMilli: Long = 0, val leftLooseMilli: Long? = null, val spPaise: Long = 0, val ageDays: Int = 0, val old: Boolean = false,
    /** The load's own number (paper), and the Mudakku lot (a load line keyed Average or Poor, or a Mudakku arrival line); else GOOD. */
    val loadNo: String = "", val mudakku: Boolean = false,
) {
    val lotWord get() = if (mudakku) "MUDAKKU" else "GOOD"
    val key get() = "$arrivalId|$lineId"
    /** The units it is sold by, as the web's unitsOf: box, bag, kg (where the load invoice gave the kg), loose (kg of opened bags). */
    val units: List<String> get() = buildList { if ((boxes ?: 0) > 0) add("box"); if (bags > 0) add("bag"); if ((arrivedMilli ?: 0) > 0) add("kg"); if (looseMilli > 0) add("loose") }
    /** "Yesterday's · " / "3 days old · " for an earlier load. */
    val oldMark get() = if (!old) "" else if (ageDays == 1) "Yesterday's · " else "$ageDays days old · "
}

/** A unit's word: box(es), bag(s), kg, kg loose. */
fun unitWord(u: String, many: Boolean = true) = when (u) { "bag" -> if (many) "bags" else "bag"; "kg" -> "kg"; "loose" -> "kg loose"; else -> if (many) "boxes" else "box" }

/** A row of the Retail bill grid, the web columns: code, vegetable, load invoice · farmer (left), boxes / bags / kg (the count in the line's unit), total kg, price, value.
 *  boxes: how many, in the line's unit (whole boxes or bags; kg for a kg or loose line). qty: the Total kg typed on a box or bag line (then it is priced per kg). */
data class BillRow(val id: Long, val code: String = "", val item: Item? = null, val arrival: Arrival? = null, val qty: String = "", val rate: String = "", val boxes: String = "", val unit: String = "") {
    val qtyMilli get() = parseMilli(qty) ?: 0L
    val ratePaise get() = parsePaise(rate) ?: 0L
    /** The unit it is sold by: the one chosen, else the first the load line has (box, then bag, then kg). */
    val unitNow: String get() { val us = arrival?.units.orEmpty(); return if (unit in us) unit else us.firstOrNull() ?: "box" }
    val byKg get() = unitNow == "kg" || unitNow == "loose"
    /** Total kg typed on a box or bag line: billed as kg × price per kg (the boxes or bags are still taken from the load). */
    val kgPriced get() = !byKg && qty.isNotBlank()
    /** The count in the unit, in thousandths (a box is 1000, so boxes × rate works out like kg × rate). */
    val countMilli: Long get() = if (byKg) parseMilli(boxes) ?: 0L else (boxes.trim().toIntOrNull() ?: 0) * 1000L
    val amountPaise get() = if (item == null) 0L else lineAmount(if (kgPriced) qtyMilli else countMilli, ratePaise)
    /** The kg this line takes off its load line (kg lines and Total kg on box or bag lines). */
    val kgTaken: Long get() = if (kgPriced) qtyMilli else if (unitNow == "kg") countMilli else 0L
}

/** byBox: sold by the box or bag (unit "bag"): qtyMilli / 1000 is the count and the rate is per box or bag. */
/** lessPaise / lessPerKgPaise: a vegetable-wise less (Receive invoice-wise, ₹ per kg) on the line. */
data class PrintLine(val name: String, val farmer: String, val qtyMilli: Long, val ratePaise: Long, val netPaise: Long, val byBox: Boolean = false, val unit: String = "", val itemId: String = "",
    val lessPaise: Long = 0, val lessPerKgPaise: Long = 0)

/** What the saved bill looks like on paper (from the server's invoice view). */
data class Receipt(
    val invoiceNo: String, val date: String, val customer: String, val shopNo: String,
    val lines: List<PrintLine>, val lessPaise: Long, val totalPaise: Long, val oldBalancePaise: Long, val cashPaise: Long, val netBalancePaise: Long,
    val shopName: String, val shopNameTa: String, val tagline: String, val address: String, val phone: String, val proprietor: String, val footer: String,
    val blessing: String = "", val taglineTa: String = "", val stallNo: String = "", val trayBalance: Int = 0, val traysGiven: Int = 0, val deductionPaise: Long = 0, val traysReturned: Int = 0,
    /** the vegetable-wise less of the lines (in the LESS AMOUNT, off the balance), and the goods returned on the bill (credit notes) */
    val lineLessPaise: Long = 0, val returnsPaise: Long = 0, val returnNos: String = "",
)

class ApiError(message: String, val status: Int = 0, val data: org.json.JSONObject? = null) : Exception(message)

/** One line of the arrival entry, as on the web: buyer, vegetable, kg, price, farmer, quality, trays, returns, rejected kg, remarks. */
data class ArrivalRow(val id: Long, val lineId: String = "", val code: String = "", val item: Item? = null, val qty: String = "", val rate: String = "", val buyer: Party? = null, val farmer: Party? = null,
    val quality: String = "", val trays: String = "", val returns: String = "", val rejected: String = "", val remarks: String = "", val kgBox: String = "", val boxCount: String = "",
    /** The web's newer fields: bags (beside the boxes), trays issued to the buyer, CASH BILL payment (no buyer), and the load line it comes from (load stock on). */
    val bags: String = "", val traysIssued: String = "", val cashPayMode: String = "", val load: LoadStockLine? = null, val loadUnit: String = "",
    /** The farmer section of the Arrival entry it belongs to (several farmers can be entered at once, one section each). */
    val section: Long = 0) {
    val qtyMilli get() = parseMilli(qty) ?: 0L
    val valuePaise get() = lineAmount(qtyMilli, parsePaise(rate) ?: 0L)
    val used get() = item != null || qty.isNotBlank() || rate.isNotBlank()
}
data class OrderRow(val id: Long, val code: String = "", val item: Item? = null, val qty: String = "", val rate: String = "") {
    val amountPaise get() = if (item != null) lineAmount(parseMilli(qty) ?: 0L, parsePaise(rate) ?: 0L) else 0L
}

/** The vegetable whose code is exactly what was typed (the web screens' CODE box). */
fun List<Item>.byCode(t: String): Item? = t.trim().takeIf { it.isNotEmpty() }?.let { c -> firstOrNull { it.code.isNotBlank() && it.code.equals(c, ignoreCase = true) } }

/** A saved bill opened for editing: what the form needs to fill itself again. */
data class EditLine(val itemId: String, val itemName: String, val vendorId: String, val arrivalId: String, val arrivalLineId: String, val qtyMilli: Long, val ratePaise: Long, val boxes: Int, val source: String = "",
    val unit: String = "", val bags: Int = 0, val byBox: Boolean = false, val kgPriced: Boolean = false)
data class EditBill(val id: String, val no: String, val date: String, val retail: Boolean, val customerId: String, val lessPaise: Long, val paidPaise: Long, val totalPaise: Long, val mode: String, val lines: List<EditLine>,
    val traysIssued: Int = 0, val traysReturned: Int = 0, val customerName: String = "")

/** A saved arrival opened for editing. status: draft, submitted, approved or billed. */
data class EditArrival(val id: String, val no: String, val date: String, val status: String, val vendorId: String, val note: String, val lines: List<EditArrivalLine>)
data class EditArrivalLine(val lineId: String, val itemId: String, val qtyMilli: Long, val ratePaise: Long, val customerId: String, val trays: Int, val returns: Int, val quality: String, val rejectedMilli: Long, val remarks: String,
    val bags: Int = 0, val traysIssued: Int = 0, val cashPayMode: String = "", val loadId: String = "", val loadLineId: String = "", val loadUnit: String = "")

/** A load invoice line as stock (GET /veg/load-stock): what came and what is left, in boxes, bags, kg and loose kg. unit: box, bag or kg (what it was loaded with). */
data class LoadStockLine(val loadId: String, val lineId: String, val no: String, val loadNo: String, val date: String, val vendorId: String, val farmer: String, val farmerCode: String, val itemId: String,
    val boxes: Int, val leftBoxes: Int, val bags: Int, val leftBags: Int, val kgMilli: Long, val leftMilli: Long?, val looseMilli: Long, val leftLooseMilli: Long, val unit: String, val hasLeft: Boolean, val old: Boolean, val ageDays: Int,
    val itemName: String = "", val grade: String = "", val soldBoxes: Int = 0, val soldBags: Int = 0, val soldMilli: Long = 0, val soldLooseMilli: Long = 0,
    val wastedBoxes: Int = 0, val wastedBags: Int = 0, val closingBoxes: Int = 0, val closingBags: Int = 0, val due: Boolean = false,
    val wastedMilli: Long = 0, val wastedLooseMilli: Long = 0, val wastedPackMilli: Long = 0, val openedBoxes: Int = 0, val openedBags: Int = 0,
    val closingNowMilli: Long = 0, val closingDate: String = "", val paid: Boolean = false) {
    /** Boxes or bags still left whole (they need weighing for Closing stock or Wastage). */
    val packsLeft get() = leftBoxes > 0 || leftBags > 0
    /** Boxes or bags left to weigh for Closing stock: not on a line already paid to the farmer on a Patti (its kg is on that Patti), as the web. */
    val closable get() = !paid && packsLeft
    val packText get() = listOf(if (leftBoxes > 0) "$leftBoxes boxes" else "", if (leftBags > 0) "$leftBags bags" else "").filter { it.isNotBlank() }.joinToString(" + ")
    val key get() = "$loadId|$lineId"
    val leftText get() = listOf(if (boxes > 0) "$leftBoxes boxes" else "", if (bags > 0) "$leftBags bags" else "", if (kgMilli > 0 && leftMilli != null) "${kgText(leftMilli)} kg" else "", if (looseMilli > 0) "${kgText(leftLooseMilli)} kg loose" else "").filter { it.isNotBlank() }.joinToString(" · ")
}
/** A customer who stopped buying, as the entry screens are warned (GET /veg/stopped-customers). */
data class StoppedBuyer(val customerId: String, val customer: String, val days: Int, val duePaise: Long)

/** Kg per box × boxes: the total kg as text for the Kg box, or null when either is not typed (then the Kg box is typed by hand). */
fun kgFromBoxes(kgBox: String, boxes: String): String? {
    val per = parseMilli(kgBox) ?: return null; val n = boxes.trim().toIntOrNull() ?: return null
    return if (per > 0 && n > 0) kgText(per * n) else null
}

/** Search by the start of the name, shop no. or phone: typing "i" lists only those that start with "i" (not every name with an i in it). */
fun Party.startsWithQuery(q: String): Boolean {
    val t = q.trim()
    if (t.isEmpty()) return true
    // a number ("66") finds every customer with it anywhere: in the name, the shop no. or the phone
    if (t.any { it.isDigit() }) return listOf(name, shopNo, phone).any { it.contains(t, ignoreCase = true) }
    return (listOf(name, phone) + if (farmer) listOf(shopNo) else emptyList()).any { it.startsWith(t, ignoreCase = true) }
}
/** The same for a "shop no. · name (place)" label: one of its parts starts with what is typed. */
fun labelStartsWith(label: String, q: String): Boolean { val t = q.trim(); return t.isEmpty() || label.split(" · ").map { it.substringBefore(" (").trim() }.any { it.startsWith(t, ignoreCase = true) } }

// ------------------------------------------------------------------ load invoice: the paper of a load (each farmer, the vegetable, boxes "11+1", bags, kg)
data class LoadLine(val lineId: String, val vendorId: String, val farmer: String, val farmerCode: String, val itemId: String, val itemName: String, val grade: String,
    val boxesText: String, val boxes: Int, val bagsText: String, val bags: Int, val kgMilli: Long, val remarks: String, val packType: String = "", val boxSize: String = "")
data class LoadInvoice(val id: String, val no: String, val date: String, val loadNo: String, val vehicle: String, val note: String, val status: String, val by: String,
    val totalBoxes: Int, val totalBags: Int, val totalKgMilli: Long, val lines: List<LoadLine>, val cancelReason: String = "", val cancelledBy: String = "",
    val rent: LoadRent? = null, val history: List<LoadHistory> = emptyList())
/** A load's vehicle rent (GET /veg/load-invoices/:id): the rent, paid, due; byLine: a rent for each vegetable (lines). */
data class LoadRent(val rentPaise: Long, val paidPaise: Long, val duePaise: Long, val byLine: Boolean, val lines: List<RentLine>, val payments: List<RentPay>)
data class RentLine(val lineId: String, val farmer: String, val farmerCode: String, val itemName: String, val grade: String, val boxes: Int, val bags: Int, val rentPaise: Long)
data class RentPay(val no: String, val date: String, val amountPaise: Long, val fromRetailCash: Boolean, val by: String)
/** One change in a load invoice's history: created, changed, wastage, closing stock… */
data class LoadHistory(val kind: String, val by: String, val at: String, val reason: String, val changes: List<String>)
/** The Load stock page's counts: lines kept too long (due) and older lines still with stock, and after how many days a line is due. */
data class LoadStockData(val rows: List<LoadStockLine>, val dueLines: Int, val oldLines: Int, val wastageDays: Int)

/** "11+1" → 12, "64 + 1" → 65; blank → 0; anything else → null. */
fun boxesOf(v: String): Int? { val t = v.replace(Regex("\\s+"), ""); if (t.isEmpty()) return 0; return if (Regex("^\\d{1,5}(\\+\\d{1,5})*$").matches(t)) t.split('+').sumOf { it.toInt() } else null }

/** One customer's line of the Vyapari daily status (shop: the customer's shop no., from the customer list). */
data class VyapariRow(val id: String, val name: String, val phone: String, val opening: Long, val sales: Long, val coll: Long, val less: Long, val balance: Long, val shop: String = "")

/** A receipt of the day (GET /veg/payments): source "cashbill" for a CASH BILL paid at the counter; withLines: paid against bill lines. */
data class PayRow(val id: String, val no: String, val party: String, val partyId: String, val mode: String, val amountPaise: Long, val by: String, val status: String, val source: String,
    val invoiceNo: String, val invoiceId: String, val date: String, val createdAt: String, val reference: String, val note: String, val withLines: Boolean) {
    /** A CASH BILL receipt (paid at the counter) or a collection from a customer, as the web splits them. */
    val cashBill get() = if (source.isNotBlank()) source == "cashbill" else party == "CASH BILL" || party == "Walk-in"
    /** Only money received from a customer that is not against a bill and not a deduction can be changed. */
    val editable get() = partyId.isNotBlank() && invoiceId.isBlank() && mode != "deduction" && !withLines
}

/** A vehicle offered on a load invoice: the vehicle no. (or a transport company's name) and what the list shows. */
data class VehicleOpt(val value: String, val label: String)

/** An arrival for its approval buttons (the web's arrival page): entryStatus draft / submitted / approved / billed; status cancelled when deleted;
 *  asked: the counter's open correction request (by, at, reason). */
data class ArrivalInfo(val id: String, val no: String, val date: String, val status: String, val entryStatus: String, val vendorId: String, val vendor: String,
    val createdBy: String, val cancelReason: String, val cancelledBy: String, val asked: Triple<String, String, String>?, val lines: List<ArrivalInfoLine>, val history: List<LoadHistory>) {
    val live get() = status != "cancelled"
    val isSub get() = live && entryStatus == "submitted"
    val isAppr get() = live && entryStatus in listOf("approved", "billed")
    val anyBilled get() = lines.any { it.billStatus.isNotBlank() }
}
data class ArrivalInfoLine(val lineId: String, val itemName: String, val ratePaise: Long, val billStatus: String, val paidPattiId: String, val pattiNo: String, val trays: Int)
/** A submitted arrival line for the customer check: arrival id / line, its no., farmer, vegetable, kg, price, value, quality, buyer, checked by. */
data class CheckLine(val id: String, val lineId: String, val no: String, val vendor: String, val itemName: String, val qtyMilli: Long, val ratePaise: Long, val valuePaise: Long, val quality: String,
    val customerId: String, val buyer: String, val shopNo: String, val checked: Boolean, val checkedBy: String) { val key get() = "$id|$lineId" }

// ------------------------------------------------------------------ trays (the web's Trays page)
data class TrayBalance(val partyId: String, val name: String, val kind: String, val shopNo: String, val trays: Int)
data class TrayEntry(val id: String, val date: String, val type: String, val label: String, val party: String, val qty: Int, val ref: String, val note: String, val by: String, val status: String)
data class TrayPage(val physical: Int, val withCustomers: Int, val ownedByVendors: Int, val lost: Int, val balances: List<TrayBalance>, val ledger: List<TrayEntry>, val types: List<Pair<String, String>>)
data class TrayParty(val id: String, val shopNo: String, val name: String, val place: String, val trays: Int)
