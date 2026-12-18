package com.dhiva404.textra.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import com.dhiva404.textra.input.*
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun describe(r: InjectionResult?) = when (r) {
    null -> "No test run yet"
    InjectionResult.Success -> "The system reported the gesture as completed. This does not prove the foreground app reacted."
    is InjectionResult.Unsupported -> "Unsupported: ${r.reason}"
    is InjectionResult.Failed -> "Failed: ${r.reason}"
}
private fun hint(r: InjectionResult?): String? =
    if (r is InjectionResult.Failed && r.reason.contains("rejected", ignoreCase = true))
        "Xiaomi / HyperOS: Settings > Additional settings > Developer options > turn on \"USB debugging (Security settings)\" (needs a SIM / Mi account), then test again." else null
private fun yn(b: Boolean) = if (b) "yes" else "no"

private fun copy(ctx: Context, label: String, text: String) =
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))

private fun Int.sp() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

private fun open(ctx: Context, intent: Intent) { runCatching { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }

// =================================================================== Activation (permission #2 of 2)
/**
 * TEXTRA asks for exactly two things: "Display over other apps" (asked on first launch) and this activation.
 * Activation = Shizuku is running (started over wireless debugging / ADB) and authorizes TEXTRA's small touch-input service.
 */
@Composable
fun ActivationScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(ShizukuState.NOT_INSTALLED) }
    var connected by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf(false) }
    var writeOk by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            state = ShizukuHelper.state(ctx); connected = app.engine.shizuku.isAvailable(); overlay = OverlayController.canDraw(ctx); writeOk = Settings.System.canWrite(ctx)
            delay(1000)
        }
    }
    // Authorized but the input service is not up yet: try ONCE per state change (no retry spam).
    LaunchedEffect(state) {
        if (state == ShizukuState.READY && !app.engine.shizuku.isAvailable() && !app.settings.current().activationOff) {
            msg = if (app.engine.shizuku.connect()) "Connected" else "Connect failed: ${app.engine.shizuku.lastError}"
        }
    }
    ScreenScaffold("Activation", onBack) {
        GlassCard {
            SectionTitle("Status")
            StatusRow("Display over other apps", overlay, if (overlay) "Granted" else "Needed for the floating controls")
            StatusRow("Activation", connected, if (connected) "TEXTRA is connected" else when (state) {
                ShizukuState.NOT_INSTALLED -> "Shizuku is not installed"
                ShizukuState.NOT_RUNNING -> "Shizuku is installed but not running"
                ShizukuState.NO_PERMISSION -> "Shizuku is running - authorize TEXTRA"
                ShizukuState.READY -> "Starting TEXTRA's input service..."
            })
            if (!overlay) GradientButton("Grant overlay permission") { open(ctx, OverlayController.permissionIntent(ctx)) }
            StatusRow("Modify system settings", writeOk, if (writeOk) "Granted (brightness slider, orientation lock)" else "Optional: needed for the game bar brightness slider and orientation lock")
            if (!writeOk) GradientButton("Allow modify system settings") {
                open(ctx, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")))
            }
        }
        GlassCard {
            Text("Start via Shizuku", fontSize = 22.sp(), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Muted("You can perform activation using Shizuku to run this system application.")
            val label = when (state) {
                ShizukuState.NOT_INSTALLED -> "Get Shizuku"
                ShizukuState.NOT_RUNNING -> "Open Shizuku"
                ShizukuState.NO_PERMISSION -> "Authorize"
                ShizukuState.READY -> if (connected) "Connected" else "Start"
            }
            GradientButton(label, enabled = !(state == ShizukuState.READY && connected)) {
                when (state) {
                    ShizukuState.NOT_INSTALLED -> open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
                    ShizukuState.NOT_RUNNING -> ctx.packageManager.getLaunchIntentForPackage(ShizukuHelper.PACKAGE)?.let { open(ctx, it) }
                    ShizukuState.NO_PERMISSION -> ShizukuHelper.requestPermission()
                    ShizukuState.READY -> scope.launch { app.settings.setActivationOff(false); msg = if (app.engine.shizuku.connect()) "Connected" else "Connect failed: ${app.engine.shizuku.lastError}" }
                }
            }
            msg?.let { m -> Muted(m); if (m.startsWith("Connect failed")) OutlinedButton(onClick = { copy(ctx, "TEXTRA error", m) }) { Text("Copy error") } }
            if (connected) OutlinedButton(onClick = { scope.launch { app.settings.setActivationOff(true); app.engine.shizuku.disconnect(); msg = "Disconnected" } }) { Text("Disconnect") }
        }
        GlassCard {
            Text("Start via Wireless Debugging", fontSize = 22.sp(), fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Muted("On Android 11 or newer, you can enable Wireless debugging and start directly from your device, without connecting to a computer.")
            Muted("Please check the step-by-step guide first.")
            GradientButton("Instructions") { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/guide/setup/"))) }
            GradientButton("Pairing") { open(ctx, Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)) }
            GradientButton("Start") {
                val i = ctx.packageManager.getLaunchIntentForPackage(ShizukuHelper.PACKAGE)
                if (i != null) { open(ctx, i) } else { msg = "Install Shizuku first (button above)." }
            }
            Muted("Steps: 1) Developer options > Wireless debugging > on (Wi-Fi needed). 2) Pairing: choose \"Pair device with pairing code\" and type the code in Shizuku's notification. 3) In Shizuku tap \"Start via Wireless debugging\". 4) Come back here and press Authorize, then Start.")
            Muted("Shizuku stops after a reboot; start it again the same way. TEXTRA never runs commands silently and does not need root.")
        }
    }
}

// =================================================================== Input engine status
@Composable
fun InputStatusScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val app = appOf()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val last by app.executor.lastResult.collectAsState()
    var pending by remember { mutableStateOf(false) }
    var monitor by remember { mutableStateOf("checking...") }
    LaunchedEffect(tick) { monitor = app.engine.shizuku.monitorReport() }
    ScreenScaffold("Input engine status", onBack, banner = true) {
        Muted("Device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}  |  Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
        key(tick) {
            val active = app.engine.active()
            GlassCard { SectionTitle("Active backend"); Text(if (active.isAvailable()) active.name else "None connected - activate TEXTRA first"); Muted("Touch input is injected through the Shizuku service as one real multi-pointer stream.") }
            app.engine.backends.forEach { b ->
                val c = b.getCapabilities()
                GlassCard {
                    StatusRow(b.name, b.isAvailable(), if (b.isAvailable()) "available" else "not available")
                    Text("Tap ${yn(c.canTap)} • Swipe ${yn(c.canSwipe)} • Continuous touch ${yn(c.canContinuousTouch)}", fontSize = 13.sp())
                    Text("Multi-touch ${yn(c.canMultiTouch)} (max pointers: ${c.maxSimultaneousPointers})", fontSize = 13.sp())
                    Muted(c.notes)
                }
            }
        }
        GlassCard {
            SectionTitle("Finger monitor")
            Muted("Lets TEXTRA see the fingers you keep on the game (its own joystick, camera) so a repeat tap does not cancel them. It must say \"running\". Hold a finger on the screen: \"real fingers seen\" must become 1.")
            val okMon = monitor.startsWith("running")
            Text(monitor, fontSize = 13.sp(), color = if (okMon) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
        }
        GlassCard {
            SectionTitle("Capture input log")
            Muted("For the joystick problem: 1) open the game, hold the repeat button and move the joystick until it cuts (about 10 s), 2) come back here at once, 3) press Capture, then Copy and send me the text. The first list must NOT be empty.")
            var logText by remember { mutableStateOf("") }
            val ctxLog = androidx.compose.ui.platform.LocalContext.current
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { scope.launch { logText = "capturing..."; logText = app.engine.shizuku.inputLog() } }) { Text("Capture") }
                OutlinedButton(enabled = logText.length > 20, onClick = {
                    val cm = ctxLog.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("TEXTRA input log", logText))
                }) { Text("Copy") }
            }
            if (logText.isNotEmpty()) Text(logText.take(9000), fontSize = 10.sp(), fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, color = TextMuted)
        }
        GlassCard {
            SectionTitle("Test injection")
            Muted("Starts after 3 seconds so you can switch to another app. Results below come straight from the backend; failures are shown as failures.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !pending, onClick = { pending = true; scope.launch { delay(3000); app.executor.trigger("test", MappingAction.Tap(NormPoint(0.5f, 0.5f))).join(); pending = false } }) { Text("Test tap") }
                Button(enabled = !pending, onClick = { pending = true; scope.launch { delay(3000)
                    app.executor.trigger("test", MappingAction.MultiTarget(listOf(Target(NormPoint(0.3f, 0.5f), holdMs = 300), Target(NormPoint(0.7f, 0.5f), holdMs = 300)))).join(); pending = false } }) { Text("Test 2-finger") }
            }
            Text(describe(last), color = if (last is InjectionResult.Success) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
            hint(last)?.let { Muted(it) }
            Muted("Not verified on every device: some games and secure screens ignore injected touches.")
        }
        OutlinedButton(onClick = { go("activation") }, Modifier.fillMaxWidth()) { Text("Activation") }
        OutlinedButton(onClick = { go("diagnostics") }, Modifier.fillMaxWidth()) { Text("Mapping diagnostics") }
    }
}

// =================================================================== Mapping diagnostics
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val loaded by app.runtime.loaded.collectAsState()
    val running by app.runtime.running.collectAsState()
    val last by app.executor.lastResult.collectAsState()
    val fg by ForegroundMonitor.foreground.collectAsState()
    val report = key(tick) {
        val s = app.executor.screenSize(); val c = app.engine.active().getCapabilities()
        buildString {
            appendLine("TEXTRA ${com.dhiva404.textra.BuildConfig.VERSION_NAME} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Screen: ${s.widthPx}x${s.heightPx} (${if (s.widthPx > s.heightPx) "landscape" else "portrait"})")
            appendLine("Active backend: ${app.engine.active().name} available=${app.engine.active().isAvailable()}")
            appendLine("Capabilities: tap=${c.canTap} swipe=${c.canSwipe} continuous=${c.canContinuousTouch} multi=${c.canMultiTouch} maxPointers=${c.maxSimultaneousPointers}")
            appendLine("Mapping running: $running")
            appendLine("Loaded profile: ${loaded?.profile?.name ?: "none"} (${loaded?.elements?.size ?: 0} elements, ${loaded?.keys?.size ?: 0} keys, ${loaded?.mouse?.size ?: 0} mouse)")
            appendLine("Foreground package (Shizuku): ${fg.ifBlank { "unknown" }}")
            appendLine("Last injection: ${describe(last)}")
            append("Overlay permission: ${OverlayController.canDraw(ctx)}")
        }
    }
    ScreenScaffold("Mapping diagnostics", onBack) {
        GlassCard { Text(report, fontSize = 12.sp()) }
        Button(onClick = { copy(ctx, "TEXTRA diagnostics", report) }) { Text("Copy report") }
        Muted("The report contains no personal data other than device model and the package name of the app in front.")
    }
}
