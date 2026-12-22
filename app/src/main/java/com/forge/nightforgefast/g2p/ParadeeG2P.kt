package com.forge.nightforgefast.g2p

/**
 * Lexicon, sandhi-context entries and number table for one non-English
 * Paradee language, read from `assets/g2p/multilingual.tsv`.
 */
internal class MultilingualLexicon(
    /** word -> phonemes */
    val words: Map<String, String>,
    /** "word\tletter before\tletter after" -> phonemes (liaison, softening, ...) */
    val context: Map<String, String>,
    /** number piece -> phonemes ("0".."99", "100"..., "thousand", ...) */
    val numbers: Map<String, String>,
)

/**
 * Paradee's own multilingual G2P for Hindi, French and Spanish, a faithful port
 * of `paradee/g2p.py` (`G2P.__call__`, `_words`, `_contexts`, `_hi`, `_fr`,
 * `_es`, `_soften`, `number`).
 *
 * The text is split into whitespace pieces; each piece is stripped of edge
 * punctuation, split into digit and letter runs, and every run becomes either a
 * number reading or a lexicon/model lookup. The letters at the edge of the
 * neighbouring words are passed to the lexicon (French liaison, Spanish
 * softening) and the OOV model fills anything the lexicon does not know.
 */
internal class ParadeeG2P(
    private val oov: OovModel,
    private val lexicons: Map<String, MultilingualLexicon>,
) {
    private data class Piece(val core: String?, val lead: Boolean, val trail: Boolean)

    private sealed interface IdPart {
        data class Text(val value: String) : IdPart
        data class Job(val index: Int) : IdPart
    }

    private data class Plan(val lead: String, val ids: List<IdPart>?, val trail: String)

    private data class Job(val word: String, val before: Char, val after: Char)

    /** Phonemes for [text] in [language] (HINDI, FRENCH or SPANISH). */
    fun phonemize(text: String, language: SpeechLanguage): String {
        val lang = language.modelCode
        var t = text.map { devanagariDigit(it) }.joinToString("")
        t = t.replace('«', '“').replace('»', '”')
        t = ZERO_WIDTH.replace(t, "")
        t = DANDA.replace(t) { it.groupValues[1] + " " }
        if (lang == "fr") t = FR_NBSP.replace(t, "")
        t = PERCENT.replace(t) { m -> m.groupValues[1] + " " + (PERCENT_WORDS[lang] ?: "percent") }

        val rawPieces = t.split(WHITESPACE).filter { it.isNotEmpty() }
        val pieces = rawPieces.map { splitPiece(it) }
        val contexts = contexts(pieces)

        val plans = mutableListOf<Plan>()
        val jobs = mutableListOf<Job>()
        for ((idx, raw) in rawPieces.withIndex()) {
            val core = pieces[idx].core
            val ctx = contexts[idx]
            if (core == null) {
                plans.add(Plan(raw, null, ""))
                continue
            }
            val i = raw.indexOf(core)
            val parts = mutableListOf<Pair<Boolean, String>>() // isNumber to piece
            for (p in PIECE_PARTS.findAll(core).map { it.value }) {
                if (p.all { it.isDigit() }) {
                    parts.add(true to p)
                } else {
                    val stripped = p.trim('-', '.', ',', '/', ':')
                    if (stripped.any { it.isLetterOrDigit() }) parts.add(false to stripped)
                }
            }
            val ids = mutableListOf<IdPart>()
            for ((isNumber, p) in parts) {
                val first = p == parts.first().second
                val last = p == parts.last().second
                if (isNumber) {
                    if (p.length < 10) {
                        ids.add(IdPart.Text(number(p.toInt(), lang, if (first) ctx!!.first else '#')))
                    } else {
                        // a long string of digits is read digit by digit
                        ids.add(IdPart.Text(p.map { number(it.digitToInt(), lang) }.joinToString(" ")))
                    }
                } else {
                    jobs.add(Job(p, if (first) ctx!!.first else '#', if (last) ctx!!.second else '#'))
                    ids.add(IdPart.Job(jobs.size - 1))
                }
            }
            plans.add(Plan(raw.substring(0, i), ids, raw.substring(i + core.length)))
        }

        val resolved = resolveWords(lang, jobs)
        val out = plans.map { plan ->
            if (plan.ids == null) {
                plan.lead
            } else {
                plan.lead + plan.ids.joinToString(" ") { id ->
                    when (id) {
                        is IdPart.Text -> id.value
                        is IdPart.Job -> resolved[id.index] ?: ""
                    }
                } + plan.trail
            }
        }
        return out.joinToString(" ").replace("-", "")
    }

    /** Lexicon (context first), then the OOV model, for each job. */
    private fun resolveWords(lang: String, items: List<Job>): List<String?> {
        val lex = lexicons[lang] ?: return items.map { null }
        val out = items.map { job ->
            val ctx = lex.context["${job.word}\t${job.before}\t${job.after}"]
            if (ctx.isNullOrEmpty()) lex.words[job.word] else ctx
        }.toMutableList()
        val todo = out.indices.filter { out[it] == null }
        if (todo.isNotEmpty()) {
            val modelOut = oov.phonemizeBatch(todo.map { OovItem(items[it].word, items[it].before, items[it].after) }, lang)
            todo.forEachIndexed { k, i -> out[i] = modelOut.getOrNull(k) }
        }
        return out
    }

    // ---- text helpers -----------------------------------------------------

    private fun splitPiece(raw: String): Piece {
        var start = 0
        var end = raw.length
        while (start < end && isEdge(raw[start])) start++
        while (end > start && isEdge(raw[end - 1])) end--
        val core = raw.substring(start, end)
        if (core.isEmpty() || core.none { it.isLetterOrDigit() }) return Piece(null, true, true)
        return Piece(core, start > 0, end < raw.length)
    }

    private fun contexts(pieces: List<Piece>): List<Pair<Char, Char>?> = pieces.mapIndexed { i, p ->
        val core = p.core
        if (core == null) {
            null
        } else {
            val before = if (i == 0 || p.lead || pieces[i - 1].core == null || pieces[i - 1].trail) '#'
            else pieces[i - 1].core!!.last().lowercaseChar()
            val after = if (i == pieces.size - 1 || p.trail || pieces[i + 1].core == null || pieces[i + 1].lead) '#'
            else pieces[i + 1].core!!.first().lowercaseChar()
            before to after
        }
    }

    // ---- numbers ----------------------------------------------------------

    /** Phonemes of [n] in [lang]; Spanish consonants soften after a vowel. */
    private fun number(n: Int, lang: String, before: Char = '#'): String {
        val table = lexicons[lang]?.numbers ?: emptyMap()
        var parts = when (lang) {
            "hi" -> hi(n, table)
            "fr" -> fr(n, table)
            "es" -> es(n, table)
            else -> listOf(n.toString())
        }
        if (lang == "es") {
            val soft = mutableListOf<String>()
            for ((k, p) in parts.withIndex()) {
                soft.add(soften(p, if (k == 0) before else soft.last().lastOrNull() ?: '#'))
            }
            parts = soft
        }
        return parts.joinToString(" ")
    }

    private fun hi(n0: Int, t: Map<String, String>): List<String> {
        if (n0 < 100) return listOf(t[n0.toString()].orEmpty())
        var n = n0
        val out = mutableListOf<String>()
        for ((div, name) in HI_DIVISORS) {
            if (n >= div) {
                out += hi(n / div, t)
                out += t[name].orEmpty()
                n %= div
            }
        }
        if (n >= 100) {
            out += t[(n / 100 * 100).toString()].orEmpty()
            n %= 100
        }
        if (n != 0) out += t[n.toString()].orEmpty()
        return out
    }

    private fun fr(n0: Int, t: Map<String, String>, top: Boolean = true): List<String> {
        var n = n0
        val out = mutableListOf<String>()
        for ((div, one, many) in FR_SCALES) {
            if (n >= div) {
                val q = n / div
                out += if (q == 1) listOf("œ̃") else fr(q, t, false)
                out += t[if (q == 1) one else many].orEmpty()
                n %= div
            }
        }
        if (n >= 1000) {
            val q = n / 1000
            if (q != 1) out += fr(q, t, false)
            out += t["thousand"].orEmpty()
            n %= 1000
        }
        if (n >= 100) {
            out += t[(n / 100 * 100).toString()].orEmpty()
            n %= 100
        }
        if (n != 0 || out.isEmpty()) out += t[n.toString()].orEmpty()
        if (top) {
            // French stresses only the last word of a number
            val last = out.removeAt(out.size - 1)
            out.replaceAll { unstress(it) }
            out.add(last)
        }
        return out
    }

    private fun es(n0: Int, t: Map<String, String>): List<String> {
        var n = n0
        val out = mutableListOf<String>()
        if (n >= 1_000_000) {
            val q = n / 1_000_000
            if (q == 1) {
                out += t["millón"].orEmpty()
            } else {
                out += es(q, t)
                out += t["millones"].orEmpty()
            }
            n %= 1_000_000
        }
        if (n >= 1000) {
            val q = n / 1000
            if (q == 1) {
                out += t["thousand"].orEmpty()
            } else {
                val p = es(q, t).toMutableList()
                // veintiuno mil -> veintiún mil
                if (q % 10 == 1 && q % 100 != 11 && p.last().endsWith("o")) p[p.size - 1] = p.last().dropLast(1)
                out += p
                out += t["thousand"].orEmpty()
            }
            n %= 1000
        }
        if (n >= 100) {
            val h = n / 100 * 100
            n %= 100
            out += t[if (h == 100 && n != 0) "100+" else h.toString()].orEmpty()
        }
        if (n != 0 || out.isEmpty()) out += t[n.toString()].orEmpty()
        return out
    }

    /** Spanish b, d and g become β, ð and ɣ after a vowel (across words too). */
    private fun soften(p0: String, before: Char): String {
        var p = p0
        var i = 0
        while (i < p.length && (p[i] == 'ˈ' || p[i] == 'ˌ')) i++
        if (i >= p.length) return p
        val c = p[i]
        val soft = SOFT[c] ?: return p
        if (before in SOFT_BLOCKERS || (c == 'd' && before == 'l')) return p
        p = p.substring(0, i) + soft + p.substring(i + 1)
        return p
    }

    private fun unstress(s: String): String = s.replace("ˈ", "").replace("ˌ", "")

    private fun isEdge(c: Char): Boolean =
        c in ZERO_WIDTH_CHARS || Character.getType(c) in EDGE_CATEGORIES

    private fun devanagariDigit(c: Char): Char =
        if (c in '\u0966'..'\u096F') ('0' + (c - '\u0966')) else c

    companion object {
        private val WHITESPACE = Regex("""\s+""")
        private val ZERO_WIDTH = Regex("[\u200b\u200c\u200d\ufeff]")
        private val ZERO_WIDTH_CHARS = "\u200b\u200c\u200d\ufeff".toSet()
        private val DANDA = Regex("([।॥])(?=\\S)")
        private val FR_NBSP = Regex("(?<=\\d)[\u00a0\u202f ](?=\\d{3}\\b)")
        private val PERCENT = Regex("(\\d)\\s?%")
        private val PIECE_PARTS = Regex("\\d+|[^\\d]+")
        private val PERCENT_WORDS = mapOf("hi" to "प्रतिशत", "fr" to "pour cent", "es" to "por ciento")
        private val HI_DIVISORS = listOf(10_000_000 to "crore", 100_000 to "lakh", 1000 to "thousand")
        private val FR_SCALES = listOf(
            Triple(1_000_000_000, "milliard", "milliards"),
            Triple(1_000_000, "million", "millions"),
        )
        private val SOFT = mapOf('b' to 'β', 'd' to 'ð', 'ɡ' to 'ɣ')
        private val SOFT_BLOCKERS = "#nmɲŋ".toSet()

        /** Unicode general categories P, S and Z, which count as word edges. */
        private val EDGE_CATEGORIES = setOf(
            Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
            Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
            Character.OTHER_PUNCTUATION, Character.MATH_SYMBOL, Character.CURRENCY_SYMBOL,
            Character.MODIFIER_SYMBOL, Character.OTHER_SYMBOL, Character.SPACE_SEPARATOR,
            Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR,
        ).map { it.toInt() }.toSet()
    }
}
