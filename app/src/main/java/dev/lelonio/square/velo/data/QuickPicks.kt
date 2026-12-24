package dev.lelonio.square.velo.data

/**
 * The songs of 빠르게 선택, mixed so one shelf is not one artist and "most played" is not the
 * whole row (v2.11.0).
 *
 * v2.10.0 filled the row with the songs this device had played the most and then the last
 * time's own rows, so a listener who had played one album all week saw that album five
 * times. The report - "많이 들은 곡만 추천하지 말고 최근에 들은 곡·좋아요 누른 곡·다양한 곡이
 * 섞여 나오게" - is about the blend, and the same blend is what the row's 전체 보기 page
 * needs: thirty songs, not three.
 *
 * The rule is a round-robin over the pools the app already has, never two songs of one
 * artist back to back, and past that the source's own order (which every caller has already
 * sorted with the taste signals). Pure, so the blend is checked without a phone
 * ([dev.lelonio.square.velo.V2110Test]).
 */
object QuickPicks {

    /** The home row's title; the 전체 보기 page reads it too. */
    const val TITLE = "빠르게 선택"

    /** How many songs the 전체 보기 page holds: the row is a window on this list. */
    const val PAGE = 30

    /** How many songs of one artist the row may hold, so the blend stays a blend. */
    const val PER_ARTIST = 2

    /** One source of songs, in the order it should be drawn (already taste-sorted). */
    data class Pool(val name: String, val tracks: List<Track>)

    /**
     * True when this row is a released recording rather than a video of one (v2.13.0).
     *
     * 빠르게 선택 and its dice are a shelf of songs, and a saved YouTube video - a stage, a
     * clip, an upload nobody vouched for - is not one. The app's own official gate decides,
     * so a row that arrived as a video, a short, a local file or an unmatched catalogue row
     * never reaches the row.
     */
    fun isOfficialSong(track: Track): Boolean {
        if (track.isLocal || track.id.length != 11) return false
        if (track.kind != TrackKind.MUSIC) return false
        if (track.needsMatch) return false
        // A shelf of songs, not of backing tracks (v2.14.4); the settings switch decides.
        if (SettingsStore.excludesInstrumentalNow() &&
            dev.lelonio.square.velo.net.OfficialAudio.isInstrumentalRow(track)
        ) return false
        return dev.lelonio.square.velo.net.OfficialAudio.isOfficialMusic(
            track.title,
            track.sourceChannel ?: track.artist,
            track.artist,
            // v2.15.12: the row is judged against its own title, so a song named
            // "Luo Lei (Douyin Remix)" is not refused as a remix of itself.
            track.title
        )
    }

    /**
     * Interleaves [pools] one song at a time, in pool order, until [limit] songs are taken.
     *
     * A song is taken once: the same upload twice, or one song under its Korean and its
     * English title, is one row. An artist gives at most [perArtist] songs, and anything
     * that is not a music row, has no id, is blocked or repeats is passed over. The pools
     * are asked again and again in the same order, so the row starts with a song of every
     * source before a second song of any of them.
     */
    fun balanced(
        pools: List<Pool>,
        limit: Int = PAGE,
        perArtist: Int = PER_ARTIST,
        allow: (Track) -> Boolean = { true }
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val usable = pools.map { pool ->
            pool to pool.tracks.filter {
                it.id.isNotBlank() && it.kind == TrackKind.MUSIC &&
                    isOfficialSong(it) && allow(it)
            }
        }.filter { it.second.isNotEmpty() }
        if (usable.isEmpty()) return emptyList()

        val out = ArrayList<Track>(limit.coerceAtMost(PAGE))
        val seenIds = HashSet<String>()
        val seenSongs = HashSet<String>()
        val perArtistCount = HashMap<String, Int>()
        // v2.15.12 동일 아티스트 다양성 캡: the last few rows may not repeat an artist
        // ([ArtistDiversity.WINDOW] rows, one song of each artist), on top of the two-song
        // cap of the whole row. A round-robin over pools used to put 한 아티스트의 곡을
        // 서로 다른 풀에서 바로 이어 붙였습니다.
        val recentArtists = ArrayDeque<String>()
        val cursors = IntArray(usable.size)

        var empty = false
        while (out.size < limit && !empty) {
            empty = true
            for ((at, entry) in usable.withIndex()) {
                if (out.size >= limit) break
                val tracks = entry.second
                var i = cursors[at]
                while (i < tracks.size) {
                    val track = tracks[i]
                    i++
                    val artistKey = TasteProfile.normalize(track.artist)
                    if (!seenIds.add(track.id)) continue
                    val songKey = SongIdentity.key(track)
                    if (!seenSongs.add(songKey)) continue
                    val used = perArtistCount[artistKey] ?: 0
                    if (artistKey.isNotBlank() && used >= perArtist) continue
                    if (artistKey.isNotBlank() && recentArtists.any { it == artistKey }) continue
                    if (artistKey.isNotBlank()) {
                        perArtistCount[artistKey] = used + 1
                        recentArtists.addLast(artistKey)
                        while (recentArtists.size > ArtistDiversity.WINDOW) recentArtists.removeFirst()
                    }
                    out.add(track)
                    empty = false
                    break
                }
                cursors[at] = i
                if (out.size >= limit) break
            }
        }
        return out
    }

    /**
     * How many songs one source may contribute before the mix is asked for more: enough that
     * a source is really represented, few enough that it cannot fill the page alone.
     */
    fun sharePerPool(limit: Int = PAGE, pools: Int): Int =
        if (pools <= 0) limit else ((limit.toDouble() / pools) * 1.6).toInt().coerceIn(4, limit)
}
