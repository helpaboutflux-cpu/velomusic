package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.StreamResolver
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Live checks against the real services. These are slow, network bound and on purpose:
 * the app must be verified against the actual YouTube / LRCLIB replies from the build
 * machine, not only against fixtures.
 */
class LiveExtractionTest {

    private val testVideo = "dQw4w9WgXcQ"

    // ------------------------------------------------------------------
    // Parsing, offline
    // ------------------------------------------------------------------

    @Test
    fun lrcLineAndWordTimestamps() {
        val text = """
            [ar:Test]
            [00:12.00]First line here
            [00:15.50]<00:15.50>Word <00:16.20>level <00:17.00>sync
            [00:20.00][00:40.00]Repeated line
        """.trimIndent()
        val lines = Lrc.parse(text)
        assertEquals(4, lines.size)
        assertEquals(12_000L, lines[0].startMs)
        assertEquals("First line here", lines[0].text)
        assertTrue(lines[1].words.size >= 3)
        assertEquals(15_500L, lines[1].words[0].startMs)
        assertEquals(16_200L, lines[1].words[1].startMs)
        assertEquals("Repeated line", lines[2].text)
        assertEquals(40_000L, lines[3].startMs)
        assertTrue(lines[0].endMs >= 15_000L)
    }

    @Test
    fun json3WordTimestamps() {
        val json = """
            {"events":[
              {"tStartMs":320,"dDurationMs":14260,"segs":[{"utf8":"[Music]"}]},
              {"tStartMs":18800,"dDurationMs":7160,"segs":[
                 {"utf8":"We're"},{"utf8":" no","tOffsetMs":239},
                 {"utf8":" strangers","tOffsetMs":559},{"utf8":" to","tOffsetMs":1040},
                 {"utf8":" love","tOffsetMs":1800}]}
            ]}
        """.trimIndent()
        val lines = Lrc.parseJson3(json)
        assertEquals(2, lines.size)
        val line = lines[1]
        assertEquals("We're no strangers to love", line.text)
        assertEquals(5, line.words.size)
        assertEquals(19_039L, line.words[1].startMs)
        assertTrue(line.words[1].endMs > line.words[1].startMs)
    }

    @Test
    fun titleCleanup() {
        val t = Track("x", "아이유(IU) - 좋은 날 (Official Video) [MV]", "1theK", kind = TrackKind.VIDEO)
        val candidates = LyricsRepository.candidates(t)
        assertTrue(candidates.any { it.first.contains("좋은 날") })
        assertTrue(candidates.any { it.first.contains("Official") == false })
    }

    // ------------------------------------------------------------------
    // LRCLIB
    // ------------------------------------------------------------------

    @Test
    fun lrclibGivesSyncedLyrics() = runBlocking {
        val track = Track(
            id = "lrclib-test",
            title = "좋은 날",
            artist = "IU",
            durationSec = 236,
            kind = TrackKind.MUSIC
        )
        val lyrics = LyricsRepository.load(track)
        assertNotNull(lyrics)
        assertTrue("synced lyrics expected", lyrics!!.synced)
        assertTrue(lyrics.lines.size > 10)
        println("LRCLIB source=${lyrics.source} lines=${lyrics.lines.size} first=${lyrics.lines.first().text}")
    }

    // ------------------------------------------------------------------
    // InnerTube player
    // ------------------------------------------------------------------

    @Test
    fun playerReturnsPlayableAudioAndVideo() {
        InnerTube.warmUp()
        val data = InnerTube.playerBlocking(testVideo)
        assertTrue("player playable: ${data.reason}", data.playable)
        assertTrue("audio formats", data.audio.isNotEmpty())
        val audio = StreamResolver.chooseAudio(data)
        assertNotNull(audio)
        assertTrue(audio!!.url!!.startsWith("http"))
        println("title=${data.title} audio=${audio.itag} ${audio.mime} ${audio.bitrate}")
        println("progressive=${data.progressive.map { it.itag }} captions=${data.captions.size}")

        // fetch the first bytes to prove the URL is really playable
        val request = Request.Builder()
            .url(audio.url!!)
            .header("Range", "bytes=0-65535")
            .build()
        val response = com.velomusic.app.net.Http.client.newCall(request).execute()
        response.use {
            assertTrue("http ${it.code}", it.code == 200 || it.code == 206)
            val bytes = it.body?.bytes()
            assertNotNull(bytes)
            assertTrue((bytes?.size ?: 0) > 1000)
            println("downloaded ${bytes!!.size} bytes, mime=${it.header("Content-Type")}")
        }
    }

    @Test
    fun playerHasProgressiveVideoForVideoMode() {
        InnerTube.warmUp()
        val data = InnerTube.playerBlocking(testVideo)
        val video = StreamResolver.chooseVideo(data)
        assertNotNull("progressive video stream", video)
        println("progressive video itag=${video!!.itag} ${video.quality} ${video.mime}")
    }

    @Test
    fun captionsParseFromRealVideo() {
        InnerTube.warmUp()
        val captions = InnerTube.captionTracks(testVideo)
        assertTrue("caption tracks", captions.isNotEmpty())
        var maxLines = 0
        var maxWords = 0
        for (caption in captions) {
            val json = InnerTube.captionsJson3(caption) ?: continue
            val lines = Lrc.parseJson3(json)
            if (lines.isEmpty()) continue
            maxLines = maxOf(maxLines, lines.size)
            maxWords = maxOf(maxWords, lines.maxOf { it.words.size })
            if (caption.kind == "asr") {
                assertTrue("word level captions", lines.any { it.words.size > 2 })
            }
            println("caption ${caption.language}/${caption.kind}: lines=${lines.size} maxWords=${lines.maxOf { it.words.size }}")
        }
        assertTrue("caption lines", maxLines > 5)
        assertTrue("some words", maxWords > 2)
        println("max lines=$maxLines maxWords=$maxWords")
    }

    // ------------------------------------------------------------------
    // YouTube Music
    // ------------------------------------------------------------------

    @Test
    fun musicSearchFindsSongs() = runBlocking {
        val songs = InnerTube.musicSearch("아이유 좋은 날")
        assertTrue("music results", songs.size > 3)
        assertTrue(songs.all { it.id.length == 11 })
        assertTrue(songs.any { it.title.contains("좋은") })
        println(songs.take(3).joinToString("\n") { "${it.title} - ${it.artist} (${it.id}) ${it.durationSec}s" })
    }

    @Test
    fun musicHomeAndChartsLoad() = runBlocking {
        val home = InnerTube.musicHome()
        assertTrue("home sections", home.isNotEmpty())
        println("home: " + home.joinToString { "${it.title}(${it.tracks.size} tracks/${it.cards.size} cards)" })

        val charts = InnerTube.musicCharts()
        assertTrue("charts sections", charts.isNotEmpty())
        assertTrue("chart cards", charts.flatMap { it.cards }.isNotEmpty())

        val songs = InnerTube.chartPlaylistTracks()
        assertTrue("chart playlist songs", songs.size >= 10)
        assertTrue(songs.all { it.id.length == 11 })
        println("chart songs: ${songs.size} first=${songs.first().title} / ${songs.first().artist}")
    }

    @Test
    fun musicAlbumBrowseLoadsTracks() = runBlocking {
        val cards = InnerTube.musicCharts().flatMap { it.cards }.filter { it.pageType.contains("ALBUM") }
        assertTrue("album cards", cards.isNotEmpty())
        val album = InnerTube.musicBrowse(cards.first().id)
        assertTrue("album title", album.title.isNotBlank())
        assertTrue("album tracks", album.tracks.isNotEmpty())
        assertTrue(album.tracks.first().id.length == 11)
        println("album '${album.title}' by ${album.subtitle}: ${album.tracks.size} tracks")
    }

    @Test
    fun musicLyricsPage() = runBlocking {
        val song = InnerTube.musicSearch("아이유 좋은 날").firstOrNull { it.title.contains("좋은") }
        assertNotNull(song)
        val text = InnerTube.musicLyrics(song!!.id)
        assertNotNull("lyrics text", text)
        assertTrue((text ?: "").length > 50)
        println("music lyrics chars=${text!!.length}")
    }

    // ------------------------------------------------------------------
    // NewPipeExtractor
    // ------------------------------------------------------------------

    @Test
    fun newPipeSearchReturnsVideosChannelsPlaylists() = runBlocking {
        val result = YouTubeSource.search("아이유")
        assertTrue("videos", result.videos.isNotEmpty())
        println("videos=${result.videos.size} channels=${result.channels.size} playlists=${result.playlists.size}")
        println(result.videos.take(3).joinToString("\n") { "${it.title} | ${it.artist} | ${it.id}" })
        assertTrue(result.videos.first().id.length == 11)
    }

    @Test
    fun newPipeChannelAndPlaylist() = runBlocking {
        val search = YouTubeSource.search("1theK")
        val channel = search.channels.firstOrNull()
        if (channel != null) {
            val collection = YouTubeSource.channel(channel.url)
            assertTrue("channel tracks", collection.tracks.isNotEmpty())
            println("channel ${collection.title}: ${collection.tracks.size}")
        }
        val playlist = search.playlists.firstOrNull()
        if (playlist != null) {
            val collection = YouTubeSource.playlist(playlist.url)
            assertTrue("playlist tracks", collection.tracks.isNotEmpty())
            println("playlist ${collection.title}: ${collection.tracks.size}")
        }
    }

    @Test
    fun newPipeStreamFallbackGivesAudioUrl() = runBlocking {
        val stream = YouTubeSource.streams(testVideo)
        assertNotNull(stream)
        assertTrue("npe audio", stream!!.audio.isNotEmpty())
        assertTrue(stream.audio.first().url.startsWith("http"))
        println("npe audio=${stream.audio.size} video=${stream.video.size} subs=${stream.subtitles.size}")
    }

    @Test
    fun trendingVideosLoad() = runBlocking {
        val videos = InnerTube.trendingVideos()
        assertTrue("trending videos", videos.isNotEmpty())
        assertTrue(videos.first().thumbnail!!.contains("i.ytimg.com"))
        println("trending videos=${videos.size} first=${videos.first().title}")
    }

    @Test
    fun shortsChipKeepsOnlyShortVideos() = runBlocking {
        val shorts = YouTubeSource.search("아이유", YouTubeSource.Filter.SHORTS)
        println("shorts=${shorts.videos.size} kinds=${shorts.videos.map { it.kind }.distinct()}")
        shorts.videos.take(3).forEach { println("  ${it.title} | ${it.durationSec}s | ${it.thumbnail}") }
        assertTrue("every chip result is a short", shorts.videos.all { it.kind == TrackKind.SHORT })
        // YouTube sometimes answers without a shorts shelf at all (and rate limits the
        // build machine), so an empty answer is reported rather than failed.
        println("shorts shelf ${if (shorts.videos.isEmpty()) "empty" else "present"}")
    }

    /** The channel filter must hand back channels only, and the channel page its tabs. */    @Test
    fun channelFilterAndChannelPage() = runBlocking {
        val filtered = YouTubeSource.search("1theK", YouTubeSource.Filter.CHANNELS)
        assertTrue("channel results", filtered.channels.isNotEmpty())
        assertTrue("no videos on the channel chip", filtered.videos.isEmpty())
        println("channel hits=${filtered.channels.size} first=${filtered.channels.first().name}")

        val url = filtered.channels.first().url
        val details = YouTubeSource.channelDetails(url)
        assertTrue("channel name", details.name.isNotBlank())
        assertTrue("channel avatar", !details.avatar.isNullOrBlank())
        assertTrue("channel tabs ${details.tabs.map { it.title }}", details.tabs.isNotEmpty())
        assertTrue(
            "a tab with content",
            details.tabs.any { it.tracks.isNotEmpty() || it.playlists.isNotEmpty() }
        )
        println(
            "channel ${details.name} subs=${details.subscriberText} " +
                "banner=${details.banner != null} tabs=" +
                details.tabs.joinToString { "${it.title}:${it.tracks.size}/${it.playlists.size}" }
        )
    }
}
