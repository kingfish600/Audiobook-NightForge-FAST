package com.forge.nightforgefast.tts

import com.forge.nightforgefast.g2p.SpeechLanguage

/**
 * The voices of Paradee-8M-v1.3, in the model's own speaker order (`voices`
 * in `assets/paradee/config.json`, which matches the released Python
 * package's VOICES list).
 *
 * English is the app default; Hindi, French and Spanish are selected from the
 * language picker on the book screen.
 */
object ParadeeVoices {

    data class Voice(
        val index: Int,
        val name: String,
        val language: SpeechLanguage,
        val label: String,
    )

    val ALL: List<Voice> = listOf(
        Voice(0, "af_heart", SpeechLanguage.ENGLISH, "US female · flagship"),
        Voice(1, "bf_isabella", SpeechLanguage.ENGLISH, "UK female"),
        Voice(2, "am_puck", SpeechLanguage.ENGLISH, "US male · playful"),
        Voice(3, "bm_fable", SpeechLanguage.ENGLISH, "UK male · warm"),
        Voice(4, "hf_alpha", SpeechLanguage.HINDI, "Hindi female"),
        Voice(5, "hm_omega", SpeechLanguage.HINDI, "Hindi male"),
        Voice(6, "ff_siwis", SpeechLanguage.FRENCH, "French female"),
        Voice(7, "em_alex", SpeechLanguage.SPANISH, "Spanish male"),
    )

    fun byName(name: String?): Voice = ALL.firstOrNull { it.name == name } ?: ALL[0]

    fun byIndex(index: Int): Voice = ALL.firstOrNull { it.index == index } ?: ALL[0]

    fun index(name: String?): Int = byName(name).index

    fun forLanguage(language: SpeechLanguage): List<Voice> =
        ALL.filter { it.language == language }

    /** First voice of [language] - what picking a language selects. */
    fun defaultFor(language: SpeechLanguage): Voice =
        forLanguage(language).firstOrNull() ?: ALL[0]
}
