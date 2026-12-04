package com.timcordova.quartzlore.playback

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.media3.common.Player
import com.timcordova.quartzlore.data.LoreStore
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.sqrt

sealed interface SleepMode {
    data object Off : SleepMode
    data class Minutes(val total: Int) : SleepMode
    data object EndOfChapter : SleepMode
}

data class SleepState(
    val mode: SleepMode = SleepMode.Off,
    /** Real time left before playback pauses (speed already counted in). */
    val remainingMs: Long = 0,
    val fading: Boolean = false,
)

/** What happened, for the achievements to count later (Sleep Timer Roulette, One More Chapter). */
sealed interface SleepEvent {
    data object Started : SleepEvent
    data object Extended : SleepEvent
    data object Expired : SleepEvent
    data object Cancelled : SleepEvent
}

/**
 * Pauses the book after a set time or at the end of the chapter. The time only runs down while
 * the book is playing. The last stretch fades the volume out, and shaking the phone during the
 * fade (or just after it stops) adds five minutes, so you never have to look at the screen in bed.
 */
class SleepTimer(private val context: Context, private val store: LoreStore) : SensorEventListener {
    private val _state = MutableStateFlow(SleepState())
    val state: StateFlow<SleepState> = _state
    private val _events = MutableSharedFlow<SleepEvent>(extraBufferCapacity = 16)
    val events: SharedFlow<SleepEvent> = _events

    private val handler = Handler(Looper.getMainLooper())
    private var player: Player? = null
    private var mode: SleepMode = SleepMode.Off
    private var remaining = 0L
    private var lastTick = 0L
    private var chapterIndex = -1
    private var lastPosition = -1L
    private var lowered = false
    private var expiredAt = 0L
    private var listening = false
    private var lastShake = 0L

    private val tick = object : Runnable {
        override fun run() {
            step()
            if (mode != SleepMode.Off) handler.postDelayed(this, 250)
        }
    }

    /** The playback service hands over its player while it runs. */
    fun attach(p: Player) {
        player = p
        if (mode != SleepMode.Off) restart()
    }

    fun detach(p: Player) {
        if (player !== p) return
        restoreVolume()
        player = null
    }

    fun startMinutes(minutes: Int) {
        remaining = minutes * 60_000L
        mode = SleepMode.Minutes(minutes)
        store.updateSettings { it.copy(sleepMinutes = minutes) }
        begin()
    }

    fun startEndOfChapter() {
        chapterIndex = -1
        lastPosition = -1
        mode = SleepMode.EndOfChapter
        begin()
    }

    /** Adds time. After the timer has just stopped the book, this also starts it again. */
    fun extend(minutes: Int = 5) {
        val add = minutes * 60_000L
        when (mode) {
            is SleepMode.Minutes -> remaining += add
            SleepMode.EndOfChapter -> {
                remaining = _state.value.remainingMs + add
                mode = SleepMode.Minutes(minutes)
            }
            SleepMode.Off -> {
                remaining = add
                mode = SleepMode.Minutes(minutes)
                player?.play()
            }
        }
        restoreVolume()
        _events.tryEmit(SleepEvent.Extended)
        restart()
    }

    fun cancel() {
        if (mode == SleepMode.Off) return
        mode = SleepMode.Off
        restoreVolume()
        stopListening()
        handler.removeCallbacks(tick)
        _state.value = SleepState()
        _events.tryEmit(SleepEvent.Cancelled)
    }

    private fun begin() {
        restoreVolume()
        _events.tryEmit(SleepEvent.Started)
        restart()
    }

    private fun restart() {
        lastTick = 0
        handler.removeCallbacks(tick)
        handler.post(tick)
    }

    private fun step() {
        val p = player
        val now = SystemClock.elapsedRealtime()
        val dt = if (lastTick == 0L) 0L else now - lastTick
        lastTick = now
        val playing = p?.isPlaying == true

        val left = when (mode) {
            SleepMode.Off -> return
            is SleepMode.Minutes -> {
                if (playing) remaining -= dt
                remaining
            }
            SleepMode.EndOfChapter -> chapterLeft(p) ?: Long.MAX_VALUE
        }

        val fadeLength = if (mode == SleepMode.EndOfChapter) END_OF_CHAPTER_FADE else FADE
        val fading = playing && left in 0..fadeLength
        if (fading) {
            val f = (left.toFloat() / fadeLength).coerceIn(0f, 1f)
            p?.volume = f * f
            lowered = true
        } else if (lowered) {
            restoreVolume()
        }
        updateListening(fading)

        if (left <= 0) {
            expire()
            return
        }
        _state.value = SleepState(mode, if (left == Long.MAX_VALUE) 0 else left, fading)
    }

    /** Real time to the end of the chapter, or 0 once the book has played into the next one. */
    private fun chapterLeft(p: Player?): Long? {
        if (p == null) return null
        val (bookId, _) = MediaIds.parse(p.currentMediaItem?.mediaId) ?: return null
        val book = store.book(bookId) ?: return null
        val track = book.tracks.getOrNull(p.currentMediaItemIndex) ?: return null
        val position = track.startMs + p.currentPosition
        val index = book.chapterIndexAt(position)
        val speed = p.playbackParameters.speed.coerceAtLeast(0.1f)
        if (chapterIndex == -1) chapterIndex = index
        if (index != chapterIndex) {
            // Played straight into the next chapter: time to stop. A jump means "this chapter" changed.
            val natural = index == chapterIndex + 1 && lastPosition >= 0 && position - lastPosition in 0..4_000
            if (natural) return 0
            chapterIndex = index
        }
        lastPosition = position
        val chapter = book.chapters.getOrNull(index) ?: return null
        return ((chapter.endMs - position) / speed).toLong().coerceAtLeast(0)
    }

    private fun expire() {
        player?.pause()
        restoreVolume()
        mode = SleepMode.Off
        handler.removeCallbacks(tick)
        _state.value = SleepState()
        expiredAt = SystemClock.elapsedRealtime()
        _events.tryEmit(SleepEvent.Expired)
        // Keep listening for a shake a little longer, in case they weren't quite asleep.
        updateListening(true)
        handler.postDelayed({ if (mode == SleepMode.Off) stopListening() }, AFTER_EXPIRY_SHAKE)
    }

    private fun restoreVolume() {
        if (lowered) player?.volume = 1f
        lowered = false
    }

    // ---- Shake to extend -----------------------------------------------------------------------

    private fun updateListening(want: Boolean) {
        if (want && !listening) {
            val sensors = context.getSystemService(SensorManager::class.java) ?: return
            val accel = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
            sensors.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
            listening = true
        } else if (!want && listening && mode != SleepMode.Off) {
            stopListening()
        }
    }

    private fun stopListening() {
        if (!listening) return
        context.getSystemService(SensorManager::class.java)?.unregisterListener(this)
        listening = false
    }

    override fun onSensorChanged(event: SensorEvent) {
        val (x, y, z) = Triple(event.values[0], event.values[1], event.values[2])
        val g = sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
        if (g < SHAKE_FORCE) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastShake < 1_500) return
        lastShake = now
        val recentlyStopped = mode == SleepMode.Off && now - expiredAt < AFTER_EXPIRY_SHAKE
        if (mode == SleepMode.Off && !recentlyStopped) return
        buzz()
        extend(5)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun buzz() {
        runCatching {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
                ?.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_DOUBLE_CLICK))
        }
    }

    companion object {
        private const val FADE = 30_000L
        private const val END_OF_CHAPTER_FADE = 12_000L
        private const val AFTER_EXPIRY_SHAKE = 20_000L
        private const val SHAKE_FORCE = 2.3f
    }
}
