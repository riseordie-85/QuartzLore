package com.timcordova.quartzlore.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.min
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.LoreStore
import com.timcordova.quartzlore.data.Settings
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timcordova.quartzlore.graph
import com.timcordova.quartzlore.playback.PlayerConnection
import com.timcordova.quartzlore.playback.SleepMode
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.sin

@Composable
fun PlayerScreen(
    book: Book,
    conn: PlayerConnection,
    store: LoreStore,
    settings: Settings,
    sharedKey: String,
    panel: Panel?,
    onPanel: (Panel?) -> Unit,
) {
    var toast by remember { mutableStateOf<String?>(null) }
    var toastId by remember { mutableIntStateOf(0) }
    LaunchedEffect(toastId) {
        if (toast != null) {
            delay(1_800)
            toast = null
        }
    }
    val addBookmark: () -> Unit = {
        val position = conn.positionOf(book)
        store.addBookmark(book.id, position)
        val chapter = book.chapters.getOrNull(book.chapterIndexAt(position))
        toast = "Bookmarked " + (chapter?.let { "${it.title} at ${Format.clock(position - it.startMs)}" } ?: Format.clock(position))
        toastId++
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val designWidth = maxWidth.value / LocalScale.current
        val wide = designWidth > 1500 && maxWidth > maxHeight * 0.95f
        if (wide) {
            // Unfolded or landscape: cover on the left, everything else on the right.
            Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).fillMaxHeight().padding(40.u), contentAlignment = Alignment.Center) {
                    BoxWithConstraints(contentAlignment = Alignment.Center) {
                        FlipCover(book, conn, settings, sharedKey, Modifier.size(min(maxWidth, maxHeight))) { onPanel(Panel.Share) }
                    }
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    PlayerControls(book, conn, settings, panel, onPanel, addBookmark)
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(58.u))
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    val side = min(770.u, min(maxWidth, maxHeight))
                    FlipCover(book, conn, settings, sharedKey, Modifier.size(side)) { onPanel(Panel.Share) }
                }
                Spacer(Modifier.height(40.u))
                PlayerControls(book, conn, settings, panel, onPanel, addBookmark)
                Spacer(Modifier.height(96.u))
            }
        }

        AnimatedVisibility(
            visible = toast != null,
            enter = slideInVertically(spring(dampingRatio = 0.7f, stiffness = 400f)) { it / 2 } + fadeIn(),
            exit = slideOutVertically(tween(200)) { it / 2 } + fadeOut(tween(200)),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 280.u),
        ) {
            var last by remember { mutableStateOf("") }
            toast?.let { last = it }
            Text(
                last,
                style = lore(30, FontWeight.Bold, Paper),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .padding(horizontal = 60.u)
                    .loreShadow(CircleShape, 12.u)
                    .clip(CircleShape)
                    .background(Ink)
                    .padding(horizontal = 40.u, vertical = 18.u),
            )
        }
    }
}

@Composable
private fun PlayerControls(
    book: Book,
    conn: PlayerConnection,
    settings: Settings,
    panel: Panel?,
    onPanel: (Panel?) -> Unit,
    onBookmark: () -> Unit,
) {
    val lore = LocalLore.current
    val chapterIndex by remember(book) { derivedStateOf { book.chapterIndexAt(conn.positionOf(book)) } }
    val chapter = book.chapters.getOrNull(chapterIndex)

    // The chapter name rolls up when a new chapter starts.
    AnimatedContent(
        targetState = chapter?.title ?: "",
        transitionSpec = {
            (slideInVertically(spring(dampingRatio = 0.8f, stiffness = 350f)) { it } + fadeIn())
                .togetherWith(slideOutVertically(tween(180)) { -it } + fadeOut(tween(180)))
                .using(SizeTransform(clip = true))
        },
        label = "chapter",
    ) { title ->
        Text(
            title,
            style = lore(42),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 60.u),
        )
    }
    Spacer(Modifier.height(26.u))
    TimelineBlock(book, conn, settings)
    Spacer(Modifier.height(58.u))
    TransportRow(conn, lore.secondary, settings.skipSeconds)
    Spacer(Modifier.height(72.u))
    BottomBar(conn, panel, onPanel, onBookmark)
}

@Composable
private fun TimelineBlock(book: Book, conn: PlayerConnection, settings: Settings) {
    val lore = LocalLore.current
    var scrub by remember { mutableStateOf<Float?>(null) }
    val position = conn.positionOf(book)
    val chapter = book.chapters.getOrNull(book.chapterIndexAt(position))
    val start = chapter?.startMs ?: 0
    val end = chapter?.endMs ?: book.durationMs
    val len = (end - start).coerceAtLeast(1)
    val shown = scrub?.let { start + (it * len).toLong() } ?: position
    val speed = if (book.id == conn.loadedBookId) conn.speed else settings.speed

    ScrubBar(
        fraction = (position - start).toFloat() / len,
        onSeek = { f -> conn.seekTo(start + (f * len).toLong()) },
        onScrub = { scrub = it },
        modifier = Modifier.fillMaxWidth().padding(horizontal = 72.u),
        trackHeight = 32.u,
        outline = 5.u,
        thumbSize = 62.u,
        filledColor = lore.primary,
        thumbColor = lore.secondary,
    )
    Spacer(Modifier.height(46.u))
    Row(Modifier.fillMaxWidth().padding(horizontal = 68.u), verticalAlignment = Alignment.CenterVertically) {
        Text(Format.clock(shown - start), style = lore(42), modifier = Modifier.width(220.u))
        Text(
            Format.left(book.durationMs - shown, speed),
            style = lore(42),
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Text("-" + Format.clock(end - shown), style = lore(42), textAlign = TextAlign.End, modifier = Modifier.width(220.u))
    }
}

/** Previous chapter, back, play, forward, next chapter — placed exactly where the mockup has them. */
@Composable
private fun TransportRow(conn: PlayerConnection, accent: androidx.compose.ui.graphics.Color, skip: Int) {
    BoxWithConstraints(Modifier.fillMaxWidth().height(250.u), contentAlignment = Alignment.Center) {
        val fits = (maxWidth.value / LocalScale.current / 960f).coerceAtMost(1f)
        Box(
            Modifier.fillMaxSize().graphicsLayer { scaleX = fits; scaleY = fits },
            contentAlignment = Alignment.Center,
        ) {
            ControlGlyph(LoreGlyph.SkipPrev, 144.u, (-380).u, accent, "Previous chapter") { conn.previousChapter() }
            ControlGlyph(LoreGlyph.Refresh, 156.u, (-232).u, accent, "Back $skip seconds", mirror = true) { conn.skip(-skip) }
            PlayPauseButton(
                playing = conn.isPlaying,
                onClick = { conn.togglePlay() },
                size = 238.u,
                glyphSize = 110.u,
            )
            ControlGlyph(LoreGlyph.Refresh, 156.u, 232.u, accent, "Forward $skip seconds") { conn.skip(skip) }
            ControlGlyph(LoreGlyph.SkipNext, 144.u, 380.u, accent, "Next chapter") { conn.nextChapter() }
        }
    }
}

@Composable
private fun ControlGlyph(
    glyph: LoreGlyph,
    size: Dp,
    x: Dp,
    fill: androidx.compose.ui.graphics.Color,
    label: String,
    mirror: Boolean = false,
    onClick: () -> Unit,
) {
    // Back and forward give a little spin in the direction they jump.
    var spins by remember { mutableIntStateOf(0) }
    val turn by animateFloatAsState(
        spins * 360f,
        spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessLow),
        label = "spin",
    )
    val isArrow = glyph == LoreGlyph.Refresh
    Glyph(
        glyph,
        Modifier
            .offset(x = x)
            .size(size)
            .bounceClick(pressedScale = 0.86f) {
                if (isArrow) spins += 1
                onClick()
            }
            .semantics { contentDescription = label }
            .graphicsLayer { rotationZ = if (isArrow) (if (mirror) -turn else turn) else 0f },
        fill = fill,
        mirror = mirror,
        strokeWidth = if (isArrow) 1.3f else 1.25f,
    )
}

@Composable
private fun BottomBar(conn: PlayerConnection, panel: Panel?, onPanel: (Panel?) -> Unit, onBookmark: () -> Unit) {
    val lore = LocalLore.current
    var marked by remember { mutableIntStateOf(0) }
    var showSolid by remember { mutableStateOf(false) }
    LaunchedEffect(marked) {
        if (marked > 0) {
            showSolid = true
            delay(1_400)
            showSolid = false
        }
    }
    val pop by animateFloatAsState(
        if (showSolid) 1.25f else 1f,
        spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium),
        label = "bookmark pop",
    )
    Row(
        Modifier
            .width(920.u)
            .height(160.u)
            .loreShadow(CircleShape, 14.u)
            .clip(CircleShape)
            .background(lore.primary)
            .border(4.5f.u, Ink, CircleShape)
            // Four items now: keep the outer labels clear of the rounded ends.
            .padding(horizontal = 34.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BarItem(Modifier.weight(1f), selected = panel == Panel.Speed, onClick = { onPanel(if (panel == Panel.Speed) null else Panel.Speed) }) {
            AnimatedContent(
                targetState = Format.speed(conn.speed),
                transitionSpec = { (fadeIn() + slideInVertically { it / 2 }).togetherWith(fadeOut() + slideOutVertically { -it / 2 }) },
                label = "speed",
            ) { Text(it, style = lore(56, FontWeight.Bold)) }
            Text("Speed", style = lore(25))
        }
        BarItem(Modifier.weight(1f), selected = panel == Panel.Sleep, onClick = { onPanel(if (panel == Panel.Sleep) null else Panel.Sleep) }) {
            SleepBarItem()
        }
        BarItem(Modifier.weight(1f), selected = panel == Panel.Chapters, onClick = { onPanel(if (panel == Panel.Chapters) null else Panel.Chapters) }) {
            Glyph(LoreGlyph.Menu, Modifier.size(64.u))
            Text("Chapters", style = lore(25))
        }
        BarItem(Modifier.weight(1f), selected = false, onClick = { marked++; onBookmark() }) {
            Glyph(
                if (showSolid) LoreGlyph.BookmarkSolid else LoreGlyph.Bookmark,
                Modifier.size(60.u).graphicsLayer { scaleX = pop; scaleY = pop },
            )
            Text("Add a Bookmark", style = lore(25), maxLines = 1, softWrap = false)
        }
    }
}

/** Timer icon plus "Sleep Timer", or the time left once it's running (the clock face fills in). */
@Composable
private fun SleepBarItem() {
    val lore = LocalLore.current
    val state by LocalContext.current.graph.sleep.state.collectAsStateWithLifecycle()
    val on = state.mode != SleepMode.Off
    val pulse by animateFloatAsState(
        if (state.fading) 0.88f else 1f,
        spring(dampingRatio = 0.3f, stiffness = Spring.StiffnessLow),
        label = "sleep pulse",
    )
    Glyph(
        LoreGlyph.Timer,
        Modifier.size(62.u).graphicsLayer { scaleX = pulse; scaleY = pulse },
        fill = if (on) lore.secondary else null,
    )
    AnimatedContent(
        targetState = when (state.mode) {
            SleepMode.Off -> "Sleep Timer"
            SleepMode.EndOfChapter -> "End of Ch."
            is SleepMode.Minutes -> Format.clock(state.remainingMs)
        },
        transitionSpec = { fadeIn(tween(150)).togetherWith(fadeOut(tween(100))) },
        contentKey = { it.any { c -> c.isLetter() } },
        label = "sleep label",
    ) { Text(it, style = lore(25), maxLines = 1, softWrap = false) }
}

@Composable
private fun BarItem(modifier: Modifier, selected: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val lift by animateFloatAsState(if (selected) -6f else 0f, spring(dampingRatio = 0.5f), label = "lift")
    Column(
        modifier
            .fillMaxHeight()
            .bounceClick(pressedScale = 0.9f, onClick = onClick)
            .graphicsLayer { translationY = lift * density },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) { content() }
}

// ---- Cover -------------------------------------------------------------------------------------

/** The big cover. Tap it and it turns over to show the book's details. */
@Composable
private fun FlipCover(book: Book, conn: PlayerConnection, settings: Settings, sharedKey: String, modifier: Modifier, onShare: () -> Unit) {
    var flipped by remember(book.id) { mutableStateOf(false) }
    val rotation by animateFloatAsState(
        if (flipped) 180f else 0f,
        spring(dampingRatio = 0.72f, stiffness = 160f),
        label = "flip",
    )
    val shape = RoundedCornerShape(42.u)
    Box(Modifier.sharedCover(sharedKey).then(modifier)) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    rotationY = rotation
                    cameraDistance = 14f * density
                    val dip = sin(rotation * PI / 180.0).toFloat()
                    scaleX = 1f - 0.07f * dip
                    scaleY = 1f - 0.07f * dip
                }
                .loreShadow(shape, 22.u)
                // Tap to turn it over; long-press to share.
                .bounceClick(pressedScale = 0.97f, onLongClick = onShare) { flipped = !flipped }
                .semantics { contentDescription = if (flipped) "Book details. Tap to show the cover." else "Cover. Tap for book details." },
        ) {
            if (rotation <= 90f) {
                CoverImage(book, 1000, Modifier.fillMaxSize(), shape)
            } else {
                Box(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }) {
                    CoverBack(book, conn, settings, shape, onShare)
                }
            }
        }
    }
}

@Composable
private fun CoverBack(book: Book, conn: PlayerConnection, settings: Settings, shape: RoundedCornerShape, onShare: () -> Unit) {
    val lore = LocalLore.current
    val position = conn.positionOf(book)
    val fraction = if (book.durationMs > 0) position.toFloat() / book.durationMs else 0f
    val speed = if (book.id == conn.loadedBookId) conn.speed else settings.speed
    Column(
        Modifier
            .fillMaxSize()
            .clip(shape)
            .background(Ink)
            .padding(horizontal = 50.u, vertical = 46.u),
    ) {
        Text(book.title, style = lore(52, FontWeight.ExtraBold, Paper), maxLines = 2, overflow = TextOverflow.Ellipsis)
        book.seriesLine?.let { OneLine(it, 34, color = lore.primary) }
        Spacer(Modifier.height(22.u))
        DottedDivider(color = Paper.copy(alpha = 0.6f))
        Spacer(Modifier.height(22.u))
        if (book.author.isNotBlank()) Detail("By", book.author)
        if (book.narrator.isNotBlank()) Detail("Narrated By", book.narrator)
        Detail("Length", Format.length(book.durationMs))
        book.year?.let { Detail("Published", it.toString()) }
        Detail("Chapters", book.chapters.size.toString())
        Spacer(Modifier.weight(1f))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("${(fraction * 100).toInt()}%", style = lore(84, FontWeight.ExtraBold, lore.primary))
            Spacer(Modifier.width(20.u))
            Text(Format.left(book.durationMs - position, speed), style = lore(32, FontWeight.Normal, Paper), modifier = Modifier.padding(bottom = 16.u))
            Spacer(Modifier.weight(1f))
            PillButton(
                "Share",
                onShare,
                Modifier.padding(bottom = 10.u).height(76.u),
                fill = lore.secondary,
                textColor = Ink,
                bold = true,
            )
        }
        Spacer(Modifier.height(14.u))
        Box(Modifier.fillMaxWidth().height(22.u).clip(CircleShape).background(Paper.copy(alpha = 0.18f))) {
            Box(Modifier.fillMaxWidth(fraction.coerceIn(0.02f, 1f)).fillMaxHeight().clip(CircleShape).background(lore.primary))
        }
    }
}

@Composable
private fun Detail(label: String, value: String) {
    Row(Modifier.padding(vertical = 4.u)) {
        Text("$label: ", style = lore(32, FontWeight.Bold, Paper))
        Text(value, style = lore(32, FontWeight.Normal, Paper), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
