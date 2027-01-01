package org.linphone.shiroikuma.file

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.IOException
import org.linphone.utils.FileUtils

/** What the dialog is asked for. */
enum class SkFileForm { OPEN, OPEN_SEVERAL, DIRECTORY, SAVE }

/**
 * shiroikuma-rindenwa fork — how a place of the app asks for a file or a directory.
 *
 * Every such place goes through one of the contracts here. They are shaped like Android's own, so a
 * call site changes by its contract alone, and they open **our** dialog ([SkFileDialogActivity]).
 * Only where “All files access” is missing do they fall back to Android's picker, so that the action
 * never fails (black-yellow-theme skill, “File dialog — one for every disk operation”).
 *
 * Our dialog answers with `file:` addresses, the picker with `content:` ones. Whoever takes an
 * answer must be ready for both: [localCopy], [directory], [single] and [newFile] are.
 */
object SkFilePick {
    internal const val EXTRA_FORM = "sk_form"
    internal const val EXTRA_PURPOSE = "sk_purpose"
    internal const val EXTRA_KINDS = "sk_kinds"
    internal const val EXTRA_ENDINGS = "sk_endings"
    internal const val EXTRA_START = "sk_start"
    internal const val EXTRA_NAME = "sk_name"

    /**
     * The answer. Plain paths and not addresses: the system throws at a `file:` address in an
     * intent's clip data, even on its way back to our own activity.
     */
    internal const val EXTRA_PATHS = "sk_paths"

    /** Whether the app may read and write every path, which the dialog lives on. */
    fun hasAccess(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()

    private fun ours(
        context: Context,
        form: SkFileForm,
        @StringRes purpose: Int,
        kinds: List<String> = emptyList(),
        endings: List<String> = emptyList(),
        start: String? = null,
        name: String = ""
    ): Intent = Intent(context, SkFileDialogActivity::class.java)
        .putExtra(EXTRA_FORM, form.name)
        .putExtra(EXTRA_PURPOSE, purpose)
        .putExtra(EXTRA_KINDS, kinds.toTypedArray())
        .putExtra(EXTRA_ENDINGS, endings.toTypedArray())
        .putExtra(EXTRA_START, start)
        .putExtra(EXTRA_NAME, name)

    /** Every address an answer holds, ours or the picker's. */
    fun uris(intent: Intent?): List<Uri> {
        intent ?: return emptyList()
        intent.getStringArrayListExtra(EXTRA_PATHS)?.let { paths -> return paths.map { Uri.fromFile(File(it)) } }
        val found = LinkedHashSet<Uri>()
        intent.data?.let { found.add(it) }
        intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { found.add(it) } }
        return found.toList()
    }

    private fun answer(resultCode: Int, intent: Intent?): List<Uri> =
        if (resultCode == android.app.Activity.RESULT_OK) uris(intent) else emptyList()

    /** One file. [endings], where given, says which can be taken; else the kinds that are asked for. */
    class Open(@param:StringRes private val purpose: Int, private val endings: List<String> = emptyList()) :
        ActivityResultContract<Array<String>, Uri?>() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            if (hasAccess()) {
                ours(context, SkFileForm.OPEN, purpose, input.toList(), endings)
            } else {
                ActivityResultContracts.OpenDocument().createIntent(context, input)
            }

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = answer(resultCode, intent).firstOrNull()
    }

    class OpenSeveral(@param:StringRes private val purpose: Int) : ActivityResultContract<Array<String>, List<Uri>>() {
        override fun createIntent(context: Context, input: Array<String>): Intent =
            if (hasAccess()) {
                ours(context, SkFileForm.OPEN_SEVERAL, purpose, input.toList())
            } else {
                ActivityResultContracts.OpenMultipleDocuments().createIntent(context, input)
            }

        override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> = answer(resultCode, intent)
    }

    private fun kindsOf(request: PickVisualMediaRequest): List<String> = when (request.mediaType) {
        ActivityResultContracts.PickVisualMedia.ImageOnly -> listOf("image/*")
        ActivityResultContracts.PickVisualMedia.VideoOnly -> listOf("video/*")
        else -> listOf("image/*", "video/*")
    }

    class Picture(@param:StringRes private val purpose: Int) : ActivityResultContract<PickVisualMediaRequest, Uri?>() {
        override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
            if (hasAccess()) {
                ours(context, SkFileForm.OPEN, purpose, kindsOf(input))
            } else {
                ActivityResultContracts.PickVisualMedia().createIntent(context, input)
            }

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = answer(resultCode, intent).firstOrNull()
    }

    class Pictures(@param:StringRes private val purpose: Int, private val most: Int) :
        ActivityResultContract<PickVisualMediaRequest, List<Uri>>() {
        override fun createIntent(context: Context, input: PickVisualMediaRequest): Intent =
            if (hasAccess()) {
                ours(context, SkFileForm.OPEN_SEVERAL, purpose, kindsOf(input))
            } else {
                ActivityResultContracts.PickMultipleVisualMedia(most).createIntent(context, input)
            }

        override fun parseResult(resultCode: Int, intent: Intent?): List<Uri> = answer(resultCode, intent)
    }

    /** A directory. The input is where to begin — an address of either kind — or null for the last one used. */
    class Directory(@param:StringRes private val purpose: Int) : ActivityResultContract<Uri?, Uri?>() {
        override fun createIntent(context: Context, input: Uri?): Intent =
            if (hasAccess()) {
                ours(context, SkFileForm.DIRECTORY, purpose, start = input?.let { pathOf(it) })
            } else {
                ActivityResultContracts.OpenDocumentTree().createIntent(context, input?.takeIf { it.scheme == "content" })
            }

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = answer(resultCode, intent).firstOrNull()
    }

    /** Where to save. The input is the name the file is offered under. */
    class Save(@param:StringRes private val purpose: Int, private val mime: String) : ActivityResultContract<String, Uri?>() {
        override fun createIntent(context: Context, input: String): Intent = saveIntent(context, input, mime, purpose)

        override fun parseResult(resultCode: Int, intent: Intent?): Uri? = answer(resultCode, intent).firstOrNull()
    }

    /** [Save] for upstream's screens, which still use `startActivityForResult`; read it with [uris]. */
    fun saveIntent(context: Context, name: String, mime: String, @StringRes purpose: Int): Intent =
        if (hasAccess()) {
            ours(context, SkFileForm.SAVE, purpose, name = name)
        } else {
            ActivityResultContracts.CreateDocument(mime).createIntent(context, name)
        }

    /** The path an address stands for; null for a place without one (a provider in the cloud). */
    fun pathOf(uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        val id = runCatching {
            if (DocumentsContract.isTreeUri(uri)) DocumentsContract.getTreeDocumentId(uri) else DocumentsContract.getDocumentId(uri)
        }.getOrNull() ?: return null
        val volume = id.substringBefore(':', "")
        if (volume.isEmpty()) return null
        val root = if (volume == "primary") Environment.getExternalStorageDirectory().path else "/storage/$volume"
        return (root + "/" + id.substringAfter(':')).trimEnd('/')
    }

    /** A directory that was chosen; null when a real path can no longer be written to. */
    fun directory(context: Context, uri: Uri): DocumentFile? =
        if (uri.scheme == "file") {
            uri.path?.takeIf { hasAccess() }?.let { DocumentFile.fromFile(File(it)) }
        } else {
            runCatching { DocumentFile.fromTreeUri(context, uri) }.getOrNull()
        }

    /** A file that was chosen or saved to. */
    fun single(context: Context, uri: Uri): DocumentFile? =
        if (uri.scheme == "file") {
            uri.path?.let {
            DocumentFile.fromFile(File(it))
        }
        } else {
            DocumentFile.fromSingleUri(context, uri)
        }

    /**
     * A new file of exactly this [name]. On a real path `DocumentFile.createFile` would add the ending
     * of the media type to a name that already has it (“….zip.zip”).
     */
    fun newFile(directory: DocumentFile, mime: String, name: String): DocumentFile? {
        val path = directory.uri.takeIf { it.scheme == "file" }?.path ?: return directory.createFile(mime, name)
        val file = File(path, name)
        return try {
            file.createNewFile()
            DocumentFile.fromFile(file)
        } catch (_: IOException) {
            null
        }
    }

    /**
     * Copies a chosen file into the app's own storage, as upstream's `FileUtils.getFilePath` does.
     * That one refuses a `file:` address whose owner is another app — its guard against a sender
     * naming our private files — which is what every file on the shared storage is. An address that
     * came from our own dialog was chosen by hand, so it is copied here.
     */
    suspend fun localCopy(context: Context, uri: Uri, overrideExisting: Boolean): String? {
        if (uri.scheme != "file") return FileUtils.getFilePath(context, uri, overrideExisting)
        val name = uri.path?.let { File(it).name } ?: return null
        val mime = FileUtils.getMimeTypeFromExtension(FileUtils.getExtensionFromFileName(name))
        val target = FileUtils.getFileStoragePath(
            name,
            isImage = FileUtils.getMimeType(mime) == FileUtils.MimeType.Image,
            overrideExisting = overrideExisting
        )
        return if (FileUtils.copyFile(uri, target)) target.absolutePath else null
    }
}
