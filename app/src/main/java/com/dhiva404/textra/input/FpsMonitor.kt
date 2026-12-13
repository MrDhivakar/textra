package com.dhiva404.textra.input

import com.dhiva404.textra.domain.FpsParser
import com.dhiva404.textra.domain.FpsReading
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/**
 * Real FPS of the app in front, via Shizuku (see FpsParser). Runs ONLY while the user has switched it on, once per second.
 * If Shizuku is not connected or the device reports no frame data for that app, it says so instead of showing a number.
 */
class FpsMonitor(
    private val scope: CoroutineScope,
    private val shizuku: () -> ShizukuBackend,
    private val foreground: StateFlow<String>,
    private val enabled: Flow<Boolean>,
    private val ownPackage: String,
) {
    private val _reading = MutableStateFlow<FpsReading>(FpsReading.Off)
    val reading: StateFlow<FpsReading> = _reading

    fun start() {
        scope.launch {
            enabled.distinctUntilChanged().collectLatest { on ->
                if (!on) { _reading.value = FpsReading.Off; return@collectLatest }
                while (currentCoroutineContext().isActive) { _reading.value = sample(); delay(1000) }
            }
        }
    }

    private suspend fun sample(): FpsReading {
        val pkg = foreground.value
        if (pkg.isEmpty() || pkg == ownPackage) return FpsReading.Unavailable("Open a game; TEXTRA does not measure itself")
        val b = shizuku()
        if (!b.isAvailable()) return FpsReading.Unavailable("Connect Shizuku first (Tools > Input engine status)")
        val (out, err) = b.surfaceLatency(pkg)
        val now = System.nanoTime()
        if (out.isBlank()) return FpsReading.Unavailable(err.ifBlank { "No frame data for $pkg on this device" })
        val fps = FpsParser.fps(out, now) ?: return FpsReading.Unavailable("Not enough frames yet for $pkg")
        return FpsReading.Value(fps, pkg)
    }
}
