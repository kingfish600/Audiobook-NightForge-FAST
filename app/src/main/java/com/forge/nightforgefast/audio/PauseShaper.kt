package com.forge.nightforgefast.audio

import com.forge.nightforgefast.util.TextOps
import kotlin.math.abs

/**
 * Normalises the dead air the model puts around every utterance and replaces it
 * with a pause sized to the punctuation that ends the text.
 *
 * Paradee emits roughly 0.3 s of near-silence before speech and 0.5 s after it
 * on every call. Joined sentence-by-sentence (live listening, forged chunk
 * boundaries) that alone makes a ~0.8 s gap whatever the punctuation is. This
 * trims the lead-in to a short head and inserts a deterministic tail so a full
 * stop gets a sentence pause, a comma/colon/dash a shorter one, and a
 * continuation cut out of a long sentence stays tight.
 *
 * The head of every shaped piece is [HEAD_MS]; the tail makes the total gap to
 * the next piece's speech exactly `pauseAfterMs(text)` (because the next piece
 * contributes its [HEAD_MS] lead before its first audible sample).
 *
 * Pure Kotlin, no Android dependencies, so it is unit-testable on the JVM.
 */
object PauseShaper {

    /** Silence kept before the first audible sample. */
    const val HEAD_MS: Int = 40

    /** Gap after a sentence-ending punctuation mark. */
    const val SENTENCE_MS: Int = 400

    /** Gap after an ellipsis. */
    const val ELLIPSIS_MS: Int = 450

    const val SEMICOLON_MS: Int = 280
    const val COLON_MS: Int = 260
    const val DASH_MS: Int = 200
    const val COMMA_MS: Int = 140

    /** Gap after a chunk that ends without punctuation (hard-split continuation). */
    const val DEFAULT_MS: Int = 120

    /** Audio kept just before/after the audible region so edges are not hard cut. */
    private const val PRE_ROLL_MS: Int = 25
    private const val POST_ROLL_MS: Int = 25

    /** Fade applied at the cut edges (inside the quiet pre/post-roll). */
    private const val FADE_MS: Int = 10

    /** Amplitude above which a sample counts as audible speech. */
    private const val AUDIBLE: Float = 0.008f

    private const val CLOSERS = "\"'”’»›」』)]}"

    /**
     * Gap between the end of [text]'s speech and the start of the next
     * utterance's speech, in milliseconds. Sentence ends (`. ! ? … 。 ！ ？ । ؟`)
     * get the long pause; trailing quotes/brackets are looked through; a dot
     * after an abbreviation ("Mr.", "U.S.") is not a sentence end.
     */
    fun pauseAfterMs(text: String): Int {
        val t = text.trimEnd()
        var end = t.length - 1
        while (end >= 0 && t[end] in CLOSERS) end--
        if (end < 0) return DEFAULT_MS
        return when (t[end]) {
            '…' -> ELLIPSIS_MS
            '.', '!', '?', '。', '！', '？', '।', '؟' ->
                if (t[end] == '.' && !TextOps.endsSentence(t)) DEFAULT_MS else SENTENCE_MS
            ';', '；', '؛' -> SEMICOLON_MS
            ':', '：' -> COLON_MS
            '—', '–' -> DASH_MS
            ',', '，', '、', '،' -> COMMA_MS
            else -> DEFAULT_MS
        }
    }

    /**
     * Returns a copy of [pcm] with the leading silence trimmed to [HEAD_MS] and
     * the trailing silence replaced by the pause for [text] (minus the head, so
     * the next shaped piece completes the gap). [pcm] is returned unchanged when
     * it has no audible part.
     */
    fun shape(pcm: FloatArray, sampleRate: Int, text: String): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0) return pcm
        val n = pcm.size
        var first = 0
        while (first < n && abs(pcm[first]) <= AUDIBLE) first++
        if (first >= n) return pcm
        var last = n - 1
        while (last > first && abs(pcm[last]) <= AUDIBLE) last--

        val preRoll = samples(PRE_ROLL_MS, sampleRate)
        val postRoll = samples(POST_ROLL_MS, sampleRate)
        val head = samples(HEAD_MS, sampleRate)
        val pause = samples(pauseAfterMs(text), sampleRate)
        if (pause <= 0) return pcm

        val srcStart = (first - preRoll).coerceAtLeast(0)
        val srcEnd = (last + postRoll + 1).coerceAtMost(n)
        val leadKept = first - srcStart
        val tailKept = srcEnd - 1 - last
        val preSilence = (head - leadKept).coerceAtLeast(0)
        val postSilence = (pause - head - tailKept).coerceAtLeast(0)
        val contentLen = srcEnd - srcStart

        val out = FloatArray(preSilence + contentLen + postSilence)
        pcm.copyInto(out, preSilence, srcStart, srcEnd)

        // Fades only ever touch the quiet pre/post-roll, never the speech itself
        // (if speech really starts at sample 0 there is no lead to fade into).
        val fadeIn = samples(FADE_MS, sampleRate).coerceAtMost(leadKept)
        for (i in 0 until fadeIn) {
            out[preSilence + i] *= i.toFloat() / fadeIn
        }
        val fadeOut = samples(FADE_MS, sampleRate).coerceAtMost(tailKept)
        for (i in 0 until fadeOut) {
            out[preSilence + contentLen - 1 - i] *= i.toFloat() / fadeOut
        }
        return out
    }

    private fun samples(ms: Int, sampleRate: Int): Int = ms * sampleRate / 1000
}
