package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Ultra-low-latency subtle UI click sound synthesized into a tiny in-memory WAV loaded via SoundPool.
 * Respects device silent/vibrate modes and never blocks the Main thread.
 */
class UiSoundPlayer(context: Context? = null) {

    private val appContext = context?.applicationContext
    private val audioManager = appContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var soundPool: SoundPool? = null

    @Volatile
    private var clickSoundId: Int = 0

    @Volatile
    private var loaded: Boolean = false

    init {
        if (appContext != null) {
            scope.launch {
                prepareClickSound(appContext)
            }
        }
    }

    private fun prepareClickSound(context: Context) {
        runCatching {
            val wavFile = File(context.cacheDir, "novax_ui_click_v1.wav")
            if (!wavFile.exists() || wavFile.length() < 100L) {
                writeSoftClickWav(wavFile)
            }
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(3)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (status == 0 && sampleId == clickSoundId) {
                    loaded = true
                }
            }
            clickSoundId = pool.load(wavFile.absolutePath, 1)
            soundPool = pool
        }
    }

    fun playClick() {
        val pool = soundPool ?: return
        if (!loaded || clickSoundId == 0) return
        val ringerMode = audioManager?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        runCatching {
            pool.play(clickSoundId, 0.35f, 0.35f, 1, 0, 1.0f)
        }
    }

    fun release() {
        loaded = false
        runCatching { soundPool?.release() }
        soundPool = null
    }

    private fun writeSoftClickWav(target: File) {
        val sampleRate = 44100
        val durationMs = 18
        val numSamples = (sampleRate * durationMs) / 1000
        val pcmBytes = ByteArray(numSamples * 2)

        for (i in 0 until numSamples) {
            val t = i.toDouble() / sampleRate
            val progress = i.toDouble() / numSamples
            // Smooth pitch drop 1280Hz -> 620Hz with crisp exponential attack/decay envelope
            val freq = 1280.0 - 660.0 * progress
            val attack = (i / 18.0).coerceAtMost(1.0)
            val decay = exp(-progress * 6.5)
            val sample = (sin(2.0 * PI * freq * t) * attack * decay * 14000.0).toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcmBytes[i * 2] = (sample and 0xFF).toByte()
            pcmBytes[i * 2 + 1] = ((sample shr 8) and 0xFF).toByte()
        }

        val totalDataLen = pcmBytes.size + 36
        val header = ByteArray(44)
        // RIFF header
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte()
        header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        writeIntLE(header, 4, totalDataLen)
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte()
        header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        // fmt chunk
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte()
        header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        writeIntLE(header, 16, 16)
        writeShortLE(header, 20, 1) // PCM
        writeShortLE(header, 22, 1) // Mono
        writeIntLE(header, 24, sampleRate)
        writeIntLE(header, 28, sampleRate * 2)
        writeShortLE(header, 32, 2)
        writeShortLE(header, 34, 16)
        // data chunk
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte()
        header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        writeIntLE(header, 40, pcmBytes.size)

        FileOutputStream(target).use { out ->
            out.write(header)
            out.write(pcmBytes)
        }
    }

    private fun writeIntLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
        buf[offset + 2] = ((value shr 16) and 0xFF).toByte()
        buf[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private fun writeShortLE(buf: ByteArray, offset: Int, value: Int) {
        buf[offset] = (value and 0xFF).toByte()
        buf[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }
}

val LocalUiSoundPlayer = staticCompositionLocalOf { UiSoundPlayer(null) }
