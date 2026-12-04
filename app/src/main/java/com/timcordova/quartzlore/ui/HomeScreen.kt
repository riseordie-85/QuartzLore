@file:OptIn(ExperimentalFoundationApi::class)

package com.timcordova.quartzlore.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Kinds
import com.timcordova.quartzlore.graph
import com.timcordova.quartzlore.data.LibraryLayout
import com.timcordova.quartzlore.data.LoreStore
import com.timcordova.quartzlore.data.Progress
import com.timcordova.quartzlore.data.Settings
import com.timcordova.quartzlore.data.SortOrder
import com.timcordova.quartzlore.library.ScanState
import com.timcordova.quartzlore.playback.PlayerConnection
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun HomeScreen(
    books: List<Book>,
    progress: Map<String, Progress>,
    settings: Settings,
    upNext: List<String>,
    scan: ScanState,
    conn: PlayerConnection,
    store: LoreStore,
    onOpenPlayer: (Book, String) -> Unit,
    onPickFolder: () -> Unit,
) {
    val current = books.firstOrNull { it.id == settings.currentBookId }
    val lastBook = remember(books, progress, current) {
        books.filter { (progress[it.id]?.lastPlayedAt ?: 0) > 0 }.maxByOrNull { progress[it.id]!!.lastPlayedAt } ?: current
    }
    val showNowPlaying = current != null && !settings.nowPlayingHidden &&
        progress[current.id]?.finished != true &&
        (progress[current.id]?.started == true || conn.loadedBookId == current.id)

    var menuBook by remember { mutableStateOf<Book?>(null) }

    // The Last Listened card folds away as the library scrolls up, and comes back at the top.
    val collapsed = remember { mutableFloatStateOf(0f) }
    val cardSpace = remember { IntArray(1) }
    val connection = remember {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y >= 0) return Offset.Zero
                val old = collapsed.floatValue
                val new = (old - available.y).coerceAtMost(cardSpace[0].toFloat())
                collapsed.floatValue = new
                return Offset(0f, -(new - old))
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y <= 0) return Offset.Zero
                val old = collapsed.floatValue
                val new = (old - available.y).coerceAtLeast(0f)
                collapsed.floatValue = new
                return Offset(0f, old - new)
            }
        }
    }

    val pager = rememberPagerState(pageCount = { 2 })
    val scope = rememberCoroutineScope()
    val nowPlayingSpace = if (showNowPlaying) 292 + 21 else 0

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().nestedScroll(connection)) {
            Box(
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(constraints)
                    cardSpace[0] = placeable.height
                    val hidden = collapsed.floatValue.roundToInt().coerceIn(0, placeable.height)
                    val visible = placeable.height - hidden
                    layout(placeable.width, visible) {
                        placeable.placeRelativeWithLayer(0, -hidden) {
                            val f = if (placeable.height == 0) 1f else visible / placeable.height.toFloat()
                            alpha = (f * 1.4f - 0.4f).coerceIn(0f, 1f)
                            scaleX = 0.94f + 0.06f * f
                            scaleY = 0.94f + 0.06f * f
                            transformOrigin = TransformOrigin(0.5f, 1f)
                        }
                    }
                },
            ) {
                Column {
                    Spacer(Modifier.height(28.u))
                    if (lastBook != null) {
                        LastListenedCard(lastBook, settings, conn, progress[lastBook.id]) {
                            onOpenPlayer(lastBook, "last")
                        }
                    } else {
                        WelcomeCard(settings, scan, books.isNotEmpty(), onPickFolder)
                    }
                    Spacer(Modifier.height(26.u))
                }
            }

            TabPair(
                left = "Library",
                right = "Up Next",
                selected = pager.currentPage,
                position = pager.currentPage + pager.currentPageOffsetFraction,
                onSelect = { scope.launch { pager.animateScrollToPage(it, animationSpec = spring(dampingRatio = 0.85f, stiffness = 300f)) } },
            )

            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxWidth().weight(1f),
                beyondViewportPageCount = 1,
            ) { page ->
                val fadeModifier = Modifier.bottomFade(nowPlayingSpace)
                if (page == 0) {
                    LibraryPage(
                        books, progress, settings, store, nowPlayingSpace, fadeModifier,
                        onOpen = { onOpenPlayer(it, "grid") },
                        onMenu = { menuBook = it },
                    )
                } else {
                    UpNextPage(
                        books, progress, upNext, current, nowPlayingSpace, fadeModifier,
                        onOpen = { onOpenPlayer(it, "list") },
                        onMenu = { menuBook = it },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showNowPlaying,
            enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 300f)) { it } + fadeIn(),
            exit = slideOutVertically(tween(250)) { it } + fadeOut(tween(250)),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 21.u),
        ) {
            current?.let { book ->
                NowPlayingBar(
                    book = book,
                    conn = conn,
                    settings = settings,
                    onOpen = { onOpenPlayer(book, "np") },
                    onDismiss = {
                        conn.pause()
                        store.updateSettings { it.copy(nowPlayingHidden = true) }
                    },
                )
            }
        }

        BookMenu(menuBook, upNext, progress, store, conn, onDismiss = { menuBook = null }, onPlay = { b ->
            menuBook = null
            conn.open(b, play = true)
            onOpenPlayer(b, "grid")
        })
    }
}

/** Fades the library out just above the Now Playing bar, so covers slide under it softly. */
@Composable
private fun Modifier.bottomFade(bottomSpace: Int): Modifier {
    val end = bottomSpace.u
    val length = 120.u
    return this
        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val endY = size.height - end.toPx() + 30f
            val startY = endY - length.toPx()
            drawRect(
                Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = startY, endY = endY),
                blendMode = BlendMode.DstIn,
            )
        }
}

// ---- Cards ------------------------------------------------------------------------------------

@Composable
private fun LastListenedCard(book: Book, settings: Settings, conn: PlayerConnection, saved: Progress?, onClick: () -> Unit) {
    val lore = LocalLore.current
    Column(
        Modifier
            .fillMaxWidth()
            .loreShadow(RoundedCornerShape(30.u), 12.u)
            .clip(RoundedCornerShape(30.u))
            .background(lore.primary)
            .bounceClick(pressedScale = 0.98f, onClick = onClick)
            .padding(start = 26.u, top = 18.u, end = 30.u, bottom = 26.u),
    ) {
        Text("Last Listened to:", style = lore(42), modifier = Modifier.padding(start = 12.u))
        Spacer(Modifier.height(16.u))
        Row {
            CoverImage(
                book,
                512,
                Modifier
                    .sharedCover("last-${book.id}")
                    .size(315.u)
                    .loreShadow(RoundedCornerShape(36.u), 12.u),
                RoundedCornerShape(36.u),
            )
            Spacer(Modifier.width(40.u))
            Column(Modifier.weight(1f)) {
                OneLine(book.title, 44)
                book.seriesLine?.let { OneLine(it, 32) }
                if (book.author.isNotBlank()) OneLine("By: ${book.author}", 31, FontWeight.Normal)
                if (book.narrator.isNotBlank()) OneLine("Narrated By: ${book.narrator}", 31, FontWeight.Normal)
                OneLine("Length: ${Format.length(book.durationMs)}", 31, FontWeight.Normal)
                Spacer(Modifier.height(14.u))
                ProgressLines(book, settings, conn, saved)
            }
        }
    }
}

/** Kept apart so only these lines redraw as the position ticks. */
@Composable
private fun ProgressLines(book: Book, settings: Settings, conn: PlayerConnection, saved: Progress?) {
    val position = conn.positionOf(book)
    val chapter = book.chapters.getOrNull(book.chapterIndexAt(position))
    val speed = if (book.id == conn.loadedBookId) conn.speed else settings.speed
    OneLine("Progress:", 25)
    if (saved?.finished == true) {
        OneLine("Finished", 25, FontWeight.Normal)
        return
    }
    chapter?.let { OneLine(it.title, 25, FontWeight.Normal) }
    Row {
        if (chapter != null) {
            OneLine("${Format.clock(position - chapter.startMs)} / -${Format.clock(chapter.endMs - position)}", 25, FontWeight.Normal)
        }
        Spacer(Modifier.weight(1f))
        OneLine(Format.left(book.durationMs - position, speed), 25, FontWeight.Normal)
    }
}

@Composable
private fun WelcomeCard(settings: Settings, scan: ScanState, hasBooks: Boolean, onPickFolder: () -> Unit) {
    val lore = LocalLore.current
    Column(
        Modifier
            .fillMaxWidth()
            .loreShadow(RoundedCornerShape(30.u), 12.u)
            .clip(RoundedCornerShape(30.u))
            .background(lore.primary)
            .padding(horizontal = 38.u, vertical = 34.u),
    ) {
        Text("Welcome to Quartz Lore", style = lore(50))
        Spacer(Modifier.height(14.u))
        val message = when {
            settings.folderUri == null -> "Choose the folder that holds your audiobooks. Each folder of audio files becomes a book, and nothing ever leaves your phone."
            scan.running -> "Looking for books… ${scan.found} found so far."
            hasBooks -> "Pick a book below to start listening."
            else -> "No audiobooks found in ${settings.folderLabel ?: "that folder"} yet. Try another folder."
        }
        Text(message, style = lore(32, FontWeight.Normal))
        if (settings.folderUri == null || (!hasBooks && !scan.running)) {
            Spacer(Modifier.height(26.u))
            PillButton("Choose Folder", onPickFolder, Modifier.height(80.u), bold = true)
        }
    }
}

// ---- Library ----------------------------------------------------------------------------------

private fun sortLabel(s: SortOrder) = when (s) {
    SortOrder.OldNew -> "Old/New"
    SortOrder.NewOld -> "New/Old"
    SortOrder.ShortLong -> "Short/Long"
    SortOrder.LongShort -> "Long/Short"
    SortOrder.AuthorAZ -> "Author A/Z"
    SortOrder.AuthorZA -> "Author Z/A"
    SortOrder.TitleAZ -> "Title A/Z"
    SortOrder.TitleZA -> "Title Z/A"
    SortOrder.NotListened -> "Not Listened"
    SortOrder.Listened -> "Listened"
}

/** "The Way of Kings" files under W: a leading The, A or An doesn't count when sorting by title. */
private fun titleKey(title: String): String =
    title.lowercase().trim().replace(Regex("^(the|a|an)\\s+"), "")

private fun arrange(books: List<Book>, progress: Map<String, Progress>, sort: SortOrder): List<Book> {
    val byPublished = compareBy<Book>({ it.year ?: Int.MAX_VALUE }, { (it.series ?: it.title).lowercase() }, { it.seriesIndex ?: 0f }, { it.title.lowercase() })
    // Books with no author go last either way; a series stays in order under its author.
    val byAuthor = compareBy<Book>({ it.author.isBlank() }, { it.author.lowercase() }, { (it.series ?: it.title).lowercase() }, { it.seriesIndex ?: 0f })
    val byAuthorDesc = compareBy<Book> { it.author.isBlank() }.thenByDescending { it.author.lowercase() }
        .thenBy { (it.series ?: it.title).lowercase() }.thenBy { it.seriesIndex ?: 0f }
    val byTitle = compareBy<Book>({ titleKey(it.title) }, { it.author.lowercase() })
    fun listened(b: Book) = progress[b.id]?.let { it.started || it.finished } == true
    return when (sort) {
        SortOrder.OldNew -> books.sortedWith(byPublished)
        SortOrder.NewOld -> books.sortedWith(compareBy<Book> { it.year == null }.thenByDescending { it.year ?: 0 }.thenBy { (it.series ?: it.title).lowercase() }.thenBy { it.seriesIndex ?: 0f })
        SortOrder.ShortLong -> books.sortedBy { it.durationMs }
        SortOrder.LongShort -> books.sortedByDescending { it.durationMs }
        SortOrder.AuthorAZ -> books.sortedWith(byAuthor)
        SortOrder.AuthorZA -> books.sortedWith(byAuthorDesc)
        SortOrder.TitleAZ -> books.sortedWith(byTitle)
        SortOrder.TitleZA -> books.sortedWith(byTitle.reversed())
        SortOrder.NotListened -> books.filterNot(::listened).sortedWith(byPublished)
        SortOrder.Listened -> books.filter(::listened).sortedWith(byPublished)
    }
}

@Composable
private fun LibraryPage(
    books: List<Book>,
    progress: Map<String, Progress>,
    settings: Settings,
    store: LoreStore,
    bottomSpace: Int,
    fade: Modifier,
    onOpen: (Book) -> Unit,
    onMenu: (Book) -> Unit,
) {
    val shown = remember(books, progress, settings.sort) { arrange(books, progress, settings.sort) }
    var sortOpen by remember { mutableStateOf(false) }
    BackHandler(enabled = sortOpen) { sortOpen = false }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(top = 16.u, bottom = 18.u, end = 18.u), horizontalArrangement = Arrangement.End) {
            Text(
                "Sort: ${sortLabel(settings.sort)}",
                style = lore(32),
                modifier = Modifier.bounceClick { sortOpen = !sortOpen },
            )
        }
        if (shown.isEmpty()) {
            EmptyNote(
                if (books.isEmpty()) "Your library is empty." else "No books match this sort.",
                Modifier.padding(top = 60.u),
            )
            return@Column
        }
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
            // On a wide screen (an unfolded Fold, a tablet) the grid gains columns at the same cover size.
            val designWidth = maxWidth.value / LocalScale.current
            val widen = (designWidth / 1000f).coerceAtLeast(1f)
            val padding = PaddingValues(start = 4.u, end = 4.u, top = 4.u, bottom = (bottomSpace + 40).u)
            when (settings.layout) {
                LibraryLayout.List -> LazyColumn(fade.fillMaxSize(), contentPadding = padding) {
                    itemsIndexed(shown, key = { _, b -> b.id }) { i, book ->
                        Column(Modifier.animateItem()) {
                            BookRow(book, progress[book.id], null, onOpen, onMenu)
                            if (i < shown.lastIndex) DottedDivider(Modifier.padding(horizontal = 20.u))
                        }
                    }
                }
                else -> {
                    val base = if (settings.layout == LibraryLayout.Grid3) 3 else 2
                    val gap = if (base == 3) 28 else 35
                    LazyVerticalGrid(
                        columns = GridCells.Fixed((base * widen).roundToInt().coerceAtLeast(base)),
                        modifier = fade.fillMaxSize(),
                        contentPadding = padding,
                        horizontalArrangement = Arrangement.spacedBy(gap.u),
                        verticalArrangement = Arrangement.spacedBy(gap.u),
                    ) {
                        items(shown, key = { it.id }) { book ->
                            BookTile(book, progress[book.id], base, Modifier.animateItem(), onOpen, onMenu)
                        }
                    }
                }
            }
        }
    }

    // Sort menu, dropping from the Sort label.
    if (sortOpen) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { sortOpen = false },
        )
    }
    AnimatedVisibility(
        visible = sortOpen,
        enter = fadeIn(tween(150)) + scaleIn(spring(dampingRatio = 0.75f, stiffness = 500f), initialScale = 0.6f, transformOrigin = TransformOrigin(1f, 0f)),
        exit = fadeOut(tween(120)) + scaleOut(tween(150), targetScale = 0.8f, transformOrigin = TransformOrigin(1f, 0f)),
        modifier = Modifier.align(Alignment.TopEnd).padding(top = 76.u),
    ) {
        SortMenu(settings, store) { sortOpen = false }
    }
    }
}

@Composable
private fun BookTile(book: Book, progress: Progress?, columns: Int, modifier: Modifier, onOpen: (Book) -> Unit, onMenu: (Book) -> Unit) {
    val lore = LocalLore.current
    val radius = if (columns == 3) 30 else 38
    Box(
        modifier
            .aspectRatio(1f)
            .bounceClick(pressedScale = 0.95f, onLongClick = { onMenu(book) }) { onOpen(book) },
    ) {
        CoverImage(
            book,
            if (columns == 3) 360 else 520,
            Modifier
                .sharedCover("grid-${book.id}")
                .fillMaxSize()
                .loreShadow(RoundedCornerShape(radius.u), 12.u),
            RoundedCornerShape(radius.u),
        )
        when {
            progress?.finished == true -> Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(18.u)
                    .size(64.u)
                    .clip(CircleShape)
                    .background(Ink)
                    .border(3.u, lore.primary, CircleShape)
                    .padding(10.u),
            ) { Glyph(LoreGlyph.Check, Modifier.fillMaxSize(), color = lore.primary, strokeWidth = 3f) }

            progress?.started == true && book.durationMs > 0 -> {
                val f = ((progress?.positionMs ?: 0).toFloat() / book.durationMs).coerceIn(0.03f, 1f)
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 24.u, vertical = 22.u)
                        .fillMaxWidth()
                        .height(18.u)
                        .clip(CircleShape)
                        .background(Ink)
                        .padding(4.u),
                ) {
                    Box(Modifier.fillMaxWidth(f).fillMaxHeight().clip(CircleShape).background(lore.primary))
                }
            }
        }
    }
}

/** One book as a row: the List layout and Up Next. */
@Composable
private fun BookRow(book: Book, progress: Progress?, note: String?, onOpen: (Book) -> Unit, onMenu: (Book) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.97f, onLongClick = { onMenu(book) }) { onOpen(book) }
            .padding(horizontal = 14.u, vertical = 22.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverImage(
            book, 240,
            Modifier.sharedCover("list-${book.id}").size(180.u).loreShadow(RoundedCornerShape(24.u), 8.u),
            RoundedCornerShape(24.u),
        )
        Spacer(Modifier.width(32.u))
        Column(Modifier.weight(1f)) {
            note?.let { OneLine(it.uppercase(), 22, FontWeight.ExtraBold) }
            OneLine(book.title, 40)
            if (book.author.isNotBlank()) OneLine(book.author, 30, FontWeight.Normal)
            if (book.narrator.isNotBlank()) OneLine("Narrated by ${book.narrator}", 30, FontWeight.Normal)
            val done = progress?.finished == true
            OneLine(Format.length(book.durationMs) + if (done) "  ·  Finished" else "", 30, FontWeight.Normal)
        }
    }
}

@Composable
private fun EmptyNote(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = lore(36, FontWeight.Normal),
        textAlign = TextAlign.Center,
        modifier = modifier.fillMaxWidth().padding(horizontal = 60.u),
    )
}

// ---- Up Next ----------------------------------------------------------------------------------

@Composable
private fun UpNextPage(
    books: List<Book>,
    progress: Map<String, Progress>,
    upNext: List<String>,
    current: Book?,
    bottomSpace: Int,
    fade: Modifier,
    onOpen: (Book) -> Unit,
    onMenu: (Book) -> Unit,
) {
    // Queued by hand first, then books already started, then whatever comes next in the series.
    val entries = remember(books, progress, upNext, current) {
        val byId = books.associateBy { it.id }
        val out = LinkedHashMap<String, Pair<Book, String>>()
        upNext.mapNotNull { byId[it] }.forEach { out[it.id] = it to "Queued" }
        books.filter { b ->
            val p = progress[b.id]
            b.id != current?.id && p != null && p.started && !p.finished
        }.sortedByDescending { progress[it.id]?.lastPlayedAt ?: 0 }
            .forEach { if (it.id !in out) out[it.id] = it to "In progress" }
        val cur = current
        val series = cur?.series
        if (cur != null && series != null) {
            books.filter { it.series == series && it.id != cur.id && (it.seriesIndex ?: 0f) > (cur.seriesIndex ?: 0f) }
                .sortedBy { it.seriesIndex ?: 0f }
                .filter { progress[it.id]?.finished != true }
                .take(2)
                .forEach { if (it.id !in out) out[it.id] = it to "Next in series" }
        }
        out.values.toList()
    }
    if (entries.isEmpty()) {
        EmptyNote("Nothing up next.\nLong-press a book in your library to queue it.", Modifier.padding(top = 80.u))
        return
    }
    LazyColumn(
        fade.fillMaxSize(),
        contentPadding = PaddingValues(top = 20.u, bottom = (bottomSpace + 40).u),
    ) {
        itemsIndexed(entries, key = { _, e -> e.first.id }) { i, (book, note) ->
            Column(Modifier.animateItem()) {
                BookRow(book, progress[book.id], note, onOpen, onMenu)
                if (i < entries.lastIndex) DottedDivider(Modifier.padding(horizontal = 20.u))
            }
        }
    }
}

// ---- Now Playing ------------------------------------------------------------------------------

@Composable
private fun NowPlayingBar(book: Book, conn: PlayerConnection, settings: Settings, onOpen: () -> Unit, onDismiss: () -> Unit) {
    val lore = LocalLore.current
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var width by remember { mutableFloatStateOf(1f) }
    val shape = RoundedCornerShape(40.u)

    Box(
        Modifier
            .fillMaxWidth()
            .height(292.u)
            .onSizeChanged { width = it.width.toFloat().coerceAtLeast(1f) }
            .graphicsLayer {
                translationX = offset.value
                val f = abs(offset.value) / width
                alpha = 1f - f * 0.9f
                rotationZ = offset.value / width * 5f
            }
            .draggable(
                state = rememberDraggableState { delta -> scope.launch { offset.snapTo(offset.value + delta) } },
                orientation = Orientation.Horizontal,
                onDragStopped = { velocity ->
                    if (abs(offset.value) > width * 0.33f || abs(velocity) > 2400f) {
                        val direction = if (offset.value + velocity * 0.1f >= 0) 1f else -1f
                        offset.animateTo(direction * width * 1.3f, tween(220))
                        onDismiss()
                    } else {
                        offset.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium))
                    }
                },
            )
            .loreShadow(shape, 18.u)
            .clip(shape)
            .background(Ink)
            .bounceClick(pressedScale = 0.98f, onClick = onOpen)
            .padding(start = 30.u, top = 21.u, bottom = 21.u, end = 33.u),
    ) {
        Row(Modifier.fillMaxSize()) {
            Box(Modifier.size(250.u), contentAlignment = Alignment.Center) {
                CoverImage(book, 300, Modifier.sharedCover("np-${book.id}").fillMaxSize(), RoundedCornerShape(14.u))
                PlayPauseButton(
                    playing = conn.isPlaying && conn.loadedBookId == book.id,
                    onClick = { conn.togglePlay() },
                    size = 115.u,
                    glyphSize = 52.u,
                    solid = true,
                )
            }
            Spacer(Modifier.width(28.u))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Spacer(Modifier.height(6.u))
                OneLine("Now Playing:", 26, color = Paper)
                OneLine(book.title, 44, color = Paper)
                NowPlayingTimes(book, conn, settings)
            }
        }
    }
}

@Composable
private fun NowPlayingTimes(book: Book, conn: PlayerConnection, settings: Settings) {
    val lore = LocalLore.current
    var scrub by remember { mutableStateOf<Float?>(null) }
    val position = conn.positionOf(book)
    val chapter = book.chapters.getOrNull(book.chapterIndexAt(position)) ?: return
    val len = chapter.lengthMs.coerceAtLeast(1)
    val shown = scrub?.let { chapter.startMs + (it * len).toLong() } ?: position
    val speed = if (book.id == conn.loadedBookId) conn.speed else settings.speed
    Column {
        OneLine(chapter.title, 26, FontWeight.Normal, Paper)
        Row {
            OneLine("${Format.clock(shown - chapter.startMs)} / -${Format.clock(chapter.endMs - shown)}", 26, FontWeight.Normal, Paper)
            Spacer(Modifier.weight(1f))
            OneLine(Format.left(book.durationMs - shown, speed), 26, FontWeight.Normal, Paper)
        }
        Spacer(Modifier.height(18.u))
        ScrubBar(
            fraction = ((position - chapter.startMs).toFloat() / len),
            onSeek = { f -> conn.seekTo(chapter.startMs + (f * len).toLong()) },
            onScrub = { scrub = it },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.u),
            trackHeight = 24.u,
            outline = 4.u,
            thumbSize = 40.u,
            outlineColor = Paper,
            emptyColor = Ink,
            filledColor = lore.primary,
            thumbColor = Paper,
            thumbStroke = Ink,
        )
    }
}

// ---- Menus ------------------------------------------------------------------------------------

@Composable
private fun SortMenu(settings: Settings, store: LoreStore, onClose: () -> Unit) {
    Column(
        Modifier
            .padding(end = 4.u)
            .width(560.u)
            .loreShadow(RoundedCornerShape(30.u), 20.u)
            .clip(RoundedCornerShape(30.u))
            .background(Paper)
            .border(4.5f.u, Ink, RoundedCornerShape(30.u))
            .verticalScroll(rememberScrollState())
            .padding(vertical = 14.u),
    ) {
        OneLine("Date Published", 26, FontWeight.ExtraBold, modifier = Modifier.padding(start = 40.u, top = 12.u, bottom = 4.u))
        SortRow("Old / New", settings.sort == SortOrder.OldNew) { store.updateSettings { it.copy(sort = SortOrder.OldNew) }; onClose() }
        SortRow("New / Old", settings.sort == SortOrder.NewOld) { store.updateSettings { it.copy(sort = SortOrder.NewOld) }; onClose() }
        DottedDivider(Modifier.padding(horizontal = 30.u, vertical = 6.u))
        OneLine("Length", 26, FontWeight.ExtraBold, modifier = Modifier.padding(start = 40.u, top = 12.u, bottom = 4.u))
        SortRow("Shortest / Longest", settings.sort == SortOrder.ShortLong) { store.updateSettings { it.copy(sort = SortOrder.ShortLong) }; onClose() }
        SortRow("Longest / Shortest", settings.sort == SortOrder.LongShort) { store.updateSettings { it.copy(sort = SortOrder.LongShort) }; onClose() }
        DottedDivider(Modifier.padding(horizontal = 30.u, vertical = 6.u))
        OneLine("Author", 26, FontWeight.ExtraBold, modifier = Modifier.padding(start = 40.u, top = 12.u, bottom = 4.u))
        SortRow("A / Z", settings.sort == SortOrder.AuthorAZ) { store.updateSettings { it.copy(sort = SortOrder.AuthorAZ) }; onClose() }
        SortRow("Z / A", settings.sort == SortOrder.AuthorZA) { store.updateSettings { it.copy(sort = SortOrder.AuthorZA) }; onClose() }
        DottedDivider(Modifier.padding(horizontal = 30.u, vertical = 6.u))
        OneLine("Title", 26, FontWeight.ExtraBold, modifier = Modifier.padding(start = 40.u, top = 12.u, bottom = 4.u))
        SortRow("A / Z", settings.sort == SortOrder.TitleAZ) { store.updateSettings { it.copy(sort = SortOrder.TitleAZ) }; onClose() }
        SortRow("Z / A", settings.sort == SortOrder.TitleZA) { store.updateSettings { it.copy(sort = SortOrder.TitleZA) }; onClose() }
        DottedDivider(Modifier.padding(horizontal = 30.u, vertical = 6.u))
        SortRow("Not Listened to", settings.sort == SortOrder.NotListened) { store.updateSettings { it.copy(sort = SortOrder.NotListened) }; onClose() }
        SortRow("Listened to", settings.sort == SortOrder.Listened) { store.updateSettings { it.copy(sort = SortOrder.Listened) }; onClose() }
        ThickDivider(Modifier.padding(horizontal = 30.u, vertical = 12.u))
        OneLine("Grid:", 32, modifier = Modifier.padding(start = 40.u, bottom = 14.u))
        Row(Modifier.padding(horizontal = 34.u), horizontalArrangement = Arrangement.spacedBy(16.u)) {
            LibraryLayout.entries.forEach { layout ->
                ChoicePill(
                    layout.label,
                    settings.layout == layout,
                    onClick = { store.updateSettings { it.copy(layout = layout) } },
                    width = 152,
                )
            }
        }
        Spacer(Modifier.height(20.u))
    }
}

@Composable
private fun SortRow(label: String, selected: Boolean, onClick: () -> Unit) {
    val lore = LocalLore.current
    val fill by animateColorAsState(if (selected) lore.primary else Color.Transparent, label = "sort row")
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.u)
            .clip(RoundedCornerShape(22.u))
            .background(fill)
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
            .padding(horizontal = 20.u, vertical = 16.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        OneLine(label, 38, if (selected) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (selected) Glyph(LoreGlyph.Check, Modifier.size(44.u), strokeWidth = 2.5f)
    }
}

/** Long-press a book: play, queue, mark finished, start over. */
@Composable
private fun BookMenu(
    book: Book?,
    upNext: List<String>,
    progress: Map<String, Progress>,
    store: LoreStore,
    conn: PlayerConnection,
    onDismiss: () -> Unit,
    onPlay: (Book) -> Unit,
) {
    val context = LocalContext.current
    var shown by remember { mutableStateOf<Book?>(null) }
    if (book != null) shown = book
    BackHandler(enabled = book != null, onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(book != null, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Ink.copy(alpha = 0.45f))
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
            )
        }
        AnimatedVisibility(
            visible = book != null,
            enter = slideInVertically(spring(dampingRatio = 0.8f, stiffness = 380f)) { it } + fadeIn(),
            exit = slideOutVertically(tween(220)) { it } + fadeOut(tween(220)),
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 21.u),
        ) {
            val b = shown ?: return@AnimatedVisibility
            val p = progress[b.id]
            Column(
                Modifier
                    .fillMaxWidth()
                    .loreShadow(RoundedCornerShape(32.u), 24.u)
                    .clip(RoundedCornerShape(32.u))
                    .background(Paper)
                    .border(4.5f.u, Ink, RoundedCornerShape(32.u))
                    .padding(28.u),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CoverImage(b, 240, Modifier.size(150.u), RoundedCornerShape(22.u))
                    Spacer(Modifier.width(30.u))
                    Column(Modifier.weight(1f)) {
                        Text(b.title, style = lore(42), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (b.author.isNotBlank()) OneLine(b.author, 30, FontWeight.Normal)
                    }
                }
                Spacer(Modifier.height(20.u))
                MenuRow("Play") { onPlay(b) }
                DottedDivider()
                MenuRow(if (b.id in upNext) "Remove from Up Next" else "Add to Up Next") { store.toggleUpNext(b.id); onDismiss() }
                DottedDivider()
                MenuRow(if (p?.finished == true) "Mark as Not Finished" else "Mark as Finished") {
                    store.setFinished(b.id, p?.finished != true)
                    if (p?.finished != true) context.graph.log.event(Kinds.MARK_FINISHED, b.id)
                    if (p?.finished != true && conn.loadedBookId == b.id) conn.pause()
                    onDismiss()
                }
                if (p?.started == true) {
                    DottedDivider()
                    MenuRow("Start Over") {
                        if (conn.loadedBookId == b.id) conn.seekTo(0)
                        store.resetProgress(b.id)
                        onDismiss()
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        style = lore(42),
        modifier = Modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
            .padding(horizontal = 24.u, vertical = 30.u),
    )
}
