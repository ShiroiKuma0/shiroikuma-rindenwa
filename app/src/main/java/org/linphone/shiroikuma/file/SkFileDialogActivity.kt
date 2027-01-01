package org.linphone.shiroikuma.file

import android.app.Activity
import android.content.Intent
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.util.concurrent.Executors
import org.linphone.R
import org.linphone.shiroikuma.SkConfirmDialog
import org.linphone.shiroikuma.SkFlash
import org.linphone.shiroikuma.SkPalette
import org.linphone.shiroikuma.SkPromptDialog
import org.linphone.shiroikuma.filter.ClippedScroll
import org.linphone.shiroikuma.filter.FilterHead
import org.linphone.shiroikuma.filter.FilterModel

/**
 * shiroikuma-rindenwa fork — **the file dialog**: the one form in which every 白い熊 app saves a file,
 * chooses a directory and opens files (black-yellow-theme skill, “File dialog — one for every disk
 * operation”, where every measure used here is written down). It stands almost as large as the screen,
 * with the app dimmed behind it.
 *
 * It is a see-through activity, so that upstream's screens ask for a file as they always did — through
 * an activity result — and only the contract changes ([SkFilePick]). It needs “All files access”;
 * without it [SkFilePick] opens Android's picker instead.
 */
class SkFileDialogActivity : AppCompatActivity() {
    private lateinit var draw: SkFileDraw
    private lateinit var form: SkFileForm
    private var kinds: List<String> = emptyList()
    private var endings: List<String> = emptyList()
    private lateinit var use: SkFileUse
    private lateinit var directory: File

    // What is shown.
    private var entries: List<SkFileEntry> = emptyList()
    private var isReadable = true
    private var isReading = true
    private var order = SkFileOrder.NAME
    private var look = SkFileLook.COLUMNS
    private var isHiddenShown = false
    private val marked = LinkedHashSet<String>()

    // The search, while there is one.
    private var walk: SkFileSearch? = null
    private var searchId = 0
    private var chips: Set<String> = emptySet()
    private var facets: SkSearchFacets? = null

    private val reader = Executors.newSingleThreadExecutor()
    private var reading = 0

    private lateinit var root: FrameLayout
    private lateinit var panel: FrameLayout
    private lateinit var body: LinearLayout
    private lateinit var overlay: FrameLayout
    private lateinit var head: View
    private lateinit var headDivider: View
    private lateinit var tools: LinearLayout
    private lateinit var searchTool: ImageView
    private lateinit var orderTool: ImageView
    private lateinit var lookTool: ImageView
    private lateinit var hiddenTool: ImageView
    private lateinit var search: SkFileSearchView
    private lateinit var pathBox: LinearLayout
    private lateinit var steps: LinearLayout
    private lateinit var stepsScroll: HorizontalScrollView
    private lateinit var storage: LinearLayout
    private lateinit var storageText: TextView
    private lateinit var storageBar: LinearLayout
    private lateinit var filters: FilterHead
    private lateinit var count: TextView
    private lateinit var headPill: TextView
    private lateinit var list: RecyclerView
    private lateinit var listLayout: GridLayoutManager
    private lateinit var adapter: SkFileAdapter
    private lateinit var message: TextView
    private lateinit var foot: LinearLayout
    private var nameLabel: TextView? = null
    private var nameField: EditText? = null
    private var nameIcon: ImageView? = null
    private lateinit var mainPill: TextView

    /** What an open menu hangs under; null while the info or the tags are open. */
    private var menuAnchor: View? = null
    private var isKeyboardOpen = false

    override fun getTheme(): Resources.Theme {
        SkPalette.apply(this)
        val theme = super.getTheme()
        theme.applyStyle(R.style.Theme_SkBlackYellow, true)
        return theme
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.TRANSPARENT
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.TRANSPARENT

        draw = SkFileDraw(this)
        form = SkFileForm.valueOf(intent.getStringExtra(SkFilePick.EXTRA_FORM) ?: SkFileForm.OPEN.name)
        kinds = intent.getStringArrayExtra(SkFilePick.EXTRA_KINDS).orEmpty().toList()
        endings = intent.getStringArrayExtra(SkFilePick.EXTRA_ENDINGS).orEmpty().toList()
        use = when (form) {
            SkFileForm.SAVE -> SkFileUse.SAVE
            SkFileForm.DIRECTORY -> SkFileUse.DIRECTORY
            else -> if (SkFiles.isPictures(kinds)) SkFileUse.PICTURES else SkFileUse.OPEN
        }
        order = SkFiles.order(this)
        look = SkFiles.look(this, use)
        isHiddenShown = SkFiles.hidden(this)
        directory = SkFiles.startIn(
            savedInstanceState?.getString(STATE_DIRECTORY)
                ?: intent.getStringExtra(SkFilePick.EXTRA_START)
                ?: SkFiles.used(this).firstOrNull()
        )

        build(savedInstanceState?.getString(STATE_NAME) ?: intent.getStringExtra(SkFilePick.EXTRA_NAME).orEmpty())
        // A menu is closed first, then the info or the tags, then the search, then the dialog.
        onBackPressedDispatcher.addCallback(this) {
            when {
                closeOverlay() -> Unit
                search.isVisible -> endSearch()
                else -> cancel()
            }
        }
        open(directory)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_DIRECTORY, directory.path)
        nameField?.let { outState.putString(STATE_NAME, it.text.toString()) }
    }

    override fun onDestroy() {
        walk?.close()
        reader.shutdownNow()
        super.onDestroy()
    }

    private fun cancel() {
        setResult(Activity.RESULT_CANCELED)
        finish()
    }

    // ---------------------------------------------------------------- building

    private val formIcon: Int
        get() = when (form) {
            SkFileForm.SAVE -> R.drawable.sk_ic_save
            SkFileForm.DIRECTORY -> R.drawable.sk_ic_directory
            else -> R.drawable.file
        }

    private val formRole: String
        get() = when (form) {
            SkFileForm.SAVE -> "file_icon_save"
            SkFileForm.DIRECTORY -> "file_icon_directory"
            else -> "file_icon_open"
        }

    private fun build(name: String) {
        root = FrameLayout(this)
        root.setBackgroundColor(draw.color("file_surround"))
        // A tap beside the panel does nothing: a name that was typed is not lost by accident.
        root.isClickable = true
        val line = draw.dp(3f)
        panel = FrameLayout(this)
        panel.background = draw.box("file_frame", 3f, 24f)
        panel.setPadding(line, line, line, line)
        panel.clipToOutline = true
        body = draw.column()

        // The keyboard comes with a tap on a field, not by itself.
        body.isFocusableInTouchMode = true
        body.requestFocus()
        buildHead()
        headDivider = divider()
        body.addView(headDivider, LinearLayout.LayoutParams(MATCH_PARENT, draw.dp(1f)))
        buildTools()
        buildSearch()
        buildPath()
        buildList()
        buildFoot(name)

        overlay = FrameLayout(this)
        overlay.isVisible = false
        overlay.isSoundEffectsEnabled = false
        overlay.setOnClickListener { closeOverlay() }
        panel.addView(body, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        panel.addView(overlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        root.addView(panel, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime()
            )
            val margin = draw.dp(10f)
            isKeyboardOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            root.setPadding(bars.left + margin, bars.top + margin, bars.right + margin, bars.bottom + margin)
            root.post { updateRoom() }
            WindowInsetsCompat.CONSUMED
        }
        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) root.post { updateRoom() }
        }
        // What lies over the content keeps to its place in it.
        body.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (overlay.isVisible) body.post { placeOverlay() }
        }
    }

    private fun divider() = View(this).apply { setBackgroundColor(draw.color("file_divider")) }

    private fun buildHead() {
        val row = draw.row()
        row.setPadding(draw.dp(16f), draw.dp(12f), draw.dp(16f), draw.dp(12f))
        val ring = draw.icon(formIcon, formRole)
        val inside = draw.dp(11f)
        ring.setPadding(inside, inside, inside, inside)
        ring.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(draw.color("file_ground"))
            setStroke(draw.dp(2.5f), draw.color(formRole))
        }
        row.addView(ring, LinearLayout.LayoutParams(draw.dp(50f), draw.dp(50f)))
        val texts = draw.column()
        val title = draw.text(
            getString(
                when (form) {
                    SkFileForm.SAVE -> R.string.sk_fd_title_save
                    SkFileForm.DIRECTORY -> R.string.sk_fd_title_directory
                    else -> R.string.sk_fd_title_open
                }
            ),
            22f,
            "file_title",
            bold = true
        )
        ViewCompat.setAccessibilityHeading(title, true)
        texts.addView(title)
        val purpose = intent.getIntExtra(SkFilePick.EXTRA_PURPOSE, 0)
        if (purpose != 0) {
            texts.addView(
                draw.text(getString(purpose), 14f, "file_info").apply {
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(2f) }
            )
        }
        row.addView(texts, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = draw.dp(14f) })
        head = row
        body.addView(row, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
    }

    private fun buildTools() {
        tools = draw.row()
        tools.setPadding(draw.dp(18f), 0, draw.dp(8f), 0)
        val where = draw.text(
            getString(if (form == SkFileForm.SAVE) R.string.sk_fd_save_in else R.string.sk_fd_location),
            20f,
            "file_title"
        )
        where.maxLines = 1
        where.ellipsize = TextUtils.TruncateAt.END
        tools.addView(where, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        searchTool = draw.tool(R.drawable.magnifying_glass, getString(R.string.sk_fd_search_begin)) {
            if (search.isVisible) endSearch() else beginSearch()
        }
        orderTool = draw.tool(order.icon, getString(R.string.sk_fd_order)) { showOrderMenu() }
        lookTool = draw.tool(look.icon, getString(R.string.sk_fd_look)) { showLookMenu() }
        hiddenTool = draw.tool(R.drawable.eye, getString(R.string.sk_fd_hidden)) {
            isHiddenShown = !isHiddenShown
            SkFiles.setHidden(this, isHiddenShown)
            updateTools()
            if (search.isVisible) startWalk() else showDirectory()
        }
        for (tool in listOf(searchTool, orderTool, lookTool, hiddenTool)) tools.addView(tool)
        body.addView(tools, LinearLayout.LayoutParams(MATCH_PARENT, draw.dp(52f)))
    }

    private fun updateTools() {
        searchTool.setImageResource(if (search.isVisible) R.drawable.x else R.drawable.magnifying_glass)
        searchTool.contentDescription = getString(if (search.isVisible) R.string.sk_fd_search_end else R.string.sk_fd_search_begin)
        orderTool.setImageResource(order.icon)
        lookTool.setImageResource(look.icon)
        hiddenTool.setImageResource(if (isHiddenShown) R.drawable.eye else R.drawable.sk_ic_eye_off)
        hiddenTool.contentDescription = getString(if (isHiddenShown) R.string.sk_fd_hidden else R.string.sk_fd_hidden_off)
    }

    private fun buildSearch() {
        search = SkFileSearchView(draw, { SkTagStore.tags(this) }, onChange = { askSearch() }, onPanel = { showSearchPanel() })
        search.isVisible = false
        body.addView(
            search,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = draw.dp(6f) }
        )
    }

    private fun buildPath() {
        pathBox = draw.row()
        pathBox.background = draw.box("file_box_frame", 1.25f, 14f)
        val typePath = View.OnLongClickListener {
            typePath()
            true
        }
        val icon = draw.icon(R.drawable.sk_ic_directory, "file_icon_directory")
        icon.setOnClickListener { showPlacesMenu() }
        icon.setOnLongClickListener(typePath)
        pathBox.addView(icon, LinearLayout.LayoutParams(draw.dp(22f), draw.dp(22f)).apply { marginStart = draw.dp(12f) })
        steps = draw.row()
        steps.setPadding(0, 0, draw.dp(8f), 0)
        steps.setOnLongClickListener(typePath)
        stepsScroll = ClippedScroll(this).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
            addView(steps)
        }
        pathBox.addView(stepsScroll, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        body.addView(
            pathBox,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                marginStart = draw.dp(14f)
                marginEnd = draw.dp(14f)
            }
        )

        storage = draw.column()
        storage.setPadding(draw.dp(18f), draw.dp(8f), draw.dp(18f), 0)
        storageBar = draw.row()
        storage.addView(storageBar, LinearLayout.LayoutParams(MATCH_PARENT, draw.dp(3f)))
        storageText = draw.text("", 12f, "file_info")
        storage.addView(storageText)
        body.addView(storage, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))

        filters = FilterHead(this, SkFileFilters.SCREEN)
        filters.isVisible = false
        filters.setListener(object : FilterHead.Listener {
            override fun onClearAll() = setChips(emptySet())

            override fun onFold(open: Boolean) = updateRoom()

            // The kinds are exclusive: at most one of them.
            override fun onState(stateId: String?) =
                setChips(chips.filterTo(HashSet()) { !it.startsWith(SkSearchChip.KIND) }.apply { stateId?.let { add(it) } })

            override fun onChip(group: FilterModel.Group, chip: FilterModel.Chip) =
                setChips(if (chip.id in chips) chips - chip.id else chips + chip.id)

            override fun onTokenRemoved(group: FilterModel.Group, chip: FilterModel.Chip) = setChips(chips - chip.id)
        })
        body.addView(
            filters,
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                topMargin = draw.dp(6f)
                marginStart = draw.dp(8f)
                marginEnd = draw.dp(8f)
            }
        )
    }

    private fun buildList() {
        val box = FrameLayout(this)
        box.background = draw.box("file_box_frame", 1.25f, 16f)
        // Drawn again over the rows, which would otherwise cover it at the sides.
        box.foreground = draw.box("file_box_frame", 1.25f, 16f, ground = null)
        box.clipToOutline = true
        val inside = draw.column()

        val top = draw.row()
        top.setPadding(draw.dp(16f), 0, draw.dp(8f), 0)
        count = draw.text("", 14f, "file_info").apply {
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        top.addView(count, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginEnd = draw.dp(8f) })
        headPill = draw.pill("", 14f) { if (form == SkFileForm.OPEN_SEVERAL) markAll() else newDirectory() }
        headPill.setPadding(draw.dp(12f), draw.dp(6f), draw.dp(14f), draw.dp(6f))
        if (form == SkFileForm.SAVE || form == SkFileForm.DIRECTORY) {
            headPill.setText(R.string.sk_fd_new_directory)
            draw.pillIcon(headPill, R.drawable.sk_ic_directory_new, "file_icon_directory")
        } else {
            headPill.isVisible = false
        }
        top.addView(headPill, draw.wrap())
        inside.addView(top, LinearLayout.LayoutParams(MATCH_PARENT, draw.dp(48f)))
        inside.addView(divider(), LinearLayout.LayoutParams(MATCH_PARENT, draw.dp(1f)))

        adapter = SkFileAdapter(form, { SkFiles.fits(it, kinds, endings) }, { open(File(it)) }, { tapFile(it) })
        listLayout = GridLayoutManager(this, 1)
        listLayout.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = if (adapter.isHeading(position)) listLayout.spanCount else 1
        }
        list = RecyclerView(this).apply {
            layoutManager = listLayout
            adapter = this@SkFileDialogActivity.adapter
            itemAnimator = null
            clipToPadding = false
            addItemDecoration(SkFileLines { look })
            addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
                if (right - left != oldRight - oldLeft) post { applyLook() }
            }
        }
        filters.attachScrolling(list)
        message = draw.text("", 14f, "file_info").apply {
            gravity = Gravity.CENTER
            setPadding(draw.dp(16f), draw.dp(4f), draw.dp(16f), draw.dp(4f))
            isVisible = false
        }
        val room = FrameLayout(this)
        room.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        room.addView(message, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        room.addView(SkFileGrip(this, list), FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        inside.addView(room, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        box.addView(inside, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        body.addView(
            box,
            LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply {
                setMargins(draw.dp(14f), draw.dp(10f), draw.dp(14f), draw.dp(4f))
            }
        )
    }

    private fun buildFoot(name: String) {
        foot = draw.column()
        foot.setPadding(draw.dp(14f), draw.dp(6f), draw.dp(14f), draw.dp(14f))
        if (form == SkFileForm.SAVE) buildName(name)

        val pills = SkFilePillRow(draw)
        val cancel = draw.pill(getString(R.string.sk_cancel), 16f) { cancel() }
        draw.pillIcon(cancel, R.drawable.x, "pill_text")
        mainPill = draw.pill(
            getString(
                when (form) {
                    SkFileForm.SAVE -> R.string.sk_fd_save
                    SkFileForm.DIRECTORY -> R.string.sk_fd_use_directory
                    else -> R.string.sk_fd_open
                }
            ),
            16f,
            main = true
        ) { confirm() }
        draw.pillIcon(mainPill, formIcon, formRole)
        for (pill in listOf(cancel, mainPill)) {
            pill.setPadding(draw.dp(18f), draw.dp(8f), draw.dp(18f), draw.dp(8f))
            pills.addView(pill, draw.wrap())
        }
        foot.addView(pills, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = draw.dp(12f) })
        body.addView(foot, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        updateMarks()
    }

    private fun buildName(name: String) {
        val label = draw.text(getString(R.string.sk_fd_file_name), 14f, "file_label", bold = true)
        label.setPadding(draw.dp(4f), 0, 0, draw.dp(4f))
        draw.pillIcon(label, R.drawable.pencil_simple, "file_icon_name")
        foot.addView(label, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        val box = draw.row()
        box.background = draw.box("file_field_frame", 1.25f, 14f)
        box.setPadding(draw.dp(12f), draw.dp(2f), draw.dp(12f), draw.dp(2f))
        val icon = draw.icon(SkFileKind.of(name).icon, "file_icon_name")
        val field = EditText(this).apply {
            setText(name)
            background = null
            minimumHeight = draw.dp(46f)
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, 0)
            isSingleLine = true
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE or
                android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(draw.color("file_field_text"))
            contentDescription = getString(R.string.sk_fd_file_name)
            // The field is heavier while it is written in.
            setOnFocusChangeListener { _, focused -> box.background = draw.box("file_field_frame", if (focused) 2f else 1.25f, 14f) }
        }
        box.addView(icon, LinearLayout.LayoutParams(draw.dp(24f), draw.dp(24f)).apply { marginEnd = draw.dp(10f) })
        box.addView(field, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        foot.addView(box, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        nameLabel = label
        nameField = field
        nameIcon = icon
    }

    // ---------------------------------------------------------------- room

    // With the keyboard open, or on a low screen, the list keeps its room: first the head and the
    // storage bar step aside, then the tools and the name's label. While a search is typed there, the
    // path, the filters and the foot step aside too, so that what is found can be seen.
    private fun updateRoom() {
        if (root.height == 0 || isDestroyed) return
        val room = (root.height - root.paddingTop - root.paddingBottom) / draw.density
        val isLow = room < 560
        val isTyping = search.isVisible && search.isTyping
        val isTypingSearch = isLow && isKeyboardOpen && isTyping
        filters.isVisible = search.isVisible && facets != null && !isTypingSearch
        // While the filters are open on the folded or half-open screen, the head, the path and the
        // storage bar leave their room to the list (白い熊, 2026-12-31).
        val isFiltering = filters.isVisible && filters.isOpen && room < 1100
        head.isVisible = !isLow && !isFiltering
        headDivider.isVisible = !isLow && !isFiltering
        storage.isVisible = !isLow && !isFiltering
        val isVeryLow = room < 330
        tools.isVisible = !isVeryLow || isTyping
        nameLabel?.isVisible = !isVeryLow
        pathBox.isVisible = !isTypingSearch && !isFiltering && !(isVeryLow && search.isVisible)
        foot.isVisible = !isTypingSearch
        applyLook()
    }

    // As many entries side by side as the box holds.
    private fun applyLook() {
        val width = list.width / draw.density
        if (width <= 0) return
        listLayout.spanCount = when (look) {
            SkFileLook.COLUMNS -> (width / 300).toInt()
            SkFileLook.ONE_COLUMN, SkFileLook.COMPACT -> 1
            SkFileLook.TILES -> (width / 104).toInt()
            SkFileLook.LARGE_TILES -> (width / 168).toInt()
        }.coerceAtLeast(1)
        list.setPadding(0, if (look.isTiles) draw.dp(2f) else 0, 0, draw.dp(8f))
        adapter.isWide = panel.width / draw.density >= 560
        adapter.look = look
        list.invalidateItemDecorations()
    }

    // ---------------------------------------------------------------- the open directory

    private fun open(wanted: File) {
        closeOverlay()
        if (search.isVisible) hideSearch()
        directory = wanted
        // Files are not collected across directories.
        marked.clear()
        entries = emptyList()
        isReading = true
        isReadable = true
        showPath()
        showStorage()
        showDirectory()
        val id = ++reading
        reader.execute {
            val read = SkFiles.read(wanted)
            runOnUiThread {
                if (id != reading || isDestroyed) return@runOnUiThread
                isReading = false
                isReadable = read != null
                entries = read.orEmpty()
                if (!search.isVisible) showDirectory()
            }
        }
    }

    private fun showDirectory() {
        val rows = SkFiles.rows(entries, order, isHiddenShown)
        showRows(rows, getString(R.string.sk_fd_empty))
        val directories = rows.count { it.entry?.isDirectory == true }
        count.text = when {
            isReading -> getString(R.string.sk_fd_reading)
            !isReadable -> getString(R.string.sk_fd_unreadable)
            else -> getString(R.string.sk_fd_count, directories, rows.size - directories)
        }
    }

    private fun showRows(rows: List<SkFileRow>, nothing: String) {
        adapter.submit(rows)
        message.text = nothing
        message.isVisible = rows.isEmpty() && !isReading && isReadable
        updateMarks()
    }

    private fun showPath() {
        steps.removeAllViews()
        val top = SkFiles.rootOf(directory.path)
        val names = directory.path.removePrefix(top).split('/').filter { it.isNotEmpty() }

        fun add(label: String, isLast: Boolean, says: String?, onTap: () -> Unit) {
            val step = draw.text(label, 15f, if (isLast) "file_text" else "file_info", bold = isLast)
            step.maxLines = 1
            step.setPadding(draw.dp(8f), draw.dp(11f), draw.dp(4f), draw.dp(11f))
            says?.let { step.contentDescription = it }
            step.setOnClickListener { onTap() }
            step.setOnLongClickListener {
                typePath()
                true
            }
            steps.addView(step, draw.wrap())
        }
        add(
            SkFiles.rootName(this, top) + " ▾",
            names.isEmpty(),
            getString(R.string.sk_fd_places)
        ) { showPlacesMenu() }
        var at = top.trimEnd('/')
        names.forEachIndexed { index, name ->
            at = "$at/$name"
            val target = File(at)
            steps.addView(draw.text("›", 15f, "file_info"), draw.wrap())
            add(name, index == names.lastIndex, null) { if (target.path != directory.path) open(target) }
        }
        stepsScroll.post { stepsScroll.fullScroll(View.FOCUS_RIGHT) }
    }

    private fun showStorage() {
        val sizes = SkFiles.storage(directory)
        storageBar.removeAllViews()
        storageBar.isVisible = sizes != null
        storageText.isVisible = sizes != null
        val (total, free) = sizes ?: return
        val isLow = free < total / 10
        val used = ((total - free).toFloat() / total).coerceIn(0f, 1f)

        fun part(role: String, share: Float) = storageBar.addView(
            View(this).apply {
                background = GradientDrawable().apply {
                    cornerRadius = 100 * draw.density
                    setColor(draw.color(role))
                }
            },
            LinearLayout.LayoutParams(0, MATCH_PARENT, share)
        )
        part(if (isLow) "file_storage_low" else "file_storage_used", used)
        part("file_storage_track", 1f - used)
        storageText.setTextColor(draw.color(if (isLow) "file_storage_low" else "file_info"))
        storageText.text = getString(R.string.sk_fd_free, SkFiles.size(free), SkFiles.size(total))
    }

    // ---------------------------------------------------------------- files

    private fun tapFile(file: SkFileEntry) {
        when (form) {
            SkFileForm.SAVE -> {
                nameField?.setText(file.name)
                nameField?.setSelection(file.name.length)
                nameIcon?.setImageResource(SkFileKind.of(file.name).icon)
            }
            SkFileForm.OPEN -> {
                val wasMarked = file.path in marked
                marked.clear()
                if (!wasMarked) marked.add(file.path)
            }
            SkFileForm.OPEN_SEVERAL -> if (!marked.remove(file.path)) marked.add(file.path)
            SkFileForm.DIRECTORY -> Unit
        }
        updateMarks()
    }

    private fun markAll() {
        val takable = adapter.takable().map { it.path }
        if (marked.containsAll(takable)) marked.removeAll(takable.toSet()) else marked.addAll(takable)
        updateMarks()
    }

    private fun updateMarks() {
        if (form != SkFileForm.OPEN && form != SkFileForm.OPEN_SEVERAL) return
        adapter.setMarked(marked)
        mainPill.text = if (marked.size > 1) getString(R.string.sk_fd_open_count, marked.size) else getString(R.string.sk_fd_open)
        mainPill.isEnabled = marked.isNotEmpty()
        mainPill.alpha = if (marked.isNotEmpty()) 1f else 0.38f
        if (form != SkFileForm.OPEN_SEVERAL) return
        val takable = adapter.takable()
        headPill.isVisible = takable.isNotEmpty()
        val areAll = takable.isNotEmpty() && takable.all { it.path in marked }
        headPill.setText(if (areAll) R.string.sk_fd_mark_none else R.string.sk_fd_mark_all)
        draw.pillIcon(headPill, if (areAll) R.drawable.x else R.drawable.sk_ic_mark_all, "pill_text")
    }

    private fun newDirectory() {
        SkPromptDialog(this, getString(R.string.sk_fd_new_directory), getString(R.string.sk_fd_way_name), "", getString(R.string.sk_fd_create)) {
            val made = File(directory, it.trim())
            when {
                !SkFiles.isName(it) -> R.string.sk_fd_bad_name
                made.exists() -> R.string.sk_fd_exists
                !made.mkdir() -> R.string.sk_fd_not_created
                else -> {
                    open(made)
                    null
                }
            }
        }
    }

    private fun typePath() {
        closeOverlay()
        SkPromptDialog(this, getString(R.string.sk_fd_go_to_path), getString(R.string.sk_fd_path), directory.path, getString(R.string.sk_fd_go)) {
            val target = File(SkFiles.typed(it))
            when {
                target.path.isEmpty() || !target.exists() -> R.string.sk_fd_nothing_at_path
                else -> {
                    open(if (target.isDirectory) target else target.parentFile ?: target)
                    null
                }
            }
        }
    }

    private fun confirm() {
        when (form) {
            SkFileForm.OPEN, SkFileForm.OPEN_SEVERAL -> if (marked.isNotEmpty()) answer(marked.toList())
            SkFileForm.DIRECTORY ->
                if (directory.canWrite()) answer(listOf(directory.path)) else SkFlash.show(this, R.string.sk_fd_not_writable)
            SkFileForm.SAVE -> {
                val name = nameField?.text.toString().trim()
                val target = File(directory, name)
                when {
                    !SkFiles.isName(name) -> SkFlash.show(this, R.string.sk_fd_bad_name)
                    !directory.canWrite() -> SkFlash.show(this, R.string.sk_fd_not_writable)
                    target.isDirectory -> SkFlash.show(this, R.string.sk_fd_is_directory)
                    target.exists() -> SkConfirmDialog(
                        this,
                        getString(R.string.sk_fd_replace_title),
                        getString(R.string.sk_fd_replace_text, name),
                        getString(R.string.sk_fd_replace),
                        destructive = true
                    ) { answer(listOf(target.path)) }
                    else -> answer(listOf(target.path))
                }
            }
        }
    }

    private fun answer(paths: List<String>) {
        SkFiles.addUsed(this, directory.path)
        setResult(Activity.RESULT_OK, Intent().putStringArrayListExtra(SkFilePick.EXTRA_PATHS, ArrayList(paths)))
        finish()
    }

    // ---------------------------------------------------------------- the search

    private fun beginSearch() {
        closeOverlay()
        chips = emptySet()
        facets = null
        search.isVisible = true
        search.open()
        updateTools()
        updateRoom()
        startWalk()
    }

    private fun hideSearch() {
        closeOverlay()
        walk?.close()
        walk = null
        search.hideKeyboard()
        search.isVisible = false
        filters.isVisible = false
        // What was marked among the results belongs to other directories.
        marked.clear()
        updateTools()
        updateRoom()
    }

    private fun endSearch() {
        hideSearch()
        showDirectory()
    }

    private fun startWalk() {
        walk?.close()
        search.allTags = SkAllTags()
        val top = directory.path
        val current = order
        walk = SkFileSearch(
            directory,
            isHiddenShown,
            { SkTagStore.tags(this) },
            onAllTags = { all -> runOnUiThread { if (!isDestroyed) search.allTags = all } },
            onFound = { id, facets, entries ->
                val rows = SkFiles.grouped(entries, current, top)
                runOnUiThread { if (id == searchId && walk != null && !isDestroyed) showFound(facets, rows) }
            }
        )
        askSearch()
    }

    private fun askSearch() {
        val walk = walk ?: return
        // Another search, another choice.
        if (marked.isNotEmpty()) marked.clear()
        searchId = walk.setSpec(SkSearchSpec(search.query, search.way == SkSearchWay.REGEX, chips))
        if (isAsking) return
        // Nothing is looked for yet: the open directory stays in view.
        facets = null
        search.setFacets(null)
        updateRoom()
        showDirectory()
    }

    private val isAsking: Boolean
        get() = search.query.isNotBlank() || chips.isNotEmpty()

    private fun setChips(wanted: Set<String>) {
        chips = wanted
        askSearch()
    }

    private fun showFound(facets: SkSearchFacets, rows: List<SkFileRow>) {
        if (!isAsking) return
        this.facets = facets
        search.setFacets(facets)
        filters.setModel(SkFileFilters.model(this, facets, chips))
        showRows(rows, if (facets.isDone) getString(R.string.sk_fd_nothing_found) else "")
        count.setText(R.string.sk_fd_results)
        updateRoom()
    }

    private fun showSearchPanel() {
        val scroll = (overlay.getChildAt(0) as? ScrollView)?.takeIf { menuAnchor == null }?.scrollY ?: 0
        clearOverlay()
        val panelView =
            SkFileSearchPanel(draw, panel.width / draw.density >= 560) { search.setPanel(SkFileSearchView.Panel.NONE) }
        val content = when (search.panel) {
            SkFileSearchView.Panel.NONE -> return
            SkFileSearchView.Panel.HELP -> panelView.help(search.way) { search.put(it) }
            SkFileSearchView.Panel.TAGS ->
                panelView.tags(search.query, SkTagStore.tags(this), search.allTags) { search.toggleTag(it) }
        }
        val card = ScrollView(this).apply {
            isClickable = true
            clipToOutline = true
            background = draw.box("file_box_frame", 1.25f, 16f)
            addView(content)
        }
        overlay.addView(
            card,
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply { setMargins(draw.dp(14f), 0, draw.dp(14f), 0) }
        )
        // The tools and the search above it stay in use.
        overlay.isClickable = false
        overlay.isVisible = true
        placeOverlay()
        if (scroll > 0) card.post { card.scrollTo(0, scroll) }
    }

    // ---------------------------------------------------------------- menus

    private fun showMenu(anchor: View, widthDp: Float, atStart: Boolean, fill: (SkFileMenu) -> Unit) {
        closeOverlay()
        search.hideKeyboard()
        val menu = SkFileMenu(draw) { closeOverlay() }
        fill(menu)
        val scroll = ScrollView(this).apply {
            isClickable = true
            clipToOutline = true
            background = draw.box("menu_box_frame", 1.5f, 18f, ground = "menu_ground")
            addView(menu)
        }
        overlay.addView(
            scroll,
            FrameLayout.LayoutParams(
                minOf(draw.dp(widthDp), panel.width - panel.paddingLeft * 2 - draw.dp(28f)),
                WRAP_CONTENT,
                Gravity.TOP or if (atStart) Gravity.START else Gravity.END
            ).apply { setMargins(draw.dp(14f), 0, draw.dp(14f), draw.dp(14f)) }
        )
        menuAnchor = anchor
        overlay.isClickable = true
        overlay.isVisible = true
        placeOverlay()
    }

    private fun showOrderMenu() = showMenu(tools, 250f, false) { menu ->
        for (choice in SkFileOrder.entries) {
            menu.addRow(choice.icon, "file_tool", getString(choice.label), chosen = choice == order) {
                order = choice
                SkFiles.setOrder(this, choice)
                updateTools()
                // The walk is made again with it; a directory is only ordered anew.
                if (search.isVisible) startWalk() else showDirectory()
                list.scrollToPosition(0)
            }
        }
    }

    private fun showLookMenu() = showMenu(tools, 250f, false) { menu ->
        for (choice in SkFileLook.entries) {
            menu.addRow(choice.icon, "file_tool", getString(choice.label), chosen = choice == look) {
                look = choice
                SkFiles.setLook(this, use, choice)
                updateTools()
                applyLook()
            }
        }
    }

    private fun showPlacesMenu() = showMenu(pathBox, 360f, true) { menu ->
        menu.addWord(R.string.sk_fd_storages)
        val top = SkFiles.rootOf(directory.path)
        for (place in SkFiles.storages(this)) {
            val icon = if (place.path == SkFiles.internal) R.drawable.device_mobile_camera else R.drawable.sk_ic_storage
            menu.addRow(icon, "file_icon_directory", place.name, chosen = place.path == top) { open(File(place.path)) }
        }
        val used = SkFiles.usedForMenu(this, directory.path)
        if (used.isNotEmpty()) menu.addWord(R.string.sk_fd_used_last)
        for (path in used) {
            menu.addRow(R.drawable.sk_ic_order_newest, "file_icon_directory", File(path).name, below = path) { open(File(path)) }
        }
        menu.addRow(R.drawable.sk_ic_keyboard, "file_tool", getString(R.string.sk_fd_type_path)) { typePath() }
    }

    private fun bottomOf(view: View): Int {
        val rect = Rect(0, 0, view.width, view.height)
        body.offsetDescendantRectToMyCoords(view, rect)
        return rect.bottom
    }

    private fun placeOverlay() {
        val view = overlay.getChildAt(0) ?: return
        val anchor = menuAnchor
        val params = view.layoutParams as FrameLayout.LayoutParams
        val top = bottomOf(anchor ?: search) + draw.dp(2f)
        val bottom = if (anchor == null && foot.isVisible) foot.height else draw.dp(14f)
        if (params.topMargin != top || params.bottomMargin != bottom) {
            params.topMargin = top
            params.bottomMargin = bottom
            view.layoutParams = params
        }
    }

    private fun clearOverlay() {
        overlay.removeAllViews()
        overlay.isVisible = false
        menuAnchor = null
    }

    /** Closes the menu, the info or the tags that are open. Whether there was one. */
    private fun closeOverlay(): Boolean {
        if (!overlay.isVisible) return false
        clearOverlay()
        search.setPanel(SkFileSearchView.Panel.NONE)
        return true
    }

    private companion object {
        const val STATE_DIRECTORY = "sk_directory"
        const val STATE_NAME = "sk_name"
    }
}
