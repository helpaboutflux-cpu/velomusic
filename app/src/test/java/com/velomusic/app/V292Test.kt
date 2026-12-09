package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.ChartCache
import com.velomusic.app.data.HomeMerge
import com.velomusic.app.data.HomeRows
import com.velomusic.app.data.MusicLink
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.StartupLoad
import com.velomusic.app.data.StartupLoadMode
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.EndlessQueue
import com.velomusic.app.player.PlaybackGuard
import com.velomusic.app.player.PlaybackLog
import com.velomusic.app.player.QueuePlan
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.9.2: two songs and then silence, and the first screen's own loading.
 *
 * The listener's reports - "노래가 2곡 나오면 더 안나오고 끊겨" and "처음 로딩은 한번에 다
 * 불러오느라 느린거 같네" - each become a rule here:
 *
 *  - a song that cannot play never ends the session while anything is left, and a queue that
 *    runs out of the player's own items continues with the rows the screen still shows;
 *  - the home's first screen may be drawn in pieces or all at once, and the choice is kept.
 *
 * The player itself needs a device; what it decides is pure and is pinned here.
 */
@RunWith(RobolectricTestRunner::class)
class V292Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun track(
        id: String,
        title: String,
        needsMatch: Boolean = false,
        kind: TrackKind = TrackKind.MUSIC
    ) = Track(
        id = id,
        title = title,
        artist = "가수",
        kind = kind,
        match = if (needsMatch) title else null,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    )

    /** A YouTube video id: the only id the player can open. */
    private fun video(n: Int): String = "vid%08d".format(n).take(11)

    /** A catalogue row: saved with its own id, still waiting for a stream. */
    private fun catalogue(n: Int) = track("itunes:$n", "카탈로그 $n", needsMatch = true)

    @After
    fun tidy() {
        PlaybackLog.resetForTest()
        SettingsStore.resetForTest()
    }

    // ------------------------------------------------------------------
    // 1. A song that fails does not end the music
    // ------------------------------------------------------------------

    @Test
    fun theFirstFailureOfAStreamIsRetriedWhereItStopped() {
        // One dead url is not a dead song: the same place, a fresh url.
        assertEquals(
            PlaybackGuard.Recovery.RetrySame,
            PlaybackGuard.onError(1, canRetrySame = true, hasNextItem = true, hasNextRow = true)
        )
        assertEquals(
            PlaybackGuard.Recovery.RetrySame,
            PlaybackGuard.onError(1, canRetrySame = true, hasNextItem = false, hasNextRow = false)
        )
    }

    @Test
    fun aSecondFailureMovesToTheNextSongInsteadOfStopping() {
        // This is the report: the retry failed, so v2.9.1 set playing=false and stopped.
        assertEquals(
            PlaybackGuard.Recovery.NextItem,
            PlaybackGuard.onError(2, canRetrySame = false, hasNextItem = true, hasNextRow = true)
        )
        // Nothing left in the player's own list: the queue's next row is used before the
        // network is asked for anything.
        assertEquals(
            PlaybackGuard.Recovery.ReloadQueue,
            PlaybackGuard.onError(2, canRetrySame = false, hasNextItem = false, hasNextRow = true)
        )
        // And only when both are empty is a refill asked for.
        assertEquals(
            PlaybackGuard.Recovery.Refill,
            PlaybackGuard.onError(2, canRetrySame = false, hasNextItem = false, hasNextRow = false)
        )
        assertTrue(PlaybackGuard.counts(1))
        assertTrue(PlaybackGuard.counts(3))
    }

    @Test
    fun fourSongsInARowThatCannotPlayIsTheOneCaseThatStops() {
        for (n in 1..3) {
            assertFalse(
                "실패 ${n}곡째에 멈추면 안 됩니다",
                PlaybackGuard.onError(n, canRetrySame = false, hasNextItem = true, hasNextRow = true) ==
                    PlaybackGuard.Recovery.Stop
            )
        }
        assertEquals(
            PlaybackGuard.Recovery.Stop,
            PlaybackGuard.onError(PlaybackGuard.MAX_CONSECUTIVE_FAILURES, canRetrySame = true, hasNextItem = true, hasNextRow = true)
        )
        assertFalse(PlaybackGuard.counts(PlaybackGuard.MAX_CONSECUTIVE_FAILURES))
    }

    // ------------------------------------------------------------------
    // 2. A queue that reaches its end continues
    // ------------------------------------------------------------------

    @Test
    fun anEndedQueuePrefersItsOwnNextSongOverTheNetwork() {
        assertEquals(
            PlaybackGuard.Recovery.NextItem,
            PlaybackGuard.onEnded(hasNextItem = true, hasNextRow = false)
        )
        // The player's timeline is shorter than the queue on screen: lay the queue back in.
        assertEquals(
            PlaybackGuard.Recovery.ReloadQueue,
            PlaybackGuard.onEnded(hasNextItem = false, hasNextRow = true)
        )
        // Only a queue with nothing behind it asks for more.
        assertEquals(
            PlaybackGuard.Recovery.Refill,
            PlaybackGuard.onEnded(hasNextItem = false, hasNextRow = false)
        )
    }

    @Test
    fun theTwoSongStopIsAQueueLongerThanThePlayer() {
        // The shape of the report: a chart list of twenty rows, of which two have a stream.
        val queue = buildList {
            add(track(video(1), "첫 곡"))
            add(track(video(2), "둘째 곡"))
            repeat(18) { add(catalogue(it + 1)) }
        }
        // The player holds two items and plays the second: nothing playable behind it...
        assertEquals(-1, QueuePlan.nextPlayableIndex(queue, 1))
        // ...but the row right behind it is a catalogue song that was never resolved, and
        // that is what the player now goes on with instead of stopping.
        assertEquals(2, QueuePlan.nextPendingIndex(queue, 1))
        // Once that row (and the ones after it) are resolved, the queue carries on.
        val resolved = queue.toMutableList().also { rows ->
            for (i in 2 until rows.size) rows[i] = track(video(100 + i), "푼 곡 $i")
        }
        assertEquals(2, QueuePlan.nextPlayableIndex(resolved, 1))
        assertEquals(-1, QueuePlan.nextPendingIndex(resolved, 1))
    }

    @Test
    fun aPlayableRowBehindAWaitingOneIsStillFound() {
        val queue = listOf(
            track(video(1), "지금"),
            catalogue(1),
            track(video(2), "다음")
        )
        assertEquals(2, QueuePlan.nextPlayableIndex(queue, 0))
        // The waiting row is not "next": it may never resolve, and the song behind it can play.
        assertEquals(1, QueuePlan.nextPendingIndex(queue, 0))
        assertEquals(-1, QueuePlan.nextPlayableIndex(queue, 2))
        assertEquals(-1, QueuePlan.nextPendingIndex(queue, 2))
    }

    @Test
    fun aRefillAlwaysHasSomethingToPlay() {
        // Every pool is already in the queue: the last resort still hands rows back, because
        // a repeat is what "never stops" means (v2.9.1, kept for the two-song report).
        val known = (1..3).map { track(video(it), "들은 곡 $it") }
        val queued = known.map { it.id }.toSet()
        val rows = EndlessQueue.pick(
            pools = listOf(EndlessQueue.Pool(known, strict = false)),
            queuedIds = queued,
            recentIds = queued,
            seedId = known.first().id
        )
        assertEquals(2, rows.size)
        assertTrue(rows.all { QueuePlan.isPlayable(it) })
        // A catalogue row waiting for its stream is never appended: it would stop the player.
        val waiting = EndlessQueue.pick(
            pools = listOf(EndlessQueue.Pool(listOf(catalogue(1)), strict = false)),
            queuedIds = emptySet(),
            recentIds = emptySet(),
            seedId = null
        )
        assertTrue(waiting.isEmpty())
    }

    // ------------------------------------------------------------------
    // 3. The playback log the report can be pasted from
    // ------------------------------------------------------------------

    @Test
    fun theLogKeepsTheLastThirtyLinesAndCopiesAsText() {
        PlaybackLog.resetForTest()
        // The log keeps its last MAX_LINES lines whatever the cap is; ten more are overflow.
        repeat(PlaybackLog.MAX_LINES + 10) { PlaybackLog.note("곡", "line $it") }
        val lines = PlaybackLog.snapshot()
        assertEquals(PlaybackLog.MAX_LINES, lines.size)
        assertEquals(true, lines.first().endsWith("line 10"))
        assertEquals(true, lines.last().endsWith("line ${PlaybackLog.MAX_LINES + 9}"))
        val text = PlaybackLog.text("2.9.3", "나눠 불러오기 (빠른 시작)")
        assertTrue(text.contains("v2.9.3"))
        assertTrue(text.contains("나눠 불러오기"))
        assertTrue(text.contains("line ${PlaybackLog.MAX_LINES + 9}"))
        assertFalse(text.contains("line 9"))
        PlaybackLog.clear()
        assertTrue(PlaybackLog.snapshot().isEmpty())
    }

    // ------------------------------------------------------------------
    // 4. 시작 로딩: the choice, and the order it draws the home in
    // ------------------------------------------------------------------

    @Test
    fun theStartupChoiceIsSavedAndComesBackOnTheNextLaunch() {
        // A fresh install waits for the first screen, not for every shelf.
        SettingsStore.resetForTest()
        assertEquals(StartupLoadMode.Progressive, SettingsStore.get(context).startupLoad.value)

        SettingsStore.get(context).setStartupLoad(StartupLoadMode.Together)
        SettingsStore.resetForTest()
        assertEquals(StartupLoadMode.Together, SettingsStore.get(context).startupLoad.value)

        SettingsStore.get(context).setStartupLoad(StartupLoadMode.Progressive)
        SettingsStore.resetForTest()
        assertEquals(StartupLoadMode.Progressive, SettingsStore.get(context).startupLoad.value)
    }

    @Test
    fun thePageKeepsItsShapeWhileItFills() {
        // The rows a launch always draws are on the page before anything has answered.
        val placeholders = HomeRows.placeholders()
        assertTrue(placeholders.size >= 8)
        assertTrue(placeholders.all { it.loading && it.tracks.isEmpty() })
        assertTrue(placeholders.map { it.title }.containsAll(
            listOf(HomeRows.QUICK, HomeRows.HOT) + HomeRows.GENRES + listOf(HomeRows.CURATED)
        ))

        // A row that answered replaces its own placeholder where it stands...
        val answered = MusicSection(HomeRows.HOT, tracks = listOf(track(video(9), "인기곡")))
        val filled = HomeMerge.fill(placeholders, listOf(answered))
        assertEquals(placeholders.size, filled.size)
        val hot = filled.first { it.title == HomeRows.HOT }
        assertFalse(hot.loading)
        assertEquals(listOf("인기곡"), hot.tracks.map { it.title })
        // ...and the rows before it have not moved.
        assertEquals(HomeRows.QUICK, filled.first().title)

        // A row the page did not have yet is added behind the ones it does.
        val extra = MusicSection("새 선반", tracks = listOf(track(video(10), "새 곡")))
        assertEquals("새 선반", HomeMerge.fill(placeholders, listOf(extra)).last().title)
    }

    @Test
    fun theChartAndTheGenresAreKeptForHalfAnHour() {
        ChartCache.clear(context)
        val rows = listOf(track(video(1), "차트 1위"), track(video(2), "차트 2위"))
        ChartCache.put(context, "top:Melon", rows, now = 1_000L)
        val read = ChartCache.get(context, "top:Melon", now = 1_000L + 60_000L)
        assertEquals(rows.map { it.title }, read?.map { it.title })
        // Two minutes later it is still the answer; past the window it is asked for again.
        assertTrue(ChartCache.get(context, "top:Melon", now = 1_000L + ChartCache.TTL_MS - 1L) != null)
        assertEquals(null, ChartCache.get(context, "top:Melon", now = 1_000L + ChartCache.TTL_MS))
        assertEquals(null, ChartCache.get(context, "genre:51", now = 1_000L))
        ChartCache.clear(context)
    }

    @Test
    fun anOrdinaryYouTubeAddressOpensTheSameWayMusicDoes() {
        // v2.9.2: the app is in the chooser for youtube.com and youtu.be too, so every shape
        // those links have must read as what it names.
        assertEquals(MusicLink.Song(video(3)), MusicLink.parse("https://www.youtube.com/watch?v=${video(3)}"))
        assertEquals(MusicLink.Song(video(3)), MusicLink.parse("https://youtube.com/watch?v=${video(3)}&t=42s"))
        assertEquals(MusicLink.Song(video(3)), MusicLink.parse("https://youtu.be/${video(3)}"))
        assertEquals(MusicLink.Song(video(3)), MusicLink.parse("https://m.youtube.com/shorts/${video(3)}"))
        assertEquals(MusicLink.Playlist("PLabc123"), MusicLink.parse("https://www.youtube.com/playlist?list=PLabc123"))
        // A link that names nothing playable changes nothing.
        assertEquals(MusicLink.Unknown, MusicLink.parse("https://www.youtube.com/"))
        assertEquals(MusicLink.Unknown, MusicLink.parse("https://example.com/watch?v=${video(3)}"))
    }

    @Test
    fun aStoredValueThisBuildDoesNotKnowFallsBackToTheFastStart() {
        assertEquals(StartupLoadMode.Progressive, StartupLoadMode.of(null))
        assertEquals(StartupLoadMode.Progressive, StartupLoadMode.of(""))
        assertEquals(StartupLoadMode.Progressive, StartupLoadMode.of("SomethingNew"))
        assertEquals(StartupLoadMode.Together, StartupLoadMode.of("Together"))
        assertEquals(StartupLoadMode.Together, StartupLoadMode.of("Together "))
        // Each choice says what it does, in the listener's words.
        assertTrue(StartupLoadMode.Progressive.label.contains("빠른"))
        assertTrue(StartupLoadMode.Together.label.contains("한 번에"))
    }

    @Test
    fun progressiveDrawsInPiecesAndTogetherDrawsOnce() {
        val quick = MusicSection("빠르게 선택", tracks = listOf(track(video(1), "빠르게")))
        val hot = MusicSection("지금 인기", tracks = listOf(track(video(2), "인기")))
        val rest = listOf(MusicSection("K-POP 믹스", tracks = listOf(track(video(3), "믹스"))))

        assertTrue(StartupLoad.publishesEarly(StartupLoadMode.Progressive))
        assertFalse(StartupLoad.publishesEarly(StartupLoadMode.Together))

        // 나눠 불러오기: the local row first, then 지금 인기, then the rest - each a whole page
        // that only ever grows.
        val early = StartupLoad.stages(StartupLoadMode.Progressive, listOf(quick), listOf(hot), rest)
        assertEquals(3, early.size)
        assertEquals(listOf("빠르게 선택"), early[0].map { it.title })
        assertEquals(listOf("빠르게 선택", "지금 인기"), early[1].map { it.title })
        assertEquals(listOf("빠르게 선택", "지금 인기", "K-POP 믹스"), early[2].map { it.title })

        // 한 번에 모두: one page, at the end.
        val together = StartupLoad.stages(StartupLoadMode.Together, listOf(quick), listOf(hot), rest)
        assertEquals(1, together.size)
        assertEquals(3, together.first().size)

        // The last stage is always the whole page.
        assertEquals(3, StartupLoad.whole(StartupLoadMode.Progressive, listOf(quick), listOf(hot), rest).size)
        assertEquals(3, StartupLoad.whole(StartupLoadMode.Together, listOf(quick), listOf(hot), rest).size)

        // A stage that adds nothing never redraws the page.
        assertEquals(1, StartupLoad.stages(StartupLoadMode.Progressive, emptyList(), emptyList(), emptyList()).size)
        assertEquals(1, StartupLoad.stages(StartupLoadMode.Together, emptyList(), emptyList(), emptyList()).size)
    }
}
