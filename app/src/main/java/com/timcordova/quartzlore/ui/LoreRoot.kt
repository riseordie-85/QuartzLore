@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.timcordova.quartzlore.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.media.MediaRouter2
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timcordova.quartzlore.data.Settings
import com.timcordova.quartzlore.graph
import com.timcordova.quartzlore.share.ShareAchievement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

enum class Screen { Home, Player }

@Composable
fun LoreRoot() {
    val context = LocalContext.current
    val graph = context.graph
    val store = graph.store
    val conn = graph.player
    val scope = rememberCoroutineScope()

    val settings by store.settings.collectAsStateWithLifecycle()
    val books by store.books.collectAsStateWithLifecycle()
    val progress by store.progress.collectAsStateWithLifecycle()
    val bookmarks by store.bookmarks.collectAsStateWithLifecycle()
    val upNext by store.upNext.collectAsStateWithLifecycle()
    val scan by graph.scanner.state.collectAsStateWithLifecycle()

    val current = remember(books, settings.currentBookId) { books.firstOrNull { it.id == settings.currentBookId } }

    // Theme: the cover's colors, unless picked by hand. Every change glides over.
    val coverPrimary = Color(current?.primary ?: Settings.DEFAULT_PRIMARY)
    val coverSecondary = Color(current?.secondary ?: Settings.DEFAULT_SECONDARY)
    val targetPrimary = if (settings.customColors) Color(settings.primary) else coverPrimary
    val targetSecondary = if (settings.customColors) Color(settings.secondary) else coverSecondary
    val primary by animateColorAsState(targetPrimary, tween(700), label = "primary")
    val secondary by animateColorAsState(targetSecondary, tween(700), label = "secondary")

    var screen by rememberSaveable { mutableStateOf(Screen.Home) }
    // When the book being opened was last played, read before opening it saves a new time.
    var playedBeforeOpen by remember { mutableStateOf<Pair<String, Long>?>(null) }
    var openedFrom by rememberSaveable { mutableStateOf("last") }
    var panel by remember { mutableStateOf<Panel?>(null) }
    var backProgress by remember { mutableFloatStateOf(0f) }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            store.updateSettings { it.copy(folderUri = uri.toString(), folderLabel = graph.scanner.folderLabel(uri)) }
            scope.launch { graph.scanner.scan() }
        }
    }

    // Nothing to play (the book was removed from the folder): go back to the library.
    LaunchedEffect(screen, current) {
        if (screen == Screen.Player && current == null) screen = Screen.Home
        if (screen == Screen.Player) backProgress = 0f
    }

    PredictiveBackHandler(enabled = screen == Screen.Player && panel == null) { events ->
        try {
            events.collect { backProgress = it.progress }
            screen = Screen.Home
        } catch (e: CancellationException) {
            backProgress = 0f
            throw e
        }
    }
    BackHandler(enabled = panel != null) { panel = null }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
        // Sizes follow the mockup's 1080-wide canvas, held in a sensible range for folds and tablets.
        val scale = minOf(maxWidth.value / 1080f, maxHeight.value / 1920f * 1.12f).coerceIn(0.3f, 0.46f)
        CompositionLocalProvider(
            LocalScale provides scale,
            LocalLore provides LoreColors(primary, secondary, settings.dropShadow),
        ) {
            if (settings.backgroundOverlay) {
                Backdrop(current?.coverPath, settings.blur, settings.opacity, gray = true, modifier = Modifier.fillMaxSize())
            }
            val shape = RoundedCornerShape(42.u)
            Box(
                Modifier
                    .fillMaxSize()
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(18.u)
                    .loreShadow(shape, 30.u, glow = primary)
                    .clip(shape)
                    .background(Brush.verticalGradient(listOf(primary, lerp(primary, secondary, 0.55f)))),
            ) {
                if (settings.backgroundOverlay) {
                    Backdrop(current?.coverPath, settings.blur, settings.opacity, gray = false, modifier = Modifier.fillMaxSize())
                }
                Column(Modifier.fillMaxSize().padding(horizontal = 20.u)) {
                    Spacer(Modifier.height(26.u))
                    Header(
                        menuOpen = panel is Panel.Menu,
                        onTitle = { panel = null; screen = Screen.Home },
                        onCast = { openOutputSwitcher(context) },
                        onMenu = { panel = if (panel is Panel.Menu) null else Panel.Menu(0) },
                    )
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        SharedTransitionLayout {
                            CompositionLocalProvider(LocalSharedScope provides this) {
                                AnimatedContent(
                                    targetState = screen,
                                    transitionSpec = {
                                        if (targetState == Screen.Player) {
                                            (fadeIn(tween(320, delayMillis = 60)) + scaleIn(tween(380), initialScale = 0.94f))
                                                .togetherWith(fadeOut(tween(200)))
                                        } else {
                                            fadeIn(tween(320, delayMillis = 60))
                                                .togetherWith(fadeOut(tween(200)) + scaleOut(tween(300), targetScale = 0.94f))
                                        }
                                    },
                                    label = "screen",
                                ) { target ->
                                    ProvideScreenScope(this) {
                                        when (target) {
                                            Screen.Home -> HomeScreen(
                                                books = books,
                                                progress = progress,
                                                settings = settings,
                                                upNext = upNext,
                                                scan = scan,
                                                conn = conn,
                                                store = store,
                                                onOpenPlayer = { book, from ->
                                                    playedBeforeOpen = book.id to (store.progress.value[book.id]?.lastPlayedAt ?: 0L)
                                                    if (book.id != settings.currentBookId || conn.loadedBookId != book.id) conn.open(book)
                                                    openedFrom = from
                                                    panel = null
                                                    screen = Screen.Player
                                                },
                                                onPickFolder = { pickFolder.launch(null) },
                                            )
                                            Screen.Player -> {
                                                val book = current
                                                if (book != null) {
                                                    Box(
                                                        Modifier.graphicsLayer {
                                                            val p = backProgress
                                                            scaleX = 1f - 0.08f * p
                                                            scaleY = 1f - 0.08f * p
                                                            alpha = 1f - 0.35f * p
                                                        },
                                                    ) {
                                                        PlayerScreen(
                                                            book = book,
                                                            conn = conn,
                                                            store = store,
                                                            settings = settings,
                                                            sharedKey = "$openedFrom-${book.id}",
                                                            panel = panel,
                                                            onPanel = { panel = it },
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        PanelHost(
                            panel = panel,
                            onPanel = { panel = it },
                            onPlayer = screen == Screen.Player,
                            book = current,
                            bookmarks = bookmarks,
                            conn = conn,
                            store = store,
                            settings = settings,
                            scan = scan,
                            effectivePrimary = targetPrimary,
                            effectiveSecondary = targetSecondary,
                            onPickFolder = { pickFolder.launch(null) },
                            onWebsite = { openWebsite(context) },
                        )
                    }
                }

                // The ebook of this audiobook in Quartz Reader, kept in step when the player opens.
                ReaderLinkCheck(
                    if (screen == Screen.Player) current else null,
                    playedBeforeOpen?.takeIf { it.first == current?.id }?.second,
                )

                // New achievements drop in over the header; tapping one shares it.
                AchievementBanner(
                    onShare = { a -> panel = Panel.Share(ShareAchievement(a.title, a.description)) },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 30.u, start = 26.u, end = 26.u),
                )
            }
        }
    }
}

/** Android's own output picker (Bluetooth, speakers, cast-capable devices). No Google services needed. */
private fun openOutputSwitcher(context: Context) {
    val shown = Build.VERSION.SDK_INT >= 34 && runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.getOrDefault(false)
    if (!shown) {
        try {
            context.startActivity(Intent(AndroidSettings.ACTION_BLUETOOTH_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }
    }
}

private fun openWebsite(context: Context) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://quartz.timcordova.com")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: ActivityNotFoundException) {
    }
}
