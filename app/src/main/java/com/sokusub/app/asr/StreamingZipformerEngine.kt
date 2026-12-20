package com.sokusub.app.asr

import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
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
 * Mode A: Streaming Zipformer recognizer with configurable endpointing preset.
 * Defaults to ACCURATE to avoid cutting Japanese SOV sentences mid-clause.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class StreamingZipformerEngine(
    private val modelDir: File,
    private val numThreads: Int = 2,
    private val preset: SegmentationPreset = SegmentationPreset.ACCURATE
) : AsrEngine {

    override val mode: AsrMode = AsrMode.STREAMING_ZIPFORMER

    private val asrDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val _events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 32)
    override val events: SharedFlow<AsrEvent> = _events.asSharedFlow()

    @Volatile
    private var recognizer: OnlineRecognizer? = null
    private var stream: OnlineStream? = null
    private var lastPartialText: String = ""
    private var utteranceStartMs: Long = 0L

    override fun isReady(): Boolean = recognizer != null && stream != null

    override suspend fun initialize(): Result<Unit> = withContext(asrDispatcher) {
        releaseInternal()
        runCatching {
            val files = ModelFileLocator.findStreamingZipformer(modelDir)
                ?: error("找不到 Streaming Zipformer 模型檔（請先下載或匯入於 ${modelDir.absolutePath}）")

            val modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = files.encoder.absolutePath,
                    decoder = files.decoder.absolutePath,
                    joiner = files.joiner.absolutePath
                ),
                tokens = files.tokens.absolutePath,
                numThreads = numThreads.coerceIn(2, 3),
                debug = false,
                provider = "cpu"
            )

            val endpointConfig = EndpointConfig(
                rule1 = EndpointRule(
                    mustContainNonSilence = false,
                    minTrailingSilence = preset.streamingRule1SilenceSec,
                    minUtteranceLength = 0f
                ),
                rule2 = EndpointRule(
                    mustContainNonSilence = true,
                    minTrailingSilence = preset.streamingRule2SilenceSec,
                    minUtteranceLength = 0f
                ),
                rule3 = EndpointRule(
                    mustContainNonSilence = false,
                    minTrailingSilence = 0f,
                    minUtteranceLength = preset.streamingRule3MaxSec
                )
            )

            val config = OnlineRecognizerConfig(
                featConfig = FeatureConfig(
                    sampleRate = PcmAudioProcessor.SAMPLE_RATE,
                    featureDim = 80
                ),
                modelConfig = modelConfig,
                endpointConfig = endpointConfig,
                enableEndpoint = true,
                decodingMethod = "greedy_search"
            )

            val rec = OnlineRecognizer(assetManager = null, config = config)
            recognizer = rec
            stream = rec.createStream("")
            lastPartialText = ""
            utteranceStartMs = 0L
            Log.i(TAG, "Initialized StreamingZipformer with ${files.encoder.name}, threads=$numThreads, preset=${preset.name}")
            Unit
        }.onFailure { e ->
            Log.e(TAG, "Failed to initialize StreamingZipformer", e)
            releaseInternal()
        }
    }

    override suspend fun acceptWaveform(chunk: AudioChunk): Float = withContext(asrDispatcher) {
        val rec = recognizer ?: return@withContext 0f
        val st = stream ?: return@withContext 0f

        val startNs = SystemClock.elapsedRealtimeNanos()
        st.acceptWaveform(chunk.samples, PcmAudioProcessor.SAMPLE_RATE)
        while (rec.isReady(st)) {
            rec.decode(st)
        }
        val elapsedMs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000f
        val chunkDurationMs = (chunk.samples.size * 1000f) / PcmAudioProcessor.SAMPLE_RATE
        val rtf = if (chunkDurationMs > 0f) elapsedMs / chunkDurationMs else 0f

        val text = rec.getResult(st).text.trim()
        val isEndpoint = rec.isEndpoint(st)

        if (text.isNotEmpty() && utteranceStartMs == 0L) {
            utteranceStartMs = chunk.timestampMs
        }

        if (isEndpoint) {
            if (text.isNotEmpty()) {
                _events.tryEmit(
                    AsrEvent(
                        text = text,
                        isFinal = true,
                        captureTimestampMs = if (utteranceStartMs > 0L) utteranceStartMs else chunk.timestampMs,
                        asrDoneTimestampMs = System.currentTimeMillis(),
                        rtf = rtf
                    )
                )
            }
            rec.reset(st)
            lastPartialText = ""
            utteranceStartMs = 0L
        } else if (text.isNotEmpty() && text != lastPartialText) {
            lastPartialText = text
            _events.tryEmit(
                AsrEvent(
                    text = text,
                    isFinal = false,
                    captureTimestampMs = if (utteranceStartMs > 0L) utteranceStartMs else chunk.timestampMs,
                    asrDoneTimestampMs = System.currentTimeMillis(),
                    rtf = rtf
                )
            )
        }

        rtf
    }

    override suspend fun flush() = withContext(asrDispatcher) {
        val rec = recognizer ?: return@withContext
        val st = stream ?: return@withContext
        st.inputFinished()
        while (rec.isReady(st)) {
            rec.decode(st)
        }
        val text = rec.getResult(st).text.trim()
        if (text.isNotEmpty()) {
            _events.tryEmit(
                AsrEvent(
                    text = text,
                    isFinal = true,
                    captureTimestampMs = if (utteranceStartMs > 0L) utteranceStartMs else System.currentTimeMillis(),
                    asrDoneTimestampMs = System.currentTimeMillis(),
                    rtf = 0f
                )
            )
        }
        rec.reset(st)
        lastPartialText = ""
        utteranceStartMs = 0L
    }

    override fun release() {
        releaseInternal()
    }

    private fun releaseInternal() {
        runCatching { stream?.release() }
        stream = null
        runCatching { recognizer?.release() }
        recognizer = null
        lastPartialText = ""
        utteranceStartMs = 0L
    }

    companion object {
        private const val TAG = "StreamingZipformer"
    }
}
