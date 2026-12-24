package dev.lelonio.square.velo.data

/**
 * Which cards the home's big banner may show, and how many of each kind.
 *
 * The banner used to be the day's mix followed by whatever the catalogue had recommended.
 * It is the listener's now: the mix, their own playlists, this month's numbers and the
 * curated playlists are each a switch in the settings, and the banner draws the ones that
 * are on, in this order. The value is stored as `"mix,playlists,stats"`; an empty string
 * means "never chosen" and reads as the default, and the one sentinel [NONE] means "the
 * listener turned every card off", which is different from a fresh install.
 *
 * Pure, so the parsing and the caps can be checked without a phone.
 */
object HomeBanner {

    const val MIX = "mix"
    const val PLAYLISTS = "playlists"
    const val STATS = "stats"
    const val CURATED = "curated"

    /** 새로 들어보기: the songs this listener has never played (v2.11.0). */
    const val FRESH = "fresh"

    /** Written instead of an empty string when nothing is switched on. */
    const val NONE = "-"

    /** The banner never grows past this many cards, however many kinds are on. */
    const val MAX_SLIDES = 6

    /** The default time between two cards of the banner, in seconds (v2.11.0). */
    const val AUTO_DEFAULT_SEC = 30

    /** What the listener may set: a card every five seconds at the fastest. */
    const val AUTO_MIN_SEC = 5
    const val AUTO_MAX_SEC = 120

    data class Choice(val id: String, val label: String, val detail: String)

    /** Every card the banner can hold, in the order it is drawn. */
    val choices: List<Choice> = listOf(
        Choice(MIX, "오늘의 믹스", "매일 새로 만들어지는 나만의 믹스"),
        Choice(FRESH, "새로 들어보기", "한 번도 들어보지 않은 곡 중에서 골라 줍니다"),
        Choice(PLAYLISTS, "내 플레이리스트", "최근에 손댄 내 재생목록 2개"),
        Choice(STATS, "청취 통계", "이번 달 들은 곡과 시간"),
        Choice(CURATED, "큐레이션 플레이리스트", "홈에 추천된 플레이리스트 2개")
    )

    /** What a fresh install shows: the mix, a door to new songs, the playlists and the numbers. */
    val default: List<String> = listOf(MIX, FRESH, PLAYLISTS, STATS)

    /** The stored value as the kinds that are on. */
    fun parse(raw: String?): List<String> {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) return default
        if (text == NONE) return emptyList()
        val known = choices.map { it.id }.toSet()
        val asked = text.split(',').map { it.trim() }.filter { it in known }.toSet()
        // Read back in the banner's own order, so the same switches always draw the same
        // deck however they were pressed (v2.1.0).
        return choices.map { it.id }.filter { it in asked }
    }

    /** The kinds as the stored value; everything off is [NONE], not an empty string. */
    fun encode(ids: List<String>): String {
        val known = choices.map { it.id }.toSet()
        val kept = ids.filter { it in known }.distinct()
        return if (kept.isEmpty()) NONE else kept.joinToString(",")
    }

    /** One switch moved, in the stored spelling. */
    fun toggle(raw: String?, id: String, on: Boolean): String {
        val now = parse(raw)
        val next = if (on) now + id else now.filterNot { it == id }
        return encode(next)
    }

    /** How many cards one kind may add. A single card for the mix, two for the shelves. */
    fun capacity(id: String): Int = when (id) {
        PLAYLISTS -> 2
        CURATED -> 2
        else -> 1
    }

    /** The kinds that are on, in the order the banner draws them. */
    fun order(ids: List<String>): List<String> =
        choices.map { it.id }.filter { it in ids }

    /**
     * The stored choice with 새로 들어보기 added, unless every card was turned off.
     *
     * The card is new in v2.11.0, so a listener who never touched the banner has no trace
     * of it in the stored value. The migration adds it once (and writes the result back),
     * instead of re-adding it on every launch - which is what would undo a listener who
     * deliberately turned it off afterwards.
     */
    fun withFresh(ids: List<String>): List<String> =
        if (ids.isEmpty()) ids else order(ids + FRESH)

    /** A seconds value the listener set, kept inside what the banner can honour. */
    fun clampAutoSec(sec: Int): Int = sec.coerceIn(AUTO_MIN_SEC, AUTO_MAX_SEC)

    /**
     * The page the banner turns to [step] cards later, wrapping around. A deck of one card
     * stays where it is, so a timer never asks for a page that does not exist.
     */
    fun nextPage(current: Int, size: Int, step: Int = 1): Int {
        if (size <= 1) return 0
        val from = current.coerceIn(0, size - 1)
        return ((from + step) % size + size) % size
    }
}
