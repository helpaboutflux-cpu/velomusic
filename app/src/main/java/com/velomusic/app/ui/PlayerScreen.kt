package com.velomusic.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDp
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import com.velomusic.app.net.YouTubeSource
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player

import com.velomusic.app.data.LibraryStore
import com.velomusic.app.data.PlayerStyle
import com.velomusic.app.data.PlaylistBuilder
import com.velomusic.app.data.SettingsStore
import com.velomusic.app.data.Track
import com.velomusic.app.net.Lrc
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.net.Lyrics
import com.velomusic.app.net.LyricsRepository
import com.velomusic.app.net.Radio
import com.velomusic.app.net.Translate
import com.velomusic.app.player.LyricsSync
import com.velomusic.app.player.PlaybackManager
import com.velomusic.app.player.PlayerState
import com.velomusic.app.player.QueuePlan
import com.velomusic.app.player.QueuePolicy
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.ui.theme.VeloNumberStyle
import kotlin.math.roundToInt
import com.velomusic.app.util.formatTime
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.zIndex
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import kotlin.math.cos

private enum class PlayerMode { Cover, Info, Lyrics, Queue, Artist, More, Recommended, Explore }

/**
 * The player's colours.
 *
 * Inside this file every `Velo` is the player's own palette, not the app's: the value comes
 * from [LocalPlayerPalette], which the theme sets to the app's colours and the player
 * replaces with the dark ones when "플레이어만 다크모드" is on. The compiler refuses a read
 * outside a composable, which is exactly the rule this needs - no colour is captured in a
 * background lambda where it could not change with the setting.
 */
private val Velo: PlayerPalette
    @Composable get() = LocalPlayerPalette.current

/**
 * Full-screen player.
 *
 * The cover, the lyrics and (on a tablet) both at once are the same player seen from two
 * sides: seek, transport and the keys under them are drawn by the same composables, so the
 * screens cannot drift apart.
 *
 * The player paints its own opaque canvas before anything else. Switching to the lyrics or
 * the "more" pane therefore never shows the home screen through the player while the panes
 * cross-fade.
 */
@Composable
fun PlayerOverlay(
    open: Boolean,
    onClose: () -> Unit,
    onOpenVideo: () -> Unit,
    onTrackMore: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit = {},
    /** The one sheet behind the "..." key: everything about this song lives in it. */
    onMoreSheet: (Track) -> Unit = onTrackMore,
    /**
     * How far the player has been pulled up, shared with the mini player so an upward drag
     * on the bar grows this screen under the finger instead of firing an open animation
     * after the finger has left.
     */
    expand: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null,
    /**
     * Opens straight onto the queue pane instead of the cover: the tablet's player bar has a
     * queue key of its own, and a key named 대기열 must land on the queue, not one tap later.
     */
    openAtQueue: Boolean = false,
    /**
     * The app's view model, so the player's 아티스트 정보 page can ask for the artist's
     * whole catalogue instead of showing only this device's rows (v2.1.0).
     */
    vm: com.velomusic.app.MainViewModel? = null
) {
    val state by PlaybackManager.state.collectAsStateWithLifecycle()
    val track = state.current
    val context = LocalContext.current
    val library by LibraryStore.get(context).state.collectAsStateWithLifecycle()
    val palette = rememberArtworkPalette(track?.thumbnail)
    val settings = remember { SettingsStore.get(context) }
    val onlyPlayerDark by settings.playerDark.collectAsStateWithLifecycle()
    // v2.15.22: 풀블리드 (default) · 클래식 · 바이닐 - the look of the phone player's cover.
    val playerStyle by settings.playerStyle.collectAsStateWithLifecycle()
    // Light app, dark player: the player's own palette is swapped for this subtree only, so
    // the home behind it during a collapse drag keeps its light page.
    val playerOwnsDark = onlyPlayerDark && !Velo.isDark
    // v2.15.20: the 4B field (the colour under the artwork, the fade's target, the bottom
    // drawer's sheet and the lyrics/queue pages' own background) takes the hue of the playing
    // cover's dominant colour - a light pastel in light mode, a deep dusk tone in dark mode.
    // No cover colour yet: 4B's fixed warm alabaster / charcoal fallback.
    val basePalette = if (playerOwnsDark) PlayerPalette.dark else LocalPlayerPalette.current
    val fieldPair = rememberPlayerField(palette.seed, basePalette.isDark)
    val playerPalette = remember(basePalette, fieldPair.first, fieldPair.second) {
        basePalette.copy(Field = fieldPair.first, FieldSheet = fieldPair.second)
    }

    val animated = expand ?: remember { Animatable(0f) }
    // The listener's own pace for the water flow moves (설정 > 애니메이션 속도).
    val flowSpeed = LocalFlowSpeed.current
    // The screen stays composed until its own spring has landed (opening) or has come all
    // the way back down (closing). Reading the animation's value in composition to decide
    // that used to recompose the whole player every frame of the move, which is what made
    // a slow 0.50x collapse drop frames and occasionally leave half-drawn layers behind.
    var alive by remember { mutableStateOf(open) }
    LaunchedEffect(open, flowSpeed) {
        // v2.15.24: a crisp 420ms tween on cubic-bezier(0.22, 1, 0.36, 1) instead of the old
        // low spring with its near-second tail. The card's shape, its corner, the opaque cover
        // and the dock all run on this one clock; only the stretch still to go is timed, so
        // an interrupted move finishes in the time it had left.
        if (open) {
            alive = true
            animated.animateTo(
                1f,
                tween(
                    durationMillis = WaterFlow.playerFlowMs(flowSpeed, 1f - animated.value),
                    easing = WaterFlow.PLAYER_FLOW_EASE
                )
            )
        } else {
            animated.animateTo(
                0f,
                tween(
                    durationMillis = WaterFlow.playerFlowMs(flowSpeed, animated.value),
                    // v2.15.31: the close runs its own balanced decelerating curve - p = 1 - C(x)
                    // (WaterFlow.closeProgress) stays physically in motion past 40% of the
                    // clock instead of dropping into the hand-over fade for the rest of it.
                    easing = WaterFlow.CLOSE_FLOW_EASE
                )
            )
            // The card is exactly the bar again: a drag or an interrupted close must not
            // leave the player half-grown over the home with the bar hidden (v2.4.0).
            runCatching { animated.snapTo(0f) }
            alive = false
        }
    }
    if (!alive) return

    var mode by remember { mutableStateOf(PlayerMode.Cover) }
    // The page that grows out of the cover: 0 is the player, 1 is a page filling the screen.
    // Its clock lives here; the phone's pages animate it (they know when a page is leaving
    // and must stay composed until the cover has come home).
    val header = remember { Animatable(0f) }
    // The lyrics pane is the one thing that survives a track change: the listener opened
    // it to read words, so the next song's words replace them instead of throwing the
    // player back to the cover. It only resets when the player itself is opened again.
    LaunchedEffect(open) {
        if (open) {
            mode = if (openAtQueue) PlayerMode.Queue else PlayerMode.Cover
            // A page left open when the player closed is not replayed as a flash on the
            // next open: the cover starts at home, every time.
            header.snapTo(0f)
        }
    }
    // Back leaves a sub-pane before it leaves the player: any page returns to the cover,
    // and only the cover closes the player.
    BackHandler(enabled = open || alive) {
        if (mode != PlayerMode.Cover) mode = PlayerMode.Cover else onClose()
    }
    var syncOpen by remember(track?.id) { mutableStateOf(false) }
    // The audio sheet: 음질, 음량 and the engine switches, opened from the cover's badge.
    var audioOpen by remember { mutableStateOf(false) }


    // Everything about the words comes from LyricsSync, which looks them up on every track
    // change even while this screen is closed. Nothing from the previous song survives: the
    // state is keyed by the track id.
    val lyricsState by LyricsSync.state.collectAsStateWithLifecycle()
    val lyrics = lyricsState.lyrics.takeIf { lyricsState.trackId == track?.id }
    val lyricsLoading = lyricsState.loading && lyricsState.trackId == track?.id

    // The clock is handed down as an object, not a number: nothing in this page's own
    // composition reads the position, so a song that is playing no longer recomposes the
    // cover page at the display's rate (v2.14.5). The panes take it from here.
    val playhead = rememberPlayhead(
        state.playing,
        track?.id,
        smooth = mode == PlayerMode.Lyrics || mode == PlayerMode.Cover
    )
    val duration = state.durationMs.takeIf { it > 0 } ?: (track?.durationSec ?: 0L) * 1000
    val userOffset = track?.let { library.lyricOffsets[it.id] ?: 0L } ?: 0L
    val autoOffset = lyrics?.autoOffsetMs ?: 0L
    // The words are nudged by both offsets; the seek line and the clock are not.
    androidx.compose.runtime.SideEffect { playhead.offsetMs = autoOffset + userOffset }

    CompositionLocalProvider(
        LocalPlayerPalette provides playerPalette
    ) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            // The player is a layer of its own: a tap on empty space must never fall
            // through to the list underneath and start another song.
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
    ) {
        val tablet = MagazineSpec.isPlayerSplit(maxWidth.value)
        val density = LocalDensity.current
        val d = density.density
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val hPx = heightPx
        val scope = rememberCoroutineScope()
        // v2.15.29: the cover fold. A downward vertical drag on the cover (4B hero, classic
        // square, vinyl record) drives the very same expand clock `p` under the finger
        // (WaterFlow.dragProgress, clamped 0..1) and on release the pure release rule
        // (WaterFlow.dragReleaseCollapses: past the 0.72 threshold or a downward fling) sends
        // it into the ordinary close tween / back to 1 - one continuous move, no seam.
        // Horizontal or upward moves are never consumed (WaterFlow.isCoverFoldDrag).
        val currentClose by rememberUpdatedState(onClose)
        val currentSpeed by rememberUpdatedState(flowSpeed)
        val dragModifier = Modifier.pointerInput(hPx) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                val startP = animated.value
                var dragging = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        tracker.addPosition(change.uptimeMillis, change.position)
                        if (dragging) {
                            change.consume()
                            val velocityY = tracker.calculateVelocity().y
                            if (WaterFlow.dragReleaseCollapses(animated.value, velocityY)) {
                                currentClose()
                            } else {
                                scope.launch {
                                    animated.animateTo(
                                        1f,
                                        tween(
                                            durationMillis = WaterFlow.playerFlowMs(currentSpeed, 1f - animated.value),
                                            easing = WaterFlow.PLAYER_FLOW_EASE
                                        )
                                    )
                                }
                            }
                        }
                        break
                    }
                    if (change.isConsumed) break
                    val dx = change.position.x - down.position.x
                    val dy = change.position.y - down.position.y
                    tracker.addPosition(change.uptimeMillis, change.position)
                    if (!dragging) {
                        if (dx * dx + dy * dy > slop * slop) {
                            if (WaterFlow.isCoverFoldDrag(dx, dy)) {
                                dragging = true
                                change.consume()
                                val next = WaterFlow.dragProgress(startP, dy, hPx)
                                scope.launch { animated.snapTo(next) }
                            } else break
                        }
                    } else {
                        change.consume()
                        val next = WaterFlow.dragProgress(startP, dy, hPx)
                        scope.launch { animated.snapTo(next) }
                    }
                }
            }
        }

        // ---- The water flow card ----------------------------------------------------
        // The sheet is one card whose rectangle is a lerp between the two real rectangles:
        // the mini player's bar (measured in root pixels by [MiniPlayer] moments before this
        // opened) and the whole screen. Its corner radius melts from the bar's 24dp to the
        // page's square corner, the blurred artwork fills it, and the small cover slides up
        // into the full player's square while its words hand over. Closing is the same path
        // backwards, which is why the home shows through as it shrinks.
        // Every number below that depends on the move is read inside a draw or layout
        // lambda, never here: the player's own page is a heavy tree and must not be
        // recomposed sixty times a second while the sheet grows or shrinks.
        val screen = WfRect(0f, 0f, widthPx, heightPx)
        val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()
        val navBottomPx = WindowInsets.navigationBars.getBottom(density).toFloat()
        // v2.15.18 (4B): the phone player's cover is a full-bleed hero that starts at the very
        // top of the screen (behind the status bar) and runs down to 58% of its height. The
        // same rule lays the page's own hero out (PlayerFullBleed.heroHeightDp), so the flying
        // cover lands on the exact rectangle the page itself draws.
        val heroHeightPx = PlayerFullBleed.heroHeightDp(heightPx / d, navBottomPx / d) * d
        val fullCover = WfRect.of(0f, 0f, widthPx, heroHeightPx)
        val cardFrom = FlowBounds.miniCard
            ?: WaterFlow.fallbackCard(widthPx, heightPx, d, navBottomPx)
        val coverFrom = FlowBounds.miniCover ?: WaterFlow.fallbackCover(cardFrom, d)
        // v2.15.22: each of the three looks has its own landing rectangle for the flying
        // cover - the 4B full-bleed hero, the classic square (v2.15.17's geometry: centred,
        // 36dp under the status bar) or the vinyl record's centre label, measured by the
        // record itself and handed up through [vinylLabel].
        val classicCoverPx = MagazineSpec.coverSize(maxWidth.value, maxHeight.value) * d
        val classicCoverRect = WfRect.of(
            (widthPx - classicCoverPx) / 2f,
            statusTopPx + PlayerStyleSpec.CLASSIC_COVER_TOP_DP * d,
            classicCoverPx,
            classicCoverPx
        )
        var vinylLabel by remember { mutableStateOf<WfRect?>(null) }
        val coverTarget = when (playerStyle) {
            PlayerStyle.Classic -> classicCoverRect
            PlayerStyle.Vinyl -> vinylLabel ?: WfRect.of(
                widthPx * 0.39f,
                heightPx * 0.36f,
                widthPx * 0.22f,
                widthPx * 0.22f
            )
            else -> fullCover
        }

        // One full-screen layout with a moving window on it.
        //
        // The card is a clip, not a box that changes size every frame: the player's own tree
        // is measured once, at the size it will live at, and each frame costs a rounded path
        // and a few offsets. A container whose `size` grew would re-measure the whole player
        // sixty times a second on the way up and down.
        val darkTheme = Velo.isDark
        val cardRimColor = if (darkTheme) Color.White else Color.Black
        val cardRimAlpha = GlassBarStyle.rimAlpha(darkTheme, GlassBarStyle.BORDER_ALPHA)
        Box(
            Modifier
                .fillMaxSize()
                .drawWithContent {
                    val flow = animated.value
                    val card = WaterFlow.lerpRect(cardFrom, screen, flow)
                    val radius = WaterFlow.containerRadiusDp(flow) * d
                    val rounded = Path().apply {
                        addRoundRect(
                            RoundRect(
                                left = card.left,
                                top = card.top,
                                right = card.right,
                                bottom = card.bottom,
                                cornerRadius = CornerRadius(radius, radius)
                            )
                        )
                    }
                    clipPath(rounded) { this@drawWithContent.drawContent() }
                    // v2.15.32: the folding card carries the mini bar's own hairline rim as it
                    // comes home (the same brush, width and strength the bar's `glass` draws),
                    // so the last frames before the hand-over are not a rimless box that
                    // suddenly gains the bar's edge on the swap frame.
                    val rimIn = 1f - WaterFlow.smoothstep(0f, 0.12f, flow)
                    if (rimIn > 0.001f) {
                        val rim = cardRimColor
                        val rimAlpha = cardRimAlpha * WaterFlow.cardAlpha(flow) * rimIn
                        val w = GlassBarStyle.BORDER_WIDTH_DP * d
                        val half = w / 2f
                        drawRoundRect(
                            brush = Brush.verticalGradient(
                                listOf(rim.copy(alpha = rimAlpha), rim.copy(alpha = 0.02f * rimIn)),
                                startY = card.top,
                                endY = card.bottom
                            ),
                            topLeft = Offset(card.left + half, card.top + half),
                            size = Size(
                                (card.width - w).coerceAtLeast(0f),
                                (card.height - w).coerceAtLeast(0f)
                            ),
                            cornerRadius = CornerRadius(
                                (radius - half).coerceAtLeast(0f),
                                (radius - half).coerceAtLeast(0f)
                            ),
                            style = Stroke(width = w)
                        )
                    }
                }
        ) {
            // The bar's own surface, under the glass: the card comes back down as the
            // light mini player it started as, not as a grey sheet that turns white on the
            // last frame (v2.0.2). The colour itself is blended from the player's own base
            // to the app's surface, so a dark player over a light app dissolves instead of
            // cutting on the last frames (v2.6.0).
            val playerBase = if (playerOwnsDark) Color(0xFF0A0A0D) else Velo.Bg
            // Read here (composition): the theme's surface only changes with the theme, while
            // the blend factor lives in the draw phase so no frame of the move recomposes.
            val cardBaseFrom = Velo.Surface
            // v2.15.24: the card's own surface is opaque for the whole move - its alpha only
            // crosses 0 -> 1 in the first 0.04 (WaterFlow.cardAlpha), so the home can never
            // show through the middle of the sheet.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = WaterFlow.cardAlpha(animated.value) }
                    .drawBehind {
                        // Velo.Surface at the bar, the player's own base once it opens.
                        val mix = WaterFlow.playerSurfaceBlend(animated.value)
                        drawRect(
                            Color(
                                red = cardBaseFrom.red + (playerBase.red - cardBaseFrom.red) * mix,
                                green = cardBaseFrom.green + (playerBase.green - cardBaseFrom.green) * mix,
                                blue = cardBaseFrom.blue + (playerBase.blue - cardBaseFrom.blue) * mix,
                                alpha = cardBaseFrom.alpha + (playerBase.alpha - cardBaseFrom.alpha) * mix
                            )
                        )
                    }
            )

            // The album itself is the canvas: the cover, enlarged and heavily blurred, fills
            // the card, and the palette wash on top keeps the words readable. The previous
            // song's colours are gone the moment the track changes. It is the one fixed
            // blurred layer (a baked bitmap, no RenderEffect per frame) and it sits over the
            // opaque base, so its fade-in never exposes anything behind the card.
            // v2.15.27 (Mochy SheetBackdrop): it breathes - zoomed 1.10 at the bar, settling
            // to 1.00 as the sheet lands, and solid by 18% of the open on FastOutSlowIn.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = WaterFlow.backdropAlpha(animated.value)
                        val s = WaterFlow.backdropScale(animated.value)
                        scaleX = s
                        scaleY = s
                    }
            ) {
                AlbumBackdrop(track, palette, playing = state.playing)
            }

            // The frosted glass tint over the blurred field: on from the very first closing
            // frame to the last (the bar's surface is already this glass).
            // v2.15.28: its strength follows WaterFlow.flightFrostAlpha - the mini player's own
            // glass at the bar, a light veil over the blurred album wash during the flight
            // (the full 0.78/0.88 frost turned the whole flying card into a flat dark box,
            // f_15.jpg / f_39.jpg), and the page's own field settling over it from 0.55 on.
            val glassTint = if (playerPalette.isDark) Color(0xFF141418) else Color.White
            val glassTintAlpha = if (playerPalette.isDark) WaterFlow.GLASS_TINT_DARK else WaterFlow.GLASS_TINT_LIGHT
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = WaterFlow.cardAlpha(animated.value) * WaterFlow.glassAlpha(animated.value)
                    }
                    .drawBehind {
                        drawRect(
                            glassTint.copy(
                                alpha = WaterFlow.flightFrostAlpha(animated.value, playerPalette.isDark, glassTintAlpha)
                            )
                        )
                    }
            )

            // The quad that flies: the cover, from the bar's own tile to the full-bleed hero.
            // It is drawn ABOVE the page (below, after the page layer) so that the page's own
            // hero can sit underneath it the whole move and take over at WaterFlow.LANDED.
            // The bar's own words and keys stay under the page too, but they no longer just
            // vanish at 0.10: the morphing cluster (v2.15.27) carries them from the bar's
            // place to the open page's own anchors while they fade, as Mochy's MorphingCover
            // does.
            if (!tablet && track != null) {
                MorphingMiniRow(
                    state = state,
                    track = track,
                    card = cardFrom,
                    coverFrom = coverFrom,
                    coverTo = coverTarget,
                    flow = animated,
                    density = d,
                    style = playerStyle,
                    screen = screen,
                    header = header
                )
            }

            // The player's own page, laid out at the full size and pinned to the screen it
            // belongs to, so every control lands on its final pixel: the card only reveals
            // it, growing underneath it, until at rest the two rectangles are the screen.
            // v2.15.27: the page fades in on Mochy's open-content window (0.25 -> 0.85) and
            // no longer rises - its content is laid out where it lives, and its own opaque
            // field waits until the cover is nearly home (WaterFlow.fieldBackdropAlpha), so
            // the flying card never shows the empty coloured half of f_55.jpg again.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val flow = animated.value
                        alpha = WaterFlow.pageLayerAlpha(flow) * WaterFlow.cardAlpha(flow)
                    }
            ) {

        if (tablet) {
            when (mode) {
                PlayerMode.Cover, PlayerMode.Lyrics -> TabletPlayer(
                    state = state,
                    track = track,
                    palette = palette,
                    favorite = track != null && library.isFavorite(track.id),
                    lyrics = lyrics,
                    lyricsLoading = lyricsLoading,
                    playhead = playhead,
                    autoOffset = autoOffset,
                    userOffset = userOffset,
                    duration = duration,
                    dragModifier = dragModifier,
                    onClose = onClose,
                    onSeek = { PlaybackManager.seekToPosition(it) },
                    onOpenMore = { track?.let(onMoreSheet) },
                    onToggleFavorite = onToggleFavorite,
                    onSeekLine = { start ->
                        // v2.15.9: the tap carries the song whose words were touched; a tap
                        // that lands after the track changed is ignored instead of seeking
                        // the new song (or a loading player) to the old line's time.
                        PlaybackManager.seekToLyric(track?.id, (start - autoOffset - userOffset).coerceAtLeast(0))
                    },
                    onRetry = { LyricsSync.reload() },
                    onOffset = { delta ->
                        track?.let { LibraryStore.get(context).nudgeLyricOffset(it.id, delta) }
                    },
                    onResetOffset = {
                        track?.let { LibraryStore.get(context).setLyricOffset(it.id, 0L) }
                    },
                    onOpenArtist = onOpenArtist,
                    onOpenAudio = { audioOpen = true },
                    mode = mode,
                    onMode = { mode = it }
                )
                PlayerMode.Queue -> QueuePane(
                    state = state,
                    track = track,
                    favorite = track != null && library.isFavorite(track.id),
                    onToggleFavorite = onToggleFavorite,
                    onOpenVideo = onOpenVideo,
                    playhead = playhead,
                    duration = duration,
                    onSeek = { PlaybackManager.seekToPosition(it) },
                    onOpenCover = { mode = PlayerMode.Cover },
                    onOpenLyrics = { mode = PlayerMode.Lyrics },
                    onOpenArtist = onOpenArtist,
                    onTrackMore = onTrackMore
                )
                PlayerMode.More -> PlayerMorePane(
                    state = state,
                    track = track,
                    favorite = track != null && library.isFavorite(track.id),
                    onBack = { mode = PlayerMode.Cover },
                    onRepeat = { PlaybackManager.cycleRepeat() },
                    onShuffle = { PlaybackManager.toggleShuffle() },
                    onRecommendations = { mode = PlayerMode.Recommended },
                    onQueue = { mode = PlayerMode.Queue },
                    onTrackMore = { t -> onTrackMore(t) },
                    onAddToPlaylist = onAddToPlaylist,
                    onDownload = onDownload,
                    onVideo = {
                        val t = track
                        if (t != null && !t.isLocal && QueuePlan.isPlayable(t)) {
                            onOpenVideo()
                            PlaybackManager.setVideoMode(context, true)
                        }
                    }
                )
                // The tablet keeps its own single pane of song facts; the phone's four
                // sections are the phone's, and both read the same song.
                PlayerMode.Explore, PlayerMode.Info, PlayerMode.Artist -> PlayerMorePane(
                    state = state,
                    track = track,
                    favorite = track != null && library.isFavorite(track.id),
                    onBack = { mode = PlayerMode.Cover },
                    onRepeat = { PlaybackManager.cycleRepeat() },
                    onShuffle = { PlaybackManager.toggleShuffle() },
                    onRecommendations = { mode = PlayerMode.Recommended },
                    onQueue = { mode = PlayerMode.Queue },
                    onTrackMore = { t -> onTrackMore(t) },
                    onAddToPlaylist = onAddToPlaylist,
                    onDownload = onDownload,
                    onVideo = {
                        val t = track
                        if (t != null && !t.isLocal && QueuePlan.isPlayable(t)) {
                            onOpenVideo()
                            PlaybackManager.setVideoMode(context, true)
                        }
                    }
                )
                PlayerMode.Recommended -> RecommendedPane(
                    track = track,
                    onBack = { mode = PlayerMode.More },
                    onPlay = { list, index ->
                        PlaybackManager.play(context, list, index, "${track?.title.orEmpty()} 추천", radio = true)
                        mode = PlayerMode.Cover
                    }
                )
            }
        } else {
            // One step apart, in tour order: player, song info, lyrics, queue, artist.
            // The cover flies into the page's header as a page opens.
            val phoneView = when (mode) {
                PlayerMode.Lyrics -> PhoneView.Lyrics
                PlayerMode.Queue -> PhoneView.Queue
                PlayerMode.Artist -> PhoneView.Artist
                PlayerMode.Explore, PlayerMode.Info, PlayerMode.More, PlayerMode.Recommended -> PhoneView.Info
                else -> PhoneView.Player
            }
            val callbacks = remember(track?.id, mode) {
                PhoneCallbacks(
                    onView = { mode = it },
                    onClose = onClose,
                    onToggleFavorite = onToggleFavorite,
                    onOpenArtist = onOpenArtist,
                    onMoreSheet = onMoreSheet,
                    onAddToPlaylist = onAddToPlaylist,
                    onDownload = onDownload,
                    onOpenVideo = onOpenVideo,
                    onChooseSource = { LyricsSync.choose(it) },
                    onChooseAuto = { LyricsSync.chooseAuto() },
                    onTranslateChanged = { },
                    onOffset = { delta ->
                        track?.let { LibraryStore.get(context).nudgeLyricOffset(it.id, delta) }
                    },
                    onResetOffset = {
                        track?.let { LibraryStore.get(context).setLyricOffset(it.id, 0L) }
                    },
                    onRetry = { LyricsSync.reload() },
                    onOpenAudio = { audioOpen = true },
                    onSeek = { PlaybackManager.seekToPosition(it) },
                    onSeekLine = { start ->
                        // v2.15.9: gated on the song these words belong to and on the player
                        // being READY on it; a tap while loading is queued, never a blind seek.
                        PlaybackManager.seekToLyric(track?.id, (start - autoOffset - userOffset).coerceAtLeast(0))
                    }
                )
            }
            PhonePlayer(
                view = phoneView,
                header = header,
                flow = animated,
                coverFrom = coverFrom,
                coverTo = coverTarget,
                callbacks = callbacks,
                vm = vm,
                state = state,
                track = track,
                favorite = track != null && library.isFavorite(track.id),
                lyrics = lyrics,
                lyricsLoading = lyricsLoading,
                sources = lyricsState.trackId?.let { LyricsRepository.sources(it) }.orEmpty(),
                lockedSource = lyricsState.lockedSource,
                playhead = playhead,
                duration = duration,
                autoOffset = autoOffset,
                userOffset = userOffset,
                style = playerStyle,
                dragModifier = dragModifier,
                classicCoverDp = (classicCoverPx / d).dp,
                onVinylLabel = { vinylLabel = it }
            )
        }
            // the player's own page, revealed by the card growing underneath it
            }

            // v2.15.32: the folded mini bar's own play / next keys ride the card for the whole
            // move (the bar's exact geometry inside the card's rectangle), cross-fading with
            // the page's transport keys - no keyless stretch and no keys popping in at the end.
            if (!tablet && track != null) {
                MorphingBarKeys(
                    state = state,
                    card = cardFrom,
                    screen = screen,
                    flow = animated,
                    density = d,
                    header = header
                )
            }

            // v2.15.18 (4B): the cover flies ABOVE the page, from the bar's own tile to the
            // full-bleed hero. The page draws its own hero underneath the whole move, and the
            // flying cover steps aside at WaterFlow.LANDED, where the rectangle and the
            // artwork are the same picture - so the swap cannot be seen.
            if (!tablet && track != null) {
                FlyingCover(
                    track = track,
                    flow = animated,
                    // The bar's thumbnail, at the rectangle it really occupies: the bar
                    // measures its cover with `onGloballyPositioned` for exactly this hand-
                    // over (v2.9.1), and since v2.15.25 only while the dock is at rest.
                    miniCover = coverFrom,
                    fullCover = coverTarget,
                    density = d,
                    field = Velo.Field,
                    style = playerStyle
                )
            }

            // v2.15.29: the 4B header is back in the page layer (PhonePlayer), under the
            // flying cover, as it was before v2.15.28 - the listener: "열때 로고 애니메이션이
            // 이상해 이전으로 되돌리고". The soft top scrim curve (topScrimAlpha) stays.
        }

        if (audioOpen) {
            PlayerAudioSheet(onDismiss = { audioOpen = false })
        }

        // The first opening of the player teaches its one gesture: the pill under the keys
        // slides sideways, and a tap on it goes the same way. It plays once in the app's
        // life, and the card's own key or its four quiet seconds end it.
        var tour by remember { mutableStateOf(false) }
        LaunchedEffect(open, alive) {
            if (!open) return@LaunchedEffect
            if (settings.tutorialSeen) return@LaunchedEffect
            delay(1_150)
            tour = true
            delay(4_400)
            tour = false
            settings.tutorialSeen = true
        }
        androidx.compose.animation.AnimatedVisibility(
            visible = tour,
            enter = fadeIn(tween(320)) + slideInVertically(tween(380, easing = FastOutSlowInEasing)) { it / 3 },
            exit = fadeOut(tween(300)) + slideOutVertically(tween(320)) { it / 3 },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 132.dp)
                .padding(horizontal = 24.dp)
        ) {
            PlayerPillTutorial(
                art = Thumbs.highRes(track?.thumbnail),
                onDone = {
                    tour = false
                    settings.tutorialSeen = true
                }
            )
        }
    }
    }
}

/**
 * The one-time card that shows the bottom pill's two gestures.
 *
 * It sits on the song's own picture, blurred behind it and veiled so the words stay legible
 * - the flat chip it used to be read as a second panel over the player rather than a note
 * on it, and on a light cover its quiet grey text disappeared (v2.1.0).
 */
@Composable
private fun PlayerPillTutorial(art: String?, onDone: () -> Unit) {
    val slide = remember { Animatable(0f) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        while (true) {
            slide.snapTo(0f)
            slide.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
            delay(260)
            slide.animateTo(0f, tween(760, easing = FastOutSlowInEasing))
            delay(320)
        }
    }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier
            .clip(shape)
            .clickable(onClick = onDone)
    ) {
        // The blurred picture under the words: the same artwork the player is painted
        // with, enlarged so no edge of it ever shows inside the card.
        if (!art.isNullOrBlank()) {
            AsyncImage(
                model = rememberImageRequest(art, 220),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        scaleX = 1.35f
                        scaleY = 1.35f
                    }
                    .blur(30.dp)
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(Velo.PlayerPanel)
        )
        Column(
            Modifier
                .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.12f), shape)
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
        Text(
            "옆으로 밀면 다음 화면",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.PlayerInk,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(3.dp))
        Text(
            "가사 · 다음 재생 · 아티스트로 넘어갑니다. 아래 알약을 눌러도 같은 곳으로 갑니다.",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.PlayerInk.copy(alpha = 0.66f),
            maxLines = 2
        )
        Spacer(Modifier.height(12.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(CircleShape)
                .background(Velo.PlayerInk.copy(alpha = 0.07f))
        ) {
            // The thumb: a finger-sized dot that slides the width of the pill and back.
            Box(
                Modifier
                    .align(Alignment.CenterStart)
                    .padding(horizontal = 6.dp)
                    .graphicsLayer {
                        translationX = slide.value * (size.width * 0.62f)
                    }
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Velo.PlayerInk.copy(alpha = 0.85f))
            )
            Text(
                "밀기",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.PlayerInk.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 14.dp)
            )
        }
        }
    }
}

// ---------------------------------------------------------------------------
// Backgrounds and colours
// ---------------------------------------------------------------------------

/**
 * A soft field of the artwork's colour over the theme's canvas, never a translucent sheet.
 *
 * With the moving cover on (the default, and a switch in the settings), the artwork is not
 * a still wash: it drifts and breathes slowly, a second copy of it sits behind at a
 * different speed, and a band of light crosses the field now and then - the Spotify Canvas
 * feel, made from the cover the app already has rather than a separate clip per song.
 */
@Composable
private fun AlbumBackdrop(track: Track?, palette: ArtworkPalette, playing: Boolean = true) {
    val base = Velo.Bg
    // The sharpest still the server has, not the small one a list row may carry: the
    // backdrop is drawn at full screen width, so a 480px still showed as a soft blur that
    // sharpened a second later. One url, one cache key, sharp from the first frame.
    val art = remember(track?.thumbnail) { Thumbs.highRes(track?.thumbnail) }
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val moving by settings.canvasMotion.collectAsStateWithLifecycle()

    // v2.15.8: the field only drifts while the song is playing AND this screen is in front.
    // The three infinite transitions used to tick at the display's rate whenever the player
    // was open - paused, or in the background - keeping the GPU awake for a still picture.
    // The phases are accumulated from frame time, so a pause holds the picture where it was
    // instead of snapping it back when the song resumes.
    val screenActive = rememberScreenActive()
    val animate = playing && moving && screenActive
    val drift = remember { androidx.compose.runtime.mutableFloatStateOf(0.42f) }
    val breathe = remember { androidx.compose.runtime.mutableFloatStateOf(0.5f) }
    val slow = remember { androidx.compose.runtime.mutableFloatStateOf(0.30f) }
    LaunchedEffect(animate) {
        if (!animate) return@LaunchedEffect
        var last = withFrameNanos { it }
        var direction = 1f
        while (true) {
            withFrameNanos { now ->
                val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
                last = now
                drift.floatValue = (drift.floatValue + dt / 24f) % 1f
                breathe.floatValue += direction * dt / 9f
                if (breathe.floatValue >= 1f) {
                    breathe.floatValue = 1f
                    direction = -1f
                } else if (breathe.floatValue <= 0f) {
                    breathe.floatValue = 0f
                    direction = 1f
                }
                slow.floatValue = (slow.floatValue + dt / 38f) % 1f
            }
        }
    }
    // The blurred layers below are two full screens of 64dp/48dp blur, and the GPU re-blurs
    // a layer every time that layer changes - so a drift animated at the display's rate was
    // a full-screen blur per frame, for the whole time the player was open. That is the
    // frame drop the listener felt on opening it ("플레이어 열때 프레임 드랍", 2026-12-11).
    // The field drifts over 24, 9 and 38 seconds: stepping it about twice a second is
    // invisible on a blurred picture and takes the blur from 120 times a second to two
    // (v2.14.4). The motion itself is unchanged - only the number of pictures it is drawn in.
    val driftStep by remember {
        androidx.compose.runtime.derivedStateOf { (drift.floatValue * 40f).roundToInt() / 40f }
    }
    val breatheStep by remember {
        androidx.compose.runtime.derivedStateOf { (breathe.floatValue * 32f).roundToInt() / 32f }
    }
    val slowStep by remember {
        androidx.compose.runtime.derivedStateOf { (slow.floatValue * 24f).roundToInt() / 24f }
    }

    Box(Modifier.fillMaxSize().background(base)) {
        if (art != null) {
            // The wash is baked once per song (BackdropArt), not blurred by the GPU on
            // every frame the field moves: two full-screen render-effect blurs were the
            // heaviest thing the player drew, and they were redrawn whenever the drift
            // stepped (v2.14.5).
            //
            // v2.15.1: the producer is keyed by the artwork, and Compose REMEMBERS its state
            // across that key. It used to see the previous song's bitmap (non-null), skip
            // `if (value == null)`, and never load the new picture - which is why the
            // backdrop stayed on the song before it when the next one started. The producer
            // now always resolves this artwork, and the two pictures cross-fade so a change
            // of cover dissolves instead of cutting.
            val wash by androidx.compose.runtime.produceState<androidx.compose.ui.graphics.ImageBitmap?>(
                initialValue = BackdropArt.cached(art),
                art
            ) {
                value = BackdropArt.cached(art) ?: BackdropArt.get(context, art)
            }
            androidx.compose.animation.Crossfade(
                targetState = wash,
                animationSpec = tween(620, easing = androidx.compose.animation.core.FastOutSlowInEasing),
                label = "backdropWash"
            ) { bitmap ->
                if (bitmap == null) return@Crossfade
                // The far layer: the same cover, larger and slower, so the field has depth.
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val t = if (moving) slowStep else 0f
                            scaleX = 1.75f + 0.10f * t
                            scaleY = 1.75f + 0.10f * t
                            rotationZ = -6f + 12f * t
                            alpha = 0.42f
                            translationX = -size.width * 0.04f * t
                        }
                )
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val angle = driftStep * 2f * Math.PI.toFloat()
                            val t = if (moving) 1f else 0f
                            translationX = (kotlin.math.sin(angle) * size.width * 0.035f) * t
                            translationY = (kotlin.math.cos(angle * 0.7f) * size.height * 0.02f) * t
                            // Enlarged so the blurred edges never show the cover's border; it
                            // breathes a little so the field is never frozen.
                            val grow = 1.28f + 0.05f * breatheStep * t
                            scaleX = grow
                            scaleY = grow
                        }
                )
            }
        }
        // The song's own moving picture, when it has one: a kept Canvas loop first, then -
        // if the listener kept the switch on - the official music video, muted and looping.
        // It lives inside the square cover now (v2.11.0), not over the whole field: the
        // listener asked for the motion to fill the artwork, cropped, with the field behind
        // it left as the blurred cover it was.
        // A band of light that crosses the field, the way a Canvas clip catches the light.
        if (art != null && moving) {
            val sweep = (driftStep + 0.35f) % 1f
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.Transparent,
                            palette.accent.copy(alpha = 0.16f),
                            Color.Transparent
                        ),
                        start = Offset(size.width * (sweep - 0.35f), 0f),
                        end = Offset(size.width * (sweep + 0.35f), size.height)
                    )
                )
            }
        }
        // The cover's own colours, animated with the palette, keep the mood moving from
        // song to song. They are laid over the blurred artwork as a *translucent* wash:
        // an opaque tint (which this used to be) simply painted the blurred cover away,
        // which is why the player looked flat instead of like frosted artwork.
        val tintTop by androidx.compose.animation.animateColorAsState(
            targetValue = lerp(base, palette.top, if (Velo.isDark) 0.38f else 0.26f),
            animationSpec = tween(900, easing = FastOutSlowInEasing),
            label = "tintTop"
        )
        val tintMid by androidx.compose.animation.animateColorAsState(
            targetValue = lerp(base, palette.mid, if (Velo.isDark) 0.30f else 0.20f),
            animationSpec = tween(900, easing = FastOutSlowInEasing),
            label = "tintMid"
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to tintTop.copy(alpha = if (Velo.isDark) 0.44f else 0.30f),
                        0.42f to tintMid.copy(alpha = if (Velo.isDark) 0.30f else 0.20f),
                        1f to base.copy(alpha = if (Velo.isDark) 0.58f else 0.46f)
                    )
                )
        )
        // No second scrim over the artwork. The old one darkened the lower half through a
        // separate rectangle whose edge could be seen against the field, and combined with
        // the cover's mirror it made the hard box behind the title and the controls. The
        // animated palette wash above already carries the contrast from top to bottom.
    }
}

/** The thin bar the player opens and closes with. */
@Composable
private fun PlayerHandle(dragModifier: Modifier) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(26.dp)
            .then(dragModifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .width(42.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(Velo.PlayerInk.copy(alpha = 0.22f))
        )
    }
}

// ---------------------------------------------------------------------------
// The cover page
// ---------------------------------------------------------------------------

@Composable
private fun CoverPane(
    dragModifier: Modifier,
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    playhead: Playhead,
    duration: Long,
    onSeek: (Long) -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenQueue: () -> Unit,
    onOpenMore: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenAudio: (() -> Unit)? = null,
    /** 0 while the mini player's cover is the one on screen, 1 once the sheet has landed. */
    coverAlpha: Float = 1f
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val cover = MagazineSpec.coverSize(maxWidth.value, maxHeight.value).dp
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp)
        ) {
            PlayerHandle(dragModifier)
            Spacer(Modifier.height(10.dp))
            PlayerCoverArt(
                track,
                cover,
                dragModifier,
                Modifier.align(Alignment.CenterHorizontally),
                opacity = coverAlpha,
                playing = state.playing
            )
            Spacer(Modifier.height(22.dp))
            PlayerTitleRow(track, favorite, onOpenMore, onToggleFavorite, onOpenArtist, onOpenAudio)
            Spacer(Modifier.height(18.dp))
            PlayerSeek(playhead, duration, onSeek, playing = state.playing)
            Spacer(Modifier.height(16.dp))
            PlayerTransport(state, track)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                BottomKey(VeloIcons.Lyrics, "가사", Modifier.weight(1f), onClick = onOpenLyrics)
                BottomKey(VeloIcons.Queue, "대기열", Modifier.weight(1f), onClick = onOpenQueue)
            }
        }

        if (state.error != null || state.notice != null) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(top = 58.dp, start = 16.dp, end = 16.dp)
            ) {
                NoticeBar(state.error ?: state.notice ?: "") {
                    if (state.error != null) PlaybackManager.clearError() else PlaybackManager.clearNotice()
                }
            }
        }
    }
}

/** The square cover: flat, with the hairline edge the rest of the app uses. */
@Composable
private fun PlayerCoverArt(
    track: Track?,
    size: Dp,
    dragModifier: Modifier = Modifier,
    outer: Modifier = Modifier,
    opacity: Float = 1f,
    playing: Boolean = true
) {
    val shape = RoundedCornerShape(MagazineSpec.COVER_RADIUS_DP.dp)
    // A paused song settles: the square shrinks a little and comes back to its size the
    // moment the music does (v2.0.1). The same number the phone's flying cover uses.
    val settle by animateFloatAsState(
        targetValue = if (playing) 1f else MorphSpec.PAUSE_SCALE,
        animationSpec = tween(420, easing = FastOutSlowInEasing),
        label = "coverSettle"
    )
    Box(
        outer
            .size(size)
            .graphicsLayer {
                alpha = opacity
                scaleX = settle
                scaleY = settle
            }
            // A soft shadow under the cover, so it sits on the page instead of being
            // pasted onto it (v2.6.0). Drawn outside the clip, in the theme's own colours,
            // so light does not get a grey box and dark does not get a hole.
            .shadow(
                elevation = 22.dp,
                shape = shape,
                clip = false,
                ambientColor = if (Velo.isDark) Color.Black.copy(alpha = 0.55f)
                else Color(0xFF2A2438).copy(alpha = 0.16f),
                spotColor = if (Velo.isDark) Color.Black.copy(alpha = 0.65f)
                else Color(0xFF2A2438).copy(alpha = 0.22f)
            )
            .clip(shape)
            .then(dragModifier)
    ) {
        // A song change is a fade, not a cut: the outgoing cover stays under the new one
        // while the new one settles from a touch large, so the square the eye is resting on
        // never blinks. The first cover of a session simply appears.
        val shown = remember { mutableStateOf(track?.thumbnail) }
        val leaving = remember { mutableStateOf<String?>(null) }
        val fade = remember { Animatable(1f) }
        LaunchedEffect(track?.thumbnail) {
            if (shown.value != track?.thumbnail) {
                leaving.value = shown.value
                shown.value = track?.thumbnail
                fade.snapTo(0f)
                fade.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
                leaving.value = null
            }
        }
        leaving.value?.let { old ->
            ArtImage(
                old,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = 1f - fade.value
                        scaleX = 1f - 0.03f * fade.value
                        scaleY = 1f - 0.03f * fade.value
                    },
                corner = MagazineSpec.COVER_RADIUS_DP.dp,
                iconSize = 52.dp
            )
        }
        ArtImage(
            shown.value,
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = if (leaving.value == null) 1f else 0.25f + 0.75f * fade.value
                    val grow = 0.955f + 0.045f * fade.value
                    scaleX = grow
                    scaleY = grow
                },
            corner = MagazineSpec.COVER_RADIUS_DP.dp,
            iconSize = 52.dp
        )
        // The song's moving picture fills the cover itself (v2.11.0): cropped to the square,
        // at full strength, over the still artwork it replaces. A slow network simply leaves
        // the cover as it was until the first frame is ready.
        CanvasVideoLoop(
            track = track,
            playing = playing,
            dim = 1f,
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
private fun PlayerTitleRow(
    track: Track?,
    favorite: Boolean,
    onOpenMore: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenAudio: (() -> Unit)? = null
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(
                track?.title ?: "재생할 곡을 골라 주세요",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = 25.sp,
                    lineHeight = 31.sp,
                    letterSpacing = (-0.5).sp
                ),
                color = Velo.PlayerInk,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(3.dp))
            val artist = track?.artist.orEmpty()
            Text(
                artist.ifBlank { "VeloMusic" },
                style = MaterialTheme.typography.bodyLarge.copy(
                    fontSize = 14.sp
                ),
                color = Velo.PlayerInk.copy(alpha = if (artist.isNotBlank()) 0.78f else 0.56f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = artist.isNotBlank()) { onOpenArtist(artist) }
            )
        }
        Spacer(Modifier.width(10.dp))
        LikeButton(favorite) { track?.let(onToggleFavorite) }
        Spacer(Modifier.width(8.dp))
        RoundGlassButton(
            icon = VeloIcons.More,
            label = "더보기",
            onClick = onOpenMore,
            fill = Velo.PlayerControl
        )
    }
}

@Composable
private fun LikeButton(favorite: Boolean, onClick: () -> Unit) {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(CircleShape)
            .background(Velo.PlayerControl)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.14f), CircleShape)
            .clickable {
                onClick()
                scope.launch {
                    scale.snapTo(0.78f)
                    scale.animateTo(1f, spring(dampingRatio = 0.34f, stiffness = 520f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
            contentDescription = "좋아요",
            tint = if (favorite) Color(0xFFE0577C) else Velo.PlayerInk,
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun RoundGlassButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    fill: Color = Velo.PlayerControl,
    tint: Color = Velo.PlayerInk,
    size: Dp = 40.dp,
    iconSize: Dp = 19.dp,
    /** The touch target around the circle: at least 48dp on the keys of the page header (v2.15.19). */
    hitSize: Dp = size,
    modifier: Modifier = Modifier
) {
    // Velo UI tap motion (v2.15.4): the heart bounces and fills on the tap, other glyphs pop.
    val tap = rememberTapTrigger()
    Box(
        modifier
            .size(hitSize)
            .clip(CircleShape)
            .clickable {
                tap.tap()
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(size)
                .clip(CircleShape)
                .background(fill)
                .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.14f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            VeloIconGlyph(
                icon = icon,
                tint = tint,
                trigger = tap.count,
                size = iconSize,
                contentDescription = label
            )
        }
    }
}

/** The thin seek line of the 4B reference, with the elapsed time left and the total right. */
@Composable
private fun PlayerSeek(
    playhead: Playhead,
    duration: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    playing: Boolean = true
) {
    Column(modifier.fillMaxWidth()) {
        // The reference's capsule bar: no knob, 6dp that swells to 12dp under a finger, a
        // small dot with a faint breath at the played edge (Mochy Music's default track).
        MochySeekBar(
            position = { playhead.ms },
            duration = duration,
            onSeek = onSeek,
            activeColor = Velo.PlayerInk,
            inactiveColor = Velo.PlayerInk.copy(alpha = 0.16f),
            playing = playing
        )
        Spacer(Modifier.height(4.dp))
        // The clock is a whole-second reader: a running song rewrites these two words once
        // a second, not sixty times (v2.14.5). 4B prints the total time, not the remainder.
        Row(Modifier.fillMaxWidth()) {
            Text(
                formatTime(playhead.second),
                style = MaterialTheme.typography.labelMedium,
                color = Velo.PlayerInk.copy(alpha = 0.55f)
            )
            Spacer(Modifier.weight(1f))
            Text(
                formatTime(duration),
                style = MaterialTheme.typography.labelMedium,
                color = Velo.PlayerInk.copy(alpha = 0.55f)
            )
        }
    }
}

/**
 * The 4B control row (v2.15.18): shuffle, previous, the solid round play/pause key, next
 * and repeat - spread across the width on the same line, as the chosen design draws them.
 */
@Composable
private fun PlayerTransport(
    state: PlayerState,
    track: Track?
) {
    val context = LocalContext.current
    // v2.15.30: the open page's own transport keys never move and are never gated early.
    // The listener: "애니메이션에서 일단 컨트롤 버튼은 굳이 움직이지 않아도 돼". All five keys
    // (shuffle, previous, play, next, repeat) are laid out where they live and fade out in
    // place with the page layer (pageLayerAlpha) on a close, and in place on an open - the
    // mini player's own play / next keys fade in later at the bar (1 - cardAlpha, p < 0.04).
    Row(
        Modifier
            .fillMaxWidth()
            .height(PlayerFullBleed.PLAY_DP.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        SideTransportKey(
            icon = VeloIcons.Shuffle,
            label = if (state.shuffle) "셔플 끄기" else "셔플",
            active = state.shuffle,
            iconSize = 23.dp
        ) { PlaybackManager.toggleShuffle() }
        SideTransportKey(
            icon = VeloIcons.PreviousFill,
            label = "이전 곡",
            iconSize = PlayerFullBleed.SKIP_ICON_DP.dp
        ) { PlaybackManager.previous() }
        TransportKey(
            size = PlayerFullBleed.PLAY_DP.dp,
            icon = if (state.playing) VeloIcons.Pause else VeloIcons.Play,
            label = if (state.playing) "일시정지" else "재생",
            iconSize = PlayerFullBleed.PLAY_ICON_DP.dp,
            pulse = 1f,
            // v2.15.27: the open page's play key still reports its own rectangle for the
            // geometry report; v2.15.30: it no longer hands over to a moving carrier key.
            modifier = Modifier.onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                MorphBounds.fullPlay = WfRect(b.left, b.top, b.right, b.bottom)
            }
        ) { if (track != null) PlaybackManager.playPause(context) }
        SideTransportKey(
            icon = VeloIcons.NextFill,
            label = "다음 곡",
            iconSize = PlayerFullBleed.SKIP_ICON_DP.dp,
            modifier = Modifier.onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                MorphBounds.fullNext = WfRect(b.left, b.top, b.right, b.bottom)
            }
        ) { PlaybackManager.next() }
        SideTransportKey(
            icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) VeloIcons.RepeatOne else VeloIcons.Repeat,
            label = "반복",
            active = state.repeatMode != Player.REPEAT_MODE_OFF,
            iconSize = 23.dp
        ) { PlaybackManager.cycleRepeat() }
    }
}

/**
 * One plain transport key of the 4B row (shuffle, previous, next, repeat): a thin glyph in
 * the field's own ink with no glass chip behind it, a press settle under the finger, and a
 * small dot under the glyph while its mode is on (shuffle, repeat).
 */
@Composable
private fun SideTransportKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    iconSize: Dp = PlayerFullBleed.SIDE_ICON_DP.dp,
    active: Boolean = false,
    modifier: Modifier = Modifier,
    onTap: () -> Unit
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val tap = rememberTapTrigger()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.86f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 900f),
        label = "sideKeyPress"
    )
    Box(
        modifier
            .size(PlayerFullBleed.SIDE_KEY_DP.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .clickable(interactionSource = interaction, indication = null) {
                tap.tap()
                onTap()
            },
        contentAlignment = Alignment.Center
    ) {
        VeloTapPopIcon(
            icon,
            tint = Velo.PlayerInk.copy(alpha = if (active) 1f else 0.84f),
            trigger = tap.count,
            modifier = Modifier.size(iconSize),
            contentDescription = label
        )
        if (active) {
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 1.dp)
                    .size(PlayerFullBleed.ACTIVE_DOT_DP.dp)
                    .clip(CircleShape)
                    .background(Velo.PlayerInk)
            )
        }
    }
}

/**
 * The solid round play/pause key of 4B (v2.15.18): a filled disc - #18181B with a white
 * glyph in light, white with a dark glyph in dark - that sinks under the finger, springs
 * back, lets a soft ring out as it is released and folds the play triangle into the pause
 * bars on the tap itself (Velo UI play/pause morph, v2.15.4).
 */
@Composable
private fun TransportKey(
    size: Dp,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    iconSize: Dp,
    /** 0 for no ring; the strength of the release ring for the play key. */
    pulse: Float = 0f,
    modifier: Modifier = Modifier,
    onTap: () -> Unit = {}
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val ring = memoryRing()
    val glyphTap = rememberTapTrigger()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = spring(dampingRatio = 0.42f, stiffness = 900f),
        label = "keyPress"
    )
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            },
        contentAlignment = Alignment.Center
    ) {
        if (pulse > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val t = ring.value
                        if (t <= 0f) return@graphicsLayer
                        val grow = 1f + 0.55f * t
                        scaleX = grow
                        scaleY = grow
                        alpha = (1f - t) * 0.5f * pulse
                    }
                    .clip(CircleShape)
                    .border(1.4.dp, Velo.PlayFill.copy(alpha = if (Velo.isDark) 0.7f else 0.3f), CircleShape)
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(Velo.PlayFill)
                .clickable(
                    interactionSource = interaction,
                    indication = null
                ) {
                    if (pulse > 0f) ring.launchPulse()
                    glyphTap.tap()
                    onTap()
                },
            contentAlignment = Alignment.Center
        ) {
            if (icon === VeloIcons.Play || icon === VeloIcons.Pause) {
                VeloMotionIcon(
                    kind = VeloMotionKind.PlayPause,
                    tint = Velo.OnPlay,
                    size = iconSize,
                    trigger = glyphTap.count,
                    active = icon === VeloIcons.Pause,
                    contentDescription = label
                )
            } else {
                Icon(
                    icon,
                    contentDescription = label,
                    tint = Velo.OnPlay,
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}

/**
 * The release ring's clock: 0 at rest, one quick outward breath per tap.
 *
 * The animation runs in the composition's own `LaunchedEffect`, never in a scope of the
 * clock's making. A plain `CoroutineScope(Dispatchers.Main)` has no `MonotonicFrameClock`,
 * so `Animatable.animateTo` inside one throws `IllegalStateException: A MonotonicFrameClock
 * is not available in this CoroutineContext` - which is exactly what closed the app the
 * moment a transport key was pressed (v2.8.0). A compose effect is launched with the
 * Recomposer's context, which carries the frame clock, so the pulse simply plays.
 */
private class RingClock {
    val anim = androidx.compose.animation.core.Animatable(0f)
    val value: Float get() = anim.value
    /** Bumped per tap: the effect keyed on it restarts the pulse from the top. */
    var tap by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun launchPulse() {
        tap += 1
    }
}

@Composable
private fun memoryRing(): RingClock {
    val clock = remember { RingClock() }
    androidx.compose.runtime.LaunchedEffect(clock.tap) {
        if (clock.tap <= 0) return@LaunchedEffect
        // A tap after another still starts a fresh pulse: this effect is cancelled and
        // relaunched on the next token, so two pulses can never fight over the value.
        clock.anim.snapTo(0f)
        clock.anim.animateTo(1f, tween(360, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        clock.anim.snapTo(0f)
    }
    return clock
}

/** The key under the player: an icon with its word, no heavy pill. */
@Composable
private fun BottomKey(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit
) {
    Box(
        modifier
            .clip(CircleShape)
            .background(if (active) Velo.PlayerInk.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = label,
            tint = Velo.PlayerInk.copy(alpha = if (active) 1f else 0.66f),
            modifier = Modifier.size(23.dp)
        )
    }
}

// ---------------------------------------------------------------------------
// Tablet: cover and lyrics side by side
// ---------------------------------------------------------------------------

@Composable
private fun TabletPlayer(
    state: PlayerState,
    track: Track?,
    palette: ArtworkPalette,
    favorite: Boolean,
    lyrics: Lyrics?,
    lyricsLoading: Boolean,
    playhead: Playhead,
    autoOffset: Long,
    userOffset: Long,
    duration: Long,
    dragModifier: Modifier,
    onClose: () -> Unit,
    onSeek: (Long) -> Unit,
    onOpenMore: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onSeekLine: (Long) -> Unit,
    onRetry: () -> Unit,
    onOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    onOpenAudio: (() -> Unit)? = null,
    /** Which of the tablet's three panes is on screen, and how a swipe changes it (v2.7.0). */
    mode: PlayerMode = PlayerMode.Cover,
    onMode: (PlayerMode) -> Unit = {}
) {
    BoxWithConstraints(Modifier.fillMaxSize().background(Velo.Field)) {
        val portrait = maxWidth < maxHeight
        val playerContext = LocalContext.current
        val settings = remember { SettingsStore.get(playerContext) }
        var tabletTranslate by remember(track?.id) { mutableStateOf(settings.autoTranslateLyrics) }
        LaunchedEffect(track?.id) { tabletTranslate = settings.autoTranslateLyrics }
        // A swipe across the tablet's player moves between the cover, the lyrics and the
        // queue, the same way the phone's pages move; the keys at the foot still work.
        val tabletSwipe = Modifier.pointerInput(mode) {
            var dx = 0f
            detectHorizontalDragGestures(
                onDragStart = { dx = 0f },
                onHorizontalDrag = { _, amount -> dx += amount },
                onDragEnd = {
                    val step = when {
                        dx <= -70f -> 1
                        dx >= 70f -> -1
                        else -> 0
                    }
                    if (step != 0) {
                        val ring = listOf(PlayerMode.Cover, PlayerMode.Lyrics, PlayerMode.Queue)
                        val at = ring.indexOf(mode).coerceAtLeast(0)
                        onMode(ring[(at + step + ring.size) % ring.size])
                    }
                }
            )
        }
        Row(Modifier.fillMaxSize().then(tabletSwipe)) {
            // Left: the 4B cover over the warm field - a full-bleed hero at the top of the
            // pane, the title under it and the controls at the foot (v2.15.18). The hero
            // fills the pane's width and crops from its centre (ContentScale.Crop), so a
            // landscape tablet gets a wide crop and a portrait one a tall crop - the
            // artwork keeps its natural proportions in either.
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val paneH = maxHeight
                val heroH = (paneH * 0.52f).coerceAtLeast(200.dp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(heroH)
                        .clipToBounds()
                ) {
                    FullBleedHero(track = track, playing = state.playing, modifier = Modifier.fillMaxSize())
                }
                // The way home, over the artwork and under the status bar.
                Box(Modifier.statusBarsPadding().padding(start = 12.dp, top = 4.dp)) {
                    // v2.15.19: the key sits on the field-veiled wash, so it wears the field's ink.
                    val ink = Velo.PlayerInk
                    val tap = rememberTapTrigger()
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Velo.PlayerInk.copy(alpha = 0.10f))
                            .clickable {
                                tap.tap()
                                onClose()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        VeloTapPopIcon(
                            VeloIcons.ChevronDown,
                            tint = ink,
                            trigger = tap.count,
                            modifier = Modifier.size(22.dp),
                            contentDescription = "닫기"
                        )
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = heroH + PlayerFullBleed.TITLE_GAP_DP.dp, start = 28.dp, end = 22.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            Player4BTitleRow(
                                track = track,
                                favorite = favorite,
                                onToggleFavorite = onToggleFavorite,
                                onOpenArtist = onOpenArtist
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        onOpenAudio?.let { open ->
                            // The audio sheet (음질 · 음량) keeps a key of its own on the tablet.
                            RoundGlassButton(
                                icon = VeloIcons.Volume,
                                label = "음질 설정",
                                onClick = open,
                                fill = Velo.PlayerControl
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        RoundGlassButton(
                            icon = VeloIcons.More,
                            label = "더보기",
                            onClick = onOpenMore,
                            fill = Velo.PlayerControl
                        )
                    }
                }
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 28.dp, end = 22.dp, bottom = 16.dp)
                ) {
                    PlayerSeek(playhead, duration, onSeek, playing = state.playing)
                    Spacer(Modifier.height(12.dp))
                    PlayerTransport(state, track)
                }
            }

            // Right: the live lyrics and the translation switch, over the same field.
            Column(
                Modifier
                    .weight(if (portrait) 1.05f else 1f)
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 8.dp, end = 26.dp, top = 14.dp, bottom = 18.dp)
            ) {
                LyricsInfoStrip(
                    source = lyrics?.source,
                    translateOn = tabletTranslate,
                    onTranslate = {
                        tabletTranslate = it
                        settings.autoTranslateLyrics = it
                    },
                    onRetry = onRetry
                )
                Spacer(Modifier.height(6.dp))
                LyricsPaneBody(
                    track = track,
                    lyrics = lyrics,
                    loading = lyricsLoading,
                    playhead = playhead,
                    playing = state.playing,
                    autoOffsetMs = autoOffset,
                    userOffsetMs = userOffset,
                    translateOn = tabletTranslate,
                    onSeekLine = onSeekLine,
                    onRetry = onRetry,
                    onOffset = onOffset,
                    onResetOffset = onResetOffset
                )
            }
        }
    }
}

/**
 * Everything about the words in one card: which provider answered, the half-second nudge,
 * the translation switch and a fresh lookup. It opens from the "i" key so the top of the
 * lyrics screen stays empty of chips.
 *
 * v2.15.3: the provider name is back (v2.15.1 had taken it off every source). Apple Music
 * is the one exception the listener meant: while its lyrics are on screen the card reads
 * "준비됨" and the provider is left out of the source list, while every other source shows
 * its name the way v2.15.0 did.
 */
@Composable
private fun LyricsInfoPanel(
    lyrics: Lyrics?,
    loading: Boolean,
    translateOn: Boolean,
    onTranslate: (Boolean) -> Unit,
    autoOffsetMs: Long,
    userOffsetMs: Long,
    sources: List<LyricsRepository.SourceOffer> = emptyList(),
    lockedSource: String? = null,
    onChooseSource: (String) -> Unit = {},
    onChooseAuto: () -> Unit = {},
    onOffset: (Long) -> Unit,
    onReset: () -> Unit,
    onRetry: () -> Unit,
    /** Closes the panel and returns to the words. */
    onClose: () -> Unit = {}
) {
    // The pin is per song and survives a restart: it is the library's, not this panel's.
    val syncState by LyricsSync.state.collectAsStateWithLifecycle()
    val pinned = syncState.lockedSource.takeIf { syncState.trackId != null }
    // Apple Music's lines never name their provider (v2.15.3); every other source does.
    val shownSource = LyricsRepository.visibleSource(lyrics?.source)
    val appleSource = lyrics != null && shownSource == null
    val listed = LyricsRepository.visibleSources(sources)
    val panelShape = RoundedCornerShape(18.dp)
    val panelScroll = rememberScrollState()
    // The provider list grows when "다른 출처" opens; the sheet scrolls inside itself so
    // the sync and translation rows below are never cut off the screen (v2.15.5).
    val panelMax = (LocalConfiguration.current.screenHeightDp.dp * 0.48f)
        .coerceIn(220.dp, 430.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = panelMax)
            .clip(panelShape)
            .background(Velo.PlayerPanel)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.12f), panelShape)
            .verticalScroll(panelScroll)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (appleSource) "가사" else "가사 제공처",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.PlayerInk.copy(alpha = 0.5f)
                )
                Text(
                    when {
                        loading -> "찾는 중"
                        lyrics == null -> "아직 없음"
                        shownSource == null -> "준비됨"
                        else -> shownSource
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = Velo.PlayerInk,
                    fontWeight = FontWeight.Bold
                )
            }
            // A refresh key rather than the words: the row is small, and the icon is what
            // "찾기" has always meant (v2.4.0).
            RoundGlassButton(
                VeloIcons.Refresh,
                "가사 다시 찾기",
                { if (!loading) onRetry() },
                fill = Velo.PlayerInk.copy(alpha = if (loading) 0.05f else 0.10f),
                tint = Velo.PlayerInk.copy(alpha = if (loading) 0.45f else 1f),
                size = 32.dp,
                iconSize = 15.dp
            )
            Spacer(Modifier.width(6.dp))
            // `출처 고정`: keeps the provider on screen for this song, today and after a
            // restart. Pressed again, the song follows the app's own pick (v2.2.0). The pin
            // applies at once - there is no second confirmation to press.
            Text(
                if (pinned != null) "출처 고정됨" else "출처 고정",
                style = MaterialTheme.typography.labelLarge,
                color = if (pinned != null) Velo.PlayerInk else Velo.PlayerInk.copy(alpha = 0.85f),
                maxLines = 1,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (pinned != null) Velo.PlayerInk.copy(alpha = 0.20f)
                        else Velo.PlayerInk.copy(alpha = 0.07f)
                    )
                    .clickable(enabled = lyrics != null || pinned != null) {
                        if (pinned != null) LyricsSync.unpin() else LyricsSync.pinCurrent()
                    }
                    .padding(horizontal = 11.dp, vertical = 8.dp)
            )
            // The panel closes where it ends: an X on the right of the pin (v2.4.0).
            Spacer(Modifier.width(6.dp))
            RoundGlassButton(
                VeloIcons.Close,
                "가사 정보 닫기",
                onClose,
                fill = Velo.PlayerInk.copy(alpha = 0.07f),
                size = 32.dp,
                iconSize = 15.dp
            )
        }
        // The sync report sits under the pin: the two facts a report needs - the song and
        // its source - are exactly what this panel shows (v2.7.0).
        val reportSong = PlaybackManager.state.collectAsStateWithLifecycle().value.current
        if (reportSong != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                "가사 싱크가 이상한가요? · 신고",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.PlayerInk.copy(alpha = 0.55f),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { com.velomusic.app.AppIntents.requestReport(reportSong, "sync") }
                    .padding(horizontal = 2.dp, vertical = 4.dp)
            )
        }
        if (listed.isNotEmpty()) {
            Spacer(Modifier.height(9.dp))
            Text(
                "소스",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.PlayerInk.copy(alpha = 0.45f)
            )
            Spacer(Modifier.height(2.dp))
            // "자동" is the app's own pick: a word-timed file first, then a lined one.
            // Every provider is listed under it with the timing it actually carries, so
            // the choice is visible instead of hidden behind one name in the header.
            LyricsSourceRow(
                // 자동 names the source its own pick came from ("자동 (KuGou)"), so the
                // listener can see which provider answered without opening each one - but
                // never Apple Music's name (v2.15.3).
                name = if (lockedSource == null && shownSource != null)
                    "자동 (${LyricsRepository.displayName(shownSource)})" else "자동",
                state = if (lockedSource == null && lyrics != null) "사용 중" else "",
                selected = lockedSource == null,
                enabled = true,
                onClick = onChooseAuto
            )
            val primary = listed.filter { it.name in LyricsRepository.primaryProviders }
            val extra = listed.filter { it.name !in LyricsRepository.primaryProviders }
            primary.forEach { offer ->
                LyricsSourceRow(
                    name = offer.label,
                    state = offer.state,
                    selected = lockedSource == offer.name,
                    enabled = offer.lyrics != null,
                    onClick = { onChooseSource(offer.name) }
                )
            }
            if (extra.isNotEmpty()) {
                var extraOpen by remember { mutableStateOf(false) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { extraOpen = !extraOpen }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "다른 출처",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.PlayerInk.copy(alpha = 0.62f),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (extraOpen) "︿" else "﹀",
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.PlayerInk.copy(alpha = 0.55f)
                    )
                }
                if (extraOpen) {
                    extra.forEach { offer ->
                        LyricsSourceRow(
                            name = offer.label,
                            state = offer.state,
                            selected = lockedSource == offer.name,
                            enabled = offer.lyrics != null,
                            onClick = { onChooseSource(offer.name) }
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(0.8.dp).background(Velo.PlayerInk.copy(alpha = 0.10f)))
        Spacer(Modifier.height(8.dp))
        // The translation switch lives here now instead of floating over the lyrics.
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "가사 번역",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.PlayerInk.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f)
            )
            Text(
                if (translateOn) "ON" else "OFF",
                style = MaterialTheme.typography.labelLarge,
                color = if (translateOn) Velo.Bg else Velo.PlayerInk.copy(alpha = 0.7f),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (translateOn) Velo.PlayerInk else Velo.PlayerInk.copy(alpha = 0.10f))
                    .clickable { onTranslate(!translateOn) }
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "싱크",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.PlayerInk.copy(alpha = 0.85f),
                modifier = Modifier.weight(1f)
            )
            Text(
                "%+.1fs".format(java.util.Locale.US, (autoOffsetMs + userOffsetMs) / 1000.0),
                style = MaterialTheme.typography.labelMedium,
                color = Velo.PlayerInk.copy(alpha = 0.6f),
                modifier = Modifier.padding(end = 8.dp)
            )
            SyncStep("-0.5s", repeat = true) { onOffset(-500) }
            Spacer(Modifier.width(6.dp))
            SyncStep("+0.5s", repeat = true) { onOffset(500) }
            Spacer(Modifier.width(6.dp))
            SyncStep("초기화", filled = true) { onReset() }
        }
    }
}

/**
 * One row of the source list: the provider, the timing it carries, and a tick on the one
 * whose words are on screen.
 */
@Composable
private fun LyricsSourceRow(
    name: String,
    state: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            name,
            style = MaterialTheme.typography.bodyMedium,
            color = Velo.PlayerInk.copy(alpha = when {
                !enabled -> 0.35f
                selected -> 1f
                else -> 0.86f
            }),
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Text(
            state,
            style = MaterialTheme.typography.labelSmall,
            color = Velo.PlayerInk.copy(
                alpha = when {
                    state == "단어별" -> 0.9f
                    state == "줄별" -> 0.68f
                    state == "가사 없음" || state == LyricsRepository.NO_KEY_STATE -> 0.35f
                    else -> 0.55f
                }
            )
        )
        if (selected) {
            Spacer(Modifier.width(6.dp))
            Text("✓", style = MaterialTheme.typography.labelMedium, color = Velo.PlayerInk)
        }
    }
}

/**
 * A half-second nudge of the lyrics' clock, held down to keep stepping (v2.4.0).
 */
@Composable
private fun SyncStep(
    label: String,
    filled: Boolean = false,
    /**
     * A half-second nudge is a key held down, not a single shot: holding it keeps moving
     * the words, one step at a time, until the finger is lifted (v2.4.0).
     */
    repeat: Boolean = false,
    onClick: () -> Unit
) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // The newest handler: a held key fires many times, and the parent's lambda is rebuilt
    // with each new offset. A remembered old lambda would keep writing the same value
    // (v2.15.5).
    val currentOnClick by rememberUpdatedState(onClick)
    LaunchedEffect(pressed, repeat) {
        if (!pressed || !repeat) return@LaunchedEffect
        // The first press already counted (the click below); holding repeats after 300ms
        // and then every 100ms until the finger lifts.
        delay(300)
        while (true) {
            currentOnClick()
            delay(100)
        }
    }
    Text(
        label,
        style = MaterialTheme.typography.labelMedium,
        color = if (filled) Velo.PlayerInk else Velo.PlayerInk.copy(alpha = 0.82f),
        modifier = Modifier
            .clip(CircleShape)
            .background(Velo.PlayerInk.copy(alpha = if (filled) 0.16f else 0.08f))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 11.dp, vertical = 6.dp)
    )
}

/** The tablet's one-line version: provider, translation and retry above the lyrics. */
@Composable
private fun LyricsInfoStrip(
    source: String?,
    translateOn: Boolean,
    onTranslate: (Boolean) -> Unit,
    onRetry: () -> Unit
) {
    val syncState by LyricsSync.state.collectAsStateWithLifecycle()
    val pinned = syncState.lockedSource.takeIf { syncState.trackId != null }
    Row(verticalAlignment = Alignment.CenterVertically) {
        // The provider is back (v2.15.3) - Apple Music alone stays unnamed and reads "가사".
        Text(
            LyricsRepository.visibleSource(source) ?: "가사",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.PlayerInk.copy(alpha = 0.55f),
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        SyncStep(if (translateOn) "번역 ON" else "번역 OFF") { onTranslate(!translateOn) }
        Spacer(Modifier.width(6.dp))
        SyncStep(if (pinned != null) "고정됨" else "고정") {
            if (pinned != null) LyricsSync.unpin() else LyricsSync.pinCurrent()
        }
        Spacer(Modifier.width(6.dp))
        SyncStep("다시 찾기") { onRetry() }
    }
}

// ---------------------------------------------------------------------------
// Lyrics
// ---------------------------------------------------------------------------

@Composable
private fun LyricsPane(
    state: PlayerState,
    track: Track?,
    lyrics: Lyrics?,
    loading: Boolean,
    playhead: Playhead,
    autoOffsetMs: Long,
    userOffsetMs: Long,
    syncOpen: Boolean,
    sources: List<LyricsRepository.SourceOffer> = emptyList(),
    lockedSource: String? = null,
    onChooseSource: (String) -> Unit = {},
    onChooseAuto: () -> Unit = {},
    defaultTranslate: Boolean,
    onTranslateChanged: (Boolean) -> Unit,
    onSyncOpen: () -> Unit,
    onOpenCover: () -> Unit,
    onOpenQueue: () -> Unit,
    onOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    onSeekLine: (Long) -> Unit,
    onRetry: () -> Unit,
    duration: Long,
    onSeek: (Long) -> Unit,
    onOpenArtist: (String) -> Unit = {}
) {
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp)
    ) {
        val paneContext = LocalContext.current
        val settings = remember { SettingsStore.get(paneContext) }
        var translateOn by remember(track?.id) { mutableStateOf(defaultTranslate) }
        LaunchedEffect(track?.id) { translateOn = defaultTranslate }

        // Immersive words: three seconds without a touch and the seek bar, the transport and
        // the two keys under them slide away, leaving the lyrics on the artwork. Any touch
        // brings them back, and the next three quiet seconds take them away again. The
        // timer is a plain counter so a touch anywhere - the words, a key, the list's own
        // scroll - is the same event.
        var immersed by remember(track?.id) { mutableStateOf(false) }
        var touchTick by remember { mutableIntStateOf(0) }
        LaunchedEffect(touchTick, immersed, syncOpen) {
            if (immersed || syncOpen) return@LaunchedEffect
            delay(LyricsSpec.IMMERSE_AFTER_MS)
            immersed = true
        }

        PlayerHandle(
            Modifier.pointerInput(Unit) {
                // A finger anywhere on the pane resets the quiet timer; the down is not
                // consumed, so the list still scrolls and the keys still press.
                while (true) {
                    awaitPointerEventScope { awaitFirstDown(requireUnconsumed = false) }
                    touchTick++
                    immersed = false
                }
            }
        )
        // The same mini header as the queue: artwork, title, artist, one key on the right.
        PlayerMiniHeader(
            track = track,
            title = track?.title.orEmpty(),
            subtitle = track?.artist.orEmpty(),
            onOpenCover = {
                if (immersed) {
                    immersed = false
                    touchTick++
                } else {
                    onOpenCover()
                }
            },
            onOpenArtist = onOpenArtist
        ) {
            RoundGlassButton(
                icon = VeloIcons.Info,
                label = "가사 정보",
                onClick = onSyncOpen,
                fill = if (syncOpen) Velo.PlayerInk.copy(alpha = 0.22f) else Velo.PlayerControl,
                size = 38.dp,
                iconSize = 18.dp
            )
        }

        // One panel for everything about the words: the provider, the sync nudge and the
        // translation switch. Nothing of it floats over the lyrics.
        if (syncOpen) {
            Spacer(Modifier.height(8.dp))
            LyricsInfoPanel(
                lyrics = lyrics,
                loading = loading,
                translateOn = translateOn,
                onTranslate = {
                    translateOn = it
                    settings.autoTranslateLyrics = it
                    onTranslateChanged(it)
                },
                autoOffsetMs = autoOffsetMs,
                userOffsetMs = userOffsetMs,
                sources = sources,
                lockedSource = lockedSource,
                onChooseSource = onChooseSource,
                onChooseAuto = onChooseAuto,
                onOffset = onOffset,
                onReset = onResetOffset,
                onRetry = onRetry,
                onClose = onSyncOpen
            )
        }

        Spacer(Modifier.height(6.dp))

        // The lyrics body gets its own bounded, clipped box, so a tap in it can never land
        // on the seek bar or the transport underneath.
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clipToBounds()
        ) {
            LyricsPaneBody(
                track = track,
                lyrics = lyrics,
                loading = loading,
                playhead = playhead,
                playing = state.playing,
                autoOffsetMs = autoOffsetMs,
                userOffsetMs = userOffsetMs,
                translateOn = translateOn,
                onSeekLine = onSeekLine,
                onRetry = onRetry,
                onOffset = onOffset,
                onResetOffset = onResetOffset
            )
        }

        Spacer(Modifier.height(6.dp))
        // The bottom controls collapse into nothing while the words are alone, and the
        // lyrics box grows into the room they leave. animateContentSize keeps the tap that
        // restores them from making the page jump.
        Column(Modifier.fillMaxWidth().animateContentSize(tween(340, easing = FastOutSlowInEasing))) {
            AnimatedVisibility(
                visible = !immersed,
                enter = fadeIn(tween(240)) + slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 3 },
                exit = fadeOut(tween(320)) + slideOutVertically(tween(380, easing = FastOutSlowInEasing)) { it / 3 }
            ) {
                Column(Modifier.fillMaxWidth()) {
                    PlayerSeek(playhead, duration, onSeek, playing = state.playing)
                    Spacer(Modifier.height(10.dp))
                    PlayerTransport(state, track)
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
                        BottomKey(VeloIcons.Lyrics, "가사", Modifier.weight(1f), active = true, onClick = {})
                        BottomKey(VeloIcons.Queue, "대기열", Modifier.weight(1f), onClick = onOpenQueue)
                    }
                }
            }
        }
    }
}

/**
 * The lyrics themselves: the translation switch, the sync warning, the synced list (or the
 * plain one), and the retry key when nothing was found.
 *
 * Retrying only ever reloads the lyrics of the song that is playing; it has no path to the
 * transport, which is a sibling of this box, not its parent.
 */
@Composable
internal fun LyricsPaneBody(
    track: Track?,
    lyrics: Lyrics?,
    loading: Boolean,
    playhead: Playhead,
    playing: Boolean,
    autoOffsetMs: Long,
    userOffsetMs: Long,
    translateOn: Boolean,
    onSeekLine: (Long) -> Unit,
    onRetry: () -> Unit,
    onOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    /** Word-by-word colouring of the line that is singing; off leaves whole lines. */
    wordMode: Boolean = true
) {
    val context = LocalContext.current
    val lyricSettings = remember { SettingsStore.get(context) }
    val flowMode by lyricSettings.lyricFlow.collectAsStateWithLifecycle()
    val riseMode by lyricSettings.lyricRise.collectAsStateWithLifecycle()
    val gapScale = lyricSettings.lyricLineSpacing
    val textScale = lyricSettings.lyricTextScale
    var translations by remember(track?.id) { mutableStateOf<Map<Int, String>>(emptyMap()) }

    val warning = when {
        lyrics == null -> null
        lyrics.asr -> "자동 생성된 자막입니다"
        !lyrics.synced -> "싱크를 지원하지 않는 가사입니다"
        lyrics.confidence < 0.45f || (
            !lyrics.synced && lyrics.sourceDurationMs > 0
            ) -> "싱크가 맞지 않을 수 있습니다"
        else -> null
    }
    var toastVisible by remember(lyrics) { mutableStateOf(false) }
    var toastDismissed by remember(lyrics) { mutableStateOf(false) }
    LaunchedEffect(lyrics, warning) {
        if (warning == null) return@LaunchedEffect
        toastVisible = true
        delay(4600)
        toastVisible = false
    }

    LaunchedEffect(lyrics, translateOn) {
        val current = lyrics ?: return@LaunchedEffect
        if (!translateOn) return@LaunchedEffect
        // v2.15.19: a credit line (작사: …, Lyricist: …) is never sent to the translator; its
        // slot is left empty so every other line keeps its index.
        val texts = com.velomusic.app.net.LyricMeta.translateTexts(current.lines)
        // v2.15.18: never translate words that are already Korean, and never machine-
        // translate a Korean song's romanised lyrics into nonsense Korean (the page simply
        // shows the original words; the 번역 chip stays for the listener's own switch).
        if (Translate.skipPage(texts, LyricsRepository.isKoreanTrack(track))) {
            translations = emptyMap()
            return@LaunchedEffect
        }
        translations = withContext(kotlinx.coroutines.Dispatchers.IO) {
            Translate.init(context)
            Translate.lines(texts)
        }
    }
    Column(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                lyrics == null && loading -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    LyricDots()
                }

                lyrics == null || lyrics.isEmpty -> Column(
                    Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        "가사를 찾지 못했습니다",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Velo.PlayerInk.copy(alpha = 0.7f)
                    )
                    Spacer(Modifier.height(14.dp))
                    // A wide, self-contained key: its own clickable area, well away from
                    // the transport, and it only ever reloads this song's lyrics.
                    Row(
                        Modifier
                            .height(48.dp)
                            .clip(CircleShape)
                            .background(Velo.PlayerControl)
                            .clickable(onClick = onRetry)
                            .padding(horizontal = 20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(VeloIcons.Refresh, null, tint = Velo.PlayerInk, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(
                            "가사 다시 찾기",
                            style = MaterialTheme.typography.labelLarge,
                            color = Velo.PlayerInk
                        )
                    }
                    if (loading) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "다시 찾는 중",
                            style = MaterialTheme.typography.labelSmall,
                            color = Velo.PlayerInk.copy(alpha = 0.5f)
                        )
                    }
                }

                !lyrics.synced -> {
                    // v2.15.13: 개수와 접근이 같은 불변 스냅샷을 보게 하고 경계에서는 건너뛴다.
                    val lines = lyrics.lines
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) {
                        item {
                            // The provider returns here too (v2.15.3) - except Apple Music.
                            val plainSource = LyricsRepository.visibleSource(lyrics.source)
                            Text(
                                if (plainSource != null) "시간 정보가 없는 가사입니다 · $plainSource"
                                else "시간 정보가 없는 가사입니다",
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.PlayerInk.copy(alpha = 0.45f),
                                modifier = Modifier.padding(bottom = 12.dp)
                            )
                        }
                        items(lines.size) { index ->
                            val line = lines.getOrNull(index) ?: return@items
                            LyricText(
                                text = line.text,
                                translation = if (translateOn) translations[index] else null,
                                active = false,
                                alpha = 0.78f,
                                textScale = textScale,
                                gapScale = gapScale,
                                // A plain lyric has no times to seek to; tapping a line must
                                // not move the playhead (or, worse, restart the song).
                                onClick = {}
                            )
                        }
                    }
                }

                else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    SyncedLyrics(
                        lyrics = lyrics,
                        playhead = playhead,
                        translations = if (translateOn) translations else emptyMap(),
                        playing = playing,
                        wordMode = wordMode,
                        onSeek = onSeekLine,
                        flowStyle = flowMode == SettingsStore.LyricFlow.Flow,
                        textScale = textScale,
                        gapScale = gapScale,
                        riseDp = riseMode.travelDp,
                        riseStaggerMs = riseMode.staggerMs
                    )
                    // The track's opening, before its first line: the instruments are
                    // playing, the words are not here yet. The crossing is read as a
                    // derived value, so the read happens once at the boundary instead of
                    // sixty times a second (v2.14.5).
                    val firstStart = lyrics.lines.firstOrNull()?.startMs ?: 0L
                    val beforeFirst by remember(lyrics, firstStart) {
                        androidx.compose.runtime.derivedStateOf { playhead.lyricMs < firstStart - 700L }
                    }
                    if (beforeFirst) {
                        // v2.15.18: the interlude dots live in the empty band ABOVE the first
                        // line (the list's top padding is 45% of its height, and the first
                        // line sits at or below that), never on top of the words - they used
                        // to sit at the centre + 56dp and landed straight on the first line.
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .align(Alignment.TopCenter)
                                .padding(top = (maxHeight * 0.45f - 34.dp).coerceAtLeast(4.dp))
                        ) {
                            LyricDots(Modifier.fillMaxWidth())
                        }
                    }
                }
            }

            LyricWarningToast(
                visible = toastVisible && !toastDismissed,
                text = warning.orEmpty(),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 6.dp),
                onDismiss = {
                    toastVisible = false
                    toastDismissed = true
                }
            )
        }
    }
}

/** The numbers of the lyric page, kept here so a test can hold them still. */
object LyricsSpec {
    /** Centre-to-centre distance between two lines, as chosen on the design prototype. */
    const val LINE_GAP_DP = 54f
    const val FONT_SP = 27f
    /** The line box: 1.41× the 27sp words, airy enough to read (v2.15.14). */
    const val LINE_HEIGHT_SP = 38f
    /** v2.15.14: a light positive tracking - tight negative spacing glued Hangul together. */
    const val LETTER_SPACING_SP = 0.3f
    /** The translation line under a lyric: 15sp, 1.47× line height, SemiBold (v2.15.18). */
    const val TRANSLATION_FONT_SP = 15f
    const val TRANSLATION_LINE_HEIGHT_SP = 22f
    const val TRANSLATION_LETTER_SPACING_SP = 0.2f
    const val TRANSLATION_GAP_DP = 6f
    /**
     * The active line's emphasis. Drawn as a layer scale of the line laid out at its normal
     * size (see [LyricText]); 1.06 was too quiet to be seen at all, so the line that is
     * playing now grows 15% and reads as "this one".
     */
    const val ACTIVE_SCALE = 1.15f
    /** How long a finger's scroll keeps the list from snapping back to the active line. */
    const val SCROLL_HOLD_MS = 3_000L
    /** Words light up a touch early so the beat and the ink land together. */
    const val WORD_LEAD_MS = 120L
    /** How far a line is parked from its resting place per line between it and the active one. */
    const val LINE_DRIFT_DP = 3.5f
    /** No touch on the lyrics for this long leaves only the words on screen. */
    const val IMMERSE_AFTER_MS = 3_000L
    /**
     * The width the line is laid out in, leaving the right edge free for the emphasis.
     * 0.86 × 1.15 = 0.989 of the column, so the grown line still ends inside the screen
     * and never loses its last letter.
     */
    const val EMPHASIS_WIDTH_FRACTION = 0.86f
}

/**
 * One lyric line with its optional translation. The active line is full-strength ink; every
 * other line is dimmed and softly blurred.
 *
 * The emphasis is a GPU-layer scale of the line laid out at its normal size, so no word is
 * re-measured or re-wrapped while the song plays. The line is laid out in
 * [LyricsSpec.EMPHASIS_WIDTH_FRACTION] of the column and grown from its left middle, so the
 * 15% emphasis is visible while the right edge stays inside the screen: the scale happens
 * inside an unclipped full-width box, never against a clip of its own.
 */
@Composable
private fun LyricText(
    text: String,
    translation: String?,
    active: Boolean,
    alpha: Float,
    onClick: () -> Unit,
    annotated: AnnotatedString? = null,
    scale: Float = 1f,
    /** Depth of field: the further a line is from the one playing, soft the further out. */
    blurRadius: Float = 0f,
    /** How far the line sits from its resting place, eased by the same spring as the scale. */
    offsetY: Float = 0f,
    /** The listener's own size for the words (1.0 is the design's 27sp). */
    textScale: Float = 1f,
    /** The listener's own line gap (1.0 is the design's 54dp rhythm). */
    gapScale: Float = 1f
) {
    val ink = Velo.PlayerInk
    val emphasis by animateFloatAsState(
        targetValue = scale,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 300f),
        label = "lyricScale"
    )
    val lift by animateFloatAsState(
        targetValue = offsetY,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = 260f),
        label = "lyricLift"
    )
    // Tap target is the whole row; only the text itself is scaled, from its left edge.
    // v2.15.30: no ripple and no background box behind the line that is singing. The grey
    // rectangle the listener saw in work/_vid_6350/f_04.jpg was this clickable's bounded
    // ripple filling the row on a tap; the line is emphasised only by its deeper ink, its
    // ExtraBold weight, its 1.15 scale and the soft blur of its neighbours.
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    Box(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(vertical = (if (active) 5f else 4.5f).times(gapScale).dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth(LyricsSpec.EMPHASIS_WIDTH_FRACTION)
                .graphicsLayer {
                    scaleX = emphasis
                    scaleY = emphasis
                    translationY = lift
                    transformOrigin = TransformOrigin(0f, 0.5f)
                    clip = false
                }
                // A line that is almost behind the eye is smeared a little; the active line
                // and its neighbour are sharp. The blur is a layer effect, so no text is
                // re-measured for it.
                .then(if (blurRadius > 0.05f) Modifier.blur(blurRadius.dp) else Modifier)
        ) {
            Text(
                annotated ?: AnnotatedString(text),
                style = MaterialTheme.typography.headlineMedium.copy(
                    // v2.15.14 가사 가독성: clean Pretendard gothic, positive letter spacing,
                    // a roomier line box. v2.15.18: the words are bold throughout - the line
                    // that is singing is ExtraBold, every other line stays Bold and is told
                    // apart by its alpha alone (with Normal the page read too thin).
                    fontFamily = com.velomusic.app.ui.theme.VeloFont,
                    fontSize = (LyricsSpec.FONT_SP * textScale).sp,
                    lineHeight = (LyricsSpec.LINE_HEIGHT_SP * textScale).sp,
                    letterSpacing = LyricsSpec.LETTER_SPACING_SP.sp,
                    shadow = if (active && Velo.isDark) {
                        Shadow(color = ink.copy(alpha = 0.22f), blurRadius = 18f)
                    } else null
                ),
                color = ink.copy(alpha = if (active) 1f else alpha),
                fontWeight = if (active) FontWeight.ExtraBold else FontWeight.Bold,
                textAlign = TextAlign.Start
            )
            if (!translation.isNullOrBlank()) {
                Spacer(Modifier.height((LyricsSpec.TRANSLATION_GAP_DP * 0.6f * gapScale).dp))
                Text(
                    translation,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontFamily = com.velomusic.app.ui.theme.VeloFont,
                        fontSize = (LyricsSpec.TRANSLATION_FONT_SP * textScale).sp,
                        lineHeight = (LyricsSpec.TRANSLATION_LINE_HEIGHT_SP * textScale).sp,
                        letterSpacing = LyricsSpec.TRANSLATION_LETTER_SPACING_SP.sp
                    ),
                    color = ink.copy(alpha = if (active) 0.86f else (alpha * 0.7f).coerceAtLeast(0.2f)),
                    // v2.15.18: the translation follows the bold words - SemiBold, never Normal.
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * The synced list.
 *
 * The scroll is driven by a frame loop that eases the active line towards the focus line
 * instead of asking the LazyColumn to animate to an item on every line change. Item
 * animations fight each other when lines change every second and item heights differ (the
 * active line is taller), which is what made the old list stutter. A per-frame exponential
 * approach keeps the motion continuous and can be interrupted at any time by a finger.
 */
@Composable
private fun SyncedLyrics(
    lyrics: Lyrics,
    playhead: Playhead,
    translations: Map<Int, String>,
    playing: Boolean,
    wordMode: Boolean,
    onSeek: (Long) -> Unit,
    /** 흐름: the column glides and each line arrives from below instead of the wave. */
    flowStyle: Boolean = false,
    textScale: Float = 1f,
    gapScale: Float = 1f,
    /** 기존 style's own detail: how far the rows under the line rise, and how fast in turn. */
    riseDp: Float = 18f,
    riseStaggerMs: Long = 55L
) {
    // The line that is singing changes at a line's boundary, a few times a minute: the
    // playhead is read inside the derived value, so the list is not rebuilt while the words
    // sweep inside the one line that is already active (v2.14.5).
    val active by remember(lyrics) {
        androidx.compose.runtime.derivedStateOf {
            if (lyrics.lines.isEmpty()) -1 else Lrc.activeIndex(lyrics.lines, playhead.lyricMs)
        }
    }
    val listState = rememberLazyListState()
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        val heights = remember(lyrics) { mutableStateMapOf<Int, Int>() }
        // The active line sits exactly in the middle of the lyrics area, and each change is
        // one smooth scroll to that spot: no per-frame loop and no per-frame blur, which is
        // what made the words stutter while a song played.
        val focusFraction = 0.5f
        var held by remember(lyrics) { mutableStateOf(false) }
        // After a finger leaves the list the snap-back waits: scrolling to read ahead is
        // not undone the instant the touch ends.
        var holdUntil by remember(lyrics) { mutableStateOf(0L) }
        val safeActive = active.coerceAtLeast(0)
        val density = LocalDensity.current

        LaunchedEffect(safeActive, held, playing, wordMode) {
            if (held) return@LaunchedEffect
            // A song that is paused does not pull the list back: the listener may be reading
            // ahead or looking at an earlier verse, and nothing on screen is moving anyway.
            if (!playing) return@LaunchedEffect
            val wait = holdUntil - android.os.SystemClock.uptimeMillis()
            if (wait > 0) {
                delay(wait)
                if (held || !playing || active != safeActive) return@LaunchedEffect
            }
            val info = listState.layoutInfo
            val viewport = (info.viewportEndOffset - info.viewportStartOffset).takeIf { it > 0 }
                ?: with(density) { maxHeight.toPx() }.toInt()
            var item = info.visibleItemsInfo.firstOrNull { it.index == safeActive }
            if (item == null) {
                runCatching { listState.scrollToItem(safeActive) }
                withFrameNanos { }
                item = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == safeActive }
            }
            if (item != null) {
                val target = item.offset + item.size / 2
                val center = listState.layoutInfo.viewportStartOffset + (viewport * focusFraction).toInt()
                val delta = (target - center).toFloat()
                if (abs(delta) > 1f) {
                    runCatching {
                        listState.animateScrollBy(
                            delta,
                            tween(if (flowStyle) 680 else 380, easing = FastOutSlowInEasing)
                        )
                    }
                }
            }
        }

        val lines = lyrics.lines
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(lyrics) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        held = true
                        do {
                            val event = awaitPointerEvent()
                        } while (event.changes.any { it.pressed })
                        held = false
                        holdUntil = android.os.SystemClock.uptimeMillis() + LyricsSpec.SCROLL_HOLD_MS
                    }
                },
            contentPadding = PaddingValues(
                top = maxHeight * 0.45f,
                bottom = maxHeight * 0.45f
            )
        ) {
            items(lines.size) { index ->
                val line = lines.getOrNull(index) ?: return@items
                val distance = abs(index - active)
                val isActive = index == active
                val lineAlpha by animateFloatAsState(
                    targetValue = when {
                        isActive -> 1f
                        distance == 1 -> 0.42f
                        distance <= 3 -> 0.30f
                        else -> 0.22f
                    },
                    animationSpec = tween(420, easing = FastOutSlowInEasing),
                    label = "lyricAlpha"
                )
                val scale by animateFloatAsState(
                    // Both styles grow the line that is singing: the eye needs the same cue
                    // in 흐름 as in 기존 (v2.4.0 - 흐름 only lifted it a hair before).
                    targetValue = if (isActive) LyricsSpec.ACTIVE_SCALE else 1f,
                    animationSpec = spring(dampingRatio = 0.78f, stiffness = 320f),
                    label = "lyricScale"
                )
                // The wave: when the song moves to another line, every row below it rises
                // into place a little later than the one above - 55ms a row, the reference's
                // own stagger - so the words follow the music like water settling.
                val wave = remember { Animatable(1f) }
                // 55ms a row, in the pace the listener chose for every move.
                val staggerPace = LocalFlowSpeed.current.coerceAtLeast(0.5f)
                val staggered = if (flowStyle) index < active else index > active
                LaunchedEffect(active) {
                    if (staggered && active >= 0) {
                        wave.snapTo(0f)
                        // 흐름 reads from the top down - the rows above the new line leave
                        // one after another; the classic style raises the rows below it.
                        delay((((if (flowStyle) active - index else index - active).coerceAtMost(9) * riseStaggerMs) / staggerPace).toLong())
                        wave.animateTo(1f, spring(dampingRatio = 1f, stiffness = 160f))
                    } else {
                        wave.snapTo(1f)
                    }
                }
                // 기존: the rows under the line rise into place, one after another, by the
                // distance the listener chose; 흐름 keeps its own smaller lift.
                val waveY = if (flowStyle) -(1f - wave.value) * 16f else (1f - wave.value) * riseDp
                // The incoming line of 흐름 settles from a little below, the way the
                // next card of a vertical story arrives.
                val arrive = remember { Animatable(0f) }
                LaunchedEffect(active) {
                    if (flowStyle && isActive) {
                        arrive.snapTo(1f)
                        arrive.animateTo(0f, tween(520, easing = FastOutSlowInEasing))
                    }
                }
                val arriveY = if (flowStyle) arrive.value * 34f else 0f
                Box(
                    Modifier
                        .onGloballyPositioned { coordinates ->
                            val h = coordinates.size.height
                            if (heights[index] != h) heights[index] = h
                        }
                ) {
                    // Depth of field, the way a camera sees a page held at an angle: the
                    // line that is playing is the point of focus, its neighbour is nearly
                    // sharp, and the lines further out soften. Only the far ones are
                    // blurred at all, and only a little, so the words stay readable.
                    val depth = when {
                        isActive -> 0f
                        distance == 1 -> 0.5f
                        distance == 2 -> 1.3f
                        else -> 2.2f
                    }
                    // Every line is parked a few dips from its resting place, in the
                    // direction of the active one; when the song moves on, the column
                    // eases up and the next line floats into the middle instead of jumping.
                    val lift = (index - active).coerceIn(-4, 4) * LyricsSpec.LINE_DRIFT_DP
                    LyricText(
                        text = line.text,
                        translation = translations[index],
                        active = isActive,
                        alpha = lineAlpha,
                        onClick = { onSeek(line.startMs.coerceAtLeast(0)) },
                        // Only the line that is singing reads the sweep clock, and it reads
                        // it at the colour's own step rather than at the display's: a line
                        // of thirty syllables is measured and laid out thirty times a
                        // second at most, not a hundred and twenty (v2.14.5).
                        annotated = if (wordMode && isActive && Lrc.usesWordSweep(line)) {
                            buildSweep(line, playhead.sweep, Velo.PlayerInk)
                        } else null,
                        scale = scale,
                        blurRadius = if (flowStyle) depth * 0.6f else depth,
                        offsetY = lift + waveY + arriveY,
                        textScale = textScale,
                        gapScale = gapScale
                    )
                }
            }
        }
    }
}

/**
 * Whether [candidate] should replace what is on screen. Captions add word-level timing to a
 * line file, so a synced answer with more timed words wins; a plain file never replaces a
 * synced one.
 */
private fun betterLyrics(current: Lyrics?, candidate: Lyrics): Boolean {
    if (current == null) return true
    if (candidate === current) return false
    if (!candidate.synced) return false
    if (!current.synced) return true
    val words = { l: Lyrics -> l.lines.count { it.words.size >= 2 } }
    return words(candidate) > words(current)
}

fun activeLineText(lyrics: Lyrics, positionMs: Long): String? {
    val index = Lrc.activeIndex(lyrics.lines, positionMs)
    return lyrics.lines.getOrNull(index)?.text ?: lyrics.lines.firstOrNull()?.text
}

/**
 * The active line's word-by-word sweep.
 *
 * The line is coloured a letter at a time, so the tokens have to be appended one by one -
 * and that is exactly where the spacing used to disappear: a KRC file splits a line into
 * syllable tokens (`<0,600,0>새로움이`, `<600,300,0>필요해`), the parser trims each token, and
 * appending the trimmed tokens glued "새로움이" and "필요해" into "새로움이필요해" while every
 * inactive line, drawn as the line's own text, kept its space.
 *
 * The line's own text is the authority for the gaps: each timed token is found in it, and
 * whatever sits between the previous token and this one (spaces, punctuation) is appended
 * with the dim ink. A token that cannot be found (a localised or merged answer) is kept
 * apart by a single space rather than being glued to its neighbour.
 */
internal fun buildSweep(
    line: LyricLine,
    position: Long,
    /** The line's ink; the player passes its palette's, a test the default. */
    ink: Color = Color.Black
): AnnotatedString = buildAnnotatedString {
    val base = ink.copy(alpha = 0.30f)
    val lit = ink
    // The word lights up a touch before its own start stamp so the ink lands with the
    // beat instead of trailing it.
    val at = position + LyricsSpec.WORD_LEAD_MS

    fun softEdge(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    fun appendChar(ch: Char, centerFraction: Float, widthFraction: Float, progress: Float) {
        val edge = (widthFraction * 1.4f).coerceAtLeast(0.02f)
        val local = softEdge((progress - centerFraction) / edge * 0.5f + 0.5f)
        withStyle(SpanStyle(color = lerp(base, lit, local))) { append(ch) }
    }

    fun appendDim(text: String) {
        if (text.isEmpty()) return
        withStyle(SpanStyle(color = base)) { append(text) }
    }

    fun appendWord(word: LyricWord) {
        val span = (word.endMs - word.startMs).coerceAtLeast(1)
        val raw = ((at - word.startMs).toFloat() / span)
        // A word that has not started yet stays fully dim: without this the first letter
        // of every word was already glowing, which read as a glitch down the line.
        if (raw <= 0f) {
            appendDim(word.text)
            return
        }
        val frac = raw.coerceIn(0f, 1f)
        val count = word.text.length.coerceAtLeast(1)
        word.text.forEachIndexed { index, ch ->
            val center = (index + 0.5f) / count
            appendChar(ch, center, 1f / count, frac)
        }
    }

    val full = line.text
    var cursor = 0
    for (word in line.words) {
        if (word.text.isBlank()) continue
        val found = full.indexOf(word.text, cursor)
        if (found >= 0) {
            if (found > cursor) appendDim(full.substring(cursor, found))
            appendWord(word)
            cursor = found + word.text.length
        } else {
            // The tokens no longer spell the line: keep them apart, never glued.
            if (cursor > 0 && full.getOrNull(cursor - 1)?.isWhitespace() != true) appendDim(" ")
            appendWord(word)
        }
    }
    // Anything the timed tokens did not cover (closing punctuation, a translation bracket)
    // is still part of the line and stays on screen.
    if (full.isNotEmpty() && cursor < full.length) appendDim(full.substring(cursor))
}

/** The sweep as plain text, for the test that the spaces survive the words. */
internal fun sweepText(line: LyricLine, position: Long): String = buildSweep(line, position).text

@Composable
private fun SyncPanel(
    autoOffsetMs: Long,
    userOffsetMs: Long,
    onOffset: (Long) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(VeloShapes.Inline)
            .background(Velo.PlayerPanel)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.12f), VeloShapes.Inline)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "가사 싱크",
                style = MaterialTheme.typography.labelLarge,
                color = Velo.PlayerInk.copy(alpha = 0.9f)
            )
            Spacer(Modifier.weight(1f))
            Text(
                buildString {
                    if (autoOffsetMs != 0L) append("자동 ${"%.1f".format(autoOffsetMs / 1000f)}초 · ")
                    append("내 보정 ${if (userOffsetMs >= 0) "+" else ""}${"%.1f".format(userOffsetMs / 1000f)}초")
                },
                style = MaterialTheme.typography.labelSmall,
                color = Velo.PlayerInk.copy(alpha = 0.45f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SyncChip("-0.5", repeat = true) { onOffset(-500) }
            SyncChip("-0.1", repeat = true) { onOffset(-100) }
            SyncChip("+0.1", repeat = true) { onOffset(100) }
            SyncChip("+0.5", repeat = true) { onOffset(500) }
            Spacer(Modifier.weight(1f))
            SyncChip("초기화") { onReset() }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            "이 곡에만 적용되고 저장됩니다",
            style = MaterialTheme.typography.labelSmall,
            color = Velo.PlayerInk.copy(alpha = 0.34f)
        )
    }
}

@Composable
private fun SyncChip(text: String, repeat: Boolean = false, onClick: () -> Unit) {
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val currentOnClick by rememberUpdatedState(onClick)
    LaunchedEffect(pressed, repeat) {
        if (!pressed || !repeat) return@LaunchedEffect
        delay(300)
        while (true) {
            currentOnClick()
            delay(100)
        }
    }
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Velo.PlayerInk.copy(alpha = 0.86f),
        modifier = Modifier
            .clip(CircleShape)
            .background(Velo.PlayerInk.copy(alpha = 0.08f))
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Composable
private fun LyricWarningToast(
    visible: Boolean,
    text: String,
    modifier: Modifier = Modifier,
    onDismiss: () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(260)) + slideInVertically(tween(320, easing = FastOutSlowInEasing)) { -it / 2 },
        exit = fadeOut(tween(200)) + slideOutVertically(tween(260, easing = FastOutSlowInEasing)) { -it / 2 },
        modifier = modifier
    ) {
        Row(
            Modifier
                .clip(CircleShape)
                .background(Velo.PlayerPanel)
                .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.12f), CircleShape)
                .clickable(onClick = onDismiss)
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                VeloIcons.Info,
                contentDescription = null,
                tint = Velo.PlayerInk.copy(alpha = 0.8f),
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text,
                style = MaterialTheme.typography.labelMedium,
                color = Velo.PlayerInk.copy(alpha = 0.9f),
                maxLines = 1
            )
        }
    }
}

// ---------------------------------------------------------------------------
// Queue
// ---------------------------------------------------------------------------

@Composable
private fun QueuePane(
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    onToggleFavorite: (Track) -> Unit,
    onOpenVideo: () -> Unit,
    playhead: Playhead,
    duration: Long,
    onSeek: (Long) -> Unit,
    onOpenCover: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onTrackMore: (Track) -> Unit = {}
) {
    val context = LocalContext.current
    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        PlayerMiniHeader(
            track = track,
            title = track?.title.orEmpty(),
            subtitle = track?.artist.orEmpty(),
            onOpenCover = onOpenCover,
            onOpenArtist = onOpenArtist
        ) {
            RoundGlassButton(
                if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
                "좋아요",
                { track?.let(onToggleFavorite) },
                // v2.15.30: the same pink as the cover's heart when the song is liked.
                tint = if (favorite) Color(0xFFE0577C) else Velo.PlayerInk,
                size = 38.dp,
                iconSize = 18.dp
            )
            Spacer(Modifier.width(8.dp))
            RoundGlassButton(VeloIcons.ChevronDown, "커버", onOpenCover, size = 38.dp, iconSize = 18.dp)
        }

        Spacer(Modifier.height(14.dp))
        Text(
            if (state.queueTitle.isNotBlank()) "${state.queueTitle} 대기열" else "다음 재생 대기열",
            style = MaterialTheme.typography.titleMedium,
            color = Velo.PlayerInk,
            fontWeight = FontWeight.Bold
        )
        Text(
            "지금 ${state.index + 1} / ${state.queue.size}",
            style = MaterialTheme.typography.labelMedium,
            color = Velo.PlayerInk.copy(alpha = 0.5f)
        )

        Box(Modifier.fillMaxWidth().weight(1f)) {
            val upcoming = com.velomusic.app.player.QueuePlan.visibleUpcoming(state.queue, state.index, 80)
            QueueReorderList(
                upcoming = upcoming,
                currentId = state.current?.id,
                onTrackMore = onTrackMore,
                modifier = Modifier.fillMaxSize(),
                contentTopPadding = 8.dp,
                contentBottomPadding = 8.dp,
                artSize = 46.dp
            ) {
                if (upcoming.size <= 2) {
                    // Two songs left is the moment the next recommendations are asked for:
                    // the wave says the app is finding them, and the rows arrive under it
                    // (v2.5.0).
                    item {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 14.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            LyricDots()
                            Spacer(Modifier.width(12.dp))
                            Text(
                                "취향에 맞는 다음 곡을 찾는 중",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Velo.PlayerInk.copy(alpha = 0.5f)
                            )
                        }
                    }
                }
                if (upcoming.isEmpty()) {
                    item {
                        Text(
                            "이 곡 뒤에 대기 중인 곡이 없습니다",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Velo.PlayerInk.copy(alpha = 0.5f),
                            modifier = Modifier.padding(top = 16.dp)
                        )
                    }
                }
            }
        }

        PlayerSeek(playhead, duration, onSeek, playing = state.playing)
        Spacer(Modifier.height(10.dp))
        PlayerTransport(state, track)
        Spacer(Modifier.height(8.dp))
        // The same keys as the cover and the lyrics pane, so the queue is one tap away
        // from the words and the words one tap away from the queue.
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp)) {
            BottomKey(VeloIcons.Lyrics, "가사", Modifier.weight(1f), onClick = onOpenLyrics)
            BottomKey(VeloIcons.Queue, "대기열", Modifier.weight(1f), active = true, onClick = {})
        }
    }
}

@Composable
private fun QueueTool(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Box(
        Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(if (active) Velo.PlayerInk.copy(alpha = 0.20f) else Velo.PlayerControl)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.14f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = label, tint = Velo.PlayerInk, modifier = Modifier.size(17.dp))
    }
}

// ---------------------------------------------------------------------------
// More
// ---------------------------------------------------------------------------

@Composable
private fun PlayerMorePane(
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    onBack: () -> Unit,
    onRepeat: () -> Unit,
    onShuffle: () -> Unit,
    onRecommendations: () -> Unit,
    onQueue: () -> Unit,
    onTrackMore: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onVideo: () -> Unit
) {
    val context = LocalContext.current
    val store = remember { LibraryStore.get(context) }
    val scope = rememberCoroutineScope()
    var savedMessage by remember(track?.id) { mutableStateOf<String?>(null) }

    // The same shell as the lyrics and the queue panes: one header with the artwork, one
    // column of white magazine cards, the same row height, icon size, dividers and type in
    // light and dark. Nothing here is a second, older design any more.
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val columnWidth = if (maxWidth > 720.dp) 720.dp else maxWidth
        Column(
            Modifier
                .fillMaxHeight()
                .width(columnWidth)
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            PlayerMiniHeader(
                track = track,
                title = "더보기",
                subtitle = track?.title.orEmpty(),
                onOpenCover = onBack
            ) {
                RoundGlassButton(VeloIcons.ChevronDown, "커버", onBack, size = 38.dp, iconSize = 18.dp)
            }

            Column(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                PaneGroupLabel("재생")
                Column(Modifier.fillMaxWidth().magazineCard(radius = 22.dp)) {
                    MoreToggleRow(
                        icon = if (state.repeatMode == Player.REPEAT_MODE_ONE) VeloIcons.RepeatOne else VeloIcons.Repeat,
                        title = "반복",
                        value = when (state.repeatMode) {
                            Player.REPEAT_MODE_ONE -> "한 곡 반복"
                            Player.REPEAT_MODE_ALL -> "전체 반복"
                            else -> "끔"
                        },
                        active = state.repeatMode != Player.REPEAT_MODE_OFF,
                        onClick = onRepeat
                    )
                    RowDivider()
                    MoreToggleRow(
                        icon = VeloIcons.Shuffle,
                        title = "셔플",
                        value = if (state.shuffle) "켜짐" else "꺼짐",
                        active = state.shuffle,
                        onClick = onShuffle
                    )
                }

                Spacer(Modifier.height(18.dp))
                PaneGroupLabel("곡")
                Column(Modifier.fillMaxWidth().magazineCard(radius = 22.dp)) {
                    if (track != null) {
                        MoreActionRow(
                            VeloIcons.Plus,
                            "재생목록에 추가",
                            null,
                            onClick = { onAddToPlaylist(track) }
                        )
                        RowDivider()
                        // A song already on this device has nothing to save (v2.3.0).
                        if (!track.isLocal) {
                            MoreActionRow(
                                VeloIcons.Download,
                                "오프라인 저장",
                                null,
                                onClick = { onDownload(track) }
                            )
                            RowDivider()
                        }
                        MoreActionRow(
                            VeloIcons.More,
                            "곡 더보기",
                            null,
                            onClick = { onTrackMore(track) }
                        )
                        if (!track.isLocal && QueuePlan.isPlayable(track)) {
                            RowDivider()
                            MoreActionRow(
                                VeloIcons.Video,
                                "영상으로 보기",
                                null,
                                onClick = onVideo
                            )
                        }
                    } else {
                        MoreActionRow(VeloIcons.More, "곡 정보 없음", "다시 재생해 주세요", onClick = {})
                    }
                }

                Spacer(Modifier.height(18.dp))
                PaneGroupLabel("대기열")
                Column(Modifier.fillMaxWidth().magazineCard(radius = 22.dp)) {
                    MoreActionRow(
                        VeloIcons.Wave,
                        "추천 항목 더보기",
                        null,
                        onClick = onRecommendations
                    )
                    RowDivider()
                    MoreActionRow(
                        VeloIcons.Queue,
                        "현재 재생 목록",
                        "${state.queue.size}곡",
                        onClick = onQueue
                    )
                    RowDivider()
                    MoreActionRow(
                        VeloIcons.Plus,
                        "플레이리스트로 저장",
                        null,
                        onClick = {
                            // The queue is only the part that has already been planned; the
                            // radio behind this song is the rest of "다음 추천". Both are
                            // gathered here, so one tap keeps everything that would play
                            // next - not just the handful already sitting in the queue
                            // (v2.0.0: saving only the queue looked like nothing happened
                            // on a fresh song, whose queue is still being filled).
                            val seed = track
                            scope.launch {
                                val inQueue = state.queue.drop(state.index + 1)
                                val wanted = (PlaylistBuilder.MAX_TRACKS - inQueue.size).coerceAtLeast(0)
                                val recommended = if (seed != null && wanted > 0) {
                                    runCatching { Radio.related(seed, limit = wanted) }
                                        .getOrDefault(emptyList())
                                } else emptyList()
                                val tracks = PlaylistBuilder.tracks(seed, inQueue + recommended)
                                if (tracks.isNotEmpty()) {
                                    val playlist = store.createPlaylist(
                                        PlaylistBuilder.name(seed),
                                        tracks.first()
                                    )
                                    tracks.drop(1).forEach { store.addToPlaylist(playlist.id, it) }
                                    savedMessage = "'${playlist.name}' 저장했습니다 · ${tracks.size}곡"
                                } else {
                                    savedMessage = "저장할 곡을 찾지 못했습니다"
                                }
                            }
                        }
                    )
                }

                savedMessage?.let { message ->
                    Spacer(Modifier.height(10.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.labelMedium,
                        color = Velo.Teal,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                }
                if (favorite) {
                    Spacer(Modifier.height(10.dp))
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

/** The small group title above each card of a player pane. */
@Composable
private fun PaneGroupLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.6.sp),
        color = Velo.PlayerInk.copy(alpha = 0.52f),
        modifier = Modifier.padding(start = 6.dp, bottom = 8.dp)
    )
}

/** The hairline between two rows of a player pane card. */
@Composable
private fun RowDivider() {
    DividerLine(Modifier.padding(start = 52.dp, end = 12.dp), alpha = 0.07f)
}

/**
 * The header every player pane shares: the artwork and the song, one tap back to the
 * cover, and the pane's own keys on the right.
 */
@Composable
private fun PlayerMiniHeader(
    track: Track?,
    title: String,
    subtitle: String?,
    onOpenCover: () -> Unit,
    onOpenArtist: (String) -> Unit = {},
    trailing: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            Modifier
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable(onClick = onOpenCover)
                .padding(end = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtImage(track?.thumbnail, Modifier.size(48.dp), corner = 12.dp, iconSize = 20.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp, lineHeight = 22.sp),
                    color = Velo.PlayerInk,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.5.sp),
                        color = Velo.PlayerInk.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable(enabled = subtitle.isNotBlank()) { onOpenArtist(subtitle) }
                            .padding(horizontal = 2.dp, vertical = 1.dp)
                    )
                }
            }
        }
        trailing()
    }
}

@Composable
private fun MoreToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = if (active) Velo.Text else Velo.Muted,
            modifier = Modifier.size(19.dp)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            title,
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
            color = Velo.Text,
            modifier = Modifier.weight(1f)
        )
        Text(
            value,
            style = MaterialTheme.typography.labelMedium,
            color = if (active) Velo.Text else Velo.Muted2
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .width(38.dp)
                .height(22.dp)
                .clip(CircleShape)
                .background(if (active) Velo.Text else Velo.Surface3)
                .padding(3.dp),
            contentAlignment = if (active) Alignment.CenterEnd else Alignment.CenterStart
        ) {
            Box(
                Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Velo.Bg)
            )
        }
    }
}

@Composable
private fun MoreActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String? = null,
    onClick: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = Velo.Muted, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.5.sp),
                color = Velo.Text
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Muted2,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Icon(VeloIcons.ChevronRight, null, tint = Velo.Muted2, modifier = Modifier.size(16.dp))
    }
}

// ---------------------------------------------------------------------------
// Recommendations
// ---------------------------------------------------------------------------

@Composable
private fun RecommendedPane(
    track: Track?,
    onBack: () -> Unit,
    onPlay: (List<Track>, Int) -> Unit
) {
    var items by remember(track?.id) { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember(track?.id) { mutableStateOf(true) }

    LaunchedEffect(track?.id) {
        val t = track ?: return@LaunchedEffect
        loading = true
        items = runCatching { Radio.related(t, 50) }.getOrDefault(emptyList())
        loading = false
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
    ) {
        PlayerMiniHeader(
            track = track,
            title = "추천 항목",
            subtitle = null,
            onOpenCover = onBack
        ) {
            if (items.isNotEmpty()) {
                Text(
                    "전체 재생",
                    style = MaterialTheme.typography.labelLarge,
                    color = Velo.Bg,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Velo.PlayerInk)
                        .clickable { onPlay(items, 0) }
                        .padding(horizontal = 13.dp, vertical = 8.dp)
                )
                Spacer(Modifier.width(8.dp))
            }
            RoundGlassButton(VeloIcons.Back, "더보기로", onBack, size = 38.dp, iconSize = 18.dp)
        }

        if (loading) {
            LoadingBox()
        } else if (items.isEmpty()) {
            EmptyBox(
                icon = VeloIcons.Wave,
                title = "추천을 가져오지 못했습니다",
                body = "네트워크가 잠시 막혔을 수 있습니다. 곡을 바꾸면 다시 시도합니다."
            )
        } else {
            // v2.15.13: 개수와 인덱스 접근이 같은 불변 스냅샷을 보게 하고, 줄어든 목록의
            // 옛 인덱스가 들어와도 IndexOutOfBounds로 죽지 않고 그 칸만 건너뛴다.
            val rows = items.toList()
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 12.dp)) {
                items(rows.size) { index ->
                    val item = rows.getOrNull(index) ?: return@items
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .pressScale(onClick = { onPlay(rows, index) }, scale = 0.985f)
                            .padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ArtImage(item.thumbnail, Modifier.size(48.dp), corner = 11.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title,
                                style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp),
                                color = Velo.PlayerInk.copy(alpha = 0.94f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                item.artist,
                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                                color = Velo.PlayerInk.copy(alpha = 0.52f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (item.durationSec > 0) {
                            Text(
                                formatTime(item.durationSec * 1000),
                                style = MaterialTheme.typography.labelSmall,
                                color = Velo.PlayerInk.copy(alpha = 0.36f)
                            )
                        }
                    }
                }
            }
        }
    }
}

// ===========================================================================
// 1.9.0 — the phone player's four views, and the cover's own flight
// ===========================================================================

// The phone player's pages and their order live in PlayerPages.kt: the player, 가사,
// 다음 재생, 아티스트 정보, then 자세히 last, and the row wraps both ways (v2.0.2).

/** What the four-view pager needs to draw a page, gathered so the call stays readable. */
private class PhoneCallbacks(
    val onView: (PlayerMode) -> Unit,
    val onClose: () -> Unit,
    val onToggleFavorite: (Track) -> Unit,
    val onOpenArtist: (String) -> Unit,
    val onMoreSheet: (Track) -> Unit,
    val onAddToPlaylist: (Track) -> Unit,
    val onDownload: (Track) -> Unit,
    val onOpenVideo: () -> Unit,
    val onChooseSource: (String) -> Unit,
    val onChooseAuto: () -> Unit,
    val onTranslateChanged: (Boolean) -> Unit,
    val onOffset: (Long) -> Unit,
    val onResetOffset: () -> Unit,
    val onRetry: () -> Unit,
    val onSeek: (Long) -> Unit,
    val onSeekLine: (Long) -> Unit,
    val onOpenAudio: () -> Unit
)

/**
 * The 4B bottom fade: the artwork melts into the field colour instead of ending on a hard
 * edge (v2.15.18). A multi-stop vertical gradient laid over the bottom of the hero - from
 * [PlayerFullBleed.FADE_START] of the hero down to its foot, where it is exactly the field.
 */
@Composable
private fun FullBleedFade(field: Color, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        val top = size.height * PlayerFullBleed.FADE_START
        val stops = PlayerFullBleed.fadeStops(field).map { (at, color) -> at to color }
        drawRect(
            brush = Brush.verticalGradient(
                *stops.toTypedArray(),
                startY = top,
                endY = size.height
            ),
            topLeft = Offset(0f, top),
            size = androidx.compose.ui.geometry.Size(size.width, (size.height - top).coerceAtLeast(1f))
        )
    }
}

/**
 * The 4B hero's picture (v2.15.20): the album artwork itself, edge to edge - from the very
 * top of the screen (behind the status bar) down to the hero's foot, and from the left edge
 * to the right edge with no margin. [ArtImage]'s ContentScale.Crop fills the whole band
 * whatever the cover's aspect is, so the top and the sides are full again (v2.15.19 had put
 * the square art under the header inside a blurred wash); the foot melts into [field]
 * through [FullBleedFade].
 *
 * Shared by the landed hero and the flying cover, so the hand-over at WaterFlow.LANDED is
 * the same picture pixel for pixel.
 */
@Composable
private fun FullBleedArt(
    url: String?,
    field: Color,
    modifier: Modifier = Modifier,
    layerAlpha: Float = 1f,
    layerScale: Float = 1f
) {
    Box(
        modifier.graphicsLayer {
            alpha = layerAlpha
            scaleX = layerScale
            scaleY = layerScale
        }
    ) {
        ArtImage(url, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 52.dp, lightweight = false)
        FullBleedFade(field, Modifier.fillMaxSize())
    }
}

/**
 * The full-bleed hero of the 4B cover: the hero band down to ~58% of the screen, edge to edge
 * from the very top of the screen, and the field fading in over its foot (v2.15.20). A song
 * change is a soft cross-fade with a small settle from 4% large - the long fast-out-slow-in
 * leave the square cover has always had (v2.6.0).
 */
@Composable
private fun FullBleedHero(
    track: Track?,
    playing: Boolean,
    modifier: Modifier = Modifier
) {
    val field = Velo.Field
    Box(modifier) {
        val shown = remember { mutableStateOf(track?.thumbnail) }
        val leaving = remember { mutableStateOf<String?>(null) }
        val fade = remember { Animatable(1f) }
        LaunchedEffect(track?.thumbnail) {
            if (shown.value != track?.thumbnail) {
                leaving.value = shown.value
                shown.value = track?.thumbnail
                fade.snapTo(0f)
                fade.animateTo(1f, tween(560, easing = FastOutSlowInEasing))
                leaving.value = null
            }
        }
        leaving.value?.let { old ->
            FullBleedArt(
                old,
                field,
                Modifier.fillMaxSize(),
                layerAlpha = 1f - fade.value,
                layerScale = 1f + 0.04f * fade.value
            )
        }
        FullBleedArt(
            shown.value,
            field,
            Modifier.fillMaxSize(),
            layerAlpha = if (leaving.value == null) 1f else 0.25f + 0.75f * fade.value,
            layerScale = 1.04f - 0.04f * fade.value
        )
        // The song's moving picture fills the hero the same way it filled the square cover
        // (v2.11.0): cropped, full strength, over the still artwork it replaces.
        CanvasVideoLoop(
            track = track,
            playing = playing,
            dim = 1f,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * The 4B cover header, drawn over the artwork: a chevron-down to close on the left, the
 * app's name centred, and the "..." key (the song's own sheet) on the right. All three
 * wear white ink over a thin black scrim (0.46 -> transparent) so they stay legible on a
 * bright cover as well as a dark one.
 */
@Composable
private fun Player4BHeader(
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    onClose: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier
) {
    // v2.15.20: the artwork now runs from the very top of the screen, so the header sits on
    // the raw cover, whatever its brightness. White ink over a thin black gradient scrim keeps
    // the keys and the title legible on a bright cover as well as on a dark one.
    // v2.15.27: the scrim (and the status bar area behind it) fades in and out on a smoothstep
    // tied to the sheet's progress - WaterFlow.topScrimAlpha - instead of switching on with
    // the page in one frame.
    val ink = Color.White
    val taps = remember { List(2) { TapTrigger() } }
    Box(
        modifier
            .fillMaxWidth()
    ) {
        // v2.15.30: the scrim is no longer the header's own height (status bar + 52dp, where
        // its bottom edge cut a visible line across the artwork - the listener's 6354
        // capture). It is 156dp tall with the eased multi-stop alpha (topScrimStops) so the
        // dark top melts into the cover with no boundary, and it still fades with the
        // sheet's progress (WaterFlow.topScrimAlpha) on an open or a close.
        Box(
            Modifier
                .fillMaxWidth()
                .height(PlayerFullBleed.TOP_SCRIM_HEIGHT_DP.dp)
                .graphicsLayer { alpha = WaterFlow.topScrimAlpha(flow.value) }
                .background(
                    Brush.verticalGradient(
                        *PlayerFullBleed.topScrimStops().toTypedArray()
                    )
                )
        )
        Row(
            Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .height(PlayerFullBleed.HEADER_HEIGHT_DP.dp)
                .padding(horizontal = PlayerFullBleed.HEADER_PAD_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(PlayerFullBleed.HEADER_KEY_DP.dp)
                    .clip(CircleShape)
                    .clickable {
                        taps[0].tap()
                        onClose()
                    },
                contentAlignment = Alignment.Center
            ) {
                VeloTapPopIcon(
                    VeloIcons.ChevronDown,
                    tint = ink,
                    trigger = taps[0].count,
                    modifier = Modifier.size(PlayerFullBleed.HEADER_ICON_DP.dp),
                    contentDescription = "닫기"
                )
            }
            Text(
                "VeloMusic",
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = PlayerFullBleed.HEADER_TITLE_SP.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = ink,
                maxLines = 1
            )
            Box(
                Modifier
                    .size(PlayerFullBleed.HEADER_KEY_DP.dp)
                    .clip(CircleShape)
                    .clickable {
                        taps[1].tap()
                        onMore()
                    },
                contentAlignment = Alignment.Center
            ) {
                VeloTapPopIcon(
                    VeloIcons.More,
                    tint = ink,
                    trigger = taps[1].count,
                    modifier = Modifier.size(PlayerFullBleed.HEADER_ICON_DP.dp),
                    contentDescription = "더보기"
                )
            }
        }
    }
}

/**
 * The 4B title row under the hero: the bold song title (Pretendard Bold) over the grey
 * artist name - never underlined - and, at the right, the thin line heart (outline <->
 * filled). The artist is the way to the artist page, as it has always been.
 *
 * v2.15.28: the row also reports its own bounds and keeps itself clear of the flying cover
 * (WaterFlow.pageTitleReveal): while the cover still crosses the row it is not drawn at all,
 * so its edge can never slice the title in half (v2.15.27 f_14.jpg). The tablet player and
 * any caller that hands no cover rect keeps the row at full ink.
 */
@Composable
private fun Player4BTitleRow(
    track: Track?,
    favorite: Boolean,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null,
    coverFrom: WfRect? = null,
    coverTo: WfRect? = null
) {
    val d = LocalDensity.current.density
    // v2.15.29: the reveal is measured on the title block itself (the same rectangle the
    // carrier cluster reads as MorphBounds.fullTitle), so the page's title ink and the
    // carrier's are exact complements of each other at every p.
    var titleRect by remember { mutableStateOf<WfRect?>(null) }
    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val f = flow
                val from = coverFrom
                val to = coverTo
                val r = titleRect
                alpha = if (f != null && from != null && to != null && r != null)
                    WaterFlow.pageTitleReveal(f.value, from, to, r, WaterFlow.TITLE_COVER_GAP_DP * d)
                else 1f
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier
                .weight(1f)
                // v2.15.27: the open page's title block is the flying words' destination.
                .onGloballyPositioned { c ->
                    val b = c.boundsInRoot()
                    val rect = WfRect(b.left, b.top, b.right, b.bottom)
                    titleRect = rect
                    MorphBounds.fullTitle = WfRect(b.left, b.top, b.right, b.bottom)
                }
        ) {
            Text(
                track?.title ?: "재생할 곡을 골라 주세요",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontSize = PlayerFullBleed.TITLE_SIZE_SP.sp,
                    lineHeight = PlayerFullBleed.TITLE_LINE_SP.sp,
                    letterSpacing = (-0.6).sp
                ),
                color = Velo.PlayerInk,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(PlayerFullBleed.ARTIST_GAP_DP.dp))
            val artist = track?.artist.orEmpty()
            Text(
                artist.ifBlank { "VeloMusic" },
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = PlayerFullBleed.ARTIST_SIZE_SP.sp),
                color = Velo.PlayerInk.copy(alpha = if (artist.isNotBlank()) 0.62f else 0.45f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = artist.isNotBlank()) { onOpenArtist(artist) }
            )
        }
        Spacer(Modifier.width(10.dp))
        // The thin line heart of 4B: a plain glyph, no glass chip behind it.
        val scale = remember { Animatable(1f) }
        val scope = rememberCoroutineScope()
        Box(
            Modifier
                .size(PlayerFullBleed.HEART_BOX_DP.dp)
                .graphicsLayer {
                    scaleX = scale.value
                    scaleY = scale.value
                }
                .clip(CircleShape)
                .clickable {
                    val t = track ?: return@clickable
                    onToggleFavorite(t)
                    scope.launch {
                        scale.snapTo(0.78f)
                        scale.animateTo(1f, spring(dampingRatio = 0.34f, stiffness = 520f))
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
                contentDescription = "좋아요",
                tint = if (favorite) Color(0xFFE0577C) else Velo.PlayerInk,
                modifier = Modifier.size(PlayerFullBleed.HEART_DP.dp)
            )
        }
    }
}

/**
 * The 4B bottom handle drawer: the sheet that sits on the foot of the cover page.
 *
 * It keeps the player's own gestures from the pill it replaces: a sideways flick turns one
 * page (left = forward), a flick upward opens the next page - 가사 from the cover - a tap
 * opens it too, and the page dots name every page of the tour with the current one filled
 * (a tap on a dot jumps straight to that page). Its sheet is [Velo.FieldSheet] with the
 * field's own ink, so it melts into the 4B background in both themes.
 *
 * v2.15.20: the drawer shows the live lyric preview again - the line being sung in bold with
 * the next line under it - where the old player's foot pill carried it (v2.15.17). The
 * fixed caption 「위로 쓸어올려 가사 · 대기열」 stands in only while there are no lyrics yet
 * (loading, or none found). The preview is plain text inside the same drawer box, so a tap
 * or an upward flick on it is still the drawer's own gesture and opens the lyrics page.
 */
@Composable
private fun Player4BDrawer(
    view: PhoneView,
    lyrics: Lyrics?,
    playhead: Playhead,
    onOpen: () -> Unit,
    onStep: (Int) -> Unit,
    onPick: (PhoneView) -> Unit
) {
    val currentStep by rememberUpdatedState(onStep)
    val currentOpen by rememberUpdatedState(onOpen)
    var travelled by remember { mutableFloatStateOf(0f) }
    var travelledY by remember { mutableFloatStateOf(0f) }
    var turnedAt by remember { mutableLongStateOf(0L) }
    val ink = Velo.PlayerInk
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val shape = RoundedCornerShape(
        topStart = PlayerFullBleed.DRAWER_RADIUS_DP.dp,
        topEnd = PlayerFullBleed.DRAWER_RADIUS_DP.dp
    )
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = PlayerPill.TOUCH_HEIGHT_DP.dp)
            .shadow(
                elevation = 18.dp,
                shape = shape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (Velo.isDark) 0.45f else 0.10f),
                spotColor = Color.Black.copy(alpha = if (Velo.isDark) 0.45f else 0.14f)
            )
            .clip(shape)
            .background(Velo.FieldSheet)
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        travelled = 0f
                        travelledY = 0f
                    },
                    onDragEnd = {
                        val step = PlayerPill.step(travelled)
                        val lift = PlayerPill.lifts(travelledY)
                        when {
                            step != 0 -> {
                                turnedAt = android.os.SystemClock.uptimeMillis()
                                currentStep(step)
                            }
                            lift -> {
                                turnedAt = android.os.SystemClock.uptimeMillis()
                                currentOpen()
                            }
                        }
                        travelled = 0f
                        travelledY = 0f
                    },
                    onDragCancel = {
                        travelled = 0f
                        travelledY = 0f
                    }
                ) { change, drag ->
                    change.consume()
                    travelled += drag.x
                    travelledY += drag.y
                }
            }
            .clickable {
                val since = android.os.SystemClock.uptimeMillis() - turnedAt
                if (PlayerPill.isTap(since)) currentOpen()
            }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = PlayerFullBleed.DRAWER_BOTTOM_DP.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(PlayerFullBleed.DRAWER_TOP_DP.dp))
            Box(
                Modifier
                    .width(PlayerFullBleed.DRAWER_HANDLE_W_DP.dp)
                    .height(PlayerFullBleed.DRAWER_HANDLE_H_DP.dp)
                    .clip(CircleShape)
                    .background(ink.copy(alpha = 0.16f))
            )
            val previewLines = lyrics?.lines?.takeIf { it.isNotEmpty() }
            if (previewLines != null) {
                // v2.15.20: the lyrics have arrived (already cleaned by LyricMeta.clean):
                // show the line being sung and the one after it.
                // v2.15.23: the preview's own window now carries FADE_TOP_DP / FADE_BOTTOM_DP
                // of fog above and below the two lines; the spacers give that air back, so
                // the drawer keeps exactly its old height.
                Spacer(Modifier.height((PlayerFullBleed.DRAWER_LYRIC_TOP_DP - LyricRollSpec.FADE_TOP_DP).dp))
                Player4BLyricPreview(lines = previewLines, playhead = playhead)
                Spacer(Modifier.height((PlayerFullBleed.DRAWER_LYRIC_BOTTOM_DP - LyricRollSpec.FADE_BOTTOM_DP).dp))
            } else {
                Spacer(Modifier.height(12.dp))
                Text(
                    "위로 쓸어올려 가사 · 대기열",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = PlayerFullBleed.DRAWER_CAPTION_SP.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = ink.copy(alpha = 0.86f),
                    maxLines = 1
                )
                Spacer(Modifier.height(10.dp))
            }
            // One dot per page of the tour (PlayerPages.order); the current page filled.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val order = PlayerPages.order
                order.forEach { page ->
                    val active = page == view
                    Box(
                        Modifier
                            .size(PlayerFullBleed.DOT_BOX_DP.dp)
                            .clip(CircleShape)
                            .clickable { onPick(page) },
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .size(
                                    (if (active) PlayerFullBleed.DOT_ACTIVE_DP else PlayerFullBleed.DOT_IDLE_DP).dp
                                )
                                .clip(CircleShape)
                                .background(if (active) ink else ink.copy(alpha = 0.22f))
                        )
                    }
                }
            }
        }
    }
}

/**
 * The live lyric preview on the 4B cover's bottom drawer (v2.15.20).
 *
 * It brings back what the foot pill of the pre-4B player showed (v2.15.17): the lyric line
 * being sung right now, in bold at full ink, with the next line trailing under it in a
 * lighter tone. Every line has already been through `LyricMeta.clean`, so the credit block
 * and the title heading never appear here. A new line rises into place; the ink is the
 * field's own [Velo.PlayerInk], which the pastel / deep field of the cover keeps readable.
 *
 * It is laid out inside the drawer box and is not clickable itself: a tap or an upward flick
 * on it reaches the drawer's own gesture and opens the lyrics page as before.
 *
 * v2.15.22 - the rolling promotion: the two lines no longer cross-fade apart. One fixed-height
 * clipped window ([LyricRollSpec.HEIGHT_DP]) holds the leaving line, the singing line and the
 * next line, and one progress [0..1] moves them: the next line that was waiting under the
 * singing line rises into the top slot, grows from 12.5sp to 15sp and turns from half ink to
 * full ink; the old singing line leaves upward; a new next line rolls up from below. The
 * progress is read inside each row's graphics layer, so a frame of the roll only moves the
 * three layers - nothing recomposes - and once the roll lands the top row is the same
 * [DrawerWordLine] word sweep as before.
 *
 * v2.15.23 - no more blink. Three things made the roll read as a flicker and are gone:
 *  - the window keeps [LyricRollSpec.FADE_TOP_DP] of air above the singing line and
 *    [LyricRollSpec.FADE_BOTTOM_DP] below the next one, drawn in an offscreen layer with a
 *    vertical `BlendMode.DstIn` mask that fades both edges to nothing - the leaving line melts
 *    into the top fog instead of being cut at a hard clip edge;
 *  - the leaving line fades on its own slow-start veil ([LyricRollSpec.outgoingAlpha]) over
 *    the whole roll, shrinking a hair and blurring in whole steps as it goes (no render
 *    effect rebuilt per frame, no ink dropping in the first frames);
 *  - the first composed frame after the singing line moves on is already at the roll's start
 *    ([starting]): the new line never flashes at the top slot at full ink for one frame
 *    before the clock snaps back to the second slot.
 */
@Composable
private fun Player4BLyricPreview(
    lines: List<LyricLine>,
    playhead: Playhead,
    modifier: Modifier = Modifier
) {
    val ink = Velo.PlayerInk
    // The clock is read inside derivedStateOf: only a change of line recomposes the preview,
    // never the playhead's own frame clock (the same rule as the lyrics page's highlight).
    val index by remember(lines) {
        androidx.compose.runtime.derivedStateOf {
            if (lines.isEmpty()) -1 else Lrc.activeIndex(lines, playhead.lyricMs)
        }
    }
    // Before the first line's stamp the opening line comes up, the way it will be sung.
    val shown = if (index < 0) 0 else index
    val style = MaterialTheme.typography.titleMedium.copy(
        fontSize = PlayerFullBleed.DRAWER_LYRIC_SP.sp,
        lineHeight = PlayerFullBleed.DRAWER_LYRIC_LINE_SP.sp,
        fontWeight = FontWeight.Bold
    )
    val nextStyle = MaterialTheme.typography.bodyMedium.copy(
        fontSize = PlayerFullBleed.DRAWER_NEXT_SP.sp,
        lineHeight = PlayerFullBleed.DRAWER_NEXT_LINE_SP.sp
    )
    // The roll's own clock: 1 at rest, 0 -> 1 over [LyricRollSpec.DURATION_MS] on the
    // soft-start long-settle curve whenever the singing line moves on. `leaving` is the line
    // it moved on from - drawn above and pushed out while the new one takes its place.
    val roll = remember { Animatable(1f) }
    // v2.15.23: the leaving line's own veil, 0 -> 1 straight over the same roll. The fade
    // curve itself is [LyricRollSpec.outgoingAlpha] (slow start, soft landing), so the old
    // line no longer drops most of its ink in the first frames.
    val veil = remember { Animatable(0f) }
    var settled by remember { mutableStateOf(shown) }
    var leaving by remember { mutableStateOf<Int?>(null) }
    val shownNow = rememberUpdatedState(shown)
    LaunchedEffect(shown) {
        val from = settled
        if (from == shown) return@LaunchedEffect
        leaving = from
        settled = shown
        roll.snapTo(0f)
        veil.snapTo(0f)
        coroutineScope {
            launch { veil.animateTo(1f, tween(LyricRollSpec.DURATION_MS, easing = LinearEasing)) }
            roll.animateTo(1f, tween(LyricRollSpec.DURATION_MS, easing = LyricRollSpec.EASING))
        }
        leaving = null
    }
    // v2.15.23: for the first composed frame after `shown` moves on - before the effect above
    // has snapped the clocks - the roll is treated as already at its start: the new line sits
    // in the second slot at half ink instead of flashing at the top slot at full ink for one
    // frame and jumping back down.
    val starting = settled != shown
    val leavingLine = if (starting) settled else leaving
    // The leaving line's blur, in whole steps: the derived state only changes twice a roll, so
    // the composition (and the render effect behind Modifier.blur) is not rebuilt per frame.
    val leavingBlur by remember {
        androidx.compose.runtime.derivedStateOf {
            LyricRollSpec.outgoingBlurDp(if (settled != shownNow.value) 0f else veil.value)
        }
    }
    Box(
        modifier
            .fillMaxWidth()
            .height(LyricRollSpec.WINDOW_DP.dp)
            .clipToBounds()
            // v2.15.23: the fog. The window is drawn into an offscreen layer and a vertical
            // DstIn mask fades its top and bottom edges to nothing. The resting lines sit at
            // full ink inside the mask's solid span (FADE_TOP_DP .. FADE_TOP_DP + HEIGHT_DP);
            // a line leaving upward dissolves through the top band instead of being cut.
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        LyricRollSpec.FADE_TOP_DP / LyricRollSpec.WINDOW_DP to Color.Black,
                        (LyricRollSpec.FADE_TOP_DP + LyricRollSpec.HEIGHT_DP) / LyricRollSpec.WINDOW_DP to Color.Black,
                        1f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
    ) {
        Box(Modifier.fillMaxWidth().padding(top = LyricRollSpec.FADE_TOP_DP.dp)) {
            // 1) The line that just stopped being sung leaves upward as the next one takes over.
            //    Keyed by its own index, so a new roll never reuses the old row's state.
            leavingLine?.let { old ->
                key(old) {
                    Text(
                        lines.getOrNull(old)?.text.orEmpty(),
                        style = style,
                        color = ink.copy(alpha = 0.94f),
                        maxLines = 1,
                        textAlign = TextAlign.Center,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 28.dp)
                            .graphicsLayer {
                                val p = if (settled != shown) 0f else roll.value
                                val fade = if (settled != shown) 0f else veil.value
                                translationY = LyricRollSpec.outgoingRiseDp(p) * density
                                val sc = LyricRollSpec.outgoingScale(fade)
                                scaleX = sc
                                scaleY = sc
                                alpha = LyricRollSpec.outgoingAlpha(fade)
                                transformOrigin = TransformOrigin(0.5f, 0.5f)
                            }
                            // v2.15.23: a light blur that grows in whole steps as the line
                            // melts into the fog (no-op below Android 12).
                            .blur(leavingBlur.dp, BlurredEdgeTreatment.Unbounded)
                    )
                }
            }
            // 2) The singing line: the row that was waiting under it - same index, same node -
            //    rises from the second slot into the first, grows and turns to full ink.
            key(shown) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 28.dp)
                        .graphicsLayer {
                            val p = if (settled != shown) 0f else roll.value
                            translationY = LyricRollSpec.activeRiseDp(p) * density
                            val sc = LyricRollSpec.activeScale(p)
                            scaleX = sc
                            scaleY = sc
                            alpha = LyricRollSpec.activeAlpha(p)
                            transformOrigin = TransformOrigin(0.5f, 0.5f)
                        }
                ) {
                    val line = lines.getOrNull(shown)
                    if (line != null && line.hasWords && DrawerSweep.ranges(line) != null) {
                        // v2.15.21: a line with word timings is sung word by word - the sung words
                        // and the word being sung in full ink, the rest dimmed.
                        DrawerWordLine(line = line, playhead = playhead, ink = ink, style = style)
                    } else {
                        // A line-timed (or plain) lyric keeps the line-level bold preview.
                        Text(
                            line?.text.orEmpty(),
                            style = style,
                            color = ink.copy(alpha = 0.94f),
                            maxLines = 1,
                            textAlign = TextAlign.Center,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            // 3) The new next line rolls up from below the fog into the second slot.
            val nextIndex = shown + 1
            key(nextIndex) {
                Text(
                    lines.getOrNull(nextIndex)?.takeIf { it.text.isNotBlank() }?.text.orEmpty(),
                    style = nextStyle,
                    color = ink.copy(alpha = 0.50f),
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = (LyricRollSpec.ACTIVE_LINE_DP + LyricRollSpec.GAP_DP).dp, start = 28.dp, end = 28.dp)
                        .graphicsLayer {
                            val p = if (settled != shown) 0f else roll.value
                            translationY = LyricRollSpec.incomingRiseDp(p) * density
                            alpha = LyricRollSpec.incomingAlpha(p)
                        }
                )
            }
        }
    }
}

/**
 * The 4B drawer's line being sung, word by word (v2.15.21).
 *
 * The same line is drawn twice on top of itself: underneath in the dim tone of a word not
 * sung yet ([PlayerFullBleed.DRAWER_LYRIC_DIM_ALPHA]), above in the full ink of [ink], the
 * upper copy clipped to the edge the singing has reached ([DrawerSweep.edgePx]). Everything
 * before the edge - the words already sung and the part of the word being sung - shows in
 * full ink; everything after it stays dimmed. The playhead is read inside the draw lambda of
 * [drawWithContent], so a frame of the song only redraws this one text: no recomposition and
 * no annotated string is built for the 30-60 colour steps a second.
 *
 * When the line carries no word timing (or its tokens cannot be mapped onto the text) the
 * caller draws the plain line-level bold preview instead, so the drawer never goes empty.
 */
@Composable
private fun DrawerWordLine(
    line: LyricLine,
    playhead: Playhead,
    ink: Color,
    style: TextStyle,
    modifier: Modifier = Modifier
) {
    val dim = ink.copy(alpha = PlayerFullBleed.DRAWER_LYRIC_DIM_ALPHA)
    // The layout of the dim copy: the upper copy is laid out with the same constraints, so
    // its glyphs sit at the same x, and the edge is measured on this one.
    var layout by remember(line.text) { mutableStateOf<androidx.compose.ui.text.TextLayoutResult?>(null) }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            line.text,
            style = style,
            color = dim,
            maxLines = 1,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            line.text,
            style = style,
            color = ink,
            maxLines = 1,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .fillMaxWidth()
                .drawWithContent {
                    val l = layout ?: return@drawWithContent
                    if (line.text.isEmpty()) return@drawWithContent
                    val lastIndex = line.text.lastIndex
                    // The clock is read here, in the draw phase: each frame re-runs this
                    // lambda only, never the composition around it.
                    val place = DrawerSweep.place(line, playhead.lyricMs) ?: return@drawWithContent
                    val edge = DrawerSweep.edgePx(
                        place,
                        left = { i -> l.getBoundingBox(i.coerceIn(0, lastIndex)).left },
                        right = { i -> l.getBoundingBox(i.coerceIn(0, lastIndex)).right },
                        width = l.size.width.toFloat()
                    )
                    if (edge <= 0f) return@drawWithContent
                    clipRect(right = edge) { this@drawWithContent.drawContent() }
                }
        )
    }
}

/**
 * The cover, flying from the mini player's own tile up to the 4B full-bleed hero (v2.15.18).
 *
 * It is drawn once at the hero's size and then moved and scaled by a graphics layer that
 * reads the flow clock itself: no frame of an open or a close recomposes this node or lays
 * anything out again, which is what keeps a slow 0.50x drag at sixty frames. The tile's
 * 10dp corner melts into the hero's square edge as it grows; the artwork is laid out at the
 * hero itself (a full-width ContentScale.Crop), so at rest it is the same picture the page
 * draws underneath and the hand-over at WaterFlow.LANDED cannot be seen. From LANDED on the
 * page's own hero is the cover; the flying copy comes back only when the sheet leaves.
 */
@Composable
private fun FlyingCover(
    track: Track?,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    miniCover: WfRect,
    fullCover: WfRect,
    density: Float,
    field: Color,
    /** v2.15.22: the look it lands on decides its resting corner and what it draws. */
    style: PlayerStyle = PlayerStyle.FullBleed
) {
    if (fullCover.isEmpty) return
    val fullW = fullCover.width
    val fullH = fullCover.height
    // At rest: the 4B hero is square, the classic cover keeps its 26dp corners, and the
    // vinyl cover IS the round centre label of the record (a circle at half its side).
    val restRadiusDp = when (style) {
        PlayerStyle.FullBleed -> PlayerFullBleed.HERO_RADIUS_DP
        PlayerStyle.Classic -> MagazineSpec.COVER_RADIUS_DP
        PlayerStyle.Vinyl -> (fullW / density) / 2f
    }
    Box(
        Modifier
            .size((fullW / density).dp, (fullH / density).dp)
            .graphicsLayer {
                val raw = flow.value
                // v2.15.24: one opaque cover for the whole move. It is alpha 1 from the bar to
                // the hero (only the first 0.04 hands over from the real bar's tile,
                // WaterFlow.cardAlpha - no cross-fade), and steps aside at LANDED, where the
                // page's own hero is the very same rectangle and the very same picture.
                alpha = if (raw >= WaterFlow.LANDED) 0f else WaterFlow.cardAlpha(raw)
                // v2.15.26: one straight diagonal flight for every look. The cover's rect is
                // the plain lerp from the mini player's own tile (p = 0) to its landing rect
                // (p = 1) - the 4B hero, the classic square or the vinyl label. The v2.15.25
                // full-width lock (a banner that went straight down and swept left in the
                // last 0.15) is gone: the centre now moves along the line between the two
                // centres at every frame (WaterFlow.coverFlightRect).
                val rect = WaterFlow.coverFlightRect(miniCover, fullCover, raw)
                scaleX = (rect.width / fullW).coerceIn(0.001f, 2f)
                scaleY = (rect.height / fullH).coerceIn(0.001f, 2f)
                translationX = rect.centerX - fullW / 2f
                translationY = rect.centerY - fullH / 2f
            }
            .drawWithContent {
                val f = WaterFlow.clamp01(flow.value)
                // 10dp at the bar's tile, melting to the look's resting corner in step with
                // the rectangle (5dp at the halfway frame of the full-bleed hero). The layer
                // scales the box to the frame's rect, so the corner is worked out in the
                // box's own pixels from that frame's own width.
                val rect = WaterFlow.coverFlightRect(miniCover, fullCover, f)
                val shown = (rect.width / fullW).coerceIn(0.001f, 2f)
                val radius = (WaterFlow.lerp(WaterFlow.COVER_RADIUS_DP, restRadiusDp, f) * density) / shown
                val path = Path().apply {
                    addRoundRect(
                        RoundRect(
                            left = 0f,
                            top = 0f,
                            right = size.width,
                            bottom = size.height,
                            cornerRadius = CornerRadius(radius, radius)
                        )
                    )
                }
                clipPath(path) { this@drawWithContent.drawContent() }
            }
    ) {
        // The same artwork in every look (ContentScale.Crop). The 4B hero also carries its
        // foot fade: 0 at the bar (the plain thumbnail the bar itself draws) and 1 as it
        // lands (the hero's own picture, FullBleedArt), so both hand-overs are the same
        // pixels. The fade is read in its own layer - no frame recomposes it.
        if (style == PlayerStyle.FullBleed) {
            ArtImage(track?.thumbnail, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 52.dp, lightweight = false)
            FullBleedFade(
                field,
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = WaterFlow.coverFadeAlpha(flow.value) }
            )
            // v2.15.32: the hero's top dim is already on the flying cover, easing in across
            // the whole move (WaterFlow.topScrimAlpha). Before, the dark band was the page
            // layer's scrim UNDER this cover: it was hidden while the cover passed, then at
            // LANDED the cover stepped aside and the full dark band appeared on top of the
            // hero in one frame (on a bright cover, a hard pop). Now the cover carries the
            // very same gradient and at the landing frame the page's scrim takes over on the
            // same pixels - nothing changes on screen.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(PlayerFullBleed.TOP_SCRIM_HEIGHT_DP.dp)
                    .graphicsLayer { alpha = WaterFlow.topScrimAlpha(flow.value) }
                    .background(
                        Brush.verticalGradient(
                            *PlayerFullBleed.topScrimStops().toTypedArray()
                        )
                    )
            )
        } else {
            ArtImage(track?.thumbnail, Modifier.fillMaxSize(), corner = 0.dp, iconSize = 40.dp)
        }
    }
}

/** The bar's words, flying up into the player's own row (gone by halfway open). */
@Composable
private fun FlyingWords(
    track: Track,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    miniParts: Map<MorphPart, WfRect>,
    fullParts: Map<MorphPart, WfRect>,
    density: Float
) {
    val from = miniParts[MorphPart.TEXT] ?: return
    val to = fullParts[MorphPart.TEXT] ?: return
    // The words live for the whole move: they hold the page's place while the page fades,
    // then travel with the card to the bar and hand over to the bar's own row in the last
    // tenth. No frame is left without a title, and none draws two (v2.5.0).
    val f = flow.value
    val travel = WaterFlow.partTravel(f)
    val textRect = MorphSpec.partRect(MorphPart.TEXT, miniParts, fullParts, travel) ?: return
    val scale = lerpF(0.58f, 1f, travel)
    // On the bar the words are the mini player's own: dark ink on the light card. They
    // take the player's white as the card grows (v2.0.2).
    val ink = androidx.compose.ui.graphics.lerp(Velo.PlayerInk, Velo.Text, WaterFlow.miniInk(f))
    Column(
        Modifier
            .offset { IntOffset(textRect.left.roundToInt(), textRect.top.roundToInt()) }
            .width(with(androidx.compose.ui.platform.LocalDensity.current) { textRect.width.toDp() })
            .graphicsLayer {
                alpha = WaterFlow.partAlpha(flow.value)
                transformOrigin = TransformOrigin(0f, 0.5f)
                scaleX = scale
                scaleY = scale
            }
    ) {
        Text(
            track.title,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 25.sp, lineHeight = 30.sp),
            color = ink,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            // The bar's line is "artist — album"; the page's is the artist alone. The
            // string is the same on both ends so the hand-over has nothing to swap.
            listOfNotNull(track.artist.takeIf { it.isNotBlank() }, track.album)
                .joinToString(" — "),
            // 19sp before the block's own 0.58 scale at the bar: the line the bar draws is
            // 11.5sp, so the hand-over at the very end changes size by a hair, not by a
            // third (v2.5.0).
            style = MaterialTheme.typography.bodyLarge.copy(fontSize = 19.sp),
            color = ink.copy(alpha = 0.72f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/** The three keys, growing from the bar's own into the page's (gone by halfway open). */
@Composable
private fun FlyingKeys(
    playing: Boolean,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    miniParts: Map<MorphPart, WfRect>,
    fullParts: Map<MorphPart, WfRect>,
    density: Float
) {
    val f = flow.value
    // The keys travel with the words on the same clock and hand over to the bar's own keys
    // in its last tenth (v2.5.0).
    val travel = WaterFlow.partTravel(f)
    // On the bar the keys are the mini player's: dark glyphs, no chip behind them, and no
    // previous key. The chip and the white ink belong to the flight, so they leave with it
    // (v2.0.2).
    val chip = WaterFlow.keyChipAlpha(f)
    val ink = androidx.compose.ui.graphics.lerp(Velo.PlayerInk, Velo.Text, WaterFlow.miniInk(f))
    val previousAlpha = WaterFlow.previousKeyAlpha(f)
    listOf(
        MorphPart.PREVIOUS to VeloIcons.Previous,
        MorphPart.PLAY to if (playing) VeloIcons.Pause else VeloIcons.Play,
        MorphPart.NEXT to VeloIcons.Next
    ).forEach { (part, icon) ->
        val rect = MorphSpec.partRect(part, miniParts, fullParts, travel) ?: return@forEach
        Box(
            Modifier
                .offset { IntOffset(rect.left.roundToInt(), rect.top.roundToInt()) }
                .size(with(androidx.compose.ui.platform.LocalDensity.current) { rect.width.toDp() })
                .graphicsLayer {
                    val grow = 1f + (MorphSpec.partGrow(f) - 1f) * travel
                    alpha = WaterFlow.partAlpha(f) *
                        if (part == MorphPart.PREVIOUS) previousAlpha else 1f
                    scaleX = if (part == MorphPart.PLAY) grow else 1f
                    scaleY = scaleX
                }
                .clip(CircleShape)
                .background(Velo.PlayerControl.copy(alpha = chip)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                null,
                tint = ink,
                modifier = Modifier.size(with(androidx.compose.ui.platform.LocalDensity.current) { (rect.width * 0.4f).toDp() })
            )
        }
    }
}

/**
 * v2.15.27: the mini player's words and keys as ONE morphing cluster (Mochy-Music
 * `MiniSongInfo` + `MiniPlayerButton`, clean-room).
 *
 * v2.15.30: the moving carrier is the WORDS ONLY (title + artist).
 *
 * The listener's report on v2.15.29's close (work/_vid_6350 frames 19..24):
 * "애니메이션에서 일단 컨트롤 버튼은 굳이 움직이지 않아도 돼 애니메이션 닫을때를 한번 봐바
 * 위치가 중구난방이야". The carrier used to carry the play and next keys as well and drag them
 * from the card's foot to the page anchors - during the fold the play/next keys sat at the
 * card's bottom-right corner, far from the page's own keys fading behind them: scattered.
 * Now the keys NEVER travel:
 *
 *  - the open page's own transport keys (PlayerTransport / ClassicTransport) stay exactly
 *    where they are laid out and fade out in place with the page layer (pageLayerAlpha);
 *  - the real mini player's own play / next keys stay exactly where the bar is laid out and
 *    fade in in place with the bar hand-over (1 - cardAlpha) at p < 0.04;
 *  - the two windows do not overlap (0.55..0.90 vs 0..0.04), so no frame draws two sets of
 *    keys at two places.
 *
 * The words stay as the ONE carrier of the title and artist for the whole move, exactly as
 * v2.15.29 built them: at p = 0 they sit on the real bar's text block (miniTextRect); they
 * ride under the wide cover and around its bottom-right corner to sit beside the tile as it
 * becomes the small square (carrierTitleRect - never sharing a pixel with the cover); and
 * their ink is cardAlpha(p) * carrierAlpha(p) - the exact complement of the page's own title
 * reveal - so the title is whole at every p and the final 0.04 hand-over is the same
 * crossfade as the card itself.
 */
@Composable
private fun MorphingMiniRow(
    state: PlayerState,
    track: Track,
    card: WfRect,
    coverFrom: WfRect,
    coverTo: WfRect,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    density: Float,
    style: PlayerStyle = PlayerStyle.FullBleed,
    screen: WfRect = card,
    header: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null
) {
    if (card.isEmpty) return
    // v2.15.31: the p = 0 rectangle of the travelling title is the bar's OWN measured
    // title/artist Column (FlowBounds.miniText, written by MiniPlayer's onGloballyPositioned
    // with the same resting-dock gate as the card and the tile) - the layout estimate
    // (WaterFlow.miniTextRect) is only the cold-start fallback before the bar ever measured.
    val estimatedMiniText = remember(card, density) { WaterFlow.miniTextRect(card, density) }
    val miniText = FlowBounds.miniText ?: estimatedMiniText
    val gapPx = WaterFlow.TITLE_COVER_GAP_DP * density
    val vertFeatherPx = WaterFlow.CARRIER_VERT_FEATHER_DP * density
    val p = flow.value
    val t = WaterFlow.carrierTravel(p)
    val fullTitle = MorphBounds.fullTitle
    val classic = style == PlayerStyle.Classic

    val carrierOwn = if (fullTitle != null) WaterFlow.carrierAlpha(p, coverFrom, coverTo, fullTitle, gapPx) else 1f
    val clusterAlpha = WaterFlow.cardAlpha(p) * carrierOwn * (1f - (header?.value ?: 0f)).coerceIn(0f, 1f)

    // Typography: the bar's own styles at p = 0 (titleMedium 14.5sp SemiBold / bodyMedium
    // 11.5sp), the look's open-page styles at p = 1 (4B / 바이닐 27sp Bold + 15sp artist,
    // 클래식 25sp Bold + 14sp artist) - lerped on the same travel clock.
    val barTitle = MaterialTheme.typography.titleMedium
    val barArtist = MaterialTheme.typography.bodyMedium
    val titleSize = WaterFlow.lerp(14.5f, if (classic) 25f else PlayerFullBleed.TITLE_SIZE_SP, t)
    val titleLine = WaterFlow.lerp(21f, if (classic) 31f else PlayerFullBleed.TITLE_LINE_SP, t)
    val titleSpace = WaterFlow.lerp(-0.1f, if (classic) -0.5f else -0.6f, t)
    val titleWeight = FontWeight(WaterFlow.lerp(600f, 700f, t).roundToInt())
    val artistSize = WaterFlow.lerp(11.5f, if (classic) 14f else PlayerFullBleed.ARTIST_SIZE_SP, t)
    val artistGap = WaterFlow.lerp(0f, if (classic) 3f else PlayerFullBleed.ARTIST_GAP_DP, t)
    val titleColor = androidx.compose.ui.graphics.lerp(Velo.Text, Velo.PlayerInk, t)
    val artistName = track.artist.orEmpty()
    val albumName = track.album.orEmpty()
    val artistBlank = artistName.isBlank()
    val artistTargetAlpha = if (classic) {
        if (artistBlank) 0.56f else 0.78f
    } else {
        if (artistBlank) 0.45f else 0.62f
    }
    val artistColor = androidx.compose.ui.graphics.lerp(Velo.Muted, Velo.PlayerInk.copy(alpha = artistTargetAlpha), t)
    val albumSpanColor = artistColor.copy(alpha = artistColor.alpha * (1f - t).coerceIn(0f, 1f))
    val artistLine = buildAnnotatedString {
        append(artistName)
        val rest = if (artistName.isNotBlank()) {
            if (albumName.isNotBlank()) " — " + albumName else ""
        } else albumName
        if (rest.isNotEmpty()) {
            pushStyle(SpanStyle(color = albumSpanColor))
            append(rest)
            pop()
        }
    }

    Box(Modifier.fillMaxSize().graphicsLayer { alpha = clusterAlpha }) {
        // The words: the bar's title over "artist — album", moved and grown to the page's
        // own title block as p runs 0 -> 1, always clear of the cover (carrierTitleRect:
        // under the wide cover, then around its corner beside the tile - 0px overlap).
        Box(
            Modifier
                .morphPlace {
                    val f = flow.value
                    val cover = WaterFlow.coverFlightRect(coverFrom, coverTo, f)
                    WaterFlow.carrierTitleRect(
                        miniText, fullTitle ?: miniText, cover, gapPx, vertFeatherPx, f
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text(
                    track.title,
                    style = barTitle.copy(
                        fontSize = titleSize.sp,
                        lineHeight = titleLine.sp,
                        letterSpacing = titleSpace.sp,
                        fontWeight = titleWeight
                    ),
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(artistGap.dp))
                Text(
                    artistLine,
                    style = barArtist.copy(fontSize = artistSize.sp),
                    color = artistColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * The folded mini bar's own two keys (play/pause and next) drawn on the sheet's card for the
 * whole move (v2.15.32).
 *
 * They are the exact boxes [MiniPlayerRow]'s two IconAction keys occupy, pinned to the card's
 * foot ([WaterFlow.barKeyRect]: 40dp box, play centre 72dp / next centre 32dp from the card's
 * right, 32dp above its bottom - which is the bar's centre line at rest). At p = 0 the card's
 * rectangle is the resting dock, so these land on the real bar's keys to the pixel; the sheet
 * and the bar swap on the same [WaterFlow.barKeyAlpha] / [WaterFlow.miniBarHandover] complement
 * as the card itself. They cross-fade with the page layer's own transport keys (alpha =
 * cardAlpha * (1 - pageLayerAlpha)), so on a close the page's keys leave in place while these
 * are already on the card, and on an open they hand over once the page's keys are whole. No
 * frame of the move is left without keys and none pops in at the end.
 */
@Composable
private fun MorphingBarKeys(
    state: PlayerState,
    card: WfRect,
    screen: WfRect,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    density: Float,
    header: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null
) {
    val context = LocalContext.current
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = WaterFlow.barKeyAlpha(flow.value) * (1f - (header?.value ?: 0f)).coerceIn(0f, 1f) }
    ) {
        // Play / pause: the bar's 24dp glyph in its 40dp box, Velo.Text ink.
        Box(
            Modifier
                .morphPlace {
                    WaterFlow.barKeyRect(
                        WaterFlow.foldCardRect(card, screen, flow.value),
                        density,
                        next = false
                    )
                }
                .clip(CircleShape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    PlaybackManager.playPause(context)
                },
            contentAlignment = Alignment.Center
        ) {
            VeloIconGlyph(
                if (state.playing) VeloIcons.Pause else VeloIcons.Play,
                Velo.Text,
                0,
                size = 24.dp,
                contentDescription = if (state.playing) "일시정지" else "재생"
            )
        }
        // Next: the bar's 22dp glyph in its 40dp box.
        Box(
            Modifier
                .morphPlace {
                    WaterFlow.barKeyRect(
                        WaterFlow.foldCardRect(card, screen, flow.value),
                        density,
                        next = true
                    )
                }
                .clip(CircleShape)
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    PlaybackManager.next()
                },
            contentAlignment = Alignment.Center
        ) {
            VeloIconGlyph(
                VeloIcons.Next,
                Velo.Text,
                0,
                size = 22.dp,
                contentDescription = "다음 곡"
            )
        }
    }
}

/**
 * Lays its child out at a full-screen box and places it on the rectangle [rect] returns,
 * read in the layout pass - the Compose equivalent of Mochy's `morphLayout`, so the flying
 * words resize and move without recomposing their composable every frame.
 */
private fun Modifier.morphPlace(rect: () -> WfRect): Modifier = this.layout { measurable, constraints ->
    val r = rect()
    val w = r.width.roundToInt().coerceAtLeast(1)
    val h = r.height.roundToInt().coerceAtLeast(1)
    val placeable = measurable.measure(androidx.compose.ui.unit.Constraints.fixed(w, h))
    layout(constraints.maxWidth, constraints.maxHeight) {
        placeable.place(r.left.roundToInt(), r.top.roundToInt())
    }
}

/** The small quality badge the reference prints beside the title ("OPUS", "AAC"). */
@Composable
private fun QualityBadge(trackId: String?, onOpenAudio: (() -> Unit)? = null) {
    var label by remember(trackId) { mutableStateOf<String?>(null) }
    LaunchedEffect(trackId) {
        label = trackId?.let { runCatching { StreamResolver.codecLabel(it) }.getOrNull() }
    }
    val text = label ?: return
    Row(
        Modifier
            .clip(RoundedCornerShape(7.dp))
            .then(if (onOpenAudio != null) Modifier.clickable(onClick = onOpenAudio) else Modifier)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.38f), RoundedCornerShape(7.dp))
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            VeloIcons.Volume,
            contentDescription = "음질 설정",
            tint = Velo.PlayerInk.copy(alpha = 0.8f),
            modifier = Modifier.size(10.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, letterSpacing = 0.4.sp),
            color = Velo.PlayerInk.copy(alpha = 0.8f)
        )
    }
}

/** Three dots while the words are on their way, and through the track's opening. */
@Composable
private fun LyricDots(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "lyricDots")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart),
        label = "dotsPhase"
    )
    Row(modifier, horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val wave = sin((phase * 2f * PI.toFloat()) - i * 0.9f)
            val a = 0.30f + 0.55f * ((wave + 1f) / 2f)
            Box(
                Modifier
                    .padding(horizontal = 4.dp)
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(Velo.PlayerInk.copy(alpha = a))
            )
        }
    }
}

/**
 * The phone's player: the cover page, and the pages that open around it.
 *
 * Order, left to right: the player, 노래 정보, 가사, 다음 재생, 아티스트 정보. A sideways
 * swipe walks them (a leftward drag never leaves the player without a page), the pill at
 * the foot names the page the tour goes to next and walks it with the same slide, and every
 * page's header carries the small cover - one tap on it comes home to the player.
 */
@Composable
private fun PhonePlayer(
    view: PhoneView,
    header: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    /** v2.15.28: the flying cover's tile and landing rect - the title row stays clear of it. */
    coverFrom: WfRect,
    coverTo: WfRect,
    callbacks: PhoneCallbacks,
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    lyrics: Lyrics?,
    lyricsLoading: Boolean,
    sources: List<LyricsRepository.SourceOffer>,
    lockedSource: String?,
    playhead: Playhead,
    duration: Long,
    autoOffset: Long,
    userOffset: Long,
    vm: com.velomusic.app.MainViewModel? = null,
    /** v2.15.22: the player's look - 풀블리드 (4B), 클래식 (v2.15.17) or 바이닐. */
    style: PlayerStyle = PlayerStyle.FullBleed,
    /** The drag-down-to-close handle of the classic cover (as in v2.15.17). */
    dragModifier: Modifier = Modifier,
    /** Side of the classic square cover, from the overlay's own geometry. */
    classicCoverDp: Dp = 0.dp,
    /** The vinyl record reports its centre label's rectangle for the flying cover to land on. */
    onVinylLabel: (WfRect) -> Unit = {}
) {
    val density = LocalDensity.current
    val d = density.density
    val context = LocalContext.current
    val library by LibraryStore.get(context).state.collectAsStateWithLifecycle()
    val settings = remember { SettingsStore.get(context) }
    val flowSpeed = LocalFlowSpeed.current
    val haptics = LocalHapticFeedback.current
    // v2.15.22: the style sheet the cover's long press opens (an in-tree overlay, not a dialog).
    var styleSheetOpen by remember { mutableStateOf(false) }
    val openStyleSheet = {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        styleSheetOpen = true
    }
    BackHandler(enabled = styleSheetOpen) { styleSheetOpen = false }
    var translateOn by remember(track?.id) { mutableStateOf(settings.autoTranslateLyrics) }
    var syncOpen by remember { mutableStateOf(false) }
    val wordLyrics by settings.wordLyrics.collectAsStateWithLifecycle()
    var wordMode by remember(track?.id) { mutableStateOf(wordLyrics) }
    LaunchedEffect(wordLyrics) { wordMode = wordLyrics }

    // The pages live only while they are open, and leave only after the sheet's own spring
    // has brought the cover home - so a tap on the small cover returns with the same move
    // that opened the page, instead of cutting it off.
    val pageOpen = view != PhoneView.Player
    var pagesAlive by remember { mutableStateOf(pageOpen) }
    // The page the last settle started from (v2.15.5). Entering any page from the player -
    // whichever page the edited order holds beside it and whichever side the swipe came
    // from - starts the cover's lift from the player's own hero, so the cover fades into the
    // header exactly as it does for the lyrics page.
    var previousView by remember { mutableStateOf(view) }
    LaunchedEffect(view, flowSpeed) {
        val from = previousView
        previousView = view
        if (pageOpen) {
            pagesAlive = true
            if (from == PhoneView.Player && header.value > 0.001f) {
                // A close that was cut short left the cover half-way: start the lift over.
                header.snapTo(0f)
            }
            header.animateTo(1f, PageMotion.openSpec(flowSpeed))
        } else {
            header.animateTo(0f, PageMotion.closeSpec(flowSpeed))
            pagesAlive = false
        }
    }

    // Quiet words: three seconds without a touch on the lyrics and the seek line, the
    // transport and the pill under them slide away together; any touch brings them back.
    // Keyed by the page too: coming back to the words is a fresh look, so the controls are
    // there until the new quiet three seconds pass.
    var immersed by remember(track?.id, view) { mutableStateOf(false) }
    var touchTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(view, immersed, touchTick, syncOpen) {
        if (view != PhoneView.Lyrics || immersed || syncOpen) return@LaunchedEffect
        delay(LyricsSpec.IMMERSE_AFTER_MS)
        immersed = true
    }

    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize()) {
        // v2.15.22: the classic and vinyl covers sit on the album-coloured field, which fades
        // away as a page opens exactly as the 4B cover layer below does (the pages keep the
        // blurred artwork backdrop they have always had behind them).
        if (style != PlayerStyle.FullBleed) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Velo.Field)
                    .graphicsLayer {
                        // v2.15.27: the opaque field waits until the cover is nearly home
                        // (fieldBackdropAlpha), as Mochy's sheet never reveals its open page
                        // behind the still-travelling card.
                        alpha = (1f - header.value).coerceIn(0f, 1f) * WaterFlow.fieldBackdropAlpha(flow.value)
                    }
            )
        }
        // ---- the 4B cover: full-bleed hero, header and title --------------------------------
        // Edge to edge from the very top of the screen. It fades away as a page opens
        // (header 0 -> 1) and the page's own glass field takes over. Only the 풀블리드 look
        // draws it (v2.15.22): the classic square and the vinyl record live in the top area
        // of the page column below, next to the pages.
        if (style == PlayerStyle.FullBleed) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - header.value).coerceIn(0f, 1f) }
        ) {
            // v2.15.27: the page's own opaque field is its own layer that comes in late
            // (WaterFlow.fieldBackdropAlpha), so the still-travelling card shows the blurred
            // album and the flying cover only - never an empty coloured half (f_55.jpg).
            Box(
                Modifier
                    .matchParentSize()
                    .background(Velo.Field)
                    .graphicsLayer { alpha = WaterFlow.fieldBackdropAlpha(flow.value) }
            )
            val navPx = WindowInsets.navigationBars.getBottom(density)
            val heroH = PlayerFullBleed.heroHeightDp(maxHeight.value, navPx / d).dp
            // The hero artwork is drawn only once the sheet has landed
            // (WaterFlow.fullCoverAlpha): while the move runs the flying cover IS the artwork.
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(heroH)
                    .clipToBounds()
                    .graphicsLayer { alpha = WaterFlow.fullCoverAlpha(flow.value) }
                    // v2.15.22: hold the artwork to open the style chooser (풀블리드 · 클래식 ·
                    // 바이닐) - the cover page's own empty canvas, away from the header keys.
                    .then(
                        if (view == PhoneView.Player) rememberStyleLongPress(openStyleSheet) else Modifier
                    )
            ) {
                FullBleedHero(
                    track = track,
                    playing = state.playing,
                    modifier = Modifier.fillMaxSize()
                )
                // v2.15.29: drag the cover (hero) down to fold the player - its own node above
                // the artwork, so a hold (style sheet) is still the parent's long press and a
                // drag never touches the header keys, the title row or the drawer.
                if (view == PhoneView.Player) {
                    Box(Modifier.matchParentSize().then(dragModifier))
                }
            }
            // v2.15.29: the 4B header is back here, in the page layer under the flying cover,
            // exactly as before v2.15.28 ("열때 로고 애니메이션이 이상해 이전으로 되돌리고");
            // only its scrim's soft smoothstep(0.55, 1.00) fade is kept.
            Player4BHeader(
                flow = flow,
                onClose = callbacks.onClose,
                onMore = { track?.let(callbacks.onMoreSheet) },
                modifier = Modifier.align(Alignment.TopCenter)
            )
            Column(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .padding(
                        top = heroH + PlayerFullBleed.TITLE_GAP_DP.dp,
                        start = 24.dp,
                        end = 16.dp
                    )
            ) {
                Player4BTitleRow(
                    track = track,
                    favorite = favorite,
                    onToggleFavorite = callbacks.onToggleFavorite,
                    onOpenArtist = callbacks.onOpenArtist,
                    flow = flow,
                    coverFrom = coverFrom,
                    coverTo = coverTo
                )
            }
        }
        }

        // ---- the pages that grew out of the cover, and the controls at the foot ------------
        Column(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .statusBarsPadding()
                    .padding(horizontal = 24.dp)
                    .clipToBounds()
                    // Any finger on the words - a line, the empty page, a key - is a touch
                    // that brings the quiet controls back. It is not consumed, so the line
                    // still seeks and the list still scrolls.
                    //
                    // v2.15.19: only while a page is open. On the cover page this box
                    // (weight 1f) reaches down over the 4B title row and the header, and a
                    // pointerInput on the top-most sibling takes every touch away from the
                    // heart and the artist name beneath it - the listener's "좋아요도 안눌려".
                    .then(
                        if (pagesAlive) Modifier.pointerInput(view) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false)
                                touchTick++
                                immersed = false
                            }
                        } else Modifier
                    )
            ) {
                // ---- v2.15.22: the classic and vinyl covers (behind the pages) -----------------
                if (style == PlayerStyle.Classic) {
                    ClassicCoverPage(
                        active = view == PhoneView.Player,
                        header = header,
                        flow = flow,
                        coverFrom = coverFrom,
                        coverTo = coverTo,
                        dragModifier = dragModifier,
                        state = state,
                        track = track,
                        favorite = favorite,
                        coverDp = classicCoverDp,
                        onOpenMore = { callbacks.onView(PlayerMode.Info) },
                        onClose = callbacks.onClose,
                        onToggleFavorite = callbacks.onToggleFavorite,
                        onOpenArtist = callbacks.onOpenArtist,
                        onOpenAudio = callbacks.onOpenAudio,
                        onLongPress = openStyleSheet
                    )
                } else if (style == PlayerStyle.Vinyl) {
                    VinylCoverPage(
                        active = view == PhoneView.Player,
                        header = header,
                        flow = flow,
                        coverFrom = coverFrom,
                        coverTo = coverTo,
                        dragModifier = dragModifier,
                        state = state,
                        track = track,
                        favorite = favorite,
                        playhead = playhead,
                        duration = duration,
                        onClose = callbacks.onClose,
                        onOpenMore = { track?.let(callbacks.onMoreSheet) },
                        onToggleFavorite = callbacks.onToggleFavorite,
                        onOpenArtist = callbacks.onOpenArtist,
                        onLabelRect = onVinylLabel,
                        onLongPress = openStyleSheet
                    )
                }
                if (pagesAlive) {
                    Column(
                        Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val open = header.value
                                alpha = open
                                translationY = (1f - open) * 26f * d
                            }
                    ) {
                        // v2.15.20: the page header used to be a 60dp row lifted 8dp, so the
                        // 72dp box of the small cover reached ~14dp above the status bar and
                        // its top edge was clipped. A little air under the status bar and a
                        // row as tall as the cover's own tap box keep all of it in view.
                        Spacer(Modifier.height(PlayerFullBleed.PAGE_HEADER_TOP_DP.dp))
                        // The header: the cover's small square thumbnail at its left, the
                        // words beside it, the heart and the way back to the cover.
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .height(PlayerFullBleed.PAGE_HEADER_HEIGHT_DP.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier
                                    .size(PlayerFullBleed.PAGE_ART_BOX_DP.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        // On the words the first tap on the small cover brings
                                        // the quiet controls back; only a second tap - with them
                                        // already on screen - leaves for the player. Everywhere
                                        // else the cover is the way home (v2.0.1).
                                        if (view == PhoneView.Lyrics && immersed) {
                                            immersed = false
                                            touchTick++
                                        } else {
                                            callbacks.onView(PlayerMode.Cover)
                                        }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                ArtImage(
                                    Thumbs.highRes(track?.thumbnail),
                                    Modifier.size(PlayerFullBleed.PAGE_ART_DP.dp),
                                    corner = 12.dp,
                                    iconSize = 22.dp,
                                    lightweight = false
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        // v2.15.19: the drag-down-to-cover gesture lives on the words
                        // only, never on the heart and chevron keys beside them.
                        Column(
                            Modifier
                                .weight(1f)
                                .pointerInput(view) {
                                    var down = 0f
                                    detectVerticalDragGestures(
                                        onDragStart = { down = 0f },
                                        onVerticalDrag = { change, dy -> change.consume(); down += dy },
                                        onDragEnd = { if (down > 56f) callbacks.onView(PlayerMode.Cover) }
                                    )
                                }
                        ) {
                            Text(
                                track?.title ?: "",
                                style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 24.sp),
                                color = Velo.PlayerInk,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    track?.artist.orEmpty(),
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
                                    color = Velo.PlayerInk.copy(alpha = 0.62f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                // The provider beside the artist on the lyrics page (v2.15.0),
                                // back in v2.15.3 - Apple Music alone stays unnamed.
                                val headerSource = LyricsRepository.visibleSource(lyrics?.source)
                                if (view == PhoneView.Lyrics && headerSource != null) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        headerSource,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                        color = Velo.PlayerInk.copy(alpha = 0.4f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                            RoundGlassButton(
                                if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
                                "좋아요",
                                { track?.let(callbacks.onToggleFavorite) },
                                // v2.15.30: the pages' header heart is the same pink as the
                                // full player's when the song is liked (it was black here).
                                tint = if (favorite) Color(0xFFE0577C) else Velo.PlayerInk,
                                size = 38.dp,
                                iconSize = 18.dp,
                                hitSize = 48.dp
                            )
                            Spacer(Modifier.width(2.dp))
                            RoundGlassButton(
                                VeloIcons.ChevronDown,
                                "커버",
                                { callbacks.onView(PlayerMode.Cover) },
                                size = 38.dp,
                                iconSize = 18.dp,
                                hitSize = 48.dp
                            )
                        }

                        Spacer(Modifier.height(10.dp))
                        Box(Modifier.fillMaxWidth().weight(1f)) {
                        AnimatedContent(
                            targetState = view,
                            transitionSpec = {
                                // The shorter way round decides the direction, so the wrap
                                // from the player back to 자세히 slides in from the left
                                // rather than from the far end of the tour (v2.0.2).
                                val forward = PlayerPages.isForward(initialState, targetState)
                                (
                                    slideInHorizontally(
                                        animationSpec = tween(340, easing = FastOutSlowInEasing)
                                    ) { w -> if (forward) w else -w } + fadeIn(tween(240))
                                    ).togetherWith(
                                    slideOutHorizontally(
                                        animationSpec = tween(300, easing = FastOutSlowInEasing)
                                    ) { w -> if (forward) -w / 3 else w / 3 } + fadeOut(tween(200))
                                )
                            },
                            label = "phonePage"
                        ) { page ->
                            when (page) {
                                PhoneView.Info -> ExploreView(
                                    state = state,
                                    track = track,
                                    favorite = favorite,
                                    library = library,
                                    onTrackMore = callbacks.onMoreSheet,
                                    onAddToPlaylist = callbacks.onAddToPlaylist,
                                    onDownload = callbacks.onDownload,
                                    onOpenVideo = callbacks.onOpenVideo,
                                    onOpenArtist = callbacks.onOpenArtist,
                                    onToggleFavorite = callbacks.onToggleFavorite,
                                    onPlay = { list, index ->
                                        PlaybackManager.play(context, list, index, "${track?.title.orEmpty()} 추천", radio = true)
                                    },
                                    initialSection = 0,
                                    showTabs = true,
                                    vm = vm,
                                    onOpenAudio = callbacks.onOpenAudio
                                )
                                PhoneView.Artist -> ExploreView(
                                    state = state,
                                    track = track,
                                    favorite = favorite,
                                    library = library,
                                    onTrackMore = callbacks.onMoreSheet,
                                    onAddToPlaylist = callbacks.onAddToPlaylist,
                                    onDownload = callbacks.onDownload,
                                    onOpenVideo = callbacks.onOpenVideo,
                                    onOpenArtist = callbacks.onOpenArtist,
                                    onToggleFavorite = callbacks.onToggleFavorite,
                                    onPlay = { list, index ->
                                        PlaybackManager.play(context, list, index, "${track?.title.orEmpty()} 추천", radio = true)
                                    },
                                    initialSection = 1,
                                    showTabs = false,
                                    vm = vm,
                                    onOpenAudio = callbacks.onOpenAudio
                                )
                                PhoneView.Lyrics -> LyricsView(
                                    track = track,
                                    lyrics = lyrics,
                                    loading = lyricsLoading,
                                    playhead = playhead,
                                    playing = state.playing,
                                    autoOffsetMs = autoOffset,
                                    userOffsetMs = userOffset,
                                    translateOn = translateOn,
                                    onTranslate = {
                                        translateOn = it
                                        settings.autoTranslateLyrics = it
                                        callbacks.onTranslateChanged(it)
                                    },
                                    syncOpen = syncOpen,
                                    onSyncOpen = { syncOpen = !syncOpen },
                                    sources = sources,
                                    lockedSource = lockedSource,
                                    onChooseSource = callbacks.onChooseSource,
                                    onChooseAuto = callbacks.onChooseAuto,
                                    onSeekLine = callbacks.onSeekLine,
                                    onRetry = callbacks.onRetry,
                                    onOffset = callbacks.onOffset,
                                    onResetOffset = callbacks.onResetOffset,
                                    wordMode = wordMode,
                                    onWordMode = {
                                        wordMode = it
                                        settings.setWordLyrics(it)
                                    }
                                )
                                PhoneView.Queue -> QueueView(
                                    state = state,
                                    track = track,
                                    onTrackMore = callbacks.onMoreSheet
                                )
                                else -> Unit
                            }
                        }
                        }
                    }
                }
            }

            // ---- the block that never moves: seek, transport, and the foot's handle --------
            Column(
                Modifier
                    .fillMaxWidth()
                    .animateContentSize(tween(320, easing = FastOutSlowInEasing))
            ) {
                AnimatedVisibility(
                    visible = !immersed,
                    enter = fadeIn(tween(220)) + slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 3 },
                    exit = fadeOut(tween(280)) + slideOutVertically(tween(340, easing = FastOutSlowInEasing)) { it / 3 }
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        val target = PlayerPages.next(view)
                        if (view == PhoneView.Player && style == PlayerStyle.Classic) {
                            // v2.15.22: the classic foot (v2.15.17) - the remaining time on the
                            // seek line, the three round keys and the lyric hint pill.
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 24.dp)
                            ) {
                                ClassicSeek(playhead, duration, callbacks.onSeek, playing = state.playing)
                                Spacer(Modifier.height(14.dp))
                                ClassicTransport(
                                    state = state,
                                    track = track
                                )
                                Spacer(Modifier.height(12.dp))
                                PlayerHintPill(
                                    target = target,
                                    track = track,
                                    lyrics = lyrics,
                                    lyricsLoading = lyricsLoading,
                                    playhead = playhead,
                                    nextTrack = state.queue.getOrNull(state.index + 1),
                                    plays = track?.let { t -> library.playEvents.count { it.trackId == t.id } } ?: 0,
                                    onOpen = { callbacks.onView(modeOf(target)) },
                                    onStep = { step -> callbacks.onView(modeOf(PlayerPages.step(view, step))) }
                                )
                            }
                        } else {
                            Column(Modifier.padding(horizontal = 24.dp)) {
                                PlayerSeek(playhead, duration, callbacks.onSeek, playing = state.playing)
                                Spacer(Modifier.height(12.dp))
                                PlayerTransport(
                                    state = state,
                                    track = track
                                )
                            }
                        }
                        if (view == PhoneView.Player && style != PlayerStyle.Classic) {
                            Spacer(Modifier.height(20.dp))
                            // The 4B handle drawer: swipe up for 가사 · 대기열, sideways for the
                            // pages, tap to open the next one; the dots name the tour.
                            Player4BDrawer(
                                view = view,
                                lyrics = lyrics,
                                playhead = playhead,
                                onOpen = { callbacks.onView(modeOf(target)) },
                                onStep = { step -> callbacks.onView(modeOf(PlayerPages.step(view, step))) },
                                onPick = { page -> callbacks.onView(modeOf(page)) }
                            )
                        } else if (view != PhoneView.Player) {
                            // v2.15.26: the hint pill on the pages' foot. On the classic cover
                            // the foot above already draws its own single pill - this branch
                            // used to run for that look too and rendered the pill twice, which
                            // also ate the room the classic title row needed (the listener's
                            // 6325 capture: two "I'm not cute anymore >" pills, no title).
                            Spacer(Modifier.height(12.dp))
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .navigationBarsPadding()
                                    .padding(horizontal = 24.dp)
                            ) {
                                PlayerHintPill(
                                    target = target,
                                    track = track,
                                    lyrics = lyrics,
                                    lyricsLoading = lyricsLoading,
                                    playhead = playhead,
                                    nextTrack = state.queue.getOrNull(state.index + 1),
                                    plays = track?.let { t -> library.playEvents.count { it.trackId == t.id } } ?: 0,
                                    onOpen = { callbacks.onView(modeOf(target)) },
                                    // A flick of the pill is one step of the tour, and the step is
                                    // taken from the page the player is actually on: the tour wraps,
                                    // so the last page's forward step is the player itself (v2.9.1).
                                    onStep = { step -> callbacks.onView(modeOf(PlayerPages.step(view, step))) }
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                    }
                }
            }
        }

        // ---- v2.15.22: the style sheet, opened by holding the cover ----------------------
        // An in-tree overlay under a scrim (no dialog): the scrim fades, the frosted panel
        // springs up from the foot of the screen on the soft-start curve. A tap outside, the
        // back key or picking a card closes it; picking a card switches the look at once
        // and the choice is saved (SettingsStore.playerStyle).
        AnimatedVisibility(
            visible = styleSheetOpen,
            enter = fadeIn(tween(220)),
            exit = fadeOut(tween(200))
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.36f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { styleSheetOpen = false }
            )
        }
        AnimatedVisibility(
            visible = styleSheetOpen,
            enter = slideInVertically(
                animationSpec = spring(dampingRatio = 0.90f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)
            ) { it } + fadeIn(tween(180)),
            exit = slideOutVertically(tween(240, easing = FastOutSlowInEasing)) { it } + fadeOut(tween(180)),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            PlayerStyleSheetPanel(
                current = style,
                onPick = { picked ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    settings.setPlayerStyle(picked)
                    styleSheetOpen = false
                }
            )
        }
    }
}

private fun modeOf(view: PhoneView): PlayerMode = when (view) {
    PhoneView.Player -> PlayerMode.Cover
    PhoneView.Info -> PlayerMode.Info
    PhoneView.Lyrics -> PlayerMode.Lyrics
    PhoneView.Queue -> PlayerMode.Queue
    PhoneView.Artist -> PlayerMode.Artist
}

/**
 * The hint the player's foot shows: the next page, and what is waiting on it.
 *
 * The label is no longer only the page's name. The page is a step away, so the foot
 * carries a piece of it: the line being sung (with its word-by-word sweep), the next song
 * of the queue, the artist's name, how often this song has been played. When the page has
 * nothing to say yet (the lyrics are still on their way) the name alone stands in for it.
 * The bar slides its words sideways as the next page changes, and the lyric line changes
 * slide up inside the bar (v2.0.2).
 */
@Composable
private fun PlayerHintPill(
    target: PhoneView,
    track: Track?,
    lyrics: Lyrics?,
    lyricsLoading: Boolean,
    playhead: Playhead,
    nextTrack: Track?,
    plays: Int,
    onOpen: () -> Unit,
    /** The step the pill turns: +1 forward (a leftward flick), -1 back (a rightward one). */
    onStep: (Int) -> Unit = {}
) {
    // The pill is the page's own turnstile: a sideways drag on it walks the pages, while
    // the body of the player keeps its drags for the lyrics, the queue and the seek line.
    //
    // The gesture below is launched once and lives past every recomposition of this pill, so
    // it must reach the *current* lambdas instead of the ones it was born with. Holding the
    // old ones meant every flick was measured from the page the pill first appeared on: a
    // rightward flick always came out as 자세히 and a leftward one never left 가사, whatever
    // page was on screen - which is the bar that would not take the listener home (v2.9.1).
    val currentStep by androidx.compose.runtime.rememberUpdatedState(onStep)
    val currentOpen by androidx.compose.runtime.rememberUpdatedState(onOpen)
    var travelled by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    // When a flick last turned the page, so the lift that ends that same finger is not also
    // read as a tap on the page it just turned to.
    var turnedAt by remember { androidx.compose.runtime.mutableLongStateOf(0L) }
    val label = PlayerPages.label(target)
    // The line under the words: what the next page would show, in one line.
    val line = when (target) {
        PhoneView.Queue -> nextTrack?.let {
            listOf(it.title, it.artist).filter { part -> part.isNotBlank() }.joinToString(" · ")
        }
        PhoneView.Artist -> track?.artist?.takeIf { it.isNotBlank() && it != "YouTube Music" }
        PhoneView.Info -> if (plays > 0) "내 재생 ${plays}회" else track?.album
        else -> null
    }
    // The pill's own bar is 48dp tall, but the finger that reaches for it from the bottom
    // of the screen lands anywhere in the strip. The whole strip is the target (v2.9.1):
    // the drag, the tap and the 18dp of air under the bar all belong to the pill, so a thumb
    // placed just under it turns the page instead of doing nothing.
    Box(
        Modifier
            .fillMaxWidth()
            .height(PlayerPill.TOUCH_HEIGHT_DP.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { travelled = 0f },
                    onDragEnd = {
                        val step = PlayerPill.step(travelled)
                        if (step != 0) {
                            turnedAt = android.os.SystemClock.uptimeMillis()
                            currentStep(step)
                        }
                        travelled = 0f
                    },
                    onDragCancel = { travelled = 0f }
                ) { change, dx ->
                    change.consume()
                    travelled += dx
                }
            }
            .clickable {
                val since = android.os.SystemClock.uptimeMillis() - turnedAt
                if (PlayerPill.isTap(since)) currentOpen()
            },
        contentAlignment = Alignment.Center
    ) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Velo.PlayerControl)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.12f), RoundedCornerShape(24.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        // The glyph turns with the words: every change of the pill's page is one move of
        // both, not a sliding line beside an icon that blinks (v2.5.0).
        androidx.compose.animation.AnimatedContent(
            targetState = target,
            transitionSpec = {
                (fadeIn(tween(240)) + scaleIn(initialScale = 0.72f, animationSpec = tween(260)))
                    .togetherWith(fadeOut(tween(160)) + scaleOut(targetScale = 0.72f, animationSpec = tween(160)))
            },
            label = "hintIcon"
        ) { page ->
            Icon(
                PlayerPages.icon(page),
                null,
                tint = Velo.PlayerInk.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.weight(1f, fill = false)) {
            AnimatedContent(
                targetState = target,
                transitionSpec = {
                    val forward = PlayerPages.isForward(initialState, targetState)
                    (
                        slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { w -> if (forward) w / 2 else -w / 2 } +
                            fadeIn(tween(220))
                        ).togetherWith(
                        slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { w -> if (forward) -w / 2 else w / 2 } +
                            fadeOut(tween(180))
                    )
                },
                label = "hintPage"
            ) { page ->
                if (page == PhoneView.Lyrics) {
                    LyricsHintLine(
                        lyrics = lyrics,
                        loading = lyricsLoading,
                        playhead = playhead,
                        fallback = label
                    )
                } else {
                    Text(
                        listOf(label, line.orEmpty()).filter { it.isNotBlank() }.joinToString(" · "),
                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                        color = Velo.PlayerInk.copy(alpha = 0.86f),
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Spacer(Modifier.width(4.dp))
        Icon(
            VeloIcons.ChevronRight,
            null,
            tint = Velo.PlayerInk.copy(alpha = 0.45f),
            modifier = Modifier.size(14.dp)
        )
    }
    }
}

/**
 * The line being sung, in the foot's own bar.
 *
 * The word-by-word sweep is the same one the lyrics page draws - [buildSweep] over the
 * active line - so the bar lights up with the song at the same moment the page does. A new
 * line rises into place from below; the name "가사" stands in only while there is nothing
 * to show (no lyrics, or they are still on their way).
 */
@Composable
private fun LyricsHintLine(
    lyrics: Lyrics?,
    loading: Boolean,
    playhead: Playhead,
    fallback: String
) {
    val lines = lyrics?.lines.orEmpty()
    // The line changes a few times a minute; the sweep inside it is read further down, in
    // the bar's own word composable, so the pill is not rebuilt for every colour step.
    val index by remember(lines) {
        androidx.compose.runtime.derivedStateOf {
            if (lines.isEmpty()) -1 else Lrc.activeIndex(lines, playhead.lyricMs)
        }
    }
    val current = lines.getOrNull(index)
    if (current == null) {
        Text(
            if (loading) "가사 불러오는 중…" else fallback,
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
            color = Velo.PlayerInk.copy(alpha = 0.62f),
            maxLines = 1
        )
        return
    }
    AnimatedContent(
        targetState = index,
        transitionSpec = {
            val forward = targetState >= initialState
            (
                slideInVertically(tween(280, easing = FastOutSlowInEasing)) { h -> if (forward) h else -h } +
                    fadeIn(tween(220))
                ).togetherWith(
                slideOutVertically(tween(240, easing = FastOutSlowInEasing)) { h -> if (forward) -h else h } +
                    fadeOut(tween(160))
            )
        },
        label = "hintLyric"
    ) { lineIndex ->
        val line = lines.getOrNull(lineIndex)
        if (line == null) {
            Text(fallback, style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp))
        } else {
            // The sweep when the source timed the words, the plain line otherwise. The
            // clock is read here, inside the bar's own text, at the colour's step.
            val annotated = if (line.words.size >= 2) {
                buildSweep(line, playhead.sweep, Velo.PlayerInk)
            } else null
            Text(
                annotated ?: androidx.compose.ui.text.AnnotatedString(line.text),
                style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                color = Velo.PlayerInk.copy(alpha = 0.9f),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** The words, with the source strip, the sync panel and the dots while they load. */
@Composable
private fun LyricsView(
    track: Track?,
    lyrics: Lyrics?,
    loading: Boolean,
    playhead: Playhead,
    playing: Boolean,
    autoOffsetMs: Long,
    userOffsetMs: Long,
    translateOn: Boolean,
    onTranslate: (Boolean) -> Unit,
    syncOpen: Boolean,
    onSyncOpen: () -> Unit,
    sources: List<LyricsRepository.SourceOffer>,
    lockedSource: String?,
    onChooseSource: (String) -> Unit,
    onChooseAuto: () -> Unit,
    onSeekLine: (Long) -> Unit,
    onRetry: () -> Unit,
    onOffset: (Long) -> Unit,
    onResetOffset: () -> Unit,
    /** The line being sung is coloured word by word, when the source has those timings. */
    wordMode: Boolean,
    onWordMode: (Boolean) -> Unit
) {
    Column(Modifier.fillMaxSize()) {
        if (syncOpen) {
            LyricsInfoPanel(
                lyrics = lyrics,
                loading = loading,
                translateOn = translateOn,
                onTranslate = onTranslate,
                autoOffsetMs = autoOffsetMs,
                userOffsetMs = userOffsetMs,
                sources = sources,
                lockedSource = lockedSource,
                onChooseSource = onChooseSource,
                onChooseAuto = onChooseAuto,
                onOffset = onOffset,
                onReset = onResetOffset,
                onRetry = onRetry,
                // The panel's own X is the way out of it. It was left out of this call -
                // the default closure did nothing - so the key took the ripple and the
                // card stayed on the page (v2.9.1).
                onClose = onSyncOpen
            )
            Spacer(Modifier.height(6.dp))
        }
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds()) {
            LyricsPaneBody(
                track = track,
                lyrics = lyrics,
                loading = loading,
                playhead = playhead,
                playing = playing,
                autoOffsetMs = autoOffsetMs,
                userOffsetMs = userOffsetMs,
                translateOn = translateOn,
                onSeekLine = onSeekLine,
                onRetry = onRetry,
                onOffset = onOffset,
                onResetOffset = onResetOffset,
                wordMode = wordMode
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                if (translateOn) "번역 켜짐" else "번역",
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = Velo.PlayerInk.copy(alpha = if (translateOn) 0.9f else 0.55f),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (translateOn) Velo.PlayerInk.copy(alpha = 0.12f) else Color.Transparent)
                    .clickable { onTranslate(!translateOn) }
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
            // The word-by-word switch. It is only offered when the answer really carries
            // word timings; before this the mode existed but nothing on screen could turn
            // it on or off (v2.0.0).
            if (lyrics?.lines?.any { it.words.size >= 2 } == true) {
                Spacer(Modifier.width(4.dp))
                Text(
                    if (wordMode) "단어별" else "줄별",
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                    color = Velo.PlayerInk.copy(alpha = if (wordMode) 0.9f else 0.55f),
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (wordMode) Velo.PlayerInk.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable { onWordMode(!wordMode) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            RoundGlassButton(
                VeloIcons.Info,
                "가사 정보",
                onSyncOpen,
                fill = if (syncOpen) Velo.PlayerInk.copy(alpha = 0.22f) else Velo.PlayerControl,
                size = 34.dp,
                iconSize = 16.dp
            )
        }
    }
}

/**
 * A queue row that slides to the left to leave the queue (v2.9.0).
 *
 * The field behind it says what the move does before the finger lets go, and only a real
 * pull - more than half the width - removes the row; a short drag falls back into place.
 * A vertical drag still scrolls the list, because this detector waits for horizontal
 * movement before it takes the gesture.
 */
@Composable
private fun SwipeToRemove(
    key: String,
    modifier: Modifier = Modifier,
    onRemove: () -> Unit,
    content: @Composable () -> Unit
) {
    val maxPx = with(LocalDensity.current) { 88.dp.toPx() }
    var tx by remember(key) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxWidth()) {
        // The delete field belongs to the pull, not to the row: it is drawn only while the
        // row is actually pushed aside, so a row at rest is just the row. It used to sit
        // behind every row at all times, and because the row's own card is translucent the
        // red "대기열에서 삭제" showed through under the ≡ handle of every song in the queue
        // (v2.9.1). Read inside the layer, so the reveal costs no recomposition per frame.
        Box(
            Modifier
                .matchParentSize()
                .graphicsLayer { alpha = QueueSwipe.reveal(tx, maxPx) }
                .clip(RoundedCornerShape(12.dp))
                .background(Velo.Danger.copy(alpha = 0.14f)),
            contentAlignment = Alignment.CenterEnd
        ) {
            Row(
                Modifier.padding(end = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Close, null, tint = Velo.Danger, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(5.dp))
                Text(
                    "대기열에서 삭제",
                    style = MaterialTheme.typography.labelSmall,
                    color = Velo.Danger,
                    maxLines = 1
                )
            }
        }
        Box(
            Modifier
                .graphicsLayer { translationX = tx }
                .pointerInput(key) {
                    detectHorizontalDragGestures(
                        onHorizontalDrag = { change, amount ->
                            change.consume()
                            tx = (tx + amount).coerceIn(-maxPx, 0f)
                        },
                        onDragEnd = {
                            if (QueueSwipe.removes(tx, maxPx)) {
                                tx = 0f
                                onRemove()
                            } else {
                                scope.launch {
                                    androidx.compose.animation.core.animate(
                                        initialValue = tx,
                                        targetValue = 0f
                                    ) { value, _ -> tx = value }
                                }
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                androidx.compose.animation.core.animate(
                                    initialValue = tx,
                                    targetValue = 0f
                                ) { value, _ -> tx = value }
                            }
                        }
                    )
                }
        ) { content() }
    }
}

/**
 * The waiting rows of the queue, which are reordered by their ≡ handle (v2.15.1).
 *
 * A drag now moves the row under the finger while the rows it passes slide into their new
 * places on a soft spring, and the drop makes one move in the player. Before, only the
 * dragged row moved (on its own layer), every other row snapped into place at the drop,
 * and each row's key carried its index - so the list rebuilt itself at the very moment the
 * finger lifted, which is the stutter the listener reported.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun QueueReorderList(
    upcoming: List<Pair<Int, Track>>,
    currentId: String?,
    onTrackMore: (Track) -> Unit,
    modifier: Modifier = Modifier,
    contentTopPadding: Dp = 0.dp,
    contentBottomPadding: Dp = 8.dp,
    artSize: Dp = 44.dp,
    footer: (androidx.compose.foundation.lazy.LazyListScope.() -> Unit)? = null
) {
    val density = LocalDensity.current
    // A fixed row height (the cover plus 6dp above and below) keeps the drag maths exact.
    val rowHeight = artSize + 12.dp
    val rowHeightPx = with(density) { rowHeight.toPx() }

    var draggingId by remember { mutableStateOf<String?>(null) }
    var dragStartSlot by remember { mutableIntStateOf(-1) }
    var dragTargetSlot by remember { mutableIntStateOf(-1) }
    var dragTravel by remember { mutableFloatStateOf(0f) }
    // v2.15.12: one key per row, always. A repeated video id in the queue crashed the player
    // with "Key \"up-…\" was already used"; the queue row position (pair.first) and, only
    // for a genuine repeat, the slot keep the key unique while still following the row when
    // it is dragged to a new slot.
    val cleanUpcoming = remember(upcoming) { upcoming.distinctBy { it.second.id }.toList() }
    // The order on screen. It keeps the list's slots while a row is in the air and only
    // takes the new permutation when the finger lets go (v2.15.5).
    var order by remember { mutableStateOf(cleanUpcoming) }
    LaunchedEffect(cleanUpcoming, draggingId) {
        if (draggingId == null) order = cleanUpcoming
    }
    // v2.15.13 크래시 수정: itemContent 람다는 측정 중에 실행되는데, 그 안에서 가변 상태
    // `order`를 구성할 때의 옛 개수(order.size)로 읽으면 리필·전환으로 대기열이 28→27행으로
    // 줄어든 순간 27번 칸을 27개짜리 리스트에서 읽어 "Index 27 out of bounds for length 27"로
    // 죽었다. 이 구성에서 그릴 불변 스냅샷을 잡아 개수·키·행 접근이 언제나 같은 리스트를
    // 보게 하고, getOrNull로 경계에서도 조용히 건너뛰게 한다.
    val rows: List<Pair<Int, Track>> = order
    val rowKeys = remember(rows) {
        val seen = HashSet<String>()
        rows.mapIndexed { slot, pair ->
            val base = "up-" + pair.second.id + "-" + pair.first
            if (seen.add(base)) base else base + "-" + slot
        }
    }

    LazyColumn(
        modifier,
        contentPadding = PaddingValues(top = contentTopPadding, bottom = contentBottomPadding)
    ) {
        items(rows.size, key = { rowKeys.getOrNull(it) ?: "up-extra-$it" }) { index ->
            val pair = rows.getOrNull(index) ?: return@items
            val (rowIndex, item) = pair
            val dragging = item.id == draggingId
            val lift by animateFloatAsState(
                targetValue = if (dragging) 1f else 0f,
                animationSpec = spring(dampingRatio = 0.84f, stiffness = 380f),
                label = "queueRowLift"
            )
            // The dragged row stays in its own LazyColumn slot for the whole gesture and
            // follows the finger on its own layer. Moving it to another slot mid-drag used
            // to tear down the pointer input that was reading the gesture, leaving the row
            // frozen half over the row above and the queue never changed (v2.15.5).
            val placement = Modifier.animateItem(
                    fadeInSpec = tween(200),
                    placementSpec = spring(
                        dampingRatio = 0.86f,
                        stiffness = 320f,
                        visibilityThreshold = IntOffset.VisibilityThreshold
                    ),
                    fadeOutSpec = tween(160)
                )
                .then(if (dragging) Modifier.zIndex(1f) else Modifier)
            SwipeToRemove(
                key = item.id,
                modifier = placement,
                onRemove = {
                    if (item.id == currentId) {
                        PlaybackManager.setNotice("재생 중인 곡은 대기열에서 뺄 수 없습니다")
                    } else {
                        PlaybackManager.removeFromQueue(item.id)
                        PlaybackManager.setNotice("대기열에서 삭제했습니다")
                    }
                }
            ) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(rowHeight)
                        .graphicsLayer {
                            translationY = if (dragging) dragTravel else 0f
                            val s = 1f + 0.02f * lift
                            scaleX = s
                            scaleY = s
                            alpha = 1f - 0.03f * lift
                        }
                        .background(
                            Velo.PlayerInk.copy(alpha = 0.08f * lift),
                            RoundedCornerShape(12.dp)
                        )
                        // The list's own scroll (and the row's pull to delete) never turns
                        // into a tap: only a finger that stayed inside the touch slop
                        // seeks the song or opens its sheet (v2.15.5).
                        .tapOrLongPress(
                            onClick = { PlaybackManager.seekTo(rowIndex) },
                            onLongClick = { onTrackMore(item) }
                        )
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtImage(item.thumbnail, Modifier.size(artSize), corner = 11.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            item.title,
                            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                            color = Velo.PlayerInk.copy(alpha = if (item.needsMatch) 0.66f else 0.94f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            if (item.needsMatch) "음원 찾는 중" else item.artist,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                            color = Velo.PlayerInk.copy(alpha = 0.52f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    // The three lines are the handle: the row follows the finger, and the
                    // drop is one move of the queue, after which the rows glide into their
                    // places with the placement animation.
                    Box(
                        Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .pointerInput(item.id, order.size) {
                                detectDragGestures(
                                    onDragStart = {
                                        val at = order.indexOfFirst { it.second.id == item.id }
                                        if (at in order.indices) {
                                            draggingId = item.id
                                            dragStartSlot = at
                                            dragTargetSlot = at
                                            dragTravel = 0f
                                        }
                                    },
                                    onDrag = { change, amount ->
                                        change.consume()
                                        val start = dragStartSlot
                                        if (draggingId == null || start !in order.indices) return@detectDragGestures
                                        val minTravel = -start * rowHeightPx
                                        val maxTravel = (order.size - 1 - start) * rowHeightPx
                                        val next = (dragTravel + amount.y).coerceIn(minTravel, maxTravel)
                                        dragTravel = next
                                        val want = QueuePolicy.targetSlot(start, next, rowHeightPx, order.size)
                                        if (want != dragTargetSlot) dragTargetSlot = want
                                    },
                                    onDragEnd = {
                                        val start = dragStartSlot
                                        val target = dragTargetSlot
                                        if (draggingId != null && start in order.indices && target in order.indices && target != start) {
                                            val fromRow = order[start].first
                                            val toRow = order[target].first
                                            if (fromRow != toRow) {
                                                // The new screen order first, then one move in the player.
                                                order = QueuePolicy.reordered(order, start, target)
                                                PlaybackManager.moveQueueItem(fromRow, toRow)
                                            }
                                        }
                                        draggingId = null
                                        dragStartSlot = -1
                                        dragTargetSlot = -1
                                        dragTravel = 0f
                                    },
                                    onDragCancel = {
                                        draggingId = null
                                        dragStartSlot = -1
                                        dragTargetSlot = -1
                                        dragTravel = 0f
                                    }
                                )
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            VeloIcons.Menu,
                            contentDescription = "순서 바꾸기",
                            tint = Velo.PlayerInk.copy(alpha = 0.5f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
        footer?.invoke(this)
    }
}

/** The queue: what is playing, what comes after, and one line of the song under it. */
@Composable
private fun QueueView(
    state: PlayerState,
    track: Track?,
    onTrackMore: (Track) -> Unit
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Text(
            "현재 재생 중",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
            color = Velo.PlayerInk,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Velo.PlayerInk.copy(alpha = 0.08f))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Velo.PlayerInk.copy(alpha = 0.10f)),
                contentAlignment = Alignment.Center
            ) {
                // The song's own cover, not a placeholder glyph: the card is about this
                // song, and its artwork is the one thing that says which (v2.9.0).
                ArtImage(track?.thumbnail, Modifier.fillMaxSize(), corner = 12.dp, iconSize = 18.dp)
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                    color = Velo.PlayerInk,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    track?.artist.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = Velo.PlayerInk.copy(alpha = 0.55f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            PlayingBars(color = Velo.PlayerInk, animate = state.playing)
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "계속 재생",
                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp),
                    color = Velo.PlayerInk,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    if (state.queueTitle.isNotBlank()) "${state.queueTitle}의 재생 대기열" else "다음 재생 대기열",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = Velo.PlayerInk.copy(alpha = 0.45f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            QueueTool(VeloIcons.Shuffle, "셔플", state.shuffle) { PlaybackManager.toggleShuffle() }
            Spacer(Modifier.width(6.dp))
            QueueTool(
                if (state.repeatMode == Player.REPEAT_MODE_ONE) VeloIcons.RepeatOne else VeloIcons.Repeat,
                "반복",
                state.repeatMode != Player.REPEAT_MODE_OFF
            ) { PlaybackManager.cycleRepeat() }
            Spacer(Modifier.width(6.dp))
            // The queue refills itself when it runs out (see the player's own endless
            // refill), so this key is on, and pressing it says what that means.
            QueueTool(VeloIcons.Wave, "무한재생", true) {
                PlaybackManager.setNotice("대기열이 끝나면 추천 곡으로 계속 이어집니다")
            }
        }

        // The same song listed twice is one row: a pending catalogue row whose song is
        // already in the queue is not what the listener sees (v2.9.0).
        val upcoming = com.velomusic.app.player.QueuePlan.visibleUpcoming(state.queue, state.index, 60)
        QueueReorderList(
            upcoming = upcoming,
            currentId = state.current?.id,
            onTrackMore = onTrackMore,
            modifier = Modifier.weight(1f).padding(top = 6.dp),
            contentBottomPadding = 8.dp,
            artSize = 44.dp
        ) {
            if (upcoming.isEmpty()) {
                item {
                    Text(
                        "이 곡 뒤에 대기 중인 곡이 없습니다",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Velo.PlayerInk.copy(alpha = 0.5f),
                        modifier = Modifier.padding(top = 16.dp)
                    )
                }
            }
        }
        }

        // The queue is the queue: the song that is playing now is at its head, and the
        // words are their own page. A lyric line printed under the list (the old foot card)
        // is gone in v2.0.0 - it read as part of the queue, and its tap seeked the song from
        // a place that was meant for scrolling.
    }

/**
 * The song's own page: what it is, who made it, what comes after it and where else it lives.
 * Four sections in one swipeable page, the reference's "explore" tab.
 */
@Composable
private fun ExploreView(
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    library: com.velomusic.app.data.LibraryState,
    onTrackMore: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onOpenVideo: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    initialSection: Int = 0,
    showTabs: Boolean = true,
    vm: com.velomusic.app.MainViewModel? = null,
    /** Opens the audio sheet (음질 · 음량) from the 음질 row (v2.15.18). */
    onOpenAudio: (() -> Unit)? = null
) {
    var section by remember(track?.id, initialSection) { mutableIntStateOf(initialSection) }
    val titles = listOf("노래 정보", "아티스트", "추천", "커버·영상")
    Column(Modifier.fillMaxSize()) {
        if (showTabs) {
            // Words and a hairline, no filled pill: the page is the blurred artwork, and a
            // solid strip on it is the box the listener asked to be rid of (v2.0.0).
            Row(Modifier.fillMaxWidth().padding(top = 2.dp)) {
                titles.forEachIndexed { i, label ->
                    Column(
                        Modifier
                            .weight(1f)
                            .clickable { section = i },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            color = Velo.PlayerInk.copy(alpha = if (i == section) 0.95f else 0.45f),
                            fontWeight = if (i == section) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                        Box(
                            Modifier
                                .fillMaxWidth(0.58f)
                                .height(1.6.dp)
                                .background(
                                    if (i == section) Velo.PlayerInk.copy(alpha = 0.9f)
                                    else Color.Transparent
                                )
                        )
                    }
                }
            }
            Box(Modifier.fillMaxWidth().height(0.7.dp).background(Velo.PlayerInk.copy(alpha = 0.10f)))
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when (section) {
                0 -> SongInfoSection(track, state, favorite, library, onTrackMore, onAddToPlaylist, onDownload, onToggleFavorite, onOpenVideo, onOpenAudio)
                1 -> ArtistSection(track, library, onOpenArtist, onPlay, onTrackMore, vm)
                2 -> RecommendationsSection(track, library, onPlay, onTrackMore)
                else -> CoversSection(track, onOpenVideo, onTrackMore)
            }
        }
    }
}

@Composable
private fun InfoLine(label: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
            color = Velo.PlayerInk.copy(alpha = 0.45f),
            modifier = Modifier.width(74.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp),
            color = Velo.PlayerInk.copy(alpha = 0.9f),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun SectionAction(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = Velo.PlayerInk.copy(alpha = 0.8f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(12.dp))
        Text(label, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = Velo.PlayerInk.copy(alpha = 0.9f))
    }
}

@Composable
private fun SongInfoSection(
    track: Track?,
    state: PlayerState,
    favorite: Boolean,
    library: com.velomusic.app.data.LibraryState,
    onTrackMore: (Track) -> Unit,
    onAddToPlaylist: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenVideo: () -> Unit,
    onOpenAudio: (() -> Unit)? = null
) {
    var codec by remember(track?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(track?.id) { codec = track?.id?.let { runCatching { StreamResolver.codecLabel(it) }.getOrNull() } }
    val plays = remember(track?.id, library.playEvents) {
        library.playEvents.count { it.trackId == track?.id }
    }
    // The song's public streaming count on YouTube - the official audio or video's own
    // view count - beside this device's own plays, so "1.2억회" and "3회" are never
    // confused for each other. A song YouTube does not answer for simply has no row.
    var streams by remember(track?.id) { mutableStateOf(-1L) }
    LaunchedEffect(track?.id) {
        streams = -1L
        val id = track?.id ?: return@LaunchedEffect
        if (track.isLocal || id.contains(":")) return@LaunchedEffect
        streams = com.velomusic.app.net.StreamingViews.of(id)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // The facts and the actions sit on the player's own blurred field: a hairline
        // between rows, no opaque card behind them. A white card on the dark player (and a
        // black one on the light player) was both the wrong colour and the box the design
        // no longer wants (v2.0.0).
        Column(Modifier.fillMaxWidth()) {
            InfoLine("제목", track?.title.orEmpty())
            RowDivider()
            InfoLine("아티스트", track?.artist.orEmpty())
            RowDivider()
            InfoLine("앨범", track?.album.orEmpty().ifBlank { "앨범 정보 없음" }) {
                // The album line opens the record itself when the song knows one (v2.15.0).
                val album = track?.album?.trim().orEmpty()
                if (album.isNotBlank()) com.velomusic.app.AppIntents.requestAlbum(track?.artist.orEmpty(), album)
            }
            RowDivider()
            InfoLine("길이", formatTime(state.durationMs.takeIf { it > 0 } ?: (track?.durationSec ?: 0L) * 1000))
            RowDivider()
            InfoLine("음질", codec ?: "확인 중", onClick = onOpenAudio)
            RowDivider()
            InfoLine("내 재생", "${plays}회")
            RowDivider()
            val streamLabel = when {
                streams > 0 -> com.velomusic.app.net.StreamingViews.format(streams)
                streams < 0 && track != null && !track.isLocal && !track.id.contains(":") -> "조회 중…"
                else -> null
            }
            if (streamLabel != null) {
                InfoLine("유튜브 스트리밍", streamLabel)
                RowDivider()
            }
            InfoLine("재생목록", if (state.queueTitle.isNotBlank()) state.queueTitle else "이 곡으로 시작한 대기열")
        }
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth().height(0.7.dp).background(Velo.PlayerInk.copy(alpha = 0.10f)))
        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            // 앨범 보기: the record the song belongs to, on its own page - the whole track
            // list, a play and a shuffle, and the key that keeps it in 보관함 (v2.15.0).
            val albumName = track?.album?.trim().orEmpty()
            if (albumName.isNotBlank()) {
                SectionAction(VeloIcons.Library, "앨범 보기") {
                    com.velomusic.app.AppIntents.requestAlbum(track?.artist.orEmpty(), albumName)
                }
                RowDivider()
            }
            SectionAction(if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline, if (favorite) "좋아요에서 빼기" else "좋아요") {
                track?.let(onToggleFavorite)
            }
            RowDivider()
            SectionAction(VeloIcons.Plus, "재생목록에 추가") { track?.let(onAddToPlaylist) }
            RowDivider()
            if (track?.isLocal != true) {
                SectionAction(VeloIcons.Download, "오프라인 저장") { track?.let(onDownload) }
                RowDivider()
            }
            if (track != null && !track.isLocal && QueuePlan.isPlayable(track)) {
                RowDivider()
                SectionAction(VeloIcons.Video, "영상으로 보기") { onOpenVideo() }
            }
            RowDivider()
            SectionAction(VeloIcons.More, "곡 더보기") { track?.let(onTrackMore) }
        }
    }
}

@Composable
private fun ArtistSection(
    track: Track?,
    library: com.velomusic.app.data.LibraryState,
    onOpenArtist: (String) -> Unit,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit,
    vm: com.velomusic.app.MainViewModel? = null
) {
    val name = track?.artist.orEmpty()
    // The page used to list only the songs of this artist that this device happened to
    // hold - two or three rows of a discography. It now asks for the artist's catalogue
    // the moment it opens and shows the catalogue's songs with the device's own rows in
    // front of them, the same merge the full artist page uses (v2.1.0).
    LaunchedEffect(name) {
        if (name.isNotBlank()) vm?.loadArtist(name)
    }
    val artistState = vm?.artist?.collectAsStateWithLifecycle()?.value
    val page = (artistState as? com.velomusic.app.UiState.Ready)?.data
        ?.takeIf { it.name.equals(name, true) }
    val artistTracks = remember(name, library, page) {
        val local = (library.recent + library.favorites)
            .filter { it.artist == name }
            .distinctBy { it.id }
        com.velomusic.app.data.ArtistCatalog.officialOnly(
            com.velomusic.app.data.ArtistCatalog.merge(
                library = local,
                catalogue = page?.songs.orEmpty(),
                artist = name,
                limit = 20
            )
        ).ifEmpty { local.take(8) }
    }
    val catalogLoading = artistTracks.size <= 8 &&
        (artistState is com.velomusic.app.UiState.Loading || artistState == null)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ArtImage(track?.thumbnail, Modifier.size(64.dp), corner = 32.dp, iconSize = 20.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name.ifBlank { "알 수 없음" },
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 20.sp),
                    color = Velo.PlayerInk,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    if (artistTracks.isEmpty() && catalogLoading) "곡을 불러오는 중…"
                    else "${artistTracks.size}곡",
                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 12.sp),
                    color = Velo.PlayerInk.copy(alpha = 0.55f)
                )
            }
            if (name.isNotBlank()) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(Velo.PlayerInk.copy(alpha = 0.12f))
                        .clickable { onOpenArtist(name) }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Text("페이지", style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp), color = Velo.PlayerInk)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "인기 곡 · 카탈로그",
                style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
                color = Velo.PlayerInk,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            if (catalogLoading && artistTracks.isNotEmpty()) {
                LyricDots()
            }
        }
        Spacer(Modifier.height(6.dp))
        if (artistTracks.isEmpty()) {
            Text(
                if (catalogLoading) "아티스트의 곡을 불러오는 중입니다"
                else "이 아티스트의 곡을 찾지 못했습니다",
                style = MaterialTheme.typography.bodyMedium,
                color = Velo.PlayerInk.copy(alpha = 0.5f)
            )
        }
        artistTracks.forEachIndexed { index, t ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onPlay(artistTracks, index) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(t.thumbnail, Modifier.size(40.dp), corner = 10.dp)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp), color = Velo.PlayerInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.album.orEmpty(), style = MaterialTheme.typography.labelSmall, color = Velo.PlayerInk.copy(alpha = 0.45f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(VeloIcons.More, "더보기", tint = Velo.PlayerInk.copy(alpha = 0.4f), modifier = Modifier.size(16.dp).clickable { onTrackMore(t) })
            }
        }
    }
}

@Composable
private fun RecommendationsSection(
    track: Track?,
    library: com.velomusic.app.data.LibraryState,
    onPlay: (List<Track>, Int) -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val seed = track ?: return
    var rows by remember(seed.id) { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember(seed.id) { mutableStateOf(true) }
    LaunchedEffect(seed.id) {
        loading = true
        rows = runCatching { Radio.related(seed, limit = 14) }.getOrDefault(emptyList())
        loading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Text(
            "이 곡으로 이어지는 노래",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
            color = Velo.PlayerInk,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        if (loading) {
            Box(Modifier.fillMaxWidth().height(80.dp), contentAlignment = Alignment.Center) { LyricDots() }
        }
        rows.forEachIndexed { index, t ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onPlay(rows, index) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(t.thumbnail, Modifier.size(42.dp), corner = 10.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp), color = Velo.PlayerInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = MaterialTheme.typography.labelSmall, color = Velo.PlayerInk.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Icon(VeloIcons.More, "더보기", tint = Velo.PlayerInk.copy(alpha = 0.4f), modifier = Modifier.size(16.dp).clickable { onTrackMore(t) })
            }
        }
    }
}

@Composable
private fun CoversSection(
    track: Track?,
    onOpenVideo: () -> Unit,
    onTrackMore: (Track) -> Unit
) {
    val seed = track ?: return
    var rows by remember(seed.id) { mutableStateOf<List<Track>>(emptyList()) }
    var loading by remember(seed.id) { mutableStateOf(true) }
    LaunchedEffect(seed.id) {
        loading = true
        rows = runCatching { YouTubeSource.related(seed.id, limit = 12) }.getOrDefault(emptyList())
        loading = false
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        if (!seed.isLocal && QueuePlan.isPlayable(seed)) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Velo.PlayerInk.copy(alpha = 0.06f))
                    .clickable(onClick = onOpenVideo)
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(VeloIcons.Video, null, tint = Velo.PlayerInk, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("이 곡의 뮤직비디오 보기", style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp), color = Velo.PlayerInk)
            }
            Spacer(Modifier.height(12.dp))
        }
        Text(
            "커버 · 라이브 · 영상",
            style = MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
            color = Velo.PlayerInk,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        if (loading) {
            Box(Modifier.fillMaxWidth().height(90.dp), contentAlignment = Alignment.Center) { LyricDots() }
        }
        rows.forEach { t ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onTrackMore(t) }
                    .padding(vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ArtImage(t.thumbnail, Modifier.size(46.dp), corner = 10.dp)
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text(t.title, style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp), color = Velo.PlayerInk, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(t.artist, style = MaterialTheme.typography.labelSmall, color = Velo.PlayerInk.copy(alpha = 0.5f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// The audio sheet
// ---------------------------------------------------------------------------

/**
 * Everything about how the song sounds, in one sheet: the stream's quality, the player's
 * own volume, the equaliser and the three engine switches the lab has always had. The
 * player's small audio badge and the 노래 정보 page's 음질 row both open it (v2.5.0).
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerAudioSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val settings = remember { SettingsStore.get(context) }
    val quality by settings.audioQuality.collectAsStateWithLifecycle()
    val lab by com.velomusic.app.audio.SpatialLab.state.collectAsStateWithLifecycle()
    val mono by settings.monoAudio.collectAsStateWithLifecycle()
    val surround by settings.surroundAudio.collectAsStateWithLifecycle()
    var volume by remember { androidx.compose.runtime.mutableFloatStateOf(PlaybackManager.volume()) }
    var eqOpen by remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) { com.velomusic.app.audio.SpatialLab.probe(context) }

    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Velo.Surface,
        contentColor = Velo.Text,
        dragHandle = { SheetHandle() }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(VeloIcons.Volume, null, tint = Velo.Text, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(9.dp))
                Text("오디오", style = MaterialTheme.typography.titleLarge, color = Velo.Text, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "지금 재생 중인 소리에 바로 적용됩니다",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )

            Spacer(Modifier.height(16.dp))
            AudioSectionTitle("음질")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                com.velomusic.app.player.StreamResolver.AudioQuality.entries.forEach { option ->
                    val selected = option == quality
                    Column(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (selected) Velo.Surface2 else Velo.Surface)
                            .border(
                                width = if (selected) 1.6.dp else 0.8.dp,
                                color = if (selected) Velo.Text else Velo.Line,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable(enabled = !selected) { settings.setAudioQuality(option) }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    ) {
                        Text(
                            option.label,
                            style = MaterialTheme.typography.titleMedium,
                            fontSize = 13.5.sp,
                            color = Velo.Text,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                        Text(
                            option.detail,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = Velo.Muted2,
                            maxLines = 2
                        )
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            AudioSectionTitle("음량")
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Slider(
                    value = volume,
                    onValueChange = {
                        volume = it
                        PlaybackManager.setVolume(it)
                    },
                    modifier = Modifier.weight(1f),
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = Velo.Text,
                        activeTrackColor = Velo.Text,
                        inactiveTrackColor = Velo.Line
                    )
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    "${(volume * 100).roundToInt()}%",
                    style = MaterialTheme.typography.labelMedium,
                    color = Velo.Muted,
                    modifier = Modifier.width(40.dp)
                )
            }
            Text(
                "이 앱의 재생 음량입니다. 기기의 전체 음량은 시스템 설정을 따릅니다.",
                style = MaterialTheme.typography.labelSmall,
                color = Velo.Muted2
            )

            Spacer(Modifier.height(16.dp))
            AudioToggleRow(
                title = "Dolby Atmos 및 서라운드",
                detail = "스테레오 음원을 넓은 음장으로 펼칩니다 (기기 서라운드 처리)",
                on = surround
            ) { com.velomusic.app.audio.SpatialLab.setSurround(context, it) }
            AudioToggleRow(
                title = "공간 음향",
                detail = if (lab.spatializerAvailable) "안드로이드 공간 음향으로 소리를 머리 둘레에 배치합니다"
                else "이 기기의 안드로이드에는 공간 음향 처리가 없습니다",
                on = lab.spatialOn
            ) { com.velomusic.app.audio.SpatialLab.setSpatial(context, it) }
            AudioToggleRow(
                title = "모노 오디오",
                detail = "양쪽 귀에 같은 소리를 냅니다",
                on = mono
            ) { com.velomusic.app.audio.SpatialLab.setMono(context, it) }

            Spacer(Modifier.height(10.dp))
            AudioToggleRow(
                title = "이퀄라이저",
                detail = if (eqOpen) "기기 이퀄라이저" else "밴드와 프리셋을 직접 조절합니다",
                on = eqOpen,
                showState = false
            ) { eqOpen = !eqOpen }
            androidx.compose.animation.AnimatedVisibility(visible = eqOpen) {
                Column(Modifier.padding(top = 6.dp, bottom = 4.dp)) { EqualizerPanel() }
            }
        }
    }
}

@Composable
private fun AudioSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = Velo.Muted2,
        modifier = Modifier.padding(bottom = 7.dp)
    )
}

/** One switch of the audio sheet: a quiet row with its state on the right. */
@Composable
private fun AudioToggleRow(
    title: String,
    detail: String,
    on: Boolean,
    showState: Boolean = true,
    onToggle: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onToggle(!on) }
            .padding(vertical = 10.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = Velo.Text)
            Text(detail, style = MaterialTheme.typography.labelSmall, color = Velo.Muted2, maxLines = 2)
        }
        if (showState) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (on) Velo.Text else Velo.Surface2)
                    .padding(horizontal = 11.dp, vertical = 5.dp)
            ) {
                Text(
                    if (on) "켜짐" else "꺼짐",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (on) Velo.Bg else Velo.Muted2
                )
            }
        } else {
            Icon(
                if (on) VeloIcons.ChevronUp else VeloIcons.ChevronDown,
                null,
                tint = Velo.Muted2,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

// ---------------------------------------------------------------------------
// v2.15.22: the player's three looks - 클래식 and 바이닐
// ---------------------------------------------------------------------------

/**
 * A long press on the player's cover opens the style chooser (v2.15.22).
 *
 * Its own pointer node, away from the buttons, the seek line and the drawer: the cover's
 * empty canvas is the only place a hold is listened to, and the key/gesture nodes above it
 * take their own touches first (the header keys are siblings drawn later, the like and the
 * info keys sit in the title row, and the classic cover's drag sits on its child).
 */
@Composable
private fun rememberStyleLongPress(onLongPress: () -> Unit): Modifier {
    val current by rememberUpdatedState(onLongPress)
    return Modifier.pointerInput(Unit) {
        detectTapGestures(onLongPress = { current() })
    }
}

/**
 * The 클래식 cover - the v2.15.17 phone player restored (v2.15.22).
 *
 * The drag handle at the top, the large square artwork with its margins and its soft shadow
 * (the flying cover draws the artwork until the sheet has landed), the title row with the
 * three round glass keys (heart, 노래 정보, 닫기) and the quality badge, then room for the
 * foot under it: the seek line with the remaining time, the three round transport keys and
 * the lyric hint pill. It fades away as a page opens, the way the 4B cover does.
 */
@Composable
private fun ClassicCoverPage(
    active: Boolean,
    header: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    coverFrom: WfRect,
    coverTo: WfRect,
    dragModifier: Modifier,
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    coverDp: Dp,
    onOpenMore: () -> Unit,
    onClose: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAudio: () -> Unit,
    onLongPress: () -> Unit
) {
    val cover = if (coverDp > 0.dp) coverDp else 240.dp
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = (1f - header.value).coerceIn(0f, 1f) }
    ) {
        PlayerHandle(if (active) dragModifier else Modifier)
        Spacer(Modifier.height(PlayerStyleSpec.CLASSIC_HANDLE_GAP_DP.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            // The artwork is the flying cover's until the sheet has landed (as the 4B hero
            // is); the same node listens for the style sheet's long press.
            Box(
                Modifier
                    .graphicsLayer { alpha = WaterFlow.fullCoverAlpha(flow.value) }
                    .then(if (active) rememberStyleLongPress(onLongPress) else Modifier)
            ) {
                PlayerCoverArt(
                    track = track,
                    size = cover,
                    dragModifier = if (active) dragModifier else Modifier,
                    opacity = 1f,
                    playing = state.playing
                )
            }
        }
        Spacer(Modifier.height(PlayerStyleSpec.CLASSIC_TITLE_GAP_DP.dp))
        ClassicTitleRow(
            track = track,
            favorite = favorite,
            onOpenMore = onOpenMore,
            onClose = onClose,
            onToggleFavorite = onToggleFavorite,
            onOpenArtist = onOpenArtist,
            onOpenAudio = onOpenAudio,
            flow = flow,
            coverFrom = coverFrom,
            coverTo = coverTo
        )
        Spacer(Modifier.weight(1f))
    }
}

/**
 * The v2.15.17 title row of the classic phone cover: the bold title (two lines at most) with
 * the quality badge beside it, the artist under it, and on the right the three round glass
 * keys - heart, 노래 정보 (the info page) and 닫기. The heart keeps a 48dp touch target.
 */
@Composable
private fun ClassicTitleRow(
    track: Track?,
    favorite: Boolean,
    onOpenMore: () -> Unit,
    onClose: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAudio: () -> Unit,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null,
    coverFrom: WfRect? = null,
    coverTo: WfRect? = null
) {
    val d = LocalDensity.current.density
    // v2.15.29: measured on the title block itself - the exact complement of the carrier.
    var titleRect by remember { mutableStateOf<WfRect?>(null) }
    Row(
        Modifier
            .fillMaxWidth()
            // v2.15.28: the classic title block stays clear of the flying cover too -
            // 0 while the cover still crosses it, eased in once it has cleared.
            .graphicsLayer {
                val f = flow
                val from = coverFrom
                val to = coverTo
                val r = titleRect
                alpha = if (f != null && from != null && to != null && r != null)
                    WaterFlow.pageTitleReveal(f.value, from, to, r, WaterFlow.TITLE_COVER_GAP_DP * d)
                else 1f
            },
        verticalAlignment = Alignment.Top
    ) {
        Column(
            Modifier
                .weight(1f)
                // v2.15.27: the classic cover's title block is the flying words' destination.
                .onGloballyPositioned { c ->
                    val b = c.boundsInRoot()
                    titleRect = WfRect(b.left, b.top, b.right, b.bottom)
                    MorphBounds.fullTitle = WfRect(b.left, b.top, b.right, b.bottom)
                }
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    track?.title ?: "재생할 곡을 골라 주세요",
                    style = MaterialTheme.typography.headlineSmall.copy(
                        fontSize = 25.sp,
                        lineHeight = 31.sp,
                        letterSpacing = (-0.5).sp
                    ),
                    color = Velo.PlayerInk,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track != null) {
                    Spacer(Modifier.width(8.dp))
                    QualityBadge(track.id, onOpenAudio)
                }
            }
            Spacer(Modifier.height(3.dp))
            val artist = track?.artist.orEmpty()
            Text(
                artist.ifBlank { "VeloMusic" },
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 14.sp),
                color = Velo.PlayerInk.copy(alpha = if (artist.isNotBlank()) 0.78f else 0.56f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(enabled = artist.isNotBlank()) { onOpenArtist(artist) }
            )
        }
        Spacer(Modifier.width(10.dp))
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            ClassicLikeButton(favorite) { track?.let(onToggleFavorite) }
        }
        Spacer(Modifier.width(2.dp))
        RoundGlassButton(
            icon = VeloIcons.More,
            label = "노래 정보",
            onClick = onOpenMore,
            fill = Velo.PlayerControl,
            size = 40.dp,
            iconSize = 19.dp,
            hitSize = 48.dp
        )
        Spacer(Modifier.width(2.dp))
        RoundGlassButton(
            icon = VeloIcons.ChevronDown,
            label = "닫기",
            onClick = onClose,
            fill = Velo.PlayerControl,
            size = 40.dp,
            iconSize = 19.dp,
            hitSize = 48.dp
        )
    }
}

/** The classic heart: the 40dp glass disc of v2.15.17 inside a 48dp touch target. */
@Composable
private fun ClassicLikeButton(favorite: Boolean, onClick: () -> Unit) {
    val scale = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    Box(
        Modifier
            .size(40.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .clip(CircleShape)
            .background(Velo.PlayerControl)
            .border(0.8.dp, Velo.PlayerInk.copy(alpha = 0.14f), CircleShape)
            .clickable {
                onClick()
                scope.launch {
                    scale.snapTo(0.78f)
                    scale.animateTo(1f, spring(dampingRatio = 0.34f, stiffness = 520f))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (favorite) VeloIcons.Heart else VeloIcons.HeartOutline,
            contentDescription = "좋아요",
            tint = if (favorite) Color(0xFFE0577C) else Velo.PlayerInk,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * The classic seek line (v2.15.17): the same Mochy capsule bar, with the elapsed time on the
 * left and the time left (「-2:13」) on the right - the 4B line prints the total instead.
 */
@Composable
private fun ClassicSeek(
    playhead: Playhead,
    duration: Long,
    onSeek: (Long) -> Unit,
    playing: Boolean = true
) {
    Column(Modifier.fillMaxWidth()) {
        MochySeekBar(
            position = { playhead.ms },
            duration = duration,
            onSeek = onSeek,
            activeColor = Velo.PlayerInk,
            inactiveColor = Velo.PlayerInk.copy(alpha = 0.18f),
            playing = playing
        )
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(
                formatTime(playhead.second),
                style = MaterialTheme.typography.labelMedium,
                color = Velo.PlayerInk.copy(alpha = 0.55f)
            )
            Spacer(Modifier.weight(1f))
            val left = (duration - playhead.second).coerceAtLeast(0L)
            Text(
                "-" + formatTime(left),
                style = MaterialTheme.typography.labelMedium,
                color = Velo.PlayerInk.copy(alpha = 0.55f)
            )
        }
    }
}

/** The classic keys (v2.15.17): previous and next on 56dp chips, play on the 78dp disc. */
@Composable
private fun ClassicTransport(
    state: PlayerState,
    track: Track?
) {
    val context = LocalContext.current
    // v2.15.30: the classic page's own keys stay put too - they fade in place with the page
    // layer (pageLayerAlpha) and no moving carrier key replaces them (see PlayerTransport).
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        RoundGlassButton(
            icon = VeloIcons.Previous,
            label = "이전 곡",
            onClick = { PlaybackManager.previous() },
            fill = Velo.PlayerControl,
            size = 56.dp,
            iconSize = 24.dp
        )
        Spacer(Modifier.width(20.dp))
        TransportKey(
            size = 78.dp,
            icon = if (state.playing) VeloIcons.Pause else VeloIcons.Play,
            label = if (state.playing) "일시정지" else "재생",
            iconSize = 32.dp,
            pulse = 1f,
            // v2.15.27: the classic play key reports its own rectangle; v2.15.30: it is
            // drawn only here, at its fixed place, and fades with the page layer.
            modifier = Modifier.onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                MorphBounds.fullPlay = WfRect(b.left, b.top, b.right, b.bottom)
            },
            onTap = { if (track != null) PlaybackManager.playPause(context) }
        )
        Spacer(Modifier.width(20.dp))
        RoundGlassButton(
            icon = VeloIcons.Next,
            label = "다음 곡",
            onClick = { PlaybackManager.next() },
            fill = Velo.PlayerControl,
            size = 56.dp,
            iconSize = 24.dp,
            modifier = Modifier.onGloballyPositioned { c ->
                val b = c.boundsInRoot()
                MorphBounds.fullNext = WfRect(b.left, b.top, b.right, b.bottom)
            }
        )
    }
}

/**
 * The 바이닐 cover (v2.15.22): the album colour field, the header in the field's own ink,
 * the turning LP and the 4B title row; the seek line, the five keys and the drawer with the
 * rolling two-line lyric preview are the shared foot under it.
 */
@Composable
private fun VinylCoverPage(
    active: Boolean,
    header: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    coverFrom: WfRect,
    coverTo: WfRect,
    /** v2.15.29: drag the record down to fold the player (the 4B hero and classic square do too). */
    dragModifier: Modifier = Modifier,
    state: PlayerState,
    track: Track?,
    favorite: Boolean,
    playhead: Playhead,
    duration: Long,
    onClose: () -> Unit,
    onOpenMore: () -> Unit,
    onToggleFavorite: (Track) -> Unit,
    onOpenArtist: (String) -> Unit,
    onLabelRect: (WfRect) -> Unit,
    onLongPress: () -> Unit
) {
    val ink = Velo.PlayerInk
    Column(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = (1f - header.value).coerceIn(0f, 1f) }
    ) {
        // The header, in the field's own ink (no scrim is needed on the plain field).
        val taps = remember { List(2) { TapTrigger() } }
        Row(
            Modifier
                .fillMaxWidth()
                .height(PlayerFullBleed.HEADER_HEIGHT_DP.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(PlayerFullBleed.HEADER_KEY_DP.dp)
                    .clip(CircleShape)
                    .clickable {
                        taps[0].tap()
                        onClose()
                    },
                contentAlignment = Alignment.Center
            ) {
                VeloTapPopIcon(
                    VeloIcons.ChevronDown,
                    tint = ink,
                    trigger = taps[0].count,
                    modifier = Modifier.size(PlayerFullBleed.HEADER_ICON_DP.dp),
                    contentDescription = "닫기"
                )
            }
            Text(
                "VeloMusic",
                Modifier.weight(1f),
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = PlayerFullBleed.HEADER_TITLE_SP.sp,
                    fontWeight = FontWeight.Bold
                ),
                color = ink,
                maxLines = 1
            )
            Box(
                Modifier
                    .size(PlayerFullBleed.HEADER_KEY_DP.dp)
                    .clip(CircleShape)
                    .clickable {
                        taps[1].tap()
                        onOpenMore()
                    },
                contentAlignment = Alignment.Center
            ) {
                VeloTapPopIcon(
                    VeloIcons.More,
                    tint = ink,
                    trigger = taps[1].count,
                    modifier = Modifier.size(PlayerFullBleed.HEADER_ICON_DP.dp),
                    contentDescription = "더보기"
                )
            }
        }
        BoxWithConstraints(
            Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            val disc = minOf(maxWidth - 16.dp, maxHeight - 8.dp).coerceAtLeast(140.dp)
            VinylRecord(
                track = track,
                playhead = playhead,
                duration = duration,
                side = disc,
                flow = flow,
                active = active,
                onLongPress = onLongPress,
                onLabelRect = onLabelRect,
                dragModifier = if (active) dragModifier else Modifier
            )
        }
        Spacer(Modifier.height(6.dp))
        Player4BTitleRow(
            track = track,
            favorite = favorite,
            onToggleFavorite = onToggleFavorite,
            onOpenArtist = onOpenArtist,
            flow = flow,
            coverFrom = coverFrom,
            coverTo = coverTo
        )
        Spacer(Modifier.height(8.dp))
    }
}

/**
 * The turntable itself (v2.15.22).
 *
 * A black disc with concentric grooves and the album art as its round centre label, turning
 * with the song: the angle is the playhead over one slow turn ([VinylSpec.rotationDeg]), read
 * inside the record's graphics layer, so it turns at the display's pace while the music plays
 * and stands still the moment it pauses - and no extra clock runs. Over it a fixed gloss and
 * a clean tonearm whose stylus walks inward with the song, read in the draw phase. The
 * record measures its own square and reports the centre label's rectangle for the flying
 * cover to land on.
 */
@Composable
private fun VinylRecord(
    track: Track?,
    playhead: Playhead,
    duration: Long,
    side: Dp,
    flow: Animatable<Float, androidx.compose.animation.core.AnimationVector1D>,
    active: Boolean,
    onLongPress: () -> Unit,
    onLabelRect: (WfRect) -> Unit,
    dragModifier: Modifier = Modifier
) {
    val ink = Velo.PlayerInk
    val labelSide = side * VinylSpec.LABEL_FRACTION
    Box(
        Modifier
            .size(side)
            .onGloballyPositioned { coords ->
                val b = coords.boundsInRoot()
                val s = b.width
                val labelPx = s * VinylSpec.LABEL_FRACTION
                onLabelRect(
                    WfRect.of(
                        b.left + (s - labelPx) / 2f,
                        b.top + (s - labelPx) / 2f,
                        labelPx,
                        labelPx
                    )
                )
            }
            .then(if (active) rememberStyleLongPress(onLongPress) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(side)
                .then(dragModifier)
                .graphicsLayer {
                    // The clock is read here, in the layer: a frame of the song only turns
                    // the record - nothing recomposes - and a pause stops the clock itself.
                    rotationZ = VinylSpec.rotationDeg(playhead.ms)
                },
            contentAlignment = Alignment.Center
        ) {
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val c = center
                val r = size.minDimension / 2f * VinylSpec.DISC_FRACTION
                drawCircle(color = VinylSpec.DISC_COLOR, radius = r, center = c)
                drawCircle(
                    color = VinylSpec.GLOSS.copy(alpha = 0.10f),
                    radius = r,
                    center = c,
                    style = Stroke(width = 1.dp.toPx())
                )
                for (i in 0 until VinylSpec.GROOVE_COUNT) {
                    drawCircle(
                        color = VinylSpec.GLOSS.copy(alpha = if (i % 2 == 0) 0.055f else 0.032f),
                        radius = r * VinylSpec.grooveFraction(i),
                        center = c,
                        style = Stroke(width = 0.7.dp.toPx())
                    )
                }
                drawCircle(
                    color = VinylSpec.LABEL_RING,
                    radius = r * VinylSpec.LABEL_FRACTION + 2.dp.toPx(),
                    center = c
                )
            }
            // The centre label: the album art itself, a circle. It shows the moment the
            // flying cover has landed on it (WaterFlow.fullCoverAlpha).
            Box(
                Modifier
                    .size(labelSide)
                    .graphicsLayer { alpha = WaterFlow.fullCoverAlpha(flow.value) }
                    .clip(CircleShape)
            ) {
                ArtImage(
                    track?.thumbnail,
                    Modifier.fillMaxSize(),
                    corner = 0.dp,
                    iconSize = 28.dp,
                    lightweight = false
                )
            }
        }
        // The spindle hole at the very centre: it never turns.
        Box(
            Modifier
                .size(side * VinylSpec.SPINDLE_FRACTION)
                .clip(CircleShape)
                .background(Velo.Field)
                .border(1.dp, VinylSpec.LABEL_RING, CircleShape)
        )
        // The fixed gloss and the tonearm: drawn over the record, never turned with it.
        androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = size.minDimension / 2f * VinylSpec.DISC_FRACTION
            val band = r * 0.30f
            val ringR = r * 0.80f
            drawArc(
                color = VinylSpec.GLOSS.copy(alpha = 0.07f),
                startAngle = -62f,
                sweepAngle = 34f,
                useCenter = false,
                topLeft = Offset(c.x - ringR, c.y - ringR),
                size = Size(ringR * 2f, ringR * 2f),
                style = Stroke(width = band, cap = StrokeCap.Butt)
            )
            drawArc(
                color = VinylSpec.GLOSS.copy(alpha = 0.05f),
                startAngle = 118f,
                sweepAngle = 34f,
                useCenter = false,
                topLeft = Offset(c.x - ringR, c.y - ringR),
                size = Size(ringR * 2f, ringR * 2f),
                style = Stroke(width = band, cap = StrokeCap.Butt)
            )
            // The stylus walks inward with the song; the clock is read in the draw phase.
            val progress = VinylSpec.progressOf(playhead.ms, duration)
            val pivot = Offset(size.width * VinylSpec.PIVOT_X, size.height * VinylSpec.PIVOT_Y)
            val angle = Math.toRadians(VinylSpec.STYLUS_ANGLE_DEG.toDouble())
            val reach = r * VinylSpec.stylusFraction(progress)
            val stylus = Offset(
                c.x + reach * cos(angle).toFloat(),
                c.y + reach * sin(angle).toFloat()
            )
            drawLine(
                color = ink.copy(alpha = 0.50f),
                start = pivot,
                end = stylus,
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = ink.copy(alpha = 0.20f), radius = 9.dp.toPx(), center = pivot)
            drawCircle(color = ink.copy(alpha = 0.72f), radius = 3.6.dp.toPx(), center = pivot)
            drawCircle(color = ink.copy(alpha = 0.62f), radius = 5.2.dp.toPx(), center = stylus)
        }
    }
}
