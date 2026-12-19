package com.sokusub.app.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ModelFileLocatorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun findStreamingZipformer_prefersInt8InsideNestedDir() {
        val root = tempFolder.newFolder("streaming")
        val nested = File(root, "sherpa-onnx-streaming-zipformer-multi").apply { mkdirs() }
        File(nested, "encoder.onnx").createNewFile()
        val encInt8 = File(nested, "encoder.int8.onnx").apply { createNewFile() }
        File(nested, "decoder.onnx").createNewFile()
        val decInt8 = File(nested, "decoder.int8.onnx").apply { createNewFile() }
        val joinInt8 = File(nested, "joiner.int8.onnx").apply { createNewFile() }
        val tokens = File(nested, "tokens.txt").apply { createNewFile() }

        val found = ModelFileLocator.findStreamingZipformer(root)
        assertNotNull(found)
        assertEquals(encInt8.name, found!!.encoder.name)
        assertEquals(decInt8.name, found.decoder.name)
        assertEquals(joinInt8.name, found.joiner.name)
        assertEquals(tokens.name, found.tokens.name)
    }

    @Test
    fun findOfflineModel_detectsSenseVoiceInt8AndVad() {
        val root = tempFolder.newFolder("sensevoice")
        File(root, "model.onnx").createNewFile()
        val modelInt8 = File(root, "model.int8.onnx").apply { createNewFile() }
        File(root, "tokens.txt").createNewFile()
        val vadFile = File(tempFolder.newFolder("vad"), "silero_vad.onnx").apply { createNewFile() }

        val offline = ModelFileLocator.findOfflineModel(root)
        assertTrue(offline is OfflineModelFiles.SenseVoice)
        assertEquals(modelInt8.name, (offline as OfflineModelFiles.SenseVoice).model.name)

        val vad = ModelFileLocator.findVadModel(vadFile.parentFile!!)
        assertNotNull(vad)
        assertEquals("silero_vad.onnx", vad!!.name)
    }

    @Test
    fun stripSenseVoiceTags_removesLanguageAndEmotionMetadata() {
        val raw = "<|ja|><|NEUTRAL|><|Speech|><|woitn|>今日は配信ありがとう"
        assertEquals("今日は配信ありがとう", VadOfflineAsrEngine.stripSenseVoiceTags(raw))
    }
}
