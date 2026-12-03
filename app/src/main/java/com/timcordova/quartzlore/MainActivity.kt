package com.timcordova.quartzlore

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.timcordova.quartzlore.ui.LoreRoot
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        setContent { LoreRoot() }
    }

    override fun onStart() {
        super.onStart()
        graph.player.connect()
        // Quick when nothing changed: unchanged books are reused without opening their files.
        lifecycleScope.launch { graph.scanner.scan() }
    }

    override fun onStop() {
        graph.player.disconnect()
        super.onStop()
    }
}
