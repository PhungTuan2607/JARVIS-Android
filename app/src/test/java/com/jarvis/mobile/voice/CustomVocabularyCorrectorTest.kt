package com.jarvis.mobile.voice

import com.jarvis.mobile.voice.stt.CustomVocabularyCorrector
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class CustomVocabularyCorrectorTest {

    @Test
    fun testBuiltInVocabularyReplacement() = runBlocking {
        val corrector = CustomVocabularyCorrector()

        val rawText1 = "tôi muốn học la ra ven framework"
        val corrected1 = corrector.correct(rawText1)
        assertEquals("tôi muốn học Laravel framework", corrected1)

        val rawText2 = "mở vi es cốt lên và gọi a p i"
        val corrected2 = corrector.correct(rawText2)
        assertEquals("mở VS Code lên và gọi API", corrected2)

        val rawText3 = "kết nối mai es quyl trên gít háp"
        val corrected3 = corrector.correct(rawText3)
        assertEquals("kết nối MySQL trên GitHub", corrected3)
    }
}
