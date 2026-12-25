package dev.lelonio.square.ui.haze

import android.content.Context
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Whether Haze should keep its motion quiet.
 *
 * Two things say so: the phone's own "Remove animations" (the animator
 * duration scale at zero), and Haze's own switch for anyone who wants the
 * glass still while the rest of the phone moves. The low-power tier only
 * trims the heaviest layer — it does not stop the intro or the wave.
 */
object HazeAccessibility {
    fun systemAnimationsOff(context: Context): Boolean = runCatching {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    fun quiet(context: Context, prefReduceMotion: Boolean): Boolean =
        prefReduceMotion || systemAnimationsOff(context)
}

/** The same answer inside composition: Haze's switch or the phone's. */
@Composable
fun rememberHazeQuiet(): Boolean {
    val context = LocalContext.current
    val prefs = remember(context) {
        (context.applicationContext as dev.lelonio.square.SquareApplication).preferences
    }
    val pref by prefs.reduceMotion.collectAsStateWithLifecycle()
    return HazeAccessibility.quiet(context, pref)
}
