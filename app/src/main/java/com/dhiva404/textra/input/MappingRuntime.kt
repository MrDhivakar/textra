package com.dhiva404.textra.input

import com.dhiva404.textra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.min

/**
 * ONE action engine for every kind of control: floating buttons, keyboard keys, mouse buttons and the D-pad all end
 * up in press()/release()/stickInput(), which turn the configured MappingElement into MappingActions for the
 * [ActionExecutor] / backend. There is no separate business logic per input source.
 */
class MappingRuntime(
    private val executor: ActionExecutor,
    private val backend: () -> InputBackend,
    private val scope: CoroutineScope,
) {
    data class Loaded(
        val profile: MappingProfile,
        val elements: List<MappingElement>,
        val keys: List<KeyBinding> = emptyList(),
        val mouse: List<MouseBinding> = emptyList(),
        val joystick: JoystickConfig = JoystickConfig(),
        val sensitivity: SensitivityProfile = SensitivityProfile(),
    )

    private val lock = Any()
    private val _loaded = MutableStateFlow<Loaded?>(null)
    val loaded: StateFlow<Loaded?> = _loaded
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running
    val lastResult get() = executor.lastResult

    private var byUid: Map<String, MappingElement> = emptyMap()
    private val pressedKeys = HashMap<Int, KeyBinding>()
    private val pressedMouse = HashMap<MouseButton, List<MouseBinding>>()
    private val dirs = HashMap<String, MutableSet<Direction>>()
    private val sticks = HashMap<String, Stick>()
    private val pressedElements = HashSet<String>()
    private val pointerIds = AtomicInteger(300)
    private var lookJob: Job? = null

    fun load(l: Loaded?): Unit = synchronized(lock) {
        releaseAllLocked()
        _loaded.value = l
        byUid = l?.elements?.associateBy { it.uid } ?: emptyMap()
    }

    fun start(): Boolean = synchronized(lock) {
        if (_loaded.value == null) return false
        _running.value = true; true
    }

    /** User stopped mapping / game closed / overlay disabled / permission revoked / service disconnected. */
    /** True when no control, key or stick is currently held. */
    fun isIdle(): Boolean = synchronized(lock) { pressedElements.isEmpty() && sticks.isEmpty() && pressedKeys.isEmpty() && pressedMouse.isEmpty() }

    fun stop(): Unit = synchronized(lock) { _running.value = false; releaseAllLocked() }

    private fun releaseAllLocked() {
        lookJob?.cancel(); lookJob = null
        sticks.values.forEach { it.cancelNow() }
        sticks.clear(); pressedKeys.clear(); pressedMouse.clear(); dirs.clear(); pressedElements.clear()
        executor.cancelAll()
    }

    // ------------------------------------------------------------ element level
    fun press(uid: String): Boolean = synchronized(lock) {
        val el = byUid[uid] ?: return false
        if (!_running.value || !el.enabled) return false
        // A release that never arrived must not leave the button dead: press again re-triggers unless it is really still running.
        if (!pressedElements.add(uid) && executor.isActive("el:$uid")) return true
        when (el.type) {
            ElementType.RELEASE -> {}
            ElementType.JOYSTICK, ElementType.DPAD -> return false // driven by stickInput / directions
            else -> if (el.repeatToggle && (el.type == ElementType.REPEAT_TAP || el.type == ElementType.MULTI_TARGET) && executor.isActive("el:$uid")) {
                executor.cancel("el:$uid")                        // toggle mode: the second tap stops the repeating
            } else el.toAction()?.let { executor.trigger("el:$uid", withSwipeSensitivity(el, it)) }
        }
        true
    }

    fun release(uid: String): Unit = synchronized(lock) {
        val el = byUid[uid] ?: return
        if (!pressedElements.remove(uid)) return
        when (el.type) {
            ElementType.KEYBOARD_BINDING, ElementType.MOUSE_BINDING -> executor.cancel("el:$uid")
            // endless repeat stops when the control is released; counted repeat finishes its taps; toggle mode keeps running
            ElementType.REPEAT_TAP -> if (el.stopsOnRelease()) executor.cancel("el:$uid")
            ElementType.HOLD -> if (el.holdMs <= 0) executor.cancel("el:$uid")
            // a multi-target button with a repeating target keeps tapping until the control is released
            ElementType.MULTI_TARGET -> {
                if (el.stopsOnRelease()) executor.cancel("el:$uid")
                // "Release Tap" targets fire now, when the control is let go
                el.releaseAction()?.let { executor.trigger("el:$uid:rel", it) }
            }
            ElementType.RELEASE -> if (_running.value) executor.trigger("el:$uid", MappingAction.Tap(NormPoint(el.x, el.y), el.tapDurationMs))
            else -> {}
        }
    }

    private fun withSwipeSensitivity(el: MappingElement, a: MappingAction): MappingAction {
        val s = _loaded.value?.sensitivity ?: return a
        return if (a is MappingAction.Swipe) a.copy(to = SensitivityCalculator.scaleSwipe(a.from, a.to, s.swipe)) else a
    }

    // ------------------------------------------------------------ analog stick (floating joystick, D-pad, mouse look)
    /** rawX/rawY: deflection in stick radii, -1..1. (0,0) releases the stick. */
    fun stickInput(uid: String, rawX: Float, rawY: Float): Unit = synchronized(lock) {
        val el = byUid[uid] ?: return
        if (!el.type.isContinuous || !el.enabled) return
        if (!_running.value) return
        val zero = rawX == 0f && rawY == 0f
        var st = sticks[uid]
        if (st == null) {
            if (zero) return
            st = Stick(el); sticks[uid] = st
        }
        st.send(rawX, rawY)
        if (zero) { st.finish(); sticks.remove(uid) }
    }

    private fun pushDirections(el: MappingElement) {
        val d = dirs[el.uid].orEmpty()
        val (x, y) = JoystickEngine.fromDirections(Direction.UP in d, Direction.DOWN in d, Direction.LEFT in d, Direction.RIGHT in d)
        stickInput(el.uid, x, y)
    }

    private inner class Stick(val el: MappingElement) {
        private val ch = Channel<Pair<Float, Float>>(Channel.CONFLATED)
        private val job: Job

        init {
            val l = _loaded.value
            val base = l?.joystick ?: JoystickConfig()
            val cfg = base.copy(sensX = base.sensX * el.sensitivity, sensY = base.sensY * el.sensitivity)
            val screen = executor.screenSize()
            val (cx, cy) = executor.pixels(NormPoint(el.x, el.y))
            val radius = el.w * min(screen.widthPx, screen.heightPx) / 2f
            val id = pointerIds.getAndIncrement()
            val session = JoystickSession(backend(), id, cx, cy, radius, cfg)
            job = scope.launch {
                var started = false
                var prev = JoystickEngine.ZERO
                var target = JoystickEngine.ZERO
                try {
                    while (isActive) {
                        val settled = abs(prev.x - target.x) + abs(prev.y - target.y) < 0.004f
                        val msg = if (settled) {
                            val r = ch.receiveCatching()
                            if (r.isClosed) break
                            r.getOrNull()
                        } else {
                            val r = ch.tryReceive()
                            if (r.isClosed && !started) break      // finger lifted while we were retrying: nothing left to do
                            r.getOrNull()
                        }
                        if (msg != null) target = JoyShaper.shape(el.joy, JoystickEngine.compute(cfg, msg.first, msg.second), cfg.maxDisplacement)
                        if (!started) {
                            if (target == JoystickEngine.ZERO) continue
                            val r = session.start()
                            executor.lastResult.value = r
                            // One refused DOWN must not kill the stick for the whole press (it did while a repeat button was
                            // injecting at the same time): try again shortly while the finger is still on it.
                            if (r !is InjectionResult.Success) { delay(30); continue }
                            started = true
                        }
                        prev = JoystickEngine.smooth(prev, target, cfg.smoothing)
                        if (cfg.smoothing == 0f) prev = target
                        val r = session.moveTo(prev)
                        if (r !is InjectionResult.Success) {
                            // Same here: a single refused MOVE used to end the stick until the finger was lifted and put back.
                            executor.lastResult.value = r
                            withContext(NonCancellable) { session.end() }
                            started = false; prev = JoystickEngine.ZERO
                            delay(30); continue
                        }
                        if (!settled || cfg.smoothing > 0f) delay(16)
                    }
                    if (started && cfg.returnToCenter) {
                        for (i in 3 downTo 0) { session.moveTo(JoystickOutput(prev.x * i / 4f, prev.y * i / 4f)); delay(16) }
                    }
                } finally {
                    if (started) withContext(NonCancellable) { session.end() }
                }
            }
        }

        fun send(x: Float, y: Float) { ch.trySend(Pair(x, y)) }
        fun finish() { ch.close() }
        fun cancelNow() { ch.close(); job.cancel() }
    }

    // ------------------------------------------------------------ physical keyboard
    /** Returns true when the event was consumed (the key is bound in the active profile). */
    fun onKey(k: KeyInput): Boolean = synchronized(lock) {
        val l = _loaded.value ?: return false
        if (!k.down) {
            val b = pressedKeys.remove(k.keyCode) ?: return false
            releaseBinding(b.elementUid, b.direction)
            return true
        }
        if (!_running.value) return false
        if (k.repeat) return pressedKeys.containsKey(k.keyCode)
        val b = Bindings.find(l.keys, k.keyCode, k.modifiers) ?: return false
        val el = byUid[b.elementUid] ?: return false
        if (!el.enabled) return false
        pressedKeys[k.keyCode] = b
        pressBinding(el, b.direction)
        true
    }

    private fun pressBinding(el: MappingElement, d: Direction) {
        if (d != Direction.NONE || el.type.isContinuous) {
            dirs.getOrPut(el.uid) { mutableSetOf() }.add(d)
            dirs[el.uid]?.remove(Direction.NONE)
            pushDirections(el)
        } else press(el.uid)
    }

    private fun releaseBinding(uid: String, d: Direction) {
        val el = byUid[uid] ?: return
        if (d != Direction.NONE || el.type.isContinuous) {
            dirs[uid]?.remove(d); pushDirections(el)
        } else release(uid)
    }

    // ------------------------------------------------------------ physical mouse (only reachable from a supported capture surface)
    fun onMouseButton(button: MouseButton, down: Boolean): Boolean = synchronized(lock) {
        val l = _loaded.value ?: return false
        if (!down) {
            val bs = pressedMouse.remove(button) ?: return false
            bs.forEach { release(it.elementUid) }
            return true
        }
        if (!_running.value) return false
        val bs = Bindings.findMouse(l.mouse, button)
        if (bs.isEmpty()) return false
        pressedMouse[button] = bs
        bs.forEach { press(it.elementUid) }
        if (button == MouseButton.SCROLL_UP || button == MouseButton.SCROLL_DOWN) {
            scope.launch { delay(40); onMouseButton(button, false) }
        }
        true
    }

    /** Relative pointer movement -> the stick bound to MOVE ("look"). Decays to centre when movement stops. */
    fun onMouseMove(dxPx: Float, dyPx: Float): Boolean = synchronized(lock) {
        val l = _loaded.value ?: return false
        if (!_running.value) return false
        val b = Bindings.findMouse(l.mouse, MouseButton.MOVE).firstOrNull() ?: return false
        val (x, y) = SensitivityCalculator.mouseToStick(l.sensitivity, dxPx, dyPx)
        stickInput(b.elementUid, x, y)
        lookJob?.cancel()
        lookJob = scope.launch { delay(120); synchronized(lock) { stickInput(b.elementUid, 0f, 0f) } }
        true
    }
}
