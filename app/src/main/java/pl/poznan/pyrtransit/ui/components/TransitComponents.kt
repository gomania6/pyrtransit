package pl.poznan.pyrtransit.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.designsystem.PyrHintBanner
import pl.poznan.pyrtransit.ui.designsystem.PyrHintTone
import pl.poznan.pyrtransit.ui.designsystem.PyrRadius
import pl.poznan.pyrtransit.ui.designsystem.PyrSpacing
import pl.poznan.pyrtransit.ui.designsystem.PyrTokens
import pl.poznan.pyrtransit.ui.localization.AppStrings
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.earlyDepartureBadge
import pl.poznan.pyrtransit.ui.localization.onboardTicketMachineHint
import pl.poznan.pyrtransit.ui.localization.pekaStopsCountLabel
import pl.poznan.pyrtransit.ui.localization.salesPointTicketRowLines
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

    /**
     * Разница минут между отображаемым прогнозным временем и временем по расписанию
     * (согласована с [formatClock], чтобы `10:08 -> 10:06` всегда давало `-2`, а не `-1`).
     */
    fun displayedDelayMinutes(scheduledSec: Int, predictedSec: Int): Int =
        Math.floorDiv(predictedSec, 60) - Math.floorDiv(scheduledSec, 60)

    /**
     * Округляет задержку/опережение в секундах до ближайшей минуты (`Math.round(delaySec / 60.0)`),
     * когда базовое время по расписанию недоступно.
     */
    fun roundDelayMinutes(delaySec: Int): Int =
        Math.round(delaySec / 60.0).toInt()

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
        val mins = roundDelayMinutes(delaySec)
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
            val minsUntil = pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
                .clockAlignedMinutesUntil(departureTimeSec, referenceNowSec)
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
    val progress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3000, easing = LinearEasing)
        ),
        label = "liveWaveProgress"
    )

    Canvas(modifier = modifier.size(16.dp).alpha(enterAlpha).scale(enterScale)) {
        val phase = progress
        val waveProgress = FastOutSlowInEasing.transform(phase)
        drawCircle(
            color = tint.copy(alpha = (1f - waveProgress) * 0.42f),
            radius = size.minDimension / 2f * (0.45f + 0.55f * waveProgress),
            style = Stroke(width = 1.4.dp.toPx())
        )

        // Пропорции исходной иконки Sensors в координатах 24 × 24.
        val unit = 13.dp.toPx() / 24f
        drawCircle(color = tint, radius = 2f * unit)
        val stroke = Stroke(width = 2f * unit)
        val fadeOut = ((1f - phase) / 0.18f).coerceIn(0f, 1f)
        fun drawWave(radius: Float, start: Float) {
            val alpha = ((phase - start) / 0.14f).coerceIn(0f, 1f) * fadeOut
            if (alpha == 0f) return
            val topLeft = center - Offset(radius, radius)
            val bounds = Size(radius * 2f, radius * 2f)
            drawArc(tint, -45f, 90f, false, topLeft, bounds, alpha, stroke)
            drawArc(tint, 135f, 90f, false, topLeft, bounds, alpha, stroke)
        }
        drawWave(5f * unit, start = 0.16f)
        drawWave(9f * unit, start = 0.42f)
    }
}

@Composable
fun RealtimeStatusBadge(
    status: RealtimeStatus,
    modifier: Modifier = Modifier
) {
    val tokens = PyrTokens.current
    val isLive = status is RealtimeStatus.Live
    val isConnecting = status is RealtimeStatus.Connecting
    val color = when {
        isLive -> tokens.liveActive
        isConnecting -> MaterialTheme.colorScheme.primary
        else -> tokens.offlineMuted
    }
    val text = when {
        isLive -> "Live • ZTM"
        isConnecting -> "ZTM…"
        else -> "Offline"
    }

    val dotAlpha = if (isLive || isConnecting) {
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
        shape = PyrRadius.PillShape,
        color = color.copy(alpha = 0.16f),
        border = BorderStroke(PyrSpacing.BorderWidth, color.copy(alpha = 0.35f))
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
        "${s.zonePrefix} A"
    } else if (activeTicket.zones.size == 1) {
        "${s.zonePrefix} ${activeTicket.zones.first()}"
    } else {
        "${s.zonesPrefix} ${activeTicket.zones.joinToString(" + ")}"
    }

    val tokens = PyrTokens.current
    PyrCard(
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.ConfirmationNumber,
                    contentDescription = null,
                    tint = tokens.accentPrimary,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = s.ticketRecommendationTitle,
                    fontSize = 17.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = tokens.accentPrimaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(tokens.accentPrimary)
                        )
                        Text(
                            text = zonesBadge,
                            fontSize = 12.5.sp,
                            lineHeight = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            color = tokens.onAccentPrimaryContainer
                        )
                    }
                }
            }
            if (activeTicket.hasZtmLegs) {
                Spacer(Modifier.height(14.dp))
                TariffSegmentedPill(
                    normalLabel = s.tariffNormal,
                    ulgowyLabel = s.tariffUlgowy,
                    showUlgowy = showUlgowy,
                    onSelectUlgowy = { showUlgowy = it }
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(IntrinsicSize.Max),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val isPekaWinner = activeTicket.cheapestChoice == CheapestTicketChoice.PEKA_TPORTMONETKA
                    val isTimeWinner = activeTicket.cheapestChoice == CheapestTicketChoice.TIME_TICKET

                    val pekaStopsSubtitle = if (activeTicket.pekaStopGroups.size > 1) {
                        "${activeTicket.pekaStopGroups.joinToString("+")} ${s.stopsShort}"
                    } else {
                        s.pekaStopsCountLabel(activeTicket.totalStopsPassed)
                    }
                    TicketOptionTile(
                        title = "PEKA\ntPortmonetka",
                        subtitle = pekaStopsSubtitle,
                        price = formatPlnComma(activeTicket.pekaCostPln),
                        isBest = isPekaWinner,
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
                        price = formatPlnComma(activeTicket.recommendedTimeTicketPricePln),
                        isBest = isTimeWinner,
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
                        formatPlnComma(activeTicket.recommendedTimeTicketPricePln)
                    )
                    Spacer(Modifier.height(10.dp))
                    PyrHintBanner(
                        text = localizedWarning,
                        tone = PyrHintTone.Warning,
                        icon = Icons.Default.Warning
                    )
                }
            }

            if (activeTicket.hasRailLeg) {
                Spacer(Modifier.height(10.dp))
                PyrHintBanner(
                    text = if (activeTicket.isRailWithinPoznan) {
                        s.railTicketNoticeWithinPoznan
                    } else {
                        s.railTicketNoticeOutsidePoznan
                    },
                    tone = PyrHintTone.Info,
                    icon = Icons.Rounded.Train
                )
            }

            val showStationaryBoarding = nearbySalesPoint != null && !nearbySalesPoint.isTransferStop
            val showOnboardMachine = !showStationaryBoarding && onboardTicketMachineVehicleNumber != null
            val showStationaryTransfer = !showStationaryBoarding && !showOnboardMachine && nearbySalesPoint != null

            if (showStationaryBoarding || showStationaryTransfer) {
                val hint = nearbySalesPoint!!
                val (primaryLine, detailsLine) = s.salesPointTicketRowLines(hint)
                Spacer(Modifier.height(12.dp))
                TicketSalesPointRow(
                    primaryText = primaryLine,
                    secondaryText = detailsLine?.let { "• $it" },
                    onClick = if (onNearbySalesPointClick != null) {
                        { onNearbySalesPointClick(hint) }
                    } else {
                        null
                    }
                )
            } else if (showOnboardMachine) {
                val fleetNum = onboardTicketMachineVehicleNumber!!
                Spacer(Modifier.height(12.dp))
                TicketSalesPointRow(
                    primaryText = s.onboardTicketMachineHint(fleetNum),
                    secondaryText = null,
                    onClick = null
                )
            }
        }
    }
}

@Composable
private fun TariffSegmentedPill(
    normalLabel: String,
    ulgowyLabel: String,
    showUlgowy: Boolean,
    onSelectUlgowy: (Boolean) -> Unit
) {
    val tokens = PyrTokens.current
    val haptic = LocalHapticFeedback.current
    val trackColor = if (tokens.isDark) tokens.surfaceElevated else tokens.surfaceInput
    val selectedBg = if (tokens.isDark) Color(0xFF10B981) else tokens.accentPrimary

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = PyrRadius.PillShape,
        color = trackColor
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val options = listOf(false to normalLabel, true to ulgowyLabel)
            options.forEach { (isUlgowyOption, label) ->
                val isSelected = showUlgowy == isUlgowyOption
                val pillBg by animateColorAsState(
                    targetValue = if (isSelected) selectedBg else Color.Transparent,
                    animationSpec = tween(150),
                    label = "tariffPillBg"
                )
                val pillTextColor by animateColorAsState(
                    targetValue = if (isSelected) Color.White else tokens.textSecondary,
                    animationSpec = tween(150),
                    label = "tariffPillText"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(34.dp)
                        .clip(PyrRadius.PillShape)
                        .background(pillBg)
                        .clickable {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelectUlgowy(isUlgowyOption)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                        color = pillTextColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun TicketSalesPointRow(
    primaryText: String,
    secondaryText: String?,
    onClick: (() -> Unit)?
) {
    val tokens = PyrTokens.current
    val rowShape = RoundedCornerShape(14.dp)
    val bgColor = if (tokens.isDark) tokens.surfaceElevated else tokens.surfaceInput

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(rowShape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        shape = rowShape,
        color = bgColor,
        border = BorderStroke(PyrSpacing.BorderWidth, tokens.borderSubtle.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ConfirmationNumber,
                contentDescription = null,
                tint = tokens.textSecondary,
                modifier = Modifier.size(19.dp)
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = primaryText,
                    fontSize = 13.5.sp,
                    lineHeight = 17.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (!secondaryText.isNullOrBlank()) {
                    Text(
                        text = secondaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.Normal,
                        color = tokens.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (onClick != null) {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = tokens.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

private fun formatPlnComma(amount: Double): String =
    ZtmTicketCalculator.formatPln(amount).replace('.', ',')

@Composable
private fun TicketOptionTile(
    title: String,
    subtitle: String,
    price: String,
    isBest: Boolean,
    modifier: Modifier = Modifier
) {
    val tokens = PyrTokens.current
    val bestAccent = tokens.accentPrimary
    val tileShape = RoundedCornerShape(14.dp)
    val bg = if (isBest) {
        bestAccent.copy(alpha = if (tokens.isDark) 0.14f else 0.10f)
    } else {
        if (tokens.isDark) tokens.surfaceElevated.copy(alpha = 0.65f) else tokens.surfaceInput
    }
    Surface(
        modifier = modifier,
        shape = tileShape,
        color = bg,
        border = BorderStroke(
            if (isBest) 1.25.dp else PyrSpacing.BorderWidth,
            if (isBest) bestAccent.copy(alpha = if (tokens.isDark) 0.78f else 0.65f) else tokens.borderSubtle
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text(
                    text = title,
                    fontSize = 15.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = tokens.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    fontSize = 12.5.sp,
                    lineHeight = 16.sp,
                    color = tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = price,
                    fontSize = 21.sp,
                    lineHeight = 25.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    color = if (isBest) bestAccent else tokens.textPrimary
                )
            }
        }
    }
}
