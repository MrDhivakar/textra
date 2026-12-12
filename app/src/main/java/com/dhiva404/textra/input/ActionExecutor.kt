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
        val job = scope.launch { lastResult.value = run(action) }
        jobs[key] = job
        job.invokeOnCompletion { jobs.remove(key, job) }
        return job
    }

    /** E.g. key released / overlay disabled / permission revoked. Hold actions release their pointer. */
    fun cancel(key: String) { jobs.remove(key)?.cancel() }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        scope.launch(NonCancellable) { backend().cancelAll() }
    }

    private suspend fun run(a: MappingAction): InjectionResult {
        val b = backend()
        fun px(p: NormPoint) = pixels(p)
        return when (a) {
            is MappingAction.Tap -> px(a.p).let { b.tap(it.first, it.second) }
            is MappingAction.DoubleTap -> {
                val (x, y) = px(a.p)
                val r = b.tap(x, y)
                if (r !is InjectionResult.Success) r else { delay(a.gapMs); b.tap(x, y) }
            }
            is MappingAction.RepeatTap -> {
                val (x, y) = px(a.p)
                var n = 0
                var last: InjectionResult = InjectionResult.Success
                while (currentCoroutineContext().isActive && (a.maxCount == null || n < a.maxCount)) {
                    last = b.tap(x, y)
                    if (last !is InjectionResult.Success) break
                    n++
                    delay(a.intervalMs)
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
                val (x, y) = px(it.p); PointerTap(x, y, it.delayMs, it.holdMs)
            })
            is MappingAction.Delay -> { delay(a.ms); InjectionResult.Success }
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
