package com.sokusub.app.asr

import java.io.File

data class StreamingModelFiles(
    val encoder: File,
    val decoder: File,
    val joiner: File,
    val tokens: File
)

sealed class OfflineModelFiles {
    data class SenseVoice(
        val model: File,
        val tokens: File
    ) : OfflineModelFiles()

    data class Transducer(
        val encoder: File,
        val decoder: File,
        val joiner: File,
        val tokens: File
    ) : OfflineModelFiles()
}

/**
 * Pure file locator for extracted sherpa-onnx model directories.
 * Prefers INT8 quantized ONNX models for lower latency & heat on mobile SoCs.
 */
object ModelFileLocator {

    fun findStreamingZipformer(rootDir: File): StreamingModelFiles? {
        val dir = resolveModelRoot(rootDir) ?: return null
        val files = dir.listFiles()?.filter { it.isFile } ?: return null
        val encoder = pickOnnx(files, "encoder") ?: return null
        val decoder = pickOnnx(files, "decoder") ?: return null
        val joiner = pickOnnx(files, "joiner") ?: return null
        val tokens = files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) } ?: return null
        return StreamingModelFiles(encoder, decoder, joiner, tokens)
    }

    fun findOfflineModel(rootDir: File): OfflineModelFiles? {
        val dir = resolveModelRoot(rootDir) ?: return null
        val files = dir.listFiles()?.filter { it.isFile } ?: return null
        val tokens = files.firstOrNull { it.name.equals("tokens.txt", ignoreCase = true) } ?: return null

        // Check SenseVoice single-file model first (model.int8.onnx / model.onnx)
        val senseVoice = files
            .filter { it.name.endsWith(".onnx", ignoreCase = true) }
            .filter { !it.name.contains("encoder") && !it.name.contains("decoder") && !it.name.contains("joiner") }
            .sortedWith(compareByDescending<File> { it.name.contains(".int8.") }.thenBy { it.name })
            .firstOrNull()
        if (senseVoice != null) {
            return OfflineModelFiles.SenseVoice(senseVoice, tokens)
        }

        // Otherwise check offline transducer (e.g., ReazonSpeech JA-EN)
        val encoder = pickOnnx(files, "encoder") ?: return null
        val decoder = pickOnnx(files, "decoder") ?: return null
        val joiner = pickOnnx(files, "joiner") ?: return null
        return OfflineModelFiles.Transducer(encoder, decoder, joiner, tokens)
    }

    fun findVadModel(pathOrDir: File): File? {
        if (!pathOrDir.exists()) return null
        if (pathOrDir.isFile && pathOrDir.name.endsWith(".onnx", ignoreCase = true)) {
            return pathOrDir
        }
        val dir = resolveModelRoot(pathOrDir) ?: return null
        return dir.listFiles()
            ?.filter { it.isFile && it.name.endsWith(".onnx", ignoreCase = true) && it.name.contains("vad", ignoreCase = true) }
            ?.sortedWith(compareByDescending<File> { it.name.contains(".int8.") }.thenBy { it.name })
            ?.firstOrNull()
    }

    /**
     * Handles tar.bz2 archives that extract either directly into [rootDir]
     * or inside a single top-level nested folder.
     */
    fun resolveModelRoot(rootDir: File): File? {
        if (!rootDir.exists() || !rootDir.isDirectory) return null
        val directFiles = rootDir.listFiles()?.filter { it.isFile }.orEmpty()
        if (directFiles.any { it.name.equals("tokens.txt", ignoreCase = true) || it.name.endsWith(".onnx", ignoreCase = true) }) {
            return rootDir
        }
        val subDirs = rootDir.listFiles()?.filter { it.isDirectory }.orEmpty()
        for (sub in subDirs) {
            val subFiles = sub.listFiles()?.filter { it.isFile }.orEmpty()
            if (subFiles.any { it.name.equals("tokens.txt", ignoreCase = true) || it.name.endsWith(".onnx", ignoreCase = true) }) {
                return sub
            }
        }
        return null
    }

    private fun pickOnnx(files: List<File>, keyword: String): File? {
        return files
            .filter { it.name.endsWith(".onnx", ignoreCase = true) && it.name.contains(keyword, ignoreCase = true) }
            .sortedWith(compareByDescending<File> { it.name.contains(".int8.") }.thenBy { it.name })
            .firstOrNull()
    }
}
