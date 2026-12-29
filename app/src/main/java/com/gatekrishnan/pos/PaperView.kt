package com.gatekrishnan.pos

import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

/** View: a bill or document exactly as it prints on the Sunmi paper, on the screen, with Print and Share (WhatsApp) — as the iMin app's View. */
class Paper(val title: String, val bitmap: Bitmap, val print: () -> String?)

/** Shows a saved bill as it prints. */
fun PosViewModel.viewReceipt(r: Receipt) { paper = Paper("Bill ${r.invoiceNo}", printer.receiptBitmap(r, paperPx)) { printer.print(r, paperPx, 1) } }

/** Fetches a saved bill and shows it as it prints. */
fun PosViewModel.viewBill(id: String) = viewModelScope.launch {
    try { viewReceipt(api.invoice(id)) } catch (e: Exception) { toast = e.message ?: "Could not open the bill" }
}

/** Shows any document (load invoice, stock, arrival, reports) as it prints. */
fun PosViewModel.viewDoc(title: String, lines: List<RLine>, tall: Boolean = false, logo: Boolean = false) {
    paper = Paper(title, printer.docBitmap(title, lines, paperPx, tall, logo)) { printer.printDoc(title, lines, paperPx, tall, logo) }
}

/** The paper on the screen: zoomed to the screen's height, scrolls; Share sends the picture, Print sends it to the Sunmi printer. */
@Composable
fun PaperDialog(vm: PosViewModel) {
    val p = vm.paper ?: return
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msg by remember(p) { mutableStateOf("") }
    val img = remember(p) { p.bitmap.asImageBitmap() }
    Dialog({ vm.paper = null }, DialogProperties(usePlatformDefaultWidth = false)) {
        Card(Modifier.fillMaxWidth(0.62f).fillMaxHeight(0.94f), shape = RoundedCornerShape(18.dp), colors = CardDefaults.cardColors(containerColor = Color(0xFFE6E9E7))) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr(p.title), Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF0F3D2A))
                    TextButton({ vm.paper = null }) { Text(tr("Close")) }
                }
                Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()), contentAlignment = Alignment.TopCenter) {
                    Image(img, p.title, Modifier.widthIn(max = 460.dp).fillMaxWidth().clip(RoundedCornerShape(4.dp)).background(Color.White), contentScale = ContentScale.FillWidth, filterQuality = FilterQuality.Medium)
                }
                if (msg.isNotBlank()) Text(msg, color = if (msg.startsWith("Sent")) Color(0xFF1B6B45) else Color(0xFFC62828), fontWeight = FontWeight.Medium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton({ shareBitmap(ctx, p.title, p.bitmap)?.let { msg = it } }, Modifier.weight(1f).height(54.dp)) { Text(tr("Share (WhatsApp)"), fontSize = 16.sp) }
                    Button({ scope.launch { msg = p.print() ?: "Sent to the printer" } }, Modifier.weight(2f).height(54.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF6C00))) { Text("🖨  " + tr("Print"), fontSize = 18.sp) }
                }
            }
        }
    }
}

/** The picture to WhatsApp (or any app): kept in the app's cache and handed over by the app's file provider. Returns an error, or null. */
fun shareBitmap(ctx: android.content.Context, title: String, bmp: Bitmap): String? = try {
    val dir = java.io.File(ctx.cacheDir, "share").apply { mkdirs() }
    val f = java.io.File(dir, title.replace(Regex("[^A-Za-z0-9_-]+"), "-").ifBlank { "paper" } + ".png")
    f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".files", f)
    // the picture as clip data too, so the share screen (its preview) and the app chosen may read it
    val send = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri).putExtra(Intent.EXTRA_TEXT, title).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        .apply { clipData = android.content.ClipData.newRawUri(title, uri) }
    ctx.startActivity(Intent.createChooser(send, tr("Share")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION))
    null
} catch (e: Exception) { "Share failed: ${e.message}" }

/** 👁 View and 🖨 Print side by side for a printed list: View shows it as it prints first. */
@Composable
fun PrintView(vm: PosViewModel, title: String, enabled: Boolean = true, lines: () -> List<RLine>) = Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
    OutlinedButton({ vm.viewDoc(title, lines()) }, enabled = enabled) { Text("👁 View") }
    OutlinedButton({ vm.printReport(title, lines()) }, enabled = enabled) { Text("🖨 Print") }
}
