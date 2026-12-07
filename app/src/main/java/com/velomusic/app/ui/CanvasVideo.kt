package com.velomusic.app.ui

import android.content.Context
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.VeloDataSourceFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The moving picture behind the player, when the song has one to show.
 *
 * Order: a public Canvas loop if one is already known for this song, then - when the
 * listener left the switch on - the official music video, muted and looping. Nothing here
 * makes a sound: the player under it owns the audio, and this surface only carries the
 * picture the song would have had on its own page.
 *
 * Spotify's Canvas clips are not a public source: their endpoint answers only a signed-in
 * Spotify session, so a clip is used when one has been kept for the song and is otherwise
 * skipped at once. The music video is the fallback that actually exists for a YouTube song,
 * which is what this app plays.
 */
@UnstableApi
object CanvasClips {

    private val known = HashMap<String, String>()

    fun lookup(trackId: String): String? {
        if (trackId.isBlank()) return null
        return known[trackId]
    }

    fun remember(trackId: String, url: String) {
        if (trackId.isNotBlank() && url.isNotBlank()) known[trackId] = url
    }
}

/**
 * The muted, looping backdrop. Drawn with its own player so the song's audio never pauses,
 * seeks or changes volume because of it; any failure simply leaves the still artwork.
 */
@UnstableApi
@Composable
fun CanvasVideoLoop(
    track: Track?,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val id = track?.id?.takeIf { it.isNotBlank() && !it.contains(":") && !track.isLocal }

    // A clip already known for this song needs no request at all.
    var clip by remember(id) { mutableStateOf(id?.let { CanvasClips.lookup(it) }) }
    val uri by produceState<String?>(initialValue = clip, id, settings.canvasVideoFallback) {
        value = clip
        if (value != null) return@produceState
        if (id == null) return@produceState
        if (!settings.canvasVideoFallback) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                // Resolve the song once; a progressive file is the one a silent background
                // loop can play with its own small decoder.
                val data = StreamResolver.player(id)
                if (data.playable && data.progressive.any { it.url != null }) {
                    StreamResolver.videoUri(id)
                } else null
            }.getOrNull()
        }
    }
    if (uri == null) return

    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var shown by remember(uri) { mutableFloatStateOf(0f) }
    // Fades in once the first frame is ready, so the backdrop never flashes a black box.
    val ready by animateFloatAsState(
        targetValue = shown,
        animationSpec = tween(700),
        label = "canvasVideoIn"
    )

    DisposableEffect(uri) {
        val built = ExoPlayer.Builder(context)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(DefaultDataSource.Factory(context, VeloDataSourceFactory()))
            )
            .build()
            .apply {
                volume = 0f
                repeatMode = Player.REPEAT_MODE_ONE
                setMediaItem(MediaItem.fromUri(uri!!))
                playWhenReady = true
                prepare()
            }
        player = built
        onDispose {
            player = null
            runCatching { built.release() }
        }
    }

    LaunchedEffect(player, playing) {
        val p = player ?: return@LaunchedEffect
        p.volume = 0f
        p.playWhenReady = playing
        if (playing && p.playbackState == Player.STATE_IDLE) p.prepare()
    }
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        while (true) {
            val state = p.playbackState
            if (state == Player.STATE_READY) shown = 1f
            kotlinx.coroutines.delay(400)
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.player = player
            }
        },
        update = { view -> view.player = player },
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0.55f * ready }
    )
}

/** Where a kept Canvas clip would come from: the app's own small cache of public loops. */
fun canvasClipFor(context: Context, trackId: String): String? =
    CanvasClips.lookup(trackId) ?: runCatching {
        context.getSharedPreferences("velo_canvas", Context.MODE_PRIVATE)
            .getString("clip_" + trackId, null)
    }.getOrNull()
