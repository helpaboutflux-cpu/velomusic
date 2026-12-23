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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
 * What a Canvas picture is, decided without a player (v2.11.0).
 *
 * The listener's request was exact: the moving picture belongs inside the cover image and
 * fills it, even when its edges are cut - not a wash over the whole page. So the surface is
 * always a fill-and-crop one, and only a row that really is a YouTube video has anything to
 * show: a catalogue row has no video id yet and a local file has no picture at all.
 */
object CanvasSurface {
    /** The picture is drawn to fill its box and cropped, never letterboxed. */
    const val CROP = true

    fun canLoop(track: Track?): Boolean {
        val id = track?.id ?: return false
        if (track.isLocal) return false
        if (id.isBlank() || id.contains(":")) return false
        return true
    }
}

/**
 * The muted, looping picture of the song, cropped to whatever space it is given.
 *
 * It is drawn inside the player's square cover (v2.11.0), so it is set to fill and crop:
 * a music video is 16:9 and the cover is a square, and the listener asked for the picture to
 * fill the artwork even when its edges are cut. It is drawn with its own player so the
 * song's audio never pauses, seeks or changes volume because of it; any failure simply
 * leaves the still artwork.
 *
 * The clip's own resolution follows the one 화질 설정 the rest of the app uses
 * ([StreamResolver.VideoQuality]): Wi-Fi gets the sharpest stream the video has, a metered
 * connection the standard one. A change in the settings re-resolves the clip, and the
 * connection is read again each time, so the phone moving from the house to the street
 * takes effect here too.
 */
@UnstableApi
@Composable
fun CanvasVideoLoop(
    track: Track?,
    playing: Boolean,
    modifier: Modifier = Modifier,
    /** How strong the picture is over what is behind it: 0.55 as a field, 1 inside the cover. */
    dim: Float = 0.55f
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val quality by settings.videoQuality.collectAsStateWithLifecycle()
    val id = if (CanvasSurface.canLoop(track)) track?.id else null

    // A clip already known for this song needs no request at all.
    var clip by remember(id) { mutableStateOf(id?.let { CanvasClips.lookup(it) }) }
    val uri by produceState<String?>(initialValue = clip, id, settings.canvasVideoFallback, quality) {
        value = clip
        if (value != null) return@produceState
        if (id == null) return@produceState
        if (!settings.canvasVideoFallback) return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                // The quality choice is read against this connection now, not the one the
                // app saw when it started.
                StreamResolver.refreshNetwork(context)
                // Resolve the song once; a progressive file is the one a silent background
                // loop can play with its own small decoder. The picture needs the video
                // capable answer (v2.15.9, needVideo).
                val data = StreamResolver.player(id, needVideo = true)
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

    // v2.15.8: bound to the screen. A muted looping clip used to keep decoding its video in
    // a backgrounded app (screen off, phone in a pocket) because only the song's play state
    // was read - the activity's own stop was never checked.
    val screenActive = rememberScreenActive()
    LaunchedEffect(player, playing, screenActive) {
        val p = player ?: return@LaunchedEffect
        p.volume = 0f
        val shouldPlay = playing && screenActive
        p.playWhenReady = shouldPlay
        if (shouldPlay && p.playbackState == Player.STATE_IDLE) p.prepare()
    }
    LaunchedEffect(player) {
        val p = player ?: return@LaunchedEffect
        // Poll only until the first frame is ready; once shown this loop ends instead of
        // waking the main thread every 400ms for the life of the player.
        while (shown < 1f) {
            if (p.playbackState == Player.STATE_READY) shown = 1f
            else kotlinx.coroutines.delay(400)
        }
    }

    AndroidView(
        factory = { ctx ->
            PlayerView(ctx).apply {
                useController = false
                // Fill and crop: the picture always covers the whole square, edges and all.
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                this.player = player
            }
        },
        update = { view -> view.player = player },
        modifier = modifier
            .fillMaxSize()
            .graphicsLayer { alpha = dim * ready }
    )
}

/** Where a kept Canvas clip would come from: the app's own small cache of public loops. */
fun canvasClipFor(context: Context, trackId: String): String? =
    CanvasClips.lookup(trackId) ?: runCatching {
        context.getSharedPreferences("velo_canvas", Context.MODE_PRIVATE)
            .getString("clip_" + trackId, null)
    }.getOrNull()
