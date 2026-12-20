package com.sokusub.app.data

enum class AsrMode(val label: String, val shortLabel: String) {
    STREAMING_ZIPFORMER("模式 A：極速串流 Zipformer", "串流極速"),
    VAD_OFFLINE_SENSEVOICE("模式 B：低發熱 VAD + 離線辨識", "VAD+離線")
}

enum class AudioSourceMode(val label: String, val shortLabel: String) {
    SYSTEM_PLAYBACK("系統內錄（MediaProjection）", "內錄"),
    MICROPHONE("麥克風收音備案", "麥克風")
}

enum class SegmentationPreset(
    val label: String,
    val shortLabel: String,
    val description: String,
    val streamingRule1SilenceSec: Float,
    val streamingRule2SilenceSec: Float,
    val streamingRule3MaxSec: Float,
    val vadMinSilenceSec: Float,
    val vadMaxSpeechSec: Float,
    val clauseMergeWindowMs: Long,
    val partialMinChars: Int,
    val partialSampleMs: Long
) {
    ACCURATE(
        label = "語意準確（推薦日文）",
        shortLabel = "語意準確",
        description = "等句子講完再譯（停頓 0.75s + 助詞續接等待），大幅減少斷句錯譯",
        streamingRule1SilenceSec = 2.4f,
        streamingRule2SilenceSec = 0.75f,
        streamingRule3MaxSec = 8.0f,
        vadMinSilenceSec = 0.65f,
        vadMaxSpeechSec = 7.0f,
        clauseMergeWindowMs = 800L,
        partialMinChars = 6,
        partialSampleMs = 450L
    ),
    BALANCED(
        label = "平衡模式",
        shortLabel = "平衡",
        description = "兼顧延遲與完整度（停頓 0.55s + 輕量續接）",
        streamingRule1SilenceSec = 2.0f,
        streamingRule2SilenceSec = 0.55f,
        streamingRule3MaxSec = 6.5f,
        vadMinSilenceSec = 0.45f,
        vadMaxSpeechSec = 5.0f,
        clauseMergeWindowMs = 550L,
        partialMinChars = 5,
        partialSampleMs = 350L
    ),
    FAST(
        label = "極速低延遲",
        shortLabel = "極速",
        description = "最激進斷句（停頓 0.35s），追求極致即時但較易半句直譯",
        streamingRule1SilenceSec = 1.8f,
        streamingRule2SilenceSec = 0.35f,
        streamingRule3MaxSec = 4.5f,
        vadMinSilenceSec = 0.25f,
        vadMaxSpeechSec = 3.0f,
        clauseMergeWindowMs = 0L,
        partialMinChars = 2,
        partialSampleMs = 220L
    )
}

data class LanguageOption(
    val code: String,
    val displayName: String
)

object SupportedLanguages {
    val sourceOptions = listOf(
        LanguageOption("ja", "日本語"),
        LanguageOption("en", "English"),
        LanguageOption("ko", "한국어"),
        LanguageOption("zh", "中文")
    )

    val targetOptions = listOf(
        LanguageOption("zh", "繁體中文（台灣）"),
        LanguageOption("en", "English"),
        LanguageOption("ja", "日本語")
    )
}

data class AppSettings(
    val asrMode: AsrMode = AsrMode.STREAMING_ZIPFORMER,
    val audioSourceMode: AudioSourceMode = AudioSourceMode.SYSTEM_PLAYBACK,
    val asrThreads: Int = 2,
    val sourceLang: String = "ja",
    val targetLang: String = "zh",
    val segmentationPreset: SegmentationPreset = SegmentationPreset.ACCURATE,
    val translatePartial: Boolean = false,
    val enableS2Twp: Boolean = true,
    val autoThermalFallback: Boolean = true,
    val showDebugHud: Boolean = true,
    val overlayFontSizeSp: Float = 18f,
    val overlayBgAlpha: Float = 0.72f,
    val overlayClickThrough: Boolean = false,
    val overlayX: Int = 0,
    val overlayY: Int = 180,
    val streamingModelDir: String = "",
    val offlineModelDir: String = "",
    val vadModelPath: String = "",
    val autoCheckUpdate: Boolean = true,
    val githubToken: String = ""
)
