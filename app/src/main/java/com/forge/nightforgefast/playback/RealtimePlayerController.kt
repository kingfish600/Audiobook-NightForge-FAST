package com.forge.nightforgefast.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.PowerManager
import com.forge.nightforgefast.data.LibraryRepository
import com.forge.nightforgefast.di.AppSettings
import com.forge.nightforgefast.data.model.Book
import com.forge.nightforgefast.tts.ParadeeVoices
import com.forge.nightforgefast.tts.SpeechEngine
import com.forge.nightforgefast.util.TextOps
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Live listening: the book is phonemized and synthesized sentence by sentence
 * while it plays, so you can listen without forging first.
 *
 * A producer coroutine fills a small channel of synthesized PCM; a consumer
 * feeds it to a streaming [AudioTrack]. Skipping flushes both and restarts the
 * producer at the new sentence. The position is stored on the [Book]
 * (`resumeChapter`/`resumeCharOffset`/`resumeMs`) so listening can continue the
 * next day.
 */
class RealtimePlayerController(
    context: Context,
    private val engine: SpeechEngine,
    private val library: LibraryRepository,
    private val settings: AppSettings,
) {

    data class Ui(
        val visible: Boolean = false,
        val playing: Boolean = false,
        val bookId: String? = null,
        val bookTitle: String = "",
        val chapterIndex: Int = -1,
        val chapterTitle: String = "",
        val chapterCount: Int = 0,
        val sentenceIndex: Int = 0,
        val sentenceCount: Int = 0,
        val elapsedMs: Long = 0L,
        val speed: Float = 1f,
        val error: String? = null,
    )

    /** One sentence of audio, tagged with where it belongs in the book. */
    private data class Piece(
        val pcm: FloatArray,
        val chapter: Int,
        val sentence: Int,
        val charOffset: Int,
        val chapterMs: Long,
        val generation: Int = 0,
        val final: Boolean = false,
    )

    private data class Position(val chapter: Int, val sentence: Int, val charOffset: Int)

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private var book: Book? = null
    private var track: AudioTrack? = null
    private var pieces: Channel<Piece>? = null
    private var producer: Job? = null
    private var consumer: Job? = null
    private var ticker: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null

    /** One written piece and where it starts on the played-samples timeline. */
    private data class Mark(
        val startSample: Long,
        val chapter: Int,
        val sentence: Int,
        val charOffset: Int,
        val chapterMs: Long,
    )

    private val marks = ArrayDeque<Mark>()
    private var writtenSamples = 0L
    private var headBase = 0L
    private var lastSavedAt = 0L

    @Volatile private var generation = 0
    @Volatile private var paused = false
    @Volatile private var position = Position(0, 0, 0)
    @Volatile private var chapterMs = 0L
    private var voiceIndex = 0
    private var speed = 1f

    // ------------------------------------------------------------------ public

    /** Starts (or resumes) [book] at its saved position, or at [chapterIndex]. */
    fun playBook(book: Book, chapterIndex: Int? = null, charOffset: Int? = null) {
        savePosition()
        releaseTrack()
        this.book = book
        paused = false
        voiceIndex = ParadeeVoices.index(book.voice)
        speed = book.speed
        if (book.chapters.isEmpty()) return
        val chapter = (chapterIndex ?: book.resumeChapter).coerceIn(0, book.chapters.lastIndex)
        val offset = when {
            charOffset != null -> charOffset
            chapter == book.resumeChapter -> book.resumeCharOffset
            else -> 0
        }
        chapterMs = if (chapter == book.resumeChapter) book.resumeMs else 0L
        createTrack()
        acquireWakeLock()
        // startAt creates the PCM channel, so the consumer must start after it.
        startAt(chapter, sentencesOf(chapter).indexForOffset(offset))
        startConsumer()
        startPositionTicker()
        if (!paused) track?.play()
        updateUi()
    }

    fun toggle() = if (paused) resume() else pause()

    fun pause() {
        if (book == null) return
        paused = true
        track?.pause()
        savePosition()
        updateUi()
    }

    fun resume() {
        val b = book ?: return
        // Voice/speed can change while listening (the book screen stays
        // editable). If they did while paused, the buffered audio is still in
        // the old voice/speed, so restart the sentence being heard with the
        // new settings instead of un-pausing stale audio.
        val changed = ParadeeVoices.index(b.voice) != voiceIndex || b.speed != speed
        paused = false
        if (changed) {
            startAt(position.chapter, position.sentence)
        } else {
            track?.play()
            updateUi()
        }
    }

    /** Moves by [delta] sentences (negative = back), across chapter borders. */
    fun skipSentence(delta: Int) {
        val b = book ?: return
        var chapter = position.chapter
        var sentence = position.sentence + delta
        while (chapter in b.chapters.indices) {
            val count = sentencesOf(chapter).size
            if (sentence < 0) {
                chapter--
                if (chapter < 0) { chapter = 0; sentence = 0; break }
                sentence += sentencesOf(chapter).size
            } else if (sentence >= count) {
                sentence -= count
                chapter++
            } else break
        }
        if (chapter !in b.chapters.indices) {
            chapter = b.chapters.lastIndex
            sentence = (sentencesOf(chapter).size - 1).coerceAtLeast(0)
        }
        startAt(chapter, sentence)
    }

    /** Jumps to the start of the previous/next chapter. */
    fun skipChapter(delta: Int) {
        val b = book ?: return
        val target = (position.chapter + delta).coerceIn(0, b.chapters.lastIndex)
        startAt(target, 0)
    }

    /** Jumps to [sentence] of [chapter] - used by the read-along text. */
    fun seekTo(chapter: Int, sentence: Int) {
        val b = book ?: return
        if (chapter !in b.chapters.indices) return
        startAt(chapter, sentence)
    }

    fun stop() {
        savePosition()
        releaseTrack()
        book = null
        position = Position(0, 0, 0)
        chapterMs = 0
        paused = false
        _ui.value = Ui()
    }

    // --------------------------------------------------------------- internals

    /** Picks up a voice/speed chosen in the UI while this book is listening. */
    private fun syncSettingsFromBook() {
        val b = book ?: return
        voiceIndex = ParadeeVoices.index(b.voice)
        speed = b.speed
    }

    private fun startAt(chapter: Int, sentence: Int) {
        val b = book ?: return
        syncSettingsFromBook()
        val spans = sentencesOf(chapter)
        val idx = sentence.coerceIn(0, (spans.size - 1).coerceAtLeast(0))
        position = Position(chapter, idx, spans.getOrNull(idx)?.offset ?: 0)
        generation++
        val gen = generation
        val channel = pieces ?: Channel<Piece>(capacity = 3).also { pieces = it }
        producer?.cancel()
        while (channel.tryReceive().isSuccess) { /* drop stale audio */ }
        track?.let {
            if (it.playState == AudioTrack.PLAYSTATE_PLAYING) it.pause()
            it.flush()
        }
        synchronized(marks) { marks.clear() }
        writtenSamples = 0
        headBase = track?.playbackHeadPosition?.toLong() ?: 0
        chapterMs = 0
        producer = scope.launch {
            // The engine is shared with forging/previews; loading is idempotent.
            val loadError = engine.load(settings.numThreads.value)
            if (loadError != null) {
                paused = true
                _ui.value = _ui.value.copy(error = loadError, playing = false)
                return@launch
            }
            produce(gen, chapter, idx, channel)
        }
        if (!paused) track?.play()
        updateUi()
    }

    private suspend fun produce(gen: Int, startChapter: Int, startSentence: Int, out: Channel<Piece>) {
        val b = book ?: return
        var chapter = startChapter
        var sentence = startSentence
        var chapterElapsed = 0L
        while (chapter < b.chapters.size) {
            if (gen != generation) return
            val spans = sentencesOf(chapter)
            for (i in sentence until spans.size) {
                if (gen != generation) return
                val text = spans[i].text
                // Re-read voice/speed for every sentence: a change made while
                // playing applies from the next sentence (and queued audio of
                // the old voice is at most the channel depth).
                syncSettingsFromBook()
                android.util.Log.i("Realtime", "synth chapter=$chapter sentence=$i voice=$voiceIndex speed=$speed")
                val pcm = engine.synthesize(text, speed, voiceIndex) ?: continue
                val ms = pcm.size * 1000L / engine.sampleRate
                if (gen != generation) return
                out.send(Piece(pcm, chapter, i, spans[i].offset, chapterElapsed, gen))
                chapterElapsed += ms
            }
            chapter++
            sentence = 0
            chapterElapsed = 0
        }
        if (gen == generation) {
            // In-band end marker: the consumer pauses only after the queued
            // audio has actually been heard.
            out.send(Piece(FloatArray(0), 0, 0, 0, 0, gen, final = true))
        }
    }

    private fun startConsumer() {
        consumer?.cancel()
        consumer = scope.launch {
            val t = track ?: return@launch
            while (isActive) {
                val channel = pieces
                if (channel == null) {
                    delay(50)
                    continue
                }
                val piece = try {
                    channel.receive()
                } catch (_: kotlinx.coroutines.channels.ClosedReceiveChannelException) {
                    break
                }
                if (piece.final) {
                    while (isActive && piece.generation == generation) {
                        val head = t.playbackHeadPosition.toLong() - headBase
                        if (head >= writtenSamples) break
                        delay(100)
                    }
                    if (piece.generation == generation) {
                        paused = true
                        track?.pause()
                        updateUi()
                    }
                    continue
                }
                while (paused && isActive) delay(50)
                // Register where this piece starts on the played-samples
                // timeline BEFORE the blocking write: a whole sentence can
                // take seconds to be accepted by AudioTrack while it plays,
                // and a mark added afterwards would only become visible to
                // the ticker once the sentence was already over (the
                // read-along highlight then trailed the voice by a sentence).
                val startSample = writtenSamples
                synchronized(marks) {
                    marks.addLast(
                        Mark(startSample, piece.chapter, piece.sentence, piece.charOffset, piece.chapterMs)
                    )
                }
                android.util.Log.i(
                    "Realtime",
                    "feed chapter=${piece.chapter} sentence=${piece.sentence} " +
                        "fromSample=$startSample samples=${piece.pcm.size}",
                )
                val written = t.write(piece.pcm, 0, piece.pcm.size, AudioTrack.WRITE_BLOCKING)
                if (written < 0) {
                    // A flush from startAt (skip / voice change) can make the
                    // in-flight write fail: only a failure of the CURRENT
                    // piece ends the consumer; a stale one is dropped.
                    if (piece.generation == generation) break else continue
                }
                // startAt resets writtenSamples for a new generation; a stale
                // write returning late must not shift the new timeline.
                if (piece.generation == generation) writtenSamples += written
            }
        }
    }

    /**
     * Follows what is actually being heard: AudioTrack's playback head is
     * matched against the marks of written pieces, so the read-along highlight
     * is not seconds ahead of the voice.
     */
    private fun startPositionTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val t = track
                if (t == null) break
                // Voice/speed changed while playing: the channel may hold
                // several sentences already synthesized in the old voice, so
                // restart the sentence being heard now instead of waiting.
                // (While paused, resume() does the same comparison.)
                val b = book
                if (b != null && !paused &&
                    (ParadeeVoices.index(b.voice) != voiceIndex || b.speed != speed)
                ) {
                    startAt(position.chapter, position.sentence)
                    delay(250)
                    continue
                }
                val head = t.playbackHeadPosition.toLong() - headBase
                val mark = synchronized(marks) {
                    while (marks.size > 1 && marks[1].startSample <= head) marks.removeFirst()
                    marks.firstOrNull()
                }
                if (mark != null) {
                    val pos = Position(mark.chapter, mark.sentence, mark.charOffset)
                    val ms = (mark.chapterMs + (head - mark.startSample).coerceAtLeast(0) * 1000L / engine.sampleRate)
                        .coerceAtLeast(0)
                    if (pos.sentence != position.sentence || pos.chapter != position.chapter) {
                        android.util.Log.i("Realtime", "heard chapter=${pos.chapter} sentence=${pos.sentence} atSample=$head")
                    }
                    if (pos != position || ms / 500 != chapterMs / 500) {
                        position = pos
                        chapterMs = ms
                        updateUi()
                    }
                    val now = System.currentTimeMillis()
                    if (!paused && now - lastSavedAt > 10_000) {
                        lastSavedAt = now
                        savePosition()
                    }
                }
                delay(250)
            }
        }
    }

    private fun createTrack() {
        val minBuffer = AudioTrack.getMinBufferSize(
            engine.sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        ).coerceAtLeast(engine.sampleRate / 2)
        track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(engine.sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuffer * 4) // bytes per float sample
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
            .also { it.play() }
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = (appContext.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "NightForge:listen")
            .apply { setReferenceCounted(false); acquire(60L * 60 * 1000) }
    }

    private fun releaseTrack() {
        generation++
        pieces?.close()
        pieces = null
        producer?.cancel(); producer = null
        consumer?.cancel(); consumer = null
        ticker?.cancel(); ticker = null
        track?.let {
            runCatching { it.pause() }
            runCatching { it.flush() }
            runCatching { it.release() }
        }
        track = null
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun savePosition() {
        val b = book ?: return
        b.resumeChapter = position.chapter
        b.resumeCharOffset = position.charOffset
        b.resumeMs = chapterMs
        runCatching { library.save(b) }
    }

    private fun updateUi() {
        val b = book ?: return
        val chapter = b.chapters.getOrNull(position.chapter) ?: return
        val spans = sentencesOf(position.chapter)
        _ui.value = Ui(
            visible = true,
            playing = !paused,
            bookId = b.id,
            bookTitle = b.title,
            chapterIndex = position.chapter,
            chapterTitle = chapter.title,
            chapterCount = b.chapters.size,
            sentenceIndex = position.sentence,
            sentenceCount = spans.size.coerceAtLeast(1),
            elapsedMs = chapterMs,
            speed = speed,
        )
    }

    // ------------------------------------------------------------ text helpers

    private val spanCache = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, List<Span>>()

    private fun sentencesOf(chapter: Int): List<Span> {
        val text = book?.chapters?.getOrNull(chapter)?.text ?: return emptyList()
        return spanCache.getOrPut(chapter to text.length) { sentenceSpans(text) }
    }

}

/** A sentence and its character offset in the chapter text. */
internal data class Span(val offset: Int, val text: String)

/**
 * Sentences with their character offset in [text]. Deterministic, so a saved
 * offset from an earlier session resolves to the same sentence.
 */
internal fun sentenceSpans(text: String): List<Span> {
    var cursor = 0
    return TextOps.sentences(text).map { s ->
        val at = text.indexOf(s, cursor)
        val offset = if (at >= 0) at else cursor
        cursor = offset + s.length
        Span(offset, s)
    }
}

/** Index of the sentence containing [offset], or 0. */
internal fun List<Span>.indexForOffset(offset: Int): Int {
    if (isEmpty()) return 0
    val i = indexOfLast { it.offset <= offset }
    return (if (i < 0) 0 else i).coerceIn(0, lastIndex)
}
