package com.dhiva404.textra.ui

import android.app.Application
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.data.GameEntity
import com.dhiva404.textra.domain.MappingProfile
import com.dhiva404.textra.input.ForegroundMonitor
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// =================================================================== Add Game (search + toggle list)
@Composable
fun AddGameScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val meta by app.games.observe().collectAsState(initial = emptyMap<String, GameEntity>())
    var all by remember { mutableStateOf<List<GameApp>?>(null) }
    var gamePkgs by remember { mutableStateOf<Set<String>>(emptySet()) }
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val a = ctx.applicationContext as Application
            gamePkgs = GamesVM.queryGames(a, false).map { it.pkg }.toSet()
            all = GamesVM.queryGames(a, true)
        }
    }
    ScreenScaffold("Add Game", onBack, scroll = false) {
        OutlinedTextField(
            q, { q = it }, singleLine = true, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(50),
            leadingIcon = { Icon(Icons.Default.Search, null) }, placeholder = { Text("Add games and enjoy playing with macros") },
        )
        val list = all
        if (list == null) LoadingState("Looking for games…")
        else {
            val shown = list.filter { it.label.contains(q, true) }
                .sortedWith(compareByDescending<GameApp> { it.pkg in gamePkgs }.thenBy { it.label.lowercase() })
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(shown, key = { it.pkg }) { g ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        g.icon?.let { Image(it, null, Modifier.size(52.dp).clip(RoundedCornerShape(14.dp))) } ?: Spacer(Modifier.size(52.dp))
                        Text(g.label, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        Switch(meta[g.pkg]?.favorite == true, { scope.launch { app.games.toggleFavorite(g.pkg, g.label) } })
                    }
                }
            }
        }
    }
}

// =================================================================== Start Game bottom sheet
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StartGameSheet(game: GameApp, go: (String) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val profiles by app.profiles.observeForGame(game.pkg).collectAsState(initial = emptyList<MappingProfile>())
    var sel by remember { mutableLongStateOf(0L) }
    val chosen = profiles.firstOrNull { it.id == sel } ?: profiles.firstOrNull()
    var msg by remember { mutableStateOf<String?>(null) }
    val ent by rememberEntitlement()
    val saved by rememberSettings()
    var mode by remember(saved.playMode) { mutableStateOf(saved.playMode) }
    var recharge by remember { mutableStateOf(false) }

    fun start() {
        scope.launch {
            if (!OverlayController.canDraw(ctx)) { msg = "Overlay permission is off. Grant it first."; return@launch }
            if (!app.engine.anyAvailable()) { onDismiss(); go("activation"); return@launch }
            // Free plan: playing costs credits every minute, so at least one minute of the chosen mode must be affordable
            if (!ent.isPro && app.settings.current().credits < mode.costPerMinute) { recharge = true; return@launch }
            app.settings.setPlayMode(mode)
            var pid = chosen?.id ?: 0L
            if (pid == 0L) {
                val (id, err) = createProfileChecked(app, game.label, game.pkg)
                if (id == null) { msg = err; return@launch }
                pid = id
            }
            app.settings.setActiveProfile(pid)
            app.games.markLaunched(game.pkg, game.label)
            ForegroundMonitor.hint(game.pkg)
            OverlayController.start(ctx, pid)
            val i = ctx.packageManager.getLaunchIntentForPackage(game.pkg)
            if (i == null) msg = "This app has no launch screen"
            else { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); onDismiss() }
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PanelDark, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Panel).padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                game.icon?.let { Image(it, null, Modifier.size(72.dp).clip(RoundedCornerShape(18.dp))) }
                Column(Modifier.weight(1f)) { Text(game.label, fontSize = 20.sp, fontWeight = FontWeight.Bold); Muted(game.pkg) }
                Column(horizontalAlignment = Alignment.End) { Text("Mode Game", fontSize = 18.sp, fontWeight = FontWeight.Bold); Muted(mode.label) }
            }
            PlayModeCards(mode, ent.isPro) { mode = it }
            Text("Layout", color = TextMuted, fontSize = 15.sp)
            if (profiles.isEmpty()) Muted("No layout yet. An empty layout is created when you start: open the game bar (swipe from the edge) > Edit keymap and add your own buttons.")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                profiles.forEach { p ->
                    FilterChip(selected = chosen?.id == p.id, onClick = { sel = p.id }, label = { Text(p.name) })
                }
                AssistChip(onClick = {
                    scope.launch {
                        val (id, err) = createProfileChecked(app, game.label, game.pkg)
                        if (id != null) { onDismiss(); go("studio/$id") } else msg = err
                    }
                }, label = { Text("+ New layout") })
            }
            if (chosen != null) OutlinedButton(onClick = { onDismiss(); go("studio/${chosen.id}") }, Modifier.fillMaxWidth()) { Text("Edit layout") }
            msg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            SlideToStart("Slide to start") { start() }
        }
    }
    if (recharge) RechargeDialog { recharge = false }
}

/** Drag the mint handle to the end to confirm (prevents accidental starts). */
@Composable
fun SlideToStart(label: String, onDone: () -> Unit) {
    val density = LocalDensity.current
    val handle = 62.dp
    val handlePx = with(density) { handle.toPx() }
    var width by remember { mutableFloatStateOf(0f) }
    var x by remember { mutableFloatStateOf(0f) }
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.fillMaxWidth().height(70.dp).clip(shape).border(2.dp, Color(0xFF3A4547), shape).onSizeChanged { width = it.width.toFloat() },
        contentAlignment = Alignment.CenterStart,
    ) {
        Text(label, Modifier.align(Alignment.Center), color = TextMuted, fontSize = 17.sp)
        Box(
            Modifier.offset { IntOffset(x.roundToInt(), 0) }.padding(3.dp).height(handle).width(handle * 1.6f).clip(shape)
                .background(MaterialTheme.colorScheme.primary)
                .pointerInput(Unit) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val max = (width - handlePx * 1.6f - 12f).coerceAtLeast(1f)
                            val done = x >= max * 0.8f
                            x = 0f
                            if (done) onDone()
                        },
                        onDragCancel = { x = 0f },
                    ) { change, dx ->
                        change.consume()
                        x = (x + dx).coerceIn(0f, (width - handlePx * 1.6f - 12f).coerceAtLeast(0f))
                    }
                },
            contentAlignment = Alignment.Center,
        ) { Text("»»»", color = Color.Black, fontSize = 22.sp, fontWeight = FontWeight.Black) }
    }
}
