package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.LyricsRepository
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The 1.7.1 lyric fix on the wire, against the song the listener reported: 아일릿 (ILLIT)
 * "체포하겠어" is `NOT CUTE ANYMORE` in the US store and in the lyric databases, and its
 * words used to appear only on the fourth try.
 *
 * Both checks are timed: the first lookup has to come back with words in one go, and the
 * English original has to be found without the databases being asked first.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LiveV171Test {

    private val reported = Track(
        id = "AAAAAAAAAAA",
        title = "체포하겠어",
        artist = "아일릿(ILLIT)",
        durationSec = 132
    )

    @Test
    fun theEnglishOriginalIsFoundWithoutWaitingForTheDatabases() = runBlocking {
        val start = System.currentTimeMillis()
        val names = ITunes.alternateTitles(reported, 132_000)
        val took = System.currentTimeMillis() - start
        println("alternateTitles took ${took}ms -> $names")
        assertTrue("the English original is among the names: $names", names.any {
            it.first.contains("NOT CUTE ANYMORE", true)
        })
        assertTrue("the lookup answers in a moment (took ${took}ms)", took < 4_000)
    }

    /**
     * The path that used to be cancelled: a row the databases do not know under its Korean
     * name, whose English original is found in the store and then in the databases. The
     * store lookup and the words together have to finish in a moment, because they run at
     * the same time as every other provider.
     */
    @Test
    fun theEnglishOriginalAndItsWordsArriveTogether() = runBlocking {
        val start = System.currentTimeMillis()
        val names = ITunes.alternateTitles(reported, 132_000)
        val name = names.firstOrNull { it.first.contains("NOT CUTE ANYMORE", true) }
        assertNotNull("the English original is known: $names", name)
        val english = reported.copy(
            id = reported.id + "#alt:" + name!!.first.take(24),
            title = name.first,
            artist = name.second,
            match = listOf(name.first, name.second).joinToString(" ")
        )
        val lyrics = LyricsRepository.load(english, emptyList(), 132_000)
        val took = System.currentTimeMillis() - start
        println("store + english words took ${took}ms -> ${lyrics?.source} / ${lyrics?.lines?.size} lines")
        assertNotNull("the English original has words", lyrics)
        assertTrue("the whole path is quick (took ${took}ms)", took < 5_000)
    }

    @Test
    fun theLyricsOfTheReportedSongComeBackOnTheFirstLookup() = runBlocking {
        val start = System.currentTimeMillis()
        val lyrics = LyricsRepository.load(reported, emptyList(), 132_000)
        val took = System.currentTimeMillis() - start
        println("load took ${took}ms -> ${lyrics?.source} / ${lyrics?.lines?.size} lines")
        assertNotNull("the words are found on the first try", lyrics)
        assertTrue("the answer is quick (took ${took}ms)", took < 6_000)
        val text = lyrics!!.lines.joinToString(" ") { it.text }
        println(text.take(200))
        assertTrue("the words are the song's own", text.contains("cute", true) || text.contains("체포", true))
    }
}
