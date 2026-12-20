package com.sokusub.app.asr

import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineTransducerModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import com.sokusub.app.audio.PcmAudioProcessor
import com.sokusub.app.data.AsrMode
import com.sokusub.app.data.SegmentationPreset
import com.sokusub.app.domain.AsrEvent
import com.sokusub.app.domain.AudioChunk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Mode B: Low-heat Silero VAD + Offline ASR (SenseVoice Small INT8 or ReazonSpeech Zipformer).
 * Recommended fallback under thermal throttling or for compact devices.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class VadOfflineAsrEngine(
    private val offlineModelDir: File,
    private val vadModelFile: File,
    private val languageHint: String = "ja",
    private val numThreads: Int = 2,
    private val preset: SegmentationPreset = SegmentationPreset.ACCURATE
) : AsrEngine {

    override val mode: AsrMode = AsrMode.VAD_OFFLINE_SENSEVOICE

    private val asrDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val _events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<AsrEvent> = _events.asSharedFlow()

    @Volatile
    private var vad: Vad? = null

    @Volatile
    private var recognizer: OfflineRecognizer? = null

    // Silero VAD expects 512-sample frames at 16kHz (32ms)
    private val windowBuffer = FloatArray(VAD_WINDOW_SIZE)
    private var windowFill = 0

    override fun isReady(): Boolean = vad != null && recognizer != null

    override suspend fun initialize(): Result<Unit> = withContext(asrDispatcher) {
        releaseInternal()
        runCatching {
            val vadFile = ModelFileLocator.findVadModel(vadModelFile)
                ?: error("找不到 Silero VAD 模型檔（請先下載 silero_vad.onnx）")

            val modelFiles = ModelFileLocator.findOfflineModel(offlineModelDir)
                ?: error("找不到離線辨識模型檔（SenseVoice / ReazonSpeech）於 ${offlineModelDir.absolutePath}")

            val vadConfig = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = vadFile.absolutePath,
                    threshold = 0.5f,
                    minSilenceDuration = preset.vadMinSilenceSec,
                    minSpeechDuration = 0.15f,
                    windowSize = VAD_WINDOW_SIZE,
                    maxSpeechDuration = preset.vadMaxSpeechSec
                ),
                sampleRate = PcmAudioProcessor.SAMPLE_RATE,
                numThreads = 1,
                provider = "cpu",
                debug = false
            )

            val offlineModelConfig = when (modelFiles) {
                is OfflineModelFiles.SenseVoice -> OfflineModelConfig(
                    senseVoice = OfflineSenseVoiceModelConfig(
                        model = modelFiles.model.absolutePath,
                        language = mapSenseVoiceLang(languageHint),
                        useInverseTextNormalization = true
                    ),
                    tokens = modelFiles.tokens.absolutePath,
                    numThreads = numThreads.coerceIn(2, 3),
                    debug = false,
                    provider = "cpu"
                )

                is OfflineModelFiles.Transducer -> OfflineModelConfig(
                    transducer = OfflineTransducerModelConfig(
                        encoder = modelFiles.encoder.absolutePath,
                        decoder = modelFiles.decoder.absolutePath,
                        joiner = modelFiles.joiner.absolutePath
                    ),
                    tokens = modelFiles.tokens.absolutePath,
                    numThreads = numThreads.coerceIn(2, 3),
                    debug = false,
                    provider = "cpu"
                )
            }

            val recConfig = OfflineRecognizerConfig(
                featConfig = FeatureConfig(
                    sampleRate = PcmAudioProcessor.SAMPLE_RATE,
                    featureDim = 80
                ),
                modelConfig = offlineModelConfig,
                decodingMethod = "greedy_search"
            )

            vad = Vad(assetManager = null, config = vadConfig)
            recognizer = OfflineRecognizer(assetManager = null, config = recConfig)
            windowFill = 0
            Log.i(TAG, "Initialized VadOfflineAsrEngine ($modelFiles), threads=$numThreads, preset=${preset.name}")
            Unit
        }.onFailure { e ->
            Log.e(TAG, "Failed to initialize VadOfflineAsrEngine", e)
            releaseInternal()
        }
    }

    override suspend fun acceptWaveform(chunk: AudioChunk): Float = withContext(asrDispatcher) {
        val v = vad ?: return@withContext 0f
        val rec = recognizer ?: return@withContext 0f

        var maxRtf = 0f
        var offset = 0
        while (offset < chunk.samples.size) {
            val remaining = VAD_WINDOW_SIZE - windowFill
            val toCopy = remaining.coerceAtMost(chunk.samples.size - offset)
            System.arraycopy(chunk.samples, offset, windowBuffer, windowFill, toCopy)
            windowFill += toCopy
            offset += toCopy

            if (windowFill == VAD_WINDOW_SIZE) {
                v.acceptWaveform(windowBuffer)
                windowFill = 0
                val segRtf = drainVadSegments(v, rec, chunk.timestampMs)
                if (segRtf > maxRtf) maxRtf = segRtf
            }
        }
        maxRtf
    }

    override suspend fun flush() = withContext(asrDispatcher) {
        val v = vad ?: return@withContext
        val rec = recognizer ?: return@withContext
        if (windowFill > 0) {
            windowBuffer.fill(0f, windowFill, VAD_WINDOW_SIZE)
            v.acceptWaveform(windowBuffer)
            windowFill = 0
        }
        v.flush()
        drainVadSegments(v, rec, System.currentTimeMillis())
        v.reset()
    }

    private fun drainVadSegments(v: Vad, rec: OfflineRecognizer, nowMs: Long): Float {
        var lastRtf = 0f
        while (!v.empty()) {
            val segment = v.front()
            v.pop()
            val samples = segment.samples
            if (samples.size < PcmAudioProcessor.SAMPLE_RATE / 10) continue

            val startNs = SystemClock.elapsedRealtimeNanos()
            val stream = rec.createStream()
            val rawText = try {
                stream.acceptWaveform(samples, PcmAudioProcessor.SAMPLE_RATE)
                rec.decode(stream)
                rec.getResult(stream).text
            } finally {
                stream.release()
            }
            val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000f
            val durationMs = (samples.size * 1000f) / PcmAudioProcessor.SAMPLE_RATE
            val rtf = if (durationMs > 0f) elapsedMs / durationMs else 0f
            lastRtf = rtf

            val cleaned = stripSenseVoiceTags(rawText)
            if (cleaned.isNotEmpty()) {
                val estimatedCaptureMs = (nowMs - durationMs.toLong()).coerceAtLeast(0L)
                _events.tryEmit(
                    AsrEvent(
                        text = cleaned,
                        isFinal = true,
                        captureTimestampMs = estimatedCaptureMs,
                        asrDoneTimestampMs = System.currentTimeMillis(),
                        rtf = rtf
                    )
                )
            }
        }
        return lastRtf
    }

    override fun release() {
        releaseInternal()
    }

    private fun releaseInternal() {
        runCatching { vad?.release() }
        vad = null
        runCatching { recognizer?.release() }
        recognizer = null
        windowFill = 0
    }

    companion object {
        private const val TAG = "VadOfflineAsrEngine"
        private const val VAD_WINDOW_SIZE = 512
        private val TAG_REGEX = Regex("<\\|[^|>]+\\|>")

        fun stripSenseVoiceTags(text: String): String {
            return text.replace(TAG_REGEX, "").trim()
        }

        private fun mapSenseVoiceLang(code: String): String {
            return when (code.lowercase()) {
                "ja", "en", "zh", "ko", "yue" -> code.lowercase()
                else -> "auto"
            }
        }
    }
}
