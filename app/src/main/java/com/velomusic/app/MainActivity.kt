package com.velomusic.app

import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.ThemeMode
import com.velomusic.app.ui.PipFlags
import com.velomusic.app.ui.VeloRoot
import com.velomusic.app.ui.theme.Velo
import com.velomusic.app.ui.theme.VeloTheme
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * A request from outside the screens, such as the update notification, that has to land
 * somewhere inside them. A counter rather than a boolean so the same request can be made
 * twice in a row and still be seen.
 */
object AppIntents {
    val openSettings = MutableStateFlow(0)
}

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        // Draw behind both system bars. Transparent scrims keep the bars free of the pale
        // strip the platform otherwise puts under the player; the icon appearance follows
        // the app's own theme in the SideEffect below.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.setBackgroundDrawable(ColorDrawable(Color.parseColor("#000000")))
        val settings = runCatching { SettingsStore.get(this) }.getOrNull()
        setContent {
            val mode by (settings?.theme ?: MutableStateFlow(ThemeMode.Light)).collectAsStateWithLifecycle()
            val dark = when (mode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }
            VeloTheme(dark = dark) {
                SideEffect {
                    window.setBackgroundDrawable(ColorDrawable(if (dark) Color.BLACK else 0xFFF8F8FA.toInt()))
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                    }
                }
                VeloRoot()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) {
            intent.removeExtra(EXTRA_OPEN_SETTINGS)
            AppIntents.openSettings.value = AppIntents.openSettings.value + 1
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && PipFlags.videoVisible) {
            runCatching {
                enterPictureInPictureMode(
                    PictureInPictureParams.Builder()
                        .setAspectRatio(Rational(16, 9))
                        .build()
                )
            }
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        PipFlags.inPip = isInPictureInPictureMode
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_settings"
    }
}
