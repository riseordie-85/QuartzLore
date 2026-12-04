package com.timcordova.quartzlore.achievements

import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Kinds
import com.timcordova.quartzlore.data.LogEvent
import com.timcordova.quartzlore.data.Progress
import com.timcordova.quartzlore.data.Session
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

private const val MINUTE = 60_000L
private const val HOUR = 60 * MINUTE
private const val DAY = 24 * HOUR

/** Everything the achievement rules look at, worked out once per check from the listening log. */
class Stats(
    sessionsIn: List<Session>,
    eventsIn: List<LogEvent>,
    val books: List<Book>,
    val progress: Map<String, Progress>,
    val unlockedCount: Int,
    val now: Long = System.currentTimeMillis(),
    private val zone: ZoneId = ZoneId.systemDefault(),
) {
    val byId = books.associateBy { it.id }
    val sessions = sessionsIn.filter { it.book in byId }.sortedBy { it.start }
    val events = eventsIn.sortedBy { it.at }
    private val sessionsByBook = sessions.groupBy { it.book }

    /** Books that played to their end (not ones marked finished by hand). */
    val finishes = events.filter { it.kind == Kinds.FINISH && it.book in byId }
    val finishedBooks: List<Book> = finishes.mapNotNull { byId[it.book] }.distinctBy { it.id }
    private val finishedIds = finishedBooks.map { it.id }.toSet()

    // ---- Time of day ----------------------------------------------------------------------------

    private val hourly = HashMap<LocalDate, LongArray>()

    init {
        for (s in sessions) {
            var t = s.start
            while (t < s.end) {
                val zdt = Instant.ofEpochMilli(t).atZone(zone)
                val nextHour = zdt.truncatedTo(ChronoUnit.HOURS).plusHours(1).toInstant().toEpochMilli()
                val chunkEnd = minOf(nextHour, s.end)
                hourly.getOrPut(zdt.toLocalDate()) { LongArray(24) }[zdt.hour] += chunkEnd - t
                t = chunkEnd
            }
        }
    }

    val daily: Map<LocalDate, Long> = hourly.mapValues { it.value.sum() }
    private val days = daily.filterValues { it > 0 }.keys.sorted()

    fun day(date: LocalDate) = daily[date] ?: 0L
    fun window(date: LocalDate, fromHour: Int, toHour: Int): Long =
        hourly[date]?.let { h -> (fromHour until toHour).sumOf { h[it] } } ?: 0L

    val longestStreak: Int = run {
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in days) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        best
    }

    val maxDayMs: Long = daily.values.maxOrNull() ?: 0L

    val maxWeekendMs: Long = days.filter { it.dayOfWeek == DayOfWeek.SATURDAY || it.dayOfWeek == DayOfWeek.SUNDAY }
        .map { if (it.dayOfWeek == DayOfWeek.SATURDAY) it else it.minusDays(1) }
        .distinct()
        .maxOfOrNull { sat -> day(sat) + day(sat.plusDays(1)) } ?: 0L

    /** Longest run of days in a row with at least a minute of listening before 8 AM. */
    val earlyMorningRun: Int = run {
        var best = 0
        var run = 0
        var prev: LocalDate? = null
        for (d in days.filter { window(it, 0, 8) >= MINUTE }) {
            run = if (prev != null && prev.plusDays(1) == d) run + 1 else 1
            best = maxOf(best, run)
            prev = d
        }
        best
    }

    fun anyWindow(fromHour: Int, toHour: Int, atLeast: Long) = days.any { window(it, fromHour, toHour) >= atLeast }

    val maxRushHourMs: Long = days.maxOfOrNull { window(it, 7, 9) + window(it, 16, 18) } ?: 0L

    /** A day with a little listening that kept yesterday's streak going. */
    val bareMinimum: Boolean = days.any { d -> day(d) in 1 until 2 * MINUTE && day(d.minusDays(1)) > 0 }

    // ---- Speed ----------------------------------------------------------------------------------

    fun msAtSpeed(atLeast: Float) = sessions.filter { it.speed >= atLeast - 0.001f }.sumOf { it.realMs }

    /** A finished book whose logged listening all happened at speeds [ok] and covered most of it. */
    fun finishedAllAt(ok: (Float) -> Boolean) = finishedBooks.any { b ->
        val list = sessionsByBook[b.id].orEmpty()
        list.isNotEmpty() && list.all { ok(it.speed) } && list.sumOf { it.to - it.from } >= b.durationMs * 0.9
    }

    val chapterAtSpeed: Boolean = sessions.filter { it.speed >= 2.499f }.any { s ->
        byId[s.book]?.chapters?.any { c -> c.endMs > s.from && c.endMs <= s.to } == true
    }

    // ---- Books ----------------------------------------------------------------------------------

    val startedSeries = sessions.any { byId[it.book]?.series != null }

    val bingeSeries: Boolean = run {
        val order = finishes.mapNotNull { byId[it.book] }
        order.indices.any { i ->
            i + 2 < order.size && order[i].series != null &&
                order[i].series == order[i + 1].series && order[i].series == order[i + 2].series &&
                setOf(order[i].id, order[i + 1].id, order[i + 2].id).size == 3
        }
    }

    val seriesCompleted = books.filter { it.series != null }.groupBy { it.series!!.lowercase() }
        .values.any { group -> group.size >= 2 && group.all { it.id in finishedIds } }

    fun finishedLongerThan(hours: Int) = finishedBooks.any { it.durationMs > hours * HOUR }

    val novellaInADay = finishes.any { f ->
        val b = byId[f.book] ?: return@any false
        val first = sessionsByBook[b.id]?.firstOrNull()?.start ?: return@any false
        b.durationMs < 3 * HOUR && f.at - first <= DAY
    }

    val narratorMax: Int = finishedBooks.flatMap { b -> b.narrators.map { it.lowercase() }.distinct() }
        .groupingBy { it }.eachCount().values.maxOrNull() ?: 0

    val fullCast = finishedBooks.any { it.narrators.size > 1 || it.narrator.contains("full cast", ignoreCase = true) }

    val genresFinished = finishedBooks.flatMap { b -> b.genres.map { it.lowercase().trim() } }.toSet()

    val sciFiFantasyFinished = finishedBooks.count { b ->
        b.genres.any { g -> SFF.containsMatchIn(g) }
    }

    val inProgressNow = books.count { b -> progress[b.id]?.let { it.started && !it.finished } == true }
    val unstartedNow = books.count { b -> progress[b.id]?.let { it.started || it.finished } != true }

    private val firstImport = books.minOfOrNull { it.addedAt } ?: 0L

    val backlogBuster = finishes.any { f ->
        val b = byId[f.book] ?: return@any false
        b.fileDate > 0 && f.at - b.fileDate > 182 * DAY
    }

    val instantGratification = finishes.any { f ->
        val b = byId[f.book] ?: return@any false
        // Books that were already there on the first scan don't count as newly added.
        b.addedAt > firstImport + HOUR && f.at - b.addedAt <= 2 * DAY
    }

    val sideQuest = finishedBooks.any { b -> b.seriesIndex?.let { it % 1f != 0f } == true }

    // ---- Habits and quirks ----------------------------------------------------------------------

    private fun ofKind(kind: String) = events.filter { it.kind == kind }

    val glurp: Boolean = ofKind(Kinds.REWIND).windowed(3).any { it[2].at - it[0].at <= MINUTE }

    val bigRewind = ofKind(Kinds.REWIND).any { it.value > 15 * MINUTE }

    val sleepRoulette = ofKind(Kinds.SLEEP_EXTEND).windowed(3).any { it[2].at - it[0].at <= 6 * HOUR }

    val pastSleepTimer: Boolean = ofKind(Kinds.SLEEP_STOP).any { stop ->
        val after = sessions.filter { it.start >= stop.at && it.start <= stop.at + 3 * HOUR }
        after.isNotEmpty() && after.first().start <= stop.at + 15 * MINUTE && after.sumOf { it.realMs } >= 45 * MINUTE
    }

    val skippedCredits: Boolean = run {
        val skips = ofKind(Kinds.SKIP)
        books.any { b ->
            val credits = b.chapters.withIndex().filter { CREDITS.containsMatchIn(it.value.title) }
            val opening = credits.firstOrNull { it.index <= 1 }?.value
            val closing = credits.lastOrNull { it.index >= b.chapters.size - 2 && it.index > 1 }?.value
            opening != null && closing != null &&
                skips.any { it.book == b.id && it.position >= opening.startMs && it.position < opening.endMs } &&
                skips.any { it.book == b.id && it.position >= closing.startMs && it.position < closing.endMs }
        }
    }

    val commitmentIssues: Boolean = run {
        val starts = sessionsByBook.mapValues { it.value.first().start }.entries.map { it.value to "s" }
        val ends = finishes.map { it.at to "f" }
        var count = 0
        (starts + ends).sortedBy { it.first }.any { (_, type) ->
            if (type == "f") count = 0 else count++
            count >= 5
        }
    }

    val serialAbandoner = books.any { b ->
        val p = progress[b.id] ?: return@any false
        p.started && !p.finished && b.durationMs > 0 && p.positionMs < b.durationMs / 10 &&
            p.lastPlayedAt in 1 until now - 30 * DAY
    }

    val sunkCost = finishes.any { f ->
        val list = sessionsByBook[f.book].orEmpty().filter { it.start <= f.at }
        list.zipWithNext().any { (a, b) -> b.start - a.end > 30 * DAY }
    }

    val pauseChampion: Boolean = ofKind(Kinds.PAUSE).mapNotNull { e ->
        val b = byId[e.book] ?: return@mapNotNull null
        b.id to b.chapterIndexAt(e.position)
    }.groupingBy { it }.eachCount().values.any { it >= 20 }

    val whoNeedsSleep = finishes.any { Instant.ofEpochMilli(it.at).atZone(zone).hour in 2..4 }

    val bookHangover = finishes.any { f ->
        val next = sessions.firstOrNull { it.start > f.at } ?: return@any false
        next.start - f.at >= 3 * DAY
    }

    val plotTwist = ofKind(Kinds.REWIND).any { e ->
        val b = byId[e.book] ?: return@any false
        b.chapters.size > 1 && b.chapterIndexAt(e.position) == b.chapters.lastIndex
    }

    val iKnewIt = ofKind(Kinds.BOOKMARK).any { e ->
        val b = byId[e.book] ?: return@any false
        b.chapters.size > 2 && b.chapterIndexAt(e.position) == b.chapters.size - 2
    }

    val readTheManual = sessions.any { s ->
        byId[s.book]?.chapters?.any { c ->
            MANUAL.containsMatchIn(c.title) && minOf(s.to, c.endMs) - maxOf(s.from, c.startMs) >= 30_000
        } == true
    }

    companion object {
        private val SFF = Regex("sci|science fiction|fantasy|litrpg|space opera|gamelit|cyberpunk|dystopi", RegexOption.IGNORE_CASE)
        private val CREDITS = Regex("credits", RegexOption.IGNORE_CASE)
        private val MANUAL = Regex("author'?s note|afterword|acknowledg", RegexOption.IGNORE_CASE)
    }
}
