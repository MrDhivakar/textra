package com.dhiva404.textra.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dhiva404.textra.data.GameEntity
import com.dhiva404.textra.domain.MappingProfile
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class GameApp(val pkg: String, val label: String, val icon: ImageBitmap?)

class GamesVM(app: Application) : AndroidViewModel(app) {
    private val repo = (app as com.dhiva404.textra.TextraApp).games
    var loading by mutableStateOf(true); private set
    var error by mutableStateOf<String?>(null); private set
    var games by mutableStateOf<List<GameApp>>(emptyList()); private set
    var meta by mutableStateOf<Map<String, GameEntity>>(emptyMap()); private set
    var showAll by mutableStateOf(false); private set

    init { viewModelScope.launch { repo.observe().collectLatest { meta = it } } }

    fun load() = viewModelScope.launch {
        loading = true
        try {
            games = withContext(Dispatchers.IO) { queryGames(getApplication(), showAll) }
            error = null
        } catch (e: Exception) { error = e.message ?: "Failed to list apps" }
        loading = false
    }
    fun toggleAll() { showAll = !showAll; load() }
    fun toggleFav(g: GameApp) { viewModelScope.launch { repo.toggleFavorite(g.pkg, g.label) } }

    companion object {
        /** Uses a <queries> launcher intent, so no QUERY_ALL_PACKAGES permission is needed. */
        fun queryGames(app: Application, all: Boolean): List<GameApp> {
            val pm = app.packageManager
            val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            return pm.queryIntentActivities(i, 0).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }
                .filter { it.packageName != app.packageName }
                .filter { all || it.category == android.content.pm.ApplicationInfo.CATEGORY_GAME ||
                    (it.flags and android.content.pm.ApplicationInfo.FLAG_IS_GAME) != 0 }
                .map { GameApp(it.packageName, pm.getApplicationLabel(it).toString(),
                    runCatching { pm.getApplicationIcon(it).toBitmap(96, 96).asImageBitmap() }.getOrNull()) }
                .sortedBy { it.label.lowercase() }
        }
    }
}

@Composable
fun GamesScreen(onOpenGame: (String) -> Unit) {
    val vm: GamesVM = viewModel()
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.load() }
    ScreenScaffold("Games", scroll = false) {
        OutlinedTextField(q, { q = it }, label = { Text("Search games") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        SwitchRow("Show all apps (some games are not categorised)", vm.showAll) { vm.toggleAll() }
        val list = vm.games.filter { it.label.contains(q, true) }
            .sortedWith(compareByDescending<GameApp> { vm.meta[it.pkg]?.favorite == true }.thenBy { it.label.lowercase() })
        when {
            vm.loading -> LoadingState("Looking for games…")
            vm.error != null -> ErrorState(vm.error!!) { vm.load() }
            list.isEmpty() -> EmptyState("No games found", "Try “Show all apps”, or clear the search.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list, key = { it.pkg }) { g ->
                    GlassCard(Modifier.clickable { onOpenGame(g.pkg) }) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            g.icon?.let { Image(it, null, Modifier.size(48.dp)) }
                            Column(Modifier.weight(1f)) { Text(g.label, fontWeight = FontWeight.Bold); Muted(g.pkg) }
                            TextButton(onClick = { vm.toggleFav(g) }) { Text(if (vm.meta[g.pkg]?.favorite == true) "★" else "☆", fontSize = 20.sp) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun GameDetailsScreen(pkg: String, onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    var game by remember { mutableStateOf<GameApp?>(null) }
    var loading by remember { mutableStateOf(true) }
    val profiles by app.profiles.observeForGame(pkg).collectAsState(initial = emptyList<MappingProfile>())
    var msg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pkg) {
        game = withContext(Dispatchers.IO) { GamesVM.queryGames(ctx.applicationContext as Application, true).firstOrNull { it.pkg == pkg } }
        loading = false
    }
    fun launch(profileId: Long?) {
        val g = game ?: return
        scope.launch {
            app.games.markLaunched(g.pkg, g.label)
            if (profileId != null) {
                if (!OverlayController.canDraw(ctx)) { msg = "Allow “Display over other apps” first (Floating overlay screen)."; return@launch }
                OverlayController.start(ctx, profileId)
            }
            val i = ctx.packageManager.getLaunchIntentForPackage(g.pkg)
            if (i == null) msg = "This app has no launch screen" else ctx.startActivity(i)
        }
    }
    ScreenScaffold(game?.label ?: "Game", onBack) {
        when {
            loading -> LoadingState()
            game == null -> ErrorState("This app is no longer installed or is not visible.")
            else -> {
                val g = game!!
                GlassCard {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        g.icon?.let { Image(it, null, Modifier.size(64.dp)) }
                        Column { Text(g.label, fontWeight = FontWeight.Bold, fontSize = 18.sp); Muted(g.pkg) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { launch(null) }) { Text("Launch") }
                        OutlinedButton(onClick = {
                            scope.launch {
                                val (id, err) = createProfileChecked(app, g.label, g.pkg)
                                if (id != null) go("studio/$id") else msg = err
                            }
                        }) { Text("New profile") }
                    }
                    Warn("Some games forbid overlays or automated input. You are responsible for following each game's rules.")
                }
                msg?.let { Text(it, color = MaterialTheme.colorScheme.secondary) }
                SectionTitle("Profiles for this game")
                if (profiles.isEmpty()) EmptyState("No profiles yet", "Create one to design a layout for ${g.label}.")
                profiles.forEach { p ->
                    GlassCard {
                        Text(p.name, fontWeight = FontWeight.Bold); Muted(p.orientation.name.lowercase())
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { go("studio/${p.id}") }) { Text("Edit layout") }
                            Button(onClick = { scope.launch { app.settings.setActiveProfile(p.id) }; launch(p.id) }) { Text("Launch + controls") }
                        }
                    }
                }
            }
        }
    }
}
