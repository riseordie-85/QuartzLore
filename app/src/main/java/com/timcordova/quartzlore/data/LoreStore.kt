package com.timcordova.quartzlore.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/**
 * Everything Quartz Lore remembers, kept as small JSON files in the app's private storage.
 * Nothing here ever leaves the device.
 */
class LoreStore(context: Context, private val scope: CoroutineScope) {
    private val dir = File(context.filesDir, "store").apply { mkdirs() }

    private val _books = MutableStateFlow<List<Book>>(emptyList())
    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    private val _bookmarks = MutableStateFlow<List<Bookmark>>(emptyList())
    private val _settings = MutableStateFlow(Settings())
    private val _upNext = MutableStateFlow<List<String>>(emptyList())
    private val _libraryLoaded = MutableStateFlow(false)

    val books: StateFlow<List<Book>> = _books
    val progress: StateFlow<Map<String, Progress>> = _progress
    val bookmarks: StateFlow<List<Bookmark>> = _bookmarks
    val settings: StateFlow<Settings> = _settings
    val upNext: StateFlow<List<String>> = _upNext
    val libraryLoaded: StateFlow<Boolean> = _libraryLoaded

    private val writeLock = Mutex()
    private val pendingWrites = HashMap<String, Job>()

    init {
        // The small files load right away so the first frame already has the right colors.
        read("settings.json")?.let { runCatching { _settings.value = settingsFrom(JSONObject(it)) } }
        read("progress.json")?.let { runCatching { _progress.value = progressFrom(JSONObject(it)) } }
        read("bookmarks.json")?.let { runCatching { _bookmarks.value = bookmarksFrom(JSONArray(it)) } }
        read("upnext.json")?.let { text ->
            runCatching { val a = JSONArray(text); _upNext.value = List(a.length()) { a.getString(it) } }
        }
        scope.launch(Dispatchers.IO) {
            read("library.json")?.let { text -> runCatching { _books.value = booksFrom(JSONArray(text)) } }
            _libraryLoaded.value = true
        }
    }

    fun book(id: String?): Book? = id?.let { wanted -> _books.value.firstOrNull { it.id == wanted } }

    fun setBooks(list: List<Book>) {
        _books.value = list
        save("library.json") { JSONArray().apply { list.forEach { put(bookJson(it)) } }.toString() }
    }

    fun updateSettings(change: (Settings) -> Settings) {
        _settings.update(change)
        save("settings.json") { settingsJson(_settings.value).toString() }
    }

    /** Called by the player every few seconds and on every pause, seek and chapter change. */
    fun saveProgress(bookId: String, positionMs: Long, listenedMs: Long, finished: Boolean? = null) {
        _progress.update { all ->
            val old = all[bookId] ?: Progress()
            val playedNow = listenedMs > 0
            val now = System.currentTimeMillis()
            // A skip of a second or more while paused counts as moving the place too.
            val moved = playedNow || abs(positionMs - old.positionMs) >= 1_000
            all + (bookId to old.copy(
                positionMs = positionMs,
                lastPlayedAt = if (playedNow || old.lastPlayedAt == 0L) now else old.lastPlayedAt,
                movedAt = if (moved) now else old.movedAt,
                finished = finished ?: (old.finished && !playedNow),
                listenedMs = old.listenedMs + listenedMs,
            ))
        }
        save("progress.json") { progressJson(_progress.value).toString() }
    }

    fun setFinished(bookId: String, finished: Boolean) {
        _progress.update { all ->
            val old = all[bookId] ?: Progress()
            val book = book(bookId)
            all + (bookId to old.copy(
                finished = finished,
                positionMs = if (finished) (book?.durationMs ?: old.positionMs) else 0,
                lastPlayedAt = if (old.lastPlayedAt == 0L) System.currentTimeMillis() else old.lastPlayedAt,
            ))
        }
        save("progress.json") { progressJson(_progress.value).toString() }
    }

    fun resetProgress(bookId: String) {
        _progress.update { it - bookId }
        save("progress.json") { progressJson(_progress.value).toString() }
    }

    fun addBookmark(bookId: String, positionMs: Long): Bookmark {
        val mark = Bookmark(System.nanoTime(), bookId, positionMs, System.currentTimeMillis())
        _bookmarks.update { (it + mark).sortedWith(compareBy({ b -> b.bookId }, { b -> b.positionMs })) }
        save("bookmarks.json") { bookmarksJson(_bookmarks.value).toString() }
        return mark
    }

    fun removeBookmark(id: Long) {
        _bookmarks.update { list -> list.filterNot { it.id == id } }
        save("bookmarks.json") { bookmarksJson(_bookmarks.value).toString() }
    }

    fun toggleUpNext(bookId: String) {
        _upNext.update { if (bookId in it) it - bookId else it + bookId }
        save("upnext.json") { JSONArray(_upNext.value).toString() }
    }

    fun removeFromUpNext(bookId: String) {
        if (bookId !in _upNext.value) return
        _upNext.update { it - bookId }
        save("upnext.json") { JSONArray(_upNext.value).toString() }
    }

    // ---- Files -------------------------------------------------------------------------------

    private fun read(name: String): String? = File(dir, name).takeIf { it.exists() }?.readText()

    /** Writes soon after the last change, through a temporary file so a crash never leaves half a file. */
    private fun save(name: String, text: () -> String) {
        synchronized(pendingWrites) {
            pendingWrites[name]?.cancel()
            pendingWrites[name] = scope.launch(Dispatchers.IO) {
                delay(250)
                val content = text()
                writeLock.withLock {
                    val tmp = File(dir, "$name.tmp")
                    tmp.writeText(content)
                    tmp.renameTo(File(dir, name))
                }
            }
        }
    }

    // ---- JSON --------------------------------------------------------------------------------

    private fun bookJson(b: Book) = JSONObject().apply {
        put("id", b.id); put("title", b.title); put("series", b.series ?: JSONObject.NULL)
        put("seriesIndex", b.seriesIndex?.toDouble() ?: JSONObject.NULL)
        put("author", b.author); put("narrator", b.narrator); put("year", b.year ?: JSONObject.NULL)
        put("duration", b.durationMs); put("cover", b.coverPath ?: JSONObject.NULL)
        put("primary", b.primary ?: JSONObject.NULL); put("secondary", b.secondary ?: JSONObject.NULL)
        put("added", b.addedAt); put("signature", b.signature)
        put("genres", JSONArray(b.genres)); put("fileDate", b.fileDate)
        put("tracks", JSONArray().apply {
            b.tracks.forEach { t ->
                put(JSONObject().put("uri", t.uri).put("name", t.name).put("duration", t.durationMs).put("start", t.startMs))
            }
        })
        put("chapters", JSONArray().apply {
            b.chapters.forEach { c -> put(JSONObject().put("title", c.title).put("start", c.startMs).put("end", c.endMs)) }
        })
    }

    private fun booksFrom(a: JSONArray): List<Book> = List(a.length()) { i ->
        val o = a.getJSONObject(i)
        val tracks = o.getJSONArray("tracks").let { t ->
            List(t.length()) { j ->
                val x = t.getJSONObject(j)
                Track(x.getString("uri"), x.getString("name"), x.getLong("duration"), x.getLong("start"))
            }
        }
        val chapters = o.getJSONArray("chapters").let { c ->
            List(c.length()) { j ->
                val x = c.getJSONObject(j)
                Chapter(x.getString("title"), x.getLong("start"), x.getLong("end"))
            }
        }
        Book(
            id = o.getString("id"),
            title = o.getString("title"),
            series = o.optStringOrNull("series"),
            seriesIndex = if (o.isNull("seriesIndex")) null else o.getDouble("seriesIndex").toFloat(),
            author = o.optString("author"),
            narrator = o.optString("narrator"),
            year = if (o.isNull("year")) null else o.getInt("year"),
            durationMs = o.getLong("duration"),
            tracks = tracks,
            chapters = chapters,
            coverPath = o.optStringOrNull("cover"),
            primary = if (o.isNull("primary")) null else o.getInt("primary"),
            secondary = if (o.isNull("secondary")) null else o.getInt("secondary"),
            addedAt = o.optLong("added"),
            signature = o.optString("signature"),
            genres = o.optJSONArray("genres")?.let { g -> List(g.length()) { g.getString(it) } }.orEmpty(),
            fileDate = o.optLong("fileDate"),
        )
    }

    private fun settingsJson(s: Settings) = JSONObject().apply {
        put("customColors", s.customColors); put("primary", s.primary); put("secondary", s.secondary)
        put("dropShadow", s.dropShadow); put("overlay", s.backgroundOverlay)
        put("blur", s.blur.name); put("opacity", s.opacity.name)
        put("folderUri", s.folderUri ?: JSONObject.NULL); put("folderLabel", s.folderLabel ?: JSONObject.NULL)
        put("skip", s.skipSeconds); put("speed", s.speed.toDouble())
        put("sort", s.sort.name); put("layout", s.layout.name)
        put("current", s.currentBookId ?: JSONObject.NULL); put("nowPlayingHidden", s.nowPlayingHidden)
        put("sleepMinutes", s.sleepMinutes)
    }

    private fun settingsFrom(o: JSONObject): Settings {
        val d = Settings()
        return Settings(
            customColors = o.optBoolean("customColors", d.customColors),
            primary = o.optInt("primary", d.primary),
            secondary = o.optInt("secondary", d.secondary),
            dropShadow = o.optBoolean("dropShadow", d.dropShadow),
            backgroundOverlay = o.optBoolean("overlay", d.backgroundOverlay),
            blur = enumOr(o.optString("blur"), d.blur),
            opacity = enumOr(o.optString("opacity"), d.opacity),
            folderUri = o.optStringOrNull("folderUri"),
            folderLabel = o.optStringOrNull("folderLabel"),
            skipSeconds = o.optInt("skip", d.skipSeconds),
            speed = o.optDouble("speed", d.speed.toDouble()).toFloat(),
            sort = enumOr(o.optString("sort"), d.sort),
            layout = enumOr(o.optString("layout"), d.layout),
            currentBookId = o.optStringOrNull("current"),
            nowPlayingHidden = o.optBoolean("nowPlayingHidden", false),
            sleepMinutes = o.optInt("sleepMinutes", d.sleepMinutes),
        )
    }

    private fun progressJson(map: Map<String, Progress>) = JSONObject().apply {
        map.forEach { (id, p) ->
            put(id, JSONObject().put("pos", p.positionMs).put("last", p.lastPlayedAt)
                .put("finished", p.finished).put("listened", p.listenedMs).put("moved", p.movedAt))
        }
    }

    private fun progressFrom(o: JSONObject): Map<String, Progress> = buildMap {
        o.keys().forEach { id ->
            val p = o.getJSONObject(id)
            put(id, Progress(p.optLong("pos"), p.optLong("last"), p.optBoolean("finished"), p.optLong("listened"), p.optLong("moved")))
        }
    }

    private fun bookmarksJson(list: List<Bookmark>) = JSONArray().apply {
        list.forEach { b ->
            put(JSONObject().put("id", b.id).put("book", b.bookId).put("pos", b.positionMs).put("created", b.createdAt))
        }
    }

    private fun bookmarksFrom(a: JSONArray) = List(a.length()) { i ->
        val o = a.getJSONObject(i)
        Bookmark(o.getLong("id"), o.getString("book"), o.getLong("pos"), o.optLong("created"))
    }
}

private fun JSONObject.optStringOrNull(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }

private inline fun <reified T : Enum<T>> enumOr(name: String?, fallback: T): T =
    enumValues<T>().firstOrNull { it.name == name } ?: fallback
