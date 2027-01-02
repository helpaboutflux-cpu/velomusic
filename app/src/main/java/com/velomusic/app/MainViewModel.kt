package com.velomusic.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.velomusic.app.data.ArtistPage
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.BrowseCard
import com.velomusic.app.data.CreamDecode
import com.velomusic.app.data.CreamImport
import com.velomusic.app.data.LocalAudio
import com.velomusic.app.data.LocalAudioState
import com.velomusic.app.data.TimeMachine
import com.velomusic.app.data.DailyMix
import com.velomusic.app.data.ArtistHit
import com.velomusic.app.data.ArtistAliases
import com.velomusic.app.data.ArtistDiversity
import com.velomusic.app.data.Daylist
import com.velomusic.app.data.ExploreMix
import com.velomusic.app.data.HomeCache
import com.velomusic.app.data.HomeSession
import com.velomusic.app.data.ChartCache
import com.velomusic.app.data.HomeMerge
import com.velomusic.app.data.HomeRows
import com.velomusic.app.data.FreshPicks
import com.velomusic.app.data.ImpressionStore
import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.QuickPicks
import com.velomusic.app.data.RecommendCenter
import com.velomusic.app.data.SatisfactionCenter
import com.velomusic.app.data.Taste
import com.velomusic.app.data.TasteCenter
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.MusicSearch
import com.velomusic.app.data.MusicSection
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.PlaylistCard
import com.velomusic.app.data.PlaylistSources
import com.velomusic.app.data.SearchResults
import com.velomusic.app.data.TrackKind
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.StartupLoad
import com.velomusic.app.data.StartupLoadMode
import com.velomusic.app.data.Track
import com.velomusic.app.net.Charts
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.LyricHit
import com.velomusic.app.net.PlaylistSuggester
import com.velomusic.app.net.LyricsSearch
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.YouTubeAuth
import com.velomusic.app.net.YouTubeSource
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import com.velomusic.app.data.YouTubeLibrary
import com.velomusic.app.player.PlaybackCache
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.Prefetch
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.util.DownloadService
import com.velomusic.app.util.rethrowIfCancellation
import com.velomusic.app.util.runCatchingCancellable
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Idle : UiState<Nothing>
    data object Loading : UiState<Nothing>
    data class Ready<T>(val data: T) : UiState<T>
    data class Failed(val message: String) : UiState<Nothing>
}

enum class SearchMode { MUSIC, YOUTUBE, LYRICS, PLAYLISTS }

/** The chart of a finished year, as the time machine asks for it (v2.3.0). */
sealed interface YearChartState {
    data object Idle : YearChartState
    data class Loading(val year: Int) : YearChartState
    data class Ready(val year: Int, val tracks: List<Track>, val fromDevice: Boolean = false) : YearChartState
    data class Failed(val year: Int, val message: String) : YearChartState
}

data class SearchPayload(
    val music: List<Track> = emptyList(),
    val youtube: SearchResults = SearchResults(),
    /** Artists that matched the same query, shown as their own row above the songs. */
    val artists: List<ArtistHit> = emptyList(),
    /** Playlists other people made on YouTube, found by the same words (v2.0.1). */
    val playlists: List<PlaylistCard> = emptyList(),
    /** The query this answer was produced for (v2.15.10): a late answer for an older query
     *  never replaces the page of the query on screen. */
    val forQuery: String = ""
)

/** Search timings (v2.15.9, split in v2.15.10): a slow store must never hold the whole page. */
private const val SEARCH_DEBOUNCE_LOCAL_MS = 0L
private const val SEARCH_DEBOUNCE_SUGGEST_MS = 120L
private const val SEARCH_DEBOUNCE_API_MS = 180L
private const val MUSIC_CATALOGUE_TIMEOUT_MS = 5_000L
private const val MUSIC_CATALOGUE_RETRY_MS = 4_000L
// v2.15.11: WEB_REMIX is restricted in Korea. It is given a short first wait only; the
// general www.youtube.com WEB search answers the catalogue when it is empty.
private const val MUSIC_CATALOGUE_FAST_MS = 2_000L
private const val WEB_CATALOGUE_TIMEOUT_MS = 4_000L
private const val WEB_CATALOGUE_LIMIT = 25
private const val ITUNES_SEARCH_TIMEOUT_MS = 6_000L
private const val ITUNES_ARTIST_TIMEOUT_MS = 3_500L
private const val QUICK_STORE_TIMEOUT_MS = 5_000L
private const val DEEZER_TIMEOUT_MS = 4_000L
private const val PLAYLIST_SEARCH_TIMEOUT_MS = 6_000L
private const val MOOD_TIMEOUT_MS = 4_000L
private const val TASTE_TIMEOUT_MS = 5_000L
private const val YOUTUBE_FALLBACK_TIMEOUT_MS = 8_000L

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val context: Application = app
    val library = LibraryStore.get(app)
    val settings = SettingsStore.get(app)

    /** v2.15.9: the last twenty search answers, kept for five minutes (see SearchResultCache). */
    private val searchCache = com.velomusic.app.data.SearchResultCache<SearchPayload>()

    /** v2.15.10: tab/query keyed view state - a return to a tab or query restores in 0ms. */
    private val viewStateMap = com.velomusic.app.data.SearchViewStates<SearchPayload>()

    /** The continuation of the YouTube Music page the current query loaded, for early prefetch. */
    @Volatile private var searchContinuation: String? = null
    private var prefetchPageJob: Job? = null

    /** The launch's own page load and the migration pass behind it (v2.14.1). */
    private var bootJob: Job? = null

    // v2.15.12: the init block that starts the boot lives at the very end of this class.
    // It starts on Dispatchers.Main.immediate, which ran publishCachedHome() synchronously
    // while the `_home` StateFlow declared below was still null - the restart crash NPE in
    // MainViewModel$publishCachedHome$1. Every property is initialised before it now.

    /** Which catalogue the 음악 search uses; mirrors the setting for the search screen. */
    val musicSearch: StateFlow<MusicSearch> = settings.musicSearch

    private val _searchNotice = MutableStateFlow<String?>(null)
    val searchNotice: StateFlow<String?> = _searchNotice.asStateFlow()

    /** Watch home feed: the account's algorithm, or trending videos when signed out. */
    private val _recommendations = MutableStateFlow<UiState<List<Track>>>(UiState.Idle)
    val recommendations: StateFlow<UiState<List<Track>>> = _recommendations.asStateFlow()

    private val _shorts = MutableStateFlow<UiState<List<Track>>>(UiState.Idle)
    val shorts: StateFlow<UiState<List<Track>>> = _shorts.asStateFlow()

    private val _importingId = MutableStateFlow<String?>(null)
    val importingId: StateFlow<String?> = _importingId.asStateFlow()

    private val _libraryNotice = MutableStateFlow<String?>(null)
    val libraryNotice: StateFlow<String?> = _libraryNotice.asStateFlow()

    private var matchJob: Job? = null
    private var mixJob: Job? = null
    private var feedJob: Job? = null
    private var recsLoadedFor: String? = null

    private val _home = MutableStateFlow<UiState<List<MusicSection>>>(
        // The page this process built a moment ago is shown from the first frame of a
        // recreated Activity, before any coroutine runs (v2.14.9).
        HomeSession.recent()?.let { UiState.Ready(it) } ?: UiState.Loading
    )
    val home: StateFlow<UiState<List<MusicSection>>> = _home.asStateFlow()

    /**
     * The first page of a launch, off the main thread (v2.14.1).
     *
     * The path a launch took until now was: read home_sections.json on the main thread, wait
     * for the opening's flight to land (1.6s at the listener's own 0.50x intro clock), and
     * only then ask the network for anything. So a "빠른 시작" entry was two waits in a row -
     * the motion, then the shelves - and the page that appeared at the end of it was still
     * filling ("앱 처음 로딩이 너무 느려", 2026-12-11).
     *
     * Now the device's own answers (the learned title and upload maps, the cached page, the
     * library the store is reading beside this) are read once on the background lane, and
     * the network is asked at the same moment. The flight covers the requests instead of
     * following them, and the page the mark lands on is already whole.
     */
    private fun bootHome() {
        if (bootJob?.isActive == true) return
        bootJob = viewModelScope.launch {
            // The page the last launch saved is published on its own lane, before anything
            // else is read (v2.14.4). It used to wait for the two learned maps below to be
            // parsed, so the first screen stayed empty for as long as two JSON files took -
            // and the shelf it was waiting for was already on disk. The file itself is read
            // by the start-up thread beside the opening, so this is usually a memory read.
            publishCachedHome()
            runCatching { com.velomusic.app.LaunchTrace.mark("홈 발행") }
            // The learned maps the shelves fold their rows through, read once for this
            // process, before the first page is built.
            withContext(Dispatchers.IO) {
                runCatching { OfficialSources.attach(context) }
                runCatching { com.velomusic.app.data.SongIdentity.attach(context) }
            }
            loadHome()
            runCatching { com.velomusic.app.LaunchTrace.mark("홈 로드") }
            // One quiet pass over everything already saved, once the store has really read
            // it: it runs in the background, and a pass that is interrupted is simply run
            // again next launch.
            withContext(Dispatchers.IO) {
                library.awaitLoaded()
                maintainLibrary()
            }
        }
    }

    /**
     * The last launch's page, on screen before the first request is made (v2.14.4).
     *
     * Its own coroutine, so the two learned maps that the *shelves* fold their rows through
     * are no longer a gate on the page itself: the cached page is real content and belongs on
     * the first frames, and it fills in with this launch's answers afterwards like any other
     * page. A page that is already drawn is never replaced here.
     */
    private fun publishCachedHome() {
        if (cacheChecked) return
        cacheChecked = true
        // A re-entry into the same process already has this launch's page in memory.
        if (HomeSession.isFresh()) {
            homeLoaded = true
            return
        }
        viewModelScope.launch {
            val cached = awaitCachedHome()
            if (cached.isNotEmpty() && _home.value !is UiState.Ready) {
                val reduced = withContext(Dispatchers.Default) { recSections(cached) }
                if (_home.value !is UiState.Ready) _home.value = UiState.Ready(reduced)
            }
        }
    }

    /**
     * The saved page, read once per view model (v2.14.9).
     *
     * Both [publishCachedHome] and [loadHome] await this one read. Before, each checked and
     * set `cacheChecked` on its own: the home's boot published the cache on a second coroutine
     * while `loadHome` saw the flag already set, skipped the read and published placeholders
     * over the page that was still loading - the cache was then discarded as "already Ready"
     * was false and the saved page was lost.
     */
    private var cacheJob: kotlinx.coroutines.Deferred<List<MusicSection>>? = null

    private suspend fun awaitCachedHome(): List<MusicSection> {
        val job = cacheJob ?: viewModelScope.async {
            withContext(Dispatchers.IO) {
                runCatching { HomeCache.load(context) }.getOrDefault(emptyList())
            }
        }.also { cacheJob = it }
        return runCatching { job.await() }.getOrDefault(emptyList())
    }

    private val _charts = MutableStateFlow<UiState<List<MusicSection>>>(UiState.Loading)
    val charts: StateFlow<UiState<List<MusicSection>>> = _charts.asStateFlow()

    private val _trending = MutableStateFlow<UiState<List<Track>>>(UiState.Loading)
    val trending: StateFlow<UiState<List<Track>>> = _trending.asStateFlow()

    /** The full real chart: one hundred ranked songs from Apple's Korean chart feed. */
    private val _top100 = MutableStateFlow<UiState<List<Track>>>(UiState.Idle)
    val top100: StateFlow<UiState<List<Track>>> = _top100.asStateFlow()
    private var top100Job: Job? = null
    private var top100Loaded = false

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    /**
     * The words the listener searched with, newest first, kept for the 탐색 tab's
     * "최근 검색어" (v2.5.0). Ten at most; a repeat moves to the front instead of doubling.
     */
    // Read off the thread that composes the search page (v2.14.4): the file is one small
    // read, but it is a disk read, and the view model is built inside the first composition.
    // The tab shows no recent words for the first milliseconds and fills them in.
    private val _recentSearches = MutableStateFlow<List<String>>(emptyList())

    /** The search words file of the profile that is listening (v2.15.1: per profile). */
    private fun searchPrefs() = context.getSharedPreferences(
        com.velomusic.app.data.Profiles.searchPrefsName(
            com.velomusic.app.data.ProfileStore.get(context).activeId.value
        ),
        Application.MODE_PRIVATE
    )

    private fun loadRecentSearches() {
        viewModelScope.launch {
            val words = withContext(Dispatchers.IO) {
                runCatching {
                    searchPrefs().getString("recent", "")
                        .orEmpty()
                        .split('\n')
                        .filter { it.isNotBlank() }
                }.getOrDefault(emptyList())
            }
            if (words.isNotEmpty() && _recentSearches.value.isEmpty()) {
                _recentSearches.value = words
            }
        }
    }

    init {
        loadRecentSearches()
    }
    val recentSearches: StateFlow<List<String>> = _recentSearches.asStateFlow()

    fun clearRecentSearches() {
        searchPrefs().edit().remove("recent").apply()
        _recentSearches.value = emptyList()
    }

    private fun rememberSearch(word: String) {
        val q = word.trim()
        if (q.length < 2) return
        val next = (listOf(q) + _recentSearches.value.filterNot { it.equals(q, true) }).take(10)
        _recentSearches.value = next
        searchPrefs().edit().putString("recent", next.joinToString("\n")).apply()
    }

    private val _mode = MutableStateFlow(SearchMode.MUSIC)
    val mode: StateFlow<SearchMode> = _mode.asStateFlow()

    private val _search = MutableStateFlow<UiState<SearchPayload>>(UiState.Idle)
    val search: StateFlow<UiState<SearchPayload>> = _search.asStateFlow()

    /** The query the current search state belongs to (v2.15.10): the stale-UI guard. */
    private val _searchForQuery = MutableStateFlow("")
    val searchForQuery: StateFlow<String> = _searchForQuery.asStateFlow()

    private val _lyrics = MutableStateFlow<UiState<List<LyricHit>>>(UiState.Idle)
    val lyricsResult: StateFlow<UiState<List<LyricHit>>> = _lyrics.asStateFlow()
    private var lyricsJob: Job? = null

    private val _ytFilter = MutableStateFlow(YouTubeSource.Filter.ALL)
    val ytFilter: StateFlow<YouTubeSource.Filter> = _ytFilter.asStateFlow()

    private val _ytLibrary = MutableStateFlow<UiState<YouTubeLibrary>>(UiState.Idle)
    val ytLibrary: StateFlow<UiState<YouTubeLibrary>> = _ytLibrary.asStateFlow()

    private var ytLibraryJob: Job? = null
    private var ytLibraryLoaded = false

    /** How many YouTube playlists are still being copied into the library. */
    private val _ytSync = MutableStateFlow(0)
    val ytSync: StateFlow<Int> = _ytSync.asStateFlow()
    private var ytSyncJob: Job? = null
    private val ytSyncedAt = HashMap<String, Long>()

    private var homeJob: Job? = null
    private var chartJob: Job? = null
    private var trendJob: Job? = null
    private var searchJob: Job? = null
    private var homeLoaded = false
    private var cacheChecked = false
    private var chartsLoaded = false
    private var trendingLoaded = false

    /**
     * The shelves without the backing tracks (v2.14.4).
     *
     * The listener's words: "추천에서 instrumental은 추천하지 마". A row whose title or uploader
     * says it is an instrumental, an MR or a karaoke file is not a song to suggest, and the
     * home is where that is decided - every stage of 나눠 불러오기 and the finished page alike.
     * The switch in the settings turns it off; a search they typed is never touched.
     */
    private val recSectionCache = java.util.Collections.synchronizedMap(
        java.util.IdentityHashMap<MusicSection, MusicSection>()
    )

    private fun recSection(section: MusicSection): MusicSection {
        if (section.tracks.isEmpty()) return section
        recSectionCache[section]?.let { return it }
        val filtered = section.copy(
            tracks = section.tracks.filterNot {
                com.velomusic.app.net.OfficialAudio.isInstrumentalRow(it)
            }
        )
        if (recSectionCache.size > 256) recSectionCache.clear()
        recSectionCache[section] = filtered
        return filtered
    }

    private fun recSections(sections: List<MusicSection>): List<MusicSection> {
        if (!settings.excludeInstrumentalRecommendations.value) return sections
        return sections.map { recSection(it) }
    }

    fun loadHome(force: Boolean = false) {
        if (homeJob?.isActive == true) return
        if (!force && HomeSession.isFresh()) {
            // This process built the page a moment ago (an Activity recreated while the
            // player service kept the process alive): show it and ask nothing of the
            // network again (v2.14.9).
            homeLoaded = true
            HomeSession.sections?.let { if (_home.value !is UiState.Ready) _home.value = UiState.Ready(it) }
            if (_charts.value !is UiState.Ready) {
                HomeSession.charts?.let {
                    _charts.value = UiState.Ready(it)
                    chartsLoaded = true
                }
            }
            return
        }
        if (homeLoaded && !force) return
        homeJob = viewModelScope.launch {
            // The page the last launch saved is awaited on a background lane, before the
            // first placeholder is drawn (v2.14.1), and through the same single read as
            // publishCachedHome so the two can no longer race and drop it (v2.14.9).
            if (_home.value !is UiState.Ready) {
                val cached = awaitCachedHome()
                if (cached.isNotEmpty() && _home.value !is UiState.Ready) {
                    val reduced = withContext(Dispatchers.Default) { recSections(cached) }
                    if (_home.value !is UiState.Ready) _home.value = UiState.Ready(reduced)
                    recordHomeImpressions(reduced)
                }
            }
            // A page that is already drawn - the cache, or the previous load in this
            // process - stays on screen while the shelves are refreshed. It used to be
            // replaced with a spinner, which is what left 빠르게 선택 empty on every entry.
            val shown = (_home.value as? UiState.Ready)?.data.orEmpty()
            if (force && shown.isEmpty()) _home.value = UiState.Loading
            // 나눠 불러오기 puts each stage of the page on screen as it is ready; 한 번에 모두
            // keeps the whole page for the end (v2.9.2).
            var published = shown
            suspend fun publish(stage: List<MusicSection>) {
                if (stage.isEmpty()) return
                // Taste order, the merge and the instrumental filter walk every row of the
                // page: they run on the Default lanes and only the finished page is posted
                // to the main thread (v2.14.9).
                val reduced = withContext(Dispatchers.Default) {
                    val orderedStage = Taste.orderSections(
                        TasteCenter.profile.value,
                        stage,
                        RecommendCenter.current(),
                        SatisfactionCenter.current()
                    )
                    // Rows keep their place and are filled in it, so the page does not move
                    // under the listener's eyes as the answers arrive (v2.9.2).
                    published = HomeMerge.fill(published, orderedStage)
                    recSections(published)
                }
                _home.value = UiState.Ready(reduced)
            }
            // The page's own rows are on screen before the first answer: each one shows its
            // title and a quiet "불러오는 중", and fills the moment its songs arrive
            // (v2.9.2). A cached page already has real rows and needs no placeholders.
            if (shown.isEmpty()) publish(HomeRows.placeholders())
            val fetched = runCatching { buildHome { stage -> publish(stage) } }
                .getOrDefault(emptyList())
            // The shelves are re-ordered with the listener's own taste profile before they
            // are drawn, so the songs and playlists already loved come first.
            val built = withContext(Dispatchers.Default) {
                val ordered = Taste.orderSections(
                    TasteCenter.profile.value,
                    fetched,
                    RecommendCenter.current(),
                    SatisfactionCenter.current()
                )
                // A row that answered with nothing is taken off the page now; a row nobody
                // answered for keeps its place only while nothing has been confirmed.
                val confirmed = ordered
                    .filter { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
                    .mapTo(HashSet()) { it.title }
                // Nothing a short or failed answer says may take a shelf off the page: the
                // rows already drawn fill what the answer left empty, and the shelves it did not
                // name stay where they were (v2.8.0).
                val sections = HomeMerge.fill(published, ordered)
                    .filter { !it.loading || it.title in confirmed }
                sections to ordered.isNotEmpty()
            }
            val sections = built.first
            val answered = built.second
            val reducedFinal = withContext(Dispatchers.Default) { recSections(sections) }
            homeLoaded = sections.isNotEmpty()
            _home.value = if (sections.isEmpty()) {
                UiState.Failed("추천 목록을 불러오지 못했습니다")
            } else {
                UiState.Ready(reducedFinal)
            }
            if (sections.isNotEmpty()) {
                // The page this process built is kept for an Activity that is recreated a
                // moment later (v2.14.9).
                HomeSession.remember(reducedFinal)
                // v2.15.13: what the recommendation shelves just showed is one exposure.
                recordHomeImpressions(reducedFinal)
            }
            if (answered) {
                // The page's copy on disk is written beside the frame, not on it (v2.14.2):
                // a serialised page of several hundred rows of covers was a disk write of a
                // few hundred kilobytes on the thread that had just published the shelves.
                withContext(Dispatchers.IO) {
                    runCatching { HomeCache.save(context, sections) }
                }
            }
            // The first few songs of the page are warmed for the first tap of this launch
            // (v2.9.3): a cold start's first play used to pay for the stream lookup.
            runCatching { warmFirstRows(sections) }
        }
        if (chartJob?.isActive != true && (!chartsLoaded || force)) {
            val kept = if (!force && HomeSession.chartsFresh()) HomeSession.charts else null
            if (kept != null) {
                chartsLoaded = true
                if (_charts.value !is UiState.Ready) _charts.value = UiState.Ready(kept)
            } else {
                chartJob = viewModelScope.launch {
                    if (force || _charts.value !is UiState.Ready) _charts.value = UiState.Loading
                    runCatching { InnerTube.musicCharts() }
                        .onSuccess {
                            chartsLoaded = true
                            HomeSession.rememberCharts(it)
                            _charts.value = if (it.isEmpty()) UiState.Failed("차트를 불러오지 못했습니다") else UiState.Ready(it)
                        }
                        .onFailure { error ->
                            error.rethrowIfCancellation()
                            _charts.value = UiState.Failed(error.message ?: "네트워크 오류")
                        }
                }
            }
        }
    }

    /**
     * The home screen without a VPN.
     *
     * YouTube Music's home page is the one source that refuses a Korean IP, and the
     * screen used to be empty whenever it did. Apple's public Korean chart feeds answer
     * from the same network, so the first rows are real songs with covers and are matched
     * to a YouTube stream only when one is played; the Music shelves and YouTube's own
     * trending videos are added on top when they answer. Every source is asked at the same
     * time, so a slow or blocked one does not hold the page.
     */
    private suspend fun buildHome(publish: suspend (List<MusicSection>) -> Unit = {}): List<MusicSection> = coroutineScope {
        val mode = settings.startupLoad.value
        val early = StartupLoad.publishesEarly(mode)
        // Every source is asked at the same time and given a short budget: a blocked
        // endpoint must not hold the whole page, and the genre rows are fetched in
        // parallel instead of one after another.
        // 지금 인기 reads its own service (Apple Music by default), so the row and the
        // ranked TOP 100 chart no longer come from the same place (v2.5.0).
        // The chart and the genre mixes are the same answer for half an hour, so they are
        // read from the device first: a relaunch inside that window draws at once and asks
        // for nothing (v2.9.2).
        val top = async { cachedTop(settings.hotSource.value, 30) }
        val mixes = async {
            val genres = listOf(
                51 to "K-POP 믹스",
                14 to "팝 믹스",
                18 to "힙합 믹스",
                15 to "R&B 믹스",
                17 to "댄스 믹스"
            )
            genres.map { (id, label) ->
                async { label to cachedGenre(id) }
            }.map { it.await() }
        }
        val musicHome = async {
            runCatching {
                withTimeout(9_000) { InnerTube.musicHome(signedIn = YouTubeAuth.isSignedIn()) }
            }.getOrDefault(emptyList())
        }
        val chartSongs = async {
            runCatching { withTimeout(9_000) { InnerTube.chartPlaylistTracks() } }.getOrDefault(emptyList())
        }
        val trending = async {
            runCatching { withTimeout(9_000) { YouTubeSource.trending() } }.getOrDefault(emptyList())
        }

        val out = ArrayList<MusicSection>()
        // What this device already knows: the songs that filled 빠르게 선택 last time, the
        // liked ones and what was heard lately. It needs no network, so 나눠 불러오기 puts it on
        // the screen while the first chart request is still travelling (v2.9.2).
        val quickBlocked = BlockStore.currentOrEmpty()
        val quickLocal = runCatching { quickPickSongs(network = false) }
            .getOrDefault(emptyList())
            .let { quickBlocked.filter(it) }
        // v2.15.12: 시간대·요일별 미니 믹스 (Daylist 스타일) - local clock + listening history,
        // no server call, so it sits on the very first screen of 나눠 불러오기 too.
        val daylistLocal = runCatching { daylistSongs() }
            .getOrDefault(emptyList())
            .let { quickBlocked.filter(it) }
        val localRow = buildList {
            if (quickLocal.isNotEmpty()) add(MusicSection(HomeMerge.QUICK, tracks = quickLocal))
            if (daylistLocal.isNotEmpty()) add(MusicSection(daylistTitle(), tracks = daylistLocal))
        }
        if (early && localRow.isNotEmpty()) publish(localRow)
        if (!early) {
            // 한 번에 모두: one page, drawn inside a few seconds, then filled in as the rest
            // arrives (v2.9.2).
            val first = batchedFirstPage(top, musicHome, chartSongs, trending, localRow)
            if (first.isNotEmpty()) publish(first)
        }

        val topSongs = top.await()
        if (topSongs.isNotEmpty()) {
            out.add(MusicSection("지금 인기", tracks = topSongs))
        }
        // The first real answer is on the page now; the genre rows and the music home's own
        // shelves arrive behind it.
        if (early && out.isNotEmpty()) publish(localRow + out)
        if (topSongs.isNotEmpty()) {
            mixes.await().forEach { (label, tracks) ->
                if (tracks.isNotEmpty()) out.add(MusicSection(label, tracks = tracks))
            }
        }
        for (section in musicHome.await()) {
            if (section.tracks.isEmpty() && section.cards.isEmpty()) continue
            if (out.any { it.title == section.title }) continue
            out.add(section)
        }
        // Without a VPN YouTube Music's home refuses a Korean address and the two top
        // shelves used to be empty. They are now built from the catalogue and YouTube
        // itself, so the home is full whether or not the music home answered.
        // "빠르게 선택" is songs, not artists: a tile is a song, and one tap plays it and
        // starts its radio in the same moment. The row is always there, so the first
        // screen after a fresh install has something to play with one tap. It is a mix of
        // recent, liked and unheard songs now, and holds the whole 30-song page the 전체 보기
        // opens (v2.11.0).
        val quick = runCatching { quickPickSongs() }.getOrDefault(emptyList())
            .let { quickBlocked.filter(it) }
        if (quick.isNotEmpty()) out.add(0, MusicSection(QuickPicks.TITLE, tracks = quick))
        // 시간대·요일별 미니 믹스 (v2.15.12): 목요일 저녁이면 "목요일 저녁 · 하루를 정리하는
        // 저녁 믹스", 아침이면 아침 믹스. 같은 날 같은 시간대에는 순서가 그대로다.
        val dayTitle = daylistTitle()
        if (out.none { it.title == dayTitle }) {
            val daylist = runCatching { daylistSongs() }.getOrDefault(emptyList())
                .let { quickBlocked.filter(it) }
            if (daylist.isNotEmpty()) out.add(minOf(1, out.size), MusicSection(dayTitle, tracks = daylist))
        }
        // 새로 들어보기: songs this listener has never played, from the artists and the
        // chart they already like (v2.11.0). It sits right under the picks, so the first
        // thing offered after the row of familiar songs is a door to something new. The
        // profile may not have been published yet on the first page of a launch, so it is
        // read from the library's own listens when the flow is still empty.
        val tasteNow = TasteCenter.profile.value
            ?: Taste.compute(library.state.value.playEvents)
        if (!tasteNow.isEmpty) {
            val fresh = runCatching { freshPickSongs() }.getOrDefault(emptyList())
                .let { quickBlocked.filter(it) }
            if (fresh.isNotEmpty()) {
                out.add(minOf(1, out.size), MusicSection(FreshPicks.TITLE, tracks = fresh))
            }
        }
        // The curated shelf is rebuilt every launch, whatever else the home answered:
        // its whole point is that it is not the same list twice (v2.5.0).
        if (out.none { it.title == CURATION_TITLE }) {
            val curated = runCatching { loadCurationCards(15_000L) }.getOrDefault(emptyList())
            if (curated.isNotEmpty()) {
                out.add(MusicSection(CURATION_TITLE, cards = curated))
            }
        }
        if (topSongs.isEmpty()) {
            val chart = chartSongs.await()
            if (chart.isNotEmpty()) out.add(MusicSection("지금 인기", tracks = chart.take(30)))
        }
        val videos = trending.await()
        if (videos.isNotEmpty() && out.size < 8) {
            out.add(MusicSection("지금 뜨는 영상", tracks = videos.take(20)))
        }
        out
    }

    /** How long 한 번에 모두 불러오기 waits for its one page before drawing what arrived. */
    private val TOGETHER_BATCH_MS = 3_500L

    /** The TOP 100 (or 지금 인기's source), reused for half an hour when the device has it. */
    private suspend fun cachedTop(source: SettingsStore.ChartSource, count: Int): List<Track> {
        val key = "top:${source.name}"
        // The cache is a file: it is read, parsed and written on the IO lane now, so a home
        // load no longer pays six disk reads in the frame that draws it (v2.14.5).
        ChartCache.getOnIo(context, key)?.let { return it.take(count) }
        val fresh = runCatching {
            withTimeout(12_000) { Charts.top(source, maxOf(count, 30)).tracks }
        }.getOrDefault(emptyList())
        if (fresh.isNotEmpty()) runCatching { ChartCache.putOnIo(context, key, fresh) }
        return fresh.take(count)
    }

    /** One genre's mix, reused for half an hour. */
    private suspend fun cachedGenre(id: Int): List<Track> {
        val key = "genre:$id"
        ChartCache.getOnIo(context, key)?.let { return it }
        val fresh = runCatching { withTimeout(8_000) { ITunes.genreSongs(id, 15) } }
            .getOrDefault(emptyList())
        if (fresh.isNotEmpty()) runCatching { ChartCache.putOnIo(context, key, fresh) }
        return fresh
    }

    /**
     * The page 한 번에 모두 불러오기 draws once, inside a few seconds.
     *
     * Every source is already travelling; this takes what has answered by the deadline and
     * lays it down as one page, so a slow shelf costs the listener a few more seconds at most
     * and is merged in when it arrives. Without the cap the whole page waited for the slowest
     * request - nine to twelve seconds on a blocked network - which is what "한번에 다
     * 불러오느라 느린거 같네" was.
     */
    private suspend fun batchedFirstPage(
        top: kotlinx.coroutines.Deferred<List<Track>>,
        musicHome: kotlinx.coroutines.Deferred<List<MusicSection>>,
        chartSongs: kotlinx.coroutines.Deferred<List<Track>>,
        trending: kotlinx.coroutines.Deferred<List<Track>>,
        localRow: List<MusicSection>
    ): List<MusicSection> {
        val started = android.os.SystemClock.elapsedRealtime()
        fun left(): Long = (TOGETHER_BATCH_MS - (android.os.SystemClock.elapsedRealtime() - started)).coerceAtLeast(0L)
        suspend fun <T> within(source: kotlinx.coroutines.Deferred<T>, build: (T) -> List<MusicSection>): List<MusicSection> {
            val budget = left()
            if (budget <= 0L) return emptyList()
            return runCatching { withTimeoutOrNull(budget) { build(source.await()) } }.getOrNull()
                ?: emptyList()
        }
        val out = LinkedHashMap<String, MusicSection>()
        localRow.forEach { out[it.title] = it }
        within(top) { songs ->
            if (songs.isEmpty()) emptyList() else listOf(MusicSection(HomeRows.HOT, tracks = songs))
        }.forEach { out.putIfAbsent(it.title, it) }
        if (out[HomeRows.HOT]?.tracks.isNullOrEmpty()) {
            within(chartSongs) { songs ->
                if (songs.isEmpty()) emptyList()
                else listOf(MusicSection(HomeRows.HOT, tracks = songs.take(30)))
            }.forEach { out.putIfAbsent(it.title, it) }
        }
        within(musicHome) { sections -> sections }.forEach { out.putIfAbsent(it.title, it) }
        within(trending) { videos ->
            if (videos.isEmpty()) emptyList()
            else listOf(MusicSection(HomeRows.TRENDING, tracks = videos.take(20)))
        }.forEach { out.putIfAbsent(it.title, it) }
        return out.values.filter { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
    }

    /**
     * The songs of [QuickPicks.TITLE]: the songs the profile says are loved, what was heard
     * lately, the rest of the library, and then the catalogue - interleaved so one artist or
     * one source cannot fill the row (v2.11.0).
     *
     * Songs, not artists - a tile is the thing itself, so one tap plays it and sets its
     * recommendations behind it. [QuickPicks.balanced] takes one song from each pool in turn,
     * never more than two of one artist, up to the 30 the 전체 보기 page holds; the home row
     * simply draws the first five of them.
     */
    private suspend fun quickPickSongs(network: Boolean = true): List<Track> = withContext(Dispatchers.Default) { coroutineScope {
        val signals = RecommendCenter.current()
        val state = library.state.value
        val profile = TasteCenter.profile.value
        val sat = SatisfactionCenter.current()

        // What was heard lately, most recent first, the song that just played not repeated.
        // This is the pool that makes the row answer "what am I in the mood for now".
        val recent = state.recent
            .filter { it.kind == TrackKind.MUSIC }
            .distinctBy { SongIdentity.key(it) }
            .let { Taste.orderTracks(profile, it, signals, sat) }

        // The songs that were liked, with the ones that are still being played first and
        // the ones that keep being skipped early last.
        val loved = state.favorites
            .filter { it.kind == TrackKind.MUSIC }
            .distinctBy { SongIdentity.key(it) }
            .sortedByDescending { profile?.trackScore(it) ?: 0.0 }
            .let { Taste.orderTracks(profile, it, signals, sat) }

        // The rest of the library: playlists the listener made, and the songs of theirs that
        // are not already in the two pools above. This is what makes the row feel like it is
        // drawn from the whole library instead of from its top ten.
        val inPools = (recent + loved).mapTo(HashSet()) { SongIdentity.key(it) }
        val libraryRest = (state.playlists.flatMap { it.tracks })
            .filter { it.kind == TrackKind.MUSIC }
            .filter { QueuePlan.isPlayable(it) }
            .distinctBy { SongIdentity.key(it) }
            .filter { SongIdentity.key(it) !in inPools }
            .let { Taste.orderTracks(profile, it, signals, sat) }

        val familiarPools = ArrayList<QuickPicks.Pool>()
        // The row that filled this shelf the last time the app was open: a fresh install
        // has nothing else to start from until the rest answers (v2.8.0).
        val remembered = runCatching {
            HomeCache.load(context).firstOrNull { it.title == HomeMerge.QUICK }?.tracks.orEmpty()
        }.getOrDefault(emptyList())
        if (remembered.isNotEmpty()) familiarPools += QuickPicks.Pool("기억", remembered)
        if (loved.isNotEmpty()) familiarPools += QuickPicks.Pool("좋아요", loved)
        if (recent.isNotEmpty()) familiarPools += QuickPicks.Pool("최근", recent)
        if (libraryRest.isNotEmpty()) familiarPools += QuickPicks.Pool("보관함", libraryRest)
        val explorePools = ArrayList<QuickPicks.Pool>()
        if (network) {
            val chart = runCatching { cachedTop(settings.chartSource.value, 30) }.getOrDefault(emptyList())
            if (chart.isNotEmpty()) explorePools += QuickPicks.Pool("차트", chart)
        }
        // v2.15.12 70/30 탐색 비율: 익숙한 취향(좋아요·최근·보관함) 70% + 아직 덜 들은
        // 새 곡/차트 30%. 차트가 없으면(오프라인) 기존처럼 익숙한 풀만으로 채운다.
        val mixed = if (explorePools.isNotEmpty() && familiarPools.isNotEmpty()) {
            val (famQuota, exQuota) = ExploreMix.quota(QuickPicks.PAGE)
            val fam = QuickPicks.balanced(familiarPools, limit = famQuota)
            val exp = QuickPicks.balanced(explorePools, limit = exQuota)
            ExploreMix.mix(fam, exp, limit = QuickPicks.PAGE)
        } else {
            QuickPicks.balanced(familiarPools + explorePools, limit = QuickPicks.PAGE)
        }
        // v2.15.13 흥미 하락 감지: 연속 스킵·질림 쿨다운에 든 곡은 홈 선반(빠르게 선택)에서
        // 빠진다. 검색 결과·직접 재생·플레이리스트 열람은 그대로다.
        val ready = sat?.usable(mixed) ?: mixed
        // Nothing on this device at all: the chart alone is still a row to play from.
        if (ready.isEmpty() && network) {
            return@coroutineScope runCatching { cachedTop(settings.chartSource.value, QuickPicks.PAGE) }
                .getOrDefault(emptyList())
                .filter { it.kind == TrackKind.MUSIC && it.id.isNotBlank() }
                .take(QuickPicks.PAGE)
                .let { sat?.usable(it) ?: it }
        }
        ready
    } }

    /**
     * v2.15.13 노출 추적: 홈 추천 선반(빠르게 선택·Daylist·새로 들어보기)이 보여준 곡을
     * 노출 1회로 센다. 5회 이상 보여도 한 번도 재생하지 않은 곡은 추천 점수에서 조금
     * 빠지고 뒤로 밀린다. 기기에만 기록하고(서버 호출 0) 같은 곡은 10분 안에 한 번만 센다.
     */
    private fun recordHomeImpressions(sections: List<MusicSection>) {
        runCatching {
            val shelves = setOf(HomeMerge.QUICK, QuickPicks.TITLE, FreshPicks.TITLE, daylistTitle())
            val shown = sections.filter { it.title in shelves }.flatMap { it.tracks }
            if (shown.isNotEmpty()) ImpressionStore.recordShown(context, shown)
        }
    }

    /** The one-line title of the time-of-day mix the home shows now (v2.15.12). */
    private fun daylistTitle(now: Long = System.currentTimeMillis()): String =
        Daylist.title(Daylist.slot(now))

    /**
     * 시간대·요일별 미니 믹스 (Daylist 스타일, v2.15.12) - no request, works offline.
     *
     * The local clock picks one of the eight slots (아침/오후/저녁/심야 × 평일/주말) and the
     * slot gives the row its one-line title. The songs are what this device already holds:
     * liked songs and recent listens are the familiar 70%, the rest of the listener's own
     * library is the exploring 30% ([ExploreMix]), ordered by taste, the sharp signals and
     * the satisfaction proxy ([SatisfactionCenter]); the same slot on the same day is the
     * same order. With fewer than [Daylist.MIN_TRACKS] local songs there is no row yet.
     */
    private suspend fun daylistSongs(now: Long = System.currentTimeMillis()): List<Track> = withContext(Dispatchers.Default) {
        val slot = Daylist.slot(now)
        val state = library.state.value
        val profile = TasteCenter.profile.value ?: Taste.compute(state.playEvents)
        val signals = RecommendCenter.current()
        val sat = SatisfactionCenter.current()
        val loved = state.favorites
            .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) }
            .distinctBy { SongIdentity.key(it) }
        val recent = state.recent
            .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) }
            .distinctBy { SongIdentity.key(it) }
        val inFamiliar = (loved + recent).mapTo(HashSet()) { SongIdentity.key(it) }
        val rest = state.playlists.flatMap { it.tracks }
            .filter { it.kind == TrackKind.MUSIC && QueuePlan.isPlayable(it) }
            .distinctBy { SongIdentity.key(it) }
            .filter { SongIdentity.key(it) !in inFamiliar }
        val familiar = Taste.orderTracks(profile, (loved + recent).distinctBy { SongIdentity.key(it) }, signals, sat)
        val explore = Taste.orderTracks(profile, rest, signals, sat)
        val composed = Daylist.compose(slot, familiar, emptyList(), explore, limit = Daylist.LIMIT)
        // v2.15.13: 홈 추천(Daylist)에서 연속 스킵·질림 쿨다운에 든 곡은 빠진다.
        val ready = sat?.usable(composed) ?: composed
        if (ready.size < Daylist.MIN_TRACKS) emptyList() else ready
    }

    /**
     * The songs of 새로 들어보기: never-heard songs from the artists this listener plays most,
     * matched to the chart of the moment and ranked by the same signals (v2.11.0).
     *
     * A listener with no history gets no row: there is nothing to point the taste at, and a
     * random shelf would not be what the row promises.
     */
    private suspend fun freshPickSongs(): List<Track> = withContext(Dispatchers.Default) { coroutineScope {
        val profile = TasteCenter.profile.value
            ?: Taste.compute(library.state.value.playEvents)
        if (profile.isEmpty) return@coroutineScope emptyList()
        val signals = RecommendCenter.current()
        val heard = signals?.heardKeys() ?: heardKeysFromLibrary()
        val artists = profile.topArtists(4).map { it.first }.filter { it.length >= 2 }
        val candidates = ArrayList<Track>()
        artists.map { name ->
            async { runCatching { withTimeout(6_000) { ITunes.artistSongs(name, 12) } }.getOrDefault(emptyList()) }
        }.awaitAll().forEach { candidates += it }
        // The chart of the moment fills the row when the artists' own catalogues are thin.
        candidates += runCatching { cachedTop(settings.chartSource.value, 40) }.getOrDefault(emptyList())
        val ranked = if (signals != null) signals.rank(candidates) else candidates
        val picked = FreshPicks.select(
            candidates = ranked,
            heard = heard,
            limit = FreshPicks.LIMIT
        )
        // v2.15.12 동일 아티스트 다양성 캡: never one artist back to back inside the row.
        ArtistDiversity.fill(picked, FreshPicks.LIMIT)
    } }

    /** Every title and id this device's listens hold, when the signals are not ready yet. */
    private fun heardKeysFromLibrary(): Set<String> {
        val out = HashSet<String>()
        library.state.value.playEvents.forEach { event ->
            if (event.trackId.isNotBlank()) out.add(event.trackId)
            val title = TasteProfile.normalize(event.title)
            if (title.isNotBlank()) out.add(title)
            val folded = SongIdentity.key(event.title, event.artist)
            if (folded.isNotBlank()) out.add(folded)
        }
        return out
    }

    /**
     * Re-filters the home shelves after the listener blocked a song or an artist: the row
     * on screen drops it now, without waiting for the next network load.
     */
    fun applyBlocklist() {
        val blocked = BlockStore.currentOrEmpty()
        val current = _home.value
        if (current is UiState.Ready) {
            _home.value = UiState.Ready(
                current.data.map { section -> section.copy(tracks = blocked.filter(section.tracks)) }
                    .filter { it.tracks.isNotEmpty() || it.cards.isNotEmpty() }
            )
        }
    }

    /**
     * Re-reads the curation shelf and puts it back in the page.
     *
     * The curated playlists are the one part of the home that is about the world rather
     * than about this device: a playlist is added, renamed or taken down on YouTube, and a
     * page that has not been reopened for a day was still showing the same six covers. The
     * home itself is only loaded once per process, so an app opened again from the launcher
     * - the process still alive, the page still in memory - used to keep yesterday's shelf
     * for good. This asks again on every entry into the app and replaces that one section
     * in place: nothing else on the page flickers, and a failed answer leaves the old cards
     * where they are instead of emptying the row.
     */
    private var curationAt = 0L
    private var curationJob: Job? = null
    private var curationDeferred: kotlinx.coroutines.Deferred<List<BrowseCard>>? = null
    private var curationCardsCache: List<BrowseCard> = emptyList()

    /**
     * The curated cards, searched once at a time (v2.14.9).
     *
     * The home build and the foreground refresh each used to start their own curation search
     * when an Activity was recreated: the build asked for six playlist searches while
     * `refreshCuration` began the same six again a moment later. Both now share one in-flight
     * answer and reuse a fresh one, so a re-entry costs one search instead of two.
     */
    private suspend fun loadCurationCards(maxAgeMs: Long): List<BrowseCard> {
        val now = System.currentTimeMillis()
        if (curationCardsCache.isNotEmpty() && now - curationAt in 0 until maxAgeMs) {
            return curationCardsCache
        }
        val running = curationDeferred
        val shared = if (running != null && running.isActive) running else {
            curationAt = now
            viewModelScope.async {
                runCatching { curationCards() }.getOrDefault(emptyList())
            }.also { curationDeferred = it }
        }
        val cards = runCatching { shared.await() }.getOrDefault(emptyList())
        if (cards.isNotEmpty()) curationCardsCache = cards
        return cards.ifEmpty { curationCardsCache }
    }

    fun refreshCuration(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - curationAt < 15_000) return
        if (curationJob?.isActive == true) return
        curationJob = viewModelScope.launch {
            val cards = loadCurationCards(if (force) 0L else 15_000L)
            if (cards.isEmpty()) return@launch
            val current = _home.value as? UiState.Ready ?: return@launch
            val at = current.data.indexOfFirst { it.title == CURATION_TITLE }
            if (at < 0) return@launch
            val sections = current.data.toMutableList()
            // The same cards in the same order are no reason to redraw the page.
            if (sections[at].cards.map { it.id } == cards.map { it.id }) return@launch
            sections[at] = sections[at].copy(cards = cards)
            _home.value = UiState.Ready(sections)
        }
    }

    /**
     * The app was opened again: the shelf that changes on the outside is read again.
     *
     * Called from the root's foreground observer, which is the moment the listener sees the
     * home page - not from `LaunchedEffect(Unit)`, which only runs once per composition and
     * so skipped every return to an app the system had kept alive.
     */
    fun onForeground() {
        if (!homeLoaded && _home.value !is UiState.Ready) {
            loadHome()
            return
        }
        refreshCuration()
    }

    /**
     * The day's own mix, built once and kept.
     *
     * It is a real playlist with the day in its id (`mix_2026-12-06`), written the first
     * time the home asks after midnight and left alone for the rest of the day, so the row
     * says the same thing every time it is opened and the mix is still there tomorrow.
     * The oldest generated mixes beyond two weeks are dropped when a new one is written.
     */
    fun ensureDailyMix() {
        if (!settings.dailyMixEnabled) return
        if (mixJob?.isActive == true) return
        val key = DailyMix.key()
        val id = DailyMix.playlistId(key)
        val existing = library.state.value.playlists.firstOrNull { it.id == id }
        if (existing != null && existing.tracks.isNotEmpty()) return
        mixJob = viewModelScope.launch {
            runCatching {
                val state = library.state.value
                val profile = TasteCenter.profile.value ?: Taste.compute(state.playEvents)
                val artists = profile.topArtists(3).map { it.first }
                val artistSongs = artists.map { name ->
                    async {
                        runCatching { withTimeout(6_000) { ITunes.artistSongs(name, 8) } }
                            .getOrDefault(emptyList())
                    }
                }.awaitAll().flatten()
                val newSongs = runCatching { withTimeout(7_000) { ITunes.topSongs(30) } }
                    .getOrDefault(emptyList())
                val blocked = BlockStore.get(context).state.value
                val tracks = DailyMix.compose(
                    key = key,
                    profile = profile,
                    recent = state.recent,
                    favorites = state.favorites,
                    artistSongs = artistSongs,
                    newSongs = newSongs,
                    blocked = blocked,
                    limit = 25
                )
                if (tracks.isEmpty()) return@launch
                library.saveDailyMix(id, DailyMix.name(key), tracks)
                // Only today's generated mix stays on the device (v2.15.2). A mix is kept in
                // the library only when the listener presses 보관함에 저장, and that snapshot
                // is for that one day: yesterday's generated mixes are not left behind as
                // library playlists for every date the app is opened.
                val stale = DailyMix.stale(library.state.value.playlists.map { it.id }, keep = 1)
                stale.forEach { library.deletePlaylist(it) }
            }
        }
    }

    /**
     * Today's mix, built if it is not on the device yet (v2.15.2).
     *
     * The "오늘의 믹스 재생" shortcut waits here instead of opening on a home that is still
     * empty: the build already running (from the home page or the widget) is joined, and the
     * answer is the playlist once it has landed. Null when the mix cannot be built or does
     * not arrive in [timeoutMs].
     */
    suspend fun ensureDailyMixAndWait(timeoutMs: Long = 20_000L): Playlist? {
        val id = DailyMix.playlistId(DailyMix.key())
        library.state.value.playlists.firstOrNull { it.id == id }
            ?.takeIf { it.tracks.isNotEmpty() }?.let { return it }
        if (!settings.dailyMixEnabled) return null
        ensureDailyMix()
        val job = mixJob
        return withTimeoutOrNull(timeoutMs) {
            if (job != null) runCatchingCancellable { job.join() }
            library.state.value.playlists.firstOrNull { it.id == id }
                ?.takeIf { it.tracks.isNotEmpty() }
        }
    }

    /**
     * The curated shelf without YouTube Music: real playlists from YouTube for the moods
     * and genres around what this account listens to. Nothing is invented locally; a card
     * is a playlist that exists on YouTube and opens its real track list.
     */
    private suspend fun curationCards(): List<BrowseCard> = coroutineScope {
        val profile = TasteCenter.profile.value
        val queries = LinkedHashSet<String>()
        profile?.topArtists(2)?.forEach { (name, _) ->
            if (name.length >= 2) queries.add("$name 플레이리스트")
        }
        listOf(
            "YouTube Music K-POP 플레이리스트",
            "YouTube Music 발라드 플레이리스트",
            "YouTube Music 힙합 플레이리스트",
            "YouTube Music 드라이브 플레이리스트",
            "YouTube Music 새벽 감성 플레이리스트",
            "YouTube Music 인디 플레이리스트"
        ).forEach { queries.add(it) }

        val cards = ArrayList<BrowseCard>()
        val seen = HashSet<String>()
        for (q in queries) {
            if (cards.size >= 6) break
            val res = runCatching { withTimeout(6_000) { YouTubeSource.search(q, YouTubeSource.Filter.PLAYLISTS) } }
                .getOrDefault(SearchResults())
            res.playlists.forEach { playlist ->
                if (cards.size >= 6) return@forEach
                val id = InnerTube.playlistIdOf(playlist.url)
                if (id.isBlank() || !seen.add(id)) return@forEach
                val official = playlist.title.contains("YouTube Music", true) ||
                    playlist.uploader.orEmpty().contains("YouTube Music", true) ||
                    id.startsWith("RD") || id.startsWith("OLAK")
                if (!official && playlist.streamCount > 200) {
                    // A big playlist from a real channel is still a real playlist; a tiny
                    // personal upload is not what a curated shelf should offer.
                } else if (!official) {
                    return@forEach
                }
                cards.add(
                    BrowseCard(
                        id = "ytpl:" + playlist.url,
                        title = playlist.title,
                        subtitle = playlist.uploader ?: "YouTube 재생목록",
                        thumbnail = playlist.thumbnail,
                        pageType = "YT_PLAYLIST"
                    )
                )
            }
        }
        cards
    }

    /**
     * The TOP 100 chart, read from the same public Korean chart feed the home screen uses.
     * It is asked for when the chart screen or the home chart row needs it, not at launch.
     */
    fun loadTop100(force: Boolean = false) {
        if (top100Job?.isActive == true) return
        if (top100Loaded && !force) return
        top100Job = viewModelScope.launch {
            if (force || _top100.value !is UiState.Ready) _top100.value = UiState.Loading
            runCatching { Charts.top(settings.chartSource.value, 100, force) }
                .onSuccess { answer ->
                    val songs = answer.tracks
                    chartSourceLabel.value = answer.source.label +
                        if (answer.fallback) " (대체)" else ""
                    top100Loaded = songs.isNotEmpty()
                    _top100.value = if (songs.isEmpty()) {
                        UiState.Failed("차트를 불러오지 못했습니다")
                    } else {
                        UiState.Ready(songs)
                    }
                    _popularTerms.value = Charts.popularTerms(songs)
                }
                .onFailure { error ->
                    error.rethrowIfCancellation()
                    _top100.value = UiState.Failed(error.message ?: "네트워크 오류")
                }
        }
    }

    /**
     * The listener switched profile (v2.15.0).
     *
     * Everything on screen that was built from the library - the home shelves, the chart
     * rows the taste re-orders, the learned artist pages, the recommendation sections the
     * instrumental filter kept - belonged to the profile that left. They are dropped and the
     * page is built again from the library and the account that are on now. The stores have
     * already been switched by [com.velomusic.app.data.ProfileSwitch] when this runs.
     */
    fun onProfileSwitched() {
        homeJob?.cancel()
        chartJob?.cancel()
        trendJob?.cancel()
        mixJob?.cancel()
        matchJob?.cancel()
        feedJob?.cancel()
        lyricsJob?.cancel()
        searchJob?.cancel()
        curationJob?.cancel()
        curationDeferred = null
        curationCardsCache = emptyList()
        curationAt = 0L
        artistJob?.cancel()
        photoJob?.cancel()
        newsJob?.cancel()
        newsFor = null
        localJob?.cancel()
        yearJob?.cancel()
        localizeJob?.cancel()
        localizeSearchJob?.cancel()
        officialJob?.cancel()
        homeLoaded = false
        cacheChecked = false
        cacheJob = null
        chartsLoaded = false
        trendingLoaded = false
        top100Loaded = false
        ytLibraryLoaded = false
        recsLoadedFor = null
        recSectionCache.clear()
        artistCache.clear()
        artistPlaylistJobs.clear()
        suggestJobs.clear()
        _home.value = UiState.Loading
        _charts.value = UiState.Loading
        _top100.value = UiState.Idle
        _recommendations.value = UiState.Idle
        _shorts.value = UiState.Idle
        _timeMachine.value = emptyList()
        _artist.value = UiState.Idle
        _artistPlaylists.value = emptyMap()
        _playlistSuggestions.value = emptyMap()
        _artistNews.value = emptyList()
        _yearChart.value = YearChartState.Idle
        _search.value = UiState.Idle
        _lyrics.value = UiState.Idle
        _query.value = ""
        _localAudio.value = LocalAudioState.Idle
        _recentSearches.value = emptyList()
        loadRecentSearches()
        bootHome()
    }

    /** Where the chart on screen really came from, for the settings and the chart header. */
    private val chartSourceLabel = MutableStateFlow("")
    val chartSourceName: StateFlow<String> = chartSourceLabel.asStateFlow()

    private val _popularTerms = MutableStateFlow<List<String>>(emptyList())

    /** 인기 검색어: the artists and songs of the chart that is actually shown. */
    val popularTerms: StateFlow<List<String>> = _popularTerms.asStateFlow()

    /** The listener chose another chart service: drop the old rows and read the new one. */
    /** 지금 인기's own service, apart from the TOP 100 chart's. */
    fun setHotSource(source: SettingsStore.ChartSource) {
        if (settings.hotSource.value == source) return
        settings.setHotSource(source)
        _home.value = UiState.Loading
        homeLoaded = false
        loadHome(true)
    }

    /**
     * The chart's service, next in line (v2.15.5): a tap on the chart's source label walks
     * 멜론 → Apple Music → 빌보드 → 멜론 without opening the settings.
     */
    fun cycleChartSource() {
        val entries = SettingsStore.ChartSource.entries
        val current = settings.chartSource.value
        val next = entries[(entries.indexOf(current) + 1) % entries.size]
        setChartSource(next)
    }

    fun setChartSource(source: SettingsStore.ChartSource) {
        if (settings.chartSource.value == source) return
        settings.setChartSource(source)
        Charts.invalidate()
        top100Loaded = false
        _top100.value = UiState.Loading
        loadTop100(force = true)
        // The home's 지금 인기 and 빠르게 선택 fallback read the chart too.
        _home.value = UiState.Loading
        homeLoaded = false
        loadHome(true)
    }

    /**
     * The first rows of Loop: the music videos to swipe through (v2.5.0).
     *
     * The listener's own taste leads - the songs stood the most, then the recent ones - and
     * the chart fills the rest, so a fresh account still has a feed. Only released songs
     * with a playable video id go in, and anything banned in 추천 제외 stays out.
     */
    fun loopQueue(limit: Int = 24): List<Track> {
        val lib = library.state.value
        val blocked = BlockStore.currentOrEmpty()
        val chart = (_top100.value as? UiState.Ready)?.data.orEmpty()
        val fromMix = (_home.value as? UiState.Ready)?.data.orEmpty().flatMap { it.tracks }
        val out = LinkedHashSet<Track>()
        fun offer(list: List<Track>) {
            list.forEach { track ->
                if (out.size >= limit) return
                if (track.kind != TrackKind.MUSIC && track.kind != TrackKind.VIDEO) return@forEach
                if (track.isLocal || track.id.length != 11) return@forEach
                if (track.needsMatch) return@forEach
                if (blocked.blocks(track)) return@forEach
                if (!QueuePlan.isPlayable(track)) return@forEach
                out.add(track)
            }
        }
        offer(lib.favorites.reversed())
        offer(lib.recent.take(30))
        offer(chart)
        offer(fromMix)
        return out.toList()
    }

    fun loadTrending(force: Boolean = false) {
        if (trendJob?.isActive == true) return
        if (trendingLoaded && !force) return
        trendJob = viewModelScope.launch {
            if (force || _trending.value !is UiState.Ready) _trending.value = UiState.Loading
            runCatching { InnerTube.trendingVideos() }
                .onSuccess {
                    trendingLoaded = it.isNotEmpty()
                    _trending.value = if (it.isEmpty()) UiState.Failed("인기 영상을 불러오지 못했습니다") else UiState.Ready(it)
                }
                .onFailure { error ->
                    error.rethrowIfCancellation()
                    _trending.value = UiState.Failed(error.message ?: "네트워크 오류")
                }
        }
    }

    fun setMusicSearch(method: MusicSearch) {
        settings.setMusicSearch(method)
        // The next search follows the new catalogue; a result already on screen stays.
        if (_mode.value == SearchMode.MUSIC && _query.value.isNotBlank()) scheduleSearch(immediate = true)
    }

    fun dismissSearchNotice() {
        _searchNotice.value = null
    }

    fun dismissLibraryNotice() {
        _libraryNotice.value = null
    }

    fun setMode(mode: SearchMode) {
        if (_mode.value == mode) return
        _mode.value = mode
        // v2.15.10: the tab and the query were shown a moment ago - restore its rows in 0ms
        // from the view state map while the fresh answer (if any) is asked for.
        val q = _query.value.trim()
        if (q.isNotBlank() && mode != SearchMode.LYRICS) {
            val method = if (mode == SearchMode.YOUTUBE) _ytFilter.value.name else settings.musicSearch.value.name
            viewStateMap.get(mode.name, method, q)?.let { cached ->
                _searchForQuery.value = q
                _search.value = UiState.Ready(cached)
            }
            scheduleSearch(immediate = true)
        }
    }

    fun setYtFilter(filter: YouTubeSource.Filter) {
        if (_ytFilter.value == filter) return
        _ytFilter.value = filter
        if (_mode.value == SearchMode.YOUTUBE && _query.value.isNotBlank()) scheduleSearch(immediate = true)
    }

    fun onQueryChange(value: String) {
        _query.value = value
        // The local suggestions answer synchronously on the field's own query (0ms).
        if (value.isBlank()) {
            searchJob?.cancel()
            prefetchPageJob?.cancel()
            _searchForQuery.value = ""
            _search.value = UiState.Idle
            if (musicYoutubeQuery != null) resetMusicYoutube()
            return
        }
        // v2.15.35: the Music 유튜브 chip's rows belong to the query they were fetched for.
        if (musicYoutubeQuery != null && musicYoutubeQuery != value.trim()) resetMusicYoutube()
        // v2.15.10: the auto-complete lookups of a typing burst are debounced at 120ms;
        // the main search on submit uses 180ms (see submitSearch).
        scheduleSearch(debounceMs = SEARCH_DEBOUNCE_SUGGEST_MS)
    }

    fun submitSearch() {
        if (_query.value.isBlank()) return
        rememberSearch(_query.value)
        markSearchSubmitted()
        if (_mode.value == SearchMode.LYRICS) {
            searchLyrics(_query.value)
            return
        }
        scheduleSearch(debounceMs = SEARCH_DEBOUNCE_API_MS)
    }

    /**
     * Whether the search key has been pressed for the words in the field.
     *
     * The 탐색 tab draws the typing page or the results page by this one flag. It lives here
     * so a tab change, a recomposition or a return from the player cannot turn the results
     * back into the typing page - the bug where the exact result and the artist row seemed
     * to sit on "another page" (v2.8.0).
     */
    private val _searchSubmitted = MutableStateFlow(false)
    val searchSubmitted: StateFlow<Boolean> = _searchSubmitted.asStateFlow()

    /**
     * v2.15.35: the Music tab's own 유튜브 chip results. Kept apart from `_search` so the
     * 전체 music results can never mix a YouTube video row in; fetched only when the chip
     * is selected (or its search is submitted while selected).
     */
    private val _musicYoutube = MutableStateFlow<UiState<com.velomusic.app.data.SearchResults>>(UiState.Idle)
    val musicYoutube: StateFlow<UiState<com.velomusic.app.data.SearchResults>> = _musicYoutube.asStateFlow()
    private var musicYoutubeQuery: String? = null
    private var musicYoutubeJob: Job? = null

    fun resetMusicYoutube() {
        musicYoutubeJob?.cancel()
        musicYoutubeQuery = null
        _musicYoutube.value = UiState.Idle
    }

    /** Fetches YouTube video results for the Music tab's 유튜브 chip. */
    fun loadMusicYoutube(query: String, force: Boolean = false) {
        val q = query.trim()
        if (q.isEmpty()) {
            _musicYoutube.value = UiState.Idle
            return
        }
        if (!force) {
            val current = _musicYoutube.value
            if (musicYoutubeQuery == q && current is UiState.Ready) return
            if (musicYoutubeQuery == q && musicYoutubeJob?.isActive == true) return
        }
        musicYoutubeJob?.cancel()
        musicYoutubeQuery = q
        musicYoutubeJob = viewModelScope.launch {
            _musicYoutube.value = UiState.Loading
            val result = runCatchingCancellable {
                withContext(Dispatchers.IO) { youtubeSearch(q, YouTubeSource.Filter.VIDEOS) }
            }
            if (q != _query.value.trim() || _mode.value != SearchMode.MUSIC) return@launch
            _musicYoutube.value = result.fold(
                onSuccess = { r ->
                    val videos = r.videos.filter { it.kind != com.velomusic.app.data.TrackKind.SHORT }
                    if (videos.isEmpty()) UiState.Failed("유튜브 검색 결과가 없습니다")
                    else UiState.Ready(com.velomusic.app.data.SearchResults(videos = videos))
                },
                onFailure = { e ->
                    e.rethrowIfCancellation()
                    UiState.Failed(e.message ?: "유튜브 검색에 실패했습니다")
                }
            )
        }
    }

    fun markSearchSubmitted() {
        _searchSubmitted.value = true
    }

    fun clearSearchSubmitted() {
        _searchSubmitted.value = false
    }

    /** Searches the words themselves, on a line typed from memory. */
    fun searchLyrics(query: String) {
        val q = query.trim()
        lyricsJob?.cancel()
        if (q.length < 2) {
            _lyrics.value = UiState.Idle
            return
        }
        lyricsJob = viewModelScope.launch {
            _lyrics.value = UiState.Loading
            // Cancellation (the words changed, a new lyric search began) is rethrown by
            // this helper, so a cancelled job can never draw "… was cancelled" as the answer.
            val hits = runCatchingCancellable { withTimeout(20_000) { LyricsSearch.search(q) } }
                .getOrDefault(emptyList())
            _lyrics.value = if (hits.isEmpty()) UiState.Failed("가사를 찾지 못했습니다") else UiState.Ready(hits)
        }
    }

    // v2.15.9: reads `isCompleted` / `getCompleted()` of the artist and mood lookups so the
    // early rows can carry what is already in hand.
    @kotlin.OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    private fun scheduleSearch(immediate: Boolean = false, debounceMs: Long = SEARCH_DEBOUNCE_API_MS) {
        searchJob?.cancel()
        prefetchPageJob?.cancel()
        val q = _query.value.trim()
        if (q.isEmpty()) {
            _searchForQuery.value = ""
            _search.value = UiState.Idle
            return
        }
        // The artists of the listener's own shelves, read once per search: the rows they play
        // are what a one-word search for a song is really asking for (v2.10.0).
        val tasteKeys = runCatching {
            com.velomusic.app.data.SearchFill.tasteKeys(
                library.state.value.favorites,
                library.state.value.recent
            )
        }.getOrDefault(emptySet())
        matchJob?.cancel()
        // v2.15.10: a lookup of the previous query's rows is stale from here on too.
        localizeSearchJob?.cancel()
        val waitMs = if (immediate) 0L else debounceMs
        searchJob = viewModelScope.launch {
            if (waitMs > 0L) delay(waitMs)
            // A newer query already arrived while this one was waiting out its debounce.
            if (q != _query.value.trim()) return@launch
            _searchForQuery.value = q
            _search.value = UiState.Loading
            _searchNotice.value = null
            val mode = _mode.value
            val method = settings.musicSearch.value
            val cacheMethod = if (mode == SearchMode.YOUTUBE) _ytFilter.value.name else method.name
            // v2.15.10: tab/query view state first - switching tabs or stepping back to a
            // query shown a moment ago restores its rows in 0ms with no network wait.
            viewStateMap.get(mode.name, cacheMethod, q)?.let { cached ->
                _searchForQuery.value = q
                _search.value = UiState.Ready(cached)
                return@launch
            }
            // v2.15.9: the same words asked again within five minutes answer from memory at
            // once, instead of asking every store again.
            searchCache.get(mode.name, cacheMethod, q)?.let { cached ->
                _searchForQuery.value = q
                _search.value = UiState.Ready(cached)
                return@launch
            }
            // runCatchingCancellable, not runCatching (v2.15.2): a newer search or a changed
            // query cancels this job, and that CancellationException must end the job here
            // instead of landing in onFailure as the error message (R8 left "w0 was cancelled"
            // on the search page with a 다시 시도 button).
            runCatchingCancellable {
                if (mode == SearchMode.MUSIC) {
                    coroutineScope {
                        // v2.15.9: artists no longer block the songs. They are asked in the same
                        // round as everything else and join the page when they answer; the
                        // songs no longer wait behind them.
                        val artists = async {
                            runCatchingCancellable {
                                withTimeout(ITUNES_ARTIST_TIMEOUT_MS) { ITunes.artistSearch(q, 6) }
                            }.getOrDefault(emptyList())
                        }
                        // Playlists other people made are searched beside the songs; a
                        // playlist is a way into a whole mood in one tap.
                        val people = async {
                            runCatchingCancellable {
                                withTimeout(PLAYLIST_SEARCH_TIMEOUT_MS) {
                                    YouTubeSource.search(q, YouTubeSource.Filter.PLAYLISTS)
                                }
                            }.getOrNull()?.playlists.orEmpty()
                        }
                        // A query that names a mood ("크리스마스") is answered by the mood
                        // first: songs of the day come before a literal title match.
                        val mood = com.velomusic.app.data.Moods.ofQuery(q)
                        val moodDeferred: kotlinx.coroutines.Deferred<List<Track>>? = if (mood == null) null else async {
                            runCatchingCancellable {
                                withTimeout(MOOD_TIMEOUT_MS) { ITunes.search(mood.search, 15) }
                            }.getOrDefault(emptyList())
                        }

                        // The rows that can be shown before the store answers: the same gates
                        // the final list passes (a live cut, an instrumental, a Japanese
                        // release of a Korean song, the same song twice, the listener's taste).
                        fun shape(rows: List<Track>, moodRows: List<Track>): List<Track> {
                            val base = when {
                                mood == null -> rows
                                moodRows.isEmpty() && rows.isEmpty() -> emptyList()
                                moodRows.isEmpty() -> com.velomusic.app.data.Moods.reorder(q, rows)
                                else -> com.velomusic.app.data.Moods.reorder(
                                    q,
                                    (moodRows + rows).distinctBy { it.title.lowercase().trim() + "|" + it.artist.lowercase().trim() }
                                )
                            }
                            return base
                                // A store's own live album ("… (Live)") is a real release, but it
                                // is not what the listener typed unless they typed "live" too: a
                                // search is answered with the studio recording (v2.0.2).
                                .filter {
                                    !com.velomusic.app.net.OfficialAudio.isStage(it.title, it.artist, q) &&
                                        !com.velomusic.app.net.OfficialAudio.isInstrumental(it.title, it.artist, q)
                                }
                                // The Korean original before a Japanese or English release of
                                // the same song (v2.8.0).
                                .let { com.velomusic.app.net.OfficialAudio.preferOriginal(it) }
                                // One row per song (v2.10.0).
                                .let { com.velomusic.app.data.SongIdentity.distinct(it) }
                                // The artists the listener plays come first among the rows whose
                                // title is the words typed.
                                .let { com.velomusic.app.data.SearchFill.promote(it, q, tasteKeys) }
                        }

                        fun moodRowsNow(): List<Track> =
                            moodDeferred?.takeIf { it.isCompleted }
                                ?.let { it.getCompleted() }
                                .orEmpty()

                        // v2.15.9: show the first real rows immediately (progressive rendering).
                        // The same query/mode/method guard as a finished search: a stale answer
                        // from an older search can never overwrite a newer query.
                        fun publishEarly(rows: List<Track>) {
                            if (rows.isEmpty()) return
                            if (q != _query.value.trim() || mode != _mode.value ||
                                method != settings.musicSearch.value
                            ) return
                            val shaped = shape(rows, moodRowsNow())
                            if (shaped.isEmpty()) return
                            val shownArtists = if (artists.isCompleted) {
                                artists.getCompleted()
                            } else emptyList()
                            _searchForQuery.value = q
                            _search.value = UiState.Ready(SearchPayload(music = shaped, artists = shownArtists))
                        }

                        val initial = when (method) {
                            MusicSearch.ITUNES_MATCH -> {
                                // v2.15.12: the two primary sources, in the same round. The
                                // visible list is the official store answer (iTunes US with
                                // Korean lookup, Deezer as the second official store); the
                                // www.youtube.com WEB rows are used only in memory to give each
                                // store row its playable video id (CatalogueMerge.matchStoreRows)
                                // — a fan lyric uploader (웅키, 알파, 트렌디 TRENDY) never becomes
                                // a row of the list.
                                val webDeferred = async {
                                    val primary = runCatchingCancellable {
                                        withTimeout(WEB_CATALOGUE_TIMEOUT_MS) { InnerTube.webSearch(q, limit = 30) }
                                    }.getOrDefault(emptyList())
                                    // v2.15.12 한글→영문 아티스트 검색: "시스템 서울" → "system seoul".
                                    // The same answer of the alias is asked in parallel (not after), so
                                    // the Korean search takes no longer than before.
                                    val aliasTerms = ArtistAliases.dictionaryTerms(q)
                                    if (aliasTerms.isEmpty()) return@async primary
                                    val aliasAnswers = aliasTerms.map { term ->
                                        async {
                                            runCatchingCancellable {
                                                withTimeout(WEB_CATALOGUE_TIMEOUT_MS) { InnerTube.webSearch(term, limit = 20) }
                                            }.getOrDefault(emptyList())
                                        }
                                    }
                                    primary + aliasAnswers.awaitAll().flatten()
                                }
                                // The optional YouTube Music catalogue: short budget, no retry.
                                val musicDeferred = async {
                                    runCatchingCancellable {
                                        withTimeoutOrNull(MUSIC_CATALOGUE_FAST_MS) { InnerTube.musicSearch(q) }
                                    }.getOrNull().orEmpty()
                                }
                                // The taste pass runs beside them: the words typed plus an artist of
                                // the listener's own library finds songs the store's popularity order
                                // leaves out (v2.10.0).
                                val taste = async {
                                    runCatchingCancellable {
                                        withTimeout(TASTE_TIMEOUT_MS) {
                                            val phrases = com.velomusic.app.data.SearchFill
                                                .tastePhrases(q, tasteLibrary())
                                            if (phrases.isEmpty()) emptyList()
                                            else phrases.flatMap { phrase ->
                                                runCatchingCancellable { youtubeMusicSearch(phrase) }
                                                    .getOrDefault(emptyList())
                                            }
                                        }
                                    }.getOrDefault(emptyList())
                                }
                                // The official store: iTunes (US with Korean lookup). A failure is
                                // not the end of the search — Deezer and then YouTube answer.
                                val store = async {
                                    runCatchingCancellable {
                                        withTimeout(ITUNES_SEARCH_TIMEOUT_MS) { ITunes.search(q, 50) }
                                    }
                                }
                                val storeResult = store.await()
                                val fromStore = storeResult.getOrNull().orEmpty()
                                val webRows = webDeferred.await()
                                    .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
                                    .filter { com.velomusic.app.net.OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
                                    .distinctBy { it.id }
                                if (fromStore.isNotEmpty()) {
                                    val base = com.velomusic.app.data.CatalogueMerge.matchStoreRows(fromStore, webRows)
                                    // Progressive rendering: the primary answer is on screen now,
                                    // while the optional catalogue and the taste rows travel.
                                    publishEarly(base)
                                    val musicRows = musicDeferred.await()
                                    InnerTube.continuationFor(q)?.let { searchContinuation = it }
                                    val extra = taste.await()
                                        .filter { it.id.length == 11 && it.kind != TrackKind.SHORT }
                                        .filter { com.velomusic.app.net.OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
                                    // The optional YouTube Music catalogue and the taste pass may
                                    // carry the upload id of a store row the plain WEB answer did
                                    // not have. They only complete a store row's id: no YouTube row
                                    // joins the visible list.
                                    val pool = webRows + musicRows + extra
                                    val completed = com.velomusic.app.data.CatalogueMerge.matchStoreRows(base, pool)
                                    SearchPayload(music = completed)
                                } else {
                                    // iTunes answered with nothing. Deezer is the second official
                                    // store; only when both official stores are empty does the
                                    // YouTube fallback answer.
                                    val deezer = runCatchingCancellable {
                                        withTimeout(DEEZER_TIMEOUT_MS) {
                                            com.velomusic.app.net.Deezer.search(q, 25)
                                        }
                                    }.getOrDefault(emptyList())
                                    if (deezer.isNotEmpty()) {
                                        publishEarly(deezer)
                                        SearchPayload(music = deezer)
                                    } else {
                                        val musicRows = musicDeferred.await()
                                        InnerTube.continuationFor(q)?.let { searchContinuation = it }
                                        val webFallback = com.velomusic.app.data.CatalogueMerge.webCatalogue(q, webRows)
                                        val fallback = if (musicRows.isNotEmpty()) musicRows else webFallback
                                        if (fallback.isNotEmpty()) {
                                            publishEarly(fallback)
                                            SearchPayload(music = fallback)
                                        } else {
                                            val fromYouTube = youtubeMusicSearch(q)
                                                .let { com.velomusic.app.data.CatalogueMerge.officializeRows(it) }
                                            publishEarly(fromYouTube)
                                            when {
                                                fromYouTube.isNotEmpty() -> {
                                                    _searchNotice.value =
                                                        "음원 DB가 응답하지 않아 유튜브에서 찾았습니다"
                                                    SearchPayload(music = fromYouTube)
                                                }
                                                // Neither source answered with a song: only now is the
                                                // search itself a failure, and the store's own error is
                                                // the one worth showing.
                                                storeResult.isFailure -> throw storeResult.exceptionOrNull()
                                                    ?: IllegalStateException("검색에 실패했습니다")
                                                else -> SearchPayload(music = emptyList())
                                            }
                                        }
                                    }
                                }
                            }
                            MusicSearch.YOUTUBE_AUDIO -> {
                                val fromYouTube = youtubeMusicSearch(q)
                                publishEarly(fromYouTube)
                                SearchPayload(music = fromYouTube, artists = artists.await())
                            }
                            MusicSearch.YOUTUBE_MUSIC -> {
                                var fromMusic = runCatchingCancellable {
                                    withTimeout(MUSIC_CATALOGUE_TIMEOUT_MS) { InnerTube.musicSearch(q) }
                                }.getOrNull().orEmpty()
                                // A short retry, then the other official catalogues, before
                                // the general YouTube search (v2.15.5).
                                if (fromMusic.isEmpty()) {
                                    fromMusic = runCatchingCancellable {
                                        withTimeout(MUSIC_CATALOGUE_RETRY_MS) { InnerTube.musicSearch(q) }
                                    }.getOrDefault(emptyList())
                                }
                                if (fromMusic.isEmpty()) {
                                    fromMusic = runCatchingCancellable {
                                        withTimeout(DEEZER_TIMEOUT_MS) {
                                            com.velomusic.app.net.Deezer.search(q, 25)
                                        }
                                    }.getOrDefault(emptyList())
                                }
                                if (fromMusic.isNotEmpty()) {
                                    publishEarly(fromMusic)
                                    SearchPayload(music = fromMusic, artists = artists.await())
                                } else {
                                    _searchNotice.value =
                                        "유튜브 뮤직 검색이 응답하지 않아 유튜브 검색으로 대신했습니다"
                                    val fromYouTube = youtubeMusicSearch(q)
                                    publishEarly(fromYouTube)
                                    SearchPayload(music = fromYouTube, artists = artists.await())
                                }
                            }
                        }
                        val moodRows = moodDeferred?.await().orEmpty()
                        val merged = shape(initial.music, moodRows)
                        initial.copy(music = merged, playlists = people.await())
                    }
                } else if (mode == SearchMode.PLAYLISTS) {
                    // A search for playlists shows playlists only: the listener asked for
                    // a list, not for songs that happen to be in one (v2.5.0).
                    val found = youtubeSearch(q, YouTubeSource.Filter.PLAYLISTS)
                    SearchPayload(playlists = found.playlists)
                } else {
                    val yt = youtubeSearch(q, _ytFilter.value)
                    SearchPayload(youtube = yt)
                }
            }.onSuccess { payload ->
                // v2.15.10: a late answer for an older query (the listener typed on) must
                // never replace the page of the query that is on screen now.
                if (q != _query.value.trim() || mode != _mode.value) return@launch
                val empty = payload.music.isEmpty() && payload.artists.isEmpty() &&
                    payload.playlists.isEmpty() &&
                    payload.youtube.videos.isEmpty() &&
                    payload.youtube.channels.isEmpty() && payload.youtube.playlists.isEmpty()
                // v2.15.9: a real answer is kept for five minutes so the same search opens at once
                // the next time.
                if (!empty && q == _query.value.trim() && mode == _mode.value) {
                    searchCache.put(mode.name, cacheMethod, q, payload)
                    viewStateMap.put(mode.name, cacheMethod, q, payload.copy(forQuery = q))
                }
                _searchForQuery.value = q
                _search.value = if (empty) UiState.Failed("결과가 없습니다") else UiState.Ready(payload.copy(forQuery = q))
                if (mode == SearchMode.MUSIC && method == MusicSearch.ITUNES_MATCH && payload.music.isNotEmpty()) {
                    startMatching(q, payload.music)
                }
                // A YouTube answer carries the upload's English title; show the Korean one
                // when the store knows this recording, a few rows at a time (v2.0.0).
                if (payload.music.any { needsKorean(it.title) }) {
                    localizeSearchRows(q, payload.music)
                }
            }.onFailure { error ->
                // A cancelled job (a newer search, a changed query) must not draw an error.
                error.rethrowIfCancellation()
                if (q != _query.value.trim() || mode != _mode.value) return@launch
                _searchForQuery.value = q
                _search.value = UiState.Failed(error.message ?: "검색에 실패했습니다")
            }
        }
    }

    /**
     * v2.15.10: asks for the next YouTube Music page of the current query when the bottom of
     * the result list comes into view ([com.velomusic.app.data.PaginationPrefetch]).
     */
    fun prefetchNextPage() {
        val q = _query.value.trim()
        val token = searchContinuation ?: return
        if (q.isEmpty() || _mode.value != SearchMode.MUSIC) return
        if (prefetchPageJob?.isActive == true) return
        val mode = _mode.value
        prefetchPageJob = viewModelScope.launch {
            val page = runCatchingCancellable {
                withTimeout(MUSIC_CATALOGUE_RETRY_MS) { InnerTube.musicSearchPage(q, InnerTube.SONGS, token) }
            }.getOrNull() ?: return@launch
            if (q != _query.value.trim() || mode != _mode.value) return@launch
            searchContinuation = page.continuation
            val current = _search.value as? UiState.Ready ?: return@launch
            val existingIds = current.data.music.mapTo(HashSet()) { it.id }
            val existingKeys = current.data.music.mapTo(HashSet()) { com.velomusic.app.data.SongIdentity.key(it) }
            val add = page.tracks
                .filter { it.id.length == 11 && it.id !in existingIds }
                .filter { com.velomusic.app.net.OfficialAudio.isSearchableSong(it.title, it.sourceChannel ?: it.artist, q) }
                .filter { com.velomusic.app.data.SongIdentity.key(it) !in existingKeys }
                .distinctBy { it.id }
            if (add.isEmpty()) return@launch
            _searchForQuery.value = q
            _search.value = UiState.Ready(current.data.copy(music = current.data.music + add, forQuery = q))
        }
    }

    /**
     * The YouTube fallback of a music search: one source, one budget, and an empty answer
     * instead of an exception, because it is already the second chance.
     */
    private suspend fun youtubeMusicSearch(q: String): List<Track> = runCatchingCancellable {
        withTimeout(YOUTUBE_FALLBACK_TIMEOUT_MS) { YouTubeSource.musicSearch(q) }
    }.getOrDefault(emptyList())

    /** The rows of the listener's library the taste pass reads: liked first, then recent. */
    private fun tasteLibrary(): List<Track> {
        val st = library.state.value
        return (st.favorites + st.recent).distinctBy { it.id }.take(120)
    }

    /** The rows of [extra] whose title is exactly the words typed, for the results list. */
    private fun fillExact(query: String, rows: List<Track>, extra: List<Track>): List<Track> =
        com.velomusic.app.data.SearchFill.exactTitle(query, rows, extra)

    /**
     * The YouTube tab's search, tried twice.
     *
     * A search is a single request to one endpoint, and YouTube answers a burst of them with
     * a reset connection or a 5xx often enough that one lost attempt read as "검색에 실패했습니다"
     * while the very next tap found everything. The second attempt is a fresh request, and a
     * second failure is a real failure.
     */
    private suspend fun youtubeSearch(q: String, filter: YouTubeSource.Filter): SearchResults =
        runCatchingCancellable { withTimeout(15_000) { YouTubeSource.search(q, filter) } }
            .recoverCatching { withTimeout(15_000) { YouTubeSource.search(q, filter) } }
            .getOrThrow()

    /**
     * Turns catalogue rows into playable rows in the background. Each result keeps its
     * catalogue cover and length; only the id changes to the YouTube video that has the
     * audio. The list is updated as matches arrive, so nothing waits for the whole page.
     */
    private fun startMatching(query: String, songs: List<Track>) {
        matchJob?.cancel()
        matchJob = viewModelScope.launch {
            val targets = songs.filter { it.needsMatch }.take(20)
            targets.chunked(4).forEach { chunk ->
                val results = coroutineScope {
                    chunk.map { song ->
                        async {
                            song to runCatchingCancellable { ITunes.match(song) }.getOrNull()
                        }
                    }.awaitAll()
                }
                val current = _search.value
                if (query != _query.value.trim() || current !is UiState.Ready) return@launch
                val byOldId = results.mapNotNull { (song, matched) ->
                    matched?.let { song.id to it } ?: (song.id to song)
                }.toMap()
                _search.value = UiState.Ready(
                    current.data.copy(
                        music = current.data.music.map { row -> byOldId[row.id] ?: row }
                    )
                )
            }
        }
    }

    /**
     * A background pass that turns already-saved English titles into the Korean spelling.
     *
     * Rows saved before the Korean store answered still carry "How to be mine" while the
     * Korean store knows the same track id as "내꺼 하는 법". The song was retitled when it
     * played; this walks the whole library once at start-up instead, so the playlist and
     * the liked list are already Korean before anything is tapped. Only rows whose id is a
     * catalogue id and whose title carries no Korean are asked, a few at a time, so nothing
     * is stormed and nothing already correct is touched.
     */
    fun localizeSavedTitles() {
        if (localizeJob?.isActive == true) return
        localizeJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val st = library.state.value
            val rows = (st.favorites + st.recent + st.playlists.flatMap { it.tracks } +
                st.downloads.map { it.track })
                .filter { it.id.startsWith("itunes:") && needsKorean(it.title) }
                .distinctBy { it.id }
                .take(MAX_LOCALIZE_PER_PASS)
            for (row in rows) {
                val korean = runCatching { ITunes.koreanVersion(row) }.getOrNull() ?: continue
                if (needsKorean(korean.title)) continue
                library.retitle(row.id, korean.title, korean.artist, korean.album, korean.thumbnail)
                com.velomusic.app.data.SongIdentity.learnTitles(
                    row.title, korean.title, row.artist, korean.artist
                )
                delay(220)
            }
        }
    }

    private var localizeJob: Job? = null

    private var localizeSearchJob: Job? = null

    /**
     * Puts the Korean name on search rows that came in English.
     *
     * A YouTube search answers under the upload's spelling; the Korean store knows the same
     * recording's Korean name. Only a row that is really the same artist and length is
     * retitled, so a cover version's Korean upload never replaces the song the listener
     * searched for.
     */
    private fun localizeSearchRows(query: String, rows: List<Track>) {
        localizeSearchJob?.cancel()
        localizeSearchJob = viewModelScope.launch(Dispatchers.IO) {
            val targets = rows.filter { needsKorean(it.title) }.take(10)
            if (targets.isEmpty()) return@launch
            val renamed = HashMap<String, Track>()
            targets.forEach { row ->
                val korean = runCatchingCancellable { ITunes.koreanFor(row) }.getOrNull()
                if (korean != null && korean.title != row.title) {
                    renamed[row.id] = row.copy(
                        title = korean.title,
                        artist = korean.artist,
                        album = korean.album ?: row.album,
                        thumbnail = row.thumbnail ?: korean.thumbnail,
                        // The English title stays as the second search key for the stream.
                        alias = row.alias ?: listOf(row.title, row.artist)
                            .filter { it.isNotBlank() }
                            .joinToString(" "),
                        // The store's row does not carry the YouTube id: keep it.
                        id = row.id,
                        match = row.match
                    )
                    OfficialSources.remember(korean)
                    com.velomusic.app.data.SongIdentity.learnTitles(
                        row.title, korean.title, row.artist, korean.artist
                    )
                }
                delay(120)
            }
            if (renamed.isEmpty() || query != _query.value.trim()) return@launch
            val current = _search.value
            if (current is UiState.Ready) {
                _search.value = UiState.Ready(
                    current.data.copy(
                        music = current.data.music.map { renamed[it.id] ?: it }
                    )
                )
            }
        }
    }

    /** Resolves one catalogue row right before it plays, if the background matcher missed it. */
    suspend fun resolveForPlayback(track: Track): Track {
        if (track.isLocal) return track
        // A row saved while the US store's English spelling was all there was is corrected
        // here: the Korean store knows the same recording, and the saved copies (likes,
        // playlists, history) are rewritten with it before the song starts. Any row now,
        // not only a catalogue id one: a YouTube search answer carries the upload's English
        // title too.
        val korean = runCatching { kotlinx.coroutines.withContext(Dispatchers.IO) { ITunes.koreanForQuick(track) } }.getOrNull()
        val current = if (korean != null) {
            runCatching {
                library.retitle(track.id, korean.title, korean.artist, korean.album, korean.thumbnail)
            }
            track.copy(
                title = korean.title,
                artist = korean.artist,
                album = korean.album ?: track.album,
                thumbnail = track.thumbnail ?: korean.thumbnail,
                // A chart row carries no length; the Korean record knows it, and the length
                // is what finds the same recording under its other (English) name.
                durationSec = if (track.durationSec > 0) track.durationSec else korean.durationSec,
                match = listOf(korean.title, korean.artist).filter { it.isNotBlank() }.joinToString(" "),
                // The name the row came in under is kept as the second search phrase.
                alias = track.alias ?: listOf(track.title, track.artist)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
            )
        } else {
            track
        }
        // One song, one recording: whatever shelf this row came from, it plays the upload
        // the app has already settled on for this song; if there is none yet, the official
        // one is found now and remembered for every other shelf (v2.0.0).
        val official = officialFor(current, allowNetwork = true)
        return official ?: if (current.needsMatch) {
            // A tap on a row is an explicit request: a "nothing found" from before is
            // asked about again, so a minute of bad network does not make the song dead.
            (ITunes.match(current, ignoreNegative = true) ?: current.copy(match = null, id = current.id))
        } else current
    }

    /**
     * The official recording of [row]: from the remembered map, from the row itself when it
     * already is the label's audio, or - when [allowNetwork] - from a search.
     */
    private suspend fun officialFor(row: Track, allowNetwork: Boolean): Track? {
        if (row.isLocal) return row
        OfficialSources.entryFor(row)?.let { return it.toTrack(row) }
        if (OfficialSources.isOfficial(row)) {
            OfficialSources.remember(row)
            return row
        }
        if (!allowNetwork) return null
        val matched = if (row.needsMatch) {
            runCatching { ITunes.match(row, ignoreNegative = true) }.getOrNull()
        } else null
        if (matched != null && !matched.needsMatch) {
            OfficialSources.remember(matched)
            return matched
        }
        return runCatching {
            // The official catalogue first, the general YouTube search only as the second
            // place to look - and even there only the rows the gate vouches for (v2.0.2).
            OfficialSources.resolve(row) { phrase ->
                InnerTube.officialSongSearch(phrase, limit = 12)
            }
        }.getOrNull()
    }

    private var officialJob: Job? = null

    /**
     * One quiet pass over the library: Korean titles, then the one official upload of each
     * song, rewriting every saved copy (likes, history, playlists, downloads) in place.
     *
     * Rows already settled are only mapped in memory; a bounded number of unknown rows are
     * looked up on the network, a few at a time, so a first launch after this update does
     * not storm the stores. The pass is remembered as done only when it completes, so an
     * interrupted one simply continues next time - the work is idempotent.
     */
    private fun maintainLibrary() {
        if (officialJob?.isActive == true) return
        if (OfficialSources.isMigrated()) return
        officialJob = viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                // v7 (2.14.7): the rule that chooses a song's upload changed again - a name
                // is compared across its scripts and the row's album decides between two
                // releases of one song - so the answers of the old rule are forgotten once
                // and settled again below. The emptying is remembered by itself, so a pass
                // that needs more than one launch never throws away the work it has already
                // done on the previous one.
                if (!OfficialSources.isForgotten()) {
                    OfficialSources.forgetAll()
                    OfficialSources.markForgotten()
                }
                val st = library.state.value
                val rows = (st.favorites + st.recent +
                    st.playlists.flatMap { it.tracks } + st.downloads.map { it.track })
                    .filter { !it.isLocal && it.title.isNotBlank() && it.kind == TrackKind.MUSIC }
                    .distinctBy { SongIdentity.key(it.title, it.artist) }
                var lookups = 0
                // Rows this pass could not look up for want of its budget. The pass is only
                // done when there are none: a library larger than the budget is finished over
                // the following launches, instead of every row past the budget keeping the
                // answer the old rule gave it (v2.14.7).
                var unanswered = 0
                // Rows that were moved to another upload: their old id's cached audio is
                // dropped, so the device does not keep a live stage it will never play.
                val replacedIds = ArrayList<String>()
                // Keyed by the song, not by the row's id: the same song can sit in four
                // lists under four different videos, and one answer settles all of them.
                val settled = HashMap<String, Track>()
                for (row in rows) {
                    var current = row
                    if (needsKorean(current.title)) {
                        runCatching { ITunes.koreanFor(current) }.getOrNull()?.let { korean ->
                            runCatching {
                                library.retitle(
                                    current.id,
                                    korean.title,
                                    korean.artist,
                                    korean.album,
                                    korean.thumbnail
                                )
                            }
                            current = current.copy(
                                title = korean.title,
                                artist = korean.artist,
                                album = korean.album ?: current.album,
                                thumbnail = current.thumbnail ?: korean.thumbnail,
                                durationSec = if (current.durationSec > 0) current.durationSec else korean.durationSec,
                                alias = current.alias ?: listOf(current.title, current.artist)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                            )
                        }
                    }
                    // A row that is already settled - read from the map, or the recording
                    // itself - costs no request, so it neither spends the budget nor counts
                    // as unanswered.
                    val known = OfficialSources.entryFor(current) != null ||
                        OfficialSources.isOfficial(current)
                    val allowed = known || lookups < MAX_OFFICIAL_LOOKUPS
                    if (!allowed) unanswered++
                    val official = runCatching { officialFor(current, allowNetwork = allowed) }.getOrNull()
                    if (!known && allowed) lookups++
                    val next = official ?: current
                    if (next.id != row.id) replacedIds += row.id
                    if (next.id != row.id || next.title != row.title || next.durationSec != row.durationSec) {
                        val key = SongIdentity.key(row.title, row.artist)
                        val previous = settled[key]
                        // A row that is really the label's own audio is the better answer
                        // than one that only had a search result.
                        if (previous == null || OfficialSources.isOfficial(next)) {
                            settled[key] = next
                        }
                    }
                    delay(90)
                }
                if (settled.isNotEmpty()) {
                    library.rewriteTracks { existing ->
                        val hit = settled[SongIdentity.key(existing.title, existing.artist)]
                        if (hit == null) existing
                        else hit.copy(
                            // Keep a local copy's own path; this pass is for streams.
                            localPath = existing.localPath
                        )
                    }
                }
                // The audio the device kept for the replaced uploads is not the song any
                // more: dropping it is what turns a cached live stage into the official
                // recording on the next play (v2.4.0).
                if (replacedIds.isNotEmpty()) {
                    val app = getApplication<Application>()
                    replacedIds.distinct().forEach { old ->
                        runCatching { PlaybackCache.forget(app, old) }
                    }
                }
                // A pass that ran out of lookups has not finished; it starts again on the next
                // launch, from the map it has already filled (v2.14.7).
                if (unanswered == 0) OfficialSources.markMigrated()
                // The rest of the library (rows this pass did not reach) gets the same
                // Korean-title pass the app already ran at start-up.
                localizeSavedTitles()
            }
        }
    }

    fun retrySearch() = scheduleSearch(immediate = true)

    /**
     * The signed-in library: subscriptions, saved playlists and liked songs. Only asked
     * for while an account is attached, and re-asked when the account changes.
     */
    fun loadYouTubeLibrary(force: Boolean = false) {
        if (!YouTubeAuth.isSignedIn()) {
            _ytLibrary.value = UiState.Idle
            ytLibraryLoaded = false
            return
        }
        if (ytLibraryJob?.isActive == true) return
        if (ytLibraryLoaded && !force) return
        ytLibraryJob = viewModelScope.launch {
            if (force || _ytLibrary.value !is UiState.Ready) _ytLibrary.value = UiState.Loading
            runCatching {
                // The web library is read first: it answers from a Korean address without a
                // VPN and holds every playlist of the account, including the ordinary
                // YouTube ones that were never opened in YouTube Music.
                val cards = InnerTube.accountPlaylists()
                val liked = InnerTube.accountLikedSongs()
                // The account's likes are the app's likes: one list, whichever app the
                // heart was pressed in.
                library.mergeFavorites(liked)
                // 나중에 볼 동영상 is a playlist of the account like any other, but it is the
                // one the listener uses while browsing YouTube, so it is mirrored first and
                // shown at the top of the 유튜브 shelf.
                val watchLater = runCatching { InnerTube.playlistTracks("WL", 300) }.getOrDefault(emptyList())
                if (watchLater.isNotEmpty()) {
                    library.syncYouTubePlaylist("WL", "나중에 볼 동영상", watchLater)
                }
                YouTubeLibrary(
                    subscriptions = runCatching { InnerTube.subscriptions() }.getOrDefault(emptyList()),
                    playlists = cards,
                    liked = liked
                )
            }.onSuccess { loaded ->
                ytLibraryLoaded = loaded.subscriptions.isNotEmpty() || loaded.playlists.isNotEmpty() || loaded.liked.isNotEmpty()
                _ytLibrary.value = if (ytLibraryLoaded) UiState.Ready(loaded) else UiState.Failed("계정의 보관함을 불러오지 못했습니다")
                // Every playlist of the account becomes a playlist of this app, in the
                // background, so the library screen is the same list with or without a VPN.
                syncAccountPlaylists(loaded.playlists, force)
            }.onFailure { error ->
                error.rethrowIfCancellation()
                _ytLibrary.value = UiState.Failed(error.message ?: "계정의 보관함을 불러오지 못했습니다")
            }
        }
    }

    /**
     * Copies every playlist of the account into the local library.
     *
     * A sync is a read of the account and a write to this device's library only: nothing
     * is changed on YouTube. Playlists already mirrored are refreshed in place under the
     * same local playlist, so the grid does not fill with copies; the account's id is the
     * key, never the name, so a hand-made playlist is never overwritten. Re-syncing the
     * same account within [SYNC_INTERVAL_MS] is skipped unless it was asked for by hand.
     */
    private fun syncAccountPlaylists(cards: List<PlaylistCard>, force: Boolean) {
        if (cards.isEmpty()) return
        if (ytSyncJob?.isActive == true) return
        ytSyncJob = viewModelScope.launch {
            val now = System.currentTimeMillis()
            val todo = cards.filter { card ->
                val id = InnerTube.playlistIdOf(card.url)
                id.isNotBlank() && (force || now - (ytSyncedAt[id] ?: 0L) > SYNC_INTERVAL_MS)
            }
            if (todo.isEmpty()) return@launch
            _ytSync.value = todo.size
            todo.chunked(2).forEach { chunk ->
                coroutineScope {
                    chunk.map { card ->
                        async {
                            val id = InnerTube.playlistIdOf(card.url)
                            val tracks = runCatching { InnerTube.playlistTracks(id) }.getOrDefault(emptyList())
                            if (tracks.isNotEmpty()) {
                                library.syncYouTubePlaylist(id, card.title, tracks)
                                ytSyncedAt[id] = System.currentTimeMillis()
                            }
                            _ytSync.update { (it - 1).coerceAtLeast(0) }
                        }
                    }.awaitAll()
                }
            }
            _ytSync.value = 0
        }
    }

    /** Called after signing out: the personalised rows go away with the session. */
    fun clearYouTubeAccount() {
        _ytLibrary.value = UiState.Idle
        ytLibraryLoaded = false
        _ytSync.value = 0
        ytSyncedAt.clear()
        homeLoaded = false
        recsLoadedFor = null
        _recommendations.value = UiState.Idle
        _shorts.value = UiState.Idle
        loadHome(force = true)
    }

    /**
     * The YouTube tab's feed. Signed in it is the account's own home algorithm; signed out
     * it falls back to the trending music videos. The shorts shelf is read alongside.
     */
    fun loadYouTubeFeed(force: Boolean = false) {
        val signed = YouTubeAuth.isSignedIn()
        val key = if (signed) "account" else "anon"
        if (!force && recsLoadedFor == key) return
        if (feedJob?.isActive == true && !force) return
        feedJob = viewModelScope.launch {
            recsLoadedFor = key
            if (force || _recommendations.value !is UiState.Ready) _recommendations.value = UiState.Loading
            val recs = runCatching {
                if (signed) InnerTube.homeRecommendations() else emptyList()
            }.getOrDefault(emptyList())
            var songs = if (recs.isNotEmpty()) recs else runCatching { InnerTube.trendingVideos() }.getOrDefault(emptyList())
            // v2.15.16: the chart playlist can come back empty too (the music charts are
            // refused on some networks). The general WEB search is the third door and still
            // answers: without it the YouTube tab showed nothing and played nothing.
            if (songs.isEmpty()) songs = runCatching { InnerTube.webFeedVideos() }.getOrDefault(emptyList())
            _recommendations.value =
                if (songs.isEmpty()) UiState.Failed("추천 영상을 불러오지 못했습니다") else UiState.Ready(songs)
            // A feed that answered nothing is asked for again the next time the tab is
            // opened, instead of holding the failure until the app is restarted.
            if (songs.isEmpty()) recsLoadedFor = null

            if (force || _shorts.value !is UiState.Ready) _shorts.value = UiState.Loading
            val clips = runCatching { InnerTube.homeShorts() }.getOrDefault(emptyList())
            _shorts.value =
                if (clips.isEmpty()) UiState.Failed("쇼츠를 불러오지 못했습니다") else UiState.Ready(clips)
        }
    }

    /**
     * Saves one of the account's YouTube playlists into the local library, so it survives
     * signing out and plays like any other local playlist.
     *
     * The list is written the moment the key is pressed and only its songs wait for the
     * answer (v2.9.3): the listener used to see nothing happen until the whole playlist had
     * travelled, and leaving the page in that second saved nothing at all.
     */
    fun importPlaylist(card: PlaylistCard) {
        if (_importingId.value != null) return
        val key = PlaylistSources.keyOf(card.url)
        val known = key.takeIf { it.isNotBlank() }
            ?.let { id -> library.state.value.playlists.firstOrNull { it.sourceId == id } }
        if (known != null) {
            _libraryNotice.value = "'${known.name}'은(는) 이미 보관함에 있습니다"
            return
        }
        val playlist = library.savePlaylist(PlaylistSources.nameOf(card.title), key)
        _libraryNotice.value = "'${playlist.name}'을(를) 보관함에 저장했습니다 · 곡을 불러오는 중"
        _importingId.value = card.url
        viewModelScope.launch {
            runCatching { YouTubeSource.playlist(card.url) }
                .onSuccess { collection ->
                    if (collection.tracks.isEmpty()) {
                        _libraryNotice.value = "가져올 곡이 없는 재생목록입니다"
                    } else {
                        library.fillPlaylist(playlist.id, collection.tracks)
                        _libraryNotice.value =
                            "'${playlist.name}' 재생목록으로 저장했습니다 · ${collection.tracks.size}곡"
                    }
                }
                .onFailure { _libraryNotice.value = it.message ?: "재생목록을 가져오지 못했습니다" }
            _importingId.value = null
        }
    }

    /**
     * Saves a playlist from search results, a recommendation card or a chart in one tap
     * (v2.9.3).
     *
     * What the listener asked for: pressing save on a playlist should put it in the library
     * at once, without opening the playlist's page first and without waiting for its songs.
     * The row appears on top of `내 재생목록` immediately, the songs follow in the background
     * under the same id, and pressing it again says it is already there instead of leaving a
     * second copy.
     */
    fun savePlaylistNow(card: PlaylistCard): Playlist {
        val key = PlaylistSources.keyOf(card.url)
        val known = key.takeIf { it.isNotBlank() }
            ?.let { id -> library.state.value.playlists.firstOrNull { it.sourceId == id } }
        if (known != null) {
            _libraryNotice.value = "'${known.name}'은(는) 이미 보관함에 있습니다"
            return known
        }
        val playlist = library.savePlaylist(PlaylistSources.nameOf(card.title), key)
        _libraryNotice.value = "'${playlist.name}'을(를) 보관함에 저장했습니다"
        if (card.url.isBlank()) return playlist
        viewModelScope.launch {
            val tracks = runCatching { YouTubeSource.playlist(card.url) }.getOrNull()?.tracks.orEmpty()
            if (tracks.isEmpty()) return@launch
            library.fillPlaylist(playlist.id, tracks)
            _libraryNotice.value = "'${playlist.name}' 저장 완료 · ${tracks.size}곡"
        }
        return playlist
    }

    /** The home's first rows, warmed so the first tap after a launch starts at once (v2.9.3). */
    private fun warmFirstRows(sections: List<MusicSection>) {
        val rows = sections.firstOrNull { it.tracks.isNotEmpty() }?.tracks.orEmpty()
        if (rows.isEmpty()) return
        runCatching { PlaybackManager.prefetchLater(context, Prefetch.firstRows(rows)) }
    }

    // ------------------------------------------------------------------
    // Artist page
    // ------------------------------------------------------------------

    private val _artist = MutableStateFlow<UiState<ArtistPage?>>(UiState.Idle)
    val artist: StateFlow<UiState<ArtistPage?>> = _artist.asStateFlow()
    /** v2.15.33: true while the artist page's own shelves are still filling in behind the page. */
    private val _artistLoading = MutableStateFlow(false)
    val artistLoading: StateFlow<Boolean> = _artistLoading.asStateFlow()
    private val artistCache = HashMap<String, ArtistPage>()
    private var artistJob: Job? = null

    /** The portraits the home's artist row uses when a song carries no cover. */
    val artistPhotos: StateFlow<Map<String, String>> = com.velomusic.app.data.ArtistPhotos.images

    private var photoJob: Job? = null

    /**
     * Looks up the official channel portrait for the artists the home is about to draw.
     *
     * One request per unknown name, never repeated in a session, and never on the main
     * thread - the row draws at once with whatever cover it has and the circles fill in as
     * the answers arrive. This is what keeps a face from appearing on the artist page and
     * not on the home for the same artist (v2.0.0).
     */
    fun warmArtistPhotos(names: List<String>) {
        if (photoJob?.isActive == true) return
        photoJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            // The faces found on earlier launches come back before anything is asked
            // (v2.14.9). v2.15.34: the stored preferences are read on the IO lane - this
            // used to run on the frame that opened the artist page.
            runCatching { com.velomusic.app.data.ArtistPhotos.attach(context) }
            val wanted = names.map { it.trim() }
                .filter { it.isNotBlank() }
                .distinctBy { com.velomusic.app.data.ArtistPhotos.key(it) }
                .filter { !com.velomusic.app.data.ArtistPhotos.wasAsked(it) }
                .take(10)
            if (wanted.isEmpty()) return@launch
            wanted.forEach { name ->
                com.velomusic.app.data.ArtistPhotos.markAsked(name)
                if (com.velomusic.app.data.ArtistPhotos.get(name) != null) return@forEach
                val url = runCatching {
                    kotlinx.coroutines.withTimeout(7_000) {
                        val channels = YouTubeSource.search(name, YouTubeSource.Filter.CHANNELS).channels
                        val norm = com.velomusic.app.net.ArtistNames.normalize(name)
                        (channels.firstOrNull { c ->
                            com.velomusic.app.net.ArtistNames.matches(name, c.name) ||
                                com.velomusic.app.net.ArtistNames.normalize(c.name).contains(norm)
                        } ?: channels.maxByOrNull { it.subscribers })?.thumbnail
                    }
                }.getOrNull()
                com.velomusic.app.data.ArtistPhotos.put(name, url)
                // A miss is not remembered across launches: a search that timed out once is
                // tried again next time instead of leaving the artist faceless for ever.
                if (url == null) com.velomusic.app.data.ArtistPhotos.forgetAsked(name)
                kotlinx.coroutines.delay(120)
            }
        }
    }

    /**
     * The artist page's content: the catalogue's songs and albums for the name, plus the
     * videos YouTube has for it. All three are asked at the same time and each is allowed
     * a short budget, so a slow video search never keeps the songs off the screen.
     */
    private val _artistPlaylists = MutableStateFlow<Map<String, List<com.velomusic.app.data.PlaylistCard>>>(emptyMap())

    /** Public playlists by other people that hold an artist, per artist name (v2.9.0). */
    val artistPlaylists: StateFlow<Map<String, List<com.velomusic.app.data.PlaylistCard>>> =
        _artistPlaylists.asStateFlow()
    private val artistPlaylistJobs = HashMap<String, Job>()

    /**
     * Finds the public playlists of YouTube that already hold this artist's song. Asked
     * once per artist (and once more when the page's first song changes), on the page's own
     * coroutine, so a slow search never holds the page up.
     */
    fun loadArtistPlaylists(artist: String, seed: com.velomusic.app.data.Track? = null) {
        val key = artist.trim()
        if (key.length < 2) return
        if (_artistPlaylists.value.containsKey(key)) return
        if (artistPlaylistJobs[key]?.isActive == true) return
        artistPlaylistJobs[key] = viewModelScope.launch {
            val rows = runCatching {
                com.velomusic.app.net.PublicPlaylists.containing(key, seed, limit = 6)
            }.getOrDefault(emptyList())
            _artistPlaylists.value = _artistPlaylists.value + (key to rows)
        }
    }

    /** The artist whose page is being loaded now: a slower answer for an old one is dropped. */
    @Volatile private var artistLoadingKey: String = ""

    /**
     * v2.15.34: the device's own rows for each artist, as the last background scan found
     * them. The synchronous seed of a page reads this map instead of walking the whole
     * library on the caller's (main) thread - the listener: "아티스트도 여전히 느리게 열려".
     */
    private val localArtistRows = java.util.concurrent.ConcurrentHashMap<String, List<Track>>()

    fun loadArtist(name: String, force: Boolean = false) {
        val key = name.trim()
        if (key.isEmpty()) return
        artistCache[key]?.let {
            if (!force) {
                _artist.value = UiState.Ready(it)
                _artistLoading.value = false
                return
            }
        }
        // A new artist tapped while another page was still loading owns the page now: the
        // old lookup is cancelled instead of blocking the new one (v2.15.5). Before, a load
        // already in flight made every other artist's request return at once.
        // v2.15.33: the entry already started this artist's load (openArtist pre-loads before
        // the route changes); the screen's own effect call must not cancel and restart it.
        if (!force && artistLoadingKey == key && artistJob?.isActive == true) return
        artistJob?.cancel()
        artistLoadingKey = key
        // v2.15.32: publish the first frame NOW, on the caller's thread, before the network
        // coroutine even starts - the device's own rows for the artist plus the channel
        // portrait the home shelf already knows ([ArtistPhotos], persisted across launches).
        // The page therefore opens with its name, its picture and its songs on the very first
        // frame instead of waiting ~0.6s on a blank paper for the YouTube Music answer (the
        // listener: "아티스트 페이지를 들어갈때 1초정도 딜레이가 있어").
        val knownFace = com.velomusic.app.data.ArtistPhotos.get(key)
        // v2.15.34: no library scan on the caller's thread. The page opens on the name and
        // the channel portrait at once; the device's own rows come from the last background
        // scan for this artist (or arrive a moment later from the job below).
        val localRows = localArtistRows[key].orEmpty()
        // v2.15.33: ALWAYS a Ready page on the caller's thread - even an artist with nothing
        // known yet opens at 0ms with its name and a small skeleton; the rest fills in behind
        // it ("아티스트 페이지가 느리게 뜨는게 로딩이 다 끝나야 뜨는거같아 그냥 뜨고 뜬 뒤에
        // 로딩이 돼도 괜찮을거같아").
        _artist.value = UiState.Ready(
            ArtistPage(name = key, avatar = knownFace, banner = knownFace, songs = localRows)
        )
        _artistLoading.value = true
        artistJob = viewModelScope.launch {
          try {
            // What this device already holds for the artist, first and without a network -
            // v2.15.34: read on the Default lane, never on the main thread.
            val local = runCatching {
                withContext(Dispatchers.Default) {
                    com.velomusic.app.data.ArtistCatalog.fromLibrary(library.state.value, key)
                }
            }.getOrDefault(emptyList())
            if (local.isNotEmpty()) {
                localArtistRows[key] = local
                _artist.value = UiState.Ready(
                    ArtistPage(name = key, avatar = knownFace, banner = knownFace, songs = local)
                )
            }
            val aliases = com.velomusic.app.net.ArtistNames.aliasesOf(key)
            fun merge(catalogue: List<Track>, youtube: List<Track> = emptyList()): List<Track> {
                val merged = com.velomusic.app.data.ArtistCatalog.merge(
                    library = local,
                    catalogue = catalogue,
                    youtube = youtube,
                    artist = key,
                    limit = 60,
                    alsoKnownAs = aliases
                )
                return com.velomusic.app.data.ArtistCatalog.officialOnly(merged)
            }

            // 1. YouTube Music's own artist page first (v2.15.5): its popular songs, albums,
            //    videos, related artists and playlists arrive in one quick answer. iTunes is
            //    slow on some networks and used to hold the whole page - the songs and the
            //    play button included - for many seconds.
            val ytm = runCatching {
                withTimeoutOrNull(8_000) {
                    val channelId = InnerTube.artistChannelId(key) ?: return@withTimeoutOrNull null
                    InnerTube.musicArtist(channelId)
                }
            }.getOrNull()
            if (artistLoadingKey != key) return@launch
            var catalogue: List<Track> = emptyList()
            var albums: List<com.velomusic.app.data.BrowseCard> = ytm?.albums.orEmpty()
            var videos: List<Track> = ytm?.videos.orEmpty()
            var related: List<com.velomusic.app.data.ArtistCatalog.ArtistRef> =
                ytm?.related.orEmpty().map { ref ->
                    com.velomusic.app.data.ArtistCatalog.ArtistRef(ref.name, ref.image, "비슷한 아티스트")
                }
            var playlists: List<com.velomusic.app.data.PlaylistCard> = ytm?.playlists.orEmpty()
            var avatar: String? = ytm?.avatar
            var banner: String? = null
            var channelUrl: String? = null
            var subscribers = -1L
            fun publish(songs: List<Track>, latestSource: List<Track>) {
                val page = ArtistPage(
                    name = key,
                    avatar = avatar ?: songs.firstOrNull()?.thumbnail,
                    banner = banner,
                    channelUrl = channelUrl,
                    subscribers = subscribers,
                    songs = songs,
                    albums = albums,
                    videos = videos,
                    latest = com.velomusic.app.data.ArtistCatalog.latest(latestSource + songs, limit = 6),
                    related = related,
                    playlists = playlists
                )
                artistCache[key] = page
                _artist.value = UiState.Ready(page)
            }
            if (ytm != null) {
                catalogue = ytm.songs
                val songs = merge(catalogue)
                if (songs.isNotEmpty()) publish(songs, ytm.songs)
            }
            // 2. "모든 노래": the artist's popular-songs playlist is the whole discography the
            //    service knows, in one more request (24kGoldn: 93 songs).
            val allId = ytm?.allSongsId
            if (allId != null) {
                val all = runCatching {
                    withTimeoutOrNull(10_000) { InnerTube.musicBrowse(allId).tracks }
                }.getOrNull().orEmpty()
                if (artistLoadingKey != key) return@launch
                if (all.isNotEmpty()) {
                    catalogue = (ytm!!.songs + all).distinctBy { it.id }
                    val songs = merge(catalogue)
                    if (songs.isNotEmpty()) publish(songs, catalogue)
                }
            }
            // 3. The store and the official channel fill what YouTube Music did not: album
            //    dates, the channel's portrait and subscriber count, videos. Bounded, and a
            //    late answer only improves the page that is already on screen.
            val songsJob = async {
                runCatching { withTimeout(14_000) { ITunes.artistSongs(key, 30) } }.getOrDefault(emptyList())
            }
            val newestJob = async {
                runCatching { withTimeout(12_000) { ITunes.artistNewest(key, 8) } }.getOrDefault(emptyList())
            }
            val albumsJob = async {
                if (albums.isNotEmpty()) return@async albums
                runCatching { withTimeout(14_000) { ITunes.artistAlbums(key, 12) } }.getOrDefault(emptyList())
            }
            val videosJob = async {
                if (videos.isNotEmpty()) return@async videos
                runCatching {
                    withTimeout(10_000) { YouTubeSource.search(key, YouTubeSource.Filter.ALL).videos.take(12) }
                }.getOrDefault(emptyList())
            }
            val channelJob = async {
                // v2.15.12: the real related artists of this act (Deezer's neighbour graph,
                // free and keyless) - the shelf never falls back to the listener's own history.
                runCatching {
                    withTimeout(7_000) {
                        val channels = YouTubeSource.search(key, YouTubeSource.Filter.CHANNELS).channels
                        val norm = com.velomusic.app.net.ArtistNames.normalize(key)
                        channels.firstOrNull { c ->
                            com.velomusic.app.net.ArtistNames.matches(key, c.name) ||
                                com.velomusic.app.net.ArtistNames.normalize(c.name).contains(norm)
                        } ?: channels.maxByOrNull { it.subscribers }
                    }
                }.getOrNull()
            }
            val relatedJob = async {
                runCatching {
                    withTimeout(6_000) { com.velomusic.app.net.Deezer.relatedArtists(key, 8) }
                }.getOrDefault(emptyList())
            }
            val channelHit = channelJob.await()
            val storeSongs = songsJob.await()
            val newest = newestJob.await()
            val storeAlbums = albumsJob.await()
            val storeVideos = videosJob.await()
            val deezerRelated = relatedJob.await()
            if (deezerRelated.isNotEmpty()) {
                val known = related.mapTo(HashSet()) { com.velomusic.app.net.ArtistNames.normalize(it.name) }
                val extra = deezerRelated.filter { ref ->
                    known.add(com.velomusic.app.net.ArtistNames.normalize(ref.name))
                }.map { ref ->
                    com.velomusic.app.data.ArtistCatalog.ArtistRef(ref.name, ref.image, "비슷한 아티스트")
                }
                if (extra.isNotEmpty()) related = related + extra
            }
            if (artistLoadingKey != key) return@launch
            channelHit?.name?.let { name ->
                if (com.velomusic.app.net.ArtistNames.normalize(name) != com.velomusic.app.net.ArtistNames.normalize(key)) {
                    com.velomusic.app.net.ArtistNames.learn(key, listOf(name))
                }
            }
            runCatching { withContext(Dispatchers.IO) { com.velomusic.app.data.ArtistPhotos.attach(context) } }
            com.velomusic.app.data.ArtistPhotos.put(key, channelHit?.thumbnail)
            avatar = avatar ?: channelHit?.thumbnail
            banner = channelHit?.thumbnail
            channelUrl = channelHit?.url
            subscribers = channelHit?.subscribers ?: -1L
            if (storeAlbums.isNotEmpty()) albums = storeAlbums
            if (storeVideos.isNotEmpty() && videos.isEmpty()) videos = storeVideos
            val mergedCatalogue = (catalogue + storeSongs + newest).distinctBy { it.id }
            val discography = merge(mergedCatalogue, storeVideos)
            if (discography.isNotEmpty() || albums.isNotEmpty() || videos.isNotEmpty()) {
                publish(discography, newest + storeSongs + catalogue)
            }
          } finally {
            if (artistLoadingKey == key) _artistLoading.value = false
          }
        }
    }

    fun openArtist(name: String) = loadArtist(name)

    // ------------------------------------------------------------------
    // Playlist suggestions
    // ------------------------------------------------------------------

    /**
     * The songs that would fit a playlist, per playlist id.
     *
     * Kept per playlist rather than in one slot: a listener can open one playlist after
     * another, and each page should have its own list rather than the last page's.
     */
    private val _playlistSuggestions = MutableStateFlow<Map<String, List<Track>>>(emptyMap())
    val playlistSuggestions: StateFlow<Map<String, List<Track>>> = _playlistSuggestions.asStateFlow()
    private val suggestJobs = HashMap<String, Job>()

    /**
     * Fills the bottom of a playlist page with songs that belong to it.
     *
     * Nothing is asked while a list already exists for this playlist unless [force] says so
     * (a song was just added and the list should move on); the page can be reopened all day
     * without another request per open.
     */
    fun loadPlaylistSuggestions(playlistId: String, seeds: List<Track>, force: Boolean = false) {
        if (playlistId.isBlank() || seeds.isEmpty()) return
        if (!force && _playlistSuggestions.value[playlistId].orEmpty().isNotEmpty()) return
        if (suggestJobs[playlistId]?.isActive == true && !force) return
        suggestJobs[playlistId] = viewModelScope.launch {
            // A pool, not a page: the page shows five and the rest wait behind them, so
            // adding one fills the empty place in the same frame instead of leaving a gap
            // until a request comes back (v2.0.1).
            val rows = runCatching { PlaylistSuggester.suggest(seeds, 24) }.getOrDefault(emptyList())
            if (rows.isNotEmpty()) {
                _playlistSuggestions.value = _playlistSuggestions.value + (playlistId to rows)
            }
        }
    }

    /**
     * After a suggestion was added, the row it came from is no longer a suggestion.
     *
     * The five on screen are the head of a longer pool, so the next one takes the empty
     * place immediately. When the pool itself runs low, more are asked for in the
     * background, again without touching the five already on screen.
     */
    fun forgetSuggestion(playlistId: String, added: Track, seeds: List<Track> = emptyList()) {
        val rows = _playlistSuggestions.value[playlistId] ?: return
        val left = rows.filterNot { it.id == added.id || (it.title == added.title && it.artist == added.artist) }
        _playlistSuggestions.value = _playlistSuggestions.value + (playlistId to left)
        if (left.size >= 6 || seeds.isEmpty()) return
        if (suggestJobs[playlistId]?.isActive == true) return
        suggestJobs[playlistId] = viewModelScope.launch {
            val more = runCatching { PlaylistSuggester.suggest(seeds, 24) }.getOrDefault(emptyList())
            val used = (seeds + left).mapTo(HashSet()) { it.id }
            val fresh = more.filter { row ->
                row.id !in used && left.none { it.title == row.title && it.artist == row.artist }
            }
            if (fresh.isNotEmpty()) {
                _playlistSuggestions.value =
                    _playlistSuggestions.value + (playlistId to (left + fresh).take(24))
            }
        }
    }

    // ------------------------------------------------------------------
    // Artist news
    // ------------------------------------------------------------------

    private val _artistNews = MutableStateFlow<List<com.velomusic.app.net.ArtistNewsItem>>(emptyList())
    val artistNews: StateFlow<List<com.velomusic.app.net.ArtistNewsItem>> = _artistNews.asStateFlow()
    private var newsJob: Job? = null
    private var newsFor: String? = null

    /**
     * The artist's news and concerts, for the section under their songs.
     *
     * It is asked for once per artist, after the page is already on screen: the channel's
     * newest uploads, the concerts around the name, and what other channels posted about
     * them lately. A failed or empty answer is an empty list, and the page simply does not
     * draw the section - nothing is invented to fill it.
     */
    fun loadArtistNews(name: String, channelUrl: String?, songs: List<Track>, force: Boolean = false) {
        val key = name.trim()
        if (key.length < 2) return
        if (!force && newsFor == key && _artistNews.value.isNotEmpty()) return
        if (newsJob?.isActive == true && !force && newsFor == key) return
        newsFor = key
        newsJob = viewModelScope.launch {
            if (force) _artistNews.value = emptyList()
            val items = runCatching {
                com.velomusic.app.net.ArtistNews.load(key, channelUrl, songs, limit = 9)
            }.getOrDefault(emptyList())
            if (newsFor == key) _artistNews.value = items
        }
    }

    /** Clears the last artist's news when the page moves to another name. */
    fun clearArtistNews(name: String) {
        if (newsFor != null && newsFor != name) {
            newsFor = null
            _artistNews.value = emptyList()
        }
    }

    // ------------------------------------------------------------------
    // Library actions
    // ------------------------------------------------------------------

    /**
     * The heart. It always changes the app's own list first; when a YouTube account is
     * connected the same like is sent to it in the background, so a like made here is a
     * like in the account. A failed request never takes the app's like back.
     */
    fun toggleFavorite(track: Track) {
        library.toggleFavorite(track)
        val liked = library.state.value.isFavorite(track.id)
        if (liked || YouTubeAuth.isSignedIn()) {
            if (YouTubeAuth.isSignedIn() && track.id.length == 11 && !track.isLocal) {
                viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { com.velomusic.app.net.InnerTube.setLike(track.id, liked) }
                }
            }
        }
    }

    fun isFavorite(trackId: String): Boolean = library.state.value.isFavorite(trackId)

    fun download(track: Track) {
        if (track.isLocal) {
            _libraryNotice.value = "이미 기기에 있는 음악입니다"
            return
        }
        if (track.needsMatch) {
            viewModelScope.launch {
                val resolved = resolveForPlayback(track)
                if (resolved.needsMatch) {
                    _libraryNotice.value = "저장할 음원을 찾지 못했습니다"
                } else {
                    download(resolved)
                }
            }
            return
        }
        val existing = library.state.value.downloads.firstOrNull { it.track.id == track.id }
        if (existing != null && existing.status != "failed") return
        library.addDownload(track, 0, "")
        DownloadService.start(context, track)
    }

    fun removeDownload(trackId: String) {
        val record = library.state.value.downloads.firstOrNull { it.track.id == trackId } ?: return
        runCatching { java.io.File(record.path).delete() }
        library.removeDownload(trackId)
    }

    // ------------------------------------------------------------------
    // The device's own files (v2.3.0)
    // ------------------------------------------------------------------

    private val _localAudio = MutableStateFlow<LocalAudioState>(LocalAudioState.Idle)
    val localAudio: StateFlow<LocalAudioState> = _localAudio.asStateFlow()
    private var localJob: Job? = null

    /**
     * Reads the songs already on this phone.
     *
     * The permission is asked for by the screen, not here: this only reports which state the
     * read is in, so a refusal is a page that explains itself rather than an empty shelf. A
     * scan is not repeated on every visit once it answered; a new file is picked up by the
     * page's own 다시 읽기.
     */
    fun loadLocalAudio(force: Boolean = false) {
        if (localJob?.isActive == true && !force) return
        val current = _localAudio.value
        if (!force && current is LocalAudioState.Ready && current.tracks.isNotEmpty()) return
        if (!LocalAudio.isGranted(context)) {
            _localAudio.value = LocalAudioState.Permission
            return
        }
        localJob = viewModelScope.launch(Dispatchers.IO) {
            _localAudio.value = LocalAudioState.Loading
            val result = runCatching { LocalAudio.scan(context) }
            _localAudio.value = result.fold(
                onSuccess = { LocalAudioState.Ready(it) },
                onFailure = { LocalAudioState.Failed(it.message ?: "기기 음악을 읽지 못했습니다") }
            )
        }
    }

    /** The screen's permission answer: nothing has been read, and the page says how to allow. */
    fun setLocalAudioPermission(denied: Boolean) {
        _localAudio.value = if (denied) LocalAudioState.Permission else _localAudio.value
    }

    // ------------------------------------------------------------------
    // Time machine (v2.3.0)
    // ------------------------------------------------------------------

    private val _timeMachine = MutableStateFlow<List<TimeMachine.Memory>>(emptyList())
    val timeMachine: StateFlow<List<TimeMachine.Memory>> = _timeMachine.asStateFlow()

    /** Re-reads the memories from the history; cheap, and always about what was played last. */
    fun refreshTimeMachine() {
        val state = library.state.value
        _timeMachine.value = TimeMachine.memories(
            events = state.playEvents,
            known = knownRows(state),
            now = System.currentTimeMillis()
        )
    }

    /** Every row the library holds by id, so a memory plays the copy the rest of the app shows. */
    private fun knownRows(state: com.velomusic.app.data.LibraryState): Map<String, Track> {
        val out = HashMap<String, Track>()
        (state.favorites + state.recent + state.downloads.map { it.track })
            .forEach { out.putIfAbsent(it.id, it) }
        state.playlists.forEach { playlist ->
            playlist.tracks.forEach { out.putIfAbsent(it.id, it) }
        }
        return out
    }

    /**
     * Puts a list into the library as a playlist of the listener's own.
     *
     * The same name and the same songs in the same order is the same playlist: asking twice
     * returns the one that is already there instead of leaving a second copy beside it.
     */
    fun saveAsPlaylist(name: String, tracks: List<Track>, cover: String? = null): com.velomusic.app.data.Playlist? {
        val rows = tracks.distinctBy { it.id }.filter { it.id.isNotBlank() }
        if (rows.isEmpty()) return null
        val clean = name.trim().ifEmpty { "새 재생목록" }
        val existing = library.state.value.playlists.firstOrNull { playlist ->
            playlist.name.trim() == clean && playlist.tracks.map { it.id } == rows.map { it.id }
        }
        if (existing != null) return existing
        val playlist = library.createPlaylist(clean, rows.first())
        library.addTracksToPlaylist(playlist.id, rows.drop(1))
        if (cover != null && cover.startsWith("https://")) library.setPlaylistCover(playlist.id, cover)
        return library.state.value.playlists.firstOrNull { it.id == playlist.id } ?: playlist
    }

    /** The time machine's own list, kept as a playlist named after the month it was saved. */
    fun saveTimeMachine(): com.velomusic.app.data.Playlist? {
        val rows = _timeMachine.value.map { it.track }
        val playlist = saveAsPlaylist(TimeMachine.saveName(), rows)
        _libraryNotice.value = if (playlist == null) {
            "저장할 곡이 없습니다"
        } else {
            "'${playlist.name}' 재생목록으로 저장했습니다 · ${rows.size}곡"
        }
        return playlist
    }

    private val _yearChart = MutableStateFlow<YearChartState>(YearChartState.Idle)
    val yearChart: StateFlow<YearChartState> = _yearChart.asStateFlow()
    private var yearJob: Job? = null

    /**
     * The chart of one finished year, for the time machine's picker. One request per year, and
     * a year already on screen is not asked for again.
     */
    fun loadYearChart(year: Int, force: Boolean = false) {
        val current = _yearChart.value
        if (!force && current is YearChartState.Ready && current.year == year) return
        if (yearJob?.isActive == true && !force) return
        yearJob = viewModelScope.launch {
            _yearChart.value = YearChartState.Loading(year)
            val public = runCatching { Charts.year(year, limit = 60) }.getOrDefault(emptyList())
            if (public.isNotEmpty()) {
                _yearChart.value = YearChartState.Ready(year, public)
                return@launch
            }
            // v2.15.35: the public era archive does not carry the newest finished year yet
            // (on 2027-01-02 Melon answered 2025 and an empty table for 2026 - the "2026이
            // 안 불러와진다" report). Fall back to the device's own listens for that year
            // instead of showing an error.
            val mine = runCatching {
                com.velomusic.app.data.TimeMachine.localYearChart(library.state.value.playEvents, year, limit = 60)
            }.getOrDefault(emptyList())
            _yearChart.value = when {
                mine.isNotEmpty() -> YearChartState.Ready(year, mine, fromDevice = true)
                else -> YearChartState.Failed(year, "${year}년 차트를 불러오지 못했습니다")
            }
        }
    }

    /**
     * Saves the year on screen as "2015년 차트", and says how many songs went in.
     *
     * The kept list remembers which year it is and when it was saved, so its page can print
     * "12월 10일 14:32 저장" under the name and a second press refreshes the same list
     * instead of leaving two copies of one year (v2.12.0).
     */
    fun saveYearChart(): com.velomusic.app.data.Playlist? {
        val ready = _yearChart.value as? YearChartState.Ready ?: return null
        val source = com.velomusic.app.data.PlaylistStamp.yearSource(ready.year)
        val existing = library.state.value.playlists.firstOrNull { it.sourceId == source }
        if (existing != null) {
            library.refreshChart(existing.id, ready.tracks)
            _libraryNotice.value = "'${existing.name}'을(를) 지금 목록으로 갱신했습니다 · ${ready.tracks.size}곡"
            return existing
        }
        val playlist = saveAsPlaylist(TimeMachine.chartName(ready.year), ready.tracks)
        if (playlist != null) {
            library.markSource(playlist.id, source)
            library.stampSaved(playlist.id)
        }
        _libraryNotice.value = if (playlist == null) {
            "저장할 곡이 없습니다"
        } else {
            "'${playlist.name}' 재생목록으로 저장했습니다 · ${ready.tracks.size}곡"
        }
        return playlist
    }

    // ------------------------------------------------------------------
    // A playlist handed over by Cream ai Hub (v2.3.0)
    // ------------------------------------------------------------------

    /** Payloads already handled in this session, so a re-delivered intent is not saved twice. */
    private val creamHandled = HashSet<String>()
    private val _creamImporting = MutableStateFlow(false)
    val creamImporting: StateFlow<Boolean> = _creamImporting.asStateFlow()

    /**
     * Turns a `velomusic://import` link into a real playlist of this app.
     *
     * The hub sends song names, never video ids, so each row is looked up in the app's own
     * official-source search and the first released song becomes the row. A song the catalogue
     * cannot find is counted, not invented, and the toast says so. Nothing is saved when the
     * link is unreadable, of another version, from another sender, or empty.
     *
     * Returns the playlist to open, or null when nothing was saved.
     */
    suspend fun importCream(raw: String?): com.velomusic.app.data.Playlist? {
        val decoded = CreamImport.decode(raw)
        if (decoded is CreamDecode.Invalid) {
            _libraryNotice.value = decoded.reason
            return null
        }
        val payload = (decoded as CreamDecode.Ok).payload
        if (!creamHandled.add(payload.key)) {
            _libraryNotice.value = "이미 받은 플레이리스트입니다"
            return null
        }
        _creamImporting.value = true
        _libraryNotice.value = "플레이리스트를 보관함에 담는 중… (${payload.tracks.size}곡)"
        val found = ArrayList<Track>()
        var missed = 0
        try {
            withContext(Dispatchers.IO) {
                payload.tracks.forEach { row ->
                    val query = CreamImport.query(row)
                    val hit = runCatching {
                        withTimeout(9_000) { InnerTube.officialSongSearch(query, limit = 5) }
                    }.getOrNull()?.firstOrNull { it.id.length == 11 }
                    if (hit == null) {
                        missed++
                    } else {
                        found.add(
                            hit.copy(
                                // The hub's own name wins when the two disagree: it is the
                                // spelling the listener saved in their playlist.
                                title = row.title.ifBlank { hit.title },
                                artist = row.artist.ifBlank { hit.artist },
                                durationSec = if (hit.durationSec > 0) hit.durationSec else row.durationSec,
                                thumbnail = hit.thumbnail,
                                kind = TrackKind.MUSIC,
                                match = null,
                                alias = listOf(hit.title, hit.artist)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" ")
                                    .takeIf { it != query }
                            )
                        )
                    }
                    delay(120)
                }
            }
        } finally {
            _creamImporting.value = false
        }
        if (found.isEmpty()) {
            // Nothing playable came back: this link may be tried again later.
            creamHandled.remove(payload.key)
            _libraryNotice.value = "재생할 수 있는 곡을 찾지 못했습니다"
            return null
        }
        val existing = CreamImport.alreadySaved(
            library.state.value.playlists,
            payload.name,
            found.map { it.id }
        )
        if (existing != null) {
            _libraryNotice.value = "'${existing.name}' 재생목록이 이미 보관함에 있습니다"
            return existing
        }
        val playlist = saveAsPlaylist(payload.name, found, payload.cover) ?: run {
            creamHandled.remove(payload.key)
            return null
        }
        _libraryNotice.value = buildString {
            append("'${playlist.name}' 재생목록으로 저장했습니다 · ${found.size}곡")
            if (missed > 0) append(" · ${missed}곡은 찾지 못했습니다")
        }
        return playlist
    }

    companion object {
        /** The home shelf of real YouTube playlists, refreshed on every entry into the app. */
        const val CURATION_TITLE = "큐레이션 플레이리스트"

        /** The account's playlists are re-read at most this often unless a refresh was asked. */
        private const val SYNC_INTERVAL_MS = 10L * 60 * 1000

        /** How many unknown rows one maintenance pass may look up on the network. */
        private const val MAX_OFFICIAL_LOOKUPS = 24

        /** How many rows one background pass may translate, so a huge library stays quiet. */
        const val MAX_LOCALIZE_PER_PASS = 80

        private val hangul = Regex("[\\uAC00-\\uD7A3]")
        private val latin = Regex("[A-Za-z]")
        // Kana and the CJK block: a Japanese release's title.
        private val cjk = Regex("[\\u3040-\\u30FF\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF]")

        /**
         * True when a saved title is not the Korean spelling of a song: it has no Hangul,
         * and it does have Latin letters or a Japanese title. Both are looked up in the
         * Korean store, so a row saved as "夜に駆ける" or "Remember Me" reads in Korean
         * after the pass (v2.4.0 - the Japanese ones used to be skipped).
         */
        fun needsKorean(title: String): Boolean {
            if (title.isBlank()) return false
            if (hangul.containsMatchIn(title)) return false
            return latin.containsMatchIn(title) || cjk.containsMatchIn(title)
        }
    }

    init {
        // Nothing here may hold the first frame (v2.14.1). The two learned maps and the last
        // home page are JSON read from preferences and from a file; they used to be parsed
        // on the thread that was composing the shell, so the opening could not start until
        // they were done. They now load on one background lane, and the page is filled in
        // before the mark has finished flying.
        // v2.15.12: this block must stay last in the class. Main.immediate runs the first
        // lines synchronously, and _home (declared above) has to exist by then.
        bootHome()
    }
}
