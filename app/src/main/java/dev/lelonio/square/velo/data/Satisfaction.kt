package dev.lelonio.square.velo.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

/**
 * 만족도 프록시 점수 (v2.15.12) — 15일 기준 흥미 하락 감지 (v2.15.13).
 *
 * Spotify's BaRT and YouTube Music both judge a listen by what the listener did with it,
 * not by the fact that a row was tapped: thirty seconds or more actually heard, a song
 * finished, a heart pressed, a song kept in a playlist are positive, and a skip inside the
 * first thirty seconds is a clear "not this one". The old [TasteProfile] only added up the
 * minutes heard (and only positive weight), so a song skipped a dozen times at its first
 * second still counted the same as one that was played through.
 *
 * v2.15.13 narrows the memory to fifteen days and adds what "흥미가 떨어진 음악" means:
 *
 *  - **반감기 15일**: a listen fades by half every [HALF_LIFE_DAYS] days, so a song the
 *    listener stopped hearing this fortnight no longer leads on last month's minutes;
 *  - **연속 스킵 가속·쿨다운**: one early skip stays a light minus; two in a row cost
 *    [STREAK_ACCEL_2]x and hold the song out of home shelves and the auto queue for
 *    [STREAK2_COOLDOWN_DAYS] days; three in a row cost [STREAK_ACCEL_3]x and hold it out
 *    for [STREAK3_COOLDOWN_DAYS] days. Search results, a playlist the listener opens and a
 *    song they press themselves are never hidden or blocked;
 *  - **좋아요·저장도 '요즘 관심'**: the heart and the playlist entry are never touched -
 *    only the recommendation weight. A liked / saved song with no listen for
 *    [STALE_DAYS] days, or whose latest plays are mostly early skips
 *    ([RECENT_SKIP_RATE] of the last [RECENT_PLAY_WINDOW]), keeps only
 *    [STALE_SAVE_FACTOR] of its bonus, and one 30-second listen or a finish restores it;
 *  - **완청률 추세(질림)**: a song with well-finished past plays whose last
 *    [TIRED_RECENT_PLAYS] plays are a run of early skips (average under
 *    [TIRED_RECENT_AVG_MS]) is "tired" and rests for [TIRED_COOLDOWN_DAYS] days;
 *  - **아티스트 피로도**: [ARTIST_FATIGUE_STREAK] early skips of one artist in a row lower
 *    that artist for [ARTIST_FATIGUE_DAYS] days ([ARTIST_FATIGUE_DAYS_HARD] for three);
 *  - **노출 무시**: a song a home shelf showed [IGNORE_AFTER] times without a click loses
 *    a little score ([Impressions]).
 *
 * Everything here is computed on the device from what it already stores - the listens
 * ([PlayEvent]), the likes (favorites), the listener's own playlists and the shelf exposure
 * record ([ExposureState]) - with no server call and no extra file. The score of a
 * candidate song is its own satisfaction plus a share of its artist's, so a song that was
 * never heard still lands near an artist whose songs are finished and saved.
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
    val aliases: Map<String, String> = emptyMap(),
    /** Song key -> epoch millis until which home shelves / auto queue leave the song out. */
    val songCooldownUntil: Map<String, Long> = emptyMap(),
    /** Song key -> [Satisfaction.REASON_SKIP_STREAK] or [Satisfaction.REASON_TIRED]. */
    val songCooldownReason: Map<String, String> = emptyMap(),
    /** Normalised artist -> epoch millis until which the artist's share is lowered. */
    val artistFatigueUntil: Map<String, Long> = emptyMap(),
    /** Song key -> shown count (>= [Satisfaction.IGNORE_AFTER]) with no click. */
    val ignoredCounts: Map<String, Int> = emptyMap()
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && artists.isEmpty() && songCooldownUntil.isEmpty() &&
            artistFatigueUntil.isEmpty() && ignoredCounts.isEmpty()

    private fun <T> resolve(table: Map<String, T>, track: Track): T? {
        if (table.isEmpty()) return null
        table[track.id]?.let { return it }
        table[TasteProfile.normalize(track.title)]?.let { return it }
        val viaAlias = aliases[track.id] ?: aliases[TasteProfile.normalize(track.title)]
        if (viaAlias != null) table[viaAlias]?.let { return it }
        aliases[SongIdentity.key(track)]?.let { key -> table[key]?.let { return it } }
        return null
    }

    /** The satisfaction of this song, found by id, title, or a spelling learned earlier. */
    fun song(track: Track): Double = resolve(songs, track) ?: 0.0

    fun artist(name: String): Double = artists[TasteProfile.normalize(name)] ?: 0.0

    /** Epoch millis until which this song is held out of home shelves and the auto queue. */
    fun cooldownUntil(track: Track): Long = resolve(songCooldownUntil, track) ?: 0L

    /** True while the song is in its skip-streak / tired cooldown (v2.15.13). */
    fun cooling(track: Track): Boolean = cooldownUntil(track) > updatedAt

    fun cooldownReason(track: Track): String? =
        if (cooling(track)) resolve(songCooldownReason, track) else null

    /** True while this artist's songs are placed lower after repeated early skips. */
    fun artistFatigued(name: String): Boolean =
        (artistFatigueUntil[TasteProfile.normalize(name)] ?: 0L) > updatedAt

    /** How many times a recommendation shelf showed this song without a click. */
    fun ignoredShown(track: Track): Int = resolve(ignoredCounts, track) ?: 0

    fun ignored(track: Track): Boolean = ignoredShown(track) >= Satisfaction.IGNORE_AFTER

    fun ignorePenalty(track: Track): Double = Satisfaction.ignorePenalty(ignoredShown(track))

    /**
     * The score a candidate gets: its own satisfaction plus a share of its artist's, with
     * the interest-drop corrections. A cooling song sits at [Satisfaction.COOLDOWN_SCORE],
     * a fatigued artist takes [Satisfaction.ARTIST_FATIGUE_PENALTY] off the song, and a
     * song shown five times without a click loses a little ([ignorePenalty]).
     */
    fun score(track: Track): Double {
        if (cooling(track)) return Satisfaction.COOLDOWN_SCORE
        val base = song(track) + Satisfaction.ARTIST_SHARE * artist(track.artist)
        val fatigue = if (artistFatigued(track.artist)) Satisfaction.ARTIST_FATIGUE_PENALTY else 0.0
        return (base - fatigue - ignorePenalty(track)).coerceIn(Satisfaction.MIN_SCORE, Satisfaction.MAX_SCORE)
    }

    /**
     * The rows a home shelf or the auto queue may still offer: a song in cooldown is left
     * out, unless every row is cooling (then the list is kept as it is, so a shelf is never
     * emptied). Search results, a playlist the listener opens and a song they press
     * themselves never go through this.
     */
    fun usable(list: List<Track>): List<Track> {
        if (songCooldownUntil.isEmpty()) return list
        val allowed = list.filterNot { cooling(it) }
        return if (allowed.isNotEmpty()) allowed else list
    }

    /** Stable sort by [score], cooling songs last: equally known songs keep their order. */
    fun rank(list: List<Track>): List<Track> {
        if (list.size < 2 || isEmpty) return list
        return list.withIndex()
            .sortedWith(
                compareBy<IndexedValue<Track>> { cooling(it.value) }
                    .thenByDescending { score(it.value) }
                    .thenBy { it.index }
            )
            .map { it.value }
    }
}

object Satisfaction {

    private const val DAY_MS = 86_400_000.0
    private const val DAY_MS_LONG = 86_400_000L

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

    /** A listen fades by half every fifteen days (v2.15.13; it was thirty in v2.15.12). */
    const val HALF_LIFE_DAYS = 15.0

    const val MIN_SCORE = -3.0
    const val MAX_SCORE = 6.0

    // ---- v2.15.13 흥미 하락 감지 ---------------------------------------------------------

    /** Consecutive early skips of one song: the second costs 1.75x, the third and after 2.5x. */
    const val STREAK_ACCEL_2 = 1.75
    const val STREAK_ACCEL_3 = 2.5

    /** Two early skips in a row hold a song out for a week; three or more for a month. */
    const val STREAK2_COOLDOWN_DAYS = 7
    const val STREAK3_COOLDOWN_DAYS = 30

    const val REASON_SKIP_STREAK = "skip-streak"
    const val REASON_TIRED = "tired"

    /**
     * A like or a playlist save keeps only a quarter when the song is no longer being heard:
     * no listen for [STALE_DAYS] days, or the latest plays are mostly early skips.
     */
    const val STALE_DAYS = 15
    const val RECENT_SKIP_RATE = 0.5
    const val STALE_SAVE_FACTOR = 0.25
    const val SKIPPED_SAVE_FACTOR = 0.25

    /** How many of the latest plays the recent skip rate looks at. */
    const val RECENT_PLAY_WINDOW = 5

    /** 완청률 추세: well-finished past plays, the last few plays a run of early skips → tired. */
    const val TIRED_PAST_COMPLETION_RATE = 0.7
    const val TIRED_MIN_RECENT_PLAYS = 3
    const val TIRED_RECENT_PLAYS = 4
    const val TIRED_RECENT_AVG_MS = 30_000L
    const val TIRED_COOLDOWN_DAYS = 10

    /** 아티스트 피로도: two early skips in a row → 3 days, three or more → 7 days. */
    const val ARTIST_FATIGUE_STREAK = 2
    const val ARTIST_FATIGUE_STREAK_HARD = 3
    const val ARTIST_FATIGUE_DAYS = 3
    const val ARTIST_FATIGUE_DAYS_HARD = 7
    const val ARTIST_FATIGUE_PENALTY = 0.8

    /** 노출 무시: five shows without a click lower the score, more lower it a little further. */
    const val IGNORE_AFTER = Impressions.IGNORE_AFTER
    const val IGNORE_PENALTY_BASE = Impressions.PENALTY_BASE
    const val IGNORE_PENALTY_PER_EXTRA = Impressions.PENALTY_PER_EXTRA
    const val IGNORE_PENALTY_MAX = Impressions.PENALTY_MAX

    /** The score of a song in cooldown: below anything else a shelf may hold. */
    const val COOLDOWN_SCORE = -6.0

    fun decay(ageDays: Double): Double = 0.5.pow(ageDays.coerceAtLeast(0.0) / HALF_LIFE_DAYS)

    /** True when the play was left inside its first thirty seconds - the negative signal. */
    fun isEarlySkip(event: PlayEvent): Boolean =
        event.skipped && !event.completed && event.listenedMs < THIRTY_SEC_MS

    /** True when the play was heard for thirty seconds or finished: a positive listen. */
    fun isPositive(event: PlayEvent): Boolean =
        event.listenedMs > 0L && (event.completed || event.listenedMs >= THIRTY_SEC_MS)

    /** How much an early skip is multiplied by at its place in a run of early skips. */
    fun skipAcceleration(streak: Int): Double = when {
        streak >= 3 -> STREAK_ACCEL_3
        streak == 2 -> STREAK_ACCEL_2
        else -> 1.0
    }

    /** How much score a song shown [shown] times without a click loses; 0 below five. */
    fun ignorePenalty(shown: Int): Double {
        if (shown < IGNORE_AFTER) return 0.0
        val extra = shown - IGNORE_AFTER
        return (IGNORE_PENALTY_BASE + IGNORE_PENALTY_PER_EXTRA * extra).coerceAtMost(IGNORE_PENALTY_MAX)
    }

    /** What one listen is worth when nothing else is known about the song's streak. */
    fun listenValue(event: PlayEvent, now: Long = System.currentTimeMillis()): Double =
        listenValue(event, now, streak = if (isEarlySkip(event)) 1 else 0)

    /**
     * What one listen is worth: thirty seconds heard is positive, a finished song is more,
     * a skip before thirty seconds is negative and grows with its place in a run of early
     * skips ([streak] = 1 for the first, 2 for the second, 3 or more for the rest). Older
     * plays fade with the fifteen-day half-life.
     */
    fun listenValue(event: PlayEvent, now: Long, streak: Int): Double {
        if (event.listenedMs <= 0L) return 0.0
        val raw = when {
            event.completed -> COMPLETED + if (event.listenedMs >= THIRTY_SEC_MS) LISTEN_30S else 0.0
            event.listenedMs >= THIRTY_SEC_MS -> LISTEN_30S
            isEarlySkip(event) -> EARLY_SKIP * skipAcceleration(streak)
            else -> 0.0
        }
        if (raw == 0.0) return 0.0
        val ageDays = (now - event.startedAt).coerceAtLeast(0L) / DAY_MS
        return raw * decay(ageDays)
    }

    /**
     * How much of a like / playlist save bonus still counts today, 0..1.
     *
     * A song the listener is still hearing keeps all of it. A song whose newest listen is
     * older than [STALE_DAYS] days, or whose latest plays are mostly early skips
     * ([RECENT_SKIP_RATE] of the last [RECENT_PLAY_WINDOW]), keeps only
     * [STALE_SAVE_FACTOR] - the heart itself is never touched, it is just not "요즘 관심".
     * A thirty-second listen or a finished play as the newest listen restores it at once.
     * A song with no play at all (a heart pressed just now) is not punished.
     */
    fun saveFactor(plays: List<PlayEvent>, now: Long): Double {
        if (plays.isEmpty()) return 1.0
        val newest = plays.last()
        if (now - newest.startedAt > STALE_DAYS * DAY_MS_LONG) return STALE_SAVE_FACTOR
        if (!isEarlySkip(newest) && isPositive(newest)) return 1.0
        val window = plays.takeLast(RECENT_PLAY_WINDOW)
        val early = window.count { isEarlySkip(it) }
        return if (early.toDouble() / window.size >= RECENT_SKIP_RATE) SKIPPED_SAVE_FACTOR else 1.0
    }

    /**
     * Epoch millis until which a song that was heard well but is now being skipped early
     * rests as "질린 곡", or 0 when its completion trend has not dropped.
     *
     * The past plays were finished or heard past thirty seconds; the latest
     * [TIRED_RECENT_PLAYS] plays hold at least [TIRED_MIN_RECENT_PLAYS] early skips with an
     * average under [TIRED_RECENT_AVG_MS], and the newest play is an early skip (a good
     * listen restores the song at once).
     */
    fun tiredUntil(plays: List<PlayEvent>, now: Long): Long {
        if (plays.size < TIRED_MIN_RECENT_PLAYS + 1) return 0L
        val recent = plays.takeLast(TIRED_RECENT_PLAYS)
        val past = plays.dropLast(recent.size)
        if (past.isEmpty()) return 0L
        if (!isEarlySkip(recent.last())) return 0L
        val recentEarly = recent.count { isEarlySkip(it) }
        if (recentEarly < TIRED_MIN_RECENT_PLAYS) return 0L
        val avg = recent.sumOf { it.listenedMs } / recent.size
        if (avg >= TIRED_RECENT_AVG_MS) return 0L
        val pastCompletion = past.count { it.completed }.toDouble() / past.size
        val pastHeard30 = past.count { it.listenedMs >= THIRTY_SEC_MS }
        val wasLoved = pastCompletion >= TIRED_PAST_COMPLETION_RATE || pastHeard30 >= 2
        if (!wasLoved) return 0L
        val until = recent.last().startedAt + TIRED_COOLDOWN_DAYS * DAY_MS_LONG
        return if (until > now) until else 0L
    }

    /**
     * Computes the satisfaction profile from the listens, the liked songs, the songs in the
     * listener's own playlists and the shelf exposure record. [favorites], [saved] and
     * [impressions] are all optional: a caller that only has the listens still gets the
     * listen half of the score. [impressions] is song key -> times shown on a shelf without
     * a click; below [IGNORE_AFTER] it changes nothing.
     */
    fun compute(
        events: List<PlayEvent>,
        favorites: List<Track> = emptyList(),
        saved: List<Track> = emptyList(),
        now: Long = System.currentTimeMillis(),
        impressions: Map<String, Int> = emptyMap()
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

        // Chronological, so the run of early skips and the latest plays can be read directly.
        val ordered = visible.filter { it.listenedMs > 0L }.sortedBy { it.startedAt }
        val songPlays = LinkedHashMap<String, ArrayList<PlayEvent>>()
        val artistPlays = LinkedHashMap<String, ArrayList<PlayEvent>>()
        for (event in ordered) {
            val key = if (event.trackId.isNotBlank()) event.trackId else TasteProfile.normalize(event.title)
            if (key.isBlank()) continue
            songPlays.getOrPut(key) { ArrayList() }.add(event)
            if (event.trackId.isNotBlank()) aliases[event.trackId] = key
            val title = TasteProfile.normalize(event.title)
            if (title.isNotBlank()) aliases.putIfAbsent(title, key)
            val folded = SongIdentity.key(event.title, event.artist)
            if (folded.isNotBlank()) aliases.putIfAbsent(folded, key)
            val artistKey = TasteProfile.normalize(event.artist.ifBlank { "알 수 없음" })
            artistPlays.getOrPut(artistKey) { ArrayList() }.add(event)
        }

        val songCooldownUntil = HashMap<String, Long>()
        val songCooldownReason = HashMap<String, String>()
        val saveFactors = HashMap<String, Double>()

        for ((key, plays) in songPlays) {
            var streak = 0
            var lastSkipAt = 0L
            var total = 0.0
            for (event in plays) {
                val early = isEarlySkip(event)
                if (early) {
                    streak += 1
                    lastSkipAt = event.startedAt
                } else if (isPositive(event)) {
                    streak = 0
                }
                val value = listenValue(event, now, streak = if (early) streak else 0)
                total += value
                val artistKey = TasteProfile.normalize(event.artist.ifBlank { "알 수 없음" })
                artists[artistKey] = (artists[artistKey] ?: 0.0) + value
            }
            songs[key] = (songs[key] ?: 0.0) + total

            var until = 0L
            var reason: String? = null
            if (streak >= 2) {
                val days = if (streak >= 3) STREAK3_COOLDOWN_DAYS else STREAK2_COOLDOWN_DAYS
                val end = lastSkipAt + days * DAY_MS_LONG
                if (end > now) {
                    until = end
                    reason = REASON_SKIP_STREAK
                }
            }
            val tiredEnd = tiredUntil(plays, now)
            if (tiredEnd > until) {
                until = tiredEnd
                reason = REASON_TIRED
            }
            if (until > now && reason != null) {
                songCooldownUntil[key] = until
                songCooldownReason[key] = reason
            }
            saveFactors[key] = saveFactor(plays, now)
        }

        // Artist fatigue: consecutive early skips among that artist's own plays.
        val artistFatigueUntil = HashMap<String, Long>()
        for ((artistKey, plays) in artistPlays) {
            var streak = 0
            var lastSkipAt = 0L
            for (event in plays) {
                if (isEarlySkip(event)) {
                    streak += 1
                    lastSkipAt = event.startedAt
                } else if (isPositive(event)) {
                    streak = 0
                }
            }
            if (streak >= ARTIST_FATIGUE_STREAK) {
                val days = if (streak >= ARTIST_FATIGUE_STREAK_HARD) ARTIST_FATIGUE_DAYS_HARD
                else ARTIST_FATIGUE_DAYS
                val end = lastSkipAt + days * DAY_MS_LONG
                if (end > now) artistFatigueUntil[artistKey] = end
            }
        }

        // How much of a like / save bonus a track still keeps, found by its own key or the
        // spelling its plays were stored under.
        fun factorFor(track: Track): Double {
            val direct = if (track.id.isNotBlank()) track.id else TasteProfile.normalize(track.title)
            saveFactors[direct]?.let { return it }
            val viaAlias = aliases[direct]
                ?: aliases[TasteProfile.normalize(track.title)]
                ?: aliases[SongIdentity.key(track)]
            return viaAlias?.let { saveFactors[it] } ?: 1.0
        }

        // A heart and a place in a playlist are the listener's loudest positive signals; a
        // song that is both is still one song, so each is counted once. v2.15.13: the heart
        // and the playlist are never edited or removed - only the recommendation weight
        // takes the recent interest into account.
        for (track in favorites.distinctBy { SongIdentity.key(it) }) {
            val key = if (track.id.isNotBlank()) track.id else TasteProfile.normalize(track.title)
            if (key.isBlank()) continue
            val factor = factorFor(track)
            songs[key] = (songs[key] ?: 0.0) + LIKE * factor
            remember(track, key)
            val artistKey = TasteProfile.normalize(track.artist.ifBlank { "알 수 없음" })
            artists[artistKey] = (artists[artistKey] ?: 0.0) + LIKE * ARTIST_SAVE_SHARE * factor
        }
        for (track in saved.distinctBy { SongIdentity.key(it) }) {
            val key = if (track.id.isNotBlank()) track.id else TasteProfile.normalize(track.title)
            if (key.isBlank()) continue
            val factor = factorFor(track)
            songs[key] = (songs[key] ?: 0.0) + PLAYLIST_SAVE * factor
            remember(track, key)
            val artistKey = TasteProfile.normalize(track.artist.ifBlank { "알 수 없음" })
            artists[artistKey] = (artists[artistKey] ?: 0.0) + PLAYLIST_SAVE * ARTIST_SAVE_SHARE * factor
        }

        val ignored = HashMap<String, Int>()
        for ((key, shown) in impressions) {
            if (key.isNotBlank() && shown >= IGNORE_AFTER) ignored[key] = shown
        }

        return SatisfactionProfile(
            updatedAt = now,
            songs = songs,
            artists = artists,
            aliases = aliases,
            songCooldownUntil = songCooldownUntil,
            songCooldownReason = songCooldownReason,
            artistFatigueUntil = artistFatigueUntil,
            ignoredCounts = ignored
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
    @Volatile private var events: List<PlayEvent> = emptyList()

    fun refresh(state: LibraryState, now: Long = System.currentTimeMillis()) {
        favorites = Satisfaction.likedFrom(state.favorites)
        saved = Satisfaction.savedFrom(state.playlists)
        events = state.playEvents
        _profile.value = Satisfaction.compute(
            events, favorites, saved, now, ImpressionStore.ignoredCounts()
        )
    }

    fun refresh(
        events: List<PlayEvent>,
        favorites: List<Track> = this.favorites,
        saved: List<Track> = this.saved,
        now: Long = System.currentTimeMillis()
    ) {
        this.events = events
        this.favorites = favorites
        this.saved = saved
        _profile.value = Satisfaction.compute(
            events, favorites, saved, now, ImpressionStore.ignoredCounts()
        )
    }

    /**
     * Recomputes from the same listens after the shelf exposure record changed (a shelf was
     * drawn, or a song was chosen), so the ignored-song demotion is applied without waiting
     * for the next listen to be written (v2.15.13).
     */
    fun recompute(now: Long = System.currentTimeMillis()) {
        if (_profile.value == null) return
        _profile.value = Satisfaction.compute(
            events, favorites, saved, now, ImpressionStore.ignoredCounts()
        )
    }

    fun current(): SatisfactionProfile? = _profile.value

    fun clear() {
        favorites = emptyList()
        saved = emptyList()
        events = emptyList()
        _profile.value = null
    }
}
