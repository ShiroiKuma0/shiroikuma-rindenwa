package org.linphone.shiroikuma

import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatTextView
import org.linphone.R
import androidx.core.widget.doAfterTextChanged
import org.linphone.databinding.DialogSkColorPickerBinding
import org.linphone.shiroikuma.share.SkSharePill

/**
 * shiroikuma-rindenwa fork — the house color picker: four RGBA sliders with a live preview, and
 * one-click boxes prefilled with the prior-selected colors above.
 *
 * [callback] receives (wasPositive, color). When [showDefault] is true a neutral "Default" pill is
 * shown; it reports wasPositive=false so the caller resets the slot to its inherited value.
 *
 * The surface is hand-drawn (black box, yellow border, pill buttons) for the same reason the
 * Export/Import panel is: Material tints its own dialog surface and button backgrounds, which
 * destroys the black-yellow look.
 */
class SkColorPickerDialog(
    private val activity: Activity,
    initialColor: Int,
    private val showDefault: Boolean = true,
    /**
     * What is coloured, drawn in a colour: it stands above the scrolling part and follows every
     * movement, and the colour is a whole one, without the slider for the transparency.
     */
    private val previewOf: ((color: Int) -> View)? = null,
    private val callback: (wasPositive: Boolean, color: Int) -> Unit,
) {
    private val density = activity.resources.displayMetrics.density
    private val accent = SkRoles.color(activity, "dialog_frame")
    private val background = SkRoles.color(activity, "dialog_ground")
    private val textColor = SkRoles.color(activity, "dialog_text")

    private val binding = DialogSkColorPickerBinding.inflate(LayoutInflater.from(activity))
    private var red = Color.red(initialColor)
    private var green = Color.green(initialColor)
    private var blue = Color.blue(initialColor)
    private var alpha = if (previewOf == null) Color.alpha(initialColor) else 255
    private val preview = FrameLayout(activity)

    // While one control is followed, the others do not answer.
    private var isFollowing = false

    init {
        tintChrome()
        setSwatch(binding.skPickerOldColor, initialColor)
        setupSlider(binding.skSliderR, binding.skSliderRValue, red) { red = it }
        setupSlider(binding.skSliderG, binding.skSliderGValue, green) { green = it }
        setupSlider(binding.skSliderB, binding.skSliderBValue, blue) { blue = it }
        setupSlider(binding.skSliderA, binding.skSliderAValue, alpha) { alpha = it }
        setupRecentColors()
        setupHex()
        updatePreview()
        if (previewOf != null) binding.skSliderARow.visibility = View.GONE

        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(14), dp(4), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = 16 * density
                setColor(this@SkColorPickerDialog.background)
                setStroke(dp(2), accent)
            }
            // The hex field is not to open the keyboard by itself.
            isFocusableInTouchMode = true
            if (previewOf != null) {
                preview.setPadding(dp(20), dp(4), dp(20), 0)
                addView(preview)
            }
            // The preview and the buttons stay in sight when the controls scroll.
            addView(binding.root, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        val dialog = AlertDialog.Builder(activity).setView(box).create()

        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(16), dp(10), dp(16), 0)
        }
        bar.addView(pill(activity.getString(R.string.sk_cancel)) { dialog.dismiss() })
        if (showDefault) {
            bar.addView(
                pill(activity.getString(R.string.sk_default)) {
                    dialog.dismiss()
                    callback(false, 0)
                },
            )
        }
        bar.addView(
            pill(activity.getString(R.string.sk_ok), main = true) {
                val picked = currentColor()
                SkTheme.addRecentColor(activity, picked)
                dialog.dismiss()
                callback(true, picked)
            },
        )
        box.addView(bar)

        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
    }

    private fun dp(value: Int): Int = (value * density).toInt()

    private fun tintChrome() {
        listOf(
            binding.skSliderRLabel, binding.skSliderGLabel,
            binding.skSliderBLabel, binding.skSliderALabel,
        ).forEach { it.setTextColor(SkRoles.color(activity, "dialog_heading")) }
        listOf(
            binding.skSliderRValue, binding.skSliderGValue,
            binding.skSliderBValue, binding.skSliderAValue,
        ).forEach { it.setTextColor(textColor) }
        binding.skPickerArrow.setTextColor(textColor)
        binding.skPickerHex.setTextColor(SkRoles.color(activity, "dialog_text"))
        listOf(binding.skSliderR, binding.skSliderG, binding.skSliderB, binding.skSliderA)
            .forEach {
                it.progressTintList = android.content.res.ColorStateList.valueOf(SkRoles.color(activity, "dialog_slider"))
                it.thumbTintList = android.content.res.ColorStateList.valueOf(SkRoles.color(activity, "dialog_slider"))
            }
    }

    private fun currentColor(): Int = Color.argb(alpha, red, green, blue)

    private fun setupSlider(
        seekBar: SeekBar,
        valueView: TextView,
        initial: Int,
        onChange: (Int) -> Unit,
    ) {
        seekBar.max = 255
        seekBar.progress = initial
        valueView.text = initial.toString()
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar?, progress: Int, fromUser: Boolean) {
                valueView.text = progress.toString()
                if (isFollowing) return
                onChange(progress)
                updatePreview()
            }

            override fun onStartTrackingTouch(bar: SeekBar?) {}

            override fun onStopTrackingTouch(bar: SeekBar?) {}
        })
    }

    /** The one-click boxes above the sliders, prefilled with the prior-selected colors. */
    private fun setupRecentColors() {
        val recents = if (previewOf == null) SkTheme.recentColors(activity) else SkSharePill.COLORS
        if (recents.isEmpty()) {
            binding.skRecentColors.visibility = View.GONE
            return
        }
        val size = dp(34)
        val margin = dp(6)
        recents.take(SkTheme.RECENT_COLORS_MAX).forEach { recent ->
            val box = ImageView(activity)
            val params = LinearLayout.LayoutParams(size, size)
            params.marginEnd = margin
            box.layoutParams = params
            box.background = swatchDrawable(recent)
            box.setOnClickListener { applyColor(recent) }
            binding.skRecentColors.addView(box)
        }
    }

    /** The code of the colour can be typed; half a code is no colour yet, and the last whole one stays. */
    private fun setupHex() {
        binding.skPickerHex.background = GradientDrawable().apply {
            cornerRadius = 10 * density
            setStroke(maxOf(1, (1.25f * density).toInt()), SkRoles.color(activity, "dialog_field_frame"))
        }
        binding.skPickerHex.doAfterTextChanged { typed ->
            if (isFollowing) return@doAfterTextChanged
            val code = typed.toString().trim().removePrefix("#")
            if (code.length != 6 && code.length != 8) return@doAfterTextChanged
            val value = code.toLongOrNull(16)?.toInt() ?: return@doAfterTextChanged
            applyColor(if (code.length == 6 || previewOf != null) value or 0xFF000000.toInt() else value, isTyped = true)
        }
    }

    private fun applyColor(color: Int, isTyped: Boolean = false) {
        red = Color.red(color)
        green = Color.green(color)
        blue = Color.blue(color)
        alpha = if (previewOf == null) Color.alpha(color) else 255
        isFollowing = true
        binding.skSliderR.progress = red
        binding.skSliderG.progress = green
        binding.skSliderB.progress = blue
        binding.skSliderA.progress = alpha
        isFollowing = false
        updatePreview(isTyped)
    }

    private fun updatePreview(isTyped: Boolean = false) {
        setSwatch(binding.skPickerNewColor, currentColor())
        // Not under the hand that is typing.
        if (!isTyped) {
            isFollowing = true
            val code = SkTheme.hexString(currentColor())
            binding.skPickerHex.setText(if (previewOf == null) code else "#" + code.takeLast(6))
            isFollowing = false
        }
        if (previewOf != null) {
            preview.removeAllViews()
            preview.addView(previewOf.invoke(currentColor()), FrameLayout.LayoutParams(WRAP, WRAP))
        }
    }

    private fun setSwatch(view: View, color: Int) {
        view.background = swatchDrawable(color)
    }

    private fun swatchDrawable(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.RECTANGLE
        cornerRadius = 6 * density
        setColor(color)
        setStroke((1.5f * density).toInt(), accent)
    }

    /** Never filled; the [main] one is 3 dp and bold, the others 1.25 dp. */
    private fun pill(label: String, main: Boolean = false, onClick: () -> Unit): TextView =
        AppCompatTextView(activity).apply {
            text = label
            textSize = 14f
            if (main) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(SkRoles.color(activity, "dialog_button_text"))
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = SkMenus.pill(activity, SkRoles.color(activity, "dialog_button_frame"), if (main) 3f else 1.25f)
            setPadding(dp(18), dp(8), dp(18), dp(8))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(8) }
            setOnClickListener { onClick() }
        }

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
    }
}
