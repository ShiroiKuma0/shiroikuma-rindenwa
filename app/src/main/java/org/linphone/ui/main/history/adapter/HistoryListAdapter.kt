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
package org.linphone.ui.main.history.adapter

import android.content.res.ColorStateList
import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.UiThread
import androidx.databinding.DataBindingUtil
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import org.linphone.shiroikuma.SkDenwaStyle
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.R
import org.linphone.core.Address
import org.linphone.core.Friend
import org.linphone.databinding.GenericAddressPickerListDecorationBinding
import org.linphone.databinding.HistoryListCellBinding
import org.linphone.databinding.HistoryListContactSuggestionCellBinding
import org.linphone.databinding.SkHistoryDayDecorationBinding
import org.linphone.shiroikuma.SkCallLog
import org.linphone.shiroikuma.SkStyler
import org.linphone.ui.GenericListAdapter
import org.linphone.ui.main.history.model.CallLogModel
import org.linphone.ui.main.history.model.CallLogModelWrapper
import org.linphone.ui.main.model.ConversationContactOrSuggestionModel
import org.linphone.utils.AppUtils
import org.linphone.utils.Event
import org.linphone.utils.HeaderAdapter

class HistoryListAdapter :
    GenericListAdapter<CallLogModelWrapper, RecyclerView.ViewHolder>(CallLogDiffCallback()),
    HeaderAdapter {
    companion object {
        private const val CALL_LOG_TYPE = 0
        private const val CONTACT_TYPE = 1
        private const val SUGGESTION_TYPE = 2
    }

    val callLogClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    val callLogLongClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    /** shiroikuma fork: a long hold on a row's phone icon — callback or call, asked at the icon. */
    val callLogCallLongClickedEvent: MutableLiveData<Event<Pair<CallLogModel, android.view.View>>> by lazy {
        MutableLiveData()
    }

    /** shiroikuma fork: the Message button on a missed call. */
    val callLogReplyClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    val callLogCallBackClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    /** shiroikuma fork: the envelope — open the messenger on this number. */
    val callLogMessageClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    /** shiroikuma fork: the row's ⋮. */
    val callLogMenuClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    /** shiroikuma fork: the picture — open the contact in the address book. */
    val callLogBadgeClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData<Event<CallLogModel>>()
    }

    val callLogAvatarClickedEvent: MutableLiveData<Event<CallLogModel>> by lazy {
        MutableLiveData()
    }

    /**
     * shiroikuma fork: the digits dialled into the panel, marked wherever a row shows them, so
     * that it is apparent why the row was found (白い熊, 2026-12-20). Empty when the filter is
     * not a number. Set by the fragment, which redraws the rows when it changes.
     */
    var skMatchDigits: String = ""

    val callFriendClickedEvent: MutableLiveData<Event<Friend>> by lazy {
        MutableLiveData()
    }

    val callAddressClickedEvent: MutableLiveData<Event<Address>> by lazy {
        MutableLiveData()
    }

    override fun displayHeaderForPosition(position: Int): Boolean {
        if (getItemViewType(position) == CALL_LOG_TYPE) {
            // shiroikuma fork: one headline per calendar day, standing above that day's calls.
            // Upstream showed nothing at all here — the whole history was one undivided run.
            if (!SkCallLog.dayHeadersEnabled(coreContext.context)) return false
            if (position == 0) return true
            if (getItemViewType(position - 1) != CALL_LOG_TYPE) return true
            return dayKeyAt(position) != dayKeyAt(position - 1)
        }

        // The contacts / suggestions sections below the history keep their own titles.
        if (position == 0) return true
        return getItemViewType(position) != getItemViewType(position - 1)
    }

    override fun getHeaderViewForPosition(
        context: Context,
        position: Int
    ): View {
        if (getItemViewType(position) == CALL_LOG_TYPE) {
            return dayHeaderView(context, position)
        }

        val binding = GenericAddressPickerListDecorationBinding.inflate(
            LayoutInflater.from(context)
        )
        binding.header.text = when (getItemViewType(position)) {
            SUGGESTION_TYPE -> {
                AppUtils.getString(R.string.generic_address_picker_suggestions_list_title)
            }
            else -> {
                AppUtils.getString(R.string.generic_address_picker_contacts_list_title)
            }
        }
        return binding.root
    }

    /** shiroikuma fork: the day headline itself — its text from the settings, its look from the UI page. */
    private fun dayHeaderView(context: Context, position: Int): View {
        val binding = SkHistoryDayDecorationBinding.inflate(LayoutInflater.from(context))
        // shiroikuma fork: the layout carries no colour; the ground takes its role here.
        binding.root.setBackgroundColor(org.linphone.shiroikuma.SkRoles.color(context, "sk_surface"))
        val timestamp = modelAt(position)?.timestamp
        binding.skDayText.text = if (timestamp != null) {
            SkCallLog.dayText(context, timestamp)
        } else {
            ""
        }
        SkStyler.styleDayHeader(
            binding.root,
            binding.skDayDivider,
            binding.skDayText,
            binding.skDayUnderline
        )
        return binding.root
    }

    private fun dayKeyAt(position: Int): String = modelAt(position)?.dayKey.orEmpty()

    /**
     * The decoration asks about positions while the list is being replaced, so — exactly as
     * [getItemViewType] already does — an out-of-range ask is answered instead of thrown.
     */
    private fun modelAt(position: Int): CallLogModel? {
        return try {
            getItem(position).callLogModel
        } catch (ioobe: IndexOutOfBoundsException) {
            null
        }
    }

    override fun getItemViewType(position: Int): Int {
        try {
            val model = getItem(position)
            return if (model.isCallLog) {
                CALL_LOG_TYPE
            } else if (model.contactModel?.friend != null) {
                CONTACT_TYPE
            } else {
                SUGGESTION_TYPE
            }
        } catch (ioobe: IndexOutOfBoundsException) {

        }
        return CALL_LOG_TYPE
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return when (viewType) {
            CALL_LOG_TYPE -> {
                val binding: HistoryListCellBinding = DataBindingUtil.inflate(
                    LayoutInflater.from(parent.context),
                    R.layout.history_list_cell,
                    parent,
                    false
                )
                val viewHolder = CallLogViewHolder(binding)
                binding.apply {
                    lifecycleOwner = parent.findViewTreeLifecycleOwner()

                    setOnClickListener {
                        selectBindingRoot(this, viewHolder.bindingAdapterPosition)
                        callLogClickedEvent.value = Event(model!!)
                    }

                    setOnLongClickListener {
                        activateBindingRoot(this, viewHolder.bindingAdapterPosition)
                        callLogLongClickedEvent.value = Event(model!!)
                        true
                    }

                    setOnCallClickListener {
                        callLogCallBackClickedEvent.value = Event(model!!)
                    }

                    // shiroikuma fork
                    call.setOnLongClickListener { icon ->
                        model?.let { callLogCallLongClickedEvent.value = Event(Pair(it, icon)) }
                        true
                    }
                    setOnMessageClickListener {
                        callLogMessageClickedEvent.value = Event(model!!)
                    }
                    setOnMenuClickListener {
                        callLogMenuClickedEvent.value = Event(model!!)
                    }
                    avatar.root.setOnClickListener {
                        model?.let { callLogAvatarClickedEvent.value = Event(it) }
                    }
                    // shiroikuma fork: the badge opens what the call was made through.
                    skBadge.setOnClickListener {
                        model?.let { callLogBadgeClickedEvent.value = Event(it) }
                    }
                }
                viewHolder
            }
            else -> {
                val binding: HistoryListContactSuggestionCellBinding = DataBindingUtil.inflate(
                    LayoutInflater.from(parent.context),
                    R.layout.history_list_contact_suggestion_cell,
                    parent,
                    false
                )
                binding.apply {
                    lifecycleOwner = parent.findViewTreeLifecycleOwner()

                    setOnCallClickListener {
                        val friend = model?.friend
                        // shiroikuma fork: a contact found by a number calls that number.
                        if (model?.skNumber != null) {
                            callAddressClickedEvent.value = Event(model!!.address)
                        } else if (friend != null) {
                            callFriendClickedEvent.value = Event(friend)
                        } else {
                            callAddressClickedEvent.value = Event(model!!.address)
                        }
                    }
                }
                ContactSuggestionViewHolder(binding)
            }
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (getItemViewType(position)) {
            CALL_LOG_TYPE -> (holder as CallLogViewHolder).bind(getItem(position).callLogModel!!)
            else -> (holder as ContactSuggestionViewHolder).bind(getItem(position).contactModel!!)
        }
    }

    inner class CallLogViewHolder(
        val binding: HistoryListCellBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        @UiThread
        fun bind(callLogModel: CallLogModel) {
            with(binding) {
                model = callLogModel

                setBindingRootSelectedAndActivatedIfNeeded(binding, bindingAdapterPosition)

                // shiroikuma fork: spacings, per-line fonts, the arrow's colour and the record
                // divider are all 白い熊-settable, and rows are recycled, so they are re-applied
                // on every bind.
                SkStyler.styleCallHistoryRow(
                    row = binding.root,
                    // The picture is sized from the row's own height (SkDenwaStyle.fitPicture),
                    // not from the fixed size on the UI page.
                    avatar = null,
                    name = binding.callLogDisplayName,
                    number = binding.numberLabel,
                    time = binding.dateTime,
                    durationSeparator = binding.durationSeparator,
                    duration = binding.duration,
                    directionIcon = binding.callStatus,
                    direction = callLogModel.direction,
                    rowDivider = binding.separator
                )
                executePendingBindings()

                // shiroikuma fork: and over that, the sister dialer's own look, when it serves
                // one — the two call histories are meant to read as one list. After the binding
                // has written the texts, because part of it is a colour inside line 2's text.
                SkDenwaStyle.applyToRow(binding, callLogModel.direction, callLogModel.skUnanswered)
                SkDenwaStyle.fitCountry(binding)
                // The dialled digits, marked in the number and in a name that is a number.
                if (skMatchDigits.isNotEmpty()) {
                    val context = root.context
                    numberLabel.text = org.linphone.shiroikuma.SkNumbers.highlight(context, numberLabel.text ?: "", skMatchDigits)
                    callLogDisplayName.text = org.linphone.shiroikuma.SkNumbers.highlight(context, callLogDisplayName.text ?: "", skMatchDigits)
                }
                SkDenwaStyle.fitPicture(binding)
                SkDenwaStyle.fitActions(binding)
                // No line under the last call of a day: the day's own line follows it.
                val next = bindingAdapterPosition + 1
                val nextDay = if (next in 1 until itemCount) getItem(next).callLogModel?.dayKey else null
                if (nextDay != callLogModel.dayKey) separator.visibility = View.GONE
                // The badge in the colours of its number (SkAccountNumbers), which no theme
                // overrides — two accounts are told apart by them at a glance.
                // Those of the day the call was made, where its stamp kept them.
                val (ground, text) = callLogModel.skBadgeColors(root.context)
                skBadge.backgroundTintList = ColorStateList.valueOf(ground)
                skBadge.setTextColor(text)
            }
        }
    }

    inner class ContactSuggestionViewHolder(
        val binding: HistoryListContactSuggestionCellBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        @UiThread
        fun bind(conversationContactOrSuggestionModel: ConversationContactOrSuggestionModel) {
            with(binding) {
                model = conversationContactOrSuggestionModel

                executePendingBindings()

                // shiroikuma fork: the number the digits were found in, the digits marked.
                val line = conversationContactOrSuggestionModel.skNumberLine
                skNumber.visibility = if (line != null) View.VISIBLE else View.GONE
                skNumber.text = if (line != null) {
                    org.linphone.shiroikuma.SkNumbers.highlight(root.context, line, skMatchDigits)
                } else {
                    ""
                }
            }
        }
    }

    private class CallLogDiffCallback : DiffUtil.ItemCallback<CallLogModelWrapper>() {
        override fun areItemsTheSame(oldItem: CallLogModelWrapper, newItem: CallLogModelWrapper): Boolean {
            if (oldItem.isCallLog && newItem.isCallLog) {
                return oldItem.callLogModel?.id == newItem.callLogModel?.id && oldItem.callLogModel?.timestamp == newItem.callLogModel?.timestamp
            } else if (oldItem.isContactOrSuggestion && newItem.isContactOrSuggestion) {
                return oldItem.contactModel?.id == newItem.contactModel?.id &&
                    oldItem.contactModel?.skNumber == newItem.contactModel?.skNumber
            }
            return false
        }

        override fun areContentsTheSame(oldItem: CallLogModelWrapper, newItem: CallLogModelWrapper): Boolean {
            if (oldItem.isCallLog && newItem.isCallLog) {
                return newItem.callLogModel?.avatarModel?.compare(oldItem.callLogModel?.avatarModel) == true
            }
            return false
        }
    }
}
