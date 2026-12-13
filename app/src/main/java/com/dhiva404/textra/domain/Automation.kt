package com.dhiva404.textra.domain

import java.util.UUID
import kotlin.math.abs
import kotlin.math.hypot

/** When an automation script stops by itself. The user can always stop it manually. */
sealed interface StopRule {
    data object Infinite : StopRule
    data class ForDuration(val ms: Long) : StopRule
    data class ForCycles(val cycles: Int) : StopRule

    /** [cyclesDone] = fully completed cycles, [elapsedMs] = time since the script started. */
    fun reached(cyclesDone: Int, elapsedMs: Long): Boolean = when (this) {
        Infinite -> false
        is ForDuration -> elapsedMs >= ms
        is ForCycles -> cyclesDone >= cycles
    }
}

/** Small random variation so repeated taps are not pixel/millisecond identical. 0 = off. */
data class Jitter(
    /** Max offset of a touch point, as a fraction of the screen's shorter side (0..0.05). */
    val positionNorm: Float = 0f,
    /** Max change of waits/hold times, in percent (0..50). */
    val timingPercent: Int = 0,
) {
    val enabled get() = positionNorm > 0f || timingPercent > 0

    /** [rnd] must return values in -1..1. */
    fun point(p: NormPoint, screen: ScreenSize, rnd: () -> Float): NormPoint {
        if (positionNorm <= 0f) return p
        val short = minOf(screen.widthPx, screen.heightPx).toFloat()
        val dx = rnd() * positionNorm * short / screen.widthPx
        val dy = rnd() * positionNorm * short / screen.heightPx
        return NormPoint((p.x + dx).coerceIn(0f, 1f), (p.y + dy).coerceIn(0f, 1f))
    }

    fun time(ms: Long, rnd: () -> Float): Long {
        if (timingPercent <= 0 || ms <= 0) return ms
        return (ms + (ms * timingPercent / 100f * rnd()).toLong()).coerceAtLeast(1)
    }
}

/** One recorded or hand-made step. [waitBeforeMs] is the pause before the step starts. */
sealed interface ScriptStep {
    val waitBeforeMs: Long
    data class Tap(val p: NormPoint, val holdMs: Long = 50, override val waitBeforeMs: Long = 0) : ScriptStep
    data class Swipe(val from: NormPoint, val to: NormPoint, val durationMs: Long = 300, override val waitBeforeMs: Long = 0) : ScriptStep
    /** Two fingers on the horizontal axis through [center]; spans are fractions of the screen width. startSpan > endSpan = pinch in. */
    data class Pinch(val center: NormPoint, val startSpan: Float, val endSpan: Float, val durationMs: Long = 400, override val waitBeforeMs: Long = 0) : ScriptStep
}

data class AutomationScript(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val steps: List<ScriptStep> = emptyList(),
    val stop: StopRule = StopRule.ForCycles(1),
    val jitter: Jitter = Jitter(),
    /** Pause between two cycles. */
    val cycleDelayMs: Long = 200,
    /** If set, this app is opened before the first cycle. */
    val launchPackage: String? = null,
    /** Informational: the game this script was made for. */
    val gamePackage: String? = null,
) {
    companion object {
        const val MIN_STEP_GAP_MS = 10L
        const val MAX_STEPS = 500
    }
}

/** Turns a step into a MappingAction (shared action model), applying jitter. */
fun ScriptStep.toAction(jitter: Jitter, screen: ScreenSize, rnd: () -> Float): MappingAction = when (this) {
    is ScriptStep.Tap -> jitter.point(p, screen, rnd).let { pt ->
        val hold = jitter.time(holdMs, rnd).coerceAtLeast(1)
        if (hold <= 80) MappingAction.Tap(pt) else MappingAction.Hold(pt, hold) // short taps use the backend's one-shot tap
    }
    is ScriptStep.Swipe -> MappingAction.Swipe(jitter.point(from, screen, rnd), jitter.point(to, screen, rnd), jitter.time(durationMs, rnd).coerceAtLeast(10))
    is ScriptStep.Pinch -> MappingAction.Pinch(jitter.point(center, screen, rnd), startSpan, endSpan, jitter.time(durationMs, rnd).coerceAtLeast(50))
}

/**
 * Turns raw single-finger touch events from the recording overlay into steps.
 * Feed events in order; finger movement below [tapSlop] (normalized) counts as a tap.
 */
class TouchRecorder(private val tapSlop: Float = 0.02f) {
    private val out = mutableListOf<ScriptStep>()
    private var downAt = 0L
    private var downP: NormPoint? = null
    private var lastP: NormPoint? = null
    private var lastEndAt: Long? = null
    private var maxDist = 0f
    private var startedAt: Long? = null

    val steps: List<ScriptStep> get() = out.toList()
    val isFingerDown get() = downP != null

    fun down(p: NormPoint, timeMs: Long) {
        if (downP != null) return
        if (startedAt == null) startedAt = timeMs
        downP = p; lastP = p; downAt = timeMs; maxDist = 0f
    }

    fun move(p: NormPoint) {
        val d = downP ?: return
        lastP = p
        maxDist = maxOf(maxDist, hypot(p.x - d.x, p.y - d.y))
    }

    fun up(p: NormPoint, timeMs: Long) {
        val d = downP ?: return
        val dur = (timeMs - downAt).coerceAtLeast(1)
        val wait = lastEndAt?.let { (downAt - it).coerceAtLeast(0) } ?: 0L
        out += if (maxOf(maxDist, hypot(p.x - d.x, p.y - d.y)) < tapSlop)
            ScriptStep.Tap(d, dur.coerceIn(1, 5_000), wait)
        else ScriptStep.Swipe(d, p, dur.coerceIn(10, 10_000), wait)
        downP = null; lastP = null; lastEndAt = timeMs
        if (out.size > AutomationScript.MAX_STEPS) out.removeAt(0)
    }

    /** Cancels a finger that is still down (e.g. recording stopped mid-gesture). */
    fun abandon() { downP = null; lastP = null }
}

object ScriptMath {
    /** Points of a pinch at progress t (0..1). Returns (leftFinger, rightFinger) in normalized coordinates. */
    fun pinchPoints(center: NormPoint, startSpan: Float, endSpan: Float, t: Float): Pair<NormPoint, NormPoint> {
        val span = startSpan + (endSpan - startSpan) * t.coerceIn(0f, 1f)
        val half = span / 2f
        return NormPoint((center.x - half).coerceIn(0f, 1f), center.y) to NormPoint((center.x + half).coerceIn(0f, 1f), center.y)
    }
    @Suppress("unused") fun same(a: Float, b: Float) = abs(a - b) < 1e-6f
}
