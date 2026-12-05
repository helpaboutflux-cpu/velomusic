package com.velomusic.app.net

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

    /** Music only: no YouTube related videos, only songs. */
    suspend fun related(track: Track, limit: Int = 20): List<Track> {
        if (track.isLocal || track.id.isBlank()) return emptyList()

        val music = runCatching { InnerTube.musicRelated(track.id) }.getOrDefault(emptyList())
        val out = LinkedHashSet<Track>(RadioFilter.filter(music, track, limit))
        if (out.size >= limit) return rank(TasteCenter.profile.value, out.toList())

        // The same artist's popular songs. The catalogue row is matched to a playable
        // official audio stream before it goes into the queue, so it plays like the rest.
        val artist = track.artist.trim()
        if (artist.length >= 2) {
            val sameArtist = runCatching { ITunes.search(artist, 20) }.getOrDefault(emptyList())
            fill(out, sameArtist, track, limit)
        }
        if (out.size >= limit) return out.toList()

        // A wider net in the same neighbourhood: the Korean chart the home screen uses.
        val chart = runCatching { ITunes.topSongs(50) }.getOrDefault(emptyList())
        fill(out, chart, track, limit)
        // What the listener already likes comes forward; the recommendation engine's own
        // order still carries most of the weight, so a queue never becomes the same ten
        // favourite songs.
        return rank(TasteCenter.profile.value, out.toList())
    }

    /**
     * Re-orders candidates with the listener's taste profile. The profile score is scaled
     * to the best candidate so its weight stays proportional, and the source's own order
     * keeps most of the influence: an already-loved song moves up a few rows, it does not
     * take over the queue.
     */
    fun rank(profile: TasteProfile?, list: List<Track>): List<Track> {
        if (profile == null || profile.isEmpty || list.size < 2) return list
        val best = list.maxOf { profile.trackScore(it) }
        if (best <= 0.0) return list
        return list.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Track>> {
                    profile.trackScore(it.value) / best + 1.6 / (it.index + 2.0)
                }.thenBy { it.index }
            )
            .map { it.value }
    }


    /**
     * More songs for a radio queue that is running out.
     *
     * The seed is the song that is playing; around it the recommendation engine's related
     * songs, the same artist, the artists the taste profile likes most and the Korean chart
     * are mixed. Every candidate must be an official recording (a stage, a fancam or a
     * compilation is filtered out), must not be in the queue already, must not have been
     * played in the last few songs, and must not be the seed itself.
     */
    suspend fun extend(
        current: Track?,
        queue: List<Track>,
        recentIds: Set<String> = emptySet(),
        limit: Int = 10
    ): List<Track> {
        val seed = current ?: queue.lastOrNull() ?: return emptyList()
        if (seed.isLocal || seed.id.isBlank()) return emptyList()
        val profile = TasteCenter.profile.value

        val candidates = ArrayList<Track>()
        candidates += runCatching { InnerTube.musicRelated(seed.id) }.getOrDefault(emptyList())
        val artist = seed.artist.trim()
        if (artist.length >= 2) {
            candidates += runCatching { ITunes.artistSongs(artist, 12) }.getOrDefault(emptyList())
        }
        // The artists the listener actually spends time on, so a radio queue drifts toward
        // the taste of this account and not only toward one seed song.
        profile?.topArtists(3)?.forEach { (name, _) ->
            if (name.length >= 2 && !TasteProfile.normalize(name).contains(TasteProfile.normalize(artist))) {
                candidates += runCatching { ITunes.artistSongs(name, 4) }.getOrDefault(emptyList())
            }
        }
        candidates += runCatching { ITunes.topSongs(30) }.getOrDefault(emptyList())

        val queueIds = queue.mapTo(HashSet()) { it.id }
        val out = ArrayList<Track>()
        for (song in candidates) {
            if (out.size >= limit) break
            val playable = runCatching {
                if (song.needsMatch) ITunes.match(song) else song
            }.getOrNull() ?: continue
            if (playable.needsMatch) continue
            if (playable.kind == TrackKind.SHORT) continue
            if (!QueuePolicy.accepts(playable.id, queueIds, recentIds, seed.id)) continue
            if (queue.any { RadioFilter.isSameSong(it, playable) }) continue
            if (OfficialAudio.isStage(playable.title, playable.artist, playable.title)) continue
            if (!RadioFilter.keeps(playable, seed)) continue
            // The mood of the song that is playing leads: the listener's taste may only
            // nudge candidates that already belong to the same genre.
            if (!com.velomusic.app.data.Genres.compatible(seed, playable)) continue
            queueIds.add(playable.id)
            out.add(playable)
        }
        return rank(profile, out)
    }

    /** YouTube video playback only: YouTube's own related videos. */
    suspend fun relatedVideos(track: Track, limit: Int = 20): List<Track> {
        if (track.id.isBlank() || track.isLocal) return emptyList()
        val list = runCatching { YouTubeSource.related(track.id, limit * 2) }
            .getOrDefault(emptyList())
        return list.filter { it.id.isNotBlank() && it.id != track.id }
            .filter { it.kind != com.velomusic.app.data.TrackKind.SHORT }
            .distinctBy { it.id }
            .take(limit)
    }

    /**
     * Adds catalogue songs to [out], resolving each one to a YouTube stream. A song that
     * cannot be matched, is a collection, or is the song already playing is skipped.
     */
    private suspend fun fill(
        out: LinkedHashSet<Track>,
        songs: List<Track>,
        current: Track,
        limit: Int
    ) {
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
            if (!com.velomusic.app.data.Genres.compatible(current, playable)) continue
            if (out.any { RadioFilter.isSameSong(playable, it) }) continue
            out.add(playable)
        }
    }
}
