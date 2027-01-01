package org.linphone.shiroikuma.share

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.linphone.shiroikuma.file.SkFileDraw

/**
 * shiroikuma-rindenwa fork — the frame and title of a dialog that belongs to the share dialog, in its
 * width and look. It stays clear of the bars at both ends of the screen and of the keyboard.
 */
@SuppressLint("ViewConstructor")
internal class SkShareBox(
    private val activity: Activity,
    title: Int,
    icon: Int,
    /** As high as there is room, so that it does not jump while a list in it grows shorter. */
    private val isFilling: Boolean
) : LinearLayout(activity) {
    private val draw = SkFileDraw(activity)

    init {
        orientation = VERTICAL
        background = draw.box("dialog_frame", 2f, 16f, ground = "dialog_ground")
        clipToOutline = true
        // The frame is drawn behind the contents, which therefore keep off it.
        val frame = draw.dp(2f)
        setPadding(frame, frame, frame, frame)
        // No field is to open the keyboard by itself.
        isFocusableInTouchMode = true
        val head = draw.row()
        head.setPadding(draw.dp(14f), draw.dp(12f), draw.dp(14f), draw.dp(8f))
        head.addView(draw.icon(icon, "dialog_title"), LayoutParams(draw.dp(24f), draw.dp(24f)))
        head.addView(
            draw.text(activity.getString(title), 19f, "dialog_title", bold = true),
            draw.wrap().apply { marginStart = draw.dp(10f) }
        )
        addView(head, LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val screen = activity.window.decorView
        val bars = ViewCompat.getRootWindowInsets(screen)?.getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val bar = if (bars == null) draw.dp(40f) else maxOf(bars.top, bars.bottom)
        var most = screen.height - 2 * (bar + draw.dp(8f))
        if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            most = minOf(most, MeasureSpec.getSize(heightMeasureSpec))
        }
        val mode = if (isFilling) MeasureSpec.EXACTLY else MeasureSpec.AT_MOST
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(most, mode))
    }

    /** Shows [dialog] with this box in it. */
    fun showIn(dialog: Dialog) {
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(this)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            @Suppress("DEPRECATION")
            setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN
            )
            val isWide = activity.resources.configuration.screenWidthDp >= 600
            val width = activity.window.decorView.width - draw.dp(32f)
            setLayout(minOf(width, draw.dp(if (isWide) 620f else 420f)), WRAP_CONTENT)
        }
        dialog.show()
    }
}
