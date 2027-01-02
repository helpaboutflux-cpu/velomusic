package com.velomusic.app

import com.velomusic.app.data.MusicSearchTab
import com.velomusic.app.data.MusicSearchTabRule
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.StatsPeriod
import com.velomusic.app.data.StatsScope
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.moment.MomentChapter
import com.velomusic.app.moment.MomentTimeline
import com.velomusic.app.moment.momentTag
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.VideoSheetRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * v2.15.35 - the listener's batch for the new year:
 *
 *  - 통계: four clean period tabs (전체 · 연도 · 월 · 오늘); inside 월 a picked date shows ONLY
 *    that date and never the month's numbers beside it.
 *  - Moment: the story's tag derives from the year (2027 -> "Moment 27"); the filter/더보기
 *    row above the hero is gone; Time Machine shows at most 5 rows with 더보기; the public
 *    era chart has no 2026 yet, so 2026 loads from the device's own listens; the last slide
 *    is played to its very end instead of stopping at the outro's last beat.
 *  - 유튜브: per-profile YouTube session keys; the false "video not supported" notice is
 *    gone; collapsing the video player keeps VIDEO mode and only 오디오로 듣기 turns it off;
 *    headphones icon; in-player quality pick (자동 · 1080p · 720p · 480p · 360p); swipe down
 *    on the picture collapses to the mini bar.
 *  - 음악 검색: the Music tab's own 유튜브 chip - 전체 never mixes YouTube rows, and a tap on
 *    a Music 유튜브 row plays audio-only from 0:00.
 *  - 재생 시 플레이어 자동 열기 setting (default true).
 */
@RunWith(RobolectricTestRunner::class)
class V21535Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private val kst: TimeZone = TimeZone.getTimeZone("Asia/Seoul")

    private fun at(y: Int, m: Int, d: Int, h: Int = 12, min: Int = 0): Long =
        Calendar.getInstance(kst).apply {
            set(y, m - 1, d, h, min, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun event(
        id: String,
        trackId: String = "vid$id".padEnd(11, 'x').take(11),
        title: String = "Song $id",
        artist: String = "Artist $id",
        startedAt: Long,
        listenedMs: Long = 180_000,
        kind: String = TrackKind.MUSIC.name
    ) = PlayEvent(
        id = id,
        trackId = trackId,
        title = title,
        artist = artist,
        thumbnail = null,
        startedAt = startedAt,
        listenedMs = listenedMs,
        kind = kind
    )

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21535() {
        assertEquals("2.15.36", BuildConfig.VERSION_NAME)
        assertEquals(91, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 91"))
        assertTrue(gradle.contains("versionName = \"2.15.36\""))
        assertTrue(
            File(app, "release-notes-2.15.35.md").isFile ||
                File("release-notes-2.15.35.md").isFile ||
                File("../release-notes-2.15.35.md").isFile ||
                File("../../release-notes-2.15.35.md").isFile
        )
    }

    // ---- 1. 통계: 전체 · 연도 · 월 · 오늘 ------------------------------------------------

    @Test
    fun theStatsPeriodTabsAreExactlyTheFourRequested() {
        assertEquals(listOf("전체", "연도", "월", "오늘"), StatsPeriod.entries.map { it.label })
        val stats = source("ui/StatsScreen.kt")
        assertTrue("the page draws the four tabs", stats.contains("StatsPeriod.entries.forEach"))
        assertTrue("month picker returns to the whole month", stats.contains("월 전체로"))
        assertTrue("the chosen date is scoped inside 월", stats.contains("StatsScope.eventsFor("))
        // The old top date strip (전체 chip + days) is no longer the page's top control.
        assertFalse(stats.contains("DayChip(\"전체\""))
    }

    @Test
    fun theMonthNeverMixesItsNumbersWithAPickedDates() {
        val jan1 = at(2027, 1, 1, 10)
        val jan2 = at(2027, 1, 2, 10)
        val dec31 = at(2026, 12, 31, 23)
        val events = listOf(
            event("a", startedAt = jan1, listenedMs = 60_000),
            event("b", startedAt = jan2, listenedMs = 120_000),
            event("c", startedAt = dec31, listenedMs = 300_000)
        )
        val now = at(2027, 1, 2, 12)

        // 월 (no date): this month only - January 2027.
        val month = StatsScope.eventsFor(StatsPeriod.MONTH, events, now, zone = kst)
        assertEquals(listOf("a", "b"), month.map { it.id })

        // 월 with a picked date: ONLY that date - never the month's other day.
        val pickedDay = StatsScope.startOfDay(jan1, kst)
        val day = StatsScope.eventsFor(StatsPeriod.MONTH, events, now, dayStart = pickedDay, zone = kst)
        assertEquals(listOf("a"), day.map { it.id })
        assertNotEquals(month.size, day.size)

        // 오늘: today only.
        val today = StatsScope.eventsFor(StatsPeriod.TODAY, events, now, zone = kst)
        assertEquals(listOf("b"), today.map { it.id })

        // 연도: the chosen year only.
        val y2026 = StatsScope.eventsFor(StatsPeriod.YEAR, events, now, year = 2026, zone = kst)
        assertEquals(listOf("c"), y2026.map { it.id })
        val y2027 = StatsScope.eventsFor(StatsPeriod.YEAR, events, now, year = 2027, zone = kst)
        assertEquals(listOf("a", "b"), y2027.map { it.id })

        // 전체: everything.
        assertEquals(3, StatsScope.eventsFor(StatsPeriod.ALL, events, now, zone = kst).size)

        // The years picker lists the current year and the past year, newest first.
        assertEquals(listOf(2027, 2026), StatsScope.years(events, now, kst))
    }

    @Test
    fun theMonthViewBranchSeparatesTheDigestFromThePickedDay() {
        val stats = source("ui/StatsScreen.kt")
        val monthTab = stats.substringAfter("StatsPeriod.MONTH -> {")
        val monthCardAt = monthTab.indexOf("MonthCard(month)")
        val pickedBranchAt = monthTab.indexOf("// ---- ONLY the chosen date")
        assertTrue("the month digest is drawn in the null-date branch", monthCardAt >= 0)
        assertTrue("the picked day is its own branch", pickedBranchAt > monthCardAt)
        assertTrue("the picked branch has the way back to the month", monthTab.contains("DayPickerBar("))
        // Between the picked branch start and the DatePickerBar no MonthCard is drawn.
        val pickedBlock = monthTab.substring(pickedBranchAt)
        assertFalse("the month card is not mixed into the picked day", pickedBlock.substringBefore("DayPickerBar(").contains("MonthCard("))
    }

    // ---- 2. Moment ---------------------------------------------------------------------

    @Test
    fun theMomentYearDerivesFromTheCalendarNotAHardcoded26() {
        assertEquals("Moment 27", momentTag(2027))
        assertEquals("Moment 26", momentTag(2026))
        assertEquals("Moment 0", momentTag(2100))
        val scenes = source("moment/MomentScenes.kt")
        val screen = source("moment/MomentScreen.kt")
        val save = source("moment/MomentSave.kt")
        assertFalse(scenes.contains("\"Moment 26\""))
        assertFalse(screen.contains("Moment 26"))
        assertFalse(save.contains("Moment 26"))
        assertFalse(save.contains("Moment26"))
        assertTrue(scenes.contains("momentTag("))
        // The home banner uses the current year from the clock.
        val home = source("moment/MomentHomeScreen.kt")
        assertTrue(home.contains("val thisYear = remember(now) { YearMomentBuilder.yearOf(now) }"))
        assertTrue(home.contains("yearLabel = thisYear.toString()"))
    }

    @Test
    fun theFilterAndMoreRowAboveTheMomentBannerIsGone() {
        val home = source("moment/MomentHomeScreen.kt")
        val heroAt = home.indexOf("MomentHero(")
        assertTrue(heroAt > 0)
        val beforeHero = home.substring(0, heroAt)
        // The list item block that sat above the hero is gone: no filter pill / keys there.
        val listStart = beforeHero.lastIndexOf("LazyColumn(")
        assertTrue(listStart >= 0)
        val aboveHero = beforeHero.substring(listStart)
        assertFalse("no filter pill above the banner", aboveHero.contains("ShelfFilterPill("))
        assertFalse("no filter key above the banner", aboveHero.contains("ShelfKey("))
        assertFalse(aboveHero.contains("shelfMenuOpen = true"))
        // The shelf keeps its own keys below the banner.
        assertTrue(home.substring(heroAt).contains("ShelfKey("))
    }

    @Test
    fun timeMachineShowsFiveRowsAndOpensTheRestWithMore() {
        assertEquals(5, TimeMachine.visibleCount(12, expanded = false))
        assertEquals(12, TimeMachine.visibleCount(12, expanded = true))
        assertEquals(3, TimeMachine.visibleCount(3, expanded = false))
        assertTrue(TimeMachine.hasMore(6))
        assertFalse(TimeMachine.hasMore(5))
        assertFalse(TimeMachine.hasMore(3))
        val screen = source("ui/TimeMachineScreen.kt")
        assertTrue(screen.contains("TimeMachine.visibleCount("))
        assertTrue(screen.contains("TimeMachine.hasMore("))
        assertTrue(screen.contains("\"더보기 · "))
    }

    @Test
    fun the2026YearlyChartLoadsFromTheDeviceWhenThePublicArchiveHasNo2026Yet() {
        // The picker in 2027 starts at 2026 (last finished year).
        val now = at(2027, 1, 2, 12)
        val years = TimeMachine.years(now = now)
        assertEquals(2026, years.first())
        assertTrue(years.contains(2026))

        val events = listOf(
            event("a", trackId = "aaaaaaaaaaa", title = "Big", startedAt = at(2026, 3, 1), listenedMs = 400_000),
            event("b", trackId = "aaaaaaaaaaa", title = "Big", startedAt = at(2026, 4, 1), listenedMs = 200_000),
            event("c", trackId = "bbbbbbbbbbb", title = "Small", startedAt = at(2026, 5, 1), listenedMs = 100_000),
            event("d", trackId = "ccccccccccc", title = "New", startedAt = at(2027, 1, 1), listenedMs = 900_000)
        )
        val chart = TimeMachine.localYearChart(events, 2026)
        assertEquals(listOf("aaaaaaaaaaa", "bbbbbbbbbbb"), chart.map { it.id })
        assertEquals("Big", chart.first().title)
        assertEquals(TrackKind.MUSIC, chart.first().kind)
        // 2027's listens do not leak into the 2026 chart.
        assertTrue(chart.none { it.id == "ccccccccccc" })
        // No listens in a year -> nothing invented.
        assertTrue(TimeMachine.localYearChart(events, 2020).isEmpty())

        // The view model falls back to the device chart when the public one is empty.
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("TimeMachine.localYearChart("))
        assertTrue(vm.contains("fromDevice = true"))
        assertTrue(vm.contains("data class Ready(val year: Int, val tracks: List<Track>, val fromDevice: Boolean = false)"))
    }

    @Test
    fun theMomentStoryPlaysTheLastSlideToItsVeryEnd() {
        val timeline = MomentTimeline()
        val total = timeline.totalSeconds
        assertEquals(MomentChapter.OUTRO, timeline.pages.last())

        // Past the outro's only beat (1.9s of 6.2s): the old code set finished here and froze
        // the clock, cutting the final slide off.
        timeline.seekTo(total - 2.0f)
        val handled = timeline.tapNext()
        assertTrue(handled)
        assertFalse("the clock is still running to the end of the outro", timeline.finished)
        var guard = 0
        while (guard++ < 300) {
            timeline.step(0.016f)
            if (timeline.finished) break
        }
        assertTrue("the story reaches its very end", timeline.storySeconds >= total - 0.01f)
        assertTrue(timeline.finished)
        // The last page is still mounted at the end, so the final slide renders completely.
        val mounted = timeline.mountedRange()
        assertEquals(timeline.pages.lastIndex, mounted % 32)

        // At the very end a tap still reports the story as finished (V190 behaviour kept).
        val again = MomentTimeline()
        again.seekTo(again.totalSeconds)
        assertTrue(again.tapNext())
        assertTrue(again.finished)
    }

    // ---- 3. 유튜브 ---------------------------------------------------------------------

    @Test
    fun theFalseVideoUnsupportedNoticeIsGone() {
        val files = listOf("player/PlaybackManager.kt", "ui/App.kt", "ui/VideoScreen.kt")
        files.forEach { name ->
            assertFalse(name, source(name).contains("화면 재생을 지원하지"))
        }
    }

    @Test
    fun collapsingKeepsVideoModeAndOnlyAudioOnlyTurnsThePictureOff() {
        val app = source("ui/App.kt")
        val video = source("ui/VideoScreen.kt")
        // Collapse from the watch screen keeps videoMode: no setVideoMode(false) there.
        val collapseFn = app.substringAfter("val collapseVideoToBar: () -> Unit = {")
            .substringBefore("}")
        assertFalse(collapseFn.contains("setVideoMode"))
        assertTrue(collapseFn.contains("videoCollapsed = true"))
        assertTrue(app.contains("onClose = collapseVideoToBar"))
        // The mini bar's expand brings the video player back while videoMode is on.
        val overlayOpen = app.substringAfter("PlayerOverlay(").substringBefore("onClose = {")
        assertTrue(overlayOpen.contains("PlaybackManager.state.value.videoMode"))
        assertTrue(overlayOpen.contains("videoOpen = true"))
        // Only the explicit 오디오로 듣기 path turns the picture off.
        assertTrue(video.contains("WatchChip(VeloIcons.Headphones, \"오디오로 듣기\", false) {"))
        val audioOnly = video.substringAfter("WatchChip(VeloIcons.Headphones, \"오디오로 듣기\", false) {")
            .substringBefore("}")
        assertTrue(audioOnly.contains("PlaybackManager.setVideoMode(context, false)"))
        assertTrue(video.contains("WatchKey(VeloIcons.Headphones, \"오디오로 듣기\", onOpenPlayer"))
        assertFalse(video.contains("WatchChip(VeloIcons.Lyrics, \"오디오로 듣기\""))
    }

    @Test
    fun theVideoStageSwipesDownToCollapseToTheMiniBar() {
        assertTrue(VideoSheetRule.collapseOnRelease(dragPx = 300f, velocityPxPerSec = 0f, thresholdPx = 200f, minVelocityPxPerSec = 1800f))
        assertTrue(VideoSheetRule.collapseOnRelease(dragPx = 40f, velocityPxPerSec = 2200f, thresholdPx = 200f, minVelocityPxPerSec = 1800f))
        assertFalse(VideoSheetRule.collapseOnRelease(dragPx = 40f, velocityPxPerSec = 200f, thresholdPx = 200f, minVelocityPxPerSec = 1800f))
        assertFalse(VideoSheetRule.collapseOnRelease(dragPx = -50f, velocityPxPerSec = 3000f, thresholdPx = 200f, minVelocityPxPerSec = 1800f))
        assertEquals(72f, VideoSheetRule.COLLAPSE_DP, 0.001f)
        assertEquals(72f, VideoSheetRule.thresholdPx(1f), 0.001f)

        val video = source("ui/VideoScreen.kt")
        assertTrue(video.contains("orientation = Orientation.Vertical"))
        assertTrue(video.contains("VideoSheetRule.collapseOnRelease("))
        assertTrue(video.contains("if (collapse) onClose()"))
        // MochySheet's animation math was not touched for this release.
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("ARRIVAL_THRESHOLD = 0.0005f"))
    }

    @Test
    fun theAudioOnlyIconIsHeadphones() {
        val icons = source("ui/VeloIcons.kt")
        assertTrue(icons.contains("val Headphones by lazy"))
        val video = source("ui/VideoScreen.kt")
        assertTrue(video.contains("VeloIcons.Headphones"))
        assertFalse(video.contains("VeloIcons.Lyrics, \"오디오로 듣기\""))
    }

    @Test
    fun theWatchScreenOffersQualityAndAppliesIt() {
        val prevChoice = StreamResolver.VideoQuality.current
        val prevWifi = StreamResolver.VideoQuality.onWifi
        val prevCap = StreamResolver.VideoQuality.inlineCap
        try {
            StreamResolver.VideoQuality.current = StreamResolver.VideoQuality.Standard
            StreamResolver.VideoQuality.onWifi = false
            StreamResolver.setInlineCap(null)
            assertEquals(480, StreamResolver.effectiveCap())
            StreamResolver.setInlineCap(720)
            assertEquals(720, StreamResolver.effectiveCap())
            assertEquals("720p", StreamResolver.VideoQuality.inlineLabel(StreamResolver.VideoQuality.inlineCap))
            StreamResolver.setInlineCap(1080)
            assertEquals(1080, StreamResolver.effectiveCap())
            StreamResolver.setInlineCap(360)
            assertEquals(360, StreamResolver.effectiveCap())
            StreamResolver.setInlineCap(null)
            assertEquals("자동", StreamResolver.VideoQuality.inlineLabel(StreamResolver.VideoQuality.inlineCap))
            assertEquals(480, StreamResolver.effectiveCap())
        } finally {
            StreamResolver.VideoQuality.current = prevChoice
            StreamResolver.VideoQuality.onWifi = prevWifi
            StreamResolver.VideoQuality.inlineCap = prevCap
        }
        val video = source("ui/VideoScreen.kt")
        assertTrue(video.contains("화질 · \$qualityLabel"))
        listOf("자동", "1080p", "720p", "480p", "360p").forEach {
            assertTrue("option $it", video.contains("\"$it\" to"))
        }
        assertTrue(video.contains("PlaybackManager.applyVideoQuality(context)"))
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("fun applyVideoQuality(context: Context)"))
        assertTrue(pm.contains("StreamResolver.forget(track.id)"))
        val resolver = source("player/StreamResolver.kt")
        assertTrue(resolver.contains("fun forget(videoId: String)"))
    }

    @Test
    fun eachMusicProfileHasItsOwnYouTubeSessionKeys() {
        assertEquals("yt_cookies", YouTubeAuth.prefKey("yt_cookies", "default"))
        assertEquals("yt_cookies_p2", YouTubeAuth.prefKey("yt_cookies", "p2"))
        assertEquals("yt_name_p2", YouTubeAuth.prefKey("yt_name", "p2"))
        assertNotEquals(
            YouTubeAuth.prefKey("yt_cookies", "default"),
            YouTubeAuth.prefKey("yt_cookies", "p2")
        )
        val ps = source("data/ProfileSwitch.kt")
        assertTrue(ps.contains("YouTubeAuth.useProfile(app, target)"))
        val auth = source("net/YouTubeAuth.kt")
        assertTrue(auth.contains("fun useProfile(context: Context, id: String)"))
        assertTrue(auth.contains("fun syncWebViewCookies(context: Context)"))
        val profiles = source("data/Profiles.kt")
        assertTrue(profiles.contains("YouTubeAuth.forgetProfile(app, target)"))
    }

    // ---- 4. 음악 검색의 유튜브 칩 ---------------------------------------------------------

    @Test
    fun musicSearchAllNeverMixesYoutubeRowsAndYoutubeChipPlaysAudioOnly() {
        val music = listOf(Track(id = "m1", title = "Song", artist = "A"))
        val yt = listOf(Track(id = "vid12345678", title = "Video", artist = "B", kind = TrackKind.VIDEO))
        assertEquals(music, MusicSearchTabRule.rowsFor(MusicSearchTab.ALL, music, yt))
        assertEquals(yt, MusicSearchTabRule.rowsFor(MusicSearchTab.YOUTUBE, music, yt))
        assertFalse(MusicSearchTabRule.startsAudioOnly(MusicSearchTab.ALL))
        assertTrue(MusicSearchTabRule.startsAudioOnly(MusicSearchTab.YOUTUBE))
        assertFalse(MusicSearchTabRule.shouldLoadYoutube(MusicSearchTab.ALL, true, "아이유"))
        assertFalse(MusicSearchTabRule.shouldLoadYoutube(MusicSearchTab.YOUTUBE, false, "아이유"))
        assertTrue(MusicSearchTabRule.shouldLoadYoutube(MusicSearchTab.YOUTUBE, true, "아이유"))
        assertEquals(listOf("전체", "유튜브"), MusicSearchTab.entries.map { it.label })

        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("MusicSearchTab.entries.forEach"))
        assertTrue(search.contains("onPlayVideo = playMusicYoutube"))
        // The musicResults (전체) branch receives only payload.music.
        val allBranch = search.substringAfter("} else if (mode == SearchMode.MUSIC) {")
            .substringBefore("} else if (mode == SearchMode.PLAYLISTS)")
        assertTrue(allBranch.contains("musicResults("))
        assertFalse(allBranch.contains("youtubeResults("))
        assertTrue("music rows read payload.music only", search.contains("val all = payload.music.distinctBy { it.id }"))

        val app = source("ui/App.kt")
        val audioFn = app.substringAfter("fun playYouTubeAudio(list: List<Track>, index: Int) {")
            .substringBefore("PlaybackManager.play(")
        assertTrue("no video screen for the Music 유튜브 chip", !audioFn.contains("videoOpen = true"))
        val playCall = app.substringAfter("fun playYouTubeAudio(list: List<Track>, index: Int) {")
            .substringBefore("}",)
        assertTrue(playCall.contains("videoItemIndex = null"))
        // The main YouTube tab still opens the video player.
        val playVideos = app.substringAfter("fun playVideos(")
            .substringBefore("fun playYouTubeAudio(")
        assertTrue(playVideos.contains("videoOpen = true"))
    }

    // ---- 5. 재생 시 플레이어 자동 열기 -----------------------------------------------------

    @Test
    fun theAutoOpenPlayerSettingDefaultsOnAndIsRespectedByPlayTracks() {
        val store = source("data/SettingsStore.kt")
        assertTrue(store.contains("prefs.getBoolean(\"auto_open_player\", true)"))
        assertTrue(store.contains("fun setAutoOpenPlayer(enabled: Boolean)"))
        assertTrue(source("ui/SettingsPanels.kt").contains("재생 시 플레이어 자동 열기"))
        assertTrue(source("ui/SettingsScreen.kt").contains("AutoOpenPlayerSection()"))

        val app = source("ui/App.kt")
        val tracks = app.substringAfter("fun playTracks(")
            .substringBefore("fun playVideos(")
        assertTrue(tracks.contains("playerOpen = settingsStore.autoOpenPlayer.value"))
        assertFalse("playTracks no longer forces the sheet open", tracks.contains("playerOpen = true"))
        val audioFn = app.substringAfter("fun playYouTubeAudio(")
            .substringBefore("PlaybackManager.play(")
        assertTrue(audioFn.contains("playerOpen = settingsStore.autoOpenPlayer.value"))
        // The mini bar tap still expands the player.
        assertTrue(app.contains("if (PlaybackManager.state.value.videoMode)"))
        assertTrue(app.contains("playerOpen = true\n                }"))
        // Main YouTube tab video playback always opens the video player explicitly.
        val videos = app.substringAfter("fun playVideos(").substringBefore("fun playYouTubeAudio(")
        assertTrue(videos.contains("videoOpen = true"))
    }
}
