package com.velomusic.app.ui

import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.focus.onFocusChanged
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.MainViewModel
import com.velomusic.app.SearchMode
import com.velomusic.app.SearchPayload
import com.velomusic.app.data.SearchSuggest
import com.velomusic.app.UiState
import com.velomusic.app.data.ChannelCard
import com.velomusic.app.data.MoodPages
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.SearchArrangement
import com.velomusic.app.data.MusicSearchTab
import com.velomusic.app.data.MusicSearchTabRule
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
import kotlinx.coroutines.flow.distinctUntilChanged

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
    /** v2.15.35: a YouTube row from the Music tab's 유튜브 chip - plays audio-only from 0:00. */
    onPlayMusicYoutube: (List<Track>, Int) -> Unit = onPlayVideo,
    onOpenChannel: (ChannelCard) -> Unit,
    onOpenPlaylist: (PlaylistCard) -> Unit,
    onTrackMore: (Track) -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    /** Opens the dedicated page a mood card stands for. */
    onOpenMood: (String) -> Unit = {},
    /** Every mood, on one page behind "모두 보기" (v2.5.0). */
    onOpenMoods: () -> Unit = {},
    /** The Loop player: music videos to swipe through (v2.5.0). */
    onOpenLoop: () -> Unit = {}
) {
    val query by vm.query.collectAsStateWithLifecycle()
    val musicSearch by vm.musicSearch.collectAsStateWithLifecycle()
    val searchNotice by vm.searchNotice.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val ytFilter by vm.ytFilter.collectAsStateWithLifecycle()
    val musicYoutube by vm.musicYoutube.collectAsStateWithLifecycle()
    var musicTabName by rememberSaveable { mutableStateOf(MusicSearchTab.ALL.name) }
    val musicTab = MusicSearchTab.of(musicTabName)
    val state by vm.search.collectAsStateWithLifecycle()
    val searchFor by vm.searchForQuery.collectAsStateWithLifecycle()
        // v2.15.10: the stale-UI guard - an answer that belongs to an older query is not
        // drawn over the current query's screen (Loading stays until its own answer lands).
    val visibleState: UiState<SearchPayload> =
        if (state is UiState.Ready && searchFor.isNotBlank() &&
            !com.velomusic.app.data.SearchQueryGate.isCurrent(searchFor, query)
        ) UiState.Loading else state
    val lyricResultResult by vm.lyricsResult.collectAsStateWithLifecycle()
    val lyricResult = lyricResultResult
    val recent by vm.recentSearches.collectAsStateWithLifecycle()
    // The field is focused, and the search key has not been pressed yet: the tab shows what
    // can be typed rather than what was found. Enter (or a suggestion) is the search.
    var focused by remember { androidx.compose.runtime.mutableStateOf(false) }
    // Whether the search key has been pressed, kept in the view model rather than in this
    // screen: leaving the tab and coming back used to reset it, so the results (and the
    // artist row above them) turned back into the typing page (v2.8.0).
    val submitted by vm.searchSubmitted.collectAsStateWithLifecycle()
    val markSubmitted = { vm.markSearchSubmitted() }
    LaunchedEffect(query) {
        if (query.isBlank()) vm.clearSearchSubmitted()
    }
    // The filters of a finished search. They are cleared the moment the words change, so a
    // filter never hides results of a search the listener did not mean it for.
    var artistFilter by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    var lengthFilter by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var genreFilter by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // The filter keys live behind one icon at the left of the category row now: the chips
    // used to take two full rows above every result page (v2.8.0).
    var filtersOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    // The YouTube tab's own narrowing (v2.7.0): how long, and in what order.
    var ytLength by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    var ytSort by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    // The system back gesture leaves the results page before it leaves the app: results go
    // back to what can be typed, and only then does the tab answer the gesture. An open
    // filter closes first (v2.10.0).
    // A page kept composed behind another tab must not answer the back gesture
    // (v2.14.2): the search tab holding results would otherwise swallow the key that was
    // meant for the home.
    val searchActive = LocalTabActive.current
    androidx.activity.compose.BackHandler(enabled = searchActive && submitted && query.isNotBlank()) {
        if (filtersOpen) {
            filtersOpen = false
        } else {
            vm.clearSearchSubmitted()
        }
    }
    LaunchedEffect(query, mode) {
        artistFilter = null
        lengthFilter = 0
        genreFilter = null
        filtersOpen = false
        ytLength = 0
        ytSort = 0
        // v2.15.35: a new query starts on 전체; the Music 유튜브 chip is opt-in.
        musicTabName = MusicSearchTab.ALL.name
    }
    // The Music 유튜브 chip fetches only while it is the chosen chip and the search is in.
    LaunchedEffect(musicTabName, submitted, query, mode) {
        if (mode == SearchMode.MUSIC &&
            MusicSearchTabRule.shouldLoadYoutube(musicTab, submitted, query)
        ) {
            vm.loadMusicYoutube(query)
        }
    }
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
    val playMusicYoutube: (List<Track>, Int) -> Unit = { list, index ->
        keyboard?.hide()
        focus.clearFocus()
        onPlayMusicYoutube(list, index)
    }
    // A tab that is kept composed behind another one is not being typed into (v2.14.4).
    // The field used to hold the keys while the search tab sat behind the home: the IME
    // stayed up over the home tab, which is the keyboard the listener reported on a screen
    // with no search bar on it at all. Leaving the tab drops the focus and the keys.
    LaunchedEffect(searchActive) {
        if (!searchActive) {
            keyboard?.hide()
            focus.clearFocus(force = true)
        }
    }
    val home by vm.home.collectAsStateWithLifecycle()
    val player = rememberNowPlaying()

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
    // The words the 탐색 tab offers besides 인기: the moods, the genres and what the
    // catalogue answers around the field's own words.
    val knownWords = remember(terms, hotTracks) {
        (terms + hotTracks.flatMap { listOf(it.title, it.artist) }).filter { it.isNotBlank() }.distinct()
    }
    val suggestions = remember(query, knownWords, terms) {
        SearchSuggest.related(query, knownWords, terms).ifEmpty { terms.take(4) }
    }
    val correction = remember(query, knownWords) {
        if (query.length < 2) null else SearchSuggest.correction(query, knownWords)
    }

    // Long-press selection: the results can be handled a handful at a time (v2.5.0).
    val selection = remember { SelectionState() }
    val searchContext = androidx.compose.ui.platform.LocalContext.current
    // Only the front page follows the library (v2.14.5).
    val libraryState = rememberLibraryWhileActive(searchActive)
    var pickerOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    var toast by remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    // What is already in the library, so the heart on a result is drawn filled and a
    // playlist's save key says it is saved (v2.9.3). The rows themselves are never hidden
    // because of it: saving a song may not take it out of the results.
    val savedIds = remember(libraryState.favorites) {
        libraryState.favorites.mapTo(HashSet()) { it.id }
    }
    val savedPlaylistKeys = remember(libraryState.playlists) {
        libraryState.playlists.mapNotNull { it.sourceId }.toSet()
    }
    val selectedTracks: List<Track> = remember(selection.ids, state) {
        val payload = (state as? UiState.Ready)?.data
        (payload?.music.orEmpty() + payload?.youtube?.videos.orEmpty())
            .filter { it.id in selection.ids }
    }

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    // v2.15.10: early pagination prefetch - when the last 4 items come into view the next
    // YouTube Music page is asked for, so the bottom of the list never waits on a spinner.
    LaunchedEffect(submitted, mode, query) {
        if (!submitted || mode != SearchMode.MUSIC) return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            val info = listState.layoutInfo
            val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
            com.velomusic.app.data.PaginationPrefetch.shouldPrefetch(last, info.totalItemsCount)
        }
            .distinctUntilChanged()
            .collect { near -> if (near) vm.prefetchNextPage() }
    }
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val heard = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!heard.isNullOrBlank()) {
            vm.onQueryChange(heard)
            vm.submitSearch()
            markSubmitted()
        }
    }
    val listen: () -> Unit = {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "노래, 아티스트, 가사를 말해 주세요")
        }
        runCatching { voiceLauncher.launch(intent) }
    }
    val runSearch: (String) -> Unit = { word ->
        vm.onQueryChange(word)
        vm.submitSearch()
        markSubmitted()
        keyboard?.hide()
        focus.clearFocus()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = MagazineSpec.pad(maxWidth.value)
        Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = MagazineListInset)
        ) {
            item { MagazineTitle(title = "탐색") }

            item {
                MagazineSearchBar(
                    value = query,
                    placeholder = when (mode) {
                        SearchMode.MUSIC -> "아티스트, 노래, 앨범, 플레이리스트 검색"
                        SearchMode.LYRICS -> "기억나는 가사 한 줄로 찾기"
                        SearchMode.PLAYLISTS -> "플레이리스트 검색"
                        else -> "영상, 채널, 쇼츠 검색"
                    },
                    onValueChange = { vm.onQueryChange(it) },
                    onSubmit = { vm.submitSearch(); markSubmitted() },
                    onClear = {
                        vm.onQueryChange("")
                        vm.clearSearchSubmitted()
                    },
                    modifier = Modifier.padding(horizontal = pad.dp, vertical = 6.dp),
                    // The phone's own recogniser, on every page of the tab: a song's name
                    // said out loud is a search. 가사 mode keeps its own hint.
                    onVoice = listen,
                    focusSignal = SearchFocus.signal,
                    active = searchActive,
                    onFocusChanged = { focused = it }
                )
            }

            item {
                Row(
                    Modifier.padding(horizontal = pad.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // 검색 필터: one key at the far left of the categories holds every chip
                    // the result page used to print above its songs. A second tap puts it
                    // away; the panel opens inline underneath (v2.8.0).
                    if (mode == SearchMode.MUSIC) {
                        val activeFilters = artistFilter != null || lengthFilter != 0 || genreFilter != null
                        SearchFilterKey(
                            open = filtersOpen,
                            active = activeFilters,
                            onClick = { filtersOpen = !filtersOpen }
                        )
                    }
                    // Velo sliding tabs (v2.15.4): the violet indicator glides from one
                    // category to the next (320ms on the Water Flow curve) instead of four
                    // independent chips repainting.
                    VeloSlidingTabs(
                        items = listOf(SearchMode.MUSIC, SearchMode.YOUTUBE, SearchMode.LYRICS, SearchMode.PLAYLISTS),
                        selected = mode,
                        onSelect = { vm.setMode(it) },
                        label = {
                            when (it) {
                                SearchMode.MUSIC -> "음악"
                                SearchMode.YOUTUBE -> "유튜브"
                                SearchMode.LYRICS -> "가사"
                                else -> "플레이리스트"
                            }
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // The filters themselves, right under the categories they belong to.
            if (mode == SearchMode.MUSIC && filtersOpen) {
                val chips = (state as? UiState.Ready)?.data
                val filterArtists = SearchArrangement.artists(
                    chips?.artists.orEmpty(),
                    chips?.music.orEmpty(),
                    4
                )
                val filterGenres = chips?.music.orEmpty()
                    .map { com.velomusic.app.data.Genres.of(it) }
                    .filter { it != "기타" }
                    .distinct()
                    .take(5)
                item {
                    Column(Modifier.padding(horizontal = pad.dp, vertical = 2.dp)) {
                        if (filterArtists.isNotEmpty()) {
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                FilterChip(
                                    "아티스트 전체",
                                    artistFilter == null
                                ) { artistFilter = null }
                                filterArtists.forEach { artist ->
                                    FilterChip(artist.name, artistFilter == artist.name) {
                                        artistFilter = if (artistFilter == artist.name) null else artist.name
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("길이 전체" to 0, "3분 이하" to 1, "3~5분" to 2, "5분 이상" to 3)
                                .forEach { (label, value) ->
                                    FilterChip(label, lengthFilter == value) {
                                        lengthFilter = if (lengthFilter == value) 0 else value
                                    }
                                }
                        }
                        if (filterGenres.isNotEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                filterGenres.forEach { genre ->
                                    FilterChip(genre, genreFilter == genre) {
                                        genreFilter = if (genreFilter == genre) null else genre
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }

            // v2.15.35: the Music tab's own search chips - 전체 · 유튜브. YouTube videos never
            // enter 전체; they appear only while the 유튜브 chip is selected.
            if (mode == SearchMode.MUSIC && submitted && query.isNotBlank()) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = pad.dp, end = pad.dp, bottom = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MusicSearchTab.entries.forEach { tab ->
                            FilterChip(tab.label, musicTab == tab) {
                                musicTabName = tab.name
                            }
                        }
                        if (musicTab == MusicSearchTab.YOUTUBE) {
                            Text(
                                "선택하면 오디오로 바로 재생됩니다",
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.Muted2,
                                maxLines = 1
                            )
                        }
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
                // 길이 and 순서: the two things YouTube's own search offers beyond the
                // content type, answered on the rows the search already brought (v2.7.0).
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(start = pad.dp, end = pad.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf("길이 전체", "짧게 · 4분 이하", "길게 · 20분 이상").forEachIndexed { index, label ->
                            ModeChip(label, ytLength == index) { ytLength = index }
                        }
                        Spacer(Modifier.width(4.dp))
                        listOf("관련도", "인기", "최신").forEachIndexed { index, label ->
                            ModeChip(label, ytSort == index) { ytSort = index }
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
                            LyricHitRow(hit, pad, playMusic)
                        }
                    }
                }
            } else if (!submitted && query.isNotBlank()) {
                // ---- being typed -----------------------------------------------------
                typeahead(
                    pad = pad,
                    query = query,
                    state = state,
                    recent = recent,
                    terms = terms,
                    suggestions = suggestions,
                    correction = correction,
                    onSearch = runSearch,
                    onClearRecent = { vm.clearRecentSearches() },
                    onOpenArtist = onOpenArtist,
                    onPlay = playMusic,
                    onMore = onTrackMore
                )
            } else if (state is UiState.Idle && !focused && query.isBlank()) {
                // ---- the tab's own page ----------------------------------------------
                explore(
                    pad = pad,
                    moodArts = moodArts,
                    fallbackMoodArt = fallbackMoodArt,
                    terms = terms,
                    onOpenMood = onOpenMood,
                    onOpenMoods = onOpenMoods,
                    onOpenLoop = onOpenLoop,
                    onSearch = runSearch
                )
            } else if (!submitted && query.isBlank()) {
                // The field is focused with nothing typed: the words to start from.
                typeahead(
                    pad = pad,
                    query = "",
                    state = state,
                    recent = recent,
                    terms = terms,
                    suggestions = suggestions,
                    correction = null,
                    onSearch = runSearch,
                    onClearRecent = { vm.clearRecentSearches() },
                    onOpenArtist = onOpenArtist,
                    onPlay = playMusic,
                    onMore = onTrackMore
                )
            } else {
                when (val s = visibleState) {
                    UiState.Idle, UiState.Loading -> item { LoadingBox() }

                    is UiState.Failed -> {
                        item {
                            if (correction != null) {
                                CorrectionRow(correction, onSearch = runSearch, pad = pad)
                            }
                            ErrorBox(s.message, onRetry = { vm.retrySearch() })
                        }
                    }

                    is UiState.Ready -> {
                        val payload = s.data
                        if (mode == SearchMode.MUSIC && musicTab == MusicSearchTab.YOUTUBE) {
                            // v2.15.35: only the 유튜브 chip shows YouTube video rows, and a
                            // tap plays the chosen video as audio from 0:00.
                            when (val ytState = musicYoutube) {
                                UiState.Idle, UiState.Loading -> item { LoadingBox() }
                                is UiState.Failed -> item {
                                    ErrorBox(ytState.message, onRetry = { vm.loadMusicYoutube(query, force = true) })
                                }
                                is UiState.Ready -> {
                                    item { CountLabel("유튜브 영상 ${ytState.data.videos.size}개") }
                                    youtubeResults(
                                        results = ytState.data,
                                        filter = YouTubeSource.Filter.VIDEOS,
                                        currentId = player.current?.id,
                                        playing = player.playing,
                                        onPlayVideo = playMusicYoutube,
                                        onOpenChannel = onOpenChannel,
                                        onOpenPlaylist = onOpenPlaylist,
                                        onTrackMore = onTrackMore,
                                        selection = selection,
                                        length = ytLength,
                                        sort = ytSort
                                    )
                                }
                            }
                        } else if (mode == SearchMode.MUSIC) {
                            musicResults(
                                pad = pad,
                                query = query,
                                selection = selection,
                                onToggle = { selection.toggle(it) },
                                payload = payload,
                                player = player,
                                correction = correction,
                                artistFilter = artistFilter,
                                lengthFilter = lengthFilter,
                                genreFilter = genreFilter,
                                onArtistFilter = { artistFilter = it },
                                onLengthFilter = { lengthFilter = it },
                                onGenreFilter = { genreFilter = it },
                                onOpenArtist = onOpenArtist,
                                onOpenPlaylist = onOpenPlaylist,
                                onPlay = playMusic,
                                onMore = onTrackMore,
                                savedIds = savedIds,
                                savedPlaylists = savedPlaylistKeys,
                                onSaveTrack = { track ->
                                    vm.toggleFavorite(track)
                                    toast = if (vm.isFavorite(track.id)) {
                                        "'${track.title.take(24)}' 보관함에 저장했습니다"
                                    } else {
                                        "'${track.title.take(24)}' 보관함에서 뺏습니다"
                                    }
                                },
                                onSavePlaylist = { card ->
                                    vm.savePlaylistNow(card)
                                    toast = "'${card.title.take(24)}' 보관함에 저장했습니다"
                                }
                            )
                        } else if (mode == SearchMode.PLAYLISTS) {
                            if (payload.playlists.isEmpty()) {
                                item { EmptyBox(VeloIcons.Queue, "플레이리스트를 찾지 못했어요", "다른 검색어로 찾아보세요.") }
                            } else {
                                item { SectionBar("플레이리스트") }
                                items(payload.playlists, key = { "pl-" + it.url }) { card ->
                                    val saved = com.velomusic.app.data.PlaylistSources.keyOf(card.url) in savedPlaylistKeys
                                    PlaylistResultRow(
                                        card = card,
                                        pad = pad,
                                        saved = saved,
                                        onSave = {
                                            vm.savePlaylistNow(card)
                                            toast = "'${card.title.take(24)}' 보관함에 저장했습니다"
                                        }
                                    ) { onOpenPlaylist(card) }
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
                                onTrackMore = onTrackMore,
                                selection = selection,
                                length = ytLength,
                                sort = ytSort
                            )
                        }
                    }
                }
            }
        }

        // The bulk bar and the toast, over the list but under the keyboard's own space.
        SelectionBar(
            count = selection.ids.size,
            onAddToPlaylist = { pickerOpen = true },
            onPlayNext = {
                selectedTracks.forEach { PlaybackManager.enqueue(it) }
                toast = "${selectedTracks.size}곡을 대기열 다음 순서에 추가했습니다"
                selection.clear()
            },
            onLike = {
                selectedTracks.forEach { vm.library.toggleFavorite(it) }
                toast = "${selectedTracks.size}곡을 좋아요에 담았습니다"
                selection.clear()
            },
            onMore = {
                selectedTracks.firstOrNull()?.let(onTrackMore)
                selection.clear()
            },
            onCancel = { selection.clear() },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 8.dp)
        )
        BlurToast(
            text = toast,
            onGone = { toast = null },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = 18.dp)
                .padding(bottom = if (selection.active) 88.dp else 18.dp)
        )
        }
    }

    if (pickerOpen) {
        PlaylistPickerSheet(
            playlists = libraryState.playlists.filter { it.id != com.velomusic.app.data.DailyMix.playlistId(com.velomusic.app.data.DailyMix.key()) },
            onPick = { playlist ->
                vm.library.addTracksToPlaylist(playlist.id, selectedTracks)
                toast = "${selectedTracks.size}곡을 ${playlist.name}에 추가했습니다"
                pickerOpen = false
                selection.clear()
            },
            onCreate = { pickerOpen = false },
            onDismiss = { pickerOpen = false }
        )
    }
}

// ---------------------------------------------------------------------------
// The tab's own page: what can be explored
// ---------------------------------------------------------------------------

private fun androidx.compose.foundation.lazy.LazyListScope.explore(
    pad: Float,
    moodArts: Map<String, String>,
    fallbackMoodArt: List<String>,
    terms: List<String>,
    onOpenMood: (String) -> Unit,
    onOpenMoods: () -> Unit,
    onOpenLoop: () -> Unit,
    onSearch: (String) -> Unit
) {
    // 분위기: four at most, small, on the page itself; the rest live behind 모두 보기.
    val moods = MoodPages.all.take(4)
    if (moods.isNotEmpty()) {
        item {
            SectionBar("분위기", action = "모두 보기", onAction = onOpenMoods)
        }
        items(moods.chunked(2)) { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pad.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                row.forEach { mood ->
                    val index = MoodPages.all.indexOf(mood)
                    MoodSmallCard(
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

    // 장르: a word for the shelf, and a tap is that search.
    item { SectionBar("장르") }
    items(ExplorerGenres.chunked(4)) { row ->
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = pad.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            row.forEach { genre ->
                GenreCard(genre, Modifier.weight(1f)) { onSearch(genre) }
            }
            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }

    // Loop: the entrance to the swipe-through music videos.
    item {
        Box(Modifier.padding(horizontal = pad.dp, vertical = 10.dp)) {
            LoopEntryCard(onClick = onOpenLoop)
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
                row.forEach { term ->
                    val rank = terms.indexOf(term) + 1
                    NumberedSearchPill(
                        index = rank,
                        text = term,
                        modifier = Modifier.weight(1f),
                        onClick = { onSearch(term) }
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** The four words of the genre shelf. Each is a search the app can answer. */
private val ExplorerGenres = listOf("K-POP", "발라드", "힙합", "R&B", "인디", "록", "OST", "트로트")

@Composable
private fun MoodSmallCard(
    mood: MoodPages.Page,
    art: String?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(84.dp)
            .pressScale(onClick = onClick, scale = 0.98f)
            .clip(RoundedCornerShape(14.dp))
            .background(Velo.Surface2)
    ) {
        ArtImage(art, Modifier.fillMaxSize(), corner = 14.dp, iconSize = 20.dp)
        Box(Modifier.fillMaxSize().background(moodScrim()))
        Column(Modifier.align(Alignment.BottomStart).padding(start = 11.dp, end = 8.dp, bottom = 9.dp)) {
            Text(
                mood.label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 13.5.sp),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                mood.blurb,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.5.sp),
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun GenreCard(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(40.dp)
            .clip(RoundedCornerShape(11.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(11.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            maxLines = 1
        )
    }
}

@Composable
private fun LoopEntryCard(onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(96.dp)
            .pressScale(onClick = onClick, scale = 0.99f)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.horizontalGradient(
                    listOf(Color(0xFF3B2A6B), Color(0xFF1B1530), Color(0xFF0E0C16))
                )
            )
            .border(0.8.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(VeloIcons.Play, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "Loop",
                    style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                    color = Color.White,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    "위로 넘겨 계속 듣는 뮤직비디오 · 내 취향으로",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.72f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(VeloIcons.ChevronRight, null, tint = Color.White.copy(alpha = 0.5f), modifier = Modifier.size(18.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// While the field is being typed in
// ---------------------------------------------------------------------------

private fun androidx.compose.foundation.lazy.LazyListScope.typeahead(
    pad: Float,
    query: String,
    state: UiState<SearchPayload>,
    recent: List<String>,
    terms: List<String>,
    suggestions: List<String>,
    correction: String?,
    onSearch: (String) -> Unit,
    onClearRecent: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onMore: (Track) -> Unit
) {
    val payload = (state as? UiState.Ready)?.data
    if (correction != null) {
        item { CorrectionRow(correction, onSearch = onSearch, pad = pad) }
    }
    // The songs the words already reach, while the finger is still on the keyboard.
    val hits = payload?.music.orEmpty().take(3)
    if (hits.isNotEmpty()) {
        item {
            SectionBar(
                "일치하는 곡",
                action = "모두 보기",
                onAction = { onSearch(query) }
            )
        }
        item {
            Box(Modifier.padding(horizontal = pad.dp)) {
                CardGroup {
                    hits.forEachIndexed { index, track ->
                        CardSongRow(
                            track = track,
                            subtitle = track.artist,
                            current = false,
                            playing = false,
                            onClick = { onPlay(payload?.music.orEmpty(), payload?.music.orEmpty().indexOf(track).coerceAtLeast(0)) },
                            onPlay = { onPlay(payload?.music.orEmpty(), payload?.music.orEmpty().indexOf(track).coerceAtLeast(0)) },
                            onMore = { onMore(track) },
                            showDivider = index != hits.lastIndex
                        )
                    }
                }
            }
        }
    }
    val artists = payload?.artists.orEmpty().take(4)
    if (artists.isNotEmpty()) {
        item { CountLabel("아티스트") }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(artists, key = { "ty-ar-" + it.id }) { artist ->
                    Column(
                        Modifier.width(78.dp).pressScale(onClick = { onOpenArtist(artist.name) }),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ArtImage(artist.thumbnail, Modifier.size(68.dp), corner = 34.dp, iconSize = 22.dp)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            artist.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 12.sp,
                            color = Velo.Text,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
    if (query.isNotBlank()) {
        item { SectionBar("추천 검색어") }
        items(suggestions.chunked(3)) { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pad.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { word ->
                    TermChip(word, modifier = Modifier.weight(1f)) { onSearch(word) }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
    if (recent.isNotEmpty()) {
        item {
            SectionBar("최근 검색어", action = "전체 삭제", onAction = onClearRecent)
        }
        items(recent.chunked(3)) { row ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = pad.dp, vertical = 3.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                row.forEach { word ->
                    TermChip(word, modifier = Modifier.weight(1f), filled = false) { onSearch(word) }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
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
                row.forEach { term ->
                    val rank = terms.indexOf(term) + 1
                    NumberedSearchPill(
                        index = rank,
                        text = term,
                        modifier = Modifier.weight(1f),
                        onClick = { onSearch(term) }
                    )
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun TermChip(
    text: String,
    modifier: Modifier = Modifier,
    filled: Boolean = true,
    onClick: () -> Unit
) {
    Box(
        modifier
            .height(38.dp)
            .clip(CircleShape)
            .background(if (filled) Velo.Surface else Velo.Surface2)
            .border(0.8.dp, Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// ---------------------------------------------------------------------------
// The results
// ---------------------------------------------------------------------------

private fun androidx.compose.foundation.lazy.LazyListScope.musicResults(
    pad: Float,
    query: String,
    selection: SelectionState,
    onToggle: (Track) -> Unit,
    payload: SearchPayload,
    player: NowPlaying,
    correction: String?,
    artistFilter: String?,
    lengthFilter: Int,
    genreFilter: String?,
    onArtistFilter: (String?) -> Unit,
    onLengthFilter: (Int) -> Unit,
    onGenreFilter: (String?) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenPlaylist: (PlaylistCard) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onMore: (Track) -> Unit,
    /** Songs already in the library: their heart is filled, and they stay in the results. */
    savedIds: Set<String> = emptySet(),
    /** Source keys of the playlists already saved, so a card's key says so. */
    savedPlaylists: Set<String> = emptySet(),
    onSaveTrack: (Track) -> Unit = {},
    onSavePlaylist: (PlaylistCard) -> Unit = {}
) {
    val all = payload.music.distinctBy { it.id }
    val exact = SearchArrangement.exact(all, query)
    // The artist row is never empty while the songs name one: the store's own hits come
    // first, and the songs fill the rest when that one request was slow or refused (v2.8.0).
    val artists = SearchArrangement.artists(payload.artists, all, 6)
    val genres = all.map { com.velomusic.app.data.Genres.of(it) }.filter { it != "기타" }.distinct().take(5)
    // The genre of every row is read from its own words; the page builds the map once when
    // it is composed, not once per row per frame while it scrolls (v2.13.0).
    val genreOf = all.associateWith { com.velomusic.app.data.Genres.of(it) }
    val filtered = all.filter { track ->
        (artistFilter == null || track.artist.equals(artistFilter, true)) &&
            when (lengthFilter) {
                1 -> track.durationSec in 1..180
                2 -> track.durationSec in 181..300
                3 -> track.durationSec > 300
                else -> true
            } &&
            (genreFilter == null || genreOf[track] == genreFilter)
    }
    if (correction != null && (exact == null || all.isEmpty())) {
        item { CorrectionRow(correction, onSearch = { }, pad = pad) }
    }
    // 정확한 결과: the song whose own name is the words typed, on its own card above the
    // list, because it is what the listener asked for (v2.5.0).
    if (exact != null) {
        item {
            Box(Modifier.padding(horizontal = pad.dp, vertical = 6.dp)) {
                ExactResultCard(
                    track = exact,
                    playing = player.playing && player.current?.id == exact.id,
                    onPlay = { onPlay(all, all.indexOf(exact).coerceAtLeast(0)) },
                    onMore = { onMore(exact) }
                )
            }
        }
    }
    if (artists.isNotEmpty() && artistFilter == null) {
        item { CountLabel("아티스트") }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(artists.distinctBy { it.name.lowercase() }, key = { "ar-" + it.id }) { artist ->
                    Column(
                        Modifier
                            .width(84.dp)
                            .pressScale(onClick = { onOpenArtist(artist.name) }),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        ArtImage(artist.thumbnail, Modifier.size(76.dp), corner = 38.dp, iconSize = 26.dp)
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
        item { SectionBar("다른 사람이 만든 플레이리스트") }
        item {
            LazyRow(
                contentPadding = PaddingValues(horizontal = pad.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                items(payload.playlists.take(10).distinctBy { it.url }, key = { "pl-" + it.url }) { card ->
                    val saved = com.velomusic.app.data.PlaylistSources.keyOf(card.url) in savedPlaylists
                    Column(
                        Modifier
                            .width(146.dp)
                    ) {
                        Column(Modifier.pressScale(onClick = { onOpenPlaylist(card) })) {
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
                        // Saving the list is its own key on the card, so it takes one tap
                        // and no page in between (v2.9.3).
                        Row(
                            Modifier
                                .padding(top = 4.dp)
                                .clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (saved) Velo.Teal.copy(alpha = 0.16f) else Velo.Surface2)
                                .clickable(enabled = !saved) { onSavePlaylist(card) }
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                if (saved) "보관함에 있음" else "보관함에 저장",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (saved) Velo.Teal else Velo.Text,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
    // The filters themselves live behind the filter key at the top of the page now; the
    // result page is songs and artists, not two rows of chips above them (v2.8.0).
    item { CountLabel("곡 ${filtered.size}개") }
    if (filtered.isEmpty()) {
        item { ErrorBox("조건에 맞는 곡이 없습니다") }
    }
    item {
        Box(Modifier.padding(horizontal = pad.dp)) {
            CardGroup {
                filtered.forEachIndexed { index, track ->
                    CardSongRow(
                        track = track,
                        subtitle = listOfNotNull(
                            track.artist.takeIf { it.isNotBlank() },
                            if (track.needsMatch) "음원 찾는 중" else null
                        ).joinToString(" · "),
                        current = track.id == player.current?.id,
                        playing = player.playing,
                        saved = track.id in savedIds,
                        // A tap on "이세계아이돌" opens the artist, not the song (v2.13.0).
                        onSubtitleClick = track.artist
                            .takeIf { it.isNotBlank() && !it.endsWith("- Topic", ignoreCase = true) }
                            ?.let { artist -> { onOpenArtist(artist) } },
                        onSave = { onSaveTrack(track) },
                        onClick = {
                            onPlay(filtered, filtered.indexOf(track).coerceAtLeast(0))
                        },
                        onPlay = {
                            onPlay(filtered, filtered.indexOf(track).coerceAtLeast(0))
                        },
                        onMore = { onMore(track) },
                        showDivider = index != filtered.lastIndex
                    )
                }
            }
        }
    }
}

/**
 * The filter key at the left of the search categories (v2.8.0).
 *
 * It replaces the two chip rows the result page used to print above its songs: the panel
 * opens inline under the categories instead, and the key carries a dot while a filter is
 * active so a narrowed page can be told apart from a short one.
 */
@Composable
private fun SearchFilterKey(open: Boolean, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(if (open || active) Velo.Text else Velo.Surface)
            .border(0.8.dp, if (open || active) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            VeloIcons.Filter,
            contentDescription = if (open) "필터 닫기" else "필터",
            tint = if (open || active) Velo.Bg else Velo.Text,
            modifier = Modifier.size(17.dp)
        )
        if (active && !open) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 6.dp, end = 6.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Velo.Bg)
            )
        }
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {    Box(
        Modifier
            .height(32.dp)
            .clip(CircleShape)
            .background(if (selected) Velo.Text else Velo.Surface)
            .border(0.8.dp, if (selected) Velo.Text else Velo.Line, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 12.sp),
            color = if (selected) Velo.Bg else Velo.Muted,
            maxLines = 1
        )
    }
}

@Composable
private fun ExactResultCard(
    track: Track,
    playing: Boolean,
    onPlay: () -> Unit,
    onMore: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface)
            .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
            .clickable(onClick = onPlay)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(track.thumbnail, Modifier.size(74.dp), corner = 14.dp, iconSize = 24.dp)
        Spacer(Modifier.width(13.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "정확한 결과",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )
            Text(
                track.title,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                color = Velo.Text,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artist,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconAction(
            if (playing) VeloIcons.Pause else VeloIcons.Play,
            "재생",
            onPlay,
            size = 22.dp,
            tint = Velo.Text
        )
        Spacer(Modifier.width(6.dp))
        IconAction(VeloIcons.More, "더보기", onMore, size = 18.dp, tint = Velo.Muted2)
    }
}

@Composable
private fun CorrectionRow(word: String, onSearch: (String) -> Unit, pad: Float) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = pad.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Velo.Surface2)
            .clickable { onSearch(word) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(VeloIcons.Search, null, tint = Velo.Muted2, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(9.dp))
        Text(
            SearchSuggest.correctionLine(word),
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.Text,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
    }
}

@Composable
private fun PlaylistResultRow(
    card: PlaylistCard,
    pad: Float,
    saved: Boolean = false,
    onSave: () -> Unit = {},
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = pad.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtImage(card.thumbnail, Modifier.size(58.dp), corner = 12.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                card.title,
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(card.uploader, if (card.streamCount > 0) "${card.streamCount}곡" else null)
                    .joinToString(" · "),
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2,
                maxLines = 1
            )
        }
        Spacer(Modifier.width(8.dp))
        // One tap saves the list, without opening its page first (v2.9.3).
        Text(
            if (saved) "저장됨" else "저장",
            style = MaterialTheme.typography.labelLarge,
            color = if (saved) Velo.Teal else Velo.Text,
            maxLines = 1,
            modifier = Modifier
                .clip(androidx.compose.foundation.shape.CircleShape)
                .background(if (saved) Velo.Teal.copy(alpha = 0.16f) else Velo.Surface2)
                .clickable(enabled = !saved) { onSave() }
                .padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun LyricHitRow(
    hit: com.velomusic.app.net.LyricHit,
    pad: Float,
    playMusic: (List<Track>, Int) -> Unit
) {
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

/** Two titles are the same words when only case, brackets and punctuation differ. */
internal fun sameWords(a: String, b: String): Boolean {
    fun key(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
    val ka = key(a)
    val kb = key(b)
    return ka.isNotEmpty() && ka == kb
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
    focusSignal: Int = 0,
    /** Whether this page is the one in front: a page behind another is never asked for keys. */
    active: Boolean = true,
    /** Whether the field holds the keys, so the tab can show what can be typed. */
    onFocusChanged: ((Boolean) -> Unit)? = null
) {
    val shape = CircleShape
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // The tab's second tap asks for the keys through a counter. The counter keeps its last
    // value, so coming back to the tab from another one re-ran this effect with the same
    // number and the keyboard opened on its own (v2.0.1). Only a new number is an ask.
    // The ask is only answered by the page in front (v2.14.4). The counter keeps its last
    // value across a tab switch, so a page that was hidden when the mic key was pressed used
    // to take the keys the moment it was composed again - the keyboard that appeared over the
    // home. A page that is not in front does not answer, and leaving drops what it held.
    LaunchedEffect(focusSignal, active) {
        if (active && focusSignal > lastHandledFocus) {
            lastHandledFocus = focusSignal
            runCatching { focus.requestFocus() }
            keyboard?.show()
        }
    }
    LaunchedEffect(active) {
        if (!active) {
            keyboard?.hide()
            runCatching { focusManager.clearFocus(force = true) }
        }
    }
    // Velo UI morphing search (v2.15.4): on focus the bar swells a little on the Water Flow
    // curve, its hairline turns violet #7C3AED with a soft violet halo, and the lens answers
    // the tap with its pop. The focus fraction is read on the draw / layer lambdas only.
    var focused by remember { mutableStateOf(false) }
    val pace = LocalFlowSpeed.current
    val focusFraction = animateFloatAsState(
        targetValue = if (focused) 1f else 0f,
        animationSpec = tween(VeloKit.ms(VeloKit.MORPH_MS, pace), easing = VeloKitEase),
        label = "searchMorph"
    )
    val lensTap = rememberTapTrigger()
    LaunchedEffect(focused) { if (focused) lensTap.tap() }
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = Velo.Text),
        cursorBrush = SolidColor(Velo.Text),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focus)
            .onFocusChanged { state ->
                focused = state.isFocused
                onFocusChanged?.invoke(state.isFocused)
            },
        decorationBox = { innerTextField ->
            val grow = focusFraction.value
            Row(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        val s = 1f + 0.022f * grow
                        scaleX = s
                        scaleY = 1f + 0.03f * grow
                    }
                    .heightIn(min = 54.dp)
                    .clip(shape)
                    .background(lerp(Velo.Surface, Color.White, grow * 0.6f).let { base ->
                        if (Velo.isDark) lerp(Velo.Surface, VeloViolet.copy(alpha = 0.16f), grow) else base
                    })
                    .border(0.8.dp + 0.6.dp * grow, lerp(Velo.Line, VeloViolet, grow), shape)
                    .padding(start = 18.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VeloMotionIcon(
                    kind = VeloMotionKind.Search,
                    tint = lerp(Velo.Text, VeloViolet, grow),
                    size = 19.dp,
                    trigger = lensTap.count
                )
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
    onTrackMore: (Track) -> Unit,
    selection: SelectionState = SelectionState(),
    /** 0 all, 1 four minutes or shorter, 2 twenty minutes or longer. */
    length: Int = 0,
    /** 0 relevance (the search's order), 1 views, 2 upload time. */
    sort: Int = 0
) {
    fun narrowed(rows: List<Track>): List<Track> {
        val byLength = when (length) {
            1 -> rows.filter { it.durationSec in 1..240 }
            2 -> rows.filter { it.durationSec >= 1_200 }
            else -> rows
        }
        return when (sort) {
            1 -> byLength.sortedByDescending { it.views }
            2 -> byLength.sortedByDescending { it.uploadedAt }
            else -> byLength
        }
    }
    val shorts = narrowed(results.videos.filter { it.kind == TrackKind.SHORT })
    val videos = narrowed(results.videos.filter { it.kind != TrackKind.SHORT })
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
                    onClick = {
                        if (selection.active) selection.toggle(track)
                        else onPlayVideo(videos, videos.indexOf(track).coerceAtLeast(0))
                    },
                    onMore = { onTrackMore(track) },
                    onChannelClick = {
                        onOpenChannel(
                            ChannelCard(
                                name = track.sourceChannel?.takeIf { it.isNotBlank() } ?: track.artist,
                                url = track.channelUrl.orEmpty(),
                                thumbnail = null
                            )
                        )
                    },
                    onLongPress = { selection.toggle(track) },
                    selected = if (selection.active) selection.holds(track) else null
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
                items(shorts.distinctBy { it.id }, key = { it.id }) { track ->
                    Column(
                        Modifier
                            .width(128.dp)
                            .pressScale(
                                onClick = {
                                    if (selection.active) selection.toggle(track)
                                    else onPlayVideo(shorts, shorts.indexOf(track).coerceAtLeast(0))
                                },
                                onLongClick = { selection.toggle(track) }
                            )
                    ) {
                        Box {
                            ArtImage(track.thumbnail, Modifier.size(128.dp, 178.dp), corner = 16.dp)
                            if (selection.active) {
                                Box(
                                    Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(Color.Black.copy(alpha = if (selection.holds(track)) 0.36f else 0.14f))
                                )
                            }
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
        items(results.channels.distinctBy { it.url }, key = { it.url }) { channel ->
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
        items(results.playlists.distinctBy { it.url }, key = { it.url }) { playlist ->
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
