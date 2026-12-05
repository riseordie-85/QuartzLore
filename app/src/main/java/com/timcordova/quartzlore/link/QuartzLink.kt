package com.timcordova.quartzlore.link

import android.content.Context
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Process
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import org.json.JSONArray
import kotlin.math.abs

/*
 * The link between Quartz Reader and Quartz Lore, kept the same in both apps. Each app shares its
 * books and places through a content provider that only apps signed with the same key can read,
 * so nothing leaves the phone. Places move between an ebook and its audiobook by their chapters.
 */

/** A chapter's name and where it starts: milliseconds into an audiobook, or 0 to 1 through an ebook. */
data class LinkChapter(val title: String, val start: Double)

/** A book as one app shares it with the other. */
data class LinkedBook(
    val id: String,
    val title: String,
    val author: String,
    val chapters: List<LinkChapter>,
    /** The whole book: its length in milliseconds for audio, 1 for an ebook. */
    val length: Double,
    val place: Double,
    val placedAt: Long,
    val finished: Boolean,
    val primary: Int? = null,
    val secondary: Int? = null,
)

/** How sure a title and author match: clearly the same book, maybe, or not at all. */
enum class Match { Clear, Maybe, None }

object QuartzLink {
    const val READER = "com.timcordova.quartzreader.link"
    const val LORE = "com.timcordova.quartzlore.link"

    /**
     * Quartz Lore's player, as Quartz Reader's player bar drives it. Play, pause, skips and
     * chapters are the player's own commands; these are the extras, and Lore only lets apps
     * signed with its own key send them.
     */
    object Player {
        const val PACKAGE = "com.timcordova.quartzlore"
        const val SERVICE = "com.timcordova.quartzlore.playback.PlaybackService"

        /** Opens a book at a place on its whole timeline: [BOOK], [POSITION], [PLAY]. */
        const val OPEN = "quartz.open"
        /** Goes to a place on the whole book: [POSITION]. */
        const val SEEK = "quartz.seek"
        /** Sets the sleep timer: [MINUTES], with 0 to turn it off and -1 for the end of the chapter. */
        const val SLEEP = "quartz.sleep"
        /** Bookmarks where the book is now. */
        const val BOOKMARK = "quartz.bookmark"

        const val BOOK = "book"
        const val POSITION = "position"
        const val PLAY = "play"
        const val MINUTES = "minutes"

        /** In each file's details: where that file starts on the whole book, in milliseconds. */
        const val TRACK_START = "quartz.trackStart"

        /** In each file's details: the file's name, which Read-Along maps go by. */
        const val TRACK_NAME = "quartz.trackName"

        /** In the session's extras: the sleep timer as "off", "minutes" or "chapter", and its time left. */
        const val SLEEP_MODE = "quartz.sleepMode"
        const val SLEEP_LEFT = "quartz.sleepLeft"
    }

    private val COLUMNS = arrayOf("id", "title", "author", "chapters", "length", "place", "placedAt", "finished", "primary", "secondary")

    /**
     * Whether the app asking is signed with this app's own key: only the Quartz apps are. Anything
     * else gets an empty answer, and a mismatched build quietly doesn't link.
     */
    fun trusted(context: Context): Boolean =
        context.packageManager.checkSignatures(Binder.getCallingUid(), Process.myUid()) == PackageManager.SIGNATURE_MATCH

    /** The books for a provider to hand back. */
    fun cursor(books: List<LinkedBook>): Cursor = MatrixCursor(COLUMNS).apply {
        books.forEach { b ->
            val chapters = JSONArray().apply { b.chapters.forEach { put(JSONArray().put(it.title).put(it.start)) } }
            addRow(arrayOf<Any?>(b.id, b.title, b.author, chapters.toString(), b.length, b.place, b.placedAt, if (b.finished) 1 else 0, b.primary, b.secondary))
        }
    }

    /** The other app's books, or none when it isn't installed or can't be reached. */
    fun read(context: Context, authority: String): List<LinkedBook> = runCatching {
        context.contentResolver.query(Uri.parse("content://$authority/books"), null, null, null, null)?.use { c ->
            buildList {
                while (c.moveToNext()) {
                    val chapters = JSONArray(c.getString(c.getColumnIndexOrThrow("chapters"))).let { a ->
                        List(a.length()) { i -> a.getJSONArray(i).let { LinkChapter(it.getString(0), it.getDouble(1)) } }
                    }
                    fun int(name: String) = c.getColumnIndexOrThrow(name).let { if (c.isNull(it)) null else c.getInt(it) }
                    add(
                        LinkedBook(
                            id = c.getString(c.getColumnIndexOrThrow("id")),
                            title = c.getString(c.getColumnIndexOrThrow("title")),
                            author = c.getString(c.getColumnIndexOrThrow("author")).orEmpty(),
                            chapters = chapters,
                            length = c.getDouble(c.getColumnIndexOrThrow("length")),
                            place = c.getDouble(c.getColumnIndexOrThrow("place")),
                            placedAt = c.getLong(c.getColumnIndexOrThrow("placedAt")),
                            finished = c.getInt(c.getColumnIndexOrThrow("finished")) == 1,
                            primary = int("primary"),
                            secondary = int("secondary"),
                        ),
                    )
                }
            }
        }.orEmpty()
    }.getOrDefault(emptyList())

    // ---- Matching books --------------------------------------------------------------------------

    private val ARTICLE = Regex("^(the|a|an) ")
    private val NOISE = Regex("\\b(unabridged|abridged|a novel|audiobook|ebook|(book|volume|vol|part) \\d+)\\b")

    /** A title cut down to its words: no subtitle, series marks, articles or punctuation. */
    fun mainTitle(title: String): String = title.lowercase()
        .replace(Regex("[(\\[][^)\\]]*[)\\]]"), " ")
        .substringBefore(':')
        .replace(NOISE, " ")
        .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
        .trim()
        .replace(ARTICLE, "")
        // Library order, as in "Hobbit, The".
        .replace(Regex(" (the|a|an)$"), "")
        .replace(Regex("\\s+"), " ")

    /** Each author's last name: "Rebecca Yarros" and "Yarros, Rebecca" both give "yarros". */
    fun lastNames(author: String): Set<String> = author.lowercase()
        .split(Regex(";|&|\\band\\b|/|\\|"))
        .mapNotNull { name ->
            val parts = if (',' in name) name.substringBefore(',') else name
            parts.replace(Regex("[^\\p{L}\\s-]"), " ").trim().split(Regex("\\s+")).lastOrNull()?.takeIf { it.length > 1 }
        }
        .toSet()

    /**
     * Clear when the titles say the same thing and an author is shared. Maybe when the titles
     * match but the authors don't, when one has no author, or when one title holds the other.
     */
    fun match(titleA: String, authorA: String, titleB: String, authorB: String): Match {
        val a = mainTitle(titleA)
        val b = mainTitle(titleB)
        if (a.isEmpty() || b.isEmpty()) return Match.None
        val namesA = lastNames(authorA)
        val namesB = lastNames(authorB)
        val sameAuthor = namesA.any { it in namesB }
        val noAuthor = namesA.isEmpty() || namesB.isEmpty()
        return when {
            a == b && sameAuthor -> Match.Clear
            a == b -> Match.Maybe
            sameAuthor && minOf(a.length, b.length) >= 4 && (a.startsWith(b) || b.startsWith(a)) -> Match.Maybe
            noAuthor && minOf(a.length, b.length) >= 6 && (a.startsWith(b) || b.startsWith(a)) -> Match.Maybe
            else -> Match.None
        }
    }

    /** The other app's copy of a book, and how sure the match is. A clear match beats a maybe. */
    fun find(title: String, author: String, others: List<LinkedBook>): Pair<LinkedBook, Match>? =
        others.map { it to match(title, author, it.title, it.author) }
            .filter { it.second != Match.None }
            .minByOrNull { it.second.ordinal }

    // ---- Moving a place between copies -------------------------------------------------------

    private val NUMBER_WORDS = listOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = listOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

    /** "twenty-one" or "Twenty One" as 21, up to 99. */
    private fun wordNumber(text: String): Int? {
        val words = text.lowercase().split(Regex("[\\s-]+")).filter { it.isNotBlank() }
        for (i in words.indices) {
            val tens = TENS.indexOf(words[i]).takeIf { it >= 2 }
            if (tens != null) {
                val unit = words.getOrNull(i + 1)?.let { NUMBER_WORDS.indexOf(it).takeIf { n -> n in 1..9 } } ?: 0
                return tens * 10 + unit
            }
            val small = NUMBER_WORDS.indexOf(words[i])
            if (small >= 1) return small
        }
        return null
    }

    /**
     * What a chapter's title says about which chapter it is, so the two copies can be lined up:
     * "Chapter 12", "12" and "Twelve" all say chapter 12. Parts and books count separately, and
     * prologues and epilogues are themselves.
     */
    fun chapterKey(title: String): String? {
        val t = title.lowercase().trim()
        if (t.isEmpty()) return null
        for (special in listOf("prologue", "epilogue", "interlude", "afterword", "foreword", "introduction")) {
            if (t.startsWith(special)) return special
        }
        val kind = when {
            t.startsWith("part") -> "part"
            t.startsWith("book") -> "book"
            else -> "chapter"
        }
        val number = Regex("\\d+").find(t)?.value?.toIntOrNull() ?: wordNumber(t.take(40))
        if (number != null) return "$kind $number"
        // No number: the words themselves, for titled chapters.
        return mainTitle(t).takeIf { it.length >= 3 }?.let { "title $it" }
    }

    /** Chapters both copies have, in order: the longest run of matching keys. */
    private fun anchors(from: List<LinkChapter>, to: List<LinkChapter>): List<Pair<Double, Double>> {
        val a = from.map { chapterKey(it.title) }
        val b = to.map { chapterKey(it.title) }
        val n = a.size
        val m = b.size
        if (n == 0 || m == 0) return emptyList()
        val best = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                best[i][j] = if (a[i] != null && a[i] == b[j]) best[i + 1][j + 1] + 1 else maxOf(best[i + 1][j], best[i][j + 1])
            }
        }
        val pairs = mutableListOf<Pair<Double, Double>>()
        var i = 0
        var j = 0
        while (i < n && j < m) {
            when {
                a[i] != null && a[i] == b[j] -> {
                    pairs += from[i].start to to[j].start
                    i++
                    j++
                }
                best[i + 1][j] >= best[i][j + 1] -> i++
                else -> j++
            }
        }
        // Starts must keep moving forward in both copies to stretch between them.
        return pairs.fold(mutableListOf()) { kept, pair ->
            if (kept.isEmpty() || (pair.first > kept.last().first && pair.second > kept.last().second)) kept += pair
            kept
        }
    }

    /**
     * The shared chapters, the same whichever copy a place moves from, so a place moved there and
     * back ends up where it started: always worked out in one order, then turned around if needed.
     */
    private fun sharedAnchors(from: List<LinkChapter>, to: List<LinkChapter>): List<Pair<Double, Double>> {
        val a = from.joinToString("|") { chapterKey(it.title).orEmpty() }
        val b = to.joinToString("|") { chapterKey(it.title).orEmpty() }
        val swap = from.size > to.size || (from.size == to.size && a > b)
        return if (swap) anchors(to, from).map { (x, y) -> y to x } else anchors(from, to)
    }

    /**
     * Moves [place] in one copy to the same spot in the other: lined up at every chapter both
     * have, and in between by how far through that stretch it is. With no chapters in common it
     * falls back to how far through the whole book it is.
     */
    fun translate(
        from: List<LinkChapter>,
        fromLength: Double,
        place: Double,
        to: List<LinkChapter>,
        toLength: Double,
    ): Double {
        val stretch = stretchAt(from, fromLength, place, to, toLength) ?: return 0.0
        val at = place.coerceIn(0.0, fromLength)
        val fraction = stretch.fraction(at)
        return (stretch.toStart + fraction * (stretch.toEnd - stretch.toStart)).coerceIn(0.0, toLength)
    }

    /** A stretch between two chapters both copies share, in each copy's own measure. */
    data class Stretch(val fromStart: Double, val fromEnd: Double, val toStart: Double, val toEnd: Double) {
        /** How far through the stretch [place] is, from 0 to 1. */
        fun fraction(place: Double): Double =
            if (fromEnd <= fromStart) 0.0 else ((place - fromStart) / (fromEnd - fromStart)).coerceIn(0.0, 1.0)
    }

    /** The stretch [place] falls in: from the last chapter both copies share to the next one. */
    fun stretchAt(
        from: List<LinkChapter>,
        fromLength: Double,
        place: Double,
        to: List<LinkChapter>,
        toLength: Double,
    ): Stretch? {
        if (fromLength <= 0 || toLength <= 0) return null
        val points = buildList {
            add(0.0 to 0.0)
            addAll(sharedAnchors(from, to).filter { it.first > 0 && it.second > 0 && it.first < fromLength && it.second < toLength })
            add(fromLength to toLength)
        }
        val at = place.coerceIn(0.0, fromLength)
        val index = points.indexOfLast { it.first <= at }.coerceIn(0, points.size - 2)
        val (fromStart, toStart) = points[index]
        val (fromEnd, toEnd) = points[index + 1]
        return Stretch(fromStart, fromEnd, toStart, toEnd)
    }

    /** The chapter a place falls in, to say where the other copy is up to. */
    fun chapterAt(chapters: List<LinkChapter>, place: Double): LinkChapter? = chapters.lastOrNull { it.start <= place }

    /** Whether two places, as fractions of the book, are far enough apart to offer a jump. */
    fun apart(a: Double, b: Double): Boolean = abs(a - b) > 0.003
}
