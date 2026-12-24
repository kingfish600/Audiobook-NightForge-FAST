package com.forge.nightforgefast.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The sentence-start pitch easing is a pure DSP transform: it must lower the
 * pitch of the onset by the requested amount, leave the rest of the utterance
 * bit-identical, preserve duration and volume, and never introduce a click.
 */
class ProsodyShaperTest {

    private val sr = 24_000

    private fun sine(freq: Double, seconds: Double, amplitude: Double = 0.5f.toDouble()): FloatArray =
        FloatArray((seconds * sr).toInt()) { i -> (amplitude * sin(2 * PI * freq * i / sr)).toFloat() }

    /** Frequency from positive-going zero crossings inside [t0, t1] seconds. */
    private fun frequency(buf: FloatArray, t0: Double, t1: Double): Double {
        val i0 = (t0 * sr).toInt().coerceAtLeast(1)
        val i1 = (t1 * sr).toInt().coerceAtMost(buf.size - 1)
        var first = -1.0
        var last = -1.0
        var count = 0
        for (i in i0..i1) {
            val a = buf[i - 1]
            val b = buf[i]
            if (a <= 0f && b > 0f) {
                val t = ((i - 1) + (-a / (b - a))).toDouble() / sr
                if (count == 0) first = t
                last = t
                count++
            }
        }
        return if (count < 2) Double.NaN else (count - 1) / (last - first)
    }

    @Test
    fun onsetPitchIsLoweredByTheRequestedAmount() {
        val original = sine(200.0, 0.6)
        val shaped = ProsodyShaper.easeStart(original, sr, 1.5f)
        val early = frequency(shaped, 0.02, 0.13)
        val late = frequency(shaped, 0.35, 0.55)
        val expected = 200.0 * Math.pow(2.0, -1.5 / 12.0)
        assertEquals("onset frequency should be ~1.5 semitones lower", expected, early, 6.0)
        assertEquals("later audio keeps its original pitch", 200.0, late, 3.0)
    }

    @Test
    fun twoSemitonesLowersByAboutElevenPercent() {
        val original = sine(120.0, 0.6)
        val shaped = ProsodyShaper.easeStart(original, sr, 2f)
        val ratio = frequency(shaped, 0.03, 0.14) / frequency(shaped, 0.35, 0.55)
        assertEquals(0.891, ratio, 0.03)
    }

    @Test
    fun durationIsUnchanged() {
        val original = sine(200.0, 0.5)
        val shaped = ProsodyShaper.easeStart(original, sr, 1.5f)
        assertEquals(original.size, shaped.size)
    }

    @Test
    fun samplesAfterTheRampAreBitIdentical() {
        val original = sine(180.0, 0.6)
        val shaped = ProsodyShaper.easeStart(original, sr, 2f)
        val region = ProsodyShaper.shapedSampleCount(sr)
        assertEquals((160 + 70) * sr / 1000, region)
        for (i in region until original.size) {
            assertEquals("sample $i after the ramp must be untouched", original[i], shaped[i], 0f)
        }
    }

    @Test
    fun offOrZeroIsANoOp() {
        val original = sine(200.0, 0.3)
        val shaped = ProsodyShaper.easeStart(original, sr, 0f)
        assertTrue("zero semitones returns the input unchanged", shaped === original)
    }

    @Test
    fun noClickAtTheEndOfTheRamp() {
        val original = sine(200.0, 0.4)
        val shaped = ProsodyShaper.easeStart(original, sr, 1.5f)
        val region = ProsodyShaper.shapedSampleCount(sr)
        val rawMaxStep = (1 until original.size).maxOf { abs(original[it] - original[it - 1]) }
        // Around the boundary where shaped audio meets the original.
        for (i in (region - 400) until (region + 400).coerceAtMost(shaped.size)) {
            val step = abs(shaped[i] - shaped[i - 1])
            assertTrue("step $step at $i should not exceed the signal's own max slope", step <= rawMaxStep * 1.5f + 1e-4f)
        }
    }

    @Test
    fun loudnessIsPreserved() {
        val original = sine(200.0, 0.5)
        val shaped = ProsodyShaper.easeStart(original, sr, 1.5f)
        fun rms(a: FloatArray, from: Int, to: Int): Double {
            var s = 0.0
            for (i in from until to) s += a[i].toDouble() * a[i]
            return sqrt(s / (to - from))
        }
        val raw = rms(original, 480, 3_120)
        val shapedRms = rms(shaped, 480, 3_120)
        assertEquals("onset RMS should be about the same", raw, shapedRms, 0.03)
    }

    @Test
    fun outputStaysBoundedAndFinite() {
        val noisy = FloatArray(4_000) { i -> (sin(i * 0.17) * 0.4 + sin(i * 0.031) * 0.3).toFloat() }
        val shaped = ProsodyShaper.easeStart(noisy, sr, 3f)
        assertTrue(shaped.all { it.isFinite() && abs(it) < 2f })
    }

    @Test
    fun shortUtteranceIsHandledWithoutCrashing() {
        val tiny = FloatArray(64) { 0.1f }
        val shaped = ProsodyShaper.easeStart(tiny, sr, 1.5f)
        assertEquals(tiny.size, shaped.size)
        assertTrue(shaped.all { it.isFinite() })
    }

    @Test
    fun speechStartSkipsLeadingSilence() {
        // Paradee prepends ~300 ms of near-silence to each utterance.
        val lead = sr * 300 / 1000
        val voiced = FloatArray(sr) { i -> (0.3 * sin(2 * PI * 200.0 * i / sr)).toFloat() }
        val withLead = FloatArray(lead + voiced.size).also {
            voiced.copyInto(it, lead)
        }
        val start = ProsodyShaper.speechStart(withLead, sr)
        // first loud sample at ~lead, minus 10 ms pre-roll
        assertTrue("start=$start expected near ${lead - sr * 10 / 1000}", abs(start - (lead - sr * 10 / 1000)) <= 48)
        // a signal that begins loud has no leading silence to skip
        assertEquals(0, ProsodyShaper.speechStart(voiced, sr))
    }

    @Test
    fun easingAfterLeadingSilenceLowersTheFirstSpeech() {
        // 300 ms silence + 200 Hz speech, like a real model utterance.
        val lead = sr * 300 / 1000
        val speech = sine(200.0, 0.7)
        val withLead = FloatArray(lead + speech.size).also { speech.copyInto(it, lead) }
        val shaped = ProsodyShaper.easeStart(withLead, sr, 1.5f)
        // speech onset (at ~300 ms) must now be ~1.5 semitones lower...
        val early = frequency(shaped, 0.33, 0.43)
        assertEquals("speech onset should be lowered", 200.0 * Math.pow(2.0, -1.5 / 12.0), early, 7.0)
        // ...and speech later on keeps its original pitch.
        val late = frequency(shaped, 0.75, 0.95)
        assertEquals(200.0, late, 4.0)
        // leading silence is untouched
        for (i in 0 until lead - sr * 20 / 1000) {
            assertEquals(withLead[i], shaped[i], 0f)
        }
        // everything after the shaped speech region is untouched
        val regionEnd = lead - sr * 10 / 1000 + ProsodyShaper.shapedSampleCount(sr)
        for (i in (regionEnd + 200) until withLead.size) {
            assertEquals("sample $i after the shaped region", withLead[i], shaped[i], 0f)
        }
    }

    @Test
    fun explicitStartSampleIsRespected() {
        val tone = sine(200.0, 0.8)
        val at = sr * 200 / 1000
        val shaped = ProsodyShaper.easeStart(tone, sr, 1.5f, startSample = at)
        // before the requested start the samples are identical
        for (i in 0 until at) assertEquals(tone[i], shaped[i], 0f)
        val early = frequency(shaped, 0.23, 0.33)
        assertEquals("onset after explicit start should be lowered", 200.0 * Math.pow(2.0, -1.5 / 12.0), early, 7.0)
    }

    @Test
    fun emptyInputStaysEmpty() {
        assertTrue(ProsodyShaper.easeStart(FloatArray(0), sr, 1.5f).isEmpty())
    }
}
