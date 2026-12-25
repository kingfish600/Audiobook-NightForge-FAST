package com.forge.nightforgefast.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

/**
 * Regression tests for the MP4 chapter editor.
 *
 * MediaMuxer normally leaves moov as the final atom, but for short books it
 * writes a fast-start layout (ftyp, moov, free, mdat). Growing moov there moves
 * mdat, so every stco/co64 chunk offset must be rebased by the same delta or
 * the audio becomes unreadable ("m4b export failed: no moov candidate
 * terminates at EOF" was the earlier symptom on a one-sentence book).
 */
class ChapterBoxTest {

    // ---------------------------------------------------------------- builders

    private fun u32(v: Int) = byteArrayOf(
        (v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte(),
    )

    private fun be32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun be64(b: ByteArray, o: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        return v
    }

    private fun writeU64(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) b[o + i] = (v ushr ((7 - i) * 8)).toByte()
    }

    private fun cat(vararg parts: ByteArray): ByteArray {
        val out = ByteArray(parts.sumOf { it.size })
        var p = 0
        for (x in parts) {
            x.copyInto(out, p)
            p += x.size
        }
        return out
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        u32(out.size).copyInto(out, 0)
        type.toByteArray(Charsets.US_ASCII).copyInto(out, 4)
        payload.copyInto(out, 8)
        return out
    }

    private fun ftyp(): ByteArray = box("ftyp", "isom".toByteArray(Charsets.US_ASCII) + ByteArray(8))

    private fun mvhd(): ByteArray = box("mvhd", ByteArray(100))

    private fun tkhd(trackId: Int): ByteArray {
        val p = ByteArray(84)
        u32(trackId).copyInto(p, 12) // box offset +20, where injectChapReference reads it
        return box("tkhd", p)
    }

    private fun hdlr(handler: String): ByteArray {
        val p = ByteArray(24)
        handler.toByteArray(Charsets.US_ASCII).copyInto(p, 8)
        return box("hdlr", p)
    }

    private fun stco(offsets: List<Int>): ByteArray {
        val p = ByteArray(8 + offsets.size * 4)
        u32(offsets.size).copyInto(p, 4)
        offsets.forEachIndexed { i, v -> u32(v).copyInto(p, 8 + i * 4) }
        return box("stco", p)
    }

    private fun co64(offsets: List<Long>): ByteArray {
        val p = ByteArray(8 + offsets.size * 8)
        u32(offsets.size).copyInto(p, 4)
        offsets.forEachIndexed { i, v -> writeU64(p, 8 + i * 8, v) }
        return box("co64", p)
    }

    private fun trak32(trackId: Int, handler: String, offsets: List<Int>): ByteArray {
        val stbl = box("stbl", stco(offsets))
        val minf = box("minf", stbl)
        val mdia = box("mdia", cat(hdlr(handler), minf))
        return box("trak", cat(tkhd(trackId), mdia))
    }

    private fun trak64(trackId: Int, handler: String, offsets: List<Long>): ByteArray {
        val stbl = box("stbl", co64(offsets))
        val minf = box("minf", stbl)
        val mdia = box("mdia", cat(hdlr(handler), minf))
        return box("trak", cat(tkhd(trackId), mdia))
    }

    private fun mdat(payload: ByteArray, corruptSize: Boolean = false): ByteArray {
        val hdr = ByteArray(16)
        u32(1).copyInto(hdr, 0) // 64-bit largesize
        "mdat".toByteArray(Charsets.US_ASCII).copyInto(hdr, 4)
        if (!corruptSize) writeU64(hdr, 8, 16L + payload.size)
        // corruptSize leaves largesize 0, like an unfinalized mdat header
        return cat(hdr, payload)
    }

    private data class Built(val file: File, val payloadStart: Int)

    /**
     * Builds ftyp + [moov] + free + mdat + [moov] with an audio track (stco)
     * and a text track (co64). Markers 'a','b','c' sit in the mdat payload at
     * relative 0 / 100 / 1000 and every chunk offset points at one of them, so
     * a stale offset is detected by reading the wrong byte.
     */
    private fun build(moovFront: Boolean, corruptMdatSize: Boolean = false): Built {
        val rel = intArrayOf(0, 100, 1000)
        val payload = ByteArray(4096) { 0x5A }
        rel.forEachIndexed { i, off -> payload[off] = ('a' + i).code.toByte() }

        fun makeMoov(base: Int): ByteArray = box(
            "moov",
            cat(
                mvhd(),
                trak32(1, "soun", rel.map { base + it }),
                trak64(2, "text", rel.map { (base + it).toLong() }),
            ),
        )

        val ftypBytes = ftyp()
        val free = box("free", ByteArray(2048))
        val moovSize = makeMoov(0).size
        val mdatHdr = 16
        val payloadStart = if (moovFront) ftypBytes.size + moovSize + free.size + mdatHdr
                           else ftypBytes.size + free.size + mdatHdr
        val moov = makeMoov(payloadStart)
        val mdatBytes = mdat(payload, corruptSize = corruptMdatSize)
        val bytes = if (moovFront) cat(ftypBytes, moov, free, mdatBytes)
                    else cat(ftypBytes, free, mdatBytes, moov)
        val f = File.createTempFile("chapterbox-", ".mp4")
        f.writeBytes(bytes)
        f.deleteOnExit()
        return Built(f, payloadStart)
    }

    // ---------------------------------------------------------------- parsers

    private data class TopBox(val type: String, val start: Int, val size: Int)

    private fun topBoxes(bytes: ByteArray): List<TopBox> {
        val out = ArrayList<TopBox>()
        var p = 0
        while (p + 8 <= bytes.size) {
            val s32 = be32(bytes, p)
            val ty = String(bytes, p + 4, 4, Charsets.US_ASCII)
            val size: Long = when {
                s32 == 1 -> be64(bytes, p + 8)
                s32 == 0 -> (bytes.size - p).toLong()
                else -> s32.toLong()
            }
            if (size < 8 || p + size > bytes.size) break
            out.add(TopBox(ty, p, size.toInt()))
            p += size.toInt()
        }
        return out
    }

    private fun children(b: ByteArray, from: Int, to: Int): List<TopBox> {
        val out = ArrayList<TopBox>()
        var p = from
        while (p + 8 <= to) {
            val sz = be32(b, p)
            if (sz < 8 || p + sz > to) break
            out.add(TopBox(String(b, p + 4, 4, Charsets.US_ASCII), p, sz))
            p += sz
        }
        return out
    }

    private data class Track(val id: Int, val handler: String, val offsets: List<Long>)

    private fun tracks(bytes: ByteArray, moov: TopBox): List<Track> {
        val moovBytes = bytes.copyOfRange(moov.start, moov.start + moov.size)
        val out = ArrayList<Track>()
        for (trak in children(moovBytes, 8, moovBytes.size)) {
            if (trak.type != "trak") continue
            val trakBytes = moovBytes.copyOfRange(trak.start, trak.start + trak.size)
            var id = -1
            var handler = ""
            var offsets = emptyList<Long>()
            for (b in children(trakBytes, 8, trakBytes.size)) {
                if (b.type == "tkhd") id = be32(trakBytes, b.start + 20)
                if (b.type == "mdia") {
                    val mdia = trakBytes.copyOfRange(b.start, b.start + b.size)
                    for (m in children(mdia, 8, mdia.size)) {
                        if (m.type == "hdlr") handler = String(mdia, m.start + 16, 4, Charsets.US_ASCII)
                        if (m.type == "minf") {
                            val minf = mdia.copyOfRange(m.start, m.start + m.size)
                            for (n in children(minf, 8, minf.size)) {
                                if (n.type != "stbl") continue
                                val stbl = minf.copyOfRange(n.start, n.start + n.size)
                                for (s in children(stbl, 8, stbl.size)) {
                                    if (s.type == "stco") {
                                        val count = be32(stbl, s.start + 12)
                                        offsets = (0 until count).map {
                                            be32(stbl, s.start + 16 + it * 4).toLong()
                                        }
                                    } else if (s.type == "co64") {
                                        val count = be32(stbl, s.start + 12)
                                        offsets = (0 until count).map {
                                            be64(stbl, s.start + 16 + it * 8)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            out.add(Track(id, handler, offsets))
        }
        return out
    }

    private fun trackOffsets(f: File): Map<String, List<Long>> {
        val bytes = f.readBytes()
        val moov = topBoxes(bytes).first { it.type == "moov" }
        return tracks(bytes, moov).associate { it.handler to it.offsets }
    }

    /** Reads the Nero chpl payload straight from raw bytes (works even with a broken box chain). */
    private fun chplEntries(f: File): List<Pair<Long, String>> {
        val b = f.readBytes()
        val tag = "chpl".toByteArray(Charsets.US_ASCII)
        var pos = -1
        outer@ for (i in 0..b.size - 4) {
            for (k in 0 until 4) if (b[i + k] != tag[k]) continue@outer
            pos = i
            break
        }
        if (pos < 0) return emptyList()
        var p = pos + 4 + 8 // after fourcc: version/flags(4) + reserved(4)
        val count = b[p].toInt() and 0xFF
        p++
        val out = ArrayList<Pair<Long, String>>()
        repeat(count) {
            val start = be64(b, p)
            p += 8
            val len = b[p].toInt() and 0xFF
            p++
            out.add(start to String(b, p, len, Charsets.UTF_8))
            p += len
        }
        return out
    }

    /** Track id referenced by the audio trak's tref/chap, or null when absent. */
    private fun chapRefTrackId(f: File): Int? {
        val bytes = f.readBytes()
        val moov = topBoxes(bytes).first { it.type == "moov" }
        val moovBytes = bytes.copyOfRange(moov.start, moov.start + moov.size)
        for (trak in children(moovBytes, 8, moovBytes.size)) {
            if (trak.type != "trak") continue
            val trakBytes = moovBytes.copyOfRange(trak.start, trak.start + trak.size)
            val kids = children(trakBytes, 8, trakBytes.size)
            val isAudio = kids.any { b ->
                b.type == "mdia" && String(trakBytes, b.start, b.size, Charsets.ISO_8859_1).contains("soun")
            }
            if (!isAudio) continue
            val tref = kids.firstOrNull { it.type == "tref" } ?: continue
            val trefBytes = trakBytes.copyOfRange(tref.start, tref.start + tref.size)
            val chap = children(trefBytes, 8, trefBytes.size).firstOrNull { it.type == "chap" } ?: continue
            return be32(trefBytes, chap.start + 8)
        }
        return null
    }

    /**
     * After an edit: the box chain covers the file, mdat payload is unchanged,
     * and every audio (stco) and text (co64) chunk offset still points at its
     * marker sample.
     */
    private fun assertPayloadAddressing(f: File) {
        val bytes = f.readBytes()
        val top = topBoxes(bytes)
        assertEquals("top-level boxes should cover the whole file", bytes.size, top.sumOf { it.size })
        val mdat = top.first { it.type == "mdat" }
        val payloadStart = mdat.start + 16
        assertEquals(4096, mdat.size - 16)
        val parsed = tracks(bytes, top.first { it.type == "moov" })
        assertEquals(2, parsed.size)
        val markers = listOf('a', 'b', 'c')
        for (t in parsed) {
            assertEquals(3, t.offsets.size)
            for ((i, off) in t.offsets.withIndex()) {
                assertTrue("offset $off outside mdat payload", off >= payloadStart && off < payloadStart + 4096)
                assertEquals(
                    "track ${t.handler} chunk $i no longer points at its sample",
                    markers[i].code.toByte(),
                    bytes[off.toInt()],
                )
            }
        }
    }

    private val chapters = listOf("Chapter One" to 0L, "Chapter Two" to 12_345L)

    // ------------------------------------------------------------------ tests

    @Test
    fun moovAtFront_writeChapters_rebasesBothTracks() {
        val built = build(moovFront = true)
        assertEquals(listOf("ftyp", "moov", "free", "mdat"), topBoxes(built.file.readBytes()).map { it.type })
        val before = trackOffsets(built.file)
        assertEquals(listOf("soun", "text"), before.keys.toList())

        ChapterBox.writeChapters(built.file, chapters)

        assertTrue(ChapterBox.verifyChpl(built.file))
        val top = topBoxes(built.file.readBytes())
        assertEquals(listOf("ftyp", "moov", "free", "mdat"), top.map { it.type })
        assertPayloadAddressing(built.file)
        // mdat moved along with moov; offsets had to move with it
        val after = trackOffsets(built.file)
        assertTrue(after["soun"]!![0] > before["soun"]!![0])
        assertTrue(after["text"]!![0] > before["text"]!![0])
        val encoded = chplEntries(built.file)
        assertEquals(2, encoded.size)
        assertEquals(0L, encoded[0].first)
        assertEquals("Chapter One", encoded[0].second)
        assertEquals(123_450_000L, encoded[1].first) // 12_345 ms in 100 ns units
        assertEquals("Chapter Two", encoded[1].second)
    }

    @Test
    fun moovAtFront_writeThenChapReference_keepsSamplesAddressed() {
        val built = build(moovFront = true)

        ChapterBox.writeChapters(built.file, listOf("Part 1" to 0L))
        ChapterBox.injectChapReference(built.file)

        assertTrue(ChapterBox.verifyChpl(built.file))
        assertEquals(2, chapRefTrackId(built.file))
        val top = topBoxes(built.file.readBytes())
        assertEquals(listOf("ftyp", "moov", "free", "mdat"), top.map { it.type })
        assertPayloadAddressing(built.file)
        assertEquals(listOf("Part 1"), chplEntries(built.file).map { it.second })
    }

    @Test
    fun moovAtEnd_writeChapters_keepsOffsetsAndMdatInPlace() {
        val built = build(moovFront = false)
        assertEquals(listOf("ftyp", "free", "mdat", "moov"), topBoxes(built.file.readBytes()).map { it.type })
        val before = trackOffsets(built.file)

        ChapterBox.writeChapters(built.file, chapters)

        assertTrue(ChapterBox.verifyChpl(built.file))
        assertEquals(before, trackOffsets(built.file))
        val top = topBoxes(built.file.readBytes())
        assertEquals(listOf("ftyp", "free", "mdat", "moov"), top.map { it.type })
        assertPayloadAddressing(built.file)
        assertEquals(listOf("Chapter One", "Chapter Two"), chplEntries(built.file).map { it.second })
    }

    @Test
    fun moovAtEnd_writeThenChapReference_keepsOffsetsInPlace() {
        val built = build(moovFront = false)
        val before = trackOffsets(built.file)

        ChapterBox.writeChapters(built.file, listOf("Only" to 0L))
        ChapterBox.injectChapReference(built.file)

        assertEquals(before, trackOffsets(built.file))
        assertEquals(2, chapRefTrackId(built.file))
        assertPayloadAddressing(built.file)
        assertTrue(ChapterBox.verifyChpl(built.file))
    }

    @Test
    fun brokenMdatSize_stillFindsMoovBySignature() {
        val built = build(moovFront = false, corruptMdatSize = true)
        val before = built.file.length()

        ChapterBox.writeChapters(built.file, listOf("Recovered" to 0L))

        assertTrue(built.file.length() > before)
        assertTrue(ChapterBox.verifyChpl(built.file))
        assertEquals(listOf("Recovered"), chplEntries(built.file).map { it.second })
    }

    @Test
    fun noMoov_isRejectedWithDiagnostics() {
        val f = File.createTempFile("chapterbox-nomoov-", ".mp4")
        f.deleteOnExit()
        f.writeBytes(cat(ftyp(), mdat(ByteArray(100))))
        try {
            ChapterBox.writeChapters(f, listOf("x" to 0L))
            fail("expected a failure when there is no moov atom")
        } catch (t: IllegalStateException) {
            assertTrue(t.message.orEmpty().contains("no usable moov atom"))
        }
    }
}
