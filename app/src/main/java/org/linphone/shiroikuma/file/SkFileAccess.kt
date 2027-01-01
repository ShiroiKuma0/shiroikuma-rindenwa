package org.linphone.shiroikuma.file

import android.app.Activity
import android.app.KeyguardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.annotation.UiThread
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.R
import org.linphone.shiroikuma.SkConfirmDialog
import org.linphone.shiroikuma.SkFlash
import org.linphone.shiroikuma.SkRinger
import org.linphone.shiroikuma.SkStartup

/**
 * shiroikuma-rindenwa fork — “All files access”, asked for at the start.
 *
 * 白い熊, 2026-12-31, for all apps: “this should be checked on app's start - and if not granted, the app
 * should request it right there.” Every start by hand checks it, once; “Not now” holds until the next
 * start, and the file dialog goes on with Android's picker meanwhile. It never comes over a call, the
 * lock screen, the first-run page, another request, or what another app shared or asked to open.
 */
object SkFileAccess {
    private var isAsked = false
    private var isByHand = false

    val isGranted: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.R || Environment.isExternalStorageManager()

    /** What brought the main screen up; [isStart] when the screen is new, not only back in front. */
    @UiThread
    fun cameBy(intent: Intent?, isStart: Boolean) {
        if (isStart) isAsked = false
        isByHand = intent != null && intent.action == Intent.ACTION_MAIN && intent.type == null && intent.data == null
    }

    /** From the main screen, whenever it stands in front and no other request does. */
    @UiThread
    fun askOnce(activity: Activity) {
        if (isGranted || isAsked || !isByHand) return
        coreContext.postOnCoreThread { core ->
            // Without an account the first-run page is on its way.
            val isFree = core.callsNb == 0 && (core.accountList.isNotEmpty() || SkStartup.assistantSkipped(activity))
            if (isFree) coreContext.postOnMainThread { ask(activity) }
        }
    }

    private fun ask(activity: Activity) {
        val isInFront = (activity as? LifecycleOwner)?.lifecycle?.currentState?.isAtLeast(Lifecycle.State.RESUMED) == true
        if (isGranted || isAsked || !isByHand || !isInFront || activity.isFinishing) return
        if (activity.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true) return
        if (SkRinger.inCallAudio(activity)) return
        isAsked = true
        SkConfirmDialog(
            activity,
            activity.getString(R.string.sk_file_access_title),
            activity.getString(R.string.sk_file_access_message),
            activity.getString(R.string.sk_file_access_grant),
            cancelLabel = activity.getString(R.string.sk_file_access_later)
        ) { openSettings(activity) }
    }

    /** Android's own page with the switch for this app; there is no shorter way to this access. */
    fun openSettings(activity: Activity) {
        try {
            activity.startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.fromParts("package", activity.packageName, null)
                )
            )
        } catch (_: Exception) {
            try {
                activity.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (e: Exception) {
                SkFlash.show(activity, e.message ?: e.toString())
            }
        }
    }
}
