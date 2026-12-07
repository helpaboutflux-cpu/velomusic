package com.velomusic.app.ui

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.SearchMode
import com.velomusic.app.UiState
import com.velomusic.app.data.ChannelCard
import com.velomusic.app.data.MoodPages
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.SearchResults
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.MoodArt
import com.velomusic.app.net.YouTubeSource
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.util.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async

/** Bumped when the search key is tapped again while search is already open. */
object SearchFocus {
    private var _signal by mutableIntStateOf(0)
    val signal: Int get() = _signal

    fun bump() {
        _signal += 1
    }
}


/**
 * Search in the magazine style: the huge title, an outlined white search bar, the two-column
 * browse cards, the numbered popular terms and the recommended tracks as one white card.
 */
@Composable
fun SearchScreen(
    vm: MainViewModel,
    onPlayMusic: (List<Track>, Int) -> Unit,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onOpenChannel: (ChannelCard) -> Unit,
    onOpenPlaylist: (PlaylistCard) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    /** Opens the dedicated page a mood card stands for. */
    onOpenMood: (String) -> Unit = {}
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val musicSearch by vm.musicSearch.collectAsStateWithLifecycle()
    val searchNotice by vm.searchNotice.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val ytFilter by vm.ytFilter.collectAsStateWithLifecycle()
    val state by vm.search.collectAsStateWithLifecycle()
    val lyricResultResult by vm.lyricsResult.collectAsStateWithLifecycle()
    val lyricResult = lyricResultResult
    // A song tapped in the results is the end of the search. The keyboard goes down with
    // it - the field keeps its words, only the focus and the keys leave - so the player
    // opens on the whole screen instead of the top half of one, and the first frame of the
    // song is not pushed around by an IME still sliding away. Videos get the same.
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val playMusic: (List<Track>, Int) -> Unit = { list, index ->
        keyboard?.hide()
        focus.clearFocus()
        onPlayMusic(list, index)
    }
    val playVideo: (List<Track>, Int) -> Unit = { list, index ->
        keyboard?.hide()
        focus.clearFocus()
        onPlayVideo(list, index)
    }
    val home by vm.home.collectAsStateWithLifecycle()
    val player by PlaybackManager.state.collectAsStateWithLifecycle()

    val sections = (home as? UiState.Ready)?.data.orEmpty()
    val fallbackMoodArt = remember(home) {
        val cards = sections.flatMap { it.cards }.mapNotNull { it.thumbnail }
        val tracks = sections.flatMap { it.tracks }.mapNotNull { it.thumbnail }
        (cards + tracks).distinct()
    }
    // A real cover per mood, asked of the catalogue for the mood's own words. The cards
    // show the home's art for the first frame and settle on the matching cover when it
    // arrives (v2.2.0).
    val moodArts by androidx.compose.runtime.produceState<Map<String, String>>(
        initialValue = emptyMap(),
        home
    ) {
        val pages = MoodPages.all
        val found = HashMap<String, String>()
        pages.forEach { page -> MoodArt.cached(page.query)?.let { found[page.key] = it } }
        value = found
        kotlinx.coroutines.coroutineScope {
            val jobs = pages.map { page ->
                async(Dispatchers.IO) {
                    page.key to MoodArt.resolve(page.query)
                }
            }
            jobs.forEach { job ->
                val pair = job.await()
                if (pair.second != null) {
                    found[pair.first] = pair.second!!
                    value = HashMap(found)
                }
            }
        }
    }
    val hotTracks = sections.firstOrNull { it.tracks.isNotEmpty() }?.tracks.orEmpty().distinctBy { it.id }
    val chartTerms by vm.popularTerms.collectAsStateWithLifecycle()
    // 인기 검색어 is the chart's own words: the artists of the rows that are actually
    // charting, then the song names, read from the same source the chart uses. Before the
    // chart answers (or when it could not), the artists of today's shelf stand in.
    val terms = remember(chartTerms, hotTracks) {
        if (chartTerms.isNotEmpty()) chartTerms.take(6)
        else hotTracks.map { it.artist }.filter { it.isNotBlank() }.distinct().take(6)
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    TrackTopBlur(listState)
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!heard.isNullOrBlank()) {
            vm.onQueryChange(heard)
            vm.submitSearch()
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = MagazineSpec.pad(maxWidth.value)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            item { MagazineTitle(title = "검색") }

            item {
                MagazineSearchBar(
                    value = query,
                    placeholder = when (mode) {
                        SearchMode.MUSIC -> "아티스트, 노래, 앨범, 플레이리스트 검색"
                        SearchMode.LYRICS -> "기억나는 가사 한 줄로 찾기"
                        else -> "영상, 채널, 쇼츠 검색"
                    },
                    onValueChange = vm::onQueryChange,
                    onSubmit = vm::submitSearch,
                    onClear = { vm.onQueryChange("") },
                    modifier = Modifier.padding(horizontal = pad.dp, vertical = 6.dp),
                    onVoice = if (mode == SearchMode.LYRICS) {
                        {
                            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "가사를 말해 주세요")
                            }
                            runCatching { voiceLauncher.launch(intent) }
                        }
                    } else null,
                    focusSignal = SearchFocus.signal
                )
            }

            item {
                Row(
                    Modifier.padding(horizontal = pad.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ModeChip("음악", mode == SearchMode.MUSIC) { vm.setMode(SearchMode.MUSIC) }
                    ModeChip("유튜브", mode == SearchMode.YOUTUBE) { vm.setMode(SearchMode.YOUTUBE) }
                    ModeChip("가사", mode == SearchMode.LYRICS) { vm.setMode(SearchMode.LYRICS) }
                    if (mode == SearchMode.MUSIC) {
                        Spacer(Modifier.weight(1f))
                        Text(
                            musicSearch.label,
                            style = MaterialTheme.typography.labelMedium,
                            color = Velo.Muted2,
                            maxLines = 1,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onOpenSettings)
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (searchNotice != null) {
                item {
                    Box(Modifier.padding(horizontal = pad.dp, vertical = 4.dp)) {
                        NoticeBar(searchNotice.orEmpty()) { vm.dismissSearchNotice() }
                    }
                }
            }

            if (mode == SearchMode.YOUTUBE) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = pad.dp, end = pad.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        YouTubeSource.Filter.entries.forEach { option ->
                            ModeChip(option.label, option == ytFilter) { vm.setYtFilter(option) }
                        }
                    }
                }
            }

            if (mode == SearchMode.LYRICS) {
                when (val lyricState = lyricResult) {
                    UiState.Idle -> item {
                        EmptyBox(
                            icon = VeloIcons.Mic,
                            title = "가사로 찾기",
                            body = "가사 한 줄을 입력하거나 마이크로 말해 보세요."
                        )
                    }
                    UiState.Loading -> item { LoadingBox() }
                    is UiState.Failed -> item { ErrorBox(lyricState.message) }
                    is UiState.Ready -> {
                        item { CountLabel("가사 검색 결과") }
                        items(lyricState.data, key = { "ly-" + it.track.id + it.title }) { hit ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = pad.dp, vertical = 3.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { playMusic(listOf(hit.track), 0) }
                                    .padding(horizontal = 10.dp, vertical = 9.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    ArtImage(hit.thumbnail, Modifier.size(48.dp), corner = 10.dp)
                                    Spacer(Modifier.width(11.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            hit.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontSize = 14.5.sp,
                                            color = Velo.Text,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            hit.artist,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Velo.Muted2,
                                            maxLines = 1
                                        )
                                    }
                                    Text(hit.source, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
                                }
                                if (hit.excerpt.isNotBlank()) {
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        hit.excerpt,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Velo.Muted,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            } else when (val s = state) {
                UiState.Idle -> {
                    if (fallbackMoodArt.isNotEmpty() || MoodPages.all.isNotEmpty()) {
                        item { SectionBar("둘러보기 & 분위기") }
                        items(MoodPages.all.chunked(2)) { row ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = pad.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEach { mood ->
                                    val index = MoodPages.all.indexOf(mood)
                                    MoodImageCard(
                                        mood = mood,
                                        art = moodArts[mood.key]
                                            ?: fallbackMoodArt.getOrNull(index % fallbackMoodArt.size.coerceAtLeast(1)),
                                        modifier = Modifier.weight(1f),
                                        onClick = { onOpenMood(mood.key) }
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    if (terms.isNotEmpty()) {
                        item { SectionBar("인기 검색어") }
                        items(terms.chunked(2)) { row ->
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = pad.dp, vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                row.forEachIndexed { i, term ->
                                    val rank = terms.indexOf(term) + 1
                                    NumberedSearchPill(
                                        index = rank,
                                        text = term,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            vm.onQueryChange(term)
                                            vm.submitSearch()
                                        }
                                    )
                                }
                                if (row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    }

                    if (hotTracks.isNotEmpty()) {
                        item {
                            SectionBar(
                                "추천 트랙",
                                action = "전체 재생",
                                onAction = { playMusic(hotTracks, 0) }
                            )
                        }
                        item {
                            Box(Modifier.padding(horizontal = pad.dp)) {
                                CardGroup {
                                    hotTracks.take(5).forEachIndexed { index, track ->
                                        CardSongRow(
                                            track = track,
                                            current = track.id == player.current?.id,
                                            playing = player.playing,
                                            onClick = {
                                                playMusic(
                                                    hotTracks,
                                                    hotTracks.indexOf(track).coerceAtLeast(0)
                                                )
                                            },
                                            onPlay = {
                                                playMusic(
                                                    hotTracks,
                                                    hotTracks.indexOf(track).coerceAtLeast(0)
                                                )
                                            },
                                            onMore = { onTrackMore(track) },
                                            showDivider = index != 4 && index != hotTracks.take(5).lastIndex
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (fallbackMoodArt.isEmpty() && hotTracks.isEmpty()) {
                        item {
                            EmptyBox(
                                icon = VeloIcons.Mic,
                                title = "음악과 영상을 한 번에",
                                body = "유튜브 뮤직의 곡과 유튜브 영상을 같은 앱에서 검색하고 재생합니다."
                            )
                        }
                    }
                }

                UiState.Loading -> item { LoadingBox() }

                is UiState.Failed -> item { ErrorBox(s.message, onRetry = { vm.retrySearch() }) }

                is UiState.Ready -> {
                    val payload = s.data
                    if (mode == SearchMode.MUSIC) {
                        // Artists first: a search is often for a name, and the singer's
                        // page is the fastest way to everything they have.
                        if (payload.artists.isNotEmpty()) {
                            item { CountLabel("아티스트") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(18.dp)
                                ) {
                                    items(payload.artists, key = { "ar-" + it.id }) { artist ->
                                        Column(
                                            Modifier
                                                .width(84.dp)
                                                .pressScale(onClick = { onOpenArtist(artist.name) }),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            ArtImage(
                                                artist.thumbnail,
                                                Modifier.size(76.dp),
                                                corner = 38.dp,
                                                iconSize = 26.dp
                                            )
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                artist.name,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontSize = 13.sp,
                                                color = Velo.Text,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                "아티스트",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Velo.Muted2,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        if (payload.playlists.isNotEmpty()) {
                            // Playlists other people made: a mood, a decade or a whole
                            // artist in one tap, opening like any playlist of the app.
                            item { SectionBar("다른 사람이 만든 플레이리스트") }
                            item {
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = pad.dp),
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    items(payload.playlists.take(10), key = { "pl-" + it.url }) { card ->
                                        Column(
                                            Modifier
                                                .width(146.dp)
                                                .pressScale(onClick = { onOpenPlaylist(card) })
                                        ) {
                                            ArtImage(card.thumbnail, Modifier.size(146.dp), corner = 16.dp, iconSize = 34.dp)
                                            Spacer(Modifier.height(8.dp))
                                            Text(
                                                card.title,
                                                style = MaterialTheme.typography.titleMedium,
                                                fontSize = 13.5.sp,
                                                color = Velo.Text,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                listOfNotNull(
                                                    card.uploader?.takeIf { it.isNotBlank() },
                                                    if (card.streamCount > 0) "${card.streamCount}곡" else null
                                                ).joinToString(" · "),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Velo.Muted2,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item { CountLabel("곡 ${payload.music.size}개") }
                        val tracks = payload.music.distinctBy { it.id }
                        item {
                            Box(Modifier.padding(horizontal = pad.dp)) {
                                CardGroup {
                                    tracks.forEachIndexed { index, track ->
                                        CardSongRow(
                                            track = track,
                                            subtitle = listOfNotNull(
                                                track.artist.takeIf { it.isNotBlank() },
                                                if (track.needsMatch) "음원 찾는 중" else null
                                            ).joinToString(" · "),
                                            current = track.id == player.current?.id,
                                            playing = player.playing,
                                            onClick = {
                                                playMusic(
                                                    payload.music,
                                                    payload.music.indexOf(track).coerceAtLeast(0)
                                                )
                                            },
                                            onPlay = {
                                                playMusic(
                                                    payload.music,
                                                    payload.music.indexOf(track).coerceAtLeast(0)
                                                )
                                            },
                                            onMore = { onTrackMore(track) },
                                            showDivider = index != tracks.lastIndex
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        youtubeResults(
                            results = payload.youtube,
                            filter = ytFilter,
                            currentId = player.current?.id,
                            playing = player.playing,
                            onPlayVideo = playVideo,
                            onOpenChannel = onOpenChannel,
                            onOpenPlaylist = onOpenPlaylist,
                            onTrackMore = onTrackMore
                        )
                    }
                }
            }
        }
    }
}

/** The last focus request already answered, so a return to the tab does not reopen the keys. */
private var lastHandledFocus = 0

/** The white search field: an outline and the magnifier on the left. */
@Composable
private fun MagazineSearchBar(
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    /** A mic key, shown while searching by a line of lyrics. */
    onVoice: (() -> Unit)? = null,
    focusSignal: Int = 0
) {
    val shape = CircleShape
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // The tab's second tap asks for the keys through a counter. The counter keeps its last
    // value, so coming back to the tab from another one re-ran this effect with the same
    // number and the keyboard opened on its own (v2.0.1). Only a new number is an ask.
    LaunchedEffect(focusSignal) {
        if (focusSignal > lastHandledFocus) {
            lastHandledFocus = focusSignal
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
        cursorBrush = SolidColor(Velo.Text),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        modifier = modifier.fillMaxWidth().focusRequester(focus),
        decorationBox = { innerTextField ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 54.dp)
                    .clip(shape)
                    .background(Velo.Surface)
                    .border(0.8.dp, Velo.Line, shape)
                    .padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Search, null, tint = Velo.Text, modifier = Modifier.size(19.dp))
                Spacer(Modifier.width(11.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            placeholder,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Velo.Muted2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    IconAction(VeloIcons.Close, "지우기", onClear, size = 16.dp, tint = Velo.Muted)
                }
                if (onVoice != null) {
                    Spacer(Modifier.width(4.dp))
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (value.isEmpty()) Velo.Text else Velo.Surface2)
                            .clickable(onClick = onVoice),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            VeloIcons.Mic,
                            contentDescription = "가사 말해서 찾기",
                            tint = if (value.isEmpty()) Velo.Bg else Velo.Text,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }
    )
}

@Composable
private fun ModeChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .height(34.dp)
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
            color = if (selected) Velo.Bg else Velo.Muted,
            maxLines = 1
        )
    }
}

/** A browse card with a real artwork behind the words, as the reference prints them. */
@Composable
private fun MoodImageCard(
    mood: MoodPages.Page,
    art: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(112.dp)
            .pressScale(onClick = onClick, scale = 0.98f)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface2)
    ) {
        ArtImage(art, Modifier.fillMaxSize(), corner = 18.dp, iconSize = 26.dp)
        Box(Modifier.fillMaxSize().background(moodScrim()))
        Column(
            Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, end = 10.dp, top = 12.dp)
        ) {
            Text(
                mood.label,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 16.sp),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                mood.blurb,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.youtubeResults(
    results: SearchResults,
    filter: YouTubeSource.Filter,
    currentId: String?,
    playing: Boolean,
    onPlayVideo: (List<Track>, Int) -> Unit,
    onOpenChannel: (ChannelCard) -> Unit,
    onOpenPlaylist: (PlaylistCard) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val shorts = results.videos.filter { it.kind == TrackKind.SHORT }
    val videos = results.videos.filter { it.kind != TrackKind.SHORT }
    val showVideos = filter == YouTubeSource.Filter.ALL || filter == YouTubeSource.Filter.VIDEOS
    val showShorts = filter == YouTubeSource.Filter.ALL || filter == YouTubeSource.Filter.SHORTS
    val showChannels = filter == YouTubeSource.Filter.ALL || filter == YouTubeSource.Filter.CHANNELS
    val showPlaylists = filter == YouTubeSource.Filter.ALL || filter == YouTubeSource.Filter.PLAYLISTS

    if (showVideos && videos.isNotEmpty()) {
        if (filter == YouTubeSource.Filter.ALL) item { CountLabel("영상 ${videos.size}개") }
        items(videos.distinctBy { it.id }, key = { it.id }) { track ->
            Box(Modifier.padding(horizontal = ScreenPad, vertical = 4.dp)) {
                VideoCard(
                    track = track,
                    onClick = { onPlayVideo(videos, videos.indexOf(track).coerceAtLeast(0)) },
                    onMore = { onTrackMore(track) }
                )
            }
        }
    }

    if (showShorts && shorts.isNotEmpty()) {
        item { SectionBar(if (shorts.size == 1) "쇼츠" else "쇼츠 ${shorts.size}개") }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = ScreenPad),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(shorts, key = { it.id }) { track ->
                    Column(
                        Modifier
                            .width(128.dp)
                            .pressScale(onClick = {
                                onPlayVideo(shorts, shorts.indexOf(track).coerceAtLeast(0))
                            })
                    ) {
                        Box {
                            ArtImage(track.thumbnail, Modifier.size(128.dp, 178.dp), corner = 16.dp)
                            if (track.durationSec > 0) {
                                Text(
                                    formatDuration(track.durationSec),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(6.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color(0xAA000000))
                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(
                            track.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.Text,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            track.artist,
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.Muted2,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }

    if (showChannels && results.channels.isNotEmpty()) {
        if (filter == YouTubeSource.Filter.ALL) item { SectionBar("채널") }
        items(results.channels, key = { it.url }) { channel ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressScale(onClick = { onOpenChannel(channel) }, scale = 0.988f)
                    .padding(horizontal = ScreenPad, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(channel.thumbnail, Modifier.size(46.dp), corner = 23.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        channel.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val subs = channel.subscribersText
                        ?: if (channel.subscribers > 0) {
                            com.velomusic.app.net.YouTubeSource.formatCount(channel.subscribers) + " 구독자"
                        } else null
                    if (subs != null) {
                        Text(subs, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted2)
                    }
                }
                Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(18.dp))
            }
        }
    }

    if (showPlaylists && results.playlists.isNotEmpty()) {
        if (filter == YouTubeSource.Filter.ALL) item { SectionBar("재생목록") }
        items(results.playlists, key = { it.url }) { playlist ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .pressScale(onClick = { onOpenPlaylist(playlist) }, scale = 0.988f)
                    .padding(horizontal = ScreenPad, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(playlist.thumbnail, Modifier.size(52.dp), corner = 12.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        playlist.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Velo.Text,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sub = listOfNotNull(
                        playlist.uploader,
                        if (playlist.streamCount > 0) "${playlist.streamCount}곡" else null
                    ).joinToString(" · ")
                    if (sub.isNotEmpty()) {
                        Text(sub, style = MaterialTheme.typography.bodyMedium, color = Velo.Muted2)
                    }
                }
            }
        }
    }

    if (results.videos.isEmpty() && results.channels.isEmpty() && results.playlists.isEmpty()) {
        when (filter) {
            YouTubeSource.Filter.SHORTS -> item {
                EmptyBox(VeloIcons.Video, "쇼츠를 찾지 못했어요", "다른 검색어로 쇼츠를 찾아보세요.")
            }
            YouTubeSource.Filter.CHANNELS -> item {
                EmptyBox(VeloIcons.YouTube, "채널을 찾지 못했어요", "다른 검색어로 채널을 찾아보세요.")
            }
            YouTubeSource.Filter.PLAYLISTS -> item {
                EmptyBox(VeloIcons.Queue, "재생목록을 찾지 못했어요", "다른 검색어로 재생목록을 찾아보세요.")
            }
            else -> item { ErrorBox("결과가 없습니다") }
        }
    }
}
