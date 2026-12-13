package com.dhiva404.textra.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val tabs = listOf(
    Tab("home", "Home", Icons.Default.Home), Tab("games", "Games", Icons.Default.PlayArrow),
    Tab("mapping", "Mapping", Icons.Default.Edit), Tab("tools", "Tools", Icons.Default.Build),
    Tab("profile", "Profile", Icons.Default.Person),
)

@Composable
fun TextraRoot() {
    val s by rememberSettings()
    val ent by rememberEntitlement()
    val theme = Themes.firstOrNull { it.id == s.themeId }?.takeIf { !it.pro || ent.isPro }?.id ?: "default"
    TextraTheme(theme) { Surface(Modifier.fillMaxSize(), color = Color.Black) { AppNav() } }
}

@Composable
private fun AppNav() {
    val nav = rememberNavController()
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val back by nav.currentBackStackEntryAsState()
    val route = back?.destination?.route
    val isTab = tabs.any { it.route == route }

    fun go(r: String) {
        if (tabs.any { it.route == r }) nav.navigate(r) { popUpTo(nav.graph.findStartDestination().id) { saveState = true }; launchSingleTop = true; restoreState = true }
        else nav.navigate(r) { launchSingleTop = true }
    }
    val up: () -> Unit = { nav.popBackStack() }

    Scaffold(
        containerColor = Color.Black,
        bottomBar = {
            if (isTab) NavigationBar(containerColor = Color(0xFF070B12), tonalElevation = 0.dp) {
                tabs.forEach { t ->
                    NavigationBarItem(
                        selected = route == t.route, onClick = { go(t.route) }, icon = { Icon(t.icon, t.label) }, label = { Text(t.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.Black, selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.primary, unselectedIconColor = Color(0xFF7F93A8), unselectedTextColor = Color(0xFF7F93A8)),
                    )
                }
            }
        },
    ) { pad ->
        NavHost(nav, startDestination = "splash", modifier = Modifier.padding(pad)) {
            composable("splash") {
                SplashScreen { done -> nav.navigate(if (done) "home" else "onboarding") { popUpTo("splash") { inclusive = true } } }
            }
            composable("onboarding") {
                OnboardingScreen { scope.launch { app.settings.setOnboardingDone(true) }; nav.navigate("home") { popUpTo("onboarding") { inclusive = true } } }
            }
            composable("home") { HomeScreen(::go) }
            composable("games") { GamesScreen { go("game/$it") } }
            composable("game/{pkg}", listOf(navArgument("pkg") { type = NavType.StringType })) { e ->
                GameDetailsScreen(e.arguments?.getString("pkg") ?: "", up, ::go)
            }
            composable("mapping") { MappingScreen(::go) }
            composable("studio/{id}", listOf(navArgument("id") { type = NavType.LongType })) { e ->
                val id = e.arguments?.getLong("id") ?: 0L
                StudioScreen(id, onBack = { nav.popBackStack(); ctx.findActivity()?.let { app.ads.maybeShowInterstitial(it) } }, go = ::go)
            }
            composable("tools") { ToolsScreen(::go) }
            composable("profile") { ProfileTabScreen(::go) }
            composable("profiles") { ProfileManagerScreen(up, ::go) }
            composable("premium") { PremiumScreen(up) }
            composable("settings") { SettingsScreen(up, ::go) }
            composable("permissions") { PermissionsScreen(up, ::go) }
            composable("shizuku") { ShizukuSetupScreen(up, ::go) }
            composable("adb") { AdbSetupScreen(up, ::go) }
            composable("input_status") { InputStatusScreen(up, ::go) }
            composable("diagnostics") { DiagnosticsScreen(up) }
            composable("privacy") { PrivacyScreen(up) }
            composable("about") { AboutScreen(up) }
            composable("sensitivity") { SensitivityScreen(up, ::go) }
            composable("overlay") { OverlayManagerScreen(up, ::go) }
            composable("keyboard") { KeyboardScreen(up, ::go) }
            composable("mouse") { MouseScreen(up, ::go) }
            composable("autotap") { AutoTapScreen(up, ::go) }
            composable("autotap/{id}", listOf(navArgument("id") { type = NavType.StringType })) { e ->
                ScriptEditorScreen(e.arguments?.getString("id").orEmpty(), up)
            }
            composable("crosshair") { CrosshairScreen(up, ::go) }
            composable("performance") { PerformanceScreen(up, ::go) }
        }
    }
}
