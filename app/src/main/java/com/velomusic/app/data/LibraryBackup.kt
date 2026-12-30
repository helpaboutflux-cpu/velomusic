package com.velomusic.app.data

import android.content.Context
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * The offline backup of a library as one JSON file (v2.15.17).
 *
 * On 2026-12-29 the library on the phone and the account's one row could both end up
 * holding the same thin copy, and the app had no way to hand the listener a copy of what
 * they had that did not depend on the account, the network or the sync. This file is that
 * copy: saved where the listener picks with Android's own file dialog (SAF), read back the
 * same way, and it works in airplane mode with no account signed in.
 *
 * The document holds
 *  - the metadata: `format`, `formatVersion`, `exportedAt`, the app version and (when one
 *    is signed in) the account e-mail, so a file found months later says where it came from;
 *  - `share`: the library in the exact shape the account's document keeps a profile's
 *    share in ([SyncProfiles.buildData]), so importing can reuse the one union rule the
 *    sync already trusts ([SyncMerge.merge]);
 *  - `local`: the fields that only ever lived on this phone (recent plays, downloads, lyric
 *    offsets and pins, release watch).
 *
 * Unknown keys are ignored and a missing field is simply empty, so a file from a newer
 * build still opens; a file whose format or version is not ours is refused with a reason.
 * Pure JSON here (no Android), so the round trip and the union are checked without a phone
 * ([com.velomusic.app.V21517Test]).
 */
object LibraryBackup {

    const val FORMAT = "velomusic-backup"
    const val FORMAT_VERSION = 1
    const val APP = "VeloMusic"
    const val MIME = "application/json"

    /** The recent plays kept in a backup (the store keeps 80). */
    const val RECENT_CAP = 80

    /** A backup bigger than this is refused instead of being read into memory. */
    const val MAX_FILE_BYTES = 8 * 1024 * 1024

    /** A file that cannot be imported, with the line the card shows. */
    class BackupException(message: String) : IllegalArgumentException(message)

    /** Counts of what a library holds, for the preview before an import. */
    data class Counts(
        val favorites: Int,
        val playlists: Int,
        val playlistTracks: Int,
        val events: Int,
        val follows: Int,
        val albums: Int,
        val recent: Int
    ) {
        val total: Int get() = favorites + playlistTracks + events + follows + albums

        fun line(): String =
            "좋아요 ${favorites} · 재생목록 ${playlists}개(${playlistTracks}곡) · 기록 ${events} · 팔로우 ${follows} · 앨범 ${albums}"
    }

    /** One parsed backup file. */
    data class Parsed(
        val state: LibraryState,
        /** The library as a profile's share (the input of [SyncMerge.merge]). */
        val share: JSONObject,
        val blocks: Blocklist,
        val queue: List<Track>,
        val queueTitle: String,
        val exportedAt: Long,
        val exportedAtText: String,
        val accountEmail: String,
        val appVersion: String,
        val formatVersion: Int
    ) {
        val counts: Counts get() = countsOf(state)
    }

    fun countsOf(state: LibraryState): Counts = Counts(
        favorites = state.favorites.size,
        playlists = state.playlists.size,
        playlistTracks = state.playlists.sumOf { it.tracks.size },
        events = state.playEvents.size,
        follows = state.followedArtists.size,
        albums = state.albums.size,
        recent = state.recent.size
    )

    /** The name the file dialog offers: `velomusic-backup-YYYYMMDD-HHmm.json`. */
    fun fileName(now: Long = System.currentTimeMillis()): String =
        "velomusic-backup-" +
            java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.KOREA).format(java.util.Date(now)) +
            ".json"

    /** The whole backup document of [state] (and the account-only choices beside it). */
    fun build(
        state: LibraryState,
        taste: TasteProfile? = null,
        queue: List<Track> = emptyList(),
        queueTitle: String = "",
        blocks: Blocklist = Blocklist(),
        accountEmail: String = "",
        profileId: String = Profiles.DEFAULT_ID,
        device: String = "Android",
        appVersion: String = "",
        now: Long = System.currentTimeMillis()
    ): JSONObject {
        val share = SyncProfiles.buildData(state, taste, queue, queueTitle, blocks, now)
        val local = JSONObject().apply {
            put("recent", JSONArray().apply { state.recent.take(RECENT_CAP).forEach { put(it.toJson()) } })
            put("downloads", JSONArray().apply {
                state.downloads.forEach { d ->
                    put(
                        JSONObject()
                            .put("track", d.track.toJson())
                            .put("jobId", d.jobId)
                            .put("path", d.path)
                            .put("status", d.status)
                    )
                }
            })
            put("lyricOffsets", JSONObject().apply { state.lyricOffsets.forEach { (id, ms) -> put(id, ms) } })
            put("lyricSources", JSONObject().apply { state.lyricSources.forEach { (id, src) -> put(id, src) } })
            put("releaseWatch", JSONObject().apply { state.releaseWatch.forEach { (artist, sig) -> put(artist, sig) } })
        }
        val stamp = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.KOREA)
            .format(java.util.Date(now))
        return JSONObject().apply {
            put("format", FORMAT)
            put("formatVersion", FORMAT_VERSION)
            put("app", APP)
            if (appVersion.isNotBlank()) put("appVersion", appVersion)
            put("exportedAt", now)
            put("exportedAtText", stamp)
            put("profileId", profileId)
            if (accountEmail.isNotBlank()) put("accountEmail", accountEmail)
            put("device", device)
            put("share", share)
            put("local", local)
        }
    }

    /**
     * Reads a backup file. Throws [BackupException] with a line the listener can act on
     * when the text is not JSON, is not this app's backup, or is from a newer format.
     */
    fun parse(text: String): Parsed {
        val clean = text.removePrefix("\uFEFF").trim()
        if (clean.isEmpty()) throw BackupException("빈 파일입니다")
        val root = runCatching { JSONObject(clean) }.getOrNull()
            ?: throw BackupException("JSON 파일을 읽지 못했습니다")
        val format = root.optString("format")
        if (format.isNotBlank() && format != FORMAT) {
            throw BackupException("VeloMusic 보관함 백업 파일이 아닙니다")
        }
        val version = root.optInt("formatVersion", FORMAT_VERSION)
        if (version > FORMAT_VERSION) {
            throw BackupException("더 새로운 버전의 백업 파일입니다 (형식 $version)")
        }
        val share = root.optJSONObject("share")
            ?: throw BackupException("VeloMusic 보관함 백업 파일이 아닙니다")
        val local = root.optJSONObject("local")
        val merged = SyncMerge.merge(LibraryState(), share)
        val state = merged.copy(
            recent = tracks(local?.optJSONArray("recent")).take(RECENT_CAP),
            downloads = downloads(local?.optJSONArray("downloads")),
            lyricOffsets = longMap(local?.optJSONObject("lyricOffsets")),
            lyricSources = stringMap(local?.optJSONObject("lyricSources")),
            releaseWatch = stringMap(local?.optJSONObject("releaseWatch"))
        )
        return Parsed(
            state = state,
            share = JSONObject(share.toString()),
            blocks = Blocklist.fromJson(share.optJSONObject("blocks")),
            queue = tracks(share.optJSONArray("queue")),
            queueTitle = share.optString("queueTitle"),
            exportedAt = root.optLong("exportedAt"),
            exportedAtText = root.optString("exportedAtText"),
            accountEmail = root.optString("accountEmail"),
            appVersion = root.optString("appVersion"),
            formatVersion = version
        )
    }

    /**
     * 기존에 합치기: every row of both copies, nothing removed. The library fields go through
     * the same union the account sync uses; the fields only this phone keeps are unioned
     * here (the phone's own choice wins on a clash of lyric nudges, pins or watches).
     */
    fun union(current: LibraryState, blocks: Blocklist, parsed: Parsed): Pair<LibraryState, Blocklist> {
        val merged = SyncMerge.merge(current, parsed.share)
        val next = merged.copy(
            recent = unionRecent(current.recent, parsed.state.recent),
            downloads = current.downloads + parsed.state.downloads
                .filter { d -> current.downloads.none { it.track.id == d.track.id } },
            lyricOffsets = parsed.state.lyricOffsets + current.lyricOffsets,
            lyricSources = parsed.state.lyricSources + current.lyricSources,
            releaseWatch = parsed.state.releaseWatch + current.releaseWatch
        )
        return next to SyncMerge.mergeBlocks(blocks, parsed.blocks)
    }

    /** Both recent lists, the phone's own first, without the same song twice. */
    fun unionRecent(current: List<Track>, incoming: List<Track>): List<Track> {
        val out = ArrayList<Track>(current.size + incoming.size)
        val seen = HashSet<String>()
        current.forEach { if (seen.add(keyOf(it))) out.add(it) }
        incoming.forEach { if (seen.add(keyOf(it))) out.add(it) }
        return out.take(RECENT_CAP)
    }

    private fun keyOf(track: Track): String =
        if (track.isLocal) "local:" + track.localPath else track.id

    // ------------------------------------------------------------------
    // Files (Android SAF): read/write one content uri the listener picked
    // ------------------------------------------------------------------

    /** Writes [text] into the document the file dialog returned. */
    fun write(context: Context, uri: Uri, text: String) {
        val out = context.contentResolver.openOutputStream(uri, "wt")
            ?: throw BackupException("파일을 열지 못했습니다")
        out.use { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /** Reads the document the file dialog returned, with a size ceiling. */
    fun read(context: Context, uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw BackupException("파일을 열지 못했습니다")
        return input.use { stream ->
            val buffer = java.io.ByteArrayOutputStream()
            val chunk = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = stream.read(chunk)
                if (n < 0) break
                total += n
                if (total > MAX_FILE_BYTES) throw BackupException("파일이 너무 큽니다 (최대 8MB)")
                buffer.write(chunk, 0, n)
            }
            buffer.toByteArray().toString(Charsets.UTF_8)
        }
    }

    // ------------------------------------------------------------------
    // Small JSON readers (the same shapes LibraryStore reads for itself)
    // ------------------------------------------------------------------

    private fun tracks(arr: JSONArray?): List<Track> {
        if (arr == null) return emptyList()
        val out = ArrayList<Track>(arr.length())
        for (i in 0 until arr.length()) arr.optJSONObject(i)?.let { out.add(Track.fromJson(it)) }
        return out
    }

    private fun downloads(arr: JSONArray?): List<DownloadRecord> {
        if (arr == null) return emptyList()
        val out = ArrayList<DownloadRecord>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val t = o.optJSONObject("track") ?: continue
            out.add(
                DownloadRecord(
                    track = Track.fromJson(t),
                    jobId = o.optLong("jobId"),
                    path = o.optString("path"),
                    status = o.optString("status", "pending")
                )
            )
        }
        return out
    }

    private fun longMap(obj: JSONObject?): Map<String, Long> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, Long>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            out[key] = obj.optLong(key)
        }
        return out
    }

    private fun stringMap(obj: JSONObject?): Map<String, String> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, String>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            obj.optString(key).takeIf { it.isNotBlank() }?.let { out[key] = it }
        }
        return out
    }
}
