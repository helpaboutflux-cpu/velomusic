package dev.lelonio.square.ui.haze

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import com.adamglin.PhosphorIcons
import com.adamglin.phosphoricons.Regular
import com.adamglin.phosphoricons.regular.ArrowLeft
import com.adamglin.phosphoricons.regular.DownloadSimple
import com.adamglin.phosphoricons.regular.ShareNetwork
import com.adamglin.phosphoricons.regular.Sparkle
import dev.lelonio.square.R
import dev.lelonio.square.data.CatalogTrack
import dev.lelonio.square.data.ListeningEvent
import dev.lelonio.square.ui.components.Artwork
import dev.lelonio.square.ui.glass.backdrop.Backdrop
import dev.lelonio.square.ui.glass.pressable
import dev.lelonio.square.ui.glass.shapes.ContinuousRoundedRectangle
import dev.lelonio.square.ui.theme.Ink
import dev.lelonio.square.ui.theme.InkDim
import dev.lelonio.square.velo.data.Genres
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/**
 * Haze Recap's numbers, computed from what was actually listened to.
 *
 * Pure: no Android, no clock unless one is passed. An empty history stays
 * empty — nothing here invents a stat to fill a card.
 */
data class HazeRecapData(
    val plays: Int,
    val minutes: Long,
    val artists: Int,
    val topTrack: CatalogTrack? = null,
    val topTrackPlays: Int = 0,
    val topArtist: String? = null,
    val topArtistPlays: Int = 0,
    val topGenre: String? = null,
    val nightMinutes: Long = 0,
    val busiestHour: Int? = null,
    val firstListenAt: Long? = null,
    val lastListenAt: Long? = null,
) {
    val isEmpty: Boolean get() = plays == 0 && minutes == 0L
}

object HazeRecap {

    fun compute(
        events: List<ListeningEvent>,
        zone: ZoneId = ZoneId.systemDefault(),
    ): HazeRecapData {
        val counted = events.filter { it.qualified || it.listenedMs > 0L }
        if (counted.isEmpty()) return HazeRecapData(plays = 0, minutes = 0, artists = 0)

        val minutes = counted.sumOf { it.listenedMs } / 60_000L
        val byTrack = counted.groupBy { it.track.uri }.values
        val topGroup = byTrack.maxWithOrNull(
            compareBy<List<ListeningEvent>> { it.size }
                .thenByDescending { group -> group.sumOf { it.listenedMs } }
                .thenBy { group -> group.last().track.name },
        )
        val topTrack = topGroup?.last()?.track
        val artistCounts = counted.flatMap { event ->
            event.track.artists.map { it.name }.ifEmpty { listOf(event.track.artist) }
                .filter { it.isNotBlank() }.distinct()
        }.groupingBy { it }.eachCount()
        val topArtist = artistCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .firstOrNull()

        val genreMs = LinkedHashMap<String, Long>()
        for (event in counted) {
            val genre = Genres.of(event.track.name, event.track.artist, event.track.album)
            if (genre == "기타") continue
            genreMs[genre] = (genreMs[genre] ?: 0L) + event.listenedMs
        }
        val topGenre = genreMs.entries.maxByOrNull { it.value }?.key
            ?: counted.map { Genres.of(it.track.name, it.track.artist, it.track.album) }
                .groupingBy { it }.eachCount().entries.maxByOrNull { it.value }?.key

        var nightMs = 0L
        val hourCounts = IntArray(24)
        for (event in counted) {
            val local = Instant.ofEpochMilli(event.spotifyAt ?: event.startedAt).atZone(zone)
            val hour = local.hour
            hourCounts[hour]++
            if (hour >= 22 || hour < 5) nightMs += event.listenedMs
        }
        val busiestHour = hourCounts.withIndex().maxByOrNull { it.value }?.takeIf { it.value > 0 }?.index

        return HazeRecapData(
            plays = counted.size,
            minutes = minutes,
            artists = artistCounts.size,
            topTrack = topTrack,
            topTrackPlays = topGroup?.size ?: 0,
            topArtist = topArtist?.key,
            topArtistPlays = topArtist?.value ?: 0,
            topGenre = topGenre,
            nightMinutes = nightMs / 60_000L,
            busiestHour = busiestHour,
            firstListenAt = counted.minOfOrNull { it.spotifyAt ?: it.startedAt },
            lastListenAt = counted.maxOfOrNull { it.spotifyAt ?: it.startedAt },
        )
    }

    /** One-line summary for the entry card: honest about an empty history. */
    fun headline(data: HazeRecapData, empty: String): String = when {
        data.isEmpty -> empty
        else -> "${data.minutes}분 · ${data.plays}회 · ${data.topArtist.orEmpty()}"
    }
}

/**
 * Renders the Haze Recap poster (1080 × 1350 PNG) from real numbers.
 * Pure Android Canvas; no Compose.
 */
object HazeRecapPoster {
    const val WIDTH = 1080
    const val HEIGHT = 1350

    data class Labels(
        val title: String,
        val period: String,
        val byline: String,
        val minutesLabel: String,
        val playsLabel: String,
        val artistsLabel: String,
        val topSong: String,
        val topArtist: String,
        val topGenre: String,
        val afterDark: String,
        val empty: String,
    )

    fun render(data: HazeRecapData, labels: Labels): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        // Night ground with a lavender haze, the Haze icon's own colours.
        val ground = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, HEIGHT.toFloat(),
                intArrayOf(0xFF0B0C14.toInt(), 0xFF161329.toInt(), 0xFF0A0B12.toInt()),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), ground)
        val haze = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                WIDTH * 0.72f, HEIGHT * 0.18f, WIDTH * 0.75f,
                intArrayOf(0x886E5BFF.toInt(), 0x339BC2FF.toInt(), 0x00000000),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(WIDTH * 0.72f, HEIGHT * 0.18f, WIDTH * 0.75f, haze)
        // The three frosted bars, faint in the corner.
        val bar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x33FFFFFF
            style = Paint.Style.STROKE
            strokeWidth = 34f
            strokeCap = Paint.Cap.ROUND
        }
        val bx = WIDTH - 190f
        canvas.drawLine(bx - 82f, 150f, bx - 82f, 240f, bar)
        canvas.drawLine(bx, 120f, bx, 270f, bar)
        canvas.drawLine(bx + 82f, 140f, bx + 82f, 250f, bar)

        val title = textPaint(64f, 0xFFF4F7FF.toInt(), Typeface.BOLD)
        val sub = textPaint(32f, 0xB3F4F7FF.toInt(), Typeface.NORMAL)
        val big = textPaint(150f, 0xFFF4F7FF.toInt(), Typeface.BOLD)
        val rowLabel = textPaint(28f, 0x99F4F7FF.toInt(), Typeface.BOLD)
        val rowValue = textPaint(42f, 0xFFF4F7FF.toInt(), Typeface.BOLD)
        val note = textPaint(30f, 0x99F4F7FF.toInt(), Typeface.NORMAL)

        canvas.drawText(labels.title, 80f, 150f, title)
        canvas.drawText(labels.period, 80f, 202f, sub)

        if (data.isEmpty) {
            drawWrapped(canvas, labels.empty, 80f, 520f, WIDTH - 160f, 46f, rowValue)
        } else {
            // Hero number: minutes.
            canvas.drawText(data.minutes.toString(), 80f, 470f, big)
            val numberWidth = big.measureText(data.minutes.toString())
            canvas.drawText(labels.minutesLabel, 80f + numberWidth + 24f, 470f, sub)
            canvas.drawText(
                "${data.plays} ${labels.playsLabel} · ${data.artists} ${labels.artistsLabel}",
                80f, 540f, note,
            )

            var y = 660f
            fun row(label: String, value: String) {
                canvas.drawText(label.uppercase(Locale.getDefault()), 80f, y, rowLabel)
                drawWrapped(canvas, value, 80f, y + 54f, WIDTH - 160f, 42f, rowValue, maxLines = 2)
                y += 156f
            }
            row(labels.topSong, data.topTrack?.let { "${it.name} — ${it.artist}" } ?: "—")
            row(labels.topArtist, data.topArtist ?: "—")
            row(labels.topGenre, data.topGenre ?: "—")
            row(labels.afterDark, labels.afterDarkValue(data.nightMinutes, data.busiestHour))
        }

        // Footer.
        canvas.drawText(labels.byline, 80f, HEIGHT - 70f, note)
        return bitmap
    }

    private fun Labels.afterDarkValue(nightMinutes: Long, busiestHour: Int?): String {
        val hour = busiestHour?.let { String.format(Locale.getDefault(), "%02d:00", it) }
        return when {
            hour != null -> "$period · $nightMinutes min · $hour"
            else -> "$nightMinutes min"
        }
    }

    private fun textPaint(size: Float, color: Int, style: Int): Paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = Typeface.create("sans-serif", style)
    }

    /** Draws [text], wrapping on spaces up to [maxWidth], at most [maxLines] lines. */
    private fun drawWrapped(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        lineHeight: Float,
        paint: Paint,
        maxLines: Int = 3,
    ) {
        val words = text.split(' ')
        var line = ""
        var lineNo = 0
        var baseline = y
        for (word in words) {
            val candidate = if (line.isEmpty()) word else "$line $word"
            if (paint.measureText(candidate) <= maxWidth) {
                line = candidate
            } else {
                if (line.isNotEmpty()) {
                    canvas.drawText(ellipsize(line, paint, maxWidth), x, baseline, paint)
                    lineNo++
                    baseline += lineHeight
                    if (lineNo >= maxLines) return
                }
                line = word
            }
        }
        if (line.isNotEmpty() && lineNo < maxLines) {
            canvas.drawText(ellipsize(line, paint, maxWidth), x, baseline, paint)
        }
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var cut = text
        while (cut.length > 1 && paint.measureText("$cut…") > maxWidth) cut = cut.dropLast(1)
        return "$cut…"
    }
}

/**
 * Saves the poster as a PNG and returns where it went (for the toast line).
 *
 * Android 10+: MediaStore, Pictures/Haze — no permission needed.
 * Older: the app's own Pictures folder, also without a permission.
 */
object HazeRecapStore {
    fun save(context: Context, bitmap: Bitmap): String? = runCatching {
        val name = "HazeRecap-${System.currentTimeMillis()}.png"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Haze")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching null
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Pictures/Haze/$name"
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_PICTURES), "Haze")
            dir.mkdirs()
            val file = File(dir, name)
            file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
            file.absolutePath
        }
    }.getOrNull() ?: runCatching {
        // Last resort: the app's cache, so the poster is still not lost.
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "HazeRecap-${System.currentTimeMillis()}.png")
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        file.absolutePath
    }.getOrNull()

    /** Shares the poster through the app's report FileProvider. */
    fun share(context: Context, bitmap: Bitmap): Boolean = runCatching {
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "haze-recap-${System.currentTimeMillis()}.png")
        file.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
        val uri: Uri = FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("image/png")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = android.content.ClipData.newRawUri(null, uri)
        context.startActivity(
            Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
        true
    }.getOrDefault(false)
}

@Composable
private fun recapLabels(): HazeRecapPoster.Labels {
    return HazeRecapPoster.Labels(
        title = stringResource(R.string.haze_recap_title),
        period = stringResource(R.string.haze_recap_period_all),
        byline = stringResource(R.string.haze_recap_byline),
        minutesLabel = stringResource(R.string.haze_recap_minutes),
        playsLabel = stringResource(R.string.haze_recap_plays),
        artistsLabel = stringResource(R.string.haze_recap_artists),
        topSong = stringResource(R.string.haze_recap_top_song),
        topArtist = stringResource(R.string.haze_recap_top_artist),
        topGenre = stringResource(R.string.haze_recap_top_genre),
        afterDark = stringResource(R.string.haze_recap_night),
        empty = stringResource(R.string.haze_recap_empty),
    )
}

/**
 * Entry card for the monthly recap page: says what it has and opens the story.
 */
@Composable
fun HazeRecapEntryCard(
    events: List<ListeningEvent>,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val data = remember(events) { HazeRecap.compute(events) }
    val shape = ContinuousRoundedRectangle(24.dp)
    Column(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF1B1740), Color(0xFF0E1024)),
                ),
            )
            .pressable(onOpen)
            .padding(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(
                PhosphorIcons.Regular.Sparkle,
                contentDescription = null,
                tint = Color(0xFFB6C2F0),
                modifier = Modifier.size(18.dp),
            )
            Text(
                stringResource(R.string.haze_recap_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF4F7FF),
            )
            Spacer(Modifier.weight(1f))
            Text(
                stringResource(R.string.haze_recap_story_hint) + " →",
                style = MaterialTheme.typography.labelMedium,
                color = Color(0xFFB6C2F0),
            )
        }
        if (data.isEmpty) {
            Text(
                stringResource(R.string.haze_recap_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = Color(0xCCF4F7FF),
            )
        } else {
            Text(
                "${data.minutes} ${stringResource(R.string.haze_recap_minutes)} · " +
                    "${data.plays} ${stringResource(R.string.haze_recap_plays)}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.ExtraBold,
                color = Color(0xFFF4F7FF),
            )
            data.topTrack?.let { track ->
                Text(
                    "${stringResource(R.string.haze_recap_top_song)} · ${track.name} — ${track.artist}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xCCF4F7FF),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text(
            stringResource(R.string.haze_recap_byline),
            style = MaterialTheme.typography.labelSmall,
            color = Color(0x99B6C2F0),
        )
    }
}

/**
 * Haze Recap's story: three cards built from the real listening history, with
 * the poster PNG saved or shared from the last one. With no history it says
 * so plainly instead of showing zeros dressed up as a story.
 */
@Composable
fun HazeRecapStoryPage(
    events: List<ListeningEvent>,
    backdrop: Backdrop?,
    contentPadding: PaddingValues,
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val data = remember(events) { HazeRecap.compute(events) }
    val labels = recapLabels()
    var savedPath by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var page by remember { androidx.compose.runtime.mutableIntStateOf(0) }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(top = contentPadding.calculateTopPadding(), bottom = contentPadding.calculateBottomPadding())
            .padding(horizontal = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(ContinuousRoundedRectangle(22.dp))
                    .background(Color(0x14FFFFFF))
                    .pressable(onBack),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    PhosphorIcons.Regular.ArrowLeft,
                    contentDescription = stringResource(R.string.back),
                    tint = Color(0xFFF4F7FF),
                )
            }
            Text(
                stringResource(R.string.haze_recap_title),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = Color(0xFFF4F7FF),
                modifier = Modifier.padding(start = 14.dp),
            )
        }

        if (data.isEmpty) {
            RecapCard(title = stringResource(R.string.haze_recap_title)) {
                Text(
                    stringResource(R.string.haze_recap_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color(0xCCF4F7FF),
                )
                Text(
                    stringResource(R.string.haze_recap_byline),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0x99B6C2F0),
                )
            }
        } else {
            AnimatedContent(
                targetState = page % 3,
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(160)) },
                label = "hazeRecapStory",
            ) { story ->
                when (story) {
                    0 -> RecapCard(
                        title = stringResource(R.string.haze_recap_card_1),
                        onClick = { page++ },
                    ) {
                        Text(
                            data.minutes.toString(),
                            style = MaterialTheme.typography.displayMedium,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color(0xFFF4F7FF),
                        )
                        Text(
                            stringResource(R.string.haze_recap_minutes),
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFFB6C2F0),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            RecapStat(data.plays.toString(), stringResource(R.string.haze_recap_plays))
                            RecapStat(data.artists.toString(), stringResource(R.string.haze_recap_artists))
                        }
                    }
                    1 -> RecapCard(
                        title = stringResource(R.string.haze_recap_card_2),
                        onClick = { page++ },
                    ) {
                        data.topTrack?.let { track ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                Artwork(
                                    track.artworkUrl,
                                    track.name,
                                    Modifier.size(56.dp),
                                    corner = 12.dp,
                                )
                                Column {
                                    Text(
                                        stringResource(R.string.haze_recap_top_song),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color(0xFFB6C2F0),
                                    )
                                    Text(
                                        track.name,
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = Color(0xFFF4F7FF),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        "${track.artist} · ${data.topTrackPlays}${stringResource(R.string.haze_recap_plays)}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = Color(0xCCF4F7FF),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        RecapStatLine(
                            stringResource(R.string.haze_recap_top_artist),
                            "${data.topArtist.orEmpty()} · ${data.topArtistPlays}${stringResource(R.string.haze_recap_plays)}",
                        )
                        RecapStatLine(
                            stringResource(R.string.haze_recap_top_genre),
                            data.topGenre ?: "—",
                        )
                    }
                    else -> RecapCard(
                        title = stringResource(R.string.haze_recap_card_3),
                        onClick = { page++ },
                    ) {
                        RecapStatLine(
                            stringResource(R.string.haze_recap_night),
                            stringResource(R.string.haze_recap_night_value, data.nightMinutes.toInt()),
                        )
                        data.busiestHour?.let { hour ->
                            RecapStatLine(
                                stringResource(R.string.haze_recap_period_all),
                                String.format(Locale.getDefault(), "%02d:00", hour),
                            )
                        }
                        Text(
                            stringResource(R.string.haze_recap_byline),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0x99B6C2F0),
                        )
                    }
                }
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RecapAction(
                    label = stringResource(R.string.haze_recap_save),
                    icon = PhosphorIcons.Regular.DownloadSimple,
                    modifier = Modifier.weight(1f),
                ) {
                    scope.launch {
                        val path = withContext(Dispatchers.Default) {
                            val bitmap = HazeRecapPoster.render(data, labels)
                            HazeRecapStore.save(context, bitmap).also { bitmap.recycle() }
                        }
                        savedPath = path
                        toast = if (path != null) {
                            context.getString(R.string.haze_recap_saved_to, path)
                        } else {
                            context.getString(R.string.haze_recap_save_failed)
                        }
                    }
                }
                RecapAction(
                    label = stringResource(R.string.haze_recap_share),
                    icon = PhosphorIcons.Regular.ShareNetwork,
                    modifier = Modifier.weight(1f),
                ) {
                    scope.launch {
                        val bitmap = withContext(Dispatchers.Default) {
                            HazeRecapPoster.render(data, labels)
                        }
                        // The chooser is started from the main thread.
                        runCatching { HazeRecapStore.share(context, bitmap) }
                        bitmap.recycle()
                    }
                }
            }
            toast?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFB6C2F0),
                )
            }
        }
    }
}

@Composable
private fun RecapCard(
    title: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Column(
        modifier
            .fillMaxWidth()
            .clip(ContinuousRoundedRectangle(28.dp))
            .background(
                Brush.linearGradient(listOf(Color(0xFF1C1842), Color(0xFF0D0F22))),
            )
            .then(if (onClick != null) Modifier.pressable(onClick) else Modifier)
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFB6C2F0),
        )
        content()
    }
}

@Composable
private fun RecapStat(value: String, label: String) {
    Column {
        Text(
            value,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF4F7FF),
        )
        Text(label, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFB6C2F0))
    }
}

@Composable
private fun RecapStatLine(label: String, value: String) {
    Column {
        Text(label, style = MaterialTheme.typography.labelMedium, color = Color(0xFFB6C2F0))
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF4F7FF),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecapAction(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .clip(ContinuousRoundedRectangle(22.dp))
            .background(Color(0x1FFFFFFF))
            .pressable(onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        Icon(icon, contentDescription = null, tint = Color(0xFFF4F7FF), modifier = Modifier.size(18.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = Color(0xFFF4F7FF),
            modifier = Modifier.padding(start = 8.dp),
            maxLines = 1,
        )
    }
}

