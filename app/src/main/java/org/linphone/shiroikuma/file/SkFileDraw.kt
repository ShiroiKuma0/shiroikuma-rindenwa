package org.linphone.shiroikuma.file

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import org.linphone.shiroikuma.SkLabelIcon
import org.linphone.shiroikuma.SkMenus
import org.linphone.shiroikuma.SkRoles

/** shiroikuma-rindenwa fork — the few things every part of the file dialog is drawn with. */
internal class SkFileDraw(val context: Context) {
    val density = context.resources.displayMetrics.density

    fun dp(value: Float): Int = Math.round(value * density)

    fun color(role: String): Int = SkRoles.color(context, role)

    fun text(value: CharSequence, sizeSp: Float, role: String, bold: Boolean = false): TextView = TextView(context).apply {
        text = value
        setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setTextColor(color(role))
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun icon(@DrawableRes res: Int, role: String): ImageView = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(color(role))
    }

    fun box(frame: String, widthDp: Float, radiusDp: Float, ground: String? = "file_ground"): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusDp * density
            setColor(if (ground == null) 0 else color(ground))
            setStroke(maxOf(1, dp(widthDp)), color(frame))
        }

    /** An outlined pill, never filled: 3 dp and bold for the [main] one or the one in use, else 1.25 dp. */
    fun frame(pill: TextView, main: Boolean, role: String = "pill_frame") {
        pill.background = SkMenus.pill(context, color(role), if (main) 3f else 1.25f)
        pill.setTypeface(Typeface.DEFAULT, if (main) Typeface.BOLD else Typeface.NORMAL)
    }

    fun pill(label: CharSequence, sizeSp: Float, main: Boolean = false, onClick: () -> Unit): TextView =
        text(label, sizeSp, "pill_text").apply {
            gravity = Gravity.CENTER
            maxLines = 1
            frame(this, main)
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

    fun pillIcon(pill: TextView, @DrawableRes res: Int, role: String) =
        SkLabelIcon.set(pill, AppCompatResources.getDrawable(context, res), color(role))

    /** An icon that is pressed: 44 dp to touch, 24 dp drawn. */
    fun tool(@DrawableRes res: Int, says: String, onClick: (View) -> Unit): ImageView = icon(res, "file_tool").apply {
        val inside = dp(10f)
        setPadding(inside, inside, inside, inside)
        contentDescription = says
        layoutParams = LinearLayout.LayoutParams(dp(44f), dp(44f))
        background = SkMenus.pill(context, 0, 0f)
        setOnClickListener(onClick)
    }

    fun row(vararg views: View): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    fun column(): LinearLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    fun wrap(): LinearLayout.LayoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT)
}
