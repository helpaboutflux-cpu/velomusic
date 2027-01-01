package com.velomusic.app

import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Profile
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.SavedAlbum
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.SyncProfiles
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Format
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.PlayerData
import com.velomusic.app.ui.artistMetaLine
import com.velomusic.app.ui.artistTrackSubtitle
import com.velomusic.app.ui.artistVerified
import com.velomusic.app.ui.artistYear
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar

/**
 * v2.15.16 — 세 가지: 로그인 직후 보관함이 사라지지 않는 안전 동기화, 아티스트 페이지 A+C
 * 하이브리드 개편, 유튜브 탭 영상·재생 복구.
 */
class V21516Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun page(name: String): String {
        for (p in listOf(
            "app/src/main/java/com/velomusic/app/$name",
            "src/main/java/com/velomusic/app/$name"
        )) {
            val f = File(p)
            if (f.isFile) return f.readText()
        }
        error("missing source $name")
    }

    private fun track(id: String, title: String, album: String? = null, releasedAt: Long = 0L) =
        Track(id = id, title = title, artist = "가수", album = album, releasedAt = releasedAt, kind = TrackKind.MUSIC)

    private fun event(id: String, title: String) = PlayEvent(
        id = id, trackId = "t-$id", title = title, artist = "가수", thumbnail = null,
        startedAt = 1_000L, listenedMs = 30_000L
    )

    private fun yearOf(y: Int): Long = Calendar.getInstance().apply {
        set(y, Calendar.MARCH, 12, 12, 0, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21516() {
        assertEquals("2.15.32", BuildConfig.VERSION_NAME)
        assertEquals(87, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 87"))
        assertTrue(gradle.contains("versionName = \"2.15.32\""))
        assertTrue(
            File(app, "release-notes-2.15.32.md").isFile ||
                File("release-notes-2.15.32.md").isFile ||
                File("../release-notes-2.15.32.md").isFile ||
                File("../../release-notes-2.15.32.md").isFile
        )
    }

    // ---- 1. a merge can only add: losing rows stops the sync ---------------------------

    @Test
    fun theMergeGuardSeesAnyRowThePhoneHoldsAndTheMergedCopyDoesNot() {
        val before = LibraryState(
            favorites = listOf(track("f1", "좋아요 1"), track("f2", "좋아요 2")),
            playlists = listOf(Playlist("pl1", "내 플리", listOf(track("a", "곡1"), track("b", "곡2")), 10, updatedAt = 10)),
            followedArtists = listOf("아이유", "방탄소년단"),
            albums = listOf(SavedAlbum("al1", "앨범", "가수")),
            playEvents = listOf(event("e1", "들은 곡"))
        )
        // A union keeps everything: nothing is lost.
        assertEquals(emptyList<String>(), SyncMerge.lostRows(before, before))
        assertTrue(SyncMerge.keepsLocalRows(before, before))

        // The merge built over the EMPTY state a launch starts with would lose every row.
        val fromEmpty = SyncMerge.merge(LibraryState(), null)
        assertFalse(SyncMerge.keepsLocalRows(before, fromEmpty))
        assertTrue(SyncMerge.lostRows(before, fromEmpty).size >= 5)

        // A like the listener removed on another device (a hidden tombstone) may go.
        val likedGone = before.copy(
            favorites = listOf(before.favorites[1]),
            hiddenLikes = setOf("f1")
        )
        assertTrue(SyncMerge.keepsLocalRows(before, likedGone))

        // A playlist that lost a row, a follow that vanished, an album that vanished.
        val thinnerPlaylist = before.copy(playlists = listOf(before.playlists[0].copy(tracks = listOf(track("a", "곡1")))))
        assertFalse(SyncMerge.keepsLocalRows(before, thinnerPlaylist))
        val unfollowed = before.copy(followedArtists = listOf("아이유"))
        assertFalse(SyncMerge.keepsLocalRows(before, unfollowed))
        val albumGone = before.copy(albums = emptyList())
        assertFalse(SyncMerge.keepsLocalRows(before, albumGone))

        // A listen whose artist the listener deleted from the statistics stays deleted.
        val historyDeleted = before.copy(playEvents = emptyList(), hiddenHistoryArtists = setOf("가수"))
        assertTrue(SyncMerge.keepsLocalRows(before, historyDeleted))
        // Without that tombstone the same loss is caught.
        assertFalse(SyncMerge.keepsLocalRows(before, before.copy(playEvents = emptyList())))
    }

    @Test
    fun theSyncWaitsForTheFileAndNeverWritesAMergeThatLosesARow() {
        val sync = source("data/VeloSync.kt")
        val body = sync.substringAfter("private suspend fun syncOnce(lib: LibraryStore, rescue: Boolean = false): SyncReport")
            .substringBefore("private fun schedule()")
        assertTrue(body.contains("if (!lib.awaitLoaded(4_000L))"))
        assertTrue(body.contains("if (!lib.isLoaded) throw SyncFailed("))
        assertTrue(body.contains("val before = lib.state.value"))
        assertTrue(body.contains("val merged = SyncMerge.merge(before, mine)"))
        assertTrue(body.contains("val lost = SyncMerge.lostRows(before, merged)"))
        assertTrue(body.contains("if (lost.isNotEmpty())"))
        assertTrue(body.contains("lib.replaceAll(merged, profileId)"))
        // The wait and the guard both come BEFORE the library (and the account) is written.
        assertTrue(body.indexOf("awaitLoaded") < body.indexOf("SyncMerge.merge("))
        assertTrue(body.indexOf("lostRows(") < body.indexOf("replaceAll("))
        assertTrue(body.indexOf("if (lost.isNotEmpty())") < body.indexOf("lib.replaceAll("))
        assertTrue(body.indexOf("if (lost.isNotEmpty())") < body.indexOf("putStateResult(payload)"))

        val store = source("data/LibraryStore.kt")
        assertTrue(store.contains("val isLoaded: Boolean get() = loaded"))
        assertTrue(store.contains("if (hasRows(_state.value) && !hasRows(next)) return"))
    }

    @Test
    fun theAccountCardOffersAsafeRecoveryThatOnlyAdds() {
        val sync = source("data/VeloSync.kt")
        assertTrue(sync.contains("fun recoverNow()"))
        assertTrue(sync.contains("runSync(rescue = true)"))
        assertTrue(sync.contains("SyncProfiles.rescueShare(remote, profileId)"))
        // v2.15.19: the recovery key moved to the dedicated 백업 및 복구 page.
        val me = source("ui/BackupRestoreScreen.kt")
        assertTrue(me.contains("보관함 복구"))
        assertTrue(me.contains("VeloSync.recoverNow()"))
    }

    // ---- 2. the flat top-level rows are rescued, never dropped ------------------------

    @Test
    fun aRicherFlatTopLevelIsFoldedIntoTheFirstProfilesShareAndAthinnerOneIsIgnored() {
        // A v3 document whose `default` share is thin but whose flat top level (written by a
        // build before v2.15.15 that mirrored its writer, or by the web) holds more rows.
        val doc = JSONObject()
            .put("v", 3)
            .put("savedAt", 9_000L)
            .put("profiles", JSONArray().put(Profile("default", "나", "#7C3AED").toJson()))
            .put(
                "profileData",
                JSONObject().put(
                    "default",
                    JSONObject()
                        .put("favorites", JSONArray().put(track("old1", "오래된 좋아요").toJson()))
                        .put("savedAt", 1_000L)
                )
            )
            .put("favorites", JSONArray().put(track("top1", "맨 위 좋아요1").toJson()).put(track("top2", "맨 위 좋아요2").toJson()))
            .put("playlists", JSONArray().put(Playlist("pl1", "맨 위 플리", listOf(track("p1", "곡")), 5, updatedAt = 5).toJson()))
            .put("events", JSONArray())
        val share = SyncProfiles.dataFor(doc, Profiles.DEFAULT_ID)
        assertNotNull(share)
        val merged = SyncMerge.merge(LibraryState(), share)
        assertEquals(setOf("old1", "top1", "top2"), merged.favorites.map { it.id }.toSet())
        assertEquals(listOf("pl1"), merged.playlists.map { it.id })

        // When the stored share is already the fuller copy, the top is not folded in again.
        val thinTop = JSONObject(doc.toString())
        thinTop.put("favorites", JSONArray())
        thinTop.put("playlists", JSONArray())
        val keep = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(thinTop, Profiles.DEFAULT_ID))
        assertEquals(listOf("old1"), keep.favorites.map { it.id })
        assertTrue(keep.playlists.isEmpty())

        // Another profile never reads the first profile's flat rows.
        assertEquals(null, SyncProfiles.dataFor(doc, "p_other"))
    }

    @Test
    fun writingTheDocumentFoldsTheOldFlatTopIntoDefaultBeforeANewTopReplacesIt() {
        val previous = JSONObject()
            .put("v", 3)
            .put("savedAt", 9_000L)
            .put(
                "profileData",
                JSONObject().put(
                    "default",
                    JSONObject()
                        .put("favorites", JSONArray().put(track("old1", "오래된 좋아요").toJson()))
                        .put("savedAt", 1_000L)
                )
            )
            .put("favorites", JSONArray().put(track("top1", "맨 위 좋아요1").toJson()).put(track("top2", "맨 위 좋아요2").toJson()))
            .put("playlists", JSONArray().put(Playlist("pl1", "맨 위 플리", listOf(track("p1", "곡")), 5, updatedAt = 5).toJson()))
            .put("events", JSONArray())
        // A second profile writes: the flat top must not be overwritten by its own rows.
        val doc = SyncProfiles.toPayload(
            listOf(Profile("default", "나", "#7C3AED"), Profile("p_x", "운동", "#2563EB")),
            "p_x",
            LibraryState(favorites = listOf(track("x1", "운동 노래"))),
            null,
            "phone",
            previous = previous,
            now = 10_000L
        )
        val first = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(doc, Profiles.DEFAULT_ID))
        assertEquals(setOf("old1", "top1", "top2"), first.favorites.map { it.id }.toSet())
        assertEquals(listOf("pl1"), first.playlists.map { it.id })
        // The top level is that rescued first share.
        assertEquals("old1", doc.optJSONArray("favorites")!!.optJSONObject(0)!!.optString("id"))
        val second = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(doc, "p_x"))
        assertEquals(listOf("x1"), second.favorites.map { it.id })
    }

    // ---- 3. the artist page: A+C hybrid -------------------------------------------------

    @Test
    fun theArtistPageCarriesTheEditorialHybridWithThreeKeysAndOneHeart() {
        val screen = page("ui/ArtistScreen.kt")
        // paper colours
        assertTrue(screen.contains("ArtistPaperLight = Color(0xFFFFFFFF)"))
        assertTrue(screen.contains("ArtistPaperDark = Color(0xFF0D0E12)"))
        // one row of three keys: 재생 (solid violet), 셔플 (outline), heart = follow
        assertTrue(screen.contains("ArtistFilledButton(\"재생\""))
        assertTrue(screen.contains("ArtistLineButton(\"셔플\""))
        assertTrue(screen.contains("ArtistFollowHeart(following = following, accent = accent)"))
        assertTrue(screen.contains("vm.library.toggleFollow(artistName)"))
        assertFalse("no separate follow pill", screen.contains("ArtistLineButton(\"팔로우\""))
        assertFalse("no separate follow button", screen.contains("Text(\n                            \"팔로우\""))
        assertTrue("the heart shows the page accent wave while playing", screen.contains("PlayingBars(color = accent, animate = playing)"))
        // the sections
        assertTrue(screen.contains("\"지금 인기 있는 곡\""))
        assertTrue(screen.contains("\"디스코그래피\""))
        assertTrue(screen.contains("onOpenAllSongs(artistName)"))
        assertTrue("the 모든 노래 chip stays under the chart", screen.contains("\"모든 노래 (\" + songs.size + \")\""))
        assertTrue("the whole-songs page stays reachable", page("ui/App.kt").contains("detail = Route.ArtistSongs(name)"))
        // the name is bold and never underlined
        assertTrue(screen.contains("fontWeight = FontWeight.Bold"))
        assertFalse(screen.contains("TextDecoration.Underline"))
        assertFalse(screen.contains("decoration ="))
        // the search key starts a search from the artist's name
        assertTrue(page("ui/App.kt").contains("onSearch = { q ->"))
        assertTrue(screen.contains("onSearch(artistName)"))
        // line icons only: no emoji in the page
        assertFalse(screen.any { it.code in 0x1F300..0x1FAFF })
        assertFalse(screen.contains("detectTapGestures(\n"))
    }

    @Test
    fun artistPureRulesPrintOnlyRealData() {
        assertFalse(artistVerified(null))
        assertFalse("no channel, no mark", artistVerified(com.velomusic.app.data.ArtistPage("가수", channelUrl = null, subscribers = 120_000)))
        assertFalse("no count, no mark", artistVerified(com.velomusic.app.data.ArtistPage("가수", channelUrl = "https://youtube.com/@a", subscribers = 0)))
        assertTrue(artistVerified(com.velomusic.app.data.ArtistPage("가수", channelUrl = "https://youtube.com/@a", subscribers = 120_000)))

        val page = com.velomusic.app.data.ArtistPage(
            "가수",
            subscribers = 124_000,
            songs = listOf(track("a", "곡1"), track("b", "곡2"), track("c", "곡3")),
            albums = listOf(
                com.velomusic.app.data.BrowseCard("al1", "앨범1", "앨범 · 2024", null, "ALBUM"),
                com.velomusic.app.data.BrowseCard("al2", "앨범2", "앨범 · 2023", null, "ALBUM")
            ),
            channelUrl = "https://youtube.com/@a"
        )
        assertEquals("구독자 12.4만명 · 앨범 2장 · 노래 3곡", artistMetaLine(page))
        assertEquals(null, artistMetaLine(null))

        val y = yearOf(2024)
        assertEquals("싱글 · 2024", artistTrackSubtitle(track("t", "노래", album = null, releasedAt = y)))
        assertEquals("싱글 · 2024", artistTrackSubtitle(track("t", "노래", album = "노래", releasedAt = y)))
        assertEquals("Re:Wind · 2023", artistTrackSubtitle(track("t", "노래", album = "Re:Wind", releasedAt = yearOf(2023))))
        assertEquals("싱글", artistTrackSubtitle(track("t", "노래")))
        assertEquals("2024", artistYear(y))
        assertEquals(null, artistYear(0L))
    }

    // ---- 4. YouTube: an adaptive video answer is picture-ready -------------------------

    @Test
    fun anAdaptiveVideoAnswerCountsAsPictureReadyAndStopsTheClientChain() {
        fun fmt(itag: Int, mime: String) = Format(itag, mime, 100_000L, "https://x/$itag", 0, 0, "")
        val audioOnly = PlayerData(
            videoId = "ipOih_lghwo", title = "곡", author = "가수", lengthSec = 200, thumbnail = null,
            audio = listOf(fmt(140, "audio/mp4")), video = emptyList(), progressive = emptyList(),
            captions = emptyList(), playable = true, reason = null
        )
        val adaptiveVideo = audioOnly.copy(video = listOf(fmt(137, "video/mp4")))
        val muxed = audioOnly.copy(progressive = listOf(fmt(18, "video/mp4")))
        val soundless = audioOnly.copy(audio = emptyList())

        assertEquals(2, InnerTube.scoreOf(audioOnly))
        assertEquals("adaptive video + sound is picture-ready (v2.15.16)", 3, InnerTube.scoreOf(adaptiveVideo))
        assertEquals("a muxed file scores higher than an adaptive pair (v2.15.18)", 4, InnerTube.scoreOf(muxed))
        assertEquals(1, InnerTube.scoreOf(soundless))
        assertTrue(InnerTube.enoughForPlayback(InnerTube.scoreOf(adaptiveVideo), needVideo = true))
        assertTrue(InnerTube.enoughForPlayback(InnerTube.scoreOf(audioOnly), needVideo = false))
        assertFalse(InnerTube.enoughForPlayback(InnerTube.scoreOf(audioOnly), needVideo = true))

        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("audioReady(data) && videoReady(data) -> 3"))
        assertTrue(tube.contains("if (enoughForPlayback(score, needVideo)) {"))
    }

    @Test
    fun theYoutubeFeedAndWatchPageHaveTheirThirdDoor() {
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("suspend fun webFeedVideos(limit: Int = 24): List<Track>"))
        assertTrue(tube.contains("\"인기 뮤직비디오\""))
        val vm = source("MainViewModel.kt")
        val feed = vm.substringAfter("fun loadYouTubeFeed(force: Boolean = false)")
            .substringBefore("fun importPlaylist(")
        assertTrue(feed.contains("InnerTube.webFeedVideos()"))
        assertTrue(feed.indexOf("InnerTube.trendingVideos()") < feed.indexOf("InnerTube.webFeedVideos()"))
        assertTrue(feed.contains("if (songs.isEmpty()) recsLoadedFor = null"))
        val watch = source("net/YouTubeWatch.kt")
        assertTrue(watch.contains("InnerTube.musicRelated(videoId)"))
        assertTrue(watch.contains("TrackKind.VIDEO"))
        assertTrue(watch.indexOf("YouTubeSource.related(") < watch.indexOf("InnerTube.musicRelated("))
    }
}
