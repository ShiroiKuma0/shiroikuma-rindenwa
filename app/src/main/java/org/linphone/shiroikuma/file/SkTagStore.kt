package org.linphone.shiroikuma.file

import android.content.Context
import java.io.File
import org.linphone.shiroikuma.SkTheme

/**
 * shiroikuma-rindenwa fork — the tag list the file dialog's search reads: an Org file whose path is a
 * setting on the 臨電話 UI page. Every sister app reads the same file. It is only read here.
 */
object SkTagStore {
    private const val KEY_PATH = "sk_tag_list_path"

    private var cached: List<SkTag> = emptyList()
    private var cachedOf = ""

    fun path(context: Context): String = SkTheme.prefs(context).getString(KEY_PATH, null).orEmpty()

    fun setPath(context: Context, path: String) {
        SkTheme.prefs(context).edit().putString(KEY_PATH, path).apply()
    }

    /** The tags of the list; read again when the file has changed. Empty without a file. */
    @Synchronized
    fun tags(context: Context): List<SkTag> {
        val path = path(context)
        if (path.isEmpty()) return emptyList()
        val file = File(path)
        val state = "$path|${file.length()}|${file.lastModified()}"
        if (state != cachedOf) {
            cached = runCatching { SkTagList.parse(file.readText()) }.getOrDefault(emptyList())
            cachedOf = state
        }
        return cached
    }
}
