package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Paradee's Hindi / French / Spanish pipeline (lexicon, context, numbers). */
class MultilingualTest {

    private class FakeOov(private val map: Map<String, String> = emptyMap()) : OovModel {
        val seen = mutableListOf<OovItem>()
        override fun phonemize(word: String, language: String, before: Char, after: Char): String? {
            seen.add(OovItem(word, before, after))
            return map[word] ?: "?"
        }
    }

    private fun g2p(
        lang: String,
        words: Map<String, String> = emptyMap(),
        context: Map<String, String> = emptyMap(),
        numbers: Map<String, String> = emptyMap(),
        oov: OovModel = FakeOov(),
    ) = ParadeeG2P(oov, mapOf(lang to MultilingualLexicon(words, context, numbers)))

    private val noOov = object : OovModel {
        override fun phonemize(word: String, language: String, before: Char, after: Char): String? = null
    }

    @Test
    fun hindiNumbers() {
        val g = g2p("hi", numbers = mapOf("100" to "sˈO", "21" to "ikkˈiːs", "1" to "ˈeːk", "lakh" to "lˈaːkʰ"), oov = noOov)
        assertEquals("sˈO ikkˈiːs", g.phonemize("121", SpeechLanguage.HINDI))
        assertEquals("ˈeːk lˈaːkʰ", g.phonemize("100000", SpeechLanguage.HINDI))
    }

    @Test
    fun devanagariDigitsAreReadAsAscii() {
        val g = g2p("hi", numbers = mapOf("21" to "ikkˈiːs"), oov = noOov)
        assertEquals("ikkˈiːs", g.phonemize("२१", SpeechLanguage.HINDI))
    }

    @Test
    fun frenchNumbersDestressAllButLastPart() {
        val g = g2p("fr", numbers = mapOf(
            "21" to "vɛ̃tˈœ̃", "thousand" to "mil", "100" to "sˈɑ̃", "1000000" to "œ̃ miljˈɔ̃", "million" to "miljˈɔ̃",
        ), oov = noOov)
        assertEquals("vɛ̃tœ̃ mil", g.phonemize("21000", SpeechLanguage.FRENCH))
        assertEquals("sˈɑ̃", g.phonemize("100", SpeechLanguage.FRENCH))
        assertEquals("œ̃ miljˈɔ̃", g.phonemize("1000000", SpeechLanguage.FRENCH))
    }

    @Test
    fun spanishNumbersSoftenAfterVowel() {
        val g = g2p("es", words = mapOf("la" to "la", "un" to "ˈun"), numbers = mapOf("2" to "dˈos"), oov = noOov)
        assertEquals("dˈos", g.phonemize("2", SpeechLanguage.SPANISH))
        assertEquals("la ðˈos", g.phonemize("la 2", SpeechLanguage.SPANISH))
        // n blocks softening
        assertEquals("ˈun dˈos", g.phonemize("un 2", SpeechLanguage.SPANISH))
    }

    @Test
    fun frenchLiaisonUsesContextEntries() {
        val g = g2p(
            "fr",
            words = mapOf("les" to "le", "amis" to "amˈi"),
            context = mapOf("les\t#\ta" to "lez"),
            oov = noOov,
        )
        assertEquals("lez amˈi", g.phonemize("les amis", SpeechLanguage.FRENCH))
        // a consonant after: no liaison entry, plain word reading
        val g2 = g2p(
            "fr",
            words = mapOf("les" to "le", "chats" to "ʃa"),
            context = mapOf("les\t#\ta" to "lez"),
            oov = noOov,
        )
        assertEquals("le ʃa", g2.phonemize("les chats", SpeechLanguage.FRENCH))
    }

    @Test
    fun spanishContextEntries() {
        val g = g2p(
            "es",
            words = mapOf("de" to "de", "casa" to "kˈasa", "pan" to "pˈan"),
            context = mapOf("de\t#\tc" to "ðe"),
            oov = noOov,
        )
        assertEquals("ðe kˈasa", g.phonemize("de casa", SpeechLanguage.SPANISH))
        assertEquals("de pˈan", g.phonemize("de pan", SpeechLanguage.SPANISH))
    }

    @Test
    fun oovGetsNeighbouringLetters() {
        val oov = FakeOov()
        val g = g2p("fr", oov = oov)
        g.phonemize("abc def", SpeechLanguage.FRENCH)
        assertEquals(listOf(OovItem("abc", '#', 'd'), OovItem("def", 'c', '#')), oov.seen)
    }

    @Test
    fun percentSpellingAndDandaSpacing() {
        val g = g2p("hi", words = mapOf("प्रतिशत" to "pɾət̪iʃət̪"), numbers = mapOf("50" to "pəcˈaːs"), oov = noOov)
        assertEquals("pəcˈaːs pɾət̪iʃət̪", g.phonemize("50%", SpeechLanguage.HINDI))
    }

    @Test
    fun punctuationIsKeptLiterally() {
        val g = g2p("fr", words = mapOf("mot" to "mˈo"), oov = noOov)
        assertEquals("mˈo!", g.phonemize("mot!", SpeechLanguage.FRENCH))
        // a piece with no alphanumeric core is passed through and space-joined
        assertEquals("mˈo !", g.phonemize("mot !", SpeechLanguage.FRENCH))
    }

    @Test
    fun hyphensAreDroppedFromTheOutput() {
        val g = g2p("fr", words = mapOf("well-known" to "wɛl-nˈɔn"), oov = noOov)
        assertEquals("wɛlnˈɔn", g.phonemize("well-known", SpeechLanguage.FRENCH))
    }

    @Test
    fun longDigitRunsAreReadDigitByDigit() {
        val digits = ('0'..'9').associate { "$it" to "[$it]" }
        val g = g2p("hi", numbers = digits, oov = noOov)
        assertEquals("[1] [2] [3] [4] [5] [6] [7] [8] [9] [0]", g.phonemize("1234567890", SpeechLanguage.HINDI))
    }

    @Test
    fun unknownWordFallsBackToModel() {
        val oov = FakeOov(mapOf("zzz" to "zˈi"))
        val g = g2p("es", oov = oov)
        assertEquals("zˈi", g.phonemize("zzz", SpeechLanguage.SPANISH))
        assertTrue(oov.seen.isNotEmpty())
    }
}
