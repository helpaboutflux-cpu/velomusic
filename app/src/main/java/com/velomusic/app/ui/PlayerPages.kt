package com.velomusic.app.ui

import androidx.compose.ui.graphics.vector.ImageVector

/**
 * The phone player's pages, and the order they sit in.
 *
 * Left to right: the player, 가사, 다음 재생, 아티스트 정보, 자세히. The details page is the
 * last one - it is where a listener goes to read about the song, not where the tour starts -
 * and the row wraps: a swipe past either end arrives at the other end instead of stopping.
 * Both facts live here, apart from the player's tree, so they can be checked in a unit test
 * (v2.0.2).
 */
enum class PhoneView { Player, Lyrics, Queue, Artist, Info }

object PlayerPages {

    /** The tour, in the order the pages sit from left to right. */
    val order: List<PhoneView> = listOf(
        PhoneView.Player,
        PhoneView.Lyrics,
        PhoneView.Queue,
        PhoneView.Artist,
        PhoneView.Info
    )

    fun index(view: PhoneView): Int = order.indexOf(view).coerceAtLeast(0)

    /** The page a step forward arrives at; the last one wraps to the player. */
    fun next(view: PhoneView): PhoneView = order[(index(view) + 1) % order.size]

    /** The page a step back arrives at; the player wraps to the last page. */
    fun previous(view: PhoneView): PhoneView = order[(index(view) - 1 + order.size) % order.size]

    /**
     * Whether the move from [from] to [to] is a step forward in the tour.
     *
     * The shorter way round decides it, so the wrap is drawn as the small move it is: the
     * player to 자세히 is one step back (from the left), and 자세히 to the player is one
     * step forward.
     */
    fun isForward(from: PhoneView, to: PhoneView): Boolean {
        val n = order.size
        if (from == to) return true
        val forward = (index(to) - index(from) + n) % n
        return forward <= n / 2
    }

    /** The name the foot of the player gives a page. */
    fun label(target: PhoneView): String = when (target) {
        PhoneView.Player -> "기본 플레이어"
        PhoneView.Lyrics -> "가사"
        PhoneView.Queue -> "다음 재생"
        PhoneView.Artist -> "아티스트 정보"
        PhoneView.Info -> "자세히"
    }

    /** The small glyph beside that name. */
    fun icon(target: PhoneView): ImageVector = when (target) {
        PhoneView.Player -> VeloIcons.ChevronDown
        PhoneView.Lyrics -> VeloIcons.Lyrics
        PhoneView.Queue -> VeloIcons.Queue
        PhoneView.Artist -> VeloIcons.Person
        PhoneView.Info -> VeloIcons.Info
    }
}
