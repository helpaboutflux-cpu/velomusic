package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.data.KoreanWeekdays
import com.velomusic.app.data.Listening
import com.velomusic.app.data.ListeningStats
import com.velomusic.app.data.MonthDigest
import com.velomusic.app.data.Monthly
import com.velomusic.app.data.TimeOfDayLabels
import com.velomusic.app.ui.theme.Velo
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Listening statistics. Every number here is summed from [com.velomusic.app.data.PlayEvent]s
 * that were counted while audio actually played, and from the like and playlist timestamps
 * the library stores; nothing is estimated or generated.
 */
@Composable
fun StatsScreen(vm: MainViewModel, onBack: () -> Unit, onOpenRecap: () -> Unit) {
    val library by vm.library.state.collectAsStateWithLifecycle()
    // null = every listen; otherwise the start of the chosen day.
    var dayStart by remember { mutableStateOf<Long?>(null) }
    var calendarOpen by remember { mutableStateOf(false) }
    // The day's own numbers, and the genres, are summed off the main thread: the whole
    // history is the shared, already-summed answer, and a single day is filtered first and
    // summed through the same memo. The composition used to do that summing itself, so the
    // first opening of this page walked the whole listen history on the frame it was drawn
    // (v2.14.0 - the page entry the listener felt as a stutter).
    val scoped = remember(library.playEvents, dayStart) {
        val start = dayStart
        if (start == null) library.playEvents
        else library.playEvents.filter {
            it.startedAt >= start && it.startedAt < start + 24L * 60 * 60 * 1000
        }
    }
    val stats = rememberStats(scoped)
    val month = rememberMonth(library)

    // 많이 들은 장르: the words of the songs, grouped and summed.
    var genres by remember { mutableStateOf(emptyList<Pair<String, Long>>()) }
    LaunchedEffect(scoped) {
        genres = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            com.velomusic.app.data.Genres.top(scoped)
        }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)

    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = NavStackInset)
    ) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = ScreenPad, top = 14.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconAction(VeloIcons.Back, "뒤로", onBack, size = 22.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text("청취 통계", style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
                }
                Text(
                    "Moment",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Bg,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.Text)
                        .clickable(onClick = onOpenRecap)
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }

        item {
            DateStrip(
                selected = dayStart,
                events = library.playEvents,
                onSelect = { dayStart = it },
                onCalendar = { calendarOpen = true }
            )
        }

        if (stats.isEmpty) {
            item {
                EmptyBox(
                    VeloIcons.Wave,
                    if (dayStart == null) "아직 셀 기록이 없어요" else "이 날은 들은 기록이 없습니다",
                    "다른 날짜를 고르거나 곡을 재생해 보세요."
                )
            }
            // The date strip and the calendar stay reachable while a day is empty.
            return@LazyColumn
        }

        item { TotalCard(stats, rollKey = stats) }

        if (genres.isNotEmpty()) {
            item { SectionHeader("많이 들은 장르") }
            item {
                Column(Modifier.padding(horizontal = ScreenPad)) {
                    val top = genres.first().second.coerceAtLeast(1L)
                    genres.forEach { (name, ms) ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                name,
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                modifier = Modifier.width(96.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                Modifier
                                    .weight(1f)
                                    .height(8.dp)
                                    .clip(CircleShape)
                                    .background(Velo.wash(0.08f))
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth((ms.toFloat() / top).coerceIn(0.04f, 1f))
                                        .height(8.dp)
                                        .clip(CircleShape)
                                        .background(Velo.Accent)
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Text(
                                Listening.durationLabel(ms),
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2
                            )
                        }
                    }
                }
            }
        }

        item { SectionHeader("${month.label} 이번 달") }
        item { MonthCard(month) }
        if (month.topTracks.isNotEmpty()) {
            items(month.topTracks.withIndex().toList(), key = { "m-" + it.index }) { entry ->
                TrackStatRow(entry.index + 1, entry.value.name, entry.value.artist, entry.value.thumbnail, "${entry.value.count}회", Listening.durationLabel(entry.value.ms), accent = true)
            }
        }
        if (month.liked.isNotEmpty()) {
            item {
                SectionHeader(
                    "이번 달 좋아요",
                    subtitle = "${month.liked.size}곡"
                )
            }
            item {
                Column(Modifier.padding(horizontal = ScreenPad)) {
                    month.liked.take(6).forEach { track ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtImage(track.thumbnail, Modifier.size(42.dp), corner = 10.dp)
                            Spacer(Modifier.width(11.dp))
                            Column(Modifier.weight(1f)) {
                                Text(track.title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.artist, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2, maxLines = 1)
                            }
                        }
                    }
                    if (month.liked.size > 6) {
                        Text(
                            "외 ${month.liked.size - 6}곡",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2
                        )
                    }
                }
            }
        }
        if (month.newPlaylists.isNotEmpty()) {
            item {
                SectionHeader(
                    "이번 달 새 재생목록",
                    subtitle = "${month.newPlaylists.size}개"
                )
            }
            item {
                Column(Modifier.padding(horizontal = ScreenPad)) {
                    month.newPlaylists.take(5).forEach { playlist ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(VeloIcons.Queue, null, tint = Velo.Muted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                playlist.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                "${playlist.tracks.size}곡 · " + dayLabel(playlist.createdAt),
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2
                            )
                        }
                    }
                }
            }
        }

        if (month.firstEverListen != null) {
            item { SectionHeader("처음 알게 된 곡") }
            item {
                MonthHighlight(
                    label = "가장 처음 들은 곡",
                    title = month.firstEverListen.title,
                    artist = month.firstEverListen.artist,
                    when_ = fullDate(month.firstEverListen.startedAt),
                    thumbnail = month.firstEverListen.thumbnail
                )
            }
        }

        item { SectionHeader("최근 30일") }
        item { DayChart(stats) }

        item { SectionHeader("요일별") }
        item { WeekdayChart(stats) }

        item { SectionHeader("시간대별") }
        item { HourChart(stats) }
        item { TimeOfDayChart(stats) }

        if (stats.sources.isNotEmpty()) {
            item { SectionHeader("들어온 곳") }
            item { SourceChart(stats) }
        }

        if (stats.topArtists.isNotEmpty()) {
            item {
                SectionHeader("많이 들은 아티스트")
            }
            items(stats.topArtists, key = { "a-" + it.name }) { artist ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtImage(artist.thumbnail, Modifier.size(44.dp), corner = 22.dp, iconSize = 18.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(artist.name, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${artist.count}회", style = MaterialTheme.typography.bodyMedium, color = Velo.Muted)
                    }
                    Text(Listening.durationLabel(artist.ms), style = MaterialTheme.typography.labelLarge, color = Velo.AccentSoft)
                }
            }
        }

        if (stats.topTracks.isNotEmpty()) {
            item { SectionHeader("많이 들은 곡") }
            itemsIndexed(stats.topTracks.toList(), key = { i, _ -> "t-$i" }) { index, track ->
                TrackStatRow(
                    index + 1,
                    track.name,
                    track.artist,
                    track.thumbnail,
                    "${track.count}회",
                    Listening.durationLabel(track.ms)
                )
            }
        }

        if (stats.topAlbums.isNotEmpty()) {
            item { SectionHeader("많이 들은 앨범") }
            item {
                Column(Modifier.padding(horizontal = ScreenPad)) {
                    stats.topAlbums.take(5).forEach { album ->
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtImage(album.thumbnail, Modifier.size(42.dp), corner = 10.dp)
                            Spacer(Modifier.width(11.dp))
                            Text(
                                album.name,
                                style = MaterialTheme.typography.titleMedium,
                                color = Velo.Text,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                Listening.durationLabel(album.ms),
                                style = MaterialTheme.typography.labelMedium,
                                color = Velo.Muted2
                            )
                        }
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ScreenPad)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Velo.wash(0.06f))
                    .clickable(onClick = onOpenRecap)
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Moment 보기", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                }
                Text("열기", style = MaterialTheme.typography.labelLarge, color = Velo.AccentSoft)
            }
        }
    }

    if (calendarOpen) {
        MonthCalendarSheet(
            events = library.playEvents,
            selected = dayStart,
            onSelect = { dayStart = it },
            onDismiss = { calendarOpen = false }
        )
    }
}

@Composable
private fun TotalCard(stats: ListeningStats, rollKey: Any? = null) {
    // Every number on the card rolls up from zero, once per day chosen: the play count,
    // the minutes, the artist count and the streaks all arrive together (v2.2.0).
    val roll = rememberRollProgress(rollKey)
    val shownMs = CountUp.at(stats.totalMs, roll)
    val plays = CountUp.at(stats.plays.toLong(), roll)
    val tracks = CountUp.at(stats.trackCount.toLong(), roll)
    val artists = CountUp.at(stats.artistCount.toLong(), roll)
    val days = CountUp.at(stats.distinctDays.toLong(), roll)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(Velo.wash(0.10f), Velo.wash(0.035f))))
            .padding(18.dp)
    ) {
        Text("총 감상 시간", style = MaterialTheme.typography.labelLarge, color = Velo.Muted)
        Spacer(Modifier.height(4.dp))
        Text(
            Listening.durationLabel(shownMs),
            style = MaterialTheme.typography.displaySmall,
            color = Velo.Text,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "${plays}회 재생 · ${tracks}곡 · ${artists}명의 아티스트 · ${days}일",
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Muted
        )
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RollingMiniStat(stats.currentStreak.toLong(), "일", "연속 청취", roll, Modifier.weight(1f))
            RollingMiniStat(stats.longestStreak.toLong(), "일", "최장 연속", roll, Modifier.weight(1f))
            RollingMiniStat(
                (stats.completionRate * 100).toLong(), "%", "완청 비율", roll, Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            RollingMiniStat(stats.completedCount.toLong(), "", "완청", roll, Modifier.weight(1f))
            RollingMiniStat(stats.skippedCount.toLong(), "", "스킵", roll, Modifier.weight(1f))
            MiniStat(Listening.durationLabel(CountUp.at(stats.averageDailyMs, roll)), "하루 평균", Modifier.weight(1f))
        }
    }
}

/** A MiniStat whose number rolls up with the card's clock. */
@Composable
private fun RollingMiniStat(
    target: Long,
    suffix: String,
    label: String,
    roll: Float,
    modifier: Modifier = Modifier
) {
    MiniStat("${CountUp.at(target, roll)}$suffix", label, modifier)
}

@Composable
private fun MiniStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Velo.wash(0.05f))
            .padding(vertical = 9.dp, horizontal = 10.dp)
    ) {
        Text(value, style = MaterialTheme.typography.titleMedium, color = Velo.Text, fontWeight = FontWeight.Bold, maxLines = 1)
        Text(label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2, maxLines = 1)
    }
}

@Composable
private fun MonthCard(month: MonthDigest) {
    val roll = rememberRollProgress(month)
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .clip(RoundedCornerShape(22.dp))
            .background(Velo.Surface)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${CountUp.at(month.distinctTracks.toLong(), roll)}곡 · " +
                    "${CountUp.at(month.plays.toLong(), roll)}회 · " +
                    Listening.durationLabel(CountUp.at(month.totalMs, roll)),
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                modifier = Modifier.weight(1f)
            )
            Text(
                "${month.label}",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
        Spacer(Modifier.height(10.dp))
        MonthLine("처음 들은 곡", month.firstListen?.title, month.firstListen?.let { dayLabel(it.startedAt) }, month.firstListen?.thumbnail)
        Spacer(Modifier.height(6.dp))
        MonthLine("마지막 들은 곡", month.lastListen?.title, month.lastListen?.let { dayLabel(it.startedAt) }, month.lastListen?.thumbnail)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            MiniStat("${month.topTracks.firstOrNull()?.count ?: 0}회", "이번 달 최다", Modifier.weight(1f))
            MiniStat("${month.liked.size}", "이번 달 좋아요", Modifier.weight(1f))
            MiniStat("${month.newPlaylists.size}", "새 재생목록", Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "전체 ${month.allTracks}곡 · ${month.allPlays}회 · 좋아요 ${month.allLiked}곡 · 재생목록 ${month.allPlaylists}개",
            style = MaterialTheme.typography.labelSmallest(),
            color = Velo.Muted2
        )
    }
}

@Composable
private fun MonthLine(label: String, title: String?, whenText: String?, thumb: String?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        ArtImage(thumb, Modifier.size(38.dp), corner = 9.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            Text(
                title ?: "기록 없음",
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (whenText != null) {
            Text(whenText, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        }
    }
}

@Composable
private fun MonthHighlight(label: String, title: String, artist: String, when_: String, thumbnail: String?) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = ScreenPad)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(thumbnail, Modifier.size(52.dp), corner = 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, style = MaterialTheme.typography.labelMedium, color = Velo.Muted, maxLines = 1)
        }
        Text(when_, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
    }
}

@Composable
private fun TrackStatRow(
    rank: Int,
    title: String,
    artist: String,
    thumbnail: String?,
    count: String,
    duration: String,
    accent: Boolean = false
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "$rank",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Muted2,
            modifier = Modifier.width(24.dp)
        )
        ArtImage(thumbnail, Modifier.size(44.dp), corner = 10.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(artist, count).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.Muted,
                maxLines = 1
            )
        }
        Text(
            duration,
            style = MaterialTheme.typography.labelLarge,
            color = if (accent) Velo.AccentSoft else Velo.Muted
        )
    }
}

@Composable
private fun DayChart(stats: ListeningStats) {
    val days = stats.byDay.takeLast(30)
    if (days.isEmpty()) return
    val max = days.maxOfOrNull { it.ms }?.coerceAtLeast(1L) ?: 1L
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEach { day ->
            val height = (4 + 62 * (day.ms.toFloat() / max)).dp
            Box(
                Modifier
                    .weight(1f)
                    .height(height)
                    .clip(RoundedCornerShape(3.dp))
                    .background(
                        if (day.ms > 0) Velo.Accent.copy(alpha = 0.35f + 0.6f * (day.ms.toFloat() / max))
                        else Velo.wash(0.06f)
                    )
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = ScreenPad, end = ScreenPad, top = 5.dp)) {
        Text(days.first().label, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        Spacer(Modifier.weight(1f))
        Text("오늘", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
    }
}

@Composable
private fun WeekdayChart(stats: ListeningStats) {
    val max = stats.byWeekday.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        stats.byWeekday.forEachIndexed { index, ms ->
            val top = index == stats.topWeekday
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height((14 + 72 * (ms.toFloat() / max)).dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (top) Velo.Accent else Velo.wash(0.10f))
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    KoreanWeekdays[index].take(1),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (top) Velo.Text else Velo.Muted2
                )
            }
        }
    }
}

@Composable
private fun HourChart(stats: ListeningStats) {
    val max = stats.byHour.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        stats.byHour.forEachIndexed { hour, ms ->
            val top = hour == stats.topHourStart
            Box(
                Modifier
                    .weight(1f)
                    .height((6 + 64 * (ms.toFloat() / max)).dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (top) Velo.Teal else Velo.wash(if (ms > 0) 0.12f else 0.05f))
            )
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = ScreenPad, end = ScreenPad, top = 6.dp)) {
        Text("0시", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        Spacer(Modifier.weight(1f))
        Text("6시", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        Spacer(Modifier.weight(1f))
        Text("12시", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        Spacer(Modifier.weight(1f))
        Text("18시", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        Spacer(Modifier.weight(1f))
        Text("23시", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
    }
}

@Composable
private fun TimeOfDayChart(stats: ListeningStats) {
    val total = stats.byTimeOfDay.sum().coerceAtLeast(1L)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = ScreenPad, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        stats.byTimeOfDay.forEachIndexed { index, ms ->
            val share = ms.toFloat() / total
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (index == stats.topTimeOfDay) Velo.Accent.copy(alpha = 0.16f) else Velo.wash(0.05f))
                    .padding(vertical = 12.dp, horizontal = 10.dp)
            ) {
                Text(
                    TimeOfDayLabels[index],
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "${(share * 100).toInt()}%",
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 18.sp),
                    color = Velo.Text,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(6.dp))
                Box(
                    Modifier.fillMaxWidth().height(3.dp).clip(CircleShape).background(Velo.wash(0.10f))
                ) {
                    Box(
                        Modifier.fillMaxWidth(share).height(3.dp).clip(CircleShape).background(Velo.Accent)
                    )
                }
            }
        }
    }
}

@Composable
private fun SourceChart(stats: ListeningStats) {
    val total = stats.sources.sumOf { it.ms }.coerceAtLeast(1L)
    Column(Modifier.padding(horizontal = ScreenPad)) {
        stats.sources.take(6).forEach { source ->
            val share = source.ms.toFloat() / total
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 5.dp)) {
                Text(
                    source.source.label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = Velo.Text,
                    modifier = Modifier.width(78.dp),
                    maxLines = 1
                )
                Box(
                    Modifier.weight(1f).height(7.dp).clip(CircleShape).background(Velo.wash(0.08f))
                ) {
                    Box(
                        Modifier.fillMaxWidth(share).height(7.dp).clip(CircleShape)
                            .background(Brush.horizontalGradient(listOf(Velo.Accent, Velo.Teal)))
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    "${(share * 100).toInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    modifier = Modifier.width(36.dp)
                )
            }
        }
    }
}

// Two formatters for the whole screen: a `SimpleDateFormat` built per row was a new
// pattern compile on every frame of a scroll (v2.13.0). The screen only formats on the
// main thread, so one instance each is safe.
private val dayFormat = SimpleDateFormat("M월 d일", Locale.KOREA)
private val fullDateFormat = SimpleDateFormat("yyyy년 M월 d일", Locale.KOREA)

private fun dayLabel(at: Long): String = dayFormat.format(Date(at))

private fun fullDate(at: Long): String = fullDateFormat.format(Date(at))

/** The tiny label style used inside a card, kept here so the screen reads as one. */
@Composable
private fun androidx.compose.material3.Typography.labelSmallest() =
    MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp)

// ---------------------------------------------------------------------------
// Dates
// ---------------------------------------------------------------------------

/** Start of the day that holds [at], in the device's own timezone. */
private fun dayStartOf(at: Long): Long {
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = at
    c.set(java.util.Calendar.HOUR_OF_DAY, 0)
    c.set(java.util.Calendar.MINUTE, 0)
    c.set(java.util.Calendar.SECOND, 0)
    c.set(java.util.Calendar.MILLISECOND, 0)
    return c.timeInMillis
}

private fun dayLabel(start: Long, today: Long): String {
    if (start == today) return "오늘"
    if (start == today - 24L * 60 * 60 * 1000) return "어제"
    val c = java.util.Calendar.getInstance()
    c.timeInMillis = start
    val week = listOf("일", "월", "화", "수", "목", "금", "토")
    return "${c.get(java.util.Calendar.MONTH) + 1}/${c.get(java.util.Calendar.DAY_OF_MONTH)} " +
        "(${week[c.get(java.util.Calendar.DAY_OF_WEEK) - 1]})"
}

/**
 * The listening dashboard's own date row, in the shape of Samsung's Digital Wellbeing: a
 * wide pill per recent day and a key into a month calendar, so a single day or the whole
 * period can be read the same way.
 */
@Composable
private fun DateStrip(
    selected: Long?,
    events: List<com.velomusic.app.data.PlayEvent>,
    onSelect: (Long?) -> Unit,
    onCalendar: () -> Unit
) {
    val today = remember { dayStartOf(System.currentTimeMillis()) }
    val days = remember(today) { (0..6).map { today - it * 24L * 60 * 60 * 1000L } }
    val listened = remember(events) { events.mapTo(HashSet()) { dayStartOf(it.startedAt) } }

    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = ScreenPad, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        DayChip("전체", selected == null) { onSelect(null) }
        days.forEach { day ->
            val has = day in listened
            DayChip(dayLabel(day, today), selected == day, dim = !has) {
                onSelect(if (selected == day) null else day)
            }
        }
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(Velo.Surface)
                .border(0.8.dp, Velo.Line, CircleShape)
                .clickable(onClick = onCalendar),
            contentAlignment = Alignment.Center
        ) {
            Icon(VeloIcons.Calendar, "월간 캘린더", tint = Velo.Text, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun DayChip(label: String, selected: Boolean, dim: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(if (selected) Velo.Text else Velo.Surface)
            .border(0.8.dp, if (selected) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 15.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = when {
                selected -> Velo.Bg
                dim -> Velo.Muted2
                else -> Velo.Text
            },
            maxLines = 1
        )
    }
}

/** A month at a glance: days with listens are filled, and a tap scopes the page to it. */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun MonthCalendarSheet(
    events: List<com.velomusic.app.data.PlayEvent>,
    selected: Long?,
    onSelect: (Long?) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val today = remember { dayStartOf(System.currentTimeMillis()) }
    val calendar = remember { java.util.Calendar.getInstance().apply { timeInMillis = today } }
    val month = calendar.get(java.util.Calendar.MONTH)
    val year = calendar.get(java.util.Calendar.YEAR)
    val first = remember(year, month) {
        java.util.Calendar.getInstance().apply {
            set(year, month, 1, 0, 0, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
    }
    val startOffset = remember(first) {
        val c = java.util.Calendar.getInstance().apply { timeInMillis = first }
        (c.get(java.util.Calendar.DAY_OF_WEEK) + 5) % 7
    }
    val daysInMonth = remember(year, month) {
        java.util.Calendar.getInstance().apply { set(year, month, 1) }
            .getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
    }
    val listened = remember(events) { events.mapTo(HashSet()) { dayStartOf(it.startedAt) } }
    val monthName = "${year}년 ${month + 1}월"

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 26.dp)) {
            Text(monthName, style = MaterialTheme.typography.titleLarge, color = Velo.Text)
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()) {
                listOf("월", "화", "수", "목", "금", "토", "일").forEach { label ->
                    Text(
                        label,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            val cells = startOffset + daysInMonth
            val rows = (cells + 6) / 7
            for (r in 0 until rows) {
                Row(Modifier.fillMaxWidth()) {
                    for (c in 0 until 7) {
                        val index = r * 7 + c
                        val dayNumber = index - startOffset + 1
                        if (dayNumber in 1..daysInMonth) {
                            val start = remember(first, dayNumber) { first + (dayNumber - 1) * 24L * 60 * 60 * 1000L }
                            val isToday = start == today
                            val isSelected = selected == start
                            val has = start in listened
                            Box(
                                Modifier
                                    .weight(1f)
                                    .padding(3.dp)
                                    .height(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        when {
                                            isSelected -> Velo.Text
                                            has -> Velo.Accent.copy(alpha = 0.16f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        0.8.dp,
                                        if (isToday) Velo.Text else Color.Transparent,
                                        CircleShape
                                    )
                                    .clickable {
                                        onSelect(start)
                                        onDismiss()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "$dayNumber",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = when {
                                        isSelected -> Velo.Bg
                                        has -> Velo.Text
                                        else -> Velo.Muted2
                                    }
                                )
                            }
                        } else {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            DayChip(if (selected == null) "전체 보기" else "전체 기간으로", selected == null) {
                onSelect(null)
                onDismiss()
            }
        }
    }
}
