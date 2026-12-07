package com.example.audio

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import com.example.data.local.CallRecordingDao
import com.example.data.local.CallRecordingEntity
import com.example.data.model.CallMode
import com.example.sip.RtpAudioSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class RecordingState(
    val isRecording: Boolean = false,
    val elapsedSeconds: Int = 0,
    val activeFileName: String? = null,
    val errorMessage: String? = null
)

class CallRecorderManager(
    private val context: Context,
    private val recordingDao: CallRecordingDao
) {
    private val scope = CoroutineScope(Dispatchers.IO)
    private val _state = MutableStateFlow(RecordingState())
    val state: StateFlow<RecordingState> = _state.asStateFlow()

    private var mediaRecorder: MediaRecorder? = null
    private var wavOutStream: FileOutputStream? = null
    private var wavDataBytes: Int = 0
    private var attachedRtpSession: RtpAudioSession? = null
    private var activeFile: File? = null
    private var activePhoneNumber: String = ""
    private var activeContactName: String? = null
    private var activeCallMode: CallMode = CallMode.SIP
    private var startedAtMillis: Long = 0L
    private var timerJob: Job? = null

    fun getRecordingsDirectory(): File {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_RECORDINGS)
            ?: File(context.filesDir, "recordings")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun startRecording(
        phoneNumber: String,
        contactName: String?,
        callMode: CallMode,
        rtpSession: RtpAudioSession?
    ): Boolean {
        if (_state.value.isRecording) return true

        val safeNum = phoneNumber.replace(Regex("[^A-Za-z0-9+]"), "_").ifBlank { "unknown" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val dir = getRecordingsDirectory()

        activePhoneNumber = phoneNumber
        activeContactName = contactName
        activeCallMode = callMode
        startedAtMillis = System.currentTimeMillis()

        if (callMode == CallMode.SIP && rtpSession != null) {
            val wavFile = File(dir, "NovaXSIP_SIP_${safeNum}_$stamp.wav")
            val started = runCatching {
                val fos = FileOutputStream(wavFile)
                fos.write(ByteArray(44)) // Placeholder WAV header
                wavOutStream = fos
                wavDataBytes = 0
                activeFile = wavFile
                attachedRtpSession = rtpSession
                rtpSession.setPcmRecordingListener { samples ->
                    writePcmSamplesToWav(samples)
                }
                true
            }.getOrElse {
                runCatching { wavOutStream?.close() }
                wavOutStream = null
                false
            }
            if (started) {
                startTimer(wavFile.name)
                return true
            }
        }

        // MediaRecorder path for Regular carrier calls or fallback
        val m4aFile = File(dir, "NovaXSIP_${callMode.name}_${safeNum}_$stamp.m4a")
        val recorder = createMediaRecorder()
        val started = runCatching {
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96000)
                setAudioSamplingRate(44100)
                setOutputFile(m4aFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            activeFile = m4aFile
            true
        }.getOrElse { err ->
            runCatching { recorder.release() }
            _state.value = RecordingState(
                isRecording = false,
                errorMessage = "Mic unavailable: ${err.localizedMessage ?: "Permission or hardware busy"}"
            )
            false
        }

        if (started) {
            startTimer(m4aFile.name)
        }
        return started
    }

    fun stopRecording(): Long? {
        if (!_state.value.isRecording) return null
        timerJob?.cancel()
        timerJob = null

        val duration = ((System.currentTimeMillis() - startedAtMillis) / 1000L).toInt().coerceAtLeast(1)

        attachedRtpSession?.setPcmRecordingListener(null)
        attachedRtpSession = null

        wavOutStream?.let { fos ->
            runCatching {
                fos.flush()
                fos.close()
                activeFile?.let { finalizeWavHeader(it, wavDataBytes, 8000) }
            }
            wavOutStream = null
        }

        mediaRecorder?.let { mr ->
            runCatching { mr.stop() }
            runCatching { mr.release() }
            mediaRecorder = null
        }

        val savedFile = activeFile
        activeFile = null
        _state.value = RecordingState(isRecording = false, elapsedSeconds = 0)

        if (savedFile != null && savedFile.exists() && savedFile.length() > 44) {
            val entity = CallRecordingEntity(
                phoneNumber = activePhoneNumber,
                contactName = activeContactName,
                callMode = activeCallMode.name,
                filePath = savedFile.absolutePath,
                fileName = savedFile.name,
                durationSeconds = duration,
                fileSizeBytes = savedFile.length(),
                createdAtMillis = System.currentTimeMillis()
            )
            scope.launch {
                recordingDao.insertRecording(entity)
            }
        }
        return null
    }

    fun clearError() {
        _state.value = _state.value.copy(errorMessage = null)
    }

    private fun startTimer(fileName: String) {
        _state.value = RecordingState(
            isRecording = true,
            elapsedSeconds = 0,
            activeFileName = fileName,
            errorMessage = null
        )
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive && _state.value.isRecording) {
                delay(1000L)
                _state.value = _state.value.copy(elapsedSeconds = _state.value.elapsedSeconds + 1)
            }
        }
    }

    @Synchronized
    private fun writePcmSamplesToWav(samples: ShortArray) {
        val fos = wavOutStream ?: return
        val bytes = ByteArray(samples.size * 2)
        for (i in samples.indices) {
            val s = samples[i].toInt()
            bytes[i * 2] = (s and 0xFF).toByte()
            bytes[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
        }
        runCatching {
            fos.write(bytes)
            wavDataBytes += bytes.size
        }
    }

    private fun finalizeWavHeader(file: File, totalAudioLen: Int, sampleRate: Int) {
        val totalDataLen = totalAudioLen + 36
        val byteRate = sampleRate * 2
        val header = ByteArray(44)
        header[0] = 'R'.code.toByte(); header[1] = 'I'.code.toByte(); header[2] = 'F'.code.toByte(); header[3] = 'F'.code.toByte()
        header[4] = (totalDataLen and 0xff).toByte()
        header[5] = ((totalDataLen shr 8) and 0xff).toByte()
        header[6] = ((totalDataLen shr 16) and 0xff).toByte()
        header[7] = ((totalDataLen shr 24) and 0xff).toByte()
        header[8] = 'W'.code.toByte(); header[9] = 'A'.code.toByte(); header[10] = 'V'.code.toByte(); header[11] = 'E'.code.toByte()
        header[12] = 'f'.code.toByte(); header[13] = 'm'.code.toByte(); header[14] = 't'.code.toByte(); header[15] = ' '.code.toByte()
        header[16] = 16; header[17] = 0; header[18] = 0; header[19] = 0
        header[20] = 1; header[21] = 0 // PCM
        header[22] = 1; header[23] = 0 // Mono
        header[24] = (sampleRate and 0xff).toByte()
        header[25] = ((sampleRate shr 8) and 0xff).toByte()
        header[26] = ((sampleRate shr 16) and 0xff).toByte()
        header[27] = ((sampleRate shr 24) and 0xff).toByte()
        header[28] = (byteRate and 0xff).toByte()
        header[29] = ((byteRate shr 8) and 0xff).toByte()
        header[30] = ((byteRate shr 16) and 0xff).toByte()
        header[31] = ((byteRate shr 24) and 0xff).toByte()
        header[32] = 2; header[33] = 0
        header[34] = 16; header[35] = 0
        header[36] = 'd'.code.toByte(); header[37] = 'a'.code.toByte(); header[38] = 't'.code.toByte(); header[39] = 'a'.code.toByte()
        header[40] = (totalAudioLen and 0xff).toByte()
        header[41] = ((totalAudioLen shr 8) and 0xff).toByte()
        header[42] = ((totalAudioLen shr 16) and 0xff).toByte()
        header[43] = ((totalAudioLen shr 24) and 0xff).toByte()
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header)
        }
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            MediaRecorder()
        }
    }
}
