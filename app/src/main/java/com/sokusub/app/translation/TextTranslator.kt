package com.sokusub.app.translation

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface TextTranslator {
    suspend fun ensureModelReady(): Result<Unit>
    suspend fun translate(text: String): String
    fun close()
}

class MlKitTextTranslator(
    private val sourceLangCode: String,
    private val targetLangCode: String
) : TextTranslator {

    private val sourceLang = mapToMlKit(sourceLangCode)
    private val targetLang = mapToMlKit(targetLangCode)

    private val translator: Translator by lazy {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLang)
            .setTargetLanguage(targetLang)
            .build()
        Translation.getClient(options)
    }

    override suspend fun ensureModelReady(): Result<Unit> = runCatching {
        if (sourceLang == targetLang) return@runCatching
        val conditions = DownloadConditions.Builder().build()
        translator.downloadModelIfNeeded(conditions).awaitCancellable()
    }

    override suspend fun translate(text: String): String {
        if (text.isBlank() || sourceLang == targetLang) return text
        return translator.translate(text).awaitCancellable()
    }

    override fun close() {
        runCatching { translator.close() }
    }

    companion object {
        fun mapToMlKit(code: String): String {
            return when (code.lowercase()) {
                "ja" -> TranslateLanguage.JAPANESE
                "en" -> TranslateLanguage.ENGLISH
                "ko" -> TranslateLanguage.KOREAN
                "zh", "zh-tw", "zh-cn" -> TranslateLanguage.CHINESE
                else -> TranslateLanguage.JAPANESE
            }
        }

        suspend fun isModelDownloaded(code: String): Boolean {
            val lang = mapToMlKit(code)
            val model = TranslateRemoteModel.Builder(lang).build()
            return runCatching {
                RemoteModelManager.getInstance().isModelDownloaded(model).awaitCancellable()
            }.getOrDefault(false)
        }

        suspend fun downloadLanguageModel(code: String): Result<Unit> = runCatching {
            val lang = mapToMlKit(code)
            val model = TranslateRemoteModel.Builder(lang).build()
            val conditions = DownloadConditions.Builder().build()
            RemoteModelManager.getInstance().download(model, conditions).awaitCancellable()
        }

        suspend fun deleteLanguageModel(code: String): Result<Unit> = runCatching {
            val lang = mapToMlKit(code)
            val model = TranslateRemoteModel.Builder(lang).build()
            RemoteModelManager.getInstance().deleteDownloadedModel(model).awaitCancellable()
        }
    }
}

private suspend fun <T> Task<T>.awaitCancellable(): T {
    return suspendCancellableCoroutine { cont ->
        addOnSuccessListener { result ->
            if (cont.isActive) cont.resume(result)
        }
        addOnFailureListener { e ->
            if (cont.isActive) cont.resumeWithException(e)
        }
        addOnCanceledListener {
            cont.cancel()
        }
    }
}
