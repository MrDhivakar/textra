package com.dhiva404.textra.overlay

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import com.dhiva404.textra.TextraApp
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen editor drawn over the running game, laid out like the reference app:
 *  - a movable floating bar (drag its top strip): add buttons, save / cancel, the selected button's name, delete, settings (gear),
 *    a size slider with - / + and arrow keys to nudge the selected circle pixel by pixel;
 *  - a settings sheet on the right (gear) with the button's tap type, duration, interval, delay, repeat count, targets
 *    or the joystick sensitivity sheet.
 * Each button has a TRIGGER (the circle you press) and a TARGET (where the tap really lands).
 */
class KeymapEditorView(
    ctx: Context,
    private val app: TextraApp,
    initial: List<MappingElement>,
    private val pro: Entitlement,
    private val onSave: (List<MappingElement>) -> Unit,
    private val onCancel: () -> Unit,
    private val toast: (String) -> Unit,
    /** Colour of newly added buttons (Settings > Mapping button colour). */
    private val defaultColor: Int = ButtonColors.MINT,
) : FrameLayout(ctx) {

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).roundToInt()
    private val mint = 0xFF21F0A8.toInt()
    private val els = initial.toMutableList()
    private var selected: String? = null
    /** Multi-target: 0 = Target 1 (the button's own position), i = extra target i (targets[i-1]). */
    private var selTarget = 0
    /** Which circle of the selected button the arrow keys move. */
    private var selKind = Kind.TRIGGER
    private var selIndex = 0
    private var panelOpen = false
    /** What the elements looked like when the settings sheet was opened: CANCEL goes back to it. */
    private var snapshot: List<MappingElement>? = null
    private var joyTab = 1                      // 0 = Left, 1 = All, 2 = Right

    private enum class Kind { TRIGGER, TARGET, EXTRA, STICK }
    private val layer = FrameLayout(ctx)
    private val panel = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val panelScroll = ScrollView(ctx)
    private val sheet = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val quick = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val quickBody = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val addRow = HorizontalScrollView(ctx)
    private val markers = ArrayList<Pair<String, MarkerView>>()   // key "uid|kind|index"
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0x8821F0A8.toInt(); pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val short get() = min(app.executor.screenSize().widthPx, app.executor.screenSize().heightPx)
    private fun rounded(color: Int, r: Int) = GradientDrawable().apply { cornerRadius = dp(r).toFloat(); setColor(color) }

    init {
        setBackgroundColor(0xB3000000.toInt())
        setWillNotDraw(false)
        addView(layer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        // ---- floating bar (movable)
        val sw = resources.displayMetrics.widthPixels
        val qw = max(dp(360), (sw * 0.36f).toInt())
        quick.background = GradientDrawable().apply { cornerRadius = dp(20).toFloat(); setColor(0xF2182022.toInt()); setStroke(dp(1), 0x6621F0A8) }
        quick.setPadding(dp(10), dp(6), dp(10), dp(10))
        quick.addView(headerRow())
        addRow.isHorizontalScrollBarEnabled = false
        addRow.visibility = View.GONE
        addRow.addView(addChips())
        quick.addView(addRow)
        quick.addView(quickBody)
        addView(quick, LayoutParams(qw, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dp(10) })

        // ---- settings sheet (right)
        panelScroll.addView(panel)
        panelScroll.visibility = View.GONE
        panelScroll.background = GradientDrawable().apply { setColor(0xF2182022.toInt()) }
        val pw = max(dp(320), (sw * 0.46f).toInt())
        addView(panelScroll, LayoutParams(pw, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END))
        rebuildMarkers(); renderQuick()
    }

    // ------------------------------------------------------------ floating bar
    private fun chip(text: String, fill: Int, textColor: Int, action: () -> Unit) = TextView(context).apply {
        this.text = text; setTextColor(textColor); textSize = 13f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        setPadding(dp(14), dp(9), dp(14), dp(9)); background = rounded(fill, 20)
        setOnClickListener { action() }
    }

    /** Drag strip + add / cancel / save. Touching the strip moves the bar. */
    private fun headerRow(): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val grip = TextView(context).apply {
            text = "⠿ drag"; setTextColor(0xFF9AA8A9.toInt()); textSize = 12f; gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(10), dp(6), dp(10))
        }
        var lx = 0f; var ly = 0f
        grip.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lx = e.rawX; ly = e.rawY }
                MotionEvent.ACTION_MOVE -> { quick.translationX += e.rawX - lx; quick.translationY += e.rawY - ly; lx = e.rawX; ly = e.rawY }
            }
            true
        }
        row.addView(grip, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun add(c: View) = row.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(6) })
        add(chip("＋ Add", 0xFF1E3A33.toInt(), Color.WHITE) { addRow.visibility = if (addRow.visibility == View.VISIBLE) View.GONE else View.VISIBLE })
        add(chip("✕", 0xFF3A2A2A.toInt(), 0xFFFFA8A8.toInt()) { onCancel() })
        add(chip("✓ Save", mint, Color.BLACK) { onSave(els.toList()) })
        return row
    }

    private fun addChips(): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, dp(2)) }
        fun add(t: String, type: ElementType) = row.addView(chip(t, 0xFF1E3A33.toInt(), Color.WHITE) { addElement(type) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        add("＋ Tap", ElementType.TAP); add("＋ Repeat", ElementType.REPEAT_TAP); add("＋ Double", ElementType.DOUBLE_TAP)
        add("＋ Hold", ElementType.HOLD); add("＋ Multi", ElementType.MULTI_TARGET); add("＋ Joystick", ElementType.JOYSTICK)
        add("＋ Sensitivity", ElementType.SENSITIVITY)
        var armedAt = 0L
        row.addView(chip("Clear all", 0xFF3A2A2A.toInt(), 0xFFFFA8A8.toInt()) {
            val now = System.currentTimeMillis()
            if (now - armedAt < 3000) { els.clear(); selected = null; panelOpen = false; armedAt = 0L; rebuildMarkers(); renderQuick(); renderPanel(); toast("All buttons removed. Tap ＋ Add to build your own layout.") }
            else { armedAt = now; toast("Tap Clear all again to remove every button") }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        return row
    }

    /** Name / delete / gear, then size slider with - / + and the arrow pad. */
    private fun renderQuick() {
        quickBody.removeAllViews()
        val el = current()
        val idx = els.indexOfFirst { it.uid == selected } + 1
        val title = when {
            el == null -> "Tap a button to edit it"
            el.type == ElementType.JOYSTICK -> "Joystick $idx"
            el.type == ElementType.SENSITIVITY -> "Sensitivity $idx"
            else -> "Trigger $idx"
        }
        val top = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(8), 0, dp(6)) }
        top.addView(TextView(context).apply {
            text = title; setTextColor(Color.WHITE); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10)); background = rounded(0xFF1B4A3C.toInt(), 16)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun icon(t: String, enabled: Boolean, a: () -> Unit) = TextView(context).apply {
            text = t; textSize = 18f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; alpha = if (enabled) 1f else 0.35f
            background = rounded(0xFF1B4A3C.toInt(), 16); setOnClickListener { if (enabled) a() }
        }
        top.addView(icon("🗑", el != null) {
            els.removeAll { it.uid == el!!.uid }; selected = null; panelOpen = false; rebuildMarkers(); renderQuick(); renderPanel()
        }, LinearLayout.LayoutParams(dp(46), dp(42)).apply { leftMargin = dp(8) })
        top.addView(icon("⚙", el != null) { panelOpen = !panelOpen; if (panelOpen) snapshot = els.toList(); renderPanel() }, LinearLayout.LayoutParams(dp(46), dp(42)).apply { leftMargin = dp(8) })
        quickBody.addView(top)

        val bottom = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        bottom.addView(sizeControl(el), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        bottom.addView(arrowPad(el != null), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(8) })
        quickBody.addView(bottom)
    }

    private fun isStick(el: MappingElement) = el.type == ElementType.JOYSTICK || el.type == ElementType.SENSITIVITY
    private fun sizeRange(el: MappingElement) = if (isStick(el)) 0.12f..0.50f else 0.05f..0.30f

    private fun sizeControl(el: MappingElement?): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label("Size", 12f, 0xFF9AA8A9.toInt()))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val sb = SeekBar(context).apply {
            max = 100
            progressTintList = android.content.res.ColorStateList.valueOf(mint)
            thumbTintList = android.content.res.ColorStateList.valueOf(mint)
            isEnabled = el != null
            if (el != null) { val r = sizeRange(el); progress = (((el.w - r.start) / (r.endInclusive - r.start)) * 100f).roundToInt().coerceIn(0, 100) }
        }
        fun resize(pr: Int) {
            val e = current() ?: return
            val r = sizeRange(e); val v = r.start + (r.endInclusive - r.start) * pr / 100f
            update(e.uid) { it.copy(w = v, h = v) }
            rebuildMarkers()
        }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) resize(p) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        fun round(t: String, a: () -> Unit) = TextView(context).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = rounded(0xFF1B4A3C.toInt(), 12); setOnClickListener { a() }
        }
        row.addView(round("−") { sb.progress = (sb.progress - 4).coerceAtLeast(0); resize(sb.progress) }, LinearLayout.LayoutParams(dp(38), dp(38)))
        row.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(round("＋") { sb.progress = (sb.progress + 4).coerceAtMost(100); resize(sb.progress) }, LinearLayout.LayoutParams(dp(38), dp(38)))
        col.addView(row)

        // Visible: 0 = hidden in the game (the button still works), 100 = fully shown
        if (el != null && el.type != ElementType.SENSITIVITY) {
            val canOpacity = Limits.opacityFeature(pro)
            col.addView(label(if (canOpacity) "Visible" else "Visible (Premium)", 12f, 0xFF9AA8A9.toInt()))
            val vis = SeekBar(context).apply {
                max = 100
                progressTintList = android.content.res.ColorStateList.valueOf(mint)
                thumbTintList = android.content.res.ColorStateList.valueOf(mint)
                progress = ((el.opacity / 0.8f) * 100f).roundToInt().coerceIn(0, 100)
                isEnabled = canOpacity
                alpha = if (canOpacity) 1f else 0.4f
            }
            val pct = label("${vis.progress}%", 12f, Color.WHITE)
            vis.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    pct.text = if (p == 0) "hidden" else "$p%"
                    update(el.uid) { it.copy(opacity = p / 100f * 0.8f) }
                }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            if (vis.progress == 0) pct.text = "hidden"
            val vrow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            vrow.addView(vis, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            vrow.addView(pct, LinearLayout.LayoutParams(dp(56), ViewGroup.LayoutParams.WRAP_CONTENT))
            col.addView(vrow)
        }
        return col
    }

    private fun arrowPad(enabled: Boolean): View {
        fun key(sym: String, dx: Int, dy: Int): View = TextView(context).apply {
            text = sym; textSize = 16f; gravity = Gravity.CENTER; setTextColor(mint); background = rounded(0xFF1B4A3C.toInt(), 12); alpha = if (enabled) 1f else 0.35f
            val rep = object : Runnable { override fun run() { nudge(dx, dy); postDelayed(this, 45) } }
            setOnTouchListener { v, e ->
                if (enabled) when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { nudge(dx, dy); v.postDelayed(rep, 350) }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.removeCallbacks(rep)
                }
                true
            }
        }
        val s = dp(34)
        val grid = FrameLayout(context)
        fun put(v: View, gx: Int, gy: Int) = grid.addView(v, LayoutParams(s, s).apply { leftMargin = gx * (s + dp(2)); topMargin = gy * (s + dp(2)) })
        put(key("▲", 0, -1), 1, 0); put(key("◀", -1, 0), 0, 1); put(key("▶", 1, 0), 2, 1); put(key("▼", 0, 1), 1, 2)
        grid.minimumWidth = 3 * (s + dp(2)); grid.minimumHeight = 3 * (s + dp(2))
        return grid.also { it.layoutParams = LinearLayout.LayoutParams(3 * (s + dp(2)), 3 * (s + dp(2))) }
    }

    // ------------------------------------------------------------ model helpers
    private fun update(uid: String, f: (MappingElement) -> MappingElement) {
        val i = els.indexOfFirst { it.uid == uid }
        if (i >= 0) els[i] = f(els[i])
    }
    private fun current(): MappingElement? = els.firstOrNull { it.uid == selected }
    private fun clampDur(v: Long) = v.coerceIn(Limits.tapDurationRange(pro))
    private fun clampInt(v: Long) = v.coerceIn(Limits.tapIntervalRange(pro))

    private fun posOf(el: MappingElement, kind: Kind, index: Int): NormPoint = when (kind) {
        Kind.TRIGGER -> NormPoint(el.controlX, el.controlY)
        Kind.TARGET, Kind.STICK -> NormPoint(el.x, el.y)
        Kind.EXTRA -> el.targets.getOrNull(index)?.p ?: NormPoint(el.x, el.y)
    }

    private fun setPos(uid: String, kind: Kind, index: Int, n: NormPoint) = update(uid) { e ->
        when (kind) {
            Kind.TRIGGER -> e.copy(ctrlX = n.x, ctrlY = n.y)
            Kind.TARGET -> e.copy(x = n.x, y = n.y)
            Kind.STICK -> e.copy(x = n.x, y = n.y, ctrlX = n.x, ctrlY = n.y)
            Kind.EXTRA -> e.copy(targets = e.targets.mapIndexed { i, t -> if (i == index) t.copy(p = n) else t })
        }
    }

    /** Arrow keys: move the selected circle by [dx],[dy] screen pixels * 2. */
    private fun nudge(dx: Int, dy: Int) {
        val el = current() ?: return
        val kind = if (isStick(el)) Kind.STICK else selKind
        val sc = app.executor.screenSize()
        val p = posOf(el, kind, selIndex)
        val n = NormPoint((p.x + dx * 2f / sc.widthPx).coerceIn(0f, 1f), (p.y + dy * 2f / sc.heightPx).coerceIn(0f, 1f))
        setPos(el.uid, kind, selIndex, n)
        rebuildMarkers()
    }

    private fun addElement(type: ElementType) {
        if (els.size >= Limits.maxElements(pro)) { toast("Free plan allows ${Limits.maxElements(pro)} buttons. Upgrade to PRO for more."); return }
        val n = els.size + 1
        val ty = 0.25f + 0.12f * (n % 5)
        val base = MappingElement(
            type = type, label = n.toString(), colorArgb = defaultColor, w = 0.11f, h = 0.11f,
            x = 0.5f, y = 0.5f, ctrlX = 0.84f, ctrlY = ty,
            repeatIntervalMs = clampInt(100), tapDurationMs = clampDur(50), holdMs = if (type == ElementType.HOLD) 0L else 500L,
        )
        val el = when (type) {
            ElementType.JOYSTICK -> base.copy(x = 0.2f, y = 0.68f, ctrlX = 0.2f, ctrlY = 0.68f, w = 0.3f, h = 0.3f, label = "")
            // invisible in the game: drop it on a joystick and that joystick uses these settings (a bit faster by default)
            ElementType.SENSITIVITY -> base.copy(x = 0.2f, y = 0.68f, ctrlX = 0.2f, ctrlY = 0.68f, w = 0.3f, h = 0.3f, label = "",
                colorArgb = 0xFF6FA8FF.toInt(), joy = JoySens(global = false, lx = 1.3f, ly = 1.3f, rx = 1.3f, ry = 1.3f))
            ElementType.MULTI_TARGET -> base.copy(targets = listOf(Target(NormPoint(0.62f, 0.5f), holdMs = base.tapDurationMs)))
            else -> base
        }
        els += el
        selected = el.uid; selKind = Kind.TRIGGER; selIndex = 0; selTarget = 0
        addRow.visibility = View.GONE
        rebuildMarkers(); renderQuick(); renderPanel()
    }

    // ------------------------------------------------------------ markers
    private fun px(x: Float, y: Float) = app.executor.pixels(NormPoint(x, y))

    private fun rebuildMarkers() {
        layer.removeAllViews(); markers.clear()
        els.forEachIndexed { idx, el ->
            val sel = el.uid == selected
            if (isStick(el)) {
                val size = max(dp(70), (el.w * short).toInt())
                addMarker(el, Kind.STICK, 0, if (el.type == ElementType.SENSITIVITY) "Sens ${idx + 1}" else "Stick", size, sel, el.x, el.y)
            } else {
                val size = max(dp(48), (el.w * short).toInt())
                addMarker(el, Kind.TRIGGER, 0, "Trigger ${idx + 1}", size, sel, el.controlX, el.controlY)
                addMarker(el, Kind.TARGET, 0, if (el.type == ElementType.MULTI_TARGET) "${idx + 1}.1" else "Target ${idx + 1}", dp(46), sel, el.x, el.y)
                el.targets.forEachIndexed { ti, t -> addMarker(el, Kind.EXTRA, ti, "${idx + 1}.${ti + 2}", dp(40), sel, t.p.x, t.p.y) }
            }
        }
        invalidate()
    }

    private fun addMarker(el: MappingElement, kind: Kind, index: Int, text: String, size: Int, sel: Boolean, nx: Float, ny: Float) {
        val m = MarkerView(context, text, size, kind, sel, when { el.type == ElementType.SENSITIVITY -> 0xFF6FA8FF.toInt(); kind == Kind.TRIGGER || kind == Kind.STICK -> el.colorArgb; else -> null })
        val (cx, cy) = px(nx, ny)
        layer.addView(m, FrameLayout.LayoutParams(size, size))
        m.x = cx - size / 2f; m.y = cy - size / 2f
        markers += "${el.uid}|${kind.name}|$index" to m
        var lastX = 0f; var lastY = 0f; var moved = false
        m.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    lastX = e.rawX; lastY = e.rawY; moved = false
                    val changed = selected != el.uid
                    selected = el.uid; selKind = kind; selIndex = index
                    // touching a target of a multi-target button selects THAT target for the settings sheet
                    selTarget = if (kind == Kind.TARGET) 0 else if (kind == Kind.EXTRA) index + 1 else if (changed) 0 else selTarget
                    refreshSelection(); renderQuick(); if (panelOpen) renderPanel()
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - lastX; val dy = e.rawY - lastY
                    if (moved || kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(4)) {
                        moved = true; lastX = e.rawX; lastY = e.rawY
                        m.x += dx; m.y += dy
                        setPos(el.uid, kind, index, app.executor.normalized(m.x + size / 2f, m.y + size / 2f))
                        invalidate()
                    }
                }
            }
            true
        }
    }

    private fun refreshSelection() {
        markers.forEach { (key, m) -> m.selectedFlag = key.substringBefore('|') == selected; m.invalidate() }
    }

    override fun dispatchDraw(canvas: Canvas) {
        // dashed line from every trigger to its targets
        els.forEach { el ->
            if (isStick(el)) return@forEach
            val (tx, ty) = px(el.controlX, el.controlY)
            val (ax, ay) = px(el.x, el.y)
            canvas.drawLine(tx, ty, ax, ay, linePaint)
            el.targets.forEach { t -> val (bx, by) = px(t.p.x, t.p.y); canvas.drawLine(ax, ay, bx, by, linePaint) }
        }
        super.dispatchDraw(canvas)
    }

    // ------------------------------------------------------------ settings sheet
    private fun renderPanel() {
        val el = current()
        panel.removeAllViews()
        if (el == null || !panelOpen) { panelScroll.visibility = View.GONE; return }
        panelScroll.visibility = View.VISIBLE
        val idx = els.indexOfFirst { it.uid == el.uid } + 1
        panel.setPadding(dp(18), dp(16), dp(18), dp(16))
        val titleText = if (isStick(el)) "Sensitivity Settings$idx" else "Trigger Settings$idx"
        panel.addView(label(titleText, 20f, Color.WHITE, bold = true))

        if (el.type != ElementType.SENSITIVITY) panel.addView(colorRow(el))

        val tapFamily = el.type in setOf(ElementType.TAP, ElementType.REPEAT_TAP, ElementType.DOUBLE_TAP, ElementType.RELEASE, ElementType.HOLD)
        if (tapFamily) panel.addView(tabs(el))

        when (el.type) {
            ElementType.TAP, ElementType.RELEASE, ElementType.DOUBLE_TAP -> {
                panel.addView(durationRow(el, "Tap Duration"))
                panel.addView(delayRow(el))
            }
            ElementType.REPEAT_TAP -> {
                panel.addView(slider("Tap Interval", clampInt(el.repeatIntervalMs), Limits.tapIntervalRange(pro)) { v -> update(el.uid) { it.copy(repeatIntervalMs = v) } })
                panel.addView(durationRow(el, "Tap Duration"))
                panel.addView(slider("Repeat count (0 = endless)", el.repeatCount.toLong().coerceIn(0, 500), 0L..500L, zeroText = "Endless", unit = " times") { v ->
                    update(el.uid) { it.copy(repeatCount = v.toInt()) }
                })
                panel.addView(switchRow("Tap once to start, tap again to stop", el.repeatToggle) { v -> update(el.uid) { it.copy(repeatToggle = v) } })
                panel.addView(label("Off: endless repeat runs while the circle is held. A count runs that many taps.", 12f, 0xFF9AA8A9.toInt()))
                panel.addView(delayRow(el))
            }
            ElementType.HOLD -> panel.addView(slider("Hold Duration (0 = while pressed)", el.holdMs.coerceIn(0, 5000), 0L..5000L, zeroText = "while pressed") { v -> update(el.uid) { it.copy(holdMs = v) } })
            ElementType.MULTI_TARGET -> panel.addView(targetPanel(el))
            ElementType.JOYSTICK -> panel.addView(joyPanel(el))
            ElementType.SENSITIVITY -> {
                panel.addView(label("Place this circle over your joystick (it can sit on the joystick circle or on the game's own stick). " +
                    "While you play it is hidden and that joystick uses these settings.", 12f, mint))
                panel.addView(joyPanel(el))
            }
            else -> {}
        }
        Limits.timingHint(pro).takeIf { it.isNotEmpty() && !isStick(el) }?.let { hint ->
            panel.addView(label(hint, 12f, mint).apply {
                setPadding(0, dp(8), 0, 0)
                // tap the hint to open TEXTRA's PRO screen
                setOnClickListener {
                    runCatching { context.startActivity(android.content.Intent(context, com.dhiva404.textra.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                    onCancel()
                }
            })
        }
        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(16), 0, 0) }
        actions.addView(chip("CANCEL", 0xFF1E5A48.toInt(), Color.WHITE) {
            snapshot?.let { s -> els.clear(); els.addAll(s) }          // undo everything changed in this sheet
            panelOpen = false; rebuildMarkers(); renderQuick(); renderPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(10) })
        actions.addView(chip("SAVE", 0xFF1E5A48.toInt(), Color.WHITE) { snapshot = null; panelOpen = false; renderPanel() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(actions)
    }

    /** Colour of this button's circle (in the game and in the editor). */
    private fun colorRow(el: MappingElement): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(10), 0, dp(2)) }
        col.addView(label("Button colour", 13f, 0xFF9AA8A9.toInt()))
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(4), 0, dp(4)) }
        ButtonColors.all.forEach { c ->
            val on = el.colorArgb == c
            row.addView(View(context).apply {
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c); setStroke(if (on) dp(3) else dp(1), if (on) Color.WHITE else 0x44FFFFFF) }
                setOnClickListener { update(el.uid) { it.copy(colorArgb = c) }; rebuildMarkers(); renderPanel() }
            }, LinearLayout.LayoutParams(dp(34), dp(34)).apply { rightMargin = dp(10) })
        }
        col.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) })
        return col
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(4), 0, dp(4))
    }

    private fun switchRow(title: String, on: Boolean, onChange: (Boolean) -> Unit): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)); background = rounded(0xFF141B1C.toInt(), 14) }
        row.addView(label(title, 14f, Color.WHITE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Switch(context).apply {
            isChecked = on
            trackTintList = android.content.res.ColorStateList.valueOf(0xFF1E5A48.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(if (on) mint else 0xFFB0BDBE.toInt())
            setOnCheckedChangeListener { _, v -> onChange(v); thumbTintList = android.content.res.ColorStateList.valueOf(if (v) mint else 0xFFB0BDBE.toInt()) }
        })
        return LinearLayout(context).apply { setPadding(0, dp(8), 0, 0); addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)) }
    }

    private fun tabs(el: MappingElement): View {
        val items = listOf("Tap" to ElementType.TAP, "Repeat Tap" to ElementType.REPEAT_TAP, "Double Tap" to ElementType.DOUBLE_TAP,
            "Release Tap" to ElementType.RELEASE, "Hold" to ElementType.HOLD)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(6)) }
        items.forEach { (name, type) ->
            val on = el.type == type
            row.addView(TextView(context).apply {
                text = name; textSize = 12f; gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
                setTextColor(if (on) Color.BLACK else Color.WHITE); typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = rounded(if (on) mint else 0xFF111718.toInt(), 18)
                setOnClickListener {
                    update(el.uid) { e -> e.copy(type = type, holdMs = if (type == ElementType.HOLD && e.holdMs == 500L) 0L else e.holdMs) }
                    renderPanel()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        return HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun durationRow(el: MappingElement, title: String) =
        slider(title, clampDur(el.tapDurationMs), Limits.tapDurationRange(pro)) { v -> update(el.uid) { it.copy(tapDurationMs = v) } }

    private fun delayRow(el: MappingElement) =
        slider("Delay before tap", el.tapDelayMs.coerceIn(Limits.tapDelayRange(pro)), Limits.tapDelayRange(pro)) { v -> update(el.uid) { it.copy(tapDelayMs = v) } }

    // ------------------------------------------------------------ multi-target
    /**
     * "Total targets" with a list: every row shows the target's position and mode with its own gear (settings) and bin.
     * The gear opens that target's own mode (Tap / Repeat Tap / Double Tap), duration, interval, repeat count and delay.
     */
    private fun targetPanel(el: MappingElement): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        val total = el.targets.size + 1
        selTarget = selTarget.coerceIn(0, total - 1)
        val sel = selTarget
        col.addView(targetCountRow(el))

        for (i in 0 until total) {
            val t = if (i == 0) null else el.targets[i - 1]
            val mode = if (i == 0) el.mainMode else t!!.mode
            val p = if (i == 0) NormPoint(el.x, el.y) else t!!.p
            val (pxx, pyy) = px(p.x, p.y)
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(14), dp(10), dp(10), dp(10))
                background = rounded(if (i == sel) 0xFF1B3A33.toInt() else 0xFF141B1C.toInt(), 14)
            }
            val txt = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            txt.addView(label("Target ${i + 1}", 17f, Color.WHITE, bold = true))
            txt.addView(label("x=${pxx.roundToInt()}  y=${pyy.roundToInt()} | ${mode.label}", 13f, 0xFFB0BDBE.toInt()))
            row.addView(txt, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(context).apply { text = "⚙"; textSize = 22f; setTextColor(mint); gravity = Gravity.CENTER; setOnClickListener { selTarget = i; renderPanel() } },
                LinearLayout.LayoutParams(dp(44), dp(44)))
            if (i > 0) row.addView(TextView(context).apply {
                text = "🗑"; textSize = 20f; gravity = Gravity.CENTER
                setOnClickListener { update(el.uid) { e -> e.copy(targets = e.targets.filterIndexed { j, _ -> j != i - 1 }) }; selTarget = 0; rebuildMarkers(); renderPanel() }
            }, LinearLayout.LayoutParams(dp(44), dp(44)))
            col.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        }

        val t = if (sel == 0) null else el.targets[sel - 1]
        val mode = if (sel == 0) el.mainMode else t!!.mode
        fun mapTarget(f: (Target) -> Target) = update(el.uid) { e -> e.copy(targets = e.targets.mapIndexed { i, x -> if (i == sel - 1) f(x) else x }) }

        col.addView(label("Target Settings${sel + 1}", 16f, Color.WHITE, bold = true).apply { setPadding(0, dp(16), 0, dp(4)) })
        val modeRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(6), 0, dp(2)) }
        TapMode.values().forEach { m ->
            val on = mode == m
            modeRow.addView(TextView(context).apply {
                text = m.label; textSize = 12f; gravity = Gravity.CENTER; setPadding(dp(12), dp(10), dp(12), dp(10))
                setTextColor(if (on) Color.BLACK else Color.WHITE); typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                background = rounded(if (on) mint else 0xFF111718.toInt(), 18)
                setOnClickListener {
                    if (sel == 0) update(el.uid) { it.copy(mainMode = m) } else mapTarget { it.withMode(m) }
                    renderPanel()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        col.addView(HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(modeRow) })

        if (mode == TapMode.REPEAT) {
            val cur = if (sel == 0) el.repeatIntervalMs else t!!.intervalMs
            col.addView(slider("Tap Interval", clampInt(cur), Limits.tapIntervalRange(pro)) { v ->
                if (sel == 0) update(el.uid) { it.copy(repeatIntervalMs = v) } else mapTarget { it.copy(intervalMs = v) }
            })
            val cnt = if (sel == 0) el.repeatCount else t!!.maxCount
            col.addView(slider("Repeat count (0 = endless)", cnt.toLong().coerceIn(0, 500), 0L..500L, zeroText = "Endless", unit = " times") { v ->
                if (sel == 0) update(el.uid) { it.copy(repeatCount = v.toInt()) } else mapTarget { it.copy(maxCount = v.toInt()) }
            })
            col.addView(switchRow("Tap once to start, tap again to stop", el.repeatToggle) { v -> update(el.uid) { it.copy(repeatToggle = v) } })
        }
        val dur = if (sel == 0) el.tapDurationMs else t!!.holdMs
        col.addView(slider("Tap Duration", clampDur(dur), Limits.tapDurationRange(pro)) { v ->
            if (sel == 0) update(el.uid) { it.copy(tapDurationMs = v) } else mapTarget { it.copy(holdMs = v) }
        })
        if (sel == 0) {
            col.addView(slider("Delay before all targets", el.tapDelayMs.coerceIn(Limits.tapDelayRange(pro)), Limits.tapDelayRange(pro)) { v -> update(el.uid) { it.copy(tapDelayMs = v) } })
        } else {
            col.addView(slider("Start delay (after press)", t!!.delayMs.coerceIn(Limits.tapDelayRange(pro)), Limits.tapDelayRange(pro)) { v -> mapTarget { it.copy(delayMs = v) } })
        }
        if (mode == TapMode.REPEAT) col.addView(label("Endless repeat keeps tapping while the circle is held (or until tapped again in toggle mode).", 12f, 0xFF9AA8A9.toInt()))
        return col
    }

    private fun targetCountRow(el: MappingElement): View {
        val maxT = Limits.maxTargets(pro)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        row.addView(label("Total targets: ${el.targets.size + 1}", 15f, Color.WHITE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun round(t: String, a: () -> Unit) = TextView(context).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = rounded(0xFF1E3A33.toInt(), 14); setOnClickListener { a() }
        }
        row.addView(round("−") {
            if (el.targets.isNotEmpty()) { update(el.uid) { it.copy(targets = it.targets.dropLast(1)) }; rebuildMarkers(); renderPanel() }
        }, LinearLayout.LayoutParams(dp(44), dp(40)).apply { rightMargin = dp(8) })
        row.addView(round("＋") {
            if (el.targets.size + 1 >= maxT) toast("Free plan: up to $maxT targets. Upgrade to PRO for more.")
            else {
                val last = el.targets.lastOrNull()?.p ?: NormPoint(el.x, el.y)
                update(el.uid) { it.copy(targets = it.targets + Target(NormPoint((last.x + 0.06f).coerceIn(0f, 1f), (last.y + 0.06f).coerceIn(0f, 1f)), holdMs = it.tapDurationMs)) }
                selTarget = el.targets.size + 1          // jump to the new target's settings
                rebuildMarkers(); renderPanel()
            }
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
        return row
    }

    // ------------------------------------------------------------ joystick sensitivity sheet
    /** Sensitivity Global, Left / All / Right, X and Y sensitivity and touch acceleration. */
    private fun joyPanel(el: MappingElement): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(label("Adjusting sensitivity X and Y turns the stick push into a curve or moves it further from the touch point.", 13f, 0xFFB0BDBE.toInt()))
        col.addView(switchRow("Sensitivity Global", el.joy.global) { v -> update(el.uid) { it.copy(joy = it.joy.copy(global = v)) }; renderPanel() })
        if (!el.joy.global) {
            val tabRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(12), 0, dp(4)); background = rounded(0xFF111718.toInt(), 22) }
            listOf("Left", "All", "Right").forEachIndexed { i, name ->
                val on = joyTab == i
                tabRow.addView(TextView(context).apply {
                    text = name; textSize = 15f; gravity = Gravity.CENTER; setPadding(0, dp(12), 0, dp(12))
                    setTextColor(if (on) Color.BLACK else Color.WHITE); typeface = if (on) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    background = rounded(if (on) mint else Color.TRANSPARENT, 20)
                    setOnClickListener { joyTab = i; renderPanel() }
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            }
            col.addView(tabRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) })
            val r = Limits.sensRange(pro)
            val j = el.joy
            val y = if (joyTab == 2) j.ry else j.ly
            val x = if (joyTab == 2) j.rx else j.lx
            col.addView(fslider("Sensitivity Y", y.coerceIn(r.start, r.endInclusive), r) { v ->
                update(el.uid) { e -> e.copy(joy = when (joyTab) { 0 -> e.joy.copy(ly = v); 2 -> e.joy.copy(ry = v); else -> e.joy.copy(ly = v, ry = v) }) }
            })
            col.addView(fslider("Sensitivity X", x.coerceIn(r.start, r.endInclusive), r) { v ->
                update(el.uid) { e -> e.copy(joy = when (joyTab) { 0 -> e.joy.copy(lx = v); 2 -> e.joy.copy(rx = v); else -> e.joy.copy(lx = v, rx = v) }) }
            })
            Limits.sensHint(pro).takeIf { it.isNotEmpty() }?.let { col.addView(label(it, 12f, mint)) }
            col.addView(label("Left / Right = how the stick behaves while it is pushed to that side. All sets both.", 12f, 0xFF9AA8A9.toInt()))
        }
        col.addView(switchRow("Touch Acceleration (faster movement)", el.joy.accel) { v -> update(el.uid) { it.copy(joy = it.joy.copy(accel = v)) } })
        col.addView(label("Drag the big circle to where your game's stick is. Its size follows the Size slider.", 12f, 0xFF9AA8A9.toInt()))
        return col
    }

    /** Float slider with - / + : value in [range], two decimals. */
    private fun fslider(title: String, start: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val value = label("", 15f, Color.WHITE, bold = true)
        head.addView(label(title, 14f, 0xFFCBD5D6.toInt()), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(value); col.addView(head)
        val steps = ((range.endInclusive - range.start) * 100f).roundToInt().coerceAtLeast(1)
        var cur = start.coerceIn(range.start, range.endInclusive)
        val sb = SeekBar(context).apply {
            max = steps; progress = ((cur - range.start) * 100f).roundToInt().coerceIn(0, steps)
            progressTintList = android.content.res.ColorStateList.valueOf(mint); thumbTintList = android.content.res.ColorStateList.valueOf(mint)
        }
        fun show() { value.text = String.format(java.util.Locale.US, "%.2f", cur) }
        fun set(v: Float, fromBar: Boolean) {
            cur = ((v * 100f).roundToInt() / 100f).coerceIn(range.start, range.endInclusive); show()
            if (!fromBar) sb.progress = ((cur - range.start) * 100f).roundToInt().coerceIn(0, steps)
            onChange(cur)
        }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) set(range.start + p / 100f, true) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        fun round(t: String, a: () -> Unit) = TextView(context).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = rounded(0xFF1E3A33.toInt(), 12); setOnClickListener { a() }
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(round("−") { set(cur - 0.05f, false) }, LinearLayout.LayoutParams(dp(40), dp(38)))
        row.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(round("＋") { set(cur + 0.05f, false) }, LinearLayout.LayoutParams(dp(40), dp(38)))
        col.addView(row); show()
        return col
    }

    /** Title + value, then  [−] ===o=== [+]. Always clamped to the range of the current plan. */
    private fun slider(title: String, start: Long, range: LongRange, zeroText: String? = null, unit: String = " ms", onChange: (Long) -> Unit): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(12), 0, 0) }
        val head = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        val value = label("", 15f, Color.WHITE, bold = true)
        head.addView(label(title, 14f, 0xFFCBD5D6.toInt()), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        head.addView(value)
        col.addView(head)
        val span = (range.last - range.first).toInt().coerceAtLeast(1)
        val step = if (span > 300) 5 else 1
        var cur = start.coerceIn(range)
        val sb = SeekBar(context).apply {
            max = span; progress = (cur - range.first).toInt()
            progressTintList = android.content.res.ColorStateList.valueOf(mint)
            thumbTintList = android.content.res.ColorStateList.valueOf(mint)
        }
        // tap duration / interval: 0 is sent as 0.1 ms
        val tenth = title.startsWith("Tap ")
        fun show() { value.text = if (cur == 0L && zeroText != null) zeroText else if (cur == 0L && tenth) "0.1 ms" else "$cur$unit" }
        fun set(v: Long, fromBar: Boolean) {
            cur = v.coerceIn(range); show()
            if (!fromBar) sb.progress = (cur - range.first).toInt()
            onChange(cur)
        }
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { if (fromUser) set(range.first + p, true) }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        fun round(t: String, a: () -> Unit) = TextView(context).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; background = rounded(0xFF1E3A33.toInt(), 12); setOnClickListener { a() }
        }
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(round("−") { set(cur - step, false) }, LinearLayout.LayoutParams(dp(40), dp(38)))
        row.addView(sb, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(round("＋") { set(cur + step, false) }, LinearLayout.LayoutParams(dp(40), dp(38)))
        col.addView(row)
        show()
        // the stored value may have been outside the free range: store the clamped one
        if (cur != start) onChange(cur)
        return col
    }

    // ------------------------------------------------------------ marker view
    private inner class MarkerView(ctx: Context, private val text: String, private val size: Int, private val kind: Kind, sel: Boolean, private val tint: Int? = null) : View(ctx) {
        var selectedFlag = sel
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

        override fun onDraw(c: Canvas) {
            val r = size / 2f - stroke.strokeWidth
            val base = when (kind) { Kind.TRIGGER -> tint ?: mint; Kind.TARGET -> 0xFFFFC857.toInt(); Kind.EXTRA -> 0xFFFFC857.toInt(); Kind.STICK -> tint ?: mint }
            fill.color = base; fill.alpha = if (selectedFlag) 110 else 55
            stroke.color = if (selectedFlag) Color.WHITE else base
            c.drawCircle(size / 2f, size / 2f, r, fill); c.drawCircle(size / 2f, size / 2f, r, stroke)
            tp.textSize = min(size * 0.22f, 13f * d)
            c.drawText(text, size / 2f, size / 2f + tp.textSize / 3f, tp)
        }
    }
}
