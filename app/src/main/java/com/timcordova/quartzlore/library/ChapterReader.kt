package com.timcordova.quartzlore.library

import android.content.Context
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.Charset

/** A chapter mark found inside one file, in milliseconds from the start of that file. */
data class RawChapter(val startMs: Long, val title: String)

/**
 * Reads the chapter marks stored inside audiobook files:
 *  - M4B / M4A: the QuickTime chapter track (what most audiobook tools write) or Nero "chpl" marks.
 *  - MP3: ID3v2 CHAP frames.
 * Anything unreadable just returns no chapters, and the book falls back to one chapter per file.
 */
object ChapterReader {

    fun read(context: Context, uri: Uri, fileName: String): List<RawChapter> = try {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return emptyList()
        ParcelFileDescriptor.AutoCloseInputStream(pfd).use { stream ->
            val source = Source(stream.channel)
            val ext = fileName.substringAfterLast('.', "").lowercase()
            val found = when {
                ext in setOf("m4b", "m4a", "mp4", "aac") && source.str(4, 4) == "ftyp" -> Mp4(source).chapters()
                source.str(0, 3) == "ID3" -> Id3(source).chapters()
                else -> emptyList()
            }
            found.filter { it.startMs >= 0 }.distinctBy { it.startMs }.sortedBy { it.startMs }
        }
    } catch (e: Exception) {
        emptyList()
    }

    /** Random access reads over the open file. */
    private class Source(private val channel: FileChannel) {
        val size: Long = channel.size()

        fun bytes(pos: Long, count: Int): ByteArray {
            if (pos < 0 || count <= 0 || pos >= size) return ByteArray(0)
            val n = minOf(count.toLong(), size - pos).toInt()
            val buffer = ByteBuffer.allocate(n)
            var read = 0
            while (read < n) {
                val r = channel.read(buffer, pos + read)
                if (r <= 0) break
                read += r
            }
            return buffer.array().copyOf(read)
        }

        fun u8(pos: Long): Int = bytes(pos, 1).firstOrNull()?.toInt()?.and(0xFF) ?: 0

        fun u16(pos: Long): Int {
            val b = bytes(pos, 2); if (b.size < 2) return 0
            return ((b[0].toInt() and 0xFF) shl 8) or (b[1].toInt() and 0xFF)
        }

        fun u32(pos: Long): Long {
            val b = bytes(pos, 4); if (b.size < 4) return 0
            var v = 0L
            for (x in b) v = (v shl 8) or (x.toLong() and 0xFF)
            return v
        }

        fun u64(pos: Long): Long {
            val b = bytes(pos, 8); if (b.size < 8) return 0
            var v = 0L
            for (x in b) v = (v shl 8) or (x.toLong() and 0xFF)
            return v
        }

        fun str(pos: Long, count: Int) = String(bytes(pos, count), Charsets.ISO_8859_1)
    }

    // ---- MP4 / M4B ---------------------------------------------------------------------------

    private class Mp4(private val s: Source) {
        private class Box(val type: String, val start: Long, val header: Int, val end: Long) {
            val body get() = start + header
        }

        private fun boxes(from: Long, to: Long): List<Box> {
            val out = ArrayList<Box>()
            var p = from
            while (p + 8 <= to && out.size < 10_000) {
                var size = s.u32(p)
                val type = s.str(p + 4, 4)
                var header = 8
                if (size == 1L) { size = s.u64(p + 8); header = 16 } else if (size == 0L) size = to - p
                if (size < header) break
                out += Box(type, p, header, minOf(p + size, to))
                p += size
            }
            return out
        }

        private fun child(parent: Box, type: String) = boxes(parent.body, parent.end).firstOrNull { it.type == type }
        private fun path(parent: Box, vararg types: String): Box? {
            var b: Box = parent
            for (t in types) b = child(b, t) ?: return null
            return b
        }

        fun chapters(): List<RawChapter> {
            val moov = boxes(0, s.size).firstOrNull { it.type == "moov" } ?: return emptyList()
            val inside = boxes(moov.body, moov.end)
            val traks = inside.filter { it.type == "trak" }

            // Track IDs that audio tracks point to as their chapter list.
            val chapterIds = traks.flatMap { trak ->
                val chap = path(trak, "tref", "chap") ?: return@flatMap emptyList<Long>()
                val count = ((chap.end - chap.body) / 4).toInt().coerceIn(0, 64)
                List(count) { s.u32(chap.body + it * 4L) }
            }.toSet()

            if (chapterIds.isNotEmpty()) {
                val textTrak = traks.firstOrNull { trak -> child(trak, "tkhd")?.let { trackId(it) in chapterIds } == true }
                val fromTrack = textTrak?.let { readTextTrack(it) }.orEmpty()
                if (fromTrack.isNotEmpty()) return fromTrack
            }

            val chpl = inside.firstOrNull { it.type == "udta" }?.let { child(it, "chpl") } ?: return emptyList()
            return readChpl(chpl)
        }

        private fun trackId(tkhd: Box): Long =
            if (s.u8(tkhd.body) == 1) s.u32(tkhd.body + 20) else s.u32(tkhd.body + 12)

        private fun readChpl(box: Box): List<RawChapter> {
            var p = box.body
            val version = s.u8(p); p += 4
            if (version != 0) p += 4
            val count = s.u8(p); p += 1
            val out = ArrayList<RawChapter>()
            repeat(count) {
                if (p + 9 > box.end) return out
                val start = s.u64(p); p += 8
                val len = s.u8(p); p += 1
                val title = decodeText(s.bytes(p, len)); p += len
                out += RawChapter(start / 10_000, title)
            }
            return out
        }

        private fun readTextTrack(trak: Box): List<RawChapter> {
            val mdia = child(trak, "mdia") ?: return emptyList()
            val mdhd = child(mdia, "mdhd") ?: return emptyList()
            val timescale = (if (s.u8(mdhd.body) == 1) s.u32(mdhd.body + 20) else s.u32(mdhd.body + 12))
                .takeIf { it > 0 } ?: return emptyList()
            val stbl = path(mdia, "minf", "stbl") ?: return emptyList()

            // Sample start times.
            val stts = child(stbl, "stts") ?: return emptyList()
            val times = ArrayList<Long>()
            var t = 0L
            val sttsCount = s.u32(stts.body + 4).toInt().coerceIn(0, 5000)
            for (i in 0 until sttsCount) {
                val n = s.u32(stts.body + 8 + i * 8L).toInt().coerceIn(0, 5000)
                val delta = s.u32(stts.body + 12 + i * 8L)
                repeat(n) { if (times.size < 5000) { times += t; t += delta } }
            }

            // Sample sizes.
            val stsz = child(stbl, "stsz") ?: return emptyList()
            val fixedSize = s.u32(stsz.body + 4)
            val sampleCount = s.u32(stsz.body + 8).toInt().coerceIn(0, 5000)
            val sizes = List(sampleCount) { if (fixedSize != 0L) fixedSize else s.u32(stsz.body + 12 + it * 4L) }

            // Chunk offsets.
            val stco = child(stbl, "stco")
            val co64 = child(stbl, "co64")
            val chunkOffsets: List<Long> = when {
                stco != null -> List(s.u32(stco.body + 4).toInt().coerceIn(0, 5000)) { s.u32(stco.body + 8 + it * 4L) }
                co64 != null -> List(s.u32(co64.body + 4).toInt().coerceIn(0, 5000)) { s.u64(co64.body + 8 + it * 8L) }
                else -> return emptyList()
            }

            // Which samples live in which chunk.
            val stsc = child(stbl, "stsc") ?: return emptyList()
            val stscCount = s.u32(stsc.body + 4).toInt().coerceIn(0, 5000)
            val runs = List(stscCount) { i ->
                s.u32(stsc.body + 8 + i * 12L).toInt() to s.u32(stsc.body + 12 + i * 12L).toInt()
            }

            val offsets = ArrayList<Long>()
            var sample = 0
            for (chunk in chunkOffsets.indices) {
                val chunkNumber = chunk + 1
                val perChunk = runs.lastOrNull { it.first <= chunkNumber }?.second ?: 1
                var offset = chunkOffsets[chunk]
                repeat(perChunk) {
                    if (sample < sizes.size) {
                        offsets += offset
                        offset += sizes[sample]
                        sample++
                    }
                }
            }

            val count = minOf(offsets.size, times.size)
            return List(count) { i ->
                val len = s.u16(offsets[i])
                val title = decodeText(s.bytes(offsets[i] + 2, len.coerceAtMost(1024)))
                RawChapter(times[i] * 1000 / timescale, title)
            }
        }
    }

    // ---- MP3 ---------------------------------------------------------------------------------

    private class Id3(private val s: Source) {
        private val major = s.u8(3)

        private fun syncsafe(pos: Long): Long {
            val b = s.bytes(pos, 4); if (b.size < 4) return 0
            return b.fold(0L) { acc, x -> (acc shl 7) or (x.toLong() and 0x7F) }
        }

        private fun frameSize(pos: Long) = if (major >= 4) syncsafe(pos) else s.u32(pos)

        fun chapters(): List<RawChapter> {
            if (major < 3) return emptyList()
            val flags = s.u8(5)
            val tagEnd = 10 + syncsafe(6)
            var p = 10L
            if ((flags and 0x40) != 0) p += if (major >= 4) syncsafe(10) else 4 + s.u32(10)
            val out = ArrayList<RawChapter>()
            while (p + 10 <= tagEnd) {
                val id = s.str(p, 4)
                if (id[0] == '\u0000') break
                val size = frameSize(p + 4)
                if (size <= 0 || p + 10 + size > tagEnd) break
                if (id == "CHAP") readChap(p + 10, p + 10 + size)?.let { out += it }
                p += 10 + size
            }
            return out
        }

        private fun readChap(start: Long, end: Long): RawChapter? {
            var p = start
            while (p < end && s.u8(p) != 0) p++
            p++ // the element ID's closing zero
            val startMs = s.u32(p)
            p += 16
            var title: String? = null
            while (p + 10 <= end) {
                val id = s.str(p, 4)
                val size = frameSize(p + 4)
                if (size <= 0) break
                if (id == "TIT2") {
                    val data = s.bytes(p + 10, size.toInt().coerceAtMost(2048))
                    if (data.isNotEmpty()) title = decodeId3Text(data[0].toInt(), data.copyOfRange(1, data.size))
                }
                p += 10 + size
            }
            return RawChapter(startMs, title.orEmpty())
        }

        private fun decodeId3Text(encoding: Int, data: ByteArray): String {
            val charset: Charset = when (encoding) {
                1 -> Charsets.UTF_16
                2 -> Charsets.UTF_16BE
                3 -> Charsets.UTF_8
                else -> Charsets.ISO_8859_1
            }
            return String(data, charset).trim('\u0000', ' ')
        }
    }

    private fun decodeText(bytes: ByteArray): String {
        val text = if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            String(bytes, Charsets.UTF_16)
        } else {
            String(bytes, Charsets.UTF_8)
        }
        return text.trim('\u0000', ' ')
    }
}
