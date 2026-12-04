package com.timcordova.quartzlore.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Chapter
import com.timcordova.quartzlore.data.LoreStore
import com.timcordova.quartzlore.data.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.security.MessageDigest

data class ScanState(val running: Boolean = false, val found: Int = 0, val error: String? = null)

/**
 * Finds books in the chosen folder.
 *  - A folder of audio files is one book (its files, in order, are the chapters unless they carry their own).
 *  - Folders named "CD 1", "Disc 2", "Part 3" inside a book folder are joined into that book.
 *  - Audio files sitting loose in the chosen folder itself are one book each.
 *  - Folder layout Author / Series / Book fills in any author and series the files leave out,
 *    and an Audiobookshelf metadata.json beside the files wins over everything.
 * Books whose files haven't changed since the last scan are reused as they are.
 */
class LibraryScanner(private val context: Context, private val store: LoreStore, private val covers: CoverCache) {
    private val _state = MutableStateFlow(ScanState())
    val state: StateFlow<ScanState> = _state
    private val lock = Mutex()

    private data class Node(val docId: String, val name: String, val mime: String, val size: Long, val modified: Long) {
        val isDir get() = mime == DocumentsContract.Document.MIME_TYPE_DIR
        val ext get() = name.substringAfterLast('.', "").lowercase()
        val isAudio get() = !isDir && (ext in AUDIO || (mime.startsWith("audio/") && ext !in setOf("m3u", "m3u8", "cue")))
        val isImage get() = !isDir && ext in IMAGES
    }

    private class Candidate(val key: String, val path: List<String>, val files: List<Node>, val images: List<Node>, val metadataJson: Node?)

    fun folderLabel(tree: Uri): String {
        val id = DocumentsContract.getTreeDocumentId(tree)
        val path = id.substringAfter(':', id)
        return path.ifEmpty { "Internal storage" }
    }

    suspend fun scan() = lock.withLock {
        // Wait for the saved library, so books already read are reused instead of read again.
        store.libraryLoaded.first { it }
        val folder = store.settings.value.folderUri ?: return@withLock
        withContext(Dispatchers.IO) {
            _state.value = ScanState(running = true)
            try {
                val tree = Uri.parse(folder)
                val rootId = DocumentsContract.getTreeDocumentId(tree)
                val candidates = ArrayList<Candidate>()
                walk(tree, rootId, emptyList(), isRoot = true, out = candidates)

                val existing = store.books.value.associateBy { it.id }
                val books = ArrayList<Book>()
                for (c in candidates) {
                    val id = hash(folder + "|" + c.key)
                    val signature = hash("v2|" + c.files.joinToString("|") { "${it.name}:${it.size}:${it.modified}" } +
                        "|" + c.images.joinToString { "${it.name}:${it.modified}" } + "|" + (c.metadataJson?.modified ?: 0))
                    val old = existing[id]
                    val book = if (old != null && old.signature == signature && old.tracks.isNotEmpty()) old
                    else runCatching { readBook(tree, c, id, signature, old?.addedAt) }.getOrNull()
                    if (book != null && book.durationMs > 0) {
                        books += book
                        _state.value = ScanState(running = true, found = books.size)
                    }
                }
                store.setBooks(books)
                // Old cover files that no book points at any more.
                val used = books.mapNotNull { it.coverPath }.toSet()
                covers.dir.listFiles()?.forEach { if (it.absolutePath !in used) it.delete() }
                _state.value = ScanState(running = false, found = books.size)
            } catch (e: Exception) {
                // Keep the library as it was: the folder may just be unplugged or the permission lost.
                _state.value = ScanState(running = false, found = store.books.value.size, error = e.message)
            }
        }
    }

    // ---- Walking the folder ------------------------------------------------------------------

    private fun list(tree: Uri, docId: String): List<Node> {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId)
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = ArrayList<Node>()
        context.contentResolver.query(uri, columns, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                if (name.startsWith(".")) continue
                out += Node(c.getString(0), name, c.getString(2) ?: "", if (c.isNull(3)) 0 else c.getLong(3), if (c.isNull(4)) 0 else c.getLong(4))
            }
        }
        return out.sortedWith { a, b -> naturalCompare(a.name, b.name) }
    }

    private fun walk(tree: Uri, docId: String, path: List<String>, isRoot: Boolean, out: MutableList<Candidate>) {
        if (path.size > 8) return
        val children = list(tree, docId)
        val audio = children.filter { it.isAudio }
        val images = children.filter { it.isImage }
        val dirs = children.filter { it.isDir }
        val metadata = children.firstOrNull { it.name.equals("metadata.json", ignoreCase = true) }

        val discDirs = dirs.filter { DISC.matches(it.name) }
        val discFiles = if (!isRoot && discDirs.isNotEmpty()) {
            discDirs.flatMap { d -> list(tree, d.docId).filter { it.isAudio } }
        } else emptyList()

        if (isRoot) {
            audio.forEach { file -> out += Candidate("file:" + file.docId, path, listOf(file), images, null) }
        } else if (audio.isNotEmpty() || discFiles.isNotEmpty()) {
            out += Candidate("dir:$docId", path, audio + discFiles, images, metadata)
        }
        dirs.filterNot { !isRoot && it in discDirs }.forEach { walk(tree, it.docId, path + it.name, false, out) }
    }

    // ---- Reading one book --------------------------------------------------------------------

    private class FileInfo(val title: String?, val album: String?, val artist: String?, val albumArtist: String?,
                           val composer: String?, val year: Int?, val durationMs: Long, val picture: ByteArray?,
                           val genre: String?)

    private fun info(uri: Uri, wantPicture: Boolean): FileInfo {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun key(k: Int) = r.extractMetadata(k)?.trim()?.takeIf { it.isNotEmpty() }
            val year = (key(MediaMetadataRetriever.METADATA_KEY_YEAR) ?: key(MediaMetadataRetriever.METADATA_KEY_DATE))
                ?.let { Regex("(1[5-9]|20)\\d\\d").find(it)?.value?.toInt() }
            return FileInfo(
                title = key(MediaMetadataRetriever.METADATA_KEY_TITLE),
                album = key(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                artist = key(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: key(MediaMetadataRetriever.METADATA_KEY_AUTHOR),
                albumArtist = key(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                composer = key(MediaMetadataRetriever.METADATA_KEY_COMPOSER) ?: key(MediaMetadataRetriever.METADATA_KEY_WRITER),
                year = year,
                durationMs = key(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0,
                picture = if (wantPicture) r.embeddedPicture else null,
                genre = key(MediaMetadataRetriever.METADATA_KEY_GENRE),
            )
        } finally {
            r.release()
        }
    }

    private fun readBook(tree: Uri, c: Candidate, id: String, signature: String, addedAt: Long?): Book? {
        val folderCover = c.images.sortedBy { img ->
            val n = img.name.lowercase()
            when {
                n.startsWith("cover") -> 0
                n.startsWith("folder") -> 1
                "front" in n -> 2
                else -> 3
            }
        }.firstOrNull()

        val infos = c.files.mapIndexed { i, f ->
            info(DocumentsContract.buildDocumentUriUsingTree(tree, f.docId), wantPicture = i == 0 && folderCover == null)
        }
        val first = infos.firstOrNull() ?: return null

        // Timeline and chapters.
        val tracks = ArrayList<Track>()
        val chapters = ArrayList<Chapter>()
        var start = 0L
        val titlesDiffer = infos.mapNotNull { it.title }.distinct().size == infos.size
        c.files.forEachIndexed { i, f ->
            val uri = DocumentsContract.buildDocumentUriUsingTree(tree, f.docId)
            val duration = infos[i].durationMs
            if (duration <= 0) return@forEachIndexed
            tracks += Track(uri.toString(), f.name, duration, start)
            val marks = ChapterReader.read(context, uri, f.name).filter { it.startMs < duration }
            if (marks.size > 1 || (c.files.size == 1 && marks.isNotEmpty())) {
                marks.forEachIndexed { m, mark ->
                    val end = marks.getOrNull(m + 1)?.startMs ?: duration
                    val title = mark.title.ifBlank { "Chapter ${chapters.size + 1}" }
                    if (end > mark.startMs) chapters += Chapter(title, start + mark.startMs, start + end)
                }
            } else {
                val title = (if (titlesDiffer && c.files.size > 1) infos[i].title else null)
                    ?: cleanFileTitle(f.name, chapters.size + 1)
                chapters += Chapter(title, start, start + duration)
            }
            start += duration
        }
        if (tracks.isEmpty()) return null
        if (chapters.isEmpty()) chapters += Chapter("Chapter 1", 0, start)

        // Names: files first, then the folder layout, then an Audiobookshelf metadata.json.
        val folderName = c.path.lastOrNull()
        val single = c.files.size == 1
        var title = (if (single) first.title ?: first.album else first.album ?: folderName)
            ?: c.files.first().name.substringBeforeLast('.')
        var author = first.albumArtist ?: first.artist ?: c.path.firstOrNull()?.takeIf { c.path.size >= 2 } ?: ""
        var narrator = first.composer ?: ""
        var series: String? = if (c.path.size >= 3) c.path[c.path.size - 2] else null
        var seriesIndex: Float? = null
        var year = first.year
        var genres = first.genre?.split(";", "/", ",")?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

        BOOK_NUMBER.find(folderName ?: title)?.let { m ->
            seriesIndex = m.groupValues[1].toFloatOrNull()
            if (!single && first.album == null) title = folderName!!.replace(BOOK_NUMBER, "").trim(' ', '-', '_', '.').ifEmpty { title }
        }

        c.metadataJson?.let { meta ->
            runCatching {
                val text = context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, meta.docId))
                    ?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return@runCatching
                val o = JSONObject(text)
                o.optString("title").takeIf { it.isNotBlank() }?.let { title = it }
                o.optJSONArray("authors")?.let { a -> if (a.length() > 0) author = List(a.length()) { a.getString(it) }.joinToString(", ") }
                o.optJSONArray("narrators")?.let { a -> if (a.length() > 0) narrator = List(a.length()) { a.getString(it) }.joinToString(", ") }
                o.optJSONArray("series")?.let { a ->
                    if (a.length() > 0) {
                        val s = a.getString(0)
                        series = s.substringBefore(" #").trim()
                        seriesIndex = s.substringAfter(" #", "").toFloatOrNull() ?: seriesIndex
                    }
                }
                o.optJSONArray("genres")?.let { a -> if (a.length() > 0) genres = List(a.length()) { a.getString(it) } }
                (o.optString("publishedYear").toIntOrNull() ?: o.optString("publishedDate").take(4).toIntOrNull())?.let { year = it }
            }
        }
        if (series != null && series.equals(title, ignoreCase = true)) series = null

        // Cover and its colors.
        val coverBytes = folderCover?.let { img ->
            context.contentResolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(tree, img.docId))?.use { it.readBytes() }
        } ?: first.picture
        val coverFile = coverBytes?.let { covers.save(it, "${id}_${signature.take(8)}.jpg") }
        var primary: Int? = null
        var secondary: Int? = null
        coverFile?.let { file ->
            val small = BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply { inSampleSize = 8 })
            small?.let { bmp ->
                val scaled = Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt().coerceAtLeast(1), true)
                CoverColors.extract(scaled)?.let { (p, s) -> primary = p; secondary = s }
            }
        }

        return Book(
            id = id,
            title = title.trim(),
            series = series,
            seriesIndex = seriesIndex,
            author = author.trim(),
            narrator = narrator.trim(),
            year = year,
            durationMs = start,
            tracks = tracks,
            chapters = chapters,
            coverPath = coverFile?.absolutePath,
            primary = primary,
            secondary = secondary,
            addedAt = addedAt ?: System.currentTimeMillis(),
            signature = signature,
            genres = genres,
            fileDate = c.files.map { it.modified }.filter { it > 0 }.minOrNull() ?: 0,
        )
    }

    private fun cleanFileTitle(name: String, number: Int): String {
        val base = name.substringBeforeLast('.').replace('_', ' ').trim()
        val stripped = base.replace(LEADING_NUMBER, "").trim()
        return when {
            stripped.isEmpty() -> "Chapter $number"
            stripped.all { it.isDigit() } -> "Chapter ${stripped.toInt()}"
            else -> stripped
        }
    }

    companion object {
        private val AUDIO = setOf("m4b", "m4a", "mp3", "aac", "ogg", "oga", "opus", "flac", "wav", "wma", "mka")
        private val IMAGES = setOf("jpg", "jpeg", "png", "webp")
        private val DISC = Regex("^(cd|disc|disk|part)\\s*\\d+.*$", RegexOption.IGNORE_CASE)
        private val BOOK_NUMBER = Regex("(?:book|vol\\.?|volume|#)\\s*(\\d+(?:\\.\\d+)?)", RegexOption.IGNORE_CASE)
        private val LEADING_NUMBER = Regex("^\\d{1,4}\\s*[-._)]\\s*")

        fun hash(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }.take(16)

        /** "Chapter 2" sorts before "Chapter 10". */
        fun naturalCompare(a: String, b: String): Int {
            val ra = Regex("\\d+|\\D+").findAll(a.lowercase()).map { it.value }.toList()
            val rb = Regex("\\d+|\\D+").findAll(b.lowercase()).map { it.value }.toList()
            for (i in 0 until minOf(ra.size, rb.size)) {
                val x = ra[i]; val y = rb[i]
                val c = if (x[0].isDigit() && y[0].isDigit()) {
                    x.trimStart('0').length.compareTo(y.trimStart('0').length).takeIf { it != 0 }
                        ?: x.trimStart('0').compareTo(y.trimStart('0'))
                } else x.compareTo(y)
                if (c != 0) return c
            }
            return ra.size.compareTo(rb.size)
        }
    }
}
