package com.forge.nightforgefast.g2p

import java.text.Normalizer

/**
 * Text into tokens, following misaki's `en.G2P` as closely as possible without
 * spaCy.
 *
 * misaki lets spaCy split the text and then re-splits every spaCy token with a
 * regex (`SUPTOKEN_REGEX`), merging runs back while resolving phonemes. We have
 * no POS tagger on device, so this tokenizer splits on whitespace and runs the
 * same re-splitting regex on each chunk. For ordinary prose that is equivalent:
 * misaki's final word units are the whitespace chunks re-split by that regex.
 *
 * The only spaCy contribution we approximate is the fine-grained POS tag, and
 * only a handful of tags change phonemes (see [tagOf]).
 */
internal class MjTokenizer {

    sealed interface Feature {
        data class Stress(val value: Double) : Feature
        data class Phonemes(val value: String) : Feature
        data class NumFlags(val value: String) : Feature
    }

    data class Preprocessed(
        val text: String,
        /** Whitespace-separated pieces of [text]; feature indices refer to this list. */
        val tokens: List<String>,
        val features: Map<Int, Feature>,
    )

    private val linkRegex = Regex("""\[([^\]]+)\]\(([^)]*)\)""")
    private val chunkRegex = Regex("""(\S+)(\s*)""")
    private val digitRegex = Regex("""^[0-9]+$""")

    /**
     * The regex misaki uses to split a token (copied from en.py). `\d` is
     * spelled `\p{Nd}` because Java's `\d` is ASCII-only.
     */
    private val subTokenRegex = Regex(
        "^['\u2018\u2019]+|\\p{Lu}(?=\\p{Lu}\\p{Ll})|(?:^-)?(?:\\p{Nd}?[,\\p{Nd}.]?\\p{Nd})+|[-_]+|['\u2018\u2019]{2,}|" +
            "\\p{L}*?(?:['\u2018\u2019]\\p{L})*?\\p{Ll}(?=\\p{Lu})|\\p{L}+(?:['\u2018\u2019]\\p{L})*|" +
            "[^-_\\p{L}'\u2018\u2019\\p{Nd}]|['\u2018\u2019]+$"
    )

    fun isDigit(text: String): Boolean = digitRegex.matches(text)

    /**
     * Strips `[text](stress)` markup: `[word](0.5)` overrides the stress of
     * one token, `[word](/phonemes/)` pins its phonemes and `[word](#flags#)`
     * passes number flags. Mirrors misaki's `G2P.preprocess`.
     */
    fun preprocess(text: String): Preprocessed {
        val source = text.trimStart()
        val sb = StringBuilder()
        val tokens = mutableListOf<String>()
        val features = mutableMapOf<Int, Feature>()
        var lastEnd = 0
        for (m in linkRegex.findAll(source)) {
            val before = source.substring(lastEnd, m.range.first)
            sb.append(before)
            tokens += before.split(WHITESPACE).filter { it.isNotEmpty() }
            var f: Any? = m.groupValues[2]
            val raw = m.groupValues[2]
            val signOffset = if (raw.startsWith("-") || raw.startsWith("+")) 1 else 0
            when {
                isDigit(raw.substring(signOffset)) -> f = raw.toInt()
                raw == "0.5" || raw == "+0.5" -> f = 0.5
                raw == "-0.5" -> f = -0.5
                raw.length > 1 && raw.startsWith("/") && raw.endsWith("/") -> f = "/" + raw.trim('/')
                raw.length > 1 && raw.startsWith("#") && raw.endsWith("#") -> f = "#" + raw.trim('#')
                else -> f = null
            }
            when (f) {
                is Int -> features[tokens.size] = Feature.Stress(f.toDouble())
                is Double -> features[tokens.size] = Feature.Stress(f)
                is String -> when {
                    f.startsWith("/") -> features[tokens.size] = Feature.Phonemes(f.trimStart('/'))
                    f.startsWith("#") -> features[tokens.size] = Feature.NumFlags(f.trimStart('#'))
                }
            }
            sb.append(m.groupValues[1])
            tokens += m.groupValues[1]
            lastEnd = m.range.last + 1
        }
        if (lastEnd < source.length) {
            val rest = source.substring(lastEnd)
            sb.append(rest)
            tokens += rest.split(WHITESPACE).filter { it.isNotEmpty() }
        }
        return Preprocessed(sb.toString(), tokens, features)
    }

    /** Splits [word] into misaki's sub-word pieces. */
    fun subtokenize(word: String): List<String> = subTokenRegex.findAll(word).map { it.value }.toList()

    /**
     * Whitespace chunks of [pre] with the preprocess features attached
     * (misaki's `G2P.tokenize` without spaCy).
     */
    fun tokenize(pre: Preprocessed): List<MjToken> {
        val chunks = chunkRegex.findAll(pre.text).map { it.groupValues[1] to it.groupValues[2] }.toList()
        return chunks.mapIndexed { i, (text, ws) ->
            val f = pre.features[i]
            MjToken(
                text = text,
                tag = "",
                whitespace = ws,
                phonemes = (f as? Feature.Phonemes)?.value,
                isHead = f !is Feature.Phonemes,
                stress = (f as? Feature.Stress)?.value,
                numFlags = (f as? Feature.NumFlags)?.value ?: "",
            )
        }
    }

    /**
     * Normalizes a word the way misaki does before lexicon lookup: curly
     * apostrophes to `'`, NFKC, and Unicode digits to ASCII digits.
     */
    fun normalizeWord(word: String): String {
        var w = word.replace('\u2018', '\'').replace('\u2019', '\'')
        w = Normalizer.normalize(w, Normalizer.Form.NFKC)
        return w.map { numericIfNeeded(it) }.joinToString("")
    }

    private fun numericIfNeeded(c: Char): String {
        if (!c.isDigit()) return c.toString()
        val n = Character.digit(c, 10)
        return if (n >= 0) n.toString() else c.toString()
    }

    /**
     * Best-effort POS tag for [text] given its neighbours (misaki gets this from
     * spaCy's tagger). Only tags that change phonemes are modelled; everything
     * else is a generic noun-ish tag.
     */
    fun tagOf(text: String, prevText: String?, nextText: String?): String {
        if (text.isEmpty()) return "NN"
        if (isNumberChunk(text)) return "CD"
        if (text == "$") return "$"
        if (text == "\u2013") return ":"
        if (text == "-") return "HYPH"
        if (!text.any { it.isLetter() }) return punctTag(text)
        val lower = text.trimStart('\'', '\u2018', '\u2019').lowercase()
        val nextLower = nextText?.lowercase()
        val nextIsWord = nextText != null && (nextText[0].isLetterOrDigit())
        val prevIsBoundary = prevText == null || prevText.none { it.isLetterOrDigit() }
        return when {
            // "A" is the article unless it follows a word (then it is the letter/name).
            text == "A" -> if (nextIsWord && (nextText!![0].isLowerCase() || prevIsBoundary)) "DT" else "NNP"
            text == "An" -> if (nextIsWord && (nextText!![0].isLowerCase() || prevIsBoundary)) "DT" else "NNP"
            lower == "a" || lower == "an" || lower == "the" -> "DT"
            text == "I" -> "PRP"
            lower == "to" -> "TO"
            lower == "in" -> "IN"
            lower == "by" -> "ADP"
            lower == "am" -> if (text == "am") "VB" else "NNP"
            lower == "used" -> if (nextLower == "to") "VBD" else "VBN"
            text.length > 1 && text == text.uppercase() && text.any { it.isLetter() } -> "NNP"
            // Without a real tagger, a bare word is a noun unless the context
            // looks verbal: nothing noun-ish before it and a typical verb
            // complement after it.
            prevText?.lowercase() !in DETERMINERS && nextLower in VERB_FOLLOWERS -> "VB"
            else -> "NN"
        }
    }

    private fun punctTag(text: String): String = when {
        text.all { it == '.' } -> "."
        text.all { it == ',' } -> ","
        text.all { it == ':' } -> ":"
        text.all { it == ';' } -> ":"
        text.all { it == '#' } -> "#"
        text.all { it == '$' } -> "$"
        text.startsWith("(") || text.startsWith("[") || text.startsWith("{") -> "-LRB-"
        text.startsWith(")") || text.startsWith("]") || text.startsWith("}") -> "-RRB-"
        text.startsWith("\u201C") || text.startsWith("`") -> "``"
        text == "\"" -> "\"\""
        text.startsWith("\u201D") || text.startsWith("'") -> "''"
        else -> "NFP"
    }

    /** True when [text] looks like a number (optionally signed / with separators). */
    fun isNumberLike(text: String): Boolean {
        val t = text.removePrefix("-").removePrefix("+")
        if (t.isEmpty()) return false
        var digits = 0
        for ((i, c) in t.withIndex()) {
            when {
                c.isDigit() -> digits++
                c in ",.:/" ->
                    if (i == 0 || i == t.length - 1 || !t[i - 1].isDigit() || !t[i + 1].isDigit()) return false
                else -> return false
            }
        }
        return digits > 0
    }

    /**
     * A chunk that is a number once a currency sign and trailing punctuation are
     * removed ("$5.50", "5:05", "1999."). spaCy tags the number part "CD".
     */
    private fun isNumberChunk(text: String): Boolean {
        val t = text.trimStart('$', '£', '€').trimEnd('.', ',', ';', ':', '!', '?', '…', '"', '”', '\u2013')
        return t.isNotEmpty() && isNumberLike(t)
    }

    /** True for abbreviation chunks whose trailing dot belongs to the word ("Dr.", "U.S.A.", "etc."). */
    fun isAbbreviationChunk(text: String): Boolean {
        if (!text.endsWith(".")) return false
        val core = text.dropLast(1)
        if (core.isEmpty() || !core.all { it.isLetter() || it == '.' }) return false
        return core.contains('.') || (core.length <= 3 && core[0].isUpperCase()) ||
            core.lowercase() in ABBREVIATIONS
    }

    companion object {
        private val WHITESPACE = Regex("""\s+""")
        private val ABBREVIATIONS = setOf(
            "etc", "approx", "fig", "dept", "est", "inc", "ltd", "prof", "rev", "hon", "no", "vol", "cf",
            "al", "ed", "eds", "trans", "ch", "sec", "pp", "pt", "sq", "ave", "blvd", "rd", "mt", "ft",
        )
        private val DETERMINERS = setOf(
            "the", "a", "an", "his", "her", "their", "our", "your", "my", "its", "this", "that", "these",
            "those", "no", "some", "any", "every", "each", "another",
        )
        private val VERB_FOLLOWERS = setOf(
            "the", "a", "an", "his", "her", "their", "our", "your", "my", "it", "them", "him", "us", "me",
            "you", "in", "on", "at", "with", "by", "for", "from", "of", "to", "that", "this", "not", "as",
            "is", "was", "were", "are", "has", "had", "will", "would", "could", "should", "can", "may",
            "might", "must", "do", "does", "did",
        )
    }
}
