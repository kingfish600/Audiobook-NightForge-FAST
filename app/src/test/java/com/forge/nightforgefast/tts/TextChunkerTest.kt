package com.forge.nightforgefast.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TextChunkerTest {

    @Test
    fun `blank input produces no chunks`() {
        assertTrue(TextChunker.chunk("", 10).isEmpty())
        assertTrue(TextChunker.chunk("  \n\t ", 10).isEmpty())
    }

    @Test
    fun `short input stays in one chunk`() {
        assertEquals(listOf("h ə l ˈ oʊ"), TextChunker.chunk("h ə l ˈ oʊ", 510))
    }

    @Test
    fun `chunks never exceed the cap and split on word boundaries`() {
        val words = (1..60).map { "w$it" }
        val text = words.joinToString(" ")
        val chunks = TextChunker.chunk(text, 40)
        assertTrue(chunks.size > 1)
        chunks.forEach { assertTrue("too long: ${it.length}", it.length <= 40) }
        chunks.forEach { assertFalse(it.startsWith(" ") || it.endsWith(" ")) }
        assertEquals(text, chunks.joinToString(" "))
    }

    @Test
    fun `long phoneme string chunks under the 510 cap`() {
        val phonemes = (1..120).joinToString(" ") { "ˈa" }
        val chunks = TextChunker.chunk(phonemes, PhonemeIds.MAX_PHONEMES)
        chunks.forEach { assertTrue(it.length <= PhonemeIds.MAX_PHONEMES) }
        assertEquals(phonemes, chunks.joinToString(" "))
    }

    @Test
    fun `a word longer than the cap is hard split`() {
        val chunks = TextChunker.chunk("abcdefghij", 4)
        assertEquals(listOf("abcd", "efgh", "ij"), chunks)
    }

    @Test
    fun `hard split remainder can share a chunk with the next word`() {
        assertEquals(listOf("abcd", "efgh", "ij k"), TextChunker.chunk("abcdefghij k", 4))
    }

    @Test
    fun `whitespace runs are normalized`() {
        assertEquals(listOf("a b", "c"), TextChunker.chunk(" a   b\n\nc ", 4))
    }

    @Test
    fun `exact boundary is not split early`() {
        assertEquals(listOf("aa bb"), TextChunker.chunk("aa bb", 5))
    }

    @Test
    fun `non-positive cap is rejected`() {
        assertThrows(IllegalArgumentException::class.java) { TextChunker.chunk("a", 0) }
    }
}
