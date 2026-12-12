package pl.poznan.pyrtransit.ui.home

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Directions
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.NorthWest
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Work
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.rounded.Commute
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.Train
import androidx.compose.material.icons.rounded.Tram
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.config.AppConfig
import pl.poznan.pyrtransit.data.location.CoordinateParser
import pl.poznan.pyrtransit.data.location.GpsReadiness
import pl.poznan.pyrtransit.data.local.QuickDestination
import pl.poznan.pyrtransit.data.local.QuickDestinationSlot
import pl.poznan.pyrtransit.data.local.RecentPlace
import pl.poznan.pyrtransit.data.local.RecentPlaceType
import pl.poznan.pyrtransit.data.local.SavedPlace
import pl.poznan.pyrtransit.domain.model.AddressResult
import pl.poznan.pyrtransit.domain.model.NearbyStopBoard
import pl.poznan.pyrtransit.domain.model.PlannedTime
import pl.poznan.pyrtransit.domain.model.QuickDestinationLabelResolver
import pl.poznan.pyrtransit.domain.model.RouteEndpoint
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.domain.model.TimeQueryMode
import pl.poznan.pyrtransit.ui.components.GlassCombinedClickableSurface
import pl.poznan.pyrtransit.ui.components.GlassSurface
import pl.poznan.pyrtransit.ui.components.GlassSurfaceVariant
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.LineBadge
import pl.poznan.pyrtransit.ui.components.LiquidGlassHomeBackdrop
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.components.MapLocationPickerDialog
import pl.poznan.pyrtransit.ui.components.MapPinPickerDialog
import pl.poznan.pyrtransit.ui.components.TimeFormatUtils
import pl.poznan.pyrtransit.ui.components.adaptiveDialogContainerColor
import pl.poznan.pyrtransit.ui.components.adaptiveModalScrimColor
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.navActiveTripBannerTitle
import pl.poznan.pyrtransit.ui.localization.navCountdownText
import pl.poznan.pyrtransit.ui.localization.navHeadlineArrived
import pl.poznan.pyrtransit.ui.localization.navHeadlineFinalWalk
import pl.poznan.pyrtransit.ui.localization.navPhaseTitle
import pl.poznan.pyrtransit.ui.localization.navResumeTripAction
import pl.poznan.pyrtransit.ui.theme.DelayAmber
import pl.poznan.pyrtransit.ui.theme.DelayRed
import pl.poznan.pyrtransit.ui.theme.LocalLiquidGlassPalette
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanOnYellow
import pl.poznan.pyrtransit.ui.theme.ZtmPoznanYellow
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import pl.poznan.pyrtransit.ui.theme.isZtmPoznanTheme
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onOpenRouteResults: () -> Unit,
    onOpenSyncSettings: () -> Unit,
    onOpenSettings: () -> Unit,
    onResumeLiveNavigation: () -> Unit = {},
    viewModel: HomeViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val activeNavState by viewModel.activeNavigationState.collectAsStateWithLifecycle()
    val quickDestinations by viewModel.quickDestinations.collectAsStateWithLifecycle()
    val customSavedPlaces by viewModel.customSavedPlaces.collectAsStateWithLifecycle()
    val favoriteIds by viewModel.favoriteStopIds.collectAsStateWithLifecycle()
    val tripHistory by viewModel.tripHistory.collectAsStateWithLifecycle()
    val recentPlaces by viewModel.recentPlaces.collectAsStateWithLifecycle()
    val clipboardManager = LocalClipboardManager.current
    var showAddCustomPlaceDialog by remember { mutableStateOf(false) }
    var editingCustomPlace by remember { mutableStateOf<SavedPlace?>(null) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val s = LocalStrings.current

    var pendingGpsAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var gpsDialogReadiness by remember { mutableStateOf<GpsReadiness?>(null) }
    var permissionDeniedOnce by remember { mutableStateOf(false) }

    val fromFocusRequester = remember { FocusRequester() }
    val viaFocusRequester = remember { FocusRequester() }
    val toFocusRequester = remember { FocusRequester() }

    // Автоматический перевод фокуса на поле «Через» при нажатии «+»
    LaunchedEffect(state.focusViaFieldNonce) {
        if (state.focusViaFieldNonce > 0L) {
            kotlinx.coroutines.delay(50L)
            runCatching { viaFocusRequester.requestFocus() }
        }
    }

    // Автоматический перевод фокуса ввода с поля «Откуда»/«Через» на поле «Куда», если «Куда» ещё пустое
    LaunchedEffect(state.focusToFieldNonce) {
        if (state.focusToFieldNonce > 0L) {
            runCatching { toFocusRequester.requestFocus() }
        }
    }

    fun proceedWithGpsCheck(needsGps: Boolean, onReady: () -> Unit) {
        if (!needsGps) {
            onReady()
            return
        }
        scope.launch {
            when (val readiness = viewModel.checkGpsReadiness()) {
                GpsReadiness.Ready -> {
                    gpsDialogReadiness = null
                    pendingGpsAction = null
                    onReady()
                }
                else -> {
                    pendingGpsAction = onReady
                    gpsDialogReadiness = readiness
                }
            }
        }
    }

    fun launchQuickRouteWithGps(dest: QuickDestination) {
        proceedWithGpsCheck(needsGps = true) {
            scope.launch {
                val endpoint = viewModel.resolveQuickDestinationEndpoint(dest)
                if (endpoint != null) {
                    val ok = viewModel.prepareQuickRouteToEndpointFromGps(endpoint)
                    if (ok) {
                        onOpenRouteResults()
                    } else {
                        gpsDialogReadiness = viewModel.checkGpsReadiness().let {
                            if (it == GpsReadiness.Ready) GpsReadiness.Disabled else it
                        }
                    }
                } else {
                    viewModel.openQuickDestinationEditor(dest.slot)
                }
            }
        }
    }

    val gpsResolutionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val action = pendingGpsAction
        if (result.resultCode == Activity.RESULT_OK && action != null) {
            gpsDialogReadiness = null
            pendingGpsAction = null
            scope.launch {
                if (viewModel.checkGpsReadiness() == GpsReadiness.Ready) {
                    action()
                } else {
                    gpsDialogReadiness = GpsReadiness.Disabled
                    pendingGpsAction = action
                }
            }
        }
    }

    val gpsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants.values.any { it } || viewModel.hasLocationPermission()
        val action = pendingGpsAction
        if (granted) {
            permissionDeniedOnce = false
            scope.launch {
                when (val readiness = viewModel.checkGpsReadiness()) {
                    GpsReadiness.Ready -> {
                        gpsDialogReadiness = null
                        pendingGpsAction = null
                        action?.invoke()
                    }
                    is GpsReadiness.SettingsResolvable -> {
                        gpsDialogReadiness = readiness
                        runCatching {
                            gpsResolutionLauncher.launch(
                                IntentSenderRequest.Builder(readiness.exception.resolution).build()
                            )
                        }
                    }
                    else -> {
                        gpsDialogReadiness = readiness
                    }
                }
            }
        } else {
            permissionDeniedOnce = true
            gpsDialogReadiness = GpsReadiness.PermissionMissing
        }
    }

    val isSearchMode = state.activeField != null
    val activeQuery = when (state.activeField) {
        ActiveStopField.FROM -> state.fromQuery
        ActiveStopField.VIA -> state.viaQuery
        ActiveStopField.TO -> state.toQuery
        null -> ""
    }
    var showTimePickerDialog by remember { mutableStateOf(false) }
    var mapPickerField by remember { mutableStateOf<ActiveStopField?>(null) }
    var mapPickerStops by remember { mutableStateOf<List<StopGroup>>(emptyList()) }
    LaunchedEffect(state.editingSlot, showAddCustomPlaceDialog) {
        if ((state.editingSlot != null || showAddCustomPlaceDialog) && mapPickerStops.isEmpty()) {
            mapPickerStops = viewModel.getAllStopGroupsForMap()
        }
    }

    BackHandler(enabled = isSearchMode) {
        focusManager.clearFocus()
        viewModel.dismissSuggestions()
    }

    val isGlass = isLiquidGlassTheme
    val isZtm = isZtmPoznanTheme
    val glassPalette = LocalLiquidGlassPalette.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    Box(modifier = Modifier.fillMaxSize()) {
        if (isGlass) {
            LiquidGlassHomeBackdrop()
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isGlass) Modifier else Modifier.background(MaterialTheme.colorScheme.background)
                )
        ) {
            // Верхний единый блок поиска с компактной шапкой PyrTransit (прямоугольный во всю ширину)
            GlassTopBarSurface(
                originalColor = MaterialTheme.colorScheme.surface,
                modifier = Modifier.fillMaxWidth()
            ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .animateContentSize(animationSpec = tween(220, easing = FastOutSlowInEasing))
                    .padding(start = 14.dp, end = 14.dp, top = 2.dp, bottom = 10.dp)
            ) {
                AnimatedVisibility(
                    visible = !isSearchMode,
                    enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
                            contentDescription = "PyrTransit",
                            modifier = Modifier.size(28.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "PyrTransit",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (isZtm) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = ZtmPoznanYellow
                            ) {
                                Text(
                                    text = "Bimba & Bus",
                                    fontSize = 11.sp,
                                    lineHeight = 14.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = ZtmPoznanOnYellow,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = isSearchMode,
                    enter = expandVertically(tween(200, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                    exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = {
                                focusManager.clearFocus()
                                viewModel.dismissSuggestions()
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                        }
                        Text(
                            text = when (state.activeField) {
                                ActiveStopField.FROM -> s.pointALabel
                                ActiveStopField.VIA -> s.viaLabel
                                ActiveStopField.TO, null -> s.pointBLabel
                            },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                // Поля «Откуда» и «Куда» слева + круглая кнопка смены направления (↑↓) справа по центру
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        // Поле 1: Откуда (зелёная точка)
                        GlassSurface(
                            onClick = { fromFocusRequester.requestFocus() },
                            originalShape = RoundedCornerShape(12.dp),
                            glassShape = RoundedCornerShape(16.dp),
                            originalColor = MaterialTheme.colorScheme.surfaceVariant,
                            variant = GlassSurfaceVariant.SUBTLE,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (state.fromQuery.isEmpty()) {
                                        Text(
                                            text = s.myLocationGps,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = state.fromQuery,
                                        onValueChange = viewModel::onFromQueryChange,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 14.5.sp,
                                            lineHeight = 19.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(fromFocusRequester)
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    viewModel.onFieldFocused(ActiveStopField.FROM)
                                                }
                                            }
                                    )
                                }
                                if (state.fromQuery.isNotEmpty() || state.fromEndpoint != null) {
                                    IconButton(
                                        onClick = viewModel::resetFromToGps,
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = s.resetToGpsTooltip,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (state.activeField == ActiveStopField.FROM) {
                                    IconButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            mapPickerField = ActiveStopField.FROM
                                            scope.launch {
                                                mapPickerStops = viewModel.getAllStopGroupsForMap()
                                            }
                                        },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Map,
                                            contentDescription = s.pickOnMapLabel,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }

                        // Поле «Через» (Via) между Откуда и Куда — плавно появляется по нажатию «+»
                        AnimatedVisibility(
                            visible = state.isViaVisible,
                            enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
                            exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
                        ) {
                            GlassSurface(
                                onClick = { viaFocusRequester.requestFocus() },
                                originalShape = RoundedCornerShape(12.dp),
                                glassShape = RoundedCornerShape(16.dp),
                                originalColor = MaterialTheme.colorScheme.surfaceVariant,
                                variant = GlassSurfaceVariant.SUBTLE,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 40.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.secondary)
                                    )
                                    Box(
                                        modifier = Modifier.weight(1f),
                                        contentAlignment = Alignment.CenterStart
                                    ) {
                                        if (state.viaQuery.isEmpty()) {
                                            Text(
                                                text = s.viaPlaceholder,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        BasicTextField(
                                            value = state.viaQuery,
                                            onValueChange = viewModel::onViaQueryChange,
                                            singleLine = true,
                                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                fontSize = 14.5.sp,
                                                lineHeight = 19.sp,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                fontWeight = FontWeight.Medium
                                            ),
                                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .focusRequester(viaFocusRequester)
                                                .onFocusChanged { focusState ->
                                                    if (focusState.isFocused) {
                                                        viewModel.onFieldFocused(ActiveStopField.VIA)
                                                    }
                                                }
                                        )
                                    }
                                    if (state.viaQuery.isNotEmpty() || state.viaEndpoint != null) {
                                        IconButton(
                                            onClick = viewModel::clearViaStop,
                                            modifier = Modifier.size(24.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Close,
                                                contentDescription = s.clear,
                                                modifier = Modifier.size(16.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    if (state.activeField == ActiveStopField.VIA) {
                                        IconButton(
                                            onClick = {
                                                focusManager.clearFocus()
                                                mapPickerField = ActiveStopField.VIA
                                                scope.launch {
                                                    mapPickerStops = viewModel.getAllStopGroupsForMap()
                                                }
                                            },
                                            modifier = Modifier.size(26.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Outlined.Map,
                                                contentDescription = s.pickOnMapLabel,
                                                modifier = Modifier.size(18.dp),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        // Поле 2: Куда (янтарная точка) + иконка карты (в режиме поиска)
                        GlassSurface(
                            onClick = { toFocusRequester.requestFocus() },
                            originalShape = RoundedCornerShape(12.dp),
                            glassShape = RoundedCornerShape(16.dp),
                            originalColor = MaterialTheme.colorScheme.surfaceVariant,
                            variant = GlassSurfaceVariant.SUBTLE,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 40.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary)
                                )
                                Box(
                                    modifier = Modifier.weight(1f),
                                    contentAlignment = Alignment.CenterStart
                                ) {
                                    if (state.toQuery.isEmpty()) {
                                        Text(
                                            text = s.chooseStopPlaceholder,
                                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.5.sp, lineHeight = 19.sp),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    BasicTextField(
                                        value = state.toQuery,
                                        onValueChange = viewModel::onToQueryChange,
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                            fontSize = 14.5.sp,
                                            lineHeight = 19.sp,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .focusRequester(toFocusRequester)
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) {
                                                    viewModel.onFieldFocused(ActiveStopField.TO)
                                                }
                                            }
                                    )
                                }
                                if (state.toQuery.isNotEmpty() || state.toEndpoint != null) {
                                    IconButton(
                                        onClick = viewModel::clearToStop,
                                        modifier = Modifier.size(24.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.Close,
                                            contentDescription = s.clear,
                                            modifier = Modifier.size(16.dp),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                if (state.activeField == ActiveStopField.TO) {
                                    IconButton(
                                        onClick = {
                                            focusManager.clearFocus()
                                            mapPickerField = ActiveStopField.TO
                                            scope.launch {
                                                mapPickerStops = viewModel.getAllStopGroupsForMap()
                                            }
                                        },
                                        modifier = Modifier.size(26.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Map,
                                            contentDescription = s.pickOnMapLabel,
                                            modifier = Modifier.size(18.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    // Правая колонка: круглая кнопка реверса (⇅) и прямо под ней кнопка «+» / «×» для поля «Через»
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val canSwap = state.fromEndpoint != null || state.toEndpoint != null
                        GlassSurface(
                            onClick = viewModel::swapFromAndTo,
                            enabled = canSwap,
                            originalShape = CircleShape,
                            glassShape = CircleShape,
                            originalColor = MaterialTheme.colorScheme.surfaceVariant,
                            variant = GlassSurfaceVariant.SUBTLE,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.SwapVert,
                                    contentDescription = s.swapTooltip,
                                    modifier = Modifier.size(20.dp),
                                    tint = if (canSwap) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                    }
                                )
                            }
                        }

                        GlassSurface(
                            onClick = {
                                if (state.isViaVisible) {
                                    if (state.activeField == ActiveStopField.VIA) {
                                        focusManager.clearFocus()
                                    }
                                    viewModel.hideAndClearViaField()
                                } else {
                                    viewModel.showViaField()
                                }
                            },
                            originalShape = CircleShape,
                            glassShape = CircleShape,
                            originalColor = MaterialTheme.colorScheme.surfaceVariant,
                            variant = GlassSurfaceVariant.SUBTLE,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (state.isViaVisible) Icons.Default.Close else Icons.Default.Add,
                                    contentDescription = if (state.isViaVisible) s.removeViaTooltip else s.addViaTooltip,
                                    modifier = Modifier.size(20.dp),
                                    tint = if (state.isViaVisible) {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    } else {
                                        MaterialTheme.colorScheme.primary
                                    }
                                )
                            }
                        }
                    }
                }

                // Нижняя строка капсул: Время отправления/прибытия (18:10 ▾) + Опции ⚙
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val timeChipText = if (state.plannedTime.isNow) {
                        s.nowLabel
                    } else {
                        val today = LocalDate.now(ZoneId.of("Europe/Warsaw"))
                        val selectedDate = state.plannedTime.resolveDate(today)
                        val dateLabel = when (selectedDate) {
                            today -> ""
                            today.plusDays(1) -> "${s.tomorrowLabel}, "
                            today.plusDays(2) -> "${s.dayAfterTomorrowLabel}, "
                            else -> "${selectedDate.format(DateTimeFormatter.ofPattern("dd.MM"))}, "
                        }
                        val clock = TimeFormatUtils.formatClock(
                            state.plannedTime.timeSec ?: LocalTime.now(ZoneId.of("Europe/Warsaw")).toSecondOfDay()
                        )
                        val modePrefix = if (state.plannedTime.mode == TimeQueryMode.ARRIVE_BY) {
                            "${s.arriveByLabel} "
                        } else {
                            ""
                        }
                        "$modePrefix$dateLabel$clock"
                    }

                    GlassSurface(
                        onClick = { showTimePickerDialog = true },
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .height(34.dp),
                        originalShape = RoundedCornerShape(50),
                        glassShape = RoundedCornerShape(50),
                        originalColor = MaterialTheme.colorScheme.surfaceVariant,
                        variant = GlassSurfaceVariant.SUBTLE
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Schedule,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = timeChipText,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Spacer(Modifier.width(8.dp))

                    GlassSurface(
                        onClick = onOpenSettings,
                        modifier = Modifier.height(34.dp),
                        originalShape = RoundedCornerShape(50),
                        glassShape = RoundedCornerShape(50),
                        originalColor = MaterialTheme.colorScheme.surfaceVariant,
                        variant = GlassSurfaceVariant.SUBTLE
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxHeight()
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = s.optionsLabel,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontSize = 13.sp,
                                    lineHeight = 16.sp
                                ),
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                softWrap = false
                            )
                            Box {
                                Icon(
                                    imageVector = Icons.Default.Tune,
                                    contentDescription = s.tripFiltersTooltip,
                                    modifier = Modifier.size(16.dp)
                                )
                                if (state.hasActiveFilters) {
                                    Box(
                                        modifier = Modifier
                                            .size(7.dp)
                                            .align(Alignment.TopEnd)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.error)
                                    )
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(
                    visible = state.toEndpoint != null && !isSearchMode,
                    enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(200)),
                    exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
                ) {
                    Button(
                        onClick = {
                            val target = state.toEndpoint ?: return@Button
                            focusManager.clearFocus()
                            proceedWithGpsCheck(needsGps = state.fromEndpoint == null) {
                                viewModel.prepareRouteSearch(target)
                                onOpenRouteResults()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(44.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Directions,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = s.buildRoute,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontSize = 15.sp,
                                lineHeight = 19.sp
                            ),
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
                }
            }
        }
        if (!isGlass && !isZtm) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }

        // Плашка возврата в активную поездку «Еду» прямо под поиском
        val activeJourney = activeNavState.journey
        AnimatedVisibility(
            visible = !isSearchMode && activeNavState.isActive && activeJourney != null,
            enter = expandVertically(tween(220, easing = FastOutSlowInEasing)) + fadeIn(tween(180)),
            exit = shrinkVertically(tween(180, easing = FastOutSlowInEasing)) + fadeOut(tween(140))
        ) {
            if (activeJourney != null) {
                val activeLeg = activeJourney.transitLegs.getOrNull(activeNavState.currentTransitLegIndex)
                val destName = activeJourney.transitLegs.lastOrNull()?.alightingStop?.stopName
                    ?: s.navHeadlineFinalWalk
                val countdown = s.navCountdownText(activeNavState.countdownMinutes)
                Surface(
                    onClick = onResumeLiveNavigation,
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (activeLeg != null) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.primary)
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = activeLeg.routeShortName,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "${s.navActiveTripBannerTitle} • $destName",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${s.navPhaseTitle(activeNavState.phase)} • $countdown",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Button(
                            onClick = onResumeLiveNavigation,
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = s.navResumeTripAction,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Основное содержимое ниже поиска:
        // в режиме поиска — чистый плоский список с первой позиции (без карточек и лишних отступов),
        // в режиме покоя — Быстрые маршруты и История поездок поверх монохромного водяного знака логотипа (или карты в Liquid Glass).
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(
                    when {
                        isGlass && isSearchMode -> glassPalette.glassDialogContainer
                        isGlass -> Color.Transparent
                        isSearchMode -> MaterialTheme.colorScheme.surface
                        else -> MaterialTheme.colorScheme.background
                    }
                )
        ) {
            if (!isSearchMode && !isGlass) {
                val isDarkBackground = MaterialTheme.colorScheme.background.luminance() < 0.5f
                Image(
                    painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.onBackground, BlendMode.SrcIn),
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(220.dp)
                        .graphicsLayer { alpha = if (isDarkBackground) 0.045f else 0.04f }
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (isGlass) Modifier.navigationBarsPadding() else Modifier),
                contentPadding = if (isSearchMode) {
                    PaddingValues(bottom = floatingBottom)
                } else {
                    PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 16.dp + floatingBottom)
                },
                verticalArrangement = if (isSearchMode) Arrangement.spacedBy(0.dp) else Arrangement.spacedBy(16.dp)
            ) {
            // Если база пуста в режиме поиска
            if (isSearchMode && state.scheduleCheckCompleted && !state.graphReady) {
                item(key = "schedule_empty_search") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = s.scheduleNotLoadedTitle,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = s.scheduleNotLoadedBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(onClick = onOpenSyncSettings) {
                            Text(s.openSync)
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
            }

            // Вспомогательные коллбеки выбора точки (с автопереводом фокуса «Откуда» → «Через» → «Куда»)
            val excludedOtherNames = when (state.activeField) {
                ActiveStopField.FROM -> listOfNotNull(state.viaEndpoint, state.toEndpoint)
                ActiveStopField.VIA -> listOfNotNull(state.fromEndpoint, state.toEndpoint)
                ActiveStopField.TO -> listOfNotNull(state.fromEndpoint, state.viaEndpoint)
                null -> emptyList()
            }.map { it.displayName.trim().lowercase() }.toSet()
            val visibleRecentPlaces = if (excludedOtherNames.isNotEmpty()) {
                recentPlaces.filterNot { it.title.trim().lowercase() in excludedOtherNames }
            } else {
                recentPlaces
            }

            fun onSelectStopForActiveField(group: StopGroup) {
                when (state.activeField) {
                    ActiveStopField.FROM -> {
                        val willAutoFocusNext = (state.isViaVisible && state.viaEndpoint == null) || state.toEndpoint == null
                        if (!willAutoFocusNext) focusManager.clearFocus()
                        viewModel.selectFromStop(group)
                    }
                    ActiveStopField.VIA -> {
                        if (state.toEndpoint != null) focusManager.clearFocus()
                        viewModel.selectViaStop(group)
                    }
                    ActiveStopField.TO -> {
                        focusManager.clearFocus()
                        if (viewModel.selectToStop(group)) {
                            if (!state.isViaVisible || state.viaEndpoint != null) {
                                proceedWithGpsCheck(needsGps = state.fromEndpoint == null) {
                                    viewModel.prepareRouteSearch(RouteEndpoint.Stop(group))
                                    onOpenRouteResults()
                                }
                            }
                        }
                    }
                    null -> Unit
                }
            }

            fun onSelectAddressForActiveField(address: AddressResult) {
                when (state.activeField) {
                    ActiveStopField.FROM -> {
                        val willAutoFocusNext = (state.isViaVisible && state.viaEndpoint == null) || state.toEndpoint == null
                        if (!willAutoFocusNext) focusManager.clearFocus()
                        viewModel.selectFromAddress(address)
                    }
                    ActiveStopField.VIA -> {
                        if (state.toEndpoint != null) focusManager.clearFocus()
                        viewModel.selectViaAddress(address)
                    }
                    ActiveStopField.TO -> {
                        focusManager.clearFocus()
                        viewModel.selectToAddress(address)
                        if (!state.isViaVisible || state.viaEndpoint != null) {
                            proceedWithGpsCheck(needsGps = state.fromEndpoint == null) {
                                viewModel.prepareRouteSearch(RouteEndpoint.Address(address))
                                onOpenRouteResults()
                            }
                        }
                    }
                    null -> Unit
                }
            }

            fun onPickRecentPlaceForActiveField(place: RecentPlace) {
                when (place.type) {
                    RecentPlaceType.STOP -> {
                        val asGroup = StopGroup(
                            displayName = place.title,
                            primaryStopId = place.stopId ?: place.id,
                            stopIds = listOf(place.stopId ?: place.id),
                            zones = place.zones,
                            platformCount = place.platformCount,
                            latitude = place.latitude,
                            longitude = place.longitude
                        )
                        onSelectStopForActiveField(asGroup)
                    }
                    RecentPlaceType.ADDRESS -> {
                        val asAddress = AddressResult(
                            id = place.id,
                            displayName = place.title,
                            subtitle = place.subtitle.ifBlank { "Poznań" },
                            latitude = place.latitude,
                            longitude = place.longitude,
                            isPoi = place.isPoi
                        )
                        onSelectAddressForActiveField(asAddress)
                    }
                }
            }

            // 1. Пустой поиск (0–1 символ): «Моё местоположение» (для Откуда) + хронологический список RecentPlaces
            if (isSearchMode && activeQuery.trim().length < 2) {
                if (state.activeField == ActiveStopField.FROM) {
                    item(key = "use_gps_origin_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (state.toEndpoint != null) focusManager.clearFocus()
                                    viewModel.selectFromGps()
                                }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.MyLocation,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = s.myLocationGps,
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                    }
                }

                if (visibleRecentPlaces.isNotEmpty()) {
                    item(key = "recent_places_flat_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = s.recentPlacesTitle,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = viewModel::clearRecentStops) {
                                Text(s.clearHistory, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                    items(
                        items = visibleRecentPlaces.take(12),
                        key = { "recent_flat_${it.id}" }
                    ) { place ->
                        RecentPlaceSearchRow(
                            place = place,
                            isFrequentBadge = false,
                            onClick = { onPickRecentPlaceForActiveField(place) },
                            onDelete = { viewModel.removeRecentPlace(place.id) },
                            onAutofill = null
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }
            }

            // 2. Поиск при вводе >= 2 символов: единый плоский список (сначала совпавшие частые места!)
            if (isSearchMode && activeQuery.trim().length >= 2) {
                val looksLikeAddress = activeQuery.any { it.isDigit() }
                val visibleStops = if (state.addressResults.isNotEmpty() || looksLikeAddress) {
                    state.searchResults.take(8)
                } else {
                    state.searchResults
                }

                // 2а. Самые первые — совпадения из популярных/часто используемых остановок и адресов
                items(
                    items = state.matchedFrequentPlaces,
                    key = { "freq_match_${it.id}" }
                ) { place ->
                    RecentPlaceSearchRow(
                        place = place,
                        isFrequentBadge = true,
                        onClick = { onPickRecentPlaceForActiveField(place) },
                        onDelete = null,
                        onAutofill = { viewModel.fillActiveQuery(place.title) }
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                }

                // 2б. Если введён номер дома — сначала адреса FTS5, затем остановки GTFS; иначе наоборот
                if (looksLikeAddress) {
                    items(
                        items = state.addressResults,
                        key = { "addr_top_${it.id}" }
                    ) { address ->
                        AddressSearchRow(
                            address = address,
                            onClick = { onSelectAddressForActiveField(address) },
                            onAutofill = { viewModel.fillActiveQuery(address.displayName) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                    items(
                        items = visibleStops,
                        key = { "stop_after_addr_${it.primaryStopId}" }
                    ) { group ->
                        StopGroupSearchRow(
                            group = group,
                            isFavorite = group.primaryStopId in favoriteIds,
                            onClick = { onSelectStopForActiveField(group) },
                            onToggleFavorite = { viewModel.toggleFavoriteStop(group.primaryStopId) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                } else {
                    items(
                        items = visibleStops,
                        key = { "stop_top_${it.primaryStopId}" }
                    ) { group ->
                        StopGroupSearchRow(
                            group = group,
                            isFavorite = group.primaryStopId in favoriteIds,
                            onClick = { onSelectStopForActiveField(group) },
                            onToggleFavorite = { viewModel.toggleFavoriteStop(group.primaryStopId) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                    items(
                        items = state.addressResults,
                        key = { "addr_after_stop_${it.id}" }
                    ) { address ->
                        AddressSearchRow(
                            address = address,
                            onClick = { onSelectAddressForActiveField(address) },
                            onAutofill = { viewModel.fillActiveQuery(address.displayName) }
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                    }
                }

                if (state.isSearchingAddresses) {
                    item(key = "addr_loading_row") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = s.addressesSectionTitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            // Основное меню (режим покоя: скрывается при фокусе на поиске)
            if (!isSearchMode) {
                // 1. Быстрые маршруты (Домой / В центр / На работу + компактная карточка «+» и пользовательские метки)
                item(key = "home_quick_routes") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            quickDestinations.forEach { dest ->
                                val localizedTitle = QuickDestinationLabelResolver.resolveQuickTileTitle(
                                    destination = dest,
                                    localizedHome = s.quickHome,
                                    localizedWork = s.quickWork,
                                    localizedCenter = s.quickCenter
                                )
                                QuickDestinationCard(
                                    destination = dest.copy(title = localizedTitle),
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                    onClick = { launchQuickRouteWithGps(dest) },
                                    onLongClick = { viewModel.openQuickDestinationEditor(dest.slot) }
                                )
                            }
                            GlassSurface(
                                onClick = {
                                    editingCustomPlace = null
                                    showAddCustomPlaceDialog = true
                                },
                                originalShape = RoundedCornerShape(14.dp),
                                glassShape = RoundedCornerShape(22.dp),
                                originalColor = MaterialTheme.colorScheme.surface,
                                originalBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .width(42.dp)
                                    .fillMaxHeight()
                            ) {
                                Box(
                                    modifier = Modifier.fillMaxSize(),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = s.addSavedPlaceTitle,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        }
                        if (customSavedPlaces.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                customSavedPlaces.chunked(2).forEach { rowItems ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        rowItems.forEach { place ->
                                            GlassCombinedClickableSurface(
                                                originalShape = RoundedCornerShape(14.dp),
                                                glassShape = RoundedCornerShape(22.dp),
                                                originalColor = MaterialTheme.colorScheme.surface,
                                                originalBorder = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant),
                                                modifier = Modifier.weight(1f),
                                                onClick = {
                                                    val endpoint = viewModel.resolveSavedPlaceEndpoint(place)
                                                    proceedWithGpsCheck(needsGps = state.fromEndpoint == null) {
                                                        viewModel.prepareRouteSearch(endpoint)
                                                        onOpenRouteResults()
                                                    }
                                                },
                                                onLongClick = {
                                                    editingCustomPlace = place
                                                    showAddCustomPlaceDialog = true
                                                }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Default.Place,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.tertiary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = QuickDestinationLabelResolver.resolveCustomPlaceTitle(place),
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            fontWeight = FontWeight.SemiBold,
                                                            color = MaterialTheme.colorScheme.onSurface,
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        if (place.subtitle.isNotBlank()) {
                                                            Text(
                                                                text = place.subtitle,
                                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                maxLines = 1,
                                                                overflow = TextOverflow.Ellipsis
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        if (rowItems.size == 1) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Ваши маршруты (История поездок в стиле Jakdojade с зелёной/синей точкой)
                if (tripHistory.isNotEmpty()) {
                    item {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = s.tripHistoryTitle,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                TextButton(onClick = viewModel::clearTripHistory) {
                                    Text(s.clearHistory)
                                }
                            }
                            GlassSurface(
                                originalShape = RoundedCornerShape(16.dp),
                                glassShape = RoundedCornerShape(24.dp),
                                originalColor = MaterialTheme.colorScheme.surface,
                                originalBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Column {
                                    tripHistory.forEachIndexed { idx, item ->
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    val historyUsesGps = item.fromStopId.isNullOrBlank() && item.fromLat == null
                                                    proceedWithGpsCheck(needsGps = historyUsesGps) {
                                                        viewModel.prepareRouteFromHistory(item)
                                                        onOpenRouteResults()
                                                    }
                                                }
                                                .padding(start = 14.dp, end = 4.dp, top = 12.dp, bottom = 12.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                                        ) {
                                            Column(
                                                horizontalAlignment = Alignment.CenterHorizontally,
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(9.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.primary)
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .width(2.dp)
                                                        .height(14.dp)
                                                        .background(MaterialTheme.colorScheme.outline)
                                                )
                                                Box(
                                                    modifier = Modifier
                                                        .size(9.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.tertiary)
                                                )
                                            }
                                            Column(
                                                modifier = Modifier.weight(1f),
                                                verticalArrangement = Arrangement.spacedBy(2.dp)
                                            ) {
                                                Text(
                                                    text = item.fromName ?: s.myLocation,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (!item.viaName.isNullOrBlank()) {
                                                    Text(
                                                        text = "${s.viaLabel}: ${item.viaName}",
                                                        style = MaterialTheme.typography.labelMedium,
                                                        color = MaterialTheme.colorScheme.secondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                                Text(
                                                    text = item.toName,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(onClick = { viewModel.removeTripHistory(item.id) }) {
                                                Icon(
                                                    imageVector = Icons.Default.Close,
                                                    contentDescription = s.clear,
                                                    modifier = Modifier.size(18.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        if (idx < tripHistory.lastIndex) {
                                            HorizontalDivider(
                                                modifier = Modifier.padding(horizontal = 14.dp),
                                                color = MaterialTheme.colorScheme.outlineVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // Если база расписаний ещё не загружена или устарела — показываем подсказку синхронизации
                if (state.scheduleCheckCompleted && !state.graphReady) {
                    item {
                        GlassSurface(
                            originalShape = RoundedCornerShape(16.dp),
                            glassShape = RoundedCornerShape(24.dp),
                            originalColor = MaterialTheme.colorScheme.surface,
                            originalBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = s.scheduleNotLoadedTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = s.scheduleNotLoadedBody,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                TextButton(onClick = onOpenSyncSettings) {
                                    Text(s.openSync)
                                }
                            }
                        }
                    }
                }
            }
            }
        }
        }
    }

    // Диалог выбора остановки или точки на карте
    val pickerField = mapPickerField
    if (pickerField != null) {
        val initLat = state.userLocation?.latitude ?: AppConfig.POZNAN_CENTER_LAT
        val initLon = state.userLocation?.longitude ?: AppConfig.POZNAN_CENTER_LON
        MapLocationPickerDialog(
            title = when (pickerField) {
                ActiveStopField.FROM -> s.pointALabel
                ActiveStopField.VIA -> s.viaLabel
                ActiveStopField.TO -> s.pointBLabel
            },
            localMapFile = remember { viewModel.getLocalMapFile() },
            initialLat = initLat,
            initialLon = initLon,
            stopGroups = mapPickerStops,
            onReverseGeocode = { lat, lon ->
                viewModel.reverseGeocodeLocation(lat, lon, mapPickerStops)
            },
            onPickStop = { group ->
                mapPickerField = null
                when (pickerField) {
                    ActiveStopField.FROM -> viewModel.selectFromStop(group)
                    ActiveStopField.VIA -> viewModel.selectViaStop(group)
                    ActiveStopField.TO -> {
                        if (viewModel.selectToStop(group)) {
                            if (!state.isViaVisible || state.viaEndpoint != null) {
                                proceedWithGpsCheck(needsGps = state.fromEndpoint == null) {
                                    viewModel.prepareRouteSearch(RouteEndpoint.Stop(group))
                                    onOpenRouteResults()
                                }
                            }
                        }
                    }
                }
            },
            onPickLocation = { addr ->
                mapPickerField = null
                when (pickerField) {
                    ActiveStopField.FROM -> viewModel.selectFromAddress(addr)
                    ActiveStopField.VIA -> viewModel.selectViaAddress(addr)
                    ActiveStopField.TO -> {
                        viewModel.selectToAddress(addr)
                        if (!state.isViaVisible || state.viaEndpoint != null) {
                            proceedWithGpsCheck(needsGps = state.fromEndpoint == null) {
                                viewModel.prepareRouteSearch(RouteEndpoint.Address(addr))
                                onOpenRouteResults()
                            }
                        }
                    }
                }
            },
            onDismiss = { mapPickerField = null }
        )
    }

    // Диалог строгой проверки GPS при поиске от «Моё местоположение»
    val activeGpsDialog = gpsDialogReadiness
    if (activeGpsDialog != null) {
        val bodyText = when (activeGpsDialog) {
            GpsReadiness.PermissionMissing -> s.gpsPermissionRequiredBody
            is GpsReadiness.SettingsResolvable, GpsReadiness.Disabled -> s.gpsDisabledBody
            GpsReadiness.Ready -> s.gpsUnavailableBody
        }
        AlertDialog(
            onDismissRequest = {
                gpsDialogReadiness = null
                pendingGpsAction = null
            },
            containerColor = adaptiveDialogContainerColor(),
            titleContentColor = MaterialTheme.colorScheme.onSurface,
            textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = RoundedCornerShape(28.dp),
            icon = {
                Icon(
                    imageVector = Icons.Default.LocationOn,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = { Text(s.gpsRequiredTitle, fontWeight = FontWeight.Bold) },
            text = { Text(bodyText, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Button(
                    onClick = {
                        when (activeGpsDialog) {
                            GpsReadiness.PermissionMissing -> {
                                if (permissionDeniedOnce) {
                                    runCatching {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                                Uri.fromParts("package", context.packageName, null)
                                            )
                                        )
                                    }
                                    gpsDialogReadiness = null
                                } else {
                                    gpsPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                }
                            }
                            is GpsReadiness.SettingsResolvable -> {
                                runCatching {
                                    gpsResolutionLauncher.launch(
                                        IntentSenderRequest.Builder(activeGpsDialog.exception.resolution).build()
                                    )
                                }.onFailure {
                                    runCatching {
                                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                    }
                                }
                            }
                            GpsReadiness.Disabled, GpsReadiness.Ready -> {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                }
                                gpsDialogReadiness = null
                            }
                        }
                    }
                ) {
                    Text(
                        text = if (activeGpsDialog == GpsReadiness.PermissionMissing && permissionDeniedOnce) {
                            s.openAppSettingsAction
                        } else {
                            s.enableGpsAction
                        }
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        gpsDialogReadiness = null
                        pendingGpsAction = null
                        fromFocusRequester.requestFocus()
                    }
                ) {
                    Text(s.enterStartStopManually)
                }
            }
        )
    }

    // Диалог планирования времени отправления / прибытия
    if (showTimePickerDialog) {
        PlanTimeDialog(
            initial = state.plannedTime,
            onDismiss = { showTimePickerDialog = false },
            onResetNow = {
                viewModel.resetPlannedTimeToNow()
                showTimePickerDialog = false
            },
            onConfirm = { planned ->
                viewModel.setPlannedTime(planned)
                showTimePickerDialog = false
            }
        )
    }

    // Интерактивный выбор точки на карте для быстрого слота («Домой» / «В центр» / «На работу»)
    val editingSlot = state.editingSlot
    if (editingSlot != null) {
        val slotTitle = when (editingSlot) {
            QuickDestinationSlot.HOME -> s.quickHome
            QuickDestinationSlot.CENTER -> s.quickCenter
            QuickDestinationSlot.WORK -> s.quickWork
        }
        val currentSlotSaved = remember(editingSlot, quickDestinations) {
            quickDestinations.firstOrNull { it.slot == editingSlot }?.savedPlace
        }
        val hasSavedCoords = currentSlotSaved != null &&
            (currentSlotSaved.latitude != 0.0 || currentSlotSaved.longitude != 0.0)
        val initLat = if (hasSavedCoords) {
            currentSlotSaved!!.latitude
        } else {
            state.userLocation?.latitude ?: AppConfig.POZNAN_CENTER_LAT
        }
        val initLon = if (hasSavedCoords) {
            currentSlotSaved!!.longitude
        } else {
            state.userLocation?.longitude ?: AppConfig.POZNAN_CENTER_LON
        }

        MapPinPickerDialog(
            title = s.stopForSlotTitle(slotTitle),
            localMapFile = remember { viewModel.getLocalMapFile() },
            initialLat = initLat,
            initialLon = initLon,
            initialName = currentSlotSaved?.title?.takeIf { it.isNotBlank() }.orEmpty(),
            stopGroups = mapPickerStops,
            onReverseGeocode = { lat, lon ->
                viewModel.reverseGeocodeLocation(lat, lon, mapPickerStops)
            },
            onSearchAddresses = { query -> viewModel.searchAddressesForMapPicker(query) },
            onSearchStops = { query -> viewModel.searchStopsForMapPicker(query) },
            onRequestMyLocation = { viewModel.fetchCurrentGpsPair() },
            onSave = { selection ->
                val snapped = selection.snappedStop
                if (snapped != null && selection.name.equals(snapped.displayName, ignoreCase = true)) {
                    viewModel.assignQuickDestination(editingSlot, snapped)
                } else {
                    viewModel.assignQuickDestinationCoordinates(
                        slot = editingSlot,
                        customTitle = selection.name,
                        latitude = selection.latitude,
                        longitude = selection.longitude,
                        subtitle = selection.subtitle
                    )
                }
            },
            onDismiss = viewModel::closeQuickDestinationEditor
        )
    }

    // Интерактивный выбор точки на карте для пользовательской метки («Новая метка» / редактирование)
    if (showAddCustomPlaceDialog) {
        val initialPlace = editingCustomPlace
        val initLat = initialPlace?.latitude ?: state.userLocation?.latitude ?: AppConfig.POZNAN_CENTER_LAT
        val initLon = initialPlace?.longitude ?: state.userLocation?.longitude ?: AppConfig.POZNAN_CENTER_LON

        MapPinPickerDialog(
            title = if (initialPlace == null) s.addSavedPlaceTitle else s.editSavedPlaceTitle,
            localMapFile = remember { viewModel.getLocalMapFile() },
            initialLat = initLat,
            initialLon = initLon,
            initialName = initialPlace?.title.orEmpty(),
            stopGroups = mapPickerStops,
            onReverseGeocode = { lat, lon ->
                viewModel.reverseGeocodeLocation(lat, lon, mapPickerStops)
            },
            onSearchAddresses = { query -> viewModel.searchAddressesForMapPicker(query) },
            onSearchStops = { query -> viewModel.searchStopsForMapPicker(query) },
            onRequestMyLocation = { viewModel.fetchCurrentGpsPair() },
            onSave = { selection ->
                viewModel.saveCustomSavedPlace(
                    title = selection.name,
                    latitude = selection.latitude,
                    longitude = selection.longitude,
                    subtitle = selection.subtitle,
                    previousTitle = initialPlace?.title
                )
                showAddCustomPlaceDialog = false
                editingCustomPlace = null
            },
            onDelete = if (initialPlace != null) {
                {
                    viewModel.deleteCustomSavedPlace(initialPlace.title)
                    showAddCustomPlaceDialog = false
                    editingCustomPlace = null
                }
            } else {
                null
            },
            onDismiss = {
                showAddCustomPlaceDialog = false
                editingCustomPlace = null
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlanTimeDialog(
    initial: PlannedTime,
    onDismiss: () -> Unit,
    onResetNow: () -> Unit,
    onConfirm: (PlannedTime) -> Unit
) {
    val s = LocalStrings.current
    val warsawZone = remember { ZoneId.of("Europe/Warsaw") }
    val today = remember { LocalDate.now(warsawZone) }
    val now = remember { LocalTime.now(warsawZone) }
    val initialMinutes = (initial.timeSec ?: now.toSecondOfDay()) / 60
    val initialDate = initial.resolveDate(today)

    val dateOptions = remember(today) {
        (0..14).map { today.plusDays(it.toLong()) }
    }
    val locale = remember(s.localeTag) { Locale.forLanguageTag(s.localeTag) }
    val wheelDateFmt = remember(locale) { DateTimeFormatter.ofPattern("EEE d MMM", locale) }
    val dateLabels = remember(dateOptions, s.todayLabel, wheelDateFmt) {
        dateOptions.mapIndexed { idx, date ->
            if (idx == 0) {
                s.todayLabel
            } else {
                date.format(wheelDateFmt).replaceFirstChar { it.titlecase(locale) }
            }
        }
    }
    val hourLabels = remember { (0..23).map { String.format(Locale.US, "%02d", it) } }
    val minuteLabels = remember { (0..59).map { String.format(Locale.US, "%02d", it) } }

    var mode by remember { mutableStateOf(initial.mode) }
    var selectedDateIdx by remember {
        mutableIntStateOf(dateOptions.indexOf(initialDate).coerceIn(0, dateOptions.lastIndex))
    }
    var selectedHour by remember { mutableIntStateOf((initialMinutes / 60) % 24) }
    var selectedMinute by remember { mutableIntStateOf(initialMinutes % 60) }

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val isGlass = isLiquidGlassTheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = adaptiveDialogContainerColor(),
        contentColor = MaterialTheme.colorScheme.onSurface,
        scrimColor = adaptiveModalScrimColor(),
        shape = RoundedCornerShape(
            topStart = if (isGlass) 28.dp else 24.dp,
            topEnd = if (isGlass) 28.dp else 24.dp
        ),
        dragHandle = null
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Верхняя строка: [ Отправление | Прибытие ] + Сбросить (адаптивно под узкие экраны и RU/UK/DE)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    modifier = Modifier.weight(1f, fill = false),
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Row(modifier = Modifier.padding(3.dp)) {
                        listOf(
                            TimeQueryMode.DEPART_AT to s.departAtLabel,
                            TimeQueryMode.ARRIVE_BY to s.arriveByLabel
                        ).forEach { (tabMode, tabLabel) ->
                            val selected = mode == tabMode
                            Surface(
                                onClick = { mode = tabMode },
                                shape = RoundedCornerShape(50),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.background
                                } else {
                                    androidx.compose.ui.graphics.Color.Transparent
                                }
                            ) {
                                Text(
                                    text = tabLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onBackground
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    text = s.resetLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onResetNow)
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }

            // 3 барабана (Дата | Часы | Минуты) с общей центральной подсветкой как в Jakdojade
            val itemHeight = 44.dp
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight * 5),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(itemHeight),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.75f)
                ) {}

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    WheelPickerColumn(
                        items = dateLabels,
                        initialIndex = selectedDateIdx,
                        onSelectedIndexChange = { selectedDateIdx = it },
                        itemHeight = itemHeight,
                        modifier = Modifier.weight(1.75f)
                    )
                    WheelPickerColumn(
                        items = hourLabels,
                        initialIndex = selectedHour,
                        onSelectedIndexChange = { selectedHour = it },
                        itemHeight = itemHeight,
                        modifier = Modifier.weight(0.75f)
                    )
                    WheelPickerColumn(
                        items = minuteLabels,
                        initialIndex = selectedMinute,
                        onSelectedIndexChange = { selectedMinute = it },
                        itemHeight = itemHeight,
                        modifier = Modifier.weight(0.75f)
                    )
                }
            }

            // Кнопки Сохранить + Отменить
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val pickedDate = dateOptions.getOrElse(selectedDateIdx) { today }
                        val epochDay = if (pickedDate == today) null else pickedDate.toEpochDay()
                        onConfirm(
                            PlannedTime(
                                mode = mode,
                                timeSec = selectedHour * 3600 + selectedMinute * 60,
                                dateEpochDay = epochDay
                            )
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text(
                        text = s.saveLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = s.cancelLabel,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun WheelPickerColumn(
    items: List<String>,
    initialIndex: Int,
    onSelectedIndexChange: (Int) -> Unit,
    itemHeight: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    val safeInitial = initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = safeInitial)
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    val scope = rememberCoroutineScope()

    val centerIndex by remember {
        derivedStateOf {
            val layoutInfo = listState.layoutInfo
            val viewportCenter = (layoutInfo.viewportStartOffset + layoutInfo.viewportEndOffset) / 2
            layoutInfo.visibleItemsInfo
                .minByOrNull { kotlin.math.abs((it.offset + it.size / 2) - viewportCenter) }
                ?.index
                ?.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                ?: safeInitial
        }
    }

    LaunchedEffect(listState) {
        snapshotFlow { centerIndex }.collect { idx ->
            onSelectedIndexChange(idx)
        }
    }

    LazyColumn(
        state = listState,
        flingBehavior = flingBehavior,
        contentPadding = PaddingValues(vertical = itemHeight * 2),
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.height(itemHeight * 5)
    ) {
        itemsIndexed(items) { index, label ->
            val distance = kotlin.math.abs(index - centerIndex)
            val alpha = when (distance) {
                0 -> 1f
                1 -> 0.52f
                else -> 0.24f
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clickable {
                        scope.launch { listState.animateScrollToItem(index) }
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = if (distance == 0) FontWeight.SemiBold else FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun RecentPlaceSearchRow(
    place: RecentPlace,
    isFrequentBadge: Boolean,
    onClick: () -> Unit,
    onDelete: (() -> Unit)?,
    onAutofill: (() -> Unit)? = null
) {
    val s = LocalStrings.current
    val isAddress = place.type == RecentPlaceType.ADDRESS
    val leadingIcon = when {
        isAddress && place.isPoi -> Icons.Default.Place
        isAddress -> Icons.Default.Home
        else -> Icons.Rounded.DirectionsBus
    }
    val iconTint = if (isAddress) {
        MaterialTheme.colorScheme.tertiary
    } else {
        MaterialTheme.colorScheme.primary
    }
    val subtitleText = if (isAddress) {
        place.subtitle.ifBlank { "Poznań" }
    } else {
        val zonesText = "${s.zonePrefix} ${place.zones.joinToString("/").ifEmpty { "A" }}"
        val platformSuffix = if (place.platformCount > 1) s.mergedPlatformsSuffix(place.platformCount) else ""
        "$zonesText$platformSuffix"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                start = 16.dp,
                end = if (onDelete != null || onAutofill != null) 6.dp else 16.dp,
                top = 11.dp,
                bottom = 11.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = leadingIcon,
            contentDescription = null,
            tint = iconTint,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = if (isFrequentBadge) FontWeight.SemiBold else FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onDelete != null) {
            IconButton(
                onClick = onDelete,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = s.close,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
            }
        } else if (onAutofill != null) {
            IconButton(
                onClick = onAutofill,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.NorthWest,
                    contentDescription = s.autofillTooltip,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@Composable
private fun AddressSearchRow(
    address: AddressResult,
    onClick: () -> Unit,
    onAutofill: (() -> Unit)? = null
) {
    val s = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(
                start = 16.dp,
                end = if (onAutofill != null) 6.dp else 16.dp,
                top = 11.dp,
                bottom = 11.dp
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (address.isPoi) Icons.Default.Place else Icons.Default.Home,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = address.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = address.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onAutofill != null) {
            IconButton(
                onClick = onAutofill,
                modifier = Modifier.size(34.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.NorthWest,
                    contentDescription = s.autofillTooltip,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun QuickDestinationCard(
    destination: QuickDestination,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = LocalStrings.current
    val icon = when (destination.slot) {
        QuickDestinationSlot.HOME -> Icons.Default.Home
        QuickDestinationSlot.CENTER -> Icons.Default.LocationCity
        QuickDestinationSlot.WORK -> Icons.Default.Work
    }

    GlassCombinedClickableSurface(
        modifier = modifier,
        onClick = onClick,
        onLongClick = onLongClick,
        originalShape = RoundedCornerShape(14.dp),
        glassShape = RoundedCornerShape(22.dp),
        originalColor = MaterialTheme.colorScheme.surface,
        originalBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = destination.title,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = destination.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = destination.displaySubtitle ?: s.setStopPlaceholder,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun StopGroupSearchRow(
    group: StopGroup,
    isFavorite: Boolean,
    onClick: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val s = LocalStrings.current
    val stopIcon = when {
        group.hasTram && group.hasBus -> Icons.Rounded.Commute
        group.hasRail && !group.hasTram && !group.hasBus -> Icons.Rounded.Train
        group.hasTram -> Icons.Rounded.Tram
        else -> Icons.Rounded.DirectionsBus
    }
    val zonesText = "${s.zonePrefix} ${group.zones.joinToString("/").ifEmpty { "A" }}"
    val subtitleText = if (group.lines.isNotEmpty()) {
        val shownLines = group.lines.take(7).joinToString(", ")
        val moreSuffix = if (group.lines.size > 7) " +${group.lines.size - 7}" else ""
        "$zonesText • ${s.linesShortPrefix} $shownLines$moreSuffix"
    } else {
        val platformSuffix = if (group.platformCount > 1) s.mergedPlatformsSuffix(group.platformCount) else ""
        "$zonesText$platformSuffix"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = stopIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = group.displayName,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(
            onClick = onToggleFavorite,
            modifier = Modifier.size(36.dp)
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Default.Star else Icons.Default.StarBorder,
                contentDescription = s.favoriteTooltip,
                tint = if (isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}
