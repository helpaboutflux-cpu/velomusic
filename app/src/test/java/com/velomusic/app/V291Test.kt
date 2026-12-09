package com.velomusic.app

import com.velomusic.app.data.ArtistNames
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.player.SessionResume
import com.velomusic.app.ui.PhoneView
import com.velomusic.app.ui.PlayerPages
import com.velomusic.app.ui.PlayerPill
import com.velomusic.app.ui.QueueSwipe
import com.velomusic.app.ui.WaterFlow
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.9.1: the bottom pill that must always come home, and the play key on a bar the app
 * opened on.
 *
 * Each test holds one of the two rules still, so a later change that lets a flick end on
 * 자세히 again - or lets a cold start's play key do nothing - fails here instead of on the
 * phone.
 */
@RunWith(RobolectricTestRunner::class)
class V291Test {

    private fun track(
        id: String,
        title: String,
        artist: String = "가수",
        kind: TrackKind = TrackKind.MUSIC
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        kind = kind,
        thumbnail = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    )

    @After
    fun putTheDefaultTourBack() {
        PlayerPages.current = PlayerPages.defaultOrder
    }

    // ------------------------------------------------------------------
    // 1. The tour's own order: the player is the first page, always
    // ------------------------------------------------------------------

    @Test
    fun thePlayerIsTheFirstPageWhateverTheSavedOrderSays() {
        // A value an older build (or a hand edit) could leave behind: the player named last.
        val saved = PlayerPages.parse("Lyrics,Queue,Artist,Info,Player")
        assertEquals(PhoneView.Player, saved.first())
        assertEquals(5, saved.size)
        // ... and a value that never names it at all.
        assertEquals(PhoneView.Player, PlayerPages.parse("Info,Artist").first())
        assertEquals(5, PlayerPages.parse("Info,Artist").size)
        // The default, an empty value and a broken one all come home the same way.
        assertEquals(PhoneView.Player, PlayerPages.parse("").first())
        assertEquals(PhoneView.Player, PlayerPages.parse(null).first())
        assertEquals(PhoneView.Player, PlayerPages.parse("Nope,,,").first())
    }

    @Test
    fun aForwardStepOffTheLastPageIsThePlayer() {
        // The default tour, from every page, both ways: a step always lands on a real page
        // and the step after the last one is the player.
        PlayerPages.current = PlayerPages.defaultOrder
        PlayerPages.defaultOrder.forEach { view ->
            for (step in 1..PlayerPages.order.size) {
                var at = view
                repeat(step) { at = PlayerPages.step(at, 1) }
                val expected = PlayerPages.order[(PlayerPages.index(view) + step) % PlayerPages.order.size]
                assertEquals(expected, at)
            }
            assertEquals(PhoneView.Player, PlayerPages.step(PlayerPages.order.last(), 1))
            assertEquals(PlayerPages.order.last(), PlayerPages.step(PhoneView.Player, -1))
        }
    }

    @Test
    fun theTourAlwaysReturnsToThePlayerAfterAFullLapWhicheverWayItIsWalked() {
        // The listener's own order is still the tour, and it still comes home - even one
        // with the details page right after the player.
        val custom = listOf(PhoneView.Player, PhoneView.Info, PhoneView.Queue, PhoneView.Lyrics, PhoneView.Artist)
        PlayerPages.current = custom
        var at = PhoneView.Player
        repeat(custom.size) { at = PlayerPages.step(at, 1) }
        assertEquals(PhoneView.Player, at)
        assertEquals(PhoneView.Player, PlayerPages.step(PhoneView.Artist, 1))
        assertEquals(PhoneView.Artist, PlayerPages.step(PhoneView.Player, -1))
        // A one-page tour is the player itself, and never a crash from the modulo.
        PlayerPages.current = listOf(PhoneView.Player)
        assertEquals(PhoneView.Player, PlayerPages.step(PhoneView.Player, 1))
        assertEquals(PhoneView.Player, PlayerPages.step(PhoneView.Player, -1))
    }

    // ------------------------------------------------------------------
    // 2. The pill's own gesture: a flick turns one page, a tap opens one
    // ------------------------------------------------------------------

    @Test
    fun aLeftwardFlickIsOneStepForwardAndARightwardOneStepBack() {
        // A finger that travels further than the pill's threshold turns the page; the sign
        // of the travel is the direction, so the two can never be swapped.
        assertEquals(1, PlayerPill.step(-70f))
        assertEquals(1, PlayerPill.step(-240f))
        assertEquals(-1, PlayerPill.step(70f))
        assertEquals(-1, PlayerPill.step(240f))
        // Anything shorter is a tap, which opens the page the pill names instead.
        assertEquals(0, PlayerPill.step(0f))
        assertEquals(0, PlayerPill.step(-69f))
        assertEquals(0, PlayerPill.step(69f))
        assertEquals(0, PlayerPill.step(-1f))
    }

    @Test
    fun theLiftThatEndsAFlickIsNotATapOnThePageItJustTurned() {
        // The finger that turned the page lets go a frame or two later; that lift must not
        // also open the page it arrived on.
        assertFalse(PlayerPill.isTap(0))
        assertFalse(PlayerPill.isTap(60))
        assertFalse(PlayerPill.isTap(PlayerPill.TAP_GUARD_MS))
        // A real tap afterwards is a tap.
        assertTrue(PlayerPill.isTap(PlayerPill.TAP_GUARD_MS + 1))
        assertTrue(PlayerPill.isTap(1_500))
    }

    /**
     * The gesture is launched once and lives past every recomposition of the pill, so the
     * lambdas it holds must be the current ones. Holding the ones it was born with is what
     * made every flick be measured from the page the player opened on: a rightward flick
     * always arrived at 자세히 and a leftward one never left 가사, whatever page was on
     * screen (v2.9.1).
     */
    @Test
    fun thePillGestureReachesThePagesThePlayerIsOnNow() {
        val source = sequenceOf(
            File("src/main/java/com/velomusic/app/ui/PlayerScreen.kt"),
            File("app/src/main/java/com/velomusic/app/ui/PlayerScreen.kt")
        ).firstOrNull { it.isFile } ?: error("player screen not found")
        val text = source.readText()
        assertTrue(
            "the pill's gesture must read the current step lambda",
            text.contains("rememberUpdatedState(onStep)")
        )
        assertTrue(
            "the pill's tap must read the current open lambda",
            text.contains("rememberUpdatedState(onOpen)")
        )
        assertTrue("the gesture turns a step at once", text.contains("currentStep(step)"))
        // The old round trip through a captured "how far did the finger go" lambda is gone.
        assertFalse("a stale swipe lambda is still passed", text.contains("onSwipe"))
        // And the step itself is taken from the page on screen, through the tour's order.
        assertTrue(
            "the step must come from the page on screen",
            text.contains("PlayerPages.step(view, step)")
        )
    }

    // ------------------------------------------------------------------
    // 3. The play key on the bar the app opened on
    // ------------------------------------------------------------------

    @Test
    fun aRestoredSessionStartsWithItsOwnQueueRowAndPlace() {
        val a = track("aaaaaaaaaaa", "첫 곡")
        val b = track("bbbbbbbbbbb", "둘째 곡")
        val c = track("ccccccccccc", "셋째 곡")
        val point = SessionResume.point(current = b, queue = listOf(a, b, c), index = 1, positionMs = 73_500)!!
        assertEquals(listOf(a, b, c), point.queue)
        assertEquals(1, point.index)
        assertEquals(73_500L, point.positionMs)
    }

    @Test
    fun aStateThatLostItsQueueStillStartsItsOneSong() {
        // Only the song survived: it becomes the queue, and the player starts it instead of
        // being handed an empty list.
        val song = track("aaaaaaaaaaa", "한 곡")
        val point = SessionResume.point(current = song, queue = emptyList(), index = 4, positionMs = 0)!!
        assertEquals(listOf(song), point.queue)
        assertEquals(0, point.index)
        assertEquals(0L, point.positionMs)
    }

    @Test
    fun aRowOrAPlayheadOutsideTheSessionIsBroughtBackInside() {
        val a = track("aaaaaaaaaaa", "첫 곡")
        val b = track("bbbbbbbbbbb", "둘째 곡")
        assertEquals(1, SessionResume.point(a, listOf(a, b), index = 9, positionMs = 0)!!.index)
        assertEquals(0, SessionResume.point(a, listOf(a, b), index = -3, positionMs = 0)!!.index)
        assertEquals(0L, SessionResume.point(a, listOf(a), index = 0, positionMs = -50)!!.positionMs)
        // No song at all is nothing to start.
        assertNull(SessionResume.point(null, listOf(a, b), index = 0, positionMs = 0))
    }

    /**
     * The key must ask the player whether it holds anything, not the controller alone: on a
     * cold process the controller is connected to a service with no media item, and
     * `toggle()` on that empty player is the press that did nothing (v2.9.1).
     */
    @Test
    fun thePlayKeyChecksThePlayersOwnQueueBeforeItPauses() {
        val source = sequenceOf(
            File("src/main/java/com/velomusic/app/player/PlaybackManager.kt"),
            File("app/src/main/java/com/velomusic/app/player/PlaybackManager.kt")
        ).firstOrNull { it.isFile } ?: error("playback manager not found")
        val text = source.readText()
        val toggle = text.substringAfter("fun toggle() {").substringBefore("val playing =", missingDelimiterValue = text)
        assertTrue(toggle.contains("mediaItemCount"))
        assertTrue("an empty player starts the restored song", toggle.contains("resumeFromState("))

        val playPause = text.substringAfter("fun playPause(context: Context) {")
            .substringBefore("fun next()", missingDelimiterValue = text)
        assertTrue(playPause.contains("liveItems()"))
        assertTrue(playPause.contains("resumeFromState(context)"))
    }

    // ------------------------------------------------------------------
    // 4. The bottom of the player: the strip is a target, the card closes
    // ------------------------------------------------------------------

    @Test
    fun thePillsTouchStripIsTallerThanItsBar() {
        // The bar is 48dp; a thumb reaching from the bottom of the screen lands in the air
        // under it. The strip carries both (v2.9.1).
        assertTrue(PlayerPill.TOUCH_HEIGHT_DP >= 56)
        val source = sequenceOf(
            File("src/main/java/com/velomusic/app/ui/PlayerScreen.kt"),
            File("app/src/main/java/com/velomusic/app/ui/PlayerScreen.kt")
        ).firstOrNull { it.isFile } ?: error("player screen not found")
        val text = source.readText()
        assertTrue(text.contains("PlayerPill.TOUCH_HEIGHT_DP.dp"))
    }

    /**
     * The 가사 제공처 card's own X is the only way out of it. The phone's lyrics page called
     * the panel without handing it a close action, so the key took the ripple and the card
     * stayed on the page (v2.9.1).
     */
    @Test
    fun theLyricsProviderCardClosesFromItsOwnX() {
        val source = sequenceOf(
            File("src/main/java/com/velomusic/app/ui/PlayerScreen.kt"),
            File("app/src/main/java/com/velomusic/app/ui/PlayerScreen.kt")
        ).firstOrNull { it.isFile } ?: error("player screen not found")
        val text = source.readText()
        // Every LyricsInfoPanel call must hand over a close action.
        var at = 0
        var calls = 0
        while (true) {
            val i = text.indexOf("LyricsInfoPanel(", at)
            if (i < 0) break
            calls += 1
            val body = text.substring(i, minOf(text.length, i + 1_800))
            assertTrue(
                "a LyricsInfoPanel without onClose: " + body.take(80).replace("\n", " "),
                body.contains("onClose")
            )
            at = i + 1
        }
        assertTrue("the panel is drawn at least once", calls >= 2)
    }

    // ------------------------------------------------------------------
    // 5. The queue row: its delete field belongs to the pull
    // ------------------------------------------------------------------

    @Test
    fun aQueueRowAtRestShowsNoDeleteField() {
        // A row at rest is pushed nowhere, so none of the field behind it may be drawn -
        // otherwise the red "대기열에서 삭제" showed through every row, under the ≡ handle
        // (v2.9.1).
        assertEquals(0f, QueueSwipe.reveal(0f, 88f), 0.0001f)
        assertEquals(0f, QueueSwipe.reveal(4f, 88f), 0.0001f)
        assertEquals(0f, QueueSwipe.reveal(80f, 0f), 0.0001f)
        // Half a pull is half the field; a full pull is all of it, never more.
        assertEquals(0.5f, QueueSwipe.reveal(-44f, 88f), 0.0001f)
        assertEquals(1f, QueueSwipe.reveal(-88f, 88f), 0.0001f)
        assertEquals(1f, QueueSwipe.reveal(-400f, 88f), 0.0001f)
        // The same pull decides whether letting go takes the song away.
        assertFalse(QueueSwipe.removes(0f, 88f))
        assertFalse(QueueSwipe.removes(-40f, 88f))
        assertTrue(QueueSwipe.removes(-50f, 88f))
        assertTrue(QueueSwipe.removes(-88f, 88f))
    }

    // ------------------------------------------------------------------
    // 6. A title read from disk carries no HTML entity
    // ------------------------------------------------------------------

    @Test
    fun aStoredRowIsReadBackWithoutItsEntities() {
        // The queue row that still said "롤린 (Rollin&#x27;)" was a saved row: the decoder ran
        // where a row arrives, not where one is read back (v2.9.1).
        val json = JSONObject()
            .put("id", "aaaaaaaaaaa")
            .put("title", "롤린 (Rollin&#x27;)")
            .put("artist", "브레이브걸스 &amp; 친구")
            .put("album", "Rollin&#x27;")
        val back = Track.fromJson(json)
        assertEquals("롤린 (Rollin')", back.title)
        assertEquals("브레이브걸스 & 친구", back.artist)
        assertEquals("Rollin'", back.album)
        // A plain row is untouched, and a saved-then-read row stays stable.
        val plain = Track.fromJson(JSONObject().put("id", "b").put("title", "Butter").put("artist", "방탄소년단"))
        assertEquals("Butter", plain.title)
        assertEquals(plain, Track.fromJson(plain.toJson()))
    }

    // ------------------------------------------------------------------
    // 7. The collapsed bar's blur, and the launch
    // ------------------------------------------------------------------

    @Test
    fun theBarsBlurFadesInWithTheCollapse() {
        // At the bar (progress 0) the glass is fully on; it is already part way in by the
        // time the sheet's card has shrunk past the bar, instead of arriving in the last
        // frame; and it is off while the sheet is the page.
        assertEquals(1f, WaterFlow.barGlassIn(0f), 0.0001f)
        assertTrue(WaterFlow.barGlassIn(0.30f) > 0.4f)
        assertTrue(WaterFlow.barGlassIn(0.45f) < WaterFlow.barGlassIn(0.30f))
        assertEquals(0f, WaterFlow.barGlassIn(0.62f), 0.0001f)
        assertEquals(0f, WaterFlow.barGlassIn(1f), 0.0001f)
        // Monotonic: no step up or down in the fade.
        var last = 1f
        var t = 0f
        while (t <= 1f) {
            val v = WaterFlow.barGlassIn(t)
            assertTrue("not monotonic at $t", v <= last + 0.0001f)
            last = v
            t += 0.02f
        }
    }

    @Test
    fun theFirstScreenDoesNotWaitForTheProcessStart() {
        // What a launch draws with stays in VeloApp; the notification channel, the release
        // watch, the account and its syncs moved to DeferredStart, which runs once the
        // opening has landed (v2.9.1).
        val app = sequenceOf(
            File("src/main/java/com/velomusic/app/VeloApp.kt"),
            File("app/src/main/java/com/velomusic/app/VeloApp.kt")
        ).firstOrNull { it.isFile } ?: error("app class not found")
        val onCreate = app.readText().substringAfter("override fun onCreate() {")
        listOf(
            "UpdateWatcher.schedule",
            "UpdateNotifier.ensureChannel",
            "VeloSync.start",
            "RemoteControl.start",
            "FollowNews.start",
            "LyricsSync.start",
            "SpatialLab.probe"
        ).forEach { heavy ->
            assertFalse("a launch still waits for $heavy", onCreate.contains(heavy))
        }
        // ... and it is still all done, just later.
        val deferred = sequenceOf(
            File("src/main/java/com/velomusic/app/DeferredStart.kt"),
            File("app/src/main/java/com/velomusic/app/DeferredStart.kt")
        ).firstOrNull { it.isFile } ?: error("deferred start not found")
        val body = deferred.readText()
        listOf("UpdateWatcher.schedule", "UpdateNotifier.ensureChannel", "VeloSync.start",
            "RemoteControl.start", "FollowNews.start", "LyricsSync.start").forEach {
            assertTrue("$it is not run after the opening", body.contains(it))
        }
    }

    @Test
    fun theDeferredStartRunsOnceAndAfterTheOpening() {
        val app = sequenceOf(
            File("src/main/java/com/velomusic/app/ui/App.kt"),
            File("app/src/main/java/com/velomusic/app/ui/App.kt")
        ).firstOrNull { it.isFile } ?: error("app view not found")
        val text = app.readText()
        // It is started from the same effect that waits for the opening to land.
        val first = text.substringAfter("LaunchedEffect(Unit) {")
        assertTrue("the deferred start waits for the opening", first.contains("IntroState.awaitLanded()") && first.contains("DeferredStart.run("))
        assertTrue("the opening lands first", first.indexOf("IntroState.awaitLanded()") < first.indexOf("DeferredStart.run("))
    }

    // ------------------------------------------------------------------
    // 8. One artist, one name: the Korean spelling, and no channels
    // ------------------------------------------------------------------

    @Test
    fun oneArtistIsOneSongWhateverItsAlphabet() {
        // The two tiles the listener sent: the same song, the same person, two spellings.
        val korean = track("aaaaaaaaaaa", "SUPADOPA", "아야츠노 유니")
        val latin = track("bbbbbbbbbbb", "SUPADOPA", "Ayatsuno Yuni")
        assertEquals(SongIdentity.key(korean.title, korean.artist), SongIdentity.key(latin.title, latin.artist))
        assertEquals("아야츠노 유니", ArtistNames.korean("Ayatsuno Yuni"))
        assertEquals("아야츠노 유니", ArtistNames.korean(" ayatsuno  yuni "))
        assertEquals("아야츠노 유니", ArtistNames.korean("아야츠노 유니"))
        // A name the table does not know is left alone, never guessed at.
        assertEquals("Unknown Band", ArtistNames.korean("Unknown Band"))
        // A store's own answer still wins over this table.
        com.velomusic.app.net.ITunes.artistAliases["ayatsuno yuni"] = "아야츠노 유니 (스텔라이브)"
        assertEquals("아야츠노 유니 (스텔라이브)", com.velomusic.app.net.ITunes.koreanArtist("Ayatsuno Yuni"))
        com.velomusic.app.net.ITunes.artistAliases.remove("ayatsuno yuni")
        assertEquals("아야츠노 유니", com.velomusic.app.net.ITunes.koreanArtist("Ayatsuno Yuni"))
    }

    @Test
    fun aYoutubeChannelIsTheArtistBehindIt() {
        // "Artist - Topic" and "Artist VEVO" are upload accounts, not artists of their own.
        assertEquals("아야츠노 유니", ArtistNames.withoutChannel("아야츠노 유니 - Topic"))
        assertEquals("IU", ArtistNames.withoutChannel("IU VEVO"))
        assertEquals("IU", ArtistNames.withoutChannel("IU - Official"))
        // A name that merely contains the word is not a channel.
        assertEquals("Official髭男dism", ArtistNames.withoutChannel("Official髭男dism"))
        assertEquals("Music For None", ArtistNames.withoutChannel("Music For None"))
    }
}
