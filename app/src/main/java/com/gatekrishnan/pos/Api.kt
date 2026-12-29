package com.gatekrishnan.pos

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/** Talks to finance-backend (the same /api the web app uses). */
class Api(private var base: String, private var token: String, private val onSignedOut: () -> Unit) {

    fun configure(server: String, token: String) { this.base = normalize(server); this.token = token }

    private suspend fun call(path: String, method: String = "GET", body: JSONObject? = null): JSONObject = withContext(Dispatchers.IO) {
        val c = try {
            (URL(base + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method; connectTimeout = 10000; readTimeout = 20000
                setRequestProperty("Accept", "application/json")
                if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
            }
        } catch (e: Exception) { throw ApiError("Bad server address") }
        try {
            // sending the body opens the connection: no network here is "cannot reach", not a bad address
            if (body != null) try { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json"); c.outputStream.use { it.write(body.toString().toByteArray()) } }
                catch (e: Exception) { throw ApiError("Cannot reach the server at $base. Check Wi-Fi and the address.") }
            val code = try { c.responseCode } catch (e: Exception) { throw ApiError("Cannot reach the server at $base. Check Wi-Fi and the address.") }
            val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            val json = try { JSONObject(text.ifBlank { "{}" }) } catch (e: Exception) { JSONObject() }
            if (code == 401 && !path.startsWith("/auth/login")) { onSignedOut() }
            if (code !in 200..299) throw ApiError(json.optString("error").ifBlank { "Request failed ($code)" }, code, json.optJSONObject("data") ?: json)
            json
        } finally { c.disconnect() }
    }

    suspend fun login(username: String, password: String): String {
        val r = call("/auth/login", "POST", JSONObject().put("username", username).put("password", password))
        return r.getString("token")
    }

    /** itemId -> the name to print (Tamil when set), so bills show Tamil vegetable names. */
    private var itemNames: Map<String, String> = emptyMap()
    private var itemNamesByEnglish: Map<String, String> = emptyMap()   // when a bill line has no vegetable id, match it by its English name

    suspend fun items(): List<Item> = call("/veg/items").getJSONArray("items").map {
        Item(it.str("id"), it.str("code"), it.str("name"), it.str("variety"), it.str("localName"), it.str("category"), it.optLong("imageAt"))
    }.also { list -> itemNames = list.associate { it.id to it.title }; itemNamesByEnglish = list.associate { it.english.lowercase() to it.title } }


    /** Every vegetable's thumbnail from the vegetable master: itemId -> image data URL. */
    suspend fun itemThumbs(): Map<String, String> = call("/veg/items/images").optJSONObject("images")?.let { o -> o.keys().asSequence().associateWith { o.optString(it) } }.orEmpty()
    /** One vegetable's full picture (data URL), or "" when it has none. */
    suspend fun itemImage(id: String): String = try { call("/veg/items/$id/image").str("image") } catch (e: ApiError) { if (e.status == 404) "" else throw e }

    suspend fun customers(): List<Party> = call("/veg/parties?kind=customer").getJSONArray("parties").map {
        Party(it.str("id"), it.str("name"), it.str("shopNo"), it.str("place"), it.str("phone"), if (it.has("duePaise")) it.optLong("duePaise") else null)
    }

    suspend fun customerDue(id: String): Long = call("/veg/parties/$id").optJSONObject("party")?.optLong("duePaise") ?: 0L

    /** One customer as the Retail bill shows them: what they owe and whether they stopped buying (the web's party.stopped). */
    suspend fun customerInfo(id: String): Party {
        val p = call("/veg/parties/$id").optJSONObject("party") ?: JSONObject()
        val st = p.optJSONObject("stopped")?.let { Stopped(it.optBoolean("stopOn"), it.optInt("days"), it.str("lastBill"), it.str("lastBillNo")) }
        return Party(p.str("id").ifBlank { id }, p.str("name"), p.str("shopNo"), p.str("place"), p.str("phone"), p.optLong("duePaise"), stopped = st)
    }

    /** The Vegetable admin asks the Super Admin to sell more of a load line than is left (POST /veg/oversell). */
    suspend fun askOversell(loadId: String, lineId: String, unit: String, extra: String, reason: String) {
        call("/veg/oversell", "POST", JSONObject().put("loadId", loadId).put("lineId", lineId).put("unit", unit).put("extra", extra).put("reason", reason))
    }

    suspend fun addCustomer(name: String, phone: String): Party {
        val r = call("/veg/parties", "POST", JSONObject().put("kind", "customer").put("name", name).put("phone", phone))
        val p = r.optJSONObject("party") ?: r
        return Party(p.str("id"), p.str("name"), p.str("shopNo"), p.str("place"), p.str("phone"), 0L)
    }

    /** editing: a saved Retail bill being changed; what it took counts as left again (as the web's form). */
    /** The load invoice lines with something left to sell (the web Retail bill's ?loads=only), by box, bag or kg. */
    suspend fun arrivals(editing: String = ""): List<Arrival> = call("/veg/retail-bills/arrivals?loads=only" + if (editing.isNotBlank()) "&editing=" + URLEncoder.encode(editing, "UTF-8") else "").getJSONArray("rows").map {
        fun lng(k: String) = if (!it.has(k) || it.isNull(k)) null else it.optLong(k)
        fun int(k: String) = if (!it.has(k) || it.isNull(k)) null else it.optInt(k)
        Arrival(it.str("arrivalId"), it.str("lineId"), it.str("date"), it.str("farmer"), it.str("farmerCode"), it.str("itemId"), it.str("itemName"), lng("leftMilli"), it.str("vendorId"),
            it.str("source"), it.str("no"), int("boxes"), int("leftBoxes"), lng("acceptedMilli"), it.optLong("soldMilli"), it.optBoolean("approved", true), it.optInt("soldBoxes"),
            it.optInt("bags"), int("leftBags"), it.optLong("looseMilli"), lng("leftLooseMilli"), it.optLong("spPaise"), it.optInt("ageDays"), it.optBoolean("old"),
            it.str("loadNo"), it.optBoolean("mudakku"))
    }

    suspend fun rates(customerId: String?): Rates {
        val r = call("/veg/rates" + if (customerId != null) "?customerId=" + URLEncoder.encode(customerId, "UTF-8") else "")
        val today = r.optJSONObject("rates")?.let { o -> o.keys().asSequence().associateWith { o.optLong(it) } }.orEmpty()
        val last = r.optJSONObject("lastForCustomer")?.let { o -> o.keys().asSequence().associateWith { o.getJSONObject(it).let { x -> x.optString("date") to x.optLong("ratePaise") } } }.orEmpty()
        return Rates(today, last)
    }

    suspend fun settings(): Settings {
        val s = call("/veg/settings").getJSONObject("settings")
        val bp = if (s.optBoolean("taxEnabled")) Math.round(s.optDouble("taxRatePct", 0.0) * 100) else 0L
        val g = s.optJSONArray("grades")
        val pt = s.optJSONArray("packTypes") ?: JSONArray()
        return Settings(bp, s.optBoolean("roundOff"), if (g == null) emptyList() else (0 until g.length()).map { g.optString(it) }.filter { it.isNotBlank() }, s.optBoolean("loadStock"),
            (0 until pt.length()).map { pt.getJSONObject(it) }.map { it.str("id") to it.str("name") }.filter { it.first.isNotBlank() && it.second.isNotBlank() })
    }

    /** A Retail bill line as the web sends it: sold from a load line in its unit (box, bag, kg or loose), with Total kg when it is priced per kg. */
    private fun retailLines(lines: List<BillRow>): JSONArray {
        val arr = JSONArray()
        lines.forEach { r -> val a = r.arrival!!; val u = r.unitNow
            val o = JSONObject().put("source", "load").put("arrivalId", a.arrivalId).put("lineId", a.lineId).put("unit", u).put("rate", r.rate.trim()).put("byBox", u == "box")
            if (r.kgPriced) o.put("kg", r.qty.trim())
            when (u) { "bag" -> o.put("bags", r.boxes.trim()); "kg", "loose" -> o.put("qty", r.boxes.trim()); else -> o.put("boxes", r.boxes.trim()) }
            arr.put(o) }
        return arr
    }

    /** Saves the bill (one customer's sale from load invoices; no customer = CASH BILL, paid in full) and returns what to print. */
    suspend fun saveBill(customerId: String, date: String, lines: List<BillRow>, lessPaise: Long, paidPaise: Long, mode: String, requestId: String, traysIssued: String = "", traysReturned: String = ""): Receipt {
        val body = JSONObject().put("customerId", customerId).put("date", date).put("lines", retailLines(lines))
            .put("less", if (lessPaise > 0) rateField(lessPaise) else "").put("paid", if (paidPaise > 0) rateField(paidPaise) else "")
            .put("mode", mode).put("requestId", requestId)
        if (customerId.isNotBlank()) body.put("traysIssued", traysIssued.trim()).put("traysReturned", traysReturned.trim())
        return receiptOf(call("/veg/retail-bills", "POST", body))
    }


    suspend fun farmers(): List<Party> = call("/veg/parties?kind=supplier").getJSONArray("parties").map {
        Party(it.str("id"), it.str("name"), it.str("shopNo"), it.str("place"), it.str("phone"), null, farmer = true)
    }

    /** The vehicles a load invoice can be on, like the web: every transport company's vehicles (Masters → Transport; a company with no vehicle no.
     *  saved is offered by its name), then the vehicles on Transport (lorry) entries of the last 6 months. Each vehicle once. */
    suspend fun vehicles(from: String, to: String): List<VehicleOpt> {
        val seen = HashSet<String>(); val out = ArrayList<VehicleOpt>()
        fun norm(v: String) = v.trim().uppercase().replace(Regex("\\s+"), " ")
        fun push(value: String, label: String) { val k = norm(value); if (k.isNotEmpty() && seen.add(k)) out.add(VehicleOpt(value, label)) }
        val companies = runCatching { call("/veg/parties?kind=transport&all=1").optJSONArray("parties") }.getOrNull() ?: JSONArray()
        val nameOf = HashMap<String, String>()
        for (i in 0 until companies.length()) {
            val p = companies.getJSONObject(i); val name = p.str("name"); nameOf[p.str("id")] = name
            val off = if (p.has("active") && !p.optBoolean("active", true)) " · inactive" else ""
            val brands = p.optJSONObject("vehicleBrands"); val nos = p.optJSONArray("vehicles") ?: JSONArray()
            for (j in 0 until nos.length()) { val no = nos.optString(j).trim(); val b = brands?.str(no).orEmpty(); push(no, "$no · $name${if (b.isNotBlank()) " ($b)" else ""}$off") }
            if (nos.length() == 0) push(name, "$name${p.str("shopNo").let { if (it.isNotBlank()) " · $it" else "" }} · no vehicle no. saved$off")
        }
        val lorries = runCatching { call("/veg/transports?from=$from&to=$to").let { it.optJSONArray("transports") ?: it.optJSONArray("rows") } }.getOrNull() ?: JSONArray()
        for (i in 0 until lorries.length()) {
            val t = lorries.getJSONObject(i); val no = norm(t.str("vehicleNo")); if (no.isEmpty()) continue
            push(no, "$no · ${t.str("company").ifBlank { nameOf[t.str("companyId")].orEmpty() }.ifBlank { "Transport entry" }}")
        }
        return out
    }

    /** One arrival for one farmer (the web makes one arrival per farmer from the rows). Returns the arrival number. */
    suspend fun saveArrival(farmerId: String, date: String, note: String, lines: List<ArrivalRow>, submit: Boolean): String {
        val arr = arrivalLines(lines)
        val r = call("/veg/arrival-entries", "POST", JSONObject().put("vendorId", farmerId).put("date", date).put("note", note).put("lines", arr).put("submit", submit))
        lastCashBills = r.optJSONArray("cashBills")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).str("invoiceNo") } }.orEmpty()
        lastCashNote = r.str("cashBillNote")
        return r.str("no")
    }
    /** The CASH BILLs the last submitted arrival made (lines with no buyer and a Payment chosen), and the server's note when one could not be made. */
    var lastCashBills: List<String> = emptyList(); var lastCashNote: String = ""

    /** Selling from load stock: whether it is on, and the load lines with something left (arrival: an arrival being edited, whose own lines count as left again). */
    suspend fun loadStock(arrival: String = ""): Pair<Boolean, List<LoadStockLine>> {
        val r = call("/veg/load-stock" + if (arrival.isNotBlank()) "?arrival=" + URLEncoder.encode(arrival, "UTF-8") else "")
        // the full line, its quality (grade) too: Arrival entry tells the GOOD and MUDAKKU lots apart by it (it was left out, so every lot showed GOOD)
        return r.optBoolean("on") to r.getJSONArray("rows").map { loadStockOf(it) }
    }
    /** Customers who stopped buying, and whether credit billing to them is stopped. */
    suspend fun stoppedBuyers(): Pair<Boolean, List<StoppedBuyer>> {
        val r = call("/veg/stopped-customers")
        return r.optBoolean("stopOn") to (r.optJSONArray("customers") ?: JSONArray()).map { StoppedBuyer(it.str("customerId"), it.str("customer"), it.optInt("daysSinceBill"), it.optLong("duePaise")) }
    }

    private fun arrivalLines(lines: List<ArrivalRow>): JSONArray {
        val arr = JSONArray()
        lines.forEach { arr.put(JSONObject().put("itemId", it.item!!.id).put("perBox", "0").put("qty", it.qty).put("rate", it.rate).put("customerId", it.buyer?.id ?: "")
            .put("cashPayMode", if (it.buyer == null) it.cashPayMode else "").put("trays", it.trays).put("bags", it.bags).put("traysIssued", it.traysIssued)
            .put("returns", it.returns).put("quality", it.quality).put("rejected", it.rejected).put("remarks", it.remarks)
            .apply { if (it.lineId.isNotBlank()) put("lineId", it.lineId); it.load?.let { l -> put("loadId", l.loadId).put("loadLineId", l.lineId).put("loadUnit", it.loadUnit) } }) }
        return arr
    }

    // ---- editing a saved arrival: a draft is changed by whoever entered it; a submitted / approved one is corrected by an approver (with a reason), or the counter asks for it
    suspend fun arrivalEntry(id: String): EditArrival {
        val a = call("/veg/arrival-entries/$id").let { it.optJSONObject("entry") ?: it.optJSONObject("arrival") ?: it }
        val ls = a.optJSONArray("lines") ?: JSONArray()
        return EditArrival(a.str("id"), a.str("no"), a.str("date"), if (a.str("status") == "cancelled") "cancelled" else a.str("entryStatus").ifBlank { a.str("status") }, a.str("vendorId"), a.str("note"),
            (0 until ls.length()).map { ls.getJSONObject(it) }.map { EditArrivalLine(it.str("lineId"), it.str("itemId"), it.optLong("qtyMilli"), it.optLong("ratePaise"), it.str("customerId"), it.optInt("trays"), it.optInt("returnsCount"), it.str("quality"), it.optLong("rejectedMilli"), it.str("remarks"),
                it.optInt("bags"), it.optInt("traysIssued"), it.str("cashPayMode"), it.str("loadId"), it.str("loadLineId"), it.str("loadUnit")) })
    }
    /** An arrival as the web's arrival page reads it, for its approval buttons (status, the counter's request, billed lines, history). */
    suspend fun arrivalInfo(id: String): ArrivalInfo {
        val a = call("/veg/arrival-entries/$id").let { it.optJSONObject("entry") ?: it.optJSONObject("arrival") ?: it }
        val ls = a.optJSONArray("lines") ?: JSONArray(); val lines = (0 until ls.length()).map { ls.getJSONObject(it) }
        val cr = a.optJSONObject("correctionRequest")
        val hs = a.optJSONArray("history") ?: JSONArray()
        return ArrivalInfo(a.str("id"), a.str("no"), a.str("date"), a.str("status"), a.str("entryStatus"), a.str("vendorId"), a.optJSONObject("vendor")?.str("name") ?: a.str("vendor"),
            a.str("createdBy"), a.str("cancelReason"), a.str("cancelledBy"),
            if (cr != null && cr.str("status") == "open") Triple(cr.str("by"), cr.str("at"), cr.str("reason")) else null,
            lines.map { ArrivalInfoLine(it.str("lineId"), it.str("itemName"), it.optLong("ratePaise"), it.str("billStatus"), it.str("paidPattiId"), it.str("pattiNo"), it.optInt("trays")) },
            (0 until hs.length()).map { hs.getJSONObject(it) }.map { h -> LoadHistory(h.str("kind"), h.str("by"), h.str("at"), h.str("reason"),
                (h.optJSONArray("changes") ?: JSONArray()).let { c -> (0 until c.length()).map { c.optString(it) } }) })
    }
    /** Every submitted arrival line of the dates (the web's Check & approve by customer). */
    suspend fun submittedLines(from: String, to: String): List<CheckLine> = call("/veg/arrival-entries?status=submitted&from=$from&to=$to").getJSONArray("rows").map {
        CheckLine(it.str("id"), it.str("lineId"), it.str("no"), it.str("vendor"), it.str("itemName"), it.optLong("qtyMilli"), it.optLong("ratePaise"), it.optLong("valuePaise"), it.str("quality"),
            it.str("customerId"), it.str("buyer"), it.str("shopNo"), it.optBoolean("checked"), it.str("checkedBy"))
    }
    /** Mark checked (with the kg and price of each line) or take the check off; returns (approved arrival nos, waiting "no (problem)"). */
    suspend fun checkCustomer(customerId: String, uncheck: Boolean, lines: List<Triple<CheckLine, String, String>>): Pair<List<String>, List<String>> {
        val arr = JSONArray(); lines.forEach { (l, qty, rate) -> arr.put(JSONObject().put("id", l.id).put("lineId", l.lineId).apply { if (!uncheck) { put("qty", qty); put("rate", rate) } }) }
        val r = call("/veg/arrival-entries/check-customer", "POST", JSONObject().put("customerId", customerId).put("uncheck", uncheck).put("lines", arr))
        val ap = r.optJSONArray("approved") ?: JSONArray(); val wt = r.optJSONArray("waiting") ?: JSONArray()
        return (0 until ap.length()).map { ap.optString(it) } to (0 until wt.length()).map { wt.optJSONObject(it)?.let { w -> w.str("no") + if (w.str("problem").isNotBlank()) " (${w.str("problem")})" else "" } ?: wt.optString(it) }
    }
    /** An arrival's approval step (approve, prices, unapprove, request-correction, dismiss-request, restore) with its body. */
    suspend fun arrivalStep(id: String, step: String, body: JSONObject = JSONObject()) { call("/veg/arrival-entries/$id/$step", "POST", body) }
    /** The kg and price typed on each line, as the web sends them to Approve / Save kg & prices: { lineId: { rate, qty } }. */
    fun pricesBody(prices: Map<String, Pair<String, String>>): JSONObject = JSONObject().put("prices", JSONObject().apply { prices.forEach { (k, v) -> put(k, JSONObject().put("rate", v.first).put("qty", v.second)) } })
    suspend fun updateArrival(id: String, farmerId: String, date: String, note: String, lines: List<ArrivalRow>, submit: Boolean): String {
        var r = call("/veg/arrival-entries/$id", "PUT", JSONObject().put("vendorId", farmerId).put("date", date).put("note", note).put("lines", arrivalLines(lines)))
        if (submit) r = call("/veg/arrival-entries/$id/submit", "POST", JSONObject())
        return (r.optJSONObject("entry") ?: r).str("no")
    }
    /** An approver corrects any arrival (billed too); whoever entered a submitted arrival corrects it the same day. The reason is optional; the date may change. */
    suspend fun correctArrival(id: String, farmerId: String, date: String, note: String, lines: List<ArrivalRow>, reason: String): String {
        val r = call("/veg/arrival-entries/$id/correct", "POST", JSONObject().put("vendorId", farmerId).put("date", date).put("note", note).put("lines", arrivalLines(lines)).put("reason", reason))
        return (r.optJSONObject("entry") ?: r).str("no")
    }
    suspend fun askArrivalCorrection(id: String, reason: String) { call("/veg/arrival-entries/$id/request-correction", "POST", JSONObject().put("reason", reason)) }

    // ---- editing a saved bill: its lines and less amount change in place and it keeps its number (customer and money received stay)
    /** A Retail or Order bill as its form shows it, to change it (the server's GET /veg/retail-bills/:id/lines; it answers for both kinds). */
    suspend fun billForEdit(id: String): EditBill {
        val r = try { call("/veg/retail-bills/$id/lines") } catch (e: ApiError) {
            if (e.status == 404 && !e.message.orEmpty().contains("No such bill")) throw ApiError("The server is not updated for editing bills yet. Ask the admin to update it.", 404) else throw e
        }
        val i = r.optJSONObject("invoice") ?: JSONObject(); val ls = r.optJSONArray("lines") ?: JSONArray()
        val pays = i.optJSONArray("payments") ?: JSONArray()
        val mode = (0 until pays.length()).map { pays.getJSONObject(it) }.firstOrNull { it.str("status") == "posted" }?.str("mode").orEmpty().ifBlank { "cash" }
        val names = (i.optJSONArray("lines") ?: JSONArray()).let { a -> (0 until a.length()).map { a.getJSONObject(it) }.associate { it.str("itemId") to it.str("itemName") } }
        return EditBill(i.str("id").ifBlank { id }, i.str("invoiceNo"), i.str("date"), i.str("note") == "Retail bill", i.optJSONObject("customer")?.str("id").orEmpty().ifBlank { i.str("customerId") },
            r.optLong("lessPaise"), i.optLong("paidPaise"), i.optLong("totalPaise"), mode,
            (0 until ls.length()).map { ls.getJSONObject(it) }.map {
                EditLine(it.str("itemId"), names[it.str("itemId")].orEmpty(), it.str("vendorId"), it.str("arrivalId"), it.str("lineId"), it.optLong("qtyMilli"), it.optLong("ratePaise"), it.optInt("boxes"), if (it.str("source") == "load") "load" else "",
                    it.str("unit"), it.optInt("bags"), it.optBoolean("byBox"), it.optBoolean("kgPriced"))
            }, r.optInt("traysIssued"), r.optInt("traysReturned"), i.optJSONObject("customer")?.str("name").orEmpty())
    }
    /** Saves the changed lines and less amount of a Retail bill: it keeps its number (customer and money received stay as they are). */
    suspend fun editRetailBill(id: String, lines: List<BillRow>, lessPaise: Long, reason: String, traysIssued: String = "", traysReturned: String = ""): Receipt =
        receiptOf(call("/veg/retail-bills/$id", "PUT", JSONObject().put("lines", retailLines(lines)).put("less", if (lessPaise > 0) rateField(lessPaise) else "").put("reason", reason)
            .put("traysIssued", traysIssued.trim()).put("traysReturned", traysReturned.trim())))
    /** Saves the changed lines and less amount of an Order bill: it keeps its number. */
    suspend fun editOrderBill(id: String, lines: List<OrderRow>, lessPaise: Long, reason: String): Receipt {
        val arr = JSONArray(); lines.forEach { arr.put(JSONObject().put("itemId", it.item!!.id).put("qty", it.qty).put("rate", it.rate)) }
        return receiptOf(call("/veg/order-bills/$id", "PUT", JSONObject().put("lines", arr).put("less", if (lessPaise > 0) rateField(lessPaise) else "").put("reason", reason)))
    }
    suspend fun cancelBill(id: String, reason: String) { call("/veg/invoices/$id/cancel", "POST", JSONObject().put("reason", reason)) }

    /** + Add Farmer / + Add Customer from the arrival entry (kind: supplier | customer). */
    suspend fun addParty(kind: String, name: String, code: String, phone: String, place: String): Party {
        val r = call("/veg/parties", "POST", JSONObject().put("kind", kind).put("name", name).put("shopNo", code).put("phone", phone).put("place", place))
        val p = r.optJSONObject("party") ?: r
        return Party(p.str("id"), p.str("name"), p.str("shopNo"), p.str("place"), p.str("phone"), if (kind == "customer") 0L else null, farmer = kind != "customer")
    }

    /** Order bill: a customer's order (vegetable, kg, rate); no arrival, farmer or stock. NOTE: web app: POST /veg/order-bills, also open to the vegdesk permission. */
    suspend fun orderBill(customerId: String, date: String, lines: List<OrderRow>, lessPaise: Long, paidPaise: Long, mode: String, requestId: String): Receipt {
        val arr = JSONArray()
        lines.forEach { arr.put(JSONObject().put("itemId", it.item!!.id).put("qty", it.qty).put("rate", it.rate)) }
        val body = JSONObject().put("customerId", customerId).put("date", date).put("lines", arr)
            .put("less", if (lessPaise > 0) rateField(lessPaise) else "").put("paid", if (paidPaise > 0) rateField(paidPaise) else "")
            .put("mode", mode).put("requestId", requestId)
        return receiptOf(call("/veg/order-bills", "POST", body))
    }

    /** Money received from a customer. Returns the receipt number. */
    suspend fun receivePayment(customerId: String, date: String, amountPaise: Long, mode: String, reference: String, requestId: String, note: String = ""): String {
        val r = call("/veg/payments", "POST", JSONObject().put("kind", "in").put("partyId", customerId).put("date", date)
            .put("amount", rateField(amountPaise)).put("mode", mode).put("reference", reference).put("note", note).put("requestId", requestId))
        return r.str("no")
    }

    // ---- collection, as on the web's Payments page
    private fun JSONObject.paise(k: String) = optLong(k)

    /** What a customer owes: the past balance and each unpaid invoice (the web's "Receive invoice-wise"). */
    suspend fun collectPlan(customerId: String): CollectPlan {
        val r = call("/veg/collect-plan?customerId=" + URLEncoder.encode(customerId, "UTF-8"))
        val inv = r.optJSONArray("invoices") ?: JSONArray()
        return CollectPlan(r.optJSONObject("customer")?.str("name").orEmpty(), r.paise("totalDuePaise"), r.paise("pastPaise"),
            (0 until inv.length()).map { inv.getJSONObject(it) }.map { PlanInvoice(it.str("id"), it.str("invoiceNo").ifBlank { it.str("no") }, it.str("date"), it.paise("totalPaise").takeIf { v -> v > 0 } ?: it.paise("amountPaise"), it.paise("balancePaise"),
                (it.optJSONArray("lines") ?: JSONArray()).map { l -> PlanLine(l.str("lineId"), l.str("itemName"), l.optLong("qtyMilli"), l.optLong("ratePaise")) }) })
    }

    /** Money received spread over the past balance and invoices: amounts are rupee texts, as the web sends them. */
    /** less: invoice id → (line id, ₹ per kg) of the vegetable-wise less. */
    suspend fun collect(partyId: String, date: String, mode: String, reference: String, note: String, requestId: String, past: String, invoices: List<Pair<String, String>>, less: Map<String, List<Pair<String, String>>> = emptyMap()): CollectResult {
        val arr = JSONArray(); invoices.forEach { arr.put(JSONObject().put("invoiceId", it.first).put("amount", it.second).put("less", JSONArray().also { a -> less[it.first].orEmpty().forEach { (lid, pk) -> a.put(JSONObject().put("lineId", lid).put("perKg", pk)) } })) }
        val r = call("/veg/payments/collect", "POST", JSONObject().put("partyId", partyId).put("mode", mode).put("date", date).put("reference", reference).put("note", note)
            .put("requestId", requestId).put("past", past).put("invoices", arr))
        val pays = r.optJSONArray("payments") ?: JSONArray(); val left = r.optJSONObject("left") ?: JSONObject()
        return CollectResult(r.paise("totalPaise"), (0 until pays.length()).map { pays.getJSONObject(it).str("no") }, left.paise("invoicesPaise"), left.paise("pastPaise"), left.paise("carriedPaise"), r.paise("lessPaise"))
    }

    /** The day collection: what each customer paid on a day, and any deduction (no money). */
    suspend fun dayCollection(date: String, mode: String, reference: String, requestId: String, rows: List<Triple<String, String, String>>): Pair<Long, Long> {
        val arr = JSONArray(); rows.forEach { arr.put(JSONObject().put("partyId", it.first).put("amount", it.second).put("deduction", it.third)) }
        val r = call("/veg/payments/day-collection", "POST", JSONObject().put("date", date).put("mode", mode).put("reference", reference).put("requestId", requestId).put("rows", arr))
        return r.paise("totalPaise") to r.paise("deductionPaise")
    }

    /** Money received with a deduction, as the web's Receive money saves it: one day-collection row. Returns the receipt number of the money ("" when only a deduction). */
    suspend fun receiveWithDeduction(customerId: String, date: String, amountPaise: Long, deductionPaise: Long, mode: String, reference: String, note: String, requestId: String): String {
        val row = JSONObject().put("partyId", customerId).put("amount", if (amountPaise > 0) rateField(amountPaise) else "").put("deduction", rateField(deductionPaise))
        val r = call("/veg/payments/day-collection", "POST", JSONObject().put("date", date).put("mode", mode).put("reference", reference).put("note", note.ifBlank { "Receipt" })
            .put("requestId", requestId).put("rows", JSONArray().put(row)))
        val pays = r.optJSONArray("payments") ?: JSONArray()
        return (0 until pays.length()).map { pays.getJSONObject(it) }.firstOrNull { it.str("mode") != "deduction" }?.str("no").orEmpty()
    }

    /** What each customer paid (money, not deductions) on a day. */
    suspend fun paidOn(date: String): Map<String, Long> {
        val arr = call("/veg/payments?from=$date&to=$date&kind=in").getJSONArray("payments")
        return (0 until arr.length()).map { arr.getJSONObject(it) }.filter { it.str("status") != "reversed" && it.str("mode") != "deduction" }
            .groupBy { it.str("partyId") }.mapValues { e -> e.value.sumOf { it.paise("amountPaise") } }
    }

    /** One customer's account on a day: opening balance, bills, returns, earlier collections, today's collection and deduction, and what is pending. */
    suspend fun accountOn(customerId: String, date: String): AccountSummary {
        val r = call("/veg/collect-summary?customerId=" + URLEncoder.encode(customerId, "UTF-8") + "&date=$date")
        fun list(k: String) = r.optJSONArray(k)?.let { a -> (0 until a.length()).map { a.getJSONObject(it) } }.orEmpty()
        val c = r.optJSONObject("customer") ?: JSONObject(); val t = r.optJSONObject("today") ?: JSONObject()
        return AccountSummary(c.str("name"), c.str("shopNo"), r.str("date").ifBlank { date }, r.paise("openingPaise"),
            list("invoices").map { AccountLine(it.str("date"), listOf(it.str("no"), it.str("items")).filter { s -> s.isNotBlank() }.joinToString(" · "), it.paise("amountPaise")) },
            list("returns").map { AccountLine(it.str("date"), "Goods returned " + it.str("no"), -it.paise("amountPaise")) },
            list("collectedByDay").map { AccountLine(it.str("date"), if (it.paise("deductionPaise") > 0) "Collected ${rupees(it.paise("receivedPaise"))} + deduction ${rupees(it.paise("deductionPaise"))}" else "Collected", -(it.paise("receivedPaise") + it.paise("deductionPaise"))) },
            r.paise("outstandingPaise"), t.paise("receivedPaise"), t.paise("deductionPaise"), r.paise("pendingPaise"))
    }

    /** Trays: type is to_customer (issue) or from_customer (return). */
    suspend fun tray(type: String, partyId: String, qty: Int, date: String, note: String) {
        call("/veg/trays", "POST", JSONObject().put("type", type).put("partyId", partyId).put("qty", qty).put("date", date).put("note", note))
    }

    /** The web's Trays page (GET /veg/trays): the counts, who holds trays, the ledger of the dates and the movement types. */
    suspend fun trayPage(from: String, to: String): TrayPage {
        val x = call("/veg/trays?from=$from&to=$to")
        return TrayPage(x.optInt("physical"), x.optInt("withCustomers"), x.optInt("ownedByVendors"), x.optInt("lost"),
            x.getJSONArray("balances").map { TrayBalance(it.str("partyId"), it.str("name"), it.str("kind"), it.str("shopNo"), it.optInt("trays")) },
            x.getJSONArray("ledger").map { TrayEntry(it.str("id"), it.str("date"), it.str("type"), it.str("label"), it.str("party"), it.optInt("qty"), it.optJSONObject("ref")?.str("no").orEmpty(), it.str("note"), it.str("by"), it.str("status")) },
            x.getJSONArray("types").map { it.str("type") to it.str("label") })
    }
    /** One tray movement of any type; a transfer between two customers takes toPartyId. */
    suspend fun trayMove(type: String, partyId: String, toPartyId: String, qty: String, date: String, note: String) {
        call("/veg/trays", "POST", JSONObject().put("type", type).put("partyId", partyId).put("toPartyId", toPartyId).put("qty", qty).put("date", date).put("note", note))
    }
    suspend fun reverseTray(id: String, reason: String) { call("/veg/trays/$id/reverse", "POST", JSONObject().put("reason", reason)) }
    /** The office's tray count set to what was counted (the difference is one correction). */
    suspend fun officeTrayCount(count: String, date: String, note: String) { call("/veg/trays/office-count", "POST", JSONObject().put("count", count).put("date", date).put("note", note)) }
    /** Customers or farmers with the trays each holds now (for Opening trays). */
    suspend fun partiesWithTrays(kind: String): List<TrayParty> = call("/veg/parties?kind=$kind").getJSONArray("parties").map { TrayParty(it.str("id"), it.str("shopNo"), it.str("name"), it.str("place"), it.optInt("trays")) }
    /** Each one's opening trays now. */
    suspend fun trayOpenings(kind: String): Map<String, Int> = call("/veg/trays/openings?kind=$kind").optJSONObject("openings")?.let { o -> o.keys().asSequence().associateWith { o.optInt(it) } }.orEmpty()
    /** Many opening trays at once, with one reason; returns "name from → to" of each saved. */
    suspend fun openingTraysBulk(kind: String, date: String, reason: String, rows: Map<String, String>): List<String> {
        val r = call("/veg/trays/opening-bulk", "POST", JSONObject().put("kind", kind).put("date", date).put("reason", reason).put("rows", JSONArray().apply { rows.forEach { (k, v) -> put(JSONObject().put("partyId", k).put("trays", v)) } }))
        return (r.optJSONArray("rows") ?: JSONArray()).map { "${it.str("name")} ${it.opt("from")} → ${it.opt("to")}" }
    }
    /** Trays each customer holds right now. */
    suspend fun trayBalances(): Map<String, Int> = call("/veg/trays").getJSONArray("balances").let { a ->
        (0 until a.length()).map { a.getJSONObject(it) }.associate { it.str("partyId") to it.optInt("trays") }
    }

    /** The day's bills (Retail, Order and the rest), newest first, for the Today's bills list. */
    suspend fun billsOn(date: String): List<BillSummary> = call("/veg/invoices?from=$date&to=$date").getJSONArray("invoices").map {
        BillSummary(it.str("id"), it.str("invoiceNo"), it.str("time"), it.str("customer"), it.str("shopNo"), it.optLong("totalPaise"), it.optLong("paidPaise"), it.optLong("balancePaise"), it.str("status"), it.str("by"))
    }

    /** Every bill of the dates (any day, up to a year), newest first. The collector login gets only the bills it made (the server filters). */
    suspend fun billsBetween(from: String, to: String, q: String = ""): List<BillSummary> =
        call("/veg/invoices?from=$from&to=$to" + if (q.isNotBlank()) "&q=" + URLEncoder.encode(q.trim(), "UTF-8") else "").getJSONArray("invoices").map {
            BillSummary(it.str("id"), it.str("invoiceNo"), it.str("time"), it.str("customer"), it.str("shopNo"), it.optLong("totalPaise"), it.optLong("paidPaise"), it.optLong("balancePaise"), it.str("status"), it.str("by"),
                date = it.str("date"), items = it.str("items"), qtyMilli = it.optLong("qtyMilli"), customerId = it.str("customerId").ifBlank { it.optJSONObject("customer")?.str("id").orEmpty() })
        }

    /** Which kind of bill it is, from its note: retail, order, arrival (billed from arrivals) or other (credit bill, sales entry); mixed: merged from bills of different kinds. */
    suspend fun billKind(id: String): String {
        val i = call("/veg/invoices/$id"); val note = i.str("note")
        if (i.optBoolean("mergedMixed")) return "mixed"
        return when { note == "Retail bill" -> "retail"; note == "Order bill" -> "order"; note.startsWith("Arrival") || note.startsWith("CASH BILL lines") -> "arrival"; else -> "other" }
    }

    /** One saved bill again, to print a copy. */
    suspend fun invoice(id: String): Receipt = receiptOf(call("/veg/invoices/$id"))

    // ---------------------------------------------------------------- edit and delete (bills and arrivals), as on the web
    /** Who is signed in and whether they approve (the Vegetable Admin / Super Admin): an approver deletes and changes at once; anyone else asks. */
    /** Any server call, for the native pages that read the web's own data as it comes (reports, statements, lists). */
    suspend fun get(path: String): JSONObject = call(path)
    suspend fun send(path: String, method: String, body: JSONObject?): JSONObject = call(path, method, body)
    suspend fun rights(): Rights {
        val u = call("/auth/me").getJSONObject("user")
        val perms = u.optJSONArray("permissions")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        val a = u.optJSONObject("access")
        val access = if (a == null) Access() else Access(a.optBoolean("open", true), a.optJSONArray("homeAreas")?.let { h -> (0 until h.length()).map { h.optString(it) } }.orEmpty(),
            a.optJSONArray("days")?.let { h -> (0 until h.length()).map { h.optInt(it) } }.orEmpty(), a.str("start"), a.str("end"), a.str("tz"))
        return Rights(u.str("username"), u.str("name"), u.str("roleName"), u.optBoolean("isAdmin") || "vegapprove" in perms, perms, u.optBoolean("isAdmin"), access)
    }
    /** Asks to edit or delete a bill (kind "invoice") or an arrival. Returns the request's status: "done" when the server deleted it at once
     *  (your own, on its own day), otherwise "open" (waiting for the admin). */
    suspend fun changeRequest(kind: String, id: String, action: String, reason: String): String =
        call("/veg/change-requests", "POST", JSONObject().put("kind", kind).put("targetId", id).put("action", action).put("reason", reason)).str("status")
    /** This user's requests (an approver: everyone's), newest first. */
    suspend fun changeRequests(): List<ChangeReq> = call("/veg/change-requests").getJSONArray("rows").map {
        ChangeReq(it.str("id"), it.str("kind"), it.str("targetId"), it.str("targetNo"), it.str("action"), it.str("status"), it.str("reason"), it.str("answer"), it.str("by"), it.str("at"))
    }
    /** What deleting it takes with it (an approver): bills and Pattis, as lines to show before confirming. */
    suspend fun deletePlan(kind: String, id: String): List<String> {
        val r = call("/veg/delete-plan?kind=$kind&id=" + URLEncoder.encode(id, "UTF-8"))
        val out = mutableListOf<String>()
        r.optJSONArray("invoices")?.map { it }?.forEach { i -> if (kind != "invoice") out += "Bill ${i.str("invoiceNo")} · ${rupeesSign(i.optLong("totalPaise"))}" + if (i.optLong("receivedPaise") > 0) " (received ${rupeesSign(i.optLong("receivedPaise"))} is taken back)" else ""
            else if (i.optLong("receivedPaise") > 0) out += "Money received on it: ${rupeesSign(i.optLong("receivedPaise"))} (taken back)" }
        r.optJSONArray("pattis")?.map { it }?.forEach { p -> out += "Patti ${p.str("pattiNo")}" + if (p.optLong("paidPaise") > 0) " (payments of ${rupeesSign(p.optLong("paidPaise"))} reversed)" else "" }
        return out
    }
    /** Deletes it at once with what was made from it (an approver). */
    suspend fun deleteNow(kind: String, id: String, reason: String) { call("/veg/delete", "POST", JSONObject().put("kind", kind).put("id", id).put("reason", reason)) }

    /** Every load line with something left (all = true: every line) of the load invoices, any dates (from / to blank: the latest loads). */
    suspend fun loadStockList(from: String = "", to: String = "", all: Boolean = false): List<LoadStockLine> {
        val qs = listOfNotNull(if (from.isNotBlank()) "from=$from" else null, if (to.isNotBlank()) "to=$to" else null, if (all) "all=1" else null).joinToString("&")
        return call("/veg/load-stock" + if (qs.isNotEmpty()) "?$qs" else "").getJSONArray("rows").map { loadStockOf(it) }
    }
    private fun loadStockOf(it: JSONObject) = LoadStockLine(it.str("loadId"), it.str("lineId"), it.str("no"), it.str("loadNo"), it.str("date"), it.str("vendorId"), it.str("farmer"), it.str("farmerCode"), it.str("itemId"),
        it.optInt("boxes"), it.optInt("leftBoxes"), it.optInt("bags"), it.optInt("leftBags"), it.optLong("kgMilli"), if (it.isNull("leftMilli") || !it.has("leftMilli")) null else it.optLong("leftMilli"),
        it.optLong("looseMilli"), it.optLong("leftLooseMilli"), it.str("unit"), it.optBoolean("hasLeft"), it.optBoolean("old"), it.optInt("ageDays"),
        itemName = it.str("itemName"), grade = it.str("grade"), soldBoxes = it.optInt("soldBoxes"), soldBags = it.optInt("soldBags"), soldMilli = it.optLong("soldMilli"), soldLooseMilli = it.optLong("soldLooseMilli"),
        wastedBoxes = it.optInt("wastedBoxes"), wastedBags = it.optInt("wastedBags"), closingBoxes = it.optInt("closingBoxes"), closingBags = it.optInt("closingBags"), due = it.optBoolean("due"),
        wastedMilli = it.optLong("wastedMilli"), wastedLooseMilli = it.optLong("wastedLooseMilli"), wastedPackMilli = it.optLong("wastedPackMilli"), openedBoxes = it.optInt("openedBoxes"), openedBags = it.optInt("openedBags"),
        closingNowMilli = it.optLong("closingNowMilli"), closingDate = it.str("closingDate"), paid = it.optBoolean("paid"))

    /** The Load stock page as the web: the lines, and how many are kept too long (due) or of earlier days. */
    suspend fun loadStockPage(from: String = "", to: String = "", all: Boolean = false): LoadStockData {
        val qs = listOfNotNull(if (from.isNotBlank()) "from=$from" else null, if (to.isNotBlank()) "to=$to" else null, if (all) "all=1" else null).joinToString("&")
        val x = call("/veg/load-stock" + if (qs.isNotEmpty()) "?$qs" else ""); val t = x.optJSONObject("totals") ?: JSONObject()
        return LoadStockData(x.getJSONArray("rows").map { loadStockOf(it) }, t.optInt("dueLines"), t.optInt("oldLines"), x.optInt("wastageDays", 3))
    }
    /** Open bag / Open box: n bags (boxes) of a load line weighed now; their kg becomes loose kg of that line, sold by the kg. */
    suspend fun openPack(loadId: String, lineId: String, box: Boolean, n: String, kg: String) {
        call("/veg/load-invoices/$loadId/lines/$lineId/${if (box) "open-box" else "open-bag"}", "POST", JSONObject().put(if (box) "boxes" else "bags", n).put("kg", kg))
    }
    /** Edit open bag / Edit open box: the bags (boxes) opened in all and their weight in all set again, with a reason; 0 and 0 undoes the opening. */
    suspend fun editOpened(loadId: String, lineId: String, box: Boolean, count: String, kg: String, reason: String) {
        call("/veg/load-invoices/$loadId/lines/$lineId/opened", "PUT", JSONObject().put("unit", if (box) "box" else "bag").put("count", count).put("kg", kg).put("reason", reason))
    }
    /** Closing stock (closing = true: kept to sell tomorrow) or Wastage (written off, with a note): kg is the total kg of the boxes and bags left of each line (blank: none). Returns how many lines. */
    suspend fun windUp(lines: List<Pair<LoadStockLine, String>>, closing: Boolean, note: String = ""): Int {
        val arr = JSONArray(); lines.forEach { (l, kg) -> arr.put(JSONObject().put("loadId", l.loadId).put("lineId", l.lineId).apply { if (l.packsLeft && kg.isNotBlank()) put("kg", kg.trim()) }) }
        val x = if (closing) call("/veg/load-stock/closing", "POST", JSONObject().put("lines", arr)) else call("/veg/load-stock/wastage", "POST", JSONObject().put("lines", arr).put("note", note.trim()))
        return (x.optJSONArray(if (closing) "saved" else "moved")?.length()) ?: lines.size
    }
    /** The vehicle rent of a load: whole load (rent) or each vegetable (lineRents: lineId → rupees). */
    suspend fun setLoadRent(id: String, rent: String?, lineRents: Map<String, String>?) {
        val body = if (lineRents != null) JSONObject().put("lines", JSONArray().apply { lineRents.forEach { (k, v) -> put(JSONObject().put("lineId", k).put("rent", v.ifBlank { "0" })) } }) else JSONObject().put("rent", rent ?: "")
        call("/veg/load-invoices/$id/rent", "POST", body)
    }

    /** The Vyapari daily status (GET /veg/reports/vyaparidaily): each customer's opening, sales, collection, less and balance over the dates. */
    suspend fun vyapariDaily(from: String, to: String): List<VyapariRow> = call("/veg/reports/vyaparidaily?from=$from&to=$to").optJSONArray("rows")?.map {
        VyapariRow(it.str("customerId"), it.str("vyapari"), it.str("phone"), it.optLong("openingPaise"), it.optLong("salesPaise"), it.optLong("collectionPaise"), it.optLong("lessPaise"), it.optLong("balancePaise"))
    }.orEmpty()

    /** Who is signed in (for "my report"). */
    suspend fun me(): Pair<String, String> { val u = call("/auth/me").getJSONObject("user"); return u.str("username") to u.str("name") }

    /** The day's arrival lines as the register shows them (the report keeps the ones this user entered). */
    /** How often each vegetable came in and was sold between two dates: arrival lines plus bill lines, by vegetable id. */
    suspend fun vegetableUse(from: String, to: String, items: List<Item>): Map<String, Int> {
        val n = HashMap<String, Int>()
        try { call("/veg/arrival-entries?from=$from&to=$to").getJSONArray("rows").map { it.str("itemId") }.filter { it.isNotBlank() }.forEach { n[it] = (n[it] ?: 0) + 1 } } catch (_: Exception) {}
        try {
            // a bill's vegetables come as "BEANS · Ooty 12.5, CARROT 4": the name before the kg, matched to the vegetable's English name
            val byName = items.associateBy { it.english.lowercase() }
            call("/veg/invoices?from=$from&to=$to").getJSONArray("invoices").map { it }.filter { it.str("status") == "posted" }.forEach { inv ->
                inv.str("items").split(", ").map { it.trim().substringBeforeLast(' ').lowercase() }.mapNotNull { byName[it]?.id }.forEach { n[it] = (n[it] ?: 0) + 1 }
            }
        } catch (_: Exception) {}
        return n
    }

    /** Who sent a load of each vegetable between two dates (posted load invoices): vegetable id -> farmer ids, the latest load first. */
    suspend fun loadFarmers(from: String, to: String): Map<String, List<String>> {
        val out = LinkedHashMap<String, MutableList<String>>()
        call("/veg/load-invoices?from=$from&to=$to").getJSONArray("rows").map { it }.forEach { inv ->
            val ls = inv.optJSONArray("lines") ?: JSONArray()
            for (k in 0 until ls.length()) { val l = ls.getJSONObject(k); val item = l.str("itemId"); val v = l.str("vendorId")
                if (item.isNotBlank() && v.isNotBlank()) out.getOrPut(item) { mutableListOf() }.let { if (v !in it) it.add(v) } }
        }
        return out
    }

    suspend fun arrivalsOn(date: String): List<ArrivalLine> = arrivalsBetween(date, date)

    /** Every arrival line between two dates, with its boxes received, returned and sold, and kg sold and left (the Arrival register's rows). */
    suspend fun arrivalsBetween(from: String, to: String): List<ArrivalLine> = arrivalRegister(from, to)

    /** The Arrival register's lines (GET /veg/arrival-entries), with the web's filters: status (draft, submitted, approved, billed, discarded, asked), search, boxes=1 for the Box statement. */
    suspend fun arrivalRegister(from: String, to: String, status: String = "", q: String = "", boxes: Boolean = false): List<ArrivalLine> {
        val st = if (status == "asked") "" else status
        val qs = "from=$from&to=$to&status=$st&correction=${if (status == "asked") "open" else ""}&q=" + URLEncoder.encode(q, "UTF-8") + if (boxes) "&boxes=1" else ""
        return call("/veg/arrival-entries?$qs").getJSONArray("rows").map {
            ArrivalLine(it.str("id"), it.str("no"), it.str("vendor"), it.str("itemName"), it.optLong("qtyMilli"), it.optInt("trays"), it.str("createdBy"), it.str("status"), it.str("itemId"), it.optLong("ratePaise"), it.optLong("valuePaise"), it.str("shopNo"), it.str("buyer"),
                it.optInt("returnsCount"), it.optInt("soldBoxes"), it.optLong("soldMilli"), it.optLong("leftMilli"), it.optLong("rejectedMilli"), it.str("billStatus"), it.str("date"), it.str("vendorCode"), it.str("lineId"),
                it.optInt("bags"), it.optInt("traysIssued"), it.str("customerId"), it.str("vendorId"), it.str("cashPayMode"), it.str("invoiceNo"), it.str("time"), it.str("createdAt"), it.str("correction"), it.str("quality"), it.str("paidPattiNo"))
        }
    }
    suspend fun submitArrival(id: String) { call("/veg/arrival-entries/$id/submit", "POST", JSONObject()) }
    suspend fun discardArrival(id: String, reason: String) { call("/veg/arrival-entries/$id/discard", "POST", JSONObject().put("reason", reason)) }

    // ---- load invoices: the paper of a load before the arrival
    private fun loadOf(x: JSONObject): LoadInvoice {
        val ls = x.optJSONArray("lines") ?: JSONArray()
        return LoadInvoice(x.str("id"), x.str("no"), x.str("date"), x.str("loadNo"), x.str("vehicle"), x.str("note"), x.str("status"), x.str("by").ifBlank { x.str("createdBy") },
            x.optInt("totalBoxes"), x.optInt("totalBags"), x.optLong("totalKgMilli"),
            (0 until ls.length()).map { ls.getJSONObject(it) }.map { l -> LoadLine(l.str("lineId"), l.str("vendorId"), l.str("farmer"), l.str("farmerCode"), l.str("itemId"), itemNames[l.str("itemId")] ?: l.str("itemName"), l.str("grade"),
                l.str("boxesText"), l.optInt("boxes"), l.str("bagsText"), l.optInt("bags"), l.optLong("kgMilli"), l.str("remarks"), l.str("packType"), l.str("boxSize")) }, x.str("cancelReason"), x.str("cancelledBy"),
            x.optJSONObject("rent")?.let { r -> LoadRent(r.optLong("rentPaise"), r.optLong("paidPaise"), r.optLong("duePaise"), r.optBoolean("byLine"),
                (r.optJSONArray("lines") ?: JSONArray()).map { l -> RentLine(l.str("lineId"), l.str("farmer"), l.str("farmerCode"), l.str("itemName"), l.str("grade"), l.optInt("boxes"), l.optInt("bags"), l.optLong("rentPaise")) },
                (r.optJSONArray("payments") ?: JSONArray()).map { e -> RentPay(e.str("no"), e.str("date"), e.optLong("amountPaise"), e.optBoolean("fromRetailCash"), e.str("by")) }) },
            (x.optJSONArray("history") ?: JSONArray()).map { h -> LoadHistory(h.str("kind"), h.str("by"), h.str("at"), h.str("reason"), (h.optJSONArray("changes") ?: JSONArray()).let { c -> (0 until c.length()).map { c.optString(it) } }) })
    }
    suspend fun loadInvoices(from: String, to: String, status: String = "", q: String = ""): List<LoadInvoice> =
        call("/veg/load-invoices?from=$from&to=$to&status=$status&q=" + URLEncoder.encode(q, "UTF-8")).getJSONArray("rows").map { loadOf(it) }
    suspend fun loadInvoice(id: String): LoadInvoice = loadOf(call("/veg/load-invoices/$id"))
    /** lines: farmer id, vegetable id, quality, boxes text ("11+1"), bags text, kg text, remarks, lineId (kept when editing). */
    /** rent: the vehicle rent of the whole load (null: not sent, when the rent is set for each vegetable). */
    suspend fun saveLoadInvoice(id: String?, date: String, loadNo: String, vehicle: String, note: String, reason: String, lines: List<LoadLine>, rent: String? = null): LoadInvoice {
        val arr = JSONArray(); lines.forEach { l -> arr.put(JSONObject().put("vendorId", l.vendorId).put("itemId", l.itemId).put("grade", l.grade).put("boxSize", l.boxSize).put("packType", l.packType).put("boxes", l.boxesText).put("bags", l.bagsText)
            .put("kg", if (l.kgMilli > 0) kgText(l.kgMilli) else "").put("remarks", l.remarks).apply { if (l.lineId.isNotBlank()) put("lineId", l.lineId) }) }
        val body = JSONObject().put("date", date).put("loadNo", loadNo).put("vehicle", vehicle).put("note", note).put("lines", arr)
        if (rent != null) body.put("rent", rent)
        return loadOf(if (id == null) call("/veg/load-invoices", "POST", body) else call("/veg/load-invoices/$id", "PUT", body.put("reason", reason)))
    }
    suspend fun cancelLoadInvoice(id: String, reason: String) { call("/veg/load-invoices/$id/cancel", "POST", JSONObject().put("reason", reason)) }

    /** + Add vegetable (the Field Collector too): name, variety, Tamil name and code. */
    suspend fun addItem(name: String, variety: String, localName: String, code: String): Item {
        val x = call("/veg/items", "POST", JSONObject().put("name", name).put("variety", variety).put("localName", localName).put("code", code)).let { it.optJSONObject("item") ?: it }
        return Item(x.str("id"), x.str("code"), x.str("name"), x.str("variety"), x.str("localName"), x.str("category"))
    }

    /** Every receipt of a day as the Payment report lists them (money and deductions, CASH BILL and collections). */
    suspend fun receiptsOn(date: String): List<PayRow> = call("/veg/payments?from=$date&to=$date&kind=in").getJSONArray("payments").map {
        PayRow(it.str("id"), it.str("no"), it.str("party"), it.str("partyId"), it.str("mode"), it.optLong("amountPaise"), it.str("by"), it.str("status"), it.str("source"),
            it.str("invoiceNo"), it.str("invoiceId"), it.str("date"), it.str("createdAt"), it.str("reference"), it.str("note"), (it.optJSONArray("lineIds")?.length() ?: 0) > 0)
    }
    /** Changes a receipt (money received from a customer, not against a bill), with the reason. */
    suspend fun editPayment(id: String, amount: String, date: String, mode: String, reference: String, note: String, reason: String) {
        call("/veg/payments/$id", "PUT", JSONObject().put("amount", amount).put("date", date).put("mode", mode).put("reference", reference).put("note", note).put("reason", reason))
    }
    /** A receipt reversed (deleted), with the reason. */
    suspend fun reversePayment(id: String, reason: String) { call("/veg/payments/$id/reverse", "POST", JSONObject().put("reason", reason)) }

    /** Money received from customers on a day. */
    suspend fun collectionsOn(date: String): List<CollectionRow> = call("/veg/payments?from=$date&to=$date&kind=in").getJSONArray("payments").map {
        CollectionRow(it.str("no"), it.str("party"), it.str("mode"), it.optLong("amountPaise"), it.str("by"), it.str("status"))
    }

    /** The day's tray ledger. */
    suspend fun trayLedgerOn(date: String): List<TrayRow> = call("/veg/trays?from=$date&to=$date").getJSONArray("ledger").map {
        TrayRow(it.str("label"), it.str("type"), it.str("party"), it.optInt("qty"), it.str("by"), it.str("status"))
    }

    private fun receiptOf(i: JSONObject): Receipt {
        val c = i.optJSONObject("customer"); val shop = i.optJSONObject("shop") ?: JSONObject()
        // a vegetable at one rate and unit is one printed line (the web's billPrintLines)
        val lines = i.getJSONArray("lines").map { PrintLine(itemNames[it.str("itemId")] ?: itemNamesByEnglish[it.str("itemName").lowercase()] ?: it.str("itemName"), it.str("vendor"), it.optLong("qtyMilli"), it.optLong("ratePaise"), it.optLong("netPaise"),
            it.optBoolean("byBox"), it.str("unit"), it.str("itemId"), it.optLong("lessPaise"), it.optLong("lessPerKgPaise")) }
            .groupBy { Triple(it.name, it.ratePaise, if (it.byBox) (if (it.unit == "bag") "bag" else "box") else "kg") }.values
            .map { g -> g.first().copy(qtyMilli = g.sumOf { it.qtyMilli }, netPaise = g.sumOf { it.netPaise }, farmer = g.map { it.farmer }.filter { f -> f.isNotBlank() }.distinct().joinToString(", "),
                lessPaise = g.sumOf { it.lessPaise }, lessPerKgPaise = g.firstOrNull { it.lessPerKgPaise > 0 }?.lessPerKgPaise ?: 0) }
        val posted = i.str("status") == "posted"; val lineLess = i.optLong("lineLessPaise"); val rets = if (posted) i.optLong("returnsPaise") else 0L
        val retNos = (i.optJSONArray("returns") ?: JSONArray()).map { it }.filter { it.str("status") == "posted" }.joinToString(", ") { it.str("no") }
        val total = i.optLong("totalPaise"); val less = i.optLong("discountPaise")
        val cash = if (i.has("billCashPaise")) i.optLong("billCashPaise") else i.optLong("paidPaise")
        val old = i.optLong("oldBalancePaise")
        return Receipt(i.str("invoiceNo"), i.str("date"), c?.str("name").orEmpty().ifBlank { "CASH BILL" }, c?.str("shopNo").orEmpty(), lines, less + lineLess, total, old, cash, old + total - cash - i.optLong("billDeductionPaise") - i.optLong("returnsPaise") - lineLess,
            shop.str("name"), shop.str("nameTa"), shop.str("tagline"), shop.str("address"), shop.str("phone"), shop.str("proprietor"), i.str("footer"),
            shop.str("blessing"), shop.str("taglineTa"), shop.str("shopNo"), i.optInt("trayBalance"), if (i.optInt("trays") > 0) i.optInt("trays") else i.optInt("arrivalTrays"), i.optLong("billDeductionPaise"),
            if (i.optInt("traysReturned") > 0) i.optInt("traysReturned") else i.optInt("arrivalTraysReturned"), lineLess, rets, retNos)
    }

    companion object {
        fun normalize(s: String): String {
            var t = s.trim().trimEnd('/')
            if (t.isEmpty()) return ""
            if (!t.startsWith("http://") && !t.startsWith("https://")) t = "http://$t"
            return if (t.endsWith("/api")) t else "$t/api"
        }
        fun newRequestId() = UUID.randomUUID().toString().replace("-", "").take(24)
    }
}

private fun JSONObject.str(k: String) = optString(k, "").let { if (it == "null") "" else it }
private fun <T> JSONArray.map(f: (JSONObject) -> T): List<T> = (0 until length()).map { f(getJSONObject(it)) }
