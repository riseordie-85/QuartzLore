package com.timcordova.quartzlore.playback

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.LoreStore

/**
 * The screens' handle on the player. Holds the playing state as Compose state and translates
 * between the book's whole timeline (what the screens use) and file + offset (what the player uses).
 */
class PlayerConnection(private val context: Context, private val store: LoreStore) {
    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private val waiting = ArrayList<(MediaController) -> Unit>()
    private val handler = Handler(Looper.getMainLooper())

    /** Book loaded in the player, or null when nothing is. */
    var loadedBookId by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    /** Position on the loaded book's whole timeline. */
    var position by mutableLongStateOf(0L)
        private set
    var speed by mutableFloatStateOf(store.settings.value.speed)
        private set

    private val ticker = object : Runnable {
        override fun run() {
            refreshPosition()
            if (isPlaying) handler.postDelayed(this, 200)
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = sync()
    }

    fun connect() {
        if (future != null) return
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val f = MediaController.Builder(context, token).buildAsync()
        future = f
        f.addListener({
            val c = runCatching { f.get() }.getOrNull()
            if (c == null || future !== f) {
                if (future === f) future = null
                return@addListener
            }
            controller = c
            c.addListener(listener)
            sync()
            waiting.toList().forEach { it(c) }
            waiting.clear()
        }, ContextCompat.getMainExecutor(context))
    }

    /** Lets go of the service when the app goes to the background; it keeps playing on its own. */
    fun disconnect() {
        handler.removeCallbacks(ticker)
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        controller = null
        future = null
        waiting.clear()
    }

    private fun withController(action: (MediaController) -> Unit) {
        val c = controller
        if (c != null) action(c) else {
            waiting += action
            connect()
        }
    }

    private fun sync() {
        val c = controller ?: return
        loadedBookId = MediaIds.parse(c.currentMediaItem?.mediaId)?.first
        isPlaying = c.isPlaying
        speed = c.playbackParameters.speed
        refreshPosition()
        handler.removeCallbacks(ticker)
        if (isPlaying) handler.postDelayed(ticker, 200)
    }

    private fun refreshPosition() {
        val c = controller ?: return
        val book = store.book(loadedBookId) ?: return
        val track = book.tracks.getOrNull(c.currentMediaItemIndex) ?: return
        position = (track.startMs + c.currentPosition).coerceIn(0, book.durationMs)
    }

    /** Where a book is, whether or not it's the one in the player. */
    fun positionOf(book: Book): Long =
        if (book.id == loadedBookId) position else store.progress.value[book.id]?.positionMs ?: 0

    // ---- Actions -----------------------------------------------------------------------------

    /** Makes [book] the current book. Starts it if [play], or if another book was already playing. */
    fun open(book: Book, play: Boolean = false) {
        val wasPlaying = isPlaying
        store.updateSettings { it.copy(currentBookId = book.id, nowPlayingHidden = false) }
        store.removeFromUpNext(book.id)
        if (book.id == loadedBookId) {
            if (play) withController { it.play() }
            return
        }
        val saved = store.progress.value[book.id]
        val start = if (saved == null || saved.finished) 0 else saved.positionMs
        if (saved?.finished == true) store.setFinished(book.id, false)
        load(book, start, play || wasPlaying)
    }

    fun togglePlay() {
        if (isPlaying) {
            withController { it.pause() }
            return
        }
        val current = store.book(store.settings.value.currentBookId) ?: return
        if (current.id == loadedBookId) {
            withController { c ->
                if (c.playbackState == Player.STATE_ENDED) seekTo(0)
                c.play()
            }
        } else {
            open(current, play = true)
        }
    }

    fun pause() = withController { it.pause() }

    private fun load(book: Book, startMs: Long, play: Boolean) {
        val items = book.tracks.indices.map { MediaIds.item(book, it, withUri = false) }
        val (index, offset) = book.locate(startMs)
        loadedBookId = book.id
        position = startMs
        withController { c ->
            c.setMediaItems(items, index, offset)
            c.setPlaybackSpeed(store.settings.value.speed)
            c.prepare()
            if (play) c.play()
        }
    }

    fun seekTo(positionMs: Long) {
        val book = store.book(loadedBookId) ?: store.book(store.settings.value.currentBookId) ?: return
        val target = positionMs.coerceIn(0, book.durationMs)
        if (book.id != loadedBookId) {
            store.saveProgress(book.id, target, 0)
            load(book, target, play = false)
            return
        }
        val (index, offset) = book.locate(target)
        position = target
        withController { it.seekTo(index, offset) }
    }

    fun skip(seconds: Int) {
        seekTo(currentPosition() + seconds * 1000L)
    }

    fun nextChapter() {
        val book = currentBook() ?: return
        val next = book.chapters.getOrNull(book.chapterIndexAt(currentPosition()) + 1) ?: return
        seekTo(next.startMs)
    }

    fun previousChapter() {
        val book = currentBook() ?: return
        val pos = currentPosition()
        val index = book.chapterIndexAt(pos)
        val chapter = book.chapters.getOrNull(index) ?: return
        val target = if (pos - chapter.startMs > 3_000 || index == 0) chapter.startMs else book.chapters[index - 1].startMs
        seekTo(target)
    }

    fun changeSpeed(value: Float) {
        val v = (Math.round(value * 100f) / 100f).coerceIn(0.5f, 3.5f)
        speed = v
        store.updateSettings { it.copy(speed = v) }
        if (controller != null) controller?.setPlaybackSpeed(v)
    }

    private fun currentBook(): Book? = store.book(loadedBookId) ?: store.book(store.settings.value.currentBookId)
    private fun currentPosition(): Long = currentBook()?.let { positionOf(it) } ?: 0
}
