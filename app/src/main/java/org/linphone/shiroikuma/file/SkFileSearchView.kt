package org.linphone.shiroikuma.file

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.isVisible
import org.linphone.R
import org.linphone.shiroikuma.filter.ClippedScroll
import org.linphone.shiroikuma.filter.FlowLayout

/** How the text of the search is read. */
enum class SkSearchWay { NAME, TAGS, REGEX }

/**
 * shiroikuma-rindenwa fork — the search of the file dialog, above its list: the field, the pills that
 * say how the text is read, and in Tags the line of suggestions. It knows nothing of the disk: it says
 * what is typed, and is told what was counted. (black-yellow-theme skill, “The search”.)
 */
@SuppressLint("ViewConstructor")
internal class SkFileSearchView(
    private val draw: SkFileDraw,
    private val tagList: () -> List<SkTag>,
    private val onChange: () -> Unit,
    private val onPanel: () -> Unit
) : LinearLayout(draw.context) {
    /** What stands in the place of the list: nothing, the info, or all tags. */
    enum class Panel { NONE, HELP, TAGS }

    /** The text and its tag part, painted; not a style of the text's own. */
    private class TagInk(color: Int) : ForegroundColorSpan(color)

    private class TagWeight : StyleSpan(Typeface.BOLD)

    var way = SkSearchWay.NAME
        private set
    var panel = Panel.NONE
        private set
    var allTags = SkAllTags()
        set(value) {
            field = value
            showSuggestions()
        }

    val query: String
        get() = input.text.toString()

    private val input = EditText(context)
    private val count = draw.text("", 14f, "file_info")
    private val pills = FlowLayout(context)
    private val wayPills = HashMap<SkSearchWay, TextView>()
    private val helpPill: TextView
    private val suggestions = draw.row()
    private val suggestionLine: LinearLayout
    private val allTagsPill: TextView
    private val error = draw.text("", 13f, "file_search_error")
    private var isPainting = false

    init {
        orientation = VERTICAL
        setPadding(draw.dp(14f), 0, draw.dp(14f), 0)

        input.apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(draw.color("file_field_text"))
            setHintTextColor(draw.color("file_info"))
            setHint(R.string.sk_fd_search_hint)
            background = null
            setPadding(0, 0, 0, 0)
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setOnEditorActionListener { _, _, _ ->
                hideKeyboard()
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

                override fun afterTextChanged(s: Editable) {
                    if (!isPainting) typed()
                }
            })
        }
        val clear = draw.icon(R.drawable.x, "file_tool").apply {
            val inside = draw.dp(8f)
            setPadding(inside, inside, inside, inside)
            contentDescription = context.getString(R.string.sk_fd_search_empty)
            // The text only: the filters are not part of it.
            setOnClickListener { input.setText("") }
        }
        val line = draw.row()
        line.background = draw.box("file_box_frame", 1.25f, 100f)
        line.setPadding(draw.dp(14f), 0, draw.dp(4f), 0)
        line.addView(draw.icon(R.drawable.magnifying_glass, "file_tool"), LayoutParams(draw.dp(20f), draw.dp(20f)))
        line.addView(input, LayoutParams(0, draw.dp(42f), 1f).apply { marginStart = draw.dp(8f) })
        line.addView(count, draw.wrap().apply { marginStart = draw.dp(8f) })
        line.addView(clear, LayoutParams(draw.dp(36f), draw.dp(36f)))
        addView(line, LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        pills.setChildSpacing(draw.dp(6f))
        pills.setLineSpacing(draw.dp(6f))
        addWay(SkSearchWay.NAME, "Aa", R.string.sk_fd_way_name, "file_sign_name")
        addWay(SkSearchWay.TAGS, "--", R.string.sk_fd_way_tags, "file_sign_tags")
        addWay(SkSearchWay.REGEX, "^…$", R.string.sk_fd_way_regex, "file_sign_regex")
        helpPill = smallPill(context.getString(R.string.sk_fd_help)) {
            setPanel(if (panel == Panel.HELP) Panel.NONE else Panel.HELP)
        }
        draw.pillIcon(helpPill, R.drawable.sk_ic_book_open, "file_sign_help")
        pills.addView(helpPill)
        addView(pills, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(6f) })

        val scroll = ClippedScroll(context).apply {
            isHorizontalScrollBarEnabled = false
            addView(suggestions)
        }
        allTagsPill = smallPill(context.getString(R.string.sk_fd_all_tags) + " ▾") {
            setPanel(if (panel == Panel.TAGS) Panel.NONE else Panel.TAGS)
        }
        suggestionLine = draw.row()
        suggestionLine.addView(scroll, LayoutParams(0, WRAP_CONTENT, 1f))
        suggestionLine.addView(allTagsPill, draw.wrap().apply { marginStart = draw.dp(6f) })
        addView(suggestionLine, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(6f) })
        addView(error, LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(4f) })
        error.isVisible = false
        showWay()
    }

    private fun smallPill(label: CharSequence, onClick: () -> Unit): TextView = draw.pill(label, 14f, onClick = onClick).apply {
        setPadding(draw.dp(10f), draw.dp(5f), draw.dp(12f), draw.dp(5f))
    }

    private fun addWay(which: SkSearchWay, sign: String, label: Int, role: String) {
        val text = SpannableStringBuilder(sign)
        text.setSpan(ForegroundColorSpan(draw.color(role)), 0, sign.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(Typeface.BOLD), 0, sign.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.append("  ").append(context.getString(label))
        val pill = smallPill(text) { choose(which) }
        wayPills[which] = pill
        pills.addView(pill)
    }

    // ---------------------------------------------------------------- from outside

    /** A fresh search: empty, by name, with the keyboard. */
    fun open() {
        way = SkSearchWay.NAME
        panel = Panel.NONE
        input.setText("")
        setFacets(null)
        showWay()
        input.requestFocus()
        input.post { keyboard().showSoftInput(input, InputMethodManager.SHOW_IMPLICIT) }
    }

    /** Whether it is being written in. */
    val isTyping: Boolean
        get() = input.hasFocus()

    fun hideKeyboard() {
        input.clearFocus()
        keyboard().hideSoftInputFromWindow(input.windowToken, 0)
    }

    private fun keyboard(): InputMethodManager = context.getSystemService(InputMethodManager::class.java)

    fun setPanel(wanted: Panel) {
        if (panel == wanted) return
        panel = wanted
        if (wanted != Panel.NONE) hideKeyboard()
        showWay()
        onPanel()
    }

    /** Puts a whole text into the field, as a tap on an example does, and closes the info. */
    fun put(text: String) {
        input.setText(text)
        input.setSelection(input.length())
        setPanel(Panel.NONE)
    }

    /** The tag added to the search, or taken out of it; the panel of tags stays open. */
    fun toggleTag(tag: String) {
        val chosen = SkTagTyping.termsOf(query, tag, tagList())
        input.setText(if (chosen.isEmpty()) SkTagTyping.add(query, tag) else SkTagTyping.remove(query, chosen))
        input.setSelection(input.length())
    }

    fun setFacets(facets: SkSearchFacets?) {
        error.isVisible = facets?.error != null
        facets?.error?.let { error.text = context.getString(R.string.sk_fd_regex_error, it) }
        count.isVisible = facets != null
        facets ?: return
        val text = SpannableStringBuilder(facets.found.toString())
        text.setSpan(ForegroundColorSpan(draw.color("filter_count_found")), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text.setSpan(StyleSpan(Typeface.BOLD), 0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        val from = text.length
        text.append(" / ").append(facets.total.toString())
        if (!facets.isDone) text.append("…")
        text.setSpan(ForegroundColorSpan(draw.color("filter_count_total")), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        count.text = text
    }

    // ---------------------------------------------------------------- the way it is read

    private fun choose(which: SkSearchWay) {
        if (which == way) return
        way = which
        val text = query
        when (which) {
            // “Tags” writes its “ -- ”; “Name” takes the part from it on away again.
            SkSearchWay.TAGS -> if (SkTagQuery.divider(text) == null) replace(SkTagTyping.withDivider(text))
            SkSearchWay.NAME -> if (SkTagQuery.divider(text) != null) replace(SkTagTyping.split(text).first)
            SkSearchWay.REGEX -> Unit
        }
        if (which != SkSearchWay.TAGS && panel == Panel.TAGS) panel = Panel.NONE
        changed()
        onPanel()
    }

    private fun replace(text: String) {
        isPainting = true
        input.setText(text)
        input.setSelection(input.length())
        isPainting = false
    }

    private fun typed() {
        if (way != SkSearchWay.REGEX) {
            way = if (SkTagQuery.divider(query) != null) SkSearchWay.TAGS else SkSearchWay.NAME
            if (way == SkSearchWay.NAME && panel == Panel.TAGS) {
                panel = Panel.NONE
                onPanel()
            }
        }
        changed()
        // The info and the tags belong to what is typed.
        if (panel == Panel.TAGS) onPanel()
    }

    private fun changed() {
        paint()
        showWay()
        onChange()
    }

    /** In Tags the part from “ -- ” on is bold and in the colour of the tags. */
    private fun paint() {
        val text = input.text
        isPainting = true
        text.getSpans(0, text.length, TagInk::class.java).forEach { text.removeSpan(it) }
        text.getSpans(0, text.length, TagWeight::class.java).forEach { text.removeSpan(it) }
        val from = if (way == SkSearchWay.TAGS) SkTagQuery.divider(text.toString())?.first else null
        if (from != null) {
            text.setSpan(TagInk(draw.color("file_sign_tags")), from, text.length, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
            text.setSpan(TagWeight(), from, text.length, Spanned.SPAN_EXCLUSIVE_INCLUSIVE)
        }
        isPainting = false
    }

    private fun showWay() {
        for ((which, pill) in wayPills) {
            draw.frame(pill, which == way)
            pill.isSelected = which == way
        }
        draw.frame(helpPill, panel == Panel.HELP)
        draw.frame(allTagsPill, panel == Panel.TAGS)
        showSuggestions()
    }

    // ---------------------------------------------------------------- suggestions

    private fun showSuggestions() {
        suggestionLine.isVisible = way == SkSearchWay.TAGS && panel != Panel.HELP
        if (!suggestionLine.isVisible) return
        suggestions.removeAllViews()
        val list = tagList()
        val word = SkTags.fold(SkTagTyping.word(query))
        val counted = allTags.words + allTags.codes + allTags.years
        val counts = counted.toMap()
        val names = LinkedHashSet<String>()
        if (word.isEmpty()) {
            // What is chosen already is not offered again.
            counted.sortedByDescending { it.second }.mapTo(names) { it.first }
            names.removeAll { SkTagTyping.termsOf(query, it, list).isNotEmpty() }
        } else {
            list.filter { tag -> (tag.also + tag.name).any { SkTags.fold(it).startsWith(word) } }
                .sortedByDescending { counts[it.name] ?: 0 }.mapTo(names) { it.name }
            counted.filter {
                SkTags.fold(it.first).trimStart('(', '[').startsWith(word.trimStart('(', '['))
            }.mapTo(names) { it.first }
        }
        for (name in names.take(SUGGESTIONS_MOST)) {
            val chip = tagChip(draw, name, list, counts[name], false) {
                input.setText(SkTagTyping.complete(query, name))
                input.setSelection(input.length())
            }
            suggestions.addView(chip, draw.wrap().apply { marginEnd = draw.dp(6f) })
        }
    }

    companion object {
        private const val SUGGESTIONS_MOST = 30

        /** A tag: its name, a word that also finds it, and how many names carry it. */
        fun tagChip(
            draw: SkFileDraw,
            name: String,
            list: List<SkTag>,
            count: Int?,
            chosen: Boolean,
            onClick: () -> Unit
        ): TextView {
            val text = SpannableStringBuilder(name)

            fun add(value: String, role: String) {
                val from = text.length
                text.append("  ").append(value)
                text.setSpan(ForegroundColorSpan(draw.color(role)), from, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
            list.firstOrNull { it.name == name }?.also?.firstOrNull()?.let { add(it, "file_info") }
            count?.let { add(it.toString(), "file_sign_tags") }
            return draw.pill(text, 14f, onClick = onClick).apply {
                gravity = Gravity.CENTER
                draw.frame(this, chosen, "file_sign_tags")
                isSelected = chosen
                setPadding(draw.dp(10f), draw.dp(5f), draw.dp(10f), draw.dp(5f))
            }
        }
    }
}

/**
 * What stands in the place of the list while the info or the tags are open: how to search in the way
 * that is in use, or every tag to choose from.
 */
internal class SkFileSearchPanel(
    private val draw: SkFileDraw,
    private val isWide: Boolean,
    private val onClose: () -> Unit
) {
    private val context: Context = draw.context
    private val box = draw.column().apply { setPadding(draw.dp(14f), draw.dp(6f), draw.dp(6f), draw.dp(12f)) }

    private fun words(res: Int): String = context.getString(res)

    private fun head(title: Int, note: Int?) {
        val texts = draw.column()
        texts.addView(draw.text(words(title), 17f, "file_title", bold = true))
        note?.let { texts.addView(draw.text(words(it), 13f, "file_info")) }
        val line = draw.row()
        line.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        line.addView(draw.tool(R.drawable.x, words(R.string.sk_fl_close)) { onClose() })
        box.addView(line)
    }

    private fun paragraph(res: Int, role: String = "file_text") {
        box.addView(draw.text(words(res), 14f, role).apply { setPadding(0, 0, draw.dp(8f), draw.dp(6f)) })
    }

    private fun heading(value: CharSequence) {
        box.addView(draw.text(value, 14f, "file_info", bold = true).apply { setPadding(0, draw.dp(6f), 0, draw.dp(4f)) })
    }

    /** What a sign or an example means: beside it, or under it where the panel is narrow. */
    private fun fact(what: View, means: Int) {
        val text = draw.text(words(means), 14f, "file_text")
        if (isWide) {
            val left = LinearLayout(context).apply { addView(what, draw.wrap()) }
            val line = draw.row()
            line.addView(left, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            line.addView(text, LinearLayout.LayoutParams(0, WRAP_CONTENT, 2f))
            box.addView(line, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = draw.dp(4f) })
        } else {
            box.addView(what, draw.wrap())
            box.addView(text, draw.wrap().apply { bottomMargin = draw.dp(6f) })
        }
    }

    private fun sign(value: String, means: Int) = fact(draw.text(value, 14f, "file_sign_tags", bold = true), means)

    private fun example(value: String, means: Int, put: (String) -> Unit) = fact(
        draw.pill(value, 14f) { put(value) }.apply {
            draw.frame(this, false, "file_sign_tags")
            setTextColor(draw.color("file_sign_tags"))
            setPadding(draw.dp(10f), draw.dp(4f), draw.dp(10f), draw.dp(4f))
        },
        means
    )

    fun help(way: SkSearchWay, put: (String) -> Unit): View {
        when (way) {
            SkSearchWay.NAME -> {
                head(R.string.sk_fd_help_name_title, null)
                paragraph(R.string.sk_fd_help_name_text)
                paragraph(R.string.sk_fd_help_name_tags)
                paragraph(R.string.sk_fd_help_name_case)
            }
            SkSearchWay.TAGS -> {
                head(R.string.sk_fd_help_tags_title, null)
                paragraph(R.string.sk_fd_help_tags_text)
                paragraph(R.string.sk_fd_help_tags_form)
                heading(words(R.string.sk_fd_help_examples))
                example("sumo -- 相撲", R.string.sk_fd_help_tags_1, put)
                example("-- [227]", R.string.sk_fd_help_tags_2, put)
                example("-- 2019", R.string.sk_fd_help_tags_3, put)
                example("-- 相撲 歴史", R.string.sk_fd_help_tags_4, put)
                example("-- 相撲|歴史", R.string.sk_fd_help_tags_5, put)
                example("-- 相撲 -歴史", R.string.sk_fd_help_tags_6, put)
                example("--", R.string.sk_fd_help_tags_7, put)
                paragraph(R.string.sk_fd_help_tags_note, "file_info")
            }
            SkSearchWay.REGEX -> {
                head(R.string.sk_fd_help_regex_title, null)
                paragraph(R.string.sk_fd_help_regex_text)
                heading(words(R.string.sk_fd_help_signs))
                sign(".   .*", R.string.sk_fd_help_sign_1)
                sign("^   $", R.string.sk_fd_help_sign_2)
                sign("[abc]   [0-9]   \\d", R.string.sk_fd_help_sign_3)
                sign("*   +   ?   {4}", R.string.sk_fd_help_sign_4)
                sign("a|b   ( )", R.string.sk_fd_help_sign_5)
                sign("\\.   \\[   \\(", R.string.sk_fd_help_sign_6)
                heading(words(R.string.sk_fd_help_examples))
                example("\\.pdf$", R.string.sk_fd_help_regex_1, put)
                example("^IMG_2026", R.string.sk_fd_help_regex_2, put)
                example("\\.(jpg|png)$", R.string.sk_fd_help_regex_3, put)
                example("\\[227\\]", R.string.sk_fd_help_regex_4, put)
            }
        }
        return box
    }

    /** Every tag: the chosen ones, the groups of the tag list, then what only the names have. */
    fun tags(query: String, list: List<SkTag>, all: SkAllTags, toggle: (String) -> Unit): View {
        head(R.string.sk_fd_tags_title, R.string.sk_fd_tags_note)
        val counts = (all.words + all.codes + all.years).toMap()
        val known = list.map { it.name }.toSet()

        fun isChosen(tag: String) = SkTagTyping.termsOf(query, tag, list).isNotEmpty()

        fun group(title: String, tags: List<String>) {
            if (tags.isEmpty()) return
            heading(title)
            val flow = FlowLayout(context)
            flow.setChildSpacing(draw.dp(6f))
            flow.setLineSpacing(draw.dp(6f))
            for (tag in tags) {
                flow.addView(SkFileSearchView.tagChip(draw, tag, list, counts[tag] ?: 0, isChosen(tag)) { toggle(tag) })
            }
            box.addView(flow, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        }
        val every = LinkedHashSet<String>().apply {
            addAll(known)
            addAll(counts.keys)
        }
        group(words(R.string.sk_fd_tags_chosen), every.filter { isChosen(it) })
        for ((name, tags) in list.groupBy { it.group }) {
            group(name.ifEmpty { words(R.string.sk_fd_way_tags) }, tags.map { it.name })
        }
        group(words(R.string.sk_fd_group_codes), all.codes.map { it.first }.take(MOST))
        group(words(R.string.sk_fd_group_years), all.years.map { it.first }.take(MOST))
        group(words(R.string.sk_fd_tags_unlisted), all.words.map { it.first }.filter { it !in known }.take(MOST))
        return box
    }

    private companion object {
        // The rest is reached by typing.
        const val MOST = 200
    }
}
