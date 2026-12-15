package com.dhiva404.textra.domain

import java.util.UUID

data class NormPoint(val x: Float, val y: Float)
data class ScreenSize(val widthPx: Int, val heightPx: Int)
data class Insets(val left: Int = 0, val top: Int = 0, val right: Int = 0, val bottom: Int = 0) {
    companion object { val ZERO = Insets() }
}

enum class Orientation { PORTRAIT, LANDSCAPE }

enum class ElementType(val label: String, val help: String = "") {
    TAP("Tap", "One tap at the target."),
    DOUBLE_TAP("Double tap", "Two quick taps at the target."),
    REPEAT_TAP("Repeat tap", "Taps repeatedly while pressed."),
    HOLD("Hold", "Holds a finger down. Hold duration 0 = while pressed."),
    RELEASE("Release", "Taps when the control/key is released."),
    SWIPE("Swipe", "Swipes from the element to the end point."),
    MULTI_TARGET("Multi-target", "Touches several points at the same time."),
    JOYSTICK("Joystick", "Analog stick with continuous pointer movement."),
    DPAD("D-pad", "Four direction stick (keys/buttons)."),
    SEQUENCE("Action sequence", "Runs several taps one after another."),
    KEYBOARD_BINDING("Keyboard binding", "Finger held while the bound key is held."),
    MOUSE_BINDING("Mouse binding", "Finger held while the bound mouse button is held"),
    SENSITIVITY("Sensitivity", "Place it over a joystick: that joystick uses its sensitivity. It is hidden while you play.");

    val isContinuous get() = this == JOYSTICK || this == DPAD
    val usesTargets get() = this == MULTI_TARGET || this == SEQUENCE
}

/** One extra target of a multi-target / sequence element. Delay is relative to the start (multi) or after the previous step (sequence). */
/** How one target of a multi-target button is tapped. */
enum class TapMode(val label: String) { TAP("Tap"), REPEAT("Repeat Tap"), DOUBLE("Double Tap"), RELEASE("Release Tap") }

/**
 * One extra target of a multi-target / sequence element. Delay is relative to the start (multi) or after the previous step (sequence).
 * Every target has its own tap duration ([holdMs]), mode (tap / repeat / double) and repeat [intervalMs].
 */
data class Target(
    val p: NormPoint, val delayMs: Long = 0, val holdMs: Long = 50, val doubleTap: Boolean = false,
    val repeat: Boolean = false, val intervalMs: Long = 100,
    /** Repeat tap only: how many taps. 0 = endless. */
    val maxCount: Int = 0,
    /** Release Tap: this target is tapped when the control is let go instead of when it is pressed. */
    val onRelease: Boolean = false,
) {
    val mode: TapMode get() = if (onRelease) TapMode.RELEASE else if (doubleTap) TapMode.DOUBLE else if (repeat) TapMode.REPEAT else TapMode.TAP
    fun withMode(m: TapMode) = copy(doubleTap = m == TapMode.DOUBLE, repeat = m == TapMode.REPEAT, onRelease = m == TapMode.RELEASE)
}

/** Geometry is normalized (0..1). w/h are fractions of the shorter screen side. */
data class MappingElement(
    val id: Long = 0,
    val type: ElementType = ElementType.TAP,
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val w: Float = 0.12f,
    val h: Float = 0.12f,
    val opacity: Float = 0.8f,
    val colorArgb: Int = 0xFF00E5FF.toInt(),
    val label: String = "",
    val enabled: Boolean = true,
    val visible: Boolean = true,
    val repeatIntervalMs: Long = 100,
    val holdMs: Long = 500,
    val endX: Float = 0.5f,
    val endY: Float = 0.3f,
    val sensitivity: Float = 1f,
    // ---- added in schema v2 ----
    val uid: String = UUID.randomUUID().toString(),
    val icon: String = "",
    /** Floating control position; negative = same as the target (x,y), i.e. a display-only marker. */
    val ctrlX: Float = -1f,
    val ctrlY: Float = -1f,
    val tapDelayMs: Long = 0,
    val swipeMs: Long = 250,
    val targets: List<Target> = emptyList(),
    /** How long each tap keeps the finger down (Tap / Double tap / Repeat tap / Release tap). */
    val tapDurationMs: Long = 50,
    /** Multi-target only: how Target 1 (the element's own position) is tapped. Its duration = [tapDurationMs], interval = [repeatIntervalMs]. */
    val mainMode: TapMode = TapMode.TAP,
    /** Repeat tap (and Target 1 of a multi-target in repeat mode): number of taps, 0 = endless. */
    val repeatCount: Int = 0,
    /** Repeat tap: tap the control once to start (endless/counted), tap again to stop. */
    val repeatToggle: Boolean = false,
    /** Joystick sensitivity sheet. */
    val joy: JoySens = JoySens(),
) {
    val hasSeparateControl: Boolean get() = ctrlX >= 0f && ctrlY >= 0f
    val controlX: Float get() = if (hasSeparateControl) ctrlX else x
    val controlY: Float get() = if (hasSeparateControl) ctrlY else y
}

data class MappingProfile(
    val id: Long = 0,
    val name: String,
    val packageName: String? = null,
    val orientation: Orientation = Orientation.LANDSCAPE,
    val backgroundUri: String? = null,
    val lastUsedAt: Long = 0,
)

/** One shared action model used by floating controls and physical-input bindings. */
sealed interface MappingAction {
    data class Tap(val p: NormPoint, val durationMs: Long = 50) : MappingAction
    data class DoubleTap(val p: NormPoint, val gapMs: Long = 80, val durationMs: Long = 50) : MappingAction
    data class RepeatTap(val p: NormPoint, val intervalMs: Long, val maxCount: Int? = null, val durationMs: Long = 50) : MappingAction
    /** durationMs == null means "hold until cancelled" (e.g. key released). */
    data class Hold(val p: NormPoint, val durationMs: Long?) : MappingAction
    data class Swipe(val from: NormPoint, val to: NormPoint, val durationMs: Long) : MappingAction
    data class MultiTarget(val targets: List<Target>) : MappingAction
    data class Sequence(val steps: List<Step>) : MappingAction
    data class Delay(val ms: Long) : MappingAction
    /** Two simultaneous pointers moving towards/away from each other (needs a multi-pointer backend). */
    data class Pinch(val center: NormPoint, val startSpan: Float, val endSpan: Float, val durationMs: Long) : MappingAction
}
data class Step(val action: MappingAction, val delayAfterMs: Long = 0)

/** Joystick/D-pad are continuous (driven by a JoystickSession), so they have no one-shot action. */
fun MappingElement.toAction(): MappingAction? {
    val p = NormPoint(x, y)
    val core: MappingAction = when (type) {
        ElementType.TAP, ElementType.RELEASE -> MappingAction.Tap(p, tapDurationMs)
        ElementType.DOUBLE_TAP -> MappingAction.DoubleTap(p, 80, tapDurationMs)
        ElementType.REPEAT_TAP -> MappingAction.RepeatTap(p, repeatIntervalMs, repeatCount.takeIf { it > 0 }, tapDurationMs)
        ElementType.HOLD -> MappingAction.Hold(p, holdMs.takeIf { it > 0 })
        ElementType.SWIPE -> MappingAction.Swipe(p, NormPoint(endX, endY), swipeMs)
        ElementType.KEYBOARD_BINDING, ElementType.MOUSE_BINDING -> MappingAction.Hold(p, null)
        ElementType.MULTI_TARGET -> MappingAction.MultiTarget(allTargets().filter { !it.onRelease }.flatMap { it.expand() })
        ElementType.SEQUENCE -> {
            val all = listOf(Target(p)) + targets
            MappingAction.Sequence(all.map { t ->
                val a: MappingAction = if (t.doubleTap) MappingAction.DoubleTap(t.p) else MappingAction.Hold(t.p, t.holdMs.coerceAtLeast(1))
                Step(a, t.delayMs)
            })
        }
        ElementType.JOYSTICK, ElementType.DPAD, ElementType.SENSITIVITY -> return null
    }
    val oneShot = type != ElementType.HOLD && type != ElementType.KEYBOARD_BINDING && type != ElementType.MOUSE_BINDING && type != ElementType.REPEAT_TAP
    return if (tapDelayMs > 0 && oneShot) MappingAction.Sequence(listOf(Step(MappingAction.Delay(tapDelayMs)), Step(core))) else core
}

/** A double-tap target becomes two timed taps on the same pointer position. */
/** Target 1 (the element's own position, with its own mode) followed by the extra targets. */
fun MappingElement.allTargets(): List<Target> =
    listOf(Target(NormPoint(x, y), holdMs = tapDurationMs, doubleTap = mainMode == TapMode.DOUBLE, repeat = mainMode == TapMode.REPEAT,
        intervalMs = repeatIntervalMs, maxCount = repeatCount, onRelease = mainMode == TapMode.RELEASE)) +
        targets.ifEmpty { listOf(Target(NormPoint(endX, endY), holdMs = tapDurationMs)) }

/** Multi-target: the targets with "Release Tap", tapped together when the control is released. */
fun MappingElement.releaseAction(): MappingAction? {
    if (type != ElementType.MULTI_TARGET) return null
    val t = allTargets().filter { it.onRelease }.flatMap { it.expand() }
    return if (t.isEmpty()) null else MappingAction.MultiTarget(t)
}

/** True when releasing the control must stop a repeating tap (endless repeat that is not in toggle mode). */
fun MappingElement.stopsOnRelease(): Boolean = !repeatToggle && when (type) {
    ElementType.REPEAT_TAP -> repeatCount == 0
    ElementType.MULTI_TARGET -> (mainMode == TapMode.REPEAT && repeatCount == 0) || targets.any { it.repeat && it.maxCount == 0 && !it.onRelease }
    else -> false
}

fun Target.expand(): List<Target> =
    if (doubleTap) listOf(copy(doubleTap = false), copy(doubleTap = false, delayMs = delayMs + holdMs + 80)) else listOf(this)
