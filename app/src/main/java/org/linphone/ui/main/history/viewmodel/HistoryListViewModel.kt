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
package org.linphone.ui.main.history.viewmodel

import org.linphone.shiroikuma.SkRenrakusaki
import org.linphone.shiroikuma.SkAllAccounts
import org.linphone.shiroikuma.SkHistoryFilters
import androidx.annotation.UiThread
import androidx.annotation.WorkerThread
import androidx.lifecycle.MutableLiveData
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.LinphoneApplication.Companion.corePreferences
import org.linphone.contacts.ContactsManager
import org.linphone.core.Address
import org.linphone.core.CallLog
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Friend
import org.linphone.core.GlobalState
import org.linphone.core.MagicSearch
import org.linphone.core.MagicSearchListenerStub
import org.linphone.core.SearchResult
import org.linphone.core.tools.Log
import org.linphone.ui.main.contacts.model.ContactAvatarModel
import org.linphone.ui.main.history.model.CallLogModel
import org.linphone.ui.main.history.model.CallLogModelWrapper
import org.linphone.ui.main.model.ConversationContactOrSuggestionModel
import org.linphone.ui.main.viewmodel.AbstractMainViewModel
import org.linphone.utils.Event
import org.linphone.utils.LinphoneUtils
import java.text.Collator
import java.util.Locale

class HistoryListViewModel
    @UiThread
    constructor() : AbstractMainViewModel() {
    companion object {
        private const val TAG = "[History List ViewModel]"
    }

    val callLogs = MutableLiveData<ArrayList<CallLogModelWrapper>>()

    val fetchInProgress = MutableLiveData<Boolean>()

    val missedCallsFilterSelected = MutableLiveData<Boolean>()

    /** shiroikuma fork: what the history is narrowed to, and how many calls there are (SkHistoryFilters). */
    val skFilters = MutableLiveData(SkHistoryFilters.NONE)

    val skCounts = MutableLiveData<SkHistoryFilters.Counts>()

    @Volatile
    private var skFiltersNow = SkHistoryFilters.NONE

    var keepCallsFilterOnViewRecreation = false

    var scrollToTopOnNextUpdate = false

    val historyInsertedEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val historyDeletedEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    private val tempCallLogsList = ArrayList<CallLogModelWrapper>()

    @Volatile
    private var missedCallsOnly = false

    private var waitingForMagicSearchResults = false

    private val magicSearch = coreContext.core.createMagicSearch()

    private val magicSearchListener = object : MagicSearchListenerStub() {
        @WorkerThread
        override fun onSearchResultsReceived(magicSearch: MagicSearch) {
            if (!waitingForMagicSearchResults) {
                Log.w("$TAG Magic search results received but no longer expected, ignoring them")
                return
            }
            Log.i("$TAG Magic search contacts available")
            val results = magicSearch.lastSearch
            processMagicSearchResults(results)
            fetchInProgress.postValue(false)
        }
    }

    private val coreListener = object : CoreListenerStub() {
        @WorkerThread
        override fun onGlobalStateChanged(core: Core, state: GlobalState?, message: String) {
            if (state == GlobalState.On) {
                Log.i("$TAG Core just started, fetching history")
                computeCallLogsList(currentFilter)
            }
        }

        @WorkerThread
        override fun onCallLogUpdated(core: Core, callLog: CallLog) {
            Log.i("$TAG A call log was created, updating list")
            computeCallLogsList(currentFilter)
            historyInsertedEvent.postValue(Event(true))
        }
    }

    // shiroikuma fork: a live call's stamp was written — which account's list it belongs to may
    // only be known now (SkCallStamps).
    private val skStampListener: () -> Unit = {
        coreContext.postOnCoreThread { computeCallLogsList(currentFilter) }
    }

    private val contactsListener = object : ContactsManager.ContactsListener {
        @WorkerThread
        override fun onContactsLoaded() {
            Log.i("$TAG Contacts have been (re)loaded, updating list")
            computeCallLogsList(currentFilter)
        }

        @WorkerThread
        override fun onContactFoundInRemoteDirectory(friend: Friend) { }
    }

    init {
        fetchInProgress.value = true
        missedCallsFilterSelected.value = false

        coreContext.postOnCoreThread { core ->
            coreContext.contactsManager.addListener(contactsListener)
            core.addListener(coreListener)
            magicSearch.addListener(magicSearchListener)
            org.linphone.shiroikuma.SkCallStamps.addListener(skStampListener)

            computeCallLogsList(currentFilter)
        }
    }

    @UiThread
    override fun onCleared() {
        super.onCleared()

        coreContext.postOnCoreThread { core ->
            coreContext.contactsManager.removeListener(contactsListener)
            core.removeListener(coreListener)
            magicSearch.removeListener(magicSearchListener)
            org.linphone.shiroikuma.SkCallStamps.removeListener(skStampListener)
        }
    }

    @UiThread
    fun removeAllCallLogs() {
        coreContext.postOnCoreThread { core ->
            // TODO FIXME: remove workaround later
            if (coreContext.core.accountList.size > 1) {
                val account = LinphoneUtils.getDefaultAccount()
                if (account != null) {
                    account.clearCallLogs()
                } else {
                    core.clearCallLogs()
                }
            } else {
                core.clearCallLogs()
            }

            historyDeletedEvent.postValue(Event(true))
            computeCallLogsList(currentFilter)
        }
    }

    @UiThread
    fun showAllCalls() {
        setMissedCallsOnly(false)
    }

    @UiThread
    fun showMissedCalls() {
        setMissedCallsOnly(true)
    }

    @UiThread
    private fun setMissedCallsOnly(missedOnly: Boolean) {
        if (missedCallsOnly == missedOnly) return

        Log.i("$TAG Calls filter changed, missed calls only is now [$missedOnly]")
        missedCallsOnly = missedOnly
        missedCallsFilterSelected.value = missedOnly
        scrollToTopOnNextUpdate = true
        filter()
    }

    @UiThread
    fun skSetFilters(filters: SkHistoryFilters) {
        if (skFiltersNow == filters) return
        skFiltersNow = filters
        skFilters.value = filters
        scrollToTopOnNextUpdate = true
        filter()
    }

    /** shiroikuma fork: the ✕ beside the count — every filter off, and the text and the person too. */
    @UiThread
    fun skClearEverything() {
        skContactFilter.value = null
        skSetFilters(SkHistoryFilters.NONE)
        scrollToTopOnNextUpdate = true
        searchFilter.value = ""
        filter()
    }

    @UiThread
    override fun filter() {
        coreContext.postOnCoreThread {
            computeCallLogsList(currentFilter)
        }
    }

    @WorkerThread
    private fun computeCallLogsList(filter: String) {
        if (coreContext.core.globalState != GlobalState.On) {
            Log.e("$TAG Core isn't ON yet, do not attempt to get calls history")
            return
        }

        if (callLogs.value.orEmpty().isEmpty()) {
            fetchInProgress.postValue(true)
        }

        val missedOnly = missedCallsOnly
        val isFilterEmpty = filter.isEmpty()
        val narrowed = skFiltersNow
        val searchContacts = !isFilterEmpty && !missedOnly && !narrowed.any
        waitingForMagicSearchResults = searchContacts
        if (searchContacts) {
            magicSearch.getContactsListAsync(
                filter,
                corePreferences.contactsFilter,
                MagicSearch.Source.All.toInt(),
                MagicSearch.Aggregation.Friend
            )
        }

        val list = arrayListOf<CallLogModelWrapper>()

        // shiroikuma fork: an account's tab shows that account's calls; the 全 tab shows every
        // account's in one list, each marked 臨N with the account it went through — as the
        // sister dialer lists both SIMs together (see SkAllAccounts).
        // shiroikuma fork: once, freeze the badge of every call there is (SkCallStamps).
        org.linphone.shiroikuma.SkCallStamps.stampWholeLog(coreContext.context, coreContext.core)
        // And once, move the incoming calls stamped with the selected account to their own.
        org.linphone.shiroikuma.SkCallStamps.repairIncomingAccounts(coreContext.context, coreContext.core)

        // Whose call a record is, is asked of its stamp and not of the SDK's own per-account
        // list: that list goes by the record's local side, which for an incoming call may name
        // the account that was merely selected then (SkCallStamps.accountOf; 白い熊, 2026-11-26).
        val allLogs = coreContext.core.callLogs
        val selected = if (SkAllAccounts.isSelected(coreContext.context)) {
            null
        } else {
            LinphoneUtils.getDefaultAccount()?.params?.identityAddress?.asStringUriOnly()
        }
        val logs = if (selected == null) {
            allLogs.toList()
        } else {
            allLogs.filter {
                org.linphone.shiroikuma.SkCallStamps.identityOf(coreContext.context, it) == selected
            }
        }

        val contactFilter = skContactFilter.value
        val since = narrowed.sinceSeconds()
        val byState = HashMap<String, Int>()
        for (callLog in logs) {
            if (missedOnly && !LinphoneUtils.isCallLogMissed(callLog)) continue

            val model = CallLogModel(callLog)
            if (!skMatchesContact(model, contactFilter)) continue
            if (!isCallLogMatchingFilter(model, filter) || !narrowed.matchesRest(model, since)) continue
            val state = SkHistoryFilters.stateOf(model)
            byState[state] = (byState[state] ?: 0) + 1
            if (narrowed.state == null || narrowed.state == state) {
                list.add(CallLogModelWrapper(model))
            }
        }
        skCounts.postValue(SkHistoryFilters.Counts(logs.size, list.size, byState))

        Log.i("$TAG Fetched [${list.size}] call log(s)")
        if (!searchContacts) {
            callLogs.postValue(list)
        } else {
            fetchInProgress.postValue(true)
            tempCallLogsList.clear()
            tempCallLogsList.addAll(list)
        }
    }

    // ---- shiroikuma fork: "Calls with <name>" — the list narrowed to one contact ----

    /**
     * Whose calls the list is narrowed to, or null for everyone's.
     *
     * Tapping a record does not open upstream's detail page any more (a card with the caller's
     * picture, two round buttons and a bare list of times): it narrows this same list to that
     * person's calls, in the same rows, under a banner that names them and a ✕ that goes back —
     * as the sister dialer does (白い熊, 2026-11-17).
     *
     * A contact of the address book is matched by its identity there, so every number it holds
     * counts; an unknown caller by the last nine digits of the number, or by the SIP address.
     */
    class SkContactFilter(val name: String, val refKey: String?, val digits: String, val uri: String)

    val skContactFilter = MutableLiveData<SkContactFilter?>()

    @UiThread
    fun skShowCallsWith(model: CallLogModel) {
        val name = model.avatarModel.contactName?.takeIf { it.isNotEmpty() }
            ?: model.skPhoneNumber.ifEmpty { model.displayedAddress }
        skContactFilter.value = SkContactFilter(
            name,
            model.friendRefKey?.takeIf { it.startsWith(SkRenrakusaki.REF_KEY_PREFIX) },
            skDigits(model.address.username),
            model.sipUri
        )
        scrollToTopOnNextUpdate = true
        applyFilter()
    }

    @UiThread
    fun skClearContactFilter() {
        if (skContactFilter.value == null) return
        skContactFilter.value = null
        scrollToTopOnNextUpdate = true
        applyFilter()
    }

    private fun skDigits(user: String?): String =
        user.orEmpty().filter { it.isDigit() }.takeLast(9)

    @WorkerThread
    private fun skMatchesContact(model: CallLogModel, filter: SkContactFilter?): Boolean {
        filter ?: return true
        if (filter.refKey != null) return model.friendRefKey == filter.refKey
        if (filter.digits.length >= 7) return skDigits(model.address.username) == filter.digits
        return model.sipUri == filter.uri
    }

    @WorkerThread
    private fun isCallLogMatchingFilter(model: CallLogModel, filter: String): Boolean {
        if (filter.isEmpty()) return true

        val friendName = model.avatarModel.friend.name ?: LinphoneUtils.getDisplayName(model.address)
        return friendName.contains(filter, ignoreCase = true) || model.address.asStringUriOnly().contains(filter, ignoreCase = true)
    }

    @WorkerThread
    private fun processMagicSearchResults(results: Array<SearchResult>) {
        Log.i("$TAG Processing [${results.size}] results")

        val contactsList = arrayListOf<CallLogModelWrapper>()
        val suggestionsList = arrayListOf<CallLogModelWrapper>()
        val requestList = arrayListOf<CallLogModelWrapper>()

        val defaultAccountDomain = LinphoneUtils.getDefaultAccount()?.params?.domain
        // shiroikuma fork: a contact found by dialled digits is listed once for every number of
        // it that holds them, each row showing and calling that number (白い熊, 2026-12-20) —
        // not under its first number, which may not be the one that matched at all.
        val typedDigits = org.linphone.shiroikuma.SkNumbers.typedDigits(currentFilter)
        for (result in results) {
            val address = result.address
            val friend = result.friend
            if (friend != null) {
                val found = contactsList.find { it.contactModel?.friend == friend }
                if (found != null) continue

                if (typedDigits.isNotEmpty() && skAddMatchingNumbers(friend, typedDigits, contactsList)) continue

                val mainAddress = address ?: LinphoneUtils.getFirstAvailableAddressForFriend(friend)
                if (mainAddress != null) {
                    val model = ConversationContactOrSuggestionModel(mainAddress, friend = friend)
                    val avatarModel = coreContext.contactsManager.getContactAvatarModelForFriend(
                        friend
                    )
                    model.avatarModel.postValue(avatarModel)
                    contactsList.add(CallLogModelWrapper(null, model))
                } else {
                    Log.w("$TAG Found friend [${friend.name}] in search results but no Address could be found, skipping it")
                }
            } else if (address != null) {
                if (result.sourceFlags == MagicSearch.Source.Request.toInt()) {
                    val model = ConversationContactOrSuggestionModel(address) {
                        coreContext.startAudioCall(address)
                    }
                    val avatarModel = getContactAvatarModelForAddress(address)
                    model.avatarModel.postValue(avatarModel)
                    requestList.add(CallLogModelWrapper(null, model))
                    continue
                }

                val defaultAccountAddress = coreContext.core.defaultAccount?.params?.identityAddress
                if (defaultAccountAddress != null && address.weakEqual(defaultAccountAddress)) {
                    Log.i("$TAG Removing from suggestions current default account address")
                    continue
                }

                val model = ConversationContactOrSuggestionModel(address, defaultAccountDomain = defaultAccountDomain) {
                    coreContext.startAudioCall(address)
                }
                val avatarModel = getContactAvatarModelForAddress(address)
                model.avatarModel.postValue(avatarModel)
                suggestionsList.add(CallLogModelWrapper(null, model))
            }
        }

        val collator = Collator.getInstance(Locale.getDefault())
        contactsList.sortWith { model1, model2 ->
            collator.compare(model1.contactModel?.name, model2.contactModel?.name)
        }
        suggestionsList.sortWith { model1, model2 ->
            collator.compare(model1.contactModel?.name, model2.contactModel?.name)
        }

        val list = arrayListOf<CallLogModelWrapper>()
        list.addAll(tempCallLogsList)
        list.addAll(contactsList)
        list.addAll(suggestionsList)
        list.addAll(requestList)
        callLogs.postValue(list)
        Log.i(
            "$TAG Processed [${results.size}] results: [${contactsList.size}] contacts and [${suggestionsList.size}] suggestions"
        )
    }

    /**
     * shiroikuma fork: one row for each of [friend]'s numbers that holds [digits]; false when
     * none does (the contact was found by something else, and keeps upstream's row).
     */
    @WorkerThread
    private fun skAddMatchingNumbers(
        friend: Friend,
        digits: String,
        into: ArrayList<CallLogModelWrapper>
    ): Boolean {
        val numbers = friend.phoneNumbersWithLabel.filter {
            org.linphone.shiroikuma.SkNumbers.holds(it.phoneNumber.orEmpty(), digits)
        }.distinctBy {
            val number = it.phoneNumber.orEmpty()
            org.linphone.shiroikuma.SkNumbers.international(number) ?: number
        }
        if (numbers.isEmpty()) return false

        val avatarModel = coreContext.contactsManager.getContactAvatarModelForFriend(friend)
        for (entry in numbers) {
            val number = entry.phoneNumber.orEmpty()
            val address = coreContext.core.interpretUrl(number, LinphoneUtils.applyInternationalPrefix())
                ?: continue
            val model = ConversationContactOrSuggestionModel(address, friend = friend)
            model.skNumber = number
            val label = org.linphone.utils.PhoneNumberUtils.vcardParamStringToAddressBookLabel(
                coreContext.context.resources,
                entry.label.orEmpty()
            )
            val shown = org.linphone.shiroikuma.SkNumbers.format(number)
            model.skNumberLine = if (label.isEmpty()) shown else "$shown · $label"
            model.avatarModel.postValue(avatarModel)
            into.add(CallLogModelWrapper(null, model))
        }
        return true
    }

    @WorkerThread
    private fun getContactAvatarModelForAddress(address: Address): ContactAvatarModel {
        val fakeFriend = coreContext.core.createFriend()
        fakeFriend.name = LinphoneUtils.getDisplayName(address)
        fakeFriend.address = address
        return ContactAvatarModel(fakeFriend)
    }
}
