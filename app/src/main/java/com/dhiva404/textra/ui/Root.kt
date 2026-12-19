package com.dhiva404.textra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.delay

private data class Tab(val route: String, val label: String, val icon: ImageVector)
private val tabs = listOf(
    Tab("home", "Games", Icons.Default.PlayArrow),
    Tab("premium", "My Account", Icons.Default.AccountCircle),
    Tab("settings", "Settings", Icons.Default.Settings),
)

@Composable
fun TextraRoot() {
    val s by rememberSettings()
    val ent by rememberEntitlement()
    val theme = Themes.firstOrNull { it.id == s.themeId }?.takeIf { !it.pro || ent.isPro }?.id ?: "default"
    val accent = (Themes.firstOrNull { it.id == theme } ?: Themes[0]).primary.toArgb()
    SideEffect { com.dhiva404.textra.overlay.Brand.accent = accent }
    TextraTheme(theme) { Surface(Modifier.fillMaxSize(), color = Bg) { PermissionGate { WriteSettingsGate { AppNav() } } } }
}

/**
 * Permission #1 of 2 (the other one is activation, see ActivationScreen): "Display over other apps".
 * Same idea as the reference app: one clear card with a single "Grant Permission" button, nothing else is asked.
 */
@Composable
private fun PermissionGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var ok by remember { mutableStateOf(OverlayController.canDraw(ctx)) }
    LaunchedEffect(Unit) { while (true) { ok = OverlayController.canDraw(ctx); delay(500) } }
    if (ok) { content(); return }
    Box(Modifier.fillMaxSize().background(Bg).navigationBarsPadding().padding(20.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Panel).border(1.dp, PanelBorder, RoundedCornerShape(32.dp)).padding(26.dp).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Overlay permission required", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Used to display an overlay on top of other apps; without this permission it won't work properly.", color = TextMuted, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            GradientButton("Grant Permission", Modifier.fillMaxWidth()) { ctx.startActivity(OverlayController.permissionIntent(ctx)) }
        }
    }
}

/**
 * Second prompt (like Nebula Touch): "Modify system settings" is needed for the game bar brightness slider and orientation lock.
 * Asked once after the overlay permission; "Later" skips it for this session and the game bar asks again when a slider is used.
 */
@Composable
private fun WriteSettingsGate(content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember { mutableStateOf(android.provider.Settings.System.canWrite(ctx)) }
    var skipped by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { granted = android.provider.Settings.System.canWrite(ctx); delay(500) } }
    if (granted || skipped) { content(); return }
    Box(Modifier.fillMaxSize().background(Bg).navigationBarsPadding().padding(20.dp), contentAlignment = Alignment.BottomCenter) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Panel).border(1.dp, PanelBorder, RoundedCornerShape(32.dp)).padding(26.dp).padding(bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Modify system settings", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("Lets the in-game bar change screen brightness and lock the orientation while you play. Nothing else is changed.", color = TextMuted, fontSize = 16.sp)
            Spacer(Modifier.height(8.dp))
            GradientButton("Allow", Modifier.fillMaxWidth()) {
                runCatching { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_WRITE_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}"))) }
            }
            TextButton(onClick = { skipped = true }, modifier = Modifier.fillMaxWidth()) { Text("Later") }
        }
    }
}

@Composable
private fun AppNav() {
    val nav = rememberNavController()
    val ctx = LocalContext.current
    val app = appOf()
    val back by nav.currentBackStackEntryAsState()
    val route = back?.destination?.route
    val isTab = tabs.any { it.route == route }

    fun go(r: String) {
        if (tabs.any { it.route == r }) nav.navigate(r) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
        else nav.navigate(r) { launchSingleTop = true }
    }
    val up: () -> Unit = { nav.popBackStack() }

    Box(Modifier.fillMaxSize().background(Bg)) {
        NavHost(nav, startDestination = "splash", modifier = Modifier.fillMaxSize().padding(bottom = if (isTab) 110.dp else 0.dp)) {
            composable("splash") { SplashScreen { _ -> nav.navigate("home") { popUpTo("splash") { inclusive = true } } } }
            composable("onboarding") { OnboardingScreen { nav.navigate("home") { popUpTo("onboarding") { inclusive = true } } } }
            composable("home") { HomeScreen(::go) }
            composable("add_game") { AddGameScreen(up) }
            composable("premium") { PremiumScreen() }
            composable("settings") { SettingsHubScreen(::go) }
            composable("app_settings") { SettingsScreen(up, ::go) }
            composable("game/{pkg}", listOf(navArgument("pkg") { type = NavType.StringType })) { e ->
                GameDetailsScreen(e.arguments?.getString("pkg") ?: "", up, ::go)
            }
            composable("games") { GamesScreen { go("game/$it") } }
            composable("mapping") { MappingScreen(::go) }
            composable("studio/{id}", listOf(navArgument("id") { type = NavType.LongType })) { e ->
                val id = e.arguments?.getLong("id") ?: 0L
                StudioScreen(id, onBack = { nav.popBackStack(); ctx.findActivity()?.let { app.ads.maybeShowInterstitial(it) } }, go = ::go)
            }
            composable("tools") { ToolsScreen(::go) }
            composable("profile") { ProfileTabScreen(::go) }
            composable("profiles") { ProfileManagerScreen(up, ::go) }
            // One activation screen replaces the old Permissions / Shizuku setup / ADB setup screens.
            composable("activation") { ActivationScreen(up) }
            composable("permissions") { ActivationScreen(up) }
            composable("shizuku") { ActivationScreen(up) }
            composable("adb") { ActivationScreen(up) }
            composable("input_status") { InputStatusScreen(up, ::go) }
            composable("diagnostics") { DiagnosticsScreen(up) }
            composable("privacy") { PrivacyScreen(up) }
            composable("about") { AboutScreen(up) }
            composable("sensitivity") { SensitivityScreen(up, ::go) }
            composable("overlay") { OverlayManagerScreen(up, ::go) }
            composable("keyboard") { KeyboardScreen(up, ::go) }
            composable("mouse") { MouseScreen(up, ::go) }
            composable("autotap") { AutoTapScreen(up, ::go) }
            composable("clones") { ClonesScreen(up, ::go) }
            composable("autotap/{id}", listOf(navArgument("id") { type = NavType.StringType })) { e ->
                ScriptEditorScreen(e.arguments?.getString("id").orEmpty(), up)
            }
            composable("crosshair") { CrosshairScreen(up, ::go) }
            composable("performance") { PerformanceScreen(up, ::go) }
        }
        if (isTab) PillNav(route, ::go, Modifier.align(Alignment.BottomCenter))
    }
}

/** Floating pill navigation: the selected item expands with its label (like the reference app). */
@Composable
private fun PillNav(current: String?, go: (String) -> Unit, modifier: Modifier) {
    Row(
        modifier.navigationBarsPadding().padding(bottom = 14.dp).clip(RoundedCornerShape(50)).background(Panel)
            .border(1.dp, PanelBorder, RoundedCornerShape(50)).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEach { t ->
            val sel = current == t.route
            Row(
                Modifier.clip(RoundedCornerShape(50)).background(if (sel) AccentDeep else Color.Transparent)
                    .clickable { go(t.route) }.padding(horizontal = if (sel) 22.dp else 18.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(t.icon, t.label, tint = if (sel) Accent else TextMuted)
                if (sel) Text(t.label, fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Accent)
            }
        }
    }
}
