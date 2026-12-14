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
import android.widget.TextView
import com.dhiva404.textra.TextraApp
import com.dhiva404.textra.domain.*
import com.dhiva404.textra.domain.Target
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Full-screen editor drawn over the running game. Each button has a TRIGGER (the big circle you press) and a TARGET
 * (the small circle where the tap really lands), like the reference app. Drag both, pick the tap type on the right
 * and set duration / interval with the sliders. Free plan has a limited timing range, PRO unlocks 1-1000 ms.
 */
class KeymapEditorView(
    ctx: Context,
    private val app: TextraApp,
    initial: List<MappingElement>,
    private val pro: Entitlement,
    private val onSave: (List<MappingElement>) -> Unit,
    private val onCancel: () -> Unit,
    private val toast: (String) -> Unit,
) : FrameLayout(ctx) {

    private val d = resources.displayMetrics.density
    private fun dp(v: Int) = (v * d).roundToInt()
    private val mint = 0xFF21F0A8.toInt()
    private val els = initial.toMutableList()
    private var selected: String? = null

    private enum class Kind { TRIGGER, TARGET, EXTRA, STICK }
    private val layer = FrameLayout(ctx)
    private val panel = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
    private val panelScroll = ScrollView(ctx)
    private val markers = ArrayList<Pair<String, MarkerView>>()   // key "uid|kind|index"
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0x8821F0A8.toInt(); pathEffect = DashPathEffect(floatArrayOf(14f, 10f), 0f)
    }
    private val short get() = min(app.executor.screenSize().widthPx, app.executor.screenSize().heightPx)

    init {
        setBackgroundColor(0xB3000000.toInt())
        setWillNotDraw(false)
        addView(layer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        addView(toolbar(), LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP).apply { setMargins(dp(10), dp(10), dp(10), 0) })
        panelScroll.addView(panel)
        panelScroll.visibility = View.GONE
        panelScroll.background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(0xF2182022.toInt()); setStroke(dp(1), 0x6621F0A8) }
        val w = max(dp(300), (resources.displayMetrics.widthPixels * 0.4f).toInt())
        addView(panelScroll, LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END or Gravity.TOP).apply { setMargins(0, dp(76), dp(10), dp(10)) })
        rebuildMarkers()
    }

    // ------------------------------------------------------------ toolbar
    private fun toolbar(): View {
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(4), dp(4), dp(4)) }
        fun chip(text: String, fill: Int, textColor: Int, action: () -> Unit) = TextView(context).apply {
            this.text = text; setTextColor(textColor); textSize = 13f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(dp(14), dp(10), dp(14), dp(10))
            background = GradientDrawable().apply { cornerRadius = dp(22).toFloat(); setColor(fill) }
            setOnClickListener { action() }
        }
        fun add(c: View) { row.addView(c, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(8) }) }
        val dark = 0xFF1E3A33.toInt()
        add(chip("＋ Tap", dark, Color.WHITE) { addElement(ElementType.TAP) })
        add(chip("＋ Repeat", dark, Color.WHITE) { addElement(ElementType.REPEAT_TAP) })
        add(chip("＋ Double", dark, Color.WHITE) { addElement(ElementType.DOUBLE_TAP) })
        add(chip("＋ Hold", dark, Color.WHITE) { addElement(ElementType.HOLD) })
        add(chip("＋ Multi", dark, Color.WHITE) { addElement(ElementType.MULTI_TARGET) })
        add(chip("＋ Joystick", dark, Color.WHITE) { addElement(ElementType.JOYSTICK) })
        add(chip("✓ Save", mint, Color.BLACK) { onSave(els.toList()) })
        add(chip("✕", 0xFF3A2A2A.toInt(), 0xFFFFA8A8.toInt()) { onCancel() })
        return HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    // ------------------------------------------------------------ model helpers
    private fun update(uid: String, f: (MappingElement) -> MappingElement) {
        val i = els.indexOfFirst { it.uid == uid }
        if (i >= 0) els[i] = f(els[i])
    }
    private fun current(): MappingElement? = els.firstOrNull { it.uid == selected }
    private fun clampDur(v: Long) = v.coerceIn(Limits.tapDurationRange(pro))
    private fun clampInt(v: Long) = v.coerceIn(Limits.tapIntervalRange(pro))

    private fun addElement(type: ElementType) {
        if (els.size >= Limits.maxElements(pro)) { toast("Free plan allows ${Limits.maxElements(pro)} buttons. Upgrade to PRO for more."); return }
        val n = els.size + 1
        val ty = 0.25f + 0.12f * (n % 5)
        val base = MappingElement(
            type = type, label = n.toString(), colorArgb = mint, w = 0.11f, h = 0.11f,
            x = 0.5f, y = 0.5f, ctrlX = 0.84f, ctrlY = ty,
            repeatIntervalMs = clampInt(100), tapDurationMs = clampDur(50), holdMs = if (type == ElementType.HOLD) 0L else 500L,
        )
        val el = when (type) {
            ElementType.JOYSTICK -> base.copy(x = 0.2f, y = 0.68f, ctrlX = 0.2f, ctrlY = 0.68f, w = 0.3f, h = 0.3f, label = "")
            ElementType.MULTI_TARGET -> base.copy(targets = listOf(Target(NormPoint(0.62f, 0.5f), holdMs = base.tapDurationMs)))
            else -> base
        }
        els += el
        selected = el.uid
        rebuildMarkers(); showPanel()
    }

    // ------------------------------------------------------------ markers
    private fun px(x: Float, y: Float) = app.executor.pixels(NormPoint(x, y))

    private fun rebuildMarkers() {
        layer.removeAllViews(); markers.clear()
        els.forEachIndexed { idx, el ->
            val sel = el.uid == selected
            if (el.type == ElementType.JOYSTICK) {
                val size = max(dp(70), (el.w * short).toInt())
                addMarker(el, Kind.STICK, 0, "Stick", size, sel, el.x, el.y)
            } else {
                val size = max(dp(48), (el.w * short).toInt())
                addMarker(el, Kind.TRIGGER, 0, "Trigger ${idx + 1}", size, sel, el.controlX, el.controlY)
                addMarker(el, Kind.TARGET, 0, "Target ${idx + 1}", dp(46), sel, el.x, el.y)
                el.targets.forEachIndexed { ti, t -> addMarker(el, Kind.EXTRA, ti, "T${idx + 1}.${ti + 2}", dp(40), sel, t.p.x, t.p.y) }
            }
        }
        invalidate()
    }

    private fun addMarker(el: MappingElement, kind: Kind, index: Int, text: String, size: Int, sel: Boolean, nx: Float, ny: Float) {
        val m = MarkerView(context, text, size, kind, sel)
        val (cx, cy) = px(nx, ny)
        layer.addView(m, FrameLayout.LayoutParams(size, size))
        m.x = cx - size / 2f; m.y = cy - size / 2f
        markers += "${el.uid}|${kind.name}|$index" to m
        var lastX = 0f; var lastY = 0f; var moved = false
        m.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastX = e.rawX; lastY = e.rawY; moved = false; if (selected != el.uid) { selected = el.uid; showPanel(); refreshSelection() } }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - lastX; val dy = e.rawY - lastY
                    if (moved || kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(4)) {
                        moved = true; lastX = e.rawX; lastY = e.rawY
                        m.x += dx; m.y += dy
                        moveModel(el.uid, kind, index, m.x + size / 2f, m.y + size / 2f)
                        invalidate()
                    }
                }
                MotionEvent.ACTION_UP -> if (!moved) { selected = el.uid; showPanel(); refreshSelection() }
            }
            true
        }
    }

    private fun refreshSelection() {
        markers.forEach { (key, m) -> m.selectedFlag = key.substringBefore('|') == selected; m.invalidate() }
    }

    private fun moveModel(uid: String, kind: Kind, index: Int, cx: Float, cy: Float) {
        val n = app.executor.normalized(cx, cy)
        update(uid) { e ->
            when (kind) {
                Kind.TRIGGER -> e.copy(ctrlX = n.x, ctrlY = n.y)
                Kind.TARGET -> e.copy(x = n.x, y = n.y)
                Kind.STICK -> e.copy(x = n.x, y = n.y, ctrlX = n.x, ctrlY = n.y)
                Kind.EXTRA -> e.copy(targets = e.targets.mapIndexed { i, t -> if (i == index) t.copy(p = n) else t })
            }
        }
    }

    override fun dispatchDraw(canvas: Canvas) {
        // dashed line from every trigger to its targets
        els.forEach { el ->
            if (el.type == ElementType.JOYSTICK) return@forEach
            val (tx, ty) = px(el.controlX, el.controlY)
            val (ax, ay) = px(el.x, el.y)
            canvas.drawLine(tx, ty, ax, ay, linePaint)
            el.targets.forEach { t -> val (bx, by) = px(t.p.x, t.p.y); canvas.drawLine(ax, ay, bx, by, linePaint) }
        }
        super.dispatchDraw(canvas)
    }

    // ------------------------------------------------------------ settings panel
    private fun showPanel() {
        val el = current()
        panel.removeAllViews()
        if (el == null) { panelScroll.visibility = View.GONE; return }
        panelScroll.visibility = View.VISIBLE
        val idx = els.indexOfFirst { it.uid == el.uid } + 1
        panel.setPadding(dp(16), dp(14), dp(16), dp(14))
        panel.addView(label(if (el.type == ElementType.JOYSTICK) "Joystick settings" else "Trigger $idx settings", 18f, Color.WHITE, bold = true))

        val tapFamily = el.type in setOf(ElementType.TAP, ElementType.REPEAT_TAP, ElementType.DOUBLE_TAP, ElementType.RELEASE, ElementType.HOLD)
        if (tapFamily) panel.addView(tabs(el))

        when (el.type) {
            ElementType.TAP, ElementType.RELEASE -> {
                panel.addView(durationRow(el, "Tap Duration"))
                panel.addView(delayRow(el))
            }
            ElementType.DOUBLE_TAP -> { panel.addView(durationRow(el, "Tap Duration")); panel.addView(delayRow(el)) }
            ElementType.REPEAT_TAP -> {
                panel.addView(slider("Tap Interval", clampInt(el.repeatIntervalMs), Limits.tapIntervalRange(pro)) { v -> update(el.uid) { it.copy(repeatIntervalMs = v) } })
                panel.addView(durationRow(el, "Tap Duration"))
            }
            ElementType.HOLD -> panel.addView(slider("Hold Duration (0 = while pressed)", el.holdMs.coerceIn(0, 5000), 0L..5000L, zeroText = "while pressed") { v -> update(el.uid) { it.copy(holdMs = v) } })
            ElementType.MULTI_TARGET -> {
                panel.addView(durationRow(el, "Tap Duration (all targets)", multi = true))
                panel.addView(targetCountRow(el))
            }
            ElementType.JOYSTICK -> panel.addView(label("Drag the circle to where your game's stick is. Size follows the control size in Settings.", 12f, 0xFF9AA8A9.toInt()))
            else -> {}
        }
        Limits.timingHint(pro).takeIf { it.isNotEmpty() }?.let { hint ->
            panel.addView(label(hint, 12f, mint).apply {
                setPadding(0, dp(8), 0, 0)
                // tap the hint to open TEXTRA's PRO screen
                setOnClickListener {
                    runCatching { context.startActivity(android.content.Intent(context, com.dhiva404.textra.MainActivity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                    onCancel()
                }
            })
        }

        val actions = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(14), 0, 0) }
        fun btn(t: String, fill: Int, fg: Int, a: () -> Unit) = TextView(context).apply {
            text = t; setTextColor(fg); textSize = 14f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER; setPadding(dp(10), dp(12), dp(10), dp(12))
            background = GradientDrawable().apply { cornerRadius = dp(24).toFloat(); setColor(fill) }; setOnClickListener { a() }
        }
        actions.addView(btn("Delete", 0xFF4A2626.toInt(), 0xFFFFA8A8.toInt()) {
            els.removeAll { it.uid == el.uid }; selected = null; rebuildMarkers(); showPanel()
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { rightMargin = dp(8) })
        actions.addView(btn("Close", 0xFF1E3A33.toInt(), Color.WHITE) { selected = null; refreshSelection(); showPanel() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        panel.addView(actions)
    }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false) = TextView(context).apply {
        text = t; textSize = size; setTextColor(color); if (bold) typeface = Typeface.DEFAULT_BOLD
        setPadding(0, dp(4), 0, dp(4))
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
                background = GradientDrawable().apply { cornerRadius = dp(18).toFloat(); setColor(if (on) mint else 0xFF111718.toInt()) }
                setOnClickListener {
                    update(el.uid) { e -> e.copy(type = type, holdMs = if (type == ElementType.HOLD && e.holdMs == 500L) 0L else e.holdMs) }
                    showPanel()
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { rightMargin = dp(6) })
        }
        return HorizontalScrollView(context).apply { isHorizontalScrollBarEnabled = false; addView(row) }
    }

    private fun durationRow(el: MappingElement, title: String, multi: Boolean = false) =
        slider(title, clampDur(el.tapDurationMs), Limits.tapDurationRange(pro)) { v ->
            update(el.uid) { e ->
                if (multi) e.copy(tapDurationMs = v, targets = e.targets.map { it.copy(holdMs = v) }) else e.copy(tapDurationMs = v)
            }
        }

    private fun delayRow(el: MappingElement) =
        slider("Delay before tap", el.tapDelayMs.coerceIn(Limits.tapDelayRange(pro)), Limits.tapDelayRange(pro)) { v -> update(el.uid) { it.copy(tapDelayMs = v) } }

    private fun targetCountRow(el: MappingElement): View {
        val maxT = Limits.maxTargets(pro)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(10), 0, 0) }
        row.addView(label("Total targets: ${el.targets.size + 1}", 15f, Color.WHITE), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        fun round(t: String, a: () -> Unit) = TextView(context).apply {
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(14).toFloat(); setColor(0xFF1E3A33.toInt()) }; setOnClickListener { a() }
        }
        row.addView(round("−") {
            if (el.targets.isNotEmpty()) { update(el.uid) { it.copy(targets = it.targets.dropLast(1)) }; rebuildMarkers(); showPanel() }
        }, LinearLayout.LayoutParams(dp(44), dp(40)).apply { rightMargin = dp(8) })
        row.addView(round("＋") {
            if (el.targets.size + 1 >= maxT) toast("Free plan: up to $maxT targets. Upgrade to PRO for more.")
            else {
                val last = el.targets.lastOrNull()?.p ?: NormPoint(el.x, el.y)
                update(el.uid) { it.copy(targets = it.targets + Target(NormPoint((last.x + 0.06f).coerceIn(0f, 1f), (last.y + 0.06f).coerceIn(0f, 1f)), holdMs = it.tapDurationMs)) }
                rebuildMarkers(); showPanel()
            }
        }, LinearLayout.LayoutParams(dp(44), dp(40)))
        return row
    }

    /** Title + value, then  [−] ===o=== [+]. Always clamped to the range of the current plan. */
    private fun slider(title: String, start: Long, range: LongRange, zeroText: String? = null, onChange: (Long) -> Unit): View {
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
        fun show() { value.text = if (cur == 0L && zeroText != null) zeroText else "$cur ms" }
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
            text = t; textSize = 20f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            background = GradientDrawable().apply { cornerRadius = dp(12).toFloat(); setColor(0xFF1E3A33.toInt()) }; setOnClickListener { a() }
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
    private inner class MarkerView(ctx: Context, private val text: String, private val size: Int, private val kind: Kind, sel: Boolean) : View(ctx) {
        var selectedFlag = sel
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * d }
        private val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }

        override fun onDraw(c: Canvas) {
            val r = size / 2f - stroke.strokeWidth
            val base = when (kind) { Kind.TRIGGER -> mint; Kind.TARGET -> 0xFFFFC857.toInt(); Kind.EXTRA -> 0xFFFFC857.toInt(); Kind.STICK -> mint }
            fill.color = base; fill.alpha = if (selectedFlag) 110 else 55
            stroke.color = if (selectedFlag) Color.WHITE else base
            c.drawCircle(size / 2f, size / 2f, r, fill); c.drawCircle(size / 2f, size / 2f, r, stroke)
            tp.textSize = min(size * 0.22f, 13f * d)
            c.drawText(text, size / 2f, size / 2f + tp.textSize / 3f, tp)
        }
    }
}
