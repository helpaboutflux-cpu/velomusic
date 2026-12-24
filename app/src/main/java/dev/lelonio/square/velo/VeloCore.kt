package dev.lelonio.square.velo

import android.content.Context
import dev.lelonio.square.velo.data.LibraryStore
import dev.lelonio.square.velo.data.OfficialSources
import dev.lelonio.square.velo.data.SettingsStore
import dev.lelonio.square.velo.data.SongIdentity
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.data.TrackKind
import dev.lelonio.square.velo.net.InnerTube
import dev.lelonio.square.velo.net.YouTubeSource
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * VeloMusic Glass's address book.
 *
 * Every item the catalogue hands the UI carries a `velo:` uri. A playable song is
 * `velo://audio/<videoId>` — the exact shape VeloMusic's own [VeloDataSource]
 * already turns into a googlevideo url (itag 251 first, chunked reads, UA-bound
 * retry). A store row whose upload has not been matched yet carries
 * `velo://resolve/<base64 track>`; the data source looks the official recording
 * up once on play (VeloMusic's `OfficialSources.resolve` → `InnerTube.officialSongSearch`)
 * and opens its audio stream.
 */
object VeloUris {
    const val PREFIX = "velo:"
    private const val AUDIO = "velo://audio/"
    private const val RESOLVE = "velo://resolve/"
    const val PLAYLIST = "velo:playlist:"
    const val LIKED = "velo:playlist:liked"
    const val ARTIST = "velo:artist:"
    const val ALBUM = "velo:album:"
    const val GENRE = "velo:genre:"
    const val CHART = "velo:chart:"
    const val YT_PLAYLIST = "velo:ytplaylist:"
    const val MIX = "velo:mix:"

    fun audio(videoId: String): String = AUDIO + videoId
    fun isAudio(uri: String): Boolean = uri.startsWith(AUDIO)
    fun videoIdOfAudio(uri: String): String? =
        uri.removePrefix(AUDIO).substringBefore('?').takeIf { it.isNotBlank() && !it.contains('/') }

    fun playlist(id: String): String = PLAYLIST + id
    fun playlistId(uri: String): String = uri.removePrefix(PLAYLIST)
    fun artist(name: String): String = ARTIST + enc(name)
    fun artistName(uri: String): String = dec(uri.removePrefix(ARTIST))
    fun album(artist: String, album: String): String = ALBUM + enc(artist) + "|" + enc(album)
    fun albumParts(uri: String): Pair<String, String> {
        val rest = uri.removePrefix(ALBUM)
        val bar = rest.indexOf('|')
        return if (bar < 0) "" to dec(rest) else dec(rest.substring(0, bar)) to dec(rest.substring(bar + 1))
    }
    fun genre(id: Int): String = GENRE + id
    fun genreId(uri: String): Int? = uri.removePrefix(GENRE).toIntOrNull()
    fun chart(key: String): String = CHART + key
    fun chartKey(uri: String): String = uri.removePrefix(CHART)
    fun ytPlaylist(url: String): String = YT_PLAYLIST + enc(url)
    fun ytPlaylistUrl(uri: String): String = dec(uri.removePrefix(YT_PLAYLIST))
    fun mix(key: String): String = MIX + key
    fun mixKey(uri: String): String = uri.removePrefix(MIX)

    fun resolve(track: Track): String {
        val o = JSONObject()
            .put("id", track.id)
            .put("title", track.title)
            .put("artist", track.artist)
            .put("album", track.album.orEmpty())
            .put("dur", track.durationSec)
            .put("match", track.match.orEmpty())
            .put("alias", track.alias.orEmpty())
            .put("explicit", track.explicit)
            .put("kind", track.kind.name)
            .put("ch", track.sourceChannel.orEmpty())
            .put("vtype", track.videoType.orEmpty())
        track.thumbnail?.let { o.put("thumbnail", it) }
        val raw = o.toString().toByteArray(Charsets.UTF_8)
        return RESOLVE + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    fun isResolve(uri: String): Boolean = uri.startsWith(RESOLVE)

    fun decodeTrack(uri: String): Track? = runCatching {
        val raw = uri.removePrefix(RESOLVE)
        val bytes = java.util.Base64.getUrlDecoder().decode(raw)
        val o = JSONObject(String(bytes, Charsets.UTF_8))
        Track(
            id = o.optString("id"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            album = o.optString("album").takeIf { it.isNotEmpty() },
            durationSec = o.optLong("dur"),
            kind = runCatching { TrackKind.valueOf(o.optString("kind", "MUSIC")) }.getOrDefault(TrackKind.MUSIC),
            explicit = o.optBoolean("explicit"),
            thumbnail = o.optString("thumbnail").takeIf { it.isNotEmpty() },
            match = o.optString("match").takeIf { it.isNotEmpty() },
            alias = o.optString("alias").takeIf { it.isNotEmpty() },
            sourceChannel = o.optString("ch").takeIf { it.isNotEmpty() },
            videoType = o.optString("vtype").takeIf { it.isNotEmpty() },
        )
    }.getOrNull()

    /** The uri a [Track] from the VeloMusic pipeline is addressed by. */
    fun of(track: Track): String {
        val entry = OfficialSources.entryFor(track)
        if (entry != null) return audio(entry.videoId)
        if (!track.needsMatch && track.id.length == 11 && track.kind != TrackKind.SHORT) return audio(track.id)
        if (track.id.isNotBlank() && track.match == null && track.id.length == 11) return audio(track.id)
        return resolve(track)
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
    private fun dec(value: String): String = runCatching { URLDecoder.decode(value, "UTF-8") }.getOrDefault(value)
}

/**
 * Brings VeloMusic v2.15.13's data layer up beside Square's UI.
 *
 * The same stores VeloMusic's own Application opens at launch: settings (search
 * method, auto-play gap), the library (likes, playlists, follows, history that the
 * on-device recommendations are computed from), the official-recording map, and the
 * NewPipe extractor + InnerTube warm-up the VPN-free Korean pipeline runs on.
 */
object VeloCore {
    @Volatile
    private var attached = false

    fun attach(context: Context) {
        if (attached) return
        attached = true
        val app = context.applicationContext
        runCatching { SettingsStore.get(app) }
        runCatching { LibraryStore.get(app) }
        runCatching { OfficialSources.attach(app) }
        runCatching { SongIdentity.attach(app) }
        runCatching { dev.lelonio.square.velo.data.LkAuth.init(app) }
        runCatching { dev.lelonio.square.velo.net.Translate.init(app) }
        // The library sync: a library change is published to the LK account
        // (`velomusic:v1`), and a signed-in start pulls the other devices' likes,
        // playlists, follows and history in.
        runCatching { dev.lelonio.square.velo.data.VeloSync.start(app) }
        runCatching {
            Thread {
                runCatching { YouTubeSource.init() }
                runCatching { InnerTube.warmUp() }
            }.apply { name = "velo-start"; isDaemon = true }.start()
        }
    }
}
