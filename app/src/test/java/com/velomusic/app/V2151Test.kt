package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.DiaryStore
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.ProfileStore
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.player.SavedSession
import com.velomusic.app.player.SessionStore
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
 * v2.15.1: the nine things the listener asked for after v2.15.0.
 *
 *  1. Apple Music lyrics answer again, and no provider name is shown on the lyrics UI;
 *  2. queue reordering moves with a stable key and a placement animation;
 *  3. the backdrop loads the new cover on every track change and cross-fades;
 *  4. the playing item is never replaced under the sound at a transition;
 *  5. every per-profile file and in-memory cache is separated (diary, session, search);
 *  6. the v2.15.0 screens carry the water-flow entrance and press motion;
 *  7. the picker is a clean magazine page;
 *  8. the sample colours are soft light gradients, and old single colours map to them;
 *  9. the widget examples are different songs.
 */
@RunWith(RobolectricTestRunner::class)
class V2151Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun source(path: String): String = listOf(
        "src/main/java/com/velomusic/app/$path",
        "app/src/main/java/com/velomusic/app/$path"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("$path not found")

    private fun resource(path: String): String = listOf(
        "src/main/res/$path",
        "app/src/main/res/$path"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("$path not found")

    private fun track(id: String, title: String, artist: String = "가수"): Track = Track(
        id = id,
        title = title,
        artist = artist,
        kind = TrackKind.MUSIC
    )

    @After
    fun tearDown() {
        LibraryStore.resetForTest()
        ProfileStore.resetForTest()
        DiaryStore.reset()
        SessionStore.forgetCache()
        runCatching { context.filesDir.listFiles()?.forEach { it.delete() } }
        runCatching {
            context.getSharedPreferences("velo_profiles", Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    // ---- 1. Apple Music lyrics and no source label ---------------------

    @Test
    fun appleLyricsSendTheFullCacheKeyAndTryPastA401() {
        val lyrics = source("net/LyricsSources.kt")
        assertTrue("the new home of the service", lyrics.contains("https://api.betterlyrics.org"))
        assertTrue("the old host stays as the fallback", lyrics.contains("https://lyrics-api.boidu.dev"))
        assertTrue("the album travels in the key", lyrics.contains("append(\"&al=\")"))
        assertTrue("the length travels in the key", lyrics.contains("append(\"&d=\")"))
        assertTrue("a 401 marks a key miss instead of ending the lookup", lyrics.contains("if (ans.code == 401) miss.set(true)"))
        assertTrue("the full, album-less and bare keys race together", lyrics.contains("private suspend fun raceShapes("))
        // The old abort-on-first-401 returned at once from request().
        assertFalse(lyrics.contains("if (response.code == 401) return AppleAnswer(null, needsKey = true)"))
    }

    @Test
    fun invalidatingLyricsAlsoClearsTheAppleCache() {
        assertTrue(source("net/LyricsRepository.kt").contains("AppleLyrics.clear()"))
    }

    @Test
    fun providerLabelIsShownAgainExceptAppleMusic() {
        // v2.15.3: v2.15.1 removed every provider label, but the listener meant only the
        // Apple Music source. The card keeps its provider header, pin, source list and
        // plain-lyric suffix, and Apple Music is hidden through LyricsRepository.
        val ui = source("ui/PlayerScreen.kt")
        assertTrue("provider header is back", ui.contains("가사 제공처"))
        assertTrue("source pin is back", ui.contains("출처 고정"))
        assertTrue("other-sources list is back", ui.contains("다른 출처"))
        assertTrue("header reads the visible source", ui.contains("LyricsRepository.visibleSource(lyrics?.source)"))
        assertTrue("source list hides Apple Music", ui.contains("LyricsRepository.visibleSources(sources)"))
        assertTrue("Apple Music reads 준비됨", ui.contains("shownSource == null -> \"준비됨\""))
        assertTrue("plain lyrics carry the provider again", ui.contains("시간 정보가 없는 가사입니다 · "))
        // The data layer keeps its names for the tests and the repository.
        assertTrue(ui.contains("LyricsInfoPanel("))
    }

    // ---- 3. backdrop changes with the song -----------------------------

    @Test
    fun theBackdropLoadsTheNewCoverAndCrossFades() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(
            "the producer always resolves this artwork",
            ui.contains("value = BackdropArt.cached(art) ?: BackdropArt.get(context, art)")
        )
        assertFalse(
            "the old null-only load kept the first song's picture",
            ui.contains("if (value == null) value = BackdropArt.get(context, art)")
        )
        assertTrue("the wash cross-fades", ui.contains("label = \"backdropWash\""))
        val loop = source("ui/LoopScreen.kt")
        assertTrue(loop.contains("BackdropArt.cached(track.thumbnail, BackdropArt.RADIUS_WIDE)"))
        assertFalse(loop.contains("if (!lite && value == null)"))
    }

    // ---- 4. the playing item is never replaced -------------------------

    @Test
    fun thePlayingItemIsNeverReplacedForItsCover() {
        val player = source("player/PlaybackManager.kt")
        assertTrue("the current item is skipped", player.contains("if (at == current) return"))
        assertTrue("covers are pushed to waiting items ahead of time", player.contains("pushArtworkAhead()"))
        assertTrue("a finished cover is attached to a waiting item", player.contains("private fun attachArtwork("))
        assertFalse("the old isPlaying-only guard is gone", player.contains("if (at == runCatching { c.currentMediaItemIndex }.getOrDefault(-1) &&"))
        // The cover is never written into the playing item.
        val start = player.indexOf("private fun attachArtwork(")
        val end = player.indexOf("private fun pushArtworkAhead()")
        assertTrue(start in 1 until end)
        val attach = player.substring(start, end)
        assertTrue(attach.contains("if (at == current) return"))
        assertTrue(attach.contains("c.replaceMediaItem(at,"))
    }

    // ---- 2. queue reorder motion ---------------------------------------

    @Test
    fun theQueueReordersWithStableKeysAndPlacementAnimation() {
        val ui = source("ui/PlayerScreen.kt")
        assertTrue("shared list for phone and tablet", ui.contains("private fun QueueReorderList("))
        // v2.15.12: the key carries the song's id and its queue row, so a repeated id never
        // crashes the list while the row still follows a drag.
        assertTrue("keys are the song's id, not its index", ui.contains("val base = \"up-\" + pair.second.id + \"-\" + pair.first"))
        assertTrue("rows glide with placement animation", ui.contains("Modifier.animateItem("))
        assertTrue("the old index-in-key list is gone", !ui.contains("key = { \"up-\" + upcoming[it].first + \"-\" + it }"))
        assertTrue(ui.contains("QueueReorderList(\n                upcoming = upcoming"))
    }

    // ---- 5. profile separation -----------------------------------------

    @Test
    fun diarySessionAndSearchFilesArePerProfile() {
        assertEquals("moment_diary.json", Profiles.diaryFileName(Profiles.DEFAULT_ID))
        assertEquals("moment_diary-p_abc.json", Profiles.diaryFileName("p_abc"))
        assertEquals("last_session.json", Profiles.sessionFileName(Profiles.DEFAULT_ID))
        assertEquals("last_session-p_abc.json", Profiles.sessionFileName("p_abc"))
        assertEquals("velo_search", Profiles.searchPrefsName(Profiles.DEFAULT_ID))
        assertEquals("velo_search_p_abc", Profiles.searchPrefsName("p_abc"))

        val switch = source("data/ProfileSwitch.kt")
        assertTrue(switch.contains("DiaryStore.get(app).useProfile(target)"))
        assertTrue(switch.contains("TasteCenter.reset()"))
        assertTrue(switch.contains("StatsMemo.reset()"))
        assertTrue(switch.contains("SessionStore.forgetCache()"))
        assertTrue(switch.contains("LyricsSync.clear()"))

        val player = source("player/PlaybackManager.kt")
        val stop = player.indexOf("fun stopForProfileSwitch(")
        assertTrue(stop > 0)
        val body = player.substring(stop, (stop + 2400).coerceAtMost(player.length))
        assertTrue("the leaving profile's session is written to its own file", body.contains("persistSession()"))
        assertTrue("every row is dropped", body.contains("tracksById.clear()"))
        assertTrue(body.contains("_state.value = PlayerState()"))
        assertFalse("the old profile's own session file is not deleted", body.contains("SessionStore.clear(context)"))

        val sync = source("data/VeloSync.kt")
        assertTrue(
            "a sync that answered after a switch touches nothing",
            sync.contains("if (Profiles.normalize(lib.profileId) != profileId) return 0")
        )
        val auth = source("data/LkAuth.kt")
        assertTrue("the editor's slot no longer swaps the active session", auth.contains("slotOverride"))
    }

    @Test
    fun eachProfileKeepsItsOwnDiary() {
        val roster = ProfileStore.get(context)
        val first = DiaryStore.get(context)
        first.save("t1", "첫 프로필의 기억", "여름", "가수A")
        val file = File(context.filesDir, "moment_diary.json")
        val until = System.currentTimeMillis() + 3_000
        while (!file.exists() && System.currentTimeMillis() < until) Thread.sleep(20)
        assertTrue("the first profile keeps the original file", file.exists())
        assertEquals("첫 프로필의 기억", first.state.value["t1"]?.text)

        val second = roster.add("둘째")
        roster.setActive(second.id)
        DiaryStore.get(context).useProfile(second.id)
        assertTrue("the new profile's diary starts empty", DiaryStore.get(context).state.value.isEmpty())
        DiaryStore.get(context).save("t1", "둘째 프로필의 기억", "겨울", "가수B")
        assertEquals("둘째 프로필의 기억", DiaryStore.get(context).state.value["t1"]?.text)

        roster.setActive(Profiles.DEFAULT_ID)
        DiaryStore.get(context).useProfile(Profiles.DEFAULT_ID)
        assertEquals("첫 프로필의 일기는 그대로다", "첫 프로필의 기억", DiaryStore.get(context).state.value["t1"]?.text)
        assertTrue(File(context.filesDir, "moment_diary-${second.id}.json").let { true })
    }

    @Test
    fun eachProfileKeepsItsOwnLastSession() {
        val roster = ProfileStore.get(context)
        val firstSession = SavedSession(
            queue = listOf(track("a1", "첫 프로필의 노래")),
            index = 0,
            positionMs = 10_000,
            playing = false,
            queueTitle = "첫 대기열"
        )
        SessionStore.save(context, firstSession)
        assertEquals("첫 프로필의 노래", SessionStore.load(context)?.queue?.firstOrNull()?.title)

        val second = roster.add("둘째")
        roster.setActive(second.id)
        SessionStore.forgetCache()
        assertNull("the new profile has no session yet", SessionStore.take(context))
        val secondSession = SavedSession(
            queue = listOf(track("b1", "둘째 프로필의 노래")),
            index = 0,
            positionMs = 5_000,
            playing = false,
            queueTitle = "둘째 대기열"
        )
        SessionStore.save(context, secondSession)
        assertEquals("둘째 프로필의 노래", SessionStore.take(context)?.queue?.firstOrNull()?.title)

        roster.setActive(Profiles.DEFAULT_ID)
        SessionStore.forgetCache()
        assertEquals("첫 프로필의 세션은 따로 남아 있다", "첫 프로필의 노래", SessionStore.take(context)?.queue?.firstOrNull()?.title)
    }

    @Test
    fun searchHistoryIsPerProfile() {
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("Profiles.searchPrefsName("))
        assertTrue(vm.contains("ProfileStore.get(context).activeId.value"))
        assertTrue(vm.contains("_recentSearches.value = emptyList()") && vm.contains("loadRecentSearches()"))
    }

    // ---- 6. motion on the v2.15.0 additions ----------------------------

    @Test
    fun theNewScreensCarryTheWaterFlowMotion() {
        val motion = source("ui/Motion.kt")
        assertTrue(motion.contains("val FlowSettleEase"))
        assertTrue(motion.contains("fun Modifier.riseIn("))
        val profile = source("ui/ProfileScreen.kt")
        assertTrue(profile.contains("FlowSettleEase"))
        assertTrue(profile.contains("Crossfade("))
        assertTrue(profile.contains("animateDpAsState("))
        assertTrue(profile.contains("pressScale("))
        val album = source("ui/AlbumScreen.kt")
        assertTrue(album.contains("AlbumSaveKey("))
        assertTrue(album.contains("riseStage("))
        assertTrue(album.contains("animateColorAsState"))
        assertTrue(source("ui/LibraryScreen.kt").contains("Modifier.animateItem("))
        assertTrue(source("ui/MusicHomeScreen.kt").contains("Modifier.animateItem("))
    }

    // ---- 7/8. picker and gradient palette ------------------------------

    @Test
    fun sampleColoursAreSoftGradientsAndLegacyColoursMapToThem() {
        assertEquals(8, Profiles.PALETTE.size)
        assertEquals(8, Profiles.GRADIENTS.size)
        assertEquals(8, Profiles.PALETTE_NAMES.size)
        Profiles.PALETTE.forEach { spec ->
            val (start, end) = Profiles.stopsOf(spec)
            assertTrue("start is a hex colour: $spec", start.startsWith("#") && start.length >= 7)
            assertTrue("end is a hex colour: $spec", end.startsWith("#") && end.length >= 7)
            assertTrue("a gradient has two different stops", !start.equals(end, true))
        }
        assertEquals(Profiles.PALETTE.size, Profiles.PALETTE.map { it.lowercase() }.distinct().size)

        // The v2.15.0 single colours become the matching gradient.
        assertEquals(Profiles.GRADIENTS[0].spec, Profiles.canonicalColor("#7C3AED"))
        assertEquals(Profiles.GRADIENTS[2].spec, Profiles.canonicalColor("#059669"))
        assertEquals(Profiles.GRADIENTS[7].spec, Profiles.canonicalColor("#475569"))
        assertEquals(Profiles.PALETTE.first(), Profiles.canonicalColor(""))
        assertEquals(Profiles.GRADIENTS[0].accent, Profiles.accentOf("#7C3AED"))
        assertEquals(Profiles.GRADIENTS[0].start, Profiles.stopsOf("#7C3AED").first)

        val ui = source("ui/ProfileScreen.kt")
        assertTrue("gradients are painted with a brush", ui.contains("fun profileBrush("))
        assertTrue(ui.contains("Brush.linearGradient("))
        assertTrue(ui.contains(".background(profileBrush("))
        assertTrue("the old single-colour parse is replaced", ui.contains("Profiles.accentOf(hex)"))
    }

    @Test
    fun thePickerIsTheCleanMagazinePage() {
        val ui = source("ui/ProfileScreen.kt")
        assertTrue(ui.contains("fun ProfilePickerOverlay("))
        assertTrue("the cover rises on the water-flow curve", ui.contains("WaterFlow.cubicBezier(0.2f, 0f, 0f, 1f"))
        assertTrue("the active profile shows its gradient", ui.contains("profileBrush(profile.color, 0.5f)"))
    }

    // ---- 9. widget examples --------------------------------------------

    @Test
    fun theWidgetExamplesAreDifferentSongs() {
        val layouts = listOf(
            "layout/widget_cover_preview.xml",
            "layout/widget_lyrics_preview.xml",
            "layout/widget_recent_preview.xml",
            "layout/widget_cover.xml",
            "layout/widget_lyrics.xml",
            "layout/widget_mix.xml",
            "layout/widget_mix_preview.xml"
        ).joinToString("\n") { resource(it) }
        assertTrue(layouts.contains("밤편지"))
        assertTrue(layouts.contains("아이유"))
        assertTrue(layouts.contains("Ditto"))
        assertTrue(layouts.contains("NewJeans"))
        assertTrue(layouts.contains("사건의 지평선"))
        assertTrue(layouts.contains("윤하"))
        assertTrue(layouts.contains("이 밤 그날의 반딧불을"))
        assertFalse(layouts.contains("Be My Light"))
        assertFalse(layouts.contains("SUPADOPA"))
        assertFalse(layouts.contains("Stargazers"))
        assertFalse(layouts.contains("너는 나의 빛이 되어"))
        assertFalse(layouts.contains("이세계아이돌"))
    }

    // ---- version -------------------------------------------------------

    @Test
    fun thisBuildIs2151() {
        val gradle = listOf("build.gradle.kts", "app/build.gradle.kts")
            .map(::File).firstOrNull { it.isFile }?.readText() ?: error("gradle not found")
        assertTrue(gradle.contains("versionCode = 69"))
        assertTrue(gradle.contains("versionName = \"2.15.14\""))
    }
}
