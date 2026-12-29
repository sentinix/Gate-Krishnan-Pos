package com.gatekrishnan.pos

import androidx.compose.ui.focus.onFocusChanged

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * The on-screen number pad, the same one the retail bill uses, for every number box in the app.
 * A number box (PadField) is tapped to become the target; the pad docked at the bottom of the screen types into it.
 */
class PadTarget(val id: Any, val label: String, val pattern: Regex, val allowDot: Boolean, val read: () -> String, val write: (String) -> Unit)

class PadState { var target by mutableStateOf<PadTarget?>(null); var view: android.view.View? = null }

val LocalPad = staticCompositionLocalOf<PadState?> { null }

private val Orange = Color(0xFFEF6C00)
private val Field = Color(0xFFF4FAF6)

/** A number box typed with the on-screen pad (no Android keyboard). Looks like an outlined text box with its label on top. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PadField(label: String, value: String, modifier: Modifier = Modifier, pattern: Regex, allowDot: Boolean, onPick: (() -> Unit)? = null, onChange: (String) -> Unit) {
    val pad = LocalPad.current
    // Inside a pop-up dialog (its own window) the pad docked under the screen would be hidden behind it: the box takes the number keyboard there instead.
    val here = androidx.compose.ui.platform.LocalView.current
    if (pad == null || (pad.view != null && pad.view!!.rootView !== here.rootView)) {
        androidx.compose.material3.OutlinedTextField(value, { v -> if (v.isEmpty() || pattern.matches(v)) onChange(v) }, if (onPick == null) modifier else modifier.onFocusChanged { if (it.isFocused) onPick() }, singleLine = true, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            textStyle = androidx.compose.ui.text.TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = androidx.compose.ui.text.style.TextAlign.End),
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = if (allowDot) androidx.compose.ui.text.input.KeyboardType.Decimal else androidx.compose.ui.text.input.KeyboardType.Number, autoCorrectEnabled = false))
        return
    }
    val id = remember { Any() }
    val cur = rememberUpdatedState(value)
    val change = rememberUpdatedState(onChange)
    val active = pad?.target?.id == id
    val bring = remember { BringIntoViewRequester() }
    DisposableEffect(pad, id) { onDispose { if (pad?.target?.id == id) pad.target = null } }
    LaunchedEffect(active) { if (active) { delay(150); bring.bringIntoView() } }
    Box(modifier.bringIntoViewRequester(bring).heightIn(min = 56.dp).clip(RoundedCornerShape(6.dp)).background(if (active) Color(0xFFFFF3E0) else Field)
        .border(if (active) 2.5.dp else 1.dp, if (active) Orange else Color(0xFF8A9A90), RoundedCornerShape(6.dp))
        .clickable { onPick?.invoke(); pad?.target = PadTarget(id, label, pattern, allowDot, { cur.value }, { change.value(it) }) }
        .padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(label, Modifier.align(Alignment.TopStart), fontSize = 11.sp, color = if (active) Orange else Color(0xFF55655B), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, Modifier.align(Alignment.BottomEnd).padding(top = 14.dp), fontSize = 19.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** The pad docked at the bottom of a screen; shows only while a number box is chosen. */
@Composable
fun DockedPad(pad: PadState) {
    val t = pad.target ?: return
    fun press(k: String) {
        val cur = t.read()
        val next = when (k) {
            "⌫" -> cur.dropLast(1)
            "." -> if (!t.allowDot || cur.contains('.')) cur else if (cur.isEmpty()) "0." else "$cur."
            else -> cur + k
        }
        if (next.isEmpty() || t.pattern.matches(next)) t.write(next)
    }
    Column(Modifier.fillMaxWidth().background(Color.White).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(tr("Typing:") + " " + tr(t.label), fontSize = 14.sp, color = Orange, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { listOf("1", "2", "3", "4", "5", "6", "7", "⌫").forEach { k -> Key(k, Modifier.weight(1f)) { press(k) } } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("8", "9", "0", ".").forEach { k -> Key(k, Modifier.weight(1f), enabled = k != "." || t.allowDot) { press(k) } }
            Key("Clear box", Modifier.weight(1.3f), bg = Color(0xFFFFE0DD)) { t.write("") }
            Key("Done ✓", Modifier.weight(1.7f), bg = Orange, fg = Color.White) { pad.target = null }
        }
    }
}

@Composable
private fun Key(t: String, modifier: Modifier, enabled: Boolean = true, bg: Color = Color(0xFFE6F2EA), fg: Color = Color.Black, onClick: () -> Unit) =
    Box(modifier.height(50.dp).clip(RoundedCornerShape(10.dp)).background(if (enabled) bg else Color(0xFFF0F0F0)).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(t, fontSize = 21.sp, fontWeight = FontWeight.Medium, color = if (enabled) fg else Color.LightGray)
    }

/** Pull down from the top of a screen to load everything again (vegetables, arrivals, customers, farmers, the screen's own lists). */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PullRefresh(refreshing: Boolean, onRefresh: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(isRefreshing = refreshing, onRefresh = onRefresh, modifier = modifier) { content() }
