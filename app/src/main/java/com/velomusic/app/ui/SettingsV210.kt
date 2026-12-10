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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.HomeBanner
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * The settings screen's eight categories, in the order the page draws them.
 *
 * The list is the page's own table of contents: the header of each block is written from
 * here, so a category cannot be added to the page without naming it here, and the test can
 * read how many the page holds (v2.1.0).
 */
object SettingsSpec {
    val categories: List<String> = listOf(
        "계정",
        "재생",
        "음질 · 오디오",
        "가사",
        "화면 · 모션",
        "검색 · 차트",
        "홈 · 추천",
        "데이터 · 정보"
    )
}

/**
 * One category's header: a short accent rule, the name, and a hairline running to the edge.
 *
 * v2.0.1 wrote the name as a quiet label above the cards and left the gap between
 * categories to the cards' own margins, so eight subjects read as one long page. The rule
 * and the line make each block start visibly, and the extra air above it separates the
 * cards of one category from the cards of the next (v2.1.0).
 */
@Composable
fun SettingsCategoryHeader(
    title: String,
    modifier: Modifier = Modifier,
    expanded: Boolean = true,
    onClick: (() -> Unit)? = null
) {
    Column(
        modifier
            .padding(start = 6.dp, top = 26.dp, bottom = 10.dp)
            .then(
                if (onClick != null) Modifier
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
                    .clickable(onClick = onClick)
                else Modifier
            )
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(width = 3.dp, height = 13.dp)
                    .clip(CircleShape)
                    .background(Velo.Text.copy(alpha = 0.82f))
            )
            Spacer(Modifier.width(9.dp))
            Text(
                title,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 12.sp,
                    letterSpacing = 1.1.sp
                ),
                color = Velo.Text.copy(alpha = 0.82f),
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .weight(1f)
                    .height(0.8.dp)
                    .background(Velo.Line.copy(alpha = 0.8f))
            )
            Spacer(Modifier.width(6.dp))
            // The category opens and closes under a tap (v2.7.0); the line above stays, so
            // a closed subject still reads as one line of the page.
            if (onClick != null) {
                Icon(
                    if (expanded) VeloIcons.ChevronUp else VeloIcons.ChevronDown,
                    contentDescription = if (expanded) "접기" else "펼치기",
                    tint = Velo.Muted2,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * 홈 배너: what the home's big banner may show.
 *
 * Four kinds are offered - the day's mix, the listener's own playlists, this month's
 * numbers and the curated playlists - and the banner draws the ones switched on, in this
 * order, up to six cards. Everything off is a banner that is not drawn at all, which is a
 * choice the store keeps apart from a fresh install (v2.1.0).
 */
@Composable
fun HomeBannerSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val on by settings.homeBannerIds.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text("홈 배너", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            "홈 맨 위 배너에 띄울 카드를 고릅니다. 켜 둔 순서대로 보이고, 최대 6장까지 보여 줍니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 3
        )
        Spacer(Modifier.height(6.dp))
        HomeBanner.choices.forEach { choice ->
            val checked = choice.id in on
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { settings.setHomeBanner(choice.id, !checked) }
                    .padding(horizontal = 2.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        choice.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 14.sp,
                        color = Velo.Text
                    )
                    Text(
                        choice.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = Velo.Muted2,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(12.dp))
                Box(
                    Modifier
                        .width(48.dp)
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(if (checked) Velo.Text else Velo.Surface3)
                ) {
                    Box(
                        Modifier
                            .padding(3.dp)
                            .offset(x = if (checked) 20.dp else 0.dp)
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(if (checked) Velo.Bg else Velo.Muted2)
                    )
                }
            }
        }
        if (on.isEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                "모두 꺼 두었습니다. 배너 없이 홈이 열립니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "기본값으로",
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Text,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .border(0.8.dp, Velo.Line, CircleShape)
                    .clickable { settings.setHomeBannerDefault() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }
        Spacer(Modifier.height(14.dp))
        HomeBannerAutoSection()
    }
}

/**
 * 배너 자동 넘김: whether the banner turns by itself, and how long each card stays (v2.11.0).
 *
 * Thirty seconds is the default the listener asked for. The seconds are chosen from a short
 * row of chips - ten, twenty, thirty, one minute, two - instead of a slider, so the value is
 * always one the banner can honour and one tap away; the same range is clamped in the store.
 */
@Composable
private fun HomeBannerAutoSection() {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val auto by settings.bannerAuto.collectAsStateWithLifecycle()
    val seconds by settings.bannerAutoSec.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable { settings.setBannerAuto(!auto) }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "자동 넘김",
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 14.sp,
                    color = Velo.Text
                )
                Text(
                    if (auto) {
                        "배너가 ${seconds}초마다 다음 카드로 넘어갑니다."
                    } else {
                        "배너는 손으로 넘길 때만 움직입니다."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier
                    .width(48.dp)
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(if (auto) Velo.Text else Velo.Surface3)
            ) {
                Box(
                    Modifier
                        .padding(3.dp)
                        .offset(x = if (auto) 20.dp else 0.dp)
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(if (auto) Velo.Bg else Velo.Muted2)
                )
            }
        }
        if (auto) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                AutoSecondsChips.forEach { value ->
                    val on = seconds == value
                    Text(
                        if (value >= 60) "${value / 60}분" else "${value}초",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (on) Velo.Bg else Velo.Muted,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (on) Velo.Text else Velo.Surface)
                            .border(0.8.dp, if (on) Velo.Text else Velo.Line, CircleShape)
                            .clickable { settings.setBannerAutoSec(value) }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    )
                }
            }
        }
    }
}

/** The seconds the banner offers, all inside [HomeBanner.AUTO_MIN_SEC]..[HomeBanner.AUTO_MAX_SEC]. */
private val AutoSecondsChips = listOf(10, 20, 30, 60, 120)
