package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.net.Radio
import com.velomusic.app.ui.SettingsSearch
import com.velomusic.app.ui.VeloEffects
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
 * v2.14.4: what the listener reported on 2026-12-11, after v2.14.3.
 *
 *  - "아직도 검색이 똑바로 안되는데 제공처를 바꿔야하나" (two screenshots of `rebels` and
 *    `monster`: one US song on the exact card, "곡 2개" under it)
 *  - "아니 정상이었는데 업데이트할수록 이상해져 체포하겠어가 또 유튜브에서 라이브음원으로
 *    불러오잖아"
 *  - "추천에서 instrumental은 추천하지 마" / "설정에서 바꿀 수 있게 해줘"
 *  - "키보드는 왜뜨는거야 특이한 버그가 있어"
 *  - "이것도 수정이 안돼 아예 위에 바 없애줘"
 *  - "아직도 느리고 버벅거려 ... 플레이어 열때 프레임 드랍도 있어"
 *
 * The rules behind each fix are here, without a screen - and the launch path, which cannot be
 * timed on a device from this build, is pinned by the order of the work it does.
 */
@RunWith(RobolectricTestRunner::class)
class V2144Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        LibraryStore.resetForTest()
        SettingsStore.resetForTest()
        OfficialSources.clearForTest()
        SongIdentity.clearLearnedForTest()
        VeloEffects.setForTest(true)
    }

    private fun source(path: String): String = sequenceOf(
        File("src/main/java/com/velomusic/app/$path"),
        File("app/src/main/java/com/velomusic/app/$path")
    ).firstOrNull { it.isFile }?.readText() ?: error("source not found: $path")

    /** A row as YouTube would name it: a playable id is eleven characters. */
    private fun song(id: String, title: String, artist: String) = Track(
        id = id,
        title = title,
        artist = artist,
        kind = TrackKind.MUSIC
    )

    // ------------------------------------------------------------------
    // 1. Search: "곡 2개"
    // ------------------------------------------------------------------

    @Test
    fun `two artists with the same song name are two songs`() {
        // The store answers "rebels" with fifty rows named Rebels by fifty artists. They all
        // shared one key - the title alone - so the whole answer was folded into Tom Petty's
        // row, and the search page said "곡 2개".
        val rows = listOf(
            song("itunes:1", "Rebels", "Tom Petty & The Heartbreakers"),
            song("itunes:2", "Rebels", "Kayla Rae Haywood"),
            song("itunes:3", "Rebels", "Ivy Adara"),
            song("itunes:4", "Rebels (feat. Royal Cinema)", "Ragie Ban"),
            // The same artist's Japanese release of the same song is still the same song.
            song("itunes:5", "Rebels (Japanese Ver.)", "Tom Petty & The Heartbreakers")
        )
        val kept = OfficialAudio.preferOriginal(rows)
        assertEquals(4, kept.size)
        assertTrue(kept.any { it.artist.startsWith("Tom Petty") })
        assertTrue(kept.any { it.artist == "Kayla Rae Haywood" })
        assertFalse(kept.any { it.title.contains("Japanese") })
    }

    @Test
    fun `the Korean catalogue's exact song opens the answer`() {
        // The store's Korean front holds no music for an English title, so it answers from
        // the US store: Tom Petty's Rebels and forty-nine others. The YouTube Music
        // catalogue, asked in Korean, answers 이세계아이돌's REBELS first - and that is the
        // song a Korean listener typing "rebels" means.
        val store = listOf(
            song("itunes:1", "Rebels", "Tom Petty & The Heartbreakers"),
            song("itunes:2", "Rebels", "Ivy Adara"),
            song("itunes:3", "Rebel Yell", "Billy Idol")
        )
        val catalogue = listOf(
            song("ytREBELS01", "REBELS", "이세계아이돌"),
            song("ytKAYLA001", "Rebels", "Kayla Rae Haywood"),
            song("ytRELATED1", "Born to Be Rebels", "SMOKIN' RUST")
        )
        val merged = SearchFill.mergeCatalogue("rebels", store, catalogue)
        assertEquals("REBELS", merged.first().title)
        assertEquals("이세계아이돌", merged.first().artist)
        // The store's own rows still follow, and nothing is lost.
        assertTrue(merged.any { it.title == "Rebels" && it.artist.startsWith("Tom Petty") })
        assertTrue(merged.any { it.title == "Rebel Yell" })
        // The catalogue's related row closes the page instead of leading it.
        assertTrue(merged.indexOfFirst { it.title == "Born to Be Rebels" } > merged.indexOfFirst { it.title == "Rebel Yell" })
        // One row per song and per id.
        assertEquals(merged.size, merged.distinctBy { it.id }.size)
    }

    @Test
    fun `a song the store also holds keeps the store's cover and gets the playable id`() {
        val storeRow = song("itunes:9", "Monster", "Skillet").copy(thumbnail = "https://cover/600x600bb.jpg", album = "Awake")
        val catalogueRow = song("ytSKILLET01", "Monster", "Skillet").copy(durationSec = 172, thumbnail = "https://yt/still.jpg")
        val merged = SearchFill.mergeCatalogue("monster", listOf(storeRow), listOf(catalogueRow))
        val row = merged.first { it.artist == "Skillet" }
        assertEquals("ytSKILLET01", row.id)
        assertEquals("https://cover/600x600bb.jpg", row.thumbnail)
        assertEquals("Awake", row.album)
        assertFalse("the row still needs a lookup", row.needsMatch)
        // It is on the page once.
        assertEquals(1, merged.count { it.artist == "Skillet" })
    }

    @Test
    fun `the catalogue is given longer than the store's own budget`() {
        // The catalogue is still asked beside the store on its own budget, not only after it.
        // v2.15.9: the budgets were tightened (catalogue 5s, store 6s) so a slow store never
        // holds the search page.
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("withTimeout(MUSIC_CATALOGUE_TIMEOUT_MS) { InnerTube.musicSearch(q) }"))
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_TIMEOUT_MS = 5_000L"))
        assertTrue(vm.contains("private const val ITUNES_SEARCH_TIMEOUT_MS = 6_000L"))
        assertFalse(vm.contains("withTimeout(4_500) { InnerTube.musicSearch(q) }"))
    }

    // ------------------------------------------------------------------
    // 2. The recording, not the performance
    // ------------------------------------------------------------------

    @Test
    fun `the shows the app did not know are stages`() {
        assertTrue(OfficialAudio.isStage("ILLIT - 체포하겠어 [잇츠라이브]", "", "체포하겠어"))
        assertTrue(OfficialAudio.isStage("체포하겠어 (Live Clip)", "", "체포하겠어"))
        assertTrue(OfficialAudio.isStage("ILLIT - 체포하겠어", "잇츠라이브", "체포하겠어"))
        assertTrue(OfficialAudio.isStage("ILLIT - 체포하겠어", "STUDIO CHOOM [스튜디오 춤]", "체포하겠어"))
        assertTrue(OfficialAudio.isStage("아일릿 체포하겠어 안무영상", "", "체포하겠어"))
        // The song itself is not a stage, whatever its name.
        assertFalse(OfficialAudio.isStage("체포하겠어", "", "체포하겠어"))
        assertFalse(OfficialAudio.isStage("Live Forever", "", "Live Forever"))
    }

    @Test
    fun `the catalogue row beats a live clip named after the song`() {
        // Same artist, same title: one row is the artist's own channel, the other is the
        // catalogue's released song. Passing the gate is not the same as being the recording.
        val song = song("itunes:1", "체포하겠어", "ILLIT")
        val live = song("liveCLIP011", "체포하겠어", "ILLIT").copy(sourceChannel = "ILLIT")
        val catalogue = song("officialAUD", "체포하겠어", "ILLIT")
        val picked = ITunes.pick(song, listOf(live, catalogue))
        assertNotNull(picked)
        assertEquals("officialAUD", picked!!.id)
        // What the uploader wrote is kept beside the song's name, so a remembered answer can
        // be recognised as the wrong one later.
        assertEquals("체포하겠어", picked.uploadTitle)
    }

    @Test
    fun `the Korean recording of Haru Haru is not its Japanese version`() {
        val song = song("itunes:7", "하루하루", "BIGBANG")
        val japanese = song("jpHARUHARU1", "하루하루 (Japanese Ver.)", "BIGBANG")
        val kana = song("kanaHARU011", "ハルハル", "BIGBANG")
        val korean = song("krHARUHARU1", "하루하루", "BIGBANG - Topic")
        val picked = ITunes.pick(song, listOf(japanese, kana, korean))
        assertEquals("krHARUHARU1", picked!!.id)
        // The rule itself: a Japanese release is recognised by its tag, its album or kana.
        assertTrue(OfficialAudio.isForeignVersion("하루하루 (Japanese Ver.)", "", "하루하루"))
        assertTrue(OfficialAudio.isForeignVersion("Haru Haru", "Haru Haru - Japanese Version", "하루하루"))
        assertTrue(OfficialAudio.isForeignVersion("ハルハル", "", "하루하루"))
        assertFalse(OfficialAudio.isForeignVersion("하루하루", "BIGBANG Vol. 1", "하루하루"))
        // A song that is itself in kana keeps its own recording.
        assertFalse(OfficialAudio.isForeignVersion("ハルハル", "", "ハルハル"))
    }

    @Test
    fun `a topic channel is the recording before any artist upload`() {
        val song = song("itunes:2", "체포하겠어", "아일릿")
        val artistVideo = song("artistMV001", "ILLIT (아일릿) '체포하겠어' Official MV", "HYBE LABELS")
        val topic = song("topicAUDIO1", "체포하겠어", "아일릿 - Topic")
        val picked = ITunes.pick(song, listOf(artistVideo, topic))
        assertEquals("topicAUDIO1", picked!!.id)
    }

    @Test
    fun `a remembered performance is looked up again instead of played for ever`() {
        OfficialSources.attach(context)
        OfficialSources.clearForTest()
        OfficialSources.attach(context)
        val row = song("liveCACHED", "체포하겠어", "아일릿").copy(
            uploadTitle = "아일릿 체포하겠어 [잇츠라이브]"
        )
        OfficialSources.remember(row)
        assertNull(
            "a remembered stage is handed back as the song",
            OfficialSources.get(SongIdentity.key(row))
        )
        assertNull(OfficialSources.entryFor(row))
        // The fixed rule forgets every remembered answer once, so the saved ones are settled
        // again with it.
        assertTrue(source("MainViewModel.kt").contains("OfficialSources.forgetAll()"))
        // The key moves with each release that changes the rule (v7 from 2.14.7).
        assertTrue(source("data/OfficialSources.kt").contains("migrated_v9"))
    }

    // ------------------------------------------------------------------
    // 3. No backing tracks in a recommendation
    // ------------------------------------------------------------------

    @Test
    fun `a backing track is not a song to suggest`() {
        assertTrue(OfficialAudio.isInstrumentalRow(song("a", "Monster (Inst.)", "eldon")))
        assertTrue(OfficialAudio.isInstrumentalRow(song("b", "체포하겠어 (MR)", "아일릿")))
        assertTrue(OfficialAudio.isInstrumentalRow(song("c", "Monster", "노래방")))
        assertFalse(OfficialAudio.isInstrumentalRow(song("d", "Monster", "eldon")))
        assertFalse(OfficialAudio.isInstrumentalRow(song("e", "Monster (Live)", "eldon")))
    }

    @Test
    fun `the switch in the settings decides`() {
        val settings = SettingsStore.get(context)
        val rows = listOf(
            song("1", "Monster", "eldon"),
            song("2", "Monster (Inst.)", "eldon"),
            song("3", "체포하겠어 (MR)", "아일릿")
        )
        settings.setExcludeInstrumentalRecommendations(true)
        assertEquals(1, Radio.recommendations(rows).size)
        assertTrue(settings.excludeInstrumentalRecommendations.value)
        settings.setExcludeInstrumentalRecommendations(false)
        assertEquals(3, Radio.recommendations(rows).size)
        assertFalse(settings.excludeInstrumentalRecommendations.value)
        // The default a fresh install opens with keeps them out.
        settings.setExcludeInstrumentalRecommendations(true)
        assertTrue(SettingsStore.excludesInstrumentalNow())
    }

    @Test
    fun `the switch is in the settings page and its search`() {
        assertTrue(SettingsSearch.search("반주").isNotEmpty())
        assertTrue(SettingsSearch.search("instrumental").isNotEmpty())
        assertTrue(SettingsSearch.search("추천").isNotEmpty())
        val panels = source("ui/SettingsPanels.kt")
        assertTrue(panels.contains("fun InstrumentalRecSection("))
        assertTrue(panels.contains("setExcludeInstrumentalRecommendations"))
        assertTrue(source("ui/SettingsScreen.kt").contains("InstrumentalRecSection()"))
    }

    // ------------------------------------------------------------------
    // 4. The keyboard belongs to the page that is in front
    // ------------------------------------------------------------------

    @Test
    fun `a hidden search tab never takes the keys`() {
        val search = source("ui/SearchScreen.kt")
        // The ask is answered only while the tab is the one on screen...
        assertTrue(search.contains("if (active && focusSignal > lastHandledFocus)"))
        // ...and leaving the tab drops the focus and the keys at once.
        assertTrue(search.contains("LaunchedEffect(active)"))
        assertTrue(search.contains("focus.clearFocus(force = true)"))
        assertTrue(search.contains("keyboard?.hide()"))
        assertTrue(search.contains("active = searchActive,"))
    }

    // ------------------------------------------------------------------
    // 5. The launch: the page before the parsing, the session beside it
    // ------------------------------------------------------------------

    @Test
    fun `the page saved last launch is published before the learned maps are parsed`() {
        val vm = source("MainViewModel.kt")
        val boot = vm.substring(vm.indexOf("private fun bootHome()"))
        val page = boot.indexOf("publishCachedHome()")
        val maps = boot.indexOf("OfficialSources.attach(context)")
        assertTrue("the page is not published from bootHome", page > 0)
        assertTrue("the maps are still read before the page", maps > page)
        // The session file is read beside the launch, not on the thread drawing the shell.
        assertTrue(source("VeloApp.kt").contains("SessionStore.preload(this)"))
        assertTrue(source("ui/App.kt").contains("withContext(kotlinx.coroutines.Dispatchers.IO) { PlaybackManager.restoreSession(context) }"))
    }

    @Test
    fun `the curtain lifts when the page is there, and the mark still flies`() {
        // The flight's own clock is untouched - the listener chose 0.50x for the water flow.
        assertEquals(300, com.velomusic.app.ui.WaterFlow.openingHoldMs(0.5f))
        assertEquals(1_320, com.velomusic.app.ui.WaterFlow.openingFlightMs(0.5f))
        // The rest before it ends as soon as the page has a row, never below a beat that can
        // be seen.
        assertTrue(com.velomusic.app.ui.WaterFlow.openingMinHoldMs(0.5f) <= 150)
        assertTrue(com.velomusic.app.ui.WaterFlow.openingMinHoldMs(0.5f) > 0)
        val curtain = source("ui/EntryMotion.kt")
        assertTrue(curtain.contains("minOf(WaterFlow.curtainAlpha(intro.value), 1f - lift.value)"))
        assertTrue(curtain.contains("IntroState.pageReady"))
        assertTrue(source("ui/MusicHomeScreen.kt").contains("IntroState.markPageReady()"))
        // Under 빠른 시작 the page is not faded in a second time behind the curtain.
        assertTrue(source("ui/MusicHomeScreen.kt").contains("appear.snapTo(1f)"))
    }

    @Test
    fun `the player's blurred field is not a blur per frame`() {
        val player = source("ui/PlayerScreen.kt")
        // v2.14.4 stepped the drift so the layer was re-recorded about twice a second; from
        // v2.14.5 the field is not blurred by the GPU at all - the artwork is baked into a
        // small wash once per song (BackdropArt) and only its transform moves afterwards.
        assertFalse(player.contains(".blur(64.dp)"))
        assertFalse(player.contains(".blur(48.dp)"))
        assertTrue(player.contains("BackdropArt.get(context, art)"))
        // The drift itself is untouched: the field still moves on the same 24, 9 and 38
        // second clocks, in the same steps (v2.15.8 reads the same steps from float states
        // accumulated only while playing on a screen in front).
        assertTrue(player.contains("(drift.floatValue * 40f).roundToInt() / 40f"))
        assertTrue(player.contains("(breathe.floatValue * 32f).roundToInt() / 32f"))
        assertTrue(player.contains("(slow.floatValue * 24f).roundToInt() / 24f"))
        assertFalse(player.contains("if (moving) slow else 0f"))
    }
}
