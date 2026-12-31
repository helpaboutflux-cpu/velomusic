package com.velomusic.app

import com.velomusic.app.data.Blocklist
import com.velomusic.app.data.LibraryBackup
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.LkAuth
import com.velomusic.app.data.PlayEvent
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Profile
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.SavedAlbum
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.SyncProfiles
import com.velomusic.app.data.SyncRecovery
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.Format
import com.velomusic.app.net.InnerTube
import com.velomusic.app.net.PlayerData
import com.velomusic.app.player.StreamResolver
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.18 — 오프라인 보관함 JSON 백업, 보관함 복구 v2(서버 스냅샷·원격 축소 금지 가드·복구 진단),
 * 유튜브 재생 수정(Y1~Y5), 아티스트 페이지 히어로·내비게이션 바 버그 2건.
 */
class V21517Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun track(id: String, title: String) =
        Track(id = id, title = title, artist = "가수", kind = TrackKind.MUSIC)

    private fun event(id: String, title: String) = PlayEvent(
        id = id, trackId = "t-$id", title = title, artist = "가수", thumbnail = null,
        startedAt = 1_000L, listenedMs = 30_000L
    )

    private fun fmt(itag: Int, mime: String, height: Int = 0, url: String? = "https://x/$itag") =
        Format(itag, mime, 100_000L, url, 0, height, "")

    private fun playerData(
        audio: List<Format> = listOf(fmt(140, "audio/mp4")),
        video: List<Format> = emptyList(),
        progressive: List<Format> = emptyList()
    ) = PlayerData(
        videoId = "dQw4w9WgXcQ", title = "곡", author = "가수", lengthSec = 200, thumbnail = null,
        audio = audio, video = video, progressive = progressive,
        captions = emptyList(), playable = true, reason = null
    )

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21517() {
        assertEquals("2.15.28", BuildConfig.VERSION_NAME)
        assertEquals(83, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 83"))
        assertTrue(gradle.contains("versionName = \"2.15.28\""))
        assertTrue(
            File(app, "release-notes-2.15.28.md").isFile ||
                File("release-notes-2.15.28.md").isFile ||
                File("../release-notes-2.15.28.md").isFile ||
                File("../../release-notes-2.15.28.md").isFile
        )
    }

    // ---- 1. offline backup file ----------------------------------------------------------

    @Test
    fun theBackupFileRoundTripsAndUnionsWithoutLosingARow() {
        val mine = LibraryState(
            favorites = listOf(track("f1", "좋아요 1")),
            playlists = listOf(Playlist("pl1", "내 플리", listOf(track("a", "곡1")), 10, updatedAt = 10)),
            playEvents = listOf(event("e1", "들은 곡")),
            followedArtists = listOf("아이유"),
            albums = listOf(SavedAlbum("al1", "앨범", "가수")),
            recent = listOf(track("r1", "최근 곡")),
            hiddenLikes = setOf("gone"),
            lyricOffsets = mapOf("t1" to 350L),
            lyricSources = mapOf("t1" to "lrclib"),
            releaseWatch = mapOf("아이유" to "sig1")
        )
        val blocks = Blocklist(tracks = mapOf("b1" to "차단곡|가수"), artists = setOf("차단가수"))
        val doc = LibraryBackup.build(
            state = mine,
            blocks = blocks,
            accountEmail = "helpaboutflux@gmail.com",
            profileId = "default",
            appVersion = "2.15.22",
            now = 1_700_000_000_000L
        )
        assertEquals("velomusic-backup", doc.optString("format"))
        assertEquals(1, doc.optInt("formatVersion"))
        assertEquals("helpaboutflux@gmail.com", doc.optString("accountEmail"))
        assertEquals(1_700_000_000_000L, doc.optLong("exportedAt"))
        assertTrue(LibraryBackup.fileName(1_700_000_000_000L).startsWith("velomusic-backup-"))

        // A key this build has never heard of is ignored; the rest comes back whole.
        doc.put("someFutureField", JSONObject().put("x", 1))
        val parsed = LibraryBackup.parse(doc.toString())
        assertEquals(listOf("f1"), parsed.state.favorites.map { it.id })
        assertEquals(listOf("pl1"), parsed.state.playlists.map { it.id })
        assertEquals(listOf("e1"), parsed.state.playEvents.map { it.id })
        assertEquals(listOf("아이유"), parsed.state.followedArtists)
        assertEquals(listOf("al1"), parsed.state.albums.map { it.id })
        assertEquals(listOf("r1"), parsed.state.recent.map { it.id })
        assertEquals(350L, parsed.state.lyricOffsets["t1"])
        assertEquals("lrclib", parsed.state.lyricSources["t1"])
        assertEquals("sig1", parsed.state.releaseWatch["아이유"])
        assertEquals(blocks, parsed.blocks)
        assertEquals(1, parsed.counts.favorites)
        assertEquals(1, parsed.counts.playlistTracks)

        // 기존에 합치기: the phone keeps its own rows and gains the file's.
        val phone = LibraryState(
            favorites = listOf(track("f2", "폰 좋아요")),
            playEvents = listOf(event("e2", "폰 기록")),
            recent = listOf(track("r2", "폰 최근"))
        )
        val (union, unionBlocks) = LibraryBackup.union(phone, Blocklist(), parsed)
        assertEquals(setOf("f1", "f2"), union.favorites.map { it.id }.toSet())
        assertEquals(setOf("e1", "e2"), union.playEvents.map { it.id }.toSet())
        assertEquals(listOf("r2", "r1"), union.recent.map { it.id })
        assertEquals(setOf("b1"), unionBlocks.tracks.keys)
        assertTrue("a union never loses a phone row", SyncMerge.lostRows(phone, union).isEmpty())

        // A foreign file, a newer format and empty text are refused with a reason.
        val refused = listOf(
            "not json",
            JSONObject().put("format", "other-app").put("share", JSONObject()).toString(),
            doc.put("formatVersion", 99).toString()
        )
        refused.forEach { text ->
            val ok = runCatching { LibraryBackup.parse(text) }.isFailure
            assertTrue("refused: ${text.take(24)}", ok)
        }
    }

    // ---- 2. server snapshot, shrink guard, diagnostics -----------------------------------

    @Test
    fun theServerSnapshotIsTakenBeforeTheLibraryRowIsOverwritten() {
        val auth = source("data/LkAuth.kt")
        assertTrue(auth.contains("const val SNAPSHOT_KEY_PREFIX = STATE_KEY + \":snap:\""))
        assertTrue(auth.contains("const val MAX_SNAPSHOTS = 6"))
        assertTrue(auth.contains("const val MAX_SNAPSHOT_BYTES = 120 * 1024"))
        assertTrue("the snapshot is taken before the write itself", auth.contains("if (key == STATE_KEY) runCatching { snapshotExisting(payload, token) }"))
        assertTrue(auth.indexOf("snapshotExisting(payload, token)") < auth.indexOf("val first = sendRow(key, payload, session.userId, token)"))
        assertTrue(auth.contains("if (canonicalJson(old) == canonicalJson(next)) return false"))
        assertTrue(auth.contains("if (bytes <= 0 || bytes > MAX_SNAPSHOT_BYTES) return false"))
        assertTrue(auth.contains("timeZone = java.util.TimeZone.getTimeZone(\"UTC\")"))
        assertTrue(auth.contains("keys.dropLast(MAX_SNAPSHOTS).forEach { old -> deleteRow(old, token) }"))
        assertTrue(auth.contains("suspend fun fetchSnapshots(): List<JSONObject>"))
        assertTrue(source("net/Http.kt").contains("fun delete("))
        assertTrue(LkAuth.SNAPSHOT_KEY_PREFIX.startsWith(LkAuth.STATE_KEY))
    }

    @Test
    fun aWriteThatWouldShrinkTheAccountsCopyIsRefusedBeforeThePut() {
        val roster = listOf(
            Profile("default", "나", Profiles.PALETTE.first()),
            Profile("p_x", "운동", Profiles.PALETTE[1])
        )
        val account = LibraryState(
            favorites = listOf(track("f1", "좋아요 1"), track("f2", "좋아요 2")),
            playEvents = listOf(event("e1", "기록 1"))
        )
        val other = LibraryState(favorites = listOf(track("x1", "운동 노래")))
        val previous = SyncProfiles.toPayload(roster, "default", account, null, "phone", previous = null, now = 1_000L)
            .also { doc ->
                // the other profile's share, as a tablet wrote it
                val shares = doc.optJSONObject("profileData")!!
                shares.put("p_x", SyncProfiles.buildData(other, null, savedAt = 500L))
            }
        // The same account written back: nothing lost.
        val same = SyncProfiles.toPayload(roster, "default", account, null, "phone", previous = previous, now = 2_000L)
        assertEquals(emptyList<String>(), SyncProfiles.remoteShrinkLoss(previous, same, "default"))

        // A thin document (the v2.15.15 accident): losses in this profile's share.
        val thin = SyncProfiles.toPayload(roster, "default", LibraryState(), null, "phone", previous = JSONObject().put("profileData", JSONObject()), now = 2_000L)
        val loss = SyncProfiles.remoteShrinkLoss(previous, thin, "default")
        assertTrue("the active share loss is named", loss.any { it.contains("이 프로필 몫") })
        // The other profile's share disappeared from the payload.
        val otherGone = JSONObject(same.toString())
        otherGone.optJSONObject("profileData")!!.remove("p_x")
        val otherLoss = SyncProfiles.remoteShrinkLoss(previous, otherGone, "default")
        assertTrue(otherLoss.any { it.contains("p_x") })

        val sync = source("data/VeloSync.kt")
        assertTrue(sync.contains("val shrink = SyncProfiles.remoteShrinkLoss(remote, payload, profileId)"))
        assertTrue(sync.contains("계정의 보관함이 줄어드는 저장을 막았습니다"))
        assertTrue(sync.indexOf("remoteShrinkLoss(remote, payload, profileId)") < sync.indexOf("val saved = LkAuth.putStateResult(payload)"))
    }

    @Test
    fun theRecoveryDiagnosisCountsEveryShareAndListsSnapshotsNewestFirst() {
        val doc = JSONObject()
            .put("v", 3)
            .put("device", "SM-S928N")
            .put("_remoteUpdatedAt", "2026-12-30T00:10:00+00:00")
            .put("profiles", JSONArray().put(Profile("default", "나", Profiles.PALETTE.first()).toJson()))
            .put(
                "profileData",
                JSONObject()
                    .put("default", JSONObject().put("favorites", JSONArray().put(track("f1", "좋아요").toJson())).put("events", JSONArray()))
                    .put("p_x", JSONObject().put("favorites", JSONArray().put(track("x1", "운동").toJson()).put(track("x2", "운동2").toJson())))
            )
            .put("favorites", JSONArray().put(track("top1", "맨 위").toJson()))
        val snapOld = JSONObject()
            .put("__key", LkAuth.SNAPSHOT_KEY_PREFIX + "20261229-220000")
            .put("_remoteUpdatedAt", "2026-12-29T22:00:00+00:00")
            .put("profileData", JSONObject().put("default", JSONObject().put("favorites", JSONArray().put(track("s1", "옛날").toJson()))))
        val snapNew = JSONObject()
            .put("__key", LkAuth.SNAPSHOT_KEY_PREFIX + "20261230-001000")
            .put("_remoteUpdatedAt", "2026-12-30T00:10:00+00:00")
            .put("profileData", JSONObject().put("default", JSONObject().put("favorites", JSONArray().put(track("s1", "옛").toJson()).put(track("s2", "옛2").toJson()))))

        val d = SyncRecovery.diagnose(doc, listOf(snapOld, snapNew), "default", email = "helpaboutflux@gmail.com")
        assertEquals("helpaboutflux@gmail.com", d.email)
        assertEquals("2026-12-30T00:10:00+00:00", d.updatedAt)
        assertEquals(3, d.docVersion)
        assertEquals(1, d.flat?.favorites)
        assertEquals(listOf("default", "p_x"), d.shares.map { it.id })
        assertEquals(1, d.shares[0].favorites)
        assertEquals(2, d.shares[1].favorites)
        // snapshots newest first, each counted for the profile in hand (top level included by rescueShare)
        assertEquals(listOf("20261230-001000", "20261229-220000"), d.snapshots.map { it.stamp })
        assertEquals(2, d.snapshots[0].share.favorites)
        assertEquals(1, d.snapshots[1].share.favorites)
        assertTrue(d.hasCloud)

        val empty = SyncRecovery.diagnose(null, emptyList(), "default")
        assertFalse(empty.hasCloud)
        assertNotNull(empty.error)
    }

    @Test
    fun theAccountCardLetsTheListenerInspectAndRestoreFromSnapshotsOrShares() {
        val sync = source("data/VeloSync.kt")
        assertTrue(sync.contains("fun inspectNow()"))
        assertTrue(sync.contains("fun restoreRemoteShare(shareId: String)"))
        assertTrue(sync.contains("fun restoreSnapshot(key: String)"))
        assertTrue(sync.contains("SyncRecovery.diagnose(remote, snaps, profileId, email = LkAuth.email)"))
        // nothing silent when signed out or while syncing
        assertTrue(sync.contains("로그인하지 않아 계정 보관함을 읽을 수 없습니다"))
        assertTrue(sync.contains("동기화가 진행 중입니다. 끝나면 다시 눌러 주세요"))
        assertTrue(sync.contains("fun recoverNow()"))

        // v2.15.19: the diagnosis and its keys moved to the dedicated 백업 및 복구 page.
        val me = source("ui/BackupRestoreScreen.kt")
        assertTrue(me.contains("복구 진단"))
        assertTrue(me.contains("VeloSync.inspectNow()"))
        assertTrue(me.contains("VeloSync.restoreRemoteShare(s.id)"))
        assertTrue(me.contains("VeloSync.restoreSnapshot(snap.key)"))
        assertTrue(me.contains("이 몫 합치기"))
        assertTrue(me.contains("이 시점 합치기"))
        assertTrue(me.contains("velomusic:v1"))
    }

    // ---- 3. offline backup in the 나 tab -------------------------------------------------

    @Test
    fun theAccountGroupCarriesTheBackupKeysForEveryState() {
        val me = source("ui/BackupRestoreScreen.kt")
        assertTrue(me.contains("LibraryBackupCard(vm.library, lk?.email.orEmpty())"))
        // SAF create/open, no popup
        assertTrue(me.contains("ActivityResultContracts.CreateDocument(LibraryBackup.MIME)"))
        assertTrue(me.contains("ActivityResultContracts.OpenDocument()"))
        assertTrue(me.contains("LibraryBackup.fileName()"))
        // automatic snapshot before an import, preview and the two modes (overwrite confirmed twice)
        assertTrue(me.contains("val snap = lib.snapshotNow(\"before-import\")"))
        assertTrue(me.contains("기존에 합치기"))
        assertTrue(me.contains("전체 덮어쓰기"))
        assertTrue(me.contains("overwriteStep < 2"))
        assertTrue(me.contains("가져올 백업"))
        val store = source("data/LibraryStore.kt")
        assertTrue(store.contains("fun snapshotNow(tag: String = \"auto\"): File?"))
        assertTrue(store.contains("const val KEEP_SNAPSHOTS = 5"))
        assertFalse("no emoji in the card", me.any { it.code in 0x1F300..0x1FAFF })
    }

    // ---- 4. YouTube: URI, chain, diagnostics -----------------------------------------------

    @Test
    fun aVideoUriChoosesMergedForAnAdaptiveAnswerAndVideoOnlyForAProgressiveFile() {
        val resolver = source("player/StreamResolver.kt")
        val uriFn = resolver.substringAfter("fun videoPlaybackUri(videoId: String): String {")
            .substringBefore("fun isVelo(uri: Uri)")
        assertTrue("no answer yet -> merged, which resolves either way", uriFn.contains("cached(videoId) ?: return mergedUri(videoId)"))
        assertTrue("the same pick decides: a progressive file (height>0)", uriFn.contains("if (chooseVideo(data)?.url != null) return videoUri(videoId)"))
        assertTrue("an adaptive pair -> merged", uriFn.contains("chooseVideoOnly(data) != null && chooseAudio(data) != null) mergedUri(videoId)"))
        assertFalse("the old progressive.any check is gone", uriFn.contains("progressive.any { it.url != null }"))

        val pickFn = resolver.substringAfter("private fun pick(data: PlayerData, wantVideo: Boolean, kind: String): Format?")
            .substringBefore("/** The highest-quality audio")
        assertTrue("a picture item accepts an adaptive half whatever host it came from", pickFn.contains("chooseVideo(data) ?: chooseVideoOnly(data)"))
        assertFalse(pickFn.contains("if (kind == HOST_VIDEO_ONLY || kind == HOST_MERGED)"))

        // merged sound: AAC for an mp4 picture, the normal pick otherwise
        assertEquals(StreamResolver.HOST_MERGED_AUDIO, "mergedaudio")
        assertTrue(resolver.contains("fun mergedAudioUri(videoId: String)"))
        val audio = listOf(fmt(251, "audio/webm; codecs=\"opus\""), fmt(140, "audio/mp4; codecs=\"mp4a.40.2\""))
        val mixed = playerData(audio = audio, video = listOf(fmt(137, "video/mp4; codecs=\"avc1.640028\"", 1080)))
        assertEquals("Opus 251 stays first for a plain audio item", 251, StreamResolver.chooseAudio(mixed)?.itag)
        assertEquals("a merged mp4 picture is joined with AAC", 140, StreamResolver.chooseAudio(mixed, preferMp4 = true)?.itag)
        val webmPicture = playerData(audio = audio, video = listOf(fmt(248, "video/webm; codecs=\"vp9\"", 1080)))
        assertEquals(251, StreamResolver.chooseAudio(webmPicture, preferMp4 = true)?.itag)

        // H.264 first even when AV1 is taller; AV1 only when it is the only picture.
        assertEquals(0, StreamResolver.codecRank("video/mp4; codecs=\"avc1.640028\""))
        assertEquals(3, StreamResolver.codecRank("video/mp4; codecs=\"av01.0.08M.08\""))
        val codecs = playerData(
            video = listOf(
                fmt(399, "video/mp4; codecs=\"av01.0.08M.08\"", 1080),
                fmt(137, "video/mp4; codecs=\"avc1.640028\"", 1080),
                fmt(136, "video/mp4; codecs=\"avc1.4d401f\"", 720)
            )
        )
        assertEquals(137, StreamResolver.chooseVideoOnly(codecs)?.itag)
    }

    @Test
    fun theVideoSourcePromotesASilentVideoHostAndTheChainAsksOneExtraClient() {
        val media = source("player/VeloMediaSource.kt")
        assertTrue(media.contains("if (host == StreamResolver.HOST_MERGED) {"))
        assertTrue(media.contains("if (host == StreamResolver.HOST_VIDEO) {"))
        assertTrue(media.contains("StreamResolver.chooseVideo(cached)?.url == null"))
        assertTrue(media.contains("StreamResolver.chooseVideoOnly(cached) != null"))
        assertTrue(media.contains("StreamResolver.chooseAudio(cached) != null"))
        assertTrue(media.contains("StreamResolver.mergedAudioUri(id)"))
        assertTrue(media.contains("return MergingMediaSource(picture, sound)"))

        fun fmt(itag: Int, mime: String, height: Int = 0) =
            Format(itag, mime, 100_000L, "https://x/$itag", 0, height, "")
        val sound = listOf(fmt(140, "audio/mp4"))
        val adaptive = playerData(audio = sound, video = listOf(fmt(137, "video/mp4", 1080)))
        val muxed = playerData(audio = sound, progressive = listOf(fmt(18, "video/mp4", 360)))
        assertEquals(3, InnerTube.scoreOf(adaptive))
        assertEquals(4, InnerTube.scoreOf(muxed))
        assertTrue(InnerTube.muxedReady(muxed))
        assertFalse(InnerTube.muxedReady(adaptive))
        assertTrue(InnerTube.enoughForPlayback(3, needVideo = true))

        val tube = source("net/InnerTube.kt")
        assertTrue("Y2: one extra client for a muxed file", tube.contains("const val VIDEO_MUXED_EXTRA_CLIENTS = 1"))
        assertTrue(tube.contains("if (askingExtra && extraAsked >= VIDEO_MUXED_EXTRA_CLIENTS) break"))
        assertTrue(tube.contains("audioReady(data) && muxedReady(data) -> 4"))
        assertTrue("Y4: no fallback to the same refused clients", tube.contains("if (allowed.isEmpty()) {"))
        assertFalse(tube.contains("if (allowed.isEmpty()) playerClients else ordered"))
        assertTrue("the refusal reason is a refusal by the resolver's own rule", InnerTube.isRefusal("유튜브가 잠시 재생 요청을 막고 있습니다 (모든 클라이언트 거절)"))
        val blocking = tube.substringAfter("fun playerBlocking(").substringBefore("const val VIDEO_MUXED_EXTRA_CLIENTS")
        assertTrue("a refused video skips the second pass and the signed-in retry", blocking.contains("if (needVideo) return first"))
        assertTrue(blocking.indexOf("if (needVideo) return first") < blocking.indexOf("Thread.sleep(900)"))
        // Y3: per-client lines in the PlaybackLog
        assertTrue(tube.contains("PlaybackLog.note(\n                    \"영상\","))
        assertTrue(tube.contains("player \${client.label} · OK score \$score"))
    }

    @Test
    fun theFailureShowsOnTheStageAndTheRebindHappensOnce() {
        val video = source("ui/VideoScreen.kt")
        assertTrue("the banner sits on the stage", video.contains("val banner = state.error ?: state.notice"))
        assertTrue(video.contains(".align(Alignment.BottomCenter)"))
        assertFalse("no error item buried in the list", video.contains("item(key = \"error\")"))
        assertFalse("no notice item buried in the list", video.contains("item(key = \"notice\")"))

        val pm = source("player/PlaybackManager.kt")
        assertTrue(pm.contains("private val videoRebindDone = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()"))
        assertTrue(pm.contains("if (!videoRebindDone.add(track.id)) {"))
        assertTrue(pm.contains("if (!canShowVideo(track)) {"))
        assertTrue(pm.contains("ExoPlayer \${error.errorCodeName}(\${error.errorCode})"))
        assertTrue(pm.contains("· HTTP \$status"))

        val resolver = source("player/StreamResolver.kt")
        assertTrue(resolver.contains("PlaybackLog.note(\n                    \"영상\","))
        val app = source("ui/App.kt")
        assertTrue(app.contains("com.velomusic.app.net.YouTubeSource.streams(track.id)"))
        assertTrue(app.contains("StreamResolver.coolingDown()"))
    }

    // ---- 5. artist page UI bugs ------------------------------------------------------------

    @Test
    fun theArtistHeroIsClippedAndTheListClearsTheNavigationBar() {
        val artist = source("ui/ArtistScreen.kt")
        assertTrue("hero box clips its picture", artist.contains(".height(photoHeight + bleed).clipToBounds()"))
        assertFalse("the overflowing 120dp extra height is gone", artist.contains("photoHeight + bleed + 120.dp"))
        assertTrue(artist.contains("transformOrigin = TransformOrigin(0.5f, 0f)"))
        assertTrue(artist.contains("import androidx.compose.ui.draw.clipToBounds"))
        assertTrue(
            "the list leaves room for the system navigation bar",
            artist.contains("bottom = NavStackInset + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()")
        )
        assertTrue(artist.contains("import androidx.compose.foundation.layout.WindowInsets"))
        assertTrue(artist.contains("import androidx.compose.foundation.layout.navigationBars"))
    }
}
