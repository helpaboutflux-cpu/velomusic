package com.velomusic.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.audio.SpatialLab
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * 설정 > 실험실.
 *
 * The three switches of the reference design, each one wired to the audio path it names
 * (see [SpatialLab]): the head drawing of 공간 음향, the mono row, and the orbit diagram of
 * Dolby Atmos 및 서라운드 with the phone's own decoder and spatial-processing state printed
 * under it. The toggles are the real ones - a switch here changes what the player does, and
 * the small print tells the listener what this particular phone can actually do.
 */
@Composable
fun LabSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val lab by SpatialLab.state.collectAsStateWithLifecycle()
    val mono by settings.monoAudio.collectAsStateWithLifecycle()
    val surround by settings.surroundAudio.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { SpatialLab.probe(context) }

    Column(modifier.fillMaxWidth()) {
        // ---- 공간 음향 ----------------------------------------------------
        LabPanel(active = lab.spatialOn) {
            SpatialHeadVisual(
                active = lab.spatialOn,
                available = lab.spatializerAvailable,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(96.dp)
            )
            Spacer(Modifier.height(10.dp))
            LabSwitchRow(
                title = "공간 음향",
                detail = when {
                    !lab.spatializerAvailable -> "이 기기의 안드로이드에는 공간 음향 처리가 없습니다."
                    lab.spatialOn -> "소리가 머리 둘레에 배치됩니다. 이어폰에서 가장 잘 들립니다."
                    else -> "안드로이드 공간 음향으로 소리를 머리 둘레에 펼칩니다."
                },
                on = lab.spatialOn
            ) { SpatialLab.setSpatial(context, it) }
        }

        Spacer(Modifier.height(10.dp))

        // ---- 모노 오디오 --------------------------------------------------
        LabPanel(active = mono) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(if (mono) Velo.Accent else Velo.Surface3)
                )
                Spacer(Modifier.width(12.dp))
                LabSwitchRow(
                    title = "모노 오디오",
                    detail = if (mono) {
                        "양쪽 귀에 같은 소리를 냅니다. 한쪽만 끼거나 스피커로 들을 때 좋습니다."
                    } else {
                        "스테레오를 유지합니다. 켜면 좌우를 하나로 섞어 양쪽에 같은 소리를 냅니다."
                    },
                    on = mono
                ) { SpatialLab.setMono(context, it) }
            }
        }

        Spacer(Modifier.height(10.dp))

        // ---- Dolby Atmos 및 서라운드 --------------------------------------
        LabPanel(active = surround) {
            SurroundOrbitVisual(
                active = surround,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            )
            Spacer(Modifier.height(12.dp))
            LabSwitchRow(
                title = "Dolby Atmos 및 서라운드",
                detail = "스테레오 음원을 넓은 공간에 펼치는 입체 음장을 켭니다. 유튜브에서 가져온 음원은 스테레오라, 진짜 멀티채널 원음은 아니고 이 기기의 서라운드 처리로 넓히는 것입니다.",
                on = surround
            ) { SpatialLab.setSurround(context, it) }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                LabStatus("ATMOS 디코더", SpatialLab.decoderLabel(lab.atmosDecoder), ok = lab.atmosDecoder)
                LabStatus(
                    "ANDROID 공간 음향 처리",
                    SpatialLab.spatialLabel(lab.spatializerAvailable, lab.spatializerOn),
                    ok = lab.spatializerAvailable
                )
            }
            if (lab.outputName.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "출력: " + lab.outputName,
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2
                )
            }
            lab.note?.let { note ->
                Spacer(Modifier.height(4.dp))
                Text(note, style = MaterialTheme.typography.labelSmall, color = Velo.Danger)
            }
        }
    }
}

/** 설정 > 개인화: the look of the one screen that can be dark on its own. */
@Composable
fun PersonalizationSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val onlyPlayerDark by settings.playerDark.collectAsStateWithLifecycle()
    val theme by settings.theme.collectAsStateWithLifecycle()
    val appDark = theme == com.velomusic.app.data.ThemeMode.Dark

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("플레이어만 다크모드", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
                Text(
                    when {
                        appDark -> "앱 전체가 이미 다크 모드입니다."
                        onlyPlayerDark -> "앱은 라이트, 음악 플레이어 화면만 다크로 표시합니다."
                        else -> "앱 전체가 라이트여도 재생 화면만 다크로 띄웁니다."
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 3
                )
            }
            Spacer(Modifier.width(12.dp))
            LabToggle(on = onlyPlayerDark || appDark, enabled = !appDark) {
                settings.setPlayerDark(it)
            }
        }
        Spacer(Modifier.height(10.dp))
        PlayerDarkPreview(light = !appDark && !onlyPlayerDark)
    }
}

/** A small pair of screens: the app's own canvas and the player's. */
@Composable
private fun PlayerDarkPreview(light: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        Box(
            Modifier
                .weight(1f)
                .height(74.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (light) Color(0xFFF2F2F6) else Color(0xFF17171B))
                .border(0.8.dp, Velo.Line, RoundedCornerShape(12.dp))
                .padding(8.dp)
        ) {
            Column {
                Box(Modifier.fillMaxWidth(0.5f).height(4.dp).clip(CircleShape).background(if (light) Color(0xFF2A2A30) else Color(0xFFEDEDF2)))
                Spacer(Modifier.height(6.dp))
                Box(Modifier.fillMaxWidth(0.8f).height(4.dp).clip(CircleShape).background(if (light) Color(0x33000000) else Color(0x33FFFFFF)))
            }
            Text(
                "앱",
                style = MaterialTheme.typography.labelSmall,
                color = if (light) Color(0xFF6B6B76) else Color(0xFF9A9AA4),
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
        Box(
            Modifier
                .weight(1f)
                .height(74.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(Color(0xFF3A2C6B), Color(0xFF121018))
                    )
                )
                .border(0.8.dp, Velo.Line, RoundedCornerShape(12.dp))
                .padding(8.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Box(Modifier.fillMaxWidth(0.72f).height(4.dp).clip(CircleShape).background(Color(0xFFFFFFFF)))
                Box(Modifier.fillMaxWidth(0.5f).height(4.dp).clip(CircleShape).background(Color(0x66FFFFFF)))
            }
            Text(
                "플레이어",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xCCFFFFFF),
                modifier = Modifier.align(Alignment.BottomStart)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Panels and switches
// ---------------------------------------------------------------------------

@Composable
private fun LabPanel(active: Boolean, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(Velo.Surface)
            .border(
                width = if (active) 1.2.dp else 0.8.dp,
                color = if (active) Velo.Text.copy(alpha = 0.28f) else Velo.Line,
                shape = RoundedCornerShape(20.dp)
            )
            .padding(horizontal = 13.dp, vertical = 13.dp)
    ) {
        content()
    }
}

@Composable
private fun LabSwitchRow(
    title: String,
    detail: String,
    on: Boolean,
    modifier: Modifier = Modifier,
    onToggle: (Boolean) -> Unit
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Spacer(Modifier.height(3.dp))
            Text(detail, style = MaterialTheme.typography.labelMedium, color = Velo.Muted2, maxLines = 4)
        }
        Spacer(Modifier.width(12.dp))
        LabToggle(on = on) { onToggle(it) }
    }
}

@Composable
private fun LabStatus(label: String, value: String, ok: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(letterSpacing = 0.8.sp, fontSize = 10.sp),
            color = Velo.Muted2
        )
        Spacer(Modifier.width(7.dp))
        Text(
            value,
            style = MaterialTheme.typography.labelLarge,
            color = if (ok) Velo.Text else Velo.Muted,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun LabToggle(on: Boolean, enabled: Boolean = true, onToggle: (Boolean) -> Unit) {
    val track = when {
        !enabled -> Velo.Surface3
        on -> Velo.Text
        else -> Velo.Surface3
    }
    Box(
        Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(track)
            .clickable(enabled = enabled) { onToggle(!on) }
    ) {
        val slide = with(androidx.compose.ui.platform.LocalDensity.current) {
            (if (on) 22.dp else 0.dp).toPx()
        }
        Box(
            Modifier
                .padding(3.dp)
                .graphicsLayer { translationX = slide }
                .size(24.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Bg else Velo.Muted2.copy(alpha = if (enabled) 1f else 0.6f))
        )
    }
}

// ---------------------------------------------------------------------------
// Drawings
// ---------------------------------------------------------------------------

/**
 * The head of the 공간 음향 panel: a profile with an ear on each side and a pair of
 * coloured sources orbiting it. The rings turn while the switch is on and stand still
 * while it is off, so the drawing says what the switch does without a line of text.
 */
@Composable
private fun SpatialHeadVisual(active: Boolean, available: Boolean, modifier: Modifier = Modifier) {
    // v2.15.8: the endless spin runs only while the switch is on. Off, the drawing holds at 28°
    // and no animation wakes the screen for it.
    val turn = if (active) {
        val transition = rememberInfiniteTransition(label = "spatialHead")
        val t by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(9_000, easing = LinearEasing), RepeatMode.Restart),
            label = "spatialTurn"
        )
        t
    } else 0f
    val line = if (available) Velo.Muted.copy(alpha = 0.6f) else Velo.Muted2.copy(alpha = 0.35f)
    val glow = if (active) Velo.Accent else Velo.Muted2

    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val unit = minOf(size.width, size.height)
        // The head: a circle with a small chin, and an ear on each side.
        val headR = unit * 0.22f
        drawCircle(color = line.copy(alpha = 0.55f), radius = headR, center = Offset(cx, cy), style = Stroke(width = 1.6f))
        val chin = Path().apply {
            moveTo(cx - headR * 0.42f, cy + headR * 0.92f)
            lineTo(cx, cy + headR * 1.28f)
            lineTo(cx + headR * 0.42f, cy + headR * 0.92f)
        }
        drawPath(chin, color = line.copy(alpha = 0.55f), style = Stroke(width = 1.6f))
        drawCircle(color = glow.copy(alpha = if (active) 0.9f else 0.5f), radius = unit * 0.035f, center = Offset(cx, cy))
        // The two ears, one on each side.
        listOf(-1f, 1f).forEach { side ->
            drawCircle(
                color = line.copy(alpha = 0.75f),
                radius = headR * 0.22f,
                center = Offset(cx + side * headR * 1.02f, cy + headR * 0.05f),
                style = Stroke(width = 1.4f)
            )
        }
        // The sources: two dots on a wide orbit and one closer in, turning with the switch.
        rotate(if (active) turn else 28f, pivot = Offset(cx, cy)) {
            val orbitW = size.width * 0.42f
            val orbitH = unit * 0.20f
            drawOval(
                color = line.copy(alpha = 0.35f),
                topLeft = Offset(cx - orbitW, cy - orbitH),
                size = Size(orbitW * 2f, orbitH * 2f),
                style = Stroke(width = 1.2f)
            )
            listOf(0f, 180f).forEach { angle ->
                val rad = Math.toRadians(angle.toDouble())
                val x = cx + (orbitW * Math.cos(rad)).toFloat()
                val y = cy + (orbitH * Math.sin(rad)).toFloat()
                drawCircle(
                    color = if (angle == 0f) Color(0xFF3E8BFF) else Color(0xFFE85D75),
                    radius = unit * 0.045f,
                    center = Offset(x, y)
                )
            }
            val nearRad = Math.toRadians(70.0)
            drawCircle(
                color = Color(0xFF4FD18B),
                radius = unit * 0.038f,
                center = Offset(cx + (headR * 1.1f * Math.cos(nearRad)).toFloat(), cy - (headR * 0.9f).toFloat())
            )
        }
    }
}

/**
 * The orbit of the Dolby Atmos panel: a dashed ellipsoid around the listener's head, the
 * speaker dots on it, and two coloured sources with a line to the centre. It turns slowly
 * while the surround switch is on.
 */
@Composable
private fun SurroundOrbitVisual(active: Boolean, modifier: Modifier = Modifier) {
    val spin = if (active) {
        val transition = rememberInfiniteTransition(label = "orbit")
        val s by transition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(16_000, easing = LinearEasing), RepeatMode.Restart),
            label = "orbitSpin"
        )
        s
    } else 0f
    val dim = Velo.Muted2.copy(alpha = 0.55f)

    Canvas(modifier) {
        val cx = size.width / 2f
        val cy = size.height * 0.56f
        val rx = size.width * 0.40f
        val ry = size.height * 0.34f

        // The rim: a dashed ellipse, the room the sound is placed in.
        val steps = 60
        for (i in 0 until steps) {
            if (i % 2 == 0) continue
            val a0 = Math.toRadians(i * 360.0 / steps)
            val a1 = Math.toRadians((i + 1) * 360.0 / steps)
            drawLine(
                color = dim.copy(alpha = 0.45f),
                start = Offset(cx + (rx * Math.cos(a0)).toFloat(), cy + (ry * Math.sin(a0)).toFloat()),
                end = Offset(cx + (rx * Math.cos(a1)).toFloat(), cy + (ry * Math.sin(a1)).toFloat()),
                strokeWidth = 1.2f
            )
        }
        // A solid arc across the middle, the listener's own plane.
        drawOval(
            color = dim.copy(alpha = 0.75f),
            topLeft = Offset(cx - rx * 0.86f, cy - ry * 0.42f),
            size = Size(rx * 1.72f, ry * 0.84f),
            style = Stroke(width = 1.3f)
        )
        // Speaker dots on the rim.
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0)
            drawCircle(
                color = dim.copy(alpha = 0.8f),
                radius = 2.6f,
                center = Offset(cx + (rx * Math.cos(a)).toFloat(), cy + (ry * Math.sin(a)).toFloat())
            )
        }
        // The head: a ring with two small ear dots, at the centre.
        drawCircle(color = Color(0xFFEDEDF2).copy(alpha = 0.85f), radius = 7f, center = Offset(cx, cy), style = Stroke(width = 1.6f))
        drawCircle(color = Color(0xFF3E8BFF), radius = 3.2f, center = Offset(cx - 10f, cy - 2f))
        drawCircle(color = Color(0xFFE85D75), radius = 3.2f, center = Offset(cx + 10f, cy - 2f))

        // Two sources on the orbit, joined to the head: the widening itself.
        rotate(if (active) spin else 12f, pivot = Offset(cx, cy)) {
            val blueX = cx + rx * 0.58f
            val blueY = cy + ry * 0.34f - 26f
            val greenX = cx + rx * 0.24f
            val greenY = cy - ry * 0.72f
            drawLine(
                color = Color(0xFF3E8BFF).copy(alpha = 0.55f),
                start = Offset(cx, cy),
                end = Offset(blueX, blueY),
                strokeWidth = 1.6f
            )
            drawCircle(color = Color(0xFF3E8BFF), radius = 5f, center = Offset(blueX, blueY))
            drawLine(
                color = Color(0xFF4FD18B).copy(alpha = 0.55f),
                start = Offset(cx, cy),
                end = Offset(greenX, greenY),
                strokeWidth = 1.6f
            )
            drawCircle(color = Color(0xFF4FD18B), radius = 5f, center = Offset(greenX, greenY))
            drawCircle(color = Color(0xFFE85D75).copy(alpha = 0.9f), radius = 7f, center = Offset(cx + 44f, cy + 30f))
        }
    }
}
