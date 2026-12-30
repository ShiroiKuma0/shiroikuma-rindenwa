package org.linphone.shiroikuma

import android.content.Context
import android.net.Uri
import android.provider.ContactsContract
import androidx.annotation.AnyThread
import androidx.annotation.WorkerThread
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.core.Call
import org.linphone.core.tools.Log

/**
 * shiroikuma-rindenwa fork — a foreign caller nobody here knows does not ring (白い熊, 2026-12-30,
 * after two spam calls within ten minutes, from France and the Netherlands, neither of them in any
 * database).
 *
 * Such a call is announced by the small panel alone ([SkIncomingPanel]): no ringtone, no vibration,
 * no call screen; it stands in the history like any other. [SkRinger] asks here and does the rest.
 *
 * Foreign is a number **written with a country code** (`+` or `00`) that is not Czech. A bare
 * number, a SIP name and a withheld number are not known to be foreign and ring. So does everyone
 * in the address book, and every caller from a country on the list 白い熊 keeps ([countries]).
 *
 * Both settings are in the default preferences, so they travel in the appearance export; never
 * rename their keys.
 */
object SkForeignCalls {
    private const val TAG = "[Sk Foreign Calls]"
    private const val KEY_ENABLED = "sk_quiet_foreign"
    private const val KEY_COUNTRIES = "sk_quiet_foreign_ringing"

    @AnyThread
    fun enabled(context: Context): Boolean = SkTheme.prefs(context).getBoolean(KEY_ENABLED, true)

    fun setEnabled(context: Context, value: Boolean) {
        SkTheme.prefs(context).edit().putBoolean(KEY_ENABLED, value).apply()
    }

    /** The two-letter codes of the countries whose callers ring as usual. */
    @AnyThread
    fun countries(context: Context): Set<String> =
        SkTheme.prefs(context).getStringSet(KEY_COUNTRIES, emptySet()).orEmpty().toSet()

    fun setRings(context: Context, region: String, rings: Boolean) {
        val now = countries(context)
        SkTheme.prefs(context).edit()
            .putStringSet(KEY_COUNTRIES, if (rings) now + region else now - region).apply()
    }

    /** Whether this incoming call is to be announced by the panel alone. */
    @WorkerThread
    fun isUnwanted(call: Call): Boolean {
        val context = coreContext.context
        if (!enabled(context)) return false
        val address = call.remoteAddress
        val number = address.username.orEmpty()
        if (!SkCountry.isInternational(number)) return false
        val region = SkCountry.regionOf(number)
        if (region == SkCountry.HOME || region in countries(context)) return false
        // The first leg of a callback ordered here is a call of 白い熊's own.
        if (SkOdorikCallback.isCallback(call)) return false

        val friend = coreContext.core.findFriend(address)
        if (friend != null && coreContext.contactsManager.isContactAvailable(friend)) return false
        return !isInPhoneBook(context, number)
    }

    /**
     * The phone's address book asked directly: just after a start the app has not read its contacts
     * yet, and a friend abroad must not be silenced for that.
     */
    private fun isInPhoneBook(context: Context, number: String): Boolean = try {
        val digits = SkNumbers.international(number)
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode("+$digits"))
        context.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup._ID), null, null, null)
            ?.use { it.moveToFirst() } ?: false
    } catch (e: Exception) {
        Log.w("$TAG Couldn't ask the address book about a foreign caller: $e")
        false
    }
}
