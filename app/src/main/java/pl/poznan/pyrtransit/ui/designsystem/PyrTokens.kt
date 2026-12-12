package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.ui.theme.AmberDark
import pl.poznan.pyrtransit.ui.theme.AmberLight
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.PineGreen
import pl.poznan.pyrtransit.ui.theme.PineGreenLight
import pl.poznan.pyrtransit.ui.theme.SkyBlueDark
import pl.poznan.pyrtransit.ui.theme.SkyBlueLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenDark
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight

/**
 * Единая семантическая палитра и дизайн-токены PyrTransit (`PyrTokens`).
 *
 * Строгое разделение ролей цвета во всех темах (`ORIGINAL`, `LIQUID_GLASS`, `BIMBA_BUS`, Dark/Light):
 * - Поверхности: [surfaceBase] -> [surfaceCard] -> [surfaceElevated] + [borderSubtle] (`1.dp`).
 * - [accentPrimary]: главные CTA (`Jadę`, поиск), активные фильтры, живой статус `((•)) Live`.
 * - [semanticWarning] / [semanticDanger]: только заторы (`⚠ Zator`), опоздания (`+3 min`),
 *   опережение (`przed czasem`) и буфер времени в `Bejmy`.
 * - [markerNeutralWhite] + [markerNeutralStroke]: статическая геометрия маршрута (`Start`, `Meta`,
 *   остановки на карте).
 */
@Immutable
data class PyrColorTokens(
    val isDark: Boolean,
    // Surfaces — единая шкала глубины
    val surfaceBase: Color,
    val surfaceCard: Color,
    val surfaceElevated: Color,
    val surfaceInput: Color,
    val borderSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    // Semantic accents — строго по назначению
    val accentPrimary: Color,
    val onAccentPrimary: Color,
    val accentPrimaryContainer: Color,
    val onAccentPrimaryContainer: Color,
    val accentInfo: Color,
    val semanticWarning: Color,
    val onSemanticWarning: Color,
    val semanticWarningContainer: Color,
    val semanticDanger: Color,
    val onSemanticDanger: Color,
    val semanticDangerContainer: Color,
    // Static map geometry — строгий контрастный белый для Start / Meta / остановок
    val markerNeutralWhite: Color,
    val markerNeutralStroke: Color,
    // Live / Offline status
    val liveActive: Color,
    val offlineMuted: Color
)

object PyrRadius {
    val Input: Dp = 12.dp
    val Button: Dp = 12.dp
    val Chip: Dp = 12.dp
    val Card: Dp = 16.dp
    val Dialog: Dp = 24.dp
    val BottomSheet: Dp = 24.dp
    val Pill: Dp = 50.dp

    val InputShape = RoundedCornerShape(Input)
    val ButtonShape = RoundedCornerShape(Button)
    val ChipShape = RoundedCornerShape(Chip)
    val CardShape = RoundedCornerShape(Card)
    val DialogShape = RoundedCornerShape(Dialog)
    val BottomSheetShape = RoundedCornerShape(topStart = BottomSheet, topEnd = BottomSheet)
    val FloatingSheetShape = RoundedCornerShape(BottomSheet)
    val PillShape = RoundedCornerShape(50)
}

object PyrSpacing {
    val BorderWidth: Dp = 1.dp
    val CardPadding: Dp = 16.dp
    val CompactPadding: Dp = 12.dp
    val SectionGap: Dp = 16.dp
    val ItemGap: Dp = 8.dp
    val InputHeight: Dp = 46.dp
    val ButtonHeight: Dp = 48.dp
    val DragHandleWidth: Dp = 36.dp
    val DragHandleHeight: Dp = 4.dp
}

/**
 * Константы строгого белого монохрома для геометрии карты (`Start`, `Meta`, остановки).
 */
object PyrMarkerHex {
    const val NEUTRAL_WHITE: String = "#FFFFFF"
    const val NEUTRAL_STROKE: String = "#0D1512"
    const val NEUTRAL_HALO: String = "#FFFFFF"
}

val PyrMarkerNeutralWhiteColor: Color = Color(0xFFFFFFFF)
val PyrMarkerNeutralStrokeColor: Color = Color(0xFF0D1512)

fun pyrTokensFor(
    darkTheme: Boolean,
    visualStyle: AppVisualStyle
): PyrColorTokens = when (visualStyle) {
    AppVisualStyle.ORIGINAL -> if (darkTheme) {
        PyrColorTokens(
            isDark = true,
            surfaceBase = Color(0xFF000000),
            surfaceCard = Color(0xFF111418),
            surfaceElevated = Color(0xFF1A1F25),
            surfaceInput = Color(0xFF181D23),
            borderSubtle = Color(0xFF262E38),
            textPrimary = Color(0xFFF1F5F9),
            textSecondary = Color(0xFFA3AEB9),
            accentPrimary = PineGreenLight,
            onAccentPrimary = Color(0xFF042619),
            accentPrimaryContainer = Color(0xFF0F3D2A),
            onAccentPrimaryContainer = Color(0xFFA7F3D0),
            accentInfo = SkyBlueDark,
            semanticWarning = AmberDark,
            onSemanticWarning = Color(0xFF2E1A00),
            semanticWarningContainer = Color(0x2EFBBF24),
            semanticDanger = Color(0xFFF87171),
            onSemanticDanger = Color(0xFF3F0D0D),
            semanticDangerContainer = Color(0x2EF87171),
            markerNeutralWhite = PyrMarkerNeutralWhiteColor,
            markerNeutralStroke = PyrMarkerNeutralStrokeColor,
            liveActive = PineGreenLight,
            offlineMuted = Color(0xFF8B93A1)
        )
    } else {
        PyrColorTokens(
            isDark = false,
            surfaceBase = Color(0xFFF6F7F6),
            surfaceCard = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            surfaceInput = Color(0xFFEFF2F4),
            borderSubtle = Color(0xFFDDE3EA),
            textPrimary = Color(0xFF111827),
            textSecondary = Color(0xFF4B5563),
            accentPrimary = PineGreen,
            onAccentPrimary = Color.White,
            accentPrimaryContainer = Color(0xFFDCFCE7),
            onAccentPrimaryContainer = Color(0xFF06381A),
            accentInfo = SkyBlueLight,
            semanticWarning = Color(0xFFB45309),
            onSemanticWarning = Color.White,
            semanticWarningContainer = Color(0x22D97706),
            semanticDanger = Color(0xFFDC2626),
            onSemanticDanger = Color.White,
            semanticDangerContainer = Color(0x1EDC2626),
            markerNeutralWhite = PyrMarkerNeutralWhiteColor,
            markerNeutralStroke = PyrMarkerNeutralStrokeColor,
            liveActive = PineGreen,
            offlineMuted = Color(0xFF6B7280)
        )
    }

    AppVisualStyle.LIQUID_GLASS -> if (darkTheme) {
        PyrColorTokens(
            isDark = true,
            surfaceBase = Color(0xFF040D0A),
            surfaceCard = Color(0xFF0D201B),
            surfaceElevated = Color(0xFF132A24),
            surfaceInput = Color(0xFF142E27),
            borderSubtle = Color(0xFF27453C),
            textPrimary = Color(0xFFF3FAF7),
            textSecondary = Color(0xFFB3C9C0),
            accentPrimary = PineGreenLight,
            onAccentPrimary = Color(0xFF032316),
            accentPrimaryContainer = Color(0xFF0E3E2C),
            onAccentPrimaryContainer = Color(0xFFA7F3D0),
            accentInfo = SkyBlueDark,
            semanticWarning = AmberDark,
            onSemanticWarning = Color(0xFF2E1A00),
            semanticWarningContainer = Color(0x2EFBBF24),
            semanticDanger = Color(0xFFF87171),
            onSemanticDanger = Color(0xFF3F0D0D),
            semanticDangerContainer = Color(0x2EF87171),
            markerNeutralWhite = PyrMarkerNeutralWhiteColor,
            markerNeutralStroke = PyrMarkerNeutralStrokeColor,
            liveActive = PineGreenLight,
            offlineMuted = Color(0xFF8B93A1)
        )
    } else {
        PyrColorTokens(
            isDark = false,
            surfaceBase = Color(0xFFE8F2EE),
            surfaceCard = Color(0xFFF6FBF9),
            surfaceElevated = Color(0xFFFFFFFF),
            surfaceInput = Color(0xFFE4F0EB),
            borderSubtle = Color(0xFFC0D8CE),
            textPrimary = Color(0xFF0A1913),
            textSecondary = Color(0xFF355046),
            accentPrimary = PineGreen,
            onAccentPrimary = Color.White,
            accentPrimaryContainer = Color(0xFFD1FAE5),
            onAccentPrimaryContainer = Color(0xFF042F17),
            accentInfo = SkyBlueLight,
            semanticWarning = Color(0xFFB45309),
            onSemanticWarning = Color.White,
            semanticWarningContainer = Color(0x22D97706),
            semanticDanger = Color(0xFFDC2626),
            onSemanticDanger = Color.White,
            semanticDangerContainer = Color(0x1EDC2626),
            markerNeutralWhite = PyrMarkerNeutralWhiteColor,
            markerNeutralStroke = PyrMarkerNeutralStrokeColor,
            liveActive = PineGreen,
            offlineMuted = Color(0xFF6B7280)
        )
    }

    AppVisualStyle.BIMBA_BUS -> if (darkTheme) {
        PyrColorTokens(
            isDark = true,
            surfaceBase = Color(0xFF0B120F),
            surfaceCard = Color(0xFF131D1A),
            surfaceElevated = Color(0xFF1B2823),
            surfaceInput = Color(0xFF1C2A25),
            borderSubtle = Color(0xFF263B33),
            textPrimary = Color(0xFFF2F7F4),
            textSecondary = Color(0xFFA5BCB2),
            accentPrimary = ZtmPoznanGreenDark,
            onAccentPrimary = Color(0xFF002914),
            accentPrimaryContainer = Color(0xFF064726),
            onAccentPrimaryContainer = Color(0xFFA9F7CE),
            accentInfo = SkyBlueDark,
            semanticWarning = AmberDark,
            onSemanticWarning = Color(0xFF231B00),
            semanticWarningContainer = Color(0x2EFBBF24),
            semanticDanger = Color(0xFFF87171),
            onSemanticDanger = Color(0xFF3F0D0D),
            semanticDangerContainer = Color(0x2EF87171),
            markerNeutralWhite = PyrMarkerNeutralWhiteColor,
            markerNeutralStroke = PyrMarkerNeutralStrokeColor,
            liveActive = ZtmPoznanGreenDark,
            offlineMuted = Color(0xFF8B93A1)
        )
    } else {
        PyrColorTokens(
            isDark = false,
            surfaceBase = Color(0xFFF4F7F5),
            surfaceCard = Color(0xFFFFFFFF),
            surfaceElevated = Color(0xFFFFFFFF),
            surfaceInput = Color(0xFFE8F0EC),
            borderSubtle = Color(0xFFCCDDD5),
            textPrimary = Color(0xFF101915),
            textSecondary = Color(0xFF3E5248),
            accentPrimary = ZtmPoznanGreenLight,
            onAccentPrimary = Color.White,
            accentPrimaryContainer = Color(0xFFD6F5E3),
            onAccentPrimaryContainer = Color(0xFF002B14),
            accentInfo = SkyBlueLight,
            semanticWarning = AmberLight,
            onSemanticWarning = Color.White,
            semanticWarningContainer = Color(0x22D97706),
            semanticDanger = DelayRed,
            onSemanticDanger = Color.White,
            semanticDangerContainer = Color(0x1EEF4444),
            markerNeutralWhite = PyrMarkerNeutralWhiteColor,
            markerNeutralStroke = PyrMarkerNeutralStrokeColor,
            liveActive = ZtmPoznanGreenLight,
            offlineMuted = Color(0xFF6B7280)
        )
    }
}

val LocalPyrTokens = staticCompositionLocalOf {
    pyrTokensFor(darkTheme = true, visualStyle = AppVisualStyle.ORIGINAL)
}

/**
 * Точка доступа к токенам UI Kit PyrTransit внутри любого `@Composable`.
 */
object PyrTokens {
    val current: PyrColorTokens
        @Composable
        @ReadOnlyComposable
        get() = LocalPyrTokens.current
}
