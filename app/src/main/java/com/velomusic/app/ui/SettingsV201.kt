package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * The settings added in v2.0.1: the silence between songs, the chart's own source, the
 * lyric page's motion and size, and the music video that may stand in for a Canvas clip.
 * They live together so the settings screen only has to name its categories.
 */

/** A quiet label above a group of settings: the category the rows under it belong to. */
@Composable
fun SettingsSectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 1.6.sp),
        color = Velo.Muted2,
        fontWeight = FontWeight.SemiBold,
        modifier = modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp)
    )
}

/** One named choice of a small set, as a pill that shows which one is on. */
@Composable
private fun ChoicePill(
    label: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Text(
        label,
        style = MaterialTheme.typography.labelLarge,
        fontSize = 13.sp,
        color = if (selected) Velo.Bg else Velo.Text,
        maxLines = 1,
        textAlign = TextAlign.Center,
        modifier = modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(if (selected) Velo.Text else Velo.Surface2)
            .border(0.8.dp, if (selected) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    )
}

/**
 * 다음 노래 자동 재생 간격: 0 to 3 seconds of quiet between a song that ended and the next.
 * A key on next is never held back.
 */
@Composable
fun PlaybackGapSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val gap = settings.autoPlayGapSec
    var chosen by remember { androidx.compose.runtime.mutableIntStateOf(gap) }

    Column(modifier.fillMaxWidth()) {
        Text("다음 노래 자동 재생 간격", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            "한 곡이 저절로 끝난 뒤 다음 곡까지의 쉼입니다. 다음 곡 키를 누르면 기다리지 않습니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 3
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(0, 1, 2, 3).forEach { seconds ->
                ChoicePill(
                    label = if (seconds == 0) "간격 없음" else "${seconds}초",
                    selected = chosen == seconds,
                    modifier = Modifier.weight(1f)
                ) {
                    chosen = seconds
                    settings.autoPlayGapSec = seconds
                }
            }
        }
    }
}

/** 차트 소스: the ranked TOP 100 and 지금 인기 read their own service (v2.5.0). */
@Composable
fun ChartSourceSection(
    modifier: Modifier = Modifier,
    onChanged: (SettingsStore.ChartSource) -> Unit = {},
    onHotChanged: (SettingsStore.ChartSource) -> Unit = {}
) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val source by settings.chartSource.collectAsStateWithLifecycle()
    val hot by settings.hotSource.collectAsStateWithLifecycle()

    Column(modifier.fillMaxWidth()) {
        // The two rows answer different questions, so each one picks its own service.
        ChartSourceRow(
            title = "TOP 100 차트",
            hint = null,
            chosen = source
        ) { option ->
            settings.setChartSource(option)
            onChanged(option)
        }
        Spacer(Modifier.height(14.dp))
        ChartSourceRow(
            title = "지금 인기",
            hint = null,
            chosen = hot
        ) { option ->
            settings.setHotSource(option)
            onHotChanged(option)
        }
        Spacer(Modifier.height(8.dp))

    }
}

@Composable
private fun ChartSourceRow(
    title: String,
    hint: String? = null,
    chosen: SettingsStore.ChartSource,
    onChoose: (SettingsStore.ChartSource) -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            if (hint != null) {
                Spacer(Modifier.width(8.dp))
                Text(hint, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp), modifier = Modifier.fillMaxWidth()) {
            SettingsStore.ChartSource.entries.forEach { option ->
                val selected = option == chosen
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (selected) Velo.Surface2 else Velo.Surface)
                        .border(
                            width = if (selected) 1.6.dp else 0.8.dp,
                            color = if (selected) Velo.Text else Velo.Line,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable(enabled = !selected) { onChoose(option) }
                        .padding(horizontal = 10.dp, vertical = 11.dp)
                ) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                        color = Velo.Text,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                    Text(
                        option.detail,
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

/** 가사 스타일: the page's motion, its line gap and its type size. */
@Composable
fun LyricStyleSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val flow by settings.lyricFlow.collectAsStateWithLifecycle()
    val rise by settings.lyricRise.collectAsStateWithLifecycle()
    val gap = settings.lyricLineSpacing
    val scale = settings.lyricTextScale
    var chosenGap by remember { androidx.compose.runtime.mutableFloatStateOf(gap) }
    var chosenScale by remember { androidx.compose.runtime.mutableFloatStateOf(scale) }

    Column(modifier.fillMaxWidth()) {
        Text("가사 애니메이션", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            if (flow == SettingsStore.LyricFlow.Existing) {
                "지금 부르는 줄이 커지고, 아래 줄들이 물결처럼 따라 올라옵니다."
            } else {
                "줄이 바뀔 때마다 위에서부터 차례대로 흐르듯 다음 줄이 가운데로 들어옵니다."
            },
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 3
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            SettingsStore.LyricFlow.entries.forEach { option ->
                ChoicePill(
                    label = option.label,
                    selected = option == flow,
                    modifier = Modifier.weight(1f)
                ) { settings.setLyricFlow(option) }
            }
        }

        // 기존's own detail: how the rows under the singing line come up, and how quickly
        // they follow one another. It is shown only for the style it belongs to (v2.4.0).
        if (flow == SettingsStore.LyricFlow.Existing) {
            Spacer(Modifier.height(12.dp))
            Text("상승 효과", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SettingsStore.LyricRise.entries.forEach { option ->
                    ChoicePill(
                        label = option.label,
                        selected = option == rise,
                        modifier = Modifier.weight(1f)
                    ) { settings.setLyricRise(option) }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text("가사 줄 간격", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(0.8f to "좁게", 1f to "보통", 1.3f to "넓게").forEach { (value, label) ->
                ChoicePill(
                    label = label,
                    selected = kotlin.math.abs(chosenGap - value) < 0.01f,
                    modifier = Modifier.weight(1f)
                ) {
                    chosenGap = value
                    settings.lyricLineSpacing = value
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        Text("가사 글자 크기", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            listOf(0.85f to "작게", 1f to "보통", 1.2f to "크게").forEach { (value, label) ->
                ChoicePill(
                    label = label,
                    selected = kotlin.math.abs(chosenScale - value) < 0.01f,
                    modifier = Modifier.weight(1f)
                ) {
                    chosenScale = value
                    settings.lyricTextScale = value
                }
            }
        }
    }
}

/**
 * Canvas가 없을 때: the music video behind the player, muted and looping.
 *
 * A public Canvas loop is looked up first; when the song has none (or the answer is slow),
 * the official music video can stand in - picture only, no sound of its own - so the
 * player still moves with the song. Off leaves the moving artwork.
 */
@Composable
fun CanvasVideoSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    var on by remember { androidx.compose.runtime.mutableStateOf(settings.canvasVideoFallback) }

    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Canvas 없으면 뮤직비디오", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                if (on) {
                    "공개 Canvas 루프가 없는 곡은 공식 뮤직비디오를 소리 없이 반복해 재생 화면 뒤에 보여 줍니다."
                } else {
                    "공개 Canvas 루프가 없으면 움직이는 커버만 보여 줍니다."
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .width(52.dp)
                .height(30.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Text else Velo.Surface3)
                .clickable {
                    on = !on
                    settings.canvasVideoFallback = on
                }
        ) {
            Box(
                Modifier
                    .padding(3.dp)
                    .offset(x = if (on) 22.dp else 0.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (on) Velo.Bg else Velo.Muted2)
            )
        }
    }
}

/**
 * 화질 설정: how sharp the picture may be (v2.10.0).
 *
 * One choice for every picture the app shows - Loop's music videos, the watch screen and
 * the shorts player - and one automatic setting that follows the connection: Wi-Fi may use
 * the sharpest picture the video has, mobile data the standard one, so a feed of music
 * videos does not eat the data plan in an hour.
 */
@Composable
fun VideoQualitySection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val chosen by settings.videoQuality.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text("화질", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            chosen.detail,
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 3
        )
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            com.velomusic.app.player.StreamResolver.VideoQuality.entries.forEach { option ->
                ChoicePill(
                    label = option.label,
                    selected = chosen == option,
                    modifier = Modifier.weight(1f)
                ) {
                    com.velomusic.app.player.StreamResolver.refreshNetwork(context)
                    settings.setVideoQuality(option)
                }
            }
        }
    }
}
