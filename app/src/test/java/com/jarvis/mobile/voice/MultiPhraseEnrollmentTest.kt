package com.jarvis.mobile.voice

import android.content.Context
import android.content.ContextWrapper
import com.jarvis.mobile.data.local.SpeakersDatabase
import com.jarvis.mobile.voice.verifier.MultiPhraseEnrollmentManager
import com.jarvis.mobile.voice.verifier.ONNXSpeakerVerifier
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.mockito.Mockito.mock

class MultiPhraseEnrollmentTest {

    @Test
    fun testMeanEmbeddingCalculation() = runBlocking {
        val verifier = ONNXSpeakerVerifier(context = null)
        val manager = MultiPhraseEnrollmentManager(verifier)

        val pcm1 = ByteArray(3200) { 10 }
        val pcm2 = ByteArray(3200) { 20 }
        val pcm3 = ByteArray(3200) { 30 }

        val emb1 = verifier.extractEmbedding(listOf(pcm1))
        val emb2 = verifier.extractEmbedding(listOf(pcm2))
        val emb3 = verifier.extractEmbedding(listOf(pcm3))

        val meanEmb = manager.computeMeanEmbedding(listOf(emb1, emb2, emb3))

        assertNotNull(meanEmb)
        assertEquals(26, meanEmb.size)
    }

    @Test
    fun enrollmentRejectsAllZeroEmbedding() = runBlocking {
        val verifier = ONNXSpeakerVerifier(context = null)
        val manager = MultiPhraseEnrollmentManager(verifier)

        val fakeContext: Context = object : ContextWrapper(null) {}

        val result = manager.enrollOwnerMultiPhrase(
            context = fakeContext,
            speakersDb = mock(SpeakersDatabase::class.java),
            phrasesPcmList = listOf(listOf(ByteArray(0)))
        )

        assertEquals(false, result)
    }
}
