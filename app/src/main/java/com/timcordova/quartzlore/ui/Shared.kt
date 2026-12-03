@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.timcordova.quartzlore.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.timcordova.quartzlore.data.Book
import com.timcordova.quartzlore.data.Level
import com.timcordova.quartzlore.library.rememberCover

// ---- Shared element plumbing ------------------------------------------------------------------

val LocalSharedScope = staticCompositionLocalOf<SharedTransitionScope?> { null }
val LocalScreenScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }

/** Lets a cover fly between screens: the same [key] on both screens makes it one element. */
@Composable
fun Modifier.sharedCover(key: String): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val screen = LocalScreenScope.current ?: return this
    return with(shared) { this@sharedCover.sharedElement(rememberSharedContentState(key), screen) }
}

@Composable
fun ProvideScreenScope(scope: AnimatedVisibilityScope, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalScreenScope provides scope, content = content)
}

// ---- Covers -----------------------------------------------------------------------------------

/** A book's cover, or a designed stand-in when it has none. */
@Composable
fun CoverImage(book: Book, sizePx: Int, modifier: Modifier = Modifier, shape: Shape = RoundedCornerShape(38.u)) {
    val image = rememberCover(book.coverPath, sizePx)
    val lore = LocalLore.current
    Box(modifier.clip(shape).background(Ink)) {
        if (image != null) {
            Image(image, book.title, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, filterQuality = FilterQuality.Medium)
        } else {
            Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Center) {
                Text(
                    book.title,
                    style = lore(56, FontWeight.ExtraBold, lore.primary),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.author.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(book.author, style = lore(30, FontWeight.Bold, Paper), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** The blurred cover behind everything. [gray] for the black outer background. */
@Composable
fun Backdrop(coverPath: String?, blur: Level, opacity: Level, gray: Boolean, modifier: Modifier = Modifier) {
    val radius = when (blur) {
        Level.Off -> 0.dp
        Level.Some -> 10.dp
        Level.More -> 24.dp
        Level.Most -> 44.dp
    }
    val alpha = when (opacity) {
        Level.Off -> 1f
        Level.Some -> 0.7f
        Level.More -> 0.48f
        Level.Most -> 0.3f
    }
    val shownAlpha by animateFloatAsState(alpha * (if (gray) 0.55f else 1f), tween(500), label = "backdrop")
    val filter = remember(gray) {
        if (!gray) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }
    Crossfade(coverPath, animationSpec = tween(700), label = "backdrop", modifier = modifier) { path ->
        // A small decode plus blur looks the same as blurring the full cover, for far less work.
        val image = rememberCover(path, if (blur == Level.Off) 900 else 320)
        if (image != null) {
            Image(
                image,
                null,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { this.alpha = shownAlpha }
                    .blur(radius, BlurredEdgeTreatment.Rectangle),
                contentScale = ContentScale.Crop,
                colorFilter = filter,
                filterQuality = FilterQuality.High,
            )
        }
    }
}

// ---- Header -----------------------------------------------------------------------------------

/** The black bar on every screen: Quartz Lore, cast and menu. The menu lines fold into an X when open. */
@Composable
fun Header(menuOpen: Boolean, onTitle: () -> Unit, onCast: () -> Unit, onMenu: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .height(114.u)
            .loreShadow(RoundedCornerShape(38.u), 14.u)
            .clip(RoundedCornerShape(38.u))
            .background(Ink)
            .padding(start = 50.u, end = 34.u),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("Quartz ") }
                withStyle(SpanStyle(fontWeight = FontWeight.Normal)) { append("Lore") }
            },
            style = lore(46, FontWeight.Normal, Paper),
            modifier = Modifier.bounceClick(pressedScale = 0.97f, onClick = onTitle),
        )
        Spacer(Modifier.weight(1f))
        Glyph(
            LoreGlyph.Cast,
            Modifier
                .size(80.u)
                .bounceClick(onClick = onCast)
                .semantics { contentDescription = "Audio output" }
                .padding(6.u),
            color = Paper,
        )
        Spacer(Modifier.width(26.u))
        MenuGlyph(
            open = menuOpen,
            modifier = Modifier
                .size(80.u)
                .bounceClick(onClick = onMenu)
                .semantics { contentDescription = if (menuOpen) "Close menu" else "Bookmarks and settings" }
                .padding(6.u),
        )
    }
}

@Composable
private fun MenuGlyph(open: Boolean, modifier: Modifier) {
    val t by animateFloatAsState(
        if (open) 1f else 0f,
        spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow),
        label = "menu",
    )
    Canvas(modifier) {
        val s = size.width / 24f
        val stroke = 1.5f * s
        fun line(a: Offset, b: Offset, alpha: Float = 1f) =
            drawLine(Paper.copy(alpha = alpha), a * s, b * s, stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        fun mix(a: Offset, b: Offset) = Offset(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t)
        line(mix(Offset(3f, 5f), Offset(5f, 5f)), mix(Offset(21f, 5f), Offset(19f, 19f)))
        line(Offset(3f + 9f * t, 12f), Offset(21f - 9f * t, 12f), (1f - t).coerceIn(0f, 1f))
        line(mix(Offset(3f, 19f), Offset(5f, 19f)), mix(Offset(21f, 19f), Offset(19f, 5f)))
    }
}

// ---- Scrub bar --------------------------------------------------------------------------------

/**
 * The chapter timeline. Drag or tap to move; [onScrub] reports the spot under the finger while
 * dragging (null when let go) so the times above can follow along.
 */
@Composable
fun ScrubBar(
    fraction: Float,
    onSeek: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onScrub: (Float?) -> Unit = {},
    trackHeight: Dp,
    outline: Dp,
    thumbSize: Dp,
    outlineColor: Color = Ink,
    emptyColor: Color = Ink,
    filledColor: Color,
    thumbColor: Color,
    thumbStroke: Color = Ink,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrub)
    val shown = (drag ?: fraction).coerceIn(0f, 1f)
    val grow by animateFloatAsState(
        if (drag != null) 1.28f else 1f,
        spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium),
        label = "thumb",
    )
    Canvas(
        modifier
            .height(thumbSize)
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                setProgress { seek(it); true }
            }
            .pointerInput(Unit) {
                detectTapGestures { seek((it.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { drag = (it.x / size.width).coerceIn(0f, 1f); scrub(drag) },
                    onDragEnd = { drag?.let { seek(it) }; drag = null; scrub(null) },
                    onDragCancel = { drag = null; scrub(null) },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        drag = (change.position.x / size.width).coerceIn(0f, 1f)
                        scrub(drag)
                    },
                )
            },
    ) {
        val h = trackHeight.toPx()
        val o = outline.toPx()
        val top = (size.height - h) / 2
        drawRoundRect(outlineColor, Offset(0f, top), Size(size.width, h), CornerRadius(h / 2))
        val innerH = h - 2 * o
        val innerW = size.width - 2 * o
        drawRoundRect(emptyColor, Offset(o, top + o), Size(innerW, innerH), CornerRadius(innerH / 2))
        if (shown > 0f) {
            drawRoundRect(filledColor, Offset(o, top + o), Size((innerW * shown).coerceAtLeast(innerH), innerH), CornerRadius(innerH / 2))
        }
        val radius = thumbSize.toPx() / 2 / 1.28f * grow
        val cx = size.width * shown
        drawCircle(thumbColor, radius, Offset(cx, size.height / 2))
        drawCircle(thumbStroke, radius - o / 2, Offset(cx, size.height / 2), style = Stroke(o))
    }
}

// ---- Play button ------------------------------------------------------------------------------

/** Black circle with the play / pause glyph popping between states. */
@Composable
fun PlayPauseButton(
    playing: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp,
    glyphSize: Dp,
    solid: Boolean = false,
) {
    Box(
        modifier
            .size(size)
            .loreShadow(CircleShape, 16.u)
            .clip(CircleShape)
            .background(Ink)
            .bounceClick(pressedScale = 0.9f, onClick = onClick)
            .semantics { contentDescription = if (playing) "Pause" else "Play" },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = playing,
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(spring(dampingRatio = 0.5f, stiffness = Spring.StiffnessMedium), initialScale = 0.4f))
                    .togetherWith(fadeOut(tween(120)) + scaleOut(tween(160), targetScale = 0.4f))
            },
            label = "play",
        ) { isPlaying ->
            val glyph = when {
                isPlaying && solid -> LoreGlyph.PauseSolid
                isPlaying -> LoreGlyph.Pause
                solid -> LoreGlyph.PlaySolid
                else -> LoreGlyph.Play
            }
            // The play triangle sits a touch right of center so it looks centered.
            Glyph(
                glyph,
                Modifier.size(glyphSize).graphicsLayer { translationX = if (isPlaying) 0f else glyphSize.toPx() * 0.04f },
                color = Paper,
            )
        }
    }
}

/** Centered text that stays one line. */
@Composable
fun OneLine(text: String, size: Int, weight: FontWeight = FontWeight.Bold, color: Color = Ink, modifier: Modifier = Modifier, align: TextAlign? = null) {
    Text(text, style = lore(size, weight, color), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = modifier, textAlign = align)
}
