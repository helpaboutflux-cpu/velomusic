package dev.lelonio.square.backend.velo

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import dev.lelonio.square.backend.PlaybackHost
import dev.lelonio.square.velo.VeloUris
import dev.lelonio.square.velo.data.OfficialSources
import dev.lelonio.square.velo.data.SettingsStore
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.net.InnerTube
import dev.lelonio.square.velo.player.StreamResolver
import dev.lelonio.square.velo.player.TrackGap
import dev.lelonio.square.velo.player.VeloDataSourceFactory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.IOException

/**
 * Builds the Media3 player the Velo pipeline plays through.
 *
 * The data source is VeloMusic v2.15.13's own pipeline, unchanged:
 * [VeloDataSourceFactory] → `VeloDataSource` → `StreamResolver.resolveBlocking`
 * (`itag 251` Opus first, AAC 141/140 fallbacks, five InnerTube clients + NewPipe
 * fallback, User-Agent-bound retries) → `ChunkedStreamDataSource` 1 MiB sequential
 * range reads so a dropped long response never cuts a song short.
 *
 * On top of it this factory adds:
 *  - `velo://resolve/...` lookups for store rows whose official upload was not
 *    matched during search (VeloMusic's `OfficialSources.resolve` with
 *    `InnerTube.officialSongSearch`), run once on the loading thread and remembered;
 *  - the `TrackGap` rest before the next song's first sound (volume 0 →
 *    playWhenReady=false → seek 0:00 → wait the chosen seconds → play from 0:00);
 *  - a warm-up of the next item's stream while the current one plays.
 */
@OptIn(UnstableApi::class)
object VeloPlayerFactory {

    private const val TAG = "VeloPlayer"

    fun create(host: PlaybackHost, app: Context): Player {
        val context = host.context
        val dataSources = ResolvingDataSource.Factory(VeloDataSourceFactory()) { spec ->
            resolveSpec(spec, app)
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 30_000,
                /* maxBufferMs = */ 60_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_500,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val exo = ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources))
            .setLoadControl(loadControl)
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setLooper(host.looper)
            .build()

        installGapAndPrefetch(exo, app)
        return exo
    }

    /** Rewrites a `velo://resolve/...` address to the audio stream of its official upload. */
    private fun resolveSpec(spec: DataSpec, app: Context): DataSpec {
        val uri = spec.uri
        if (uri.scheme != "velo" || uri.host != "resolve") return spec
        val raw = uri.toString()
        val track = VeloUris.decodeTrack(raw)
            ?: throw IOException("곡 정보를 읽지 못했습니다: $raw")
        val videoId = resolveVideoId(track)
            ?: throw IOException("유튜브에서 이 곡의 공식 음원을 찾지 못했습니다: ${track.title} - ${track.artist}")
        return spec.buildUpon().setUri(Uri.parse(VeloUris.audio(videoId))).build()
    }

    /** VeloMusic's officialFor(): remembered map → iTunes match → official catalogue search. */
    private fun resolveVideoId(track: Track): String? {
        OfficialSources.entryFor(track)?.let { return it.videoId }
        if (OfficialSources.isOfficial(track)) {
            OfficialSources.remember(track)
            return track.id.takeIf { it.length == 11 }
        }
        val matched = if (track.needsMatch) {
            runCatching { runBlocking { ITunes.match(track, ignoreNegative = true) } }.getOrNull()
        } else null
        if (matched != null && !matched.needsMatch) {
            OfficialSources.remember(matched)
            return matched.id
        }
        return runCatching {
            runBlocking {
                OfficialSources.resolve(track) { phrase -> InnerTube.officialSongSearch(phrase, limit = 12) }
            }
        }.getOrNull()?.id?.takeIf { it.length == 11 }
    }

    private fun installGapAndPrefetch(exo: ExoPlayer, app: Context) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var gapJob: Job? = null
        var gapMuted = false

        fun restoreGap() {
            gapJob?.cancel()
            gapJob = null
            if (gapMuted) {
                gapMuted = false
                runCatching { exo.volume = 1f }
            }
        }

        exo.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                // VeloMusic's library history (what the on-device Daylist/daily mix and
                // the 15-day interest-drop score are computed from) and the queue LK sync
                // publishes with `velomusic:v1`.
                runCatching {
                    val playing = mediaItem?.mediaId?.let { VeloBackend.lookupTrack?.invoke(it) }
                    if (playing != null && playing.title.isNotBlank()) {
                        dev.lelonio.square.velo.data.LibraryStore.get(app).addRecent(playing)
                    }
                    val queue = (0 until exo.mediaItemCount).mapNotNull { index ->
                        exo.getMediaItemAt(index).mediaId?.let { VeloBackend.lookupTrack?.invoke(it) }
                            ?.takeIf { it.title.isNotBlank() }
                    }
                    dev.lelonio.square.velo.player.VeloPlaybackState.update(queue, "")
                }

                // Warm up what comes next so the following song starts on its first beat.
                val next = exo.nextMediaItemIndex
                if (next >= 0 && next < exo.mediaItemCount) {
                    val nextId = exo.getMediaItemAt(next).mediaId
                    val videoId = nextId?.let { VeloUris.videoIdOfAudio(it) }
                    if (videoId != null) {
                        kotlin.concurrent.thread(name = "velo-prefetch") {
                            runCatching { StreamResolver.prefetch(videoId) }
                        }
                    }
                }

                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK) {
                    // A press on next/previous or a seek: that press wins over a held gap.
                    restoreGap()
                    return
                }
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) return

                val gap = runCatching { SettingsStore.get(app).autoPlayGapSec }.getOrDefault(0)
                if (gap <= 0) return
                val at = runCatching { exo.currentPosition }.getOrDefault(0L).coerceAtLeast(0L)
                // The gap is only held while the next song has not started to sound yet;
                // past that point the song simply plays through (v2.10.0).
                if (!TrackGap.shouldHold(gap, at)) return

                // v2.15.12: lock the volume and hold playWhenReady before the first sound,
                // restart at 0:00, then play from 0:00 in one step when the rest is over.
                gapMuted = true
                runCatching { exo.volume = 0f }
                runCatching { exo.playWhenReady = false }
                runCatching { exo.seekTo(TrackGap.RESTART_MS) }
                gapJob = scope.launch {
                    delay(gap * 1000L)
                    runCatching { exo.seekTo(TrackGap.RESTART_MS) }
                    runCatching { exo.volume = 1f }
                    gapMuted = false
                    if (!exo.isPlaying) runCatching { exo.play() }
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // The listener pressed play during the rest: their press wins.
                if (isPlaying && gapMuted) {
                    gapJob?.cancel()
                    gapJob = null
                    gapMuted = false
                    runCatching { exo.volume = 1f }
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                restoreGap()
                android.util.Log.w(TAG, "playback error: ${error.errorCodeName} ${error.message}")
            }
        })
    }
}
