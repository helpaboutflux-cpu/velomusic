package com.velomusic.app

import com.velomusic.app.ui.MochySheet
import com.velomusic.app.ui.WfRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import kotlin.math.abs

/**
 * v2.15.34 — the listener's reports on v2.15.33:
 *
 *  - "더 이상해졌어 접힌 플레이어 배경이 없어지고 ... 접힐때도 여전히 이상해"
 *    - the sheet drew `collapsedContent` FIRST and `background` (opaque from 0.18) on top of
 *      it, so between 0.18 and 0.25 the screen was one solid album rectangle with no bar row
 *      and no page; and the folded bar's frosted glass was gated on `alive || value > 0`, so
 *      at p = 0 (the resting bar) it did not exist at all.
 *  - "한 95프로 가다가 툭 끊긴다니까"
 *    - `springSpec` had no `visibilityThreshold`, so Compose's 0.01f default ended the close
 *      spring 8..40px (0.01..0.05 progress) above the bar and `snapTo(0f)` cut the tail off.
 *  - "접힐때 애니메이션이 끝까지 가고도 접힌 플레이어의 배경 블러와 제목, 아티스트, 재생, 다음
 *     버튼이 나타날때 페이드를 넣어줘"
 *    - the glass mounted/unmounted by a hard `if`; it now fades on a smoothstep curve with
 *      zero slope at the bar (pillGlassAlpha), ending in the full frost at p = 0.
 *  - "아티스트도 여전히 느리게 열려" / "사진을 끝까지 불러와서 그런건지는 모르겠어"
 *    - `openArtist` -> `loadArtist` walked the whole library synchronously on the main
 *      thread before the route changed, and ArtistScreen derived its lists inside the first
 *      composition; both now run on Dispatchers.Default. The photo the user praised
 *      ("열자마자 뜬 사진이 다른 사진으로 안 바뀌고 고정된다") stays pinned to the known face.
 */
@RunWith(RobolectricTestRunner::class)
class V21534Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private val d = 2.75f
    private val widthPx = 393f * d
    private val heightPx = 851f * d
    private val screen = WfRect(0f, 0f, widthPx, heightPx)
    /** The resting mini bar: 14dp margins, 64dp tall (10dp padding + 44dp row + 10dp padding). */
    private val pill = WfRect.of(14f * d, (744f - 64f) * d, 365f * d, 64f * d)

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21534() {
        assertEquals("2.15.37", BuildConfig.VERSION_NAME)
        assertEquals(92, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 92"))
        assertTrue(gradle.contains("versionName = \"2.15.37\""))
        assertTrue(
            File(app, "release-notes-2.15.34.md").isFile ||
                File("release-notes-2.15.34.md").isFile ||
                File("../release-notes-2.15.34.md").isFile ||
                File("../../release-notes-2.15.34.md").isFile
        )
    }

    // ---- 1. the z-order: glass -> backdrop -> bar -> page -> cover ----------------------

    @Test
    fun theSheetDrawsTheBarAboveTheBackdropAndTheGlassBelowEverything() {
        val sheet = source("ui/MochySheet.kt")
        val body = sheet.substringAfter("fun MochyBottomSheet(")
            .substringAfter("    Box(modifier.fillMaxSize()) {")
        val iShared = body.indexOf("{ sharedContent() }")
        val iBackground = body.indexOf("{ background() }")
        val iCollapsed = body.indexOf("collapsedContent()")
        val iContent = body.indexOf("{ content() }")
        val iOverlay = body.indexOf("{ overlayContent() }")
        assertTrue("each slot is drawn in the sheet body", iShared >= 0 && iBackground >= 0 && iCollapsed >= 0 && iContent >= 0 && iOverlay >= 0)
        assertTrue("sharedContent (pill glass) first, below the backdrop", iShared < iBackground)
        assertTrue("the bar row is drawn ABOVE the opaque backdrop (never buried at 0.18..0.25)", iBackground < iCollapsed)
        assertTrue("the page is above the bar row", iCollapsed < iContent)
        assertTrue("the cover layer is above the page", iContent < iOverlay)
        // The old broken order (collapsedContent drawn first) is gone.
        assertFalse(sheet.contains("// 1. The real mini player bar, in the pill's own rectangle"))
        // Mochy's own BottomSheet also draws its collapsed content above the sheet's layers.
        assertTrue(sheet.contains("1. Mochy's SheetPillGlass"))
        assertTrue(sheet.contains("3. The real mini player bar"))
    }

    @Test
    fun noEmptyShellAnywhereOnTheMove() {
        // v2.15.34: max(collapsedAlpha, contentAlpha) alone dips to 0.167 at p = 0.25 with
        // Mochy's own windows (bar 1 - p/0.3, page (p - 0.25)/0.60 - both pinned by
        // V21533Test). What makes the interval non-empty is the opaque album backdrop: at
        // every p where the bar and the page are both below 0.45 the backdrop is already
        // solid, and the bar row now rides ON TOP of it (see the z-order test above).
        var p = 0f
        var minShell = 1f
        while (p <= 1.0001f) {
            val bar = MochySheet.collapsedAlpha(p)
            val page = MochySheet.contentAlpha(p)
            val backdrop = MochySheet.backdropAlpha(p)
            val shell = MochySheet.shellAlpha(p)
            minShell = minOf(minShell, shell)
            if (maxOf(bar, page) < 0.45f) {
                assertTrue("p=$p: bar/page are down to ${maxOf(bar, page)} but the backdrop is $backdrop", backdrop >= 0.45f)
            }
            assertTrue("p=$p: empty shell ($shell)", shell >= 0.45f)
            p += 0.001f
        }
        assertTrue("the sheet's own surface never drops below 0.45 (min $minShell)", minShell >= 0.45f)
        // The exact valley the old order exposed: backdrop solid, page still 0, bar fading.
        assertEquals(1f, MochySheet.backdropAlpha(0.18f), 0.0001f)
        assertEquals(0f, MochySheet.contentAlpha(0.20f), 0.0001f)
        assertTrue("the bar is still on screen at 0.20", MochySheet.collapsedAlpha(0.20f) > 0.3f)
        assertEquals(1f, MochySheet.backdropAlpha(0.20f), 0.0001f)
        assertEquals(1f, MochySheet.shellAlpha(0.20f), 0.0001f)
    }

    // ---- 2. p = 0: the folded bar's own frosted glass -------------------------------

    @Test
    fun atRestTheFoldedBarHasItsFrostedGlassAndTheFullRow() {
        // p = 0: bar row whole, page gone, backdrop gone.
        assertEquals(1f, MochySheet.collapsedAlpha(0f), 0.0001f)
        assertEquals(0f, MochySheet.contentAlpha(0f), 0.0001f)
        assertEquals(0f, MochySheet.backdropAlpha(0f), 0.0001f)
        // Mochy's pill glass is mounted below 0.19 and the bar's own frost is whole at p = 0.
        assertTrue(MochySheet.pillGlassMounted(0f, false))
        assertTrue(MochySheet.pillGlassMounted(0f, true))
        assertEquals(1f, MochySheet.pillGlassAlpha(0f), 0.0001f)
        assertEquals("the glass is flat at the bar (zero slope - no pop on the last frame)", 1f, MochySheet.pillGlassAlpha(0.001f), 0.0001f)
        assertEquals(0f, MochySheet.pillGlassAlpha(0.21f), 0.0001f)
        assertEquals(0f, MochySheet.pillGlassAlpha(1f), 0.0001f)

        val ui = source("ui/PlayerScreen.kt")
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        val shared = host.substringAfter("sharedContent = {").substringBefore("background = {")
        // v2.15.34: the glass is ALWAYS composed while a song is on the bar - at p = 0 it is
        // the bar's background (the old `alive || value > 0` gate left the resting bar naked).
        assertFalse("no alive/p>0 gate around the pill glass", shared.contains("alive || animated.value > 0.0001f"))
        // v2.15.37: the same glass now covers the TV mini bar too (`showBar` = phone track or TV).
        assertTrue("the glass is composed whenever there is a bar", shared.contains("if (showBar) {"))
        assertTrue(shared.contains("MochyPillGlass(progress = animated, pill = pill, screen = screen)"))

        // The glass itself fades on the smoothstep curve (a graphicsLayer alpha on the glass
        // node), not by appearing at full opacity on a hard mount switch.
        val glass = ui.substringAfter("private fun MochyPillGlass(").substringBefore("private fun PhoneCoverLayer(")
        assertTrue(glass.contains(".graphicsLayer { alpha = MochySheet.pillGlassAlpha(progress.value) }"))
        assertTrue("the alpha layer sits before the glass draw", glass.indexOf("pillGlassAlpha") < glass.indexOf(".glass("))
        // At p = 0 the glass shape IS the pill's own rectangle and its corner (0px error).
        val atRest = MochySheet.shapeRect(0f, pill.left, screen.width - pill.right, pill.height, screen.width, screen.height)
        assertEquals(pill.left, atRest.left, 1.01f)
        assertEquals(screen.width - (screen.width - pill.right), atRest.right, 1.01f)
        assertEquals(pill.height, atRest.height, 1.01f)
        assertEquals(24f * d, MochySheet.clipCorner(0f, 24f * d), 0.0001f)

        // The bar's own row (title, artist, play, next) is the sheet's collapsedContent,
        // faded on Mochy's (1 - p / 0.3) - whole at p = 0.
        val bar = ui.substringAfter("private fun PhoneMiniBar(").substringBefore("internal class MochyCornerShape")
        assertTrue(bar.contains("Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp))"))
        assertTrue(bar.contains("MiniPlayerRow("))
        assertTrue(bar.contains("onPlayPause = onPlayPause"))
        assertTrue(bar.contains("onNext = onNext"))
        assertTrue(bar.contains("cover = { Spacer(Modifier.size(44.dp)) }"))
    }

    // ---- 3. the close spring reaches the bar before anything snaps ---------------------

    @Test
    fun theSpringArrivesWithinHalfAPixelBeforeTheFinalSnap() {
        // v2.15.34: Compose's default spring threshold (0.01f) ended the close 0.01..0.05
        // above the bar; MochySheet.springSpec now names 0.0005f.
        assertEquals(0.0005f, MochySheet.ARRIVAL_THRESHOLD, 0.000001f)
        val spec = MochySheet.springSpec(1f)
        assertEquals(0.96f, spec.dampingRatio, 0.0001f)
        assertEquals(80f, spec.stiffness, 0.0001f)
        assertTrue("visibilityThreshold is pinned on the spring itself", spec.visibilityThreshold != null)
        assertEquals(0.0005f, spec.visibilityThreshold!!, 0.000001f)
        val fast = MochySheet.springSpec(1.5f)
        assertEquals(80f * 1.5f * 1.5f, fast.stiffness, 0.001f)
        assertEquals(0.0005f, fast.visibilityThreshold!!, 0.000001f)

        // The sheet's own critically damped release spring carries the same threshold.
        val sheet = source("ui/MochySheet.kt")
        assertTrue(sheet.contains("visibilityThreshold = MochySheet.ARRIVAL_THRESHOLD"))
        assertTrue(sheet.contains("visibilityThreshold = ARRIVAL_THRESHOLD"))

        // A damped spring at Mochy's numbers (damping 0.96, stiffness 80, starting at p = 1
        // with no velocity) reaches |p| <= 0.0005 with a per-frame step far below a pixel -
        // and the final snap moves the sheet by at most 0.0005 progress (< 0.8px on 800px).
        val zeta = 0.96
        val omega = kotlin.math.sqrt(80.0)
        var x = 1.0
        var v = 0.0
        var t = 0.0
        val dt = 0.001
        var arrivedAt = -1.0
        var residualAtArrival = 0.0
        var frameX = 1.0
        var frameTime = 0.0
        var arrivalStep = 0.0
        while (t < 6.0 && arrivedAt < 0.0) {
            val a = -omega * omega * x - 2 * zeta * omega * v
            v += a * dt
            x += v * dt
            t += dt
            if (t - frameTime >= 0.016) {
                val step = abs(x - frameX)
                if (abs(x) <= MochySheet.ARRIVAL_THRESHOLD) {
                    arrivedAt = t
                    residualAtArrival = abs(x)
                    arrivalStep = step
                }
                frameX = x
                frameTime = t
            }
        }
        assertTrue("the spring reached the arrival threshold (t=$arrivedAt, x=$x)", arrivedAt > 0.0)
        assertTrue("residual at arrival <= 0.0005 ($residualAtArrival)", residualAtArrival <= 0.0005)
        assertTrue("the snap is < 0.8px on an 800px travel (${residualAtArrival * 800}f)", residualAtArrival * 800f < 0.8f)
        assertTrue("the last frame before arrival is a soft step ($arrivalStep)", arrivalStep < 0.002)
    }

    @Test
    fun theCloseEndIsContinuousFromHalfWayDownToTheBar() {
        // The close p: 1 -> 0 sampled at 0.001 over the last 5%: every layer's alpha moves by
        // no more than its own slope allows, is monotonic, and nothing switches at 0.05.
        var p = 0.05f
        val collapsed0 = MochySheet.collapsedAlpha(p)
        val glass0 = MochySheet.pillGlassAlpha(p)
        val content0 = MochySheet.contentAlpha(p)
        val backdrop0 = MochySheet.backdropAlpha(p)
        val scrim0 = com.velomusic.app.ui.WaterFlow.topScrimAlpha(p)
        while (p > 0.00001f) {
            val next = (p - 0.001f).coerceAtLeast(0f)
            val c1 = MochySheet.collapsedAlpha(next)
            val g1 = MochySheet.pillGlassAlpha(next)
            val k1 = MochySheet.contentAlpha(next)
            val b1 = MochySheet.backdropAlpha(next)
            val t1 = com.velomusic.app.ui.WaterFlow.topScrimAlpha(next)
            assertTrue("collapsed rises as p falls at $next", c1 >= MochySheet.collapsedAlpha(p) - 0.00001f)
            assertTrue("collapsed step at $next", c1 - MochySheet.collapsedAlpha(p) <= 0.0035f)
            assertTrue("pill glass rises as p falls at $next", g1 >= MochySheet.pillGlassAlpha(p) - 0.00001f)
            assertTrue("pill glass step at $next", g1 - MochySheet.pillGlassAlpha(p) <= 0.012f)
            assertTrue("page alpha never jumps up on a close at $next", k1 <= MochySheet.contentAlpha(p) + 0.00001f)
            assertTrue("backdrop never jumps up on a close at $next", b1 <= MochySheet.backdropAlpha(p) + 0.00001f)
            assertTrue("top scrim never jumps up on a close at $next", t1 <= com.velomusic.app.ui.WaterFlow.topScrimAlpha(p) + 0.00001f)
            p = next
        }
        assertTrue("collapsed ends whole", collapsed0 <= 1f && MochySheet.collapsedAlpha(0f) == 1f)
        assertEquals("glass ends whole", 1f, MochySheet.pillGlassAlpha(0f), 0.0001f)
        assertTrue("page is already gone at 0.05 ($content0)", content0 == 0f)
        assertTrue("backdrop is fading down smoothly at 0.05 ($backdrop0)", backdrop0 in 0.2f..0.35f)
        assertEquals("backdrop is solid from 0.18", 1f, MochySheet.backdropAlpha(0.18f), 0.0001f)
        assertTrue("scrim is already gone at 0.05 ($scrim0)", scrim0 < 0.001f)
        assertTrue(glass0 in 0f..1f)

        // The wiring: the close goes through the spring with the arrival threshold, the
        // snap only happens (guarded) after the spring has finished, and `alive` keeps the
        // sheet composed until then.
        val ui = source("ui/PlayerScreen.kt")
        val host = ui.substringAfter("private fun PhoneSheetHost(").substringBefore("private fun PhoneMiniBar(")
        assertTrue(host.contains("animated.animateTo(0f, MochySheet.springSpec(flowSpeed), initialVelocity = v)"))
        assertTrue(host.contains("runCatching { animated.snapTo(0f) }"))
        assertTrue(host.indexOf("animateTo(0f, MochySheet.springSpec(flowSpeed)") < host.indexOf("snapTo(0f)"))
        assertTrue(host.indexOf("snapTo(0f)") < host.indexOf("alive = false"))
        // The page's own cover only takes over at the landing; the flying cover stays until
        // then - the two rectangles are identical at p = 1.
        // v2.15.37: the resting flying cover also hides at p = 0 when the TV bar (its own
        // cover) is the one shown; from the first frame of an open it stays until the landing.
        assertTrue(ui.contains("alpha = if (raw >= WaterFlow.LANDED || (restHidden && raw <= 0.0001f)) 0f else 1f"))
        val mini = WfRect.of(pill.left + 12f * d, (pill.height - 44f * d) / 2f, 44f * d, 44f * d)
        val full = WfRect.of(0f, 0f, widthPx, heightPx * 0.58f)
        assertEquals("the flying cover lands on the page cover at p = 1", 0f, edgeDiff(MochySheet.artRect(mini, full, 1f, false), full), 0.001f)
    }

    // ---- 4. the packing of the bar: 0px landing on the measured pill -------------------

    @Test
    fun theFoldedBarAndTheCoverTileSitExactlyOnThePill() {
        // The sheet's clip and translation at p = 0 are the pill's own rectangle (0px).
        val pillEndInset = screen.width - pill.right
        val pillTopPx = pill.top
        // The sheet box is translated down by pillTop at p = 0 so its top sits on the pill.
        assertEquals(pillTopPx, MochySheet.translationY(0f, pillTopPx), 0.001f)
        assertEquals(pill.left, MochySheet.clipLeft(0f, pill.left), 0.001f)
        assertEquals(pill.right, MochySheet.clipRight(0f, pillEndInset, screen.width), 0.001f)
        assertEquals(pill.height, MochySheet.clipHeight(0f, pill.height, screen.height), 0.001f)

        // PhoneMiniBar pads 12dp horizontally and 10dp vertically; the pill is 64dp tall, so
        // the 44dp tile sits at (pill.left + 12dp, (64 - 44)/2 = 10dp) - exactly the
        // miniCoverLocal the cover flight starts from (0px error at both ends).
        val pillHeightDp = pill.height / d
        assertEquals(64f, pillHeightDp, 0.001f)
        assertEquals(10f, (pillHeightDp - 44f) / 2f, 0.0001f)
        val miniLocal = WfRect.of(pill.left + 12f * d, (pill.height - 44f * d) / 2f, 44f * d, 44f * d)
        assertEquals(pill.left + 12f * d, miniLocal.left, 0.001f)
        assertEquals(10f * d, miniLocal.top, 0.001f)
        assertEquals(44f * d, miniLocal.width, 0.001f)
        // The cover tile rests wholly inside the pill rectangle (the sheet box's own
        // coordinates: x is root-aligned, y runs from the pill's top at p = 0).
        assertTrue(miniLocal.left >= pill.left && miniLocal.right <= pill.right)
        assertTrue(miniLocal.top >= 0f && miniLocal.bottom <= pill.height)

        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("pill.left + 12f * d,"))
        assertTrue(ui.contains("(pill.height - 44f * d) / 2f,"))
        assertTrue(ui.contains("Box(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 10.dp))"))
        // App.kt's dock slot measures the 64dp pill the sheet's clip at p = 0 uses.
        val appUi = source("ui/App.kt")
        val dock = appUi.substringAfter("if (shellPlayer.present) {").substringBefore("Spacer(Modifier.height(9.dp))")
        assertTrue(dock.contains(".height(64.dp)"))
        assertTrue(dock.contains("FlowBounds.miniCard = com.velomusic.app.ui.WaterFlow.restingDockRect("))
        val p0 = MochySheet.shapeRect(0f, pill.left, pillEndInset, pill.height, screen.width, screen.height)
        assertTrue("pill glass left is floored to the pill's left", abs(p0.left - kotlin.math.floor(pill.left)) < 0.001f)
    }

    // ---- 5. the artist page opens without blocking the main thread ----------------------

    @Test
    fun openingAnArtistNeverWalksTheLibraryOnTheMainThread() {
        val appUi = source("ui/App.kt")
        val helper = appUi.substringAfter("val openArtist: (String) -> Unit = { artistName ->").substringBefore("}")
        // The tap only starts the load and changes the route - no I/O, no bitmap, no scan.
        for (banned in listOf("fromLibrary", "ArtistSeed", "toSoftware", "runBlocking", "Mutex", "bitmap", "File(", "getSharedPreferences", "readText", "execute(")) {
            assertFalse("openArtist must not do '$banned' on the tap frame", helper.contains(banned))
        }
        assertTrue(helper.indexOf("vm.loadArtist(artistName)") < helper.indexOf("detail = Route.Artist(artistName)"))

        val vm = source("MainViewModel.kt")
        val load = vm.substringAfter("fun loadArtist(name: String, force: Boolean = false)")
            .substringBefore("fun openArtist(name: String)")
        val jobAt = load.indexOf("artistJob = viewModelScope.launch {")
        val syncPart = load.substring(0, jobAt.coerceAtLeast(0))
        // The synchronous seed (before the job) publishes the cached face and cached local
        // rows only: no library scan, no disk, no bitmap, no lock.
        assertFalse("no library scan in the synchronous seed", syncPart.contains("fromLibrary("))
        for (banned in listOf("ArtistSeed", "toSoftware", "runBlocking", "Mutex", "bitmap", "SharedPreferences", "File(")) {
            assertFalse("loadArtist's sync seed must not touch '$banned'", syncPart.contains(banned))
        }
        assertTrue("the seed uses the per-artist cache filled by the background scan", syncPart.contains("val localRows = localArtistRows[key].orEmpty()"))
        assertTrue("the seed is still published synchronously", syncPart.contains("_artist.value = UiState.Ready("))
        assertTrue(load.contains("ArtistPage(name = key, avatar = knownFace, banner = knownFace, songs = localRows)"))
        // The device's own rows are scanned on Dispatchers.Default inside the job.
        val firstScan = load.indexOf("fromLibrary(")
        assertTrue("the library scan happens inside the job", firstScan > jobAt)
        val scanBlock = load.substring((jobAt).coerceAtLeast(0), (firstScan + 40).coerceAtMost(load.length))
        assertTrue("the scan runs withContext(Dispatchers.Default)", scanBlock.contains("withContext(Dispatchers.Default) {"))
        assertTrue(load.contains("localArtistRows[key] = local"))
        // Reading the stored portrait answers is on the IO lane too.
        val warm = vm.substringAfter("fun warmArtistPhotos(").substringBefore("fun loadArtistPlaylists(")
        val ioLaunch = warm.indexOf("viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) {")
        assertTrue(ioLaunch >= 0)
        assertTrue("ArtistPhotos.attach runs on IO, not on the caller's frame", warm.indexOf("ArtistPhotos.attach(context)") > ioLaunch)

        // ArtistScreen: the song list, the playlist scan and the similar-artist matcher are
        // derived on Dispatchers.Default instead of inside the first composition.
        val screen = source("ui/ArtistScreen.kt")
        val officialAt = screen.indexOf("ArtistCatalog.officialOnly(")
        val songsEffectAt = screen.lastIndexOf("LaunchedEffect(page) {", officialAt)
        assertTrue("officialOnly runs inside LaunchedEffect(page)", songsEffectAt >= 0 && songsEffectAt < officialAt)
        val similarAt = screen.indexOf("ArtistCatalog.similarArtists(")
        val similarEffectAt = screen.lastIndexOf("LaunchedEffect(page, library, artistName, subscribed, songs) {", similarAt)
        assertTrue("similarArtists runs inside its LaunchedEffect", similarEffectAt >= 0 && similarEffectAt < similarAt)
        val playlistsAt = screen.indexOf("library.playlists.filter {")
        val playlistsEffectAt = screen.lastIndexOf("LaunchedEffect(library.playlists, artistName) {", playlistsAt)
        assertTrue("the playlist scan runs inside its LaunchedEffect", playlistsEffectAt >= 0 && playlistsEffectAt < playlistsAt)
        assertTrue("at least three Default derivations", Regex("withContext\\(Dispatchers\\.Default\\) \\{").findAll(screen).count() >= 3)
        assertFalse("no synchronous onSuccess sampling", screen.contains("val direct = ArtistSeed.sampleFromDrawable(state.result.drawable)"))
        assertTrue(screen.contains("var songs by remember(name) { mutableStateOf(emptyList<Track>()) }"))

        // The behaviour the listener praised is kept: the first known face is shown at once
        // and stays pinned (never swapped for another picture a moment later).
        assertTrue(screen.contains("val knownFace = photos[ArtistPhotos.key(artistName)] ?: photos[ArtistPhotos.key(name)]"))
        assertTrue(screen.contains("val art = page?.banner ?: knownFace ?: page?.avatar"))
        assertTrue(vm.contains("val knownFace = com.velomusic.app.data.ArtistPhotos.get(key)"))
        assertTrue(vm.contains("com.velomusic.app.data.ArtistPhotos.put(key, channelHit?.thumbnail)"))
    }

    private fun edgeDiff(a: WfRect, b: WfRect): Float = maxOf(
        abs(a.left - b.left), abs(a.top - b.top), abs(a.right - b.right), abs(a.bottom - b.bottom)
    )
}
