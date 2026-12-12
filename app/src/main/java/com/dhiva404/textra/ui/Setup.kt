package com.dhiva404.textra.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import com.dhiva404.textra.input.*
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun describe(r: InjectionResult?) = when (r) {
    null -> "No test run yet"
    InjectionResult.Success -> "Android/Shizuku reported the gesture as completed. This does not prove the foreground app reacted."
    is InjectionResult.Unsupported -> "Unsupported: ${r.reason}"
    is InjectionResult.Failed -> "Failed: ${r.reason}"
}
private fun yn(b: Boolean) = if (b) "yes" else "no"

private fun copy(ctx: Context, label: String, text: String) =
    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText(label, text))

// =================================================================== Input engine status
@Composable
fun InputStatusScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val last by app.executor.lastResult.collectAsState()
    val a11y by TextraAccessibilityService.connected.collectAsState()
    var pending by remember { mutableStateOf(false) }
    ScreenScaffold("Input engine status", onBack, banner = true) {
        key(tick) {
            val active = app.engine.active()
            GlassCard { SectionTitle("Active backend"); Text(if (active.isAvailable()) active.name else "None connected"); Muted("Shizuku is preferred when connected (real multi-pointer stream); otherwise the accessibility gesture backend is used.") }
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
            SectionTitle("Enable the accessibility backend")
            StatusRow("TEXTRA accessibility service", a11y)
            Muted("TEXTRA uses Android's accessibility gesture API to perform taps and swipes you configure, to receive only the keys you bound, and to learn which app is in front. It does not read screen content, passwords or typed text. You can turn it off any time.")
            Button(onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open Accessibility settings") }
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
            Muted("Not verified on every device: some games and secure screens ignore injected touches.")
        }
        OutlinedButton(onClick = { go("shizuku") }, Modifier.fillMaxWidth()) { Text("Shizuku setup") }
        OutlinedButton(onClick = { go("adb") }, Modifier.fillMaxWidth()) { Text("ADB setup") }
        OutlinedButton(onClick = { go("diagnostics") }, Modifier.fillMaxWidth()) { Text("Mapping diagnostics") }
    }
}

private fun Int.sp() = androidx.compose.ui.unit.TextUnit(this.toFloat(), androidx.compose.ui.unit.TextUnitType.Sp)

// =================================================================== Shizuku setup
@Composable
fun ShizukuSetupScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(ShizukuState.NOT_INSTALLED) }
    var uid by remember { mutableIntStateOf(-1) }
    var connected by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { state = ShizukuHelper.state(ctx); uid = ShizukuHelper.serverUid(); connected = app.engine.shizuku.isAvailable(); delay(1000) } }
    ScreenScaffold("Shizuku setup", onBack) {
        GlassCard {
            SectionTitle("Status")
            StatusRow("Shizuku installed", state != ShizukuState.NOT_INSTALLED)
            StatusRow("Shizuku running", state == ShizukuState.NO_PERMISSION || state == ShizukuState.READY, if (uid == 2000) "started via ADB (shell)" else if (uid == 0) "started as root" else "")
            StatusRow("TEXTRA authorized", state == ShizukuState.READY)
            StatusRow("TEXTRA input service connected", connected)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = state == ShizukuState.NO_PERMISSION, onClick = { ShizukuHelper.requestPermission() }) { Text("Authorize") }
                Button(enabled = state == ShizukuState.READY && !connected, onClick = { scope.launch { msg = if (app.engine.shizuku.connect()) "Connected" else "Connect failed: ${app.engine.shizuku.lastError}" } }) { Text("Connect") }
                OutlinedButton(enabled = connected, onClick = { scope.launch { app.engine.shizuku.disconnect(); msg = "Disconnected" } }) { Text("Disconnect") }
            }
            msg?.let { Muted(it) }
            if (state == ShizukuState.NOT_INSTALLED) OutlinedButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Get Shizuku") }
            else OutlinedButton(onClick = { ctx.packageManager.getLaunchIntentForPackage(ShizukuHelper.PACKAGE)?.let { ctx.startActivity(it) } }) { Text("Open Shizuku") }
        }
        GlassCard {
            SectionTitle("Steps")
            listOf(
                "A. Wireless debugging: Settings → Developer options → Wireless debugging → on (connect to Wi-Fi first).",
                "B. Pairing code: inside Wireless debugging choose “Pair device with pairing code”, then enter it in Shizuku's notification/pairing screen.",
                "C. ADB authorization: accept the “Allow wireless debugging?” prompt for your network.",
                "D. Shizuku startup: in the Shizuku app tap “Start via Wireless debugging”. Wait until it says it is running. (Rooted devices may start it as root; TEXTRA never needs root.)",
                "E. TEXTRA authorization: come back here and press Authorize, then accept Shizuku's permission dialog.",
                "F. Connection test: press Connect, then use Test tap / Test 2-finger on Input status.",
            ).forEach { Text(it, fontSize = 13.sp()) }
        }
        GlassCard {
            SectionTitle("Troubleshooting")
            listOf(
                "Shizuku stops after reboot or Wi-Fi change: start it again (wireless debugging needs Wi-Fi on most devices).",
                "“Authorize” does nothing: Shizuku must be running first; check its notification.",
                "Connect fails or injection is rejected: some Android versions/OEMs block hidden input APIs even for shell. Use the accessibility backend instead; TEXTRA will report exactly what failed.",
                "Touches reach the game but it ignores them: some games filter injected input. TEXTRA does not try to bypass that.",
            ).forEach { Muted("• $it") }
            Muted("TEXTRA never runs shell commands silently. It only asks Shizuku to start its own small touch-injection service after you press Connect.")
        }
    }
}

// =================================================================== ADB setup
@Composable
fun AdbSetupScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    var dev by remember { mutableStateOf(false) }; var adb by remember { mutableStateOf(false) }; var wifi by remember { mutableStateOf(false) }
    var shizuku by remember { mutableStateOf(ShizukuState.NOT_INSTALLED) }; var uid by remember { mutableIntStateOf(-1) }
    LaunchedEffect(Unit) { while (true) {
        val cr = ctx.contentResolver
        dev = Settings.Global.getInt(cr, Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 0) == 1
        adb = Settings.Global.getInt(cr, Settings.Global.ADB_ENABLED, 0) == 1
        wifi = Settings.Global.getInt(cr, "adb_wifi_enabled", 0) == 1
        shizuku = ShizukuHelper.state(ctx); uid = ShizukuHelper.serverUid(); delay(1500)
    } }
    val cmd = "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"
    ScreenScaffold("ADB setup", onBack) {
        GlassCard {
            SectionTitle("Status")
            StatusRow("Developer options", dev); StatusRow("USB debugging", adb); StatusRow("Wireless debugging", wifi, if (Build.VERSION.SDK_INT < 30) "Wireless debugging needs Android 11+; use the USB command below" else "")
            StatusRow("ADB-authorized Shizuku", uid == 2000, if (uid == 2000) "Shizuku is running with ADB (shell) rights" else "Shizuku not started through ADB")
            StatusRow("Input backend (ADB)", app.engine.adb.isAvailable())
            Muted("TEXTRA does not embed its own ADB client. “ADB activation” means starting Shizuku through ADB so TEXTRA can use it; multi-touch is then injected as ONE pointer stream by the Shizuku service, never as separate adb tap commands.")
            Button(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text("Open Developer options") }
        }
        GlassCard {
            SectionTitle("With a computer (USB)")
            Text("1. Enable USB debugging and connect the phone.\n2. Run this once per boot:", fontSize = 13.sp())
            Text(cmd, fontWeight = FontWeight.Bold, fontSize = 12.sp())
            OutlinedButton(onClick = { copy(ctx, "adb", cmd) }) { Text("Copy command") }
            Muted("TEXTRA only displays this command; you run it yourself.")
        }
        GlassCard {
            SectionTitle("Without a computer (Android 11+)")
            Muted("Use the Shizuku app's “Start via Wireless debugging” (pairing code flow). See Shizuku setup for the exact steps.")
            Button(onClick = { go("shizuku") }) { Text("Shizuku setup") }
        }
        GlassCard {
            SectionTitle("Troubleshooting")
            listOf("Pairing code prompt disappears: keep the Wireless debugging pairing dialog open while typing the code in Shizuku's notification.",
                "“Device offline”: toggle Wireless debugging off/on and re-pair.",
                "Works until reboot: ADB-started services stop on reboot; start again.").forEach { Muted("• $it") }
        }
    }
}

// =================================================================== Permissions
@Composable
fun PermissionsScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    var overlay by remember { mutableStateOf(false) }
    val a11y by TextraAccessibilityService.connected.collectAsState()
    var notif by remember { mutableStateOf(true) }
    var shizuku by remember { mutableStateOf(ShizukuState.NOT_INSTALLED) }
    LaunchedEffect(Unit) { while (true) {
        overlay = OverlayController.canDraw(ctx)
        notif = Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED
        shizuku = ShizukuHelper.state(ctx); delay(1000)
    } }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    ScreenScaffold("Permissions", onBack) {
        Muted("TEXTRA asks only for what each feature needs, and explains first. Nothing is requested at install time.")
        GlassCard {
            StatusRow("Display over other apps", overlay)
            Muted("Draws the small floating controls and the crosshair above your game.")
            if (!overlay) Button(onClick = { ctx.startActivity(OverlayController.permissionIntent(ctx)) }) { Text("Grant") }
        }
        GlassCard {
            StatusRow("Accessibility service", a11y)
            Muted("Performs your configured taps/swipes, receives only the keys you bound, and reads the foreground app's package name. No screen content, passwords or typed text.")
            OutlinedButton(onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) { Text("Open settings") }
        }
        GlassCard {
            StatusRow("Notifications", notif)
            Muted("Android shows a notification while floating controls run, so you can always stop them.")
            if (!notif) Button(onClick = { if (Build.VERSION.SDK_INT >= 33) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }) { Text("Allow") }
        }
        GlassCard {
            StatusRow("Shizuku authorization", shizuku == ShizukuState.READY, shizuku.name.lowercase().replace('_', ' '))
            Muted("Optional. Enables true multi-pointer input. No root required.")
            OutlinedButton(onClick = { go("shizuku") }) { Text("Shizuku setup") }
        }
        GlassCard {
            SectionTitle("Not requested")
            Muted("Contacts, location, microphone, camera, storage, SMS, the list of all installed apps (games are found through a narrow launcher query), usage access, device admin or root.")
        }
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
    val fg by TextraAccessibilityService.foreground.collectAsState()
    val report = key(tick) {
        val s = app.executor.screenSize(); val c = app.engine.active().getCapabilities()
        buildString {
            appendLine("TEXTRA ${com.dhiva404.textra.BuildConfig.VERSION_NAME} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) • ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Screen: ${s.widthPx}x${s.heightPx} (${if (s.widthPx > s.heightPx) "landscape" else "portrait"})")
            appendLine("Active backend: ${app.engine.active().name} available=${app.engine.active().isAvailable()}")
            appendLine("Capabilities: tap=${c.canTap} swipe=${c.canSwipe} continuous=${c.canContinuousTouch} multi=${c.canMultiTouch} maxPointers=${c.maxSimultaneousPointers}")
            appendLine("Mapping running: $running")
            appendLine("Loaded profile: ${loaded?.profile?.name ?: "none"} (${loaded?.elements?.size ?: 0} elements, ${loaded?.keys?.size ?: 0} keys, ${loaded?.mouse?.size ?: 0} mouse)")
            appendLine("Foreground package (accessibility): ${fg.ifBlank { "unknown" }}")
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
