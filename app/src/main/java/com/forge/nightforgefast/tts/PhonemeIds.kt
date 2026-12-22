package com.forge.nightforgefast.tts

/**
 * Pure (no Android, no ONNX) phoneme-string -> model token id encoding.
 *
 * Paradee takes `input_ids` of shape `[1, T]` with `T <= 512`: a padding
 * token 0 on both ends and at most 510 phoneme ids in between. Every phoneme is
 * one Unicode code point from the vocabulary in `assets/paradee/config.json`;
 * characters outside the vocabulary are dropped.
 */
object PhonemeIds {

    /** Padding / boundary token the model expects at both ends. */
    const val PAD_ID: Long = 0L

    /** Hard cap on phoneme ids between the two pad tokens (512 - 2 pads). */
    const val MAX_PHONEMES: Int = 510

    /** Maximum `input_ids` length accepted by the graph. */
    const val MAX_TOKENS: Int = 512

    /**
     * Drops characters outside [vocab] and normalizes any whitespace run to a
     * single space, trimming the ends. The result is what should be chunked
     * before encoding.
     */
    fun sanitize(phonemes: CharSequence, vocab: Map<Char, Int>): String {
        val out = StringBuilder(phonemes.length)
        var pendingSpace = false
        for (c in phonemes) {
            if (c.isWhitespace()) {
                pendingSpace = out.isNotEmpty()
                continue
            }
            if (c !in vocab) continue
            if (pendingSpace) {
                out.append(' ')
                pendingSpace = false
            }
            out.append(c)
        }
        return out.toString()
    }

    /**
     * Encodes [phonemes] as `[0] + vocab ids + [0]`, dropping unknown characters
     * and truncating to [maxPhonemes] phoneme ids. An empty string encodes to
     * `[0, 0]`.
     */
    fun encode(
        phonemes: CharSequence,
        vocab: Map<Char, Int>,
        maxPhonemes: Int = MAX_PHONEMES,
    ): LongArray {
        require(maxPhonemes > 0) { "maxPhonemes must be positive, was $maxPhonemes" }
        val ids = ArrayList<Long>(minOf(phonemes.length, maxPhonemes) + 2)
        ids.add(PAD_ID)
        var phonemeCount = 0
        for (c in phonemes) {
            if (phonemeCount >= maxPhonemes) break
            val id = vocab[c] ?: continue
            ids.add(id.toLong())
            phonemeCount++
        }
        ids.add(PAD_ID)
        return ids.toLongArray()
    }
}
