package pl.poznan.pyrtransit.ui.onboarding

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.koin.androidx.compose.koinViewModel
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.ui.components.GlassTopBarSurface
import pl.poznan.pyrtransit.ui.components.LiquidGlassScreenBackdrop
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
import pl.poznan.pyrtransit.ui.localization.onboardingStepGtfs
import pl.poznan.pyrtransit.ui.localization.onboardingStepMap
import pl.poznan.pyrtransit.ui.theme.LiveGreen
import pl.poznan.pyrtransit.ui.theme.isLiquidGlassTheme
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun OnboardingScreen(
    onFinished: () -> Unit,
    showBackButton: Boolean = false,
    onBack: () -> Unit = {},
    viewModel: OnboardingViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val s = LocalStrings.current

    val resolvedGtfsStage = when (state.gtfsStageType) {
        OnboardingGtfsStage.WAITING -> s.gtfsStageWaiting
        OnboardingGtfsStage.ALREADY_LOADED -> s.gtfsStageAlreadyLoaded
        OnboardingGtfsStage.CHECKING_GITHUB -> s.gtfsStageCheckingGithub
        OnboardingGtfsStage.DOWNLOADING_DIRECT -> s.gtfsStageDownloadingDirect
        OnboardingGtfsStage.FALLBACK_DIRECT -> s.gtfsStageFallbackDirect
        OnboardingGtfsStage.BUILDING_GRAPH -> s.gtfsStageBuildingGraph
        OnboardingGtfsStage.READY_OFFLINE -> s.gtfsStageReadyOffline
        OnboardingGtfsStage.CUSTOM -> state.gtfsStageCustom.ifBlank { s.gtfsStageDownloadingDirect }
    }
    val resolvedMapError = when {
        !state.mapError.isNullOrBlank() -> state.mapError
        state.mapErrorIsDefault -> s.mapDownloadFailed
        else -> null
    }
    val resolvedGtfsError = when {
        !state.gtfsError.isNullOrBlank() -> state.gtfsError
        state.gtfsErrorIsDefault -> s.gtfsDownloadFailed
        else -> null
    }

    var autoNavigated by remember { mutableStateOf(false) }
    LaunchedEffect(showBackButton, state.canContinue) {
        if (!showBackButton && state.canContinue && !autoNavigated) {
            autoNavigated = true
            viewModel.markOnboardingDone(onFinished)
        }
    }

    val isGlass = isLiquidGlassTheme
    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassScreenBackdrop()

        Scaffold(
            containerColor = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                if (showBackButton) {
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
                                Text(
                                    text = s.syncAndMap,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        )
                    }
                }
            },
            bottomBar = {
                Surface(color = if (isGlass) Color.Transparent else MaterialTheme.colorScheme.background) {
                    PyrButton(
                        text = if (showBackButton) {
                            s.doneLabel
                        } else if (state.canContinue) {
                            s.startTrips
                        } else {
                            s.goToHome
                        },
                        variant = PyrButtonVariant.Primary,
                        enabled = state.canContinue,
                        onClick = { viewModel.markOnboardingDone(onFinished) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp)
                            .height(52.dp)
                    )
                }
            }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (!showBackButton) {
                Spacer(Modifier.height(4.dp))
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_pyrtransit_logo),
                    contentDescription = "PyrTransit",
                    modifier = Modifier.size(44.dp)
                )
                Text(
                    text = "PyrTransit • ZTM Poznań",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = s.onboardingSubtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Единая компактная карточка последовательной подготовки (Шаг 1/2: карта -> Шаг 2/2: расписание ZTM)
            val isCompleted = state.currentStep == OnboardingStep.COMPLETED
            val stepSubtitle = when (state.currentStep) {
                OnboardingStep.MAP -> s.onboardingStepMap
                OnboardingStep.GTFS -> s.onboardingStepGtfs
                OnboardingStep.COMPLETED -> s.onboardingStepDone
            }
            val detailSubtitle = when (state.currentStep) {
                OnboardingStep.MAP -> when {
                    state.mapDownloading && state.mapTotalMb > 0 -> String.format(
                        Locale.US,
                        "%d%% • %.1f / %.1f MB",
                        (state.overallProgress * 100).toInt(),
                        state.mapDownloadedMb,
                        state.mapTotalMb
                    )
                    state.mapDownloading -> String.format(
                        Locale.US,
                        "%d%% • %.1f MB…",
                        (state.overallProgress * 100).toInt(),
                        state.mapDownloadedMb
                    )
                    else -> s.mapSourceHint
                }
                OnboardingStep.GTFS -> {
                    val base = resolvedGtfsStage + if (state.gtfsRowsImported > 0) {
                        s.recordsSuffix(state.gtfsRowsImported)
                    } else {
                        ""
                    }
                    "${(state.overallProgress * 100).toInt()}% • $base"
                }
                OnboardingStep.COMPLETED -> if (state.mapSkipped) s.mapSkipped else s.mapSaved
            }
            val activeError = when (state.currentStep) {
                OnboardingStep.MAP -> resolvedMapError
                OnboardingStep.GTFS -> resolvedGtfsError
                OnboardingStep.COMPLETED -> resolvedGtfsError ?: resolvedMapError
            }

            PyrCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (isCompleted) Icons.Default.CheckCircle else Icons.Default.CloudDownload,
                            contentDescription = null,
                            tint = if (isCompleted) PyrTokens.current.liveActive else PyrTokens.current.accentPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = s.onboardingSetupTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stepSubtitle,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium,
                                color = if (isCompleted) PyrTokens.current.liveActive else PyrTokens.current.accentPrimary
                            )
                            Text(
                                text = detailSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = PyrTokens.current.textSecondary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    if (state.currentStep == OnboardingStep.MAP && state.mapDownloading && state.mapTotalMb <= 0) {
                        PyrLinearProgress(progress = null)
                    } else {
                        PyrLinearProgress(
                            progress = state.overallProgress,
                            color = if (isCompleted) PyrTokens.current.liveActive else PyrTokens.current.accentPrimary
                        )
                    }

                    if (activeError != null) {
                        PyrHintBanner(
                            text = activeError,
                            tone = PyrHintTone.Danger
                        )
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (!state.mapDownloaded && !state.mapSkipped) {
                            PyrButton(
                                text = s.skipForNow,
                                variant = PyrButtonVariant.Ghost,
                                compact = true,
                                onClick = viewModel::skipMapForNow
                            )
                        }
                        when (state.currentStep) {
                            OnboardingStep.MAP -> {
                                PyrButton(
                                    text = if (resolvedMapError != null) s.retry else s.downloadMap,
                                    variant = PyrButtonVariant.Secondary,
                                    compact = true,
                                    loading = state.mapDownloading,
                                    enabled = !state.mapDownloading,
                                    onClick = { viewModel.startMapDownload() }
                                )
                            }
                            OnboardingStep.GTFS -> {
                                PyrButton(
                                    text = s.retryDownload,
                                    variant = PyrButtonVariant.Secondary,
                                    compact = true,
                                    loading = state.gtfsSyncing,
                                    enabled = !state.gtfsSyncing,
                                    onClick = { viewModel.startGtfsSync(alsoDownloadMapIfMissing = false, forceDownload = false) }
                                )
                            }
                            OnboardingStep.COMPLETED -> {
                                PyrButton(
                                    text = s.updateSchedule,
                                    variant = PyrButtonVariant.Secondary,
                                    compact = true,
                                    loading = state.gtfsSyncing,
                                    enabled = !state.gtfsSyncing,
                                    onClick = { viewModel.startGtfsSync(alsoDownloadMapIfMissing = false, forceDownload = true) }
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }
}
