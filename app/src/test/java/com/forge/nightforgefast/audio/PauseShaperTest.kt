package com.forge.nightforgefast.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/**
 * Pause normalisation: trim the model's ~0.3 s lead-in / ~0.5 s tail to a short
 * head plus a punctuation-sized gap, without touching the speech itself.
 */
class PauseShaperTest {

    private val sr = 24_000

    private fun ms(v: Int): Int = v * sr / 1000

    private fun assertInt(expected: Int, actual: Int, tol: Int = 0, msg: String = "") {
        assertTrue("$msg expected $expected ± $tol but was $actual", abs(expected - actual) <= tol)
    }

    /** 300 ms silence + 500 ms tone + 500 ms silence, like a real model output. */
    private fun utterance(): FloatArray {
        val lead = ms(300)
        val tone = ms(500)
        val trail = ms(500)
        val out = FloatArray(lead + tone + trail)
        for (i in 0 until tone) {
            out[lead + i] = (0.4 * sin(2 * PI * 220.0 * i / sr)).toFloat()
        }
        return out
    }

    private fun firstAudible(a: FloatArray): Int = a.indexOfFirst { abs(it) > 0.008f }
    private fun lastAudible(a: FloatArray): Int = a.indexOfLast { abs(it) > 0.008f }

    @Test
    fun pauseFollowsTerminalPunctuation() {
        assertEquals(PauseShaper.SENTENCE_MS, PauseShaper.pauseAfterMs("He left."))
        assertEquals(PauseShaper.SENTENCE_MS, PauseShaper.pauseAfterMs("Are you sure?"))
        assertEquals(PauseShaper.SENTENCE_MS, PauseShaper.pauseAfterMs("Watch out!"))
        assertEquals(PauseShaper.ELLIPSIS_MS, PauseShaper.pauseAfterMs("Wait…"))
        assertEquals(PauseShaper.SENTENCE_MS, PauseShaper.pauseAfterMs("She said \"Go.\""))
        assertEquals(PauseShaper.SENTENCE_MS, PauseShaper.pauseAfterMs("(It was late.)"))
        assertEquals(PauseShaper.SEMICOLON_MS, PauseShaper.pauseAfterMs("one; two;"))
        assertEquals(PauseShaper.COLON_MS, PauseShaper.pauseAfterMs("Motto:"))
        assertEquals(PauseShaper.DASH_MS, PauseShaper.pauseAfterMs("wait —"))
        assertEquals(PauseShaper.COMMA_MS, PauseShaper.pauseAfterMs("first,"))
        assertEquals(PauseShaper.DEFAULT_MS, PauseShaper.pauseAfterMs("mid-sentence"))
        assertEquals(PauseShaper.DEFAULT_MS, PauseShaper.pauseAfterMs("Mr."))
        assertEquals(PauseShaper.DEFAULT_MS, PauseShaper.pauseAfterMs("see the U.S."))
        assertEquals(PauseShaper.DEFAULT_MS, PauseShaper.pauseAfterMs(""))
    }

    @Test
    fun trimsLeadInToHeadAndTailToPunctuationPause() {
        val input = utterance()
        val shaped = PauseShaper.shape(input, sr, "Hello.")
        // first audible sample sits after exactly HEAD_MS of lead
        assertInt(PauseShaper.HEAD_MS, firstAudible(shaped) * 1000 / sr, 1)
        // tail after last audible sample = pause - HEAD (the next piece brings HEAD)
        val tailMs = (shaped.size - 1 - lastAudible(shaped)) * 1000 / sr
        assertInt(PauseShaper.SENTENCE_MS - PauseShaper.HEAD_MS, tailMs, 2)
        // total length = speech length + pause
        val speech = lastAudible(input) - firstAudible(input) + 1
        assertInt(speech + ms(PauseShaper.SENTENCE_MS), shaped.size, 4)
    }

    @Test
    fun speechSamplesAreUntouched() {
        val input = utterance()
        val shaped = PauseShaper.shape(input, sr, "Hello.")
        val inFirst = firstAudible(input)
        val outFirst = firstAudible(shaped)
        for (i in 0 until (lastAudible(input) - inFirst)) {
            assertEquals("sample $i", input[inFirst + i], shaped[outFirst + i], 1e-6f)
        }
    }

    @Test
    fun punctuationChangesTheGap() {
        fun tailMs(text: String): Int {
            val s = PauseShaper.shape(utterance(), sr, text)
            return (s.size - 1 - lastAudible(s)) * 1000 / sr
        }
        val sentence = tailMs("Done.")
        val semi = tailMs("Done;")
        val comma = tailMs("Done,")
        val none = tailMs("Done")
        assertInt(PauseShaper.SENTENCE_MS - PauseShaper.HEAD_MS, sentence, 2)
        assertInt(PauseShaper.SEMICOLON_MS - PauseShaper.HEAD_MS, semi, 2)
        assertInt(PauseShaper.COMMA_MS - PauseShaper.HEAD_MS, comma, 2)
        assertInt(PauseShaper.DEFAULT_MS - PauseShaper.HEAD_MS, none, 2)
        assertTrue("sentence pause is longest", sentence > semi && semi > comma && comma > none)
    }

    @Test
    fun consecutivePiecesLeaveTheRequestedGap() {
        val a = PauseShaper.shape(utterance(), sr, "First sentence.")
        val b = PauseShaper.shape(utterance(), sr, "Second sentence.")
        // gap between last audible of A and first audible of B
        val gapSamples = (a.size - 1 - lastAudible(a)) + firstAudible(b)
        assertInt(PauseShaper.SENTENCE_MS, gapSamples * 1000 / sr, 2)
    }

    @Test
    fun noClickAtCutEdges() {
        val shaped = PauseShaper.shape(utterance(), sr, "Hello.")
        val maxStep = 0.2f
        for (i in 1 until shaped.size) {
            assertTrue("jump at $i", abs(shaped[i] - shaped[i - 1]) <= maxStep)
        }
        // starts and ends in silence
        assertEquals(0f, shaped[0], 0f)
        assertEquals(0f, shaped[shaped.size - 1], 0f)
    }

    @Test
    fun speechAtSampleZeroIsNotFaded() {
        val tone = FloatArray(ms(200)) { i -> (0.4 * sin(2 * PI * 220.0 * i / sr)).toFloat() }
        val shaped = PauseShaper.shape(tone, sr, "Hi.")
        val head = ms(PauseShaper.HEAD_MS)
        val preSilence = head - firstAudible(tone)
        // the tone begins right after the inserted head, unfaded (leadKept is 0 here)
        for (i in 0 until 200) {
            assertEquals(tone[i], shaped[preSilence + i], 1e-6f)
        }
    }

    @Test
    fun silentUtteranceIsReturnedUnchanged() {
        val silence = FloatArray(ms(400))
        assertSame(silence, PauseShaper.shape(silence, sr, "Hello."))
    }

    @Test
    fun shortBurstsAreHandled() {
        val burst = FloatArray(ms(10)) { 0.3f }
        val shaped = PauseShaper.shape(burst, sr, "Hi.")
        assertTrue(shaped.isNotEmpty())
        assertTrue(shaped.all { it.isFinite() })
        assertInt(PauseShaper.HEAD_MS, firstAudible(shaped) * 1000 / sr, 1)
    }
}
