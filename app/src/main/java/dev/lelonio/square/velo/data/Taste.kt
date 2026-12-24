package dev.lelonio.square.velo.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * The personal taste profile.
 *
 * It is only ever computed from [PlayEvent]s — the songs the listener actually played on
 * this device — with a few honest weights: minutes heard count, a song that was played to
 * the end counts a little more, a song that was skipped counts a little less, and recent
 * listening counts more than a month-old session. Nothing here is guessed from genre tags
 * or invented numbers.
 *
 * The profile travels with the LK account, so the same recommendations continue on the
 * other device. All the maths is pure, so the ranking can be tested without Android.
 */
data class TasteProfile(
    val updatedAt: Long = 0L,
    /** Normalised artist name -> weight. */
    val artists: Map<String, Double> = emptyMap(),
    /** Track id (or title when there is no id) -> weight. */
    val tracks: Map<String, Double> = emptyMap(),
    /** Album name, normalised -> weight. */
    val albums: Map<String, Double> = emptyMap(),
    /** Weight per hour of day, 0..23. */
    val hours: List<Double> = List(24) { 0.0 },
    /** Weight per weekday, Monday first. */
    val weekdays: List<Double> = List(7) { 0.0 },
    val completed: Int = 0,
    val skipped: Int = 0,
    /** Playback source key -> plays. */
    val sources: Map<String, Int> = emptyMap(),
    val totalMs: Long = 0L,
    val plays: Int = 0
) {
    val isEmpty: Boolean get() = plays == 0 && tracks.isEmpty() && artists.isEmpty()

    /** How much this artist is liked, on the same scale as a track weight. */
    fun artistAffinity(name: String): Double =
        artists[normalize(name)] ?: 0.0

    /** The score a candidate song gets: its own history plus its artist's. */
    fun trackScore(track: Track): Double {
        val own = tracks[trackKey(track)] ?: tracks[normalize(track.title)] ?: 0.0
        val artist = artistAffinity(track.artist) * 0.8
        val album = albums[normalize(track.album.orEmpty())]?.times(0.3) ?: 0.0
        return own + artist + album
    }

    /** The best hour of the day for this listener, -1 when nothing is known. */
    fun favouriteHour(): Int =
        hours.indices.maxByOrNull { hours[it] }?.takeIf { hours[it] > 0.0 } ?: -1

    fun favouriteWeekday(): Int =
        weekdays.indices.maxByOrNull { weekdays[it] }?.takeIf { weekdays[it] > 0.0 } ?: -1

    fun topArtists(limit: Int = 10): List<Pair<String, Double>> =
        artists.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }

    fun toJson(): JSONObject = JSONObject().apply {
        put("v", 1)
        put("updatedAt", updatedAt)
        put("artists", JSONObject().apply { artists.forEach { (k, v) -> put(k, v) } })
        put("tracks", JSONObject().apply { tracks.forEach { (k, v) -> put(k, v) } })
        put("albums", JSONObject().apply { albums.forEach { (k, v) -> put(k, v) } })
        put("hours", JSONArray().apply { hours.forEach { put(it) } })
        put("weekdays", JSONArray().apply { weekdays.forEach { put(it) } })
        put("completed", completed)
        put("skipped", skipped)
        put("plays", plays)
        put("totalMs", totalMs)
        put("sources", JSONObject().apply { sources.forEach { (k, v) -> put(k, v) } })
    }

    companion object {
        /** Compiled once: [normalize] runs for every artist, title and album of every row. */
        private val whitespace = Regex("\\s+")

        fun normalize(raw: String?): String =
            raw.orEmpty().trim().lowercase().replace(whitespace, " ")

        fun trackKey(track: Track): String =
            if (track.id.isNotBlank()) track.id
            else normalize(track.title) + "|" + normalize(track.artist)

        fun fromJson(o: JSONObject?): TasteProfile {
            if (o == null) return TasteProfile()
            fun mapOfNumbers(name: String): Map<String, Double> {
                val obj = o.optJSONObject(name) ?: return emptyMap()
                val out = HashMap<String, Double>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optDouble(k, 0.0)
                    if (v > 0.0) out[k] = v
                }
                return out
            }

            fun doubles(name: String, size: Int): List<Double> {
                val arr = o.optJSONArray(name) ?: return List(size) { 0.0 }
                return List(size) { i -> arr.optDouble(i, 0.0) }
            }

            val src = HashMap<String, Int>()
            o.optJSONObject("sources")?.let { obj ->
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    src[k] = obj.optInt(k)
                }
            }
            return TasteProfile(
                updatedAt = o.optLong("updatedAt"),
                artists = mapOfNumbers("artists"),
                tracks = mapOfNumbers("tracks"),
                albums = mapOfNumbers("albums"),
                hours = doubles("hours", 24),
                weekdays = doubles("weekdays", 7),
                completed = o.optInt("completed"),
                skipped = o.optInt("skipped"),
                sources = src,
                totalMs = o.optLong("totalMs"),
                plays = o.optInt("plays")
            )
        }
    }
}

object Taste {

    /** Recent listening shapes the next recommendation more than a month-old session. */
    private const val DAY_MS = 24L * 60 * 60 * 1000
    private const val FRESH_DAYS = 14
    private const val WARM_DAYS = 45

    private const val COMPLETED_BONUS = 0.55
    private const val SKIPPED_PENALTY = 0.45

    fun weightOf(event: PlayEvent, now: Long): Double {
        val minutes = event.listenedMs / 60_000.0
        val ageDays = ((now - event.startedAt).coerceAtLeast(0L) / DAY_MS).toInt()
        val recency = when {
            ageDays <= FRESH_DAYS -> 1.6
            ageDays <= WARM_DAYS -> 1.2
            else -> 1.0
        }
        var weight = minutes * recency
        if (event.completed) weight += COMPLETED_BONUS
        if (event.skipped && !event.completed) weight -= SKIPPED_PENALTY
        return weight
    }

    fun compute(events: List<PlayEvent>, now: Long = System.currentTimeMillis()): TasteProfile {
        val events = ListeningScope.visible(events)
        val artists = HashMap<String, Double>()
        val tracks = HashMap<String, Double>()
        val albums = HashMap<String, Double>()
        val hours = DoubleArray(24)
        val weekdays = DoubleArray(7)
        val sources = HashMap<String, Int>()
        var completed = 0
        var skipped = 0
        var totalMs = 0L
        var plays = 0

        for (e in events) {
            if (e.listenedMs <= 0L) continue
            val weight = weightOf(e, now)
            plays++
            totalMs += e.listenedMs
            if (e.completed) completed++
            if (e.skipped) skipped++
            val artist = TasteProfile.normalize(e.artist.ifBlank { "알 수 없음" })
            artists[artist] = (artists[artist] ?: 0.0) + weight
            val key = if (e.trackId.isNotBlank()) e.trackId else TasteProfile.normalize(e.title)
            tracks[key] = (tracks[key] ?: 0.0) + weight
            e.album?.takeIf { it.isNotBlank() }?.let { album ->
                val a = TasteProfile.normalize(album)
                albums[a] = (albums[a] ?: 0.0) + weight * 0.6
            }
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = e.startedAt }
            hours[cal.get(java.util.Calendar.HOUR_OF_DAY)] += weight
            weekdays[Listening.weekdayIndex(cal)] += weight
            val src = e.sourceKind.key
            sources[src] = (sources[src] ?: 0) + 1
        }

        // Only positive tastes steer a recommendation: a song that was skipped many times
        // leaves its artist where it was instead of pushing the artist down for ever.
        return TasteProfile(
            updatedAt = now,
            artists = artists.filterValues { it > 0.0 },
            tracks = tracks.filterValues { it > 0.0 },
            albums = albums.filterValues { it > 0.0 },
            hours = hours.toList(),
            weekdays = weekdays.toList(),
            completed = completed,
            skipped = skipped,
            sources = sources,
            totalMs = totalMs,
            plays = plays
        )
    }

    /**
     * Combines two devices' profiles. When both know the same artist or song the stronger
     * signal wins instead of being added twice, so syncing the same songs from two devices
     * does not double their weight.
     */
    fun merge(a: TasteProfile, b: TasteProfile): TasteProfile {
        fun mergeMap(x: Map<String, Double>, y: Map<String, Double>): Map<String, Double> {
            if (x.isEmpty()) return y
            if (y.isEmpty()) return x
            val out = HashMap<String, Double>(x)
            y.forEach { (k, v) -> out[k] = maxOf(out[k] ?: 0.0, v) }
            return out
        }

        return TasteProfile(
            updatedAt = maxOf(a.updatedAt, b.updatedAt),
            artists = mergeMap(a.artists, b.artists),
            tracks = mergeMap(a.tracks, b.tracks),
            albums = mergeMap(a.albums, b.albums),
            hours = List(24) { maxOf(a.hours.getOrElse(it) { 0.0 }, b.hours.getOrElse(it) { 0.0 }) },
            weekdays = List(7) { maxOf(a.weekdays.getOrElse(it) { 0.0 }, b.weekdays.getOrElse(it) { 0.0 }) },
            completed = maxOf(a.completed, b.completed),
            skipped = maxOf(a.skipped, b.skipped),
            sources = (a.sources.keys + b.sources.keys).associateWith {
                maxOf(a.sources[it] ?: 0, b.sources[it] ?: 0)
            },
            totalMs = maxOf(a.totalMs, b.totalMs),
            plays = maxOf(a.plays, b.plays)
        )
    }

    /**
     * Sorts candidates by the profile, keeping the source's own order for anything the
     * profile does not know. Stable, so a shelf of equally-liked songs does not shuffle on
     * every recomposition.
     *
     * [signals] (v2.11.0) adds what the profile cannot say: how recently a song was played,
     * how often it was finished, and how often it was skipped at its first seconds. It is
     * scaled to the best candidate so it nudges the order, and a song that keeps being
     * skipped early moves down even when its old minutes are high.
     */
    fun orderTracks(
        profile: TasteProfile?,
        tracks: List<Track>,
        signals: Recommend.Signals? = null,
        satisfaction: SatisfactionProfile? = null
    ): List<Track> {
        val hasProfile = profile != null && !profile.isEmpty
        val hasSignals = signals != null && !signals.isEmpty
        val hasSatisfaction = satisfaction != null && !satisfaction.isEmpty
        if (!hasProfile && !hasSignals && !hasSatisfaction) return tracks
        // Score every track once before sorting (v2.14.9): the comparator used to call
        // trackScore() and signals.score() on both sides of every comparison, so a shelf of
        // sixty rows ran the whole profile look-up a few hundred times per publish.
        val taste = DoubleArray(tracks.size)
        val signal = DoubleArray(tracks.size)
        val sat = DoubleArray(tracks.size)
        // v2.15.13: a song in skip-streak / tired cooldown sinks below every other row.
        val cool = BooleanArray(tracks.size)
        var best = 0.0
        var bestSignal = 0.0
        var bestSat = 0.0
        for (i in tracks.indices) {
            if (hasProfile) {
                val s = profile!!.trackScore(tracks[i])
                taste[i] = s
                if (s > best) best = s
            }
            if (hasSignals) {
                val s = signals!!.score(tracks[i])
                signal[i] = s
                if (s > bestSignal) bestSignal = s
            }
            if (hasSatisfaction) {
                // v2.15.12 만족도 프록시: 30초 이상 청취·완청·좋아요·플레이리스트 저장(+),
                // 30초 미만 조기 스킵(-). The best candidate is the scale, so an early-skip
                // song carries a negative value and moves down even when its old minutes are high.
                // v2.15.13: 흥미가 떨어진 곡(연속 스킵·질림)은 뒤로, 노출만 되고 안 들은 곡은 감점.
                val s = satisfaction!!.score(tracks[i])
                sat[i] = s
                cool[i] = satisfaction.cooling(tracks[i])
                if (s > bestSat) bestSat = s
            }
        }
        val combined = DoubleArray(tracks.size) { i ->
            val t = if (hasProfile && best > 0.0) taste[i] / best else 0.0
            val s = if (hasSignals && bestSignal > 0.0) {
                (signal[i] / bestSignal).coerceIn(-1.0, 1.0)
            } else 0.0
            val m = if (hasSatisfaction) {
                // v2.15.13: 아직 양수 점수가 없는 목록에서도 노출 무시·쿨다운 같은 음수 점수가
                // 뒤로 밀릴 수 있게, 기준이 0 이하면 점수를 그대로(±1 안으로) 쓴다.
                val scale = if (bestSat > 0.0) bestSat else 1.0
                (sat[i] / scale).coerceIn(-1.0, 1.0)
            } else 0.0
            t + 0.6 * s + 0.5 * m
        }
        return tracks.indices
            .sortedWith(
                compareBy<Int> { if (hasSatisfaction) cool[it] else false }
                    .thenByDescending { combined[it] }
                    .thenBy { it }
            )
            .map { tracks[it] }
    }

    /** The same ordering for browse cards (a curated playlist named after an artist). */
    fun orderCards(profile: TasteProfile?, cards: List<BrowseCard>): List<BrowseCard> {
        if (profile == null || profile.isEmpty) return cards
        fun score(card: BrowseCard): Double {
            val title = TasteProfile.normalize(card.title + " " + card.subtitle)
            var best = 0.0
            profile.artists.forEach { (artist, weight) ->
                if (artist.length >= 2 && title.contains(artist)) best = maxOf(best, weight)
            }
            return best
        }
        return cards.withIndex()
            .sortedWith(compareByDescending<IndexedValue<BrowseCard>> { score(it.value) }.thenBy { it.index })
            .map { it.value }
    }

    /**
     * Re-orders the sections of the home screen: the songs and cards the listener already
     * likes come first inside their own shelf. The public chart is never touched.
     */
    fun orderSections(
        profile: TasteProfile?,
        sections: List<MusicSection>,
        signals: Recommend.Signals? = null,
        satisfaction: SatisfactionProfile? = null
    ): List<MusicSection> {
        if ((profile == null || profile.isEmpty) && (signals == null || signals.isEmpty) &&
            (satisfaction == null || satisfaction.isEmpty)
        ) return sections
        return sections.map { section ->
            section.copy(
                tracks = orderTracks(profile, section.tracks, signals, satisfaction),
                cards = orderCards(profile, section.cards)
            )
        }
    }
}
