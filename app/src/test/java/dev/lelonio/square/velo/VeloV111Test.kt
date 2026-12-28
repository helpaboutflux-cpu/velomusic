package dev.lelonio.square.velo

import dev.lelonio.square.BuildConfig
import dev.lelonio.square.velo.data.LibraryState
import dev.lelonio.square.velo.data.Playlist
import dev.lelonio.square.velo.data.Profile
import dev.lelonio.square.velo.data.Profiles
import dev.lelonio.square.velo.data.SyncMerge
import dev.lelonio.square.velo.data.SyncProfiles
import dev.lelonio.square.velo.data.Track
import dev.lelonio.square.velo.data.TrackKind
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Haze v1.1.1: the LK account sync fix (the same code VeloMusic v2.15.15 carries) and
 * the library page that now follows what the sync pulled.
 *
 * 1. A failed read from `user_sync_data` is reported, not swallowed into "no document";
 *    the sync stops instead of writing this phone's library over the cloud copy, and a
 *    failed write is shown on the account card instead of "동기화됐습니다".
 * 2. A 401 renews the access token once and retries.
 * 3. The flat top-level fields of the account document are the first profile's share,
 *    so VeloMusic Web never folds the writing profile into `default`.
 * 4. The library page reloads its playlists when the sync (or the library's own first
 *    read) changes the VeloMusic library, and `playlists()` waits for that first read.
 */
class VeloV111Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(path: String): String =
        File(app, "src/main/java/dev/lelonio/square/$path").readText()

    private fun track(id: String, title: String) =
        Track(id = id, title = title, artist = "가수", kind = TrackKind.MUSIC)

    // ---- 0. version ---------------------------------------------------------------

    @Test
    fun versionIs111() {
        assertEquals("1.1.1", BuildConfig.VERSION_NAME)
        assertEquals(5, BuildConfig.VERSION_CODE)
        assertEquals("com.velomusic.glass", BuildConfig.APPLICATION_ID)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 5"))
        assertTrue(gradle.contains("versionName = \"1.1.1\""))
    }

    // ---- 1. the same sync fix as VeloMusic v2.15.15 ---------------------------------

    @Test
    fun aFailedReadIsReportedNotSwallowedIntoAnEmptyList() {
        val auth = source("velo/data/LkAuth.kt")
        assertTrue(auth.contains("sealed class RowResult"))
        assertTrue(auth.contains("data class Ok(val rows: List<JSONObject>) : RowResult()"))
        assertTrue(auth.contains("data class Failed(val status: Int, val message: String) : RowResult()"))
        assertTrue(auth.contains("suspend fun fetchStateResult(): RowResult = queryRowsResult(\"eq\", STATE_KEY)"))
        assertTrue(auth.contains("suspend fun putStateResult(payload: JSONObject): RowResult"))
        assertTrue(auth.contains("suspend fun putRowResult(key: String, payload: JSONObject): RowResult"))
        val read = auth.substringAfter("private fun getRows(")
            .substringBefore("suspend fun putRow(")
        assertTrue(read.contains("return RowResult.Failed(resp.code, messageOf(text, resp.code))"))
        assertFalse(read.contains("getOrDefault(emptyList())"))
        assertFalse(auth.contains("val token = token() ?: return emptyList()"))
        assertTrue(auth.contains("계정 정보를 확인하지 못했습니다"))
    }

    @Test
    fun a401RenewsTheTokenOnceAndRetries() {
        val auth = source("velo/data/LkAuth.kt")
        assertTrue(auth.contains("private suspend fun token(force: Boolean): String?"))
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

    @Test
    fun theSyncStopsOnAFailedReadAndReportsAFailedWrite() {
        val sync = source("velo/data/VeloSync.kt")
        val body = sync.substringAfter("private suspend fun syncOnce(lib: LibraryStore): Int")
            .substringBefore("private fun schedule()")
        assertTrue(body.contains("val fetched = LkAuth.fetchStateResult()"))
        assertTrue(body.contains("if (fetched is LkAuth.RowResult.Failed)"))
        assertTrue(body.contains("throw SyncFailed(\"계정에서 보관함을 읽지 못했습니다 \${detail(fetched)}\")"))
        assertTrue("the read is checked before anything is merged", body.indexOf("fetchStateResult()") < body.indexOf("SyncMerge.merge("))
        assertTrue(body.contains("val saved = LkAuth.putStateResult(payload)"))
        assertTrue(body.contains("if (saved is LkAuth.RowResult.Failed)"))
        assertTrue(body.contains("throw SyncFailed(\"계정에 저장하지 못했습니다 \${detail(saved)}\")"))
        assertTrue(sync.contains("class SyncFailed(message: String) : IllegalStateException(message)"))
        assertTrue(sync.contains("error = err.message ?: \"동기화하지 못했습니다\""))
        assertFalse("the cloud is never written with the old unchecked call", body.contains("\n        LkAuth.putState(payload)"))
    }

    // ---- 2. the top of the document is the first profile's share ---------------------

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

        assertEquals("x1", second.optJSONArray("favorites")!!.optJSONObject(0)!!.optString("id"))
        assertEquals("내 플리", second.optJSONArray("playlists")!!.optJSONObject(0)!!.optString("name"))
        val topSavedAt = second.optLong("savedAt")
        val defSavedAt = second.optJSONObject("profileData")!!.optJSONObject("default")!!.optLong("savedAt")
        assertFalse("the web's legacyRoot rule must see rootSavedAt <= defSavedAt", topSavedAt > defSavedAt)
        assertEquals(defSavedAt, topSavedAt)
        assertEquals(listOf("x1"), SyncMerge.merge(mine, SyncProfiles.dataFor(second, "default")).favorites.map { it.id })
        assertEquals(listOf("y1"), SyncMerge.merge(LibraryState(), SyncProfiles.dataFor(second, "p_x")).favorites.map { it.id })
    }

    @Test
    fun playlistsTravelThroughTheAccountDocument() {
        val roster = listOf(Profile("default", "나", Profiles.PALETTE.first()))
        val a = LibraryState(
            playlists = listOf(
                Playlist("pl1", "운동", listOf(track("t1", "곡1"), track("t2", "곡2")), createdAt = 100, updatedAt = 100),
                Playlist("pl2", "공부", listOf(track("t3", "곡3")), createdAt = 200, updatedAt = 200)
            )
        )
        val docA = SyncProfiles.toPayload(roster, "default", a, null, "phoneA", now = 1000L)
        val wireA = JSONObject(docA.toString())
        val shareB = SyncProfiles.dataFor(wireA, "default")
        assertNotNull(shareB)
        val mergedB = SyncMerge.merge(LibraryState(), shareB)
        assertEquals(2, mergedB.playlists.size)
        assertEquals(2, mergedB.playlists.first { it.id == "pl1" }.tracks.size)
        val docB = SyncProfiles.toPayload(roster, "default", mergedB, null, "phoneB", previous = wireA, now = 2000L)
        val mergedA = SyncMerge.merge(a, SyncProfiles.dataFor(JSONObject(docB.toString()), "default"))
        assertEquals(setOf("pl1", "pl2"), mergedA.playlists.map { it.id }.toSet())
    }

    // ---- 3. the library page follows the sync ----------------------------------------

    @Test
    fun theLibraryPageReloadsWhenTheSyncChangesTheLibrary() {
        val vm = source("ui/MainViewModel.kt")
        assertTrue(vm.contains("dev.lelonio.square.velo.data.LibraryStore.get(getApplication())"))
        assertTrue(vm.contains(".drop(1)"))
        assertTrue(vm.contains(".collectLatest { reloadVeloLibrary() }"))
        assertTrue(vm.contains("private suspend fun reloadVeloLibrary()"))
        assertTrue(vm.contains("_state.value = ready.copy(playlists = withLocalFiles(playlists))"))
        val backend = source("backend/velo/VeloBackend.kt")
        val playlists = backend.substringAfter("override suspend fun playlists(): List<CatalogPlaylist>")
            .substringBefore("private fun toCatalogPlaylist(")
        assertTrue("playlists() waits for the library's own first read", playlists.contains("library.awaitLoaded(2_000)"))
    }
}
