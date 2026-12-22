package com.forge.nightforgefast.g2p

/**
 * Languages the bundled Paradee-8M-v1.3 model can speak.
 *
 * English is the app default. The model itself carries English, Hindi, French
 * and Spanish voices; the G2P layer picks the phoneme pipeline by language.
 */
enum class SpeechLanguage(
    /** Language token of the Paradee G2P model (`<en-us>`, `<hi>`, ...). */
    val modelCode: String,
    /** English name, used in logs and settings. */
    val displayName: String,
    /** Name shown in the language picker, in the language itself. */
    val nativeName: String,
) {
    ENGLISH("en-us", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी"),
    FRENCH("fr", "French", "Français"),
    SPANISH("es", "Spanish", "Español"),
    ;

    val isEnglish: Boolean get() = this == ENGLISH

    companion object {
        fun fromModelCode(code: String?): SpeechLanguage =
            entries.firstOrNull { it.modelCode.equals(code, ignoreCase = true) } ?: ENGLISH
    }
}
