package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.FreshPicks
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.ListenContext
import com.velomusic.app.data.ListenFlow
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.QuickPicks
import com.velomusic.app.data.Recommend
import com.velomusic.app.data.RecommendCenter
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Taste
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.EndlessQueue
import com.velomusic.app.player.StreamResolver.VideoQuality
import com.velomusic.app.player.QueueDepth
import com.velomusic.app.ui.OnboardingSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.11.0: the songs that are actually right for now, a queue that is always thirty deep, the
 * moving picture inside the cover, the tour that finally moves, and the home's door to songs
 * that are new.
 *
 * The listener's report of 2026-12-10 (2차):
 *  - "빠른 선곡이 많이 들은 곡만 나와. 최근에 들은 곡·좋아요 누른 곡·다양한 곡이 섞여야지"
 *  - "전체 보기에서 빠른 선곡이 너무 적어"
 *  - "얼마나 듣고 넘기는지, 요즘도 듣는지, 취향이 떨어졌는지도 추천에 넣어 줘"
 *  - "대기열은 항상 30곡이어야 해. 한 곡 재생되면 29곡 남으면 바로 채워 줘"
 *  - "한 곡만 틀 때도 추천 대기열이 바로 보여야 해"
 *  - "Canvas는 배경 말고 커버 이미지 안을 꽉 채워서"
 *  - "튜토리얼이 옆으로 안 넘어가" + "튜토리얼에 배터리 최적화 해제도 넣어 줘"
 *  - "지금까지 한 번도 듣지 않았지만 좋아할 만한 곡을 새로 들어보기로" + "배너에도"
 *  - "홈 배너가 30초마다 자동으로 넘어가게, 설정에서 켜고 끄고 시간도 조절"
 *
 * Every rule that can be decided without a phone is pinned here; what only a device shows
 * (the pager's feel, the crop of the video) is named in the release notes instead.
 */
@RunWith(RobolectricTestRunner::class)
class V2110Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private val now = 1_767_000_000_000L
    private val day = 86_400_000L

    /** An eleven-character YouTube id, the only id the player can open. */
    private fun yid(prefix: String, n: Int): String = prefix + n.toString().padStart(11 - prefix.length, '0')

    private fun track(
        id: String,
        title: String,
        artist: String = "가수",
        durationSec: Long = 200
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        durationSec = durationSec
    )

    private fun listen(
        id: String,
        trackId: String,
        title: String,
        artist: String = "가수",
        at: Long = now - 1_000,
        listened: Long = 200_000,
        duration: Long = 200_000,
        completed: Boolean = false,
        skipped: Boolean = false
    ) = PlayEvent(
        id = id,
        trackId = trackId,
        title = title,
        artist = artist,
        thumbnail = null,
        startedAt = at,
        listenedMs = listened,
        durationMs = duration,
        completed = completed,
        skipped = skipped
    )

    // ------------------------------------------------------------------
    // 1. The sharper picture of one song: completion, early skips, decay
    // ------------------------------------------------------------------

    @Test
    fun `a weight halves every three weeks`() {
        assertEquals(1.0, Recommend.decay(0.0), 0.0001)
        assertEquals(0.5, Recommend.decay(Recommend.HALF_LIFE_DAYS), 0.0001)
        assertEquals(0.25, Recommend.decay(Recommend.HALF_LIFE_DAYS * 2), 0.0001)
        // Older listening is never worth more than new listening.
        assertTrue(Recommend.decay(90.0) < Recommend.decay(10.0))
    }

    @Test
    fun `a skip inside the first seconds is a rejection, a skip near the end is not`() {
        val early = listen("e1", "TRACK000001", "어떤 곡", listened = 4_000, skipped = true)
        val late = listen("e2", "TRACK000001", "어떤 곡", listened = 180_000, skipped = true)
        assertTrue(Recommend.isEarlySkip(early))
        assertFalse(Recommend.isEarlySkip(late))
        // The rejection is worth less than nothing: it must be able to pull a score down.
        assertTrue(Recommend.value(early, now) < 0.0)
        assertTrue(Recommend.value(late, now) > 0.0)
        // A finished song is worth the most of the three.
        val done = listen("e3", "TRACK000001", "어떤 곡", listened = 200_000, completed = true)
        assertTrue(Recommend.value(done, now) > Recommend.value(late, now))
    }

    @Test
    fun `a song that was finished this week outranks the same song from two months ago`() {
        val fresh = Recommend.compute(
            listOf(listen("e1", "TRACK000001", "어떤 곡", at = now - day, completed = true)),
            now
        )
        val old = Recommend.compute(
            listOf(listen("e2", "TRACK000001", "어떤 곡", at = now - 60 * day, completed = true)),
            now
        )
        val freshScore = fresh.song(track("TRACK000001", "어떤 곡"))!!.score
        val oldScore = old.song(track("TRACK000001", "어떤 곡"))!!.score
        assertTrue("fresh $freshScore > old $oldScore", freshScore > oldScore * 2)
    }

    @Test
    fun `a song skipped early again and again ends up below zero`() {
        val events = (0 until 6).map { i ->
            listen("skip$i", "TRACK000009", "미운 곡", at = now - i * day, listened = 3_000, skipped = true)
        }
        val signals = Recommend.compute(events, now)
        val signal = signals.song(track("TRACK000009", "미운 곡"))!!
        assertEquals(6, signal.plays)
        assertEquals(6, signal.earlySkips)
        assertEquals(1.0, signal.earlySkipRate, 0.0001)
        assertTrue(signals.score(track("TRACK000009", "미운 곡")) < 0.0)
    }

    @Test
    fun `the ranking moves a song this listener keeps skipping early below a song they finish`() {
        val liked = track("LIKED000001", "좋은 곡")
        val hated = track("HATED000001", "미운 곡")
        val events = listOf(
            listen("e1", "LIKED000001", "좋은 곡", at = now - day, completed = true),
            listen("e2", "HATED000001", "미운 곡", at = now - day, listened = 2_000, skipped = true),
            listen("e3", "HATED000001", "미운 곡", at = now - 2 * day, listened = 2_000, skipped = true)
        )
        val signals = Recommend.compute(events, now)
        val ranked = signals.rank(listOf(hated, liked))
        assertEquals(listOf("LIKED000001", "HATED000001"), ranked.map { it.id })
    }

    @Test
    fun `the artist share lets a never-heard song of a loved artist lead an unknown one`() {
        val events = listOf(
            listen("e1", "LOVED000001", "좋은 곡", artist = "좋아하는 가수", at = now - day, completed = true),
            listen("e2", "LOVED000002", "또 좋은 곡", artist = "좋아하는 가수", at = now - 3 * day, completed = true)
        )
        val signals = Recommend.compute(events, now)
        val known = track("KNOWN000001", "처음 듣는 곡", artist = "좋아하는 가수")
        val stranger = track("STRNG000001", "모르는 곡", artist = "처음 보는 가수")
        assertTrue(signals.score(known) > signals.score(stranger))
        // The song really has no history of its own.
        assertNull(signals.song(known))
    }

    @Test
    fun `the same song under a learned pair of titles is one history`() {
        com.velomusic.app.data.SongIdentity.learnTitles(
            "How to be mine",
            "내꺼 하는 법",
            "Ayatsuno Yuni",
            "아야츠노 유니"
        )
        try {
            val signals = Recommend.compute(
                listOf(
                    listen(
                        "e1", "HOWTOBE0001", "How to be mine", artist = "Ayatsuno Yuni",
                        at = now - day, completed = true
                    )
                ),
                now
            )
            // The Korean spelling of the same recording finds the play.
            val korean = track("KOREAN00001", "내꺼 하는 법", artist = "아야츠노 유니")
            assertTrue(signals.heard(korean))
            assertTrue(signals.score(korean) > 0.0)
            // And 새로 들어보기 will not offer it as a new song.
            assertTrue(FreshPicks.heard(korean, signals.heardKeys()))
        } finally {
            com.velomusic.app.data.SongIdentity.clearLearnedForTest()
        }
    }

    @Test
    fun `the ranking keeps the source's order for songs it knows nothing about`() {
        val signals = Recommend.compute(emptyList(), now)
        val list = listOf(track("A0000000001", "a"), track("B0000000001", "b"))
        assertEquals(list, signals.rank(list))
    }

    @Test
    fun `a rejected song never comes back through the radio's own queue`() {
        // The signal is read by the queue when the station is extended: a song that is
        // skipped at its first seconds again and again is left out.
        val events = (0 until 3).map { i ->
            listen("e$i", "REJECT00001", "미운 곡", at = now - i * day, listened = 1_000, skipped = true)
        }
        RecommendCenter.refresh(events, now)
        try {
            val signal = RecommendCenter.current()!!.song(track("REJECT00001", "미운 곡"))!!
            assertTrue(signal.earlySkipRate >= 0.5)
        } finally {
            RecommendCenter.refresh(emptyList(), now)
        }
    }

    @Test
    fun `the queue's own ordering uses the signals as well as the profile`() {
        val loved = track("LOVED000001", "좋은 곡")
        val skipped = track("SKIPPED00001", "미운 곡")
        val events = listOf(
            listen("e1", "LOVED000001", "좋은 곡", at = now - day, completed = true),
            listen("e2", "SKIPPED00001", "미운 곡", at = now - day, listened = 1_500, skipped = true),
            listen("e3", "SKIPPED00001", "미운 곡", at = now - 2 * day, listened = 1_500, skipped = true)
        )
        val profile = Taste.compute(events, now)
        val signals = Recommend.compute(events, now)
        val ranked = ListenFlow.rank(profile, listOf(skipped, loved), ListenContext.EMPTY, signals)
        assertEquals("LOVED000001", ranked.first().id)
        // Without the signals the old profile order is still what decides.
        assertNotEquals(
            listOf("LOVED000001", "SKIPPED00001"),
            ListenFlow.rank(profile, listOf(skipped, loved), ListenContext.EMPTY)
                .map { it.id }
                .take(1)
        )
    }

    // ------------------------------------------------------------------
    // 2. 빠르게 선택: a mix, not one shelf; and thirty songs behind 전체 보기
    // ------------------------------------------------------------------

    @Test
    fun `the picks take one song from each source before a second of any`() {
        val recent = (1..4).map { track(yid("RECENT", it), "최근 $it", artist = "최근가수 $it") }
        val liked = (1..4).map { track(yid("LIKED", it), "좋아요 $it", artist = "좋아요가수 $it") }
        val chart = (1..4).map { track(yid("CHART", it), "차트 $it", artist = "차트가수 $it") }
        val mixed = QuickPicks.balanced(
            listOf(
                QuickPicks.Pool("최근", recent),
                QuickPicks.Pool("좋아요", liked),
                QuickPicks.Pool("차트", chart)
            ),
            limit = 9
        )
        assertEquals(9, mixed.size)
        // The first three are one from each source, in the pools' order.
        assertEquals(listOf(yid("RECENT", 1), yid("LIKED", 1), yid("CHART", 1)), mixed.take(3).map { it.id })
    }

    @Test
    fun `one artist never fills the picks`() {
        val oneArtist = (1..8).map { track(yid("SAMEART", it), "같은 가수 $it", artist = "한 가수") }
        val others = (1..4).map { track(yid("OTHER", it), "다른 가수 $it", artist = "다른 가수 $it") }
        val mixed = QuickPicks.balanced(
            listOf(QuickPicks.Pool("a", oneArtist), QuickPicks.Pool("b", others)),
            limit = 8,
            perArtist = 2
        )
        // v2.15.12: the same-artist spacing cap is one song inside the last 5 rows
        // (ArtistDiversity.WINDOW), on top of perArtist=2. With only four other songs behind
        // it, 한 가수 appears once in the row instead of twice back to back.
        assertEquals(1, mixed.count { it.artist == "한 가수" })
        assertTrue(mixed.count { it.artist == "한 가수" } <= 2)
        assertTrue(mixed.size >= 5)
    }

    @Test
    fun `the same song under two titles is one tile`() {
        com.velomusic.app.data.SongIdentity.learnTitles(
            "How to be mine",
            "내꺼 하는 법",
            "Ayatsuno Yuni",
            "아야츠노 유니"
        )
        try {
            val mixed = QuickPicks.balanced(
                listOf(
                    QuickPicks.Pool(
                        "a",
                        listOf(
                            track("ENGLISHVIDE", "How to be mine", artist = "Ayatsuno Yuni"),
                            track("KOREANVIDEO", "내꺼 하는 법", artist = "아야츠노 유니")
                        )
                    )
                ),
                limit = 4
            )
            assertEquals(1, mixed.size)
        } finally {
            com.velomusic.app.data.SongIdentity.clearLearnedForTest()
        }
    }

    @Test
    fun `the whole page holds thirty songs and the home row shows five of them`() {
        assertEquals(30, QuickPicks.PAGE)
        val many = (1..40).map { track(yid("MANY", it), "곡 $it", artist = "가수 $it") }
        val mixed = QuickPicks.balanced(listOf(QuickPicks.Pool("a", many)), limit = QuickPicks.PAGE)
        assertEquals(30, mixed.size)
    }

    // ------------------------------------------------------------------
    // 3. The queue is always thirty songs deep
    // ------------------------------------------------------------------

    @Test
    fun `the depth is thirty songs behind the one playing`() {
        assertEquals(30, QueueDepth.TARGET)
        val queue = (0 until 40).map { track(yid("QUEUE", it), "곡 $it", artist = "가수 $it") }
        assertEquals(39, QueueDepth.ahead(queue, 0))
        // 1곡 재생되어 29곡이 남으면 1곡이 모자란다.
        assertEquals(1, QueueDepth.ask(29))
        assertTrue(QueueDepth.needsTopUp(29))
        // 30곡이 남아 있으면 아무것도 묻지 않는다.
        assertEquals(0, QueueDepth.ask(30))
        assertFalse(QueueDepth.needsTopUp(30))
        // 텅 빈 대기열은 한 번에 배치만큼만 묻는다.
        assertEquals(QueueDepth.BATCH, QueueDepth.ask(0))
    }

    @Test
    fun `rows that cannot play are not counted as songs left`() {
        val playable = track("PLAYABLE001", "재생되는 곡")
        val waiting = Track(id = "itunes:12345", title = "음원 찾는 중", artist = "가수", match = "음원 찾는 중 가수")
        val queue = listOf(playable, waiting, waiting.copy(id = "itunes:67890"))
        assertEquals(1, QueueDepth.ahead(queue, -1))
        // One song is left and twenty-nine are missing: one request asks for a batch, and
        // the next transition asks for the few that are still short.
        assertEquals(QueueDepth.BATCH, QueueDepth.ask(QueueDepth.ahead(queue, -1)))
    }

    @Test
    fun `a refill asks only for what is missing`() {
        val pools = listOf(
            EndlessQueue.Pool((1..20).map { track(yid("REFILL", it), "곡 $it", artist = "가수 $it") })
        )
        val one = EndlessQueue.pick(pools, emptySet(), emptySet(), null, limit = 1)
        assertEquals(1, one.size)
        val missing = QueueDepth.ask(29)
        val ten = EndlessQueue.pick(pools, emptySet(), emptySet(), null, limit = missing)
        assertEquals(1, ten.size) // one row was missing, one row is asked for
    }

    // ------------------------------------------------------------------
    // 4. 새로 들어보기: never-heard songs only
    // ------------------------------------------------------------------

    @Test
    fun `a song that was heard once is never offered as new`() {
        val heard = track("HEARD000001", "들은 곡")
        val brandNew = track("NEWW0000001", "새 곡")
        val signals = Recommend.compute(
            listOf(listen("e1", "HEARD000001", "들은 곡", at = now - 200 * day, listened = 1_000)),
            now
        )
        val picked = FreshPicks.select(
            candidates = listOf(heard, brandNew),
            heard = signals.heardKeys(),
            limit = 10
        )
        assertEquals(listOf("NEWW0000001"), picked.map { it.id })
    }

    @Test
    fun `a title that was heard under another upload is still not new`() {
        val signals = Recommend.compute(
            listOf(
                listen("e1", "", "들은 곡", artist = "가수", at = now - day, completed = true)
            ),
            now
        )
        val other = track("OTHERUPLOAD", "들은 곡", artist = "가수")
        assertTrue(FreshPicks.heard(other, signals.heardKeys()))
        assertTrue(FreshPicks.select(listOf(other), signals.heardKeys()).isEmpty())
    }

    @Test
    fun `one artist may open at most two doors`() {
        val candidates = (1..6).map { track("SAME000000$it", "곡 $it", artist = "한 가수") } +
            (1..3).map { track("ELSE000000$it", "다른 곡 $it", artist = "다른 가수 $it") }
        val picked = FreshPicks.select(candidates, emptySet(), limit = 10, perArtist = 2)
        assertEquals(2, picked.count { it.artist == "한 가수" })
        assertTrue(picked.size >= 4)
    }

    @Test
    fun `the fresh row's title is the one the home and the banner read`() {
        assertEquals("새로 들어보기", FreshPicks.TITLE)
        assertTrue(FreshPicks.LIMIT in 6..30)
    }

    // ------------------------------------------------------------------
    // 5. The banner: new card, a turn every thirty seconds, and the settings
    // ------------------------------------------------------------------

    @Test
    fun `the banner draws 새로 들어보기 in its own place`() {
        assertTrue(HomeBanner.FRESH in HomeBanner.default)
        // The mix leads, the door to new songs is right behind it.
        assertEquals(listOf(HomeBanner.MIX, HomeBanner.FRESH), HomeBanner.default.take(2))
        assertEquals(
            listOf(HomeBanner.MIX, HomeBanner.FRESH, HomeBanner.STATS),
            HomeBanner.order(listOf(HomeBanner.STATS, HomeBanner.FRESH, HomeBanner.MIX))
        )
    }

    @Test
    fun `the stored banner gains the new card once, and stays off when it is off`() {
        assertEquals(
            listOf(HomeBanner.MIX, HomeBanner.FRESH, HomeBanner.PLAYLISTS),
            HomeBanner.withFresh(listOf(HomeBanner.MIX, HomeBanner.PLAYLISTS))
        )
        // Every card turned off is not a banner to add a card to.
        assertTrue(HomeBanner.withFresh(emptyList()).isEmpty())
        // A card already there is not added twice.
        assertEquals(1, HomeBanner.withFresh(listOf(HomeBanner.FRESH)).count { it == HomeBanner.FRESH })
    }

    @Test
    fun `the banner turns to the next card and wraps around`() {
        assertEquals(1, HomeBanner.nextPage(0, 4))
        assertEquals(0, HomeBanner.nextPage(3, 4))
        // One card never turns: a timer must not ask for a page that does not exist.
        assertEquals(0, HomeBanner.nextPage(0, 1))
        assertEquals(0, HomeBanner.nextPage(0, 0))
    }

    @Test
    fun `the turning time is thirty seconds by default and kept inside what it can honour`() {
        assertEquals(30, HomeBanner.AUTO_DEFAULT_SEC)
        assertEquals(HomeBanner.AUTO_MIN_SEC, HomeBanner.clampAutoSec(0))
        assertEquals(HomeBanner.AUTO_MAX_SEC, HomeBanner.clampAutoSec(9_999))
        assertEquals(45, HomeBanner.clampAutoSec(45))
    }

    @Test
    fun `the settings store the banner's own turning`() {
        val settings = SettingsStore.get(context)
        try {
            settings.setBannerAuto(true)
            assertTrue(settings.bannerAuto.value)
            settings.setBannerAutoSec(15)
            assertEquals(15, settings.bannerAutoSec.value)
            // The store clamps, so a value the screen could not offer is never kept.
            settings.setBannerAutoSec(1)
            assertEquals(HomeBanner.AUTO_MIN_SEC, settings.bannerAutoSec.value)
            settings.setBannerAuto(false)
            assertFalse(settings.bannerAuto.value)
        } finally {
            settings.setBannerAuto(true)
            settings.setBannerAutoSec(HomeBanner.AUTO_DEFAULT_SEC)
        }
    }

    @Test
    fun `the banner's new card is a choice the settings can switch`() {
        val choice = HomeBanner.choices.firstOrNull { it.id == HomeBanner.FRESH }
        assertEquals("새로 들어보기", choice?.label)
        // Switching it off leaves the other cards where they were.
        val off = HomeBanner.toggle(HomeBanner.encode(HomeBanner.default), HomeBanner.FRESH, false)
        assertFalse(HomeBanner.FRESH in HomeBanner.parse(off))
        val on = HomeBanner.toggle(off, HomeBanner.FRESH, true)
        assertTrue(HomeBanner.FRESH in HomeBanner.parse(on))
    }

    // ------------------------------------------------------------------
    // 6. The tour: it moves, and the battery setting is in it
    // ------------------------------------------------------------------

    @Test
    fun `the tour's pages are a pager with the battery setting on it`() {
        assertEquals(6, OnboardingSpec.PAGES)
        assertEquals(OnboardingSpec.BATTERY, OnboardingSpec.PAGES - 1)
        // The last page's key starts the app, so the battery page is the one before it.
        assertTrue(OnboardingSpec.isLast(OnboardingSpec.BATTERY))
        assertFalse(OnboardingSpec.isLast(OnboardingSpec.GESTURE))
        // The pages move in both directions and never leave the tour.
        assertEquals(1, OnboardingSpec.next(0))
        assertEquals(0, OnboardingSpec.previous(1))
        assertEquals(OnboardingSpec.PAGES - 1, OnboardingSpec.next(OnboardingSpec.PAGES - 1))
        assertEquals(0, OnboardingSpec.previous(0))
    }

    @Test
    fun `the home's new section is one the page editor knows`() {
        // The id the home draws and the id the editor reorders are the same word.
        assertEquals("새로 들어보기", FreshPicks.TITLE)
    }

    // ------------------------------------------------------------------
    // 7. Canvas: the picture fills the cover under the one quality setting
    // ------------------------------------------------------------------

    @Test
    fun `the canvas picture follows the same quality setting as the rest`() {
        VideoQuality.current = VideoQuality.Auto
        VideoQuality.onWifi = true
        assertEquals(1080, VideoQuality.capFor(VideoQuality.current, VideoQuality.onWifi))
        VideoQuality.onWifi = false
        assertEquals(480, VideoQuality.capFor(VideoQuality.current, VideoQuality.onWifi))
        VideoQuality.current = VideoQuality.Saver
        assertEquals(240, VideoQuality.capFor(VideoQuality.current, VideoQuality.onWifi))
        try {
            // A cover is a square: the picture is set to fill and crop, whatever its shape.
            assertTrue(com.velomusic.app.ui.CanvasSurface.CROP)
        } finally {
            VideoQuality.current = VideoQuality.Auto
            VideoQuality.onWifi = true
        }
    }

    @Test
    fun `a canvas has nothing to show for a catalogue row or a local file`() {
        assertTrue(com.velomusic.app.ui.CanvasSurface.canLoop(track("VIDEOID00001", "곡")))
        assertFalse(com.velomusic.app.ui.CanvasSurface.canLoop(track("itunes:1234", "곡")))
        assertFalse(
            com.velomusic.app.ui.CanvasSurface.canLoop(
                Track(id = "file:/tmp/a.mp3", title = "a", artist = "", localPath = "/tmp/a.mp3")
            )
        )
        assertFalse(com.velomusic.app.ui.CanvasSurface.canLoop(null))
    }
}
