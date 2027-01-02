package com.velomusic.app

import com.velomusic.app.data.Track
import com.velomusic.app.data.TvLinkMachine
import com.velomusic.app.data.TvLinkState
import com.velomusic.app.data.TvNowBar
import com.velomusic.app.data.TvOutputMode
import com.velomusic.app.data.TvProtocol
import com.velomusic.app.data.TvQrScan
import com.velomusic.app.data.TvRoomCode
import com.velomusic.app.data.TvRoute
import com.velomusic.app.data.TvState
import com.velomusic.app.data.TvStatus
import com.velomusic.app.data.TvTrack
import com.velomusic.app.player.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.37 - VeloMusic TV Spotify Connect:
 *
 *  - the collapsed mini bar mirrors the TV's live state while the TV is the output (and the
 *    phone's own track when disconnected or on `이 폰에서 듣기`);
 *  - the expanded player's header reads `TV와 연결됨` (tappable -> TvControlSheet) while
 *    connected and `VeloMusic` while not;
 *  - the in-app QR scanner reads the TV's pairing link and falls back cleanly when the
 *    camera is denied;
 *  - the Spotify Connect routing rule: connected + TV output pauses the phone and routes a
 *    tapped song to the TV; `이 폰에서 듣기` keeps the link alive and plays locally;
 *    `연결 끊기` clears both;
 *  - `더보기 -> 다른 기기로 전송` opens the same TV sheet.
 */
class V21537TvBarTest {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun tvTrack(
        title: String = "Magnetic",
        artist: String = "ILLIT",
        cover: String = "https://is1-ssl.mzstatic.com/cover.jpg",
        durationMs: Long = 160_000L,
        id: String = "abc12345678"
    ) = TvTrack(id = id, title = title, artist = artist, cover = cover, durationMs = durationMs)

    private val tvStatePlaying = TvState(
        playing = true,
        positionMs = 15_000L,
        durationMs = 160_000L,
        volume = 0.13f,
        shuffle = true,
        repeat = TvProtocol.REPEAT_ALL,
        track = tvTrack(),
        queueCount = 13,
        deviceName = "VeloMusic TV (LG webOS)",
        ts = 1_000L
    )

    private fun connected(
        state: TvState? = tvStatePlaying,
        output: TvOutputMode = TvOutputMode.TV,
        lastStateAt: Long = 10_000L
    ) = TvLinkState(
        status = TvStatus.CONNECTED,
        room = "ABCD2345",
        state = state,
        lastStateAt = lastStateAt,
        connectedAt = 1_000L,
        output = output
    )

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21537() {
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

    // ---- 1. mini-player bar: TV state vs local phone track -----------------------------

    @Test
    fun miniBarMirrorsTheTvTrackAndStateWhenConnected() {
        val bar = TvNowBar.resolve(connected(), now = 12_000L)
        assertNotNull(bar)
        assertEquals("Magnetic", bar!!.title)
        assertEquals("ILLIT", bar.artist)
        assertEquals("https://is1-ssl.mzstatic.com/cover.jpg", bar.cover)
        assertTrue(bar.playing)
        assertFalse(bar.idle)
        assertEquals(160_000L, bar.durationMs)
        // The anchor was reported at 10_000 with 15_000 played; two seconds later it is 17_000.
        assertEquals(17_000L, bar.positionMs)
    }

    @Test
    fun miniBarIsTheLocalPhoneBarWhenDisconnectedOrListeningOnThePhone() {
        // Disconnected -> null: the bar keeps drawing the phone's own track (zero change).
        assertNull(TvNowBar.resolve(TvLinkState(status = TvStatus.DISCONNECTED, room = "ABCD2345"), now = 12_000L))
        // Connected but `이 폰에서 듣기` (LOCAL) -> null: the phone's track, the link stays up.
        assertNull(TvNowBar.resolve(connected(output = TvOutputMode.LOCAL), now = 12_000L))
        // Connecting is not connected yet: still the local bar.
        assertNull(TvNowBar.resolve(TvLinkState(status = TvStatus.CONNECTING, room = "ABCD2345"), now = 12_000L))
    }

    @Test
    fun miniBarShowsTheIdleLineWhenTheTvHasNoTrackLoaded() {
        val idle = TvNowBar.resolve(connected(state = TvState()), now = 12_000L)
        assertNotNull(idle)
        assertTrue(idle!!.idle)
        assertEquals("TV와 연결됨 · 재생 대기", idle.title)
        assertEquals(0f, idle.fraction, 0.0001f)
        assertEquals(TvNowBar.IDLE_TITLE, "TV와 연결됨 · 재생 대기")
    }

    @Test
    fun tvPlayheadCarriesOnWhilePlayingAndStopsWhenPaused() {
        val st = tvStatePlaying
        assertEquals(15_000L, TvNowBar.positionMs(st, lastStateAt = 10_000L, now = 10_000L))
        assertEquals(18_500L, TvNowBar.positionMs(st, lastStateAt = 10_000L, now = 13_500L))
        // Clamped to the length.
        assertEquals(160_000L, TvNowBar.positionMs(st, lastStateAt = 10_000L, now = 999_000L))
        // Paused: the playhead stays at the reported position.
        assertEquals(15_000L, TvNowBar.positionMs(st.copy(playing = false), lastStateAt = 10_000L, now = 90_000L))
        assertEquals(0L, TvNowBar.positionMs(null, lastStateAt = 10_000L, now = 90_000L))
        assertEquals(0.5f, TvNowBar.fraction(80_000L, 160_000L), 0.0001f)
        assertEquals(0f, TvNowBar.fraction(80_000L, 0L), 0.0001f)
        assertTrue(TvNowBar.fraction(999_000L, 160_000L) <= 1f)
    }

    @Test
    fun expandedPlayerMirrorsTheTvStateAndIsNullLocally() {
        val local = PlayerState(
            current = Track(id = "local1", title = "Phone Song", artist = "Phone Artist"),
            playing = true,
            durationMs = 200_000L,
            shuffle = false,
            repeatMode = androidx.media3.common.Player.REPEAT_MODE_OFF
        )
        val mirror = TvNowBar.mirrorPlayerState(local, connected(), now = 12_000L)
        assertNotNull(mirror)
        assertEquals("Magnetic", mirror!!.current?.title)
        assertEquals("ILLIT", mirror.current?.artist)
        assertEquals("https://is1-ssl.mzstatic.com/cover.jpg", mirror.current?.thumbnail)
        assertTrue(mirror.playing)
        assertEquals(160_000L, mirror.durationMs)
        assertEquals(17_000L, mirror.positionMs)
        assertTrue(mirror.shuffle)
        assertEquals(androidx.media3.common.Player.REPEAT_MODE_ALL, mirror.repeatMode)
        // Disconnected -> null: the player reads PlaybackManager's own local state.
        assertNull(TvNowBar.mirrorPlayerState(local, TvLinkState(status = TvStatus.DISCONNECTED), now = 12_000L))
        // `이 폰에서 듣기` -> null: local state again.
        assertNull(TvNowBar.mirrorPlayerState(local, connected(output = TvOutputMode.LOCAL), now = 12_000L))
    }

    // ---- 2. header label ---------------------------------------------------------------

    @Test
    fun headerLabelResolvesTvConnectedVsVeloMusic() {
        assertEquals("TV와 연결됨", TvRoute.headerLabel(connected()))
        assertEquals("TV와 연결됨", TvRoute.headerLabel(connected(output = TvOutputMode.LOCAL)))
        // Still connecting is not connected: the header stays `VeloMusic` until the link is up.
        assertEquals("VeloMusic", TvRoute.headerLabel(TvLinkState(status = TvStatus.CONNECTING)))
        assertEquals("VeloMusic", TvRoute.headerLabel(TvLinkState(status = TvStatus.DISCONNECTED)))
        assertEquals("TV와 연결됨", TvRoute.headerLabel(true))
        assertEquals("VeloMusic", TvRoute.headerLabel(false))
    }

    @Test
    fun headerIsTappableAndOpensTheTvControlSheet() {
        val player = source("ui/PlayerScreen.kt")
        // The centred label is the shared PlayerHeaderTitle (4B and vinyl both use it).
        assertTrue(player.contains("private fun RowScope.PlayerHeaderTitle("))
        assertTrue(player.contains("PlayerHeaderTitle(\n                ink = ink,\n                tvConnected = tvConnected,"))
        assertTrue(player.contains(".clickable(onClick = onOpenTv)"))
        assertTrue(player.contains("Icon(VeloIcons.Tv, null, tint = ink"))
        // The sheet opens from the player's own callback.
        assertTrue(player.contains("onOpenTv = { TvSheet.show() }"))
        assertTrue(player.contains("onOpenTv = callbacks.onOpenTv"))
        // No emoji in the header label: the text comes from TvRoute constants.
        assertTrue(player.contains("TvRoute.headerLabel(true)"))
        assertTrue(player.contains("TvRoute.headerLabel(false)"))
    }

    // ---- 3. QR pairing -----------------------------------------------------------------

    @Test
    fun qrCodeUrlAndRawCodeAreReadIntoTheRoom() {
        assertEquals(
            "ABCD2345",
            TvQrScan.codeFromScan("https://velomusic-tv.pages.dev/remote.html?code=ABCD2345")
        )
        assertEquals(
            "ABCD2345",
            TvQrScan.codeFromScan("https://velomusic-tv.pages.dev/remote.html?code=abcd-2345")
        )
        assertEquals("ABCD2345", TvQrScan.codeFromScan("ABCD-2345"))
        assertEquals("ABCD2345", TvQrScan.codeFromScan("abcd2345"))
        assertEquals("ABCD2345", TvRoomCode.normalize("ABCD2345"))
        // The normalized room is what TvConnect.connect pairs with.
        assertNull(TvQrScan.rejectionMessage("https://velomusic-tv.pages.dev/remote.html?code=ABCD2345"))
        // Anything else is not a VeloMusic TV pairing QR and says so.
        assertNull(TvQrScan.codeFromScan("https://example.com/hello"))
        assertNull(TvQrScan.codeFromScan("WIFI:S:home;T:WPA;P:secret;;"))
        assertNull(TvQrScan.codeFromScan(""))
        assertNull(TvQrScan.codeFromScan(null))
        assertEquals(TvQrScan.NOT_TV_CODE, TvQrScan.rejectionMessage("https://example.com/hello"))
    }

    @Test
    fun qrPermissionDeniedFallsBackToManualCodeEntry() {
        val denied = TvQrScan.permissionUi(granted = false, asked = false)
        assertNotNull(denied)
        assertTrue(denied!!.fallback.contains("8자리 코드"))
        assertEquals(TvQrScan.PERMISSION_ACTION, denied.primaryAction)
        assertEquals(TvQrScan.MANUAL_ENTRY, denied.manualAction)
        // After one denial the primary action asks again.
        assertEquals(TvQrScan.PERMISSION_RETRY, TvQrScan.permissionUi(granted = false, asked = true)!!.primaryAction)
        // Granted: no permission screen at all.
        assertNull(TvQrScan.permissionUi(granted = true, asked = true))
    }

    @Test
    fun qrScannerIsWiredInTheTvPanelWithCameraXAndZxingOnly() {
        val ui = source("ui/TvConnectUi.kt")
        assertTrue(ui.contains("\"QR 스캔\""))
        assertTrue(ui.contains("TvQrScannerDialog("))
        assertTrue(ui.contains("TvQrScan.codeFromScan(raw)"))
        assertTrue(ui.contains("TvQrScan.permissionUi("))
        assertTrue(ui.contains("Manifest.permission.CAMERA"))
        assertTrue(ui.contains("ProcessCameraProvider"))
        assertTrue(ui.contains("QRCodeReader()"))
        assertTrue(ui.contains("PlanarYUVLuminanceSource"))
        assertTrue(ui.contains("TvQrScan.MANUAL_ENTRY"))
        // The scanner is opened both from the connect form and from the remote footer.
        assertTrue(ui.contains("onScan = { scanOpen = true }"))
        assertTrue(ui.contains("\"다른 TV QR 연결\""))
        val manifest = File(app, "src/main/AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.CAMERA"))
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("androidx.camera:camera-core:1.3.4"))
        assertTrue(gradle.contains("com.google.zxing:core:3.5.3"))
        // Lean pairing: no bundled ML Kit barcode model in the APK.
        assertFalse(gradle.contains("com.google.mlkit:barcode-scanning"))
    }

    // ---- 4. Spotify Connect output modes & routing -------------------------------------

    @Test
    fun outputModeTransitionsTvLocalAndDisconnect() {
        // A new connection starts with TV output (Spotify Connect default).
        val connecting = TvLinkMachine.connect(TvLinkState(), "ABCD-2345")
        assertEquals(TvOutputMode.TV, connecting.output)
        val joined = TvLinkMachine.joined(connecting)
        assertTrue(joined.connected)
        assertEquals(TvOutputMode.TV, joined.output)
        assertTrue(joined.tvOutput)
        assertFalse(joined.phoneOutput)
        // `이 폰에서 듣기`: still connected, output is the phone, the link is alive.
        val local = TvLinkMachine.outputLocal(joined)
        assertTrue(local.connected)
        assertEquals(TvOutputMode.LOCAL, local.output)
        assertTrue(local.phoneOutput)
        assertFalse(local.tvOutput)
        // `TV로 다시 출력`: TV output again on the same link.
        val back = TvLinkMachine.outputTv(local)
        assertEquals(TvOutputMode.TV, back.output)
        assertTrue(back.tvOutput)
        // `연결 끊기`: disconnected and the output choice is cleared.
        val off = TvLinkMachine.disconnect(back)
        assertEquals(TvStatus.DISCONNECTED, off.status)
        assertFalse(off.connected)
        assertEquals(TvOutputMode.TV, off.output)
        assertFalse(off.tvOutput)
        assertFalse(off.phoneOutput)
        // Switching output never changes a closed link.
        assertEquals(TvOutputMode.TV, TvLinkMachine.outputLocal(off).output)
        assertEquals(TvStatus.DISCONNECTED, TvLinkMachine.outputLocal(off).status)
        // A reconnect starts on TV output again.
        val again = TvLinkMachine.connect(joined.copy(output = TvOutputMode.LOCAL), "WXYZ6789")
        assertEquals(TvOutputMode.TV, again.output)
        // Giving up clears the link as well.
        val gone = TvLinkMachine.gaveUp(local, "TV에 연결하지 못했습니다")
        assertFalse(gone.connected)
        assertEquals(TvOutputMode.TV, gone.output)
    }

    @Test
    fun spotifyConnectRoutingRuleRoutesTapsToTvAndPausesThePhone() {
        val tv = connected()
        val local = TvLinkMachine.outputLocal(tv)
        val off = TvLinkState(status = TvStatus.DISCONNECTED, room = "ABCD2345")
        // Connected + TV output: taps go to the TV, the phone pauses.
        assertTrue(TvRoute.routesToTv(tv))
        assertFalse(TvRoute.playsLocally(tv))
        assertTrue(TvRoute.pausePhoneOnConnect(tv, phonePlaying = true))
        assertFalse(TvRoute.pausePhoneOnConnect(tv, phonePlaying = false))
        // `이 폰에서 듣기`: taps play locally while connected; the phone is not paused.
        assertFalse(TvRoute.routesToTv(local))
        assertTrue(TvRoute.playsLocally(local))
        assertFalse(TvRoute.pausePhoneOnConnect(local, phonePlaying = true))
        // Disconnected: ordinary local play.
        assertFalse(TvRoute.routesToTv(off))
        assertTrue(TvRoute.playsLocally(off))
        assertFalse(TvRoute.pausePhoneOnConnect(off, phonePlaying = true))
        assertEquals("이 폰 재생 중", TvRoute.outputTag(local))
        assertEquals("TV에서 재생 중", TvRoute.outputTag(tv))
        assertEquals("TV에서 재생합니다", TvRoute.TOAST_TV_PLAY)

        // The central play entry point carries the rule and the TV path, and the local path
        // stays the untouched default when the guard is false.
        val pb = source("player/PlaybackManager.kt")
        assertTrue(pb.contains("private fun tvOutputActive(): Boolean = TvRoute.routesToTv(TvConnect.state.value)"))
        assertTrue(pb.contains("val tvPick = list.getOrNull(startIndex)"))
        assertTrue(pb.contains("if (tvPick != null && tvOutputActive()) {"))
        assertTrue(pb.contains("val sent = TvConnect.playTrack(tvPick)"))
        assertTrue(pb.contains("pauseForTv()"))
        assertTrue(pb.contains("TvConnect.toast(if (sent) TvRoute.TOAST_TV_PLAY"))
        assertTrue(pb.contains("fun pauseForTv()"))
        // The transport keys follow the same rule.
        assertTrue(pb.contains("if (tvOutputActive()) {\n            TvConnect.toggle()"))
        assertTrue(pb.contains("if (tvOutputActive()) {\n            TvConnect.next()"))
        assertTrue(pb.contains("if (tvOutputActive()) {\n            TvConnect.prev()"))
        assertTrue(pb.contains("if (tvOutputActive()) {\n            TvConnect.seek(ms)"))
        assertTrue(pb.contains("if (tvOutputActive()) {\n            TvConnect.cycleRepeat()"))
        assertTrue(pb.contains("if (tvOutputActive()) {\n            TvConnect.shuffle()"))
        // The moment the link comes up with TV output the phone's own audio pauses.
        val app = source("ui/App.kt")
        assertTrue(app.contains("TvRoute.pausePhoneOnConnect(tvLink, PlaybackManager.state.value.playing)"))
        assertTrue(app.contains("PlaybackManager.pauseForTv()"))
    }

    // ---- 5. TvControlSheet, output switch & `다른 기기로 전송` --------------------------

    @Test
    fun tvControlSheetCarriesOutputSwitchAndDisconnect() {
        val ui = source("ui/TvConnectUi.kt")
        assertTrue(ui.contains("object TvSheet"))
        assertTrue(ui.contains("fun TvControlSheet("))
        assertTrue(ui.contains("\"TV로 다시 출력\""))
        assertTrue(ui.contains("\"이 폰에서 듣기\""))
        assertTrue(ui.contains("TvConnect.useTvOutput()"))
        assertTrue(ui.contains("TvConnect.useLocalOutput()"))
        assertTrue(ui.contains("PlaybackManager.pauseForTv()"))
        assertTrue(ui.contains("연결 끊기 (이 폰에서 듣기)"))
        assertTrue(ui.contains("TvConnect.disconnect()"))
        // Device name + room code are shown in the connected card.
        assertTrue(ui.contains("deviceName") && ui.contains("코드 \${TvRoomCode.format(link.room)}"))
        // The phone-to-TV keys stay in the panel.
        assertTrue(ui.contains("\"현재 곡 TV로 보내기\""))
        assertTrue(ui.contains("\"대기열에 추가\""))
        assertTrue(ui.contains("TvConnect.sendVolume("))
        assertTrue(ui.contains("TvCommands.shuffle()"))
        assertTrue(ui.contains("TvCommands.repeat(TvProtocol.nextRepeat(repeat))"))
        // The output tag is the subtle secondary line.
        assertTrue(ui.contains("TvRoute.TAG_PHONE_PLAYING"))
    }

    @Test
    fun otherDeviceSendOpensTheTvSheetAboveThePlayer() {
        val app = source("ui/App.kt")
        assertTrue(app.contains("SheetAction(VeloIcons.Tv, \"다른 기기로 전송\", Velo.Text) {"))
        val idx = app.indexOf("SheetAction(VeloIcons.Tv, \"다른 기기로 전송\"")
        assertTrue(idx > 0)
        val block = app.substring(idx, (idx + 400).coerceAtMost(app.length))
        assertTrue(block.contains("onDismiss()"))
        assertTrue(block.contains("TvSheet.show()"))
        // The old dead path (RemoteControl.transfer + notice) is gone from the menu.
        assertFalse(block.contains("RemoteControl.transfer"))
        // The sheet is rendered (a ModalBottomSheet window, so above the Mochy sheet).
        assertTrue(app.contains("if (tvSheetOpen) {\n            TvControlSheet(onDismiss = { TvSheet.hide() })\n        }"))
        assertTrue(app.contains("TvToastHost()"))
    }

    @Test
    fun smallPlayingBadgeOnTheTvCover() {
        val ui = source("ui/TvConnectUi.kt")
        assertTrue(ui.contains("private fun TvPlayingBadge("))
        assertTrue(ui.contains(".size(20.dp)"))
        assertTrue(ui.contains("Modifier.height(8.dp).width(11.dp)"))
        // The oversized 26dp PlayingBars disc is no longer drawn on the TV cover.
        val idx = ui.indexOf("ArtImage(track?.cover, Modifier.size(64.dp)")
        assertTrue(idx > 0)
        val block = ui.substring(idx, (idx + 900).coerceAtMost(ui.length))
        assertTrue(block.contains("TvPlayingBadge("))
        assertFalse(block.contains("PlayingBars("))
    }

    @Test
    fun miniBarTvVariantAndItsKeys() {
        val ui = source("ui/TvConnectUi.kt")
        assertTrue(ui.contains("fun TvMiniPlayerBar("))
        assertTrue(ui.contains("onPlayPause = { TvConnect.toggle() }") || source("ui/PlayerScreen.kt").contains("onPlayPause = { TvConnect.toggle() }"))
        val player = source("ui/PlayerScreen.kt")
        assertTrue(player.contains("TvNowBar.resolve(tvLink, System.currentTimeMillis())"))
        assertTrue(player.contains("onPlayPause = { TvConnect.toggle() }"))
        assertTrue(player.contains("onPrevious = { TvConnect.prev() }"))
        assertTrue(player.contains("onNext = { TvConnect.next() }"))
        assertTrue(player.contains("onOpenControls = { TvSheet.show() }"))
        assertTrue(player.contains("if (track == null || tvBar?.idle == true) TvSheet.show() else onOpen()"))
        // The phone's own bar still draws from the local player when disconnected.
        assertTrue(player.contains("PhoneMiniBar(\n                        track = track,"))
        // TV mode uses its own playhead in the expanded player.
        assertTrue(player.contains("rememberTvPlayhead(tvLink, state.playing, track?.id"))
        assertTrue(source("ui/Position.kt").contains("fun rememberTvPlayhead("))
    }
}
