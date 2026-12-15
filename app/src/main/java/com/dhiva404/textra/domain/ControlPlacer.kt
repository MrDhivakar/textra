package com.dhiva404.textra.domain

import kotlin.math.hypot
import kotlin.math.max

/**
 * Decides where every saved button is shown as a floating control while the game is running.
 *
 * Rule: the finger touches the CONTROL, the injected touch lands on the TARGET. A control must never sit on top of a
 * target (an injected touch would hit TEXTRA's own window instead of the game). So:
 *  - a button that has a saved separate control keeps it (position and size stay exactly as saved),
 *  - a button without one (or whose control would cover a target) gets a free spot automatically,
 *  - the target, size, type, timing and every other saved detail are never changed.
 */
object ControlPlacer {
    private class Circle(val x: Float, val y: Float, val r: Float)

    fun place(els: List<MappingElement>, screen: ScreenSize, scale: Float = 1f): List<MappingElement> {
        if (els.isEmpty()) return els
        val w = screen.widthPx.toFloat(); val h = screen.heightPx.toFloat()
        if (w <= 0f || h <= 0f) return els
        val short = minOf(w, h)
        fun ctrlRadius(e: MappingElement) = max(e.w * short * scale, 0.07f * short) / 2f

        // every spot where an injected touch can land
        val targets = ArrayList<Circle>()
        val tr = 0.05f * short
        els.forEach { e ->
            if (!e.enabled || e.type == ElementType.SENSITIVITY) return@forEach
            if (e.type.isContinuous) targets += Circle(e.x * w, e.y * h, max(e.w * short / 2f, tr))
            else {
                targets += Circle(e.x * w, e.y * h, tr)
                e.targets.forEach { targets += Circle(it.p.x * w, it.p.y * h, tr) }
                if (e.type == ElementType.SWIPE) targets += Circle(e.endX * w, e.endY * h, tr)
            }
        }
        fun hitsTarget(cx: Float, cy: Float, r: Float) = targets.any { hypot(it.x - cx, it.y - cy) < it.r + r }

        val placed = ArrayList<Circle>()
        val out = ArrayList<MappingElement>(els.size)
        val pending = ArrayList<Int>()
        els.forEachIndexed { i, e ->
            if (e.type == ElementType.SENSITIVITY) { out += e; return@forEachIndexed }   // editor-only marker, no control in the game
            val r = ctrlRadius(e)
            if (e.hasSeparateControl && !hitsTarget(e.ctrlX * w, e.ctrlY * h, r)) {
                placed += Circle(e.ctrlX * w, e.ctrlY * h, r); out += e
            } else { out += e; pending += i }
        }
        pending.forEach { i ->
            val e = els[i]; val r = ctrlRadius(e)
            val spots = candidates(e.type.isContinuous)
            val spot = spots.firstOrNull { (nx, ny) ->
                val cx = nx * w; val cy = ny * h
                !hitsTarget(cx, cy, r) && placed.none { hypot(it.x - cx, it.y - cy) < it.r + r } &&
                    cx - r >= 0f && cx + r <= w && cy - r >= 0f && cy + r <= h
            } ?: spots.firstOrNull { (nx, ny) -> !hitsTarget(nx * w, ny * h, r) } ?: spots.last()
            placed += Circle(spot.first * w, spot.second * h, r)
            out[i] = e.copy(ctrlX = spot.first, ctrlY = spot.second)
        }
        return out
    }

    /**
     * "Sensitivity" elements are invisible in the game: a joystick whose circle (or game-stick target) is under the centre of
     * a Sensitivity element simply uses that element's sensitivity settings. Only used for the running copy, never saved.
     */
    fun merge(els: List<MappingElement>, screen: ScreenSize, scale: Float = 1f): List<MappingElement> {
        val sens = els.filter { it.type == ElementType.SENSITIVITY && it.enabled }
        if (sens.isEmpty()) return els
        val w = screen.widthPx.toFloat(); val h = screen.heightPx.toFloat()
        val short = minOf(w, h)
        return els.map { e ->
            if (!e.type.isContinuous) return@map e
            val r = max(e.w * short * scale, 0.07f * short) / 2f
            val s = sens.firstOrNull { s ->
                hypot(s.x * w - e.controlX * w, s.y * h - e.controlY * h) <= r ||
                    hypot(s.x * w - e.x * w, s.y * h - e.y * h) <= r
            }
            if (s == null) e else e.copy(joy = s.joy)
        }
    }

    private fun candidates(stick: Boolean): List<Pair<Float, Float>> {
        val list = ArrayList<Pair<Float, Float>>()
        if (stick) {
            for (x in listOf(0.16f, 0.28f, 0.40f, 0.52f, 0.64f, 0.76f, 0.88f)) for (y in listOf(0.70f, 0.55f, 0.40f, 0.25f)) list += x to y
        } else {
            for (x in listOf(0.92f, 0.82f, 0.72f, 0.62f, 0.52f, 0.42f, 0.32f, 0.22f, 0.12f))
                for (y in listOf(0.14f, 0.26f, 0.38f, 0.50f, 0.62f, 0.74f, 0.86f)) list += x to y
        }
        return list
    }
}
