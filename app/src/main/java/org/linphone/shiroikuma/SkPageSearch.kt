package org.linphone.shiroikuma

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.drawable.ColorDrawable
import android.text.InputType
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import androidx.core.widget.doAfterTextChanged
import java.text.Normalizer
import java.util.Locale
import org.linphone.R
import org.linphone.shiroikuma.file.SkFileDraw

/** A text of the page that can be read in any language of the app. */
fun interface SkText {
    fun read(context: Context): String

    companion object {
        fun of(res: Int): SkText = SkText { it.getString(res) }
    }
}

/**
 * An item of the 臨電話 UI page. [number] is its place among the rows of its section, 0 for the
 * section's heading; [group] the sub-heading it stands under; [more] what else leads to it — its
 * description, the names of its options.
 */
class SkPageItem(
    val section: String,
    val sectionTitle: Int,
    val sectionIcon: Int,
    val sectionTone: String,
    val number: Int,
    val label: SkText,
    val group: SkText?,
    val more: MutableList<SkText>,
)

/**
 * shiroikuma-rindenwa fork — the search of the 臨電話 UI page: a field above the chip index that finds
 * any item of the page, in every language the app offers at once (black-yellow-theme skill, “Search”).
 * Ported from 書類管理's `SkPageSearch`.
 *
 * **The index cannot be forgotten**: it is not written beside the page but taken from it. Every row
 * builder of [SkUiActivity] first names its row; all sections, the folded ones too, are run once with
 * nothing drawn, and what they name is the index.
 */
class SkPageSearch(private val activity: Activity, private val onJump: (section: String, number: Int) -> Unit) {
    private class Words(val raw: String) {
        val folded = fold(raw)
    }

    private class Entry(val item: SkPageItem, val label: List<Words>, val all: List<Words>)

    private class Hit(val item: SkPageItem, val rank: Int, val note: String?)

    private var draw = SkFileDraw(activity)
    private var signature: List<String> = emptyList()
    private var entries: List<Entry> = emptyList()

    /** Labels that occur more than once in their section: such a hit names its sub-heading too. */
    private var repeated: Set<Pair<String, String>> = emptySet()

    private val magnifier = ImageView(activity)
    private val field = EditText(activity)
    private val clear = ImageView(activity)
    private val box = draw.row()
    private val list = draw.column()

    /** The field with the hits under it; the page puts it back at every rebuild. */
    val view: LinearLayout = draw.column()

    init {
        box.setPaddingRelative(draw.dp(14f), 0, draw.dp(6f), 0)
        magnifier.setImageResource(R.drawable.magnifying_glass)
        box.addView(magnifier, LinearLayout.LayoutParams(draw.dp(22f), draw.dp(22f)))
        field.apply {
            setHint(R.string.sk_ui_search_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            background = null
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            // No full-screen editor when the phone lies on its side.
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setPadding(draw.dp(10f), draw.dp(9f), draw.dp(6f), draw.dp(9f))
            doAfterTextChanged { showHits() }
            // The text stays after a jump; touching the field brings the hits back.
            setOnClickListener { showHits() }
            setOnFocusChangeListener { _, focused -> if (focused) showHits() }
            setOnEditorActionListener { _, _, _ ->
                hideKeyboard()
                true
            }
        }
        box.addView(field, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        clear.apply {
            setImageResource(R.drawable.x)
            contentDescription = activity.getString(R.string.sk_ui_search_clear)
            val inside = draw.dp(9f)
            setPadding(inside, inside, inside, inside)
            isVisible = false
            setOnClickListener { field.setText("") }
        }
        box.addView(clear, LinearLayout.LayoutParams(draw.dp(40f), draw.dp(40f)))
        view.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        list.isVisible = false
        view.addView(list, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(4f) })
        applyColors()
    }

    /** The field in the roles of a text field, as they are now. */
    fun applyColors() {
        box.background = draw.box("sk_field_border", 1.25f, 100f, ground = null)
        magnifier.imageTintList = ColorStateList.valueOf(SkTheme.color(activity, SkMenus.slotOf(SkMenus.VIEW)))
        clear.imageTintList = ColorStateList.valueOf(SkTheme.color(activity, SkMenus.slotOf(SkMenus.BLOCK)))
        field.setTextColor(draw.color("page_label"))
        field.setHintTextColor(draw.color("page_note"))
    }

    /**
     * The items of the page as it is now. Their words in every language are read in the background, and
     * only again when an item has changed.
     */
    fun setItems(items: List<SkPageItem>) {
        val labels = items.map { it.section to it.label.read(activity) }
        val newSignature = items.mapIndexed { i, item -> "${item.section}#${item.number} ${labels[i].second}" }
        if (newSignature == signature) return
        signature = newSignature
        repeated = labels.groupingBy { it }.eachCount().filterValues { it > 1 }.keys
        val app = activity.applicationContext
        Thread({
            val contexts = SkLanguage.shippedTags(app).map { tag ->
                val config = Configuration(app.resources.configuration)
                config.setLocale(Locale.forLanguageTag(tag))
                app.createConfigurationContext(config)
            }

            fun words(texts: List<SkText>): List<Words> =
                texts.flatMap { text -> contexts.map { text.read(it) } }.filter { it.isNotBlank() }.distinct().map { Words(it) }
            val read = items.map { item ->
                val label = words(listOf(item.label))
                Entry(item, label, label + words(listOfNotNull(item.group) + item.more))
            }
            activity.runOnUiThread {
                if (signature === newSignature && !activity.isDestroyed) {
                    entries = read
                    if (list.isVisible) showHits()
                }
            }
        }, "sk-page-search").start()
    }

    // Every word typed must stand somewhere in the item. Headings first, then items found by their
    // label, then the rest, each in the order of the page.
    private fun search(query: String): List<Hit> {
        val words = fold(query).split(WHITESPACE).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()

        fun List<Words>.have(word: String) = any { word in it.folded }
        return entries.mapNotNull { entry ->
            if (!words.all { entry.all.have(it) }) return@mapNotNull null
            val rank = when {
                !words.all { entry.label.have(it) } -> 2
                entry.item.number == 0 -> 0
                else -> 1
            }
            // Where the words cannot be seen in the hit itself, say where they were found.
            val shown = fold(titleOf(entry.item))
            val note = if (words.all { it in shown }) {
                null
            } else {
                entry.all.maxByOrNull { text -> words.count { it in text.folded && it !in shown } }?.raw
            }
            Hit(entry.item, rank, note)
        }.sortedBy { it.rank }
    }

    private fun titleOf(item: SkPageItem): String {
        val section = activity.getString(item.sectionTitle)
        if (item.number == 0) return section
        val label = item.label.read(activity)
        val group = item.group?.takeIf { (item.section to label) in repeated }?.read(activity)
        return listOfNotNull(section, group, label).joinToString(" › ")
    }

    private fun showHits() {
        val query = field.text.toString()
        clear.isVisible = query.isNotEmpty()
        list.removeAllViews()
        list.isVisible = query.isNotBlank()
        if (query.isBlank()) return
        val hits = search(query)
        if (hits.isEmpty()) list.addView(note(activity.getString(R.string.sk_ui_search_none)))
        for (hit in hits.take(MAX_HITS)) addHit(hit)
        val rest = hits.size - MAX_HITS
        if (rest > 0) list.addView(note(activity.getString(R.string.sk_ui_search_more, rest)))
    }

    private fun addHit(hit: Hit) {
        val row = draw.row()
        row.background = SkMenus.pill(activity, draw.color("pill_frame"), 1.25f)
        row.setPaddingRelative(draw.dp(14f), draw.dp(8f), draw.dp(12f), draw.dp(8f))
        val label = draw.text(titleOf(hit.item), 15f, "pill_text", bold = hit.rank == 0)
        draw.pillIcon(label, hit.item.sectionIcon, hit.item.sectionTone)
        row.addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        row.addView(draw.text("›", 16f, "pill_text", bold = true))
        row.setOnClickListener { jump(hit.item) }
        list.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(4f) })
        hit.note?.let { list.addView(note(it)) }
    }

    private fun note(text: String): TextView = draw.text(text, 13f, "page_note").apply {
        maxLines = 3
        ellipsize = TextUtils.TruncateAt.END
        gravity = Gravity.START
        setPaddingRelative(draw.dp(18f), draw.dp(2f), draw.dp(12f), draw.dp(2f))
    }

    private fun jump(item: SkPageItem) {
        hideKeyboard()
        field.clearFocus()
        // Leaving the field can hand the focus straight back to it, which shows the hits again.
        list.isVisible = false
        onJump(item.section, item.number)
    }

    private fun hideKeyboard() {
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(field.windowToken, 0)
    }

    companion object {
        private const val MAX_HITS = 60
        private const val FLASHES = 5
        private const val FLASH_MILLIS = 640L
        private const val FLASH_STRENGTH = 0.45f
        private val WHITESPACE = Regex("\\s+")

        // Only the marks above Latin letters: without every combining mark が would equal か.
        private val LATIN_MARKS = Regex("[\\u0300-\\u036f]")

        private fun fold(text: String): String =
            Normalizer.normalize(text, Normalizer.Form.NFKD).replace(LATIN_MARKS, "").lowercase(Locale.ROOT)

        /** The ground of the item gone to swells in the accent five times, about three seconds. */
        @SuppressLint("Recycle")
        fun flash(view: View) {
            val ground = ColorDrawable(SkTheme.color(view.context, SkSlot.ACCENT))
            ground.setBounds(0, 0, view.width, view.height)
            ground.alpha = 0
            view.overlay.add(ground)
            ValueAnimator.ofFloat(0f, FLASH_STRENGTH, 0f).apply {
                duration = FLASH_MILLIS
                repeatCount = FLASHES - 1
                addUpdateListener { ground.alpha = Math.round((it.animatedValue as Float) * 255) }
                addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(animation: Animator) = view.overlay.remove(ground)
                })
            }.start()
        }
    }
}
