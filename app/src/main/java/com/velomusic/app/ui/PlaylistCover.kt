package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Track
import com.velomusic.app.ui.theme.Velo

/**
 * The four covers a playlist shows when no cover was chosen by hand.
 *
 * The songs' own artwork, in list order, padded by repeating what is there: one song is the
 * whole cover, two fill the top row, three repeat the last one, four or more fill the grid.
 * Pure, so the layout can be checked without a screen.
 */
fun playlistCoverThumbs(tracks: List<Track>, count: Int = 4): List<String?> {
    if (count <= 0) return emptyList()
    val thumbs = tracks.mapNotNull { it.thumbnail?.takeIf { url -> url.isNotBlank() } }
        .distinct()
    if (thumbs.isEmpty()) return List(count) { null }
    if (thumbs.size == 1) return List(count) { thumbs[0] }
    return List(count) { index -> thumbs[index.coerceAtMost(thumbs.size - 1)] }
}

/** How many tiles the four-up cover really uses for this playlist. */
fun playlistCoverTileCount(tracks: List<Track>): Int {
    val thumbs = tracks.count { !it.thumbnail.isNullOrBlank() }
    return when {
        thumbs <= 1 -> 1
        thumbs == 2 -> 2
        else -> 4
    }
}

/**
 * A playlist's cover: the picture the listener picked, or the 2x2 collage of the songs
 * inside it, or a quiet note when the playlist is still empty.
 */
@Composable
fun PlaylistCover(
    playlist: Playlist,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    iconSize: Dp = 18.dp
) {
    val cover = playlist.cover
    if (!cover.isNullOrBlank()) {
        ArtImage(cover, modifier, corner = corner, iconSize = iconSize)
        return
    }
    PlaylistCollage(
        thumbs = playlistCoverThumbs(playlist.tracks, playlistCoverTileCount(playlist.tracks)),
        modifier = modifier,
        corner = corner,
        iconSize = iconSize
    )
}

/** The same collage, for a cover that is not a saved playlist (a search result). */
@Composable
fun PlaylistCollage(
    thumbs: List<String?>,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    iconSize: Dp = 18.dp
) {
    val filled = thumbs.filterNotNull()
    Box(
        modifier
            .clip(RoundedCornerShape(corner))
            .background(Brush.linearGradient(listOf(Velo.Surface2, Velo.Surface3)))
    ) {
        when {
            filled.isEmpty() -> Icon(
                VeloIcons.Queue,
                contentDescription = null,
                tint = Velo.Muted2,
                modifier = Modifier.align(Alignment.Center).size(iconSize)
            )
            filled.size == 1 -> Tile(filled[0], Modifier.fillMaxSize())
            filled.size == 2 -> Row(Modifier.fillMaxSize()) {
                Tile(filled[0], Modifier.weight(1f).fillMaxSize())
                Tile(filled[1], Modifier.weight(1f).fillMaxSize())
            }
            else -> Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Tile(filled[0], Modifier.weight(1f).fillMaxSize())
                    Tile(filled[1], Modifier.weight(1f).fillMaxSize())
                }
                Row(Modifier.weight(1f).fillMaxWidth()) {
                    Tile(filled[2], Modifier.weight(1f).fillMaxSize())
                    Tile(filled.getOrNull(3) ?: filled[2], Modifier.weight(1f).fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun Tile(url: String, modifier: Modifier) {
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(180).build(),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = modifier
    )
}
