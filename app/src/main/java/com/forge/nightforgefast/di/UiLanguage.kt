package com.forge.nightforgefast.di

/**
 * Language of the app interface (not of the audiobook - that is picked per
 * book from the voice/language chips).
 *
 * [SYSTEM] follows the device language and falls back to English when the
 * device speaks something we have no translation for.
 */
enum class UiLanguage(
    /** BCP-47 tag, or "" to follow the system. */
    val tag: String,
    val displayName: String,
    /** Name in the language itself, for the picker. */
    val nativeName: String,
) {
    SYSTEM("", "System default", "System default"),
    ENGLISH("en", "English", "English"),
    HINDI("hi", "Hindi", "हिन्दी"),
    FRENCH("fr", "French", "Français"),
    SPANISH("es", "Spanish", "Español"),
    ;

    companion object {
        fun fromTag(tag: String?): UiLanguage =
            entries.firstOrNull { it.tag == (tag ?: "") } ?: SYSTEM
    }
}
