package com.recall.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.text.font.FontWeight
import android.app.Activity
import androidx.compose.foundation.border
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import com.recall.app.R
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

// Pure-black AMOLED tokens, from the ledger mockup. Chromatic colour marks state only.
private val Black = Color(0xFF000000)
private val Elevated = Color(0xFF0A0A0C)
private val Pressed = Color(0xFF121216)
private val Hairline = Color(0xFF1C1C21)
private val Ink = Color(0xFFF5F5F7)
private val InkMuted = Color(0xFF8E8E98)
private val Outline = Color(0xFF52525B)
private val Danger = Color(0xFFFF453A)
private val DangerContainer = Color(0xFF1F0D0C)

/** State colours and the two quieter greys. */
object RecallColors {
    val Overdue = Danger
    val Progress = Color(0xFF38B2AC)
    val Pass = Color(0xFF30D158)
    val Due = Color(0xFFE5E5EA)
    /** Captions and subtitles. */
    val Faint = Outline
}

val Inter = FontFamily(
    Font(R.font.inter_regular, FontWeight.Normal),
    Font(R.font.inter_medium, FontWeight.Medium),
    Font(R.font.inter_semibold, FontWeight.SemiBold)
)

val Mono = FontFamily(
    Font(R.font.jetbrains_mono_regular, FontWeight.Normal),
    Font(R.font.jetbrains_mono_medium, FontWeight.Medium),
    Font(R.font.jetbrains_mono_semibold, FontWeight.SemiBold)
)

/** The mockup's monospace line: subtitles, dates and figures. */
fun monoStyle(size: Float, weight: FontWeight = FontWeight.Normal): TextStyle = TextStyle(
    fontFamily = Mono,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * 1.4f).sp,
    fontFeatureSettings = "tnum"
)

// Every role is set, so no Material default tint can show through.
private val AmoledColors = darkColorScheme(
    primary = Ink,
    onPrimary = Black,
    primaryContainer = Ink,
    onPrimaryContainer = Black,
    inversePrimary = Ink, // snackbar action
    secondary = InkMuted,
    onSecondary = Black,
    secondaryContainer = Pressed, // selected tab and segment
    onSecondaryContainer = Ink,
    tertiary = InkMuted,
    onTertiary = Black,
    tertiaryContainer = Hairline,
    onTertiaryContainer = Ink,
    background = Black,
    onBackground = Ink,
    surface = Black,
    onSurface = Ink,
    surfaceVariant = Hairline, // empty tracks and heatmap cells
    onSurfaceVariant = InkMuted,
    surfaceTint = Black,
    inverseSurface = Elevated, // snackbar
    inverseOnSurface = Ink,
    error = Danger,
    onError = Black,
    errorContainer = DangerContainer,
    onErrorContainer = Danger,
    outline = Outline, // control borders
    outlineVariant = Hairline, // dividers
    scrim = Black,
    surfaceBright = Pressed,
    surfaceContainerLowest = Black,
    surfaceContainerLow = Elevated, // bottom sheets
    surfaceContainer = Elevated, // rows and cards
    surfaceContainerHigh = Elevated, // dialogs
    surfaceContainerHighest = Elevated,
    surfaceDim = Black
)

private fun sans(size: Float, weight: FontWeight = FontWeight.Normal): TextStyle = TextStyle(
    fontFamily = Inter,
    fontWeight = weight,
    fontSize = size.sp,
    lineHeight = (size * 1.4f).sp,
    fontFeatureSettings = "tnum" // counts and dates never shift width
)

private val LedgerTypography = Typography(
    displayLarge = sans(36f, FontWeight.SemiBold),
    displayMedium = sans(30f, FontWeight.SemiBold),
    displaySmall = sans(26f, FontWeight.SemiBold),
    headlineLarge = sans(24f, FontWeight.SemiBold),
    headlineMedium = sans(21f, FontWeight.SemiBold),
    headlineSmall = sans(18f, FontWeight.SemiBold),
    titleLarge = sans(17f, FontWeight.SemiBold),
    titleMedium = sans(14f, FontWeight.SemiBold),
    titleSmall = sans(13f, FontWeight.SemiBold),
    bodyLarge = sans(13f, FontWeight.Medium),
    bodyMedium = sans(12.5f),
    bodySmall = sans(11f),
    labelLarge = sans(12f, FontWeight.SemiBold),
    labelMedium = sans(10.5f, FontWeight.Medium),
    labelSmall = sans(10f, FontWeight.Medium)
)

private val RecallShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp)
)

/** Hairline edge for anything raised: on true black the sheet colour alone barely shows. */
@Composable
fun Modifier.sheetBorder(shape: Shape): Modifier =
    border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)

@Composable
fun RecallTheme(content: @Composable () -> Unit) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = Black.toArgb()
            window.navigationBarColor = Black.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(colorScheme = AmoledColors, typography = LedgerTypography,
        shapes = RecallShapes, content = content)
}
