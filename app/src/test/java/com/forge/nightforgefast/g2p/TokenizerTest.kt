package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Tokenizer, sub-tokenizer and heuristic tagger. */
class TokenizerTest {

    private val tokenizer = MjTokenizer()

    @Test
    fun apostropheStaysInsideWord() {
        assertEquals(listOf("don't"), tokenizer.subtokenize("don't"))
    }

    @Test
    fun hyphenSplits() {
        assertEquals(listOf("well", "-", "known"), tokenizer.subtokenize("well-known"))
    }

    @Test
    fun initialsAndDotsSplit() {
        assertEquals(listOf("U", ".", "S", ".", "A", "."), tokenizer.subtokenize("U.S.A."))
    }

    @Test
    fun clockTimeSplitsOnColon() {
        assertEquals(listOf("5", ":", "05"), tokenizer.subtokenize("5:05"))
    }

    @Test
    fun thousandsSeparatorStaysTogether() {
        assertEquals(listOf("1,000"), tokenizer.subtokenize("1,000"))
    }

    @Test
    fun quotesSplitFromWord() {
        assertEquals(listOf("\u201C", "quote", "\u201D"), tokenizer.subtokenize("\u201Cquote\u201D"))
    }

    @Test
    fun isNumberLike() {
        assertTrue(tokenizer.isNumberLike("1,000"))
        assertTrue(tokenizer.isNumberLike("5:05"))
        assertTrue(tokenizer.isNumberLike("-42"))
        assertTrue(tokenizer.isNumberLike("3.14"))
        assertFalse(tokenizer.isNumberLike("12a"))
        assertFalse(tokenizer.isNumberLike("1,000,"))
        assertFalse(tokenizer.isNumberLike(""))
    }

    @Test
    fun abbreviationChunk() {
        assertTrue(tokenizer.isAbbreviationChunk("Dr."))
        assertTrue(tokenizer.isAbbreviationChunk("U.S.A."))
        assertTrue(tokenizer.isAbbreviationChunk("etc."))
        assertFalse(tokenizer.isAbbreviationChunk("dog."))
        assertFalse(tokenizer.isAbbreviationChunk("1999."))
        assertFalse(tokenizer.isAbbreviationChunk("fact,"))
    }

    @Test
    fun normalizeWord() {
        assertEquals("It's", tokenizer.normalizeWord("It\u2019s"))
        assertEquals("3", tokenizer.normalizeWord("\u0663")) // Arabic-Indic digit three
    }

    @Test
    fun tagOfCommonWords() {
        assertEquals("DT", tokenizer.tagOf("the", null, "dog"))
        assertEquals("DT", tokenizer.tagOf("a", null, "dog"))
        assertEquals("PRP", tokenizer.tagOf("I", null, "am"))
        assertEquals("TO", tokenizer.tagOf("to", "went", "the"))
        assertEquals("CD", tokenizer.tagOf("1999", "in", "."))
        assertEquals("CD", tokenizer.tagOf("$5.50", "paid", "for"))
        assertEquals("$", tokenizer.tagOf("$", "paid", "5"))
        assertEquals("HYPH", tokenizer.tagOf("-", "well", "known"))
        assertEquals(":", tokenizer.tagOf("\u2013", "a", "b"))
    }

    @Test
    fun tagOfArticleA() {
        assertEquals("DT", tokenizer.tagOf("A", null, "Christmas"))
        assertEquals("DT", tokenizer.tagOf("A", "the", "dog"))
        // "Plan A works": ambiguous, the heuristic reads it as the article
        assertEquals("DT", tokenizer.tagOf("A", "Plan", "works"))
        assertEquals("NNP", tokenizer.tagOf("A", "Chapter", "."))
    }

    @Test
    fun tagOfVerbContext() {
        assertEquals("VB", tokenizer.tagOf("contrast", "to", "the"))
        assertEquals("NN", tokenizer.tagOf("contrast", "the", "between"))
    }

    @Test
    fun preprocessCollectsStressFeature() {
        val pre = tokenizer.preprocess("[hello](0.5) world")
        assertEquals("hello world", pre.text)
        assertEquals(listOf("hello", "world"), pre.tokens)
        assertEquals(MjTokenizer.Feature.Stress(0.5), pre.features[0])
    }

    @Test
    fun preprocessCollectsPhonemeAndFlagFeatures() {
        val pre = tokenizer.preprocess("[Kokoro](/kˈOkəɹO/) [five](#a#)")
        assertEquals("Kokoro five", pre.text)
        assertEquals(MjTokenizer.Feature.Phonemes("kˈOkəɹO"), pre.features[0])
        assertEquals(MjTokenizer.Feature.NumFlags("a"), pre.features[1])
    }

    @Test
    fun tokenizeKeepsWhitespace() {
        val tokens = tokenizer.tokenize(tokenizer.preprocess("Hello  world."))
        assertEquals(listOf("Hello", "world."), tokens.map { it.text })
        assertEquals(listOf("  ", ""), tokens.map { it.whitespace })
    }
}
