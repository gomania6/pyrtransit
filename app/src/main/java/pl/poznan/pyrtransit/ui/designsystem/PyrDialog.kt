package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.adaptiveDialogContainerColor

/**
 * Единое модальное окно `PyrDialog` для подтверждений и информационных сообщений
 * (GPS-проверка, пересборка кэша, лицензия, детали тарифов, завершение ведения).
 */
@Composable
fun PyrDialog(
    title: String,
    onDismissRequest: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    message: String? = null,
    dismissText: String? = null,
    onDismissAction: (() -> Unit)? = null,
    icon: ImageVector? = null,
    iconTint: Color = PyrTokens.current.accentPrimary,
    confirmVariant: PyrButtonVariant = PyrButtonVariant.Primary,
    properties: DialogProperties = DialogProperties(),
    content: (@Composable ColumnScope.() -> Unit)? = null
) {
    val tokens = PyrTokens.current

    Dialog(
        onDismissRequest = onDismissRequest,
        properties = properties
    ) {
        GlassSurface(
            modifier = modifier.fillMaxWidth(),
            originalShape = PyrRadius.DialogShape,
            glassShape = PyrRadius.DialogShape,
            originalColor = adaptiveDialogContainerColor(),
            originalBorder = BorderStroke(PyrSpacing.BorderWidth, tokens.borderSubtle),
            originalShadowElevation = 12.dp,
            variant = GlassSurfaceVariant.ELEVATED,
            glassTintOverride = adaptiveDialogContainerColor()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (icon != null) {
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = tokens.textPrimary
                    )
                }

                if (!message.isNullOrBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = tokens.textSecondary
                    )
                }

                if (content != null) {
                    content()
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!dismissText.isNullOrBlank()) {
                        PyrButton(
                            text = dismissText,
                            onClick = onDismissAction ?: onDismissRequest,
                            variant = PyrButtonVariant.Ghost,
                            compact = true
                        )
                    }
                    PyrButton(
                        text = confirmText,
                        onClick = onConfirm,
                        variant = confirmVariant,
                        compact = true
                    )
                }
            }
        }
    }
}
