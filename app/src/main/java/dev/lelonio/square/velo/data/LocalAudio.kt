package dev.lelonio.square.velo.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore

/** What the 로컬 파일 screen is showing. */
sealed interface LocalAudioState {
    data object Idle : LocalAudioState
    data object Loading : LocalAudioState

    /** The device's audio permission is not granted yet, so nothing has been read. */
    data object Permission : LocalAudioState

    /** Every song the device's own audio collection returned, once. */
    data class Ready(val tracks: List<Track>) : LocalAudioState

    data class Failed(val message: String) : LocalAudioState
}

/**
 * The music files already on this phone: the ones the owner downloaded, copied over with a
 * cable or got with another player. They are read through `MediaStore` and played straight
 * from their `content://` address, so nothing is imported, moved or copied again.
 *
 * The mapping and the filter are pure and live here, beside the query, so a test can hold the
 * rows still without a device.
 */
object LocalAudio {

    /** A local row's id. The media store's own id, so the same file keeps one row everywhere. */
    const val ID_PREFIX = "local:"

    /** Files shorter than this are ring tones, alarms and voice notes, not songs. */
    const val MIN_DURATION_SEC = 20L

    /** The album art collection `MediaProvider` serves for a song's album. */
    private const val ALBUM_ART = "content://media/external/audio/albumart"

    const val UNKNOWN_ARTIST = "알 수 없는 아티스트"

    /** The runtime permission this Android version needs to read audio files. */
    fun permissionFor(sdk: Int = Build.VERSION.SDK_INT): String =
        if (sdk >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    /** True when the app may read the device's audio collection right now. */
    fun isGranted(context: Context): Boolean = runCatching {
        context.checkSelfPermission(permissionFor()) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    /** The two permissions the manifest declares, for the settings screen's note. */
    val declaredPermissions: List<String> = listOf(
        Manifest.permission.READ_MEDIA_AUDIO,
        Manifest.permission.READ_EXTERNAL_STORAGE
    )

    fun idOf(mediaId: Long): String = ID_PREFIX + mediaId

    fun isLocalId(id: String?): Boolean = id?.startsWith(ID_PREFIX) == true

    /** The address a song's bytes are read from: `content://media/external/audio/media/<id>`. */
    fun contentUri(mediaId: Long): String =
        ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, mediaId).toString()

    /**
     * One song as the rest of the app plays it. [uri] is kept in [Track.localPath]: the player
     * hands a `content://` address to ExoPlayer as it is, so the file is read where it lies.
     */
    fun track(
        mediaId: Long,
        title: String,
        artist: String,
        album: String?,
        durationSec: Long,
        uri: String = contentUri(mediaId),
        artwork: String? = null
    ): Track = Track(
        id = idOf(mediaId),
        title = title.trim().ifEmpty { "제목 없는 곡" },
        artist = artist.trim().ifBlank { UNKNOWN_ARTIST },
        album = album?.trim()?.takeIf { it.isNotEmpty() },
        thumbnail = artwork,
        durationSec = durationSec.coerceAtLeast(0L),
        kind = TrackKind.MUSIC,
        localPath = uri
    )

    /** The album art address for a song's album, when the device knows the album. */
    fun artworkUri(albumId: Long): String? =
        if (albumId <= 0L) null else ContentUris.withAppendedId(Uri.parse(ALBUM_ART), albumId).toString()

    /** Songs in the order a shelf reads them: by title, case folded. */
    fun sorted(rows: List<Track>): List<Track> =
        rows.sortedWith(compareBy({ it.title.lowercase() }, { it.artist.lowercase() }))

    /** The search field: name, artist or album, in the order the shelf already has. */
    fun filter(rows: List<Track>, query: String): List<Track> {
        val q = query.trim()
        if (q.isEmpty()) return rows
        return rows.filter {
            it.title.contains(q, true) ||
                it.artist.contains(q, true) ||
                (it.album?.contains(q, true) == true)
        }
    }

    /** True when this song is a song by the app's own rule: long enough and not a ring tone. */
    fun isSong(durationMs: Long, isMusic: Boolean): Boolean = isMusic && durationMs >= MIN_DURATION_SEC * 1000L

    /**
     * Reads the device's audio collection.
     *
     * The query is the public one - `MediaStore.Audio.Media`, music only, a minimum length -
     * and only the columns the rows need. A device with no collection, or one whose
     * permission was revoked between the check and the read, answers with an empty list; the
     * caller reports that honestly instead of closing.
     */
    fun scan(context: Context, limit: Int = 2000): List<Track> {
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.IS_MUSIC
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND " +
            "${MediaStore.Audio.Media.DURATION} >= ${MIN_DURATION_SEC * 1000L}"
        val rows = ArrayList<Track>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                null
            )?.use { cursor ->
                val idAt = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleAt = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistAt = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumAt = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationAt = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdAt = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                while (cursor.moveToNext() && rows.size < limit) {
                    val mediaId = cursor.getLong(idAt)
                    val durationMs = cursor.getLong(durationAt)
                    rows.add(
                        track(
                            mediaId = mediaId,
                            title = cursor.getString(titleAt).orEmpty(),
                            artist = cursor.getString(artistAt).orEmpty(),
                            album = cursor.getString(albumAt),
                            durationSec = durationMs / 1000L,
                            artwork = if (albumIdAt >= 0) artworkUri(cursor.getLong(albumIdAt)) else null
                        )
                    )
                }
            }
        }
        return sorted(rows)
    }
}
