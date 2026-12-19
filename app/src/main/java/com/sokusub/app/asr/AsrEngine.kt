package com.sokusub.app.asr

import com.sokusub.app.data.AsrMode
import com.sokusub.app.domain.AsrEvent
import com.sokusub.app.domain.AudioChunk
import kotlinx.coroutines.flow.SharedFlow

interface AsrEngine {
    val mode: AsrMode
    val events: SharedFlow<AsrEvent>

    fun isReady(): Boolean
    suspend fun initialize(): Result<Unit>

    /**
     * Feeds a 16kHz mono float chunk to the engine and returns measured RTF
     * (decode time / audio duration).
     */
    suspend fun acceptWaveform(chunk: AudioChunk): Float

    suspend fun flush()
    fun release()
}
