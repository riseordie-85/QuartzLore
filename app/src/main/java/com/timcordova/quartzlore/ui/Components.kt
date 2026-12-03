package com.timcordova.quartzlore.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Every tappable thing in Quartz Lore squishes a little under the finger and springs back. */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.bounceClick(
    pressedScale: Float = 0.93f,
    enabled: Boolean = true,
    role: Role = Role.Button,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed) pressedScale else 1f,
        spring(dampingRatio = 0.45f, stiffness = Spring.StiffnessMediumLow),
        label = "press",
    )
    this
        .graphicsLayer { scaleX = scale; scaleY = scale }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            role = role,
            onLongClick = onLongClick,
            onClick = onClick,
        )
}

/** The universal drop shadow, which the Dropshadow setting turns on and off everywhere at once. */
fun Modifier.loreShadow(shape: Shape, elevation: Dp, glow: Color? = null): Modifier = composed {
    val lore = LocalLore.current
    val e by animateDpAsState(if (lore.shadows) elevation else 0.dp, label = "shadow")
    if (e.value <= 0.01f) this
    else this.shadow(e, shape, clip = false, ambientColor = glow ?: Ink, spotColor = glow ?: Ink)
}

/** The dotted line between rows. */
@Composable
fun DottedDivider(modifier: Modifier = Modifier, color: Color = Ink) {
    val gap = 24.6f.let { (it * LocalScale.current) }
    val radius = 2.4f * LocalScale.current
    Canvas(modifier.fillMaxWidth().height(5.u)) {
        val step = gap * density
        val r = radius * density
        val count = ((size.width - 2 * r) / step).toInt()
        if (count <= 0) return@Canvas
        val spread = (size.width - 2 * r) / count
        for (i in 0..count) drawCircle(color, r, Offset(r + i * spread, size.height / 2))
    }
}

/** The solid line between settings sections. */
@Composable
fun ThickDivider(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(5.u).background(Ink))
}

/** On/off switch from the mockup: black pill, "On" text, primary knob. */
@Composable
fun LoreToggle(on: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    val lore = LocalLore.current
    val knobX by animateDpAsState(
        if (on) 150.u else 6.u,
        spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium),
        label = "knob",
    )
    val fill by animateColorAsState(if (on) Ink else Paper, label = "toggle")
    val knob by animateColorAsState(if (on) lore.primary else Ink, label = "knob color")
    Box(
        modifier
            .size(222.u, 74.u)
            .clip(CircleShape)
            .background(fill)
            .border(4.u, Ink, CircleShape)
            .bounceClick(role = Role.Switch) { onChange(!on) },
    ) {
        Text(
            if (on) "On" else "Off",
            style = lore(44, FontWeight.Bold, if (on) Paper else Ink),
            modifier = Modifier.align(Alignment.CenterStart).padding(start = if (on) 40.u else 104.u),
        )
        Box(
            Modifier
                .offset(x = knobX)
                .align(Alignment.CenterStart)
                .size(62.u)
                .clip(CircleShape)
                .background(knob),
        )
    }
}

/** An outlined choice pill; black when chosen. */
@Composable
fun ChoicePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Int = 158,
    enabled: Boolean = true,
) {
    val fill by animateColorAsState(if (selected) Ink else Paper, label = "pill")
    val ink by animateColorAsState(if (selected) Paper else Ink, label = "pill text")
    Box(
        modifier
            .size(width.u, 72.u)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .clip(CircleShape)
            .background(fill)
            .border(4.u, Ink, CircleShape)
            .bounceClick(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = lore(44, FontWeight.Normal, ink), maxLines = 1, textAlign = TextAlign.Center)
    }
}

/** A solid pill button: "Choose", "Quartz Website". */
@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fill: Color = Ink,
    textColor: Color = Paper,
    bold: Boolean = false,
    outlined: Boolean = false,
    radius: Int? = null,
) {
    val shape = radius?.let { RoundedCornerShape(it.u) } ?: CircleShape
    Box(
        modifier
            .loreShadow(shape, if (outlined) 6.u else 0.dp)
            .clip(shape)
            .background(fill)
            .then(if (outlined) Modifier.border(4.5f.u, Ink, shape) else Modifier)
            .bounceClick(onClick = onClick)
            .padding(horizontal = 36.u),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = lore(44, if (bold) FontWeight.Bold else FontWeight.Normal, textColor), maxLines = 1)
    }
}

/** Two tabs in one bar: the chosen side is a colored pill that slides between them. */
@Composable
fun TabPair(
    left: String,
    right: String,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    position: Float = selected.toFloat(),
) {
    val lore = LocalLore.current
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(106.u)
            .loreShadow(RoundedCornerShape(34.u), 10.u)
            .clip(RoundedCornerShape(34.u))
            .background(Ink)
            .padding(horizontal = 17.u, vertical = 12.u),
    ) {
        val half = maxWidth / 2
        Box(
            Modifier
                .graphicsLayer { translationX = position * (half.toPx() + 0f) }
                .size(half, maxHeight)
                .clip(RoundedCornerShape(24.u))
                .background(lore.secondary),
        )
        listOf(left, right).forEachIndexed { i, label ->
            val near = 1f - kotlin.math.abs(position - i).coerceIn(0f, 1f)
            val color = androidx.compose.ui.graphics.lerp(Paper, Ink, near)
            Box(
                Modifier
                    .offset(x = half * i)
                    .size(half, maxHeight)
                    .bounceClick(pressedScale = 0.96f) { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = lore(44, FontWeight.Bold, color))
            }
        }
    }
}
