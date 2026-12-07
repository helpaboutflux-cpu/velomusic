package com.velomusic.app.ui

import androidx.compose.runtime.Composable
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.Track

/**
 * The whole liked list or play history, on the page a playlist uses (v2.2.0).
 *
 * These two shelves used to have a list page of their own - a row of cards under a plain
 * header - while every real playlist had the cover page with the blurred field, the wide
 * play key and the song list. The listener asked for one design, so the shelf's "모두 보기"
 * now opens [CollectionScreen] on a [Route.SavedList]: the same cover, the same keys and the
 * same rows, with the whole list behind them.
 */
@Composable
fun SavedListScreen(
    vm: MainViewModel,
    kind: String,
    media: String,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    onTrackMoreInHistory: (Track) -> Unit = onTrackMore
) {
    CollectionScreen(
        route = Route.SavedList(kind, media),
        vm = vm,
        onBack = onBack,
        onPlay = onPlay,
        onPlayVideo = onPlayVideo,
        onTrackMore = if (kind == "history") onTrackMoreInHistory else onTrackMore
    )
}

/** The name of the page behind a library shelf: what it holds and which rows it shows. */
fun savedListTitle(kind: String, media: String): String {
    val history = kind == "history"
    return when {
        history && media == "music" -> "최근 들은 음악"
        history && media == "video" -> "최근 본 동영상"
        history -> "최근 기록"
        media == "music" -> "좋아요한 음악"
        media == "video" -> "좋아요한 동영상"
        else -> "좋아요"
    }
}
