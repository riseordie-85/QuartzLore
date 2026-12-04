package com.timcordova.quartzlore.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.timcordova.quartzlore.AppGraph
import com.timcordova.quartzlore.data.Session

/**
 * Turns what the player does into listening-log sessions: one per stretch of continuous
 * playback, split at every pause, jump and speed change (and every few minutes, so nothing
 * much is lost if the phone shuts the app down).
 */
class SessionRecorder(private val graph: AppGraph) {
    private var book: String? = null
    private var start = 0L
    private var from = 0L
    private var speed = 1f

    val open get() = book != null

    /** The book and timeline position for a player item and its offset. */
    fun locate(item: MediaItem?, index: Int, positionMs: Long): Pair<String, Long>? {
        val (bookId, _) = MediaIds.parse(item?.mediaId) ?: return null
        val b = graph.store.book(bookId) ?: return null
        val track = b.tracks.getOrNull(index) ?: return null
        return bookId to (track.startMs + positionMs)
    }

    fun current(p: Player) = locate(p.currentMediaItem, p.currentMediaItemIndex, p.currentPosition)

    fun begin(p: Player) {
        if (!p.isPlaying || open) return
        val (bookId, position) = current(p) ?: return
        book = bookId
        from = position
        start = System.currentTimeMillis()
        speed = p.playbackParameters.speed
    }

    /** Closes the open stretch, ending at [at] on the timeline (defaults to where the player is now). */
    fun end(p: Player, at: Long? = null) {
        val bookId = book ?: return
        book = null
        val to = (at ?: current(p)?.second ?: from).coerceAtLeast(from)
        graph.log.addSession(Session(bookId, start, System.currentTimeMillis(), from, to, speed))
    }

    fun roll(p: Player) {
        if (!open) return
        end(p)
        begin(p)
    }
}
