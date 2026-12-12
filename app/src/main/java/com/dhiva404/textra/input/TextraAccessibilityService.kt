package com.dhiva404.textra.input

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Hosts three officially supported capabilities, nothing else:
 *  1. dispatchGesture (taps / swipes / multi-stroke gestures you configure),
 *  2. key filtering: hardware key events are offered to [KeyRouter]; only keys that are bound in the ACTIVE profile
 *     while mapping is running are consumed, everything else is passed through untouched. Keys are never stored or logged.
 *  3. window-state events: only the foreground PACKAGE NAME is read (to show/hide controls when a game opens/closes).
 * It does not read screen content, text fields or passwords.
 */
class TextraAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() { instance = this; _connected.value = true }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || pkg.contains("inputmethod")) return
        _foreground.value = pkg
    }

    override fun onKeyEvent(event: KeyEvent): Boolean = try { KeyRouter.onKey(event) } catch (_: Throwable) { false }

    override fun onInterrupt() {}

    override fun onUnbind(intent: android.content.Intent?): Boolean { markDisconnected(); return super.onUnbind(intent) }
    override fun onDestroy() { markDisconnected(); super.onDestroy() }

    private fun markDisconnected() {
        instance = null; _connected.value = false
        KeyRouter.onServiceLost()
    }

    companion object {
        @Volatile var instance: TextraAccessibilityService? = null
        private val _connected = MutableStateFlow(false)
        val connected: StateFlow<Boolean> = _connected
        private val _foreground = MutableStateFlow("")
        val foreground: StateFlow<String> = _foreground
    }
}

/** Bridges accessibility key events to the shared mapping runtime. */
object KeyRouter {
    @Volatile var runtime: MappingRuntime? = null

    fun onKey(e: KeyEvent): Boolean {
        val rt = runtime ?: return false
        var mods = 0
        if (e.isCtrlPressed) mods = mods or com.dhiva404.textra.domain.Mod.CTRL
        if (e.isShiftPressed) mods = mods or com.dhiva404.textra.domain.Mod.SHIFT
        if (e.isAltPressed) mods = mods or com.dhiva404.textra.domain.Mod.ALT
        if (e.isMetaPressed) mods = mods or com.dhiva404.textra.domain.Mod.META
        return rt.onKey(com.dhiva404.textra.domain.KeyInput(e.keyCode, e.action == KeyEvent.ACTION_DOWN, mods, e.repeatCount > 0))
    }

    /** Service disconnected / permission revoked: release everything that is currently held. */
    fun onServiceLost() { runtime?.stop() }
}
