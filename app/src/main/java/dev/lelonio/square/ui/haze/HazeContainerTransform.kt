package dev.lelonio.square.ui.haze

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import dev.lelonio.square.ui.LocalPageArea
import dev.lelonio.square.ui.PageArea
import dev.lelonio.square.ui.pageArea

/**
 * Haze's ContainerTransform for playlist and album cards.
 *
 * The tapped card's own rectangle and corner radius are recorded when the
 * touch begins, and the page grows out of — and returns into — exactly that
 * shape ([dev.lelonio.square.ui.PageMorph]). [whole] = true grows from the
 * whole card, words included; false grows from its cover.
 */
@Composable
fun HazeContainerTransform(
    corner: Dp,
    whole: Boolean = true,
    content: @Composable (Modifier) -> Unit,
) {
    val area = remember { PageArea() }
    CompositionLocalProvider(LocalPageArea provides area) {
        content(Modifier.pageArea(area, corner = corner, whole = whole))
    }
}
