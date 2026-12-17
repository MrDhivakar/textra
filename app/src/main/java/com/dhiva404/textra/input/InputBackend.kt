package com.dhiva404.textra.input

/**
 * Waits [ms] milliseconds. 0 means 0.1 ms (100 microseconds) - the shortest tap duration / interval TEXTRA offers.
 * delay() cannot wait less than 1 ms, so the 0.1 ms case spins on the nanosecond clock. Android timestamps input in whole
 * milliseconds and every injection call itself takes a fraction of a millisecond, so this is "as fast as the system allows".
 */
internal suspend fun waitMs(ms: Long) {
    if (ms > 0) { kotlinx.coroutines.delay(ms); return }
    val end = System.nanoTime() + 100_000L
    while (System.nanoTime() < end) { /* spin */ }
    kotlinx.coroutines.yield()                 // stay cancellable
}

sealed interface InjectionResult {
    data object Success : InjectionResult
    data class Unsupported(val reason: String) : InjectionResult
    data class Failed(val reason: String) : InjectionResult
}

/** [repeat] = keep tapping every [intervalMs] until the coroutine is cancelled (button released). */
data class PointerTap(val x: Float, val y: Float, val delayMs: Long = 0, val holdMs: Long = 50, val repeat: Boolean = false, val intervalMs: Long = 100, val maxCount: Int = 0)

data class BackendCapabilities(
    val canTap: Boolean,
    val canSwipe: Boolean,
    val canContinuousTouch: Boolean,
    val canMultiTouch: Boolean,
    val maxSimultaneousPointers: Int,
    val notes: String,
)

interface InputBackend {
    val name: String
    suspend fun connect(): Boolean
    suspend fun disconnect()
    fun isAvailable(): Boolean
    fun getCapabilities(): BackendCapabilities
    suspend fun tap(x: Float, y: Float, durationMs: Long = 50): InjectionResult
    suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long): InjectionResult
    suspend fun touchDown(pointerId: Int, x: Float, y: Float): InjectionResult
    suspend fun touchMove(pointerId: Int, x: Float, y: Float): InjectionResult
    suspend fun touchUp(pointerId: Int): InjectionResult
    suspend fun injectMultiTouch(taps: List<PointerTap>): InjectionResult
    suspend fun cancelAll()

    /** Pointers this backend currently holds down (0 when unknown). */
    fun activePointers(): Int = 0

    /** Lifts the resting anchor finger when nothing was tapped for [idleMs]. */
    suspend fun releaseIdle(idleMs: Long) {}
}

/** Honest placeholder: reports why a backend cannot be used and never pretends to inject. */
class UnavailableBackend(override val name: String, private val reason: String) : InputBackend {
    private fun no() = InjectionResult.Unsupported(reason)
    override suspend fun connect() = false
    override suspend fun disconnect() {}
    override fun isAvailable() = false
    override fun getCapabilities() = BackendCapabilities(false, false, false, false, 0, reason)
    override suspend fun tap(x: Float, y: Float, durationMs: Long) = no()
    override suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long) = no()
    override suspend fun touchDown(pointerId: Int, x: Float, y: Float) = no()
    override suspend fun touchMove(pointerId: Int, x: Float, y: Float) = no()
    override suspend fun touchUp(pointerId: Int) = no()
    override suspend fun injectMultiTouch(taps: List<PointerTap>) = no()
    override suspend fun cancelAll() {}
}
