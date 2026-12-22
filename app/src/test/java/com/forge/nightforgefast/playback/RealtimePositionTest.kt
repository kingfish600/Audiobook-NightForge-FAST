package com.forge.nightforgefast.playback

import com.forge.nightforgefast.playback.indexForOffset
import com.forge.nightforgefast.playback.sentenceSpans
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Position mapping for live listening: a saved character offset must resolve
 *  back to the same sentence on a later day. */
class RealtimePositionTest {

    @Test
    fun spansCarryOffsets() {
        val spans = sentenceSpans("One. Two. Three.")
        assertEquals(listOf(0, 5, 10), spans.map { it.offset })
        assertEquals(listOf("One.", "Two.", "Three."), spans.map { it.text })
    }

    @Test
    fun offsetResolvesToContainingSentence() {
        val spans = sentenceSpans("Hello there. How are you? Fine.")
        assertEquals("Hello there.", spans[spans.indexForOffset(0)].text)
        assertEquals("Hello there.", spans[spans.indexForOffset(5)].text)
        assertEquals("How are you?", spans[spans.indexForOffset(13)].text)
        assertEquals("Fine.", spans[spans.indexForOffset(30)].text)
    }

    @Test
    fun offsetsAreClamped() {
        val spans = sentenceSpans("First. Second.")
        assertEquals(0, spans.indexForOffset(-5))
        assertEquals(1, spans.indexForOffset(9_999))
    }

    @Test
    fun emptyTextIsSafe() {
        assertTrue(sentenceSpans("").isEmpty())
        assertEquals(0, sentenceSpans("").indexForOffset(3))
    }

    @Test
    fun roundTripThroughSavedOffset() {
        val text = "The rain fell. Mr. Smith waited. Nobody came."
        val spans = sentenceSpans(text)
        for ((i, span) in spans.withIndex()) {
            assertEquals(i, spans.indexForOffset(span.offset))
        }
    }
}
