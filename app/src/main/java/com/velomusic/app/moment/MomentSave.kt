package com.velomusic.app.moment

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.velomusic.app.data.Track
import com.velomusic.app.net.Http
import com.velomusic.app.player.StreamResolver
import com.velomusic.app.ui.ArtImage
import com.velomusic.app.ui.VeloMark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/*
 * Saving the year: a still of the page on screen, the long receipt, the poster card, and a
 * short film with the year's own song.
 *
 * The picture formats are the reference app's layouts (Mochy Music, GPL-3.0 - see
 * THIRD-PARTY-NOTICES.md), drawn with VeloMusic's year. The film is encoded here: frames
 * are painted into a bitmap at a fixed 30fps, a decoded stretch of the highlight song is
 * faded in and out, and MediaCodec/MediaMuxer write the H.264 + AAC file into the gallery.
 */

/** Where the exports go, in the gallery. */
private const val ALBUM_DIR = "VeloMusic"

/** Renders one still from a recorded compose layer and saves it as a PNG. */
suspend fun saveLayerPng(context: Context, layer: GraphicsLayer, name: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = layer.toImageBitmap().asAndroidBitmap()
            saveBitmap(context, bitmap, name)
        }.getOrDefault(false)
    }

suspend fun saveBitmap(context: Context, bitmap: Bitmap, name: String): Boolean =
    withContext(Dispatchers.IO) {
        runCatching {
            val fileName = "${name}-${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(
                    MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_PICTURES + "/" + ALBUM_DIR
                )
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            } ?: return@runCatching false
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }

// ------------------------------------------------------------------ the poster

/**
 * The Yearly poster: the share card the listener keeps.
 *
 * v2.9.1 drew it again as an editorial recap rather than a list on a purple field: the
 * period's own top cover washes the whole card and the colour it gives is the card's light,
 * the words are set big, the covers fan out under the headline, and the ranking below is
 * the year's five most played songs. Every colour comes from the artwork, so the picture and
 * its background are one thing instead of two (the card used to float on a fixed purple
 * gradient that belonged to no song at all).
 */
@Composable
fun MomentPoster(year: YearMoment, modifier: Modifier = Modifier) {
    val top = year.topSongs.firstOrNull()
    // The representative colour of the card is the year's own number one, read from its
    // cover: the wash, the light and the hairline all come from that one image.
    val palette = com.velomusic.app.ui.rememberArtworkPalette(top?.art)
    val base = androidx.compose.ui.graphics.Color(0xFF0A0910)
    val ink = androidx.compose.ui.graphics.Color.White
    val soft = ink.copy(alpha = 0.72f)
    val fan = (year.topSongs.map { it.art } + year.covers).filterNotNull()
        .filter { it.isNotBlank() }.distinct().take(4)
    val hours = year.minutes / 60
    val days = year.minutes % 60
    Box(
        modifier
            .width(360.dp)
            .height(640.dp)
            .background(base)
    ) {
        // The artwork as colour: one copy of the top cover behind everything, veiled, so the
        // ground is the song's own and the words never sit on a foreign purple.
        ArtImage(top?.art ?: fan.firstOrNull(), Modifier.fillMaxSize(), corner = 0.dp, iconSize = 0.dp)
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = 0.55f }
                .background(base)
        )
        // The light the artwork gives off, from the top right, and a second, quieter one at
        // the foot - the card breathes in the record's colour without a flat gradient.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 80.dp, y = (-90).dp)
                .size(360.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(palette.accent.copy(alpha = 0.55f), androidx.compose.ui.graphics.Color.Transparent)
                    )
                )
        )
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .offset(x = (-90).dp, y = 120.dp)
                .size(320.dp)
                .background(
                    androidx.compose.ui.graphics.Brush.radialGradient(
                        listOf(palette.top.copy(alpha = 0.42f), androidx.compose.ui.graphics.Color.Transparent)
                    )
                )
        )
        // The veil that keeps every word legible over any cover: dark at both ends, and a
        // little lighter where the fan sits.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        0f to base.copy(alpha = 0.70f),
                        0.42f to base.copy(alpha = 0.38f),
                        0.72f to base.copy(alpha = 0.80f),
                        1f to base.copy(alpha = 0.97f)
                    )
                )
        )
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 20.dp)) {
            // ---- the banner: the period, the mark -------------------------------
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(22.dp).clip(RoundedCornerShape(7.dp)),
                    contentAlignment = Alignment.Center
                ) { VeloMark(Modifier.size(22.dp)) }
                Spacer(Modifier.width(8.dp))
                Text(
                    "MOMENT",
                    color = ink,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 2.2.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "${year.year}",
                    color = ink.copy(alpha = 0.86f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                "올해, 당신의\n음악 순간들",
                color = ink,
                fontSize = 27.sp,
                fontWeight = FontWeight.ExtraBold,
                lineHeight = 33.sp,
                letterSpacing = (-0.9).sp
            )
            Spacer(Modifier.height(10.dp))
            Text(
                if (top != null) "가장 많이 들은 곡은 ${top.artist}의 ${top.title}" else "한 해의 음악을 모았습니다",
                color = soft,
                fontSize = 11.sp,
                maxLines = 2,
                lineHeight = 16.sp,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(14.dp))
            // ---- the fan of covers ---------------------------------------------
            Box(Modifier.fillMaxWidth().height(120.dp)) {
                Row(
                    Modifier.align(Alignment.CenterEnd),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    fan.forEachIndexed { i, art ->
                        val size = when {
                            fan.size == 1 -> 104.dp
                            i == fan.lastIndex -> 96.dp
                            i == 0 -> 60.dp
                            else -> 78.dp
                        }
                        val angle = when {
                            fan.size == 1 -> 4f
                            i == 0 -> -10f
                            i == fan.lastIndex -> 6f
                            else -> -3f
                        }
                        val lift = when {
                            fan.size == 1 -> 0.dp
                            i == fan.lastIndex -> (-8).dp
                            i == 0 -> 12.dp
                            else -> 2.dp
                        }
                        Box(
                            Modifier
                                .offset(y = lift)
                                .size(size)
                                .graphicsLayer {
                                    rotationZ = angle
                                    shadowElevation = 12.dp.toPx()
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .border(0.8.dp, ink.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                        ) {
                            ArtImage(art, Modifier.fillMaxSize(), corner = 12.dp, iconSize = 20.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // ---- the year in numbers -------------------------------------------
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                PosterBadge("${year.songCount}곡")
                PosterBadge("${hours}시간")
                PosterBadge("${days}분")
                PosterBadge("${year.artistCount} 아티스트")
            }
            Spacer(Modifier.height(18.dp))
            // ---- the ranking ---------------------------------------------------
            Text(
                "TOP SONGS",
                color = ink.copy(alpha = 0.62f),
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.8.sp
            )
            Spacer(Modifier.height(8.dp))
            year.topSongs.take(5).forEachIndexed { index, song ->
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "${index + 1}",
                        color = ink.copy(alpha = if (index == 0) 0.95f else 0.45f),
                        fontSize = if (index == 0) 15.sp else 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.width(18.dp)
                    )
                    Box(Modifier.size(28.dp).clip(RoundedCornerShape(7.dp))) {
                        ArtImage(song.art, Modifier.fillMaxSize(), corner = 7.dp, iconSize = 9.dp)
                    }
                    Spacer(Modifier.width(9.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            song.title,
                            color = ink,
                            fontSize = 11.5.sp,
                            fontWeight = if (index == 0) FontWeight.ExtraBold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            song.artist,
                            color = soft,
                            fontSize = 9.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        "${song.plays}회",
                        color = ink.copy(alpha = 0.55f),
                        fontSize = 9.sp
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            // ---- the artists, in one line, and the mark ------------------------
            if (year.topArtists.isNotEmpty()) {
                Text(
                    year.topArtists.take(3).joinToString("  ·  ") { it.name },
                    color = ink.copy(alpha = 0.80f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(10.dp))
            }
            Box(Modifier.fillMaxWidth().height(0.8.dp).background(ink.copy(alpha = 0.14f)))
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                VeloMark(Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text(
                    "VeloMusic",
                    color = ink.copy(alpha = 0.92f),
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.4.sp
                )
                Spacer(Modifier.weight(1f))
                Text(
                    "moment.velomusic",
                    color = ink.copy(alpha = 0.42f),
                    fontSize = 9.sp
                )
            }
        }
    }
}

/** One of the year's numbers, as a quiet pill on the artwork. */
@Composable
private fun PosterBadge(label: String) {
    Text(
        label,
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.90f),
        fontSize = 9.5.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 5.dp)
    )
}

// ------------------------------------------------------------------ the receipt

/**
 * The whole year as a receipt: every section the story has, printed in order, so it can be
 * saved as one long picture without a cut.
 */
@Composable
fun MomentReceipt(year: YearMoment, modifier: Modifier = Modifier) {
    Column(
        modifier
            .width(320.dp)
            // The receipt is longer than the screen on purpose: it is measured without a
            // height limit so the saved picture has every line of it, not just the visible
            // first screen.
            .wrapContentHeight(unbounded = true)
            .background(androidx.compose.ui.graphics.Color(0xFF10131C))
            .padding(22.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            VeloMark(Modifier.size(28.dp))
            Spacer(Modifier.width(8.dp))
            Text("VeloMusic", color = androidx.compose.ui.graphics.Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(momentTag(year.year), color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "${year.year}년 감상 영수증",
            color = androidx.compose.ui.graphics.Color.White,
            fontSize = 20.sp,
            fontWeight = FontWeight.ExtraBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "${year.year}년 1월 1일 – 12월 31일",
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.55f),
            fontSize = 9.sp
        )
        ReceiptDots()
        ReceiptRow("총 감상 시간", "${YearMomentBuilder.number(year.minutes)}분")
        ReceiptRow("재생 횟수", "${YearMomentBuilder.number(year.plays.toLong())}회")
        ReceiptRow("들은 곡", "${year.songCount}곡")
        ReceiptRow("아티스트", "${year.artistCount}명")
        ReceiptRow("감상한 날", "${year.distinctDays}일")
        if (year.biggestDayLabel.isNotBlank()) {
            ReceiptRow("가장 많이 들은 날", "${year.biggestDayLabel} · ${year.biggestDayMinutes}분")
        }
        ReceiptDots()
        ReceiptSection("TOP SONGS")
        year.topSongs.take(5).forEachIndexed { i, song ->
            ReceiptRow("${i + 1}. ${song.title}", "${song.plays}회")
        }
        ReceiptDots()
        ReceiptSection("TOP ARTISTS")
        year.topArtists.take(5).forEachIndexed { i, artist ->
            ReceiptRow("${i + 1}. ${artist.name}", "${YearMomentBuilder.number(artist.minutes)}분")
        }
        if (year.topAlbums.isNotEmpty()) {
            ReceiptDots()
            ReceiptSection("TOP ALBUMS")
            year.topAlbums.take(4).forEachIndexed { i, album ->
                ReceiptRow("${i + 1}. ${album.title}", "${album.plays}회")
            }
        }
        if (year.genres.isNotEmpty()) {
            ReceiptDots()
            ReceiptSection("GENRES")
            year.genres.take(5).forEach { genre ->
                ReceiptRow(genre.name, "${(genre.share * 100).roundToInt()}%")
            }
        }
        if (year.streak != null) {
            ReceiptDots()
            ReceiptSection("STREAK")
            ReceiptRow(year.streak.artist, "${year.streak.months}개월 연속 1위")
        }
        ReceiptDots()
        Text(
            "올해도 음악과 함께였어요",
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f),
            fontSize = 11.sp,
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("VeloMusic", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.5f), fontSize = 9.sp)
            Spacer(Modifier.weight(1f))
            Text("${year.year % 100}", color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.8f), fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
        }
    }
}

@Composable
private fun ReceiptDots() {
    Text(
        "- - - - - - - - - - - - - - - - - - - - - - - - -",
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.16f),
        fontSize = 9.sp,
        modifier = Modifier.padding(vertical = 6.dp)
    )
}

@Composable
private fun ReceiptSection(title: String) {
    Text(
        title,
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.55f),
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(bottom = 4.dp)
    )
}

@Composable
private fun ReceiptRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            label,
            color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.86f),
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(value, color = androidx.compose.ui.graphics.Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ------------------------------------------------------------------ the film

/** The film's frame and clock. */
const val FilmWidth = 720
const val FilmHeight = 1280
const val FilmFps = 30
const val FilmSeconds = 16f
private const val FilmFrameCount = (FilmSeconds * FilmFps).toInt()

/** Where the song's stretch starts when the year is played as a film. */
const val FilmAudioStartShare = 0.25f

/** The two fades' lengths, in seconds. */
const val FilmFadeInSec = 0.9f
const val FilmFadeOutSec = 2.0f

/**
 * The gain of the film's own soundtrack at [second] into it: silent, in over the first
 * beat, out over the last two, 1 in between. Pure, so a test can hold the envelope still.
 */
fun filmGain(second: Float): Float {
    if (second < 0f || second > FilmSeconds) return 0f
    val rise = (second / FilmFadeInSec).coerceIn(0f, 1f)
    val fall = ((FilmSeconds - second) / FilmFadeOutSec).coerceIn(0f, 1f)
    return (rise * fall).coerceIn(0f, 1f)
}

/**
 * The year as a short film: six beats of the story, painted frame by frame, with a stretch
 * of the highlight song under it.
 *
 * Compose cannot be drawn off-screen frame by frame, so the film paints its own frames with
 * the same layout numbers the story uses; what is saved is the same shape of the year, at
 * the same clock, in one file.
 */
class MomentFilm(private val year: YearMoment) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.BOLD)
        color = Color.WHITE
    }
    private val coverPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true }
    private val clipPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val covers = arrayListOf<Bitmap>()
    private var tint: Int = Color.rgb(28, 32, 64)

    /** Loads the year's covers once, at the size the film draws them. */
    suspend fun prepare() {
        withContext(Dispatchers.IO) {
            val urls = (year.topSongs.mapNotNull { it.art } + year.topArtists.mapNotNull { it.art })
                .distinct()
                .take(8)
            for (url in urls) {
                val bitmap = runCatching {
                    val request = Request.Builder().url(url).build()
                    Http.client.newCall(request).execute().use { response ->
                        val bytes = response.body?.bytes() ?: return@use null
                        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
                        Bitmap.createScaledBitmap(raw, 360, 360, true)
                    }
                }.getOrNull()
                if (bitmap != null) covers.add(bitmap)
            }
            tint = covers.firstOrNull()?.let { darkestAverage(it) } ?: Color.rgb(28, 32, 64)
        }
    }

    private fun darkestAverage(bitmap: Bitmap): Int {
        var r = 0L
        var g = 0L
        var b = 0L
        var n = 0
        val step = (bitmap.width / 24).coerceAtLeast(1)
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val c = bitmap.getPixel(x, y)
                r += Color.red(c); g += Color.green(c); b += Color.blue(c); n++
                x += step
            }
            y += step
        }
        if (n == 0) return Color.rgb(28, 32, 64)
        return Color.rgb(
            (r / n * 0.8f).toInt().coerceIn(0, 255),
            (g / n * 0.8f).toInt().coerceIn(0, 255),
            (b / n * 0.9f).toInt().coerceIn(0, 255)
        )
    }

    fun frameAt(seconds: Float): Bitmap {
        val bitmap = Bitmap.createBitmap(FilmWidth, FilmHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawBackdrop(canvas, seconds)
        when {
            seconds < 3.2f -> beatOpening(canvas, seconds)
            seconds < 6.0f -> beatMinutes(canvas, seconds - 3.2f)
            seconds < 8.6f -> beatArtist(canvas, seconds - 6.0f)
            seconds < 11.2f -> beatSong(canvas, seconds - 8.6f)
            seconds < 13.6f -> beatGenre(canvas, seconds - 11.2f)
            else -> beatOutro(canvas, seconds - 13.6f)
        }
        return bitmap
    }

    private fun drawBackdrop(canvas: Canvas, seconds: Float) {
        canvas.drawColor(Color.BLACK)
        val drift = sin(seconds * 0.35f) * 0.08f
        paint.shader = LinearGradient(
            0f, 0f, FilmWidth.toFloat(), FilmHeight.toFloat(),
            intArrayOf(tint, darken(tint, 0.55f), Color.rgb(8, 9, 16)),
            floatArrayOf(0f, 0.55f + drift, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawRect(0f, 0f, FilmWidth.toFloat(), FilmHeight.toFloat(), paint)
        paint.shader = null
        covers.firstOrNull()?.let { cover ->
            paint.alpha = 60
            canvas.save()
            canvas.rotate(-8f, FilmWidth / 2f, FilmHeight / 2f)
            canvas.drawBitmap(
                cover, null,
                RectF(-FilmWidth * 0.35f, FilmHeight * 0.1f, FilmWidth * 1.35f, FilmHeight * 0.9f),
                paint
            )
            canvas.restore()
            paint.alpha = 255
        }
    }

    private fun beatOpening(canvas: Canvas, t: Float) {
        val rows = floatArrayOf(430f, 560f, 690f, 820f)
        for (i in rows.indices) {
            val appear = smoothstep((t - 0.1f - i * 0.12f) / 0.8f)
            if (appear <= 0f) continue
            textPaint.textSize = 250f - i * 18f
            textPaint.alpha = ((if (i == 0) 1f else 0.55f - i * 0.1f) * appear * 255).toInt().coerceIn(0, 255)
            val slide = (1f - appear) * 120f
            canvas.drawText(year.yearLabel, 40f + i * 24f + slide, rows[i], textPaint)
        }
        textPaint.alpha = (smoothstep((t - 1.2f) / 0.9f) * 255).toInt().coerceIn(0, 255)
        textPaint.textSize = 34f
        canvas.drawText(momentTag(year.year), 60f, FilmHeight - 190f, textPaint)
        textPaint.alpha = 255
    }

    private fun beatMinutes(canvas: Canvas, t: Float) {
        val shown = smoothstep(t / 1.2f)
        val scaled = (year.minutes * shown).toLong()
        textPaint.textSize = 34f
        textPaint.alpha = (smoothstep(t / 0.6f) * 200).toInt().coerceIn(0, 255)
        canvas.drawText("내 감상 시간", 62f, 470f, textPaint)
        textPaint.textSize = 190f
        textPaint.alpha = 255
        canvas.drawText(YearMomentBuilder.number(scaled), 60f, 700f, textPaint)
        textPaint.textSize = 40f
        textPaint.alpha = 190
        canvas.drawText("분", 62f, 770f, textPaint)
        if (year.biggestDayLabel.isNotBlank()) {
            textPaint.alpha = (smoothstep((t - 1.1f) / 0.8f) * 220).toInt().coerceIn(0, 255)
            textPaint.textSize = 46f
            textPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(year.biggestDayLabel, FilmWidth - 60f, FilmHeight - 260f, textPaint)
            textPaint.textAlign = Paint.Align.LEFT
        }
    }

    private fun beatArtist(canvas: Canvas, t: Float) {
        val hero = year.topArtists.firstOrNull() ?: return
        val appear = smoothstep(t / 1.1f)
        val rise = (1f - appear) * 400f
        val circle = 420f
        val left = (FilmWidth - circle) / 2f
        val top = 240f - rise
        drawCover(canvas, hero.art, left, top, circle, circle / 2f, appear)
        textPaint.textSize = 72f
        textPaint.alpha = (appear * 255).toInt().coerceIn(0, 255)
        textPaint.textAlign = Paint.Align.CENTER
        drawEllipsizedCentered(canvas, hero.name, FilmWidth / 2f, 850f, FilmWidth - 100f)
        textPaint.textSize = 30f
        textPaint.alpha = (appear * 190).toInt()
        canvas.drawText("${hero.plays}회 재생 · ${hero.minutes}분", FilmWidth / 2f, 900f, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun beatSong(canvas: Canvas, t: Float) {
        val hero = year.topSongs.firstOrNull() ?: return
        val drift = 60f - 90f * smoothstep(t / 1.4f)
        for (i in 0 until 3) {
            val left = 70f + i * 200f - drift
            val appear = smoothstep((t - 0.05f * i) / 0.9f)
            drawCover(canvas, year.topSongs.getOrNull(i)?.art, left, 330f, 235f, 26f, appear)
        }
        val e = smoothstep((t - 0.8f) / 0.9f)
        textPaint.textSize = 34f
        textPaint.alpha = (e * 210).toInt()
        canvas.drawText("TOP SONG", 60f, 700f, textPaint)
        textPaint.textSize = 56f
        textPaint.alpha = (e * 255).toInt()
        drawEllipsized(canvas, hero.title, 60f, 770f, FilmWidth - 120f, textPaint)
        textPaint.textSize = 30f
        textPaint.alpha = (e * 190).toInt()
        canvas.drawText("${hero.artist} · ${hero.plays}회", 60f, 820f, textPaint)
    }

    private fun beatGenre(canvas: Canvas, t: Float) {
        val genres = year.genres
        if (genres.isEmpty()) return
        val count = 6
        for (i in 0 until count) {
            val angle = 2f * PI.toFloat() * i / count + 0.5f * t - PI.toFloat() / 2f
            val radius = 250f + 60f * t
            val size = 150f
            val cx = FilmWidth / 2f + cos(angle) * radius
            val cy = 520f + sin(angle) * radius
            drawCover(
                canvas,
                year.cascadeCovers.getOrNull(i % year.cascadeCovers.size),
                cx - size / 2f, cy - size / 2f, size, 26f,
                smoothstep(t / 0.8f)
            )
        }
        textPaint.textSize = 54f
        textPaint.alpha = 255
        canvas.drawText(genres.first().name, 60f, FilmHeight - 220f, textPaint)
        textPaint.textSize = 28f
        textPaint.alpha = 190
        canvas.drawText(
            "가장 좋아한 장르 · ${(genres.first().share * 100).roundToInt()}%",
            60f, FilmHeight - 175f, textPaint
        )
    }

    private fun beatOutro(canvas: Canvas, t: Float) {
        val e = smoothstep(t / 1f)
        textPaint.textSize = 56f
        textPaint.alpha = (e * 220).toInt()
        canvas.drawText("또 한 해가 지나갔어요", 60f, 300f, textPaint)
        textPaint.textSize = 34f
        textPaint.alpha = (e * 170).toInt()
        canvas.drawText("VeloMusic · " + momentTag(year.year), 60f, 360f, textPaint)
        textPaint.textSize = 300f
        textPaint.alpha = (smoothstep((t - 0.6f) / 1.2f) * 235).toInt()
        canvas.drawText(year.yearLabel, -20f, FilmHeight - 80f, textPaint)
    }

    private fun drawCover(
        canvas: Canvas,
        url: String?,
        left: Float,
        top: Float,
        size: Float,
        radius: Float,
        alpha: Float
    ) {
        if (alpha <= 0.003f) return
        val index = year.topSongs.indexOfFirst { it.art == url }.let { if (it >= 0) it else year.topArtists.indexOfFirst { it.art == url } }
        val bitmap = covers.getOrNull(if (index >= 0) index else 0)
        clipPaint.color = Color.argb(
            (alpha * 255).toInt().coerceIn(0, 255),
            Color.red(tint), Color.green(tint), Color.blue(tint)
        )
        val rect = RectF(left, top, left + size, top + size)
        canvas.drawRoundRect(rect, radius, radius, clipPaint)
        if (bitmap != null) {
            coverPaint.alpha = (alpha * 255).toInt().coerceIn(0, 255)
            canvas.save()
            canvas.clipRect(rect)
            canvas.drawBitmap(bitmap, null, rect, coverPaint)
            canvas.restore()
        }
    }

    private fun drawEllipsized(canvas: Canvas, text: String, x: Float, baseline: Float, width: Float, paint: Paint) {
        var cut = text
        while (cut.length > 1 && paint.measureText(cut) > width) cut = cut.dropLast(1)
        canvas.drawText(if (cut.length < text.length) "$cut…" else cut, x, baseline, paint)
    }

    private fun drawEllipsizedCentered(canvas: Canvas, text: String, cx: Float, baseline: Float, width: Float) {
        var cut = text
        while (cut.length > 1 && textPaint.measureText(cut) > width) cut = cut.dropLast(1)
        canvas.drawText(if (cut.length < text.length) "$cut…" else cut, cx, baseline, textPaint)
    }

    private fun smoothstep(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3f - 2f * x)
    }

    private fun darken(color: Int, factor: Float): Int = Color.rgb(
        (Color.red(color) * factor).toInt().coerceIn(0, 255),
        (Color.green(color) * factor).toInt().coerceIn(0, 255),
        (Color.blue(color) * factor).toInt().coerceIn(0, 255)
    )
}

/**
 * Encodes the film: H.264 frames from [MomentFilm] plus a stretch of the highlight song,
 * faded in and out, into one MP4 in the gallery.
 *
 * The audio is decoded, scaled by [filmGain] and encoded again to AAC; when any part of
 * that chain fails the film is still saved, silently, and says so.
 */
class MomentFilmEncoder(
    private val context: Context,
    private val year: YearMoment
) {

    /** 0..1 while the film is made. */
    @Volatile
    var progress: Float = 0f
        private set

    data class Result(val saved: Boolean, val withAudio: Boolean, val message: String)

    suspend fun render(track: Track?): Result = withContext(Dispatchers.IO) {
        val film = MomentFilm(year)
        film.prepare()
        val audioFile = track?.let { downloadAudio(it) }
        val encodedAudio = audioFile?.let { runCatching { encodeAudio(it) }.getOrNull() }
        val outFile = File(context.cacheDir, "moment-film-${System.currentTimeMillis()}.mp4")
        val ok = runCatching { encodeVideo(film, encodedAudio, outFile) }.getOrElse { error ->
            return@withContext Result(false, false, "영상을 만들지 못했습니다: ${error.message ?: "알 수 없는 오류"}")
        }
        if (!ok) return@withContext Result(false, false, "인코더를 열지 못했습니다")
        val saved = saveVideo(outFile)
        Result(
            saved = saved,
            withAudio = encodedAudio != null,
            message = when {
                !saved -> "영상을 저장하지 못했습니다"
                encodedAudio != null -> "배경 음악과 함께 저장했습니다"
                else -> "영상을 저장했습니다 (배경 음악은 넣지 못했습니다)"
            }
        )
    }

    // ------------------------------------------------------------------ video

    private fun pickColorFormat(codec: MediaCodec): Int {
        val caps = runCatching {
            codec.codecInfo.getCapabilitiesForType(MediaFormat.MIMETYPE_VIDEO_AVC)
        }.getOrNull() ?: return MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        val formats = caps.colorFormats.toSet()
        return when {
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
            formats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible) ->
                MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible
            else -> MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar
        }
    }

    private fun encodeVideo(film: MomentFilm, audio: EncodedAudio?, outFile: File): Boolean {
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        val colorFormat = pickColorFormat(codec)
        val format = MediaFormat.createVideoFormat(
            MediaFormat.MIMETYPE_VIDEO_AVC, FilmWidth, FilmHeight
        ).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat)
            setInteger(MediaFormat.KEY_BIT_RATE, 4_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, FilmFps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
        }
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()

        val muxer = MediaMuxer(outFile.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        var audioTrack = -1
        audio?.let {
            if (it.samples.isNotEmpty()) audioTrack = muxer.addTrack(it.format)
        }
        var videoTrack = -1
        var started = false
        val info = MediaCodec.BufferInfo()

        fun writeVideo(endOfStream: Boolean) {
            while (true) {
                val index = codec.dequeueOutputBuffer(info, if (endOfStream) 10_000L else 0L)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        videoTrack = muxer.addTrack(codec.outputFormat)
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        if (buffer != null && info.size > 0 && videoTrack >= 0) {
                            if (!started) {
                                muxer.start()
                                started = true
                            }
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            muxer.writeSampleData(videoTrack, buffer, info)
                        }
                        codec.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        val yuv = ByteArray(FilmWidth * FilmHeight * 3 / 2)
        var frames = 0
        for (i in 0 until FilmFrameCount) {
            val bitmap = film.frameAt(i / FilmFps.toFloat())
            argbToYuv(bitmap, yuv, colorFormat)
            bitmap.recycle()
            val inputIndex = codec.dequeueInputBuffer(10_000L)
            if (inputIndex >= 0) {
                val input = codec.getInputBuffer(inputIndex)
                if (input != null) {
                    input.clear()
                    input.put(yuv)
                    codec.queueInputBuffer(
                        inputIndex, 0, yuv.size,
                        (i * 1_000_000L) / FilmFps,
                        0
                    )
                    frames++
                }
            }
            writeVideo(false)
            progress = 0.05f + 0.85f * (i + 1) / FilmFrameCount
        }
        val endIndex = codec.dequeueInputBuffer(10_000L)
        if (endIndex >= 0) {
            codec.queueInputBuffer(
                endIndex, 0, 0,
                (frames * 1_000_000L) / FilmFps,
                MediaCodec.BUFFER_FLAG_END_OF_STREAM
            )
        }
        writeVideo(true)

        if (started && audioTrack >= 0) {
            audio?.samples?.forEach { (bytes, pts) ->
                val buffer = ByteBuffer.allocateDirect(bytes.size)
                buffer.put(bytes)
                buffer.position(0)
                val bufferInfo = MediaCodec.BufferInfo()
                bufferInfo.set(0, bytes.size, pts, 0)
                runCatching { muxer.writeSampleData(audioTrack, buffer, bufferInfo) }
            }
        }

        runCatching { codec.stop() }
        codec.release()
        if (started) runCatching { muxer.stop() }
        muxer.release()
        progress = 1f
        return started
    }

    /** ARGB8888 -> the encoder's own YUV layout (NV12 by default, I420 when asked for). */
    private fun argbToYuv(bitmap: Bitmap, out: ByteArray, colorFormat: Int) {
        val w = FilmWidth
        val h = FilmHeight
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val planar = colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar
        val frameSize = w * h
        var vIndex = frameSize + (frameSize / 4) // I420: after U
        var uIndex = frameSize
        if (!planar) {
            uIndex = frameSize
            vIndex = frameSize + 1
        }
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = pixels[y * w + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yv = ((66 * r + 129 * g + 25 * b + 128) shr 8) + 16
                out[y * w + x] = yv.coerceIn(0, 255).toByte()
            }
        }
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                var rSum = 0
                var gSum = 0
                var bSum = 0
                for (dy in 0 until 2) {
                    for (dx in 0 until 2) {
                        val c = pixels[(y + dy).coerceAtMost(h - 1) * w + (x + dx).coerceAtMost(w - 1)]
                        rSum += (c shr 16) and 0xFF
                        gSum += (c shr 8) and 0xFF
                        bSum += c and 0xFF
                    }
                }
                val r = rSum / 4
                val g = gSum / 4
                val b = bSum / 4
                val u = ((-38 * r - 74 * g + 112 * b + 128) shr 8) + 128
                val v = ((112 * r - 94 * g - 18 * b + 128) shr 8) + 128
                val chromaIndex = (y / 2) * (w / 2) + (x / 2)
                if (planar) {
                    out[uIndex + chromaIndex] = u.coerceIn(0, 255).toByte()
                    out[vIndex + chromaIndex] = v.coerceIn(0, 255).toByte()
                } else {
                    val base = uIndex + chromaIndex * 2
                    out[base] = u.coerceIn(0, 255).toByte()
                    out[base + 1] = v.coerceIn(0, 255).toByte()
                }
                x += 2
            }
            y += 2
        }
    }

    // ------------------------------------------------------------------ audio

    class EncodedAudio(
        val format: MediaFormat,
        val samples: List<Pair<ByteArray, Long>>
    )

    /**
     * The song's stretch, decoded to PCM, scaled by [filmGain] and encoded to AAC.
     *
     * The first [FilmAudioStartShare] of the song is skipped (the part everyone has heard)
     * and the next [FilmSeconds] are taken; short songs simply give what they have and the
     * film's audio ends early rather than being padded.
     */
    private fun encodeAudio(file: File): EncodedAudio? {
        val extractor = MediaExtractor()
        extractor.setDataSource(file.path)
        var audioIn = -1
        var inputFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) {
                audioIn = i
                inputFormat = format
                break
            }
        }
        if (audioIn < 0 || inputFormat == null) return null
        extractor.selectTrack(audioIn)
        val durationUs = inputFormat.getLong(MediaFormat.KEY_DURATION)
        val startUs = (durationUs * FilmAudioStartShare).toLong()
        extractor.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)

        val decoder = MediaCodec.createDecoderByType(inputFormat.getString(MediaFormat.KEY_MIME)!!)
        decoder.configure(inputFormat, null, null, 0)
        decoder.start()

        val sampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        val channels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        encoder.configure(
            MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            },
            null, null, MediaCodec.CONFIGURE_FLAG_ENCODE
        )
        encoder.start()

        val samples = ArrayList<Pair<ByteArray, Long>>()
        var outputFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()
        val clipStartUs = startUs
        val clipEndUs = startUs + FilmSeconds * 1_000_000L

        fun drainEncoder(end: Boolean) {
            while (true) {
                val index = encoder.dequeueOutputBuffer(info, if (end) 10_000L else 0L)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> return
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = encoder.outputFormat
                    index >= 0 -> {
                        val buffer = encoder.getOutputBuffer(index)
                        if (buffer != null && info.size > 0 && outputFormat != null) {
                            val bytes = ByteArray(info.size)
                            buffer.position(info.offset)
                            buffer.get(bytes, 0, info.size)
                            samples.add(bytes to info.presentationTimeUs)
                        }
                        encoder.releaseOutputBuffer(index, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return
                    }
                }
            }
        }

        fun feed(pcm: ByteBuffer, presentationUs: Long) {
            val index = encoder.dequeueInputBuffer(10_000L)
            if (index >= 0) {
                val input = encoder.getInputBuffer(index) ?: return
                input.clear()
                input.put(pcm)
                encoder.queueInputBuffer(index, 0, pcm.position(), presentationUs, 0)
            }
        }

        // Decode, scale and feed, until the clip's end.
        var finished = false
        val pcmBuffer = ByteArray(64 * 1024)
        while (!finished) {
            val inIndex = decoder.dequeueInputBuffer(10_000L)
            if (inIndex >= 0) {
                val input = decoder.getInputBuffer(inIndex)!!
                val sampleSize = extractor.readSampleData(input, 0)
                if (sampleSize < 0 || extractor.sampleTime > clipEndUs) {
                    decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    finished = true
                } else {
                    decoder.queueInputBuffer(inIndex, 0, sampleSize, extractor.sampleTime, 0)
                    extractor.advance()
                }
            }
            var decoderDone = false
            while (!decoderDone) {
                val outIndex = decoder.dequeueOutputBuffer(info, 0L)
                when {
                    outIndex == MediaCodec.INFO_TRY_AGAIN_LATER -> decoderDone = true
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outIndex >= 0 -> {
                        val buffer = decoder.getOutputBuffer(outIndex)
                        if (buffer != null && info.size > 0) {
                            val pts = info.presentationTimeUs
                            val offset = (pts - clipStartUs) / 1_000_000f
                            val gain = filmGain(offset)
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            val count = info.size
                            if (count <= pcmBuffer.size) {
                                buffer.get(pcmBuffer, 0, count)
                                // 16-bit PCM: scale each sample by the fade.
                                var i = 0
                                while (i + 1 < count) {
                                    val lo = pcmBuffer[i].toInt() and 0xFF
                                    val hi = pcmBuffer[i + 1].toInt()
                                    val sample = ((hi shl 8) or lo).toShort().toInt()
                                    val scaled = (sample * gain).toInt().coerceIn(-32768, 32767)
                                    pcmBuffer[i] = (scaled and 0xFF).toByte()
                                    pcmBuffer[i + 1] = ((scaled shr 8) and 0xFF).toByte()
                                    i += 2
                                }
                                val pcm = ByteBuffer.allocateDirect(count)
                                pcm.put(pcmBuffer, 0, count)
                                pcm.position(0)
                                feed(pcm, pts - clipStartUs)
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) decoderDone = true
                    }
                }
            }
            drainEncoder(false)
            if (finished) break
        }
        val endIndex = encoder.dequeueInputBuffer(10_000L)
        if (endIndex >= 0) {
            encoder.queueInputBuffer(endIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        drainEncoder(true)

        runCatching { decoder.stop() }
        decoder.release()
        runCatching { encoder.stop() }
        encoder.release()
        extractor.release()
        val format = outputFormat ?: return null
        if (samples.isEmpty()) return null
        return EncodedAudio(format, samples)
    }

    private suspend fun downloadAudio(track: Track): File? = withContext(Dispatchers.IO) {
        runCatching {
            val data = StreamResolver.player(track.id, force = true)
            val url = StreamResolver.chooseAudio(data)?.url ?: return@runCatching null
            val agent = data.userAgent.ifBlank { Http.USER_AGENT }
            val file = File(context.cacheDir, "moment-audio-${track.id}.m4a")
            if (file.exists() && file.length() > 0) return@runCatching file
            val request = Request.Builder().url(url).header("User-Agent", agent).build()
            Http.client.newCall(request).execute().use { response ->
                val body = response.body ?: return@runCatching null
                file.outputStream().use { out -> body.byteStream().copyTo(out) }
            }
            file
        }.getOrNull()
    }

    private suspend fun saveVideo(file: File): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "VeloMusic-${momentTag(year.year).replace(" ", "")}-${System.currentTimeMillis()}.mp4")
                put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/" + ALBUM_DIR)
                if (Build.VERSION.SDK_INT >= 29) put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@runCatching false
            resolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            } ?: return@runCatching false
            if (Build.VERSION.SDK_INT >= 29) {
                values.clear()
                values.put(MediaStore.MediaColumns.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            true
        }.getOrDefault(false)
    }
}
