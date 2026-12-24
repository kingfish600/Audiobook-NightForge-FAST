package com.forge.nightforgefast.tts

import android.media.AudioFormat
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import com.forge.nightforgefast.ForgeApp
import com.forge.nightforgefast.g2p.SpeechLanguage
import com.forge.nightforgefast.util.TextOps
import java.util.Locale

/**
 * Android system TTS engine wrapper around the in-app Paradee engine.
 *
 * This is what makes NightForge FAST appear under system
 * Settings -> Text-to-speech output so any reading app can speak with our
 * voices, not just our own reader. It is our own implementation of the public
 * [TextToSpeechService] API; the incoming text is split with the same
 * sentence-aware [TextOps.sentences] as live listening, so each sentence gets
 * its own punctuation pause and its own sentence-start pitch easing.
 *
 * Voices map 1:1 to [ParadeeVoices]: `af_heart`, `bf_isabella`, `am_puck`,
 * `bm_fable` (English US/UK), `hf_alpha`, `hm_omega` (Hindi), `ff_siwis`
 * (French), `em_alex` (Spanish). `request.speechRate` (100 = normal) is mapped
 * onto the model's speed parameter, clamped to 0.5x-2.0x; pitch is not applied
 * yet (the model has no pitch input).
 *
 * TextToSpeechService calls [onSynthesizeText] on its own single synthesis
 * thread and requires the callback to be used synchronously inside that call
 * (holding it for another thread makes every callback method fail), so the
 * synthesis loop below is deliberately synchronous.
 */
class NightForgeTtsService : TextToSpeechService() {

    @Volatile
    private var loadedVoice: String? = null

    private fun container() = (application as ForgeApp).container

    // ---------------------------------------------------------------- voices

    private fun localeFor(voice: ParadeeVoices.Voice): Locale = when (voice.language) {
        SpeechLanguage.ENGLISH ->
            if (voice.name.startsWith("bf_") || voice.name.startsWith("bm_")) Locale.UK else Locale.US
        SpeechLanguage.HINDI -> Locale("hi", "IN")
        SpeechLanguage.FRENCH -> Locale.FRANCE
        SpeechLanguage.SPANISH -> Locale("es", "ES")
    }

    private fun languageOf(lang: String?): SpeechLanguage = when (lang?.lowercase(Locale.ROOT)) {
        "hi", "hin" -> SpeechLanguage.HINDI
        "fr", "fra", "fre" -> SpeechLanguage.FRENCH
        "es", "spa" -> SpeechLanguage.SPANISH
        else -> SpeechLanguage.ENGLISH
    }

    private fun isSupportedLanguage(lang: String?): Boolean =
        lang?.lowercase(Locale.ROOT) in setOf(
            "en", "eng", "hi", "hin", "fr", "fra", "fre", "es", "spa",
        )

    private fun defaultVoiceFor(lang: String?, country: String?): String {
        val language = languageOf(lang)
        if (language == SpeechLanguage.ENGLISH) {
            return if (country?.uppercase(Locale.ROOT) in setOf("GB", "GBR")) "bf_isabella" else "af_heart"
        }
        return ParadeeVoices.defaultFor(language).name
    }

    override fun onGetLanguage(): Array<String> = arrayOf("eng", "USA", "")

    override fun onGetVoices(): List<Voice> = ParadeeVoices.ALL.map { v ->
        Voice(
            v.name,
            localeFor(v),
            Voice.QUALITY_HIGH,
            Voice.LATENCY_NORMAL,
            /* requiresNetworkConnection = */ false,
            emptySet(),
        )
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (ParadeeVoices.ALL.any { it.name == voiceName }) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int {
        if (!ParadeeVoices.ALL.any { it.name == voiceName }) return TextToSpeech.ERROR
        loadedVoice = voiceName
        return TextToSpeech.SUCCESS
    }

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String =
        defaultVoiceFor(lang, country)

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int =
        if (isSupportedLanguage(lang)) TextToSpeech.LANG_COUNTRY_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        if (!isSupportedLanguage(lang)) return TextToSpeech.LANG_NOT_SUPPORTED
        loadedVoice = defaultVoiceFor(lang, country)
        return TextToSpeech.LANG_COUNTRY_AVAILABLE
    }

    // ------------------------------------------------------------- synthesis

    override fun onStop() {
        // Synthesis is synchronous on the framework's synthesis thread; stop()
        // is queued behind it and discards anything not yet delivered.
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        val voiceName = request.voiceName?.takeIf { n -> ParadeeVoices.ALL.any { it.name == n } }
            ?: loadedVoice?.takeIf { n -> ParadeeVoices.ALL.any { it.name == n } }
            ?: defaultVoiceFor(request.language, request.country)
        val voice = ParadeeVoices.byName(voiceName)
        val text = request.charSequenceText?.toString()?.trim().orEmpty()
        val speed = (request.speechRate / 100f)
            .takeIf { it.isFinite() && it > 0f }
            ?.coerceIn(0.5f, 2.0f) ?: 1f
        if (text.isEmpty()) {
            callback.error(TextToSpeech.ERROR_INVALID_REQUEST)
            return
        }
        try {
            synthesize(text, voice, speed, callback)
        } catch (t: Throwable) {
            Log.e(TAG, "system TTS synthesis failed", t)
            runCatching { callback.error(TextToSpeech.ERROR_SYNTHESIS) }
        }
    }

    private fun synthesize(
        text: String,
        voice: ParadeeVoices.Voice,
        speed: Float,
        callback: SynthesisCallback,
    ) {
        val app = application as ForgeApp
        val engine = app.container.engine
        val settings = app.container.settings
        val loadError = engine.load(settings.numThreads.value)
        if (loadError != null) {
            Log.e(TAG, "engine load failed: $loadError")
            callback.error(TextToSpeech.ERROR_SERVICE)
            return
        }
        val sampleRate = engine.sampleRate
        if (callback.start(sampleRate, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return

        val maxBytes = callback.getMaxBufferSize().let { if (it > 0) it else DEFAULT_BUFFER_BYTES }
            .let { if (it % 2 == 0) it else it - 1 }
            .coerceAtLeast(2)
        val blockSamples = maxBytes / 2
        val buffer = ByteArray(maxBytes)

        // Same sentence split as live listening: one engine call per sentence,
        // so every sentence gets its punctuation pause and start pitch easing.
        val sentences = TextOps.sentences(text).ifEmpty { listOf(text) }
        for (sentence in sentences) {
            if (callback.hasFinished()) return
            val pcm = engine.synthesize(sentence, speed, voice.index) ?: run {
                callback.error(TextToSpeech.ERROR_SYNTHESIS)
                return
            }
            var offset = 0
            while (offset < pcm.size) {
                if (callback.hasFinished()) return
                val count = minOf(blockSamples, pcm.size - offset)
                for (i in 0 until count) {
                    val s = (pcm[offset + i].coerceIn(-1f, 1f) * 32767f).toInt()
                    buffer[i * 2] = (s and 0xFF).toByte()
                    buffer[i * 2 + 1] = ((s shr 8) and 0xFF).toByte()
                }
                if (callback.audioAvailable(buffer, 0, count * 2) != TextToSpeech.SUCCESS) return
                offset += count
            }
        }
        if (!callback.hasFinished()) callback.done()
    }

    private companion object {
        const val TAG = "NightForgeTts"
        const val DEFAULT_BUFFER_BYTES = 8192
    }
}
