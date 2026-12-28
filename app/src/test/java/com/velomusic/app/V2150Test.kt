package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.HomeCache
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.Profile
import com.velomusic.app.data.ProfileStore
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.SyncProfiles
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.15.0: profiles.
 *
 * The listener asked for more than one listener on the phone: separate likes, history,
 * playlists, statistics and recommendations per profile, each with its own LK account or
 * none, and the same LK account allowed on several profiles without their data touching.
 * These tests pin the four things that make that true:
 *
 *  1. the library in hand is the active profile's file, and a switch is a new library;
 *  2. the account's document keeps one share per profile, and a merge for one profile never
 *     reads another's (including two profiles signed in to the same LK ID);
 *  3. an account written before this build (v2, top-level fields only) becomes the first
 *     profile's share, losslessly, and the next write is the v3 shape;
 *  4. the roster's files, colours and the "앱 시작 시 프로필 선택" switch behave as the
 *     settings describe them.
 */
@RunWith(RobolectricTestRunner::class)
class V2150Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun track(id: String, title: String, artist: String = "가수"): Track = Track(
        id = id,
        title = title,
        artist = artist,
        kind = TrackKind.MUSIC
    )

    @After
    fun tearDown() {
        LibraryStore.resetForTest()
        BlockStore.resetForTest()
        ProfileStore.resetForTest()
        runCatching { context.filesDir.listFiles()?.forEach { it.delete() } }
        runCatching {
            context.getSharedPreferences("velo_profiles", Context.MODE_PRIVATE).edit().clear().commit()
            context.getSharedPreferences("velo_blocks", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    // ---- 1. the library in hand ----------------------------------------

    @Test
    fun aProfileKeepsItsOwnLibraryAndASwitchIsANewLibrary() {
        val library = LibraryStore.get(context)
        assertTrue(library.awaitLoaded(3_000))
        library.toggleFavorite(track("a1", "첫 프로필의 노래"))
        assertEquals(listOf("a1"), library.state.value.favorites.map { it.id })

        val roster = ProfileStore.get(context)
        val second = roster.add("운동할 때")
        library.useProfile(second.id, wait = true)

        assertEquals(second.id, library.profileId)
        assertTrue("a new profile starts empty", library.state.value.favorites.isEmpty())
        assertTrue(library.state.value.playEvents.isEmpty())

        library.toggleFavorite(track("b1", "두 번째 프로필의 노래"))
        assertEquals(listOf("b1"), library.state.value.favorites.map { it.id })

        library.useProfile(Profiles.DEFAULT_ID, wait = true)
        assertEquals(
            "the first profile's library came back exactly as it was",
            listOf("a1"),
            library.state.value.favorites.map { it.id }
        )

        // Each profile is its own file on disk: nothing of one sits in the other's rows.
        val first = File(context.filesDir, "library.json").readText()
        val other = File(context.filesDir, "library-${second.id}.json").readText()
        assertTrue(first.contains("a1") && !first.contains("b1"))
        assertTrue(other.contains("b1") && !other.contains("a1"))
    }

    @Test
    fun aListenCountedUnderOneProfileDoesNotReachTheOther() {
        val library = LibraryStore.get(context)
        assertTrue(library.awaitLoaded(3_000))
        library.beginListen(track("c1", "들은 노래"))
        library.addListened(30_000)
        library.finishListen(completed = true, skipped = false)

        val roster = ProfileStore.get(context)
        val second = roster.add("공부할 때")
        library.useProfile(second.id, wait = true)

        assertTrue(library.state.value.playEvents.isEmpty())
        assertEquals(0, library.state.value.stats().plays)
    }

    // ---- 2. one account, several profiles ------------------------------

    @Test
    fun theSameAccountKeepsOneSharePerProfileAndMergesOnlyThatShare() {
        val roster = listOf(
            Profile("default", "나", "#7C3AED"),
            Profile("p_x", "운동할 때", "#2563EB")
        )
        val mine = LibraryState(favorites = listOf(track("x1", "나의 노래")))
        val theirs = LibraryState(favorites = listOf(track("y1", "운동 노래")))

        // The first profile writes the document...
        val first = SyncProfiles.toPayload(roster, "default", mine, null, "phone")
        // ...and the second one, signed in to the same LK ID, writes its own share over it.
        val both = SyncProfiles.toPayload(roster, "p_x", theirs, null, "phone", previous = first)

        val shareOfFirst = SyncProfiles.dataFor(both, "default")
        val shareOfSecond = SyncProfiles.dataFor(both, "p_x")
        assertNotNull(shareOfFirst)
        assertNotNull(shareOfSecond)

        // A merge reads one profile's share and never the other's.
        assertEquals(listOf("x1"), SyncMerge.merge(LibraryState(), shareOfFirst).favorites.map { it.id })
        assertEquals(listOf("y1"), SyncMerge.merge(LibraryState(), shareOfSecond).favorites.map { it.id })

        // A profile the document has never held reads nothing at all.
        assertNull(SyncProfiles.dataFor(both, "p_never"))

        // The roster travels with it, and the top of the document is the profile that wrote
        // last - the shape VeloMusic Web 1.6.0 and every older build read.
        assertEquals(
            setOf("default", "p_x"),
            SyncProfiles.profilesOf(both).map { it.id }.toSet()
        )
        // The top of the document is the first profile's own share (v2.15.15): the web folds
        // the top level into `default` when its `savedAt` is newer, so the profile that wrote
        // last must not put its own library there.
        val topFavorites = both.optJSONArray("favorites")!!
        assertEquals(
            "x1",
            topFavorites.optJSONObject(0)!!.optString("id")
        )
        assertEquals(
            "the top savedAt matches the first profile's share, so nothing is folded into it",
            both.optLong("savedAt"),
            both.optJSONObject("profileData")!!.optJSONObject("default")!!.optLong("savedAt")
        )
        assertEquals(3, both.optInt("v"))
    }

    @Test
    fun aSecondProfileSignedIntoTheSameAccountDoesNotEmptyTheFirstOnesShare() {
        val roster = listOf(Profile("default", "나", "#7C3AED"))
        val one = LibraryState(favorites = listOf(track("k1", "1번")))
        val document = SyncProfiles.toPayload(roster, "default", one, null, "phone")

        // A different profile id (a second phone's profile, or this one's) writes over the
        // same row: the first profile's rows are still exactly where they were.
        val two = LibraryState(favorites = listOf(track("k2", "2번")))
        val rewritten = SyncProfiles.toPayload(roster, "p_y", two, null, "phone", previous = document)
        val kept = SyncProfiles.dataFor(rewritten, "default")
        assertNotNull(kept)
        assertEquals(listOf("k1"), SyncMerge.merge(LibraryState(), kept).favorites.map { it.id })
        assertEquals(
            listOf("k2"),
            SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(rewritten, "p_y")).favorites.map { it.id }
        )
    }

    // ---- 3. the account written before this build ----------------------

    @Test
    fun anAccountFromBeforeThisBuildBecomesTheFirstProfilesShare() {
        val v2 = JSONObject()
            .put("v", 2)
            .put("device", "phone")
            .put(
                "favorites",
                JSONArray().put(track("z1", "예전에 좋아한 노래").toJson())
            )
            .put("playlists", JSONArray())
            .put("events", JSONArray())

        assertTrue("a document with no profileData is the old shape", SyncProfiles.needsMigration(v2))
        // Only the first profile reads it; another profile reads nothing of it.
        assertNotNull(SyncProfiles.dataFor(v2, Profiles.DEFAULT_ID))
        assertNull(SyncProfiles.dataFor(v2, "p_other"))

        val merged = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(v2, Profiles.DEFAULT_ID))
        assertEquals(listOf("z1"), merged.favorites.map { it.id })

        val upgraded = SyncProfiles.toPayload(
            listOf(Profile(Profiles.DEFAULT_ID, "나", "#7C3AED")),
            Profiles.DEFAULT_ID,
            merged,
            null,
            "phone",
            previous = v2
        )
        assertEquals(3, upgraded.optInt("v"))
        assertNotNull(upgraded.optJSONObject("profileData")?.optJSONObject(Profiles.DEFAULT_ID))
        // The old fields stay at the top for the web player and older builds.
        assertTrue(upgraded.has("favorites"))
        assertTrue(upgraded.has("playlists"))
        assertFalse(SyncProfiles.needsMigration(upgraded))
    }

    // ---- 4. the roster, the files and the launch switch ----------------

    @Test
    fun everyProfileHasItsOwnFilesAndItsOwnColour() {
        val roster = ProfileStore.get(context)
        val initial = roster.profiles.value
        assertEquals("a fresh phone has the first profile", listOf(Profiles.DEFAULT_ID), initial.map { it.id })
        assertEquals(Profiles.PALETTE.first(), initial.first().color)

        val second = roster.add("운동할 때")
        val third = roster.add("공부할 때")
        assertEquals(3, roster.profiles.value.size)
        assertEquals("the second profile takes the next colour", Profiles.PALETTE[1], second.color)
        assertEquals(Profiles.PALETTE[2], third.color)

        // The first profile keeps the files the app has always used, so the library that was
        // on the phone before this build is its own.
        assertEquals("library.json", Profiles.libraryFileName(Profiles.DEFAULT_ID))
        assertEquals("library-${second.id}.json", Profiles.libraryFileName(second.id))
        assertEquals("home_sections.json", Profiles.homeCacheFileName(Profiles.DEFAULT_ID))
        assertEquals("home_sections-${second.id}.json", Profiles.homeCacheFileName(second.id))
        assertEquals("velo_blocks", Profiles.blocksPrefsName(Profiles.DEFAULT_ID))
        assertEquals("velo_blocks_${second.id}", Profiles.blocksPrefsName(second.id))
        assertEquals("lk_session", Profiles.sessionPrefKey(Profiles.DEFAULT_ID))
        assertEquals("lk_session_${second.id}", Profiles.sessionPrefKey(second.id))

        // A colour is never handed out twice while one of the eight is free.
        val taken = roster.profiles.value.map { it.color }
        assertEquals(taken.size, taken.map { it.lowercase() }.distinct().size)
    }

    @Test
    fun theLaunchSwitchIsRememberedAndTheFirstSecondProfileAsksOnce() {
        val roster = ProfileStore.get(context)
        assertFalse("one profile is not a question", roster.needsPick())

        roster.setAskAtStart(true)
        assertTrue(roster.needsPick())
        // Read back by a fresh store, which is what the next launch does.
        ProfileStore.resetForTest()
        val reopened = ProfileStore.get(context)
        assertTrue(reopened.askAtStart.value)
        assertTrue(reopened.needsPick())
        reopened.setAskAtStart(false)
        assertFalse(reopened.needsPick())

        // The first time a second profile exists the next launch asks once, even with the
        // switch off, and the question is spent by the answer.
        reopened.add("운동할 때")
        assertTrue(reopened.needsPick())
        reopened.picked()
        assertFalse(reopened.needsPick())
        assertFalse(reopened.askAtStart.value)
    }

    @Test
    fun bansAndTheHomePageArePerProfile() {
        val blocks = BlockStore.get(context)
        blocks.blockArtist("막은 가수")
        assertTrue(blocks.isArtistBlocked("막은 가수"))

        val second = ProfileStore.get(context).add("운동할 때")
        blocks.useProfile(second.id)
        assertFalse("another profile may hear the artist", blocks.isArtistBlocked("막은 가수"))
        blocks.blockArtist("운동 가수")

        blocks.useProfile(Profiles.DEFAULT_ID)
        assertTrue(blocks.isArtistBlocked("막은 가수"))
        assertFalse(blocks.isArtistBlocked("운동 가수"))

        HomeCache.useProfile(Profiles.DEFAULT_ID)
        HomeCache.save(context, listOf(MusicSection(title = "빠르게 선택", tracks = listOf(track("h1", "홈")))))
        HomeCache.useProfile(second.id)
        assertTrue("another profile's home is its own", HomeCache.load(context).isEmpty())
        HomeCache.useProfile(Profiles.DEFAULT_ID)
        assertEquals(1, HomeCache.load(context).size)
    }

    @Test
    fun theProfileCardSitsAtTheTopOfSettings() {
        val source = listOf(
            "src/main/java/com/velomusic/app/ui/SettingsScreen.kt",
            "app/src/main/java/com/velomusic/app/ui/SettingsScreen.kt"
        ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("SettingsScreen.kt not found")

        val header = source.indexOf("item { SettingsHeader(onBack) }")
        val card = source.indexOf("ProfileCard(")
        val search = source.indexOf("SearchPill(")
        assertTrue("the settings header is drawn", header >= 0)
        assertTrue("the profile card is drawn", card >= 0)
        assertTrue("the card is above the page's own search", search < 0 || card in (header + 1) until search)
    }

    // ---- 5. albums kept in 보관함 ----------------------------------------

    @Test
    fun aKeptAlbumIsTheProfilesOwnAndIsSavedAndRemoved() {
        val library = LibraryStore.get(context)
        assertTrue(library.awaitLoaded(3_000))
        val album = com.velomusic.app.data.SavedAlbum(
            id = com.velomusic.app.data.Albums.keyOf("아야츠노 유니", "내꺼 하는 법"),
            title = "내꺼 하는 법",
            artist = "아야츠노 유니",
            cover = "https://example.test/cover.jpg",
            tracks = listOf(track("al1", "내꺼 하는 법"), track("al2", "다른 곡"))
        )
        library.saveAlbum(album)
        assertTrue(library.isAlbumSaved(album.id))
        assertEquals(2, library.state.value.albums.first().trackCount)

        // Another profile's 보관함 does not have it.
        val second = ProfileStore.get(context).add("운동할 때")
        library.useProfile(second.id, wait = true)
        assertTrue(library.state.value.albums.isEmpty())

        library.useProfile(Profiles.DEFAULT_ID, wait = true)
        assertTrue("the album is still there for its own profile", library.isAlbumSaved(album.id))

        // Removed here, it stays removed across a sync that carries it back.
        val document = com.velomusic.app.data.SyncProfiles.buildData(library.state.value, null)
        library.removeAlbum(album.id)
        assertFalse(library.isAlbumSaved(album.id))
        val merged = SyncMerge.merge(library.state.value, document)
        assertTrue("a removal is not undone by the account's copy", merged.albums.none { it.id == album.id })
    }

    @Test
    fun aKeptAlbumTravelsInsideItsProfilesShareOnly() {
        val roster = listOf(
            Profile("default", "나", "#7C3AED"),
            Profile("p_x", "운동할 때", "#2563EB")
        )
        val album = com.velomusic.app.data.SavedAlbum(
            id = com.velomusic.app.data.Albums.keyOf("가수", "앨범"),
            title = "앨범",
            artist = "가수",
            tracks = listOf(track("t1", "곡"))
        )
        val mine = LibraryState(albums = listOf(album))
        val document = SyncProfiles.toPayload(roster, "default", mine, null, "phone")
        val other = SyncProfiles.dataFor(document, "p_x")
        assertNull(other)
        val fromDefault = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(document, "default"))
        assertEquals(listOf(album.id), fromDefault.albums.map { it.id })
    }

    @Test
    fun aRecommendationBanIsTheProfilesOwn() {
        val blocks = BlockStore.get(context)
        blocks.blockTrack(track("r1", "빼기로 한 곡"))
        assertTrue(blocks.isTrackBlocked("r1"))

        val second = ProfileStore.get(context).add("공부할 때")
        blocks.useProfile(second.id)
        assertFalse("another profile still hears it", blocks.isTrackBlocked("r1"))

        blocks.useProfile(Profiles.DEFAULT_ID)
        assertTrue(blocks.isTrackBlocked("r1"))
    }

    // ---- 6. the album key the player opens -------------------------------

    @Test
    fun anAlbumsKeyIsItsArtistAndTitleAndThePlayerCanAskForIt() {
        assertEquals(
            com.velomusic.app.data.Albums.keyOf("아야츠노 유니", "내꺼 하는 법"),
            com.velomusic.app.data.Albums.keyOf(" 아야츠노  유니 ", "내꺼 하는 법 ")
        )
        assertTrue(com.velomusic.app.data.Albums.sameAlbum("내꺼 하는 법", "내꺼  하는 법"))
        assertFalse(com.velomusic.app.data.Albums.sameAlbum("내꺼 하는 법", "다른 앨범"))
    }

    @Test
    fun theHomeOffersTheBanOnALongPress() {
        val source = listOf(
            "src/main/java/com/velomusic/app/ui/MusicHomeScreen.kt",
            "app/src/main/java/com/velomusic/app/ui/MusicHomeScreen.kt"
        ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("MusicHomeScreen.kt not found")
        assertTrue("the home carries the long-press menu", source.contains("HomeBlockSheet("))
        assertTrue("a recommended song can be taken out on its own", source.contains("이 노래 추천 안 함"))
        assertTrue("and its artist with it", source.contains("이 아티스트 추천 안 함"))
        assertTrue("the sections hand the long press in", source.contains("onLongPress = { blockTarget = it }"))
    }
}
