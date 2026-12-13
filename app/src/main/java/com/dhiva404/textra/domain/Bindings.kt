package com.dhiva404.textra.domain

import android.view.KeyEvent

/** Modifier bit mask (kept independent of KeyEvent meta state so it is trivially testable). */
object Mod {
    const val CTRL = 1
    const val SHIFT = 2
    const val ALT = 4
    const val META = 8
    fun label(mask: Int): String = buildList {
        if (mask and CTRL != 0) add("Ctrl"); if (mask and SHIFT != 0) add("Shift")
        if (mask and ALT != 0) add("Alt"); if (mask and META != 0) add("Meta")
    }.joinToString("+")
}

enum class Direction { NONE, UP, DOWN, LEFT, RIGHT }

data class KeyBinding(
    val id: Long = 0,
    val keyCode: Int,
    val modifiers: Int = 0,
    val elementUid: String,
    val direction: Direction = Direction.NONE,
)

enum class MouseButton(val label: String) {
    LEFT("Left click"), RIGHT("Right click"), MIDDLE("Middle click"), BACK("Back button"), FORWARD("Forward button"),
    SCROLL_UP("Scroll up"), SCROLL_DOWN("Scroll down"), MOVE("Pointer movement (look)"),
}

data class MouseBinding(val id: Long = 0, val button: MouseButton, val elementUid: String)

data class KeyInput(val keyCode: Int, val down: Boolean, val modifiers: Int = 0, val repeat: Boolean = false)

object Bindings {
    /** Most specific binding wins (Ctrl+W beats W). A binding matches when all of its modifiers are held. */
    fun find(list: List<KeyBinding>, keyCode: Int, held: Int): KeyBinding? =
        list.filter { it.keyCode == keyCode && (it.modifiers and held) == it.modifiers }
            .maxByOrNull { Integer.bitCount(it.modifiers) }

    fun findMouse(list: List<MouseBinding>, button: MouseButton): List<MouseBinding> = list.filter { it.button == button }

    fun keyName(code: Int): String = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

    /** Does binding set conflict (same key+modifiers bound twice)? Returns the duplicates. */
    fun conflicts(list: List<KeyBinding>): List<KeyBinding> =
        list.groupBy { it.keyCode to it.modifiers }.values.filter { it.size > 1 }.flatten()
}

/** Default keyboard layout from the product spec. Action name -> default key. */
object DefaultKeyLayout {
    val moves = listOf(
        KeyEvent.KEYCODE_W to Direction.UP, KeyEvent.KEYCODE_A to Direction.LEFT,
        KeyEvent.KEYCODE_S to Direction.DOWN, KeyEvent.KEYCODE_D to Direction.RIGHT,
    )
    val actions = listOf(
        "Jump" to KeyEvent.KEYCODE_SPACE, "Reload" to KeyEvent.KEYCODE_R, "Interact" to KeyEvent.KEYCODE_F,
        "Sprint" to KeyEvent.KEYCODE_SHIFT_LEFT, "Crouch" to KeyEvent.KEYCODE_CTRL_LEFT, "Pause" to KeyEvent.KEYCODE_ESCAPE,
    )

    /** Creates bindings for the elements that exist (stick for WASD, label match for actions). */
    fun apply(elements: List<MappingElement>): List<KeyBinding> {
        val out = mutableListOf<KeyBinding>()
        elements.firstOrNull { it.type.isContinuous }?.let { stick ->
            moves.forEach { (k, d) -> out += KeyBinding(keyCode = k, elementUid = stick.uid, direction = d) }
        }
        actions.forEach { (name, key) ->
            elements.firstOrNull { !it.type.isContinuous && it.label.equals(name, ignoreCase = true) }
                ?.let { out += KeyBinding(keyCode = key, elementUid = it.uid) }
        }
        return out
    }
}

/** Gamepad buttons (they arrive as ordinary key codes). Analog sticks are NOT key events and cannot be read this way. */
object DefaultGamepadLayout {
    val moves = listOf(
        KeyEvent.KEYCODE_DPAD_UP to Direction.UP, KeyEvent.KEYCODE_DPAD_LEFT to Direction.LEFT,
        KeyEvent.KEYCODE_DPAD_DOWN to Direction.DOWN, KeyEvent.KEYCODE_DPAD_RIGHT to Direction.RIGHT,
    )
    val actions = listOf(
        "Jump" to listOf(KeyEvent.KEYCODE_BUTTON_A), "Crouch" to listOf(KeyEvent.KEYCODE_BUTTON_B),
        "Reload" to listOf(KeyEvent.KEYCODE_BUTTON_X), "Interact" to listOf(KeyEvent.KEYCODE_BUTTON_Y),
        "Fire" to listOf(KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_BUTTON_R2), "Sprint" to listOf(KeyEvent.KEYCODE_BUTTON_THUMBL),
        "Pause" to listOf(KeyEvent.KEYCODE_BUTTON_START),
    )
    val allKeys: Set<Int> = (moves.map { it.first } + actions.flatMap { it.second }).toSet()

    fun apply(elements: List<MappingElement>): List<KeyBinding> {
        val out = mutableListOf<KeyBinding>()
        elements.firstOrNull { it.type.isContinuous }?.let { stick -> moves.forEach { (k, d) -> out += KeyBinding(keyCode = k, elementUid = stick.uid, direction = d) } }
        actions.forEach { (name, keys) ->
            elements.firstOrNull { !it.type.isContinuous && it.label.equals(name, ignoreCase = true) }
                ?.let { el -> keys.forEach { k -> out += KeyBinding(keyCode = k, elementUid = el.uid) } }
        }
        return out
    }

    /** Replaces earlier gamepad bindings, keeps keyboard bindings. */
    fun merge(existing: List<KeyBinding>, elements: List<MappingElement>): List<KeyBinding> =
        existing.filterNot { it.keyCode in allKeys } + apply(elements)
}

/** A ready-made starting layout so a new profile is immediately usable. */
object StarterLayout {
    fun elements(): List<MappingElement> = listOf(
        MappingElement(type = ElementType.JOYSTICK, label = "Move", x = 0.16f, y = 0.70f, w = 0.28f, h = 0.28f, colorArgb = 0xFF00E5FF.toInt()),
        MappingElement(type = ElementType.HOLD, label = "Fire", x = 0.86f, y = 0.62f, holdMs = 0, colorArgb = 0xFFF472B6.toInt()),
        MappingElement(type = ElementType.TAP, label = "Jump", x = 0.92f, y = 0.80f, colorArgb = 0xFF8B5CF6.toInt()),
        MappingElement(type = ElementType.TAP, label = "Reload", x = 0.78f, y = 0.82f, colorArgb = 0xFF38BDF8.toInt()),
        MappingElement(type = ElementType.TAP, label = "Interact", x = 0.70f, y = 0.60f, colorArgb = 0xFF00E5FF.toInt()),
        MappingElement(type = ElementType.HOLD, label = "Sprint", x = 0.30f, y = 0.50f, holdMs = 0, colorArgb = 0xFF38BDF8.toInt()),
        MappingElement(type = ElementType.TAP, label = "Crouch", x = 0.92f, y = 0.45f, colorArgb = 0xFF8B5CF6.toInt()),
        MappingElement(type = ElementType.TAP, label = "Pause", x = 0.95f, y = 0.08f, w = 0.08f, h = 0.08f, colorArgb = 0xFFF472B6.toInt()),
    )
}
