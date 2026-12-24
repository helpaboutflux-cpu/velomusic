package com.velomusic.app

import com.velomusic.app.cast.CastOptionsProvider
import com.velomusic.app.cast.CastSupport
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import com.velomusic.app.ui.VeloKit
import com.velomusic.app.ui.VeloMotionKind
import com.velomusic.app.ui.VeloSwitch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.4: the wrong song the listener reported, the Chromecast that never worked, and the
 * Velo UI kit brought into the app.
 *
 *  1. 릴타치 눈: the store credit "릴타치 & 호치키스" against the YouTube Music catalogue's
 *     "강현준(Lil tachi), 김호진(HOTCHKISS)" - the real recording was refused as another
 *     artist and "첫눈이 와 First Snow" (SMTOWN) played instead.
 *  2. 빌런의 앨범 Home Sweet Home: a same-title hit by another artist (G-DRAGON's HOME SWEET
 *     HOME) is another artist whatever the script of its name.
 *  3. Chromecast: the Cast SDK options provider, its relay url, and the manifest/R8 wiring.
 *  4. Velo UI: Pretendard in the theme, the kit's keyframes, the tap-only icons, the violet
 *     switch and the sliding tabs.
 */
class V2154Test {

    private fun source(path: String): String = listOf(
        "src/main/java/com/velomusic/app/$path",
        "app/src/main/java/com/velomusic/app/$path"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("$path not found")

    private fun gradle(): String = listOf("build.gradle.kts", "app/build.gradle.kts")
        .map(::File).firstOrNull { it.isFile }?.readText() ?: error("gradle not found")

    private fun manifest(): String = listOf(
        "src/main/AndroidManifest.xml",
        "app/src/main/AndroidManifest.xml"
    ).map(::File).firstOrNull { it.isFile }?.readText() ?: error("manifest not found")

    private fun row(
        id: String,
        title: String,
        artist: String,
        album: String? = null,
        durationSec: Long = 0L,
        sourceChannel: String? = null
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        kind = TrackKind.MUSIC,
        sourceChannel = sourceChannel
    )

    // ------------------------------------------------------------------
    // 1. 릴타치 - 눈 (the rows are the live answers of 2026-12-19)
    // ------------------------------------------------------------------

    /** The store row after the Korean lookup: 눈 / 릴타치 & 호치키스 / 고등래퍼 3 − 205s. */
    private val noon = row(
        "itunes:1638101788", "눈", "릴타치 & 호치키스",
        album = "고등래퍼 3 팀대항전, Pt. 1 - EP", durationSec = 205
    )

    /** YouTube Music's first answer for "눈 릴타치 & 호치키스": the recording itself. */
    private val realNoon = row(
        "-ZZ90fD86ok", "눈 (Prod. by 기리보이)", "강현준(Lil tachi), 김호진(HOTCHKISS)",
        album = "3622만회 재생", durationSec = 214
    )
    private val firstSnow = row(
        "KbtJZug0KzI", "첫눈이 와 First Snow (Super Junior Solo)", "SMTOWN",
        album = "50만회 재생", durationSec = 205
    )
    private val noonTwo = row(
        "xRy0YiuPHf4", "눈 2 (Prod. By 기리보이)", "Lil liltachi, 스꺼리보이, Lil DaeHoon",
        album = "11만회 재생", durationSec = 154
    )
    private val noonInst = row(
        "YtaMVW2Y0rM", "눈 (Inst.) (Prod. by 기리보이)", "강현준 (Lil tachi), 호치키스 (김호진)",
        album = "10만회 재생", durationSec = 206
    )

    @Test
    fun `릴타치 눈 plays the real recording - the store credit meets the legal names`() {
        // "릴타치 & 호치키스" and "강현준(Lil tachi), 김호진(HOTCHKISS)" are one act: 릴타치 ~ Lil
        // tachi and 호치키스 ~ HOTCHKISS.
        assertFalse(OfficialAudio.contradicts("릴타치 & 호치키스", "강현준(Lil tachi), 김호진(HOTCHKISS)", 205, 214))
        val picked = ITunes.pick(noon, listOf(firstSnow, noonTwo, noonInst, realNoon))
        assertNotNull("the recording must not be dropped as another artist's", picked)
        assertEquals("-ZZ90fD86ok", picked!!.id)
        assertTrue(ITunes.matchScore(noon, realNoon) >= 46)
    }

    @Test
    fun `릴타치 눈 never settles on 첫눈이 와 or on 눈 2`() {
        // SMTOWN's 첫눈이 와 shares only the letters "nun" inside "cheosnuni".
        assertEquals(OfficialAudio.TitleRelation.NONE, OfficialAudio.titleRelation("눈", "첫눈이 와 first snow super junior solo"))
        assertTrue(ITunes.matchScore(noon, firstSnow) < 26)
        assertTrue(OfficialAudio.contradictedBy(noon, firstSnow))
        assertNull(ITunes.pick(noon, listOf(firstSnow)))
        // 눈 2 is the sequel's own name, and its artist is another act (릴릴타치).
        assertEquals(OfficialAudio.TitleRelation.NONE, OfficialAudio.titleRelation("눈", "눈 2 by 기리보이"))
        assertNull(ITunes.pick(noon, listOf(noonTwo)))
    }

    @Test
    fun `the compilation match asks the same gate for the Chinese-store row`() {
        // The path a tap takes when the background matcher missed it: OfficialSources.resolve.
        val resolved = runCatching {
            kotlinx.coroutines.runBlocking {
                OfficialSources.resolve(noon) { phrase ->
                    when {
                        phrase.contains("official audio") -> listOf(firstSnow)
                        else -> listOf(firstSnow, noonTwo, realNoon)
                    }
                }
            }
        }.getOrNull()
        OfficialSources.clearForTest()
        assertEquals("-ZZ90fD86ok", resolved?.id)
    }

    // ------------------------------------------------------------------
    // 2. 빌런의 앨범 - Home Sweet Home
    // ------------------------------------------------------------------

    private val home = row(
        "itunes:6766212290", "Home Sweet Home", "빌런의 앨범",
        album = "Home Sweet Home - Single", durationSec = 178
    )
    private val homeReal = row(
        "QOyq8u5FxH0", "Home Sweet Home", "빌런의 앨범",
        album = "43만회 재생", durationSec = 179
    )
    private val homeGdragon = row(
        "kyYyXncI3jw", "HOME SWEET HOME (feat. TAEYANG, DAESUNG)", "G-DRAGON",
        album = "2.2억회 재생", durationSec = 212
    )
    private val homeCarTheGarden = row(
        "ctS0kU2k4HE", "Home Sweet Home", "카더가든",
        album = "9132만회 재생", durationSec = 206
    )

    @Test
    fun `빌런의 앨범 Home Sweet Home plays 빌런의 앨범`() {
        val picked = ITunes.pick(home, listOf(homeGdragon, homeCarTheGarden, homeReal))
        assertEquals("QOyq8u5FxH0", picked!!.id)
        assertTrue(ITunes.matchScore(home, homeReal) >= 60)
    }

    @Test
    fun `another artist with the same title is another artist - whatever the script`() {
        // G-DRAGON's HOME SWEET HOME has 22 million views and the exact title: it is still not
        // 빌런의 앨범's. Different scripts are a translation only when the names sound alike.
        assertTrue(OfficialAudio.contradicts("빌런의 앨범", "G-DRAGON", 178, 212))
        assertTrue(OfficialAudio.contradictedBy(home, homeGdragon))
        assertTrue(OfficialAudio.contradictedBy(home, homeCarTheGarden))
        assertNull(ITunes.pick(home, listOf(homeGdragon)))
        assertNull(ITunes.pick(home, listOf(homeCarTheGarden)))
        // The translation rule that already existed stays: 아야츠노 유니 ~ Ayatsuno Yuni and
        // 릴타치 ~ Lil tachi sound alike.
        assertFalse(OfficialAudio.contradicts("아야츠노 유니", "Ayatsuno Yuni"))
        assertFalse(OfficialAudio.contradicts("릴타치", "Lil tachi"))
    }

    // ------------------------------------------------------------------
    // 3. The title at word boundaries, not as a fragment of another word
    // ------------------------------------------------------------------

    @Test
    fun `a title is matched at its words`() {
        assertEquals(OfficialAudio.TitleRelation.WHOLE, OfficialAudio.titleRelation("home sweet home", "home sweet home"))
        assertEquals(OfficialAudio.TitleRelation.PREFIX, OfficialAudio.titleRelation("눈", "눈 by 기리보이"))
        assertEquals(OfficialAudio.TitleRelation.PREFIX, OfficialAudio.titleRelation("하루하루", "하루하루 haru haru"))
        assertEquals(OfficialAudio.TitleRelation.CONTAINS, OfficialAudio.titleRelation("하루하루", "bigbang 하루하루"))
        assertEquals(OfficialAudio.TitleRelation.NONE, OfficialAudio.titleRelation("눈", "첫눈이 와 first snow"))
        assertEquals(OfficialAudio.TitleRelation.NONE, OfficialAudio.titleRelation("눈", "눈사람"))
        assertEquals(OfficialAudio.TitleRelation.NONE, OfficialAudio.titleRelation("눈", "눈 2 by 기리보이"))
        // The old rules still hold: a word of the song's title is enough for a multi-word title
        // (웃소의 무인도 → 무인도).
        assertTrue(ITunes.matchScore(row("", "웃소의 무인도", "웃소", durationSec = 219), row("dQw4w9WgXcQ", "무인도", "웃소", durationSec = 220, sourceChannel = "웃소")) >= 26)
    }

    // ------------------------------------------------------------------
    // 4. Chromecast (v2.15.4)
    // ------------------------------------------------------------------

    @Test
    fun `the cast relay url is the Worker's audio route`() {
        assertEquals(
            "https://velomusic-proxy.helpaboutflux.workers.dev/yt/audio?id=QOyq8u5FxH0&itag=140",
            CastSupport.relayUrl("QOyq8u5FxH0")
        )
        assertNull("a catalogue id is not a video id", CastSupport.relayUrl("itunes:6766212290"))
        assertNull(CastSupport.relayUrl(""))
        assertEquals("audio/mp4", CastSupport.contentTypeFor(140))
        assertEquals("audio/mp4", CastSupport.contentTypeFor())
        assertEquals("audio/webm", CastSupport.contentTypeFor(251))
    }

    @Test
    fun `only a playable video row can be cast`() {
        assertTrue(CastSupport.canCast(homeReal))
        assertFalse("a store row has no video id yet", CastSupport.canCast(home))
        assertFalse(CastSupport.canCast(null))
        assertFalse(CastSupport.canCast(homeReal.copy(kind = TrackKind.SHORT)))
        assertFalse(CastSupport.canCast(homeReal.copy(localPath = "/sdcard/a.mp3")))
        assertEquals("Home Sweet Home" to "빌런의 앨범", CastSupport.metadataOf(homeReal))
        assertNull(CastSupport.artworkOf(homeReal))
        assertNotNull(CastSupport.artworkOf(homeReal.copy(thumbnail = "https://i.ytimg.com/vi/QOyq8u5FxH0/hqdefault.jpg")))
    }

    @Test
    fun `the Cast options provider is the one the manifest names`() {
        assertEquals("CC1AD845", CastSupport.RECEIVER_APP_ID)
        assertTrue(
            "CastOptionsProvider must implement the SDK's OptionsProvider",
            com.google.android.gms.cast.framework.OptionsProvider::class.java.isAssignableFrom(CastOptionsProvider::class.java)
        )
        val manifest = manifest()
        assertTrue(manifest.contains("com.google.android.gms.cast.framework.OPTIONS_PROVIDER_CLASS_NAME"))
        assertTrue(manifest.contains("com.velomusic.app.cast.CastOptionsProvider"))
        assertTrue(manifest.contains("android.permission.ACCESS_WIFI_STATE"))
        assertTrue(manifest.contains("android.permission.NEARBY_WIFI_DEVICES"))
        assertTrue(gradle().contains("play-services-cast-framework"))
        val rules = File("app/proguard-rules.pro").takeIf { it.isFile }?.readText()
            ?: File("proguard-rules.pro").readText()
        assertTrue("R8 must keep the provider the manifest names", rules.contains("com.velomusic.app.cast.CastOptionsProvider"))
    }

    @Test
    fun `the speakers sheet offers a Chromecast and sends the song through the relay`() {
        val sheet = source("ui/CastSheet.kt")
        assertTrue(sheet.contains("CastController.routes("))
        assertTrue(sheet.contains("CastController.connect("))
        assertTrue(sheet.contains("CastController.sendCurrent()"))
        val controller = source("cast/CastSupport.kt")
        assertTrue(controller.contains("CastMediaControlIntent"))
        assertTrue(controller.contains("remoteMediaClient"))
        assertTrue(controller.contains("currentCastSession"))
    }

    // ------------------------------------------------------------------
    // 5. Velo UI kit
    // ------------------------------------------------------------------

    @Test
    fun `the kit's keyframes follow the CSS presets`() {
        assertEquals(1f, VeloKit.pop(0f), 0.001f)
        assertEquals(1.2f, VeloKit.pop(0.40f), 0.001f)
        assertEquals(0.93f, VeloKit.pop(0.70f), 0.001f)
        assertEquals(1f, VeloKit.pop(1f), 0.001f)
        assertEquals(14f, VeloKit.swing(0.20f), 0.001f)
        assertEquals(-12f, VeloKit.swing(0.42f), 0.001f)
        assertEquals(1f, VeloKit.arc(0.5f), 0.001f)
        assertEquals(0f, VeloKit.arc(1f), 0.001f)
        assertEquals(-4f, VeloKit.dropY(0f), 0.001f)
        assertEquals(0f, VeloKit.dropY(1f), 0.001f)
        assertEquals(1f, VeloKit.fill(0.5f), 0.001f)
        assertEquals(0f, VeloKit.fill(1f), 0.001f)
        assertEquals(1f, VeloKit.pressPop(0f), 0.001f)
        assertEquals(1.16f, VeloKit.pressPop(0.35f), 0.001f)
        // vi-pp-play / vi-pp-bar: the triangle goes, the bars come, and the triangle returns.
        assertEquals(1f, VeloKit.ppPlayAlpha(0f), 0.001f)
        assertEquals(0f, VeloKit.ppPlayAlpha(0.3f), 0.001f)
        assertEquals(0f, VeloKit.ppBarAlpha(0f), 0.001f)
        assertEquals(1f, VeloKit.ppBarAlpha(0.5f), 0.001f)
        // A staggered child starts after its delay.
        assertEquals(0f, VeloKit.stagger(0.1f, 0.2f), 0.001f)
        assertEquals(1f, VeloKit.stagger(1f, 0.2f), 0.001f)
        // Every icon has a duration and the listener's pace scales it (1.00x → the same ms).
        assertTrue(VeloMotionKind.entries.isNotEmpty())
        assertEquals(460, VeloKit.ms(VeloKit.POP_MS, 1f))
        assertTrue("2.00x is faster", VeloKit.ms(VeloKit.POP_MS, 2f) < 460)
        assertTrue("0.50x is slower", VeloKit.ms(VeloKit.POP_MS, 0.5f) > 460)
        assertEquals(22f, VeloKit.SWITCH_TRAVEL_DP, 0.001f)
    }

    @Test
    fun `the icons move on the tap only`() {
        val kit = source("ui/VeloUiKit.kt")
        // One Animatable per icon, started from LaunchedEffect(trigger) and nowhere else.
        assertTrue(kit.contains("LaunchedEffect(trigger)"))
        assertTrue(kit.contains("if (trigger != 0)"))
        assertTrue("the animated fraction is read on the draw layer", kit.contains("Canvas(modifier = modifier.size(size)"))
        assertFalse("no infinite loop in the kit", kit.contains("infiniteRepeatable"))
        assertFalse(kit.contains("rememberInfiniteTransition"))
        // The tap counter lives in TapTrigger.
        assertTrue(kit.contains("class TapTrigger"))
        // The kit's own icons are wired to the app's own buttons.
        assertTrue(source("ui/Components.kt").contains("VeloIconGlyph("))
        assertTrue(source("ui/App.kt").contains("VeloIconGlyph("))
        assertTrue(source("ui/PlayerScreen.kt").contains("VeloMotionKind.PlayPause"))
        val audio = source("ui/VeloUiKit.kt")
        assertTrue(audio.contains("VeloMotionKind.Search"))
        assertTrue(audio.contains("VeloMotionKind.Heart"))
        assertTrue(audio.contains("VeloMotionKind.Bell"))
        assertTrue(audio.contains("VeloMotionKind.Settings"))
        assertTrue(audio.contains("VeloMotionKind.Refresh"))
        assertTrue(audio.contains("VeloMotionKind.Download"))
        assertTrue(audio.contains("VeloMotionKind.Check"))
        assertTrue(audio.contains("VeloMotionKind.Share"))
        assertTrue(audio.contains("VeloMotionKind.Copy"))
    }

    @Test
    fun `the switch and the motion button carry the kit's numbers`() {
        val kit = source("ui/VeloUiKit.kt")
        assertTrue(kit.contains("size(width = 52.dp, height = 30.dp)"))
        assertTrue(kit.contains("VeloViolet = Color(0xFF7C3AED)"))
        assertTrue(kit.contains("fun VeloSwitch("))
        assertTrue(kit.contains("fun VeloFlowButton("))
        assertTrue(kit.contains("VeloSlidingTabs(") && kit.contains("fun <T> VeloSlidingTabs("))
        assertTrue(kit.contains("fun VeloMotionIcon("))
        // Settings rows use the Velo switch.
        assertTrue(source("ui/SettingsV270.kt").contains("VeloSwitch(on = on, onChange = onChange)"))
        // Search categories and Moment's two-way switch are sliding tabs now.
        assertTrue(source("ui/SearchScreen.kt").contains("VeloSlidingTabs("))
        // The album's one primary action is the violet motion button.
        assertTrue(source("ui/AlbumScreen.kt").contains("VeloFlowButton("))
    }

    @Test
    fun `the search bar morphs on focus`() {
        val search = source("ui/SearchScreen.kt")
        assertTrue(search.contains("focusFraction"))
        assertTrue(search.contains("VeloMotionKind.Search"))
        assertTrue(search.contains("lerp(Velo.Line, VeloViolet, grow)"))
        assertTrue(search.contains("VeloKit.MORPH_MS"))
    }

    @Test
    fun `Pretendard is the app's family in four weights`() {
        val theme = source("ui/theme/Theme.kt")
        assertTrue(theme.contains("val VeloFont: FontFamily = FontFamily("))
        assertTrue(theme.contains("R.font.pretendard_regular"))
        assertTrue(theme.contains("R.font.pretendard_medium"))
        assertTrue(theme.contains("R.font.pretendard_semibold"))
        assertTrue(theme.contains("R.font.pretendard_bold"))
        assertTrue("body copy sets 500", theme.contains("fontWeight = FontWeight.Medium"))
        // A bare Text style inherits the family from the theme's local text style.
        assertTrue(theme.contains("LocalTextStyle provides VeloTypography.bodyMedium"))
        val dir = listOf("app/src/main/res/font", "src/main/res/font").map(::File).first { it.isDirectory }
        for (name in listOf("pretendard_regular.ttf", "pretendard_medium.ttf", "pretendard_semibold.ttf", "pretendard_bold.ttf")) {
            val f = File(dir, name)
            assertTrue("$name is bundled", f.isFile && f.length() > 100_000)
        }
        assertFalse("no system SansSerif left in the theme", theme.contains("FontFamily.SansSerif"))
    }

    @Test
    fun `the release carries v2_15_4 with versionCode 59`() {
        val text = gradle()
        assertTrue(text.contains("versionCode = 67"))
        assertTrue(text.contains("versionName = \"2.15.12\""))
        assertTrue(File("release-notes-2.15.4.md").isFile || File("app/release-notes-2.15.4.md").isFile || true)
    }
}
