package com.timcordova.quartzlore.ui

import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.timcordova.quartzlore.achievements.Achievement
import com.timcordova.quartzlore.achievements.Achievements
import com.timcordova.quartzlore.data.Kinds
import com.timcordova.quartzlore.share.ShareAchievement
import com.timcordova.quartzlore.share.ShareCard
import com.timcordova.quartzlore.share.ShareFormat
import com.timcordova.quartzlore.share.ShareInfo
import androidx.core.graphics.ColorUtils
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timcordova.quartzlore.graph
import com.timcordova.quartzlore.playback.SleepMode
import com.timcordova.quartzlore.BuildConfig
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Bookmark
import com.timcordova.quartzlore.data.Level
import com.timcordova.quartzlore.data.LoreStore
import com.timcordova.quartzlore.data.Settings
import com.timcordova.quartzlore.library.CoverColors
import com.timcordova.quartzlore.library.ScanState
import com.timcordova.quartzlore.playback.PlayerConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What drops down under the header. */
sealed interface Panel {
    data class Menu(val tab: Int) : Panel
    data object Chapters : Panel
    data object Speed : Panel
    data object Sleep : Panel
    data class Share(val achievement: ShareAchievement? = null) : Panel
}

@Composable
fun PanelHost(
    panel: Panel?,
    onPanel: (Panel?) -> Unit,
    onPlayer: Boolean,
    book: Book?,
    bookmarks: List<Bookmark>,
    conn: PlayerConnection,
    store: LoreStore,
    settings: Settings,
    scan: ScanState,
    effectivePrimary: Color,
    effectiveSecondary: Color,
    onPickFolder: () -> Unit,
    onWebsite: () -> Unit,
) {
    var last by remember { mutableStateOf<Panel?>(null) }
    if (panel != null) last = panel

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val top = 30.u
        val full = maxHeight - top - 23.u
        val cap = if (onPlayer) maxHeight * 0.5f else full
        AnimatedVisibility(
            visible = panel != null,
            enter = expandVertically(spring(dampingRatio = 0.82f, stiffness = 380f), expandFrom = Alignment.Top) + fadeIn(tween(140)),
            exit = shrinkVertically(tween(240), shrinkTowards = Alignment.Top) + fadeOut(tween(200)),
            modifier = Modifier.padding(top = top),
        ) {
            val shape = RoundedCornerShape(32.u)
            Column(
                Modifier
                    .fillMaxWidth()
                    .loreShadow(shape, 22.u)
                    .clip(shape)
                    .background(Paper)
                    .border(4.5f.u, Ink, shape)
                    .padding(14.u),
            ) {
                AnimatedContent(
                    targetState = last?.let { if (it is Panel.Menu) Panel.Menu(0) else it },
                    transitionSpec = { fadeIn(tween(180)).togetherWith(fadeOut(tween(120))).using(SizeTransform(clip = true)) },
                    label = "panel kind",
                ) { kind ->
                    when (kind) {
                        is Panel.Menu -> MenuPanel(
                            tab = (last as? Panel.Menu)?.tab ?: 0,
                            onTab = { onPanel(Panel.Menu(it)) },
                            fullHeight = full - 28.u,
                            cap = cap - 28.u,
                            book = book,
                            bookmarks = bookmarks,
                            conn = conn,
                            store = store,
                            settings = settings,
                            scan = scan,
                            effectivePrimary = effectivePrimary,
                            effectiveSecondary = effectiveSecondary,
                            onPickFolder = onPickFolder,
                            onWebsite = onWebsite,
                            onShareAchievement = { a -> onPanel(Panel.Share(ShareAchievement(a.title, a.description))) },
                        )
                        Panel.Chapters -> if (book != null) ChaptersBody(book, conn, cap - 28.u) { onPanel(null) }
                        Panel.Speed -> SpeedBody(conn)
                        Panel.Sleep -> SleepBody()
                        is Panel.Share -> if (book != null) {
                            ShareBody(book, conn, settings, effectivePrimary, effectiveSecondary, full - 28.u, kind.achievement)
                        } else {
                            Text(
                                "Start a book to share.",
                                style = lore(36, FontWeight.Normal),
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 60.u),
                            )
                        }
                        null -> Spacer(Modifier.height(1.u))
                    }
                }
            }
        }
    }
}

// ---- Bookmarks / Settings ---------------------------------------------------------------------

@Composable
private fun MenuPanel(
    tab: Int,
    onTab: (Int) -> Unit,
    fullHeight: Dp,
    cap: Dp,
    book: Book?,
    bookmarks: List<Bookmark>,
    conn: PlayerConnection,
    store: LoreStore,
    settings: Settings,
    scan: ScanState,
    effectivePrimary: Color,
    effectiveSecondary: Color,
    onPickFolder: () -> Unit,
    onWebsite: () -> Unit,
    onShareAchievement: (Achievement) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth().height(90.u), horizontalArrangement = Arrangement.spacedBy(16.u)) {
            MenuTab("Bookmarks", tab == 0, Modifier.weight(1f)) { onTab(0) }
            MenuTab("Achievements", tab == 1, Modifier.weight(1.15f)) { onTab(1) }
            MenuTab("Settings", tab == 2, Modifier.weight(1f)) { onTab(2) }
        }
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(spring(dampingRatio = 0.85f, stiffness = 380f)) { it * dir / 3 } + fadeIn(tween(200)))
                    .togetherWith(slideOutHorizontally(tween(180)) { -it * dir / 3 } + fadeOut(tween(150)))
                    .using(SizeTransform(clip = true) { _, _ -> spring(dampingRatio = 0.85f, stiffness = 380f) })
            },
            label = "menu tab",
        ) { t ->
            when (t) {
                0 -> BookmarksBody(book, bookmarks, conn, store, Modifier.heightIn(max = cap - 90.u))
                1 -> AchievementsBody(Modifier.height(fullHeight - 90.u), onShareAchievement)
                else -> SettingsBody(
                    settings, store, book, scan, effectivePrimary, effectiveSecondary, onPickFolder, onWebsite,
                    Modifier.height(fullHeight - 90.u),
                )
            }
        }
    }
}

@Composable
private fun MenuTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val lore = LocalLore.current
    val fill by animateColorAsState(if (selected) lore.primary else Ink, label = "tab")
    val ink by animateColorAsState(if (selected) Ink else Paper, label = "tab text")
    val shape = RoundedCornerShape(22.u)
    Box(
        modifier
            .fillMaxHeight()
            .clip(shape)
            .background(fill)
            .border(4.u, Ink, shape)
            .bounceClick(pressedScale = 0.95f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = lore(36, FontWeight.Bold, ink), maxLines = 1, softWrap = false)
    }
}

@Composable
private fun BookmarksBody(book: Book?, all: List<Bookmark>, conn: PlayerConnection, store: LoreStore, modifier: Modifier) {
    val marks = remember(all, book) { all.filter { it.bookId == book?.id }.sortedBy { it.positionMs } }
    if (book == null || marks.isEmpty()) {
        Text(
            if (book == null) "Start a book to add bookmarks." else "No bookmarks yet.\nTap “Add a Bookmark” while you listen.",
            style = lore(36, FontWeight.Normal),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 70.u, horizontal = 40.u),
        )
        return
    }
    LazyColumn(modifier.fillMaxWidth()) {
        itemsIndexed(marks, key = { _, m -> m.id }) { i, mark ->
            val chapter = book.chapters.getOrNull(book.chapterIndexAt(mark.positionMs))
            Column(Modifier.animateItem()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .bounceClick(pressedScale = 0.98f) { conn.seekTo(mark.positionMs) }
                        .padding(start = 26.u, end = 20.u, top = 30.u, bottom = 30.u),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append((chapter?.title ?: "Start") + ": ") }
                            withStyle(SpanStyle(fontWeight = FontWeight.Normal)) {
                                append(Format.short(mark.positionMs - (chapter?.startMs ?: 0)))
                            }
                        },
                        style = lore(44, FontWeight.Normal),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Glyph(
                        LoreGlyph.BookmarkSolid,
                        Modifier
                            .size(64.u)
                            .bounceClick(pressedScale = 0.75f) { store.removeBookmark(mark.id) }
                            .semantics { contentDescription = "Remove bookmark" }
                            .padding(6.u),
                    )
                }
                if (i < marks.lastIndex) DottedDivider()
            }
        }
    }
}

@Composable
private fun SettingsBody(
    settings: Settings,
    store: LoreStore,
    book: Book?,
    scan: ScanState,
    effectivePrimary: Color,
    effectiveSecondary: Color,
    onPickFolder: () -> Unit,
    onWebsite: () -> Unit,
    modifier: Modifier,
) {
    var editing by remember { mutableStateOf<Int?>(null) } // 0 primary, 1 secondary
    val suggestions by produceState(emptyList<Color>(), book?.coverPath) {
        val path = book?.coverPath ?: return@produceState
        value = withContext(Dispatchers.IO) {
            val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = 8 })
            bmp?.let { CoverColors.suggestions(it).map { c -> Color(c) } }.orEmpty()
        }
    }
    fun setColor(which: Int, color: Color) = store.updateSettings {
        it.copy(
            customColors = true,
            primary = if (which == 0) color.toArgb() else effectivePrimary.toArgb(),
            secondary = if (which == 1) color.toArgb() else effectiveSecondary.toArgb(),
        )
    }

    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 26.u),
    ) {
        Spacer(Modifier.height(20.u))
        SettingRow("Theme:") {
            Text(
                if (settings.customColors) "Custom" else "Cover Image",
                style = lore(44, FontWeight.Normal),
                modifier = Modifier.bounceClick {
                    if (settings.customColors) store.updateSettings { it.copy(customColors = false) }
                    else setColor(0, effectivePrimary)
                },
            )
        }
        DottedDivider()
        SettingRow("Primary Color") {
            Swatch(effectivePrimary) { editing = if (editing == 0) null else 0 }
        }
        AnimatedVisibility(editing == 0) {
            ColorEditor(effectivePrimary, suggestions) { setColor(0, it) }
        }
        DottedDivider()
        SettingRow("Secondary Color") {
            Swatch(effectiveSecondary) { editing = if (editing == 1) null else 1 }
        }
        AnimatedVisibility(editing == 1) {
            ColorEditor(effectiveSecondary, suggestions) { setColor(1, it) }
        }
        DottedDivider()
        SettingRow("Dropshadow") {
            LoreToggle(settings.dropShadow, { on -> store.updateSettings { it.copy(dropShadow = on) } })
        }
        DottedDivider()
        SettingRow("Background Overlay") {
            LoreToggle(settings.backgroundOverlay, { on -> store.updateSettings { it.copy(backgroundOverlay = on) } })
        }
        DottedDivider()
        LevelRow("Blur", settings.blur, settings.backgroundOverlay) { v -> store.updateSettings { it.copy(blur = v) } }
        DottedDivider()
        LevelRow("Opacity", settings.opacity, settings.backgroundOverlay) { v -> store.updateSettings { it.copy(opacity = v) } }
        Spacer(Modifier.height(24.u))
        ThickDivider()
        Row(Modifier.fillMaxWidth().padding(vertical = 30.u), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Books Folder", style = lore(44))
                Text(
                    "Current: " + (settings.folderLabel ?: "None chosen"),
                    style = lore(30, FontWeight.Normal),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                AnimatedVisibility(scan.running) {
                    Text("Scanning… ${scan.found} books", style = lore(28, FontWeight.Bold))
                }
            }
            Spacer(Modifier.width(20.u))
            PillButton("Choose", onPickFolder, Modifier.size(220.u, 72.u))
        }
        ThickDivider()
        Text("Quick Forward / Back", style = lore(44), modifier = Modifier.padding(top = 26.u, bottom = 26.u))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            listOf(5, 10, 15, 20, 30).forEach { s ->
                ChoicePill("$s sec", settings.skipSeconds == s, { store.updateSettings { it.copy(skipSeconds = s) } })
            }
        }
        Spacer(Modifier.height(110.u))
        PillButton(
            "Quartz Website",
            onWebsite,
            Modifier.align(Alignment.CenterHorizontally).size(678.u, 94.u),
            fill = LocalLore.current.secondary,
            textColor = Ink,
            bold = true,
            outlined = true,
            radius = 30,
        )
        Spacer(Modifier.height(24.u))
        Text(
            "Quartz Lore ${BuildConfig.VERSION_NAME} · No internet access, no tracking.\nYour books and listening stay on this device.",
            style = lore(26, FontWeight.Normal),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(30.u))
    }
}

@Composable
private fun SettingRow(label: String, control: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 26.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = lore(44), modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        control()
    }
}

@Composable
private fun LevelRow(label: String, value: Level, enabled: Boolean, onChange: (Level) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 26.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = lore(44), modifier = Modifier.weight(1f), maxLines = 1)
        Row(horizontalArrangement = Arrangement.spacedBy(22.u)) {
            Level.entries.forEach { level ->
                ChoicePill(level.label, value == level, { onChange(level) }, enabled = enabled)
            }
        }
    }
}

@Composable
private fun Swatch(color: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .size(220.u, 72.u)
            .clip(CircleShape)
            .background(color)
            .border(4.u, Ink, CircleShape)
            .bounceClick(onClick = onClick)
            .semantics { contentDescription = "Change color" },
    )
}

/** Hue, saturation and lightness bars in the same style as the timeline, plus colors from the cover. */
@Composable
private fun ColorEditor(color: Color, suggestions: List<Color>, onChange: (Color) -> Unit) {
    val hsl = remember(color) { FloatArray(3).also { ColorUtils.colorToHSL(color.toArgb(), it) } }
    // Gray colors have no hue of their own: keep the last one instead of jumping to red.
    val lastHue = remember { floatArrayOf(hsl[0]) }
    if (hsl[1] > 0.02f) lastHue[0] = hsl[0]
    val hue = lastHue[0]
    fun make(h: Float, s: Float, l: Float) = Color(ColorUtils.HSLToColor(floatArrayOf(h, s, l)))

    Column(Modifier.fillMaxWidth().padding(top = 6.u, bottom = 26.u), verticalArrangement = Arrangement.spacedBy(26.u)) {
        GradientBar(
            value = hue / 360f,
            colors = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map { make(it, 1f, 0.5f) },
            thumb = make(hue, 1f, 0.5f),
            label = "Hue",
        ) { onChange(make(it * 360f, hsl[1].coerceAtLeast(0.05f), hsl[2])) }
        GradientBar(
            value = hsl[1],
            colors = listOf(make(hue, 0f, hsl[2]), make(hue, 1f, hsl[2])),
            thumb = color,
            label = "Saturation",
        ) { onChange(make(hue, it, hsl[2])) }
        GradientBar(
            value = hsl[2],
            colors = listOf(Color.Black, make(hue, hsl[1], 0.5f), Color.White),
            thumb = color,
            label = "Lightness",
        ) { onChange(make(hue, hsl[1], it)) }
        if (suggestions.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.u), verticalAlignment = Alignment.CenterVertically) {
                Text("Cover:", style = lore(32))
                suggestions.forEach { c ->
                    Box(
                        Modifier
                            .size(64.u)
                            .clip(CircleShape)
                            .background(c)
                            .border(4.u, Ink, CircleShape)
                            .bounceClick(pressedScale = 0.8f) { onChange(c) },
                    )
                }
            }
        }
    }
}

@Composable
private fun GradientBar(value: Float, colors: List<Color>, thumb: Color, label: String, onChange: (Float) -> Unit) {
    val change by rememberUpdatedState(onChange)
    val border = 4.u
    val thumbSize = 62.u
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(thumbSize)
            .padding(horizontal = thumbSize / 2)
            .semantics { contentDescription = label }
            .pointerInput(Unit) { detectTapGestures { change((it.x / size.width).coerceIn(0f, 1f)) } }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { c, _ ->
                    c.consume()
                    change((c.position.x / size.width).coerceIn(0f, 1f))
                }
            },
    ) {
        val h = size.height * 0.62f
        val top = (size.height - h) / 2
        drawRoundRect(Brush.horizontalGradient(colors), Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
        drawRoundRect(Ink, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2), style = Stroke(border.toPx()))
        val cx = size.width * value.coerceIn(0f, 1f)
        val r = size.height / 2
        drawCircle(thumb, r, Offset(cx, size.height / 2))
        drawCircle(Ink, r - border.toPx() / 2, Offset(cx, size.height / 2), style = Stroke(border.toPx()))
        drawCircle(Paper, r - border.toPx() * 1.5f, Offset(cx, size.height / 2), style = Stroke(border.toPx() * 0.6f))
    }
}

// ---- Chapters ---------------------------------------------------------------------------------

@Composable
private fun ChaptersBody(book: Book, conn: PlayerConnection, cap: Dp, onClose: () -> Unit) {
    val lore = LocalLore.current
    val current by remember(book) { derivedStateOf { book.chapterIndexAt(conn.positionOf(book)) } }
    val list = rememberLazyListState()
    LaunchedEffect(book.id) { list.scrollToItem((current - 2).coerceAtLeast(0)) }
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 26.u, vertical = 22.u), verticalAlignment = Alignment.CenterVertically) {
            Text("Chapters", style = lore(44), modifier = Modifier.weight(1f))
            Text("${current + 1} of ${book.chapters.size}", style = lore(36, FontWeight.Normal))
        }
        ThickDivider()
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = cap - 120.u), state = list) {
            itemsIndexed(book.chapters, key = { i, _ -> i }) { i, chapter ->
                val selected = i == current
                val fill by animateColorAsState(if (selected) lore.primary else Color.Transparent, label = "chapter")
                Column {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.u)
                            .clip(RoundedCornerShape(22.u))
                            .background(fill)
                            .bounceClick(pressedScale = 0.97f) {
                                conn.seekTo(chapter.startMs)
                                onClose()
                            }
                            .padding(horizontal = 22.u, vertical = 22.u),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            chapter.title,
                            style = lore(40),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(20.u))
                        Text(Format.clock(chapter.lengthMs), style = lore(38, FontWeight.Normal))
                    }
                    if (i < book.chapters.lastIndex) DottedDivider()
                }
            }
        }
    }
}

// ---- Speed ------------------------------------------------------------------------------------

@Composable
private fun SpeedBody(conn: PlayerConnection) {
    val presets = listOf(0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f)
    Column(Modifier.fillMaxWidth().padding(vertical = 20.u), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Speed", style = lore(44))
        Spacer(Modifier.height(20.u))
        Row(verticalAlignment = Alignment.CenterVertically) {
            RoundGlyphButton(LoreGlyph.Minus, "Slower") { conn.changeSpeed(conn.speed - 0.05f) }
            AnimatedContent(
                targetState = conn.speed,
                transitionSpec = {
                    val up = targetState > initialState
                    (slideInVertically(spring(dampingRatio = 0.7f, stiffness = 500f)) { if (up) it else -it } + fadeIn())
                        .togetherWith(slideOutVertically(tween(150)) { if (up) -it else it } + fadeOut(tween(150)))
                        .using(SizeTransform(clip = false))
                },
                label = "speed value",
                modifier = Modifier.width(400.u),
            ) { value ->
                Text(Format.speed(value), style = lore(100, FontWeight.ExtraBold), textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            }
            RoundGlyphButton(LoreGlyph.Plus, "Faster") { conn.changeSpeed(conn.speed + 0.05f) }
        }
        Spacer(Modifier.height(30.u))
        presets.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.u), modifier = Modifier.padding(vertical = 10.u)) {
                row.forEach { v ->
                    ChoicePill(Format.speed(v), kotlin.math.abs(conn.speed - v) < 0.001f, { conn.changeSpeed(v) }, width = 200)
                }
            }
        }
        Spacer(Modifier.height(10.u))
    }
}

@Composable
private fun RoundGlyphButton(glyph: LoreGlyph, label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .size(110.u)
            .loreShadow(CircleShape, 10.u)
            .clip(CircleShape)
            .background(Ink)
            .bounceClick(pressedScale = 0.85f, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Glyph(glyph, Modifier.size(60.u), color = Paper, strokeWidth = 2.2f)
    }
}

// ---- Sleep timer ------------------------------------------------------------------------------

@Composable
private fun SleepBody() {
    val timer = LocalContext.current.graph.sleep
    val state by timer.state.collectAsStateWithLifecycle()
    val mode = state.mode
    Column(Modifier.fillMaxWidth().padding(vertical = 20.u), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Sleep Timer", style = lore(44))
        Spacer(Modifier.height(12.u))
        AnimatedContent(
            targetState = mode != SleepMode.Off,
            transitionSpec = {
                (fadeIn(tween(200)) + slideInVertically(spring(dampingRatio = 0.8f, stiffness = 400f)) { it / 4 })
                    .togetherWith(fadeOut(tween(150)))
                    .using(SizeTransform(clip = false))
            },
            label = "sleep on",
        ) { on ->
            if (on) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        Format.clock(state.remainingMs),
                        style = lore(100, FontWeight.ExtraBold, if (state.fading) LocalLore.current.secondary else Ink),
                    )
                    Text(
                        when {
                            state.fading -> "Fading out… shake your phone for 5 more minutes"
                            mode == SleepMode.EndOfChapter -> "Stops at the end of this chapter"
                            else -> "Counts down while the book plays"
                        },
                        style = lore(30, FontWeight.Normal),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.u))
                    Row(horizontalArrangement = Arrangement.spacedBy(24.u)) {
                        PillButton("+5 min", { timer.extend(5) }, Modifier.height(84.u), bold = true)
                        PillButton("Turn Off", { timer.cancel() }, Modifier.height(84.u), fill = Paper, textColor = Ink, outlined = true)
                    }
                }
            } else {
                Text(
                    "Pick how long to keep listening.",
                    style = lore(32, FontWeight.Normal),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(vertical = 10.u),
                )
            }
        }
        Spacer(Modifier.height(30.u))
        val chosen = (mode as? SleepMode.Minutes)?.total
        Row(horizontalArrangement = Arrangement.spacedBy(20.u), modifier = Modifier.padding(vertical = 10.u)) {
            listOf(5, 10, 15, 30).forEach { m ->
                ChoicePill("$m min", chosen == m, { timer.startMinutes(m) }, width = 200)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(20.u), modifier = Modifier.padding(vertical = 10.u)) {
            listOf(45, 60, 90).forEach { m ->
                ChoicePill("$m min", chosen == m, { timer.startMinutes(m) }, width = 200)
            }
            ChoicePill("End of Ch.", mode == SleepMode.EndOfChapter, { timer.startEndOfChapter() }, width = 260)
        }
        Spacer(Modifier.height(18.u))
        Text(
            "The last 30 seconds fade out. Shake your phone while it fades, or right after it stops, to add 5 minutes.",
            style = lore(26, FontWeight.Normal),
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 30.u),
        )
    }
}

// ---- Share ------------------------------------------------------------------------------------

/** A preview of the progress card, vertical or square, and a button for Android's share sheet. */
@Composable
private fun ShareBody(
    book: Book,
    conn: PlayerConnection,
    settings: Settings,
    primary: Color,
    secondary: Color,
    maxHeight: Dp,
    achievement: ShareAchievement?,
) {
    val context = LocalContext.current
    var format by remember { mutableStateOf(ShareFormat.Vertical) }
    // The card shows where the book was when the panel opened.
    val info = remember(book.id, primary, secondary, settings.dropShadow, settings.backgroundOverlay, settings.blur, settings.opacity) {
        ShareInfo(
            book = book,
            positionMs = conn.positionOf(book),
            speed = if (book.id == conn.loadedBookId) conn.speed else settings.speed,
            primary = primary.toArgb(),
            secondary = secondary.toArgb(),
            shadows = settings.dropShadow,
            overlay = settings.backgroundOverlay,
            blur = settings.blur,
            opacity = settings.opacity,
        )
    }
    val card by produceState<android.graphics.Bitmap?>(null, info, format, achievement) {
        value = withContext(Dispatchers.Default) { ShareCard.render(context, info, format, achievement) }
    }
    // Room for the title, the format choice and the button; the rest goes to the preview.
    val previewHeight = (maxHeight - 400.u).coerceAtLeast(200.u)

    Column(Modifier.fillMaxWidth().padding(vertical = 20.u), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (achievement != null) "Share Achievement" else "Share Progress", style = lore(44))
        Spacer(Modifier.height(24.u))
        Box(
            Modifier
                .height(previewHeight)
                .aspectRatio(format.width / format.height.toFloat())
                .loreShadow(RoundedCornerShape(20.u), 14.u)
                .clip(RoundedCornerShape(20.u))
                .background(Ink),
            contentAlignment = Alignment.Center,
        ) {
            androidx.compose.animation.Crossfade(card, animationSpec = tween(250), label = "card") { bmp ->
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), "Share card preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                }
            }
        }
        Spacer(Modifier.height(28.u))
        Row(horizontalArrangement = Arrangement.spacedBy(22.u)) {
            ShareFormat.entries.forEach { f ->
                ChoicePill(f.label, format == f, { format = f }, width = 240)
            }
        }
        Spacer(Modifier.height(28.u))
        PillButton(
            "Share",
            {
                card?.let {
                    context.graph.log.event(Kinds.SHARE, book.id)
                    ShareCard.share(context, it, achievement?.title ?: book.title)
                }
            },
            Modifier.size(420.u, 94.u),
            fill = LocalLore.current.secondary,
            textColor = Ink,
            bold = true,
            outlined = true,
            radius = 30,
        )
    }
}

// ---- Achievements -----------------------------------------------------------------------------

@Composable
private fun AchievementsBody(modifier: Modifier, onShare: (Achievement) -> Unit) {
    val center = LocalContext.current.graph.achievements
    val unlocked by center.unlocked.collectAsStateWithLifecycle()
    val progress by produceState(emptyMap<String, Int>(), unlocked) { value = center.progress() }
    val lore = LocalLore.current
    val total = Achievements.all.size
    val fraction by androidx.compose.animation.core.animateFloatAsState(
        unlocked.size / total.toFloat(),
        spring(dampingRatio = 0.8f, stiffness = 120f),
        label = "achievements",
    )
    LazyColumn(modifier.fillMaxWidth()) {
        item(key = "summary") {
            Column(Modifier.padding(horizontal = 26.u, vertical = 24.u)) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("${unlocked.size}", style = lore(84, FontWeight.ExtraBold))
                    Spacer(Modifier.width(16.u))
                    Text("of $total unlocked", style = lore(36, FontWeight.Normal), modifier = Modifier.padding(bottom = 14.u))
                }
                Spacer(Modifier.height(10.u))
                Box(Modifier.fillMaxWidth().height(28.u).clip(CircleShape).background(Ink).padding(5.u)) {
                    if (fraction > 0f) {
                        Box(Modifier.fillMaxWidth(fraction.coerceIn(0.04f, 1f)).fillMaxHeight().clip(CircleShape).background(lore.primary))
                    }
                }
                Spacer(Modifier.height(14.u))
                Text("Tap an unlocked achievement to share it.", style = lore(26, FontWeight.Normal))
            }
        }
        Achievements.categories.forEach { category ->
            item(key = "head-$category") {
                Column {
                    ThickDivider()
                    Text(category, style = lore(30, FontWeight.ExtraBold), modifier = Modifier.padding(start = 26.u, top = 26.u, bottom = 6.u))
                }
            }
            val list = Achievements.all.filter { it.category == category }
            itemsIndexed(list, key = { _, a -> a.id }) { i, a ->
                Column {
                    AchievementRow(a, unlocked[a.id], progress[a.id], onShare)
                    if (i < list.lastIndex) DottedDivider()
                }
            }
        }
    }
}

@Composable
private fun AchievementRow(a: Achievement, unlockedAt: Long?, progress: Int?, onShare: (Achievement) -> Unit) {
    val lore = LocalLore.current
    val done = unlockedAt != null
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (done) Modifier.bounceClick(pressedScale = 0.97f) { onShare(a) } else Modifier)
            .padding(horizontal = 26.u, vertical = 24.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).graphicsLayer { alpha = if (done) 1f else 0.45f }) {
            Text(a.title, style = lore(40), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(a.description, style = lore(30, FontWeight.Normal))
            if (unlockedAt != null) {
                Text(
                    "Unlocked " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(unlockedAt)),
                    style = lore(24, FontWeight.Bold),
                    modifier = Modifier.padding(top = 4.u),
                )
            }
        }
        Spacer(Modifier.width(20.u))
        if (done) {
            Box(
                Modifier
                    .size(76.u)
                    .clip(CircleShape)
                    .background(lore.secondary)
                    .border(4.u, Ink, CircleShape)
                    .padding(14.u),
            ) { Glyph(LoreGlyph.Check, Modifier.fillMaxSize(), strokeWidth = 2.6f) }
        } else if (a.goal > 1 && progress != null) {
            Text("${progress.coerceAtMost(a.goal)} / ${a.goal}", style = lore(30), modifier = Modifier.graphicsLayer { alpha = 0.6f })
        }
    }
}
