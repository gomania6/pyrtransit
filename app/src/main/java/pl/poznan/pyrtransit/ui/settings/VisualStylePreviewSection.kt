package pl.poznan.pyrtransit.ui.settings

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Accessible
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Traffic
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Watch
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.poznan.pyrtransit.di.appViewModel
import pl.poznan.pyrtransit.BuildConfig
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.data.notifications.BatteryOptimizationHelper
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.AppVisualStyle
import pl.poznan.pyrtransit.domain.model.CarrierGroup
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.WalkingPace
import pl.poznan.pyrtransit.domain.navigation.PowerTrackingMode
import pl.poznan.pyrtransit.domain.routing.ScheduleSlotKind
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.LiquidGlassScreenBackdrop
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.designsystem.PyrButton
import pl.poznan.pyrtransit.ui.designsystem.PyrButtonVariant
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.designsystem.PyrDialog
import pl.poznan.pyrtransit.ui.designsystem.PyrDropdownOption
import pl.poznan.pyrtransit.ui.designsystem.PyrDropdownSelector
import pl.poznan.pyrtransit.ui.designsystem.PyrSegmentOption
import pl.poznan.pyrtransit.ui.designsystem.PyrSegmentedRow
import pl.poznan.pyrtransit.domain.routing.RouteTimelineSnapshot
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.designsystem.PyrSwitchRow
import pl.poznan.pyrtransit.ui.designsystem.PyrToastBanner
import pl.poznan.pyrtransit.ui.designsystem.PyrToastMessage
import pl.poznan.pyrtransit.ui.designsystem.PyrToastTone
import pl.poznan.pyrtransit.ui.localization.devModeCacheClearedMessage
import pl.poznan.pyrtransit.ui.localization.devModeClearRouteCacheButton
import pl.poznan.pyrtransit.ui.localization.devModeCopiedToClipboard
import pl.poznan.pyrtransit.ui.localization.devModeCopyAllReportButton
import pl.poznan.pyrtransit.ui.localization.devModeCountdownMessage
import pl.poznan.pyrtransit.ui.localization.devModeEnabledMessage
import pl.poznan.pyrtransit.ui.localization.devModeGtfsLabel
import pl.poznan.pyrtransit.ui.localization.devModeNoTimelinesYet
import pl.poznan.pyrtransit.ui.localization.devModeOfflineDbSummaryTitle
import pl.poznan.pyrtransit.ui.localization.devModeRecentTimelinesTitle
import pl.poznan.pyrtransit.ui.localization.devModeSalesPointsCountLabel
import pl.poznan.pyrtransit.ui.localization.devModeSectionSubtitle
import pl.poznan.pyrtransit.ui.localization.devModeSectionTitle
import pl.poznan.pyrtransit.ui.localization.devModeStopsCountLabel
import pl.poznan.pyrtransit.ui.localization.devModeToggleLabel
import pl.poznan.pyrtransit.ui.localization.devModeVehiclesCountLabel
import pl.poznan.pyrtransit.ui.designsystem.PyrTextField
import pl.poznan.pyrtransit.ui.designsystem.PyrTokens
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.carrierGroupLabel
import pl.poznan.pyrtransit.ui.localization.excludeCarriersSubtitle
import pl.poznan.pyrtransit.ui.localization.excludeCarriersTitle
import pl.poznan.pyrtransit.ui.localization.autoUpdateWifiOnlyDesc
import pl.poznan.pyrtransit.ui.localization.autoUpdateWifiOnlyTitle
import pl.poznan.pyrtransit.ui.localization.mobileDataAutoSyncNote
import pl.poznan.pyrtransit.ui.localization.navBatteryRestrictedDesc
import pl.poznan.pyrtransit.ui.localization.navBatterySettingsTitle
import pl.poznan.pyrtransit.ui.localization.navBatteryUnrestrictedLabel
import pl.poznan.pyrtransit.ui.localization.navPowerModeSettingsDesc
import pl.poznan.pyrtransit.ui.localization.navPowerModeSettingsTitle
import pl.poznan.pyrtransit.ui.localization.navPowerModeShort
import pl.poznan.pyrtransit.ui.localization.scheduleCurrentSlotLabel
import pl.poznan.pyrtransit.ui.localization.schedulePrevSlotLabel
import pl.poznan.pyrtransit.ui.localization.scheduleSlotActiveTodayBadge
import pl.poznan.pyrtransit.ui.localization.scheduleSlotMissing
import pl.poznan.pyrtransit.ui.localization.scheduleTodayUncoveredWarning
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleLiquidGlassTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleOriginalTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleSectionTitle
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusBadge
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusDesc
import pl.poznan.pyrtransit.ui.localization.visualStyleBimbaBusTitle
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenDark
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanOnYellow
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import kotlin.math.roundToInt

@Composable
internal fun VisualStyleSelectorSection(
    selectedStyle: AppVisualStyle,
    onSelectStyle: (AppVisualStyle) -> Unit
) {
    val s = LocalStrings.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionHeader(s.visualStyleSectionTitle)
        VisualStylePreviewCard(
            style = AppVisualStyle.ORIGINAL,
            title = s.visualStyleOriginalTitle,
            badge = s.visualStyleOriginalBadge,
            description = s.visualStyleOriginalDesc,
            selected = selectedStyle == AppVisualStyle.ORIGINAL,
            onClick = { onSelectStyle(AppVisualStyle.ORIGINAL) },
            modifier = Modifier.fillMaxWidth()
        )
        VisualStylePreviewCard(
            style = AppVisualStyle.LIQUID_GLASS,
            title = s.visualStyleLiquidGlassTitle,
            badge = s.visualStyleLiquidGlassBadge,
            description = s.visualStyleLiquidGlassDesc,
            selected = selectedStyle == AppVisualStyle.LIQUID_GLASS,
            onClick = { onSelectStyle(AppVisualStyle.LIQUID_GLASS) },
            modifier = Modifier.fillMaxWidth()
        )
        VisualStylePreviewCard(
            style = AppVisualStyle.BIMBA_BUS,
            title = s.visualStyleBimbaBusTitle,
            badge = s.visualStyleBimbaBusBadge,
            description = s.visualStyleBimbaBusDesc,
            selected = selectedStyle == AppVisualStyle.BIMBA_BUS,
            onClick = { onSelectStyle(AppVisualStyle.BIMBA_BUS) },
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VisualStylePreviewCard(
    style: AppVisualStyle,
    title: String,
    badge: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isGlass = isLiquidGlassTheme
    val activeBorder = if (selected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    GlassSurface(
        onClick = onClick,
        modifier = modifier,
        originalShape = RoundedCornerShape(18.dp),
        glassShape = RoundedCornerShape(24.dp),
        originalColor = MaterialTheme.colorScheme.surface,
        originalBorder = activeBorder,
        variant = if (selected) GlassSurfaceVariant.ELEVATED else GlassSurfaceVariant.STANDARD,
        glassAccentColor = if (selected) MaterialTheme.colorScheme.primary else null,
        glassBorderWidth = if (selected) 2.dp else 1.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(108.dp)
                    .height(76.dp)
                    .clip(RoundedCornerShape(if (isGlass) 15.dp else 11.dp))
            ) {
                when (style) {
                    AppVisualStyle.ORIGINAL -> OriginalStyleMiniPreview(modifier = Modifier.fillMaxSize())
                    AppVisualStyle.LIQUID_GLASS -> LiquidGlassStyleMiniPreview(modifier = Modifier.fillMaxSize())
                    AppVisualStyle.BIMBA_BUS -> BimbaBusStyleMiniPreview(modifier = Modifier.fillMaxSize())
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FlowRow(
                        modifier = Modifier.weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.align(Alignment.CenterVertically)
                        )
                        Surface(
                            modifier = Modifier.align(Alignment.CenterVertically),
                            shape = RoundedCornerShape(50),
                            color = when {
                                style == AppVisualStyle.BIMBA_BUS && selected -> ZtmPoznanYellow
                                selected -> MaterialTheme.colorScheme.primaryContainer
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }
                        ) {
                            Text(
                                text = badge,
                                fontSize = 10.sp,
                                lineHeight = 13.sp,
                                fontWeight = FontWeight.Bold,
                                color = when {
                                    style == AppVisualStyle.BIMBA_BUS && selected -> ZtmPoznanOnYellow
                                    selected -> MaterialTheme.colorScheme.onPrimaryContainer
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (selected) {
                        Spacer(Modifier.width(6.dp))
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
                Text(
                    text = description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OriginalStyleMiniPreview(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(Color(0xFF000000))
            .border(0.7.dp, Color(0xFF232A34), RoundedCornerShape(11.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(Color(0xFF111418))
                    .border(0.6.dp, Color(0xFF242B35), RoundedCornerShape(7.dp))
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF15803D))
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = "14",
                            fontSize = 8.sp,
                            lineHeight = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                        Box(
                            modifier = Modifier
                                .width(42.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFFE2E8F0))
                        )
                        Box(
                            modifier = Modifier
                                .width(26.dp)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xFF64748B))
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(15.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0xFF111418))
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(14.dp)
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(Color(0xFF34D399))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF475569))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF475569))
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassStyleMiniPreview(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF041C16),
                        Color(0xFF0A2E2B),
                        Color(0xFF072330)
                    )
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x8834D399), Color.Transparent),
                    center = Offset(size.width * 0.22f, size.height * 0.28f),
                    radius = size.width * 0.55f
                ),
                radius = size.width * 0.55f,
                center = Offset(size.width * 0.22f, size.height * 0.28f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x7038BDF8), Color.Transparent),
                    center = Offset(size.width * 0.85f, size.height * 0.65f),
                    radius = size.width * 0.52f
                ),
                radius = size.width * 0.52f,
                center = Offset(size.width * 0.85f, size.height * 0.65f)
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(6.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xB80E2721))
                    .border(
                        BorderStroke(
                            0.9.dp,
                            Brush.linearGradient(
                                listOf(Color(0x85FFFFFF), Color(0x22A7F3D0), Color(0x6634D399))
                            )
                        ),
                        RoundedCornerShape(10.dp)
                    )
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(Color(0xFF0284C7))
                            .padding(horizontal = 4.dp, vertical = 1.5.dp)
                    ) {
                        Text(
                            text = "703",
                            fontSize = 7.5.sp,
                            lineHeight = 9.5.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                        Box(
                            modifier = Modifier
                                .width(40.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0xF0F8FAFC))
                        )
                        Box(
                            modifier = Modifier
                                .width(26.dp)
                                .height(3.5.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Color(0x99CBD5E1))
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 3.dp)
                    .height(18.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xDE0E2620))
                    .border(
                        BorderStroke(
                            0.8.dp,
                            Brush.linearGradient(listOf(Color(0x90FFFFFF), Color(0x5534D399)))
                        ),
                        RoundedCornerShape(50)
                    )
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .width(20.dp)
                        .height(11.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color(0x6634D399))
                        .border(0.6.dp, Color(0x99A7F3D0), RoundedCornerShape(50))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0x88CBD5E1))
                )
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(Color(0x88CBD5E1))
                )
            }
        }
    }
}

@Composable
private fun BimbaBusStyleMiniPreview(modifier: Modifier = Modifier) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val bg = if (isDark) Color(0xFF0B120F) else Color(0xFFF3F7F5)
    val cardBg = if (isDark) Color(0xFF141F1B) else Color(0xFFFFFFFF)
    val cardBorder = if (isDark) Color(0xFF243830) else Color(0xFFD0DFD7)
    val linePrimary = if (isDark) Color(0xFFEAF5EF) else Color(0xFF14211B)
    val lineSecondary = if (isDark) Color(0xFF7B988B) else Color(0xFF6B8076)
    val stripeGreen = if (isDark) ZtmPoznanGreenDark else ZtmPoznanGreenLight

    Box(
        modifier = modifier
            .background(bg)
            .border(0.7.dp, cardBorder, RoundedCornerShape(11.dp))
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Фирменная зелёно-жёлтая полоса Moderus Gamma / Solaris сверху
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .background(
                        Brush.horizontalGradient(
                            0.0f to stripeGreen,
                            0.64f to stripeGreen,
                            0.74f to ZtmPoznanYellow,
                            1.0f to ZtmPoznanYellow
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(7.dp))
                        .background(cardBg)
                        .border(0.6.dp, cardBorder, RoundedCornerShape(7.dp))
                        .padding(horizontal = 5.dp, vertical = 5.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ZtmPoznanGreenLight)
                                .border(0.8.dp, ZtmPoznanYellow, RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = "16",
                                fontSize = 7.5.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = Color.White
                            )
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(ZtmPoznanYellow)
                                .padding(horizontal = 4.dp, vertical = 1.5.dp)
                        ) {
                            Text(
                                text = "168",
                                fontSize = 7.5.sp,
                                lineHeight = 9.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = ZtmPoznanOnYellow
                            )
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                            Box(
                                modifier = Modifier
                                    .width(26.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(linePrimary)
                            )
                            Box(
                                modifier = Modifier
                                    .width(18.dp)
                                    .height(3.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(lineSecondary)
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .background(
                                Brush.horizontalGradient(
                                    0.0f to stripeGreen,
                                    0.65f to stripeGreen,
                                    0.75f to ZtmPoznanYellow,
                                    1.0f to ZtmPoznanYellow
                                )
                            )
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .background(cardBg)
                            .padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .width(14.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(stripeGreen)
                        )
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(ZtmPoznanYellow)
                        )
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .clip(CircleShape)
                                .background(lineSecondary)
                        )
                    }
                }
            }
        }
    }
}
