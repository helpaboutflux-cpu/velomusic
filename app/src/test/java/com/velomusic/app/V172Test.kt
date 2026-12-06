package com.velomusic.app

import com.velomusic.app.ui.MomentClock
import com.velomusic.app.ui.MomentStage
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What 1.7.2 fixes, as far as it can be held without a screen.
 *
 * The story was left half open twice:
 *
 *  - its pages were an overlay on the shell, so the mini player and the tab bar floated over
 *    the card and the swipe hint. It is now its own branch of `VeloRoot`; while it is open,
 *    nothing of the shell is composed at all (App.kt), so nothing can be drawn over it;
 *  - a page came to rest halfway between two pages. The clock was keyed on the page the
 *    pager reported, and the pager reports the new page in the middle of the story's own
 *    move, which cancelled `animateScrollToPage` where it stood. The clock below never
 *    cancels a move: it only ever counts a page that has fully landed and then asks for the
 *    next one.
 */
class V172Test {

    /**
     * A pager with no screen behind it: it counts, it is touched, it is moved, and every step
     * is written down in the order the clock took it.
     */
    private class ScriptedStage(
        override val pageCount: Int,
        /** The listener swipes instead of waiting, on these counts (0 = the first page's). */
        private val swipedOn: Set<Int> = emptySet()
    ) : MomentStage {

        override var page: Int = 0
            private set

        val events = mutableListOf<String>()

        /** Completed once the last page has been filled and the story waits for a swipe. */
        val settled = CompletableDeferred<Unit>()

        private var counts = 0

        override suspend fun rest() {
            events += "rest:$page"
        }

        override suspend fun beginPage(page: Int) {
            this.page = page
            events += "begin:$page"
        }

        override suspend fun countPage(): Boolean {
            val index = counts++
            events += "count:$page"
            if (index in swipedOn) {
                // The finger went up before the seven seconds did, and landed one page on.
                page += 1
                return false
            }
            return true
        }

        override suspend fun fillPage() {
            events += "fill:$page"
            settled.complete(Unit)
        }

        override suspend fun advanceTo(page: Int) {
            events += "advance:$page"
            this.page = page
        }

        override suspend fun awaitOtherPage(page: Int) {
            events += "wait:$page"
            awaitCancellation()
        }
    }

    private fun run(stage: ScriptedStage) = runBlocking {
        val job = launch { MomentClock(stage).run() }
        withTimeout(5_000) { stage.settled.await() }
        job.cancel()
        stage
    }

    @Test
    fun theStoryCountsEachPageAndMovesOnlyToTheNextWholePage() {
        val stage = run(ScriptedStage(pageCount = 3))
        assertEquals(
            listOf(
                "rest:0", "begin:0", "count:0",
                "advance:1", "rest:1", "begin:1", "count:1",
                "advance:2", "rest:2", "begin:2",
                // The last page has nothing to count and nothing to move to: it is filled and
                // the story waits for a swipe.
                "fill:2", "wait:2"
            ),
            stage.events
        )
    }

    /** A touch does not advance the story, and does not double-advance the page it lands on. */
    @Test
    fun aTouchStopsTheCountAndThePageItLandsOnStartsItsOwnSevenSeconds() {
        val stage = run(ScriptedStage(pageCount = 3, swipedOn = setOf(0)))
        assertEquals(
            listOf(
                "rest:0", "begin:0", "count:0",
                // The finger stopped the count at page 0 and the pager landed on page 1: no
                // "advance:1" is asked for the page the listener is already looking at.
                "rest:1", "begin:1", "count:1",
                "advance:2", "rest:2", "begin:2", "fill:2", "wait:2"
            ),
            stage.events
        )
    }

    /** Every move the clock asks for is a whole page, and one that follows the current one. */
    @Test
    fun noMoveLeavesThePagerBetweenTwoPages() {
        val stage = run(ScriptedStage(pageCount = 5))
        val moves = stage.events.filter { it.startsWith("advance:") }
            .map { it.removePrefix("advance:").toInt() }
        assertEquals(listOf(1, 2, 3, 4), moves)
        // A page is only ever begun after the move to it has landed.
        for ((index, event) in stage.events.withIndex()) {
            if (!event.startsWith("begin:")) continue
            val page = event.removePrefix("begin:").toInt()
            if (page == 0) continue
            val move = "advance:$page"
            val moveAt = stage.events.subList(0, index).lastIndexOf(move)
            assertTrue("page $page was begun before the move to it ($move)", moveAt >= 0)
            // Nothing counts a page before the move that brings it has returned.
            assertFalse(
                stage.events.subList(moveAt, index).any { it.startsWith("count:") }
            )
        }
    }
}
