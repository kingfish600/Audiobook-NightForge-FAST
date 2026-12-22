package com.forge.nightforgefast.tts

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class PhonemeIdsTest {

    // A slice of the real Paradee vocabulary.
    private val vocab = mapOf(
        ' ' to 16,
        'h' to 50,
        'ə' to 83,
        'l' to 54,
        'ˈ' to 156,
        'o' to 57,
        'ʊ' to 135,
        'a' to 43,
    )

    @Test
    fun `encode pads both ends with zero`() {
        assertArrayEquals(
            longArrayOf(0, 50, 83, 54, 54, 57, 0),
            PhonemeIds.encode("həllo", vocab),
        )
    }

    @Test
    fun `encode keeps spaces and stress marks that are in the vocabulary`() {
        assertArrayEquals(
            longArrayOf(0, 50, 83, 54, 16, 156, 57, 135, 0),
            PhonemeIds.encode("həl ˈoʊ", vocab),
        )
    }

    @Test
    fun `encode drops characters outside the vocabulary`() {
        // 'x', 'y', 'z' and '.' are not in this slice of the vocabulary.
        assertArrayEquals(
            longArrayOf(0, 50, 83, 54, 0),
            PhonemeIds.encode("hxəylz.", vocab),
        )
    }

    @Test
    fun `encode caps the number of phoneme ids`() {
        val encoded = PhonemeIds.encode("a".repeat(50), vocab, maxPhonemes = 10)
        assertEquals(12, encoded.size)
        assertEquals(PhonemeIds.PAD_ID, encoded.first())
        assertEquals(PhonemeIds.PAD_ID, encoded.last())
        assertEquals(PhonemeIds.MAX_TOKENS, PhonemeIds.MAX_PHONEMES + 2)
    }

    @Test
    fun `encode of empty input is just the two pads`() {
        assertArrayEquals(longArrayOf(0, 0), PhonemeIds.encode("", vocab))
    }

    @Test
    fun `encode rejects a non-positive cap`() {
        assertThrows(IllegalArgumentException::class.java) {
            PhonemeIds.encode("a", vocab, maxPhonemes = 0)
        }
    }

    @Test
    fun `sanitize drops unknown characters and collapses whitespace`() {
        assertEquals("hə l", PhonemeIds.sanitize("  hxə\n\n  lz ", vocab))
    }

    @Test
    fun `sanitize of unspeakable input is empty`() {
        assertEquals("", PhonemeIds.sanitize("xyz", vocab))
    }
}
