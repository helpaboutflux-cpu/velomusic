package com.velomusic.app

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.OfficialSources
import com.velomusic.app.data.SongIdentity
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.ITunes
import com.velomusic.app.net.OfficialAudio
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/**
 * v2.14.7: the other language's recording of a Korean song, again.
 *
 *  - "빅뱅의 하루하루 노래가 일본어로 나와 앨범 커버부터가 일본앨범이야" (2026-12-13, with the
 *    player's screen: title 하루하루, the Stand Up cover, Korean lyrics 이젠 소용없잖아)
 *
 * The store names the Korean recording "Haru Haru" and the catalogue names it "하루하루". Those
 * were two different names to every comparison in the app, so the store's own spelling found no
 * Korean answer - while the Japanese rendition, which YouTube Music lists as "하루하루 Haru Haru"
 * on the Korean album ALIVE, matched it. The answers below are the real rows of both searches
 * (2026-12-13), so the case stays testable without the network.
 *
 * The other half of the fix is that a remembered upload can no longer be handed to a row it
 * cannot be the recording of: the map is keyed by the song, and a name learned from the two
 * catalogues makes the English and Korean spellings one key.
 */
@RunWith(RobolectricTestRunner::class)
class V2147Test {

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @After
    fun cleanUp() {
        OfficialSources.clearForTest()
        SongIdentity.clearLearnedForTest()
        LaunchTrace.resetForTest()
        runCatching { File(context.filesDir, LaunchTrace.CRASH_FILE).delete() }
        runCatching { File(context.filesDir, LaunchTrace.FILE).delete() }
    }

    private fun row(
        id: String,
        title: String,
        artist: String = "BIGBANG",
        album: String? = null,
        durationSec: Long = 0L
    ) = Track(
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = durationSec,
        kind = TrackKind.MUSIC
    )

    // YouTube Music's answer for "하루하루 BIGBANG official audio" / "Haru Haru BIGBANG
    // official audio", 2026-12-13: the Korean recording first name by the Korean spelling,
    // the Japanese rendition first by the store's, and an acoustic re-recording trailing.
    private val korean = row("c84VnpGFbrw", "하루하루", album = "Stand Up", durationSec = 257)
    private val japanese =
        row("6I4Ygo0dwRs", "하루하루 Haru Haru", album = "ALIVE", durationSec = 260)
    private val acoustic =
        row("b9tgDfuOnd0", "하루하루 (Acoustic Ver.)", album = "Remember", durationSec = 266)

    // The row the listener has: iTunes' Stand Up track, whose Korean name the store's lookup
    // answers with (하루하루), and whose English name was the one the store first gave it.
    private fun englishRow() = row(
        "itunes:1346470976", "Haru Haru", album = "Stand Up - EP", durationSec = 256
    )

    private fun koreanRow() = row(
        "itunes:1346470976", "하루하루", album = "Stand Up - EP", durationSec = 256
    )

    // ------------------------------------------------------------------
    // The original, whatever script the row's name is in
    // ------------------------------------------------------------------

    @Test
    fun `the Korean recording is found under the store's romanised name`() {
        val song = englishRow()
        val picked = ITunes.pick(song, listOf(japanese, korean, acoustic))
        assertEquals("c84VnpGFbrw", picked!!.id)
        // The whole reason: the Korean title is the same name in Latin letters.
        assertEquals(OfficialAudio.titleShape("haru haru"), OfficialAudio.titleShape("하루하루"))
        assertTrue(
            "the Japanese row outscored the Korean one",
            ITunes.matchScore(song, korean) > ITunes.matchScore(song, japanese)
        )
    }

    @Test
    fun `the Korean recording is found under its Korean name too`() {
        val song = koreanRow()
        val picked = ITunes.pick(song, listOf(japanese, korean, acoustic))
        assertEquals("c84VnpGFbrw", picked!!.id)
    }

    @Test
    fun `the official lookup prefers the Korean recording as well`() {
        // The second path to the same answer: this is the one that asks YouTube Music
        // directly, and it used to have no foreign-version gate at all.
        assertEquals("c84VnpGFbrw", OfficialSources.pick(englishRow(), listOf(japanese, korean))!!.id)
        assertEquals("c84VnpGFbrw", OfficialSources.pick(koreanRow(), listOf(japanese, korean))!!.id)
    }

    @Test
    fun `a title in kana is still a title`() {
        // The comparison must not turn a Japanese title into nothing: the letters of every
        // script stay in the shape, only the Hangul is read as Latin.
        assertEquals(
            OfficialAudio.titleShape("夜に駆ける"),
            OfficialAudio.titleShape("夜に駆ける")
        )
        assertTrue(OfficialAudio.titleShape("夜に駆ける").isNotEmpty())
        val song = row("itunes:8", "夜に駆ける", artist = "YOASOBI", durationSec = 261)
        val upload = row("kanaSONG001", "夜に駆ける", artist = "YOASOBI - Topic", durationSec = 261)
        assertEquals("kanaSONG001", ITunes.pick(song, listOf(upload))!!.id)
        assertTrue(ITunes.matchScore(song, upload) >= 26)
    }

    @Test
    fun `the row's album decides between two releases of one song`() {
        // Same name, same artist, nothing in either title to tell them apart. The album is
        // what the catalogue says they are: Stand Up is the Korean release.
        val twin = row("jpTWIN00001", "하루하루 Haru Haru", album = "ALIVE", durationSec = 260)
        val own = row("krOWN000001", "하루하루 Haru Haru", album = "Stand Up", durationSec = 257)
        assertEquals("krOWN000001", ITunes.pick(englishRow(), listOf(twin, own))!!.id)
        assertTrue(ITunes.matchScore(englishRow(), own) > ITunes.matchScore(englishRow(), twin))
    }

    @Test
    fun `a name that is already in one script keeps its own recording`() {
        // The check must not fire on songs whose own name is bilingual, nor invent a foreign
        // version where there is only one name.
        assertFalse(OfficialAudio.isBilingualTitle("하루하루", "하루하루"))
        assertFalse(OfficialAudio.isBilingualTitle("Haru Haru", "하루하루"))
        assertFalse(OfficialAudio.isBilingualTitle("하루하루 Haru Haru", "하루하루 Haru Haru"))
        assertFalse(OfficialAudio.isBilingualTitle("Nightmare", "Nightmare"))
        assertTrue(OfficialAudio.isBilingualTitle("하루하루 Haru Haru", "하루하루"))
        assertTrue(OfficialAudio.isBilingualTitle("하루하루 Haru Haru", "Haru Haru"))
    }

    @Test
    fun `the tagged and kana versions are still refused`() {
        // What v2.14.4 established stays: the tag, the album's own name and kana.
        assertTrue(OfficialAudio.isForeignVersion("하루하루 (Japanese Ver.)", "", "하루하루"))
        assertTrue(OfficialAudio.isForeignVersion("Haru Haru", "Haru Haru - Japanese Version", "하루하루"))
        assertTrue(OfficialAudio.isForeignVersion("ハルハル", "", "하루하루"))
        assertFalse(OfficialAudio.isForeignVersion("하루하루", "Stand Up", "하루하루"))
        assertEquals(
            "krHARUHARU1",
            ITunes.pick(
                koreanRow(),
                listOf(
                    row("jpHARUHARU1", "하루하루 (Japanese Ver.)", album = "Stand Up"),
                    row("kanaHARU011", "ハルハル", album = ""),
                    row("krHARUHARU1", "하루하루", artist = "BIGBANG - Topic", album = "Stand Up")
                )
            )!!.id
        )
    }

    // ------------------------------------------------------------------
    // A remembered upload that cannot be this row's recording
    // ------------------------------------------------------------------

    @Test
    fun `a remembered Japanese recording is not handed to the Korean row`() {
        OfficialSources.attach(context)
        OfficialSources.clearForTest()
        OfficialSources.attach(context)
        // A row the map can hold: it is 11 letters of a video id, as a YouTube row is.
        val song = row("krROW000001", "하루하루", album = "Stand Up - EP", durationSec = 256)
        // The shape the bug left behind: the Japanese video remembered under the Korean
        // song's key, its own title spelling the name twice.
        OfficialSources.remember(
            song,
            OfficialSources.Entry(
                videoId = "6I4Ygo0dwRs",
                title = "하루하루 Haru Haru",
                artist = "BIGBANG",
                album = "ALIVE",
                thumbnail = null,
                durationSec = 260
            )
        )
        assertNull("a Japanese rendition was served as the Korean recording", OfficialSources.entryFor(song))
        // The Korean one is served, and is the row's own length and cover.
        OfficialSources.remember(
            song,
            OfficialSources.Entry(
                videoId = "c84VnpGFbrw",
                title = "하루하루",
                artist = "BIGBANG",
                album = "Stand Up",
                thumbnail = null,
                durationSec = 257
            )
        )
        val hit = OfficialSources.entryFor(song)
        assertEquals("c84VnpGFbrw", hit?.videoId)
        assertEquals("c84VnpGFbrw", OfficialSources.canonical(song).id)
        assertEquals("하루하루", OfficialSources.canonical(song).title)
    }

    @Test
    fun `the two spellings are one song once the store taught them`() {
        // What lets one wrong answer reach every row of the song: the store's lookup answers
        // both names for one track id, and they become one key.
        OfficialSources.attach(context)
        OfficialSources.clearForTest()
        OfficialSources.attach(context)
        SongIdentity.learnTitles("Haru Haru", "하루하루", "BIGBANG", "BIGBANG")
        assertEquals(SongIdentity.key("하루하루", "BIGBANG"), SongIdentity.key("Haru Haru", "BIGBANG"))
    }

    // ------------------------------------------------------------------
    // The start-up safety net
    // ------------------------------------------------------------------

    @Test
    fun `a launch that stopped before its first screen is recognised next time`() {
        LaunchTrace.resetForTest()
        val now = System.currentTimeMillis()
        val crash = File(context.filesDir, LaunchTrace.CRASH_FILE)
        crash.delete()
        val previous = "단계: 홈 발행\n시작: " + now + "\n시각: " + now
        // No crash was recorded: nothing to recover from.
        assertFalse(LaunchTrace.stoppedBeforeFirstFrame(context, previous, now))
        crash.writeText("오류:\n")
        crash.setLastModified(now)
        assertTrue(LaunchTrace.stoppedBeforeFirstFrame(context, previous, now))
        // A launch that reached its first screen is not a start-up failure.
        assertFalse(
            LaunchTrace.stoppedBeforeFirstFrame(context, previous + "\n단계: 첫 화면", now)
        )
        // And a trace from an hour ago is not this launch's.
        assertFalse(
            LaunchTrace.stoppedBeforeFirstFrame(
                context,
                "단계: 앱 생성\n시작: " + (now - 60 * 60 * 1000),
                now
            )
        )
        crash.delete()
    }

    @Test
    fun `the trace file records a step and a start`() {
        LaunchTrace.resetForTest()
        LaunchTrace.begin(context)
        LaunchTrace.mark("홈 로드")
        val traced = File(context.filesDir, LaunchTrace.FILE)
        val text = if (traced.exists()) traced.readText() else ""
        // The app's own start-up thread writes this same file beside the test (Robolectric
        // starts the application), so the shape of the record is what is checked here, not
        // one particular line of it.
        assertTrue(
            "내용=[" + text + "]",
            text.contains("단계: ") && text.contains("시작: ")
        )
        LaunchTrace.firstFrameReached()
        assertTrue(LaunchTrace.firstFrame)
        LaunchTrace.resetForTest()
    }

    // ------------------------------------------------------------------
    // The release
    // ------------------------------------------------------------------

    @Test
    fun `the release is still shrunk and resource shrunk`() {
        val gradle = sequenceOf(File("build.gradle.kts"), File("app/build.gradle.kts"))
            .firstOrNull { it.isFile }?.readText() ?: error("build.gradle.kts not found")
        assertTrue(gradle.contains("versionCode = 68"))
        assertTrue(gradle.contains("versionName = \"2.15.13\""))
        assertTrue(gradle.contains("isMinifyEnabled = true"))
        assertTrue(gradle.contains("isShrinkResources = true"))
        assertTrue(gradle.contains("proguard-rules.pro"))
        assertTrue(gradle.contains("proguardFiles("))
    }

    @Test
    fun `the answers of the old rule are forgotten once, not on every launch`() {
        // The emptying has its own flag, so a library larger than one pass keeps the work the
        // previous launch did instead of throwing it away each time.
        val source = sequenceOf(
            File("src/main/java/com/velomusic/app/data/OfficialSources.kt"),
            File("app/src/main/java/com/velomusic/app/data/OfficialSources.kt")
        ).firstOrNull { it.isFile }?.readText() ?: error("source not found")
        assertTrue(source.contains("migrated_v9"))
        assertTrue(source.contains("forgotten_v9"))
        assertTrue(source.contains("fun isForgotten()"))
        val viewModel = sequenceOf(
            File("src/main/java/com/velomusic/app/MainViewModel.kt"),
            File("app/src/main/java/com/velomusic/app/MainViewModel.kt")
        ).firstOrNull { it.isFile }?.readText() ?: error("source not found")
        assertTrue(viewModel.contains("if (!OfficialSources.isForgotten()) {"))
        assertTrue(viewModel.contains("if (unanswered == 0) OfficialSources.markMigrated()"))
    }
}
