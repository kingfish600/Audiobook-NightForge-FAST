package com.forge.nightforgefast.g2p

/**
 * One token of the phonemization pipeline, ported from misaki's `MToken`.
 *
 * A token carries its surface [text], the POS [tag] the lexicon rules consult,
 * the [whitespace] that followed it in the source, and the [phonemes] resolved
 * for it ([phonemes] == null means "not resolved yet", "" means "silent").
 */
internal data class MjToken(
    val text: String,
    val tag: String,
    val whitespace: String = "",
    val phonemes: String? = null,
    val isHead: Boolean = true,
    val stress: Double? = null,
    val currency: String? = null,
    val numFlags: String = "",
    val prespace: Boolean = false,
    val alias: String? = null,
    val rating: Int? = null,
)

/** Context carried right-to-left through the pipeline (misaki's `TokenContext`). */
internal data class TokenContext(
    val futureVowel: Boolean? = null,
    val futureTo: Boolean = false,
)

/**
 * Joins a run of tokens into one (misaki's `merge_tokens`): text and
 * whitespace are concatenated, the tag of the most "word-like" token wins and
 * phonemes are separated by a space when the next token was spaced.
 */
internal fun mergeTokens(tokens: List<MjToken>, unk: String? = null): MjToken {
    val stresses = tokens.mapNotNull { it.stress }.toSet()
    val currencies = tokens.mapNotNull { it.currency }
    val ratings = tokens.mapNotNull { it.rating }
    val phonemes: String? = if (unk == null) {
        null
    } else {
        val sb = StringBuilder()
        for (tk in tokens) {
            if (tk.prespace && sb.isNotEmpty() && !sb.last().isWhitespace() && !tk.phonemes.isNullOrEmpty()) {
                sb.append(' ')
            }
            sb.append(if (tk.phonemes == null) unk else tk.phonemes)
        }
        sb.toString()
    }
    return MjToken(
        text = tokens.dropLast(1).joinToString("") { it.text + it.whitespace } + tokens.last().text,
        tag = tokens.maxByOrNull { tk ->
            tk.text.fold(0) { acc, c -> acc + if (c == c.lowercaseChar()) 1 else 2 }
        }!!.tag,
        whitespace = tokens.last().whitespace,
        phonemes = phonemes,
        isHead = tokens.first().isHead,
        stress = stresses.singleOrNull(),
        currency = currencies.maxOrNull(),
        numFlags = tokens.flatMap { it.numFlags.toList() }.sorted().distinct().joinToString(""),
        prespace = tokens.first().prespace,
        rating = if (ratings.size == tokens.size) ratings.minOrNull() else null,
    )
}
