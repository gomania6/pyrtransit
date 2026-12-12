package pl.poznan.pyrtransit.ui.designsystem

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.poznan.pyrtransit.ui.localization.LocalStrings

/**
 * Единый бейдж тарифной зоны (`A`, `B`, `C`, `D`) для деталей маршрута, виртуального табло
 * и вкладки расписаний (`PyrStopBadge`).
 *
 * - `A` — строгий нейтральный бейдж (показывается при [showZoneA] = true).
 * - `B` — фирменный зелёный акцент.
 * - `C` — информационный небесный.
 * - `D` — янтарный акцент.
 */
@Composable
fun PyrStopZoneBadge(
    zoneId: String,
    modifier: Modifier = Modifier,
    showZoneA: Boolean = true,
    size: Dp = 22.dp
) {
    val zone = zoneId.trim().uppercase()
    if (zone.isEmpty()) return
    if (zone == "A" && !showZoneA) return

    val tokens = PyrTokens.current
    val (bgColor, fgColor, borderColor) = when (zone) {
        "A" -> Triple(
            tokens.surfaceInput,
            tokens.textSecondary,
            tokens.borderSubtle
        )
        "B" -> Triple(
            tokens.accentPrimary,
            tokens.onAccentPrimary,
            tokens.accentPrimary
        )
        "C" -> Triple(
            tokens.accentInfo,
            if (tokens.isDark) Color(0xFF042336) else Color.White,
            tokens.accentInfo
        )
        "D" -> Triple(
            tokens.semanticWarning,
            tokens.onSemanticWarning,
            tokens.semanticWarning
        )
        else -> Triple(
            tokens.surfaceInput,
            tokens.textPrimary,
            tokens.borderSubtle
        )
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bgColor)
            .border(1.dp, borderColor, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = zone,
            style = MaterialTheme.typography.labelSmall,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.ExtraBold,
            color = fgColor,
            maxLines = 1,
            softWrap = false
        )
    }
}

/**
 * Единый бейдж остановки по требованию (`NŻ` / `ПТ`).
 */
@Composable
fun PyrOnDemandBadge(
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val tokens = PyrTokens.current
    Surface(
        modifier = modifier.defaultMinSize(minWidth = 22.dp, minHeight = 20.dp),
        shape = PyrRadius.PillShape,
        color = tokens.surfaceInput,
        border = BorderStroke(1.dp, tokens.borderSubtle)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = s.onDemandBadge,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 9.5.sp,
                lineHeight = 11.sp,
                fontWeight = FontWeight.ExtraBold,
                color = tokens.textPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Единый набор иконок видов транспорта остановки (трамвай / автобус / поезд PKM)
 * и бейджей тарифных зон `A` / `B` / `C` / `D` (`PyrStopBadge`).
 */
@Composable
fun PyrStopBadge(
    zones: List<String> = emptyList(),
    hasTram: Boolean = false,
    hasBus: Boolean = false,
    hasRail: Boolean = false,
    isOnDemand: Boolean = false,
    showZoneA: Boolean = true,
    modifier: Modifier = Modifier
) {
    val tokens = PyrTokens.current
    val s = LocalStrings.current
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        if (hasTram) {
            Icon(
                imageVector = Icons.Rounded.Tram,
                contentDescription = s.modeTram,
                tint = tokens.accentPrimary,
                modifier = Modifier.size(16.dp)
            )
        }
        if (hasBus) {
            Icon(
                imageVector = Icons.Rounded.DirectionsBus,
                contentDescription = s.modeBus,
                tint = tokens.accentInfo,
                modifier = Modifier.size(16.dp)
            )
        }
        if (hasRail) {
            Icon(
                imageVector = Icons.Rounded.Train,
                contentDescription = s.modeRail,
                tint = tokens.semanticDanger,
                modifier = Modifier.size(16.dp)
            )
        }
        zones.distinct().forEach { zone ->
            PyrStopZoneBadge(zoneId = zone, showZoneA = showZoneA)
        }
        if (isOnDemand) {
            PyrOnDemandBadge()
        }
    }
}

/**
 * Единая строка остановки `PyrStopRow` для деталей маршрута, виртуального табло,
 * карточки борта и списков в *Rozkłady*:
 * - единый визуальный маркер остановки (белый кружок с тёмной обводкой `#0D1512`),
 * - единая типографика названия остановки,
 * - единый бейдж тарифной зоны `A / B / C / D` и иконки транспорта.
 */
@Composable
fun PyrStopRow(
    stopName: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    zones: List<String> = emptyList(),
    hasTram: Boolean = false,
    hasBus: Boolean = false,
    hasRail: Boolean = false,
    isOnDemand: Boolean = false,
    showZoneA: Boolean = true,
    showStopMarkerDot: Boolean = false,
    emphasized: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    val tokens = PyrTokens.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (onClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onClick)
                } else {
                    Modifier
                }
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (showStopMarkerDot) {
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(tokens.markerNeutralWhite)
                    .border(2.dp, tokens.markerNeutralStroke, CircleShape)
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = stopName,
                    style = if (emphasized) MaterialTheme.typography.titleSmall else MaterialTheme.typography.bodyMedium,
                    fontWeight = if (emphasized) FontWeight.Bold else FontWeight.Medium,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                PyrStopBadge(
                    zones = zones,
                    hasTram = hasTram,
                    hasBus = hasBus,
                    hasRail = hasRail,
                    isOnDemand = isOnDemand,
                    showZoneA = showZoneA
                )
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = tokens.textSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (trailingContent != null) {
            trailingContent()
        }
    }
}
