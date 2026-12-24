package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.Blocklist
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.RemoteCommand
import com.velomusic.app.data.RemoteControl
import com.velomusic.app.data.RemoteNow
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.Track
import com.velomusic.app.net.Krc
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.ui.sweepText
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar

/**
 * What 1.7.0 adds, as far as it can be held without a screen:
 *  - the day's own mix: the day in its id, a stable order inside the day, blocked songs
 *    left out;
 *  - the recommendation blocklist: a song and its artist, filtered wherever a
 *    recommendation is built;
 *  - remote playback between devices: which snapshot is live and which key is carried out;
 *  - the words of the active lyric line: the spaces of the line survive the word-by-word
 *    sweep (the 1.6.3 bug where "새로움이 필요해" was drawn as "새로움이필요해").
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V170Test {

    private fun track(id: String, title: String, artist: String = "아야츠노 유니") = Track(
        id = id,
        title = title,
        artist = artist,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        durationSec = 200
    )

    // ---------------------------------------------------------------- daily mix

    @Test
    fun dailyMixIdCarriesTheDay() {
        val at = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 9, 30, 0)
        }.timeInMillis
        val key = DailyMix.key(at)
        assertEquals("2026-12-06", key)
        assertEquals("mix_2026-12-06", DailyMix.playlistId(key))
        assertEquals("12월 6일의 선곡", DailyMix.name(key))
        assertTrue(DailyMix.isMix(DailyMix.playlistId(key)))
        assertFalse(DailyMix.isMix("pl_1234abcd"))
    }

    @Test
    fun dailyMixIsBuiltFromTasteRecentAndNewSongsWithoutDuplicates() {
        val profile = TasteProfile(
            artists = mapOf(TasteProfile.normalize("아야츠노 유니") to 3.0),
            tracks = mapOf("yuni000001" to 2.0)
        )
        val recent = listOf(track("recent00001", "최근 곡", "최근가수"), track("yuni000001", "좋아하는 곡"))
        val favorites = listOf(track("yuni000001", "좋아하는 곡"), track("fave0000002", "두번째 좋아요", "다른가수"))
        val artistSongs = listOf(track("artist00001", "같은 아티스트"), track("fave0000002", "두번째 좋아요", "다른가수"))
        val newSongs = listOf(track("new00000001", "새 곡", "새가수1"), track("new00000002", "새 곡 2", "새가수2"))

        val mix = DailyMix.compose(
            key = "2026-12-06",
            profile = profile,
            recent = recent,
            favorites = favorites,
            artistSongs = artistSongs,
            newSongs = newSongs
        )
        assertEquals(mix.size, mix.distinctBy { it.id }.size)
        assertTrue(mix.size in 4..6)
        assertTrue(mix.any { it.id == "new00000001" })
        // The most loved song opens the mix.
        assertEquals("yuni000001", mix.first().id)
    }

    @Test
    fun dailyMixOrderIsTheSameAllDayAndDifferentTomorrow() {
        // v2.15.12: the same-artist spacing cap keeps a mix varied, so each song is a
        // different artist here (one artist can only appear once inside 5 rows).
        val favorites = (0 until 10).map { track("fave00000$it", "곡 $it", "가수$it") }
        val today = DailyMix.compose("2026-12-06", null, emptyList(), favorites)
        val again = DailyMix.compose("2026-12-06", null, emptyList(), favorites)
        val tomorrow = DailyMix.compose("2026-12-07", null, emptyList(), favorites)
        assertTrue(today.size >= 5)
        assertEquals(today.map { it.id }, again.map { it.id })
        assertTrue(today.map { it.id } != tomorrow.map { it.id })
    }

    @Test
    fun dailyMixLeavesBlockedSongsAndArtistsOut() {
        val blocked = Blocklist(
            tracks = mapOf("blocked0001" to "막은 곡|막은 아티스트"),
            artists = setOf(TasteProfile.normalize("막은 아티스트"))
        )
        val favorites = listOf(
            track("keep0000001", "남는 곡"),
            track("blocked0001", "막은 곡", "막은 아티스트"),
            track("blocked0002", "같은 아티스트의 다른 곡", "막은 아티스트")
        )
        val mix = DailyMix.compose("2026-12-06", null, emptyList(), favorites, blocked = blocked)
        assertEquals(listOf("keep0000001"), mix.map { it.id })
    }

    @Test
    fun oldGeneratedMixesAreTheOnesPruned() {
        val ids = listOf(
            "mix_2026-12-06", "mix_2026-12-05", "mix_2026-12-04",
            "pl_user1", "mix_2026-11-01"
        )
        val stale = DailyMix.stale(ids, keep = 2)
        assertEquals(setOf("mix_2026-12-04", "mix_2026-11-01"), stale)
    }

    @Test
    fun savedDailyMixIsARealPlaylistUnderItsDate() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = LibraryStore.get(context)
        val rows = listOf(track("mix00000001", "하루의 곡"), track("mix00000002", "두 번째 곡"))
        store.saveDailyMix("mix_2099-01-02", "1월 2일의 선곡", rows)
        val saved = store.state.value.playlists.first { it.id == "mix_2099-01-02" }
        assertEquals("1월 2일의 선곡", saved.name)
        assertEquals(2, saved.tracks.size)
        // Writing the same day again keeps one playlist and its creation time.
        val created = saved.createdAt
        store.saveDailyMix("mix_2099-01-02", "1월 2일의 선곡", rows.take(1))
        val again = store.state.value.playlists.filter { it.id == "mix_2099-01-02" }
        assertEquals(1, again.size)
        assertEquals(1, again[0].tracks.size)
        assertEquals(created, again[0].createdAt)
        store.deletePlaylist("mix_2099-01-02")
    }

    // ---------------------------------------------------------------- blocklist

    @Test
    fun blocklistBlocksTheSongAndTheArtist() {
        val list = Blocklist(
            tracks = mapOf("song0000001" to "막은 곡|어떤 아티스트"),
            artists = setOf(TasteProfile.normalize("막은 아티스트"))
        )
        assertTrue(list.blocks(track("song0000001", "막은 곡", "다른 아티스트")))
        assertTrue(list.blocks(track("other000001", "다른 곡", "막은 아티스트")))
        assertFalse(list.blocks(track("fine0000001", "괜찮은 곡", "괜찮은 아티스트")))
        val kept = list.filter(
            listOf(
                track("song0000001", "막은 곡"),
                track("other000001", "다른 곡", "막은 아티스트"),
                track("fine0000001", "괜찮은 곡", "괜찮은 아티스트")
            )
        )
        assertEquals(listOf("fine0000001"), kept.map { it.id })
    }

    @Test
    fun blocklistSurvivesItsJson() {
        val list = Blocklist(
            tracks = mapOf("song0000001" to "막은 곡|어떤 아티스트"),
            artists = setOf("막은 아티스트")
        )
        val back = Blocklist.fromJson(JSONObject(list.toJson().toString()))
        assertEquals(list.tracks, back.tracks)
        assertEquals(list.artists, back.artists)
        assertEquals("막은 곡", back.titleOf("song0000001"))
        assertTrue(back.blocksArtist("막은  아티스트"))
    }

    // ------------------------------------------------------------ remote control

    @Test
    fun theFreshestSnapshotIsTheOneShown() {
        val now = 1_000_000L
        val old = RemoteNow("dev-old", "폰", "t1", "오래된 곡", "아티스트", playing = true, updatedAt = now - 60_000)
        val fresh = RemoteNow("dev-new", "태블릿", "t2", "새 곡", "아티스트", playing = true, updatedAt = now - 2_000)
        val stale = RemoteNow("dev-stale", "PC", "t3", "끊긴 곡", "아티스트", playing = true, updatedAt = now - 10 * 60_000)
        assertEquals("dev-new", RemoteControl.freshest(listOf(old, fresh, stale), now)?.deviceId)
        assertNull(RemoteControl.freshest(listOf(stale), now))
    }

    @Test
    fun aCommandRunsOnceForItsAddresseeOnly() {
        val now = 5_000_000L
        val cmd = RemoteCommand("c1", "next", from = "phone", at = now - 5_000)
        assertTrue(RemoteControl.shouldApply(cmd, myDeviceId = "tablet", now = now))
        // The device that sent it never carries it out.
        assertFalse(RemoteControl.shouldApply(cmd, myDeviceId = "phone", now = now))
        // An old press is stale, and a cleared one does nothing.
        assertFalse(RemoteControl.shouldApply(cmd, "tablet", now + 10 * 60_000))
        assertFalse(RemoteControl.shouldApply(cmd.copy(action = ""), "tablet", now))
    }

    @Test
    fun aSnapshotTravelsThroughJson() {
        val now = RemoteNow(
            deviceId = "abc12345",
            deviceName = "SM-S921N",
            trackId = "yuni000001",
            title = "SUPADOPA",
            artist = "아야츠노 유니",
            thumbnail = "https://i.ytimg.com/vi/yuni000001/hqdefault.jpg",
            playing = true,
            positionMs = 42_000,
            queueSize = 12,
            updatedAt = 1_700_000_000_000
        )
        val back = RemoteNow.fromJson(JSONObject(now.toJson().toString()))
        assertEquals(now, back)
        assertEquals("yuni000001", back?.asTrack()?.id)
    }

    // ------------------------------------------------------------------ lyrics

    @Test
    fun theKrcLineKeepsItsSpacesBetweenSyllableTokens() {
        // A KRC line split into pieces: two tokens that make one phrase, a space between
        // them in the file and in the line it is written as.
        val krc = "[0,3000]<0,600,0>새로움이 <600,700,0>필요해"
        val lines = Krc.parse(krc)
        assertEquals(1, lines.size)
        assertEquals("새로움이 필요해", lines[0].text)
        assertEquals(2, lines[0].words.size)
    }

    @Test
    fun theActiveLineSweepKeepsItsSpaces() {
        val line = LyricLine(
            startMs = 0,
            endMs = 3_000,
            text = "새로움이 필요해",
            words = listOf(
                LyricWord("새로움이", 0, 800),
                LyricWord("필요해", 900, 1_700)
            )
        )
        // Before the words start, mid-way, and after they are all lit: the drawn text is
        // the line's own text every time.
        assertEquals("새로움이 필요해", sweepText(line, 0))
        assertEquals("새로움이 필요해", sweepText(line, 1_000))
        assertEquals("새로움이 필요해", sweepText(line, 5_000))
    }

    @Test
    fun aSweepWithTokensThatDoNotSpellTheLineStillKeepsWordsApart() {
        val line = LyricLine(
            startMs = 0,
            endMs = 2_000,
            text = "그때 우연히 만나게 된 거야",
            words = listOf(
                LyricWord("그때", 0, 500),
                LyricWord("우연히", 500, 1_100),
                LyricWord("만나게", 1_100, 1_600),
                LyricWord("된", 1_600, 1_800),
                LyricWord("거야", 1_800, 2_000)
            )
        )
        assertEquals("그때 우연히 만나게 된 거야", sweepText(line, 2_500))
    }
}
