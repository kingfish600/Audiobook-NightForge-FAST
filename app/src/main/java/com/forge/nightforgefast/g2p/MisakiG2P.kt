package com.forge.nightforgefast.g2p

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import java.io.Closeable

/**
 * G2P for Paradee: misaki-compatible English, plus Paradee's own Hindi,
 * French and Spanish pipelines.
 *
 * Constructing this is cheap and safe on the main thread: the lexicons and the
 * ONNX session are only created on the first [phonemize] (or an explicit
 * [load]). [load] is thread-safe and idempotent, so a worker can call it
 * eagerly and UI code can keep using the same instance. The ONNX session is
 * created once and reused for every OOV word until [close].
 *
 * English keeps misaki's phoneme alphabet; the other languages use Paradee's
 * own G2P (lexicon + the same ONNX model), which is what Paradee-8M-v1.3 was
 * trained on.
 */
class MisakiG2P(private val context: Context) : Phonemizer, Closeable {

    private val lock = Any()

    @Volatile
    private var english: EnglishG2P? = null

    @Volatile
    private var multilingual: ParadeeG2P? = null

    @Volatile
    private var oov: ParadeeOovModel? = null

    @Volatile
    private var loadError: String? = null

    @Volatile
    private var attempted = false

    /**
     * Loads the lexicons and prepares the OOV model. Returns null on success or
     * a human-readable error (in which case [phonemize] returns "").
     */
    fun load(): String? {
        if (english != null) return null
        synchronized(lock) {
            english?.let { return null }
            if (attempted) return loadError
            attempted = true
            return try {
                val assets = G2PAssets(context.applicationContext)
                val lexicon = assets.loadLexicon()
                val multilingualLexicons = assets.loadMultilingual()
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
                english = EnglishG2P(lexicon, MjTokenizer(), model)
                multilingual = ParadeeG2P(model, multilingualLexicons)
                loadError = null
                null
            } catch (e: Exception) {
                loadError = "G2P load failed: ${e.message ?: e.javaClass.simpleName}"
                loadError
            }
        }
    }

    override fun phonemize(text: String, language: SpeechLanguage): String {
        if (load() != null) return ""
        return if (language.isEnglish) english!!.phonemize(text) else multilingual!!.phonemize(text, language)
    }

    /** Frees the ONNX session; the instance can still be used afterwards (it reloads). */
    override fun close() {
        synchronized(lock) {
            oov?.close()
            oov = null
            english = null
            multilingual = null
            attempted = false
            loadError = null
        }
    }
}
