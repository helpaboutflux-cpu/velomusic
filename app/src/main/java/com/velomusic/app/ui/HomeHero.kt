package com.velomusic.app.ui

import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track

/**
 * One card of the home's big banner.
 *
 * A card is not only a catalogue recommendation any more. The banner is built from the
 * kinds the listener switched on in the settings - the day's mix, their own playlists,
 * this month's numbers, the curated playlists - and each card knows what its key does:
 * [tracks] is what `지금 듣기` starts at once, and an empty list means the card is a page
 * (the statistics, a curated playlist) rather than a queue.
 */
internal data class HeroSlide(
    /** The id the page opens by: `mix:<playlistId>`, `pl:<playlistId>`, `stats:`. */
    val id: String,
    /** The small label on the picture: 오늘의 나만의 믹스, 내 플레이리스트, 청취 통계. */
    val badge: String,
    val title: String,
    /** The quiet line under the title, when the card has something to add. */
    val note: String?,
    val thumbnail: String?,
    val tracks: List<Track>,
    /** The card opens the statistics, so its key reads 통계 보기 instead of 지금 듣기. */
    val opensStats: Boolean = false
) {
    /** Whether one press can start a queue, or only open the page the card stands for. */
    val playable: Boolean get() = tracks.isNotEmpty()
}

/** This month's numbers as the statistics card says them. */
internal data class HeroStats(
    val monthLabel: String = "",
    val plays: Int = 0,
    val hours: String = "0.0",
    val artists: Int = 0,
    val cover: String? = null
)

/**
 * Builds the banner from the kinds that are on.
 *
 * Pure: the cards a listener would see are decided from the library and the switches
 * alone, so a test can read the same deck without a screen. The order is the settings'
 * own order ([HomeBanner.order]), the day's mix is never more than one card, and the
 * whole banner stops at [HomeBanner.MAX_SLIDES] however much is switched on.
 */
internal fun heroSlides(
    ids: List<String>,
    mix: Playlist?,
    playlists: List<Playlist> = emptyList(),
    curated: List<BrowseCard> = emptyList(),
    stats: HeroStats = HeroStats(),
    fresh: List<Track> = emptyList()
): List<HeroSlide> {
    val out = ArrayList<HeroSlide>()
    HomeBanner.order(ids).forEach { kind ->
        when (kind) {
            HomeBanner.MIX -> mix?.let { day ->
                out.add(
                    HeroSlide(
                        id = "mix:" + day.id,
                        badge = "오늘의 나만의 믹스",
                        title = day.name,
                        note = "${day.tracks.size}곡 · 취향과 최근 기록으로 만든 오늘의 목록",
                        thumbnail = day.cover
                            ?: day.tracks.firstOrNull()?.thumbnail
                            ?: day.tracks.getOrNull(1)?.thumbnail,
                        tracks = day.tracks
                    )
                )
            }

            HomeBanner.FRESH -> if (fresh.isNotEmpty()) {
                out.add(
                    HeroSlide(
                        id = "fresh:",
                        badge = com.velomusic.app.data.FreshPicks.TITLE,
                        title = "처음 듣는 곡 " + fresh.size + "곡",
                        note = "좋아하는 아티스트에서, 아직 들어보지 않은 노래",
                        thumbnail = fresh.firstOrNull()?.thumbnail,
                        tracks = fresh
                    )
                )
            }

            HomeBanner.PLAYLISTS -> playlists
                .filter { !DailyMix.isMix(it.id) && it.tracks.isNotEmpty() }
                .sortedByDescending { it.updatedAt }
                .take(HomeBanner.capacity(HomeBanner.PLAYLISTS))
                .forEach { playlist ->
                    out.add(
                        HeroSlide(
                            id = "pl:" + playlist.id,
                            badge = "내 플레이리스트",
                            title = playlist.name,
                            note = "${playlist.tracks.size}곡",
                            thumbnail = playlist.cover ?: playlist.tracks.firstOrNull()?.thumbnail,
                            tracks = playlist.tracks
                        )
                    )
                }

            HomeBanner.STATS -> if (stats.plays > 0) {
                out.add(
                    HeroSlide(
                        id = "stats:",
                        badge = "청취 통계",
                        title = stats.monthLabel.ifBlank { "이번 달" } + " " + stats.plays + "곡",
                        note = stats.hours + "시간 · 아티스트 " + stats.artists + "명",
                        thumbnail = stats.cover,
                        tracks = emptyList(),
                        opensStats = true
                    )
                )
            }

            HomeBanner.CURATED -> curated
                .distinctBy { it.id }
                .take(HomeBanner.capacity(HomeBanner.CURATED))
                .forEach { card ->
                    out.add(
                        HeroSlide(
                            id = card.id,
                            badge = "큐레이션",
                            title = card.title,
                            note = card.subtitle.takeIf { it.isNotBlank() },
                            thumbnail = card.thumbnail,
                            tracks = emptyList()
                        )
                    )
                }
        }
    }
    return out.take(HomeBanner.MAX_SLIDES)
}
