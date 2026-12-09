package com.velomusic.app.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.ChannelCard
import com.velomusic.app.ui.theme.Velo

/**
 * The whole subscription list, opened from the YouTube tab's 구독 채널 strip. The tab
 * itself only shows the first five channels in a row; this is where the rest live.
 */
@Composable
fun SubscriptionsScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenChannel: (String, String) -> Unit
) {
    val account by vm.ytLibrary.collectAsStateWithLifecycle()
    val channels = (account as? UiState.Ready)?.data?.subscriptions.orEmpty()

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 14.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("구독 채널", style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
                if (channels.isNotEmpty()) {
                    Text(
                        "${channels.size}개 채널",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2
                    )
                }
            }
        }

        when (account) {
            UiState.Loading -> LoadingBox()
            is UiState.Failed -> ErrorBox(
                (account as UiState.Failed).message,
                onRetry = { vm.loadYouTubeLibrary(force = true) }
            )
            else -> {
                if (channels.isEmpty()) {
                    EmptyBox(
                        VeloIcons.YouTube,
                        "구독 채널이 없어요",
                        "유튜브에 로그인하면 구독한 채널이 여기에 모두 모입니다."
                    )
                } else {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    TrackTopBlur(listState)
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(bottom = NavStackInset)
                    ) {
                        items(channels, key = { it.url }) { channel ->
                            ChannelRow(
                                channel = channel,
                                onClick = { onOpenChannel(channel.url, channel.name) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChannelRow(channel: ChannelCard, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .pressScale(onClick = onClick, scale = 0.985f)
            .padding(horizontal = ScreenPad, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(48.dp).clip(CircleShape).background(Velo.wash(0.06f)),
            contentAlignment = Alignment.Center
        ) {
            ArtImage(channel.thumbnail, Modifier.size(48.dp), corner = 24.dp)
        }
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(
                channel.name,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val subs = channel.subscribersText.orEmpty()
            if (subs.isNotEmpty()) {
                Text(subs, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted, maxLines = 1)
            }
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
    }
}
