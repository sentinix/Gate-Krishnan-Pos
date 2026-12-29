package com.gatekrishnan.pos

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

@Composable
fun LoginScreen(vm: PosViewModel) {
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var show by remember { mutableStateOf(false) }
    val go = { if (!vm.busy && user.isNotBlank() && pass.isNotEmpty()) vm.signIn(user.trim(), pass) }
    // The web's sign-in page (pages/Login.jsx AuthFrame): on the left Lord Murugan's picture with the KK logo, the shop's Tamil name and the technology partner;
    // on the right the language and the sign-in card. It scrolls, and moves up above the keyboard, so the password box and Sign in stay in view.
    Row(Modifier.fillMaxSize()) {
        Box(Modifier.weight(5f).fillMaxHeight()) {
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.murugan), null, Modifier.fillMaxSize(),
                contentScale = androidx.compose.ui.layout.ContentScale.Crop, alignment = Alignment.TopCenter)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color(0x59000000), 0.22f to Color.Transparent, 0.5f to Color.Transparent, 1f to Color(0xCC000000))))
            Column(Modifier.fillMaxSize().padding(28.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.kk_logo_web), null,
                        Modifier.size(96.dp).clip(RoundedCornerShape(12.dp)).background(Color.White), contentScale = androidx.compose.ui.layout.ContentScale.Fit)
                    Spacer(Modifier.width(14.dp))
                    Text("ஸ்ரீ திருத்தணி முருகன் துணை", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, style = shadow)
                }
                Spacer(Modifier.weight(1f))
                // the shop's Tamil name only, as the owner asked
                Text("கேட் கிருஷ்ணன் & கோ", Modifier.clip(RoundedCornerShape(14.dp)).background(Color(0x99000000)).padding(horizontal = 18.dp, vertical = 14.dp),
                    color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold, style = shadow)
                Spacer(Modifier.height(20.dp))
                // the technology partner: a badge that stands out over the picture (gold edge, large name)
                Column(Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Color(0xEB0A1E3C), Color(0xEB280A46)))).border(2.dp, Gold, RoundedCornerShape(14.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text("★ " + tr("Technology partner").uppercase(), color = Gold, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                    Text("Sentinix Tech Solutions Private Limited", Modifier.padding(top = 4.dp), fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 25.sp,
                        style = androidx.compose.ui.text.TextStyle(brush = Brush.horizontalGradient(listOf(Color.White, Color(0xFFFFE082)))))
                    Text(androidx.compose.ui.text.buildAnnotatedString {
                        append("a brand of "); pushStyle(androidx.compose.ui.text.SpanStyle(color = Color.White, fontWeight = FontWeight.Bold)); append("Thill AI Academy (OPC) Private Limited"); pop()
                    }, Modifier.padding(top = 3.dp), color = Color(0xD9FFFFFF), fontSize = 13.sp)
                }
            }
        }
    BoxWithConstraints(Modifier.weight(7f).fillMaxHeight().background(Color(0xFFF4F7F2))) {
    val h = maxHeight
    Box(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState())) {
    Column(Modifier.fillMaxWidth().heightIn(min = h).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopEnd) { LangToggle() }
        Spacer(Modifier.height(12.dp))
        Card(Modifier.widthIn(max = 520.dp).fillMaxWidth(), shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = Color.White), elevation = CardDefaults.cardElevation(2.dp)) {
            Column(Modifier.padding(horizontal = 32.dp, vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Column {
                    Text(tr("Sign in"), fontSize = 28.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Text(tr("Use the username and password your administrator gave you."), fontSize = 15.sp, color = Color.Gray)
                }
                if (vm.error.isNotEmpty()) Text(vm.error, color = MaterialTheme.colorScheme.error, fontSize = 16.sp)
                OutlinedTextField(user, { user = it }, label = { Text(tr("Username")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = androidx.compose.ui.text.input.ImeAction.Next))
                OutlinedTextField(pass, { pass = it }, label = { Text(tr("Password")) }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (show) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        Text(tr(if (show) "Hide" else "Show"), Modifier.clip(RoundedCornerShape(8.dp)).clickable { show = !show }.padding(horizontal = 12.dp, vertical = 8.dp),
                            color = MaterialTheme.colorScheme.primary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { go() }))
                Button({ go() }, enabled = !vm.busy && user.isNotBlank() && pass.isNotEmpty(), modifier = Modifier.fillMaxWidth().height(58.dp)) {
                    Text(tr(if (vm.busy) "Signing in…" else "Sign in"), fontSize = 20.sp)
                }
                Text(tr("Forgot your password? Ask your administrator to reset it from the Users screen."), fontSize = 14.sp, color = Color.Gray)
            }
        }
    }
    } }
    }
}

private val Gold = Color(0xFFF5C542)
private val shadow = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(Color(0xB3000000), androidx.compose.ui.geometry.Offset(0f, 1f), 4f))
