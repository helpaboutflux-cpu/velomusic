package com.velomusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/**
 * v2.15.8: is this screen actually in front of the listener right now?
 *
 * Used to stop the loops and endless animations that are only there for something seen:
 * the player's drifting backdrop, the seek glow, the canvas clip's muted video, and the
 * paused playhead's half-second timer. Compose pauses its frame clock when the activity
 * stops, but a `delay()` loop and a muted ExoPlayer do not pause with it - they went on
 * burning CPU and decoding video while the phone was in a pocket.
 */
@Composable
fun rememberScreenActive(): Boolean {
    val owner = LocalLifecycleOwner.current
    var active by remember(owner) {
        mutableStateOf(owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, _ ->
            active = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return active
}
