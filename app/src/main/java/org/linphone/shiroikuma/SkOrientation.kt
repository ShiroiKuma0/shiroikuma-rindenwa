package org.linphone.shiroikuma

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.ActivityInfo
import android.os.Bundle

/**
 * The app's screen orientation (白い熊, 2026-12-15: “I want the orientation fixed to portrait —
 * settable in UI.”). On by default: every activity of the app stands upright, whatever way the
 * phone is held. Off: each activity does what upstream declared (most follow the phone).
 *
 * One switch, “Portrait only”, in the 画面 / Screen section of the 臨電話 UI page. The key starts
 * with `sk_`, so it lives in the default preferences and travels in the export's appearance
 * category. **Never rename the key.**
 *
 * Applied by one set of activity callbacks, registered in `LinphoneApplication.onCreate`: at the
 * creation of every activity, and again whenever one comes to the front, so a change made on the
 * UI page reaches the activities behind it when they are next shown.
 */
object SkOrientation {
    private const val KEY = "sk_portrait_only"

    fun portraitOnly(context: Context): Boolean =
        SkTheme.prefs(context).getBoolean(KEY, true)

    fun setPortraitOnly(activity: Activity, on: Boolean) {
        SkTheme.prefs(activity).edit().putBoolean(KEY, on).apply()
        apply(activity)
    }

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = apply(activity)

            override fun onActivityResumed(activity: Activity) = apply(activity)

            override fun onActivityStarted(activity: Activity) {}

            override fun onActivityPaused(activity: Activity) {}

            override fun onActivityStopped(activity: Activity) {}

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    /**
     * Portrait when the switch is on; otherwise what the manifest declared for the activity —
     * read back from its ActivityInfo, so that switching off restores upstream's choice rather
     * than forcing “unspecified” onto an activity that declared something else.
     */
    private fun apply(activity: Activity) {
        val wanted = if (portraitOnly(activity)) {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } else {
            declared(activity)
        }
        if (activity.requestedOrientation != wanted) {
            activity.requestedOrientation = wanted
        }
    }

    private fun declared(activity: Activity): Int = try {
        activity.packageManager.getActivityInfo(activity.componentName, 0).screenOrientation
    } catch (_: Exception) {
        ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }
}
