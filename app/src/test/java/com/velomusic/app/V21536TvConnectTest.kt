package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.data.TvCommand
import com.velomusic.app.data.TvCommands
import com.velomusic.app.data.TvInbound
import com.velomusic.app.data.TvLinkMachine
import com.velomusic.app.data.TvLinkState
import com.velomusic.app.data.TvProtocol
import com.velomusic.app.data.TvRoomCode
import com.velomusic.app.data.TvState
import com.velomusic.app.data.TvStatus
import com.velomusic.app.data.TvTrack
import com.velomusic.app.net.ArtistNames
import com.velomusic.app.net.ITunes
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.ui.PageBottomScrim
import androidx.compose.ui.graphics.Color
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.37 - Velo Connect `TV와 연결`: the phone as the realtime remote of VeloMusic TV.
 *
 * The TV app speaks one exact protocol over Supabase `soft-hub` Realtime Broadcast:
 *
 *  - topic `realtime:velo-tv:<ROOM>` (8 uppercase alphanumerics), `phx_join` with
 *    `{config:{broadcast:{self:false},presence:{key:""}}}`, a heartbeat every 25s;
 *  - phone -> TV `cmd` `{v, type, positionMs?, volume?, track?, ts}`;
 *  - TV -> phone `state` `{v, playing, positionMs, durationMs, volume, shuffle, repeat,
 *    track, queueCount, deviceName, ts}`.
 *
 * These tests pin the normalization of the code the listener pastes, the JSON both ways,
 * the parsing of partial state, and the reconnect/disconnect transitions of the link.
 */
class V21536TvConnectTest {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21536() {
        assertEquals("2.15.37", BuildConfig.VERSION_NAME)
        assertEquals(92, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 92"))
        assertTrue(gradle.contains("versionName = \"2.15.37\""))
        assertTrue(
            File(app, "release-notes-2.15.37.md").isFile ||
                File("release-notes-2.15.37.md").isFile ||
                File("../release-notes-2.15.37.md").isFile ||
                File("../../release-notes-2.15.37.md").isFile
        )
    }

    // ---- 1. the room code --------------------------------------------------------------

    @Test
    fun roomCodeAcceptsRawHyphenatedSpacedAndLowercase() {
        assertEquals("ABCD2345", TvRoomCode.normalize("ABCD2345"))
        assertEquals("ABCD2345", TvRoomCode.normalize("ABCD-2345"))
        assertEquals("ABCD2345", TvRoomCode.normalize("abcd2345"))
        assertEquals("ABCD2345", TvRoomCode.normalize("abcd-2345"))
        assertEquals("ABCD2345", TvRoomCode.normalize("  ABCD 2345  "))
        assertEquals("ABCD2345", TvRoomCode.normalize("ABCD_2345"))
    }

    @Test
    fun roomCodeIsReadFromTheRemoteLinkTheQrCarries() {
        assertEquals(
            "ABCD2345",
            TvRoomCode.normalize("https://velomusic-tv.pages.dev/remote.html?code=ABCD2345")
        )
        assertEquals(
            "ABCD2345",
            TvRoomCode.normalize("https://velomusic-tv.pages.dev/remote.html?code=abcd-2345")
        )
        assertEquals(
            "ABCD2345",
            TvRoomCode.normalize("https://velomusic-tv.pages.dev/remote.html?code=ABCD2345&utm=x#top")
        )
        assertEquals(
            "ABCD2345",
            TvRoomCode.normalize("velomusic-tv.pages.dev/remote.html?code=ABCD%2D2345")
        )
        // A link without a code is not a code.
        assertNull(TvRoomCode.normalize("https://velomusic-tv.pages.dev/remote.html"))
    }

    @Test
    fun roomCodeRejectsWhatIsNotEightAlphanumerics() {
        assertNull(TvRoomCode.normalize(null))
        assertNull(TvRoomCode.normalize(""))
        assertNull(TvRoomCode.normalize("   "))
        assertNull(TvRoomCode.normalize("ABCD234"))       // 7
        assertNull(TvRoomCode.normalize("ABCD23456"))     // 9
        assertNull(TvRoomCode.normalize("ABCD-234!"))     // punctuation that is not a hyphen
        assertNull(TvRoomCode.normalize("ABCD가234"))     // not A-Z / 0-9
    }

    @Test
    fun roomCodeFormatAndChannelNames() {
        assertEquals("ABCD-2345", TvRoomCode.format("ABCD2345"))
        assertEquals("short", TvRoomCode.format("short"))
        assertEquals("velo-tv:ABCD2345", TvRoomCode.channel("ABCD2345"))
        assertEquals("realtime:velo-tv:ABCD2345", TvRoomCode.topic("ABCD2345"))
        assertEquals("https://velomusic-tv.pages.dev/remote.html?code=ABCD2345", TvRoomCode.remoteLink("ABCD2345"))
    }

    // ---- 2. the endpoint and Phoenix envelope ------------------------------------------

    @Test
    fun websocketUrlIsTheSoftHubRealtimeEndpoint() {
        assertEquals(
            "wss://dgqagaiaykmrmmyxqtol.supabase.co/realtime/v1/websocket?apikey=sb_publishable_RJ0U_IQwByuK-3Sqa9j0uQ_l_7AmZEY&vsn=1.0.0",
            TvProtocol.websocketUrl()
        )
    }

    @Test
    fun joinMessageMatchesTheTvProtocol() {
        val o = JSONObject(TvProtocol.joinMessage("ABCD2345", "1"))
        assertEquals("realtime:velo-tv:ABCD2345", o.getString("topic"))
        assertEquals("phx_join", o.getString("event"))
        assertEquals("1", o.getString("ref"))
        val payload = o.getJSONObject("payload")
        assertEquals(setOf("config"), payload.keys().asSequence().toSet())
        val config = payload.getJSONObject("config")
        assertFalse(config.getJSONObject("broadcast").getBoolean("self"))
        assertEquals("", config.getJSONObject("presence").getString("key"))
        // The join payload carries exactly the two blocks the TV's own join carries.
        assertEquals(setOf("broadcast", "presence"), config.keys().asSequence().toSet())
    }

    @Test
    fun heartbeatIsThePhoenixTopicEvery25Seconds() {
        val o = JSONObject(TvProtocol.heartbeatMessage("7"))
        assertEquals("phoenix", o.getString("topic"))
        assertEquals("heartbeat", o.getString("event"))
        assertEquals("7", o.getString("ref"))
        assertEquals(0, o.getJSONObject("payload").length())
        assertTrue(source("data/TvConnect.kt").contains("HEARTBEAT_MS = 25_000L"))
    }

    @Test
    fun commandEnvelopeWrapsTheBroadcastForTheRoom() {
        val cmd = TvCommands.toggle(now = 1_735_790_000_000L)
        val o = JSONObject(TvProtocol.commandEnvelope("ABCD2345", cmd, "2"))
        assertEquals("realtime:velo-tv:ABCD2345", o.getString("topic"))
        assertEquals("broadcast", o.getString("event"))
        assertEquals("2", o.getString("ref"))
        val payload = o.getJSONObject("payload")
        assertEquals("broadcast", payload.getString("type"))
        assertEquals("cmd", payload.getString("event"))
        val inner = payload.getJSONObject("payload")
        assertEquals(1, inner.getInt("v"))
        assertEquals("toggle", inner.getString("type"))
        assertEquals(1_735_790_000_000L, inner.getLong("ts"))
        assertFalse(inner.has("positionMs"))
        assertFalse(inner.has("volume"))
        assertFalse(inner.has("track"))
    }

    // ---- 3. command JSON ---------------------------------------------------------------

    @Test
    fun transportCommandsCarryOnlyTheirOwnFields() {
        for (c in listOf(
            TvCommands.play(1L), TvCommands.pause(1L), TvCommands.toggle(1L),
            TvCommands.next(1L), TvCommands.prev(1L), TvCommands.shuffle(1L),
            TvCommands.repeat("all", 1L), TvCommands.lyricsToggle(1L), TvCommands.ping(1L)
        )) {
            val o = c.toJson()
            assertEquals(1, o.getInt("v"))
            assertTrue(o.getString("type").isNotBlank())
            assertFalse(o.has("positionMs"))
            assertFalse(o.has("volume"))
            assertFalse(o.has("track"))
        }
        assertEquals("prev", TvCommands.prev(1L).toJson().getString("type"))
        assertEquals("play_track", TvCommands.playTrack(TvTrack(id = "x", title = "x"), 1L).toJson().getString("type"))
        assertEquals("enqueue", TvCommands.enqueue(TvTrack(id = "x", title = "x"), 1L).toJson().getString("type"))
    }

    @Test
    fun repeatNamesTheModeTheTvShouldLandOn() {
        // The TV's handler only moves when the command names the mode (off / all / one) -
        // the same payload its own /remote.html sends when its repeat key is pressed.
        assertEquals("all", TvCommands.repeat("all", 1L).toJson().getString("repeat"))
        assertEquals("one", TvCommands.repeat("one", 1L).toJson().getString("repeat"))
        assertEquals("off", TvCommands.repeat("off", 1L).toJson().getString("repeat"))
        // Anything that is not a mode falls back to off rather than sending a bad value.
        assertEquals("off", TvCommands.repeat("weird", 1L).toJson().getString("repeat"))
        assertEquals("repeat", TvCommands.repeat("all", 1L).toJson().getString("type"))
        // The cycle is off -> all -> one -> off (the TV's own cycleRepeat).
        assertEquals("all", TvProtocol.nextRepeat("off"))
        assertEquals("one", TvProtocol.nextRepeat("all"))
        assertEquals("off", TvProtocol.nextRepeat("one"))
        // Shuffle is a plain toggle key, no value field.
        assertFalse(TvCommands.shuffle(1L).toJson().has("repeat"))
    }

    @Test
    fun seekAndVolumeCarryTheirNumbers() {
        val seek = TvCommands.seek(12_345L, 1L).toJson()
        assertEquals("seek", seek.getString("type"))
        assertEquals(12_345L, seek.getLong("positionMs"))
        assertFalse(seek.has("volume"))
        assertEquals(0L, TvCommands.seek(-5L, 1L).toJson().getLong("positionMs"))

        val vol = TvCommands.volume(0.8f, 1L).toJson()
        assertEquals("volume", vol.getString("type"))
        assertEquals(0.8, vol.getDouble("volume"), 1e-6)
        assertEquals(1.0, TvCommands.volume(3f, 1L).toJson().getDouble("volume"), 1e-6)
        assertEquals(0.0, TvCommands.volume(-1f, 1L).toJson().getDouble("volume"), 1e-6)
    }

    @Test
    fun playTrackCarriesTheSongInTheTvShape() {
        val track = Track(
            id = "dQw4w9WgXcQ",
            title = "Probe Song",
            artist = "Probe Artist",
            thumbnail = "https://img.example/cover.jpg",
            durationSec = 200L,
            kind = TrackKind.MUSIC
        )
        val tvTrack = TvTrack.fromTrack(track, durationMs = 199_500L)
        assertEquals("dQw4w9WgXcQ", tvTrack.videoId)
        assertEquals(199_500L, tvTrack.durationMs)

        val o = TvCommands.playTrack(tvTrack, 1L).toJson().getJSONObject("track")
        assertEquals("dQw4w9WgXcQ", o.getString("id"))
        assertEquals("Probe Song", o.getString("title"))
        assertEquals("Probe Artist", o.getString("artist"))
        assertEquals("https://img.example/cover.jpg", o.getString("cover"))
        assertEquals(199_500L, o.getLong("durationMs"))
        assertEquals("dQw4w9WgXcQ", o.getString("videoId"))

        // A catalogue row's id is not a video id: no videoId is claimed.
        val catalogue = TvTrack.fromTrack(track.copy(id = "itunes-123456789"), durationMs = 0L)
        assertNull(catalogue.videoId)
        assertEquals(200_000L, catalogue.durationMs)

        // Without a cover or videoId those keys stay out of the JSON.
        val bare = TvTrack(id = "abc", title = "t").toJson()
        assertFalse(bare.has("cover"))
        assertFalse(bare.has("videoId"))
    }

    @Test
    fun commandRoundTripsThroughFromJson() {
        val cmd = TvCommands.playTrack(TvTrack(id = "id1", title = "Song", artist = "A", durationMs = 1000L), 42L)
        val back = TvCommand.fromJson(JSONObject(cmd.toJson().toString()))
        assertNotNull(back)
        assertEquals("play_track", back!!.type)
        assertEquals(42L, back.ts)
        assertEquals("Song", back.track?.title)
        assertNull(TvCommand.fromJson(JSONObject("{}")))
    }

    // ---- 4. state parsing --------------------------------------------------------------

    private val fullState = """
        {"v":1,"playing":true,"positionMs":12345,"durationMs":200000,"volume":0.8,
         "shuffle":false,"repeat":"all",
         "track":{"id":"tid","title":"Song","artist":"Singer","cover":"https://c/1.jpg",
                  "durationMs":200000,"videoId":"vid12345678"},
         "queueCount":5,"deviceName":"VeloMusic TV (LG webOS)","ts":1735790000000}
    """.trimIndent()

    @Test
    fun tvStateParsesAFullBroadcast() {
        val s = TvState.fromJson(JSONObject(fullState))
        assertNotNull(s)
        s!!
        assertTrue(s.playing)
        assertEquals(12_345L, s.positionMs)
        assertEquals(200_000L, s.durationMs)
        assertEquals(0.8f, s.volume, 1e-4f)
        assertFalse(s.shuffle)
        assertEquals("all", s.repeat)
        assertEquals("전체 반복", s.repeatLabel)
        assertEquals(5, s.queueCount)
        assertEquals("VeloMusic TV (LG webOS)", s.deviceName)
        assertEquals(1_735_790_000_000L, s.ts)
        assertEquals("Song", s.track?.title)
        assertEquals("Singer", s.track?.artist)
        assertEquals("https://c/1.jpg", s.track?.cover)
        assertEquals("vid12345678", s.track?.videoId)
        assertTrue(s.hasTrack)
    }

    @Test
    fun tvStateToleratesMissingAndPartialFields() {
        val empty = TvState.fromJson(JSONObject("{}"))
        assertNotNull(empty)
        empty!!
        assertFalse(empty.playing)
        assertEquals(0L, empty.positionMs)
        assertEquals(0L, empty.durationMs)
        assertEquals(0.8f, empty.volume, 1e-4f)
        assertFalse(empty.shuffle)
        assertEquals("off", empty.repeat)
        assertEquals("반복 꺼짐", empty.repeatLabel)
        assertNull(empty.track)
        assertFalse(empty.hasTrack)
        assertEquals(0, empty.queueCount)
        assertEquals("VeloMusic TV", empty.deviceName)
        assertEquals(0L, empty.ts)

        // Only a couple of fields present: the rest still default.
        val partial = TvState.fromJson(
            JSONObject("""{"playing":true,"track":{"title":"Only A Title"},"repeat":"weird","volume":7}""")
        )!!
        assertTrue(partial.playing)
        assertEquals("Only A Title", partial.track?.title)
        assertEquals("", partial.track?.artist)
        assertNull(partial.track?.cover)
        assertEquals("off", partial.repeat)      // an unknown repeat falls back to off
        assertEquals(1.0f, partial.volume, 1e-4f) // clamped
        assertEquals("VeloMusic TV", partial.deviceName)

        // A track object that names nothing is no track.
        assertNull(TvState.fromJson(JSONObject("""{"playing":false,"track":{}}"""))?.track)
        assertNull(TvState.fromJson(JSONObject("""{"playing":false,"track":null}"""))?.track)
    }

    @Test
    fun tvStateRoundTripsThroughTheStateEnvelope() {
        val state = TvState.fromJson(JSONObject(fullState))!!
        val envelope = TvProtocol.stateEnvelope("ABCD2345", state)
        val parsed = TvInbound.parse(envelope)
        assertTrue(parsed is TvInbound.State)
        val got = (parsed as TvInbound.State).state
        assertEquals(state.playing, got.playing)
        assertEquals(state.positionMs, got.positionMs)
        assertEquals(state.durationMs, got.durationMs)
        assertEquals(state.volume, got.volume, 1e-4f)
        assertEquals(state.repeat, got.repeat)
        assertEquals(state.queueCount, got.queueCount)
        assertEquals(state.deviceName, got.deviceName)
        assertEquals(state.track?.videoId, got.track?.videoId)
    }

    // ---- 5. inbound frames -------------------------------------------------------------

    @Test
    fun inboundParsesTheJoinReply() {
        val ok = JSONObject(
            """{"ref":"1","event":"phx_reply","payload":{"status":"ok","response":{"postgres_changes":[]}},"topic":"realtime:velo-tv:ABCD2345"}"""
        ).toString()
        assertEquals(TvInbound.Joined(true), TvInbound.parse(ok, joinRef = "1"))

        val err = JSONObject(
            """{"ref":"1","event":"phx_reply","payload":{"status":"error","response":{"reason":"unable to join"}},"topic":"realtime:velo-tv:ABCD2345"}"""
        ).toString()
        val parsed = TvInbound.parse(err, joinRef = "1")
        assertTrue(parsed is TvInbound.Joined)
        assertFalse((parsed as TvInbound.Joined).ok)
        assertEquals("unable to join", parsed.error)

        // A heartbeat reply is not a join reply.
        val hb = JSONObject(
            """{"ref":"3","event":"phx_reply","payload":{"status":"ok","response":{}},"topic":"phoenix"}"""
        ).toString()
        assertEquals(TvInbound.Other("heartbeat"), TvInbound.parse(hb, joinRef = "1"))

        // A reply to some other ref is not our join either.
        assertEquals(TvInbound.Other("phx_reply"), TvInbound.parse(ok, joinRef = "9"))
    }

    @Test
    fun inboundParsesAStateBroadcast() {
        val text = """
            {"ref":null,"event":"broadcast","payload":{"type":"broadcast","event":"state",
             "payload":{"v":1,"playing":true,"positionMs":1000,"durationMs":9000,"volume":0.5,
                        "shuffle":true,"repeat":"one","queueCount":2,"deviceName":"VeloMusic TV",
                        "track":{"id":"a","title":"T","artist":"A","durationMs":9000}}},
             "topic":"realtime:velo-tv:ABCD2345"}
        """.trimIndent()
        val parsed = TvInbound.parse(text)
        assertTrue(parsed is TvInbound.State)
        val s = (parsed as TvInbound.State).state
        assertTrue(s.playing)
        assertEquals(1000L, s.positionMs)
        assertTrue(s.shuffle)
        assertEquals("one", s.repeat)
        assertEquals("한 곡 반복", s.repeatLabel)
        assertEquals("T", s.track?.title)

        // A broadcast of the phone's own `cmd` is not a state.
        assertEquals(TvInbound.Other("cmd"), TvInbound.parse("""{"event":"broadcast","payload":{"type":"broadcast","event":"cmd","payload":{"v":1,"type":"toggle"}}}"""))
        // A state broadcast with no readable payload is malformed, not a state.
        assertEquals(TvInbound.Malformed, TvInbound.parse("""{"event":"broadcast","payload":{"type":"broadcast","event":"state"}}"""))
    }

    @Test
    fun inboundReportsChannelClosureAndMalformedText() {
        assertEquals(TvInbound.ChannelLost("TV와의 연결이 끊어졌습니다"), TvInbound.parse("""{"event":"phx_close"}"""))
        assertTrue(TvInbound.parse("""{"event":"phx_error"}""") is TvInbound.ChannelLost)
        assertEquals(TvInbound.Other("system"), TvInbound.parse("""{"event":"system","payload":{"status":"ok"}}"""))
        assertTrue(TvInbound.parse("""{"event":"system","payload":{"status":"error"}}""") is TvInbound.ChannelLost)
        assertEquals(TvInbound.Malformed, TvInbound.parse("not json"))
        assertEquals(TvInbound.Malformed, TvInbound.parse(""))
    }

    // ---- 6. connect / reconnect / disconnect transitions ----------------------------

    @Test
    fun linkStartsDisconnected() {
        val s = TvLinkState()
        assertEquals(TvStatus.DISCONNECTED, s.status)
        assertEquals("연결 안 됨", s.badge)
        assertFalse(s.connected)
    }

    @Test
    fun connectThenJoinThenStateArrives() {
        var s = TvLinkState()
        s = TvLinkMachine.connect(s, "abcd-2345", now = 100L)
        assertEquals(TvStatus.CONNECTING, s.status)
        assertEquals("ABCD2345", s.room)             // normalized
        assertEquals("연결 중...", s.badge)
        assertTrue(s.state == null)

        s = TvLinkMachine.joined(s, now = 200L)
        assertEquals(TvStatus.CONNECTED, s.status)
        assertEquals(200L, s.connectedAt)
        assertEquals("연결됨 · VeloMusic TV", s.badge)

        val st = TvState.fromJson(JSONObject(fullState))!!
        s = TvLinkMachine.stateArrived(s, st, now = 300L)
        assertEquals(st, s.state)
        assertEquals(300L, s.lastStateAt)
        assertTrue(s.connected)
        assertEquals("연결됨 · VeloMusic TV (LG webOS)", s.badge)
    }

    @Test
    fun joinedAndStateAreIgnoredOutsideTheirStage() {
        // A join reply without a connect does nothing.
        val idle = TvLinkMachine.joined(TvLinkState(), now = 5L)
        assertEquals(TvStatus.DISCONNECTED, idle.status)
        assertEquals(0L, idle.connectedAt)

        // A state that arrives before the join is accepted is not a connection.
        val connecting = TvLinkMachine.connect(TvLinkState(), "ABCD2345", now = 1L)
        val early = TvLinkMachine.stateArrived(connecting, TvState(playing = true), now = 2L)
        assertEquals(TvStatus.CONNECTING, early.status)
        assertNull(early.state)

        // Once connected, a second `joined` does not restart the session clock.
        val connected = TvLinkMachine.joined(connecting, now = 10L)
        val again = TvLinkMachine.joined(connected, now = 99L)
        assertEquals(10L, again.connectedAt)
        assertEquals(TvStatus.CONNECTED, again.status)
    }

    @Test
    fun aClosedConnectionGoesBackToConnectingForTheRetry() {
        val connected = TvLinkMachine.joined(TvLinkMachine.connect(TvLinkState(), "ABCD2345", now = 1L), now = 2L)
            .let { TvLinkMachine.stateArrived(it, TvState(playing = true, deviceName = "VeloMusic TV"), now = 3L) }
        assertEquals(TvStatus.CONNECTED, connected.status)

        val lost = TvLinkMachine.connectionLost(connected, "TV와의 연결이 끊어졌습니다", now = 4L)
        assertEquals(TvStatus.CONNECTING, lost.status)
        assertTrue(lost.retrying)
        assertEquals("TV와의 연결이 끊어졌습니다", lost.error)
        assertEquals("연결 중...", lost.badge)
        assertEquals("ABCD2345", lost.room)

        // A retry that connects again clears the retrying flag and the error.
        val back = TvLinkMachine.joined(lost, now = 5L)
        assertEquals(TvStatus.CONNECTED, back.status)
        assertFalse(back.retrying)
        assertNull(back.error)

        // A disconnected link ignores a late failure.
        val idle = TvLinkState(room = "ABCD2345")
        assertEquals(idle, TvLinkMachine.connectionLost(idle, "x", now = 6L))
    }

    @Test
    fun gaveUpKeepsTheRoomForOneTapReconnect() {
        val lost = TvLinkMachine.connectionLost(
            TvLinkMachine.joined(TvLinkMachine.connect(TvLinkState(), "ABCD2345", now = 1L), now = 2L),
            "TV가 응답하지 않습니다",
            now = 3L
        )
        val gaveUp = TvLinkMachine.gaveUp(lost, "TV가 응답하지 않습니다. 다시 연결하세요.")
        assertEquals(TvStatus.DISCONNECTED, gaveUp.status)
        assertEquals("ABCD2345", gaveUp.room)
        assertEquals("TV가 응답하지 않습니다. 다시 연결하세요.", gaveUp.error)
        assertNull(gaveUp.state)
        assertEquals("연결 안 됨", gaveUp.badge)

        // The room is remembered, so a second connect makes it CONNECTING again, not retrying.
        val again = TvLinkMachine.connect(gaveUp, gaveUp.room, now = 10L)
        assertEquals(TvStatus.CONNECTING, again.status)
        assertFalse(again.retrying)
        assertNull(again.error)

        // gaveUp on an already disconnected link is a no-op.
        assertEquals(gaveUp, TvLinkMachine.gaveUp(gaveUp, "other"))
    }

    @Test
    fun disconnectClearsTheStateButKeepsTheRoomForTheField() {
        val connected = TvLinkMachine.joined(TvLinkMachine.connect(TvLinkState(), "ABCD-2345", now = 1L), now = 2L)
            .let { TvLinkMachine.stateArrived(it, TvState(playing = true), now = 3L) }
        val off = TvLinkMachine.disconnect(connected)
        assertEquals(TvStatus.DISCONNECTED, off.status)
        assertEquals("ABCD2345", off.room)
        assertNull(off.state)
        assertEquals(0L, off.lastStateAt)
        assertNull(off.error)
        assertEquals("연결 안 됨", off.badge)
    }

    @Test
    fun aConnectToTheSameConnectedRoomDoesNotRestartIt() {
        val connected = TvLinkMachine.joined(TvLinkMachine.connect(TvLinkState(), "ABCD2345", now = 1L), now = 2L)
            .let { TvLinkMachine.stateArrived(it, TvState(playing = true), now = 3L) }
        assertEquals(connected, TvLinkMachine.connect(connected, "ABCD-2345", now = 9L))
        // A different room starts a fresh session.
        val other = TvLinkMachine.connect(connected, "WXYZ6789", now = 9L)
        assertEquals(TvStatus.CONNECTING, other.status)
        assertEquals("WXYZ6789", other.room)
        assertNull(other.state)
    }

    // ---- 7. the panel is wired to this protocol ---------------------------------------

    @Test
    fun theVeloConnectSheetOffersTheTvEntryAndThePanel() {
        val me = source("ui/MeScreen.kt")
        assertTrue("나 탭 Velo Connect 시트에 TV와 연결 항목", me.contains("TvConnectEntry(link = tvLink, onOpen = { showTv = true })"))
        assertTrue("TV 패널을 같은 시트에서 연다", me.contains("TvConnectPanel(onBack = { showTv = false })"))
        assertTrue(me.contains("TV와 연결"))
    }

    @Test
    fun theRemotePanelCarriesEveryKeyTheBriefAsksFor() {
        val ui = source("ui/TvConnectUi.kt")
        for (needle in listOf(
            "TV와 연결", "연결 중...", "연결 끊기",
            "현재 곡 TV로 보내기", "대기열에 추가",
            "TvCommands.toggle()", "TvCommands.prev()", "TvCommands.next()",
            "TvCommands.shuffle()", "TvCommands.repeat(", "TvCommands.seek(", "TvCommands.playTrack(",
            "TvCommands.enqueue(", "TvConnect.sendVolume(", "TvConnect.disconnect()"
        )) {
            assertTrue("TvConnectUi.kt is missing: $needle", ui.contains(needle))
        }
        // The three status badges live on the link state (TvProtocol.kt).
        assertEquals("연결 안 됨", TvLinkState().badge)
        assertEquals("연결 중...", TvLinkState(status = TvStatus.CONNECTING).badge)
        assertEquals("연결됨 · VeloMusic TV", TvLinkState(status = TvStatus.CONNECTED).badge)
        // Sending the phone's song pauses the phone so both devices do not play it at once.
        assertTrue(ui.contains("PlaybackManager.playPause(context)"))
        // The panel draws no emoji: its icons come from VeloIcons.
        assertTrue(ui.contains("VeloIcons.Tv"))
        assertFalse(ui.contains("\uD83C\uDFB5") || ui.contains("\uD83D\uDCFA") || ui.contains("\u25B6"))
    }

    @Test
    fun theSocketUsesTheSharedProtocolAndKey() {
        val runtime = source("data/TvConnect.kt")
        assertTrue(runtime.contains("TvProtocol.websocketUrl()"))
        assertTrue(runtime.contains("TvProtocol.joinMessage("))
        assertTrue(runtime.contains("TvProtocol.heartbeatMessage("))
        assertTrue(runtime.contains("TvProtocol.commandEnvelope("))
        assertTrue(runtime.contains("HEARTBEAT_MS = 25_000L"))
        assertTrue(runtime.contains("TvCommands.ping("))
        assertTrue(runtime.contains("rememberedRoom("))

        val proto = source("data/TvProtocol.kt")
        assertTrue(proto.contains("realtime:velo-tv:"))
        assertTrue(proto.contains("velo-tv:"))
        assertTrue(proto.contains("LkAuth.ANON_KEY"))
        assertTrue(proto.contains("LkAuth.PROJECT_URL"))
        assertTrue(proto.contains("phx_join"))
        assertTrue(proto.contains("heartbeat"))
        assertTrue(proto.contains("velo-tv:\" + code") || proto.contains("\"realtime:velo-tv:\" + code") || proto.contains("realtime:velo-tv:"))
    }

    @Test
    fun thePreservedMotionFilesAreStillIntact() {
        val mochy = source("ui/MochySheet.kt")
        assertTrue(mochy.contains("ARRIVAL_THRESHOLD = 0.0005f"))
        assertTrue(source("ui/WaterFlow.kt").contains("fun topScrimAlpha("))
        assertTrue(File(app, "src/main/java/com/velomusic/app/ui/PlayerMotion.kt").isFile)
    }

    // ---- 8. Korean artist localization by artistId (iTunes) ----------------------------

    private val usSearchJson = """
        {"resultCount":2,"results":[
          {"wrapperType":"track","trackId":1599900375,"artistId":1599900374,"artistName":"ISEGYE IDOL","trackName":"Re : Wind","country":"USA","trackTimeMillis":210000},
          {"wrapperType":"track","trackId":1697998983,"artistId":1599900374,"artistName":"ISEGYE IDOL","trackName":"Another World","country":"USA","trackTimeMillis":195000}
        ]}
    """.trimIndent()

    private val krLookupJson = """
        {"resultCount":3,"results":[
          {"wrapperType":"artist","artistId":1599900374,"artistName":"ISEGYE IDOL"},
          {"wrapperType":"track","trackId":1807248807,"artistId":1599900374,"artistName":"이세계아이돌","trackName":"Misty Rainbow","country":"KOR"},
          {"wrapperType":"track","trackId":6778717966,"artistId":1734551937,"artistName":"ILLIT","trackName":"Cherish","country":"KOR"}
        ]}
    """.trimIndent()

    @Test
    fun aUsSearchRowKeepsItsArtistIdForTheKoreanLookup() {
        val rows = ITunes.parse(usSearchJson)
        assertEquals(2, rows.size)
        assertEquals("ISEGYE IDOL", rows.first().artist)
        assertEquals(1599900374L, ITunes.artistIdOf(rows[0]))
        assertEquals(1599900374L, ITunes.artistIdOf(rows[1]))
        assertEquals(0L, ITunes.artistIdOf(Track(id = "itunes:1", title = "unknown", artist = "x")))
    }

    @Test
    fun theKrArtistLookupAnswerGivesTheHangulArtistName() {
        val names = ITunes.koreanArtistNames(krLookupJson)
        assertEquals("이세계아이돌", names[1599900374L])
        // A non-Hangul name (ILLIT stays Latin in the KR storefront) is not a Korean name.
        assertNull(names[1734551937L])
        // A bare artist row that only carries the US spelling is not read either.
        assertEquals(
            emptyMap<Long, String>(),
            ITunes.koreanArtistNames("""{"results":[{"wrapperType":"artist","artistId":5,"artistName":"ISEGYE IDOL"}]}""")
        )
        assertEquals(emptyMap<Long, String>(), ITunes.koreanArtistNames("not json"))
    }

    @Test
    fun applyingTheKoreanNamesRewritesTheArtistButKeepsTheSongAndArtistId() {
        val rows = ITunes.parse(usSearchJson) + Track(id = "itunes:42", title = "Other", artist = "OTHER ACT")
        val names = ITunes.koreanArtistNames(krLookupJson)
        val fixed = ITunes.applyKoreanArtistNames(rows, names)

        assertEquals("이세계아이돌", fixed[0].artist)
        assertEquals("이세계아이돌", fixed[1].artist)
        // The row's id, title and length are untouched: same song, same artistId.
        assertEquals("itunes:1599900375", fixed[0].id)
        assertEquals("Re : Wind", fixed[0].title)
        assertEquals(210L, fixed[0].durationSec)
        assertEquals(1599900374L, ITunes.artistIdOf(fixed[0]))
        assertEquals(1599900374L, ITunes.artistIdOf(fixed[1]))
        // An artist that is not in the answer is left alone.
        assertEquals("OTHER ACT", fixed[2].artist)
        // Already Korean rows are not touched again.
        val already = Track(id = "itunes:1599900375", title = "Re : Wind", artist = "이세계아이돌")
        assertEquals(listOf(already), ITunes.applyKoreanArtistNames(listOf(already), names))
    }

    @Test
    fun theLearnedPairMakesTheEnglishAndKoreanSpellingsOneArtist() {
        val rows = ITunes.parse(usSearchJson)
        val fixed = ITunes.applyKoreanArtistNames(rows, ITunes.koreanArtistNames(krLookupJson))
        assertEquals("이세계아이돌", fixed[0].artist)
        // The pair is taught to both alias systems.
        assertEquals("이세계아이돌", ITunes.koreanArtist("ISEGYE IDOL"))
        assertEquals("ISEGYE IDOL", ITunes.latinArtist("이세계아이돌"))
        assertTrue(ArtistNames.same("이세계아이돌", "ISEGYE IDOL"))
        assertTrue(ArtistNames.matches("이세계아이돌", "ISEGYE IDOL"))
    }

    @Test
    fun theArtistLookupUrlAndCacheTtlMatchTheContract() {
        val url = ITunes.koreanArtistLookupUrl(listOf(1599900374L))
        assertEquals(
            "https://itunes.apple.com/lookup?id=1599900374&country=KR&lang=ko_kr&entity=song&limit=1",
            url
        )
        // A hit is kept for hours; a miss is retried after minutes (positive & negative TTL).
        assertTrue(ITunes.artistNameFresh("이세계아이돌", 5 * 60 * 60 * 1000L))
        assertFalse(ITunes.artistNameFresh("이세계아이돌", 7 * 60 * 60 * 1000L))
        assertTrue(ITunes.artistNameFresh(null, 10 * 60 * 1000L))
        assertFalse(ITunes.artistNameFresh(null, 20 * 60 * 1000L))
    }

    @Test
    fun theSearchLocalizesArtistNamesByArtistIdInTheSource() {
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("koreanArtistLookupUrl"))
        assertTrue(itunes.contains("&country=KR&lang=ko_kr&entity=song&limit=1"))
        assertTrue(itunes.contains("localizeArtists(mapped)"))
        assertTrue(itunes.contains("rememberArtistId(o.optLong(\"trackId\"), o.optLong(\"artistId\"))"))
        // Applied to the artist chips too (US fallback when KR has no catalogue rows).
        assertTrue(itunes.contains("songs = runCatching { localizeArtists(songs) }.getOrDefault(songs)"))
        assertTrue(itunes.contains("hits(q, songs, limit, aliases)"))
    }

    // ---- 9. the queue key saves the queue to a playlist (PlayerScreen) ------------------

    @Test
    fun theQueueForPlaylistIsTheCurrentSongPlusEveryUpcomingOnePerSong() {
        val now = Track(id = "AAAAAAAAAAA", title = "Now", artist = "A")
        val next = Track(id = "BBBBBBBBBBB", title = "Next", artist = "B")
        val later = Track(id = "CCCCCCCCCCC", title = "Later", artist = "C")
        val queue = listOf(now, next, later, next)   // the same song listed twice is one row
        val tracks = QueuePlan.tracksForPlaylist(now, queue, index = 0)
        assertEquals(listOf("AAAAAAAAAAA", "BBBBBBBBBBB", "CCCCCCCCCCC"), tracks.map { it.id })
        // Nothing after the current song: the list is the song playing now.
        assertEquals(listOf("AAAAAAAAAAA"), QueuePlan.tracksForPlaylist(now, listOf(now), index = 0).map { it.id })
    }

    @Test
    fun theQueueHeaderKeySavesToAPlaylistInsteadOfTheOldInfiniteKey() {
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("QueueTool(VeloIcons.PlaylistAdd, \"대기열을 재생목록에 추가\", false) { pickerOpen = true }"))
        // The old 무한재생 key is gone; the endless refill itself was never turned off.
        assertFalse(player.contains("QueueTool(VeloIcons.Wave, \"무한재생\""))
        assertFalse(player.contains("대기열이 끝나면 추천 곡으로 계속 이어집니다"))
        // The picker and the create sheet are reused, and the notice names the playlist.
        assertTrue(player.contains("PlaylistPickerSheet("))
        assertTrue(player.contains("CreatePlaylistSheet("))
        assertTrue(player.contains("store.addTracksToPlaylist(playlist.id, queueTracks)"))
        assertTrue(player.contains("savedNotice = \"\${playlist.name}에 \${queueTracks.size}곡을 추가했어요\""))
        assertTrue(player.contains("store.createPlaylist(name, tracks.first())"))
        assertTrue(source("ui/VeloIcons.kt").contains("val PlaylistAdd"))
    }

    // ---- 10. the artist page's dock tint leaves with the page --------------------------

    @Test
    fun theArtistTintLeavesTheDockTheMomentTheArtistPageIsNoLongerOnTop() {
        PageBottomScrim.resetForTest()
        val owner = Any()
        val rosy = Color(0xFFF7D6DC)
        PageBottomScrim.show(owner, rosy)
        assertEquals(rosy, PageBottomScrim.visibleTo(true))
        // The exiting artist screen may still call show(); the shell ignores it once the
        // artist page is no longer the page on top.
        assertNull(PageBottomScrim.visibleTo(false))
        PageBottomScrim.hide(owner)
        assertNull(PageBottomScrim.visibleTo(true))

        val app = source("ui/App.kt")
        assertTrue(app.contains("tint = PageBottomScrim.visibleTo(detail is Route.Artist)"))
        assertTrue(app.contains("animateColorAsState("))
        assertTrue(app.contains("private fun BottomNavScrim(rise: Float, tint: Color?, modifier: Modifier = Modifier)"))
    }
}
