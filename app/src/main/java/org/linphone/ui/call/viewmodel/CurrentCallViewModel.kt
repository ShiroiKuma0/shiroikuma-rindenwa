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
package org.linphone.ui.call.viewmodel

import android.Manifest
import android.app.KeyguardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.AnyThread
import androidx.annotation.UiThread
import androidx.annotation.WorkerThread
import androidx.core.app.ActivityCompat
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.linphone.LinphoneApplication.Companion.coreContext
import org.linphone.LinphoneApplication.Companion.corePreferences
import org.linphone.R
import org.linphone.contacts.ContactsManager.ContactsListener
import org.linphone.core.Address
import org.linphone.core.AudioDevice
import org.linphone.core.Call
import org.linphone.core.CallListenerStub
import org.linphone.core.CallStats
import org.linphone.core.ChatMessage
import org.linphone.core.ChatRoom
import org.linphone.core.ChatRoomListenerStub
import org.linphone.core.ConferenceParams
import org.linphone.core.Core
import org.linphone.core.CoreListenerStub
import org.linphone.core.Friend
import org.linphone.core.MediaDirection
import org.linphone.core.MediaEncryption
import org.linphone.core.SecurityLevel
import org.linphone.core.tools.Log
import org.linphone.shiroikuma.SkCallStatus
import org.linphone.shiroikuma.SkDeclineMessages
import org.linphone.shiroikuma.SkRinger
import org.linphone.ui.GenericViewModel
import org.linphone.ui.call.conference.viewmodel.ConferenceViewModel
import org.linphone.ui.call.model.AudioDeviceModel
import org.linphone.ui.call.model.CallMediaEncryptionModel
import org.linphone.ui.call.model.CallStatsModel
import org.linphone.ui.main.contacts.model.ContactAvatarModel
import org.linphone.ui.main.history.model.NumpadModel
import org.linphone.utils.AppUtils
import org.linphone.utils.AudioUtils
import org.linphone.utils.Event
import org.linphone.utils.LinphoneUtils

private const val SK_LINE_IS_IN_THE_CARD = true

class CurrentCallViewModel
    @UiThread
    constructor() : GenericViewModel() {
    companion object {
        private const val TAG = "[Current Call ViewModel]"
        private const val VU_METER_MIN = -20f
        private const val VU_METER_MAX = 0
    }

    val contact = MutableLiveData<ContactAvatarModel>()

    val displayedName = MutableLiveData<String>()

    val displayedAddress = MutableLiveData<String>()

    val isVideoEnabled = MutableLiveData<Boolean>()

    val isSendingVideo = MutableLiveData<Boolean>()

    val isReceivingVideo = MutableLiveData<Boolean>()

    val showSwitchCamera = MutableLiveData<Boolean>()

    val videoUpdateInProgress = MutableLiveData<Boolean>()

    val isIncomingEarlyMedia = MutableLiveData<Boolean>()

    val isOutgoing = MutableLiveData<Boolean>()

    val isOutgoingRinging = MutableLiveData<Boolean>()

    val isOutgoingEarlyMedia = MutableLiveData<Boolean>()

    // shiroikuma fork: what the call is doing, in words (see SkCallStatus).
    val skCallStatus = MutableLiveData<String>()

    /** shiroikuma fork: the other party's number as the name card shows it. */
    val skPartyNumber = MutableLiveData<String>()

    /**
     * shiroikuma fork: where the other party's number is from — a foreign number's flag (0 for
     * none) and country, with the network when it was found online (白い熊, 2026-12-30).
     */
    val skPartyFlag = MutableLiveData<Int>()
    val skPartyPlace = MutableLiveData<String>()

    /** shiroikuma fork: “Spam · 12” for a caller reported online, else empty. See SkOnlineId. */
    val skSpamMark = MutableLiveData<String>()

    /** What [skPartyNumber] and [skPartyPlace] say when nothing found online changes them. */
    private var skFullNumber: String = ""
    private var skCountryName: String = ""

    // shiroikuma fork: the account the call goes through — its 臨N badge, the badge's colours
    // (ground, text) and its name — at the top of the outgoing and the incoming screen, where
    // it must be plain which account the call goes through (白い熊, 2026-11-20).
    val skAccountBadge = MutableLiveData<String>()

    val skAccountColors = MutableLiveData<Pair<Int, Int>>()

    val skAccountName = MutableLiveData<String>()

    val isRecordingEnabled = MutableLiveData<Boolean>()

    val isRecording = MutableLiveData<Boolean>()

    val canBePaused = MutableLiveData<Boolean>()

    val isPaused = MutableLiveData<Boolean>()

    val isPausedByRemote = MutableLiveData<Boolean>()

    val isMicrophoneMuted = MutableLiveData<Boolean>()

    val microphoneRecordingVolume = MutableLiveData<Float>()

    val playbackVolume = MutableLiveData<Float>()

    val isSpeakerEnabled = MutableLiveData<Boolean>()

    val isHeadsetEnabled = MutableLiveData<Boolean>()

    val isHearingAidEnabled = MutableLiveData<Boolean>()

    val isBluetoothEnabled = MutableLiveData<Boolean>()

    val isHdmiEnabled = MutableLiveData<Boolean>()

    val fullScreenMode = MutableLiveData<Boolean>()

    val pipMode = MutableLiveData<Boolean>()

    val halfOpenedFolded = MutableLiveData<Boolean>()

    val isZrtp = MutableLiveData<Boolean>()

    val isZrtpSasValidationRequired = MutableLiveData<Boolean>()

    val waitingForEncryptionInfo = MutableLiveData<Boolean>()

    val isMediaEncrypted = MutableLiveData<Boolean>()

    val hideVideo = MutableLiveData<Boolean>()

    val callStatsModel = CallStatsModel()

    val callMediaEncryptionModel = CallMediaEncryptionModel {
        showZrtpSasDialogIfPossible()
    }

    val incomingCallTitle: MutableLiveData<String> by lazy {
        MutableLiveData()
    }

    val qualityValue = MutableLiveData<Float>()

    val qualityIcon = MutableLiveData<Int>()

    val hideSipAddresses = MutableLiveData<Boolean>()

    var terminatedByUser = false

    val isRemoteRecordingEvent: MutableLiveData<Event<Pair<Boolean, String>>> by lazy {
        MutableLiveData()
    }

    val goToEndedCallEvent: MutableLiveData<Event<String>> by lazy {
        MutableLiveData()
    }

    val finishActivityEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val requestRecordAudioPermission: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val requestCameraPermission: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val proximitySensorEnabled = MutableLiveData<Boolean>()

    // To synchronize chronometers in UI
    val callDuration = MutableLiveData<Int>()

    val showAudioDevicesListEvent: MutableLiveData<Event<ArrayList<AudioDeviceModel>>> by lazy {
        MutableLiveData()
    }

    // ZRTP related

    val showZrtpSasDialogEvent: MutableLiveData<Event<Pair<String, List<String>>>> by lazy {
        MutableLiveData()
    }

    val showZrtpSasCacheMismatchDialogEvent: MutableLiveData<Event<Pair<String, List<String>>>> by lazy {
        MutableLiveData()
    }

    val zrtpAuthTokenVerifiedEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    var isZrtpDialogVisible: Boolean = false
    var isZrtpAlertDialogVisible: Boolean = false

    // Chat

    var currentCallConversation: ChatRoom? = null

    val unreadMessagesCount = MutableLiveData<Int>()

    val operationInProgress = MutableLiveData<Boolean>()

    val goToConversationEvent: MutableLiveData<Event<String>> by lazy {
        MutableLiveData()
    }

    // Conference

    val conferenceModel = ConferenceViewModel()

    val goToConferenceEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val goToCallEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    // Extras actions

    val toggleExtraActionsBottomSheetEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val showNumpadBottomSheetEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val transferInProgressEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val transferFailedEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val numpadModel: NumpadModel

    val appendDigitToSearchBarEvent: MutableLiveData<Event<String>> by lazy {
        MutableLiveData()
    }

    val removedCharacterAtCurrentPositionEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    val clearPressedDtmfBarEvent: MutableLiveData<Event<Boolean>> by lazy {
        MutableLiveData()
    }

    // Sliding answer/decline button

    val isScreenLocked = MutableLiveData<Boolean>()

    // shiroikuma fork: whether this call's ringer has been silenced, which is what dims the
    // incoming screen's Silence button and relabels it. One-way — see SkRinger.
    val isRingingSilenced = MutableLiveData<Boolean>()

    // shiroikuma fork: the ringer can also be silenced from outside this screen — a volume button,
    // the phone turned face down, the notification's button — and the Silence button follows.
    private val skSilencedListener: (Call) -> Unit = { call ->
        if (::currentCall.isInitialized && call == currentCall) {
            isRingingSilenced.postValue(true)
        }
    }

    // shiroikuma fork: the caller's bare SIP address, which is the key the decline messages kept
    // for one particular caller are filed under. Not displayedAddress: that one is for reading,
    // and can be hidden, shortened or replaced by a contact's name.
    val skCallerKey = MutableLiveData<String>()

    /** shiroikuma fork: the DID this call arrived on — the line a written reply leaves from. */
    val skCallerDid = MutableLiveData<String>()

    /**
     * shiroikuma fork: whether this caller can be put in the blocked numbers — false for one who
     * withholds the number, and the Block button is then not shown. See `SkBlocked`.
     */
    val skCanBlock = MutableLiveData<Boolean>()

    /**
     * shiroikuma fork: the name on show was found online while the call rang and is in no address
     * book — the incoming screen then puts the ID mark after it. See `SkOnlineId`.
     */
    val skOnlineId = MutableLiveData<Boolean>()

    /** What the online names know this caller by; empty for a caller who is a contact. */
    private var skOnlineKey: String = ""

    /** What the caller is called without a name found online — put back when a name is withdrawn. */
    private var skNameWithoutOnlineId: String = ""

    // A name can arrive seconds into the ring, from the lookup's own thread.
    private val skOnlineIdListener: () -> Unit = {
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) skShowOnlineName(currentCall)
        }
    }

    /** What the register would know this caller by, and the number or address as it arrived. */
    private var skBlockKey: String = ""
    private var skBlockRaw: String = ""

    /**
     * shiroikuma fork: raised the moment a decline-with-message starts and dropped once the reply
     * has been handed to the sister messenger and the keep question answered. `EndedCallFragment`
     * waits for it instead of finishing on its own timer, which is what lets the call be hung up
     * first and still leaves a screen to ask the question on (白い熊, 2026-11-02).
     */
    val skReplyInProgress = MutableLiveData<Boolean>()

    /** Ask whether a hand-typed reply is worth keeping. Carries the caller's key and the text. */
    val skAskToKeepReplyEvent: MutableLiveData<Event<Pair<String, String>>> by lazy {
        MutableLiveData()
    }

    /** The reply was refused outright. Carries the reason and the text. */
    val skReplyFailedEvent: MutableLiveData<Event<Pair<String, String>>> by lazy {
        MutableLiveData()
    }

    /**
     * shiroikuma fork: set by [answerOnSpeaker] and cleared by the first audio route it manages to
     * make. The loudspeaker cannot be chosen before the call is up — the output list does not
     * exist until then — so the wish has to survive from the tap until the streams run.
     */
    private var answerOnSpeakerPending = false

    lateinit var currentCall: Call

    private val contactsListener = object : ContactsListener {
        @WorkerThread
        override fun onContactsLoaded() {
        }

        @WorkerThread
        override fun onContactFoundInRemoteDirectory(friend: Friend) {
            val address = contact.value?.address
            address ?: return

            val addressMatch = friend.addresses.find {
                it.weakEqual(address)
            }
            if (addressMatch != null) {
                Log.i("$TAG Updating current call contact model")
                displayedName.postValue(
                    org.linphone.shiroikuma.SkOdorikCallback.label(currentCall, friend.name)
                )
                val model = ContactAvatarModel(friend, address)
                contact.postValue(model)
            }
        }
    }

    private val callListener = object : CallListenerStub() {
        @WorkerThread
        override fun onEncryptionChanged(call: Call, on: Boolean, authenticationToken: String?) {
            Log.i("$TAG Call encryption changed, updating...")
            updateEncryption()
        }

        @WorkerThread
        override fun onAuthenticationTokenVerified(call: Call, verified: Boolean) {
            Log.w(
                "$TAG Notified that authentication token is [${if (verified) "verified" else "not verified!"}]"
            )
            isZrtpSasValidationRequired.postValue(!verified)
            zrtpAuthTokenVerifiedEvent.postValue(Event(verified))
            if (verified) {
                isMediaEncrypted.postValue(true)
            }

            updateAvatarModelSecurityLevel(verified)
        }

        @WorkerThread
        override fun onRemoteRecording(call: Call, recording: Boolean) {
            Log.i("$TAG Remote recording changed: $recording")
            isRemoteRecordingEvent.postValue(Event(Pair(recording, displayedName.value.orEmpty())))
        }

        @WorkerThread
        override fun onStatsUpdated(call: Call, stats: CallStats) {
            callStatsModel.update(call, stats)
        }

        @WorkerThread
        override fun onStateChanged(call: Call, state: Call.State, message: String) {
            Log.i("$TAG Call [${call.remoteAddress.asStringUriOnly()}] state changed [$state]")
            if (LinphoneUtils.isCallOutgoing(call.state)) {
                isVideoEnabled.postValue(call.params.isVideoEnabled)
                updateVideoDirection(call.params.videoDirection)
            } else if (LinphoneUtils.isCallEnding(call.state)) {
                // If current call is being terminated but there is at least one other call, switch
                val core = call.core
                val callsCount = core.callsNb
                Log.i(
                    "$TAG Call is being ended, check for another current call (currently [$callsCount] calls)"
                )
                if (callsCount > 0) {
                    val newCurrentCall = core.currentCall ?: core.calls.firstOrNull()
                    if (newCurrentCall != null) {
                        Log.i(
                            "$TAG From now on current call will be [${newCurrentCall.remoteAddress.asStringUriOnly()}]"
                        )
                        configureCall(newCurrentCall)
                    } else {
                        Log.e("$TAG Failed to get a valid call to display")
                        endCall(call)
                    }
                } else {
                    endCall(call)
                }
            } else {
                val videoEnabled = LinphoneUtils.isVideoEnabled(call)
                if (videoEnabled && isVideoEnabled.value == false) {
                    if (isBluetoothEnabled.value == true || isHeadsetEnabled.value == true) {
                        Log.i(
                            "$TAG Audio is routed to bluetooth or headset, do not change it to speaker because video was enabled"
                        )
                    } else if (corePreferences.routeAudioToSpeakerWhenVideoIsEnabled) {
                        Log.i("$TAG Video is now enabled, routing audio to speaker")
                        AudioUtils.routeAudioToSpeaker(call)
                    }
                }
                isVideoEnabled.postValue(videoEnabled)
                updateVideoDirection(call.currentParams.videoDirection, skipIfNotStreamsRunning = true)

                if (call.state == Call.State.Connected) {
                    updateCallDuration()
                    if (call.conference != null) {
                        Log.i(
                            "$TAG Call is in Connected state and conference isn't null, wait for StreamsRunning state to navigate to conference layout"
                        )
                    } else {
                        conferenceModel.destroy()
                    }
                } else if (call.state == Call.State.StreamsRunning) {
                    // shiroikuma fork: the loudspeaker asked for at answer time. First state that
                    // can actually carry it; the wish is dropped once it is granted, so the
                    // speaker button is a free toggle for the rest of the call.
                    if (answerOnSpeakerPending) {
                        answerOnSpeakerPending = false
                        Log.i("$TAG Call was answered on the loudspeaker, routing audio there")
                        AudioUtils.routeAudioToSpeaker(call)
                    }
                    videoUpdateInProgress.postValue(false)
                    updateCallDuration()
                    if (corePreferences.automaticallyStartCallRecording) {
                        val recording = call.params.isRecording
                        isRecording.postValue(recording)
                        if (recording) {
                            showRecordingToast()
                        }
                    }

                    // MediaEncryption None & SRTP won't be notified through onEncryptionChanged callback,
                    // we have to do it manually to leave the "wait for encryption" state
                    when (call.currentParams.mediaEncryption) {
                        MediaEncryption.SRTP, MediaEncryption.None -> {
                            updateEncryption()
                        }
                        else -> {}
                    }

                    if (call.conference != null && !conferenceModel.conferenceConfigured) {
                        Log.i("$TAG Found conference on call but not conference model, initializing it now")
                        conferenceModel.configureFromCall(call)
                        updateMicrophoneMutedIcon()
                        goToConferenceEvent.postValue(Event(true))
                    }
                }
            }

            isPaused.postValue(isCallPaused())
            isPausedByRemote.postValue(call.state == Call.State.PausedByRemote)
            canBePaused.postValue(canCallBePaused())
        }

        @WorkerThread
        override fun onAudioDeviceChanged(call: Call, audioDevice: AudioDevice) {
            Log.i("$TAG Audio device changed [${audioDevice.id}]")
            updateOutputAudioDevice(audioDevice)
        }
    }

    private val chatRoomListener = object : ChatRoomListenerStub() {
        @WorkerThread
        override fun onStateChanged(chatRoom: ChatRoom, newState: ChatRoom.State?) {
            val state = chatRoom.state
            if (state == ChatRoom.State.Instantiated) return

            val id = LinphoneUtils.getConversationId(chatRoom)
            Log.i("$TAG Conversation [$id] (${chatRoom.subjectUtf8}) state changed: [$state]")

            if (state == ChatRoom.State.Created) {
                Log.i("$TAG Conversation [$id] successfully created")
                chatRoom.removeListener(this)
                operationInProgress.postValue(false)
                goToConversationEvent.postValue(Event(LinphoneUtils.getConversationId(chatRoom)))
            } else if (state == ChatRoom.State.CreationFailed) {
                Log.e("$TAG Conversation [$id] creation has failed!")
                chatRoom.removeListener(this)
                operationInProgress.postValue(false)
                showRedToast(R.string.conversation_failed_to_create_toast, R.drawable.warning_circle)
            }
        }
    }

    private val coreListener = object : CoreListenerStub() {
        @WorkerThread
        override fun onCallStateChanged(
            core: Core,
            call: Call,
            state: Call.State,
            message: String
        ) {
            // shiroikuma fork: a call that rings in while we are in a call is the small panel's
            // business (SkIncomingPanel); this screen stays with the running one.
            if (::currentCall.isInitialized && call != currentCall &&
                LinphoneUtils.isCallIncoming(call.state) && core.callsNb > 1 && SkRinger.isQuiet(call)
            ) {
                return
            }

            isOutgoingRinging.postValue(call.state == Call.State.OutgoingRinging)
            isIncomingEarlyMedia.postValue(call.state == Call.State.IncomingEarlyMedia)
            isOutgoingEarlyMedia.postValue(call.state == Call.State.OutgoingEarlyMedia)
            // shiroikuma fork: it may have been silenced from the notification instead
            isRingingSilenced.postValue(SkRinger.isSilenced(call))

            if (::currentCall.isInitialized) {
                if (call == currentCall) skCallStatus.postValue(SkCallStatus.textFor(call))
                if (call != currentCall) {
                    if (call == core.currentCall && state != Call.State.Pausing) {
                        Log.w(
                            "$TAG Current call has changed, now is [${call.remoteAddress.asStringUriOnly()}] with state [$state]"
                        )
                        currentCall.removeListener(callListener)
                        configureCall(call)
                    } else if (LinphoneUtils.isCallIncoming(call.state)) {
                        Log.w(
                            "$TAG A call is being received [${call.remoteAddress.asStringUriOnly()}], using it as current call unless declined"
                        )
                        currentCall.removeListener(callListener)
                        configureCall(call)
                    }
                }
            } else {
                Log.w(
                    "$TAG There was no current call (shouldn't be possible), using [${call.remoteAddress.asStringUriOnly()}] anyway"
                )
                configureCall(call)
            }

            if (LinphoneUtils.isCallEnding(call.state)) {
                waitingForEncryptionInfo.postValue(false)
            }

            updateProximitySensor()
        }

        @WorkerThread
        override fun onTransferStateChanged(core: Core, transfered: Call, state: Call.State) {
            Log.i(
                "$TAG Transferred call [${transfered.remoteAddress.asStringUriOnly()}] state changed [$state]"
            )

            if (state == Call.State.OutgoingProgress) {
                transferInProgressEvent.postValue(Event(true))
            } else if (LinphoneUtils.isCallEnding(state)) {
                transferFailedEvent.postValue(Event(true))
            }
        }

        @WorkerThread
        override fun onMessagesReceived(
            core: Core,
            chatRoom: ChatRoom,
            messages: Array<out ChatMessage>
        ) {
            if (::currentCall.isInitialized) {
                if (currentCallConversation == null) {
                    currentCallConversation = lookupCurrentCallConversation(currentCall)
                }
                if (currentCallConversation != null && currentCallConversation == chatRoom) {
                    val unreadCount = chatRoom.unreadMessagesCount
                    Log.i(
                        "$TAG Received [${messages.size}] message(s) for current call conversation, currently [$unreadCount] unread messages"
                    )
                    unreadMessagesCount.postValue(unreadCount)
                }
            }
        }

        @WorkerThread
        override fun onChatRoomRead(core: Core, chatRoom: ChatRoom) {
            if (currentCallConversation != null && currentCallConversation == chatRoom) {
                Log.i("$TAG Current call conversation was marked as read")
                unreadMessagesCount.postValue(0)
            }
        }

        @WorkerThread
        override fun onAudioDevicesListUpdated(core: Core) {
            Log.i("$TAG Audio devices list has been updated")
        }
    }

    init {
        fullScreenMode.value = false
        // shiroikuma fork: the incoming screen's binding unboxes this one, so never leave it null
        isRingingSilenced.value = false
        skOnlineId.value = false
        SkRinger.addSilencedListener(skSilencedListener)
        org.linphone.shiroikuma.SkOnlineId.addListener(skOnlineIdListener)
        operationInProgress.value = false
        proximitySensorEnabled.value = false
        videoUpdateInProgress.value = false
        microphoneRecordingVolume.value = 0f
        playbackVolume.value = 0f

        refreshKeyguardLockedStatus()

        coreContext.postOnCoreThread { core ->
            hideSipAddresses.postValue(corePreferences.hideSipAddresses)
            coreContext.contactsManager.addListener(contactsListener)

            core.addListener(coreListener)

            isRecordingEnabled.postValue(!corePreferences.disableCallRecordings)
            hideVideo.postValue(!core.isVideoEnabled)
            showSwitchCamera.postValue(coreContext.showSwitchCameraButton())

            // shiroikuma fork: a call the small panel announces does not stand before one that
            // rings aloud — this screen came up for the latter.
            val skAloud = core.calls.filterNot { LinphoneUtils.isCallIncoming(it.state) && SkRinger.isQuiet(it) }
            val call = core.currentCall?.takeIf { it in skAloud } ?: skAloud.firstOrNull()
                ?: core.currentCall ?: core.calls.firstOrNull()

            if (call != null) {
                Log.i("$TAG Found call [${call.remoteAddress.asStringUriOnly()}]")
                configureCall(call)
            } else {
                Log.e("$TAG Failed to find call!")
            }
        }

        numpadModel = NumpadModel(
            true,
            { digit -> // onDigitClicked
                appendDigitToSearchBarEvent.value = Event(digit)
                coreContext.postOnCoreThread {
                    if (::currentCall.isInitialized) {
                        Log.i("$TAG Sending DTMF [${digit.first()}]")
                        currentCall.sendDtmf(digit.first())
                    }
                }
            },
            { // onVoicemailClicked
            },
            { // OnBackspaceClicked
                removedCharacterAtCurrentPositionEvent.value = Event(true)
            },
            { // OnCallClicked
            },
            { // OnBlindTransferClicked
            },
            { // OnClearInput
                clearPressedDtmfBarEvent.value = Event(true)
            }
        )

        updateCallQualityIcon()
    }

    @UiThread
    override fun onCleared() {
        super.onCleared()

        SkRinger.removeSilencedListener(skSilencedListener)
        org.linphone.shiroikuma.SkOnlineId.removeListener(skOnlineIdListener)

        coreContext.postOnCoreThread { core ->
            core.removeListener(coreListener)
            coreContext.contactsManager.removeListener(contactsListener)
            conferenceModel.destroy()
            contact.value?.destroy()

            if (::currentCall.isInitialized) {
                currentCall.removeListener(callListener)
            }
        }
    }

    @UiThread
    fun refreshKeyguardLockedStatus() {
        val keyguardManager = coreContext.context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val secure = keyguardManager.isKeyguardLocked
        isScreenLocked.value = secure
        Log.i("$TAG Device is [${if (secure) "locked" else "unlocked"}]")
    }

    @UiThread
    fun answerCallFrom(caller: String) {
        coreContext.postOnCoreThread { core ->
            val call = core.calls.find {
                LinphoneUtils.isCallIncoming(it.state) && (caller.isEmpty() || caller == it.remoteAddress.asStringUriOnly())
            }
            if (call != null) {
                Log.i("$TAG Answering call [${call.remoteAddress.asStringUriOnly()}]")
                coreContext.answerCall(call)
            } else {
                Log.e("$TAG No call found in incoming state, can't answer any!")
                finishActivityEvent.postValue(Event(true))
            }
        }
    }

    @UiThread
    fun answer() {
        answerCallFrom("")
    }

    /**
     * shiroikuma fork: take the ringtone and the vibration away without answering or declining.
     * The call stays exactly as it was and the caller goes on hearing it ring.
     */
    @UiThread
    fun silenceRinging() {
        coreContext.postOnCoreThread { core ->
            if (::currentCall.isInitialized) {
                if (SkRinger.silence(core, currentCall)) {
                    isRingingSilenced.postValue(true)
                    coreContext.notificationsManager.refreshCallNotification(currentCall)
                }
            } else {
                Log.e("$TAG No call to silence!")
            }
        }
    }

    /**
     * shiroikuma fork: answer with the loudspeaker already on, so a call taken while the phone is
     * on the desk does not have to be lifted to the ear first and re-routed afterwards. Upstream
     * only ever routes to the speaker by itself when video is switched on.
     */
    @UiThread
    fun answerOnSpeaker() {
        Log.i("$TAG Answering call on the loudspeaker")
        answerOnSpeakerPending = true
        answer()
    }

    /**
     * shiroikuma fork: refuse the call but write back.
     *
     * The order is 白い熊's: **decline first, then send** — the call is what they wanted rid of,
     * and the message is the courtesy that follows. Everything the reply needs is read off the
     * call before it is terminated, because terminating releases it.
     *
     * The send itself goes to the sister messenger through a content provider, so it runs on an
     * IO thread rather than on the core thread or the main one. [skReplyInProgress] holds the
     * ended-call screen up for the whole sequence, which is the only reason there is still a
     * screen to put the keep question on.
     */

    /**
     * shiroikuma fork: the red pill of the Block question — the caller goes into the blocked
     * numbers and the call, if it is still ringing, is declined. The caller may have given up
     * while the question stood; they are blocked all the same, which is what was asked for.
     */
    @UiThread
    fun skBlockCaller() {
        val key = skBlockKey
        if (key.isEmpty()) return
        org.linphone.shiroikuma.SkBlocked.add(
            coreContext.context,
            key,
            skBlockRaw,
            displayedName.value.orEmpty(),
        )
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized && LinphoneUtils.isCallIncoming(currentCall.state)) {
                Log.i("$TAG Declining [${currentCall.remoteAddress.asStringUriOnly()}], now blocked")
                org.linphone.shiroikuma.SkCallStamps.onBlocked(currentCall)
                terminatedByUser = true
                coreContext.terminateCall(currentCall)
            }
        }
    }

    @UiThread
    fun declineWithMessage(message: String, typed: Boolean) {
        skReplyInProgress.value = true
        coreContext.postOnCoreThread { core ->
            if (!::currentCall.isInitialized) {
                Log.e("$TAG No call to decline with a message!")
                skReplyInProgress.postValue(false)
                finishActivityEvent.postValue(Event(true))
                return@postOnCoreThread
            }

            val target = SkDeclineMessages.targetOf(currentCall.callLog, displayedName.value.orEmpty())
            SkRinger.silence(core, currentCall)
            Log.i("$TAG Declining [${currentCall.remoteAddress.asStringUriOnly()}] before writing back")
            terminatedByUser = true
            coreContext.terminateCall(currentCall)

            sendReply(target, message, typed)
        }
    }

    /**
     * shiroikuma fork: hand the text to the sister messenger, then decide what the held screen
     * still has to say. A refusal is shown there and nowhere else — nothing was queued, so this
     * is the only place that failure exists.
     */
    @AnyThread
    private fun sendReply(
        target: SkDeclineMessages.ReplyTarget?,
        message: String,
        typed: Boolean,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = if (target == null) {
                SkDeclineMessages.SendResult.Refused(
                    AppUtils.getString(R.string.sk_call_decline_no_did),
                )
            } else {
                SkDeclineMessages.send(coreContext.context, target, message)
            }

            when (result) {
                is SkDeclineMessages.SendResult.Refused -> {
                    skReplyFailedEvent.postValue(Event(Pair(result.reason, message)))
                }
                is SkDeclineMessages.SendResult.Accepted -> {
                    val callerKey = target?.callerKey.orEmpty()
                    if (typed && SkDeclineMessages.isNew(coreContext.context, callerKey, message)) {
                        skAskToKeepReplyEvent.postValue(Event(Pair(callerKey, message)))
                    } else {
                        skReplyInProgress.postValue(false)
                    }
                }
            }
        }
    }

    /** Called once the held screen has had its answer, so it may finish. */
    @UiThread
    fun skReplyDone() {
        skReplyInProgress.value = false
    }

    @UiThread
    fun hangUp() {
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) {
                Log.i("$TAG Terminating call [${currentCall.remoteAddress.asStringUriOnly()}]")
                terminatedByUser = true
                coreContext.terminateCall(currentCall)
            } else {
                Log.e("$TAG No call to decline!")
                finishActivityEvent.postValue(Event(true))
            }
        }
    }

    @UiThread
    fun skipZrtpSas() {
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) {
                Log.w("$TAG User skipped SAS validation in ZRTP call")
                currentCall.skipZrtpAuthentication()
            }
        }
    }

    @UiThread
    fun updateZrtpSas(authTokenClicked: String) {
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) {
                if (authTokenClicked.isEmpty()) {
                    Log.e(
                        "$TAG Doing a fake ZRTP SAS check with empty token because user clicked on 'Not Found' button!"
                    )
                } else {
                    Log.i(
                        "$TAG Checking if ZRTP SAS auth token [$authTokenClicked] is the right one"
                    )
                }
                currentCall.checkAuthenticationTokenSelected(authTokenClicked)
            }
        }
    }

    @UiThread
    fun toggleMuteMicrophone() {
        if (ActivityCompat.checkSelfPermission(
                coreContext.context,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("$TAG RECORD_AUDIO permission isn't granted, requesting it")
            requestRecordAudioPermission.postValue(Event(true))
            return
        }

        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) {
                val micMuted = if (currentCall.conference != null) {
                    currentCall.conference?.microphoneMuted == true
                } else {
                    currentCall.microphoneMuted
                }
                if (currentCall.conference != null) {
                    currentCall.conference?.microphoneMuted = !micMuted
                } else {
                    currentCall.microphoneMuted = !micMuted
                }
                if (micMuted) {
                    Log.w("$TAG Muting microphone")
                } else {
                    Log.i("$TAG Un-muting microphone")
                }
                isMicrophoneMuted.postValue(!micMuted)
            }
        }
    }

    @UiThread
    fun refreshMicrophoneState() {
        coreContext.postOnCoreThread {
            updateMicrophoneMutedIcon()
        }
    }

    @UiThread
    fun changeAudioOutputDevice() {
        val routeAudioToSpeaker = isSpeakerEnabled.value != true
        if (!::currentCall.isInitialized) {
            Log.w("$TAG Current call not initialized yet, do not attempt to change output audio device")
            return
        }

        coreContext.postOnCoreThread { core ->
            var earpieceFound = false
            var speakerFound = false
            val audioDevices = core.audioDevices
            val currentDevice = currentCall.outputAudioDevice
            val currentDeviceType = currentDevice?.type
            val currentDeviceName = currentDevice?.deviceName
            Log.i("$TAG Currently used output audio device is [$currentDeviceName} ($currentDeviceType])")

            val list = arrayListOf<AudioDeviceModel>()
            for (device in audioDevices) {
                // Only list output audio devices
                if (!device.hasCapability(AudioDevice.Capabilities.CapabilityPlay)) continue
                when (device.type) {
                    AudioDevice.Type.Earpiece -> {
                        earpieceFound = true
                    }
                    AudioDevice.Type.Speaker -> {
                        speakerFound = true
                    }
                    else -> {}
                }

                val name = LinphoneUtils.getAudioDeviceName(device)
                val isCurrentlyInUse = device.type == currentDeviceType && device.deviceName == currentDeviceName
                val model = AudioDeviceModel(device, name, device.type, isCurrentlyInUse, true) {
                    // onSelected
                    coreContext.postOnCoreThread {
                        Log.i("$TAG Selected audio device with ID [${device.id}]")
                        if (::currentCall.isInitialized) {
                            when (device.type) {
                                AudioDevice.Type.Headset, AudioDevice.Type.Headphones -> AudioUtils.routeAudioToHeadset(
                                    currentCall
                                )
                                AudioDevice.Type.Bluetooth -> AudioUtils.routeAudioToBluetooth(
                                    currentCall
                                )
                                AudioDevice.Type.HearingAid -> AudioUtils.routeAudioToHearingAid(
                                    currentCall
                                )
                                AudioDevice.Type.Speaker -> AudioUtils.routeAudioToSpeaker(
                                    currentCall
                                )
                                AudioDevice.Type.Hdmi -> AudioUtils.routeAudioToHdmi(
                                    currentCall
                                )
                                else -> AudioUtils.routeAudioToEarpiece(currentCall)
                            }
                        }
                    }
                }
                list.add(model)
                Log.i("$TAG Found audio device [${device.id}]")
            }

            if (list.size > 2 || (list.size > 1 && (!earpieceFound || !speakerFound))) {
                Log.i("$TAG Found more than two devices (or more than 1 but no earpiece or speaker), showing list to let user choose")
                showAudioDevicesListEvent.postValue(Event(list))
            } else {
                Log.i(
                    "$TAG Found less than two devices, simply switching between earpiece & speaker"
                )
                if (routeAudioToSpeaker) {
                    AudioUtils.routeAudioToSpeaker(currentCall)
                } else {
                    AudioUtils.routeAudioToEarpiece(currentCall)
                }
            }
        }
    }

    @UiThread
    fun toggleVideo() {
        if (ActivityCompat.checkSelfPermission(
                coreContext.context,
                Manifest.permission.CAMERA
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w("$TAG CAMERA permission isn't granted, requesting it")
            requestCameraPermission.postValue(Event(true))
            return
        }

        coreContext.postOnCoreThread { core ->
            if (::currentCall.isInitialized) {
                val params = core.createCallParams(currentCall)
                if (currentCall.conference != null) {
                    if (params?.isVideoEnabled == false) {
                        Log.i("$TAG Conference found and video disabled in params, enabling it")
                        params.isVideoEnabled = true
                        params.videoDirection = MediaDirection.SendRecv
                        conferenceModel.setNewLayout(ConferenceViewModel.ACTIVE_SPEAKER_LAYOUT)
                    } else {
                        if (params?.videoDirection == MediaDirection.SendRecv || params?.videoDirection == MediaDirection.SendOnly) {
                            Log.i(
                                "$TAG Conference found with video already enabled, changing video media direction to receive only"
                            )
                            params.videoDirection = MediaDirection.RecvOnly
                        } else {
                            Log.i(
                                "$TAG Conference found with video already enabled, changing video media direction to send & receive"
                            )
                            params?.videoDirection = MediaDirection.SendRecv
                        }
                    }

                    val sendingVideo = params?.videoDirection == MediaDirection.SendRecv || params?.videoDirection == MediaDirection.SendOnly
                    conferenceModel.localVideoStreamToggled(sendingVideo)
                } else if (params != null) {
                    params.isVideoEnabled = true
                    params.videoDirection = when (currentCall.currentParams.videoDirection) {
                        MediaDirection.SendRecv, MediaDirection.SendOnly -> MediaDirection.RecvOnly
                        else -> MediaDirection.SendRecv
                    }
                    Log.i(
                        "$TAG Updating call with video enabled and media direction set to ${params.videoDirection}"
                    )
                }
                currentCall.update(params)
                videoUpdateInProgress.postValue(true)
            }
        }
    }

    @UiThread
    fun switchCamera() {
        coreContext.postOnCoreThread {
            Log.i("$TAG Switching camera")
            coreContext.switchCamera()
        }
    }

    @UiThread
    fun toggleRecording() {
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) {
                val recording = if (currentCall.params.isRecording) {
                    Log.i("$TAG Stopping call recording")
                    currentCall.stopRecording()
                    false
                } else {
                    Log.i("$TAG Starting call recording")
                    currentCall.startRecording()
                    true
                }

                isRecording.postValue(recording)
                if (recording) {
                    showRecordingToast()
                } else {
                    showGreenToast(R.string.call_has_been_recorded, R.drawable.record_fill)
                }
            }
        }
    }

    @UiThread
    fun togglePause() {
        coreContext.postOnCoreThread {
            if (::currentCall.isInitialized) {
                if (currentCall.conference != null) {
                    conferenceModel.togglePause()
                } else {
                    when (isCallPaused()) {
                        true -> {
                            Log.i(
                                "$TAG Resuming call [${currentCall.remoteAddress.asStringUriOnly()}]"
                            )
                            currentCall.resume()
                        }

                        false -> {
                            Log.i(
                                "$TAG Pausing call [${currentCall.remoteAddress.asStringUriOnly()}]"
                            )
                            currentCall.pause()
                        }
                    }
                }
            }
        }
    }

    @UiThread
    fun toggleFullScreen() {
        if (fullScreenMode.value == true) {
            // Always allow to switch off full screen mode
            fullScreenMode.value = false
            return
        }

        if (isVideoEnabled.value == false) {
            // Do not allow turning full screen on for audio only calls
            return
        }
        fullScreenMode.value = true
    }

    @UiThread
    fun toggleExpandActionsMenu() {
        toggleExtraActionsBottomSheetEvent.value = Event(true)
    }

    @UiThread
    fun showNumpad() {
        showNumpadBottomSheetEvent.value = Event(true)
    }

    @UiThread
    fun createConversation() {
        if (::currentCall.isInitialized) {
            coreContext.postOnCoreThread {
                val existingConversation = currentCallConversation ?: lookupCurrentCallConversation(currentCall)
                if (existingConversation != null) {
                    Log.i(
                        "$TAG Found existing conversation [${LinphoneUtils.getConversationId(existingConversation)}], going to it"
                    )
                    goToConversationEvent.postValue(Event(LinphoneUtils.getConversationId(existingConversation)))
                } else {
                    Log.i("$TAG No existing conversation was found, let's create it")
                    createCurrentCallConversation(currentCall)
                }
            }
        }
    }

    @WorkerThread
    fun attendedTransferCallTo(to: Call) {
        if (::currentCall.isInitialized) {
            val toCallState = to.state
            if (LinphoneUtils.isCallEnding(toCallState, considerReleasedAsEnding = true)) {
                Log.e("$TAG Do not attempt attended transfer to call in state [$toCallState]")
                return
            }
            val currentCallState = currentCall.state
            if (LinphoneUtils.isCallEnding(currentCallState, considerReleasedAsEnding = true)) {
                Log.e("$TAG Do not attempt attended transfer of call in state [$currentCallState]")
                return
            }

            Log.i(
                "$TAG Doing an attended transfer between currently displayed call [${currentCall.remoteAddress.asStringUriOnly()}] and paused call [${to.remoteAddress.asStringUriOnly()}]"
            )
            if (to.transferToAnother(currentCall) == 0) {
                Log.i("$TAG Attended transfer is successful")
            } else {
                Log.e("$TAG Failed to make attended transfer!")
            }
        }
    }

    @WorkerThread
    fun blindTransferCallTo(to: Address) {
        if (::currentCall.isInitialized) {
            val callState = currentCall.state
            if (LinphoneUtils.isCallEnding(callState, considerReleasedAsEnding = true)) {
                Log.e("$TAG Do not attempt blind transfer of call in state [$callState]")
                return
            }

            Log.i(
                "$TAG Call [${currentCall.remoteAddress.asStringUriOnly()}] is being blindly transferred to [${to.asStringUriOnly()}]"
            )
            if (currentCall.transferTo(to) == 0) {
                Log.i("$TAG Blind call transfer is successful")
            } else {
                Log.e("$TAG Failed to make blind call transfer!")
                transferFailedEvent.postValue(Event(true))
            }
        }
    }

    @UiThread
    fun showZrtpSasDialogIfPossible() {
        coreContext.postOnCoreThread {
            if (currentCall.currentParams.mediaEncryption == MediaEncryption.ZRTP) {
                val isDeviceTrusted = currentCall.authenticationTokenVerified
                val cacheMismatch = currentCall.zrtpCacheMismatchFlag
                Log.i(
                    "$TAG Current call media encryption is ZRTP, auth token is [${if (isDeviceTrusted) "trusted" else "not trusted yet"}]"
                )
                val tokenToRead = currentCall.localAuthenticationToken
                val tokensToDisplay = currentCall.remoteAuthenticationTokens.toList()
                if (!tokenToRead.isNullOrEmpty() && tokensToDisplay.size == 4) {
                    val event = Event(Pair(tokenToRead, tokensToDisplay))
                    if (cacheMismatch) {
                        showZrtpSasCacheMismatchDialogEvent.postValue(event)
                    } else {
                        showZrtpSasDialogEvent.postValue(event)
                    }
                } else {
                    Log.w(
                        "$TAG Either local auth token is null/empty or remote tokens list doesn't contains 4 elements!"
                    )
                }
            }
        }
    }

    @WorkerThread
    private fun updateEncryption() {
        when (val mediaEncryption = currentCall.currentParams.mediaEncryption) {
            MediaEncryption.ZRTP -> {
                val isDeviceTrusted = currentCall.authenticationTokenVerified
                val cacheMismatch = currentCall.zrtpCacheMismatchFlag
                Log.i(
                    "$TAG Current call media encryption is ZRTP, auth token is [${if (isDeviceTrusted) "trusted" else "not trusted yet"}], cache mismatch is [$cacheMismatch]"
                )

                updateAvatarModelSecurityLevel(isDeviceTrusted && !cacheMismatch)

                isMediaEncrypted.postValue(true)
                isZrtp.postValue(true)

                isZrtpSasValidationRequired.postValue(cacheMismatch || !isDeviceTrusted)
                if (cacheMismatch || !isDeviceTrusted) {
                    Log.i("$TAG Showing ZRTP SAS confirmation dialog")
                    val tokenToRead = currentCall.localAuthenticationToken
                    val tokensToDisplay = currentCall.remoteAuthenticationTokens.toList()
                    if (!tokenToRead.isNullOrEmpty() && tokensToDisplay.size == 4) {
                        val event = Event(Pair(tokenToRead, tokensToDisplay))
                        if (cacheMismatch) {
                            showZrtpSasCacheMismatchDialogEvent.postValue(event)
                        } else {
                            showZrtpSasDialogEvent.postValue(event)
                        }
                    } else {
                        Log.w(
                            "$TAG Either local auth token is null/empty or remote tokens list doesn't contains 4 elements!"
                        )
                    }
                }
            }
            MediaEncryption.SRTP, MediaEncryption.DTLS -> {
                Log.i("$TAG Current call media encryption is [$mediaEncryption]")
                isMediaEncrypted.postValue(true)
                isZrtp.postValue(false)
            }
            else -> {
                Log.w("$TAG Current call doesn't have any media encryption!")
                isMediaEncrypted.postValue(false)
                isZrtp.postValue(false)
            }
        }
        waitingForEncryptionInfo.postValue(false)
        callMediaEncryptionModel.update(currentCall)
    }

    /**
     * shiroikuma fork: puts the name found online for this caller where the number stands, and
     * raises the ID mark. Run when the call is taken up and again whenever a name arrives; a call
     * whose caller is a contact has no [skOnlineKey] and is left alone.
     */
    @WorkerThread
    private fun skShowOnlineName(call: Call) {
        val context = coreContext.context
        val network = org.linphone.shiroikuma.SkOnlineId.networkOf(context, skOnlineKey)
        skPartyPlace.postValue(listOf(skCountryName, network).filter { it.isNotEmpty() }.joinToString(" · "))
        skSpamMark.postValue(org.linphone.shiroikuma.SkOnlineId.spamMark(context, skOnlineKey))
        // A caller called by the number alone needs it once, not twice.
        val named = org.linphone.shiroikuma.SkOnlineId.nameOf(context, skOnlineKey).ifEmpty { skNameWithoutOnlineId }
        skPartyNumber.postValue(if (named == skFullNumber) "" else skFullNumber)
        if (skOnlineKey.isEmpty()) return
        val name = org.linphone.shiroikuma.SkOnlineId.nameOf(coreContext.context, skOnlineKey)
        if (name.isEmpty()) {
            // The fresh answer knows nothing where an older one had a name: back to the number.
            if (skOnlineId.value == true) {
                displayedName.postValue(skNameWithoutOnlineId)
                skOnlineId.postValue(false)
            }
            return
        }
        displayedName.postValue(name)
        skOnlineId.postValue(true)
    }

    @WorkerThread
    private fun configureCall(call: Call) {
        Log.i(
            "$TAG Configuring call with remote address [${call.remoteAddress.asStringUriOnly()}] as current"
        )
        contact.value?.destroy()

        terminatedByUser = false
        currentCall = call
        // shiroikuma fork
        isRingingSilenced.postValue(SkRinger.isSilenced(call))
        skCallStatus.postValue(SkCallStatus.textFor(call))
        val skIdentity = org.linphone.shiroikuma.SkCallStamps.identityOf(call)
        val skNumber = org.linphone.shiroikuma.SkAccountNumbers.numberOf(coreContext.context, skIdentity)
        skAccountBadge.postValue(org.linphone.shiroikuma.SkAccountNumbers.badgeOf(coreContext.context, skIdentity))
        skAccountColors.postValue(org.linphone.shiroikuma.SkAccountNumbers.colors(coreContext.context, skNumber))
        skAccountName.postValue(org.linphone.shiroikuma.SkCallStamps.accountNameOf(call))
        skCallerKey.postValue(SkDeclineMessages.callerKey(call.remoteAddress))
        skCallerDid.postValue(SkDeclineMessages.didOf(org.linphone.shiroikuma.SkCallStamps.localAddressOf(call)))
        skBlockKey = org.linphone.shiroikuma.SkBlocked.keyOf(call.remoteAddress).orEmpty()
        skBlockRaw = call.remoteAddress.username.orEmpty()
        skCanBlock.postValue(skBlockKey.isNotEmpty() && call.dir == Call.Dir.Incoming)
        callStatsModel.update(call, call.audioStats)
        callMediaEncryptionModel.update(call)
        call.addListener(callListener)

        val state = call.state
        if (LinphoneUtils.isCallOutgoing(state) || LinphoneUtils.isCallIncoming(state)) {
            if (call.currentParams.mediaEncryption == MediaEncryption.None) {
                waitingForEncryptionInfo.postValue(true)
                isMediaEncrypted.postValue(false)
            } else {
                updateEncryption()
            }
        } else {
            updateEncryption()
        }

        val conferenceInfo = LinphoneUtils.getConferenceInfoIfAny(call)
        if (call.conference != null || conferenceInfo != null) {
            val subject = call.conference?.subject ?: conferenceInfo?.subject
            Log.i("$TAG Conference [$subject] found, going to conference fragment")
            conferenceModel.configureFromCall(call)
            goToConferenceEvent.postValue(Event(true))
        } else if (LinphoneUtils.isCallActive(call.state)) {
            Log.i("$TAG No conference attached to this call, going to call fragment")
            conferenceModel.destroy()
            goToCallEvent.postValue(Event(true))
        }

        if (call.dir == Call.Dir.Incoming) {
            val isVideo = call.remoteParams?.isVideoEnabled == true && call.remoteParams?.videoDirection != MediaDirection.Inactive
            // shiroikuma fork: the line being called is named in the name card, by its badge and
            // its name, so the heading stays the plain "Incoming call" (白い熊, 2026-11-26). Where
            // it is still read, the line is the one the INVITE names (SkCallStamps.accountOf).
            if (!SK_LINE_IS_IN_THE_CARD && call.core.accountList.size > 1) {
                val localAddress = org.linphone.shiroikuma.SkCallStamps.localAddressOf(call) ?: call.callLog.toAddress
                Log.i("$TAG Local address for incoming call is [${localAddress.asStringUriOnly()}]")
                val localAccount = coreContext.core.accountList.find {
                    it.params.identityAddress?.weakEqual(localAddress) == true
                }
                val displayName = if (localAccount != null) {
                    LinphoneUtils.getDisplayName(localAccount.params.identityAddress)
                } else {
                    Log.w("$TAG Matching local account was not found, using TO address display name or username")
                    LinphoneUtils.getDisplayName(localAddress)
                }
                Log.i("$TAG Showing account being called as [$displayName]")

                if (isVideo) {
                    incomingCallTitle.postValue(
                        AppUtils.getFormattedString(
                            R.string.call_video_incoming_for_account,
                            displayName
                        )
                    )
                } else {
                    incomingCallTitle.postValue(
                        AppUtils.getFormattedString(
                            R.string.call_audio_incoming_for_account,
                            displayName
                        )
                    )
                }
            } else {
                if (isVideo) {
                    incomingCallTitle.postValue(AppUtils.getString(R.string.call_video_incoming))
                } else {
                    incomingCallTitle.postValue(AppUtils.getString(R.string.call_audio_incoming))
                }
            }
        }

        if (LinphoneUtils.isCallOutgoing(call.state)) {
            isVideoEnabled.postValue(call.params.isVideoEnabled)
            updateVideoDirection(call.params.videoDirection)
        } else if (LinphoneUtils.isCallIncoming(call.state)) {
            isVideoEnabled.postValue(
                call.remoteParams?.isVideoEnabled == true && call.remoteParams?.videoDirection != MediaDirection.Inactive
            )
        } else {
            isVideoEnabled.postValue(call.currentParams.isVideoEnabled)
            updateVideoDirection(call.currentParams.videoDirection, skipIfNotStreamsRunning = true)
        }

        if (ActivityCompat.checkSelfPermission(
                coreContext.context,
                Manifest.permission.RECORD_AUDIO
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(
                "$TAG RECORD_AUDIO permission wasn't granted yet, considering microphone as muted!"
            )
            isMicrophoneMuted.postValue(true)
        } else {
            val micMuted = call.conference?.microphoneMuted ?: call.microphoneMuted
            if (micMuted) {
                Log.w("$TAG Microphone is currently muted")
            }
            isMicrophoneMuted.postValue(micMuted)
        }

        val audioDevice = call.outputAudioDevice
        updateOutputAudioDevice(audioDevice)

        isOutgoing.postValue(call.dir == Call.Dir.Outgoing)
        isOutgoingRinging.postValue(state == Call.State.OutgoingRinging)
        isIncomingEarlyMedia.postValue(state == Call.State.IncomingEarlyMedia)
        isOutgoingEarlyMedia.postValue(state == Call.State.OutgoingEarlyMedia)

        isPaused.postValue(isCallPaused())
        isPausedByRemote.postValue(state == Call.State.PausedByRemote)
        canBePaused.postValue(canCallBePaused())

        val address = call.callLog.remoteAddress
        val uri = if (corePreferences.onlyDisplaySipUriUsername) {
            // shiroikuma fork: a number in the house reading; anything else comes back untouched.
            org.linphone.shiroikuma.SkNumbers.format(address.username ?: "")
        } else {
            LinphoneUtils.getAddressAsCleanStringUriOnly(address)
        }
        displayedAddress.postValue(uri)
        // shiroikuma fork: the other party's number for the name card — in the house reading,
        // and for a caller who is not a number `user@domain`, never the `sip:` address.
        val skUser = address.username.orEmpty()
        val skRead = org.linphone.shiroikuma.SkNumbers.format(skUser)
        skFullNumber = when {
            conferenceInfo != null -> ""
            skUser.isEmpty() -> address.domain.orEmpty()
            skRead != skUser || skUser.none { it.isLetter() } -> skRead
            else -> "$skUser@${address.domain.orEmpty()}"
        }
        val skRegion = if (conferenceInfo != null) "" else org.linphone.shiroikuma.SkCountry.regionOf(skUser)
        val skForeign = skRegion.isNotEmpty() && skRegion != org.linphone.shiroikuma.SkCountry.HOME
        skCountryName = if (skForeign) org.linphone.shiroikuma.SkCountry.displayName(skRegion) else ""
        skPartyFlag.postValue(if (skForeign) org.linphone.shiroikuma.SkFlags.of(skRegion) else 0)

        val model = if (conferenceInfo != null) {
            coreContext.contactsManager.getContactAvatarModelForConferenceInfo(conferenceInfo)
        } else {
            // Do not use contact avatar model from ContactsManager to be able to show
            // ZRTP verification status with the device that will answer the call
            val friend = coreContext.contactsManager.findContactByAddress(address)
            if (friend != null) {
                ContactAvatarModel(friend, address)
            } else {
                val fakeFriend = coreContext.core.createFriend()
                // shiroikuma fork: a caller nobody knows is called by his number in the house
                // reading, not by the provider's "601123456>456" (SkNumbers).
                fakeFriend.name = org.linphone.shiroikuma.SkNumbers.unknownCallerName(
                    LinphoneUtils.getDisplayName(address),
                    address.username
                )
                fakeFriend.address = address
                val localAccount = coreContext.core.accountList.find {
                    it.params.identityAddress?.weakEqual(address) == true
                }
                if (localAccount != null) {
                    fakeFriend.photo = localAccount.params.pictureUri
                }
                ContactAvatarModel(fakeFriend, address)
            }
        }

        contact.postValue(model)
        // shiroikuma fork: “Callback → name” on the first leg of a callback ordered here
        displayedName.postValue(org.linphone.shiroikuma.SkOdorikCallback.label(call, model.friend.name))
        // shiroikuma fork: a caller in no address book may have a name found online (SkOnlineId).
        skOnlineKey = if (
            conferenceInfo == null && call.dir == Call.Dir.Incoming &&
            !org.linphone.shiroikuma.SkOdorikCallback.isCallback(call) &&
            !coreContext.contactsManager.isContactAvailable(model.friend)
        ) {
            org.linphone.shiroikuma.SkOnlineId.keyOf(address.username).orEmpty()
        } else {
            ""
        }
        skNameWithoutOnlineId = org.linphone.shiroikuma.SkOdorikCallback.label(call, model.friend.name).orEmpty()
        skOnlineId.postValue(false)
        skShowOnlineName(call)

        val recording = call.params.isRecording
        isRecording.postValue(recording)
        if (recording) {
            showRecordingToast()
        }

        val isRemoteRecording = call.remoteParams?.isRecording == true
        if (isRemoteRecording) {
            Log.w("$TAG Remote end [${displayedName.value.orEmpty()}] is recording the call")
            isRemoteRecordingEvent.postValue(Event(Pair(true, displayedName.value.orEmpty())))
        }

        callDuration.postValue(call.duration)

        val chatRoom = lookupCurrentCallConversation(call)
        currentCallConversation = chatRoom
        if (chatRoom != null) {
            val unreadCount = chatRoom.unreadMessagesCount
            Log.i(
                "$TAG Found existing 1-1 conversation for current call, currently [$unreadCount] unread messages in existing conversation"
            )
            unreadMessagesCount.postValue(unreadCount)
        } else {
            Log.i("$TAG Failed to find an existing 1-1 conversation for current call")
        }

        if (corePreferences.showMicrophoneAndSpeakerVuMeters) {
            volumeVuMeterTickerFlow().onEach {
                coreContext.postOnCoreThread {
                    val call = currentCall
                    val state = call.state
                    if (state == Call.State.End || state == Call.State.Released) return@postOnCoreThread

                    microphoneRecordingVolume.postValue(computeVuMeterValue(call.recordVolume))
                    playbackVolume.postValue(computeVuMeterValue(call.playVolume))
                }
            }.launchIn(viewModelScope)
        }
    }

    @WorkerThread
    fun updateCallDuration() {
        if (::currentCall.isInitialized) {
            callDuration.postValue(currentCall.duration)
        }
    }

    @WorkerThread
    private fun updateMicrophoneMutedIcon() {
        if (::currentCall.isInitialized) {
            val micMuted = if (currentCall.conference != null) {
                currentCall.conference?.microphoneMuted == true
            } else {
                currentCall.microphoneMuted
            }
            if (micMuted != isMicrophoneMuted.value) {
                if (micMuted) {
                    Log.w("$TAG Microphone is muted, updating button state accordingly")
                } else {
                    Log.i("$TAG Microphone is not muted, updating button state accordingly")
                }
                isMicrophoneMuted.postValue(micMuted)
            }
        }
    }

    @WorkerThread
    private fun updateOutputAudioDevice(audioDevice: AudioDevice?) {
        Log.i("$TAG Output audio device updated to [${audioDevice?.deviceName} (${audioDevice?.type})]")
        isSpeakerEnabled.postValue(audioDevice?.type == AudioDevice.Type.Speaker)
        isHeadsetEnabled.postValue(
            audioDevice?.type == AudioDevice.Type.Headphones || audioDevice?.type == AudioDevice.Type.Headset
        )
        isHearingAidEnabled.postValue(audioDevice?.type == AudioDevice.Type.HearingAid)
        isBluetoothEnabled.postValue(audioDevice?.type == AudioDevice.Type.Bluetooth)
        isHdmiEnabled.postValue(audioDevice?.type == AudioDevice.Type.Hdmi)

        updateProximitySensor()
    }

    @WorkerThread
    private fun isCallPaused(): Boolean {
        if (::currentCall.isInitialized) {
            return when (currentCall.state) {
                Call.State.Paused, Call.State.Pausing -> true
                else -> false
            }
        }
        return false
    }

    @WorkerThread
    private fun canCallBePaused(): Boolean {
        return ::currentCall.isInitialized && !currentCall.mediaInProgress() && when (currentCall.state) {
            Call.State.StreamsRunning, Call.State.Pausing, Call.State.Paused -> true
            else -> false
        }
    }

    @WorkerThread
    private fun updateVideoDirection(direction: MediaDirection, skipIfNotStreamsRunning: Boolean = false) {
        val state = currentCall.state
        if (skipIfNotStreamsRunning && state != Call.State.StreamsRunning) {
            return
        }

        val isConnected = state == Call.State.Connected || state == Call.State.StreamsRunning
        val isSending = (state == Call.State.OutgoingEarlyMedia || isConnected) && (direction == MediaDirection.SendRecv || direction == MediaDirection.SendOnly)
        val isReceiving = (state == Call.State.IncomingEarlyMedia || isConnected) && (direction == MediaDirection.SendRecv || direction == MediaDirection.RecvOnly)

        val wasSending = isSendingVideo.value == true
        val wasReceiving = isReceivingVideo.value == true

        if (isReceiving != wasReceiving || isSending != wasSending) {
            Log.i(
                "$TAG Video is enabled in ${if (isSending && isReceiving) "both ways" else if (isSending) "upload" else "download"}"
            )
            isSendingVideo.postValue(isSending)
            isReceivingVideo.postValue(isReceiving)
        }

        if (currentCall.conference == null) { // Let conference view model handle full screen while in conference
            if (isReceiving && !wasReceiving) { // Do not change full screen mode base on our video being sent when it wasn't
                if (fullScreenMode.value != true) {
                    Log.i(
                        "$TAG Video is being received or sent (and it wasn't before), switching to full-screen mode"
                    )
                    fullScreenMode.postValue(true)
                }
            } else if (!isSending && !isReceiving && fullScreenMode.value == true) {
                Log.w("$TAG Video is no longer sent nor received, leaving full screen mode")
                fullScreenMode.postValue(false)
            }
        }

        updateProximitySensor()
    }

    @AnyThread
    private fun updateCallQualityIcon() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                delay(1000)
                coreContext.postOnCoreThread {
                    if (::currentCall.isInitialized) {
                        val state = currentCall.state
                        if (!LinphoneUtils.isCallEnding(state, true)) {
                            val quality = currentCall.currentQuality
                            val icon = when {
                                quality >= 4 -> R.drawable.cell_signal_full
                                quality >= 3 -> R.drawable.cell_signal_high
                                quality >= 2 -> R.drawable.cell_signal_medium
                                quality >= 1 -> R.drawable.cell_signal_low
                                else -> R.drawable.cell_signal_none
                            }
                            qualityValue.postValue(quality)
                            qualityIcon.postValue(icon)

                            updateCallQualityIcon()
                        }
                    }
                }
            }
        }
    }

    @WorkerThread
    private fun updateAvatarModelSecurityLevel(trusted: Boolean) {
        val securityLevel = if (trusted) SecurityLevel.EndToEndEncryptedAndVerified else SecurityLevel.EndToEndEncrypted
        val avatarModel = contact.value
        if (avatarModel != null && currentCall.conference == null) { // Don't do it for conferences
            avatarModel.trust.postValue(securityLevel)
            contact.postValue(avatarModel!!)
        } else {
            Log.e("$TAG No avatar model found!")
        }

        // Also update avatar contact model if any for the rest of the app
        val address = currentCall.remoteAddress
        val storedModel = coreContext.contactsManager.getContactAvatarModelForAddress(
            address
        )
        storedModel.updateSecurityLevel(address)
    }

    @WorkerThread
    private fun lookupCurrentCallConversation(call: Call): ChatRoom? {
        val localAddress = call.callLog.localAddress
        val remoteAddress = call.remoteAddress

        val existingConversation = if (call.conference != null) {
            Log.i("$TAG We're in [${remoteAddress.asStringUriOnly()}] conference, using it as chat room if possible")
            call.conference?.chatRoom
        } else {
            val params = getChatRoomParams(call)
            val participants = arrayOf(remoteAddress)
            Log.i("$TAG Looking for conversation with local address [${localAddress.asStringUriOnly()}] and participant [${remoteAddress.asStringUriOnly()}]")
            call.core.searchChatRoom(
                params,
                localAddress,
                null,
                participants
            )
        }
        if (existingConversation != null) {
            Log.i("$TAG Found existing conversation [${existingConversation.peerAddress.asStringUriOnly()}] found for current call with local address [${localAddress.asStringUriOnly()}] and remote address [${remoteAddress.asStringUriOnly()}]")
        } else {
            Log.w("$TAG No existing conversation found for current call with local address [${localAddress.asStringUriOnly()}] and remote address [${remoteAddress.asStringUriOnly()}]")
        }
        return existingConversation
    }

    @WorkerThread
    private fun createCurrentCallConversation(call: Call) {
        val remoteAddress = call.remoteAddress
        val participants = arrayOf(remoteAddress)
        val core = call.core
        operationInProgress.postValue(true)

        val params = getChatRoomParams(call) ?: return // TODO: show error to user
        val chatRoom = core.createChatRoom(params, participants)
        if (chatRoom != null) {
            if (params.chatParams?.backend == ChatRoom.Backend.FlexisipChat) {
                if (chatRoom.state == ChatRoom.State.Created) {
                    val id = LinphoneUtils.getConversationId(chatRoom)
                    Log.i("$TAG 1-1 conversation [$id] has been created")
                    operationInProgress.postValue(false)
                    goToConversationEvent.postValue(Event(LinphoneUtils.getConversationId(chatRoom)))
                } else {
                    Log.i("$TAG Conversation isn't in Created state yet, wait for it")
                    chatRoom.addListener(chatRoomListener)
                }
            } else {
                val id = LinphoneUtils.getConversationId(chatRoom)
                Log.i("$TAG Conversation successfully created [$id]")
                operationInProgress.postValue(false)
                goToConversationEvent.postValue(Event(LinphoneUtils.getConversationId(chatRoom)))
            }
        } else {
            Log.e(
                "$TAG Failed to create 1-1 conversation with [${remoteAddress.asStringUriOnly()}]!"
            )
            operationInProgress.postValue(false)
            showRedToast(R.string.conversation_failed_to_create_toast, R.drawable.warning_circle)
        }
    }

    @WorkerThread
    private fun getChatRoomParams(call: Call): ConferenceParams? {
        val remoteAddress = call.remoteAddress
        val params = LinphoneUtils.getChatRoomParamsForOneToOneConversationWithAddress(remoteAddress, call.conference)
        if (params == null) {
            Log.e(
                "$TAG Account is in secure mode, can't chat with SIP address of different domain [${remoteAddress.asStringUriOnly()}]"
            )
        }
        return params
    }

    @WorkerThread
    private fun endCall(call: Call) {
        val reason = call.reason
        val status = call.callLog.status
        Log.i("$TAG Call is ending with status [$status] because of reason [$reason]")

        when (status) {
            Call.Status.AcceptedElsewhere, Call.Status.DeclinedElsewhere -> {
                Log.i("$TAG Call was accepted/declined on another device, do not show ended call fragment")
                finishActivityEvent.postValue(Event(true))
            }
            else -> {
                if (pipMode.value == true) {
                    Log.i("$TAG Activity currently displayed in PiP, do not go to ended call fragment")
                    finishActivityEvent.postValue(Event(true))
                    return
                }

                Log.i("$TAG Go to ended call fragment")
                updateCallDuration()

                // Show that call was ended for a few seconds, then leave
                val text = if (call.state == Call.State.Error) {
                    LinphoneUtils.getCallErrorInfoToast(call)
                } else {
                    ""
                }
                goToEndedCallEvent.postValue(Event(text))
            }
        }
    }

    @AnyThread
    private fun showRecordingToast() {
        showGreenToast(R.string.call_is_being_recorded, R.drawable.record_fill)
    }

    private fun volumeVuMeterTickerFlow() = flow {
        while (::currentCall.isInitialized) {
            emit(Unit)
            delay(50)
        }
    }

    private fun computeVuMeterValue(volume: Float): Float {
        if (volume < VU_METER_MIN) return 0f
        if (volume > VU_METER_MAX) return 1f
        return (volume - VU_METER_MIN) / (VU_METER_MAX - VU_METER_MIN)
    }

    /**
     * shiroikuma fork: the call that rings in the small panel was opened from there, so the
     * incoming screen is about to be shown — for that call, not for the running one.
     */
    @UiThread
    fun skShowRingingCall() {
        coreContext.postOnCoreThread { core ->
            val ringing = core.calls.find { LinphoneUtils.isCallIncoming(it.state) } ?: return@postOnCoreThread
            if (::currentCall.isInitialized) {
                if (currentCall == ringing) return@postOnCoreThread
                currentCall.removeListener(callListener)
            }
            configureCall(ringing)
        }
    }

    @WorkerThread
    fun updateProximitySensor() {
        if (::currentCall.isInitialized) {
            val callState = currentCall.state
            Log.i("$TAG Call is in state [$callState], enabling/disabling proximity sensor if needed")

            if (LinphoneUtils.isCallIncoming(callState)) {
                Log.i("$TAG Call is incoming, disabling proximity sensor")
                proximitySensorEnabled.postValue(false)
            } else if (LinphoneUtils.isCallOutgoing(callState)) {
                val videoEnabled = currentCall.params.isVideoEnabled
                if (videoEnabled) {
                    Log.i("$TAG Call is outgoing and video is enabled, disabling proximity sensor")
                } else {
                    Log.i("$TAG Call is outgoing and video is disabled, enabling proximity sensor")
                }
                proximitySensorEnabled.postValue(!videoEnabled)
            } else {
                if (isSendingVideo.value == true || isReceivingVideo.value == true) {
                    Log.i("$TAG Video is being sent and/or received, disabling proximity sensor")
                    proximitySensorEnabled.postValue(false)
                } else {
                    val outputAudioDevice = currentCall.outputAudioDevice ?: coreContext.core.outputAudioDevice
                    if (outputAudioDevice != null && outputAudioDevice.type == AudioDevice.Type.Earpiece) {
                        Log.i("$TAG Audio device is earpiece, enabling proximity sensor")
                        proximitySensorEnabled.postValue(true)
                    } else {
                        Log.i("$TAG Audio device is [${outputAudioDevice?.type}], disabling proximity sensor")
                        proximitySensorEnabled.postValue(false)
                    }
                }
            }
        } else {
            Log.w("$TAG No current call, disabling proximity sensor")
            proximitySensorEnabled.postValue(false)
        }
    }
}
