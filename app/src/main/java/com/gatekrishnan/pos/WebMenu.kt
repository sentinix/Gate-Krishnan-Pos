package com.gatekrishnan.pos

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.print.PrintAttributes
import android.print.PrintManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

// The web app's Vegetables menu (finance-frontend src/App.jsx: BUSINESSES veg pages, MENU_GROUPS.veg, NOT_IN_MENU, NO_PATTI), page for page,
// in the same groups and order, shown to whoever the web shows it to (any one of the page's permissions; the Super Admin every page; a login with
// 'vegnopatti' never sees the Patti pages). A page with a POS screen opens that screen (Sunmi printing, number pad); every other page opens the
// web page itself inside the app, signed in with this login. Keep this list in step with App.jsx when the web adds a page.

private val VEG_VIEW = listOf("veg", "vegview", "vegapprove", "vegreports", "vegcollect", "vegpurchase", "vegsell")
private val VEG_REPORTS = listOf("vegreports", "veg", "vegapprove")

/** One web menu page: path, English, Tamil, the permissions that show it. */
data class WebPage(val path: String, val en: String, val ta: String, val perms: List<String>)

val WEB_PAGES = listOf(
    WebPage("/veg", "Dashboard", "முகப்பு", VEG_VIEW),
    WebPage("/veg/load-invoices", "Load invoice", "சரக்கு பில்", VEG_VIEW + listOf("vegcounter", "vegdesk")),
    WebPage("/veg/load-stock", "Load stock", "சரக்கு இருப்பு", VEG_VIEW + listOf("vegcounter", "vegdesk")),
    WebPage("/veg/arrival-entry", "Arrival entry", "வரவு பதிவு", listOf("veg", "vegpurchase", "vegcounter", "vegdesk")),
    WebPage("/veg/arrival-register", "Arrival register", "வரவு பதிவேடு", VEG_VIEW + listOf("vegcounter", "vegdesk")),
    WebPage("/veg/load-invoice-report", "Load invoice report", "சரக்கு பில் அறிக்கை", VEG_REPORTS + "vegdesk"),
    WebPage("/veg/arrival-report", "Arrival report", "வரவு அறிக்கை", VEG_REPORTS),
    WebPage("/veg/recent-arrivals", "Recent arrivals", "சமீபத்திய வரவுகள்", VEG_VIEW + listOf("vegcounter", "vegdesk")),
    WebPage("/veg/arrival-billing", "Billing", "பில்லிங்", listOf("veg", "vegsell", "vegapprove")),
    WebPage("/veg/change-requests", "Edit & delete requests", "திருத்த / நீக்க கோரிக்கைகள்", listOf("veg", "vegsell", "vegpurchase", "vegcounter", "vegdesk", "vegapprove")),
    WebPage("/veg/pattis", "Purchase & Patti", "கொள்முதல் & பட்டி", VEG_VIEW),
    WebPage("/veg/sales-entry", "Sales entry", "விற்பனை பதிவு", VEG_VIEW),
    WebPage("/veg/rate-fixing", "Patti rate fixing", "பட்டி விலை நிர்ணயம்", VEG_VIEW),
    WebPage("/veg/credit-bill", "Credit bill", "கடன் பில்", VEG_VIEW),
    WebPage("/veg/retail-bill", "Retail bill", "சில்லறை பில்", listOf("veg", "vegsell", "vegdesk")),
    WebPage("/veg/retail-bills-report", "Retail bill report", "சில்லறை பில் அறிக்கை", VEG_REPORTS),
    WebPage("/veg/retail-bills-list", "Retail bills list", "சில்லறை பில் பட்டியல்", VEG_REPORTS),
    WebPage("/veg/order-bill", "Order bill", "ஆர்டர் பில்", listOf("veg", "vegsell", "vegdesk")),
    WebPage("/veg/order-bills-report", "Order bill report", "ஆர்டர் பில் அறிக்கை", VEG_REPORTS),
    WebPage("/veg/rate-fixing-report", "Patti rate fixing report", "பட்டி விலை நிர்ணய அறிக்கை", VEG_REPORTS),
    WebPage("/veg/farmer-patti", "Farmer Patti", "விவசாயி பட்டி", VEG_VIEW),
    WebPage("/veg/pending-pattis", "Pending Pattis", "நிலுவை பட்டிகள்", VEG_VIEW),
    WebPage("/veg/stock", "Stock & batches", "இருப்பு & பேட்ச்", VEG_VIEW),
    WebPage("/veg/invoices", "Invoices", "பில்கள்", VEG_VIEW),
    WebPage("/veg/trays", "Trays", "தட்டுகள்", VEG_VIEW + "vegdesk"),
    WebPage("/veg/payments", "Payments", "பணம்", VEG_VIEW + "vegdesk"),
    WebPage("/veg/farmer-payments", "Farmer payments", "விவசாயி பணம்", VEG_VIEW),
    WebPage("/veg/dues", "Dues", "நிலுவைகள்", VEG_VIEW),
    WebPage("/veg/vehicle-rent", "Vehicle rent", "வாகன வாடகை", VEG_VIEW),
    WebPage("/veg/credit-stopped", "Credit stopped buying", "கடன் வாங்கி வராதவர்கள்", VEG_REPORTS),
    WebPage("/veg/farmer-status", "Farmer Patti status", "விவசாயி பட்டி நிலை", VEG_REPORTS),
    WebPage("/veg/vyapari-status", "Vyapari status", "வியாபாரி நிலை", VEG_REPORTS),
    WebPage("/veg/vyapari-daily", "Vyapari daily status", "வியாபாரி தினசரி நிலை", VEG_REPORTS),
    WebPage("/veg/all-pattis", "All Pattis", "அனைத்து பட்டிகள்", VEG_REPORTS), WebPage("/veg/split-pattis", "Split Patti report", "பிரித்த பட்டி அறிக்கை", VEG_REPORTS),
    WebPage("/veg/daily-summary", "Daily summary", "தினசரி சுருக்கம்", VEG_REPORTS),
    WebPage("/veg/owner-sales", "Owner sales report", "உரிமையாளர் விற்பனை அறிக்கை", VEG_REPORTS),
    WebPage("/veg/collection-report", "Collection report", "வசூல் அறிக்கை", VEG_REPORTS),
    WebPage("/veg/farmer-statement", "Farmer statement", "விவசாயி கணக்கு அறிக்கை", VEG_REPORTS),
    WebPage("/veg/farmer-summary", "All farmers balance", "அனைத்து விவசாயிகள் நிலுவை", VEG_REPORTS),
    WebPage("/veg/customer-statement", "Customer statement", "வியாபாரி கணக்கு அறிக்கை", VEG_REPORTS),
    WebPage("/veg/reports", "Reports", "அறிக்கைகள்", VEG_REPORTS),
    WebPage("/veg/returns", "Returns", "திரும்பியவை", VEG_VIEW),
    WebPage("/veg/wastage", "Wastage", "வீண்", VEG_VIEW),
    WebPage("/veg/stock-balance", "Stock balance", "இருப்பு நிலை", VEG_VIEW),
    WebPage("/veg/expenses", "Expenses", "செலவுகள்", VEG_VIEW),
    WebPage("/veg/rates", "Today's rates", "இன்றைய விலை", VEG_VIEW),
    WebPage("/veg/farmers", "Farmers", "விவசாயிகள்", VEG_VIEW),
    WebPage("/veg/customers", "Customers & shops", "வாடிக்கையாளர் & கடைகள்", VEG_VIEW),
    WebPage("/veg/items", "Vegetables", "காய்கறிகள்", VEG_VIEW),
    WebPage("/veg/vendors", "Transport companies", "போக்குவரத்து நிறுவனங்கள்", VEG_VIEW),
    WebPage("/veg/settings", "Settings", "அமைப்புகள்", VEG_VIEW),
)

/** The web's menu groups (MENU_GROUPS.veg): key, English, Tamil, pages in order. A page in no group stays at the top (Dashboard). */
val WEB_GROUPS = listOf(
    Triple("arrivals", "Arrivals" to "வரவு", listOf("/veg/load-invoices", "/veg/load-stock", "/veg/load-invoice-report", "/veg/arrival-entry", "/veg/arrival-register", "/veg/arrival-report", "/veg/recent-arrivals", "/veg/arrival-billing", "/veg/change-requests")),
    // Sales entry and Credit bill: off the menu (web NOT_IN_MENU, 2026-11-20), still open by link (Recent arrivals, Patti rate fixing)
    Triple("sales", "Sales" to "விற்பனை", listOf("/veg/retail-bill", "/veg/retail-bills-report", "/veg/retail-bills-list", "/veg/order-bill", "/veg/order-bills-report", "/veg/invoices", "/veg/returns", "/veg/rates")),
    Triple("patti", "Patti" to "பட்டி", listOf("/veg/rate-fixing", "/veg/rate-fixing-report", "/veg/farmer-patti", "/veg/pending-pattis", "/veg/pattis")),
    Triple("stock", "Stock" to "இருப்பு", listOf("/veg/stock", "/veg/stock-balance", "/veg/trays", "/veg/wastage")),
    Triple("money", "Money" to "பணம்", listOf("/veg/payments", "/veg/farmer-payments", "/veg/dues", "/veg/vehicle-rent", "/veg/credit-stopped", "/veg/expenses")),
    Triple("reports", "Reports" to "அறிக்கைகள்", listOf("/veg/daily-summary", "/veg/collection-report", "/veg/farmer-statement", "/veg/farmer-summary", "/veg/customer-statement", "/veg/owner-sales", "/veg/farmer-status", "/veg/vyapari-status", "/veg/vyapari-daily", "/veg/all-pattis", "/veg/reports")),
    Triple("masters", "Masters" to "முதன்மை பட்டியல்கள்", listOf("/veg/farmers", "/veg/customers", "/veg/items", "/veg/vendors", "/veg/settings")),
)
// Day-end & carryover and Leftover stock are not in the web's menu any more (NOT_IN_MENU: not used with load stock), so not here either.
/** The web's NOT_IN_MENU pages that are still in WEB_PAGES (open by link only): not on the rail. */
private val NOT_IN_MENU = setOf("/veg/sales-entry", "/veg/credit-bill")
private val NO_PATTI = listOf("/veg/pattis", "/veg/rate-fixing", "/veg/rate-fixing-report", "/veg/daily-summary", "/veg/farmer-patti", "/veg/pending-pattis", "/veg/farmer-status", "/veg/all-pattis", "/veg/split-pattis", "/veg/owner-sales", "/veg/farmer-statement", "/veg/farmer-summary")

/** The pages made native after the first POS screens (user 2026-11-20: every web page native): web path → POS screen. */
val NATIVE_PAGES = mapOf("/veg/daily-summary" to "dailysummary", "/veg/dues" to "dues", "/veg/farmer-payments" to "farmerpay", "/veg/expenses" to "expenses", "/veg/vehicle-rent" to "vrent",
    "/veg/stock-balance" to "stockbal", "/veg/recent-arrivals" to "recent", "/veg/change-requests" to "requests",
    "/veg/farmers" to "m:supplier", "/veg/customers" to "m:customer", "/veg/vendors" to "m:transport", "/veg/items" to "items", "/veg/rates" to "rates", "/veg/settings" to "vsettings",
    "/veg/stock" to "stock", "/veg/wastage" to "wastage", "/veg/returns" to "returns", "/veg" to "dashboard", "/veg/pending-pattis" to "pending",
    "/veg/sales-entry" to "salesentry", "/veg/rate-fixing" to "ratefix", "/veg/credit-bill" to "creditbill", "/veg/arrival-billing" to "billing", "/veg/farmer-patti" to "farmerpatti", "/veg/pattis" to "pattis")

/** The POS screens (they print on the Sunmi printer) and the web page each stands for: they are the home tiles, and who sees a tile is who the web shows its page to.
 *  The menu itself opens every page on the web, exactly as on the web (as the iMin app). */
val NATIVE_OF = mapOf("/veg/load-invoices" to "loads", "/veg/load-stock" to "loadstock", "/veg/arrival-entry" to "arrival", "/veg/arrival-register" to "register",
    "/veg/retail-bill" to "retail", "/veg/order-bill" to "order", "/veg/invoices" to "bills", "/veg/trays" to "trays", "/veg/payments" to "payment", "/veg/vyapari-daily" to "vyapari") +
    REPORT_PAGES.mapValues { "rep:" + it.value } + NATIVE_PAGES

/** The web's rolePage: any one of its permissions (the Super Admin all), and no Patti page for a 'vegnopatti' login. */
fun PosViewModel.rolePage(p: WebPage) = rights?.let { r -> (r.isAdmin || p.perms.any { it in r.permissions }) && !(!r.isAdmin && "vegnopatti" in r.permissions && p.path in NO_PATTI) } == true
/** The web's areaOfPage: the menu a page belongs to, as the server names it for home access (veg.<menu group>, the Dashboard veg.dashboard). */
fun areaOfPage(path: String): String {
    if (path == "/veg") return "veg.dashboard"
    WEB_GROUPS.firstOrNull { path in it.third }?.let { return "veg." + it.first }
    return when { Regex("pattis|farmer-patti|rate-fixing").containsMatchIn(path) -> "veg.patti"; Regex("stock|dayend|leftover|tray|wastage").containsMatchIn(path) -> "veg.stock"; else -> "veg.arrivals" }
}
/** The web's homeOk: inside office hours (or no office hours set) every page; outside them only the menus, or single sub-menus, enabled for home access. */
fun PosViewModel.homeOk(path: String) = rights?.access?.let { a -> a.open || areaOfPage(path) in a.homeAreas || ("page:" + path) in a.homeAreas } ?: true
/** The web's allowedPage: the role allows it, and it is open at this hour. */
fun PosViewModel.mayOpen(p: WebPage) = rolePage(p) && homeOk(p.path)
/** Outside office hours with no menu open (the web's Access denied notice). */
fun PosViewModel.allClosed() = rights?.access?.open == false && WEB_PAGES.none { mayOpen(it) }
fun pageOf(path: String) = WEB_PAGES.firstOrNull { it.path == path }
fun pageTitle(p: WebPage) = if (Lang.ta) p.ta else p.en

/** Opens a menu page: its native POS screen (user 2026-11-20: every page native), or the web page itself inside the app while it has none. */
fun PosViewModel.openPage(p: WebPage) { error = ""; paymentTab = 0; dayFor = ""; pattiVendor = ""; pattiDay = ""; pattiArrivals = ""; billArrival = ""; billingTab = ""; screen = NATIVE_OF[p.path] ?: ("web:" + p.path) }
/** Opens a page's POS screen (a home tile), or the web page when it has none. */
fun PosViewModel.openNative(path: String) { error = ""; dayFor = ""; pattiVendor = ""; pattiDay = ""; pattiArrivals = ""; billArrival = ""; billingTab = ""; screen = NATIVE_OF[path] ?: ("web:" + path) }

// The web's colourful side menu: a colour per section (its band on the left, title, light tint) and a coloured tile per item (GROUP_COLORS, ICON_COLORS).
private val GROUP_COLORS = mapOf("arrivals" to Color(0xFFFFAB40), "sales" to Color(0xFF40C4FF), "patti" to Color(0xFFFF80AB), "stock" to Color(0xFFEA80FC),
    "money" to Color(0xFFFFD740), "reports" to Color(0xFF18FFFF), "masters" to Color(0xFFB2FF59))
private val ICON_COLORS = listOf(0xFFFF7D47, 0xFF33C3FF, 0xFFFFD740, 0xFF4EE08A, 0xFFFF4F8B, 0xFFD667FF, 0xFF2FE0C8, 0xFF8C9EFF, 0xFFFFAB40, 0xFFFF5A5A, 0xFFA5F04A, 0xFF4D9DFF).map { Color(it) }
private val RailBg = Color(0xFF0F3D2A)
private val RailInk = Color(0xFFE6F2EA)
private val RailMuted = Color(0xFF9CC2AA)
private val RailHere = Color(0xFFEF8F2F)

/** The web's side menu, for the POS home: the groups in the web's order, each opening and closing with a tap (remembered while the app runs). */
@Composable
fun WebRail(vm: PosViewModel, modifier: Modifier = Modifier) {
    val open = remember { mutableStateMapOf<String, Boolean>() }
    val r = vm.rights
    Column(modifier.background(RailBg).verticalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(tr("VEGETABLES"), color = RailMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 6.dp))
        if (r == null) { Text(tr("Loading the menu…"), color = RailMuted, fontSize = 15.sp, modifier = Modifier.padding(8.dp)); return@Column }
        // pages in no group (the Dashboard)
        WEB_PAGES.filter { p -> WEB_GROUPS.none { p.path in it.third } && p.path !in NOT_IN_MENU && vm.mayOpen(p) }.forEachIndexed { i, p -> RailLink(vm, p, ICON_COLORS[i % ICON_COLORS.size]) }
        if (vm.allClosed()) Text(tr("No menus open"), color = RailMuted, fontSize = 15.sp, modifier = Modifier.padding(8.dp))
        WEB_GROUPS.forEach { (key, names, paths) ->
            val pages = paths.mapNotNull { pageOf(it) }.filter { vm.mayOpen(it) }
            if (pages.isEmpty()) return@forEach
            val mc = GROUP_COLORS[key] ?: Color(0xFF9CCC65)
            val isOpen = open[key] ?: (key == "arrivals" || key == "sales")
            Column(Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(mc.copy(alpha = if (isOpen) 0.12f else 0.08f))
                .drawBehind { drawRect(mc, size = androidx.compose.ui.geometry.Size(4.dp.toPx(), size.height)) }.padding(start = 4.dp)) {
                Row(Modifier.fillMaxWidth().clickable { open[key] = !isOpen }.padding(horizontal = 8.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(androidx.compose.foundation.shape.CircleShape).background(mc)); Spacer(Modifier.width(8.dp))
                    Text(if (Lang.ta) names.second else names.first.uppercase(), Modifier.weight(1f), color = mc, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                    Text("${pages.size}", color = RailMuted, fontSize = 13.sp); Spacer(Modifier.width(6.dp))
                    Text(if (isOpen) "▾" else "▸", color = RailMuted, fontSize = 15.sp)
                }
                if (isOpen) pages.forEachIndexed { i, p -> RailLink(vm, p, ICON_COLORS[i % ICON_COLORS.size]) }
            }
        }
    }
}

@Composable
private fun RailLink(vm: PosViewModel, p: WebPage, ic: Color) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).clickable { vm.openPage(p) }.padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        // the item's coloured tile, with the page's first letter (the web draws its icon there)
        Box(Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(ic), contentAlignment = Alignment.Center) {
            Text(pageTitle(p).take(1).uppercase(), color = Color(0xFF0D1A12), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(pageTitle(p), Modifier.weight(1f), color = RailInk, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

// ------------------------------------------------------------------ a web page inside the app

/** What the web page asks the app for (window.PosApp): print the page or a report window, save a PDF / Excel / CSV file it made, open a link outside.
 *  The web makes its PDF and Excel files in the page and "clicks" a download link, and prints a report in a pop-up window: a WebView does neither
 *  by itself, so the page's download links and window.open are routed here (see POS_JS). */
class PosBridge(private val ctx: android.content.Context, private val web: () -> WebView?, private val onSaved: (String, Uri?, String) -> Unit, private val onInvoice: (String) -> Unit = {}) {
    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    private var printing: WebView? = null   // the report window being printed (kept until printed)

    private fun printAdapter(w: WebView, title: String, landscape: Boolean) {
        val pm = ctx.getSystemService(android.content.Context.PRINT_SERVICE) as PrintManager
        val name = title.ifBlank { "Gate Krishnan" }
        val size = if (landscape) PrintAttributes.MediaSize.ISO_A4.asLandscape() else PrintAttributes.MediaSize.ISO_A4
        pm.print(name, w.createPrintDocumentAdapter(name), PrintAttributes.Builder().setMediaSize(size).build())
    }
    /** The page itself (the top bar's Print). */
    @JavascriptInterface fun print(title: String) { printPage(title, false) }
    /** The page's Print: an invoice (/veg/invoices/<id>) prints on the Sunmi paper like the Retail bill; a4 (or any other page): the Android print screen. */
    @JavascriptInterface fun printPage(title: String, a4: Boolean) {
        main.post { val w = web() ?: return@post; val id = invoiceIdOf(w.url); if (id != null && !a4) onInvoice(id) else printAdapter(w, title, false) }
    }
    /** A report window the page wrote: its Print, PDF or Excel button (POS_JS sends the PDF and Excel buttons here too, as mode "pdf" / "excel").
     *  The window is drawn off screen, every table gets an SL column (1, 2, 3 … down the rows, unless it has its own # / SL), then:
     *  print → the Android print screen; pdf → an A4 PDF saved in Downloads; excel → an .xlsx of the table(s) saved in Downloads. */
    @JavascriptInterface fun printHtml(html: String, title: String, mode: String) {
        main.post {
            val landscape = Regex("@page\\s*\\{[^}]*landscape", RegexOption.IGNORE_CASE).containsMatchIn(html) || html.contains("landscape")
            val dens = ctx.resources.displayMetrics.density
            val cssW = if (landscape) 1123 else 794                       // A4 at 96 css px per inch
            val pxW = (cssW * dens).toInt()
            val w = WebView(ctx); printing = w
            w.settings.javaScriptEnabled = true
            w.settings.useWideViewPort = false
            w.layout(0, 0, pxW, (cssW * 1.414f * dens).toInt())
            w.webViewClient = object : WebViewClient() {
                override fun onPageFinished(v: WebView, url: String) {
                    main.postDelayed({
                        v.evaluateJavascript(SL_JS) { _ ->
                            when (mode) {
                                "excel" -> v.evaluateJavascript(TABLE_JS) { json -> saveExcel(json, title) }
                                "pdf" -> v.evaluateJavascript("Math.max(document.documentElement.scrollHeight,document.body.scrollHeight)") { h ->
                                    val cssH = h.trim('"').toFloatOrNull() ?: 1200f
                                    v.layout(0, 0, pxW, (cssH * dens).toInt() + 1)
                                    main.postDelayed({ savePdf(v, title, landscape, pxW) }, 600)
                                }
                                else -> printAdapter(v, title, landscape)
                            }
                        }
                    }, 1200)
                }
            }
            // the window's own print() does nothing here: the app prints (or saves) it once it has drawn; on screen it keeps the paper's margins
            w.loadDataWithBaseURL(BuildConfig.WEB_URL, html.replaceFirst("<head>", "<head><script>window.print=function(){}</script><style>body{padding:28px 30px!important;background:#fff}</style>"), "text/html", "utf-8", null)
        }
    }
    private fun fileName(title: String, ext: String) = title.replace(Regex("[^\\w\\- ]+"), "").trim().replace(Regex("\\s+"), "-").ifBlank { "report" } + "-" +
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + "." + ext
    /** The drawn report window to A4 pages (the paper's width; long reports run on to more pages). */
    private fun savePdf(v: WebView, title: String, landscape: Boolean, pxW: Int) {
        try {
            val ptW = if (landscape) 842 else 595; val ptH = if (landscape) 595 else 842
            val scale = ptW.toFloat() / pxW; val pagePx = (ptH / scale).toInt()
            val total = maxOf(v.height, 1); val pages = (total + pagePx - 1) / pagePx
            val doc = android.graphics.pdf.PdfDocument()
            for (n in 0 until pages) {
                val page = doc.startPage(android.graphics.pdf.PdfDocument.PageInfo.Builder(ptW, ptH, n + 1).create())
                val c = page.canvas; c.scale(scale, scale); c.translate(0f, -(n * pagePx).toFloat()); v.draw(c)
                doc.finishPage(page)
            }
            val out = java.io.ByteArrayOutputStream(); doc.writeTo(out); doc.close()
            saveBytes(fileName(title, "pdf"), "application/pdf", out.toByteArray())
        } catch (e: Exception) { onSaved("", null, "Could not make the PDF: ${e.message}") }
        printing = null
    }
    /** The report's table(s) (SL first) to an .xlsx: headings and totals bold. */
    private fun saveExcel(json: String, title: String) {
        try {
            val txt = org.json.JSONTokener(json).nextValue().let { if (it is String) it else json }
            val o = org.json.JSONObject(txt); val a = o.getJSONArray("rows"); val b = o.getJSONArray("bold")
            val rows = (0 until a.length()).map { r -> a.getJSONArray(r).let { x -> (0 until x.length()).map { x.optString(it) } } }
            val bold = (0 until b.length()).map { b.getInt(it) }.toSet()
            if (rows.isEmpty()) { onSaved("", null, "This report has no table to put in Excel"); return }
            saveBytes(fileName(title, "xlsx"), "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", Xlsx.build(title, rows, bold))
        } catch (e: Exception) { onSaved("", null, "Could not make the Excel file: ${e.message}") }
        printing = null
    }
    /** A file the page made (PDF, Excel, CSV): saved in Downloads, then offered to open or share. */
    @JavascriptInterface fun saveFile(name: String, mime: String, base64: String) {
        val bytes = try { android.util.Base64.decode(base64, android.util.Base64.DEFAULT) } catch (e: Exception) { main.post { onSaved(name, null, "Could not read the file") }; return }
        saveBytes(name, mime, bytes)
    }
    private fun saveBytes(name: String, mime: String, bytes: ByteArray) {
        val type = mime.ifBlank { when (name.substringAfterLast('.', "").lowercase()) { "pdf" -> "application/pdf"; "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"; "csv" -> "text/csv"; else -> "application/octet-stream" } }
        val clean = name.replace(Regex("[\\\\/:*?\"<>|]"), "-").ifBlank { "download" }
        try {
            val uri: Uri? = if (android.os.Build.VERSION.SDK_INT >= 29) {
                val cv = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, clean); put(android.provider.MediaStore.MediaColumns.MIME_TYPE, type)
                    put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, android.os.Environment.DIRECTORY_DOWNLOADS + "/Gate Krishnan")
                }
                ctx.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv)?.also { u -> ctx.contentResolver.openOutputStream(u)?.use { it.write(bytes) } }
            } else {
                val dir = ctx.getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS); val f = java.io.File(dir, clean); f.writeBytes(bytes); null
            }
            main.post { onSaved(clean, uri, "") }
        } catch (e: Exception) { main.post { onSaved(clean, null, e.message ?: "Could not save") } }
    }
    @JavascriptInterface fun openUrl(url: String) { main.post { try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {} } }
    @JavascriptInterface fun fail(msg: String) { main.post { onSaved("", null, msg) } }
}

/** Put into every web page: its Print through the app, its downloads (blob / data links: PDF, Excel, CSV) saved by the app, its report windows printed by the app,
 *  its links out (WhatsApp) opened in their apps. */
private const val POS_JS = """(function(){if(window.__pos)return;window.__pos=1;
var save=function(h,n){fetch(h).then(function(r){return r.blob()}).then(function(b){var fr=new FileReader();fr.onload=function(){PosApp.saveFile(n||'download',b.type||'',String(fr.result).split(',')[1]||'')};fr.readAsDataURL(b)}).catch(function(e){PosApp.fail('Download failed: '+e)})};
var isDl=function(a){var h=a.href||'';return a.hasAttribute&&a.hasAttribute('download')&&/^(blob|data):/.test(h)};
var oc=HTMLAnchorElement.prototype.click;HTMLAnchorElement.prototype.click=function(){if(isDl(this)){save(this.href,this.getAttribute('download'));return}return oc.call(this)};
var od=HTMLAnchorElement.prototype.dispatchEvent;HTMLAnchorElement.prototype.dispatchEvent=function(e){if(e&&e.type==='click'&&isDl(this)){save(this.href,this.getAttribute('download'));return true}return od.call(this,e)};
document.addEventListener('click',function(e){var a=e.target&&e.target.closest&&e.target.closest('a[download]');if(a&&isDl(a)){e.preventDefault();save(a.href,a.getAttribute('download'))}},true);
var rv=URL.revokeObjectURL.bind(URL);URL.revokeObjectURL=function(u){setTimeout(function(){rv(u)},120000)};
window.print=function(){var a=!!window.__posA4;window.__posA4=0;PosApp.printPage(document.title||'',a)};
var isPr=function(x){var s=(x.innerText||'').trim();return s==='Print'||s==='அச்சிடு'};
document.addEventListener('click',function(e){if(window.__posBusy)return;var b=e.target&&e.target.closest&&e.target.closest('button');if(!b)return;var t=(b.innerText||'').trim();var m=t==='PDF'?'pdf':t==='Excel'?'excel':'';if(!m)return;
var p=b.parentElement,pr=null;for(var i=0;i<3&&p&&!pr;i++){pr=[].slice.call(p.querySelectorAll('button')).filter(isPr)[0]||null;p=p.parentElement}if(!pr)return;
e.preventDefault();e.stopPropagation();window.__posMode=m;window.__posBusy=1;try{pr.click()}finally{window.__posBusy=0;setTimeout(function(){window.__posMode=''},4000)}},true);
window.open=function(u){if(u&&u!=='about:blank'){PosApp.openUrl(String(new URL(u,location.href)));return null}
var buf='',d={write:function(s){buf+=s},writeln:function(s){buf+=s+'\n'},open:function(){},close:function(){var t=(buf.match(/<title>([^<]*)/i)||[])[1]||document.title||'Report';var m=window.__posMode||'print';window.__posMode='';PosApp.printHtml(buf,t,m)},body:document.createElement('div')};
return {document:d,print:function(){},focus:function(){},close:function(){},closed:false}};})();"""

/** Name search on the web pages, inside this app only (as the iMin app): from the first letter typed, the web's pickers keep only the names starting
 *  with it (or with a word in it), and every plain search box suggests the shop / customer / farmer names starting with it. Called with the names. */
private const val NAME_JS = """(function(N){window.__posN=N||[];if(window.__posS)return;window.__posS=1;
var low=function(s){return String(s||'').toLowerCase().replace(/^[\s★]+/,'').trim()};
var hit=function(t,q){var x=low(t);return x.indexOf(q)===0||x.split(/[\s·()\[\],\/\-:|]+/).some(function(w){return w&&w.indexOf(q)===0})};
var vis=function(ul){return [].filter.call(ul.children,function(li){return !li.classList.contains('none')&&li.style.display!=='none'})};
var fix=function(){[].forEach.call(document.querySelectorAll('ul.ss-list'),function(ul){var w=ul.parentElement,i=w&&w.querySelector('input'),q=low(i&&i.value);
  [].forEach.call(ul.children,function(li){if(li.classList.contains('none'))return;li.style.display=(!q||/\d/.test(q)||hit(li.textContent,q))?'':'none'})})};
var busy=0;new MutationObserver(function(){if(busy)return;busy=1;requestAnimationFrame(function(){busy=0;fix()})}).observe(document.documentElement,{childList:true,subtree:true,characterData:true});
document.addEventListener('input',function(e){var t=e.target;if(t&&t.closest&&t.closest('.ss'))requestAnimationFrame(fix)},true);
window.addEventListener('keydown',function(e){if(e.key!=='Enter')return;var t=e.target,w=t&&t.closest&&t.closest('.ss'),ul=w&&w.querySelector('ul.ss-list');if(!ul||!low(t.value))return;
  var v=vis(ul);e.preventDefault();e.stopPropagation();if(v[0])v[0].dispatchEvent(new MouseEvent('mousedown',{bubbles:true,cancelable:true}))},true);
var dl=document.createElement('datalist');dl.id='pos-names';(document.body||document.documentElement).appendChild(dl);
var plain=function(t){if(!t||t.tagName!=='INPUT'||(t.closest&&t.closest('.ss'))||t.getAttribute('role')==='combobox')return false;
  if(t.type==='search'||t.classList.contains('fsearch'))return true;if(t.type&&t.type!=='text')return false;
  return /search|name|shop|customer|farmer|vendor|owner|தேடு|பெயர்|கடை|விவசாயி|வாடிக்கையாளர்/i.test((t.placeholder||'')+' '+(t.getAttribute('aria-label')||''))};
var fill=function(t){if(!document.getElementById('pos-names'))(document.body||document.documentElement).appendChild(dl);var q=low(t.value);dl.innerHTML='';if(!q||/\d/.test(q))return;
  var l=window.__posN.filter(function(n){return hit(n,q)&&low(n)!==q}).sort(function(a,b){var x=low(a).indexOf(q)===0?0:1,y=low(b).indexOf(q)===0?0:1;return x-y||low(a).localeCompare(low(b))}).slice(0,40);
  l.forEach(function(n){var o=document.createElement('option');o.value=n;dl.appendChild(o)})};
document.addEventListener('focusin',function(e){var t=e.target;if(plain(t)){t.setAttribute('list','pos-names');t.setAttribute('autocomplete','off');fill(t)}},true);
document.addEventListener('input',function(e){var t=e.target;if(plain(t)){if(!t.getAttribute('list'))t.setAttribute('list','pos-names');fill(t)}},true);
})"""

/** The bill id when the page is one invoice (/veg/invoices/<id>), else null. */
fun invoiceIdOf(url: String?): String? {
    val path = try { Uri.parse(url ?: return null).path } catch (_: Exception) { null } ?: return null
    val id = Regex("^/veg/invoices/([^/?#]+)/?$").find(path)?.groupValues?.get(1) ?: return null
    return if (id == "new") null else Uri.decode(id)
}

/** The names of every customer and farmer, for the web pages' name search. */
fun PosViewModel.knownNames(): List<String> = (customers + farmers).map { it.name.trim() }.filter { it.isNotEmpty() }.distinct()

/** Once per app start the web app's cached copy is dropped, so every page is the latest published version. */
private var webFresh = false

/** In a report window: every table gets an SL column first (1, 2, 3 … down the body rows; the heading "SL"; totals left blank), unless its first
 *  heading already is #, SL or S.No. A "No." column is a document's number, not a serial, so it stays after SL. */
private const val SL_JS = """(function(){var re=/^(#|sl\.?(\s*no\.?)?|s\.?\s*no\.?|வ\.?\s*எண்)$/i;
[].forEach.call(document.querySelectorAll('table'),function(t){if(t.__sl)return;t.__sl=1;var hr=t.tHead?t.tHead.rows:[];
var f=hr.length?hr[0].cells[0]:(t.rows[0]&&t.rows[0].cells[0]);if(f&&re.test((f.innerText||'').trim()))return;
if(hr.length){var th=document.createElement('th');th.textContent='SL';th.rowSpan=hr.length;th.style.textAlign='center';hr[0].insertBefore(th,hr[0].cells[0])}
var n=0;[].forEach.call(t.tBodies,function(b){[].forEach.call(b.rows,function(r){var td=document.createElement('td');td.textContent=String(++n);td.style.textAlign='center';td.style.whiteSpace='nowrap';r.insertBefore(td,r.cells[0])})});
if(t.tFoot)[].forEach.call(t.tFoot.rows,function(r){r.insertBefore(document.createElement('td'),r.cells[0])})});return 'ok'})()"""
/** The report window's table(s) as rows of text for Excel: headings, body, totals (a blank row between two tables); which rows are bold. */
private const val TABLE_JS = """(function(){var rows=[],bold=[];[].forEach.call(document.querySelectorAll('table'),function(t,k){if(k&&rows.length)rows.push([]);
[].forEach.call(t.rows,function(r){var p=r.parentNode&&r.parentNode.tagName;if(p==='THEAD'||p==='TFOOT')bold.push(rows.length);
rows.push([].map.call(r.cells,function(c){return (c.innerText||'').replace(/\s+/g,' ').trim()}))})});return JSON.stringify({rows:rows,bold:bold})})()"""

/** A web menu page, full screen under the POS top bar. The web app is signed in with this POS login (its token), in the POS language; the web's own
 *  side menu is hidden (the POS home is the menu). Links stay inside; Back goes back in the page, then home. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(vm: PosViewModel, path: String) {
    val ctx = LocalContext.current
    var web by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf("") }
    var saved by remember { mutableStateOf<Triple<String, Uri?, String>?>(null) }   // a file the page saved: name, where, or why not
    val base = BuildConfig.WEB_URL.trimEnd('/')
    val page = pageOf(path)
    // the web app's own pages only (same scheme, host and port): "https://finance.example.com.other.site" starts with the address too
    val home = Uri.parse(base)
    fun ours(u: String?): Boolean { val x = Uri.parse(u ?: return false); return x.scheme == home.scheme && x.host.equals(home.host, true) && x.port == home.port }
    BackHandler { val w = web; if (w != null && w.canGoBack()) w.goBack() else vm.screen = "home" }
    Column(Modifier.fillMaxSize().background(Color(0xFFDCEFE2))) {
        Row(Modifier.fillMaxWidth().background(Color(0xFF0F3D2A)).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.screen = "home" }) { Text(tr("← Home"), color = Color.White) }
            Text(page?.let { pageTitle(it) } ?: path, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (loading) { Spacer(Modifier.width(12.dp)); CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp) }
            Spacer(Modifier.weight(1f))
            TextButton({ web?.let { if (it.canGoBack()) it.goBack() } }) { Text(tr("◀ Back"), color = Color.White) }
            TextButton({ failed = ""; web?.reload() }) { Text(tr("↻ Refresh"), color = Color.White) }
            // a bill's page: View it as it prints on the Sunmi paper
            if (path.startsWith("/veg/invoices")) TextButton({ val id = invoiceIdOf(web?.url); if (id == null) failed = tr("Open a bill first, then View") else vm.viewBill(id) }) { Text(tr("👁 View"), color = Color.White) }
            TextButton({ web?.evaluateJavascript("window.print()", null) }) { Text(tr("🖨 Print"), color = Color.White) }
            TextButton({ web?.evaluateJavascript("window.__posA4=1;window.print()", null) }) { Text(tr("A4 / PDF"), color = Color.White) }
        }
        if (failed.isNotBlank()) Text(failed, color = Color(0xFFC62828), modifier = Modifier.padding(12.dp), fontWeight = FontWeight.Medium)
        // what the app did for the page (a bill sent to the Sunmi printer), or why not
        val note = vm.toast.ifBlank { vm.error }
        LaunchedEffect(note) { if (note.isNotBlank()) { kotlinx.coroutines.delay(4000); vm.toast = ""; vm.error = "" } }
        if (note.isNotBlank()) Text(note, color = if (vm.error.isNotBlank()) Color(0xFFC62828) else Color(0xFF1B6B45), modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontWeight = FontWeight.Medium)
        saved?.let { (name, uri, why) ->
            AlertDialog(onDismissRequest = { saved = null },
                title = { Text(if (why.isBlank()) tr("Saved") else tr("Not saved")) },
                text = { Text(if (why.isBlank()) "$name\n" + tr("in Downloads / Gate Krishnan") else why) },
                confirmButton = { if (uri != null) Row {
                    TextButton({ saved = null; try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_VIEW).setDataAndType(uri, ctx.contentResolver.getType(uri)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), tr("Open with"))) } catch (_: Exception) {} }) { Text(tr("Open")) }
                    TextButton({ saved = null; try { ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(ctx.contentResolver.getType(uri) ?: "*/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), tr("Share"))) } catch (_: Exception) {} }) { Text(tr("Share (WhatsApp)")) }
                } },
                dismissButton = { TextButton({ saved = null }) { Text(tr("OK")) } })
        }
        AndroidView(modifier = Modifier.fillMaxSize(), factory = { c ->
            WebView(c).apply {
                web = this
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.loadWithOverviewMode = true
                settings.useWideViewPort = true
                settings.textZoom = 100
                addJavascriptInterface(PosBridge(ctx, { web }, { n, u, e -> saved = Triple(n, u, e) }) { id -> vm.reprint(id) }, "PosApp")
                if (!webFresh) { webFresh = true; clearCache(true) }
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(v: WebView, req: WebResourceRequest): Boolean {
                        val u = req.url.toString()
                        if (ours(u)) return false
                        try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u))) } catch (_: Exception) {}   // a link out (WhatsApp, maps): the phone's app
                        return true
                    }
                    override fun onPageFinished(v: WebView, url: String) {
                        // the sign-in token goes only into the web app's own pages, never into a page from anywhere else
                        if (!ours(url)) { loading = false; return }
                        // the POS login and language in the web app's storage (its keys: nf-token, nf-lang); the web's side menu hidden; Print through Android
                        val js = """(function(){var t=${org.json.JSONObject.quote(vm.webToken())},l='${if (Lang.ta) "ta" else "en"}',ch=false;
                            try{if(localStorage.getItem('nf-token')!==t){localStorage.setItem('nf-token',t);ch=true}
                            if(localStorage.getItem('nf-lang')!==l){localStorage.setItem('nf-lang',l);ch=true}}catch(e){}
                            if(!document.getElementById('pos-css')){var s=document.createElement('style');s.id='pos-css';
                            s.textContent='.app{display:block!important}.app>.rail{display:none!important}.biz-tag{display:none!important}main{padding-top:14px!important}';document.head.appendChild(s)}
                            return ch?'reload':'ok'})()"""
                        v.evaluateJavascript(js) { r -> if (r == "\"reload\"") v.reload() else {
                            v.evaluateJavascript(POS_JS, null)
                            v.evaluateJavascript(NAME_JS + "(" + org.json.JSONArray(vm.knownNames()).toString() + ")", null)
                            loading = false } }
                    }
                    override fun onReceivedError(v: WebView, req: WebResourceRequest, err: android.webkit.WebResourceError) {
                        if (req.isForMainFrame) { loading = false; failed = tr("Cannot open the web page. Check the internet and tap Refresh.") + " (${err.description})" }
                    }
                }
                loadUrl(base + path)
            }
        })
    }
}
