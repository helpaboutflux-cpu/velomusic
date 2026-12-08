package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.UiState
import com.velomusic.app.data.MoodPages
import com.velomusic.app.net.MoodArt
import com.velomusic.app.ui.theme.Velo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/**
 * Every mood of the 탐색 tab, behind its "모두 보기".
 *
 * The tab itself shows four small cards; this page is the whole shelf, with a search prompt
 * and the keywords the catalogue answers for, so a listener who does not yet know what to
 * type can still walk into a mood (v2.5.0).
 */
@Composable
fun MoodAllScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onOpenMood: (String) -> Unit,
    onSearch: (String) -> Unit
) {
    val home by vm.home.collectAsStateWithLifecycle()
    val sections = (home as? UiState.Ready)?.data.orEmpty()
    val fallback = remember(home) {
        (sections.flatMap { it.cards }.mapNotNull { it.thumbnail } +
            sections.flatMap { it.tracks }.mapNotNull { it.thumbnail }).distinct()
    }
    val arts by androidx.compose.runtime.produceState<Map<String, String>>(emptyMap(), home) {
        val found = HashMap<String, String>()
        MoodPages.all.forEach { page -> MoodArt.cached(page.query)?.let { found[page.key] = it } }
        value = HashMap(found)
        kotlinx.coroutines.coroutineScope {
            MoodPages.all.map { page ->
                async(Dispatchers.IO) { page.key to MoodArt.resolve(page.query) }
            }.forEach { job ->
                val (key, art) = job.await()
                if (art != null) {
                    found[key] = art
                    value = HashMap(found)
                }
            }
        }
    }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)
    BoxWithConstraints(Modifier.fillMaxSize().background(Velo.Bg)) {
        val pad = MagazineSpec.pad(maxWidth.value)
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(bottom = NavStackInset)
        ) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 16.dp, top = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(Velo.Surface)
                            .border(0.8.dp, Velo.Line, CircleShape)
                            .clickable(onClick = onBack),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.Back, "뒤로", tint = Velo.Text, modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Text("분위기", style = MaterialTheme.typography.headlineLarge, color = Velo.Text)
                        Text(
                            "지금의 기분으로 고르는 음악",
                            style = MaterialTheme.typography.labelMedium,
                            color = Velo.Muted2
                        )
                    }
                }
            }

            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad.dp, vertical = 10.dp)
                        .clip(CircleShape)
                        .background(Velo.Surface)
                        .border(0.8.dp, Velo.Line, CircleShape)
                        .clickable { onSearch("") }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(VeloIcons.Search, null, tint = Velo.Muted2, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "분위기를 검색해 보세요",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Velo.Muted2
                    )
                }
            }

            items(MoodPages.all.chunked(2)) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    row.forEach { mood ->
                        val index = MoodPages.all.indexOf(mood)
                        MoodBigCard(
                            label = mood.label,
                            blurb = mood.blurb,
                            art = arts[mood.key]
                                ?: fallback.getOrNull(index % fallback.size.coerceAtLeast(1)),
                            modifier = Modifier.weight(1f)
                        ) { onOpenMood(mood.key) }
                    }
                    if (row.size == 1) Spacer(Modifier.weight(1f))
                }
            }

            item { SectionBar("키워드") }
            items(KeywordWords.chunked(3)) { row ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = pad.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { word ->
                        Box(
                            Modifier
                                .weight(1f)
                                .height(38.dp)
                                .clip(CircleShape)
                                .background(Velo.Surface)
                                .border(0.8.dp, Velo.Line, CircleShape)
                                .clickable { onSearch(word) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                word,
                                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                color = Velo.Text,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/** The words the mood shelf answers for, one row of chips each. */
private val KeywordWords = listOf(
    "크리스마스", "카페", "밤 드라이브", "비 오는 날", "운동", "공부",
    "잔잔한", "신나는", "이별", "첫사랑", "여름", "겨울"
)

@Composable
private fun MoodBigCard(
    label: String,
    blurb: String,
    art: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(132.dp)
            .pressScale(onClick = onClick, scale = 0.98f)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface2)
    ) {
        ArtImage(art, Modifier.fillMaxSize(), corner = 18.dp, iconSize = 26.dp)
        Box(Modifier.fillMaxSize().background(moodScrim()))
        Column(
            Modifier
                .align(Alignment.BottomStart)
                .padding(start = 13.dp, end = 10.dp, bottom = 12.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 16.sp),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                blurb,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
