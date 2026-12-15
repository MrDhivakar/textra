package com.dhiva404.textra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dhiva404.textra.domain.Credits
import com.dhiva404.textra.domain.Plan
import com.dhiva404.textra.domain.PlayMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** "Credit 3 / 100  [+ Add]" with a progress bar. Premium plans play without credits. */
@Composable
fun CreditCard(onAdd: () -> Unit) {
    val s by rememberSettings()
    val ent by rememberEntitlement()
    var info by remember { mutableStateOf(false) }
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (ent.isPro) "Plan" else "Credit", Modifier.weight(1f), color = TextMuted, fontSize = 18.sp)
            Icon(Icons.Default.Info, "Info", tint = TextMuted, modifier = Modifier.size(26.dp).clickable { info = true })
        }
        if (ent.isPro) {
            Text(when (ent.tier) { Plan.ELITE -> "Premium Elite"; Plan.PLUS -> "Premium Plus"; Plan.STARTER -> "Premium Starter"; else -> "Premium" }, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Muted("No credits needed. Play as long as you like.")
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${s.credits}", fontSize = 44.sp, fontWeight = FontWeight.Bold)
                Text(" / ${Credits.MAX}", fontSize = 44.sp, color = TextMuted)
                Spacer(Modifier.weight(1f))
                Surface(shape = RoundedCornerShape(50), color = DeepGreen, modifier = Modifier.clickable { onAdd() }) {
                    Row(Modifier.padding(horizontal = 22.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.Add, null, tint = Mint); Text("Add", color = Mint, fontSize = 18.sp)
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(24.dp), contentAlignment = Alignment.CenterStart) {
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(50)).background(Color(0xFF2A3335)))
                Box(Modifier.fillMaxWidth(((s.credits.toFloat() / Credits.MAX).coerceIn(0.03f, 1f))).height(10.dp).clip(RoundedCornerShape(50)).background(Mint))
            }
        }
    }
    if (info) AlertDialog(
        onDismissRequest = { info = false }, containerColor = Panel,
        confirmButton = { TextButton(onClick = { info = false }) { Text("OK") } },
        title = { Text("Credits") },
        text = { Text("Free plan: while mapping is running in a game it costs credits every minute (Balance 1, Competitive 5). Recharge by waiting ${Credits.WAIT_SECONDS} seconds or watching an ad. Premium plans never use credits.") },
    )
}

/** "Recharge your Credits by waiting 15 seconds or watching an ad to receive 5 Credits." */
@Composable
fun RechargeDialog(onDismiss: () -> Unit) {
    val app = appOf()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var wait by remember { mutableIntStateOf(-1) }          // -1 = idle, otherwise seconds left
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(wait) {
        if (wait > 0) { delay(1000); wait-- }
        else if (wait == 0) { app.settings.addCredits(Credits.RECHARGE); msg = "+${Credits.RECHARGE} credits added"; wait = -1 }
    }
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp)).background(Panel).padding(26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Recharge Credits", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text("Recharge your Credits by waiting ${Credits.WAIT_SECONDS} seconds or watching an ad to receive ${Credits.RECHARGE} Credits.", color = TextMuted, fontSize = 17.sp)
            GradientButton("Watch Ads (+${Credits.RECHARGE} Credit)", Modifier.fillMaxWidth()) {
                val a = ctx.findActivity()
                val shown = a != null && app.ads.showRewarded(a) { scope.launch { app.settings.addCredits(Credits.RECHARGE); msg = "+${Credits.RECHARGE} credits added" } }
                if (!shown) msg = "No ad is ready yet. You can wait ${Credits.WAIT_SECONDS} seconds instead."
            }
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).border(2.dp, Color(0xFF3A4547), RoundedCornerShape(50))
                    .clickable(enabled = wait < 0) { wait = Credits.WAIT_SECONDS }.padding(vertical = 16.dp),
                contentAlignment = Alignment.Center,
            ) { Text(if (wait < 0) "Wait ${Credits.WAIT_SECONDS} seconds (+${Credits.RECHARGE} Credit)" else "Please wait…  ${wait}s", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (wait < 0) Color.White else TextMuted) }
            msg?.let { Text(it, color = Mint, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth()) }
            TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Close") }
        }
    }
}

/** Competitive / Balance cards of the start sheet. */
@Composable
fun PlayModeCards(selected: PlayMode, premium: Boolean, onPick: (PlayMode) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        PlayMode.values().forEach { m ->
            val on = m == selected
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(26.dp)).background(if (on) Color(0xFF173A31) else Panel)
                    .border(if (on) 2.dp else 0.dp, if (on) DeepGreen else Color.Transparent, RoundedCornerShape(26.dp))
                    .clickable { onPick(m) }.padding(vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(Modifier.size(64.dp).clip(CircleShape).background(if (on) Mint else Color.Transparent).border(3.dp, if (on) Mint else Color(0xFF6C7778), CircleShape), contentAlignment = Alignment.Center) {
                    Icon(if (m == PlayMode.COMPETITIVE) Icons.Default.Star else Icons.Default.PlayArrow, null, tint = if (on) Color.Black else Color(0xFF9AA8A9), modifier = Modifier.size(34.dp))
                }
                Text(m.label, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = if (on) Color.White else Color(0xFFB0BDBE))
                Surface(shape = RoundedCornerShape(50), color = Mint) {
                    Text(if (premium) "Unlimited" else "${m.costPerMinute} Credits", Modifier.padding(horizontal = 14.dp, vertical = 4.dp), color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                }
                Muted(m.hint)
            }
        }
    }
}
