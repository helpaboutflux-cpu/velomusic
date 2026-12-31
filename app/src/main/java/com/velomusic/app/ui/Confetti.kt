package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.theme.Velo
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/**
 * The burst that answers a follow (v2.7.0).
 *
 * The listener asked for a celebration when they follow an artist. It is drawn, not a GIF:
 * forty small papers leave the follow key, each on its own angle and speed, turning as they
 * fall and fading out. [trigger] counts the celebrations - a new number plays the burst once
 * - so a second follow while the first is still falling starts again instead of being
 * swallowed.
 */
@Composable
fun ConfettiBurst(trigger: Int, modifier: Modifier = Modifier) {
    if (trigger <= 0) return
    val progress = remember(trigger) { Animatable(0f) }
    LaunchedEffect(trigger) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(durationMillis = 1_500, easing = LinearEasing))
    }
    val papers = remember(trigger) {
        val random = Random(trigger * 7919L)
        List(42) { index ->
            Paper(
                angle = (-150f + random.nextFloat() * 120f) * PI.toFloat() / 180f,
                speed = 0.55f + random.nextFloat() * 0.75f,
                spin = (random.nextFloat() - 0.5f) * 900f,
                size = 5f + random.nextFloat() * 7f,
                color = CONFETTI_COLORS[index % CONFETTI_COLORS.size],
                drift = (random.nextFloat() - 0.5f) * 90f,
                delay = random.nextFloat() * 0.18f
            )
        }
    }
    Canvas(modifier.fillMaxSize()) {
        val t = progress.value
        if (t <= 0f || t >= 1f) return@Canvas
        val origin = Offset(size.width / 2f, size.height * 0.62f)
        val travel = size.height * 0.85f
        papers.forEach { paper ->
            val local = ((t - paper.delay) / (1f - paper.delay)).coerceIn(0f, 1f)
            if (local <= 0f) return@forEach
            val distance = travel * paper.speed * local
            // A parabola: the paper leaves upward, slows, and falls back.
            val x = origin.x + sin(paper.angle) * distance + paper.drift * local * local
            val y = origin.y - cos(paper.angle) * distance + travel * 1.35f * local * local
            val alpha = (1f - local * local).coerceIn(0f, 1f)
            val paperSize = paper.size.dp.toPx()
            rotate(paper.spin * local, pivot = Offset(x, y)) {
                drawRect(
                    color = paper.color.copy(alpha = alpha),
                    topLeft = Offset(x - paperSize / 2f, y - paperSize / 2f),
                    size = Size(paperSize, paperSize * 0.62f)
                )
            }
        }
    }
}

private data class Paper(
    val angle: Float,
    val speed: Float,
    val spin: Float,
    val size: Float,
    val color: Color,
    val drift: Float,
    val delay: Float
)

private val CONFETTI_COLORS = listOf(
    Color(0xFF8465EC),
    Color(0xFF54D6C0),
    Color(0xFFFFC65C),
    Color(0xFFFF7A93),
    Color(0xFF7FB2FF),
    Color(0xFFFDFCF9)
)

/**
 * The line under the follow key: how long the listener has been a fan.
 *
 * A bar fills toward the next hundred days - day 30 is 30%, day 100 is full, and the count
 * starts again on the next hundred - so the counter has something to look at on a page the
 * listener visits often. A follow with no recorded date says only that they are a fan; no
 * number is invented.
 *
 * v2.15.23: the filled bar takes the page's own [accent] (the colour picked from the artist's
 * picture, or the neutral ink) instead of the app-wide `Velo.Accent`. That app accent carries
 * the listener's profile colour, which is violet in the light theme - the dot left violet on
 * the artist page after v2.15.22 had removed every other violet point.
 */
@Composable
fun FanDaysBar(days: Int, modifier: Modifier = Modifier, accent: Color = Velo.Text) {
    val inHundred = if (days <= 0) 0 else if (days % 100 == 0) 100 else days % 100
    val progress = (inHundred / 100f).coerceIn(0.04f, 1f)
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface.copy(alpha = 0.72f))
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            followDaysLabel(days),
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            maxLines = 1
        )
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .weight(1f)
                .height(4.dp)
                .clip(CircleShape)
                .background(Velo.wash(0.10f))
        ) {
            Box(
                Modifier
                    .fillMaxWidth(progress)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(accent)
            )
        }
    }
}
