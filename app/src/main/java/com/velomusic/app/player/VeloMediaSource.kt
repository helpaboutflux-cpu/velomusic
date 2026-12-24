package com.velomusic.app.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy

/**
 * Builds the media source for one item of the queue.
 *
 * Most items are one remote stream and go through [ProgressiveMediaSource] over the playback
 * cache. A video that YouTube only offers in two pieces (a picture-only stream and an
 * audio-only stream) used to be unplayable as video: the resolver could only hand back one
 * url, so the picture had no sound or the item fell back to audio. Those items arrive as
 * `velo://merged/{id}` and are built as one [MergingMediaSource] over the picture and the
 * sound, which the player presents as a single video with sound - the same thing a browser
 * does.
 *
 * A local row is the third kind: a file this app saved, or a song the device already holds
 * behind a `content://` media uri. It is read by the system's own data source, with no
 * playback cache in front of it - caching a file that is already on the same disk would copy
 * it a second time for nothing, and a `content://` address is not something the cache can key
 * (v2.3.0).
 */
@OptIn(UnstableApi::class)
class VeloMediaSourceFactory(context: Context) : MediaSource.Factory {

    private val appContext = context.applicationContext

    private val remote: DataSource.Factory = PlaybackCache.mediaSourceFactory(context)

    /** The device's own files: the default resolver handles file:// and content://. */
    private val local: DataSource.Factory by lazy {
        DefaultDataSource.Factory(appContext, VeloDataSourceFactory(appContext))
    }

    private val progressive = ProgressiveMediaSource.Factory(remote, DefaultExtractorsFactory())
    private val localProgressive = ProgressiveMediaSource.Factory(local, DefaultExtractorsFactory())

    override fun setDrmSessionManagerProvider(provider: DrmSessionManagerProvider): MediaSource.Factory {
        progressive.setDrmSessionManagerProvider(provider)
        localProgressive.setDrmSessionManagerProvider(provider)
        return this
    }

    override fun setLoadErrorHandlingPolicy(policy: LoadErrorHandlingPolicy): MediaSource.Factory {
        progressive.setLoadErrorHandlingPolicy(policy)
        localProgressive.setLoadErrorHandlingPolicy(policy)
        return this
    }

    override fun getSupportedTypes(): IntArray = progressive.supportedTypes

    override fun createMediaSource(mediaItem: MediaItem): MediaSource {
        val uri = mediaItem.localConfiguration?.uri
        val id = uri?.lastPathSegment
        if (isLocal(uri)) {
            return localProgressive.createMediaSource(mediaItem)
        }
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

    companion object {
        /** A row this device already holds, rather than one the stream resolver has to open. */
        fun isLocal(uri: Uri?): Boolean = when (uri?.scheme?.lowercase()) {
            "content", "file", "android.resource" -> true
            else -> false
        }
    }
}
