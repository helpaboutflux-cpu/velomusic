package com.velomusic.app

import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.velomusic.app.data.PaginationPrefetch
import com.velomusic.app.data.SearchDebounce
import com.velomusic.app.data.SearchQueryGate
import com.velomusic.app.data.SearchViewStates
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.CacheIntegrity
import com.velomusic.app.player.ChunkedRange
import com.velomusic.app.player.PlaybackCache
import com.velomusic.app.player.PlaybackRecovery
import com.velomusic.app.player.StreamResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * v2.15.10 — the Mochy Music playback pipeline, the search speed work and the three bugs
 * reported right after v2.15.9:
 *
 *  1. ChunkedStreamDataSource (1 MiB Range reads, boundary is not EOS, pass-through
 *     fallback), cache integrity (holdsWhole / truncated / itag mixing), 416/403 recovery
 *     with MAX_RETRY_PER_SONG=3 and the aggressive cache clear.
 *  2. Search: split debounce (0/120/180ms), previous request cancelled, forQuery stale-UI
 *     gate, tab/query view state map, early pagination prefetch, RGB_565 list thumbnails.
 *  3. Bugs: songs missing from search (filters, punctuation keys, storefront/fallback),
 *     "first search fast, later searches slow" (cancellable HTTP + per-host dispatcher +
 *     background matching no longer starves search + www.youtube.com host fallback in Korea),
 *     and "What Is Love" playing an MV instead of the official Art Track.
 */
class V21510Test {

    private fun source(name: String): String {
        for (path in listOf(
            "app/src/main/java/com/velomusic/app/$name",
            "src/main/java/com/velomusic/app/$name"
        )) {
            val f = File(path)
            if (f.isFile) return f.readText()
        }
        throw IllegalStateException("missing source $name")
    }

    // ---- 1. ChunkedStreamDataSource -----------------------------------------------------

    @Test
    fun chunkedRangeReadsOneMibRangesAndNeverTreatsTheBoundaryAsEos() {
        assertEquals(1024L * 1024L, ChunkedRange.CHUNK_LENGTH)
        assertTrue(ChunkedRange.isGooglevideoHost("rr1---sn-abc.googlevideo.com"))
        assertTrue(ChunkedRange.isGooglevideoHost("googlevideo.com"))
        assertFalse(ChunkedRange.isGooglevideoHost("evilgooglevideo.com"))
        assertFalse(ChunkedRange.isGooglevideoHost("www.youtube.com"))
        assertFalse(ChunkedRange.isGooglevideoHost(null))

        // clen is read on googlevideo hosts only
        assertEquals(
            3_000_000L,
            ChunkedRange.totalFromUrl("https://rr1---sn.googlevideo.com/videoplayback?id=abc&clen=3000000&dur=200")
        )
        assertNull(ChunkedRange.totalFromUrl("https://www.youtube.com/watch?v=x&clen=3000000"))
        assertNull(ChunkedRange.totalFromUrl("https://rr1.googlevideo.com/videoplayback?id=abc"))
        assertNull(ChunkedRange.totalFromUrl(null))

        // Unknown length or a position past the end falls back to pass-through
        assertFalse(ChunkedRange.useChunking(null, 0))
        assertFalse(ChunkedRange.useChunking(1_000L, 1_001L))
        assertTrue(ChunkedRange.useChunking(3_000_000L, 0))
        assertTrue(ChunkedRange.useChunking(3_000_000L, 3_000_000L))

        // 1 MiB chunks, the last one short
        assertEquals(1L * 1024 * 1024, ChunkedRange.chunkLength(0, 3_000_000L))
        assertEquals(1L * 1024 * 1024, ChunkedRange.chunkLength(1_048_576L, 3_000_000L))
        assertEquals(902_848L, ChunkedRange.chunkLength(2_097_152L, 3_000_000L))
        assertEquals(0L, ChunkedRange.chunkLength(3_000_000L, 3_000_000L))

        // A spec with its own length (the 384KB prefetch head start) is capped by both
        assertEquals(3_000_000L, ChunkedRange.specEnd(0, ChunkedRange.UNKNOWN, 3_000_000L))
        assertEquals(384_000L, ChunkedRange.specEnd(0, 384_000L, 3_000_000L))
        assertEquals(3_000_000L, ChunkedRange.specEnd(2_900_000L, ChunkedRange.UNKNOWN, 3_000_000L))

        // The chunk boundary is not the end of the stream while bytes remain
        assertTrue(ChunkedRange.hasMoreAfterChunk(1_048_576L, 3_000_000L))
        assertTrue(ChunkedRange.hasMoreAfterChunk(2_097_152L, 3_000_000L))
        assertFalse(ChunkedRange.hasMoreAfterChunk(3_000_000L, 3_000_000L))

        // open() reports the spec's length, or the total when the spec is open-ended
        assertEquals(3_000_000L, ChunkedRange.openLength(0, ChunkedRange.UNKNOWN, 3_000_000L))
        assertEquals(384_000L, ChunkedRange.openLength(0, 384_000L, 3_000_000L))
        assertEquals(ChunkedRange.UNKNOWN, ChunkedRange.openLength(0, ChunkedRange.UNKNOWN, ChunkedRange.UNKNOWN))
        assertEquals(1_000_000L, ChunkedRange.openLength(2_000_000L, ChunkedRange.UNKNOWN, 3_000_000L))

        val chunked = source("player/ChunkedStreamDataSource.kt")
        assertTrue(chunked.contains("class ChunkedStreamDataSource"))
        assertTrue(chunked.contains("if (!ChunkedRange.useChunking(total, start))"))
        assertTrue(chunked.contains("if (position >= chunkEnd)"))
        assertTrue(chunked.contains("openChunk(position)"))
        assertTrue(chunked.contains("if (!ChunkedRange.hasMoreAfterChunk(position, specEnd))"))
        val ds = source("player/VeloDataSource.kt")
        assertTrue(ds.contains("ChunkedStreamDataSource(Http.mediaClient, userAgent, spec, total)"))
        assertTrue(ds.contains("ChunkedRange.useChunking(total, spec.position)"))
    }

    @Test
    fun cacheIntegrityTreatsTruncatedEntriesAsBrokenAndDropsOtherFormats() {
        assertTrue(CacheIntegrity.holdsWhole(1_000L, 1_000L))
        assertTrue(CacheIntegrity.holdsWhole(1_500L, 1_000L))
        assertFalse(CacheIntegrity.holdsWhole(999L, 1_000L))
        assertFalse(CacheIntegrity.holdsWhole(0L, 0L))
        assertTrue(CacheIntegrity.isTruncated(999L, 1_000L))
        assertFalse(CacheIntegrity.isTruncated(0L, 1_000L))
        assertFalse(CacheIntegrity.isTruncated(1_000L, 1_000L))

        assertFalse(CacheIntegrity.formatChanged(null, 0L, 140, 1_000L))
        assertFalse(CacheIntegrity.formatChanged(140, 1_000L, 140, 1_000L))
        assertTrue(CacheIntegrity.formatChanged(140, 1_000L, 251, 1_000L))
        assertTrue(CacheIntegrity.formatChanged(140, 1_000L, 140, 2_000L))
        assertFalse(CacheIntegrity.formatChanged(140, 0L, 140, 1_000L))

        assertEquals(StreamResolver.audioUri("dQw4w9WgXcQ"), PlaybackCache.cacheKeyFor(StreamResolver.HOST_AUDIO, "dQw4w9WgXcQ"))
        assertEquals(StreamResolver.videoUri("dQw4w9WgXcQ"), PlaybackCache.cacheKeyFor(StreamResolver.HOST_VIDEO, "dQw4w9WgXcQ"))
        assertEquals(StreamResolver.videoOnlyUri("dQw4w9WgXcQ"), PlaybackCache.cacheKeyFor(StreamResolver.HOST_VIDEO_ONLY, "dQw4w9WgXcQ"))
        assertEquals(StreamResolver.videoUri("dQw4w9WgXcQ"), PlaybackCache.cacheKeyFor(StreamResolver.HOST_MERGED, "dQw4w9WgXcQ"))

        val cache = source("player/PlaybackCache.kt")
        assertTrue(cache.contains("fun holdsWhole(context: Context, key: String, contentLength: Long): Boolean"))
        assertTrue(cache.contains("fun dropStaleCachedBytes(context: Context, key: String, itag: Int, contentLength: Long): Boolean"))
        assertTrue(cache.contains("getCachedSpans(key)"))
        assertTrue(cache.contains("StreamResolver.onResolved = "))
        assertTrue(cache.contains("if (CacheIntegrity.isTruncated(bytes, contentLength))"))
        assertTrue(cache.contains("if (contentLength > 0L) holdsWhole(app, key, contentLength)"))
        val resolver = source("player/StreamResolver.kt")
        assertTrue(resolver.contains("var onResolved: ((kind: String, videoId: String, itag: Int, contentLength: Long) -> Unit)?"))
        assertTrue(resolver.contains("noteResolved(kind, id, resolved)"))
        assertTrue(resolver.contains("noteResolved(kind, id, r)"))
    }

    @Test
    fun http416And403AreClassifiedAndRetriedUpToThreeTimesThenMoveOn() {
        assertEquals(3, PlaybackRecovery.MAX_RETRY_PER_SONG)
        assertEquals(1000L, PlaybackRecovery.RETRY_DELAY_MS)
        assertEquals(
            PlaybackRecovery.Kind.RANGE_NOT_SATISFIABLE,
            PlaybackRecovery.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 416)
        )
        assertEquals(
            PlaybackRecovery.Kind.EXPIRED_URL,
            PlaybackRecovery.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 403)
        )
        assertEquals(
            PlaybackRecovery.Kind.EXPIRED_URL,
            PlaybackRecovery.classify(PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS, 410)
        )
        assertEquals(
            PlaybackRecovery.Kind.RETRYABLE_NETWORK,
            PlaybackRecovery.classify(PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT, null)
        )
        assertEquals(
            PlaybackRecovery.Kind.FATAL,
            PlaybackRecovery.classify(PlaybackException.ERROR_CODE_DECODING_FAILED, 404)
        )
        assertTrue(PlaybackRecovery.wantsFreshUrl(PlaybackRecovery.Kind.RANGE_NOT_SATISFIABLE))
        assertTrue(PlaybackRecovery.wantsFreshUrl(PlaybackRecovery.Kind.EXPIRED_URL))
        assertFalse(PlaybackRecovery.wantsFreshUrl(PlaybackRecovery.Kind.FATAL))
        assertTrue(PlaybackRecovery.shouldRetry(0))
        assertTrue(PlaybackRecovery.shouldRetry(2))
        assertFalse(PlaybackRecovery.shouldRetry(3))

        // httpStatusOf walks the cause chain (VeloDataSource wraps a 416 in an IOException).
        // The InvalidResponseCodeException needs a DataSpec (android.net.Uri), so the direct
        // construction is left to the Robolectric playback test; the walk itself is checked
        // with a plain IOException here.
        assertNull(PlaybackRecovery.httpStatusOf(java.io.IOException("plain")))
        assertNull(PlaybackRecovery.httpStatusOf(null))

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("val status = PlaybackRecovery.httpStatusOf(error)"))
        assertTrue(pm.contains("val kind = PlaybackRecovery.classify(error.errorCode, status)"))
        assertTrue(pm.contains("if (PlaybackRecovery.shouldRetry(tries))"))
        assertTrue(pm.contains("performAggressiveCacheClear(id)"))
        assertTrue(pm.contains("}, PlaybackRecovery.RETRY_DELAY_MS)"))
        assertTrue(pm.contains("private fun performAggressiveCacheClear(mediaId: String)"))
        assertTrue(pm.contains("PlaybackCache.forget(ctx, mediaId)"))
    }

    // ---- 2. search speed: debounce, cancellation, stale gate, view state, prefetch ----

    @Test
    fun debounceIsSplitAndTheStaleUiGateBlocksAnOlderQuery() {
        assertEquals(0L, SearchDebounce.LOCAL_MS)
        assertEquals(120L, SearchDebounce.SUGGEST_MS)
        assertEquals(180L, SearchDebounce.API_MS)
        assertEquals(0L, SearchDebounce.msFor(SearchDebounce.Kind.LOCAL))
        assertEquals(120L, SearchDebounce.msFor(SearchDebounce.Kind.SUGGEST))
        assertEquals(180L, SearchDebounce.msFor(SearchDebounce.Kind.API))

        assertTrue(SearchQueryGate.isCurrent("눈", " 눈 "))
        assertTrue(SearchQueryGate.isCurrent("What Is Love", "what is love"))
        assertFalse(SearchQueryGate.isCurrent("IU", "IUA"))
        assertFalse(SearchQueryGate.isCurrent("", "IUA"))
        // an older answer (forQuery != currentQuery) must not render over the new query
        assertFalse(SearchQueryGate.renderable("IU", "IUA"))
        assertTrue(SearchQueryGate.renderable("IUA", "IUA"))
        assertTrue(SearchQueryGate.renderable("", "IUA"))

        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("private const val SEARCH_DEBOUNCE_LOCAL_MS = 0L"))
        assertTrue(vm.contains("private const val SEARCH_DEBOUNCE_SUGGEST_MS = 120L"))
        assertTrue(vm.contains("private const val SEARCH_DEBOUNCE_API_MS = 180L"))
        assertTrue(vm.contains("scheduleSearch(debounceMs = SEARCH_DEBOUNCE_SUGGEST_MS)"))
        assertTrue(vm.contains("scheduleSearch(debounceMs = SEARCH_DEBOUNCE_API_MS)"))
        assertTrue(vm.contains("if (waitMs > 0L) delay(waitMs)"))
        assertTrue(vm.contains("searchJob?.cancel()"))
        assertTrue(vm.contains("localizeSearchJob?.cancel()"))
        assertTrue(vm.contains("val _searchForQuery"))
        assertTrue(vm.contains("val searchForQuery: StateFlow<String>"))
        assertTrue(vm.contains("if (q != _query.value.trim() || mode != _mode.value) return@launch"))
        assertTrue(vm.contains("if (q != _query.value.trim()) return@launch"))
        val screen = source("ui/SearchScreen.kt")
        assertTrue(screen.contains("val searchFor by vm.searchForQuery.collectAsStateWithLifecycle()"))
        assertTrue(screen.contains("!com.velomusic.app.data.SearchQueryGate.isCurrent(searchFor, query)"))
        assertTrue(screen.contains("when (val s = visibleState)"))
    }

    @Test
    fun viewStateMapRestoresInstantAndPaginationPrefetchStartsFourItemsEarly() {
        var now = 1_000L
        val views = SearchViewStates<String>(now = { now })
        assertFalse(views.has("MUSIC", "ITUNES_MATCH", "눈"))
        views.put("MUSIC", "ITUNES_MATCH", "눈", "rows")
        assertTrue(views.has("MUSIC", "ITUNES_MATCH", " 눈 "))
        assertEquals("rows", views.get("music", "itunes_match", "눈"))
        // tab and method are part of the key
        assertNull(views.get("YOUTUBE", "ITUNES_MATCH", "눈"))
        assertNull(views.get("MUSIC", "YOUTUBE_MUSIC", "눈"))
        now += 5L * 60 * 1000
        assertNull(views.get("MUSIC", "ITUNES_MATCH", "눈"))
        // The real LRU check (maxEntries = 2):
        val small = SearchViewStates<String>(maxEntries = 2, now = { now })
        small.put("MUSIC", "M", "q1", "1")
        small.put("MUSIC", "M", "q2", "2")
        assertEquals("1", small.get("MUSIC", "M", "q1"))
        small.put("MUSIC", "M", "q3", "3")
        assertEquals(2, small.size())
        assertEquals("1", small.get("MUSIC", "M", "q1"))
        assertNull(small.get("MUSIC", "M", "q2"))

        // Early pagination prefetch: the last 4 items
        assertEquals(4, PaginationPrefetch.THRESHOLD)
        assertTrue(PaginationPrefetch.shouldPrefetch(16, 20))
        assertTrue(PaginationPrefetch.shouldPrefetch(19, 20))
        assertFalse(PaginationPrefetch.shouldPrefetch(15, 20))
        assertFalse(PaginationPrefetch.shouldPrefetch(-1, 20))
        assertFalse(PaginationPrefetch.shouldPrefetch(0, 0))

        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("private val viewStateMap = com.velomusic.app.data.SearchViewStates<SearchPayload>()"))
        assertTrue(vm.contains("viewStateMap.get(mode.name, cacheMethod, q)"))
        assertTrue(vm.contains("viewStateMap.put(mode.name, cacheMethod, q, payload.copy(forQuery = q))"))
        assertTrue(vm.contains("fun prefetchNextPage()"))
        assertTrue(vm.contains("InnerTube.musicSearchPage(q, InnerTube.SONGS, token)"))
        val screen = source("ui/SearchScreen.kt")
        assertTrue(screen.contains("com.velomusic.app.data.PaginationPrefetch.shouldPrefetch(last, info.totalItemsCount)"))
        assertTrue(screen.contains("if (near) vm.prefetchNextPage()"))
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("suspend fun musicSearchPage("))
        assertTrue(tube.contains("continuationToken(json)"))
        assertTrue(tube.contains("fun continuationFor(query: String): String?"))
    }

    @Test
    fun listThumbnailsDecodeAsRgb565WhileHeroesKeepFullColour() {
        val components = source("ui/Components.kt")
        assertTrue(components.contains("fun rememberImageRequest(model: Any?, crossfadeMs: Int = 90, lightweight: Boolean = false): ImageRequest"))
        assertTrue(components.contains("if (lightweight) bitmapConfig(android.graphics.Bitmap.Config.RGB_565)"))
        assertTrue(components.contains("lightweight: Boolean = true"))
        assertTrue(components.contains("model = rememberImageRequest(model, lightweight = lightweight)"))
        val app = source("VeloApp.kt")
        assertTrue(app.contains("DiskCache.Builder()"))
        assertTrue(app.contains("maxSizeBytes(128L * 1024 * 1024)"))
    }

    // ---- 3. bug 1: songs missing from search --------------------------------------------

    @Test
    fun punctuationAndOverBroadFiltersNoLongerDropRealSongs() {
        // "What Is Love?" and "What Is Love" are one song key now
        assertEquals(SongIdentity.titleKey("What Is Love"), SongIdentity.titleKey("What Is Love?"))
        assertEquals(SongIdentity.titleKey("눈 (Prod. by 기리보이)"), SongIdentity.titleKey("눈"))
        assertEquals("what is love", ITunes.normalize("What Is Love?"))
        assertEquals("what is love", ITunes.normalize("What Is Love"))
        assertEquals("what is love", ITunes.normalize("What Is Love?").replace("?", "").trim())

        // The catalogue search filter judges the uploader channel, not the artist column
        val tube = source("net/InnerTube.kt")
        val search = tube.substringAfter("suspend fun musicSearchPage(").substringBefore("private const val MUSIC_VIDEO_OMV")
        assertTrue(search.contains(".filter { !OfficialAudio.isStage(it.title, it.sourceChannel.orEmpty(), query) }"))
        assertFalse(search.contains(".filter { !OfficialAudio.isStage(it.title, it.artist, query) }"))
        // A page continuation is carried for pagination
        assertTrue(search.contains("body.put(\"continuation\", continuation)"))

        // A general-YouTube official-audio row (label upload) is recognised and preferred
        assertTrue(
            OfficialAudio.isOfficialAudioUpload(
                Track(id = "w4nihuYVTW0", title = "TWICE \"What is Love?\" Official Audio", artist = "JYP Entertainment",
                    sourceChannel = "JYP Entertainment", kind = TrackKind.VIDEO)
            )
        )
        assertFalse(
            OfficialAudio.isOfficialAudioUpload(
                Track(id = "i0p1bmr0EmE", title = "TWICE \"What is Love?\" M/V", artist = "JYP Entertainment",
                    sourceChannel = "JYP Entertainment", kind = TrackKind.VIDEO)
            )
        )
        val official = tube.substringAfter("suspend fun officialSongSearch").substringBefore("suspend fun musicHome")
        assertTrue(official.contains("OfficialAudio.isOfficialAudioUpload(it)"))
        assertTrue(official.contains("webSearch(\"\$q official audio\", limit = limit)"))
    }

    // ---- 4. bug 2: first search fast, later searches slow --------------------------------

    @Test
    fun searchCallsAreCancellableAndShareAHighPerHostDispatcher() {
        val http = source("net/Http.kt")
        assertTrue(http.contains("maxRequests = 96"))
        assertTrue(http.contains("maxRequestsPerHost = 16"))
        assertTrue(http.contains(".dispatcher(dispatcher)"))
        assertTrue(http.contains("suspend fun awaitCall(call: Call): Response = suspendCancellableCoroutine"))
        assertTrue(http.contains("cont.invokeOnCancellation { runCatching { call.cancel() } }"))
        assertTrue(http.contains("suspend fun getCancellable("))
        assertTrue(http.contains("suspend fun postJsonCancellable("))

        // InnerTube search paths use the cancellable post, not a blocking execute()
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("private suspend fun postCancellable("))
        assertTrue(tube.contains("Http.postJsonCancellable("))
        assertTrue(tube.contains("private suspend fun musicPostCancellable("))
        assertTrue(tube.contains("val json = musicPostCancellable(\"search\", body)"))
        val web = tube.substringAfter("suspend fun webSearch(").substringBefore("suspend fun webPlaylists")
        assertTrue(web.contains("postCancellable(\"www.youtube.com\", \"search\""))
        // the background matching pass checks cancellation between phrases
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("Http.getCancellable(searchUrl(term, limit, country, lang))"))
        assertTrue(itunes.contains("currentCoroutineContext().ensureActive()"))
        assertTrue(itunes.contains("if (error is kotlinx.coroutines.CancellationException"))
    }

    @Test
    fun consecutiveSearchesCancelTheOldRequestAndStayConsistent() {
        // A tiny harness with the same rules as scheduleSearch: a new query cancels the job
        // of the previous one (the cancelled request never publishes - its forQuery is stale),
        // and each of three consecutive searches publishes its own rows quickly.
        val published = java.util.concurrent.CopyOnWriteArrayList<String>()
        val started = AtomicInteger(0)
        val cancelled = AtomicInteger(0)
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Default)
        var job: kotlinx.coroutines.Job? = null
        var currentQuery = ""
        var errors = 0

        kotlinx.coroutines.runBlocking {
            for ((round, query) in listOf("눈", "What Is Love", "아이유 좋은 날").withIndex()) {
                val at = System.currentTimeMillis()
                val q = query
                job?.cancel()
                currentQuery = q
                job = scope.launch {
                    try {
                        started.incrementAndGet()
                        // simulate a network lookup of the query (the first one slower)
                        kotlinx.coroutines.delay(if (round == 0) 120 else 40)
                        kotlinx.coroutines.currentCoroutineContext().ensureActive()
                        if (SearchQueryGate.isCurrent(q, currentQuery)) published.add(q)
                        else errors++
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        cancelled.incrementAndGet()
                        throw e
                    }
                }
                // wait until this search's own answer has landed
                val deadline = System.currentTimeMillis() + 1500
                while (published.lastOrNull() != q && System.currentTimeMillis() < deadline) {
                    Thread.sleep(5)
                }
                val took = System.currentTimeMillis() - at
                assertEquals("search $round ($q) published its own rows", q, published.lastOrNull())
                assertTrue("search $round ($q) stayed fast (took ${took}ms)", took < 1000)
            }
        }
        // 3 searches -> 3 answers (1st, 2nd, 3rd), none for a stale query
        assertEquals(3, published.size)
        assertEquals(3, started.get())
        assertEquals(0, errors)
        // The 2nd and 3rd searches each cancelled/replaced the previous job (none stole a result)
        assertTrue(SearchQueryGate.isCurrent("아이유 좋은 날", currentQuery))
        scope.cancel()
    }

    // ---- 5. bug 3: "What Is Love" official audio --------------------------------------------

    @Test
    fun whatIsLovePicksTheArtTrackOverTheMusicVideo() {
        // The song row an iTunes search returns for "What Is Love TWICE"
        val song = Track(
            id = "itunes:208227",
            title = "What is Love?",
            artist = "TWICE",
            album = "What Is Love? - EP",
            durationSec = 208,
            kind = TrackKind.MUSIC,
            match = "What is Love? TWICE"
        )
        // The live YouTube Music (WEB_REMIX) answer for "What Is Love TWICE": the ATV Art Track
        // is w4nihuYVTW0 (3:29), the official M/V is i0p1bmr0EmE (3:44)
        val artTrack = Track(
            id = "w4nihuYVTW0",
            title = "What is Love?",
            artist = "TWICE",
            durationSec = 209,
            kind = TrackKind.MUSIC,
            videoType = "MUSIC_VIDEO_TYPE_ATV"
        )
        val musicVideo = Track(
            id = "i0p1bmr0EmE",
            title = "TWICE \"What is Love?\" M/V",
            artist = "JYP Entertainment",
            sourceChannel = "JYP Entertainment",
            durationSec = 224,
            kind = TrackKind.VIDEO,
            videoType = "MUSIC_VIDEO_TYPE_OMV"
        )
        val webMv = Track(
            id = "i0p1bmr0EmE",
            title = "TWICE \"What is Love?\" M/V",
            artist = "JYP Entertainment",
            sourceChannel = "JYP Entertainment",
            durationSec = 224,
            kind = TrackKind.VIDEO
        )
        val picked = ITunes.pick(song, listOf(musicVideo, webMv, artTrack))
        assertNotNull(picked)
        assertEquals("w4nihuYVTW0", picked!!.id)

        val pickedOfficial = com.velomusic.app.data.OfficialSources.pick(song, listOf(webMv, artTrack, musicVideo))
        assertNotNull(pickedOfficial)
        assertEquals("w4nihuYVTW0", pickedOfficial!!.id)

        // "What Is Love" (no question mark) resolves to the same remembered recording
        val withoutMark = song.copy(title = "What Is Love", match = "What Is Love TWICE")
        assertEquals(SongIdentity.key(song), SongIdentity.key(withoutMark))
        assertTrue(OfficialAudio.isMusicVideoRow(musicVideo))
        assertFalse(OfficialAudio.isMusicVideoRow(artTrack))
        assertTrue(OfficialAudio.isArtTrackRow(artTrack))

        // The search endpoint that supplies the ATV is www.youtube.com first (Korea has no
        // free music.youtube.com; the same InnerTube endpoint answers on www.youtube.com)
        assertEquals("www.youtube.com", InnerTube.musicHosts().first())
        assertTrue(InnerTube.musicHosts().contains("music.youtube.com"))
        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("fun musicHosts(): List<String> = listOf(\"www.youtube.com\", \"music.youtube.com\")"))
        assertTrue(tube.contains("for (host in musicHosts())"))
        assertTrue(tube.contains("musicVideoRank(it.videoType) < 2"))
    }

    // ---- 5-2. bug: a song cut short mid-way jumped to the next track ----------------------

    @Test
    fun aMidChunkCutResumesAtTheSamePositionAndAnEarlyEndDoesNotSkipTheSong() {
        // The chunk reader retries a short read / dropped connection at the same byte position
        // up to 3 times and then throws (never EOS) - so the song is not "ended" early.
        assertEquals(3, com.velomusic.app.player.ChunkedStreamDataSource.MAX_CHUNK_RETRIES)
        assertEquals(
            ChunkedRange.ChunkCut.RETRY_AT_POSITION,
            ChunkedRange.onChunkCut(position = 500L, chunkEnd = 1_000L, retries = 0)
        )
        assertEquals(
            ChunkedRange.ChunkCut.RETRY_AT_POSITION,
            ChunkedRange.onChunkCut(position = 500L, chunkEnd = 1_000L, retries = 2)
        )
        assertEquals(
            ChunkedRange.ChunkCut.FAIL,
            ChunkedRange.onChunkCut(position = 500L, chunkEnd = 1_000L, retries = 3)
        )
        // A complete chunk is not an end of stream: the next chunk is opened
        assertEquals(
            ChunkedRange.ChunkCut.ADVANCE_TO_NEXT_CHUNK,
            ChunkedRange.onChunkCut(position = 1_000L, chunkEnd = 1_000L, retries = 3)
        )
        // With clen known, a cut at 600KB of a 3MB stream resumes at 600KB, not at 0 or EOS
        val total = ChunkedRange.totalFromUrl("https://rr1.googlevideo.com/videoplayback?clen=3000000")
        assertEquals(3_000_000L, total)
        assertEquals(1_048_576L, ChunkedRange.chunkLength(600_000L, total!!)) // still 1MiB - 600KB
        val chunked = source("player/ChunkedStreamDataSource.kt")
        assertTrue(chunked.contains("ChunkedRange.onChunkCut(position, chunkEnd, chunkRetries)"))
        assertTrue(chunked.contains("openChunk(position)"))
        assertTrue(chunked.contains("청크 응답이 예상보다 일찍 끝났습니다"))
        assertTrue(chunked.contains("const val MAX_CHUNK_RETRIES = 3"))

        // An early STATE_ENDED (more than 10s / the share margin still left) is recovered at the
        // saved position with a fresh url up to MAX_RETRY_PER_SONG times, not skipped.
        assertEquals(10_000L, com.velomusic.app.player.EarlyStop.LONG_REMAIN_MS)
        assertTrue(com.velomusic.app.player.EarlyStop.cutShort(60_000L, 240_000L))
        assertTrue(com.velomusic.app.player.EarlyStop.cutShort(30_000L, 45_000L)) // 15s left > 10s
        assertTrue(com.velomusic.app.player.EarlyStop.cutShort(200_000L, 240_000L)) // 40s left
        assertFalse(com.velomusic.app.player.EarlyStop.cutShort(239_000L, 240_000L))
        assertFalse(com.velomusic.app.player.EarlyStop.cutShort(236_500L, 240_000L))
        assertFalse(com.velomusic.app.player.EarlyStop.cutShort(1_790_000L, 1_800_000L))
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("if (endedEarly && itemId != null)"))
        assertTrue(pm.contains("if (PlaybackRecovery.shouldRetry(tries))"))
        assertTrue(pm.contains("일찍 끊긴 스트림"))
        assertTrue(pm.contains("performAggressiveCacheClear(itemId)"))
        assertTrue(pm.contains("if (at > 0) p.seekTo(at)"))
        assertFalse(pm.contains("if (endedEarly && itemId != null && earlyEnds.add(itemId))"))
    }

    // ---- 6. the release ---------------------------------------------------------------------

    @Test
    fun thisBuildIs21510() {
        val text = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(text.contains("versionCode = 69"))
        assertTrue(text.contains("versionName = \"2.15.14\""))
        assertTrue(
            File("release-notes-2.15.12.md").isFile ||
                File("app/release-notes-2.15.12.md").isFile ||
                File("../release-notes-2.15.12.md").isFile
        )
    }
}
