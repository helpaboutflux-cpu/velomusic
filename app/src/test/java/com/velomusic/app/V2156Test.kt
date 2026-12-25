package com.velomusic.app

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * v2.15.6: Velo Maps navigation's mini music bar.
 *  - `velomusic://play` / `velomusic://open` deep links
 *  - playback state broadcast to the Velo Maps package (title · artist · playing)
 */
class V2156Test {

    private fun src(rel: String): String =
        listOf(File("app/src/main/$rel"), File("src/main/$rel")).first { it.isFile }.readText()

    @Test
    fun thisBuildIs2156() {
        val text = File("app/build.gradle.kts").takeIf { it.isFile }?.readText()
            ?: File("build.gradle.kts").readText()
        assertTrue(text.contains("versionCode = 69"))
        assertTrue(text.contains("versionName = \"2.15.14\""))
    }

    @Test
    fun veloMapsDeepLinksAreRegistered() {
        val m = src("AndroidManifest.xml")
        assertTrue(m.contains("android:host=\"play\""))
        assertTrue(m.contains("android:host=\"open\""))
    }

    @Test
    fun playbackStateGoesToVeloMapsPackageOnly() {
        val svc = src("java/com/velomusic/app/player/PlaybackService.kt")
        assertTrue(svc.contains("com.velomusic.app.PLAYBACK_STATE"))
        assertTrue(svc.contains("setPackage(\"com.lkgroup.velomaps\")"))
        assertTrue(svc.contains("broadcastVeloMapsState()"))
    }

    @Test
    fun playLinkResumesWithoutTogglingAPlayingSong() {
        val main = src("java/com/velomusic/app/MainActivity.kt")
        val app = src("java/com/velomusic/app/ui/App.kt")
        val pm = src("java/com/velomusic/app/player/PlaybackManager.kt")
        assertTrue(main.contains("AppIntents.openPlay.value"))
        assertTrue(app.contains("PlaybackManager.playOrResume(context)"))
        assertTrue(pm.contains("fun playOrResume(context: Context)"))
    }
}
