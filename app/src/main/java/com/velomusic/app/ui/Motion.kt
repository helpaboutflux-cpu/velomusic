package com.velomusic.app.ui

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

/** The spring Apple Music uses for sheets: soft, quick, slightly bouncy. */
val VeloSpring: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 360f)

/** A snappier spring for press feedback. */
val VeloPressSpring: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 900f)

/**
 * The press of a glass card: it gives a little, and it comes back with a bounce.
 *
 * The damping is deliberately low (0.42) so the release overshoots by a few percent before
 * it settles - the elastic, "liquid glass" feel of the reference - while the down stroke
 * stays quick enough to feel like the card answered the finger, not like it is loading.
 */
val VeloGlassSpring: SpringSpec<Float> = spring(dampingRatio = 0.42f, stiffness = 640f)

/**
 * Press feedback for a card that opens a page: a bouncy scale and a sheen of light across
 * the glass on the way down, clipped to the card's own rounded shape.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Modifier.glassPress(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    scale: Float = 0.955f,
    cornerDp: Float = 18f
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val current by animateFloatAsState(
        targetValue = if (pressed && enabled) scale else 1f,
        animationSpec = VeloGlassSpring,
        label = "glassPress"
    )
    val sheen by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.9f, stiffness = 1_200f),
        label = "glassSheen"
    )
    val radiusPx = with(androidx.compose.ui.platform.LocalDensity.current) { cornerDp.dp.toPx() }
    return this
        .graphicsLayer {
            scaleX = current
            scaleY = current
        }
        .drawWithContent {
            drawContent()
            if (sheen > 0.01f) {
                val rounded = androidx.compose.ui.geometry.RoundRect(
                    0f, 0f, size.width, size.height, androidx.compose.ui.geometry.CornerRadius(radiusPx)
                )
                val path = androidx.compose.ui.graphics.Path().apply { addRoundRect(rounded) }
                clipPath(path) {
                    drawRect(
                        brush = androidx.compose.ui.graphics.Brush.linearGradient(
                            listOf(
                                androidx.compose.ui.graphics.Color.White.copy(alpha = 0.22f * sheen),
                                androidx.compose.ui.graphics.Color.Transparent,
                                androidx.compose.ui.graphics.Color.White.copy(alpha = 0.10f * sheen)
                            ),
                            start = androidx.compose.ui.geometry.Offset.Zero,
                            end = androidx.compose.ui.geometry.Offset(size.width, size.height)
                        )
                    )
                }
            }
        }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick,
            onLongClick = onLongClick
        )
}

/**
 * Adds a 0.97 press-down scale to any surface that is tapped. The scale lives in the
 * graphics layer, so it never changes layout.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.pressScale(
    onClick: () -> Unit,
    enabled: Boolean = true,
    scale: Float = 0.97f,
    onLongClick: (() -> Unit)? = null
): Modifier {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val current by animateFloatAsState(
        targetValue = if (pressed && enabled) scale else 1f,
        animationSpec = VeloPressSpring,
        label = "pressScale"
    )
    return this
        .graphicsLayer {
            scaleX = current
            scaleY = current
        }
        .then(
            if (onLongClick == null) {
                Modifier.clickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    onClick = onClick
                )
            } else {
                Modifier.combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    enabled = enabled,
                    onLongClick = onLongClick,
                    onClick = onClick
                )
            }
        )
}
