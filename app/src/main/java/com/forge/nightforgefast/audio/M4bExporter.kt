package com.forge.nightforgefast.audio

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import com.forge.nightforgefast.data.model.Book
import java.io.File
import java.nio.ByteBuffer

/**
 * Builds a single-file .m4b from a book's finished AAC chapters WITHOUT
 * re-encoding: samples are copied verbatim from each chapter's .m4a into one
 * continuous MPEG-4 container, timestamps rebased per chapter. Nero `chpl`
 * chapter atoms are injected afterwards by [ChapterBox].
 *
 * Constraint: every finished chapter must be AAC (.m4a). Opus lives in Ogg and
 * WAV is PCM — neither remuxes into MP4 losslessly here.
 */
object M4bExporter {

    class IncompatibleBook(message: String) : Exception(message)

    data class Entry(val title: String, val startMs: Long)

    data class Result(
        val file: File,
        val chapters: Int,
        val durationMs: Long,
        val neroChpl: Boolean = false,
        val appleWired: Boolean = false,
        val appleRefusedByDevice: Boolean = false,
    ) { val anatomy: String get() =
        "chapters embedded — Nero:" + (if (neroChpl) "yes" else "no") +
        " · Apple:" + when {
            appleWired -> "wired"
            appleRefusedByDevice -> "refused by device"
            else -> "off"
        } }

    fun requiresAac(book: Book): Boolean =
        book.chapters.any { it.status == com.forge.nightforgefast.data.model.ChapterStatus.DONE } &&
            book.chapters.any {
                it.status == com.forge.nightforgefast.data.model.ChapterStatus.DONE &&
                    (it.audioFile == null || !it.audioFile!!.endsWith(".m4a", true))
            }

    fun export(book: Book, audioDir: File, out: File, appleChapters: Boolean = true): Result {
        var neroOk = false
        var appleOk = false
        var appleRefused = false
        val done = book.chapters.filter {
            it.status == com.forge.nightforgefast.data.model.ChapterStatus.DONE && it.audioFile != null
        }.sortedBy { it.index }
        require(done.isNotEmpty()) { "No finished chapters to bundle" }
        val bad = done.filter { !it.audioFile!!.endsWith(".m4a", true) }
        if (bad.isNotEmpty()) {
            throw IncompatibleBook(
                "Single-file .m4b requires AAC chapters. These are ${bad.first()!!.audioFile!!
                    .substringAfterLast('.')}: ${bad.joinToString(limit = 3) { it.title }}"
            )
        }

        val tmp = File(out.absolutePath + ".part")
        tmp.delete()

        val muxer = MediaMuxer(tmp.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        val buf = ByteBuffer.allocateDirect(1 shl 20)
        val info = MediaCodec.BufferInfo()
        var track = -1
        var textTrack = -1
        var baseUs = 0L
        val entries = ArrayList<Entry>(done.size)

        try {
            // Apple-style chapter track (timed text): the universally-read
            // chapter system. Titles are emitted as one text sample per
            // chapter; ChapterBox wires it to the audio track via tref/chap
            // after muxing, alongside the legacy Nero chpl.
            val tfmt = MediaFormat()
            tfmt.setString(MediaFormat.KEY_MIME, "text/3gpp-tt")
            tfmt.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 1 shl 20)

            for (ch in done) {
                val src = File(audioDir, ch.audioFile!!)
                val ex = MediaExtractor()
                try {
                    ex.setDataSource(src.absolutePath)
                    var audioIdx = -1
                    var fmt: MediaFormat? = null
                    for (i in 0 until ex.trackCount) {
                        val f = ex.getTrackFormat(i)
                        if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                            audioIdx = i; fmt = f; break
                        }
                    }
                    check(audioIdx >= 0) { "No audio track in ${src.name}" }
                    if (track < 0) {
                        track = muxer.addTrack(fmt!!)
                        // Vendor media stacks vary wildly on timed-text support;
                        // some native-abort instead of throwing. Degrade, never die.
                        textTrack = if (appleChapters) runCatching { muxer.addTrack(tfmt) }.getOrDefault(-1) else -1
                        if (textTrack < 0 && appleChapters) appleRefused = true
                        muxer.start()
                    }
                    ex.selectTrack(audioIdx)
                    val chapterBase = baseUs
                    var firstUs = -1L
                    var lastUs = -1L
                    while (true) {
                        val idx = ex.sampleTrackIndex
                        if (idx != audioIdx) break
                        buf.clear()
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) break
                        val t = ex.sampleTime
                        if (firstUs < 0) firstUs = t
                        lastUs = t
                        info.set(0, n, chapterBase + (t - firstUs), ex.sampleFlags)
                        muxer.writeSampleData(track, buf, info)
                        if (!ex.advance()) break
                    }
                    val chapterLenUs = if (lastUs >= firstUs) (lastUs - firstUs) + 23_000 // ~one AAC frame slack
                                       else ch.durationMs * 1_000
                    // Emit this chapter's title sample now (per-track order stays
                    // monotonic; cross-track interleaving is the muxer's job).
                    if (textTrack >= 0 && chapterLenUs > 0) {
                        val titleBytes = ch.title.toByteArray(Charsets.UTF_8)
                        val tb = ByteBuffer.allocateDirect(2 + titleBytes.size)
                        tb.putShort(titleBytes.size.toShort())
                        tb.put(titleBytes)
                        tb.flip()
                        info.set(0, tb.remaining(), chapterBase, MediaCodec.BUFFER_FLAG_KEY_FRAME)
                        val wrote = runCatching { muxer.writeSampleData(textTrack, tb, info) }.isSuccess
                        if (!wrote) textTrack = -1 // first rejection disables the track for the rest of the bundle
                    }
                    baseUs += chapterLenUs
                    entries += Entry(ch.title, chapterBase / 1_000)
                } finally {
                    ex.release()
                }
            }
            muxer.stop()
        } catch (t: Throwable) {
            runCatching { muxer.release() }
            tmp.delete()
            throw t
        } finally {
            runCatching { muxer.release() }
        }

        val totalMs = baseUs / 1_000
        ChapterBox.writeChapters(tmp, entries.map { it.title to it.startMs })
        neroOk = ChapterBox.verifyChpl(tmp)
        if (textTrack >= 0) {
            ChapterBox.injectChapReference(tmp)
            appleOk = true
        }
        // No hand-built fallback: constructing binary boxes that must satisfy
        // every parser proved worse than honest absence. Refusing ROMs ship
        // Nero-chpl-only (see Settings toggle).
        if (!tmp.renameTo(out)) {
            tmp.copyTo(out, overwrite = true)
            tmp.delete()
        }
        return Result(out, entries.size, totalMs, neroOk, appleOk, appleRefused)
    }
}
