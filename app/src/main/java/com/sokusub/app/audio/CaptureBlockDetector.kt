package com.sokusub.app.audio

/**
 * Detects AudioPlaybackCapture blocking by tracking consecutive all-zero PCM chunks
 * while the system media volume is non-zero.
 */
class CaptureBlockDetector(
    private val thresholdMs: Long = 4000L
) {
    private var zeroDurationMs: Long = 0L

    val consecutiveZeroMs: Long
        get() = zeroDurationMs

    fun onChunk(
        isAllZero: Boolean,
        mediaVolume: Int,
        chunkDurationMs: Long = PcmAudioProcessor.CHUNK_MS.toLong()
    ): Boolean {
        if (isAllZero && mediaVolume > 0) {
            zeroDurationMs += chunkDurationMs.coerceAtLeast(0L)
        } else {
            zeroDurationMs = 0L
        }
        return zeroDurationMs >= thresholdMs
    }

    fun reset() {
        zeroDurationMs = 0L
    }
}
