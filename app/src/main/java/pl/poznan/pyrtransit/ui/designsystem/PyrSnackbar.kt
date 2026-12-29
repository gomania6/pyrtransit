package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import kotlinx.coroutines.delay
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.localization.LocalStrings

enum class PyrToastTone {
    Success,
    Info,
    Warning,
    Error
}

@Immutable
data class PyrToastMessage(
    val text: String,
    val tone: PyrToastTone = PyrToastTone.Success,
    val id: Long = System.nanoTime()
)

/**
 * Единый плавающий тост-баннер `PyrToastBanner` внизу экрана
 * с отступом над Bottom Sheet / плавающей навигацией для подтверждения действий
 * (*«Skopiowano linię»*, *«Zaktualizowano rozkład»*, ошибки сети).
 */
@Composable
fun PyrToastBanner(
    message: PyrToastMessage?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    bottomOffset: Dp = 16.dp,
    autoDismissMillis: Long = 2_600L
) {
    LaunchedEffect(message?.id) {
        if (message != null && autoDismissMillis > 0L) {
            delay(autoDismissMillis)
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = message != null,
        enter = slideInVertically(tween(220, easing = FastOutSlowInEasing)) { it / 2 } + fadeIn(tween(180)),
        exit = slideOutVertically(tween(180, easing = FastOutSlowInEasing)) { it / 2 } + fadeOut(tween(150)),
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, bottom = bottomOffset)
    ) {
        val active = message ?: return@AnimatedVisibility
        PyrSnackbarCard(
            text = active.text,
            tone = active.tone,
            onDismiss = onDismiss
        )
    }
}

/**
 * Обёртка `PyrSnackbarHost` для стандартного Material3 [SnackbarHostState]
 * в едином стиле PyrTransit.
 */
@Composable
fun PyrSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
    bottomOffset: Dp = 16.dp
) {
    SnackbarHost(
        hostState = hostState,
        modifier = modifier.padding(start = 16.dp, end = 16.dp, bottom = bottomOffset)
    ) { data ->
        PyrSnackbarCard(
            text = data.visuals.message,
            tone = PyrToastTone.Info,
            onDismiss = { data.dismiss() }
        )
    }
}

@Composable
private fun PyrSnackbarCard(
    text: String,
    tone: PyrToastTone,
    onDismiss: () -> Unit
) {
    val tokens = PyrTokens.current
    val s = LocalStrings.current
    val accent = when (tone) {
        PyrToastTone.Success -> tokens.accentPrimary
        PyrToastTone.Info -> tokens.accentInfo
        PyrToastTone.Warning -> tokens.semanticWarning
        PyrToastTone.Error -> tokens.semanticDanger
    }
    val icon = when (tone) {
        PyrToastTone.Success -> Icons.Default.CheckCircle
        PyrToastTone.Info -> Icons.Default.Info
        PyrToastTone.Warning, PyrToastTone.Error -> Icons.Default.ErrorOutline
    }

    GlassSurface(
        modifier = Modifier.fillMaxWidth(),
        originalShape = PyrRadius.CardShape,
        glassShape = RoundedCornerShape(22.dp),
        originalColor = tokens.surfaceElevated.copy(alpha = 0.98f),
        originalBorder = BorderStroke(PyrSpacing.BorderWidth, accent.copy(alpha = 0.55f)),
        originalShadowElevation = 8.dp,
        variant = GlassSurfaceVariant.ELEVATED,
        glassAccentColor = accent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                color = tokens.textPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = s.close,
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}
