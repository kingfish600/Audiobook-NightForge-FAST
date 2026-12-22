package com.forge.nightforgefast.g2p

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer

/**
 * One OOV model request: a word plus the neighbouring letters, `#` when the
 * word starts/ends a phrase (they matter for French liaison and Spanish
 * softening).
 */
internal data class OovItem(val word: String, val before: Char = '#', val after: Char = '#')

/**
 * Out-of-vocabulary fallback: phonemes for a word the lexicon does not know.
 * Kept behind an interface so the pure pipeline can be unit-tested without
 * ONNX Runtime.
 */
internal interface OovModel {
    /**
     * Phonemes for [word] (punctuation around it preserved), or null when
     * nothing was readable. [language] is a Paradee model code (`en-us`, `hi`,
     * `fr`, `es`).
     */
    fun phonemize(word: String, language: String = "en-us", before: Char = '#', after: Char = '#'): String?

    /** Batch form of [phonemize]; the default implementation just loops. */
    fun phonemizeBatch(items: List<OovItem>, language: String = "en-us"): List<String?> =
        items.map { phonemize(it.word, language, it.before, it.after) }
}

/** CTC greedy decoding shared by the ONNX model and its tests. */
internal object CtcDecoder {
    /**
     * Merges repeated ids and drops blanks (id 0), reading only the first
     * `3 * rowLength` steps (the model emits three output steps per input
     * character).
     */
    fun decode(ids: LongArray, rowLength: Int, outs: List<String>): String {
        val sb = StringBuilder()
        var prev = 0L
        for (k in ids.take(3 * rowLength)) {
            if (k != prev && k != 0L) sb.append(outs.getOrElse(k.toInt()) { "" })
            prev = k
        }
        return sb.toString()
    }
}

/**
 * The Paradee OOV G2P model (`g2p.onnx`) through ONNX Runtime.
 *
 * The model reads one word plus the letters around it and writes misaki-style
 * phonemes (already CTC-decoded to ids by the exported graph). The session is
 * created on first use and reused afterwards; creating it is the expensive
 * part, so [MisakiG2P] keeps one instance for the process.
 */
internal class ParadeeOovModel(
    private val ins: List<String>,
    private val outs: List<String>,
    private val sessionProvider: () -> OrtSession,
) : OovModel, AutoCloseable {

    private val index: Map<String, Int> = ins.withIndex().associate { (i, c) -> c to i }
    private val unk: Int = index.getValue("<unk>")
    private val s1: Int = index.getValue("<s1>")
    private val s2: Int = index.getValue("<s2>")

    @Volatile
    private var session: OrtSession? = null

    private fun session(): OrtSession = session ?: synchronized(this) {
        session ?: sessionProvider().also { session = it }
    }

    override fun phonemize(word: String, language: String, before: Char, after: Char): String? {
        val out = mutableListOf<String>()
        for (piece in word.split(WHITESPACE)) {
            if (piece.isEmpty()) continue
            var start = 0
            var end = piece.length
            while (start < end && isEdge(piece[start])) start++
            while (end > start && isEdge(piece[end - 1])) end--
            val core = piece.substring(start, end)
            if (core.none { it.isLetterOrDigit() }) continue
            val said = model(listOf(OovItem(core, before, after)), language).firstOrNull().orEmpty()
            out.add(piece.substring(0, start) + said + piece.substring(end))
        }
        return if (out.isEmpty()) null else out.joinToString(" ")
    }

    override fun phonemizeBatch(items: List<OovItem>, language: String): List<String?> =
        model(items, language)

    /** Runs the model on a batch of words with the language token and context letters. */
    private fun model(items: List<OovItem>, language: String): List<String> {
        if (items.isEmpty()) return emptyList()
        val langToken = index["<$language>"] ?: index.getValue("<en-us>")
        val rows = items.map { item ->
            val chars = item.word.lowercase().take(MAX_WORD).map { index[it.toString()] ?: unk }
            buildList {
                add(langToken); add(index[item.before.toString()] ?: unk); add(s1)
                addAll(chars)
                add(s2); add(index[item.after.toString()] ?: unk)
            }
        }
        val t = rows.maxOf { it.size }
        val chars = LongArray(rows.size * t)
        val pad = ByteArray(rows.size * t) { 1 }
        rows.forEachIndexed { i, row ->
            row.forEachIndexed { j, id ->
                chars[i * t + j] = id.toLong()
                pad[i * t + j] = 0
            }
        }
        val env = OrtEnvironment.getEnvironment()
        val shape = longArrayOf(rows.size.toLong(), t.toLong())
        val charsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(chars), shape)
        val padTensor = OnnxTensor.createTensor(env, ByteBuffer.wrap(pad), shape, OnnxJavaType.BOOL)
        try {
            val result = session().run(mapOf("chars" to charsTensor, "pad" to padTensor))
            try {
                @Suppress("UNCHECKED_CAST")
                val ids = result.get(0).value as Array<LongArray>
                return rows.indices.map { i -> CtcDecoder.decode(ids[i], rows[i].size, outs) }
            } finally {
                result.close()
            }
        } finally {
            charsTensor.close()
            padTensor.close()
        }
    }

    override fun close() {
        synchronized(this) {
            session?.close()
            session = null
        }
    }

    private fun isEdge(c: Char): Boolean =
        c.isWhitespace() || (!c.isLetterOrDigit() && c != '\'')

    companion object {
        const val MAX_WORD = 60
        private val WHITESPACE = Regex("""\s+""")
    }
}
