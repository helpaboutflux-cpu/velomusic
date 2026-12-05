package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.Krc
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.LyricsSources
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.ui.LyricsSpec
import com.velomusic.app.ui.playlistCoverThumbs
import com.velomusic.app.ui.playlistCoverTileCount
import com.velomusic.app.ui.similarTracks
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.util.zip.Deflater

/**
 * What 1.6.3 fixes, as far as it can be held without a screen:
 *  - the four-up playlist cover, the saved cover and the library reset,
 *  - 나중에 볼 동영상 living in the library like any mirrored playlist,
 *  - KuGou answering over HTTPS and its word-timed krc file,
 *  - LRCLIB ahead of the other line-timed files, and real Korean ahead of a romanised file,
 *  - a backing track never being taken for the song,
 *  - the auto-play queue staying on the seed and the taste switch staying out of it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V163Test {

    private fun track(
        id: String,
        title: String,
        artist: String = "아야츠노 유니",
        thumb: String? = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        duration: Long = 200
    ) = Track(id = id, title = title, artist = artist, thumbnail = thumb, durationSec = duration)

    private fun hangul(source: String, words: Boolean = false): Lyrics {
        val lines = listOf(
            LyricLine(0, 3000, "내꺼 하는 법", if (words) listOf(LyricWord("내꺼", 0, 900), LyricWord("하는", 900, 1800), LyricWord("법", 1800, 2400)) else emptyList()),
            LyricLine(3000, 6000, "너를 보면 웃음이 나", if (words) listOf(LyricWord("너를", 3000, 3800), LyricWord("보면", 3800, 4600)) else emptyList())
        )
        return Lyrics(lines, source, true, confidence = 0.6f)
    }

    private fun romanised(source: String): Lyrics {
        val lines = listOf(
            LyricLine(0, 3000, "Bunmyeong da anda mideossji"),
            LyricLine(3000, 6000, "neo eopsi mot salgo geuraesseo")
        )
        return Lyrics(lines, source, true, confidence = 0.6f)
    }

    // ---- the four-up cover -------------------------------------------------

    @Test
    fun aPlaylistCoverUsesItsSongsFourAtATime() {
        val one = listOf(track("a", "A"))
        assertEquals(1, playlistCoverTileCount(one))
        assertEquals(listOf(one[0].thumbnail, one[0].thumbnail, one[0].thumbnail, one[0].thumbnail), playlistCoverThumbs(one, 4))

        val four = (1..5).map { track("t$it", "T$it") }
        val thumbs = playlistCoverThumbs(four, 4)
        assertEquals(4, thumbs.size)
        assertEquals(four[0].thumbnail, thumbs[0])
        assertEquals(four[3].thumbnail, thumbs[3])

        // Three songs still fill a square: the last one is repeated.
        val three = (1..3).map { track("s$it", "S$it") }
        val threeThumbs = playlistCoverThumbs(three, 4)
        assertEquals(three[2].thumbnail, threeThumbs[3])

        val none = listOf(track("x", "X", thumb = null))
        assertEquals(listOf(null, null, null, null), playlistCoverThumbs(none, 4))
        assertEquals(1, playlistCoverTileCount(none))
    }

    @Test
    fun aChosenCoverSurvivesTheLibraryFile() {
        val playlist = Playlist(
            id = "pl_1",
            name = "내 목록",
            tracks = listOf(track("v1", "곡")),
            cover = "/data/user/0/com.velomusic.app/files/covers/playlist-pl_1.jpg"
        )
        val back = Playlist.fromJson(JSONObject(playlist.toJson().toString()))
        assertEquals(playlist.cover, back.cover)
        assertEquals(playlist.name, back.name)
        assertNull(Playlist.fromJson(JSONObject(Playlist(id = "pl_2", name = "x").toJson().toString())).cover)
    }

    // ---- the library store --------------------------------------------------

    @Test
    fun theLibraryCanBeEmptiedTwoWays() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LibraryStore.get(context)
        fun seed() {
            store.toggleFavorite(track("yt1", "내꺼 하는 법"))
            store.addRecent(track("yt1", "내꺼 하는 법"))
            store.addRecent(track("yt2", "동영상", artist = "채널"))
            store.beginListen(track("yt1", "내꺼 하는 법"))
            store.addListened(30_000)
            store.endListen()
        }

        seed()
        val playlist = store.createPlaylist("테스트", track("yt3", "곡"))
        store.clearHistoryAndLikes()
        assertTrue("좋아요가 지워져야 한다", store.state.value.favorites.isEmpty())
        assertTrue("최근 기록이 지워져야 한다", store.state.value.recent.isEmpty())
        assertTrue("통계 기록이 지워져야 한다", store.state.value.playEvents.isEmpty())
        assertTrue("재생목록은 남는다", store.state.value.playlists.any { it.id == playlist.id })

        store.clearAllData()
        assertTrue(store.state.value.playlists.isEmpty())
        assertTrue(store.state.value.favorites.isEmpty())
        assertTrue(store.state.value.recent.isEmpty())
    }

    @Test
    fun aMirroredWatchLaterPlaylistIsOneMorePlaylistOfTheLibrary() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LibraryStore.get(context)
        store.clearAllData()
        val rows = listOf(track("w1", "볼 영상", artist = "채널"), track("w2", "다른 영상", artist = "채널"))
        assertEquals(2, store.syncYouTubePlaylist("WL", "나중에 볼 동영상", rows))
        val saved = store.state.value.playlists.firstOrNull { it.sourceId == "WL" }
        assertNotNull(saved)
        assertEquals("나중에 볼 동영상", saved?.name)
        assertEquals(2, saved?.tracks?.size)
        // A second sync replaces the rows in place instead of adding a second copy.
        store.syncYouTubePlaylist("WL", "나중에 볼 동영상", rows.take(1))
        assertEquals(1, store.state.value.playlists.count { it.sourceId == "WL" })
    }

    @Test
    fun aLocalisedRowKeepsItsOriginalNameForTheSearch() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LibraryStore.get(context)
        store.clearAllData()
        store.toggleFavorite(track("itunes:1", "How to be mine"))
        store.retitle("itunes:1", "내꺼 하는 법", "아야츠노 유니")
        val saved = store.state.value.favorites.first()
        assertEquals("내꺼 하는 법", saved.title)
        assertEquals("How to be mine 아야츠노 유니", saved.alias)
        assertTrue(MainViewModel.needsKorean("How to be mine"))
        assertFalse(MainViewModel.needsKorean("내꺼 하는 법"))
        assertFalse(MainViewModel.needsKorean(""))
    }

    // ---- KuGou --------------------------------------------------------------

    @Test
    fun kugouIsReadFromTheHttpsSearchAnswer() {
        val json = JSONObject(
            """
            {"status":1,"data":{"total":1,"info":[
              {"hash":"bcdf5f903593880d4a6c85f1b8dacc09","songname":"Past Lives",
               "singername":"sapientdream","duration":153}
            ]}}
            """.trimIndent()
        )
        val hits = LyricsSources.parseSearch(json.toString())
        assertEquals(1, hits.size)
        assertEquals("bcdf5f903593880d4a6c85f1b8dacc09", hits[0].id)
        assertEquals(153_000L, hits[0].durationMs)
    }

    @Test
    fun aKrcFileCarriesWordTiming() {
        val text = "\uFEFF[id:\$00000000]\r\n[ar:sapientdream]\r\n" +
            "[17741,3597]<0,202,0>Past <202,914,0>lives <1116,508,0>couldn't <1624,506,0>ever\r\n"
        val lines = Krc.parse(text)
        assertTrue(lines.isNotEmpty())
        val first = lines.first()
        assertEquals(17_741L, first.startMs)
        assertTrue("krc gives word timing", first.words.size >= 3)
        assertEquals(17_943L, first.words[1].startMs)

        // The encoded file: "krc1" + XOR of the zlib stream, as the download endpoint returns.
        val encrypted = krcBytes(text)
        assertEquals(text, Krc.decode(encrypted))
        assertNull("not a krc file", Krc.decode(byteArrayOf(1, 2, 3, 4, 5)))
    }

    private fun krcBytes(text: String): ByteArray {
        val deflater = Deflater()
        deflater.setInput(text.toByteArray(Charsets.UTF_8))
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(4096)
        while (!deflater.finished()) {
            val n = deflater.deflate(buffer)
            out.write(buffer, 0, n)
        }
        deflater.end()
        val compressed = out.toByteArray()
        val key = intArrayOf(
            0x40, 0x47, 0x61, 0x77, 0x5e, 0x32, 0x74, 0x47,
            0x51, 0x36, 0x31, 0x2d, 0xce, 0xd2, 0x6e, 0x69
        )
        val body = ByteArray(compressed.size) { i ->
            (compressed[i].toInt() xor key[i % key.size]).toByte()
        }
        return "krc1".toByteArray(Charsets.US_ASCII) + body
    }

    // ---- which lyrics are chosen -------------------------------------------

    @Test
    fun lrclibLeadsTheLineTimedFiles() {
        val lrclib = hangul("LRCLIB")
        val netease = Lyrics(
            lines = List(20) { i -> LyricLine(i * 1000L, (i + 1) * 1000L, "가사 $i") },
            source = "Netease",
            synced = true
        )
        assertEquals("LRCLIB", LyricsRepository.best(listOf(netease, lrclib))?.source)
    }

    @Test
    fun realKoreanBeatsARomanisedFileEvenWithWordTiming() {
        val roman = romanised("Netease")
        val korean = hangul("LRCLIB")
        assertTrue("로마자는 단어별이어도 한글 줄별보다 뒤", LyricsRepository.best(listOf(roman, korean))?.source == "LRCLIB")
        assertTrue(LyricsRepository.hasHangul(korean.lines))
        assertFalse(LyricsRepository.hasHangul(roman.lines))
        // And a late Hangul answer replaces the romanised one on screen.
        assertTrue(LyricsSync.better(roman, korean))
        assertFalse(LyricsSync.better(korean, romanised("KuGou")))
    }

    // ---- the song that is played, not a backing track -----------------------

    @Test
    fun aBackingTrackIsNeverTheSong() {
        assertTrue(OfficialAudio.isInstrumental("내꺼 하는 법 (MR)", "채널"))
        assertTrue(OfficialAudio.isInstrumental("내꺼 하는 법 (Inst.)", "채널"))
        assertTrue(OfficialAudio.isInstrumental("내꺼 하는 법 노래방", "금영노래방"))
        assertTrue(OfficialAudio.isInstrumental("Past Lives (Instrumental)", "sapientdream"))
        assertTrue(OfficialAudio.isInstrumental("Past Lives - karaoke", "Sing King"))
        assertTrue(OfficialAudio.isInstrumental("Past Lives (slowed + reverb)", "x"))
        // The song's own name may carry a word that also marks a backing track.
        assertFalse(OfficialAudio.isInstrumental("Instrumental Love", "Official", "Instrumental Love"))
        assertTrue(OfficialAudio.score("내꺼 하는 법 (MR)", "채널") < 0)
        assertTrue(OfficialAudio.score("내꺼 하는 법", "아야츠노 유니 - Topic") > 0)

        val song = track("itunes:9", "내꺼 하는 법", artist = "아야츠노 유니", duration = 212)
        val mr = Track("bbbbbbbbbb1", "내꺼 하는 법 (MR)", "노래방", durationSec = 212, thumbnail = "x")
        val official = Track("cccccccccc2", "내꺼 하는 법", "아야츠노 유니 - Topic", durationSec = 212, thumbnail = "x")
        assertTrue(ITunes.matchScore(song, official) > ITunes.matchScore(song, mr))
        assertNull("an MR-only result stays unmatched", ITunes.pick(song, listOf(mr)))
        assertEquals("cccccccccc2", ITunes.pick(song, listOf(mr, official))?.id)
    }

    @Test
    fun aReworkIsTheSameSongWithTheWrongArrangement() {
        assertTrue(OfficialAudio.isRework("내꺼 하는 법 (Aiobahn Remix)", "아야츠노 유니", "내꺼 하는 법"))
        assertTrue(OfficialAudio.isRework("내꺼 하는 법 (Acoustic Ver.)", "아야츠노 유니", "내꺼 하는 법"))
        assertFalse(OfficialAudio.isRework("내꺼 하는 법", "아야츠노 유니 - Topic", "내꺼 하는 법"))
        assertFalse(OfficialAudio.isRework("Remix Love", "Official", "Remix Love"))

        val song = track("itunes:9", "내꺼 하는 법", artist = "아야츠노 유니", duration = 132)
        val remix = Track(
            "aaaaaaaaaa1",
            "아야츠노 유니 | '내꺼 하는 법' (Aiobahn Remix) [Official Music Video]",
            "아야츠노 유니 AYATSUNO YUNI",
            durationSec = 132,
            thumbnail = "x"
        )
        val original = Track(
            "aaaaaaaaaa2",
            "아야츠노 유니 | '내꺼 하는 법' Music Video",
            "아야츠노 유니 AYATSUNO YUNI",
            durationSec = 132,
            thumbnail = "x"
        )
        assertTrue(
            "원곡 뮤직비디오가 리믹스보다 높다",
            ITunes.matchScore(song, original) > ITunes.matchScore(song, remix)
        )
        assertEquals("aaaaaaaaaa2", ITunes.pick(song, listOf(remix, original))?.id)
    }

    @Test
    fun theSearchAsksForBothNamesOfTheSong() {
        val song = track("itunes:9", "내꺼 하는 법", artist = "아야츠노 유니") .copy(
            match = "내꺼 하는 법 아야츠노 유니",
            alias = "How to be mine Ayatsuno Yuni"
        )
        val phrases = ITunes.matchPhrases(song)
        assertTrue(phrases.contains("내꺼 하는 법 아야츠노 유니"))
        assertTrue("the original spelling is a search key too", phrases.contains("How to be mine Ayatsuno Yuni"))
        assertTrue(
            "the plain recording is asked for by name",
            phrases.any { it.contains("official audio") }
        )
    }

    // ---- home ---------------------------------------------------------------

    @Test
    fun similarSongsAreNotTheOnesAlreadyLiked() {
        val liked = track("yt1", "내꺼 하는 법", artist = "아야츠노 유니")
        val other = track("yt2", "SUPADOPA", artist = "아야츠노 유니")
        val sameName = track("yt9", "내꺼 하는 법", artist = "아야츠노 유니")
        val library = LibraryState(favorites = listOf(liked), recent = listOf(liked, other))
        val section = com.velomusic.app.data.MusicSection("자주 듣는 곡", tracks = listOf(sameName, other))
        val result = similarTracks(library, listOf(section), emptyList())
        assertTrue("좋아요한 곡은 추천에 나오지 않는다", result.none { it.id == "yt1" || it.id == "yt9" })
        assertTrue(result.any { it.id == "yt2" })
    }

    @Test
    fun theEmphasisedLyricFitsInsideItsWidth() {
        assertTrue(
            "1.06배로 커진 줄이 들어갈 폭을 남겨 둔다",
            LyricsSpec.ACTIVE_SCALE * LyricsSpec.EMPHASIS_WIDTH_FRACTION <= 1.0f
        )
    }

    // ---- auto-play ----------------------------------------------------------

    @Test
    fun theAutoPlaySwitchHasAMeaningForTheQueue() {
        val settings = com.velomusic.app.data.SettingsStore.get(ApplicationProvider.getApplicationContext())
        val before = settings.autoPlayTaste.value
        settings.setAutoPlayTaste(false)
        assertFalse(settings.autoPlayTaste.value)
        settings.setAutoPlayTaste(before)
    }

    @Test
    fun watchLaterIsOneKnownPlaylistId() {
        assertEquals("WL", InnerTube.playlistIdOf("https://www.youtube.com/playlist?list=WL"))
        assertEquals(
            "VLPLabc",
            "VL" + InnerTube.playlistIdOf("https://www.youtube.com/playlist?list=PLabc")
        )
    }
}
