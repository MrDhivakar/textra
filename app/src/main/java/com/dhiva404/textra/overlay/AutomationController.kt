package com.dhiva404.textra.overlay

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.dhiva404.textra.domain.ScriptStep
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** UI-facing state for the touch recorder overlay. */
object AutomationController {
    const val ACTION_RECORD = "com.dhiva404.textra.overlay.RECORD"

    internal val _recording = MutableStateFlow(false)
    val recording: StateFlow<Boolean> = _recording

    /** Steps from the last finished recording, until the UI consumes them. */
    internal val _recorded = MutableStateFlow<List<ScriptStep>?>(null)
    val recorded: StateFlow<List<ScriptStep>?> = _recorded
    fun consumeRecorded() { _recorded.value = null }

    /** Returns false when the overlay permission is missing. */
    fun startRecording(ctx: Context): Boolean {
        if (!OverlayController.canDraw(ctx)) return false
        ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_RECORD))
        return true
    }
}
