package org.linphone.shiroikuma.file

import android.content.Context
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.webkit.MimeTypeMap
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import java.io.File
import java.util.Locale
import org.linphone.R
import org.linphone.shiroikuma.SkTheme

// shiroikuma-rindenwa fork — the file dialog's side of the disk: entries, their kinds and order, the
// storages, and what the dialog remembers. Nothing here draws.

/** The icon of a file, by what its name ends in. */
enum class SkFileKind(@param:DrawableRes val icon: Int, vararg val endings: String) {
    PICTURE(R.drawable.file_image, "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif", "avif", "svg"),
    VIDEO(R.drawable.file_video, "mp4", "mkv", "webm", "mov", "avi", "3gp", "m4v", "ts"),
    SOUND(R.drawable.file_audio, "mp3", "flac", "ogg", "opus", "m4a", "wav", "aac", "wma", "amr", "mka"),
    PACKAGE(R.drawable.sk_ic_q_android, "apk", "apks", "apkm", "xapk"),
    ARCHIVE(R.drawable.sk_ic_archive, "zip", "7z", "rar", "tar", "gz", "xz", "bz2", "zst", "tgz"),
    PDF(R.drawable.file_pdf, "pdf"),
    FONT(R.drawable.sk_ic_text, "ttf", "otf", "ttc", "woff", "woff2"),
    TEXT(
        R.drawable.file_text,
        "txt", "md", "org", "json", "xml", "html", "htm", "csv", "tsv", "yaml", "yml", "ini", "conf", "srt", "log",
        "doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "epub"
    ),
    OTHER(R.drawable.file);

    companion object {
        private val BY_ENDING: Map<String, SkFileKind> =
            entries.flatMap { kind -> kind.endings.map { it to kind } }.toMap()

        fun of(name: String): SkFileKind = BY_ENDING[ending(name)] ?: OTHER

        fun ending(name: String): String = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
    }
}

/** The kinds a search can be narrowed to. The names are stored in pins: never rename one. */
enum class SkFindKind(@param:StringRes val label: Int, @param:DrawableRes val icon: Int, val role: String) {
    PICTURES(R.string.sk_fd_kind_pictures, R.drawable.file_image, "file_kind_pictures"),
    VIDEOS(R.string.sk_fd_kind_videos, R.drawable.file_video, "file_kind_videos"),
    AUDIO(R.string.sk_fd_kind_audio, R.drawable.file_audio, "file_kind_audio"),
    DOCUMENTS(R.string.sk_fd_kind_documents, R.drawable.file_text, "file_kind_documents"),
    ARCHIVES(R.string.sk_fd_kind_archives, R.drawable.sk_ic_archive, "file_kind_archives"),
    APPS(R.string.sk_fd_kind_apps, R.drawable.sk_ic_q_android, "file_kind_apps"),
    DIRECTORIES(R.string.sk_fd_kind_directories, R.drawable.sk_ic_directory, "file_icon_directory"),
    OTHER(R.string.sk_fd_kind_other, R.drawable.file, "file_kind_other");

    companion object {
        fun of(entry: SkFileEntry): SkFindKind = if (entry.isDirectory) {
            DIRECTORIES
        } else {
            when (SkFileKind.of(entry.name)) {
                SkFileKind.PICTURE -> PICTURES
                SkFileKind.VIDEO -> VIDEOS
                SkFileKind.SOUND -> AUDIO
                SkFileKind.PDF, SkFileKind.TEXT -> DOCUMENTS
                SkFileKind.ARCHIVE -> ARCHIVES
                SkFileKind.PACKAGE -> APPS
                else -> OTHER
            }
        }
    }
}

/** One file or directory. */
data class SkFileEntry(val path: String, val name: String, val isDirectory: Boolean, val modified: Long, val size: Long)

/** A line of the list: an entry, or — in what a search found — the heading of one directory. */
data class SkFileRow(val entry: SkFileEntry?, val directory: String, val label: String = "", val count: Int = 0)

enum class SkFileLook(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    COLUMNS(R.string.sk_fd_look_columns, R.drawable.sk_ic_look_columns),
    ONE_COLUMN(R.string.sk_fd_look_one_column, R.drawable.sk_ic_look_list),
    COMPACT(R.string.sk_fd_look_compact, R.drawable.sk_ic_look_compact),
    TILES(R.string.sk_fd_look_tiles, R.drawable.sk_ic_look_tiles),
    LARGE_TILES(R.string.sk_fd_look_large_tiles, R.drawable.sk_ic_look_large_tiles);

    val isTiles: Boolean
        get() = this == TILES || this == LARGE_TILES
}

/** The order of the list; directories always come first. */
enum class SkFileOrder(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    NAME(R.string.sk_fd_order_name, R.drawable.sk_ic_order_name),
    NEWEST(R.string.sk_fd_order_newest, R.drawable.sk_ic_order_newest),
    LARGEST(R.string.sk_fd_order_largest, R.drawable.sk_ic_order_size),
    KIND(R.string.sk_fd_order_kind, R.drawable.sk_ic_order_kind);

    val comparator: Comparator<SkFileEntry>
        get() {
            val byName = compareBy<SkFileEntry, String>(String.CASE_INSENSITIVE_ORDER) { it.name }
            val within = when (this) {
                NAME -> byName
                NEWEST -> compareByDescending<SkFileEntry> { it.modified }.then(byName)
                LARGEST -> compareByDescending<SkFileEntry> { it.size }.then(byName)
                KIND -> compareBy<SkFileEntry> { if (it.isDirectory) "" else SkFileKind.ending(it.name) }.then(byName)
            }
            return compareBy<SkFileEntry> { !it.isDirectory }.then(within)
        }
}

/** The uses whose look is remembered separately. The names are stored: never rename one. */
enum class SkFileUse { DIRECTORY, OPEN, PICTURES, SAVE }

/** A place to jump to. */
class SkFilePlace(val path: String, val name: String)

object SkFiles {
    // The look, the order and the hidden ones travel in the export's appearance category.
    private const val KEY_ORDER = "sk_file_dialog_order"
    private const val KEY_HIDDEN = "sk_file_dialog_hidden"
    private const val KEY_LOOK = "sk_file_dialog_look_"

    // The directories used last are of this phone alone and stay out of it.
    private const val PREFS_USED = "sk_file_dialog"
    private const val KEY_USED = "used"
    private const val USED_MOST = 6

    val internal: String
        get() = Environment.getExternalStorageDirectory().path

    fun read(directory: File): List<SkFileEntry>? = directory.listFiles()?.map {
        val isDirectory = it.isDirectory
        SkFileEntry(it.path, it.name, isDirectory, it.lastModified(), if (isDirectory) 0 else it.length())
    }

    fun rows(entries: List<SkFileEntry>, order: SkFileOrder, hidden: Boolean): List<SkFileRow> =
        entries.filter { hidden || !it.name.startsWith(".") }.sortedWith(order.comparator).map { SkFileRow(it, it.path) }

    /** What a search found, grouped by directory: each heading, then its entries. */
    fun grouped(entries: List<SkFileEntry>, order: SkFileOrder, root: String): List<SkFileRow> =
        entries.groupBy { it.path.substringBeforeLast('/') }
            .map { (directory, found) ->
                val below = directory.removePrefix(root).trim('/')
                val label = if (below.isEmpty()) "/" else below.split('/').joinToString(" ") { "/ $it" }
                SkFileRow(null, directory, label, found.size) to found
            }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.first.label })
            .flatMap { (heading, found) ->
                listOf(heading) + found.sortedWith(order.comparator).map { SkFileRow(it, it.path) }
            }

    /** Total and free bytes of the storage that holds [directory]. */
    fun storage(directory: File): Pair<Long, Long>? =
        runCatching { StatFs(directory.path).let { it.totalBytes to it.availableBytes } }.getOrNull()?.takeIf { it.first > 0 }

    /** A size in the unit that keeps it short: “58.60 GB”. */
    fun size(bytes: Long): String {
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var value = bytes.coerceAtLeast(0).toDouble()
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return if (unit == 0) "${bytes.coerceAtLeast(0)} B" else String.format(Locale.ROOT, "%.2f %s", value, units[unit])
    }

    /** Where the steps of [path] begin: the phone's own storage, a card or stick, or the very top. */
    fun rootOf(path: String): String {
        val own = internal
        if (path == own || path.startsWith("$own/")) return own
        val volume = Regex("^/storage/[^/]+").find(path)?.value
        return if (volume != null && volume != "/storage/emulated") volume else "/"
    }

    /** The name of a storage; its path where it has none. */
    fun rootName(context: Context, root: String): String =
        if (root == internal) {
            context.getString(R.string.sk_fd_internal_storage)
        } else {
            storages(context).firstOrNull {
            it.path == root
        }?.name ?: root
        }

    /** A path as it is typed or pasted, made plain. */
    fun typed(text: String): String {
        val path = text.trim().removePrefix("file://").let { if (it.length > 1) it.trimEnd('/') else it }
        return if (path == "/sdcard" || path.startsWith("/sdcard/")) internal + path.removePrefix("/sdcard") else path
    }

    /** [start], or the nearest directory above it that exists; never the very top. */
    fun startIn(start: String?): File {
        var at: File? = start?.takeIf { it.isNotEmpty() }?.let { File(typed(it)) }
        while (at != null && !at.isDirectory) at = at.parentFile
        return at?.takeIf { it.path != "/" && it.canRead() } ?: File(internal)
    }

    fun isName(name: String): Boolean = name.isNotBlank() && '/' !in name && name.trim() != "." && name.trim() != ".."

    fun isPictures(kinds: List<String>): Boolean =
        kinds.isNotEmpty() && kinds.all { it.startsWith("image/") || it.startsWith("video/") }

    /** Whether a file can be taken: by its ending where [endings] are given, else by the asked [kinds]. */
    fun fits(name: String, kinds: List<String>, endings: List<String>): Boolean {
        val ending = SkFileKind.ending(name)
        if (endings.isNotEmpty()) return ending in endings
        if (kinds.isEmpty() || "*/*" in kinds) return true
        if (isPictures(kinds)) {
            val kind = SkFileKind.of(name)
            if (kind == SkFileKind.PICTURE && kinds.any { it == "image/*" }) return true
            if (kind == SkFileKind.VIDEO && kinds.any { it == "video/*" }) return true
        }
        // A kind that is not known is held back only where pictures are asked for.
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ending) ?: return !isPictures(kinds)
        return kinds.any { it == mime || (it.endsWith("/*") && mime.startsWith(it.dropLast(1))) }
    }

    /** The storages that are in the phone: its own first, then a card, a stick. */
    fun storages(context: Context): List<SkFilePlace> {
        val found = runCatching {
            context.getSystemService(StorageManager::class.java).storageVolumes.mapNotNull { volume ->
                val mounted = volume.state == Environment.MEDIA_MOUNTED || volume.state == Environment.MEDIA_MOUNTED_READ_ONLY
                val path = when {
                    volume.isPrimary -> internal
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> volume.directory?.path
                    else -> volume.uuid?.let { "/storage/$it" }
                }
                when {
                    !mounted || path == null -> null
                    volume.isPrimary -> SkFilePlace(path, context.getString(R.string.sk_fd_internal_storage))
                    else -> SkFilePlace(path, volume.getDescription(context) ?: path)
                }
            }
        }.getOrDefault(emptyList())
        return found.ifEmpty { listOf(SkFilePlace(internal, context.getString(R.string.sk_fd_internal_storage))) }
    }

    fun order(context: Context): SkFileOrder =
        SkTheme.prefs(context).getString(KEY_ORDER, null).let { kept -> SkFileOrder.entries.firstOrNull { it.name == kept } }
            ?: SkFileOrder.NAME

    fun setOrder(context: Context, order: SkFileOrder) =
        SkTheme.prefs(context).edit().putString(KEY_ORDER, order.name).apply()

    fun hidden(context: Context): Boolean = SkTheme.prefs(context).getBoolean(KEY_HIDDEN, false)

    fun setHidden(context: Context, shown: Boolean) =
        SkTheme.prefs(context).edit().putBoolean(KEY_HIDDEN, shown).apply()

    fun look(context: Context, use: SkFileUse): SkFileLook =
        SkTheme.prefs(context).getString(KEY_LOOK + use.name, null).let { kept ->
            SkFileLook.entries.firstOrNull {
            it.name == kept
        }
        }
            ?: if (use == SkFileUse.PICTURES) SkFileLook.TILES else SkFileLook.COLUMNS

    fun setLook(context: Context, use: SkFileUse, look: SkFileLook) =
        SkTheme.prefs(context).edit().putString(KEY_LOOK + use.name, look.name).apply()

    private fun usedPrefs(context: Context) = context.getSharedPreferences(PREFS_USED, Context.MODE_PRIVATE)

    /** The directories the dialog was finished in, the newest first, without those that are gone. */
    fun used(context: Context): List<String> =
        usedPrefs(context).getString(KEY_USED, null).orEmpty().split('\n').filter { it.isNotEmpty() && File(it).isDirectory }

    fun addUsed(context: Context, directory: String) {
        val before = usedPrefs(context).getString(KEY_USED, null).orEmpty().split('\n')
        // One more than is shown, for the one that is open is left out of the menu.
        val all = (listOf(directory) + before.filter { it.isNotEmpty() && it != directory }).take(USED_MOST + 1)
        usedPrefs(context).edit().putString(KEY_USED, all.joinToString("\n")).apply()
    }

    fun usedForMenu(context: Context, here: String): List<String> = used(context).filter { it != here }.take(USED_MOST)
}
