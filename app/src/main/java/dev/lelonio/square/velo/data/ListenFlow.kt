package dev.lelonio.square.velo.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Calendar

/**
 * Where this listening sits: the time of day, the mood of the last two hours, and the songs
 * that were skipped away (v2.6.0).
 *
 * The taste profile already knows what the listener likes; this knows what they are doing
 * now. The radio uses both, so the song after a skipped ballad at one in the morning is not
 * another ballad from the same artist - and the songs heard on a quiet evening lead the
 * evening queue.
 *
 * Everything is computed from the listens the player wrote. Nothing is invented, and a
 * listener with no history gets [EMPTY], which changes no order at all.
 */
data class ListenContext(
    /** The hour bucket the listening is happening in. */
    val slot: DaySlot = DaySlot.Afternoon,
    /** Genre -> weight of the last two hours, the strongest at 1.0. */
    val recentGenres: Map<String, Double> = emptyMap(),
    /** Genre -> weight of this same bucket across the whole history, strongest at 1.0. */
    val slotGenres: Map<String, Double> = emptyMap(),
    /** Track ids skipped in the last week. */
    val skipped: Set<String> = emptySet(),
    /** Artists skipped in the last week, normalised. */
    val skippedArtists: Set<String> = emptySet(),
    /** The artist of the last listen, normalised. */
    val recentArtist: String = ""
) {
    val isEmpty: Boolean
        get() = recentGenres.isEmpty() && slotGenres.isEmpty() && skipped.isEmpty() &&
            skippedArtists.isEmpty() && recentArtist.isBlank()

    /**
     * How much this song belongs to now, -0.9 .. 1.0. A skipped song is pushed back and a
     * skipped artist is nudged back; a genre that was playing a moment ago and a genre that
     * usually plays at this hour pull forward, the recent one the harder.
     */
    fun score(track: Track): Double {
        val genre = Genres.of(track)
        val recent = recentGenres[genre] ?: 0.0
        val slot = slotGenres[genre] ?: 0.0
        var value = recent * 0.62 + slot * 0.38
        val id = TasteProfile.trackKey(track)
        if (id in skipped || TasteProfile.normalize(track.title) in skipped) value -= 0.9
        if (TasteProfile.normalize(track.artist) in skippedArtists) value -= 0.35
        if (recentArtist.isNotBlank() && TasteProfile.normalize(track.artist) == recentArtist) {
            value += 0.12
        }
        return value.coerceIn(-0.9, 1.0)
    }

    companion object {
        val EMPTY = ListenContext()
    }
}

/** The four moods of a day the queue answers to. */
enum class DaySlot(val label: String) {
    Dawn("새벽"),
    Morning("아침"),
    Afternoon("오후"),
    Evening("저녁"),
    Night("밤");

    companion object {
        /** 0-5 새벽, 6-11 아침, 12-17 오후, 18-21 저녁, 22-23 밤. */
        fun of(hour: Int): DaySlot = when (hour.coerceIn(0, 23)) {
            in 0..5 -> Dawn
            in 6..11 -> Morning
            in 12..17 -> Afternoon
            in 18..21 -> Evening
            else -> Night
        }
    }
}

object ListenFlow {

    private const val HOUR_MS = 3_600_000L
    private const val DAY_MS = 86_400_000L

    /** The last two hours are the present; older listening is the profile's job. */
    const val RECENT_MS = 2 * HOUR_MS

    /** A skip is remembered for a week - long enough to matter, not a life sentence. */
    const val SKIP_DAYS = 7

    fun of(events: List<PlayEvent>, now: Long = System.currentTimeMillis()): ListenContext {
        if (events.isEmpty()) return ListenContext.EMPTY
        val hour = Calendar.getInstance().apply { timeInMillis = now }
            .get(Calendar.HOUR_OF_DAY)
        val slot = DaySlot.of(hour)
        val recentFrom = now - RECENT_MS
        val skipFrom = now - SKIP_DAYS * DAY_MS

        val recent = HashMap<String, Double>()
        val slotGenres = HashMap<String, Double>()
        val skipped = HashSet<String>()
        val skippedArtists = HashSet<String>()
        var recentArtist = ""
        var lastAt = Long.MIN_VALUE

        for (e in events) {
            if (e.listenedMs <= 0L) continue
            val genre = Genres.of(e)
            if (e.startedAt >= recentFrom) {
                recent[genre] = (recent[genre] ?: 0.0) + e.listenedMs / 60_000.0 + 0.5
            }
            val at = Calendar.getInstance().apply { timeInMillis = e.startedAt }
            if (DaySlot.of(at.get(Calendar.HOUR_OF_DAY)) == slot) {
                slotGenres[genre] = (slotGenres[genre] ?: 0.0) + e.listenedMs / 60_000.0
            }
            if (e.skipped && !e.completed && e.startedAt >= skipFrom) {
                if (e.trackId.isNotBlank()) skipped.add(e.trackId)
                if (e.artist.isNotBlank()) skippedArtists.add(TasteProfile.normalize(e.artist))
            }
            if (e.startedAt > lastAt) {
                lastAt = e.startedAt
                recentArtist = TasteProfile.normalize(e.artist)
            }
        }

        return ListenContext(
            slot = slot,
            recentGenres = normalise(recent),
            slotGenres = normalise(slotGenres),
            skipped = skipped,
            skippedArtists = skippedArtists,
            recentArtist = recentArtist
        )
    }

    /** Scales a genre map so its strongest genre is 1.0, so old and new sessions compare. */
    private fun normalise(raw: Map<String, Double>): Map<String, Double> {
        val best = raw.values.maxOrNull() ?: 0.0
        if (best <= 0.0) return emptyMap()
        return raw.mapValues { (_, v) -> (v / best).coerceIn(0.0, 1.0) }
    }

    /**
     * Re-orders candidates by [profile] and [context] together.
     *
     * The profile keeps its old weight (its best candidate scores 1, scaled), the context
     * adds at most 1, and the source's own order keeps a hand in (1.6 / (index + 2)) so a
     * queue still starts near the song it grew from. An empty context leaves the order
     * exactly as the profile alone left it.
     *
     * [signals] (v2.11.0) adds the sharper half of the same history: how much of each play
     * was heard, how often the song was finished or skipped at its first seconds, and how
     * recently it was played. It is scaled to the best candidate like the profile, so it
     * nudges an order rather than replacing it - and a song that keeps being skipped early
     * carries a negative value, which is the one thing the profile alone could not say.
     */
    fun rank(
        profile: TasteProfile?,
        list: List<Track>,
        context: ListenContext?,
        signals: Recommend.Signals? = null,
        satisfaction: SatisfactionProfile? = null
    ): List<Track> {
        val ctx = context ?: ListenContext.EMPTY
        val hasSignals = signals != null && !signals.isEmpty
        val hasSatisfaction = satisfaction != null && !satisfaction.isEmpty
        if (list.size < 2) return list
        if ((profile == null || profile.isEmpty) && ctx.isEmpty && !hasSignals && !hasSatisfaction) return list
        val best = if (profile == null || profile.isEmpty) 0.0 else list.maxOf { profile.trackScore(it) }
        val signalBest = if (hasSignals) list.maxOf { signals!!.score(it) } else 0.0
        val satBest = if (hasSatisfaction) list.maxOf { satisfaction!!.score(it) } else 0.0
        // v2.15.13: 흥미가 떨어진 곡(연속 스킵·질림 쿨다운)은 다른 곡들 뒤로 민다.
        val cool = BooleanArray(list.size) { i -> hasSatisfaction && satisfaction!!.cooling(list[i]) }
        return list.withIndex()
            .sortedWith(
                compareBy<IndexedValue<Track>> { cool[it.index] }
                    .thenByDescending {
                        val taste = if (best > 0.0) profile!!.trackScore(it.value) / best else 0.0
                        val signal = if (hasSignals && signalBest > 0.0) {
                            (signals!!.score(it.value) / signalBest).coerceIn(-1.0, 1.0)
                        } else 0.0
                        // v2.15.12 만족도 프록시(청취 30초·완청·저장 +, 조기 스킵 -)도 같은 비중으로
                        // 큐 순서를 nudges it, never replaces the seed's own source order.
                        val sat = if (hasSatisfaction) {
                            // v2.15.13: 양수 점수가 없어도 음수 점수(노출 무시·쿨다운)는 뒤로 민다.
                            val scale = if (satBest > 0.0) satBest else 1.0
                            (satisfaction!!.score(it.value) / scale).coerceIn(-1.0, 1.0)
                        } else 0.0
                        taste + ctx.score(it.value) + 0.55 * signal + 0.5 * sat + 1.6 / (it.index + 2.0)
                    }
                    .thenBy { it.index }
            )
            .map { it.value }
    }
}

/**
 * Holds the context of the current session, refreshed wherever the taste profile is: the
 * player and the radio read the same object, so the queue never disagrees with the hour.
 */
object FlowCenter {
    private val _context = MutableStateFlow(ListenContext.EMPTY)
    val context: StateFlow<ListenContext> = _context.asStateFlow()

    fun refresh(events: List<PlayEvent>, now: Long = System.currentTimeMillis()) {
        _context.value = ListenFlow.of(events, now)
    }

    fun current(): ListenContext = _context.value

    /** Drops the session's context: a profile switch, so nothing carries over (v2.15.1). */
    fun clear() {
        _context.value = ListenContext.EMPTY
    }
}
