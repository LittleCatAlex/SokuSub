package com.sokusub.app.audio

import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin

object WavFileReader {

    /**
     * Reads a 16-bit PCM WAV file (or raw 16kHz mono 16-bit LE PCM if no RIFF header),
     * downmixes to mono, and resamples linearly to 16kHz float samples in [-1f, 1f].
     */
    fun readTo16kMonoFloat(input: InputStream, isRawPcmFallback: Boolean = true): FloatArray {
        val bytes = input.readBytes()
        if (bytes.size >= 44 && isAscii(bytes, 0, "RIFF") && isAscii(bytes, 8, "WAVE")) {
            return parseWav(bytes)
        }
        if (isRawPcmFallback) {
            return decodePcm16Le(bytes, 0, bytes.size, channels = 1, srcRate = PcmAudioProcessor.SAMPLE_RATE)
        }
        throw IllegalArgumentException("不支援的音訊格式（請使用 16-bit PCM WAV 或 16kHz PCM）")
    }

    private fun parseWav(bytes: ByteArray): FloatArray {
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var channels = 1
        var sampleRate = PcmAudioProcessor.SAMPLE_RATE
        var bitsPerSample = 16
        var audioFormat = 1
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val chunkId = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val contentStart = offset + 8
            if (chunkId == "fmt " && contentStart + 16 <= bytes.size) {
                audioFormat = buf.getShort(contentStart).toInt() and 0xFFFF
                channels = (buf.getShort(contentStart + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = buf.getInt(contentStart + 4).coerceAtLeast(1)
                bitsPerSample = buf.getShort(contentStart + 14).toInt() and 0xFFFF
            } else if (chunkId == "data") {
                dataOffset = contentStart
                dataSize = chunkSize.coerceAtMost(bytes.size - contentStart).coerceAtLeast(0)
                break
            }
            val padded = if (chunkSize % 2 == 1) chunkSize + 1 else chunkSize
            offset = contentStart + padded
        }

        require(audioFormat == 1 && bitsPerSample == 16) {
            "僅支援 16-bit PCM WAV（目前格式=$audioFormat, 位元=$bitsPerSample）"
        }
        require(dataOffset >= 0 && dataSize > 0) { "WAV 檔案缺少音訊資料區段" }

        return decodePcm16Le(bytes, dataOffset, dataSize, channels, sampleRate)
    }

    private fun decodePcm16Le(
        bytes: ByteArray,
        offset: Int,
        length: Int,
        channels: Int,
        srcRate: Int
    ): FloatArray {
        val bytesPerFrame = channels * 2
        val frames = length / bytesPerFrame
        if (frames <= 0) return FloatArray(0)

        val buf = ByteBuffer.wrap(bytes, offset, frames * bytesPerFrame).order(ByteOrder.LITTLE_ENDIAN)
        val mono = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0f
            for (c in 0 until channels) {
                sum += buf.short.toFloat() / 32768.0f
            }
            mono[i] = (sum / channels).coerceIn(-1.0f, 1.0f)
        }
        return if (srcRate == PcmAudioProcessor.SAMPLE_RATE) {
            mono
        } else {
            resampleLinear(mono, srcRate, PcmAudioProcessor.SAMPLE_RATE)
        }
    }

    private fun resampleLinear(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty() || srcRate == dstRate) return input
        val outLen = ((input.size.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        for (i in 0 until outLen) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, input.lastIndex)
            val next = (idx + 1).coerceAtMost(input.lastIndex)
            val frac = (pos - idx).toFloat()
            out[i] = input[idx] * (1f - frac) + input[next] * frac
        }
        return out
    }

    /**
     * Generates a synthetic 16kHz sine-envelope test waveform for throughput / RTF benchmarking.
     */
    fun generateSyntheticTestPcm(durationSec: Int = 5): FloatArray {
        val total = durationSec.coerceIn(1, 30) * PcmAudioProcessor.SAMPLE_RATE
        val out = FloatArray(total)
        val freq = 440.0
        for (i in 0 until total) {
            val t = i.toDouble() / PcmAudioProcessor.SAMPLE_RATE
            val env = if (((t * 2).toInt() % 2) == 0) 0.4 else 0.05
            out[i] = (sin(2.0 * PI * freq * t) * env).toFloat()
        }
        return out
    }

    private fun isAscii(bytes: ByteArray, offset: Int, text: String): Boolean {
        if (offset + text.length > bytes.size) return false
        for (i in text.indices) {
            if (bytes[offset + i].toInt().toChar() != text[i]) return false
        }
        return true
    }
}
