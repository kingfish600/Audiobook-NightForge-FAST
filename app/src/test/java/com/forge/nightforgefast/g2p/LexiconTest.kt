package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Lexicon lookup, special cases and the -s / -ed / -ing morphology. */
class LexiconTest {

    private fun lex(vararg pairs: Pair<String, String>) =
        MisakiLexicon(pairs.associate { it.first to LexValue.Plain(it.second) })

    private val ctx = TokenContext()

    @Test
    fun growDictionaryAddsCapitalizationVariants() {
        val grown = MisakiLexicon.growDictionary(mapOf("the" to LexValue.Plain("ði")))
        assertEquals("ði", grown["The"]?.defaultPs)
        val grownUpper = MisakiLexicon.growDictionary(mapOf("Mr" to LexValue.Plain("mˈɪstəɹ")))
        assertEquals("mˈɪstəɹ", grownUpper["mr"]?.defaultPs)
        // originals win over generated variants
        val both = MisakiLexicon.growDictionary(mapOf("Polish" to LexValue.Plain("pˈOlɪʃ")))
        assertEquals("pˈOlɪʃ", both["Polish"]?.defaultPs)
    }

    @Test
    fun lookupUsesPosDependentValue() {
        val l = MisakiLexicon(
            mapOf("read" to LexValue.ByTag(mapOf("DEFAULT" to "ɹˈid", "VBD" to "ɹˈɛd"))),
        )
        assertEquals("ɹˈɛd", l.lookup("read", "VBD", null, ctx).first)
        assertEquals("ɹˈid", l.lookup("read", "NN", null, ctx).first) // NOUN is not a key: DEFAULT
        assertEquals("ɹˈɛd", l.lookup("read", "VBD", null, TokenContext(futureVowel = true)).first)
    }

    @Test
    fun lookupNoneTagWhenFutureVowelUnknown() {
        val l = MisakiLexicon(
            mapOf("by" to LexValue.ByTag(mapOf("DEFAULT" to "bI", "None" to "bˈI"))),
        )
        assertEquals("bˈI", l.lookup("by", "IN", null, TokenContext()).first)
        assertEquals("bI", l.lookup("by", "IN", null, TokenContext(futureVowel = false)).first)
    }

    @Test
    fun unknownWordReturnsNull() {
        val l = lex("cat" to "kˈæt")
        assertEquals(null, l.lookup("qqqq", "NN", null, ctx).first)
        assertFalse(l.isKnown("qqqq", "NN"))
        assertTrue(l.isKnown("cat", "NN"))
        assertTrue(l.isKnown("Cat", "NN")) // capitalisation variant
    }

    @Test
    fun letterNamesForAcronyms() {
        val l = MisakiLexicon(
            mapOf(
                "A" to LexValue.Plain("ˈA"),
                "B" to LexValue.Plain("bˈi"),
            ),
        )
        assertEquals("ˌAbˈi", l.getNnp("AB").first)
    }

    @Test
    fun specialCaseArticles() {
        val l = lex("the" to "ði", "a" to "A", "an" to "æn")
        assertEquals("ði", l.getSpecialCase("the", "DT", null, TokenContext(futureVowel = true)).first)
        assertEquals("ðə", l.getSpecialCase("the", "DT", null, TokenContext(futureVowel = false)).first)
        assertEquals("ɐ", l.getSpecialCase("a", "DT", null, ctx).first)
        assertEquals("ˈA", l.getSpecialCase("a", "NN", null, ctx).first)
        assertEquals("ɐn", l.getSpecialCase("an", "DT", null, ctx).first)
    }

    @Test
    fun specialCaseToDependsOnNextSound() {
        val l = lex("to" to "tu")
        assertEquals("tʊ", l.getSpecialCase("to", "TO", null, TokenContext(futureVowel = true)).first)
        assertEquals("tə", l.getSpecialCase("to", "TO", null, TokenContext(futureVowel = false)).first)
        assertEquals("tu", l.getSpecialCase("to", "TO", null, TokenContext()).first)
    }

    @Test
    fun specialCaseAmAndI() {
        val l = lex("am" to "æm", "I" to "ˈI")
        assertEquals("ɐm", l.getSpecialCase("am", "VB", null, TokenContext(futureVowel = false)).first)
        assertEquals("æm", l.getSpecialCase("am", "VB", null, TokenContext()).first)
        assertEquals("ˌI", l.getSpecialCase("I", "PRP", null, ctx).first)
    }

    @Test
    fun specialCaseUsed() {
        val l = MisakiLexicon(
            mapOf("used" to LexValue.ByTag(mapOf("DEFAULT" to "jˈuzd", "VBD" to "jˈust"))),
        )
        assertEquals("jˈust", l.getSpecialCase("used", "VBD", null, TokenContext(futureTo = true)).first)
        assertEquals("jˈuzd", l.getSpecialCase("used", "VBD", null, TokenContext(futureTo = false)).first)
    }

    @Test
    fun pluralSuffix() {
        val l = lex("walk" to "wˈɔk", "box" to "bˈɑks", "kiss" to "kˈɪs")
        assertEquals("wˈɔks", l.stemS("walks", null, null, ctx).first)
        assertEquals("bˈɑksᵻz", l.stemS("boxes", null, null, ctx).first)
        assertEquals("kˈɪsᵻz", l.stemS("kisses", null, null, ctx).first)
        assertEquals(null, l.stemS("qqqs", null, null, ctx).first)
    }

    @Test
    fun pastTenseSuffix() {
        val l = lex("walk" to "wˈɔk", "want" to "wˈɑnt", "part" to "pˈɑɹt")
        assertEquals("wˈɔkt", l.stemEd("walked", null, null, ctx).first)
        assertEquals("wˈɑntᵻd", l.stemEd("wanted", null, null, ctx).first)
        assertEquals("pˈɑɹɾᵻd", l.stemEd("parted", null, null, ctx).first)
    }

    @Test
    fun gerundSuffix() {
        val l = lex("walk" to "wˈɔk", "bate" to "bˈAt")
        assertEquals("wˈɔkɪŋ", l.stemIng("walking", null, null, ctx).first)
        assertEquals("bˈAɾɪŋ", l.stemIng("bating", null, null, ctx).first)
    }
}
