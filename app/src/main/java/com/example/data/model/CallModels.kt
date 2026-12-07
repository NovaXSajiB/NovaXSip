package com.example.data.model

enum class CallMode {
    SIP,
    REGULAR
}

enum class CallDirection {
    OUTGOING,
    INCOMING,
    MISSED
}

enum class SipRegistrationState {
    UNCONFIGURED,
    CONNECTING,
    AUTHENTICATED,
    REGISTERED,
    FAILED
}

data class SipAccountConfig(
    val sipServer: String = "",
    val sipPort: Int = 5060,
    val username: String = "",
    val password: String = "",
    val transport: String = "UDP",
    val displayName: String = "",
    val autoRecordCalls: Boolean = false,
    val preferredCallMode: CallMode = CallMode.SIP,
    val preferredSimHandleId: String? = null
) {
    val isConfigured: Boolean
        get() = sipServer.isNotBlank() && username.isNotBlank()
}

data class DeviceContact(
    val id: String,
    val name: String,
    val phoneNumber: String,
    val photoUri: String? = null
)

data class SimSlotInfo(
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String,
    val phoneNumber: String?,
    val handleId: String,
    val accountHandle: android.telecom.PhoneAccountHandle? = null
) {
    val slotLabel: String
        get() = "SIM ${slotIndex + 1}"
}

data class UnifiedCallLogItem(
    val id: String,
    val phoneNumber: String,
    val displayName: String?,
    val callMode: CallMode,
    val direction: CallDirection,
    val timestampMillis: Long,
    val durationSeconds: Int,
    val sipServer: String? = null,
    val hasRecording: Boolean = false,
    val isDeviceSystemLog: Boolean = false
)
