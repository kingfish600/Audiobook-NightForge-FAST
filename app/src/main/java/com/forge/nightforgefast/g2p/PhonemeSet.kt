package com.forge.nightforgefast.g2p

/**
 * Phoneme inventory and stress rules, ported from misaki's `en.py`.
 *
 * Paradee was distilled from Kokoro, so it expects exactly the
 * IPA-ish alphabet misaki emits: ASCII vowel letters (A I O W Y) stand for
 * diphthongs ("base" = bˈAs, "goat" = gˈOt, "mouth" = mˈWθ), `ᵻ` is the
 * reduced KIT vowel, `ɾ` the American flap and `ˈ`/`ˌ` primary/secondary
 * stress.
 */
internal object PhonemeSet {
    /** Phonemes that count double when deciding which word keeps its stress. */
    val DIPHTHONGS = "AIOQWYʤʧ".toSet()

    val CONSONANTS = "bdfhjklmnpstvwzðŋɡɹɾʃʒʤʧθ".toSet()
    val US_TAUS = "AIOWYiuæɑəɛɪɹʊʌ".toSet()

    const val PRIMARY_STRESS = 'ˈ'
    const val SECONDARY_STRESS = 'ˌ'

    val STRESSES = "$SECONDARY_STRESS$PRIMARY_STRESS".toSet()

    val VOWELS = "AIOQWYaiuæɑɒɔəɛɜɪʊʌᵻ".toSet()

    /** Punctuation misaki passes through as phonemes (quotes excluded). */
    val PUNCTS = ";:,.!?—…\"“”".toSet()
    val NON_QUOTE_PUNCTS = PUNCTS - "\"“”".toSet()

    /** Character classes a lexicon word may be made of (apostrophe, hyphen, ASCII letters). */
    val LEXICON_ORDS: Set<Int> = (listOf(39, 45) + (65..90) + (97..122)).toSet()

    fun stressWeight(ps: String?): Int =
        ps.orEmpty().fold(0) { acc, c -> acc + if (c in DIPHTHONGS) 2 else 1 }

    /**
     * Misaki's [apply_stress]: moves, removes or adds stress marks so that
     * [stress] (0.5 = capitalised word, 2 = all-caps, -0.5 = de-stress, ...)
     * is honoured. A null stress leaves [ps] untouched.
     */
    fun applyStress(ps: String, stress: Double?): String {
        if (stress == null) return ps
        return when {
            stress < -1 -> ps.replace(PRIMARY_STRESS.toString(), "").replace(SECONDARY_STRESS.toString(), "")
            stress == -1.0 || (stress == 0.0 || stress == -0.5) && ps.contains(PRIMARY_STRESS) ->
                ps.replace(SECONDARY_STRESS.toString(), "").replace(PRIMARY_STRESS, SECONDARY_STRESS)
            (stress == 0.0 || stress == 0.5 || stress == 1.0) && STRESSES.none { it in ps } -> {
                if (VOWELS.none { it in ps }) ps else restress(SECONDARY_STRESS + ps)
            }
            stress >= 1 && !ps.contains(PRIMARY_STRESS) && ps.contains(SECONDARY_STRESS) ->
                ps.replace(SECONDARY_STRESS, PRIMARY_STRESS)
            stress > 1 && STRESSES.none { it in ps } -> {
                if (VOWELS.none { it in ps }) ps else restress(PRIMARY_STRESS + ps)
            }
            else -> ps
        }
    }

    /**
     * Moves each stress mark to just before the next vowel, keeping the order
     * of the characters it passes (misaki's `restress`).
     */
    private fun restress(ps: String): String {
        val ips = ps.mapIndexed { i, c -> i.toDouble() to c }.toMutableList()
        val stresses = mutableMapOf<Int, Int>()
        ips.forEachIndexed { i, pair ->
            if (pair.second in STRESSES) {
                val j = (i until ips.size).firstOrNull { ips[it].second in VOWELS }
                if (j != null) stresses[i] = j
            }
        }
        stresses.forEach { (i, j) ->
            ips[i] = (j - 0.5) to ips[i].second
        }
        return ips.sortedWith(compareBy({ it.first }, { it.second })).joinToString("") { it.second.toString() }
    }
}
