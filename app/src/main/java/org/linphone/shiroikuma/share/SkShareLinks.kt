package org.linphone.shiroikuma.share

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.content.edit
import java.io.File
import org.json.JSONArray
import org.json.JSONObject
import org.linphone.R
import org.linphone.shiroikuma.SkFlash
import org.linphone.shiroikuma.SkTheme

/**
 * shiroikuma-rindenwa fork — what the share dialog remembers, after 記事's `SkShareLinks`: the order of
 * its pills, the apps hidden from it, and its direct targets — a place inside another app, such as one
 * paired device of 魔法絨毯. The contract between the 白い熊 apps: an app that answers [ACTION_PICK] lets
 * one of its destinations be chosen and gives back an opaque text, which goes with every later share.
 *
 * All of it, and what was changed on a pill in its editor ([Edit]), is kept in the default preferences, so they travel in the export's appearance category.
 */
object SkShareLinks {
    // Both are named in the manifest's queries.
    private const val ACTION_PICK = "shiroikuma.action.PICK_SHARE_DESTINATION"
    private const val ACTION_SEND_TO = "shiroikuma.action.SEND_TO_DESTINATION"
    private const val EXTRA_DESTINATION = "shiroikuma.extra.SHARE_DESTINATION"
    private const val EXTRA_LABEL = "shiroikuma.extra.SHARE_DESTINATION_LABEL"
    private const val EXTRA_ICON = "shiroikuma.extra.SHARE_DESTINATION_ICON"
    private const val EXTRA_PROTECTED = "shiroikuma.extra.SHARE_DESTINATION_PROTECTED"
    private const val META_TEXT = "shiroikuma.share.TEXT"
    private const val PICTURE_MOST_BYTES = 128 * 1024

    // Never rename these: they are in the exports.
    private const val KEY_ORDER = "sk_share_order"
    private const val KEY_LINKS = "sk_share_links"
    private const val KEY_HIDDEN = "sk_share_hidden"
    private const val KEY_EDITS = "sk_share_edits"

    private const val KEPT_MILLIS = 24 * 3600 * 1000L

    /** [name] and [picture] are what the app gave when it was chosen; what 白い熊 changed is an [Edit]. */
    data class Link(
        val app: String,
        val destination: String,
        val name: String,
        /** A small PNG in Base64, encoded by us, kept here so that it travels in the export. */
        val picture: String? = null
    ) {
        val key: String
            get() = "link:$app:$destination"
    }

    /** What was changed on a pill in its editor, only what differs: null means its own. */
    data class Edit(
        val name: String?,
        /** A key of [SkSharePill.GLYPHS]. */
        val icon: String?,
        val color: Int?,
        val colorsFrame: Boolean,
        val colorsText: Boolean,
        /** In the place of [icon]: an app's icon or a picture of one's own ([SkSharePicture]). */
        val picture: String? = null,
        val isAppIcon: Boolean = false
    ) {
        val isChanged: Boolean
            get() = name != null || icon != null || color != null || picture != null
    }

    /** What was chosen in another app. The mark of a protected contact is shown once and not kept. */
    class Picked(val link: Link, val isProtected: Boolean)

    private fun strings(context: Context, key: String): List<String> = runCatching {
        val array = JSONArray(SkTheme.prefs(context).getString(key, "[]"))
        List(array.length()) { array.getString(it) }
    }.getOrDefault(emptyList())

    private fun store(context: Context, key: String, values: List<String>) =
        SkTheme.prefs(context).edit().putString(key, JSONArray(values).toString()).apply()

    fun order(context: Context): List<String> = strings(context, KEY_ORDER)

    fun setOrder(context: Context, order: List<String>) = store(context, KEY_ORDER, order)

    fun hidden(context: Context): List<String> = strings(context, KEY_HIDDEN)

    fun setHidden(context: Context, component: String, hide: Boolean) =
        store(context, KEY_HIDDEN, (hidden(context) - component).let { if (hide) it + component else it })

    /** The edits by the key of their pill. That of an app that is gone stays: it may come back. */
    fun edits(context: Context): Map<String, Edit> = runCatching {
        val json = JSONObject(SkTheme.prefs(context).getString(KEY_EDITS, null) ?: "{}")
        json.keys().asSequence().mapNotNull { key ->
            val edit = json.optJSONObject(key) ?: return@mapNotNull null
            key to Edit(
                edit.optString("name").ifEmpty { null },
                edit.optString("icon").ifEmpty { null },
                if (edit.has("color")) edit.optInt("color") else null,
                edit.optBoolean("frame"),
                edit.optBoolean("text"),
                edit.optString("picture").ifEmpty { null },
                edit.optBoolean("appIcon")
            )
        }.toMap()
    }.getOrDefault(emptyMap())

    fun setEdit(context: Context, key: String, edit: Edit?) =
        SkTheme.prefs(context).edit { putEdits(edits(context) - key + listOfNotNull(edit?.let { key to it })) }

    private fun SharedPreferences.Editor.putEdits(edits: Map<String, Edit>) {
        val json = JSONObject()
        for ((key, edit) in edits) {
            val one = JSONObject()
            // A null leaves its key out.
            one.putOpt("name", edit.name).putOpt("icon", edit.icon).putOpt("color", edit.color)
            if (edit.colorsFrame) one.put("frame", true)
            if (edit.colorsText) one.put("text", true)
            one.putOpt("picture", edit.picture)
            if (edit.picture != null && edit.isAppIcon) one.put("appIcon", true)
            json.put(key, one)
        }
        putString(KEY_EDITS, json.toString())
    }

    fun all(context: Context): List<Link> = runCatching {
        val array = JSONArray(SkTheme.prefs(context).getString(KEY_LINKS, "[]"))
        List(array.length()) { i ->
            array.getJSONObject(i).let {
                Link(it.getString("app"), it.getString("destination"), it.optString("name"), it.optString("picture").ifEmpty { null })
            }
        }
    }.getOrDefault(emptyList())

    private fun SharedPreferences.Editor.putLinks(links: List<Link>) {
        val array = JSONArray()
        for (link in links) {
            array.put(
                JSONObject().put("app", link.app).put("destination", link.destination).put("name", link.name)
                    .putOpt("picture", link.picture)
            )
        }
        putString(KEY_LINKS, array.toString())
    }

    /**
     * Puts [link] in the place of the one with [oldKey], or before all others when that is null. With
     * another destination the key is another one: its place in the order and its edits go along, all in
     * one write. False, with nothing written, when another pill has the destination already.
     */
    fun save(context: Context, oldKey: String?, link: Link, edit: Edit?): Boolean {
        val key = link.key
        val links = all(context).toMutableList()
        if (key != oldKey && links.any { it.key == key }) return false
        val at = links.indexOfFirst { it.key == oldKey }
        if (at >= 0) links[at] = link else links.add(link)
        val order = order(context)
        val newOrder = when (oldKey) {
            null -> listOf(key) + (order - key)
            key -> order
            else -> (order - key).map { if (it == oldKey) key else it }
        }
        val edits = edits(context).filterKeys { it != key && it != oldKey } + listOfNotNull(edit?.let { key to it })
        SkTheme.prefs(context).edit {
            putLinks(links)
            putString(KEY_ORDER, JSONArray(newOrder).toString())
            putEdits(edits)
        }
        return true
    }

    fun remove(context: Context, link: Link) = SkTheme.prefs(context).edit {
        putLinks(all(context).filter { it.key != link.key })
        putString(KEY_ORDER, JSONArray(order(context) - link.key).toString())
        putEdits(edits(context) - link.key)
    }

    // ---------------------------------------------------------------- choosing in another app

    // The picture comes from another app: its size is looked at before it is decoded, and what is kept
    // is encoded anew. One that is not as agreed is left out.
    private fun picture(bytes: ByteArray?): String? {
        if (bytes == null || bytes.isEmpty() || bytes.size > PICTURE_MOST_BYTES) return null
        return runCatching {
            val seen = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, seen)
            val isAsAgreed = seen.outMimeType == "image/png" &&
                seen.outWidth in 1..SkSharePicture.SIZE_PX &&
                seen.outHeight in 1..SkSharePicture.SIZE_PX
            if (!isAsAgreed) return null
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            SkSharePicture.encode(bitmap)
        }.getOrNull()
    }

    /** Opens [app]'s own chooser, with [current] marked in it; [onPicked] only when one was chosen. */
    fun pick(activity: Activity, app: String, current: String?, onPicked: (Picked) -> Unit) {
        val owner = activity as? ComponentActivity ?: return
        var launcher: ActivityResultLauncher<Intent>? = null
        launcher = owner.activityResultRegistry.register(
            "sk_share_pick_" + System.nanoTime(),
            ActivityResultContracts.StartActivityForResult()
        ) { result ->
            launcher?.unregister()
            val data = result.data
            val destination = data?.getStringExtra(EXTRA_DESTINATION)
            if (result.resultCode != Activity.RESULT_OK || destination.isNullOrEmpty()) return@register
            val label = data.getStringExtra(EXTRA_LABEL)?.takeIf { it.isNotBlank() }
            onPicked(
                Picked(
                    Link(
                        app,
                        destination,
                        label ?: activity.getString(R.string.sk_share_unnamed),
                        picture(data.getByteArrayExtra(EXTRA_ICON))
                    ),
                    data.getBooleanExtra(EXTRA_PROTECTED, false)
                )
            )
        }
        val intent = Intent(ACTION_PICK).setPackage(app)
        if (current != null) intent.putExtra(EXTRA_DESTINATION, current)
        try {
            launcher.launch(intent)
        } catch (_: ActivityNotFoundException) {
            launcher.unregister()
            SkFlash.show(activity, R.string.sk_share_app_gone)
        } catch (_: SecurityException) {
            launcher.unregister()
            SkFlash.show(activity, R.string.sk_share_app_gone)
        }
    }

    /** The apps that have places of their own to offer: package and name. */
    fun offering(context: Context): Map<String, String> {
        val packages = context.packageManager
        return packages.queryIntentActivities(Intent(ACTION_PICK), PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo.exported && it.activityInfo.packageName != context.packageName }
            .associate { it.activityInfo.packageName to it.activityInfo.applicationInfo.loadLabel(packages).toString() }
    }

    /**
     * The intent that hands the text of [send] to the target as it is; null when its app does not say
     * that it takes text without a file. The type of its intent filter does not tell.
     */
    fun sendingText(context: Context, link: Link, send: Intent): Intent? {
        val text = send.getCharSequenceExtra(Intent.EXTRA_TEXT) ?: return null
        val intent = Intent(ACTION_SEND_TO).setPackage(link.app).setType(send.type ?: "text/plain")
        val taker = context.packageManager
            .queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY or PackageManager.GET_META_DATA)
            .firstOrNull { it.activityInfo.exported && it.activityInfo.metaData?.getBoolean(META_TEXT) == true } ?: return null
        intent.component = ComponentName(taker.activityInfo.packageName, taker.activityInfo.name)
        intent.putExtra(EXTRA_DESTINATION, link.destination).putExtra(Intent.EXTRA_TEXT, text)
        send.getStringExtra(Intent.EXTRA_SUBJECT)?.let { intent.putExtra(Intent.EXTRA_SUBJECT, it) }
        return intent
    }

    /** The intent that sends [files] to the target at once; null when its app is gone. */
    fun sending(context: Context, link: Link, files: List<Uri>, type: String): Intent? {
        // First the app's own small dialog over our screen, else its ordinary share.
        val share = if (files.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND
        for (action in listOf(ACTION_SEND_TO, share)) {
            val intent = Intent(action).setPackage(link.app).setType(type)
            val taker = context.packageManager.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
                .firstOrNull { it.activityInfo.exported } ?: continue
            intent.component = ComponentName(taker.activityInfo.packageName, taker.activityInfo.name)
            intent.putExtra(EXTRA_DESTINATION, link.destination)
            if (files.size > 1) {
                intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(files))
            } else {
                intent.putExtra(Intent.EXTRA_STREAM, files.first())
            }
            // The system fills the clip data for its own send actions only, and the right to read
            // goes by the clip data.
            intent.clipData = ClipData.newRawUri("", files.first()).apply {
                files.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
            return intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return null
    }

    /** A text on its way to a target that takes files only; those of earlier days are cleared away. */
    fun textFile(context: Context, title: String?, text: String): Uri {
        val root = File(context.cacheDir, "sk_share")
        val now = System.currentTimeMillis()
        root.listFiles()?.filter { now - it.lastModified() > KEPT_MILLIS }?.forEach { it.deleteRecursively() }
        val directory = File(root, now.toString()).apply { mkdirs() }
        val name = title.orEmpty().replace(Regex("[/\\\\:*?\"<>|\\p{Cntrl}]"), " ").trim().take(60)
        val file = File(directory, name.ifEmpty { context.getString(R.string.app_name) } + ".txt")
        file.writeText(text)
        return FileProvider.getUriForFile(context, context.getString(R.string.file_provider), file)
    }
}
