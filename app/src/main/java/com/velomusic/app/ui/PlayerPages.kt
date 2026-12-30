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

    /** The tour the app ships with, in the order the pages sit from left to right. */
    val defaultOrder: List<PhoneView> = listOf(
        PhoneView.Player,
        PhoneView.Lyrics,
        PhoneView.Queue,
        PhoneView.Artist,
        PhoneView.Info
    )

    /**
     * The order the player is using now: the listener's own when they set one, the default
     * otherwise (v2.7.0). Settings writes it; the player reads it.
     */
    @Volatile
    var current: List<PhoneView> = defaultOrder

    /** The tour, in the order the pages sit from left to right. */
    val order: List<PhoneView> get() = current

    /**
     * A saved order ("Player,Lyrics,Queue") as pages.
     *
     * An unknown name is skipped and a page this build has but the saved string does not is
     * appended, so an old or half-written value can never hide a page.
     */
    fun parse(stored: String?): List<PhoneView> {
        val picked = stored.orEmpty()
            .split(',')
            .mapNotNull { name -> PhoneView.entries.firstOrNull { it.name == name.trim() } }
            .distinct()
        val full = (picked + defaultOrder.filterNot { it in picked }).ifEmpty { defaultOrder }
        // The player is the first page, whatever the saved string says. A value written by
        // an older build, or edited by hand, may name it somewhere else - and then a forward
        // step off the last page would arrive at that other page instead of coming home,
        // which is the bar that would not take the listener back to the player (v2.9.1).
        return if (full.first() == PhoneView.Player) full
        else listOf(PhoneView.Player) + full.filterNot { it == PhoneView.Player }
    }

    /** The order with one page moved by [delta] places, clamped at both ends. */
    fun moved(order: List<PhoneView>, view: PhoneView, delta: Int): List<PhoneView> {
        val from = order.indexOf(view)
        if (from < 0) return order
        val to = (from + delta).coerceIn(0, order.lastIndex)
        if (to == from) return order
        val out = order.toMutableList()
        out.removeAt(from)
        out.add(to, view)
        return out
    }

    fun index(view: PhoneView): Int = order.indexOf(view).coerceAtLeast(0)

    /**
     * One step of the tour: [step] of +1 walks forward, -1 back, and both ends wrap.
     *
     * The order's first page is always the player, so the step off the last page is the
     * player itself - the one move the bar makes that must never be missed (v2.9.1).
     */
    fun step(view: PhoneView, step: Int): PhoneView {
        val size = order.size
        if (size <= 0) return PhoneView.Player
        val from = index(view)
        val to = (from + step).mod(size)
        return order[to]
    }

    /** The page a step forward arrives at; the last one wraps to the player. */
    fun next(view: PhoneView): PhoneView = step(view, 1)

    /** The page a step back arrives at; the player wraps to the last page. */
    fun previous(view: PhoneView): PhoneView = step(view, -1)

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

/**
 * What letting go of the player's bottom pill means.
 *
 * A sideways flick turns one page of the tour; anything shorter is a tap on the pill, which
 * opens the page it names. The numbers live here, apart from the gesture, so the same rule
 * can be checked without a screen (v2.9.1).
 */
object PlayerPill {

    /** How far a finger has to travel (in drag pixels) for the flick to turn the page. */
    const val SWIPE_PX = 70f

    /** How long after a flick its own lift is not read as a tap on the pill. */
    const val TAP_GUARD_MS = 260L

    /**
     * The height of the pill's touch strip, in dp.
     *
     * The bar itself is 48dp; the strip is taller so a thumb that reaches from the bottom
     * of the screen - or lands just under the bar - still turns and opens the pages instead
     * of hitting nothing (v2.9.1).
     */
    const val TOUCH_HEIGHT_DP = 64

    /**
     * The step a release carries: +1 forward (a leftward flick), -1 back (a rightward one),
     * and 0 for a tap that should open the named page instead.
     */
    fun step(travelled: Float): Int = when {
        travelled <= -SWIPE_PX -> 1
        travelled >= SWIPE_PX -> -1
        else -> 0
    }

    /** Whether a lift [elapsedMs] after a flick may still count as a tap. */
    fun isTap(elapsedMs: Long): Boolean = elapsedMs > TAP_GUARD_MS

    /**
     * Whether letting go of a pull that travelled [travelledY] px opens the page above: an
     * upward pull (negative on screen) past [SWIPE_PX], the same reach as a sideways flick
     * (v2.15.18 - the 4B handle drawer's "위로 쓸어올려").
     */
    fun lifts(travelledY: Float): Boolean = travelledY <= -SWIPE_PX
}

/**
 * The maths of a queue row that is pulled aside to leave the queue.
 *
 * Two numbers decide the whole move: how much of the delete field is showing (it is the
 * pull itself, so a row at rest shows none of it) and whether letting go removes the song.
 * Kept here, beside the pill's own gesture, so both can be checked without a screen
 * (v2.9.1).
 */
object QueueSwipe {

    /** How much of a full pull removes the row. */
    const val REMOVE_AT = 0.55f

    /** How much of the delete field is shown for a pull of [tx] (0 at rest, 1 fully out). */
    fun reveal(tx: Float, maxPx: Float): Float {
        if (maxPx <= 0f) return 0f
        return (-tx / maxPx).coerceIn(0f, 1f)
    }

    /** Whether letting go at [tx] takes the song out of the queue. */
    fun removes(tx: Float, maxPx: Float): Boolean = reveal(tx, maxPx) >= REMOVE_AT
}
