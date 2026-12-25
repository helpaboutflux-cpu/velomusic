package dev.lelonio.square.velo

import dev.lelonio.square.backend.lyrics.LyricsTranslation
import dev.lelonio.square.ui.components.LkFormat
import dev.lelonio.square.velo.data.Profile
import dev.lelonio.square.velo.data.ProfileSwitch
import dev.lelonio.square.velo.data.Profiles
import dev.lelonio.square.velo.data.QueueFill
import dev.lelonio.square.velo.data.SatisfactionProfile
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.data.VeloStation
import dev.lelonio.square.velo.data.VeloStations
import dev.lelonio.square.velo.net.Deezer
import dev.lelonio.square.velo.net.ITunes
import dev.lelonio.square.velo.data.LkAuth
import dev.lelonio.square.backend.velo.VeloBackend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * VeloMusic Glass v1.0.1: the artist/album routing, the station fill, the
 * queue fill, profiles, automatic lyric translation and the rebrand checks.
 */
class VeloV101Test {

    private fun track(title: String, artist: String = "아티스트", id: String = "id_$title", art: String? = "https://art/$title.jpg") =
        Track(id = id, title = title, artist = artist, thumbnail = art)

    // ------------------------------------------------------------------
    // Artist / album routing — "아티스트 검색이 안 돼"
    // ------------------------------------------------------------------

    @Test
    fun artistCardsRouteToTheArtistPageNotAPlaylist() {
        assertEquals(VeloKind.ARTIST, VeloRoute.kindOf(VeloUris.artist("아일릿")))
        assertEquals(VeloKind.ARTIST, VeloRoute.kindOf(VeloUris.artist("릴타치 & 호치키스")))
        assertEquals(VeloKind.ALBUM, VeloRoute.kindOf(VeloUris.album("아일릿", "bomb")))
        assertEquals(VeloKind.PLAYLIST, VeloRoute.kindOf(VeloUris.playlist("pl_1")))
        assertEquals(VeloKind.PLAYLIST, VeloRoute.kindOf(VeloStations.uri("kpop")))
        assertEquals(VeloKind.OTHER, VeloRoute.kindOf(VeloUris.audio("dQw4w9WgXcQ")))
    }

    @Test
    fun artistSearchAsksTheUsStorefrontFirst() {
        // The Korean storefront has no music catalogue: asking KR alone is why artist search was empty.
        assertEquals(listOf("US", "KR"), ITunes.artistStorefronts(null))
        assertEquals(listOf("US", "KR"), ITunes.artistStorefronts(false))
        assertEquals(listOf("KR", "US"), ITunes.artistStorefronts(true))
    }

    @Test
    fun artistHitsGroupStoreSongsIntoAnArtistCard() {
        val songs = listOf(
            track("체포하겠어", "아일릿", id = "1", art = "https://art/1.jpg"),
            track("It's Me", "아일릿", id = "2", art = "https://art/2.jpg"),
            track("Magnetic", "ILLIT", id = "3", art = "https://art/3.jpg"),
        )
        val hits = ITunes.hits("아일릿", songs, limit = 5, aliases = listOf("illit"))
        assertTrue(hits.isNotEmpty())
        assertTrue(hits.any { it.name == "아일릿" && it.songs.size == 2 })
        assertTrue(hits.any { it.name == "ILLIT" })
        assertTrue(hits.first().thumbnail != null)
        // Uploader credit channels never come from this path: the rows are store songs.
        assertTrue(hits.none { it.name.contains("Official Audio", true) })
    }

    // ------------------------------------------------------------------
    // Stations — "곡 없음" on K-Pop · Pop and the sparse Radio tab
    // ------------------------------------------------------------------

    @Test
    fun stationsAreWellFormedAndFillFromARealCatalogue() {
        assertTrue(VeloStations.ALL.size >= 8)
        assertEquals(VeloStations.ALL.size, VeloStations.ALL.map { it.key }.toSet().size)
        VeloStations.ALL.forEach { station: VeloStation ->
            assertTrue("${station.key} has no source", station.deezerGenres.isNotEmpty() || station.appleCountries.isNotEmpty() || station.searchTerms.isNotEmpty())
            assertTrue(station.name.isNotBlank())
            assertEquals(station, VeloStations.of(VeloStations.uri(station.key)))
        }
        val kpop = VeloStations.byKey("kpop")
        assertNotNull(kpop)
        assertEquals("K-Pop · Pop", kpop!!.name)
        assertEquals("K-Pop · Pop", VeloStations.byKey("kpop")!!.name)
        assertEquals("힙합 · R&B", VeloStations.byKey("hiphop")!!.name)
        assertEquals("락", VeloStations.byKey("rock")!!.name)
        // Legacy home genre tiles map onto stations rather than the empty Apple genre RSS.
        assertEquals("kpop", VeloStations.LEGACY_GENRES[14])
        assertEquals("hiphop", VeloStations.LEGACY_GENRES[18])
        assertEquals("rock", VeloStations.LEGACY_GENRES[21])
    }

    @Test
    fun stationTracksAndAlbumCardsParseWithValidUrisAndCovers() {
        // A station's songs parsed from a chart answer are non-empty rows with artwork.
        val deezerChart = """
            {"data":[{"id":1,"title":"체포하겠어","duration":181,"artist":{"name":"아일릿"},"album":{"title":"bomb","cover_xl":"https://cdn/cover1.jpg"}},
                     {"id":2,"title":"It's Me","duration":138,"artist":{"name":"아일릿"},"album":{"title":"bomb","cover_xl":"https://cdn/cover2.jpg"}}]}
        """.trimIndent()
        val rows = Deezer.parse(deezerChart, 10)
        assertEquals(2, rows.size)
        assertTrue(rows.all { !it.thumbnail.isNullOrBlank() })
        assertTrue(rows.all { VeloUris.of(it).isNotBlank() })

        val appleAlbums = """
            {"feed":{"results":[{"id":"6842594048","name":"NITROUS","artistName":"Don Toliver","artworkUrl100":"https://is1-ssl.mzstatic.com/a/100x100bb.jpg"}]}}
        """.trimIndent()
        val cards = ITunes.parseChartAlbums(appleAlbums)
        assertEquals(1, cards.size)
        assertEquals("NITROUS", cards[0].title)
        assertEquals("Don Toliver", cards[0].subtitle)
        assertTrue(cards[0].thumbnail!!.contains("600x600"))

        val deezerAlbums = """
            {"data":[{"id":633087831,"title":"my anti-aircraft friend","artist":{"name":"illit"},"cover_xl":"https://cdn/al.jpg"}]}
        """.trimIndent()
        val albums = Deezer.parseAlbums(deezerAlbums, 5)
        assertEquals(1, albums.size)
        assertEquals("illit", albums[0].artist)
        assertEquals("https://cdn/al.jpg", albums[0].cover)
    }

    @Test
    fun deezerArtistPhotoIsMatchedByName() {
        val json = """
            {"data":[{"id":9,"name":"Lil tachi","picture_xl":"https://cdn/lil.jpg"},{"id":10,"name":"아일릿","picture_big":"https://cdn/illit.jpg"}]}
        """.trimIndent()
        assertEquals("https://cdn/illit.jpg", Deezer.parseArtistPhoto(json, "아일릿"))
        assertEquals("https://cdn/lil.jpg", Deezer.parseArtistPhoto(json, "릴타치"))
        assertNull(Deezer.parseArtistPhoto("{}", "아일릿"))
    }

    // ------------------------------------------------------------------
    // Playlist cover fallback — "저기 이미지도 빈다"
    // ------------------------------------------------------------------

    @Test
    fun playlistCoverFallsBackToTheFirstSongWithArtwork() {
        assertEquals(
            "https://art/b.jpg",
            VeloBackend.coverOf(listOf(track("a", art = null), track("b", art = "https://art/b.jpg"), track("c"))),
        )
        assertNull(VeloBackend.coverOf(listOf(track("a", art = null), track("b", art = " "))))
        assertNull(VeloBackend.coverOf(emptyList()))
    }

    // ------------------------------------------------------------------
    // Queue fill — single song autoplay
    // ------------------------------------------------------------------

    @Test
    fun queueFillSkipsSeedDuplicatesRecentAndCoolingSongs() {
        val seed = track("체포하겠어", "아일릿", id = "seed")
        val cooling = track("Cooling", "아일릿", id = "cool")
        val recent = track("Recent", "아일릿", id = "recent")
        val already = track("Queued", "아일릿", id = "queued")
        val candidates = listOf(
            seed,
            track("체포하겠어", "아일릿", id = "seed"), // duplicate of the seed
            cooling,
            recent,
            track("Fresh 1", "아일릿", id = "f1"),
            track("Fresh 1", "아일릿", id = "f1b"), // duplicate
            already,
            track("Fresh 2", "아일릿", id = "f2"),
            track("Fresh 3", "아일릿", id = "f3"),
        )
        val satisfaction = SatisfactionProfile(
            updatedAt = 1_000L,
            songCooldownUntil = mapOf(cooling.id to 9_999_999L),
        )
        val picked = QueueFill.pick(
            seed = seed,
            candidates = candidates,
            queuedUris = setOf(VeloUris.of(already)),
            recent = listOf(recent),
            satisfaction = satisfaction,
            limit = 10,
        )
        assertEquals(listOf("Fresh 1", "Fresh 2", "Fresh 3"), picked.map { it.title })
        // Respects the requested count.
        assertEquals(1, QueueFill.pick(seed, candidates, recent = listOf(recent), satisfaction = satisfaction, limit = 1).size)
        assertTrue(QueueFill.pick(seed, candidates, recent = listOf(recent), satisfaction = satisfaction, limit = 0).isEmpty())
    }

    // ------------------------------------------------------------------
    // Profiles — create/switch/delete floor and the double-tap cycle
    // ------------------------------------------------------------------

    @Test
    fun doubleTapCyclesThroughTheRosterAndWraps() {
        val roster = listOf(
            Profile("default", "나", Profiles.PALETTE.first()),
            Profile("p_a", "동생", Profiles.PALETTE[1]),
            Profile("p_b", "친구", Profiles.PALETTE[2]),
        )
        assertEquals("p_a", ProfileSwitch.nextProfile(roster, "default")!!.id)
        assertEquals("p_b", ProfileSwitch.nextProfile(roster, "p_a")!!.id)
        assertEquals("default", ProfileSwitch.nextProfile(roster, "p_b")!!.id)
        assertNull(ProfileSwitch.nextProfile(roster.take(1), "default"))
        // An id that is no longer in the roster restarts from the first profile's neighbour.
        assertEquals("p_a", ProfileSwitch.nextProfile(roster, "gone")!!.id)
    }

    @Test
    fun theFirstAndTheLastProfileCannotBeDeleted() {
        val first = Profile("default", "나", Profiles.PALETTE.first())
        val second = Profile("p_a", "동생", Profiles.PALETTE[1])
        assertFalse(Profiles.canRemove(listOf(first), "default"))
        assertFalse(Profiles.canRemove(listOf(first, second), "default"))
        assertTrue(Profiles.canRemove(listOf(first, second), "p_a"))
        assertFalse(Profiles.canRemove(listOf(second), "p_a")) // the last one left
        assertFalse(Profiles.canRemove(listOf(first, second), "missing"))
    }

    // ------------------------------------------------------------------
    // Automatic lyric translation
    // ------------------------------------------------------------------

    @Test
    fun koreanLyricsSkipTranslationAndForeignOnesDoNot() {
        assertFalse(LyricsTranslation.needsTranslation(listOf("눈이 와 눈이 와", "베라 먹어", "")))
        assertTrue(LyricsTranslation.needsTranslation(listOf("눈이 와", "All I want for Christmas is you")))
        assertTrue(LyricsTranslation.needsTranslation(listOf("君のことが好きだよ")))
        assertFalse(LyricsTranslation.needsTranslation(emptyList()))
    }

    @Test
    fun translationAlignsToOneEntryPerOriginalLine() {
        val lines = listOf("Line one", "", "Line three", "Same words")
        val aligned = LyricsTranslation.align(lines, mapOf(0 to "첫 줄", 2 to "", 3 to "Same words"))
        assertEquals(lines.size, aligned.size)
        assertEquals("첫 줄", aligned[0])
        assertEquals("", aligned[1])
        assertEquals("", aligned[2])
        assertEquals("", aligned[3]) // identical answer is not shown twice
        assertEquals(4, LyricsTranslation.align(lines, null).size)
        assertTrue(LyricsTranslation.align(lines, null).all { it.isEmpty() })
    }

    // ------------------------------------------------------------------
    // LK account constants and the sync line
    // ------------------------------------------------------------------

    @Test
    fun lkAuthPointsAtTheSharedSoftHubAndTheVeloMusicRow() {
        assertEquals("https://dgqagaiaykmrmmyxqtol.supabase.co", LkAuth.PROJECT_URL)
        assertEquals("velomusic:v1", LkAuth.STATE_KEY)
        assertTrue(LkAuth.ANON_KEY.isNotBlank())
        assertTrue(LkAuth.WEB_LOGIN_PAGE.startsWith("https://"))
        assertTrue(LkAuth.PROJECT_URL.startsWith("https://"))
        assertEquals("방금 전", LkFormat.ago(1_000_000L, 999_500L))
        assertEquals("5분 전", LkFormat.ago(1_000_000L, 1_000_000L - 5 * 60_000L))
        assertEquals("2시간 전", LkFormat.ago(10_000_000L, 10_000_000L - 2 * 3_600_000L))
        assertEquals("3일 전", LkFormat.ago(100 * 3_600_000L, 100 * 3_600_000L - 3 * 24 * 3_600_000L))
        assertEquals("", LkFormat.ago(1_000L, 0L))
    }

    // ------------------------------------------------------------------
    // Rebrand: no "Square" left in the app's text
    // ------------------------------------------------------------------

    private fun resFile(name: String): File {
        val candidates = listOf(
            File("src/main/res/$name"),
            File("app/src/main/res/$name"),
            File("../app/src/main/res/$name"),
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("could not find res/$name from ${File(".").absolutePath}")
    }

    @Test
    fun appTextSaysHazeNotSquareOrOldName() {
        for (name in listOf("values/strings.xml", "values-ko/strings.xml")) {
            val xml = resFile(name).readText()
            assertFalse("$name still says Square", xml.contains("Square"))
            assertFalse("$name still says VeloMusic Glass", xml.contains("VeloMusic Glass"))
            assertTrue(xml.contains("<string name=\"app_name\">Haze</string>"))
            assertTrue(xml.contains("name=\"lk_sign_in_hint\""))
            assertTrue(xml.contains("name=\"lk_sign_in\""))
            assertTrue(xml.contains("name=\"haze_byline\""))
        }
    }

    @Test
    fun everyLocaleThatNamesTheAppCallsItHaze() {
        for (name in listOf(
            "values/strings.xml", "values-ko/strings.xml", "values-ja/strings.xml",
            "values-fr/strings.xml", "values-ru/strings.xml", "values-vi/strings.xml",
            "values-b+zh+CN/strings.xml",
        )) {
            val xml = resFile(name).readText()
            assertTrue("$name app_name", xml.contains("<string name=\"app_name\">Haze</string>"))
            assertFalse("$name leftover", xml.contains("VeloMusic Glass"))
        }
    }
}
