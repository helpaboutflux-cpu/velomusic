package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Listening
import com.velomusic.app.data.LoopVideos
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.SearchSuggest
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.StatsMemo
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.ui.VeloEffects
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * v2.13.0: Loop's real music videos, and the app the listener reported as slow.
 *
 * The listener's report of 2026-12-10:
 *  - "Loop에서 정지 커버 대신 진짜 MV를 찾아서 띄워 줘"
 *  - "너무 느려" (a recording of the app: the 나 tab standing still for seconds, a pause
 *    answered late, tab changes at a crawl)
 *  - "재생이랑 일시정지도 너무 느려"
 *
 * What a phone has to show - the video itself, the frame rate - is named in the release
 * notes; every rule that decides which video Loop plays, what the statistics cache reuses
 * and which effects a device is asked for is pinned here.
 */
@RunWith(RobolectricTestRunner::class)
class V2130Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun yid(prefix: String, n: Int): String =
        prefix + n.toString().padStart(11 - prefix.length, '0')

    private fun song(
        id: String = "aaaaaaaaaaa",
        title: String = "여행",
        artist: String = "이세계아이돌",
        duration: Long = 200
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = duration,
        kind = TrackKind.MUSIC
    )

    /** The label's audio: an artist's `- Topic` channel, one still cover. */
    private fun artTrack(title: String = "여행", artist: String = "이세계아이돌", duration: Long = 200) =
        Track(
            id = "TTTTTTTTTTT",
            title = title,
            artist = "$artist - Topic",
            durationSec = duration,
            sourceChannel = "$artist - Topic",
            kind = TrackKind.MUSIC
        )

    private fun video(
        id: String,
        title: String,
        artist: String,
        duration: Long = 200,
        channel: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = duration,
        kind = TrackKind.VIDEO,
        sourceChannel = channel ?: artist
    )

    @After
    fun cleanUp() {
        LoopVideos.clearForTest()
        StatsMemo.clearForTest()
        VeloEffects.setForTest(false)
        LibraryStore.resetForTest()
    }

    // ------------------------------------------------------------------
    // 1. Which rows are asked about
    // ------------------------------------------------------------------

    @Test
    fun `a still cover is the row Loop looks a video up for`() {
        val topic = artTrack()
        assertTrue("a - Topic upload is the label's audio", LoopVideos.isArtTrack(topic))
        assertTrue(LoopVideos.needsVideo(topic))
        // A catalogue row the app resolved itself carries no channel: the app matched it to
        // that same audio upload, so it is asked about too.
        assertTrue(LoopVideos.needsVideo(song()))
        // An upload titled as the audio.
        assertTrue(
            LoopVideos.needsVideo(
                video("AAAAAAAAAA1", "여행 (Official Audio)", "이세계아이돌")
            )
        )
    }

    @Test
    fun `a row that already has its picture is left alone`() {
        val mv = video("BBBBBBBBBB1", "여행 (Official Music Video)", "이세계아이돌")
        assertFalse(LoopVideos.needsVideo(mv))
        assertFalse(LoopVideos.isArtTrack(mv))
        // A local file and a shorts clip are not songs of the feed.
        assertFalse(LoopVideos.needsVideo(song().copy(localPath = "/music/a.m4a")))
        assertFalse(LoopVideos.needsVideo(mv.copy(kind = TrackKind.SHORT)))
        // A catalogue row still looking for its stream cannot be asked yet.
        assertFalse(LoopVideos.needsVideo(song().copy(match = "여행 이세계아이돌")))
    }

    @Test
    fun `the words that make a clip a music video, and the ones that do not`() {
        assertTrue(LoopVideos.hasVideoWords("여행 (Official Music Video)"))
        assertTrue(LoopVideos.hasVideoWords("여행 Official MV"))
        assertTrue(LoopVideos.hasVideoWords("여행 M/V"))
        assertTrue(LoopVideos.hasVideoWords("여행 뮤직비디오"))
        assertFalse(LoopVideos.hasVideoWords("여행"))
        assertTrue("a lyric clip is not the video", LoopVideos.isClipAboutTheSong("여행 (Lyric Video)"))
        assertTrue(LoopVideos.isClipAboutTheSong("여행 안무 영상"))
        assertFalse(LoopVideos.isClipAboutTheSong("여행 (Official Music Video)"))
        // "mv" inside a longer word is not the marker.
        assertFalse(LoopVideos.hasVideoWords("mvp"))
    }

    // ------------------------------------------------------------------
    // 2. Which upload is the video
    // ------------------------------------------------------------------

    @Test
    fun `the official video wins over the still cover`() {
        val song = song()
        val audio = artTrack()
        val mv = video("CCCCCCCCCC1", "여행 (Official Music Video)", "이세계아이돌", 236)
        val chosen = LoopVideos.pick(song, listOf(audio, mv))
        assertEquals(mv.id, chosen?.id)
        // The video itself is the answer, and an audio upload is not.
        assertTrue(LoopVideos.isMusicVideo(song, mv))
        assertFalse("a Topic upload is the audio, not the picture", LoopVideos.isMusicVideo(song, audio))
        assertNull(LoopVideos.pick(song, listOf(audio)))
    }

    @Test
    fun `a stage, a fancam, a cover and a lyric clip are never the video`() {
        val song = song()
        val stage = video("DDDDDDDDDD1", "여행 (Live)", "SBS Kpop", 240)
        val fancam = video("DDDDDDDDDD2", "여행 4K 직캠", "MBCkpop", 200)
        val cover = video("DDDDDDDDDD3", "여행 (Cover)", "커버하는사람", 200)
        val lyric = video("DDDDDDDDDD4", "여행 (Lyric Video)", "이세계아이돌", 200)
        val remix = video("DDDDDDDDDD5", "여행 (Remix) Official MV", "이세계아이돌", 200)
        val none = LoopVideos.pick(song, listOf(stage, fancam, cover, lyric, remix))
        assertNull("nothing here is the song's own video", none)
        assertNull(LoopVideos.pick(song, listOf(stage)))
    }

    @Test
    fun `another artist's song with the same title is not this song`() {
        val song = song()
        val stranger = video("EEEEEEEEEE1", "여행 (Official Music Video)", "다른가수", 200)
        assertNull(LoopVideos.pick(song, listOf(stranger)))
        // A video three minutes longer is a different take of it.
        val longFilm = video("EEEEEEEEEE2", "여행 (Official Music Video)", "이세계아이돌", 520)
        assertNull(LoopVideos.pick(song, listOf(longFilm)))
    }

    @Test
    fun `the best of several videos is the one that names this song best`() {
        val song = song()
        // The artist's own channel without the words loses to the labelled official video.
        val plain = video("FFFFFFFFFF1", "여행", "이세계아이돌", 200)
        val labelled = video("FFFFFFFFFF2", "여행 (Official Music Video)", "이세계아이돌", 201)
        val vevo = video("FFFFFFFFFF3", "여행", "이세계아이돌VEVO", 200)
        val chosen = LoopVideos.pick(song, listOf(plain, vevo, labelled))
        assertEquals(labelled.id, chosen?.id)
        // The ranking is a number, and the art track never wins it.
        assertTrue(
            LoopVideos.videoScore(song, labelled) > LoopVideos.videoScore(song, artTrack())
        )
    }

    @Test
    fun `the phrases asked of YouTube name the song and the artist`() {
        val phrases = LoopVideos.phrases(song())
        assertEquals(3, phrases.size)
        assertTrue(phrases.first().contains("official music video"))
        assertTrue(phrases.all { it.contains("여행") })
    }

    // ------------------------------------------------------------------
    // 3. The resolved row, and its cache
    // ------------------------------------------------------------------

    @Test
    fun `a resolved row plays the video and still says the song's name`() {        val song = song(duration = 200)
        val mv = video("GGGGGGGGGG1", "여행 (Official Music Video)", "이세계아이돌", 236)
        val applied = LoopVideos.apply(song, mv)
        assertEquals(mv.id, applied.id)
        assertEquals("여행", applied.title)
        assertEquals("이세계아이돌", applied.artist)
        assertEquals(236L, applied.durationSec)
        // The song is still a song: the rest of the app keeps folding it to its recording.
        assertEquals(TrackKind.MUSIC, applied.kind)
        assertTrue("the video id is playable", QueuePlan.isPlayable(applied))
    }

    @Test
    fun `the look-up answers with the video, and with the song when there is none`() = runBlocking {
        val song = song()
        val mv = video("HHHHHHHHHH1", "여행 (Official Music Video)", "이세계아이돌", 201)
        val resolved = LoopVideos.resolve(song, find = { listOf(mv) })
        assertEquals(mv.id, resolved.id)
        assertNotNull(LoopVideos.cachedFor(song))

        LoopVideos.clearForTest()
        val lonely = song(id = "IIIIIIIIII1", title = "없는 곡")
        val stage = video("IIIIIIIIII2", "없는 곡 (Live)", "SBS Kpop")
        val none = LoopVideos.resolve(lonely, find = { listOf(stage) })
        assertEquals("the row it was given", lonely, none)
        assertTrue("the miss is remembered", LoopVideos.recentlyMissed(lonely))
        assertNull(LoopVideos.cachedFor(lonely))
    }

    @Test
    fun `a song is searched once, and a miss is asked about again only after a while`() = runBlocking {
        val now = 1_767_000_000_000L
        val song = song()
        val mv = video("JJJJJJJJJJ1", "여행 (Official Music Video)", "이세계아이돌")
        var asks = 0
        val first = LoopVideos.resolve(song, find = { asks++; listOf(mv) }, now = now)
        val second = LoopVideos.resolve(song, find = { asks++; listOf(mv) }, now = now + 1_000L)
        assertEquals(mv.id, first.id)
        assertEquals(mv.id, second.id)
        assertEquals("the cache answered the second time", 1, asks)

        // A miss is not repeated within its own window either. Every phrase is asked once
        // (three of them), and the answer is remembered.
        val lonely = song(id = "KKKKKKKKKK1", title = "없는 곡")
        var misses = 0
        LoopVideos.resolve(lonely, find = { misses++; emptyList() }, now = now)
        val asked = misses
        assertEquals(3, asked)
        LoopVideos.resolve(lonely, find = { misses++; emptyList() }, now = now + 60_000L)
        assertEquals(asked, misses)
        // After the window a new video may exist, so the song is asked about again.
        LoopVideos.resolve(lonely, find = { misses++; emptyList() }, now = now + LoopVideos.MISS_TTL_MS + 1L)
        assertEquals(asked * 2, misses)
    }

    @Test
    fun `a search that fails leaves the row playing its own sound`() = runBlocking {
        val song = song()
        val resolved = LoopVideos.resolve(song, find = { error("network down") })
        assertEquals(song, resolved)
    }

    // ------------------------------------------------------------------
    // 4. The statistics that are summed once
    // ------------------------------------------------------------------

    private fun listen(id: String, trackId: String, title: String, at: Long, ms: Long = 180_000L) =
        PlayEvent(
            id = id,
            trackId = trackId,
            title = title,
            artist = "이세계아이돌",
            thumbnail = null,
            startedAt = at,
            listenedMs = ms,
            durationMs = 200_000L
        )

    @Test
    fun `the statistics of one history are summed once`() {
        val now = 1_767_000_000_000L
        val events = listOf(
            listen("e1", yid("a", 1), "여행", now - 5_000),
            listen("e2", yid("a", 2), "Kidding", now - 10_000)
        )
        val first = StatsMemo.of(events)
        val second = StatsMemo.of(events)
        assertSame("the same history is not summed twice", first, second)
        assertEquals(360_000L, second.totalMs)
        assertEquals(2, second.plays)

        // A tick of the play counter rewrites the newest listen: that is a new answer.
        val ticked = listOf(events[0].copy(listenedMs = 190_000L), events[1])
        val third = StatsMemo.of(ticked)
        assertEquals(370_000L, third.totalMs)
        assertTrue(first !== third)
        // And the last answer is what a screen draws while a new one is made.
        assertSame(third, StatsMemo.last())
        assertNull(StatsMemo.peek(events))
    }

    @Test
    fun `the month's digest is kept until a shelf really changes`() {
        val library = LibraryStore.get(context).state.value
        val now = 1_767_000_000_000L
        val first = StatsMemo.monthOf(library, now)
        assertSame(first, StatsMemo.monthOf(library, now))
        assertNotNull(StatsMemo.peekMonth(library, now))
        // Another month is another digest.
        val later = StatsMemo.monthOf(library, now + 40L * 24 * 60 * 60 * 1000)
        assertTrue(first !== later)
    }

    // ------------------------------------------------------------------
    // 4b. A search that does not care about case, and a shelf of songs
    // ------------------------------------------------------------------

    @Test
    fun `rebels and REBELS are the same search`() {
        val upper = Track(id = "itunes:1", title = "REBELS", artist = "이세계아이돌", durationSec = 200)
        val lower = upper.copy(title = "rebels")
        // The store's own row and the typed words meet whatever the case of either.
        assertEquals(SongIdentity.key(upper), SongIdentity.key(lower))
        assertTrue(
            ITunes.matchScore(upper, upper.copy(id = "bbbbbbbbbb1", title = "Rebels")) >= 60
        )
        // The suggestions complete the word without caring how it was typed.
        assertEquals("REBELS", SearchSuggest.related("rebel", listOf("REBELS"), emptyList()).firstOrNull())
        // And a title typed in the other case is still the words that were searched for.
        val library = listOf(upper.copy(artist = "이세계아이돌"))
        assertTrue(SearchFill.tastePhrases("rebels", library).isNotEmpty())
        assertTrue(SearchFill.exactTitle("rebels", emptyList(), listOf(upper)).isNotEmpty())
    }

    @Test
    fun `a shelf of songs holds no video and no cover`() {
        val released = Track(
            id = "CCCCCCCCCC2",
            title = "여행",
            artist = "이세계아이돌 - Topic",
            sourceChannel = "이세계아이돌 - Topic",
            durationSec = 200
        )
        assertTrue(com.velomusic.app.data.QuickPicks.isOfficialSong(released))
        // A YouTube video saved in the library is a row of the feed, not a song of the row.
        assertFalse(
            com.velomusic.app.data.QuickPicks.isOfficialSong(
                released.copy(kind = TrackKind.VIDEO, sourceChannel = "어떤 채널")
            )
        )
        assertFalse(
            com.velomusic.app.data.QuickPicks.isOfficialSong(
                released.copy(id = "dddddddddd1", title = "여행 (Live)", sourceChannel = "SBS Kpop")
            )
        )
        // And the row the blend builds keeps only those.
        val mix = com.velomusic.app.data.QuickPicks.balanced(
            listOf(
                com.velomusic.app.data.QuickPicks.Pool(
                    "섞기",
                    listOf(
                        released,
                        released.copy(id = "dddddddddd2", kind = TrackKind.VIDEO, title = "여행 영상")
                    )
                )
            ),
            limit = 5
        )
        assertEquals(listOf(released.id), mix.map { it.id })
    }

    // ------------------------------------------------------------------
    // 5. The effects a device is asked for
    // ------------------------------------------------------------------

    @Test
    fun `a phone without the budget keeps the frosted bars as a plain sheet`() {
        assertTrue("a low-RAM phone", VeloEffects.decide(lowRam = true, sdk = 34))
        assertTrue("no RenderEffect before 31", VeloEffects.decide(lowRam = false, sdk = 30))
        assertTrue("the listener asked for less", VeloEffects.decide(lowRam = false, sdk = 34, reduced = true))
        // v2.14.1: the live blur is on by default again for a phone that can pay for it; the
        // switch turns it off, and the device rules above still win.
        assertFalse("the glass by default", VeloEffects.decide(lowRam = false, sdk = 34))
        assertTrue(
            "a listener who turned the blur off keeps the sheet",
            VeloEffects.decide(lowRam = false, sdk = 34, realtime = false)
        )
        // The switch is what the bars read.
        VeloEffects.setForTest(true)
        assertTrue(VeloEffects.lite)
        VeloEffects.setForTest(false)
        assertFalse(VeloEffects.lite)
    }

    // ------------------------------------------------------------------
    // 6. The library's writes no longer hold a screen
    // ------------------------------------------------------------------

    @Test
    fun `a burst of changes is written once, with the newest state`() {
        val library = LibraryStore.get(context)
        val rows = (1..40).map { Track(id = yid("m", it), title = "곡 $it", artist = "이세계아이돌") }
        rows.forEach { library.toggleFavorite(it) }
        assertEquals(40, library.state.value.favorites.size)

        val file = java.io.File(context.filesDir, "library.json")
        var saved: JSONObject? = null
        var tries = 0
        while (tries++ < 200) {
            saved = runCatching { JSONObject(file.readText()) }.getOrNull()
            if (saved?.optJSONArray("favorites")?.length() == 40) break
            Thread.sleep(10)
        }
        assertEquals("the newest snapshot is the one on disk", 40, saved?.optJSONArray("favorites")?.length())
    }

    @Test
    fun `a listen is counted without waiting for the file`() {
        val library = LibraryStore.get(context)
        val row = Track(id = yid("n", 1), title = "Kidding", artist = "이세계아이돌", durationSec = 200)
        val id = library.beginListen(row)
        val started = System.currentTimeMillis()
        library.addListened(10_000L)
        val spent = System.currentTimeMillis() - started
        assertTrue("a tick does not wait on a write ($spent ms)", spent < 400L)
        val event = library.state.value.playEvents.first { it.id == id }
        assertEquals(10_000L, event.listenedMs)
        // The same total the statistics read.
        assertEquals(10_000L, Listening.aggregate(library.state.value.playEvents).totalMs)
    }
}
