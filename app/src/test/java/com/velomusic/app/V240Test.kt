package com.velomusic.app

import com.velomusic.app.data.FlowPace
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackRestore
import com.velomusic.app.player.SavedSession
import com.velomusic.app.player.WidgetCommand
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.ui.IntroState
import com.velomusic.app.widget.VeloWidgets
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import com.velomusic.app.widget.WidgetActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What 2.4.0 holds without a screen.
 *
 * The parts of this update that are decisions or arithmetic rather than pixels:
 *
 *  - a widget's key is a broadcast that names a player command, never an activity;
 *  - the last session survives a full restart (song, queue, playhead);
 *  - a song's identity folds the guest credits, the "- Single" tails and an artist's
 *    channel decoration, and a shorter title is still the same recording;
 *  - a row is never matched to another song that merely shares its title;
 *  - a caption track is named apart from the auto-generated one;
 *  - the animation pace is a speed, and the app opens at 1.80x.
 */
class V240Test {

    private fun track(
        id: String,
        title: String,
        artist: String,
        durationSec: Long = 0L,
        channel: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        durationSec = durationSec,
        sourceChannel = channel
    )

    // ------------------------------------------------------------------
    // The widgets' keys
    // ------------------------------------------------------------------

    @Test
    fun everyTransportKeyOnAWidgetIsOnePlayerCommand() {
        assertEquals(WidgetCommand.TOGGLE, WidgetActions.commandOf(VeloWidgets.ACTION_TOGGLE))
        assertEquals(WidgetCommand.NEXT, WidgetActions.commandOf(VeloWidgets.ACTION_NEXT))
        assertEquals(WidgetCommand.PREVIOUS, WidgetActions.commandOf(VeloWidgets.ACTION_PREV))
        assertEquals(WidgetCommand.LIKE, WidgetActions.commandOf(VeloWidgets.ACTION_LIKE))
        // A key that is not a transport key is not answered as one, and the open key is
        // the only one that may bring a screen up.
        assertNull(WidgetActions.commandOf(null))
        assertNull(WidgetActions.commandOf(VeloWidgets.ACTION_PLAY_MIX))
        assertNull(WidgetActions.commandOf(VeloWidgets.ACTION_OPEN))
    }

    @Test
    fun eachWidgetActionIsItsOwnNameInsideTheAppsOwnPackage() {
        val actions = listOf(
            VeloWidgets.ACTION_TOGGLE,
            VeloWidgets.ACTION_NEXT,
            VeloWidgets.ACTION_PREV,
            VeloWidgets.ACTION_LIKE,
            VeloWidgets.ACTION_PLAY_MIX,
            VeloWidgets.ACTION_PLAY_TRACK,
            VeloWidgets.ACTION_OPEN
        )
        assertEquals(actions.size, actions.distinct().size)
        assertTrue(actions.all { it.startsWith("com.velomusic.app.widget.") })
    }

    // ------------------------------------------------------------------
    // The last session
    // ------------------------------------------------------------------

    @Test
    fun theSessionCarriesTheSongTheQueueAndThePlayhead() {
        val queue = listOf(
            track("aaaaaaaaaaa", "첫 곡", "가수", 201),
            track("bbbbbbbbbbb", "둘째 곡", "가수", 187),
            track("ccccccccccc", "셋째 곡", "다른 가수", 240)
        )
        val session = SavedSession(queue, index = 1, positionMs = 73_500, playing = true, queueTitle = "내 재생목록")
        val back = SavedSession.fromJson(session.toJson().toString())
        assertNotNull(back)
        assertEquals(queue, back!!.queue)
        assertEquals(1, back.index)
        assertEquals(73_500L, back.positionMs)
        assertEquals("내 재생목록", back.queueTitle)
        assertEquals("둘째 곡", back.current?.title)
    }

    @Test
    fun aSessionWithNoSongIsNoSession() {
        assertNull(SavedSession.fromJson(null))
        assertNull(SavedSession.fromJson(""))
        assertNull(SavedSession.fromJson("not json"))
        assertNull(SavedSession.fromJson("{}"))
        // A stored index past the queue is clamped, never used as it is.
        val raw = SavedSession(listOf(track("aaaaaaaaaaa", "한 곡", "가수")), index = 9, positionMs = -50)
            .toJson()
        val back = SavedSession.fromJson(raw.toString())!!
        assertEquals(0, back.index)
        assertEquals(0L, back.positionMs)
    }

    // ------------------------------------------------------------------
    // A song's identity
    // ------------------------------------------------------------------

    @Test
    fun aGuestCreditAndASingleTailAreNotPartOfTheSong() {
        val plain = SongIdentity.titleKey("Remember Me")
        assertEquals(plain, SongIdentity.titleKey("Remember Me (feat. 김아무개)"))
        assertEquals(plain, SongIdentity.titleKey("Remember Me (feat. Someone Else) - Single"))
    }

    @Test
    fun aChannelsDecorationIsNotPartOfTheArtist() {
        val plain = SongIdentity.artistKey("코코")
        assertEquals(plain, SongIdentity.artistKey("코코 Official"))
        assertEquals(plain, SongIdentity.artistKey("코코 - Topic"))
    }

    @Test
    fun aShorterTitleIsStillTheSameRecording() {
        // 웃소's own upload is titled "무인도" while the row came in as "웃소의 무인도".
        // The official gate vouches for the channel; the score used to be cut just above
        // this pair, so the song was reported as unplayable everywhere (v2.4.0).
        val song = track("", "웃소의 무인도", "웃소", 219)
        val upload = track("dQw4w9WgXcQ", "무인도", "웃소", 220, channel = "웃소")
        val picked = OfficialSources.pick(song, listOf(upload))
        assertNotNull(picked)
        assertEquals("dQw4w9WgXcQ", picked!!.id)
    }

    @Test
    fun aStageIsStillNeverTheRecording() {
        val song = track("", "Remember Me", "코코", 200)
        val stage = track("dQw4w9WgXcQ", "Remember Me (라이브)", "음악방송", 205, channel = "KBS Kpop")
        assertNull(OfficialSources.pick(song, listOf(stage)))
    }

    @Test
    fun aRowIsNotMatchedToAnotherSongWithTheSameTitle() {
        val one = track("aaaaaaaaaaa", "Home", "가수 A")
        val two = track("bbbbbbbbbbb", "Home", "가수 B")
        val queue = listOf(one, two)
        // By id: exact.
        assertEquals(1, PlaybackRestore.indexOf(queue, "bbbbbbbbbbb"))
        // A row that only carries the title is not enough: it used to pick the first row
        // with that title, which played the wrong song (v2.4.0).
        assertEquals(0, PlaybackRestore.indexOf(queue, "Home"))
        assertEquals(-1, PlaybackRestore.indexOf(queue, "Home (Live)"))
    }

    // ------------------------------------------------------------------
    // Lyrics
    // ------------------------------------------------------------------

    @Test
    fun aCaptionTrackIsNamedApartFromTheAutoOne() {
        assertEquals("유튜브 자막", LyricsRepository.displayName(LyricsRepository.CAPTION))
        assertEquals("유튜브 자동 자막", LyricsRepository.displayName(LyricsRepository.AUTO_CAPTION))
        assertEquals("유튜브 뮤직", LyricsRepository.displayName("YouTube 뮤직"))
        // A provider's own name is left alone.
        assertEquals("LRCLIB", LyricsRepository.displayName("LRCLIB"))
        assertNotEquals(LyricsRepository.CAPTION, LyricsRepository.AUTO_CAPTION)
    }

    @Test
    fun theKoreanWordsWinOverARomanisedFile() {
        val romanised = Lyrics(
            lines = listOf(
                LyricLine(0, 3000, "Bunmyeong da anda mideossji"),
                LyricLine(3000, 6000, "I know for sure and I believed it"),
                LyricLine(6000, 9000, "Oh oh oh")
            ),
            source = "LRCLIB",
            synced = true
        )
        val korean = Lyrics(
            lines = listOf(
                LyricLine(0, 3000, "분명 다 안다 믿었지"),
                LyricLine(3000, 6000, "그게 아닌 걸 알게 됐어"),
                LyricLine(6000, 9000, "오 오 오")
            ),
            source = "Netease",
            synced = false
        )
        assertTrue(LyricsSync.better(romanised, korean))
        assertFalse(LyricsSync.better(korean, romanised))
    }

    @Test
    fun anEmptyAnswerNeverReplacesTheWordsOnScreen() {
        val shown = Lyrics(
            lines = listOf(LyricLine(0, 3000, "한 줄"), LyricLine(3000, 6000, "두 줄")),
            source = "LRCLIB",
            synced = true
        )
        assertFalse(LyricsSync.better(shown, null))
        val empty = Lyrics(lines = emptyList(), source = "Kugou", synced = false)
        assertFalse(LyricsSync.better(shown, empty))
        assertTrue(LyricsSync.better(null, shown))
    }

    // ------------------------------------------------------------------
    // The pace
    // ------------------------------------------------------------------

    @Test
    fun thePaceIsASpeedSoAShorterClockIsFaster() {
        assertEquals(660, FlowPace.duration(660, FlowPace.NORMAL))
        // v2.7.0 opens at the measured clock; the 1.80x v2.4.0 forced still answers 366ms
        // for a listener who chooses it.
        assertEquals(660, FlowPace.duration(660, FlowPace.DEFAULT))
        assertEquals(366, FlowPace.duration(660, FlowPace.FORCED_240))
        assertTrue(FlowPace.duration(660, FlowPace.FAST) < 660)
        assertTrue(FlowPace.duration(660, FlowPace.SLOW) > 660)
    }

    @Test
    fun theAppOpensAtTheMeasuredClock() {
        // v2.4.0 opened at 1.80x; the listener reported the opening as too fast, so 2.7.0
        // opens at 1.00x and the slider still reaches 2.00x.
        assertEquals(1.00f, FlowPace.DEFAULT, 0.0001f)
        assertEquals("1.00x", FlowPace.scale(FlowPace.DEFAULT))
        assertEquals(FlowPace.DEFAULT, FlowPace.snap(Float.NaN), 0.0001f)
        assertEquals(FlowPace.DEFAULT, FlowPace.options.single { it.isDefault }.value, 0.0001f)
    }

    // ------------------------------------------------------------------
    // The opening's own hand-over to the home
    // ------------------------------------------------------------------

    @Test
    fun theHomeWaitsForTheOpeningToLand() {
        runBlocking {
            IntroState.reset()
            assertFalse(IntroState.landed.value)
            val waiting = launch { IntroState.awaitLanded() }
            delay(120)
            // Nothing has landed yet: the home's fetch would still be waiting here.
            assertTrue(waiting.isActive)
            IntroState.landed.value = true
            waiting.join()
            assertTrue(IntroState.landed.value)
        }
    }

    @Test
    fun anOpeningThatNeverPlaysDoesNotHoldTheHomeForEver() {
        runBlocking {
            IntroState.reset()
            val finished = withTimeoutOrNull(2_000) {
                IntroState.awaitLanded(maxMs = 200)
                "done"
            }
            assertEquals("done", finished)
        }
    }
}
