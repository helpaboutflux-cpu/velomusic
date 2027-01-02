package com.velomusic.app

import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.Playlist
import com.velomusic.app.data.Profile
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.SyncProfiles
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.15: LK 계정 동기화 수정과 이전 앱 아이콘 복구.
 *
 * 1. 계정이 답하지 않은 것을 "문서가 없다"로 읽지 않는다 — 읽기 실패면 아무것도 쓰지 않고
 *    카드에 이유를 남긴다. 쓰기 실패도 "동기화됐습니다"로 숨기지 않는다.
 * 2. 만료됐거나 거부된 액세스 토큰(401)은 한 번 새로 받아 다시 시도한다.
 * 3. 문서의 맨 위(평평한 옛 필드)는 글을 쓴 프로필이 아니라 첫 프로필(`default`)의 몫이다 —
 *    웹(VeloMusic Web 1.6.0)이 맨 위를 `default`로 접어 넣을 때 프로필이 섞이지 않는다.
 * 4. LK 웹 로그인(LemonCloud)이 실제로 저장하는 `lemon_cloud_session`을 읽는다.
 * 5. 앱 아이콘은 v2.15.13의 아이콘이다(V21514Test의 아이콘 검사가 그 모양을 고정한다).
 */
class V21515Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun track(id: String, title: String) =
        Track(id = id, title = title, artist = "가수", kind = TrackKind.MUSIC)

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21515() {
        assertEquals("2.15.36", BuildConfig.VERSION_NAME)
        assertEquals(91, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 91"))
        assertTrue(gradle.contains("versionName = \"2.15.36\""))
        assertTrue(
            File(app, "release-notes-2.15.33.md").isFile ||
                File("release-notes-2.15.33.md").isFile ||
                File("../release-notes-2.15.33.md").isFile ||
                File("../../release-notes-2.15.33.md").isFile
        )
    }

    // ---- 1. a failed read is not an empty account -----------------------------------------

    @Test
    fun aFailedReadIsReportedNotSwallowedIntoAnEmptyList() {
        val auth = source("data/LkAuth.kt")
        assertTrue("the outcome type exists", auth.contains("sealed class RowResult"))
        assertTrue(auth.contains("data class Ok(val rows: List<JSONObject>) : RowResult()"))
        assertTrue(auth.contains("data class Failed(val status: Int, val message: String) : RowResult()"))
        assertTrue(auth.contains("suspend fun fetchStateResult(): RowResult = queryRowsResult(\"eq\", STATE_KEY)"))
        assertTrue(auth.contains("suspend fun putStateResult(payload: JSONObject): RowResult"))
        assertTrue(auth.contains("suspend fun putRowResult(key: String, payload: JSONObject): RowResult"))

        // The read path answers with the HTTP status and message instead of an empty list.
        val read = auth.substringAfter("private fun getRows(")
            .substringBefore("suspend fun putRow(")
        assertTrue(read.contains("return RowResult.Failed(resp.code, messageOf(text, resp.code))"))
        assertTrue(read.contains("RowResult.Ok(out)"))
        assertFalse("a failed read no longer collapses into emptyList()", read.contains("getOrDefault(emptyList())"))
        assertFalse("token failure says why", auth.contains("val token = token() ?: return emptyList()"))

        // The write path reports a failure too, and refuses a session with no account id.
        val write = auth.substringAfter("private fun sendRow(")
            .substringBefore("// ------------------------------------------------------------------\n    // Helpers")
        assertTrue(write.contains("return RowResult.Failed(resp.code, messageOf(resp.body?.string().orEmpty(), resp.code))"))
        assertTrue(write.contains("계정 정보를 확인하지 못했습니다"))
    }

    @Test
    fun a401RenewsTheTokenOnceAndRetries() {
        val auth = source("data/LkAuth.kt")
        assertTrue("token() can be forced", auth.contains("private suspend fun token(force: Boolean): String?"))
        assertTrue(auth.contains("suspend fun renew(): String? = token(force = true)"))
        val read = auth.substringAfter("private suspend fun queryRowsResult(")
            .substringBefore("private fun getRows(")
        assertTrue(read.contains("if (first is RowResult.Failed && first.status == 401)"))
        assertTrue(read.contains("val renewed = renew() ?: return first"))
        assertTrue(read.contains("return getRows(op, raw, renewed)"))
        val write = auth.substringAfter("suspend fun putRowResult(")
            .substringBefore("private fun sendRow(")
        assertTrue(write.contains("if (first is RowResult.Failed && first.status == 401)"))
        assertTrue(write.contains("return@withContext sendRow(key, payload, session.userId, renewed)"))
    }

    // ---- 2. the sync stops instead of overwriting the cloud --------------------------------

    @Test
    fun theSyncStopsOnAFailedReadAndReportsAFailedWrite() {
        val sync = source("data/VeloSync.kt")
        val body = sync.substringAfter("private suspend fun syncOnce(lib: LibraryStore, rescue: Boolean = false): SyncReport")
            .substringBefore("private fun schedule()")
        assertTrue(body.contains("val fetched = LkAuth.fetchStateResult()"))
        assertTrue(body.contains("if (fetched is LkAuth.RowResult.Failed)"))
        assertTrue(body.contains("throw SyncFailed(\"계정에서 보관함을 읽지 못했습니다 \${detail(fetched)}\")"))
        assertTrue("the read is checked before anything is merged or written", body.indexOf("fetchStateResult()") < body.indexOf("SyncMerge.merge("))
        assertTrue(body.contains("val saved = LkAuth.putStateResult(payload)"))
        assertTrue(body.contains("if (saved is LkAuth.RowResult.Failed)"))
        assertTrue(body.contains("throw SyncFailed(\"계정에 저장하지 못했습니다 \${detail(saved)}\")"))
        assertTrue(sync.contains("class SyncFailed(message: String) : IllegalStateException(message)"))
        // syncNow shows the thrown reason as the card's error.
        assertTrue(sync.contains("error = err.message ?: \"동기화하지 못했습니다\""))
    }

    // ---- 3. the top of the document is the first profile's share ---------------------------

    @Test
    fun topLevelIsTheFirstProfilesShareNotTheWriters() {
        val roster = listOf(
            Profile("default", "나", Profiles.PALETTE.first()),
            Profile("p_x", "운동", Profiles.PALETTE[1])
        )
        val mine = LibraryState(
            playlists = listOf(Playlist("pl1", "내 플리", listOf(track("t1", "곡1")), createdAt = 10, updatedAt = 10)),
            favorites = listOf(track("x1", "나의 노래"))
        )
        val theirs = LibraryState(favorites = listOf(track("y1", "운동 노래")))
        val first = SyncProfiles.toPayload(roster, "default", mine, null, "phone", now = 1000L)
        val second = SyncProfiles.toPayload(roster, "p_x", theirs, null, "phone", previous = first, now = 2000L)

        // The second profile wrote last, but the flat top-level fields are still `default`'s.
        assertEquals("x1", second.optJSONArray("favorites")!!.optJSONObject(0)!!.optString("id"))
        assertEquals(
            "top-level playlists are default's, not the writer's",
            "내 플리",
            second.optJSONArray("playlists")!!.optJSONObject(0)!!.optString("name")
        )
        // VeloMusic Web 1.6.0 folds the top level into `default` only when it is newer:
        // equal stamps mean nothing is folded, so the two profiles never mix.
        val topSavedAt = second.optLong("savedAt")
        val defSavedAt = second.optJSONObject("profileData")!!.optJSONObject("default")!!.optLong("savedAt")
        assertFalse("the web's legacyRoot rule must see rootSavedAt <= defSavedAt", topSavedAt > defSavedAt)
        assertEquals(defSavedAt, topSavedAt)

        // The writer's own share still holds what it wrote, and both shares survive the next write.
        val both = SyncMerge.merge(mine, SyncProfiles.dataFor(second, "default"))
        assertEquals(listOf("x1"), both.favorites.map { it.id })
        assertEquals(listOf("y1"), SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(second, "p_x")).favorites.map { it.id })
        val third = SyncProfiles.toPayload(roster, "default", both, null, "phone", previous = second, now = 3000L)
        assertNotNull(SyncProfiles.dataFor(third, "p_x"))
        assertEquals(listOf("y1"), SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(third, "p_x")).favorites.map { it.id })
    }

    @Test
    fun aLegacyFlatDocumentStillBecomesTheFirstProfilesShare() {
        val flat = JSONObject()
            .put("v", 2)
            .put("savedAt", 500L)
            .put("favorites", JSONArray().put(track("z1", "예전 노래").toJson()))
            .put("playlists", JSONArray())
            .put("events", JSONArray())
        // A second profile logs in on a phone that never migrated the account row.
        val theirs = LibraryState(favorites = listOf(track("z2", "새 프로필 노래")))
        val doc = SyncProfiles.toPayload(
            listOf(Profile("default", "나", Profiles.PALETTE.first()), Profile("p_x", "운동", Profiles.PALETTE[1])),
            "p_x",
            theirs,
            null,
            "phone",
            previous = flat,
            now = 900L
        )
        assertNotNull("the old account is kept as the first profile's share", SyncProfiles.dataFor(doc, "default"))
        assertEquals(listOf("z1"), SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(doc, "default")).favorites.map { it.id })
        assertEquals(listOf("z2"), SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(doc, "p_x")).favorites.map { it.id })
        // The top level is that first share, so the web does not fold it into itself twice.
        assertEquals(doc.optLong("savedAt"), doc.optJSONObject("profileData")!!.optJSONObject("default")!!.optLong("savedAt"))
    }

    @Test
    fun playlistsTravelBetweenTwoPhonesThroughTheAccountDocument() {
        val roster = listOf(Profile("default", "나", Profiles.PALETTE.first()))
        val a = LibraryState(
            playlists = listOf(
                Playlist("pl1", "운동", listOf(track("t1", "곡1"), track("t2", "곡2")), createdAt = 100, updatedAt = 100),
                Playlist("pl2", "공부", listOf(track("t3", "곡3")), createdAt = 200, updatedAt = 200)
            )
        )
        val docA = SyncProfiles.toPayload(roster, "default", a, null, "phoneA", now = 1000L)
        val wireA = JSONObject(docA.toString())
        val mergedB = SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(wireA, "default"))
        assertEquals(2, mergedB.playlists.size)
        assertEquals(2, mergedB.playlists.first { it.id == "pl1" }.tracks.size)
        val docB = SyncProfiles.toPayload(roster, "default", mergedB, null, "phoneB", previous = wireA, now = 2000L)
        val mergedA = SyncMerge.merge(a, SyncProfiles.dataFor(JSONObject(docB.toString()), "default"))
        assertEquals(setOf("pl1", "pl2"), mergedA.playlists.map { it.id }.toSet())
    }

    // ---- 4. the LK web sign-in page's own session key --------------------------------------

    @Test
    fun theWebLoginHarvestReadsTheLemonCloudSessionKey() {
        val web = source("ui/LkWebLogin.kt")
        assertTrue("the key the live sign-in page writes", web.contains("lemon_cloud_session"))
        assertTrue("the supabase-js key stays as a fallback", web.contains("sb-\${LkAuth.PROJECT_URL.substringAfter(\"https://\").substringBefore('.')}-auth-token"))
        assertTrue("LemonCloud stores expires_at in ms", web.contains("expiresAt > 10_000_000_000L"))
        // The harness that read only the supabase-js key is gone.
        assertFalse(web.contains("val key = \"sb-\${LkAuth.PROJECT_URL"))
    }
}
