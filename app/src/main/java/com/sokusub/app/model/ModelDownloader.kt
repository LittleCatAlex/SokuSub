package com.sokusub.app.model

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import com.sokusub.app.asr.ModelFileLocator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed class ModelProgress {
    data object Idle : ModelProgress()
    data class Downloading(val bytesRead: Long, val totalBytes: Long, val percent: Int) : ModelProgress()
    data class Extracting(val currentEntry: String, val percent: Int) : ModelProgress()
    data class Ready(val path: String) : ModelProgress()
    data class Error(val message: String, val hasPartialFile: Boolean = false) : ModelProgress()
}

class ModelDownloader internal constructor(
    private val filesDir: File,
    private val cacheDir: File,
    private val contentResolver: ContentResolver? = null,
    private val httpClient: OkHttpClient = defaultHttpClient()
) {
    constructor(context: Context) : this(
        filesDir = context.applicationContext.filesDir,
        cacheDir = context.applicationContext.cacheDir,
        contentResolver = context.applicationContext.contentResolver,
        httpClient = defaultHttpClient()
    )

    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val _states = MutableStateFlow<Map<String, ModelProgress>>(emptyMap())
    val states: StateFlow<Map<String, ModelProgress>> = _states.asStateFlow()

    init {
        refreshAllStates()
    }

    fun refreshAllStates() {
        val map = mutableMapOf<String, ModelProgress>()
        ModelCatalog.entries.forEach { spec ->
            val current = _states.value[spec.id]
            if (current is ModelProgress.Downloading || current is ModelProgress.Extracting) {
                map[spec.id] = current
            } else {
                map[spec.id] = probeSpecState(spec)
            }
        }
        _states.value = map
    }

    fun getResolvedDir(specId: String, customOverride: String = ""): File {
        if (customOverride.isNotBlank()) {
            val f = File(customOverride)
            if (f.exists()) return f
        }
        return ModelCatalog.modelRootDir(filesDir, ModelCatalog.byId(specId))
    }

    fun isModelReady(specId: String, customOverride: String = ""): Boolean {
        val spec = ModelCatalog.byId(specId)
        val dir = getResolvedDir(specId, customOverride)
        return validateModelDir(spec, dir)
    }

    fun startDownload(spec: ModelSpec, forceRestart: Boolean = false) {
        val existing = activeJobs[spec.id]
        if (existing != null && existing.isActive) {
            if (!forceRestart) return
            existing.cancel()
        }
        val job = downloadScope.launch {
            if (forceRestart && existing != null) {
                runCatching { existing.join() }
            }
            downloadAndInstall(spec, forceRestart)
        }
        activeJobs[spec.id] = job
        job.invokeOnCompletion {
            activeJobs.remove(spec.id, job)
        }
    }

    fun cancelDownload(specId: String) {
        activeJobs.remove(specId)?.cancel()
    }

    private fun probeSpecState(spec: ModelSpec): ModelProgress {
        val targetDir = ModelCatalog.modelRootDir(filesDir, spec)
        if (validateModelDir(spec, targetDir)) {
            return ModelProgress.Ready(targetDir.absolutePath)
        }
        val partFile = File(cacheDownloadsDir(), "${spec.archiveFileName}.part")
        if (partFile.exists() && partFile.length() > 0L) {
            val msg = if (spec.expectedSizeBytes > 0L && partFile.length() >= spec.expectedSizeBytes) {
                "已下載暫存檔，點擊「續傳下載」以解壓安裝"
            } else {
                val pct = ((partFile.length() * 100L) / spec.expectedSizeBytes.coerceAtLeast(1L))
                    .toInt()
                    .coerceIn(0, 99)
                "下載未完成（已暫存 $pct%，可續傳）"
            }
            return ModelProgress.Error(msg, hasPartialFile = true)
        }
        return ModelProgress.Idle
    }

    fun validateModelDir(spec: ModelSpec, dir: File): Boolean {
        return when (spec.kind) {
            ModelKind.STREAMING_ZIPFORMER -> ModelFileLocator.findStreamingZipformer(dir) != null
            ModelKind.SILERO_VAD -> ModelFileLocator.findVadModel(dir) != null
            ModelKind.OFFLINE_SENSEVOICE, ModelKind.OFFLINE_TRANSDUCER -> ModelFileLocator.findOfflineModel(dir) != null
        }
    }

    suspend fun downloadAndInstall(spec: ModelSpec, forceRestart: Boolean = false) = withContext(Dispatchers.IO) {
        val dlDir = cacheDownloadsDir()
        val partFile = File(dlDir, "${spec.archiveFileName}.part")
        val targetDir = ModelCatalog.modelRootDir(filesDir, spec)

        try {
            downloadToPartFile(spec, partFile, forceRestart)

            // Transition clearly out of Downloading 99%/100% before bzip2 initializes
            updateState(
                spec.id,
                ModelProgress.Extracting(
                    currentEntry = if (spec.isArchive) "準備解壓縮…" else "寫入模型檔…",
                    percent = 5
                )
            )

            // Install into targetDir
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            try {
                if (spec.isArchive) {
                    extractTarBz2Safely(spec.id, FileInputStream(partFile), targetDir, partFile.length())
                } else {
                    val destFile = File(targetDir, spec.archiveFileName)
                    partFile.copyTo(destFile, overwrite = true)
                }
            } catch (e: IOException) {
                // Corrupt archive/part file: remove so next attempt downloads cleanly
                partFile.delete()
                throw IOException("解壓失敗（暫存檔已清除，請重新下載）：${e.message}", e)
            }

            if (!validateModelDir(spec, targetDir)) {
                partFile.delete()
                error("解壓後模型完整性檢查失敗（缺少必要 ONNX 或 tokens.txt，已清除暫存檔）")
            }

            partFile.delete()
            updateState(spec.id, ModelProgress.Ready(targetDir.absolutePath))
            Log.i(TAG, "Model ${spec.id} ready at ${targetDir.absolutePath}")
        } catch (e: CancellationException) {
            updateState(
                spec.id,
                ModelProgress.Error("已暫停下載（支援斷點續傳）", hasPartialFile = partFile.exists() && partFile.length() > 0L)
            )
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Model download failed for ${spec.id}", e)
            updateState(
                spec.id,
                ModelProgress.Error(e.message ?: "下載失敗", hasPartialFile = partFile.exists() && partFile.length() > 0L)
            )
        }
    }

    private suspend fun downloadToPartFile(
        spec: ModelSpec,
        partFile: File,
        forceRestart: Boolean
    ) {
        if (forceRestart) {
            partFile.delete()
        }

        var restartAttempted = false
        while (true) {
            val existingBytes = if (partFile.exists()) partFile.length() else 0L
            val reqBuilder = Request.Builder().url(spec.url)
            if (existingBytes > 0L) {
                reqBuilder.addHeader("Range", "bytes=$existingBytes-")
            }

            var shouldRetryFromZero = false
            var expectedTotal = -1L

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val code = response.code
                val contentRange = response.header("Content-Range")

                if (code == 416) {
                    val remoteTotal = parseContentRangeTotal(contentRange)
                    if (remoteTotal != null && existingBytes == remoteTotal) {
                        Log.i(TAG, "HTTP 416 for ${spec.id}: .part already complete ($existingBytes bytes)")
                        updateState(spec.id, ModelProgress.Downloading(remoteTotal, remoteTotal, 100))
                        return
                    }
                    Log.w(TAG, "HTTP 416 for ${spec.id}: local=$existingBytes remote=$remoteTotal; deleting .part and restarting")
                    partFile.delete()
                    if (restartAttempted) {
                        error("下載失敗（HTTP 416 範圍不符，暫存檔已清除）")
                    }
                    restartAttempted = true
                    shouldRetryFromZero = true
                    return@use
                }

                if (code != 200 && code != 206) {
                    val msgPart = if (response.message.isNotBlank()) " ${response.message}" else ""
                    error("下載失敗（HTTP $code$msgPart）")
                }

                val isResume = code == 206 && existingBytes > 0L
                if (isResume) {
                    val rangeStart = parseContentRangeStart(contentRange)
                    if (rangeStart != null && rangeStart != existingBytes) {
                        Log.w(TAG, "HTTP 206 range mismatch for ${spec.id}: requested=$existingBytes got=$rangeStart")
                        partFile.delete()
                        if (restartAttempted) {
                            error("續傳偏移量不符，暫存檔已清除，請重新下載")
                        }
                        restartAttempted = true
                        shouldRetryFromZero = true
                        return@use
                    }
                }

                val body = response.body ?: error("伺服器回傳空白內容")
                val contentLen = body.contentLength()
                val rangeTotal = parseContentRangeTotal(contentRange)
                val totalBytes = when {
                    rangeTotal != null && rangeTotal > 0L -> rangeTotal
                    isResume && contentLen > 0L -> existingBytes + contentLen
                    contentLen > 0L -> contentLen
                    else -> spec.expectedSizeBytes
                }
                expectedTotal = when {
                    rangeTotal != null && rangeTotal > 0L -> rangeTotal
                    isResume && contentLen > 0L -> existingBytes + contentLen
                    contentLen > 0L -> contentLen
                    else -> -1L
                }

                if (!isResume && existingBytes > 0L) {
                    partFile.delete()
                }

                var bytesRead = if (isResume) existingBytes else 0L
                var lastPct = -1
                updateState(spec.id, ModelProgress.Downloading(bytesRead, totalBytes, percentOf(bytesRead, totalBytes)))

                body.byteStream().use { input ->
                    RandomAccessFile(partFile, "rw").use { raf ->
                        if (isResume) {
                            raf.setLength(existingBytes)
                            raf.seek(existingBytes)
                        } else {
                            raf.setLength(0L)
                            raf.seek(0L)
                        }
                        val buf = ByteArray(64 * 1024)
                        while (coroutineContext.isActive) {
                            val read = input.read(buf)
                            if (read == -1) break
                            raf.write(buf, 0, read)
                            bytesRead += read
                            val pct = percentOf(bytesRead, totalBytes)
                            if (pct != lastPct) {
                                lastPct = pct
                                updateState(spec.id, ModelProgress.Downloading(bytesRead, totalBytes, pct))
                            }
                        }
                    }
                }
                if (!coroutineContext.isActive) {
                    throw CancellationException("Download cancelled")
                }
            }

            if (shouldRetryFromZero) {
                continue
            }

            if (expectedTotal > 0L) {
                val actualLen = partFile.length()
                if (actualLen > expectedTotal) {
                    partFile.delete()
                    error("暫存檔異常（超過預期大小），請點「重新下載」")
                }
                if (actualLen < expectedTotal) {
                    error("連線中斷（已完成 ${percentOf(actualLen, expectedTotal)}%），可點「續傳下載」")
                }
            }
            return
        }
    }

    suspend fun importLocalArchive(spec: ModelSpec, uri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = contentResolver ?: error("無法存取檔案系統")
            val targetDir = ModelCatalog.modelRootDir(filesDir, spec)
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            val input = resolver.openInputStream(uri) ?: error("無法讀取選擇的檔案")
            updateState(spec.id, ModelProgress.Extracting("讀取本地檔案…", 10))
            input.use { stream ->
                if (spec.isArchive) {
                    extractTarBz2Safely(spec.id, stream, targetDir, 0L)
                } else {
                    FileOutputStream(File(targetDir, spec.archiveFileName)).use { out ->
                        stream.copyTo(out)
                    }
                }
            }

            if (!validateModelDir(spec, targetDir)) {
                error("匯入的模型檔不完整，請確認包含對應 .onnx 與 tokens.txt")
            }
            updateState(spec.id, ModelProgress.Ready(targetDir.absolutePath))
            targetDir
        }.onFailure { e ->
            updateState(spec.id, ModelProgress.Error("匯入失敗：${e.message}"))
        }
    }

    suspend fun importLocalDirectoryTree(spec: ModelSpec, treeUri: Uri): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val targetDir = ModelCatalog.modelRootDir(filesDir, spec)
            if (targetDir.exists()) targetDir.deleteRecursively()
            targetDir.mkdirs()

            updateState(spec.id, ModelProgress.Extracting("複製資料夾…", 10))
            val docId = DocumentsContract.getTreeDocumentId(treeUri)
            copyDocumentTree(treeUri, docId, targetDir)

            if (!validateModelDir(spec, targetDir)) {
                error("所選資料夾缺少必要模型檔（.onnx / tokens.txt）")
            }
            updateState(spec.id, ModelProgress.Ready(targetDir.absolutePath))
            targetDir
        }.onFailure { e ->
            updateState(spec.id, ModelProgress.Error("資料夾匯入失敗：${e.message}"))
        }
    }

    suspend fun downloadTestWav(): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val debugDir = File(filesDir, "debug").apply { mkdirs() }
            val outFile = File(debugDir, "test_silero_vad.wav")
            val req = Request.Builder().url(ModelCatalog.TEST_WAV_URL).build()
            httpClient.newCall(req).execute().use { res ->
                if (!res.isSuccessful) error("HTTP ${res.code}")
                res.body?.byteStream()?.use { input ->
                    FileOutputStream(outFile).use { out -> input.copyTo(out) }
                } ?: error("Empty WAV body")
            }
            outFile
        }
    }

    fun deleteModel(spec: ModelSpec) {
        activeJobs.remove(spec.id)?.cancel()
        ModelCatalog.modelRootDir(filesDir, spec).deleteRecursively()
        File(cacheDownloadsDir(), "${spec.archiveFileName}.part").delete()
        updateState(spec.id, ModelProgress.Idle)
    }

    private fun extractTarBz2Safely(
        specId: String,
        rawInput: InputStream,
        destDir: File,
        totalBytesHint: Long
    ) {
        val canonicalDest = destDir.canonicalPath + File.separator
        BufferedInputStream(rawInput, 64 * 1024).use { buffered ->
            BZip2CompressorInputStream(buffered, true).use { bzIn ->
                TarArchiveInputStream(bzIn).use { tarIn ->
                    var entryCount = 0
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val entry = tarIn.nextEntry ?: break
                        val outFile = File(destDir, entry.name)
                        // Zip-Slip path traversal protection
                        if (!outFile.canonicalPath.startsWith(canonicalDest) &&
                            outFile.canonicalPath != destDir.canonicalPath
                        ) {
                            throw SecurityException("拒絕不安全的壓縮路徑：${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            FileOutputStream(outFile).use { out ->
                                while (true) {
                                    val n = tarIn.read(buf)
                                    if (n == -1) break
                                    out.write(buf, 0, n)
                                }
                            }
                        }
                        entryCount++
                        val pseudoPct = (15 + (entryCount * 5)).coerceAtMost(95)
                        updateState(specId, ModelProgress.Extracting(entry.name.substringAfterLast('/'), pseudoPct))
                    }
                }
            }
        }
    }

    private fun copyDocumentTree(treeUri: Uri, parentDocId: String, destDir: File) {
        val resolver = contentResolver ?: error("無法存取檔案系統")
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )
        resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                val childId = cursor.getString(0)
                val name = cursor.getString(1) ?: continue
                val mime = cursor.getString(2) ?: ""
                if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val sub = File(destDir, name).apply { mkdirs() }
                    copyDocumentTree(treeUri, childId, sub)
                } else {
                    val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                    resolver.openInputStream(fileUri)?.use { input ->
                        FileOutputStream(File(destDir, name)).use { out -> input.copyTo(out) }
                    }
                }
            }
        }
    }

    private fun cacheDownloadsDir(): File {
        return File(cacheDir, "model_downloads").apply { mkdirs() }
    }

    private fun updateState(specId: String, state: ModelProgress) {
        _states.update { it + (specId to state) }
    }

    private fun percentOf(read: Long, total: Long): Int {
        if (total <= 0L) return 0
        return ((read * 100L) / total).toInt().coerceIn(0, 100)
    }

    companion object {
        private const val TAG = "ModelDownloader"
        private val CONTENT_RANGE_TOTAL_REGEX = Regex("""bytes\s+(?:\*|\d+-\d+)/(\d+)""", RegexOption.IGNORE_CASE)
        private val CONTENT_RANGE_START_REGEX = Regex("""bytes\s+(\d+)-\d+/(?:\*|\d+)""", RegexOption.IGNORE_CASE)

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun parseContentRangeTotal(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            return CONTENT_RANGE_TOTAL_REGEX.find(header.trim())?.groupValues?.get(1)?.toLongOrNull()
        }

        fun parseContentRangeStart(header: String?): Long? {
            if (header.isNullOrBlank()) return null
            return CONTENT_RANGE_START_REGEX.find(header.trim())?.groupValues?.get(1)?.toLongOrNull()
        }
    }
}
