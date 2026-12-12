package com.dhiva404.textra.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.dhiva404.textra.domain.MappingProfile
import com.dhiva404.textra.input.ShizukuHelper
import com.dhiva404.textra.input.ShizukuState
import com.dhiva404.textra.input.TextraAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Creates a profile unless the free-plan limit is reached. Returns null (and a reason) when blocked. */
suspend fun createProfileChecked(app: com.dhiva404.textra.TextraApp, name: String, pkg: String?, starter: Boolean = true): Pair<Long?, String?> {
    val ent = app.billing.entitlement.value
    if (app.profiles.count() >= com.dhiva404.textra.domain.Limits.maxProfiles(ent))
        return null to "Free plan allows ${com.dhiva404.textra.domain.Limits.maxProfiles(ent)} profiles. Upgrade to PRO for more."
    return app.profiles.create(name, pkg, starter = starter) to null
}

@Composable
fun HomeScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    var snap by remember { mutableStateOf<DeviceSnapshot?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            try { snap = withContext(Dispatchers.IO) { DeviceInfo.read(ctx) }; error = null }
            catch (e: Exception) { error = e.message ?: "Could not read device info" }
            delay(5000)
        }
    }
    val recent by app.profiles.observeRecent(4).collectAsState(initial = emptyList<MappingProfile>())
    val ent by rememberEntitlement()
    val a11y by TextraAccessibilityService.connected.collectAsState()
    var shizuku by remember { mutableStateOf(ShizukuState.NOT_INSTALLED) }
    LaunchedEffect(Unit) { while (true) { shizuku = ShizukuHelper.state(ctx); delay(2000) } }

    ScreenScaffold("TEXTRA", banner = true) {
        GlassCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextraLogo(56.dp)
                Column(Modifier.weight(1f)) {
                    Text("Welcome back", fontWeight = FontWeight.Bold)
                    Text("Ultimate Gaming Control Center", color = MaterialTheme.colorScheme.secondary)
                }
                if (ent.isPro) ProBadge()
            }
        }
        GlassCard {
            SectionTitle("Quick access")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { go("mapping") }) { Text("Mapping Studio") }
                OutlinedButton(onClick = { go("overlay") }) { Text("Floating tools") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { go("performance") }) { Text("Performance") }
                OutlinedButton(onClick = { go("crosshair") }) { Text("Crosshair") }
                OutlinedButton(onClick = { go("sensitivity") }) { Text("Sensitivity") }
            }
        }
        GlassCard {
            SectionTitle("Input engine")
            StatusRow("Accessibility backend", a11y, if (a11y) "Enabled" else "Not enabled")
            StatusRow("Shizuku backend", shizuku == ShizukuState.READY, shizuku.name.lowercase().replace('_', ' '))
            val b = app.engine.active()
            Muted(if (b.isAvailable()) "Active: ${b.name}" else "No backend connected - open Input status")
            OutlinedButton(onClick = { go("input_status") }) { Text("Input status") }
        }
        GlassCard {
            SectionTitle("Recently used profiles")
            if (recent.isEmpty()) Muted("None yet. Start floating controls from a profile and it will appear here.")
            recent.forEach { p -> Text(p.name, Modifier.clickable { go("studio/${p.id}") }.padding(vertical = 4.dp)) }
        }
        GlassCard {
            SectionTitle("Device")
            val s = snap
            when {
                error != null -> Text("Error: $error", color = MaterialTheme.colorScheme.error)
                s == null -> CircularProgressIndicator()
                else -> {
                    Text(s.model); Text(s.android)
                    Text("RAM: ${s.ramAvailMb} MB free of ${s.ramTotalMb} MB")
                    Text("Storage: %.1f GB free of %.1f GB".format(s.storageFreeGb, s.storageTotalGb))
                    Text("Battery: ${s.batteryPct?.let { "$it%" } ?: "unavailable"}" + (s.batteryTempC?.let { "  •  %.1f °C".format(it) } ?: ""))
                    Text("Display: ${s.resolution} @ ${s.refreshHz?.let { "%.0f Hz".format(it) } ?: "unknown"}")
                    Muted("Values are read from Android APIs; nothing is estimated.")
                }
            }
        }
        GlassCard {
            SectionTitle("Input devices")
            val d = snap?.inputDevices
            if (d == null) Muted("Loading…") else if (d.isEmpty()) Muted("None detected") else d.forEach { Text(it) }
        }
        GlassCard {
            SectionTitle("Premium")
            Text(if (ent.isPro) "TEXTRA PRO active (${ent.plan.name.lowercase().replace('_', ' ')})" else "Free plan")
            OutlinedButton(onClick = { go("premium") }) { Text(if (ent.isPro) "Manage" else "See PRO features") }
        }
    }
}
