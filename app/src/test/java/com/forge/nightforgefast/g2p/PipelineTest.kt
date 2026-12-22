package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Test

/** The whole pipeline on a small lexicon (no assets, no ONNX). */
class PipelineTest {

    private val lexicon = MisakiLexicon(
        mapOf(
            "hello" to LexValue.Plain("həlˈO"),
            "world" to LexValue.Plain("wˈɜɹld"),
            "the" to LexValue.Plain("ði"),
            "cat" to LexValue.Plain("kˈæt"),
            "a" to LexValue.Plain("A"),
            "apple" to LexValue.Plain("ˈæpəl"),
            "one" to LexValue.Plain("wˈʌn"),
            "twenty" to LexValue.Plain("twˈɛnti"),
        ),
    )

    private val g2p = EnglishG2P(lexicon, MjTokenizer(), oov = null)

    private class FakeOov(val phonemes: String) : OovModel {
        override fun phonemize(word: String, language: String, before: Char, after: Char): String = phonemes
    }

    @Test
    fun simpleSentence() {
        assertEquals("həlˈO wˈɜɹld.", g2p.phonemize("Hello world."))
    }

    @Test
    fun punctuationIsKept() {
        assertEquals("həlˈO, wˈɜɹld!", g2p.phonemize("Hello, world!"))
    }

    @Test
    fun theBeforeVowel() {
        assertEquals("ði ˈæpəl", g2p.phonemize("the apple"))
        assertEquals("ðə kˈæt", g2p.phonemize("the cat"))
    }

    @Test
    fun articleA() {
        assertEquals("ɐ kˈæt", g2p.phonemize("a cat"))
    }

    @Test
    fun numbersAreExpanded() {
        assertEquals("twˈɛnti wˈʌn", g2p.phonemize("21"))
    }

    @Test
    fun oovFallbackIsUsed() {
        val withOov = EnglishG2P(lexicon, MjTokenizer(), oov = FakeOov("zˈi"))
        assertEquals("zˈi", withOov.phonemize("zzz"))
    }

    @Test
    fun unknownWordsBecomeEmptyWithoutFallback() {
        assertEquals("", g2p.phonemize("zzz"))
    }

    @Test
    fun allCapsKeepsStressRules() {
        assertEquals("həlˈO kˈæt", g2p.phonemize("HELLO CAT"))
    }

    @Test
    fun mergeTokensConcatenatesTextAndKeepsWhitespace() {
        val merged = mergeTokens(
            listOf(
                MjToken(text = "1", tag = "CD", phonemes = "wˈʌn"),
                MjToken(text = "5", tag = "CD", whitespace = " ", phonemes = "fˈIv", prespace = true),
            ),
        )
        assertEquals("15", merged.text)
        assertEquals(" ", merged.whitespace)
        assertEquals(null, merged.phonemes) // no unk passed: unresolved
        assertEquals("wˈʌn fˈIv", mergeTokens(
            listOf(
                MjToken(text = "1", tag = "CD", phonemes = "wˈʌn"),
                MjToken(text = "5", tag = "CD", whitespace = " ", phonemes = "fˈIv", prespace = true),
            ),
            unk = "",
        ).phonemes)
    }
}
