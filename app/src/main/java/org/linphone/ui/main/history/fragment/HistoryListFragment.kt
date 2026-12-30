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
package org.linphone.ui.main.history.fragment

import org.linphone.shiroikuma.SkAccountNumbers
import org.linphone.shiroikuma.SkAllAccounts
import android.annotation.SuppressLint
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.Animation
import android.view.animation.AnimationUtils
import androidx.activity.OnBackPressedCallback
import androidx.annotation.UiThread
import androidx.core.text.isDigitsOnly
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.navigation.findNavController
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.linphone.shiroikuma.SkDenwaStyle
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.R
import org.linphone.contacts.getListOfSipAddressesAndPhoneNumbers
import org.linphone.core.Address
import org.linphone.core.tools.Log
import org.linphone.databinding.HistoryListFragmentBinding
import org.linphone.shiroikuma.SkRenrakusaki
import org.linphone.shiroikuma.SkSisterApps
import org.linphone.shiroikuma.SkMenus
import org.linphone.shiroikuma.SkOdorikCallback
import org.linphone.shiroikuma.SkBlockConfirmDialog
import org.linphone.shiroikuma.SkBlocked
import org.linphone.shiroikuma.SkDeclineMessageDialog
import org.linphone.shiroikuma.SkNumbers
import org.linphone.shiroikuma.SkDeclineMessages
import org.linphone.shiroikuma.SkDialpadViewModel
import org.linphone.shiroikuma.SkHistoryFilters
import org.linphone.shiroikuma.filter.FilterHead
import org.linphone.shiroikuma.filter.FilterModel
import org.linphone.shiroikuma.filter.FilterStyle
import org.linphone.shiroikuma.SkKeepMessageDialog
import org.linphone.shiroikuma.SkReplyFailedDialog
import org.linphone.ui.GenericActivity
import org.linphone.ui.main.contacts.model.ContactNumberOrAddressClickListener
import org.linphone.ui.main.contacts.model.ContactNumberOrAddressModel
import org.linphone.ui.main.contacts.model.NumberOrAddressPickerDialogModel
import org.linphone.ui.main.fragment.AbstractMainFragment
import org.linphone.ui.main.history.adapter.HistoryListAdapter
import org.linphone.ui.main.history.model.CallLogModel
import org.linphone.utils.ConfirmationDialogModel
import org.linphone.ui.main.history.viewmodel.HistoryListViewModel
import org.linphone.utils.AppUtils
import org.linphone.utils.DialogUtils
import org.linphone.utils.Event
import org.linphone.utils.LinphoneUtils
import org.linphone.utils.RecyclerViewHeaderDecoration

@UiThread
class HistoryListFragment : AbstractMainFragment() {
    companion object {
        private const val TAG = "[History List Fragment]"
    }

    private lateinit var binding: HistoryListFragmentBinding

    private lateinit var listViewModel: HistoryListViewModel

    /** shiroikuma fork: the dial panel that slides up over this list. See SkDialpadViewModel. */
    private lateinit var dialpadViewModel: SkDialpadViewModel

    private var dialpadBehavior: BottomSheetBehavior<View>? = null

    private lateinit var adapter: HistoryListAdapter

    private var bottomSheetDialog: BottomSheetDialogFragment? = null

    private val numberOrAddressClickListener = object : ContactNumberOrAddressClickListener {
        @UiThread
        override fun onClicked(model: ContactNumberOrAddressModel) {
            coreContext.postOnCoreThread {
                val address = model.address
                if (address != null) {
                    Log.i("$TAG Starting call to [${address.asStringUriOnly()}]")
                    coreContext.startAudioCall(address)
                }
            }
        }

        override fun onLongPress(model: ContactNumberOrAddressModel) { }
    }

    /**
     * shiroikuma fork: the dial panel is a hideable bottom sheet over the call history, and every
     * digit typed into it becomes the list's filter — so the number being dialled and the calls
     * already made to it are on screen at the same time.
     */
    private fun setUpDialpad() {
        val behavior = BottomSheetBehavior.from(binding.dialpadPanel.root)
        behavior.isHideable = true
        behavior.skipCollapsed = true
        behavior.state = BottomSheetBehavior.STATE_HIDDEN
        behavior.addBottomSheetCallback(
            object : BottomSheetBehavior.BottomSheetCallback() {
                override fun onStateChanged(bottomSheet: View, newState: Int) {
                    if (newState == BottomSheetBehavior.STATE_HIDDEN) {
                        // Dragged shut rather than dismissed by the chevron.
                        dialpadViewModel.onHiddenBySheet()
                    }
                }

                override fun onSlide(bottomSheet: View, slideOffset: Float) { }
            }
        )
        dialpadBehavior = behavior

        dialpadViewModel.visibilityRequestEvent.observe(viewLifecycleOwner) {
            it.consume { visible ->
                behavior.state = if (visible) {
                    BottomSheetBehavior.STATE_EXPANDED
                } else {
                    BottomSheetBehavior.STATE_HIDDEN
                }
            }
        }

        // The digits are the search field's text (白い熊, 2026-12-20): the field filters the
        // list, so what was dialled stays in force and in sight when the panel is put away.
        dialpadViewModel.digits.observe(viewLifecycleOwner) { digits ->
            if (dialpadViewModel.isVisible.value == true && listViewModel.searchFilter.value.orEmpty() != digits) {
                listViewModel.searchFilter.value = digits
            }
        }
        listViewModel.searchFilter.observe(viewLifecycleOwner) { text ->
            // The field's ✕, or text typed there, while the panel is up.
            if (dialpadViewModel.isVisible.value == true && text.orEmpty() != dialpadViewModel.digits.value) {
                dialpadViewModel.replace(if (dialpadViewModel.isDialable(text.orEmpty())) text.orEmpty() else "")
            }
        }
        dialpadViewModel.isVisible.observe(viewLifecycleOwner) { visible ->
            if (!visible) return@observe
            // Coming up, the panel takes over what the field holds: the number it left there,
            // or nothing when the field holds words.
            val field = listViewModel.searchFilter.value.orEmpty().trim()
            if (dialpadViewModel.isDialable(field)) {
                dialpadViewModel.replace(field)
            } else {
                dialpadViewModel.replace("")
                if (field.isNotEmpty()) listViewModel.searchFilter.value = ""
            }
        }

        // Long press on the number field opens its menu: paste, copy, clear, and the sister
        // apps for the number as it stands.
        binding.dialpadPanel.digits.setOnLongClickListener { field ->
            showDialpadNumberMenu(field)
            true
        }

        // While the panel is up, back puts it away rather than leaving the Calls tab.
        requireActivity().onBackPressedDispatcher.addCallback(
            viewLifecycleOwner,
            object : OnBackPressedCallback(false) {
                override fun handleOnBackPressed() {
                    dialpadViewModel.hide()
                }
            }.also { callback ->
                dialpadViewModel.isVisible.observe(viewLifecycleOwner) { visible ->
                    callback.isEnabled = visible
                }
            }
        )
    }

    /**
     * shiroikuma fork: the menu of the dial panel's number field. A row is there only when it
     * has something to act on — Paste when the clipboard holds a number, the others when one is
     * typed; with neither, there is no menu to show and a flash says why.
     */
    private fun showDialpadNumberMenu(field: View) {
        val context = requireContext()
        val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
        val clip = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)?.coerceToText(context)
        val pasted = dialpadViewModel.numberIn(clip)
        val typed = dialpadViewModel.digits.value.orEmpty()
        val isNumber = typed.isNotEmpty() && !typed.contains('@')
        val menus = org.linphone.shiroikuma.SkMenus
        val sisters = org.linphone.shiroikuma.SkSisterApps

        val items = ArrayList<org.linphone.shiroikuma.SkMenus.Item>()
        if (pasted != null) {
            items.add(
                org.linphone.shiroikuma.SkMenus.Item(getString(R.string.sk_dialpad_menu_paste), R.drawable.download_simple, menus.SHARE) {
                    dialpadViewModel.replace(pasted)
                }
            )
        }
        if (typed.isNotEmpty()) {
            items.add(
                org.linphone.shiroikuma.SkMenus.Item(getString(R.string.sk_dialpad_menu_copy), R.drawable.copy, menus.SHARE) {
                    clipboard?.setPrimaryClip(android.content.ClipData.newPlainText("number", typed))
                    org.linphone.shiroikuma.SkFlash.show(
                        requireActivity(),
                        getString(R.string.sk_dialpad_copied),
                        R.drawable.copy
                    )
                }
            )
        }
        if (isNumber) {
            items.add(
                org.linphone.shiroikuma.SkMenus.Item(getString(R.string.sk_dialpad_menu_new_contact), R.drawable.user_plus, menus.CONTACT, true) {
                    sisters.newContact(context, typed)
                }
            )
            items.add(
                org.linphone.shiroikuma.SkMenus.Item(getString(R.string.sk_dialpad_menu_message), R.drawable.chat_teardrop_text, menus.MESSAGE, true) {
                    sisters.openMessages(context, typed)
                }
            )
        }
        if (typed.isNotEmpty()) {
            items.add(
                org.linphone.shiroikuma.SkMenus.Item(getString(R.string.sk_dialpad_menu_clear), R.drawable.trash_simple, menus.DELETE) {
                    dialpadViewModel.replace("")
                }
            )
        }

        if (items.isEmpty()) {
            org.linphone.shiroikuma.SkFlash.show(
                requireActivity(),
                getString(R.string.sk_dialpad_paste_nothing),
                R.drawable.copy,
                org.linphone.shiroikuma.SkFlash.Kind.NOTE
            )
            return
        }
        menus.popup(field, items)
    }

    /**
     * shiroikuma fork: hand a written reply to the sister messenger and say what came of it.
     * Nothing holds a screen up here — the list is still in front — so the keep question and any
     * refusal are plain dialogs over it.
     */
    private fun sendWrittenReply(
        target: SkDeclineMessages.ReplyTarget,
        message: String,
        typed: Boolean
    ) {
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                SkDeclineMessages.send(requireContext(), target, message)
            }
            when (result) {
                is SkDeclineMessages.SendResult.Refused -> {
                    Log.e("$TAG The written reply was refused: [${result.reason}]")
                    SkReplyFailedDialog(requireActivity(), result.reason, message) { }.show()
                }
                is SkDeclineMessages.SendResult.Accepted -> {
                    if (typed &&
                        SkDeclineMessages.isNew(requireContext(), target.callerKey, message)
                    ) {
                        SkKeepMessageDialog(requireActivity(), target.callerKey, message) { }.show()
                    }
                }
            }
        }
    }

    override fun onDefaultAccountChanged() {
        Log.i(
            "$TAG Default account changed, updating avatar in top bar & re-computing call logs"
        )
        listViewModel.filter()
        // shiroikuma fork: the list of the new account is looked at now, and the one left was.
        if (isResumed) sharedViewModel.resetMissedCallsCountEvent.value = Event(true)
    }

    override fun onSlidingPaneClosed() {
        listViewModel.currentlyDisplayedItemId = ""
        adapter.resetSelection()
    }

    override fun onCreateAnimation(transit: Int, enter: Boolean, nextAnim: Int): Animation? {
        if (findNavController().currentDestination?.id == R.id.startCallFragment ||
            findNavController().currentDestination?.id == R.id.meetingWaitingRoomFragment
        ) {
            // Holds fragment in place while new fragment slides over it
            return AnimationUtils.loadAnimation(activity, R.anim.hold)
        }
        return super.onCreateAnimation(transit, enter, nextAnim)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        adapter = HistoryListAdapter()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        binding = HistoryListFragmentBinding.inflate(layoutInflater)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        listViewModel = ViewModelProvider(this)[HistoryListViewModel::class.java]
        if (!listViewModel.keepCallsFilterOnViewRecreation) {
            listViewModel.showAllCalls()
            listViewModel.skSetFilters(SkHistoryFilters.NONE)
        }
        listViewModel.keepCallsFilterOnViewRecreation = false

        dialpadViewModel = ViewModelProvider(this)[SkDialpadViewModel::class.java]

        binding.lifecycleOwner = viewLifecycleOwner
        binding.viewModel = listViewModel
        binding.dialpad = dialpadViewModel
        observeToastEvents(listViewModel)

        setUpDialpad()
        skSetUpFilters()

        binding.historyList.setHasFixedSize(true)
        binding.historyList.layoutManager = LinearLayoutManager(requireContext())

        val headerItemDecoration = RecyclerViewHeaderDecoration(requireContext(), adapter)
        binding.historyList.addItemDecoration(headerItemDecoration)

        // shiroikuma fork: sweeping a call's row aside, either way, dials it — what its handset
        // does (白い熊, 2026-11-20). Not a meeting's row, which has no handset either.
        fun sweptModel(holder: androidx.recyclerview.widget.RecyclerView.ViewHolder) =
            (holder as? HistoryListAdapter.CallLogViewHolder)?.binding?.model?.takeIf { !it.wasConference }
        androidx.recyclerview.widget.ItemTouchHelper(
            org.linphone.shiroikuma.SkSwipeToCall(
                canCall = { sweptModel(it) != null },
                onCall = { holder ->
                    val model = sweptModel(holder)
                    val index = holder.bindingAdapterPosition
                    if (index >= 0) adapter.notifyItemChanged(index)
                    if (model != null) adapter.callLogCallBackClickedEvent.value = Event(model)
                }
            )
        ).attachToRecyclerView(binding.historyList)

        adapter.callLogLongClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                // shiroikuma fork: what the blocked numbers would know this caller by, if anything
                val blockKey = SkBlocked.keyOf(model.address)
                val blocked = SkBlocked.isBlocked(requireContext(), blockKey)
                val modalBottomSheet = HistoryMenuDialogFragment(
                    model.friendExists,
                    { // onDismiss
                        adapter.resetActivated()
                    },
                    { // onAddToContact
                        // shiroikuma fork: contacts are made in the address book app
                        openInAddressBook(model)
                    },
                    { // onGoToContact
                        openInAddressBook(model)
                    },
                    { // onCopyNumberOrAddressToClipboard
                        copyNumberOrAddressToClipboard(model.address)
                    },
                    { // onDeleteCallLog
                        showDeleteConfirmationDialog(model)
                    },
                    // shiroikuma fork: what the row's own icons do, and the written reply to a
                    // missed call, which has no icon of its own any more.
                    showMessage = model.skPhoneNumber.isNotEmpty(),
                    showReply = model.skIsMissed && !model.wasConference,
                    onCall = { adapter.callLogCallBackClickedEvent.value = Event(model) },
                    onMessage = { adapter.callLogMessageClickedEvent.value = Event(model) },
                    onReply = { adapter.callLogReplyClickedEvent.value = Event(model) },
                    showBlock = blockKey != null && !model.wasConference,
                    isBlocked = blocked,
                    onBlock = { blockKey?.let { skBlockOrUnblock(model, it, blocked) } },
                    showOnlineId = skCanIdOnline(model),
                    onOnlineId = { skIdOnline(model) }
                )
                modalBottomSheet.show(parentFragmentManager, HistoryMenuDialogFragment.TAG)
                bottomSheetDialog = modalBottomSheet
            }
        }

        // shiroikuma fork: tapping a record narrows this list to that person's calls (see
        // HistoryListViewModel.SkContactFilter); it used to open upstream's detail page.
        adapter.callLogClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                adapter.resetSelection()
                if (listViewModel.skContactFilter.value == null) {
                    listViewModel.skShowCallsWith(model)
                }
            }
        }

        val contactFilterBack = object : OnBackPressedCallback(false) {
            override fun handleOnBackPressed() {
                listViewModel.skClearContactFilter()
            }
        }
        requireActivity().onBackPressedDispatcher.addCallback(viewLifecycleOwner, contactFilterBack)
        listViewModel.skContactFilter.observe(viewLifecycleOwner) { filter ->
            contactFilterBack.isEnabled = filter != null
        }

        // shiroikuma fork: write back to a missed call from the list. Same picker as the
        // incoming-call screen, without the declining — the call is long over.
        adapter.callLogReplyClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                coreContext.postOnCoreThread {
                    val target = SkDeclineMessages.targetOf(
                        model.skCallLog,
                        model.avatarModel.contactName.orEmpty()
                    )
                    coreContext.postOnMainThread {
                        if (target == null) {
                            Log.e("$TAG No number to write back to on that record")
                            (requireActivity() as GenericActivity).showRedToast(
                                getString(R.string.sk_call_decline_no_did),
                                R.drawable.warning_circle
                            )
                        } else {
                            SkDeclineMessageDialog(
                                requireActivity(),
                                target.name,
                                target.callerKey,
                                target.did
                            ) { message, typed ->
                                sendWrittenReply(target, message, typed)
                            }.show()
                        }
                    }
                }
            }
        }

        // shiroikuma fork: 全 chosen or left — the list is another list now.
        SkAllAccounts.selected.observe(viewLifecycleOwner) {
            listViewModel.scrollToTopOnNextUpdate = true
            // Not applyFilter(): that one does nothing while the search text stays the same, and
            // 全 kept showing the list of the tab it was reached from (白い熊, 2026-11-26).
            listViewModel.filter()
            // The list chosen is looked at now, and the one left was (SkMissedCalls.shown).
            if (isResumed) sharedViewModel.resetMissedCallsCountEvent.value = Event(true)
        }

        // shiroikuma fork: a 臨 number or a badge colour was set — the badges are other badges.
        SkAccountNumbers.version.observe(viewLifecycleOwner) {
            adapter.notifyDataSetChanged()
        }

        // shiroikuma fork: the sister dialer's theme changed — repaint the rows.
        SkDenwaStyle.version.observe(viewLifecycleOwner) {
            adapter.notifyDataSetChanged()
            binding.historyList.invalidateItemDecorations()
        }

        // shiroikuma fork: the row's envelope, its ⋮ and its picture.
        adapter.callLogMessageClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                SkSisterApps.openMessages(requireContext(), model.skPhoneNumber)
            }
        }

        adapter.callLogMenuClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                adapter.callLogLongClickedEvent.value = Event(model)
            }
        }

        // shiroikuma fork: a tap on a row's 臨N badge — what that call was made through.
        adapter.callLogBadgeClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                org.linphone.shiroikuma.SkCallStampDialog(requireActivity(), model).show()
            }
        }

        adapter.callLogAvatarClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                openInAddressBook(model)
            }
        }

        adapter.callLogCallBackClickedEvent.observe(viewLifecycleOwner) {
            it.consume { model ->
                coreContext.postOnCoreThread { core ->
                    val conferenceInfo = core.findConferenceInformationFromUri(model.address)
                    if (conferenceInfo != null) {
                        Log.i(
                            "$TAG Going to waiting room for conference [${conferenceInfo.subject}]"
                        )
                        sharedViewModel.goToMeetingWaitingRoomEvent.postValue(
                            Event(model.address.asStringUriOnly())
                        )
                    } else {
                        Log.i("$TAG Starting call to [${model.address.asStringUriOnly()}]")
                        // shiroikuma fork: back through the account this row's call used. When
                        // that account is gone, startCall falls back to the selected one.
                        coreContext.startAudioCall(model.address, localAddress = model.skLocalAddress)
                    }
                }
            }
        }

        // shiroikuma fork: a long hold on the phone icon of a row that can go through an Odorik
        // line asks which way to call — the provider's callback first, the ordinary call second.
        // On any other row there is nothing to choose, and the hold does nothing.
        adapter.callLogCallLongClickedEvent.observe(viewLifecycleOwner) {
            it.consume { (model, icon) ->
                if (model.wasConference) return@consume
                coreContext.postOnCoreThread { core ->
                    val account = SkOdorikCallback.accountFor(core, model.skIdentity) ?: return@postOnCoreThread
                    val identity = account.params.identityAddress?.asStringUriOnly()
                    val number = model.address.username.orEmpty()
                    coreContext.postOnMainThread {
                        if (!isAdded || !icon.isAttachedToWindow) return@postOnMainThread
                        SkMenus.popup(
                            icon,
                            listOf(
                                SkMenus.Item(getString(R.string.sk_callback_menu_callback), R.drawable.phone_call, SkMenus.CALL) {
                                    orderCallback(identity, number)
                                },
                                SkMenus.Item(getString(R.string.sk_callback_menu_call), R.drawable.phone, SkMenus.CALL) {
                                    adapter.callLogCallBackClickedEvent.value = Event(model)
                                }
                            )
                        )
                    }
                }
            }
        }

        adapter.callFriendClickedEvent.observe(viewLifecycleOwner) {
            it.consume { friend ->
                coreContext.postOnCoreThread {
                    val singleAvailableAddress = LinphoneUtils.getSingleAvailableAddressForFriend(friend)
                    if (singleAvailableAddress != null) {
                        Log.i(
                            "$TAG Only 1 SIP address or phone number found for contact [${friend.name}], using it"
                        )
                        coreContext.startAudioCall(singleAvailableAddress)
                    } else {
                        val list = friend.getListOfSipAddressesAndPhoneNumbers(numberOrAddressClickListener)
                        Log.i(
                            "$TAG [${list.size}] numbers or addresses found for contact [${friend.name}], showing selection dialog"
                        )
                        coreContext.postOnMainThread {
                            showNumbersOrAddressesDialog(list)
                        }
                    }
                }
            }
        }

        adapter.callAddressClickedEvent.observe(viewLifecycleOwner) {
            it.consume { address ->
                Log.i("$TAG Starting call to [${address.asStringUriOnly()}]")
                coreContext.startAudioCall(address)
            }
        }

        listViewModel.callLogs.observe(viewLifecycleOwner) {
            // shiroikuma fork: the dialled digits are marked in every row; rows the list keeps
            // are not rebound by it, so a changed filter redraws them all.
            val matchDigits = org.linphone.shiroikuma.SkNumbers.typedDigits(listViewModel.searchFilter.value)
            val redraw = matchDigits != adapter.skMatchDigits
            adapter.skMatchDigits = matchDigits
            if (listViewModel.scrollToTopOnNextUpdate) {
                listViewModel.scrollToTopOnNextUpdate = false
                adapter.submitList(it) {
                    if (redraw) adapter.notifyItemRangeChanged(0, adapter.itemCount)
                    binding.historyList.scrollToPosition(0)
                    skFilterHead?.bringBack()
                }
            } else {
                adapter.submitList(it) {
                    if (redraw) adapter.notifyItemRangeChanged(0, adapter.itemCount)
                }
            }

            // Wait for adapter to have items before setting it in the RecyclerView,
            // otherwise scroll position isn't retained
            if (binding.historyList.adapter != adapter) {
                binding.historyList.adapter = adapter
            }

            coreContext.postOnMainThreadDelayed( {
                // Delay update to give the adapter enough time to update the list first
                if (listViewModel.currentlyDisplayedItemId.isNotEmpty()) {
                    val index = it.orEmpty().indexOfFirst { callLog ->
                        callLog.callLogModel?.id == listViewModel.currentlyDisplayedItemId
                    }
                    Log.i("$TAG Found call log with ID [${listViewModel.currentlyDisplayedItemId}] at index [$index]")
                    adapter.notifyItemHasBeenSelected(index)
                } else {
                    Log.i("$TAG No currently selected item ID")
                }
            }, 200)

            Log.i("$TAG Call logs ready with [${it.size}] items")
            listViewModel.fetchInProgress.value = false
        }

        listViewModel.historyInsertedEvent.observe(viewLifecycleOwner) {
            it.consume {
                // Scroll to top to display latest call log
                binding.historyList.scrollToPosition(0)
            }
        }

        listViewModel.historyDeletedEvent.observe(viewLifecycleOwner) {
            it.consume {
                Log.w("$TAG All call logs have been deleted")
                (requireActivity() as GenericActivity).showGreenToast(
                    getString(R.string.call_history_deleted_toast),
                    R.drawable.check
                )
            }
        }

        sharedViewModel.forceRefreshCallLogsListEvent.observe(viewLifecycleOwner) {
            it.consume {
                Log.i("$TAG Re-compute call log history")
                listViewModel.filter()
            }
        }

        sharedViewModel.goToMeetingWaitingRoomEvent.observe(viewLifecycleOwner) {
            it.consume { uri ->
                if (findNavController().currentDestination?.id == R.id.historyListFragment) {
                    Log.i("$TAG Navigating to meeting waiting room fragment with URI [$uri]")
                    val action =
                        HistoryListFragmentDirections.actionHistoryListFragmentToMeetingWaitingRoomFragment(
                            uri
                        )
                    findNavController().navigate(action)
                }
            }
        }

        binding.setDeleteAllClickListener {
            showDeleteAllConfirmationDialog()
        }

        // shiroikuma fork: the FAB raises the dial panel over this list instead of navigating
        // to upstream's separate "new call" screen. Nothing is left behind, so there is nothing
        // to come back from.
        binding.setStartCallClickListener {
            dialpadViewModel.show()
        }

        // AbstractMainFragment related

        listViewModel.title.value = getString(R.string.bottom_navigation_calls_label)
        setViewModel(listViewModel)
        initViews(
            binding.slidingPaneLayout,
            binding.topBar,
            binding.bottomNavBar,
            R.id.historyListFragment
        )
    }

    override fun onDestroyView() {
        if (::listViewModel.isInitialized) {
            listViewModel.keepCallsFilterOnViewRecreation = requireActivity().isChangingConfigurations
        }
        skFilterHead = null

        super.onDestroyView()
    }

    override fun onPause() {
        super.onPause()

        bottomSheetDialog?.dismiss()
        bottomSheetDialog = null
        SkBlocked.removeListener(skBlockedChanged)
        org.linphone.shiroikuma.SkOnlineId.removeListener(skBlockedChanged)
        // shiroikuma fork: a call missed while this list stood open was seen in it.
        coreContext.postOnCoreThread { org.linphone.shiroikuma.SkMissedCalls.left(coreContext.context) }
    }

    // shiroikuma fork: a caller was blocked or unblocked — from the row's menu, the register's
    // dialog or an import — and every row of that caller carries the mark. Told from any thread.
    @SuppressLint("NotifyDataSetChanged")
    private val skBlockedChanged: () -> Unit = {
        activity?.runOnUiThread {
            if (view != null && binding.historyList.adapter === adapter) {
                adapter.notifyDataSetChanged()
                // The list may be narrowed to exactly what has just changed.
                if (listViewModel.skFilters.value?.blocked == true) listViewModel.filter()
            }
        }
    }

    // notifyDataSetChanged is the point below: every visible row has to re-read the settings.
    @SuppressLint("NotifyDataSetChanged")
    override fun onResume() {
        super.onResume()

        SkBlocked.addListener(skBlockedChanged)
        // A name found online for a caller who is ringing now belongs on that caller's rows.
        org.linphone.shiroikuma.SkOnlineId.addListener(skBlockedChanged)
        Log.i("$TAG Fragment is resumed, resetting missed calls count")
        sharedViewModel.resetMissedCallsCountEvent.value = Event(true)
        sharedViewModel.refreshDrawerMenuAccountsListEvent.value = Event(false)

        if (shouldRefreshDataInOnResume()) {
            Log.i("$TAG Keep app alive setting is enabled, refreshing view just in case")
            listViewModel.filter()
        }

        // shiroikuma fork: how a record reads — the day headlines, the time and duration formats,
        // the fonts and the colours — is all settable on the UI page, and the rows already on
        // screen were bound under the settings as they were then. Re-bind them, and let the
        // headline decoration measure itself again in case it has just been turned on or off.
        if (binding.historyList.adapter === adapter) {
            adapter.notifyDataSetChanged()
            binding.historyList.invalidateItemDecorations()
        }
    }

    // ---- shiroikuma fork: the filters under the search field (SkHistoryFilters, FilterHead) ----

    private var skFilterHead: FilterHead? = null

    private fun skSetUpFilters() {
        val head = FilterHead(requireContext(), SkHistoryFilters.SCREEN)
        skFilterHead = head
        binding.skFilterHolder.addView(head)
        head.attachScrolling(binding.historyList)

        fun now() = listViewModel.skFilters.value ?: SkHistoryFilters.NONE
        head.setListener(object : FilterHead.Listener {
            override fun onClearAll() = listViewModel.skClearEverything()

            override fun onState(stateId: String?) = listViewModel.skSetFilters(now().copy(state = stateId))

            override fun onChip(group: FilterModel.Group, chip: FilterModel.Chip) =
                listViewModel.skSetFilters(now().tapped(chip.id))

            override fun onTokenRemoved(group: FilterModel.Group, chip: FilterModel.Chip) =
                listViewModel.skSetFilters(now().without(chip.id))

            override fun onTokenTapped(group: FilterModel.Group, chip: FilterModel.Chip): Boolean {
                if (SkHistoryFilters.partner(chip.id) == null) return false
                listViewModel.skSetFilters(now().tapped(chip.id))
                return true
            }
        })
        binding.topBar.skFilterClearAll.setOnClickListener { listViewModel.skClearEverything() }
        listViewModel.skFilters.observe(viewLifecycleOwner) { skShowFilters() }
        listViewModel.skCounts.observe(viewLifecycleOwner) { skShowFilters() }
        listViewModel.skContactFilter.observe(viewLifecycleOwner) { skShowFilters() }
        listViewModel.searchFilter.observe(viewLifecycleOwner) { skShowFilters() }
    }

    /** The head redrawn, and the count with its ✕ inside the search field. */
    private fun skShowFilters() {
        val context = context ?: return
        val filters = listViewModel.skFilters.value ?: SkHistoryFilters.NONE
        val counts = listViewModel.skCounts.value
        skFilterHead?.setModel(filters.model(context, counts))

        val narrowed = filters.any || listViewModel.skContactFilter.value != null
        val searched = !listViewModel.searchFilter.value.isNullOrEmpty()
        val clear = binding.topBar.skFilterClearAll
        // The field's own ✕ empties the text; this one is for the filters.
        clear.visibility = if (narrowed) View.VISIBLE else View.GONE
        clear.setColorFilter(FilterStyle.color(context, FilterStyle.CLEAR_ALL))
        val count = binding.topBar.skFilterCount
        count.visibility = if (counts == null) View.GONE else View.VISIBLE
        counts ?: return
        val text = android.text.SpannableStringBuilder(counts.found.toString())

        fun ink(from: Int, key: String) = text.setSpan(
            android.text.style.ForegroundColorSpan(FilterStyle.color(context, key)),
            from,
            text.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        text.setSpan(
            android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
            0,
            text.length,
            android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
        )
        ink(0, FilterStyle.COUNT_FOUND)
        if (narrowed || searched) {
            val from = text.length
            text.append(" / ").append(counts.total.toString())
            ink(from, FilterStyle.COUNT_TOTAL)
        }
        count.text = text
    }

    /** shiroikuma fork: order the provider's callback to [number], and say how the order went. */
    private fun orderCallback(identity: String?, number: String) {
        val activity = requireActivity() as GenericActivity
        SkOdorikCallback.order(requireContext(), identity, number) { outcome ->
            if (activity.isFinishing || activity.isDestroyed) return@order
            if (outcome.ok) {
                activity.showGreenToast(outcome.message, R.drawable.phone_call)
            } else {
                activity.showRedToast(outcome.message, R.drawable.warning_circle)
            }
        }
    }

    private fun copyNumberOrAddressToClipboard(address: Address?) {
        if (address != null) {
            val username = address.username.orEmpty()
            if (username.isNotEmpty() && (username.startsWith("+") || username.isDigitsOnly())) {
                Log.i("$TAG Adding phone number [$username] into clipboard")
                if (AppUtils.copyToClipboard(requireContext(), AppUtils.getString(R.string.phone_number), username)) {
                    (requireActivity() as GenericActivity).showGreenToast(
                        getString(R.string.phone_number_copied_to_clipboard_toast),
                        R.drawable.check
                    )
                }
            } else {
                val sipUri = address.asStringUriOnly()
                Log.i("$TAG Adding SIP address [$sipUri] into clipboard")
                if (AppUtils.copyToClipboard(requireContext(), AppUtils.getString(R.string.sip_address), sipUri)) {
                    (requireActivity() as GenericActivity).showGreenToast(
                        getString(R.string.sip_address_copied_to_clipboard_toast),
                        R.drawable.check
                    )
                }
            }
        }
    }

    private fun showDeleteAllConfirmationDialog() {
        val model = ConfirmationDialogModel()
        val dialog = DialogUtils.getRemoveAllCallLogsConfirmationDialog(
            requireActivity(),
            model
        )

        model.dismissEvent.observe(viewLifecycleOwner) {
            it.consume {
                dialog.dismiss()
            }
        }

        model.confirmEvent.observe(viewLifecycleOwner) {
            it.consume {
                Log.w("$TAG Removing all call entries from database")
                listViewModel.removeAllCallLogs()
                dialog.dismiss()
            }
        }

        dialog.show()
    }

    /**
     * shiroikuma fork: the history menu's Block / Unblock row. Blocking asks first, with the same
     * red pill as the call screen; unblocking is the harmless direction and just happens.
     */
    private fun skBlockOrUnblock(model: CallLogModel, key: String, blocked: Boolean) {
        val activity = requireActivity() as GenericActivity
        val number = model.address.username.orEmpty()
        // A caller in no address book is named by the number: the provider's "name" for them is
        // the number and the tail of the line it rang, which is not a name (SkNumbers).
        val name = if (model.skNameOverride.isEmpty()) model.avatarModel.contactName.orEmpty() else ""
        val who = name.ifEmpty { SkNumbers.format(number) }
        if (blocked) {
            SkBlocked.remove(activity, key)
            activity.showGreenToast(getString(R.string.sk_unblock_done, who), R.drawable.sk_prohibit)
            return
        }
        SkBlockConfirmDialog(activity, who) {
            SkBlocked.add(activity, key, number, name)
            activity.showGreenToast(getString(R.string.sk_block_done, who), R.drawable.sk_prohibit)
        }
    }

    /**
     * shiroikuma fork: whether the menu offers “ID online” for this row — a number in no address
     * book, of a country there is a source for, with the lookups switched on. See SkOnlineId.
     */
    private fun skCanIdOnline(model: CallLogModel): Boolean {
        if (model.wasConference || model.friendExists) return false
        val context = requireContext()
        val key = org.linphone.shiroikuma.SkOnlineId.keyOf(model.address.username)
        return org.linphone.shiroikuma.SkOnlineId.enabled(context) &&
            org.linphone.shiroikuma.SkOnlineId.isCovered(key)
    }

    /**
     * shiroikuma fork: the menu's “ID online”. A name that is found needs no word — the rows of
     * that number take it, through the listener this list already has; finding nothing, or not
     * getting through, is said in a flash.
     */
    private fun skIdOnline(model: CallLogModel) {
        val activity = requireActivity() as GenericActivity
        val key = org.linphone.shiroikuma.SkOnlineId.keyOf(model.address.username) ?: return
        val who = SkNumbers.format(model.address.username.orEmpty())
        org.linphone.shiroikuma.SkOnlineId.lookUp(activity, key) { outcome ->
            val message = when (outcome) {
                org.linphone.shiroikuma.SkOnlineId.Outcome.FOUND -> return@lookUp
                org.linphone.shiroikuma.SkOnlineId.Outcome.NOTHING ->
                    if (org.linphone.shiroikuma.SkOnlineId.networkOf(activity, key).isEmpty()) {
                        R.string.sk_online_id_nothing
                    } else {
                        R.string.sk_online_id_network
                    }
                org.linphone.shiroikuma.SkOnlineId.Outcome.FAILED -> R.string.sk_online_id_failed
            }
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                // In the middle of the display and in our own colours, not upstream's toast.
                val failed = outcome == org.linphone.shiroikuma.SkOnlineId.Outcome.FAILED
                org.linphone.shiroikuma.SkFlash.show(
                    activity,
                    activity.getString(message, who, org.linphone.shiroikuma.SkOnlineId.networkOf(activity, key)),
                    if (failed) R.drawable.warning_circle else R.drawable.globe_hemisphere_west,
                    if (failed) {
                        org.linphone.shiroikuma.SkFlash.Kind.WRONG
                    } else {
                        org.linphone.shiroikuma.SkFlash.Kind.DONE
                    }
                )
            }
        }
    }

    private fun showDeleteConfirmationDialog(callLogModel: CallLogModel) {
        val dialogModel = ConfirmationDialogModel()
        val dialog = DialogUtils.getRemoveCallLogConfirmationDialog(
            requireActivity(),
            dialogModel
        )

        dialogModel.dismissEvent.observe(viewLifecycleOwner) {
            it.consume {
                dialog.dismiss()
            }
        }

        dialogModel.confirmEvent.observe(viewLifecycleOwner) {
            it.consume {
                Log.i("$TAG Deleting call log with ref key or call ID [${callLogModel.id}]")
                callLogModel.delete()
                listViewModel.filter()
                dialog.dismiss()
            }
        }

        dialog.show()
    }

    private fun showNumbersOrAddressesDialog(list: List<ContactNumberOrAddressModel>) {
        val numberOrAddressModel = NumberOrAddressPickerDialogModel(list)
        val dialog =
            DialogUtils.getNumberOrAddressPickerDialog(
                requireActivity(),
                numberOrAddressModel
            )

        numberOrAddressModel.dismissEvent.observe(viewLifecycleOwner) { event ->
            event.consume {
                dialog.dismiss()
            }
        }

        dialog.show()
    }

    /**
     * shiroikuma fork: the contact behind a record, in the address book app — its page when the
     * record matched a contact there, its editor with the number filled in when it did not. A
     * record whose other party is a SIP name and not a number has nothing to hand over.
     */
    private fun openInAddressBook(model: CallLogModel) {
        val contactId = SkRenrakusaki.contactIdOf(model.avatarModel.friend)
        if (contactId != null) {
            SkSisterApps.viewContact(requireContext(), contactId)
        } else if (model.skPhoneNumber.isNotEmpty()) {
            SkSisterApps.newContact(requireContext(), model.skPhoneNumber, model.skOnlineName)
        }
    }
}
