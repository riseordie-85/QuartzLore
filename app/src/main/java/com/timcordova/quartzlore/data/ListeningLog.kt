package com.timcordova.quartzlore.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File

/** A stretch of continuous listening: wall-clock time, where in the book, and at what speed. */
data class Session(
    val book: String,
    val start: Long,
    val end: Long,
    val from: Long,
    val to: Long,
    val speed: Float,
) {
    val realMs get() = (end - start).coerceAtLeast(0)
}

/** Something that happened while listening. [value] depends on the kind (jump size, speed x100, …). */
data class LogEvent(
    val kind: String,
    val book: String?,
    val at: Long,
    val position: Long,
    val value: Long,
)

object Kinds {
    const val REWIND = "rewind"
    const val SKIP = "skip"
    const val PAUSE = "pause"
    const val SPEED = "speed"
    const val FINISH = "finish"
    /** A book marked finished by hand from the library; achievements don't count these. */
    const val MARK_FINISHED = "markFinished"
    const val BOOKMARK = "bookmark"
    const val SLEEP_START = "sleepStart"
    const val SLEEP_EXTEND = "sleepExtend"
    const val SLEEP_STOP = "sleepStop"
    const val SLEEP_CANCEL = "sleepCancel"
    const val SHARE = "share"
}

/**
 * Lore's listening history, one line per entry in a private file. It is what the achievements
 * (and later the stats) are worked out from, and it never leaves the phone.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ListeningLog(context: Context, private val scope: CoroutineScope) {
    private val file = File(File(context.filesDir, "store").apply { mkdirs() }, "log.jsonl")
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val sessions = ArrayList<Session>()
    private val events = ArrayList<LogEvent>()
    private val lock = Any()

    private val _loaded = MutableStateFlow(false)
    val loaded: StateFlow<Boolean> = _loaded
    private val _changes = MutableSharedFlow<Unit>(extraBufferCapacity = 64)
    /** Fires after every new entry. */
    val changes: SharedFlow<Unit> = _changes

    init {
        scope.launch(writer) {
            if (file.exists()) {
                file.forEachLine { line ->
                    runCatching {
                        val o = JSONObject(line)
                        synchronized(lock) {
                            if (o.optString("t") == "s") {
                                sessions += Session(
                                    o.getString("b"), o.getLong("s"), o.getLong("e"),
                                    o.getLong("f"), o.getLong("o"), o.getDouble("sp").toFloat(),
                                )
                            } else {
                                events += LogEvent(
                                    o.getString("k"), if (o.isNull("b")) null else o.optString("b"),
                                    o.getLong("at"), o.optLong("p"), o.optLong("v"),
                                )
                            }
                        }
                    }
                }
            }
            _loaded.value = true
            _changes.tryEmit(Unit)
        }
    }

    fun addSession(s: Session) {
        if (s.realMs < 1_000) return
        synchronized(lock) { sessions += s }
        append(
            JSONObject().put("t", "s").put("b", s.book).put("s", s.start).put("e", s.end)
                .put("f", s.from).put("o", s.to).put("sp", s.speed.toDouble())
        )
    }

    fun event(kind: String, book: String?, position: Long = 0, value: Long = 0, at: Long = System.currentTimeMillis()) {
        val e = LogEvent(kind, book, at, position, value)
        synchronized(lock) { events += e }
        append(
            JSONObject().put("t", "e").put("k", kind).put("b", book ?: JSONObject.NULL)
                .put("at", at).put("p", position).put("v", value)
        )
    }

    fun snapshot(): Pair<List<Session>, List<LogEvent>> = synchronized(lock) { sessions.toList() to events.toList() }

    private fun append(o: JSONObject) {
        val line = o.toString() + "\n"
        scope.launch(writer) { file.appendText(line) }
        _changes.tryEmit(Unit)
    }
}
