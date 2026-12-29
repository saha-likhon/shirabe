package com.sahalikhon.shirabe.data

import java.io.File
import java.io.RandomAccessFile

/**
 * Embed cover art + lyrics into a downloaded file (feature 21),
 * own minimal writers — no tag library dependency:
 *
 *  - MP3 (ID3v2.3): TIT2/TPE1/TALB text, APIC cover, USLT lyrics.
 *    An existing ID3v2 tag is replaced; audio bytes are untouched.
 *  - FLAC: PICTURE metadata block + Vorbis comment (TITLE/ARTIST/
 *    ALBUM/LYRICS), rewriting only the metadata area.
 *  - Everything else (M4A/AAC, Ogg/Opus/WebM from YouTube, ...):
 *    sidecar files next to the download — `<name>.lrc` (synced
 *    when timestamps exist, plain text otherwise) and
 *    `<name>.jpg` cover. Writing MP4 atoms in-place can shift
 *    chunk offsets and corrupt the file, so M4A honestly uses
 *    sidecars instead of risking the download.
 *
 * All writes go to a temp file in the same folder and are renamed
 * over the original only on success; any failure leaves the
 * download exactly as it was and reports [Result.SIDECAR]/NONE.
 */
object TagEmbed {

    /** Cap for a kept FLAC metadata block read into memory. */
    private const val MAX_KEPT_BLOCK_BYTES = 8 * 1024 * 1024

    enum class Result { EMBEDDED, SIDECAR, NONE }

    data class Tags(
        val title: String,
        val artist: String,
        val album: String?,
        val coverJpegOrPng: ByteArray?,
        val coverMime: String = "image/jpeg",
        val lyricsPlain: String?,
        val lyricsSyncedLrc: String?,
    )

    fun embed(file: File, tags: Tags): Result {
        if (!file.exists() || file.length() == 0L) return Result.NONE
        val head = ByteArray(16)
        val read = runCatching {
            RandomAccessFile(file, "r").use { it.read(head) }
        }.getOrDefault(0)
        if (read < 4) return Result.NONE
        val isMp3 = head.copyOfRange(0, 3).decodeToString() == "ID3" ||
            (head[0] == 0xFF.toByte() &&
                (head[1].toInt() and 0xE0) == 0xE0)
        val isFlac = head.copyOfRange(0, 4).decodeToString() == "fLaC"
        val embedded = when {
            isMp3 -> runCatching { embedMp3(file, tags) }
                .getOrDefault(false)
            isFlac -> runCatching { embedFlac(file, tags) }
                .getOrDefault(false)
            else -> false
        }
        if (embedded) return Result.EMBEDDED
        return if (writeSidecars(file, tags)) Result.SIDECAR else Result.NONE
    }

    /** `<file>.lrc` + `<file>.jpg` next to the download. */
    fun writeSidecars(file: File, tags: Tags): Boolean {
        var wrote = false
        val lyrics = tags.lyricsSyncedLrc?.takeIf { it.isNotBlank() }
            ?: tags.lyricsPlain?.takeIf { it.isNotBlank() }
        if (lyrics != null) {
            wrote = runCatching {
                File(file.parentFile, file.name + ".lrc")
                    .writeText(lyrics, Charsets.UTF_8)
                true
            }.getOrDefault(false) || wrote
        }
        val cover = tags.coverJpegOrPng
        if (cover != null && cover.isNotEmpty()) {
            val ext = if (tags.coverMime.contains("png")) "png" else "jpg"
            wrote = runCatching {
                File(file.parentFile, file.name + "." + ext)
                    .writeBytes(cover)
                true
            }.getOrDefault(false) || wrote
        }
        return wrote
    }

    // ---- MP3 / ID3v2.3 ----------------------------------------------

    internal fun buildId3Tag(tags: Tags): ByteArray {
        val frames = mutableListOf<ByteArray>()
        fun textFrame(id: String, value: String?) {
            if (value.isNullOrBlank()) return
            // Encoding 3 = UTF-8 (valid in v2.4; widely read in v2.3
            // files too). We write v2.4 header below for correctness.
            val payload = byteArrayOf(3) + value.toByteArray(Charsets.UTF_8)
            frames += frame(id, payload)
        }
        textFrame("TIT2", tags.title)
        textFrame("TPE1", tags.artist)
        textFrame("TALB", tags.album)
        val cover = tags.coverJpegOrPng
        if (cover != null && cover.isNotEmpty()) {
            val payload = byteArrayOf(3) +
                tags.coverMime.toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0) + // mime terminator
                byteArrayOf(3) + // picture type: front cover
                byteArrayOf(0) + // empty description (UTF-8 terminator)
                cover
            frames += frame("APIC", payload)
        }
        val lyrics = tags.lyricsPlain?.takeIf { it.isNotBlank() }
            ?: tags.lyricsSyncedLrc?.let { stripLrcTimestamps(it) }
        if (!lyrics.isNullOrBlank()) {
            val payload = byteArrayOf(3) +
                "eng".toByteArray(Charsets.US_ASCII) +
                byteArrayOf(0) + // empty description
                lyrics.toByteArray(Charsets.UTF_8)
            frames += frame("USLT", payload)
        }
        val body = frames.fold(ByteArray(0)) { acc, f -> acc + f }
        val header = ByteArray(10)
        "ID3".toByteArray(Charsets.US_ASCII).copyInto(header, 0)
        header[3] = 4 // version 2.4
        header[4] = 0
        header[5] = 0 // flags
        // Synchsafe size (7 bits per byte).
        header[6] = ((body.size shr 21) and 0x7F).toByte()
        header[7] = ((body.size shr 14) and 0x7F).toByte()
        header[8] = ((body.size shr 7) and 0x7F).toByte()
        header[9] = (body.size and 0x7F).toByte()
        return header + body
    }

    private fun frame(id: String, payload: ByteArray): ByteArray {
        val out = ByteArray(10 + payload.size)
        id.toByteArray(Charsets.US_ASCII).copyInto(out, 0)
        // v2.4 frame size is synchsafe too.
        out[4] = ((payload.size shr 21) and 0x7F).toByte()
        out[5] = ((payload.size shr 14) and 0x7F).toByte()
        out[6] = ((payload.size shr 7) and 0x7F).toByte()
        out[7] = (payload.size and 0x7F).toByte()
        out[8] = 0
        out[9] = 0
        payload.copyInto(out, 10)
        return out
    }

    /** Byte offset where MP3 audio starts (after any ID3v2 tag). */
    internal fun mp3AudioOffset(head: ByteArray): Int {
        if (head.size < 10 ||
            head.copyOfRange(0, 3).decodeToString() != "ID3"
        ) {
            return 0
        }
        val size = ((head[6].toInt() and 0x7F) shl 21) or
            ((head[7].toInt() and 0x7F) shl 14) or
            ((head[8].toInt() and 0x7F) shl 7) or
            (head[9].toInt() and 0x7F)
        val footer = if ((head[5].toInt() and 0x10) != 0) 10 else 0
        return 10 + size + footer
    }

    private fun embedMp3(file: File, tags: Tags): Boolean {
        val tag = buildId3Tag(tags)
        val head = ByteArray(10)
        RandomAccessFile(file, "r").use { it.read(head) }
        val audioOffset = mp3AudioOffset(head)
        if (audioOffset >= file.length()) return false
        val tmp = File(file.parentFile, file.name + ".tagtmp")
        try {
            tmp.outputStream().buffered().use { out ->
                out.write(tag)
                file.inputStream().buffered().use { input ->
                    input.skip(audioOffset.toLong())
                    input.copyTo(out)
                }
            }
            return replace(file, tmp)
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
    }

    // ---- FLAC --------------------------------------------------------

    /**
     * Rewrite FLAC metadata: keep STREAMINFO (and other blocks
     * except old PICTURE/Vorbis-comment), add fresh comment +
     * picture. Audio frames after the metadata are copied as-is.
     */
    private fun embedFlac(file: File, tags: Tags): Boolean {
        // Streamed: only the metadata blocks are read into memory.
        // Concert FLAC downloads can be hundreds of MB — loading the
        // whole file (the first version did) risks OOM on the phone.
        val kept = mutableListOf<Pair<Int, ByteArray>>()
        var audioStart = -1L
        RandomAccessFile(file, "r").use { raf ->
            if (raf.length() < 8) return false
            val magic = ByteArray(4)
            raf.readFully(magic)
            if (magic.decodeToString() != "fLaC") return false
            var pos = 4L
            while (pos + 4 <= raf.length()) {
                raf.seek(pos)
                val header = raf.read()
                if (header < 0) return false
                val isLast = (header and 0x80) != 0
                val type = header and 0x7F
                val length = (raf.read() shl 16) or
                    (raf.read() shl 8) or raf.read()
                if (length < 0 || pos + 4 + length > raf.length()) {
                    return false
                }
                // 0=STREAMINFO (required first), 4=Vorbis comment,
                // 6=PICTURE, 1=PADDING (dropped, re-added implicitly).
                if (type != 4 && type != 6 && type != 1) {
                    // Kept blocks are small (STREAMINFO is 34 bytes);
                    // cap anyway so a corrupt header cannot OOM us.
                    if (length > MAX_KEPT_BLOCK_BYTES) return false
                    val payload = ByteArray(length)
                    raf.readFully(payload)
                    kept += type to payload
                }
                pos += 4 + length
                if (isLast) {
                    audioStart = pos
                    break
                }
            }
        }
        if (audioStart < 0 || kept.none { it.first == 0 }) return false
        val blocks = mutableListOf<Pair<Int, ByteArray>>()
        blocks += kept.filter { it.first == 0 }
        blocks += 4 to buildVorbisComment(tags)
        tags.coverJpegOrPng?.takeIf { it.isNotEmpty() }?.let { cover ->
            blocks += 6 to buildFlacPicture(cover, tags.coverMime)
        }
        blocks += kept.filter { it.first != 0 }
        val tmp = File(file.parentFile, file.name + ".tagtmp")
        try {
            tmp.outputStream().buffered().use { out ->
                out.write("fLaC".toByteArray(Charsets.US_ASCII))
                blocks.forEachIndexed { index, (type, payload) ->
                    val last = index == blocks.lastIndex
                    out.write((if (last) 0x80 else 0) or type)
                    out.write((payload.size shr 16) and 0xFF)
                    out.write((payload.size shr 8) and 0xFF)
                    out.write(payload.size and 0xFF)
                    out.write(payload)
                }
                // Audio frames: streamed copy, never fully in memory.
                file.inputStream().buffered().use { input ->
                    var remaining = audioStart
                    while (remaining > 0) {
                        val skipped = input.skip(remaining)
                        if (skipped <= 0) break
                        remaining -= skipped
                    }
                    input.copyTo(out)
                }
            }
            return replace(file, tmp)
        } finally {
            runCatching { if (tmp.exists()) tmp.delete() }
        }
    }

    internal fun buildVorbisComment(tags: Tags): ByteArray {
        val vendor = "Shirabe".toByteArray(Charsets.UTF_8)
        val fields = mutableListOf<String>()
        if (tags.title.isNotBlank()) fields += "TITLE=${tags.title}"
        if (tags.artist.isNotBlank()) fields += "ARTIST=${tags.artist}"
        tags.album?.takeIf { it.isNotBlank() }?.let { fields += "ALBUM=$it" }
        val lyrics = tags.lyricsPlain?.takeIf { it.isNotBlank() }
            ?: tags.lyricsSyncedLrc?.let { stripLrcTimestamps(it) }
        if (!lyrics.isNullOrBlank()) fields += "LYRICS=$lyrics"
        val out = java.io.ByteArrayOutputStream()
        fun writeLeInt(value: Int) {
            out.write(value and 0xFF)
            out.write((value shr 8) and 0xFF)
            out.write((value shr 16) and 0xFF)
            out.write((value shr 24) and 0xFF)
        }
        writeLeInt(vendor.size)
        out.write(vendor)
        writeLeInt(fields.size)
        fields.forEach { field ->
            val fieldBytes = field.toByteArray(Charsets.UTF_8)
            writeLeInt(fieldBytes.size)
            out.write(fieldBytes)
        }
        return out.toByteArray()
    }

    internal fun buildFlacPicture(cover: ByteArray, mime: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun writeBeInt(value: Int) {
            out.write((value shr 24) and 0xFF)
            out.write((value shr 16) and 0xFF)
            out.write((value shr 8) and 0xFF)
            out.write(value and 0xFF)
        }
        val mimeBytes = mime.toByteArray(Charsets.US_ASCII)
        writeBeInt(3) // front cover
        writeBeInt(mimeBytes.size)
        out.write(mimeBytes)
        writeBeInt(0) // description length
        writeBeInt(0) // width (unknown)
        writeBeInt(0) // height
        writeBeInt(0) // colour depth
        writeBeInt(0) // indexed colours
        writeBeInt(cover.size)
        out.write(cover)
        return out.toByteArray()
    }

    internal fun stripLrcTimestamps(lrc: String): String =
        lrc.lineSequence()
            .map { it.replace(Regex("""\[\d{1,2}:\d{2}(?:\.\d{1,3})?]"""), "").trim() }
            .filter { it.isNotBlank() }
            .joinToString("\n")

    /** LRC text from synced lines: [mm:ss.xx]text per line. */
    fun toLrc(lines: List<LyricLine>): String =
        lines.joinToString("\n") { line ->
            val totalSec = (line.timeMs / 1000).coerceAtLeast(0)
            val centis = ((line.timeMs % 1000) / 10).coerceIn(0, 99)
            "[%02d:%02d.%02d]%s".format(
                totalSec / 60, totalSec % 60, centis, line.text,
            )
        }

    private fun replace(original: File, tmp: File): Boolean {
        if (tmp.length() == 0L) return false
        val backup = File(original.parentFile, original.name + ".tagbak")
        runCatching { if (backup.exists()) backup.delete() }
        if (!original.renameTo(backup)) return false
        if (!tmp.renameTo(original)) {
            runCatching { backup.renameTo(original) }
            return false
        }
        runCatching { backup.delete() }
        return true
    }
}
