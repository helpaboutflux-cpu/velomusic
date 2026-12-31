package com.velomusic.app

import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.FlowPace
import com.velomusic.app.data.RemoteCommand
import com.velomusic.app.data.RemoteControl
import com.velomusic.app.data.RemoteNow
import com.velomusic.app.data.RemoteQueueEntry
import com.velomusic.app.data.Track
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.ui.WaterFlow
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What 1.8.0 holds without a screen.
 *
 * Three fixes that are pure arithmetic or pure decisions, and so can be checked here:
 *
 *  - 설정 > 애니메이션 속도 scales the water flow's clock and leaves its curves alone;
 *  - a Velo Connect "jump" travels as the song, not as a row number, so a queue that moved
 *    on between two polls still lands on the row the listener tapped;
 *  - an artist page's song list no longer takes a general YouTube video for a song.
 */
class V180Test {

    private fun track(id: String, title: String, artist: String) =
        Track(id = id, title = title, artist = artist)

    // ------------------------------------------------------------------
    // The pace of the water flow
    // ------------------------------------------------------------------

    @Test
    fun theDefaultPaceLeavesTheMochyClockUntouched() {
        assertEquals(1.0f, FlowPace.NORMAL, 0.0001f)
        // 1.00x is the measured clock itself: same numbers as the constants.
        assertEquals(WaterFlow.OPENING_HOLD_MS, WaterFlow.openingHoldMs(FlowPace.NORMAL))
        assertEquals(WaterFlow.OPENING_FLIGHT_MS, WaterFlow.openingFlightMs(FlowPace.NORMAL))
        assertEquals(WaterFlow.PLAYER_STIFFNESS, WaterFlow.playerStiffness(FlowPace.NORMAL), 0.0001f)
        // v2.15.24: the player's move is the 420ms tween, so at 1.00x its own duration is the constant.
        assertEquals(WaterFlow.playerFlowMs(FlowPace.NORMAL), WaterFlow.openMs(FlowPace.NORMAL))
        assertEquals(WaterFlow.PLAYER_FLOW_MS, WaterFlow.openMs(FlowPace.NORMAL))
    }

    @Test
    fun thePaceMultipliesEveryDuration() {
        // The logo's own tween is time, so a faster pace is less of it (v2.4.0: a pace is a
        // speed - 1.80x's flight is the 660ms one run sooner - which the old multiply got
        // backwards).
        assertEquals((150 / 0.65f).toInt(), WaterFlow.openingHoldMs(FlowPace.SLOW))
        assertEquals(660f / 0.65f, WaterFlow.openingFlightMs(FlowPace.SLOW).toFloat(), 2f)
        assertEquals(660f / 1.5f, WaterFlow.openingFlightMs(FlowPace.FAST).toFloat(), 1.5f)
        assertTrue(WaterFlow.openingFlightMs(FlowPace.FAST) < WaterFlow.openingFlightMs(FlowPace.NORMAL))
        // v2.7.0 opens at the measured clock again, so the default IS the 660ms flight.
        assertEquals(
            WaterFlow.openingFlightMs(FlowPace.NORMAL),
            WaterFlow.openingFlightMs(FlowPace.DEFAULT)
        )
        // v2.15.24: the player's own move is a tween now, so the pace divides its 420ms like
        // every other tween (0.65x is longer, 1.50x is sooner).
        val normal = WaterFlow.openMs(FlowPace.NORMAL)
        assertTrue(WaterFlow.openMs(FlowPace.SLOW) > normal)
        assertTrue(normal > WaterFlow.openMs(FlowPace.FAST))
        assertEquals(FlowPace.duration(WaterFlow.PLAYER_FLOW_MS, FlowPace.SLOW), WaterFlow.openMs(FlowPace.SLOW))
        assertEquals(FlowPace.duration(WaterFlow.PLAYER_FLOW_MS, FlowPace.FAST), WaterFlow.openMs(FlowPace.FAST))
        // Opening and closing are one move.
        assertEquals(WaterFlow.openMs(FlowPace.FAST), WaterFlow.closeMs(FlowPace.FAST))
    }

    @Test
    fun theSliderRunsFromHalfToDoubleInTwentieths() {
        assertEquals(0.5f, FlowPace.MIN, 0.0001f)
        assertEquals(2.0f, FlowPace.MAX, 0.0001f)
        assertEquals(0.05f, FlowPace.STEP, 0.0001f)
        // A dragged value lands on the grid: 1.3499999 is shown, stored and run as 1.35.
        assertEquals(1.35f, FlowPace.snap(1.3499999f), 0.0001f)
        assertEquals("1.35x", FlowPace.scale(1.3499999f))
        var value = FlowPace.MIN
        while (value <= FlowPace.MAX + 0.001f) {
            assertEquals(value, FlowPace.snap(value), 0.001f)
            value += FlowPace.STEP
        }
        // The ends are the ends: the slider cannot be dragged past them.
        assertEquals(FlowPace.MIN, FlowPace.snap(0.1f), 0.0001f)
        assertEquals(FlowPace.MAX, FlowPace.snap(4f), 0.0001f)
    }

    @Test
    fun thePresetsReadAsTheListenerNamedThem() {
        assertEquals(6, FlowPace.options.size)
        assertEquals(
            listOf("0.65x", "0.80x", "1.00x", "1.20x", "1.50x", "1.80x"),
            FlowPace.options.map { it.scale }
        )
        assertEquals(
            listOf("여운", "물결", "감성", "부드럽게", "경쾌하게", "생동감"),
            FlowPace.options.map { it.label }
        )
        // v2.7.0 opens at 1.00x - the measured clock - after the listener sent back the
        // 1.80x the previous build forced. 1.80x is still there as the fastest preset.
        assertEquals("감성", FlowPace.options.filter { it.isDefault }.single().label)
        assertEquals(1.00f, FlowPace.DEFAULT, 0.0001f)
        assertEquals("생동감", FlowPace.label(1.8f))
        assertEquals("생동감", FlowPace.label(1.8f))
        // A slider left on a preset says its name; between two, it says what it is.
        assertEquals("경쾌하게", FlowPace.label(1.5f))
        assertEquals("부드럽게", FlowPace.label(1.2f))
        assertEquals("직접 설정", FlowPace.label(1.35f))
        assertEquals("1.35x", FlowPace.scale(1.35f))
    }

    // ------------------------------------------------------------------
    // Velo Connect: a jump is a song
    // ------------------------------------------------------------------

    @Test
    fun aJumpCommandCarriesTheSongNotOnlyItsRow() {
        val cmd = RemoteCommand(
            id = "abc123",
            action = "jump",
            from = "phone001",
            at = 1_800_000_000_000L,
            index = 3,
            trackId = "dQw4w9WgXcQ"
        )
        val back = RemoteCommand.fromJson(JSONObject(cmd.toJson().toString()))!!
        assertEquals("jump", back.action)
        assertEquals(3, back.index)
        assertEquals("dQw4w9WgXcQ", back.trackId)
        // An older sender writes only the row; that still parses.
        val old = RemoteCommand.fromJson(JSONObject("{\"id\":\"x\",\"action\":\"jump\",\"from\":\"web\",\"at\":1,\"index\":2}"))!!
        assertEquals("", old.trackId)
        assertEquals(2, old.index)
    }

    @Test
    fun theSongWinsAndTheRowIsOnlyAFallback() {
        val published = listOf(
            RemoteQueueEntry("aaa", "A"),
            RemoteQueueEntry("bbb", "B"),
            RemoteQueueEntry("ccc", "C")
        )
        // The song the listener tapped: the row it happens to be now does not matter.
        assertEquals("ccc", RemoteControl.jumpTarget("ccc", 0, published))
        // An older key with only a row: the sender's own published queue turns it into a song.
        assertEquals("bbb", RemoteControl.jumpTarget("", 1, published))
        // A row outside the published list has no song to name.
        assertEquals("", RemoteControl.jumpTarget("", 9, published))
        assertEquals("", RemoteControl.jumpTarget("", -1, emptyList()))
    }

    @Test
    fun aCommandIsCarriedOutOnceAndOnlyByItsAddressee() {
        val cmd = RemoteCommand("id1", "next", "phone001", 1_000L, -1, "")
        assertTrue(RemoteControl.shouldApply(cmd, "tablet02", 2_000L))
        assertFalse("the sender never runs its own key", RemoteControl.shouldApply(cmd, "phone001", 2_000L))
        assertFalse(
            "an old key is stale",
            RemoteControl.shouldApply(cmd, "tablet02", 1_000L + RemoteControl.COMMAND_WINDOW_MS + 1)
        )
        // An already handled key (empty action) is never run again.
        assertFalse(RemoteControl.shouldApply(cmd.copy(action = ""), "tablet02", 2_000L))
    }

    @Test
    fun theWebsSnapshotIsReadAsTheSingletonOfItsOwn() {
        // The exact shape the web writes (js/connect.js): its queue starts at the song it is
        // playing, so queueIndex is 0 and the first row is the current one.
        val json = JSONObject(
            """
            {"v":2,"deviceId":"web00abc","device":"웹 · Windows","trackId":"dQw4w9WgXcQ",
             "title":"APT.","artist":"로제","thumbnail":"https://i.ytimg.com/vi/x/hq.jpg",
             "playing":true,"pos":12000,"queue":2,"queueIndex":0,
             "queueList":[{"id":"dQw4w9WgXcQ","title":"APT.","artist":"로제","dur":170},
                          {"id":"aaaabbbbccc","title":"Next","artist":"Someone","dur":180}],
             "at":1800000000000}
            """.trimIndent()
        )
        val now = RemoteNow.fromJson(json)
        assertTrue(now != null && now.hasTrack)
        assertTrue(now!!.deviceId.isNotBlank())
        assertEquals("dQw4w9WgXcQ", now.trackId)
        assertEquals(2, now.queueTracks.size)
        // The web publishes its queue starting at the song it is playing: row 0 is now.
        assertEquals(0, now.queueIndex)
        assertEquals(2, now.queueSize)
        assertEquals("웹 · Windows", now.deviceName)
    }

    @Test
    fun aDeviceThatIsPlayingIsShownOverOneThatIsPaused() {
        val now = 1_800_000_000_000L
        val paused = RemoteNow(
            deviceId = "tablet", deviceName = "SM-X", trackId = "a", title = "Paused",
            playing = false, updatedAt = now - 5_000
        )
        val playing = RemoteNow(
            deviceId = "web", deviceName = "웹", trackId = "b", title = "Playing",
            playing = true, updatedAt = now - 60_000
        )
        assertEquals("web", RemoteControl.freshest(listOf(paused, playing), now)?.deviceId)
        // Two playing devices: the newest one.
        val older = playing.copy(deviceId = "old", updatedAt = now - 90_000)
        assertEquals("web", RemoteControl.freshest(listOf(older, playing), now)?.deviceId)
        // Nothing playing: the newest live row still fills the card, paused.
        val solo = RemoteControl.freshest(listOf(playing.copy(playing = false)), now)
        assertTrue(solo != null)
        assertFalse(solo!!.playing)
    }

    @Test
    fun aSnapshotOlderThanTheWindowIsNotNowPlaying() {
        val now = 1_800_000_000_000L
        val stale = RemoteNow(
            deviceId = "tablet", deviceName = "SM-X", trackId = "a", title = "Old",
            playing = true, updatedAt = now - RemoteControl.LIVE_WINDOW_MS - 1
        )
        assertNull(RemoteControl.freshest(listOf(stale), now))
        // A row with no clock at all is not shown either.
        assertNull(RemoteControl.freshest(listOf(stale.copy(updatedAt = 0L)), now))
    }

    // ------------------------------------------------------------------
    // The artist page is a discography
    // ------------------------------------------------------------------

    @Test
    fun onlyTheLabelsOwnArtTrackJoinsTheSongList() {
        val artist = "아일릿"
        val catalogue = listOf(track("itunes:1", "체포하겠어", "ILLIT"))
        val youtube = listOf(
            // The label's own audio: this is the recording.
            track("aaaaaaaaaaa", "체포하겠어", "아일릿 - Topic"),
            // A music show stage, a fancam and a cover: all titled right, none of them songs.
            track("bbbbbbbbbbb", "아일릿 - 체포하겠어 (Music Bank)", "KBS Kpop"),
            track("ccccccccccc", "체포하겠어 직캠", "fancam_kr"),
            track("ddddddddddd", "체포하겠어 (cover)", "somebody")
        )
        val merged = ArtistCatalog.merge(
            library = emptyList(),
            catalogue = catalogue,
            youtube = youtube,
            artist = artist,
            alsoKnownAs = listOf("ILLIT")
        )
        val ids = merged.map { it.id }
        assertTrue("the catalogue row stays", ids.contains("itunes:1"))
        assertTrue("the art track joins it", ids.contains("aaaaaaaaaaa"))
        assertFalse("a stage is not a song", ids.contains("bbbbbbbbbbb"))
        assertFalse("a fancam is not a song", ids.contains("ccccccccccc"))
        assertFalse("a cover is not a song", ids.contains("ddddddddddd"))
        assertTrue(OfficialAudio.isTopicChannel("아일릿 - Topic"))
        assertTrue(OfficialAudio.isTopicChannel("ILLIT - topic"))
        assertFalse(OfficialAudio.isTopicChannel("KBS Kpop"))
    }

    @Test
    fun theCatalogueAloneStillFillsThePage() {
        // No YouTube answer at all: the store's own songs are the page, as before.
        val merged = ArtistCatalog.merge(
            library = emptyList(),
            catalogue = listOf(track("itunes:9", "NEON", "A2O")),
            youtube = emptyList(),
            artist = "A2O"
        )
        assertEquals(1, merged.size)
        assertEquals("NEON", merged[0].title)
    }
}
