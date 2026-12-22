package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Number names and their phonemes (misaki reads numbers through num2words). */
class NumbersTest {

    @Test
    fun cardinal() {
        assertEquals("zero", NumToWords.cardinal(0))
        assertEquals("twenty-one", NumToWords.cardinal(21))
        assertEquals("one hundred and one", NumToWords.cardinal(101))
        assertEquals("one thousand, one hundred", NumToWords.cardinal(1100))
        assertEquals("one thousand, two hundred and thirty-four", NumToWords.cardinal(1234))
        assertEquals("one million", NumToWords.cardinal(1_000_000))
    }

    @Test
    fun ordinal() {
        assertEquals("first", NumToWords.ordinal(1))
        assertEquals("twentieth", NumToWords.ordinal(20))
        assertEquals("twenty-first", NumToWords.ordinal(21))
        assertEquals("one hundred and first", NumToWords.ordinal(101))
    }

    @Test
    fun yearReading() {
        assertEquals("nineteen ninety-nine", NumToWords.year(1999))
        assertEquals("twenty twenty-four", NumToWords.year(2024))
        assertEquals("two thousand and five", NumToWords.year(2005))
        assertEquals("eleven hundred", NumToWords.year(1100))
        assertEquals("ten ten", NumToWords.year(1010))
        assertEquals("one thousand and one", NumToWords.year(1001))
    }

    @Test
    fun floatReading() {
        assertEquals("five point five", NumToWords.cardinalFloat(5.5))
        assertEquals("five point zero five", NumToWords.cardinalFloat(5.05))
        assertEquals("twenty-two point seven five", NumToWords.cardinalFloat(22.75))
    }

    private fun numberLexicon(): MisakiLexicon = MisakiLexicon(
        mapOf(
            "one" to LexValue.Plain("wˈʌn"),
            "two" to LexValue.Plain("tˈu"),
            "three" to LexValue.Plain("θɹˈi"),
            "five" to LexValue.Plain("fˈIv"),
            "nine" to LexValue.Plain("nˈIn"),
            "nineteen" to LexValue.Plain("nˌIntˈin"),
            "twenty" to LexValue.Plain("twˈɛnti"),
            "ninety" to LexValue.Plain("nˈIndi"),
            "thirty" to LexValue.Plain("θˈɜɹti"),
            "four" to LexValue.Plain("fˈɔɹ"),
            "fifty" to LexValue.Plain("fˈɪfti"),
            "second" to LexValue.Plain("sˈɛkənd"),
            "hundred" to LexValue.Plain("hˈʌndɹəd"),
            "thousand" to LexValue.Plain("θˈWzᵊnd"),
            "and" to LexValue.Plain("ænd"),
            "point" to LexValue.Plain("pˈYnt"),
            "zero" to LexValue.Plain("zˈɪɹO"),
            "O" to LexValue.Plain("ˈO"),
            "minus" to LexValue.Plain("mˈInəs"),
            "dollar" to LexValue.Plain("dˈɑləɹ"),
            "cent" to LexValue.Plain("sˈɛnt"),
        ),
    )

    private val expander = NumberExpander(numberLexicon())

    @Test
    fun isNumber() {
        assertTrue(expander.isNumber("21", true))
        assertTrue(expander.isNumber("1,000", true))
        assertTrue(expander.isNumber("-42", true))
        assertTrue(expander.isNumber("21st", true))
        assertTrue(expander.isNumber("1990s", true))
        assertFalse(expander.isNumber("abc", true))
        assertFalse(expander.isNumber("-21", false)) // the leading "-" rule needs isHead
    }

    @Test
    fun expandsCardinals() {
        assertEquals("twˈɛnti wˈʌn", expander.expand("21", null, true, "").first)
        assertEquals("wˈʌn hˈʌndɹəd wˈʌn", expander.expand("101", null, true, "").first) // "and" is dropped unless flagged
    }

    @Test
    fun expandsYears() {
        assertEquals("nˌIntˈin nˈIndi nˈIn", expander.expand("1999", null, true, "").first)
    }

    @Test
    fun expandsOrdinals() {
        assertEquals("sˈɛkənd", expander.expand("2nd", null, true, "").first)
    }

    @Test
    fun expandsDecimals() {
        assertEquals("pYnt fˈIv", expander.expand(".5", null, true, "").first)  // "point" is de-stressed
        assertEquals("fˈIv pYnt fˈIv", expander.expand("5.5", null, true, "").first)
    }

    @Test
    fun expandsCurrency() {
        assertEquals(
            "fˈIv dˈɑləɹz ænd fˈɪfti sˈɛnts",
            expander.expand("5.50", "$", true, "").first,
        )
        assertEquals("wˈʌn dˈɑləɹ", expander.expand("1", "$", true, "").first)
    }

    @Test
    fun expandsNegative() {
        assertEquals("mˈInəs θɹˈi", expander.expand("-3", null, true, "").first)
    }
}
