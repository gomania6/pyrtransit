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
import org.koin.androidx.compose.koinViewModel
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

private enum class SettingsSubpage {
    ROOT,
    FAVORITE_TRANSFERS,
    NOTIFICATIONS,
    MAP_AND_LOCATION,
    DATA_AND_SCHEDULE,
    APPEARANCE,
    ABOUT,
    OPEN_SOURCE_LICENSES,
    DEVELOPER
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSyncAndMap: () -> Unit,
    showBackButton: Boolean = true,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val settings by viewModel.appSettings.collectAsStateWithLifecycle()
    val storage by viewModel.storageStatus.collectAsStateWithLifecycle()
    val recentTimelines by viewModel.recentTimelines.collectAsStateWithLifecycle()
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    var currentSubpage by rememberSaveable { mutableStateOf(SettingsSubpage.ROOT) }
    var toastMessage by remember { mutableStateOf<PyrToastMessage?>(null) }

    BackHandler(enabled = currentSubpage != SettingsSubpage.ROOT) {
        currentSubpage = if (currentSubpage == SettingsSubpage.OPEN_SOURCE_LICENSES) {
            SettingsSubpage.ABOUT
        } else {
            SettingsSubpage.ROOT
        }
    }

    val topBarTitle = when (currentSubpage) {
        SettingsSubpage.ROOT -> s.settingsTitle
        SettingsSubpage.FAVORITE_TRANSFERS -> s.favoriteTransfersTitle
        SettingsSubpage.NOTIFICATIONS -> s.settingsNotificationsCategoryTitle
        SettingsSubpage.MAP_AND_LOCATION -> s.settingsMapLocationCategoryTitle
        SettingsSubpage.DATA_AND_SCHEDULE -> s.settingsDataScheduleCategoryTitle
        SettingsSubpage.APPEARANCE -> s.appearanceSection
        SettingsSubpage.ABOUT -> s.aboutSectionTitle
        SettingsSubpage.OPEN_SOURCE_LICENSES -> s.openSourceLicensesTitle
        SettingsSubpage.DEVELOPER -> s.devModeSectionTitle()
    }

    val showNavBack = showBackButton || currentSubpage != SettingsSubpage.ROOT
    val isGlass = isLiquidGlassTheme

    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassScreenBackdrop()

        Scaffold(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                GlassTopBarSurface(
                    originalColor = MaterialTheme.colorScheme.surface
                ) {
                    TopAppBar(
                        colors = if (isGlass) {
                            TopAppBarDefaults.topAppBarColors(
                                containerColor = Color.Transparent,
                                titleContentColor = MaterialTheme.colorScheme.onSurface,
                                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                                actionIconContentColor = MaterialTheme.colorScheme.onSurface
                            )
                        } else {
                            TopAppBarDefaults.topAppBarColors()
                        },
                        navigationIcon = {
                            if (showNavBack) {
                                IconButton(
                                    onClick = {
                                        if (currentSubpage == SettingsSubpage.OPEN_SOURCE_LICENSES) {
                                            currentSubpage = SettingsSubpage.ABOUT
                                        } else if (currentSubpage != SettingsSubpage.ROOT) {
                                            currentSubpage = SettingsSubpage.ROOT
                                        } else {
                                            onBack()
                                        }
                                    }
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                                }
                            }
                        },
                        title = {
                            Text(
                                text = topBarTitle,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    )
                }
            }
        ) { padding ->
        AnimatedContent(
            targetState = currentSubpage,
            transitionSpec = {
                if (targetState != SettingsSubpage.ROOT && initialState == SettingsSubpage.ROOT) {
                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 3 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 5 } + fadeOut(tween(140)))
                } else {
                    (slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { -it / 3 } + fadeIn(tween(180))) togetherWith
                        (slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 4 } + fadeOut(tween(140)))
                }
            },
            label = "settingsSubpageTransition",
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) { page ->
            when (page) {
                SettingsSubpage.ROOT -> SettingsRootContent(
                    settings = settings,
                    viewModel = viewModel,
                    onOpenSubpage = { currentSubpage = it }
                )

                SettingsSubpage.FAVORITE_TRANSFERS -> FavoriteTransfersSubpage()

                SettingsSubpage.NOTIFICATIONS -> NotificationsSubpage(
                    settings = settings,
                    viewModel = viewModel
                )

                SettingsSubpage.MAP_AND_LOCATION -> MapAndLocationSubpage(
                    settings = settings,
                    storage = storage,
                    viewModel = viewModel,
                    onOpenSyncAndMap = onOpenSyncAndMap
                )

                SettingsSubpage.DATA_AND_SCHEDULE -> DataAndScheduleSubpage(
                    settings = settings,
                    storage = storage,
                    viewModel = viewModel,
                    onOpenSyncAndMap = onOpenSyncAndMap
                )

                SettingsSubpage.APPEARANCE -> AppearanceSubpage(
                    settings = settings,
                    viewModel = viewModel
                )

                SettingsSubpage.ABOUT -> AboutSubpage(
                    storage = storage,
                    isDeveloperModeEnabled = settings.isDeveloperModeEnabled,
                    onEnableDeveloperMode = {
                        viewModel.setDeveloperModeEnabled(true)
                        toastMessage = PyrToastMessage(
                            text = s.devModeEnabledMessage(),
                            tone = PyrToastTone.Success
                        )
                    },
                    onOpenThirdPartyLicenses = {
                        currentSubpage = SettingsSubpage.OPEN_SOURCE_LICENSES
                    },
                    onShowToast = { msg, tone ->
                        toastMessage = PyrToastMessage(text = msg, tone = tone)
                    }
                )

                SettingsSubpage.OPEN_SOURCE_LICENSES -> OpenSourceLicensesSubpage()

                SettingsSubpage.DEVELOPER -> DeveloperSubpage(
                    storage = storage,
                    recentTimelines = recentTimelines,
                    isDeveloperModeEnabled = settings.isDeveloperModeEnabled,
                    onSetDeveloperModeEnabled = { enabled ->
                        viewModel.setDeveloperModeEnabled(enabled)
                        if (!enabled) {
                            currentSubpage = SettingsSubpage.ROOT
                        }
                    },
                    onClearRouteCache = {
                        viewModel.clearSessionRouteCache()
                        toastMessage = PyrToastMessage(
                            text = s.devModeCacheClearedMessage(),
                            tone = PyrToastTone.Success
                        )
                    },
                    onShowToast = { msg, tone ->
                        toastMessage = PyrToastMessage(text = msg, tone = tone)
                    }
                )
            }
        }
        }
        PyrToastBanner(
            message = toastMessage,
            onDismiss = { toastMessage = null },
            bottomOffset = 16.dp + floatingBottom,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsRootContent(
    settings: AppSettings,
    viewModel: SettingsViewModel,
    onOpenSubpage: (SettingsSubpage) -> Unit
) {
    val trip = settings.tripSettings
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    var excludeLineInput by remember { mutableStateOf("") }
    var preferredLineInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = 16.dp + floatingBottom
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // === Стиль оформления: Оригинальная / Жидкое стекло / Bimba & Bus ===
        item(key = "visual_style_selector") {
            VisualStyleSelectorSection(
                selectedStyle = settings.visualStyle,
                onSelectStyle = viewModel::setVisualStyle
            )
        }

        // === Верхний уровень: Настройки поездок и маршрутов ===
        item(key = "trip_settings_card") {
            SectionHeader(s.tripSettingsSection)
            Spacer(Modifier.height(8.dp))
            GlassSurface(
                originalShape = RoundedCornerShape(16.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Льготный билет / тариф PEKA (Ulgowy 50%)
                    SettingsSwitchRow(
                        title = s.ulgowyTicketTitle,
                        subtitle = s.ulgowyTicketDesc,
                        checked = trip.isUlgowyTicket,
                        onCheckedChange = viewModel::setUlgowyTicket
                    )

                    HorizontalDivider()

                    // Приоритет маршрута: Удобно / Лучшее / Быстрое
                    Text(
                        text = s.routeTypeLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        RoutePreference.entries.forEach { pref ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { viewModel.setRoutePreference(pref) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = trip.routePreference == pref,
                                    onClick = { viewModel.setRoutePreference(pref) }
                                )
                                Spacer(Modifier.width(6.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = s.routePreferenceName(pref),
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = s.routePreferenceDesc(pref),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    // Приоритет пересадок: избегать пересадок + минимальное время пересадки
                    SettingsSwitchRow(
                        title = s.avoidTransfers,
                        subtitle = s.avoidTransfersDesc,
                        checked = trip.avoidTransfers,
                        onCheckedChange = viewModel::setAvoidTransfers
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s.minTransferTimeLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = s.minTransferValue(trip.minTransferMinutes),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Slider(
                        value = trip.minTransferMinutes.toFloat(),
                        onValueChange = { viewModel.setMinTransferMinutes(it.roundToInt()) },
                        valueRange = 0f..15f,
                        steps = 14
                    )

                    SettingsSwitchRow(
                        title = s.allowRiskyTransfersTitle,
                        subtitle = s.allowRiskyTransfersDesc,
                        checked = trip.allowRiskyTransfers,
                        onCheckedChange = viewModel::setAllowRiskyTransfers
                    )

                    SettingsSwitchRow(
                        title = s.considerRushHourTrafficTitle,
                        subtitle = s.considerRushHourTrafficDesc,
                        checked = trip.considerRushHourTraffic,
                        onCheckedChange = viewModel::setConsiderRushHourTraffic,
                        leadingIcon = {
                            Icon(Icons.Default.Traffic, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    HorizontalDivider()

                    // Скорость (темп) и радиус пеших подходов (`PyrSegmentedRow`)
                    Text(
                        text = s.walkingPaceLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    PyrSegmentedRow(
                        options = WalkingPace.entries.map { pace ->
                            val label = when (pace) {
                                WalkingPace.SLOW -> s.paceSlow
                                WalkingPace.NORMAL -> s.paceNormal
                                WalkingPace.FAST -> s.paceFast
                            }
                            PyrSegmentOption(pace, label)
                        },
                        selected = trip.walkingPace,
                        onSelect = viewModel::setWalkingPace,
                        equalWidth = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = s.maxWalkDistanceLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(8.dp))
                        val approxMeters = kotlin.math.round(
                            trip.maxAccessWalkMinutes * 60.0 * pl.poznan.pyrtransit.config.RoutingConfig.ACCESS_WALK_REF_SPEED_MPS
                        ).toInt()
                        Text(
                            text = "${trip.maxAccessWalkMinutes} ${s.minShort} (~$approxMeters ${s.metersShort})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    PyrSegmentedRow(
                        options = listOf(
                            pl.poznan.pyrtransit.config.RoutingConfig.ACCESS_WALK_LIMIT_5_MIN,
                            pl.poznan.pyrtransit.config.RoutingConfig.ACCESS_WALK_LIMIT_10_MIN,
                            pl.poznan.pyrtransit.config.RoutingConfig.ACCESS_WALK_LIMIT_15_MIN
                        ).map { limitMin ->
                            PyrSegmentOption(limitMin, "$limitMin ${s.minShort}")
                        },
                        selected = trip.maxAccessWalkMinutes,
                        onSelect = viewModel::setMaxAccessWalkMinutes,
                        equalWidth = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()

                    // Виды транспорта, зоны и фильтры линий
                    Text(
                        text = s.transportModesLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            TransportMode.TRAM,
                            TransportMode.BUS,
                            TransportMode.NIGHT,
                            TransportMode.RAIL
                        ).forEach { mode ->
                            val isSelected = mode in trip.enabledTransportModes &&
                                !(mode == TransportMode.BUS && trip.excludeBuses)
                            FilterChip(
                                selected = isSelected,
                                onClick = { viewModel.toggleTransportMode(mode) },
                                label = { Text(s.transportModeName(mode)) }
                            )
                        }
                    }

                    SettingsSwitchRow(
                        title = s.excludeBuses,
                        subtitle = s.excludeBusesDesc,
                        checked = trip.excludeBuses,
                        onCheckedChange = viewModel::setExcludeBuses,
                        leadingIcon = {
                            Icon(Icons.Default.DirectionsBus, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    SettingsSwitchRow(
                        title = s.lowFloorOnly,
                        subtitle = s.lowFloorOnlyDesc,
                        checked = trip.lowFloorOnly,
                        onCheckedChange = viewModel::setLowFloorOnly,
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.Accessible, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    Text(
                        text = s.excludeZonesLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf("A", "B", "C", "D").forEach { zone ->
                            FilterChip(
                                selected = zone in trip.excludedZones,
                                onClick = { viewModel.toggleExcludedZone(zone) },
                                label = { Text("${s.zonePrefix} $zone") }
                            )
                        }
                    }

                    Text(
                        text = s.excludeCarriersTitle(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = s.excludeCarriersSubtitle(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        CarrierGroup.entries.forEach { group ->
                            val isBlocked = group.key in trip.excludedAgencies
                            FilterChip(
                                selected = isBlocked,
                                onClick = { viewModel.toggleExcludedAgency(group.key) },
                                leadingIcon = if (isBlocked) {
                                    {
                                        Icon(
                                            imageVector = Icons.Default.Close,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                } else {
                                    null
                                },
                                label = { Text(s.carrierGroupLabel(group)) }
                            )
                        }
                    }

                    LineChipEditor(
                        title = s.excludeLinesLabel,
                        placeholder = s.linesInputHint,
                        addLabel = s.addAction,
                        value = excludeLineInput,
                        onValueChange = { excludeLineInput = it },
                        lines = trip.excludedLines.sorted(),
                        onAdd = {
                            if (excludeLineInput.isNotBlank()) {
                                excludeLineInput.split(",", " ", ";")
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .forEach { viewModel.addExcludedLine(it) }
                                excludeLineInput = ""
                            }
                        },
                        onRemove = viewModel::removeExcludedLine
                    )

                    LineChipEditor(
                        title = s.preferredLinesLabel,
                        placeholder = s.linesInputHint,
                        addLabel = s.addAction,
                        value = preferredLineInput,
                        onValueChange = { preferredLineInput = it },
                        lines = trip.preferredLines.sorted(),
                        onAdd = {
                            if (preferredLineInput.isNotBlank()) {
                                preferredLineInput.split(",", " ", ";")
                                    .map { it.trim() }
                                    .filter { it.isNotEmpty() }
                                    .forEach { viewModel.addPreferredLine(it) }
                                preferredLineInput = ""
                            }
                        },
                        onRemove = viewModel::removePreferredLine
                    )

                    OutlinedButton(
                        onClick = viewModel::resetTripSettings,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s.resetTripSettings)
                    }
                }
            }
        }

        // === Любимые пересадки ===
        item(key = "favorite_transfers_card") {
            val activeCount = trip.customTransfers.count { it.isEnabled }
            SettingsCategoryCard(
                icon = Icons.AutoMirrored.Filled.CompareArrows,
                title = s.favoriteTransfersTitle,
                subtitle = s.favoriteTransfersCategoryDesc(activeCount),
                badgeText = activeCount.toString(),
                onClick = { onOpenSubpage(SettingsSubpage.FAVORITE_TRANSFERS) }
            )
        }

        // === Категории-переходы во вложенные подэкраны ===
        item(key = "categories_header") {
            SectionHeader(s.settingsMoreCategoriesHeader)
        }

        item(key = "categories_list") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SettingsCategoryCard(
                    icon = Icons.Default.NotificationsActive,
                    title = s.settingsNotificationsCategoryTitle,
                    subtitle = s.settingsNotificationsCategoryDesc,
                    onClick = { onOpenSubpage(SettingsSubpage.NOTIFICATIONS) }
                )
                SettingsCategoryCard(
                    icon = Icons.Default.Map,
                    title = s.settingsMapLocationCategoryTitle,
                    subtitle = s.settingsMapLocationCategoryDesc,
                    onClick = { onOpenSubpage(SettingsSubpage.MAP_AND_LOCATION) }
                )
                SettingsCategoryCard(
                    icon = Icons.Default.Storage,
                    title = s.settingsDataScheduleCategoryTitle,
                    subtitle = s.settingsDataScheduleCategoryDesc,
                    onClick = { onOpenSubpage(SettingsSubpage.DATA_AND_SCHEDULE) }
                )
                SettingsCategoryCard(
                    icon = Icons.Default.Palette,
                    title = s.appearanceSection,
                    subtitle = s.settingsAppearanceCategoryDesc,
                    onClick = { onOpenSubpage(SettingsSubpage.APPEARANCE) }
                )
                SettingsCategoryCard(
                    icon = Icons.Default.Info,
                    title = s.aboutSectionTitle,
                    subtitle = s.settingsAboutCategoryDesc,
                    onClick = { onOpenSubpage(SettingsSubpage.ABOUT) }
                )
                if (settings.isDeveloperModeEnabled) {
                    SettingsCategoryCard(
                        icon = Icons.Default.BugReport,
                        title = s.devModeSectionTitle(),
                        subtitle = s.devModeSectionSubtitle(),
                        onClick = { onOpenSubpage(SettingsSubpage.DEVELOPER) }
                    )
                }
            }
        }
    }
}

@Composable
private fun VisualStyleSelectorSection(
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

@Composable
private fun SettingsCategoryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String? = null,
    onClick: () -> Unit
) {
    GlassSurface(
        onClick = onClick,
        originalShape = RoundedCornerShape(16.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surface,
        originalBorder = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(21.dp)
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!badgeText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                }
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NotificationsSubpage(
    settings: AppSettings,
    viewModel: SettingsViewModel
) {
    val s = LocalStrings.current
    val tripNotif = settings.tripNotifications
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + floatingBottom),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            GlassSurface(
                originalShape = RoundedCornerShape(16.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    SettingsSwitchRow(
                        title = s.tripExitAlertsTitle,
                        subtitle = s.tripExitAlertsDesc,
                        checked = tripNotif.exitAlertsEnabled,
                        onCheckedChange = viewModel::setTripExitAlertsEnabled,
                        leadingIcon = {
                            Icon(
                                Icons.Default.NotificationsActive,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )

                    HorizontalDivider()

                    SettingsSwitchRow(
                        title = s.tripExitVibrationTitle,
                        subtitle = s.tripExitVibrationDesc,
                        checked = tripNotif.vibrationEnabled,
                        onCheckedChange = viewModel::setTripExitVibrationEnabled,
                        leadingIcon = {
                            Icon(
                                Icons.Default.Vibration,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )

                    HorizontalDivider()

                    SettingsSwitchRow(
                        title = s.tripSmartwatchMirrorTitle,
                        subtitle = s.tripSmartwatchMirrorDesc,
                        checked = tripNotif.mirrorToSmartwatch,
                        onCheckedChange = viewModel::setTripMirrorToSmartwatch,
                        leadingIcon = {
                            Icon(
                                Icons.Default.Watch,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    )

                    HorizontalDivider()

                    Text(
                        text = s.tripAlertTimingLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = tripNotif.alertStopsBefore == 1,
                            onClick = { viewModel.setTripAlertStopsBefore(1) },
                            label = { Text(s.tripAlertOneStop) }
                        )
                        FilterChip(
                            selected = tripNotif.alertStopsBefore == 2,
                            onClick = { viewModel.setTripAlertStopsBefore(2) },
                            label = { Text(s.tripAlertTwoStops) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MapAndLocationSubpage(
    settings: AppSettings,
    storage: StorageStatusInfo,
    viewModel: SettingsViewModel,
    onOpenSyncAndMap: () -> Unit
) {
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + floatingBottom),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            GlassSurface(
                originalShape = RoundedCornerShape(16.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Ограничение FPS карты
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Speed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = s.mapFpsLimitLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = settings.mapMaxFps <= 30,
                            onClick = { viewModel.setMapMaxFps(30) },
                            label = { Text(s.mapFpsOption30) }
                        )
                        FilterChip(
                            selected = settings.mapMaxFps > 30,
                            onClick = { viewModel.setMapMaxFps(60) },
                            label = { Text(s.mapFpsOption60) }
                        )
                    }

                    HorizontalDivider()

                    // Поведение GPS
                    SettingsSwitchRow(
                        title = s.gpsHighAccuracyTitle,
                        subtitle = s.gpsHighAccuracyDesc,
                        checked = settings.highAccuracyGps,
                        onCheckedChange = viewModel::setHighAccuracyGps,
                        leadingIcon = {
                            Icon(Icons.Default.GpsFixed, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    HorizontalDivider()

                    // Профиль энергопотребления режима «Еду» (Виртуальный пассажир)
                    val context = LocalContext.current
                    val lifecycleOwner = LocalLifecycleOwner.current
                    var ignoringBatteryOpt by remember {
                        mutableStateOf(BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context))
                    }
                    DisposableEffect(lifecycleOwner, context) {
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                ignoringBatteryOpt = BatteryOptimizationHelper.isIgnoringBatteryOptimizations(context)
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = s.navPowerModeSettingsTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = s.navPowerModeSettingsDesc(settings.powerTrackingMode),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            FilterChip(
                                selected = settings.powerTrackingMode == PowerTrackingMode.ECO,
                                onClick = { viewModel.setPowerTrackingMode(PowerTrackingMode.ECO) },
                                label = { Text(s.navPowerModeShort(PowerTrackingMode.ECO)) }
                            )
                            FilterChip(
                                selected = settings.powerTrackingMode == PowerTrackingMode.BALANCED,
                                onClick = { viewModel.setPowerTrackingMode(PowerTrackingMode.BALANCED) },
                                label = { Text(s.navPowerModeShort(PowerTrackingMode.BALANCED)) }
                            )
                            FilterChip(
                                selected = settings.powerTrackingMode == PowerTrackingMode.PRECISE,
                                onClick = { viewModel.setPowerTrackingMode(PowerTrackingMode.PRECISE) },
                                label = { Text(s.navPowerModeShort(PowerTrackingMode.PRECISE)) }
                            )
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable {
                                    BatteryOptimizationHelper.openBatteryOptimizationSettings(context)
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BatteryChargingFull,
                                contentDescription = null,
                                tint = if (ignoringBatteryOpt) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = s.navBatterySettingsTitle,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = if (ignoringBatteryOpt) {
                                        s.navBatteryUnrestrictedLabel
                                    } else {
                                        s.navBatteryRestrictedDesc(BatteryOptimizationHelper.firmwareHintName())
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider()

                    // Ориентиры и университеты на оффлайн-карте
                    SettingsSwitchRow(
                        title = s.showMapLandmarksTitle,
                        subtitle = s.showMapLandmarksDesc,
                        checked = settings.showMapLandmarks,
                        onCheckedChange = viewModel::setShowMapLandmarks,
                        leadingIcon = {
                            Icon(Icons.Default.Place, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    HorizontalDivider()

                    // Интервал обновления живых данных GTFS-RT
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Sensors, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = s.liveRefreshIntervalLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(15, 20, 30, 60, 0).forEach { sec ->
                            FilterChip(
                                selected = settings.realtimePollIntervalSec == sec,
                                onClick = { viewModel.setRealtimePollIntervalSec(sec) },
                                label = {
                                    Text(if (sec == 0) s.liveRefreshOff else "$sec ${s.secShort}")
                                }
                            )
                        }
                    }

                    HorizontalDivider()

                    // Актуальность офлайн-карты и ручное обновление
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = s.mapUpdatedDateLabel(storage.mapUpdatedDate.ifBlank { "—" }),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = storage.mapSizeMb?.let { s.mapInfoLoaded(it) } ?: s.mapInfoNotDownloaded,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (settings.autoUpdateWifiOnly) s.wifiOnlyAutoSyncNote else s.mobileDataAutoSyncNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onOpenSyncAndMap,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s.updateMapNowAction)
                    }
                }
            }
        }
    }
}

@Composable
private fun DataAndScheduleSubpage(
    settings: AppSettings,
    storage: StorageStatusInfo,
    viewModel: SettingsViewModel,
    onOpenSyncAndMap: () -> Unit
) {
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + floatingBottom),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            GlassSurface(
                originalShape = RoundedCornerShape(16.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Дата последнего обновления GTFS и статус оффлайн-карты
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Default.Storage, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = s.aboutScheduleUpdatedLabel(storage.buildDate, storage.feedVersion),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = s.scheduleInfoSummary(storage.stopsCount, storage.tripsCount, storage.buildDate),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            ScheduleSlotStatusRow(
                                label = s.scheduleCurrentSlotLabel,
                                dateRange = storage.currentSlotDateRange ?: s.scheduleSlotMissing,
                                isActiveToday = storage.activeSlotForToday == ScheduleSlotKind.CURRENT,
                                activeBadgeText = s.scheduleSlotActiveTodayBadge
                            )
                            ScheduleSlotStatusRow(
                                label = s.schedulePrevSlotLabel,
                                dateRange = storage.prevSlotDateRange ?: s.scheduleSlotMissing,
                                isActiveToday = storage.activeSlotForToday == ScheduleSlotKind.PREVIOUS,
                                activeBadgeText = s.scheduleSlotActiveTodayBadge
                            )
                            if (storage.hasAnyHybridSlot && storage.activeSlotForToday == null) {
                                Text(
                                    text = s.scheduleTodayUncoveredWarning,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = s.mapUpdatedDateLabel(storage.mapUpdatedDate.ifBlank { "—" }),
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = storage.mapSizeMb?.let { s.mapInfoLoaded(it) } ?: s.mapInfoNotDownloaded,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = s.storageUsageSummary(storage.scheduleSizeMb, storage.cacheSizeMb, storage.totalStorageMb),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (settings.autoUpdateWifiOnly) s.wifiOnlyAutoSyncNote else s.mobileDataAutoSyncNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (storage.cacheRebuiltNotice) {
                                Text(
                                    text = s.graphCacheRebuilt,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    HorizontalDivider()

                    // Автообновление расписания при запуске
                    SettingsSwitchRow(
                        title = s.autoUpdateScheduleTitle,
                        subtitle = s.autoUpdateScheduleDesc,
                        checked = settings.autoUpdateSchedule,
                        onCheckedChange = viewModel::setAutoUpdateSchedule
                    )

                    // Автообновление только по Wi-Fi (выключение разрешает мобильные данные)
                    SettingsSwitchRow(
                        title = s.autoUpdateWifiOnlyTitle,
                        subtitle = s.autoUpdateWifiOnlyDesc,
                        checked = settings.autoUpdateWifiOnly,
                        onCheckedChange = viewModel::setAutoUpdateWifiOnly,
                        leadingIcon = {
                            Icon(Icons.Default.Wifi, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    HorizontalDivider()

                    // Принудительная проверка обновлений (открывает экран синхронизации и карты)
                    PyrButton(
                        text = s.forceCheckUpdatesAction,
                        leadingIcon = Icons.Default.CloudSync,
                        variant = PyrButtonVariant.Primary,
                        onClick = onOpenSyncAndMap,
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Очистка и пересборка кэша RAPTOR
                    var confirmRebuildCache by remember { mutableStateOf(false) }
                    PyrButton(
                        text = s.rebuildGraphCacheAction,
                        leadingIcon = Icons.Default.RestartAlt,
                        variant = PyrButtonVariant.Secondary,
                        loading = storage.isRebuildingCache,
                        enabled = !storage.isRebuildingCache,
                        onClick = { confirmRebuildCache = true },
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (confirmRebuildCache) {
                        PyrDialog(
                            title = s.rebuildGraphCacheAction,
                            message = s.settingsDataScheduleCategoryDesc,
                            icon = Icons.Default.RestartAlt,
                            confirmText = s.rebuildGraphCacheAction,
                            dismissText = s.cancelLabel,
                            onDismissRequest = { confirmRebuildCache = false },
                            onConfirm = {
                                confirmRebuildCache = false
                                viewModel.rebuildGraphCache()
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearanceSubpage(
    settings: AppSettings,
    viewModel: SettingsViewModel
) {
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + floatingBottom),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            VisualStyleSelectorSection(
                selectedStyle = settings.visualStyle,
                onSelectStyle = viewModel::setVisualStyle
            )
        }
        item {
            PyrCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = PyrTokens.current.accentPrimary)
                        Text(
                            text = s.languageLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = PyrTokens.current.textPrimary
                        )
                    }
                    PyrDropdownSelector(
                        selectedLabel = s.languageName(settings.language),
                        options = AppLanguage.entries.map { lang ->
                            PyrDropdownOption(value = lang, label = s.languageName(lang))
                        },
                        selected = settings.language,
                        onSelect = viewModel::setLanguage,
                        leadingIcon = Icons.Default.Language
                    )

                    HorizontalDivider(color = PyrTokens.current.borderSubtle)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.DarkMode, contentDescription = null, tint = PyrTokens.current.accentPrimary)
                        Text(
                            text = s.themeLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = PyrTokens.current.textPrimary
                        )
                    }
                    PyrDropdownSelector(
                        selectedLabel = s.themeName(settings.themeMode),
                        options = ThemeMode.entries.map { mode ->
                            PyrDropdownOption(value = mode, label = s.themeName(mode))
                        },
                        selected = settings.themeMode,
                        onSelect = viewModel::setThemeMode,
                        leadingIcon = Icons.Default.DarkMode
                    )
                }
            }
        }
    }
}

@Composable
private fun AboutSubpage(
    storage: StorageStatusInfo,
    isDeveloperModeEnabled: Boolean,
    onEnableDeveloperMode: () -> Unit,
    onOpenThirdPartyLicenses: () -> Unit,
    onShowToast: (String, PyrToastTone) -> Unit
) {
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    var versionTapCount by remember { mutableStateOf(0) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + floatingBottom),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            GlassSurface(
                originalShape = RoundedCornerShape(16.dp),
                glassShape = RoundedCornerShape(24.dp),
                originalColor = MaterialTheme.colorScheme.surface
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
                            contentDescription = "PyrTransit",
                            modifier = Modifier.size(44.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "PyrTransit",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = s.aboutVersionLabel(BuildConfig.VERSION_NAME),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable {
                                        if (isDeveloperModeEnabled) {
                                            onShowToast(s.devModeEnabledMessage(), PyrToastTone.Info)
                                            return@clickable
                                        }
                                        val next = versionTapCount + 1
                                        if (next >= 7) {
                                            versionTapCount = 0
                                            onEnableDeveloperMode()
                                        } else {
                                            versionTapCount = next
                                            if (next >= 4) {
                                                onShowToast(
                                                    s.devModeCountdownMessage(7 - next),
                                                    PyrToastTone.Info
                                                )
                                            }
                                        }
                                    }
                                    .padding(vertical = 2.dp, horizontal = 2.dp)
                            )
                        }
                    }

                    Text(
                        text = s.aboutScheduleUpdatedLabel(storage.buildDate, storage.feedVersion),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = s.aboutDataAttribution,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    storage.railSource?.let { rail ->
                        val received = when (s.localeTag) {
                            "ru" -> "Получено"
                            "uk" -> "Отримано"
                            "pl" -> "Pobrano"
                            "de" -> "Abgerufen"
                            else -> "Retrieved"
                        }
                        val details = listOfNotNull(
                            rail.publisher, rail.url, rail.feedVersion?.let { "GTFS · $it" },
                            rail.retrievedAt?.let { "$received · $it" }
                        )
                        if (details.isNotEmpty()) Text(
                            text = details.joinToString("\n"),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    androidx.compose.material3.TextButton(onClick = {
                        runCatching { uriHandler.openUri("https://www.openstreetmap.org/copyright") }
                    }) { Text("© OpenStreetMap contributors · ODbL 1.0") }
                    HorizontalDivider()

                    Text(
                        text = s.aboutDisclaimer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            SettingsCategoryCard(
                icon = Icons.Default.Lock,
                title = s.privacyPolicyTitle,
                subtitle = s.privacyPolicySubtitle,
                onClick = {
                    runCatching {
                        uriHandler.openUri(pl.poznan.pyrtransit.config.AppConfig.PRIVACY_POLICY_URL)
                    }
                }
            )
        }

        item {
            SettingsCategoryCard(
                icon = Icons.Default.Info,
                title = s.openSourceLicensesTitle,
                subtitle = s.openSourceLicensesSubtitle,
                onClick = onOpenThirdPartyLicenses
            )
        }
    }
}

@Composable
private fun DeveloperSubpage(
    storage: StorageStatusInfo,
    recentTimelines: List<RouteTimelineSnapshot>,
    isDeveloperModeEnabled: Boolean,
    onSetDeveloperModeEnabled: (Boolean) -> Unit,
    onClearRouteCache: () -> Unit,
    onShowToast: (String, PyrToastTone) -> Unit
) {
    val s = LocalStrings.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current
    val clipboardManager = LocalClipboardManager.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = 16.dp + floatingBottom
        ),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            PyrCard {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PyrSwitchRow(
                        title = s.devModeToggleLabel(),
                        subtitle = s.devModeSectionSubtitle(),
                        checked = isDeveloperModeEnabled,
                        onCheckedChange = onSetDeveloperModeEnabled
                    )
                    HorizontalDivider()
                    PyrButton(
                        text = s.devModeClearRouteCacheButton(),
                        onClick = onClearRouteCache,
                        variant = PyrButtonVariant.Secondary,
                        leadingIcon = Icons.Default.DeleteSweep,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        item {
            PyrCard {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = s.devModeOfflineDbSummaryTitle(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = s.devModeGtfsLabel(storage.buildDate, storage.feedVersion),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                    Text(
                        text = s.devModeStopsCountLabel(storage.stopsCount),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                    Text(
                        text = s.devModeVehiclesCountLabel(storage.vehicleDictionaryCount),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                    Text(
                        text = s.devModeSalesPointsCountLabel(storage.salesPointsCount),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace)
                    )
                }
            }
        }

        item {
            PyrCard {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = s.devModeRecentTimelinesTitle(),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        if (recentTimelines.isNotEmpty()) {
                            PyrButton(
                                text = s.devModeCopyAllReportButton(),
                                onClick = {
                                    val fullText = buildString {
                                        appendLine("=== PyrTransit Developer Report ===")
                                        appendLine("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                                        appendLine(s.devModeGtfsLabel(storage.buildDate, storage.feedVersion))
                                        appendLine(s.devModeStopsCountLabel(storage.stopsCount))
                                        appendLine(s.devModeVehiclesCountLabel(storage.vehicleDictionaryCount))
                                        appendLine(s.devModeSalesPointsCountLabel(storage.salesPointsCount))
                                        appendLine()
                                        for (snap in recentTimelines) {
                                            appendLine(snap.fullReport)
                                            appendLine()
                                        }
                                    }
                                    clipboardManager.setText(AnnotatedString(fullText))
                                    onShowToast(s.devModeCopiedToClipboard(), PyrToastTone.Success)
                                },
                                variant = PyrButtonVariant.Ghost,
                                leadingIcon = Icons.Default.ContentCopy,
                                compact = true,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    if (recentTimelines.isEmpty()) {
                        Text(
                            text = s.devModeNoTimelinesYet(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        recentTimelines.forEachIndexed { idx, snap ->
                            if (idx > 0) HorizontalDivider()
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "#${snap.requestId} ${snap.querySummary}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Total: ${snap.totalMs} ms | Cache: ${snap.cacheStatus.label} | Filters: ${snap.activeFiltersCount} | Routes: ${snap.routesCount}",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.primary
                                )
                                val osrmStr = snap.osrmMs?.let { "$it ms" } ?: "—"
                                val rtStr = snap.gtfsRtMs?.let { "$it ms" } ?: "—"
                                Text(
                                    text = "Prep: ${snap.prepMs} ms | Pass 1: ${snap.pass1Ms} ms | Full: ${snap.fullMs} ms | Post: ${snap.postMs} ms | OSRM: $osrmStr | RT: $rtStr",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleSlotStatusRow(
    label: String,
    dateRange: String,
    isActiveToday: Boolean,
    activeBadgeText: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "$label: $dateRange",
            style = MaterialTheme.typography.labelSmall,
            color = if (isActiveToday) {
                MaterialTheme.colorScheme.onSurface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            fontWeight = if (isActiveToday) FontWeight.SemiBold else FontWeight.Normal
        )
        if (isActiveToday) {
            Surface(
                shape = RoundedCornerShape(6.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Text(
                    text = activeBadgeText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.primary
    )
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    leadingIcon: (@Composable () -> Unit)? = null
) {
    PyrSwitchRow(
        title = title,
        subtitle = subtitle,
        checked = checked,
        onCheckedChange = onCheckedChange,
        leadingIcon = leadingIcon
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LineChipEditor(
    title: String,
    placeholder: String,
    addLabel: String,
    value: String,
    onValueChange: (String) -> Unit,
    lines: List<String>,
    onAdd: () -> Unit,
    onRemove: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PyrTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = placeholder,
                showSearchIcon = false,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                modifier = Modifier.weight(1f)
            )
            IconButton(onClick = onAdd) {
                Icon(Icons.Default.Add, contentDescription = addLabel)
            }
        }
        if (lines.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                lines.forEach { line ->
                    InputChip(
                        selected = true,
                        onClick = { onRemove(line) },
                        label = { Text(line, fontWeight = FontWeight.Bold) },
                        trailingIcon = {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                }
            }
        }
    }
}
