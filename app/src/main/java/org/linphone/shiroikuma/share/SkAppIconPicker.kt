package org.linphone.shiroikuma.share

import android.app.Activity
import android.app.Dialog
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextUtils
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.text.Collator
import java.util.concurrent.Executors
import org.linphone.R
import org.linphone.shiroikuma.SkFilterHelpDialog
import org.linphone.shiroikuma.SkMenus
import org.linphone.shiroikuma.SkTheme
import org.linphone.shiroikuma.file.SkFileDraw
import org.linphone.shiroikuma.file.SkTags
import org.linphone.shiroikuma.filter.FilterStyle
import org.linphone.shiroikuma.filter.GlowFrame

/**
 * shiroikuma-rindenwa fork — the list of the installed apps, for choosing the icon of one: by name, with
 * the search field (every word in the name or the app ID; found / all; ✕) and 族, which leaves the sister
 * apps only. The names are read in the background, and so is each icon, when its row comes into view.
 * After 書類管理's `SkAppPicker`.
 */
internal class SkAppIconPicker(private val activity: Activity, private val onPicked: (Drawable) -> Unit) {
    private class App(val info: ApplicationInfo, val name: String, val isSister: Boolean) {
        val words = SkTags.fold("$name\n${info.packageName}")

        @Volatile
        var icon: Drawable? = null
    }

    private val draw = SkFileDraw(activity)
    private val packages = activity.packageManager
    private val reader = Executors.newSingleThreadExecutor()

    private var apps: List<App>? = null
    private var shown: List<App> = emptyList()
    private var isSisterOnly = false

    private val field = EditText(activity)
    private val count = draw.text("", 14f, "filter_count_total")
    private val clear = draw.icon(R.drawable.x, "file_tool")
    private val sister = draw.text("族", 15f, "filter_base")
    private val adapter = Adapter()
    private val list = RecyclerView(activity)
    private val dialog = Dialog(activity)

    init {
        val box = SkShareBox(activity, R.string.sk_app_picker_title, R.drawable.sk_ic_apps, isFilling = true)
        val body = draw.column()
        body.setPadding(draw.dp(16f), draw.dp(4f), draw.dp(16f), draw.dp(4f))
        buildSister()
        body.addView(buildField(), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val side = draw.dp(34f) + 2 * Math.round(FilterStyle.px(activity, FilterStyle.GLOW))
        body.addView(sister, LinearLayout.LayoutParams(side, side))
        // The same threshold as in the share dialog.
        list.layoutManager = GridLayoutManager(activity, if (activity.resources.configuration.screenWidthDp >= 600) 2 else 1)
        list.adapter = adapter
        body.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        val foot = draw.row()
        foot.gravity = Gravity.END
        foot.setPadding(0, draw.dp(8f), 0, draw.dp(12f))
        foot.addView(
            draw.pill(activity.getString(R.string.sk_cancel), 14f) { dialog.dismiss() }.apply {
                setPadding(draw.dp(18f), draw.dp(8f), draw.dp(18f), draw.dp(8f))
            }
        )
        body.addView(foot, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(body, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        dialog.setOnDismissListener { reader.shutdownNow() }
        refresh()
        box.showIn(dialog)
        load()
    }

    // The look of the UI page's search field, with the count in it.
    private fun buildField(): LinearLayout {
        val row = draw.row()
        row.setPaddingRelative(draw.dp(14f), 0, draw.dp(6f), 0)
        row.background = draw.box("sk_field_border", 1.25f, 100f, ground = null)
        val magnifier = draw.icon(R.drawable.magnifying_glass, "file_tool")
        magnifier.imageTintList = ColorStateList.valueOf(SkTheme.color(activity, SkMenus.slotOf(SkMenus.VIEW)))
        row.addView(magnifier, LinearLayout.LayoutParams(draw.dp(22f), draw.dp(22f)))
        field.apply {
            setHint(R.string.sk_app_picker_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(draw.dp(10f), draw.dp(9f), draw.dp(6f), draw.dp(9f))
            setTextColor(draw.color("dialog_text"))
            setHintTextColor(draw.color("sk_a_hint_text"))
            doAfterTextChanged { refresh() }
        }
        row.addView(field, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        count.maxLines = 1
        row.addView(count)
        val inside = draw.dp(9f)
        clear.setPadding(inside, inside, inside, inside)
        clear.imageTintList = ColorStateList.valueOf(SkTheme.color(activity, SkMenus.slotOf(SkMenus.BLOCK)))
        clear.contentDescription = activity.getString(R.string.sk_ui_search_clear)
        clear.setOnClickListener { field.setText("") }
        row.addView(clear, LinearLayout.LayoutParams(draw.dp(40f), draw.dp(40f)))
        return row
    }

    private fun buildSister() {
        sister.gravity = Gravity.CENTER
        sister.includeFontPadding = false
        sister.contentDescription = activity.getString(R.string.sk_sister_apps)
        sister.setOnClickListener {
            isSisterOnly = !isSisterOnly
            refresh()
        }
        // Held, it says what it does, as every filter.
        sister.setOnLongClickListener {
            SkFilterHelpDialog(activity, activity.getString(R.string.sk_sister_apps), activity.getString(R.string.sk_sister_apps_help))
            true
        }
    }

    private fun load() {
        Thread({
            val collator = Collator.getInstance()
            val read = runCatching { packages.getInstalledApplications(PackageManager.GET_META_DATA) }.getOrDefault(emptyList())
                .map { App(it, it.loadLabel(packages).toString(), isSister(it)) }
                .sortedWith { a, b -> collator.compare(a.name, b.name) }
            activity.runOnUiThread {
                if (dialog.isShowing) {
                    apps = read
                    refresh()
                }
            }
        }, "sk-app-icons").start()
    }

    @Suppress("NotifyDataSetChanged")
    private fun refresh() {
        val words = SkTags.fold(field.text.toString()).split(' ', '\u3000').filter { it.isNotEmpty() }
        val all = apps
        shown = all.orEmpty().filter { app -> (!isSisterOnly || app.isSister) && words.all { it in app.words } }
        adapter.notifyDataSetChanged()
        list.scrollToPosition(0)
        clear.isInvisible = field.text.isEmpty()
        count.isVisible = all != null
        val found = SpannableStringBuilder(shown.size.toString())
        found.setSpan(StyleSpan(Typeface.BOLD), 0, found.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        found.setSpan(ForegroundColorSpan(draw.color("filter_count_found")), 0, found.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        count.text = found.append(" / ").append(all.orEmpty().size.toString())

        // The frame of a chosen filter: thick and glowing; thin when it is off.
        val glow = FilterStyle.px(activity, FilterStyle.GLOW)
        val thick = FilterStyle.px(activity, FilterStyle.FRAME_ON)
        val width = if (isSisterOnly) thick else FilterStyle.px(activity, FilterStyle.FRAME_OFF)
        val ink = draw.color("filter_base")
        sister.setTypeface(Typeface.SANS_SERIF, if (isSisterOnly) Typeface.BOLD else Typeface.NORMAL)
        sister.isSelected = isSisterOnly
        sister.background = GlowFrame(
            ink, width, -1f, glow + (thick - width) / 2f, if (isSisterOnly) glow else 0f, FilterStyle.glowOf(activity, ink), null, false
        )
    }

    private fun pick(app: App) {
        val icon = app.icon ?: app.info.loadIcon(packages)
        dialog.dismiss()
        onPicked(icon)
    }

    private class Holder(row: LinearLayout, val icon: ImageView, val name: TextView) : RecyclerView.ViewHolder(row) {
        @Volatile
        var app: App? = null
    }

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount(): Int = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val row = draw.row()
            row.setPaddingRelative(draw.dp(12f), draw.dp(7f), draw.dp(14f), draw.dp(7f))
            row.background = SkMenus.pill(activity, draw.color("menu_frame"), 1.25f)
            val icon = ImageView(activity)
            row.addView(icon, LinearLayout.LayoutParams(draw.dp(28f), draw.dp(28f)).apply { marginEnd = draw.dp(10f) })
            val name = draw.text("", 16f, "menu_label")
            name.isSingleLine = true
            name.ellipsize = TextUtils.TruncateAt.END
            row.addView(name, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            val gap = draw.dp(3f)
            row.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) }
            return Holder(row, icon, name)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val app = shown[position]
            holder.app = app
            holder.name.text = app.name
            holder.icon.setImageDrawable(app.icon)
            holder.itemView.setOnClickListener { pick(app) }
            if (app.icon != null || reader.isShutdown) return
            reader.execute {
                // Scrolled past in the meantime: not worth reading now.
                if (holder.app !== app) return@execute
                val icon = runCatching { app.info.loadIcon(packages) }.getOrNull() ?: return@execute
                activity.runOnUiThread {
                    app.icon = icon
                    if (holder.app === app) holder.icon.setImageDrawable(icon)
                }
            }
        }
    }

    private companion object {
        /** Our apps by their app ID, and those that declare the contract for their data. */
        fun isSister(info: ApplicationInfo): Boolean =
            info.packageName.startsWith("shiroikuma.") || info.metaData?.containsKey("shiroikuma.automation.contract") == true
    }
}
