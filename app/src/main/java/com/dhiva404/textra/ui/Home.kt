package com.dhiva404.textra.ui

import android.app.Application
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.PlayArrow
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
import com.dhiva404.textra.data.GameEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Creates a profile unless the free-plan limit is reached. Returns null (and a reason) when blocked. */
suspend fun createProfileChecked(app: com.dhiva404.textra.TextraApp, name: String, pkg: String?, starter: Boolean = false): Pair<Long?, String?> {
    val ent = app.billing.entitlement.value
    if (app.profiles.count() >= com.dhiva404.textra.domain.Limits.maxProfiles(ent))
        return null to "Free plan allows ${com.dhiva404.textra.domain.Limits.maxProfiles(ent)} profiles. Upgrade to PRO for more."
    return app.profiles.create(name, pkg, starter = starter) to null
}

/** Home = connection status + plan + game library (same structure as the reference app). */
@Composable
fun HomeScreen(go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val ent by rememberEntitlement()
    val meta by app.games.observe().collectAsState(initial = emptyMap<String, GameEntity>())
    var installed by remember { mutableStateOf<List<GameApp>>(emptyList()) }
    var on by remember { mutableStateOf(false) }
    var openGame by remember { mutableStateOf<GameApp?>(null) }
    var recharge by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { installed = withContext(Dispatchers.IO) { GamesVM.queryGames(ctx.applicationContext as Application, true) } }
    LaunchedEffect(Unit) { while (true) { on = app.engine.anyAvailable(); delay(1000) } }
    val library = installed.filter { meta[it.pkg]?.favorite == true }

    ScreenScaffold("TEXTRA", banner = true) {
        CreditCard { recharge = true }
        // Quick actions
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ActionTile(Icons.Default.Edit, "Mapping", Modifier.weight(1f)) { go("mapping") }
            ActionTile(Icons.Default.PlayArrow, "Auto tap", Modifier.weight(1f)) { go("autotap") }
            ActionTile(Icons.Default.Build, "Tools", Modifier.weight(1f)) { go("tools") }
            ActionTile(Icons.Default.Star, "Crosshair", Modifier.weight(1f)) { go("crosshair") }
        }
        // Library
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("GAME LIBRARY", Modifier.weight(1f), color = TextMuted, fontSize = 14.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            Surface(shape = RoundedCornerShape(50), color = Panel, modifier = Modifier.clickable { go("add_game") }) {
                Row(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.Add, null); Text("Add Game", fontWeight = FontWeight.Bold)
                }
            }
        }
        if (library.isEmpty()) GlassCard {
            Column(Modifier.fillMaxWidth().padding(vertical = 18.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Default.PlayArrow, null, tint = Mint, modifier = Modifier.size(44.dp))
                Text("No Games Yet!", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text("Add your favorite games and enjoy playing with on-screen mapping and many other settings", color = TextMuted, textAlign = TextAlign.Center, fontSize = 16.sp)
            }
        }
        library.forEach { g ->
            GlassCard(Modifier.clickable { openGame = g }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    g.icon?.let { Image(it, null, Modifier.size(56.dp).clip(RoundedCornerShape(14.dp))) }
                    Column(Modifier.weight(1f)) { Text(g.label, fontSize = 18.sp, fontWeight = FontWeight.Bold); Muted(g.pkg) }
                    Icon(Icons.Default.PlayArrow, null, tint = Mint)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
    openGame?.let { g -> StartGameSheet(g, go) { openGame = null } }
    if (recharge) RechargeDialog { recharge = false }
}
