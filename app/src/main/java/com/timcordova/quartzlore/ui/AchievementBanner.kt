package com.timcordova.quartzlore.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.timcordova.quartzlore.achievements.Achievement
import com.timcordova.quartzlore.graph
import kotlinx.coroutines.delay

/**
 * The unlock banner from Tim's mockup: a secondary-color pill with the achievement and what it
 * was for. It drops in from the top with a little shine, stays a few seconds, and tapping it
 * opens the share panel with the achievement on the card. Several unlocks show one after another.
 */
@Composable
fun AchievementBanner(onShare: (Achievement) -> Unit, modifier: Modifier = Modifier) {
    val center = LocalContext.current.graph.achievements
    val pending by center.pending.collectAsStateWithLifecycle()
    val current = pending.firstOrNull()
    val haptics = LocalHapticFeedback.current

    LaunchedEffect(current?.id) {
        val a = current ?: return@LaunchedEffect
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        delay(5_000)
        center.dismiss(a)
    }

    AnimatedContent(
        targetState = current,
        modifier = modifier,
        transitionSpec = {
            (slideInVertically(spring(dampingRatio = 0.62f, stiffness = 320f)) { -it * 2 } + fadeIn(tween(150)))
                .togetherWith(slideOutVertically(tween(230)) { -it * 2 } + fadeOut(tween(230)))
                .using(SizeTransform(clip = false))
        },
        contentKey = { it?.id },
        label = "achievement banner",
    ) { a ->
        if (a == null) {
            Spacer(Modifier.height(1.dp))
        } else {
            BannerCard(a) {
                center.dismiss(a)
                onShare(a)
            }
        }
    }
}

@Composable
private fun BannerCard(a: Achievement, onClick: () -> Unit) {
    val lore = LocalLore.current
    val shape = RoundedCornerShape(42.u)
    val shine = remember(a.id) { Animatable(-0.4f) }
    LaunchedEffect(a.id) {
        delay(380)
        shine.animateTo(1.4f, tween(950))
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(182.u)
            .loreShadow(shape, 22.u)
            .clip(shape)
            .background(lore.secondary)
            .drawWithContent {
                drawContent()
                // One sweep of light across the banner as it lands.
                val x = size.width * shine.value
                val band = size.width * 0.18f
                drawRect(
                    Brush.linearGradient(
                        listOf(Color.Transparent, Color.White.copy(alpha = 0.5f), Color.Transparent),
                        start = Offset(x - band, 0f),
                        end = Offset(x + band, size.height),
                    ),
                )
            }
            .border(5.u, Ink, shape)
            .bounceClick(pressedScale = 0.97f, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 40.u)) {
            Text(a.title, style = lore(66), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(
                "(${a.description})",
                style = lore(28),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
