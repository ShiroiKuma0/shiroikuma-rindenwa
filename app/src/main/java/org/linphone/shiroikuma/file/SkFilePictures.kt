package org.linphone.shiroikuma.file

import android.content.Context
import android.graphics.Bitmap
import android.media.ThumbnailUtils
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import android.widget.ImageView
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.util.concurrent.Executors

/**
 * shiroikuma-rindenwa fork — the small pictures of the file dialog's tiles: a picture or a video as it
 * looks, a package by its icon. Made off the main thread, only for the tiles on the screen, and kept in
 * memory while the app runs.
 */
object SkFilePictures {
    private const val EDGE = 360
    private const val KEPT_BYTES = 24 * 1024 * 1024

    private val kept = object : LruCache<String, Bitmap>(KEPT_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }
    private val workers = Executors.newFixedThreadPool(3)
    private val main = Handler(Looper.getMainLooper())

    /** Shows the picture of [entry] in [view], now or when it is made; [shown] tells when. */
    fun show(entry: SkFileEntry, view: ImageView, shown: () -> Unit) {
        view.setImageDrawable(null)
        view.tag = null
        val kind = SkFileKind.of(entry.name)
        if (entry.isDirectory || (kind != SkFileKind.PICTURE && kind != SkFileKind.VIDEO && kind != SkFileKind.PACKAGE)) return
        val key = "${entry.path}|${entry.modified}|${entry.size}"
        kept[key]?.let {
            view.setImageBitmap(it)
            shown()
            return
        }
        view.tag = key
        val context = view.context.applicationContext
        workers.execute {
            // The tile may have been given to another file while this one waited.
            if (view.tag != key) return@execute
            val made = make(context, entry, kind) ?: return@execute
            kept.put(key, made)
            main.post {
                if (view.tag == key) {
                    view.setImageBitmap(made)
                    shown()
                }
            }
        }
    }

    private fun make(context: Context, entry: SkFileEntry, kind: SkFileKind): Bitmap? = try {
        val file = File(entry.path)
        val size = Size(EDGE, EDGE)
        when {
            Build.VERSION.SDK_INT < Build.VERSION_CODES.Q -> null
            kind == SkFileKind.PICTURE -> ThumbnailUtils.createImageThumbnail(file, size, null)
            kind == SkFileKind.VIDEO -> ThumbnailUtils.createVideoThumbnail(file, size, null)
            else -> context.packageManager.getPackageArchiveInfo(entry.path, 0)?.applicationInfo?.let {
                it.sourceDir = entry.path
                it.publicSourceDir = entry.path
                it.loadIcon(context.packageManager).toBitmap(EDGE / 2, EDGE / 2)
            }
        }
    } catch (_: Throwable) {
        // A broken file keeps the icon of its kind.
        null
    }
}
