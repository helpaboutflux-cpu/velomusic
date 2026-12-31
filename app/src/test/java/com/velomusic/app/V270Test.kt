package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.FlowPace
import com.velomusic.app.data.IssueReports
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.Listening
import com.velomusic.app.data.ListeningScope
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.RemoteCommand
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.StorageReport
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.ui.PlayerPages
import com.velomusic.app.ui.PhoneView
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.followDaysLabel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.7.0: the opening at the measured pace, the player's last frames, the listener's page
 * order, the listening scope that leaves YouTube videos out, the day counter of a follow,
 * the storage numbers, and the report a listener files.
 *
 * The parts that must not drift are pure or read the settings file directly, so each one is
 * checked here without a device.
 */
@RunWith(RobolectricTestRunner::class)
class V270Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun resetScope() {
        ListeningScope.includeYoutubeVideos = false
    }

    // ---- the opening ------------------------------------------------------

    @Test
    fun theOpeningRunsOnTheMeasuredClockByDefault() {
        // v2.4.0 forced 1.80x; the listener sent the recording back. 1.00x is the reference
        // video's own 660ms flight, and that is what a fresh install now uses.
        assertEquals(1.00f, FlowPace.DEFAULT, 0.0001f)
        assertEquals(660, WaterFlow.openingFlightMs(FlowPace.DEFAULT))
        assertEquals(150, WaterFlow.openingHoldMs(FlowPace.DEFAULT))
        // The forced pace is still reachable from the slider, and is exactly 366ms.
        assertEquals(366, WaterFlow.openingFlightMs(FlowPace.FORCED_240))
        // The slowest setting gives the longest flight, never a shorter one.
        assertTrue(WaterFlow.openingFlightMs(FlowPace.MIN) > 660)
    }

    @Test
    fun aStoredPaceIsHonouredAndTheForcedOneComesHome() {
        // A prefs file exactly as v2.4.0 left it: the value 1.80 and no v2.7.0 flag.
        val prefs = context.getSharedPreferences("velo_settings", Context.MODE_PRIVATE)
        prefs.edit()
            .putFloat("flow_speed", 1.80f)
            .putBoolean("flow_speed_v240", true)
            .remove("flow_speed_v270")
            .commit()
        SettingsStore.resetForTest()
        assertEquals(1.00f, SettingsStore.get(context).flowSpeedValue, 0.0001f)

        // A pace the listener picked afterwards is kept, on this launch and the next.
        prefs.edit().putFloat("flow_speed", 1.35f).putBoolean("flow_speed_v270", true).commit()
        SettingsStore.resetForTest()
        assertEquals(1.35f, SettingsStore.get(context).flowSpeedValue, 0.0001f)
        SettingsStore.get(context).setFlowSpeed(0.80f)
        SettingsStore.resetForTest()
        assertEquals(0.80f, SettingsStore.get(context).flowSpeedValue, 0.0001f)
    }

    // ---- the player's fades and the last pixel ---------------------------

    @Test
    fun theCollapseFadesAcrossTheWholeMove() {
        // Both fades are whole at one end and gone at the other, and neither moves backwards
        // in between: no band where a control blinks on.
        //
        // v2.8.0 turned the card's colour blend around: 0 is the bar's light surface and 1
        // is the player's base, so the collapse starts turning light on its first frame
        // instead of staying dark until the last two.
        assertEquals(1f, WaterFlow.miniRowAlpha(0f), 0.0001f)
        assertEquals(0f, WaterFlow.miniRowAlpha(1f), 0.0001f)
        assertEquals(0f, WaterFlow.playerSurfaceBlend(0f), 0.0001f)
        assertEquals(1f, WaterFlow.playerSurfaceBlend(1f), 0.0001f)
        var lastRow = 2f
        var lastSurface = -1f
        for (i in 0..100) {
            val t = i / 100f
            val row = WaterFlow.miniRowAlpha(t)
            val surface = WaterFlow.playerSurfaceBlend(t)
            assertTrue("row alpha rises at $t", row <= lastRow + 0.0001f)
            assertTrue("surface blend rises at $t", surface >= lastSurface - 0.0001f)
            lastRow = row
            lastSurface = surface
        }
        // The wider bands mean the controls are still fading at half a collapse, instead of
        // having finished in the first fifth.
        // v2.15.24: the bar's row leaves inside 0 -> 0.12, so it is still fading at 0.06.
        val midRow = WaterFlow.miniRowAlpha(0.06f)
        assertTrue("the bar's row is still fading at 0.06: $midRow", midRow in 0.05f..0.95f)
        val midSurface = WaterFlow.playerSurfaceBlend(0.5f)
        assertTrue("the card's colour is still blending at 0.50: $midSurface", midSurface in 0.05f..0.95f)
    }

    @Test
    fun theCoverKeepsMovingToTheLastFrame() {
        // The cover used to stop at 0.88 while the spring still had a tail; now its own clock
        // is the sheet's, and the last frame is exactly the player's cover rectangle.
        assertEquals(0.5f, WaterFlow.coverProgress(0.5f), 0.0001f)
        assertEquals(1f, WaterFlow.coverProgress(1f), 0.0001f)
        assertTrue(WaterFlow.coverProgress(0.95f) > 0.9f)
        // A spring that stops a ten-thousandth short is invisible, and still lands.
        assertEquals(0.0001f, WaterFlow.PLAYER_VISIBILITY_THRESHOLD, 0.0000001f)
        assertTrue(WaterFlow.PLAYER_VISIBILITY_THRESHOLD < 0.01f)
    }

    // ---- the player's page order ----------------------------------------

    @Test
    fun thePageOrderIsReadAndMoved() {
        // A fresh install: the five pages in the shipped order.
        assertEquals(PlayerPages.defaultOrder, PlayerPages.parse(null))
        // A saved order keeps its own pages and appends any this build added. The player is
        // the first page whatever the saved string says (v2.9.1): a forward step off the last
        // page has to come home, and it can only do that if home is the first page.
        val saved = PlayerPages.parse("Lyrics,Player,Queue")
        assertEquals(PhoneView.Player, saved.first())
        assertEquals(PhoneView.Lyrics, saved[1])
        assertEquals(5, saved.size)
        assertTrue(saved.contains(PhoneView.Artist) && saved.contains(PhoneView.Info))
        // An unknown name is skipped, and a duplicated one does not appear twice.
        assertEquals(5, PlayerPages.parse("Nope,Player,Player").size)
        // Moving a page clamps at both ends.
        val order = PlayerPages.defaultOrder
        assertEquals(
            listOf(PhoneView.Player, PhoneView.Queue, PhoneView.Lyrics, PhoneView.Artist, PhoneView.Info),
            PlayerPages.moved(order, PhoneView.Lyrics, 1)
        )
        assertEquals(order, PlayerPages.moved(order, PhoneView.Player, -1))
        assertEquals(order, PlayerPages.moved(order, PhoneView.Info, 1))
    }

    // ---- what counts as listening ---------------------------------------

    private fun event(
        id: String,
        kind: TrackKind,
        source: ListenSource,
        artist: String = "테스트"
    ) = PlayEvent(
        id = id,
        trackId = id,
        title = id,
        artist = artist,
        thumbnail = null,
        startedAt = 1_000_000L,
        listenedMs = 60_000L,
        source = source.key,
        kind = kind.name
    )

    @Test
    fun youtubeVideosAreLeftOutUnlessAsked() {
        val events = listOf(
            event("song", TrackKind.MUSIC, ListenSource.YouTube),
            event("clip", TrackKind.VIDEO, ListenSource.YouTube),
            event("short", TrackKind.SHORT, ListenSource.YouTube),
            event("home", TrackKind.MUSIC, ListenSource.Home)
        )
        ListeningScope.includeYoutubeVideos = false
        assertEquals(2, Listening.aggregate(events).plays)
        // A song from YouTube is still a song: only the videos leave.
        assertTrue(ListeningScope.visible(events).any { it.trackId == "song" })
        ListeningScope.includeYoutubeVideos = true
        assertEquals(4, Listening.aggregate(events).plays)
    }

    @Test
    fun aListensKindSurvivesTheFile() {
        val row = event("v1", TrackKind.VIDEO, ListenSource.YouTube)
        val back = PlayEvent.fromJson(row.toJson())
        assertEquals("VIDEO", back.kind)
        assertTrue(back.isYoutubeVideo)
        // An older row with no kind is a song, as every event that is not a video is.
        val old = PlayEvent.fromJson(event("s1", TrackKind.MUSIC, ListenSource.Search).toJson())
        assertFalse(old.isYoutubeVideo)
    }

    @Test
    fun theStatisticsDefaultLeavesVideosOut() {
        SettingsStore.resetForTest()
        val settings = SettingsStore.get(context)
        assertFalse(settings.includeYoutubeInStats.value)
        settings.setIncludeYoutubeInStats(true)
        assertTrue(ListeningScope.includeYoutubeVideos)
        settings.setIncludeYoutubeInStats(false)
        assertFalse(ListeningScope.includeYoutubeVideos)
    }

    // ---- a follow's day counter ------------------------------------------

    @Test
    fun theDayCounterCountsTheFollowDayAsDayOne() {
        assertEquals("팬이에요", followDaysLabel(0))
        assertEquals("오늘부터 팬이에요", followDaysLabel(1))
        assertEquals("12일 동안 팬이에요", followDaysLabel(12))
    }

    // ---- storage and reports --------------------------------------------

    @Test
    fun storageSizesReadAsPeopleWriteThem() {
        assertEquals("0 B", StorageReport.sizeLabel(0))
        assertEquals("12 KB", StorageReport.sizeLabel(12 * 1024L))
        assertEquals("1.5 MB", StorageReport.sizeLabel((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.00 GB", StorageReport.sizeLabel(2L * 1024 * 1024 * 1024))
    }

    @Test
    fun aReportCarriesTheSongAndTheVersion() {
        val row = Track(id = "abc", title = "이상한 곡", artist = "가수", album = "앨범")
        val report = IssueReports.add(context, row, "sync", "2절이 늦어요", "LRCLIB", "2.7.0")
        assertTrue(report.text().contains("이상한 곡"))
        assertTrue(report.text().contains("가사 출처: LRCLIB"))
        assertTrue(report.text().contains("v2.7.0"))
        assertTrue(IssueReports.recent(context).any { it.trackId == "abc" })
        IssueReports.clear(context)
        assertTrue(IssueReports.recent(context).isEmpty())
    }

    @Test
    fun aTransferKeyCarriesTheSongItself() {
        val cmd = RemoteCommand(
            id = "c1",
            action = "transfer",
            from = "phone",
            at = 1_000L,
            trackId = "abc",
            title = "노래",
            artist = "가수",
            thumbnail = "https://example.test/a.jpg"
        )
        val back = RemoteCommand.fromJson(cmd.toJson())!!
        assertEquals("transfer", back.action)
        assertEquals("노래", back.title)
        assertEquals("가수", back.artist)
        assertEquals("https://example.test/a.jpg", back.thumbnail)
    }
}
