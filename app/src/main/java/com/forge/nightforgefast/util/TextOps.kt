package com.forge.nightforgefast.util

/**
 * Pure-JVM text utilities shared by the ebook parsers and the TTS chunker.
 * No Android dependencies here so they are unit-testable.
 */
object TextOps {

    /** Split raw text into paragraphs on blank-line or single-newline boundaries. */
    fun paragraphs(text: String): List<String> =
        text.replace("\r\n", "\n").replace('\r', '\n')
            .split(Regex("\n\\s*\n|\n"))
            .map { it.trim() }
            .filter { it.isNotEmpty() }

    // Terminal punctuation, optionally followed by closing quotes/brackets, then
    // whitespace. Without the closers, `." She said` / `.) Next` never split, so
    // quoted dialogue swallowed the following sentence into one breathless chunk.
    // (Java lookbehind needs bounded repetition: {0,3} closers covers `."`, `.)"`, `!"`.)
    private val SENTENCE_BOUNDARY = Regex("(?<=[.!?…。！？][\"”'’)\\]]{0,3})\\s+")

    /** A string ending in a dotted run of single letters: "U.S.", "e.g.", "Ph.D.", "a.m.". */
    private val DOTTED_INITIALS = Regex("(?:[A-Za-z]\\.){2,}$")

    /** A lone capital initial, as in "J. R. R. Tolkien". */
    private val SINGLE_INITIAL = Regex("(?:^|\\s)[A-Z]\\.$")

    private val LAST_WORD = Regex("[\\s(\\[\"']")

    /**
     * Words that end in a full stop without ending a sentence. Splitting after one of these puts
     * a chunk boundary inside a name or a title, which the ear hears as a pause in the wrong
     * place: "Mr. | Smith went to Washington" instead of "Mr. Smith went to Washington".
     */
    private val ABBREVIATIONS = setOf(
        "mr", "mrs", "ms", "dr", "prof", "rev", "hon", "st", "jr", "sr", "no", "vs",
        "etc", "fig", "figs", "ch", "vol", "pp", "ed", "eds", "al", "inc", "ltd", "co",
        "gen", "col", "sgt", "capt", "lt", "cmdr", "adm", "gov", "sen", "rep", "pres",
        "jan", "feb", "mar", "apr", "jun", "jul", "aug", "sep", "sept", "oct", "nov", "dec",
        "mon", "tue", "wed", "thu", "fri", "sat", "sun",
    )

    /** True when [s] ends somewhere that should NOT be treated as a sentence end. */
    internal fun endsWithAbbreviation(s: String): Boolean {
        val t = s.trimEnd()
        if (!t.endsWith(".")) return false
        if (DOTTED_INITIALS.containsMatchIn(t)) return true
        if (SINGLE_INITIAL.containsMatchIn(t)) return true
        val word = t.dropLast(1).split(LAST_WORD).last()
        return word.lowercase() in ABBREVIATIONS
    }

    /**
     * Split into sentences, keeping terminal punctuation attached.
     *
     * A split after "Mr." / "Dr." / "U.S." / "J." is not a sentence end, so those pieces are
     * joined again. Erring this way is the safe direction: merging two real sentences only
     * delays a boundary, whereas splitting at an abbreviation inserts an audible pause into a
     * name. [packSentences] still enforces the maximum length either way, so an over-merged
     * pair is split later rather than mis-paused here.
     */
    fun sentences(text: String): List<String> {
        val out = ArrayList<String>()
        // Flush at paragraph breaks too: dialogue lines without terminal
        // punctuation ("—Where?\n—Home.") used to merge across the break into the
        // next paragraph's sentence, burying a real pause. Within a paragraph the
        // existing rules apply unchanged.
        val normalized = text.replace("\r\n", "\n").replace('\r', '\n')
        for (paragraph in normalized.split(Regex("\n\\s*\n"))) {
            val parts = SENTENCE_BOUNDARY.split(paragraph.trim())
            val pending = StringBuilder()
            for (part in parts) {
                val piece = part.trim()
                if (piece.isEmpty()) continue
                if (pending.isNotEmpty()) pending.append(' ')
                pending.append(piece)
                if (endsWithAbbreviation(pending.toString())) continue
                out.add(pending.toString().trim())
                pending.setLength(0)
            }
            // A trailing abbreviation ("...and so on, etc.") must not be dropped.
            if (pending.isNotBlank()) out.add(pending.toString().trim())
        }
        return out
    }

    /**
     * True when [text] ends at a real sentence end: terminal punctuation
     * (optionally followed by closing quotes/brackets) and not an abbreviation
     * like "Mr." or "U.S.".
     *
     * The conversion worker uses this to decide whether the next chunk starts a
     * new sentence (and so gets the sentence-start pitch easing) or is merely a
     * hard-split continuation of one very long sentence.
     */
    fun endsSentence(text: String): Boolean {
        val t = text.trimEnd()
        var i = t.length - 1
        while (i >= 0 && t[i] in "\"'”’)]»") i--
        if (i < 0 || t[i] !in ".!?…。！？") return false
        return !endsWithAbbreviation(t)
    }

    /**
     * Pack sentences into pieces of at most [maxLen] characters.
     * Oversized sentences are hard-split at word boundaries.
     */
    fun packSentences(sentences: List<String>, maxLen: Int): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (s in sentences) {
            if (s.length > maxLen) {
                if (cur.isNotBlank()) { out += cur.toString().trim(); cur.setLength(0) }
                out += hardSplit(s, maxLen)
            } else if (cur.length + s.length + 1 > maxLen) {
                if (cur.isNotBlank()) { out += cur.toString().trim() }
                cur.setLength(0); cur.append(s)
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(s)
            }
        }
        if (cur.isNotBlank()) out += cur.toString().trim()
        return out.filter { it.isNotBlank() }
    }

    /** Sentence-aware chunking used before TTS synthesis.
     *  Packs across paragraph boundaries — dialogue-heavy books have hundreds
     *  of one-line paragraphs, and per-paragraph chunking turns them into
     *  hundreds of tiny engine calls that dominate render time. */
    fun splitIntoChunks(text: String, maxLen: Int = 280): List<String> =
        packSentences(sentences(text), maxLen)

    private fun hardSplit(s: String, maxLen: Int): List<String> {
        val words = s.split(Regex("\\s+"))
        val out = ArrayList<String>()
        val cur = StringBuilder()
        for (w in words) {
            if (cur.length + w.length + 1 > maxLen && cur.isNotEmpty()) {
                out += cur.toString().trim(); cur.setLength(0)
            }
            // single monstrous token: chop it - but never through a surrogate
            // pair (an emoji cut in half becomes replacement characters in the
            // phonemizer input). If the char before the cut is a high surrogate,
            // the pair straddles the cut, so end one char earlier.
            if (w.length > maxLen) {
                var i = 0
                while (i < w.length) {
                    var end = minOf(i + maxLen, w.length)
                    if (end < w.length && end > i && w[end - 1].isHighSurrogate()) end--
                    if (end <= i) end = minOf(i + 2, w.length) // one code point wider than the slot
                    out += w.substring(i, end)
                    i = end
                }
            } else {
                if (cur.isNotEmpty()) cur.append(' ')
                cur.append(w)
            }
        }
        if (cur.isNotBlank()) out += cur.toString().trim()
        return out.filter { it.isNotBlank() }
    }

    private fun StringBuilder.isNotBlank(): Boolean = this.any { !it.isWhitespace() }
}
