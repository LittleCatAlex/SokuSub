package com.sokusub.app.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class PcmAudioProcessorTest {

    @Test
    fun pcm16ToFloatArray_normalizesEndpointsCorrectly() {
        val input = shortArrayOf(Short.MIN_VALUE, -16384, 0, 16384, Short.MAX_VALUE)
        val out = PcmAudioProcessor.pcm16ToFloatArray(input)

        assertEquals(5, out.size)
        assertEquals(-1.0f, out[0], 0.0001f)
        assertEquals(-0.5f, out[1], 0.0001f)
        assertEquals(0.0f, out[2], 0.0001f)
        assertEquals(0.5f, out[3], 0.0001f)
        assertEquals(32767f / 32768f, out[4], 0.0001f)
    }

    @Test
    fun computeRms_matchesFullScaleSineWave() {
        val sampleCount = 1600
        val sine = FloatArray(sampleCount) { i ->
            sin(2.0 * PI * 440.0 * i / 16000.0).toFloat()
        }
        val rms = PcmAudioProcessor.computeRms(sine)
        assertEquals(0.7071f, rms, 0.01f)
    }

    @Test
    fun isAllZeroPcm_detectsSilenceAndNonZeroSamples() {
        val zeros = ShortArray(1600)
        assertTrue(PcmAudioProcessor.isAllZeroPcm(zeros))

        zeros[799] = 1
        assertFalse(PcmAudioProcessor.isAllZeroPcm(zeros))
    }

    @Test
    fun captureBlockDetector_triggersAtExact4SecondsAndResets() {
        val detector = CaptureBlockDetector(thresholdMs = 4000L)

        // 39 chunks (3.9s) of zero PCM with non-zero media volume -> not yet triggered
        repeat(39) {
            assertFalse(detector.onChunk(isAllZero = true, mediaVolume = 8, chunkDurationMs = 100L))
        }
        assertEquals(3900L, detector.consecutiveZeroMs)

        // 40th chunk (4.0s) -> triggers suspected capture blocking
        assertTrue(detector.onChunk(isAllZero = true, mediaVolume = 8, chunkDurationMs = 100L))
        assertEquals(4000L, detector.consecutiveZeroMs)

        // Any non-zero audio resets immediately
        assertFalse(detector.onChunk(isAllZero = false, mediaVolume = 8, chunkDurationMs = 100L))
        assertEquals(0L, detector.consecutiveZeroMs)

        // Zero media volume never triggers false positive even after 5 seconds
        repeat(50) {
            assertFalse(detector.onChunk(isAllZero = true, mediaVolume = 0, chunkDurationMs = 100L))
        }
        assertEquals(0L, detector.consecutiveZeroMs)
    }
}
