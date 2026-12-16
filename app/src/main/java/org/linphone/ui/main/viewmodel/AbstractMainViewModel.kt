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
package org.linphone.ui.main.viewmodel

import androidx.annotation.UiThread
import androidx.annotation.WorkerThread
import androidx.lifecycle.MutableLiveData
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.LinphoneApplication.Companion.corePreferences
import org.linphone.core.Account
import org.linphone.core.Call
import org.linphone.core.ChatMessage
import org.linphone.core.ChatRoom
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.GlobalState
import org.linphone.core.RegistrationState
import org.linphone.core.tools.Log
import org.linphone.shiroikuma.SkAccountOrder
import org.linphone.shiroikuma.SkAllAccounts
import org.linphone.ui.GenericViewModel
import org.linphone.ui.main.model.AccountModel
import org.linphone.utils.Event
import org.linphone.utils.LinphoneUtils

open class AbstractMainViewModel
    @UiThread
    constructor() : GenericViewModel() {
    companion object {
        private const val TAG = "[Abstract Main ViewModel]"
    }

    val title = MutableLiveData<String>()

    val account = MutableLiveData<AccountModel>()

    /**
     * shiroikuma fork: every account, in 白い熊's order — what the tab strip at the top of the main
     * screens is built from. The drawer menu keeps its own list of models for the same accounts;
     * both read their order from [org.linphone.shiroikuma.SkAccountOrder].
     */
    val skAccounts = MutableLiveData<ArrayList<AccountModel>>()

    val searchBarVisible = MutableLiveData<Boolean>()

    val searchFilter = MutableLiveData<String>()

    val contactsSelected = MutableLiveData<Boolean>()

    /** shiroikuma fork: the Favorites tab, between Contacts and Calls. */
    val favouritesSelected = MutableLiveData<Boolean>()

    val callsSelected = MutableLiveData<Boolean>()

    val conversationsSelected = MutableLiveData<Boolean>()

    val meetingsSelected = MutableLiveData<Boolean>()

    val hideConversations = MutableLiveData<Boolean>()

    val hideMeetings = MutableLiveData<Boolean>()

    val missedCallsCount = MutableLiveData<Int>()

    val unreadMessages = MutableLiveData<Int>()

    val isFilterEmpty = MutableLiveData<Boolean>()

    val moreThanOneAccount = MutableLiveData<Boolean>()

    val focusSearchBarEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val openDrawerMenuEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val navigateToHistoryEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val navigateToContactsEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val navigateToFavouritesEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val navigateToConversationsEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val navigateToMeetingsEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val defaultAccountChangedEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    var currentlyDisplayedItemId = ""

    protected var currentFilter = ""

    // shiroikuma fork: our missed-call count changed (SkMissedCalls) — always on the core thread.
    private val skMissedListener: () -> Unit = { coreContext.postOnCoreThread { updateMissedCallsCount() } }

    private val coreListener = object : CoreListenerStub() {
        @WorkerThread
        override fun onCallStateChanged(
            core: Core,
            call: Call,
            state: Call.State?,
            message: String
        ) {
            if (state == Call.State.End || state == Call.State.Error) {
                updateMissedCallsCount()
            }
        }

        @WorkerThread
        override fun onChatRoomStateChanged(
            core: Core,
            chatRoom: ChatRoom,
            state: ChatRoom.State?
        ) {
            if (state == ChatRoom.State.Deleted) {
                computeUnreadMessagesCount()
            }
        }

        @WorkerThread
        override fun onMessagesReceived(
            core: Core,
            chatRoom: ChatRoom,
            messages: Array<out ChatMessage>
        ) {
            computeUnreadMessagesCount()
        }

        @WorkerThread
        override fun onChatRoomRead(core: Core, chatRoom: ChatRoom) {
            computeUnreadMessagesCount()
        }

        @WorkerThread
        override fun onMessageRetracted(core: Core, chatRoom: ChatRoom, message: ChatMessage) {
            computeUnreadMessagesCount()
        }

        @WorkerThread
        override fun onGlobalStateChanged(core: Core, state: GlobalState?, message: String) {
            if (core.globalState == GlobalState.On) {
                Log.i("$TAG Global state is [${core.globalState}], reload account info")
                configure()
            }
        }

        // shiroikuma fork: an account switched off leaves the tabs, one switched on joins them.
        @WorkerThread
        override fun onAccountRegistrationStateChanged(
            core: Core,
            account: Account,
            state: RegistrationState?,
            message: String
        ) {
            if (skTabIdentities() != skShownTabs) computeSkAccounts()
        }

        @WorkerThread
        override fun onAccountAdded(core: Core, account: Account) {
            moreThanOneAccount.postValue(core.accountList.size > 1)
            computeSkAccounts()
        }

        @WorkerThread
        override fun onAccountRemoved(core: Core, account: Account) {
            moreThanOneAccount.postValue(core.accountList.size > 1)
            computeSkAccounts()
        }

        @WorkerThread
        override fun onDefaultAccountChanged(core: Core, defaultAccount: Account?) {
            updateAvailableMenus()
            computeUnreadMessagesCount()
            updateMissedCallsCount()

            account.value?.destroy()

            if (defaultAccount == null) {
                Log.w("$TAG Default account is now null!")
                return
            } else {
                Log.i(
                    "$TAG Default account has changed [${defaultAccount.params.identityAddress?.asStringUriOnly()}]"
                )

                account.value?.destroy()
                account.postValue(AccountModel(defaultAccount))
            }

            defaultAccountChangedEvent.postValue(Event(true))
        }
    }

    init {
        // Pre-compute this value to prevent the menu being briefly visible
        hideMeetings.value = !coreContext.defaultAccountHasVideoConferenceFactoryUri

        coreContext.postOnCoreThread { core ->
            moreThanOneAccount.postValue(core.accountList.size > 1)
            core.addListener(coreListener)
            configure()
        }
        org.linphone.shiroikuma.SkMissedCalls.addListener(skMissedListener)

        searchBarVisible.value = false
        isFilterEmpty.value = true
    }

    @UiThread
    override fun onCleared() {
        super.onCleared()

        org.linphone.shiroikuma.SkMissedCalls.removeListener(skMissedListener)
        coreContext.postOnCoreThread { core ->
            core.removeListener(coreListener)
            account.value?.destroy()
            skAccounts.value.orEmpty().forEach(AccountModel::destroy)
        }
    }

    /**
     * shiroikuma fork: rebuild the account tabs — called when 白い熊 has reordered the accounts
     * somewhere else (the drawer menu), so the strip picks the new order up straight away.
     */
    @UiThread
    fun refreshAccounts() {
        coreContext.postOnCoreThread {
            computeSkAccounts()
        }
    }

    /** shiroikuma fork: the identities the tab strip was last given, to tell when it must change. */
    @Volatile
    private var skShownTabs: List<String> = emptyList()

    /**
     * shiroikuma fork: the accounts that get a tab — those switched on, in 白い熊's order. A
     * disabled account stays in the drawer menu only (白い熊, 2026-11-30).
     */
    @WorkerThread
    private fun skTabAccounts(): List<Account> = SkAccountOrder.sorted(
        coreContext.context,
        coreContext.core.accountList.filter { it.params.isRegisterEnabled },
    ) { it.params.identityAddress?.asStringUriOnly().orEmpty() }

    @WorkerThread
    private fun skTabIdentities(): List<String> =
        skTabAccounts().map { it.params.identityAddress?.asStringUriOnly().orEmpty() }

    @WorkerThread
    private fun computeSkAccounts() {
        skAccounts.value.orEmpty().forEach(AccountModel::destroy)

        val ordered = skTabAccounts()
        skShownTabs = ordered.map { it.params.identityAddress?.asStringUriOnly().orEmpty() }
        skAccounts.postValue(ArrayList(ordered.map { AccountModel(it) }))
    }

    @UiThread
    fun openDrawerMenu() {
        openDrawerMenuEvent.value = Event(true)
    }

    @UiThread
    fun openSearchBar() {
        searchBarVisible.value = true
        focusSearchBarEvent.value = Event(true)
    }

    @UiThread
    fun closeSearchBar() {
        clearFilter()
        searchBarVisible.value = false
        focusSearchBarEvent.value = Event(false)
    }

    @UiThread
    fun clearFilter() {
        if (searchFilter.value.orEmpty().isEmpty()) {
            searchBarVisible.value = false
            focusSearchBarEvent.value = Event(false)
        } else {
            searchFilter.value = ""
        }
    }

    @UiThread
    fun applyFilter(filter: String = currentFilter) {
        if (currentFilter != filter) {
            Log.i("$TAG New filter set by user [$filter]")
            currentFilter = filter
            isFilterEmpty.postValue(filter.isEmpty())
            filter()
        }
    }

    @UiThread
    open fun filter() {
    }

    @UiThread
    fun update() {
        coreContext.postOnCoreThread { core ->
        }
    }

    @UiThread
    fun navigateToContacts() {
        navigateToContactsEvent.value = Event(true)
    }

    @UiThread
    fun navigateToFavourites() {
        navigateToFavouritesEvent.value = Event(true)
    }

    @UiThread
    fun navigateToHistory() {
        navigateToHistoryEvent.value = Event(true)
    }

    @UiThread
    fun navigateToConversations() {
        navigateToConversationsEvent.value = Event(true)
    }

    @UiThread
    fun navigateToMeetings() {
        navigateToMeetingsEvent.value = Event(true)
    }

    @UiThread
    fun updateUnreadMessagesCount() {
        coreContext.postOnCoreThread {
            computeUnreadMessagesCount()
        }
    }

    @WorkerThread
    fun updateMissedCallsCount() {
        // shiroikuma fork: our own count, by the account a call really rang on (SkMissedCalls);
        // the 全 tab, which lists every account's calls, counts them all.
        val context = coreContext.context
        val count = if (coreContext.core.accountList.size > 1 && !SkAllAccounts.isSelected(context)) {
            org.linphone.shiroikuma.SkMissedCalls.count(
                context,
                LinphoneUtils.getDefaultAccount()?.params?.identityAddress?.asStringUriOnly()
            )
        } else {
            org.linphone.shiroikuma.SkMissedCalls.total(context)
        }
        val moreThanOne = count > 1
        Log.i(
            "$TAG There ${if (moreThanOne) "are" else "is"} [$count] missed ${if (moreThanOne) "calls" else "call"}"
        )
        missedCallsCount.postValue(count)
    }

    @WorkerThread
    fun computeUnreadMessagesCount() {
        val account = LinphoneUtils.getDefaultAccount()
        val count = account?.unreadChatMessageCount ?: coreContext.core.unreadChatMessageCount
        val moreThanOne = count > 1
        Log.i(
            "$TAG There ${if (moreThanOne) "are" else "is"} [$count] unread ${if (moreThanOne) "messages" else "message"}"
        )
        unreadMessages.postValue(count)
    }

    @UiThread
    fun resetMissedCallsCount() {
        coreContext.postOnCoreThread { core ->
            // shiroikuma fork: what was looked at is forgotten in our own count (SkMissedCalls).
            // The SDK's is no longer read; it is emptied whole so it cannot grow without end.
            val context = coreContext.context
            // The list left behind is forgotten too, when an account switch brought us here.
            val everyAccount = core.accountList.size <= 1 || SkAllAccounts.isSelected(context)
            val identity = LinphoneUtils.getDefaultAccount()?.params?.identityAddress?.asStringUriOnly()
            org.linphone.shiroikuma.SkMissedCalls.shown(
                context,
                if (everyAccount || identity.isNullOrEmpty()) org.linphone.shiroikuma.SkMissedCalls.ALL else identity
            )
            core.resetMissedCallsCount()
            updateMissedCallsCount()
        }
    }

    @WorkerThread
    fun updateAvailableMenus() {
        hideConversations.postValue(corePreferences.disableChat)

        val conferencingAvailable = LinphoneUtils.isRemoteConferencingAvailable(
            coreContext.core
        )
        val hideGroupCall = corePreferences.disableMeetings || !conferencingAvailable
        hideMeetings.postValue(hideGroupCall)
    }

    @WorkerThread
    private fun configure() {
        updateAvailableMenus()

        val core = coreContext.core
        val defaultAccount = core.defaultAccount
        if (defaultAccount != null || core.accountList.isNotEmpty()) {
            Log.i("$TAG Updating displayed default account")
            account.value?.destroy()
            account.postValue(AccountModel(defaultAccount ?: core.accountList.first()))
            computeSkAccounts()

            computeUnreadMessagesCount()
            updateMissedCallsCount()
        } else {
            Log.e("$TAG Accounts list no supposed to be empty!")
        }
    }
}
