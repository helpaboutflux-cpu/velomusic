package com.velomusic.app

import android.os.Looper
import android.view.View
import android.view.View.MeasureSpec
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import com.velomusic.app.ui.ShellColumns
import com.velomusic.app.ui.theme.VeloTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * The shell's width, held as a real layout.
 *
 * 1.7.1 showed the DeX rail and a blank white page: the tablet player bar was a plain child of
 * the shell's row, a row measures its plain children before the weighted body, and the bar's
 * `fillMaxWidth` took everything - the body column was given 0dp. [ShellColumns] is the one
 * arrangement `VeloRoot` uses, and this test lays it out for real: the page keeps the width
 * that is left after the rail, and the player bar under it matches the page instead of taking
 * its width away.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w1600dp-h1000dp-mdpi")
class V172LayoutTest {

    private class Widths {
        var page = -1
        var bar = -1
        var window = -1
    }

    private fun measure(activity: ComponentActivity, tablet: Boolean): Widths {
        val widths = Widths()
        activity.setContent {
            VeloTheme(dark = false) {
                ShellColumns(
                    tablet = tablet,
                    rail = { Box(Modifier.width(240.dp).fillMaxHeight()) }
                ) {
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .onSizeChanged { widths.page = it.width }
                    ) {}
                    // The tablet player bar: a plain child of the body column, full width.
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(86.dp)
                            .onSizeChanged { widths.bar = it.width }
                    )
                }
            }
        }
        val view: View = activity.window.decorView
        repeat(8) { shadowOf(Looper.getMainLooper()).idle() }
        val window = if (view.width > 0) view.width else 1600
        view.measure(
            MeasureSpec.makeMeasureSpec(window, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(1000, MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, window, 1000)
        repeat(8) { shadowOf(Looper.getMainLooper()).idle() }
        widths.window = view.width
        return widths
    }

    @Test
    fun thePageKeepsItsWidthBesideTheRailAndUnderThePlayerBar() {
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val railPx = (240 * activity.resources.displayMetrics.density).toInt()

        val tablet = measure(activity, tablet = true)
        assertTrue("the page is wider than 0dp beside the rail (was ${tablet.page})", tablet.page > 0)
        assertEquals(
            "the page keeps the width the rail leaves",
            (tablet.window - railPx).toDouble(),
            tablet.page.toDouble(),
            2.0
        )
        assertEquals(
            "the player bar is as wide as the page above it",
            tablet.page.toDouble(),
            tablet.bar.toDouble(),
            2.0
        )

        // The compact shell: no rail, the page takes the whole window.
        val phone = measure(activity, tablet = false)
        assertEquals(phone.window.toDouble(), phone.page.toDouble(), 2.0)
    }
}
