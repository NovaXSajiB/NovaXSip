package com.example.telecom

import android.os.Build
import android.telecom.Call
import android.telecom.CallAudioState
import android.telecom.InCallService
import android.telecom.VideoProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class CarrierCallUiState(
    val hasActiveCall: Boolean = false,
    val phoneNumber: String = "",
    val callerDisplayName: String? = null,
    val callState: Int = Call.STATE_NEW,
    val isIncoming: Boolean = false,
    val isHeld: Boolean = false,
    val isMuted: Boolean = false,
    val isSpeakerOn: Boolean = false,
    val connectedAtMillis: Long? = null
)

object TelecomCallBridge {
    private val scope = CoroutineScope(Dispatchers.Main)
    private var serviceRef: InCallService? = null
    private var activeCall: Call? = null

    private val _carrierState = MutableStateFlow(CarrierCallUiState())
    val carrierState: StateFlow<CarrierCallUiState> = _carrierState.asStateFlow()

    private val callCallback = object : Call.Callback() {
        override fun onStateChanged(call: Call, state: Int) {
            updateFromCall(call, state)
        }

        override fun onDetailsChanged(call: Call, details: Call.Details?) {
            updateFromCall(call, getCallStateCompat(call))
        }
    }

    fun onServiceAttached(service: InCallService) {
        serviceRef = service
    }

    fun onServiceDetached(service: InCallService) {
        if (serviceRef === service) {
            serviceRef = null
        }
    }

    fun onCallAdded(service: InCallService, call: Call) {
        serviceRef = service
        activeCall?.unregisterCallback(callCallback)
        activeCall = call
        call.registerCallback(callCallback)
        updateFromCall(call, getCallStateCompat(call))
    }

    fun onCallRemoved(call: Call) {
        call.unregisterCallback(callCallback)
        if (activeCall === call) {
            activeCall = null
            _carrierState.value = CarrierCallUiState()
        }
    }

    fun onAudioStateChanged(audioState: CallAudioState?) {
        audioState ?: return
        _carrierState.value = _carrierState.value.copy(
            isMuted = audioState.isMuted,
            isSpeakerOn = (audioState.route and CallAudioState.ROUTE_SPEAKER) != 0
        )
    }

    fun answerIncoming() {
        activeCall?.answer(VideoProfile.STATE_AUDIO_ONLY)
    }

    fun disconnectOrReject() {
        val call = activeCall ?: return
        val st = getCallStateCompat(call)
        if (st == Call.STATE_RINGING) {
            call.reject(false, null)
        } else {
            call.disconnect()
        }
    }

    fun setMuted(muted: Boolean) {
        serviceRef?.setMuted(muted)
        _carrierState.value = _carrierState.value.copy(isMuted = muted)
    }

    fun setSpeaker(enabled: Boolean) {
        val route = if (enabled) CallAudioState.ROUTE_SPEAKER else CallAudioState.ROUTE_WIRED_OR_EARPIECE
        serviceRef?.setAudioRoute(route)
        _carrierState.value = _carrierState.value.copy(isSpeakerOn = enabled)
    }

    fun toggleHold() {
        val call = activeCall ?: return
        val st = getCallStateCompat(call)
        if (st == Call.STATE_HOLDING) {
            call.unhold()
        } else {
            call.hold()
        }
    }

    fun sendDtmf(digit: Char) {
        val call = activeCall ?: return
        call.playDtmfTone(digit)
        scope.launch {
            delay(160L)
            runCatching { call.stopDtmfTone() }
        }
    }

    @Suppress("DEPRECATION")
    private fun getCallStateCompat(call: Call): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            call.details?.state ?: call.state
        } else {
            call.state
        }
    }

    private fun updateFromCall(call: Call, state: Int) {
        if (state == Call.STATE_DISCONNECTED) {
            _carrierState.value = CarrierCallUiState()
            return
        }
        val handle = call.details?.handle?.schemeSpecificPart.orEmpty()
        val displayName = call.details?.callerDisplayName?.takeIf { it.isNotBlank() }
        val prev = _carrierState.value
        val connectedAt = when {
            state == Call.STATE_ACTIVE && prev.connectedAtMillis != null -> prev.connectedAtMillis
            state == Call.STATE_ACTIVE -> System.currentTimeMillis()
            else -> null
        }
        _carrierState.value = prev.copy(
            hasActiveCall = true,
            phoneNumber = handle.ifBlank { prev.phoneNumber },
            callerDisplayName = displayName ?: prev.callerDisplayName,
            callState = state,
            isIncoming = state == Call.STATE_RINGING || prev.isIncoming,
            isHeld = state == Call.STATE_HOLDING,
            connectedAtMillis = connectedAt
        )
    }
}
