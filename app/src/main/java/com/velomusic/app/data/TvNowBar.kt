package com.velomusic.app.data

import androidx.media3.common.Player
import com.velomusic.app.player.PlayerState

/**
 * v2.15.37 Spotify Connect: what the collapsed mini bar shows while the TV is the output.
 *
 * When the TV link is connected with TV output, the bar is no longer the phone's own player
 * row: it is the TV's live `state` - the song on the TV, whether it plays, and its playhead.
 * With the link down, or with `이 폰에서 듣기` chosen, [resolve] returns null and the bar keeps
 * drawing the phone's own track exactly as before.
 *
 * Pure so the binding rule is unit tested without Android.
 */
data class TvNowBarModel(
    val title: String,
    val artist: String,
    val cover: String?,
    val playing: Boolean,
    /** Connected, but the TV has no song loaded yet (`TV와 연결됨 · 재생 대기`). */
    val idle: Boolean,
    val positionMs: Long,
    val durationMs: Long
) {
    /** 0..1 for the bar's progress line. 0 when nothing is loaded or the length is unknown. */
    val fraction: Float get() = TvNowBar.fraction(positionMs, durationMs)
}

object TvNowBar {
    /** The idle line the collapsed bar shows while the TV has nothing loaded. */
    const val IDLE_TITLE = "TV와 연결됨 · 재생 대기"
    const val IDLE_SUBTITLE = "탭해서 TV 조종"

    /**
     * The bar's model, or null when the bar should keep drawing the phone's own song.
     *
     *  - not connected -> null (local bar, zero change);
     *  - connected + `이 폰에서 듣기` -> null (local bar);
     *  - connected + TV output -> the TV's song/state, or the idle model with no TV track.
     */
    fun resolve(link: TvLinkState, now: Long): TvNowBarModel? {
        if (!TvRoute.routesToTv(link)) return null
        val st = link.state
        val track = st?.track
        if (st == null || !st.hasTrack || track == null) {
            return TvNowBarModel(
                title = IDLE_TITLE,
                artist = IDLE_SUBTITLE,
                cover = null,
                playing = false,
                idle = true,
                positionMs = 0L,
                durationMs = 0L
            )
        }
        val dur = st.durationMs.takeIf { it > 0L } ?: track.durationMs
        return TvNowBarModel(
            title = track.title,
            artist = track.artist,
            cover = track.cover,
            playing = st.playing,
            idle = false,
            positionMs = positionMs(st, link.lastStateAt, now),
            durationMs = dur
        )
    }

    /** The TV's playhead at [now]: the last reported position carried on while playing. */
    fun positionMs(state: TvState?, lastStateAt: Long, now: Long): Long {
        if (state == null) return 0L
        val dur = state.durationMs.takeIf { it > 0L } ?: state.track?.durationMs ?: 0L
        val elapsed = if (state.playing) (now - lastStateAt).coerceAtLeast(0L) else 0L
        val pos = state.positionMs.coerceAtLeast(0L) + elapsed
        return if (dur > 0L) pos.coerceAtMost(dur) else pos
    }

    /** 0..1 of the TV song played; 0 without a length. */
    fun fraction(positionMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        return (positionMs.coerceAtLeast(0L).toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /** The TV's repeat mode as the player's own repeat constant (for the mirrored keys). */
    fun repeatMode(state: TvState?): Int = when (state?.repeat) {
        TvProtocol.REPEAT_ALL -> Player.REPEAT_MODE_ALL
        TvProtocol.REPEAT_ONE -> Player.REPEAT_MODE_ONE
        else -> Player.REPEAT_MODE_OFF
    }

    /** The TV's song as the app's own [Track], so the expanded player draws it unchanged. */
    fun toTrack(tv: TvTrack?): Track? {
        if (tv == null || !tv.hasTitle) return null
        return Track(
            id = tv.id.ifBlank { "tv:" + tv.title + ":" + tv.artist },
            title = tv.title,
            artist = tv.artist,
            thumbnail = tv.cover,
            durationSec = tv.durationMs.coerceAtLeast(0L) / 1000L
        )
    }

    /**
     * The expanded player's view while the TV is the output: the phone's own state with the
     * TV's song, play/pause, playhead, length, shuffle and repeat laid on top. Null when the
     * phone is the output (the player then reads [PlaybackManager]'s state as always).
     */
    fun mirrorPlayerState(local: PlayerState, link: TvLinkState, now: Long): PlayerState? {
        if (!TvRoute.routesToTv(link)) return null
        val st = link.state
        val track = toTrack(st?.track)
        val dur = st?.durationMs?.takeIf { it > 0L } ?: track?.durationSec?.times(1000L) ?: 0L
        return local.copy(
            current = track,
            playing = st?.playing == true && track != null,
            buffering = false,
            positionMs = positionMs(st, link.lastStateAt, now),
            durationMs = dur,
            shuffle = st?.shuffle == true,
            repeatMode = repeatMode(st)
        )
    }
}

/**
 * v2.15.37: the QR pairing on the phone side.
 *
 * The TV's pairing screen prints a QR whose payload is
 * `https://velomusic-tv.pages.dev/remote.html?code=XXXXXXXX` (or the bare eight characters).
 * [codeFromScan] reads the room out of whatever the camera decoded with [TvRoomCode.normalize];
 * anything else is not a VeloMusic TV code and the scanner says so without leaving the camera.
 * The permission text is pure too, so the denied fallback is tested.
 */
object TvQrScan {
    const val HINT = "TV 화면의 QR 코드를 사각형 안에 맞춰 주세요"
    const val PERMISSION_TITLE = "카메라 권한이 필요합니다"
    const val PERMISSION_BODY = "QR 코드를 스캔할 때만 카메라를 사용하며, 사진이나 영상은 저장하지 않습니다."
    const val PERMISSION_FALLBACK = "권한을 허용하지 않아도 TV에 표시된 8자리 코드를 직접 입력해 연결할 수 있어요."
    const val PERMISSION_ACTION = "카메라 권한 허용"
    const val PERMISSION_RETRY = "카메라 권한 다시 요청"
    const val PERMISSION_SETTINGS = "설정에서 권한 허용"
    const val MANUAL_ENTRY = "8자리 코드 직접 입력"
    const val NOT_TV_CODE = "VeloMusic TV의 연결 QR이 아닙니다. TV 화면에 있는 QR 코드를 다시 비춰 주세요."

    /** What the permission screen shows. A denied camera never dead-ends: manual entry is offered. */
    data class PermissionUi(
        val title: String,
        val body: String,
        val fallback: String,
        val primaryAction: String,
        val settingsAction: String,
        val manualAction: String
    )

    fun permissionUi(granted: Boolean, asked: Boolean): PermissionUi? {
        if (granted) return null
        return PermissionUi(
            title = PERMISSION_TITLE,
            body = PERMISSION_BODY,
            fallback = PERMISSION_FALLBACK,
            primaryAction = if (asked) PERMISSION_RETRY else PERMISSION_ACTION,
            settingsAction = PERMISSION_SETTINGS,
            manualAction = MANUAL_ENTRY
        )
    }

    /** The room out of the decoded QR payload; null when it is not a VeloMusic TV code. */
    fun codeFromScan(raw: String?): String? = TvRoomCode.normalize(raw)

    /** The line to show under the frame for a decoded payload; null when it was accepted. */
    fun rejectionMessage(raw: String?): String? = if (codeFromScan(raw) == null) NOT_TV_CODE else null
}
