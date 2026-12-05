package com.timcordova.quartzlore.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.graph
import com.timcordova.quartzlore.link.LinkAnswers
import com.timcordova.quartzlore.link.LinkedBook
import com.timcordova.quartzlore.link.Match
import com.timcordova.quartzlore.link.QuartzLink
import com.timcordova.quartzlore.link.link
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface ReaderOffer {
    data class Same(val book: Book, val other: LinkedBook, val playedBefore: Long) : ReaderOffer
    data class Jump(val chapter: String?, val positionMs: Long) : ReaderOffer
}

/**
 * When the player opens on [book], finds its ebook in Quartz Reader. A clear match links on its
 * own and a doubtful one asks first. When Reader has been read since this was last listened to,
 * it offers to go to the same place.
 */
@Composable
fun ReaderLinkCheck(book: Book?, playedBefore: Long?) {
    val context = LocalContext.current
    val graph = context.graph
    var offer by remember { mutableStateOf<ReaderOffer?>(null) }
    // Counts each return to Lore, so coming back from Reader checks again.
    var resumes by remember { mutableIntStateOf(0) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val watcher = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) resumes++ }
        lifecycle.addObserver(watcher)
        onDispose { lifecycle.removeObserver(watcher) }
    }
    // The book the first check ran for: later checks use the last-played time Lore has now.
    var checked by remember { mutableStateOf<String?>(null) }

    fun jump(book: Book, other: LinkedBook, playedBefore: Long) {
        if (other.finished || other.placedAt <= playedBefore || other.place <= 0.0 || other.length <= 0.0) return
        val mine = book.link(null)
        if (mine.length <= 0.0) return
        val target = QuartzLink.translate(other.chapters, other.length, other.place, mine.chapters, mine.length)
        val here = graph.player.positionOf(book).toDouble()
        // Only when Reader is ahead, by more than a page's worth of listening.
        if (target - here <= maxOf(0.003 * mine.length, 60_000.0)) return
        offer = ReaderOffer.Jump(QuartzLink.chapterAt(other.chapters, other.place)?.title?.takeIf { it.isNotBlank() }, target.toLong())
    }

    LaunchedEffect(book?.id, resumes) {
        val open = book ?: return@LaunchedEffect
        if (offer != null) return@LaunchedEffect
        // The first time, the time from before the player opened the book, since opening it
        // saves a fresh one. After that, whatever was played here before leaving counts.
        val stored = graph.store.progress.value[open.id]?.lastPlayedAt ?: 0L
        val before = if (checked != open.id) playedBefore ?: stored else stored
        checked = open.id
        val others = withContext(Dispatchers.IO) { QuartzLink.read(context, QuartzLink.READER) }
        val (other, match) = QuartzLink.find(open.title, open.author, others) ?: return@LaunchedEffect
        when (LinkAnswers.answer(context, open.id, other.id) ?: if (match == Match.Clear) true else null) {
            null -> offer = ReaderOffer.Same(open, other, before)
            true -> jump(open, other, before)
            false -> Unit
        }
    }

    val lore = LocalLore.current
    MaterialTheme(darkColorScheme(primary = lore.primary, secondary = lore.secondary)) {
    when (val shown = offer) {
        is ReaderOffer.Same -> AlertDialog(
            onDismissRequest = { offer = null },
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("Same book?") },
            text = {
                Text("“${shown.other.title}”${shown.other.author.takeIf { it.isNotBlank() }?.let { " by $it" }.orEmpty()} in Quartz Reader looks like this audiobook. Keep the two in step?")
            },
            confirmButton = {
                TextButton({
                    offer = null
                    LinkAnswers.remember(context, shown.book.id, shown.other.id, true)
                    jump(shown.book, shown.other, shown.playedBefore)
                }) { Text("Same book") }
            },
            dismissButton = {
                TextButton({
                    LinkAnswers.remember(context, shown.book.id, shown.other.id, false)
                    offer = null
                }) { Text("Not the same") }
            },
        )
        is ReaderOffer.Jump -> AlertDialog(
            onDismissRequest = { offer = null },
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("Go to where you're reading?") },
            text = { Text("Quartz Reader is further along" + (shown.chapter?.let { ", in $it." } ?: ".")) },
            confirmButton = {
                TextButton({
                    offer = null
                    graph.player.seekTo(shown.positionMs)
                }) { Text("Go there") }
            },
            dismissButton = { TextButton({ offer = null }) { Text("Stay here") } },
        )
        null -> Unit
    }
    }
}
