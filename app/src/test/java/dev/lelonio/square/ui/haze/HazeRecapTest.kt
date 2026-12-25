package dev.lelonio.square.ui.haze

import dev.lelonio.square.data.CatalogTrack
import dev.lelonio.square.data.ListeningEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/** Haze Recap counts only what was really listened to, and stays empty when nothing was. */
class HazeRecapTest {

    private val zone = ZoneId.of("Asia/Seoul")

    private fun at(day: Int, hour: Int, minute: Int): Long =
        ZonedDateTime.of(2026, 12, day, hour, minute, 0, 0, zone).toInstant().toEpochMilli()

    private fun track(uri: String, name: String, artist: String, album: String = "") =
        CatalogTrack(uri = uri, name = name, artist = artist, album = album)

    @Test
    fun emptyHistoryIsHonestlyEmpty() {
        val data = HazeRecap.compute(emptyList(), zone)
        assertTrue(data.isEmpty)
        assertEquals(0, data.plays)
        assertEquals(0L, data.minutes)
        assertNull(data.topTrack)
        assertNull(data.topArtist)
        assertEquals("no record", HazeRecap.headline(data, "no record"))
    }

    @Test
    fun recapCoversRealListens() {
        val a = track("spotify:track:a", "눈", "릴타치")
        val b = track("spotify:track:b", "사랑 발라드", "발라드왕")
        val events = listOf(
            ListeningEvent("1", a, at(24, 23, 30), listenedMs = 120_000, qualified = true),
            ListeningEvent("2", a, at(24, 23, 50), listenedMs = 120_000, qualified = true),
            ListeningEvent("3", a, at(25, 0, 10), listenedMs = 120_000, qualified = true),
            ListeningEvent("4", b, at(25, 14, 0), listenedMs = 120_000, qualified = true),
            // A skipped play that never qualified and heard nothing is not counted.
            ListeningEvent("5", b, at(25, 15, 0), listenedMs = 0, qualified = false),
        )
        val data = HazeRecap.compute(events, zone)
        assertFalse(data.isEmpty)
        assertEquals(4, data.plays)
        assertEquals(8L, data.minutes)
        assertEquals(2, data.artists)
        assertEquals("눈", data.topTrack?.name)
        assertEquals(3, data.topTrackPlays)
        assertEquals("릴타치", data.topArtist)
        assertEquals(3, data.topArtistPlays)
        // 23:30, 23:50 and 00:10 are after dark — 6 of the 8 minutes.
        assertEquals(6L, data.nightMinutes)
        assertEquals(23, data.busiestHour)
        assertTrue(HazeRecap.headline(data, "empty").contains("릴타치"))
    }

    @Test
    fun unqualifiedOnlyHistoryIsEmpty() {
        val a = track("spotify:track:a", "x", "y")
        val events = listOf(ListeningEvent("1", a, at(25, 12, 0), listenedMs = 0, qualified = false))
        assertTrue(HazeRecap.compute(events, zone).isEmpty)
    }
}
