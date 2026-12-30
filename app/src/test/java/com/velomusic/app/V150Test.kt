package com.velomusic.app

import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.ListenSource
import com.velomusic.app.data.Listening
import com.velomusic.app.data.Monthly
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.Taste
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.Track
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.LyricsAlign
import com.velomusic.app.net.LyricsSources
import com.velomusic.app.player.PlaybackRestore
import com.velomusic.app.player.QueuePolicy
import com.velomusic.app.ui.NavSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * What 1.5.0 adds that can be checked without a phone: the deeper statistics and the
 * monthly digest, the taste profile and its ranking, the merge behind the LK sync, the
 * queue's refill and move rules, the state rebuilt after a restart, and the lyric fixes
 * (a caption can never rewrite a database line, and a lyric's own text survives the word
 * timing borrowed from the video).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V150Test {

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int = 0): Long =
        Calendar.getInstance().apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
        }.timeInMillis

    private fun event(
        id: String,
        trackId: String,
        title: String,
        artist: String,
        startedAt: Long,
        ms: Long,
        source: ListenSource = ListenSource.Home,
        completed: Boolean = false,
        skipped: Boolean = false,
        durationMs: Long = 180_000L,
        album: String? = null
    ) = PlayEvent(
        id = id,
        trackId = trackId,
        title = title,
        artist = artist,
        thumbnail = null,
        startedAt = startedAt,
        listenedMs = ms,
        album = album,
        durationMs = durationMs,
        source = source.key,
        completed = completed,
        skipped = skipped
    )

    // ---- statistics -----------------------------------------------------

    @Test
    fun statisticsCountCompletionsSkipsDaysAndSources() {
        val now = at(2026, 12, 5, 22)
        val events = listOf(
            event("1", "v1", "밤편지", "아이유", at(2026, 12, 4, 9), 180_000, ListenSource.Search, completed = true),
            event("2", "v2", "Ditto", "NewJeans", at(2026, 12, 5, 10), 90_000, ListenSource.Top100, skipped = true),
            event("3", "v1", "밤편지", "아이유", at(2026, 12, 5, 21), 180_000, ListenSource.Playlist, completed = true)
        )
        val stats = Listening.aggregate(events, now)
        assertEquals(450_000L, stats.totalMs)
        assertEquals(3, stats.plays)
        assertEquals(2, stats.completedCount)
        assertEquals(1, stats.skippedCount)
        assertEquals(2, stats.distinctDays)
        // Two songs of the three played; both were heard in the evening or morning.
        assertEquals(0, stats.timeOfDayTopBucket())
        assertEquals("아이유", stats.topTracks.first().artist)
        assertEquals("v1", stats.topTracks.first().trackId)
        // The last 30 days are listed, empty days included.
        assertEquals(30, stats.byDay.size)
        assertEquals(2, stats.byDay.last().plays)
        assertTrue(stats.sources.any { it.source == ListenSource.Search })
        // A run of two consecutive days, ending yesterday.
        assertEquals(2, stats.currentStreak)
        assertEquals(2, stats.longestStreak)
    }

    /** The bucket of the most-heard quarter of the day. */
    private fun com.velomusic.app.data.ListeningStats.timeOfDayTopBucket(): Int =
        byTimeOfDay.indices.maxByOrNull { byTimeOfDay[it] } ?: -1

    @Test
    fun emptyStatisticsStillListThirtyDays() {
        val stats = Listening.aggregate(emptyList(), at(2026, 12, 5, 12))
        assertTrue(stats.isEmpty)
        assertEquals(30, stats.byDay.size)
        assertEquals(0, stats.currentStreak)
    }

    @Test
    fun streamsCountOnlyConsecutiveDays() {
        val days = setOf(10L, 11L, 12L, 15L, 16L)
        assertEquals(2 to 3, Listening.streaks(days, today = 16L))
        assertEquals(0 to 3, Listening.streaks(days, today = 20L))
    }

    // ---- monthly digest -------------------------------------------------

    @Test
    fun monthlyDigestPicksFirstLastLikesAndNewPlaylists() {
        val now = at(2026, 12, 5, 20)
        val monthStart = Monthly.monthStart(now)
        val state = LibraryState(
            favorites = listOf(Track("v9", "새 좋아요", "가수")),
            likedTimes = mapOf("v9" to monthStart + 60_000L),
            playlists = listOf(
                Playlist("pl1", "이번 달", emptyList(), createdAt = monthStart + 1000L),
                Playlist("pl2", "지난 달", emptyList(), createdAt = monthStart - 5_000_000L)
            ),
            playEvents = listOf(
                event("1", "v1", "지난 곡", "A", monthStart - 86_400_000L, 100_000),
                event("2", "v2", "첫 곡", "B", monthStart + 10_000L, 100_000, completed = true),
                event("3", "v3", "마지막 곡", "C", monthStart + 20_000L, 120_000)
            )
        )
        val digest = Monthly.of(state, now)
        assertEquals("2026-12", digest.key)
        assertEquals("12월", digest.label)
        assertEquals("첫 곡", digest.firstListen?.title)
        assertEquals("마지막 곡", digest.lastListen?.title)
        assertEquals("지난 곡", digest.firstEverListen?.title)
        assertEquals(2, digest.distinctTracks)
        assertEquals(1, digest.liked.size)
        assertEquals(1, digest.newPlaylists.size)
        assertEquals("pl1", digest.newPlaylists.first().id)
        assertEquals(1, digest.allLiked)
        assertEquals(3, digest.allTracks)
        assertEquals(2, digest.allPlaylists)
    }

    // ---- taste ----------------------------------------------------------

    @Test
    fun tastePrefersTheArtistThatIsFinishedAndNotSkipped() {
        val now = at(2026, 12, 5, 20)
        val events = listOf(
            event("1", "v1", "밤편지", "아이유", now - 3_600_000L, 240_000, completed = true),
            event("2", "v2", "좋은 날", "아이유", now - 3_000_000L, 180_000),
            event("3", "v3", "시끄러운 곡", "다른 가수", now - 2_000_000L, 30_000, skipped = true)
        )
        val profile = Taste.compute(events, now)
        assertTrue(profile.artistAffinity("아이유") > profile.artistAffinity("다른 가수"))
        val iu = Track("v1", "밤편지", "아이유")
        val other = Track("v9", "처음 듣는 곡", "다른 가수")
        assertTrue(profile.trackScore(iu) > profile.trackScore(other))

        val ranked = Taste.orderTracks(profile, listOf(other, iu))
        assertEquals("v1", ranked.first().id)
    }

    @Test
    fun tasteRoundTripsThroughJson() {
        val profile = TasteProfile(
            updatedAt = 5L,
            artists = mapOf("아이유" to 12.5),
            tracks = mapOf("v1" to 9.0),
            albums = mapOf("palette" to 3.0),
            hours = List(24) { it.toDouble() },
            weekdays = List(7) { 1.0 },
            completed = 3,
            skipped = 1,
            sources = mapOf("home" to 4),
            totalMs = 999,
            plays = 4
        )
        val back = TasteProfile.fromJson(profile.toJson())
        assertEquals(profile.artists, back.artists)
        assertEquals(profile.tracks, back.tracks)
        assertEquals(12.5, back.artistAffinity("아이유"), 0.001)
        assertEquals(4, back.plays)
        assertEquals(3, back.completed)
    }

    // ---- sync merge -----------------------------------------------------

    @Test
    fun syncUnionsLikesAndKeepsTheLongerListen() {
        val local = LibraryState(
            favorites = listOf(Track("v1", "내 곡", "나")),
            hiddenLikes = setOf("v9"),
            playlists = listOf(Playlist("pl1", "내 목록", listOf(Track("v1", "내 곡", "나")), createdAt = 10L, updatedAt = 10L)),
            playEvents = listOf(event("e1", "v1", "내 곡", "나", 1000L, 50_000, completed = false)),
            likedTimes = mapOf("v1" to 5_000L)
        )
        val remote = JSONObject(
            """
            {
              "favorites": [{"id":"v2","title":"원격 곡","artist":"너"},{"id":"v9","title":"가림","artist":"너"}],
              "hiddenLikes": ["v3"],
              "likedTimes": {"v1": 4000, "v2": 8000},
              "playlists": [{"id":"pl1","name":"원격 이름","createdAt":5,"updatedAt":99,
                             "tracks":[{"id":"v1","title":"내 곡","artist":"나"},{"id":"v2","title":"원격 곡","artist":"너"}]}],
              "events": [{"id":"e1","trackId":"v1","title":"내 곡","artist":"나","at":1000,"ms":90000,"done":true}]
            }
            """.trimIndent()
        )
        val merged = SyncMerge.merge(local, remote)
        // The remote like is added, the one that was hidden stays hidden.
        assertEquals(listOf("v1", "v2"), merged.favorites.map { it.id })
        assertEquals(setOf("v9", "v3"), merged.hiddenLikes)
        // One listen is one event: the longer time and the completion both survive.
        assertEquals(1, merged.playEvents.size)
        assertEquals(90_000L, merged.playEvents.first().listenedMs)
        assertTrue(merged.playEvents.first().completed)
        // One playlist, the newer name, both rows.
        assertEquals(1, merged.playlists.size)
        assertEquals("원격 이름", merged.playlists.first().name)
        assertEquals(2, merged.playlists.first().tracks.size)
        // The earlier like time wins.
        assertEquals(4000L, merged.likedTimes["v1"])
        assertEquals(8000L, merged.likedTimes["v2"])
    }

    // ---- queue policy ---------------------------------------------------

    @Test
    fun everyQueueIsToppedUpThreeSongsBeforeItsEnd() {
        // A radio, a playlist, a chart and a lone song are topped up the same way now:
        // what plays next has to exist before the last row is reached.
        assertTrue(QueuePolicy.shouldRefill(index = 7, size = 10))
        assertFalse(QueuePolicy.shouldRefill(index = 2, size = 10))
        assertFalse(QueuePolicy.shouldRefill(index = 5, size = 10))
        assertTrue(QueuePolicy.shouldRefill(index = 9, size = 10))
        assertTrue("a single song has nothing behind it", QueuePolicy.shouldRefill(index = 0, size = 1))
        assertFalse(QueuePolicy.shouldRefill(index = 0, size = 0))
    }

    @Test
    fun aRecommendationIsNotTheSeedTheQueueOrARecentSong() {
        val queue = setOf("v1", "v2")
        val recent = setOf("v3")
        assertTrue(QueuePolicy.accepts("v4", queue, recent, "v1"))
        assertFalse(QueuePolicy.accepts("v1", queue, recent, "v1"))
        assertFalse(QueuePolicy.accepts("v2", queue, recent, "v2"))
        assertFalse(QueuePolicy.accepts("v3", queue, recent, "v1"))
        assertFalse(QueuePolicy.accepts(null, queue, recent, "v1"))
    }

    @Test
    fun movingARowKeepsEveryOtherRowInOrder() {
        val a = Track("v1", "A", "x")
        val b = Track("v2", "B", "x")
        val c = Track("v3", "C", "x")
        val moved = QueuePolicy.moved(listOf(a, b, c), 0, 2)
        assertEquals(listOf("v2", "v3", "v1"), moved.map { it.id })
        assertEquals(listOf("v1", "v2", "v3"), QueuePolicy.moved(listOf(a, b, c), 5, 1).map { it.id })
    }

    // ---- state restored after a restart ---------------------------------

    @Test
    fun theQueueIsRebuiltFromThePlayersOwnMetadata() {
        val extras = Bundle().apply {
            putString(PlaybackRestore.EX_ARTIST, "아이유")
            putString(PlaybackRestore.EX_ALBUM, "Palette")
            putString(PlaybackRestore.EX_THUMB, "https://x/cover.jpg")
            putLong(PlaybackRestore.EX_DURATION_SEC, 212L)
        }
        val item = MediaItem.Builder()
            .setMediaId("abcdefghijk")
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("밤편지")
                    .setExtras(extras)
                    .build()
            )
            .build()
        val track = PlaybackRestore.trackOf(item)
        assertNotNull(track)
        assertEquals("밤편지", track!!.title)
        assertEquals("아이유", track.artist)
        assertEquals("Palette", track.album)
        assertEquals(212L, track.durationSec)
        assertEquals("https://x/cover.jpg", track.thumbnail)

        val queue = listOf(Track("aaaa", "A", "x"), Track("abcdefghijk", "B", "y"))
        assertEquals(1, PlaybackRestore.indexOf(queue, "abcdefghijk"))
        assertEquals(-1, PlaybackRestore.indexOf(queue, "zzz"))
    }

    // ---- lyrics ---------------------------------------------------------

    @Test
    fun borrowedTimingNeverReplacesTheDatabaseText() {
        val file = LyricLine(
            startMs = 6_000,
            endMs = 11_000,
            text = "Past lives couldn't ever hold me down"
        )
        val asr = LyricLine(
            startMs = 6_000,
            endMs = 11_000,
            text = "best lives good never hold me toess love",
            words = listOf(
                LyricWord("best ", 6_000, 6_400),
                LyricWord("lives ", 6_400, 6_900),
                LyricWord("good ", 6_900, 7_300),
                LyricWord("never ", 7_300, 7_900)
            )
        )
        val result = LyricsAlign.attachWords(listOf(file), listOf(asr), offsetMs = 0L)
        assertEquals(
            "the database line keeps its own words",
            "Past lives couldn't ever hold me down",
            result.first().text
        )
        val shown = result.first().words.joinToString("") { it.text }.trim()
        assertEquals("Past lives couldn't ever hold me down", shown)
        assertTrue(result.first().words.size >= 4)
    }

    @Test
    fun spreadKeepsEveryWordOfTheLine() {
        val words = LyricsAlign.spread("I've got the strangest feelin'", 1000L, 2600L)
        assertTrue(words.size >= 5)
        assertEquals("I've got the strangest feelin'", words.joinToString("") { it.text }.trim())
        assertTrue(words.last().endMs > words.first().startMs)
    }

    @Test
    fun kugouSearchAndCandidateParsing() {
        val search = """
            {"status":1,"data":{"info":[
              {"hash":"eb47dae50caaa0a5b60bd51a7c8c29df","songname":"팔레트","singername":"아이유","duration":217}
            ]}}
        """.trimIndent()
        val hits = LyricsSources.parseSearch(search)
        assertEquals(1, hits.size)
        assertEquals(217_000L, hits.first().durationMs)

        val candidates = """
            {"status":200,"candidates":[
              {"id":"1","accesskey":"K1","song":"다른 노래","singer":"누구","duration":200000,"krctype":1},
              {"id":"2","accesskey":"K2","song":"팔레트","singer":"아이유","duration":217443,"krctype":1}
            ]}
        """.trimIndent()
        val hit = LyricsSources.pickCandidate(candidates, "팔레트", 217L)
        assertNotNull(hit)
        assertEquals("2", hit!!.id)
        assertTrue(hit.official)
    }

    @Test
    fun lyricsOvhParsesThePlainBody() {
        val body = """{"lyrics":"Look at the stars\nLook how they shine for you"}"""
        assertEquals("Look at the stars\nLook how they shine for you", LyricsSources.parse(body))
        assertNull(LyricsSources.parse("{}"))
    }

    @Test
    fun theLikeRequestUsesTheWebPlayerShape() {
        assertEquals("like/like", InnerTube.likePath(true))
        assertEquals("like/removelike", InnerTube.likePath(false))
        val payload = InnerTube.likePayload("abcdefghijk")
        assertEquals("abcdefghijk", payload.getJSONObject("target").getString("videoId"))
        assertTrue(payload.has("context"))
    }

    @Test
    fun kugouDownloadDecodesBase64Lrc() {
        val lrc = "[00:04.00]첫 줄\n[00:09.00]둘째 줄"
        val encoded = java.util.Base64.getEncoder().encodeToString(lrc.toByteArray())
        val body = """{"status":200,"content":"$encoded"}"""
        assertEquals(lrc, LyricsSources.decodeDownload(body))
    }

    // ---- shell ----------------------------------------------------------

    @Test
    fun theNavBarHasFiveLabelledDestinations() {
        // v2.15.18: the Velo Store 6 floating bar carries a short Korean label under each glyph.
        assertEquals(5, NavSpec.TAB_COUNT)
        assertTrue(NavSpec.SHOW_LABELS)
        assertEquals(56f, NavSpec.SEARCH_SIZE_DP, 0.01f)
    }

    @Test
    fun oldHistoryFilesStillReadBack() {
        // A row written by 1.4.x has no album, duration, source or outcome.
        val old = JSONObject(
            """{"id":"e1","trackId":"v1","title":"곡","artist":"가수","at":1000,"ms":5000}"""
        )
        val event = PlayEvent.fromJson(old)
        assertEquals("e1", event.id)
        assertEquals(5_000L, event.listenedMs)
        assertEquals(ListenSource.Other.key, event.source)
        assertFalse(event.completed)
        assertFalse(event.skipped)
    }
}
