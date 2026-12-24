package com.velomusic.app

import com.velomusic.app.net.Format
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.PlayerData
import com.velomusic.app.player.StreamResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * What 1.6.1 changes about getting a stream at all: YouTube answers "no streams for any
 * client" when it decides the app looks like a bot, and the app must recognise that answer,
 * send the client versions YouTube still serves, keep its requests spaced out, and never
 * answer a refusal by asking a dozen more times.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class V161Test {

    private fun data(reason: String?, playable: Boolean = false) = PlayerData(
        videoId = "dQw4w9WgXcQ",
        title = "",
        author = "",
        lengthSec = 0,
        thumbnail = null,
        audio = emptyList(),
        video = emptyList(),
        progressive = emptyList(),
        captions = emptyList(),
        playable = playable,
        reason = reason,
        userAgent = "agent"
    )

    // ---- the bot gate is recognised in the language it arrives in -----------

    @Test
    fun refusalIsRecognisedInKoreanAndEnglish() {
        // What the phone showed in 1.6.0: all clients refused, message localised by hl=ko.
        assertTrue(InnerTube.isRefusal("클라이언트 스트림을 가져올 수 없습니다"))
        assertTrue(InnerTube.isRefusal("로그인하여 봇이 아님을 확인하세요."))
        assertTrue(InnerTube.isRefusal("Could not fetch any client streams"))
        assertTrue(InnerTube.isRefusal("Sign in to confirm you're not a bot"))
    }

    @Test
    fun anUnavailableVideoIsNotARefusal() {
        assertFalse(InnerTube.isRefusal("이 동영상은 볼 수 없습니다."))
        assertFalse(InnerTube.isRefusal("This video is not available"))
        assertFalse(InnerTube.isRefusal("이 애플리케이션 또는 기기에서 YouTube가 더 이상 지원되지 않습니다."))
        assertFalse(InnerTube.isRefusal(null))
        assertFalse(InnerTube.isRefusal(""))
    }

    @Test
    fun playerDataCarriesTheRefusalFlag() {
        assertTrue(data("클라이언트 스트림을 가져올 수 없습니다").refused)
        assertFalse(data("이 동영상은 볼 수 없습니다.").refused)
        // A playable answer is never a refusal, whatever its reason field says.
        assertFalse(data("클라이언트 스트림을 가져올 수 없습니다", playable = true).refused)
        assertFalse(data(null).refused)
    }

    // ---- request pacing -----------------------------------------------------

    @Test
    fun playerCallsAreSpacedOut() {
        assertTrue(InnerTube.PLAYER_MIN_GAP_MS >= 300L)
        assertTrue(InnerTube.shouldWait(lastAt = 1_000L, now = 1_000L + InnerTube.PLAYER_MIN_GAP_MS - 1))
        assertFalse(InnerTube.shouldWait(lastAt = 1_000L, now = 1_000L + InnerTube.PLAYER_MIN_GAP_MS))
        assertFalse(InnerTube.shouldWait(lastAt = 1_000L, now = 9_000L))
    }

    // ---- the client set YouTube still answers ------------------------------

    @Test
    fun thePlayerChainUsesServedClientVersions() {
        val labels = InnerTube.playerClients.map { it.label }
        assertEquals("ANDROID_VR", labels.first())
        assertTrue(labels.contains("VISIONOS"))
        assertFalse(labels.contains("TVHTML5_SIMPLY_EMBEDDED_PLAYER"))

        val vr = InnerTube.androidVrClient
        // 1.65.10 answers with urls that 403 on every byte (token bound); 1.60.19 answers
        // with the same direct urls and they serve. The version is pinned for that reason.
        assertEquals("1.60.19", vr.clientVersion)
        assertEquals(28, vr.clientId)
        assertTrue(vr.userAgent.endsWith("gzip"))
        assertEquals("12L", vr.json.optString("osVersion"))

        val vision = InnerTube.playerClients.first { it.label == "VISIONOS" }
        assertEquals(101, vision.clientId)
        assertEquals("0.1", vision.clientVersion)
    }

    @Test
    fun aClientAnswerWithUrlsIsStillWhatCountingOn() {
        val audio = Format(140, "audio/mp4", 128_000, "https://x", 0, 0, "")
        assertTrue(InnerTube.computePlayable("OK", listOf(audio), emptyList()))
        assertFalse(InnerTube.computePlayable("LOGIN_REQUIRED", listOf(audio), emptyList()))
    }

    // ---- the resolver does not ask again and again -------------------------

    @Test
    fun audioIsChosenFromTheDirectUrlsOnly() {
        val withUrl = Format(251, "audio/webm; codecs=\"opus\"", 160_000, "https://a", 0, 0, "")
        val mp4 = Format(140, "audio/mp4; codecs=\"mp4a.40.2\"", 130_000, "https://b", 0, 0, "")
        val noUrl = Format(141, "audio/mp4", 256_000, null, 0, 0, "")
        val chosen = StreamResolver.chooseAudio(
            data("", playable = true).copy(audio = listOf(noUrl, withUrl, mp4))
        )
        // v2.15.12 고음질: Opus 251 (~160kbps) is the best stream and is chosen over AAC 140.
        assertEquals(251, chosen?.itag)
    }
}
