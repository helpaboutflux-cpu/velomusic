package com.velomusic.app

import com.velomusic.app.data.HtmlText
import com.velomusic.app.data.MomentShelf
import com.velomusic.app.data.MusicLink
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.ShelfRange
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Charts
import com.velomusic.app.player.QueuePlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Calendar

/**
 * v2.9.0: a YouTube Music link that opens the app, the queue's next-song key and its swipe,
 * a song listed once, the flat Moment banner and its YouTube rows, the chart's cut save key
 * and the entity in a title, and the artist page's two shelves.
 *
 * Each test holds one of those rules still, so a later change that breaks it fails here
 * instead of on the phone.
 */
@RunWith(RobolectricTestRunner::class)
class V290Test {

    private fun track(
        id: String,
        title: String,
        artist: String = "가수",
        kind: TrackKind = TrackKind.MUSIC,
        match: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        kind = kind,
        match = match,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    )

    // ------------------------------------------------------------------
    // 1. music.youtube.com links
    // ------------------------------------------------------------------

    @Test
    fun aWatchLinkIsTheSongItNames() {
        val link = MusicLink.parse(
            "https://music.youtube.com/watch?v=dQw4w9WgXcQ&list=RDAMVMdQw4w9WgXcQ&index=2"
        )
        assertEquals(MusicLink.Song("dQw4w9WgXcQ"), link)
    }

    @Test
    fun aPlaylistLinkIsThatPlaylist() {
        assertEquals(
            MusicLink.Playlist("PLabc123"),
            MusicLink.parse("https://music.youtube.com/playlist?list=PLabc123")
        )
        // A browse id that carries a playlist is the same playlist.
        assertEquals(
            MusicLink.Playlist("PLabc123"),
            MusicLink.parse("https://music.youtube.com/browse/VLPLabc123")
        )
    }

    @Test
    fun aChannelOrHandleLinkOpensTheChannel() {
        assertEquals(
            MusicLink.Channel("https://www.youtube.com/channel/UCabcdefg"),
            MusicLink.parse("https://music.youtube.com/channel/UCabcdefg")
        )
        assertEquals(
            MusicLink.Channel("https://www.youtube.com/@ayatsunoyuni", "ayatsunoyuni"),
            MusicLink.parse("https://music.youtube.com/@ayatsunoyuni")
        )
    }

    @Test
    fun aBrowseLinkIsAnArtistOrAlbumOfYouTubeMusic() {
        assertEquals(
            MusicLink.Browse("MPLAUCabcdefg"),
            MusicLink.parse("https://music.youtube.com/browse/MPLAUCabcdefg")
        )
    }

    @Test
    fun aLinkOfAnotherSiteIsNotTaken() {
        assertEquals(MusicLink.Unknown, MusicLink.parse("https://example.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(MusicLink.Unknown, MusicLink.parse("music.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals(MusicLink.Unknown, MusicLink.parse(""))
        assertEquals(MusicLink.Unknown, MusicLink.parse(null))
    }

    @Test
    fun theManifestRegistersYouTubeMusicForTheChooser() {
        // The filter is the feature: without it the system's "사용할 애플리케이션" sheet
        // never lists VeloMusic beside YouTube Music.
        val manifest = sequenceOf(
            "src/main/AndroidManifest.xml",
            "app/src/main/AndroidManifest.xml"
        ).map { java.io.File(it) }.firstOrNull { it.isFile }
            ?: error("manifest not found")
        val text = manifest.readText()
        assertTrue(text.contains("android:host=\"music.youtube.com\""))
        assertTrue(text.contains("android:scheme=\"https\""))
        assertTrue(text.contains("android:scheme=\"http\""))
    }

    // ------------------------------------------------------------------
    // 2. The queue
    // ------------------------------------------------------------------

    @Test
    fun aPendingRowForASongAlreadyInTheQueueIsTheSameRow() {
        val playing = track("abcdefghijk", "SUPADOPA", "아야츠노 유니")
        val resolved = track("bbbbbbbbbbb", "내꺼 하는 법", "아야츠노 유니")
        val pending = track(
            "itunes:1001",
            "내꺼 하는 법",
            "아야츠노 유니",
            match = "내꺼 하는 법 아야츠노 유니"
        )
        val plan = QueuePlan.of(listOf(playing, resolved, pending), 2)
        assertEquals(2, plan.queue.size)
        assertEquals(resolved.id, plan.queue[1].id)
        // The tapped row was the pending one; the resolved row stands in for it.
        assertEquals(1, plan.startIndex)
    }

    @Test
    fun theQueueScreenNeverShowsTheSameSongTwice() {
        val playing = track("abcdefghijk", "SUPADOPA", "아야츠노 유니")
        val resolved = track("bbbbbbbbbbb", "내꺼 하는 법", "아야츠노 유니")
        val pending = track("itunes:1001", "내꺼 하는 법", "아야츠노 유니", match = "x")
        val other = track("ccccccccccc", "CHEWING LUV", "아야츠노 유니")
        val rows = QueuePlan.visibleUpcoming(listOf(playing, resolved, pending, other), 0)
        assertEquals(listOf(resolved.id, other.id), rows.map { it.second.id })
    }

    @Test
    fun aPendingRowForAnotherSongIsStillShown() {
        val playing = track("abcdefghijk", "SUPADOPA", "아야츠노 유니")
        val pending = track("itunes:1002", "새 노래", "다른 가수", match = "새 노래 다른 가수")
        val rows = QueuePlan.visibleUpcoming(listOf(playing, pending), 0)
        assertEquals(listOf(pending.id), rows.map { it.second.id })
    }

    // ------------------------------------------------------------------
    // 3. Moment
    // ------------------------------------------------------------------

    private fun event(
        id: String,
        title: String,
        artist: String = "가수",
        album: String? = null,
        kind: TrackKind = TrackKind.MUSIC,
        source: String = "home",
        at: Long = System.currentTimeMillis() - 60_000L
    ) = PlayEvent(
        id = id,
        trackId = id,
        title = title,
        artist = artist,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        startedAt = at,
        listenedMs = 180_000L,
        album = album,
        durationMs = 200_000L,
        source = source,
        kind = kind.name
    )

    @Test
    fun anOrdinaryYoutubeVideoDoesNotStandOnTheMomentShelf() {
        val now = System.currentTimeMillis()
        val music = event("aaaaaaaaaaa", "노래", album = "앨범", at = now - 10_000L)
        val video = event(
            "bbbbbbbbbbb",
            "브이로그",
            album = "브이로그",
            kind = TrackKind.VIDEO,
            source = com.velomusic.app.data.ListenSource.YouTube.key,
            at = now - 5_000L
        )
        val albums = MomentShelf.albums(listOf(music, video), ShelfRange.Year, now)
        assertEquals(1, albums.size)
        assertEquals("앨범", albums.first().title)
        val summary = MomentShelf.summary(listOf(music, video), ShelfRange.Year, now)
        assertEquals(1, summary.plays)
    }

    // ------------------------------------------------------------------
    // 4. The chart
    // ------------------------------------------------------------------

    @Test
    fun anEntityInAChartTitleIsTheCharacterItStandsFor() {
        val html = """
            <table><tr class="lst50">
            <td><input data-song-no="35430041"></td>
            <td class="ellipsis rank01"><a href="#">롤린 (Rollin&#x27;)</a></td>
            <td class="ellipsis rank02"><a href="#">브레이브걸스</a></td>
            <td class="ellipsis rank03"><a href="#">Rollin&#x27;</a></td>
            <td><img src="https://cdnimg.melon.co.kr/album/cover.jpg"></td>
            </tr></table>
        """.trimIndent()
        val rows = Charts.parseMelon(html)
        assertEquals(1, rows.size)
        assertEquals("롤린 (Rollin')", rows.first().title)
        assertEquals("브레이브걸스", rows.first().artist)
    }

    @Test
    fun everyEntityFormIsDecoded() {
        assertEquals("롤린 (Rollin')", HtmlText.decode("롤린 (Rollin&#x27;)"))
        assertEquals("Tom & Jerry", HtmlText.decode("Tom &amp; Jerry"))
        assertEquals("A 'B' \"C\"", HtmlText.decode("A &#39;B&#039; &quot;C&quot;"))
        assertEquals("plain", HtmlText.decode("plain"))
        // An entity the decoder does not know is left as it was, not dropped.
        assertEquals("&unknown;", HtmlText.decode("&unknown;"))
    }

    @Test
    fun theChartSaveKeyIsAnIconWithItsSavedState() {
        val file = sequenceOf(
            "src/main/java/com/velomusic/app/ui/TimeMachineScreen.kt",
            "app/src/main/java/com/velomusic/app/ui/TimeMachineScreen.kt"
        ).map { java.io.File(it) }.firstOrNull { it.isFile } ?: error("screen not found")
        val text = file.readText()
        // The word was cut to "보관함에 저" in the card; the key is an icon now, and the
        // icon says whether this chart is already kept.
        assertTrue(text.contains("contentDescription = if (saved)"))
        assertTrue(text.contains("if (saved) VeloIcons.Check else VeloIcons.Plus"))
    }

    // ------------------------------------------------------------------
    // 5. The artist page
    // ------------------------------------------------------------------

    @Test
    fun aSubscribedChannelIsNotASimilarArtist() {
        val mine = track("aaaaaaaaaaa", "곡", "아야츠노 유니")
        val favourite = track("bbbbbbbbbbb", "다른 노래", "좋아하는 가수")
        val subscribed = track("ccccccccccc", "영상", "내가 구독한 채널", kind = TrackKind.VIDEO)
        val library = com.velomusic.app.data.LibraryState(
            favorites = listOf(favourite, subscribed, mine)
        )
        val similar = com.velomusic.app.data.ArtistCatalog.similarArtists(
            artist = "아야츠노 유니",
            library = library,
            others = listOf(subscribed),
            subscribed = setOf("내가 구독한 채널")
        )
        val names = similar.map { it.name }
        // v2.15.12: neither the subscribed channel nor the listener's own favourites are
        // offered as similar artists - the shelf only carries real related acts (or nothing).
        assertFalse(names.contains("좋아하는 가수"))
        assertFalse(names.contains("내가 구독한 채널"))
        // A video row's uploader is not an artist even when it is not subscribed.
        assertFalse(
            com.velomusic.app.data.ArtistCatalog.similarArtists(
                artist = "아야츠노 유니",
                library = library
            ).map { it.name }.contains("내가 구독한 채널")
        )
    }

    @Test
    fun theArtistPlaylistSectionCarriesOtherPeoplesPlaylists() {
        val file = sequenceOf(
            "src/main/java/com/velomusic/app/ui/ArtistScreen.kt",
            "app/src/main/java/com/velomusic/app/ui/ArtistScreen.kt"
        ).map { java.io.File(it) }.firstOrNull { it.isFile } ?: error("artist screen not found")
        val text = file.readText()
        assertTrue(text.contains("다른 사람이 만든 재생목록"))
        assertTrue(text.contains("vm.loadArtistPlaylists"))
    }

    @Test
    fun theYearChartRangeStillStartsAtJanuaryFirst() {
        val cal = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 9, 15, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }
        val start = MomentShelf.startOf(ShelfRange.Year, cal.timeInMillis)
        val startCal = Calendar.getInstance().apply { timeInMillis = start }
        assertEquals(2026, startCal.get(Calendar.YEAR))
        assertEquals(Calendar.JANUARY, startCal.get(Calendar.MONTH))
        assertEquals(1, startCal.get(Calendar.DAY_OF_MONTH))
    }
}
