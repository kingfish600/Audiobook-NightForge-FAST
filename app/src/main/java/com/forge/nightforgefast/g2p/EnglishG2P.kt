package com.forge.nightforgefast.g2p

/**
 * The misaki English phonemization pipeline without spaCy, ported from
 * `en.G2P.__call__`.
 *
 * Text is split into tokens, tokens into misaki's sub-word pieces, each piece
 * is resolved right-to-left (so [TokenContext] can see the next word's first
 * sound for "a"/"the"/"to" alternations), and unresolved pieces are handed to
 * [oov] (the Paradee ONNX G2P model on device).
 *
 * Differences from misaki, on purpose:
 * - no spaCy: POS tags come from [MjTokenizer.tagOf] heuristics;
 * - the fallback is the Paradee model, not eSpeak;
 * - unknown words become [unk] (empty by default) instead of '❓'.
 */
internal class EnglishG2P(
    private val lexicon: MisakiLexicon,
    private val tokenizer: MjTokenizer,
    private val oov: OovModel?,
    private val unk: String = "",
    private val version: String? = null,
) {
    private val numbers = NumberExpander(lexicon)

    /** A word unit: one token, or a run of tokens with no whitespace between them. */
    private sealed interface WordUnit {
        data class Single(val tk: MjToken) : WordUnit
        data class Group(val tks: MutableList<MjToken>) : WordUnit
    }

    /** Phonemes for [text], with the source punctuation and whitespace kept. */
    fun phonemize(text: String): String = phonemizeTokens(text).joinToString("") {
        (it.phonemes ?: unk) + it.whitespace
    }

    fun phonemizeTokens(text: String): List<MjToken> {
        val pre = tokenizer.preprocess(text)
        val units = retokenize(tokenizer.tokenize(pre)).toMutableList()
        var ctx = TokenContext()
        for (i in units.indices.reversed()) {
            when (val unit = units[i]) {
                is WordUnit.Single -> {
                    var tk = unit.tk
                    if (tk.phonemes == null) {
                        val (ps, rating) = lexiconCall(tk, ctx)
                        tk = tk.copy(phonemes = ps, rating = rating)
                    }
                    if (tk.phonemes == null && oov != null) {
                        tk = tk.copy(phonemes = fallbackText(tk.text), rating = 2)
                    }
                    units[i] = WordUnit.Single(tk)
                    ctx = tokenContext(ctx, tk.phonemes, tk)
                }
                is WordUnit.Group -> {
                    ctx = resolveGroup(unit.tks, ctx)
                }
            }
        }
        val tokens = units.map { unit ->
            when (unit) {
                is WordUnit.Single -> unit.tk
                is WordUnit.Group -> mergeTokens(unit.tks, unk)
            }
        }
        if (version != "2.0") {
            return tokens.map { tk ->
                tk.phonemes?.let { tk.copy(phonemes = it.replace('ɾ', 'T').replace('ʔ', 't')) } ?: tk
            }
        }
        return tokens
    }

    /** Misaki's `G2P.token_context`. */
    private fun tokenContext(ctx: TokenContext, ps: String?, token: MjToken): TokenContext {
        var vowel = ctx.futureVowel
        if (!ps.isNullOrEmpty()) {
            val c = ps.firstOrNull { it in PhonemeSet.VOWELS || it in PhonemeSet.CONSONANTS || it in PhonemeSet.NON_QUOTE_PUNCTS }
            if (c != null) vowel = if (c in PhonemeSet.NON_QUOTE_PUNCTS) null else c in PhonemeSet.VOWELS
        }
        val futureTo = token.text == "to" || token.text == "To" ||
            (token.text == "TO" && (token.tag == "TO" || token.tag == "IN"))
        return TokenContext(futureVowel = vowel, futureTo = futureTo)
    }

    /**
     * Misaki's `Lexicon.__call__`: lexicon first (with special cases and
     * morphology), then number expansion, then nothing.
     */
    private fun lexiconCall(tk: MjToken, ctx: TokenContext): Pair<String?, Int?> {
        var word = (tk.alias ?: tk.text).replace('\u2018', '\'').replace('\u2019', '\'')
        word = tokenizer.normalizeWord(word)
        val stress = if (word == word.lowercase()) null else CAP_STRESSES[if (word == word.uppercase()) 1 else 0]
        val (ps, rating) = lexicon.getWord(word, tk.tag, stress, ctx)
        if (ps != null) return numbers.appendCurrency(ps, tk.currency) to rating
        if (numbers.isNumber(word, tk.isHead)) {
            val (nps, nrating) = numbers.expand(word, tk.currency, tk.isHead, tk.numFlags)
            if (nps == null) return null to nrating
            return PhonemeSet.applyStress(nps, tk.stress) to nrating
        }
        if (!word.all { it.code in PhonemeSet.LEXICON_ORDS }) return null to null
        return null to null
    }

    /** The multi-token matching loop of misaki's `G2P.__call__`. */
    private fun resolveGroup(w: MutableList<MjToken>, startCtx: TokenContext): TokenContext {
        var ctx = startCtx
        var left = 0
        var right = w.size
        var shouldFallback = false
        while (left < right) {
            val range = w.subList(left, right).toList()
            val tk: MjToken? = if (range.any { it.alias != null || it.phonemes != null }) null else mergeTokens(range)
            val (ps, rating) = if (tk == null) null to null else lexiconCall(tk, ctx)
            if (ps != null) {
                w[left] = w[left].copy(phonemes = ps, rating = rating)
                for (x in left + 1 until right) w[x] = w[x].copy(phonemes = "", rating = rating)
                ctx = tokenContext(ctx, ps, tk!!)
                right = left
                left = 0
            } else if (left + 1 < right) {
                left += 1
            } else {
                right -= 1
                val t = w[right]
                if (t.phonemes == null) {
                    if (t.text.all { it in SUBTOKEN_JUNKS }) {
                        w[right] = t.copy(phonemes = "", rating = 3)
                    } else if (oov != null) {
                        shouldFallback = true
                        break
                    }
                }
                left = 0
            }
        }
        if (shouldFallback) {
            val tk = mergeTokens(w)
            val ps = fallbackText(tk.text)
            w[0] = w[0].copy(phonemes = ps, rating = 2)
            for (j in 1 until w.size) w[j] = w[j].copy(phonemes = "", rating = 2)
        } else {
            resolveTokens(w)
        }
        return ctx
    }

    /** Misaki's `G2P.resolve_tokens`: punctuation passthrough and stress de-duplication. */
    private fun resolveTokens(tokens: MutableList<MjToken>) {
        val text = tokens.dropLast(1).joinToString("") { it.text + it.whitespace } + tokens.last().text
        val prespace = ' ' in text || '/' in text || text.filter { it !in SUBTOKEN_JUNKS }
            .map { if (it.isLetter()) 0 else if (it.isAsciiDigit()) 1 else 2 }.toSet().size > 1
        for (i in tokens.indices) {
            val tk = tokens[i]
            if (tk.phonemes == null) {
                if (i == tokens.size - 1 && tk.text.length == 1 && tk.text[0] in PhonemeSet.NON_QUOTE_PUNCTS) {
                    tokens[i] = tk.copy(phonemes = tk.text, rating = 3)
                } else if (tk.text.all { it in SUBTOKEN_JUNKS }) {
                    tokens[i] = tk.copy(phonemes = "", rating = 3)
                }
            } else if (i > 0) {
                tokens[i] = tk.copy(prespace = prespace)
            }
        }
        if (prespace) return
        val indices = tokens.withIndex()
            .filter { !it.value.phonemes.isNullOrEmpty() }
            .map { Triple(PhonemeSet.PRIMARY_STRESS in it.value.phonemes!!, PhonemeSet.stressWeight(it.value.phonemes), it.index) }
        if (indices.size == 2 && tokens[indices[0].third].text.length == 1) {
            val i = indices[1].third
            tokens[i] = tokens[i].copy(phonemes = PhonemeSet.applyStress(tokens[i].phonemes!!, -0.5))
            return
        }
        if (indices.size < 2 || indices.count { it.first } <= (indices.size + 1) / 2) return
        @Suppress("UNCHECKED_CAST")
        val sorted = indices.sortedWith(compareBy({ it.first }, { it.second }, { it.third }))
        for (t in sorted.take(sorted.size / 2)) {
            val i = t.third
            tokens[i] = tokens[i].copy(phonemes = PhonemeSet.applyStress(tokens[i].phonemes!!, -0.5))
        }
    }

    /**
     * Misaki's `G2P.retokenize`: splits each token into sub-word pieces, marks
     * punctuation, currency and "2" -> "to", and groups pieces that were not
     * separated by whitespace.
     */
    private fun retokenize(tokens: List<MjToken>): List<WordUnit> {
        val words = mutableListOf<WordUnit>()
        var currency: String? = null
        for ((i, token) in tokens.withIndex()) {
            val tks: MutableList<MjToken> = if (token.alias == null && token.phonemes == null) {
                val subs = tokenizer.subtokenize(token.text)
                (if (subs.isEmpty()) listOf(token.text) else subs).map {
                    token.copy(text = it, whitespace = "", isHead = true, prespace = false)
                }.toMutableList()
            } else {
                mutableListOf(token)
            }
            tks[tks.size - 1] = tks.last().copy(whitespace = token.whitespace)
            val chunkTag = tokenizer.tagOf(token.text, tokens.getOrNull(i - 1)?.text, tokens.getOrNull(i + 1)?.text)
            for (j in tks.indices) {
                var tk = tks[j]
                val prevText = if (j > 0) tks[j - 1].text else tokens.getOrNull(i - 1)?.text
                val nextText = if (j + 1 < tks.size) tks[j + 1].text else tokens.getOrNull(i + 1)?.text
                tk = tk.copy(tag = tagFor(tk.text, chunkTag, token.text, prevText, nextText))
                if (tk.alias != null || tk.phonemes != null) {
                    // already resolved
                } else if (tk.tag == "$" && tk.text in MisakiLexicon.CURRENCIES) {
                    currency = tk.text
                    tk = tk.copy(phonemes = "", rating = 4)
                } else if (tk.tag == ":" && (tk.text == "-" || tk.text == "\u2013")) {
                    tk = tk.copy(phonemes = "—", rating = 3)
                } else if (tk.tag in PUNCT_TAGS && !tk.text.all { 97 <= it.lowercaseChar().code && it.lowercaseChar().code <= 122 }) {
                    tk = tk.copy(phonemes = punctPhonemes(tk), rating = 4)
                } else if (currency != null) {
                    if (tk.tag != "CD") {
                        currency = null
                    } else if (j + 1 == tks.size && (i + 1 == tokens.size || tokens[i + 1].tag != "CD")) {
                        tk = tk.copy(currency = currency)
                    }
                } else if (j > 0 && j < tks.size - 1 && tk.text == "2" &&
                    tks[j - 1].text.last().isLetter() && tks[j + 1].text.first().isLetter()
                ) {
                    tk = tk.copy(alias = "to")
                }
                tks[j] = tk
                if (tk.alias != null || tk.phonemes != null) {
                    words.add(WordUnit.Single(tk))
                } else if (words.isNotEmpty() && words.last() is WordUnit.Group &&
                    (words.last() as WordUnit.Group).tks.last().whitespace.isEmpty()
                ) {
                    val g = words.last() as WordUnit.Group
                    g.tks.add(tk.copy(isHead = false))
                } else {
                    // A token without trailing whitespace may still be joined by the next one.
                    words.add(if (tk.whitespace.isEmpty()) WordUnit.Group(mutableListOf(tk)) else WordUnit.Single(tk))
                }
            }
        }
        return words.map { if (it is WordUnit.Group && it.tks.size == 1) WordUnit.Single(it.tks[0]) else it }
    }

    /**
     * Best-effort copy of the tag spaCy would give a sub-token: words are tagged
     * on their own, punctuation keeps its own tag except inside numbers and
     * after abbreviations (where spaCy keeps it attached to the token).
     */
    private fun tagFor(text: String, chunkTag: String, chunkText: String, prevText: String?, nextText: String?): String {
        if (text in MisakiLexicon.CURRENCIES) return "$"
        val isPunct = text.none { it.isLetterOrDigit() }
        if (isPunct) {
            if (prevText != null && nextText != null &&
                prevText.any { it.isDigit() } && nextText.any { it.isDigit() }
            ) {
                return "CD"
            }
            if (text == "." && tokenizer.isAbbreviationChunk(chunkText)) return chunkTag
        }
        val tag = tokenizer.tagOf(text, prevText, nextText)
        // spaCy tags "AND" or "TOOKS" as function words, not proper nouns: an
        // all-caps word that the lexicon knows should not be spelled out.
        if (tag == "NNP" && text.length > 1 && text == text.uppercase() &&
            lexicon.isKnown(text.lowercase(), null)
        ) {
            return "NN"
        }
        return tag
    }

    private fun punctPhonemes(tk: MjToken): String = when (tk.tag) {
        "-LRB-" -> "("
        "-RRB-" -> ")"
        "``" -> "\u201C"
        "\"\"", "''" -> "\u201D"
        else -> tk.text.filter { it in PhonemeSet.PUNCTS }
    }

    private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

    /**
     * Final fallback for a token no lexicon entry covers (Paradee's
     * `_EnglishFallback`): digits are read by the number expander, letter runs
     * by the OOV model, and the punctuation around them is kept.
     */
    private fun fallbackText(text: String): String? {
        val oovModel = oov ?: return null
        val out = mutableListOf<String>()
        for (piece in text.split(Regex("""\s+"""))) {
            if (piece.isEmpty()) continue
            var start = 0
            var end = piece.length
            while (start < end && isEdge(piece[start])) start++
            while (end > start && isEdge(piece[end - 1])) end--
            val core = piece.substring(start, end)
            if (core.none { it.isLetterOrDigit() }) continue
            val said = mutableListOf<String>()
            for (part in DIGIT_RUNS.findAll(core)) {
                val p = part.value
                if (p.all { it.isDigit() }) {
                    val (ps, _) = numbers.expand(p, null, true, "")
                    if (!ps.isNullOrEmpty()) said.add(ps)
                } else {
                    val cleaned = p.trim('-', '.', ',', '/', ':', '\'')
                    if (cleaned.any { it.isLetterOrDigit() }) oovModel.phonemize(cleaned)?.let { said.add(it) }
                }
            }
            out.add(piece.substring(0, start) + said.joinToString(" ") + piece.substring(end))
        }
        return if (out.isEmpty()) null else out.joinToString(" ")
    }

    private fun isEdge(c: Char): Boolean = c.isWhitespace() || (!c.isLetterOrDigit() && c != '\'')

    companion object {
        private val CAP_STRESSES = doubleArrayOf(0.5, 2.0)
        private val SUBTOKEN_JUNKS = "',-._\u2018\u2019/".toSet()
        private val DIGIT_RUNS = Regex("""\d+|\D+""")

        /** spaCy fine tags misaki treats as punctuation. */
        private val PUNCT_TAGS = setOf(".", ",", "-LRB-", "-RRB-", "``", "\"\"", "''", ":", "$", "#", "NFP")
    }
}
