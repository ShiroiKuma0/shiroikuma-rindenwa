package org.linphone.shiroikuma

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.databinding.BindingAdapter
import coil3.dispose
import coil3.load
import coil3.request.ImageRequest
import coil3.request.crossfade

/** Large enough for the unfolded screen, small enough for a camera's own photo. */
private const val MAX_PICTURE_PX = 2048

/**
 * shiroikuma-rindenwa fork — the other party's picture on a call screen, shown **whole** (白い熊,
 * 2026-11-26): no circle, no crop, no transformation. [SkCallScreenLayout] places it by its own
 * proportions, [SkPosterView] lets its edges fade.
 *
 * A caller without a picture — or one whose picture cannot be read — gets the round stand-in
 * instead: the sibling tagged `sk_picture_fallback`.
 *
 * The picture is loaded at a size of its own and not at the view's: the same view is small on the
 * folded screen and large on the unfolded one.
 */
@BindingAdapter("skWholePicture")
fun bindSkWholePicture(view: ImageView, path: String?) {
    val fallback = (view.parent as? ViewGroup)?.findViewWithTag<View>("sk_picture_fallback")

    fun show(picture: Boolean) {
        view.visibility = if (picture) View.VISIBLE else View.INVISIBLE
        fallback?.visibility = if (picture) View.INVISIBLE else View.VISIBLE
        view.requestLayout()
    }

    if (path.isNullOrEmpty() || path == "null") {
        view.dispose()
        view.setImageDrawable(null)
        show(false)
        return
    }
    view.load(path) {
        size(MAX_PICTURE_PX, MAX_PICTURE_PX)
        crossfade(false)
        listener(object : ImageRequest.Listener {
            override fun onSuccess(request: ImageRequest, result: coil3.request.SuccessResult) = show(true)

            override fun onError(request: ImageRequest, result: coil3.request.ErrorResult) = show(false)
        })
    }
}

/**
 * The font, weight and size of a line of the call screen, from its slot on the 臨電話 UI page:
 * `name`, `number` or `status` (the running time included).
 */
@BindingAdapter("skCallFont")
fun bindSkCallFont(view: TextView, line: String?) {
    val slot = when (line) {
        "name" -> SkSlot.CALL_NAME
        "number" -> SkSlot.CALL_NUMBER
        "status" -> SkSlot.CALL_STATUS
        else -> return
    }
    SkFonts.applyFont(view, slot)
    // The name stands over the faded end of the picture: a glow of the ground keeps it readable.
    if (slot == SkSlot.CALL_NAME) {
        view.setShadowLayer(14f, 0f, 0f, SkRoles.color(view.context, "sk_call_background"))
    }
}

/** The size of a round button of the call screens, settable: `decision`, `control` or `small`. */
@BindingAdapter("skCallButton")
fun bindSkCallButton(view: View, kind: String?) {
    val dimen = when (kind) {
        "decision" -> SkDimen.CALL_DECISION_SIZE
        "control" -> SkDimen.CALL_CONTROL_SIZE
        "small" -> SkDimen.CALL_SMALL_SIZE
        else -> return
    }
    val size = SkTheme.dimenPx(view.context, dimen)
    view.layoutParams = view.layoutParams.apply {
        width = size
        height = size
    }
    if (view is ImageView) {
        val padding = size * 27 / 100
        view.setPadding(padding, padding, padding, padding)
    }
}

/** The flag of a foreign caller's country ([SkFlags]); gone when there is none. */
@BindingAdapter("skFlag")
fun bindSkFlag(view: ImageView, flag: Int?) {
    view.visibility = if (flag == null || flag == 0) android.view.View.GONE else android.view.View.VISIBLE
    if (flag != null && flag != 0) view.setImageResource(flag)
}

/** This app's own launcher icon, in its own colours: which app a call has come in through. */
@BindingAdapter("skAppIcon")
fun bindSkAppIcon(view: ImageView, show: Boolean) {
    if (show) view.setImageDrawable(view.context.applicationInfo.loadIcon(view.context.packageManager))
}
