package com.velomusic.app.moment

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.ui.theme.Velo

/**
 * The shelf the Moment album covers stand on, as a real glass plank (v2.7.0).
 *
 * The listener asked for a glass bookshelf instead of the painted board: a translucent
 * slab with a lit top edge, a thicker front face below it, two brackets at the ends and a
 * cool sheen across the surface. Light comes through it, so the card behind is faintly
 * visible in the glass, and the month of each album is printed on the front face the way it
 * was on the old board.
 *
 * Drawn with a Canvas rather than stacked boxes: one pass, the same shape in both themes,
 * and no seams between the layers of a translucent surface.
 */
@Composable
fun GlassShelfBoard(
    labels: List<String>,
    slots: Int,
    modifier: Modifier = Modifier
) {
    val dark = Velo.isDark
    val boardHeight = 38.dp
    Box(modifier.fillMaxWidth().height(boardHeight)) {
        Canvas(Modifier.fillMaxSize().padding(horizontal = 2.dp)) {
            val w = size.width
            val h = size.height
            val radius = 7.dp.toPx()
            val frontTop = h * 0.56f
            val edge = 1.6.dp.toPx()

            // The shadow the plank casts on the page under it.
            drawRoundRect(
                color = Color.Black.copy(alpha = if (dark) 0.40f else 0.10f),
                topLeft = Offset(2.dp.toPx(), frontTop),
                size = Size(w - 4.dp.toPx(), h - frontTop),
                cornerRadius = CornerRadius(radius, radius)
            )

            // The glass itself: bright at the lit top edge, cooling toward the front face.
            drawRoundRect(
                brush = Brush.verticalGradient(
                    0f to (if (dark) Color(0xFF69708A).copy(alpha = 0.44f) else Color(0xFFCDD6E6).copy(alpha = 0.62f)),
                    0.34f to (if (dark) Color(0xFF3A3F55).copy(alpha = 0.34f) else Color(0xFFE9EEF7).copy(alpha = 0.52f)),
                    frontTop / h to (if (dark) Color(0xFF232634).copy(alpha = 0.72f) else Color(0xFFD7DCE8).copy(alpha = 0.56f)),
                    1f to (if (dark) Color(0xFF16181F).copy(alpha = 0.82f) else Color(0xFFBFC5D4).copy(alpha = 0.46f))
                ),
                size = Size(w, h),
                cornerRadius = CornerRadius(radius, radius)
            )

            // The lit top edge: the one line that says glass rather than plastic.
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    listOf(
                        Color.White.copy(alpha = if (dark) 0.22f else 0.55f),
                        Color.White.copy(alpha = if (dark) 0.55f else 0.95f),
                        Color.White.copy(alpha = if (dark) 0.26f else 0.62f)
                    )
                ),
                topLeft = Offset(4.dp.toPx(), edge * 0.6f),
                size = Size(w - 8.dp.toPx(), edge),
                cornerRadius = CornerRadius(edge / 2f, edge / 2f)
            )

            // The bevel where the top surface turns into the front face.
            drawRect(
                color = Color.White.copy(alpha = if (dark) 0.10f else 0.42f),
                topLeft = Offset(3.dp.toPx(), frontTop),
                size = Size(w - 6.dp.toPx(), 1.dp.toPx())
            )

            // A cool sheen sliding across the surface, strongest at the left.
            drawRoundRect(
                brush = Brush.horizontalGradient(
                    0f to Color.White.copy(alpha = if (dark) 0.10f else 0.34f),
                    0.36f to Color.White.copy(alpha = 0.02f),
                    1f to Color.Transparent
                ),
                topLeft = Offset(radius, edge * 1.2f),
                size = Size(w - radius * 2f, frontTop - edge),
                cornerRadius = CornerRadius(radius * 0.5f, radius * 0.5f)
            )

            // The two brackets that hold the plank up, one at each end.
            val bracketW = 4.dp.toPx()
            listOf(0f, w - bracketW).forEach { x ->
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        0f to Color.White.copy(alpha = if (dark) 0.34f else 0.85f),
                        0.5f to Color.White.copy(alpha = if (dark) 0.10f else 0.28f),
                        1f to Color.Transparent
                    ),
                    topLeft = Offset(x, 2.dp.toPx()),
                    size = Size(bracketW, h - 2.dp.toPx()),
                    cornerRadius = CornerRadius(bracketW / 2f, bracketW / 2f)
                )
            }
            // The small shadow the glass throws on its own bracket ends.
            listOf(0f, w - bracketW - 2.dp.toPx()).forEach { x ->
                drawRoundRect(
                    color = Color.Black.copy(alpha = if (dark) 0.30f else 0.10f),
                    topLeft = Offset(x, frontTop),
                    size = Size(bracketW + 2.dp.toPx(), h - frontTop),
                    cornerRadius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
                )
            }
        }
        // The month of each album, printed on the front face behind the glint.
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(17.dp)
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            labels.forEach { label ->
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.5.sp,
                    color = if (dark) Color(0xFFD9DDE8) else Color(0xFF4E5260),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.weight(1f)
                )
            }
            repeat((slots - labels.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * The faint mirror of a cover on the glass under it (v2.7.0).
 *
 * A short, heavily faded copy of the same art, flipped and clipped: enough to make the
 * plank read as a reflecting surface, not enough to compete with the row above it.
 */
@Composable
fun CoverReflection(art: String?, modifier: Modifier = Modifier) {
    if (art.isNullOrBlank()) return
    Box(modifier.fillMaxWidth().height(12.dp)) {
        com.velomusic.app.ui.ArtImage(
            art,
            Modifier
                .fillMaxSize()
                .padding(horizontal = 1.dp)
                .flipVertical(if (Velo.isDark) 0.20f else 0.14f),
            corner = 7.dp,
            iconSize = 0.dp
        )
    }
}

/** A flipped, faded layer: the cover's own reflection. */
private fun Modifier.flipVertical(alpha: Float): Modifier = this.graphicsLayer {
    scaleY = -1f
    this.alpha = alpha
    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 0f)
}
