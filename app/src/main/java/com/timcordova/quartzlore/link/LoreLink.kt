package com.timcordova.quartzlore.link

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Progress
import com.timcordova.quartzlore.graph

/** Answers to "is this the same book?", kept on this phone only. */
object LinkAnswers {
    private fun prefs(context: Context) = context.getSharedPreferences("quartz_link", Context.MODE_PRIVATE)

    /** True when linked, false when it was turned down, null when never asked. */
    fun answer(context: Context, localId: String, otherId: String): Boolean? =
        prefs(context).getString("$localId|$otherId", null)?.let { it == "yes" }

    fun remember(context: Context, localId: String, otherId: String, same: Boolean) {
        prefs(context).edit().putString("$localId|$otherId", if (same) "yes" else "no").apply()
    }
}

/** A book as Quartz Reader sees it: its chapters in milliseconds, or its files when it has no chapters. */
fun Book.link(progress: Progress?) = LinkedBook(
    id = id,
    title = title,
    author = author,
    chapters = chapters.map { LinkChapter(it.title, it.startMs.toDouble()) }
        .ifEmpty { tracks.map { LinkChapter(it.name, it.startMs.toDouble()) } },
    length = durationMs.toDouble(),
    place = (progress?.positionMs ?: 0L).toDouble(),
    placedAt = progress?.lastPlayedAt ?: 0L,
    finished = progress?.finished == true,
    primary = primary,
    secondary = secondary,
)

/** This app's audiobooks as Quartz Reader sees them. Only apps signed with the same key can ask. */
class LoreLinkProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val store = requireNotNull(context).graph.store
        val progress = store.progress.value
        return QuartzLink.cursor(store.books.value.map { it.link(progress[it.id]) })
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}
