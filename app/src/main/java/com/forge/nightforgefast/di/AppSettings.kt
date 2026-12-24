package com.forge.nightforgefast.di

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Small typed wrapper over SharedPreferences, exposed as StateFlows for Compose. */
class AppSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("forge_settings", Context.MODE_PRIVATE)

    private val _uiLanguage = MutableStateFlow(
        UiLanguage.fromTag(prefs.getString(LocaleHelper.KEY_UI_LANGUAGE, UiLanguage.ENGLISH.tag)),
    )
    val uiLanguage: StateFlow<UiLanguage> = _uiLanguage.asStateFlow()

    private val _numThreads = MutableStateFlow(prefs.getInt(KEY_THREADS, 2))
    val numThreads: StateFlow<Int> = _numThreads.asStateFlow()

    // Apple-style chapter track in single-file .m4b exports. Some vendor media
    // stacks native-abort on timed-text tracks (uncatchable), so users can force
    // legacy-chapters-only. Default: on.
    private val _appleChapters = MutableStateFlow(prefs.getBoolean(KEY_APPLE_CHAPTERS, false))
    val appleChapters: StateFlow<Boolean> = _appleChapters.asStateFlow()
    fun setAppleChapters(v: Boolean) { prefs.edit().putBoolean(KEY_APPLE_CHAPTERS, v).apply(); _appleChapters.value = v }

    private val _requireCharging = MutableStateFlow(prefs.getBoolean(KEY_CHARGING, false))
    val requireCharging: StateFlow<Boolean> = _requireCharging.asStateFlow()

    private val _segmentChars = MutableStateFlow(prefs.getInt(KEY_SEGMENT, 280))
    val segmentChars: StateFlow<Int> = _segmentChars.asStateFlow()

    // Sentence-start pitch easing in semitones; 0 = off. Tests the r/tts
    // listener suggestion for the per-sentence "rising onset" artefact.
    private val _prosodySemitones = MutableStateFlow(
        prefs.getFloat(KEY_PROSODY, com.forge.nightforgefast.audio.ProsodyShaper.DEFAULT_SEMITONES)
    )
    val prosodySemitones: StateFlow<Float> = _prosodySemitones.asStateFlow()

    // Trim the model's dead air around sentences and insert punctuation-sized
    // pauses instead (see PauseShaper). Default on for the beta.
    private val _pauseShaping = MutableStateFlow(prefs.getBoolean(KEY_PAUSE_SHAPING, true))
    val pauseShaping: StateFlow<Boolean> = _pauseShaping.asStateFlow()

    fun setPauseShaping(v: Boolean) {
        prefs.edit().putBoolean(KEY_PAUSE_SHAPING, v).apply()
        _pauseShaping.value = v
    }

    fun setProsodySemitones(v: Float) {
        val clamped = if (v.isNaN()) 0f
        else v.coerceIn(0f, com.forge.nightforgefast.audio.ProsodyShaper.MAX_SEMITONES)
        prefs.edit().putFloat(KEY_PROSODY, clamped).apply()
        _prosodySemitones.value = clamped
    }

    private val _codec = MutableStateFlow(prefs.getString(KEY_CODEC, "aac") ?: "aac")
    val codec: StateFlow<String> = _codec.asStateFlow()

    // "off" | "day" | "night" — migrates the old boolean toggle (true -> night)
    private val _forgeScreen = MutableStateFlow(
        when {
            prefs.contains(KEY_FORGE_SCREEN) ->
                prefs.getString(KEY_FORGE_SCREEN, "off") ?: "off"
            prefs.getBoolean(KEY_KEEP_SCREEN_AWAKE, false) -> "night"
            else -> "off"
        }
    )
    val forgeScreen: StateFlow<String> = _forgeScreen.asStateFlow()
    private val _exportTreeUri = MutableStateFlow(prefs.getString(KEY_EXPORT_TREE, null))
    val exportTreeUri: StateFlow<String?> = _exportTreeUri.asStateFlow()

    fun setUiLanguage(v: UiLanguage) {
        prefs.edit().putString(LocaleHelper.KEY_UI_LANGUAGE, v.tag).apply()
        _uiLanguage.value = v
    }

    fun setNumThreads(v: Int) { prefs.edit().putInt(KEY_THREADS, v).apply(); _numThreads.value = v }
    fun setRequireCharging(v: Boolean) { prefs.edit().putBoolean(KEY_CHARGING, v).apply(); _requireCharging.value = v }
    fun setCodec(v: String) { prefs.edit().putString(KEY_CODEC, v).apply(); _codec.value = v }
    fun setForgeScreen(v: String) {
        prefs.edit().putString(KEY_FORGE_SCREEN, v)
            .remove(KEY_KEEP_SCREEN_AWAKE).apply()
        _forgeScreen.value = v
    }
    fun setExportTreeUri(v: String?) {
        prefs.edit().putString(KEY_EXPORT_TREE, v).apply(); _exportTreeUri.value = v
    }
    fun setSegmentChars(v: Int) {
        val snapped = (v / 40) * 40
        prefs.edit().putInt(KEY_SEGMENT, snapped).apply(); _segmentChars.value = snapped
    }

    companion object {
        const val KEY_THREADS = "num_threads"
        const val KEY_CHARGING = "require_charging"
        const val KEY_SEGMENT = "segment_chars"
        const val KEY_PROSODY = "prosody_semitones"
        const val KEY_PAUSE_SHAPING = "pause_shaping"
        const val KEY_CODEC = "audio_codec"
        const val KEY_EXPORT_TREE = "export_tree_uri"
        const val KEY_KEEP_SCREEN_AWAKE = "keep_screen_awake"   // legacy boolean, migrated
        const val KEY_FORGE_SCREEN = "forge_screen"
        const val KEY_APPLE_CHAPTERS = "apple_chapters"
    }
}
