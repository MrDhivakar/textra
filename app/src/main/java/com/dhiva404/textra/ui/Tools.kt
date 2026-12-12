package com.dhiva404.textra.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.overlay.CrosshairView
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket

@Composable
fun ToolsScreen(go: (String) -> Unit) {
    ScreenScaffold("Tools", banner = true) {
        listOf(
            Triple("Floating overlay", "Floating buttons, joystick and quick actions over your game", "overlay"),
            Triple("Sensitivity Studio", "TEXTRA's own mapping sensitivity and presets", "sensitivity"),
            Triple("Keyboard mapping", "Bind physical keys to your controls", "keyboard"),
            Triple("Mouse mapping", "Mouse buttons, wheel and look", "mouse"),
            Triple("Crosshair designer", "Custom crosshair overlay", "crosshair"),
            Triple("Performance monitor", "Real RAM, battery, thermal, network data", "performance"),
            Triple("Input engine status", "Backends, capabilities and diagnostics", "input_status"),
            Triple("Permissions", "What TEXTRA asks for and why", "permissions"),
        ).forEach { (t, d, r) ->
            GlassCard(Modifier.clickable { go(r) }) { Text(t, fontWeight = FontWeight.Bold); Muted(d) }
        }
    }
}

/** Active-profile plumbing shared by per-profile screens. */
@Composable
fun rememberProfiles(): Triple<List<MappingProfile>, Long, (Long) -> Unit> {
    val app = appOf()
    val scope = rememberCoroutineScope()
    val profiles by app.profiles.observe().collectAsState(initial = emptyList<MappingProfile>())
    val s by rememberSettings()
    val active = if (profiles.any { it.id == s.activeProfileId }) s.activeProfileId else profiles.firstOrNull()?.id ?: 0L
    return Triple(profiles, active) { id -> scope.launch { app.settings.setActiveProfile(id) } }
}

// =================================================================== Floating overlay manager
@Composable
fun OverlayManagerScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val (profiles, active, pick) = rememberProfiles()
    val st by OverlayController.state.collectAsState()
    val s by rememberSettings()
    var canDraw by remember { mutableStateOf(OverlayController.canDraw(ctx)) }
    var explain by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { while (true) { canDraw = OverlayController.canDraw(ctx); delay(1000) } }
    val notif = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    ScreenScaffold("Floating overlay", onBack, banner = true) {
        GlassCard {
            SectionTitle("Permission")
            StatusRow("Display over other apps", canDraw, if (canDraw) "Granted" else "Needed to draw floating controls")
            if (!canDraw) Button(onClick = { explain = true }) { Text("Grant permission") }
            Muted("TEXTRA only draws its own small control windows. They never cover the whole screen, so unrelated touches are not intercepted. You can revoke this in Android settings at any time; controls close immediately.")
        }
        GlassCard {
            SectionTitle("Controls")
            ProfilePicker(profiles, active, pick)
            StatusRow("Overlay", st.running, if (st.running) (st.status.ifBlank { "Running" }) else "Stopped")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !st.running && active > 0, onClick = {
                    if (!canDraw) explain = true else {
                        if (Build.VERSION.SDK_INT >= 33) notif.launch(Manifest.permission.POST_NOTIFICATIONS)
                        if (!app.engine.anyAvailable()) msg = "No input backend is connected yet - controls will show, but taps won't be injected. See Input status."
                        OverlayController.start(ctx, active)
                    }
                }) { Text("Start controls") }
                OutlinedButton(enabled = st.running, onClick = { OverlayController.stop(ctx) }) { Text("Stop") }
            }
            if (profiles.isEmpty()) Warn("Create a profile first (Mapping tab).")
            msg?.let { Warn(it) }
            Muted("Use the round “T” bubble on screen to toggle mapping, hide controls, edit the layout or close. Controls hide automatically when the profile's game is not in front (needs the Accessibility service) and mapping stops when the game closes.")
        }
        GlassCard {
            SectionTitle("Appearance")
            SliderRow("Control size", s.overlayScale, 0.5f..2f) { v -> scope.launch { app.settings.setOverlayScale(v) } }
            SliderRow("Opacity", s.overlayOpacity, 0.1f..1f) { v -> scope.launch { app.settings.setOverlayOpacity(v) } }
            Muted("Opacity is capped at 80% on screen because Android 12+ blocks touches through brighter overlays.")
            SwitchRow("Hide when the game is not in front", s.autoHideOutsideGame) { v -> scope.launch { app.settings.setAutoHide(v) } }
        }
        GlassCard {
            SectionTitle("Quick actions")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { go("crosshair") }) { Text("Crosshair") }
                OutlinedButton(onClick = { go("input_status") }) { Text("Input status") }
            }
        }
    }
    if (explain) AlertDialog(onDismissRequest = { explain = false }, title = { Text("Display over other apps") },
        text = { Text("Android requires this permission to draw TEXTRA's floating controls above your game. TEXTRA uses it only for the controls and crosshair you set up. On the next screen, switch TEXTRA on.") },
        confirmButton = { TextButton(onClick = { explain = false; ctx.startActivity(OverlayController.permissionIntent(ctx)) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } })
}

// =================================================================== Sensitivity Studio
@Composable
fun SensitivityScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val app = appOf()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val (profiles, active, pick) = rememberProfiles()
    val ent by rememberEntitlement()
    val customPresets by app.profiles.observePresets().collectAsState(initial = emptyList<SensitivityPreset>())
    var perProfile by remember { mutableStateOf(false) }
    var cur by remember { mutableStateOf(SensitivityProfile()) }
    var loading by remember { mutableStateOf(true) }
    var msg by remember { mutableStateOf<String?>(null) }
    var presetName by remember { mutableStateOf("") }
    var importOpen by remember { mutableStateOf(false) }
    var importText by remember { mutableStateOf("") }

    LaunchedEffect(active, perProfile) {
        loading = true
        cur = if (perProfile && active > 0) app.profiles.effectiveSensitivity(active) else app.profiles.globalSensitivity()
        loading = false
    }
    ScreenScaffold("Sensitivity Studio", onBack) {
        GlassCard {
            Warn("These values scale TEXTRA's own mapped movement (stick, swipe, mouse look). They do not change Android's touch hardware sensitivity or any game's in-game sensitivity.")
            SwitchRow("Use settings for one profile (instead of global)", perProfile) { perProfile = it }
            if (perProfile) ProfilePicker(profiles, active, pick)
        }
        if (loading) LoadingState() else {
            GlassCard {
                SliderRow("X axis", cur.x, 0.1f..3f) { cur = cur.copy(x = it) }
                SliderRow("Y axis", cur.y, 0.1f..3f) { cur = cur.copy(y = it) }
                SliderRow("Swipe", cur.swipe, 0.1f..3f) { cur = cur.copy(swipe = it) }
                SliderRow("Left-side zone", cur.leftSide, 0.1f..3f) { cur = cur.copy(leftSide = it) }
                SliderRow("Right-side zone", cur.rightSide, 0.1f..3f) { cur = cur.copy(rightSide = it) }
                SliderRow("Mouse look", cur.mouse, 0.1f..3f) { cur = cur.copy(mouse = it) }
                Muted("Left/right zones scale movement that starts on that half of the screen.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { scope.launch {
                        if (perProfile && active > 0) app.profiles.saveSensitivityFor(active, cur) else app.profiles.saveGlobalSensitivity(cur)
                        msg = "Saved"
                    } }) { Text("Save") }
                    OutlinedButton(onClick = { cur = SensitivityProfile(); msg = "Reset (not saved yet)" }) { Text("Reset") }
                    if (perProfile && active > 0) TextButton(onClick = { scope.launch { app.profiles.useGlobalSensitivity(active); cur = app.profiles.globalSensitivity(); msg = "Profile now uses global values" } }) { Text("Use global") }
                }
                msg?.let { Muted(it) }
            }
            GlassCard {
                SectionTitle("Presets")
                SensitivityPresets.builtIn.forEach { (n, v) -> TextButton(onClick = { cur = v }) { Text("Apply: $n") } }
                customPresets.forEach { p ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { cur = p.values }, modifier = Modifier.weight(1f)) { Text("Apply: ${p.name}") }
                        TextButton(onClick = { scope.launch { app.profiles.deletePreset(p.id) } }) { Text("Delete") }
                    }
                }
                if (Limits.customSensitivityPresets(ent)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(presetName, { presetName = it.take(30) }, label = { Text("New preset name") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(enabled = presetName.isNotBlank(), onClick = { scope.launch { app.profiles.savePreset(presetName, cur); presetName = ""; msg = "Preset saved" } }) { Text("Save") }
                } else ProLockedNote("Custom presets are PRO") { go("premium") }
            }
            GlassCard {
                SectionTitle("Import / export")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                            .setPrimaryClip(ClipData.newPlainText("TEXTRA sensitivity", ProfileJson.sensToJson(cur).toString())); msg = "Copied to clipboard"
                    }) { Text("Copy JSON") }
                    OutlinedButton(onClick = { importOpen = true }) { Text("Import JSON") }
                }
            }
        }
    }
    if (importOpen) AlertDialog(onDismissRequest = { importOpen = false }, title = { Text("Import sensitivity JSON") },
        text = { OutlinedTextField(importText, { importText = it }, modifier = Modifier.fillMaxWidth().height(160.dp)) },
        confirmButton = { TextButton(onClick = {
            msg = try { cur = ProfileJson.sensFromJson(org.json.JSONObject(importText)); "Imported (press Save to keep)" } catch (e: Exception) { "Invalid JSON" }
            importOpen = false; importText = ""
        }) { Text("Import") } },
        dismissButton = { TextButton(onClick = { importOpen = false }) { Text("Cancel") } })
}

// =================================================================== input device tracking
@Composable
fun rememberInputDevices(): State<List<Pair<String, String>>> {
    val ctx = LocalContext.current
    val state = remember { mutableStateOf(listOf<Pair<String, String>>()) }
    DisposableEffect(Unit) {
        val im = ctx.getSystemService(android.hardware.input.InputManager::class.java)
        fun refresh() {
            state.value = android.view.InputDevice.getDeviceIds().toList().mapNotNull { android.view.InputDevice.getDevice(it) }.filter { !it.isVirtual }.mapNotNull { d ->
                val kinds = buildList {
                    if (d.supportsSource(android.view.InputDevice.SOURCE_KEYBOARD) && d.keyboardType == android.view.InputDevice.KEYBOARD_TYPE_ALPHABETIC) add("keyboard")
                    if (d.supportsSource(android.view.InputDevice.SOURCE_MOUSE)) add("mouse")
                    if (d.supportsSource(android.view.InputDevice.SOURCE_GAMEPAD)) add("gamepad")
                }
                if (kinds.isEmpty()) null else d.name to kinds.joinToString()
            }
        }
        val l = object : android.hardware.input.InputManager.InputDeviceListener {
            override fun onInputDeviceAdded(id: Int) = refresh()
            override fun onInputDeviceRemoved(id: Int) = refresh()
            override fun onInputDeviceChanged(id: Int) = refresh()
        }
        refresh(); im.registerInputDeviceListener(l, null)
        onDispose { im.unregisterInputDeviceListener(l) }
    }
    return state
}

// =================================================================== Crosshair designer
@Composable
fun CrosshairScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val s by rememberSettings()
    val ent by rememberEntitlement()
    val st by OverlayController.state.collectAsState()
    var c by remember { mutableStateOf<CrosshairConfig?>(null) }
    var name by remember { mutableStateOf("") }
    var explain by remember { mutableStateOf(false) }
    LaunchedEffect(s.crosshair) { if (c == null) c = s.crosshair }
    val cfg = c
    fun apply(n: CrosshairConfig) { c = n; scope.launch { app.settings.setCrosshair(n) } }
    ScreenScaffold("Crosshair designer", onBack, banner = true) {
        Warn("Some games prohibit overlays or external aiming aids. Use this only where it is allowed.")
        if (cfg == null) { LoadingState(); return@ScreenScaffold }
        GlassCard {
            SectionTitle("Preview")
            AndroidView(modifier = Modifier.fillMaxWidth().height(140.dp), factory = { CrosshairView(it, cfg) }, update = { it.cfg = cfg; it.invalidate() })
            SwitchRow("Show on screen (overlay)", cfg.visible) { on ->
                if (on && !OverlayController.canDraw(ctx)) explain = true else {
                    apply(cfg.copy(visible = on))
                    if (on && !st.running) OverlayController.start(ctx, 0)
                    if (!on && st.running && st.profileId == 0L) OverlayController.stop(ctx)
                }
            }
        }
        GlassCard {
            SectionTitle("Shape")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CrosshairShape.entries.take(3).forEach { sh -> FilterChip(cfg.shape == sh, { apply(cfg.copy(shape = sh)) }, label = { Text(sh.label) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CrosshairShape.entries.drop(3).forEach { sh ->
                    FilterChip(cfg.shape == sh, { if (sh.free || Limits.allCrosshairs(ent)) apply(cfg.copy(shape = sh)) else go("premium") },
                        label = { Text(sh.label + if (!sh.free && !Limits.allCrosshairs(ent)) " (PRO)" else "") })
                }
            }
            SliderRow("Size (dp)", cfg.sizeDp.toFloat(), 4f..80f, 0) { apply(cfg.copy(sizeDp = it.toInt())) }
            SliderRow("Thickness", cfg.thicknessDp.toFloat(), 1f..10f, 0) { apply(cfg.copy(thicknessDp = it.toInt())) }
            SliderRow("Centre gap", cfg.gapDp.toFloat(), 0f..30f, 0) { apply(cfg.copy(gapDp = it.toInt())) }
            SliderRow("Opacity", cfg.opacity, 0.1f..1f) { apply(cfg.copy(opacity = it)) }
            SliderRow("Position X", cfg.x, 0f..1f) { apply(cfg.copy(x = it)) }
            SliderRow("Position Y", cfg.y, 0f..1f) { apply(cfg.copy(y = it)) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(Color(0xFF00E5FF), Color(0xFF8B5CF6), Color(0xFF00FF88), Color(0xFFF472B6), Color(0xFFFFFFFF), Color(0xFFFF4D4D)).forEach { col ->
                    Surface(Modifier.size(30.dp).clip(CircleShape).clickable { apply(cfg.copy(colorArgb = col.toArgb())) }
                        .border(if (col.toArgb() == cfg.colorArgb) 3.dp else 0.dp, Color.White, CircleShape), color = col) {}
                }
            }
        }
        GlassCard {
            SectionTitle("Presets")
            (CrosshairPresets.builtIn + s.crosshairPresets).forEach { p ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        if (!p.config.shape.free && !Limits.allCrosshairs(ent)) go("premium") else apply(p.config.copy(x = cfg.x, y = cfg.y, visible = cfg.visible))
                    }, modifier = Modifier.weight(1f)) { Text(p.name + if (!p.config.shape.free && !Limits.allCrosshairs(ent)) " (PRO)" else "") }
                    if (!p.builtIn) TextButton(onClick = { scope.launch { app.settings.setCrosshairPresets(s.crosshairPresets - p) } }) { Text("Delete") }
                }
            }
            if (Limits.allCrosshairs(ent)) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(name, { name = it.take(24) }, label = { Text("Save current as…") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(enabled = name.isNotBlank(), onClick = { scope.launch { app.settings.setCrosshairPresets(s.crosshairPresets + CrosshairPreset(name.trim(), cfg)); name = "" } }) { Text("Save") }
            } else ProLockedNote("Saving crosshair presets is PRO") { go("premium") }
        }
    }
    if (explain) AlertDialog(onDismissRequest = { explain = false }, title = { Text("Display over other apps") },
        text = { Text("The crosshair is drawn in a small, non-touchable overlay window. Android needs the “Display over other apps” permission for that.") },
        confirmButton = { TextButton(onClick = { explain = false; ctx.startActivity(OverlayController.permissionIntent(ctx)) }) { Text("Continue") } },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Not now") } })
}

// =================================================================== Performance monitor
private data class Perf(val dev: DeviceSnapshot, val cpu: String, val thermal: String, val net: String, val cores: Int)

private fun readPerf(ctx: Context): Perf {
    val dev = DeviceInfo.read(ctx)
    val freqs = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { i ->
        runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq").readText().trim().toLong() / 1000 }.getOrNull()
    }
    val soc = if (Build.VERSION.SDK_INT >= 31) "${Build.SOC_MANUFACTURER} ${Build.SOC_MODEL}" else Build.HARDWARE
    val cpu = "$soc • ABI ${Build.SUPPORTED_ABIS.firstOrNull()}" + if (freqs.isEmpty()) " • per-core frequency not readable on this device" else " • current MHz: ${freqs.joinToString("/")}"
    val thermal = if (Build.VERSION.SDK_INT >= 29) {
        when (ctx.getSystemService(PowerManager::class.java).currentThermalStatus) {
            PowerManager.THERMAL_STATUS_NONE -> "None"; PowerManager.THERMAL_STATUS_LIGHT -> "Light"; PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
            PowerManager.THERMAL_STATUS_SEVERE -> "Severe"; PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"; PowerManager.THERMAL_STATUS_EMERGENCY -> "Emergency"
            PowerManager.THERMAL_STATUS_SHUTDOWN -> "Shutdown"; else -> "Unknown"
        }
    } else "Not available before Android 10"
    val cm = ctx.getSystemService(ConnectivityManager::class.java)
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val net = when {
        caps == null -> "Offline"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi" + if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) " (internet verified)" else " (no verified internet)"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data" + if (caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) " (internet verified)" else ""
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        else -> "Connected"
    }
    return Perf(dev, cpu, thermal, net, Runtime.getRuntime().availableProcessors())
}

/** TCP connect time to a public endpoint. This is NOT in-game ping. Only runs when the user taps the button. */
private suspend fun tcpLatency(): List<Long> = withContext(Dispatchers.IO) {
    (1..3).map {
        runCatching {
            val t0 = System.nanoTime()
            Socket().use { it.connect(InetSocketAddress("one.one.one.one", 443), 3000) }
            (System.nanoTime() - t0) / 1_000_000
        }.getOrDefault(-1L)
    }
}

@Composable
fun PerformanceScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var perf by remember { mutableStateOf<Perf?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var lat by remember { mutableStateOf<List<Long>?>(null) }
    var measuring by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        while (true) {
            try { perf = withContext(Dispatchers.IO) { readPerf(ctx) }; error = null } catch (e: Exception) { error = e.message ?: "Could not read system data" }
            delay(1500)
        }
    }
    ScreenScaffold("Performance monitor", onBack, banner = true) {
        val p = perf
        when {
            error != null -> ErrorState(error!!)
            p == null -> LoadingState()
            else -> {
                GlassCard {
                    SectionTitle("Memory & storage")
                    val used = p.dev.ramTotalMb - p.dev.ramAvailMb
                    LinearProgressIndicator(progress = { (used.toFloat() / p.dev.ramTotalMb).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text("RAM: ${p.dev.ramAvailMb} MB free of ${p.dev.ramTotalMb} MB")
                    Text("Storage: %.1f GB free of %.1f GB".format(p.dev.storageFreeGb, p.dev.storageTotalGb))
                }
                GlassCard {
                    SectionTitle("Battery & thermal")
                    Text("Battery: ${p.dev.batteryPct?.let { "$it%" } ?: "unavailable"}")
                    Text("Battery temperature: ${p.dev.batteryTempC?.let { "%.1f °C".format(it) } ?: "unavailable"}")
                    Text("Device thermal status: ${p.thermal}")
                }
                GlassCard { SectionTitle("CPU"); Text("${p.cores} cores"); Muted(p.cpu) }
                GlassCard {
                    SectionTitle("Display")
                    Text("${p.dev.resolution} @ ${p.dev.refreshHz?.let { "%.0f Hz".format(it) } ?: "unknown refresh rate"}")
                    Muted("Game FPS is not shown: Android does not let normal apps measure another app's frame rate, and TEXTRA will not invent a number.")
                }
                GlassCard {
                    SectionTitle("Network")
                    Text(p.net)
                    Button(enabled = !measuring, onClick = { scope.launch { measuring = true; lat = tcpLatency(); measuring = false } }) { Text(if (measuring) "Measuring…" else "Measure connection latency") }
                    lat?.let { l ->
                        val ok = l.filter { it >= 0 }
                        Text(if (ok.isEmpty()) "Could not reach the test server" else "TCP connect: min ${ok.min()} ms • avg ${ok.average().toInt()} ms")
                    }
                    Muted("This times a TCP connection to one.one.one.one:443 when you press the button. It is not your in-game ping, and TEXTRA cannot improve it.")
                }
                Muted("TEXTRA does not boost FPS, overclock the CPU/GPU, lower touch latency or change network quality.")
            }
        }
    }
}
