package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.localization.LocalStrings

/**
 * Единое поле ввода / поиска `PyrTextField`.
 *
 * Используется на главном экране (*Skąd / Dokąd*), в фильтре линий на живой карте,
 * в поиске расписаний (*Rozkłady*) и в полях настроек:
 * - скругление `12.dp` (в Liquid Glass — `16.dp`),
 * - единая высота (`46.dp` или компактная `40.dp`),
 * - анимированная фокус-рамка `1.dp` (`borderSubtle` -> `accentPrimary`),
 * - встроенная иконка лупы (или кастомный [leadingContent]) и кнопка очистки `✕`.
 */
@Composable
fun PyrTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    showSearchIcon: Boolean = true,
    leadingContent: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    showClearButton: Boolean = true,
    onClear: (() -> Unit)? = null,
    clearContentDescription: String? = null,
    elevated: Boolean = false,
    minHeight: Dp = PyrSpacing.InputHeight,
    containerColor: Color? = null,
    focusRequester: FocusRequester? = null,
    onFocusChange: ((Boolean) -> Unit)? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default
) {
    val tokens = PyrTokens.current
    val s = LocalStrings.current
    val internalFocusRequester = remember { FocusRequester() }
    val activeFocusRequester = focusRequester ?: internalFocusRequester
    var isFocused by remember { mutableStateOf(false) }

    val borderColor by animateColorAsState(
        targetValue = if (isFocused) tokens.accentPrimary else tokens.borderSubtle,
        animationSpec = tween(durationMillis = 160),
        label = "pyrTextFieldBorder"
    )
    val bgColor = containerColor ?: if (elevated) {
        tokens.surfaceElevated.copy(alpha = 0.96f)
    } else {
        tokens.surfaceInput
    }

    GlassSurface(
        onClick = { runCatching { activeFocusRequester.requestFocus() } },
        originalShape = PyrRadius.InputShape,
        glassShape = RoundedCornerShape(22.dp),
        originalColor = bgColor,
        originalBorder = BorderStroke(if (isFocused) 1.4.dp else PyrSpacing.BorderWidth, borderColor),
        originalShadowElevation = if (elevated) 6.dp else 0.dp,
        variant = if (elevated || isFocused) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.SUBTLE,
        glassAccentColor = if (isFocused) tokens.accentPrimary else null,
        glassBorderWidth = if (isFocused) 1.3.dp else 1.dp,
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (leadingContent != null) {
                leadingContent()
            } else if (showSearchIcon) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = null,
                    tint = if (isFocused) tokens.accentPrimary else tokens.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }

            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(
                        color = tokens.textPrimary,
                        fontWeight = FontWeight.Medium
                    ),
                    cursorBrush = SolidColor(tokens.accentPrimary),
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(activeFocusRequester)
                        .onFocusChanged { state ->
                            isFocused = state.isFocused
                            onFocusChange?.invoke(state.isFocused)
                        }
                )
            }

            if (showClearButton && value.isNotEmpty()) {
                IconButton(
                    onClick = { onClear?.invoke() ?: onValueChange("") },
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = clearContentDescription ?: s.clear,
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            if (trailingContent != null) {
                trailingContent()
            }
        }
    }
}
