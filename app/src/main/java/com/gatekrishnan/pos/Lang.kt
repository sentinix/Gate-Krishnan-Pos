package com.gatekrishnan.pos

import android.content.SharedPreferences
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.FilterChip
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.unit.dp

/** The app language: English or Tamil. Every screen text and printed label goes through tr(), so one switch changes them all. */
object Lang {
    var ta by mutableStateOf(false)
    private var prefs: SharedPreferences? = null
    fun init(p: SharedPreferences) { prefs = p; ta = p.getString("lang", "en") == "ta" }
    fun set(tamil: Boolean) { ta = tamil; prefs?.edit()?.putString("lang", if (tamil) "ta" else "en")?.apply() }
}

/** The English text, or its Tamil when the language is Tamil. Words that are not in the list (names, numbers) stay as they are. */
fun tr(en: String): String {
    if (!Lang.ta || en.isBlank()) return en
    val lead = en.takeWhile { it == ' ' }; val trail = en.takeLastWhile { it == ' ' }
    val core = en.trim()
    (TA[core] ?: TA_MORE[core])?.let { return lead + it + trail }
    // an emoji or icon in front: "🖨  Print" -> "🖨  அச்சிடு"
    Regex("^([^\\x00-\\x7F\\u0B80-\\u0BFF₹]+\\s*)(.+)$").find(core)?.let { m -> (TA[m.groupValues[2]] ?: TA_MORE[m.groupValues[2]])?.let { return lead + m.groupValues[1] + it + trail } }
    // "label · name · amount": translate each part on its own
    if (core.contains(" · ")) { val parts = core.split(" · "); val out = parts.map { tr(it) }; if (out != parts) return lead + out.joinToString(" · ") + trail }
    var s = core
    for ((re, rep) in PATTERNS_MORE + PATTERNS) { if (re.matches(core)) { s = re.replace(core, rep); break } }
    // units inside a mixed text: "50 kg × 30.00 · 4 trays", "12 boxes left"
    s = Regex("(\\d) kg\\b").replace(s, "$1 கிலோ")
    s = Regex("(\\d+) boxes\\b").replace(s, "$1 பெட்டி")
    s = Regex("(\\d+) box\\(es\\)").replace(s, "$1 பெட்டி")
    s = Regex("(\\d+) trays returned\\b").replace(s, "$1 தட்டு திரும்பியது")
    s = Regex("(\\d+) trays?\\b").replace(s, "$1 தட்டு")
    s = Regex("\\bleft$").replace(s, "மீதம்")
    return lead + s + trail
}

suspend fun SnackbarHostState.say(msg: String) = showSnackbar(tr(msg))

/** Same as Material's Text, but the string is translated first. Declared in the app's package, so every Text(...) in the app uses it. */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified, textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified, overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, onTextLayout: ((TextLayoutResult) -> Unit)? = null, style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(tr(text), modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign, lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style)

/** தமிழ் / English chips. */
@Composable
fun LangToggle(modifier: Modifier = Modifier) =
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilterChip(Lang.ta, { Lang.set(true) }, { androidx.compose.material3.Text("தமிழ்") })
        FilterChip(!Lang.ta, { Lang.set(false) }, { androidx.compose.material3.Text("English") })
    }

private val PATTERNS: List<Pair<Regex, String>> = listOf(
    Regex("(\\d+) farmers") to "$1 விவசாயிகள்",
    Regex("(.+) — as in the Arrival register") to "$1 — வரவு பதிவேட்டில் உள்ளபடி",
    Regex("(\\d+) arrivals · (.+) kg · tap one to change it") to "$1 வரவுகள் · $2 கிலோ · மாற்ற தொடவும்",
    Regex("Farmer \\((\\d+) sent it\\)") to "விவசாயி ($1 அனுப்பியவர்)",
    Regex("Farmers who sent (.+)") to "$1 அனுப்பிய விவசாயிகள்",
    Regex("Sent this vegetable \\((\\d+)\\)") to "இந்த காய்கறி அனுப்பியவர் ($1)",
    Regex("No load of (.+) in the last 7 days: all farmers are listed\\.") to "கடந்த 7 நாளில் $1 லோடு இல்லை: எல்லா விவசாயிகளும்",
    Regex("(.+)  →  stock") to "$1  →  இருப்பு",
    Regex("Line (\\d+): choose the farmer \\(arrival\\) it is sold from") to "வரி $1: விவசாயி வரவைத் தேர்வு செய்யவும்",
    Regex("Line (\\d+): enter the kgs") to "வரி $1: கிலோ உள்ளிடவும்",
    Regex("Line (\\d+): enter the rate") to "வரி $1: விலை உள்ளிடவும்",
    Regex("Line (\\d+): enter the boxes \\((.+) brought (\\d+), (\\d+) left\\)") to "வரி $1: பெட்டிகளை உள்ளிடவும் ($4 மீதம்)",
    Regex("Line (\\d+): only (.+) kg of (.+) is left in (.+)'s arrival") to "வரி $1: $4 வரவில் $2 கிலோ மட்டும் உள்ளது",
    Regex("Line (\\d+): only (\\d+) box\\(es\\) of (.+) are left in (.+)'s load \\((\\d+) received\\)") to "வரி $1: $4 வரவில் $2 பெட்டி மட்டும் உள்ளது",
    Regex("Line (\\d+): choose the vegetable") to "வரி $1: காய்கறியைத் தேர்வு செய்யவும்",
    Regex("Line (\\d+): enter the kg") to "வரி $1: கிலோ உள்ளிடவும்",
    Regex("Line (\\d+): choose the farmer, or \\+ Add Farmer") to "வரி $1: விவசாயியைத் தேர்வு செய்யவும் அல்லது + விவசாயி சேர்",
    Regex("Line (\\d+): the price is not an amount") to "வரி $1: விலை சரியான தொகை அல்ல",
    Regex("Line (\\d+): the rejected kg is more than the kg") to "வரி $1: நிராகரிப்பு கிலோ கிலோவை விட அதிகம்",
    Regex("Line (\\d+): choose the buyer \\(customer / shop\\)") to "வரி $1: வாங்குபவரைத் தேர்வு செய்யவும்",
    Regex("Line (\\d+): choose the quality") to "வரி $1: தரத்தைத் தேர்வு செய்யவும்",
    Regex("Bill (.+) saved · (.+)") to "பில் $1 சேமிக்கப்பட்டது · $2",
    Regex("Bill (.+) sent to printer") to "பில் $1 அச்சுக்கு அனுப்பப்பட்டது",
    Regex("Receipt (.+) · (.+)") to "ரசீது $1 · $2",
    Regex("Owes (.+)") to "பாக்கி $1",
    Regex("Balance after: (.+)") to "பின் பாக்கி: $1",
    Regex("Trays with customer: (-?\\d+)") to "வாடிக்கையாளரிடம் உள்ள தட்டுகள்: $1",
    Regex("Farmer's trays we hold: (-?\\d+)") to "நம்மிடம் உள்ள விவசாயி தட்டுகள்: $1",
    Regex("Choose the (customer|farmer)") to "தேர்வு செய்யவும்",
    Regex("Issued (\\d+) trays to (.+)") to "$2 க்கு $1 தட்டு கொடுக்கப்பட்டது",
    Regex("Received (\\d+) trays from (.+)") to "$2 இடமிருந்து $1 தட்டு பெறப்பட்டது",
    Regex("Returned (\\d+) trays from (.+)") to "$2 இடமிருந்து $1 தட்டு திரும்பியது",
    Regex("(\\d+) vegetables · (.+ kg)") to "$1 காய்கறிகள் · $2",
    Regex("Value (.+)") to "மதிப்பு $1",
    Regex("(\\d+) farmers → one arrival each") to "$1 விவசாயிகள் → ஒவ்வொருவருக்கும் ஒரு வரவு",
    Regex("Total (.+ kg)") to "மொத்தம் $1",
    Regex("Typing: Line (\\d+) · (.+)") to "தட்டச்சு: வரி $1 · $2",
    Regex("(\\d+) arrivals?") to "$1 வரவு",
    Regex("(\\d+) bills?") to "$1 பில்",
    Regex("(\\d+) receipts?") to "$1 ரசீது",
    Regex("Shop No\\. (.*)") to "கடை எண் $1",
    Regex("Mobile No\\.:- (.*)") to "கைபேசி:- $1",
    Regex("Proprietor:- (.*)") to "உரிமையாளர்:- $1",
    Regex("Copies: (\\d+) \\(tap to change\\)") to "நகல்கள்: $1 (மாற்ற தொடவும்)",
    Regex("(.+) saved as draft") to "$1 வரைவாக சேமிக்கப்பட்டது",
    Regex("(.+) submitted") to "$1 அனுப்பப்பட்டது",
    Regex("(.+) submitted for approval") to "$1 ஒப்புதலுக்கு அனுப்பப்பட்டது",
    Regex("Cannot reach the server at .+\\. Check Wi-Fi and the address\\.") to "சர்வரை அடைய முடியவில்லை. வைஃபை மற்றும் முகவரியைச் சரிபார்க்கவும்.",
)

private val TA: Map<String, String> = mapOf(
    // SL No. column, Load stock, Bills of all days, Delete
    "SL" to "வ.எண்", "Details" to "விவரம்", "Load stock" to "சரக்கு இருப்பு", "What came, sold and is left on each load" to "ஒவ்வொரு சரக்கிலும் வந்தது, விற்றது, மீதம்",
    "Bills · all days" to "பில்கள் · அனைத்து நாட்கள்", "Every bill: edit, delete, print" to "ஒவ்வொரு பில்: திருத்து, நீக்கு, அச்சிடு",
    "🗂 Bills of all days" to "🗂 அனைத்து நாள் பில்கள்", "🗑 Delete" to "🗑 நீக்கு", "🗑 Ask delete" to "🗑 நீக்க கேள்", "✏ Ask edit" to "✏ திருத்த கேள்",
    "Edit asked" to "திருத்த கேட்கப்பட்டது", "Delete asked" to "நீக்க கேட்கப்பட்டது", "Send delete request" to "நீக்க கோரிக்கை அனுப்பு", "Send request" to "கோரிக்கை அனுப்பு",
    "Deleted" to "நீக்கப்பட்டது", "🖨 Print list" to "🖨 பட்டியல் அச்சிடு",
    // sign in + home
    "Gate Krishnan & Son" to "கேட் கிருஷ்ணன் & சன்", "Vegetable POS · Sign in to start" to "காய்கறி POS · தொடங்க உள்நுழையவும்",
    "Username" to "பயனர் பெயர்", "Password" to "கடவுச்சொல்", "Show" to "காட்டு", "Hide" to "மறை", "Sign in" to "உள்நுழை", "Signing in…" to "உள்நுழைகிறது…",
    "Sign out" to "வெளியேறு", "Sign in failed" to "உள்நுழைவு தோல்வி", "Session expired. Sign in again." to "அமர்வு முடிந்தது. மீண்டும் உள்நுழையவும்.",
    "Arrival entry" to "வரவு பதிவு", "Farmer's vegetables received" to "விவசாயி கொண்டு வந்த காய்கறிகள்", "Retail bill" to "சில்லறை பில்",
    "Sell from a farmer's arrival" to "விவசாயி வரவிலிருந்து விற்பனை", "Order bill" to "ஆர்டர் பில்", "Customer order: vegetable, kg, rate" to "வாடிக்கையாளர் ஆர்டர்: காய்கறி, கிலோ, விலை",
    "Payment" to "பணம் செலுத்துதல்", "Money received from a customer" to "வாடிக்கையாளரிடமிருந்து பெற்ற பணம்", "Trays" to "தட்டுகள்",
    "Issue / return: customers and farmers" to "கொடுத்தல் / திருப்புதல்: வாடிக்கையாளர், விவசாயி", "My report" to "என் அறிக்கை", "Today's work: print or view" to "இன்றைய பணி: பார்க்க / அச்சிட",
    "📥 Arrival entry" to "📥 வரவு பதிவு", "📝 Order bill" to "📝 ஆர்டர் பில்", "🥬 Retail bill" to "🥬 சில்லறை பில்", "💰 Payment received" to "💰 பணம் பெறப்பட்டது",
    "🧺 Trays" to "🧺 தட்டுகள்", "📊 My report" to "📊 என் அறிக்கை", "📋 Today's bills" to "📋 இன்றைய பில்கள்",
    "← Home" to "← முகப்பு", "↻ Refresh" to "↻ புதுப்பி", "⚙ Settings" to "⚙ அமைப்புகள்", "Loading…" to "ஏற்றுகிறது…",
    "Printer ready" to "அச்சுப்பொறி தயார்", "Printer: connecting…" to "அச்சுப்பொறி: இணைகிறது…", "No Sunmi printer found on this device" to "இந்த சாதனத்தில் Sunmi அச்சுப்பொறி இல்லை",
    "Printer disconnected" to "அச்சுப்பொறி துண்டிக்கப்பட்டது", "Printer is not connected. Check the Sunmi print service." to "அச்சுப்பொறி இணைக்கப்படவில்லை. Sunmi print service ஐச் சரிபார்க்கவும்.",
    "Report sent to printer" to "அறிக்கை அச்சுக்கு அனுப்பப்பட்டது", "Test sent to printer" to "சோதனை அச்சுக்கு அனுப்பப்பட்டது",
    // retail / order bill
    "Bill No." to "பில் எண்", "Date" to "தேதி", "New" to "புதிய", "Viyabari (customer)" to "வியாபாரி", "+ Add Customer" to "+ வாடிக்கையாளர் சேர்",
    "Type name, shop no. or phone…" to "பெயர், கடை எண் அல்லது போன்…", "CODE" to "குறியீடு", "VEGETABLE NAME" to "காய்கறி", "VEGETABLE" to "காய்கறி",
    "FARMER · LEFT" to "விவசாயி · மீதம்", "KGS." to "கிலோ", "KGS" to "கிலோ", "RATE" to "விலை", "BOXES" to "பெட்டி", "VALUE" to "தொகை",
    "Vegetable…" to "🖼  காய்கறி…", "Pick the vegetable first" to "முதலில் காய்கறி", "No arrival of this vegetable is left" to "இந்த காய்கறி வரவு மீதம் இல்லை",
    "no arrival left" to "வரவு மீதம் இல்லை", "Tap to choose the farmer" to "விவசாயியைத் தேர்வு செய்ய தொடவும்", "Choose the farmer" to "விவசாயியைத் தேர்வு செய்யவும்",
    "Veg. Value" to "காய்கறி மதிப்பு", "Veg. value" to "காய்கறி மதிப்பு", "Old Balance" to "பழைய பாக்கி", "Old balance" to "பழைய பாக்கி", "Less Amount" to "குறைப்பு", "Less amount" to "குறைப்பு",
    "Credit bill (pay later)" to "கடன் பில் (பின்னர் செலுத்த)", "Paid in full" to "முழுவதும் செலுத்தியது", "Part payment" to "பகுதி பணம்", "Paid now" to "இப்போது செலுத்தியது",
    "Bill Amount" to "பில் தொகை", "Bill amount" to "பில் தொகை", "Balance after payment" to "பணம் செலுத்திய பின் பாக்கி", "Clear" to "அழி", "Save" to "சேமி",
    "Save & Print" to "சேமித்து அச்சிடு", "🖨  Save & Print" to "🖨  சேமித்து அச்சிடு", "Save only" to "சேமி மட்டும்", "Saving…" to "சேமிக்கிறது…",
    "Cash" to "ரொக்கம்", "Bank" to "வங்கி", "UPI" to "UPI", "CASH" to "ரொக்கம்", "BANK" to "வங்கி", "OTHER" to "மற்றவை",
    "Tap a Kgs / Rate / Boxes box to type" to "கிலோ / விலை / பெட்டி கட்டத்தைத் தொட்டு தட்டச்சு செய்யவும்", "Clear box" to "அழி", "Next ➜" to "அடுத்து ➜",
    "Typing: Less amount" to "தட்டச்சு: குறைப்பு", "Typing: Collection" to "தட்டச்சு: வசூல்",
    "Today's bills" to "இன்றைய பில்கள்", "BILL / CUSTOMER" to "பில் / வியாபாரி", "BILL" to "பில்", "BALANCE" to "பாக்கி", "🖨 Print" to "🖨 அச்சிடு", "Close" to "மூடு",
    "No bills yet today." to "இன்று இன்னும் பில் இல்லை.", "Cancel" to "ரத்து", "Back" to "பின்", "Search" to "தேடு", "Search vegetable / code / தமிழ்" to "காய்கறி / குறியீடு / தமிழ் தேடு",
    "No vegetables found" to "காய்கறி இல்லை", "in arrivals" to "வரவில்", "58 mm paper" to "58 மிமீ காகிதம்", "80 mm paper" to "80 மிமீ காகிதம்", "✔ 58 mm paper" to "✔ 58 மிமீ காகிதம்", "✔ 80 mm paper" to "✔ 80 மிமீ காகிதம்",
    "Test print" to "சோதனை அச்சு", "Add Customer" to "வாடிக்கையாளர் சேர்", "Name" to "பெயர்", "Mobile (optional)" to "மொபைல் (விருப்பம்)", "Save customer" to "வாடிக்கையாளரைச் சேமி",
    "Phone" to "போன்", "Place" to "இடம்", "Shop no." to "கடை எண்", "Code" to "குறியீடு", "Customer" to "வாடிக்கையாளர்", "Farmer" to "விவசாயி", "Add Farmer" to "விவசாயி சேர்",
    // arrival entry
    "Remarks for the arrival (optional)" to "வரவு குறிப்பு (விருப்பம்)", "Buyer (shop)" to "வாங்குபவர் (கடை)", "Buyer (shop, optional)" to "வாங்குபவர் (விருப்பம்)", "Trays returned" to "திரும்பிய தட்டு", "Submit arrival" to "வரவை அனுப்பு", "Buyer" to "வாங்குபவர்", "Vegetable" to "காய்கறி", "Choose vegetable" to "காய்கறி தேர்வு",
    "Price ₹" to "விலை ₹", "Kg" to "கிலோ", "Kgs" to "கிலோ", "Rate" to "விலை", "Rate ₹/kg" to "விலை ₹/கிலோ", "Good" to "நல்லது", "Average" to "சுமார்", "Poor" to "மோசம்", "Rejected" to "நிராகரிப்பு",
    "Returns" to "திருப்பம்", "Rejected kg" to "நிராகரிப்பு கிலோ", "Remarks" to "குறிப்பு", "+ Add vegetable" to "+ காய்கறி சேர்", "Save as draft" to "வரைவாக சேமி", "Submit only" to "அனுப்பு மட்டும்",
    "🖨  Submit & Print" to "🖨  அனுப்பி அச்சிடு", "Submit arrival" to "வரவை அனுப்பு",
    "Choose the buyer and the farmer once; the next row opens with the same buyer, farmer and quality. One arrival is made for each farmer when you save; the admin approves each and can change the kg and price." to
        "வாங்குபவர், விவசாயியை ஒருமுறை தேர்வு செய்யவும்; அடுத்த வரி அதே வாங்குபவர், விவசாயி, தரத்துடன் திறக்கும். சேமிக்கும்போது ஒவ்வொரு விவசாயிக்கும் ஒரு வரவு உருவாகும்; அட்மின் ஒப்புதல் தந்து கிலோ, விலை மாற்றலாம்.",
    // checks and errors
    "Choose the customer (Viyabari)" to "வியாபாரியைத் தேர்வு செய்யவும்", "Add at least one vegetable" to "குறைந்தது ஒரு காய்கறி சேர்க்கவும்", "Choose the customer" to "வாடிக்கையாளரைத் தேர்வு செய்யவும்",
    "Enter the amount" to "தொகையை உள்ளிடவும்", "Enter the amount paid now (a part payment)" to "செலுத்திய தொகையை உள்ளிடவும் (பகுதி பணம்)", "Enter the kgs for every vegetable" to "ஒவ்வொரு காய்கறிக்கும் கிலோ உள்ளிடவும்",
    "Enter the rate for every vegetable" to "ஒவ்வொரு காய்கறிக்கும் விலை உள்ளிடவும்", "Enter the number of trays" to "தட்டுகளின் எண்ணிக்கையை உள்ளிடவும்", "The less amount is more than the bill" to "குறைப்பு தொகை பில்லை விட அதிகம்",
    "Enter the name" to "பெயரை உள்ளிடவும்", "Could not save" to "சேமிக்க முடியவில்லை", "Could not add" to "சேர்க்க முடியவில்லை", "Could not add customer" to "வாடிக்கையாளரைச் சேர்க்க முடியவில்லை",
    "Could not load" to "ஏற்ற முடியவில்லை", "Could not load today's bills" to "இன்றைய பில்களை ஏற்ற முடியவில்லை", "Could not print" to "அச்சிட முடியவில்லை", "Bad server address" to "சர்வர் முகவரி தவறு",
    // payment + trays
    "Amount received" to "பெற்ற தொகை", "Full due" to "முழு பாக்கி", "Reference (UPI / cheque no.)" to "குறிப்பு எண் (UPI / காசோலை)", "Issue to customer" to "வாடிக்கையாளருக்கு கொடு",
    "Return from customer" to "வாடிக்கையாளரிடமிருந்து திரும்ப", "Issue to farmer" to "விவசாயிக்கு கொடு", "Receive from farmer" to "விவசாயியிடமிருந்து பெறு", "Number of trays" to "தட்டுகளின் எண்ணிக்கை",
    "Note (optional)" to "குறிப்பு (விருப்பம்)", "Mode" to "முறை",
    // report
    "Arrivals" to "வரவுகள்", "Retail bills" to "சில்லறை பில்கள்", "Order bills" to "ஆர்டர் பில்கள்", "Trays out / in" to "தட்டுகள் வெளி / உள்", "Collections" to "வசூல்",
    "ARRIVALS ENTERED" to "பதிவு செய்த வரவுகள்", "RETAIL BILLS" to "சில்லறை பில்கள்", "ORDER BILLS" to "ஆர்டர் பில்கள்", "OTHER BILLS (made elsewhere)" to "மற்ற பில்கள் (வேறிடத்தில்)",
    "TRAYS" to "தட்டுகள்", "COLLECTIONS" to "வசூல்", "None" to "இல்லை", "Not available" to "கிடைக்கவில்லை", "Today" to "இன்று", "(today)" to "(இன்று)", "🖨  Print full report" to "🖨  முழு அறிக்கை அச்சிடு",
    "DAILY REPORT" to "தினசரி அறிக்கை", "ARRIVAL REPORT" to "வரவு அறிக்கை", "RETAIL BILLS REPORT" to "சில்லறை பில் அறிக்கை", "ORDER BILLS REPORT" to "ஆர்டர் பில் அறிக்கை", "BILLS REPORT" to "பில் அறிக்கை",
    "TRAY REPORT" to "தட்டு அறிக்கை", "COLLECTION REPORT" to "வசூல் அறிக்கை", "User" to "பயனர்", "Total" to "மொத்தம்", "Paid" to "செலுத்தியது", "Balance" to "பாக்கி", "Issued" to "கொடுத்தது",
    "Returned / received" to "திரும்பியது / பெற்றது", "Trays issued" to "கொடுத்த தட்டுகள்", "Trays returned" to "திரும்பிய தட்டுகள்", "Other bills" to "மற்ற பில்கள்", "Printed" to "அச்சிட்டது", "Collections" to "வசூல்",
    // slips and bill labels
    "ARRIVAL" to "வரவு", "ARRIVAL (DRAFT)" to "வரவு (வரைவு)", "TRAY ISSUE" to "தட்டு வழங்கல்", "TRAY RETURN" to "தட்டு திரும்பல்", "TRAY RECEIVED" to "தட்டு பெறப்பட்டது", "PAYMENT RECEIPT" to "பணம் பெற்ற ரசீது",
    "Arrival" to "வரவு", "Receipt" to "ரசீது", "Received" to "பெற்றது", "Now with customer" to "இப்போது வாடிக்கையாளரிடம்", "Thank you!" to "நன்றி!", "Thank you! Visit again" to "நன்றி! மீண்டும் வருக",
    "Bill No" to "பில் எண்", "Invoice No" to "பில் எண்", "This Bill Amount" to "இந்த பில் தொகை", "Total Due" to "மொத்த பாக்கி", "Outstanding" to "நிலுவைத் தொகை", "Vegetables" to "காய்கறிகள்", "Kgs." to "கிலோ", "Amount" to "தொகை", "LESS AMOUNT" to "தள்ளுபடி", "Value" to "மதிப்பு", "Cash Received" to "பெற்ற தொகை", "Net Balance" to "நிகர பாக்கி",
    "Issued to customer" to "வாடிக்கையாளருக்கு வழங்கியது", "Returned by customer" to "வாடிக்கையாளர் திருப்பியது", "Sent back to vendor" to "விவசாயிக்கு திருப்பியது",
    "Received from vendor / transport" to "விவசாயியிடமிருந்து பெற்றது", "Transferred to another customer" to "வேறு வாடிக்கையாளருக்கு மாற்றியது", "Transferred from another customer" to "வேறு வாடிக்கையாளரிடமிருந்து மாற்றியது",
    "Damaged" to "சேதம்", "Missing" to "காணவில்லை", "Opening stock" to "தொடக்க இருப்பு",
    "Receive money" to "வரவு வை", "Invoice-wise" to "பில் வாரியாக", "Day collection" to "நாள் வசூல்", "Customer account" to "வாடிக்கையாளர் கணக்கு",
    "Amount received (₹): spread it" to "பெற்ற தொகை: பிரிக்க", "Fill: past balance, then oldest invoice first" to "நிரப்பு: பழைய பாக்கி, பின் பழைய பில்", "Invoice" to "பில்", "Total" to "மொத்தம்", "Owes" to "நிலுவை",
    "Pay now (₹)" to "இப்போது செலுத்த", "Past balance" to "பழைய பாக்கி", "Nothing is owed." to "நிலுவை இல்லை.", "Customer" to "வாடிக்கையாளர்", "New receipt" to "புதிய ரசீது",
    "Still owing on invoices" to "பில்களில் நிலுவை", "Past balance now" to "பழைய பாக்கி இப்போது", "Paid this day" to "இன்று செலுத்தியது", "Collected now ₹" to "இப்போது வசூல் ₹", "Deduction ₹" to "கழிவு ₹", "Left to pay" to "மீதம்",
    "Reference" to "குறிப்பு எண்", "Shop no., name or place" to "கடை எண், பெயர், ஊர்", "No customers found." to "வாடிக்கையாளர் இல்லை.", "Deduction" to "கழிவு", "Deduction (no money)" to "கழிவு (பணம் இல்லை)",
    "Enter what at least one customer paid" to "குறைந்தது ஒருவர் செலுத்தியதை உள்ளிடவும்", "Enter what is paid on at least one invoice or the past balance" to "குறைந்தது ஒரு பில் / பழைய பாக்கிக்கு தொகை உள்ளிடவும்",
    "Opening balance" to "ஆரம்ப நிலுவை", "BILLS AFTER THE OPENING BALANCE, UP TO TODAY" to "தொடக்கத்திற்குப் பின் இன்று வரை பில்கள்", "COLLECTED ON EARLIER DAYS" to "முந்தைய நாட்களில் வசூல்",
    "Nothing collected before today" to "இன்றுக்கு முன் வசூல் இல்லை", "TOTAL OUTSTANDING (before today's collection)" to "மொத்த நிலுவை (இன்றைய வசூலுக்கு முன்)", "Collected today" to "இன்றைய வசூல்", "Deduction today" to "இன்றைய கழிவு",
    "PENDING BALANCE" to "நிலுவை மீதம்", "CUSTOMER ACCOUNT" to "வாடிக்கையாளர் கணக்கு", "Still owing on invoices" to "பில்களில் நிலுவை",
    "Trays pending" to "நிலுவை தட்டுகள்", "Trays given" to "கொடுத்த தட்டுகள்", "Farmer's trays we hold" to "நம்மிடம் உள்ள விவசாயி தட்டுகள்",
    // load invoice, arrival register, retail bill from loads
    "Load invoice" to "சரக்கு பில்", "Arrival register" to "வரவு பதிவேடு", "The paper of a load: farmers, boxes, bags" to "சரக்கு பில்: விவசாயி, பெட்டி, பை", "Every arrival: by farmer, vegetable, customer, boxes" to "அனைத்து வரவுகள்: விவசாயி, காய்கறி, வாடிக்கையாளர், பெட்டி", "Sell from a load: boxes, bags, kg" to "லோடிலிருந்து விற்பனை: பெட்டி, பை, கிலோ", "FARMER · LOAD (LEFT)" to "லோடு · விவசாயி (மீதம்)", "TOT. KG" to "மொத்த கிலோ", "Vegetable first" to "முதலில் காய்கறி", "BOXES" to "பெட்டி", "BAGS" to "பை", "KG" to "கிலோ", "TOTAL KG" to "மொத்த கிலோ", "PRICE" to "விலை", "VALUE" to "தொகை", "CODE" to "குறியீடு", "VEGETABLE NAME" to "காய்கறி", "Load invoice · farmer" to "லோடு · விவசாயி", "Load invoice · farmer…" to "லோடு · விவசாயி…", "No load has this vegetable left" to "இந்த காய்கறி எந்த லோடிலும் மீதம் இல்லை", "Choose the vegetable first" to "முதலில் காய்கறி", "Total kg" to "மொத்த கிலோ", "Trays issued" to "கொடுத்த தட்டு", "Trays returned" to "திரும்பிய தட்டு", "Paid now" to "இப்போது செலுத்தியது", "Balance after collection" to "வசூலுக்குப் பின் பாக்கி", "No customer: billed as CASH BILL and paid in full now." to "வாடிக்கையாளர் இல்லை: CASH BILL ஆக, முழுவதும் இப்போது செலுத்தப்படும்.", "Viyabari (customer) · leave empty for an unknown buyer" to "வியாபாரி · தெரியாத வாங்குபவருக்கு காலியாக விடவும்", "CASH BILL · tap to choose the customer" to "CASH BILL · வாடிக்கையாளரைத் தேர்வு செய்ய தொடவும்", "Tomorrow's load: this bill is dated tomorrow" to "நாளைய லோடு: இந்த பில் நாளைய தேதி", "CREDIT BILLING STOPPED" to "கடன் பில் நிறுத்தப்பட்டது", "HIGH ALERT · stopped buying" to "அவசரம் · வாங்குவதை நிறுத்தியவர்", "Ask the Super Admin" to "சூப்பர் அட்மினிடம் கேள்", "Ask" to "கேள்", "Save changes" to "மாற்றம் சேமி", "🖨  Save changes & Print" to "🖨  மாற்றி அச்சிடு", "Saving…" to "சேமிக்கிறது…", "By farmer (arrival)" to "விவசாயி வாரியாக", "By vegetable" to "காய்கறி வாரியாக", "By customer" to "வாடிக்கையாளர் வாரியாக", "Box statement" to "பெட்டி கணக்கு", "All" to "அனைத்தும்", "Draft" to "வரைவு", "Submitted" to "அனுப்பியது", "Approved" to "ஒப்புதல்", "Billed" to "பில்", "Part billed" to "பகுதி பில்", "Discarded" to "நீக்கியது", "Correction asked" to "திருத்தம் கேட்டவை", "Submit" to "அனுப்பு", "Discard" to "நீக்கு", "Show all vegetables" to "எல்லா காய்கறிகளும்", "Show fewer vegetables" to "குறைவாக காட்டு", "Show fewer" to "குறைவாக", "Clear filters" to "வடிகட்டிகளை நீக்கு", "+ Arrival entry" to "+ வரவு பதிவு", "From" to "முதல்", "To" to "வரை", "Today" to "இன்று", "7 days" to "7 நாள்", "🖨 Print" to "🖨 அச்சிடு", "ARRIVAL NO. · DATE" to "வரவு எண் · தேதி", "VENDOR" to "விவசாயி", "VEGETABLES" to "காய்கறிகள்", "WEIGHT" to "எடை", "SOLD (RETAIL)" to "விற்றது", "LEFT TO SELL" to "மீதம்", "TRAYS ISSUED" to "கொடுத்த தட்டு", "TRAYS RETURNED" to "திரும்பிய தட்டு", "STATUS" to "நிலை", "VEGETABLE" to "காய்கறி", "ARRIVALS · FARMERS" to "வரவுகள் · விவசாயிகள்", "FARMERS" to "விவசாயிகள்", "AVG ₹/KG" to "சராசரி விலை", "BOXES RECEIVED" to "பெற்ற பெட்டிகள்", "BOXES FOR EACH CUSTOMER" to "வாடிக்கையாளர் வாரியாக பெட்டிகள்", "CUSTOMER" to "வாடிக்கையாளர்", "LINES · ARRIVALS · FARMERS" to "வரிகள் · வரவுகள் · விவசாயிகள்", "FARMER" to "விவசாயி", "ISSUED TO CUSTOMERS" to "வாடிக்கையாளருக்கு", "ISSUED TO" to "யாருக்கு", "SOLD (RETAIL BILLS)" to "விற்றவை", "REMAINING" to "மீதம்", "No arrivals for these filters." to "வரவுகள் இல்லை.", "No boxes received in these dates." to "இந்த தேதிகளில் பெட்டிகள் இல்லை.", "No buyer (into stock)" to "வாங்குபவர் இல்லை", "+ New load invoice" to "+ புதிய சரக்கு பில்", "New load invoice" to "புதிய சரக்கு பில்", "Saved" to "சேமித்தவை", "Deleted" to "நீக்கியவை", "Load no." to "சரக்கு எண்", "Vehicle (optional)" to "வாகனம்", "Remarks (optional)" to "குறிப்பு", "QUALITY" to "தரம்", "REMARKS" to "குறிப்பு", "NO." to "எண்", "DATE" to "தேதி", "LOAD" to "சரக்கு", "FARMERS · VEGETABLES" to "விவசாயி · காய்கறி", "BY" to "பதிந்தவர்", "🖨 Save & print" to "🖨 சேமித்து அச்சிடு", "No load invoices in these dates." to "இந்த தேதிகளில் இல்லை.", "Add vegetable" to "காய்கறி சேர்", "Delete" to "நீக்கு", "Close" to "மூடு", "Tomorrow's load" to "நாளைய லோடு", "Last bill" to "கடைசி பில்", "Price" to "விலை", "Bags" to "பை", "Kg" to "கிலோ",
    // number pad, receipt, deduction
    "Typing:" to "தட்டச்சு:", "Done ✓" to "முடிந்தது ✓", "Tap a Code / Kgs / Rate / Boxes box to type" to "குறியீடு / கிலோ / விலை / பெட்டி கட்டத்தைத் தொட்டு தட்டச்சு செய்யவும்",
    "PENDING INVOICES" to "நிலுவை பில்கள்", "TOTAL OUTSTANDING" to "மொத்த நிலுவை", "Paid amount" to "செலுத்திய தொகை", "REMAINING BALANCE" to "மீதி பாக்கி",
    "Deduction ₹ (optional)" to "கழிவு ₹ (விருப்பம்)", "No pending invoices" to "நிலுவை பில்கள் இல்லை",
    "Received + deduction is more than what is owed" to "பெற்றது + கழிவு நிலுவையை விட அதிகம்", "Enter the amount or the deduction" to "தொகை அல்லது கழிவை உள்ளிடவும்",
    "✏ Edit" to "✏ திருத்து", "Edit" to "திருத்து", "Cancel & edit" to "ரத்து செய்து திருத்து", "Reason for the change" to "மாற்ற காரணம்", "Why? (at least 5 letters)" to "ஏன்? (குறைந்தது 5 எழுத்து)",
    "Stop editing" to "திருத்தம் நிறுத்து", "📋 Today's bills" to "📋 இன்றைய பில்கள்", "📋 Arrivals · edit" to "📋 வரவுகள் · திருத்து", "Arrivals" to "வரவுகள்", "No arrivals on this day." to "இந்த நாளில் வரவு இல்லை.",
    "Save correction" to "திருத்தத்தை சேமி", "Name or phone" to "பெயர் அல்லது போன்", "1 farmer" to "1 விவசாயி", "📦 Box report" to "📦 பெட்டி அறிக்கை", "📥 Arrival entry" to "📥 வரவு பதிவு", "BOX REPORT" to "பெட்டி அறிக்கை", "One day" to "ஒரு நாள்", "7 days" to "7 நாள்", "By farmer" to "விவசாயி வாரியாக", "By vegetable" to "காய்கறி வாரியாக",
    "Boxes received" to "வந்த பெட்டி", "Trays returned" to "திரும்பிய தட்டு", "Issued to customers" to "வாடிக்கையாளருக்கு கொடுத்தது", "Boxes remaining" to "மீத பெட்டி", "Kg left" to "மீத கிலோ",
    "BOXES RECEIVED" to "வந்த பெட்டி", "RETURNED" to "திரும்பியது", "ISSUED (SOLD)" to "கொடுத்தது (விற்றது)", "REMAINING" to "மீதம்", "KG ARRIVED" to "வந்த கிலோ", "KG SOLD" to "விற்ற கிலோ", "KG LEFT" to "மீத கிலோ",
    "ARRIVAL · FARMER · VEGETABLE" to "வரவு · விவசாயி · காய்கறி", "VEGETABLE · FARMER" to "காய்கறி · விவசாயி", "No arrivals on these days." to "இந்த நாட்களில் வரவு இல்லை.", "🖨  Print box report" to "🖨  பெட்டி அறிக்கை அச்சிடு", "TOTAL" to "மொத்தம்", "Type name or phone…" to "பெயர் அல்லது போன் தட்டச்சு செய்யவும்…", "Vegetable first" to "முதலில் காய்கறி", "Total kg" to "மொத்த கிலோ", "TOTAL KG" to "மொத்த கிலோ", "Tap a Code / Boxes / Kg per box / Total kg / Rate box to type" to "குறியீடு / பெட்டி / பெட்டிக்கு கிலோ / மொத்த கிலோ / விலை கட்டத்தைத் தொட்டு தட்டச்சு செய்யவும்", "Choose the farmer's arrival" to "விவசாயி வரவைத் தேர்வு செய்", "ARRIVAL · FARMER" to "வரவு · விவசாயி", "ARRIVED" to "வந்தது", "SOLD" to "விற்றது", "LEFT" to "மீதம்", "BOXES LEFT" to "மீத பெட்டி", "approved" to "ஒப்புதல்", "submitted" to "அனுப்பியது", "load" to "லோடு", "Arrival register" to "வரவு பதிவேடு", "editing" to "திருத்துகிறது", "Show all farmers" to "எல்லா விவசாயிகளும்", "Kg per box" to "பெட்டிக்கு கிலோ", "Boxes" to "பெட்டி", "KG/BOX" to "கிலோ/பெட்டி", "Tap a Code / Kg per box / Boxes / Kgs / Rate box to type" to "குறியீடு / பெட்டிக்கு கிலோ / பெட்டி / கிலோ / விலை கட்டத்தைத் தொட்டு தட்டச்சு செய்யவும்", "BILL / SHOP" to "பில் / கடை", "Arrival date" to "வரவு தேதி", "Reason for the change (optional)" to "மாற்ற காரணம் (விருப்பம்)", "Received on this bill" to "இந்த பில்லில் பெற்றது", "The server is not updated for editing bills yet. Ask the admin to update it." to "பில் திருத்த சர்வர் இன்னும் புதுப்பிக்கப்படவில்லை. அட்மினிடம் கேட்கவும்.", "Edit bill" to "பில் திருத்து", "🖨  Save & Print" to "🖨  சேமி & அச்சிடு",
    "Vegetable" to "காய்கறி", "Choose vegetable" to "காய்கறி தேர்வு", "Search vegetable / code / தமிழ்" to "காய்கறி / குறியீடு / தமிழ் தேடு", "Close" to "மூடு",
)
