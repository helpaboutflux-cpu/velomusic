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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
    Box(
        modifier
            .fillMaxWidth()
            .height(210.dp)
            .magazineCard(radius = 24.dp, fill = Velo.Surface)
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(
                            if (dark) Color(0xFF1D1A2B) else Color(0xFFEDE9F7),
                            if (dark) Color(0xFF17151F) else Color(0xFFF7F5FB)
                        )
                    )
                )
        )
        // The covers, crossing the card's right half. A cover starts below the lower edge,
        // rises to the top-right and is gone; the next one follows on the same path a beat
        // later, so there is always artwork in motion, never a gap.
        val flow = covers.filterNotNull().distinct().take(6)
        if (flow.isNotEmpty()) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .width(230.dp)
                    .align(Alignment.CenterEnd)
            ) {
                val transition = rememberInfiniteTransition(label = "momentFlow")
                val phase by transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        tween(durationMillis = 16_000, easing = LinearEasing)
                    ),
                    label = "momentPhase"
                )
                flow.forEachIndexed { index, art ->
                    // Every cover owns a slice of the loop; its own sway and angle come from
                    // its index, so no two move alike.
                    val offset = index / flow.size.toFloat()
                    val tilt = ((index * 37) % 13) - 6f
                    val drift = 8f + ((index * 29) % 17)
                    Box(
                        Modifier
                            .size(86.dp)
                            .graphicsLayer {
                                val raw = (phase + offset) % 1f
                                val travel = 1f - raw
                                // The path: from under the lower edge up to the right edge.
                                val x = size.width * 0.32f +
                                    (travel - 0.5f) * (size.height * 0.55f) +
                                    sin(raw * 2f * PI.toFloat() + index) * drift
                                val y = size.height * 0.2f + travel * size.height * 1.05f
                                translationX = x - size.width / 2f
                                translationY = y - size.height / 2f
                                rotationZ = tilt + (raw - 0.5f) * 16f
                                val fadeIn = smoothEnds(raw, 0.16f)
                                alpha = fadeIn
                                val grow = 0.86f + 0.14f * (1f - (raw - 0.5f) * (raw - 0.5f) * 4f)
                                scaleX = grow
                                scaleY = grow
                            }
                            .clip(RoundedCornerShape(14.dp))
                    ) {
                        ArtImage(
                            art,
                            Modifier.fillMaxSize(),
                            corner = 14.dp,
                            iconSize = 22.dp
                        )
                    }
                }
                // The card's own colour comes back over the outer edges, so no cover is ever
                // cut by a hard line at the card's border.
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0f to (if (dark) Color(0xFF191722) else Color(0xFFF2EFFA)),
                                0.45f to Color.Transparent,
                                1f to Color.Transparent
                            )
                        )
                )
            }
        }
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 16.dp)
        ) {
            Text(
                "나의 청취 통계 & Moment",
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            Text(period, style = MaterialTheme.typography.labelMedium, color = Velo.Muted)
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                FlowNumber(plays.toString(), "총 재생 곡 수")
                FlowNumber(artists.toString(), "아티스트")
                FlowNumber(hours, "총 감상 시간(시간)")
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier
                        .clip(CircleShape)
                        .background(Velo.Surface.copy(alpha = if (dark) 0.14f else 0.92f))
                        .clickable(onClick = onOpen)
                        .padding(start = 14.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Moment 다시 보기", style = MaterialTheme.typography.labelLarge, color = Velo.Text)
                    Spacer(Modifier.width(4.dp))
                    Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted, modifier = Modifier.size(15.dp))
                }
                if (onOpenStats != null) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "통계 자세히",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Text.copy(alpha = 0.8f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface.copy(alpha = if (dark) 0.10f else 0.7f))
                            .clickable(onClick = onOpenStats)
                            .padding(horizontal = 12.dp, vertical = 9.dp)
                    )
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
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
            color = Velo.Text,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted, maxLines = 1)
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
