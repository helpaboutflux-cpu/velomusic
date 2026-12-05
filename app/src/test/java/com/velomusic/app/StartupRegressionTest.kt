package com.velomusic.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.velomusic.app.ui.CoverPlayButton
import com.velomusic.app.ui.LocalHazeState
import com.velomusic.app.ui.coverHazeSource
import com.velomusic.app.ui.glass
import com.velomusic.app.ui.theme.VeloTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * 1.5.0 closed the app on the phone the moment the first screen drew.
 *
 * The shell marked its whole screen as the Haze source and put the floating glass bars
 * (mini player, bottom bar, the banner above them, the top blur) inside it. Haze 1.1.0
 * refuses that: HazeChildNode.draw() checks `state.contentDrawing` and throws
 * "Layout nodes using Modifier.haze and Modifier.hazeChild can not be descendants of each
 * other". Home cover play keys were nested the same way, so the crash also came back as
 * soon as the home feed filled with songs.
 *
 * These tests pin the rule and the corrected shapes, and then open the real activity at
 * phone size with 1.4.x data on disk.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w393dp-h851dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StartupRegressionTest {

    // ---- the rule Haze enforces -----------------------------------------

    @Test
    fun aHazeChildInsideItsOwnSourceIsRefused() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val state = HazeState()
        activity.setContent {
            Box(Modifier.size(300.dp).haze(state)) {
                Box(Modifier.size(100.dp).hazeChild(state))
            }
        }
        try {
            draw(activity)
            fail("Haze must refuse a hazeChild drawn inside its own source")
        } catch (e: IllegalArgumentException) {
            assertEquals(
                "Layout nodes using Modifier.haze and Modifier.hazeChild can not be descendants of each other",
                e.message
            )
        }
    }

    // ---- the shapes the app now uses ------------------------------------

    @Test
    fun glassBarBesideTheSourceDraws() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val state = HazeState()
        activity.setContent {
            VeloTheme(dark = false) {
                Box(Modifier.fillMaxSize()) {
                    // The content is the only source: no glass bar lives inside it.
                    Box(Modifier.fillMaxSize().haze(state)) {
                        Box(Modifier.size(200.dp).background(Color(0xFF3355AA)))
                    }
                    Column(Modifier.align(Alignment.BottomCenter)) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalHazeState provides state
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .height(64.dp)
                                    .glass(shape = CircleShape)
                            )
                        }
                    }
                }
            }
        }
        draw(activity)
    }

    @Test
    fun coverPlayKeyOutsideItsSourceDraws() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val state = HazeState()
        activity.setContent {
            VeloTheme(dark = false) {
                Box {
                    Box(Modifier.coverHazeSource(state)) {
                        Box(Modifier.size(120.dp).background(Color(0xFF884422)))
                    }
                    Box(Modifier.align(Alignment.BottomEnd)) {
                        CoverPlayButton(state, onClick = {}, size = 36.dp)
                    }
                }
            }
        }
        draw(activity)
    }

    // ---- the real app ---------------------------------------------------

    private fun seedLibrary(context: Context) {
        val tracks = JSONArray()
        for (i in 1..12) {
            tracks.put(
                JSONObject().apply {
                    put("id", "dQw4w9WgX$i")
                    put("title", "테스트 곡 $i")
                    put("artist", "테스트 아티스트")
                    put("album", "테스트 앨범")
                    put("thumbnail", "https://i.ytimg.com/vi/dQw4w9WgX$i/hqdefault.jpg")
                    put("duration", 200 + i)
                    put("kind", "MUSIC")
                }
            )
        }
        // A 1.4.x play history: only the fields that build wrote, none of the 1.5.0 ones.
        val events = JSONArray()
        for (i in 1..40) {
            events.put(
                JSONObject().apply {
                    put("id", "ev$i")
                    put("trackId", "dQw4w9WgX${(i % 12) + 1}")
                    put("title", "테스트 곡 ${(i % 12) + 1}")
                    put("artist", "테스트 아티스트")
                    put("thumb", "https://i.ytimg.com/vi/dQw4w9WgX${(i % 12) + 1}/hqdefault.jpg")
                    put("at", System.currentTimeMillis() - i * 3_600_000L)
                    put("ms", 120_000L)
                }
            )
        }
        val root = JSONObject().apply {
            put("favorites", tracks)
            put("playlists", JSONArray().apply {
                put(
                    JSONObject().apply {
                        put("id", "pl_1")
                        put("name", "내 재생목록")
                        put("createdAt", System.currentTimeMillis() - 86_400_000L)
                        put("tracks", tracks)
                    }
                )
            })
            put("recent", tracks)
            put("downloads", JSONArray())
            put("playEvents", events)
            put("hiddenLikes", JSONArray())
        }
        File(context.filesDir, "library.json").writeText(root.toString())
    }

    @Test
    fun phoneLaunchDrawsHomeWithOldData() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        seedLibrary(app)
        // The media session service cannot really be bound under Robolectric; hand the
        // controller a plain binder so the bind itself does not blow up the test.
        shadowOf(app).setComponentNameAndServiceForBindService(
            android.content.ComponentName(app, com.velomusic.app.player.PlaybackService::class.java),
            android.os.Binder()
        )

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        pump()

        val content = activity.findViewById<ViewGroup>(android.R.id.content)
        assertTrue("the activity content must be attached", content.childCount > 0)
        repeat(12) {
            pump(4)
            draw(activity)
        }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
    }

    private fun pump(times: Int = 30) {
        repeat(times) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
    }

    private fun draw(activity: ComponentActivity) {
        val view: View = activity.window.decorView
        view.measure(
            MeasureSpec.makeMeasureSpec(1080, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(2400, MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, 1080, 2400)
        val bmp = Bitmap.createBitmap(1080, 2400, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bmp))
        bmp.recycle()
    }
}
