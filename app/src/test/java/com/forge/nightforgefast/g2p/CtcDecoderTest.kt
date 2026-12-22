package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Test

/** CTC greedy decoding of the OOV model's output. */
class CtcDecoderTest {

    private val outs = listOf("<blank>", "a", "b", "c")

    @Test
    fun mergesRepeatsAndDropsBlanks() {
        val ids = longArrayOf(0, 1, 1, 0, 2, 2, 3)
        assertEquals("abc", CtcDecoder.decode(ids, 3, outs))
    }

    @Test
    fun repeatedAfterBlankIsKept() {
        val ids = longArrayOf(1, 0, 1)
        assertEquals("aa", CtcDecoder.decode(ids, 1, outs))
    }

    @Test
    fun readsOnlyThreeStepsPerCharacter() {
        val ids = longArrayOf(1, 1, 1, 2, 2, 2, 3)
        assertEquals("ab", CtcDecoder.decode(ids, 2, outs))
    }

    @Test
    fun allBlanksIsEmpty() {
        assertEquals("", CtcDecoder.decode(longArrayOf(0, 0, 0), 1, outs))
    }
}
