package org.linphone.shiroikuma

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.os.Build
import android.util.AttributeSet
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.GravityCompat
import androidx.drawerlayout.widget.DrawerLayout
import kotlin.math.abs
import org.linphone.R

/**
 * The bar down the drawer menu's open edge (白い熊, 2026-12-22), in the look of 白い熊 GNU Jami's
 * pane divider: a thin line with a rounded grip at mid-height.
 *
 * The grip is pulled to set the drawer's width, which is kept; pulled far to the left or flung
 * left, or simply tapped, it puts the drawer away, and a grip then waits at the screen's left
 * edge ([SkDrawerGrip]) to bring it back with a tap. A drawer closed any other way leaves no
 * grip behind.
 *
 * Both keys are in the default preferences, so they travel in the appearance export. Never
 * rename them.
 */
class SkDrawerBar
    @JvmOverloads
    constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {
    companion object {
        private const val KEY_WIDTH = "sk_drawer_width_dp"
        private const val KEY_COLLAPSED = "sk_drawer_collapsed"

        const val GRIP_WIDTH_DP = 6f
        const val GRIP_HEIGHT_DP = 72f
        private const val MIN_WIDTH_DP = 240f
        private const val COLLAPSE_BELOW_DP = 160f
        private const val FLING_DP = 1200f

        fun collapsed(context: Context): Boolean =
            SkTheme.prefs(context).getBoolean(KEY_COLLAPSED, false)

        fun setCollapsed(context: Context, on: Boolean) {
            if (collapsed(context) != on) {
                SkTheme.prefs(context).edit().putBoolean(KEY_COLLAPSED, on).apply()
            }
        }

        /** Puts the grip that brings a put-away drawer back on the screen under [drawer]. */
        fun install(drawer: DrawerLayout) {
            val content = drawer.getChildAt(0) as? ConstraintLayout ?: return
            val density = drawer.resources.displayMetrics.density
            val grip = SkDrawerGrip(drawer.context)
            val params = ConstraintLayout.LayoutParams(
                (24 * density).toInt(),
                ((GRIP_HEIGHT_DP + 40) * density).toInt()
            )
            params.startToStart = ConstraintLayout.LayoutParams.PARENT_ID
            params.topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            params.bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            content.addView(grip, params)
            grip.visibility = if (collapsed(drawer.context)) VISIBLE else GONE
            grip.setOnClickListener { drawer.openDrawer(GravityCompat.START, true) }
            drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
                override fun onDrawerSlide(drawerView: View, slideOffset: Float) {
                    if (slideOffset > 0f) grip.visibility = GONE
                }

                override fun onDrawerOpened(drawerView: View) {
                    setCollapsed(drawer.context, false)
                    grip.visibility = GONE
                }

                override fun onDrawerClosed(drawerView: View) {
                    grip.visibility = if (collapsed(drawer.context)) VISIBLE else GONE
                }
            })
        }
    }

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gripRect = RectF()
    private val lineWidth = resources.getDimension(R.dimen.sk_drawer_edge)

    private var downX = 0f
    private var startWidth = 0
    private var wantedWidth = 0
    private var dragging = false
    private var velocityTracker: VelocityTracker? = null

    private val panel: View?
        get() = parent as? View

    private val room: Int
        get() = (panel?.parent as? View)?.let { it.width - it.paddingLeft - it.paddingRight } ?: 0

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val stored = SkTheme.prefs(context).getInt(KEY_WIDTH, -1)
        if (stored > 0) setPanelWidth((stored * density).toInt())
    }

    private fun setPanelWidth(px: Int) {
        val view = panel ?: return
        val params = view.layoutParams as? ConstraintLayout.LayoutParams ?: return
        if (params.matchConstraintMaxWidth != px) {
            params.matchConstraintMaxWidth = px
            view.layoutParams = params
        }
    }

    private fun gripCenterY(): Float = height / 2f

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = SkRoles.color(context, "drawer_edge")
        val right = width.toFloat()
        canvas.drawRect(right - lineWidth, 0f, right, height.toFloat(), paint)
        val gripWidth = GRIP_WIDTH_DP * density
        val half = GRIP_HEIGHT_DP * density / 2
        val cy = gripCenterY()
        gripRect.set(right - gripWidth, cy - half, right, cy + half)
        canvas.drawRoundRect(gripRect, gripWidth / 2, gripWidth / 2, paint)
    }

    private fun collapse() {
        setCollapsed(context, true)
        var up = parent
        while (up != null && up !is DrawerLayout) up = up.parent
        (up as? DrawerLayout)?.closeDrawer(GravityCompat.START, true)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                // Only the grip is taken; the rest of the strip belongs to the rows under it.
                val reach = GRIP_HEIGHT_DP * density / 2 + 20 * density
                if (abs(event.y - gripCenterY()) > reach) return false
                downX = event.rawX
                startWidth = panel?.width ?: 0
                wantedWidth = startWidth
                dragging = false
                velocityTracker = VelocityTracker.obtain().also { it.addMovement(event) }
                // The drawer itself would take a sideways move as its own closing swipe.
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                val moved = event.rawX - downX
                if (!dragging && abs(moved) > touchSlop) {
                    dragging = true
                    performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                }
                if (dragging) {
                    wantedWidth = (startWidth + moved).toInt()
                    val least = (MIN_WIDTH_DP * density).toInt()
                    setPanelWidth(wantedWidth.coerceIn(least, maxOf(room, least)))
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                velocityTracker?.addMovement(event)
                velocityTracker?.computeCurrentVelocity(1000)
                val speed = velocityTracker?.xVelocity ?: 0f
                velocityTracker?.recycle()
                velocityTracker = null
                if (!dragging) {
                    performClick()
                    return true
                }
                dragging = false
                val flung = speed < -FLING_DP * density && wantedWidth < startWidth
                if (wantedWidth < COLLAPSE_BELOW_DP * density || flung) {
                    // Put away: the width it had stays the width it comes back with.
                    setPanelWidth(startWidth)
                    collapse()
                } else {
                    val least = (MIN_WIDTH_DP * density).toInt()
                    val width = wantedWidth.coerceIn(least, maxOf(room, least))
                    SkTheme.prefs(context).edit()
                        .putInt(KEY_WIDTH, (width / density).toInt()).apply()
                }
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                velocityTracker?.recycle()
                velocityTracker = null
                if (dragging) setPanelWidth(startWidth)
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        collapse()
        return true
    }
}

/** The grip at the screen's left edge while the drawer is put away by its bar: a tap opens it. */
class SkDrawerGrip(context: Context) : View(context) {
    private val density = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gripRect = RectF()
    private val exclusion = Rect()

    init {
        contentDescription = context.getString(R.string.sk_drawer_grip)
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        paint.color = SkRoles.color(context, "drawer_edge")
        val gripWidth = SkDrawerBar.GRIP_WIDTH_DP * density
        val half = SkDrawerBar.GRIP_HEIGHT_DP * density / 2
        val left = gripWidth / 2
        gripRect.set(left, height / 2f - half, left + gripWidth, height / 2f + half)
        canvas.drawRoundRect(gripRect, gripWidth / 2, gripWidth / 2, paint)
    }

    /** Keeps the system's back swipe off the grip. */
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            exclusion.set(0, 0, width, height)
            systemGestureExclusionRects = listOf(exclusion)
        }
    }
}
