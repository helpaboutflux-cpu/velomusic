package com.velomusic.app.ui

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer

/** The spring Apple Music uses for sheets: soft, quick, slightly bouncy. */
val VeloSpring: SpringSpec<Float> = spring(dampingRatio = 0.82f, stiffness = 360f)

/** A snappier spring for press feedback. */
val VeloPressSpring: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = 900f)

/**
 * Adds a 0.97 press-down scale to any surface that is tapped. The scale lives in the
 * graphics layer, so it never changes layout.
 */
@Composable
fun Modifier.pressScale(onClick: () -> Unit, enabled: Boolean = true, scale: Float = 0.97f): Modifier {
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
        .clickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onClick = onClick
        )
}
