package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.adaptiveDialogContainerColor
import pl.poznan.pyrtransit.ui.components.adaptiveModalScrimColor
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

/**
 * Единая верхняя «пилюля»-хвататель (`DragHandle`) для всех Bottom Sheet и нижних карточек PyrTransit.
 */
@Composable
fun PyrDragHandle(
    modifier: Modifier = Modifier
) {
    val tokens = PyrTokens.current
    val isGlass = isLiquidGlassTheme
    val handleColor = if (isGlass) {
        LocalLiquidGlassPalette.current.specularTop.copy(alpha = if (tokens.isDark) 0.55f else 0.85f)
    } else {
        tokens.borderSubtle.copy(alpha = if (tokens.isDark) 0.95f else 0.85f)
    }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 10.dp, bottom = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(if (isGlass) 42.dp else PyrSpacing.DragHandleWidth)
                .height(PyrSpacing.DragHandleHeight)
                .clip(PyrRadius.PillShape)
                .background(handleColor)
        )
    }
}

/**
 * Стандартизированная нижняя панель `PyrBottomSheet` (`24.dp` верхние углы,
 * единый [PyrDragHandle] и адаптивный фон для всех тем оформления).
 *
 * Применяется для виртуального табло остановки, объявлений ZTM (*Komunikaty*),
 * выбора времени и навигационных шторок.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PyrBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    sheetState: SheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    containerColor: Color = adaptiveDialogContainerColor(),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = PyrTokens.current
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        modifier = modifier,
        shape = PyrRadius.BottomSheetShape,
        containerColor = containerColor,
        contentColor = tokens.textPrimary,
        scrimColor = adaptiveModalScrimColor(),
        dragHandle = { PyrDragHandle() },
        content = content
    )
}

/**
 * Стандартизированная плавающая нижняя панель-карточка `PyrSheetCard`
 * с верхней пилюлей-хватателем (`24.dp` углы, `SurfaceElevated`, `1.dp` обводка)
 * для карточки выбранного борта (`#XXXX`), карточки билетомата и деталей точки на карте.
 */
@Composable
fun PyrSheetCard(
    modifier: Modifier = Modifier,
    accentBorderColor: Color? = null,
    showDragHandle: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = PyrTokens.current
    val resolvedBorder = accentBorderColor?.copy(alpha = 0.72f) ?: tokens.borderSubtle

    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        originalShape = PyrRadius.FloatingSheetShape,
        glassShape = PyrRadius.FloatingSheetShape,
        originalColor = tokens.surfaceElevated.copy(alpha = 0.98f),
        originalShadowElevation = 10.dp,
        originalBorder = BorderStroke(PyrSpacing.BorderWidth, resolvedBorder),
        variant = GlassSurfaceVariant.ELEVATED,
        glassAccentColor = accentBorderColor
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            if (showDragHandle) {
                PyrDragHandle()
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                content = content
            )
        }
    }
}
