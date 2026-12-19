package com.sokusub.app.translation

import com.sokusub.app.data.GlossaryRule
import com.sokusub.app.data.GlossaryStage
import com.sokusub.app.domain.AsrEvent
import com.sokusub.app.domain.SubtitleLine
import com.sokusub.app.domain.TranslationOutputState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

data class TranslationConfig(
    val targetLang: String = "zh",
    val translatePartial: Boolean = true,
    val enableS2Twp: Boolean = true,
    val glossaryRules: List<GlossaryRule> = emptyList()
)

/**
 * Dual-track translation pipeline:
 * - Track 1 (Live Partial): filters <2 chars -> sample(220ms) -> distinctUntilChanged -> collectLatest
 *   so stale in-flight partial translations are cancelled immediately when new text arrives.
 * - Track 2 (Final): dedicated non-dropping Channel updating the latest 2 finalized subtitle lines.
 */
@OptIn(FlowPreview::class)
class DualTrackTranslationPipeline(
    private val translator: TextTranslator,
    private val configProvider: () -> TranslationConfig,
    private val maxFinalLines: Int = 2,
    private val partialSampleMs: Long = 220L,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val _output = MutableStateFlow(TranslationOutputState())
    val output: StateFlow<TranslationOutputState> = _output.asStateFlow()

    private val finalChannel = Channel<AsrEvent>(
        capacity = 16,
        onBufferOverflow = BufferOverflow.SUSPEND
    )
    private val lineIdGen = AtomicLong(0L)
    private var collectorJob: Job? = null
    private var partialJob: Job? = null
    private var finalJob: Job? = null

    fun start(scope: CoroutineScope, asrEvents: Flow<AsrEvent>) {
        stop()

        val partialSource = MutableStateFlow<AsrEvent?>(null)

        collectorJob = scope.launch {
            asrEvents.collect { event ->
                val cleanText = event.text.trim()
                if (cleanText.isEmpty()) return@collect
                if (event.isFinal) {
                    finalChannel.send(event.copy(text = cleanText))
                } else {
                    partialSource.value = event.copy(text = cleanText)
                }
            }
        }

        // Live Partial Track
        partialJob = scope.launch {
            partialSource
                .filter { it != null && it.text.length >= 2 }
                .sample(partialSampleMs)
                .distinctUntilChanged { old, new -> old?.text == new?.text }
                .collectLatest { event ->
                    val evt = event ?: return@collectLatest
                    val cfg = configProvider()
                    if (!cfg.translatePartial) {
                        _output.update {
                            it.copy(
                                partialText = evt.text,
                                isPartialTranslated = false,
                                lastTotalLatencyMs = (clockMs() - evt.captureTimestampMs).coerceAtLeast(0L)
                            )
                        }
                        return@collectLatest
                    }

                    val t0 = clockMs()
                    val translated = try {
                        runTranslationWithPostProcess(evt.text, cfg)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        evt.text
                    }
                    val mlMs = (clockMs() - t0).coerceAtLeast(0L)
                    val totalMs = (clockMs() - evt.captureTimestampMs).coerceAtLeast(0L)
                    _output.update {
                        it.copy(
                            partialText = translated,
                            isPartialTranslated = true,
                            lastMlKitMs = mlMs,
                            lastTotalLatencyMs = totalMs
                        )
                    }
                }
        }

        // Final Track (never drops)
        finalJob = scope.launch {
            for (event in finalChannel) {
                val cfg = configProvider()
                val t0 = clockMs()
                val translated = try {
                    runTranslationWithPostProcess(event.text, cfg)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    event.text
                }
                val now = clockMs()
                val mlMs = (now - t0).coerceAtLeast(0L)
                val totalMs = (now - event.captureTimestampMs).coerceAtLeast(0L)

                val line = SubtitleLine(
                    id = lineIdGen.incrementAndGet(),
                    original = event.text,
                    translated = translated,
                    timestampMs = now
                )
                _output.update { prev ->
                    val updatedLines = (prev.finalizedLines + line).takeLast(maxFinalLines)
                    prev.copy(
                        finalizedLines = updatedLines,
                        partialText = "",
                        lastMlKitMs = mlMs,
                        lastTotalLatencyMs = totalMs
                    )
                }
            }
        }
    }

    private suspend fun runTranslationWithPostProcess(rawText: String, cfg: TranslationConfig): String {
        val preProcessed = GlossaryProcessor.apply(rawText, cfg.glossaryRules, GlossaryStage.PRE)
        val rawTranslated = translator.translate(preProcessed)
        val twConverted = if (cfg.targetLang.equals("zh", ignoreCase = true) && cfg.enableS2Twp) {
            TraditionalChineseConverter.toTaiwanTraditional(rawTranslated)
        } else {
            rawTranslated
        }
        return GlossaryProcessor.apply(twConverted, cfg.glossaryRules, GlossaryStage.POST)
    }

    fun clear() {
        _output.value = TranslationOutputState()
    }

    fun stop() {
        collectorJob?.cancel()
        collectorJob = null
        partialJob?.cancel()
        partialJob = null
        finalJob?.cancel()
        finalJob = null
    }
}
