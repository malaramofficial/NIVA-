package com.example

import com.example.voice.KokoroPhonemizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KokoroPhonemizerTest {

    private val phonemizer = KokoroPhonemizer()

    @Test
    fun hindiGreetingProducesPaddedTokenIds() {
        val chunks = phonemizer.textToTokenChunks("नमस्ते निवा! आज मैं आपकी क्या मदद कर सकती हूँ?")
        assertTrue("Expected at least 1 token chunk", chunks.isNotEmpty())
        val first = chunks.first()
        assertTrue("Expected > 6 tokens, got ${first.size}", first.size > 6)
        assertEquals(0L, first.first())
        assertEquals(0L, first.last())
    }

    @Test
    fun mixedHinglishSentenceProducesTokens() {
        val chunks = phonemizer.textToTokenChunks("NIVA कर्सर से Chrome ब्राउज़र खोल रही हूँ")
        assertTrue(chunks.isNotEmpty())
        val first = chunks.first()
        assertEquals(0L, first.first())
        assertEquals(0L, first.last())
        assertTrue(first.size > 12)
    }

    @Test
    fun timeAndNumbersNormalizeToPronounceableTokens() {
        val ipa = phonemizer.phonemizeToIpa("सुबह 5:30 बजे अलार्म")
        assertTrue("Expected non-empty IPA for time phrase", ipa.length > 8)
        val chunks = phonemizer.textToTokenChunks("सुबह 5:30 बजे अलार्म")
        assertTrue(chunks.isNotEmpty())
        assertEquals(0L, chunks.first().first())
        assertEquals(0L, chunks.first().last())
    }

    @Test
    fun longTextSplitsIntoBoundedChunks() {
        val longText = buildString {
            repeat(20) {
                append("नमस्ते दोस्त, आज का दिन बहुत सुंदर है और मैं आपकी हर काम में मदद कर रही हूँ। ")
            }
        }
        val chunks = phonemizer.textToTokenChunks(longText, maxTokensPerChunk = 180)
        assertTrue("Expected multiple chunks for long text", chunks.size >= 2)
        for (chunk in chunks) {
            assertTrue("Chunk size ${chunk.size} exceeded 182", chunk.size <= 182)
            assertEquals(0L, chunk.first())
            assertEquals(0L, chunk.last())
        }
    }

    @Test
    fun arbitraryTwoDigitNumbersAndMinutesProduceFullWordIpa() {
        val ipaTime = phonemizer.phonemizeToIpa("5:42 बजे 87 प्रतिशत")
        assertTrue("Expected natural IPA for 5:42 and 87, got '$ipaTime'", ipaTime.length > 18)
        val chunks = phonemizer.textToTokenChunks("99 रुपये और 47 मिनट")
        assertTrue(chunks.isNotEmpty())
        assertTrue(chunks.first().size > 14)
    }
}
