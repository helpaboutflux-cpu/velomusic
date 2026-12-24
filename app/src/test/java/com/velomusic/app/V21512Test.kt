package com.velomusic.app

import com.velomusic.app.data.ArtistAliases
import com.velomusic.app.data.ArtistCatalog
import com.velomusic.app.data.ArtistDiversity
import com.velomusic.app.data.CatalogueMerge
import com.velomusic.app.data.DayBand
import com.velomusic.app.data.Daylist
import com.velomusic.app.data.ExploreMix
import com.velomusic.app.data.ListenFlow
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.SearchArrangement
import com.velomusic.app.data.SearchFill
import com.velomusic.app.data.Satisfaction
import com.velomusic.app.data.SatisfactionProfile
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Taste
import com.velomusic.app.data.TasteProfile
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.Format
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.net.PlayerData
import com.velomusic.app.player.PlaybackRecovery
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.player.TrackGap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.Calendar
import java.util.TimeZone

/**
 * v2.15.12: the integrated upgrade — crash fixes, official-store-only search list with YouTube
 * ids matched in memory, uploader credit never shown, the broader live/variety stage block,
 * Luo Lei (Douyin Remix) + IO_UNSPECIFIED alternate video, the TrackGap before the next song's
 * first sound, on-device recommendations (satisfaction · 70/30 · diversity · Daylist),
 * Korean↔English artist search, Opus 251 → AAC 140 audio quality, the English lyric alias
 * fallback (눈 / 릴타치 & 호치키스 → Snow / Lil tachi & HOTCHKISS) and the real related artists
 * (the listener's own history is never the "비슷한 아티스트" shelf).
 */
class V21512Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String = File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun trk(
        id: String,
        title: String,
        artist: String,
        duration: Long = 0L,
        kind: TrackKind = TrackKind.MUSIC,
        channel: String? = null,
        album: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = duration,
        kind = kind,
        sourceChannel = channel
    )

    @Test
    fun versionIs21512() {
        assertEquals("2.15.13", BuildConfig.VERSION_NAME)
        assertEquals(68, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 68"))
        assertTrue(gradle.contains("versionName = \"2.15.13\""))
        assertTrue(
            File(app, "release-notes-2.15.12.md").isFile ||
                File("release-notes-2.15.12.md").isFile ||
                File("../release-notes-2.15.12.md").isFile ||
                File("../../release-notes-2.15.12.md").isFile
        )
    }

    // ---- 1. crash fixes -----------------------------------------------------------------

    @Test
    fun bootInitIsLastAndQueueKeysAreUnique() {
        val vm = source("MainViewModel.kt")
        val homeAt = vm.indexOf("private val _home = MutableStateFlow")
        val boot = vm.lastIndexOf("        bootHome()")
        assertTrue("_home is declared", homeAt > 0)
        assertTrue("bootHome() init is after _home", boot > homeAt)
        assertTrue("bootHome() init is at the very end of the class", boot > vm.lastIndexOf("companion object"))
        assertTrue(vm.contains("v2.15.12: this block must stay last in the class"))

        // QueuePlan: a repeated video id never becomes two visible rows.
        val queue = listOf(
            trk("A0000000001", "Now", "Artist"),
            trk("B0000000001", "Next", "Artist"),
            trk("B0000000001", "Next", "Artist"),
            trk("C0000000001", "After", "Artist")
        )
        val visible = QueuePlan.visibleUpcoming(queue, 0, 10)
        assertEquals(2, visible.size)
        assertEquals(visible.map { it.first }.distinct().size, visible.size)
        assertEquals(visible.map { it.second.id }.distinct().size, visible.size)

        val screen = source("ui/PlayerScreen.kt")
        assertTrue(screen.contains("upcoming.distinctBy { it.second.id }"))
        assertTrue(screen.contains("val base = \"up-\" + pair.second.id + \"-\" + pair.first"))
        assertTrue(screen.contains("items(rows.size, key = { rowKeys.getOrNull(it) ?: \"up-extra-\$it\" })"))
        assertFalse(screen.contains("key = { \"up-\" + order[it].second.id }"))
    }

    // ---- 2. official store list + YouTube only in memory + uploader hidden --------------

    @Test
    fun searchListIsOfficialStoreOnlyAndUploaderNeverShown() {
        val vm = source("MainViewModel.kt")
        val branch = vm.substringAfter("MusicSearch.ITUNES_MATCH -> {").substringBefore("MusicSearch.YOUTUBE_AUDIO -> {")
        assertTrue(branch.contains("CatalogueMerge.matchStoreRows(fromStore, webRows)"))
        assertTrue(branch.contains("CatalogueMerge.matchStoreRows(base, pool)"))
        assertTrue(branch.contains("CatalogueMerge.webCatalogue(q, webRows)"))
        assertTrue(branch.contains("Deezer.search(q, 25)"))
        assertTrue(branch.contains("CatalogueMerge.officializeRows(it)"))
        assertFalse("the store rows are never merged with catalogue rows into the list", branch.contains("SearchFill.mergeCatalogue"))
        assertFalse(branch.contains("SearchFill.exactTitle"))
        assertTrue(branch.contains("InnerTube.webSearch(q, limit = 30)"))
        assertTrue(branch.contains("ArtistAliases.dictionaryTerms(q)"))

        // Uploader credit detection.
        val uploader = trk("U0000000001", "Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]", "웅키", 241, channel = "웅키")
        val official = trk("itunes:1", "눈 (Feat. 이문세)", "Zion.T", 241, album = "양화")
        assertTrue(SearchFill.isUploaderCredit(uploader))
        assertFalse(SearchFill.isUploaderCredit(official))
        assertFalse(SearchFill.isUploaderCredit(trk("X0000000001", "Artist - Song", "Artist", 200, channel = "Artist", album = "Album")))

        // Artist row and taste rank never read the uploader.
        val artists = SearchArrangement.artists(emptyList(), listOf(uploader, official))
        assertTrue(artists.none { it.name == "웅키" || it.name == "알파" || it.name == "트렌디 TRENDY" || it.name == "krystalized" })
        assertTrue(artists.any { it.name == "Zion.T" })
        val taste = SearchFill.tasteKeys(listOf(uploader, official), emptyList())
        assertFalse(taste.contains(SongIdentity.artistKey("웅키")))

        // Cleaned/official metadata: title, artist, album, cover come from the store, never the uploader.
        val store = trk("itunes:7001", "눈 (Feat. 이문세)", "Zion.T", 241, album = "양화", )
        val web = trk("u9Hr8g7cKzc", "Zion.T(자이언티) - 눈 (Feat. 이문세) [가사/Lyrics]", "웅키", 241, channel = "웅키")
        val cleaned = CatalogueMerge.cleanCredit(web.title)
        assertEquals("눈 (Feat. 이문세)", cleaned.title)
        assertEquals("Zion.T(자이언티)", cleaned.artist)
        val officialized = CatalogueMerge.officialize(web, listOf(store))!!
        assertEquals("눈 (Feat. 이문세)", officialized.title)
        assertEquals("Zion.T(자이언티)", officialized.artist)
        assertEquals("양화", officialized.album)
        assertEquals("u9Hr8g7cKzc", officialized.id)
        assertEquals("웅키", officialized.uploadArtist)

        // Lyrics lookup: the uploader is never the singer sent to the databases.
        val lyricTrack = SearchFill.lyricsTrack(uploader)
        assertEquals("Zion.T(자이언티)", lyricTrack.artist)
        assertEquals("눈 (Feat. 이문세)", lyricTrack.title)

        // The store row picks its playable id from the WEB rows in memory, keeping store metadata.
        val storeRow = trk("itunes:7002", "눈 (Feat. 이문세)", "Zion.T", 241, album = "양화").copy(match = "눈 (Feat. 이문세) Zion.T")
        val topic = trk("AAAAAAAAAAA", "눈 (Feat. 이문세)", "Zion.T - Topic", 241, kind = TrackKind.VIDEO, channel = "Zion.T - Topic")
        val matched = CatalogueMerge.matchStoreRows(listOf(storeRow), listOf(web, topic))
        assertEquals(1, matched.size)
        assertEquals("AAAAAAAAAAA", matched[0].id)
        assertEquals("눈 (Feat. 이문세)", matched[0].title)
        assertEquals("Zion.T", matched[0].artist)
        assertEquals("양화", matched[0].album)
        assertNull("the uploader's video is not picked over the Topic audio", CatalogueMerge.matchStoreRows(listOf(storeRow), listOf(web))[0].match)
    }

    // ---- 3. live / variety stage block 20+ and the lyric studio video still passes -------

    @Test
    fun broaderLiveAndVarietyBlockButLyricVideoPasses() {
        val words = listOf(
            "리무진서비스", "잇츠라이브", "it's live", "킬링보이스", "killing voice", "딩고", "dingo",
            "더 시즌즈", "the seasons", "유희열", "스케치북", "온스테이지", "onstage", "the first take",
            "first take", "tiny desk", "npr music", "페스티벌", "festival", "콘서트", "concert",
            "직캠", "fancam", "쇼케이스", "showcase", "앵콜", "encore", "떼창", "열창", "무대", "방송",
            "m countdown", "엠카", "뮤직뱅크", "music bank", "인기가요", "inkigayo", "음악중심",
            "music core", "불후의 명곡", "복면가왕", "비긴어게인", "begin again", "노래자랑",
            "열린음악회", "가요대전", "가요대축제", "멜론뮤직어워드", "mma", "mama", "골든디스크"
        )
        var blocked = 0
        for (word in words) {
            val title = "아티스트 - 노래 ($word)"
            if (OfficialAudio.isStage(title, "Show Channel", "노래")) blocked++
        }
        assertEquals("every listed stage word blocks", words.size, blocked)
        assertTrue(OfficialAudio.isStageChannel("딩고 뮤직"))
        assertTrue(OfficialAudio.isStageChannel("온스테이지"))
        assertTrue(OfficialAudio.isStageChannel("THE FIRST TAKE"))
        assertTrue(OfficialAudio.isStageChannel("멜론뮤직어워드"))

        // The lyric studio video without a stage word still passes.
        val lyric = "릴타치, 호치키스 - 눈 (Prod. 기리보이) [고등래퍼 3]ㅣLyrics/가사"
        val row = trk("u9Hr8g7cKzc", lyric, "알파", 206, kind = TrackKind.VIDEO, channel = "알파")
        assertTrue(OfficialAudio.isSearchableSong(lyric, "알파", "눈"))
        assertTrue(OfficialAudio.isLyricAudioVideo(lyric, "알파", 206, "눈"))
        assertEquals(1, OfficialAudio.searchPriority(row, "눈"))
    }

    // ---- 4. Luo Lei (Douyin Remix) + version titles --------------------------------------

    @Test
    fun luoLeiDouyinRemixIsPlayableAndVersionWordsRule() {
        val song = trk("itunes:luolei0001", "Luo Lei (Douyin Remix)", "DJ XS", 106)
        assertTrue(OfficialAudio.isVersionTitled(song.title))
        assertFalse(OfficialAudio.isVersionTitled("눈"))
        assertFalse(OfficialAudio.isRework("Luo Lei (Douyin Remix) - DJ XS", "Brydid", song.title))
        assertTrue(OfficialAudio.isRework("Luo Lei (Douyin Remix) - DJ XS", "Brydid", "Luo Lei"))
        assertFalse(OfficialAudio.isStage("Luo Lei (Live) - DJ XS", "x", "Luo Lei (Live)"))
        assertTrue(OfficialAudio.isStage("Luo Lei (Live) - DJ XS", "x", "Luo Lei"))
        assertFalse(OfficialAudio.isInstrumental("Luo Lei (Inst.)", "x", "Luo Lei (Inst.)"))
        assertTrue(OfficialAudio.isInstrumental("Luo Lei (Inst.)", "x", "Luo Lei"))
        assertTrue(OfficialAudio.isRework("Luo Lei (Douyin Remix) - DJ XS (slowed + reverbed)", "x", song.title))

        val good = trk("6sRa2paEz74", "Luo Lei (Douyin Remix) - DJ XS | How It Feels To Cook A Yummy Meal As A Boy |", "Brydid", 108, TrackKind.VIDEO, "Brydid")
        val alt = trk("yXzF9ZzK-tU", "Luo Lei (DOUYIN REMIX) của DJ XS", "CryingAudio", 105, TrackKind.VIDEO, "CryingAudio")
        val slowed = trk("jJj7KCRfkAk", "Luo Lei (Douyin Remix) - DJ XS (slowed + reverbed)", "aidan", 119, TrackKind.VIDEO, "aidan")
        val spedUp = trk("PeBJeld2-0I", "Dj XS - Luo Lei (Douyin remix speed up)", "bebo gamer", 157, TrackKind.VIDEO, "bebo gamer")
        val eightD = trk("rBfVV61XuFY", "Luo Lei (Douyin Remix) 8D Audio", "Fleya", 106, TrackKind.VIDEO, "Fleya")
        val long = trk("2I7Pc2pZ0aQ", "Luo Lei 落淚 (Super Slowed) 1 hour", "Tlend2", 3633, TrackKind.VIDEO, "Tlend2")

        assertTrue(OfficialAudio.allowsVersionUpload(song, good))
        assertFalse(OfficialAudio.contradictedBy(song, good))
        assertTrue(OfficialAudio.allowsVersionUpload(song, alt))
        assertFalse(OfficialAudio.allowsVersionUpload(song, slowed))
        assertFalse(OfficialAudio.allowsVersionUpload(song, spedUp))
        assertFalse(OfficialAudio.allowsVersionUpload(song, eightD))
        assertFalse(OfficialAudio.allowsVersionUpload(song, long))

        val picked = ITunes.pick(song, listOf(long, eightD, spedUp, slowed, alt, good))
        assertNotNull("Luo Lei (Douyin Remix) must be playable", picked)
        assertTrue(picked!!.id in setOf("6sRa2paEz74", "yXzF9ZzK-tU"))
        assertEquals("Luo Lei (Douyin Remix)", picked.title)
        assertEquals("DJ XS", picked.artist)
        assertNull(ITunes.pick(song, listOf(slowed, spedUp, eightD, long)))

        val sources = OfficialSources.pick(song, listOf(slowed, good))
        assertNotNull(sources)
        assertEquals("6sRa2paEz74", sources!!.id)
        assertTrue(OfficialAudio.isSearchableSong(good.title, "Brydid", song.title))
        assertTrue(OfficialAudio.isOfficialMusic(good.title, "", "DJ XS", song.title))
        // A song's own title (not "") is what the caller passes so the word is not blocked.
        assertTrue(source("data/OfficialMusic.kt").contains("OfficialAudio.isOfficialMusic(track.title, channel, track.artist, track.title)"))
        assertTrue(source("data/QuickPicks.kt").contains("track.title\n        )"))
        assertTrue(source("data/SearchFill.kt").contains("OfficialAudio.isOfficialMusic(row.title, channel, row.artist, row.title)"))
    }

    @Test
    fun repeatedIoUnspecifiedSwitchesToAnotherVideoId() {
        assertTrue(PlaybackRecovery.isIoUnspecified("ERROR_CODE_IO_UNSPECIFIED"))
        assertFalse(PlaybackRecovery.isIoUnspecified("ERROR_CODE_IO_BAD_HTTP_STATUS"))
        assertFalse(PlaybackRecovery.shouldSwitchVideo("ERROR_CODE_IO_UNSPECIFIED", 1))
        assertTrue(PlaybackRecovery.shouldSwitchVideo("ERROR_CODE_IO_UNSPECIFIED", 2))
        assertFalse(PlaybackRecovery.shouldSwitchVideo("ERROR_CODE_IO_BAD_HTTP_STATUS", 3))
        assertEquals(2, PlaybackRecovery.ALTERNATE_AFTER)

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("PlaybackRecovery.shouldSwitchVideo(error.errorCodeName, streak) && tryAlternateVideo(id)"))
        assertTrue(pm.contains("StreamResolver.penalizeAgent(it)"))
        assertTrue(pm.contains("ITunes.matchAlternate(row, exclude)"))
        assertTrue(pm.contains("skipToNextItem(id, \"대체 음원 없음\")"))
        assertTrue(pm.contains("ioFailures.remove(id)"))
        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("suspend fun matchAlternate("))
        assertTrue(itunes.contains("it.id !in excludeIds"))
        assertTrue(source("player/PlaybackRecovery.kt").contains("const val ALTERNATE_AFTER = 2"))
    }

    // ---- 5. TrackGap: rest before the next song's first sound ---------------------------

    @Test
    fun trackGapHoldsBeforeNextSoundsAndRestartsAtZero() {
        assertFalse(TrackGap.shouldHold(0, 0))
        assertTrue(TrackGap.shouldHold(2, 0))
        assertTrue(TrackGap.shouldHold(2, 399))
        assertFalse(TrackGap.shouldHold(2, 401))
        assertEquals(0L, TrackGap.RESTART_MS)

        val pm = source("player/PlaybackManager.kt")
        val gapFn = pm.substringAfter("private fun holdForGap()").substringBefore("private fun restoreGapVolume()")
        assertTrue(gapFn.contains("runCatching { now.volume = 0f }"))
        assertTrue(gapFn.contains("runCatching { now.playWhenReady = false }"))
        assertTrue(gapFn.contains("runCatching { now.seekTo(TrackGap.RESTART_MS) }"))
        assertTrue(gapFn.contains("p.seekTo(TrackGap.RESTART_MS)"))
        assertTrue(gapFn.contains("p.volume = sanitizeVolume(lastVolume, 1f)"))
        assertTrue(gapFn.contains("if (!p.isPlaying) p.play()"))
        assertFalse("the gap no longer pauses after the next song started", gapFn.contains("now.pause()"))
        assertTrue(pm.contains("private fun cancelGap()"))
        assertTrue(pm.contains("cancelGap()"))
        assertTrue(pm.contains("gapMuted"))
    }

    // ---- 6. on-device recommendations ---------------------------------------------------

    @Test
    fun satisfactionProxyScoresListensCompletionSavesAndEarlySkips() {
        val now = 1_800_000_000_000L
        fun event(id: String, trackId: String, title: String, artist: String, listened: Long, completed: Boolean = false, skipped: Boolean = false, ageDays: Int = 0) = PlayEvent(
            id = id, trackId = trackId, title = title, artist = artist, thumbnail = null,
            startedAt = now - ageDays * 86_400_000L, listenedMs = listened, durationMs = 210_000L,
            completed = completed, skipped = skipped
        )
        val events = listOf(
            event("1", "goodsong001", "Good Song", "Artist One", 210_000, completed = true),
            event("2", "heard40001", "Heard Song", "Artist Two", 40_000),
            event("3", "skipsong001", "Skip Song", "Artist Three", 8_000, skipped = true),
            event("4", "oldskip0001", "Old Skip", "Artist Six", 5_000, skipped = true, ageDays = 120)
        )
        val liked = trk("likedsong01", "Liked Song", "Artist Four")
        val saved = trk("savedsong01", "Saved Song", "Artist Five")
        val profile = Satisfaction.compute(events, favorites = listOf(liked), saved = listOf(saved), now = now)
        val good = trk("goodsong001", "Good Song", "Artist One")
        val heard = trk("heard40001", "Heard Song", "Artist Two")
        val skip = trk("skipsong001", "Skip Song", "Artist Three")
        val oldSkip = trk("oldskip0001", "Old Skip", "Artist Six")
        assertTrue(profile.song(good) > profile.song(heard))
        assertTrue(profile.song(heard) > 0.0)
        assertTrue(profile.song(skip) < 0.0)
        assertTrue(profile.song(oldSkip) > profile.song(skip) && profile.song(oldSkip) < 0.0)
        assertTrue(profile.song(liked) >= Satisfaction.LIKE)
        assertTrue(profile.song(saved) >= Satisfaction.PLAYLIST_SAVE)
        assertTrue(profile.artist("Artist One") > profile.artist("Artist Two"))
        assertTrue(profile.artist("Artist Two") > profile.artist("Artist Three"))
        val other = trk("other000001", "Other Song", "Artist One")
        assertTrue(profile.score(other) > 0.0)
        val byTitle = trk("", " good  song ", "Artist One")
        assertEquals(profile.song(good), profile.song(byTitle), 0.0001)
        val ordered = Taste.orderTracks(null, listOf(skip, heard, good), null, profile)
        assertEquals(listOf("goodsong001", "heard40001", "skipsong001"), ordered.map { it.id })
        val queued = ListenFlow.rank(null, listOf(skip, good), null, null, profile)
        assertEquals("goodsong001", queued.first().id)
        assertTrue(source("data/VeloSync.kt").contains("SatisfactionCenter.refresh(state)"))
        assertTrue(source("data/VeloSync.kt").contains("SatisfactionCenter.clear()"))
        assertTrue(source("data/Taste.kt").contains("satisfaction: SatisfactionProfile? = null"))
        assertTrue(source("data/QuickPicks.kt").contains("ArtistDiversity.WINDOW"))
    }

    @Test
    fun exploreMixKeepsSeventyThirtyAndArtistDiversitySpacesOneArtist() {
        fun t(i: Int, artist: String) = trk("e%010d".format(i), "Song $i", artist)
        val familiar = (1..40).map { t(it, "Fam$it") }
        val explore = (1..40).map { t(100 + it, "Exp$it") }
        assertEquals(21 to 9, ExploreMix.quota(30))
        assertEquals(7 to 3, ExploreMix.quota(10))
        assertEquals(70, ExploreMix.FAMILIAR_PERCENT)
        assertEquals(30, ExploreMix.EXPLORE_PERCENT)
        val mixed = ExploreMix.mix(familiar, explore, 30)
        assertEquals(30, mixed.size)
        assertEquals(21, mixed.count { it.artist.startsWith("Fam") })
        assertEquals(9, mixed.count { it.artist.startsWith("Exp") })
        assertTrue(mixed[2].artist.startsWith("Exp"))
        assertTrue(mixed[5].artist.startsWith("Exp"))
        assertTrue(mixed[9].artist.startsWith("Exp"))
        assertFalse(ExploreMix.isExploreSlot(0))
        assertEquals(familiar.take(10).map { it.id }, ExploreMix.mix(familiar, emptyList(), 10).map { it.id })
        assertEquals(explore.take(5).map { it.id }, ExploreMix.mix(emptyList(), explore, 5).map { it.id })
        val dup = ExploreMix.mix(familiar.take(4), explore.take(1), 10)
        assertEquals(dup.map { it.id }.distinct().size, dup.size)

        val same = (1..10).map { t(200 + it, "Same Artist") }
        val others = (1..12).map { t(300 + it, "Other $it") }
        val spaced = ArtistDiversity.fill(same.take(3) + others.take(1) + same.drop(3) + others.drop(1), 12)
        assertTrue(spaced.size >= 5)
        for (i in spaced.indices) {
            val artist = TasteProfile.normalize(spaced[i].artist)
            val back = spaced.subList((i - ArtistDiversity.WINDOW).coerceAtLeast(0), i)
            assertFalse("artist repeated inside the window at $i", back.any { TasteProfile.normalize(it.artist) == artist })
        }
        assertTrue(spaced.count { TasteProfile.normalize(it.artist) == TasteProfile.normalize("Same Artist") } <= ArtistDiversity.MAX_TOTAL)

        assertTrue(source("data/QuickPicks.kt").contains("recentArtists.any { it == artistKey }"))
        assertTrue(source("data/QuickPicks.kt").contains("while (recentArtists.size > ArtistDiversity.WINDOW)"))
        assertTrue(source("data/DailyMix.kt").contains("ArtistDiversity.fill((head + shuffled)"))
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("ExploreMix.quota(QuickPicks.PAGE)"))
        assertTrue(vm.contains("ExploreMix.mix(fam, exp, limit = QuickPicks.PAGE)"))
        assertTrue(vm.contains("ArtistDiversity.fill(picked, FreshPicks.LIMIT)"))
        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("ExploreMix.mix(familiar, explore, need)"))
        assertTrue(pm.contains("ArtistDiversity.fill(rows, need, leading = recentArtists)"))
        assertTrue(pm.contains("SatisfactionCenter.current()"))
        assertTrue(source("data/ListenFlow.kt").contains("0.5 * sat"))
        assertTrue(source("data/Taste.kt").contains("0.5 * m"))
        assertTrue(source("net/Radio.kt").contains("SatisfactionCenter.current()"))
    }

    @Test
    fun daylistSlotTitleAndOfflineMixFollowTheDeviceClock() {
        val zone = TimeZone.getTimeZone("Asia/Seoul")
        fun at(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
            Calendar.getInstance(zone).apply {
                set(y, m - 1, d, h, min, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis
        val thuEvening = Daylist.slot(at(2026, 12, 24, 19), zone)
        assertEquals(DayBand.Evening, thuEvening.band)
        assertFalse(thuEvening.weekend)
        assertEquals("목", thuEvening.weekdayName)
        assertEquals("2026-12-24", thuEvening.dayKey)
        assertEquals("목요일 저녁 · 하루를 정리하는 저녁 믹스", Daylist.title(thuEvening))

        val satLate = Daylist.slot(at(2026, 12, 26, 23), zone)
        assertEquals(DayBand.LateNight, satLate.band)
        assertTrue(satLate.weekend)
        assertEquals("토요일 심야 · 주말 심야, 감성에 잠기는 믹스", Daylist.title(satLate))

        val sunEvening = Daylist.slot(at(2026, 12, 27, 20), zone)
        assertEquals(DayBand.Evening, sunEvening.band)
        assertTrue(sunEvening.weekend)
        assertEquals("일요일 저녁 · 주말 저녁, 들뜨는 믹스", Daylist.title(sunEvening))

        val monAfternoon = Daylist.slot(at(2026, 12, 28, 14), zone)
        assertEquals(DayBand.Afternoon, monAfternoon.band)
        assertFalse(monAfternoon.weekend)
        assertEquals("월요일 오후 · 오후를 달래는 나른한 믹스", Daylist.title(monAfternoon))

        assertEquals(DayBand.LateNight, Daylist.bandOf(4))
        assertEquals(DayBand.Morning, Daylist.bandOf(5))
        assertEquals(DayBand.Morning, Daylist.bandOf(11))
        assertEquals(DayBand.Afternoon, Daylist.bandOf(12))
        assertEquals(DayBand.Afternoon, Daylist.bandOf(17))
        assertEquals(DayBand.Evening, Daylist.bandOf(18))
        assertEquals(DayBand.Evening, Daylist.bandOf(21))
        assertEquals(DayBand.LateNight, Daylist.bandOf(22))
        assertEquals(DayBand.LateNight, Daylist.bandOf(0))
        val buckets = DayBand.entries.flatMap { b -> listOf("${b.name}_weekday", "${b.name}_weekend") }.toSet()
        assertEquals(8, buckets.size)

        fun tr(prefix: Char, i: Int) = trk("$prefix%010d".format(i), "$prefix Song $i", "$prefix Artist $i")
        val favs = (1..20).map { tr('f', it) }
        val rest = (1..20).map { tr('r', it) }
        val evening = Daylist.compose(thuEvening, favs, emptyList(), rest, 20)
        val eveningAgain = Daylist.compose(thuEvening, favs, emptyList(), rest, 20)
        assertEquals("same slot and day is the same order", evening.map { it.id }, eveningAgain.map { it.id })
        assertEquals(20, evening.size)
        assertEquals(14, evening.count { it.artist.startsWith("f Artist") })
        assertEquals(6, evening.count { it.artist.startsWith("r Artist") })
        assertEquals("first song stays the familiar favourite", favs[0].id, evening[0].id)
        val afternoon = Daylist.compose(monAfternoon, favs, emptyList(), rest, 20)
        assertEquals(evening.map { it.id }.toSet(), afternoon.map { it.id }.toSet())
        assertFalse("another slot rotates the order", evening.map { it.id } == afternoon.map { it.id })
        val oneArtist = (1..10).map { trk("s%010d".format(it), "Same $it", "Only Artist") }
        val spaced = Daylist.compose(thuEvening, oneArtist, emptyList(), emptyList(), 20)
        assertTrue(spaced.size <= ArtistDiversity.MAX_TOTAL)

        val vm = source("MainViewModel.kt")
        val daylistFn = vm.substringAfter("private suspend fun daylistSongs(").substringBefore("/**\n     * The songs of 새로 들어보기")
        assertTrue(daylistFn.contains("Daylist.compose("))
        assertFalse("daylist must not call the store", daylistFn.contains("ITunes"))
        assertFalse("daylist must not call YouTube", daylistFn.contains("InnerTube"))
        assertTrue(vm.contains("private fun daylistTitle(now: Long = System.currentTimeMillis()): String =\n        Daylist.title(Daylist.slot(now))"))
        assertTrue(vm.contains("if (daylist.isNotEmpty()) out.add(minOf(1, out.size), MusicSection(dayTitle, tracks = daylist))"))
    }

    // ---- 7. Korean ↔ English artist names ------------------------------------------------

    @Test
    fun koreanArtistNamesFindEnglishArtistsThroughItunesAndCatalogue() {
        val pairs = mapOf(
            "시스템 서울" to "System Seoul",
            "뉴진스" to "NewJeans",
            "르세라핌" to "LE SSERAFIM",
            "아일릿" to "ILLIT",
            "방탄소년단" to "BTS",
            "트와이스" to "TWICE",
            "블랙핑크" to "BLACKPINK",
            "데이식스" to "DAY6",
            "스트레이 키즈" to "Stray Kids",
            "세븐틴" to "SEVENTEEN",
            "에스파" to "aespa",
            "아이브" to "IVE"
        )
        for ((ko, en) in pairs) {
            assertEquals(en, ArtistAliases.latin(ko))
            assertEquals(ko, ArtistAliases.korean(en))
            assertTrue("same artist $ko/$en", ArtistAliases.same(ko, en))
            assertTrue("alias term for $ko", ArtistAliases.dictionaryTerms(ko).any { it == en.lowercase() })
        }
        assertEquals(listOf("system seoul"), ArtistAliases.dictionaryTerms("시스템 서울"))
        assertTrue(ArtistAliases.dictionaryTerms("뉴진스 하이프 보이").any { it.contains("newjeans") && it.contains("하이프 보이") })
        assertTrue(ArtistAliases.isPureAlias("시스템 서울"))
        assertFalse(ArtistAliases.isPureAlias("시스템 서울 공연"))
        assertNotNull(ArtistAliases.romanTerm("시스템 서울"))
        assertTrue(ArtistAliases.searchTerms("뉴진스").contains("newjeans"))
        assertNull(ArtistAliases.romanTerm("System Seoul"))
        assertFalse(ArtistAliases.same("system seoul", "김광석"))

        assertTrue(OfficialAudio.sameArtist("System Seoul", "시스템 서울"))
        assertTrue(OfficialAudio.sameArtist("시스템 서울", "system seoul"))
        assertTrue(OfficialAudio.titleNamesArtist("system seoul", "시스템 서울 - WISH YOU 행복"))
        assertTrue(com.velomusic.app.net.ArtistNames.matches("시스템 서울", "system seoul"))
        assertTrue(com.velomusic.app.net.ArtistNames.querySet("시스템 서울").contains("System Seoul"))
        assertEquals("System Seoul", ITunes.latinArtist("시스템 서울"))
        assertEquals("뉴진스", ITunes.koreanArtist("NewJeans"))

        val store = listOf(
            trk("itunes:7001", "WISH YOU 행복", "system seoul, ycs & sn7", 215).copy(match = "WISH YOU 행복 system seoul"),
            trk("itunes:7002", "Summer Time : D", "system seoul & ycs", 198).copy(match = "Summer Time : D system seoul")
        )
        val upload = "시스템 서울 - WISH YOU 행복"
        val credit = CatalogueMerge.cleanCredit(upload)
        assertEquals("WISH YOU 행복", credit.title)
        assertEquals("시스템 서울", credit.artist)
        val matched = CatalogueMerge.matchStore(credit.title, credit.artist, 215, upload, store)
        assertNotNull("Korean spelling matches the English store artist", matched)
        assertEquals("itunes:7001", matched!!.id)

        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("ArtistAliases.dictionaryTerms(q)"))
        assertTrue(itunes.contains("fetchAnswer(alias, limit)"))
        assertTrue(itunes.contains("ArtistAliases.isPureAlias(q)"))
        assertTrue(itunes.contains("ArtistAliases.romanTerm(q)"))
        assertTrue(itunes.contains("hits(q, songs, limit, aliases)"))
        assertTrue(source("MainViewModel.kt").contains("ArtistAliases.dictionaryTerms(q)"))
        assertTrue(source("net/OfficialAudio.kt").contains("ArtistAliases.same(one, other)"))
        assertTrue(source("data/CatalogueMerge.kt").contains("ArtistAliases.same(row.artist, artist)"))
    }

    // ---- 8. audio quality: itag 251 → AAC 140 + low-quality uploads blocked --------------

    @Test
    fun wifiHighQualityTakesOpus251ThenAac140AndBlocksLowQualityUploads() {
        fun fmt(itag: Int, bitrate: Long, mime: String) = Format(itag, mime, bitrate, "https://x/$itag", 0, 0, "")
        val opus251 = fmt(251, 160_000, "audio/webm; codecs=\"opus\"")
        val opus250 = fmt(250, 70_000, "audio/webm; codecs=\"opus\"")
        val aac141 = fmt(141, 256_000, "audio/mp4; codecs=\"mp4a.40.2\"")
        val aac140 = fmt(140, 130_000, "audio/mp4; codecs=\"mp4a.40.2\"")
        val aac139 = fmt(139, 48_000, "audio/mp4; codecs=\"mp4a.40.2\"")
        fun data(formats: List<Format>) = PlayerData(
            videoId = "ipOih_lghwo", title = "What Is Love?", author = "TWICE", lengthSec = 209,
            thumbnail = null, audio = formats, video = emptyList(), progressive = emptyList(),
            captions = emptyList(), playable = true, reason = null
        )
        val previous = StreamResolver.AudioQuality.current
        try {
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Auto
            assertEquals(251, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus250, opus251)))?.itag)
            assertEquals(251, StreamResolver.chooseAudio(data(listOf(aac141, opus251)))?.itag)
            assertEquals(140, StreamResolver.chooseAudio(data(listOf(aac139, aac140)))?.itag)
            assertEquals(141, StreamResolver.chooseAudio(data(listOf(aac139, aac141)))?.itag)
            assertEquals(140, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus250)))?.itag)
            StreamResolver.AudioQuality.current = StreamResolver.AudioQuality.Saver
            assertEquals(139, StreamResolver.chooseAudio(data(listOf(aac139, aac140, opus251)))?.itag)
        } finally {
            StreamResolver.AudioQuality.current = previous
        }
        val resolver = source("player/StreamResolver.kt")
        assertTrue(resolver.contains("const val ITAG_OPUS_160 = 251"))
        assertTrue(resolver.contains("const val ITAG_AAC_128 = 140"))
        assertTrue(resolver.contains("pool.filter { it.itag == ITAG_OPUS_160 }"))
        assertFalse("audio pick is not limited to the mp4/AAC pool", resolver.contains("val mp4 = withUrl.filter { it.mime.contains(\"mp4\") }"))
        assertTrue(source("data/SettingsStore.kt").contains("if (changed) com.velomusic.app.player.StreamUrlCache.clear()"))

        assertTrue(OfficialAudio.isLowQualityUpload("TWICE - What Is Love? (저음질)"))
        assertTrue(OfficialAudio.isLowQualityUpload("What Is Love (low quality audio)"))
        val song = trk("itunes:1449079161", "What Is Love?", "TWICE", 228, album = "Summer Nights").copy(match = "What Is Love? TWICE")
        val low = trk("LLLLLLLLLLL", "TWICE - What Is Love? (저음질)", "TWICE", 228, TrackKind.VIDEO, "TWICE")
        assertEquals(4, OfficialAudio.searchPriority(low, "What Is Love?"))
        val good = trk("ipOih_lghwo", "TWICE (트와이스) - What Is Love? [HAN|ROM|ENG Color Coded Lyrics]", "krystalized", 209, TrackKind.VIDEO, "krystalized")
        assertEquals("ipOih_lghwo", ITunes.pick(song, listOf(low, good))?.id)
    }

    // ---- steering: English lyric alias (눈 / 릴타치 & 호치키스 → Snow) --------------------

    @Test
    fun koreanSongGetsEnglishLyricAliasSnow() {
        val snowTrack = trk("itunes:1638101788", "눈", "릴타치 & 호치키스", 206, album = "School Rapper3 Team-Battle, Pt. 1 - EP")
        val usRow = trk("itunes:1638101788", "Snow", "Lil tachi & HOTCHKISS", 205, album = "School Rapper3 Team-Battle, Pt. 1 - EP")
        val picked = ITunes.pickEnglish(snowTrack, listOf(usRow, trk("itunes:2", "Air Conditioner (feat. Lil tachi)", "Hotchkiss", 183)))
        assertNotNull("눈 (206초) → Snow (205.7초)", picked)
        assertEquals("Snow", picked!!.title)
        assertEquals("Lil tachi & HOTCHKISS", picked.artist)
        val noMatch = ITunes.pickEnglish(snowTrack, listOf(trk("itunes:3", "Other Song", "Other", 120)))
        assertNull(noMatch)
        val pairs = ITunes.lyricAliasPairs("Snow", "Lil tachi & HOTCHKISS")
        assertTrue(pairs.contains("Snow" to "Lil tachi & HOTCHKISS"))
        assertTrue(pairs.contains("Snow" to "Lil tachi"))
        assertTrue(pairs.contains("Snow" to "HOTCHKISS"))
        assertEquals(3, pairs.size)

        val itunes = source("net/ITunes.kt")
        assertTrue(itunes.contains("lookup?id=\$id&country=US"))
        assertTrue(itunes.contains("fetch(term, 10, \"US\", \"en_us\")"))
        assertTrue(itunes.contains("suspend fun englishCredit("))
        assertTrue(itunes.contains("fun pickEnglish("))
        assertTrue(itunes.contains("fun lyricAliasPairs("))
        val repo = source("net/LyricsRepository.kt")
        assertTrue(repo.contains("ITunes.englishCredit(track)"))
        assertTrue(repo.contains("ITunes.lyricAliasPairs(english.title, english.artist)"))
        assertTrue(repo.contains("#en:"))
    }

    // ---- steering: 관련 아티스트만, 본인 청취 기록 폴백 제거 ----------------------------

    @Test
    fun similarArtistsNeverUseTheListenersOwnHistory() {
        val unrelated = listOf(
            trk("f1", "SUPADOPA", "아야츠노 유니"),
            trk("f2", "체포하겠어", "아일릿"),
            trk("f3", "이오몽의 노래", "이오몽")
        )
        val library = LibraryState(
            favorites = unrelated,
            recent = unrelated,
            playlists = listOf(Playlist(id = "p1", name = "내 플리", tracks = unrelated + trk("r1", "Snow", "릴타치")))
        )
        val none = ArtistCatalog.similarArtists(
            artist = "릴타치",
            library = library,
            others = listOf(trk("s1", "Snow", "릴타치 & 호치키스")),
            related = emptyList()
        )
        // Only the real collaborator (호치키스) is offered, never the listener's own acts.
        assertFalse(none.any { it.name == "아야츠노 유니" || it.name == "아일릿" || it.name == "이오몽" })
        assertTrue(none.any { it.name == "호치키스" })
        assertEquals("함께 작업한 아티스트", none.first { it.name == "호치키스" }.reason)

        // With nothing related at all the shelf is empty (hidden, never filled with history).
        val empty = ArtistCatalog.similarArtists(
            artist = "릴타치",
            library = library,
            others = listOf(trk("s2", "Snow", "릴타치")),
            related = emptyList()
        )
        assertTrue(empty.isEmpty())

        // A real related list from YT Music / Deezer stays, with the related reason.
        val related = listOf(ArtistCatalog.ArtistRef("Kid Milli", null, "비슷한 아티스트"))
        val withRelated = ArtistCatalog.similarArtists("릴타치", library, emptyList(), emptySet(), related)
        assertEquals(listOf("Kid Milli"), withRelated.map { it.name })
        assertEquals("비슷한 아티스트", withRelated[0].reason)

        assertEquals(listOf("호치키스"), ArtistCatalog.collaborators(trk("s1", "Snow", "릴타치 & 호치키스"), "릴타치"))
        assertTrue(ArtistCatalog.collaborators(trk("s3", "Snow (Feat. HOTCHKISS)", "릴타치"), "릴타치").contains("HOTCHKISS"))

        val catalog = source("data/ArtistCatalog.kt")
        assertFalse("the library fallback is gone", catalog.contains("library.playlists.forEach"))
        assertFalse(catalog.contains("reason = if (entry.value >= 3) \"함께 듣는 아티스트\""))
        assertTrue(catalog.contains("fun collaborators("))
        val vm = source("MainViewModel.kt")
        assertTrue(vm.contains("Deezer.relatedArtists(key, 8)"))
        assertFalse(vm.contains("ArtistRef(ref.name, ref.image, \"함께 듣는 아티스트\")"))
        // Deezer related parsing (free, keyless).
        val deezer = source("net/Deezer.kt")
        assertTrue(deezer.contains("\$ARTIST/\$id/related"))
        assertTrue(deezer.contains("suspend fun relatedArtists("))
        assertEquals(123L, com.velomusic.app.net.Deezer.parseArtistId("""{"data":[{"id":123,"name":"Lil tachi"}]}""", "릴타치"))
        val relatedJson = """{"data":[{"name":"Kid Milli","picture_big":"https://img/k"},{"name":"릴타치","picture_big":"https://img/r"}]}"""
        val parsed = com.velomusic.app.net.Deezer.parseRelated(relatedJson)
        assertEquals(2, parsed.size)
        assertEquals("Kid Milli", parsed[0].name)
        assertEquals("https://img/k", parsed[0].image)
    }

    @Test
    fun recommendationSourcesArePresent() {
        // Source-level checks for the pieces that run on a device only.
        assertTrue(source("data/Satisfaction.kt").contains("object SatisfactionCenter"))
        assertTrue(source("data/ExploreMix.kt").contains("EXPLORE_PERCENT = 30"))
        assertTrue(source("data/ArtistDiversity.kt").contains("WINDOW = 5"))
        assertTrue(source("data/Daylist.kt").contains("enum class DayBand"))
        assertTrue(source("data/ArtistAliases.kt").contains("\"시스템 서울\" to \"System Seoul\""))
        assertTrue(source("data/CatalogueMerge.kt").contains("fun matchStoreRows("))
        assertTrue(source("data/CatalogueMerge.kt").contains("fun webCatalogue("))
    }
}
