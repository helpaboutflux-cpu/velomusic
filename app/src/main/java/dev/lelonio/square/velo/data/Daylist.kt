package dev.lelonio.square.velo.data

import java.util.Calendar
import java.util.TimeZone
import kotlin.random.Random

/** The four bands of a day a day-list mix answers to (v2.15.12). */
enum class DayBand(val label: String) {
    Morning("아침"),
    Afternoon("오후"),
    Evening("저녁"),
    LateNight("심야")
}

/**
 * One of the eight moods of the week: a time band × weekday/weekend, taken from the
 * device's own clock.
 */
data class DaylistSlot(
    val band: DayBand,
    val weekend: Boolean,
    /** "월" … "일" of the device's calendar. */
    val weekdayName: String,
    /** "2026-12-24" of the device's calendar - the day the order is seeded from. */
    val dayKey: String
) {
    /** One of the eight buckets: morning_weekday, late_night_weekend, … */
    val id: String get() = band.name + "_" + if (weekend) "weekend" else "weekday"
}

/**
 * 시간대·요일별 미니 믹스 (`Daylist` 스타일, v2.15.12).
 *
 * Spotify's daylist names a mix after the moment the listener is in ("monday morning
 * melancholy") and changes it as the day moves. This is the on-device version for the home
 * screen: the device's local clock picks one of eight slots (아침/오후/저녁/심야 ×
 * 평일/주말), the slot gives the one-line title, and the songs are built from what the
 * device already holds - liked songs, recent listens and the rest of the library - with
 * the 70/30 explore mix and the same-artist spacing. Nothing is fetched: it works offline
 * and costs no request.
 *
 * Pure (the clock and zone are arguments), so every boundary can be checked in a test.
 */
object Daylist {

    /** How few local songs mean there is no mix to show yet. */
    const val MIN_TRACKS = 4

    /** How many songs the day's mix holds. */
    const val LIMIT = 20

    /** 0-4 심야, 5-11 아침, 12-17 오후, 18-21 저녁. */
    fun bandOf(hour: Int): DayBand = when (hour.coerceIn(0, 23)) {
        in 5..11 -> DayBand.Morning
        in 12..17 -> DayBand.Afternoon
        in 18..21 -> DayBand.Evening
        else -> DayBand.LateNight
    }

    fun slot(now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): DaylistSlot {
        val cal = Calendar.getInstance(zone).apply { timeInMillis = now }
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        val weekend = dow == Calendar.SATURDAY || dow == Calendar.SUNDAY
        val names = arrayOf("일", "월", "화", "수", "목", "금", "토")
        val weekdayName = names[(dow - 1).coerceIn(0, 6)]
        val dayKey = "%04d-%02d-%02d".format(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH)
        )
        return DaylistSlot(
            band = bandOf(cal.get(Calendar.HOUR_OF_DAY)),
            weekend = weekend,
            weekdayName = weekdayName,
            dayKey = dayKey
        )
    }

    /** The one-line home row title for this slot: "목요일 저녁 · 하루를 정리하는 저녁 믹스". */
    fun title(slot: DaylistSlot): String =
        "${slot.weekdayName}요일 ${slot.band.label} · ${mood(slot)}"

    /** The mood phrase of the eight buckets. */
    fun mood(slot: DaylistSlot): String = when (slot.band) {
        DayBand.Morning -> if (slot.weekend) "늦잠 깨는 싱그러운 믹스" else "하루를 여는 가벼운 믹스"
        DayBand.Afternoon -> if (slot.weekend) "주말 오후를 채우는 여유 믹스" else "오후를 달래는 나른한 믹스"
        DayBand.Evening -> if (slot.weekend) "주말 저녁, 들뜨는 믹스" else "하루를 정리하는 저녁 믹스"
        DayBand.LateNight -> if (slot.weekend) "주말 심야, 감성에 잠기는 믹스" else "조용한 밤, 잠들기 전 믹스"
    }

    /** The quiet line under the title: what the mix was made from. */
    fun recipe(tracks: Int): String = "내 취향 · 최근 들은 곡으로 만든 ${tracks}곡"

    /** The seed of the day's order: the same slot on the same day never reshuffles. */
    fun seed(slot: DaylistSlot): Long = (slot.id + "|" + slot.dayKey).hashCode().toLong()

    /**
     * Builds the day's mix from local songs only.
     *
     * [favorites] and [recent] are the familiar half, [libraryRest] (the rest of the
     * listener's own library, already ordered) is the exploring half. [ExploreMix] keeps
     * the ratio 70/30, the order is rotated by the slot's own seed (so morning and evening
     * of the same day differ) with the best-known song kept first, and [ArtistDiversity]
     * spaces one artist out.
     */
    fun compose(
        slot: DaylistSlot,
        favorites: List<Track>,
        recent: List<Track>,
        libraryRest: List<Track> = emptyList(),
        limit: Int = LIMIT
    ): List<Track> {
        if (limit <= 0) return emptyList()
        val fam = (favorites + recent)
            .filter { it.kind == TrackKind.MUSIC && it.id.isNotBlank() && !it.isLocal }
            .distinctBy { SongIdentity.key(it) }
        val famKeys = fam.mapTo(HashSet()) { SongIdentity.key(it) }
        val explore = libraryRest
            .filter { it.kind == TrackKind.MUSIC && it.id.isNotBlank() && !it.isLocal }
            .filter { SongIdentity.key(it) !in famKeys }
            .distinctBy { SongIdentity.key(it) }
        val mixed = ExploreMix.mix(fam, explore, limit)
        if (mixed.size <= 2) return mixed
        val random = Random(seed(slot))
        val head = mixed.take(1)
        val tail = mixed.drop(1).shuffled(random)
        return ArtistDiversity.fill(head + tail, limit)
    }
}
