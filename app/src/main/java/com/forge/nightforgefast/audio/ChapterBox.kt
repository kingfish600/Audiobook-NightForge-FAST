package com.forge.nightforgefast.audio

import java.io.File
import java.nio.ByteBuffer

/**
 * Minimal ISO-BMFF editor: injects a Nero `chpl` chapter box under moov.udta
 * and, when the timed-text chapter track exists, wires the Apple-style
 * tref/chap reference into the audio trak.
 *
 * MediaMuxer puts moov as the final atom for normal files, but writes a
 * fast-start layout (ftyp, moov, free, mdat) for short files. Both are handled:
 * when moov precedes mdat, every rewrite shifts the tail and rebases the
 * stco/co64 chunk offsets inside moov by the same delta so samples still
 * resolve. Files larger than 2 GB (64-bit box sizes) are rejected rather than
 * mis-written.
 */
internal object ChapterBox {

    private data class Child(val type: String, val bytes: ByteArray)

    fun writeChapters(f: File, chapters: List<Pair<String, Long>>) {
        // Locate moov wherever it is (EOF, or front for MediaMuxer fast-start
        // output of short files). On failure the exception carries the box
        // layout + candidate info so remote diagnosis needs zero guessing.
        val (moovOff, moovLen) = locateMoovRobust(f)
        // moov is the final atom on most devices, but MediaMuxer writes a
        // fast-start layout (ftyp, moov, free, mdat) for short files, and some
        // ROMs leave mdat's 64-bit largesize unfinalized. Both layouts are
        // edited in place; when moov sits before mdat, growing/shrinking it
        // shifts the tail and chunk offsets are rebased by the same delta.
        val tailLen = f.length() - (moovOff + moovLen)
        check(tailLen >= 0) { "moov outside file" }
        check(moovLen < Int.MAX_VALUE) { "moov too large (>2GB) for safe editing" }

        val moov = f.inputStream().use { ins ->
            ins.skip(moovOff)
            val b = ByteArray(moovLen)
            var n = 0
            while (n < moovLen) { val k = ins.read(b, n, moovLen - n); if (k < 0) break; n += k }
            b
        }

        // Parse moov children.
        val kids = ArrayList<Child>()
        var p = 8
        while (p + 8 <= moov.size) {
            val sz = readU32(moov, p)
            if (sz <= 0) break
            val ty = String(moov, p + 4, 4, Charsets.US_ASCII)
            kids += Child(ty, moov.copyOfRange(p, p + sz))
            p += sz
        }

        val chplPayload = buildPayload(chapters)
        val chpl = box("chpl", chplPayload)
        val udta = box("udta", chpl) // fresh udta containing only our chpl

        val out = java.io.ByteArrayOutputStream((moov.size + udta.size + 16))
        out.write(int32(moov.size + udta.size)) // placeholder, patched below
        out.write("moov".toByteArray(Charsets.US_ASCII))
        var wroteUdta = false
        for (k in kids) {
            if (k.type == "udta") {
                // extend an existing udta: rebuild it with original children + ours
                val ukids = ArrayList<Child>()
                var q = 8
                while (q + 8 <= k.bytes.size) {
                    val sz = readU32(k.bytes, q)
                    if (sz <= 0) break
                    ukids += Child(String(k.bytes, q + 4, 4, Charsets.US_ASCII), k.bytes.copyOfRange(q, q + sz))
                    q += sz
                }
                ukids += Child("chpl", chpl)
                val merged = mergeChildren(ukids)
                out.write(int32(merged.size)); out.write("udta".toByteArray(Charsets.US_ASCII))
                out.write(merged, 8, merged.size - 8)
                wroteUdta = true
            } else {
                out.write(k.bytes)
            }
        }
        if (!wroteUdta) out.write(udta)

        val newMoov = out.toByteArray()
        writeU32(newMoov, 0, newMoov.size)

        val delta = newMoov.size.toLong() - moovLen
        if (tailLen > 0) patchChunkOffsets(newMoov, delta)
        replaceRange(f, moovOff, moovLen, newMoov)
    }

    /**
     * Apple-style chapter wiring: finds the text track and the audio track in
     * moov, then inserts tref[chap]=<textTrackId> inside the audio trak. This
     * is the chapter system iTunes/iOS/every serious player reads; chpl alone
     * proved insufficient in the wild (v0.6.x field reports).
     */
    fun injectChapReference(f: File) {
        val moov = locateMoov(f) ?: error("chap ref: moov not found | len=${f.length()}")
        val (moovOff, moovLen) = moov
        check(moovOff + moovLen <= f.length()) { "moov outside file (chap)" }
        val tailLen = f.length() - (moovOff + moovLen)

        val bytes = readAt(f, moovOff, moovLen)
        data class Trak(val index: Int, val bytes: ByteArray)
        val traks = ArrayList<Pair<Int, ByteArray>>() // childIndex -> trak bytes
        var p = 8
        while (p + 8 <= bytes.size) {
            val sz = readU32(bytes, p)
            if (sz <= 0) break
            val ty = String(bytes, p + 4, 4, Charsets.US_ASCII)
            if (ty == "trak") traks += traks.size to bytes.copyOfRange(p, p + sz)
            p += sz
        }
        // Single-track output (text track rejected by this ROM, or user disabled
        // Apple chapters): nothing to wire — chpl chapters are already present.
        if (traks.size < 2) return

        fun hdlrSubtype(trak: ByteArray): String? {
            // walk children -> mdia -> children -> hdlr; subtype at offset 16..20 of hdlr payload
            var q = 8
            while (q + 8 <= trak.size) {
                val sz = readU32(trak, q)
                if (sz <= 0) break
                if (String(trak, q + 4, 4, Charsets.US_ASCII) == "mdia") {
                    val mdia = trak.copyOfRange(q, q + sz)
                    var r = 8
                    while (r + 8 <= mdia.size) {
                        val msz = readU32(mdia, r)
                        if (msz <= 0) break
                        if (String(mdia, r + 4, 4, Charsets.US_ASCII) == "hdlr") {
                            return String(mdia, r + 8 + 8, 4, Charsets.US_ASCII) // ver/flags(4)+pre_defined(4)
                        }
                        r += msz
                    }
                }
                q += sz
            }
            return null
        }

        fun trackId(trak: ByteArray): Int {
            var q = 8
            while (q + 8 <= trak.size) {
                val sz = readU32(trak, q)
                if (sz <= 0) break
                if (String(trak, q + 4, 4, Charsets.US_ASCII) == "tkhd") {
                    val version = trak[q + 8].toInt()
                    val idPos = q + 8 + 4 + (if (version == 1) 16 else 8)
                    return readU32(trak, idPos)
                }
                q += sz
            }
            error("tkhd not found")
        }

        var audioIdx = -1; var textIdx = -1; var textId = -1
        for ((i, trak) in traks) {
            when (hdlrSubtype(trak)) {
                "soun" -> audioIdx = i
                "sbtl", "text", "subt" -> { textIdx = i; textId = trackId(trak) }
            }
        }
        // Unrecognized handler layout: ship without tref rather than fail.
        // Nero chpl remains embedded for players that read it.
        if (audioIdx < 0 || textIdx < 0 || textId <= 0) return

        // Build tref box containing chap -> textId
        val chapPayload = ByteArray(4)
        writeU32(chapPayload, 0, textId)
        val chap = box("chap", chapPayload)
        val tref = box("tref", chap)

        // Insert into audio trak right after tkhd
        val audioBytes = traks.firstOrNull { it.first == audioIdx }!!.second
        var q = 8; var insertAt = -1
        while (q + 8 <= audioBytes.size) {
            val sz = readU32(audioBytes, q); if (sz <= 0) break
            if (String(audioBytes, q + 4, 4, Charsets.US_ASCII) == "tkhd") { insertAt = q + sz; break }
            q += sz
        }
        check(insertAt > 0) { "audio tkhd not found for tref insert" }
        val newTrak = ByteArray(audioBytes.size + tref.size)
        audioBytes.copyInto(newTrak, 0, 0, insertAt)
        tref.copyInto(newTrak, insertAt)
        audioBytes.copyInto(newTrak, insertAt + tref.size, insertAt)
        writeU32(newTrak, 0, newTrak.size)

        // Rebuild moov with new audio trak
        val out = java.io.ByteArrayOutputStream(bytes.size + tref.size + 16)
        out.write(int32(0)); out.write("moov".toByteArray(Charsets.US_ASCII))
        var c = 8
        var i2 = 0
        while (c + 8 <= bytes.size) {
            val sz = readU32(bytes, c); if (sz <= 0) break
            val ty = String(bytes, c + 4, 4, Charsets.US_ASCII)
            if (ty == "trak" && i2++ == audioIdx) {
                out.write(newTrak)
            } else {
                out.write(bytes, c, sz)
            }
            c += sz
        }
        val newMoov = out.toByteArray()
        writeU32(newMoov, 0, newMoov.size)
        val delta = newMoov.size.toLong() - moovLen
        if (tailLen > 0) patchChunkOffsets(newMoov, delta)
        replaceRange(f, moovOff, moovLen, newMoov)

        // Self-verify: 'chap' must now exist inside moov bytes on disk
        val verify = readAt(f, moovOff, newMoov.size)
        check(String(verify, Charsets.ISO_8859_1).contains("chap")) { "chap self-check failed" }
    }

    private fun locateMoov(f: File): Pair<Long, Int>? =
        runCatching { locateMoovRobust(f) }.getOrNull()

    /**
     * Finds the FINAL moov atom by scanning raw bytes for the signature and
     * requiring boxStart + declaredSize == fileSize. Immune to any corruption
     * in earlier boxes (observed on RedMagic: mdat largesize left unfinalized).
     */
    /**
     * Finds the moov box wherever it sits.
     *
     * 1. Walk the top-level boxes in order (ftyp, free, moov, mdat...). This
     *    covers both the usual moov-at-EOF layout and MediaMuxer's fast-start
     *    layout (ftyp, moov, free, mdat) emitted for short files.
     * 2. If an earlier box has a broken size (observed on RedMagic: mdat's
     *    64-bit largesize left unfinalized), fall back to scanning raw bytes
     *    for "moov" and structurally validating each candidate: its declared
     *    size must fit the file and its children must parse to exactly that
     *    size, including mvhd and at least one trak.
     */
    private fun locateMoovRobust(f: File): Pair<Long, Int> {
        val len = f.length()
        check(len in 17..Int.MAX_VALUE) { "bad size for edit: $len" }
        walkTopLevel(f, len)?.let { return it }

        val candidates = LinkedHashSet<Long>()
        java.io.RandomAccessFile(f, "r").use { raf ->
            val chunk = 1 shl 20
            val overlap = 8
            var carry = ByteArray(0)
            var base = 0L
            while (base < len) {
                val sz = minOf(chunk.toLong(), len - base).toInt()
                val buf = ByteArray(sz).also { raf.seek(base); raf.readFully(it) }
                val hay = carry + buf
                var i = 0
                while (i + 4 <= hay.size) {
                    if (hay[i] == 'm'.code.toByte() && hay[i + 1] == 'o'.code.toByte() &&
                        hay[i + 2] == 'o'.code.toByte() && hay[i + 3] == 'v'.code.toByte()
                    ) {
                        val boxStart = base - carry.size + i - 4
                        if (boxStart >= 0) candidates.add(boxStart)
                    }
                    i++
                }
                carry = hay.copyOfRange(hay.size - overlap, hay.size)
                base += sz
            }
        }
        val details = ArrayList<String>()
        // toList() first: calling .reversed() straight on LinkedHashSet resolves
        // to a JDK-21 SequencedCollection method on Android's stubs, which the
        // JVM unit-test runtime (JDK 17) does not have.
        for (bs in candidates.toList().asReversed()) {
            val validated = runCatching { moovSizeAt(f, bs, len) }.getOrNull()
            if (validated != null) return bs to validated
            details += "@$bs"
        }
        error(
            "no usable moov atom | len=$len | candidates=${candidates.size} " +
                "| cand=${details.joinToString(",")} | boxes=${describeBoxes(f)}"
        )
    }

    /** Sequential top-level walk; returns (offset, size) of moov, or null if the chain is broken. */
    private fun walkTopLevel(f: File, len: Long): Pair<Long, Int>? {
        var pos = 0L
        var found: Pair<Long, Int>? = null
        var steps = 0
        while (pos + 8 <= len && steps++ < 128) {
            val hdr = readAt(f, pos, 8)
            val s32 = readU32(hdr, 0)
            val ty = String(hdr, 4, 4, Charsets.US_ASCII)
            var size = s32.toLong()
            var hdrLen = 8L
            if (s32 == 1) {
                if (pos + 16 > len) return null
                size = readU64(readAt(f, pos + 8, 8), 0)
                hdrLen = 16
            } else if (s32 == 0) {
                size = len - pos
            }
            if (size < hdrLen || pos + size > len) return null
            if (ty == "moov") {
                if (found != null || size > Int.MAX_VALUE) return null
                found = pos to size.toInt()
            }
            pos += size
        }
        return if (pos == len) found else null
    }

    /** Length of a structurally valid moov at [bs], or null if the candidate is not a real moov. */
    private fun moovSizeAt(f: File, bs: Long, fileLen: Long): Int? {
        if (bs < 0 || bs + 8 > fileLen) return null
        val hdr = readAt(f, bs, 8)
        if (String(hdr, 4, 4, Charsets.US_ASCII) != "moov") return null
        val s32 = readU32(hdr, 0)
        val size: Long = when {
            s32 == 1 -> {
                if (bs + 16 > fileLen) return null
                readU64(readAt(f, bs + 8, 8), 0)
            }
            s32 == 0 -> fileLen - bs
            s32 > 8 -> s32.toLong()
            else -> return null
        }
        if (size < 16 || size > Int.MAX_VALUE || bs + size > fileLen) return null
        val b = readAt(f, bs, size.toInt())
        var p = 8
        var hasMvhd = false
        var hasTrak = false
        while (p + 8 <= b.size) {
            val sz = readU32(b, p).toLong()
            if (sz < 8 || p + sz > b.size) return null
            when (String(b, p + 4, 4, Charsets.US_ASCII)) {
                "mvhd" -> hasMvhd = true
                "trak" -> hasTrak = true
            }
            p += sz.toInt()
        }
        if (p != b.size || !hasMvhd || !hasTrak) return null
        return b.size
    }

    /**
     * Replaces [oldLen] bytes at [off] with [newBytes], shifting the rest of
     * the file by the size difference. In-place and chunked (no full copy).
     */
    private fun replaceRange(f: File, off: Long, oldLen: Int, newBytes: ByteArray) {
        val len = f.length()
        val oldEnd = off + oldLen
        check(off >= 0 && oldEnd <= len) { "replaceRange out of bounds: $off+$oldLen > $len" }
        val delta = newBytes.size.toLong() - oldLen
        java.io.RandomAccessFile(f, "rw").use { raf ->
            val chunk = 1 shl 20
            if (delta > 0) {
                raf.setLength(len + delta)
                var pos = len
                while (pos > oldEnd) {
                    val n = minOf(chunk.toLong(), pos - oldEnd).toInt()
                    val buf = ByteArray(n)
                    raf.seek(pos - n); raf.readFully(buf)
                    raf.seek(pos - n + delta); raf.write(buf)
                    pos -= n
                }
            } else if (delta < 0) {
                var pos = oldEnd
                while (pos < len) {
                    val n = minOf(chunk.toLong(), len - pos).toInt()
                    val buf = ByteArray(n)
                    raf.seek(pos); raf.readFully(buf)
                    raf.seek(pos + delta); raf.write(buf)
                    pos += n
                }
                raf.setLength(len + delta)
            }
            raf.seek(off)
            raf.write(newBytes)
        }
    }

    /**
     * Adds [delta] to every stco/co64 chunk offset inside [moov]. Needed when
     * moov precedes mdat: shifting the tail moves mdat, so every sample offset
     * (audio and text tracks alike) moves by the same delta.
     */
    private fun patchChunkOffsets(moov: ByteArray, delta: Long) {
        if (delta == 0L) return
        fun walk(start: Int, end: Int) {
            var p = start
            while (p + 8 <= end) {
                val szL = readU32(moov, p).toLong()
                if (szL < 8 || p + szL > end) return
                val sz = szL.toInt()
                when (String(moov, p + 4, 4, Charsets.US_ASCII)) {
                    "trak", "mdia", "minf", "stbl" -> walk(p + 8, p + sz)
                    "stco" -> {
                        val count = readU32(moov, p + 12)
                        var q = p + 16
                        for (i in 0 until count) {
                            if (q + 4 > p + sz) error("stco truncated")
                            val nw = readU32(moov, q).toLong() + delta
                            check(nw in 0..0xFFFFFFFFL) { "stco offset overflow" }
                            writeU32(moov, q, nw.toInt())
                            q += 4
                        }
                    }
                    "co64" -> {
                        val count = readU32(moov, p + 12)
                        var q = p + 16
                        for (i in 0 until count) {
                            if (q + 8 > p + sz) error("co64 truncated")
                            val nw = readU64(moov, q) + delta
                            check(nw >= 0) { "co64 offset overflow" }
                            writeU64(moov, q, nw)
                            q += 8
                        }
                    }
                }
                p += sz
            }
        }
        walk(8, moov.size)
    }

    /** Compact top-level atom layout for failure reports (up to 16 boxes + tail). */
    private fun describeBoxes(f: File): String {
        val len = f.length()
        val sb = StringBuilder()
        var pos = 0L
        var n = 0
        runCatching {
            java.io.RandomAccessFile(f, "r").use { raf ->
                while (pos + 8 <= len && n < 16) {
                    raf.seek(pos)
                    val hdr = ByteArray(8).also { raf.readFully(it) }
                    val s32 = readU32(hdr, 0)
                    val ty = String(hdr, 4, 4, Charsets.US_ASCII).filter { it.code in 32..126 }
                    var size = s32.toLong()
                    var hdrLen = 8L
                    if (s32 == 1 && pos + 16 <= len) {
                        val lb = ByteArray(8).also { raf.readFully(it) }
                        var ls = 0L
                        for (b in lb) ls = (ls shl 8) or (b.toLong() and 0xFF)
                        size = ls; hdrLen = 16
                        sb.append("$ty@$pos:64:$size ")
                    } else {
                        if (s32 == 0) size = len - pos
                        sb.append("$ty@$pos:$s32 ")
                    }
                    if (size < hdrLen) { sb.append("(bad) "); break }
                    pos += size
                    n++
                }
                if (pos < len) sb.append("tail=${len - pos}@$pos")
                val tailLen = minOf(16L, len).toInt()
                val tail = ByteArray(tailLen)
                raf.seek(len - tailLen); raf.readFully(tail)
                sb.append(" last${tailLen}=").append(
                    tail.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
                )
            }
        }
        return sb.toString()
    }

    private fun readAt(f: File, off: Long, len: Int): ByteArray =
        java.io.RandomAccessFile(f, "r").use { raf ->
            raf.seek(off); ByteArray(len).also { raf.readFully(it) }
        }

    /** Cheap proof that our chpl survived on disk under moov/udta. */
    fun verifyChpl(f: File): Boolean = runCatching {
        val (off, lenB) = locateMoovRobust(f)
        String(readAt(f, off, lenB), Charsets.ISO_8859_1).contains("chpl")
    }.getOrDefault(false)

    private fun mergeChildren(kids: List<Child>): ByteArray {
        var total = 8
        kids.forEach { total += it.bytes.size }
        val arr = ByteArray(total)
        writeU32(arr, 0, total)
        "udta".toByteArray(Charsets.US_ASCII).copyInto(arr, 4)
        var q = 8
        kids.forEach { it.bytes.copyInto(arr, q); q += it.bytes.size }
        return arr
    }

    /**
     * Nero `chpl` payload, per the published spec:
     * version(1) flags(3) reserved(4) count(1), then per chapter
     * start(8, 100 ns units) titleLen(1) title(UTF-8).
     *
     * The atom holds at most 255 chapters (one-byte count); longer books keep
     * the first 255 and rely on the per-file chapter list for the rest.
     */
    private fun buildPayload(chapters: List<Pair<String, Long>>): ByteArray {
        val capped = chapters.take(255)
        val titles = capped.map { titleBytes(it.first) }
        val body = 4 + 4 + 1 + capped.indices.sumOf { 8 + 1 + titles[it].size }
        val buf = ByteBuffer.allocate(body).order(java.nio.ByteOrder.BIG_ENDIAN)
        buf.put(0.toByte()); buf.put(byteArrayOf(0, 0, 0))   // version 0, flags
        buf.putInt(0)                                        // reserved
        buf.put(capped.size.toByte())
        for ((i, e) in capped.withIndex()) {
            buf.putLong(e.second * 10_000L)                   // start in 100 ns units
            val t = titles[i]
            buf.put(t.size.toByte())
            buf.put(t)
        }
        buf.flip()
        val arr = ByteArray(buf.remaining()); buf.get(arr); return arr
    }

    /** UTF-8 bytes of [title], shortened on character boundaries to fit one length byte. */
    private fun titleBytes(title: String): ByteArray {
        var s = title
        while (s.length > 1 && s.toByteArray(Charsets.UTF_8).size > 255) s = s.dropLast(1)
        return s.toByteArray(Charsets.UTF_8)
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val arr = ByteArray(8 + payload.size)
        writeU32(arr, 0, arr.size)
        type.toByteArray(Charsets.US_ASCII).copyInto(arr, 4)
        payload.copyInto(arr, 8)
        return arr
    }

    private fun int32(v: Int): ByteArray =
        byteArrayOf((v ushr 24).toByte(), (v ushr 16).toByte(), (v ushr 8).toByte(), v.toByte())

    private fun readU32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 24) or ((b[o + 1].toInt() and 0xFF) shl 16) or
            ((b[o + 2].toInt() and 0xFF) shl 8) or (b[o + 3].toInt() and 0xFF)

    private fun writeU32(b: ByteArray, o: Int, v: Int) {
        b[o] = (v ushr 24).toByte(); b[o + 1] = (v ushr 16).toByte()
        b[o + 2] = (v ushr 8).toByte(); b[o + 3] = v.toByte()
    }

    private fun readU64(b: ByteArray, o: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[o + i].toLong() and 0xFF)
        return v
    }

    private fun writeU64(b: ByteArray, o: Int, v: Long) {
        for (i in 0 until 8) b[o + i] = (v ushr ((7 - i) * 8)).toByte()
    }
}

