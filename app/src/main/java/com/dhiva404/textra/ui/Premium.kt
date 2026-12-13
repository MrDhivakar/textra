package com.dhiva404.textra.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.BuildConfig
import com.dhiva404.textra.billing.BillingUi
import com.dhiva404.textra.domain.EntitlementSource
import com.dhiva404.textra.domain.Plan
import kotlinx.coroutines.launch

fun Context.findActivity(): Activity? { var c = this; while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }

private val Rows = listOf(
    Triple("Game library & profiles", "3 profiles", "Up to 100"),
    Triple("Mapping Studio", "Basic (12 elements)", "Advanced (80 elements)"),
    Triple("Floating controls", "Basic", "Full"),
    Triple("Multi-target / sequences", "2 targets", "Up to 10 targets"),
    Triple("Sensitivity presets", "Built-in", "Custom presets"),
    Triple("Joystick customization", "Dead zone, sensitivity", "+ smoothing, max displacement, return-to-centre"),
    Triple("Crosshair designer", "Dot, circle, cross", "All shapes + saved presets"),
    Triple("Auto tap scripts", "3 scripts", "Up to 50 scripts"),
    Triple("Live HUD over games", "-", "RAM, battery, temp, refresh rate"),
    Triple("Themes", "TEXTRA Neon", "Premium themes"),
    Triple("Advertisements", "Banner ads", "None"),
)

@Composable
fun PremiumScreen(onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val ent by rememberEntitlement()
    val ui by app.billing.ui.collectAsState()
    val msg by app.billing.message.collectAsState()
    val s by rememberSettings()
    LaunchedEffect(Unit) { app.billing.start() }

    ScreenScaffold("My Account", onBack) {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextraLogo(72.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(shape = androidx.compose.foundation.shape.RoundedCornerShape(50), color = DeepGreen) {
                        Text(if (ent.isPro) "TEXTRA PRO" else "TEXTRA Free", Modifier.padding(horizontal = 14.dp, vertical = 5.dp), color = Mint, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                    Text(if (ent.isPro) "Thank you for supporting TEXTRA." else "Buy premium to get more features.", color = TextMuted, fontSize = 16.sp)
                    Muted(when (ent.source) {
                        EntitlementSource.PLAY_VERIFIED -> "Verified with Google Play"
                        EntitlementSource.PLAY_CACHED -> "Verified earlier; Google Play could not be reached (offline grace period)"
                        EntitlementSource.DEBUG -> "Debug entitlement (debug builds only)"
                        EntitlementSource.NONE -> "No active subscription"
                    })
                }
            }
        }
        GlassCard {
            SectionTitle("Compare plans")
            Row { Text("", Modifier.weight(1.1f)); Text("FREE", Modifier.weight(1f), fontWeight = FontWeight.Bold); Text("PRO", Modifier.weight(1f), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.secondary) }
            Rows.forEach { (f, free, pro) ->
                Row(Modifier.padding(vertical = 4.dp)) {
                    Text(f, Modifier.weight(1.1f), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(free, Modifier.weight(1f), fontSize = 12.sp); Text(pro, Modifier.weight(1f), fontSize = 12.sp)
                }
                HorizontalDivider(color = androidx.compose.ui.graphics.Color(0x22FFFFFF))
            }
            Muted("PRO Monthly and PRO Yearly include the same features; yearly is billed annually.")
        }
        when (val u = ui) {
            BillingUi.Loading -> LoadingState("Loading plans from Google Play…")
            is BillingUi.Unavailable -> ErrorState(u.reason) { app.billing.start() }
            is BillingUi.Ready -> u.offers.forEach { o ->
                GlassCard {
                    Text(if (o.plan == Plan.PRO_YEARLY) "PRO Yearly" else "PRO Monthly", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(o.formattedPrice + "  /  " + periodLabel(o.billingPeriod), fontSize = 18.sp)
                    Rows.forEach { (f, _, pro) -> if (pro != "-") Text("●  $f: $pro", fontSize = 15.sp, color = TextMuted) }
                    Muted("Price shown by Google Play for your account. Renews automatically until cancelled.")
                    val owned = ent.isPro && ent.plan == o.plan
                    GradientButton(if (owned) "Current plan" else "Subscribe", enabled = !owned) { ctx.findActivity()?.let { app.billing.launchPurchase(it, o.productId) } }
                }
            }
        }
        msg?.let { Text(it, color = MaterialTheme.colorScheme.secondary); LaunchedEffect(it) { kotlinx.coroutines.delay(4000); app.billing.clearMessage() } }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { app.billing.restore() }) { Text("Restore purchases") }
            OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Manage / cancel") }
        }
        if (!ent.isPro && app.ads.rewardedAvailable) OutlinedButton(onClick = {
            ctx.findActivity()?.let { a -> app.ads.showRewarded(a) { app.billing.reevaluate() } }
        }) { Text("Support TEXTRA: watch a short ad (optional)") }
        if (BuildConfig.ALLOW_DEBUG_ENTITLEMENT) GlassCard {
            SectionTitle("Debug build only")
            SwitchRow("Local test entitlement (never in release)", s.debugPro) { v -> scope.launch { app.settings.setDebugPro(v); app.billing.reevaluate() } }
        }
        Muted("Purchases are handled by Google Play Billing. PRO is only unlocked after Google Play reports an active, acknowledged purchase.")
    }
}

private fun periodLabel(iso: String) = when (iso) { "P1M" -> "month"; "P1Y" -> "year"; "P1W" -> "week"; else -> iso }
