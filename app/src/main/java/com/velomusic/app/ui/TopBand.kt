package com.velomusic.app.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue

/**
 * How strong the band under the status bar is, from the page's own head (v2.14.3).
 *
 * The band is not a picture of "has the list moved at all". It exists for the moment the
 * page's big title has left the screen and the page's content starts running into the clock,
 * so the reading is the page's head row - the home's `[로고] Home`, a detail page's title -
 * and nothing else:
 *
 *  - while the head is anywhere on the page the band is 0, even if the list has already
 *    scrolled a little. The band only ever covers content *below* the head, and anything the
 *    page keeps above it (the home's Velo Connect card, which the pull lets out over the
 *    header) is never cut by a band that appeared before the page moved;
 *  - once the head has gone up, the band fades in over [FADE_DP] of further scroll and stays
 *    whole. The two readings meet at 0 where the head leaves the screen, so the band never
 *    jumps on.
 *
 * Pure, so the arithmetic can be tested without a screen.
 */
object TopBand {

    /** The travel, past the head, over which the band reaches its full strength. */
    const val FADE_DP = 44f

    /**
     * @param headIndex the list item that is the page's own head, or -1 for a page that has
     *   no head row (it then keeps the plain "a short scroll" reading).
     * @param headHeightPx the head's measured height; 0 until it has been on screen once.
     * @param firstVisibleIndex the list's first visible item, as the layout reports it.
     * @param firstVisibleOffsetPx how far that item has scrolled up, in pixels.
     */
    fun strength(
        headIndex: Int,
        headHeightPx: Float,
        firstVisibleIndex: Int,
        firstVisibleOffsetPx: Float,
        fadePx: Float
    ): Float {
        if (headIndex < 0 || headHeightPx <= 0f) return 0f
        val head = headHeightPx
        val passed = when {
            // Something the page keeps above its head is still in view: the head has not
            // begun to leave, so there is nothing for the band to take over yet.
            firstVisibleIndex < headIndex -> 0f
            firstVisibleIndex == headIndex -> firstVisibleOffsetPx
            // The head is gone; the item now at the top has scrolled this far past it.
            else -> head + firstVisibleOffsetPx
        }
        val fade = fadePx.coerceAtLeast(1f)
        return ((passed - head) / fade).coerceIn(0f, 1f)
    }
}

/**
 * How the shell names the page in front, for the band (v2.14.3).
 *
 * A tab names itself. Every page opened over the tabs shares one name: only one of them can
 * be the shell's page at a time, and the shell is the one that knows when there is none.
 */
object Pages {

    /** The name of the page opened over the tabs. */
    const val ABOVE_TABS = "page"

    fun tab(name: String): String = "tab:$name"
}

/**
 * The band's one reading, owned by the page in front (v2.14.3).
 *
 * This used to be a plain number every page wrote and the shell always drew, which is how a
 * band could stand at full strength over a page that had not moved at all: a page over the
 * tabs was never gated (v2.14.2 gated the tabs only), so the page that was leaving could
 * write its own scroll last - and any reading left behind by a page the listener had already
 * left was drawn as if it belonged to the page in front (the `Home` band over the Velo
 * Connect card on an untouched home, 2026-12-11).
 *
 * A page therefore publishes under its own name, and only the name the shell has in front is
 * accepted and drawn. Moving to another page drops the old reading in the same breath.
 */
object TopBlur {

    /** The page the shell is showing: a tab's [Pages.tab] name, or [Pages.ABOVE_TABS]. */
    var front: String = ""
        private set

    /** The strength the page in front last reported. */
    var value by mutableFloatStateOf(0f)
        private set

    /** A page's own report. A page that is not in front changes nothing. */
    fun publish(page: String, strength: Float) {
        if (page != front) return
        value = strength
    }

    /** What to draw for [page]: nothing at all when it is not the page in front. */
    fun strengthFor(page: String): Float = if (page == front) value else 0f

    /** The shell moved to [page]: the last page's reading is not the new page's. */
    fun enter(page: String) {
        if (front == page) return
        front = page
        value = 0f
    }
}
