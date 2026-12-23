package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** The spring Apple Music uses for sheets: soft, quick, slightly bouncy. */
val VeloSpring: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 360f)

/**
 * v1.1.0: press feedback is a short 130ms scale, not a spring. The Lite app keeps only plain
 * fades and this one quiet press answer - no overshoot, no bounce, no extra work after the
 * finger lifts.
 */
val VeloPressSpring: androidx.compose.animation.core.AnimationSpec<Float> = tween(130)

/**
 * The water-flow settle curve, cubic-bezier(0.2, 0, 0, 1): a soft start and a long
 * decelerating tail (v2.15.1). The home's own rise uses the same curve; the pages and
 * feedback added in v2.15 use it too so their entrances share the app's feel.
 */
val FlowSettleEase: Easing = Easing { WaterFlow.cubicBezier(0.2f, 0f, 0f, 1f, it) }

/**
 * A staggered entrance (v2.15.1): the element fades up from [travelDp] below on the
 * water-flow settle curve, a little later for each [index]. [key] restarts the move when
 * the content it belongs to changes (another profile, another album).
 */
@Composable
fun Modifier.riseIn(
    index: Int = 0,
    key: Any? = Unit,
    travelDp: Float = 22f,
    startScale: Float = 1f,
    delayStepMs: Long = 55L,
    durationMs: Int = 540
): Modifier {
    val anim = remember(key) { Animatable(0f) }
    LaunchedEffect(key) {
        anim.snapTo(0f)
        delay(index.coerceIn(0, 10) * delayStepMs)
        anim.animateTo(1f, tween(durationMs, easing = FlowSettleEase))
    }
    return this.graphicsLayer {
        val p = anim.value
        alpha = p
        translationY = (1f - p) * travelDp.dp.toPx()
        if (startScale != 1f) {
            val s = startScale + (1f - startScale) * p
            scaleX = s
            scaleY = s
        }
    }
}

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
 * A tap surface that never mistakes a scroll for a tap (v2.15.5).
 *
 * The rows that used a bare `detectTapGestures` inside the scrolling lists started
 * playing a song or opened a page when the finger was only scrolling past: the gesture
 * belongs to the list, and a tap is only a tap when the finger stayed inside the touch
 * slop. [combinedClickable] gives exactly that - the platform's own slop and consumption
 * rules - and adds the long-press only when one was asked for.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun Modifier.tapOrLongPress(
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
): Modifier = if (onLongClick != null) {
    this.combinedClickable(onClick = onClick, onLongClick = onLongClick)
} else {
    this.clickable(onClick = onClick)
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
