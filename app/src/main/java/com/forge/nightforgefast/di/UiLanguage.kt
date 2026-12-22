package com.forge.nightforgefast.di

/**
 * Language of the app interface (not of the audiobook - that is picked per
 * book from the voice/language chips). English is the default.
 */
enum class UiLanguage(
    /** BCP-47 language tag. */
    val tag: String,
    val displayName: String,
    /** Name in the language itself, for the picker. */
    val nativeName: String,
) {
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी"),
    FRENCH("fr", "French", "Français"),
    SPANISH("es", "Spanish", "Español"),
    ;

    companion object {
        fun fromTag(tag: String?): UiLanguage =
            entries.firstOrNull { it.tag == (tag ?: "") } ?: ENGLISH
    }
}
