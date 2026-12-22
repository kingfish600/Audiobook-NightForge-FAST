package com.forge.nightforgefast.g2p

import org.junit.Assert.assertEquals
import org.junit.Test

/** Stress marks behave like misaki's `apply_stress`. */
class StressTest {

    @Test
    fun capitalizeDemotesPrimaryStress() {
        assertEquals("ˌæm", PhonemeSet.applyStress("ˈæm", 0.0))
    }

    @Test
    fun allCapsAddsPrimaryStress() {
        assertEquals("ˈæm", PhonemeSet.applyStress("æm", 2.0))
    }

    @Test
    fun destressMovesPrimaryToSecondary() {
        assertEquals("ˌæm", PhonemeSet.applyStress("ˈæm", -0.5))
    }

    @Test
    fun strongDestressRemovesAllMarks() {
        assertEquals("æm", PhonemeSet.applyStress("ˈæm", -2.0))
    }

    @Test
    fun secondaryBecomesPrimary() {
        assertEquals("ˈæm", PhonemeSet.applyStress("ˌæm", 1.0))
    }

    @Test
    fun nullStressKeepsPhonemes() {
        assertEquals("ˈæm", PhonemeSet.applyStress("ˈæm", null))
    }

    @Test
    fun noVowelsMeansNoStress() {
        assertEquals("m", PhonemeSet.applyStress("m", 2.0))
    }

    @Test
    fun stressWeightCountsDiphthongsDouble() {
        // I and W are diphthongs, m and s are single phonemes
        assertEquals(7, PhonemeSet.stressWeight("ˈImWs"))
        assertEquals(0, PhonemeSet.stressWeight(null))
    }
}
