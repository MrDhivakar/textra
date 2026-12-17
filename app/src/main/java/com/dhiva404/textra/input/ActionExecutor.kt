package com.dhiva404.textra.input

import com.dhiva404.textra.domain.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/** Runs MappingActions on the active backend. Every result is recorded; nothing is reported as success unless the backend says so. */
class ActionExecutor(
    private val scope: CoroutineScope,
    private val backend: () -> InputBackend,
    private val screen: () -> ScreenSize,
    private val insets: () -> Insets = { Insets.ZERO },
) {
    private val jobs = ConcurrentHashMap<String, Job>()
    private val nextPointer = AtomicInteger(100)
    val lastResult = MutableStateFlow<InjectionResult?>(null)

    fun screenSize(): ScreenSize = screen()
    fun pixels(p: NormPoint): Pair<Float, Float> = CoordinateMapper.toPixels(p, screen(), insets())
    fun normalized(px: Float, py: Float): NormPoint = CoordinateMapper.toNormalized(px, py, screen(), insets())

    fun trigger(key: String, action: MappingAction): Job {
        jobs.remove(key)?.cancel()
        val job = scope.launch {
            // Never let an exception escape: it would cancel the whole scope / crash the app. Show it as a failure instead.
            lastResult.value = try { run(action) }
            catch (e: CancellationException) { throw e }
            catch (t: Throwable) { InjectionResult.Failed("${t.javaClass.simpleName}: ${t.message}") }
        }
        jobs[key] = job
        job.invokeOnCompletion { jobs.remove(key, job) }
        return job
    }

    /** E.g. key released / overlay disabled / permission revoked. Hold actions release their pointer. */
    fun cancel(key: String) { jobs.remove(key)?.cancel() }

    fun isActive(key: String): Boolean = jobs[key]?.isActive == true

    fun anyJobActive(): Boolean = jobs.values.any { it.isActive }

    fun activePointers(): Int = backend().activePointers()

    suspend fun releaseIdleAnchor() = backend().releaseIdle(8000)

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        scope.launch(NonCancellable) { backend().cancelAll() }
    }

    /** Runs one action to completion in the caller's coroutine (used by script playback). Cancelling the caller releases held pointers. */
    suspend fun execute(a: MappingAction): InjectionResult = run(a).also { lastResult.value = it }

    private suspend fun run(a: MappingAction): InjectionResult {
        val b = backend()
        fun px(p: NormPoint) = pixels(p)
        return when (a) {
            is MappingAction.Tap -> px(a.p).let { b.tap(it.first, it.second, a.durationMs) }
            is MappingAction.DoubleTap -> {
                val (x, y) = px(a.p)
                val r = b.tap(x, y, a.durationMs)
                if (r !is InjectionResult.Success) r else { delay(a.gapMs); b.tap(x, y, a.durationMs) }
            }
            is MappingAction.RepeatTap -> {
                val (x, y) = px(a.p)
                var n = 0
                var last: InjectionResult = InjectionResult.Success
                while (currentCoroutineContext().isActive && (a.maxCount == null || n < a.maxCount)) {
                    last = b.tap(x, y, a.durationMs)
                    if (last !is InjectionResult.Success) break
                    n++
                    waitMs(a.intervalMs)
                }
                last
            }
            is MappingAction.Hold -> {
                val (x, y) = px(a.p)
                val id = nextPointer.getAndIncrement()
                val down = b.touchDown(id, x, y)
                if (down !is InjectionResult.Success) return down
                try {
                    if (a.durationMs != null) delay(a.durationMs) else awaitCancellation()
                } finally {
                    withContext(NonCancellable) { b.touchUp(id) }
                }
                InjectionResult.Success
            }
            is MappingAction.Swipe -> {
                val f = px(a.from); val t = px(a.to)
                b.swipe(f.first, f.second, t.first, t.second, a.durationMs)
            }
            is MappingAction.MultiTarget -> b.injectMultiTouch(a.targets.map {
                val (x, y) = px(it.p); PointerTap(x, y, it.delayMs, it.holdMs, it.repeat, it.intervalMs, it.maxCount)
            })
            is MappingAction.Delay -> { delay(a.ms); InjectionResult.Success }
            is MappingAction.Pinch -> runPinch(b, a)
            is MappingAction.Sequence -> {
                var r: InjectionResult = InjectionResult.Success
                for (st in a.steps) {
                    r = run(st.action)
                    if (r !is InjectionResult.Success) break
                    if (st.delayAfterMs > 0) delay(st.delayAfterMs)
                }
                r
            }
        }
    }
    /** Two real pointers moving together via touchDown/touchMove/touchUp. Backends that cannot hold two pointers answer Unsupported. */
    private suspend fun runPinch(b: InputBackend, a: MappingAction.Pinch): InjectionResult {
        val idA = nextPointer.getAndIncrement(); val idB = nextPointer.getAndIncrement()
        var aDown = false; var bDown = false
        try {
            val (s1, s2) = ScriptMath.pinchPoints(a.center, a.startSpan, a.endSpan, 0f)
            val (x1, y1) = pixels(s1); val (x2, y2) = pixels(s2)
            b.touchDown(idA, x1, y1).let { if (it !is InjectionResult.Success) return it }; aDown = true
            b.touchDown(idB, x2, y2).let { if (it !is InjectionResult.Success) return it }; bDown = true
            val steps = (a.durationMs / PINCH_STEP_MS).toInt().coerceIn(2, 120)
            for (i in 1..steps) {
                delay(a.durationMs / steps)
                val (p1, p2) = ScriptMath.pinchPoints(a.center, a.startSpan, a.endSpan, i / steps.toFloat())
                val (mx1, my1) = pixels(p1); val (mx2, my2) = pixels(p2)
                b.touchMove(idA, mx1, my1).let { if (it !is InjectionResult.Success) return it }
                b.touchMove(idB, mx2, my2).let { if (it !is InjectionResult.Success) return it }
            }
            return InjectionResult.Success
        } finally {
            withContext(NonCancellable) { if (bDown) b.touchUp(idB); if (aDown) b.touchUp(idA) }
        }
    }

    private companion object { const val PINCH_STEP_MS = 16L }
}

/** Continuous analog stick driven through touchDown/touchMove/touchUp; never emulated with repeated taps. */
class JoystickSession(
    private val backend: InputBackend,
    private val pointerId: Int,
    private val centerX: Float,
    private val centerY: Float,
    private val radiusPx: Float,
    private val config: JoystickConfig,
) {
    suspend fun start() = backend.touchDown(pointerId, centerX, centerY)
    suspend fun update(rawX: Float, rawY: Float): InjectionResult {
        val o = JoystickEngine.compute(config, rawX, rawY)
        return backend.touchMove(pointerId, centerX + o.x * radiusPx, centerY + o.y * radiusPx)
    }
    suspend fun moveTo(o: JoystickOutput): InjectionResult =
        backend.touchMove(pointerId, centerX + o.x * radiusPx, centerY + o.y * radiusPx)
    suspend fun end() = backend.touchUp(pointerId)
}