package pl.poznan.pyrtransit.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.designsystem.LocalPyrTokens
import pl.poznan.pyrtransit.ui.designsystem.pyrTokensFor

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

// ZTM Poznań (Moderus Gamma / Solaris) — фирменные цвета познаньского транспорта
val ZtmPoznanGreenLight = Color(0xFF007A3D)
val ZtmPoznanGreenDark = Color(0xFF1ED77A)
val ZtmPoznanYellow = Color(0xFFF5C400)
val ZtmPoznanOnYellow = Color(0xFF231B00)
val ZtmPoznanBusBlueLight = Color(0xFF006494)
val ZtmPoznanBusBlueDark = Color(0xFF38BDF8)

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

// Android 17 Liquid Glass — Frosty Translucent Light Palette (high contrast text over frosted glass)
private val LiquidGlassLightColors = lightColorScheme(
    primary = PineGreen,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD1FAE5),
    onPrimaryContainer = Color(0xFF042F17),
    secondary = SkyBlueLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F2FF),
    onSecondaryContainer = Color(0xFF072B42),
    tertiary = AmberLight,
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFEF0C7),
    onTertiaryContainer = Color(0xFF451A03),
    background = Color(0xFFE8F2EE),
    onBackground = Color(0xFF0A1913),
    surface = Color(0xFFF6FBF9),
    onSurface = Color(0xFF0A1913),
    surfaceVariant = Color(0xFFDFECE6),
    onSurfaceVariant = Color(0xFF355046),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F9F6),
    surfaceContainer = Color(0xFFEAF4F0),
    surfaceContainerHigh = Color(0xFFDFECE6),
    surfaceContainerHighest = Color(0xFFD4E5DD),
    outline = Color(0xFF9BB8AC),
    outlineVariant = Color(0xFFC4DBD1),
    error = Color(0xFFDC2626),
    onError = Color.White
)

// Android 17 Liquid Glass — Deep Smoky Emerald Glass Dark Palette
private val LiquidGlassDarkColors = darkColorScheme(
    primary = PineGreenLight,
    onPrimary = Color(0xFF032316),
    primaryContainer = Color(0xFF0E3E2C),
    onPrimaryContainer = Color(0xFFA7F3D0),
    secondary = SkyBlueDark,
    onSecondary = Color(0xFF042336),
    secondaryContainer = Color(0xFF0C354D),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = AmberDark,
    onTertiary = Color(0xFF2E1A00),
    tertiaryContainer = Color(0xFF422D06),
    onTertiaryContainer = Color(0xFFFEF08A),
    background = Color(0xFF040D0A),
    onBackground = Color(0xFFF3FAF7),
    surface = Color(0xFF0D201B),
    onSurface = Color(0xFFF3FAF7),
    surfaceVariant = Color(0xFF163029),
    onSurfaceVariant = Color(0xFFB3C9C0),
    surfaceContainerLowest = Color(0xFF030A08),
    surfaceContainerLow = Color(0xFF091713),
    surfaceContainer = Color(0xFF0D201B),
    surfaceContainerHigh = Color(0xFF142B25),
    surfaceContainerHighest = Color(0xFF1C3730),
    outline = Color(0xFF3A5C52),
    outlineVariant = Color(0xFF213C34),
    error = Color(0xFFF87171),
    onError = Color(0xFF3F0D0D)
)

// ZTM Poznań — чистая дневная схема (Moderus Gamma / Solaris: фирменный зелёный + солнечный #F5C400)
private val ZtmPoznanLightColors = lightColorScheme(
    primary = ZtmPoznanGreenLight,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6F5E3),
    onPrimaryContainer = Color(0xFF002B14),
    secondary = ZtmPoznanBusBlueLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDCEEF8),
    onSecondaryContainer = Color(0xFF00253A),
    tertiary = Color(0xFFC49A00),
    onTertiary = ZtmPoznanOnYellow,
    tertiaryContainer = Color(0xFFFFF0A6),
    onTertiaryContainer = ZtmPoznanOnYellow,
    background = Color(0xFFF4F7F5),
    onBackground = Color(0xFF101915),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF101915),
    surfaceVariant = Color(0xFFE6EFEA),
    onSurfaceVariant = Color(0xFF3E5248),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7FAF8),
    surfaceContainer = Color(0xFFEEF4F0),
    surfaceContainerHigh = Color(0xFFE4EDE8),
    surfaceContainerHighest = Color(0xFFD9E5DF),
    outline = Color(0xFF9FB5A9),
    outlineVariant = Color(0xFFD0DFD7),
    error = Color(0xFFDC2626),
    onError = Color.White
)

// ZTM Poznań — глубокая трамвайно-изумрудная и графитовая тёмная схема с акцентами #F5C400
private val ZtmPoznanDarkColors = darkColorScheme(
    primary = ZtmPoznanGreenDark,
    onPrimary = Color(0xFF002914),
    primaryContainer = Color(0xFF064726),
    onPrimaryContainer = Color(0xFFA9F7CE),
    secondary = ZtmPoznanBusBlueDark,
    onSecondary = Color(0xFF042436),
    secondaryContainer = Color(0xFF0B354B),
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = ZtmPoznanYellow,
    onTertiary = ZtmPoznanOnYellow,
    tertiaryContainer = Color(0xFF443600),
    onTertiaryContainer = Color(0xFFFFEC99),
    background = Color(0xFF0B120F),
    onBackground = Color(0xFFF2F7F4),
    surface = Color(0xFF131D1A),
    onSurface = Color(0xFFF2F7F4),
    surfaceVariant = Color(0xFF1C2A25),
    onSurfaceVariant = Color(0xFFA5BCB2),
    surfaceContainerLowest = Color(0xFF070C0A),
    surfaceContainerLow = Color(0xFF0F1714),
    surfaceContainer = Color(0xFF131D1A),
    surfaceContainerHigh = Color(0xFF1B2823),
    surfaceContainerHighest = Color(0xFF24342E),
    outline = Color(0xFF364F45),
    outlineVariant = Color(0xFF23352E),
    error = Color(0xFFF87171),
    onError = Color(0xFF3F0D0D)
)

@Immutable
data class LiquidGlassPalette(
    val isDark: Boolean,
    val backdropBase: Color,
    val backdropOrbPrimary: Color,
    val backdropOrbSecondary: Color,
    val backdropOrbTertiary: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
    val glassSurfaceSubtle: Color,
    val glassTopBar: Color,
    val glassSheetSurface: Color,
    val glassDialogContainer: Color,
    val glassModalScrim: Color,
    val glassNavCapsule: Color,
    val glassNavDroplet: Color,
    val glassNavDropletHighlight: Color,
    val glassNavDropletBorder: Color,
    val specularTop: Color,
    val specularMid: Color,
    val specularBottom: Color,
    val sheenTop: Color,
    val sheenBottom: Color,
    val mapScrimTop: Color,
    val mapScrimBottom: Color,
    val mapScrimFallbackAlpha: Float,
    val badgeFill: Color,
    val divider: Color
)

private val DarkLiquidGlassPalette = LiquidGlassPalette(
    isDark = true,
    backdropBase = Color(0xFF030B09),
    backdropOrbPrimary = Color(0xFF10B981),
    backdropOrbSecondary = Color(0xFF0EA5E9),
    backdropOrbTertiary = Color(0xFF065F46),
    glassSurface = Color(0xBD0A1E19),
    glassSurfaceElevated = Color(0xD40E2620),
    glassSurfaceSubtle = Color(0x94142E27),
    glassTopBar = Color(0xE00A1C17),
    glassSheetSurface = Color(0xDA0A1D18),
    glassDialogContainer = Color(0xEC091A15),
    glassModalScrim = Color(0xB8020806),
    glassNavCapsule = Color(0xE8091B16),
    glassNavDroplet = Color(0x4534D399),
    glassNavDropletHighlight = Color(0x2EFFFFFF),
    glassNavDropletBorder = Color(0x7A6EE7B7),
    specularTop = Color(0x52FFFFFF),
    specularMid = Color(0x18A7F3D0),
    specularBottom = Color(0x3D34D399),
    sheenTop = Color(0x21FFFFFF),
    sheenBottom = Color(0x0A000000),
    mapScrimTop = Color(0x8A04100D),
    mapScrimBottom = Color(0x70061511),
    mapScrimFallbackAlpha = 0.72f,
    badgeFill = Color(0xC8102922),
    divider = Color(0x30A7F3D0)
)

private val LightLiquidGlassPalette = LiquidGlassPalette(
    isDark = false,
    backdropBase = Color(0xFFE7F2EE),
    backdropOrbPrimary = Color(0xFF6EE7B7),
    backdropOrbSecondary = Color(0xFF7DD3FC),
    backdropOrbTertiary = Color(0xFFA7F3D0),
    glassSurface = Color(0xCCF7FCFA),
    glassSurfaceElevated = Color(0xE3FFFFFF),
    glassSurfaceSubtle = Color(0xADE8F3EE),
    glassTopBar = Color(0xE6F4FAF7),
    glassSheetSurface = Color(0xDBF4FAF7),
    glassDialogContainer = Color(0xF0F4FAF7),
    glassModalScrim = Color(0x73061A13),
    glassNavCapsule = Color(0xEBF6FBF9),
    glassNavDroplet = Color(0x2E15803D),
    glassNavDropletHighlight = Color(0x80FFFFFF),
    glassNavDropletBorder = Color(0x5215803D),
    specularTop = Color(0xF0FFFFFF),
    specularMid = Color(0x75FFFFFF),
    specularBottom = Color(0x4D15803D),
    sheenTop = Color(0x66FFFFFF),
    sheenBottom = Color(0x0D15803D),
    mapScrimTop = Color(0x8CEAF4F0),
    mapScrimBottom = Color(0x70E3EFEA),
    mapScrimFallbackAlpha = 0.72f,
    badgeFill = Color(0xDBFFFFFF),
    divider = Color(0x3315803D)
)

val LocalAppVisualStyle = compositionLocalOf { AppVisualStyle.ORIGINAL }
val LocalLiquidGlassPalette = compositionLocalOf { DarkLiquidGlassPalette }

val isLiquidGlassTheme: Boolean
    @Composable get() = LocalAppVisualStyle.current == AppVisualStyle.LIQUID_GLASS

val isZtmPoznanTheme: Boolean
    @Composable get() = LocalAppVisualStyle.current == AppVisualStyle.BIMBA_BUS

// Типографика увеличена для комфортной читаемости на современных AMOLED-экранах
private val BaseTypography = Typography()
private val PyrTransitTypography = Typography(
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
fun PyrTransitTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    visualStyle: AppVisualStyle = AppVisualStyle.ORIGINAL,
    content: @Composable () -> Unit
) {
    val colorScheme = when (visualStyle) {
        AppVisualStyle.ORIGINAL -> if (darkTheme) AmoledDarkColors else LightColors
        AppVisualStyle.LIQUID_GLASS -> if (darkTheme) LiquidGlassDarkColors else LiquidGlassLightColors
        AppVisualStyle.BIMBA_BUS -> if (darkTheme) ZtmPoznanDarkColors else ZtmPoznanLightColors
    }
    val glassPalette = if (darkTheme) DarkLiquidGlassPalette else LightLiquidGlassPalette
    val pyrTokens = pyrTokensFor(darkTheme = darkTheme, visualStyle = visualStyle)

    CompositionLocalProvider(
        LocalAppVisualStyle provides visualStyle,
        LocalLiquidGlassPalette provides glassPalette,
        LocalPyrTokens provides pyrTokens
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PyrTransitTypography
        ) {
            CompositionLocalProvider(
                LocalContentColor provides colorScheme.onBackground
            ) {
                content()
            }
        }
    }
}
