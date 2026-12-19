package com.dhiva404.textra.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.BuildConfig
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(onDone: (onboardingDone: Boolean) -> Unit) {
    val app = appOf()
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        a.animateTo(1f, tween(900))
        delay(300)
        onDone(app.settings.current().onboardingDone)
    }
    Box(Modifier.fillMaxSize().background(Bg), Alignment.Center) {
        // soft brand glow behind the mark
        Canvas(Modifier.size(340.dp).alpha(a.value)) {
            drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Accent.copy(alpha = 0.22f), Color.Transparent)))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.alpha(a.value).scale(0.85f + 0.15f * a.value)) {
            TextraLogo(120.dp)
            Spacer(Modifier.height(22.dp))
            Text("TEXTRA", fontSize = 36.sp, fontWeight = FontWeight.Black, letterSpacing = 8.sp,
                style = androidx.compose.ui.text.TextStyle(brush = androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.White, Accent, Indigo))))
            Spacer(Modifier.height(6.dp))
            Text("ULTIMATE GAMING CONTROL CENTER", color = TextMuted, fontSize = 11.sp, letterSpacing = 2.sp)
        }
        Text("by Dhiva 404", Modifier.align(Alignment.BottomCenter).padding(bottom = 48.dp).alpha(a.value), color = TextMuted, fontSize = 12.sp, letterSpacing = 1.sp)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun OnboardingScreen(onFinish: () -> Unit) {
    val pager = rememberPagerState { 3 }
    val scope = rememberCoroutineScope()
    val titles = listOf("Design your controls", "Floating controls, your rules", "Private and honest")
    val texts = listOf(
        "Place buttons, sticks and gestures on a canvas. Positions are saved as percentages so layouts follow your screen size and rotation.",
        "Controls float over your game only when you start them, with a permission you grant and can revoke. TEXTRA asks for just two things: overlay and activation.",
        "Everything stays on your device. TEXTRA tells you plainly when a backend can't do something, and never pretends an input worked.",
    )
    val a = MaterialTheme.colorScheme.primary; val b = MaterialTheme.colorScheme.secondary
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        HorizontalPager(pager, Modifier.weight(1f)) { page ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center, modifier = Modifier.fillMaxSize()) {
                Canvas(Modifier.size(220.dp)) {
                    val w = size.width; val h = size.height
                    when (page) {
                        0 -> { // layout canvas with stick + buttons
                            drawRoundRect(a.copy(alpha = .4f), Offset(0f, h * .15f), Size(w, h * .7f), CornerRadius(24f), style = Stroke(4f))
                            drawCircle(a, h * .17f, Offset(w * .25f, h * .6f), style = Stroke(5f)); drawCircle(a, h * .07f, Offset(w * .25f, h * .6f))
                            drawCircle(b, h * .08f, Offset(w * .78f, h * .5f), style = Stroke(5f)); drawCircle(b, h * .08f, Offset(w * .62f, h * .68f), style = Stroke(5f))
                        }
                        1 -> { // phone with floating bubble
                            drawRoundRect(a.copy(alpha = .5f), Offset(w * .28f, 0f), Size(w * .44f, h), CornerRadius(30f), style = Stroke(5f))
                            drawCircle(b, 26f, Offset(w * .36f, h * .3f)); drawCircle(a, 22f, Offset(w * .6f, h * .55f), style = Stroke(5f))
                            drawCircle(a, 16f, Offset(w * .45f, h * .75f))
                        }
                        else -> { // shield
                            val p = androidx.compose.ui.graphics.Path().apply {
                                moveTo(w * .5f, 0f); lineTo(w * .88f, h * .15f); lineTo(w * .82f, h * .62f); lineTo(w * .5f, h); lineTo(w * .18f, h * .62f); lineTo(w * .12f, h * .15f); close()
                            }
                            drawPath(p, a, style = Stroke(6f)); drawLine(b, Offset(w * .35f, h * .5f), Offset(w * .47f, h * .62f), 10f); drawLine(b, Offset(w * .47f, h * .62f), Offset(w * .68f, h * .36f), 10f)
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text(titles[page], fontSize = 22.sp, fontWeight = FontWeight.Bold, color = a, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(texts[page], textAlign = TextAlign.Center, color = Color(0xFFC5D3E0))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(3) { i -> Box(Modifier.size(if (i == pager.currentPage) 12.dp else 8.dp).background(if (i == pager.currentPage) a else Color(0xFF334155), CircleShape)) }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = onFinish) { Text("Skip") }
            Button(onClick = { if (pager.currentPage < 2) scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } else onFinish() }) {
                Text(if (pager.currentPage < 2) "Next" else "Get started")
            }
        }
    }
}

@Composable
fun SettingsScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val app = appOf()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val s by rememberSettings()
    val ent by rememberEntitlement()
    val privacyReq by app.ads.privacyOptionsRequired.collectAsState()
    ScreenScaffold("Settings", onBack) {
        GlassCard {
            SectionTitle("Theme")
            Themes.forEach { t ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = s.themeId == t.id, onClick = { if (t.pro && !ent.isPro) go("premium") else scope.launch { app.settings.setTheme(t.id) } })
                    Text(t.name, Modifier.weight(1f)); if (t.pro) ProBadge()
                }
            }
        }
        GlassCard {
            SectionTitle("Mapping")
            SwitchRow("Map inside the safe area (avoid camera cut-out)", s.useSafeArea) { v -> scope.launch { app.settings.setUseSafeArea(v) } }
            Muted("Off (default): 0-100% means the full physical screen, which matches how games place their buttons.")
            SwitchRow("Hide controls when the game is not in front", s.autoHideOutsideGame) { v -> scope.launch { app.settings.setAutoHide(v) } }
            SwitchRow("Start floating controls when a game with a profile opens", s.autoStartOnGame) { v -> scope.launch { app.settings.setAutoStartOnGame(v) } }
            Muted("Uses the overlay permission and TEXTRA\u2019s activation (the app in front is read through Shizuku, package name only). Off by default.")
            SwitchRow("Game bar (swipe in from the screen edge)", s.gameBarEnabled) { v -> scope.launch { app.settings.setGameBar(v) } }
            SwitchRow("Game bar on the right edge", s.gameBarRight, enabled = s.gameBarEnabled) { v -> scope.launch { app.settings.setGameBarRight(v) } }
            Muted("While a game is open with TEXTRA controls on, swipe in from the edge to open quick tools: edit keymap, RAM / FPS / CPU, brightness, volume, show touches and more.")
            SwitchRow("Do Not Disturb while a profile game is open", s.dndInGame) { v ->
                if (v && !app.tracker.dndAllowed()) ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                else scope.launch { app.settings.setDndInGame(v) }
            }
            Muted(if (app.tracker.dndAllowed()) "Notification-policy access granted. Your previous mode is restored when you leave the game." else "Turning this on opens Android's settings where you allow TEXTRA to change Do Not Disturb. Come back and switch it on again.")
        }
        GlassCard {
            SectionTitle("Mapping button colour")
            Muted("Colour of new mapping buttons. A single button's colour is set in its own settings: in the app (Studio) or in the game (game bar > Edit keymap > gear).")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.dhiva404.textra.domain.ButtonColors.all.forEach { c ->
                    androidx.compose.material3.Surface(
                        Modifier.size(34.dp).clip(androidx.compose.foundation.shape.CircleShape).clickable { scope.launch { app.settings.setButtonColor(c) } }
                            .border(if (s.buttonColor == c) 3.dp else 1.dp, if (s.buttonColor == c) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color(0x44FFFFFF), androidx.compose.foundation.shape.CircleShape),
                        color = androidx.compose.ui.graphics.Color(c),
                    ) {}
                }
            }
        }
        var showTrouble by remember { mutableStateOf(false) }
        GlassCard {
            Row(Modifier.fillMaxWidth().clickable { showTrouble = !showTrouble }, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    SectionTitle("Troubleshooting")
                    Muted("Touch handling is automatic. Only open this if support asks you to.")
                }
                Text(if (showTrouble) "Hide" else "Show", color = Accent)
            }
            if (showTrouble) {
            SwitchRow("Anchor finger (keeps the game's joystick alive)", s.anchorTouch) { v -> scope.launch { app.settings.setAnchorTouch(v) } }
            Muted("ON (recommended): while you play, TEXTRA keeps one invisible finger parked inside the game, at the top of the screen. Its taps then never start a new touch gesture, so the game does not drop your joystick. If something at that spot reacts, pick another spot below.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Top centre", "Top left", "Top right", "Bottom corner").forEachIndexed { i, label ->
                    FilterChip(s.anchorPos == i, { scope.launch { app.settings.setAnchorPos(i) } }, label = { Text(label, fontSize = 12.sp) })
                }
            }
            SwitchRow("Merge taps into my real touches (experimental)", s.mergeTouch) { v -> scope.launch { app.settings.setMergeTouch(v) } }
            Muted("OFF (recommended): TEXTRA's taps are a separate touch stream next to your own fingers, so the game's joystick keeps working while a Repeat Tap runs. ON mixes them into one stream: on Android 15 / HyperOS this made the system drop the game's touch events (joystick froze).")
                    }
        }
        GlassCard {
            SectionTitle("Ads & privacy")
            Muted(if (ent.isPro) "No ads with PRO." else "Free plan shows a banner ad on some screens. Ads never appear while mapping is running.")
            if (privacyReq) OutlinedButton(onClick = { ctx.findActivity()?.let { app.ads.showPrivacyOptions(it) } }) { Text("Ad privacy choices") }
            OutlinedButton(onClick = { go("privacy") }) { Text("Privacy policy") }
        }
        GlassCard {
            SectionTitle("Setup")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { go("activation") }) { Text("Activation") }
                OutlinedButton(onClick = { go("input_status") }) { Text("Input status") }
            }
        }
    }
}

@Composable
fun PrivacyScreen(onBack: () -> Unit) = ScreenScaffold("Privacy policy", onBack) {
    listOf(
        "Local first" to "Your profiles, bindings and settings are stored only on your device. There is no account and no TEXTRA server.",
        "Permissions" to "TEXTRA asks for only two things: \u201cDisplay over other apps\u201d (to draw the floating controls) and activation through Shizuku (to inject the touches you configure). There is no accessibility service and no notification prompt.",
        "Overlay" to "Floating controls and the crosshair are drawn with the “Display over other apps” permission you grant. They never capture touches outside their own small windows.",
        "Shizuku" to "TEXTRA asks Shizuku to start a small service that (1) injects the touch events you configure, (2) reads the package name of the app in front (read-only, to show or hide your controls) and (3) toggles the \u201cShow touches\u201d / \u201cPointer location\u201d developer overlays when you switch them on in Settings. It never reads screen content and runs no other commands.",
        "Advertising" to "Free users see Google AdMob ads. Before ads are requested, Google's consent form is shown where required. AdMob may use the advertising ID. PRO removes ads.",
        "Purchases" to "Subscriptions are processed by Google Play. TEXTRA only receives purchase status from Google Play.",
        "Network" to "Besides ads and billing, TEXTRA contacts the internet only when you press “Measure connection latency” (a TCP connection to one.one.one.one:443).",
        "Games & fair play" to "TEXTRA does not bypass anti-cheat, root your device or hide itself. Some games forbid overlays or automated input; you are responsible for following each game's rules.",
        "Contact" to "Developer: Dhiva 404.",
    ).forEach { (t, b) -> GlassCard { Text(t, fontWeight = FontWeight.Bold); Text(b, fontSize = 13.sp) } }
}

@Composable
fun AboutScreen(onBack: () -> Unit) = ScreenScaffold("About TEXTRA", onBack) {
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TextraLogo(64.dp)
            Column { Text("TEXTRA", fontWeight = FontWeight.Black, fontSize = 22.sp); Text("Ultimate Gaming Control Center", color = MaterialTheme.colorScheme.secondary) }
        }
        Text("Developer: Dhiva 404"); Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
    }
    GlassCard {
        SectionTitle("What TEXTRA does and doesn't do")
        listOf("Maps on-screen controls (and the mouse capture pad) to touch actions through one shared engine.",
            "Reports honestly when a device or backend can't do something (for example simultaneous multi-touch).",
            "Sensitivity values scale TEXTRA's own mapped movement; they don't change system or in-game sensitivity.",
            "It doesn't boost FPS, overclock hardware, reduce touch latency or improve network ping.",
            "No root, no anti-cheat bypass.").forEach { Muted("• $it") }
    }
    GlassCard { SectionTitle("Open-source components"); Muted("Jetpack Compose, Room, DataStore, Kotlin Coroutines, Google Play Billing, Google Mobile Ads & UMP, Shizuku API, LSPosed HiddenApiBypass.") }
}
