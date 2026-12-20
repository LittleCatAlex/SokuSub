package com.sokusub.app.translation

import com.sokusub.app.data.DefaultGlossary
import com.sokusub.app.data.GlossaryRule
import com.sokusub.app.data.GlossaryStage
import com.sokusub.app.domain.AsrEvent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class DualTrackTranslationPipelineTest {

    private class FakeTranslator(
        private val delayMs: Long = 0L,
        private val mapFn: (String) -> String = { "TR:$it" }
    ) : TextTranslator {
        val calls = mutableListOf<String>()
        val cancelledCount = AtomicInteger(0)

        override suspend fun ensureModelReady(): Result<Unit> = Result.success(Unit)

        override suspend fun translate(text: String): String {
            calls.add(text)
            if (delayMs > 0L) {
                try {
                    delay(delayMs)
                } catch (e: kotlinx.coroutines.CancellationException) {
                    cancelledCount.incrementAndGet()
                    throw e
                }
            }
            return mapFn(text)
        }

        override fun close() = Unit
    }

    @Test
    fun glossaryProcessor_replacesVtuberTermsLongestFirstWithoutCascading() {
        val raw = "初見さん、今日の配信でスパチャとスーパーチャットありがとう！アーカイブも残す、草"
        val out = GlossaryProcessor.apply(raw, DefaultGlossary.rules, GlossaryStage.PRE)

        assertTrue(out.contains("初次見面"))
        assertTrue(out.contains("直播"))
        assertTrue(out.contains("SC"))
        assertTrue(out.contains("存檔"))
        assertTrue(out.contains("笑死"))
        assertFalse(out.contains("スパチャ"))
        assertFalse(out.contains("スーパーチャット"))

        // Verify non-cascading single pass: A->B, B->C should not turn A into C
        val chainRules = listOf(
            GlossaryRule("1", "A", "B", GlossaryStage.PRE, true),
            GlossaryRule("2", "B", "C", GlossaryStage.PRE, true)
        )
        assertEquals("B", GlossaryProcessor.apply("A", chainRules, GlossaryStage.PRE))
    }

    @Test
    fun traditionalChineseConverter_convertsSimplifiedToTaiwanPhrasing() {
        val simplified = "欢迎来到今天的直播间，软件和视频网络质量默认很好，屏幕没有延迟"
        val tw = TraditionalChineseConverter.toTaiwanTraditional(simplified)

        assertTrue("Expected 軟體 in: $tw", tw.contains("軟體"))
        assertTrue("Expected 影片 in: $tw", tw.contains("影片"))
        assertTrue("Expected 網路 in: $tw", tw.contains("網路"))
        assertTrue("Expected 品質 in: $tw", tw.contains("品質"))
        assertTrue("Expected 預設 in: $tw", tw.contains("預設"))
        assertTrue("Expected 螢幕 in: $tw", tw.contains("螢幕"))
        assertTrue("Expected 延遲 in: $tw", tw.contains("延遲"))
    }

    @Test
    fun partialTrack_filtersShortStringsAndThrottlesWithSample() = runTest {
        val translator = FakeTranslator(delayMs = 0L)
        val events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 16)
        val pipeline = DualTrackTranslationPipeline(
            translator = translator,
            configProvider = { TranslationConfig(targetLang = "zh", translatePartial = true, enableS2Twp = false) },
            partialSampleMs = 220L,
            clockMs = { testScheduler.currentTime }
        )

        pipeline.start(backgroundScope, events)
        runCurrent()

        // Single-char partial must be ignored
        events.tryEmit(AsrEvent("あ", isFinal = false, captureTimestampMs = 0L))
        advanceTimeBy(300L)
        runCurrent()
        assertEquals(0, translator.calls.size)

        // Rapid burst within 220ms should sample to the latest text only
        events.tryEmit(AsrEvent("今日", isFinal = false, captureTimestampMs = 300L))
        advanceTimeBy(50L)
        events.tryEmit(AsrEvent("今日は", isFinal = false, captureTimestampMs = 350L))
        advanceTimeBy(50L)
        events.tryEmit(AsrEvent("今日は配信", isFinal = false, captureTimestampMs = 400L))
        advanceTimeBy(220L)
        runCurrent()

        assertEquals(listOf("今日は配信"), translator.calls)
        assertEquals("TR:今日は配信", pipeline.output.value.partialText)

        pipeline.stop()
    }

    @Test
    fun partialTrack_cancelsStaleInFlightTranslationWhenNewPartialArrives() = runTest {
        val translator = FakeTranslator(delayMs = 500L)
        val events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 16)
        val pipeline = DualTrackTranslationPipeline(
            translator = translator,
            configProvider = { TranslationConfig(targetLang = "zh", translatePartial = true, enableS2Twp = false) },
            partialSampleMs = 220L,
            clockMs = { testScheduler.currentTime }
        )

        pipeline.start(backgroundScope, events)
        runCurrent()

        // First partial emitted and sampled -> starts 500ms translation
        events.tryEmit(AsrEvent("古い文字", isFinal = false, captureTimestampMs = 0L))
        advanceTimeBy(230L)
        runCurrent()
        assertEquals(listOf("古い文字"), translator.calls)

        // New partial arrives before 500ms elapses -> cancels stale job on next sample tick
        events.tryEmit(AsrEvent("新しい字幕", isFinal = false, captureTimestampMs = 250L))
        advanceTimeBy(230L)
        runCurrent()
        assertEquals(1, translator.cancelledCount.get())

        // Allow new translation to complete
        advanceTimeBy(600L)
        runCurrent()
        assertEquals("TR:新しい字幕", pipeline.output.value.partialText)

        pipeline.stop()
    }

    @Test
    fun partialTrack_rawModeSkipsTranslator() = runTest {
        val translator = FakeTranslator()
        val events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 16)
        val pipeline = DualTrackTranslationPipeline(
            translator = translator,
            configProvider = { TranslationConfig(translatePartial = false) },
            partialSampleMs = 220L,
            clockMs = { testScheduler.currentTime }
        )

        pipeline.start(backgroundScope, events)
        runCurrent()
        events.tryEmit(AsrEvent("生テキスト", isFinal = false, captureTimestampMs = 0L))
        advanceTimeBy(300L)
        runCurrent()

        assertEquals(0, translator.calls.size)
        assertEquals("生テキスト", pipeline.output.value.partialText)
        assertFalse(pipeline.output.value.isPartialTranslated)
        pipeline.stop()
    }

    @Test
    fun finalTrack_neverDropsAndKeepsLatestTwoLines() = runTest {
        val translator = FakeTranslator(delayMs = 10L)
        val events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 16)
        val pipeline = DualTrackTranslationPipeline(
            translator = translator,
            configProvider = { TranslationConfig(targetLang = "zh", enableS2Twp = false) },
            maxFinalLines = 2,
            clockMs = { testScheduler.currentTime }
        )

        pipeline.start(backgroundScope, events)
        runCurrent()
        events.tryEmit(AsrEvent("一行目", isFinal = true, captureTimestampMs = 0L))
        events.tryEmit(AsrEvent("二行目", isFinal = true, captureTimestampMs = 10L))
        events.tryEmit(AsrEvent("三行目", isFinal = true, captureTimestampMs = 20L))
        advanceTimeBy(100L)
        runCurrent()

        assertEquals(listOf("一行目", "二行目", "三行目"), translator.calls)
        val lines = pipeline.output.value.finalizedLines
        assertEquals(2, lines.size)
        assertEquals("TR:二行目", lines[0].translated)
        assertEquals("TR:三行目", lines[1].translated)
        assertEquals("", pipeline.output.value.partialText)

        pipeline.stop()
    }

    @Test
    fun clauseBoundaryHeuristic_waitsOnJapaneseDanglingParticlesAndFlushesOnCompleteEndings() {
        // Incomplete clauses / dangling particles -> wait
        assertTrue(ClauseBoundaryHeuristic.shouldWaitForContinuation("今日はね、"))
        assertTrue(ClauseBoundaryHeuristic.shouldWaitForContinuation("雨が降っているから"))
        assertTrue(ClauseBoundaryHeuristic.shouldWaitForContinuation("今日は配信は"))
        assertTrue(ClauseBoundaryHeuristic.shouldWaitForContinuation("短い"))
        assertTrue(ClauseBoundaryHeuristic.shouldWaitForContinuation("I went home because"))

        // Complete sentences / terminal punctuation -> flush immediately
        assertFalse(ClauseBoundaryHeuristic.shouldWaitForContinuation("今日は配信しません"))
        assertFalse(ClauseBoundaryHeuristic.shouldWaitForContinuation("ありがとう！"))
        assertFalse(ClauseBoundaryHeuristic.shouldWaitForContinuation("そうです。"))
        assertFalse(ClauseBoundaryHeuristic.shouldWaitForContinuation("また明日ね"))

        // Joining CJK vs English
        assertEquals("今日は配信しません", ClauseBoundaryHeuristic.joinFragments("今日は配信", "しません"))
        assertEquals("I went home because it rained", ClauseBoundaryHeuristic.joinFragments("I went home because", "it rained"))
    }

    @Test
    fun finalTrack_mergesIncompleteJapaneseFragmentsBeforeTranslating() = runTest {
        val translator = FakeTranslator(delayMs = 10L)
        val events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 16)
        val pipeline = DualTrackTranslationPipeline(
            translator = translator,
            configProvider = {
                TranslationConfig(
                    targetLang = "zh",
                    translatePartial = false,
                    enableS2Twp = false,
                    clauseMergeWindowMs = 800L,
                    partialMinChars = 2
                )
            },
            maxFinalLines = 2,
            partialSampleMs = 220L,
            clockMs = { testScheduler.currentTime }
        )

        pipeline.start(backgroundScope, events)
        runCurrent()

        // First fragment is short/incomplete ("今日は配信" = 5 chars)
        events.tryEmit(AsrEvent("今日は配信", isFinal = true, captureTimestampMs = 0L))
        advanceTimeBy(300L)
        runCurrent()
        // Must NOT have translated prematurely!
        assertEquals(0, translator.calls.size)

        // Completing clause arrives within the 800ms grace window
        events.tryEmit(AsrEvent("しないよ！", isFinal = true, captureTimestampMs = 300L))
        advanceTimeBy(50L)
        runCurrent()

        assertEquals(listOf("今日は配信しないよ！"), translator.calls)
        assertEquals("TR:今日は配信しないよ！", pipeline.output.value.finalizedLines.last().translated)

        pipeline.stop()
    }

    @Test
    fun finalTrack_flushesPendingFragmentAfterGraceWindowTimeout() = runTest {
        val translator = FakeTranslator(delayMs = 10L)
        val events = MutableSharedFlow<AsrEvent>(extraBufferCapacity = 16)
        val pipeline = DualTrackTranslationPipeline(
            translator = translator,
            configProvider = {
                TranslationConfig(
                    targetLang = "zh",
                    translatePartial = false,
                    enableS2Twp = false,
                    clauseMergeWindowMs = 800L,
                    partialMinChars = 2
                )
            },
            clockMs = { testScheduler.currentTime }
        )

        pipeline.start(backgroundScope, events)
        runCurrent()

        events.tryEmit(AsrEvent("今日はね、", isFinal = true, captureTimestampMs = 0L))
        advanceTimeBy(400L)
        runCurrent()
        assertEquals(0, translator.calls.size)

        // After 800ms grace window with no continuation -> flush cleanly
        advanceTimeBy(500L)
        runCurrent()
        assertEquals(listOf("今日はね、"), translator.calls)
        assertEquals("TR:今日はね、", pipeline.output.value.finalizedLines.last().translated)

        pipeline.stop()
    }
}
