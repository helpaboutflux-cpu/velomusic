package com.velomusic.app

import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.net.RadioFilter
import com.velomusic.app.ui.PhoneView
import com.velomusic.app.ui.PlayerPages
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v2.0.2: the official recording only, and the player's pages in their new order.
 *
 * The gate is the point of this release: a search, a match and a queue only ever hold the
 * label's recording of a song - a YouTube Music row, an artist's `- Topic` channel, the
 * label's own audio or music video, the artist's channel - and a live stage, a fancam, a
 * cover, a remix, a backing track or a re-upload is never the answer, even when it is the
 * only upload of the title. The player's pages are the other half: 가사, then 다음 재생,
 * then 아티스트 정보, then 자세히 last, and the row wraps both ways.
 */
class V202Test {

    private fun track(
        id: String,
        title: String,
        artist: String,
        duration: Long = 0,
        channel: String? = null,
        kind: TrackKind = TrackKind.MUSIC
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = duration,
        kind = kind,
        sourceChannel = channel
    )

    // ---- what is the recording ------------------------------------------

    @Test
    fun aTopicChannelIsTheRecordingWhateverItsTitle() {
        assertTrue(OfficialAudio.isOfficialMusic("Live Forever", "Oasis - Topic", "Oasis"))
        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어", "아일릿 - Topic", "아일릿"))
    }

    @Test
    fun aLiveStageIsNeverTheRecording() {
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 (Live)", "SBS Kpop", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 직캠", "MBCkpop", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어", "KBS Kpop", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("Dynamite (Live at the Grammys)", "BTS", "BTS"))
        assertFalse(OfficialAudio.isOfficialMusic("Butter (M Countdown)", "Mnet", "BTS"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 콘서트", "아일릿", "아일릿"))
    }

    @Test
    fun theShowNamesOfThisYearAreStagesToo() {
        assertFalse(OfficialAudio.isOfficialMusic("사건의 지평선", "리무진서비스", "윤하"))
        assertFalse(OfficialAudio.isOfficialMusic("사건의 지평선 (Live)", "KBS Kpop", "윤하"))
        assertFalse(OfficialAudio.isOfficialMusic("사건의 지평선", "NPR Music", "윤하"))
        assertFalse(OfficialAudio.isOfficialMusic("사건의 지평선", "더 시즌즈", "윤하"))
    }

    @Test
    fun theLabelsOwnUploadIsTheRecording() {
        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어 (Official Video)", "아일릿", "아일릿"))
        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어", "HYBE LABELS", "아일릿"))
        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어", "1thek (원더케이)", "아일릿"))
        assertTrue(OfficialAudio.isOfficialMusic("체포하겠어", "아일릿 AYATSUNO YUNI", "아일릿"))
    }

    @Test
    fun aCoverARemixAndAKaraokeFileAreNeverTheSong() {
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 cover", "Some Channel", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 (Remix)", "아일릿", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 (Inst.)", "아일릿", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어", "TJ 노래방", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 MR제거", "아일릿", "아일릿"))
    }

    @Test
    fun aClipAboutTheSongIsNotTheSong() {
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 리액션", "아일릿", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 티저", "아일릿", "아일릿"))
        assertFalse(OfficialAudio.isOfficialMusic("체포하겠어 인터뷰", "아일릿", "아일릿"))
    }

    @Test
    fun aCatalogueRowHasNoChannelAndIsTrusted() {
        // A YouTube Music row: the id is a released song and no uploader is carried.
        assertTrue(OfficialAudio.isOfficialRecording(track("AAAAAAAAAAA", "체포하겠어", "아일릿")))
        // A row that came from the web search carries its uploader, and it is judged.
        assertFalse(
            OfficialAudio.isOfficialRecording(
                track("BBBBBBBBBBB", "체포하겠어 (Live)", "SBS Kpop", channel = "SBS Kpop")
            )
        )
    }

    @Test
    fun theArtistChannelIsNotMistakenForAStage() {
        // A band whose name looks like a channel name is still the artist.
        assertTrue(OfficialAudio.isOfficialMusic("Butter", "BTS", "BTS"))
        assertTrue(
            OfficialAudio.isOfficialMusic(
                "아야츠노 유니 | '내꺼 하는 법' Music Video",
                "아야츠노 유니 AYATSUNO YUNI",
                "아야츠노 유니"
            )
        )
    }

    // ---- the matching picker -------------------------------------------

    @Test
    fun aSongWithOnlyALiveStageIsLeftUnmatched() {
        val song = track("itunes:1", "체포하겠어", "아일릿", 236)
        val live = track("LLLLLLLLLLL", "체포하겠어 (Live)", "SBS Kpop", 240, "SBS Kpop")
        val fancam = track("FFFFFFFFF01", "체포하겠어 직캠", "MBCkpop", 236, "MBCkpop")
        assertNull(OfficialSources.pick(song, listOf(live)))
        assertNull(OfficialSources.pick(song, listOf(live, fancam)))
        assertNull(ITunes.pick(song, listOf(live, fancam)))
    }

    @Test
    fun theLabelsAudioWinsOverTheStageAndTheVideo() {
        val song = track("itunes:2", "체포하겠어", "아일릿", 236)
        val live = track("LLLLLLLLLLL", "체포하겠어 (Live)", "SBS Kpop", 240, "SBS Kpop")
        val video = track("VVVVVVVVVVV", "체포하겠어 (Official Video)", "아일릿", 236, "아일릿")
        val audio = track("AAAAAAAAAAA", "체포하겠어", "아일릿 - Topic", 236, "아일릿 - Topic")
        assertEquals("AAAAAAAAAAA", OfficialSources.pick(song, listOf(live, video, audio))?.id)
        assertEquals("AAAAAAAAAAA", ITunes.pick(song, listOf(live, video, audio))?.id)
        // Without the audio, the label's own video is the next best thing.
        assertEquals("VVVVVVVVVVV", ITunes.pick(song, listOf(live, video))?.id)
    }

    @Test
    fun aStageThatWasRememberedIsNotPlayed() {
        OfficialSources.clearForTest()
        // 2.0.1 could settle a song on a stage when the official audio was missing.
        OfficialSources.remember(
            track("LLLLLLLLLLL", "체포하겠어 (Live)", "SBS Kpop", 240, "SBS Kpop")
        )
        val row = track("itunes:3", "체포하겠어", "아일릿", 236)
        assertNull("a remembered stage is not a recording", OfficialSources.entryFor(row))
        assertEquals("itunes:3", OfficialSources.canonical(row).id)
    }

    @Test
    fun aQueueNeverContinuesWithAPerformance() {
        // The song that is playing is a different one: these are the candidates for it.
        val current = track("AAAAAAAAAAA", "밤편지", "아이유", 258)
        val live = track("LLLLLLLLLLL", "체포하겠어 (Live)", "SBS Kpop", 240, "SBS Kpop")
        val cover = track("CCCCCCCCCCC", "체포하겠어 cover", "Some Channel", 236, "Some Channel")
        val audio = track("TTTTTTTTTTT", "체포하겠어", "아일릿 - Topic", 236, "아일릿 - Topic")
        assertFalse(RadioFilter.keeps(live, current))
        assertFalse(RadioFilter.keeps(cover, current))
        assertTrue(RadioFilter.keeps(audio, current))
    }

    @Test
    fun theScoreNeverLetsAStageOutrankTheAudio() {
        val song = track("itunes:4", "체포하겠어", "아일릿", 236)
        val live = track("LLLLLLLLLLL", "체포하겠어 (Live)", "SBS Kpop", 240, "SBS Kpop")
        val audio = track("AAAAAAAAAAA", "체포하겠어", "아일릿 - Topic", 236, "아일릿 - Topic")
        assertTrue(ITunes.matchScore(song, audio) > ITunes.matchScore(song, live) + 40)
    }

    // ---- the lyric sources ------------------------------------------------

    @Test
    fun theQqSearchAnswerBecomesHits() {
        val json = """
            {"code":0,"data":{"song":{"list":[
              {"songmid":"004GusH53fGeg2","songname":"You're Under Arrest","interval":181,
               "singer":[{"name":"ILLIT (아일릿)"}]},
              {"songmid":"","songname":"no id"},
              {"songmid":"001CNBre2bXU5q","songname":"출근 전 오분","interval":155,
               "singer":[{"name":"moodJB"},{"name":"다른 사람"}]}
            ]}}}
        """.trimIndent()
        val hits = com.velomusic.app.net.QqMusic.parseSearch(json)
        assertEquals(2, hits.size)
        assertEquals("004GusH53fGeg2", hits[0].mid)
        assertEquals("ILLIT (아일릿)", hits[0].artist)
        assertEquals(181_000L, hits[0].durationMs)
        assertEquals("moodJB, 다른 사람", hits[1].artist)
        assertEquals(0, com.velomusic.app.net.QqMusic.parseSearch("not json").size)
    }

    // ---- the player's pages ---------------------------------------------

    @Test
    fun theDetailsPageIsTheLastOne() {
        assertEquals(PhoneView.Info, PlayerPages.order.last())
        assertEquals(
            listOf(PhoneView.Player, PhoneView.Lyrics, PhoneView.Queue, PhoneView.Artist, PhoneView.Info),
            PlayerPages.order
        )
    }

    @Test
    fun theTourWrapsBothWays() {
        // From the player, forward is the lyrics; back is the details page at the end.
        assertEquals(PhoneView.Lyrics, PlayerPages.next(PhoneView.Player))
        assertEquals(PhoneView.Info, PlayerPages.previous(PhoneView.Player))
        // From the last page, forward comes home.
        assertEquals(PhoneView.Player, PlayerPages.next(PhoneView.Info))
        assertEquals(PhoneView.Artist, PlayerPages.previous(PhoneView.Info))
        // Every page can be left in both directions, and every step is a step.
        PlayerPages.order.forEach { view ->
            assertEquals((PlayerPages.index(view) + 1) % PlayerPages.order.size, PlayerPages.index(PlayerPages.next(view)))
            assertEquals(
                (PlayerPages.index(view) - 1 + PlayerPages.order.size) % PlayerPages.order.size,
                PlayerPages.index(PlayerPages.previous(view))
            )
        }
    }

    @Test
    fun theSlideFollowsTheShorterWayRound() {
        assertTrue("player to lyrics is forward", PlayerPages.isForward(PhoneView.Player, PhoneView.Lyrics))
        assertFalse("player to details is back", PlayerPages.isForward(PhoneView.Player, PhoneView.Info))
        assertTrue("details to player is forward", PlayerPages.isForward(PhoneView.Info, PhoneView.Player))
        assertFalse("lyrics to player is back", PlayerPages.isForward(PhoneView.Lyrics, PhoneView.Player))
    }

    @Test
    fun everyPageHasItsFootLabel() {
        assertEquals("가사", PlayerPages.label(PhoneView.Lyrics))
        assertEquals("다음 재생", PlayerPages.label(PhoneView.Queue))
        assertEquals("아티스트 정보", PlayerPages.label(PhoneView.Artist))
        assertEquals("자세히", PlayerPages.label(PhoneView.Info))
        assertEquals("기본 플레이어", PlayerPages.label(PhoneView.Player))
    }
}
