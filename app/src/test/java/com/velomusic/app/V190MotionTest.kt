package com.velomusic.app

import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.ListenSource
import com.velomusic.app.moment.Curves
import com.velomusic.app.moment.FilmSeconds
import com.velomusic.app.moment.MomentChapter
import com.velomusic.app.moment.MomentTimeline
import com.velomusic.app.moment.YearMomentBuilder
import com.velomusic.app.moment.countUp
import com.velomusic.app.moment.filmGain
import com.velomusic.app.moment.inAt
import com.velomusic.app.moment.moveAt
import com.velomusic.app.moment.outAt
import com.velomusic.app.moment.seg
import com.velomusic.app.ui.CardOrigin
import com.velomusic.app.ui.ContainerMorph
import com.velomusic.app.ui.LyricsStagger
import com.velomusic.app.ui.MorphPart
import com.velomusic.app.ui.MorphSpec
import com.velomusic.app.ui.PageMotion
import com.velomusic.app.ui.Route
import com.velomusic.app.ui.WfRect
import com.velomusic.app.ui.morphKeyOf
import com.velomusic.app.ui.smoothstep01
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

/**
 * 1.9.0: the four moves, held still.
 *
 * The reference app's player, its pages, its container transform and its yearly story are
 * all built from numbers; these tests check the same numbers here, so a change that would
 * move the app even a little away from the motion it was built to match fails here first.
 */
class V190MotionTest {

    private val density = 3f
    private val width = 1080f
    private val height = 2280f
    private val statusTop = 84f
    private val navBottom = 120f
    private val card = WfRect(42f, 1980f, 1038f, 2166f)

    @Test
    fun miniPartsSitInsideTheBar() {
        val parts = MorphSpec.miniParts(card, density)
        val cover = parts[MorphPart.COVER]!!
        assertEquals(card.left + 30f, cover.left, 0.01f)
        assertEquals(132f, cover.width, 0.01f)
        assertEquals(card.centerY, cover.centerY, 0.01f)
        parts.values.forEach { part ->
            assertTrue(part.left >= card.left - 0.5f)
            assertTrue(part.right <= card.right + 0.5f)
        }
        // The words start right after the cover and stop before the play key.
        val text = parts[MorphPart.TEXT]!!
        assertTrue(text.left > cover.right)
        assertTrue(text.right <= parts[MorphPart.PLAY]!!.left)
    }

    @Test
    fun fullPartsAreTheOpenPagesOwnLayout() {
        val coverSide = 900f
        val parts = MorphSpec.fullParts(width, height, density, statusTop, coverSide, navBottom)
        val cover = parts[MorphPart.COVER]!!
        assertEquals(statusTop + 36f * density, cover.top, 0.01f)
        assertEquals(coverSide, cover.width, 0.01f)
        assertEquals(width / 2f, cover.centerX, 0.01f)
        val play = parts[MorphPart.PLAY]!!
        assertEquals(78f * density, play.width, 0.01f)
        assertEquals(height - navBottom - 78f * density, play.bottom, 0.01f)
        assertTrue(parts[MorphPart.PREVIOUS]!!.right < play.left)
        assertTrue(parts[MorphPart.NEXT]!!.left > play.right)
        assertTrue(play.bottom <= height)
    }

    @Test
    fun theCoverTravelsAndGrowsOnSeparateCurves() {
        val from = WfRect(0f, 0f, 100f, 100f)
        val to = WfRect(0f, 0f, 500f, 500f)
        // Edge to edge, both curves are the sheet's own p: the middle crosses the line.
        val half = MorphSpec.coverRect(from, to, 0.5f)
        assertEquals(150f, half.centerX, 0.01f)
        assertEquals(300f, half.width, 0.01f)
        // A late-growing cover keeps its size until it is nearly in place, and its middle
        // is almost there by then: the two curves are genuinely apart.
        val late = MorphSpec.coverRect(from, to, 0.5f, growLate = true)
        assertEquals(100f, late.width, 0.01f)
        assertTrue(MorphSpec.coverTravel(0.7f, growLate = true) > 0.9f)
        assertTrue(MorphSpec.coverGrowth(0.7f, growLate = true) < 0.01f)
        // Both ends are exact, whichever curve.
        val start = MorphSpec.coverRect(from, to, 0f, growLate = true)
        val end = MorphSpec.coverRect(from, to, 1f, growLate = true)
        assertEquals(from.centerX, start.centerX, 0.01f)
        assertEquals(to.centerX, end.centerX, 0.01f)
        assertEquals(to.width, end.width, 0.01f)
    }

    @Test
    fun theMirrorHangsUnderTheCoverAndReachesTheFootOfThePage() {
        val fullCover = WfRect(90f, 192f, 990f, 1092f)
        val mirror = MorphSpec.reflectionRect(fullCover, fullCover, 2280f, 1f)
        assertEquals(fullCover.bottom - 2f, mirror.top, 0.01f)
        assertTrue(mirror.height > 0f)
        // Its fade is whole at rest, and gone by the time the page header has the cover.
        assertEquals(1f, MorphSpec.reflectionFade(1f, 0f), 0.01f)
        assertEquals(0f, MorphSpec.reflectionFade(1f, 0.5f), 0.01f)
        assertEquals(0f, MorphSpec.reflectionFade(0f, 0f), 0.01f)
    }

    @Test
    fun theSidesDissolveOnlyWhileTheCoverIsInTheAir() {
        assertEquals(0f, MorphSpec.sideFade(0f), 0f)
        assertEquals(0f, MorphSpec.sideFade(1f), 0f)
        assertTrue(MorphSpec.sideFade(0.28f) > 0.9f)
        assertTrue(MorphSpec.sideFade(0.5f) > 0.4f)
        assertTrue(MorphSpec.sideFade(0.9f) < 0.001f)
    }

    @Test
    fun apausedCoverSettlesSixPercentSmaller() {
        assertEquals(1f, MorphSpec.pauseScale(true), 0f)
        assertEquals(0.94f, MorphSpec.pauseScale(false), 0f)
    }

    @Test
    fun theHeaderHoldsTheCoverWhereTheReferencePutsIt() {
        val rect = MorphSpec.lyricsArtRect(width, statusTop, density)
        // v2.5.0: the small cover sits on the page's own 24dp margin, on the same line as
        // the words, the chips and the seek bar under it.
        assertEquals(24f * density, rect.left, 0.01f)
        assertEquals(statusTop + 28f * density, rect.top, 0.01f)
        assertEquals(60f * density, rect.width, 0.01f)
        // The corner rounds to the header's 12dp once a page is open.
        assertEquals(12f, MorphSpec.coverRadiusDp(1f, 1f, 10f, 26f), 0.01f)
        assertEquals(26f, MorphSpec.coverRadiusDp(1f, 0f, 10f, 26f), 0.01f)
        assertEquals(10f, MorphSpec.coverRadiusDp(0f, 0f, 10f, 26f), 0.01f)
    }

    @Test
    fun thePlayersCoverTravelsBeforeItGrows() {
        // The reference's boxed cover: at half the open it has almost arrived and is still
        // nearly its thumbnail size, so the eye follows one thing across the screen.
        val mini = WfRect(42f, 1980f, 174f, 2112f)
        val full = WfRect(90f, 192f, 990f, 1092f)
        val half = MorphSpec.coverRect(mini, full, 0.5f, growLate = true)
        assertTrue(MorphSpec.coverTravel(0.5f, growLate = true) > 0.7f)
        assertTrue(half.width < mini.width * 1.1f)
        // ... and it is exactly the page's square at rest.
        assertEquals(full.width, MorphSpec.coverRect(mini, full, 1f, growLate = true).width, 0.01f)
    }

    @Test
    fun thePartsAreGoneByHalfwayAndGrowAllTheWay() {
        assertEquals(1f, MorphSpec.partAlpha(0f), 0f)
        assertEquals(0f, MorphSpec.partAlpha(0.5f), 0f)
        assertEquals(1f, MorphSpec.partGrow(0f), 0f)
        assertEquals(2f, MorphSpec.partGrow(1f), 0f)
    }

    @Test
    fun aPartFollowsItsOwnLineBetweenTheTwoRects() {
        val mini = MorphSpec.miniParts(card, density)
        val full = MorphSpec.fullParts(width, height, density, statusTop, 900f, navBottom)
        val halfway = MorphSpec.partRect(MorphPart.PLAY, mini, full, 0.5f)!!
        val a = mini[MorphPart.PLAY]!!
        val b = full[MorphPart.PLAY]!!
        assertEquals((a.centerX + b.centerX) / 2f, halfway.centerX, 0.01f)
        assertEquals((a.centerY + b.centerY) / 2f, halfway.centerY, 0.01f)
        // The cover, though, is its own move, not this lerp of rectangles.
        val coverHalf = MorphSpec.partRect(MorphPart.COVER, mini, full, 0.5f)!!
        val coverFrom = mini[MorphPart.COVER]!!.width
        val coverTo = full[MorphPart.COVER]!!.width
        assertEquals((coverFrom + coverTo) / 2f, coverHalf.width, 0.01f)
    }

    @Test
    fun aReleasedPageOpensByItsFlingOrItsProjection() {
        // A fling past 1.4 progress a second decides on its own.
        assertTrue(PageMotion.opens(0.1f, 2f))
        assertTrue(!PageMotion.opens(0.9f, -2f))
        // A slow release is projected 140ms ahead and opens past 0.38.
        assertTrue(PageMotion.opens(0.30f, 0.6f))
        assertTrue(!PageMotion.opens(0.20f, 0.6f))
        // The carried velocity never exceeds what the springs can take.
        assertEquals(4.5f, PageMotion.carriedVelocity(9f), 0f)
        assertEquals(-4.5f, PageMotion.carriedVelocity(-9f), 0f)
    }

    @Test
    fun theSettleSpringIsCriticallyDampedAndBounded() {
        val slow = PageMotion.settleStiffness(1f, 0f)
        val fast = PageMotion.settleStiffness(0.1f, 2f)
        assertEquals(PageMotion.SETTLE_OMEGA * PageMotion.SETTLE_OMEGA, slow, 0.01f)
        assertTrue(fast > slow)
        assertTrue(fast <= PageMotion.MAX_SETTLE_OMEGA * PageMotion.MAX_SETTLE_OMEGA)
    }

    @Test
    fun theStaggerLagsFiftyFiveMillisecondsARowAndStopsAtNine() {
        val stagger = LyricsStagger(12)
        stagger.anchorRow = 3
        assertEquals(0.055f, stagger.lagSeconds(4), 0.0001f)
        assertEquals(0.110f, stagger.lagSeconds(5), 0.0001f)
        assertEquals(LyricsStagger.MAX_ROWS * 0.055f, stagger.lagSeconds(40), 0.0001f)
        // Holding a row back moves it; a tick of the spring brings it back toward zero.
        stagger.holdBack(5, 40f)
        assertEquals(40f, stagger.lagOf(5), 0.01f)
        assertEquals(0f, stagger.lagOf(2), 0.01f)
    }

    @Test
    fun theContainerOpensFromTheCardsOwnBoundsAndClosesOnItsOwnClock() {
        val origin = CardOrigin(WfRect(20f, 1400f, 520f, 1900f), 75f)
        val start = ContainerMorph.scale(origin, 1080f, 0f)
        assertEquals(500f / 1080f, start, 0.01f)
        assertEquals(1f, ContainerMorph.scale(origin, 1080f, 1f), 0.01f)
        assertEquals(1400f, ContainerMorph.translationY(origin, 0f), 0.01f)
        assertEquals(0f, ContainerMorph.translationY(origin, 1f), 0.01f)
        assertEquals(75f, ContainerMorph.radiusPx(origin, 0f), 0.01f)
        assertEquals(0f, ContainerMorph.radiusPx(origin, 1f), 0.01f)
        val opened = ContainerMorph.windowRect(origin, 1080f, 2280f, 1f)
        assertEquals(0f, opened.left, 0.01f)
        assertEquals(1080f, opened.right, 0.01f)
        assertEquals(2280f, opened.bottom, 0.01f)
        val closed = ContainerMorph.windowRect(origin, 1080f, 2280f, 0f)
        assertEquals(origin.rect, closed)
    }

    @Test
    fun onlyPlaylistAndAlbumPagesMorph() {
        assertNotNull(morphKeyOf(Route.LocalPlaylist("p1")))
        assertNotNull(morphKeyOf(Route.MusicBrowse("b1", "t", "s", null)))
        assertNull(morphKeyOf(Route.Settings))
        assertNull(morphKeyOf(Route.Artist("someone")))
        assertEquals("playlist:p1", morphKeyOf(Route.LocalPlaylist("p1")))
    }

    @Test
    fun theStorysClockWalksItsOwnPages() {
        val timeline = MomentTimeline()
        assertEquals(0f, timeline.startOf(0), 0f)
        assertEquals(MomentChapter.INTRO.durationSec, timeline.startOf(1), 0.001f)
        // The beats are the settling points a tap glides to.
        timeline.step(0.5f)
        assertEquals(0, timeline.currentIndex)
        assertTrue(timeline.progressOf(0) > 0f)
        // A tap goes to the next beat, not to the end of the page.
        timeline.seekTo(0f)
        timeline.tapNext()
        var guard = 0
        while (guard++ < 200) {
            timeline.step(0.016f)
            if (timeline.storySeconds >= 1.399f) break
        }
        assertEquals(1.4f, timeline.storySeconds, 0.06f)
        // Holding the story stops the clock; letting it go starts it again.
        timeline.togglePause()
        val held = timeline.storySeconds
        repeat(10) { timeline.step(0.016f) }
        assertEquals(held, timeline.storySeconds, 0.001f)
        timeline.togglePause()
        timeline.step(0.05f)
        assertTrue(timeline.storySeconds > held)
    }

    @Test
    fun theStoryEndsAndStartsAgain() {
        val timeline = MomentTimeline()
        timeline.seekTo(timeline.totalSeconds - 0.1f)
        repeat(20) { timeline.step(0.05f) }
        assertTrue(timeline.storySeconds >= timeline.totalSeconds - 0.01f)
        timeline.seekTo(timeline.totalSeconds)
        val ended = timeline.tapNext()
        assertTrue(ended)
        assertTrue(timeline.finished)
        timeline.restart()
        assertEquals(0f, timeline.storySeconds, 0f)
        assertTrue(!timeline.finished)
    }

    @Test
    fun theStoryMountsOnlyThePagesNearTheClock() {
        val timeline = MomentTimeline()
        timeline.seekTo(0f)
        val atStart = timeline.mountedRange()
        assertEquals(0, atStart / 32)
        timeline.seekTo(timeline.startOf(3))
        val later = timeline.mountedRange()
        assertTrue(later / 32 <= 3)
        assertTrue(later % 32 >= 3)
    }

    @Test
    fun theStorysCurvesLandExactlyAtBothEnds() {
        assertEquals(0f, inAt(0f, 1f), 0f)
        assertEquals(1f, inAt(2f, 1f), 0f)
        assertEquals(0f, outAt(1f, 1f), 0f)
        assertEquals(1f, outAt(3f, 1f), 0f)
        assertEquals(0f, moveAt(1f, 1f), 0f)
        assertEquals(1f, moveAt(3f, 1f), 0f)
        // Leaving starts slower than arriving: the same distance, later.
        val leaveAt25 = outAt(1f + 0.9f * 0.25f, 1f)
        assertTrue(leaveAt25 < 0.25f)
        assertEquals(0f, seg(0f, 1f, 2f), 0f)
        assertEquals(1f, seg(3f, 1f, 2f), 0f)
        assertEquals(0f, countUp(0f), 0f)
        assertEquals(1f, countUp(1f), 0f)
        assertEquals(1f, smoothstep01(2f), 0f)
        // The story's ease-in-out is the reference's own curve.
        assertEquals(0f, Curves.inOut.transform(0f), 0.001f)
        assertEquals(1f, Curves.inOut.transform(1f), 0.001f)
    }

    @Test
    fun theFilmsSoundtrackFadesInAndOut() {
        assertEquals(0f, filmGain(0f), 0f)
        assertEquals(0f, filmGain(-1f), 0f)
        assertTrue(filmGain(0.45f) > 0.45f)
        assertEquals(1f, filmGain(8f), 0f)
        assertTrue(filmGain(FilmSeconds - 0.2f) < 0.12f)
        assertEquals(0f, filmGain(FilmSeconds + 1f), 0f)
    }

    // ------------------------------------------------------------------ the year

    private fun event(
        artist: String,
        title: String,
        month: Int,
        day: Int,
        minutes: Int,
        id: String,
        album: String? = null
    ): PlayEvent {
        val cal = Calendar.getInstance().apply {
            set(2026, month - 1, day, 20, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        return PlayEvent(
            id = "e-$artist-$title-$day",
            trackId = id,
            title = title,
            artist = artist,
            thumbnail = "https://img/$id.jpg",
            startedAt = cal.timeInMillis,
            listenedMs = minutes * 60_000L,
            album = album,
            durationMs = 200_000L,
            source = ListenSource.Home.key
        )
    }

    @Test
    fun theYearCountsWhatWasActuallyHeard() {
        val events = listOf(
            event("IU", "밤편지", 1, 5, 30, "aaaaaaaaaaa", "Palette"),
            event("IU", "밤편지", 1, 9, 20, "aaaaaaaaaaa", "Palette"),
            event("BIGBANG", "봄여름가을겨울", 2, 2, 50, "bbbbbbbbbbb", "Still Life"),
            event("BIGBANG", "봄여름가을겨울", 3, 3, 40, "bbbbbbbbbbb", "Still Life"),
            event("IU", "좋은 날", 4, 4, 10, "ccccccccccc", "Real")
        )
        val year = YearMomentBuilder.build(events, 2026)
        assertEquals(5, year.plays)
        assertEquals(150, year.minutes)
        assertEquals(3, year.songCount)
        assertEquals(2, year.artistCount)
        assertEquals(5, year.distinctDays)
        // BIGBANG's February day heard 50 minutes: the year's biggest.
        assertEquals("2.02", year.biggestDayLabel)
        assertEquals(50, year.biggestDayMinutes)
        // The artist is BIGBANG (90 minutes), then IU (60).
        assertEquals("BIGBANG", year.topArtists.first().name)
        assertEquals("BIGBANG", year.topSongs.first().artist)
        assertEquals(2, year.topSongs.first().plays)
        // The album rows carry the album the catalogue knew.
        assertEquals("Still Life", year.topAlbums.first().title)
        // February and March are BIGBANG's own months in a row.
        assertEquals("BIGBANG", year.streak?.artist)
        assertEquals(2, year.streak?.months)
        assertTrue(year.genres.isNotEmpty())
        assertTrue(year.covers.isNotEmpty())
    }

    @Test
    fun aYearWithOneMonthHasNoStreak() {
        val events = listOf(
            event("IU", "밤편지", 5, 1, 10, "aaaaaaaaaaa"),
            event("IU", "밤편지", 5, 2, 10, "aaaaaaaaaaa")
        )
        val year = YearMomentBuilder.build(events, 2026)
        assertNull(year.streak)
        assertEquals("5.01", year.biggestDayLabel)
    }

    @Test
    fun theStreakOnlyCountsAMonthInARow() {
        val winners = listOf(
            YearMomentBuilder.MonthWinner(0, "A", null, 10),
            YearMomentBuilder.MonthWinner(1, "B", null, 10),
            YearMomentBuilder.MonthWinner(2, "B", null, 10),
            YearMomentBuilder.MonthWinner(3, "B", null, 10)
        )
        val streak = YearMomentBuilder.runStreak(winners)!!
        assertEquals("B", streak.artist)
        assertEquals(3, streak.months)
        assertEquals(2, streak.firstMonth)
        assertEquals(4, streak.lastMonth)
        // A gap in the months breaks it: February and April are not two in a row.
        val gapped = listOf(
            YearMomentBuilder.MonthWinner(1, "A", null, 10),
            YearMomentBuilder.MonthWinner(3, "A", null, 10)
        )
        assertNull(YearMomentBuilder.runStreak(gapped))
    }

    @Test
    fun anEmptyYearIsEmpty() {
        val year = YearMomentBuilder.build(emptyList(), 2026)
        assertTrue(year.isEmpty)
        assertEquals("2026", year.yearLabel)
    }
}
