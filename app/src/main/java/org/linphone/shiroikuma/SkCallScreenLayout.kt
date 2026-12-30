package org.linphone.shiroikuma

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.view.View
import android.view.ViewGroup
import org.linphone.R

/**
 * shiroikuma-rindenwa fork — the one arrangement of every call screen (白い熊, 2026-12-30).
 *
 * Narrow (one panel): the picture runs from the top to both sides and fades into the ground, the
 * name stands over its lower end, the controls at the bottom. Wide (two panels, or a screen on its
 * side): the picture at the left, the name and the controls in a pane at the right, in reach of
 * the thumb. The arrangement is worked out from the size this view is given, so there is one
 * layout for the folded and the unfolded screen and none to keep in step.
 *
 * The children are known by id; any of them may be missing:
 * `sk_poster` (the picture), `sk_picture_fallback` (the round stand-in of a caller without one),
 * `remote_video_surface`, `sk_text` (who it is) and `sk_controls`.
 */
class SkCallScreenLayout
    @JvmOverloads
    constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : ViewGroup(context, attrs) {
    private val density = resources.displayMetrics.density

    private val poster: SkPosterView? get() = findViewById(R.id.sk_poster)
    private val fallback: View? get() = findViewById(R.id.sk_picture_fallback)
    private val video: View? get() = findViewById(R.id.remote_video_surface)
    private val text: View? get() = findViewById(R.id.sk_text)
    private val controls: View? get() = findViewById(R.id.sk_controls)

    private val places = HashMap<View, Rect>()

    private var fullVideo = false
    private var halfOpened = false
    private var header = false
    private var pictureHidden = false

    /** The height the controls take at the bottom; 0 when they stand in a pane at the side. */
    var controlsHeight = 0
        private set

    /** The width of the pane at the right; 0 when everything is stacked. */
    var paneWidth = 0
        private set

    /** Whether the name had to give way to the video: the header has to name the caller then. */
    var textHidden = false
        private set

    /** Told after every layout, for what stands outside this view and has to follow it. */
    var onArranged: (() -> Unit)? = null

    /** Video over everything (full screen, picture in picture): nothing else is shown. */
    fun setFullVideo(value: Boolean) {
        if (fullVideo == value) return
        fullVideo = value
        requestLayout()
    }

    /** The device stands half opened on a table: picture above the hinge, controls below it. */
    fun setHalfOpened(value: Boolean) {
        if (halfOpened == value) return
        halfOpened = value
        requestLayout()
    }

    /** The screen has a header row lying over the top of this view. */
    fun setHeader(value: Boolean) {
        if (header == value) return
        header = value
        requestLayout()
    }

    /** No picture: video lies behind this view. */
    fun setPictureHidden(value: Boolean) {
        if (pictureHidden == value) return
        pictureHidden = value
        requestLayout()
    }

    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()

    private fun place(view: View?, left: Int, top: Int, width: Int, height: Int) {
        if (view != null) places[view] = Rect(left, top, left + width.coerceAtLeast(0), top + height.coerceAtLeast(0))
    }

    /** The height [view] wants at [width]. */
    private fun heightOf(view: View?, width: Int, limit: Int): Int {
        if (view == null || view.visibility == GONE) return 0
        view.measure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST),
        )
        return view.measuredHeight
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        places.clear()
        controlsHeight = 0
        paneWidth = 0
        textHidden = false

        val top = if (header) resources.getDimensionPixelSize(R.dimen.top_bar_height) else 0
        val showsVideo = video?.visibility == VISIBLE
        when {
            fullVideo -> {
                textHidden = true
                if (showsVideo) place(video, 0, 0, w, h) else placePicture(0, 0, w, h, centred = true)
            }
            !halfOpened && (w >= dp(WIDE_DP) || w > h) -> arrangeSideBySide(w, h, top, showsVideo)
            else -> arrangeStacked(w, h, top, showsVideo)
        }

        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            val rect = places[child]
            child.measure(
                MeasureSpec.makeMeasureSpec(rect?.width() ?: 0, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(rect?.height() ?: 0, MeasureSpec.EXACTLY),
            )
        }
    }

    private fun arrangeStacked(w: Int, h: Int, top: Int, showsVideo: Boolean) {
        val controlsH = heightOf(controls, w, h)
        val controlsTop = h - controlsH
        controlsHeight = controlsH
        place(controls, 0, controlsTop, w, controlsH)

        val textH = heightOf(text, w, h)
        val pictureEnd = if (halfOpened) minOf(controlsTop, h / 2) else controlsTop
        if (showsVideo) {
            place(video, 0, top, w, pictureEnd - top)
            if (controlsTop - pictureEnd >= textH && textH > 0) {
                place(text, 0, pictureEnd, w, textH)
            } else {
                textHidden = true
            }
            return
        }
        if (pictureHidden) {
            place(text, 0, controlsTop - textH, w, textH)
            return
        }
        // The name reaches up over the faded end of the picture — further where the screen is
        // short, so that the picture can still run to both sides.
        val free = controlsTop - textH
        val picture = hasPicture()
        val space = minOf(free + if (picture) dp(MAX_OVERLAP_DP) else 0, if (halfOpened) h / 2 else h)
        val end = placePicture(0, if (picture) 0 else top, w, space, centred = false)
        place(text, 0, if (picture) minOf(end - dp(OVERLAP_DP), free) else minOf(end, free), w, textH)
    }

    private fun arrangeSideBySide(w: Int, h: Int, top: Int, showsVideo: Boolean) {
        val pane = minOf(dp(PANE_DP), w / 2)
        val left = w - pane
        paneWidth = pane
        val controlsH = heightOf(controls, pane, h)
        val gap = dp(PANE_GAP_DP)
        val textInPane = heightOf(text, pane, h)
        val total = textInPane + gap + controlsH

        val fits = total <= h - top
        var pictureBottom = h
        if (fits) {
            val start = top + (h - top - total) / 2
            place(text, left, start, pane, textInPane)
            place(controls, left, start + textInPane + gap, pane, controlsH)
        } else {
            // A low, wide screen: the name goes under the picture, the pane is the controls'.
            place(controls, left, maxOf(0, h - controlsH), pane, minOf(controlsH, h))
            val textH = heightOf(text, left, h)
            place(text, 0, h - textH, left, textH)
            pictureBottom = h - textH + if (hasPicture()) dp(OVERLAP_DP) else 0
        }
        when {
            showsVideo -> place(video, 0, top, left, (if (fits) h else pictureBottom) - top)
            pictureHidden -> Unit
            else -> placePicture(0, 0, left + if (hasPicture()) dp(BLEED_DP) else 0, pictureBottom, centred = true)
        }
    }

    private fun hasPicture(): Boolean {
        val drawable = poster?.drawable ?: return false
        return poster?.visibility == VISIBLE && drawable.intrinsicWidth > 0 && drawable.intrinsicHeight > 0
    }

    /**
     * Fit the picture, or the stand-in, into the box from ([x], [y]) that is [w] wide and ends at
     * [bottom]. Answers where it ends. [centred]: in the middle of the box; otherwise from its top.
     */
    private fun placePicture(x: Int, y: Int, w: Int, bottom: Int, centred: Boolean): Int {
        val h = (bottom - y).coerceAtLeast(0)
        if (!hasPicture()) {
            val size = minOf(dp(STAND_IN_DP), w * 7 / 10, h * 7 / 10)
            place(fallback, x + (w - size) / 2, y + (h - size) / 2, size, size)
            return bottom
        }
        val drawable = poster!!.drawable
        val scale = minOf(w.toFloat() / drawable.intrinsicWidth, h.toFloat() / drawable.intrinsicHeight)
        val pw = minOf(w, (drawable.intrinsicWidth * scale + 0.5f).toInt())
        val ph = minOf(h, (drawable.intrinsicHeight * scale + 0.5f).toInt())
        val px = x + (w - pw) / 2
        val py = if (centred) y + (h - ph) / 2 else y
        place(poster, px, py, pw, ph)
        val slack = dp(1f)
        val header = if (this.header) resources.getDimensionPixelSize(R.dimen.top_bar_height) else 0
        poster?.setEdges(
            left = px > slack,
            top = py > slack,
            right = px + pw < measuredWidth - slack,
            bottom = py + ph < measuredHeight - slack,
            veilHeight = (header * 3 / 2 - py).coerceAtLeast(0),
        )
        return py + ph
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == GONE) continue
            val rect = places[child]
            if (rect == null) child.layout(0, 0, 0, 0) else child.layout(rect.left, rect.top, rect.right, rect.bottom)
        }
        // Posted: what follows this view may ask for a layout of its own.
        onArranged?.let { post(it) }
    }

    companion object {
        /** From this width on, the picture and the controls stand side by side. */
        private const val WIDE_DP = 600f
        private const val PANE_DP = 420f
        private const val PANE_GAP_DP = 28f

        /** How far the name reaches up over the faded end of the picture. */
        private const val OVERLAP_DP = 48f
        private const val MAX_OVERLAP_DP = 120f

        /** How far the faded right end of the picture reaches in under the pane. */
        private const val BLEED_DP = 28f
        private const val STAND_IN_DP = 200f
    }
}
