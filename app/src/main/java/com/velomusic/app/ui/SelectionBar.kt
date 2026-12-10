package com.velomusic.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.ui.theme.Velo

/**
 * One key of a multi-selection bar: a mark, a word under it, and nothing else (v2.12.0).
 *
 * The playlist page's bar used to be a row of words that ran off the right edge of a
 * phone, so the last actions could not be pressed at all. Six icons with their words fit
 * across any screen, and the same bar serves the chart page.
 */
data class SelectionKey(
    val icon: ImageVector,
    val label: String,
    val danger: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

/**
 * The bar that replaces a page's keys while songs are being chosen: how many are held, one
 * key that takes the whole list, one that lets go, and the actions.
 */
@Composable
fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    onToggleAll: () -> Unit,
    onCancel: () -> Unit,
    actions: List<SelectionKey>,
    modifier: Modifier = Modifier,
    /** A word after the count, when the page counts something other than 곡. */
    unit: String = "곡"
) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Velo.Surface.copy(alpha = if (Velo.isDark) 0.9f else 0.96f))
            .border(0.8.dp, Velo.Line, RoundedCornerShape(18.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$count$unit 선택",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            SelectionChip(
                if (allSelected) "전체 해제" else "전체 선택",
                icon = VeloIcons.Check,
                enabled = count > 0 || !allSelected,
                onClick = onToggleAll
            )
            Spacer(Modifier.width(2.dp))
            SelectionChip("취소", icon = VeloIcons.Close, onClick = onCancel)
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            actions.forEach { key ->
                SelectionKeyView(key, Modifier.weight(1f))
            }
        }
    }
}

/** The whole list in one key, and the way out of the selection. */
@Composable
fun SelectionChip(
    label: String,
    icon: ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .clip(CircleShape)
            .background(Velo.Surface2)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            null,
            tint = if (enabled) Velo.Text else Velo.Muted2,
            modifier = Modifier.size(13.dp)
        )
        Spacer(Modifier.width(5.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) Velo.Text else Velo.Muted2,
            maxLines = 1
        )
    }
}

@Composable
private fun SelectionKeyView(key: SelectionKey, modifier: Modifier) {
    val tint = when {
        !key.enabled -> Velo.Muted2.copy(alpha = 0.7f)
        key.danger -> Velo.Danger
        else -> Velo.Text
    }
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(enabled = key.enabled, onClick = key.onClick)
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(key.icon, key.label, tint = tint, modifier = Modifier.size(19.dp))
        Spacer(Modifier.height(3.dp))
        Text(
            key.label,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 10.sp,
            color = tint,
            maxLines = 1
        )
    }
}
