package dev.lelonio.square.velo.data

import java.util.Calendar

/**
 * The Moment home's shelf: the albums of a period, standing on it as covers.
 *
 * Everything is read from the listens the player wrote ([PlayEvent]) - never from a guess.
 * An album is the one the catalogue named on the row; a song without an album stands as a
 * single, under its own title, so a listener whose rows carry no album tag still sees the
 * music they played instead of an empty shelf.
 *
 * The calculation is pure, so the home, the shelf's own page and the tests read the same
 * numbers.
 */

/** The period the Moment home is showing. */
enum class ShelfRange(val label: String, val detail: String, val months: Int) {
    Month1("최근 1개월", "이번 달과 지난달의 음악", 1),
    Month3("최근 3개월", "분기 동안 들은 음악", 3),
    Month6("최근 6개월", "반년 동안 들은 음악", 6),
    Year("올해", "1월 1일부터 오늘까지", 0),
    /** The whole shelf the history holds, however far back it goes (v2.12.0). */
    All("전체", "처음 들은 날부터 지금까지", 0);

    companion object {
        fun of(name: String?): ShelfRange = entries.firstOrNull { it.name == name } ?: Month1
    }
}

/** How the shelf is ordered. */
enum class ShelfSort(val label: String) {
    MostPlayed("많이 들은 순"),
    Recent("최신순"),
    Title("이름순");

    companion object {
        fun of(name: String?): ShelfSort = entries.firstOrNull { it.name == name } ?: MostPlayed
    }
}

/**
 * How the shelf draws each record (v2.12.0).
 *
 * Cd wraps every album and single in a disc - a centre hole, the rings of a disc and a
 * sleeve behind it - laid three to a row so the circle has room. Cover is the picture
 * itself, four to a row, the way the shelf stood before. The listener chose the disc as
 * the default and the cover as the alternative, both from the shelf's own 더보기.
 */
enum class ShelfStyle(val label: String, val detail: String) {
    Cd("CD판", "커버를 CD 디스크와 슬리브로 감쌉니다 · 한 줄에 3개"),
    Cover("커버 이미지", "앨범 커버를 그대로 세웁니다 · 한 줄에 4개");

    /** Discs stand three to a row, covers four. */
    val perRow: Int get() = if (this == Cd) 3 else 4

    companion object {
        fun of(name: String?): ShelfStyle = entries.firstOrNull { it.name == name } ?: Cd
    }
}

/** What kind of record a shelf item is: a whole album, or a song standing alone. */
enum class ShelfKind(val label: String) {
    All("전체"),
    Album("앨범"),
    Single("싱글");

    companion object {
        fun of(name: String?): ShelfKind = entries.firstOrNull { it.name == name } ?: All
    }
}

/**
 * The shelf's filter (v2.12.0): the practical choices the listener asked for instead of a
 * month chip row - the kind of record, one artist, and whether to keep only the items that
 * have a diary of their own. The period and the order stay their own switches.
 */
data class ShelfFilter(
    val kind: ShelfKind = ShelfKind.All,
    val artist: String? = null,
    val diaryOnly: Boolean = false
) {
    /** True when the filter leaves the whole shelf as it is. */
    val isDefault: Boolean get() = kind == ShelfKind.All && artist == null && !diaryOnly

    /** How many choices are on, for the filter key's badge. */
    val activeCount: Int
        get() = (if (kind != ShelfKind.All) 1 else 0) +
            (if (artist != null) 1 else 0) +
            (if (diaryOnly) 1 else 0)
}

/** One cover on the shelf: an album, and what this period did with it. */
data class ShelfAlbum(
    /** Album name, or the song's own title for a single. */
    val title: String,
    val artist: String,
    val art: String?,
    /** The period's listens, all of it. */
    val plays: Int,
    val listenedMs: Long,
    /** The first and the last time it was heard inside the period. */
    val firstAt: Long,
    val lastAt: Long,
    /** The songs of the album this period heard, playable in their own order. */
    val tracks: List<Track>,
    /** True when the row had no album name and stands alone. */
    val single: Boolean = false
) {
    val key: String get() = (if (single) "s:" else "a:") + title.lowercase() + "|" + artist.lowercase()

    val minutes: Long get() = listenedMs / 60_000L
}

/** What the period's hero card prints. */
data class MomentSummary(
    val plays: Int = 0,
    val listenedMs: Long = 0L,
    val songs: Int = 0,
    val artists: Int = 0,
    /** The period's most played cover, for the card's artwork. */
    val cover: String? = null,
    val topTitle: String = ""
) {
    val isEmpty: Boolean get() = plays == 0 || listenedMs <= 0L
    val minutes: Long get() = listenedMs / 60_000L
    val hours: String
        get() = String.format(java.util.Locale.KOREA, "%.1f", listenedMs / 3_600_000.0)
}

object MomentShelf {

    /** Local midnight at the start of the period [range] describes, ending now. */
    fun startOf(range: ShelfRange, now: Long): Long {
        val cal = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        when (range) {
            // A calendar month back rather than thirty days: "최근 1개월" on the 8th of
            // December is the 8th of November, the way a person counts it.
            ShelfRange.Month1 -> cal.add(Calendar.MONTH, -1)
            ShelfRange.Month3 -> cal.add(Calendar.MONTH, -3)
            ShelfRange.Month6 -> cal.add(Calendar.MONTH, -6)
            ShelfRange.Year -> {
                cal.set(Calendar.DAY_OF_MONTH, 1)
                cal.set(Calendar.MONTH, Calendar.JANUARY)
            }
            // 전체 has no start: every listen the library kept is on the shelf.
            ShelfRange.All -> return 0L
        }
        return cal.timeInMillis
    }

    /** The listens of the period, inside [startOf]..now, with real time heard. */
    fun eventsIn(events: List<PlayEvent>, range: ShelfRange, now: Long): List<PlayEvent> {
        val start = startOf(range, now)
        // The shelf is a shelf of records: an ordinary YouTube video - a vlog, a stage cut,
        // a short - that was watched in the 유튜브 tab is not an album and does not stand on
        // it (v2.9.0). Its own listens stay in the statistics; only this shelf leaves it out.
        return events.filter {
            it.startedAt in start..now && it.listenedMs > 0L && isMusicRow(it)
        }
    }

    /** A song row: not an ordinary YouTube video, and not a short. */
    fun isMusicRow(event: PlayEvent): Boolean =
        event.kind == TrackKind.MUSIC.name && !event.isYoutubeVideo

    /** The shelf, most played first, one row per album. */
    fun albums(events: List<PlayEvent>, range: ShelfRange, now: Long): List<ShelfAlbum> {
        val inside = eventsIn(ListeningScope.visible(events), range, now)
        if (inside.isEmpty()) return emptyList()
        val groups = LinkedHashMap<String, MutableList<PlayEvent>>()
        for (e in inside) {
            val album = e.album?.trim().orEmpty()
            val key = if (album.isBlank()) {
                "single|" + TasteProfile.normalize(e.title) + "|" + TasteProfile.normalize(e.artist)
            } else {
                "album|" + TasteProfile.normalize(album) + "|" + TasteProfile.normalize(e.artist)
            }
            groups.getOrPut(key) { ArrayList() }.add(e)
        }
        val out = ArrayList<ShelfAlbum>(groups.size)
        for ((key, rows) in groups) {
            val single = key.startsWith("single|")
            val first = rows.minByOrNull { it.startedAt } ?: continue
            val album = first.album?.trim().orEmpty()
            val title = if (single || album.isBlank()) first.title else album
            if (title.isBlank()) continue
            // One row per song, in the order the album was heard the first time.
            val bySong = LinkedHashMap<String, PlayEvent>()
            for (row in rows.sortedBy { it.startedAt }) {
                val songKey = row.trackId.ifBlank { TasteProfile.normalize(row.title) }
                bySong.getOrPut(songKey) { row }
            }
            val tracks = bySong.values.map { it.asTrack() }
            out.add(
                ShelfAlbum(
                    title = title,
                    artist = first.artist,
                    art = rows.firstNotNullOfOrNull { it.thumbnail },
                    plays = rows.size,
                    listenedMs = rows.sumOf { it.listenedMs },
                    firstAt = first.startedAt,
                    lastAt = rows.maxOf { it.startedAt },
                    tracks = tracks,
                    single = single || album.isBlank()
                )
            )
        }
        return out.sortedWith(compareByDescending<ShelfAlbum> { it.plays }.thenBy { it.title })
    }

    /**
 * The shelf after the filter: the kind of record, one artist, and the items that carry a
 * diary. Pure, so the home, the full page and the tests see the same shelf.
 */
    fun filtered(
        albums: List<ShelfAlbum>,
        filter: ShelfFilter,
        diaryKeys: Set<String> = emptySet()
    ): List<ShelfAlbum> = albums.filter { album ->
        val kindOk = when (filter.kind) {
            ShelfKind.All -> true
            ShelfKind.Album -> !album.single
            ShelfKind.Single -> album.single
        }
        val artistOk = filter.artist?.let { it.equals(album.artist.trim(), true) } ?: true
        val diaryOk = !filter.diaryOnly || album.key in diaryKeys
        kindOk && artistOk && diaryOk
    }

    /** The artists of a shelf, each once, in the order the shelf is read. */
    fun artists(albums: List<ShelfAlbum>): List<String> = albums
        .map { it.artist.trim() }
        .filter { it.isNotEmpty() }
        .distinctBy { it.lowercase() }

    /** The shelf in the order the chips ask for. */
    fun sorted(albums: List<ShelfAlbum>, sort: ShelfSort): List<ShelfAlbum> = when (sort) {
        ShelfSort.MostPlayed -> albums.sortedWith(
            compareByDescending<ShelfAlbum> { it.plays }
                .thenByDescending { it.listenedMs }
                .thenBy { it.title }
        )
        // Newest first listen first: "최신순" is about when the music arrived, not when it
        // was last touched, so an old favourite played yesterday keeps its old place.
        ShelfSort.Recent -> albums.sortedWith(
            compareByDescending<ShelfAlbum> { it.firstAt }.thenBy { it.title }
        )
        ShelfSort.Title -> albums.sortedWith(
            compareBy<ShelfAlbum> { it.title.lowercase() }.thenBy { it.artist.lowercase() }
        )
    }

    /** The hero card's numbers for the same period. */
    fun summary(events: List<PlayEvent>, range: ShelfRange, now: Long): MomentSummary {
        val inside = eventsIn(ListeningScope.visible(events), range, now)
        if (inside.isEmpty()) return MomentSummary()
        val songs = inside.mapTo(HashSet()) { it.trackId.ifBlank { TasteProfile.normalize(it.title) } }
        val artists = inside.mapTo(HashSet()) { TasteProfile.normalize(it.artist.ifBlank { "알 수 없음" }) }
        val top = inside.groupBy { it.trackId.ifBlank { it.title } }
            .maxByOrNull { (_, rows) -> rows.sumOf { it.listenedMs } }
        return MomentSummary(
            plays = inside.size,
            listenedMs = inside.sumOf { it.listenedMs },
            songs = songs.size,
            artists = artists.size,
            cover = inside.firstNotNullOfOrNull { it.thumbnail },
            topTitle = top?.value?.firstOrNull()?.title.orEmpty()
        )
    }

    /** "2026.05" - the month a cover first joined the period, printed on the shelf plank. */
    fun monthLabel(at: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        return "%04d.%02d".format(cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1)
    }

    /** "2026년 12월 8일 처음" - the row the cover's own sheet prints. */
    fun firstListenLabel(at: Long): String {
        if (at <= 0L) return ""
        val cal = Calendar.getInstance().apply { timeInMillis = at }
        return "%d년 %d월 %d일 처음".format(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    /** "1,243" - a cover's plays, with the locale's grouping. */
    fun numberLabel(value: Long): String =
        java.text.NumberFormat.getIntegerInstance().format(value)

    fun numberLabel(value: Int): String = numberLabel(value.toLong())

    /** "1:24" from milliseconds heard - the sheet's listening time. */
    fun durationLabel(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        val hours = total / 3600L
        val minutes = (total % 3600L) / 60L
        val seconds = total % 60L
        return if (hours > 0) {
            "%d:%02d:%02d".format(hours, minutes, seconds)
        } else {
            "%d:%02d".format(minutes, seconds)
        }
    }
}
