package pl.poznan.pyrtransit.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.di.appViewModel
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.LiquidGlassScreenBackdrop
import pl.poznan.pyrtransit.ui.components.MapInstallControls
import pl.poznan.pyrtransit.ui.components.rememberMapInstallStatus
import pl.poznan.pyrtransit.ui.designsystem.PyrButton
import pl.poznan.pyrtransit.ui.designsystem.PyrButtonVariant
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.designsystem.PyrHintBanner
import pl.poznan.pyrtransit.ui.designsystem.PyrHintTone
import pl.poznan.pyrtransit.ui.designsystem.PyrLinearProgress
import pl.poznan.pyrtransit.ui.designsystem.PyrTokens
import pl.poznan.pyrtransit.ui.localization.LocalStrings
import pl.poznan.pyrtransit.ui.localization.onboardingSetupTitle
import pl.poznan.pyrtransit.ui.localization.onboardingStepDone
import pl.poznan.pyrtransit.ui.localization.setupExtras
import pl.poznan.pyrtransit.ui.localization.setupLoading
import pl.poznan.pyrtransit.ui.localization.setupMap
import pl.poznan.pyrtransit.ui.localization.setupPending
import pl.poznan.pyrtransit.ui.localization.setupReady
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    showBackButton: Boolean = false,
    onBack: () -> Unit = {},
    viewModel: OnboardingViewModel = appViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val s = LocalStrings.current

    val install = rememberMapInstallStatus()
    val scheduleReady = state.currentStep != OnboardingStep.GTFS
    // При отмене WorkManager очищает progress, хотя часть архива остаётся на диске.
    var lastMapPercent by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(install.running, install.percent) {
        if (install.running && install.percent > 0) lastMapPercent = install.percent
    }
    val percent = state.setupPercent(if (install.percent > 0) install.percent else lastMapPercent)
    val error = state.gtfsError?.takeIf { it.isNotBlank() }
        ?: if (state.gtfsErrorIsDefault) s.gtfsDownloadFailed else null

    // При следующем запуске можно сразу открыть поиск, даже если карта ещё в очереди.
    val canReopenAtHome = scheduleReady && (install.current != null || state.offlineReady)
    LaunchedEffect(showBackButton, canReopenAtHome, state.canContinue) {
        if (!showBackButton && (canReopenAtHome || state.canContinue)) {
            viewModel.rememberSetupForNextLaunch()
            if (state.canContinue) onFinished()
        }
    }

    val isGlass = isLiquidGlassTheme
    Box(Modifier.fillMaxSize()) {
        LiquidGlassScreenBackdrop()
        Scaffold(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            topBar = {
                if (showBackButton) {
                    GlassTopBarSurface(originalColor = MaterialTheme.colorScheme.surface) {
                        TopAppBar(
                            colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent),
                            navigationIcon = {
                                IconButton(onClick = onBack) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = s.back)
                                }
                            },
                            title = { Text(s.syncAndMap, fontWeight = FontWeight.Bold) }
                        )
                    }
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier.fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterVertically)
            ) {
                if (!showBackButton) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Image(painterResource(R.drawable.ic_pyrtransit_logo), null, Modifier.size(44.dp))
                        Text("PyrTransit", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    }
                }
                PyrCard(modifier = Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = if (state.canContinue && state.offlineReady) s.onboardingStepDone
                                    else s.onboardingSetupTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "$percent%",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = PyrTokens.current.accentPrimary
                            )
                        }
                        SetupRow(s.timetables, scheduleReady, state.gtfsSyncing)
                        SetupRow(s.setupMap, state.mapDownloaded, install.running)
                        SetupRow(s.setupExtras, state.installedPacks == 2, state.mapDownloaded && install.running)
                        PyrLinearProgress(progress = percent / 100f)

                        if (error != null) {
                            PyrHintBanner(text = error, tone = PyrHintTone.Danger)
                            PyrButton(
                                text = s.retryDownload,
                                variant = PyrButtonVariant.Secondary,
                                onClick = { viewModel.startGtfsSync() }
                            )
                        }
                        if (state.showMapInstall) {
                            MapInstallControls(
                                status = install,
                                autoStart = !showBackButton,
                                mapReady = state.mapDownloaded,
                                onBackground = if (!scheduleReady) null else if (showBackButton) onBack
                                    else viewModel::continueInBackground
                            )
                        }
                        if (showBackButton && scheduleReady) {
                            PyrButton(
                                text = s.updateSchedule,
                                variant = PyrButtonVariant.Secondary,
                                onClick = { viewModel.startGtfsSync(forceDownload = true) }
                            )
                            if (state.offlineReady) {
                                PyrButton(text = s.doneLabel, onClick = onBack, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SetupRow(label: String, ready: Boolean, loading: Boolean) {
    val s = LocalStrings.current
    val icon = when {
        ready -> Icons.Default.CheckCircle
        loading -> Icons.Default.CloudDownload
        else -> Icons.Default.Schedule
    }
    val color = when {
        ready -> PyrTokens.current.liveActive
        loading -> PyrTokens.current.accentPrimary
        else -> PyrTokens.current.textSecondary
    }
    Row(
        modifier = Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = when {
                ready -> s.setupReady
                loading -> s.setupLoading
                else -> s.setupPending
            },
            tint = color,
            modifier = Modifier.size(22.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (ready || loading) MaterialTheme.colorScheme.onSurface else color
        )
    }
}
