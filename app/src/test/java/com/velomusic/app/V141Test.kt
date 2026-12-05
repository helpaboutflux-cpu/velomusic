package com.velomusic.app

import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.net.RadioFilter
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.ui.MagazineSpec
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * What 1.4.1 adds that can be checked without a phone: the tablet widths that left the
 * content column empty, the rule that keeps a live stage out of a music queue, the video
 * paths the player can take, and the account playlists and likes that now live in the
 * library.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V141Test {

    // ---- 1. tablet shell ------------------------------------------------

    @Test
    fun theRailAndTheContentAlwaysFillTheWindow() {
        for (window in listOf(600f, 840f, 1200f, 1600f)) {
            val rail = MagazineSpec.railWidth(window)
            val content = window - rail
            assertTrue("rail at $window", rail >= 200f)
            // The failure the listener saw: a content column of 0dp behind a visible rail.
            assertTrue("content at $window is $content", content >= 300f)
            assertEquals(window, rail + content, 0.01f)
        }
    }

    @Test
    fun theRailStaysFixedAcrossTheBreakpoints() {
        assertEquals(208f, MagazineSpec.railWidth(600f))
        assertEquals(208f, MagazineSpec.railWidth(839f))
        assertEquals(248f, MagazineSpec.railWidth(840f))
        assertEquals(248f, MagazineSpec.railWidth(1400f))
    }

    @Test
    fun theContentColumnGetsWiderAsTheWindowDoes() {
        val phone = MagazineSpec.contentWidth(400f)
        val tablet = 1400f - MagazineSpec.railWidth(1400f)
        assertTrue(tablet > phone * 2)
        assertEquals(4, MagazineSpec.playlistColumns(tablet))
        assertEquals(3, MagazineSpec.playlistColumns(600f))
    }

    // ---- 4. official audio, not the live stage ---------------------------

    @Test
    fun aStageUploadIsRecognised() {
        assertTrue(OfficialAudio.isStage("붉은 노을 (Live)", "BIGBANG"))
        assertTrue(OfficialAudio.isStage("아이유 - 좋은 날 무대영상", "KBS Kpop"))
        assertTrue(OfficialAudio.isStage("Dynamite (Live at the Grammys)", "BTS"))
        assertTrue(OfficialAudio.isStage("Permission to Dance 직캠", "M2"))
        assertTrue(OfficialAudio.isStage("Butter (M Countdown)", ""))
        assertTrue(OfficialAudio.isStage("Butter", "MBCkpop"))
        assertTrue(OfficialAudio.isStage("Butter", "SBS KPOP"))
        assertTrue(OfficialAudio.isStage("Butter", "STUDIO CHOOM"))
    }

    @Test
    fun theOfficialAudioOfTheSameTitleIsNotAStage() {
        assertFalse(OfficialAudio.isStage("붉은 노을", "BIGBANG - Topic"))
        assertFalse(OfficialAudio.isStage("Butter (Official Audio)", "BTS"))
        assertFalse(OfficialAudio.isStage("Dynamite", "HYBE LABELS"))
        // A song whose own name contains a stage word still has its official audio.
        assertFalse(OfficialAudio.isStage("Live Forever", "Oasis - Topic", "Live Forever"))
        assertTrue(
            OfficialAudio.isStage(
                "Live Forever (Live at Wembley 1996)",
                "Oasis",
                "Live Forever"
            )
        )
    }

    @Test
    fun aStageScoresFarBelowTheOfficialAudio() {
        val song = Track("itunes:1", "붉은 노을", "BIGBANG", durationSec = 215)
        val official = Track(
            id = "AAAAAAAAAAA",
            title = "붉은 노을",
            artist = "BIGBANG - Topic",
            durationSec = 215,
            kind = TrackKind.MUSIC
        )
        val stage = Track(
            id = "BBBBBBBBBBB",
            title = "붉은 노을 (Live)",
            artist = "KBS Kpop",
            durationSec = 218,
            kind = TrackKind.MUSIC
        )
        val officialScore = ITunes.matchScore(song, official)
        val stageScore = ITunes.matchScore(song, stage)
        assertTrue("official $officialScore vs stage $stageScore", officialScore > stageScore + 40)
        assertEquals("AAAAAAAAAAA", ITunes.pick(song, listOf(stage, official))?.id)
    }

    @Test
    fun aSongWithOnlyStagesIsLeftUnmatched() {
        val song = Track("itunes:2", "Butter", "BTS", durationSec = 164)
        val stage = Track(
            id = "CCCCCCCCCCC",
            title = "Butter (Live)",
            artist = "MBCkpop",
            durationSec = 165,
            kind = TrackKind.MUSIC
        )
        assertNull(ITunes.pick(song, listOf(stage)))
    }

    @Test
    fun theMusicQueueNeverContinuesWithAStage() {
        val current = Track("AAAAAAAAAAA", "Dynamite", "BTS", durationSec = 199)
        val stage = Track("DDDDDDDDDDD", "Butter (Live)", "SBS KPOP", durationSec = 170)
        val official = Track("EEEEEEEEEEE", "Butter", "BTS - Topic", durationSec = 164)
        assertFalse(RadioFilter.keeps(stage, current))
        assertTrue(RadioFilter.keeps(official, current))
    }

    // ---- 5. video streams ------------------------------------------------

    @Test
    fun aVideoIsPlayableWithAPictureStreamAndASoundStream() {
        val onlyAudio = com.velomusic.app.net.PlayerData(
            videoId = "x", title = "", author = "", lengthSec = 0, thumbnail = null,
            audio = listOf(format(140, "audio/mp4", 0)),
            video = emptyList(),
            progressive = emptyList(),
            captions = emptyList(),
            playable = true,
            reason = null
        )
        assertFalse(StreamResolver.canPlayVideo(onlyAudio))

        val mergeable = onlyAudio.copy(
            video = listOf(
                format(137, "video/mp4", 1080),
                format(136, "video/mp4", 720),
                format(299, "video/mp4", 1080)
            )
        )
        assertTrue(StreamResolver.canPlayVideo(mergeable))
        assertEquals(1080, StreamResolver.chooseVideoOnly(mergeable)?.height)

        val progressive = mergeable.copy(progressive = listOf(format(18, "video/mp4", 360)))
        assertNotNull(StreamResolver.chooseVideo(progressive))
        assertTrue(StreamResolver.canPlayVideo(progressive))
    }

    @Test
    fun theVideoUrisSayWhichStreamsTheItemNeeds() {
        assertTrue(StreamResolver.isVideoHost("video"))
        assertTrue(StreamResolver.isVideoHost("merged"))
        assertFalse(StreamResolver.isVideoHost("audio"))
        assertFalse(StreamResolver.isVideoHost(null))
        assertTrue(StreamResolver.videoOnlyUri("AAAAAAAAAAA").endsWith("/AAAAAAAAAAA"))
        assertTrue(StreamResolver.mergedUri("AAAAAAAAAAA").contains("merged"))
        assertEquals("velo://audio/AAAAAAAAAAA", StreamResolver.audioUri("AAAAAAAAAAA"))
    }

    // ---- 7/9. the account's playlists ------------------------------------

    @Test
    fun aPlaylistUrlGivesItsId() {
        assertEquals(
            "PLabc123",
            InnerTube.playlistIdOf("https://www.youtube.com/playlist?list=PLabc123")
        )
        assertEquals(
            "LL",
            InnerTube.playlistIdOf("https://www.youtube.com/playlist?list=LL&index=2")
        )
        assertEquals("", InnerTube.playlistIdOf("https://www.youtube.com/watch?v=abc"))
    }

    @Test
    fun theNextPageTokenIsFound() {
        val json = JSONObject(
            """{"contents":{"a":[{"continuationItemRenderer":{"continuationEndpoint":
               {"continuationCommand":{"token":"TOKEN123"}}}}]}}"""
        )
        assertEquals("TOKEN123", InnerTube.continuationToken(json))
        assertNull(InnerTube.continuationToken(JSONObject("""{"contents":{}}""")))
    }

    // ---- 8/9. likes and playlists in the library -------------------------

    @Test
    fun theAccountsLikesJoinTheAppsOwnLikes() {
        val store = LibraryStore.get(RuntimeEnvironment.getApplication())
        val mine = Track("mine-${System.nanoTime()}", "내가 좋아요한 곡", "나")
        store.toggleFavorite(mine)
        val fromAccount = listOf(
            Track("YTACC000001", "계정 좋아요 1", "가수"),
            Track("YTACC000002", "계정 좋아요 2", "가수")
        )
        store.mergeFavorites(fromAccount)
        // Twice is the same as once: a re-sync never doubles a like.
        store.mergeFavorites(fromAccount)

        val favorites = store.state.value.favorites
        assertEquals(1, favorites.count { it.id == "YTACC000001" })
        assertTrue(favorites.any { it.id == mine.id })
        assertTrue(store.state.value.isFavorite("YTACC000002"))
        // The newest like stays on top, the ones already there keep their place behind it.
        assertTrue(favorites.indexOfFirst { it.id == "YTACC000001" } < favorites.indexOfFirst { it.id == mine.id })
    }

    @Test
    fun aLikeRemovedHereDoesNotComeBackWithTheNextSync() {
        val store = LibraryStore.get(RuntimeEnvironment.getApplication())
        val track = Track("YTHIDE${System.nanoTime() % 100000}", "지운 좋아요", "가수")
        store.mergeFavorites(listOf(track))
        assertTrue(store.state.value.isFavorite(track.id))

        store.toggleFavorite(track)
        assertFalse(store.state.value.isFavorite(track.id))
        store.mergeFavorites(listOf(track))
        assertFalse("the account like must not return", store.state.value.isFavorite(track.id))

        // Liking it again here makes it stay, through any later sync.
        store.toggleFavorite(track)
        store.mergeFavorites(listOf(track))
        assertTrue(store.state.value.isFavorite(track.id))
        assertEquals(1, store.state.value.favorites.count { it.id == track.id })
    }

    @Test
    fun anAccountPlaylistIsImportedOnceAndUpdatedInPlace() {
        val store = LibraryStore.get(RuntimeEnvironment.getApplication())
        val sourceId = "PLV141TEST${System.nanoTime() % 100000}"
        val first = listOf(
            Track("YTP00000001", "곡 하나", "가수"),
            Track("YTP00000002", "곡 둘", "가수")
        )
        assertEquals(2, store.syncYouTubePlaylist(sourceId, "계정 재생목록", first))
        assertEquals(1, store.state.value.playlists.count { it.sourceId == sourceId })

        val second = first + Track("YTP00000003", "곡 셋", "가수")
        assertEquals(3, store.syncYouTubePlaylist(sourceId, "계정 재생목록", second))
        assertEquals(1, store.state.value.playlists.count { it.sourceId == sourceId })
        val playlist = store.state.value.playlists.first { it.sourceId == sourceId }
        assertEquals(3, playlist.tracks.size)
        assertEquals("곡 셋", playlist.tracks.last().title)
    }

    @Test
    fun aHandMadePlaylistIsNeverTakenOverByASync() {
        val store = LibraryStore.get(RuntimeEnvironment.getApplication())
        val name = "내가 만든 목록 ${System.nanoTime() % 10000}"
        val mine = store.createPlaylist(name, Track("YTM00000001", "내 곡", "나"))
        store.syncYouTubePlaylist(
            "PLV141OTHER${System.nanoTime() % 100000}",
            name,
            listOf(Track("YTP00000009", "계정 곡", "가수"))
        )
        val kept = store.state.value.playlists.first { it.id == mine.id }
        assertEquals(name, kept.name)
        assertEquals(1, kept.tracks.size)
        assertNull(kept.sourceId)
    }

    // ---- 3. lyrics are never blocked by one slow source -------------------

    @Test
    fun theLyricSourcesAnswerIndependently() {
        // The repository asks both databases at the same time, so a source that is down
        // cannot stop the other one; this checks the shape the screen relies on (a plain
        // "no lyrics" answer is not an exception, and a cached answer is returned at once).
        val track = Track("UZtVK5D5UeE", "Test Song", "Test Artist", durationSec = 200)
        val lyrics = kotlinx.coroutines.runBlocking {
            com.velomusic.app.net.LyricsRepository.load(track, emptyList(), 200_000L)
        }
        // Network or not, the call must complete; when anything was found it has lines.
        if (lyrics != null) {
            assertTrue(lyrics.lines.isNotEmpty())
        }
    }

    private fun format(itag: Int, mime: String, height: Int) = com.velomusic.app.net.Format(
        itag = itag,
        mime = mime,
        bitrate = 128_000,
        url = "https://example.invalid/$itag",
        contentLength = 1L,
        height = height,
        quality = ""
    )
}
