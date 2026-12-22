package com.forge.nightforgefast.g2p

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.Closeable

/**
 * misaki-compatible English G2P for Paradee (Kokoro-distilled).
 *
 * Constructing this is cheap and safe on the main thread: the 1.7 MB lexicon
 * and the ONNX session are only created on the first [phonemize] (or an
 * explicit [load]). [load] is thread-safe and idempotent, so a worker can call
 * it eagerly and UI code can keep using the same instance. The ONNX session is
 * created once and reused for every OOV word until [close].
 *
 * Output is misaki's phoneme alphabet (the one Paradee was trained on):
 * IPA-ish phonemes with `ˈ`/`ˌ` stress, one space between words, punctuation
 * kept as-is.
 */
class MisakiG2P(private val context: Context) : Phonemizer, Closeable {

    private val lock = Any()

    @Volatile
    private var core: EnglishG2P? = null

    @Volatile
    private var oov: ParadeeOovModel? = null

    @Volatile
    private var loadError: String? = null

    @Volatile
    private var attempted = false

    /**
     * Loads the lexicon and prepares the OOV model. Returns null on success or
     * a human-readable error (in which case [phonemize] returns "").
     */
    fun load(): String? {
        if (core != null) return null
        synchronized(lock) {
            core?.let { return null }
            if (attempted) return loadError
            attempted = true
            return try {
                val assets = G2PAssets(context.applicationContext)
                val lexicon = assets.loadLexicon()
                val (ins, outs) = assets.loadOovVocab()
                val appContext = context.applicationContext
                val model = ParadeeOovModel(ins, outs) {
                    val bytes = G2PAssets(appContext).openOnnx().use { it.readBytes() }
                    val env = OrtEnvironment.getEnvironment()
                    val options = OrtSession.SessionOptions()
                    try {
                        options.setIntraOpNumThreads(2)
                        options.setInterOpNumThreads(1)
                        env.createSession(bytes, options)
                    } finally {
                        options.close()
                    }
                }
                oov = model
                core = EnglishG2P(lexicon, MjTokenizer(), model)
                loadError = null
                null
            } catch (e: Exception) {
                loadError = "G2P load failed: ${e.message ?: e.javaClass.simpleName}"
                loadError
            }
        }
    }

    override fun phonemize(text: String): String {
        if (load() != null) return ""
        return core!!.phonemize(text)
    }

    /** Frees the ONNX session; the instance can still be used afterwards (it reloads). */
    override fun close() {
        synchronized(lock) {
            oov?.close()
            oov = null
            core = null
            attempted = false
            loadError = null
        }
    }
}
