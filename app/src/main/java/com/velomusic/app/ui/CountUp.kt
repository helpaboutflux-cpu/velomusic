package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import kotlin.math.roundToLong

/**
 * The statistics screen's numbers roll up to their real value when the page opens (v2.2.0).
 *
 * [at] is the one arithmetic rule both the card and the tests use: a number on its way from
 * zero to the truth is just the truth scaled by how far the roll has come.
 */
object CountUp {

    fun at(target: Long, progress: Float): Long =
        (target.coerceAtLeast(0L) * progress.coerceIn(0f, 1f)).roundToLong()
}

/**
 * A roll that restarts whenever [key] changes - a new day chosen on the date strip, or a
 * fresh visit to the page - so the numbers count again for the numbers they now describe.
 */
@Composable
fun rememberRollProgress(key: Any?, millis: Int = 1_000): Float {
    val progress = remember { Animatable(0f) }
    LaunchedEffect(key) {
        progress.snapTo(0f)
        progress.animateTo(1f, tween(millis, easing = FastOutSlowInEasing))
    }
    return progress.value
}
