package com.forge.nightforgefast.g2p

import ai.onnxruntime.OnnxJavaType
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.LongBuffer

/**
 * Out-of-vocabulary fallback: phonemes for a word the lexicon does not know.
 * Kept behind an interface so the pure pipeline can be unit-tested without
 * ONNX Runtime.
 */
internal interface OovModel {
    /** Phonemes for [word] (punctuation around it preserved), or null when nothing was readable. */
    fun phonemize(word: String): String?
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
    private val langToken: Int = index.getValue("<en-us>")
    private val s1: Int = index.getValue("<s1>")
    private val s2: Int = index.getValue("<s2>")
    private val hash: Int = index["#"] ?: unk

    @Volatile
    private var session: OrtSession? = null

    private fun session(): OrtSession = session ?: synchronized(this) {
        session ?: sessionProvider().also { session = it }
    }

    override fun phonemize(word: String): String? {
        val out = mutableListOf<String>()
        for (piece in word.split(WHITESPACE)) {
            if (piece.isEmpty()) continue
            var start = 0
            var end = piece.length
            while (start < end && isEdge(piece[start])) start++
            while (end > start && isEdge(piece[end - 1])) end--
            val core = piece.substring(start, end)
            if (core.none { it.isLetterOrDigit() }) continue
            val said = model(listOf(core)).firstOrNull().orEmpty()
            out.add(piece.substring(0, start) + said + piece.substring(end))
        }
        return if (out.isEmpty()) null else out.joinToString(" ")
    }

    /** Runs the model on a batch of words; context letters are "#" like Paradee's English fallback. */
    private fun model(words: List<String>): List<String> {
        if (words.isEmpty()) return emptyList()
        val rows = words.map { word ->
            val chars = word.lowercase().take(MAX_WORD).map { index[it.toString()] ?: unk }
            buildList {
                add(langToken); add(hash); add(s1)
                addAll(chars)
                add(s2); add(hash)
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
