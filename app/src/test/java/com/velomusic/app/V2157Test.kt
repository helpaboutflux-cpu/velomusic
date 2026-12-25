package com.velomusic.app

import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.LyricsSources
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.Prefetch
import com.velomusic.app.player.TrackGap
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.7: 빌런의 앨범 "Home Sweet Home" again playing G-DRAGON's "HOME SWEET HOME", with
 * its credits ("Arranged by : 24/Jumpa/NOS") on the lyrics bar.
 *
 * The earlier fixes tested YouTube Music catalogue rows (no uploader channel). The rows that
 * actually won on the phone came from the general YouTube web search fallback, where every
 * row carries its uploader in `sourceChannel`:
 *
 *  - `OfficialAudio.uploaderArtist` answered "" for every channel that is not a Topic one, so
 *    `contradictedBy` compared no names at all and only a 60-second length gap could refuse a
 *    candidate. G-DRAGON's own channel "OfficialGDRAGON" uploading "G-DRAGON - HOME SWEET
 *    HOME (Official Audio)" (212s) passed for 빌런의 앨범's 178s song.
 *  - `sourceTier` gave tier 0 to any title containing "Official Audio", so that row sorted
 *    ahead of the real `QOyq8u5FxH0` (tier 1, score 102) on tier alone (its score was 30).
 *  - The lyric providers matched by title and length only: Kugou answered G-DRAGON's file
 *    (211s, within the old 40s window) for the 179s song, LRCLIB answered 카더가든 / Masta Ace
 *    / 槇原敬之 files of the same title, Netease answered 艾志恒Asen's.
 *  - The 탐색 segment tabs painted the selected label in the same colour as the dark-mode pill,
 *    so the chosen tab read as an empty violet box.
 */
class V2157Test {

    private fun source(name: String): String {
        for (path in listOf(
            "app/src/main/java/com/velomusic/app/$name",
            "src/main/java/com/velomusic/app/$name"
        )) {
            val f = File(path)
            if (f.isFile) return f.readText()
        }
        throw IllegalStateException("missing source $name")
    }

    private fun row(
        id: String,
        title: String,
        artist: String,
        durationSec: Long,
        sourceChannel: String? = null,
        kind: TrackKind = TrackKind.MUSIC,
        match: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        sourceChannel = sourceChannel,
        durationSec = durationSec,
        kind = kind,
        match = match
    )

    /** The store row after the Korean lookup (iTunes US): Home Sweet Home / 빌런의 앨범 / 178s. */
    private val home = row(
        "itunes:6766212290", "Home Sweet Home", "빌런의 앨범", 178,
        match = "Home Sweet Home 빌런의 앨범"
    )

    /** The song's own Topic upload, what every path must settle on. */
    private val real = row("QOyq8u5FxH0", "Home Sweet Home", "빌런의 앨범", 179)

    /** The channel's own upload of the song the listener linked (2:58). */
    private val channelCut = row(
        "fcOUsen81d8",
        "🏚️ 프로토타입 캐릭터곡 | \"여기가 너의 가장 달콤한 집\" 장난감들의 신: Home Sweet Home [Poppy Playtime]",
        "빌런의 앨범",
        179,
        sourceChannel = "빌런의 앨범",
        kind = TrackKind.VIDEO
    )

    /** The general-YouTube row that played instead: G-DRAGON's Official Audio, 3:32. */
    private val gdragonAudio = row(
        "fLi0EJfi_vg",
        "G-DRAGON - HOME SWEET HOME (Official Audio) (feat. TAEYANG & DAESUNG)",
        "OfficialGDRAGON",
        212,
        sourceChannel = "OfficialGDRAGON",
        kind = TrackKind.VIDEO
    )

    /** The YouTube Music catalogue row of G-DRAGON's song (no channel, artist credit). */
    private val gdragonRow = row(
        "kyYyXncI3jw",
        "HOME SWEET HOME (feat. TAEYANG, DAESUNG)",
        "G-DRAGON",
        212
    )

    private val carGarden = row(
        "MV9kclfajk8",
        "[Official Audio] 카더가든 (Car, the garden) - Home Sweet Home",
        "카더가든 (Car, the garden)",
        206,
        sourceChannel = "카더가든 (Car, the garden)",
        kind = TrackKind.VIDEO
    )

    private val web = listOf(channelCut, real, gdragonAudio, carGarden)

    // ---- 1. the channel's own name is the artist witness again ---------------------------

    @Test
    fun aChannelUploadIsJudgedByTheChannelsName() {
        assertEquals("OfficialGDRAGON", OfficialAudio.uploaderArtist(gdragonAudio))
        assertEquals("빌런의 앨범", OfficialAudio.uploaderArtist(channelCut))
        assertEquals("G-DRAGON", OfficialAudio.uploaderArtist(gdragonRow))
        assertTrue(OfficialAudio.contradictedBy(home, gdragonAudio))
        assertTrue(OfficialAudio.contradictedBy(home, gdragonRow))
        assertTrue(OfficialAudio.contradictedBy(home, carGarden))
        assertFalse(OfficialAudio.contradictedBy(home, real))
        assertFalse(OfficialAudio.contradictedBy(home, channelCut))
        // A distributor's channel names no singer - it can still be the song (kept from v2.10.0).
        val label = row("LABELCHANNE", "빌런의 앨범 - Home Sweet Home", "1theK", 179, sourceChannel = "1theK")
        assertFalse(OfficialAudio.contradictedBy(home, label))
        assertTrue(OfficialAudio.isLabelChannel("1theK"))
        assertTrue(OfficialAudio.isLabelChannel("Stone Music Entertainment"))
        assertFalse(OfficialAudio.isLabelChannel("OfficialGDRAGON"))
    }

    @Test
    fun theAudioTierBelongsToAnUploaderWhoCanClaimIt() {
        // Another artist's channel saying "Official Audio" no longer takes tier 0.
        assertEquals(1, OfficialAudio.sourceTier(gdragonAudio.title, "OfficialGDRAGON", "빌런의 앨범"))
        assertFalse(OfficialAudio.ownedAudio(gdragonAudio.title, "OfficialGDRAGON", "빌런의 앨범"))
        // The song's own channel, a Topic channel, a label and the catalogue keep it.
        assertTrue(OfficialAudio.ownedAudio("Home Sweet Home (Official Audio)", "빌런의 앨범", "빌런의 앨범"))
        assertEquals(1, OfficialAudio.sourceTier("Home Sweet Home", "빌런의 앨범", "빌런의 앨범"))
        assertEquals(0, OfficialAudio.sourceTier("Mood (Official Audio)", "24kGoldn - Topic", "24kGoldn"))
        assertEquals(0, OfficialAudio.sourceTier("Home Sweet Home (Official Audio)", "1theK", "빌런의 앨범"))
        assertEquals(0, OfficialAudio.sourceTier("Home Sweet Home", "", "빌런의 앨범"))
        assertFalse(OfficialAudio.ownedAudio("Home Sweet Home", "OfficialGDRAGON", "빌런의 앨범"))
    }

    @Test
    fun theGeneralYouTubeFallbackSettlesOnTheSongsOwnUpload() {
        // The web search rows: ITunes.pick / ITunes.match / OfficialSources.pick / resolve.
        val byStore = ITunes.pick(home, web)
        assertNotNull(byStore)
        assertEquals("QOyq8u5FxH0", byStore!!.id)
        assertEquals("빌런의 앨범", byStore.artist)
        val bySources = OfficialSources.pick(home, web)
        assertNotNull(bySources)
        assertEquals("QOyq8u5FxH0", bySources!!.id)
        OfficialSources.clearForTest()
        val matched = runBlocking {
            ITunes.match(home, ignoreNegative = true) { web }
        }
        assertEquals("QOyq8u5FxH0", matched?.id)
        OfficialSources.clearForTest()
        val resolved = runBlocking {
            OfficialSources.resolve(home) { web }
        }
        assertEquals("QOyq8u5FxH0", resolved?.id)
        assertEquals("빌런의 앨범", resolved?.uploadArtist)
        OfficialSources.clearForTest()
        // With only another artist's uploads in the answer, nothing is chosen: the song is
        // left to its own id instead of being swapped for G-DRAGON.
        assertNull(ITunes.pick(home, listOf(gdragonAudio, carGarden)))
        assertNull(OfficialSources.pick(home, listOf(gdragonAudio, carGarden)))
        // Forget the good answer cached above: with only G-DRAGON's upload in the answer
        // nothing may be chosen.
        ITunes.forgetMatches()
        runBlocking { assertNull(ITunes.match(home, ignoreNegative = true) { listOf(gdragonAudio) }) }
        // The score itself already pushed the wrong upload below the bar.
        assertTrue(ITunes.matchScore(home, gdragonAudio) < 0)
        assertTrue(ITunes.matchScore(home, real) >= 60)
    }

    @Test
    fun anotherArtistIsContradictedWhateverTheScriptOrLength() {
        assertTrue(OfficialAudio.contradicts("빌런의 앨범", "G-DRAGON", 178, 212))
        // Even the artist's own name cannot make a film twice as long "this song" (Loop).
        assertTrue(OfficialAudio.contradicts("이세계아이돌", "이세계아이돌", 200, 520))
        assertFalse(OfficialAudio.contradicts("이세계아이돌", "이세계아이돌", 200, 210))
        // Same non-Latin script, different name, minutes apart: still another artist.
        assertTrue(OfficialAudio.contradicts("빌런의 앨범", "艾志恒Asen", 178, 265))
        // Known Korean spellings meet their Latin names (ArtistNames).
        assertTrue(OfficialAudio.sameArtist("방탄소년단", "BTS"))
        assertTrue(OfficialAudio.sameArtist("BTS", "방탄소년단"))
        assertFalse(OfficialAudio.contradicts("방탄소년단", "BTS"))
        assertFalse(OfficialAudio.contradicts("릴타치 & 호치키스", "강현준(Lil tachi), 김호진(HOTCHKISS)", 205, 214))
        assertFalse(OfficialAudio.contradicts("아야츠노 유니", "Ayatsuno Yuni"))
    }

    // ---- 2. lyrics belong to the artist who sings them -----------------------------------

    @Test
    fun lyricsFromAnotherArtistOfTheSameTitleAreRefused() {
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 179, "G-DRAGON", 211))
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 178, "지드래곤", 211))
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 178, "카더가든", 206))
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 179, "Masta Ace feat. Pav Bundy", 180))
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 178, "艾志恒Asen", 265))
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 178, "槇原敬之", 331))
        // Without a singer to check, a named stranger is not taken on a title alone.
        assertFalse(LyricsRepository.lyricsMatches("", 179, "G-DRAGON", 211))
        // A record that names nobody is taken only when its length agrees closely.
        assertTrue(LyricsRepository.lyricsMatches("빌런의 앨범", 179, "", 179))
        assertFalse(LyricsRepository.lyricsMatches("빌런의 앨범", 179, "", 331))
        // The right artist still gets the words.
        assertTrue(LyricsRepository.lyricsMatches("빌런의 앨범", 178, "빌런의 앨범", 179))
        assertTrue(LyricsRepository.lyricsMatches("릴타치 & 호치키스", 205, "강현준(Lil tachi), 김호진(HOTCHKISS)", 214))
        assertTrue(LyricsRepository.lyricsMatches("아이유", 258, "아이유", 258))
    }

    @Test
    fun kugouRefusesTheOtherSingersFileAndKeepsTheRightOne() {
        val candidates = """
            {"status":200,"candidates":[
              {"id":"1","accesskey":"K1","song":"HOME SWEET HOME","singer":"G-DRAGON","duration":211382,"krctype":1},
              {"id":"2","accesskey":"K2","song":"Home Sweet Home","singer":"빌런의 앨범","duration":179000,"krctype":0}
            ]}
        """.trimIndent()
        val picked = LyricsSources.pickCandidate(candidates, "home sweet home", 179L, "빌런의 앨범")
        assertNotNull(picked)
        assertEquals("2", picked!!.id)
        assertEquals("빌런의 앨범", picked.artist)
        // The G-DRAGON file alone is not the song's lyrics any more.
        val onlyGd = """
            {"status":200,"candidates":[
              {"id":"1","accesskey":"K1","song":"HOME SWEET HOME","singer":"G-DRAGON","duration":211382,"krctype":1}
            ]}
        """.trimIndent()
        assertNull(LyricsSources.pickCandidate(onlyGd, "home sweet home", 179L, "빌런의 앨범"))
        assertNull(LyricsSources.pickCandidate(onlyGd, "home sweet home", 178L, "빌런의 앨범"))
        // A title-only call (no witness) still behaves as before for the old test shape.
        assertEquals("1", LyricsSources.pickCandidate(onlyGd, "home sweet home", 179L)?.id)
    }

    @Test
    fun everyLyricsProviderGoesThroughTheGate() {
        val sources = source("net/LyricsSources.kt")
        assertTrue(sources.contains("LyricsRepository.lyricsMatches("))
        val netease = source("net/Netease.kt")
        assertTrue(netease.contains("LyricsRepository.lyricsMatches("))
        val qq = source("net/QqMusic.kt")
        assertTrue(qq.contains("LyricsRepository.lyricsMatches("))
        val repo = source("net/LyricsRepository.kt")
        assertTrue(repo.contains("fun lyricsMatches("))
        // LRCLIB's exact lookup, scored search and the YouTube Music plain fallback.
        val lrclib = repo.substringAfter("private fun lrclib(").substringBefore("private fun exact(")
        assertTrue(lrclib.contains("artist.ifBlank { track.artist }"))
        val exact = repo.substringAfter("private fun exact(").substringBefore("private fun getJson(")
        assertTrue(exact.contains("lyricsMatches("))
        assertTrue(repo.substringAfter("private fun pickBestScored(").contains("lyricsMatches("))
        val plain = repo.substringAfter("private suspend fun musicPlain(").substringBefore("// Title / artist candidates")
        assertTrue(plain.contains("lyricsMatches("))
    }

    // ---- 3. a remembered answer keeps the uploader's credit -------------------------------

    @Test
    fun theRememberedAnswerKeepsTheUploadersCreditOnTheRow() {
        val entry = OfficialSources.Entry(
            videoId = "QOyq8u5FxH0",
            title = "Home Sweet Home",
            artist = "빌런의 앨범",
            album = null,
            thumbnail = null,
            durationSec = 178
        )
        val back = entry.toTrack(home)
        assertEquals("QOyq8u5FxH0", back.id)
        assertEquals("빌런의 앨범", back.uploadArtist)
        // v9: the map written under the broken rule is emptied once.
        val os = source("data/OfficialSources.kt")
        assertTrue(os.contains("migrated_v9"))
        assertTrue(os.contains("forgotten_v9"))
    }

    // ---- 4. the 탐색 segment tabs: the selected label is white on the violet pill ----------

    @Test
    fun theSlidingTabsPaintTheirLabelAboveTheIndicatorInWhite() {
        val kit = source("ui/VeloUiKit.kt")
        val tabs = kit.substringAfter("fun <T> VeloSlidingTabs(")
            .substringBefore("fun VeloIconGlyph(")
        // The indicator is violet in both themes and drawn under the label row.
        assertTrue(tabs.contains(".zIndex(0f)"))
        assertTrue(tabs.contains(".background(if (Velo.isDark) VeloVioletDeep else VeloViolet)"))
        assertTrue(tabs.contains("Row(Modifier.fillMaxWidth().zIndex(1f))"))
        assertTrue(tabs.contains("color = if (active) Color.White else Velo.Muted"))
        assertFalse("the selected label is no longer violet on the violet pill", tabs.contains("color = if (active) VeloVioletDeep"))
        // The pill comes before the text row in the source, so with equal z it would still be under it.
        assertTrue(tabs.indexOf(".zIndex(0f)") < tabs.indexOf(".zIndex(1f)"))
        assertTrue(tabs.indexOf("Row(Modifier.fillMaxWidth().zIndex(1f))") < tabs.indexOf("Text("))
    }

    // ---- 5. the library's next song: kept warm, and never rebuilt on the eve -----------

    @Test
    fun aShelfWarmUpNoLongerCancelsTheQueueWarmUp() {
        // Two channels: the playing queue and the shelves (home's first rows, launch).
        val queue = Prefetch.nextToken(Prefetch.CHANNEL_QUEUE)
        val shelf = Prefetch.nextToken(Prefetch.CHANNEL_SHELF)
        assertTrue(Prefetch.current(Prefetch.CHANNEL_QUEUE, queue))
        assertTrue(Prefetch.current(Prefetch.CHANNEL_SHELF, shelf))
        // A later shelf warm-up (home's delayed warm, the launch's first play) leaves the
        // queue's warm-up running - the single generation used to stop it here.
        Prefetch.nextToken(Prefetch.CHANNEL_SHELF)
        assertTrue(Prefetch.current(Prefetch.CHANNEL_QUEUE, queue))
        assertFalse(Prefetch.current(Prefetch.CHANNEL_SHELF, shelf))
        // A newer queue warm-up does replace the older one.
        val newer = Prefetch.nextToken(Prefetch.CHANNEL_QUEUE)
        assertTrue(Prefetch.current(Prefetch.CHANNEL_QUEUE, newer))
        assertFalse(Prefetch.current(Prefetch.CHANNEL_QUEUE, queue))
        // And a queue warm-up never stops a shelf warm-up either.
        val shelf2 = Prefetch.nextToken(Prefetch.CHANNEL_SHELF)
        Prefetch.nextToken(Prefetch.CHANNEL_QUEUE)
        assertTrue(Prefetch.current(Prefetch.CHANNEL_SHELF, shelf2))
    }

    @Test
    fun theQueueIsWarmedAgainOnEveryTransitionAndNeverRebuiltOnTheEve() {
        val manager = source("player/PlaybackManager.kt")
        // prefetchAround drives the queue channel, not the shelf channel.
        val around = manager.substringAfter("private fun prefetchAround(").substringBefore("private val PREFETCH_QUEUE")
        assertTrue(around.contains("Prefetch.warmQueue(ctx, rows, resolve = resolveTrack)"))
        // A song becomes current: the rows behind it are warmed again (library lists have
        // no radio answer or refill to do it).
        val transition = manager.substringAfter("if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION))")
            .substringBefore("if (events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)")
        assertTrue(transition.contains("prefetchAround(settled.queue, settled.index)"))
        // A cover that arrives on the eve of a transition never rebuilds the next item.
        val art = manager.substringAfter("private fun attachArtwork(").substringBefore("private fun pushArtworkAhead(")
        assertTrue(art.contains("at == current + 1 && TrackGap.nearEnd(position, duration)"))
        assertTrue(TrackGap.nearEnd(198_500L, 200_000L))
        assertFalse(TrackGap.nearEnd(120_000L, 200_000L))
        assertFalse(TrackGap.nearEnd(0L, 0L))
        assertFalse(TrackGap.nearEnd(0L, 200_000L))
        // replaceTrack never rebuilds the row that is playing (or the live one).
        val replace = manager.substringAfter("fun replaceTrack(").substringBefore("fun removeFromQueue(")
        assertTrue(replace.contains("if (wasCurrent) return"))
        assertTrue(replace.contains("oldId != liveId"))
        // The shelf warms stay on their own channel (warm / warmLater).
        assertTrue(around.isEmpty() || around.contains("Prefetch.warmQueue"))
    }

    // ---- 6. the release is v2.15.8 (63) ---------------------------------------------------

    @Test
    fun thisBuildIs2158() {
        val text = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(text.contains("versionCode = 69"))
        assertTrue(text.contains("versionName = \"2.15.14\""))
        assertTrue(File("release-notes-2.15.12.md").isFile || File("app/release-notes-2.15.12.md").isFile || File("../release-notes-2.15.12.md").isFile)
    }
}
