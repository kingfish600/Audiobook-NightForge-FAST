package com.forge.nightforgefast.g2p

/** One lexicon value: either a plain phoneme string or a POS-dependent set. */
internal sealed interface LexValue {
    data class Plain(val ps: String?) : LexValue
    data class ByTag(val byTag: Map<String, String?>) : LexValue
}

/** The phoneme string of a value when one exists, else null. */
internal val LexValue?.defaultPs: String?
    get() = when (this) {
        null -> null
        is LexValue.Plain -> ps
        is LexValue.ByTag -> byTag["DEFAULT"]
    }

/**
 * Misaki's English lexicon, ported from `en.Lexicon`.
 *
 * Three tiers, highest priority first: [golds] (hand-checked, misaki
 * us_gold.json), [silvers] (us_silver.json) and [paradee] (Paradee's English
 * word list, used only for words misaki does not know). Capitalisation variants
 * are expanded on load with misaki's `grow_dictionary`, so the shipped asset
 * only stores the original keys.
 */
internal class MisakiLexicon(
    golds: Map<String, LexValue>,
    silvers: Map<String, LexValue> = emptyMap(),
    paradee: Map<String, LexValue> = emptyMap(),
) {
    val golds: Map<String, LexValue> = growDictionary(golds)
    val silvers: Map<String, LexValue> = growDictionary(silvers)
    val paradee: Map<String, LexValue> = growDictionary(paradee)

    private fun has(word: String): Boolean = word in golds || word in silvers || word in paradee

    /** Python's `dict.get` semantics: an explicit null counts as missing. */
    private fun lookupValue(map: Map<String, LexValue>, word: String): LexValue? =
        map[word]?.takeUnless { it is LexValue.Plain && it.ps == null }

    fun getNnp(word: String): Pair<String?, Int?> {
        val ps = word.filter { it.isLetter() }.map { c ->
            val v = lookupValue(golds, c.uppercaseChar().toString()) ?: return null to null
            v.defaultPs ?: return null to null
        }
        if (ps.isEmpty()) return null to null
        var joined = PhonemeSet.applyStress(ps.joinToString(""), 0.0)
        // rsplit on the secondary stress: everything after the last one takes primary stress
        val idx = joined.lastIndexOf(PhonemeSet.SECONDARY_STRESS)
        joined = if (idx < 0) joined else
            joined.substring(0, idx) + PhonemeSet.PRIMARY_STRESS + joined.substring(idx + 1)
        return joined to 3
    }

    /**
     * Words whose phonemes depend on the sentence rather than the spelling.
     * Returns (phonemes, rating) or (null, null) when the word is ordinary.
     */
    fun getSpecialCase(word: String, tag: String, stress: Double?, ctx: TokenContext?): Pair<String?, Int?> {
        fun lookupOf(w: String, t: String?, s: Double?) = lookup(w, t, s, ctx)
        return when {
            tag == "ADD" && word in ADD_SYMBOLS -> lookupOf(ADD_SYMBOLS.getValue(word), null, -0.5)
            word in SYMBOLS -> lookupOf(SYMBOLS.getValue(word), null, null)
            '.' in word.trim('.') && word.replace(".", "").all { it.isLetter() } &&
                (word.split('.').maxOf { it.length }) < 3 -> getNnp(word)
            word == "a" || word == "A" -> (if (tag == "DT") "ɐ" else "ˈA") to 4
            word in AM_WORDS -> when {
                tag.startsWith("NN") -> getNnp(word)
                ctx?.futureVowel == null || word != "am" || (stress != null && stress > 0) ->
                    lookupValue(golds, "am")?.defaultPs to 4
                else -> "ɐm" to 4
            }
            word in AN_WORDS -> {
                if (word == "AN" && tag.startsWith("NN")) getNnp(word) else "ɐn" to 4
            }
            word == "I" && tag == "PRP" -> "${PhonemeSet.SECONDARY_STRESS}I" to 4
            word in BY_WORDS && getParentTag(tag) == "ADV" -> "bˈI" to 4
            word == "to" || word == "To" || (word == "TO" && (tag == "TO" || tag == "IN")) ->
                when (ctx?.futureVowel) {
                    null -> lookupValue(golds, "to")?.defaultPs to 4
                    false -> "tə" to 4
                    true -> "tʊ" to 4
                }
            word == "in" || word == "In" || (word == "IN" && tag != "NNP") -> {
                val s = if (ctx?.futureVowel == null || tag != "IN") PhonemeSet.PRIMARY_STRESS.toString() else ""
                (s + "ɪn") to 4
            }
            word == "the" || word == "The" || (word == "THE" && tag == "DT") ->
                (if (ctx?.futureVowel == true) "ði" else "ðə") to 4
            tag == "IN" && versusRegex.matches(word) -> lookupOf("versus", null, null)
            word in USED_WORDS -> {
                if ((tag == "VBD" || tag == "JJ") && ctx?.futureTo == true) {
                    (golds["used"] as? LexValue.ByTag)?.byTag?.get("VBD") to 4
                } else {
                    (golds["used"] as? LexValue.ByTag)?.byTag?.get("DEFAULT") to 4
                }
            }
            else -> null to null
        }
    }

    fun lookup(word: String, tag: String?, stress: Double?, ctx: TokenContext?): Pair<String?, Int?> {
        var isNnp: Boolean? = null
        var w = word
        if (w == w.uppercase() && w !in golds) {
            w = w.lowercase()
            isNnp = tag == "NNP"
        }
        var ps: LexValue? = lookupValue(golds, w)
        var rating = 4
        if (ps == null && isNnp != true) {
            ps = lookupValue(silvers, w)
            rating = 3
        }
        if (ps == null && isNnp != true) {
            ps = lookupValue(paradee, w)
            rating = 2
        }
        var effectiveTag = tag
        if (ps is LexValue.ByTag) {
            val byTag = ps.byTag
            if (ctx != null && ctx.futureVowel == null && "None" in byTag) {
                effectiveTag = "None"
            } else if (effectiveTag == null || effectiveTag !in byTag) {
                effectiveTag = getParentTag(effectiveTag)
            }
            val tagged = if (effectiveTag != null) byTag[effectiveTag] else null
            ps = LexValue.Plain(tagged ?: byTag["DEFAULT"])
        }
        val plain = ps.defaultPs
        if (plain == null || (isNnp == true && PhonemeSet.PRIMARY_STRESS !in plain)) {
            val (nnpPs, nnpRating) = getNnp(w)
            if (nnpPs != null) return nnpPs to nnpRating
        }
        return if (plain == null) null to rating else PhonemeSet.applyStress(plain, stress) to rating
    }

    fun isKnown(word: String, tag: String?): Boolean {
        if (word.isEmpty()) return false
        if (has(word) || word in SYMBOLS) return true
        if (!word.all { it.isLetter() } || !word.all { it.code in PhonemeSet.LEXICON_ORDS }) return false
        if (word.length == 1) return true
        if (word == word.uppercase() && word.lowercase() in golds) return true
        return word.substring(1) == word.substring(1).uppercase()
    }

    fun stemS(word: String, tag: String?, stress: Double?, ctx: TokenContext?): Pair<String?, Int?> {
        if (word.length < 3 || !word.endsWith("s")) return null to null
        val stem = when {
            !word.endsWith("ss") && isKnown(word.dropLast(1), tag) -> word.dropLast(1)
            (word.endsWith("'s") || (word.length > 4 && word.endsWith("es") && !word.endsWith("ies"))) &&
                isKnown(word.dropLast(2), tag) -> word.dropLast(2)
            word.length > 4 && word.endsWith("ies") && isKnown(word.dropLast(3) + "y", tag) -> word.dropLast(3) + "y"
            else -> return null to null
        }
        val (ps, rating) = lookup(stem, tag, stress, ctx)
        return sSuffix(ps) to rating
    }

    private fun sSuffix(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.last() in "ptkfθ" -> stem + "s"
        stem.last() in "szʃʒʧʤ" -> stem + "ᵻz"
        else -> stem + "z"
    }

    fun stemEd(word: String, tag: String?, stress: Double?, ctx: TokenContext?): Pair<String?, Int?> {
        if (word.length < 4 || !word.endsWith("d")) return null to null
        val stem = when {
            !word.endsWith("dd") && isKnown(word.dropLast(1), tag) -> word.dropLast(1)
            word.length > 4 && word.endsWith("ed") && !word.endsWith("eed") && isKnown(word.dropLast(2), tag) ->
                word.dropLast(2)
            else -> return null to null
        }
        val (ps, rating) = lookup(stem, tag, stress, ctx)
        return edSuffix(ps) to rating
    }

    private fun edSuffix(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.last() in "pkfθʃsʧ" -> stem + "t"
        stem.last() == 'd' -> stem + "ᵻd"
        stem.last() != 't' -> stem + "d"
        stem.length < 2 -> stem + "ɪd"
        stem[stem.length - 2] in PhonemeSet.US_TAUS -> stem.dropLast(1) + "ɾᵻd"
        else -> stem + "ᵻd"
    }

    fun stemIng(word: String, tag: String?, stress: Double?, ctx: TokenContext?): Pair<String?, Int?> {
        if (word.length < 5 || !word.endsWith("ing")) return null to null
        val repeated = Regex("([bcdgklmnprstvxz])\\1ing$").containsMatchIn(word) || word.endsWith("cking")
        val stem = when {
            word.length > 5 && isKnown(word.dropLast(3), tag) -> word.dropLast(3)
            isKnown(word.dropLast(3) + "e", tag) -> word.dropLast(3) + "e"
            word.length > 5 && repeated && isKnown(word.dropLast(4), tag) -> word.dropLast(4)
            else -> return null to null
        }
        val (ps, rating) = lookup(stem, tag, stress, ctx)
        return ingSuffix(ps) to rating
    }

    private fun ingSuffix(stem: String?): String? = when {
        stem.isNullOrEmpty() -> null
        stem.length > 1 && stem.last() == 't' && stem[stem.length - 2] in PhonemeSet.US_TAUS ->
            stem.dropLast(1) + "ɾɪŋ"
        else -> stem + "ɪŋ"
    }

    /**
     * Lexicon phonemes for one token, trying the special cases, the lexicon and
     * then the -s / -ed / -ing morphology (misaki's `Lexicon.get_word`).
     */
    fun getWord(word: String, tag: String?, stress: Double?, ctx: TokenContext?): Pair<String?, Int?> {
        val (special, specialRating) = getSpecialCase(word, tag ?: "", stress, ctx)
        if (special != null) return special to specialRating
        var w = word
        val wl = word.lowercase()
        if (word.length > 1 && word.replace("'", "").all { it.isLetter() } && word != wl &&
            (tag != "NNP" || word.length > 7) && !has(word) &&
            (word == word.uppercase() || word.substring(1) == word.substring(1).lowercase()) &&
            (has(wl) || listOf(
                { isKnownStem(stemS(wl, tag, stress, ctx)) },
                { isKnownStem(stemEd(wl, tag, stress, ctx)) },
                { isKnownStem(stemIng(wl, tag, stress, ctx)) },
            ).any { it() })
        ) {
            w = wl
        }
        if (isKnown(w, tag)) return lookup(w, tag, stress, ctx)
        if (w.endsWith("s'") && isKnown(w.dropLast(2) + "'s", tag)) return lookup(w.dropLast(2) + "'s", tag, stress, ctx)
        if (w.endsWith("'") && isKnown(w.dropLast(1), tag)) return lookup(w.dropLast(1), tag, stress, ctx)
        stemS(w, tag, stress, ctx).let { (ps, r) -> if (ps != null) return ps to r }
        stemEd(w, tag, stress, ctx).let { (ps, r) -> if (ps != null) return ps to r }
        stemIng(w, tag, if (stress == null) 0.5 else stress, ctx).let { (ps, r) -> if (ps != null) return ps to r }
        return null to null
    }

    private fun isKnownStem(result: Pair<String?, Int?>): Boolean = !result.first.isNullOrEmpty()

    companion object {
        val CURRENCIES: Map<String, Pair<String, String>> = mapOf(
            "$" to ("dollar" to "cent"),
            "£" to ("pound" to "pence"),
            "€" to ("euro" to "cent"),
        )
        val ADD_SYMBOLS = mapOf("." to "dot", "/" to "slash")
        val SYMBOLS = mapOf("%" to "percent", "&" to "and", "+" to "plus", "@" to "at")
        private val AM_WORDS = setOf("am", "Am", "AM")
        private val AN_WORDS = setOf("an", "An", "AN")
        private val BY_WORDS = setOf("by", "By", "BY")
        private val USED_WORDS = setOf("used", "Used", "USED")
        private val versusRegex = Regex("(?i)vs\\.?")

        /** misaki's `get_parent_tag`: coarse POS family of a fine tag. */
        fun getParentTag(tag: String?): String? = when {
            tag == null -> null
            tag.startsWith("VB") -> "VERB"
            tag.startsWith("NN") -> "NOUN"
            tag.startsWith("ADV") || tag.startsWith("RB") -> "ADV"
            tag.startsWith("ADJ") || tag.startsWith("JJ") -> "ADJ"
            else -> tag
        }

        /**
         * misaki's `Lexicon.grow_dictionary`: adds the obvious capitalization
         * variant of every word of two letters or more.
         */
        fun growDictionary(d: Map<String, LexValue>): Map<String, LexValue> {
            val e = HashMap<String, LexValue>()
            for ((k, v) in d) {
                if (k.length < 2) continue
                if (k == k.lowercase()) {
                    val cap = k.replaceFirstChar { it.uppercaseChar() }
                    if (k != cap) e[cap] = v
                } else if (k == k.lowercase().replaceFirstChar { it.uppercaseChar() }) {
                    e[k.lowercase()] = v
                }
            }
            return e + d
        }

        /** misaki's `Lexicon.is_currency`. */
        fun isCurrency(word: String): Boolean {
            if ('.' !in word) return true
            if (word.count { it == '.' } > 1) return false
            val cents = word.split('.')[1]
            return cents.length < 3 || cents.all { it == '0' }
        }
    }
}
