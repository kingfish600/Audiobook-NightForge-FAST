package com.forge.nightforgefast.di

import android.content.Context
import com.forge.nightforgefast.audio.Wav
import com.forge.nightforgefast.conversion.ConversionController
import com.forge.nightforgefast.data.LibraryRepository
import com.forge.nightforgefast.data.model.Book
import com.forge.nightforgefast.g2p.MisakiG2P
import com.forge.nightforgefast.playback.PlayerController
import com.forge.nightforgefast.playback.RealtimePlayerController
import com.forge.nightforgefast.tts.ParadeeEngine
import com.forge.nightforgefast.tts.SpeechEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Hand-rolled dependency container - deliberately simple. */
class AppContainer(private val context: Context) : ContainerApi {
    override val settings = AppSettings(context)
    override val library = LibraryRepository(context)

    /**
     * The one engine: Paradee-8M-v1.3, a distilled Kokoro that
     * lives entirely in the APK. Created lazily so the first frame never pays
     * for ONNX Runtime start-up.
     */
    override val engine: SpeechEngine by lazy { ParadeeEngine(context, MisakiG2P(context), settings) }

    override val conversion = ConversionController()
    override val player = PlayerController(context, library)
    override val realtime: RealtimePlayerController by lazy {
        RealtimePlayerController(context, engine, library, settings)
    }

    /**
     * Synthesize a short sample at the book's current speed and play it.
     * Returns null on success or an error message.
     */
    override suspend fun previewVoice(book: Book): String? = withContext(Dispatchers.IO) {
        val loadError = engine.load(settings.numThreads.value)
        if (loadError != null) return@withContext loadError

        val voice = com.forge.nightforgefast.tts.ParadeeVoices.byName(book.voice)
        val audio = engine.synthesize(previewText(voice.language), book.speed, voice.index)
            ?: return@withContext "Synthesis failed - engine not loaded."
        if (audio.isEmpty()) return@withContext "Synthesis produced no audio."

        val f = File(context.cacheDir, "voice_preview.wav")
        Wav.write(f, audio, engine.sampleRate)
        player.playPreview(f)
        null
    }

    /** Preview sentence in the language of the selected voice. */
    private fun previewText(language: com.forge.nightforgefast.g2p.SpeechLanguage): String =
        when (language) {
            com.forge.nightforgefast.g2p.SpeechLanguage.ENGLISH ->
                "This is how your audiobook will sound, read by Paradee at the current speed."
            com.forge.nightforgefast.g2p.SpeechLanguage.HINDI ->
                "आपकी ऑडियोबुक इस तरह सुनाई देगी।"
            com.forge.nightforgefast.g2p.SpeechLanguage.FRENCH ->
                "Voici comment votre livre audio sera lu."
            com.forge.nightforgefast.g2p.SpeechLanguage.SPANISH ->
                "Así sonará su audiolibro."
        }
}
