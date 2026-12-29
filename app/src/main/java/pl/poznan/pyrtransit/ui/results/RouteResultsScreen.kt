package pl.poznan.pyrtransit.ui.results

import pl.poznan.pyrtransit.ui.localization.removeFavoriteRoute
import pl.poznan.pyrtransit.ui.localization.addFavoriteRoute
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Favorite
import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColor
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.DirectionsWalk
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Train
import androidx.compose.material.icons.filled.Tram
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowDown
import androidx.compose.material.icons.rounded.KeyboardDoubleArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import pl.poznan.pyrtransit.di.appViewModel
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.data.location.GpsReadiness
import pl.poznan.pyrtransit.data.realtime.DepartureStatus
import pl.poznan.pyrtransit.data.realtime.DepartureStatusResolver
import pl.poznan.pyrtransit.data.realtime.LiveVehicle
import pl.poznan.pyrtransit.data.realtime.RealtimeStatus
import pl.poznan.pyrtransit.domain.model.CheapestTicketChoice
import pl.poznan.pyrtransit.domain.model.TransitJourney
import pl.poznan.pyrtransit.domain.model.TransportMode
import pl.poznan.pyrtransit.domain.routing.GeneralizedCostRanker
import pl.poznan.pyrtransit.domain.routing.RouteTimelineSnapshot
import pl.poznan.pyrtransit.ui.designsystem.PyrButton
import pl.poznan.pyrtransit.ui.designsystem.PyrButtonVariant
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.designsystem.PyrHintBanner
import pl.poznan.pyrtransit.ui.designsystem.PyrHintTone
import pl.poznan.pyrtransit.ui.designsystem.PyrToastBanner
import pl.poznan.pyrtransit.ui.designsystem.PyrToastMessage
import pl.poznan.pyrtransit.ui.designsystem.PyrToastTone
import pl.poznan.pyrtransit.domain.tariff.ZtmTicketCalculator
import pl.poznan.pyrtransit.domain.traffic.JourneyTrafficEvaluator
import pl.poznan.pyrtransit.domain.traffic.TrafficDelayWarning
import pl.poznan.pyrtransit.ui.components.AnimatedLiveSignal
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.GlassScreen
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.components.earlyWarningAccentColor
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.devModeCopiedToClipboard
import pl.poznan.pyrtransit.ui.localization.devModeCopyLogButton
import pl.poznan.pyrtransit.ui.localization.reportRouteProblemMenuItem
import pl.poznan.pyrtransit.ui.localization.reportRouteProblemMoreOptions
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.NightBusOnWhite
import pl.poznan.pyrtransit.ui.theme.NightBusWhite
import pl.poznan.pyrtransit.ui.theme.OfflineGray
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenDark
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanGreenLight
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanOnYellow
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RouteResultsScreen(
    onBack: () -> Unit,
    onOpenDetails: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenSync: () -> Unit,
    viewModel: RouteResultsViewModel = appViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val realtimeStatus by viewModel.realtimeStatus.collectAsStateWithLifecycle()
    val liveTripDelays by viewModel.liveTripDelays.collectAsStateWithLifecycle()
    val liveVehicles by viewModel.liveVehicles.collectAsStateWithLifecycle()
    val lastUpdatedTimestamp by viewModel.lastUpdatedTimestamp.collectAsStateWithLifecycle()
    val corridorTrafficSnapshot by viewModel.corridorTrafficSnapshot.collectAsStateWithLifecycle()
    val considerRushHourTraffic by viewModel.considerRushHourTraffic.collectAsStateWithLifecycle()
    val favorite by viewModel.isFavoriteRoute.collectAsStateWithLifecycle()
    val tripSettings by viewModel.tripSettings.collectAsStateWithLifecycle()
    val isDeveloperModeEnabled by viewModel.isDeveloperModeEnabled.collectAsStateWithLifecycle()
    var offlineBannerDismissed by rememberSaveable { mutableStateOf(false) }
    var devCardExpanded by rememberSaveable { mutableStateOf(true) }
    var overflowMenuExpanded by remember { mutableStateOf(false) }
    var toastMessage by remember { mutableStateOf<PyrToastMessage?>(null) }
    val clipboardManager = LocalClipboardManager.current
    val s = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val gpsSettingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        // ON_RESUME already retries disabled location and missing permissions.
        if (state.error == RouteSearchError.GPS_UNAVAILABLE &&
            viewModel.checkGpsReadiness() == GpsReadiness.Ready
        ) {
            viewModel.searchActiveRequest(forceRefresh = true)
        }
    }
    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            viewModel.searchActiveRequest(forceRefresh = true)
        }
    }

    // Автоматическое обновление текущего времени строго на активном жизненном цикле (STARTED)
    // с выравниванием тика корутины по границе системных часов (5 сек)
    val lifecycleOwner = LocalLifecycleOwner.current
    var liveNowSec by remember {
        mutableIntStateOf(LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay())
    }
    var liveNowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        viewModel.searchActiveRequest()
    }
    DisposableEffect(lifecycleOwner, state.error) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val err = state.error
                val needsRetry = err == RouteSearchError.GPS_DISABLED ||
                    err == RouteSearchError.GPS_PERMISSION_REQUIRED
                if (needsRetry && viewModel.checkGpsReadiness() == GpsReadiness.Ready) {
                    viewModel.searchActiveRequest(forceRefresh = true)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Метрика Time to First Render: ждём реальный кадр Compose после появления карточек
    val firstCardId = state.journeys.firstOrNull()?.id
    LaunchedEffect(firstCardId, state.isLoading) {
        if (firstCardId != null && !state.isLoading) {
            withFrameNanos { }
            viewModel.onFirstContentRendered()
        }
    }
    LaunchedEffect(lifecycleOwner) {
        lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val warsaw = ZoneId.of("Europe/Warsaw")
            while (true) {
                liveNowSec = LocalTime.now(warsaw).toSecondOfDay()
                val nowMs = System.currentTimeMillis()
                liveNowMs = nowMs
                val msToNextBoundary = 5_000L - (nowMs % 5_000L)
                delay(msToNextBoundary.coerceAtLeast(250L))
            }
        }
    }
    val isRealtimeFresh = pl.poznan.pyrtransit.data.realtime.RealtimeRepository.isRealtimeFresh(
        status = realtimeStatus,
        lastUpdatedEpochMs = lastUpdatedTimestamp,
        nowEpochMs = liveNowMs
    )
    val activeLiveTripDelays = remember(isRealtimeFresh, liveTripDelays) {
        if (isRealtimeFresh) liveTripDelays else emptyMap()
    }
    val activeLiveVehicles = remember(isRealtimeFresh, liveVehicles) {
        if (isRealtimeFresh) liveVehicles else emptyList()
    }

    val isGlass = isLiquidGlassTheme
    val isZtm = isZtmPoznanTheme
    val isDarkBackground = MaterialTheme.colorScheme.background.luminance() < 0.5f

    GlassScreen {

        Scaffold(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                Column(modifier = Modifier.fillMaxWidth()) {
                GlassTopBarSurface(
                    originalColor = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        TopAppBar(
                            colors = if (isGlass) {
                                TopAppBarDefaults.topAppBarColors(
                                    containerColor = Color.Transparent,
                                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                                    navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                                )
                            } else {
                                TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                )
                            },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                        }
                    },
                    title = {
                        if (!state.isLoading && state.journeys.isNotEmpty()) {
                            Text(
                                text = s.foundVariantsMeta(state.journeys.size),
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { viewModel.setFavoriteRoute(!favorite) }) {
                            Icon(
                                imageVector = if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                contentDescription = if (favorite) s.removeFavoriteRoute else s.addFavoriteRoute,
                                tint = if (favorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Box {
                            IconButton(onClick = { overflowMenuExpanded = true }) {
                                Box {
                                    Icon(
                                        imageVector = Icons.Default.MoreVert,
                                        contentDescription = s.reportRouteProblemMoreOptions()
                                    )
                                    if (state.hasActiveFilters) {
                                        Box(
                                            modifier = Modifier.size(8.dp).align(Alignment.TopEnd)
                                                .clip(CircleShape).background(MaterialTheme.colorScheme.error)
                                        )
                                    }
                                }
                            }
                            DropdownMenu(
                                expanded = overflowMenuExpanded,
                                onDismissRequest = { overflowMenuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(s.refresh) },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        viewModel.refreshByUser()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(s.tripFiltersTooltip) },
                                    leadingIcon = { Icon(Icons.Default.Tune, contentDescription = null) },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        onOpenSettings()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(s.reportRouteProblemMenuItem()) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = Icons.Default.BugReport,
                                            contentDescription = null
                                        )
                                    },
                                    onClick = {
                                        overflowMenuExpanded = false
                                        val reportText = state.timelineSnapshot?.fullReport
                                            ?: "PyrTransit Route Report\nQuery: ${state.fromStopName ?: "GPS"} -> ${state.targetStopName}\nRoutes: ${state.journeys.size}"
                                        clipboardManager.setText(AnnotatedString(reportText))
                                        toastMessage = PyrToastMessage(
                                            text = s.devModeCopiedToClipboard(),
                                            tone = PyrToastTone.Success
                                        )
                                        runCatching {
                                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                                type = "text/plain"
                                                putExtra(Intent.EXTRA_SUBJECT, "PyrTransit — ${s.reportRouteProblemMenuItem()}")
                                                putExtra(Intent.EXTRA_TEXT, reportText)
                                            }
                                            context.startActivity(
                                                Intent.createChooser(sendIntent, s.reportRouteProblemMenuItem())
                                            )
                                        }
                                    }
                                )
                            }
                        }
                    }
                )

                // Минималистичная шапка маршрута Откуда (→ Через) → Куда (нажатие слева возвращает к редактированию, ⇅ справа меняет местами)
                val fromLabel = state.fromStopName ?: s.myLocation
                val viaLabel = state.viaStopName?.takeIf { it.isNotBlank() }
                val toLabel = state.targetStopName.ifBlank { s.routeSearchTitle }
                val routeHeaderRow: @Composable (Modifier) -> Unit = { rowModifier ->
                Row(
                    modifier = rowModifier,
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onBack)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primary)
                            )
                            val connectorColor = if (isGlass) {
                                LocalLiquidGlassPalette.current.divider
                            } else {
                                MaterialTheme.colorScheme.outline
                            }
                            if (viaLabel != null) {
                                Box(
                                    modifier = Modifier
                                        .width(2.5.dp)
                                        .height(10.dp)
                                        .background(connectorColor)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.secondary)
                                )
                                Box(
                                    modifier = Modifier
                                        .width(2.5.dp)
                                        .height(10.dp)
                                        .background(connectorColor)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .width(2.5.dp)
                                        .height(18.dp)
                                        .background(connectorColor)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(11.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.tertiary)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(if (viaLabel != null) 4.dp else 6.dp)
                        ) {
                            Text(
                                text = fromLabel,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (viaLabel != null) {
                                Text(
                                    text = "${s.viaLabel}: $viaLabel",
                                    fontSize = 13.5.sp,
                                    lineHeight = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.secondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                text = toLabel,
                                fontSize = 14.5.sp,
                                lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    GlassSurface(
                        originalShape = CircleShape,
                        glassShape = CircleShape,
                        originalColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f),
                        originalBorder = BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        ),
                        variant = GlassSurfaceVariant.SUBTLE
                    ) {
                        IconButton(
                            onClick = { viewModel.swapOriginAndDestination() },
                            enabled = !state.isLoading,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.SwapVert,
                                contentDescription = s.swapTooltip,
                                tint = when {
                                    state.isLoading -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    isGlass && isDarkBackground -> Color(0xFFF0F5FF)
                                    else -> MaterialTheme.colorScheme.primary
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
                }
                if (isGlass) {
                    GlassSurface(
                        glassShape = RoundedCornerShape(20.dp),
                        variant = GlassSurfaceVariant.SUBTLE,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 14.dp)
                    ) {
                        routeHeaderRow(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        )
                    }
                } else {
                    routeHeaderRow(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 18.dp, end = 12.dp, top = 2.dp, bottom = 14.dp)
                    )
                }
                if (!isGlass && !isZtm) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                AnimatedVisibility(
                    visible = state.isRefreshingInBackground && state.journeys.isNotEmpty(),
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(150))
                ) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.5.dp),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                    )
                }
                if (!isGlass) {
                    AnimatedVisibility(
                        visible = realtimeStatus is RealtimeStatus.Offline && !offlineBannerDismissed,
                        enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                    ) {
                        PyrHintBanner(
                            text = s.offlineNoticeBanner,
                            tone = PyrHintTone.Warning,
                            icon = Icons.Default.CloudOff,
                            onDismiss = { offlineBannerDismissed = true },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    val devSnapshot = state.timelineSnapshot
                    if (isDeveloperModeEnabled && devSnapshot != null) {
                        DeveloperRouteTimelineCard(
                            snapshot = devSnapshot,
                            expanded = devCardExpanded,
                            onToggleExpanded = { devCardExpanded = !devCardExpanded },
                            copyButtonLabel = s.devModeCopyLogButton(),
                            onCopy = {
                                clipboardManager.setText(AnnotatedString(devSnapshot.fullReport))
                                toastMessage = PyrToastMessage(
                                    text = s.devModeCopiedToClipboard(),
                                    tone = PyrToastTone.Success
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                }
                    }
                }
                if (isGlass) {
                    AnimatedVisibility(
                        visible = realtimeStatus is RealtimeStatus.Offline && !offlineBannerDismissed,
                        enter = expandVertically(tween(220)) + fadeIn(tween(180)),
                        exit = shrinkVertically(tween(180)) + fadeOut(tween(140))
                    ) {
                        PyrHintBanner(
                            text = s.offlineNoticeBanner,
                            tone = PyrHintTone.Warning,
                            icon = Icons.Default.Warning,
                            onDismiss = { offlineBannerDismissed = true },
                            modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 2.dp)
                        )
                    }
                    val devSnapshot = state.timelineSnapshot
                    if (isDeveloperModeEnabled && devSnapshot != null) {
                        DeveloperRouteTimelineCard(
                            snapshot = devSnapshot,
                            expanded = devCardExpanded,
                            onToggleExpanded = { devCardExpanded = !devCardExpanded },
                            copyButtonLabel = s.devModeCopyLogButton(),
                            onCopy = {
                                clipboardManager.setText(AnnotatedString(devSnapshot.fullReport))
                                toastMessage = PyrToastMessage(
                                    text = s.devModeCopiedToClipboard(),
                                    tone = PyrToastTone.Success
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                }
            }
        ) { padding ->
        val contentState = when {
            state.isLoading && state.journeys.isEmpty() -> 0
            state.error != null && state.journeys.isEmpty() -> 1
            else -> 2
        }
        AnimatedContent(
            targetState = contentState,
            transitionSpec = {
                fadeIn(tween(220, easing = FastOutSlowInEasing)) togetherWith
                    fadeOut(tween(160, easing = FastOutSlowInEasing))
            },
            label = "resultsStateTransition",
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) { target ->
            when (target) {
                0 -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        PyrTransitWatermark(
                            pulsing = true,
                            modifier = Modifier.size(128.dp)
                        )
                    }
                }

                1 -> {
                    val isGpsError = state.error == RouteSearchError.GPS_PERMISSION_REQUIRED ||
                        state.error == RouteSearchError.GPS_DISABLED ||
                        state.error == RouteSearchError.GPS_UNAVAILABLE
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        PyrTransitWatermark(
                            pulsing = false,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .size(128.dp)
                        )
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (isGpsError) {
                                Icon(
                                    imageVector = Icons.Default.LocationOn,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(40.dp)
                                )
                                Text(
                                    text = s.gpsRequiredTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                            }
                            Text(
                                text = when (state.error) {
                                    RouteSearchError.SCHEDULE_NOT_LOADED -> s.scheduleNotLoadedError
                                    RouteSearchError.NO_ROUTES_FOUND -> s.noRoutesFound
                                    RouteSearchError.TOO_CLOSE_WALK -> s.tooCloseWalkHint(
                                        state.directWalkDistanceMeters,
                                        state.directWalkMinutes
                                    )
                                    RouteSearchError.GPS_PERMISSION_REQUIRED -> s.gpsPermissionRequiredBody
                                    RouteSearchError.GPS_DISABLED -> s.gpsDisabledBody
                                    RouteSearchError.GPS_UNAVAILABLE -> s.gpsUnavailableBody
                                    null -> ""
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (isGpsError) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            when (viewModel.checkGpsReadiness()) {
                                                GpsReadiness.Ready -> viewModel.searchActiveRequest(forceRefresh = true)
                                                GpsReadiness.PermissionMissing -> gpsPermissionLauncher.launch(
                                                    arrayOf(
                                                        Manifest.permission.ACCESS_FINE_LOCATION,
                                                        Manifest.permission.ACCESS_COARSE_LOCATION
                                                    )
                                                )
                                                GpsReadiness.Disabled -> {
                                                    runCatching {
                                                        gpsSettingsLauncher.launch(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                                    }
                                                }
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(
                                        if (state.error == RouteSearchError.GPS_UNAVAILABLE) {
                                            s.retry
                                        } else {
                                            s.enableGpsAction
                                        }
                                    )
                                }
                                OutlinedButton(
                                    onClick = onBack,
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Text(s.enterStartStopManually)
                                }
                            } else if (state.error == RouteSearchError.SCHEDULE_NOT_LOADED) {
                                Button(onClick = onOpenSync) {
                                    Text(s.openSync)
                                }
                            } else if (state.hasActiveFilters && state.error != RouteSearchError.TOO_CLOSE_WALK) {
                                OutlinedButton(onClick = onOpenSettings) {
                                    Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(s.tripFiltersTooltip)
                                }
                            }
                        }
                    }
                }

                else -> {
                    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                    val latestCanLoadEarlier by rememberUpdatedState(
                        !state.isLoadingEarlier && !state.noMoreEarlier && state.journeys.isNotEmpty()
                    )
                    val latestCanLoadLater by rememberUpdatedState(
                        !state.isLoadingLater && !state.noMoreLater && state.journeys.isNotEmpty()
                    )
                    val haptic = LocalHapticFeedback.current
                    val density = LocalDensity.current
                    val triggerThresholdPx = remember(density) { with(density) { 48.dp.toPx() } }
                    val maxPullPx = remember(density) { with(density) { 84.dp.toPx() } }
                    val pullDamping = 0.55f
                    var topOverscrollPx by remember { mutableFloatStateOf(0f) }
                    var bottomOverscrollPx by remember { mutableFloatStateOf(0f) }
                    var topThresholdCrossed by remember { mutableStateOf(false) }
                    var bottomThresholdCrossed by remember { mutableStateOf(false) }
                    var gestureTriggered by remember { mutableStateOf(false) }
                    var lastTriggerMs by remember { mutableLongStateOf(0L) }

                    val animatedTopPull by animateFloatAsState(
                        targetValue = topOverscrollPx,
                        animationSpec = tween(durationMillis = if (topOverscrollPx == 0f) 180 else 0),
                        label = "topPullRubberBand"
                    )
                    val animatedBottomPull by animateFloatAsState(
                        targetValue = bottomOverscrollPx,
                        animationSpec = tween(durationMillis = if (bottomOverscrollPx == 0f) 180 else 0),
                        label = "bottomPullRubberBand"
                    )

                    LaunchedEffect(state.isLoadingEarlier, state.isLoadingLater) {
                        if (!state.isLoadingEarlier && !state.isLoadingLater) {
                            gestureTriggered = false
                            topOverscrollPx = 0f
                            bottomOverscrollPx = 0f
                            topThresholdCrossed = false
                            bottomThresholdCrossed = false
                        }
                    }

                    val swipePaginationNestedScroll = remember(listState, triggerThresholdPx, maxPullPx, haptic) {
                        object : NestedScrollConnection {
                            override fun onPreScroll(
                                available: Offset,
                                source: NestedScrollSource
                            ): Offset {
                                // Инерция (Fling) никогда не запускает подгрузку рейсов
                                if (source != NestedScrollSource.UserInput) {
                                    return Offset.Zero
                                }
                                // 1. Плавный откат уже вытянутого верхнего свайпа при движении пальца обратно вверх
                                if (topOverscrollPx > 0f && available.y < 0f) {
                                    val consumedY = maxOf(available.y, -topOverscrollPx / pullDamping)
                                    topOverscrollPx = (topOverscrollPx + consumedY * pullDamping).coerceAtLeast(0f)
                                    if (topOverscrollPx < triggerThresholdPx) topThresholdCrossed = false
                                    return Offset(0f, consumedY)
                                }
                                // 2. Плавный откат уже вытянутого нижнего свайпа при движении пальца обратно вниз
                                if (bottomOverscrollPx > 0f && available.y > 0f) {
                                    val consumedY = minOf(available.y, bottomOverscrollPx / pullDamping)
                                    bottomOverscrollPx = (bottomOverscrollPx - consumedY * pullDamping).coerceAtLeast(0f)
                                    if (bottomOverscrollPx < triggerThresholdPx) bottomThresholdCrossed = false
                                    return Offset(0f, consumedY)
                                }

                                if (gestureTriggered) {
                                    return Offset.Zero
                                }

                                val nowMs = System.currentTimeMillis()
                                val cooldownOk = (nowMs - lastTriggerMs) >= 600L

                                // 3. Свайп вниз у верхнего края списка -> подгрузка более ранних рейсов
                                if (!listState.canScrollBackward && available.y > 0f && latestCanLoadEarlier) {
                                    bottomOverscrollPx = 0f
                                    bottomThresholdCrossed = false
                                    val next = (topOverscrollPx + available.y * pullDamping).coerceAtMost(maxPullPx)
                                    topOverscrollPx = next
                                    if (!topThresholdCrossed && next >= triggerThresholdPx) {
                                        topThresholdCrossed = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (cooldownOk && next >= maxPullPx * 0.96f) {
                                        gestureTriggered = true
                                        lastTriggerMs = nowMs
                                        topOverscrollPx = 0f
                                        topThresholdCrossed = false
                                        viewModel.loadEarlierJourneys()
                                    }
                                    // Перехватываем дельту до системного stretch-overscroll Android 12+
                                    return Offset(0f, available.y)
                                }

                                // 4. Свайп вверх у нижнего края списка -> подгрузка более поздних рейсов
                                if (!listState.canScrollForward && available.y < 0f && latestCanLoadLater) {
                                    topOverscrollPx = 0f
                                    topThresholdCrossed = false
                                    val next = (bottomOverscrollPx + (-available.y) * pullDamping).coerceAtMost(maxPullPx)
                                    bottomOverscrollPx = next
                                    if (!bottomThresholdCrossed && next >= triggerThresholdPx) {
                                        bottomThresholdCrossed = true
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    if (cooldownOk && next >= maxPullPx * 0.96f) {
                                        gestureTriggered = true
                                        lastTriggerMs = nowMs
                                        bottomOverscrollPx = 0f
                                        bottomThresholdCrossed = false
                                        viewModel.loadLaterJourneys()
                                    }
                                    return Offset(0f, available.y)
                                }

                                return Offset.Zero
                            }

                            override suspend fun onPreFling(available: Velocity): Velocity {
                                val pulledTop = topOverscrollPx
                                val pulledBottom = bottomOverscrollPx
                                val wasPulling = pulledTop > 0f || pulledBottom > 0f
                                topOverscrollPx = 0f
                                bottomOverscrollPx = 0f
                                topThresholdCrossed = false
                                bottomThresholdCrossed = false

                                val nowMs = System.currentTimeMillis()
                                val cooldownOk = (nowMs - lastTriggerMs) >= 600L

                                if (!gestureTriggered && cooldownOk) {
                                    if (pulledTop >= triggerThresholdPx && latestCanLoadEarlier) {
                                        gestureTriggered = true
                                        lastTriggerMs = nowMs
                                        viewModel.loadEarlierJourneys()
                                    } else if (pulledBottom >= triggerThresholdPx && latestCanLoadLater) {
                                        gestureTriggered = true
                                        lastTriggerMs = nowMs
                                        viewModel.loadLaterJourneys()
                                    }
                                }

                                if (wasPulling ||
                                    (!listState.canScrollBackward && available.y > 0f) ||
                                    (!listState.canScrollForward && available.y < 0f)
                                ) {
                                    return available
                                }
                                return Velocity.Zero
                            }

                            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                                topOverscrollPx = 0f
                                bottomOverscrollPx = 0f
                                topThresholdCrossed = false
                                bottomThresholdCrossed = false
                                gestureTriggered = false
                                return available
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .nestedScroll(swipePaginationNestedScroll)
                    ) {
                        if (!isGlass) {
                            PyrTransitWatermark(
                                pulsing = false,
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 6.dp)
                                    .size(112.dp)
                            )
                        }
                        val todayDate = LocalDate.now(ZoneId.of("Europe/Warsaw"))
                        // Финальная строгая хронологическая сортировка карточек в UI (по возрастанию Za X min
                        // с учётом GTFS-RT задержки; при офлайне/устаревании RT — строго по расписанию GTFS)
                        // и автоматический перенос ушедших рейсов (> 59 с назад) в «Pokaż wcześniejsze».
                        val displayedJourneys = remember(
                            state.journeys,
                            state.isNowMode,
                            state.hasLoadedEarlier,
                            tripSettings,
                            activeLiveTripDelays,
                            activeLiveVehicles,
                            isRealtimeFresh,
                            lastUpdatedTimestamp,
                            liveNowSec,
                            todayDate
                        ) {
                            val evalNowMs = System.currentTimeMillis()
                            val sorted = GeneralizedCostRanker.sortChronologically(
                                journeys = state.journeys,
                                settings = tripSettings,
                                todayDate = todayDate,
                                delayLookup = if (isRealtimeFresh) {
                                    { tripId, stopId ->
                                        viewModel.getDelayForStop(tripId, stopId)
                                            ?: activeLiveTripDelays[tripId]
                                            ?: tripId.substringAfter('_', "").takeIf { it.isNotEmpty() }?.let { activeLiveTripDelays[it] }
                                    }
                                } else {
                                    null
                                }
                            )
                            if (state.isNowMode && !state.hasLoadedEarlier) {
                                sorted.filter { j ->
                                    if (j.isFutureDay) return@filter true
                                    val firstLeg = j.transitLegs.firstOrNull()
                                        ?: return@filter (j.transitDepartureTimeSec - liveNowSec) >= -DepartureStatusResolver.STATIC_DEPARTURE_GRACE_SEC
                                    val stopDelay = if (isRealtimeFresh) {
                                        viewModel.getDelayForStop(firstLeg.tripId, firstLeg.boardingStop.stopId)
                                            ?: activeLiveTripDelays[firstLeg.tripId]
                                            ?: firstLeg.tripId.substringAfter('_', "").takeIf { it.isNotEmpty() }?.let { activeLiveTripDelays[it] }
                                    } else {
                                        null
                                    }
                                    val matchedVehicle = if (isRealtimeFresh) {
                                        DepartureStatusResolver.findVehicleForLeg(firstLeg, activeLiveVehicles)
                                    } else {
                                        null
                                    }
                                    val resolved = DepartureStatusResolver.resolve(
                                        firstLeg = firstLeg,
                                        referenceNowSec = liveNowSec,
                                        liveDelaySec = stopDelay,
                                        matchedVehicle = matchedVehicle,
                                        isFutureDay = false,
                                        isRealtimeActive = isRealtimeFresh,
                                        nowEpochMs = evalNowMs
                                    )
                                    resolved.status !is DepartureStatus.Departed
                                }
                            } else {
                                sorted
                            }
                        }
                        LazyColumn(
                            state = listState,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationY = (animatedTopPull - animatedBottomPull) * 0.5f
                                }
                                .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            item(key = "load_earlier_header") {
                                if (state.noMoreEarlier) {
                                    Text(
                                        text = s.noEarlierRoutes,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                    )
                                } else if (isGlass) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        GlassSurface(
                                            onClick = viewModel::loadEarlierJourneys,
                                            enabled = !state.isLoadingEarlier,
                                            glassShape = RoundedCornerShape(50),
                                            variant = GlassSurfaceVariant.SUBTLE
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                if (!state.isLoadingEarlier) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.KeyboardDoubleArrowUp,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                Text(
                                                    text = if (state.isLoadingEarlier) s.loadingEarlier else s.loadEarlierDeparted,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(
                                                enabled = !state.isLoadingEarlier,
                                                onClick = viewModel::loadEarlierJourneys
                                            )
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                                    ) {
                                        if (!state.isLoadingEarlier) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardDoubleArrowUp,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        Text(
                                            text = if (state.isLoadingEarlier) s.loadingEarlier else s.loadEarlierDeparted,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            itemsIndexed(displayedJourneys, key = { _, j -> j.id }) { idx, journey ->
                                val dividerDate = resolveJourneyDayDivider(
                                    journeys = displayedJourneys,
                                    index = idx,
                                    todayDate = todayDate
                                )

                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.animateItem(
                                        fadeInSpec = tween(220),
                                        placementSpec = tween(240, easing = FastOutSlowInEasing)
                                    )
                                ) {
                                    if (dividerDate != null) {
                                        val dividerTitle = formatDayDividerTitle(
                                            date = dividerDate,
                                            todayDate = todayDate,
                                            tomorrowLabel = s.tomorrowLabel,
                                            dayAfterTomorrowLabel = s.dayAfterTomorrowLabel,
                                            localeTag = s.localeTag
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 4.dp, horizontal = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            if (isGlass) {
                                                val fadeLineColor = LocalLiquidGlassPalette.current.divider
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(1.dp)
                                                        .background(
                                                            Brush.horizontalGradient(
                                                                listOf(Color.Transparent, fadeLineColor)
                                                            )
                                                        )
                                                )
                                                Text(
                                                    text = dividerTitle,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f)
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .height(1.dp)
                                                        .background(
                                                            Brush.horizontalGradient(
                                                                listOf(fadeLineColor, Color.Transparent)
                                                            )
                                                        )
                                                )
                                            } else {
                                                HorizontalDivider(
                                                    modifier = Modifier.weight(1f),
                                                    color = MaterialTheme.colorScheme.outlineVariant
                                                )
                                                Text(
                                                    text = dividerTitle,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                HorizontalDivider(
                                                    modifier = Modifier.weight(1f),
                                                    color = MaterialTheme.colorScheme.outlineVariant
                                                )
                                            }
                                        }
                                    }

                                    val trafficWarning = remember(
                                        journey.id,
                                        todayDate,
                                        corridorTrafficSnapshot,
                                        considerRushHourTraffic,
                                        lastUpdatedTimestamp
                                    ) {
                                        JourneyTrafficEvaluator.evaluateJourney(
                                            journey = journey,
                                            todayDate = todayDate,
                                            corridorSnapshot = corridorTrafficSnapshot,
                                            rushHourEnabled = considerRushHourTraffic,
                                            liveDelayLookup = { leg ->
                                                viewModel.getDelayForStop(leg.tripId, leg.boardingStop.stopId)
                                                    ?: liveTripDelays[leg.tripId]
                                            }
                                        )
                                    }

                                    MinimalJourneyCard(
                                        journey = journey,
                                        referenceNowSec = liveNowSec,
                                        referenceNowMs = liveNowMs,
                                        isRealtimeFresh = isRealtimeFresh,
                                        liveTripDelays = activeLiveTripDelays,
                                        liveVehicles = activeLiveVehicles,
                                        trafficWarning = trafficWarning,
                                        getStopDelaySec = { tripId, stopId ->
                                            if (!isRealtimeFresh) return@MinimalJourneyCard null
                                            // Зависимость от lastUpdatedTimestamp гарантирует перерасчёт при каждом пакете GTFS-RT
                                            @Suppress("UNUSED_EXPRESSION")
                                            lastUpdatedTimestamp
                                            viewModel.getDelayForStop(tripId, stopId)
                                        },
                                        onClick = {
                                            viewModel.selectJourney(journey)
                                            onOpenDetails()
                                        }
                                    )
                                }
                            }

                            item(key = "load_later_footer") {
                                if (state.noMoreLater) {
                                    Text(
                                        text = s.noLaterRoutes,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        textAlign = TextAlign.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                    )
                                } else if (isGlass) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        GlassSurface(
                                            onClick = viewModel::loadLaterJourneys,
                                            enabled = !state.isLoadingLater,
                                            glassShape = RoundedCornerShape(50),
                                            variant = GlassSurfaceVariant.SUBTLE
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 7.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                                            ) {
                                                if (!state.isLoadingLater) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.KeyboardDoubleArrowDown,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                                                        modifier = Modifier.size(14.dp)
                                                    )
                                                }
                                                Text(
                                                    text = if (state.isLoadingLater) s.loadingLater else s.loadLaterRoutes,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Medium,
                                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f),
                                                    textAlign = TextAlign.Center,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable(
                                                enabled = !state.isLoadingLater,
                                                onClick = viewModel::loadLaterJourneys
                                            )
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
                                    ) {
                                        if (!state.isLoadingLater) {
                                            Icon(
                                                imageVector = Icons.Rounded.KeyboardDoubleArrowDown,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        }
                                        Text(
                                            text = if (state.isLoadingLater) s.loadingLater else s.loadLaterRoutes,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            textAlign = TextAlign.Center,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        if (animatedTopPull > 4f) {
                            val progress = (animatedTopPull / triggerThresholdPx).coerceIn(0f, 1f)
                            val ready = animatedTopPull >= triggerThresholdPx
                            Column(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = Color.Transparent
                                )
                                Surface(
                                    modifier = Modifier.padding(top = 8.dp),
                                    shape = RoundedCornerShape(50),
                                    color = if (ready) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                                    },
                                    shadowElevation = 6.dp,
                                    border = BorderStroke(
                                        1.dp,
                                        if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardDoubleArrowUp,
                                            contentDescription = null,
                                            tint = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = s.loadEarlierDeparted,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                        if (animatedBottomPull > 4f) {
                            val progress = (animatedBottomPull / triggerThresholdPx).coerceIn(0f, 1f)
                            val ready = animatedBottomPull >= triggerThresholdPx
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .fillMaxWidth()
                                    .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Surface(
                                    modifier = Modifier.padding(bottom = 8.dp),
                                    shape = RoundedCornerShape(50),
                                    color = if (ready) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.surface.copy(alpha = 0.95f)
                                    },
                                    shadowElevation = 6.dp,
                                    border = BorderStroke(
                                        1.dp,
                                        if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.KeyboardDoubleArrowDown,
                                            contentDescription = null,
                                            tint = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = s.loadLaterRoutes,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (ready) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(3.dp),
                                    color = MaterialTheme.colorScheme.primary,
                                    trackColor = Color.Transparent
                                )
                            }
                        }
                    }
                }
            }
        }
        }
        PyrToastBanner(
            message = toastMessage,
            onDismiss = { toastMessage = null },
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}

@Composable
private fun DeveloperRouteTimelineCard(
    snapshot: RouteTimelineSnapshot,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    copyButtonLabel: String,
    onCopy: () -> Unit,
    modifier: Modifier = Modifier
) {
    PyrCard(
        modifier = modifier,
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggleExpanded),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "DEV • Total: ${snapshot.totalMs} ms • Cache: ${snapshot.cacheStatus.label} • Filters: ${snapshot.activeFiltersCount}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val osrmStr = snapshot.osrmMs?.let { "$it ms" } ?: "—"
                    val rtStr = snapshot.gtfsRtMs?.let { "$it ms" } ?: "—"
                    Text(
                        text = "Prep (Coords/Walk): ${snapshot.prepMs} ms | RAPTOR Pass 1: ${snapshot.pass1Ms} ms | Full: ${snapshot.fullMs} ms | Post: ${snapshot.postMs} ms",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    snapshot.diagnostics?.let { diag ->
                        Text(
                            text = diag.formatCompactDevSummary(),
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "OSRM: $osrmStr | GTFS-RT: $rtStr",
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        PyrButton(
                            text = copyButtonLabel,
                            onClick = onCopy,
                            variant = PyrButtonVariant.Ghost,
                            leadingIcon = Icons.Default.ContentCopy,
                            compact = true,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MinimalJourneyCard(
    journey: TransitJourney,
    referenceNowSec: Int,
    referenceNowMs: Long = System.currentTimeMillis(),
    isRealtimeFresh: Boolean = true,
    liveTripDelays: Map<String, Int> = emptyMap(),
    liveVehicles: List<LiveVehicle> = emptyList(),
    trafficWarning: TrafficDelayWarning? = null,
    getStopDelaySec: (String, String?) -> Int? = { _, _ -> null },
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val firstTransit = journey.transitLegs.firstOrNull()
    val liveStopDelay = if (firstTransit != null && !journey.isFutureDay && isRealtimeFresh) {
        getStopDelaySec(firstTransit.tripId, firstTransit.boardingStop.stopId)
            ?: liveTripDelays[firstTransit.tripId]
            ?: firstTransit.tripId.substringAfter('_', "").takeIf { it.isNotEmpty() }?.let { liveTripDelays[it] }
    } else {
        null
    }
    val matchedVehicle = remember(firstTransit?.tripId, liveVehicles, isRealtimeFresh) {
        if (isRealtimeFresh) {
            firstTransit?.let { DepartureStatusResolver.findVehicleForLeg(it, liveVehicles) }
        } else {
            null
        }
    }
    // Spatial Lock работает исключительно в онлайне со свежим маркером; в офлайне matchedVehicle == null.
    val resolvedDep = if (firstTransit != null) {
        DepartureStatusResolver.resolve(
            firstLeg = firstTransit,
            referenceNowSec = referenceNowSec,
            liveDelaySec = liveStopDelay,
            matchedVehicle = matchedVehicle,
            isFutureDay = journey.isFutureDay,
            isRealtimeActive = isRealtimeFresh,
            nowEpochMs = referenceNowMs
        )
    } else {
        null
    }
    val scheduledDepSec = resolvedDep?.scheduledDepartureSec ?: journey.transitDepartureTimeSec
    val predictedDepSec = resolvedDep?.predictedDepartureSec ?: journey.transitDepartureTimeSec
    val delayDeltaFromSnapshot = if (firstTransit != null && resolvedDep != null) {
        resolvedDep.liveDelaySec - firstTransit.delaySeconds
    } else {
        0
    }
    val predictedArrSec = journey.doorArrivalTimeSec + delayDeltaFromSnapshot
    val liveDelaySec = resolvedDep?.liveDelaySec ?: 0
    val displayedDelayMins = TimeFormatUtils.displayedDelayMinutes(scheduledDepSec, predictedDepSec)
    val earlyDisplayMins = (-displayedDelayMins).coerceAtLeast(1)
    val lateDisplayMins = displayedDelayMins.coerceAtLeast(1)
    val isEarlyDep = !journey.isFutureDay && liveDelaySec <= -60
    val isLateDep = !journey.isFutureDay && liveDelaySec >= 60

    val depStatus = resolvedDep?.status
        ?: DepartureStatusResolver.resolveStaticStatus(predictedDepSec - referenceNowSec)
    val isDeparted = depStatus is DepartureStatus.Departed
    val isApproaching = depStatus is DepartureStatus.Approaching
    val rawDeltaMins = when (depStatus) {
        is DepartureStatus.Upcoming -> depStatus.minutesUntilDeparture
        DepartureStatus.Approaching -> 0
        is DepartureStatus.Departed -> depStatus.minutesAgo
    }
    val currentLiveDelay = resolvedDep?.liveDelaySec ?: 0
    val stableState = remember(journey.id) { arrayOfNulls<Pair<Int, Int>>(1) }
    val deltaMins = if (depStatus is DepartureStatus.Upcoming) {
        val prev = stableState[0]
        val stabilized = DepartureStatusResolver.stabilizeCountdownMinutesForClock(
            previousShownMinutes = prev?.first,
            departureSec = predictedDepSec,
            nowSec = referenceNowSec,
            previousDelaySec = prev?.second,
            currentDelaySec = currentLiveDelay
        )
        if (prev == null || prev.first != stabilized || prev.second != currentLiveDelay) {
            stableState[0] = stabilized to currentLiveDelay
        }
        stabilized
    } else {
        rawDeltaMins
    }
    val isOverHour = !isApproaching && deltaMins > 60
    val hasRealtime = isRealtimeFresh && (resolvedDep?.hasRealtimeSignal ?: (!journey.isFutureDay && journey.transitLegs.any { leg ->
        val core = leg.tripId.substringAfter('_', "")
        leg.tripId in liveTripDelays || (core.isNotEmpty() && core in liveTripDelays) || leg.delaySeconds != 0
    }))
    val isDelayed = isRealtimeFresh && ((resolvedDep?.isDelayed == true) || (!journey.isFutureDay && journey.transitLegs.any { leg ->
        val core = leg.tripId.substringAfter('_', "")
        val d = getStopDelaySec(leg.tripId, leg.boardingStop.stopId)
            ?: liveTripDelays[leg.tripId]
            ?: (if (core.isNotEmpty()) liveTripDelays[core] else null)
            ?: leg.delaySeconds
        kotlin.math.abs(d) >= 60
    }))
    val isDepartingNow = isApproaching || (!isDeparted && !isOverHour && deltaMins == 0)
    val departingNowColor = if (isDepartingNow) {
        val pulse = rememberInfiniteTransition(label = "cardDepartPulse")
        val animated by pulse.animateColor(
            initialValue = MaterialTheme.colorScheme.onSurface,
            targetValue = OfflineGray,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "cardDepartPulseColor"
        )
        animated
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    val ticket = journey.ticketRecommendation
    val bestPricePln = when (ticket.cheapestChoice) {
        CheapestTicketChoice.PEKA_TPORTMONETKA -> ticket.pekaCostPln
        CheapestTicketChoice.TIME_TICKET -> ticket.recommendedTimeTicketPricePln
        CheapestTicketChoice.EQUAL -> ticket.pekaCostPln
    }

    PyrCard(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isDeparted) 0.58f else 1f),
        shape = RoundedCornerShape(18.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Левая колонка: статус отправления сверху, крупное время / обратный отсчёт снизу
            Column(
                modifier = Modifier.widthIn(min = 76.dp, max = 98.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = when {
                            isDepartingNow -> s.approachingLabel
                            isDeparted -> s.departedLabel
                            isOverHour -> s.onSchedule
                            else -> s.departingCaption
                        },
                        fontSize = 11.5.sp,
                        lineHeight = 14.sp,
                        color = if (isDepartingNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = if (isDepartingNow) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (!isDeparted && hasRealtime) {
                        AnimatedLiveSignal(
                            isDelayed = isLateDep || (isDelayed && !isEarlyDep),
                            isEarly = isEarlyDep
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (isOverHour) {
                        Text(
                            text = TimeFormatUtils.formatClock(predictedDepSec),
                            fontSize = 32.sp,
                            lineHeight = 34.sp,
                            letterSpacing = (-0.8).sp,
                            fontWeight = FontWeight.Bold,
                            color = if (isDeparted) OfflineGray else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else if (isDepartingNow) {
                        Text(
                            text = "<1",
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 34.sp,
                            color = departingNowColor,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.alignByBaseline()
                        )
                        Text(
                            text = s.minShort,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.alignByBaseline()
                        )
                    } else {
                        Text(
                            text = if (isDeparted) "-${deltaMins.coerceAtLeast(1)}" else "$deltaMins",
                            fontSize = if (isDeparted) 28.sp else 32.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 34.sp,
                            color = if (isDeparted) OfflineGray else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.alignByBaseline()
                        )
                        Text(
                            text = s.minShort,
                            fontSize = 12.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isDeparted) OfflineGray else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.alignByBaseline()
                        )
                    }
                }
            }

            // Центральная колонка (weight(1f)):
            // 1-я строка: пилюли линий в один ряд (при >2 линиях иконки скрываются, чтобы не было переноса)
            // 2-я строка: чистая однострочная шкала времени 00:30 · 47 мин · 01:17
            val isCompactLegs = journey.transitLegs.size > 2
            val initialWalkMins = journey.displayedInitialWalkMinutes
            val transitDurationMins = journey.displayedTransitSpanMinutes
            val compactMinUnit = s.minShort.take(1)
            val useCompactTimeline = initialWalkMins > 0 || isEarlyDep || isLateDep
            val compactTransitDur = if (transitDurationMins >= 60) {
                val h = transitDurationMins / 60
                val m = transitDurationMins % 60
                if (m == 0) "$h${s.hourShort}" else "$h${s.hourShort} $m$compactMinUnit"
            } else if (useCompactTimeline) {
                "$transitDurationMins$compactMinUnit"
            } else {
                "$transitDurationMins ${s.minShort}"
            }
            val timelineFontSize = if (useCompactTimeline) 11.5.sp else 13.sp

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(if (isCompactLegs) 5.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    journey.transitLegs.forEach { leg ->
                        MinimalLineChip(
                            shortName = leg.routeShortName,
                            isTram = leg.isTram,
                            isRail = leg.isRail,
                            compact = isCompactLegs,
                            showIcon = !isCompactLegs
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (initialWalkMins > 0) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.DirectionsWalk,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "$initialWalkMins$compactMinUnit ·",
                            fontSize = timelineFontSize,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    if (isEarlyDep) {
                        val earlyAccent = earlyWarningAccentColor()
                        Text(
                            text = TimeFormatUtils.formatClock(scheduledDepSec),
                            fontSize = 10.5.sp,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textDecoration = TextDecoration.LineThrough,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = TimeFormatUtils.formatClock(predictedDepSec),
                            fontSize = timelineFontSize,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = earlyAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            text = "-$earlyDisplayMins",
                            fontSize = 11.sp,
                            lineHeight = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = earlyAccent,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Text(
                            text = TimeFormatUtils.formatClock(predictedDepSec),
                            fontSize = timelineFontSize,
                            lineHeight = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                        if (isLateDep) {
                            Text(
                                text = "+$lateDisplayMins",
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = DelayRed,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    Text(
                        text = "· $compactTransitDur ·",
                        fontSize = timelineFontSize,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Text(
                        text = TimeFormatUtils.formatClock(predictedArrSec),
                        fontSize = timelineFontSize,
                        lineHeight = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.tertiary,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }

            // Правая колонка (одинаковая высота карточки даже при наличии бейджа пробок)
            val hasTrafficBadge = trafficWarning != null
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(if (hasTrafficBadge) 2.dp else 6.dp)
            ) {
                Text(
                    text = TimeFormatUtils.formatDuration(journey.displayedTotalDurationMinutes, s),
                    fontSize = if (hasTrafficBadge) 13.sp else 13.5.sp,
                    lineHeight = if (hasTrafficBadge) 15.sp else 16.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    softWrap = false
                )
                if (trafficWarning != null) {
                    val isDarkCard = MaterialTheme.colorScheme.background.luminance() < 0.5f
                    val warnFg = if (isDarkCard) DelayAmber else Color(0xFF9A5B00)
                    Surface(
                        shape = RoundedCornerShape(5.dp),
                        color = DelayAmber.copy(alpha = if (isDarkCard) 0.18f else 0.14f),
                        border = BorderStroke(0.7.dp, DelayAmber.copy(alpha = 0.55f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = warnFg,
                                modifier = Modifier.size(10.dp)
                            )
                            Text(
                                text = s.trafficBadgeShort,
                                fontSize = 9.sp,
                                lineHeight = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = warnFg,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                if (!ticket.hasNonZtmPksLeg) {
                    if (ticket.showSeparateRailTicketOnlyInResults) {
                        Text(
                            text = s.railTicketBadgeShort,
                            fontSize = if (hasTrafficBadge) 13.5.sp else 14.sp,
                            lineHeight = if (hasTrafficBadge) 16.sp else 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    } else {
                        Text(
                            text = ZtmTicketCalculator.formatPln(bestPricePln),
                            fontSize = if (hasTrafficBadge) 14.sp else 14.5.sp,
                            lineHeight = if (hasTrafficBadge) 16.sp else 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MinimalLineChip(
    shortName: String,
    isTram: Boolean,
    isRail: Boolean = false,
    compact: Boolean = false,
    showIcon: Boolean = true
) {
    val isNightLine = TransportMode.isNightLine(shortName)
    val isGlass = isLiquidGlassTheme
    val isZtm = isZtmPoznanTheme
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val glassPalette = LocalLiquidGlassPalette.current
    val railAccent = if (isDark) Color(0xFFFF6B6B) else Color(0xFFD32F2F)

    val containerColor = when {
        isRail -> railAccent.copy(alpha = if (isGlass) 0.24f else 0.16f)
        isGlass && isNightLine -> if (isDark) Color(0x52DCEBFF) else Color(0xE8FFFFFF)
        isGlass -> glassPalette.badgeFill
        isNightLine -> NightBusWhite
        isZtm && isTram -> ZtmPoznanGreenLight
        isZtm -> ZtmPoznanYellow
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = when {
        isRail -> railAccent
        isGlass -> if (isDark) Color.White else MaterialTheme.colorScheme.onSurface
        isNightLine -> NightBusOnWhite
        isZtm && isTram -> Color.White
        isZtm -> ZtmPoznanOnYellow
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderStroke = when {
        isRail -> BorderStroke(1.2.dp, railAccent)
        isGlass && isNightLine -> BorderStroke(1.dp, if (isDark) Color(0x94FFFFFF) else Color(0xFF9EB4CC))
        isGlass -> BorderStroke(1.dp, if (isDark) Color(0x6BE4EEFF) else Color(0xB8C7D6EA))
        isNightLine && isZtm -> BorderStroke(1.25.dp, ZtmPoznanYellow)
        isNightLine -> null
        isZtm && isTram -> BorderStroke(1.25.dp, ZtmPoznanYellow)
        isZtm -> BorderStroke(1.25.dp, ZtmPoznanGreenLight.copy(alpha = 0.65f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.6f))
    }

    val iconTint = when {
        isRail -> railAccent
        isGlass -> if (isDark) Color(0xDCE6F0FF) else MaterialTheme.colorScheme.onSurfaceVariant
        isZtm && isTram -> if (isDark) ZtmPoznanGreenDark else ZtmPoznanGreenLight
        isZtm && isDark -> ZtmPoznanYellow
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        if (showIcon) {
            Icon(
                imageVector = when {
                    isRail -> Icons.Default.Train
                    isTram -> Icons.Default.Tram
                    else -> Icons.Default.DirectionsBus
                },
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(15.dp)
            )
        }
        Surface(
            shape = RoundedCornerShape(if (isGlass) 12.dp else 10.dp),
            color = containerColor,
            border = borderStroke
        ) {
            Box(
                modifier = Modifier
                    .heightIn(min = 25.dp)
                    .widthIn(min = 30.dp)
                    .padding(
                        horizontal = if (compact) 7.5.dp else 8.dp,
                        vertical = 3.5.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = shortName,
                    fontSize = 15.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Полупрозрачный монохромный силуэт логотипа PyrTransit (картошка + геопин) без зелёного фона
 * для состояния загрузки и водяного знака в верхней области выдачи маршрутов.
 */
@Composable
private fun PyrTransitWatermark(
    pulsing: Boolean,
    modifier: Modifier = Modifier
) {
    val alpha = if (pulsing) {
        val transition = rememberInfiniteTransition(label = "pyrWatermarkPulse")
        val animated by transition.animateFloat(
            initialValue = 0.05f,
            targetValue = 0.13f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1_100, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pyrWatermarkAlpha"
        )
        animated
    } else {
        0.07f
    }

    Image(
        painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
        contentDescription = null,
        colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onSurface, BlendMode.SrcIn),
        modifier = modifier.graphicsLayer { this.alpha = alpha }
    )
}

/**
 * Определяет абсолютную дату разделителя для элемента [index] в списке маршрутов.
 * Дата каждого элемента вычисляется строго по его абсолютной [LocalDate] отправления
 * относительно [todayDate], без накопительного сдвига между элементами при скролле.
 */
internal fun resolveJourneyDayDivider(
    journeys: List<TransitJourney>,
    index: Int,
    todayDate: LocalDate
): LocalDate? {
    val journey = journeys.getOrNull(index) ?: return null
    val journeyDate = journey.resolveDepartureDate(todayDate)
    if (index == 0) {
        return journeyDate.takeIf { it != todayDate }
    }
    val prevDate = journeys[index - 1].resolveDepartureDate(todayDate)
    return journeyDate.takeIf { it != prevDate }
}

/**
 * Форматирует заголовок разделителя даты строго по абсолютной разнице дней между [todayDate] и [date].
 */
internal fun formatDayDividerTitle(
    date: LocalDate,
    todayDate: LocalDate,
    tomorrowLabel: String,
    dayAfterTomorrowLabel: String,
    localeTag: String
): String {
    val daysFromToday = ChronoUnit.DAYS.between(todayDate, date)
    val prefix = when (daysFromToday) {
        1L -> "$tomorrowLabel, "
        2L -> "$dayAfterTomorrowLabel, "
        else -> ""
    }
    val formatted = date.format(
        DateTimeFormatter.ofPattern("EEE d MMM", Locale.forLanguageTag(localeTag))
    )
    return "$prefix$formatted"
}
