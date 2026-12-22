package com.forge.nightforgefast.tts

/**
 * The English voices of Paradee-8M-v1.3, in the model's own speaker order
 * (`voices` in `assets/paradee/config.json`, which matches the released
 * Python package's VOICES list).
 *
 * The model also carries Hindi, French and Spanish voices; this app only
 * offers English because its G2P is the English misaki pipeline.
 */
object ParadeeVoices {

    data class Voice(val index: Int, val name: String, val label: String)

    val ENGLISH: List<Voice> = listOf(
        Voice(0, "af_heart", "US female · flagship"),
        Voice(1, "bf_isabella", "UK female"),
        Voice(2, "am_puck", "US male · playful"),
        Voice(3, "bm_fable", "UK male · warm"),
    )

    fun byName(name: String?): Voice = ENGLISH.firstOrNull { it.name == name } ?: ENGLISH[0]

    fun index(name: String?): Int = byName(name).index
}
