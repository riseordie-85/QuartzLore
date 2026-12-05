package com.timcordova.quartzlore.playback

import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.timcordova.quartzlore.AppGraph
import com.timcordova.quartzlore.LoreApp
import com.timcordova.quartzlore.MainActivity
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Kinds
import com.timcordova.quartzlore.link.QuartzLink
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/**
 * Plays books in the background. The media session gives Android the notification, lock screen,
 * headphone and Bluetooth controls; previous/next there move between chapters, not files.
 */
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private lateinit var graph: AppGraph
    private val handler = Handler(Looper.getMainLooper())
    private var playingSince = 0L
    private val scope = MainScope()

    /** The sleep timer as last shared with Quartz Reader. */
    private var sleepExtras = Bundle()

    private lateinit var recorder: SessionRecorder
    private var saves = 0

    private val saver = object : Runnable {
        override fun run() {
            save()
            // Every 3 minutes, close the listening-log stretch and start a fresh one.
            if (++saves % 36 == 0) session?.player?.let { recorder.roll(it) }
            handler.postDelayed(this, 5_000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        graph = (application as LoreApp).graph
        recorder = SessionRecorder(graph)
        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
        val player = ChapterPlayer(exo, graph)
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) recorder.begin(player) else recorder.end(player)
                if (isPlaying) {
                    playingSince = SystemClock.elapsedRealtime()
                    handler.removeCallbacks(saver)
                    handler.postDelayed(saver, 5_000)
                } else {
                    save()
                    handler.removeCallbacks(saver)
                }
            }

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                // Moving from one file into the next during playback isn't a jump worth saving early.
                if (reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION) save()
                if (reason == Player.DISCONTINUITY_REASON_SEEK) {
                    val old = recorder.locate(oldPosition.mediaItem, oldPosition.mediaItemIndex, oldPosition.positionMs)
                    val new = recorder.locate(newPosition.mediaItem, newPosition.mediaItemIndex, newPosition.positionMs)
                    if (old != null && new != null && old.first == new.first) {
                        val wasOpen = recorder.open
                        recorder.end(player, at = old.second)
                        val jump = new.second - old.second
                        if (jump != 0L) {
                            graph.log.event(if (jump < 0) Kinds.REWIND else Kinds.SKIP, old.first, old.second, kotlin.math.abs(jump))
                        }
                        if (wasOpen) recorder.begin(player)
                    }
                }
            }

            override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
                // Changed from Quartz Reader too, so the speed is kept the same way Lore's own screen keeps it.
                val speed = playbackParameters.speed
                if (graph.store.settings.value.speed != speed) graph.store.updateSettings { it.copy(speed = speed) }
                recorder.roll(player)
                graph.log.event(Kinds.SPEED, recorder.current(player)?.first, value = (playbackParameters.speed * 100).toLong())
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) {
                    val at = recorder.current(player)
                    graph.log.event(Kinds.PAUSE, at?.first, at?.second ?: 0)
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) {
                    val (bookId, _) = MediaIds.parse(player.currentMediaItem?.mediaId) ?: (null to 0)
                    val book = graph.store.book(bookId)
                    recorder.end(player, at = book?.durationMs)
                    save(finished = true)
                    if (book != null) graph.log.event(Kinds.FINISH, book.id, book.durationMs)
                }
            }
        })

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        graph.sleep.attach(player)
        session = MediaSession.Builder(this, player)
            .setSessionActivity(open)
            .setCallback(SessionCallback())
            .build()
        shareSleepTimer()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) {
            save()
            stopSelf()
        }
    }

    override fun onDestroy() {
        scope.cancel()
        session?.player?.let { recorder.end(it) }
        save()
        handler.removeCallbacks(saver)
        session?.run {
            graph.sleep.detach(player)
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }

    /** Writes the current position; also counts the time listened since the last save. */
    private fun save(finished: Boolean = false) {
        val player = session?.player ?: return
        val (bookId, _) = MediaIds.parse(player.currentMediaItem?.mediaId) ?: return
        val book = graph.store.book(bookId) ?: return
        val track = book.tracks.getOrNull(player.currentMediaItemIndex) ?: return
        val now = SystemClock.elapsedRealtime()
        val listened = if (playingSince > 0) now - playingSince else 0
        playingSince = if (player.isPlaying) now else 0
        val position = if (finished) book.durationMs else track.startMs + player.currentPosition
        graph.store.saveProgress(bookId, position, listened, finished = if (finished) true else null)
    }

    /** The sleep timer, for Quartz Reader's player bar: whether it's on, and roughly how long is left. */
    private fun shareSleepTimer() {
        scope.launch {
            graph.sleep.state
                .map { state ->
                    val mode = when (state.mode) {
                        SleepMode.Off -> "off"
                        is SleepMode.Minutes -> "minutes"
                        SleepMode.EndOfChapter -> "chapter"
                    }
                    // To the minute, so the session isn't updated every tick.
                    mode to (state.remainingMs + 59_999) / 60_000 * 60_000
                }
                .distinctUntilChanged()
                .collect { (mode, left) ->
                    val extras = Bundle().apply {
                        putString(QuartzLink.Player.SLEEP_MODE, mode)
                        putLong(QuartzLink.Player.SLEEP_LEFT, left)
                    }
                    sleepExtras = extras
                    // Only to Quartz Reader, not to every app that can see the media session.
                    val current = session ?: return@collect
                    current.connectedControllers.filter(::trusted).forEach { current.setSessionExtras(it, extras) }
                }
        }
    }

    /** Lore itself, and apps signed with its key: Quartz Reader. */
    private fun trusted(controller: MediaSession.ControllerInfo): Boolean =
        controller.uid == Process.myUid() ||
            packageManager.checkSignatures(controller.uid, Process.myUid()) == PackageManager.SIGNATURE_MATCH

    /** Where the player is on the loaded book's whole timeline. */
    private fun place(player: Player): Pair<Book, Long>? {
        val (bookId, _) = MediaIds.parse(player.currentMediaItem?.mediaId) ?: return null
        val book = graph.store.book(bookId) ?: return null
        val track = book.tracks.getOrNull(player.currentMediaItemIndex) ?: return null
        return book to (track.startMs + player.currentPosition).coerceIn(0, book.durationMs)
    }

    /** Makes [book] the current book at [positionMs], as opening it in Lore would. */
    private fun open(player: Player, book: Book, positionMs: Long, play: Boolean) {
        val store = graph.store
        val target = positionMs.coerceIn(0, book.durationMs)
        store.updateSettings { it.copy(currentBookId = book.id, nowPlayingHidden = false) }
        store.removeFromUpNext(book.id)
        if (store.progress.value[book.id]?.finished == true) store.setFinished(book.id, false)
        val (index, offset) = book.locate(target)
        if (MediaIds.parse(player.currentMediaItem?.mediaId)?.first == book.id) {
            player.seekTo(index, offset)
            // After a playback error the player sits idle until it's prepared again.
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
        } else {
            // Keep the place in the book that was playing before it's replaced.
            save()
            player.setMediaItems(book.tracks.indices.map { MediaIds.item(book, it, withUri = true) }, index, offset)
            player.setPlaybackSpeed(store.settings.value.speed)
            player.prepare()
        }
        if (play) player.play()
    }

    private inner class SessionCallback : MediaSession.Callback {
        /**
         * Everyone gets the usual controls: the notification, lock screen, headphones and cars.
         * Apps signed with Lore's own key, which is to say Quartz Reader, also get the commands
         * its player bar needs.
         */
        override fun onConnect(session: MediaSession, controller: MediaSession.ControllerInfo): MediaSession.ConnectionResult {
            if (!trusted(controller)) return super.onConnect(session, controller)
            val commands = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon().apply {
                listOf(QuartzLink.Player.OPEN, QuartzLink.Player.SEEK, QuartzLink.Player.SLEEP, QuartzLink.Player.BOOKMARK)
                    .forEach { add(SessionCommand(it, Bundle.EMPTY)) }
            }.build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(commands)
                .setSessionExtras(sleepExtras)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle,
        ): ListenableFuture<SessionResult> {
            val player = session.player
            fun done(ok: Boolean) = Futures.immediateFuture(SessionResult(if (ok) SessionResult.RESULT_SUCCESS else SessionError.ERROR_BAD_VALUE))
            // Seeks and bookmarks name their book, so they never land in another one that's playing now.
            fun meant(book: Book) = args.getString(QuartzLink.Player.BOOK).let { it == null || it == book.id }
            return when (customCommand.customAction) {
                QuartzLink.Player.OPEN -> {
                    val result = SettableFuture.create<SessionResult>()
                    scope.launch {
                        // Started by Reader, Lore's library may still be loading.
                        withTimeoutOrNull(5_000) { graph.store.libraryLoaded.first { it } }
                        val book = graph.store.book(args.getString(QuartzLink.Player.BOOK))?.takeIf { it.tracks.isNotEmpty() }
                        // Reader may have gone while the library loaded; then nobody wants this anymore.
                        val stillThere = controller in session.connectedControllers
                        if (book != null && stillThere) {
                            open(player, book, args.getLong(QuartzLink.Player.POSITION), args.getBoolean(QuartzLink.Player.PLAY))
                        }
                        result.set(SessionResult(if (book != null && stillThere) SessionResult.RESULT_SUCCESS else SessionError.ERROR_BAD_VALUE))
                    }
                    result
                }
                QuartzLink.Player.SEEK -> {
                    val (book, _) = place(player)?.takeIf { meant(it.first) } ?: return done(false)
                    // A Read-Along map gives places as a file and a time in it.
                    val fileName = args.getString(QuartzLink.Player.TRACK_NAME)
                    val start = if (fileName == null) 0L else {
                        book.tracks.firstOrNull { it.name.equals(fileName, ignoreCase = true) }?.startMs ?: return done(false)
                    }
                    val (index, offset) = book.locate((start + args.getLong(QuartzLink.Player.POSITION)).coerceIn(0, book.durationMs))
                    player.seekTo(index, offset)
                    done(true)
                }
                QuartzLink.Player.SLEEP -> {
                    when (val minutes = args.getInt(QuartzLink.Player.MINUTES)) {
                        0 -> graph.sleep.cancel()
                        -1 -> graph.sleep.startEndOfChapter()
                        else -> graph.sleep.startMinutes(minutes.coerceIn(1, 240))
                    }
                    done(true)
                }
                QuartzLink.Player.BOOKMARK -> {
                    val (book, position) = place(player)?.takeIf { meant(it.first) } ?: return done(false)
                    graph.store.addBookmark(book.id, position)
                    graph.log.event(Kinds.BOOKMARK, book.id, position)
                    done(true)
                }
                else -> super.onCustomCommand(session, controller, customCommand, args)
            }
        }

        /** Controllers send only IDs; the service fills in the file and details from the library. */
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.mapNotNull { resolve(it) }.toMutableList())

        private fun resolve(item: MediaItem): MediaItem? {
            val (bookId, index) = MediaIds.parse(item.mediaId) ?: return null
            val book = graph.store.book(bookId) ?: return null
            return MediaIds.item(book, index, withUri = true)
        }
    }
}

object MediaIds {
    fun id(bookId: String, index: Int) = "$bookId#$index"

    fun parse(mediaId: String?): Pair<String, Int>? {
        if (mediaId == null) return null
        val bookId = mediaId.substringBefore('#')
        val index = mediaId.substringAfter('#', "").toIntOrNull() ?: return null
        return bookId to index
    }

    fun item(book: Book, index: Int, withUri: Boolean): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(book.title)
            .setArtist(book.author)
            .setAlbumTitle(book.series ?: book.title)
            .setAlbumArtist(book.author)
            .setArtworkUri(book.coverPath?.let { Uri.fromFile(File(it)) })
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setExtras(
                Bundle().apply {
                    putLong(QuartzLink.Player.TRACK_START, book.tracks.getOrNull(index)?.startMs ?: 0L)
                    putString(QuartzLink.Player.TRACK_NAME, book.tracks.getOrNull(index)?.name)
                },
            )
            .build()
        val builder = MediaItem.Builder().setMediaId(id(book.id, index)).setMediaMetadata(metadata)
        if (withUri) book.tracks.getOrNull(index)?.let { builder.setUri(it.uri) }
        return builder.build()
    }
}

/** Makes the system's previous/next buttons step through chapters, and skip back/forward use the chosen amount. */
private class ChapterPlayer(player: Player, private val graph: AppGraph) : ForwardingPlayer(player) {

    private fun book(): Book? = MediaIds.parse(currentMediaItem?.mediaId)?.let { graph.store.book(it.first) }

    private fun globalPosition(book: Book): Long =
        (book.tracks.getOrNull(currentMediaItemIndex)?.startMs ?: 0) + currentPosition

    private fun seekGlobal(book: Book, positionMs: Long) {
        val (index, offset) = book.locate(positionMs)
        seekTo(index, offset)
    }

    override fun getAvailableCommands(): Player.Commands {
        val base = super.getAvailableCommands()
        if (mediaItemCount == 0) return base
        return base.buildUpon()
            .add(Player.COMMAND_SEEK_TO_NEXT)
            .add(Player.COMMAND_SEEK_TO_PREVIOUS)
            .add(Player.COMMAND_SEEK_BACK)
            .add(Player.COMMAND_SEEK_FORWARD)
            .build()
    }

    override fun isCommandAvailable(command: Int): Boolean {
        if (mediaItemCount > 0 && command in CHAPTER_COMMANDS) return true
        return super.isCommandAvailable(command)
    }

    override fun seekToNext() {
        val book = book() ?: return super.seekToNext()
        val position = globalPosition(book)
        val next = book.chapters.getOrNull(book.chapterIndexAt(position) + 1) ?: return
        seekGlobal(book, next.startMs)
    }

    override fun seekToPrevious() {
        val book = book() ?: return super.seekToPrevious()
        val position = globalPosition(book)
        val index = book.chapterIndexAt(position)
        val chapter = book.chapters.getOrNull(index) ?: return
        // Like a music player: a few seconds in, "previous" restarts the chapter.
        val target = if (position - chapter.startMs > 3_000 || index == 0) chapter.startMs else book.chapters[index - 1].startMs
        seekGlobal(book, target)
    }

    override fun seekBack() {
        val book = book() ?: return super.seekBack()
        seekGlobal(book, globalPosition(book) - graph.store.settings.value.skipSeconds * 1000L)
    }

    override fun seekForward() {
        val book = book() ?: return super.seekForward()
        seekGlobal(book, globalPosition(book) + graph.store.settings.value.skipSeconds * 1000L)
    }

    companion object {
        private val CHAPTER_COMMANDS = setOf(
            Player.COMMAND_SEEK_TO_NEXT,
            Player.COMMAND_SEEK_TO_PREVIOUS,
            Player.COMMAND_SEEK_BACK,
            Player.COMMAND_SEEK_FORWARD,
        )
    }
}
