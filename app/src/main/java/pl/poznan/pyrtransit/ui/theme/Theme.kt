package pl.poznan.pyrtransit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp

// PyrTransit Adaptive Brand Palette
// Тёмная тема: сочный изумрудно-мятный (#34D399 / #4ADE80), тёплый янтарный (#FBBF24), небесно-голубой (#38BDF8)
// Светлая тема: насыщенный хвойно-зелёный (#15803D), тёмно-янтарный (#D97706), глубокий синий (#0284C7)
val PineGreen = Color(0xFF15803D)
val PineGreenLight = Color(0xFF34D399)
val EmeraldMint = Color(0xFF4ADE80)
val AmberLight = Color(0xFFD97706)
val AmberDark = Color(0xFFFBBF24)
val SkyBlueLight = Color(0xFF0284C7)
val SkyBlueDark = Color(0xFF38BDF8)
val PurpleLight = Color(0xFF7E22CE)
val PurpleDark = Color(0xFFC084FC)

val ZtmGreen = PineGreen
val ZtmGreenLight = PineGreenLight
val ZtmTramColor = PineGreen
val ZtmBusColor = SkyBlueLight
val NightBusWhite = Color(0xFFEAEFF5)
val NightBusOnWhite = Color(0xFF141820)
val LiveGreen = Color(0xFF34D399)
val OfflineGray = Color(0xFF8B93A1)
val DelayAmber = AmberLight
val DelayRed = Color(0xFFEF4444)

private val LightColors = lightColorScheme(
    primary = PineGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDCFCE7),
    onPrimaryContainer = Color(0xFF06381A),
    secondary = SkyBlueLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0F2FE),
    onSecondaryContainer = Color(0xFF082F49),
    tertiary = AmberLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF3C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFF6F7F6),
    onBackground = Color(0xFF111827),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111827),
    surfaceVariant = Color(0xFFEAECEF),
    onSurfaceVariant = Color(0xFF4B5563),
    outline = Color(0xFFCBD5E1),
    outlineVariant = Color(0xFFE2E8F0),
    error = Color(0xFFDC2626),
    onError = Color.White
)

// True AMOLED Pitch-Black Dark Theme with vivid high-contrast emerald, amber & sky-blue accents
private val AmoledDarkColors = darkColorScheme(
    primary = PineGreenLight,
    onPrimary = Color(0xFF042619),
    primaryContainer = Color(0xFF0F3D2A),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = SkyBlueDark,
    onSecondary = Color(0xFF052438),
    secondaryContainer = Color(0xFF0D3248),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = AmberDark,
    onTertiary = Color(0xFF2E1A00),
    tertiaryContainer = Color(0xFF3F2B05),
    onTertiaryContainer = Color(0xFFFEF08A),
    background = Color(0xFF000000),
    onBackground = Color(0xFFF1F5F9),
    surface = Color(0xFF111418),
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1D2228),
    onSurfaceVariant = Color(0xFFA3AEB9),
    surfaceContainerLowest = Color(0xFF000000),
    surfaceContainerLow = Color(0xFF0A0D10),
    surfaceContainer = Color(0xFF111418),
    surfaceContainerHigh = Color(0xFF1A1F25),
    surfaceContainerHighest = Color(0xFF242A32),
    outline = Color(0xFF334155),
    outlineVariant = Color(0xFF232A34),
    error = Color(0xFFF87171),
    onError = Color(0xFF3F0D0D)
)

// Типографика увеличена для комфортной читаемости на современных AMOLED-экранах
private val BaseTypography = Typography()
private val OffDojadeTypography = Typography(
    headlineLarge = BaseTypography.headlineLarge.copy(fontSize = 38.sp, lineHeight = 46.sp),
    headlineMedium = BaseTypography.headlineMedium.copy(fontSize = 33.sp, lineHeight = 40.sp),
    headlineSmall = BaseTypography.headlineSmall.copy(fontSize = 29.sp, lineHeight = 36.sp),
    titleLarge = BaseTypography.titleLarge.copy(fontSize = 26.sp, lineHeight = 32.sp),
    titleMedium = BaseTypography.titleMedium.copy(fontSize = 19.5.sp, lineHeight = 26.sp),
    titleSmall = BaseTypography.titleSmall.copy(fontSize = 17.sp, lineHeight = 23.sp),
    bodyLarge = BaseTypography.bodyLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
    bodyMedium = BaseTypography.bodyMedium.copy(fontSize = 17.sp, lineHeight = 23.sp),
    bodySmall = BaseTypography.bodySmall.copy(fontSize = 15.sp, lineHeight = 20.sp),
    labelLarge = BaseTypography.labelLarge.copy(fontSize = 16.5.sp, lineHeight = 22.sp),
    labelMedium = BaseTypography.labelMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp),
    labelSmall = BaseTypography.labelSmall.copy(fontSize = 13.sp, lineHeight = 17.sp)
)

@Composable
fun OffDojadeTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) AmoledDarkColors else LightColors,
        typography = OffDojadeTypography,
        content = content
    )
}
