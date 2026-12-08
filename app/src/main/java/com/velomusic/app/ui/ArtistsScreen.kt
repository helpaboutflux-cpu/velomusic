package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.Listening
import com.velomusic.app.ui.theme.Velo

/**
 * Every artist the listener follows, and the ones they listen to most. The list is the
 * library's artist shelf: follow keeps an artist here instead of leaving it a search away.
 */
@Composable
fun ArtistsScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenArtist: (String) -> Unit
) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    val stats = remember(library.playEvents) { Listening.aggregate(library.playEvents) }
    // Everyone, or only the ones followed: the same page is the "followed artists" list the
    // 나 tab's 모두 보기 opens (v2.7.0).
    var onlyFollowed by remember { mutableStateOf(false) }

    data class Row(val name: String, val image: String?, val note: String, val following: Boolean)

    val rows = remember(library, stats) {
        val followedRows = library.followedArtists.map { name ->
            val days = library.followDays(name)
            Row(
                name = name,
                image = library.recent.firstOrNull { it.artist.equals(name, true) }?.thumbnail,
                note = if (days > 0) "팔로잉 · ${days}일째" else "팔로잉",
                following = true
            )
        }
        val rest = stats.topArtists.map { artist ->
            Row(
                name = artist.name,
                image = artist.thumbnail,
                note = if (artist.count > 0) "재생 ${artist.count}회" else "들었던 아티스트",
                following = false
            )
        }
        val all = (followedRows + rest).distinctBy { it.name.lowercase().replace(" ", "") }
        if (onlyFollowed) all.filter { it.following } else all
    }

    Column(Modifier.fillMaxSize().background(Velo.Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                "아티스트",
                style = MaterialTheme.typography.headlineSmall,
                color = Velo.Text,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.weight(1f))
        }
        // The two shelves, as chips: everyone the page knows, or only the followed ones.
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = ScreenPad)
                .padding(top = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ArtistFilterChip("전체", !onlyFollowed) { onlyFollowed = false }
            ArtistFilterChip(
                "팔로우 중 ${library.followedArtists.size}",
                onlyFollowed
            ) { onlyFollowed = true }
        }
        if (rows.isEmpty()) {
            EmptyBox(
                VeloIcons.Person,
                if (onlyFollowed) "팔로우 중인 아티스트가 없습니다" else "아직 아티스트가 없습니다",
                if (onlyFollowed) "아티스트 페이지에서 팔로우를 누르면 여기에 모입니다"
                else "팔로우하거나 곡을 들으면 여기에 모입니다"
            )
            return@Column
        }
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        TrackTopBlur(listState)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = NavStackInset)
        ) {
            items(rows, key = { it.name }) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onOpenArtist(row.name) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ArtImage(row.image, Modifier.size(52.dp), corner = 26.dp, iconSize = 20.dp)
                    Column(Modifier.weight(1f)) {
                        Text(
                            row.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 14.5.sp,
                            color = Velo.Text,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            row.note,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (row.following) Velo.Teal else Velo.Muted2,
                            maxLines = 1
                        )
                    }
                    Text(
                        if (row.following) "팔로잉" else "팔로우",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (row.following) Velo.Muted2 else Velo.Text,
                        modifier = Modifier
                            .clickable { vm.library.toggleFollow(row.name) }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

/** One of the artist page's two shelves. */
@Composable
private fun ArtistFilterChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        color = if (active) Velo.Bg else Velo.Muted,
        maxLines = 1,
        modifier = Modifier
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(if (active) Velo.Text else Velo.Surface)
            .border(
                0.8.dp,
                if (active) Velo.Text else Velo.Line,
                androidx.compose.foundation.shape.CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}
