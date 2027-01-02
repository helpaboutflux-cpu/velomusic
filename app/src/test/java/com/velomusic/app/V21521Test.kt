package com.velomusic.app

import androidx.compose.ui.graphics.Color
import com.velomusic.app.data.LibraryState
import com.velomusic.app.data.Profile
import com.velomusic.app.data.Profiles
import com.velomusic.app.data.SyncMerge
import com.velomusic.app.data.SyncProfiles
import com.velomusic.app.data.Track
import com.velomusic.app.data.TrackKind
import com.velomusic.app.net.LyricLine
import com.velomusic.app.net.LyricWord
import com.velomusic.app.ui.CoverSeed
import com.velomusic.app.ui.DrawerSweep
import com.velomusic.app.ui.LyricsSpec
import com.velomusic.app.ui.NavSpec
import com.velomusic.app.ui.PlayerField
import com.velomusic.app.ui.PlayerFullBleed
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * v2.15.22 — 4B 하단 가사 미리보기 단어별(word-by-word) 싱크, 앨범 커버 색 추출·플레이어 필드
 * 강화(라이트 L 0.87 / 다크 L 0.17), 그리고 플레이어에서 좋아요를 누른 뒤 시간이 지나면
 * 꺼지던 버그(계정의 오래된 hiddenLikes tombstone 이 방금 켠 좋아요를 덮어쓰던 문제)의 수정.
 */
class V21521Test {

    private val app = File(if (File("src/main").isDirectory) "." else "app")

    private fun source(name: String): String =
        File(app, "src/main/java/com/velomusic/app/$name").readText()

    private fun track(id: String, title: String) = Track(id = id, title = title, artist = "가수", kind = TrackKind.MUSIC)

    // ---- 0. version pins ---------------------------------------------------------------

    @Test
    fun versionIs21521() {
        assertEquals("2.15.35", BuildConfig.VERSION_NAME)
        assertEquals(90, BuildConfig.VERSION_CODE)
        val gradle = File(app, "build.gradle.kts").readText()
        assertTrue(gradle.contains("versionCode = 90"))
        assertTrue(gradle.contains("versionName = \"2.15.35\""))
        assertTrue(
            File(app, "release-notes-2.15.33.md").isFile ||
                File("release-notes-2.15.33.md").isFile ||
                File("../release-notes-2.15.33.md").isFile
        )
    }

    // ---- 1. the 4B drawer's live lyric preview sings word by word ----------------------

    @Test
    fun theDrawerPreviewUsesWordSweepWhenTheLineCarriesWordTiming() {
        val ui = source("ui/PlayerScreen.kt")
        val preview = ui.substringAfter("private fun Player4BLyricPreview(").substringBefore("private fun QualityBadge(")
        // Word-timed lines go to the sweep composable; the line-level bold preview stays as the
        // fallback for line-timed / plain lyrics.
        assertTrue(preview.contains("if (line != null && line.hasWords && DrawerSweep.ranges(line) != null) {"))
        assertTrue(preview.contains("DrawerWordLine(line = line, playhead = playhead, ink = ink, style = style)"))
        assertTrue(preview.contains("color = ink.copy(alpha = 0.94f)"))
        assertTrue(preview.contains("fontWeight = FontWeight.Bold"))
        // The preview is still plain text on the drawer's own gesture: no taps of its own.
        assertFalse(preview.contains("clickable"))
        assertFalse(preview.contains("pointerInput"))

        val word = ui.substringAfter("private fun DrawerWordLine(").substringBefore("private fun QualityBadge(")
        // Two copies of the line: the dim "not sung yet" tone underneath, full ink on top.
        assertTrue(word.contains("color = dim"))
        assertTrue(word.contains("color = ink"))
        assertTrue(word.contains("val dim = ink.copy(alpha = PlayerFullBleed.DRAWER_LYRIC_DIM_ALPHA)"))
        // The ink is clipped to the sung edge; the clock is read inside the draw lambda, so a
        // frame only redraws this one text instead of recomposing the drawer.
        val draw = word.substringAfter(".drawWithContent {").substringBefore("if (edge <= 0f)")
        assertTrue(draw.contains("DrawerSweep.place(line, playhead.lyricMs)"))
        assertTrue(draw.contains("DrawerSweep.edgePx("))
        assertTrue(word.contains("clipRect(right = edge) { this@drawWithContent.drawContent() }"))
        assertFalse(word.contains("playhead.ms"))

        // The dim tone sits in the brief's range (0.34..0.40) and never equals the full ink.
        assertTrue(PlayerFullBleed.DRAWER_LYRIC_DIM_ALPHA in 0.34f..0.40f)
        assertTrue(PlayerFullBleed.DRAWER_LYRIC_DIM_ALPHA < 1f)

        // The drawer keeps its gestures, dots and the cleaned lyrics it is handed.
        val drawer = ui.substringAfter("private fun Player4BDrawer(").substringBefore("private fun Player4BLyricPreview(")
        assertTrue(drawer.contains("Player4BLyricPreview(lines = previewLines, playhead = playhead)"))
        assertTrue(drawer.contains("PlayerPages.order"))
        assertTrue(drawer.contains("detectDragGestures("))
        assertTrue(drawer.contains("위로 쓸어올려 가사 · 대기열"))
    }

    @Test
    fun theSweepWalksTheWordBeingSungAndStopsAtTheLinesEnd() {
        // A krc-style line: syllable tokens, trimmed, that still spell the line's own text.
        val line = LyricLine(
            startMs = 1_000,
            endMs = 3_000,
            text = "새로움이 필요해",
            words = listOf(
                LyricWord("새로", 1_000, 1_600),
                LyricWord("움이", 1_600, 1_900),
                LyricWord("필요해", 2_000, 2_800)
            )
        )
        val ranges = DrawerSweep.ranges(line)
        assertNotNull(ranges)
        assertEquals(listOf(0..1, 2..3, 5..7), ranges)

        // Before the line starts: nothing is lit yet, the edge rests at the text's start.
        val before = DrawerSweep.place(line, 0L)
        assertNotNull(before)
        assertEquals(0f, before!!.fraction, 0f)
        assertFalse(before.done)
        // The page's own lead (120ms) is kept: at 900ms the first word (1_000) is just lit.
        assertEquals(120L, LyricsSpec.WORD_LEAD_MS)
        val lead = DrawerSweep.place(line, 900L)
        assertNotNull(lead)
        assertTrue(lead!!.fraction > 0f)
        // Halfway through the first word: chars 0..1 of the text, 50%.
        val half = DrawerSweep.place(line, 1_180L)
        assertNotNull(half)
        assertEquals(0, half!!.wordStart)
        assertEquals(2, half.wordEnd)
        assertEquals(0.5f, half.fraction, 0.02f)
        // In the pause after a word its own end stays the edge (fully lit, clamped at 1).
        val gap = DrawerSweep.place(line, 1_950L, leadMs = 0L)
        assertEquals(2, gap!!.wordStart)
        assertEquals(4, gap.wordEnd)
        assertEquals(1f, gap.fraction, 0.01f)
        // After the last word's end the whole line is lit.
        val done = DrawerSweep.place(line, 5_000L)
        assertTrue(done!!.done)
        assertEquals("새로움이 필요해".length, done.fullChars)

        // With no lead, a word is at its own start the moment its stamp arrives.
        val start = DrawerSweep.place(line, 1_000L, leadMs = 0L)
        assertEquals(0f, start!!.fraction, 0.001f)
        // With the 120ms lead it is already 120ms into a 600ms word.
        val first = DrawerSweep.place(line, 1_000L)
        assertFalse(first!!.done)
        assertEquals(0, first.wordStart)
        assertEquals(0.2f, first.fraction, 0.02f)
    }

    @Test
    fun theSweepEdgeIsTheSungWordsPlusTheWordInProgress() {
        // A fake layout: every character 10px wide, text centred from x=50.
        val left = { i: Int -> 50f + i * 10f }
        val right = { i: Int -> 50f + (i + 1) * 10f }
        val width = 400f
        val line = LyricLine(
            0, 2_000, "Who's your bias?",
            listOf(
                LyricWord("Who's", 0, 400),
                LyricWord("your", 400, 800),
                LyricWord("bias?", 800, 1_400)
            )
        )
        val ranges = DrawerSweep.ranges(line)
        assertNotNull(ranges)
        assertEquals(listOf(0..4, 6..9, 11..15), ranges)

        // Before the first word: the edge rests at the text's left edge (nothing lit).
        val before = DrawerSweep.place(line, -1_000L)
        assertEquals(50f, DrawerSweep.edgePx(before!!, left, right, width), 0.01f)
        // Halfway through "your" (chars 6..9): the whole of "Who's " plus half of the word.
        val mid = DrawerSweep.place(line, 600L, leadMs = 0L)
        assertEquals(6, mid!!.wordStart)
        assertEquals(10, mid.wordEnd)
        assertEquals(0.5f, mid.fraction, 0.01f)
        // left(6) = 110, right(9) = 150 -> 110 + 20 = 130.
        assertEquals(130f, DrawerSweep.edgePx(mid, left, right, width), 0.01f)
        // Done: the full width.
        val done = DrawerSweep.place(line, 3_000L)
        assertTrue(done!!.done)
        assertEquals(width, DrawerSweep.edgePx(done, left, right, width), 0.01f)
        // Every edge stays inside the line.
        val edge = DrawerSweep.edgePx(mid, left, right, width)
        assertTrue(edge in 0f..width)
    }

    @Test
    fun aLineWithoutUsableWordTimingFallsBackToTheLinePreview() {
        // Plain line-timed lyric: no words at all.
        val plain = LyricLine(0, 1_000, "한 줄 가사")
        assertNull(DrawerSweep.ranges(plain))
        assertNull(DrawerSweep.place(plain, 100L))
        // Tokens that are not part of the line's own text (a localised / merged answer): the
        // mapping refuses rather than guessing, and the caller keeps the line preview.
        val odd = LyricLine(
            0, 1_000, "번역된 줄",
            listOf(LyricWord("translated", 0, 400), LyricWord("line", 400, 800))
        )
        assertNull(DrawerSweep.ranges(odd))
        assertNull(DrawerSweep.place(odd, 200L))
        // A single token is not word-by-word either.
        val single = LyricLine(0, 1_000, "Word", listOf(LyricWord("Word", 0, 800)))
        assertNull(DrawerSweep.ranges(single))
    }

    // ---- 2. the field is a clear cover colour, not nearly white / black ------------------

    @Test
    fun theFieldIsStrongerAndStillReadableAtTheLimits() {
        // The brief's ranges: light L 0.85..0.89 & sat cap 0.55..0.68, dark L 0.15..0.20 &
        // sat cap 0.55..0.65; both keep WCAG contrast >= 7 against their ink.
        assertTrue(PlayerField.LIGHT_L in 0.85f..0.89f)
        assertTrue(PlayerField.LIGHT_MAX_SAT in 0.55f..0.68f)
        assertTrue(PlayerField.DARK_L in 0.15f..0.20f)
        assertTrue(PlayerField.DARK_MAX_SAT in 0.55f..0.65f)
        // Clearly stronger than the v2.15.20 pastel (L 0.945 / cap 0.50).
        assertTrue(PlayerField.LIGHT_L < 0.90f)
        assertTrue(PlayerField.LIGHT_MAX_SAT > 0.50f)
        assertTrue(PlayerField.DARK_L > 0.115f)
        assertTrue(PlayerField.DARK_MAX_SAT > 0.42f)
        // The song's own saturation share is used more fully too.
        assertTrue(PlayerField.LIGHT_SAT >= 0.80f)
        assertTrue(PlayerField.DARK_SAT >= 0.80f)

        val darkInk = Color(0xFF0D0D12)
        val samples = listOf(
            "파랑" to Color(0xFF2F6BD8),
            "분홍" to Color(0xFFE75B9A),
            "초록" to Color(0xFF2FA35C),
            "노랑" to Color(0xFFF2C230),
            "회색" to Color(0xFF808080)
        )
        val report = StringBuilder("\n[PlayerField v2.15.22] 커버 샘플별 필드 (light / dark) — hex · WCAG 대비\n")
        for ((name, seed) in samples) {
            val light = PlayerField.field(seed, dark = false)
            val dark = PlayerField.field(seed, dark = true)
            val lightSheet = PlayerField.sheet(seed, dark = false)
            val darkSheet = PlayerField.sheet(seed, dark = true)
            val cl = contrast(light, darkInk)
            val cd = contrast(dark, Color.White)
            report.append(
                "  %s %s → light %s (대비 %.1f:1) · sheet %s (%.1f:1) / dark %s (대비 %.1f:1) · sheet %s (%.1f:1)\n".format(
                    name, hex(seed), hex(light), cl, hex(lightSheet), contrast(lightSheet, darkInk),
                    hex(dark), cd, hex(darkSheet), contrast(darkSheet, Color.White)
                )
            )
            // Hue kept in both modes.
            if (name != "회색") {
                assertEquals(PlayerField.hueOf(seed), PlayerField.hueOf(light), 3f)
                assertEquals(PlayerField.hueOf(seed), PlayerField.hueOf(dark), 3f)
                // A colour cover gives a clearly tinted field in both modes now.
                assertTrue("$name light tint", PlayerField.hsl(light)[1] >= 0.30f)
                assertTrue("$name dark tint", PlayerField.hsl(dark)[1] >= 0.30f)
            }
            assertTrue("$name light contrast $cl", cl >= 7f)
            assertTrue("$name light sheet contrast", contrast(lightSheet, darkInk) >= 7f)
            assertTrue("$name dark contrast $cd", cd >= 7f)
            assertTrue("$name dark sheet contrast", contrast(darkSheet, Color.White) >= 7f)
            // Lightness stays fixed whatever the cover's own lightness is.
            assertEquals(PlayerField.LIGHT_L, PlayerField.hsl(light)[2], 0.002f)
            assertEquals(PlayerField.DARK_L, PlayerField.hsl(dark)[2], 0.002f)
        }
        // The worst case for contrast: fully saturated yellow at the caps.
        val yellowLight = PlayerField.field(Color(0xFFFFFF00), dark = false)
        val yellowDark = PlayerField.field(Color(0xFFFFFF00), dark = true)
        assertTrue(contrast(yellowLight, darkInk) >= 7f)
        assertTrue(contrast(yellowDark, Color.White) >= 7f)
        report.append("  최악 노랑(#FFFF00) → light %s (%.1f:1) / dark %s (%.1f:1)\n".format(
            hex(yellowLight), contrast(yellowLight, darkInk), hex(yellowDark), contrast(yellowDark, Color.White)
        ))
        println(report)
        // A grey cover stays neutral; no cover keeps the v2.15.20 warm fallback.
        assertTrue(PlayerField.hsl(PlayerField.field(Color(0xFF808080), false))[1] <= 0.02f)
        assertEquals(Color(0xFFF5F3EF), PlayerField.fallbackField(false))
        assertEquals(Color(0xFF0E0F13), PlayerField.fallbackField(true))
    }

    // ---- 3. the seed comes from the cover's own pixels, colour first, bottom weighted ----

    private fun cover(w: Int, h: Int, top: Int, bottom: Int = top, bottomFrom: Float = 0.6f): IntArray {
        val out = IntArray(w * h)
        val from = (h * bottomFrom).toInt()
        for (y in 0 until h) for (x in 0 until w) out[y * w + x] = if (y >= from) bottom else top
        return out
    }

    @Test
    fun theCoverSeedPicksTheFullestColourNotTheWhiteOrBlackPaper() {
        val white = CoverSeed.rgb(248, 248, 246)
        val blue = CoverSeed.rgb(40, 90, 210)
        // A mostly white sleeve (like a K-pop poster) with a blue bottom band.
        val picked = CoverSeed.pick(cover(20, 20, white, blue), 20, 20)
        assertNotNull(picked)
        val hue = PlayerField.hueOf(Color(picked!!))
        assertTrue("blue hue, was $hue", hue in 200f..240f)
        // White paper and a grey text block never become the seed on their own.
        val papers = CoverSeed.rgb(245, 245, 245)
        val ink = CoverSeed.rgb(30, 30, 34)
        assertNull(CoverSeed.pick(cover(20, 20, papers, ink), 20, 20))
        // A true black-and-white sleeve is achromatic: null (the field falls back).
        assertNull(CoverSeed.pick(cover(12, 12, CoverSeed.rgb(20, 20, 20), CoverSeed.rgb(240, 240, 240)), 12, 12))
        // Too little chroma (a tiny speck) does not colour the field either.
        val speck = cover(20, 20, papers)
        speck[0] = CoverSeed.rgb(255, 0, 0)
        speck[1] = CoverSeed.rgb(255, 0, 0)
        assertNull(CoverSeed.pick(speck, 20, 20))
    }

    @Test
    fun theCoverSeedPrefersTheBottomWhereTheArtworkMeltsIntoTheField() {
        val green = CoverSeed.rgb(40, 170, 80)
        val pink = CoverSeed.rgb(230, 70, 150)
        // The top 60% is green, the bottom 40% pink. Counting rows alone the green is the
        // larger area; weighted towards the band the fade enters, the pink wins.
        val picked = CoverSeed.pick(cover(20, 20, green, pink, bottomFrom = 0.6f), 20, 20)
        assertNotNull(picked)
        val hue = PlayerField.hueOf(Color(picked!!))
        assertTrue("bottom pink wins, was $hue", hue in 300f..350f)
        // A cover of one colour gives that colour in both bands.
        val single = CoverSeed.pick(cover(10, 10, green), 10, 10)
        val greenHue = PlayerField.hueOf(Color(single!!))
        assertTrue(greenHue in 100f..150f)
    }

    @Test
    fun thePlayerPaletteTakesItsSeedFromThePickedCoverColour() {
        val palette = source("ui/Palette.kt")
        assertTrue(palette.contains("val picked = if (w > 0 && h > 0) CoverSeed.pick(pixels, w, h) else null"))
        assertTrue(palette.contains("bitmap.getPixels(pixels, 0, w, 0, 0, w, h)"))
        assertTrue(palette.contains("if (picked == null && swatch == null) return null"))
        assertTrue(palette.contains("fromColor(picked ?: swatch!!.rgb, seed = picked?.let { Color(it) })"))
        assertTrue(palette.contains("fun fromColor(argb: Int, seed: Color? = Color(argb)): ArtworkPalette"))
        // The field still follows the seed through the same animation as before.
        val ui = source("ui/PlayerScreen.kt")
        assertTrue(ui.contains("val fieldPair = rememberPlayerField(palette.seed, basePalette.isDark)"))
        assertTrue(ui.contains("basePalette.copy(Field = fieldPair.first, FieldSheet = fieldPair.second)"))
    }

    // ---- 4. the like that turned itself off (hiddenLikes tombstone vs fresh like) --------

    private fun remoteDoc(share: JSONObject, savedAt: Long): JSONObject =
        JSONObject().put("savedAt", savedAt).put("profileData", JSONObject().put("default", share))

    private fun share(
        favorites: List<Track> = emptyList(),
        hiddenLikes: List<String> = emptyList(),
        likedTimes: Map<String, Long> = emptyMap(),
        hiddenLikeTimes: Map<String, Long> = emptyMap(),
        savedAt: Long = 0L
    ): JSONObject = JSONObject().apply {
        put("favorites", JSONArray().apply { favorites.forEach { put(it.toJson()) } })
        put("hiddenLikes", JSONArray().apply { hiddenLikes.forEach { put(it) } })
        put("likedTimes", JSONObject().apply { likedTimes.forEach { (id, at) -> put(id, at) } })
        if (hiddenLikeTimes.isNotEmpty()) {
            put("hiddenLikeTimes", JSONObject().apply { hiddenLikeTimes.forEach { (id, at) -> put(id, at) } })
        }
        put("savedAt", savedAt)
    }

    @Test
    fun aFreshLikeIsNotTurnedOffByAnOlderTombstoneInTheAccountsCopy() {
        // The listener unliked song X earlier (the account's copy still lists it in
        // hiddenLikes), then turned the heart on again in the player just now.
        val x = track("X", "다시 좋아요")
        val local = LibraryState(
            favorites = listOf(x),
            hiddenLikes = emptySet(),
            hiddenLikeTimes = emptyMap(),
            likedTimes = mapOf("X" to 10_000L)
        )
        // The account's document was last written at 9_000, before this like (no stamp: an
        // older build wrote it). It still has X in hiddenLikes and not in favorites.
        val remoteShare = share(
            favorites = listOf(track("Y", "다른 곡")),
            hiddenLikes = listOf("X"),
            savedAt = 9_000L
        )
        val merged = SyncMerge.merge(local, remoteShare)
        assertEquals(listOf("X", "Y"), merged.favorites.map { it.id })
        assertFalse("the stale tombstone is lifted", "X" in merged.hiddenLikes)
        assertFalse("X" in merged.hiddenLikeTimes)
        assertTrue("Y" in merged.favorites.map { it.id })
        // The like is still there.
        assertTrue(merged.isFavorite("X"))

        // What the next sync writes to the account: the like is in, the tombstone is gone,
        // so the pull after that keeps it on (the same merge twice is stable).
        val roster = listOf(Profile("default", "나", Profiles.PALETTE.first()))
        val doc = remoteDoc(remoteShare, 9_000L)
        val payload = SyncProfiles.toPayload(roster, "default", merged, null, "phone", previous = doc, now = 11_000L)
        val written = SyncProfiles.dataFor(payload, "default")!!
        assertTrue(written.optJSONArray("favorites").let { arr ->
            (0 until arr.length()).any { arr.optJSONObject(it)?.optString("id") == "X" }
        })
        assertFalse(written.optJSONArray("hiddenLikes").let { arr ->
            (0 until arr.length()).any { arr.optString(it) == "X" }
        })
        val again = SyncMerge.merge(local, written)
        assertTrue(again.isFavorite("X"))
        assertFalse("X" in again.hiddenLikes)
    }

    @Test
    fun anUnlikeOnAnotherDeviceAfterTheLikeStillWins() {
        // The listener liked X at 10_000 here; another device unliked it at 12_000.
        val local = LibraryState(
            favorites = listOf(track("X", "곡")),
            likedTimes = mapOf("X" to 10_000L)
        )
        val remote = share(
            favorites = emptyList(),
            hiddenLikes = listOf("X"),
            hiddenLikeTimes = mapOf("X" to 12_000L),
            savedAt = 12_000L
        )
        val merged = SyncMerge.merge(local, remote)
        assertFalse(merged.isFavorite("X"))
        assertTrue("X" in merged.hiddenLikes)
        assertEquals(12_000L, merged.hiddenLikeTimes["X"])
        // A tombstone without a stamp whose document was written after the like does the same.
        val olderLike = local.copy(likedTimes = mapOf("X" to 8_000L))
        val untimed = share(favorites = emptyList(), hiddenLikes = listOf("X"), savedAt = 9_000L)
        val hidden = SyncMerge.merge(olderLike, untimed)
        assertFalse(hidden.isFavorite("X"))
        assertTrue("X" in hidden.hiddenLikes)
        // …and a tombstone the account held without a stamp, written BEFORE the like, does not
        // turn the fresh like off.
        val fresh = SyncMerge.merge(local, share(favorites = emptyList(), hiddenLikes = listOf("X"), savedAt = 9_000L))
        assertTrue(fresh.isFavorite("X"))
    }

    @Test
    fun aLikeNewerThanTheAccountsTombstoneLiftsItAndOlderOnesDoNot() {
        val local = LibraryState(favorites = listOf(track("X", "곡")), likedTimes = mapOf("X" to 20_000L))
        val remote = share(
            favorites = emptyList(),
            hiddenLikes = listOf("X"),
            hiddenLikeTimes = mapOf("X" to 15_000L),
            savedAt = 15_000L
        )
        val merged = SyncMerge.merge(local, remote)
        assertTrue(merged.isFavorite("X"))
        assertFalse("X" in merged.hiddenLikes)
        assertFalse("X" in merged.hiddenLikeTimes)

        // A like OLDER than the stamped tombstone stays off.
        val old = SyncMerge.merge(local.copy(likedTimes = mapOf("X" to 14_000L)), remote)
        assertFalse(old.isFavorite("X"))
    }

    @Test
    fun aRemovalMadeHereIsNeverUndoneByTheAccount() {
        // A removal from an older build carries no stamp: it stays absolute here.
        val local = LibraryState(hiddenLikes = setOf("X"))
        val remote = share(favorites = listOf(track("X", "곡")), likedTimes = mapOf("X" to 5_000L), savedAt = 5_000L)
        val merged = SyncMerge.merge(local, remote)
        assertFalse(merged.isFavorite("X"))
        assertTrue("X" in merged.hiddenLikes)
        // Remote favorites are still added (a union except the tombstones).
        val other = share(favorites = listOf(track("Z", "곡")), savedAt = 5_000L)
        assertEquals(listOf("Z"), SyncMerge.merge(local, other).favorites.map { it.id })
    }

    @Test
    fun theToggleAndTheDocumentRecordWhenTheHeartWasTurnedOff() {
        val store = source("data/LibraryStore.kt")
        // The unlike stamps its tombstone; the like lifts it and its stamp; the like time is
        // written, not putIfAbsent from an old episode.
        val toggle = store.substringAfter("fun toggleFavorite(track: Track) {").substringBefore("fun mergeFavorites(")
        assertTrue(toggle.contains("hiddenLikeTimes = st.hiddenLikeTimes + (track.id to now)"))
        assertTrue(toggle.contains("hiddenLikeTimes = st.hiddenLikeTimes - track.id"))
        assertTrue(toggle.contains("times[track.id] = now"))
        assertTrue(toggle.contains("hiddenLikes = st.hiddenLikes + track.id"))
        assertTrue(toggle.contains("hiddenLikes = st.hiddenLikes - track.id"))
        // Persisted at once (mutate writes every change through the one write lane).
        assertTrue(toggle.contains("mutate { st ->"))
        // The local file carries the stamps back and forth.
        assertTrue(store.contains("hiddenLikeTimes = offsets(root.optJSONObject(\"hiddenLikeTimes\")),"))
        assertTrue(store.contains("put(\"hiddenLikeTimes\", JSONObject().apply {"))
        assertTrue(store.contains("val hiddenLikeTimes: Map<String, Long> = emptyMap()"))
        // …and so does the account's share.
        val profiles = source("data/SyncProfiles.kt")
        assertTrue(profiles.contains("put(\"hiddenLikeTimes\", JSONObject().apply { state.hiddenLikeTimes.forEach"))
        assertTrue(profiles.contains("\"hiddenLikeTimes\""))

        // The merge is last-writer-wins, not an unconditional union of tombstones.
        val sync = source("data/VeloSync.kt")
        val merge = sync.substringAfter("fun merge(local: LibraryState, remote: JSONObject?): LibraryState {")
            .substringBefore("private fun ids(arr: JSONArray?)")
        assertTrue(merge.contains("val remoteHiddenTimes = stamps(remote.optJSONObject(\"hiddenLikeTimes\"))"))
        assertTrue(merge.contains("fun removedAt(id: String): Long?"))
        assertTrue(merge.contains("fun likedAt(id: String): Long"))
        assertTrue(merge.contains("if (removed == null || likedAt(id) > removed)"))
        assertTrue(merge.contains("local.hiddenLikeTimes[id]?.takeIf { it > 0L } ?: Long.MAX_VALUE"))
        assertTrue(merge.contains("remoteHiddenTimes[id]?.takeIf { it > 0L } ?: remoteSavedAt"))
        assertFalse("no bare union of tombstones over local likes", merge.contains("favorites.filterNot { it.id in hidden }"))
        // The sync still only merges over the loaded library and stops on lost rows.
        val syncOnce = sync.substringAfter("private suspend fun syncOnce(lib: LibraryStore, rescue: Boolean = false): SyncReport")
            .substringBefore("private fun schedule()")
        assertTrue(syncOnce.contains("val merged = SyncMerge.merge(before, mine)"))
        assertTrue(syncOnce.contains("val lost = SyncMerge.lostRows(before, merged)"))
        assertTrue(syncOnce.contains("if (lost.isNotEmpty())"))
        assertTrue(syncOnce.contains("val shrink = SyncProfiles.remoteShrinkLoss(remote, payload, profileId)"))
    }

    @Test
    fun theLostRowsGuardStillTreatsATombstoneRemovalAsAllowed() {
        val before = LibraryState(favorites = listOf(track("f1", "좋아요 1"), track("f2", "좋아요 2")))
        // A like removed on another device (a hidden tombstone) may go.
        val gone = before.copy(favorites = listOf(before.favorites[1]), hiddenLikes = setOf("f1"))
        assertTrue(SyncMerge.keepsLocalRows(before, gone))
        // Without a tombstone the same loss is caught.
        assertFalse(SyncMerge.keepsLocalRows(before, before.copy(favorites = listOf(before.favorites[1]))))
    }

    // ---- 5. the floating capsule bar's active indicator is never cut by the round end ----

    @Test
    fun theNavIndicatorStaysInsideTheCapsulesRoundEndsOnEveryTab() {
        // A short rounded capsule in the brief's range (20..24dp), a thin 3dp bar set a
        // little below the capsule's top edge.
        assertTrue(NavSpec.INDICATOR_W_DP in 20f..24f)
        assertEquals(3f, NavSpec.INDICATOR_H_DP, 0.01f)
        assertTrue(NavSpec.INDICATOR_TOP_DP > 0f)
        assertEquals(4, NavSpec.TAB_COUNT)
        assertEquals(64f, NavSpec.BAR_HEIGHT_DP, 0.01f)

        // The capsule is a stadium of width W and height H=64 (round ends r=32). A point is
        // inside it when it is within r of the spine from (r, r) to (W-r, r).
        fun inside(x: Float, y: Float, w: Float): Boolean {
            val r = NavSpec.BAR_HEIGHT_DP / 2f
            val cx = x.coerceIn(r, w - r)
            val dx = x - cx
            val dy = y - r
            return dx * dx + dy * dy <= r * r + 0.01f
        }

        // Phone and tablet capsule widths (screen 320..500dp minus 28dp side padding, 66dp key).
        val widths = listOf(180f, 226f, 266f, 300f, 340f, 406f)
        for (w in widths) {
            val tab = w / NavSpec.TAB_COUNT
            for (i in 0 until NavSpec.TAB_COUNT) {
                val left = NavSpec.indicatorLeftDp(w, tab, i.toFloat())
                val top = NavSpec.INDICATOR_TOP_DP
                val right = left + NavSpec.INDICATOR_W_DP
                val bottom = top + NavSpec.INDICATOR_H_DP
                // All four corners of the indicator's box lie inside the capsule: not one
                // pixel of the 홈 (i=0) or 나 (i=3) indicator can be cut by the round end.
                assertTrue("W=$w tab=$i left=($left,$top)", inside(left, top, w))
                assertTrue("W=$w tab=$i right=($right,$top)", inside(right, top, w))
                assertTrue("W=$w tab=$i left=($left,$bottom)", inside(left, bottom, w))
                assertTrue("W=$w tab=$i right=($right,$bottom)", inside(right, bottom, w))
                // …and it stays in the capsule horizontally.
                assertTrue(left >= 0f && right <= w)
                // It is centred over its own tab (on every realistic phone width - 320dp
                // screen → 226dp capsule - the safe span never has to pull it off centre).
                if (w >= 226f) {
                    val centre = left + NavSpec.INDICATOR_W_DP / 2f
                    val tabCentre = tab * (i + 0.5f)
                    assertTrue("W=$w tab=$i centred", kotlin.math.abs(centre - tabCentre) < 0.01f)
                }
            }
            // Mid-slide positions stay inside too.
            for (p in listOf(0.25f, 0.5f, 1.5f, 2.75f)) {
                val left = NavSpec.indicatorLeftDp(w, tab, p)
                assertTrue(left >= NavSpec.indicatorSafeEndDp() - 0.001f)
                assertTrue(left + NavSpec.INDICATOR_W_DP <= w - NavSpec.indicatorSafeEndDp() + 0.001f)
            }
        }

        // Source: the old 32dp top-edge bar is gone; the new indicator is centred and pushed
        // into the capsule's safe span, set below the top edge.
        val ui = source("ui/App.kt")
        val bar = ui.substringAfter("private fun FloatingNavBar(").substringBefore("@OptIn(ExperimentalMaterial3Api::class)\n@Composable\nprivate fun TrackActionsSheet(")
        assertFalse(bar.contains("itemWidth * position + itemWidth / 2 - 16.dp"))
        assertFalse(bar.contains(".width(32.dp)"))
        assertTrue(bar.contains("NavSpec.indicatorLeftDp(maxWidth.value, itemWidth.value, position).dp"))
        assertTrue(bar.contains("y = NavSpec.INDICATOR_TOP_DP.dp"))
        assertTrue(bar.contains(".width(NavSpec.INDICATOR_W_DP.dp)"))
        assertTrue(bar.contains(".height(NavSpec.INDICATOR_H_DP.dp)"))
        assertTrue(bar.contains(".clip(CircleShape)"))
        assertTrue(bar.contains(".background(NavViolet)"))
        // The capsule itself still clips to its pill shape and the tabs still fill it.
        assertTrue(bar.contains(".navGlass(CircleShape)"))
        assertTrue(bar.contains("tabs.forEach { t ->"))
    }

    // ---- helpers -------------------------------------------------------------------------

    private fun hex(c: Color): String {
        val r = (c.red * 255f + 0.5f).toInt().coerceIn(0, 255)
        val g = (c.green * 255f + 0.5f).toInt().coerceIn(0, 255)
        val b = (c.blue * 255f + 0.5f).toInt().coerceIn(0, 255)
        return "#%02X%02X%02X".format(r, g, b)
    }

    private fun channel(c: Float): Double {
        val v = c.toDouble()
        return if (v <= 0.03928) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }

    private fun luminance(color: Color): Float {
        val r = channel(color.red)
        val g = channel(color.green)
        val b = channel(color.blue)
        return (0.2126 * r + 0.7152 * g + 0.0722 * b).toFloat()
    }

    private fun contrast(a: Color, b: Color): Float {
        val la = luminance(a).toDouble()
        val lb = luminance(b).toDouble()
        val hi = max(la, lb)
        val lo = min(la, lb)
        return ((hi + 0.05) / (lo + 0.05)).toFloat()
    }
}
