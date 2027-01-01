package org.linphone.shiroikuma.share

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.util.Base64
import androidx.core.graphics.createBitmap
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * shiroikuma-rindenwa fork — the small pictures a share pill can wear: the icon of any app, the middle
 * square of a picture of 白い熊's own, or what a destination came with. Each is kept with the pill as a
 * PNG of 96 × 96 px at most, in Base64, so that it stays when the app or the picture is gone and travels
 * in the export. After 書類管理's `SkSharePicture`.
 */
internal object SkSharePicture {
    const val SIZE_PX = 96

    fun encode(bitmap: Bitmap): String {
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        return Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }

    fun decode(context: Context, picture: String): Drawable? = runCatching {
        val bytes = Base64.decode(picture, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { BitmapDrawable(context.resources, it) }
    }.getOrNull()

    fun ofIcon(icon: Drawable): String {
        val bitmap = createBitmap(SIZE_PX, SIZE_PX)
        icon.setBounds(0, 0, SIZE_PX, SIZE_PX)
        icon.draw(Canvas(bitmap))
        return encode(bitmap)
    }

    /**
     * Reads the file, so not on the main thread. Null when it is no picture we can read. The decoder
     * turns a photo the right way up by itself, and never holds it whole for a small square.
     */
    fun ofFile(context: Context, uri: Uri): String? = try {
        val path = uri.path
        val source = if (uri.scheme == ContentResolver.SCHEME_FILE && path != null) {
            ImageDecoder.createSource(File(path))
        } else {
            ImageDecoder.createSource(context.contentResolver, uri)
        }
        val small = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = SIZE_PX.toFloat() / minOf(info.size.width, info.size.height)
            decoder.setTargetSize(
                maxOf(SIZE_PX, Math.round(info.size.width * scale)),
                maxOf(SIZE_PX, Math.round(info.size.height * scale))
            )
        }
        val square = Bitmap.createBitmap(small, (small.width - SIZE_PX) / 2, (small.height - SIZE_PX) / 2, SIZE_PX, SIZE_PX)
        encode(square)
    } catch (_: Exception) {
        null
    } catch (_: OutOfMemoryError) {
        null
    }
}
