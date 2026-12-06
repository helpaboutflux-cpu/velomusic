package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.delay

/**
 * The first frame of a launch.
 *
 * The mark holds for a beat over the app's own canvas, then the page unfolds under it: the
 * whole shell starts at 96.5% and eases to its size while the curtain's canvas clears and
 * the mark grows a little and fades. It is not a second screen with a timer - the home
 * screen is already composed and loading behind it - so nothing is delayed by it, and a
 * device that redraws the activity does not replay it ([IntroState]).
 */
object IntroState {
    /** Set once the curtain has played in this process. */
    var played: Boolean = false

    /** For a test or a "replay the opening" menu item; the app itself never resets it. */
    fun reset() {
        played = false
    }
}

/** The animation's own progress, 0..1, played once per launch. */
@Composable
fun rememberIntro(): Animatable<Float, androidx.compose.animation.core.AnimationVector1D> {
    val anim = remember { Animatable(if (IntroState.played) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (IntroState.played) return@LaunchedEffect
        delay(70)
        anim.animateTo(1f, tween(880, easing = FastOutSlowInEasing))
        IntroState.played = true
    }
    return anim
}

/**
 * What sits over the unfolding page: the app's canvas, clearing, and the mark.
 *
 * At progress 0 the curtain is opaque; by 0.7 the canvas has gone and only the fading mark
 * is left, so the page is never behind a grey film for the last part of the move.
 */
@Composable
fun IntroCurtain(progress: Float) {
    if (progress >= 0.999f) return
    val clear = (progress / 0.72f).coerceIn(0f, 1f)
    val markAlpha = (1f - progress / 0.85f).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxSize()
            .background(Velo.Bg.copy(alpha = 1f - clear)),
        contentAlignment = Alignment.Center
    ) {
        if (markAlpha > 0.01f) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.graphicsLayer {
                    val grow = 0.92f + 0.22f * progress
                    scaleX = grow
                    scaleY = grow
                    alpha = markAlpha
                }
            ) {
                // The icon's own shape: a dark disc holding four bars of the canvas colour.
                Box(
                    Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(Velo.Text),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        listOf(10, 20, 26, 16).forEach { h ->
                            Box(
                                Modifier
                                    .width(4.dp)
                                    .height(h.dp)
                                    .clip(CircleShape)
                                    .background(Velo.Bg)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    "VeloMusic",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 19.sp),
                    fontWeight = FontWeight.Bold,
                    color = Velo.Text
                )
            }
        }
    }
}
