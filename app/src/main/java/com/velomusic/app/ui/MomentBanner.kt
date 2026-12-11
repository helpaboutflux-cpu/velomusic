package com.velomusic.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.ui.theme.Velo
import kotlin.math.PI
import kotlin.math.sin

/**
 * The 나 탭's Moment banner, with the listener's own official covers flowing through it
 * (v2.6.0).
 *
 * Before, one artwork sat at the right edge of the card like a poster. Now the covers the
 * listener actually played cross the card on their own paths - each a little slower or
 * faster, each leaning to its own angle - and fade in and out at the edges, so the banner
 * reads as music moving rather than a picture of one album. The numbers and the way in stay
 * exactly where they were.
 */
@Composable
fun MomentFlowBanner(
    plays: Int,
    artists: Int,
    hours: String,
    period: String,
    covers: List<String?>,
    onOpen: () -> Unit,
    onOpenStats: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dark = Velo.isDark
    val cardLow = if (dark) Color(0xFF17151F) else Color(0xFFF7F5FB)
    Box(
        modifier
            .fillMaxWidth()
            .height(216.dp)
            .magazineCard(radius = 24.dp, fill = Velo.Surface)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            if (dark) Color(0xFF1D1A2B) else Color(0xFFEDE9F7),
                            cardLow
                        )
                    )
                )
        )
        Row(Modifier.fillMaxSize()) {
            // The covers own the left of the card and nothing is drawn over them: the words
            // moved to the right (the listener's report after v2.6.0 - the stream used to
            // run behind the title and was easy to miss). Each cover rises through the
            // column on its own sway and angle, fades in at the bottom and out at the top.
            val flow = covers.filterNotNull().distinct().take(6)
            BoxWithConstraints(
                Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.43f)
                    .clipToBounds()
            ) {
                if (flow.isNotEmpty()) {
                    val density = LocalDensity.current
                    val areaW = with(density) { maxWidth.toPx() }
                    val areaH = with(density) { maxHeight.toPx() }
                    val tilePx = with(density) { 88.dp.toPx() }
                    // The stream moves only while the card is being looked at (v2.14.2). The
                    // 나 tab is kept composed now, and this card's own phase is an endless
                    // animation: kept running behind another tab it would wake the screen
                    // every frame to draw a card nobody can see. A page away from the front
                    // holds the still arrangement the low-budget rule already draws.
                    val active = LocalTabActive.current
                    val animate = active && !VeloEffects.lite
                    val phase = if (animate) {
                        val transition = rememberInfiniteTransition(label = "momentFlow")
                        val p by transition.animateFloat(
                            initialValue = 0f,
                            targetValue = 1f,
                            animationSpec = infiniteRepeatable(
                                tween(durationMillis = 17_000, easing = LinearEasing)
                            ),
                            label = "momentPhase"
                        )
                        p
                    } else {
                        0f
                    }
                    flow.forEachIndexed { index, art ->
                        val offset = index / flow.size.toFloat()
                        val tilt = ((index * 37) % 13) - 6f
                        Box(
                            Modifier
                                .size(88.dp)
                                .graphicsLayer {
                                    // The covers still flow here; on a device without the
                                    // budget for it they hold a still arrangement instead of
                                    // invalidating the card sixty times a second (v2.13.0).
                                    val raw = (if (!animate) 0.14f + offset * 0.72f
                                    else phase + offset) % 1f
                                    val travel = 1f - raw
                                    // A gentle sway around the column's centre, never so far
                                    // that a cover is cut by the card's own edge.
                                    val sway = sin(raw * 2f * PI.toFloat() + index) *
                                        (areaW - tilePx) * 0.20f
                                    translationX = (areaW - tilePx) * 0.5f + sway
                                    translationY = (areaH + tilePx * 0.45f) * travel - tilePx * 0.45f
                                    rotationZ = tilt + (raw - 0.5f) * 14f
                                    val f = smoothEnds(raw, 0.18f)
                                    alpha = f
                                    val grow = 0.88f + 0.12f * (1f - (raw - 0.5f) * (raw - 0.5f) * 4f)
                                    scaleX = grow
                                    scaleY = grow
                                }
                                .clip(RoundedCornerShape(14.dp))
                        ) {
                            ArtImage(art, Modifier.fillMaxSize(), corner = 14.dp, iconSize = 22.dp)
                        }
                    }
                }
                // The column dissolves into the card at its right edge, so no cover is cut
                // by a straight line and the words sit on the card's own colour.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.62f to Color.Transparent,
                                0.86f to cardLow.copy(alpha = 0.72f),
                                1f to cardLow
                            )
                        )
                )
            }

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .padding(start = 2.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)
            ) {
                Text(
                    "나의 청취 통계 & Moment",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp, lineHeight = 20.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    period,
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    FlowNumber(plays.toString(), "총 재생")
                    FlowNumber(artists.toString(), "아티스트")
                    FlowNumber(hours, "시간")
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier
                            .clip(CircleShape)
                            .background(if (dark) Velo.Surface.copy(alpha = 0.18f) else Color.White)
                            .clickable(onClick = onOpen)
                            .padding(start = 12.dp, end = 7.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Moment 보기",
                            style = MaterialTheme.typography.labelMedium,
                            color = Velo.Text,
                            maxLines = 1
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted, modifier = Modifier.size(14.dp))
                    }
                    if (onOpenStats != null) {
                        Spacer(Modifier.width(7.dp))
                        Box(
                            Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(if (dark) Velo.Surface.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.86f))
                                .clickable(onClick = onOpenStats),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(VeloIcons.Chart, "통계 자세히", tint = Velo.Text, modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        }
    }
}

/** A number of the banner: the figure, then what it counts. */
@Composable
private fun FlowNumber(value: String, label: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
            color = Velo.Text,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(label, style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp), color = Velo.Muted, maxLines = 1)
    }
}

/**
 * 0 at both ends, 1 in the middle: a cover fades in as it enters the card and out as it
 * leaves, so the loop never blinks. [edge] is the share of the path the fade takes.
 */
internal fun smoothEnds(t: Float, edge: Float = 0.15f): Float {
    val e = edge.coerceIn(0.01f, 0.45f)
    val rise = (t / e).coerceIn(0f, 1f)
    val fall = ((1f - t) / e).coerceIn(0f, 1f)
    val v = minOf(rise, fall)
    return v * v * (3f - 2f * v)
}
