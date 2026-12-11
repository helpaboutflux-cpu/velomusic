package com.velomusic.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.velomusic.app.data.Track
import com.velomusic.app.player.PlaybackManager

/**
 * The two facts a list actually draws about the player: which song, and whether it is
 * playing (v2.14.0).
 *
 * Every screen used to collect the whole [com.velomusic.app.player.PlayerState], which carries
 * the playhead - and the playhead is rewritten about once a second so the session and the
 * other device stay right. A list that only wanted "this row is the one playing" therefore
 * recomposed itself, and its whole item tree, once per second for as long as a song played;
 * on the home that is a pager of photographs and several sideways rows, on the library every
 * shelf at once. That is what "still slow while a song plays" was.
 *
 * [NowPlaying] takes only the fields that change when the screen has something new to draw, so
 * a tick of the playhead is not a recomposition. It keeps the field names the screens already
 * read (`current`, `playing`), so the call sites are a one-line change.
 */
@Immutable
data class NowPlaying(
    val current: Track?,
    val playing: Boolean
) {
    /** The row that is playing, as ids compare. */
    val id: String? get() = current?.id
}

/**
 * The player, as a list needs it.
 *
 * The state is written into a snapshot state here and read only through [derivedStateOf], so
 * the once-a-second playhead write invalidates nothing: the derived value is equal to the
 * previous one and Compose stops there.
 */
@Composable
fun rememberNowPlaying(): NowPlaying {
    val holder = remember { mutableStateOf(PlaybackManager.state.value) }
    LaunchedEffect(Unit) {
        PlaybackManager.state.collect { holder.value = it }
    }
    val now by remember {
        derivedStateOf {
            val s = holder.value
            NowPlaying(current = s.current, playing = s.playing)
        }
    }
    return now
}
