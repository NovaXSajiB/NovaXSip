package com.example.sip

import android.content.Context
import android.media.AudioManager
import com.example.data.model.SipAccountConfig
import com.example.data.model.SipRegistrationState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Socket
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

sealed class SipCallPhase {
    data object Idle : SipCallPhase()
    data class Dialing(val target: String) : SipCallPhase()
    data class Ringing(val target: String) : SipCallPhase()
    data class Connected(val target: String, val connectedAtMillis: Long) : SipCallPhase()
    data class Ended(val reason: String) : SipCallPhase()
}

/**
 * Pure Kotlin RFC 3261 SIP signaling client (UDP/TCP) with Digest MD5 authentication
 * and SDP negotiation for real VoIP calling.
 */
class SipEngine(private val context: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _registrationState = MutableStateFlow(SipRegistrationState.UNCONFIGURED)
    val registrationState: StateFlow<SipRegistrationState> = _registrationState.asStateFlow()

    private val _statusText = MutableStateFlow("Not configured")
    val statusText: StateFlow<String> = _statusText.asStateFlow()

    private val _callPhase = MutableStateFlow<SipCallPhase>(SipCallPhase.Idle)
    val callPhase: StateFlow<SipCallPhase> = _callPhase.asStateFlow()

    private var activeConfig: SipAccountConfig = SipAccountConfig()
    private var udpSocket: DatagramSocket? = null
    private var tcpSocket: Socket? = null
    private var listenerJob: Job? = null
    private var keepAliveJob: Job? = null

    private val cseqCounter = AtomicInteger(1)
    private var currentCallId: String = ""
    private var currentFromTag: String = ""
    private var currentToTag: String = ""
    private var currentTargetUri: String = ""
    private var currentLocalRtpPort: Int = 18400
    private var inviteCSeq: Int = 1
    private var inviteSentAuth: Boolean = false
    private var registerSentAuth: Boolean = false

    private var rtpAudioSession: RtpAudioSession? = null
    private var hasMicPermission: Boolean = false

    fun updateMicPermission(granted: Boolean) {
        hasMicPermission = granted
    }

    fun getActiveRtpSession(): RtpAudioSession? = rtpAudioSession

    fun connectAndRegister(config: SipAccountConfig) {
        activeConfig = config
        if (!config.isConfigured) {
            disconnect()
            _registrationState.value = SipRegistrationState.UNCONFIGURED
            _statusText.value = "SIP account not configured"
            return
        }

        disconnectInternal(keepStatus = true)
        _registrationState.value = SipRegistrationState.CONNECTING
        _statusText.value = "Connecting to ${config.sipServer}..."
        registerSentAuth = false

        scope.launch {
            runCatching {
                val serverAddr = InetAddress.getByName(config.sipServer)
                val localIp = resolveLocalIpAddress()
                val localPort = 5070 + (System.currentTimeMillis() % 400).toInt()

                if (config.transport.equals("TCP", ignoreCase = true)) {
                    val sock = Socket(serverAddr, config.sipPort)
                    sock.soTimeout = 0
                    tcpSocket = sock
                    startTcpListener(sock, config, localIp)
                } else {
                    val sock = DatagramSocket(localPort).apply {
                        soTimeout = 0
                    }
                    udpSocket = sock
                    startUdpListener(sock, serverAddr, config, localIp)
                }

                sendRegisterPacket(config, localIp, authHeader = null)

                keepAliveJob = scope.launch {
                    while (isActive) {
                        delay(45_000L)
                        if (_registrationState.value == SipRegistrationState.REGISTERED ||
                            _registrationState.value == SipRegistrationState.AUTHENTICATED
                        ) {
                            sendRegisterPacket(config, resolveLocalIpAddress(), authHeader = null)
                        }
                    }
                }
            }.onFailure { err ->
                _registrationState.value = SipRegistrationState.FAILED
                _statusText.value = "Connection error: ${err.localizedMessage ?: "Unreachable"}"
            }
        }
    }

    fun startSipCall(target: String, micPermissionGranted: Boolean) {
        hasMicPermission = micPermissionGranted
        val cfg = activeConfig
        if (!cfg.isConfigured) {
            _callPhase.value = SipCallPhase.Ended("SIP server not logged in")
            return
        }

        val cleanTarget = target.trim().removePrefix("sip:")
        val targetUri = if (cleanTarget.contains("@")) "sip:$cleanTarget" else "sip:$cleanTarget@${cfg.sipServer}"
        currentTargetUri = targetUri
        currentCallId = "${UUID.randomUUID()}@${resolveLocalIpAddress()}"
        currentFromTag = UUID.randomUUID().toString().take(8)
        currentToTag = ""
        inviteSentAuth = false
        currentLocalRtpPort = 18400 + ((System.currentTimeMillis() % 1000).toInt() * 2)

        _callPhase.value = SipCallPhase.Dialing(cleanTarget)

        scope.launch {
            if (udpSocket == null && tcpSocket == null) {
                connectAndRegister(cfg)
                delay(450L)
            }
            sendInvitePacket(cfg, targetUri, authHeader = null)
        }
    }

    fun hangupSipCall() {
        val cfg = activeConfig
        val target = currentTargetUri
        val phase = _callPhase.value
        rtpAudioSession?.stop()
        rtpAudioSession = null
        resetAudioMode()

        if (cfg.isConfigured && target.isNotBlank()) {
            scope.launch {
                when (phase) {
                    is SipCallPhase.Connected -> sendByePacket(cfg, target)
                    is SipCallPhase.Dialing, is SipCallPhase.Ringing -> sendCancelPacket(cfg, target)
                    else -> Unit
                }
            }
        }
        _callPhase.value = SipCallPhase.Idle
    }

    fun setMuted(muted: Boolean) {
        rtpAudioSession?.isMuted = muted
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        am?.isMicrophoneMute = muted
    }

    fun setSpeakerphone(enabled: Boolean) {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            am.mode = AudioManager.MODE_IN_COMMUNICATION
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = enabled
        }
    }

    fun sendDtmf(digit: Char) {
        rtpAudioSession?.sendDtmfEvent(digit)
        val cfg = activeConfig
        val target = currentTargetUri
        if (cfg.isConfigured && target.isNotBlank() && _callPhase.value is SipCallPhase.Connected) {
            scope.launch {
                val localIp = resolveLocalIpAddress()
                val port = getLocalSipPort()
                val branch = "z9hG4bK${UUID.randomUUID().toString().take(10)}"
                val cseq = cseqCounter.getAndIncrement()
                val body = "Signal=$digit\r\nDuration=160\r\n"
                val toLine = if (currentToTag.isNotBlank()) "<$target>;tag=$currentToTag" else "<$target>"
                val msg = buildString {
                    append("INFO $target SIP/2.0\r\n")
                    append("Via: SIP/2.0/${cfg.transport} $localIp:$port;rport;branch=$branch\r\n")
                    append("Max-Forwards: 70\r\n")
                    append("From: \"${cfg.username}\" <sip:${cfg.username}@${cfg.sipServer}>;tag=$currentFromTag\r\n")
                    append("To: $toLine\r\n")
                    append("Call-ID: $currentCallId\r\n")
                    append("CSeq: $cseq INFO\r\n")
                    append("Content-Type: application/dtmf-relay\r\n")
                    append("Content-Length: ${body.toByteArray().size}\r\n\r\n")
                    append(body)
                }
                sendSipRaw(cfg, msg)
            }
        }
    }

    fun disconnect() {
        hangupSipCall()
        disconnectInternal(keepStatus = false)
    }

    private fun disconnectInternal(keepStatus: Boolean) {
        keepAliveJob?.cancel()
        keepAliveJob = null
        listenerJob?.cancel()
        listenerJob = null
        runCatching { udpSocket?.close() }
        runCatching { tcpSocket?.close() }
        udpSocket = null
        tcpSocket = null
        if (!keepStatus) {
            _registrationState.value = SipRegistrationState.UNCONFIGURED
            _statusText.value = "Disconnected"
        }
    }

    private fun startUdpListener(
        sock: DatagramSocket,
        serverAddr: InetAddress,
        config: SipAccountConfig,
        localIp: String
    ) {
        listenerJob = scope.launch {
            val buf = ByteArray(8192)
            val pkt = DatagramPacket(buf, buf.size)
            while (isActive && !sock.isClosed) {
                val ok = runCatching {
                    sock.receive(pkt)
                    true
                }.getOrDefault(false)
                if (!ok) break
                val raw = String(pkt.data, 0, pkt.length, Charsets.UTF_8)
                handleIncomingSipMessage(raw, config, localIp)
            }
        }
    }

    private fun startTcpListener(
        sock: Socket,
        config: SipAccountConfig,
        localIp: String
    ) {
        listenerJob = scope.launch {
            val reader = BufferedReader(InputStreamReader(sock.getInputStream()))
            val headerBuilder = StringBuilder()
            while (isActive && !sock.isClosed) {
                val line = runCatching { reader.readLine() }.getOrNull() ?: break
                if (line.isEmpty()) {
                    val headersText = headerBuilder.toString()
                    headerBuilder.clear()
                    val contentLength = Regex("Content-Length:\\s*(\\d+)", RegexOption.IGNORE_CASE)
                        .find(headersText)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val body = if (contentLength > 0) {
                        val chars = CharArray(contentLength)
                        var readTotal = 0
                        while (readTotal < contentLength) {
                            val r = reader.read(chars, readTotal, contentLength - readTotal)
                            if (r <= 0) break
                            readTotal += r
                        }
                        String(chars, 0, readTotal)
                    } else ""
                    handleIncomingSipMessage("$headersText\r\n$body", config, localIp)
                } else {
                    headerBuilder.append(line).append("\r\n")
                }
            }
        }
    }

    private suspend fun handleIncomingSipMessage(
        raw: String,
        config: SipAccountConfig,
        localIp: String
    ) {
        val lines = raw.split("\r\n", "\n")
        val startLine = lines.firstOrNull()?.trim() ?: return

        // Handle remote BYE
        if (startLine.startsWith("BYE ", ignoreCase = true)) {
            val callId = extractHeader(raw, "Call-ID")
            if (callId == currentCallId) {
                val via = extractHeader(raw, "Via") ?: ""
                val from = extractHeader(raw, "From") ?: ""
                val to = extractHeader(raw, "To") ?: ""
                val cseq = extractHeader(raw, "CSeq") ?: "1 BYE"
                val okResp = "SIP/2.0 200 OK\r\nVia: $via\r\nFrom: $from\r\nTo: $to\r\nCall-ID: $callId\r\nCSeq: $cseq\r\nContent-Length: 0\r\n\r\n"
                sendSipRaw(config, okResp)
                rtpAudioSession?.stop()
                rtpAudioSession = null
                resetAudioMode()
                _callPhase.value = SipCallPhase.Ended("Remote party hung up")
            }
            return
        }

        if (!startLine.startsWith("SIP/2.0 ")) return
        val statusCode = startLine.removePrefix("SIP/2.0 ").trim().substringBefore(" ").toIntOrNull() ?: return
        val cseqHeader = extractHeader(raw, "CSeq") ?: ""
        val method = cseqHeader.substringAfter(" ").trim().uppercase()

        if (method == "REGISTER") {
            when (statusCode) {
                200 -> {
                    _registrationState.value = SipRegistrationState.REGISTERED
                    _statusText.value = "Registered."
                }
                401, 407 -> {
                    if (!registerSentAuth) {
                        registerSentAuth = true
                        _registrationState.value = SipRegistrationState.AUTHENTICATED
                        _statusText.value = "Authenticating..."
                        val challenge = extractHeader(raw, "WWW-Authenticate")
                            ?: extractHeader(raw, "Proxy-Authenticate")
                        if (challenge != null) {
                            val headerName = if (statusCode == 407) "Proxy-Authorization" else "Authorization"
                            val authValue = buildDigestHeader(
                                challenge = challenge,
                                method = "REGISTER",
                                uri = "sip:${config.sipServer}",
                                username = config.username,
                                password = config.password
                            )
                            sendRegisterPacket(config, localIp, "$headerName: $authValue")
                        }
                    } else {
                        _registrationState.value = SipRegistrationState.FAILED
                        _statusText.value = "Authentication failed (check username/password)"
                    }
                }
                in 400..699 -> {
                    _registrationState.value = SipRegistrationState.FAILED
                    _statusText.value = "SIP Error $statusCode"
                }
            }
        } else if (method == "INVITE") {
            val toHeader = extractHeader(raw, "To") ?: ""
            val toTagMatch = Regex("tag=([^;\\s>]+)").find(toHeader)
            if (toTagMatch != null) {
                currentToTag = toTagMatch.groupValues[1]
            }

            when (statusCode) {
                100 -> Unit
                180, 183 -> {
                    val targetName = currentTargetUri.removePrefix("sip:").substringBefore("@")
                    _callPhase.value = SipCallPhase.Ringing(targetName)
                }
                200 -> {
                    sendAckPacket(config, currentTargetUri)
                    val remoteIp = Regex("c=IN IP4 ([\\d.]+)").find(raw)?.groupValues?.get(1) ?: config.sipServer
                    val remoteRtpPort = Regex("m=audio (\\d+)").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 10000
                    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                    am?.mode = AudioManager.MODE_IN_COMMUNICATION

                    rtpAudioSession?.stop()
                    rtpAudioSession = RtpAudioSession(
                        localPort = currentLocalRtpPort,
                        remoteHost = remoteIp,
                        remotePort = remoteRtpPort,
                        payloadType = 0
                    ).also { it.start(hasMicPermission) }

                    val targetName = currentTargetUri.removePrefix("sip:").substringBefore("@")
                    _callPhase.value = SipCallPhase.Connected(targetName, System.currentTimeMillis())
                }
                401, 407 -> {
                    sendAckPacket(config, currentTargetUri)
                    if (!inviteSentAuth) {
                        inviteSentAuth = true
                        val challenge = extractHeader(raw, "Proxy-Authenticate")
                            ?: extractHeader(raw, "WWW-Authenticate")
                        if (challenge != null) {
                            val headerName = if (statusCode == 407) "Proxy-Authorization" else "Authorization"
                            val authValue = buildDigestHeader(
                                challenge = challenge,
                                method = "INVITE",
                                uri = currentTargetUri,
                                username = config.username,
                                password = config.password
                            )
                            sendInvitePacket(config, currentTargetUri, "$headerName: $authValue")
                        }
                    } else {
                        _callPhase.value = SipCallPhase.Ended("SIP Auth Failed ($statusCode)")
                    }
                }
                in 400..699 -> {
                    sendAckPacket(config, currentTargetUri)
                    rtpAudioSession?.stop()
                    rtpAudioSession = null
                    resetAudioMode()
                    val reason = startLine.substringAfter("$statusCode").trim().ifBlank { "Call failed ($statusCode)" }
                    _callPhase.value = SipCallPhase.Ended(reason)
                }
            }
        }
    }

    private suspend fun sendRegisterPacket(
        config: SipAccountConfig,
        localIp: String,
        authHeader: String?
    ) {
        val port = getLocalSipPort()
        val branch = "z9hG4bK${UUID.randomUUID().toString().take(10)}"
        val tag = UUID.randomUUID().toString().take(8)
        val callId = "reg-${config.username}@$localIp"
        val cseq = cseqCounter.getAndIncrement()
        val uri = "sip:${config.sipServer}"
        val aor = "sip:${config.username}@${config.sipServer}"

        val packet = buildString {
            append("REGISTER $uri SIP/2.0\r\n")
            append("Via: SIP/2.0/${config.transport} $localIp:$port;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: \"${config.username}\" <$aor>;tag=$tag\r\n")
            append("To: \"${config.username}\" <$aor>\r\n")
            append("Call-ID: $callId\r\n")
            append("CSeq: $cseq REGISTER\r\n")
            append("Contact: <sip:${config.username}@$localIp:$port;transport=${config.transport.lowercase()}>\r\n")
            append("Expires: 300\r\n")
            append("User-Agent: NovaX-SIP/1.0\r\n")
            if (authHeader != null) append("$authHeader\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
        sendSipRaw(config, packet)
    }

    private suspend fun sendInvitePacket(
        config: SipAccountConfig,
        targetUri: String,
        authHeader: String?
    ) {
        val localIp = resolveLocalIpAddress()
        val port = getLocalSipPort()
        val branch = "z9hG4bK${UUID.randomUUID().toString().take(10)}"
        inviteCSeq = cseqCounter.getAndIncrement()

        val sdp = buildString {
            append("v=0\r\n")
            append("o=${config.username} ${System.currentTimeMillis()} 1 IN IP4 $localIp\r\n")
            append("s=NovaX SIP Call\r\n")
            append("c=IN IP4 $localIp\r\n")
            append("t=0 0\r\n")
            append("m=audio $currentLocalRtpPort RTP/AVP 0 8 101\r\n")
            append("a=rtpmap:0 PCMU/8000\r\n")
            append("a=rtpmap:8 PCMA/8000\r\n")
            append("a=rtpmap:101 telephone-event/8000\r\n")
            append("a=fmtp:101 0-15\r\n")
            append("a=sendrecv\r\n")
        }

        val packet = buildString {
            append("INVITE $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/${config.transport} $localIp:$port;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: \"${config.username}\" <sip:${config.username}@${config.sipServer}>;tag=$currentFromTag\r\n")
            append("To: <$targetUri>\r\n")
            append("Call-ID: $currentCallId\r\n")
            append("CSeq: $inviteCSeq INVITE\r\n")
            append("Contact: <sip:${config.username}@$localIp:$port;transport=${config.transport.lowercase()}>\r\n")
            append("Allow: INVITE, ACK, CANCEL, BYE, INFO\r\n")
            append("User-Agent: NovaX-SIP/1.0\r\n")
            if (authHeader != null) append("$authHeader\r\n")
            append("Content-Type: application/sdp\r\n")
            append("Content-Length: ${sdp.toByteArray().size}\r\n\r\n")
            append(sdp)
        }
        sendSipRaw(config, packet)
    }

    private suspend fun sendAckPacket(config: SipAccountConfig, targetUri: String) {
        val localIp = resolveLocalIpAddress()
        val port = getLocalSipPort()
        val branch = "z9hG4bK${UUID.randomUUID().toString().take(10)}"
        val toLine = if (currentToTag.isNotBlank()) "<$targetUri>;tag=$currentToTag" else "<$targetUri>"
        val packet = buildString {
            append("ACK $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/${config.transport} $localIp:$port;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: \"${config.username}\" <sip:${config.username}@${config.sipServer}>;tag=$currentFromTag\r\n")
            append("To: $toLine\r\n")
            append("Call-ID: $currentCallId\r\n")
            append("CSeq: $inviteCSeq ACK\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
        sendSipRaw(config, packet)
    }

    private suspend fun sendCancelPacket(config: SipAccountConfig, targetUri: String) {
        val localIp = resolveLocalIpAddress()
        val port = getLocalSipPort()
        val branch = "z9hG4bK${UUID.randomUUID().toString().take(10)}"
        val packet = buildString {
            append("CANCEL $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/${config.transport} $localIp:$port;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: \"${config.username}\" <sip:${config.username}@${config.sipServer}>;tag=$currentFromTag\r\n")
            append("To: <$targetUri>\r\n")
            append("Call-ID: $currentCallId\r\n")
            append("CSeq: $inviteCSeq CANCEL\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
        sendSipRaw(config, packet)
    }

    private suspend fun sendByePacket(config: SipAccountConfig, targetUri: String) {
        val localIp = resolveLocalIpAddress()
        val port = getLocalSipPort()
        val branch = "z9hG4bK${UUID.randomUUID().toString().take(10)}"
        val cseq = cseqCounter.getAndIncrement()
        val toLine = if (currentToTag.isNotBlank()) "<$targetUri>;tag=$currentToTag" else "<$targetUri>"
        val packet = buildString {
            append("BYE $targetUri SIP/2.0\r\n")
            append("Via: SIP/2.0/${config.transport} $localIp:$port;rport;branch=$branch\r\n")
            append("Max-Forwards: 70\r\n")
            append("From: \"${config.username}\" <sip:${config.username}@${config.sipServer}>;tag=$currentFromTag\r\n")
            append("To: $toLine\r\n")
            append("Call-ID: $currentCallId\r\n")
            append("CSeq: $cseq BYE\r\n")
            append("Content-Length: 0\r\n\r\n")
        }
        sendSipRaw(config, packet)
    }

    private fun sendSipRaw(config: SipAccountConfig, payload: String) {
        runCatching {
            val bytes = payload.toByteArray(Charsets.UTF_8)
            val tcp = tcpSocket
            if (tcp != null && !tcp.isClosed) {
                val out: OutputStream = tcp.getOutputStream()
                out.write(bytes)
                out.flush()
            } else {
                val sock = udpSocket ?: return
                val addr = InetAddress.getByName(config.sipServer)
                sock.send(DatagramPacket(bytes, bytes.size, addr, config.sipPort))
            }
        }
    }

    private fun getLocalSipPort(): Int {
        return udpSocket?.localPort ?: tcpSocket?.localPort ?: 5070
    }

    private fun resetAudioMode() {
        val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        if (am != null) {
            am.isMicrophoneMute = false
            @Suppress("DEPRECATION")
            am.isSpeakerphoneOn = false
            am.mode = AudioManager.MODE_NORMAL
        }
    }

    private fun extractHeader(raw: String, name: String): String? {
        val regex = Regex("^$name:\\s*(.+)$", setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE))
        return regex.find(raw)?.groupValues?.get(1)?.trim()
    }

    private fun buildDigestHeader(
        challenge: String,
        method: String,
        uri: String,
        username: String,
        password: String
    ): String {
        val realm = Regex("realm=\"([^\"]+)\"").find(challenge)?.groupValues?.get(1) ?: ""
        val nonce = Regex("nonce=\"([^\"]+)\"").find(challenge)?.groupValues?.get(1) ?: ""
        val qop = Regex("qop=\"([^\"]+)\"").find(challenge)?.groupValues?.get(1)
        val opaque = Regex("opaque=\"([^\"]+)\"").find(challenge)?.groupValues?.get(1)

        val ha1 = md5("$username:$realm:$password")
        val ha2 = md5("$method:$uri")
        val cnonce = UUID.randomUUID().toString().replace("-", "").take(12)
        val nc = "00000001"

        val response = if (qop?.contains("auth") == true) {
            md5("$ha1:$nonce:$nc:$cnonce:auth:$ha2")
        } else {
            md5("$ha1:$nonce:$ha2")
        }

        return buildString {
            append("Digest username=\"$username\", realm=\"$realm\", nonce=\"$nonce\", uri=\"$uri\", response=\"$response\", algorithm=MD5")
            if (qop?.contains("auth") == true) {
                append(", qop=auth, nc=$nc, cnonce=\"$cnonce\"")
            }
            if (opaque != null) {
                append(", opaque=\"$opaque\"")
            }
        }
    }

    private fun md5(input: String): String {
        val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun resolveLocalIpAddress(): String {
        return runCatching {
            NetworkInterface.getNetworkInterfaces().toList()
                .flatMap { it.inetAddresses.toList() }
                .firstOrNull { !it.isLoopbackAddress && it is Inet4Address }
                ?.hostAddress ?: "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }
}
