package pl.poznan.pyrtransit.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.domain.model.SalesPoint
import pl.poznan.pyrtransit.domain.sales.SalesPointFinder
import pl.poznan.pyrtransit.domain.sales.SalesPointOpenStatus
import pl.poznan.pyrtransit.ui.localization.AppStrings
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.salesPointClosedWord
import pl.poznan.pyrtransit.ui.localization.salesPointHoursSaturdayShort
import pl.poznan.pyrtransit.ui.localization.salesPointHoursSundayShort
import pl.poznan.pyrtransit.ui.localization.salesPointHoursWorkdaysShort
import pl.poznan.pyrtransit.ui.localization.salesPointOpenBadge
import pl.poznan.pyrtransit.ui.localization.salesPointPaymentLabel
import pl.poznan.pyrtransit.ui.localization.salesPointTypeLabel
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.OfflineGray
import java.time.LocalDateTime

/**
 * Компактная нижняя карточка билетомата / пункта продаж при нажатии на маркер на карте:
 * тип точки (`Biletomat` / `POK` / `BOK` / `Punkt sprzedaży`), адрес, часы работы и способы оплаты.
 */
@Composable
fun SalesPointBottomCard(
    point: SalesPoint,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accent = if (isDark) LiveGreen else Color(0xFF15803D)

    val openStatus = remember(point.id, point.workdays, point.saturday, point.sunday) {
        SalesPointFinder.evaluateOpenStatus(point, LocalDateTime.now(SalesPointFinder.WARSAW_ZONE))
    }
    val statusColor = when (openStatus) {
        SalesPointOpenStatus.Open24h, is SalesPointOpenStatus.OpenUntil -> accent
        SalesPointOpenStatus.Closed -> OfflineGray
    }
    val hoursSummary = remember(point.id, point.workdays, point.saturday, point.sunday, s.localeTag) {
        formatCompactOpeningHours(point, s)
    }
    val paymentText = remember(point.payment, s.localeTag) {
        s.salesPointPaymentLabel(point.payment, slashStyle = true)
    }

    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        originalShape = RoundedCornerShape(16.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.97f),
        originalShadowElevation = 8.dp,
        originalBorder = BorderStroke(1.dp, accent.copy(alpha = 0.65f)),
        variant = GlassSurfaceVariant.ELEVATED,
        glassAccentColor = accent
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accent),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.ConfirmationNumber,
                    contentDescription = null,
                    tint = if (accent.luminance() > 0.45f) Color(0xFF062918) else Color.White,
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = s.salesPointTypeLabel(point.type),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = statusColor.copy(alpha = if (isDark) 0.18f else 0.13f)
                    ) {
                        Text(
                            text = s.salesPointOpenBadge(openStatus),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = statusColor,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                Text(
                    text = point.title,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                if (hoursSummary.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = hoursSummary,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!paymentText.isNullOrBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreditCard,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = paymentText,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            IconButton(
                onClick = onDismiss,
                modifier = Modifier.size(28.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = s.close,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun formatCompactOpeningHours(point: SalesPoint, s: AppStrings): String {
    val wd = normalizeHoursDisplay(point.workdays, s)
    val sat = normalizeHoursDisplay(point.saturday, s)
    val sun = normalizeHoursDisplay(point.sunday, s)

    if (wd.equals("24h", ignoreCase = true) &&
        sat.equals("24h", ignoreCase = true) &&
        sun.equals("24h", ignoreCase = true)
    ) {
        return "24h"
    }

    val parts = ArrayList<String>(3)
    if (wd.isNotBlank()) parts.add("${s.salesPointHoursWorkdaysShort}: $wd")
    if (sat.isNotBlank()) parts.add("${s.salesPointHoursSaturdayShort}: $sat")
    if (sun.isNotBlank()) parts.add("${s.salesPointHoursSundayShort}: $sun")
    return parts.joinToString(" • ")
}

private fun normalizeHoursDisplay(raw: String, s: AppStrings): String {
    val trimmed = raw.trim().replace(Regex("\\s+"), " ")
    if (trimmed.isEmpty()) return ""
    val lower = trimmed.lowercase()
    return when {
        lower == "24h" || lower == "24 h" || lower == "24/7" || lower.contains("całodobow") -> "24h"
        lower == "nieczynne" || lower == "zamknięte" || lower == "zamkniete" -> s.salesPointClosedWord
        else -> trimmed
    }
}
