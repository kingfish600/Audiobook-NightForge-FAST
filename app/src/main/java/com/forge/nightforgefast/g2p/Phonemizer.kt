package com.forge.nightforgefast.g2p

/**
 * Turns book text into the phoneme string Paradee was trained on.
 *
 * Paradee-8M-v1.1 is a distillation of Kokoro-82M and only ever saw phonemes
 * written the way [misaki](https://github.com/hexgrad/misaki) writes them
 * (Kokoro's own G2P), so this is the contract the TTS engine depends on:
 * IPA-ish phonemes with stress marks, one space between words.
 */
interface Phonemizer {
    /**
     * Phonemes for [text]. Characters outside the model vocabulary may be
     * dropped; an empty string means nothing speakable was found.
     */
    fun phonemize(text: String): String
}
