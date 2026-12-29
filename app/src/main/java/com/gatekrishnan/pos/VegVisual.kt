package com.gatekrishnan.pos

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.sp

/**
 * The picture on a vegetable tile: the vegetable master's own picture (set on the web: Masters → Vegetables), its thumbnail everywhere and the
 * full picture on big tiles. No picture there: the box is left empty.
 */
/** The vegetable master's pictures: thumbnails of every vegetable (loaded with the vegetables), and full pictures fetched when a big tile shows them,
 *  kept on the device (by vegetable and when its picture was set) so they are fetched once. */
object VegPics {
    val thumbs = mutableStateMapOf<String, ImageBitmap>()
    val full = mutableStateMapOf<String, ImageBitmap>()
    /** The thumbnail list has been asked for (loaded, or failed): a vegetable with a picture but no thumbnail then shows its full picture. */
    var thumbsDone by androidx.compose.runtime.mutableStateOf(false)
    private val asked = HashSet<String>()
    var api: Api? = null
    var dir: java.io.File? = null

    fun decode(dataUrl: String): ImageBitmap? = try {
        val b = android.util.Base64.decode(dataUrl.substringAfter(','), android.util.Base64.DEFAULT)
        android.graphics.BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
    } catch (_: Exception) { null }

    /** Thumbnails of every vegetable; a vegetable whose picture was taken off loses it. */
    suspend fun loadThumbs(items: List<Item>) {
        val a = api ?: return
        val got = try { a.itemThumbs() } catch (_: Exception) { thumbsDone = true; return }
        val decoded = withContext(Dispatchers.Default) { got.mapNotNull { (id, url) -> decode(url)?.let { id to it } }.toMap() }
        thumbs.keys.filter { it !in decoded }.forEach { thumbs.remove(it) }
        thumbs.putAll(decoded)
        val live = items.associate { it.id to it.imageAt }
        full.keys.filter { (live[it] ?: 0L) == 0L }.forEach { full.remove(it) }
        asked.clear(); thumbsDone = true
    }

    /** The full picture of a vegetable: from the device when kept, else from the server (then kept). */
    suspend fun loadFull(item: Item) {
        if (item.imageAt <= 0 || !asked.add(item.id + "|" + item.imageAt)) return
        val f = dir?.let { java.io.File(it, "${item.id}_${item.imageAt}.txt") }
        val url = withContext(Dispatchers.IO) { if (f != null && f.exists()) f.readText() else null } ?: (try { api?.itemImage(item.id) } catch (_: Exception) { null }).orEmpty()
        if (url.isBlank()) return
        if (f != null && !f.exists()) withContext(Dispatchers.IO) { try { f.parentFile?.mkdirs(); f.parentFile?.listFiles { x -> x.name.startsWith(item.id + "_") }?.forEach { it.delete() }; f.writeText(url) } catch (_: Exception) {} }
        withContext(Dispatchers.Default) { decode(url) }?.let { full[item.id] = it }
    }
}

/** big: a large tile (the picture picker): the full picture is fetched; small ones use the thumbnail. */
@Composable
fun VegImage(item: Item, modifier: Modifier = Modifier, emojiSize: Int = 56) {
    val big = emojiSize >= 40
    // a big tile fetches the full picture; a small box uses the thumbnail, and the full picture when no thumbnail came (it is kept on the device)
    if (item.imageAt > 0 && (big || (VegPics.thumbsDone && VegPics.thumbs[item.id] == null))) LaunchedEffect(item.id, item.imageAt) { VegPics.loadFull(item) }
    val pic = (if (big) VegPics.full[item.id] else null) ?: VegPics.thumbs[item.id] ?: VegPics.full[item.id]
    if (pic != null) {
        Image(pic, item.title, modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        return
    }
    // no picture in the vegetable master: the box stays empty (no emoji or letter)
    Box(modifier.fillMaxSize().background(Color(0xFFF1F3F1)))
}

/** A small vegetable picture beside a name in lists (register, load invoice): nothing when the vegetable is not known. */
@Composable
fun VegThumb(vm: PosViewModel, itemId: String, size: androidx.compose.ui.unit.Dp = androidx.compose.ui.unit.Dp(36f)) {
    val it = vm.items.firstOrNull { x -> x.id == itemId } ?: return
    Box(Modifier.size(size).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp))) { VegImage(it, emojiSize = (size.value * 0.55f).toInt()) }
}
