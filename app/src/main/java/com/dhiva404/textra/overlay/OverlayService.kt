package com.dhiva404.textra.overlay

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.net.Uri
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.dhiva404.textra.MainActivity
import com.dhiva404.textra.R
import com.dhiva404.textra.TextraApp
import com.dhiva404.textra.data.AppSettings
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.input.MappingRuntime
import com.dhiva404.textra.input.ForegroundMonitor
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Foreground service owning every overlay window (WindowManager, TYPE_APPLICATION_OVERLAY):
 *  - one small window per mapped control (not full screen, so unrelated touches are never intercepted),
 *  - a draggable dock (start/stop mapping, show/hide, edit layout, close),
 *  - an optional crosshair window (never touchable).
 * Requires the user-granted "Display over other apps" permission; if it is revoked the service stops mapping and exits.
 */
class OverlayService : Service(), ControlCallbacks {
    private lateinit var wm: WindowManager
    private lateinit var app: TextraApp
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controlViews = mutableMapOf<ControlView, WindowManager.LayoutParams>()
    private var dock: LinearLayout? = null
    private var dockParams: WindowManager.LayoutParams? = null
    private var dockStatus: TextView? = null
    private var dockPanel: LinearLayout? = null
    private var toggleBtn: TextView? = null
    private var crosshair: CrosshairView? = null
    private var crosshairParams: WindowManager.LayoutParams? = null
    private var scriptsPanel: LinearLayout? = null
    private var recorderView: FrameLayout? = null
    private var hud: TextView? = null
    private var hudParams: WindowManager.LayoutParams? = null
    private var hudTick = 0
    private var gameBar: GameBarView? = null
    private var statsJob: Job? = null
    private var fpsTemp = false
    private var edgeHandle: View? = null
    private var edgeParams: WindowManager.LayoutParams? = null
    private var keymapEditor: KeymapEditorView? = null
    private var keymapOpen = false
    private var started = false
    private var warnedNoBackend = false

    private var loaded: MappingRuntime.Loaded? = null
    private var settings = AppSettings()
    private var userWantsMapping = true
    private var controlsVisible = true
    private var editMode = false
    private var inGame = true

    private val density get() = resources.displayMetrics.density
    private fun dp(v: Int) = (v * density).roundToInt()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = application as TextraApp
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == OverlayController.ACTION_STOP) { stopSelf(); return START_NOT_STICKY }
        startAsForeground()
        if (!OverlayController.canDraw(this)) { toast("Overlay permission is missing"); stopSelf(); return START_NOT_STICKY }
        if (intent?.action == AutomationController.ACTION_RECORD) {
            scope.launch { if (!started) begin(0L); startRecorder() }
            return START_NOT_STICKY
        }
        val pid = intent?.getLongExtra(OverlayController.EXTRA_PROFILE, 0L) ?: 0L
        scope.launch { begin(pid) }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("overlay", "Floating controls", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1,
            Intent(this, OverlayService::class.java).setAction(OverlayController.ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "overlay")
            .setSmallIcon(R.drawable.ic_launcher_monochrome).setContentTitle("TEXTRA controls active")
            .setContentText("Floating controls are on. Tap Stop to remove them.").setOngoing(true)
            .setContentIntent(open).addAction(0, "Stop", stop).build()
        ServiceCompat.startForeground(this, 41, n, if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
    }

    private suspend fun begin(profileId: Long) {
        settings = app.settings.current()
        InjectionPacing.competitive = settings.playMode == PlayMode.COMPETITIVE
        InjectionPacing.merge = settings.mergeTouch
        InjectionPacing.anchor = settings.anchorTouch
        InjectionPacing.anchorPos = settings.anchorPos
        loaded = if (profileId > 0) loadProfile(profileId) else null
        loadRuntime()
        userWantsMapping = loaded != null
        if (userWantsMapping) app.runtime.start()
        OverlayController._state.value = OverlayController.State(true, profileId, userWantsMapping, true, false, "")
        rebuild()
        if (started) return            // already running: only the profile was switched
        started = true
        scope.launch { app.settings.flow.collectLatest { onSettings(it) } }
        scope.launch { ForegroundMonitor.foreground.collectLatest { pickProfileFor(it); applyGameState() } }
        scope.launch { monitor() }
        scope.launch { pointerWatchdog() }
        scope.launch { creditLoop() }
    }

    /**
     * Free plan: mapping in a game costs credits per minute (Balance 1, Competitive 5), charged at the start of each minute.
     * Out of credits -> mapping switches off with a message; recharge in TEXTRA (wait 15 s or watch an ad). Premium never pays.
     */
    private suspend fun creditLoop() {
        while (currentCoroutineContext().isActive) {
            val ent = app.billing.entitlement.value
            if (ent.isPro || !inGame || !userWantsMapping || keymapOpen) { delay(2000); continue }
            if (app.settings.spendCredits(settings.playMode.costPerMinute)) {
                val left = app.settings.current().credits
                if (left <= 2) toast(if (left == 0) "Last minute of credits. Recharge in TEXTRA to keep playing" else "Only $left credit(s) left. Recharge in TEXTRA")
                delay(Credits.MINUTE_MS)
            }
            else {
                userWantsMapping = false
                applyGameState(); gameBar?.refresh()
                toast("Credits finished. Open TEXTRA to recharge (wait 15 seconds or watch an ad)")
                delay(2000)
            }
        }
    }

    /** Safety net: a pointer that stays down although nothing is pressed (a lost release) is lifted so controls never stay stuck. */
    private suspend fun pointerWatchdog() {
        var stuck = 0
        while (currentCoroutineContext().isActive) {
            delay(1000)
            if (app.runtime.isIdle() && !app.executor.anyJobActive() && app.executor.activePointers() > 0) stuck++ else stuck = 0
            if (stuck >= 4) { stuck = 0; app.executor.cancelAll() }
        }
    }

    /** A game came to the front: use the profile saved for it (so every saved button shows up without extra steps). */
    private suspend fun pickProfileFor(pkg: String) {
        if (pkg.isEmpty() || pkg == packageName || keymapOpen) return
        val cur = loaded?.profile
        if (cur != null && (cur.packageName == pkg || cur.packageName == null)) return
        val p = app.profiles.observe().first().filter { it.packageName == pkg }.maxByOrNull { it.lastUsedAt } ?: return
        loaded = loadProfile(p.id) ?: return
        loadRuntime()
        userWantsMapping = true
        rebuild()
    }

    /** The running copy: Sensitivity elements are merged into the joysticks they sit on (never saved). */
    private fun loadRuntime() {
        val l = loaded
        app.runtime.load(l?.copy(elements = ControlPlacer.merge(l.elements, app.executor.screenSize(), settings.overlayScale)))
    }

    private suspend fun loadProfile(id: Long): MappingRuntime.Loaded? {
        val b = app.profiles.bundle(id) ?: return null
        app.profiles.touch(id)
        return MappingRuntime.Loaded(b.profile, ControlPlacer.place(b.elements, app.executor.screenSize(), settings.overlayScale), b.keys, b.mouse, b.joystick, b.sensitivity)
    }

    // ------------------------------------------------------------ settings / game state / health
    private fun onSettings(s: AppSettings) {
        val prev = settings
        val layoutChanged = s.overlayScale != settings.overlayScale || s.overlayOpacity != settings.overlayOpacity || s.useSafeArea != settings.useSafeArea
        settings = s
        InjectionPacing.competitive = s.playMode == PlayMode.COMPETITIVE
        InjectionPacing.merge = s.mergeTouch
        InjectionPacing.anchor = s.anchorTouch
        InjectionPacing.anchorPos = s.anchorPos
        val edgeChanged = s.gameBarEnabled != prev.gameBarEnabled || s.gameBarRight != prev.gameBarRight
        if (layoutChanged) rebuild() else updateCrosshair()
        if (edgeChanged) { edgeHandle?.let { runCatching { wm.removeView(it) } }; edgeHandle = null; edgeParams = null; updateEdgeHandle() }
        gameBar?.refresh()
        updateHud()
        applyGameState()
    }

    private fun applyGameState() {
        val pkg = loaded?.profile?.packageName
        val fg = ForegroundMonitor.foreground.value
        inGame = pkg == null || !settings.autoHideOutsideGame || fg.isEmpty() || fg == pkg || fg == packageName
        val show = inGame && controlsVisible && userWantsMapping
        controlViews.keys.forEach { it.visibility = if ((show || editMode) && !keymapOpen) View.VISIBLE else View.GONE }
        edgeHandle?.visibility = if (inGame && !keymapOpen && !editMode && recorderView == null) View.VISIBLE else View.GONE
        val shouldMap = userWantsMapping && inGame && !editMode && !keymapOpen
        if (shouldMap && !app.runtime.running.value) app.runtime.start()
        if (!shouldMap && app.runtime.running.value) app.runtime.stop() // game closed / user stopped / editing
        publish()
    }

    private suspend fun monitor() {
        while (currentCoroutineContext().isActive) {
            if (!OverlayController.canDraw(this)) { // permission revoked
                app.runtime.stop(); toast("Overlay permission revoked - controls closed"); stopSelf(); return
            }
            val noBackend = !app.engine.anyAvailable()
            if (noBackend && !warnedNoBackend && inGame) { warnedNoBackend = true; toast("TEXTRA is not activated yet (Settings > Activation)") }
            if (!noBackend) warnedNoBackend = false
            if (noBackend && app.runtime.running.value) app.runtime.stop()
            val prof = loaded?.profile
            val screen = app.executor.screenSize()
            val landscape = screen.widthPx > screen.heightPx
            val status = when {
                noBackend -> "TEXTRA is not activated yet (open Settings > Activation)"
                prof != null && (prof.orientation == Orientation.LANDSCAPE) != landscape -> "Profile is ${prof.orientation.name.lowercase()}; rotate the screen"
                editMode -> "Edit mode: drag controls"
                !inGame -> "Waiting for the game to open"
                app.runtime.running.value -> "Mapping ON (${app.engine.active().name})"
                else -> "Mapping OFF"
            }
            dockStatus?.text = status
            // anchor finger: parked while a game is played with mapping on, lifted otherwise
            if (InjectionPacing.anchor && userWantsMapping && inGame) app.engine.shizuku.ensureAnchor() else app.engine.shizuku.releaseAnchor()
            updateHud()
            if (hud != null && hudTick++ % 2 == 0) hud?.text = hudText()
            refreshScripts()
            toggleBtn?.text = if (userWantsMapping) "Mapping: ON" else "Mapping: OFF"
            publish(status)
            delay(1000)
        }
    }

    private fun publish(status: String = OverlayController._state.value.status) {
        OverlayController._state.value = OverlayController._state.value.copy(
            running = true, mappingOn = app.runtime.running.value, controlsVisible = controlsVisible, editMode = editMode, status = status)
    }

    // ------------------------------------------------------------ windows
    private fun params(w: Int, h: Int, x: Int, y: Int, touchable: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_SPLIT_TOUCH
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        return WindowManager.LayoutParams(w, h, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, flags, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; this.x = x; this.y = y
            // Android 12+ blocks touches that pass through overlays with alpha > 0.8, so cap it.
            alpha = min(settings.overlayOpacity, 0.8f)
            if (Build.VERSION.SDK_INT >= 30) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            else if (Build.VERSION.SDK_INT >= 28) layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
    }

    private fun rebuild() {
        controlViews.keys.forEach { runCatching { wm.removeView(it) } }
        controlViews.clear()
        val l = loaded
        val screen = app.executor.screenSize()
        val short = min(screen.widthPx, screen.heightPx)
        if (l != null) {
            l.elements.filter { it.type != ElementType.SENSITIVITY && (it.visible || editMode) }.forEach { el ->
                // every button is a circle: one diameter (the smaller side of what was saved)
                val dia = (min(el.w, el.h) * short * settings.overlayScale).toInt().coerceAtLeast(dp(28))
                val wPx = dia
                val hPx = dia
                val (cx, cy) = app.executor.pixels(NormPoint(el.controlX, el.controlY))
                // every saved button is a real control now (finger on the control -> touch on the target)
                val lp = params(wPx, hPx, (cx - wPx / 2f).toInt(), (cy - hPx / 2f).toInt(), true).apply { alpha = 0.8f }   // the window itself never gets more transparent: a see-through window can stop taking touches
                val v = ControlView(this, el, this).also {
                    it.editMode = editMode
                    // "Visible": only what is DRAWN fades (0 = invisible), the touch area always stays fully active
                    val vis = if (Limits.opacityFeature(app.billing.entitlement.value)) (el.opacity / 0.8f).coerceIn(0f, 1f) else 1f
                    it.alpha = if (editMode) 1f else vis
                }
                try { wm.addView(v, lp); controlViews[v] = lp } catch (e: Exception) { toast("Could not show control: ${e.message}") }
            }
        }
        updateEdgeHandle(); updateCrosshair(); applyGameState()   // no floating "T" dock any more: use the edge-swipe game bar
    }

    private fun buildDock() {
        if (dock != null) return
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val bubble = TextView(this).apply {
            text = "T"; gravity = Gravity.CENTER; setTextColor(Color.BLACK); textSize = 18f
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xFF22D3EE.toInt()) }
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        }
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; setPadding(dp(10), dp(8), dp(10), dp(8))
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xE60F1724.toInt()); setStroke(dp(1), 0x6622D3EE) }
        }
        fun btn(label: String, action: () -> Unit) = TextView(this).apply {
            text = label; setTextColor(Color.WHITE); textSize = 14f; setPadding(dp(8), dp(8), dp(8), dp(8)); setOnClickListener { action() }
        }
        val status = TextView(this).apply { setTextColor(0xFF9FB3C8.toInt()); textSize = 11f; maxWidth = dp(190) }
        val toggle = btn("Mapping: ON") {
            userWantsMapping = !userWantsMapping; applyGameState()
        }
        panel.addView(toggle)
        panel.addView(btn("Show / hide controls") { controlsVisible = !controlsVisible; applyGameState() })
        panel.addView(btn("Game bar (swipe from edge)") { panel.visibility = View.GONE; showGameBar() })
        panel.addView(btn("Edit keymap") { panel.visibility = View.GONE; openKeymapEditor() })
        panel.addView(btn("Edit layout (drag)") { setEdit(!editMode) })
        val scripts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; visibility = View.GONE }
        panel.addView(btn("Scripts (auto tap)") {
            scripts.visibility = if (scripts.visibility == View.VISIBLE) View.GONE else View.VISIBLE; refreshScripts()
        })
        panel.addView(scripts)
        scriptsPanel = scripts
        panel.addView(btn("Close TEXTRA overlay") { stopSelf() })
        panel.addView(status)
        col.addView(bubble); col.addView(panel)
        val lp = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, dp(8), dp(120), true).apply { alpha = 1f }
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0; var moved = false
        bubble.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx; val dy = e.rawY - sy
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true
                    if (moved) { lp.x = ox + dx.toInt(); lp.y = oy + dy.toInt(); runCatching { wm.updateViewLayout(col, lp) } }
                }
                MotionEvent.ACTION_UP -> if (!moved) panel.visibility = if (panel.visibility == View.VISIBLE) View.GONE else View.VISIBLE
            }
            true
        }
        try { wm.addView(col, lp); dock = col; dockParams = lp; dockStatus = status; dockPanel = panel; toggleBtn = toggle }
        catch (e: Exception) { toast("Could not show dock: ${e.message}") }
    }

    // ------------------------------------------------------------ live HUD (PRO): real values only
    private fun hudText(): String = try {
        val d = com.dhiva404.textra.ui.DeviceInfo.read(this)
        "RAM ${d.ramAvailMb} MB free\nBAT ${d.batteryPct?.let { "$it%" } ?: "n/a"}  ${d.batteryTempC?.let { "%.1f°C".format(it) } ?: ""}\n" +
            "${d.refreshHz?.let { "%.0f Hz".format(it) } ?: "-- Hz"}  FPS: ${(app.fps.reading.value as? FpsReading.Value)?.let { "%.0f".format(it.fps) } ?: "n/a"}"
    } catch (e: Exception) { "HUD unavailable" }

    private fun updateHud() {
        val want = settings.hudEnabled && Limits.liveHud(app.billing.entitlement.value)
        if (!want) { hud?.let { runCatching { wm.removeView(it) } }; hud = null; hudParams = null; return }
        if (hud != null) return
        val v = TextView(this).apply {
            setTextColor(Color.WHITE); textSize = 11f; setPadding(dp(10), dp(6), dp(10), dp(6)); text = hudText()
            background = GradientDrawable().apply { cornerRadius = dp(10).toFloat(); setColor(0xB3000000.toInt()); setStroke(dp(1), 0x6622D3EE) }
        }
        val lp = params(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT, dp(8), dp(8), false).apply { alpha = 1f }
        try { wm.addView(v, lp); hud = v; hudParams = lp } catch (e: Exception) { toast("Could not show HUD: ${e.message}") }
    }

    // ------------------------------------------------------------ automation scripts (dock)
    private fun refreshScripts() {
        val box = scriptsPanel ?: return
        if (box.visibility != View.VISIBLE) return
        box.removeAllViews()
        fun item(label: String, action: () -> Unit) = TextView(this).apply {
            text = label; setTextColor(0xFF22D3EE.toInt()); textSize = 13f; setPadding(dp(14), dp(6), dp(8), dp(6)); setOnClickListener { action() }
        }
        val rs = app.scriptRunner.state.value
        if (rs.running) {
            box.addView(TextView(this).apply { text = "${rs.scriptName}: ${rs.message} (cycles ${rs.cycles})"; setTextColor(0xFF9FB3C8.toInt()); textSize = 11f; maxWidth = dp(190); setPadding(dp(14), dp(2), dp(8), dp(2)) })
            box.addView(item(if (rs.paused) "Resume" else "Pause") { if (rs.paused) app.scriptRunner.resume() else app.scriptRunner.pause(); refreshScripts() })
            box.addView(item("Stop script") { app.scriptRunner.stop() })
        } else {
            if (rs.message.isNotBlank()) box.addView(TextView(this).apply { text = rs.message; setTextColor(0xFF9FB3C8.toInt()); textSize = 11f; maxWidth = dp(190); setPadding(dp(14), dp(2), dp(8), dp(2)) })
            val list = app.automation.scripts.value
            if (list.isEmpty()) box.addView(TextView(this).apply { text = "No scripts yet. Create one in TEXTRA > Tools > Auto tap."; setTextColor(0xFF9FB3C8.toInt()); textSize = 11f; maxWidth = dp(190); setPadding(dp(14), dp(2), dp(8), dp(2)) })
            list.take(6).forEach { sc -> box.addView(item("Run: ${sc.name}") { app.scriptRunner.start(sc); refreshScripts() }) }
            box.addView(item("Record new script") { startRecorder() })
        }
    }

    // ------------------------------------------------------------ touch recorder
    /** Full-screen window that captures ONE finger and turns it into script steps. It consumes touches, so the game below does not react while recording. */
    private fun startRecorder() {
        if (recorderView != null) return
        if (!app.engine.anyAvailable()) toast("Note: no input backend connected yet - you can record, but playback needs TEXTRA to be activated (Settings > Activation)")
        val rec = TouchRecorder()
        val root = object : FrameLayout(this) {
            override fun onTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> rec.down(app.executor.normalized(e.rawX, e.rawY), e.eventTime)
                    MotionEvent.ACTION_MOVE -> rec.move(app.executor.normalized(e.rawX, e.rawY))
                    MotionEvent.ACTION_UP -> { rec.up(app.executor.normalized(e.rawX, e.rawY), e.eventTime); counter?.text = counterText(rec) }
                    MotionEvent.ACTION_CANCEL -> rec.abandon()
                } // extra fingers are ignored: recording is single-finger
                return true
            }
            var counter: TextView? = null
            fun counterText(r: TouchRecorder) = "Recording: ${r.steps.size} step(s). Tap here to STOP and save"
        }
        root.setBackgroundColor(0x33000000)
        val bar = TextView(this).apply {
            text = "Recording: 0 step(s). Tap here to STOP and save"; setTextColor(Color.BLACK); textSize = 14f; gravity = Gravity.CENTER
            setPadding(dp(16), dp(10), dp(16), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xFFFF5C5C.toInt()) }
            setOnClickListener { finishRecorder(rec) }
        }
        root.counter = bar
        root.addView(bar, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(36) })
        val lp = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, 0, 0, true).apply { alpha = 1f }
        try { wm.addView(root, lp); recorderView = root; AutomationController._recording.value = true; toast("Recording: touch the screen where you want taps/swipes. One finger only.") }
        catch (e: Exception) { toast("Could not start recording: ${e.message}") }
    }

    private fun finishRecorder(rec: TouchRecorder) {
        rec.abandon()
        recorderView?.let { runCatching { wm.removeView(it) } }; recorderView = null
        AutomationController._recording.value = false
        val steps = rec.steps
        if (steps.isEmpty()) { toast("Nothing recorded"); return }
        AutomationController._recorded.value = steps
        toast("Saved ${steps.size} step(s). Open TEXTRA > Tools > Auto tap to name and edit the script.")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    private fun setEdit(on: Boolean) {
        editMode = on
        if (!on) loadRuntime() // pick up moved controls
        if (on) toast("Drag controls to move them; tap Edit layout again to save") else toast("Layout saved")
        rebuild()
    }

    private fun updateCrosshair() {
        val c = settings.crosshair
        if (!c.visible) {
            crosshair?.let { runCatching { wm.removeView(it) } }; crosshair = null; crosshairParams = null; return
        }
        val screen = app.executor.screenSize()
        val v = crosshair ?: CrosshairView(this, c).also { crosshair = it }
        v.cfg = c
        val side = v.sidePx()
        val x = (c.x * screen.widthPx - side / 2f).toInt(); val y = (c.y * screen.heightPx - side / 2f).toInt()
        val existing = crosshairParams
        if (existing == null) {
            val lp = params(side, side, x, y, false).apply { alpha = 1f }
            try { wm.addView(v, lp); crosshairParams = lp } catch (e: Exception) { crosshair = null; toast("Could not show crosshair: ${e.message}") }
        } else {
            existing.width = side; existing.height = side; existing.x = x; existing.y = y
            runCatching { wm.updateViewLayout(v, existing) }
        }
        v.invalidate()
    }

    // ------------------------------------------------------------ edge swipe -> game bar
    private fun updateEdgeHandle() {
        if (!settings.gameBarEnabled) {
            edgeHandle?.let { runCatching { wm.removeView(it) } }; edgeHandle = null; edgeParams = null; return
        }
        val screen = app.executor.screenSize()
        val w = dp(16); val h = (screen.heightPx * 0.5f).toInt()
        val x = if (settings.gameBarRight) screen.widthPx - w else 0
        val y = (screen.heightPx - h) / 2
        val existing = edgeParams
        val v0 = edgeHandle
        if (existing != null && v0 != null) {
            existing.x = x; existing.y = y; existing.height = h
            runCatching { wm.updateViewLayout(v0, existing) }
            return
        }
        val v = View(this).apply {
            background = GradientDrawable().apply { cornerRadius = dp(4).toFloat(); setColor(0x2222D3EE) }
        }
        var sx = 0f; var fired = false
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; fired = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx
                    val inward = if (settings.gameBarRight) -dx else dx
                    if (!fired && inward > dp(40)) { fired = true; showGameBar() }
                }
            }
            true
        }
        val lp = params(w, h, x, y, true).apply { alpha = 1f }
        try { wm.addView(v, lp); edgeHandle = v; edgeParams = lp } catch (e: Exception) { toast("Could not show game bar handle: ${e.message}") }
    }

    private fun showGameBar() {
        if (gameBar != null || keymapEditor != null) return
        val screen = app.executor.screenSize()
        val view = GameBarView(this, object : GameBarCallbacks {
            override fun onItem(id: String) = barItem(id)
            override fun isOn(id: String) = barIsOn(id)
            override fun onClose() = hideGameBar()
        }, screen.widthPx > screen.heightPx)
        val lp = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, 0, 0, true).apply { alpha = 1f }
        try { wm.addView(view, lp); gameBar = view } catch (e: Exception) { toast("Could not open game bar: ${e.message}"); return }
        if (!settings.fpsEnabled) { fpsTemp = true; scope.launch { app.settings.setFps(true) } }   // FPS gauge needs the FPS monitor; restored on close
        statsJob = scope.launch { statsLoop(view) }
    }

    private fun hideGameBar() {
        statsJob?.cancel(); statsJob = null
        gameBar?.let { runCatching { wm.removeView(it) } }; gameBar = null
        if (fpsTemp) { fpsTemp = false; app.appScope.launch { app.settings.setFps(false) } }
    }

    private suspend fun statsLoop(view: GameBarView) {
        var prev: LongArray? = null
        while (currentCoroutineContext().isActive) {
            val snap = withContext(Dispatchers.IO) { runCatching { com.dhiva404.textra.ui.DeviceInfo.read(this@OverlayService) }.getOrNull() }
            val line = app.engine.shizuku.cpuStat()
            val (cpu, np) = GameBarView.cpuPercent(prev, line); prev = np
            val ram = snap?.takeIf { it.ramTotalMb > 0 }?.let { (100 - it.ramAvailMb * 100 / it.ramTotalMb).toInt() }
            val fps = (app.fps.reading.value as? FpsReading.Value)?.fps?.roundToInt()
            val note = (app.fps.reading.value as? FpsReading.Unavailable)?.reason
            view.setStats(ram, fps, cpu, note)
            view.setInfo(if (app.billing.entitlement.value.isPro) "Premium - unlimited" else "${app.settings.current().credits} credits  |  ${settings.playMode.label}")
            delay(1000)
        }
    }

    private fun barIsOn(id: String): Boolean = when (id) {
        "mapping" -> userWantsMapping
        "monitor" -> settings.hudEnabled
        "crosshair" -> settings.crosshair.visible
        "rotation" -> runCatching { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0 }.getOrDefault(false)
        "coords" -> runCatching { Settings.System.getInt(contentResolver, "pointer_location", 0) == 1 }.getOrDefault(false)
        "touches" -> runCatching { Settings.System.getInt(contentResolver, "show_touches", 0) == 1 }.getOrDefault(false)
        else -> false
    }

    private fun barItem(id: String) {
        when (id) {
            "keymap" -> { hideGameBar(); openKeymapEditor() }
            "settings", "sens" -> { hideGameBar(); openMain() }
            "monitor" -> {
                if (Limits.liveHud(app.billing.entitlement.value)) scope.launch { app.settings.setHud(!settings.hudEnabled) }
                else toast("Live monitoring overlay is a PRO feature")
            }
            "crosshair" -> scope.launch { app.settings.setCrosshair(settings.crosshair.copy(visible = !settings.crosshair.visible)) }
            "crosshair_design" -> { hideGameBar(); openCrosshairPicker() }
            "mapping" -> { userWantsMapping = !userWantsMapping; applyGameState() }
            "rotation" -> toggleRotationLock()
            "coords" -> toggleDevOverlay("pointer_location")
            "touches" -> toggleDevOverlay("show_touches")
            "ram" -> scope.launch {
                val ok = app.engine.shizuku.cleanRam()
                toast(if (ok) "Background apps cleaned" else "Clean RAM needs TEXTRA to be activated (Shizuku)")
            }
            "return" -> { hideGameBar(); openMain() }
            "off" -> { hideGameBar(); stopSelf() }
        }
    }

    private var crosshairPicker: CrosshairPickerView? = null

    /** Hold "Crosshair" in the game bar: pick the aim design (shape, colour, size) while playing. */
    private fun openCrosshairPicker() {
        if (crosshairPicker != null) return
        val view = CrosshairPickerView(this, settings.crosshair, Limits.allCrosshairs(app.billing.entitlement.value),
            onChange = { c -> scope.launch { app.settings.setCrosshair(c) } },
            onClose = { crosshairPicker?.let { runCatching { wm.removeView(it) } }; crosshairPicker = null },
            toast = { toast(it) })
        val lp = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, 0, 0, true).apply { alpha = 1f }
        try { wm.addView(view, lp); crosshairPicker = view } catch (e: Exception) { toast("Could not open the crosshair picker: ${e.message}") }
    }

    private fun toggleDevOverlay(key: String) {
        scope.launch {
            val on = barIsOn(if (key == "show_touches") "touches" else "coords")
            val ok = app.engine.shizuku.setTouchOverlay(key, !on)
            if (!ok) toast("Needs TEXTRA to be activated (Shizuku)")
            delay(350); gameBar?.refresh()
        }
    }

    private fun toggleRotationLock() {
        if (!Settings.System.canWrite(this)) {
            toast("Allow \"Modify system settings\" for TEXTRA first")
            hideGameBar()
            runCatching { startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            return
        }
        val locked = barIsOn("rotation")
        runCatching { Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (locked) 1 else 0) }
    }

    private fun openMain() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    }

    // ------------------------------------------------------------ in-game keymap editor
    private fun openKeymapEditor() {
        if (keymapEditor != null) return
        scope.launch {
            if (loaded == null) {
                // No profile for this game yet: make one so buttons can be added right away.
                val pkg = ForegroundMonitor.foreground.value.takeIf { it.isNotBlank() && it != packageName }
                if (pkg == null) { toast("Open a game first, then edit the keymap"); return@launch }
                val label = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                val (id, err) = com.dhiva404.textra.ui.createProfileChecked(app, label, pkg, starter = false)
                if (id == null) { toast(err ?: "Could not create a profile"); return@launch }
                loaded = loadProfile(id)
                loadRuntime()
                userWantsMapping = loaded != null
            }
            val l = loaded ?: return@launch
            keymapOpen = true; applyGameState()
            val view = KeymapEditorView(this@OverlayService, app, l.elements, app.billing.entitlement.value,
                onSave = { saveKeymap(it) }, onCancel = { closeKeymapEditor() }, toast = { toast(it) }, defaultColor = settings.buttonColor)
            val lp = params(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT, 0, 0, true).apply { alpha = 1f }
            try { wm.addView(view, lp); keymapEditor = view }
            catch (e: Exception) { keymapOpen = false; applyGameState(); toast("Could not open the keymap editor: ${e.message}") }
        }
    }

    private fun saveKeymap(list: List<MappingElement>) {
        val l = loaded ?: return
        loaded = l.copy(elements = list)
        scope.launch(Dispatchers.IO) { app.profiles.saveElements(l.profile.id, list) }
        closeKeymapEditor()
        toast("Saved ${list.size} button(s)")
    }

    private fun closeKeymapEditor() {
        keymapEditor?.let { runCatching { wm.removeView(it) } }; keymapEditor = null
        keymapOpen = false
        loadRuntime()
        rebuild()
    }

    // ------------------------------------------------------------ ControlCallbacks
    override fun press(uid: String) { app.runtime.press(uid) }
    override fun release(uid: String) { app.runtime.release(uid) }
    override fun stick(uid: String, x: Float, y: Float) { app.runtime.stickInput(uid, x, y) }

    override fun dragged(view: ControlView, dx: Float, dy: Float, final: Boolean) {
        val lp = controlViews[view] ?: return
        if (!final) {
            lp.x += dx.toInt(); lp.y += dy.toInt(); runCatching { wm.updateViewLayout(view, lp) }
            return
        }
        // persist the new position (normalized) of this element
        val l = loaded ?: return
        val n = app.executor.normalized(lp.x + view.width / 2f, lp.y + view.height / 2f)
        val el = view.el
        val updated = if (el.hasSeparateControl) el.copy(ctrlX = n.x, ctrlY = n.y) else el.copy(x = n.x, y = n.y)
        val newEls = l.elements.map { if (it.uid == el.uid) updated else it }
        loaded = l.copy(elements = newEls)
        scope.launch(Dispatchers.IO) { app.profiles.saveElements(l.profile.id, newEls) }
    }

    // ------------------------------------------------------------ lifecycle
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Normalized coordinates are re-projected onto the new screen size.
        scope.launch { delay(150); rebuild() }
    }

    override fun onDestroy() {
        app.scriptRunner.stop()
        app.appScope.launch { app.engine.shizuku.releaseAnchor() }   // never leave the parked finger behind
        recorderView?.let { runCatching { wm.removeView(it) } }; recorderView = null; AutomationController._recording.value = false
        app.runtime.stop(); app.runtime.load(null)
        controlViews.keys.forEach { runCatching { wm.removeView(it) } }; controlViews.clear()
        dock?.let { runCatching { wm.removeView(it) } }; dock = null
        hud?.let { runCatching { wm.removeView(it) } }; hud = null
        crosshair?.let { runCatching { wm.removeView(it) } }; crosshair = null
        crosshairPicker?.let { runCatching { wm.removeView(it) } }; crosshairPicker = null
        hideGameBar()
        keymapEditor?.let { runCatching { wm.removeView(it) } }; keymapEditor = null
        edgeHandle?.let { runCatching { wm.removeView(it) } }; edgeHandle = null
        scope.cancel()
        OverlayController._state.value = OverlayController.State()
        super.onDestroy()
    }

    private fun toast(m: String) = Toast.makeText(applicationContext, m, Toast.LENGTH_SHORT).show()
}
