package com.dhiva404.textra.input

sealed interface InjectionResult {
    data object Success : InjectionResult
    data class Unsupported(val reason: String) : InjectionResult
    data class Failed(val reason: String) : InjectionResult
}

data class PointerTap(val x: Float, val y: Float, val delayMs: Long = 0, val holdMs: Long = 50)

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
