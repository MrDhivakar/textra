package com.dhiva404.textra.ui

import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.isTertiaryPressed
import androidx.compose.ui.input.pointer.isBackPressed
import androidx.compose.ui.input.pointer.isForwardPressed
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.input.TextraAccessibilityService
import kotlinx.coroutines.launch

private fun modsOf(e: android.view.KeyEvent): Int {
    var m = 0
    if (e.isCtrlPressed) m = m or Mod.CTRL; if (e.isShiftPressed) m = m or Mod.SHIFT
    if (e.isAltPressed) m = m or Mod.ALT; if (e.isMetaPressed) m = m or Mod.META
    return m
}

private fun bindingText(b: KeyBinding, els: List<MappingElement>): String {
    val mods = Mod.label(b.modifiers).let { if (it.isEmpty()) "" else "$it+" }
    val target = els.firstOrNull { it.uid == b.elementUid }?.let { it.label.ifBlank { it.type.label } } ?: "(deleted element)"
    return "$mods${Bindings.keyName(b.keyCode)}  →  $target" + if (b.direction != Direction.NONE) " (${b.direction.name.lowercase()})" else ""
}

// =================================================================== Keyboard mapping
@Composable
fun KeyboardScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val app = appOf()
    val scope = rememberCoroutineScope()
    val (profiles, active, pick) = rememberProfiles()
    val devices by rememberInputDevices()
    val a11y by TextraAccessibilityService.connected.collectAsState()
    var els by remember { mutableStateOf<List<MappingElement>?>(null) }
    var keys by remember { mutableStateOf<List<KeyBinding>>(emptyList()) }
    var msg by remember { mutableStateOf<String?>(null) }
    var adding by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var tester by remember { mutableStateOf("Click here, then press a key on a physical keyboard") }
    val focus = remember { FocusRequester() }

    LaunchedEffect(active, reload) {
        if (active > 0) { els = app.profiles.elements(active); keys = app.profiles.keys(active) } else els = emptyList()
    }
    fun persist(list: List<KeyBinding>) { keys = list; scope.launch { app.profiles.saveKeys(active, list) } }

    ScreenScaffold("Keyboard mapping", onBack) {
        GlassCard {
            SectionTitle("Where keyboard mapping works")
            Muted("A normal Android app only receives physical-keyboard keys for its own windows. TEXTRA can also receive the keys you bound while mapping is running, through its Accessibility service (key filtering). All other keys pass straight through, and no key is stored or logged. Without that service, keys only work inside TEXTRA.")
            StatusRow("Accessibility service", a11y, if (a11y) "Key filtering available" else "Not enabled - open Input status")
            StatusRow("Gamepads detected", devices.any { it.second.contains("gamepad") }, devices.filter { it.second.contains("gamepad") }.joinToString { it.first }.ifBlank { "none connected" })
            Muted("Gamepad buttons and the D-pad arrive as normal key codes, so they can be bound like keys (press the button in the binding dialog). Analog sticks are not key events: Android does not give them to the Accessibility service, so they cannot drive the on-screen joystick in other apps.")
            StatusRow("Keyboards detected", devices.any { it.second.contains("keyboard") }, devices.filter { it.second.contains("keyboard") }.joinToString { it.first }.ifBlank { "none connected" })
        }
        GlassCard {
            SectionTitle("Key tester")
            Box(Modifier.fillMaxWidth().height(64.dp).border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .focusRequester(focus).focusable().clickable { focus.requestFocus() }
                .onPreviewKeyEvent { ev ->
                    if (ev.type == KeyEventType.KeyDown) {
                        val n = ev.nativeKeyEvent
                        tester = "Key ${Bindings.keyName(n.keyCode)} (code ${n.keyCode})" + Mod.label(modsOf(n)).let { if (it.isEmpty()) "" else " + $it" }; true
                    } else false
                }, contentAlignment = Alignment.Center) { Text(tester, Modifier.padding(8.dp)) }
        }
        GlassCard {
            SectionTitle("Bindings")
            ProfilePicker(profiles, active, pick)
            val list = els
            when {
                list == null -> LoadingState()
                active == 0L -> EmptyState("No profile", "Create a profile in the Mapping tab first.")
                list.isEmpty() -> EmptyState("This profile has no elements", "Add controls in the Mapping Studio, then bind keys here.")
                else -> {
                    if (keys.isEmpty()) Muted("No keys bound yet.")
                    val dup = Bindings.conflicts(keys)
                    if (dup.isNotEmpty()) Warn("Some keys are bound more than once: ${dup.map { Bindings.keyName(it.keyCode) }.distinct().joinToString()}")
                    keys.forEach { b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(bindingText(b, list), Modifier.weight(1f), fontSize = 14.sp)
                            TextButton(onClick = { persist(keys - b) }) { Text("Remove") }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { adding = true }) { Text("Add binding") }
                        OutlinedButton(onClick = { persist(DefaultKeyLayout.apply(list)); msg = "Default layout applied: WASD, Space, R, F, Shift, Ctrl, Esc for matching elements" }) { Text("Default layout") }
                        OutlinedButton(onClick = { persist(DefaultGamepadLayout.merge(keys, list)); msg = "Gamepad layout applied: D-pad, A/B/X/Y, R1/R2, L-stick click, Start (matched by element label)" }) { Text("Gamepad layout") }
                        TextButton(onClick = { persist(emptyList()) }) { Text("Clear") }
                    }
                    msg?.let { Muted(it) }
                    Muted("Default layout: W/A/S/D move the first stick or D-pad; Space=Jump, R=Reload, F=Interact, Shift=Sprint, Ctrl=Crouch, Esc=Pause (matched by element label).")
                }
            }
        }
    }
    val list = els
    if (adding && list != null) AddKeyDialog(list, onDismiss = { adding = false }) { b -> persist(keys + b); adding = false }
}

@Composable
private fun AddKeyDialog(els: List<MappingElement>, onDismiss: () -> Unit, onAdd: (KeyBinding) -> Unit) {
    var el by remember { mutableStateOf(els.firstOrNull()) }
    var dir by remember { mutableStateOf(Direction.UP) }
    var key by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val focus = remember { FocusRequester() }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add key binding") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { menu = true }) { Text("Element: ${el?.let { it.label.ifBlank { it.type.label } } ?: "-"}") }
                    DropdownMenu(menu, { menu = false }) { els.forEach { e -> DropdownMenuItem(text = { Text(e.label.ifBlank { e.type.label } + " (${e.type.label})") }, onClick = { el = e; menu = false }) } }
                }
                if (el?.type?.isContinuous == true) Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Direction.entries.filter { it != Direction.NONE }.forEach { d -> FilterChip(dir == d, { dir = d }, label = { Text(d.name.lowercase()) }) }
                }
                Box(Modifier.fillMaxWidth().height(64.dp).border(1.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                    .focusRequester(focus).focusable().clickable { focus.requestFocus() }
                    .onPreviewKeyEvent { ev ->
                        if (ev.type == KeyEventType.KeyDown) { key = ev.nativeKeyEvent.keyCode to modsOf(ev.nativeKeyEvent); true } else false
                    }, contentAlignment = Alignment.Center) {
                    Text(key?.let { (Mod.label(it.second).let { m -> if (m.isEmpty()) "" else "$m+" }) + Bindings.keyName(it.first) } ?: "Press the key (or combination) now")
                }
                Muted("Hold Ctrl/Shift/Alt while pressing to create a combination. Pressing a modifier alone binds that modifier key.")
            }
        },
        confirmButton = { TextButton(enabled = key != null && el != null, onClick = {
            val (code, mods) = key!!; val e = el!!
            // a lone modifier key must not require itself as a modifier
            val m = if (code == android.view.KeyEvent.KEYCODE_SHIFT_LEFT || code == android.view.KeyEvent.KEYCODE_SHIFT_RIGHT ||
                code == android.view.KeyEvent.KEYCODE_CTRL_LEFT || code == android.view.KeyEvent.KEYCODE_CTRL_RIGHT ||
                code == android.view.KeyEvent.KEYCODE_ALT_LEFT || code == android.view.KeyEvent.KEYCODE_ALT_RIGHT) 0 else mods
            onAdd(KeyBinding(keyCode = code, modifiers = m, elementUid = e.uid, direction = if (e.type.isContinuous) dir else Direction.NONE))
        }) { Text("Add") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

// =================================================================== Mouse mapping
@Composable
fun MouseScreen(onBack: () -> Unit, go: (String) -> Unit) {
    val app = appOf()
    val scope = rememberCoroutineScope()
    val (profiles, active, pick) = rememberProfiles()
    val devices by rememberInputDevices()
    var els by remember { mutableStateOf<List<MappingElement>?>(null) }
    var binds by remember { mutableStateOf<List<MouseBinding>>(emptyList()) }
    var sens by remember { mutableStateOf(SensitivityProfile()) }
    var log by remember { mutableStateOf("Move or click the mouse inside the pad") }
    var button by remember { mutableStateOf(MouseButton.LEFT) }
    var elMenu by remember { mutableStateOf(false) }
    var target by remember { mutableStateOf<MappingElement?>(null) }
    LaunchedEffect(active) {
        if (active > 0) { els = app.profiles.elements(active); binds = app.profiles.mouse(active); sens = app.profiles.effectiveSensitivity(active); target = els?.firstOrNull() } else els = emptyList()
    }
    fun persist(l: List<MouseBinding>) { binds = l; scope.launch { app.profiles.saveMouse(active, l) } }
    ScreenScaffold("Mouse mapping", onBack) {
        GlassCard {
            SectionTitle("What is supported")
            Muted("Android only delivers mouse input to the app that owns the window under the pointer. TEXTRA therefore cannot capture a mouse inside another app's game. Mouse mapping works inside the capture pad below (for example when TEXTRA is open in split-screen or a floating window next to the game), and it drives the same action engine as everything else.")
            StatusRow("Mouse detected", devices.any { it.second.contains("mouse") }, devices.filter { it.second.contains("mouse") }.joinToString { it.first }.ifBlank { "none connected" })
        }
        GlassCard {
            SectionTitle("Capture pad")
            Box(Modifier.fillMaxWidth().height(150.dp).background(Color(0xFF0B0F14), RoundedCornerShape(12.dp))
                .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        val prev = BooleanArray(5)
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull() ?: continue
                            if (ch.type != PointerType.Mouse) continue
                            val rt = app.runtime
                            fun check(now: Boolean, was: Boolean, b: MouseButton, name: String) {
                                if (now != was) { rt.onMouseButton(b, now); log = "$name ${if (now) "down" else "up"}" }
                            }
                            val b = ev.buttons
                            val now = booleanArrayOf(b.isPrimaryPressed, b.isSecondaryPressed, b.isTertiaryPressed, b.isBackPressed, b.isForwardPressed)
                            check(now[0], prev[0], MouseButton.LEFT, "Left"); check(now[1], prev[1], MouseButton.RIGHT, "Right")
                            check(now[2], prev[2], MouseButton.MIDDLE, "Middle"); check(now[3], prev[3], MouseButton.BACK, "Back")
                            check(now[4], prev[4], MouseButton.FORWARD, "Forward")
                            for (i in 0..4) prev[i] = now[i]
                            if (ev.type == PointerEventType.Scroll) {
                                val dy = ch.scrollDelta.y
                                log = "Scroll ${if (dy < 0) "up" else "down"}"
                                rt.onMouseButton(if (dy < 0) MouseButton.SCROLL_UP else MouseButton.SCROLL_DOWN, true)
                            } else if (ev.type == PointerEventType.Move) {
                                val d = ch.position - ch.previousPosition
                                if (d.getDistance() > 0f) { rt.onMouseMove(d.x, d.y); log = "Move dx=%.0f dy=%.0f".format(d.x, d.y) }
                            }
                        }
                    }
                }, contentAlignment = Alignment.Center) { Text(log) }
            Muted("Bound actions fire only while mapping is running (start it from the Floating overlay screen).")
        }
        GlassCard {
            SectionTitle("Bindings")
            ProfilePicker(profiles, active, pick)
            val list = els
            when {
                list == null -> LoadingState()
                active == 0L -> EmptyState("No profile", "Create a profile in the Mapping tab first.")
                list.isEmpty() -> EmptyState("No elements", "Add controls in the Mapping Studio first.")
                else -> {
                    binds.forEach { b ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${b.button.label}  →  ${list.firstOrNull { it.uid == b.elementUid }?.let { it.label.ifBlank { it.type.label } } ?: "(deleted)"}", Modifier.weight(1f))
                            TextButton(onClick = { persist(binds - b) }) { Text("Remove") }
                        }
                    }
                    if (binds.isEmpty()) Muted("No mouse bindings yet.")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        var bm by remember { mutableStateOf(false) }
                        Box { OutlinedButton(onClick = { bm = true }) { Text(button.label) }
                            DropdownMenu(bm, { bm = false }) { MouseButton.entries.forEach { m -> DropdownMenuItem(text = { Text(m.label) }, onClick = { button = m; bm = false }) } } }
                        Box { OutlinedButton(onClick = { elMenu = true }) { Text("→ ${target?.let { it.label.ifBlank { it.type.label } } ?: "-"}") }
                            DropdownMenu(elMenu, { elMenu = false }) { list.forEach { e -> DropdownMenuItem(text = { Text(e.label.ifBlank { e.type.label }) }, onClick = { target = e; elMenu = false }) } } }
                    }
                    Button(enabled = target != null, onClick = {
                        val t = target!!
                        if (button == MouseButton.MOVE && !t.type.isContinuous) log = "Pointer movement needs a joystick element"
                        else persist(binds.filterNot { it.button == button } + MouseBinding(button = button, elementUid = t.uid))
                    }) { Text("Add / replace binding") }
                    Muted("“Pointer movement (look)” must target a Joystick: mouse motion moves that stick and decays to centre when you stop.")
                }
            }
        }
        GlassCard {
            SectionTitle("Mouse sensitivity")
            SliderRow("Mouse look", sens.mouse, 0.1f..3f) { sens = sens.copy(mouse = it) }
            Button(enabled = active > 0, onClick = { scope.launch { app.profiles.saveSensitivityFor(active, sens) } }) { Text("Save for this profile") }
            Muted("Scales TEXTRA's own mouse-to-stick movement only.")
        }
    }
}
