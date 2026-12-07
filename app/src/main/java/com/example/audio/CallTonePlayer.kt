package com.example.audio

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val TAG = "CallTonePlayer"

/**
 * Plays standard telephone ringback tones exclusively during outgoing ringing
 * and plays a crisp disconnect beep when a call ends.
 */
class CallTonePlayer {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var ringbackJob: Job? = null
    private var toneGenerator: ToneGenerator? = null

    @Synchronized
    private fun getOrCreateToneGenerator(): ToneGenerator? {
        if (toneGenerator != null) return toneGenerator
        toneGenerator = runCatching {
            ToneGenerator(AudioManager.STREAM_VOICE_CALL, 72)
        }.getOrElse {
            runCatching { ToneGenerator(AudioManager.STREAM_MUSIC, 65) }.getOrNull()
        }
        return toneGenerator
    }

    fun startRingback() {
        if (ringbackJob?.isActive == true) return
        ringbackJob = scope.launch {
            while (isActive) {
                runCatching {
                    val tg = getOrCreateToneGenerator()
                    tg?.startTone(ToneGenerator.TONE_SUP_RINGTONE, 1750)
                }.onFailure { err ->
                    Log.w(TAG, "Ringback tone error", err)
                }
                delay(3600L)
            }
        }
    }

    fun stopRingback() {
        ringbackJob?.cancel()
        ringbackJob = null
        runCatching { toneGenerator?.stopTone() }
    }

    fun playEndCallBeep() {
        stopRingback()
        scope.launch {
            runCatching {
                val tg = getOrCreateToneGenerator()
                tg?.startTone(ToneGenerator.TONE_PROP_BEEP2, 220)
                delay(240L)
                tg?.stopTone()
            }.onFailure { err ->
                Log.w(TAG, "End call beep error", err)
            }
        }
    }

    fun release() {
        stopRingback()
        runCatching { toneGenerator?.release() }
        toneGenerator = null
    }
}
