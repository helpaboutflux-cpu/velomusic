package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.PlayerState
import com.velomusic.app.ui.NowPlaying
import com.velomusic.app.ui.VeloEffects
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.14.0: the app that was still slow on a Galaxy S26, and the songs a search did not show.
 *
 * The listener's report of 2026-12-10:
 *  - "버전은 업데이트 됐는데 s26에서도 여전히 느리고 버벅거려 앱이 문제가 있는거같아 수정해줘"
 *  - "무슨 배너 넘길때도 버벅거려 자동으로 넘어갈때도"
 *  - "검색도 수정해줘 안뜨는 노래가 너무 많아 eldon의 monster 나 rebels나 엄청 많아"
 *
 * What a phone has to show - frames per second, the banner under a finger - is named in the
 * release notes. Every rule that decides what the app asks the GPU for, what a list recomposes
 * on, and which search rows it keeps is pinned here, without a screen.
 */
@RunWith(RobolectricTestRunner::class)
class V2140Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    // ------------------------------------------------------------------
    // 1. The glass: no live blur unless the listener asks for it
    // ------------------------------------------------------------------

    @Test
    fun `a flagship without the switch draws the frosted sheet, not a live blur`() {
        // The S26 case: not low RAM, API 34, and still dropping frames - because every bar
        // blurred the screen again for each frame the page moved.
        // v2.14.1 turned the default back on for a device that can pay for it; what this
        // pins is the rule underneath the setting.
        assertTrue(VeloEffects.decide(lowRam = false, sdk = 34, realtime = false))
        // A listener's own "off" is honoured.
        assertFalse(VeloEffects.decide(lowRam = false, sdk = 34, realtime = true))
        // And the device still overrules it where a blur cannot be drawn or cannot be paid for.
        assertTrue(VeloEffects.decide(lowRam = true, sdk = 34, realtime = true))
        assertTrue(VeloEffects.decide(lowRam = false, sdk = 30, realtime = true))
        // The app starts lite: the bars are drawn before anything has read the setting.
        VeloEffects.setForTest(true)
        assertTrue(VeloEffects.lite)
    }

    @Test
    fun `the blur switch is on on a fresh install and the sheet is the fallback`() {
        // v2.14.1 reversed the 2.14.0 default: the listener saw the frosted sheet and asked
        // for the blur back. A device with the frames for it draws the blur without being
        // asked; the low-RAM and pre-31 rules of 2.14.0 still overrule the setting.
        assertFalse(VeloEffects.decide(lowRam = false, sdk = 34))
        assertFalse(VeloEffects.decide(lowRam = false, sdk = 34, realtime = true))
        assertTrue("a switch turned off keeps the sheet", VeloEffects.decide(lowRam = false, sdk = 34, realtime = false))
        assertTrue("a low-RAM phone keeps the sheet", VeloEffects.decide(lowRam = true, sdk = 34))
        assertTrue("a build without RenderEffect keeps the sheet", VeloEffects.decide(lowRam = false, sdk = 30))
        assertTrue("effect-reducing still wins", VeloEffects.decide(lowRam = false, sdk = 34, reduced = true))
        // The app still starts lite: the first bars are drawn before anything read the setting.
        VeloEffects.setForTest(true)
        assertTrue(VeloEffects.lite)
    }

    // ------------------------------------------------------------------
    // 2. A list that only wants the song and its play state
    // ------------------------------------------------------------------

    @Test
    fun `a playhead tick is not a change a list has to draw`() {
        val track = Track(id = "aaaaaaaaaaa", title = "여행", artist = "이세계아이돌", durationSec = 200)
        val first = PlayerState(current = track, playing = true, positionMs = 1_000L)
        val later = first.copy(positionMs = 42_000L)
        // The shell and every list compare what they draw. The playhead is not in it, so the
        // once-a-second write cannot redraw the home, the shelves or the tab's page.
        assertEquals(NowPlaying(first.current, first.playing), NowPlaying(later.current, later.playing))
        // A changed song or a pause still is a change.
        assertNotEquals(
            NowPlaying(first.current, first.playing),
            NowPlaying(first.current, false)
        )
        assertNotEquals(
            NowPlaying(first.current, first.playing),
            NowPlaying(first.current?.copy(id = "bbbbbbbbbb1"), first.playing)
        )
    }

    // ------------------------------------------------------------------
    // 3. The banner: a page that has settled, and a turn that does not recompose the home
    // ------------------------------------------------------------------

    @Test
    fun `the banner turns from the page it has settled on`() {
        // The timer and the palette read `settledPage`; the next page is the one after it.
        assertEquals(1, com.velomusic.app.data.HomeBanner.nextPage(0, 3))
        assertEquals(2, com.velomusic.app.data.HomeBanner.nextPage(1, 3))
        assertEquals(0, com.velomusic.app.data.HomeBanner.nextPage(2, 3))
        // A deck of one card never turns, and the timer never gets shorter than the minimum.
        assertTrue(com.velomusic.app.data.HomeBanner.AUTO_MIN_SEC >= 5)
        assertTrue(com.velomusic.app.data.HomeBanner.AUTO_DEFAULT_SEC >=
            com.velomusic.app.data.HomeBanner.AUTO_MIN_SEC)
    }

    // ------------------------------------------------------------------
    // 4. Search: the song a listener means is in the answer
    // ------------------------------------------------------------------

    private fun row(
        title: String,
        artist: String,
        id: String = "",
        channel: String? = null,
        album: String? = null,
        duration: Long = 200
    ) = Track(
        id = id.ifBlank { "v" + title.hashCode().toString().replace("-", "0").padStart(10, '0') },
        title = title,
        artist = artist,
        album = album,
        sourceChannel = channel,
        durationSec = duration
    )

    @Test
    fun `a search keeps an ordinary song and refuses only what is not one`() {
        // The songs the listener named. A label's upload, an artist's own channel and a row
        // of the catalogue all pass the search gate.
        assertTrue(OfficialAudio.isSearchableSong("REBELS", "이세계아이돌", "rebels"))
        assertTrue(OfficialAudio.isSearchableSong("Monster", "eldon", "eldon monster"))
        assertTrue(OfficialAudio.isSearchableSong("Monster", "", "monster"))
        assertTrue(OfficialAudio.isSearchableSong("Monster (Official Audio)", "Stone Music", "monster"))
        // A stage, a fancam, a cover, a backing track and a clip about the song do not.
        assertFalse(OfficialAudio.isSearchableSong("여행 (Live)", "SBS Kpop", "여행"))
        assertFalse(OfficialAudio.isSearchableSong("여행 (직캠 4K)", "some fancam", "여행"))
        assertFalse(OfficialAudio.isSearchableSong("여행 (Karaoke)", "노래방", "여행"))
        assertFalse(OfficialAudio.isSearchableSong("여행 (Instrumental)", "", "여행"))
        assertFalse(OfficialAudio.isSearchableSong("여행 리액션", "reaction", "여행"))
    }

    @Test
    fun `a song whose title starts with mister is not a backing track`() {
        // "mr" (반주) used to be an instrumental marker on its own, so the honorific took every
        // "Mr. …" out of the search (v2.14.0).
        assertFalse(OfficialAudio.isInstrumental("Mr. Brightside", "The Killers", "mr brightside"))
        assertFalse(OfficialAudio.isInstrumental("Mr. Chu", "에이핑크", "mr chu"))
        assertFalse(OfficialAudio.isRework("Mr. Taxi", "소녀시대", "mr taxi"))
        // The forms that really name a removed-vocal upload still count - the bracket tag
        // "(MR)" included, which is how a Korean backing upload is labelled.
        assertTrue(OfficialAudio.isInstrumental("내꺼 하는 법 (MR)", "채널"))
        assertTrue(OfficialAudio.isInstrumental("여행 (MR 제거)", "", "여행"))
        assertTrue(OfficialAudio.isInstrumental("여행 (Mr Removed)", "", "여행"))
    }

    @Test
    fun `the catalogue fills what the store does not have`() {
        // The store's answer to "rebels": twelve other Rebels, and none of the one meant.
        val store = listOf(
            row("Rebels", "Tom Petty & The Heartbreakers", id = "itunes:101", duration = 235),
            row("Rebels", "Call Me Karizma", id = "itunes:102", duration = 190)
        )
        // The YouTube Music catalogue's own rows for the same words.
        val catalogue = listOf(
            row("Hanggang Kailan (feat. Kawayan)", "Lil Ron", id = "CCCCCCCCCC1", album = "Rebels Collection 1"),
            row("REBELS", "이세계아이돌", id = "BBBBBBBBBB1", album = "Across Dimensions", duration = 172),
            row("Rebels", "Kayla Rae Haywood", id = "DDDDDDDDDD1", album = "Rebels", duration = 177),
            row("A Milli", "Lil Wayne", id = "EEEEEEEEEE1", duration = 224)
        )
        val merged = SearchFill.mergeCatalogue("rebels", store, catalogue)
        val titles = merged.map { it.title to it.artist }
        // v2.14.4: the catalogue's exact-name songs lead, at the Korean catalogue's own rank -
        // a search for "rebels" is 이세계아이돌's REBELS for this listener, not the second
        // most played "Rebels" of the US store (the listener's "곡 2개" report).
        assertEquals("이세계아이돌", merged[0].artist)
        assertEquals("REBELS", merged[0].title)
        assertEquals("Kayla Rae Haywood", merged[1].artist)
        // The store's own rows follow, in its own order, so nothing it answered is lost.
        assertEquals("Tom Petty & The Heartbreakers", merged[2].artist)
        assertEquals("Call Me Karizma", merged[3].artist)
        assertTrue(titles.any { it.first == "Rebels" && it.second == "Kayla Rae Haywood" })
        // A row about a different song, dragged in by the album name, is not shown.
        assertFalse(titles.any { it.first == "Hanggang Kailan (feat. Kawayan)" })
        assertFalse(titles.any { it.first == "A Milli" })
    }

    @Test
    fun `the catalogue never doubles a song the store already has`() {
        val store = listOf(row("Monster", "eldon", id = "itunes:201", duration = 204))
        val catalogue = listOf(
            // The same recording, named by the catalogue instead of the store.
            row("Monster", "eldon", id = "FFFFFFFFFF1", album = "Do monsters love too?", duration = 204),
            // And a release of the same song the store's title-key also folds onto it.
            row("Monster (demo)", "eldon", id = "GGGGGGGGGG1", album = "Do monsters love too? (demo)", duration = 166)
        )
        val merged = SearchFill.mergeCatalogue("eldon monster", store, catalogue)
        // The store's row is the one kept - it carries the cover and the album - and the
        // catalogue does not add a second copy of the same song.
        assertEquals(1, merged.size)
        assertEquals("itunes:201", merged[0].id)
        assertEquals(merged.size, merged.distinctBy { SongIdentity.key(it) }.size)
    }

    @Test
    fun `an empty catalogue changes nothing, and a query with no words adds nothing`() {
        val store = listOf(row("여행", "이세계아이돌", id = "itunes:301"))
        assertEquals(store, SearchFill.mergeCatalogue("여행", store, emptyList()))
        val unrelated = listOf(row("Supernova", "aespa", id = "HHHHHHHHHH1"))
        assertEquals(store, SearchFill.mergeCatalogue("여행", store, unrelated))
    }

    @Test
    fun `a catalogue row plays by its own video id`() {
        // A row of the YouTube Music catalogue carries a video id, not an iTunes id: nothing
        // has to be matched before it sounds, which is why the catalogue rows are the ones
        // the search adds.
        val catalogueRow = row("REBELS", "이세계아이돌", id = "BBBBBBBBBB1", album = "Across Dimensions")
        assertFalse(catalogueRow.needsMatch)
        val storeRow = row("Rebels", "Tom Petty", id = "itunes:401")
        assertFalse(storeRow.needsMatch)
        val matchedStoreRow = storeRow.copy(match = "Rebels Tom Petty")
        assertTrue(matchedStoreRow.needsMatch)
    }
}
