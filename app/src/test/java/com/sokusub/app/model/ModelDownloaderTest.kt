package com.sokusub.app.model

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
import java.util.concurrent.atomic.AtomicInteger

class ModelDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val vadSpec = ModelSpec(
        id = ModelCatalog.SILERO_VAD_ID,
        displayName = "Test VAD",
        subtitle = "Unit test VAD",
        kind = ModelKind.SILERO_VAD,
        url = "https://example.test/silero_vad.onnx",
        archiveFileName = "silero_vad.onnx",
        expectedSizeBytes = 100L,
        isArchive = false,
        recommendedFor = "test"
    )

    private val archiveSpec = ModelSpec(
        id = ModelCatalog.STREAMING_ZIPFORMER_ID,
        displayName = "Test Archive",
        subtitle = "Unit test archive",
        kind = ModelKind.STREAMING_ZIPFORMER,
        url = "https://example.test/model.tar.bz2",
        archiveFileName = "model.tar.bz2",
        expectedSizeBytes = 64L,
        isArchive = true,
        recommendedFor = "test"
    )

    @Test
    fun parseContentRangeHeaders_parsesStandardAnd416Formats() {
        assertEquals(259_067_783L, ModelDownloader.parseContentRangeTotal("bytes */259067783"))
        assertEquals(200L, ModelDownloader.parseContentRangeTotal("bytes 100-199/200"))
        assertNull(ModelDownloader.parseContentRangeTotal("bytes 0-9/*"))
        assertNull(ModelDownloader.parseContentRangeTotal(null))

        assertEquals(100L, ModelDownloader.parseContentRangeStart("bytes 100-199/200"))
        assertEquals(50L, ModelDownloader.parseContentRangeStart("bytes 50-99/*"))
        assertNull(ModelDownloader.parseContentRangeStart("bytes */259067783"))
    }

    @Test
    fun downloadAndInstall_http416WhenPartAlreadyComplete_installsWithoutRedownloading() = runBlocking {
        val filesDir = tempFolder.newFolder("files1")
        val cacheDir = tempFolder.newFolder("cache1")
        val payload = "complete-vad-model-bytes".toByteArray()
        val partFile = File(File(cacheDir, "model_downloads").apply { mkdirs() }, "${vadSpec.archiveFileName}.part")
        partFile.writeBytes(payload)

        val requestCount = AtomicInteger(0)
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                requestCount.incrementAndGet()
                val req = chain.request()
                assertEquals("bytes=${payload.size}-", req.header("Range"))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(416)
                    .message("Range Not Satisfiable")
                    .header("Content-Range", "bytes */${payload.size}")
                    .body(ByteArray(0).toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val downloader = ModelDownloader(filesDir, cacheDir, httpClient = client)
        downloader.downloadAndInstall(vadSpec, forceRestart = false)

        assertEquals(1, requestCount.get())
        val state = downloader.states.value[vadSpec.id]
        assertTrue("Expected Ready state, got $state", state is ModelProgress.Ready)
        assertFalse(".part should be deleted after install", partFile.exists())
        val installed = File(ModelCatalog.modelRootDir(filesDir, vadSpec), vadSpec.archiveFileName)
        assertArrayEquals(payload, installed.readBytes())
    }

    @Test
    fun downloadAndInstall_http416WhenPartOversized_deletesPartAndRetriesFromZero() = runBlocking {
        val filesDir = tempFolder.newFolder("files2")
        val cacheDir = tempFolder.newFolder("cache2")
        val expectedPayload = "fresh-model-data".toByteArray()
        val partFile = File(File(cacheDir, "model_downloads").apply { mkdirs() }, "${vadSpec.archiveFileName}.part")
        partFile.writeBytes("oversized-stale-garbage-payload-longer-than-expected".toByteArray())

        val seenRanges = mutableListOf<String?>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val range = req.header("Range")
                seenRanges.add(range)
                if (range != null) {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(416)
                        .message("Range Not Satisfiable")
                        .header("Content-Range", "bytes */${expectedPayload.size}")
                        .body(ByteArray(0).toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(expectedPayload.toResponseBody("application/octet-stream".toMediaType()))
                        .build()
                }
            }
            .build()

        val downloader = ModelDownloader(filesDir, cacheDir, httpClient = client)
        downloader.downloadAndInstall(vadSpec, forceRestart = false)

        assertEquals(2, seenRanges.size)
        assertNull("Second request must omit Range header", seenRanges[1])
        assertTrue(downloader.states.value[vadSpec.id] is ModelProgress.Ready)
        val installed = File(ModelCatalog.modelRootDir(filesDir, vadSpec), vadSpec.archiveFileName)
        assertArrayEquals(expectedPayload, installed.readBytes())
    }

    @Test
    fun downloadAndInstall_http206Resume_appendsRemainingBytesAndInstalls() = runBlocking {
        val filesDir = tempFolder.newFolder("files3")
        val cacheDir = tempFolder.newFolder("cache3")
        val firstHalf = "hello-partial-".toByteArray()
        val secondHalf = "remaining-bytes".toByteArray()
        val fullPayload = firstHalf + secondHalf

        val partFile = File(File(cacheDir, "model_downloads").apply { mkdirs() }, "${vadSpec.archiveFileName}.part")
        partFile.writeBytes(firstHalf)

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                assertEquals("bytes=${firstHalf.size}-", req.header("Range"))
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(206)
                    .message("Partial Content")
                    .header("Content-Range", "bytes ${firstHalf.size}-${fullPayload.size - 1}/${fullPayload.size}")
                    .body(secondHalf.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val downloader = ModelDownloader(filesDir, cacheDir, httpClient = client)
        downloader.downloadAndInstall(vadSpec, forceRestart = false)

        assertTrue(downloader.states.value[vadSpec.id] is ModelProgress.Ready)
        val installed = File(ModelCatalog.modelRootDir(filesDir, vadSpec), vadSpec.archiveFileName)
        assertArrayEquals(fullPayload, installed.readBytes())
    }

    @Test
    fun downloadAndInstall_corruptTarBz2Archive_deletesPartFileForCleanRetry() = runBlocking {
        val filesDir = tempFolder.newFolder("files4")
        val cacheDir = tempFolder.newFolder("cache4")
        val corruptBytes = "this-is-not-a-valid-bzip2-tar-archive".toByteArray()
        val partFile = File(File(cacheDir, "model_downloads"), "${archiveSpec.archiveFileName}.part")

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(corruptBytes.toResponseBody("application/octet-stream".toMediaType()))
                    .build()
            }
            .build()

        val downloader = ModelDownloader(filesDir, cacheDir, httpClient = client)
        downloader.downloadAndInstall(archiveSpec, forceRestart = false)

        val state = downloader.states.value[archiveSpec.id]
        assertTrue("Expected Error state, got $state", state is ModelProgress.Error)
        assertFalse("Corrupt .part must be removed", (state as ModelProgress.Error).hasPartialFile)
        assertFalse("Corrupt .part file must not remain on disk", partFile.exists())
    }
}
