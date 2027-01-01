package org.linphone.shiroikuma.file

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.LinearLayout
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.linphone.R
import org.linphone.shiroikuma.SkMenus

/**
 * shiroikuma-rindenwa fork — a menu of the file dialog. It is drawn **inside the panel**, not as a
 * popup, so that it stays within it in every size; [SkFileDialogActivity] places it.
 */
@SuppressLint("ViewConstructor")
internal class SkFileMenu(private val draw: SkFileDraw, private val onDone: () -> Unit) : LinearLayout(draw.context) {
    init {
        orientation = VERTICAL
        setPadding(draw.dp(10f), draw.dp(2f), draw.dp(10f), draw.dp(10f))
    }

    fun addWord(@StringRes word: Int) {
        val text = draw.text(context.getString(word), 13f, "file_info")
        text.setPadding(draw.dp(6f), 0, 0, 0)
        addView(text, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(8f) })
    }

    /** The row in use has the thick frame, bold words and a tick. */
    fun addRow(@DrawableRes icon: Int, role: String, name: String, below: String? = null, chosen: Boolean = false, onTap: () -> Unit) {
        val row = draw.row().apply {
            minimumHeight = draw.dp(42f)
            setPadding(draw.dp(14f), draw.dp(6f), draw.dp(14f), draw.dp(6f))
            background = SkMenus.pill(context, draw.color("menu_frame"), if (chosen) 3f else 1.25f)
            isSelected = chosen
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener {
                onDone()
                onTap()
            }
        }
        row.addView(draw.icon(icon, role), LayoutParams(draw.dp(22f), draw.dp(22f)))
        val texts = draw.column()
        texts.addView(
            draw.text(name, 16f, "menu_label").apply {
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.MIDDLE
                setTypeface(null, if (chosen) Typeface.BOLD else Typeface.NORMAL)
            }
        )
        below?.let {
            texts.addView(
                draw.text(it, 12f, "file_info").apply {
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.START
                }
            )
        }
        row.addView(texts, LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = draw.dp(12f) })
        if (chosen) {
            row.addView(
                draw.icon(R.drawable.check, "menu_caret"),
                LayoutParams(draw.dp(20f), draw.dp(20f)).apply { marginStart = draw.dp(8f) }
            )
        }
        addView(row, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(8f) })
    }
}

/**
 * The pills at the foot of the dialog, in one line at the right. Where they are too wide for one — “Use
 * this directory” in Japanese on the folded screen — they stand under each other, the main one last.
 */
@SuppressLint("ViewConstructor")
internal class SkFilePillRow(private val draw: SkFileDraw) : LinearLayout(draw.context) {
    init {
        gravity = Gravity.END
        isBaselineAligned = false
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val gap = draw.dp(12f)
        var needed = gap * (childCount - 1)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            child.measure(MeasureSpec.UNSPECIFIED, MeasureSpec.UNSPECIFIED)
            needed += child.measuredWidth
        }
        val stacked = needed > MeasureSpec.getSize(widthMeasureSpec)
        val wanted = if (stacked) VERTICAL else HORIZONTAL
        if (orientation != wanted) orientation = wanted
        for (i in 0 until childCount) {
            (getChildAt(i).layoutParams as LayoutParams).apply {
                marginStart = if (stacked || i == 0) 0 else gap
                topMargin = if (stacked && i > 0) draw.dp(8f) else 0
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}
