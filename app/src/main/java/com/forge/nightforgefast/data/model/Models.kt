package com.forge.nightforgefast.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class ChapterStatus { PENDING, RENDERING, DONE, FAILED }

@Serializable
data class Chapter(
    val index: Int,
    val title: String,
    val text: String,
    val charCount: Int = text.length,
    var audioFile: String? = null,
    var durationMs: Long = 0L,
    var status: ChapterStatus = ChapterStatus.PENDING,
)

@Serializable
data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val sourceFileName: String,
    val importedAtEpochMs: Long,
    val chapters: List<Chapter>,
    // Paradee-8M-v1.3 speaks eight voices; the app offers the four English
    // ones (see ParadeeVoices). Stored by name so a model update cannot
    // silently remap a book to a different speaker.
    var voice: String = "af_heart",
    var speed: Float = 1.0f,
) {
    val doneCount: Int get() = chapters.count { it.status == ChapterStatus.DONE }
}
