package com.forge.nightforgefast.audio

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Post-processing for the "every sentence starts with a rising inflection" artefact.
 *
 * Paradee is called once per sentence (live listening) or once per text chunk
 * (forging), so every call starts from the model's average utterance onset and
 * listeners hear the same small rise at the start of every sentence, then a fall
 * at the end. The model has no conditioning input, so the workaround suggested
 * by an r/tts listener (oddadmix-real) is applied in the audio domain here:
 * the first [ONSET_MS] of each synthesized utterance is pitch-shifted down by
 * [semitones] (a "global offset"), then the pitch slides back to normal over
 * [RAMP_MS].
 *
 * Implementation: an overlap-add granular pitch shifter on the attack only.
 * Each frame is resampled (read slower -> lower pitch) around its own centre so
 * timing is preserved, its overlap with what is already in the buffer is
 * aligned by normalised cross-correlation (so grains reinforce instead of
 * cancelling), and the end of the ramp cross-fades back to the bit-identical
 * original. Samples outside the shaped region are never touched.
 *
 * Paradee also prepends roughly 300 ms of silence to every utterance, so the
 * shape is anchored at the first audible sample ([speechStart]) rather than at
 * index 0 - easing silence would be inaudible.
 *
 * Pure Kotlin, no Android dependencies, so it is unit-testable on the JVM.
 */
object ProsodyShaper {

    /** Default down-shift applied to the start of every sentence. */
    const val DEFAULT_SEMITONES: Float = 1.5f

    /** Slider maximum in Settings. */
    const val MAX_SEMITONES: Float = 3f

    /** Time over which the onset is held down. */
    const val ONSET_MS: Int = 160

    /** Time over which the pitch slides back to normal after the onset. */
    const val RAMP_MS: Int = 70

    /** Overlap-add grain length; hop is half of it. */
    private const val FRAME_MS: Int = 40

    /** How far (ms) a grain may slide to line up with the previous grain. */
    private const val ALIGN_MS: Int = 3

    /** Cross-fade back to the untouched signal over the end of the ramp. */
    private const val CROSSFADE_MS: Int = 40

    /** Samples of audio that are modified by the shaper for a given rate. */
    fun shapedSampleCount(sampleRate: Int): Int =
        (ONSET_MS + RAMP_MS) * sampleRate / 1000

    /** Amplitude that counts as the start of audible speech. */
    private const val ONSET_THRESHOLD: Float = 0.008f

    /** Audio just before the first audible sample kept in the shaped region. */
    private const val PRE_ROLL_MS: Int = 10

    /**
     * Index of the first audible sample, pulled back by a short pre-roll so the
     * attack is included. Returns 0 when the utterance starts loud (or is silent
     * throughout), which keeps the shaper anchored at the start for signals
     * without leading silence.
     */
    fun speechStart(
        pcm: FloatArray,
        sampleRate: Int,
        threshold: Float = ONSET_THRESHOLD,
        preRollMs: Int = PRE_ROLL_MS,
    ): Int {
        if (pcm.isEmpty()) return 0
        var i = 0
        while (i < pcm.size && kotlin.math.abs(pcm[i]) <= threshold) i++
        if (i >= pcm.size) return 0
        val preRoll = preRollMs * sampleRate / 1000
        return (i - preRoll).coerceAtLeast(0)
    }

    /**
     * Returns a copy of [pcm] whose first `160 + 70` ms of speech are
     * pitch-shifted: down [semitones] for the first 160 ms, then sliding back
     * to the original pitch over 70 ms. Everything outside that shaped region is
     * identical to [pcm].
     *
     * [startSample] is the first sample of the shaped region; the default (-1)
     * anchors it at [speechStart] so the model's leading silence is skipped.
     * A [semitones] of 0 (or less) returns [pcm] unchanged.
     */
    fun easeStart(
        pcm: FloatArray,
        sampleRate: Int,
        semitones: Float = DEFAULT_SEMITONES,
        startSample: Int = -1,
    ): FloatArray {
        if (pcm.isEmpty() || sampleRate <= 0 || semitones <= 0f || semitones.isNaN()) return pcm
        val n = pcm.size
        val start = (if (startSample < 0) speechStart(pcm, sampleRate) else startSample).coerceIn(0, n)
        val available = n - start
        val onset = samples(ONSET_MS, sampleRate).coerceAtMost(available)
        val ramp = samples(RAMP_MS, sampleRate).coerceAtMost(available - onset)
        val region = onset + ramp
        if (region <= 0) return pcm

        val frame = samples(FRAME_MS, sampleRate).coerceAtLeast(16) and 1.inv() // even
        val hop = frame / 2
        val align = samples(ALIGN_MS, sampleRate)
        val hann = FloatArray(frame) { k ->
            (0.5 - 0.5 * cos(2.0 * PI * k / (frame - 1))).toFloat()
        }

        val acc = FloatArray(region)
        val weights = FloatArray(region)

        var center = hop
        while (center - hop < region) {
            val tMs = center * 1000.0 / sampleRate
            val down = when {
                tMs <= ONSET_MS -> semitones.toDouble()
                tMs >= ONSET_MS + RAMP_MS -> 0.0
                else -> semitones * (1.0 - (tMs - ONSET_MS) / RAMP_MS)
            }
            // Input samples consumed per output sample. < 1 reads slower -> lower pitch.
            val step = 2.0.pow(-down / 12.0)

            // Line this grain's leading overlap up with what is already in the
            // buffer so overlapping grains add instead of partially cancelling.
            var bestDelta = 0
            if (center > hop) {
                var bestScore = Double.NEGATIVE_INFINITY
                for (delta in -align..align) {
                    var dot = 0.0
                    var energyA = 0.0
                    var energyB = 0.0
                    for (k in 0 until hop) {
                        val i = center - hop + k
                        if (i >= region) break
                        val src = start + center + delta + ((k - hop) * step).toInt()
                        if (src !in 0 until n) continue
                        val a = pcm[src] * hann[k]
                        val b = acc[i]
                        dot += a.toDouble() * b
                        energyA += a.toDouble() * a
                        energyB += b.toDouble() * b
                    }
                    val score = if (energyA > 1e-9 && energyB > 1e-9) {
                        dot / sqrt(energyA * energyB)
                    } else {
                        0.0
                    }
                    if (score > bestScore) {
                        bestScore = score
                        bestDelta = delta
                    }
                }
            }

            for (k in 0 until frame) {
                val i = center - hop + k
                if (i !in 0 until region) continue
                val src = start + center + bestDelta + ((k - hop) * step).toInt()
                if (src !in 0 until n) continue
                val w = hann[k]
                acc[i] += pcm[src] * w
                weights[i] += w
            }
            center += hop
        }

        val out = pcm.copyOf()
        val fade = samples(CROSSFADE_MS, sampleRate).coerceAtMost(region)
        val fadeStart = region - fade
        for (i in 0 until region) {
            val w = weights[i]
            if (w <= 1e-4f) continue
            val shaped = acc[i] / w
            val blend = if (fade <= 0 || i < fadeStart) {
                0f
            } else {
                val s = ((i - fadeStart + 1).toFloat() / fade).coerceIn(0f, 1f)
                s * s * (3f - 2f * s) // smoothstep: 0 = shaped, 1 = original
            }
            out[start + i] = shaped * (1f - blend) + pcm[start + i] * blend
        }
        return out
    }

    private fun samples(ms: Int, sampleRate: Int): Int = ms * sampleRate / 1000
}
