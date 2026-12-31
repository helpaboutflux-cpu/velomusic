package com.velomusic.app

import com.velomusic.app.data.Blocklist
import com.velomusic.app.data.SearchSuggest
import com.velomusic.app.data.Track
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.ui.MorphSpec
import com.velomusic.app.ui.WaterFlow
import com.velomusic.app.ui.WfRect
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What 2.5.0 holds without a screen.
 *
 * The decisions and the arithmetic of this update:
 *
 *  - the words and the keys of the player travel on one clock, and the last frame of a
 *    collapse is exactly the mini player's own rectangle;
 *  - a row the app renamed still carries its original title, and the lyric databases are
 *    asked for it;
 *  - "추천 안 함" is a preference of the account, so both phones end up with the same list;
 *  - a mistyped word is corrected against the words the app knows, and the suggestions
 *    that go with it are real ones.
 */
class V250Test {

    // ---- the collapse lands on the bar ---------------------------------------------

    private val miniCover = WfRect.of(left = 38f, top = 2100f, width = 44f, height = 44f)
    private val fullCover = WfRect.of(left = 60f, top = 220f, width = 900f, height = 900f)

    @Test
    fun theCoverIsTheBarTileAtZeroAndThePageSquareAtOne() {
        val atBar = MorphSpec.coverRect(miniCover, fullCover, 0f)
        assertEquals(miniCover.left, atBar.left, 0.001f)
        assertEquals(miniCover.top, atBar.top, 0.001f)
        assertEquals(miniCover.width, atBar.width, 0.001f)

        val atPage = MorphSpec.coverRect(miniCover, fullCover, 1f)
        assertEquals(fullCover.left, atPage.left, 0.001f)
        assertEquals(fullCover.top, atPage.top, 0.001f)
        assertEquals(fullCover.width, atPage.width, 0.001f)
    }

    @Test
    fun thePartsHoldThePageThenTravelAndLandInTheBar() {
        // The page's place until the page has faded, the bar's own place at the end.
        assertEquals(0f, WaterFlow.partTravel(0f), 0.0001f)
        assertEquals(1f, WaterFlow.partTravel(1f), 0.0001f)
        assertTrue("the words have not moved while the page is whole", WaterFlow.partTravel(0.9f) > 0.9f)
        assertTrue(WaterFlow.partTravel(0.62f) > 0.5f)
        // Monotonic: no frame of the move goes backwards.
        var last = -1f
        for (i in 0..100) {
            val value = WaterFlow.partTravel(i / 100f)
            assertTrue(value >= last)
            last = value
        }
    }

    @Test
    fun theControlsHandOverWithoutBeingDraggedToTheBar() {
        // v2.6.0: the page's own controls fade out early in a collapse, and the bar's own
        // row is drawn in over the last stretch. Nothing is stretched from one layout to
        // the other, which is what made the old hand-over look broken.
        // v2.15.26: the page's own controls come in over 0.25 -> 0.60 and the bar's own row
        // is gone by 0.10 - the two windows never overlap.
        assertEquals(0f, WaterFlow.fullLayerAlpha(0.25f), 0.001f)
        assertTrue(WaterFlow.fullLayerAlpha(0.60f) > 0.99f)
        assertTrue(WaterFlow.miniRowAlpha(0.02f) in 0.8f..0.95f)
        assertTrue(WaterFlow.miniRowAlpha(0.05f) in 0.4f..0.6f)
        assertEquals(0f, WaterFlow.miniRowAlpha(0.10f), 0.001f)
        assertEquals(0f, WaterFlow.miniRowAlpha(0.45f), 0.001f)
        assertEquals(1f, WaterFlow.miniRowAlpha(0f), 0.02f)
        // No jump in either curve.
        var previous = WaterFlow.miniRowAlpha(0f)
        for (i in 1..200) {
            val value = WaterFlow.miniRowAlpha(i / 200f)
            assertTrue("a step of ${value - previous} at $i", kotlin.math.abs(value - previous) < 0.08f)
            previous = value
        }
    }

    @Test
    fun aDarkPlayerOverALightAppTurnsLightAsItLands() {
        // The card's own fill: the app's light surface at the bar (0) and the player's base
        // by the time the page has landed (1) (v2.8.0).
        //
        // Until v2.7.0 the two ends were the other way round - the landing card drew the
        // *player's* base and switched to the bar's colour only in the last frames - which
        // is the colour the listener saw "탁" change as the page came down. The blend now
        // runs across the whole move, so the collapse dissolves instead of cutting.
        assertEquals(0f, WaterFlow.playerSurfaceBlend(0f), 0.001f)
        assertEquals(1f, WaterFlow.playerSurfaceBlend(1f), 0.001f)
        assertTrue(WaterFlow.playerSurfaceBlend(0.95f) > 0.95f)
        assertTrue(WaterFlow.playerSurfaceBlend(0.5f) in 0.35f..0.65f)
        var previous = WaterFlow.playerSurfaceBlend(0f)
        for (i in 1..200) {
            val value = WaterFlow.playerSurfaceBlend(i / 200f)
            assertTrue(value >= previous - 0.001f)
            previous = value
        }
    }

    @Test
    fun theFlyingWordsLandExactlyOnTheBarsOwnWords() {
        val card = WfRect.of(14f, 2000f, 1000f, 62f)
        val mini = MorphSpec.miniParts(card, 1f)
        val full = MorphSpec.fullParts(1440f, 3120f, 4f, 90f, 900f, 120f)
        val text = MorphSpec.partRect(com.velomusic.app.ui.MorphPart.TEXT, mini, full, WaterFlow.partTravel(0f))
        assertNotNull(text)
        assertEquals(mini[com.velomusic.app.ui.MorphPart.TEXT]!!.left, text!!.left, 0.001f)
        assertEquals(mini[com.velomusic.app.ui.MorphPart.TEXT]!!.top, text.top, 0.001f)
        val play = MorphSpec.partRect(com.velomusic.app.ui.MorphPart.PLAY, mini, full, WaterFlow.partTravel(0f))
        assertEquals(mini[com.velomusic.app.ui.MorphPart.PLAY]!!.left, play!!.left, 0.001f)
    }

    @Test
    fun theLyricsHeaderArtSitsOnThePagesOwnMargin() {
        val rect = MorphSpec.lyricsArtRect(1080f, 60f, 2.75f)
        assertEquals(24f * 2.75f, rect.left, 0.01f)
        assertEquals(60f * 2.75f, rect.width, 0.01f)
    }

    // ---- the original title is still a key -----------------------------------------

    private fun renamed() = Track(
        id = "abcdefghijk",
        title = "고블린의 세계",
        artist = "이즈미",
        alias = "The Goblin's World 이즈미"
    )

    @Test
    fun aRenamedRowKeepsItsOriginalTitle() {
        val track = renamed()
        assertEquals("The Goblin's World", track.originalTitle)
        assertEquals("이즈미", track.originalArtist)
        val plain = Track(id = "abcdefghijk", title = "그대로", artist = "누군가")
        assertNull(plain.originalTitle)
    }

    @Test
    fun theLyricLookupOffersTheOriginalTitle() {
        val candidates = LyricsRepository.candidates(renamed())
        val titles = candidates.map { it.first }
        assertTrue("the original title is a candidate: $titles", titles.contains("The Goblin's World"))
        assertTrue(titles.any { it == "고블린의 세계" })
        assertTrue("a renamed row still asks for its other names", LyricsRepository.asksAlternates(renamed()))
    }

    @Test
    fun aSongWithOnlyItsOwnNameDoesNotAskForAlternates() {
        val english = Track(id = "abcdefghijk", title = "Ordinary Song", artist = "Someone")
        assertFalse(LyricsRepository.asksAlternates(english))
    }

    // ---- 추천 안 함 travels with the account ---------------------------------------

    @Test
    fun aBanFromEitherDeviceStaysBanned() {
        val here = Blocklist(
            tracks = mapOf("aaaaaaaaaaa" to "Song A|Singer A"),
            artists = setOf("singer b")
        )
        val there = Blocklist(
            tracks = mapOf("bbbbbbbbbbb" to "Song B|Singer B"),
            artists = setOf("singer c")
        )
        val merged = SyncMerge.mergeBlocks(here, there)
        assertEquals(2, merged.tracks.size)
        assertEquals(2, merged.artists.size)
        // Nothing is ever quietly lifted by a merge.
        assertTrue(merged.blocksArtist("Singer B"))
        assertTrue(merged.blocksArtist("Singer C"))
    }

    @Test
    fun theAccountDocumentCarriesTheBans() {
        val blocks = Blocklist(tracks = mapOf("aaaaaaaaaaa" to "Song A|Singer A"), artists = setOf("singer b"))
        val payload = SyncMerge.toPayload(
            com.velomusic.app.data.LibraryState(),
            null,
            "test",
            emptyList(),
            "",
            blocks
        )
        val back = SyncMerge.remoteBlocks(payload)
        assertTrue(back.blocksArtist("Singer B"))
        assertEquals("Song A", back.titleOf("aaaaaaaaaaa"))
        // A document written before this version has no blocks and is simply empty.
        assertTrue(SyncMerge.remoteBlocks(JSONObject()).isEmpty)
        assertTrue(SyncMerge.remoteBlocks(null).isEmpty)
    }

    // ---- the search field's own words ---------------------------------------------

    @Test
    fun aTypoIsCorrectedAgainstWhatTheAppKnows() {
        val known = listOf("체포하겠어", "SUPADOPA", "크리스마스 캐럴", "Last Christmas")
        assertEquals("체포하겠어", SearchSuggest.correction("체포하겟어", known))
        assertNull("a word that is already known is not corrected", SearchSuggest.correction("SUPADOPA", known))
        assertNull("a word nothing resembles is left alone", SearchSuggest.correction("zzzzzz", known))
        assertEquals(1, SearchSuggest.distance("체포하겟어", "체포하겠어"))
        assertEquals(0, SearchSuggest.distance("same", "same"))
    }

    @Test
    fun theSuggestionsContinueWhatWasTyped() {
        val known = listOf("체포하겠어", "체포", "크리스마스 캐럴")
        val related = SearchSuggest.related("체포", known, listOf("아일릿"))
        assertTrue(related.contains("체포하겠어"))
        assertFalse(related.contains("체포"))
        val line = SearchSuggest.correctionLine("체포하겠어")
        assertTrue(line.startsWith("\u201C"))
        assertTrue(line.endsWith("찾으셨나요?"))
    }
}
