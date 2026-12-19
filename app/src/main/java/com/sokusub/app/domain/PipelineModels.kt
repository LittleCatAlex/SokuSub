package com.sokusub.app.domain

import com.sokusub.app.data.AsrMode

data class AudioChunk(
    val samples: FloatArray,
    val rms: Float,
    val timestampMs: Long,
    val sequence: Long = 0L
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is AudioChunk) return false
        return timestampMs == other.timestampMs &&
            sequence == other.sequence &&
            rms == other.rms &&
            samples.contentEquals(other.samples)
    }

    override fun hashCode(): Int {
        var result = samples.contentHashCode()
        result = 31 * result + rms.hashCode()
        result = 31 * result + timestampMs.hashCode()
        result = 31 * result + sequence.hashCode()
        return result
    }
}

data class AsrEvent(
    val text: String,
    val isFinal: Boolean,
    val captureTimestampMs: Long,
    val asrDoneTimestampMs: Long = System.currentTimeMillis(),
    val rtf: Float = 0f
)

data class SubtitleLine(
    val id: Long,
    val original: String,
    val translated: String,
    val timestampMs: Long
)

enum class AudioHealthState(val label: String) {
    IDLE("待機"),
    CAPTURING("內錄中"),
    BLOCKED_SUSPECTED("疑封鎖內錄"),
    MICROPHONE_MODE("麥克風"),
    DEBUG_FEEDER("模擬餵音")
}

enum class ThermalLevel(val label: String) {
    NONE("正常"),
    LIGHT("微溫"),
    MODERATE("偏熱"),
    SEVERE("過熱"),
    CRITICAL("危險")
}

data class HudMetrics(
    val rtf: Float = 0f,
    val mlKitMs: Long = 0L,
    val totalLatencyMs: Long = 0L,
    val audioHealth: AudioHealthState = AudioHealthState.IDLE,
    val thermalLevel: ThermalLevel = ThermalLevel.NONE,
    val activeAsrMode: AsrMode = AsrMode.STREAMING_ZIPFORMER,
    val thermalWarning: String? = null
)

data class OverlayUiState(
    val finalizedLines: List<SubtitleLine> = emptyList(),
    val partialText: String = "",
    val isPartialTranslated: Boolean = true,
    val isPaused: Boolean = false,
    val isClickThrough: Boolean = false,
    val showDebugHud: Boolean = true,
    val hud: HudMetrics = HudMetrics(),
    val blockedBannerVisible: Boolean = false,
    val fontSizeSp: Float = 18f,
    val bgAlpha: Float = 0.72f
)

data class TranslationOutputState(
    val finalizedLines: List<SubtitleLine> = emptyList(),
    val partialText: String = "",
    val isPartialTranslated: Boolean = true,
    val lastMlKitMs: Long = 0L,
    val lastTotalLatencyMs: Long = 0L
)
