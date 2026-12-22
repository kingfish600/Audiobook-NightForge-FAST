package com.forge.nightforgefast.g2p

import java.math.BigDecimal
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * English number names, a small port of the parts of `num2words` misaki uses
 * (`cardinal`, `ordinal`, `year` and floats), plus misaki's `get_number`
 * which turns them into phonemes.
 */
internal object NumToWords {

    /** Low word names, 0..20 (index == value). */
    private val LOW = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty",
    )
    private val TENS = listOf(90L to "ninety", 80L to "eighty", 70L to "seventy", 60L to "sixty",
        50L to "fifty", 40L to "forty", 30L to "thirty", 20L to "twenty")
    private val SCALES = listOf(
        1_000_000_000_000_000_000L to "quintillion",
        1_000_000_000_000_000L to "quadrillion",
        1_000_000_000_000L to "trillion",
        1_000_000_000L to "billion",
        1_000_000L to "million",
        1000L to "thousand",
    )

    private val ORDS = mapOf(
        "one" to "first", "two" to "second", "three" to "third", "four" to "fourth", "five" to "fifth",
        "six" to "sixth", "seven" to "seventh", "eight" to "eighth", "nine" to "ninth", "ten" to "tenth",
        "eleven" to "eleventh", "twelve" to "twelfth",
    )

    /** A merge node: either a finished (text, value) pair or a nested group. */
    private sealed interface Node {
        data class P(val text: String, val num: Long) : Node
        data class G(val items: List<Node>) : Node
    }

    /**
     * num2words' `splitnum`: finds the largest card <= [value] and splits
     * recursively around it. We keep num2words' card order so the merge
     * results are identical.
     */
    private fun splitnum(value: Long): List<Node> {
        val cards = cardList()
        for ((card, text) in cards) {
            if (card > value) continue
            val out = mutableListOf<Node>()
            val div: Long
            val mod: Long
            if (value == 0L) {
                div = 1
                mod = 0
            } else {
                div = value / card
                mod = value % card
            }
            if (div == 1L) out.add(Node.P("one", 1))
            else out.add(Node.G(splitnum(div)))
            out.add(Node.P(text, card))
            if (mod != 0L) out.add(Node.G(splitnum(mod)))
            return out
        }
        return listOf(Node.P("zero", 0))
    }

    private fun cardList(): List<Pair<Long, String>> {
        val cards = mutableListOf<Pair<Long, String>>()
        cards += SCALES
        cards += 100L to "hundred"
        cards += TENS
        // 20..0 in descending order, then 0
        for (n in 20 downTo 1) cards += n.toLong() to LOW[n]
        cards += 0L to "zero"
        return cards
    }

    private fun merge(l: Node.P, r: Node.P): Node.P {
        val (ltext, lnum) = l
        val (rtext, rnum) = r
        return when {
            lnum == 1L && rnum < 100 -> Node.P(rtext, rnum)
            100 > lnum && lnum > rnum -> Node.P("$ltext-$rtext", lnum + rnum)
            lnum >= 100 && 100 > rnum -> Node.P("$ltext and $rtext", lnum + rnum)
            rnum > lnum -> Node.P("$ltext $rtext", lnum * rnum)
            else -> Node.P("$ltext, $rtext", lnum + rnum)
        }
    }

    /** num2words' `clean`: merge pairs left to right, recursing into groups. */
    private fun clean(nodes: List<Node>): Node.P {
        var valNodes = nodes
        while (valNodes.size != 1) {
            val out = mutableListOf<Node>()
            val left = valNodes[0]
            val right = valNodes.getOrNull(1)
            if (left is Node.P && right is Node.P) {
                out.add(merge(left, right))
                if (valNodes.size > 2) out.add(Node.G(valNodes.drop(2)))
            } else {
                for (elem in valNodes) {
                    when (elem) {
                        is Node.G -> if (elem.items.size == 1) out.add(elem.items[0]) else out.add(clean(elem.items))
                        is Node.P -> out.add(elem)
                    }
                }
            }
            valNodes = out
        }
        return valNodes[0] as Node.P
    }

    /** Cardinal name of a non-negative integer, e.g. 1234 -> "one thousand, two hundred and thirty-four". */
    fun cardinal(value: Long): String {
        if (value < 0) return "minus " + cardinal(-value)
        if (value >= 1_000_000_000_000_000_000L) return value.toString() // beyond our scale names
        return clean(splitnum(value)).text
    }

    /** Cardinal name of a float, digits after the point read one by one. */
    fun cardinalFloat(value: Double): String {
        val pre = value.toLong()
        val bd = BigDecimal(value.toString())
        val precision = bd.scale().coerceAtLeast(0)
        var post = abs(value - pre) * Math.pow(10.0, precision.toDouble())
        post = if (abs(post.roundToInt() - post) < 0.01) post.roundToInt().toDouble() else floor(post)
        val postStr = post.toLong().toString().padStart(precision, '0')
        val out = mutableListOf(cardinal(pre))
        if (precision > 0) out.add("point")
        for (c in postStr) out.add(cardinal(c.digitToInt().toLong()))
        return out.joinToString(" ")
    }

    /** Ordinal name: the last word of the cardinal is ordinalized. */
    fun ordinal(value: Long): String {
        val words = cardinal(value).split(' ').toMutableList()
        val lastWords = words.last().split('-').toMutableList()
        var last = lastWords.last().lowercase()
        last = ORDS[last] ?: (if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th")
        lastWords[lastWords.size - 1] = last
        words[words.size - 1] = lastWords.joinToString("-")
        return words.joinToString(" ")
    }

    /** Year reading: "nineteen ninety-nine", "two thousand and five", "eleven hundred". */
    fun year(value: Long): String {
        var v = value
        if (v < 0) v = -v
        val high = v / 100
        val low = v % 100
        if (high == 0L || (high % 10 == 0L && low < 10) || high >= 100) return cardinal(v)
        val highText = cardinal(high)
        val lowText = when {
            low == 0L -> "hundred"
            low < 10 -> "oh-" + cardinal(low)
            else -> cardinal(low)
        }
        return "$highText $lowText"
    }
}

/**
 * misaki's `Lexicon.get_number`: the phonemes of a number token, including
 * currency amounts, years, ordinals and decimals.
 */
internal class NumberExpander(private val lexicon: MisakiLexicon) {

    private fun lookup(w: String, stress: Double? = null): Pair<String?, Int?> =
        lexicon.lookup(w, null, stress, null)

    /** Adds a lexicon lookup to [result], tolerating a miss (the Python would crash). */
    private fun MutableList<Pair<String, Int>>.addLookup(w: String, stress: Double? = null) {
        val (ps, rating) = lookup(w, stress)
        add((ps ?: "") to (rating ?: 4))
    }

    /** Port of `Lexicon.is_number` (suffixes like -s/-ed/-ing and ordinals stripped first). */
    fun isNumber(word: String, isHead: Boolean): Boolean {
        if (word.none { it.isDigit() }) return false
        var w = word
        val suffixes = listOf("ing", "'d", "ed", "'s", "st", "nd", "rd", "th", "s")
        for (s in suffixes) {
            if (w.endsWith(s)) {
                w = w.dropLast(s.length)
                break
            }
        }
        return w.withIndex().all { (i, c) ->
            c.isDigit() || c == ',' || c == '.' || (isHead && i == 0 && c == '-')
        }
    }

    /** Port of `Lexicon.get_number`. */
    fun expand(word0: String, currency: String?, isHead: Boolean, numFlags: String): Pair<String?, Int?> {
        var word = word0
        val suffixMatch = Regex("[a-z']+$").find(word)
        val suffix = suffixMatch?.value
        if (suffix != null) word = word.dropLast(suffix.length)
        val result = mutableListOf<Pair<String, Int>>()

        fun extendNum(num: String, first: Boolean = true, escape: Boolean = false) {
            val text = if (escape) num else NumToWords.cardinal(num.toLong())
            val splits = text.split(Regex("[^a-z]+")).filter { it.isNotEmpty() }
            for ((i, w) in splits.withIndex()) {
                if (w != "and" || '&' in numFlags) {
                    if (first && i == 0 && splits.size > 1 && w == "one" && 'a' in numFlags) {
                        result.add("ə" to 4)
                    } else {
                        val (ps, r) = lookup(w, if (w == "point") -2.0 else null)
                        result.add((ps ?: "") to (r ?: 4))
                    }
                } else if (w == "and" && 'n' in numFlags && result.isNotEmpty()) {
                    result[result.size - 1] = result.last().first + "ən" to result.last().second
                }
            }
        }

        if (word.startsWith("-")) {
            result.addLookup("minus")
            word = word.drop(1)
        }

        val ordinalSuffix = suffix?.lowercase() in setOf("st", "nd", "rd", "th")
        when {
            word.all { it.isDigit() } && ordinalSuffix ->
                extendNum(NumToWords.ordinal(word.toLong()), escape = true)
            result.isEmpty() && word.length == 4 && currency !in MisakiLexicon.CURRENCIES && word.all { it.isDigit() } ->
                extendNum(NumToWords.year(word.toLong()), escape = true)
            !isHead && '.' !in word -> {
                val num = word.replace(",", "")
                when {
                    num[0] == '0' || num.length > 3 -> num.forEach { extendNum(it.toString(), first = false) }
                    num.length == 3 && !num.endsWith("00") -> {
                        extendNum(num[0].toString())
                        if (num[1] == '0') {
                            result.addLookup("O", -2.0)
                            extendNum(num[2].toString(), first = false)
                        } else {
                            extendNum(num.substring(1), first = false)
                        }
                    }
                    else -> extendNum(num)
                }
            }
            word.count { it == '.' } > 1 || !isHead -> {
                var first = true
                for (num in word.replace(",", "").split('.')) {
                    if (num.isEmpty()) {
                        // nothing
                    } else if (num[0] == '0' || (num.length != 2 && num.drop(1).any { it != '0' })) {
                        num.forEach { extendNum(it.toString(), first = false) }
                    } else {
                        extendNum(num, first = first)
                    }
                    first = false
                }
            }
            currency in MisakiLexicon.CURRENCIES && MisakiLexicon.isCurrency(word) -> {
                var pairs = word.replace(",", "").split('.')
                    .map { it }
                    .zip(MisakiLexicon.CURRENCIES.getValue(currency!!).toList())
                    .map { (num, unit) -> (if (num.isNotEmpty()) num.toInt() else 0) to unit }
                if (pairs.size > 1) {
                    if (pairs[1].first == 0) pairs = pairs.subList(0, 1)
                    else if (pairs[0].first == 0) pairs = pairs.subList(1, pairs.size)
                }
                for ((i, pair) in pairs.withIndex()) {
                    val (num, unit) = pair
                    if (i > 0) result.addLookup("and")
                    extendNum(num.toString(), first = i == 0)
                    val (ps, r) = if (abs(num) != 1 && unit != "pence") {
                        lexicon.stemS(unit + "s", null, null, null)
                    } else {
                        lookup(unit)
                    }
                    result.add((ps ?: "") to (r ?: 4))
                }
            }
            else -> {
                word = when {
                    word.all { it.isDigit() } -> NumToWords.cardinal(word.toLong())
                    '.' !in word ->
                        if (ordinalSuffix) NumToWords.ordinal(word.replace(",", "").toLong())
                        else NumToWords.cardinal(word.replace(",", "").toLong())
                    else -> {
                        val w = word.replace(",", "")
                        if (w.startsWith(".")) {
                            "point " + w.drop(1).map { NumToWords.cardinal(it.digitToInt().toLong()) }.joinToString(" ")
                        } else {
                            NumToWords.cardinalFloat(w.toDouble())
                        }
                    }
                }
                extendNum(word, escape = true)
            }
        }
        if (result.isEmpty()) return null to null
        val ps = result.joinToString(" ") { it.first }
        val rating = result.minOf { it.second }
        return when {
            suffix == "s" || suffix == "'s" -> lexicon.stemS(ps, null, null, null).let { it.first to rating }
            suffix == "ed" || suffix == "'d" -> lexicon.stemEd(ps, null, null, null).let { it.first to rating }
            suffix == "ing" -> lexicon.stemIng(ps, null, null, null).let { it.first to rating }
            else -> ps to rating
        }
    }

    /** misaki's `Lexicon.append_currency`. */
    fun appendCurrency(ps: String, currency: String?): String {
        val units = MisakiLexicon.CURRENCIES[currency] ?: return ps
        val currencyPs = lexicon.stemS(units.first + "s", null, null, null).first ?: return ps
        return "$ps $currencyPs"
    }
}
