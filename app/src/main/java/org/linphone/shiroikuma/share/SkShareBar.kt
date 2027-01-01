package org.linphone.shiroikuma.share

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.util.TypedValue
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import org.linphone.shiroikuma.SkRoles
import org.linphone.shiroikuma.SkTheme

/**
 * shiroikuma-rindenwa fork — the scroll bar of the share dialog, after 記事's `SkScrollBar`: a grip on a
 * thin line in the gap between the pills and the frame, and how far one is, floating beside Cancel.
 * Only the grip is dragged; every other touch goes through to what lies below.
 *
 * **The floating count has no frame** (白い熊, 2026-12-31): a framed one looks like a pill to be tapped.
 * It is bare digits with the ground coming up softly around them.
 */
@SuppressLint("ViewConstructor")
internal class SkShareBar(
    context: Context,
    private val target: View,
    /** The pill in the bottom right corner the count stands beside. */
    private val corner: View,
    private val source: Source
) : View(context) {
    interface Source {
        /** How far it is scrolled, 0 to 1; below 0 when everything fits. */
        fun part(): Float

        fun scrollTo(part: Float)

        /** The floating text; empty for none. */
        fun count(): String
    }

    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val letters = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 17f, resources.displayMetrics)
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.RIGHT
    }
    private val box = RectF()
    private val here = IntArray(2)
    private val there = IntArray(2)
    private var top = 0f
    private var tall = 0f
    private var grip = 0f
    private var gripTop = 0f
    private var isThere = false
    private var isHeld = false
    private var heldAt = 0f
    private var heldPart = 0f

    private fun measureGrip() {
        getLocationInWindow(here)
        target.getLocationInWindow(there)
        top = (there[1] - here[1]).toFloat()
        tall = minOf(target.height.toFloat(), height - top)
        grip = minOf(72 * density, tall / 3)
        val part = if (isHeld) heldPart else source.part()
        isThere = part >= 0 && tall > 0
        gripTop = top + part * (tall - grip)
    }

    override fun onDraw(canvas: Canvas) {
        measureGrip()
        if (tall <= 0) return
        if (isThere) {
            val right = width.toFloat()
            val middle = right - 3 * density
            val wide = (if (isHeld) 8 else 6) * density
            paint.style = Paint.Style.FILL
            paint.color = SkRoles.color(context, "share_scroll_line")
            canvas.drawRect(middle - 0.625f * density, top, middle + 0.625f * density, top + tall, paint)
            paint.color = SkRoles.color(context, "share_scroll_grip")
            box.set(right - wide, gripTop, right, gripTop + grip)
            canvas.drawRoundRect(box, wide / 2, wide / 2, paint)
        }
        drawCount(canvas)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            systemGestureExclusionRects = if (isThere) listOf(touchArea()) else emptyList()
        }
    }

    private fun touchArea() = Rect(
        Math.round(width - 20 * density),
        Math.round(gripTop - 10 * density),
        width,
        Math.round(gripTop + grip + 10 * density)
    )

    private fun drawCount(canvas: Canvas) {
        val text = source.count()
        if (text.isEmpty() || corner.width == 0) return
        corner.getLocationInWindow(there)
        // 12 dp left of Cancel, its middle level with Cancel's top edge.
        val right = there[0] - here[0] - 12 * density
        val middle = (there[1] - here[1]).toFloat()
        halo(canvas, right - letters.measureText(text), right, middle)
        letters.color = SkRoles.color(context, "share_count_text")
        canvas.drawText(text, right, middle - (letters.ascent() + letters.descent()) / 2, letters)
    }

    // The ground behind the digits, whole beneath them and gone 14 dp further out. Laid down in layers
    // from the outside in, because a blur is not drawn by every version of the system.
    private fun halo(canvas: Canvas, left: Float, right: Float, middle: Float) {
        val ground = SkRoles.color(context, "share_count_ground")
        val half = 10 * density
        var covered = 0f
        for (i in 1..HALO_STEPS) {
            val t = i / HALO_STEPS.toFloat()
            val cover = t * t * (3 - 2 * t) * 0.97f
            val out = 3 * density + 11 * density * (1 - t)
            paint.color = SkTheme.withAlpha(ground, (cover - covered) / (1 - covered))
            covered = cover
            box.set(left - out, middle - half - out, right + out, middle + half + out)
            canvas.drawRoundRect(box, half + out, half + out, paint)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                measureGrip()
                if (!isThere || !touchArea().contains(event.x.toInt(), event.y.toInt())) return false
                parent?.requestDisallowInterceptTouchEvent(true)
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                heldAt = event.y - gripTop
                heldPart = source.part()
                isHeld = true
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> if (isHeld) {
                measureGrip()
                heldPart = ((event.y - heldAt - top) / maxOf(1f, tall - grip)).coerceIn(0f, 1f)
                source.scrollTo(heldPart)
                invalidate()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                isHeld = false
                invalidate()
            }
        }
        return true
    }

    private companion object {
        const val HALO_STEPS = 12
    }
}
