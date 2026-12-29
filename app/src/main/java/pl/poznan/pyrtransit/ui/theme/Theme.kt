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

private val LiquidGlassLightColors = lightColorScheme(
    primary = Color(0xFF0F8C7A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD5F3EE),
    onPrimaryContainer = Color(0xFF07362F),
    secondary = Color(0xFF566B96),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE4E9F6),
    onSecondaryContainer = Color(0xFF1C2944),
    tertiary = Color(0xFFC77D1C),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF9ECDA),
    onTertiaryContainer = Color(0xFF422405),
    background = Color(0xFFEAF1FF),
    onBackground = Color(0xFF101929),
    surface = Color(0xFFF6F9FE),
    onSurface = Color(0xFF101929),
    surfaceVariant = Color(0xFFE7EDF6),
    onSurfaceVariant = Color(0xFF4D5D75),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F6FC),
    surfaceContainer = Color(0xFFEAF0F8),
    surfaceContainerHigh = Color(0xFFE0E7F3),
    surfaceContainerHighest = Color(0xFFD5DFEE),
    outline = Color(0xFFA2B2CA),
    outlineVariant = Color(0xFFCBD6E6),
    error = Color(0xFFC93B3B),
    onError = Color.White
)

private val LiquidGlassDarkColors = darkColorScheme(
    primary = Color(0xFF4FE3C4),
    onPrimary = Color(0xFF05241E),
    primaryContainer = Color(0xFF143C3D),
    onPrimaryContainer = Color(0xFFC8FBF0),
    secondary = Color(0xFF9FB4D6),
    onSecondary = Color(0xFF101A2E),
    secondaryContainer = Color(0xFF232F48),
    onSecondaryContainer = Color(0xFFE0E9F8),
    tertiary = Color(0xFFF2BA54),
    onTertiary = Color(0xFF2B1B04),
    tertiaryContainer = Color(0xFF45311B),
    onTertiaryContainer = Color(0xFFFCE8BF),
    background = Color(0xFF080D21),
    onBackground = Color(0xFFF5F8FD),
    surface = Color(0xFF1B2438),
    onSurface = Color(0xFFF5F8FD),
    surfaceVariant = Color(0xFF253149),
    onSurfaceVariant = Color(0xFFB8C6DC),
    surfaceContainerLowest = Color(0xFF080D18),
    surfaceContainerLow = Color(0xFF121A2D),
    surfaceContainer = Color(0xFF1B2438),
    surfaceContainerHigh = Color(0xFF232F46),
    surfaceContainerHighest = Color(0xFF2C3A55),
    outline = Color(0xFF566885),
    outlineVariant = Color(0xFF33415C),
    error = Color(0xFFE87E7E),
    onError = Color(0xFF3A1010)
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
    val backdropHighlight: Color,
    val backdropShade: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
    val glassSurfaceSubtle: Color,
    val glassTopBar: Color,
    val glassSheetSurface: Color,
    val glassDialogContainer: Color,
    val glassModalScrim: Color,
    val glassNavCapsule: Color,
    val glassNavDroplet: Color,
    val specularTop: Color,
    val specularMid: Color,
    val specularBottom: Color,
    val sheenTop: Color,
    val sheenBottom: Color,
    val shadowAmbient: Color,
    val haloRingFill: Color,
    val switchTrackOff: Color,
    val switchTrackOn: Color,
    val switchLensCenter: Color,
    val switchLensRim: Color,
    val primaryButtonTop: Color,
    val primaryButtonBottom: Color,
    val primaryButtonContent: Color,
    val badgeFill: Color,
    val divider: Color
)

private val DarkLiquidGlassPalette = LiquidGlassPalette(
    isDark = true,
    backdropBase = Color(0xFF080D21),
    backdropHighlight = Color(0xFF172457),
    backdropShade = Color(0xFF030512),
    glassSurface = Color(0x49091125),
    glassSurfaceElevated = Color(0xAA070D21),
    glassSurfaceSubtle = Color(0x19FFFFFF),
    glassTopBar = Color(0x74070D21),
    glassSheetSurface = Color(0xD9162033),
    glassDialogContainer = Color(0xEB151E30),
    glassModalScrim = Color(0xB3050811),
    glassNavCapsule = Color(0xA30B1731),
    glassNavDroplet = Color(0x365BE6C7),
    specularTop = Color(0x53FFFFFF),
    specularMid = Color(0x12C7DBFF),
    specularBottom = Color(0x08FFFFFF),
    sheenTop = Color(0x11FFFFFF),
    sheenBottom = Color(0x0901030C),
    shadowAmbient = Color(0xA603060E),
    haloRingFill = Color(0x20FFFFFF),
    switchTrackOff = Color(0x8525324A),
    switchTrackOn = Color(0xBF178979),
    switchLensCenter = Color(0xF5FFFFFF),
    switchLensRim = Color(0xE0FFFFFF),
    primaryButtonTop = Color(0xF057E8CA),
    primaryButtonBottom = Color(0xE02FC4AC),
    primaryButtonContent = Color(0xFF06211B),
    badgeFill = Color(0x42D8E7FA),
    divider = Color(0x42E4EEFC)
)

private val LightLiquidGlassPalette = LiquidGlassPalette(
    isDark = false,
    backdropBase = Color(0xFFEAF1FF),
    backdropHighlight = Color(0xFFF8FAFF),
    backdropShade = Color(0xFFCBD9F7),
    glassSurface = Color(0x66FFFFFF),
    glassSurfaceElevated = Color(0xBDF8FAFF),
    glassSurfaceSubtle = Color(0x30FFFFFF),
    glassTopBar = Color(0x88F6F9FF),
    glassSheetSurface = Color(0xDDF6F9FE),
    glassDialogContainer = Color(0xF0F7FAFF),
    glassModalScrim = Color(0x5E141D30),
    glassNavCapsule = Color(0xBDEBF4FF),
    glassNavDroplet = Color(0x22118B76),
    specularTop = Color(0x8BFFFFFF),
    specularMid = Color(0x35FFFFFF),
    specularBottom = Color(0x15344951),
    sheenTop = Color(0x30FFFFFF),
    sheenBottom = Color(0x07324749),
    shadowAmbient = Color(0x2E354666),
    haloRingFill = Color(0x60FFFFFF),
    switchTrackOff = Color(0xBDDDE5F1),
    switchTrackOn = Color(0xCF16816D),
    switchLensCenter = Color(0xEBFFFFFF),
    switchLensRim = Color(0x8BFFFFFF),
    primaryButtonTop = Color(0xFF107767),
    primaryButtonBottom = Color(0xFF075E53),
    primaryButtonContent = Color.White,
    badgeFill = Color(0xD9FFFFFF),
    divider = Color(0x7AFFFFFF)
)

val LocalAppVisualStyle = compositionLocalOf { AppVisualStyle.ORIGINAL }
internal fun liquidGlassPaletteFor(darkTheme: Boolean): LiquidGlassPalette =
    if (darkTheme) DarkLiquidGlassPalette else LightLiquidGlassPalette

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
    val glassPalette = liquidGlassPaletteFor(darkTheme)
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
