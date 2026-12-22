package com.forge.nightforgefast.tts

import androidx.annotation.StringRes
import com.forge.nightforgefast.R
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
        @StringRes val labelRes: Int,
    )

    val ALL: List<Voice> = listOf(
        Voice(0, "af_heart", SpeechLanguage.ENGLISH, R.string.voice_label_af_heart),
        Voice(1, "bf_isabella", SpeechLanguage.ENGLISH, R.string.voice_label_bf_isabella),
        Voice(2, "am_puck", SpeechLanguage.ENGLISH, R.string.voice_label_am_puck),
        Voice(3, "bm_fable", SpeechLanguage.ENGLISH, R.string.voice_label_bm_fable),
        Voice(4, "hf_alpha", SpeechLanguage.HINDI, R.string.voice_label_hf_alpha),
        Voice(5, "hm_omega", SpeechLanguage.HINDI, R.string.voice_label_hm_omega),
        Voice(6, "ff_siwis", SpeechLanguage.FRENCH, R.string.voice_label_ff_siwis),
        Voice(7, "em_alex", SpeechLanguage.SPANISH, R.string.voice_label_em_alex),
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
