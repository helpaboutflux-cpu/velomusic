package dev.lelonio.square.velo.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.pow

/**
 * What the listens say about one song, and how much they say it today (v2.11.0).
 *
 * [TasteProfile] answers "how much does this listener like this artist" from the minutes
 * heard. That answer is honest but blunt: a song played forty times two months ago and a
 * song played three times this week scored the same, and a song that was skipped a dozen
 * times at its first second still counted, because the profile only keeps positive weight.
 * The listener's report - "많이 들은 곡만 추천하지 말고, 얼마나 듣고 넘기는지도 봐줘" - is
 * about exactly those two holes.
 *
 * So this keeps a second, sharper picture of the same listens:
 *
 *  - **완청률/조기 스킵률**: how much of each play was actually heard, how often the song was
 *    finished, and how often it was left inside its first few seconds. A finished song is
 *    worth more than a song abandoned half way, and an early skip is worth *less than
 *    nothing* - it is the listener saying "not this one";
 *  - **요즘도 듣는지**: every play is weighted by how old it is, halving every
 *    [HALF_LIFE_DAYS] days, and the plays of the last [RECENT_DAYS] days are counted
 *    separately. A song that is being played this week outranks a song from the summer;
 *  - **감쇠**: the same half-life makes an old favourite fade on its own instead of sitting
 *    at the top of every shelf for ever, and a taste that *dropped* (skips after a run of
 *    plays) sinks instead of being propped up by the old minutes.
 *
 * Pure, so the whole ranking can be checked without a phone ([dev.lelonio.square.velo.V2110Test]).
 */
object Recommend {

    private const val DAY_MS = 86_400_000.0

    /** A weight halves every this many days. Three weeks: a month-old favourite still counts. */
    const val HALF_LIFE_DAYS = 21.0

    /** Plays inside this window are "요즘 듣는" plays and get their own small bonus. */
    const val RECENT_DAYS = 14

    /** A skip inside this much of the song is an early skip, whatever the length. */
    const val EARLY_SKIP_MS = 30_000L

    /** A skip before this much of the song has played is an early skip too. */
    const val EARLY_SKIP_FRACTION = 0.25f

    /** What one play is worth, before decay: finished, abandoned early, left near the end. */
    const val FINISHED = 0.8
    const val FINISHED_PER_HEARD = 0.6
    const val EARLY_SKIP = -1.0
    const val LATE_SKIP = 0.15
    const val UNKNOWN_BASE = 0.15
    const val UNKNOWN_PER_HEARD = 0.7

    /** A little extra for a song that is being played again this fortnight. */
    const val RECENT_PLAY_BONUS = 0.12
    const val RECENT_PLAY_CAP = 5

    /** How much of a candidate's score its artist may add, on top of the song's own. */
    const val ARTIST_SHARE = 0.4

    /** The range a score may reach, so one very old favourite cannot flatten a shelf. */
    const val MIN_SCORE = -2.5
    const val MAX_SCORE = 3.0

    /** 1.0 today, 0.5 in [HALF_LIFE_DAYS] days, a quarter in six weeks. */
    fun decay(ageDays: Double): Double =
        0.5.pow((ageDays.coerceAtLeast(0.0)) / HALF_LIFE_DAYS)

    /** True when this play was left almost as soon as it started - the negative signal. */
    fun isEarlySkip(event: PlayEvent): Boolean {
        if (!event.skipped || event.completed) return false
        return event.listenedMs < EARLY_SKIP_MS || event.heardFraction < EARLY_SKIP_FRACTION
    }

    /**
     * What one listen is worth now, in roughly -1.0 .. 1.4.
     *
     * A finished song is worth the most; a song left near its end is worth a little (it is
     * not a rejection); a song skipped inside its first seconds is worth less than zero. All
     * of them fade with age, so a song that stopped being played stops leading.
     */
    fun value(event: PlayEvent, now: Long = System.currentTimeMillis()): Double {
        if (event.listenedMs <= 0L) return 0.0
        val ageDays = (now - event.startedAt).coerceAtLeast(0L) / DAY_MS
        val fade = decay(ageDays)
        val heard = if (event.durationMs > 0L) {
            (event.listenedMs.toDouble() / event.durationMs).coerceIn(0.0, 1.0)
        } else {
            (event.listenedMs / 180_000.0).coerceIn(0.0, 1.0)
        }
        return when {
            event.completed -> fade * (FINISHED + FINISHED_PER_HEARD * heard)
            isEarlySkip(event) -> fade * EARLY_SKIP
            event.skipped -> fade * LATE_SKIP
            else -> fade * (UNKNOWN_BASE + UNKNOWN_PER_HEARD * heard)
        }
    }

    /**
     * The profile of one song or one artist: the same fields for both, so an artist's average
     * can be read from the same shape as a song's own.
     */
    data class Signal(
        val key: String,
        val plays: Int = 0,
        val completed: Int = 0,
        val skipped: Int = 0,
        val earlySkips: Int = 0,
        val listenedMs: Long = 0L,
        /** Plays inside [RECENT_DAYS]; "요즘도 듣는지". */
        val recentPlays: Int = 0,
        val firstAt: Long = 0L,
        val lastAt: Long = 0L,
        /** Sum of [value] of every play, decayed to now. */
        val score: Double = 0.0
    ) {
        val completionRate: Double
            get() = if (completed + skipped == 0) 0.0 else completed.toDouble() / (completed + skipped)

        val earlySkipRate: Double
            get() = if (plays == 0) 0.0 else earlySkips.toDouble() / plays

        /** Nothing has ever been heard: a song to introduce, not to replay. */
        val unheard: Boolean get() = plays == 0

        /** The average worth of one play, in the same -1.0 .. 1.4 range as one listen. */
        val average: Double get() = if (plays == 0) 0.0 else score / plays
    }

    /** One listener's signals, keyed by video id / title and by normalised artist name. */
    data class Signals(
        val songs: Map<String, Signal> = emptyMap(),
        val artists: Map<String, Signal> = emptyMap(),
        /**
         * Every spelling of a heard song - its id, its normalised title, and the key its
         * Korean and English titles fold to - mapped to the signal it belongs to. The
         * "새로 들어보기" shelf and the ranking both read this one map.
         */
        val aliases: Map<String, String> = emptyMap(),
        val updatedAt: Long = 0L
    ) {
        val isEmpty: Boolean get() = songs.isEmpty() && artists.isEmpty()

        /** The signal of this song, by id, by title, or by the song's own shared key. */
        fun song(track: Track): Signal? {
            songs[track.id]?.let { return it }
            songs[TasteProfile.normalize(track.title)]?.let { return it }
            val viaAlias = aliases[track.id] ?: aliases[TasteProfile.normalize(track.title)]
            if (viaAlias != null) songs[viaAlias]?.let { return it }
            return aliases[SongIdentity.key(track)]?.let { songs[it] }
        }

        fun artist(name: String): Signal? = artists[TasteProfile.normalize(name)]

        /** Every id, title and folded title this listener has heard, for 새로 들어보기. */
        fun heardKeys(): Set<String> = aliases.keys

        /** True when this song has been heard at least once on this device. */
        fun heard(track: Track): Boolean = song(track) != null

        /**
         * How much this candidate deserves a place now: its own plays (decayed, and with the
         * skips subtracted), a small bonus for being played this fortnight, and a share of
         * its artist's average so a song that was never heard still lands near artists the
         * listener keeps.
         */
        fun score(track: Track): Double {
            var value = song(track)?.let { s ->
                s.score + RECENT_PLAY_BONUS * s.recentPlays.coerceAtMost(RECENT_PLAY_CAP)
            } ?: 0.0
            artist(track.artist)?.let { a ->
                value += ARTIST_SHARE * a.average
            }
            return value.coerceIn(MIN_SCORE, MAX_SCORE)
        }

        /**
         * Sorts candidates by [score], keeping the source's own order between equals.
         *
         * A stable sort on purpose: two songs the profile knows equally well do not swap
         * places every time a shelf is redrawn.
         */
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

    /**
     * Reads every listen once and keeps both pictures - one per song, one per artist.
     *
     * The song is keyed the way [PlayEvent] and [TasteProfile] key it: its video id when the
     * event had one, its normalised title otherwise. The title is kept beside the key so a
     * candidate that arrived under the Korean spelling can still find the plays whose event
     * was written under the English one ([SongIdentity] folds the pair).
     */
    fun compute(events: List<PlayEvent>, now: Long = System.currentTimeMillis()): Signals {
        val visible = ListeningScope.visible(events)
        val songPlays = LinkedHashMap<String, MutableList<PlayEvent>>()
        val artistPlays = LinkedHashMap<String, MutableList<PlayEvent>>()
        val aliases = HashMap<String, String>()
        for (event in visible) {
            if (event.listenedMs <= 0L) continue
            val songKey = if (event.trackId.isNotBlank()) event.trackId
            else TasteProfile.normalize(event.title)
            songPlays.getOrPut(songKey) { ArrayList() }.add(event)
            if (event.trackId.isNotBlank()) aliases[event.trackId] = songKey
            val title = TasteProfile.normalize(event.title)
            if (title.isNotBlank()) aliases.putIfAbsent(title, songKey)
            val folded = SongIdentity.key(event.title, event.artist)
            if (folded.isNotBlank()) aliases.putIfAbsent(folded, songKey)
            val artist = TasteProfile.normalize(event.artist.ifBlank { "알 수 없음" })
            artistPlays.getOrPut(artist) { ArrayList() }.add(event)
        }
        return Signals(
            songs = songPlays.mapValues { (key, plays) -> signalOf(key, plays, now) },
            artists = artistPlays.mapValues { (key, plays) -> signalOf(key, plays, now) },
            aliases = aliases,
            updatedAt = now
        )
    }

    private fun signalOf(key: String, plays: List<PlayEvent>, now: Long): Signal {
        var completed = 0
        var skipped = 0
        var early = 0
        var ms = 0L
        var recent = 0
        var first = Long.MAX_VALUE
        var last = 0L
        var score = 0.0
        val recentFrom = now - (RECENT_DAYS * 86_400_000L)
        for (e in plays) {
            if (e.completed) completed++
            if (e.skipped) skipped++
            if (isEarlySkip(e)) early++
            ms += e.listenedMs
            if (e.startedAt >= recentFrom) recent++
            if (e.startedAt < first) first = e.startedAt
            if (e.startedAt > last) last = e.startedAt
            score += value(e, now)
        }
        return Signal(
            key = key,
            plays = plays.size,
            completed = completed,
            skipped = skipped,
            earlySkips = early,
            listenedMs = ms,
            recentPlays = recent,
            firstAt = if (first == Long.MAX_VALUE) 0L else first,
            lastAt = last,
            score = score
        )
    }
}

/**
 * Holds [Recommend.Signals] where the player and the radio can read them, refreshed wherever
 * the taste profile is, so an ordering never disagrees with the listens it came from.
 */
object RecommendCenter {
    private val _signals = MutableStateFlow<Recommend.Signals?>(null)
    val signals: StateFlow<Recommend.Signals?> = _signals.asStateFlow()

    fun refresh(events: List<PlayEvent>, now: Long = System.currentTimeMillis()) {
        _signals.value = Recommend.compute(events, now)
    }

    fun current(): Recommend.Signals? = _signals.value

    /** Drops the computed signals: a profile switch, so nothing carries over (v2.15.1). */
    fun clear() {
        _signals.value = null
    }
}
