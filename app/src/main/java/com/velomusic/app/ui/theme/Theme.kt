package com.velomusic.app.ui.theme

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.velomusic.app.R
import com.velomusic.app.ui.MagazineColors
import com.velomusic.app.ui.LocalPlayerPalette
import com.velomusic.app.ui.PlayerPalette

/**
 * The app's palette.
 *
 * The colours are held as observable state instead of constants so the whole app can be
 * switched between the light magazine canvas and its dark counterpart at once: every
 * composable that reads a token is recomposed when [apply] runs, and no screen has to pass
 * a theme around.
 *
 * Light is the design's home: the soft off-white canvas, pure white cards with a hairline
 * border and a quiet shadow, near-black type. Dark keeps exactly the same layout, spacing,
 * card proportions and type hierarchy, with a near-black canvas and dark surface cards.
 */
object Velo {
    var isDark by mutableStateOf(false)
        private set

    var Bg by mutableStateOf(Color(MagazineColors.LIGHT_BG)); private set
    var BgSoft by mutableStateOf(Color(MagazineColors.LIGHT_BG_DEEP)); private set

    /** White card / dark surface card: the base of every grouped block. */
    var Surface by mutableStateOf(Color(MagazineColors.LIGHT_CARD)); private set

    /** Inset fields and quiet chips inside a card. */
    var Surface2 by mutableStateOf(Color(MagazineColors.LIGHT_CARD_INSET)); private set
    var Surface3 by mutableStateOf(Color(MagazineColors.LIGHT_CARD_DEEP)); private set

    /** Floating glass fill, also the tint that sits over the blurred backdrop. */
    var Glass by mutableStateOf(Color(0xE8FFFFFF)); private set
    var GlassSoft by mutableStateOf(Color(0xD9FFFFFF)); private set
    var GlassStrong by mutableStateOf(Color(0xF7FFFFFF)); private set
    var GlassLine by mutableStateOf(Color(0x14000000)); private set

    var Accent by mutableStateOf(Color(MagazineColors.LIGHT_ACCENT)); private set
    var AccentSoft by mutableStateOf(Color(MagazineColors.LIGHT_ACCENT)); private set
    var Teal by mutableStateOf(Color(MagazineColors.TEAL_LIGHT)); private set
    var Text by mutableStateOf(Color(MagazineColors.LIGHT_INK)); private set
    var Muted by mutableStateOf(Color(MagazineColors.LIGHT_MUTED)); private set
    var Muted2 by mutableStateOf(Color(MagazineColors.LIGHT_MUTED_2)); private set
    var Line by mutableStateOf(Color(MagazineColors.LIGHT_LINE)); private set
    var Danger by mutableStateOf(Color(MagazineColors.DANGER_LIGHT)); private set

    /** The colour of a "lifted" surface over the canvas: white wash on black, ink on light. */
    var Wash by mutableStateOf(Color(0xFF000000)); private set

    /** Soft elevation under a card; barely there in dark, a light grey halo in light. */
    var Shadow by mutableStateOf(Color(MagazineColors.LIGHT_SHADOW)); private set

    /** Type and chips drawn over the player's own pastel backdrop. */
    var PlayerInk by mutableStateOf(Color(MagazineColors.LIGHT_INK)); private set
    var PlayerChip by mutableStateOf(Color(0xF2FFFFFF)); private set
    var PlayerChipStrong by mutableStateOf(Color(MagazineColors.LIGHT_CARD_INSET)); private set
    /** The player's translucent round control keys (v2.15.5). */
    var PlayerControl by mutableStateOf(Color(0x1F0D0D12)); private set
    /** The lyrics settings sheet's frosted panel (v2.15.5). */
    var PlayerPanel by mutableStateOf(Color(0x85FFFFFF)); private set
    /** The 4B field, drawer sheet and solid play key (v2.15.18). */
    var PlayerField by mutableStateOf(Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_FIELD)); private set
    var PlayerFieldSheet by mutableStateOf(Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_SHEET)); private set
    var PlayerPlayFill by mutableStateOf(Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_PLAY_FILL)); private set
    var PlayerOnPlay by mutableStateOf(Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_ON_PLAY)); private set

    /** Text and icons that sit on artwork stay white in both themes. */
    val OnArt = Color(0xFFFFFFFF)

    fun wash(alpha: Float): Color = Wash.copy(alpha = alpha)

    /**
     * The active profile's own colour, laid over the theme's accent (v2.15.0).
     *
     * It is kept beside the theme rather than baked into it, so switching a profile - or a
     * theme - never loses the other: [apply] paints the canvas and then lays the profile's
     * colour down on the accent, which is what the chips, the badges and the selected rows
     * read.
     */
    var accentOverride: Color? = null
        private set

    /**
     * Paints the app in a profile's colour. A profile's colour is a soft gradient
     * (`start-end`, v2.15.1) or a single hex; its deeper accent is what the theme's one
     * accent slot reads. A blank or unreadable colour falls back to the theme's own accent.
     */
    fun setAccent(hex: String?) {
        val raw = runCatching { com.velomusic.app.data.Profiles.accentOf(hex) }.getOrNull()
            ?: hex
        val next = raw?.trim()?.takeIf { it.startsWith("#") }?.let { value ->
            runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrNull()
        }
        if (next == accentOverride) return
        accentOverride = next
        apply(isDark)
    }

    fun apply(dark: Boolean) {
        isDark = dark
        if (dark) {
            Bg = Color(MagazineColors.DARK_BG)
            BgSoft = Color(MagazineColors.DARK_BG_DEEP)
            Surface = Color(MagazineColors.DARK_CARD)
            Surface2 = Color(MagazineColors.DARK_CARD_INSET)
            Surface3 = Color(MagazineColors.DARK_CARD_DEEP)
            Glass = Color(0x99141418)
            GlassSoft = Color(0x80141418)
            GlassStrong = Color(0xE6141418)
            GlassLine = Color(0x24FFFFFF)
            Accent = Color(MagazineColors.DARK_ACCENT)
            AccentSoft = Color(0xFFFFFFFF)
            Teal = Color(MagazineColors.TEAL_DARK)
            Text = Color(MagazineColors.DARK_INK)
            Muted = Color(MagazineColors.DARK_MUTED)
            Muted2 = Color(MagazineColors.DARK_MUTED_2)
            Line = Color(0xFF262630)
            Danger = Color(MagazineColors.DANGER_DARK)
            Wash = Color(0xFFFFFFFF)
            Shadow = Color(MagazineColors.DARK_SHADOW)
            PlayerInk = Color(0xFFFFFFFF)
            PlayerChip = Color(0x1FFFFFFF)
            PlayerChipStrong = Color(0x2EFFFFFF)
            PlayerControl = Color(0x1FFFFFFF)
            PlayerPanel = Color(0x26FFFFFF)
            PlayerField = Color(com.velomusic.app.ui.PlayerFullBleed.DARK_FIELD)
            PlayerFieldSheet = Color(com.velomusic.app.ui.PlayerFullBleed.DARK_SHEET)
            PlayerPlayFill = Color(com.velomusic.app.ui.PlayerFullBleed.DARK_PLAY_FILL)
            PlayerOnPlay = Color(com.velomusic.app.ui.PlayerFullBleed.DARK_ON_PLAY)
        } else {
            Bg = Color(MagazineColors.LIGHT_BG)
            BgSoft = Color(MagazineColors.LIGHT_BG_DEEP)
            Surface = Color(MagazineColors.LIGHT_CARD)
            Surface2 = Color(MagazineColors.LIGHT_CARD_INSET)
            Surface3 = Color(MagazineColors.LIGHT_CARD_DEEP)
            Glass = Color(0xE8FFFFFF)
            GlassSoft = Color(0xD9FFFFFF)
            GlassStrong = Color(0xF7FFFFFF)
            GlassLine = Color(0x14000000)
            Accent = Color(MagazineColors.LIGHT_ACCENT)
            AccentSoft = Color(MagazineColors.LIGHT_ACCENT)
            Teal = Color(MagazineColors.TEAL_LIGHT)
            Text = Color(MagazineColors.LIGHT_INK)
            Muted = Color(MagazineColors.LIGHT_MUTED)
            Muted2 = Color(MagazineColors.LIGHT_MUTED_2)
            Line = Color(MagazineColors.LIGHT_LINE)
            Danger = Color(MagazineColors.DANGER_LIGHT)
            Wash = Color(0xFF000000)
            Shadow = Color(MagazineColors.LIGHT_SHADOW)
            PlayerInk = Color(MagazineColors.LIGHT_INK)
            PlayerChip = Color(0xF2FFFFFF)
            PlayerChipStrong = Color(MagazineColors.LIGHT_CARD_INSET)
            PlayerControl = Color(0x1F0D0D12)
            PlayerPanel = Color(0x85FFFFFF)
            PlayerField = Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_FIELD)
            PlayerFieldSheet = Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_SHEET)
            PlayerPlayFill = Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_PLAY_FILL)
            PlayerOnPlay = Color(com.velomusic.app.ui.PlayerFullBleed.LIGHT_ON_PLAY)
        }
        // The profile's colour is laid over the accent last, and only the accent: the rest
        // of the canvas keeps the calm the magazine design is built on (v2.15.0).
        accentOverride?.let { own ->
            Accent = own
            if (!dark) AccentSoft = own
        }
    }
}

private val darkColors = darkColorScheme(
    primary = Color(0xFFF2F2F5),
    onPrimary = Color(0xFF0A0A0E),
    primaryContainer = Color(0xFF24242B),
    onPrimaryContainer = Color(0xFFF5F5F7),
    secondary = Color(0xFF4FD1C5),
    onSecondary = Color(0xFF04201E),
    background = Color(MagazineColors.DARK_BG),
    onBackground = Color(MagazineColors.DARK_INK),
    surface = Color(MagazineColors.DARK_CARD),
    onSurface = Color(MagazineColors.DARK_INK),
    surfaceVariant = Color(MagazineColors.DARK_CARD_INSET),
    onSurfaceVariant = Color(MagazineColors.DARK_MUTED),
    outline = Color(0xFF262630),
    error = Color(MagazineColors.DANGER_DARK),
    onError = Color(0xFF1A0505)
)

private val lightColors = lightColorScheme(
    primary = Color(MagazineColors.LIGHT_ACCENT),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(MagazineColors.LIGHT_CARD_INSET),
    onPrimaryContainer = Color(MagazineColors.LIGHT_INK),
    secondary = Color(MagazineColors.TEAL_LIGHT),
    onSecondary = Color(0xFFFFFFFF),
    background = Color(MagazineColors.LIGHT_BG),
    onBackground = Color(MagazineColors.LIGHT_INK),
    surface = Color(MagazineColors.LIGHT_CARD),
    onSurface = Color(MagazineColors.LIGHT_INK),
    surfaceVariant = Color(MagazineColors.LIGHT_CARD_INSET),
    onSurfaceVariant = Color(MagazineColors.LIGHT_MUTED),
    outline = Color(MagazineColors.LIGHT_LINE),
    error = Color(MagazineColors.DANGER_LIGHT),
    onError = Color(0xFFFFFFFF)
)

/**
 * Velo UI typography (v2.15.4): Pretendard in the four weights the kit names - 400 Regular,
 * 500 Medium, 600 SemiBold, 700 Bold - as the app's one family.
 *
 * The four faces are the Velo UI kit's own Pretendard files, cut down to the Korean syllables
 * of KS X 1001 plus Latin, digits and punctuation (about half a megabyte each) so the whole
 * family costs less than two megabytes in the APK. A syllable outside the cut falls back to
 * the phone's Korean font.
 *
 * Velo Flow hierarchy: body copy sets 500, while cards, tabs and buttons set 600 or 700.
 */
val VeloFont: FontFamily = FontFamily(
    Font(R.font.pretendard_regular, FontWeight.Normal),
    Font(R.font.pretendard_medium, FontWeight.Medium),
    Font(R.font.pretendard_semibold, FontWeight.SemiBold),
    Font(R.font.pretendard_bold, FontWeight.Bold)
)

private val base = Typography()

/** Numbers in the player use tabular figures so the clock never shifts as it counts. */
val VeloNumberStyle = TextStyle(
    fontFamily = VeloFont,
    fontWeight = FontWeight.Medium,
    fontSize = 11.5.sp,
    letterSpacing = 0.4.sp,
    fontFeatureSettings = "tnum"
)

val VeloTypography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = VeloFont, fontWeight = FontWeight.Bold),
    displayMedium = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-1.4).sp
    ),
    displaySmall = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1.1).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Bold,
        fontSize = 34.sp,
        lineHeight = 40.sp,
        letterSpacing = (-1.2).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Bold,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        letterSpacing = (-0.7).sp
    ),
    headlineSmall = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.4).sp
    ),
    titleLarge = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Bold,
        fontSize = 19.sp,
        lineHeight = 25.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Medium,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = base.bodySmall.copy(fontFamily = VeloFont, fontWeight = FontWeight.Medium),
    labelLarge = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        letterSpacing = 0.1.sp
    ),
    labelMedium = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Medium,
        fontSize = 11.5.sp,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontFamily = VeloFont,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        letterSpacing = 0.2.sp
    )
)

@Composable
fun VeloTheme(dark: Boolean, content: @Composable () -> Unit) {
    Velo.apply(dark)
    // The player reads its own copy of these colours, so it can be dark while the app is
    // light (설정 > 개인화 > 플레이어만 다크모드).
    CompositionLocalProvider(
        LocalPlayerPalette provides if (dark) PlayerPalette.dark else PlayerPalette.light,
        // Every Text that names no family of its own - a bare fontSize or a span style - is
        // drawn in Pretendard, because TextStyle.merge keeps what the local style provides.
        LocalTextStyle provides VeloTypography.bodyMedium
    ) {
        MaterialTheme(
            colorScheme = if (dark) darkColors else lightColors,
            typography = VeloTypography,
            content = content
        )
    }
}
