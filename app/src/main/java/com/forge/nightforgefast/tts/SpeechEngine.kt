package com.forge.nightforgefast.tts

/**
 * The synthesis contract the conversion worker and previews use.
 *
 * One engine instance stays warm for the life of the process (creating the
 * native session per utterance is the classic cause of "laggy" TTS).
 */
interface SpeechEngine {
    /** Native output rate of the engine in Hz. */
    val sampleRate: Int

    val isLoaded: Boolean

    /** Loads the bundled model. Returns null on success, else a human-readable error. */
    fun load(numThreads: Int = 2): String?

    /**
     * Synthesizes [text] into mono float PCM at [sampleRate], or null when the
     * engine is not loaded / inference failed. [speed] 1.0 is normal; > 1 is faster.
     * [voice] is the model's speaker index (0 when the model has one voice).
     * [easeStart] applies the sentence-start pitch easing (see ProsodyShaper):
     * true when [text] starts a sentence / utterance, false for a mid-sentence
     * continuation cut out of a long sentence.
     */
    fun synthesize(text: String, speed: Float = 1.0f, voice: Int = 0, easeStart: Boolean = true): FloatArray?

    /** Terminal: frees the native session. */
    fun release()
}
