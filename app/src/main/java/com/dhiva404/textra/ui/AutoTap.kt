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
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.overlay.AutomationController
import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun describe(s: AutomationScript): String {
    val stop = when (val r = s.stop) {
        StopRule.Infinite -> "until you stop it"
        is StopRule.ForDuration -> "for ${r.ms / 1000}s"
        is StopRule.ForCycles -> "${r.cycles} cycle(s)"
    }
    return "${s.steps.size} step(s), $stop" + if (s.jitter.enabled) ", random variation on" else ""
}

private fun stepText(i: Int, st: ScriptStep): String = when (st) {
    is ScriptStep.Tap -> "${i + 1}. Tap (%.2f, %.2f) hold ${st.holdMs} ms".format(st.p.x, st.p.y)
    is ScriptStep.Swipe -> "${i + 1}. Swipe (%.2f, %.2f) to (%.2f, %.2f)".format(st.from.x, st.from.y, st.to.x, st.to.y)
    is ScriptStep.Pinch -> "${i + 1}. Pinch ${if (st.endSpan < st.startSpan) "in" else "out"} at (%.2f, %.2f)".format(st.center.x, st.center.y)
}

// =================================================================== Auto tap: script list
@Composable
fun AutoTapScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = appOf()
    val scope = rememberCoroutineScope()
    val scripts by app.automation.scripts.collectAsState()
    val run by app.scriptRunner.state.collectAsState()
    val recording by AutomationController.recording.collectAsState()
    val recorded by AutomationController.recorded.collectAsState()
    val ent by rememberEntitlement()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    val canDraw = remember(tick) { OverlayController.canDraw(ctx) }
    val backendOk = remember(tick) { app.engine.anyAvailable() }
    val limit = Limits.maxScripts(ent)
    var naming by remember { mutableStateOf<List<ScriptStep>?>(null) }
    var newName by remember { mutableStateOf("Recorded script") }
    var deleteId by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(recorded) { recorded?.let { naming = it; AutomationController.consumeRecorded() } }

    fun runScript(sc: AutomationScript) {
        if (!canDraw) { ctx.startActivity(OverlayController.permissionIntent(ctx)); return }
        // The overlay dock is how you pause/stop from inside the game, so it must be running.
        if (!OverlayController.state.value.running) OverlayController.start(ctx, 0)
        app.scriptRunner.start(sc)
    }

    ScreenScaffold("Auto tap & scripts", onBack, banner = true) {
        Muted("Record taps and swipes, add pinch gestures, then replay them with optional random variation. Scripts run through TEXTRA's input backend (activated through Shizuku).")
        Warn("Some games forbid automation. Use scripts only where the game's rules allow it; TEXTRA does not hide itself from games.")

        GlassCard {
            StatusRow("Overlay permission", canDraw, if (canDraw) "Granted" else "Needed to show the stop/pause controls over your game")
            StatusRow("Input backend", backendOk, if (backendOk) app.engine.active().name else "Activate TEXTRA first (Settings > Activation)")
            if (!canDraw) Button(onClick = { ctx.startActivity(OverlayController.permissionIntent(ctx)) }) { Text("Grant overlay permission") }
            if (!backendOk) OutlinedButton(onClick = { go("input_status") }) { Text("Open input engine status") }
        }

        if (run.running || run.message.isNotBlank()) GlassCard {
            SectionTitle(if (run.running) "Running: ${run.scriptName}" else "Last run")
            Muted("${run.message}  -  cycles: ${run.cycles}")
            if (run.running) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (run.paused) Button(onClick = { app.scriptRunner.resume() }) { Text("Resume") } else OutlinedButton(onClick = { app.scriptRunner.pause() }) { Text("Pause") }
                Button(onClick = { app.scriptRunner.stop() }) { Text("Stop") }
            }
        }

        GlassCard {
            SectionTitle("Create")
            Muted("Recording puts a transparent layer over the screen and captures one finger. The app underneath does not react while recording, so it works best for fixed buttons and menus. Pause/stop and the recorder are also in the floating dock (Scripts).")
            val full = scripts.size >= limit
            if (full) ProLockedNote("Free plan: up to $limit scripts.") { go("premium") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !full && !recording && !run.running, onClick = {
                    if (!com.dhiva404.textra.domain.Limits.macroRecord(ctx.app().billing.entitlement.value))
                        android.widget.Toast.makeText(ctx, "Macro Record is part of Premium Plus and Elite", android.widget.Toast.LENGTH_LONG).show()
                    else if (!AutomationController.startRecording(ctx)) ctx.startActivity(OverlayController.permissionIntent(ctx))
                }) { Text(if (recording) "Recording…" else "Record") }
                OutlinedButton(enabled = !full, onClick = {
                    val s = AutomationScript(name = "New script", steps = listOf(ScriptStep.Tap(NormPoint(0.5f, 0.5f))))
                    scope.launch { app.automation.save(s); go("autotap/${s.id}") }
                }) { Text("New empty") }
            }
        }

        SectionTitle("Your scripts")
        if (scripts.isEmpty()) EmptyState("No scripts yet", "Record one, or create an empty script and add steps by hand.")
        scripts.forEach { sc ->
            GlassCard {
                Text(sc.name, fontWeight = FontWeight.Bold)
                Muted(describe(sc))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Button(enabled = !run.running && sc.steps.isNotEmpty(), onClick = { runScript(sc) }) { Text("Run") }
                    TextButton(onClick = { go("autotap/${sc.id}") }) { Text("Edit") }
                    TextButton(enabled = scripts.size < limit, onClick = { scope.launch { app.automation.duplicate(sc.id) } }) { Text("Copy") }
                    TextButton(onClick = { deleteId = sc.id }) { Text("Delete") }
                }
            }
        }
    }

    naming?.let { steps ->
        AlertDialog(onDismissRequest = { naming = null },
            title = { Text("Save recording (${steps.size} steps)") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(newName, { newName = it.take(40) }, label = { Text("Script name") }, singleLine = true)
                    if (scripts.size >= limit) Warn("Free plan limit reached ($limit scripts). Delete one or upgrade.")
                }
            },
            confirmButton = {
                TextButton(enabled = newName.isNotBlank() && scripts.size < limit, onClick = {
                    val s = AutomationScript(name = newName.trim(), steps = steps)
                    scope.launch { app.automation.save(s); naming = null; go("autotap/${s.id}") }
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { naming = null }) { Text("Discard") } })
    }
    deleteId?.let { id ->
        AlertDialog(onDismissRequest = { deleteId = null }, title = { Text("Delete script?") }, text = { Text("This cannot be undone.") },
            confirmButton = { TextButton(onClick = { scope.launch { app.automation.delete(id) }; deleteId = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("Cancel") } })
    }
}

// =================================================================== Script editor
@Composable
private fun NumField(label: String, value: Long, onChange: (Long) -> Unit) {
    var t by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(t, { v -> val d = v.filter(Char::isDigit).take(9); t = d; onChange(d.toLongOrNull() ?: 0L) },
        label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
fun ScriptEditorScreen(id: String, onBack: () -> Unit) {
    val app = appOf()
    val scope = rememberCoroutineScope()
    val loadedFlag by app.automation.scripts.collectAsState()
    val initial = remember(id, loadedFlag.isEmpty()) { app.automation.find(id) }
    if (initial == null) {
        ScreenScaffold("Edit script", onBack) {
            if (!app.automation.loaded) LoadingState() else ErrorState("This script no longer exists.") { onBack() }
        }
        return
    }
    var s by remember(initial.id) { mutableStateOf(initial) }
    var open by remember { mutableIntStateOf(-1) }
    var games by remember { mutableStateOf<List<GameApp>>(emptyList()) }
    var pickLaunch by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { games = withContext(Dispatchers.IO) { runCatching { GamesVM.queryGames(app, true) }.getOrDefault(emptyList()) } }

    fun setStep(i: Int, st: ScriptStep) { s = s.copy(steps = s.steps.toMutableList().also { it[i] = st }); saved = false }
    fun addStep(st: ScriptStep) { if (s.steps.size < AutomationScript.MAX_STEPS) { s = s.copy(steps = s.steps + st); saved = false; open = s.steps.size - 1 } }
    fun edit(f: (AutomationScript) -> AutomationScript) { s = f(s); saved = false }

    ScreenScaffold("Edit script", onBack) {
        OutlinedTextField(s.name, { edit { c -> c.copy(name = it.take(40)) } }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        GlassCard {
            SectionTitle("Stop rule")
            val kind = when (s.stop) { StopRule.Infinite -> 0; is StopRule.ForDuration -> 1; is StopRule.ForCycles -> 2 }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(kind == 2, { edit { c -> c.copy(stop = StopRule.ForCycles(1)) } }, { Text("Cycles") })
                FilterChip(kind == 1, { edit { c -> c.copy(stop = StopRule.ForDuration(60_000)) } }, { Text("Duration") })
                FilterChip(kind == 0, { edit { c -> c.copy(stop = StopRule.Infinite) } }, { Text("Until stopped") })
            }
            when (val r = s.stop) {
                is StopRule.ForCycles -> NumField("Number of cycles (1 - 1,000,000)", r.cycles.toLong()) { v -> edit { c -> c.copy(stop = StopRule.ForCycles(v.toInt().coerceIn(1, 1_000_000))) } }
                is StopRule.ForDuration -> NumField("Duration in seconds", r.ms / 1000) { v -> edit { c -> c.copy(stop = StopRule.ForDuration((v * 1000).coerceIn(1_000, 24L * 3600_000))) } }
                StopRule.Infinite -> Muted("Runs until you press Stop (dock or this app).")
            }
            NumField("Pause between cycles (ms)", s.cycleDelayMs) { v -> edit { c -> c.copy(cycleDelayMs = v.coerceIn(10, 600_000)) } }
        }

        GlassCard {
            SectionTitle("Random variation")
            Muted("Shifts each touch a little and varies timing, so repeated taps are not identical. This is not a way to hide automation from a game.")
            SliderRow("Position (% of screen)", s.jitter.positionNorm * 100f, 0f..3f, 1) { v -> edit { c -> c.copy(jitter = c.jitter.copy(positionNorm = v / 100f)) } }
            SliderRow("Timing (+/- %)", s.jitter.timingPercent.toFloat(), 0f..40f, 0) { v -> edit { c -> c.copy(jitter = c.jitter.copy(timingPercent = v.toInt())) } }
        }

        GlassCard {
            SectionTitle("Open an app first")
            val label = games.firstOrNull { it.pkg == s.launchPackage }?.label ?: s.launchPackage
            Muted(if (label == null) "Off - the script starts on whatever is on screen." else "Opens: $label, then waits 2 seconds. Needs the overlay permission to start apps from the background.")
            Box {
                OutlinedButton(onClick = { pickLaunch = true }) { Text(if (label == null) "Choose app" else "Change app") }
                DropdownMenu(pickLaunch, { pickLaunch = false }) {
                    DropdownMenuItem(text = { Text("None") }, onClick = { edit { c -> c.copy(launchPackage = null) }; pickLaunch = false })
                    games.forEach { g -> DropdownMenuItem(text = { Text(g.label) }, onClick = { edit { c -> c.copy(launchPackage = g.pkg) }; pickLaunch = false }) }
                }
            }
        }

        SectionTitle("Steps (${s.steps.size})")
        if (s.steps.isEmpty()) EmptyState("No steps", "Add a tap, swipe or pinch below.")
        s.steps.forEachIndexed { i, st ->
            GlassCard(Modifier.clickable { open = if (open == i) -1 else i }) {
                Text(stepText(i, st), fontWeight = FontWeight.Bold)
                Muted("wait before: ${st.waitBeforeMs} ms")
                if (open == i) {
                    NumField("Wait before (ms)", st.waitBeforeMs) { v ->
                        val w = v.coerceIn(0, 600_000)
                        setStep(i, when (st) { is ScriptStep.Tap -> st.copy(waitBeforeMs = w); is ScriptStep.Swipe -> st.copy(waitBeforeMs = w); is ScriptStep.Pinch -> st.copy(waitBeforeMs = w) })
                    }
                    when (st) {
                        is ScriptStep.Tap -> {
                            SliderRow("X", st.p.x, 0f..1f) { setStep(i, st.copy(p = st.p.copy(x = it))) }
                            SliderRow("Y", st.p.y, 0f..1f) { setStep(i, st.copy(p = st.p.copy(y = it))) }
                            NumField("Hold (ms)", st.holdMs) { setStep(i, st.copy(holdMs = it.coerceIn(1, 5_000))) }
                        }
                        is ScriptStep.Swipe -> {
                            SliderRow("From X", st.from.x, 0f..1f) { setStep(i, st.copy(from = st.from.copy(x = it))) }
                            SliderRow("From Y", st.from.y, 0f..1f) { setStep(i, st.copy(from = st.from.copy(y = it))) }
                            SliderRow("To X", st.to.x, 0f..1f) { setStep(i, st.copy(to = st.to.copy(x = it))) }
                            SliderRow("To Y", st.to.y, 0f..1f) { setStep(i, st.copy(to = st.to.copy(y = it))) }
                            NumField("Duration (ms)", st.durationMs) { setStep(i, st.copy(durationMs = it.coerceIn(10, 10_000))) }
                        }
                        is ScriptStep.Pinch -> {
                            SliderRow("Center X", st.center.x, 0f..1f) { setStep(i, st.copy(center = st.center.copy(x = it))) }
                            SliderRow("Center Y", st.center.y, 0f..1f) { setStep(i, st.copy(center = st.center.copy(y = it))) }
                            SliderRow("Start span", st.startSpan, 0.05f..0.9f) { setStep(i, st.copy(startSpan = it)) }
                            SliderRow("End span", st.endSpan, 0.05f..0.9f) { setStep(i, st.copy(endSpan = it)) }
                            NumField("Duration (ms)", st.durationMs) { setStep(i, st.copy(durationMs = it.coerceIn(50, 10_000))) }
                            Warn("Pinch needs two simultaneous pointers. If the backend cannot do that, the script stops with a clear message instead of pretending.")
                        }
                    }
                    Row {
                        TextButton(enabled = i > 0, onClick = { s = s.copy(steps = s.steps.toMutableList().also { l -> l.add(i - 1, l.removeAt(i)) }); open = i - 1; saved = false }) { Text("Up") }
                        TextButton(enabled = i < s.steps.size - 1, onClick = { s = s.copy(steps = s.steps.toMutableList().also { l -> l.add(i + 1, l.removeAt(i)) }); open = i + 1; saved = false }) { Text("Down") }
                        TextButton(onClick = { s = s.copy(steps = s.steps.filterIndexed { j, _ -> j != i }); open = -1; saved = false }) { Text("Delete") }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { addStep(ScriptStep.Tap(NormPoint(0.5f, 0.5f), 50, 300)) }) { Text("+ Tap") }
            OutlinedButton(onClick = { addStep(ScriptStep.Swipe(NormPoint(0.3f, 0.5f), NormPoint(0.7f, 0.5f), 300, 300)) }) { Text("+ Swipe") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { addStep(ScriptStep.Pinch(NormPoint(0.5f, 0.5f), 0.5f, 0.15f, 400, 300)) }) { Text("+ Pinch in") }
            OutlinedButton(onClick = { addStep(ScriptStep.Pinch(NormPoint(0.5f, 0.5f), 0.15f, 0.5f, 400, 300)) }) { Text("+ Pinch out") }
        }
        Button(enabled = s.name.isNotBlank(), onClick = { scope.launch { app.automation.save(s.copy(name = s.name.trim())); saved = true } }, modifier = Modifier.fillMaxWidth()) {
            Text(if (saved) "Saved" else "Save script")
        }
    }
}

