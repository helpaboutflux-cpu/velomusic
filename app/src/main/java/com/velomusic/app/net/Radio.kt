package com.velomusic.app.net

import com.velomusic.app.data.FlowCenter
import com.velomusic.app.data.ListenFlow
import com.velomusic.app.data.Taste
import com.velomusic.app.data.TasteCenter
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.QueuePolicy
import com.velomusic.app.data.Track

/**
 * The next songs for whatever is playing.
 *
 * Music and video are two different jobs here, because their recommendations are not
 * interchangeable:
 *
 *  - A **music** track continues with music only. YouTube Music's own related songs come
 *    first; when that answer is short, the same artist's popular songs and the Korean chart
 *    fill it in, each matched to an official YouTube audio stream. Ordinary YouTube related
 *    videos are never used, so a playlist or a vlog can never appear in the middle of an
 *    album: that is what used to turn the queue into a shelf of one-hour compilations.
 *  - A **video** (played from the YouTube tab or the video screen) continues with YouTube's
 *    related videos, which is exactly what that screen is about.
 *
 * Every music candidate still goes through [RadioFilter].
 */
object Radio {

    /**
     * Music only: no YouTube related videos, only songs.
     *
     * The song that was tapped leads. Its YouTube Music radio is the first answer, the same
     * artist's other songs fill the rest. Nothing from the listener's own library is mixed
     * in here: a queue that started with one song used to drift into the chart and into the
     * artists this account plays most, which is why every seed sounded like the same two
     * songs. When [taste] is on, the profile only re-orders candidates that already belong
     * to this seed, and never adds one.
     */
    suspend fun related(track: Track, limit: Int = 20, taste: Boolean = true): List<Track> {
        if (track.isLocal || track.id.isBlank()) return emptyList()

        // Anything the listener blocked is not a recommendation, whatever the source says.
        val blocked = com.velomusic.app.data.BlockStore.currentOrEmpty()
        // A song of a mood ("크리스마스") continues in that mood first: the same day's
        // songs are the answer to the question the song asks, and the seed's own radio is
        // only the second opinion. The mood rows are filtered again below, so nothing
        // outside the mood can enter through this door.
        val mood = com.velomusic.app.data.Moods.of(track)
        val moodRows = if (mood == null) emptyList() else runCatching {
            InnerTube.musicSearch(mood.search, InnerTube.SONGS)
        }.getOrDefault(emptyList())
            .filter { com.velomusic.app.data.Moods.of(it) == mood }
            .filter { OfficialAudio.isOfficialRecording(it, track.title) }
        val music = runCatching { InnerTube.musicRelated(track.id) }.getOrDefault(emptyList())
            // The radio shelf can offer a live version of the song that is playing; it is
            // the same title and a different recording, so it is not next (v2.0.2).
            .filter { OfficialAudio.isOfficialRecording(it, track.title) }
        val out = LinkedHashSet<Track>()
        // Mood first, then the seed's own radio, then the rest of its artist.
        for (song in moodRows) {
            if (out.size >= (limit / 2).coerceAtLeast(4)) break
            val playable = runCatching {
                if (song.needsMatch) ITunes.match(song) else song
            }.getOrNull() ?: continue
            if (playable.needsMatch || playable.id == track.id) continue
            if (!OfficialAudio.isOfficialRecording(playable, track.title)) continue
            if (RadioFilter.isSameSong(playable, track)) continue
            if (blocked.blocks(playable)) continue
            if (out.any { RadioFilter.isSameSong(playable, it) }) continue
            out.add(playable)
        }
        out.addAll(RadioFilter.filter(music, track, limit))
        if (out.size >= limit) {
            val allowed = recommendations(blocked.filter(out.toList()))
            return if (taste) rank(TasteCenter.profile.value, allowed) else allowed
        }

        // The same artist's popular songs. The catalogue row is matched to a playable
        // official audio stream before it goes into the queue, so it plays like the rest.
        val artist = track.artist.trim()
        if (artist.length >= 2) {
            // Only the first two rows may be the seed's own artist: the rest of the queue
            // has to be other singers of the same mood (v2.5.0).
            val sameArtist = runCatching { ITunes.search(artist, 20) }.getOrDefault(emptyList())
            fill(out, sameArtist, track, minOf(limit, out.size + MAX_SAME_ARTIST), MAX_SAME_ARTIST)
        }
        // Only when the seed itself has almost nothing to offer (a very new or very small
        // release) does the search around its own name fill the queue; the chart is never
        // used as filler.
        if (out.size < 3) {
            val nearby = runCatching {
                InnerTube.musicSearch("$artist ${track.title}".trim(), InnerTube.SONGS)
            }.getOrDefault(emptyList())
            fill(out, nearby, track, limit)
        }
        val allowed = recommendations(blocked.filter(out.toList()))
        return if (taste) rank(TasteCenter.profile.value, allowed) else allowed
    }

    /**
     * Re-orders candidates with the listener's taste profile. The profile score is scaled
     * to the best candidate so its weight stays proportional, and the source's own order
     * keeps most of the influence: an already-loved song moves up a few rows, it does not
     * take over the queue.
     */
    fun rank(profile: TasteProfile?, list: List<Track>): List<Track> {
        return ListenFlow.rank(
            profile,
            list,
            FlowCenter.current(),
            com.velomusic.app.data.RecommendCenter.current(),
            com.velomusic.app.data.SatisfactionCenter.current()
        )
    }


    /**
     * More songs for a radio queue that is running out.
     *
     * The seed is the song that is playing, and every candidate has to come from it: its
     * radio, its artist, or a search around its own name when those two are thin. The
     * artists this account plays most and the Korean chart used to be mixed in here, which
     * is what pushed "체포하겠어" and "NEON" behind a 1999 ballad. With [taste] on, the
     * listener's profile only decides the order of what the seed already produced.
     */
    suspend fun extend(
        current: Track?,
        queue: List<Track>,
        recentIds: Set<String> = emptySet(),
        limit: Int = 10,
        taste: Boolean = true
    ): List<Track> {
        val seed = current ?: queue.lastOrNull() ?: return emptyList()
        if (seed.isLocal || seed.id.isBlank()) return emptyList()
        val profile = if (taste) TasteCenter.profile.value else null

        val candidates = ArrayList<Track>()
        // The mood of the song that is playing comes first when it has one: a Christmas
        // song is followed by Christmas songs before the seed's own radio is asked.
        val mood = com.velomusic.app.data.Moods.of(seed)
        if (mood != null) {
            candidates += runCatching { InnerTube.musicSearch(mood.search, InnerTube.SONGS) }
                .getOrDefault(emptyList())
                .filter { com.velomusic.app.data.Moods.of(it) == mood }
        }
        candidates += runCatching { InnerTube.musicRelated(seed.id) }.getOrDefault(emptyList())
        val artist = seed.artist.trim()
        if (artist.length >= 2) {
            candidates += runCatching { ITunes.artistSongs(artist, 12) }.getOrDefault(emptyList())
        }
        if (candidates.size < 6) {
            candidates += runCatching {
                InnerTube.musicSearch("$artist ${seed.title}".trim(), InnerTube.SONGS)
            }.getOrDefault(emptyList())
        }

        val queueIds = queue.mapTo(HashSet()) { it.id }
        val blocked = com.velomusic.app.data.BlockStore.currentOrEmpty()
        val out = ArrayList<Track>()
        // The songs this listener keeps skipping early are not this queue's next rows
        // (v2.11.0): the signal is the listener's own "not this one", so it wins over a
        // source that happens to offer the song again.
        val signals = com.velomusic.app.data.RecommendCenter.current()
        val rejected: Set<String> = if (signals == null) emptySet() else candidates
            .filter { (signals.song(it)?.earlySkipRate ?: 0.0) >= 0.5 }
            .mapTo(HashSet()) { com.velomusic.app.player.QueuePlan.songKey(it) }
        // The seed's own artist may come back, but never as the whole queue: two rows per
        // refill at most, so a radio is a row of similar songs rather than one artist's
        // discography back to back (v2.5.0).
        val seedArtist = RadioFilter.artistKey(seed.artist)
        var sameArtist = 0
        for (song in candidates) {
            if (out.size >= limit) break
            val playable = runCatching {
                if (song.needsMatch) ITunes.match(song) else song
            }.getOrNull() ?: continue
            if (playable.needsMatch) continue
            if (playable.kind == TrackKind.SHORT) continue
            if (blocked.blocks(playable)) continue
            if (com.velomusic.app.player.QueuePlan.songKey(playable) in rejected) continue
            if (!QueuePolicy.accepts(playable.id, queueIds, recentIds, seed.id)) continue
            if (queue.any { RadioFilter.isSameSong(it, playable) }) continue
            if (!OfficialAudio.isOfficialRecording(playable, seed.title)) continue
            if (com.velomusic.app.data.SettingsStore.excludesInstrumentalNow() &&
                OfficialAudio.isInstrumentalRow(playable)
            ) continue
            if (!RadioFilter.keeps(playable, seed)) continue
            // The mood of the song that is playing leads: the listener's taste may only
            // nudge candidates that already belong to the same genre. A song of the same
            // mood is always compatible, whatever genre tag its title happens to carry.
            val sameMood = mood != null && com.velomusic.app.data.Moods.of(playable) == mood
            if (!sameMood && !com.velomusic.app.data.Genres.compatible(seed, playable)) continue
            if (seedArtist.isNotBlank() && RadioFilter.artistKey(playable.artist) == seedArtist) {
                if (sameArtist >= MAX_SAME_ARTIST) continue
                sameArtist++
            }
            queueIds.add(playable.id)
            out.add(playable)
        }
        return rank(profile, recommendations(out))
    }

    /**
     * What a recommendation may hold (v2.14.4).
     *
     * A backing track, an instrumental, an MR or a karaoke file is not a song to suggest -
     * the listener's words: "추천에서 instrumental은 추천하지 마". The switch in the settings
     * turns the rule off; a search they typed themselves is never filtered by it.
     */
    fun recommendations(rows: List<Track>): List<Track> =
        if (!com.velomusic.app.data.SettingsStore.excludesInstrumentalNow()) rows
        else rows.filterNot { OfficialAudio.isInstrumentalRow(it) }

    /** YouTube video playback only: YouTube's own algorithm related videos (v2.15.14). */
    suspend fun relatedVideos(track: Track, limit: Int = 20): List<Track> =
        relatedVideosFrom(track.id, limit, next = { id, n -> InnerTube.nextRelatedVideos(id, n) })

    /**
     * The related list of a video: the watch page's `/next` `secondaryResults` first (the
     * real recommendation algorithm, Korean context), and only when that answer is empty
     * the extractor's watch-page shelf as a fallback. Mixes, paid/upcoming rows, shorts,
     * the current video and duplicates are dropped, and the input order is kept.
     */
    suspend fun relatedVideosFrom(
        videoId: String,
        limit: Int = 20,
        next: suspend (String, Int) -> List<Track>,
        fallback: suspend (String, Int) -> List<Track> = { id, n -> YouTubeSource.related(id, n) }
    ): List<Track> {
        if (videoId.isBlank()) return emptyList()
        val primary = runCatching { next(videoId, limit * 2) }.getOrDefault(emptyList())
        val merged = if (primary.isNotEmpty()) primary else
            runCatching { fallback(videoId, limit * 2) }.getOrDefault(emptyList())
        return filterRelatedVideos(videoId, merged, limit)
    }

    fun filterRelatedVideos(videoId: String, rows: List<Track>, limit: Int = 20): List<Track> {
        val seen = HashSet<String>()
        val out = ArrayList<Track>()
        for (row in rows) {
            if (out.size >= limit) break
            if (row.id.isBlank() || row.id == videoId) continue
            if (row.id.length != 11) continue
            if (row.kind == TrackKind.SHORT) continue
            if (row.isLocal) continue
            val t = row.title.trim()
            if (t.isEmpty() || t == "[Private video]" || t == "[Deleted video]" ||
                t == "비공개 동영상" || t == "삭제된 동영상"
            ) continue
            if (row.kind != TrackKind.VIDEO) continue
            if (!seen.add(row.id)) continue
            out.add(row.copy(kind = TrackKind.VIDEO))
        }
        return out
    }

    /**
     * Adds catalogue songs to [out], resolving each one to a YouTube stream. A song that
     * cannot be matched, is a collection, or is the song already playing is skipped.
     */
    private suspend fun fill(
        out: LinkedHashSet<Track>,
        songs: List<Track>,
        current: Track,
        limit: Int,
        /** How many rows of this pool may join, at most. */
        cap: Int = Int.MAX_VALUE
    ) {
        var added = 0
        var tried = 0
        for (song in songs) {
            if (out.size >= limit || tried >= 10) break
            if (song.id == current.id) continue
            if (RadioFilter.isSameSong(song, current)) continue
            if (song.artist.isNotBlank() && song.artist.equals("Various Artists", true)) continue
            tried++
            val playable = runCatching {
                if (song.needsMatch) ITunes.match(song) else song
            }.getOrNull() ?: continue
            if (playable.needsMatch || !RadioFilter.keeps(playable, current)) continue
            if (!OfficialAudio.isOfficialRecording(playable, current.title)) continue
            if (!com.velomusic.app.data.Genres.compatible(current, playable)) continue
            if (out.any { RadioFilter.isSameSong(playable, it) }) continue
            out.add(playable)
            added++
            if (added >= cap) break
        }
    }

    /** How many songs of the seed's own artist one recommendation pass may keep. */
    const val MAX_SAME_ARTIST = 2
}
