package org.linphone.shiroikuma.share

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.appcompat.content.res.AppCompatResources
import org.linphone.R
import org.linphone.shiroikuma.SkRoles

/**
 * shiroikuma-rindenwa fork — how a pill of the share dialog looks: what it is by itself, put together
 * with what was changed on it in its editor ([SkShareLinks.Edit]). After 書類管理's `SkSharePill`; the
 * dialog and the editor's preview both draw from here.
 *
 * A colour changes the glyph only, unless the frame and the text were switched on too. An app's own
 * icon and the picture a destination came with are never tinted. The small app icon at the lower right
 * says where the item goes, wherever something else than that icon is shown.
 */
class SkSharePill(
    /** Under which its place in the order, its edits and whether it is hidden are kept. */
    val key: String,
    /** The name without any change; the first order of the list goes by it. */
    val name: String,
    /** The icon of the app behind it; null when the app is gone. */
    val appIcon: () -> Drawable?,
    /** For a direct target only. */
    val link: SkShareLinks.Link? = null
) {
    fun shownName(edit: SkShareLinks.Edit?): String = edit?.name ?: name

    fun icon(context: Context, edit: SkShareLinks.Edit?): Drawable {
        val app = appIcon()
        val chosen = edit?.picture?.let { SkSharePicture.decode(context, it) }
            ?: glyphRes(edit?.icon)?.let { glyph(context, it, edit?.color) }
            ?: given(context)
        // Nothing to add where the icon is the app's own already.
        if (app == null || chosen == null) return chosen ?: own(context, app)
        return Badged(chosen, app.constantState?.newDrawable()?.mutate() ?: app, SkRoles.color(context, "dialog_ground"))
    }

    /** The first icon the editor offers. */
    fun ownIcon(context: Context): Drawable = given(context) ?: own(context, appIcon())

    private fun own(context: Context, app: Drawable?): Drawable = app ?: glyph(context, R.drawable.share_network, null)

    /** The picture the destination came with. */
    private fun given(context: Context): Drawable? = link?.picture?.let { SkSharePicture.decode(context, it) }

    fun frameColor(context: Context, edit: SkShareLinks.Edit?): Int =
        edit?.color?.takeIf { edit.colorsFrame } ?: SkRoles.color(context, "menu_frame")

    fun textColor(context: Context, edit: SkShareLinks.Edit?): Int =
        edit?.color?.takeIf { edit.colorsText } ?: SkRoles.color(context, "menu_label")

    /** An icon with the small icon of an app at its lower right, on a disc of the ground. */
    private class Badged(private val base: Drawable, private val app: Drawable, ground: Int) : Drawable() {
        private val disc = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ground }

        override fun draw(canvas: Canvas) {
            val size = minOf(bounds.width(), bounds.height())
            if (size <= 0) return
            // A little smaller than the bounds, so that the small one can stand out of it.
            val large = Math.round(size * 0.86f)
            base.setBounds(bounds.left, bounds.top, bounds.left + large, bounds.top + large)
            base.draw(canvas)
            val wide = size * 0.54f
            val left = bounds.left + size - wide
            val top = bounds.top + size - wide
            canvas.drawCircle(left + wide / 2, top + wide / 2, wide / 2, disc)
            val inset = wide * 0.08f
            app.setBounds(
                Math.round(left + inset),
                Math.round(top + inset),
                Math.round(left + wide - inset),
                Math.round(top + wide - inset)
            )
            app.draw(canvas)
        }

        override fun setAlpha(alpha: Int) {
            base.alpha = alpha
            app.alpha = alpha
            disc.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) = Unit

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    companion object {
        /** The glyphs, with the keys they have in every sister app: they are in the exports, never rename one. */
        val GLYPHS: List<Pair<String, Int>> = listOf(
            "folder" to R.drawable.sk_ic_directory,
            "move" to R.drawable.sk_ic_q_move,
            "send" to R.drawable.sk_ic_q_send,
            "terminal" to R.drawable.sk_ic_q_terminal,
            "movie" to R.drawable.sk_ic_q_movie,
            "video" to R.drawable.sk_ic_q_video,
            "image" to R.drawable.sk_ic_q_image,
            "camera" to R.drawable.sk_ic_q_camera,
            "audio" to R.drawable.sk_ic_q_audio,
            "book" to R.drawable.sk_ic_q_book,
            "document" to R.drawable.sk_ic_q_document,
            "archive" to R.drawable.sk_ic_archive,
            "android" to R.drawable.sk_ic_q_android,
            "download" to R.drawable.sk_ic_q_download,
            "cloud" to R.drawable.sk_ic_q_cloud,
            "computer" to R.drawable.sk_ic_q_computer,
            "sd" to R.drawable.sk_ic_q_sd,
            "lock" to R.drawable.sk_ic_q_lock,
            "home" to R.drawable.sk_ic_q_home,
            "work" to R.drawable.sk_ic_q_work,
            "star" to R.drawable.sk_ic_q_star,
            "heart" to R.drawable.sk_ic_q_heart,
            "bookmark" to R.drawable.sk_ic_bookmark,
            "person" to R.drawable.sk_ic_q_person,
            "bolt" to R.drawable.sk_ic_q_bolt
        )

        /** The swatches on offer: values to choose from, not colours of the interface, hence no roles. */
        val COLORS: List<Int> = listOf(
            0xFF3399FF, 0xFFFFFF00, 0xFF8C8C00, 0xFFFF2222, 0xFFFF8800, 0xFF33DD33, 0xFF00DDEE, 0xFFFFFFFF
        ).map { it.toInt() }

        // One that another version knows and this one does not: the own icon stands.
        private fun glyphRes(key: String?): Int? = GLYPHS.firstOrNull { it.first == key }?.second

        /** The colour of a glyph with “Own colours”. */
        fun glyphColor(context: Context): Int = SkRoles.color(context, "menu_label")

        fun glyph(context: Context, @DrawableRes res: Int, color: Int?): Drawable =
            AppCompatResources.getDrawable(context, res)!!.mutate().apply { setTint(color ?: glyphColor(context)) }
    }
}
