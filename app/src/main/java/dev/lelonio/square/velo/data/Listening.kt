package dev.lelonio.square.velo.data

import org.json.JSONObject
import java.util.Calendar
import java.util.UUID

/**
 * Where a listen started. The same song reached from the home shelf, a search hit, the
 * chart or an automatic radio queue is counted under its own label, so the statistics can
 * tell which door the music came in through.
 */
enum class ListenSource(val key: String, val label: String) {
    Home("home", "홈"),
    Search("search", "검색"),
    Top100("top100", "TOP 100"),
    Queue("queue", "대기열"),
    YouTube("youtube", "유튜브"),
    Playlist("playlist", "재생목록"),
    Library("library", "보관함"),
    Radio("radio", "자동 추천"),
    Moment("recap", "Moment"),
    Other("other", "기타");

    companion object {
        fun of(key: String?): ListenSource =
            entries.firstOrNull { it.key == key } ?: Other

        fun ofLabel(label: String?): ListenSource =
            entries.firstOrNull { it.label == label } ?: Other
    }
}

/**
 * One real listen. It is written when a track starts and grows while it plays, so the
 * statistics are the time actually spent listening on this device, never an estimate.
 *
 * Every field after [listenedMs] was added in 1.5.0. They all have defaults, so a history
 * file written by an older build still reads back unchanged and simply counts as
 * "outcome unknown" for the completion and skip ratios.
 */
/** A genre guessed from the song's own text (title, artist, album), the only genre tag the
 *  catalogues reliably carry into the app. */
object Genres {
    private val rules = listOf(
        "발라드" to listOf("발라드", "ballad", "슬픈", "이별"),
        "K-Pop" to listOf("k-pop", "kpop", "아이돌", "idol"),
        "힙합" to listOf("힙합", "hip-hop", "hiphop", "rap", "랩", "feat."),
        "R&B" to listOf("r&b", "rnb", "알앤비", "neo soul"),
        "록" to listOf("록", "rock", "메탈", "metal"),
        "인디" to listOf("인디", "indie", "folk", "포크"),
        "재즈" to listOf("재즈", "jazz", "bossa"),
        "클래식" to listOf("클래식", "classic", "교향", "sonata", "nocturne"),
        "일렉트로닉" to listOf("일렉", "electronic", "edm", "house", "synth", "lo-fi", "lofi"),
        "OST" to listOf("ost", "사운드트랙", "original soundtrack", "drama"),
        "트로트" to listOf("트로트", "trot"),
        "댄스" to listOf("댄스", "dance", "club")
    )

    fun of(event: PlayEvent): String = of(event.title, event.artist, event.album)

    fun of(title: String, artist: String, album: String?): String {
        val haystack = listOfNotNull(title, artist, album)
            .joinToString(" ").lowercase()
        val hit = rules.firstOrNull { (_, words) -> words.any { haystack.contains(it) } }
        return hit?.first ?: "기타"
    }

    fun of(track: dev.lelonio.square.velo.data.Track): String = of(track.title, track.artist, track.album)

    /**
     * True when the two belong to the same neighbourhood. A song with no genre tag in its
     * text is never excluded, so the filter can only remove a clear mismatch (a ballad
     * queue taking a dance track) and never a song it simply does not know.
     */
    fun compatible(seed: dev.lelonio.square.velo.data.Track, candidate: dev.lelonio.square.velo.data.Track): Boolean {
        val a = of(seed)
        val b = of(candidate)
        if (a == "기타" || b == "기타") return true
        if (a == b) return true
        // Two halves of the same pop family may meet; a ballad and a dance track may not.
        val popFamily = setOf("K-Pop", "댄스", "힙합", "R&B", "일렉트로닉")
        return a in popFamily && b in popFamily
    }

    fun top(events: List<PlayEvent>, limit: Int = 5): List<Pair<String, Long>> {
        val sums = LinkedHashMap<String, Long>()
        events.filter { it.listenedMs > 0 }.forEach { e ->
            val genre = of(e)
            sums[genre] = (sums[genre] ?: 0L) + e.listenedMs
        }
        return sums.entries.sortedByDescending { it.value }.take(limit).map { it.key to it.value }
    }
}

data class PlayEvent(
    val id: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbnail: String?,
    /** Epoch millis of the moment the track started. */
    val startedAt: Long,
    /** Milliseconds actually heard: paused time is not counted. */
    val listenedMs: Long,
    /** Album the song belongs to, when the catalogue knew it. */
    val album: String? = null,
    /** Length of the track as reported by the player, 0 when unknown. */
    val durationMs: Long = 0L,
    /** [ListenSource.key] of the shelf or screen the song was started from. */
    val source: String = ListenSource.Other.key,
    /** Heard to the end (or the last few seconds), not skipped. */
    val completed: Boolean = false,
    /** Left well before the end on purpose. */
    val skipped: Boolean = false,
    /**
     * What kind of row was heard: a song, or a YouTube video (v2.7.0).
     *
     * The statistics leave ordinary YouTube videos out by default (the listener's own
     * choice), and this is what tells a video in the 유튜브 tab apart from a song that was
     * merely fetched through YouTube. An event written before this field existed reads as
     * a song, which is what every event that is not a video is.
     */
    val kind: String = TrackKind.MUSIC.name
) {
    val sourceKind: ListenSource get() = ListenSource.of(source)

    /** A YouTube tab video (not music): left out of the statistics unless asked for. */
    val isYoutubeVideo: Boolean
        get() = sourceKind == ListenSource.YouTube && kind != TrackKind.MUSIC.name

    /** Share of the track that was heard, 0 when its length is unknown. */
    val heardFraction: Float
        get() = if (durationMs > 0) (listenedMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("trackId", trackId)
        put("title", title)
        put("artist", artist)
        if (thumbnail != null) put("thumb", thumbnail)
        put("at", startedAt)
        put("ms", listenedMs)
        if (album != null) put("album", album)
        put("dur", durationMs)
        put("src", source)
        if (completed) put("done", true)
        if (skipped) put("skip", true)
        if (kind != TrackKind.MUSIC.name) put("kind", kind)
    }

    companion object {
        fun fromJson(o: JSONObject): PlayEvent = PlayEvent(
            id = o.optString("id").ifEmpty { UUID.randomUUID().toString().take(10) },
            trackId = o.optString("trackId"),
            title = o.optString("title"),
            artist = o.optString("artist"),
            thumbnail = o.optString("thumb").takeIf { it.isNotEmpty() },
            startedAt = o.optLong("at"),
            listenedMs = o.optLong("ms"),
            album = o.optString("album").takeIf { it.isNotEmpty() },
            durationMs = o.optLong("dur"),
            source = o.optString("src").ifEmpty { ListenSource.Other.key },
            completed = o.optBoolean("done"),
            skipped = o.optBoolean("skip"),
            kind = o.optString("kind").ifEmpty { TrackKind.MUSIC.name }
        )

        fun begin(
            track: Track,
            at: Long = System.currentTimeMillis(),
            source: ListenSource = ListenSource.Other,
            durationMs: Long = track.durationSec * 1000L
        ): PlayEvent = PlayEvent(
            id = UUID.randomUUID().toString().take(12),
            trackId = track.id,
            title = track.title,
            artist = track.artist,
            thumbnail = track.thumbnail,
            startedAt = at,
            listenedMs = 0L,
            album = track.album,
            durationMs = durationMs.coerceAtLeast(0L),
            source = source.key,
            kind = track.kind.name
        )
    }
}

/** A name with the time spent on it. */
data class ListenCount(
    val name: String,
    val ms: Long,
    val thumbnail: String? = null,
    val count: Int = 0,
    /** The playable id of the song this row stands for (tracks only). */
    val trackId: String = "",
    /** The artist behind the row, for the artist page and the recap player. */
    val artist: String = ""
)

/** One day of listening, used by the 30-day chart. */
data class DayListen(
    val epochDay: Long,
    val ms: Long,
    val plays: Int,
    /** "12/5" — the short label under a bar. */
    val label: String,
    /** 0 = Monday … 6 = Sunday. */
    val weekday: Int
)

/** One source of playback with its share of the total. */
data class SourceListen(val source: ListenSource, val ms: Long, val plays: Int)

/** The four parts of a day the app reports on. */
val TimeOfDayLabels = listOf("아침", "오후", "저녁", "심야")

data class ListeningStats(
    val totalMs: Long = 0L,
    val plays: Int = 0,
    val trackCount: Int = 0,
    val artistCount: Int = 0,
    val topArtists: List<ListenCount> = emptyList(),
    val topTracks: List<ListenCount> = emptyList(),
    /** Milliseconds per weekday, Monday first (index 0 = 월). */
    val byWeekday: List<Long> = List(7) { 0L },
    /** Milliseconds per hour of day, 0..23. */
    val byHour: List<Long> = List(24) { 0L },
    val topWeekday: Int = -1,
    val topHourStart: Int = -1,
    val distinctDays: Int = 0,
    val firstAt: Long = 0L,
    // ---- 1.5.0: everything the deeper statistics screen and the recap read ----
    val completedCount: Int = 0,
    val skippedCount: Int = 0,
    /** The last 30 local days, oldest first, with days that had no listening included. */
    val byDay: List<DayListen> = emptyList(),
    /** Milliseconds in 아침(5–11), 오후(12–17), 저녁(18–21), 심야(22–4). */
    val byTimeOfDay: List<Long> = List(4) { 0L },
    val topTimeOfDay: Int = -1,
    val sources: List<SourceListen> = emptyList(),
    /** Consecutive days ending today (or yesterday) with at least one listen. */
    val currentStreak: Int = 0,
    /** The longest run of consecutive listening days ever recorded. */
    val longestStreak: Int = 0,
    val lastAt: Long = 0L,
    /** Albums, by time spent on their songs. */
    val topAlbums: List<ListenCount> = emptyList()
) {
    val isEmpty: Boolean get() = totalMs <= 0L && plays == 0
    val totalMinutes: Long get() = totalMs / 60_000L

    /** Share of finished listens, 0 when no outcome was recorded. */
    val completionRate: Float
        get() = if (completedCount + skippedCount == 0) 0f
        else completedCount.toFloat() / (completedCount + skippedCount)

    val skipRate: Float
        get() = if (completedCount + skippedCount == 0) 0f
        else skippedCount.toFloat() / (completedCount + skippedCount)

    /** Average time heard per listening day. */
    val averageDailyMs: Long get() = if (distinctDays > 0) totalMs / distinctDays else 0L

    /** "저녁" style label for the busiest part of the day. */
    fun timeOfDayLabel(): String = when (topHourStart) {
        in 5..10 -> "아침"
        in 11..16 -> "오후"
        in 17..21 -> "저녁"
        in 22..23, in 0..4 -> "늦은 밤"
        else -> ""
    }

    fun weekdayLabel(): String =
        if (topWeekday in 0..6) KoreanWeekdays[topWeekday] else ""

    /** The label of the busiest quarter of the day, from the four-bucket split. */
    fun busiestTimeOfDayLabel(): String =
        if (topTimeOfDay in 0..3) TimeOfDayLabels[topTimeOfDay] else ""
}

val KoreanWeekdays = listOf("월요일", "화요일", "수요일", "목요일", "금요일", "토요일", "일요일")

/**
 * Which listens the statistics and the recommendations count.
 *
 * Ordinary YouTube videos are left out by default (v2.7.0, the listener's own instruction):
 * a song is a song whether it came from the catalogue or from YouTube, but a variety clip
 * watched in the 유튜브 tab is not listening and must not push an artist up the charts. The
 * setting in 설정 > 홈·추천 can bring them back.
 *
 * One global value rather than a parameter on every call: the places that count listens
 * (the statistics screen, Moment, the shelf, the time machine, the taste profile) all read
 * [`visible`], and a switch flips them together.
 */
object ListeningScope {
    @Volatile
    var includeYoutubeVideos: Boolean = false

    fun visible(events: List<PlayEvent>): List<PlayEvent> =
        if (includeYoutubeVideos) events else events.filterNot { it.isYoutubeVideo }
}

/**
 * Turns raw listens into the numbers the statistics and the recap show. Pure, so the
 * tests can hand it a fixed list of events and check every total.
 */
object Listening {

    /** Calendar.MONDAY = 2 .. SUNDAY = 1 -> 0 .. 6, Monday first. */
    fun weekdayIndex(calendar: Calendar): Int = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7

    /** Local midnight of [at] as a day number. Two events on one day share it. */
    fun localDayIndex(at: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = at
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return Math.floorDiv(cal.timeInMillis, 86_400_000L)
    }

    /** The 아침/오후/저녁/심야 bucket of an hour. */
    fun timeOfDayBucket(hour: Int): Int = when (hour) {
        in 5..11 -> 0
        in 12..17 -> 1
        in 18..21 -> 2
        else -> 3
    }

    fun aggregate(events: List<PlayEvent>, now: Long = System.currentTimeMillis()): ListeningStats {
        val events = ListeningScope.visible(events)
        val valid = events.filter { it.listenedMs > 0 }
        if (valid.isEmpty()) {
            return ListeningStats(
                plays = events.size,
                firstAt = events.minOfOrNull { it.startedAt } ?: 0L,
                byDay = dayWindow(emptyMap(), emptyMap(), now)
            )
        }
        val byWeekday = LongArray(7)
        val byHour = LongArray(24)
        val byTime = LongArray(4)
        val dayMs = HashMap<Long, Long>()
        val dayPlays = HashMap<Long, Int>()
        val artistMs = HashMap<String, Long>()
        val artistThumb = HashMap<String, String?>()
        val artistPlays = HashMap<String, Int>()
        val artistTopTrack = HashMap<String, String>()
        val trackMs = HashMap<String, Long>()
        val trackThumb = HashMap<String, String?>()
        val trackPlays = HashMap<String, Int>()
        val trackArtist = HashMap<String, String>()
        val albumMs = HashMap<String, Long>()
        val albumThumb = HashMap<String, String?>()
        val albumPlays = HashMap<String, Int>()
        val sourceMs = HashMap<ListenSource, Long>()
        val sourcePlays = HashMap<ListenSource, Int>()
        var completed = 0
        var skipped = 0

        for (e in valid) {
            val cal = Calendar.getInstance().apply { timeInMillis = e.startedAt }
            val hour = cal.get(Calendar.HOUR_OF_DAY)
            byWeekday[weekdayIndex(cal)] += e.listenedMs
            byHour[hour] += e.listenedMs
            byTime[timeOfDayBucket(hour)] += e.listenedMs
            val day = localDayIndex(e.startedAt)
            dayMs[day] = (dayMs[day] ?: 0L) + e.listenedMs
            dayPlays[day] = (dayPlays[day] ?: 0) + 1
            if (e.completed) completed++
            if (e.skipped) skipped++

            // The lists below are about songs: a YouTube video that happened to be heard is
            // counted in the hours, never ranked as the month's music (v2.10.0).
            if (!dev.lelonio.square.velo.data.OfficialMusic.isSong(e)) continue

            val artist = e.artist.ifBlank { "알 수 없음" }
            artistMs[artist] = (artistMs[artist] ?: 0L) + e.listenedMs
            artistPlays[artist] = (artistPlays[artist] ?: 0) + 1
            artistThumb.putIfAbsent(artist, e.thumbnail)
            val trackKey = e.trackId.ifBlank { e.title }
            trackMs[trackKey] = (trackMs[trackKey] ?: 0L) + e.listenedMs
            trackPlays[trackKey] = (trackPlays[trackKey] ?: 0) + 1
            trackThumb.putIfAbsent(trackKey, e.thumbnail)
            trackArtist.putIfAbsent(trackKey, e.artist)
            // The artist page wants the artist's most played song, so the running winner
            // of each artist is kept here instead of a second pass.
            val winner = artistTopTrack[artist]
            if (winner == null || (trackMs[trackKey] ?: 0L) > (trackMs[winner] ?: 0L)) {
                artistTopTrack[artist] = trackKey
            }
            val album = e.album?.takeIf { it.isNotBlank() }
            if (album != null) {
                albumMs[album] = (albumMs[album] ?: 0L) + e.listenedMs
                albumPlays[album] = (albumPlays[album] ?: 0) + 1
                albumThumb.putIfAbsent(album, e.thumbnail)
            }
            val src = e.sourceKind
            sourceMs[src] = (sourceMs[src] ?: 0L) + e.listenedMs
            sourcePlays[src] = (sourcePlays[src] ?: 0) + 1
        }

        val titles = HashMap<String, String>()
        val trackOf = HashMap<String, String>()
        valid.forEach { e ->
            val key = e.trackId.ifBlank { e.title }
            titles.putIfAbsent(key, e.title)
            trackOf.putIfAbsent(key, e.trackId)
        }

        val topArtists = artistMs.entries
            .sortedByDescending { it.value }
            .take(10)
            .map {
                val topKey = artistTopTrack[it.key]
                ListenCount(
                    name = it.key,
                    ms = it.value,
                    thumbnail = artistThumb[it.key],
                    count = artistPlays[it.key] ?: 0,
                    trackId = topKey?.let { key -> trackOf[key] }.orEmpty(),
                    artist = it.key
                )
            }
        val topTracks = trackMs.entries
            .sortedByDescending { it.value }
            .take(10)
            .map {
                ListenCount(
                    name = titles[it.key] ?: it.key,
                    ms = it.value,
                    thumbnail = trackThumb[it.key],
                    count = trackPlays[it.key] ?: 0,
                    trackId = trackOf[it.key].orEmpty(),
                    artist = trackArtist[it.key].orEmpty()
                )
            }
        val topAlbums = albumMs.entries
            .sortedByDescending { it.value }
            .take(6)
            .map { ListenCount(it.key, it.value, albumThumb[it.key], albumPlays[it.key] ?: 0) }
        val topWeekday = byWeekday.indices.maxByOrNull { byWeekday[it] } ?: -1
        val topHour = byHour.indices.maxByOrNull { byHour[it] } ?: -1
        val topTime = byTime.indices.maxByOrNull { byTime[it] } ?: -1
        val sources = sourceMs.entries
            .sortedByDescending { it.value }
            .map { SourceListen(it.key, it.value, sourcePlays[it.key] ?: 0) }
        // The streak is read against the same clock the window is built from; using the
        // wall clock here made a statistics page computed for a past moment disagree with
        // its own day list (and a test written on one day fail on the next).
        val streak = streaks(dayMs.keys, localDayIndex(now))

        return ListeningStats(
            totalMs = valid.sumOf { it.listenedMs },
            plays = valid.size,
            trackCount = trackMs.size,
            artistCount = artistMs.size,
            topArtists = topArtists,
            topTracks = topTracks,
            byWeekday = byWeekday.toList(),
            byHour = byHour.toList(),
            topWeekday = if (byWeekday.getOrElse(topWeekday) { 0L } > 0) topWeekday else -1,
            topHourStart = if (byHour.getOrElse(topHour) { 0L } > 0) topHour else -1,
            distinctDays = dayMs.size,
            firstAt = valid.minOfOrNull { it.startedAt } ?: 0L,
            completedCount = completed,
            skippedCount = skipped,
            byDay = dayWindow(dayMs, dayPlays, now),
            byTimeOfDay = byTime.toList(),
            topTimeOfDay = if (byTime.getOrElse(topTime) { 0L } > 0) topTime else -1,
            sources = sources,
            currentStreak = streak.first,
            longestStreak = streak.second,
            lastAt = valid.maxOfOrNull { it.startedAt } ?: 0L,
            topAlbums = topAlbums
        )
    }

    /** Consecutive-day runs: (the run that ends today or yesterday, the longest ever). */
    fun streaks(days: Set<Long>, today: Long = localDayIndex(System.currentTimeMillis())): Pair<Int, Int> {
        if (days.isEmpty()) return 0 to 0
        val sorted = days.sorted()
        var longest = 1
        var run = 1
        for (i in 1 until sorted.size) {
            run = if (sorted[i] == sorted[i - 1] + 1) run + 1 else 1
            if (run > longest) longest = run
        }
        var current = 0
        var cursor = if (sorted.last() == today || sorted.last() == today - 1) sorted.last() else null
        while (cursor != null && days.contains(cursor)) {
            current++
            cursor -= 1
        }
        return current to longest
    }

    /** The last [days] local days, oldest first, including the empty ones. */
    fun dayWindow(
        msByDay: Map<Long, Long>,
        playsByDay: Map<Long, Int>,
        now: Long,
        days: Int = 30
    ): List<DayListen> {
        val today = localDayIndex(now)
        val cal = Calendar.getInstance()
        return (days - 1 downTo 0).map { back ->
            val day = today - back
            cal.timeInMillis = now
            cal.add(Calendar.DAY_OF_YEAR, -back)
            DayListen(
                epochDay = day,
                ms = msByDay[day] ?: 0L,
                plays = playsByDay[day] ?: 0,
                label = "${cal.get(Calendar.MONTH) + 1}/${cal.get(Calendar.DAY_OF_MONTH)}",
                weekday = weekdayIndex(cal)
            )
        }
    }

    /** "3시간 12분" / "42분" / "38초" — the form used on every recap card. */
    fun durationLabel(ms: Long): String {
        val totalSec = ms / 1000
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        return when {
            h > 0 -> "${h}시간 ${m}분"
            m > 0 -> "${m}분"
            else -> "${totalSec}초"
        }
    }

    /** 두 자리 시: "저녁 8시" style blurbs use this. */
    fun hourLabel(hour: Int): String = when {
        hour < 0 -> ""
        hour == 0 -> "자정"
        hour in 1..11 -> "오전 ${hour}시"
        hour == 12 -> "정오"
        else -> "오후 ${hour - 12}시"
    }
}
