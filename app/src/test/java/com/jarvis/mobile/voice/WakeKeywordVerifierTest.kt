package com.jarvis.mobile.voice.wakeword

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WakeKeywordVerifierTest {

    @Test
    fun matchesExactEnglishWakeWords() {
        assertTrue(WakeKeywordVerifier.containsWakeWord("Hey Jarvis"))
        assertTrue(WakeKeywordVerifier.containsWakeWord("jarvis, what time is it?"))
        assertTrue(WakeKeywordVerifier.containsWakeWord("OK Jarvis!"))
    }

    @Test
    fun matchesVietnamesePhoneticVariants() {
        assertTrue(WakeKeywordVerifier.containsWakeWord("giá vít ơi"))
        assertTrue(WakeKeywordVerifier.containsWakeWord("này đa vít"))
        assertTrue(WakeKeywordVerifier.containsWakeWord("hey javis"))
    }

    @Test
    fun rejectsUnrelatedSpeech() {
        assertFalse(WakeKeywordVerifier.containsWakeWord("hôm nay ăn gì thế"))
        assertFalse(WakeKeywordVerifier.containsWakeWord("hello everyone how are you"))
        assertFalse(WakeKeywordVerifier.containsWakeWord("travis went to the office"))
        assertFalse(WakeKeywordVerifier.containsWakeWord("tôi đi xem javascript tutorial"))
        assertFalse(WakeKeywordVerifier.containsWakeWord(""))
    }
}
