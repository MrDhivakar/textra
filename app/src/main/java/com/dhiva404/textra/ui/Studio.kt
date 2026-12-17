package com.dhiva404.textra.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dhiva404.textra.TextraApp
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class StudioState(
    val loading: Boolean = true, val error: String? = null,
    val profile: MappingProfile? = null,
    val elements: List<MappingElement> = emptyList(),
    val joystick: JoystickConfig = JoystickConfig(),
    val selectedId: Long? = null, val dirty: Boolean = false,
    val canUndo: Boolean = false, val canRedo: Boolean = false, val message: String? = null,
    val background: Bitmap? = null,
)

class StudioVM(private val app: Application, private val profileId: Long) : AndroidViewModel(app) {
    private val tx = app as TextraApp
    private val repo = tx.profiles
    private val undo = ArrayDeque<List<MappingElement>>()
    private val redo = ArrayDeque<List<MappingElement>>()
    private var nextId = 1L
    var state by mutableStateOf(StudioState()); private set

    init { reload() }

    fun reload() {
        viewModelScope.launch {
            try {
                val p = repo.profile(profileId)
                if (p == null) { state = StudioState(loading = false, error = "Profile not found"); return@launch }
                val els = repo.elements(profileId).map { it.copy(id = nextId++) }
                val js = repo.joystick(profileId)
                val bg = p.backgroundUri?.let { loadBitmap(it) }
                state = StudioState(loading = false, profile = p, elements = els, joystick = js, background = bg)
            } catch (e: Exception) { state = StudioState(loading = false, error = e.message ?: "Load failed") }
        }
    }

    private suspend fun loadBitmap(uri: String): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            val cr = app.contentResolver
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            cr.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, o) }
            var sample = 1
            while (max(o.outWidth, o.outHeight) / sample > 1600) sample *= 2
            cr.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
        }.getOrNull()
    }

    private fun flags() { state = state.copy(canUndo = undo.isNotEmpty(), canRedo = redo.isNotEmpty()) }
    /** Call once at the start of any change so it forms one undo step. */
    fun snapshot() { undo.addLast(state.elements); if (undo.size > 100) undo.removeFirst(); redo.clear(); flags() }
    private fun set(list: List<MappingElement>) { state = state.copy(elements = list, dirty = true, message = null) }
    fun toast(m: String) { state = state.copy(message = m) }

    fun select(id: Long?) { state = state.copy(selectedId = id) }

    fun add(type: ElementType) {
        val max = Limits.maxElements(tx.billing.entitlement.value)
        if (state.elements.size >= max) { toast("Free plan allows $max elements per profile. Upgrade to PRO for more."); return }
        snapshot()
        val defaultColor = kotlinx.coroutines.runBlocking { tx.settings.current().buttonColor }   // one quick DataStore read
        val big = type.isContinuous
        val e = MappingElement(id = nextId++, type = type, label = type.label.take(10),
            colorArgb = defaultColor, w = if (big) 0.25f else 0.12f, h = if (big) 0.25f else 0.12f,
            holdMs = if (type == ElementType.HOLD) 0 else 500,
            targets = if (type.usesTargets) listOf(Target(NormPoint(0.6f, 0.4f))) else emptyList())
        set(state.elements + e); state = state.copy(selectedId = e.id)
    }

    fun update(id: Long, f: (MappingElement) -> MappingElement) { set(state.elements.map { if (it.id == id) f(it) else it }) }
    fun drag(id: Long, dx: Float, dy: Float, what: Int) = update(id) {
        when (what) {
            1 -> it.copy(ctrlX = (it.controlX + dx).coerceIn(0f, 1f), ctrlY = (it.controlY + dy).coerceIn(0f, 1f))
            2 -> it.copy(endX = (it.endX + dx).coerceIn(0f, 1f), endY = (it.endY + dy).coerceIn(0f, 1f))
            else -> it.copy(x = (it.x + dx).coerceIn(0f, 1f), y = (it.y + dy).coerceIn(0f, 1f))
        }
    }
    fun snapToGrid(id: Long, step: Float) = update(id) {
        fun s(v: Float) = ((v / step).roundToInt() * step).coerceIn(0f, 1f)
        it.copy(x = s(it.x), y = s(it.y), ctrlX = if (it.hasSeparateControl) s(it.ctrlX) else it.ctrlX, ctrlY = if (it.hasSeparateControl) s(it.ctrlY) else it.ctrlY)
    }
    fun delete(id: Long) { snapshot(); set(state.elements.filterNot { it.id == id }); state = state.copy(selectedId = null) }
    fun duplicate(id: Long) {
        val e = state.elements.firstOrNull { it.id == id } ?: return
        if (state.elements.size >= Limits.maxElements(tx.billing.entitlement.value)) { toast("Element limit of your plan reached"); return }
        snapshot()
        val c = e.copy(id = nextId++, uid = java.util.UUID.randomUUID().toString(), x = (e.x + 0.03f).coerceAtMost(1f), y = (e.y + 0.03f).coerceAtMost(1f))
        set(state.elements + c); state = state.copy(selectedId = c.id)
    }
    fun undo() { if (undo.isEmpty()) return; redo.addLast(state.elements); set(undo.removeLast()); flags() }
    fun redo() { if (redo.isEmpty()) return; undo.addLast(state.elements); set(redo.removeLast()); flags() }
    fun setJoystick(c: JoystickConfig) { state = state.copy(joystick = c, dirty = true) }
    fun setOrientation(o: Orientation) { state.profile?.let { state = state.copy(profile = it.copy(orientation = o), dirty = true) } }

    fun setBackground(uri: Uri?) = viewModelScope.launch {
        if (uri != null) runCatching { app.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        repo.setBackground(profileId, uri?.toString())
        state = state.copy(background = uri?.let { loadBitmap(it.toString()) }, message = if (uri == null) "Background removed" else "Background set")
    }

    fun applyDefaultKeys() = viewModelScope.launch {
        repo.saveKeys(profileId, DefaultKeyLayout.apply(state.elements)); toast("Default keyboard layout applied (save first if you added elements)")
    }

    fun save() = viewModelScope.launch {
        try {
            val p = state.profile
            if (p != null) repo.setOrientation(profileId, p.orientation)
            repo.saveElements(profileId, state.elements)
            repo.saveJoystick(profileId, state.joystick)
            val uids = state.elements.map { it.uid }.toSet()   // drop bindings of deleted elements
            repo.saveKeys(profileId, repo.keys(profileId).filter { it.elementUid in uids })
            repo.saveMouse(profileId, repo.mouse(profileId).filter { it.elementUid in uids })
            state = state.copy(dirty = false, message = "Saved")
        } catch (e: Exception) { state = state.copy(message = "Save failed: ${e.message}") }
    }

    fun test(el: MappingElement) = viewModelScope.launch {
        val a = el.toAction()
        if (a == null) { toast("Joysticks are tested from the floating overlay"); return@launch }
        toast("Testing in 3 seconds - switch to your game or any app")
        delay(3000)
        tx.executor.trigger("studio-test", a).join()
        val r = tx.executor.lastResult.value
        toast(when (r) {
            com.dhiva404.textra.input.InjectionResult.Success -> "Backend reported the gesture as completed (the app under it may still ignore it)"
            is com.dhiva404.textra.input.InjectionResult.Unsupported -> "Unsupported: ${r.reason}"
            is com.dhiva404.textra.input.InjectionResult.Failed -> "Failed: ${r.reason}"
            null -> "No result"
        })
        if (el.type == ElementType.HOLD || el.type == ElementType.REPEAT_TAP || el.type == ElementType.KEYBOARD_BINDING || el.type == ElementType.MOUSE_BINDING) {
            delay(1500); tx.executor.cancel("studio-test")
        }
    }

    companion object {
        fun factory(app: Application, id: Long) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : androidx.lifecycle.ViewModel> create(modelClass: Class<T>): T = StudioVM(app, id) as T
        }
    }
}

private val Swatches = listOf(0xFF00E5FF, 0xFF8B5CF6, 0xFF38BDF8, 0xFFF472B6, 0xFF2EE6A6, 0xFFFFC857, 0xFFFFFFFF).map { it.toInt() }

@Composable
fun StudioScreen(profileId: Long, onBack: () -> Unit, go: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as TextraApp
    val vm: StudioVM = viewModel(key = "studio$profileId", factory = StudioVM.factory(app, profileId))
    val st = vm.state
    val ent by rememberEntitlement()
    var addDialog by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf(false) }
    var snap by remember { mutableStateOf(true) }
    var grid by remember { mutableStateOf(true) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    var leaving by remember { mutableStateOf(false) }
    val sel = st.elements.firstOrNull { it.id == st.selectedId }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.setBackground(uri) }

    fun tryBack() { if (st.dirty) leaving = true else { app.ads.mappingActive = { false }; onBack() } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = ::tryBack) { Text("Back") }
            Text(st.profile?.name ?: "", Modifier.weight(1f), fontSize = 16.sp, maxLines = 1)
            TextButton(onClick = vm::undo, enabled = st.canUndo) { Text("Undo") }
            TextButton(onClick = vm::redo, enabled = st.canRedo) { Text("Redo") }
            Button(onClick = vm::save, enabled = st.dirty) { Text("Save") }
        }
        if (!st.loading && st.error == null) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { addDialog = true }) { Text("Add") }
            FilterChip(preview, { preview = !preview }, label = { Text("Preview") })
            FilterChip(grid, { grid = !grid }, label = { Text("Grid") })
            FilterChip(snap, { snap = !snap }, label = { Text("Snap") })
            TextButton(onClick = { scale = (scale * 1.25f).coerceAtMost(4f) }) { Text("+") }
            TextButton(onClick = { scale = (scale / 1.25f).coerceAtLeast(1f); if (scale == 1f) offset = Offset.Zero }) { Text("−") }
            TextButton(onClick = { scale = 1f; offset = Offset.Zero }) { Text("1:1") }
        }
        st.message?.let { Text(it, color = MaterialTheme.colorScheme.secondary, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp)) }
        when {
            st.loading -> LoadingState("Loading layout…")
            st.error != null -> Column(Modifier.padding(16.dp)) { ErrorState(st.error) { vm.reload() } }
            else -> {
                val screen = remember { DeviceInfo.screenSize(ctx) }
                val landscape = st.profile?.orientation != Orientation.PORTRAIT
                val ar = if (landscape) max(screen.widthPx, screen.heightPx).toFloat() / min(screen.widthPx, screen.heightPx)
                else min(screen.widthPx, screen.heightPx).toFloat() / max(screen.widthPx, screen.heightPx)
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF05080C))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 4f)
                            offset = if (scale == 1f) Offset.Zero else offset + pan
                        }
                    }, contentAlignment = Alignment.Center) {
                    val density = LocalDensity.current
                    val availW = constraints.maxWidth.toFloat(); val availH = constraints.maxHeight.toFloat()
                    var cw = availW; var ch = cw / ar
                    if (ch > availH) { ch = availH; cw = ch * ar }
                    val shortSide = min(cw, ch)
                    Box(Modifier.size(with(density) { cw.toDp() }, with(density) { ch.toDp() })
                        .graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
                        .background(Color(0xFF0A0F16)).border(1.dp, Cyan.copy(alpha = 0.4f))
                        .clickable(enabled = !preview) { vm.select(null) }) {
                        st.background?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize().alpha(0.55f), contentScale = ContentScale.FillBounds) }
                        Canvas(Modifier.fillMaxSize()) {
                            if (grid && !preview) {
                                val stepX = size.width / 20f; val stepY = size.height / 20f
                                for (i in 0..20) {
                                    val c = if (i == 10) Color(0x5500E5FF) else Color(0x1A00E5FF)
                                    drawLine(c, Offset(i * stepX, 0f), Offset(i * stepX, size.height)); drawLine(c, Offset(0f, i * stepY), Offset(size.width, i * stepY))
                                }
                            }
                            // alignment guides for the selected element
                            sel?.takeIf { !preview }?.let { s ->
                                val xs = st.elements.filter { it.id != s.id }.map { it.x } + 0.5f
                                val ys = st.elements.filter { it.id != s.id }.map { it.y } + 0.5f
                                xs.filter { abs(it - s.x) < 0.008f }.forEach { drawLine(Violet, Offset(it * size.width, 0f), Offset(it * size.width, size.height), 2f) }
                                ys.filter { abs(it - s.y) < 0.008f }.forEach { drawLine(Violet, Offset(0f, it * size.height), Offset(size.width, it * size.height), 2f) }
                            }
                            // swipe lines / extra targets of the selected element
                            sel?.takeIf { !preview }?.let { s ->
                                val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                                if (s.type == ElementType.SWIPE) drawLine(Color(s.colorArgb), Offset(s.x * size.width, s.y * size.height), Offset(s.endX * size.width, s.endY * size.height), 3f, pathEffect = dash)
                                if (s.hasSeparateControl) drawLine(Color(s.colorArgb).copy(alpha = 0.5f), Offset(s.x * size.width, s.y * size.height), Offset(s.ctrlX * size.width, s.ctrlY * size.height), 2f, pathEffect = dash)
                                s.targets.forEach { t -> drawCircle(Color(s.colorArgb), 10f, Offset(t.p.x * size.width, t.p.y * size.height), style = androidx.compose.ui.graphics.drawscope.Stroke(3f)) }
                            }
                        }
                        if (st.elements.isEmpty()) Text("Empty layout. Tap “Add” to place an element.", Modifier.align(Alignment.Center))
                        st.elements.filter { it.visible || !preview }.forEach { e ->
                            ElementBox(e, e.x, e.y, cw, ch, shortSide, e.id == st.selectedId && !preview, !preview, e.label,
                                onSelect = { vm.select(e.id) }, onDragStart = { vm.select(e.id); vm.snapshot() },
                                onDrag = { dx, dy -> vm.drag(e.id, dx, dy, 0) }, onDragEnd = { if (snap) vm.snapToGrid(e.id, 0.025f) })
                            if (e.hasSeparateControl && !preview && e.id == st.selectedId)
                                ElementBox(e, e.ctrlX, e.ctrlY, cw, ch, shortSide, true, true, "ctrl",
                                    onSelect = { vm.select(e.id) }, onDragStart = { vm.snapshot() },
                                    onDrag = { dx, dy -> vm.drag(e.id, dx, dy, 1) }, onDragEnd = { if (snap) vm.snapToGrid(e.id, 0.025f) }, ghost = true)
                            if (e.type == ElementType.SWIPE && e.id == st.selectedId && !preview)
                                Box(Modifier.offset { IntOffset((e.endX * cw - 18).roundToInt(), (e.endY * ch - 18).roundToInt()) }.size(36.dp.let { with(density) { 36.dp } })
                                    .clip(CircleShape).background(Color(e.colorArgb)).pointerInput(e.id) {
                                        detectDragGestures(onDragStart = { vm.snapshot() }) { c, d -> c.consume(); vm.drag(e.id, d.x / cw, d.y / ch, 2) }
                                    })
                        }
                    }
                }
                if (!preview) PropertiesPanel(sel, vm, ent, onEdit = { editor = true }, go = go,
                    orientation = st.profile?.orientation ?: Orientation.LANDSCAPE, onPickBg = { pick.launch(arrayOf("image/*")) },
                    hasBg = st.background != null)
            }
        }
    }

    if (addDialog) AddElementDialog(onDismiss = { addDialog = false }, onPick = { vm.add(it); addDialog = false })
    if (editor && sel != null) ElementEditorDialog(sel, vm, ent, go) { editor = false }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, title = { Text("Unsaved changes") },
        text = { Text("Save this layout before leaving?") },
        confirmButton = { TextButton(onClick = { vm.save(); leaving = false; onBack() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = { leaving = false; onBack() }) { Text("Discard") } })
}

@Composable
private fun ElementBox(
    e: MappingElement, cx: Float, cy: Float, cw: Float, ch: Float, shortSide: Float, selected: Boolean, interactive: Boolean, label: String,
    onSelect: () -> Unit, onDragStart: () -> Unit, onDrag: (Float, Float) -> Unit, onDragEnd: () -> Unit, ghost: Boolean = false,
) {
    val density = LocalDensity.current
    val wE = e.w * shortSide; val hE = e.h * shortSide
    val shape = if (e.type.isContinuous || ghost) CircleShape else RoundedCornerShape(12.dp)
    val base = Modifier.offset { IntOffset((cx * cw - wE / 2).roundToInt(), (cy * ch - hE / 2).roundToInt()) }
        .size(with(density) { wE.toDp() }, with(density) { hE.toDp() })
        .alpha(if (e.enabled) e.opacity else e.opacity * 0.4f).clip(shape)
        .background(Color(e.colorArgb).copy(alpha = if (ghost) 0.12f else 0.35f))
        .border(if (selected) 3.dp else 1.dp, Color(e.colorArgb), shape)
    val m = if (interactive) base.clickable { onSelect() }.pointerInput(e.id, ghost) {
        detectDragGestures(onDragStart = { onDragStart() }, onDragEnd = onDragEnd, onDragCancel = onDragEnd) { c, d -> c.consume(); onDrag(d.x / cw, d.y / ch) }
    } else base
    Box(m, contentAlignment = Alignment.Center) { Text((e.icon + " " + label).trim(), fontSize = 11.sp, maxLines = 1) }
}

@Composable
private fun AddElementDialog(onDismiss: () -> Unit, onPick: (ElementType) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss, title = { Text("Add mapping element") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                ElementType.entries.filter { it != ElementType.SENSITIVITY }.forEach { t ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(t) }.padding(vertical = 8.dp)) {
                        Text(t.label, fontWeight = FontWeight.Bold); Muted(t.help)
                    }
                    HorizontalDivider()
                }
            }
        }, confirmButton = {}, dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}

@Composable
private fun CoordField(label: String, value: Float, onChange: (Float) -> Unit, modifier: Modifier = Modifier) {
    var t by remember { mutableStateOf("%.1f".format(value * 100)) }
    LaunchedEffect(value) { val p = t.toFloatOrNull(); if (p == null || abs(p / 100f - value) > 0.0006f) t = "%.1f".format(value * 100) }
    OutlinedTextField(t, { s -> t = s; s.toFloatOrNull()?.let { onChange((it / 100f).coerceIn(0f, 1f)) } }, label = { Text("$label %") },
        singleLine = true, modifier = modifier, textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp))
}

@Composable
private fun PropertiesPanel(e: MappingElement?, vm: StudioVM, ent: Entitlement, onEdit: () -> Unit, go: (String) -> Unit,
                            orientation: Orientation, onPickBg: () -> Unit, hasBg: Boolean) {
    Column(Modifier.fillMaxWidth().heightIn(max = 300.dp).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (e == null) {
            Muted("Select an element to edit its properties. Pinch to zoom, drag the background to pan.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { vm.setOrientation(if (orientation == Orientation.LANDSCAPE) Orientation.PORTRAIT else Orientation.LANDSCAPE) }) { Text(orientation.name.lowercase()) }
                OutlinedButton(onClick = onPickBg) { Text("Set preview image") }
                if (hasBg) TextButton(onClick = { vm.setBackground(null) }) { Text("Remove") }
            }
            Muted("Games can't be screenshotted by TEXTRA: pick a screenshot of your game as the preview background.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { vm.applyDefaultKeys() }) { Text("Default WASD keys") }
                OutlinedButton(onClick = { go("keyboard") }) { Text("Keyboard") }
                OutlinedButton(onClick = { go("mouse") }) { Text("Mouse") }
            }
            return@Column
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(e.label, { v -> vm.update(e.id) { it.copy(label = v.take(12)) } }, singleLine = true,
                label = { Text(e.type.label) }, modifier = Modifier.weight(1f))
            OutlinedTextField(e.icon, { v -> vm.update(e.id) { it.copy(icon = v.take(2)) } }, singleLine = true,
                label = { Text("Icon") }, modifier = Modifier.width(72.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(onClick = onEdit) { Text("Edit…") }
            TextButton(onClick = { vm.test(e) }) { Text("Test") }
            TextButton(onClick = { vm.duplicate(e.id) }) { Text("Duplicate") }
            TextButton(onClick = { vm.delete(e.id) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CoordField("X", e.x, { v -> vm.update(e.id) { it.copy(x = v) } }, Modifier.weight(1f))
            CoordField("Y", e.y, { v -> vm.update(e.id) { it.copy(y = v) } }, Modifier.weight(1f))
        }
        SliderRow("Width", e.w, 0.04f..0.5f) { v -> vm.update(e.id) { it.copy(w = v) } }
        SliderRow("Height", e.h, 0.04f..0.5f) { v -> vm.update(e.id) { it.copy(h = v) } }
        SliderRow("Opacity", e.opacity, 0.1f..1f) { v -> vm.update(e.id) { it.copy(opacity = v) } }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Swatches.forEach { c -> Box(Modifier.size(28.dp).clip(CircleShape).background(Color(c))
                .border(if (c == e.colorArgb) 3.dp else 0.dp, Color.White, CircleShape).clickable { vm.snapshot(); vm.update(e.id) { it.copy(colorArgb = c) } }) }
        }
        SwitchRow("Enabled", e.enabled) { v -> vm.snapshot(); vm.update(e.id) { it.copy(enabled = v) } }
        SwitchRow("Visible on overlay", e.visible) { v -> vm.snapshot(); vm.update(e.id) { it.copy(visible = v) } }
    }
}

// ---------------------------------------------------------------- editors (Button / Joystick / Multi-target)
@Composable
private fun ElementEditorDialog(e: MappingElement, vm: StudioVM, ent: Entitlement, go: (String) -> Unit, onClose: () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.Black) {
            Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(when { e.type.isContinuous -> "Joystick editor"; e.type.usesTargets -> "Multi-target editor"; else -> "Button editor" },
                        Modifier.weight(1f), fontSize = 22.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    Button(onClick = onClose) { Text("Done") }
                }
                Muted("${e.type.label}: ${e.type.help}")
                when {
                    e.type.isContinuous -> JoystickEditor(e, vm, ent, go)
                    e.type.usesTargets -> MultiTargetEditor(e, vm, ent, go)
                    else -> ButtonEditor(e, vm)
                }
                if (!e.type.isContinuous) SeparateControl(e, vm)
            }
        }
    }
}

@Composable
private fun SeparateControl(e: MappingElement, vm: StudioVM) {
    GlassCard {
        SectionTitle("Floating control position")
        Muted("By default the overlay shows a marker where the touch lands and your own taps pass through to the game. Enable a separate control to get a touchable on-screen button elsewhere that injects the touch at the target.")
        SwitchRow("Separate floating control", e.hasSeparateControl) { on ->
            vm.snapshot(); vm.update(e.id) { if (on) it.copy(ctrlX = (it.x - 0.2f).coerceIn(0.05f, 0.95f), ctrlY = it.y) else it.copy(ctrlX = -1f, ctrlY = -1f) }
        }
        if (e.hasSeparateControl) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            CoordField("Control X", e.ctrlX, { v -> vm.update(e.id) { it.copy(ctrlX = v) } }, Modifier.weight(1f))
            CoordField("Control Y", e.ctrlY, { v -> vm.update(e.id) { it.copy(ctrlY = v) } }, Modifier.weight(1f))
        }
    }
}

@Composable
private fun ButtonEditor(e: MappingElement, vm: StudioVM) {
    val ent by rememberEntitlement()
    val durR = Limits.tapDurationRange(ent); val intR = Limits.tapIntervalRange(ent); val delR = Limits.tapDelayRange(ent)
    GlassCard {
        SectionTitle("Action")
        SliderRow("Tap delay (ms)", e.tapDelayMs.toFloat().coerceIn(delR.first.toFloat(), delR.last.toFloat()), delR.first.toFloat()..delR.last.toFloat(), 0) { v -> vm.update(e.id) { it.copy(tapDelayMs = v.toLong()) } }
        if (e.type in setOf(ElementType.TAP, ElementType.DOUBLE_TAP, ElementType.REPEAT_TAP, ElementType.RELEASE)) {
            SliderRow("Tap duration (ms, 0 = 0.1 ms)", e.tapDurationMs.toFloat().coerceIn(durR.first.toFloat(), durR.last.toFloat()), durR.first.toFloat()..durR.last.toFloat(), 0) { v -> vm.update(e.id) { it.copy(tapDurationMs = v.toLong()) } }
        }
        if (e.type == ElementType.MULTI_TARGET) {
            Muted("Target 1 (this button's own position)")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TapMode.values().forEach { m -> FilterChip(e.mainMode == m, { vm.update(e.id) { it.copy(mainMode = m) } }, label = { Text(m.label) }) }
            }
            SliderRow("Target 1 tap duration (ms, 0 = 0.1 ms)", e.tapDurationMs.toFloat().coerceIn(durR.first.toFloat(), durR.last.toFloat()), durR.first.toFloat()..durR.last.toFloat(), 0) { v -> vm.update(e.id) { it.copy(tapDurationMs = v.toLong()) } }
            if (e.mainMode == TapMode.REPEAT) SliderRow("Target 1 repeat interval (ms)", e.repeatIntervalMs.toFloat().coerceIn(intR.first.toFloat(), intR.last.toFloat()), intR.first.toFloat()..intR.last.toFloat(), 0) { v -> vm.update(e.id) { it.copy(repeatIntervalMs = v.toLong()) } }
        }
        Muted("Button colour")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            com.dhiva404.textra.domain.ButtonColors.all.forEach { c ->
                Surface(Modifier.size(32.dp).clip(CircleShape).clickable { vm.update(e.id) { it.copy(colorArgb = c) } }
                    .border(if (e.colorArgb == c) 3.dp else 1.dp, if (e.colorArgb == c) Color.White else Color(0x44FFFFFF), CircleShape), color = Color(c)) {}
            }
        }
        if (e.type == ElementType.REPEAT_TAP || (e.type == ElementType.MULTI_TARGET && e.mainMode == TapMode.REPEAT)) {
            SliderRow("Repeat count (0 = endless)", e.repeatCount.toFloat(), 0f..500f, 0) { v -> vm.update(e.id) { it.copy(repeatCount = v.toInt()) } }
            SwitchRow("Tap once to start, tap again to stop", e.repeatToggle) { v -> vm.update(e.id) { it.copy(repeatToggle = v) } }
        }
        Limits.timingHint(ent).takeIf { it.isNotEmpty() }?.let { Muted(it) }
        when (e.type) {
            ElementType.REPEAT_TAP -> SliderRow("Repeat interval (ms, 0 = 0.1 ms)", e.repeatIntervalMs.toFloat().coerceIn(intR.first.toFloat(), intR.last.toFloat()), intR.first.toFloat()..intR.last.toFloat(), 0) { v -> vm.update(e.id) { it.copy(repeatIntervalMs = v.toLong()) } }
            ElementType.HOLD -> {
                SliderRow("Hold duration (ms)", e.holdMs.toFloat(), 0f..10000f, 0) { v -> vm.update(e.id) { it.copy(holdMs = v.toLong()) } }
                Muted("0 = hold for as long as the control/key is held.")
            }
            ElementType.SWIPE -> {
                SliderRow("Swipe duration (ms)", e.swipeMs.toFloat(), 30f..2000f, 0) { v -> vm.update(e.id) { it.copy(swipeMs = v.toLong()) } }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CoordField("End X", e.endX, { v -> vm.update(e.id) { it.copy(endX = v) } }, Modifier.weight(1f))
                    CoordField("End Y", e.endY, { v -> vm.update(e.id) { it.copy(endY = v) } }, Modifier.weight(1f))
                }
                Muted("The swipe length is also scaled by the profile's swipe sensitivity.")
            }
            ElementType.RELEASE -> Muted("Taps the target when the control or key is released.")
            ElementType.KEYBOARD_BINDING, ElementType.MOUSE_BINDING -> Muted("Assign the key / mouse button on the Keyboard or Mouse screen. The finger stays down while it is held.")
            else -> {}
        }
        Button(onClick = { vm.test(e) }) { Text("Test (3 s delay)") }
    }
}

@Composable
private fun JoystickEditor(e: MappingElement, vm: StudioVM, ent: Entitlement, go: (String) -> Unit) {
    val cfg = vm.state.joystick
    val pro = Limits.advancedJoystick(ent)
    GlassCard {
        SectionTitle("This stick")
        SliderRow("Radius (size)", e.w, 0.08f..0.5f) { v -> vm.update(e.id) { it.copy(w = v, h = v) } }
        SliderRow("Element sensitivity", e.sensitivity, 0.1f..3f) { v -> vm.update(e.id) { it.copy(sensitivity = v) } }
        SectionTitle("Profile joystick settings")
        SliderRow("Dead zone", cfg.deadZone, 0f..0.6f) { vm.setJoystick(cfg.copy(deadZone = it)) }
        SliderRow("X sensitivity", cfg.sensX, 0.1f..3f) { vm.setJoystick(cfg.copy(sensX = it)) }
        SliderRow("Y sensitivity", cfg.sensY, 0.1f..3f) { vm.setJoystick(cfg.copy(sensY = it)) }
        if (!pro) ProLockedNote("Max displacement, smoothing and return-to-center are PRO") { go("premium") }
        SliderRow("Max displacement", cfg.maxDisplacement, 0.2f..1f) { if (pro) vm.setJoystick(cfg.copy(maxDisplacement = it)) }
        SliderRow("Smoothing", cfg.smoothing, 0f..0.9f) { if (pro) vm.setJoystick(cfg.copy(smoothing = it)) }
        SwitchRow("Return to centre on release", cfg.returnToCenter, enabled = pro) { vm.setJoystick(cfg.copy(returnToCenter = it)) }
        Muted("The stick holds ONE continuous pointer and moves it (touchDown / touchMove / touchUp). It is never emulated with repeated taps. Needs a backend that supports continuous touch.")
        Muted("D-pad keys: assign W/A/S/D on the Keyboard screen. The stick position is the touch's centre in the game.")
    }
}

@Composable
private fun MultiTargetEditor(e: MappingElement, vm: StudioVM, ent: Entitlement, go: (String) -> Unit) {
    val app = appOf()
    val scope = rememberCoroutineScope()
    val maxT = Limits.maxTargets(ent)
    val caps = remember { app.engine.active().getCapabilities() }
    val pid = vm.state.profile?.id ?: 0L
    val presets by app.profiles.observeMultiPresets(pid).collectAsState(initial = emptyList())
    var presetName by remember { mutableStateOf("") }
    val seq = e.type == ElementType.SEQUENCE
    GlassCard {
        SectionTitle(if (seq) "Steps (run one after another)" else "Targets (touched at the same time)")
        if (!seq && !caps.canMultiTouch) Warn("The current backend (${app.engine.active().name}) cannot do simultaneous multi-touch on this device. Connect Shizuku for real multi-pointer input.")
        else if (!seq) Muted("Backend: ${app.engine.active().name}, up to ${caps.maxSimultaneousPointers} pointers.")
        Muted("Target 1 is the element position (its tap mode is set in Action above). Extra targets below are Target 2, 3 ...  Extra targets below (max ${maxT} on your plan).")
        e.targets.forEachIndexed { i, t ->
            Surface(color = Color(0xFF0B0F14), shape = RoundedCornerShape(12.dp)) {
                Column(Modifier.padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Target ${i + 2}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        if (i > 0) TextButton(onClick = { vm.snapshot(); vm.update(e.id) { el -> el.copy(targets = el.targets.toMutableList().also { l -> val x = l.removeAt(i); l.add(i - 1, x) }) } }) { Text("↑") }
                        if (i < e.targets.size - 1) TextButton(onClick = { vm.snapshot(); vm.update(e.id) { el -> el.copy(targets = el.targets.toMutableList().also { l -> val x = l.removeAt(i); l.add(i + 1, x) }) } }) { Text("↓") }
                        TextButton(onClick = { vm.snapshot(); vm.update(e.id) { el -> el.copy(targets = el.targets.filterIndexed { j, _ -> j != i }) } }) { Text("Remove") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CoordField("X", t.p.x, { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(p = o.p.copy(x = v)) else o }) } }, Modifier.weight(1f))
                        CoordField("Y", t.p.y, { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(p = o.p.copy(y = v)) else o }) } }, Modifier.weight(1f))
                    }
                    SliderRow(if (seq) "Wait before (ms)" else "Delay (ms)", t.delayMs.toFloat(), 0f..2000f, 0) { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(delayMs = v.toLong()) else o }) } }
                    SliderRow("Hold (ms)", t.holdMs.toFloat(), 10f..3000f, 0) { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(holdMs = v.toLong()) else o }) } }
                    SwitchRow("Double tap", t.doubleTap) { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(doubleTap = v, repeat = if (v) false else o.repeat) else o }) } }
                    if (!seq) {
                        SwitchRow("Release tap (when let go)", t.onRelease) { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(onRelease = v, repeat = if (v) false else o.repeat, doubleTap = if (v) false else o.doubleTap) else o }) } }
                        SwitchRow("Repeat tap (while pressed)", t.repeat) { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(repeat = v, doubleTap = if (v) false else o.doubleTap) else o }) } }
                        if (t.repeat) SliderRow("Repeat interval (ms, 0 = 0.1 ms)", t.intervalMs.toFloat().coerceIn(10f, 1000f), 10f..1000f, 0) { v -> vm.update(e.id) { el -> el.copy(targets = el.targets.mapIndexed { j, o -> if (j == i) o.copy(intervalMs = v.toLong()) else o }) } }
                    }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                if (e.targets.size >= maxT) vm.toast("Target limit reached for your plan") else {
                    vm.snapshot(); vm.update(e.id) { el -> el.copy(targets = el.targets + Target(NormPoint((0.5f + 0.05f * el.targets.size).coerceAtMost(0.95f), 0.5f))) }
                }
            }) { Text("Add target") }
            OutlinedButton(onClick = { vm.test(e) }) { Text("Test (3 s)") }
        }
        if (e.targets.size >= maxT && maxT < 10) ProLockedNote("More targets with PRO") { go("premium") }
        SectionTitle("Presets")
        presets.forEach { (id, np) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("${np.first} (${np.second.size})", Modifier.weight(1f))
                TextButton(onClick = { vm.snapshot(); vm.update(e.id) { el -> el.copy(targets = np.second.take(maxT)) } }) { Text("Apply") }
                TextButton(onClick = { scope.launch { app.profiles.deleteMultiPreset(id) } }) { Text("Delete") }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(presetName, { presetName = it.take(30) }, label = { Text("Preset name") }, singleLine = true, modifier = Modifier.weight(1f))
            Button(enabled = presetName.isNotBlank() && pid > 0, onClick = { scope.launch { app.profiles.saveMultiPreset(pid, presetName, e.targets); presetName = "" } }) { Text("Save") }
        }
    }
}
