package com.timcordova.quartzlore.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser

/** Tim's icon set (24 x 24, 1.5 stroke, round caps), straight from the SVGs. */
enum class LoreGlyph(
    val strokes: List<String>,
    val fills: List<String> = emptyList(),
    val fillCircle: Boolean = false,
    val circleY: Float = 12f,
    val circleR: Float = 9.6f,
) {
    Cast(listOf(
        "M2 20.01L2.01 19.9989",
        "M15 20H20C21.1046 20 22 19.1046 22 18V6C22 4.89543 21.1046 4 20 4H4C2.89543 4 2 4.89543 2 6V7",
        "M2 16C4 16.5 5.5 18 6 20",
        "M2 12C6 12.5 9.5 16 10 20",
    )),
    Menu(listOf("M3 5H21", "M3 12H21", "M3 19H21")),
    Play(listOf(PLAY)),
    PlaySolid(listOf(PLAY), fills = listOf(PLAY)),
    Pause(listOf(PAUSE_LEFT, PAUSE_RIGHT)),
    PauseSolid(listOf(PAUSE_LEFT, PAUSE_RIGHT), fills = listOf(PAUSE_LEFT, PAUSE_RIGHT)),
    Bookmark(listOf(BOOKMARK)),
    BookmarkSolid(listOf(BOOKMARK), fills = listOf(BOOKMARK)),
    SkipPrev(listOf("M6 7V17", SKIP_PREV), fills = listOf(SKIP_PREV)),
    SkipNext(listOf("M18 7V17", SKIP_NEXT), fills = listOf(SKIP_NEXT)),
    Refresh(listOf(
        "M21.8883 13.5C21.1645 18.3113 17.013 22 12 22C6.47715 22 2 17.5228 2 12C2 6.47715 6.47715 2 12 2C16.1006 2 19.6248 4.46819 21.1679 8",
        "M17 8H21.4C21.7314 8 22 7.73137 22 7.4V3",
    ), fillCircle = true),
    Timer(listOf(
        "M9 2L15 2",
        "M12 10L12 14",
        "M12 22C16.4183 22 20 18.4183 20 14C20 9.58172 16.4183 6 12 6C7.58172 6 4 9.58172 4 14C4 18.4183 7.58172 22 12 22Z",
    ), fillCircle = true, circleY = 14f, circleR = 7.6f),
    Plus(listOf("M6 12H18", "M12 6V18")),
    Minus(listOf("M6 12H18")),
    Check(listOf("M5 13L9 17L19 7")),
}

private const val PLAY = "M6.90588 4.53682C6.50592 4.2998 6 4.58808 6 5.05299V18.947C6 19.4119 6.50592 19.7002 6.90588 19.4632L18.629 12.5162C19.0211 12.2838 19.0211 11.7162 18.629 11.4838L6.90588 4.53682Z"
private const val PAUSE_LEFT = "M6 18.4V5.6C6 5.26863 6.26863 5 6.6 5H9.4C9.73137 5 10 5.26863 10 5.6V18.4C10 18.7314 9.73137 19 9.4 19H6.6C6.26863 19 6 18.7314 6 18.4Z"
private const val PAUSE_RIGHT = "M14 18.4V5.6C14 5.26863 14.2686 5 14.6 5H17.4C17.7314 5 18 5.26863 18 5.6V18.4C18 18.7314 17.7314 19 17.4 19H14.6C14.2686 19 14 18.7314 14 18.4Z"
private const val BOOKMARK = "M5 21V5C5 3.89543 5.89543 3 7 3H17C18.1046 3 19 3.89543 19 5V21L13.0815 17.1953C12.4227 16.7717 11.5773 16.7717 10.9185 17.1953L5 21Z"
private const val SKIP_PREV = "M17.0282 5.2672C17.4217 4.95657 18 5.23682 18 5.73813V18.2619C18 18.7632 17.4217 19.0434 17.0282 18.7328L9.09651 12.4709C8.79223 12.2307 8.79223 11.7693 9.09651 11.5291L17.0282 5.2672Z"
private const val SKIP_NEXT = "M6.97179 5.2672C6.57832 4.95657 6 5.23682 6 5.73813V18.2619C6 18.7632 6.57832 19.0434 6.97179 18.7328L14.9035 12.4709C15.2078 12.2307 15.2078 11.7693 14.9035 11.5291L6.97179 5.2672Z"

private val parsed = HashMap<String, Path>()
private fun path(d: String): Path = parsed.getOrPut(d) { PathParser().parsePathString(d).toPath() }

/**
 * Draws a glyph. [fill] colors the glyph's closed shapes (the pink inside the skip buttons, the
 * solid bookmark); [mirror] flips it, which turns the forward arrow into the back arrow.
 */
@Composable
fun Glyph(
    glyph: LoreGlyph,
    modifier: Modifier = Modifier,
    color: Color = Ink,
    fill: Color? = null,
    mirror: Boolean = false,
    strokeWidth: Float = 1.5f,
) {
    val strokes = remember(glyph) { glyph.strokes.map(::path) }
    val fills = remember(glyph) { glyph.fills.map(::path) }
    Canvas(modifier) {
        withTransform({
            if (mirror) scale(-1f, 1f, pivot = center)
            scale(size.width / 24f, size.height / 24f, pivot = Offset.Zero)
        }) {
            if (glyph.fillCircle && fill != null) drawCircle(fill, radius = glyph.circleR, center = Offset(12f, glyph.circleY))
            val fillColor = fill ?: color
            fills.forEach { drawPath(it, fillColor, style = Fill) }
            val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round, join = StrokeJoin.Round)
            strokes.forEach { drawPath(it, color, style = stroke) }
        }
    }
}
