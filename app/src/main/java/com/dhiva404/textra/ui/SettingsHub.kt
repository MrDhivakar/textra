package com.dhiva404.textra.ui

import android.os.SystemClock
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.input.ShizukuHelper
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Settings tab: connection status, service monitoring (timer / PID / UID / VER), basic settings, more. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsHubScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var pid by remember { mutableIntStateOf(-1) }
    var showExtra by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        while (true) {
            on = app.engine.anyAvailable(); now = SystemClock.elapsedRealtime()
            pid = if (on) app.engine.shizuku.servicePid() else -1
            delay(1000)
        }
    }
    val since = app.engine.shizuku.connectedAt
    val secs = if (on && since > 0) ((now - since) / 1000).coerceAtLeast(0) else 0L
    val clock = "%02d:%02d:%02d".format(secs / 3600, (secs % 3600) / 60, secs % 60)
    val uid = ShizukuHelper.serverUid()
    val ver = ShizukuHelper.serverVersion()

    ScreenScaffold("Settings", banner = true) {
        GlassCard(Modifier.clickable { go("activation") }) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(38.dp).clip(CircleShape).background(if (on) Color(0xFF2EBD5B) else Color(0xFFB3463F)), contentAlignment = Alignment.Center) {
                    Icon(if (on) Icons.Default.Check else Icons.Default.Add, null, tint = Color.Black)
                }
                Text(if (on) "Connected" else "Not activated", Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
            }
        }
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Service Monitoring", Modifier.weight(1f), color = TextMuted, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Surface(shape = RoundedCornerShape(50), color = if (on) DeepGreen else Color(0xFF3A2A2A)) {
                    Text(if (on) "● Connected" else "● Offline", Modifier.padding(horizontal = 16.dp, vertical = 8.dp), color = if (on) Mint else Color(0xFFFFA8A8), fontSize = 15.sp)
                }
            }
            Text(clock, fontSize = 52.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontFamily = FontFamily.Monospace)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MonitorTile("PID", if (pid > 0) "$pid" else "-", Modifier.weight(1f))
                MonitorTile("UID", if (uid >= 0) "$uid" else "-", Modifier.weight(1f))
                MonitorTile("VER", if (ver >= 0) "$ver" else "-", Modifier.weight(1f))
            }
        }
        GlassCard {
            Text("Basic Settings", color = TextMuted, fontSize = 18.sp)
            SettingRow("Manage Key Mapping") { go("mapping") }
            SettingRow("Additional Settings") { showExtra = true }
            SettingRow("Auto tap & tools") { go("tools") }
            SettingRow("Activation") { go("activation") }
        }
        GlassCard {
            Text("More", color = TextMuted, fontSize = 18.sp)
            SettingRow("App settings (theme, mapping, ads)") { go("app_settings") }
            SettingRow("Profile manager") { go("profiles") }
            SettingRow("Privacy policy") { go("privacy") }
            SettingRow("About TEXTRA") { go("about") }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showExtra) ModalBottomSheet(onDismissRequest = { showExtra = false }, containerColor = PanelDark) {
        var touches by remember { mutableStateOf(readFlag(ctx, "show_touches")) }
        var coords by remember { mutableStateOf(readFlag(ctx, "pointer_location")) }
        var err by remember { mutableStateOf<String?>(null) }
        fun toggle(key: String, v: Boolean) {
            scope.launch {
                val ok = app.engine.shizuku.setTouchOverlay(key, v)
                err = if (ok) null else "Activate TEXTRA first (Settings > Activation)."
                touches = readFlag(ctx, "show_touches"); coords = readFlag(ctx, "pointer_location")
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Additional Settings", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            ToggleRow("Show coordinate touch", coords) { toggle("pointer_location", it) }
            ToggleRow("Show touch", touches) { toggle("show_touches", it) }
            err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Text("This additional setting is simply a shortcut to enable touch coordinates and show touches without needing to open Developer options.", color = MaterialTheme.colorScheme.primary, fontSize = 15.sp)
        }
    }
}

private fun readFlag(ctx: android.content.Context, key: String): Boolean =
    try { Settings.System.getInt(ctx.contentResolver, key, 0) == 1 } catch (_: Throwable) { false }

@Composable
private fun MonitorTile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(22.dp)).background(DeepGreen).padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = MintSoft.copy(alpha = 0.6f), fontSize = 15.sp)
        Text(value, fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun SettingRow(title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = TextMuted)
    }
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(Panel).padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 19.sp)
        Switch(checked, onChange)
    }
}
