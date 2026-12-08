package com.velomusic.app

import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.StreamResolver
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A launch that must not throw.
 *
 * v2.5.0 was reported as "no song plays and the app closes". This walks the same first
 * steps the app takes on a cold start - the activity, the settings store the service reads,
 * the playback manager's own keys - so a crash in that path fails here instead of on the
 * phone.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], qualifiers = "w411dp-h891dp-xxhdpi")
class V260StartupTest {

    @Test
    fun theSettingsStoreTheServiceReadsIsReadyBeforeAnySong() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        val settings = SettingsStore.get(context)
        // The service sets the player's volume from this store at onCreate; a NaN or an
        // out-of-range value there would be a silence or an IllegalArgumentException.
        val volume = settings.playerVolume
        assertTrue(volume in 0f..1f)
        assertNotNull(settings.audioQuality.value)
        assertEquals(StreamResolver.AudioQuality.Auto, settings.audioQuality.value)
    }

    @Test
    fun thePlaybackKeysDoNothingUnpleasantlyBeforeAnyControllerExists() {
        // A cold launch: no controller has been bound yet. Every key must be a no-op, not
        // a crash and not a queue of actions that fires an hour later.
        PlaybackManager.toggle()
        PlaybackManager.next()
        PlaybackManager.previous()
        PlaybackManager.setVolume(0f)
        PlaybackManager.setVolume(1f)
        PlaybackManager.setVolume(Float.NaN)
        assertTrue(PlaybackManager.volume() in 0f..1f)
    }

    private fun assertEquals(expected: Any, actual: Any) =
        org.junit.Assert.assertEquals(expected, actual)
}
