package org.linphone.shiroikuma.share

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Dialog
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.Window
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import java.io.IOException
import java.text.Collator
import org.linphone.R
import org.linphone.shiroikuma.SkAction
import org.linphone.shiroikuma.SkActionsDialog
import org.linphone.shiroikuma.SkFlash
import org.linphone.shiroikuma.SkMenus
import org.linphone.shiroikuma.SkTheme
import org.linphone.shiroikuma.file.SkFileDraw

/**
 * shiroikuma-rindenwa fork — **the share dialog**, in place of the system's sheet wherever this app
 * shares (black-yellow-theme skill, “Share dialog — our own, in every app that shares”), ported from
 * 記事's `SkShare` with its measures. Every app that takes what is shared is an outlined pill with its
 * own icon. A pill is held and moved to its place, and the order is kept; held and let go, it shows its
 * menu. “Add…” is always the last one.
 */
class SkShare private constructor(
    private val activity: Activity,
    /** An ACTION_SEND or ACTION_SEND_MULTIPLE, not wrapped into a chooser. */
    private val send: Intent,
    private val targets: MutableList<Target>
) {
    private class Target(
        /** The pill as it is by itself, and what was changed on it. */
        val pill: SkSharePill,
        val edit: SkShareLinks.Edit?,
        val icon: Drawable,
        val component: ComponentName?
    ) {
        val key: String
            get() = pill.key
        val label: String
            get() = pill.shownName(edit)
        val link: SkShareLinks.Link?
            get() = pill.link
    }

    private val draw = SkFileDraw(activity)
    private val columns = if (activity.resources.configuration.screenWidthDp >= 600) 2 else 1
    private val adapter = Adapter()
    private lateinit var list: RecyclerView
    private lateinit var layout: GridLayoutManager
    private lateinit var dialog: Dialog

    // ---------------------------------------------------------------- the order

    // The dialog shows only the apps for the kind of thing being shared. Those not on it stay behind
    // the one they used to follow.
    private fun keepOrder() {
        val shown = targets.map { it.key }
        val merged = ArrayList<String>()
        val behind = HashMap<String, MutableList<String>>()
        var last: String? = null
        for (key in SkShareLinks.order(activity)) {
            val after = last
            when {
                key in shown -> last = key
                after == null -> merged.add(key)
                else -> behind.getOrPut(after) { ArrayList() }.add(key)
            }
        }
        for (key in shown) {
            merged.add(key)
            behind[key]?.let { merged.addAll(it) }
        }
        SkShareLinks.setOrder(activity, merged)
    }

    private fun move(from: Int, to: Int) {
        targets.add(to, targets.removeAt(from))
        adapter.notifyItemMoved(from, to)
    }

    private fun moveAndKeep(from: Int, to: Int) {
        move(from, to)
        list.scrollToPosition(to)
        keepOrder()
    }

    // ---------------------------------------------------------------- the dialog

    private fun open() {
        val frame = draw.dp(2f)
        layout = GridLayoutManager(activity, columns)
        list = RecyclerView(activity).apply {
            layoutManager = layout
            adapter = this@SkShare.adapter
            // Below the last line there is room for the pill that floats over the list.
            setPadding(draw.dp(11f), draw.dp(4f), draw.dp(11f), draw.dp(46f))
            clipToPadding = false
        }
        ItemTouchHelper(Drag()).attachToRecyclerView(list)

        val cancel = draw.pill(activity.getString(R.string.sk_cancel), 16f) { dialog.dismiss() }
        cancel.setPadding(draw.dp(18f), draw.dp(8f), draw.dp(18f), draw.dp(8f))
        val ground = GradientDrawable().apply {
            setColor(draw.color("dialog_ground"))
            cornerRadius = 100 * draw.density
        }
        cancel.background = LayerDrawable(arrayOf(ground, cancel.background))

        val fade = Fade()
        val bar = SkShareBar(activity, list, cancel, Scroll())
        val pane = Pane()
        pane.addView(list, FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        pane.addView(fade, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        pane.addView(
            bar,
            FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT).apply {
                rightMargin = draw.dp(3f)
                bottomMargin = draw.dp(4f)
            }
        )
        pane.addView(
            cancel,
            FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
                marginEnd = draw.dp(14f)
                bottomMargin = draw.dp(6f)
            }
        )

        fun moved() {
            bar.invalidate()
            fade.invalidate()
        }
        list.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) = moved()
        })
        list.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> moved() }

        val title = draw.row()
        title.setPadding(draw.dp(14f), draw.dp(12f), draw.dp(14f), draw.dp(8f))
        title.addView(draw.icon(R.drawable.share_network, "dialog_title"), LinearLayout.LayoutParams(draw.dp(24f), draw.dp(24f)))
        title.addView(
            draw.text(activity.getString(R.string.sk_share_title), 19f, "dialog_title", bold = true),
            draw.wrap().apply { marginStart = draw.dp(10f) }
        )
        val box = draw.column()
        box.background = draw.box("dialog_frame", 2f, 16f, ground = "dialog_ground")
        box.clipToOutline = true
        // The frame is drawn behind the contents, which therefore keep off it.
        box.setPadding(frame, frame, frame, frame)
        box.addView(title, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT))
        box.addView(pane, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))

        dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(box)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        fit(title, pane)
        dialog.show()
    }

    // The window is centred on the whole screen, the status bar included: one as tall as the screen
    // would have its top frame beneath that bar. So it stays clear of the higher bar at both ends, and
    // the list scrolls inside.
    private fun fit(title: View, pane: View) {
        val screen = activity.window.decorView
        val bars = ViewCompat.getRootWindowInsets(screen)?.getInsetsIgnoringVisibility(
            WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
        )
        val bar = if (bars == null) draw.dp(40f) else maxOf(bars.top, bars.bottom)
        val width = minOf(screen.width - draw.dp(32f), draw.dp(if (columns == 2) 620f else 420f))
        val most = screen.height - 2 * (bar + draw.dp(8f))
        val frame = 2 * draw.dp(2f)
        val wide = View.MeasureSpec.makeMeasureSpec(width - frame, View.MeasureSpec.EXACTLY)
        title.measure(wide, View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        pane.measure(wide, View.MeasureSpec.makeMeasureSpec(most - frame - title.measuredHeight, View.MeasureSpec.AT_MOST))
        dialog.window?.setLayout(width, minOf(most, frame + title.measuredHeight + pane.measuredHeight))
    }

    /** As tall as the list; what lies over it takes its size from it. */
    @SuppressLint("ViewConstructor")
    private inner class Pane : FrameLayout(activity) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            var height = MeasureSpec.getSize(heightMeasureSpec)
            if (MeasureSpec.getMode(heightMeasureSpec) != MeasureSpec.EXACTLY) {
                measureChildWithMargins(list, widthMeasureSpec, 0, heightMeasureSpec, 0)
                height = list.measuredHeight
            }
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY))
        }
    }

    /** The list comes out of the ground and goes back into it, wherever more of it follows. */
    @SuppressLint("ViewConstructor")
    private inner class Fade : View(activity) {
        private val paint = Paint()

        override fun onDraw(canvas: Canvas) {
            val above = lines(true)
            val below = lines(false)
            val top = 48 * draw.density
            val bottom = 80 * draw.density
            if (above > 0) band(canvas, 0f, top, minOf(1f, above / top), 0f)
            if (below > 0) band(canvas, height - bottom, height.toFloat(), 0f, minOf(1f, below / bottom))
        }

        private fun band(canvas: Canvas, from: Float, to: Float, first: Float, last: Float) {
            val ground = draw.color("dialog_ground")
            paint.shader = LinearGradient(
                0f,
                from,
                0f,
                to,
                SkTheme.withAlpha(ground, first),
                SkTheme.withAlpha(ground, last),
                Shader.TileMode.CLAMP
            )
            canvas.drawRect(0f, from, width.toFloat(), to, paint)
        }
    }

    /** Pixels of the list above what is shown of it, or below. Every pill is equally high. */
    private fun lines(above: Boolean): Float {
        val first = list.getChildAt(0) ?: return 0f
        val at = list.getChildAdapterPosition(first)
        if (at < 0) return 0f
        val gap = draw.dp(3f)
        val line = first.height + 2f * gap
        val gone = at / columns * line - (first.top - gap - list.paddingTop)
        if (above) return if (list.canScrollVertically(-1)) maxOf(0f, gone) else 0f
        val all = (adapter.itemCount + columns - 1) / columns * line + list.paddingTop + list.paddingBottom
        return if (list.canScrollVertically(1)) maxOf(0f, all - list.height - gone) else 0f
    }

    private inner class Scroll : SkShareBar.Source {
        override fun part(): Float {
            val above = lines(true)
            val room = above + lines(false)
            return if (room <= 0) -1f else above / room
        }

        override fun scrollTo(part: Float) {
            val above = lines(true)
            list.scrollBy(0, Math.round(part * (above + lines(false)) - above))
        }

        // “Add…” is not counted.
        override fun count(): String {
            val last = layout.findLastVisibleItemPosition()
            return if (last < 0 || part() < 0) "" else "${minOf(last + 1, targets.size)}/${targets.size}"
        }
    }

    // ---------------------------------------------------------------- sending

    private fun sendTo(target: Target) {
        dialog.dismiss()
        target.link?.let {
            sendTo(it)
            return
        }
        // A task of its own for the other app, as the system's sheet gives it.
        val intent = Intent(send).setComponent(target.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_DOCUMENT or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        if (intent.hasExtra(Intent.EXTRA_STREAM)) intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        start(intent)
    }

    private fun start(intent: Intent) {
        try {
            activity.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            SkFlash.show(activity, R.string.sk_share_app_gone)
        } catch (_: SecurityException) {
            SkFlash.show(activity, R.string.sk_share_app_gone)
        }
    }

    /**
     * Text goes to a direct target as it is where its app says that it takes text, and as a small text
     * file elsewhere.
     */
    private fun sendTo(link: SkShareLinks.Link) {
        val streams = if (send.action == Intent.ACTION_SEND_MULTIPLE) {
            IntentCompat.getParcelableArrayListExtra(send, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
            listOfNotNull(IntentCompat.getParcelableExtra(send, Intent.EXTRA_STREAM, Uri::class.java))
        }
        if (streams.isEmpty()) {
            SkShareLinks.sendingText(activity, link, send)?.let {
                start(it)
                return
            }
        }
        val files = streams.ifEmpty {
            try {
                val text = send.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString().orEmpty()
                listOf(SkShareLinks.textFile(activity, send.getStringExtra(Intent.EXTRA_SUBJECT), text))
            } catch (_: IOException) {
                SkFlash.show(activity, R.string.sk_share_failed)
                return
            }
        }
        val intent = SkShareLinks.sending(activity, link, files, send.type ?: "*/*")
        if (intent == null) {
            SkFlash.show(activity, R.string.sk_share_app_gone)
            return
        }
        // The transfer may outlive the window it began in, and with it the right to read.
        for (file in files) {
            runCatching { activity.grantUriPermission(link.app, file, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        }
        start(intent)
    }

    // ---------------------------------------------------------------- menus

    private fun again() {
        dialog.dismiss()
        show(activity, send)
    }

    /** “Add…”: the apps that offer places of their own, and the hidden apps. */
    private fun add() {
        val offering = if (isForLinks(send)) SkShareLinks.offering(activity) else emptyMap()
        val rows = offering.map { (app, name) ->
            SkAction(activity.getString(R.string.sk_share_target_in, name), R.drawable.plus_circle, SkMenus.SHARE, opens = true) {
                pick(app)
            }
        }.toMutableList()
        val hidden = SkShareLinks.hidden(activity).size
        if (hidden > 0) {
            rows += SkAction(activity.getString(R.string.sk_share_hidden, hidden), R.drawable.eye, opens = true) { showHidden() }
        }
        if (rows.isEmpty()) {
            SkFlash.show(activity, R.string.sk_share_nothing_to_add)
        } else {
            SkActionsDialog(activity, activity.getString(R.string.sk_share_add_title), rows)
        }
    }

    private fun pick(app: String) = SkShareLinks.pick(activity, app, null) { picked ->
        val link = picked.link
        when {
            SkShareLinks.all(activity).any { it.key == link.key } -> SkFlash.show(activity, R.string.sk_share_link_exists)
            // Nothing of a protected contact is kept before it was looked at.
            picked.isProtected -> SkShareEditor(activity, linkPill(activity, link), isNew = true, isProtected = true) { again() }
            else -> {
                SkShareLinks.save(activity, null, link, null)
                again()
            }
        }
    }

    private fun showHidden() {
        val packages = activity.packageManager
        val edits = SkShareLinks.edits(activity)
        val rows = SkShareLinks.hidden(activity).map { key ->
            // An app that is no longer installed is named by its address.
            val label = edits[key]?.name ?: runCatching {
                packages.getActivityInfo(ComponentName.unflattenFromString(key)!!, 0).loadLabel(packages).toString()
            }.getOrDefault(key)
            SkAction(label, R.drawable.eye) {
                SkShareLinks.setHidden(activity, key, false)
                again()
            }
        }
        SkActionsDialog(activity, activity.getString(R.string.sk_share_hidden_title), rows)
    }

    /** What a pill that was held and let go offers. */
    private fun menu(target: Target) {
        val at = targets.indexOf(target)
        val end = targets.lastIndex
        val rows = ArrayList<SkAction>()

        fun row(label: Int, icon: Int, role: String = SkMenus.VIEW, opens: Boolean = false, run: () -> Unit) {
            rows += SkAction(activity.getString(label), icon, role, opens, run = run)
        }
        row(R.string.sk_share_edit, R.drawable.pencil_simple, SkMenus.CONTACT, opens = true) {
            SkShareEditor(activity, target.pill, isNew = false, isProtected = false) { again() }
        }
        if (at > 0) row(R.string.sk_share_to_top, R.drawable.caret_up) { moveAndKeep(at, 0) }
        if (at < end) row(R.string.sk_share_to_bottom, R.drawable.caret_down) { moveAndKeep(at, end) }
        if (SkShareLinks.order(activity).isNotEmpty()) {
            row(R.string.sk_share_reset_order, R.drawable.arrow_clockwise, SkMenus.CALL) {
                SkShareLinks.setOrder(activity, emptyList())
                again()
            }
        }
        val link = target.link
        if (link != null) {
            row(R.string.sk_share_remove, R.drawable.trash, SkMenus.DELETE) {
                SkShareLinks.remove(activity, link)
                again()
            }
        } else {
            row(R.string.sk_share_hide, R.drawable.sk_ic_eye_off, SkMenus.BLOCK) {
                SkShareLinks.setHidden(activity, target.key, true)
                again()
            }
        }
        SkActionsDialog(activity, target.label, rows)
    }

    // ---------------------------------------------------------------- the pills

    private class Holder(row: View, val icon: ImageView, val label: TextView) : RecyclerView.ViewHolder(row)

    private fun frame(target: Target?, held: Boolean): Drawable =
        SkMenus.pill(activity, target?.pill?.frameColor(activity, target.edit) ?: draw.color("menu_frame"), if (held) 3f else 1.25f)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        // The last one is “Add…”.
        override fun getItemCount(): Int = targets.size + 1

        override fun getItemViewType(position: Int): Int = if (position < targets.size) TYPE_TARGET else TYPE_ADD

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val row = draw.row()
            row.setPadding(draw.dp(12f), draw.dp(7f), draw.dp(14f), draw.dp(7f))
            row.background = frame(null, false)
            val gap = draw.dp(3f)
            row.layoutParams = RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { setMargins(gap, gap, gap, gap) }
            val icon = ImageView(activity)
            row.addView(icon, LinearLayout.LayoutParams(draw.dp(28f), draw.dp(28f)).apply { marginEnd = draw.dp(10f) })
            val label = draw.text("", 16f, "menu_label")
            label.isSingleLine = true
            label.ellipsize = TextUtils.TruncateAt.END
            row.addView(label, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            if (viewType == TYPE_ADD) {
                icon.setImageResource(R.drawable.plus_circle)
                icon.setColorFilter(SkTheme.color(activity, SkMenus.slotOf(SkMenus.SHARE)))
                label.setText(R.string.sk_share_add)
                row.addView(draw.text("›", 16f, "menu_caret", bold = true))
                row.setOnClickListener { add() }
            }
            return Holder(row, icon, label)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val target = targets.getOrNull(position) ?: return
            holder.icon.setImageDrawable(target.icon)
            holder.label.text = target.label
            holder.label.setTextColor(target.pill.textColor(activity, target.edit))
            holder.itemView.background = frame(target, false)
            holder.itemView.setOnClickListener { sendTo(target) }
        }
    }

    private inner class Drag : ItemTouchHelper.Callback() {
        private var hasMoved = false
        private var held: Target? = null

        override fun getMovementFlags(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder): Int {
            if (viewHolder.itemViewType == TYPE_ADD) return 0
            val sideways = if (columns > 1) ItemTouchHelper.START or ItemTouchHelper.END else 0
            return makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN or sideways, 0)
        }

        override fun onMove(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = viewHolder.bindingAdapterPosition
            val to = target.bindingAdapterPosition
            if (from < 0 || to < 0 || to >= targets.size) return false
            move(from, to)
            hasMoved = true
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(viewHolder, actionState)
            if (actionState != ItemTouchHelper.ACTION_STATE_DRAG || viewHolder == null) return
            hasMoved = false
            held = targets.getOrNull(viewHolder.bindingAdapterPosition)
            viewHolder.itemView.background = frame(held, true)
        }

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            val target = held ?: return
            viewHolder.itemView.background = frame(target, false)
            held = null
            if (!dialog.isShowing) return
            if (hasMoved) keepOrder() else menu(target)
        }
    }

    companion object {
        private const val TYPE_TARGET = 0
        private const val TYPE_ADD = 1

        /** Shares [send], an ACTION_SEND or ACTION_SEND_MULTIPLE that is not wrapped into a chooser. */
        fun show(activity: Activity, send: Intent) {
            // Names and icons of some thirty apps are read from their packages: not on the main thread.
            Thread({
                val targets = targets(activity, send)
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) SkShare(activity, send, targets.toMutableList()).open()
                }
            }, "sk-share").start()
        }

        private fun linkPill(context: Context, link: SkShareLinks.Link) = SkSharePill(
            link.key,
            link.name,
            // The app may be gone; the pill stays, so that it can be removed.
            { runCatching { context.packageManager.getApplicationIcon(link.app) }.getOrNull() },
            link
        )

        /**
         * A mail with a fixed receiver goes to the direct targets too, as its files or, without files, its
         * text, and never with the address (白い熊, 2026-12-31). Only an empty mail has nothing for them.
         */
        private fun isForLinks(send: Intent): Boolean =
            !send.hasExtra(Intent.EXTRA_EMAIL) || send.hasExtra(Intent.EXTRA_STREAM) ||
                !send.getCharSequenceExtra(Intent.EXTRA_TEXT).isNullOrBlank()

        // First the direct targets, then the apps by their own names, so that renaming one moves nothing;
        // then the order that was set. One without a place in it, a new one, stays behind those that have one.
        private fun targets(context: Context, send: Intent): List<Target> {
            val packages = context.packageManager
            val hidden = SkShareLinks.hidden(context)
            val edits = SkShareLinks.edits(context)
            val collator = Collator.getInstance()

            fun target(pill: SkSharePill, component: ComponentName?): Target {
                val edit = edits[pill.key]
                return Target(pill, edit, pill.icon(context, edit), component)
            }
            val apps = packages.queryIntentActivities(send, PackageManager.MATCH_DEFAULT_ONLY)
                .filter { it.activityInfo.exported && it.activityInfo.packageName != context.packageName }
                .map { it to ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
                .filter { (_, component) -> component.flattenToString() !in hidden }
                .map { (info, component) ->
                    val pill =
                        SkSharePill(component.flattenToString(), info.loadLabel(packages).toString(), { info.loadIcon(packages) })
                    target(pill, component)
                }
                .sortedWith { a, b -> collator.compare(a.pill.name, b.pill.name) }
            val links = if (isForLinks(send)) SkShareLinks.all(context).map { target(linkPill(context, it), null) } else emptyList()
            val places = SkShareLinks.order(context).withIndex().associate { it.value to it.index }
            return (links + apps).sortedBy { places[it.key] ?: Int.MAX_VALUE }
        }
    }
}
