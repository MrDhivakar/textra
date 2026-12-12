package com.dhiva404.textra.overlay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** UI-facing state + entry points for the floating overlay service. */
object OverlayController {
    data class State(
        val running: Boolean = false,
        val profileId: Long = 0,
        val mappingOn: Boolean = false,
        val controlsVisible: Boolean = true,
        val editMode: Boolean = false,
        val status: String = "",
    )

    internal val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    const val ACTION_START = "com.dhiva404.textra.overlay.START"
    const val ACTION_STOP = "com.dhiva404.textra.overlay.STOP"
    const val EXTRA_PROFILE = "profile"

    fun canDraw(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun permissionIntent(ctx: Context): Intent =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** profileId 0 = no controls (crosshair / dock only). Returns false when the overlay permission is missing. */
    fun start(ctx: Context, profileId: Long): Boolean {
        if (!canDraw(ctx)) return false
        ContextCompat.startForegroundService(ctx, Intent(ctx, OverlayService::class.java).setAction(ACTION_START).putExtra(EXTRA_PROFILE, profileId))
        return true
    }

    fun stop(ctx: Context) { ctx.stopService(Intent(ctx, OverlayService::class.java)) }
}
