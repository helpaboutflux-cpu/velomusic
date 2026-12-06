package com.velomusic.app

import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.player.EndlessQueue
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.QueuePolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.ConcurrentHashMap

/**
 * What 1.7.1 fixes, as far as it can be held without a screen:
 *
 *  - the crash when a song of the day's mix was started: the matched-video cache tried to
 *    hold a null answer in a ConcurrentHashMap, which throws, and the throw came from the
 *    background row resolve of the started queue - the app closed;
 *  - a mix kept as a playlist of the listener's own, once, and surviving the mix prune;
 *  - the lyrics of a new Korean song found at once: the English original is looked up in
 *    parallel with the databases and the first words that arrive are the ones shown.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class V171Test {

    private fun track(id: String, title: String, artist: String = "아야츠노 유니") = Track(
        id = id,
        title = title,
        artist = artist,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg",
        durationSec = 200
    )

    /** A catalogue row as the day's mix stores it: an iTunes id and the words to search. */
    private fun catalogue(id: String, title: String, artist: String) = Track(
        id = "itunes:$id",
        title = title,
        artist = artist,
        durationSec = 200,
        match = "$title $artist"
    )

    // ---------------------------------------------------------------- the crash

    /**
     * The failure itself, named: a ConcurrentHashMap refuses a null value. `ITunes.match`
     * wrote its "no playable version" answer into such a map, and that throw was raised from
     * `resolveQueue` - the background pass that matches the rest of a started playlist -
     * where nothing caught it, so starting the day's mix closed the app.
     */
    @Test
    fun aNullAnswerCannotBeStoredInAConcurrentMap() {
        val map = ConcurrentHashMap<String, Track?>()
        try {
            map["체포하겠어 아일릿"] = null
            fail("a ConcurrentHashMap must refuse a null value")
        } catch (expected: NullPointerException) {
            // This is the exception the match cache used to throw.
        }
    }

    /**
     * A song with no playable upload is an answer too: the lookup returns null instead of
     * throwing, and the miss is remembered so the next row resolve does not search again.
     */
    @Test
    fun aSongWithNoPlayableVersionIsAnsweredAndCached() {
        val song = catalogue("9801", "존재하지 않는 노래", "존재하지 않는 가수")
        var asked = 0
        val first = runBlocking {
            ITunes.match(song) {
                asked++
                emptyList()
            }
        }
        assertNull(first)
        val askedOnce = asked
        assertTrue("the row was really searched", askedOnce > 0)
        val again = runBlocking {
            ITunes.match(song) {
                asked++
                emptyList()
            }
        }
        assertNull(again)
        assertEquals("the miss is cached: the second lookup asks nothing", askedOnce, asked)
    }

    /** A row that is already playable is handed back as itself, without a search. */
    @Test
    fun aPlayableRowIsNotSearchedForAgain() {
        val row = track("dQw4w9WgXcQ", "어떤 노래")
        var asked = 0
        val answer = runBlocking {
            ITunes.match(row) {
                asked++
                emptyList()
            }
        }
        assertEquals(row, answer)
        assertEquals(0, asked)
    }

    /**
     * The day's mix is a queue of catalogue rows that are not matched yet. The plan keeps
     * them for the screen and hands the player nothing rather than an `itunes:` uri, and it
     * does not throw - the rule that keeps any resolved shape of track safe in a queue.
     */
    @Test
    fun aQueueOfUnmatchedMixRowsPlansNoPlayerIndexAndDoesNotThrow() {
        val mix = listOf(
            catalogue("1", "노래 하나", "가수"),
            catalogue("2", "노래 둘", "가수")
        )
        val plan = QueuePlan.of(mix, 0)
        assertEquals(2, plan.queue.size)
        assertEquals(0, plan.startIndex)
        assertEquals(-1, plan.playerStartIndex)
        assertEquals(mix[0], plan.startTrack)
    }

    @Test
    fun aQueueWithBlankIdsNeverReachesThePlayer() {
        val rows = listOf(
            Track(id = "", title = "빈 아이디", artist = "가수"),
            Track(id = "  ", title = "빈 아이디 둘", artist = "가수")
        )
        val plan = QueuePlan.of(rows, 0)
        assertTrue(plan.empty)
        assertEquals(-1, plan.playerStartIndex)
        assertTrue(plan.queue.none { QueuePlan.isPlayable(it) })
        // An index past the end is not an exception either.
        assertEquals(-1, QueuePlan.of(rows, 9).playerStartIndex)
    }

    // ---------------------------------------------------------------- endless queue

    private fun playable(id: String, title: String, artist: String = "가수") = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = 200
    )

    /**
     * Whatever is playing, a queue has a next song: the pools are asked in order and the
     * last resort may repeat what was heard, so even a queue that already holds everything
     * the device knows keeps going.
     */
    @Test
    fun aQueueIsFilledFromTheNextPoolWhenTheRadioHasNothing() {
        val seed = playable("seed0000001", "지금 곡")
        val radio = emptyList<Track>()
        val library = listOf(playable("lib00000001", "좋아하는 곡"), playable("lib00000002", "최근 곡"))
        val picked = EndlessQueue.pick(
            pools = EndlessQueue.pools(
                radio = radio,
                neighbourRadio = emptyList(),
                library = library,
                chart = emptyList(),
                lastResort = emptyList()
            ),
            queuedIds = setOf(seed.id),
            recentIds = emptySet(),
            seedId = seed.id
        )
        assertEquals(listOf("lib00000001", "lib00000002"), picked.map { it.id })
    }

    @Test
    fun theRadioComesFirstAndNothingRepeatsWhileAPoolIsLeft() {
        val seed = playable("seed0000001", "지금 곡")
        val radio = listOf(playable("rad00000001", "라디오 곡"), playable("lib00000001", "같은 곡"))
        val picked = EndlessQueue.pick(
            pools = EndlessQueue.pools(
                radio = radio,
                neighbourRadio = emptyList(),
                library = listOf(playable("lib00000001", "같은 곡"), playable("lib00000002", "다른 곡")),
                chart = emptyList(),
                lastResort = emptyList()
            ),
            queuedIds = emptySet(),
            recentIds = emptySet(),
            seedId = seed.id
        )
        assertEquals(listOf("rad00000001", "lib00000001", "lib00000002"), picked.map { it.id })
    }

    @Test
    fun aSongThatCannotPlayOrIsTheSeedIsNeverAppended() {
        val seed = playable("seed0000001", "지금 곡")
        val picked = EndlessQueue.pick(
            pools = EndlessQueue.pools(
                radio = listOf(
                    seed,
                    catalogue("11", "짝 없는 곡", "가수"),      // needs a match: not playable yet
                    Track(id = "", title = "빈 아이디", artist = "가수"),
                    Track(id = "short000001", title = "쇼츠", artist = "가수", kind = com.velomusic.app.data.TrackKind.SHORT),
                    playable("ok000000001", "진짜 곡")
                ),
                neighbourRadio = emptyList(),
                library = emptyList(),
                chart = emptyList(),
                lastResort = emptyList()
            ),
            queuedIds = setOf("already00001"),
            recentIds = setOf("recent00001"),
            seedId = seed.id
        )
        assertEquals(listOf("ok000000001"), picked.map { it.id })
    }

    @Test
    fun whatWasJustPlayedIsSkippedUntilTheLastResort() {
        val seed = playable("seed0000001", "지금 곡")
        val known = listOf(playable("lib00000001", "최근 곡"), playable("lib00000002", "최근 곡 둘"))
        val strict = EndlessQueue.pick(
            pools = EndlessQueue.pools(
                radio = emptyList(),
                neighbourRadio = emptyList(),
                library = known,
                chart = emptyList(),
                lastResort = emptyList()
            ),
            queuedIds = emptySet(),
            recentIds = setOf("lib00000001", "lib00000002"),
            seedId = seed.id
        )
        assertTrue("a recent song is not repeated while another answer exists", strict.isEmpty())
        val repeated = EndlessQueue.pick(
            pools = EndlessQueue.pools(
                radio = emptyList(),
                neighbourRadio = emptyList(),
                library = known,
                chart = emptyList(),
                lastResort = known
            ),
            queuedIds = emptySet(),
            recentIds = setOf("lib00000001", "lib00000002"),
            seedId = seed.id
        )
        assertEquals(
            "the last resort keeps the queue going with what it has",
            listOf("lib00000001", "lib00000002"),
            repeated.map { it.id }
        )
    }

    @Test
    fun aQuietNetworkStillLeavesASongBehindTheOneThatIsPlaying() {
        val seed = playable("seed0000001", "지금 곡")
        val last = listOf(playable("lib00000001", "들었던 곡"))
        val picked = EndlessQueue.pick(
            pools = EndlessQueue.pools(
                radio = emptyList(),
                neighbourRadio = emptyList(),
                library = emptyList(),
                chart = emptyList(),
                lastResort = last
            ),
            queuedIds = setOf("lib00000001"),
            recentIds = emptySet(),
            seedId = seed.id
        )
        assertEquals(listOf("lib00000001"), picked.map { it.id })
    }

    // ---------------------------------------------------------------- keeping the mix

    @Test
    fun aDaysMixIsKeptAsAPlaylistOfTheListenersOwnOnce() {
        val store = LibraryStore.get(ApplicationProvider.getApplicationContext())
        val day = "mix_2026-12-06-v171"
        // A date-shaped id the mix rules accept (the suffix only keeps test runs apart).
        val id = DailyMix.playlistId(DailyMix.key(1_796_000_000_000L))
        store.deletePlaylist(id)
        val tracks = listOf(catalogue("11", "노래 하나", "가수"), catalogue("12", "노래 둘", "가수"))
        store.saveDailyMix(id, DailyMix.name(DailyMix.keyOfId(id)), tracks)
        val mix = store.state.value.playlists.firstOrNull { it.id == id }
        assertNotNull("the day's mix is a real playlist", mix)

        val kept = store.saveMixAsPlaylist(mix!!)
        assertNotNull(kept)
        assertTrue("a playlist of the listener's own", kept!!.id.startsWith("pl_"))
        assertFalse(DailyMix.isMix(kept.id))
        assertTrue(kept.name.startsWith("오늘의 믹스 ("))
        assertEquals(tracks.size, kept.tracks.size)
        assertEquals("the mix it was kept from", id, kept.sourceId)

        // A second press keeps nothing new.
        val again = store.saveMixAsPlaylist(mix)
        assertEquals(kept.id, again?.id)
        assertEquals(1, store.state.value.playlists.count { it.sourceId == id })

        // Tomorrow's mix is pruned; the kept playlist stays.
        store.deletePlaylist(id)
        assertTrue(store.state.value.playlists.any { it.id == kept.id })
        assertEquals(kept.id, store.savedMix(id)?.id)

        store.deletePlaylist(kept.id)
    }

    @Test
    fun aKeptMixIsNamedAfterItsDay() {
        assertEquals("오늘의 믹스 (12월 6일)", DailyMix.savedName("2026-12-06"))
        assertEquals("오늘의 믹스 (1월 21일)", DailyMix.savedName("2027-01-21"))
        assertNull(LibraryStore.get(ApplicationProvider.getApplicationContext()).savedMix("mix_1999-01-01"))
        // An empty mix has nothing to keep.
        val empty = Playlist(id = "mix_2026-12-07", name = "12월 7일의 선곡", tracks = emptyList())
        assertNull(LibraryStore.get(ApplicationProvider.getApplicationContext()).saveMixAsPlaylist(empty))
    }

    // ---------------------------------------------------------------- lyrics of a new song

    /**
     * 아일릿 "체포하겠어": the US store knows the same recording as `NOT CUTE ANYMORE` by
     * `ILLIT`, which is the name the lyric databases wrote the words under. The alternate
     * name is read out of the store's own answer.
     */
    @Test
    fun theEnglishOriginalOfAKoreanReleaseIsFoundInTheStoresAnswer() {
        val original = catalogue("3912", "체포하겠어", "아일릿(ILLIT)")
        val usRows = listOf(
            Track(id = "itunes:3912", title = "NOT CUTE ANYMORE", artist = "ILLIT", durationSec = 198),
            Track(id = "itunes:9999", title = "Some Other Song", artist = "Other Artist", durationSec = 200)
        )
        val names = ITunes.alternateNames(original, usRows)
        assertTrue(names.contains("NOT CUTE ANYMORE" to "ILLIT"))
        assertTrue("another artist is not this song", names.none { it.second == "Other Artist" })
    }

    @Test
    fun aRowWithoutAnArtistIsNotAnotherName() {
        val original = catalogue("3913", "체포하겠어", "아일릿(ILLIT)")
        val rows = listOf(Track(id = "itunes:2", title = "NOT CUTE ANYMORE", artist = "", durationSec = 200))
        assertTrue(ITunes.alternateNames(original, rows).isEmpty())
    }

    /**
     * The same recording under another language's title is found by its length: ILLIT's
     * "체포하겠어" and `NOT CUTE ANYMORE` are both 2:12, and the artist's own shelf answers
     * both.
     */
    @Test
    fun theEnglishOriginalIsTheArtistsRowOfTheSameLength() {
        val shelf = listOf(
            Track(id = "itunes:1", title = "You’re Under Arrest", artist = "ILLIT", durationSec = 182),
            Track(id = "itunes:2", title = "NOT CUTE ANYMORE", artist = "ILLIT", durationSec = 132),
            Track(id = "itunes:3", title = "Magnetic", artist = "ILLIT", durationSec = 161)
        )
        val same = ITunes.sameLength(132, shelf)
        assertEquals(listOf("NOT CUTE ANYMORE"), same.map { it.title })
        assertTrue("an unknown length matches nothing", ITunes.sameLength(0, shelf).isEmpty())
    }

    /** Only a Korean title or artist needs the English original: an English one is itself. */
    @Test
    fun onlyAKoreanReleaseIsAskedForItsEnglishOriginal() {
        assertTrue(LyricsRepository.asksAlternates(catalogue("1", "체포하겠어", "아일릿(ILLIT)")))
        assertTrue(LyricsRepository.asksAlternates(track("abcdefghijk", "NOT CUTE ANYMORE", "아일릿")))
        assertFalse(LyricsRepository.asksAlternates(track("abcdefghijk", "NOT CUTE ANYMORE", "ILLIT")))
    }

    private fun lyrics(text: String, source: String = "LRCLIB", synced: Boolean = true) = Lyrics(
        lines = text.split('\n').mapIndexed { index, line ->
            LyricLine(startMs = index * 2_000L, endMs = index * 2_000L + 1_800L, text = line)
        },
        source = source,
        synced = synced
    )

    /**
     * The first words win. A provider that is slow (or hung) is not waited for any more:
     * the answer that is ready is returned at once, which is what makes the lyrics of a
     * new song show up on the first try instead of on the fourth.
     */
    @Test
    fun theFirstWordsThatArriveAreShown() = runBlocking {
        val start = System.currentTimeMillis()
        val answer = LyricsRepository.firstAnswer(
            asks = listOf(
                { delay(30_000); lyrics("늦은 답") },
                { delay(40); lyrics("먼저 온 답") }
            ),
            timeoutMs = 3_000
        )
        val took = System.currentTimeMillis() - start
        assertNotNull(answer)
        assertEquals("먼저 온 답", answer!!.lines.first().text)
        assertTrue("the slow provider is not waited for (took ${took}ms)", took < 1_500)
    }

    @Test
    fun aProviderThatHasNothingDoesNotAnswerTheRace() = runBlocking {
        val answer = LyricsRepository.firstAnswer(
            asks = listOf(
                { delay(10); null },
                { delay(20); Lyrics(lines = emptyList(), source = "LRCLIB", synced = false) },
                { delay(30); lyrics("진짜 가사") }
            ),
            timeoutMs = 2_000
        )
        assertEquals("진짜 가사", answer?.lines?.firstOrNull()?.text)
    }

    @Test
    fun theRaceEndsWhenNoProviderHasWords() = runBlocking {
        val start = System.currentTimeMillis()
        val answer = LyricsRepository.firstAnswer(
            asks = listOf({ delay(5_000); lyrics("늦은 답") }),
            timeoutMs = 150
        )
        assertNull(answer)
        assertTrue(System.currentTimeMillis() - start < 1_000)
    }
}
