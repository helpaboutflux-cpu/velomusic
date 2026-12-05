package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Track
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.util.ExportFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The pieces 1.2.0 adds that can be checked without a screen: the session hash Google
 * expects, the search filters, and the play history edits.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class VeloFeaturesTest {

    // ---- YouTube session -------------------------------------------------

    @Test
    fun sapisidIsReadFromTheCookieHeader() {
        val header = "__Secure-3PSID=g.a000; SAPISID=abcd1234; __Secure-3PAPISID=wxyz9876; PREF=hl=ko"
        // The secure variant is the one the web client signs with.
        assertEquals("wxyz9876", YouTubeAuth.sapisidFrom(header))
        assertEquals("abcd1234", YouTubeAuth.sapisidFrom("SAPISID=abcd1234; PREF=hl=ko"))
        assertNull(YouTubeAuth.sapisidFrom("PREF=hl=ko; VISITOR_INFO1_LIVE=xyz"))
        assertNull(YouTubeAuth.sapisidFrom(""))
    }

    @Test
    fun cookieHeaderIsSplitIntoPairs() {
        val pairs = YouTubeAuth.cookiePairs("a=1; b=2; broken; c=three=4")
        assertEquals("1", pairs["a"])
        assertEquals("2", pairs["b"])
        assertEquals("three=4", pairs["c"])
        assertFalse(pairs.containsKey("broken"))
    }

    @Test
    fun sapisidHashFollowsGoogleFormula() {
        // sha1("1700000000 abcdefghijklmnop https://www.youtube.com")
        assertEquals(
            "7747853bd9bf21944555b4e3ca754116ce94950b",
            YouTubeAuth.sapisidHash(1700000000L, "abcdefghijklmnop", "https://www.youtube.com")
        )
    }

    @Test
    fun signedOutHasNoAuthHeader() {
        // Nothing was signed in in this process.
        assertNull(YouTubeAuth.cookies())
        assertFalse(YouTubeAuth.isSignedIn())
        assertNull(YouTubeAuth.authHeader(YouTubeAuth.ORIGIN))
    }

    // ---- Search filters --------------------------------------------------

    @Test
    fun everySearchChipHasAnAnswer() {
        assertEquals(YouTubeSource.Filter.entries.map { it.label }, listOf("전체", "영상", "쇼츠", "채널", "재생목록"))
        assertTrue(YouTubeSource.Filter.ALL.contentFilters.isEmpty())
        assertEquals(listOf("videos"), YouTubeSource.Filter.VIDEOS.contentFilters)
        assertEquals(listOf("channels"), YouTubeSource.Filter.CHANNELS.contentFilters)
    }

    // ---- Play history ----------------------------------------------------

    private fun track(id: String, title: String) = Track(
        id = id,
        title = title,
        artist = "아티스트",
        thumbnail = null,
        durationSec = 200
    )

    @Test
    fun historyCanLoseOneSongAndBeEmptied() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = LibraryStore.get(context)
        store.addRecent(track("a", "첫 곡"))
        store.addRecent(track("b", "둘째 곡"))
        store.addRecent(track("c", "셋째 곡"))
        assertEquals(listOf("c", "b", "a"), store.state.value.recent.map { it.id })

        store.removeHistory("b")
        assertEquals(listOf("c", "a"), store.state.value.recent.map { it.id })

        store.removeHistory("zzz")
        assertEquals(2, store.state.value.recent.size)

        store.clearHistory()
        assertTrue(store.state.value.recent.isEmpty())
    }

    // ---- Export labels ---------------------------------------------------

    @Test
    fun exportFormatsNameTheirFilesAndTypes() {
        assertEquals("mp3", ExportFormat.MP3.extension)
        assertEquals("audio/mpeg", ExportFormat.MP3.mime)
        assertEquals("mp4", ExportFormat.MP4.extension)
        assertEquals("video/mp4", ExportFormat.MP4.mime)
    }
}
