package com.timcordova.quartzlore.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.timcordova.quartzlore.R

/**
 * Sizes in Quartz Lore are written in the mockups' pixels (a 1080 x 1920 canvas), so every
 * measurement in the code can be checked against the design. [LocalScale] turns them into dp
 * for the screen the app is on.
 */
val LocalScale = staticCompositionLocalOf { 0.38f }

/** Design pixels to dp. */
val Int.u: Dp
    @Composable @ReadOnlyComposable get() = (this * LocalScale.current).dp

val Float.u: Dp
    @Composable @ReadOnlyComposable get() = (this * LocalScale.current).dp

/** Design pixels to text size. */
val Int.tu: TextUnit
    @Composable @ReadOnlyComposable get() = (this * LocalScale.current).sp

val OpenSans = FontFamily(
    Font(R.font.open_sans_400, FontWeight.Normal),
    Font(R.font.open_sans_600, FontWeight.SemiBold),
    Font(R.font.open_sans_700, FontWeight.Bold),
    Font(R.font.open_sans_800, FontWeight.ExtraBold),
)

val Ink = Color(0xFF000000)
val Paper = Color(0xFFFFFFFF)

@Immutable
data class LoreColors(
    val primary: Color,
    val secondary: Color,
    val shadows: Boolean,
)

val LocalLore = compositionLocalOf { LoreColors(Color(0xFFFBC134), Color(0xFFFF0A78), true) }

/** Text style in design pixels. */
@Composable
@ReadOnlyComposable
fun lore(size: Int, weight: FontWeight = FontWeight.Bold, color: Color = Ink): TextStyle = TextStyle(
    fontFamily = OpenSans,
    fontWeight = weight,
    fontSize = size.tu,
    lineHeight = (size * 1.22f).toInt().tu,
    color = color,
)
