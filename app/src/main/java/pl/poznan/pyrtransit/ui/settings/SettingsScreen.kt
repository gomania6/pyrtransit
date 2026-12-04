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
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Accessible
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import pl.poznan.pyrtransit.BuildConfig
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.domain.model.AppLanguage
import pl.poznan.pyrtransit.domain.model.AppSettings
import pl.poznan.pyrtransit.domain.model.RoutePreference
import pl.poznan.pyrtransit.domain.model.ThemeMode
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.model.WalkingPace
import pl.poznan.pyrtransit.domain.routing.ScheduleSlotKind
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.scheduleCurrentSlotLabel
import pl.poznan.pyrtransit.ui.localization.schedulePrevSlotLabel
import pl.poznan.pyrtransit.ui.localization.scheduleSlotActiveTodayBadge
import pl.poznan.pyrtransit.ui.localization.scheduleSlotMissing
import pl.poznan.pyrtransit.ui.localization.scheduleTodayUncoveredWarning
import kotlin.math.roundToInt

private enum class SettingsSubpage {
    ROOT,
    FAVORITE_TRANSFERS,
    NOTIFICATIONS,
    MAP_AND_LOCATION,
    DATA_AND_SCHEDULE,
    APPEARANCE,
    ABOUT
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
    val s = LocalStrings.current

    var currentSubpage by rememberSaveable { mutableStateOf(SettingsSubpage.ROOT) }

    BackHandler(enabled = currentSubpage != SettingsSubpage.ROOT) {
        currentSubpage = SettingsSubpage.ROOT
    }

    val topBarTitle = when (currentSubpage) {
        SettingsSubpage.ROOT -> s.settingsTitle
        SettingsSubpage.FAVORITE_TRANSFERS -> s.favoriteTransfersTitle
        SettingsSubpage.NOTIFICATIONS -> s.settingsNotificationsCategoryTitle
        SettingsSubpage.MAP_AND_LOCATION -> s.settingsMapLocationCategoryTitle
        SettingsSubpage.DATA_AND_SCHEDULE -> s.settingsDataScheduleCategoryTitle
        SettingsSubpage.APPEARANCE -> s.appearanceSection
        SettingsSubpage.ABOUT -> s.aboutSectionTitle
    }

    val showNavBack = showBackButton || currentSubpage != SettingsSubpage.ROOT

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showNavBack) {
                        IconButton(
                            onClick = {
                                if (currentSubpage != SettingsSubpage.ROOT) {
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
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            )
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
                    storage = storage
                )
            }
        }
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

    var excludeLineInput by remember { mutableStateOf("") }
    var preferredLineInput by remember { mutableStateOf("") }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // === Верхний уровень: Настройки поездок и маршрутов ===
        item(key = "trip_settings_card") {
            SectionHeader(s.tripSettingsSection)
            Spacer(Modifier.height(8.dp))
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                        fontWeight = FontWeight.SemiBold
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

                    // Скорость (темп) и радиус пеших подходов
                    Text(
                        text = s.walkingPaceLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        WalkingPace.entries.forEach { pace ->
                            val label = when (pace) {
                                WalkingPace.SLOW -> s.paceSlow
                                WalkingPace.NORMAL -> s.paceNormal
                                WalkingPace.FAST -> s.paceFast
                            }
                            FilterChip(
                                selected = trip.walkingPace == pace,
                                onClick = { viewModel.setWalkingPace(pace) },
                                label = { Text(label) }
                            )
                        }
                    }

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
                        Text(
                            text = "${trip.maxOriginWalkMeters} ${s.metersShort}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    Slider(
                        value = trip.maxOriginWalkMeters.toFloat(),
                        onValueChange = {
                            val snapped = ((it / 100f).roundToInt() * 100).coerceIn(300, 1000)
                            viewModel.setMaxOriginWalkMeters(snapped)
                        },
                        valueRange = 300f..1000f,
                        steps = 6
                    )

                    HorizontalDivider()

                    // Виды транспорта, зоны и фильтры линий
                    Text(
                        text = s.transportModesLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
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
                            Icon(Icons.Default.Accessible, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    )

                    Text(
                        text = s.excludeZonesLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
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
                icon = Icons.Default.CompareArrows,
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
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant)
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                        fontWeight = FontWeight.SemiBold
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                            fontWeight = FontWeight.SemiBold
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
                            fontWeight = FontWeight.SemiBold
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
                            text = s.wifiOnlyAutoSyncNote,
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                text = s.wifiOnlyAutoSyncNote,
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

                    HorizontalDivider()

                    // Принудительная проверка обновлений (открывает экран синхронизации и карты)
                    Button(
                        onClick = onOpenSyncAndMap,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(s.forceCheckUpdatesAction)
                    }

                    // Очистка и пересборка кэша RAPTOR
                    OutlinedButton(
                        onClick = viewModel::rebuildGraphCache,
                        enabled = !storage.isRebuildingCache,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        if (storage.isRebuildingCache) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.RestartAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = s.rebuildGraphCacheAction,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.Language, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = s.languageLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AppLanguage.entries.forEach { lang ->
                            FilterChip(
                                selected = settings.language == lang,
                                onClick = { viewModel.setLanguage(lang) },
                                label = { Text(s.languageName(lang)) }
                            )
                        }
                    }

                    HorizontalDivider()

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.DarkMode, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = s.themeLabel,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        ThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = settings.themeMode == mode,
                                onClick = { viewModel.setThemeMode(mode) },
                                label = { Text(s.themeName(mode)) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AboutSubpage(
    storage: StorageStatusInfo
) {
    val s = LocalStrings.current

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Card(
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                                color = MaterialTheme.colorScheme.onSurfaceVariant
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

                    HorizontalDivider()

                    Text(
                        text = s.aboutDisclaimer,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (leadingIcon != null) {
            leadingIcon()
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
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
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = {
                    Text(
                        text = placeholder,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onAdd() }),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp)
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
