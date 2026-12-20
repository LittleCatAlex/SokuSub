package com.sokusub.app.update

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class ReleaseInfo(
    val tagName: String,
    val title: String,
    val notes: String,
    val htmlUrl: String,
    val apkAssetName: String?,
    val apkBrowserDownloadUrl: String?,
    val apkApiUrl: String?,
    val apkSizeBytes: Long
)

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data class UpToDate(val currentVersion: String) : UpdateState()
    data class Available(val release: ReleaseInfo, val dismissed: Boolean = false) : UpdateState()
    data class Downloading(
        val release: ReleaseInfo,
        val bytesRead: Long,
        val totalBytes: Long,
        val percent: Int
    ) : UpdateState()
    data class ReadyToInstall(val release: ReleaseInfo, val apkFile: File) : UpdateState()
    data class Error(val message: String, val isPrivateRepoHint: Boolean = false) : UpdateState()
}

class AppUpdateManager internal constructor(
    private val cacheDir: File,
    private val httpClient: OkHttpClient = defaultHttpClient(),
    private val noRedirectClient: OkHttpClient = defaultNoRedirectClient()
) {
    constructor(context: Context) : this(
        cacheDir = context.applicationContext.cacheDir,
        httpClient = defaultHttpClient(),
        noRedirectClient = defaultNoRedirectClient()
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeJob: Job? = null

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    fun startCheckForUpdate(currentVersion: String, githubToken: String = "", silent: Boolean = false) {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            checkForUpdate(currentVersion, githubToken, silent)
        }
    }

    fun startDownloadUpdate(release: ReleaseInfo, githubToken: String = "") {
        if (activeJob?.isActive == true) return
        activeJob = scope.launch {
            downloadUpdate(release, githubToken)
        }
    }

    fun cancelDownload() {
        activeJob?.cancel()
        activeJob = null
    }

    fun dismissPrompt() {
        val current = _state.value
        if (current is UpdateState.Available) {
            _state.value = current.copy(dismissed = true)
        }
    }

    fun reopenPrompt() {
        val current = _state.value
        if (current is UpdateState.Available) {
            _state.value = current.copy(dismissed = false)
        }
    }

    suspend fun checkForUpdate(
        currentVersion: String,
        githubToken: String = "",
        silent: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (!silent) {
            _state.value = UpdateState.Checking
        }

        try {
            val reqBuilder = Request.Builder()
                .url(LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "SokuSub/$currentVersion")

            val cleanToken = githubToken.trim()
            if (cleanToken.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $cleanToken")
            }

            httpClient.newCall(reqBuilder.build()).execute().use { response ->
                val code = response.code
                if (code == 404) {
                    if (silent && cleanToken.isEmpty()) {
                        _state.value = UpdateState.Idle
                    } else {
                        _state.value = UpdateState.Error(
                            message = if (cleanToken.isEmpty()) {
                                "找不到公開版本（若 GitHub 倉庫為 Private，請設為 Public 或於設定頁填入唯讀 Token）"
                            } else {
                                "找不到 Release 版本（HTTP 404）"
                            },
                            isPrivateRepoHint = cleanToken.isEmpty()
                        )
                    }
                    return@withContext
                }
                if (code == 401 || code == 403) {
                    if (silent) {
                        _state.value = UpdateState.Idle
                    } else {
                        _state.value = UpdateState.Error("檢查更新失敗（HTTP $code：Token 無效或權限不足）")
                    }
                    return@withContext
                }
                if (!response.isSuccessful) {
                    if (silent) {
                        _state.value = UpdateState.Idle
                    } else {
                        _state.value = UpdateState.Error("檢查更新失敗（HTTP $code）")
                    }
                    return@withContext
                }

                val bodyStr = response.body?.string().orEmpty()
                val release = parseReleaseJson(bodyStr)
                if (SemVerComparator.isNewer(release.tagName, currentVersion)) {
                    _state.value = UpdateState.Available(release = release, dismissed = false)
                } else {
                    _state.value = if (silent) UpdateState.Idle else UpdateState.UpToDate(currentVersion)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Update check failed: ${e.message}")
            if (silent) {
                _state.value = UpdateState.Idle
            } else {
                _state.value = UpdateState.Error("無法連線檢查更新：${e.message ?: "網路錯誤"}")
            }
        }
    }

    suspend fun downloadUpdate(
        release: ReleaseInfo,
        githubToken: String = ""
    ) = withContext(Dispatchers.IO) {
        val assetName = release.apkAssetName
        if (assetName.isNullOrBlank()) {
            _state.value = UpdateState.Error("此版本未附帶 APK 檔案，請至 Releases 頁面下載")
            return@withContext
        }

        val updatesDir = File(cacheDir, "updates").apply { mkdirs() }
        val partFile = File(updatesDir, "$assetName.part")
        val finalFile = File(updatesDir, assetName)
        val cleanToken = githubToken.trim()

        try {
            partFile.delete()
            finalFile.delete()
            _state.value = UpdateState.Downloading(release, 0L, release.apkSizeBytes, 0)

            val response = openAssetDownloadResponse(release, cleanToken)
            response.use { res ->
                if (!res.isSuccessful) {
                    error("下載更新失敗（HTTP ${res.code}）")
                }
                val body = res.body ?: error("伺服器回傳空白內容")
                val totalBytes = if (body.contentLength() > 0L) body.contentLength() else release.apkSizeBytes
                var bytesRead = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (coroutineContext.isActive) {
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                            bytesRead += n
                            val pct = if (totalBytes > 0L) {
                                ((bytesRead * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            } else {
                                0
                            }
                            if (pct != lastPct) {
                                lastPct = pct
                                _state.value = UpdateState.Downloading(release, bytesRead, totalBytes, pct)
                            }
                        }
                    }
                }
                if (!coroutineContext.isActive) {
                    throw CancellationException("Update download cancelled")
                }
            }

            if (partFile.length() <= 0L) {
                error("下載的 APK 為空檔")
            }
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            _state.value = UpdateState.ReadyToInstall(release, finalFile)
        } catch (e: CancellationException) {
            partFile.delete()
            _state.value = UpdateState.Available(release, dismissed = false)
            throw e
        } catch (e: Exception) {
            partFile.delete()
            Log.e(TAG, "Update download failed", e)
            _state.value = UpdateState.Error(e.message ?: "下載更新失敗")
        }
    }

    /**
     * For private repositories with a token, hits the GitHub API asset endpoint with noRedirectClient
     * so Authorization is NEVER leaked onto the signed CDN redirect URL.
     */
    private fun openAssetDownloadResponse(release: ReleaseInfo, cleanToken: String): Response {
        val apiUrl = release.apkApiUrl
        if (cleanToken.isNotEmpty() && !apiUrl.isNullOrBlank()) {
            val apiReq = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/octet-stream")
                .header("Authorization", "Bearer $cleanToken")
                .header("User-Agent", "SokuSub-Updater")
                .build()
            val initialRes = noRedirectClient.newCall(apiReq).execute()
            if (initialRes.code in setOf(301, 302, 303, 307, 308)) {
                val location = initialRes.header("Location")
                initialRes.close()
                if (location.isNullOrBlank()) error("下載重導向缺少 Location 標頭")
                val cdnReq = Request.Builder()
                    .url(location)
                    .header("User-Agent", "SokuSub-Updater")
                    .build()
                return httpClient.newCall(cdnReq).execute()
            }
            return initialRes
        }

        val browserUrl = release.apkBrowserDownloadUrl
            ?: error("此版本缺少 APK 下載網址")
        val pubReq = Request.Builder()
            .url(browserUrl)
            .header("User-Agent", "SokuSub-Updater")
            .build()
        return httpClient.newCall(pubReq).execute()
    }

    companion object {
        private const val TAG = "AppUpdateManager"
        const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/LittleCatAlex/SokuSub/releases/latest"
        const val RELEASES_PAGE_URL = "https://github.com/LittleCatAlex/SokuSub/releases"

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        fun defaultNoRedirectClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        fun parseReleaseJson(json: String): ReleaseInfo {
            val obj = JSONObject(json)
            val tagName = obj.optString("tag_name").trim()
            val title = obj.optString("name", tagName).ifBlank { tagName }
            val notes = obj.optString("body", "").trim()
            val htmlUrl = obj.optString("html_url", RELEASES_PAGE_URL)

            val assets = obj.optJSONArray("assets")
            var chosenName: String? = null
            var chosenBrowserUrl: String? = null
            var chosenApiUrl: String? = null
            var chosenSize = 0L

            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val a = assets.getJSONObject(i)
                    val name = a.optString("name")
                    if (!name.endsWith(".apk", ignoreCase = true)) continue
                    val isArm64 = name.contains("arm64-v8a", ignoreCase = true)
                    if (chosenName == null || isArm64) {
                        chosenName = name
                        chosenBrowserUrl = a.optString("browser_download_url").ifBlank { null }
                        chosenApiUrl = a.optString("url").ifBlank { null }
                        chosenSize = a.optLong("size", 0L)
                        if (isArm64) break
                    }
                }
            }

            return ReleaseInfo(
                tagName = tagName,
                title = title,
                notes = notes,
                htmlUrl = htmlUrl,
                apkAssetName = chosenName,
                apkBrowserDownloadUrl = chosenBrowserUrl,
                apkApiUrl = chosenApiUrl,
                apkSizeBytes = chosenSize
            )
        }

        fun buildInstallIntent(context: Context, apkFile: File): Intent {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            return Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
    }
}
