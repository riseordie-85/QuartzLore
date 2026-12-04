package com.timcordova.quartzlore

import android.app.Application
import android.content.Context
import com.timcordova.quartzlore.data.LoreStore
import com.timcordova.quartzlore.library.CoverCache
import com.timcordova.quartzlore.library.LibraryScanner
import com.timcordova.quartzlore.playback.PlayerConnection
import com.timcordova.quartzlore.playback.SleepTimer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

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
}

val Context.graph: AppGraph get() = (applicationContext as LoreApp).graph
