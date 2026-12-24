package dev.lelonio.square.velo.data

import java.util.Base64
import org.json.JSONArray
import org.json.JSONObject

/**
 * A playlist Cream ai Hub handed over, as VeloMusic reads it (`VELOMUSIC-IMPORT-SPEC.md`).
 *
 * The hub never sends YouTube ids: it sends the name of the playlist, its mood, an optional
 * https cover and up to thirty `[title, artist, seconds]` rows, and this app looks each one
 * up in its own catalogue. The payload itself is `v1.` followed by URL-safe base64 (no
 * padding) of UTF-8 JSON, so the whole thing fits in one intent without a server.
 */
data class CreamTrack(
    val title: String,
    val artist: String,
    /** What the hub knew about the length, 0 when it did not. */
    val durationSec: Long = 0L
)

data class CreamPayload(
    val name: String,
    val description: String,
    val cover: String?,
    val tracks: List<CreamTrack>
) {
    /**
     * A stable key for this exact hand-over, so the same intent delivered twice (a tap, then
     * the activity being recreated) is not saved as a second playlist. Built from the content
     * rather than the encoded string so a re-encode of the same playlist matches too.
     */
    val key: String get() = buildString {
        append(name.trim())
        tracks.forEach { append('\u001f'); append(it.title.trim()); append('\u001f'); append(it.artist.trim()) }
    }.hashCode().let { "cream:" + Integer.toHexString(it) }
}

/** What a link turned out to be. The reasons are written for the listener, not for a log. */
sealed interface CreamDecode {
    data class Ok(val payload: CreamPayload) : CreamDecode
    data class Invalid(val reason: String) : CreamDecode
}

object CreamImport {

    const val PREFIX = "v1."
    const val SOURCE = "cream-ai-hub"
    const val DEFAULT_NAME = "Cream 플레이리스트"
    const val MAX_TRACKS = 30
    const val MAX_NAME = 200
    const val MAX_DESCRIPTION = 600

    /**
     * Reads the `d` query value of a `velomusic://import` link.
     *
     * Every failure is the same kind of answer - nothing is saved - but each carries its own
     * line so the screen can say what was wrong instead of doing nothing.
     */
    fun decode(raw: String?): CreamDecode {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return CreamDecode.Invalid("플레이리스트 링크가 비어 있습니다")
        if (!text.startsWith(PREFIX)) {
            return CreamDecode.Invalid("지원하지 않는 링크 형식입니다")
        }
        val json = runCatching {
            val bytes = Base64.getUrlDecoder().decode(text.removePrefix(PREFIX))
            String(bytes, Charsets.UTF_8)
        }.getOrNull() ?: return CreamDecode.Invalid("플레이리스트 링크를 읽지 못했습니다")
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return CreamDecode.Invalid("플레이리스트 링크를 읽지 못했습니다")
        val version = root.optInt("v", -1)
        if (version != 1) return CreamDecode.Invalid("지원하지 않는 링크 버전입니다 (v$version)")
        if (root.optString("src") != SOURCE) {
            return CreamDecode.Invalid("Cream ai Hub가 보낸 링크가 아닙니다")
        }
        val tracks = readTracks(root.optJSONArray("t"))
        if (tracks.isEmpty()) return CreamDecode.Invalid("곡이 없는 플레이리스트입니다")
        val name = root.optString("n").trim().take(MAX_NAME).ifEmpty { DEFAULT_NAME }
        return CreamDecode.Ok(
            CreamPayload(
                name = name,
                description = root.optString("d").trim().take(MAX_DESCRIPTION),
                cover = httpsOrNull(root.opt("c")),
                tracks = tracks
            )
        )
    }

    /** The rows of `t`, in order, skipping anything that is not a `[title, artist, sec]` pair. */
    private fun readTracks(array: JSONArray?): List<CreamTrack> {
        if (array == null) return emptyList()
        val out = ArrayList<CreamTrack>(array.length().coerceAtMost(MAX_TRACKS))
        for (i in 0 until array.length()) {
            if (out.size >= MAX_TRACKS) break
            val row = array.optJSONArray(i) ?: continue
            val title = row.optString(0).trim()
            if (title.isEmpty()) continue
            val artist = row.optString(1).trim()
            val seconds = row.optDouble(2, 0.0).takeIf { it.isFinite() && it > 0 }?.toLong() ?: 0L
            out.add(CreamTrack(title = title, artist = artist, durationSec = seconds))
        }
        return out
    }

    /** The cover is only ever used as a real https address; anything else is dropped. */
    private fun httpsOrNull(value: Any?): String? {
        val url = (value as? String)?.trim().orEmpty()
        return url.takeIf { it.startsWith("https://") && it.length > "https://".length }
    }

    /** The words the search is given: a song and the artist that performs it. */
    fun query(track: CreamTrack): String =
        listOf(track.title, track.artist).filter { it.isNotBlank() }.joinToString(" ")

    /**
     * True when the library already holds this hand-over as a playlist: the same name and the
     * same songs in the same order. Re-sending a playlist then says so instead of leaving a
     * second copy beside the first.
     */
    fun alreadySaved(playlists: List<Playlist>, name: String, trackIds: List<String>): Playlist? {
        if (trackIds.isEmpty()) return null
        val wanted = name.trim()
        return playlists.firstOrNull { playlist ->
            playlist.name.trim() == wanted &&
                playlist.tracks.map { it.id } == trackIds
        }
    }
}
