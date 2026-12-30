/*
 * Copyright (c) 2010-2023 Belledonne Communications SARL.
 *
 * This file is part of linphone-android
 * (see https://www.linphone.org).
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */
package org.linphone.ui.main.history.model

import androidx.annotation.IntegerRes
import androidx.annotation.UiThread
import androidx.annotation.WorkerThread
import org.linphone.R
import org.linphone.utils.AppUtils
import org.linphone.core.Address
import org.linphone.core.Reason
import org.linphone.shiroikuma.SkRecordings
import org.linphone.shiroikuma.SkCountry
import org.linphone.shiroikuma.SkAccountNumbers
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.LinphoneApplication.Companion.corePreferences
import org.linphone.core.Call
import org.linphone.core.CallLog
import org.linphone.core.tools.Log
import org.linphone.shiroikuma.SkCallLog
import org.linphone.ui.main.contacts.model.ContactAvatarModel
import org.linphone.utils.LinphoneUtils
import org.linphone.utils.PhoneNumberUtils

class CallLogModel
    @WorkerThread
    constructor(private val callLog: CallLog) {
    companion object {
        private const val TAG = "[Call Log Model]"

        /**
         * shiroikuma fork: how many trailing digits decide that two numbers are the same line.
         * Nine covers a national subscriber number in every plan 白い熊 uses, while staying long
         * enough that two different numbers of one contact never collide.
         */
        private const val SIGNIFICANT_DIGITS = 9
    }

    // shiroikuma fork: a callback's record names the line that rang, not the person called, once
    // it has been through the database — so it is pointed back before anything below reads it.
    // Declared first on purpose: properties are initialised in the order they are written.
    private val skRestored = org.linphone.shiroikuma.SkOdorikCallback.restore(coreContext.context, callLog)

    val id = callLog.callId ?: callLog.refKey

    val timestamp = callLog.startDate

    val address = callLog.remoteAddress

    val sipUri = address.asStringUriOnly()

    val displayedAddress: String

    val avatarModel: ContactAvatarModel

    val wasConference: Boolean

    @IntegerRes
    val iconResId: Int

    /**
     * shiroikuma fork: the record's own time line. Read on every bind rather than frozen at
     * construction, because the format is settable while the list is on screen — the day is
     * written once in the headline above these calls, so only the time is left here (with the
     * headlines off, [SkCallLog] puts the date back in front of it).
     */
    val dateTime: String
        get() = SkCallLog.rowTimeText(coreContext.context, timestamp)

    /**
     * shiroikuma fork: how long the call lasted, in 白い熊's chosen format, or empty when there is
     * nothing to report — a call that never connected, or the duration switched off on the UI page.
     */
    val duration: String
        get() = SkCallLog.durationText(coreContext.context, callDuration, connected = connected)

    private val callDuration = callLog.duration

    private val connected = callLog.status == Call.Status.Success

    /**
     * shiroikuma fork: which arrow this record carries, and therefore which colour slot paints it.
     */
    val direction: SkCallLog.Direction

    /** shiroikuma fork: the calendar day this record is filed under, for the day headlines. */
    val dayKey: String

    /**
     * shiroikuma fork: the number this call actually used, plus the address-book field it is
     * stored under ("Home", "Work mobile", …). With a contact holding several numbers the name
     * alone does not say which one rang, which is the whole point of a call log. Empty when
     * there is nothing useful to add — a conference, or a caller with no number at all.
     */
    val numberWithLabel: String

    /**
     * shiroikuma fork: the first line for a caller who is in no address book, or empty when the
     * contact's own name stands there. Such a caller's "name" is the provider's — Odorik writes
     * the number followed by `>` and the tail of the line it rang — so the number is written
     * there instead, in the house reading.
     */
    val skNameOverride: String

    val friendRefKey: String?

    var friendExists: Boolean = false

    /**
     * shiroikuma fork: a call that rang here and was not taken — the only kind this fork offers to
     * write back to from the list, because it is the only kind that still owes the caller an
     * answer.
     */
    val skIsMissed: Boolean
        get() = direction == SkCallLog.Direction.MISSED

    /**
     * shiroikuma fork: the record itself, for building a reply target out of it. A written reply
     * needs the DID the call came in on as well as the caller, and only the log carries both.
     */
    val skCallLog: CallLog
        get() = callLog

    /** shiroikuma fork: the identity of the SIP account this call went through. */
    val skIdentity: String

    /**
     * shiroikuma fork: 臨N for that account. Read whenever the row is drawn: the number is set
     * on the UI page while this list already exists, and a badge frozen when the list was built
     * went on saying a bare 臨 after the numbers had been given (白い熊, 2026-11-17).
     */
    val skBadge: String
        get() = skStamp?.takeIf { it.hasBadge }?.let { "${SkAccountNumbers.MARK}${it.number}" }
            ?: SkAccountNumbers.badgeOf(coreContext.context, skIdentity)

    /**
     * shiroikuma fork: what this call was made through, frozen when it was made (SkCallStamps).
     * Where the stamp carries a badge the row is drawn from it and from nothing else, so giving
     * 臨1 to another account or repainting it leaves the calls already made as they were. Read on
     * every bind, like the badge: the stamp of a call that has only just ended is still being
     * completed while its row is already listed.
     */
    val skStampKey: String = org.linphone.shiroikuma.SkCallStamps.keyOf(callLog)

    val skStamp: org.linphone.shiroikuma.SkCallStamp?
        get() = org.linphone.shiroikuma.SkCallStamps.get(coreContext.context, skStampKey)

    /** shiroikuma fork: ground and text colour of this call's badge — the stamp's, else today's. */
    fun skBadgeColors(context: android.content.Context): Pair<Int, Int> =
        skStamp?.takeIf { it.hasBadge }?.let { Pair(it.ground, it.text) }
            ?: SkAccountNumbers.colors(context, skBadgeNumber)

    /** shiroikuma fork: for the badge's dialog. */
    val skConnected: Boolean
        get() = connected

    val skDurationSeconds: Int
        get() = callDuration

    val skBadgeNumber: Int?
        get() = SkAccountNumbers.numberOf(coreContext.context, skIdentity)

    /**
     * shiroikuma fork: the account's own address, for calling back through the same account the
     * call used and not through whichever happens to be selected now.
     */
    val skLocalAddress: Address?

    /**
     * shiroikuma fork: why a call that was placed never connected, or empty. Nothing is said about
     * a call that was hung up here before it was answered — that was a decision, not a failure —
     * nor about a missed incoming one, whose red arrow already says it.
     */
    val skFailure: String

    /**
     * shiroikuma fork: the row's arrow, in the sister dialer's three shapes so both call
     * histories read alike — up-right for every call placed here, down-left for one taken, the
     * bent arrow for one missed. Whether a placed call was answered is told by its colour.
     */
    val skArrowRes: Int
        get() = when (direction) {
            SkCallLog.Direction.OUTGOING ->
                if (skIsCallback) R.drawable.sk_call_callback else R.drawable.sk_call_made
            SkCallLog.Direction.INCOMING -> R.drawable.sk_call_received
            SkCallLog.Direction.MISSED -> R.drawable.sk_call_missed
        }

    /** shiroikuma fork: a call placed here that the other end never took. */
    val skUnanswered: Boolean
        get() = direction == SkCallLog.Direction.OUTGOING && !connected

    /**
     * shiroikuma fork: the other party is in the blocked numbers (SkBlocked) — said on every row
     * of that caller, the ones from before the block included, since it is the caller that is
     * blocked and not a call. Read on every bind: a caller is blocked and unblocked while the
     * list is on screen.
     */
    private val skBlockKey: String? = org.linphone.shiroikuma.SkBlocked.keyOf(callLog.remoteAddress)

    val skBlocked: Boolean
        get() = org.linphone.shiroikuma.SkBlocked.isBlocked(coreContext.context, skBlockKey)

    /**
     * shiroikuma fork: who this number is, as found online when it rang here (SkOnlineId) — only
     * for a caller in no address book, and empty when nothing was found. It takes the first line
     * of the row, with the ID mark after it. Read on every bind, like [skBlocked]: the name can
     * arrive while the row is on screen.
     */
    private val skOnlineKey: String? = org.linphone.shiroikuma.SkOnlineId.keyOf(callLog.remoteAddress.username)

    val skOnlineName: String
        get() = if (wasConference || friendExists) {
            ""
        } else {
            org.linphone.shiroikuma.SkOnlineId.nameOf(coreContext.context, skOnlineKey)
        }

    /** shiroikuma fork: “Spam · 12” when this number is reported online, else empty. */
    val skSpamMark: String
        get() = if (wasConference || friendExists) {
            ""
        } else {
            org.linphone.shiroikuma.SkOnlineId.spamMark(coreContext.context, skOnlineKey)
        }

    /** shiroikuma fork: this call was an Odorik callback ordered here (SkOdorikCallback). */
    val skIsCallback: Boolean

    /** shiroikuma fork: a recording of this call is on the phone. */
    val skRecorded: Boolean

    /** shiroikuma fork: the country the number belongs to, or empty. */
    val skCountry: String

    /** shiroikuma fork: the flag of a foreign number, or 0. */
    private val skFlag: Int

    /** shiroikuma fork: that number's country, or empty for a Czech one. */
    private val skCountryAbroad: String

    /**
     * shiroikuma fork: the caller has no name, neither here nor online — the first line is the
     * number, and the second does not say it again (白い熊, 2026-12-30). Read on every bind: a
     * name can be found while the row is on screen.
     */
    val skNumberAlone: Boolean
        get() = skNameOverride.isNotEmpty() && skNameOverride == numberWithLabel && skOnlineName.isEmpty()

    /** shiroikuma fork: the number with its label, or for a number alone where it is from. */
    val skSecondLine: String
        get() = if (!skNumberAlone) {
            numberWithLabel
        } else {
            listOf(
                skCountryAbroad,
                org.linphone.shiroikuma.SkOnlineId.networkOf(coreContext.context, skOnlineKey)
            ).filter { it.isNotEmpty() }.joinToString(" · ")
        }

    /** shiroikuma fork: the flag stands before the number, on whichever line that is. */
    val skFlagFirst: Int
        get() = if (skNumberAlone) skFlag else 0

    val skFlagSecond: Int
        get() = if (skNumberAlone) 0 else skFlag

    /** shiroikuma fork: the other party as a phone number, or empty when it is a SIP name. */
    val skPhoneNumber: String

    init {
        // shiroikuma fork: red is reserved for the call that rang here and went unanswered — that
        // is what a call log is scanned for. An outgoing call keeps its own colour whatever became
        // of it; the arrow's shape already says whether it connected.
        skIsCallback = org.linphone.shiroikuma.SkOdorikCallback.isCallback(coreContext.context, callLog.callId)
        direction = when {
            // A callback rang here first, but it is a call that was placed here.
            skIsCallback -> SkCallLog.Direction.OUTGOING
            callLog.dir == Call.Dir.Outgoing -> SkCallLog.Direction.OUTGOING
            !connected -> SkCallLog.Direction.MISSED
            else -> SkCallLog.Direction.INCOMING
        }
        dayKey = SkCallLog.dayKey(timestamp)

        wasConference = callLog.wasConference()
        if (wasConference) {
            val conferenceInfo = callLog.conferenceInfo
            if (conferenceInfo != null) {
                avatarModel = coreContext.contactsManager.getContactAvatarModelForConferenceInfo(
                    conferenceInfo
                )
            } else {
                Log.w("$TAG Failed to retrieve conference info attached to call log!")
                val fakeFriend = coreContext.core.createFriend()
                fakeFriend.address = address
                fakeFriend.name = LinphoneUtils.getDisplayName(address)
                avatarModel = ContactAvatarModel(fakeFriend)
                avatarModel.forceConferenceIcon.postValue(true)
            }

            friendRefKey = null
            friendExists = false
        } else {
            avatarModel = coreContext.contactsManager.getContactAvatarModelForAddress(address)
            val friend = avatarModel.friend
            friendRefKey = friend.refKey
            friendExists = coreContext.contactsManager.isContactAvailable(friend)
        }
        displayedAddress = if (corePreferences.onlyDisplaySipUriUsername) {
            address.username ?: ""
        } else {
            sipUri
        }

        numberWithLabel = computeNumberWithLabel()
        skNameOverride = if (wasConference || friendExists) {
            ""
        } else {
            org.linphone.shiroikuma.SkNumbers.unknownCallerName(avatarModel.friend.name, address.username)
        }

        // shiroikuma fork
        // A call nobody watched gets its stamp here, from the badge of this moment.
        org.linphone.shiroikuma.SkCallStamps.ensure(coreContext.context, callLog)
        // The account is the stamp's: the record's local side names the account that was merely
        // selected when an incoming call could not be placed by the SDK (SkCallStamps.accountOf).
        skIdentity = org.linphone.shiroikuma.SkCallStamps.identityOf(coreContext.context, callLog)
        skLocalAddress = org.linphone.shiroikuma.SkCallStamps.localAddressOf(coreContext.context, callLog)

        val user = address.username.orEmpty()
        skPhoneNumber = if (!wasConference && Regex("^\\+?[0-9]{3,}$").matches(user)) user else ""
        val skRegion = SkCountry.regionOf(skPhoneNumber)
        skCountry = SkCountry.displayName(skRegion)
        val skAbroad = skRegion.isNotEmpty() && skRegion != SkCountry.HOME
        skCountryAbroad = if (skAbroad) skCountry else ""
        skFlag = if (skAbroad) org.linphone.shiroikuma.SkFlags.of(skRegion) else 0

        skFailure = if (callLog.dir != Call.Dir.Outgoing || connected) {
            ""
        } else {
            when (callLog.errorInfo?.reason) {
                Reason.Busy -> AppUtils.getString(R.string.sk_call_status_busy)
                Reason.Declined -> AppUtils.getString(R.string.sk_call_status_declined)
                Reason.NotAnswered, Reason.TemporarilyUnavailable ->
                    AppUtils.getString(R.string.sk_call_status_no_answer)
                else -> if (callLog.status == Call.Status.Declined) {
                    AppUtils.getString(R.string.sk_call_status_declined)
                } else {
                    ""
                }
            }
        }

        skRecorded = connected && SkRecordings.has(sipUri, timestamp, callDuration)

        iconResId = LinphoneUtils.getCallIconResId(callLog.status, callLog.dir)
    }

    /**
     * shiroikuma fork: match the call's remote number against the contact's stored numbers and
     * render "<number> · <label>". Falls back to the bare number when the caller is unknown or
     * the matching entry carries no label.
     */
    @WorkerThread
    private fun computeNumberWithLabel(): String {
        if (wasConference) return ""

        val remote = address.username.orEmpty()
        if (remote.isEmpty()) return ""

        val match = if (friendExists) {
            avatarModel.friend.phoneNumbersWithLabel.firstOrNull {
                isSameNumber(it.phoneNumber.orEmpty(), remote)
            }
        } else {
            null
        }

        // The call's own number, not the stored one: it arrives in E.164 from the provider, while
        // an address-book entry may be written any which way. The contact match is only consulted
        // for the label.
        val number = formatNumber(remote)
        val label = if (match != null) {
            PhoneNumberUtils.vcardParamStringToAddressBookLabel(
                coreContext.context.resources,
                match.label.orEmpty()
            )
        } else {
            ""
        }

        return if (label.isEmpty()) number else "$number · $label"
    }

    /** shiroikuma fork: the house reading of a number — see SkNumbers. */
    private fun formatNumber(raw: String): String = org.linphone.shiroikuma.SkNumbers.format(raw)

    /**
     * shiroikuma fork: address-book numbers and the number a call arrives on rarely match
     * character for character — "+420 601 524 009", "0601524009" and "601524009" are the same
     * line. Compare the trailing significant digits instead, which is enough to tell one of a
     * contact's numbers from another without dragging in a full E.164 parser.
     */
    private fun isSameNumber(a: String, b: String): Boolean {
        val digitsA = a.filter(Char::isDigit)
        val digitsB = b.filter(Char::isDigit)
        if (digitsA.isEmpty() || digitsB.isEmpty()) return false

        val compared = minOf(digitsA.length, digitsB.length, SIGNIFICANT_DIGITS)
        return digitsA.takeLast(compared) == digitsB.takeLast(compared)
    }

    @UiThread
    fun delete() {
        coreContext.postOnCoreThread { core ->
            core.removeCallLog(callLog)
            org.linphone.shiroikuma.SkCallStamps.remove(coreContext.context, skStampKey)
        }
    }
}
