package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * UI Kit Component #9a: Единый компактный спиннер `PyrLoadingIndicator`.
 */
@Composable
fun PyrLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
    strokeWidth: Dp = 2.5.dp,
    color: Color = PyrTokens.current.accentPrimary,
    label: String? = null
) {
    val tokens = PyrTokens.current
    if (label.isNullOrBlank()) {
        CircularProgressIndicator(
            modifier = modifier.size(size),
            strokeWidth = strokeWidth,
            color = color,
            trackColor = tokens.borderSubtle.copy(alpha = 0.45f),
            strokeCap = StrokeCap.Round
        )
    } else {
        Row(
            modifier = modifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(size),
                strokeWidth = strokeWidth,
                color = color,
                trackColor = tokens.borderSubtle.copy(alpha = 0.45f),
                strokeCap = StrokeCap.Round
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.textSecondary
            )
        }
    }
}

/**
 * Единый линейный прогресс-бар для загрузки офлайн-баз GTFS, PMTiles, сети продаж и словаря бортов.
 */
@Composable
fun PyrLinearProgress(
    modifier: Modifier = Modifier,
    progress: Float? = null,
    color: Color = PyrTokens.current.accentPrimary
) {
    val tokens = PyrTokens.current
    val track = tokens.borderSubtle.copy(alpha = 0.55f)
    val shapedModifier = modifier
        .fillMaxWidth()
        .height(6.dp)
        .clip(PyrRadius.PillShape)

    if (progress == null) {
        LinearProgressIndicator(
            modifier = shapedModifier,
            color = color,
            trackColor = track,
            strokeCap = StrokeCap.Round
        )
    } else {
        LinearProgressIndicator(
            progress = { progress.coerceIn(0f, 1f) },
            modifier = shapedModifier,
            color = color,
            trackColor = track,
            strokeCap = StrokeCap.Round
        )
    }
}

/**
 * UI Kit Component #9b: Мягкий шиммер-плейсхолдер `PyrSkeleton` для карточек маршрутов и списков.
 */
@Composable
fun PyrSkeleton(
    modifier: Modifier = Modifier,
    height: Dp = 16.dp,
    shape: Shape = PyrRadius.InputShape
) {
    val tokens = PyrTokens.current
    val infinite = rememberInfiniteTransition(label = "pyrSkeletonPulse")
    val alpha by infinite.animateFloat(
        initialValue = if (tokens.isDark) 0.28f else 0.45f,
        targetValue = if (tokens.isDark) 0.58f else 0.85f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pyrSkeletonAlpha"
    )
    Box(
        modifier = modifier
            .height(height)
            .clip(shape)
            .background(tokens.borderSubtle.copy(alpha = alpha))
    )
}

/**
 * Готовый скелетон-ряд карточки для экранов загрузки маршрутов / расписаний.
 */
@Composable
fun PyrCardSkeleton(
    modifier: Modifier = Modifier
) {
    PyrCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                PyrSkeleton(modifier = Modifier.size(width = 56.dp, height = 26.dp), height = 26.dp)
                PyrSkeleton(modifier = Modifier.weight(1f), height = 18.dp)
            }
            PyrSkeleton(modifier = Modifier.fillMaxWidth(0.72f), height = 13.dp)
        }
    }
}
