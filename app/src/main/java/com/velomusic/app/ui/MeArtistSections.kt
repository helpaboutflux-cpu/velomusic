package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.KoreanWeekdays
import com.velomusic.app.data.ListenCount
import com.velomusic.app.data.Listening
import com.velomusic.app.ui.theme.Velo

/**
 * The artist shelves of the 나 tab (v2.7.0).
 *
 * The listener asked for three things here: everyone they follow in one place, the artists
 * they hear most with a way to take one out of their listening records, and a weekday chart
 * built from what was actually played. All three read the library's own rows and events, and
 * none of them invents a number.
 */

/** How many days the listener has been a fan: day one is the day of the follow. */
fun followDaysLabel(days: Int): String = when {
    days <= 0 -> "팬이에요"
    days == 1 -> "오늘부터 팬이에요"
    else -> "${days}일 동안 팬이에요"
}

/**
 * Everyone the listener follows, as round faces in one row.
 *
 * A follow that has a date shows how long it has been going; one from before the counter
 * existed (or one the account carried in without a time) simply says 팬이에요 rather than
 * guessing a number.
 */
@Composable
fun FollowedArtistRail(
    names: List<String>,
    followedAt: Map<String, Long>,
    covers: Map<String, String?>,
    now: Long = System.currentTimeMillis(),
    onOpen: (String) -> Unit,
    onSeeAll: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (names.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 8.dp)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Velo.Surface)
                    .padding(16.dp)
            ) {
                Text(
                    "팔로우 중인 아티스트",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "아티스트 페이지에서 팔로우를 누르면 이곳에 모입니다. 팔로우한 날부터 며칠째인지도 함께 남습니다.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Muted2,
                    lineHeight = 18.sp
                )
            }
        }
        return
    }
    Column(modifier.fillMaxWidth()) {
        SectionBar(
            "팔로우 중인 아티스트",
            subtitle = "${names.size}명 · 팔로우한 날부터 세어요",
            action = "모두 보기",
            onAction = onSeeAll
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = ScreenPad),
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(names.distinct().mapIndexed { index, name -> name to index }, key = { it.first + "-" + it.second }) { entry ->
                val name = entry.first
                val at = followedAt.entries.firstOrNull { it.key.equals(name, true) }?.value
                    ?: followedAt[name] ?: 0L
                val days = if (at > 0L) (((now - at) / 86_400_000L) + 1).toInt().coerceAtLeast(1) else 0
                Column(
                    Modifier
                        .width(92.dp)
                        .pressScale(onClick = { onOpen(name) }),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box {
                        ArtImage(covers[name], Modifier.size(76.dp), corner = 38.dp, iconSize = 24.dp)
                        Box(
                            Modifier
                                .align(Alignment.BottomCenter)
                                .size(14.dp)
                                .clip(CircleShape)
                                .background(Velo.Teal)
                                .border(2.dp, Velo.Bg, CircleShape)
                        )
                    }
                    Spacer(Modifier.height(7.dp))
                    Text(
                        name,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 12.5.sp,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        followDaysLabel(days),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 9.5.sp,
                        color = Velo.Muted2,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/**
 * The artists heard most, with a long press to take one out of the records.
 *
 * The press turns the row into its own confirmation - a red `기록에서 지우기` and a cancel -
 * without a dialog. The deletion drops every listen of that artist on this device and keeps
 * them out of the next account sync, so the chart really changes; the artist can be restored
 * from 설정 > 데이터 관리 if it was a mistake.
 */
@Composable
fun FrequentArtistSection(
    artists: List<ListenCount>,
    covers: Map<String, String?>,
    onOpen: (String) -> Unit,
    onRemoveHistory: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (artists.isEmpty()) return
    var pending by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth()) {
        SectionBar(
            "자주 듣는 아티스트",
            subtitle = "길게 누르면 그 아티스트의 청취 기록을 지웁니다"
        )
        artists.forEach { artist ->
            val confirming = pending == artist.name
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad, vertical = 2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.Surface.copy(alpha = 0.72f))
                    .pointerInput(artist.name) {
                        detectTapGestures(
                            onTap = {
                                if (pending == artist.name) pending = null else onOpen(artist.name)
                            },
                            onLongPress = { pending = artist.name }
                        )
                    }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(
                    covers[artist.name] ?: artist.thumbnail,
                    Modifier.size(44.dp),
                    corner = 22.dp,
                    iconSize = 18.dp
                )
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        artist.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (confirming) "이 아티스트의 청취 기록을 모두 지울까요?"
                        else "${artist.count}회 · ${Listening.durationLabel(artist.ms)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (confirming) Velo.Danger else Velo.Muted2,
                        maxLines = 1
                    )
                }
                if (confirming) {
                    Text(
                        "지우기",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Bg,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Danger)
                            .pointerInput(artist.name) {
                                detectTapGestures(onTap = {
                                    onRemoveHistory(artist.name)
                                    pending = null
                                    toast = "${artist.name}의 청취 기록을 지웠습니다"
                                })
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "취소",
                        style = MaterialTheme.typography.labelLarge,
                        color = Velo.Muted,
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Velo.Surface2)
                            .pointerInput(artist.name) {
                                detectTapGestures(onTap = { pending = null })
                            }
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                    )
                } else {
                    Text(
                        Listening.durationLabel(artist.ms),
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Muted2
                    )
                }
            }
        }
        BlurToast(
            text = toast,
            onGone = { toast = null },
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
        )
    }
}

/**
 * The weekday chart of the 나 tab, from the real listens.
 *
 * Each bar is the time heard on that weekday across the whole history, and the tallest one
 * is marked. It is the same [Listening.aggregate] the statistics page sums, so the two can
 * never disagree, and the note under it names the figure the ratio is drawn from.
 */
@Composable
fun WeekdayChartCard(
    byWeekday: List<Long>,
    topWeekday: Int,
    totalMs: Long,
    modifier: Modifier = Modifier
) {
    val max = byWeekday.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .clip(RoundedCornerShape(20.dp))
            .background(Velo.Surface)
            .padding(horizontal = 14.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "요일별 차트",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                if (topWeekday in 0..6) "${KoreanWeekdays[topWeekday]}에 가장 많이" else "기록 없음",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
        Spacer(Modifier.height(12.dp))
        if (totalMs <= 0L) {
            Text(
                "아직 들은 기록이 없습니다. 곡을 재생하면 요일별로 쌓입니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Muted2
            )
            return@Column
        }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            byWeekday.forEachIndexed { index, ms ->
                val top = index == topWeekday
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height((12 + 66 * (ms.toFloat() / max)).dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (top) Velo.Accent else Velo.wash(if (ms > 0) 0.12f else 0.05f))
                    )
                    Spacer(Modifier.height(5.dp))
                    Text(
                        KoreanWeekdays[index].take(1),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (top) Velo.Text else Velo.Muted2
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            byWeekday.forEachIndexed { index, ms ->
                if (ms <= 0L) return@forEachIndexed
                Text(
                    "${KoreanWeekdays[index].take(1)} " + Listening.durationLabel(ms),
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.5.sp,
                    color = if (index == topWeekday) Velo.Text else Velo.Muted2,
                    maxLines = 1
                )
            }
        }
    }
}
