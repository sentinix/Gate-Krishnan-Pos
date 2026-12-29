package com.gatekrishnan.pos

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser

// Files the web reads in the browser, read on the tablet: an Excel sheet to upload (finance-frontend src/veg/VegMasters.jsx ExcelUploadSheet; veg.js
// itemRowsFromTable / partyRowsFromTable / openingTraysFromTable), a vegetable's picture (vegImage.js makePicture) and the shop logo (VegMasters.jsx logoOf).

/** The first sheet of an .xlsx file as rows of cell text (numbers as written in the sheet). */
object XlsxReader {
    fun read(bytes: ByteArray): List<List<String>> {
        val files = mutableMapOf<String, ByteArray>()
        java.util.zip.ZipInputStream(bytes.inputStream()).use { z -> var e = z.nextEntry; while (e != null) { if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")) files[e.name] = z.readBytes(); e = z.nextEntry } }
        val shared = mutableListOf<String>()
        files["xl/sharedStrings.xml"]?.let { b -> val p = android.util.Xml.newPullParser(); p.setInput(b.inputStream(), "UTF-8"); var cur: StringBuilder? = null; var inT = false
            while (p.next() != XmlPullParser.END_DOCUMENT) when (p.eventType) {
                XmlPullParser.START_TAG -> when (p.name) { "si" -> cur = StringBuilder(); "t" -> inT = true }
                XmlPullParser.TEXT -> if (inT) cur?.append(p.text)
                XmlPullParser.END_TAG -> when (p.name) { "t" -> inT = false; "si" -> { shared += cur.toString(); cur = null } } } }
        val sheet = files["xl/worksheets/sheet1.xml"] ?: files.entries.filter { it.key.startsWith("xl/worksheets/sheet") }.minByOrNull { it.key }?.value ?: error("This file has no sheet")
        val rows = sortedMapOf<Int, MutableMap<Int, String>>()
        val p = android.util.Xml.newPullParser(); p.setInput(sheet.inputStream(), "UTF-8")
        var rowNo = 0; var col = 0; var type = ""; var text = StringBuilder(); var inV = false
        fun colOf(ref: String): Int { var n = 0; for (ch in ref) { if (!ch.isLetter()) break; n = n * 26 + (ch.uppercaseChar() - 'A' + 1) }; return n - 1 }
        while (p.next() != XmlPullParser.END_DOCUMENT) when (p.eventType) {
            XmlPullParser.START_TAG -> when (p.name) {
                "row" -> rowNo = p.getAttributeValue(null, "r")?.toIntOrNull() ?: (rowNo + 1)
                "c" -> { col = p.getAttributeValue(null, "r")?.let { colOf(it) } ?: (col + 1); type = p.getAttributeValue(null, "t").orEmpty(); text = StringBuilder() }
                "v", "t" -> inV = true }
            XmlPullParser.TEXT -> if (inV) text.append(p.text)
            XmlPullParser.END_TAG -> when (p.name) {
                "v", "t" -> inV = false
                "c" -> { val raw = text.toString(); val v = when (type) { "s" -> raw.toIntOrNull()?.let { shared.getOrNull(it) }.orEmpty(); "b" -> if (raw == "1") "TRUE" else "FALSE"
                    "inlineStr", "str" -> raw; else -> raw.toDoubleOrNull()?.let { d -> if (d == Math.floor(d) && Math.abs(d) < 1e15) d.toLong().toString() else (Math.round(d * 100) / 100.0).toString() } ?: raw }
                    rows.getOrPut(rowNo) { mutableMapOf() }[col] = v.trim() } } }
        return rows.values.map { m -> val n = (m.keys.maxOrNull() ?: -1) + 1; (0 until n).map { m[it].orEmpty() } }
    }
}

/** What an upload is for (the web's itemUpload / partyUploadOf / traysUploadOf). */
private class UploadKind(val title: String, val note: String, val url: String, val body: JSONObject, val heads: List<Pair<String, Regex>>, val noHeads: Map<String, Int>, val need: List<String>,
                         val template: List<List<String>>, val file: String, val noun: String, val cols: List<Triple<String, String, String>>)
private fun uploadOf(k: String): UploadKind = when {
    k == "items" -> UploadKind("Upload vegetables from Excel", "An Excel sheet with the headings Code, Name, Variety, Local name in the first row (only Name is needed).", "/veg/items/import", JSONObject(),
        listOf("code" to Regex("code|குறியீடு", RegexOption.IGNORE_CASE), "name" to Regex("^(name|vegetable|item|product|பெயர்|காய்கறி)", RegexOption.IGNORE_CASE), "variety" to Regex("variety|வகை", RegexOption.IGNORE_CASE), "localName" to Regex("local|tamil|உள்ளூர்|தமிழ்", RegexOption.IGNORE_CASE)),
        mapOf("code" to 0, "name" to 1, "variety" to 2, "localName" to 3), listOf("name"), listOf(listOf("Code", "Name", "Variety", "Local name"), listOf("VEG-101", "Tomato", "Hybrid", "தக்காளி")), "vegetables-template.xlsx", "vegetables",
        listOf(Triple("code", "Code", ""), Triple("name", "Name", ""), Triple("variety", "Variety", "")))
    k.startsWith("trays:") -> { val kind = k.removePrefix("trays:"); UploadKind(if (kind == "supplier") "Upload farmers' opening trays" else "Upload customers' opening trays",
        "An Excel sheet with the headings ${if (kind == "supplier") "Code" else "Shop no"}, Name, Trays. Each row is found by its ${if (kind == "supplier") "code" else "shop number"}, or by the name when it has none. Someone who already has opening trays is skipped, so the same sheet never counts twice.",
        "/veg/trays/opening-import", JSONObject().put("kind", kind), listOf("code" to Regex("code|shop|குறியீடு|கடை", RegexOption.IGNORE_CASE), "name" to Regex("name|பெயர்", RegexOption.IGNORE_CASE), "trays" to Regex("tray|தட்டு", RegexOption.IGNORE_CASE)),
        mapOf("code" to 0, "name" to 1, "trays" to 2), listOf("trays"), listOf(listOf(if (kind == "supplier") "Code" else "Shop no", "Name", "Trays")), "${if (kind == "supplier") "farmers" else "customers"}-opening-trays.xlsx", "opening tray entries",
        listOf(Triple("code", if (kind == "supplier") "Code" else "Shop", ""), Triple("name", "Name", ""), Triple("trays", "Trays", ""))) }
    else -> { val heads = listOf("balance" to Regex("opening|balance|old bal|பாக்கி|நிலுவை", RegexOption.IGNORE_CASE), "code" to Regex("code|shop|transport|குறியீடு|கடை", RegexOption.IGNORE_CASE), "vehicles" to Regex("vehicle|lorry|வண்டி", RegexOption.IGNORE_CASE),
        "name" to Regex("name|பெயர்", RegexOption.IGNORE_CASE), "phone" to Regex("phone|mobile|cell|whats|தொலைபேசி|கைபேசி|அலைபேசி", RegexOption.IGNORE_CASE), "place" to Regex("place|area|village|town|ஊர்|பகுதி|கிராமம்", RegexOption.IGNORE_CASE),
        "address" to Regex("address|detail|note|முகவரி|விவரம்", RegexOption.IGNORE_CASE))
        val noH = mapOf("balance" to -1, "code" to 0, "vehicles" to -1, "name" to 1, "phone" to 2, "place" to 3, "address" to -1)
        when (k) {
            "transport" -> UploadKind("Upload transport companies from Excel", "An Excel sheet with the headings Transport no, Name, Phone, Place, Vehicles, Details in the first row (only Name is needed). Vehicles: separated by commas, each with its brand in brackets if you like, e.g. TN 58 AB 1234 (Tata).",
                "/veg/parties/import", JSONObject().put("kind", k), heads, noH, listOf("name"), listOf(listOf("Transport no", "Name", "Phone", "Place", "Vehicles", "Details"), listOf("T-01", "KPN Transport", "9876543210", "Madurai", "TN 58 AB 1234 (Tata), TN 59 CD 5678 (Eicher)", "Night service")),
                "transport-template.xlsx", "transport companies", listOf(Triple("code", "Transport no.", ""), Triple("name", "Name", ""), Triple("vehicles", "Vehicles", ""), Triple("address", "Details", "")))
            "supplier" -> UploadKind("Upload farmers from Excel", "An Excel sheet with the headings Code, Name, Area, Phone, Opening balance in the first row (only Name is needed). Opening balance: what we owe the farmer (₹; blank or 0 for none).",
                "/veg/parties/import", JSONObject().put("kind", k), heads, noH, listOf("name"), listOf(listOf("Code", "Name", "Area", "Phone", "Opening balance"), listOf("F-01", "Murugesan", "Melur", "9876543210", "0")), "farmers-template.xlsx", "farmers",
                listOf(Triple("code", "Code", ""), Triple("name", "Name", ""), Triple("place", "Area", ""), Triple("phone", "Phone", ""), Triple("openingBalancePaise", "Opening balance", "money")))
            else -> UploadKind("Upload customers from Excel", "An Excel sheet with the headings Shop no, Name, Place, Phone, Address, Opening balance in the first row (only Name is needed). Opening balance: what the customer owes us (₹; blank or 0 for none).",
                "/veg/parties/import", JSONObject().put("kind", "customer"), heads, noH, listOf("name"), listOf(listOf("Shop no", "Name", "Place", "Phone", "Address", "Opening balance"), listOf("A-12", "Murugan Stores", "Madurai", "9876543210", "12 Market Road", "15910")), "customers-template.xlsx", "customers",
                listOf(Triple("code", "Shop", ""), Triple("name", "Name", ""), Triple("place", "Place", ""), Triple("phone", "Phone", ""), Triple("openingBalancePaise", "Opening balance", "money")))
        } }
}

/** The web's xxxRowsFromTable: the headings in the first row matched to the fields (or no headings: the fixed order); empty rows left out. */
private fun rowsFromTable(u: UploadKind, table: List<List<String>>): Pair<JSONArray?, String> {
    if (table.isEmpty()) return null to "The sheet is empty"
    val at = linkedMapOf<String, Int>(); u.heads.forEach { (k, re) -> at[k] = table[0].indices.firstOrNull { i -> re.containsMatchIn(table[0][i]) && i !in at.values } ?: -1 }
    var body = table.drop(1)
    if (at.values.all { it < 0 }) { at.putAll(u.noHeads); body = table }
    else { if (u.url == "/veg/trays/opening-import") { if (at["trays"]!! < 0) return null to "No Trays column: the first row needs a heading called Trays"; if (at["code"]!! < 0 && at["name"]!! < 0) return null to "No Code or Name column: the first row needs a heading called Code (or Name)" }
        else if (at["name"]!! < 0) return null to "No Name column: the first row needs a heading called Name" }
    val rows = JSONArray(); body.filter { r -> r.any { it.isNotBlank() } }.forEach { r -> val o = JSONObject(); at.forEach { (k, i) -> if (k != "balance" || i >= 0) o.put(k, if (i < 0) "" else r.getOrElse(i) { "" }) }; rows.put(o) }
    return if (rows.length() > 0) rows to "" else null to if (u.noun == "vegetables") "There are no vegetables in the sheet" else "There is nobody in the sheet"
}

@Composable
fun UploadScreen(vm: PosViewModel) {
    val k = vm.uploadKind; val u = remember(k) { uploadOf(k) }; val ctx = LocalContext.current
    var rows by remember { mutableStateOf<JSONArray?>(null) }; var file by remember { mutableStateOf("") }; var check by remember { mutableStateOf<JSONObject?>(null) }; var done by remember { mutableStateOf<JSONObject?>(null) }
    var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        rows = null; check = null; done = null; err = ""
        file = ctx.contentResolver.query(uri, null, null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(c.getColumnIndexOrThrow(android.provider.OpenableColumns.DISPLAY_NAME)) else "" }.orEmpty()
        if (!file.lowercase().endsWith(".xlsx")) { err = "Choose an Excel .xlsx file. An older .xls file: open it in Excel and save it as .xlsx."; return@rememberLauncherForActivityResult }
        try { val (r, e) = rowsFromTable(u, XlsxReader.read(ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }))
            if (r == null) { err = e; return@rememberLauncherForActivityResult }
            rows = r; busy = true
            vm.viewModelScopeLaunch { try { check = vm.api.send(u.url, "POST", JSONObject(u.body.toString()).put("rows", r)) } catch (x: Exception) { err = x.message ?: "" }; busy = false }
        } catch (x: Exception) { err = x.message ?: "This file could not be read" }
    }
    val back = when (k) { "items" -> "items"; "transport" -> "m:transport"; "supplier", "trays:supplier" -> "m:supplier"; else -> "m:customer" }
    Frame(vm, tr(u.title), wide = 1300.dp) {
        OutlinedButton({ vm.error = ""; vm.screen = back }) { Text("‹ " + tr("Back")) }
        Head(tr(u.title), u.note + " Every row is checked before anything is saved: one already in the list, or repeated in the file, is skipped.")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton({ vm.toast = try { Export.save(ctx, u.file, "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Xlsx.build("Sheet1", u.template, setOf(0))) + " saved in Downloads / Gate Krishnan" } catch (e: Exception) { e.message ?: "" } }) { Text(tr("Download a blank sheet")) }
            Button({ pick.launch(arrayOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "application/octet-stream", "*/*")) }) { Text(tr("Choose the Excel file")) }
        }
        if (busy && check == null && done == null) Text(tr("Checking…"), color = Muted)
        val s = check?.optJSONObject("summary")
        if (s != null) Text("$file: ${rows?.length() ?: 0} rows · ${s.optInt("new")} new · ${s.optInt("skipped")} skipped · ${s.optInt("errors")} with problems", fontWeight = FontWeight.Bold)
        if (s != null && s.optInt("errors") > 0) Text(tr("Correct the rows marked Problem in the sheet and choose it again. Nothing has been saved."), color = Bad)
        done?.optJSONObject("summary")?.let { d -> Text("Added ${d.optInt("new")} ${u.noun}" + (if (d.optInt("skipped") > 0) ", ${d.optInt("skipped")} skipped" else "") + ".", color = Good, fontWeight = FontWeight.Bold) }
        (done ?: check)?.let { shown -> DataGrid(listOf(TCol("row", "Row", "num")) + u.cols.map { (key, label, type) -> TCol(key, label, if (type == "money") "money" else "text", text = if (type == "money") ({ r: JSONObject -> if (r.optLong(key) != 0L) rupeesSign(r.optLong(key)) else "" }) else null) } +
            TCol("status", "Result", text = { r -> (if (done != null && r.s("status") == "new") "Added" else when (r.s("status")) { "new" -> "New"; "skipped" -> "Skipped"; "error" -> "Problem"; else -> r.s("status") }) + if (r.s("reason").isNotBlank()) " · " + r.s("reason") else "" }),
            shown.optJSONArray("rows").objs(), null, null) }
        ErrorLine(err)
        if (s != null) Button({ busy = true; err = ""; vm.viewModelScopeLaunch { try { val r = vm.api.send(u.url, "POST", JSONObject(u.body.toString()).put("rows", rows).put("save", true)); done = r; check = null
            vm.toast = "${r.optJSONObject("summary")?.optInt("new")} ${u.noun} added"; vm.refresh() } catch (x: Exception) { err = x.message ?: "" }; busy = false } },
            enabled = !busy && s.optInt("errors") == 0 && s.optInt("new") > 0) { Text(if (busy) "Adding…" else "Add ${s.optInt("new")} ${u.noun}") }
    }
}

// ------------------------------------------------------------------ pictures

/** A picture drawn at most `side` px on its longer side, as a JPEG data URL no longer than `max` characters (smaller and plainer until it fits; white behind see-through parts). */
fun shrinkPicture(src: Bitmap, side: Int, max: Int): String {
    var s = side
    while (s >= 48) {
        val k = minOf(1f, s.toFloat() / maxOf(src.width, src.height)); val w = maxOf(1, Math.round(src.width * k)); val h = maxOf(1, Math.round(src.height * k))
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out); c.drawColor(android.graphics.Color.WHITE)
        c.drawBitmap(Bitmap.createScaledBitmap(src, w, h, true), 0f, 0f, null)
        for (q in listOf(82, 70, 58, 45)) { val b = java.io.ByteArrayOutputStream(); out.compress(Bitmap.CompressFormat.JPEG, q, b)
            val d = "data:image/jpeg;base64," + Base64.encodeToString(b.toByteArray(), Base64.NO_WRAP); if (d.length <= max) return d }
        s = Math.round(s * 0.8f)
    }
    error("This picture could not be made small enough: try another one")
}
fun readBitmap(ctx: android.content.Context, uri: Uri): Bitmap = ctx.contentResolver.openInputStream(uri)!!.use { BitmapFactory.decodeStream(it) } ?: error("This file could not be read as a picture")
fun dataUrlBitmap(d: String): Bitmap? = try { val b = Base64.decode(d.substringAfter(","), Base64.DEFAULT); BitmapFactory.decodeByteArray(b, 0, b.size) } catch (_: Exception) { null }

/** A vegetable's picture: see it, choose a new one (sent as a picture of at most 480 px and a 96 px thumbnail, as the web), or take it off. */
@Composable
fun ItemPictureDialog(vm: PosViewModel, item: JSONObject, mayEdit: Boolean, onClose: () -> Unit, onChanged: () -> Unit) {
    val ctx = LocalContext.current; var shown by remember { mutableStateOf<Bitmap?>(null) }; var err by remember { mutableStateOf("") }; var busy by remember { mutableStateOf(false) }
    LaunchedEffect(item.s("id")) { if (item.optLong("imageAt") > 0) try { shown = dataUrlBitmap(vm.api.get("/veg/items/${item.s("id")}/image").s("image")) } catch (e: Exception) { err = e.message ?: "" } }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? -> if (uri == null) return@rememberLauncherForActivityResult
        try { val bm = readBitmap(ctx, uri); val image = shrinkPicture(bm, 480, 85000); val thumb = shrinkPicture(bm, 96, 12000); busy = true
            vm.viewModelScopeLaunch { try { vm.api.send("/veg/items/${item.s("id")}/image", "PUT", JSONObject().put("image", image).put("thumb", thumb)); shown = dataUrlBitmap(image); vm.toast = "Picture saved"; onChanged() } catch (e: Exception) { err = e.message ?: "" }; busy = false }
        } catch (e: Exception) { err = e.message ?: "" } }
    AlertDialog(onDismissRequest = onClose, title = { Text(item.s("name") + if (item.s("variety").isNotBlank()) " · " + item.s("variety") else "") }, text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        shown?.let { Image(it.asImageBitmap(), null, Modifier.size(320.dp)) } ?: Text(tr("No picture yet."), color = Muted)
        ErrorLine(err) } },
        confirmButton = { if (mayEdit) Button({ pick.launch("image/*") }, enabled = !busy) { Text(if (busy) "Saving…" else tr("Choose a picture")) } },
        dismissButton = { Row { if (mayEdit && shown != null) TextButton({ busy = true; vm.viewModelScopeLaunch { try { vm.api.send("/veg/items/${item.s("id")}/image", "DELETE", null); shown = null; vm.toast = "Picture taken off"; onChanged() } catch (e: Exception) { err = e.message ?: "" }; busy = false } }) { Text(tr("Take it off"), color = Bad) }
            TextButton(onClose) { Text(tr("Close")) } } })
}

/** The shop logo for the bill and Patti: shrunk to at most 220 px high and 320 px wide, a JPEG of at most 65,000 characters (the web's logoOf). */
@Composable
fun LogoPicker(current: String, enabled: Boolean, onLogo: (String) -> Unit) {
    val ctx = LocalContext.current; var err by remember { mutableStateOf("") }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? -> if (uri == null) return@rememberLauncherForActivityResult
        try { val bm = readBitmap(ctx, uri); val k = minOf(1f, 220f / bm.height, 320f / bm.width); val w = maxOf(1, Math.round(bm.width * k)); val h = maxOf(1, Math.round(bm.height * k))
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = android.graphics.Canvas(out); c.drawColor(android.graphics.Color.WHITE); c.drawBitmap(Bitmap.createScaledBitmap(bm, w, h, true), 0f, 0f, null)
            val d = listOf(85, 70, 55, 40).map { q -> val b = java.io.ByteArrayOutputStream(); out.compress(Bitmap.CompressFormat.JPEG, q, b); "data:image/jpeg;base64," + Base64.encodeToString(b.toByteArray(), Base64.NO_WRAP) }.firstOrNull { it.length <= 65000 }
            if (d == null) err = "The picture is too detailed: use a smaller one" else { err = ""; onLogo(d) }
        } catch (e: Exception) { err = e.message ?: "That file is not a picture" } }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Logo (bill and Patti)"), fontWeight = FontWeight.Bold)
        if (current.isNotBlank()) dataUrlBitmap(current)?.let { Image(it.asImageBitmap(), null, Modifier.heightIn(max = 90.dp).widthIn(max = 160.dp)) }
        if (enabled) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedButton({ pick.launch("image/*") }) { Text(tr("Choose a logo")) }; if (current.isNotBlank()) TextButton({ onLogo("") }) { Text(tr("Remove"), color = Bad) } }
        ErrorLine(err)
    }
}
