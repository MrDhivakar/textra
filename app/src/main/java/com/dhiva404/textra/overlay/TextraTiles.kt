package com.dhiva404.textra.overlay

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.dhiva404.textra.MainActivity
import com.dhiva404.textra.TextraApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

private fun TileService.openApp() {
    val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (Build.VERSION.SDK_INT >= 34) {
        startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    } else {
        @Suppress("DEPRECATION") startActivityAndCollapse(i)
    }
}

/** Quick Settings tile: floating controls on/off for the active profile. Needs the overlay permission (opens TEXTRA if missing). */
class OverlayTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate); scope = s
        s.launch { OverlayController.state.collect { render(it.running) } }
    }
    override fun onStopListening() { scope?.cancel(); scope = null }

    private fun render(running: Boolean) {
        val t = qsTile ?: return
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "TEXTRA controls"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (running) "On" else "Off"
        t.updateTile()
    }

    override fun onClick() {
        val app = applicationContext as TextraApp
        if (OverlayController.state.value.running) { OverlayController.stop(this); return }
        if (!OverlayController.canDraw(this)) { openApp(); return }   // the app explains and asks for the permission
        app.appScope.launch {
            val id = app.settings.current().activeProfileId
            OverlayController.start(this@OverlayTileService, id)
        }
    }
}

/** Quick Settings tile: stop a running auto-tap script immediately (a safety switch you can reach from inside any game). */
class ScriptStopTileService : TileService() {
    private var scope: CoroutineScope? = null

    override fun onStartListening() {
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate); scope = s
        val app = applicationContext as TextraApp
        s.launch { app.scriptRunner.state.collect { render(it.running) } }
    }
    override fun onStopListening() { scope?.cancel(); scope = null }

    private fun render(running: Boolean) {
        val t = qsTile ?: return
        t.state = if (running) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.label = "Stop auto tap"
        if (Build.VERSION.SDK_INT >= 29) t.subtitle = if (running) "Tap to stop" else "No script running"
        t.updateTile()
    }

    override fun onClick() { (applicationContext as TextraApp).scriptRunner.stop() }
}
