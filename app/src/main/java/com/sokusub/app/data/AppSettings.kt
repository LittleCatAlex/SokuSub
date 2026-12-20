package com.sokusub.app.data

enum class AsrMode(val label: String, val shortLabel: String) {
    STREAMING_ZIPFORMER("模式 A：極速串流 Zipformer", "串流極速"),
    VAD_OFFLINE_SENSEVOICE("模式 B：低發熱 VAD + 離線辨識", "VAD+離線")
}

enum class AudioSourceMode(val label: String, val shortLabel: String) {
    SYSTEM_PLAYBACK("系統內錄（MediaProjection）", "內錄"),
    MICROPHONE("麥克風收音備案", "麥克風")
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
    val translatePartial: Boolean = true,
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
