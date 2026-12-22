package com.forge.nightforgefast

import com.forge.nightforgefast.util.TextOps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A chunk boundary is heard as a pause. Splitting after an abbreviation puts that pause inside
 * a name — "Mr. | Smith" — so boundaries after titles and initials must be suppressed.
 *
 * The splitter was a plain regex on terminal punctuation, so every "Mr.", "Dr." and "U.S." in a
 * book produced one of these. Nothing here asserts the *absence* of over-merging: merging two
 * real sentences only delays a boundary, and packSentences still enforces the chunk limit.
 */
class SentenceSplittingTest {

    private fun sentences(t: String) = TextOps.sentences(t)

    @Test
    fun aTitleDoesNotEndASentence() {
        val s = sentences("Mr. Smith went to Washington. He liked it there.")
        assertEquals("the title must not split", 2, s.size)
        assertEquals("Mr. Smith went to Washington.", s[0])
    }

    @Test
    fun severalTitlesInOneSentence() {
        assertEquals(1, sentences("Dr. Watson met Mrs. Hudson at the door.").size)
    }

    @Test
    fun initialsInANameDoNotSplit() {
        val s = sentences("J. R. R. Tolkien wrote it. It sold well.")
        assertEquals(2, s.size)
        assertTrue("the whole name stays together", s[0].startsWith("J. R. R. Tolkien"))
    }

    @Test
    fun dottedInitialismsDoNotSplit() {
        val s = sentences("The U.S. Army moved at dawn. It was late.")
        assertEquals(2, s.size)
        assertTrue(s[0].startsWith("The U.S. Army"))
    }

    @Test
    fun ordinarySentencesStillSplit() {
        assertEquals(2, sentences("He scored a goal. Then he left.").size)
        assertEquals(3, sentences("One. Two. Three.").size)
    }

    @Test
    fun aSentenceEndingInATitleKeepsBothHalves() {
        // Over-merging is the deliberate, safe direction: packSentences still enforces length.
        val s = sentences("He works at Acme Inc. The company is large.")
        assertEquals(1, s.size)
        assertTrue(s[0].contains("Acme Inc."))
        assertTrue(s[0].contains("The company is large."))
    }

    @Test
    fun aTrailingAbbreviationIsNotDropped() {
        val s = sentences("Books, papers, maps, etc.")
        assertEquals(1, s.size)
        assertEquals("Books, papers, maps, etc.", s[0])
    }

    @Test
    fun cjkTerminalsAreUnaffected() {
        // CJK has no space after the terminal, so the boundary regex never fired here and this
        // change must not alter that. Chunking of CJK happens later, in hardSplit.
        val s = sentences("你好。世界。")
        assertEquals(1, s.size)
        assertEquals("你好。世界。", s[0])
    }

    @Test
    fun emptyAndWhitespaceInput() {
        assertEquals(0, sentences("").size)
        assertEquals(0, sentences("   \n  ").size)
    }

    @Test
    fun theHelperAgreesWithTheSplitter() {
        assertTrue(TextOps.endsWithAbbreviation("Mr."))
        assertTrue(TextOps.endsWithAbbreviation("see the U.S."))
        assertTrue(TextOps.endsWithAbbreviation("e.g."))
        assertTrue(TextOps.endsWithAbbreviation("Ph.D."))
        assertTrue(!TextOps.endsWithAbbreviation("He left."))
        assertTrue(!TextOps.endsWithAbbreviation("Washington"))
        assertTrue(!TextOps.endsWithAbbreviation("Mr"))
    }

    // ---- alpha5 prosody fixes ----

    @Test
    fun aQuotedSentenceStillEndsTheSentence() {
        // The boundary regex required whitespace immediately after the terminal
        // punctuation, so `." She said` never split - dialogue swallowed the
        // next sentence into the same chunk (no pause where the sentence ends).
        val s = sentences("\"I never said that.\" She left the room. Then silence.")
        assertEquals(3, s.size)
        assertEquals("\"I never said that.\"", s[0])
        assertEquals("She left the room.", s[1])
    }

    @Test
    fun aParenthesisedSentenceStillEndsTheSentence() {
        val s = sentences("He laughed (a short bark). Then he stopped. Really.")
        assertEquals(3, s.size)
    }

    @Test
    fun paragraphBreaksFlushDialogueLinesWithoutPunctuation() {
        // Lines without terminal punctuation used to merge across the blank
        // line into the next paragraph's sentence, burying the pause.
        val s = sentences("—Where are you going\n\n—Home, he said. It was late.")
        assertEquals(3, s.size)
        assertEquals("—Where are you going", s[0])
        assertEquals("—Home, he said.", s[1])
        assertEquals("It was late.", s[2] )
    }

    @Test
    fun hardSplitNeverCutsASurrogatePair() {
        // A single monstrous token (here: 30 emoji, 60 UTF-16 units) chopped at
        // maxLen=10 by substring() could saw an emoji in half, feeding broken
        // surrogates to the phonemizer.
        val chunks = TextOps.splitIntoChunks("😀".repeat(30), maxLen = 10)
        assertTrue("expected several chunks from a 60-unit token", chunks.size > 1)
        chunks.forEach { chunk ->
            var i = 0
            while (i < chunk.length) {
                val c = chunk[i]
                if (c.isHighSurrogate()) {
                    assertTrue(
                        "unpaired high surrogate at $i in '$chunk'",
                        i + 1 < chunk.length && chunk[i + 1].isLowSurrogate(),
                    )
                    i += 2
                } else {
                    assertFalse("unpaired low surrogate at $i in '$chunk'", c.isLowSurrogate())
                    i++
                }
            }
        }
    }
}
