package com.velomusic.app

import androidx.media3.common.C
import androidx.media3.common.Player
import com.velomusic.app.data.SearchResultCache
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.player.LyricSeek
import com.velomusic.app.player.PlayRequestGate
import com.velomusic.app.player.PlaybackCache
import com.velomusic.app.player.PlaybackTuning
import com.velomusic.app.player.PlayerDisplay
import com.velomusic.app.player.Prefetch
import com.velomusic.app.player.ResolvedStream
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.StreamUrlCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.9 — song loading speed, the lyric tap that skipped the song, the stale pending
 * track / Play that toggled the previous song, the search page that waited on every store,
 * and the 두 safe official-audio fixes from Lite v1.1.4 (`ㅎ` romanize crash, Art Tracks).
 *
 *  - Speed: the audio-only player chain stops at the first usable audio url, the cookie
 *    warm-up reads headers only, a tap's player call skips the background warm-up gate,
 *    the next song's url is prefetched into `StreamUrlCache` with a 384KB head start,
 *    `LoadControl` starts sound at 750ms and streams share one OkHttp connection pool.
 *  - Lyric tap: a tap while the song is loading is queued against the track and applied
 *    when that exact track is READY, clamped 1s inside its length - it can no longer make
 *    the player report the end of the song and advance to the next one.
 *  - Track swap: every play request has a monotonic id; a pending song does not borrow the
 *    player's playhead; the position resets on a track change; Play starts the song on
 *    screen, never the previous song the player still holds.
 *  - Search: artists no longer block the songs, YouTube Music rows show at once, debounce
 *    220ms, tight timeouts, and a five-minute 20-entry result cache.
 */
class V2159Test {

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

    // ---- 1. song loading speed ------------------------------------------------------------

    @Test
    fun audioOnlyResolutionStopsAtTheFirstUsableClient() {
        // pure rules
        assertTrue(InnerTube.enoughForPlayback(2, needVideo = false))
        assertFalse(InnerTube.enoughForPlayback(2, needVideo = true))
        assertTrue(InnerTube.enoughForPlayback(3, needVideo = true))
        assertFalse(InnerTube.enoughForPlayback(1, needVideo = false))
        assertTrue(InnerTube.isBackgroundWarmThread("velo-prefetch-queue"))
        assertTrue(InnerTube.isBackgroundWarmThread("velo-prefetch-audio"))
        assertFalse(InnerTube.isBackgroundWarmThread("ExoPlayer:Loader:ProgressiveMediaPeriod"))

        val tube = source("net/InnerTube.kt")
        assertTrue(tube.contains("if (enoughForPlayback(score, needVideo)) break"))
        assertFalse(tube.contains("if (score == 3) break"))
        assertTrue(tube.contains("needVideo: Boolean = false"))
        assertTrue(tube.contains("interactive: Boolean = true"))
        assertTrue(tube.contains("fun scoreOf(data: PlayerData): Int"))
        assertTrue(tube.contains("playerBlocking(videoId, needVideo = true).captions"))
        assertTrue(source("player/StreamResolver.kt").contains("needVideo = wantVideo"))
        // The video paths keep asking for a picture-capable answer.
        assertTrue(source("player/PlaybackManager.kt").contains("StreamResolver.player(track.id, needVideo = true)"))
        assertTrue(source("ui/App.kt").contains("StreamResolver.player(track.id, needVideo = true)"))
        assertTrue(source("ui/CanvasVideo.kt").contains("StreamResolver.player(id, needVideo = true)"))
    }

    @Test
    fun theCookieWarmUpReadsHeadersOnlyAndATapSkipsTheWarmUpGate() {
        val tube = source("net/InnerTube.kt")
        val warm = tube.substringAfter("fun warmUp()").substringBefore("private fun post(")
        assertTrue(warm.contains("Http.get(\"https://www.youtube.com/\").use { }"))
        assertFalse(warm.contains("body?.string()"))
        assertTrue(tube.contains("fun playerGate(interactive: Boolean = true)"))
        assertTrue(tube.contains("fun reservePlayerSlot(interactive: Boolean, now: Long): Long = synchronized(gateLock)"))
        assertTrue(tube.contains("const val WARM_THREAD_PREFIX = \"velo-prefetch\""))
        assertTrue(tube.contains("if (!interactive) lastPlayerAt = maxOf(lastPlayerAt, System.currentTimeMillis())"))
        assertTrue(tube.contains("playerGate(interactive)"))
        assertTrue(source("player/StreamResolver.kt").contains("interactive = !InnerTube.isBackgroundWarmThread()"))

        // The gate itself: warm-ups keep the 400ms gap, a tap goes now and keeps the
        // future slot a warm-up already reserved.
        InnerTube.resetState()
        try {
            val now = 1_000_000L
            val w1 = InnerTube.reservePlayerSlot(interactive = false, now = now)
            val w2 = InnerTube.reservePlayerSlot(interactive = false, now = now)
            assertEquals(now, w1)
            assertEquals(now + InnerTube.PLAYER_MIN_GAP_MS, w2)
            val tap = InnerTube.reservePlayerSlot(interactive = true, now = now + 50L)
            assertEquals(now + 50L, tap)
            // the warm-up slot reserved before the tap still stands
            val w3 = InnerTube.reservePlayerSlot(interactive = false, now = now + 50L)
            assertEquals(now + InnerTube.PLAYER_MIN_GAP_MS * 2, w3)
        } finally {
            InnerTube.resetState()
        }
    }

    @Test
    fun streamUrlCacheHandlesHitsAndExpiry() {
        val id = "dQw4w9WgXcQ"
        val stream = ResolvedStream("https://rr.googlevideo.com/a", "audio/mp4", 139, 0, "agent-a")
        StreamUrlCache.clear()
        try {
            assertNull(StreamUrlCache.get("audio", id))
            StreamUrlCache.put("audio", id, stream, at = 1_000L)
            assertEquals(stream, StreamUrlCache.get("audio", id, now = 2_000L))
            // video and audio are kept apart
            assertNull(StreamUrlCache.get("video", id, now = 2_000L))
            // a url older than the TTL is not handed out
            assertNull(StreamUrlCache.get("audio", id, now = 1_000L + StreamUrlCache.TTL_MS))
            StreamUrlCache.put("video", id, stream, at = 1_000L)
            StreamUrlCache.invalidate(id)
            assertNull(StreamUrlCache.get("audio", id, now = 2_000L))
            assertNull(StreamUrlCache.get("video", id, now = 2_000L))
        } finally {
            StreamUrlCache.clear()
        }
    }

    @Test
    fun nextSongIsPrefetchedWithASmallHeadStart() {
        assertEquals(2, Prefetch.AUDIO_AHEAD)
        assertEquals(384_000L, PlaybackCache.PREFETCH_BYTES)
        val cache = source("player/PlaybackCache.kt")
        assertTrue(cache.contains(".setLength(PREFETCH_BYTES)"))
        assertTrue(cache.contains("name = \"velo-prefetch-audio\""))
        val prefetch = source("player/Prefetch.kt")
        assertTrue(prefetch.contains("runCatching { StreamResolver.prefetch(playable.id) }"))
        assertTrue(prefetch.contains("if (at < AUDIO_AHEAD) runCatching { PlaybackCache.prefetch(ctx, playable.id) }"))
        assertTrue(prefetch.contains("velo-prefetch-queue"))
        val resolver = source("player/StreamResolver.kt")
        val prefetchFn = resolver.substringAfter("fun prefetch(videoId: String, wantVideo: Boolean = false): ResolvedStream?")
            .substringBefore("/** \"OPUS\"")
        assertTrue(prefetchFn.contains("StreamUrlCache.put(cacheKind, videoId, resolved)"))
        assertTrue(prefetchFn.contains("if (isDemoted(agent)) return@runCatching null"))
        assertTrue(prefetchFn.contains(".getOrNull()"))
        assertTrue(prefetchFn.contains("interactive = !InnerTube.isBackgroundWarmThread()"))
        assertFalse(prefetchFn.contains("while (true)"))
    }

    @Test
    fun loadControlStartsSoundAt750ms() {
        assertEquals(750, PlaybackTuning.BUFFER_FOR_PLAYBACK_MS)
        assertEquals(1_500, PlaybackTuning.BUFFER_FOR_PLAYBACK_AFTER_REBUFFER_MS)
        assertEquals(15_000, PlaybackTuning.MIN_BUFFER_MS)
        assertEquals(60_000, PlaybackTuning.MAX_BUFFER_MS)
        val tuning = source("player/PlaybackTuning.kt")
        assertTrue(tuning.contains("setBufferDurationsMs("))
        val service = source("player/PlaybackService.kt")
        assertTrue(service.contains("val loadControl = PlaybackTuning.newLoadControl()"))
        assertTrue(service.contains(".setLoadControl(loadControl)"))
        assertFalse(service.contains("setBufferDurationsMs(30_000, 120_000, 1_500, 3_000)"))
    }

    @Test
    fun streamsUseTheSharedOkHttpConnectionPool() {
        val http = source("net/Http.kt")
        assertTrue(http.contains("ConnectionPool(8, 5, TimeUnit.MINUTES)"))
        assertTrue(http.contains(".connectionPool(pool)"))
        assertTrue(http.contains("val mediaClient: OkHttpClient"))
        assertTrue(http.contains(".callTimeout(0, TimeUnit.SECONDS)"))
        assertTrue(http.contains("client.newBuilder()"))
        val ds = source("player/VeloDataSource.kt")
        assertTrue(ds.contains("OkHttpDataSource.Factory(Http.mediaClient)"))
        assertTrue(ds.contains(".setUserAgent(userAgent)"))
        assertFalse(ds.contains("DefaultHttpDataSource"))
        val gradle = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(gradle.contains("androidx.media3:media3-datasource-okhttp:1.5.1"))
    }

    @Test
    fun theRomanizeHCrashAndArtTrackFixesAreIn() {
        // final ㅎ (index 27) used to index past the 27-entry array and crash
        assertEquals("jot", OfficialAudio.romanize("좋"))
        assertEquals("jota", OfficialAudio.romanize("좋아"))
        assertTrue(OfficialAudio.romanize("않").isNotEmpty())
        assertTrue(OfficialAudio.isArtTrackType("MUSIC_VIDEO_TYPE_ATV"))
        assertTrue(OfficialAudio.isArtTrackType("MUSIC_AUDIO"))
        assertFalse(OfficialAudio.isArtTrackType("MUSIC_VIDEO_TYPE_OMV"))
        assertTrue(OfficialAudio.isMusicVideoType("MUSIC_VIDEO_TYPE_OMV"))
        assertFalse(OfficialAudio.isMusicVideoType("MUSIC_VIDEO_TYPE_ATV"))
        assertEquals(0, InnerTube.musicVideoRank("MUSIC_VIDEO_TYPE_ATV"))
        assertEquals(2, InnerTube.musicVideoRank("MUSIC_VIDEO_TYPE_OMV"))
        assertEquals(1, InnerTube.musicVideoRank(null))
    }

    // ---- 2. lyric tap while loading: queued, clamped, never skips -------------------------

    @Test
    fun aLyricTapWhileLoadingIsQueuedAndClampedInsteadOfSkippingTheSong() {
        val id = "dQw4w9WgXcQ"
        assertTrue(LyricSeek.belongsTo(id, id))
        assertFalse(LyricSeek.belongsTo(null, id))
        assertFalse(LyricSeek.belongsTo("other", id))

        // A loading song: BUFFERING with an unknown duration queues the seek.
        assertEquals(
            LyricSeek.Decision.Queue(LyricSeek.Pending(id, 210_000L)),
            LyricSeek.decide(id, 210_000L, id, 5, Player.STATE_BUFFERING, C.TIME_UNSET)
        )
        assertEquals(
            LyricSeek.Decision.Queue(LyricSeek.Pending(id, 210_000L)),
            LyricSeek.decide(id, 210_000L, id, 5, Player.STATE_IDLE, 0L)
        )
        // The player still holds the previous song while the screen shows the new one.
        assertEquals(
            LyricSeek.Decision.Queue(LyricSeek.Pending("new", 210_000L)),
            LyricSeek.decide("new", 210_000L, "old", 5, Player.STATE_READY, 229_000L)
        )
        // No item in the player yet.
        assertEquals(
            LyricSeek.Decision.Queue(LyricSeek.Pending(id, 210_000L)),
            LyricSeek.decide(id, 210_000L, null, 0, Player.STATE_IDLE, 0L)
        )
        // READY on the same track: applied as asked when inside the track.
        assertEquals(
            LyricSeek.Decision.Apply(210_000L),
            LyricSeek.decide(id, 210_000L, id, 5, Player.STATE_READY, 229_000L)
        )
        // The very last line lands 1s before the end, never at it.
        assertEquals(
            LyricSeek.Decision.Apply(228_000L),
            LyricSeek.decide(id, 229_500L, id, 5, Player.STATE_READY, 229_000L)
        )
        assertEquals(228_000L, LyricSeek.clamp(1_000_000L, 229_000L))
        assertEquals(0L, LyricSeek.clamp(-50L, 229_000L))
        assertEquals(0L, LyricSeek.clamp(500L, 800L))
        assertNull(LyricSeek.clamp(1_000L, C.TIME_UNSET))
        assertNull(LyricSeek.clamp(1_000L, 0L))
        assertNull(LyricSeek.clamp(1_000L, C.TIME_END_OF_SOURCE))
        // READY with no usable length: never an unbounded seek.
        assertEquals(
            LyricSeek.Decision.Ignore,
            LyricSeek.decide(id, 5_000L, id, 5, Player.STATE_READY, C.TIME_UNSET)
        )
        // No displayed song at all.
        assertEquals(
            LyricSeek.Decision.Ignore,
            LyricSeek.decide(null, 5_000L, id, 5, Player.STATE_READY, 200_000L)
        )
        // A queued seek only lands on its own track, clamped inside that track's length.
        val pending = LyricSeek.Pending(id, 299_000L)
        assertTrue(LyricSeek.appliesTo(pending, id))
        assertFalse(LyricSeek.appliesTo(pending, "other"))
        assertNull(LyricSeek.resolvePending(pending, "other", 200_000L))
        assertEquals(199_000L, LyricSeek.resolvePending(pending, id, 200_000L))
        assertTrue(LyricSeek.isStale(pending, "other"))
        assertFalse(LyricSeek.isStale(pending, id))
        assertFalse(LyricSeek.isStale(null, "other"))
    }

    @Test
    fun thePlayerAppliesTheLyricSeekRules() {
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("fun seekToLyric(trackId: String?, ms: Long)"))
        assertTrue(pm.contains("LyricSeek.decide(trackId, target, playerTrackId, count, state, duration)"))
        assertTrue(pm.contains("pendingSeek = decision.pending"))
        assertTrue(pm.contains("val position = LyricSeek.resolvePending(pending, readyId, duration)"))
        assertTrue(pm.contains("if (!LyricSeek.appliesTo(pending, id)) pendingSeek = null"))
        assertTrue(pm.contains("if (!LyricSeek.appliesTo(pending, item?.mediaId)) pendingSeek = null"))
        assertFalse(pm.contains("pendingSeekMs"))
        // The old unbounded 400ms clamp is gone.
        assertFalse(pm.contains("(duration - 400L).coerceAtLeast(0L)"))
        val screen = source("ui/PlayerScreen.kt")
        assertTrue(
            screen.contains("PlaybackManager.seekToLyric(track?.id, (start - autoOffset - userOffset).coerceAtLeast(0))")
        )
        assertFalse(screen.contains("PlaybackManager.seekToPosition((start - autoOffset - userOffset)"))
    }

    // ---- 3. track swap / stale play -------------------------------------------------------

    @Test
    fun playRequestsAreMonotonicAndOlderAnswersAreStale() {
        val gate = PlayRequestGate()
        val first = gate.begin()
        assertTrue(gate.isCurrent(first))
        assertEquals(first, gate.current())
        val second = gate.begin()
        assertTrue(second > first)
        assertFalse(gate.isCurrent(first))
        assertTrue(gate.isCurrent(second))

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("private val playGate = PlayRequestGate()"))
        assertTrue(pm.contains("private var pendingShow: PendingShow? = null"))
        assertTrue(pm.contains("if (requestId != null && !isCurrentPlayRequest(requestId))"))
        assertTrue(pm.contains("val requestId = beginPlayRequest()"))
        assertTrue(pm.contains("PendingShow(requestId, list, startIndex, title, video, radio, source, track.id)"))
        assertTrue(pm.contains("fun cancelPending(requestId: Long)"))
        assertTrue(pm.contains("if (_state.value.current?.id != track.id) return@launch"))

        val app = source("ui/App.kt")
        assertTrue(app.contains("if (!PlaybackManager.isCurrentPlayRequest(requestId)) return@launch"))
        assertTrue(app.contains("PlaybackManager.cancelPending(requestId)"))
        assertTrue(app.contains("radio = single, source = source, requestId = requestId"))
        assertTrue(app.contains("source = source, requestId = requestId"))
        assertTrue(app.contains("val requestId = PlaybackManager.beginPlayRequest()"))
        assertFalse(app.contains("StreamResolver.canPlayVideo(StreamResolver.player(track.id))"))
    }

    @Test
    fun aTrackSwitchResetsPositionAndPlayStartsTheDisplayedSong() {
        // Pure display rules
        assertFalse(PlayerDisplay.holdsOtherSong("a", 3, "a"))
        assertTrue(PlayerDisplay.holdsOtherSong("b", 3, "a"))
        // An empty player is not a mismatch: resumeFromState starts the state's song.
        assertFalse(PlayerDisplay.holdsOtherSong("b", 0, null))
        assertFalse(PlayerDisplay.holdsOtherSong(null, 3, "a"))
        assertEquals(0L, PlayerDisplay.positionFor("b", "a", 178_000L))
        assertEquals(0L, PlayerDisplay.positionFor("a", null, 178_000L))
        assertEquals(13_000L, PlayerDisplay.positionFor("a", "a", 13_000L))
        assertEquals(0L, PlayerDisplay.positionFor("a", "a", -5L))

        val pm = source("player/PlaybackManager.kt")
        val toggle = pm.substringAfter("    fun toggle() {").substringBefore("    /**\n     * Starts the song the screen is showing")
        assertTrue(toggle.contains("PlayerDisplay.holdsOtherSong(displayed0, live0, held0)"))
        assertTrue(toggle.contains("startDisplayed(ctx, st0)"))
        assertTrue(pm.contains("private fun startDisplayed(context: Context, st: PlayerState): Boolean"))
        assertTrue(pm.contains("if (ctx != null && startDisplayed(ctx, st0)) return") ||
            pm.contains("startDisplayed(context.applicationContext, st0)"))
        // Refresh resets position/duration when the player moved to another item.
        val refresh = pm.substringAfter("    private fun refresh(p: Player) {").substringBefore("    /**\n     * The queue as the player actually holds it.")
        assertTrue(refresh.contains("val switched = id != null && id != lastMediaId"))
        assertTrue(refresh.contains("positionMs = if (switched) 0L else if (positionChanged) position else st.positionMs"))
        assertTrue(refresh.contains("switched -> trackDuration"))
        // The UI clock asks for its own track's playhead, not blindly the player's current one.
        val pos = source("ui/Position.kt")
        assertTrue(pos.contains("PlaybackManager.positionFor(key)"))
        assertFalse(pos.contains("PlaybackManager.currentPosition()"))
        assertTrue(pm.contains("PlayerDisplay.positionFor(id, held, position)"))
        // The picture lookup of an older song never replaces the new one.
        val applyVideo = pm.substringAfter("    private fun applyVideoMode(").substringBefore("    /**\n     * Swaps a catalogue row")
        assertTrue(applyVideo.contains("if (st.current?.id != track.id || liveId != track.id)"))
    }

    @Test
    fun theMiniPlayerIsDrawnOnceInsideTheNavigationBarSafeArea() {
        val app = source("ui/App.kt")
        // v2.15.33 (Mochy's single BottomSheet): the phone's real mini bar is the player
        // sheet's collapsed content - App.kt keeps only the 64dp measuring slot in the dock,
        // so no second/ghost bar can peek out behind the nav bar.
        val block = app.substringAfter("if (!tablet && floatingRowNeeded) {").substringBefore("PlayerOverlay(")
        assertTrue(block.contains(".navigationBarsPadding()"))
        assertFalse(block.contains("LiveMiniPlayer("))
        assertTrue(block.contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
        val screen = source("ui/PlayerScreen.kt")
        assertTrue(screen.contains("private fun PhoneMiniBar("))
        assertTrue(screen.contains("MiniPlayerRow("))
    }

    // ---- 4. search page speed -------------------------------------------------------------

    @Test
    fun searchCacheNormalisesKeysAndExpiresAfterFiveMinutes() {
        assertEquals(5L * 60 * 1000, SearchResultCache.TTL_MS)
        assertEquals(20, SearchResultCache.MAX_ENTRIES)
        assertEquals("하얀 그리움", SearchResultCache.normalizeQuery("  하얀   그리움 "))
        assertEquals("haru haru", SearchResultCache.normalizeQuery("Haru  HARU"))
        assertEquals("rebels", SearchResultCache.normalizeQuery(" REBELS\t"))

        var now = 10_000L
        val cache = SearchResultCache<String>(now = { now })
        cache.put("MUSIC", "ITUNES_MATCH", "  하얀   그리움 ", "rows")
        // normalized query + mode/method case fold to the same key
        assertEquals("rows", cache.get("music", "itunes_match", "하얀 그리움"))
        // mode and method are part of the key
        assertNull(cache.get("YOUTUBE", "ITUNES_MATCH", "하얀 그리움"))
        assertNull(cache.get("MUSIC", "YOUTUBE_MUSIC", "하얀 그리움"))
        // inside the TTL
        now += SearchResultCache.TTL_MS - 1
        assertEquals("rows", cache.get("MUSIC", "ITUNES_MATCH", "하얀 그리움"))
        // at the TTL it is gone
        now += 1
        assertNull(cache.get("MUSIC", "ITUNES_MATCH", "하얀 그리움"))
        // a blank query is never stored
        val blank = SearchResultCache<Int>(now = { now })
        blank.put("MUSIC", "M", "   ", 1)
        assertEquals(0, blank.size())
    }

    @Test
    fun searchCacheIsBoundedAndEvictsTheLeastRecentlyUsed() {
        val now = 50_000L
        val cache = SearchResultCache<Int>(now = { now })
        for (i in 1..20) cache.put("MUSIC", "M", "q$i", i)
        assertEquals(20, cache.size())
        // touch q1 so q2 becomes the least recently used
        assertEquals(1, cache.get("MUSIC", "M", "q1"))
        cache.put("MUSIC", "M", "q21", 21)
        assertEquals(20, cache.size())
        assertEquals(1, cache.get("MUSIC", "M", "q1"))
        assertNull(cache.get("MUSIC", "M", "q2"))
        assertEquals(21, cache.get("MUSIC", "M", "q21"))
        cache.clear()
        assertEquals(0, cache.size())
    }

    @Test
    fun searchRunsEverythingInParallelShowsEarlyRowsAndTightensTimeouts() {
        val vm = source("MainViewModel.kt")
        val search = vm.substringAfter("private fun scheduleSearch(").substringBefore("private suspend fun youtubeMusicSearch")
        // 1. artists no longer block the songs
        assertTrue(search.contains("val artists = async"))
        assertTrue(search.contains("ITunes.artistSearch(q, 6)"))
        assertFalse(search.contains("val artists = runCatchingCancellable"))
        // 2. progressive rendering: the YouTube Music rows are shown as soon as they land
        assertTrue(search.contains("fun publishEarly(rows: List<Track>)"))
        assertTrue(search.contains("_search.value = UiState.Ready(SearchPayload(music = shaped, artists = shownArtists))"))
        // v2.15.12: the store rows (with their ids matched in memory) are the early rows.
        assertTrue(search.contains("publishEarly(base)"))
        //    the early answer is guarded by the same query/mode/method as a finished one
        assertTrue(search.contains("if (q != _query.value.trim() || mode != _mode.value ||"))
        assertTrue(search.contains("val cacheMethod = if (mode == SearchMode.YOUTUBE) _ytFilter.value.name else method.name"))
        // 3. debounce and tightened timeouts (no 14s -> 10s -> 7s -> 15s chain left)
        assertTrue(vm.contains("private const val SEARCH_DEBOUNCE_API_MS = 180L"))
        assertTrue(vm.contains("if (waitMs > 0L) delay(waitMs)"))
        assertFalse(vm.contains("delay(420)"))
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_TIMEOUT_MS = 5_000L"))
        assertTrue(vm.contains("private const val MUSIC_CATALOGUE_RETRY_MS = 4_000L"))
        assertTrue(vm.contains("private const val ITUNES_SEARCH_TIMEOUT_MS = 6_000L"))
        assertTrue(vm.contains("private const val ITUNES_ARTIST_TIMEOUT_MS = 3_500L"))
        assertTrue(vm.contains("private const val DEEZER_TIMEOUT_MS = 4_000L"))
        assertTrue(vm.contains("private const val YOUTUBE_FALLBACK_TIMEOUT_MS = 8_000L"))
        assertFalse(search.contains("withTimeout(15_000)"))
        assertFalse(search.contains("withTimeout(14_000)"))
        assertFalse(search.contains("withTimeout(10_000)"))
        assertFalse(search.contains("withTimeout(6_000) { ITunes.artistSearch"))
        // 4. the five-minute result cache
        assertTrue(search.contains("searchCache.get(mode.name, cacheMethod, q)"))
        assertTrue(search.contains("searchCache.put(mode.name, cacheMethod, q, payload)"))
        assertTrue(vm.contains("private val searchCache = com.velomusic.app.data.SearchResultCache<SearchPayload>()"))
        // 5. cancellation safety kept
        assertTrue(search.contains("runCatchingCancellable"))
        assertTrue(search.contains("error.rethrowIfCancellation()"))
    }

    // ---- 5. the release ---------------------------------------------------------------------

    @Test
    fun thisBuildIs2159() {
        val text = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(text.contains("versionCode = 88"))
        assertTrue(text.contains("versionName = \"2.15.33\""))
        assertTrue(
            File("release-notes-2.15.12.md").isFile ||
                File("app/release-notes-2.15.12.md").isFile ||
                File("../release-notes-2.15.12.md").isFile
        )
    }
}
