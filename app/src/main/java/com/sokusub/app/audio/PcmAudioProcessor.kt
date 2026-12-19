package com.sokusub.app.audio

import kotlin.math.sqrt

object PcmAudioProcessor {
    const val SAMPLE_RATE = 16000
    const val CHUNK_MS = 100
    const val CHUNK_SAMPLES = SAMPLE_RATE * CHUNK_MS / 1000 // 1600

    /**
     * Converts signed 16-bit PCM samples to normalized FloatArray in [-1.0f, 1.0f].
     */
    fun pcm16ToFloatArray(pcm: ShortArray, count: Int = pcm.size): FloatArray {
        val len = count.coerceIn(0, pcm.size)
        val out = FloatArray(len)
        for (i in 0 until len) {
            out[i] = (pcm[i].toFloat() / 32768.0f).coerceIn(-1.0f, 1.0f)
        }
        return out
    }

    /**
     * Computes Root Mean Square (RMS) energy of normalized float samples.
     */
    fun computeRms(samples: FloatArray, count: Int = samples.size): Float {
        val len = count.coerceIn(0, samples.size)
        if (len == 0) return 0f
        var sumSq = 0.0
        for (i in 0 until len) {
            val s = samples[i].toDouble()
            sumSq += s * s
        }
        return sqrt(sumSq / len).toFloat()
    }

    /**
     * Returns true if every sample in the PCM buffer is exactly zero.
     */
    fun isAllZeroPcm(pcm: ShortArray, count: Int = pcm.size): Boolean {
        val len = count.coerceIn(0, pcm.size)
        for (i in 0 until len) {
            if (pcm[i] != 0.toShort()) return false
        }
        return true
    }
}
