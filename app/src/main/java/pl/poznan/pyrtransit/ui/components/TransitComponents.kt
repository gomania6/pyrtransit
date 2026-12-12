package pl.poznan.pyrtransit.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.automirrored.filled.DirectionsRun
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorGroup
import androidx.compose.ui.graphics.vector.VectorNode
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.CatchabilityInfo
import pl.poznan.pyrtransit.domain.model.CatchabilityStatus
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.TicketRecommendation
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.sales.JourneySalesPointHint
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.ui.localization.AppStrings
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.earlyDepartureBadge
import pl.poznan.pyrtransit.ui.localization.onboardTicketMachineHint
import pl.poznan.pyrtransit.ui.localization.salesPointCompactTicketLine
import pl.poznan.pyrtransit.ui.theme.AmberDark
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.NightBusOnWhite
import pl.poznan.pyrtransit.ui.theme.NightBusWhite
import pl.poznan.pyrtransit.ui.theme.OfflineGray
import pl.poznan.pyrtransit.ui.theme.ZtmBusColor
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanBusBlueLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.ZtmTramColor
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme
import java.util.Locale

object TimeFormatUtils {
    fun formatClock(secondsOfDay: Int): String {
        val normalized = ((secondsOfDay % 86400) + 86400) % 86400
        val hours = normalized / 3600
        val minutes = (normalized % 3600) / 60
        return String.format(Locale.US, "%02d:%02d", hours, minutes)
    }

    fun formatDuration(totalMinutes: Int, strings: AppStrings): String {
        val mins = totalMinutes.coerceAtLeast(1)
        return if (mins >= 60) {
            val h = mins / 60
            val m = mins % 60
            if (m == 0) "$h ${strings.hourShort}" else "$h ${strings.hourShort} $m ${strings.minShort}"
        } else {
            "$mins ${strings.minShort}"
        }
    }

    fun formatDelayBadge(delaySec: Int, strings: AppStrings? = null): String? {
        val mins = delaySec / 60
        return when {
            mins >= 1 -> strings?.delayLate(mins) ?: "+$mins мин опоздание"
            mins <= -1 -> strings?.delayEarly(mins) ?: "$mins мин раньше"
            else -> null
        }
    }

    /**
     * Форматирует время отправления относительно [referenceNowSec]:
     * - Если уже отъехал:
     *   - <= 60 мин назад -> «X мин назад»
     *   - > 60 мин назад -> точное время отъезда «HH:mm»
     * - Если предстоит:
     *   - 0 мин -> «сейчас»
     *   - 1..60 мин -> «через X мин»
     *   - > 60 мин -> точное время отъезда «HH:mm» (а не «через X мин»)
     */
    fun formatRelativeDeparture(
        departureTimeSec: Int,
        referenceNowSec: Int,
        strings: AppStrings
    ): String {
        val deltaSec = departureTimeSec - referenceNowSec
        return if (deltaSec < 0) {
            val minsAgo = ((-deltaSec) + 30) / 60
            when {
                minsAgo > 60 -> formatClock(departureTimeSec)
                else -> strings.departedMinutesAgo(minsAgo.coerceAtLeast(1))
            }
        } else {
            val minsUntil = pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver.roundMinutesFromDeltaSec(deltaSec)
            when {
                minsUntil > 60 -> formatClock(departureTimeSec)
                minsUntil == 0 -> strings.departingNow
                else -> strings.inMinutes(minsUntil)
            }
        }
    }
}

@Composable
fun earlyWarningAccentColor(): Color {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDark) AmberDark else Color(0xFFB45309)
}

/**
 * Предупреждающий янтарный/оранжевый бейдж опережения расписания (`-X min (przed czasem)`),
 * используемый в виртуальном табло остановки, списке маршрутов, деталях поездки и режиме «Еду».
 */
@Composable
fun EarlyDepartureBadge(
    earlyMinutes: Int,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fgColor = earlyWarningAccentColor()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(6.dp),
        color = DelayAmber.copy(alpha = if (isDark) 0.20f else 0.14f),
        border = BorderStroke(0.8.dp, DelayAmber.copy(alpha = 0.62f))
    ) {
        Text(
            text = s.earlyDepartureBadge(earlyMinutes),
            fontSize = if (compact) 9.5.sp else 10.5.sp,
            lineHeight = if (compact) 12.sp else 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = fgColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(
                horizontal = if (compact) 5.dp else 6.dp,
                vertical = if (compact) 1.dp else 2.dp
            )
        )
    }
}

/**
 * Анимированный индикатор живого сигнала транспорта:
 * плавно появляется при получении GTFS-RT и мягко пульсирует радиоволной.
 * Красный при опоздании, янтарный при опережении графика (`przed czasem`), зелёный по расписанию.
 */
@Composable
fun AnimatedLiveSignal(
    isDelayed: Boolean,
    isEarly: Boolean = false,
    modifier: Modifier = Modifier
) {
    val tint = when {
        isDelayed -> DelayRed
        isEarly -> DelayAmber
        else -> LiveGreen
    }
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }

    val enterAlpha by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing),
        label = "liveSignalEnterAlpha"
    )
    val enterScale by animateFloatAsState(
        targetValue = if (appeared) 1f else 0.55f,
        animationSpec = tween(durationMillis = 380, easing = FastOutSlowInEasing),
        label = "liveSignalEnterScale"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "liveSignalPulse")
    val iconPulse by infiniteTransition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "liveIconPulse"
    )
    val waveProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "liveWaveProgress"
    )

    Box(
        modifier = modifier
            .size(16.dp)
            .alpha(enterAlpha)
            .scale(enterScale),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(16.dp)) {
            val radius = (size.minDimension / 2f) * (0.45f + 0.55f * waveProgress)
            drawCircle(
                color = tint.copy(alpha = (1f - waveProgress) * 0.42f),
                radius = radius,
                style = Stroke(width = 1.4.dp.toPx())
            )
        }
        Icon(
            imageVector = Icons.Default.Sensors,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .size(13.dp)
                .scale(iconPulse)
        )
    }
}

@Composable
fun RealtimeStatusBadge(
    status: RealtimeStatus,
    modifier: Modifier = Modifier
) {
    val isLive = status is RealtimeStatus.Live
    val color = if (isLive) LiveGreen else OfflineGray
    val text = if (isLive) "Live • ZTM" else "Offline"

    val dotAlpha = if (isLive) {
        val infinite = rememberInfiniteTransition(label = "statusDotPulse")
        val a by infinite.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "dotAlpha"
        )
        a
    } else {
        1f
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = color.copy(alpha = 0.16f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(dotAlpha)
                    .clip(CircleShape)
                    .background(color)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = color
            )
        }
    }
}

/**
 * Возвращает единый залитый скруглённый глиф транспорта (автобус / трамвай / поезд),
 * используемый одновременно в кружках бокового таймлайна, бейджах и растровых маркерах MapLibre.
 */
fun transitVehicleVectorIcon(
    isTram: Boolean,
    isRail: Boolean = false
): ImageVector = when {
    isRail -> Icons.Rounded.Train
    isTram -> Icons.Rounded.Tram
    else -> Icons.Rounded.DirectionsBus
}

/**
 * Растеризует векторный глиф [ImageVector] (`Icons.Rounded.DirectionsBus` / `Tram` / `Train`)
 * напрямую на Android [android.graphics.Canvas], гарантируя 100% визуальное совпадение
 * между маркерами на карте MapLibre и кружками бокового таймлайна.
 */
fun drawTransitVectorIconOnCanvas(
    canvas: android.graphics.Canvas,
    isTram: Boolean,
    isRail: Boolean = false,
    left: Float,
    top: Float,
    sizePx: Float,
    tintColor: Int
) {
    val vector = transitVehicleVectorIcon(isTram = isTram, isRail = isRail)
    if (vector.viewportWidth <= 0f || vector.viewportHeight <= 0f) return
    val scaleX = sizePx / vector.viewportWidth
    val scaleY = sizePx / vector.viewportHeight
    val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = tintColor
        style = android.graphics.Paint.Style.FILL
    }
    canvas.save()
    canvas.translate(left, top)
    canvas.scale(scaleX, scaleY)

    fun drawNode(node: VectorNode) {
        when (node) {
            is VectorPath -> {
                val androidPath = node.pathData.toPath().asAndroidPath()
                androidPath.fillType = if (node.pathFillType == PathFillType.EvenOdd) {
                    android.graphics.Path.FillType.EVEN_ODD
                } else {
                    android.graphics.Path.FillType.WINDING
                }
                canvas.drawPath(androidPath, fillPaint)
            }
            is VectorGroup -> {
                for (i in 0 until node.size) {
                    drawNode(node[i])
                }
            }
        }
    }

    drawNode(vector.root)
    canvas.restore()
}

@Composable
fun LineBadge(
    shortName: String,
    isTram: Boolean,
    colorHex: String? = null,
    textColorHex: String? = null,
    isRail: Boolean = false,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val isZtm = isZtmPoznanTheme
    val isNightBus = TransportMode.isNightLine(shortName)
    val parsedColor = if (isNightBus) {
        NightBusWhite
    } else {
        colorHex?.takeIf { it.isNotBlank() }?.let { hex ->
            runCatching {
                val clean = hex.trim().removePrefix("#")
                Color(android.graphics.Color.parseColor("#$clean"))
            }.getOrNull()
        }
    }
    val bgColor = parsedColor ?: when {
        isRail -> Color(0xFFD32F2F)
        isTram -> if (isZtm) ZtmPoznanGreenLight else ZtmTramColor
        else -> if (isZtm) ZtmPoznanBusBlueLight else ZtmBusColor
    }
    val bgLuminance = bgColor.luminance()
    val isLightBg = bgLuminance > 0.55f

    val parsedTextColor = if (isNightBus) {
        NightBusOnWhite
    } else {
        textColorHex?.takeIf { it.isNotBlank() }?.let { hex ->
            runCatching {
                val clean = hex.trim().removePrefix("#")
                Color(android.graphics.Color.parseColor("#$clean"))
            }.getOrNull()
        }
    }
    val fgColor = if (parsedTextColor != null && kotlin.math.abs(parsedTextColor.luminance() - bgLuminance) > 0.25f) {
        parsedTextColor
    } else if (isLightBg) {
        NightBusOnWhite
    } else {
        Color.White
    }
    val badgeBorder = when {
        isZtm && isTram && !isNightBus -> BorderStroke(1.2.dp, ZtmPoznanYellow)
        isZtm && isNightBus -> BorderStroke(1.2.dp, ZtmPoznanYellow)
        isLightBg -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        else -> null
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = bgColor,
        border = badgeBorder
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = transitVehicleVectorIcon(isTram = isTram, isRail = isRail),
                contentDescription = when {
                    isRail -> s.modeRail
                    isTram -> s.modeTram
                    else -> s.modeBus
                },
                tint = fgColor,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = shortName,
                fontSize = 14.5.sp,
                lineHeight = 18.sp,
                fontWeight = FontWeight.Bold,
                color = fgColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun CatchabilityBadge(
    info: CatchabilityInfo,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val okColor = if (isDark) Color(0xFF34D399) else Color(0xFF15803D)
    val warnColor = if (isDark) Color(0xFFFBBF24) else DelayAmber
    val errColor = if (isDark) Color(0xFFF87171) else Color(0xFFDC2626)
    val (color, icon, label) = when (info.status) {
        CatchabilityStatus.COMFORTABLE -> Triple(
            okColor,
            Icons.AutoMirrored.Filled.DirectionsWalk,
            s.catchComfortable(info.walkTimeSeconds / 60, info.marginSeconds / 60)
        )
        CatchabilityStatus.HURRY -> Triple(
            warnColor,
            Icons.AutoMirrored.Filled.DirectionsRun,
            s.catchHurry((info.walkTimeSeconds + 30) / 60, info.secondsUntilDeparture / 60)
        )
        CatchabilityStatus.TOO_TIGHT -> Triple(
            errColor,
            Icons.Default.Warning,
            s.catchTooTight(info.walkDistanceMeters)
        )
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = color.copy(alpha = 0.12f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = color,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = color
            )
        }
    }
}

@Composable
fun TicketRecommendationCard(
    ticket: TicketRecommendation,
    nearbySalesPoint: JourneySalesPointHint? = null,
    onNearbySalesPointClick: ((JourneySalesPointHint) -> Unit)? = null,
    onboardTicketMachineVehicleNumber: Int? = null,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    var showUlgowy by remember(ticket.isUlgowy) { mutableStateOf(ticket.isUlgowy) }
    val activeTicket = remember(ticket, showUlgowy) {
        if (showUlgowy == ticket.isUlgowy) {
            ticket
        } else {
            ZtmTicketCalculator.calculate(
                pureTransitMinutes = ticket.pureDurationMinutes,
                delayMinutes = ticket.delayMinutes,
                totalStopsPassed = ticket.totalStopsPassed,
                zones = ticket.zones.toSet(),
                isUlgowy = showUlgowy,
                pekaStopGroups = ticket.pekaStopGroups,
                hasNonZtmPksLeg = ticket.hasNonZtmPksLeg,
                hasRailLeg = ticket.hasRailLeg,
                hasZtmLegs = ticket.hasZtmLegs,
                isRailWithinPoznan = ticket.isRailWithinPoznan,
                splitTimeTicketOptions = ticket.splitTimeTickets
            )
        }
    }

    val zonesBadge = if (activeTicket.zones.isEmpty()) {
        "${s.zonePrefix}: A"
    } else if (activeTicket.zones.size == 1) {
        "${s.zonePrefix}: ${activeTicket.zones.first()}"
    } else {
        "${s.zonesPrefix}: ${activeTicket.zones.joinToString(" + ")}"
    }

    GlassSurface(
        modifier = modifier.fillMaxWidth(),
        originalShape = RoundedCornerShape(12.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        variant = GlassSurfaceVariant.SUBTLE
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ConfirmationNumber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = s.ticketRecommendationTitle,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
            if (activeTicket.hasZtmLegs) {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        onClick = { showUlgowy = !showUlgowy },
                        shape = RoundedCornerShape(6.dp),
                        color = if (showUlgowy) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        }
                    ) {
                        Text(
                            text = if (showUlgowy) s.tariffUlgowy else s.tariffNormal,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            color = if (showUlgowy) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = zonesBadge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val isPekaWinner = activeTicket.cheapestChoice == CheapestTicketChoice.PEKA_TPORTMONETKA
                    val isTimeWinner = activeTicket.cheapestChoice == CheapestTicketChoice.TIME_TICKET

                    val pekaStopsLabel = if (activeTicket.pekaStopGroups.size > 1) {
                        activeTicket.pekaStopGroups.joinToString("+")
                    } else {
                        activeTicket.totalStopsPassed.toString()
                    }
                    TicketOptionTile(
                        title = "PEKA tPortmonetka",
                        subtitle = "$pekaStopsLabel ${s.stopsShort}",
                        price = ZtmTicketCalculator.formatPln(activeTicket.pekaCostPln),
                        isBest = isPekaWinner,
                        bestBadge = s.cheaperBadge,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )

                    val timeTicketTitle = if (activeTicket.usesSplitTimeTickets) {
                        val split = activeTicket.splitTimeTickets
                        val allSame = split.all { it.id == split.first().id }
                        if (allSame) {
                            val dur = s.ticketDurationLabel(split.first().id, split.first().maxMinutes)
                            "${split.size} × ${s.timeTicketLabel(dur)}"
                        } else {
                            val joined = split.joinToString(" + ") { opt ->
                                s.ticketDurationLabel(opt.id, opt.maxMinutes)
                            }
                            s.timeTicketLabel(joined)
                        }
                    } else {
                        val localizedTicketDuration = s.ticketDurationLabel(
                            activeTicket.recommendedTimeTicket.id,
                            activeTicket.recommendedTimeTicket.maxMinutes
                        )
                        s.timeTicketLabel(localizedTicketDuration)
                    }
                    TicketOptionTile(
                        title = timeTicketTitle,
                        subtitle = s.estimateMinutes(activeTicket.totalEstimatedMinutes),
                        price = ZtmTicketCalculator.formatPln(activeTicket.recommendedTimeTicketPricePln),
                        isBest = isTimeWinner,
                        bestBadge = s.cheaperBadge,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    )
                }

                if (activeTicket.tightFitWarning != null) {
                    val pureTicket = pl.poznan.pyrtransit.config.ZtmTariffConfig.TIME_TICKETS
                        .firstOrNull { activeTicket.pureDurationMinutes <= it.maxMinutes }
                        ?: pl.poznan.pyrtransit.config.ZtmTariffConfig.TIME_TICKETS.last()
                    val localizedWarning = s.tightFitWarningText(
                        activeTicket.pureDurationMinutes,
                        activeTicket.delayMinutes,
                        activeTicket.bufferMinutes,
                        activeTicket.totalEstimatedMinutes,
                        s.ticketDurationLabel(pureTicket.id, pureTicket.maxMinutes),
                        s.ticketDurationLabel(
                            activeTicket.recommendedTimeTicket.id,
                            activeTicket.recommendedTimeTicket.maxMinutes
                        ),
                        ZtmTicketCalculator.formatPln(activeTicket.recommendedTimeTicketPricePln)
                    )
                    Spacer(Modifier.height(8.dp))
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = DelayAmber.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(8.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = DelayAmber,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = localizedWarning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            if (activeTicket.hasRailLeg) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Train,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (activeTicket.isRailWithinPoznan) {
                                s.railTicketNoticeWithinPoznan
                            } else {
                                s.railTicketNoticeOutsidePoznan
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            val showStationaryBoarding = nearbySalesPoint != null && !nearbySalesPoint.isTransferStop
            val showOnboardMachine = !showStationaryBoarding && onboardTicketMachineVehicleNumber != null
            val showStationaryTransfer = !showStationaryBoarding && !showOnboardMachine && nearbySalesPoint != null

            if (showStationaryBoarding || showStationaryTransfer) {
                val hint = nearbySalesPoint!!
                val isDarkCard = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val ticketAccent = if (isDarkCard) LiveGreen else MaterialTheme.colorScheme.primary
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ticketAccent.copy(alpha = if (isDarkCard) 0.14f else 0.10f),
                    border = BorderStroke(0.75.dp, ticketAccent.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = onNearbySalesPointClick != null) {
                            onNearbySalesPointClick?.invoke(hint)
                        }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ConfirmationNumber,
                            contentDescription = null,
                            tint = ticketAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = s.salesPointCompactTicketLine(hint),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        if (onNearbySalesPointClick != null) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = ticketAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            } else if (showOnboardMachine) {
                val fleetNum = onboardTicketMachineVehicleNumber!!
                val isDarkCard = MaterialTheme.colorScheme.background.luminance() < 0.5f
                val ticketAccent = if (isDarkCard) LiveGreen else MaterialTheme.colorScheme.primary
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = ticketAccent.copy(alpha = if (isDarkCard) 0.14f else 0.10f),
                    border = BorderStroke(0.75.dp, ticketAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ConfirmationNumber,
                            contentDescription = null,
                            tint = ticketAccent,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = s.onboardTicketMachineHint(fleetNum),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TicketOptionTile(
    title: String,
    subtitle: String,
    price: String,
    isBest: Boolean,
    bestBadge: String,
    modifier: Modifier = Modifier
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bestAccent = if (isDark) LiveGreen else MaterialTheme.colorScheme.primary
    val bg = if (isBest) {
        bestAccent.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = bg
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                if (isBest) {
                    Text(
                        text = bestBadge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = bestAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = price,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                color = if (isBest) bestAccent else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
