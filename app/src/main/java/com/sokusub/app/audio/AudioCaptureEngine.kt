package com.sokusub.app.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.os.Process
import android.util.Log
import com.sokusub.app.domain.AudioChunk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

class AudioCaptureEngine(
    private val context: Context,
    private val outputChannel: SendChannel<AudioChunk>,
    private val onBlockStateChanged: (Boolean) -> Unit,
    private val onError: (String) -> Unit
) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val blockDetector = CaptureBlockDetector(thresholdMs = 4000L)
    private val running = AtomicBoolean(false)
    private val seq = AtomicLong(0L)

    @Volatile
    private var audioRecord: AudioRecord? = null
    private var captureJob: Job? = null
    private var lastBlockedState = false

    @SuppressLint("MissingPermission")
    fun startSystemPlayback(scope: CoroutineScope, mediaProjection: MediaProjection): Boolean {
        stop()
        return runCatching {
            val config = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .excludeUid(Process.myUid())
                .build()

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(PcmAudioProcessor.SAMPLE_RATE)
                .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                .build()

            val minBufBytes = AudioRecord.getMinBufferSize(
                PcmAudioProcessor.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(PcmAudioProcessor.CHUNK_SAMPLES * 2)

            val record = AudioRecord.Builder()
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBufBytes * 2)
                .setAudioPlaybackCaptureConfig(config)
                .build()

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                error("系統內錄 AudioRecord 初始化失敗")
            }

            startLoop(scope, record, checkBlocking = true)
            true
        }.getOrElse { e ->
            Log.e(TAG, "Failed to start system playback capture", e)
            onError("啟動系統內錄失敗：${e.message}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun startMicrophone(scope: CoroutineScope): Boolean {
        stop()
        return runCatching {
            val minBufBytes = AudioRecord.getMinBufferSize(
                PcmAudioProcessor.SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(PcmAudioProcessor.CHUNK_SAMPLES * 2)

            val record = createMicRecord(minBufBytes * 2)
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                error("麥克風 AudioRecord 初始化失敗")
            }

            lastBlockedState = false
            onBlockStateChanged(false)
            startLoop(scope, record, checkBlocking = false)
            true
        }.getOrElse { e ->
            Log.e(TAG, "Failed to start microphone capture", e)
            onError("啟動麥克風失敗：${e.message}")
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun createMicRecord(bufferBytes: Int): AudioRecord {
        val voiceRec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            PcmAudioProcessor.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes
        )
        if (voiceRec.state == AudioRecord.STATE_INITIALIZED) return voiceRec
        voiceRec.release()
        return AudioRecord(
            MediaRecorder.AudioSource.MIC,
            PcmAudioProcessor.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufferBytes
        )
    }

    private fun startLoop(scope: CoroutineScope, record: AudioRecord, checkBlocking: Boolean) {
        audioRecord = record
        blockDetector.reset()
        running.set(true)
        record.startRecording()

        captureJob = scope.launch(Dispatchers.IO) {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
            val pcmBuffer = ShortArray(PcmAudioProcessor.CHUNK_SAMPLES)
            while (isActive && running.get()) {
                var filled = 0
                while (filled < pcmBuffer.size && isActive && running.get()) {
                    val read = record.read(pcmBuffer, filled, pcmBuffer.size - filled)
                    if (read > 0) {
                        filled += read
                    } else if (read < 0) {
                        Log.w(TAG, "AudioRecord.read returned $read")
                        break
                    }
                }
                if (filled <= 0) continue

                val timestampMs = System.currentTimeMillis()
                val floats = PcmAudioProcessor.pcm16ToFloatArray(pcmBuffer, filled)
                val rms = PcmAudioProcessor.computeRms(floats)

                if (checkBlocking) {
                    val isZero = PcmAudioProcessor.isAllZeroPcm(pcmBuffer, filled)
                    val mediaVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    val chunkDurationMs = (filled * 1000L) / PcmAudioProcessor.SAMPLE_RATE
                    val blocked = blockDetector.onChunk(isZero, mediaVol, chunkDurationMs)
                    if (blocked != lastBlockedState) {
                        lastBlockedState = blocked
                        onBlockStateChanged(blocked)
                    }
                }

                // Non-blocking DROP_OLDEST send: never stalls audio capture thread
                outputChannel.trySend(
                    AudioChunk(
                        samples = floats,
                        rms = rms,
                        timestampMs = timestampMs,
                        sequence = seq.incrementAndGet()
                    )
                )
            }
        }
    }

    fun stop() {
        running.set(false)
        captureJob?.cancel()
        captureJob = null
        val rec = audioRecord
        audioRecord = null
        if (rec != null) {
            runCatching {
                if (rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    rec.stop()
                }
            }
            runCatching { rec.release() }
        }
        blockDetector.reset()
        if (lastBlockedState) {
            lastBlockedState = false
            onBlockStateChanged(false)
        }
    }

    fun release() = stop()

    companion object {
        private const val TAG = "AudioCaptureEngine"
    }
}
