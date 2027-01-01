package org.linphone.shiroikuma.share

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import org.linphone.R
import org.linphone.shiroikuma.SkColorPickerDialog
import org.linphone.shiroikuma.SkFlash
import org.linphone.shiroikuma.SkMenus
import org.linphone.shiroikuma.SkStyler
import org.linphone.shiroikuma.file.SkFileDraw
import org.linphone.shiroikuma.file.SkFilePick
import org.linphone.shiroikuma.filter.ClippedScroll
import org.linphone.shiroikuma.filter.FlowLayout

/**
 * shiroikuma-rindenwa fork — the editor of a pill of the share dialog, “Edit…” in the menu of a long
 * press. The form is 白い熊's of 2026-12-31 and the same in every sister app (black-yellow-theme skill,
 * “The editor of a share pill”): everything open, nothing behind a further tap. Ported from 書類管理.
 *
 * It opens by itself, on a target that is not saved yet, when a protected destination was chosen:
 * Cancel then keeps nothing of it. Nothing is written before Save.
 */
class SkShareEditor(
    private val activity: Activity,
    private var pill: SkSharePill,
    /** A direct target that is not in the dialog yet. */
    private val isNew: Boolean,
    isProtected: Boolean,
    private val onSaved: () -> Unit
) {
    private val draw = SkFileDraw(activity)
    private val oldKey = pill.key

    private var icon: String? = null
    private var color: Int? = null

    /** The icon of some app, or a picture of 白い熊's own, in the place of [icon] ([SkSharePicture]). */
    private var picture: String? = null
    private var isAppIcon = false

    private val note = draw.text(activity.getString(R.string.sk_share_protected), 14f, "share_caution")
    private val preview = FrameLayout(activity)
    private val sendTo = FrameLayout(activity)
    private val name = EditText(activity)
    private val icons = FlowLayout(activity)
    private val otherIcons = FlowLayout(activity)
    private val colors = draw.row()
    private val frameSwitch = SwitchCompat(activity)
    private val textSwitch = SwitchCompat(activity)
    private val reset: TextView = pill(R.string.sk_share_editor_reset) { reset() }
    private val dialog = Dialog(activity)

    init {
        val edit = if (isNew) null else SkShareLinks.edits(activity)[pill.key]
        icon = edit?.icon
        color = edit?.color
        picture = edit?.picture
        isAppIcon = edit?.isAppIcon ?: false
        frameSwitch.isChecked = edit?.colorsFrame ?: false
        textSwitch.isChecked = edit?.colorsText ?: false

        note.setPadding(draw.dp(12f), draw.dp(8f), draw.dp(12f), draw.dp(8f))
        note.background = draw.box("share_caution", 1.25f, 14f, ground = null)
        draw.pillIcon(note, R.drawable.sk_ic_q_lock, "share_caution")
        note.isVisible = isProtected

        name.apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(draw.color("dialog_text"))
            setHintTextColor(draw.color("sk_a_hint_text"))
            setPadding(draw.dp(12f), draw.dp(9f), draw.dp(12f), draw.dp(9f))

            fun frame(focused: Boolean) {
                background = draw.box("dialog_field_frame", if (focused) 2f else 1.25f, 14f, ground = null)
            }
            frame(false)
            setOnFocusChangeListener { _, focused -> frame(focused) }
            setText(pill.shownName(edit))
            doAfterTextChanged { refresh() }
        }
        icons.setChildSpacing(draw.dp(6f))
        icons.setLineSpacing(draw.dp(6f))
        otherIcons.setChildSpacing(draw.dp(8f))
        otherIcons.setLineSpacing(draw.dp(8f))

        val form = draw.column()
        form.setPadding(draw.dp(20f), draw.dp(4f), draw.dp(20f), draw.dp(8f))
        // The first field is not to open the keyboard by itself.
        form.isFocusableInTouchMode = true
        val wide = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT)
        form.addView(note, wide)
        form.addView(preview, wide)
        if (pill.link != null) {
            form.addView(caption(R.string.sk_share_send_to))
            form.addView(sendTo, wide)
        }
        form.addView(caption(R.string.sk_share_name))
        form.addView(name, wide)
        form.addView(caption(R.string.sk_share_icon))
        form.addView(icons, wide)
        form.addView(otherIcons, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(8f) })
        form.addView(caption(R.string.sk_share_color))
        form.addView(
            ClippedScroll(activity).apply {
                isHorizontalScrollBarEnabled = false
                addView(colors)
            },
            wide
        )
        form.addView(switchRow(frameSwitch, R.string.sk_share_color_frame), wide)
        form.addView(switchRow(textSwitch, R.string.sk_share_color_text), wide)

        val box = SkShareBox(activity, R.string.sk_share_editor_title, R.drawable.pencil_simple, isFilling = false)
        // What does not fit scrolls, the foot stays.
        box.addView(ScrollView(activity).apply { addView(form) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        box.addView(Foot(), wide)

        drawSendTo()
        drawIcons()
        drawColors()
        refresh()

        box.showIn(dialog)
    }

    // ---------------------------------------------------------------- parts

    private fun caption(label: Int): TextView = draw.text(activity.getString(label), 13f, "dialog_caption").apply {
        setPadding(0, draw.dp(12f), 0, draw.dp(4f))
    }

    private fun pill(label: Int, main: Boolean = false, onClick: () -> Unit): TextView =
        draw.pill(activity.getString(label), 14f, main, onClick).apply {
            setPadding(draw.dp(18f), draw.dp(8f), draw.dp(18f), draw.dp(8f))
        }

    private fun switchRow(switch: SwitchCompat, label: Int): View {
        SkStyler.styleSwitch(switch)
        switch.minHeight = 0
        switch.minimumHeight = 0
        // The whole row is what is touched.
        switch.isClickable = false
        switch.contentDescription = activity.getString(label)
        switch.setOnCheckedChangeListener { _, _ -> refresh() }
        val row = draw.row(switch)
        row.setPadding(0, draw.dp(4f), 0, draw.dp(4f))
        row.addView(draw.text(activity.getString(label), 16f, "dialog_text"), draw.wrap().apply { marginStart = draw.dp(12f) })
        row.setOnClickListener { if (switch.isEnabled) switch.toggle() }
        return row
    }

    private fun drawSendTo() {
        val link = pill.link ?: return
        val row = draw.row()
        row.setPaddingRelative(draw.dp(12f), draw.dp(7f), draw.dp(14f), draw.dp(7f))
        row.background = SkMenus.pill(activity, draw.color("pill_frame"), 1.25f)
        val app = ImageView(activity)
        app.setImageDrawable(pill.appIcon() ?: SkSharePill.glyph(activity, R.drawable.share_network, null))
        row.addView(app, LinearLayout.LayoutParams(draw.dp(22f), draw.dp(22f)).apply { marginEnd = draw.dp(8f) })
        val label = draw.text(link.name, 15f, "pill_text")
        label.isSingleLine = true
        label.ellipsize = TextUtils.TruncateAt.END
        row.addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(draw.text("›", 16f, "pill_text", bold = true))
        row.setOnClickListener { chooseAgain(link) }
        sendTo.removeAllViews()
        sendTo.addView(row)
    }

    private fun drawIcons() {
        icons.removeAllViews()
        (listOf(null) + SkSharePill.GLYPHS).forEachIndexed { at, glyph ->
            val key = glyph?.first
            val isChosen = picture == null && key == icon
            val tile = ImageView(activity)
            tile.setImageDrawable(
                if (glyph == null) pill.ownIcon(activity) else SkSharePill.glyph(activity, glyph.second, color)
            )
            tile.contentDescription = if (glyph == null) {
                activity.getString(R.string.sk_share_icon_own)
            } else {
                activity.getString(R.string.sk_share_icon_number, at)
            }
            tile.scaleType = ImageView.ScaleType.FIT_CENTER
            val inside = draw.dp(9f)
            tile.setPadding(inside, inside, inside, inside)
            tile.background = draw.box(
                if (isChosen) "dialog_frame" else "share_tile",
                if (isChosen) 3f else 1f,
                10f,
                ground = null
            )
            tile.isSelected = isChosen
            tile.setOnClickListener {
                icon = key
                picture = null
                drawIcons()
                drawColors()
                refresh()
            }
            icons.addView(tile, ViewGroup.LayoutParams(draw.dp(44f), draw.dp(44f)))
        }
        drawOtherIcons()
    }

    private fun drawOtherIcons() {
        otherIcons.removeAllViews()
        otherIcons.addView(
            otherIcon(R.string.sk_share_app_icon, R.drawable.sk_ic_apps, isAppIcon) {
                SkAppIconPicker(activity) { take(SkSharePicture.ofIcon(it), true) }
            }
        )
        otherIcons.addView(otherIcon(R.string.sk_share_picture, R.drawable.sk_ic_q_image, !isAppIcon) { choosePicture() })
    }

    // The one in use wears what was chosen.
    private fun otherIcon(label: Int, glyph: Int, isItsKind: Boolean, onClick: () -> Unit): View {
        val chosen = picture?.takeIf { isItsKind }?.let { SkSharePicture.decode(activity, it) }
        val isUsed = chosen != null
        val row = draw.row()
        row.setPaddingRelative(draw.dp(12f), draw.dp(7f), draw.dp(14f), draw.dp(7f))
        row.background = SkMenus.pill(activity, draw.color("pill_frame"), if (isUsed) 3f else 1.25f)
        val image = ImageView(activity)
        image.setImageDrawable(chosen ?: SkSharePill.glyph(activity, glyph, draw.color("pill_text")))
        row.addView(image, LinearLayout.LayoutParams(draw.dp(22f), draw.dp(22f)).apply { marginEnd = draw.dp(8f) })
        row.addView(draw.text(activity.getString(label), 15f, "pill_text", bold = isUsed))
        row.addView(draw.text("›", 16f, "pill_text", bold = true), draw.wrap().apply { marginStart = draw.dp(4f) })
        row.isSelected = isUsed
        row.setOnClickListener { onClick() }
        return row
    }

    private fun take(chosen: String, isOfApp: Boolean) {
        if (!dialog.isShowing) return
        picture = chosen
        isAppIcon = isOfApp
        icon = null
        drawIcons()
        drawColors()
        refresh()
    }

    private fun choosePicture() {
        val owner = activity as? ComponentActivity ?: return
        var launcher: ActivityResultLauncher<Array<String>>? = null
        launcher = owner.activityResultRegistry.register(
            "sk_share_picture_" + System.nanoTime(),
            SkFilePick.Open(R.string.sk_fd_for_share_icon)
        ) { uri ->
            launcher?.unregister()
            if (uri == null) return@register
            Thread({
                val chosen = SkSharePicture.ofFile(activity, uri)
                activity.runOnUiThread {
                    if (chosen != null) take(chosen, false) else SkFlash.show(activity, R.string.sk_share_picture_unreadable)
                }
            }, "sk-share-picture").start()
        }
        launcher.launch(arrayOf("image/*"))
    }

    private fun disc(fill: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(fill)
        setStroke(maxOf(1, draw.dp(1f)), draw.color("share_tile"))
    }

    // The chosen one has a ring around it with the ground between, so that yellow shows it too.
    private fun swatch(fill: Drawable, isChosen: Boolean): Drawable {
        if (!isChosen) return fill
        val ring = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.TRANSPARENT)
            setStroke(draw.dp(3f), draw.color("dialog_frame"))
        }
        return LayerDrawable(arrayOf(ring, InsetDrawable(fill, draw.dp(5f))))
    }

    private fun drawColors() {
        colors.removeAllViews()
        val side = draw.dp(34f)
        val own = draw.row()
        own.setPaddingRelative(draw.dp(4f), draw.dp(4f), draw.dp(12f), draw.dp(4f))
        own.background = SkMenus.pill(
            activity,
            draw.color(if (color == null) "dialog_frame" else "pill_frame"),
            if (color == null) 3f else 1.25f
        )
        val ownFill = if (icon == null || picture != null) {
            // Several, for an icon that has its own.
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                listOf("section_flash", "section_reach", "section_words", "section_frame").map { draw.color(it) }.toIntArray()
            ).apply {
                shape = GradientDrawable.OVAL
                setStroke(maxOf(1, draw.dp(1f)), draw.color("share_tile"))
            }
        } else {
            disc(SkSharePill.glyphColor(activity))
        }
        own.addView(
            View(activity).apply { background = ownFill },
            LinearLayout.LayoutParams(side, side).apply { marginEnd = draw.dp(6f) }
        )
        own.addView(draw.text(activity.getString(R.string.sk_share_own_colors), 14f, "dialog_text", bold = color == null))
        own.setOnClickListener { pick(null) }
        colors.addView(own, draw.wrap().apply { marginEnd = draw.dp(8f) })

        for (each in SkSharePill.COLORS) {
            val view = View(activity)
            view.background = swatch(disc(each), color == each)
            view.contentDescription = String.format("#%06X", each and 0xFFFFFF)
            view.setOnClickListener { pick(each) }
            colors.addView(view, LinearLayout.LayoutParams(side, side).apply { marginEnd = draw.dp(6f) })
        }

        // Last: any other colour. It shows the one in use when that is none of the swatches.
        val other = color?.takeIf { it !in SkSharePill.COLORS }
        val more = draw.text("…", 16f, "dialog_text")
        more.gravity = Gravity.CENTER
        more.background = swatch(disc(other ?: Color.TRANSPARENT), other != null)
        more.contentDescription = activity.getString(R.string.sk_share_color_other)
        more.setOnClickListener {
            SkColorPickerDialog(
                activity,
                color ?: SkSharePill.glyphColor(activity),
                showDefault = false,
                previewOf = { pillView(edit(it)) }
            ) { isPicked, picked ->
                if (isPicked) pick(picked)
            }
        }
        colors.addView(more, LinearLayout.LayoutParams(side, side))
    }

    private fun pick(value: Int?) {
        color = value
        drawColors()
        drawIcons()
        refresh()
    }

    // ---------------------------------------------------------------- what is set

    /** What differs from the pill as it is by itself; null for nothing. */
    private fun edit(color: Int? = this.color): SkShareLinks.Edit? = SkShareLinks.Edit(
        name.text.toString().trim().takeIf { it.isNotEmpty() && it != pill.name },
        icon,
        color,
        color != null && frameSwitch.isChecked,
        color != null && textSwitch.isChecked,
        picture,
        picture != null && isAppIcon
    ).takeIf { it.isChanged }

    private fun refresh() {
        val edit = edit()
        name.hint = pill.name
        reset.isVisible = edit != null
        // With “Own colours” the two switches have nothing to do.
        for (switch in listOf(frameSwitch, textSwitch)) {
            switch.isEnabled = color != null
            (switch.parent as? View)?.alpha = if (color != null) 1f else 0.38f
        }
        preview.removeAllViews()
        preview.addView(pillView(edit), FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = draw.dp(8f) })
    }

    /** The pill as it looks with [edit]; the colour picker shows it in every colour tried. */
    private fun pillView(edit: SkShareLinks.Edit?): View {
        val row = draw.row()
        row.setPadding(draw.dp(12f), draw.dp(7f), draw.dp(14f), draw.dp(7f))
        row.background = SkMenus.pill(activity, pill.frameColor(activity, edit), 3f)
        val image = ImageView(activity)
        image.setImageDrawable(pill.icon(activity, edit))
        row.addView(image, LinearLayout.LayoutParams(draw.dp(28f), draw.dp(28f)).apply { marginEnd = draw.dp(10f) })
        val label = draw.text(pill.shownName(edit), 16f, "menu_label")
        label.setTypeface(label.typeface, Typeface.BOLD)
        label.setTextColor(pill.textColor(activity, edit))
        label.isSingleLine = true
        label.ellipsize = TextUtils.TruncateAt.END
        row.addView(label)
        return row
    }

    private fun reset() {
        icon = null
        picture = null
        color = null
        frameSwitch.isChecked = false
        textSwitch.isChecked = false
        name.setText(pill.name)
        name.setSelection(name.length())
        drawIcons()
        drawColors()
        refresh()
    }

    private fun chooseAgain(link: SkShareLinks.Link) {
        SkShareLinks.pick(activity, link.app, link.destination) { picked ->
            if (!dialog.isShowing) return@pick
            val chosen = picked.link
            if (chosen.key != oldKey && SkShareLinks.all(activity).any { it.key == chosen.key }) {
                SkFlash.show(activity, R.string.sk_share_link_exists)
                return@pick
            }
            // A name of one's own stays, the name of the old destination does not.
            val hadOwnName = edit()?.name != null
            pill = SkSharePill(chosen.key, chosen.name, pill.appIcon, chosen)
            if (!hadOwnName) name.setText(chosen.name)
            note.isVisible = picked.isProtected
            drawSendTo()
            drawIcons()
            refresh()
        }
    }

    private fun save() {
        val link = pill.link
        if (link == null) {
            SkShareLinks.setEdit(activity, pill.key, edit())
        } else if (!SkShareLinks.save(activity, if (isNew) null else oldKey, link, edit())) {
            SkFlash.show(activity, R.string.sk_share_link_exists)
            return
        }
        dialog.dismiss()
        onSaved()
    }

    /** Reset at the left, the others at the right; Reset on a line of its own when too narrow. */
    @SuppressLint("ViewConstructor")
    private inner class Foot : ViewGroup(activity) {
        private val cancel: TextView = pill(R.string.sk_cancel) { dialog.dismiss() }
        private val save: TextView =
            pill(if (isNew) R.string.sk_share_editor_add else R.string.sk_share_editor_save, main = true) { save() }
        private val gap = draw.dp(8f)
        private var isStacked = false

        init {
            setPadding(draw.dp(20f), draw.dp(8f), draw.dp(20f), draw.dp(16f))
            addView(reset)
            addView(cancel)
            addView(save)
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val width = MeasureSpec.getSize(widthMeasureSpec)
            val inner = maxOf(0, width - paddingLeft - paddingRight)
            val most = MeasureSpec.makeMeasureSpec(inner, MeasureSpec.AT_MOST)
            for (each in listOf(reset, cancel, save)) {
                each.measure(most, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            }
            val right = cancel.measuredWidth + gap + save.measuredWidth
            isStacked = reset.isVisible && reset.measuredWidth + gap + right > inner
            val above = if (isStacked) reset.measuredHeight + gap else 0
            val line = maxOf(cancel.measuredHeight, save.measuredHeight)
            setMeasuredDimension(width, paddingTop + above + line + paddingBottom)
        }

        override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
            fun place(view: View, x: Int, y: Int) {
                val left = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - x - view.measuredWidth else x
                view.layout(left, y, left + view.measuredWidth, y + view.measuredHeight)
            }
            val y = paddingTop + if (isStacked) reset.measuredHeight + gap else 0
            if (reset.isVisible) place(reset, paddingLeft, paddingTop)
            val saveX = width - paddingRight - save.measuredWidth
            place(save, saveX, y)
            place(cancel, saveX - gap - cancel.measuredWidth, y)
        }
    }
}
