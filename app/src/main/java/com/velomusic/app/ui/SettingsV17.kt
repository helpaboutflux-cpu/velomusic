package com.velomusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.velomusic.app.data.BlockStore
import com.velomusic.app.data.FlowPace
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.ui.theme.Velo

/**
 * The songs and artists the listener asked never to hear from a recommendation.
 * Everything here was blocked on purpose, so nothing is removed quietly: each row names
 * what it blocks and its arrow puts it back.
 */
@Composable
fun BlocklistSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val store = remember { BlockStore.get(context) }
    val blocked by store.state.collectAsStateWithLifecycle()

    Column(modifier.fillMaxWidth()) {
        Text(
            "추천에서 제외한 곡과 아티스트",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.Text
        )
        Text(
            if (blocked.isEmpty) {
                "아직 없습니다. 곡의 더보기에서 \"이 노래 추천 안 함\"을 고르면 여기에 모입니다."
            } else {
                "이 곡과 아티스트는 자동 재생·홈 추천·오늘의 믹스에 다시 나오지 않습니다."
            },
            style = MaterialTheme.typography.labelMedium,
            color = Velo.Muted2,
            modifier = Modifier.padding(top = 3.dp)
        )
        if (blocked.artists.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            blocked.artists.sorted().forEach { name ->
                BlockRow(
                    title = name,
                    subtitle = "아티스트",
                    icon = VeloIcons.Person
                ) { store.unblockArtist(name) }
            }
        }
        if (blocked.tracks.isNotEmpty()) {
            Spacer(Modifier.height(if (blocked.artists.isEmpty()) 10.dp else 6.dp))
            blocked.rows().forEach { (id, label) ->
                BlockRow(
                    title = label.substringBefore('|').ifBlank { id },
                    subtitle = label.substringAfter('|', "").ifBlank { "곡" },
                    icon = VeloIcons.Music
                ) { store.unblockTrack(id) }
            }
        }
    }
}

@Composable
private fun BlockRow(title: String, subtitle: String, icon: androidx.compose.ui.graphics.vector.ImageVector, onRemove: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Velo.Surface2)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Velo.Muted, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 13.5.sp,
                color = Velo.Text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2, maxLines = 1)
        }
        Text(
            "해제",
            style = MaterialTheme.typography.labelLarge,
            color = Velo.Text,
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onRemove)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

/** The switch for the moving artwork behind the player. */
@Composable
fun CanvasMotionSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val on by settings.canvasMotion.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("움직이는 커버 (Canvas)", style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(
                if (on) {
                    "재생 화면의 앨범 아트가 천천히 흐르고 빛이 지나갑니다. 배터리를 아끼려면 끌 수 있습니다."
                } else {
                    "커버는 정지 이미지로 흐려지기만 합니다."
                },
                style = MaterialTheme.typography.labelMedium,
                color = Velo.Muted2,
                maxLines = 3
            )
        }
        Spacer(Modifier.width(12.dp))
        ToggleDot(on = on) { settings.setCanvasMotion(!on) }
    }
}

/**
 * Velo Connect, in the settings screen's own place.
 *
 * The switches and the card live in [VeloConnectSection]; this keeps the settings page's
 * section list unchanged while the panel itself grew (rename, home toggle, queue).
 */
@Composable
fun RemotePlaybackSection(modifier: Modifier = Modifier) {
    VeloConnectSection(modifier)
}

/**
 * 애니메이션 속도: how fast the water flow moves run.
 *
 * Three named paces rather than a naked number. The moves are the app's signature - the mark
 * flowing into the header, the mini player growing into the page - and a listener who finds
 * them too quick or too hurried can say so in the words the settings use elsewhere. The
 * easing curves of the reference stay whatever the pace; only the clock changes, and it
 * applies to the very next move and to the next launch.
 */
@Composable
fun FlowSpeedSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val speed by settings.flowSpeed.collectAsStateWithLifecycle()

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "애니메이션 속도",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text
                )
                Text(
                    "미니 플레이어가 플레이어로 커지는 움직임과 페이지 전환. 곡선은 그대로 두고 시간만 바뀝니다.",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 3
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                FlowPace.scale(speed),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp, letterSpacing = (-0.6).sp),
                color = Velo.Text
            )
        }

        Spacer(Modifier.height(6.dp))
        // The dial itself: 0.50x to 2.00x in twentieths, the value under the handle being the
        // value the moves run at - no apply step, no restart. Drawn by the app (v2.15.25):
        // the material slider's vertical-bar handle poked out of the track's left edge at
        // 0.50x; this round 20dp handle travels inside the track's own width.
        FlowSpeedSlider(
            value = speed,
            onChange = { settings.setFlowSpeed(it) },
            label = "애니메이션 속도"
        )
        Row(Modifier.fillMaxWidth()) {
            Text("0.50x 느리게", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            Spacer(Modifier.weight(1f))
            Text("2.00x 빠르게", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "${FlowPace.label(speed)} · 플레이어 전환 ≈${WaterFlow.openMs(speed)}ms",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )

        Spacer(Modifier.height(12.dp))
        // Five places to start from, for the listener who does not want to dial first.
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlowPace.options.forEach { option ->
                val selected = kotlin.math.abs(option.value - speed) < 0.001f
                Column(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Velo.Text else Velo.Surface2)
                        .border(
                            width = 0.8.dp,
                            color = if (selected) Velo.Text else Velo.Line,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { settings.setFlowSpeed(option.value) }
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        option.label + if (option.isDefault) " · 기본" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Velo.Bg else Velo.Text,
                        maxLines = 1
                    )
                    Text(
                        option.scale,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (selected) Velo.Bg.copy(alpha = 0.7f) else Velo.Muted2,
                        maxLines = 1
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))
        FlowPreviewStage(speed)
    }
}

/**
 * 앱 시작 로고 속도: the launch mark's own clock, separate from every other move.
 *
 * The opening is the one move the listener watches every launch: the mark rests in the
 * middle and flies into the home header. It ran on the same slider as the player until
 * v2.8.0, so slowing the opening down also slowed every tap in the player. The default is
 * 0.50x - the measured 660ms flight takes 1.32s - and the player above keeps its own pace.
 */
@Composable
fun IntroSpeedSection(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val speed by settings.introSpeed.collectAsStateWithLifecycle()
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "앱 시작 로고 속도",
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.Text
                )
                Text(
                    "앱을 열 때 로고가 홈의 자리로 날아가는 움직임만 따로 조절합니다.",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted2,
                    maxLines = 3
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                FlowPace.scale(speed),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 26.sp, letterSpacing = (-0.6).sp),
                color = Velo.Text
            )
        }

        Spacer(Modifier.height(6.dp))
        FlowSpeedSlider(
            value = speed,
            onChange = { settings.setIntroSpeed(it) },
            label = "앱 시작 로고 속도"
        )
        Row(Modifier.fillMaxWidth()) {
            Text("0.50x 느리게", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
            Spacer(Modifier.weight(1f))
            Text("2.00x 빠르게", style = MaterialTheme.typography.labelSmall, color = Velo.Muted2)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "다음 실행부터 적용 · 지금 설정이면 로고 비행 ${WaterFlow.openingFlightMs(speed)}ms" +
                if (kotlin.math.abs(speed - FlowPace.INTRO_DEFAULT) < 0.001f) " · 기본" else "",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.Muted2
        )
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            listOf(0.50f, 0.65f, 0.80f, 1.00f, 1.20f).forEach { value ->
                val selected = kotlin.math.abs(value - speed) < 0.001f
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Velo.Text else Velo.Surface2)
                        .border(
                            width = 0.8.dp,
                            color = if (selected) Velo.Text else Velo.Line,
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { settings.setIntroSpeed(value) }
                        .padding(horizontal = 13.dp, vertical = 8.dp)
                ) {
                    Text(
                        FlowPace.scale(value) + if (value == FlowPace.INTRO_DEFAULT) " · 기본" else "",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) Velo.Bg else Velo.Text,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * The speed dial of 설정 > 애니메이션 속도 · 앱 시작 로고 속도 (v2.15.25).
 *
 * material3 1.3's slider handle is a 4dp x 44dp vertical bar whose centre sits on the first
 * pixel of the track at the slow end; on the listener's phone it read as a white stick poking
 * out of the track's left edge at 0.50x / 0.65x. This dial is drawn here instead: a 4dp
 * track with the filled part in ink and the step dots, and one 20dp round handle whose centre
 * travels from radius to width - radius (WaterFlow.dialThumbX), so the handle always sits
 * WHOLLY inside the track and the track itself spans the content width - it can never leave
 * the track or break into a bar at either end.
 */
@Composable
private fun FlowSpeedSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "속도"
) {
    val range = FlowPace.MIN..FlowPace.MAX
    val density = LocalDensity.current.density
    var widthPx by remember { mutableIntStateOf(0) }
    // The dial's gesture block is keyed on the dial's width only; the value it compares
    // against is read through a state holder so a new value never restarts a drag mid-way.
    val current = androidx.compose.runtime.rememberUpdatedState(value)
    fun pick(x: Float) {
        if (widthPx <= 0) return
        val next = WaterFlow.dialValueAt(x, range, widthPx.toFloat(), density, FlowPace.STEP)
        if (kotlin.math.abs(next - current.value) > 0.0005f) onChange(next)
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(WaterFlow.DIAL_TOUCH_DP.dp)
            .onSizeChanged { widthPx = it.width }
            .semantics {
                contentDescription = label
                stateDescription = FlowPace.scale(value)
            }
            .pointerInput(range, widthPx) {
                // A finger down picks the value under it and a drag scrubs it - both snapped
                // to the twentieths the value range steps in (WaterFlow.dialValueAt).
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    pick(down.position.x)
                    down.consume()
                    drag(down.id) { change ->
                        pick(change.position.x)
                        change.consume()
                    }
                }
            }
            .drawBehind {
                val r = WaterFlow.DIAL_THUMB_DP / 2f * density
                val th = WaterFlow.DIAL_TRACK_DP * density
                val cy = size.height / 2f
                val x0 = r
                val x1 = size.width - r
                val cx = WaterFlow.dialThumbX(value, range, size.width, density)
                // The track: the whole content width, inset by the handle's radius so the
                // handle's edge meets the track's end at either extreme.
                drawRoundRect(
                    color = Velo.Surface3,
                    topLeft = Offset(x0, cy - th / 2f),
                    size = Size(x1 - x0, th),
                    cornerRadius = CornerRadius(th / 2f, th / 2f)
                )
                // The filled stretch, up to the handle's centre.
                if (cx > x0) {
                    drawRoundRect(
                        color = Velo.Text,
                        topLeft = Offset(x0, cy - th / 2f),
                        size = Size(cx - x0, th),
                        cornerRadius = CornerRadius(th / 2f, th / 2f)
                    )
                }
                // The step dots (every 0.05x between the two ends).
                val steps = kotlin.math.round((range.endInclusive - range.start) / FlowPace.STEP).toInt()
                if (steps > 1) {
                    for (i in 1 until steps) {
                        val dx = x0 + (x1 - x0) * (i / steps.toFloat())
                        drawCircle(
                            color = if (dx <= cx) Velo.Bg.copy(alpha = 0.35f) else Velo.Muted2.copy(alpha = 0.4f),
                            radius = 1.1f * density,
                            center = Offset(dx, cy)
                        )
                    }
                }
                // The round 20dp handle: centred on cx, so its left edge is at 0 at 0.50x and
                // its right edge is at the dial's width at 2.00x - never outside the track.
                drawCircle(color = Velo.Text, radius = r, center = Offset(cx, cy))
            }
    )
}

/**
 * A small stage where the move can be watched without leaving the settings page.
 *
 * It runs the app's own numbers: the same rectangles (a bar at the bottom, the stage itself
 * above it), the same curves, and the durations of the pace on the slider - so the shape and
 * the speed a listener sees here are the ones the player will use. A tap plays it once,
 * there and back; while it runs the tap is ignored rather than starting a second copy.
 */
@Composable
private fun FlowPreviewStage(speed: Float) {
    val progress = remember { Animatable(0f) }
    var running by remember { mutableStateOf(false) }
    var run by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current

    // One driver: the first frame, the "다시 보기" key and every move of the slider restart
    // the same run by its token, so two animations can never fight over the thumb.
    LaunchedEffect(run, speed) {
        running = true
        progress.snapTo(0f)
        delay(60)
        // The player's own move, at the pace on the slider: the demo is the move, not a
        // drawn imitation of it (v2.15.24: the 420ms tween on the soft-leave curve).
        val move = androidx.compose.animation.core.tween<Float>(
            durationMillis = WaterFlow.playerFlowMs(speed),
            easing = WaterFlow.PLAYER_FLOW_EASE
        )
        progress.animateTo(1f, move)
        delay(420)
        progress.animateTo(0f, move)
        running = false
    }

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "미리보기",
                style = MaterialTheme.typography.titleMedium,
                color = Velo.Text
            )
            Spacer(Modifier.weight(1f))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(Velo.Surface2)
                    .border(0.8.dp, Velo.Line, CircleShape)
                    .clickable { run += 1 }
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    if (running) "재생 중" else "다시 보기",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Text
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Velo.Surface2)
                .border(0.8.dp, Velo.Line, RoundedCornerShape(16.dp))
                .padding(10.dp)
        ) {
            val widthPx = with(density) { maxWidth.toPx() }
            val heightPx = with(density) { maxHeight.toPx() }
            val t = progress.value
            // The bar the player grows out of, and the page it grows into: the same two
            // rectangles of the real move, at the size this stage has.
            val bar = WfRect.of(0f, heightPx - 46f * density.density, widthPx, 46f * density.density)
            val page = WfRect(0f, 0f, widthPx, heightPx)
            val rect = WaterFlow.lerpRect(bar, page, t)
            val radius = WaterFlow.containerRadiusDp(t).coerceAtLeast(10f)

            Box(
                Modifier
                    .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                    .size(with(density) { rect.width.toDp() }, with(density) { rect.height.toDp() })
                    .clip(RoundedCornerShape(radius.dp))
                    .background(Velo.Surface)
                    .border(0.8.dp, Velo.Line, RoundedCornerShape(radius.dp))
            ) {
                // The cover: the bar's small tile travelling into the page's square.
                val coverT = WaterFlow.coverProgress(t)
                val small = 26f * density.density
                val big = 54f * density.density
                val coverSize = WaterFlow.lerp(small, big, coverT)
                val coverLeft = WaterFlow.lerp(8f * density.density, (rect.width - coverSize) / 2f, coverT)
                val coverTop = WaterFlow.lerp((rect.height - coverSize) / 2f, 10f * density.density, coverT)
                Box(
                    Modifier
                        .offset { IntOffset(coverLeft.roundToInt(), coverTop.roundToInt()) }
                        .size(with(density) { coverSize.toDp() })
                        .clip(RoundedCornerShape(WaterFlow.coverRadiusDp(t).dp))
                        .background(Velo.Text.copy(alpha = 0.9f)),
                    contentAlignment = Alignment.Center
                ) {
                    PlayingBars(color = Velo.Bg, animate = running)
                }
                // The words: the bar's own line fades as the page's take over.
                Column(
                    Modifier
                        .padding(
                            start = with(density) { (8f * density.density + small + 10f * density.density).toDp() },
                            top = with(density) { (rect.height - 34f * density.density).toDp() }
                        )
                        .graphicsLayer { alpha = WaterFlow.miniLayerAlpha(t) }
                ) {
                    Box(
                        Modifier
                            .width(with(density) { (rect.width * 0.42f).toDp() })
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Velo.Text.copy(alpha = 0.85f))
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .width(with(density) { (rect.width * 0.28f).toDp() })
                            .height(5.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Velo.Muted2.copy(alpha = 0.6f))
                    )
                }
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .graphicsLayer { alpha = WaterFlow.fullLayerAlpha(t) }
                        .padding(bottom = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        Modifier
                            .width(with(density) { (rect.width * 0.46f).toDp() })
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Velo.Text.copy(alpha = 0.8f))
                    )
                    Spacer(Modifier.height(7.dp))
                    Box(
                        Modifier.size(22.dp).clip(CircleShape).background(Velo.Text),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(VeloIcons.Play, null, tint = Velo.Bg, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
    }
}

/** A switch that slides, drawn here so the settings rows share one look. */
@Composable
private fun ToggleDot(on: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier
            .width(52.dp)
            .height(30.dp)
            .clip(CircleShape)
            .background(if (on) Velo.Text else Velo.Surface3)
            .clickable(onClick = onToggle)
    ) {
        Box(
            Modifier
                .padding(3.dp)
                .offset(x = if (on) 22.dp else 0.dp)
                .size(24.dp)
                .clip(CircleShape)
                .background(if (on) Velo.Bg else Velo.Muted2)
        )
    }
}
