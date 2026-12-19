package com.velomusic.app.cast

import android.content.Context
import android.net.Uri
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.PlaybackManager

/**
 * Chromecast, for real (v2.15.4).
 *
 * Until v2.15.3 the app had no Cast SDK at all: [com.velomusic.app.data.MediaRoutes] could only
 * read the route the *system* had already chosen, so no Chromecast ever appeared in the
 * speakers sheet, no session could be opened, and "cast" did nothing. This package adds the
 * pipeline the kit needs:
 *
 *  1. [CastOptionsProvider] - the options provider the manifest's `OPTIONS_PROVIDER_CLASS_NAME`
 *     meta-data names; without it Google Play services offer no cast routes to the app at all;
 *  2. route discovery and selection through the Cast SDK's MediaRouter (androidx.mediarouter)
 *     with the Default Media Receiver category ([routeSelector]);
 *  3. loading a song on the connected session ([load]).
 *
 * **Why the phone's own stream url cannot be sent to a Chromecast.** A googlevideo url is
 * signed for the requesting IP address and user agent ([com.velomusic.app.player.StreamResolver]).
 * A Chromecast fetches a url from its *own* address with its *own* user agent, so the phone's
 * url answers 403 there. The Cast device therefore plays through the VeloMusic relay Worker
 * (`/yt/audio?id=<video>&itag=140`), which resolves the stream on its side, is Range-aware and
 * sends `Access-Control-Allow-Origin: *` - which the Cast Default Media Receiver requires. The
 * helper [relayUrl] and [contentTypeFor] are plain functions so the rule can be unit-tested.
 */
object CastSupport {

    /** The Default Media Receiver every Chromecast has built in. */
    const val RECEIVER_APP_ID = "CC1AD845"

    /** The VeloMusic Cloudflare Worker that relays audio for clients that cannot fetch it. */
    const val RELAY_BASE = "https://velomusic-proxy.helpaboutflux.workers.dev"

    /** AAC in MP4 (128k): the audio format the Default Media Receiver plays everywhere. */
    const val RELAY_ITAG = 140

    /** The relay url of one video, or null when the id is not a YouTube video id. */
    fun relayUrl(videoId: String, itag: Int = RELAY_ITAG): String? {
        val id = videoId.trim()
        if (!Regex("^[A-Za-z0-9_-]{11}$").matches(id)) return null
        return "$RELAY_BASE/yt/audio?id=$id&itag=$itag"
    }

    /** The MIME type the relay answers for an itag (the Worker picks the same format). */
    fun contentTypeFor(itag: Int = RELAY_ITAG): String = when (itag) {
        251, 250, 249 -> "audio/webm"
        else -> "audio/mp4"
    }

    /**
     * Whether a row can be cast: a real YouTube id that the phone can already play (a song
     * still waiting for its match has no id to give the Cast device).
     */
    fun canCast(track: Track?): Boolean =
        track != null && !track.isLocal && track.kind != TrackKind.SHORT &&
            !track.needsMatch && relayUrl(track.id) != null

    /** The title and artist shown on the Chromecast's own screen / the Home app. */
    fun metadataOf(track: Track): Pair<String, String> =
        track.title.trim() to track.artist.trim()

    /** The artwork url for the Cast metadata, when the row has one (https only). */
    fun artworkOf(track: Track): String? =
        track.thumbnail?.takeIf { it.startsWith("https://") }
}

/**
 * The options provider the manifest points Google Play services at. Its presence is what makes
 * the Cast SDK start and offer routes; see CastSupport.
 */
class CastOptionsProvider : com.google.android.gms.cast.framework.OptionsProvider {
    override fun getCastOptions(context: Context): com.google.android.gms.cast.framework.CastOptions =
        com.google.android.gms.cast.framework.CastOptions.Builder()
            .setReceiverApplicationId(CastSupport.RECEIVER_APP_ID)
            .setStopReceiverApplicationWhenEndingSession(true)
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<com.google.android.gms.cast.framework.SessionProvider>? = null
}

/**
 * The Cast connection: find a Chromecast, open a session on it, and hand it a song.
 *
 * Everything here is defensive: a phone without Google Play services, or a build without the
 * Cast SDK initialised, must simply report "not available" instead of closing the app.
 */
object CastController {

    /** The application context the SDK was last reached with (it is only ever the app). */
    @Volatile private var appContext: Context? = null

    /** The category a Cast route carries; routes that carry it are Chromecasts. */
    fun routeSelector(): androidx.mediarouter.media.MediaRouteSelector =
        androidx.mediarouter.media.MediaRouteSelector.Builder()
            .addControlCategory(
                com.google.android.gms.cast.CastMediaControlIntent
                    .categoryForCast(CastSupport.RECEIVER_APP_ID)
            )
            .build()

    private fun castContext(context: Context? = appContext): com.google.android.gms.cast.framework.CastContext? {
        val ctx = context ?: return null
        return runCatching {
            com.google.android.gms.cast.framework.CastContext.getSharedInstance(ctx.applicationContext)
        }.getOrNull()
    }

    private fun session(): com.google.android.gms.cast.framework.CastSession? =
        runCatching { castContext()?.sessionManager?.currentCastSession }.getOrNull()

    private fun router(context: Context): androidx.mediarouter.media.MediaRouter =
        androidx.mediarouter.media.MediaRouter.getInstance(context.applicationContext)

    /** True when the Cast SDK is present and initialised on this phone. */
    fun available(context: Context): Boolean {
        appContext = context.applicationContext
        return castContext() != null
    }

    /** Every Chromecast the phone can see right now, the connected one first. */
    fun routes(context: Context): List<androidx.mediarouter.media.MediaRouter.RouteInfo> =
        runCatching {
            appContext = context.applicationContext
            val selector = routeSelector()
            router(context).routes
                .filter { it.matchesSelector(selector) }
                .sortedWith(
                    compareByDescending<androidx.mediarouter.media.MediaRouter.RouteInfo> { it.isSelected }
                        .thenBy { it.name.orEmpty().lowercase() }
                )
        }.getOrDefault(emptyList())

    /** Keeps the route list live while a screen is visible; returns the undo to call on dispose. */
    fun watch(context: Context, onChange: () -> Unit): () -> Unit {
        appContext = context.applicationContext
        val r = runCatching { router(context) }.getOrNull() ?: return {}
        val callback = object : androidx.mediarouter.media.MediaRouter.Callback() {
            override fun onRouteAdded(router: androidx.mediarouter.media.MediaRouter, route: androidx.mediarouter.media.MediaRouter.RouteInfo) = onChange()
            override fun onRouteRemoved(router: androidx.mediarouter.media.MediaRouter, route: androidx.mediarouter.media.MediaRouter.RouteInfo) = onChange()
            override fun onRouteChanged(router: androidx.mediarouter.media.MediaRouter, route: androidx.mediarouter.media.MediaRouter.RouteInfo) = onChange()
        }
        return runCatching {
            r.addCallback(routeSelector(), callback, androidx.mediarouter.media.MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            val undo: () -> Unit = { runCatching { r.removeCallback(callback) }; Unit }
            undo
        }.getOrDefault({})
    }

    /** Opens a Cast session on [route]; the SDK starts the receiver and the session. */
    fun connect(context: Context, route: androidx.mediarouter.media.MediaRouter.RouteInfo): Boolean =
        runCatching {
            appContext = context.applicationContext
            // Initialise the Cast SDK first: selecting a cast route before it listens does nothing.
            available(context)
            router(context).selectRoute(route)
            true
        }.getOrDefault(false)

    /** Ends the Cast session and returns playback to the phone. */
    fun disconnect(context: Context): Boolean = runCatching {
        appContext = context.applicationContext
        castContext()?.sessionManager?.endCurrentSession(true)
        true
    }.getOrDefault(false)

    fun sessionName(): String? = runCatching {
        session()?.castDevice?.friendlyName
    }.getOrNull()

    fun isConnected(): Boolean = runCatching { session()?.isConnected == true }.getOrDefault(false)

    /** True while a Cast receiver is playing what this app sent it. */
    fun isPlaying(): Boolean = runCatching {
        val client = session()?.remoteMediaClient
        client != null && client.isPlaying
    }.getOrDefault(false)

    /**
     * Sends [track] to the connected Chromecast through the relay url.
     *
     * Returns false when there is no connected session or the row has no video id; the caller
     * then keeps playing on the phone.
     */
    fun load(track: Track?): Boolean {
        if (!CastSupport.canCast(track)) return false
        val url = CastSupport.relayUrl(track!!.id) ?: return false
        return runCatching {
            val s = session() ?: return false
            val client = s.remoteMediaClient ?: return false
            val (title, artist) = CastSupport.metadataOf(track)
            val meta = com.google.android.gms.cast.MediaMetadata(
                com.google.android.gms.cast.MediaMetadata.MEDIA_TYPE_MUSIC_TRACK
            ).apply {
                putString(com.google.android.gms.cast.MediaMetadata.KEY_TITLE, title)
                putString(com.google.android.gms.cast.MediaMetadata.KEY_ARTIST, artist)
                putString(com.google.android.gms.cast.MediaMetadata.KEY_ALBUM_ARTIST, artist)
                putString(com.google.android.gms.cast.MediaMetadata.KEY_ALBUM_TITLE, track.album.orEmpty())
                CastSupport.artworkOf(track)?.let { art ->
                    addImage(com.google.android.gms.common.images.WebImage(Uri.parse(art)))
                }
            }
            val info = com.google.android.gms.cast.MediaInfo.Builder(url)
                .setStreamType(com.google.android.gms.cast.MediaInfo.STREAM_TYPE_BUFFERED)
                .setContentType(CastSupport.contentTypeFor())
                .setMetadata(meta)
                .build()
            val request = com.google.android.gms.cast.MediaLoadRequestData.Builder()
                .setMediaInfo(info)
                .setAutoplay(true)
                .build()
            client.load(request)
            true
        }.getOrDefault(false)
    }

    /** Sends whatever the phone is playing right now to the connected Chromecast. */
    fun sendCurrent(): Boolean = load(runCatching { PlaybackManager.currentTrack() }.getOrNull())
}
