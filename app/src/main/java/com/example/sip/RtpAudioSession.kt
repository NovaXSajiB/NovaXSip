package com.example.sip

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import kotlin.math.abs

/**
 * Lightweight G.711 PCMU/PCMA RTP audio streamer for VoIP SIP calls.
 * Also supports dual-channel PCM frame callbacks so SIP calls can be recorded cleanly.
 */
class RtpAudioSession(
    private val localPort: Int,
    private val remoteHost: String,
    private val remotePort: Int,
    private val payloadType: Int = 0 // 0 = PCMU, 8 = PCMA
) {
    private var socket: DatagramSocket? = null
    private var sendJob: Job? = null
    private var receiveJob: Job? = null
    private val scope = CoroutineScope(Dispatchers.IO)

    @Volatile
    var isMuted: Boolean = false

    @Volatile
    private var pcmFrameListener: ((ShortArray) -> Unit)? = null

    private var latestRemoteSamples = ShortArray(160)
    private val mixLock = Any()

    fun setPcmRecordingListener(listener: ((ShortArray) -> Unit)?) {
        pcmFrameListener = listener
    }

    @SuppressLint("MissingPermission")
    fun start(hasMicPermission: Boolean) {
        stop()
        val rtpSocket = runCatching { DatagramSocket(localPort) }.getOrElse {
            DatagramSocket()
        }.apply {
            soTimeout = 500
        }
        socket = rtpSocket

        val remoteAddr = runCatching { InetAddress.getByName(remoteHost) }.getOrNull() ?: return

        // Outgoing RTP audio thread (8kHz, 20ms = 160 samples)
        if (hasMicPermission) {
            sendJob = scope.launch {
                val sampleRate = 8000
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(1600)

                val recorder = runCatching {
                    AudioRecord(
                        MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                        sampleRate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBuf
                    )
                }.getOrNull()

                if (recorder?.state != AudioRecord.STATE_INITIALIZED) {
                    recorder?.release()
                    return@launch
                }

                val pcmBuf = ShortArray(160)
                val rtpPacket = ByteArray(12 + 160)
                rtpPacket[0] = 0x80.toByte() // V=2
                rtpPacket[1] = (payloadType and 0x7F).toByte()
                val ssrc = (System.nanoTime() and 0xFFFFFFFFL).toInt()
                rtpPacket[8] = ((ssrc ushr 24) and 0xFF).toByte()
                rtpPacket[9] = ((ssrc ushr 16) and 0xFF).toByte()
                rtpPacket[10] = ((ssrc ushr 8) and 0xFF).toByte()
                rtpPacket[11] = (ssrc and 0xFF).toByte()

                var seq = 1
                var timestamp = 0

                runCatching {
                    recorder.startRecording()
                    while (isActive) {
                        val read = recorder.read(pcmBuf, 0, 160)
                        if (read > 0) {
                            if (isMuted) {
                                pcmBuf.fill(0)
                            }
                            for (i in 0 until read) {
                                val encoded = if (payloadType == 8) {
                                    linearToAlaw(pcmBuf[i])
                                } else {
                                    linearToUlaw(pcmBuf[i])
                                }
                                rtpPacket[12 + i] = encoded
                            }
                            rtpPacket[2] = ((seq ushr 8) and 0xFF).toByte()
                            rtpPacket[3] = (seq and 0xFF).toByte()
                            rtpPacket[4] = ((timestamp ushr 24) and 0xFF).toByte()
                            rtpPacket[5] = ((timestamp ushr 16) and 0xFF).toByte()
                            rtpPacket[6] = ((timestamp ushr 8) and 0xFF).toByte()
                            rtpPacket[7] = (timestamp and 0xFF).toByte()

                            val packet = DatagramPacket(rtpPacket, 12 + read, remoteAddr, remotePort)
                            runCatching { rtpSocket.send(packet) }

                            pcmFrameListener?.let { listener ->
                                val mixed = ShortArray(read)
                                synchronized(mixLock) {
                                    for (i in 0 until read) {
                                        val remoteSample = if (i < latestRemoteSamples.size) latestRemoteSamples[i].toInt() else 0
                                        val sum = pcmBuf[i].toInt() + remoteSample
                                        mixed[i] = sum.coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                                    }
                                }
                                listener(mixed)
                            }

                            seq++
                            timestamp += read
                        }
                    }
                }
                runCatching { recorder.stop() }
                runCatching { recorder.release() }
            }
        }

        // Incoming RTP audio thread
        receiveJob = scope.launch {
            val sampleRate = 8000
            val minTrackBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(1600)

            val track = runCatching {
                AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minTrackBuf)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
            }.getOrNull()

            if (track?.state != AudioTrack.STATE_INITIALIZED) {
                track?.release()
                return@launch
            }

            val recvBuf = ByteArray(1500)
            val packet = DatagramPacket(recvBuf, recvBuf.size)
            runCatching {
                track.play()
                while (isActive) {
                    val got = runCatching {
                        rtpSocket.receive(packet)
                        true
                    }.getOrDefault(false)
                    if (!got) continue
                    val len = packet.length
                    if (len <= 12) continue
                    val pt = recvBuf[1].toInt() and 0x7F
                    val payloadLen = len - 12
                    val pcmOut = ShortArray(payloadLen)
                    for (i in 0 until payloadLen) {
                        val b = recvBuf[12 + i]
                        pcmOut[i] = if (pt == 8) alawToLinear(b) else ulawToLinear(b)
                    }
                    synchronized(mixLock) {
                        latestRemoteSamples = pcmOut
                    }
                    track.write(pcmOut, 0, payloadLen)
                }
            }
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    fun sendDtmfEvent(digit: Char) {
        val code = when (digit) {
            in '0'..'9' -> digit - '0'
            '*' -> 10
            '#' -> 11
            else -> return
        }
        val rtpSocket = socket ?: return
        val remoteAddr = runCatching { InetAddress.getByName(remoteHost) }.getOrNull() ?: return
        scope.launch {
            val pkt = ByteArray(16)
            pkt[0] = 0x80.toByte()
            pkt[1] = (0x80 or 101).toByte() // Marker + PT 101
            pkt[12] = code.toByte()
            pkt[13] = 10 // Volume
            pkt[14] = 0x03
            pkt[15] = 0x20.toByte()
            repeat(3) {
                runCatching { rtpSocket.send(DatagramPacket(pkt, pkt.size, remoteAddr, remotePort)) }
            }
        }
    }

    fun stop() {
        sendJob?.cancel()
        receiveJob?.cancel()
        sendJob = null
        receiveJob = null
        pcmFrameListener = null
        runCatching { socket?.close() }
        socket = null
    }

    companion object {
        private const val BIAS = 0x84
        private const val CLIP = 32635

        fun linearToUlaw(sample: Short): Byte {
            var s = sample.toInt()
            val sign = if (s < 0) {
                s = -s
                0x80
            } else {
                0x00
            }
            if (s > CLIP) s = CLIP
            s += BIAS
            var exponent = 7
            var mask = 0x4000
            while (exponent > 0 && (s and mask) == 0) {
                exponent--
                mask = mask ushr 1
            }
            val mantissa = (s shr (exponent + 3)) and 0x0F
            val ulaw = (sign or (exponent shl 4) or mantissa) xor 0xFF
            return ulaw.toByte()
        }

        fun ulawToLinear(ulawByte: Byte): Short {
            val u = ulawByte.toInt() xor 0xFF
            val sign = u and 0x80
            val exponent = (u ushr 4) and 0x07
            val mantissa = u and 0x0F
            var sample = ((mantissa shl 3) + BIAS) shl exponent
            sample -= BIAS
            return (if (sign != 0) -sample else sample).toShort()
        }

        fun linearToAlaw(sample: Short): Byte {
            var s = sample.toInt()
            val sign = if (s >= 0) 0x80 else {
                s = abs(s)
                0x00
            }
            if (s > 32767) s = 32767
            val alaw = if (s >= 256) {
                var exp = 7
                var mask = 0x4000
                while (exp > 1 && (s and mask) == 0) {
                    exp--
                    mask = mask ushr 1
                }
                val mant = (s shr (exp + 3)) and 0x0F
                sign or (exp shl 4) or mant
            } else {
                sign or (s shr 4)
            }
            return (alaw xor 0x55).toByte()
        }

        fun alawToLinear(alawByte: Byte): Short {
            var a = alawByte.toInt() xor 0x55
            val sign = a and 0x80
            a = a and 0x7F
            val t = ((a and 0x0F) shl 4) + 8
            val seg = (a and 0x70) ushr 4
            val sample = when (seg) {
                0 -> t
                1 -> t + 0x100
                else -> (t + 0x100) shl (seg - 1)
            }
            return (if (sign != 0) sample else -sample).toShort()
        }
    }
}
