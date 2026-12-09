package com.velomusic.app

import android.content.Context
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.ArtistHit
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.FlowPace
import com.velomusic.app.data.HomeCache
import com.velomusic.app.data.HomeMerge
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SearchArrangement
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.ArtworkCache
import com.velomusic.app.player.EarlyStop
import com.velomusic.app.ui.WaterFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * v2.8.0: the crash that closed the app on a transport key, the cover that never reached the
 * Now Bar, the song that advanced before it ended, the home that opened as a spinner, the
 * opening's own clock, the collapse's two flashes, and the search results' artist row.
 *
 * Each test names the thing the listener reported and checks the rule that answers it, so a
 * later change that breaks the rule fails here instead of on the phone.
 */
@RunWith(RobolectricTestRunner::class)
class V280Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun track(id: String, title: String, artist: String = "가수") = Track(
        id = id,
        title = title,
        artist = artist,
        kind = TrackKind.MUSIC,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    )

    // ------------------------------------------------------------------
    // 1. The crash: no animation may run in a scope of its own making
    // ------------------------------------------------------------------

    /**
     * A `CoroutineScope(Dispatchers.Main)` carries no `MonotonicFrameClock`, and any
     * `Animatable.animateTo` launched inside one throws
     * `IllegalStateException: A MonotonicFrameClock is not available in this CoroutineContext`.
     * That is exactly the crash the listener hit when pressing pause or tapping the folded
     * player (the ring clock lived in such a scope). Every animation in the UI is now run by
     * the composition's own effect, so no file may both build a scope and animate in it.
     */
    @Test
    fun noUiFileAnimatesInAScopeOfItsOwn() {
        val dir = sequenceOf(
            File("src/main/java/com/velomusic/app/ui"),
            File("app/src/main/java/com/velomusic/app/ui")
        ).firstOrNull { it.isDirectory }
        assertNotNull("ui sources not found", dir)
        val offenders = ArrayList<String>()
        dir!!.listFiles { f -> f.extension == "kt" }.orEmpty().forEach { file ->
            val text = file.readText()
            val createsScope = text.contains("CoroutineScope(") && !text.contains("rememberCoroutineScope")
            val animates = text.contains(".animateTo(")
            if (createsScope && animates) offenders.add(file.name)
        }
        assertTrue("animations in an ad-hoc scope: $offenders", offenders.isEmpty())
    }

    // ------------------------------------------------------------------
    // 2. The cover on the notification and the Now Bar
    // ------------------------------------------------------------------

    @Test
    fun aCoverIsScaledForTheSessionInsteadOfSentWhole() {
        // A 2400px cover with a lot of detail: the session must not be handed the poster.
        val poster = Bitmap.createBitmap(2400, 2400, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(20, 30, 40))
        }
        val raw = ByteArrayOutputStream().also { poster.compress(Bitmap.CompressFormat.PNG, 100, it) }
            .toByteArray()
        val sized = ArtworkCache.sessionSized(raw)
        assertNotNull(sized)
        val decoded = android.graphics.BitmapFactory.decodeByteArray(sized, 0, sized!!.size)
        assertNotNull(decoded)
        assertTrue("side ${decoded.width}", decoded.width <= ArtworkCache.SESSION_SIDE)
        assertTrue("side ${decoded.height}", decoded.height <= ArtworkCache.SESSION_SIDE)
        // Square, so One UI's notification background is not stretched from a letterbox.
        assertEquals(decoded.width, decoded.height)
        assertTrue("bytes ${sized.size}", sized.size <= 300 * 1024)
    }

    @Test
    fun theSampleSizeHalvesUntilItFits() {
        assertEquals(1, ArtworkCache.sampleSize(1024, 1024, 1024))
        assertEquals(2, ArtworkCache.sampleSize(2400, 2400, 1024))
        assertEquals(4, ArtworkCache.sampleSize(4000, 4000, 700))
        // A picture smaller than the target is never upsampled by the decoder.
        assertEquals(1, ArtworkCache.sampleSize(300, 300, 1024))
    }

    // ------------------------------------------------------------------
    // 3. A song that stops early is not a song that ended
    // ------------------------------------------------------------------

    @Test
    fun aStreamThatStopsBeforeTheEndIsRecovered() {
        assertTrue(EarlyStop.cutShort(60_000, 240_000))
        assertTrue(EarlyStop.cutShort(0, 200_000))
        // The last seconds are the song's own end.
        assertFalse(EarlyStop.cutShort(239_000, 240_000))
        assertFalse(EarlyStop.cutShort(236_500, 240_000))
        // A long track may lose up to six per cent and still be over.
        assertFalse(EarlyStop.cutShort(1_790_000, 1_800_000))
        assertTrue(EarlyStop.cutShort(1_500_000, 1_800_000))
        // An unknown length is not evidence of anything.
        assertFalse(EarlyStop.cutShort(10_000, -9223372036854775807L))
        assertFalse(EarlyStop.cutShort(10_000, 0))
    }

    // ------------------------------------------------------------------
    // 4. The home: cached, merged, never emptied
    // ------------------------------------------------------------------

    @Test
    fun aShortAnswerNeverTakesAShelfAway() {
        val cached = listOf(
            MusicSection("빠르게 선택", tracks = listOf(track("a", "첫 곡"), track("b", "둘째 곡"))),
            MusicSection("지금 인기", tracks = listOf(track("c", "셋째 곡"))),
            MusicSection(
                "큐레이션 플레이리스트",
                cards = listOf(BrowseCard("pl1", "리스트", "설명", null, "playlist"))
            )
        )
        // The network answered with one shelf and nothing for the others.
        val fresh = listOf(MusicSection("지금 인기", tracks = listOf(track("d", "새 곡"))))
        val merged = HomeMerge.merge(cached, fresh)
        val titles = merged.map { it.title }
        assertTrue(titles.contains("빠르게 선택"))
        assertTrue(titles.contains("큐레이션 플레이리스트"))
        // The shelf the answer did name uses the answer's rows.
        assertEquals("새 곡", merged.first { it.title == "지금 인기" }.tracks.first().title)
        // And the row a fresh home starts from is first.
        assertEquals("빠르게 선택", titles.first())
    }

    @Test
    fun anEmptyShelfKeepsWhatItHad() {
        val cached = listOf(MusicSection("빠르게 선택", tracks = listOf(track("a", "첫 곡"))))
        val fresh = listOf(MusicSection("빠르게 선택"), MusicSection("팝 믹스", tracks = listOf(track("b", "둘째 곡"))))
        val merged = HomeMerge.merge(cached, fresh)
        assertEquals(1, merged.first { it.title == "빠르게 선택" }.tracks.size)
        assertEquals("빠르게 선택", merged.first().title)
    }

    @Test
    fun theHomeCacheSurvivesARestart() {
        HomeCache.clear(context)
        val sections = listOf(
            MusicSection("빠르게 선택", tracks = listOf(track("a", "첫 곡", "아이유"))),
            MusicSection(
                "큐레이션 플레이리스트",
                cards = listOf(BrowseCard("pl1", "리스트", "설명", "https://x/y.jpg", "playlist"))
            )
        )
        HomeCache.save(context, sections)
        val read = HomeCache.load(context)
        assertEquals(2, read.size)
        assertEquals("빠르게 선택", read[0].title)
        assertEquals("첫 곡", read[0].tracks.first().title)
        assertEquals("아이유", read[0].tracks.first().artist)
        assertEquals("pl1", read[1].cards.first().id)
        assertEquals("https://x/y.jpg", read[1].cards.first().thumbnail)
        HomeCache.clear(context)
    }

    // ------------------------------------------------------------------
    // 5. The opening's own clock
    // ------------------------------------------------------------------

    @Test
    fun theOpeningOpensAtHalfSpeedAndThePlayerDoesNot() {
        assertEquals(0.5f, FlowPace.INTRO_DEFAULT, 0.0001f)
        // 0.50x is twice the measured flight; the player's own pace is untouched by it.
        assertEquals((WaterFlow.OPENING_FLIGHT_MS / 0.5f).toInt(), WaterFlow.openingFlightMs(FlowPace.INTRO_DEFAULT))
        assertEquals(WaterFlow.OPENING_FLIGHT_MS, WaterFlow.openingFlightMs(FlowPace.NORMAL))
        assertEquals(WaterFlow.PLAYER_STIFFNESS, WaterFlow.playerStiffness(FlowPace.NORMAL), 0.0001f)
    }

    @Test
    fun theIntroSpeedDefaultsToHalfAndIsRemembered() {
        SettingsStore.resetForTest()
        context.getSharedPreferences("velo_settings", Context.MODE_PRIVATE).edit().clear().commit()
        val settings = SettingsStore.get(context)
        assertEquals(FlowPace.INTRO_DEFAULT, settings.introSpeedValue, 0.0001f)
        settings.setIntroSpeed(1.35f)
        assertEquals(1.35f, settings.introSpeedValue, 0.0001f)
        // Put on the slider's own grid, like every other pace.
        settings.setIntroSpeed(1.3499999f)
        assertEquals("1.35x", FlowPace.scale(settings.introSpeedValue))
        // A fresh store reads the saved value, not the default.
        SettingsStore.resetForTest()
        assertEquals(1.35f, SettingsStore.get(context).introSpeedValue, 0.0001f)
    }

    // ------------------------------------------------------------------
    // 6. The collapse's colour, over the whole move
    // ------------------------------------------------------------------

    @Test
    fun thePlayerSurfaceChangesOverTheWholeCollapse() {
        // 0 is the bar, 1 is the player. Half a move is half the colour - not a step at the
        // end, which is what the listener saw as the page turning white all at once.
        assertEquals(0f, WaterFlow.playerSurfaceBlend(0f), 0.001f)
        assertEquals(1f, WaterFlow.playerSurfaceBlend(1f), 0.001f)
        val quarter = WaterFlow.playerSurfaceBlend(0.25f)
        val half = WaterFlow.playerSurfaceBlend(0.5f)
        val threeQuarters = WaterFlow.playerSurfaceBlend(0.75f)
        assertTrue(quarter in 0.05f..0.40f)
        assertTrue(half > quarter && half < threeQuarters)
        assertEquals(0.5f, half, 0.02f)
    }

    // ------------------------------------------------------------------
    // 7. The search results' artists
    // ------------------------------------------------------------------

    @Test
    fun theArtistRowIsNeverEmptyWhenTheSongsNameOne() {
        val songs = listOf(
            track("a", "밤편지", "아이유"),
            track("b", "팔레트", "아이유"),
            track("c", "Dynamite", "방탄소년단")
        )
        val fromTracks = SearchArrangement.artists(emptyList(), songs)
        assertEquals(listOf("아이유", "방탄소년단"), fromTracks.map { it.name })
        assertNotNull(fromTracks.first().thumbnail)
        // The catalogue's own portraits come first, and a name is never listed twice.
        val hits = listOf(ArtistHit("ar1", "방탄소년단", "https://x/bts.jpg"))
        val withHits = SearchArrangement.artists(hits, songs)
        assertEquals("방탄소년단", withHits.first().name)
        assertEquals("https://x/bts.jpg", withHits.first().thumbnail)
        assertEquals(listOf("방탄소년단", "아이유"), withHits.map { it.name })
    }

    @Test
    fun theExactResultIsFoundForTheWordsTyped() {
        val songs = listOf(track("a", "밤편지 (Live)"), track("b", "밤편지"))
        assertEquals("b", SearchArrangement.exact(songs, "밤 편지")?.id)
        assertEquals(null, SearchArrangement.exact(songs, "  "))
        assertEquals(null, SearchArrangement.exact(songs, "없는 곡"))
    }

    @Test
    fun theResultsPageStaysTheResultsPage() {
        assertTrue(SearchArrangement.showsResults(submitted = true, query = "아이유", ready = true))
        assertFalse(SearchArrangement.showsResults(submitted = false, query = "아이유", ready = true))
        assertFalse(SearchArrangement.showsResults(submitted = true, query = "", ready = true))
        assertFalse(SearchArrangement.showsResults(submitted = true, query = "아이유", ready = false))
    }

    // ------------------------------------------------------------------
    // 8. The original recording, not its Japanese release
    // ------------------------------------------------------------------

    @Test
    fun aJapaneseVersionIsNotTheKoreanSong() {
        assertTrue(OfficialAudio.isLocalized("BAD (Japanese Ver.)", "BAD"))
        assertTrue(OfficialAudio.isLocalized("BAD - Japanese version", "BAD"))
        assertTrue(OfficialAudio.isLocalized("BAD 日本語版", "BAD"))
        assertTrue(OfficialAudio.isLocalized("BAD 일본어버전", "BAD"))
        assertFalse(OfficialAudio.isLocalized("BAD", "BAD"))
        assertFalse(OfficialAudio.isLocalized("BAD (Official Audio)", "BAD"))
        // A song actually named with the word keeps its own recording.
        assertFalse(OfficialAudio.isLocalized("Japanese", "Japanese"))
    }

    @Test
    fun theJapaneseUploadNeverWinsTheMatch() {
        val song = track("", "BAD", "ATEEZ").copy(match = "BAD ATEEZ")
        val japanese = track("aaaaaaaaaaa", "BAD (Japanese Ver.)", "ATEEZ - Topic").copy(
            sourceChannel = "ATEEZ - Topic",
            durationSec = song.durationSec
        )
        val korean = track("bbbbbbbbbbb", "BAD", "ATEEZ - Topic").copy(
            sourceChannel = "ATEEZ - Topic",
            durationSec = song.durationSec
        )
        val picked = ITunes.pick(song, listOf(japanese, korean))
        assertEquals("bbbbbbbbbbb", picked?.id)
        // Even when the translation is the only answer, it is not played.
        assertEquals(null, ITunes.pick(song, listOf(japanese)))
    }

    @Test
    fun theSearchShowsTheOriginalBeforeItsTranslation() {
        val korean = track("aaaaaaaaaaa", "BAD", "ATEEZ")
        val japanese = track("bbbbbbbbbbb", "BAD (Japanese Ver.)", "ATEEZ")
        val rows = OfficialAudio.preferOriginal(listOf(japanese, korean))
        assertEquals(listOf("aaaaaaaaaaa"), rows.map { it.id })
        // A translation with no original beside it stays: it is the only answer there is.
        assertEquals(
            listOf("bbbbbbbbbbb"),
            OfficialAudio.preferOriginal(listOf(japanese)).map { it.id }
        )
    }

    @Test
    fun aTranslationIsNeverRememberedAsTheSongsRecording() {
        OfficialSources.clearForTest()
        val japanese = track("bbbbbbbbbbb", "BAD (Japanese Ver.)", "ATEEZ")
        OfficialSources.remember(japanese)
        assertEquals(0, OfficialSources.size())
        val korean = track("aaaaaaaaaaa", "BAD", "ATEEZ")
        OfficialSources.remember(korean)
        assertEquals("aaaaaaaaaaa", OfficialSources.entryFor(korean)?.videoId)
        OfficialSources.clearForTest()
    }
}
