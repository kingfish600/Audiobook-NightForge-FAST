package com.forge.nightforgefast.g2p

/**
 * Turns book text into the phoneme string Paradee was trained on.
 *
 * Paradee is a distillation of Kokoro-82M and only ever saw phonemes
 * written the way [misaki](https://github.com/hexgrad/misaki) writes them
 * (Kokoro's own G2P), so this is the contract the TTS engine depends on:
 * IPA-ish phonemes with stress marks, one space between words.
 */
interface Phonemizer {
    /**
     * Phonemes for [text] in [language]. Characters outside the model vocabulary
     * may be dropped; an empty string means nothing speakable was found.
     */
    fun phonemize(text: String, language: SpeechLanguage = SpeechLanguage.ENGLISH): String
}
