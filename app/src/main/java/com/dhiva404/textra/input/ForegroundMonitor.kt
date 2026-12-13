package com.dhiva404.textra.input

import com.dhiva404.textra.overlay.OverlayController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Which app is in front, WITHOUT an accessibility service: the Shizuku input service (already authorized for touch input)
 * reads the resumed activity's package name. Only the package name is kept. Polls only while the service is connected.
 */
object ForegroundMonitor {
    private val _foreground = MutableStateFlow("")
    val foreground: StateFlow<String> = _foreground

    /** Called when TEXTRA itself launches a game, so the controls know the game is in front before the first poll. */
    fun hint(pkg: String) { if (pkg.isNotEmpty()) _foreground.value = pkg }

    fun start(scope: CoroutineScope, shizuku: () -> ShizukuBackend) {
        scope.launch {
            while (isActive) {
                val b = shizuku()
                if (b.isAvailable()) {
                    val p = b.foregroundPackage()
                    if (p.isNotEmpty() && p != "com.android.systemui" && !p.contains("inputmethod")) _foreground.value = p
                    delay(if (OverlayController.state.value.running) 1500L else 5000L)
                } else delay(3000L)
            }
        }
    }
}
