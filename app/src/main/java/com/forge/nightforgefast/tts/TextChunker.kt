package com.forge.nightforgefast.tts

/**
 * Pure (no Android, no ONNX) word-boundary chunking for the TTS input cap.
 *
 * Used for both phoneme strings (cap 510 phonemes) and plain book text. Chunks
 * never exceed [chunk]'s `maxLen`; a single word longer than `maxLen` is hard
 * split. Whitespace runs are normalized to one space, so for input whose words
 * all fit, `chunks.joinToString(" ")` equals the normalized input.
 */
object TextChunker {

    private val WHITESPACE = Regex("\\s+")

    /**
     * Splits [text] into chunks of at most [maxLen] characters, preferring word
     * boundaries. Returns an empty list for blank input.
     */
    fun chunk(text: String, maxLen: Int): List<String> {
        require(maxLen > 0) { "maxLen must be positive, was $maxLen" }
        val normalized = text.trim().replace(WHITESPACE, " ")
        if (normalized.isEmpty()) return emptyList()

        val chunks = ArrayList<String>()
        val current = StringBuilder()
        for (word in normalized.split(' ')) {
            if (word.isEmpty()) continue
            if (current.isNotEmpty()) {
                if (current.length + 1 + word.length <= maxLen) {
                    current.append(' ').append(word)
                    continue
                }
                chunks.add(current.toString())
                current.setLength(0)
            }
            if (word.length <= maxLen) {
                current.append(word)
            } else {
                var start = 0
                while (word.length - start > maxLen) {
                    chunks.add(word.substring(start, start + maxLen))
                    start += maxLen
                }
                current.append(word, start, word.length)
            }
        }
        if (current.isNotEmpty()) chunks.add(current.toString())
        return chunks
    }
}
