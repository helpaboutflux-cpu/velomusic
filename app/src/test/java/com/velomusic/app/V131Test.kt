package com.velomusic.app

import com.velomusic.app.audio.AudioEffects
import com.velomusic.app.data.PlaylistBuilder
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.Netease
import com.velomusic.app.player.QueuePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What 1.3.1 adds that can be checked without a phone: the queue plan that keeps catalogue
 * rows out of the player, the rule that a line without word times is not swept word by
 * word, the extra lyric and chart sources, the one-tap playlist, and the equaliser mapping.
 */
class V131Test {

    private fun song(id: String, title: String = "곡", artist: String = "가수", match: String? = null) =
        Track(id = id, title = title, artist = artist, kind = TrackKind.MUSIC, match = match)

    // ---- queue plan ------------------------------------------------------

    @Test
    fun catalogueRowsAreShownButNeverHandedToThePlayer() {
        val list = listOf(
            song("AAAAAAAAAAA", "재생 가능"),
            song("itunes:123", "분석 중", match = "곡 가수"),
            song("BBBBBBBBBBB", "다음 곡")
        )
        val plan = QueuePlan.of(list, 1)
        assertEquals(3, plan.queue.size)
        assertEquals(1, plan.startIndex)
        // The tapped row is still a catalogue row: no timeline index at all.
        assertEquals(-1, plan.playerStartIndex)
        assertEquals(2, plan.queue.count { QueuePlan.isPlayable(it) })
    }

    @Test
    fun aPlayableStartMapsToItsIndexInTheShorterTimeline() {
        val list = listOf(
            song("itunes:1", "첫 행", match = "첫 행 가수"),
            song("AAAAAAAAAAA", "둘째 행"),
            song("itunes:2", "셋째 행", match = "셋째 행 가수"),
            song("BBBBBBBBBBB", "넷째 행")
        )
        val plan = QueuePlan.of(list, 3)
        assertEquals(3, plan.startIndex)
        assertEquals(1, plan.playerStartIndex)
        assertEquals(2, plan.queue.count { QueuePlan.isPlayable(it) })
    }

    @Test
    fun localFilesAndBlankRowsAreHandled() {
        val local = Track(id = "local:1", title = "내 파일", artist = "", localPath = "/x/y.mp3")
        assertTrue(QueuePlan.isPlayable(local))
        assertFalse(QueuePlan.isPlayable(song("", "빈 id")))
        assertFalse(QueuePlan.isPlayable(song("not-a-video-id", "잘못된 id")))
        val plan = QueuePlan.of(listOf(song(""), local), 0)
        assertEquals(1, plan.queue.size)
        assertEquals("local:1", plan.startTrack?.id)
        assertEquals(0, plan.playerStartIndex)
        assertEquals(-1, QueuePlan.of(emptyList(), 0).playerStartIndex)
    }

    @Test
    fun aResolvedRowLandsWhereTheScreenShowsIt() {
        val queue = listOf(
            song("AAAAAAAAAAA"),
            song("itunes:9", match = "x"),
            song("BBBBBBBBBBB"),
            song("itunes:10", match = "y")
        )
        // Three playable rows sit above the row at index 3 once it resolves.
        assertEquals(2, QueuePlan.playerPositionOf(queue, 3))
        assertEquals(0, QueuePlan.playerPositionOf(queue, 0))
    }

    @Test
    fun recommendationsAreWhatComesAfterTheCurrentSong() {
        val a = song("AAAAAAAAAAA")
        val b = song("BBBBBBBBBBB")
        val c = song("itunes:3", match = "z")
        val queue = listOf(a, c, b)
        assertEquals(listOf(b.id), QueuePlan.recommendationsFor(queue, 0).map { it.id })
        assertTrue(QueuePlan.recommendationsFor(queue, 2).isEmpty())
    }

    // ---- lyrics: no invented word sweep ---------------------------------

    @Test
    fun aLineFileIsNotSweptWordByWord() {
        val file = """
            [00:10.00]첫 번째 줄
            [00:15.00]두 번째 줄
            [00:20.00]세 번째 줄
        """.trimIndent()
        val lines = Lrc.parse(file)
        assertEquals(3, lines.size)
        assertTrue(lines.none { it.hasWords })
        assertFalse(lines.any { Lrc.usesWordSweep(it) })
        assertFalse(Lyrics(lines, "LRCLIB", synced = true).hasWordTiming)
    }

    @Test
    fun enhancedLrcKeepsItsRealWordTimes() {
        val file = "[00:10.00]<00:10.00>오늘<00:10.80>도 <00:11.40>비가"
        val line = Lrc.parse(file).first()
        assertTrue(line.hasWords)
        assertTrue(Lrc.usesWordSweep(line))
        assertEquals(3, line.words.size)
        assertEquals(10_000L, line.words.first().startMs)
    }

    // ---- extra lyric source ---------------------------------------------

    @Test
    fun neteaseYrcGivesRealWordTiming() {
        val yrc = """
            [10000,3000](10000,500,0)가 (10500,400,0)나
            [14000,2000](14000,600,0)다
        """.trimIndent()
        val lines = Netease.parseYrc(yrc)
        assertEquals(2, lines.size)
        assertTrue(lines[0].hasWords)
        assertEquals(10_000L, lines[0].startMs)
        assertEquals(2, lines[0].words.size)
        assertEquals("가 나", lines[0].text)
        assertFalse(lines[1].words.size >= 2)
    }

    @Test
    fun neteaseSearchReadsSongsAndSkipsEmptyRows() {
        val json = """
            {"result":{"songs":[
              {"id":83487317,"name":"Love poem","duration":217053,
               "artists":[{"name":"아이유"}]},
              {"id":0,"name":"","artists":[]}
            ]}}
        """.trimIndent()
        val hits = Netease.parseSearch(json)
        assertEquals(1, hits.size)
        assertEquals(83487317L, hits[0].id)
        assertEquals("아이유", hits[0].artist)
        assertEquals(217053L, hits[0].durationMs)
        assertTrue(Netease.parseSearch("nonsense").isEmpty())
    }

    // ---- chart without a VPN --------------------------------------------

    @Test
    fun appleMostPlayedChartBecomesPlayableRows() {
        val json = """
            {"feed":{"results":[
              {"artistName":"아일릿","id":"6818511627","name":"체포하겠어",
               "artworkUrl100":"https://is1-ssl.mzstatic.com/image/thumb/a/100x100bb.jpg"},
              {"artistName":"","id":"2","name":"두 번째"}
            ]}}
        """.trimIndent()
        val songs = ITunes.parseChart(json)
        assertEquals(2, songs.size)
        assertEquals("itunes:6818511627", songs[0].id)
        assertEquals("체포하겠어", songs[0].title)
        assertEquals("아일릿", songs[0].artist)
        assertTrue(songs[0].thumbnail!!.contains("600x600bb"))
        assertTrue(songs[0].needsMatch)
        assertEquals("Various Artists", songs[1].artist)
    }

    @Test
    fun theLegacyRssChartIsReadToo() {
        val json = """
            {"feed":{"entry":[
              {"im:name":{"label":"밤편지"},"im:artist":{"label":"아이유"},
               "im:collection":{"im:name":{"label":"Palette"}},
               "im:image":[{"label":"https://x/55x55bb.jpg","attributes":{"height":"55"}},
                           {"label":"https://x/170x170bb.jpg","attributes":{"height":"170"}}],
               "id":{"attributes":{"im:id":"999"},"label":"https://music.apple.com/x"}}
            ]}}
        """.trimIndent()
        val songs = ITunes.parseRssChart(json)
        assertEquals(1, songs.size)
        assertEquals("itunes:999", songs[0].id)
        assertEquals("Palette", songs[0].album)
        assertTrue(songs[0].thumbnail!!.contains("600x600bb"))
    }

    // ---- one-tap playlist ------------------------------------------------

    @Test
    fun thePlaylistStartsWithTheSongAndKeepsOrder() {
        val now = song("AAAAAAAAAAA", "지금 곡")
        val up = listOf(song("BBBBBBBBBBB", "다음"), song("CCCCCCCCCCC", "그 다음"))
        val tracks = PlaylistBuilder.tracks(now, up)
        assertEquals(listOf("지금 곡", "다음", "그 다음"), tracks.map { it.title })
        assertEquals("지금 곡 믹스", PlaylistBuilder.name(now))
        assertEquals("지금 재생 믹스", PlaylistBuilder.name(null))
    }

    @Test
    fun thePlaylistDropsDuplicatesAndHasACeiling() {
        val now = song("AAAAAAAAAAA", "지금 곡")
        val up = listOf(song("AAAAAAAAAAA", "지금 곡"), song("BBBBBBBBBBB")) +
            (0 until 50).map { song("VIDEOID%03d".format(it)) }
        val tracks = PlaylistBuilder.tracks(now, up, max = 10)
        assertEquals(10, tracks.size)
        assertEquals(1, tracks.count { it.id == "AAAAAAAAAAA" })
        assertTrue(PlaylistBuilder.tracks(now, emptyList()).size == 1)
    }

    // ---- equaliser -------------------------------------------------------

    @Test
    fun fiveTargetsMapOntoWhateverBandsTheDeviceHas() {
        val five = AudioEffects.mapBands(intArrayOf(60, 230, 910, 3600, 14000))
        assertEquals(listOf(0, 1, 2, 3, 4), five.toList())
        // A ten-band device still gets one band per target, in order and without repeats.
        val ten = AudioEffects.mapBands(
            intArrayOf(31, 60, 120, 230, 470, 910, 1800, 3600, 7200, 14000)
        )
        assertEquals(5, ten.size)
        assertEquals(1, ten[0])
        assertEquals(9, ten[4])
        assertTrue(AudioEffects.mapBands(intArrayOf(100)).all { it == 0 })
    }

    @Test
    fun presetsAndBandsStayInsideTheEffectRange() {
        AudioEffects.presets.forEach { preset ->
            assertEquals(AudioEffects.targetFrequencies.size, preset.levels.size)
            preset.millibels().forEach { level ->
                assertTrue(level in -1500..1500)
            }
        }
        assertTrue(AudioEffects.presets.any { it.name == "기본" })
        assertEquals(0, AudioEffects.presets.first { it.name == "기본" }.millibels().maxOrNull() ?: 99)
    }

    @Test
    fun aMissingLyricIsSimplyAbsent() {
        assertNull(Lrc.parse("[00:00]").firstOrNull())
        assertTrue(Lrc.parseJson3("not json").isEmpty())
    }
}
