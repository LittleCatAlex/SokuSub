package com.sokusub.app.model

import java.io.File

enum class ModelKind {
    STREAMING_ZIPFORMER,
    SILERO_VAD,
    OFFLINE_SENSEVOICE,
    OFFLINE_TRANSDUCER
}

data class ModelSpec(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val kind: ModelKind,
    val url: String,
    val archiveFileName: String,
    val expectedSizeBytes: Long,
    val isArchive: Boolean,
    val recommendedFor: String
)

object ModelCatalog {
    const val STREAMING_ZIPFORMER_ID = "streaming_zipformer_multi"
    const val SILERO_VAD_ID = "silero_vad"
    const val SENSEVOICE_SMALL_ID = "sensevoice_small_int8"
    const val REAZONSPEECH_JA_EN_ID = "reazonspeech_ja_en"

    const val TEST_WAV_URL = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/test_silero_vad.wav"

    val entries: List<ModelSpec> = listOf(
        ModelSpec(
            id = STREAMING_ZIPFORMER_ID,
            displayName = "Streaming Zipformer 多語系 (INT8)",
            subtitle = "模式 A 預設極速串流（支援日/中/英/泰/越/俄/印尼/阿）",
            kind = ModelKind.STREAMING_ZIPFORMER,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-ar_en_id_ja_ru_th_vi_zh-2025-02-10.tar.bz2",
            archiveFileName = "sherpa-onnx-streaming-zipformer-ar_en_id_ja_ru_th_vi_zh-2025-02-10.tar.bz2",
            expectedSizeBytes = 259_067_783L,
            isArchive = true,
            recommendedFor = "ROG Phone 6 / 預設低延遲"
        ),
        ModelSpec(
            id = SILERO_VAD_ID,
            displayName = "Silero VAD 語音活動偵測",
            subtitle = "模式 B 必要組件（僅 644 KB，自動切句）",
            kind = ModelKind.SILERO_VAD,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
            archiveFileName = "silero_vad.onnx",
            expectedSizeBytes = 643_854L,
            isArchive = false,
            recommendedFor = "模式 B 必裝"
        ),
        ModelSpec(
            id = SENSEVOICE_SMALL_ID,
            displayName = "SenseVoice Small (INT8)",
            subtitle = "模式 B 預設低發熱離線辨識（支援中/日/英/韓/粵）",
            kind = ModelKind.OFFLINE_SENSEVOICE,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09.tar.bz2",
            archiveFileName = "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09.tar.bz2",
            expectedSizeBytes = 165_783_878L,
            isArchive = true,
            recommendedFor = "Zenfone 8 降頻／低發熱"
        ),
        ModelSpec(
            id = REAZONSPEECH_JA_EN_ID,
            displayName = "ReazonSpeech 日英 Zipformer（選裝）",
            subtitle = "模式 B 日文加強離線辨識（體積較大）",
            kind = ModelKind.OFFLINE_TRANSDUCER,
            url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-zipformer-ja-en-reazonspeech-2025-01-17.tar.bz2",
            archiveFileName = "sherpa-onnx-zipformer-ja-en-reazonspeech-2025-01-17.tar.bz2",
            expectedSizeBytes = 437_969_761L,
            isArchive = true,
            recommendedFor = "高準確度日文備案"
        )
    )

    fun byId(id: String): ModelSpec = entries.first { it.id == id }

    fun modelRootDir(filesDir: File, spec: ModelSpec): File {
        return File(File(filesDir, "models"), spec.id)
    }
}
