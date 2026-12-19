package com.dhiva404.textra.overlay

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextClock
import android.widget.TextView
import android.widget.Toast
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** What the game bar can ask the overlay service to do. Every item maps to something TEXTRA really does. */
interface GameBarCallbacks {
    fun onItem(id: String)
    fun isOn(id: String): Boolean
    fun onClose()
}

private val MINT: Int get() = Brand.accent
private const val MINT_DIM = 0xFF12324B.toInt()
private const val MUTED = 0xFF8A97AD.toInt()

/**
 * The quick panel that opens when you swipe in from the screen edge while a game is running.
 * Proportions follow the reference: the card is ~78% of the screen width, two 3x2 tool grids around the RAM / FPS / CPU
 * gauge, brightness + volume sliders underneath. Drag the clock strip to move the whole bar (the spot is remembered).
 */
class GameBarView(ctx: Context, private val cb: GameBarCallbacks, private val landscape: Boolean) : FrameLayout(ctx) {
    private val dm = resources.displayMetrics
    /** 1u = 1 pixel of the 2460 px wide reference layout, scaled to this screen. */
    private val u: Float = if (landscape) maxOf(dm.widthPixels, dm.heightPixels) / 2460f else dm.widthPixels / 760f
    private fun p(v: Float) = (v * u).roundToInt()
    private val k = u * 1.9f      // "dp" for the round buttons / icon strokes
    private val kg = u * 2.46f    // "dp" for the gauge

    private class Item(val id: String, val label: String)

    private val left = listOf(
        Item("keymap", "Edit keymap"), Item("settings", "General settings"), Item("monitor", "Monitoring Info"),
        Item("crosshair", "Crosshair (hold: design)"), Item("sens", "Sensitivity Settings"), Item("mapping", "Mapping ON / OFF"),
    )
    private val right = listOf(
        Item("rotation", "Orientation Lock"), Item("coords", "Show Coordinates"), Item("touches", "Show Touches"),
        Item("ram", "Clean RAM"), Item("return", "Return to App"), Item("off", "Turn off App"),
    )

    private val icons = HashMap<String, GlyphButton>()
    private lateinit var gauge: GaugeView
    private val info = TextView(ctx).apply { setTextColor(0xFF8A97AD.toInt()); setTextSize(TypedValue.COMPLEX_UNIT_PX, 26f * u); gravity = Gravity.CENTER; text = "" }
    private val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }

    init {
        setBackgroundColor(0xB0000000.toInt())
        setOnClickListener { cb.onClose() }                     // tap outside the card closes the bar

        val card = FrameCard(context, u).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(p(70f), p(8f), p(70f), p(26f))
            isClickable = true                                  // swallow taps on the card itself
        }
        // clock strip = drag handle for the whole bar
        val clock = TextClock(context).apply {
            format12Hour = "hh:mm a"; format24Hour = "HH:mm"
            setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_PX, 36f * u); typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
        }
        var lx = 0f; var ly = 0f
        clock.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lx = e.rawX; ly = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    column.translationX += e.rawX - lx; column.translationY += e.rawY - ly
                    lx = e.rawX; ly = e.rawY
                    offX = column.translationX; offY = column.translationY
                }
            }
            true
        }
        card.addView(clock, LinearLayout.LayoutParams(p(420f), p(50f)))
        card.addView(info, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = p(4f) })

        gauge = GaugeView(context, kg)
        val grids = LinearLayout(context).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        grids.addView(grid(left))
        grids.addView(gauge, LinearLayout.LayoutParams(p(580f), p(225f)).apply { setMargins(p(34f), p(10f), p(34f), p(10f)) })
        grids.addView(grid(right))
        card.addView(grids, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val cardW = if (landscape) p(1920f) else ViewGroup.LayoutParams.WRAP_CONTENT
        column.addView(card, LinearLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT))
        column.addView(sliders(), LinearLayout.LayoutParams(cardW, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = p(36f) })
        column.isClickable = false
        column.translationX = offX; column.translationY = offY

        addView(column, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = p(40f) })
        refresh()
    }

    private fun grid(items: List<Item>): View {
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        items.chunked(3).forEach { rowItems ->
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            rowItems.forEach { row.addView(cell(it), LinearLayout.LayoutParams(p(197f), ViewGroup.LayoutParams.WRAP_CONTENT)) }
            box.addView(row)
        }
        return box
    }

    private fun cell(it: Item): View {
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL; setPadding(p(3f), p(8f), p(3f), p(6f)) }
        val btn = GlyphButton(context, it.id, k)
        icons[it.id] = btn
        col.addView(btn, LinearLayout.LayoutParams(p(94f), p(94f)))
        col.addView(TextView(context).apply {
            text = it.label; setTextColor(Color.WHITE); setTextSize(TypedValue.COMPLEX_UNIT_PX, 28f * u); gravity = Gravity.CENTER; maxLines = 2
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = p(6f) })
        col.setOnClickListener { _ -> cb.onItem(it.id); refresh() }
        if (it.id == "crosshair") col.setOnLongClickListener { _ -> cb.onItem("crosshair_design"); true }
        col.setOnTouchListener { v, e ->
            when (e.actionMasked) { MotionEvent.ACTION_DOWN -> v.alpha = 0.6f; MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.alpha = 1f }
            false
        }
        return col
    }

    private fun sliders(): View {
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

        fun seek(max: Int, start: Int, onChange: (Int) -> Unit) = SeekBar(context).apply {
            this.max = max; progress = start.coerceIn(0, max)
            progressTintList = android.content.res.ColorStateList.valueOf(MINT)
            thumbTintList = android.content.res.ColorStateList.valueOf(MINT)
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF2A4560.toInt())
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, pr: Int, fromUser: Boolean) { if (fromUser) onChange(pr) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
        }

        val brightness = runCatching { Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(p(70f), 0, p(70f), 0) }
        row.addView(GlyphView(context, "sun", k), LinearLayout.LayoutParams(p(50f), p(50f)))
        row.addView(seek(255, brightness) { v -> setBrightness(v.coerceAtLeast(1)) }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 410f))
        row.addView(View(context), LinearLayout.LayoutParams(0, 1, 640f))
        row.addView(seek(maxVol, audio.getStreamVolume(AudioManager.STREAM_MUSIC)) { pr ->
            runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, pr, 0) }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 350f))
        row.addView(GlyphView(context, "speaker", k), LinearLayout.LayoutParams(p(50f), p(50f)))
        return row
    }

    /** Brightness needs the "Modify system settings" permission. */
    private fun setBrightness(v: Int) {
        if (!Settings.System.canWrite(context)) { askWriteSettings(); return }
        runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, v)
        }
    }

    private var askedWrite = 0L
    private fun askWriteSettings() {
        val now = System.currentTimeMillis()
        if (now - askedWrite < 4000) return
        askedWrite = now
        Toast.makeText(context, "Allow \"Modify system settings\" for TEXTRA first", Toast.LENGTH_LONG).show()
        runCatching {
            context.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        cb.onClose()
    }

    fun refresh() {
        icons.forEach { (id, v) -> v.on = cb.isOn(id); v.invalidate() }
    }

    fun setInfo(text: String) { info.text = text }

    fun setStats(ramPct: Int?, fps: Int?, cpuPct: Int?, fpsNote: String? = null) {
        gauge.ram = ramPct; gauge.fps = fps; gauge.cpu = cpuPct; gauge.note = fpsNote; gauge.invalidate()
    }

    companion object {
        /** Where the user last dragged the bar to (kept while the app process lives). */
        private var offX = 0f
        private var offY = 0f

        /** Percent CPU use between two /proc/stat "cpu" lines, null when it cannot be computed. */
        fun cpuPercent(prev: LongArray?, line: String): Pair<Int?, LongArray?> {
            val pr = line.trim().split(Regex("\\s+"))
            if (pr.size < 8 || pr[0] != "cpu") return null to prev
            val v = LongArray(8) { pr[it + 1].toLongOrNull() ?: 0L }
            val total = v.sum(); val idle = v[3] + v[4]
            val cur = longArrayOf(total, idle)
            if (prev == null) return null to cur
            val dt = total - prev[0]; val di = idle - prev[1]
            val pct = if (dt <= 0) null else (100f * (dt - di) / dt).roundToInt().coerceIn(0, 100)
            return pct to cur
        }

        fun cardWidthFor(screenW: Int, d: Float) = min(screenW - (24 * d).toInt(), (780 * d).toInt())
    }
}

// ---------------------------------------------------------------------------------------------------------------------
/** Dark card with chamfered corners, a notch at the top and bottom centre and a glowing mint outline. */
private class FrameCard(ctx: Context, private val u: Float) : LinearLayout(ctx) {
    private val d = u * 2.4f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xF20E1522.toInt() }
    private val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7f * d; color = Brand.a(0x33); strokeJoin = Paint.Join.ROUND }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = MINT; strokeJoin = Paint.Join.ROUND }
    private val path = Path()

    init { setWillNotDraw(false) }

    override fun onDraw(c: Canvas) {
        val inset = 4f * d
        val w = width - 2 * inset; val h = height - 2 * inset
        val cut = 55f * u; val notch = 50f * u
        val half = min(w * 0.2f, 385f * u)
        val cx = inset + w / 2f
        val l = inset; val t = inset; val r = inset + w; val b = inset + h
        path.reset()
        path.moveTo(l + cut, t)
        path.lineTo(cx - half, t); path.lineTo(cx - half + notch, t + notch)
        path.lineTo(cx + half - notch, t + notch); path.lineTo(cx + half, t)
        path.lineTo(r - cut, t); path.lineTo(r, t + cut)
        path.lineTo(r, b - cut); path.lineTo(r - cut, b)
        path.lineTo(cx + half, b); path.lineTo(cx + half - notch, b - notch)
        path.lineTo(cx - half + notch, b - notch); path.lineTo(cx - half, b)
        path.lineTo(l + cut, b); path.lineTo(l, b - cut)
        path.lineTo(l, t + cut); path.close()
        c.drawPath(path, fill)
        c.drawPath(path, glow)
        c.drawPath(path, line)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
/** RAM / FPS / CPU: two segmented arcs (RAM left, CPU right) around a dark box with the three numbers. */
private class GaugeView(ctx: Context, private val d: Float) : View(ctx) {
    var ram: Int? = null
    var fps: Int? = null
    var cpu: Int? = null
    /** Why there is no FPS number (shown in small text under the gauge). */
    var note: String? = null
    private val seg = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d; color = Brand.a(0x77) }
    private val boxFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xFF111A29.toInt() }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MINT; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = MUTED; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    private fun arc(c: Canvas, leftSide: Boolean, pct: Int?) {
        val n = 7
        val filled = ((pct ?: 0) / 100f * n).roundToInt().coerceIn(0, n)
        val segH = height * 0.095f; val segW = 20f * d
        val top = height * 0.14f; val bottom = height * 0.86f
        val step = (bottom - top - segH) / (n - 1)
        for (i in 0 until n) {                       // i = 0 is the bottom segment
            val y = bottom - segH - i * step
            val t = i / (n - 1f)
            val bulge = (sin(PI * t) * 12f * d).toFloat()   // the arc bends away from the centre in the middle
            val x = if (leftSide) 3f * d + (12f * d - bulge) else width - 3f * d - segW - (12f * d - bulge)
            seg.color = if (i < filled) MINT else MINT_DIM
            rect.set(x, y, x + segW, y + segH)
            c.drawRoundRect(rect, 3f * d, 3f * d, seg)
        }
    }

    override fun onDraw(c: Canvas) {
        arc(c, true, ram); arc(c, false, cpu)
        val bx = 38f * d; val by = height * 0.12f
        rect.set(bx, by, width - bx, height - by)
        c.drawRoundRect(rect, 22f * d, 22f * d, boxFill)
        c.drawRoundRect(rect, 22f * d, 22f * d, box)
        val cx = width / 2f; val cy = height / 2f
        val dx = (width - 2 * bx) / 3.1f
        small.textSize = 11f * d
        big.textSize = 19f * d
        c.drawText(ram?.let { "$it%" } ?: "--", cx - dx, cy + 2f * d, big)
        c.drawText("RAM", cx - dx, cy + 20f * d, small)
        big.textSize = 30f * d
        c.drawText(fps?.toString() ?: "--", cx, cy + 6f * d, big)
        c.drawText("FPS", cx, cy + 24f * d, small)
        if (fps == null) note?.let {
            small.textSize = 8.5f * d
            c.drawText(if (it.length > 34) it.take(33) + "…" else it, cx, cy + 40f * d, small)
            small.textSize = 11f * d
        }
        big.textSize = 19f * d
        c.drawText(cpu?.let { "$it%" } ?: "--", cx + dx, cy + 2f * d, big)
        c.drawText("CPU", cx + dx, cy + 20f * d, small)
    }
}

// ---------------------------------------------------------------------------------------------------------------------
/** Round tool button: dark disc, white line icon; when switched ON it fills green with a mint ring. */
private class GlyphButton(ctx: Context, private val kind: String, private val d: Float) : View(ctx) {
    var on = false
    private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f; val r = min(width, height) / 2f - 2f * d
        disc.color = if (on) 0xFF0E7490.toInt() else 0xFF2A3850.toInt()
        ring.strokeWidth = if (on) 2.5f * d else 1f * d
        ring.color = if (on) MINT else 0xFF2A3850.toInt()
        c.drawCircle(cx, cy, r, disc); c.drawCircle(cx, cy, r, ring)
        drawGlyph(c, kind, cx, cy, r * 0.46f, ink, d, Color.WHITE)
    }
}

/** Bare icon (used next to the sliders). */
private class GlyphView(ctx: Context, private val kind: String, private val d: Float) : View(ctx) {
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        drawGlyph(c, kind, width / 2f, height / 2f, min(width, height) * 0.38f, ink, d, Color.WHITE)
    }
}

/** Draws a simple line icon centred at (cx, cy); [r] is the half size of the glyph. */
private fun drawGlyph(c: Canvas, kind: String, cx: Float, cy: Float, r: Float, p: Paint, d: Float, color: Int) {
    p.reset(); p.isAntiAlias = true; p.color = color
    p.style = Paint.Style.STROKE; p.strokeWidth = 2f * d; p.strokeCap = Paint.Cap.ROUND; p.strokeJoin = Paint.Join.ROUND
    fun line(x1: Float, y1: Float, x2: Float, y2: Float) = c.drawLine(cx + x1 * r, cy + y1 * r, cx + x2 * r, cy + y2 * r, p)
    val oval = RectF()
    fun arc(rad: Float, start: Float, sweep: Float, ox: Float = 0f, oy: Float = 0f) {
        oval.set(cx + (ox - rad) * r, cy + (oy - rad) * r, cx + (ox + rad) * r, cy + (oy + rad) * r)
        c.drawArc(oval, start, sweep, false, p)
    }
    val path = Path()
    fun poly(vararg pts: Float, close: Boolean = false) {
        path.reset(); path.moveTo(cx + pts[0] * r, cy + pts[1] * r)
        var i = 2
        while (i < pts.size) { path.lineTo(cx + pts[i] * r, cy + pts[i + 1] * r); i += 2 }
        if (close) path.close()
        c.drawPath(path, p)
    }
    when (kind) {
        "keymap" -> {                                    // finger tapping
            line(-0.15f, -0.9f, -0.15f, 0.15f)
            arc(0.28f, 180f, 180f, 0.13f, -0.9f)
            poly(-0.15f, 0.15f, -0.7f, 0.05f, -0.2f, 0.95f, 0.75f, 0.95f, 0.8f, 0.2f, 0.4f, 0.0f)
        }
        "settings" -> {
            c.drawCircle(cx, cy, r * 0.32f, p); c.drawCircle(cx, cy, r * 0.68f, p)
            for (i in 0 until 8) {
                val a = i * PI / 4
                line((0.68 * cos(a)).toFloat(), (0.68 * sin(a)).toFloat(), (1.0 * cos(a)).toFloat(), (1.0 * sin(a)).toFloat())
            }
        }
        "monitor" -> {
            c.drawCircle(cx, cy, r, p)
            poly(-0.7f, 0f, -0.3f, 0f, -0.1f, -0.5f, 0.15f, 0.5f, 0.35f, 0f, 0.7f, 0f)
        }
        "crosshair" -> {
            c.drawCircle(cx, cy, r * 0.55f, p)
            line(0f, -1f, 0f, -0.3f); line(0f, 1f, 0f, 0.3f); line(-1f, 0f, -0.3f, 0f); line(1f, 0f, 0.3f, 0f)
        }
        "sens" -> {
            path.reset(); path.moveTo(cx - r, cy + 0.2f * r)
            path.quadTo(cx - 0.5f * r, cy - 1.0f * r, cx, cy + 0.1f * r)
            path.quadTo(cx + 0.5f * r, cy + 1.0f * r, cx + r, cy - 0.2f * r)
            c.drawPath(path, p)
            p.style = Paint.Style.FILL
            c.drawCircle(cx - r, cy + 0.2f * r, 0.12f * r, p); c.drawCircle(cx + r, cy - 0.2f * r, 0.12f * r, p)
        }
        "mapping" -> poly(-0.45f, -0.8f, 0.85f, 0f, -0.45f, 0.8f, close = true)
        "rotation" -> {
            arc(0.85f, 20f, 290f)
            poly(0.7f, -0.9f, 0.85f, -0.35f, 0.3f, -0.45f)
            c.drawRect(cx - 0.3f * r, cy - 0.02f * r, cx + 0.3f * r, cy + 0.45f * r, p)
            arc(0.2f, 180f, 180f, 0f, -0.02f)
        }
        "coords" -> {
            c.drawCircle(cx, cy, r * 0.95f, p); c.drawCircle(cx, cy, r * 0.5f, p)
            p.style = Paint.Style.FILL; c.drawCircle(cx, cy, r * 0.14f, p)
        }
        "touches" -> {
            p.pathEffect = DashPathEffect(floatArrayOf(5f * d, 5f * d), 0f)
            c.drawCircle(cx, cy, r * 0.95f, p)
            p.pathEffect = null
        }
        "ram" -> {                                       // broom
            line(0.85f, -0.95f, 0.1f, 0.0f)
            poly(0.1f, 0.0f, -0.55f, 0.1f, -0.9f, 0.95f, 0.35f, 0.95f, 0.45f, 0.25f, close = true)
            line(-0.4f, 0.45f, -0.3f, 0.95f); line(0.0f, 0.4f, 0.0f, 0.95f)
        }
        "return" -> {
            poly(0.15f, -0.85f, 0.85f, -0.85f, 0.85f, 0.85f, 0.15f, 0.85f)
            line(-0.95f, 0f, 0.45f, 0f)
            poly(0.0f, -0.4f, 0.45f, 0f, 0.0f, 0.4f)
        }
        "off" -> {
            arc(0.8f, 310f, 280f, 0f, 0.1f)
            line(0f, -0.95f, 0f, -0.05f)
        }
        "sun" -> {
            c.drawCircle(cx, cy, r * 0.38f, p)
            for (i in 0 until 8) {
                val a = i * PI / 4
                line((0.65 * cos(a)).toFloat(), (0.65 * sin(a)).toFloat(), (1.0 * cos(a)).toFloat(), (1.0 * sin(a)).toFloat())
            }
        }
        "speaker" -> {
            poly(-0.95f, -0.3f, -0.5f, -0.3f, 0.05f, -0.8f, 0.05f, 0.8f, -0.5f, 0.3f, -0.95f, 0.3f, close = true)
            arc(0.35f, -50f, 100f, 0.1f, 0f); arc(0.7f, -50f, 100f, 0.1f, 0f)
        }
    }
}
