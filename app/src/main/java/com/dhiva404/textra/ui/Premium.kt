package com.dhiva404.textra.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.BuildConfig
import com.dhiva404.textra.billing.BillingUi
import com.dhiva404.textra.domain.Entitlement
import com.dhiva404.textra.domain.EntitlementSource
import com.dhiva404.textra.domain.Limits
import com.dhiva404.textra.domain.Plan
import com.dhiva404.textra.domain.tier
import kotlinx.coroutines.launch

fun Context.findActivity(): Activity? { var c = this; while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }; return null }

private fun ms(v: Long) = if (v == 0L) "0.1ms" else "${v}ms"

/** The feature list of one plan, built from the real limits so the text can never disagree with the app. */
private fun bullets(plan: Plan): List<String> {
    val e = Entitlement(plan)
    val paid = plan != Plan.FREE
    return buildList {
        add(if (paid) "Using the app without ads" else "Ads in the app, banner and rewarded")
        add(if (paid) "Play without credits (unlimited)" else "Playing costs credits (Balance 1 / Competitive 5 per minute)")
        add(if (paid) "Key mapping export / import" else "No key mapping export / import")
        add("Sensitivity feature (maximum ${"%.1f".format(Limits.sensMax(e))})")
        add("${ms(Limits.tapIntervalRange(e).first)} interval and ${ms(Limits.tapDurationRange(e).first)} duration features")
        add(if (paid) "Opacity (visible) feature in Key Mapping" else "Fixed button opacity")
        add("Up to ${Limits.maxElements(e)} buttons per profile, ${Limits.maxProfiles(e)} profiles")
        add("Up to ${Limits.maxTargets(e)} targets per multi-target button")
        add("Up to ${Limits.maxScripts(e)} auto tap scripts")
        add(if (Limits.cloneApps(e)) "Account space: clone up to ${Limits.maxClones(e)} apps (several accounts, no logout)" else "No account space (app cloning)")
        add(if (Limits.macroRecord(e)) "Macro Record feature" else "No Macro Record")
        add(if (Limits.advancedJoystick(e)) "Advanced joystick: smoothing, return to centre, max displacement" else "Basic joystick")
        add(if (Limits.liveHud(e)) "All crosshairs and the live RAM / FPS / CPU monitor" else "Basic crosshair")
        if (paid) add("Unlocking upcoming features")
    }
}

/** One plan, drawn like the reference: flat dark card, big title, price, dotted feature list, mint pill button. */
@Composable
private fun PlanCard(title: String, price: String, features: List<String>, button: String?, buttonEnabled: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Panel).padding(horizontal = 24.dp, vertical = 26.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(price, fontSize = 22.sp)
        Spacer(Modifier.height(14.dp))
        features.forEach {
            Row(Modifier.padding(vertical = 7.dp, horizontal = 6.dp), verticalAlignment = Alignment.Top) {
                Text("●", color = Color(0xFFB8C4C5), fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp, end = 18.dp))
                Text(it, fontSize = 18.sp, color = Color(0xFFB8C4C5))
            }
        }
        if (button != null) {
            Spacer(Modifier.height(18.dp))
            GradientButton(button, Modifier.fillMaxWidth().height(66.dp), enabled = buttonEnabled, onClick = onClick)
        }
    }
}

private val Tiers = listOf(Plan.ELITE to "TEXTRA Elite", Plan.PLUS to "TEXTRA Plus", Plan.STARTER to "TEXTRA Starter")

@Composable
fun PremiumScreen(onBack: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val ent by rememberEntitlement()
    val ui by app.billing.ui.collectAsState()
    val msg by app.billing.message.collectAsState()
    val s by rememberSettings()
    var userId by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { app.billing.start(); userId = app.settings.ensureUserId() }

    ScreenScaffold("My Account", onBack) {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                TextraLogo(64.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(if (userId.isBlank()) "user" else "user-$userId", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Mint)
                    Text(if (ent.isPro) "Premium ${Tiers.firstOrNull { it.first == ent.tier }?.second?.removePrefix("TEXTRA ") ?: ""}. Thank you for supporting TEXTRA." else "Buy premium to get more features.", color = TextMuted, fontSize = 16.sp)
                    Muted(when (ent.source) {
                        EntitlementSource.PLAY_VERIFIED -> "Verified with Google Play"
                        EntitlementSource.PLAY_CACHED -> "Verified earlier; Google Play could not be reached (offline grace period)"
                        EntitlementSource.DEBUG -> "Debug entitlement (debug builds only)"
                        EntitlementSource.NONE -> "No active plan"
                    })
                }
            }
        }

        val offers = (ui as? BillingUi.Ready)?.offers.orEmpty()
        if (ui is BillingUi.Loading) LoadingState("Loading plans from Google Play…")
        (ui as? BillingUi.Unavailable)?.let { ErrorState(it.reason) { app.billing.start() } }

        Tiers.forEach { (plan, title) ->
            val offer = offers.firstOrNull { it.plan == plan }
            val owned = ent.isPro && ent.tier == plan
            PlanCard(
                title, offer?.let { it.formattedPrice + "/" + periodLabel(it.billingPeriod) } ?: "Price shown by Google Play", bullets(plan),
                if (owned) "Current plan" else "Get Premium ${title.removePrefix("TEXTRA ")}", !owned && offer != null,
            ) { offer?.let { o -> ctx.findActivity()?.let { app.billing.launchPurchase(it, o.productId) } } }
        }
        PlanCard("TEXTRA Free", "Free", bullets(Plan.FREE), if (!ent.isPro) "Current plan" else null, false) {}
        msg?.let { Text(it, color = MaterialTheme.colorScheme.secondary); LaunchedEffect(it) { kotlinx.coroutines.delay(4000); app.billing.clearMessage() } }
        Text("Refunds are not available after a premium purchase.", color = TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { app.billing.restore() }) { Text("Restore purchases") }
            OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/account/subscriptions")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Manage / cancel") }
        }
        if (BuildConfig.ALLOW_DEBUG_ENTITLEMENT) GlassCard {
            SectionTitle("Debug build only")
            SwitchRow("Local test entitlement = Elite (never in release)", s.debugPro) { v -> scope.launch { app.settings.setDebugPro(v); app.billing.reevaluate() } }
        }
        Spacer(Modifier.height(90.dp))
    }
}

private fun periodLabel(iso: String) = when (iso) { "P1M" -> "1 month"; "P3M" -> "3 months"; "P1Y" -> "year"; "P1W" -> "week"; "" -> "permanent"; else -> iso }
