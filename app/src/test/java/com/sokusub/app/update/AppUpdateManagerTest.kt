package com.sokusub.app.update

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AppUpdateManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun semVerComparator_handlesPrefixesAndComparisons() {
        assertEquals(Triple(0, 1, 2), SemVerComparator.parse("v0.1.2"))
        assertEquals(Triple(1, 2, 0), SemVerComparator.parse("1.2"))
        assertEquals(Triple(2, 0, 1), SemVerComparator.parse("V2.0.1-beta+build7"))
        assertNull(SemVerComparator.parse("invalid"))

        assertTrue(SemVerComparator.isNewer("v0.1.2", "0.1.1"))
        assertTrue(SemVerComparator.isNewer("v0.2.0", "0.1.9"))
        assertTrue(SemVerComparator.isNewer("v1.0.0", "0.9.9"))
        assertFalse(SemVerComparator.isNewer("v0.1.1", "0.1.1"))
        assertFalse(SemVerComparator.isNewer("v0.1.0", "0.1.1"))
    }

    @Test
    fun checkForUpdate_newerRelease_emitsAvailableWithArm64Apk() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache1")
        val json = """
            {
              "tag_name": "v0.2.0",
              "name": "SokuSub v0.2.0",
              "body": "Bug fixes and speed improvements",
              "html_url": "https://github.com/LittleCatAlex/SokuSub/releases/tag/v0.2.0",
              "assets": [
                {
                  "name": "SokuSub-v0.2.0-universal.apk",
                  "browser_download_url": "https://example.test/universal.apk",
                  "url": "https://api.example.test/assets/1",
                  "size": 100
                },
                {
                  "name": "SokuSub-v0.2.0-arm64-v8a-debug.apk",
                  "browser_download_url": "https://example.test/arm64.apk",
                  "url": "https://api.example.test/assets/2",
                  "size": 50
                }
              ]
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val manager = AppUpdateManager(cacheDir, httpClient = client, noRedirectClient = client)
        manager.checkForUpdate(currentVersion = "0.1.1", silent = false)

        val state = manager.state.value
        assertTrue("Expected Available, got $state", state is UpdateState.Available)
        val release = (state as UpdateState.Available).release
        assertEquals("v0.2.0", release.tagName)
        assertEquals("SokuSub-v0.2.0-arm64-v8a-debug.apk", release.apkAssetName)
        assertEquals("https://example.test/arm64.apk", release.apkBrowserDownloadUrl)
        assertEquals(50L, release.apkSizeBytes)
    }

    @Test
    fun checkForUpdate_sameVersion_emitsUpToDate() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache2")
        val json = """{"tag_name":"v0.1.2","name":"v0.1.2","body":"","assets":[]}"""
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(json.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val manager = AppUpdateManager(cacheDir, httpClient = client, noRedirectClient = client)
        manager.checkForUpdate(currentVersion = "0.1.2", silent = false)

        assertTrue(manager.state.value is UpdateState.UpToDate)
    }

    @Test
    fun checkForUpdate_404WithoutToken_manualShowsPrivateHint_silentStaysIdle() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache3")
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val manager = AppUpdateManager(cacheDir, httpClient = client, noRedirectClient = client)

        manager.checkForUpdate(currentVersion = "0.1.1", githubToken = "", silent = true)
        assertTrue(manager.state.value is UpdateState.Idle)

        manager.checkForUpdate(currentVersion = "0.1.1", githubToken = "", silent = false)
        val err = manager.state.value
        assertTrue(err is UpdateState.Error)
        assertTrue((err as UpdateState.Error).isPrivateRepoHint)
    }

    @Test
    fun downloadUpdate_publicRelease_downloadsApkToUpdatesCache() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache4")
        val payload = "fake-apk-binary-contents".toByteArray()
        val release = ReleaseInfo(
            tagName = "v0.2.0",
            title = "SokuSub v0.2.0",
            notes = "",
            htmlUrl = "https://github.com/LittleCatAlex/SokuSub/releases/tag/v0.2.0",
            apkAssetName = "SokuSub-v0.2.0-arm64-v8a-debug.apk",
            apkBrowserDownloadUrl = "https://example.test/SokuSub.apk",
            apkApiUrl = null,
            apkSizeBytes = payload.size.toLong()
        )
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                assertNull("Public download must not send Authorization header", chain.request().header("Authorization"))
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
            .build()

        val manager = AppUpdateManager(cacheDir, httpClient = client, noRedirectClient = client)
        manager.downloadUpdate(release, githubToken = "")

        val state = manager.state.value
        assertTrue("Expected ReadyToInstall, got $state", state is UpdateState.ReadyToInstall)
        val file = (state as UpdateState.ReadyToInstall).apkFile
        assertEquals(File(File(cacheDir, "updates"), release.apkAssetName!!).absolutePath, file.absolutePath)
        assertArrayEquals(payload, file.readBytes())
    }

    @Test
    fun downloadUpdate_privateReleaseWithToken_dropsAuthHeaderOnCdnRedirect() = runBlocking {
        val cacheDir = tempFolder.newFolder("cache5")
        val payload = "private-apk-bytes".toByteArray()
        val release = ReleaseInfo(
            tagName = "v0.2.0",
            title = "SokuSub v0.2.0",
            notes = "",
            htmlUrl = "https://github.com/LittleCatAlex/SokuSub/releases/tag/v0.2.0",
            apkAssetName = "SokuSub-v0.2.0-arm64-v8a-debug.apk",
            apkBrowserDownloadUrl = "https://example.test/browser.apk",
            apkApiUrl = "https://api.example.test/releases/assets/99",
            apkSizeBytes = payload.size.toLong()
        )

        var apiAuthHeader: String? = null
        var cdnAuthHeader: String? = "NOT_CALLED"

        val noRedirectClient = OkHttpClient.Builder()
            .followRedirects(false)
            .addInterceptor { chain ->
                apiAuthHeader = chain.request().header("Authorization")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://cdn.example.test/signed-asset.apk")
                    .body(ByteArray(0).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val cdnClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                cdnAuthHeader = chain.request().header("Authorization")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(payload.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
            .build()

        val manager = AppUpdateManager(cacheDir, httpClient = cdnClient, noRedirectClient = noRedirectClient)
        manager.downloadUpdate(release, githubToken = "test_token_value")

        assertEquals("Bearer test_token_value", apiAuthHeader)
        assertNull("Authorization header MUST be stripped on CDN redirect", cdnAuthHeader)
        val state = manager.state.value
        assertTrue(state is UpdateState.ReadyToInstall)
        assertArrayEquals(payload, (state as UpdateState.ReadyToInstall).apkFile.readBytes())
    }
}
