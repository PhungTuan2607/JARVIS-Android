package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLockTest {

    @Test
    fun testSessionChunkVerification() = runBlocking {
        val verifier = ONNXSpeakerVerifier(context = null)

        val pcm1 = ByteArray(3200) { 10 }
        val pcm2 = ByteArray(3200) { 10 }

        val emb1 = verifier.extractEmbedding(listOf(pcm1))
        val similarity = verifier.verifySessionChunk(listOf(pcm2), emb1)

        assertTrue(similarity in 0.0f..1.0f)
        assertEquals(1.0f, similarity, 0.05f)
    }
}
