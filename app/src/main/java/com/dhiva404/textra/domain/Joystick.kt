package com.dhiva404.textra.domain

import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

data class JoystickConfig(
    val deadZone: Float = 0.1f,
    val sensX: Float = 1f,
    val sensY: Float = 1f,
    val maxDisplacement: Float = 1f,
    /** 0 = none, 0.9 = very smooth (exponential smoothing of the output). */
    val smoothing: Float = 0f,
    /** When released, glide back to the centre before lifting the pointer. */
    val returnToCenter: Boolean = true,
)

/**
 * Per-joystick sensitivity (the "Sensitivity Settings" sheet). [global] = use the profile's joystick settings unchanged.
 * Otherwise X/Y gains apply separately while the stick is pushed to the left half (lx, ly) or the right half (rx, ry).
 * [accel] = touch acceleration: small pushes already move faster.
 */
data class JoySens(
    val global: Boolean = true,
    val lx: Float = 1f, val ly: Float = 1f, val rx: Float = 1f, val ry: Float = 1f,
    val accel: Boolean = false,
) {
    fun encode() = if (this == JoySens()) "" else "${if (global) 1 else 0}|$lx|$ly|$rx|$ry|${if (accel) 1 else 0}"
    companion object {
        fun decode(s: String?): JoySens = try {
            if (s.isNullOrBlank()) JoySens() else s.split("|").let { p ->
                JoySens(p[0] == "1", p[1].toFloat().coerceIn(0.05f, 10f), p[2].toFloat().coerceIn(0.05f, 10f),
                    p[3].toFloat().coerceIn(0.05f, 10f), p[4].toFloat().coerceIn(0.05f, 10f), p.getOrNull(5) == "1")
            }
        } catch (e: Exception) { JoySens() }
    }
}

object JoyShaper {
    /** Applies [j] to an already computed stick output. */
    fun shape(j: JoySens, out: JoystickOutput, maxDisplacement: Float): JoystickOutput {
        if (j.global && !j.accel) return out
        var x = out.x; var y = out.y
        if (!j.global) {
            val left = x < 0f
            x *= if (left) j.lx else j.rx
            y *= if (left) j.ly else j.ry
        }
        if (j.accel) {
            val m = hypot(x, y)
            if (m > 0f) { val m2 = Math.pow(m.toDouble(), 0.6).toFloat(); x *= m2 / m; y *= m2 / m }
        }
        val m = hypot(x, y)
        if (m > maxDisplacement && m > 0f) { x *= maxDisplacement / m; y *= maxDisplacement / m }
        return JoystickOutput(x, y)
    }
}

data class JoystickOutput(val x: Float, val y: Float) {
    val magnitude: Float get() = hypot(x, y)
    /** 0 = right, 90 = up (screen y grows downward). */
    val angleDegrees: Float
        get() = ((Math.toDegrees(atan2(-y.toDouble(), x.toDouble())) + 360.0) % 360.0).toFloat()
}

object JoystickEngine {
    val ZERO = JoystickOutput(0f, 0f)

    /** rawX/rawY: stick deflection in units of the stick radius (-1..1 nominal). Returns scaled displacement. */
    fun compute(c: JoystickConfig, rawX: Float, rawY: Float): JoystickOutput {
        val m = hypot(rawX, rawY)
        val dz = c.deadZone.coerceIn(0f, 0.99f)
        if (m == 0f || m < dz) return ZERO
        val scaledM = (min(m, 1f) - dz) / (1f - dz)
        var x = rawX / m * scaledM * c.sensX
        var y = rawY / m * scaledM * c.sensY
        val mag = hypot(x, y)
        if (mag > c.maxDisplacement && mag > 0f) {
            x *= c.maxDisplacement / mag
            y *= c.maxDisplacement / mag
        }
        return JoystickOutput(x, y)
    }

    /** Exponential smoothing step. smoothing 0 returns target unchanged. */
    fun smooth(prev: JoystickOutput, target: JoystickOutput, smoothing: Float): JoystickOutput {
        val s = smoothing.coerceIn(0f, 0.95f)
        if (s == 0f) return target
        return JoystickOutput(prev.x + (target.x - prev.x) * (1 - s), prev.y + (target.y - prev.y) * (1 - s))
    }

    /** Digital direction (keyboard / D-pad) -> raw stick vector; diagonals are normalized to length 1. */
    fun fromDirections(up: Boolean, down: Boolean, left: Boolean, right: Boolean): Pair<Float, Float> {
        val dx = (if (right) 1f else 0f) - (if (left) 1f else 0f)
        val dy = (if (down) 1f else 0f) - (if (up) 1f else 0f)
        val len = hypot(dx, dy)
        return if (len == 0f) Pair(0f, 0f) else Pair(dx / len, dy / len)
    }
}

data class SensitivityProfile(
    val x: Float = 1f, val y: Float = 1f, val swipe: Float = 1f,
    val leftSide: Float = 1f, val rightSide: Float = 1f,
    val mouse: Float = 1f,
)

/** This is TEXTRA's own mapping sensitivity; it does not change system or game sensitivity. */
object SensitivityCalculator {
    fun apply(p: SensitivityProfile, dx: Float, dy: Float, normX: Float): Pair<Float, Float> {
        val side = if (normX < 0.5f) p.leftSide else p.rightSide
        return Pair(dx * p.x * side, dy * p.y * side)
    }
    /** Swipe end point scaled around the start point by the swipe factor (clamped to the screen). */
    fun scaleSwipe(from: NormPoint, to: NormPoint, factor: Float): NormPoint =
        CoordinateMapper.clamp(NormPoint(from.x + (to.x - from.x) * factor, from.y + (to.y - from.y) * factor))
    /** Relative mouse movement (pixels) -> raw stick vector, clamped to the unit circle. */
    fun mouseToStick(p: SensitivityProfile, dxPx: Float, dyPx: Float, pxPerUnit: Float = 60f): Pair<Float, Float> {
        val x = dxPx * p.mouse * p.x / pxPerUnit
        val y = dyPx * p.mouse * p.y / pxPerUnit
        val m = hypot(x, y)
        return if (m > 1f) Pair(x / m, y / m) else Pair(x, y)
    }
}

data class SensitivityPreset(val id: Long = 0, val profileId: Long? = null, val name: String, val values: SensitivityProfile = SensitivityProfile())

object SensitivityPresets {
    val builtIn: List<Pair<String, SensitivityProfile>> = listOf(
        "Default" to SensitivityProfile(),
        "Precise" to SensitivityProfile(x = 0.6f, y = 0.6f, swipe = 0.8f, mouse = 0.7f),
        "Fast" to SensitivityProfile(x = 1.6f, y = 1.6f, swipe = 1.4f, mouse = 1.5f),
        "Left-handed bias" to SensitivityProfile(leftSide = 1.3f, rightSide = 0.8f),
    )
}
