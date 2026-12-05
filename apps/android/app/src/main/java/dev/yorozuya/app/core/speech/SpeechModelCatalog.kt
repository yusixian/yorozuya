package dev.yorozuya.app.core.speech

enum class SpeechModelKind {
    /** 语音活动检测（VAD），供非流式 ASR 分句使用 */
    VAD,
    /** SenseVoice 多语种离线听写（配合 VAD 实现准实时断句识别） */
    ASR_SENSE_VOICE,
    /** Moonshine 轻量日语听写（配合 VAD） */
    ASR_MOONSHINE,
    /** Zipformer 真流式逐词识别 */
    ASR_STREAMING_ZIPFORMER,
}

enum class ArchiveFormat {
    SINGLE_FILE,
    TAR_BZ2,
}

data class SpeechModelSpec(
    val id: String,
    val title: String,
    val badge: String,
    val summary: String,
    val kind: SpeechModelKind,
    val downloadUrl: String,
    val archiveFormat: ArchiveFormat,
    val singleFileName: String? = null,
    val expectedSingleFileSha256: String? = null,
    val approxSizeBytes: Long,
    val requiresVad: Boolean = false,
    val userSelectable: Boolean = true,
)

/**
 * 离线语音模型目录（全部来自 k2-fsa/sherpa-onnx 官方发布，按需下载，不打入 APK）。
 */
object SpeechModelCatalog {
    const val SILERO_VAD_ID = "silero-vad-int8"
    const val SENSE_VOICE_ID = "sensevoice-small-int8-official"
    const val MOONSHINE_JA_TINY_ID = "moonshine-tiny-ja"
    const val STREAMING_ZIPFORMER_MULTI_ID = "streaming-zipformer-multi"

    val sileroVad = SpeechModelSpec(
        id = SILERO_VAD_ID,
        title = "Silero VAD 语音断句",
        badge = "基础依赖",
        summary = "自动识别停顿切分句子，下载听写模型时自动附带",
        kind = SpeechModelKind.VAD,
        downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.int8.onnx",
        archiveFormat = ArchiveFormat.SINGLE_FILE,
        singleFileName = "silero_vad.int8.onnx",
        expectedSingleFileSha256 = "c36d490aff5ab924ca6c7aeec4d8f6bd3d22db6fa17611b9c5b17eae58ac3a20",
        approxSizeBytes = 212_860L,
        requiresVad = false,
        userSelectable = false,
    )

    val selectableAsrModels: List<SpeechModelSpec> = listOf(
        SpeechModelSpec(
            id = SENSE_VOICE_ID,
            title = "SenseVoice 多语种听写",
            badge = "推荐",
            summary = "阿里官方多语种版（日 / 中 / 英 + 标点），适合医院、区役所对话",
            kind = SpeechModelKind.ASR_SENSE_VOICE,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
            archiveFormat = ArchiveFormat.TAR_BZ2,
            approxSizeBytes = 163_002_883L,
            requiresVad = true,
        ),
        SpeechModelSpec(
            id = MOONSHINE_JA_TINY_ID,
            title = "Moonshine 日语极速版",
            badge = "超小体积",
            summary = "仅 ~48 MB，日语专精，下载快、内存占用极低",
            kind = SpeechModelKind.ASR_MOONSHINE,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-moonshine-tiny-ja-quantized-2026-02-27.tar.bz2",
            archiveFormat = ArchiveFormat.TAR_BZ2,
            approxSizeBytes = 47_889_565L,
            requiresVad = true,
        ),
        SpeechModelSpec(
            id = STREAMING_ZIPFORMER_MULTI_ID,
            title = "Zipformer 逐词流式",
            badge = "真流式",
            summary = "边说边逐词蹦字（日 / 中 / 英），同声传译低延迟体验",
            kind = SpeechModelKind.ASR_STREAMING_ZIPFORMER,
            downloadUrl = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-streaming-zipformer-ar_en_id_ja_ru_th_vi_zh-2025-02-10.tar.bz2",
            archiveFormat = ArchiveFormat.TAR_BZ2,
            approxSizeBytes = 259_067_783L,
            requiresVad = false,
        ),
    )

    val allModels: List<SpeechModelSpec> = listOf(sileroVad) + selectableAsrModels

    fun findById(id: String): SpeechModelSpec? = allModels.firstOrNull { it.id == id }
}
