package com.forge.nightforgefast.di

import androidx.compose.runtime.staticCompositionLocalOf
import com.forge.nightforgefast.data.LibraryRepository
import com.forge.nightforgefast.conversion.ConversionController
import com.forge.nightforgefast.data.model.Book
import com.forge.nightforgefast.playback.PlayerController
import com.forge.nightforgefast.playback.RealtimePlayerController
import com.forge.nightforgefast.tts.SpeechEngine

/** Placeholder mirroring AppContainer's surface for the CompositionLocal type. */
interface ContainerApi {
    val settings: AppSettings
    val library: LibraryRepository
    val engine: SpeechEngine
    val conversion: ConversionController
    val player: PlayerController
    val realtime: RealtimePlayerController

    suspend fun previewVoice(book: Book): String?
}

val LocalAppContainer = staticCompositionLocalOf<ContainerApi> {
    error("AppContainer not provided")
}
