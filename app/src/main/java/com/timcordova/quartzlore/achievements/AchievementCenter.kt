package com.timcordova.quartzlore.achievements

import android.content.Context
import com.timcordova.quartzlore.data.ListeningLog
import com.timcordova.quartzlore.data.LoreStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/**
 * Watches the listening log and the library, unlocks achievements as their rules are met, and
 * queues the new ones for the unlock banner. Unlocked achievements are kept in a private file.
 */
@OptIn(FlowPreview::class)
class AchievementCenter(
    context: Context,
    private val store: LoreStore,
    private val log: ListeningLog,
    private val scope: CoroutineScope,
) {
    private val file = File(File(context.filesDir, "store").apply { mkdirs() }, "achievements.json")
    private val lock = Mutex()

    private val _unlocked = MutableStateFlow<Map<String, Long>>(emptyMap())
    /** Achievement ID to the time it was unlocked. */
    val unlocked: StateFlow<Map<String, Long>> = _unlocked

    private val _pending = MutableStateFlow<List<Achievement>>(emptyList())
    /** Newly unlocked achievements waiting for their banner, oldest first. */
    val pending: StateFlow<List<Achievement>> = _pending

    init {
        runCatching {
            if (file.exists()) {
                val o = JSONObject(file.readText())
                _unlocked.value = o.keys().asSequence().associateWith { o.getLong(it) }
            }
        }
        scope.launch {
            log.loaded.first { it }
            store.libraryLoaded.first { it }
            merge(log.changes, store.books.map { }, store.progress.map { })
                .debounce(1_500)
                .collect { check() }
        }
    }

    /** Works everything out again and unlocks whatever is newly earned. */
    suspend fun check() = lock.withLock {
        val fresh = withContext(Dispatchers.Default) {
            val (sessions, events) = log.snapshot()
            val done = _unlocked.value.toMutableMap()
            val found = ArrayList<Achievement>()
            // Twice, so "unlock 10 achievements" can see the ones unlocked a moment ago.
            repeat(2) {
                val stats = Stats(sessions, events, store.books.value, store.progress.value, done.size)
                for (a in Achievements.all) {
                    if (a.id in done) continue
                    if (runCatching { a.unlocked(stats) }.getOrDefault(false)) {
                        done[a.id] = System.currentTimeMillis()
                        found += a
                    }
                }
            }
            found
        }
        if (fresh.isEmpty()) return@withLock
        _unlocked.update { old -> old + fresh.associate { it.id to System.currentTimeMillis() } }
        _pending.update { it + fresh }
        save()
    }

    /** Progress toward each counted achievement, for the Achievements tab. */
    suspend fun progress(): Map<String, Int> = withContext(Dispatchers.Default) {
        val (sessions, events) = log.snapshot()
        val stats = Stats(sessions, events, store.books.value, store.progress.value, _unlocked.value.size)
        Achievements.all.mapNotNull { a -> a.progress?.let { p -> a.id to runCatching { p(stats) }.getOrDefault(0) } }.toMap()
    }

    fun dismiss(a: Achievement) {
        _pending.update { list -> list.filterNot { it.id == a.id } }
    }

    private fun save() {
        val json = JSONObject().apply { _unlocked.value.forEach { (id, at) -> put(id, at) } }.toString()
        scope.launch(Dispatchers.IO) {
            val tmp = File(file.parentFile, "achievements.json.tmp")
            tmp.writeText(json)
            tmp.renameTo(file)
        }
    }
}
