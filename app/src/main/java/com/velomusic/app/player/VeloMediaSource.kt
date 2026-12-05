package com.velomusic.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Builds the media source for a `velo://` item.
 *
 * Most items are one stream and go through [ProgressiveMediaSource] unchanged. A video that
 * YouTube only offers in two pieces (a picture-only stream and an audio-only stream) used
 * to be unplayable as video: the resolver could only hand back one url, so the picture had
 * no sound or the item fell back to audio. Those items arrive as `velo://merged/{id}` and
 * are built as one [MergingMediaSource] over the picture and the sound, which the player
 * presents as a single video with sound - the same thing a browser does.
 */
@OptIn(UnstableApi::class)
class VeloMediaSourceFactory(context: Context) : MediaSource.Factory {

    private val remote: DataSource.Factory = PlaybackCache.mediaSourceFactory(context)

    private val progressive = ProgressiveMediaSource.Factory(remote, DefaultExtractorsFactory())

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
        progressive.setDrmSessionManagerProvider(provider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
        progressive.setLoadErrorHandlingPolicy(policy)
        return this
    }

    override fun getSupportedTypes(): IntArray = progressive.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val uri = mediaItem.localConfiguration?.uri
        val id = uri?.lastPathSegment
        if (uri != null && uri.scheme == StreamResolver.SCHEME &&
            uri.host == StreamResolver.HOST_MERGED && !id.isNullOrBlank()
        ) {
            val picture = progressive.createMediaSource(
                mediaItem.buildUpon().setUri(Uri.parse(StreamResolver.videoOnlyUri(id))).build()
            )
            val sound = progressive.createMediaSource(
                mediaItem.buildUpon().setUri(Uri.parse(StreamResolver.audioUri(id))).build()
            )
            return MergingMediaSource(picture, sound)
        }
        return progressive.createMediaSource(mediaItem)
    }
}
