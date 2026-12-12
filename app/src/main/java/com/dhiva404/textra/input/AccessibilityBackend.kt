package com.dhiva404.textra.input

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.Path
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume

/**
 * Standard backend using AccessibilityService.dispatchGesture (no root, no hidden APIs).
 * Multi-touch = several strokes in one GestureDescription (limited by getMaxStrokeCount()).
 * Continuous touch = chained strokes via StrokeDescription.continueStroke (API 26+).
 * NOTE: not yet verified on a physical device; behaviour varies by OEM and some games ignore it.
 */
class AccessibilityBackend : InputBackend {
    override val name = "Accessibility gestures"

    private class Ptr(var stroke: StrokeDescription, var x: Float, var y: Float)
    private val mutex = Mutex()
    private var ptrs = LinkedHashMap<Int, Ptr>()

    override suspend fun connect() = isAvailable()
    override suspend fun disconnect() { cancelAll() }
    override fun isAvailable() = TextraAccessibilityService.instance != null

    override fun getCapabilities(): BackendCapabilities {
        val max = GestureDescription.getMaxStrokeCount()
        return BackendCapabilities(
            canTap = true, canSwipe = true, canContinuousTouch = true,
            canMultiTouch = max > 1, maxSimultaneousPointers = max,
            notes = "Requires TEXTRA's accessibility service to be enabled. Injection reaches apps that accept " +
                "accessibility gestures; some games or secure screens may ignore it.",
        )
    }

    private fun path(x1: Float, y1: Float, x2: Float = x1, y2: Float = y1) =
        Path().apply { moveTo(x1, y1); if (x1 != x2 || y1 != y2) lineTo(x2, y2) }

    private suspend fun dispatch(g: GestureDescription): InjectionResult {
        val svc = TextraAccessibilityService.instance
            ?: return InjectionResult.Failed("Accessibility service is not enabled")
        return suspendCancellableCoroutine { cont ->
            val accepted = svc.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(d: GestureDescription?) { if (cont.isActive) cont.resume(InjectionResult.Success) }
                override fun onCancelled(d: GestureDescription?) {
                    if (cont.isActive) cont.resume(InjectionResult.Failed("Gesture cancelled by the system"))
                }
            }, null)
            if (!accepted && cont.isActive) cont.resume(InjectionResult.Failed("Gesture rejected by the system"))
        }
    }

    private suspend inline fun guarded(block: () -> InjectionResult): InjectionResult =
        try { block() } catch (e: IllegalArgumentException) { InjectionResult.Failed("Invalid gesture: ${e.message}") }

    override suspend fun tap(x: Float, y: Float, durationMs: Long) = guarded {
        dispatch(GestureDescription.Builder()
            .addStroke(StrokeDescription(path(x, y), 0, durationMs.coerceAtLeast(1))).build())
    }

    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) = guarded {
        dispatch(GestureDescription.Builder()
            .addStroke(StrokeDescription(path(x1, y1, x2, y2), 0, durationMs.coerceAtLeast(1))).build())
    }

    override suspend fun injectMultiTouch(taps: List<PointerTap>): InjectionResult {
        if (taps.isEmpty()) return InjectionResult.Failed("No targets")
        val max = GestureDescription.getMaxStrokeCount()
        if (taps.size > max) return InjectionResult.Unsupported("Device supports at most $max simultaneous pointers")
        return guarded {
            val b = GestureDescription.Builder()
            taps.forEach { b.addStroke(StrokeDescription(path(it.x, it.y), it.delayMs, it.holdMs.coerceAtLeast(1))) }
            dispatch(b.build())
        }
    }

    // ---- continuous multi-pointer touch ----
    private suspend fun step(moves: Map<Int, Pair<Float, Float>>, ends: Set<Int>, news: Map<Int, Pair<Float, Float>>): InjectionResult {
        val max = GestureDescription.getMaxStrokeCount()
        if (ptrs.size + news.size > max) return InjectionResult.Unsupported("Device supports at most $max simultaneous pointers")
        return guarded {
            val b = GestureDescription.Builder()
            val next = LinkedHashMap<Int, Ptr>()
            for ((id, p) in ptrs) {
                val t = moves[id] ?: Pair(p.x, p.y)
                val end = id in ends
                val s = p.stroke.continueStroke(path(p.x, p.y, t.first, t.second), 0, STEP_MS, !end)
                b.addStroke(s)
                if (!end) next[id] = Ptr(s, t.first, t.second)
            }
            for ((id, pt) in news) {
                val s = StrokeDescription(path(pt.first, pt.second), 0, STEP_MS, true)
                b.addStroke(s); next[id] = Ptr(s, pt.first, pt.second)
            }
            val r = dispatch(b.build())
            ptrs = if (r is InjectionResult.Success) next else LinkedHashMap()
            r
        }
    }

    override suspend fun touchDown(pointerId: Int, x: Float, y: Float) = mutex.withLock {
        if (pointerId in ptrs) InjectionResult.Failed("Pointer $pointerId already down")
        else step(emptyMap(), emptySet(), mapOf(pointerId to Pair(x, y)))
    }

    override suspend fun touchMove(pointerId: Int, x: Float, y: Float) = mutex.withLock {
        if (pointerId !in ptrs) InjectionResult.Failed("Pointer $pointerId is not down")
        else step(mapOf(pointerId to Pair(x, y)), emptySet(), emptyMap())
    }

    override suspend fun touchUp(pointerId: Int) = mutex.withLock {
        if (pointerId !in ptrs) InjectionResult.Failed("Pointer $pointerId is not down")
        else step(emptyMap(), setOf(pointerId), emptyMap())
    }

    override suspend fun cancelAll() {
        mutex.withLock {
            if (ptrs.isNotEmpty()) step(emptyMap(), ptrs.keys.toSet(), emptyMap())
            ptrs = LinkedHashMap()
        }
    }

    private companion object { const val STEP_MS = 16L }
}
