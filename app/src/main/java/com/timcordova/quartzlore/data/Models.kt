package com.timcordova.quartzlore.data

/** One audio file of a book, placed on the book's timeline at [startMs]. */
data class Track(
    val uri: String,
    val name: String,
    val durationMs: Long,
    val startMs: Long,
)

/** A chapter on the book's whole timeline (not per file). */
data class Chapter(
    val title: String,
    val startMs: Long,
    val endMs: Long,
) {
    val lengthMs get() = (endMs - startMs).coerceAtLeast(0)
}

data class Book(
    val id: String,
    val title: String,
    val series: String?,
    val seriesIndex: Float?,
    val author: String,
    val narrator: String,
    val year: Int?,
    val durationMs: Long,
    val tracks: List<Track>,
    val chapters: List<Chapter>,
    val coverPath: String?,
    /** Colors pulled from the cover, or null when there is no cover. */
    val primary: Int?,
    val secondary: Int?,
    val addedAt: Long,
    /** Changes whenever the book's files change, so a rescan can skip books it already read. */
    val signature: String,
    val genres: List<String> = emptyList(),
    /** When the oldest of the book's files was last changed: how long it has really been around. */
    val fileDate: Long = 0,
) {
    /** Narrators one by one ("A, B & C" → three). */
    val narrators: List<String>
        get() = narrator.split(",", "&", ";", " and ").map { it.trim() }.filter { it.isNotEmpty() }

    val seriesLine: String?
        get() = series?.let { name ->
            val number = seriesIndex?.let { if (it % 1f == 0f) it.toInt().toString() else it.toString() }
            if (number != null) "$name, Book $number" else name
        }

    /** Which file holds the given point on the timeline, and how far into that file it is. */
    fun locate(positionMs: Long): Pair<Int, Long> {
        if (tracks.isEmpty()) return 0 to 0L
        val clamped = positionMs.coerceIn(0, durationMs)
        var index = tracks.indexOfLast { it.startMs <= clamped }
        if (index < 0) index = 0
        val track = tracks[index]
        return index to (clamped - track.startMs).coerceIn(0, track.durationMs.coerceAtLeast(0))
    }

    fun chapterIndexAt(positionMs: Long): Int {
        if (chapters.isEmpty()) return -1
        val i = chapters.indexOfLast { it.startMs <= positionMs }
        return if (i < 0) 0 else i
    }
}

data class Progress(
    val positionMs: Long = 0,
    val lastPlayedAt: Long = 0,
    val finished: Boolean = false,
    val listenedMs: Long = 0,
    /** When the place last changed, by playing or by skipping while paused. */
    val movedAt: Long = 0,
) {
    val started get() = positionMs > 0 || lastPlayedAt > 0

    /** When this book's place was last set, for Quartz Reader to tell whether it's newer than its own. */
    val placedAt get() = maxOf(lastPlayedAt, movedAt)
}

data class Bookmark(
    val id: Long,
    val bookId: String,
    val positionMs: Long,
    val createdAt: Long,
)

/** The four steps used by blur and opacity. */
enum class Level(val label: String) { Off("Off"), Some("Some"), More("More"), Most("Most") }

enum class SortOrder(val label: String) {
    OldNew("Old/New"),
    NewOld("New/Old"),
    ShortLong("Shortest/Longest"),
    LongShort("Longest/Shortest"),
    AuthorAZ("Author A/Z"),
    AuthorZA("Author Z/A"),
    TitleAZ("Title A/Z"),
    TitleZA("Title Z/A"),
    NotListened("Not Listened to"),
    Listened("Listened to"),
}

enum class LibraryLayout(val label: String) { Grid2("2 Wide"), Grid3("3 Wide"), List("List") }

data class Settings(
    /** False while the colors follow the cover ("Cover Image"); true once picked by hand ("Custom"). */
    val customColors: Boolean = false,
    val primary: Int = DEFAULT_PRIMARY,
    val secondary: Int = DEFAULT_SECONDARY,
    val dropShadow: Boolean = true,
    val backgroundOverlay: Boolean = true,
    val blur: Level = Level.Most,
    val opacity: Level = Level.Most,
    val folderUri: String? = null,
    val folderLabel: String? = null,
    val skipSeconds: Int = 10,
    val speed: Float = 1f,
    val sort: SortOrder = SortOrder.OldNew,
    val layout: LibraryLayout = LibraryLayout.Grid2,
    val currentBookId: String? = null,
    /** Set when the Now Playing bar is swiped away, cleared when another book starts. */
    val nowPlayingHidden: Boolean = false,
    /** The sleep timer length picked last time. */
    val sleepMinutes: Int = 30,
) {
    companion object {
        const val DEFAULT_PRIMARY = 0xFFFBC134.toInt()
        const val DEFAULT_SECONDARY = 0xFFFF0A78.toInt()
    }
}
