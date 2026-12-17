package com.dhiva404.textra.overlay

import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import com.dhiva404.textra.domain.*
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

interface ControlCallbacks {
    fun press(uid: String)
    fun release(uid: String)
    fun stick(uid: String, x: Float, y: Float)
    /** Edit mode: view dragged by (dx, dy) px; final=true on release. */
    fun dragged(view: ControlView, dx: Float, dy: Float, final: Boolean)
}

/** A floating on-screen control rendered for one MappingElement. */
class ControlView(ctx: Context, val el: MappingElement, private val cb: ControlCallbacks) : View(ctx) {
    var editMode = false
    private var pressed = false
    private var activeId = -1
    private var knobX = 0f
    private var knobY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f * resources.displayMetrics.density }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER }
    private val rect = RectF()

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        val col = el.colorArgb
        val dim = if (el.enabled) 1f else 0.4f
        fill.color = col; fill.alpha = ((if (pressed) 0.65f else 0.28f) * 255 * dim).toInt()
        stroke.color = if (editMode) Color.WHITE else col; stroke.alpha = (255 * dim).toInt()
        stroke.pathEffect = if (editMode) DashPathEffect(floatArrayOf(14f, 10f), 0f) else null
        val r = min(w, h) / 2f - stroke.strokeWidth
        when {
            el.type.isContinuous -> {
                c.drawCircle(w / 2, h / 2, r, fill); c.drawCircle(w / 2, h / 2, r, stroke)
                if (el.type == ElementType.DPAD) {
                    stroke.pathEffect = null
                    c.drawLine(w / 2, h / 2 - r * 0.8f, w / 2, h / 2 + r * 0.8f, stroke)
                    c.drawLine(w / 2 - r * 0.8f, h / 2, w / 2 + r * 0.8f, h / 2, stroke)
                }
                fill.alpha = (200 * dim).toInt()
                c.drawCircle(w / 2 + knobX, h / 2 + knobY, r * 0.38f, fill)
            }
            else -> {
                c.drawCircle(w / 2, h / 2, r, fill); c.drawCircle(w / 2, h / 2, r, stroke)
            }
        }
        text.textSize = min(w, h) * 0.26f
        val label = (el.icon + " " + el.label).trim()
        if (label.isNotEmpty()) c.drawText(label, w / 2, h / 2 + text.textSize / 3, text)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (editMode) {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { lastRawX = e.rawX; lastRawY = e.rawY; pressed = true; invalidate() }
                MotionEvent.ACTION_MOVE -> { cb.dragged(this, e.rawX - lastRawX, e.rawY - lastRawY, false); lastRawX = e.rawX; lastRawY = e.rawY }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { pressed = false; cb.dragged(this, 0f, 0f, true); invalidate() }
            }
            return true
        }
        com.dhiva404.textra.input.RealTouches.track(e, trackedIds)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activeId = e.getPointerId(0)
                pressed = true; performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                if (el.type.isContinuous) stickTo(e.x, e.y) else cb.press(el.uid)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (pressed && el.type.isContinuous) {
                // follow the finger that started the press, not "pointer 0" (which changes when another finger lifts)
                val i = e.findPointerIndex(activeId).takeIf { it >= 0 } ?: 0
                stickTo(e.getX(i), e.getY(i))
            }
            MotionEvent.ACTION_POINTER_UP -> if (pressed && e.getPointerId(e.actionIndex) == activeId) finishPress()
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> finishPress()
        }
        return true
    }

    /** Always lets go of the element: on lift, cancel, a second finger lifting the first, or the window disappearing. */
    private fun finishPress() {
        if (!pressed) return
        pressed = false; activeId = -1
        if (el.type.isContinuous) { knobX = 0f; knobY = 0f; cb.stick(el.uid, 0f, 0f) } else cb.release(el.uid)
        invalidate()
    }

    private val trackedIds = HashSet<Int>()

    override fun onDetachedFromWindow() {
        if (!editMode) finishPress()
        com.dhiva404.textra.input.RealTouches.forget(trackedIds); trackedIds.clear()   // never leave a ghost finger behind
        super.onDetachedFromWindow()
    }

    private fun stickTo(px: Float, py: Float) {
        val radius = min(width, height) / 2f
        var dx = (px - width / 2f) / radius
        var dy = (py - height / 2f) / radius
        val m = hypot(dx, dy)
        if (m > 1f) { dx /= m; dy /= m }
        knobX = dx * radius * 0.6f; knobY = dy * radius * 0.6f
        if (el.type == ElementType.DPAD) {
            val (x, y) = JoystickEngine.fromDirections(dy < -0.35f, dy > 0.35f, dx < -0.35f, dx > 0.35f)
            cb.stick(el.uid, x, y)
        } else cb.stick(el.uid, dx, dy)
        invalidate()
    }
}

/** Non-interactive crosshair drawn in its own overlay window. */
class CrosshairView(ctx: Context, var cfg: CrosshairConfig) : View(ctx) {
    private val density = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Window side in px for this configuration. */
    fun sidePx(): Int = ((cfg.sizeDp + cfg.thicknessDp + 2) * 2 * density).toInt()

    override fun onDraw(c: Canvas) {
        val cx = width / 2f; val cy = height / 2f
        val size = cfg.sizeDp * density; val t = cfg.thicknessDp * density; val gap = cfg.gapDp * density
        p.color = cfg.colorArgb; p.alpha = (cfg.opacity * 255).toInt(); p.strokeWidth = t; p.strokeCap = Paint.Cap.ROUND
        fun lines() {
            c.drawLine(cx - size, cy, cx - gap, cy, p); c.drawLine(cx + gap, cy, cx + size, cy, p)
            c.drawLine(cx, cy - size, cx, cy - gap, p); c.drawLine(cx, cy + gap, cx, cy + size, p)
        }
        when (cfg.shape) {
            CrosshairShape.DOT -> { p.style = Paint.Style.FILL; c.drawCircle(cx, cy, size / 2f.coerceAtLeast(1f), p) }
            CrosshairShape.CIRCLE -> { p.style = Paint.Style.STROKE; c.drawCircle(cx, cy, size, p) }
            CrosshairShape.CROSS -> { p.style = Paint.Style.STROKE; c.drawLine(cx - size, cy, cx + size, cy, p); c.drawLine(cx, cy - size, cx, cy + size, p) }
            CrosshairShape.LINES -> { p.style = Paint.Style.STROKE; lines() }
            CrosshairShape.DOT_CROSS -> {
                p.style = Paint.Style.STROKE; lines()
                p.style = Paint.Style.FILL; c.drawCircle(cx, cy, t * 1.2f, p)
            }
        }
    }
}
