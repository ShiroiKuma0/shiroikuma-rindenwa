package org.linphone.shiroikuma

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.widget.AppCompatTextView
import androidx.appcompat.widget.SwitchCompat
import java.text.Collator
import org.linphone.R

/**
 * shiroikuma-rindenwa fork — the countries whose callers ring as usual although nobody here knows
 * them ([SkForeignCalls]). The look of [SkAppPickerDialog]: the chosen countries on top, the rest
 * by name under a divider, each row the flag, the name, the calling code and an outlined switch
 * that stores at once. The order is made when the dialog opens and does not move under the finger.
 */
class SkCountryPickerDialog(
    private val activity: Activity,
    private val onClosed: () -> Unit,
) {
    private class Country(val region: String, val name: String, val code: String)

    private sealed class Row {
        class Heading(val text: String, val divided: Boolean) : Row()

        class Entry(val country: Country) : Row()
    }

    private val density = activity.resources.displayMetrics.density
    private val accent = SkRoles.color(activity, "dialog_frame")
    private val ground = SkRoles.color(activity, "dialog_ground")
    private val ink = SkRoles.color(activity, "dialog_text")
    private val dim = SkRoles.color(activity, "dialog_note")
    private val divider = SkRoles.color(activity, "dialog_divider")

    private val ringing = SkForeignCalls.countries(activity).toMutableSet()
    private val top: List<Country>
    private val others: List<Country>
    private var rows: List<Row> = emptyList()
    private var filter = ""

    init {
        val byName = Collator.getInstance()
        val all = SkCountry.all().filterKeys { it != SkCountry.HOME }
            .map { (region, code) -> Country(region, SkCountry.displayName(region), "+$code") }
            .sortedWith { a, b -> byName.compare(a.name, b.name) }
        top = all.filter { it.region in ringing }
        others = all.filter { it.region !in ringing }
    }

    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()

    fun show() {
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(18f), dp(18f), dp(12f))
            background = GradientDrawable().apply {
                cornerRadius = 16 * density
                setColor(ground)
                setStroke(dp(2f), accent)
            }
        }
        box.addView(
            TextView(activity).apply {
                setText(R.string.sk_ring_countries)
                textSize = 19f
                setTextColor(SkRoles.color(activity, "dialog_title"))
                setTypeface(typeface, Typeface.BOLD)
            },
        )
        box.addView(
            TextView(activity).apply {
                setText(R.string.sk_ring_countries_note)
                textSize = 13f
                setTextColor(dim)
                setPadding(0, dp(6f), 0, dp(8f))
            },
        )

        val adapter = Adapter()
        val field = EditText(activity).apply {
            setHint(R.string.sk_ring_countries_filter)
            textSize = 15f
            setTextColor(ink)
            setHintTextColor(dim)
            setSingleLine()
            background = GradientDrawable().apply {
                cornerRadius = 50 * density
                setColor(Color.TRANSPARENT)
                setStroke(dp(1.25f), SkRoles.color(activity, "dialog_field_frame"))
            }
            setPadding(dp(16f), dp(8f), dp(16f), dp(8f))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit

                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit

                override fun afterTextChanged(s: Editable?) {
                    filter = s?.toString().orEmpty().trim()
                    rebuild()
                    adapter.notifyDataSetChanged()
                }
            })
        }
        box.addView(field)

        val list = ListView(activity).apply {
            this.adapter = adapter
            this.divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            isVerticalScrollBarEnabled = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                (activity.resources.displayMetrics.heightPixels * LIST_HEIGHT_SHARE).toInt(),
            ).apply { topMargin = dp(8f) }
        }
        box.addView(list)

        lateinit var dialog: AlertDialog
        val bar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        bar.addView(
            AppCompatTextView(activity).apply {
                setText(R.string.sk_done)
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(SkRoles.color(activity, "dialog_button_text"))
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                background = SkMenus.pill(activity, SkRoles.color(activity, "dialog_button_frame"), MAIN_FRAME_DP)
                setPadding(dp(18f), dp(8f), dp(18f), dp(8f))
                setOnClickListener { dialog.dismiss() }
            },
        )
        box.addView(bar)

        dialog = AlertDialog.Builder(activity).setView(box).create()
        dialog.setOnDismissListener { onClosed() }
        dialog.show()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        rebuild()
        adapter.notifyDataSetChanged()
    }

    private fun rebuild() {
        fun matches(country: Country) = filter.isEmpty() ||
            country.name.contains(filter, ignoreCase = true) ||
            country.region.equals(filter, ignoreCase = true) ||
            country.code.contains(filter)

        val list = ArrayList<Row>()
        val first = top.filter(::matches)
        if (first.isNotEmpty()) {
            list += Row.Heading(activity.getString(R.string.sk_ring_countries_chosen), false)
            first.mapTo(list) { Row.Entry(it) }
        }
        val rest = others.filter(::matches)
        if (rest.isNotEmpty()) {
            list += Row.Heading(activity.getString(R.string.sk_ring_countries_others), first.isNotEmpty())
            rest.mapTo(list) { Row.Entry(it) }
        }
        rows = list
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount(): Int = rows.size

        override fun getItem(position: Int): Any = rows[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getViewTypeCount(): Int = 2

        override fun getItemViewType(position: Int): Int = if (rows[position] is Row.Heading) 0 else 1

        override fun isEnabled(position: Int): Boolean = rows[position] is Row.Entry

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
            when (val row = rows[position]) {
                is Row.Heading -> heading(row, convertView)
                is Row.Entry -> entry(row.country, convertView)
            }

        /** A group's name; from the second group on, the clear line that sets it apart above. */
        private fun heading(row: Row.Heading, convertView: View?): View {
            val view = (convertView as? LinearLayout) ?: LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                addView(
                    View(activity).apply { setBackgroundColor(divider) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1f)).apply {
                        topMargin = dp(6f)
                        bottomMargin = dp(4f)
                    },
                )
                addView(
                    TextView(activity).apply {
                        textSize = 13f
                        setTextColor(SkRoles.color(activity, "dialog_heading"))
                        setTypeface(typeface, Typeface.BOLD)
                        setPadding(0, dp(4f), 0, dp(2f))
                    },
                )
            }
            view.getChildAt(0).visibility = if (row.divided) View.VISIBLE else View.GONE
            (view.getChildAt(1) as TextView).text = row.text
            return view
        }

        private fun entry(country: Country, convertView: View?): View {
            val view = (convertView as? LinearLayout) ?: LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                minimumHeight = dp(ROW_HEIGHT_DP)
                addView(
                    ImageView(activity),
                    LinearLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP)).apply { marginEnd = dp(12f) },
                )
                addView(
                    LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        addView(
                            TextView(activity).apply {
                                textSize = 16f
                                setTextColor(ink)
                                setSingleLine()
                            },
                        )
                        addView(
                            TextView(activity).apply {
                                textSize = 12f
                                setTextColor(dim)
                                setSingleLine()
                            },
                        )
                    },
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
                addView(
                    SwitchCompat(activity).apply {
                        SkStyler.styleSwitch(this)
                        minHeight = 0
                        minimumHeight = 0
                        isClickable = false
                        isFocusable = false
                    },
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply { marginStart = dp(8f) },
                )
            }
            val icon = view.getChildAt(0) as ImageView
            val labels = view.getChildAt(1) as LinearLayout
            val toggle = view.getChildAt(2) as SwitchCompat

            icon.setImageResource(SkFlags.of(country.region))
            (labels.getChildAt(0) as TextView).text = country.name
            (labels.getChildAt(1) as TextView).text = country.code
            toggle.setOnCheckedChangeListener(null)
            toggle.isChecked = country.region in ringing
            toggle.jumpDrawablesToCurrentState()
            view.setOnClickListener {
                val on = country.region !in ringing
                if (on) ringing += country.region else ringing -= country.region
                SkForeignCalls.setRings(activity, country.region, on)
                toggle.isChecked = on
            }
            return view
        }
    }

    companion object {
        private const val LIST_HEIGHT_SHARE = 0.5f
        private const val MAIN_FRAME_DP = 3f
        private const val ROW_HEIGHT_DP = 36f
        private const val ICON_DP = 30f

        /** The chosen countries, for the status line of the row that opens this. */
        fun describe(context: Context): String =
            SkForeignCalls.countries(context).map(SkCountry::displayName).sorted().joinToString(", ")
    }
}
