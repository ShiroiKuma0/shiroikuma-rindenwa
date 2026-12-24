package org.linphone.shiroikuma

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.LinphoneApplication.Companion.corePreferences
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.Core
import org.linphone.core.MediaDirection
import org.linphone.utils.LinphoneUtils

/**
 * shiroikuma-rindenwa fork — the screen goes off at the ear, for the whole of a call (白い熊,
 * 2026-12-24: “it must always go off when in call, when close to a person's ear”).
 *
 * The system does the switching, for as long as the app holds the proximity wake lock; what went
 * wrong was the holding. Upstream decided it in the call screen, once per event, from what the
 * SDK said at that moment. In a call of 2026-12-24 the lock was given up 8 ms after the answer —
 * the SDK did not name the earpiece just then, although the sound never left it — and nothing
 * asked again for the remaining three minutes. A second call ringing in, and the call screen
 * leaving the front, gave it up as well.
 *
 * So the decision is made here, from the calls themselves, and it is asked again every
 * [CHECK_MS] while a call lives: a wrong answer cannot outlast one check. Upstream's
 * `CoreContext.enableProximitySensor` is now only an occasion to ask; its argument is ignored.
 *
 * Held while any call that is not merely ringing in is up, unless that call shows video or its
 * sound demonstrably comes out of something other than the earpiece. The SDK **and** the system
 * must both say so ([awayFromEar]): of the two mistakes, a screen that goes dark on the
 * loudspeaker is the harmless one.
 */
object SkProximity {
    private const val CHECK_MS = 1000L

    // Both are touched on the core thread only.
    private var checkPending = false
    private var lastSaid = ""

    /** Something changed that may matter: decide again now. */
    @AnyThread
    fun refresh() {
        coreContext.postOnCoreThread { core -> evaluate(core) }
    }

    @WorkerThread
    private fun evaluate(core: Core) {
        val calls = core.calls.filter {
            !LinphoneUtils.isCallIncoming(it.state) &&
                !LinphoneUtils.isCallEnding(it.state, considerReleasedAsEnding = true)
        }
        val system = systemDevice(coreContext.context)
        val hold = corePreferences.useProximitySensor && calls.isNotEmpty() &&
            calls.none { showsVideo(it) } && calls.any { !awayFromEar(core, it, system) }
        coreContext.postOnMainThread { coreContext.skHoldProximityLock(hold) }

        val said = if (calls.isEmpty()) {
            ""
        } else {
            "proximity lock ${if (hold) "held" else "not held"}: calls=" +
                calls.joinToString { "${it.state}/${sdkDevice(core, it)}" } + " system=$system"
        }
        if (said != lastSaid) {
            lastSaid = said
            if (said.isNotEmpty()) SkDiag.log(coreContext.context, SkDiagKind.CALLS, said)
        }

        if (calls.isNotEmpty() && !checkPending) {
            checkPending = true
            coreContext.postOnCoreThreadDelayed({
                checkPending = false
                evaluate(it)
            }, CHECK_MS)
        }
    }

    @WorkerThread
    private fun showsVideo(call: Call): Boolean {
        val params = if (LinphoneUtils.isCallOutgoing(call.state)) call.params else call.currentParams
        return params.isVideoEnabled && params.videoDirection != MediaDirection.Inactive
    }

    @WorkerThread
    private fun sdkDevice(core: Core, call: Call): AudioDevice.Type? =
        (call.outputAudioDevice ?: core.outputAudioDevice)?.type

    /** The device the system plays calls through, or null where it cannot be asked. */
    private fun systemDevice(context: Context): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return (context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager)?.communicationDevice?.type
    }

    @WorkerThread
    private fun awayFromEar(core: Core, call: Call, system: Int?): Boolean {
        val sdkAway = when (sdkDevice(core, call)) {
            null, AudioDevice.Type.Unknown, AudioDevice.Type.Earpiece -> false
            else -> true
        }
        return sdkAway && system != AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
    }
}
