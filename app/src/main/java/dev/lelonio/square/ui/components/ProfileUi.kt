package dev.lelonio.square.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.lelonio.square.R
import dev.lelonio.square.ui.glass.LiquidButton
import dev.lelonio.square.ui.glass.LocalAppBackdrop
import dev.lelonio.square.ui.theme.InkDim
import dev.lelonio.square.velo.data.Profile
import dev.lelonio.square.velo.data.ProfileStore
import dev.lelonio.square.velo.data.ProfileSwitch
import dev.lelonio.square.velo.data.Profiles
import androidx.compose.material3.MaterialTheme

/**
 * The profiles sheet: who is listening on this phone (v1.0.1).
 *
 * A profile is a whole listener here too — its own likes, playlists, followed
 * artists, history and LK account — so the sheet is a short list, one field
 * for a new one, and the current one's name and colour. The glass is the same
 * pane every other sheet is.
 */
@Composable
fun ProfilesSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onSwitched: (Profile) -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember(context) { ProfileStore.get(context) }
    val roster by store.profiles.collectAsStateWithLifecycle()
    val activeId by store.activeId.collectAsStateWithLifecycle()
    val active = roster.firstOrNull { it.id == activeId } ?: roster.firstOrNull()

    var newName by remember { mutableStateOf("") }
    var editName by remember { mutableStateOf("") }
    var pickedColor by remember { mutableStateOf("") }
    LaunchedEffect(active?.id, active?.name, active?.color) {
        editName = active?.name.orEmpty()
        pickedColor = active?.color.orEmpty()
    }

    val backdrop = LocalGlassSheetHost.current?.backdrop ?: LocalAppBackdrop.current
    val ink = if (dev.lelonio.square.ui.theme.LocalLightTheme.current) Color.Black else Color.White

    GlassSheet(
        visible = visible,
        onDismiss = onDismiss,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp),
        scrollable = true,
    ) {
        SheetTitle(stringResource(R.string.profile))
        Spacer(Modifier.height(10.dp))

        roster.forEach { person ->
            val current = person.id == activeId
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .clickable(enabled = !current) {
                        ProfileSwitch.switchTo(context, person.id) {
                            onSwitched(person)
                            onDismiss()
                        }
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ProfileAvatar(person, 40.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(
                        person.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (current) {
                        Text(
                            stringResource(R.string.profile_current),
                            style = MaterialTheme.typography.bodySmall,
                            color = ink.copy(alpha = 0.55f),
                        )
                    }
                }
                if (!current && person.id != Profiles.DEFAULT_ID) {
                    Text(
                        stringResource(R.string.profile_delete),
                        style = MaterialTheme.typography.bodyMedium,
                        color = ink.copy(alpha = 0.55f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { store.remove(person.id) }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        GlassSearchBar(
            query = newName,
            onQuery = { newName = it },
            placeholder = stringResource(R.string.profile_new),
            icon = null,
            backdrop = backdrop,
        )
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            horizontalArrangement = Arrangement.End,
        ) {
            LiquidButton(
                onClick = { store.add(newName); newName = "" },
                backdrop = backdrop,
                enabled = newName.isNotBlank(),
            ) {
                Text(stringResource(R.string.add), color = ink, fontSize = 17.sp)
            }
        }

        if (active != null) {
            Spacer(Modifier.height(12.dp))
            GlassSearchBar(
                query = editName,
                onQuery = { editName = it },
                placeholder = stringResource(R.string.profile_name),
                icon = null,
                backdrop = backdrop,
            )
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Profiles.GRADIENTS.forEach { gradient ->
                    val selected = pickedColor.equals(gradient.spec, ignoreCase = true)
                    Box(
                        Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(android.graphics.Color.parseColor(gradient.start)))
                            .then(if (selected) Modifier.border(2.dp, ink, CircleShape) else Modifier)
                            .clickable { pickedColor = gradient.spec },
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.End,
            ) {
                LiquidButton(
                    onClick = {
                        store.update(
                            active.copy(
                                name = editName,
                                color = pickedColor.ifBlank { active.color },
                            ),
                        )
                    },
                    backdrop = backdrop,
                    enabled = editName.isNotBlank(),
                    tint = dev.lelonio.square.ui.theme.Accent,
                ) {
                    Text(stringResource(R.string.save), color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

/** A profile's round face: its soft gradient with its initial in the middle. */
@Composable
fun ProfileAvatar(profile: Profile, size: Dp, modifier: Modifier = Modifier) {
    val gradient = Profiles.gradientOf(profile.color)
    val start = Color(android.graphics.Color.parseColor(gradient.start))
    val end = Color(android.graphics.Color.parseColor(gradient.end))
    val accent = Color(android.graphics.Color.parseColor(gradient.accent))
    Box(
        modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(start, end))),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            profile.initial,
            color = accent,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp,
            maxLines = 1,
        )
    }
}
