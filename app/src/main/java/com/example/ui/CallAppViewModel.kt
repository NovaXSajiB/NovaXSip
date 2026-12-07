package com.example.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.os.Build
import android.telecom.Call
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.AiContactIntent
import com.example.ai.ContactAiAssistant
import com.example.ai.RealtimeAiVoiceController
import com.example.audio.CallRecorderManager
import com.example.audio.CallTonePlayer
import com.example.audio.PlaybackState
import com.example.audio.RecordingPlayer
import com.example.audio.RecordingState
import com.example.data.local.AppDatabase
import com.example.data.local.CallLogEntity
import com.example.data.local.CallRecordingEntity
import com.example.data.model.CallDirection
import com.example.data.model.CallMode
import com.example.data.model.DeviceContact
import com.example.data.model.SimSlotInfo
import com.example.data.model.SipAccountConfig
import com.example.data.model.SipRegistrationState
import com.example.data.model.UnifiedCallLogItem
import com.example.data.prefs.SipPreferencesRepository
import com.example.data.repository.DeviceTelecomRepository
import com.example.sip.SipCallPhase
import com.example.sip.SipEngine
import com.example.telecom.CarrierCallUiState
import com.example.telecom.TelecomCallBridge
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

enum class MainTab {
    DIALER,
    CONTACTS,
    CALL_LOGS,
    SETTINGS
}

enum class CallLogFilter {
    ALL,
    SIP_ONLY,
    REGULAR_ONLY,
    MISSED,
    RECORDINGS
}

data class ActiveCallUiState(
    val isInCallScreen: Boolean = false,
    val targetNumber: String = "",
    val contactName: String? = null,
    val callMode: CallMode = CallMode.SIP,
    val simLabel: String? = null,
    val statusLabel: String = "Dialing...",
    val elapsedSeconds: Int = 0,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val isOnHold: Boolean = false,
    val isIncomingRinging: Boolean = false,
    val hasManagedTelecomCall: Boolean = false,
    val showKeypad: Boolean = false
)

data class AiChatMessage(
    val id: String,
    val isFromUser: Boolean,
    val text: String,
    val matchedContacts: List<DeviceContact> = emptyList(),
    val smsBodyHint: String? = null
)

data class AiChatUiState(
    val isOpen: Boolean = false,
    val isLoading: Boolean = false,
    val ttsEnabled: Boolean = true,
    val messages: List<AiChatMessage> = emptyList(),
    val errorMessage: String? = null
)

data class MainUiState(
    val showMistSplash: Boolean = true,
    val showLoginDialog: Boolean = false,
    val showDefaultDialerPrompt: Boolean = false,
    val showContactDeveloperDialog: Boolean = false,
    val selectedTab: MainTab = MainTab.DIALER,
    val dialInput: String = "",
    val selectedCallMode: CallMode = CallMode.SIP,
    val logFilter: CallLogFilter = CallLogFilter.ALL,
    val contactSearchQuery: String = "",
    val contacts: List<DeviceContact> = emptyList(),
    val availableSims: List<SimSlotInfo> = emptyList(),
    val isDefaultDialer: Boolean = false,
    val selectedContactForAction: DeviceContact? = null,
    val pendingSmsBodyHint: String? = null,
    val pendingSimChoiceTarget: String? = null,
    val pendingSimChoiceContactName: String? = null,
    val sipConfig: SipAccountConfig = SipAccountConfig(),
    val sipRegState: SipRegistrationState = SipRegistrationState.UNCONFIGURED,
    val sipStatusText: String = "Not configured",
    val activeCall: ActiveCallUiState = ActiveCallUiState(),
    val recordingState: RecordingState = RecordingState(),
    val playbackState: PlaybackState = PlaybackState(),
    val aiChat: AiChatUiState = AiChatUiState(),
    val hasCallPhonePermission: Boolean = false,
    val hasPhoneStatePermission: Boolean = false,
    val hasRecordAudioPermission: Boolean = false,
    val hasContactsPermission: Boolean = false,
    val hasCallLogPermission: Boolean = false,
    val snackbarMessage: String? = null
)

class CallAppViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.getInstance(application)
    private val callLogDao = db.callLogDao()
    private val recordingDao = db.callRecordingDao()
    private val prefsRepo = SipPreferencesRepository(application)
    private val deviceRepo = DeviceTelecomRepository(application)
    private val sipEngine = SipEngine(application)
    private val recorderManager = CallRecorderManager(application, recordingDao)
    private val recordingPlayer = RecordingPlayer()
    private val callTonePlayer = CallTonePlayer()
    private val contactAiAssistant = ContactAiAssistant()
    private val voiceController = RealtimeAiVoiceController(application)
    private val aiConversationHistory = mutableListOf<Content>()

    val aiListening: StateFlow<Boolean> = voiceController.isListening
    val aiPartialTranscript: StateFlow<String> = voiceController.partialTranscript
    val aiSpeaking: StateFlow<Boolean> = voiceController.isSpeaking
    val aiVoiceError: StateFlow<String?> = voiceController.voiceError

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val systemCallLogs = MutableStateFlow<List<UnifiedCallLogItem>>(emptyList())

    val unifiedCallLogs: StateFlow<List<UnifiedCallLogItem>> = combine(
        callLogDao.observeAllLogs(),
        systemCallLogs,
        recordingDao.observeAllRecordings()
    ) { localLogs, sysLogs, recordings ->
        val recordedNumbers = recordings.map { it.phoneNumber to it.callMode }.toSet()
        val mappedLocal = localLogs.map { entity ->
            val mode = runCatching { CallMode.valueOf(entity.callMode) }.getOrDefault(CallMode.SIP)
            val dir = runCatching { CallDirection.valueOf(entity.direction) }.getOrDefault(CallDirection.OUTGOING)
            UnifiedCallLogItem(
                id = "local_${entity.id}",
                phoneNumber = entity.phoneNumber,
                displayName = entity.contactName,
                callMode = mode,
                direction = dir,
                timestampMillis = entity.timestampMillis,
                durationSeconds = entity.durationSeconds,
                sipServer = entity.sipServer,
                hasRecording = recordedNumbers.contains(entity.phoneNumber to entity.callMode),
                isDeviceSystemLog = false
            )
        }
        (mappedLocal + sysLogs).sortedByDescending { it.timestampMillis }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recordingsList: StateFlow<List<CallRecordingEntity>> = recordingDao.observeAllRecordings()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var callTimerJob: Job? = null
    private var currentCallStartedAtMillis: Long = 0L
    private var currentCallLogged: Boolean = false
    private var hasTriggeredInitialPopup: Boolean = false
    private var hasPromptedDefaultDialerThisSession: Boolean = false
    private var wasCarrierCallActive: Boolean = false
    private var lastActiveSimLabel: String? = null
    private var currentCallDirection: CallDirection = CallDirection.OUTGOING

    init {
        refreshPermissions()

        viewModelScope.launch {
            prefsRepo.sipConfigFlow.collect { config ->
                _uiState.update {
                    it.copy(
                        sipConfig = config,
                        selectedCallMode = config.preferredCallMode
                    )
                }
                if (config.isConfigured) {
                    sipEngine.connectAndRegister(config)
                }
            }
        }

        viewModelScope.launch {
            sipEngine.registrationState.collect { reg ->
                _uiState.update { it.copy(sipRegState = reg) }
            }
        }

        viewModelScope.launch {
            sipEngine.statusText.collect { text ->
                _uiState.update { it.copy(sipStatusText = text) }
            }
        }

        viewModelScope.launch {
            recorderManager.state.collect { rec ->
                _uiState.update { it.copy(recordingState = rec) }
            }
        }

        viewModelScope.launch {
            recordingPlayer.playbackState.collect { pb ->
                _uiState.update { it.copy(playbackState = pb) }
            }
        }

        viewModelScope.launch {
            sipEngine.callPhase.collect { phase ->
                handleSipCallPhase(phase)
            }
        }

        viewModelScope.launch {
            TelecomCallBridge.carrierState.collect { carrier ->
                handleCarrierCallState(carrier)
            }
        }
    }

    fun onSplashFinished() {
        viewModelScope.launch {
            val cfg = prefsRepo.sipConfigFlow.first()
            val shouldShowLogin = !hasTriggeredInitialPopup && !cfg.isConfigured
            hasTriggeredInitialPopup = true
            val showingLogin = shouldShowLogin || !cfg.isConfigured
            val shouldPromptDefault = !showingLogin && !deviceRepo.isDefaultDialer() && !hasPromptedDefaultDialerThisSession
            if (shouldPromptDefault) hasPromptedDefaultDialerThisSession = true
            _uiState.update {
                it.copy(
                    showMistSplash = false,
                    showLoginDialog = showingLogin,
                    showDefaultDialerPrompt = it.showDefaultDialerPrompt || shouldPromptDefault
                )
            }
        }
    }

    fun openLoginDialog() {
        _uiState.update { it.copy(showLoginDialog = true) }
    }

    fun dismissLoginDialog() {
        val shouldPromptDefault = !deviceRepo.isDefaultDialer() && !hasPromptedDefaultDialerThisSession
        if (shouldPromptDefault) hasPromptedDefaultDialerThisSession = true
        _uiState.update {
            it.copy(
                showLoginDialog = false,
                showDefaultDialerPrompt = it.showDefaultDialerPrompt || shouldPromptDefault
            )
        }
    }

    fun dismissDefaultDialerPrompt() {
        _uiState.update { it.copy(showDefaultDialerPrompt = false) }
    }

    fun openContactDeveloperDialog() {
        _uiState.update { it.copy(showContactDeveloperDialog = true) }
    }

    fun dismissContactDeveloperDialog() {
        _uiState.update { it.copy(showContactDeveloperDialog = false) }
    }

    fun saveAndConnectSip(
        server: String,
        username: String,
        password: String,
        transport: String = "UDP",
        displayName: String = ""
    ) {
        if (server.isBlank() || username.isBlank()) {
            showSnackbar("Please enter SIP Server and Username")
            return
        }
        viewModelScope.launch {
            prefsRepo.saveSipAccount(server, username, password, transport, displayName)
            prefsRepo.setPreferredCallMode(CallMode.SIP)
            val shouldPromptDefault = !deviceRepo.isDefaultDialer() && !hasPromptedDefaultDialerThisSession
            if (shouldPromptDefault) hasPromptedDefaultDialerThisSession = true
            _uiState.update {
                it.copy(
                    showLoginDialog = false,
                    showDefaultDialerPrompt = it.showDefaultDialerPrompt || shouldPromptDefault,
                    selectedCallMode = CallMode.SIP
                )
            }
            showSnackbar("Connecting to SIP server...")
        }
    }

    fun logoutSipAccount() {
        viewModelScope.launch {
            sipEngine.disconnect()
            prefsRepo.clearSipAccount()
            showSnackbar("SIP account disconnected")
        }
    }

    fun setAutoRecord(enabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setAutoRecord(enabled)
        }
    }

    fun selectPreferredSim(handleId: String?) {
        viewModelScope.launch {
            prefsRepo.setPreferredSimHandleId(handleId)
        }
    }

    fun createDefaultDialerIntent(): Intent? {
        return deviceRepo.createDefaultDialerIntent()
    }

    fun selectTab(tab: MainTab) {
        _uiState.update { it.copy(selectedTab = tab) }
        if (tab == MainTab.CONTACTS || tab == MainTab.CALL_LOGS || tab == MainTab.SETTINGS) {
            refreshDeviceData()
        }
    }

    fun setLogFilter(filter: CallLogFilter) {
        _uiState.update { it.copy(logFilter = filter) }
    }

    fun setContactSearchQuery(query: String) {
        _uiState.update { it.copy(contactSearchQuery = query) }
    }

    fun appendDialDigit(digit: String) {
        _uiState.update { it.copy(dialInput = it.dialInput + digit) }
    }

    fun backspaceDialDigit() {
        _uiState.update {
            if (it.dialInput.isNotEmpty()) it.copy(dialInput = it.dialInput.dropLast(1)) else it
        }
    }

    fun setDialInput(value: String) {
        _uiState.update { it.copy(dialInput = value) }
    }

    fun setPreferredCallMode(mode: CallMode) {
        _uiState.update { it.copy(selectedCallMode = mode) }
        viewModelScope.launch {
            prefsRepo.setPreferredCallMode(mode)
        }
    }

    fun refreshPermissions() {
        val hasPhone = deviceRepo.hasPermission(Manifest.permission.CALL_PHONE)
        val hasPhoneState = deviceRepo.hasPermission(Manifest.permission.READ_PHONE_STATE)
        val hasMic = deviceRepo.hasPermission(Manifest.permission.RECORD_AUDIO)
        val hasContacts = deviceRepo.hasPermission(Manifest.permission.READ_CONTACTS)
        val hasLogs = deviceRepo.hasPermission(Manifest.permission.READ_CALL_LOG)
        val isDefault = deviceRepo.isDefaultDialer()
        sipEngine.updateMicPermission(hasMic)
        _uiState.update {
            it.copy(
                hasCallPhonePermission = hasPhone,
                hasPhoneStatePermission = hasPhoneState,
                hasRecordAudioPermission = hasMic,
                hasContactsPermission = hasContacts,
                hasCallLogPermission = hasLogs,
                isDefaultDialer = isDefault,
                showDefaultDialerPrompt = if (isDefault) false else it.showDefaultDialerPrompt
            )
        }
        refreshDeviceData()
    }

    fun refreshDeviceData() {
        viewModelScope.launch {
            val contacts = deviceRepo.loadDeviceContacts()
            val sysLogs = deviceRepo.loadSystemRegularCallLogs()
            val sims = deviceRepo.loadAvailableSims()
            val isDefault = deviceRepo.isDefaultDialer()
            _uiState.update {
                it.copy(
                    contacts = contacts,
                    availableSims = sims,
                    isDefaultDialer = isDefault
                )
            }
            systemCallLogs.value = sysLogs
        }
    }

    fun placeCall(numberInput: String, overrideMode: CallMode? = null, contactNameHint: String? = null) {
        val target = numberInput.trim()
        if (target.isBlank()) {
            showSnackbar("Enter a phone number or SIP URI")
            return
        }
        val mode = overrideMode ?: _uiState.value.selectedCallMode
        val resolvedName = contactNameHint ?: resolveContactName(target)

        if (mode == CallMode.SIP) {
            if (!_uiState.value.sipConfig.isConfigured) {
                _uiState.update { it.copy(showLoginDialog = true) }
                showSnackbar("Log in to SIP server first or switch to Regular Call")
                return
            }
            startSipCallInternal(target, resolvedName)
        } else {
            val sims = _uiState.value.availableSims
            val preferredHandleId = _uiState.value.sipConfig.preferredSimHandleId
            val preferredSim = sims.firstOrNull { it.handleId == preferredHandleId }

            if (preferredSim == null && sims.size > 1) {
                _uiState.update {
                    it.copy(
                        dialInput = target,
                        pendingSimChoiceTarget = target,
                        pendingSimChoiceContactName = resolvedName
                    )
                }
            } else {
                startRegularCallWithSim(target, resolvedName, preferredSim ?: sims.firstOrNull())
            }
        }
    }

    fun dismissSimChooser() {
        _uiState.update {
            it.copy(
                pendingSimChoiceTarget = null,
                pendingSimChoiceContactName = null
            )
        }
    }

    fun confirmSimAndPlaceCall(simSlot: SimSlotInfo) {
        val target = _uiState.value.pendingSimChoiceTarget ?: return
        val name = _uiState.value.pendingSimChoiceContactName
        _uiState.update {
            it.copy(
                pendingSimChoiceTarget = null,
                pendingSimChoiceContactName = null
            )
        }
        startRegularCallWithSim(target, name, simSlot)
    }

    private fun startSipCallInternal(target: String, resolvedName: String?) {
        currentCallStartedAtMillis = System.currentTimeMillis()
        currentCallLogged = false
        currentCallDirection = CallDirection.OUTGOING
        lastActiveSimLabel = null

        _uiState.update {
            it.copy(
                dialInput = target,
                activeCall = ActiveCallUiState(
                    isInCallScreen = true,
                    targetNumber = target,
                    contactName = resolvedName,
                    callMode = CallMode.SIP,
                    simLabel = null,
                    statusLabel = "SIP Dialing...",
                    elapsedSeconds = 0,
                    isMuted = false,
                    isSpeakerOn = false,
                    isOnHold = false,
                    isIncomingRinging = false,
                    hasManagedTelecomCall = false,
                    showKeypad = false
                )
            )
        }

        sipEngine.startSipCall(target, _uiState.value.hasRecordAudioPermission)
        if (_uiState.value.sipConfig.autoRecordCalls && _uiState.value.hasRecordAudioPermission) {
            viewModelScope.launch {
                delay(800L)
                if (_uiState.value.activeCall.isInCallScreen && !_uiState.value.recordingState.isRecording) {
                    toggleCallRecording()
                }
            }
        }
    }

    private fun startRegularCallWithSim(target: String, resolvedName: String?, simSlot: SimSlotInfo?) {
        val simText = simSlot?.let { "${it.slotLabel} • ${it.displayName}" }
        lastActiveSimLabel = simText
        currentCallStartedAtMillis = System.currentTimeMillis()
        currentCallLogged = false
        currentCallDirection = CallDirection.OUTGOING

        val launched = deviceRepo.placeCarrierCall(target, simSlot)
        if (!launched) {
            showSnackbar("Unable to place regular call. Check Phone permissions.")
            return
        }

        val managedNow = TelecomCallBridge.carrierState.value.hasActiveCall
        _uiState.update {
            it.copy(
                dialInput = target,
                activeCall = ActiveCallUiState(
                    isInCallScreen = true,
                    targetNumber = target,
                    contactName = resolvedName,
                    callMode = CallMode.REGULAR,
                    simLabel = simText,
                    statusLabel = if (managedNow) "Calling..." else "Carrier Call Active",
                    elapsedSeconds = 0,
                    isMuted = false,
                    isSpeakerOn = false,
                    isOnHold = false,
                    isIncomingRinging = false,
                    hasManagedTelecomCall = managedNow,
                    showKeypad = false
                )
            )
        }

        if (!managedNow) {
            startCallTimer()
        }

        if (_uiState.value.sipConfig.autoRecordCalls && _uiState.value.hasRecordAudioPermission) {
            viewModelScope.launch {
                delay(600L)
                if (_uiState.value.activeCall.isInCallScreen && !_uiState.value.recordingState.isRecording) {
                    toggleCallRecording()
                }
            }
        }
    }

    /**
     * Seamlessly switches the active call between SIP and Regular Carrier call right from the caller screen.
     */
    fun switchActiveCallMode() {
        val current = _uiState.value.activeCall
        if (!current.isInCallScreen) return

        val targetMode = if (current.callMode == CallMode.SIP) CallMode.REGULAR else CallMode.SIP
        if (targetMode == CallMode.SIP && !_uiState.value.sipConfig.isConfigured) {
            showSnackbar("Configure SIP Server login to switch to SIP")
            _uiState.update { it.copy(showLoginDialog = true) }
            return
        }

        val wasRecording = _uiState.value.recordingState.isRecording
        if (wasRecording) {
            recorderManager.stopRecording()
        }

        // Persist the outgoing segment before switching transport
        persistCallLogIfNeeded(current.targetNumber, current.contactName, current.callMode, current.elapsedSeconds)

        if (current.callMode == CallMode.SIP) {
            callTonePlayer.stopRingback()
            sipEngine.hangupSipCall()
        } else if (current.hasManagedTelecomCall) {
            callTonePlayer.stopRingback()
            wasCarrierCallActive = false
            TelecomCallBridge.disconnectOrReject()
        }

        callTimerJob?.cancel()
        callTimerJob = null
        currentCallStartedAtMillis = System.currentTimeMillis()
        currentCallLogged = false
        currentCallDirection = CallDirection.OUTGOING

        if (targetMode == CallMode.SIP) {
            lastActiveSimLabel = null
            _uiState.update {
                it.copy(
                    selectedCallMode = CallMode.SIP,
                    activeCall = current.copy(
                        callMode = CallMode.SIP,
                        simLabel = null,
                        statusLabel = "Switched to SIP • Dialing...",
                        elapsedSeconds = 0,
                        isOnHold = false,
                        isIncomingRinging = false,
                        hasManagedTelecomCall = false
                    )
                )
            }
            sipEngine.startSipCall(current.targetNumber, _uiState.value.hasRecordAudioPermission)
        } else {
            val sims = _uiState.value.availableSims
            val preferred = sims.firstOrNull { it.handleId == _uiState.value.sipConfig.preferredSimHandleId }
                ?: sims.firstOrNull()
            val simText = preferred?.let { "${it.slotLabel} • ${it.displayName}" }
            lastActiveSimLabel = simText

            val launched = deviceRepo.placeCarrierCall(current.targetNumber, preferred)
            _uiState.update {
                it.copy(
                    selectedCallMode = CallMode.REGULAR,
                    activeCall = current.copy(
                        callMode = CallMode.REGULAR,
                        simLabel = simText,
                        statusLabel = "Switched to Regular Call",
                        elapsedSeconds = 0,
                        isOnHold = false,
                        isIncomingRinging = false,
                        hasManagedTelecomCall = TelecomCallBridge.carrierState.value.hasActiveCall
                    )
                )
            }
            if (!launched) {
                showSnackbar("Unable to place regular carrier call")
            } else if (!TelecomCallBridge.carrierState.value.hasActiveCall) {
                startCallTimer()
            }
        }

        if (wasRecording && _uiState.value.hasRecordAudioPermission) {
            viewModelScope.launch {
                delay(500L)
                if (_uiState.value.activeCall.isInCallScreen) {
                    toggleCallRecording()
                }
            }
        }
    }

    fun answerIncomingCarrierCall() {
        TelecomCallBridge.answerIncoming()
    }

    fun toggleCarrierHold() {
        if (_uiState.value.activeCall.callMode == CallMode.REGULAR && _uiState.value.activeCall.hasManagedTelecomCall) {
            TelecomCallBridge.toggleHold()
        }
    }

    fun endActiveCall() {
        val active = _uiState.value.activeCall
        callTonePlayer.playEndCallBeep()
        if (_uiState.value.recordingState.isRecording) {
            recorderManager.stopRecording()
        }
        callTimerJob?.cancel()
        callTimerJob = null

        persistCallLogIfNeeded(active.targetNumber, active.contactName, active.callMode, active.elapsedSeconds)

        if (active.callMode == CallMode.SIP) {
            sipEngine.hangupSipCall()
        } else if (active.hasManagedTelecomCall) {
            wasCarrierCallActive = false
            TelecomCallBridge.disconnectOrReject()
        }

        lastActiveSimLabel = null
        _uiState.update {
            it.copy(activeCall = ActiveCallUiState(isInCallScreen = false))
        }
        refreshDeviceData()
    }

    fun toggleMute() {
        val active = _uiState.value.activeCall
        val next = !active.isMuted
        if (active.callMode == CallMode.SIP) {
            sipEngine.setMuted(next)
        } else if (active.hasManagedTelecomCall) {
            TelecomCallBridge.setMuted(next)
        }
        _uiState.update { it.copy(activeCall = it.activeCall.copy(isMuted = next)) }
    }

    fun toggleSpeaker() {
        val active = _uiState.value.activeCall
        val next = !active.isSpeakerOn
        if (active.callMode == CallMode.SIP) {
            sipEngine.setSpeakerphone(next)
        } else if (active.hasManagedTelecomCall) {
            TelecomCallBridge.setSpeaker(next)
        }
        _uiState.update { it.copy(activeCall = it.activeCall.copy(isSpeakerOn = next)) }
    }

    fun toggleInCallKeypad() {
        _uiState.update {
            it.copy(activeCall = it.activeCall.copy(showKeypad = !it.activeCall.showKeypad))
        }
    }

    fun sendInCallDtmf(digit: Char) {
        val active = _uiState.value.activeCall
        if (active.callMode == CallMode.SIP) {
            sipEngine.sendDtmf(digit)
        } else if (active.hasManagedTelecomCall) {
            TelecomCallBridge.sendDtmf(digit)
        }
    }

    fun toggleCallRecording() {
        if (!_uiState.value.hasRecordAudioPermission) {
            showSnackbar("Microphone permission is required to record calls")
            return
        }
        if (_uiState.value.recordingState.isRecording) {
            recorderManager.stopRecording()
            showSnackbar("Call recording saved locally")
        } else {
            val active = _uiState.value.activeCall
            val ok = recorderManager.startRecording(
                phoneNumber = active.targetNumber,
                contactName = active.contactName,
                callMode = active.callMode,
                rtpSession = sipEngine.getActiveRtpSession()
            )
            if (!ok) {
                showSnackbar(_uiState.value.recordingState.errorMessage ?: "Could not start recording")
            }
        }
    }

    fun togglePlayRecording(recording: CallRecordingEntity) {
        recordingPlayer.togglePlay(recording.id, recording.filePath)
    }

    fun deleteRecording(recording: CallRecordingEntity) {
        if (_uiState.value.playbackState.playingRecordingId == recording.id) {
            recordingPlayer.stop()
        }
        viewModelScope.launch {
            runCatching { File(recording.filePath).delete() }
            recordingDao.deleteRecordingById(recording.id)
            showSnackbar("Recording deleted")
        }
    }

    fun shareRecordingIntent(recording: CallRecordingEntity): Intent? {
        val file = File(recording.filePath)
        if (!file.exists()) return null
        val ctx = getApplication<Application>()
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return Intent(Intent.ACTION_SEND).apply {
            type = if (file.name.endsWith(".wav")) "audio/wav" else "audio/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    fun deleteLocalCallLog(unifiedId: String) {
        if (!unifiedId.startsWith("local_")) return
        val id = unifiedId.removePrefix("local_").toLongOrNull() ?: return
        viewModelScope.launch {
            callLogDao.deleteLogById(id)
        }
    }

    fun getRecordingsFolderPath(): String {
        return recorderManager.getRecordingsDirectory().absolutePath
    }

    fun clearSnackbar() {
        _uiState.update { it.copy(snackbarMessage = null) }
    }

    private fun showSnackbar(message: String) {
        _uiState.update { it.copy(snackbarMessage = message) }
    }

    private fun handleCarrierCallState(carrier: CarrierCallUiState) {
        if (carrier.hasActiveCall) {
            val isNewCall = !wasCarrierCallActive
            wasCarrierCallActive = true

            val currentActive = _uiState.value.activeCall
            val number = carrier.phoneNumber.ifBlank { currentActive.targetNumber }
            val resolvedName = carrier.callerDisplayName
                ?: resolveContactName(number)
                ?: currentActive.contactName

            if (isNewCall) {
                currentCallStartedAtMillis = System.currentTimeMillis()
                currentCallLogged = false
                currentCallDirection = if (carrier.isIncoming) CallDirection.INCOMING else CallDirection.OUTGOING
            }

            val statusLabel = when (carrier.callState) {
                Call.STATE_RINGING -> "Incoming Call..."
                Call.STATE_DIALING, Call.STATE_CONNECTING, Call.STATE_NEW -> "Calling..."
                Call.STATE_ACTIVE -> "Connected"
                Call.STATE_HOLDING -> "On Hold"
                Call.STATE_DISCONNECTING -> "Disconnecting..."
                else -> "Carrier Call Active"
            }

            val connectedAt = carrier.connectedAtMillis
            if (carrier.callState == Call.STATE_ACTIVE && connectedAt != null) {
                startCarrierConnectedTimer(connectedAt)
            } else if (carrier.callState != Call.STATE_HOLDING) {
                callTimerJob?.cancel()
                callTimerJob = null
            }

            val elapsed = if (connectedAt != null && (carrier.callState == Call.STATE_ACTIVE || carrier.callState == Call.STATE_HOLDING)) {
                ((System.currentTimeMillis() - connectedAt) / 1000L).toInt().coerceAtLeast(0)
            } else {
                0
            }

            _uiState.update { state ->
                state.copy(
                    showMistSplash = if (carrier.isIncoming) false else state.showMistSplash,
                    activeCall = state.activeCall.copy(
                        isInCallScreen = true,
                        targetNumber = number,
                        contactName = resolvedName,
                        callMode = CallMode.REGULAR,
                        simLabel = lastActiveSimLabel ?: state.activeCall.simLabel,
                        statusLabel = statusLabel,
                        elapsedSeconds = elapsed,
                        isMuted = carrier.isMuted,
                        isSpeakerOn = carrier.isSpeakerOn,
                        isOnHold = carrier.isHeld,
                        isIncomingRinging = carrier.callState == Call.STATE_RINGING,
                        hasManagedTelecomCall = true
                    )
                )
            }
        } else if (wasCarrierCallActive) {
            wasCarrierCallActive = false
            val active = _uiState.value.activeCall
            if (active.isInCallScreen && active.callMode == CallMode.REGULAR) {
                callTonePlayer.playEndCallBeep()
                if (_uiState.value.recordingState.isRecording) {
                    recorderManager.stopRecording()
                }
                callTimerJob?.cancel()
                callTimerJob = null
                persistCallLogIfNeeded(active.targetNumber, active.contactName, CallMode.REGULAR, active.elapsedSeconds)
                lastActiveSimLabel = null
                _uiState.update {
                    it.copy(activeCall = ActiveCallUiState(isInCallScreen = false))
                }
                refreshDeviceData()
            }
        }
    }

    private fun handleSipCallPhase(phase: SipCallPhase) {
        val active = _uiState.value.activeCall
        if (!active.isInCallScreen || active.callMode != CallMode.SIP) {
            if (phase is SipCallPhase.Ended || phase is SipCallPhase.Idle) {
                callTonePlayer.stopRingback()
            }
            return
        }

        when (phase) {
            is SipCallPhase.Dialing -> {
                callTonePlayer.stopRingback()
                _uiState.update { it.copy(activeCall = active.copy(statusLabel = "Dialing SIP...")) }
            }
            is SipCallPhase.Ringing -> {
                callTonePlayer.startRingback()
                _uiState.update { it.copy(activeCall = active.copy(statusLabel = "Ringing...")) }
            }
            is SipCallPhase.Connected -> {
                callTonePlayer.stopRingback()
                _uiState.update { it.copy(activeCall = active.copy(statusLabel = "Connected")) }
                startCallTimer()
            }
            is SipCallPhase.Ended -> {
                callTonePlayer.playEndCallBeep()
                if (_uiState.value.recordingState.isRecording) {
                    recorderManager.stopRecording()
                }
                callTimerJob?.cancel()
                callTimerJob = null
                persistCallLogIfNeeded(active.targetNumber, active.contactName, CallMode.SIP, active.elapsedSeconds)
                _uiState.update {
                    it.copy(
                        activeCall = ActiveCallUiState(isInCallScreen = false),
                        snackbarMessage = phase.reason
                    )
                }
            }
            SipCallPhase.Idle -> {
                callTonePlayer.stopRingback()
            }
        }
    }

    private fun startCarrierConnectedTimer(connectedAtMillis: Long) {
        if (callTimerJob?.isActive == true) return
        callTimerJob = viewModelScope.launch {
            while (true) {
                val secs = ((System.currentTimeMillis() - connectedAtMillis) / 1000L).toInt().coerceAtLeast(0)
                _uiState.update {
                    if (it.activeCall.isInCallScreen && it.activeCall.callMode == CallMode.REGULAR) {
                        it.copy(activeCall = it.activeCall.copy(elapsedSeconds = secs))
                    } else it
                }
                delay(1000L)
            }
        }
    }

    private fun startCallTimer() {
        callTimerJob?.cancel()
        callTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update {
                    if (it.activeCall.isInCallScreen) {
                        it.copy(activeCall = it.activeCall.copy(elapsedSeconds = it.activeCall.elapsedSeconds + 1))
                    } else it
                }
            }
        }
    }

    private fun persistCallLogIfNeeded(
        number: String,
        contactName: String?,
        mode: CallMode,
        durationSeconds: Int
    ) {
        if (currentCallLogged || number.isBlank()) return
        currentCallLogged = true
        val dir = if (currentCallDirection == CallDirection.INCOMING && durationSeconds == 0) {
            CallDirection.MISSED
        } else {
            currentCallDirection
        }
        val entity = CallLogEntity(
            phoneNumber = number,
            contactName = contactName,
            callMode = mode.name,
            direction = dir.name,
            timestampMillis = currentCallStartedAtMillis.takeIf { it > 0 } ?: System.currentTimeMillis(),
            durationSeconds = durationSeconds,
            sipServer = if (mode == CallMode.SIP) _uiState.value.sipConfig.sipServer else null
        )
        viewModelScope.launch {
            callLogDao.insertLog(entity)
        }
    }

    private fun resolveContactName(number: String): String? {
        val clean = number.filter { it.isDigit() }
        if (clean.isEmpty()) return null
        return _uiState.value.contacts.firstOrNull { contact ->
            val contactClean = contact.phoneNumber.filter { it.isDigit() }
            contactClean == clean || (clean.length >= 7 && contactClean.endsWith(clean.takeLast(7)))
        }?.name
    }

    fun openContactActionDialog(contact: DeviceContact, smsHint: String? = null) {
        _uiState.update {
            it.copy(
                selectedContactForAction = contact,
                pendingSmsBodyHint = smsHint
            )
        }
    }

    fun dismissContactActionDialog() {
        _uiState.update {
            it.copy(selectedContactForAction = null, pendingSmsBodyHint = null)
        }
    }

    fun sendSmsToContact(phoneNumber: String, messageBody: String? = null) {
        val ok = deviceRepo.openSmsComposer(phoneNumber, messageBody)
        if (!ok) {
            showSnackbar("No SMS app available on device")
        }
    }

    fun openRealtimeAi() {
        refreshDeviceData()
        voiceController.warmup()
        voiceController.clearError()
        _uiState.update { it.copy(aiChat = it.aiChat.copy(isOpen = true, errorMessage = null)) }
    }

    fun closeRealtimeAi() {
        voiceController.stopListening()
        voiceController.stopSpeaking()
        _uiState.update { it.copy(aiChat = it.aiChat.copy(isOpen = false)) }
    }

    fun toggleAiTts() {
        val next = !_uiState.value.aiChat.ttsEnabled
        if (!next) voiceController.stopSpeaking()
        _uiState.update { it.copy(aiChat = it.aiChat.copy(ttsEnabled = next)) }
    }

    fun toggleAiVoiceMic() {
        if (!_uiState.value.hasRecordAudioPermission) {
            showSnackbar("Microphone permission is required for voice AI")
            return
        }
        if (voiceController.isListening.value) {
            voiceController.stopListening()
        } else {
            voiceController.startListening { spokenText ->
                askRealtimeAi(spokenText)
            }
        }
    }

    fun askRealtimeAi(query: String) {
        val cleanQuery = query.trim()
        if (cleanQuery.isBlank()) return

        voiceController.clearError()
        val userMsg = AiChatMessage(
            id = "u_${System.currentTimeMillis()}",
            isFromUser = true,
            text = cleanQuery
        )
        _uiState.update {
            it.copy(
                aiChat = it.aiChat.copy(
                    isLoading = true,
                    errorMessage = null,
                    messages = it.aiChat.messages + userMsg
                )
            )
        }

        viewModelScope.launch {
            try {
                val contactsSnapshot = _uiState.value.contacts.ifEmpty {
                    deviceRepo.loadDeviceContacts().also { loaded ->
                        _uiState.update { it.copy(contacts = loaded) }
                    }
                }
                val result = contactAiAssistant.askAssistant(
                    userQuery = cleanQuery,
                    contacts = contactsSnapshot,
                    chatHistory = aiConversationHistory.toList()
                )
                aiConversationHistory.add(content("user") { text(cleanQuery) })
                aiConversationHistory.add(content("model") { text(result.replyMessage) })

                val aiMsg = AiChatMessage(
                    id = "a_${System.currentTimeMillis()}",
                    isFromUser = false,
                    text = result.replyMessage,
                    matchedContacts = result.matchedContacts,
                    smsBodyHint = result.smsBodyHint
                )

                val singleMatch = result.matchedContacts.singleOrNull()
                _uiState.update { state ->
                    state.copy(
                        contactSearchQuery = singleMatch?.name ?: state.contactSearchQuery,
                        aiChat = state.aiChat.copy(
                            isLoading = false,
                            messages = state.aiChat.messages + aiMsg
                        )
                    )
                }

                if (_uiState.value.aiChat.ttsEnabled) {
                    voiceController.speak(result.replyMessage)
                }

                if (singleMatch != null && (result.intent == AiContactIntent.CALL_SIP ||
                        result.intent == AiContactIntent.CALL_REGULAR ||
                        result.intent == AiContactIntent.SEND_SMS ||
                        result.intent == AiContactIntent.FIND_CONTACT)
                ) {
                    _uiState.update { it.copy(dialInput = singleMatch.phoneNumber) }
                }
            } catch (e: TimeoutCancellationException) {
                Log.e("CallAppViewModel", "Realtime AI request timed out", e)
                _uiState.update {
                    it.copy(
                        aiChat = it.aiChat.copy(
                            isLoading = false,
                            errorMessage = "AI response timed out. Please try again."
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("CallAppViewModel", "Realtime AI failed", e)
                _uiState.update {
                    it.copy(
                        aiChat = it.aiChat.copy(
                            isLoading = false,
                            errorMessage = e.localizedMessage ?: "Failed to connect to AI."
                        )
                    )
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        callTonePlayer.release()
        sipEngine.disconnect()
        recordingPlayer.stop()
        voiceController.release()
    }
}
