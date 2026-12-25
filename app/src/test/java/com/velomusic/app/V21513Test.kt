package com.velomusic.app

import com.velomusic.app.data.ExposureState
import com.velomusic.app.data.Impressions
import com.velomusic.app.data.ListenFlow
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Satisfaction
import com.velomusic.app.data.Taste
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.QueuePolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.13: 흥미 하락 감지·만족도 15일 개편 — 15일 반감기, 연속 조기 스킵 가속과 7일/30일
 * 쿨다운, 좋아요·저장의 '요즘 관심' 감쇠와 즉시 회복, 완청률 추세(질림) 감지, 아티스트 피로도,
 * 홈 추천 노출 5회+ 미클릭 감점(온디바이스·LRU), 검색·직접 재생 무영향, 그리고 대기열 리스트가
 * 줄어드는 순간의 IndexOutOfBounds 크래시(`Index 27 out of bounds for length 27`) 회귀 방지.
 */
class V21513Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")
    private val day = 86_400_000L
    private val hour = 3_600_000L
    private val now = 1_800_000_000_000L

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun trk(id: String, title: String, artist: String) =
        Track(id = id, title = title, artist = artist, kind = TrackKind.MUSIC)

    private fun ev(
        id: String,
        track: Track,
        at: Long,
        listenedMs: Long,
        completed: Boolean = false,
        skipped: Boolean = false
    ) = PlayEvent(
        id = id, trackId = track.id, title = track.title, artist = track.artist, thumbnail = null,
        startedAt = at, listenedMs = listenedMs, durationMs = 210_000L,
        completed = completed, skipped = skipped
    )

    private fun ago(days: Int = 0, hours: Int = 0): Long =
        now - days * day - hours * hour

    @Test
    fun versionIs21513() {
        assertEquals("2.15.14", BuildConfig.VERSION_NAME)
        assertEquals(69, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 69"))
        assertTrue(gradle.contains("versionName = \"2.15.14\""))
        assertTrue(
            File(app, "release-notes-2.15.13.md").isFile ||
                File("release-notes-2.15.13.md").isFile ||
                File("../release-notes-2.15.13.md").isFile ||
                File("../../release-notes-2.15.13.md").isFile
        )
    }

    // ---- 1. 15-day half-life -------------------------------------------------------------

    @Test
    fun halfLifeIsFifteenDays() {
        assertEquals(15.0, Satisfaction.HALF_LIFE_DAYS, 0.0)
        assertEquals(1.0, Satisfaction.decay(0.0), 1e-9)
        assertEquals(0.5, Satisfaction.decay(15.0), 1e-9)
        assertEquals(0.25, Satisfaction.decay(30.0), 1e-9)
        assertEquals(0.70710678, Satisfaction.decay(7.5), 1e-6)
        assertEquals(0.125, Satisfaction.decay(45.0), 1e-9)
        assertTrue(Satisfaction.decay(30.0) < Satisfaction.decay(10.0))

        val song = trk("halfway0001", "Half Life", "Artist H")
        val first = Satisfaction.compute(
            listOf(ev("h1", song, ago(days = 15), 40_000)),
            now = now
        )
        assertEquals(0.5 * 0.5, first.song(song), 1e-6)
        val old = Satisfaction.compute(
            listOf(ev("h2", song, ago(days = 30), 40_000)),
            now = now
        )
        assertEquals(0.5 * 0.25, old.song(song), 1e-6)
        assertTrue("last month's listen sinks faster now", old.song(song) < first.song(song))
    }

    // ---- 2. consecutive early skips: acceleration + 7 / 30 day cooldown ------------------

    @Test
    fun consecutiveSkipsAccelerateAndCoolDown() {
        val song = trk("skipstreak1", "Skip Streak", "Artist S")
        val other = trk("other000001", "Other Song", "Artist O")
        assertEquals(1.0, Satisfaction.skipAcceleration(1), 0.0)
        assertEquals(Satisfaction.STREAK_ACCEL_2, Satisfaction.skipAcceleration(2), 0.0)
        assertEquals(Satisfaction.STREAK_ACCEL_3, Satisfaction.skipAcceleration(3), 0.0)
        assertEquals(Satisfaction.STREAK_ACCEL_3, Satisfaction.skipAcceleration(9), 0.0)
        assertEquals(7, Satisfaction.STREAK2_COOLDOWN_DAYS)
        assertEquals(30, Satisfaction.STREAK3_COOLDOWN_DAYS)

        // One early skip: a light minus, no cooldown.
        val one = Satisfaction.compute(
            listOf(ev("s1", song, ago(hours = 1), 8_000, skipped = true)),
            now = now
        )
        assertFalse(one.cooling(song))
        assertEquals(0L, one.cooldownUntil(song))
        assertEquals(-1.0 * Satisfaction.decay(1.0 / 24.0), one.song(song), 1e-6)
        assertEquals(listOf(other.id, song.id), one.usable(listOf(other, song)).map { it.id })

        // Two in a row: the second costs 1.75x and the song rests for seven days.
        val two = Satisfaction.compute(
            listOf(
                ev("s1", song, ago(hours = 2), 8_000, skipped = true),
                ev("s2", song, ago(hours = 1), 8_000, skipped = true)
            ),
            now = now
        )
        assertTrue(two.cooling(song))
        assertEquals(Satisfaction.REASON_SKIP_STREAK, two.cooldownReason(song))
        assertEquals(ago(hours = 1) + 7 * day, two.cooldownUntil(song))
        val twoValue = -1.0 * Satisfaction.decay(2.0 / 24.0) +
            -(Satisfaction.STREAK_ACCEL_2) * Satisfaction.decay(1.0 / 24.0)
        assertEquals(twoValue, two.song(song), 1e-6)
        assertTrue(two.song(song) < -2.6)
        assertEquals("홈 선반에서 빠진다", listOf(other.id), two.usable(listOf(song, other)).map { it.id })
        assertEquals(other.id, two.rank(listOf(song, other)).first().id)
        assertEquals(other.id, Taste.orderTracks(null, listOf(song, other), null, two).first().id)
        assertEquals(other.id, ListenFlow.rank(null, listOf(song, other), null, null, two).first().id)
        assertEquals(song.id, two.rank(listOf(song, other)).last().id)

        // Three in a row: 2.5x and thirty days.
        val three = Satisfaction.compute(
            listOf(
                ev("s1", song, ago(hours = 3), 8_000, skipped = true),
                ev("s2", song, ago(hours = 2), 8_000, skipped = true),
                ev("s3", song, ago(hours = 1), 8_000, skipped = true)
            ),
            now = now
        )
        assertTrue(three.cooling(song))
        assertEquals(ago(hours = 1) + 30 * day, three.cooldownUntil(song))
        val threeValue = -1.0 * Satisfaction.decay(3.0 / 24.0) +
            -(Satisfaction.STREAK_ACCEL_2) * Satisfaction.decay(2.0 / 24.0) +
            -(Satisfaction.STREAK_ACCEL_3) * Satisfaction.decay(1.0 / 24.0)
        assertEquals(threeValue, three.song(song), 1e-6)
        assertTrue(three.song(song) < two.song(song))

        // A week-old pair has already served its seven days.
        val expired = Satisfaction.compute(
            listOf(
                ev("s1", song, ago(days = 10), 8_000, skipped = true),
                ev("s2", song, ago(days = 8), 8_000, skipped = true)
            ),
            now = now
        )
        assertFalse(expired.cooling(song))
        assertEquals(0L, expired.cooldownUntil(song))
        assertEquals(listOf(other.id, song.id), expired.usable(listOf(other, song)).map { it.id })
    }

    // ---- 3. likes and saves follow "요즘 관심" -------------------------------------------

    @Test
    fun likedAndSavedFollowRecentInterestAndRecoverAtOnce() {
        val likedFresh = trk("likedfresh1", "Fresh Like", "Artist L")
        val likedStale = trk("likedstale1", "Stale Like", "Artist L")
        val savedStale = trk("savedstale1", "Stale Saved", "Artist S")
        val likedSkipped = trk("likedskip01", "Skipped Like", "Artist K")

        val stalePlay = ev("l1", likedStale, ago(days = 20), 210_000, completed = true)
        val savedPlay = ev("v1", savedStale, ago(days = 25), 100_000, completed = true)
        val skipPattern = listOf(
            ev("k1", likedSkipped, ago(days = 5), 9_000, skipped = true),
            ev("k2", likedSkipped, ago(days = 4), 8_000, skipped = true),
            ev("k3", likedSkipped, ago(days = 3), 200_000, completed = true),
            ev("k4", likedSkipped, ago(days = 1), 7_000, skipped = true)
        )

        assertEquals(1.0, Satisfaction.saveFactor(emptyList(), now), 1e-9)
        assertEquals(Satisfaction.STALE_SAVE_FACTOR, Satisfaction.saveFactor(listOf(stalePlay), now), 1e-9)
        assertEquals(Satisfaction.SKIPPED_SAVE_FACTOR, Satisfaction.saveFactor(skipPattern, now), 1e-9)
        assertEquals(0.25, Satisfaction.STALE_SAVE_FACTOR, 0.0)
        assertEquals(0.25, Satisfaction.SKIPPED_SAVE_FACTOR, 0.0)
        assertEquals(15, Satisfaction.STALE_DAYS)

        val favorites = listOf(likedFresh, likedStale, likedSkipped)
        val saved = listOf(savedStale)
        val p = Satisfaction.compute(skipPattern + listOf(stalePlay, savedPlay), favorites, saved, now)

        // A heart pressed just now keeps its whole bonus.
        assertEquals(Satisfaction.LIKE, p.song(likedFresh), 1e-6)
        // Twenty days without a listen: only a quarter of the like, plus the faded listen.
        val staleListen = (Satisfaction.COMPLETED + Satisfaction.LISTEN_30S) * Satisfaction.decay(20.0)
        assertEquals(Satisfaction.LIKE * Satisfaction.STALE_SAVE_FACTOR + staleListen, p.song(likedStale), 1e-6)
        assertTrue(p.song(likedStale) < Satisfaction.LIKE * 0.5)
        // A playlist save with no listen for 25 days is quartered the same way.
        val savedListen = (Satisfaction.COMPLETED + Satisfaction.LISTEN_30S) * Satisfaction.decay(25.0)
        assertEquals(Satisfaction.PLAYLIST_SAVE * Satisfaction.STALE_SAVE_FACTOR + savedListen, p.song(savedStale), 1e-6)
        // Recent plays mostly early skips (3 of the last 4): the like is quartered too, yet the
        // heart itself is still there and the song is not ejected (the last play is not a run).
        val skipListens = -1.0 * Satisfaction.decay(5.0) -
            Satisfaction.STREAK_ACCEL_2 * Satisfaction.decay(4.0) +
            (Satisfaction.COMPLETED + Satisfaction.LISTEN_30S) * Satisfaction.decay(3.0) -
            1.0 * Satisfaction.decay(1.0)
        assertEquals(Satisfaction.LIKE * Satisfaction.SKIPPED_SAVE_FACTOR + skipListens, p.song(likedSkipped), 1e-6)
        assertFalse(p.cooling(likedSkipped))
        // The stored likes and playlists are untouched by the score.
        assertEquals(favorites, listOf(likedFresh, likedStale, likedSkipped))
        assertEquals(saved, listOf(savedStale))

        // One 30-second listen as the newest play restores the whole bonus at once.
        val heard = ev("l2", likedStale, ago(hours = 1), 45_000)
        val afterListen = listOf(stalePlay, heard)
        assertEquals(1.0, Satisfaction.saveFactor(afterListen, now), 1e-9)
        val restored = Satisfaction.compute(afterListen, favorites = listOf(likedStale), now = now)
        assertTrue(restored.song(likedStale) >= Satisfaction.LIKE)
        // Finishing the song restores it too.
        val finished = ev("l3", likedStale, ago(hours = 1), 210_000, completed = true)
        assertEquals(1.0, Satisfaction.saveFactor(listOf(stalePlay, finished), now), 1e-9)

        // A fresh listen on the skipped-like song also restores the like bonus at once.
        val heardSkipped = ev("k5", likedSkipped, ago(hours = 1), 60_000)
        assertEquals(1.0, Satisfaction.saveFactor(skipPattern + heardSkipped, now), 1e-9)
        val attenuated = Satisfaction.compute(skipPattern, favorites = listOf(likedSkipped), now = now)
        val restoredSkipped = Satisfaction.compute(
            skipPattern + heardSkipped, favorites = listOf(likedSkipped), now = now
        )
        val heardValue = Satisfaction.LISTEN_30S * Satisfaction.decay(1.0 / 24.0)
        assertEquals(Satisfaction.LIKE + skipListens + heardValue, restoredSkipped.song(likedSkipped), 1e-6)
        assertTrue(restoredSkipped.song(likedSkipped) > attenuated.song(likedSkipped) + 1.0)
    }

    // ---- 4. completion trend drop → tired -------------------------------------------------

    @Test
    fun completionTrendDropMarksSongTired() {
        val song = trk("tiredsong01", "Tired Song", "Artist T")
        val past = listOf(
            ev("t1", song, ago(days = 20), 210_000, completed = true),
            ev("t2", song, ago(days = 18), 210_000, completed = true),
            ev("t3", song, ago(days = 16), 210_000, completed = true)
        )
        val recent = listOf(
            ev("t4", song, ago(days = 6), 8_000, skipped = true),
            ev("t5", song, ago(days = 4), 40_000),
            ev("t6", song, ago(days = 2), 7_000, skipped = true),
            ev("t7", song, ago(days = 1), 6_000, skipped = true)
        )
        assertEquals(10, Satisfaction.TIRED_COOLDOWN_DAYS)
        assertEquals(0.7, Satisfaction.TIRED_PAST_COMPLETION_RATE, 0.0)

        val p = Satisfaction.compute(past + recent, now = now)
        assertTrue(p.cooling(song))
        assertEquals(Satisfaction.REASON_TIRED, p.cooldownReason(song))
        // Tired (10 days from the last play) outlasts the two-skip streak cooldown (7 days).
        assertEquals(ago(days = 1) + Satisfaction.TIRED_COOLDOWN_DAYS * day, p.cooldownUntil(song))
        assertEquals(Satisfaction.tiredUntil(past + recent, now), p.cooldownUntil(song))

        // Average recent listen of 30 seconds or more is not a drop.
        val longRecent = listOf(
            ev("t4", song, ago(days = 6), 8_000, skipped = true),
            ev("t5", song, ago(days = 4), 100_000),
            ev("t6", song, ago(days = 2), 7_000, skipped = true),
            ev("t7", song, ago(days = 1), 6_000, skipped = true)
        )
        assertEquals(0L, Satisfaction.tiredUntil(past + longRecent, now))
        val notTired = Satisfaction.compute(past + longRecent, now = now)
        assertEquals(Satisfaction.REASON_SKIP_STREAK, notTired.cooldownReason(song))

        // Never really loved before: the drop is not "tired".
        val weakPast = listOf(ev("w1", song, ago(days = 20), 10_000))
        assertEquals(0L, Satisfaction.tiredUntil(weakPast + recent, now))

        // Two past plays heard past thirty seconds count as loved as well.
        val heardPast = listOf(
            ev("p1", song, ago(days = 20), 60_000),
            ev("p2", song, ago(days = 18), 65_000)
        )
        assertTrue(Satisfaction.tiredUntil(heardPast + recent, now) > now)

        // A good listen as the newest play ends the tired rest at once.
        val recovered = past + recent + ev("t8", song, ago(hours = 1), 200_000, completed = true)
        val p2 = Satisfaction.compute(recovered, now = now)
        assertFalse(p2.cooling(song))
        assertEquals(0L, p2.cooldownUntil(song))
    }

    // ---- 5. artist fatigue ----------------------------------------------------------------

    @Test
    fun artistFatigueLowersArtistScore() {
        val artist = "Fatigue Star"
        val a1 = trk("fatigue0001", "F One", artist)
        val a2 = trk("fatigue0002", "F Two", artist)
        val a3 = trk("fatigue0003", "F Three", artist)
        val unheard = trk("fatigue0004", "F Four", artist)
        val plays = listOf(
            ev("f1", a1, ago(days = 5), 210_000, completed = true),
            ev("f2", a2, ago(days = 3), 9_000, skipped = true),
            ev("f3", a3, ago(days = 1), 8_000, skipped = true)
        )
        assertEquals(2, Satisfaction.ARTIST_FATIGUE_STREAK)
        assertEquals(3, Satisfaction.ARTIST_FATIGUE_DAYS)
        assertEquals(7, Satisfaction.ARTIST_FATIGUE_DAYS_HARD)
        assertTrue(Satisfaction.ARTIST_FATIGUE_PENALTY > 0.0)

        val p = Satisfaction.compute(plays, now = now)
        assertTrue(p.artistFatigued(artist))
        assertTrue(p.artistFatigued("fatigue star"))
        assertFalse(p.artistFatigued("Someone Else"))
        assertEquals(
            ago(days = 1) + Satisfaction.ARTIST_FATIGUE_DAYS * day,
            p.artistFatigueUntil[TasteProfile.normalize(artist)]
        )
        val raw = p.song(unheard) + Satisfaction.ARTIST_SHARE * p.artist(artist)
        assertEquals(
            (raw - Satisfaction.ARTIST_FATIGUE_PENALTY).coerceIn(Satisfaction.MIN_SCORE, Satisfaction.MAX_SCORE),
            p.score(unheard),
            1e-6
        )
        assertTrue(p.score(unheard) < raw)

        // Three in a row lowers the artist for a week.
        val three = Satisfaction.compute(
            plays + ev("f4", a3, ago(hours = 1), 7_000, skipped = true),
            now = now
        )
        assertEquals(
            ago(hours = 1) + Satisfaction.ARTIST_FATIGUE_DAYS_HARD * day,
            three.artistFatigueUntil[TasteProfile.normalize(artist)]
        )

        // Hearing one of the artist's songs through clears the fatigue.
        val recovered = Satisfaction.compute(
            plays + ev("f5", a3, ago(hours = 1), 200_000, completed = true),
            now = now
        )
        assertFalse(recovered.artistFatigued(artist))
    }

    // ---- 6. exposure without a click ------------------------------------------------------

    @Test
    fun fiveShowsWithoutClickDemoteTheSong() {
        val track = trk("exposed0001", "Exposed Song", "Artist E")
        val baseline = trk("baseline001", "Baseline Song", "Artist B")
        assertEquals(5, Impressions.IGNORE_AFTER)
        assertEquals(0.0, Impressions.penalty(4), 1e-9)

        var state = ExposureState()
        repeat(4) { i ->
            state = Impressions.recordShown(state, listOf(track, baseline), now + i * 20 * 60_000L)
        }
        assertEquals(4, state.shown(track))
        assertFalse(state.ignored(track))
        assertTrue(state.ignoredCounts().isEmpty())
        // The same shelf drawn again inside the debounce window is not a second exposure.
        assertEquals(state, Impressions.recordShown(state, listOf(track), now + 3 * 20 * 60_000L + 60_000L))

        val fifth = now + 4 * 20 * 60_000L
        state = Impressions.recordShown(state, listOf(track, baseline), fifth)
        assertEquals(5, state.shown(track))
        assertTrue(state.ignored(track))
        assertEquals(mapOf(track.id to 5, baseline.id to 5), state.ignoredCounts())
        assertEquals(Impressions.PENALTY_BASE, Impressions.penalty(5), 1e-9)

        // Only the ignored song is demoted; the other keeps its score.
        val p = Satisfaction.compute(emptyList(), impressions = mapOf(track.id to 5), now = fifth)
        assertTrue(p.ignored(track))
        assertEquals((-Impressions.PENALTY_BASE), p.score(track), 1e-6)
        assertEquals(0.0, p.score(baseline), 1e-6)
        assertEquals(baseline.id, Taste.orderTracks(null, listOf(track, baseline), null, p).first().id)

        // Four shows change nothing.
        val p4 = Satisfaction.compute(emptyList(), impressions = mapOf(track.id to 4), now = fifth)
        assertFalse(p4.ignored(track))
        assertEquals(0.0, p4.score(track), 1e-6)

        // Chosen at last: the record is cleared and the song comes back.
        val clicked = Impressions.recordClick(state, track)
        assertEquals(0, clicked.shown(track))
        assertNull(clicked.record(track))
        assertFalse(clicked.ignored(track))
        assertFalse(clicked.ignoredCounts().containsKey(track.id))

        // More shows sink it a little further, up to the cap.
        var more = state
        repeat(10) { i ->
            more = Impressions.recordShown(more, listOf(track), fifth + (i + 1) * 11 * 60_000L)
        }
        assertEquals(15, more.shown(track))
        assertEquals(Impressions.PENALTY_MAX, Impressions.penalty(15), 1e-9)
    }

    @Test
    fun exposureRecordStaysBounded() {
        // LRU cap: 300 songs shown, only the 250 most recent stay.
        assertEquals(250, Impressions.MAX_SONGS)
        assertEquals(14, Impressions.STALE_DAYS)
        var state = ExposureState()
        for (i in 0 until 300) {
            val t = trk("lru%08d".format(i), "LRU $i", "Artist $i")
            state = Impressions.recordShown(state, listOf(t), now + i * 11 * 60_000L)
        }
        assertEquals(Impressions.MAX_SONGS, state.songs.size)
        assertFalse(state.songs.containsKey("lru00000000"))
        assertTrue(state.songs.containsKey("lru00000299"))

        val last = now + 299 * 11 * 60_000L
        assertEquals(Impressions.MAX_SONGS, Impressions.prune(state, last + day).songs.size)
        assertTrue(Impressions.prune(state, last + 15 * day).songs.isEmpty())
        // An old record is forgotten when a new draw is recorded weeks later.
        val fresh = trk("newtrack001", "New", "N")
        val expired = Impressions.recordShown(state, listOf(fresh), last + 15 * day)
        assertEquals(1, expired.songs.size)
        assertEquals(1, expired.shown(fresh))
    }

    // ---- 7. search, direct play and playlists are never hidden ---------------------------

    @Test
    fun searchDirectPlayAndPlaylistsAreNeverHidden() {
        val cooling = trk("cooling0001", "Cooling Song", "Artist C")
        val cooling2 = trk("cooling0002", "Cooling Two", "Artist C")
        val other = trk("other000001", "Other Song", "Artist O")
        val second = trk("second00001", "Second Song", "Artist P")
        val p = Satisfaction.compute(
            listOf(
                ev("c1", cooling, ago(hours = 3), 8_000, skipped = true),
                ev("c2", cooling, ago(hours = 2), 8_000, skipped = true),
                ev("c3", cooling, ago(hours = 1), 8_000, skipped = true),
                ev("d1", cooling2, ago(hours = 3), 8_000, skipped = true),
                ev("d2", cooling2, ago(hours = 2), 8_000, skipped = true),
                ev("d3", cooling2, ago(hours = 1), 8_000, skipped = true)
            ),
            now = now
        )
        assertTrue(p.cooling(cooling))
        assertTrue(p.cooling(cooling2))
        assertEquals(
            "home shelf leaves the cooling songs out, keeping the order",
            listOf(other.id, second.id),
            p.usable(listOf(cooling, other, cooling2, second)).map { it.id }
        )
        assertEquals("never empties a list", listOf(cooling.id), p.usable(listOf(cooling)).map { it.id })
        assertEquals("rank sinks it, never drops it", 2, p.rank(listOf(cooling, other)).size)
        assertEquals(other.id, p.rank(listOf(cooling, other)).first().id)

        // Search never consults the cooldown: results are shown and played as they are.
        for (file in listOf("data/SearchFill.kt", "data/SearchArrangement.kt", "data/SearchFlow.kt", "ui/SearchScreen.kt")) {
            val src = source(file)
            assertFalse("$file must not hide cooling songs", src.contains("cooling"))
            assertFalse("$file must not use Satisfaction", src.contains("Satisfaction"))
            assertFalse("$file must not call usable()", src.contains(".usable("))
        }
        // Home shelves (빠르게 선택 · Daylist) and the auto queue do filter it.
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("val ready = sat?.usable(mixed) ?: mixed"))
        assertTrue(vm.contains("val ready = sat?.usable(composed) ?: composed"))
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("sat.usable(it)"))
        assertTrue(pm.contains("!sat.cooling(it)"))
        assertEquals("cooling is only read by the auto-queue refill", 1, Regex("sat\\.cooling\\(").findAll(pm).count())
        val beforeRefill = pm.substringBefore("private suspend fun refillNow(")
        val afterRefill = pm.substringAfter("private val MIN_REFILL")
        assertFalse("direct play never filters", beforeRefill.contains(".usable("))
        assertFalse("direct play never filters", afterRefill.contains(".usable("))
    }

    // ---- 8. hearing the song again restores it at once -----------------------------------

    @Test
    fun relistenRestoresScoreAndCooldown() {
        val song = trk("recover0001", "Recover Song", "Artist R")
        val cooled = listOf(
            ev("r1", song, ago(hours = 3), 8_000, skipped = true),
            ev("r2", song, ago(hours = 2), 8_000, skipped = true)
        )
        val cooling = Satisfaction.compute(cooled, now = now)
        assertTrue(cooling.cooling(song))
        assertEquals(Satisfaction.COOLDOWN_SCORE, cooling.score(song), 1e-9)

        val heard = Satisfaction.compute(cooled + ev("r3", song, ago(hours = 1), 45_000), now = now)
        assertFalse(heard.cooling(song))
        assertEquals(0L, heard.cooldownUntil(song))
        assertEquals(1, heard.usable(listOf(song)).size)
        assertTrue(heard.score(song) > Satisfaction.COOLDOWN_SCORE)

        val finished = Satisfaction.compute(
            cooled + ev("r4", song, ago(hours = 1), 210_000, completed = true),
            now = now
        )
        assertFalse(finished.cooling(song))
        assertTrue(finished.song(song) > heard.song(song))

        // The thirty-day cooldown of three skips ends with one good listen as well.
        val three = listOf(
            ev("r1", song, ago(hours = 3), 8_000, skipped = true),
            ev("r2", song, ago(hours = 2), 8_000, skipped = true),
            ev("r3", song, ago(hours = 1), 8_000, skipped = true)
        )
        val p3 = Satisfaction.compute(three, now = now)
        assertTrue(p3.cooling(song))
        val p3back = Satisfaction.compute(three + ev("r4", song, ago(hours = 1), 50_000), now = now)
        assertFalse(p3back.cooling(song))
        assertEquals(0L, p3back.cooldownUntil(song))
    }

    // ---- 9. crash regression: queue rows survive a shrink / refill ----------------------

    @Test
    fun queueRowsSurviveShrinkAndRefill() {
        val queue = (1..32).map { trk("q%010d".format(it), "Song $it", "Artist $it") }
        val upcoming32 = QueuePlan.visibleUpcoming(queue, 3, 60)
        assertEquals(28, upcoming32.size)
        assertTrue(upcoming32.all { it.first in queue.indices })

        // The queue shrinks while its list is on screen (row removed, next song switched in).
        val shrunk = queue.take(28)
        val upcoming28 = QueuePlan.visibleUpcoming(shrunk, 3, 60)
        assertEquals(24, upcoming28.size)
        assertTrue(upcoming28.all { it.first in shrunk.indices })
        // A stale index from the larger list must not read the smaller list: the guarded
        // pattern the list items now use returns null instead of throwing.
        assertNull(shrunk.getOrNull(28))
        assertNotNull(shrunk.getOrNull(27))

        // Refill: the list grows again and the new last row is listed.
        val refilled = shrunk + trk("qnew0000001", "New Song", "New Artist")
        val upcomingRefilled = QueuePlan.visibleUpcoming(refilled, 3, 60)
        assertEquals(25, upcomingRefilled.size)
        assertEquals(refilled.lastIndex, upcomingRefilled.last().first)

        // Queue helpers and drag maths stay inside their lists at every boundary.
        assertEquals(0, QueuePlan.visibleUpcoming(emptyList(), 0).size)
        assertEquals(0, QueuePlan.visibleUpcoming(queue, 99).size)
        assertEquals(-1, QueuePlan.nextPlayableIndex(queue, 99))
        assertEquals(-1, QueuePlan.nextPendingIndex(emptyList(), 0))
        assertEquals(queue.size, QueuePlan.playerPositionOf(queue, 999))
        assertEquals(queue, QueuePolicy.reordered(queue, 5, 99))
        assertEquals(queue, QueuePolicy.moved(queue, -1, 3))
        assertEquals(27, QueuePolicy.targetSlot(27, 999_999f, 56f, 28))
        assertTrue(QueuePolicy.targetSlot(27, -999_999f, 56f, 28) in 0..27)
    }

    // ---- 10. the UI lists draw from immutable snapshots with bounds guards ---------------

    @Test
    fun uiListsSnapshotAndGuardTheirIndices() {
        val player = source("ui/PlayerScreen.kt")
        // QueueReorderList: one immutable snapshot for count, key and row.
        assertTrue(player.contains("val rows: List<Pair<Int, Track>> = order"))
        assertTrue(player.contains("items(rows.size, key = { rowKeys.getOrNull(it) ?: \"up-extra-\$it\" })"))
        assertTrue(player.contains("val pair = rows.getOrNull(index) ?: return@items"))
        assertFalse(player.contains("items(order.size"))
        assertFalse(player.contains("= order[index]"))
        // RecommendedPane: snapshot + guard.
        assertTrue(player.contains("val rows = items.toList()"))
        assertTrue(player.contains("val item = rows.getOrNull(index) ?: return@items"))
        assertFalse(player.contains("val item = items[index]"))
        // Lyrics (synced and plain): snapshot + guard.
        assertEquals(2, Regex("val line = lines\\.getOrNull\\(index\\) \\?: return@items").findAll(player).count())
        assertFalse(player.contains("lyrics.lines[index]"))
        // Other lists in the app use the same guard.
        for (file in listOf("ui/LibraryScreen.kt", "ui/PlaylistsScreen.kt", "ui/Selection.kt")) {
            assertTrue("$file guards its index", source(file).contains(".getOrNull(index) ?: return@"))
        }
        val shorts = source("ui/ShortsPlayerScreen.kt")
        assertTrue(shorts.contains("feed.getOrNull(page) ?: return@VerticalPager"))
        assertFalse(shorts.contains("feed[page]"))
    }

    @Test
    fun interestDropWiringIsPresent() {
        val satisfaction = source("data/Satisfaction.kt")
        assertTrue(satisfaction.contains("const val HALF_LIFE_DAYS = 15.0"))
        assertTrue(satisfaction.contains("const val STREAK2_COOLDOWN_DAYS = 7"))
        assertTrue(satisfaction.contains("const val STREAK3_COOLDOWN_DAYS = 30"))
        assertTrue(satisfaction.contains("const val TIRED_COOLDOWN_DAYS = 10"))
        assertTrue(satisfaction.contains("const val ARTIST_FATIGUE_DAYS = 3"))
        assertTrue(satisfaction.contains("ImpressionStore.ignoredCounts()"))
        assertTrue(satisfaction.contains("fun recompute("))
        val impressions = source("data/Impressions.kt")
        assertTrue(impressions.contains("const val MAX_SONGS = 250"))
        assertTrue(impressions.contains("const val SHOW_DEBOUNCE_MS"))
        assertTrue(impressions.contains("const val SAVE_DEBOUNCE_MS"))
        assertFalse("exposure tracking makes no network call", impressions.contains("http"))
        assertTrue(source("data/Taste.kt").contains("cooling(tracks[i])"))
        assertTrue(source("data/ListenFlow.kt").contains("satisfaction!!.cooling(list[i])"))
        assertTrue(source("data/LibraryStore.kt").contains("ImpressionStore.recordClick(context, track)"))
        assertTrue(source("MainViewModel.kt").contains("recordHomeImpressions(reducedFinal)"))
        assertTrue(source("MainViewModel.kt").contains("ImpressionStore.recordShown(context, shown)"))
        assertTrue(source("VeloApp.kt").contains("ImpressionStore.get(this)"))
        assertTrue(source("data/ProfileSwitch.kt").contains("ImpressionStore.useProfile(target)"))
        assertTrue(source("data/Profiles.kt").contains("fun impressionsPrefsName("))
    }
}
