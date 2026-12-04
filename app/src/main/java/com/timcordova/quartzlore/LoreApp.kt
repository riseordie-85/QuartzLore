package com.timcordova.quartzlore

import android.app.Application
import android.content.Context
import com.timcordova.quartzlore.achievements.AchievementCenter
import com.timcordova.quartzlore.data.Kinds
import com.timcordova.quartzlore.data.ListeningLog
import com.timcordova.quartzlore.data.LoreStore
import com.timcordova.quartzlore.library.CoverCache
import com.timcordova.quartzlore.library.LibraryScanner
import com.timcordova.quartzlore.playback.PlayerConnection
import com.timcordova.quartzlore.playback.SleepEvent
import com.timcordova.quartzlore.playback.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class LoreApp : Application() {
    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
    }
}

/** The app's single set of long-lived pieces, shared by the screens and the playback service. */
class AppGraph(app: Application) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val store = LoreStore(app, scope)
    val covers = CoverCache(app)
    val scanner = LibraryScanner(app, store, covers)
    val player = PlayerConnection(app, store)
    val sleep = SleepTimer(app, store)
    val log = ListeningLog(app, scope)
    val achievements = AchievementCenter(app, store, log, scope)

    init {
        // Sleep timer moments go in the listening log for the sleep timer achievements.
        scope.launch {
            sleep.events.collect { e ->
                val kind = when (e) {
                    SleepEvent.Started -> Kinds.SLEEP_START
                    SleepEvent.Extended -> Kinds.SLEEP_EXTEND
                    SleepEvent.Expired -> Kinds.SLEEP_STOP
                    SleepEvent.Cancelled -> Kinds.SLEEP_CANCEL
                }
                log.event(kind, store.settings.value.currentBookId)
            }
        }
    }
}

val Context.graph: AppGraph get() = (applicationContext as LoreApp).graph
