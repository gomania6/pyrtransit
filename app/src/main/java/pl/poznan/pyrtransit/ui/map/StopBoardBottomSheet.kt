package pl.poznan.pyrtransit.ui.map

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.domain.routing.StopBoardDeparture
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoard
import pl.poznan.pyrtransit.domain.routing.StopVirtualBoardBuilder
import pl.poznan.pyrtransit.ui.components.AnimatedLiveSignal
import pl.poznan.pyrtransit.ui.components.EarlyDepartureBadge
import pl.poznan.pyrtransit.ui.components.LineBadge
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.components.earlyWarningAccentColor
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.stopBoardAllLinesChip
import pl.poznan.pyrtransit.ui.localization.stopBoardLocateVehicleHint
import pl.poznan.pyrtransit.ui.localization.stopBoardNoDepartures
import pl.poznan.pyrtransit.ui.localization.stopBoardOnDemandBadge
import pl.poznan.pyrtransit.ui.localization.stopBoardScheduledLabel
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import java.time.LocalTime
import java.time.ZoneId

private val ZoneAGrayCircle = Color(0xFF6B7280)
private val ZoneOtherGreenCircle = Color(0xFF15803D)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StopBoardBottomSheet(
    board: StopVirtualBoard,
    selectedLineFilter: String?,
    isRefreshing: Boolean = false,
    onDismiss: () -> Unit,
    onRefreshSilent: () -> Unit,
    onForceRefresh: () -> Unit = onRefreshSilent,
    onSelectLineFilter: (String?) -> Unit,
    onLocateVehicle: ((String) -> Unit)? = null
) {
    val s = LocalStrings.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = false)

    // Живой пересчёт обратного отсчёта и отсечение ушедших (> 30 с назад) относительно System.currentTimeMillis();
    // при возврате экрана в STARTED мгновенно запрашиваем обновление табло.
    val lifecycleOwner = LocalLifecycleOwner.current
    var liveNowEpochMs by remember(board.stopId, board.generatedAtEpochMs) {
        mutableLongStateOf(System.currentTimeMillis())
    }
    var liveNowSec by remember(board.stopId, board.generatedAtEpochMs) {
        mutableIntStateOf(LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay())
    }
    LaunchedEffect(lifecycleOwner, board.stopId) {
        val warsaw = ZoneId.of("Europe/Warsaw")
        var firstStart = true
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (!firstStart) {
                onRefreshSilent()
            }
            firstStart = false
            while (true) {
                liveNowEpochMs = System.currentTimeMillis()
                liveNowSec = LocalTime.now(warsaw).toSecondOfDay()
                delay(1_000L)
            }
        }
    }

    val filteredDepartures = remember(board.departures, selectedLineFilter, liveNowEpochMs) {
        StopVirtualBoardBuilder.filterActiveDepartures(
            departures = board.departures,
            nowEpochMs = liveNowEpochMs,
            lineFilter = selectedLineFilter
        )
    }

    val displayZones = remember(board.zones, board.zoneId) {
        board.zones.ifEmpty { listOf(board.zoneId.ifBlank { "A" }) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 12.dp)
        ) {
            // 1. Чистая шапка: название остановки, иконки транспорта и кружок зоны (A — серый, B/C/D — зелёный)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = board.stopName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    if (board.hasTram) {
                        Icon(
                            imageVector = Icons.Rounded.Tram,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (board.hasBus) {
                        Icon(
                            imageVector = Icons.Rounded.DirectionsBus,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    if (board.hasRail) {
                        Icon(
                            imageVector = Icons.Rounded.Train,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    displayZones.forEach { zone ->
                        ZoneCircleBadge(zone = zone)
                    }
                    IconButton(
                        onClick = onForceRefresh,
                        enabled = !isRefreshing,
                        modifier = Modifier.size(32.dp)
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = s.refresh,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }
            }

            // 2. Горизонтальная лента линий остановки с быстрым фильтром
            if (board.routes.isNotEmpty()) {
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp, bottom = 6.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    item(key = "all_lines_chip") {
                        FilterChip(
                            selected = selectedLineFilter == null,
                            onClick = { onSelectLineFilter(null) },
                            label = { Text(s.stopBoardAllLinesChip, fontWeight = FontWeight.SemiBold) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                    items(
                        items = board.routes,
                        key = { "${it.routeShortName}_${it.routeType}" }
                    ) { route ->
                        val isSelected = selectedLineFilter.equals(route.routeShortName, ignoreCase = true)
                        Surface(
                            onClick = { onSelectLineFilter(route.routeShortName) },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                            },
                            border = if (isSelected) {
                                BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                            } else {
                                null
                            }
                        ) {
                            Box(modifier = Modifier.padding(2.dp)) {
                                LineBadge(
                                    shortName = route.routeShortName,
                                    isTram = route.isTram,
                                    colorHex = route.routeColorHex,
                                    isRail = route.isRail
                                )
                            }
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            // 3. Виртуальное табло отправлений со всех платформ остановки
            if (filteredDepartures.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .padding(horizontal = 24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = s.stopBoardNoDepartures,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 160.dp, max = 440.dp),
                    contentPadding = PaddingValues(vertical = 4.dp)
                ) {
                    items(
                        items = filteredDepartures,
                        key = { "${it.tripId}_${it.stopId}_${it.scheduledDepartureSec}" }
                    ) { dep ->
                        VirtualBoardDepartureRow(
                            dep = dep,
                            nowEpochMs = liveNowEpochMs,
                            nowTimeSec = liveNowSec,
                            onLocateVehicle = if (onLocateVehicle != null) {
                                dep.matchedVehicleId?.let { vid ->
                                    { onLocateVehicle(vid) }
                                }
                            } else {
                                null
                            }
                        )
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ZoneCircleBadge(zone: String) {
    val cleanZone = zone.trim().uppercase().ifEmpty { "A" }
    val bgColor = if (cleanZone == "A") ZoneAGrayCircle else ZoneOtherGreenCircle
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(CircleShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = cleanZone,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.ExtraBold,
            color = Color.White,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VirtualBoardDepartureRow(
    dep: StopBoardDeparture,
    nowEpochMs: Long,
    nowTimeSec: Int,
    onLocateVehicle: (() -> Unit)?
) {
    val s = LocalStrings.current
    val deltaSec = if (dep.effectiveDepartureEpochMs > 0L) {
        ((dep.effectiveDepartureEpochMs - nowEpochMs) / 1_000L).toInt()
    } else {
        dep.predictedDepartureSec - nowTimeSec
    }
    val minsUntil = DepartureStatusResolver.roundMinutesFromDeltaSec(deltaSec)
    val delayMin = dep.delaySeconds / 60
    val isDelayed = dep.delaySeconds >= 60
    val isEarly = dep.delaySeconds <= -60
    val earlyAccent = earlyWarningAccentColor()

    val countdownText = when {
        deltaSec <= 59 -> "< 1 ${s.minShort}"
        minsUntil <= 60 -> "$minsUntil ${s.minShort}"
        else -> TimeFormatUtils.formatClock(dep.predictedDepartureSec)
    }
    val countdownColor = when {
        dep.hasRealtimeSignal && isDelayed -> DelayRed
        dep.hasRealtimeSignal && isEarly -> earlyAccent
        dep.hasRealtimeSignal -> LiveGreen
        deltaSec <= 59 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (onLocateVehicle != null) {
                    Modifier.clickable(onClick = onLocateVehicle)
                } else {
                    Modifier
                }
            )
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LineBadge(
            shortName = dep.routeShortName,
            isTram = dep.isTram,
            colorHex = dep.routeColorHex,
            isRail = dep.isRail
        )

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = dep.headsign.ifBlank { dep.routeShortName },
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (isDelayed) {
                    Text(
                        text = TimeFormatUtils.formatClock(dep.scheduledDepartureSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = TextDecoration.LineThrough,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    Text(
                        text = TimeFormatUtils.formatClock(dep.predictedDepartureSec),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = DelayRed,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    Text(
                        text = "+$delayMin ${s.minShort}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = DelayRed,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                } else if (isEarly) {
                    Text(
                        text = TimeFormatUtils.formatClock(dep.scheduledDepartureSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textDecoration = TextDecoration.LineThrough,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    Text(
                        text = TimeFormatUtils.formatClock(dep.predictedDepartureSec),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = earlyAccent,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    EarlyDepartureBadge(
                        earlyMinutes = -delayMin,
                        compact = true,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                } else {
                    Text(
                        text = TimeFormatUtils.formatClock(dep.scheduledDepartureSec),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    if (!dep.hasRealtimeSignal) {
                        Text(
                            text = "• ${s.stopBoardScheduledLabel}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                    }
                }

                if (dep.isOnDemand) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterVertically)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 5.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = s.stopBoardOnDemandBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.End,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (dep.hasRealtimeSignal) {
                    AnimatedLiveSignal(isDelayed = isDelayed, isEarly = isEarly)
                }
                Text(
                    text = countdownText,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.ExtraBold,
                    color = countdownColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
            if (onLocateVehicle != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = s.stopBoardLocateVehicleHint,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = s.stopBoardLocateVehicleHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
            }
        }
    }
}
