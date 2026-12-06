package com.velomusic.app.ui

/**
 * What the story's clock drives. The screen backs it with the pager, the segment bar and the
 * page's own song; a test backs it with a scripted pager, so the rules below can be held
 * without a screen.
 */
internal interface MomentStage {
    /** How many pages the story has. */
    val pageCount: Int

    /** The page the pager now rests on. */
    val page: Int

    /** Waits until nothing is scrolling: no drag, no fling, no move of the story's own. */
    suspend fun rest()

    /** Starts a page: its song plays and its segment starts empty. */
    suspend fun beginPage(page: Int)

    /** Counts the page's seconds. False when a touch stopped the count. */
    suspend fun countPage(): Boolean

    /** Fills the last page's segment, since no page follows it. */
    suspend fun fillPage()

    /** Moves to [page], all the way, and returns once the pager has landed on it. */
    suspend fun advanceTo(page: Int)

    /** Waits until the story stands on a page other than [page]. */
    suspend fun awaitOtherPage(page: Int)
}

/**
 * The story's clock: one whole page at a time.
 *
 * It waits for the pager to rest, begins the page it is on, counts that page's seconds, and -
 * only when the count ran to its end - hands the move to the next page over to
 * [MomentStage.advanceTo]. The move is not run inside this loop: it belongs to the screen, so
 * no change of state here can cancel it half way and leave two pages stuck on the display. A
 * touch stops the count, and the loop starts again from whichever page the listener landed on;
 * the last page ends the story and waits for a swipe.
 */
internal class MomentClock(private val stage: MomentStage) {
    suspend fun run() {
        while (true) {
            stage.rest()
            val page = stage.page
            stage.beginPage(page)
            if (page >= stage.pageCount - 1) {
                stage.fillPage()
                stage.awaitOtherPage(page)
                continue
            }
            if (stage.countPage()) stage.advanceTo(page + 1)
        }
    }
}
