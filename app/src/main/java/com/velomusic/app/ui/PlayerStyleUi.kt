package com.velomusic.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.PlayerStyle
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * A tiny drawing of what each player look looks like (v2.15.22) - the thumbnail on the three
 * cards of the long-press sheet and of 설정 > 화면·모션 > 플레이어 스타일.
 *
 * Drawn with plain shapes from the palette it is handed, so it reads on the player's field
 * (light or dark) and in the light/dark settings page alike and costs no image at all.
 */
@Composable
fun PlayerStylePreview(
    style: PlayerStyle,
    background: Color,
    ink: Color,
    cover: Color,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier
            .fillMaxWidth()
            .aspectRatio(0.62f)
            .clip(RoundedCornerShape(10.dp))
    ) {
        val w = size.width
        val h = size.height
        drawRect(background)
        when (style) {
            PlayerStyle.FullBleed -> {
                // The 4B cover: the artwork fills the top 58% and melts into the field.
                val hero = h * 0.58f
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to cover,
                        0.55f to cover.copy(alpha = 0.72f),
                        1f to background,
                        startY = 0f,
                        endY = hero
                    ),
                    topLeft = Offset(0f, 0f),
                    size = Size(w, hero)
                )
                // Header: the chevron key on the left and the title in the middle.
                drawRoundRect(ink.copy(alpha = 0.85f), Offset(w * 0.08f, h * 0.06f), Size(w * 0.08f, h * 0.014f), CornerRadius(2.dp.toPx()))
                drawRoundRect(ink.copy(alpha = 0.85f), Offset(w * 0.38f, h * 0.055f), Size(w * 0.24f, h * 0.022f), CornerRadius(2.dp.toPx()))
                // Title row under the hero, the thin heart on its right.
                drawRoundRect(ink, Offset(w * 0.07f, hero + h * 0.04f), Size(w * 0.50f, h * 0.032f), CornerRadius(3.dp.toPx()))
                drawRoundRect(ink.copy(alpha = 0.45f), Offset(w * 0.07f, hero + h * 0.09f), Size(w * 0.30f, h * 0.020f), CornerRadius(2.dp.toPx()))
                drawCircle(ink.copy(alpha = 0.30f), radius = w * 0.045f, center = Offset(w * 0.87f, hero + h * 0.06f))
                // The seek line and the five keys with the solid play disc.
                drawRoundRect(ink.copy(alpha = 0.16f), Offset(w * 0.07f, h * 0.72f), Size(w * 0.86f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
                drawRoundRect(ink, Offset(w * 0.07f, h * 0.72f), Size(w * 0.38f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
                val ty = h * 0.81f
                drawCircle(ink.copy(alpha = 0.50f), radius = w * 0.026f, center = Offset(w * 0.13f, ty))
                drawCircle(ink.copy(alpha = 0.72f), radius = w * 0.036f, center = Offset(w * 0.32f, ty))
                drawCircle(ink, radius = w * 0.075f, center = Offset(w * 0.50f, ty))
                drawCircle(background, radius = w * 0.020f, center = Offset(w * 0.50f, ty))
                drawCircle(ink.copy(alpha = 0.72f), radius = w * 0.036f, center = Offset(w * 0.68f, ty))
                drawCircle(ink.copy(alpha = 0.50f), radius = w * 0.026f, center = Offset(w * 0.87f, ty))
                // The bottom drawer with the two lyric lines.
                drawRoundRect(background, Offset(0f, h * 0.90f), Size(w, h * 0.10f), CornerRadius(w * 0.09f, w * 0.09f))
                drawRoundRect(ink.copy(alpha = 0.40f), Offset(w * 0.30f, h * 0.935f), Size(w * 0.40f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
            }

            PlayerStyle.Classic -> {
                // The v2.15.17 cover: airy margins, the big square artwork, the hint pill.
                val side = w * 0.80f
                val top = h * 0.105f
                drawRoundRect(cover, Offset((w - side) / 2f, top), Size(side, side), CornerRadius(w * 0.07f, w * 0.07f))
                val ty0 = top + side + h * 0.06f
                drawRoundRect(ink, Offset(w * 0.10f, ty0), Size(w * 0.42f, h * 0.035f), CornerRadius(3.dp.toPx()))
                drawRoundRect(ink.copy(alpha = 0.50f), Offset(w * 0.10f, ty0 + h * 0.055f), Size(w * 0.26f, h * 0.022f), CornerRadius(2.dp.toPx()))
                drawCircle(ink.copy(alpha = 0.24f), radius = w * 0.04f, center = Offset(w * 0.72f, ty0 + h * 0.02f))
                drawCircle(ink.copy(alpha = 0.24f), radius = w * 0.04f, center = Offset(w * 0.88f, ty0 + h * 0.02f))
                val sy = ty0 + h * 0.12f
                drawRoundRect(ink.copy(alpha = 0.18f), Offset(w * 0.10f, sy), Size(w * 0.80f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
                drawRoundRect(ink, Offset(w * 0.10f, sy), Size(w * 0.34f, 2.dp.toPx()), CornerRadius(1.dp.toPx()))
                val ky = sy + h * 0.085f
                drawCircle(ink.copy(alpha = 0.18f), radius = w * 0.055f, center = Offset(w * 0.34f, ky))
                drawCircle(ink.copy(alpha = 0.85f), radius = w * 0.085f, center = Offset(w * 0.50f, ky))
                drawCircle(background, radius = w * 0.024f, center = Offset(w * 0.50f, ky))
                drawCircle(ink.copy(alpha = 0.18f), radius = w * 0.055f, center = Offset(w * 0.66f, ky))
                // The lyric hint pill at the foot.
                drawRoundRect(ink.copy(alpha = 0.12f), Offset(w * 0.20f, h * 0.885f), Size(w * 0.60f, h * 0.045f), CornerRadius(h * 0.025f, h * 0.025f))
            }

            PlayerStyle.Vinyl -> {
                // The turntable: the black disc with its album-art label and a clean tonearm.
                val cx = w / 2f
                val cy = h * 0.42f
                val r = w * 0.37f
                drawCircle(VinylSpec.DISC_COLOR, radius = r, center = Offset(cx, cy))
                drawCircle(VinylSpec.GLOSS.copy(alpha = 0.10f), radius = r, center = Offset(cx, cy), style = Stroke(width = 1.dp.toPx()))
                for (i in 1..4) {
                    drawCircle(
                        VinylSpec.GLOSS.copy(alpha = 0.055f),
                        radius = r * (0.46f + 0.115f * i),
                        center = Offset(cx, cy),
                        style = Stroke(width = 0.6.dp.toPx())
                    )
                }
                drawCircle(cover, radius = r * VinylSpec.LABEL_FRACTION, center = Offset(cx, cy))
                drawCircle(background, radius = r * 0.06f, center = Offset(cx, cy))
                val pivot = Offset(w * VinylSpec.PIVOT_X, h * 0.14f)
                val angle = Math.toRadians(VinylSpec.STYLUS_ANGLE_DEG.toDouble())
                val stylus = Offset(
                    cx + r * 0.66f * kotlin.math.cos(angle).toFloat(),
                    cy + r * 0.66f * kotlin.math.sin(angle).toFloat()
                )
                drawLine(ink.copy(alpha = 0.55f), pivot, stylus, strokeWidth = 1.4.dp.toPx(), cap = StrokeCap.Round)
                drawCircle(ink.copy(alpha = 0.25f), radius = w * 0.035f, center = pivot)
                drawCircle(ink.copy(alpha = 0.72f), radius = 1.4.dp.toPx(), center = pivot)
                val ty0 = h * 0.70f
                drawRoundRect(ink, Offset(w * 0.08f, ty0), Size(w * 0.46f, h * 0.032f), CornerRadius(3.dp.toPx()))
                drawRoundRect(ink.copy(alpha = 0.45f), Offset(w * 0.08f, ty0 + h * 0.05f), Size(w * 0.28f, h * 0.020f), CornerRadius(2.dp.toPx()))
                drawCircle(ink.copy(alpha = 0.30f), radius = w * 0.045f, center = Offset(w * 0.87f, ty0 + h * 0.03f))
                val ky = h * 0.86f
                drawCircle(ink.copy(alpha = 0.60f), radius = w * 0.030f, center = Offset(w * 0.33f, ky))
                drawCircle(ink, radius = w * 0.070f, center = Offset(w * 0.50f, ky))
                drawCircle(background, radius = w * 0.020f, center = Offset(w * 0.50f, ky))
                drawCircle(ink.copy(alpha = 0.60f), radius = w * 0.030f, center = Offset(w * 0.67f, ky))
            }
        }
    }
}

/**
 * 설정 > 화면·모션 > 플레이어 스타일 (v2.15.22): the same three cards as the player's own
 * long-press sheet, so the look can still be changed by someone who never holds the cover.
 */
@Composable
fun PlayerStyleSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val current by settings.playerStyle.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Text("플레이어 모양", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
        Text(
            "재생 화면을 열면 보이는 표지입니다. 표지를 길게 눌러도 바로 바꿀 수 있습니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            maxLines = 3
        )
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PlayerStyle.entries.forEach { option ->
                val selected = option == current
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .border(
                            width = if (selected) 1.6.dp else 0.8.dp,
                            color = if (selected) Velo.Text else Velo.Line,
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable { settings.setPlayerStyle(option) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PlayerStylePreview(
                        style = option,
                        background = Velo.Surface2,
                        ink = Velo.Text,
                        cover = PlayerStyleSpec.PREVIEW_COVER
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        option.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = if (selected) Velo.Text else Velo.Muted,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            current.detail + " · 고르는 즉시 적용되고 다음 실행에도 유지됩니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
    }
}

/**
 * The player's own chooser sheet (v2.15.22): the panel that springs up from the foot of the
 * screen when the cover is held. Not a dialog - it lives in the player's own tree under the
 * sheet scrim, wears the player's field sheet colour and ink, and closes on a tap outside.
 */
@Composable
fun PlayerStyleSheetPanel(
    current: PlayerStyle,
    onPick: (PlayerStyle) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPlayerPalette.current
    val ink = palette.PlayerInk
    val radius = RoundedCornerShape(
        topStart = PlayerStyleSpec.SHEET_RADIUS_DP.dp,
        topEnd = PlayerStyleSpec.SHEET_RADIUS_DP.dp
    )
    Column(
        modifier
            .fillMaxWidth()
            .clip(radius)
            .background(palette.FieldSheet)
            .navigationBarsPadding()
            .padding(top = 10.dp, bottom = 20.dp)
    ) {
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .width(36.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(ink.copy(alpha = 0.18f))
        )
        Spacer(Modifier.height(14.dp))
        Text(
            "플레이어 스타일",
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
            color = ink
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "커버를 길게 눌러도 바꿀 수 있어요",
            Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelMedium,
            color = ink.copy(alpha = 0.55f)
        )
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            PlayerStyle.entries.forEach { option ->
                val selected = option == current
                Column(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(PlayerStyleSpec.CARD_RADIUS_DP.dp))
                        .border(
                            width = if (selected) 1.6.dp else 0.8.dp,
                            color = if (selected) ink else ink.copy(alpha = 0.16f),
                            shape = RoundedCornerShape(PlayerStyleSpec.CARD_RADIUS_DP.dp)
                        )
                        .clickable { onPick(option) }
                        .padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    PlayerStylePreview(
                        style = option,
                        background = palette.Field,
                        ink = palette.PlayerInk,
                        cover = PlayerStyleSpec.PREVIEW_COVER
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        option.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                        color = if (selected) ink else ink.copy(alpha = 0.62f),
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
