package org.linphone.shiroikuma

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Shader
import android.util.AttributeSet
import androidx.appcompat.widget.AppCompatImageView

/**
 * shiroikuma-rindenwa fork — the other party's picture on a call screen, as a poster (白い熊,
 * 2026-12-30): whole, never cropped, without a frame, and fading into the ground at the edges
 * that do not lie on the edge of the screen. [SkCallScreenLayout] gives the view exactly the
 * picture's own proportions and says which edges fade.
 */
class SkPosterView
    @JvmOverloads
    constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : AppCompatImageView(context, attrs) {
    private var fadeLeft = false
    private var fadeTop = false
    private var fadeRight = false
    private var fadeBottom = false

    /** How far down a dark veil reaches from the top, for the icons that lie over the picture. */
    private var veil = 0

    private val mask = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
    private val veilPaint = Paint()

    fun setEdges(left: Boolean, top: Boolean, right: Boolean, bottom: Boolean, veilHeight: Int) {
        fadeLeft = left
        fadeTop = top
        fadeRight = right
        fadeBottom = bottom
        veil = veilHeight
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (drawable == null || width == 0 || height == 0) return
        val w = width.toFloat()
        val h = height.toFloat()
        val layer = canvas.saveLayer(0f, 0f, w, h, null)
        super.onDraw(canvas)
        if (veil > 0) {
            val ground = SkRoles.color(context, "sk_call_background")
            val end = veil.toFloat()
            veilPaint.shader = LinearGradient(
                0f, 0f, 0f, end,
                intArrayOf(SkTheme.withAlpha(ground, 0.8f), SkTheme.withAlpha(ground, 0.65f), SkTheme.withAlpha(ground, 0f)),
                floatArrayOf(0f, 0.6f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, end, veilPaint)
        }
        // Each mask is opaque where the picture stays and clear at the edge that fades.
        if (fadeBottom) fade(canvas, 0f, h * 0.93f, 0f, h * 0.45f)
        if (fadeTop) fade(canvas, 0f, 0f, 0f, h * 0.14f)
        if (fadeLeft) fade(canvas, 0f, 0f, w * 0.22f, 0f)
        if (fadeRight) fade(canvas, w, 0f, w * 0.68f, 0f)
        canvas.restoreToCount(layer)
    }

    /** Clear at the first point, opaque from the second one on. */
    private fun fade(canvas: Canvas, x0: Float, y0: Float, x1: Float, y1: Float) {
        mask.shader = LinearGradient(x0, y0, x1, y1, 0, -0x1000000, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), mask)
    }
}
