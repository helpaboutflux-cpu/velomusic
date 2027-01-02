package com.velomusic.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * The app's one icon set: round-cornered vector glyphs, drawn the way Lucide draws them -
 * a 24dp box, a 1.8dp stroke, round caps and round joins - instead of the mixed Material
 * filled shapes the screens had collected. A filled glyph (play, pause, heart) keeps its
 * fill but its outline is rounded too, so nothing on a page has a sharp corner that the
 * rest of the design does not (v2.0.1).
 */
object VeloIcons {

    /** A filled glyph whose own path already carries rounded corners. */
    private fun icon(name: String, path: String): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).addPath(
            pathData = addPathNodes(path),
            fill = SolidColor(Color.Black)
        ).build()

    /** The set's normal glyph: stroke only, round at both ends and at every join. */
    private fun strokeIcon(name: String, vararg paths: String, width: Float = 1.8f): ImageVector {
        val builder = ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        )
        paths.forEach { path ->
            builder.addPath(
                pathData = addPathNodes(path),
                fill = null,
                stroke = SolidColor(Color.Black),
                strokeLineWidth = width,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            )
        }
        return builder.build()
    }

    private const val CIRCLE = "M12 12m-9 0a9 9 0 1 0 18 0a9 9 0 1 0 -18 0"
    private const val CLOUD =
        "M17.5 19a4.5 4.5 0 1 0 -1.4 -8.8A6 6 0 1 0 6 18.3"

    // ---- transport -------------------------------------------------------

    /** A play triangle with rounded corners, filled. */
    val Play by lazy {
        icon(
            "play",
            "M8 5.2c0-1.1 1.2-1.8 2.2-1.2l9.3 6.1c0.9 0.6 0.9 1.9 0 2.5l-9.3 6.1c-1 0.6-2.2-0.1-2.2-1.2z"
        )
    }

    /** Two rounded bars, as a modern pause key draws them. */
    val Pause by lazy {
        strokeIcon("pause", "M9 5.5v13", "M15 5.5v13", width = 3.2f)
    }

    val Next by lazy {
        strokeIcon("next", "M6 5.5l9 6.5 -9 6.5z", "M18 5v14")
    }

    val Previous by lazy {
        strokeIcon("previous", "M18 5.5l-9 6.5 9 6.5z", "M6 5v14")
    }

    /**
     * The solid next / previous keys of the 4B transport (v2.15.18): the filled triangle
     * and bar the chosen design draws, the mirror pair of each other.
     */
    val NextFill by lazy {
        icon(
            "next_fill",
            "M5 5.3c0-1.1 1.2-1.8 2.2-1.2l9.1 6c0.9 0.6 0.9 1.9 0 2.5l-9.1 6.1c-1 0.6-2.2-0.1-2.2-1.2z " +
                "M18.4 5.5a0.9 0.9 0 0 1 0.9-0.9h0.2a0.9 0.9 0 0 1 0.9 0.9v13a0.9 0.9 0 0 1-0.9 0.9h-0.2a0.9 0.9 0 0 1-0.9-0.9z"
        )
    }

    val PreviousFill by lazy {
        icon(
            "previous_fill",
            "M19 5.3c0-1.1-1.2-1.8-2.2-1.2l-9.1 6c-0.9 0.6-0.9 1.9 0 2.5l9.1 6.1c1 0.6 2.2-0.1 2.2-1.2z " +
                "M3.7 5.5a0.9 0.9 0 0 1 0.9-0.9h0.2a0.9 0.9 0 0 1 0.9 0.9v13a0.9 0.9 0 0 1-0.9 0.9h-0.2a0.9 0.9 0 0 1-0.9-0.9z"
        )
    }

    /**
     * The shuffle of Lucide: two S-curved arrows that leave and arrive horizontally and
     * cross in the middle with round ends, instead of the flat material X.
     */
    val Shuffle by lazy {
        strokeIcon(
            "shuffle",
            "M18 14l4 4 -4 4",
            "M18 2l4 4 -4 4",
            "M2 18h1.4c1.3 0 2.5 -0.6 3.3 -1.7l6.1 -8.6c0.8 -1.1 2 -1.7 3.3 -1.7H22",
            "M2 6h1.9c1.5 0 2.9 0.9 3.6 2.2",
            "M22 18h-5.9c-1.3 0 -2.6 -0.7 -3.3 -1.8l-0.5 -0.8"
        )
    }

    val Repeat by lazy {
        strokeIcon(
            "repeat",
            "M17 2l4 4 -4 4",
            "M3 11v-1a4 4 0 0 1 4 -4h14",
            "M7 22l-4 -4 4 -4",
            "M21 13v1a4 4 0 0 1 -4 4H3"
        )
    }

    val RepeatOne by lazy {
        strokeIcon(
            "repeat_one",
            "M17 2l4 4 -4 4",
            "M3 11v-1a4 4 0 0 1 4 -4h14",
            "M7 22l-4 -4 4 -4",
            "M21 13v1a4 4 0 0 1 -4 4H3",
            "M11 10.5l1.5 -1v5"
        )
    }

    // ---- the page --------------------------------------------------------

    val Back by lazy {
        strokeIcon("back", "M19 12H5", "M12 19l-7 -7 7 -7")
    }

    val ChevronDown by lazy { strokeIcon("chevron_down", "M6 9l6 6 6 -6") }
    val ChevronUp by lazy { strokeIcon("chevron_up", "M6 15l6 -6 6 6") }
    val ChevronRight by lazy { strokeIcon("chevron_right", "M9 6l6 6 -6 6") }

    val Close by lazy { strokeIcon("close", "M18 6L6 18", "M6 6l12 12") }

    /** Three round dots: a vertical more key. */
    val More by lazy {
        strokeIcon(
            "more",
            "M12 6.5h.01",
            "M12 12h.01",
            "M12 17.5h.01",
            width = 2.6f
        )
    }

    val Plus by lazy { strokeIcon("plus", "M12 5v14", "M5 12h14") }
    val Check by lazy { strokeIcon("check", "M4.5 12.5l5 5 10 -11") }

    /** A battery cell, for the background-playback page of the tour (v2.11.0). */
    val Battery by lazy {
        strokeIcon(
            "battery",
            "M4 8h11a2 2 0 0 1 2 2v4a2 2 0 0 1 -2 2H4a2 2 0 0 1 -2 -2v-4a2 2 0 0 1 2 -2z",
            "M20 10v4",
            "M5 11v2"
        )
    }

    /** A pencil for renaming, drawn as a rounded stroke. */
    val Edit by lazy {
        strokeIcon(
            "edit",
            "M12 20h9",
            "M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1 -4z"
        )
    }

    /** A month key for the statistics: a rounded calendar page. */
    val Calendar by lazy {
        strokeIcon(
            "calendar",
            "M8 2v4", "M16 2v4",
            "M3 10h18",
            "M5 4h14a2 2 0 0 1 2 2v13a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2V6a2 2 0 0 1 2 -2z"
        )
    }

    val Heart by lazy {
        icon(
            "heart",
            "M12 20.4l-1.3-1.2C6 15 3.2 12.4 3.2 9.4 3.2 6.9 5.1 5 7.6 5c1.6 0 3.1 0.7 4.4 2.1C13.3 5.7 14.8 5 16.4 5c2.5 0 4.4 1.9 4.4 4.4 0 3 -2.8 5.6 -7.5 9.8z"
        )
    }

    val HeartOutline by lazy {
        strokeIcon(
            "heart_outline",
            "M12 20.4l-1.3-1.2C6 15 3.2 12.4 3.2 9.4 3.2 6.9 5.1 5 7.6 5c1.6 0 3.1 0.7 4.4 2.1C13.3 5.7 14.8 5 16.4 5c2.5 0 4.4 1.9 4.4 4.4 0 3 -2.8 5.6 -7.5 9.8z"
        )
    }

    /** A speech bubble: the comments of the video on screen. */
    val Comment by lazy {
        strokeIcon(
            "comment",
            "M20.8 11.6c0 4.1 -3.9 7.4 -8.8 7.4 -1 0 -2 -0.14 -2.9 -0.4L4.2 20.4l1.3 -3.5C4.3 15.6 3.6 13.7 3.6 11.6 3.6 7.5 7.5 4.2 12.4 4.2s8.4 3.3 8.4 7.4z"
        )
    }

    val Search by lazy {
        strokeIcon(
            "search",
            "M11 3a8 8 0 1 0 0 16 8 8 0 1 0 0 -16",
            "M21 21l-4.8 -4.8"
        )
    }

    val Music by lazy {
        strokeIcon(
            "music",
            "M9 18V5l12 -2v13",
            "M9 18a3 3 0 1 1 -6 0 3 3 0 0 1 6 0z",
            "M21 16a3 3 0 1 1 -6 0 3 3 0 0 1 6 0z"
        )
    }

    val YouTube by lazy {
        strokeIcon(
            "youtube",
            "M21.6 8.3a2.6 2.6 0 0 0 -1.8 -1.8C18.2 6 12 6 12 6s-6.2 0 -7.8 0.4a2.6 2.6 0 0 0 -1.8 1.8A27 27 0 0 0 2 12a27 27 0 0 0 0.4 3.7 2.6 2.6 0 0 0 1.8 1.8C5.8 18 12 18 12 18s6.2 0 7.8 -0.4a2.6 2.6 0 0 0 1.8 -1.8A27 27 0 0 0 22 12a27 27 0 0 0 -0.4 -3.7z",
            "M10.2 9.2l5 2.8 -5 2.8z"
        )
    }

    /**
     * The library: two rounded album covers, the back one showing behind the front one.
     *
     * 2.0.1 drew two upright bars and a slanted pair that crossed into an X, which read as
     * "||X" in the tab bar rather than as a shelf of music. A stack of albums is the shape
     * every player uses for it, and it is legible at 22dp (v2.0.2).
     */
    val Library by lazy {
        strokeIcon(
            "library",
            "M5.5 7.5h9a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2h-9a2 2 0 0 1 -2 -2v-9a2 2 0 0 1 2 -2z",
            "M9.5 3.5h9a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2"
        )
    }

    val Home by lazy {
        strokeIcon(
            "home",
            "M3 10.5L12 3l9 7.5",
            "M5 9.5V20a1 1 0 0 0 1 1h4v-6h4v6h4a1 1 0 0 0 1 -1V9.5"
        )
    }

    val Download by lazy {
        strokeIcon(
            "download",
            "M12 3v12",
            "M7.5 10.5l4.5 4.5 4.5 -4.5",
            "M5 21h14"
        )
    }

    val Pip by lazy {
        strokeIcon(
            "pip",
            "M3 5h18v14H3z",
            "M12 12h7v5h-7z"
        )
    }

    val Video by lazy {
        strokeIcon(
            "video",
            "M3 7a2 2 0 0 1 2 -2h9a2 2 0 0 1 2 2v10a2 2 0 0 1 -2 2H5a2 2 0 0 1 -2 -2z",
            "M16 10l5 -3v10l-5 -3z"
        )
    }

    val Lyrics by lazy {
        strokeIcon(
            "lyrics",
            "M4 6h16",
            "M4 11h12",
            "M4 16h8",
            "M4 21h5"
        )
    }

    val Queue by lazy {
        strokeIcon(
            "queue",
            "M3 6h12",
            "M3 10h12",
            "M3 14h8",
            "M17 6v9.5",
            "M20 18a3 3 0 1 1 -6 0 3 3 0 0 1 6 0z"
        )
    }

    val Trash by lazy {
        strokeIcon(
            "trash",
            "M4 7h16",
            "M9 7V4h6v3",
            "M6 7l1 13h10l1 -13",
            "M10 11v6",
            "M14 11v6"
        )
    }

    val Clock by lazy {
        strokeIcon("clock", CIRCLE, "M12 7.5V12l3 2")
    }

    /**
     * The settings cog: a ring, a hole and six rounded teeth, the familiar Material shape.
     *
     * 2.0.1's outline was a thin ten-pointed star with a 1.8dp pen, which at 18dp looked
     * like a smudge of lines rather than a gear. Six thick, round-ended teeth read at the
     * size the buttons use (v2.0.2).
     */
    /**
     * The settings gear, back to the one the app opened with (v2.2.0).
     *
     * The six-tooth ring drawn in 2.0.1 read as a different symbol from the gear the
     * listener had used for months, so the first icon is restored exactly: the eight-tooth
     * gear with its centre hole, the Material shape the app shipped from v1.6.1.
     */
    val Settings by lazy {
        icon(
            "settings",
            "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94s-0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.02,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.46,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.46,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61L19.14,12.94zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6S13.98,15.6 12,15.6z"
        )
    }

    val Refresh by lazy {
        strokeIcon(
            "refresh",
            "M21 4v6h-6",
            "M3 20v-6h6",
            "M20.5 10a8.5 8.5 0 0 0 -14.6 -3L3 10",
            "M3.5 14a8.5 8.5 0 0 0 14.6 3L21 14"
        )
    }

    val Mic by lazy {
        strokeIcon(
            "mic",
            "M12 3a3 3 0 0 0 -3 3v6a3 3 0 0 0 6 0V6a3 3 0 0 0 -3 -3z",
            "M5.5 11.5a6.5 6.5 0 0 0 13 0",
            "M12 18v3",
            "M9 21h6"
        )
    }

    /** Equaliser bars, rounded at both ends. */
    val Wave by lazy {
        strokeIcon(
            "wave",
            "M5 10v4",
            "M9 6.5v11",
            "M12.5 9v6",
            "M16 4.5v15",
            "M20 10v4",
            width = 2.2f
        )
    }

    val Info by lazy {
        strokeIcon("info", CIRCLE, "M12 11v5", "M12 8h.01")
    }

    /** The queue's drag handle: three rounded lines. */
    val Menu by lazy {
        strokeIcon("menu", "M4 7h16", "M4 12h16", "M4 17h16")
    }

    val Person by lazy {
        strokeIcon(
            "person",
            "M12 11a4 4 0 1 0 0 -8 4 4 0 0 0 0 8",
            "M4 21a8 8 0 0 1 16 0"
        )
    }

    /** Bar chart, three rounded columns. */
    val Chart by lazy {
        strokeIcon(
            "chart",
            "M5 20V11",
            "M12 20V4",
            "M19 20v-5",
            width = 2.2f
        )
    }

    val Cloud by lazy { strokeIcon("cloud", CLOUD) }

    val CloudDone by lazy {
        strokeIcon("cloud_done", CLOUD, "M9 14l2 2 4 -4")
    }

    /** Share: the three nodes of the modern share glyph, all round. */
    val Share by lazy {
        strokeIcon(
            "share",
            "M18 3a3 3 0 1 0 0 6 3 3 0 1 0 0 -6",
            "M6 9a3 3 0 1 0 0 6 3 3 0 1 0 0 -6",
            "M18 15a3 3 0 1 0 0 6 3 3 0 1 0 0 -6",
            "M8.6 10.6l6.8 -3.2",
            "M8.6 13.4l6.8 3.2"
        )
    }

    /** A small speaker, for the player's audio sheet. */
    val Volume by lazy {
        strokeIcon(
            "volume",
            "M4 9.5h3.2L12 5.8v12.4L7.2 14.5H4z",
            "M15.5 9c1.1 0.8 1.1 5.2 0 6",
            "M18 6.8c2.2 1.6 2.2 8.8 0 10.4"
        )
    }

    /** Three lines and a plus: save the queue into a playlist (v2.15.36). */
    val PlaylistAdd by lazy {
        strokeIcon(
            "playlist_add",
            "M3.5 6.5h11",
            "M3.5 12h8",
            "M3.5 17.5h6",
            "M17.5 11.5v7",
            "M14 15h7"
        )
    }

    /** QR 코드 스캔 (v2.15.37): four corners and a finder square in the middle. */
    val QrScan by lazy {
        strokeIcon(
            "qr_scan",
            "M4 8.5V6a2 2 0 0 1 2 -2h2.5",
            "M15.5 4H18a2 2 0 0 1 2 2v2.5",
            "M20 15.5V18a2 2 0 0 1 -2 2h-2.5",
            "M8.5 20H6a2 2 0 0 1 -2 -2v-2.5",
            "M8.5 8.5h3v3h-3z",
            "M13.5 8.5h2v2h-2z",
            "M8.5 13.5h2v2h-2z",
            "M13.5 13.5h2v2h-2z"
        )
    }

    /** A television on its stand: Velo Connect's TV link (v2.15.36). */
    val Tv by lazy {
        strokeIcon(
            "tv",
            "M4 4.5h16a2 2 0 0 1 2 2v9a2 2 0 0 1 -2 2H4a2 2 0 0 1 -2 -2v-9a2 2 0 0 1 2 -2z",
            "M8 21h8",
            "M12 17.5v3.5"
        )
    }

    /** A framed picture, for Moment's "이미지로 저장". */
    val Image by lazy {
        strokeIcon(
            "image",
            "M4 5.5h16v13H4z",
            "M4 15l4.5 -4.5 5 5",
            "M14 13.5l2.5 -2.5L20 14.5",
            "M15.5 9.2a1.3 1.3 0 1 0 0 -2.6 1.3 1.3 0 1 0 0 2.6"
        )
    }

    /** A chain link, for Moment's "링크 복사". */
    val Link by lazy {
        strokeIcon(
            "link",
            "M10.5 13.5a4 4 0 0 0 5.7 0l2.3 -2.3a4 4 0 1 0 -5.7 -5.7l-1.1 1.1",
            "M13.5 10.5a4 4 0 0 0 -5.7 0l-2.3 2.3a4 4 0 1 0 5.7 5.7l1.1 -1.1"
        )
    }

    /** The four-point sparkle of the Moment pages, rounded. */
    val Sparkle by lazy {
        strokeIcon(
            "sparkle",
            "M12 3.5c0.5 4.2 1.8 5.5 6 6 -4.2 0.5 -5.5 1.8 -6 6 -0.5 -4.2 -1.8 -5.5 -6 -6 4.2 -0.5 5.5 -1.8 6 -6z",
            "M18.5 15.5c0.2 1.6 0.7 2.1 2.3 2.3 -1.6 0.2 -2.1 0.7 -2.3 2.3 -0.2 -1.6 -0.7 -2.1 -2.3 -2.3 1.6 -0.2 2.1 -0.7 2.3 -2.3z"
        )
    }

    /** The search filters' own key: three lines with a knob each (v2.8.0). */
    val Filter by lazy {
        strokeIcon(
            "filter",
            "M4 7h10",
            "M18 7h2",
            "M4 12h4",
            "M12 12h8",
            "M4 17h12",
            "M20 17h0",
            "M14 5v4",
            "M8 10v4",
            "M16 15v4"
        )
    }

    // ---- YouTube watch screen (v2.15.14) ---------------------------------

    /** Four corners outward: enter fullscreen. */
    val Fullscreen by lazy {
        strokeIcon(
            "fullscreen",
            "M4 9V4h5",
            "M20 9V4h-5",
            "M4 15v5h5",
            "M20 15v5h-5"
        )
    }

    /** Four corners inward: leave fullscreen. */
    val FullscreenExit by lazy {
        strokeIcon(
            "fullscreen_exit",
            "M9 4v5H4",
            "M15 4v5h5",
            "M9 20v-5H4",
            "M15 20v-5h5"
        )
    }

    /** A round arrow with the number inside it, as YouTube's 10-second keys. */
    val Replay10 by lazy {
        strokeIcon(
            "replay10",
            "M4.5 12a7.5 7.5 0 1 0 2.4 -5.5",
            "M4 4v4h4",
            "M10 9.5v5",
            "M13.8 10.2c0.5 -0.5 1.1 -0.7 1.7 -0.7 1 0 1.6 0.8 1.6 2.5s-0.6 2.5 -1.6 2.5c-0.6 0 -1.2 -0.2 -1.7 -0.7"
        )
    }

    val Forward10 by lazy {
        strokeIcon(
            "forward10",
            "M19.5 12a7.5 7.5 0 1 1 -2.4 -5.5",
            "M20 4v4h-4",
            "M9 9.5v5",
            "M12.8 10.2c0.5 -0.5 1.1 -0.7 1.7 -0.7 1 0 1.6 0.8 1.6 2.5s-0.6 2.5 -1.6 2.5c-0.6 0 -1.2 -0.2 -1.7 -0.7"
        )
    }

    /** A clean headphones glyph for "오디오로 듣기" (v2.15.35, replaces the lyrics glyph). */
    val Headphones by lazy {
        strokeIcon(
            "headphones",
            "M4 14a8 8 0 0 1 16 0v4",
            "M4 14v3a2 2 0 0 0 2 2h1.5a1 1 0 0 0 1 -1v-4a1 1 0 0 0 -1 -1H4",
            "M20 14v3a2 2 0 0 1 -2 2h-1.5a1 1 0 0 1 -1 -1v-4a1 1 0 0 1 1 -1H20"
        )
    }

    /** A filled thumb-up, for the watch screen's 좋아요 chip. */
    val ThumbUp by lazy {
        strokeIcon(
            "thumb_up",
            "M7 10.5v9H4.5v-9z",
            "M7 10.5l4 -6.5c1.3 0 2.1 0.9 2.1 2.2V9h4.6c1.2 0 2.1 1.1 1.9 2.3l-1.3 6.6c-0.2 0.9 -1 1.6 -1.9 1.6H7"
        )
    }
}
