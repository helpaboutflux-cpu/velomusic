package com.velomusic.app.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

/**
 * 만족도 프록시 점수 (v2.15.12).
 *
 * Spotify's BaRT and YouTube Music both judge a listen by what the listener did with it,
 * not by the fact that a row was tapped: thirty seconds or more actually heard, a song
 * finished, a heart pressed, a song kept in a playlist are positive, and a skip inside the
 * first thirty seconds is a clear "not this one". The old [TasteProfile] only added up the
 * minutes heard (and only positive weight), so a song skipped a dozen times at its first
 * second still counted the same as one that was played through.
 *
 * Everything here is computed on the device from what it already stores - the listens
 * ([PlayEvent]), the likes (favorites) and the listener's own playlists - with no server
 * call and no extra file. The score of a candidate song is its own satisfaction plus a
 * share of its artist's, so a song that was never heard still lands near an artist whose
 * songs are finished and saved.
 *
 * Pure, so the rule can be checked without a phone.
 */
data class SatisfactionProfile(
    val updatedAt: Long = 0L,
    /** Song key (video id, or normalised title) -> satisfaction weight. */
    val songs: Map<String, Double> = emptyMap(),
    /** Normalised artist name -> satisfaction weight. */
    val artists: Map<String, Double> = emptyMap(),
    /** Every spelling of a heard/saved song -> the key it is stored under. */
    val aliases: Map<String, String> = emptyMap()
) {
    val isEmpty: Boolean get() = songs.isEmpty() && artists.isEmpty()

    /** The satisfaction of this song, found by id, title, or a spelling learned earlier. */
    fun song(track: Track): Double {
        songs[track.id]?.let { return it }
        songs[TasteProfile.normalize(track.title)]?.let { return it }
        val viaAlias = aliases[track.id] ?: aliases[TasteProfile.normalize(track.title)]
        if (viaAlias != null) songs[viaAlias]?.let { return it }
        aliases[SongIdentity.key(track)]?.let { songs[it]?.let { score -> return score } }
        return 0.0
    }

    fun artist(name: String): Double = artists[TasteProfile.normalize(name)] ?: 0.0

    /** The score a candidate gets: its own satisfaction plus a share of its artist's. */
    fun score(track: Track): Double =
        (song(track) + Satisfaction.ARTIST_SHARE * artist(track.artist))
            .coerceIn(Satisfaction.MIN_SCORE, Satisfaction.MAX_SCORE)

    /** Stable sort by [score]: equally known songs keep their source order. */
    fun rank(list: List<Track>): List<Track> {
        if (list.size < 2 || isEmpty) return list
        return list.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<Track>> { score(it.value) }
                    .thenBy { it.index }
            )
            .map { it.value }
    }
}

object Satisfaction {

    private const val DAY_MS = 86_400_000.0

    /** A listen counts as actually heard at thirty seconds. */
    const val THIRTY_SEC_MS = 30_000L

    /** Positive weights: heard 30s+, finished, liked, kept in a playlist. */
    const val LISTEN_30S = 0.5
    const val COMPLETED = 0.5
    const val LIKE = 2.0
    const val PLAYLIST_SAVE = 1.0

    /** Negative weights: skipped inside the first thirty seconds. */
    const val EARLY_SKIP = -1.0

    /** How much of the artist's weight a candidate song inherits. */
    const val ARTIST_SHARE = 0.35

    /** How much of a like / playlist save its artist receives too. */
    const val ARTIST_SAVE_SHARE = 0.5

    /** A listen fades by half every this many days; a like or a save does not fade. */
    const val HALF_LIFE_DAYS = 30.0

    const val MIN_SCORE = -3.0
    const val MAX_SCORE = 6.0

    fun decay(ageDays: Double): Double = 0.5.pow(ageDays.coerceAtLeast(0.0) / HALF_LIFE_DAYS)

    /** True when the play was left inside its first thirty seconds - the negative signal. */
    fun isEarlySkip(event: PlayEvent): Boolean =
        event.skipped && !event.completed && event.listenedMs < THIRTY_SEC_MS

    /**
     * What one listen is worth: thirty seconds heard is positive, a finished song is more,
     * and a skip before thirty seconds is negative. Older plays fade with the half-life.
     */
    fun listenValue(event: PlayEvent, now: Long = System.currentTimeMillis()): Double {
        if (event.listenedMs <= 0L) return 0.0
        val heard30 = event.listenedMs >= THIRTY_SEC_MS
        val raw = when {
            event.completed -> COMPLETED + if (heard30) LISTEN_30S else 0.0
            heard30 -> LISTEN_30S
            event.skipped -> EARLY_SKIP
            else -> 0.0
        }
        if (raw == 0.0) return 0.0
        val ageDays = (now - event.startedAt).coerceAtLeast(0L) / DAY_MS
        return raw * decay(ageDays)
    }

    /**
     * Computes the satisfaction profile from the listens, the liked songs and the songs in
     * the listener's own playlists. [favorites] and [saved] are both optional: a caller
     * that only has the listens still gets the listen half of the score.
     */
    fun compute(
        events: List<PlayEvent>,
        favorites: List<Track> = emptyList(),
        saved: List<Track> = emptyList(),
        now: Long = System.currentTimeMillis()
    ): SatisfactionProfile {
        val visible = ListeningScope.visible(events)
        val songs = HashMap<String, Double>()
        val artists = HashMap<String, Double>()
        val aliases = HashMap<String, String>()

        fun remember(track: Track, key: String) {
            if (track.id.isNotBlank()) aliases[track.id] = key
            val title = TasteProfile.normalize(track.title)
            if (title.isNotBlank()) aliases.putIfAbsent(title, key)
            val folded = SongIdentity.key(track.title, track.artist)
            if (folded.isNotBlank()) aliases.putIfAbsent(folded, key)
        }

        for (event in visible) {
            val value = listenValue(event, now)
            if (value == 0.0) continue
            val key = if (event.trackId.isNotBlank()) event.trackId else TasteProfile.normalize(event.title)
            if (key.isBlank()) continue
            songs[key] = (songs[key] ?: 0.0) + value
            if (event.trackId.isNotBlank()) aliases[event.trackId] = key
            val title = TasteProfile.normalize(event.title)
            if (title.isNotBlank()) aliases.putIfAbsent(title, key)
            val folded = SongIdentity.key(event.title, event.artist)
            if (folded.isNotBlank()) aliases.putIfAbsent(folded, key)
            val artist = TasteProfile.normalize(event.artist.ifBlank { "알 수 없음" })
            artists[artist] = (artists[artist] ?: 0.0) + value
        }

        // A heart and a place in a playlist are the listener's loudest positive signals; a
        // song that is both is still one song, so each is counted once.
        for (track in favorites.distinctBy { SongIdentity.key(it) }) {
            val key = if (track.id.isNotBlank()) track.id else TasteProfile.normalize(track.title)
            if (key.isBlank()) continue
            songs[key] = (songs[key] ?: 0.0) + LIKE
            remember(track, key)
            val artist = TasteProfile.normalize(track.artist.ifBlank { "알 수 없음" })
            artists[artist] = (artists[artist] ?: 0.0) + LIKE * ARTIST_SAVE_SHARE
        }
        for (track in saved.distinctBy { SongIdentity.key(it) }) {
            val key = if (track.id.isNotBlank()) track.id else TasteProfile.normalize(track.title)
            if (key.isBlank()) continue
            songs[key] = (songs[key] ?: 0.0) + PLAYLIST_SAVE
            remember(track, key)
            val artist = TasteProfile.normalize(track.artist.ifBlank { "알 수 없음" })
            artists[artist] = (artists[artist] ?: 0.0) + PLAYLIST_SAVE * ARTIST_SAVE_SHARE
        }
        return SatisfactionProfile(
            updatedAt = now,
            songs = songs,
            artists = artists,
            aliases = aliases
        )
    }

    /** The songs kept in the listener's own playlists, once each. */
    fun savedFrom(playlists: List<Playlist>): List<Track> =
        playlists.flatMap { it.tracks }
            .filter { it.kind == TrackKind.MUSIC && !it.isLocal && it.id.isNotBlank() }
            .distinctBy { SongIdentity.key(it) }

    /** The liked songs that count (songs, not local files or blank rows). */
    fun likedFrom(favorites: List<Track>): List<Track> =
        favorites.filter { it.kind == TrackKind.MUSIC && it.id.isNotBlank() }
}

/**
 * Holds the current [SatisfactionProfile] where the home and the queue can read it, refreshed
 * beside the taste profile so both pictures of the same listens never disagree.
 */
object SatisfactionCenter {

    private val _profile = MutableStateFlow<SatisfactionProfile?>(null)
    val profile: StateFlow<SatisfactionProfile?> = _profile.asStateFlow()

    /** Favorites and saved songs from the last full refresh, kept when only listens change. */
    @Volatile private var favorites: List<Track> = emptyList()
    @Volatile private var saved: List<Track> = emptyList()

    fun refresh(state: LibraryState, now: Long = System.currentTimeMillis()) {
        favorites = Satisfaction.likedFrom(state.favorites)
        saved = Satisfaction.savedFrom(state.playlists)
        _profile.value = Satisfaction.compute(state.playEvents, favorites, saved, now)
    }

    fun refresh(
        events: List<PlayEvent>,
        favorites: List<Track> = this.favorites,
        saved: List<Track> = this.saved,
        now: Long = System.currentTimeMillis()
    ) {
        this.favorites = favorites
        this.saved = saved
        _profile.value = Satisfaction.compute(events, favorites, saved, now)
    }

    fun current(): SatisfactionProfile? = _profile.value

    fun clear() {
        favorites = emptyList()
        saved = emptyList()
        _profile.value = null
    }
}
