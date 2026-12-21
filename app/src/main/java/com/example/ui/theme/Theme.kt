package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R

object ApexColors {
    val ObsidianBg = Color(0xFF090709)
    val MahoganySurface = Color(0xFF130D10)
    val ElevatedSurface = Color(0xFF1E1418)
    val ControlSurface = Color(0xFF271C20)
    val ControlHover = Color(0xFF35262B)
    val RailTrack = Color(0xFF3B2D32)
    val BorderSubtle = Color(0xFF2F2327)
    val BorderDivider = Color(0xFF2B1D22)
    val BorderCard = Color(0xFF322227)
    val BorderHero = Color(0xFF3A262C)
    val BorderInput = Color(0xFF3A282E)
    val RowDivider = Color(0xFF24191D)

    val GoldPrimary = Color(0xFFE7C26F)
    val BrassAccent = Color(0xFFD4A84F)
    val CrimsonBg = Color(0xFF8B1120)
    val CrimsonAction = Color(0xFFB91C1C)
    val CrimsonBright = Color(0xFFDC2626)
    val CrimsonSoft = Color(0xFFF87171)
    val CrimsonContainer = Color(0xFF450A0A)
    val CrimsonBorder = Color(0xFF7F1D1D)

    val EmeraldSolid = Color(0xFF047857)
    val EmeraldBar = Color(0xFF10B981)
    val EmeraldText = Color(0xFF34D399)
    val EmeraldContainer = Color(0xFF022C22)
    val EmeraldBorder = Color(0xFF065F46)

    val AmberAction = Color(0xFFD97706)
    val ZincText = Color(0xFFE4E4E7)
    val ZincLight = Color(0xFFD4D4D8)
    val ZincMuted = Color(0xFFA1A1AA)
    val ZincDim = Color(0xFF71717A)
}

val CinzelFontFamily = FontFamily(
    Font(R.font.cinzel, FontWeight.SemiBold),
    Font(R.font.cinzel, FontWeight.Bold),
    Font(R.font.cinzel, FontWeight.ExtraBold)
)

val PlusJakartaFontFamily = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
    Font(R.font.plus_jakarta_sans, FontWeight.Bold)
)

val JetBrainsMonoFontFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.SemiBold),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

private val ApexDarkColorScheme = darkColorScheme(
    primary = ApexColors.GoldPrimary,
    onPrimary = ApexColors.ObsidianBg,
    primaryContainer = ApexColors.ElevatedSurface,
    onPrimaryContainer = ApexColors.GoldPrimary,
    secondary = ApexColors.CrimsonBg,
    onSecondary = Color.White,
    secondaryContainer = ApexColors.ControlSurface,
    onSecondaryContainer = ApexColors.ZincText,
    tertiary = ApexColors.EmeraldText,
    onTertiary = ApexColors.ObsidianBg,
    background = ApexColors.ObsidianBg,
    onBackground = ApexColors.ZincText,
    surface = ApexColors.MahoganySurface,
    onSurface = ApexColors.ZincText,
    surfaceVariant = ApexColors.ControlSurface,
    onSurfaceVariant = ApexColors.ZincMuted,
    outline = ApexColors.BorderCard,
    outlineVariant = ApexColors.BorderSubtle,
    error = ApexColors.CrimsonSoft,
    onError = Color.White,
    errorContainer = ApexColors.CrimsonContainer,
    onErrorContainer = ApexColors.CrimsonSoft
)

val ApexTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = CinzelFontFamily,
        fontWeight = FontWeight.ExtraBold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = 1.6.sp
    ),
    headlineSmall = TextStyle(
        fontFamily = CinzelFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = 1.0.sp
    ),
    titleMedium = TextStyle(
        fontFamily = CinzelFontFamily,
        fontWeight = FontWeight.Bold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = 0.8.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 13.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp
    ),
    labelMedium = TextStyle(
        fontFamily = PlusJakartaFontFamily,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

val MonoTabularStyle = TextStyle(
    fontFamily = JetBrainsMonoFontFamily,
    fontFeatureSettings = "tnum"
)

val ApexShapes = Shapes(
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(8.dp)
)

@Composable
fun ApexPerpsTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ApexDarkColorScheme,
        typography = ApexTypography,
        shapes = ApexShapes,
        content = content
    )
}
