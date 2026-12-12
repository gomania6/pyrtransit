package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.ui.localization.LocalStrings

enum class PyrHintTone {
    Info,
    Success,
    Warning,
    Danger
}

/**
 * UI Kit Component #8a: Компактная контекстная подсказка `PyrHintBanner`.
 *
 * Применяется для буфера времени в `Bejmy`, статуса *«Brak internetu — rozkład orientacyjny»*,
 * подсказки про билетомат в салоне / ближайший билетомат и предупреждений о заторах/пересадках.
 */
@Composable
fun PyrHintBanner(
    text: String,
    modifier: Modifier = Modifier,
    title: String? = null,
    tone: PyrHintTone = PyrHintTone.Info,
    icon: ImageVector? = null,
    onClick: (() -> Unit)? = null,
    onDismiss: (() -> Unit)? = null,
    maxLines: Int = 4
) {
    val tokens = PyrTokens.current
    val s = LocalStrings.current

    val accent = when (tone) {
        PyrHintTone.Info -> tokens.accentInfo
        PyrHintTone.Success -> tokens.accentPrimary
        PyrHintTone.Warning -> tokens.semanticWarning
        PyrHintTone.Danger -> tokens.semanticDanger
    }
    val container = when (tone) {
        PyrHintTone.Info -> accent.copy(alpha = if (tokens.isDark) 0.16f else 0.11f)
        PyrHintTone.Success -> accent.copy(alpha = if (tokens.isDark) 0.15f else 0.10f)
        PyrHintTone.Warning -> tokens.semanticWarningContainer
        PyrHintTone.Danger -> tokens.semanticDangerContainer
    }
    val resolvedIcon = icon ?: when (tone) {
        PyrHintTone.Info -> Icons.Default.Info
        PyrHintTone.Success -> Icons.Default.CheckCircle
        PyrHintTone.Warning, PyrHintTone.Danger -> Icons.Default.Warning
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(PyrRadius.InputShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = PyrRadius.InputShape,
        color = container,
        border = BorderStroke(PyrSpacing.BorderWidth, accent.copy(alpha = 0.42f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = if (title != null) Alignment.Top else Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = resolvedIcon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier
                    .padding(top = if (title != null) 1.dp else 0.dp)
                    .size(16.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = text,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (title == null && onClick != null) FontWeight.Medium else FontWeight.Normal,
                    color = tokens.textPrimary,
                    maxLines = maxLines,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (onDismiss != null) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(26.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = s.close,
                        tint = tokens.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                }
            } else if (onClick != null) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

/**
 * UI Kit Component #8b: Компактная всплывающая подсказка-капсула `PyrTooltip`
 * (подсказки поверх карты и статусные пилюли).
 */
@Composable
fun PyrTooltip(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    tone: PyrHintTone? = null
) {
    val tokens = PyrTokens.current
    val accent = when (tone) {
        PyrHintTone.Info -> tokens.accentInfo
        PyrHintTone.Success -> tokens.accentPrimary
        PyrHintTone.Warning -> tokens.semanticWarning
        PyrHintTone.Danger -> tokens.semanticDanger
        null -> tokens.textSecondary
    }

    Surface(
        modifier = modifier,
        shape = PyrRadius.PillShape,
        color = tokens.surfaceElevated.copy(alpha = 0.94f),
        border = BorderStroke(PyrSpacing.BorderWidth, if (tone != null) accent.copy(alpha = 0.45f) else tokens.borderSubtle),
        shadowElevation = 4.dp
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(14.dp)
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                color = if (tone != null) accent else tokens.textSecondary,
                fontWeight = if (tone != null) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
