package com.sokusub.app.audio

import com.sokusub.app.domain.AudioChunk
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioChannelBackpressureTest {

    @Test
    fun channelDropOldest_retainsLatestEightChunksWithoutBlockingProducer() = runTest {
        val channel = Channel<AudioChunk>(
            capacity = 8,
            onBufferOverflow = BufferOverflow.DROP_OLDEST
        )

        // Producer emits 20 chunks while consumer is stalled
        for (i in 1L..20L) {
            val result = channel.trySend(
                AudioChunk(
                    samples = FloatArray(4) { i.toFloat() },
                    rms = 0.1f,
                    timestampMs = i * 100L,
                    sequence = i
                )
            )
            assertTrue("trySend must never fail with DROP_OLDEST", result.isSuccess)
        }
        channel.close()

        val received = mutableListOf<Long>()
        for (chunk in channel) {
            received.add(chunk.sequence)
        }

        // Only the 8 most recent chunks (13..20) should remain in FIFO order
        assertEquals(listOf(13L, 14L, 15L, 16L, 17L, 18L, 19L, 20L), received)
    }
}
