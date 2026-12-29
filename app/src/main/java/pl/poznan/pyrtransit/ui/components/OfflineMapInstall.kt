package pl.poznan.pyrtransit.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.data.notifications.PyrTransitNotifications
import pl.poznan.pyrtransit.data.map.MapDownloadStats
import pl.poznan.pyrtransit.data.map.MapCoverage
import pl.poznan.pyrtransit.data.map.readMapCoverage
import pl.poznan.pyrtransit.data.worker.MapDownloadWorker
import pl.poznan.pyrtransit.data.worker.MapDownloadControl
import pl.poznan.pyrtransit.di.appContainer
import pl.poznan.pyrtransit.ui.localization.*
import java.io.File

internal data class InstalledMap(val file: File, val coverage: MapCoverage?)

@Composable
internal fun rememberOfflineMap(): File? = rememberInstalledMap()?.file

@Composable
internal fun rememberInstalledMap(includeCoverage: Boolean = false): InstalledMap? {
    val downloader = LocalContext.current.appContainer.mapDownloader
    val revision by downloader.revision.collectAsStateWithLifecycle()
    val file by produceState<InstalledMap?>(null, revision, includeCoverage) {
        value = downloader.getLocalMapFile().takeIf {
            suspendRunCatching { downloader.isMapDownloaded() }.getOrDefault(false)
        }?.let { map ->
            val bounds = if (includeCoverage) withContext(Dispatchers.IO) { readMapCoverage(map) } else null
            InstalledMap(map, bounds)
        }
    }
    return file
}

@Composable
internal fun MapRequiredDialog(onDismiss: () -> Unit) {
    val s = LocalStrings.current
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { MapInstallPanel(Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(s.close) } }
    )
}

internal data class MapInstallStatus(val loaded: Boolean, val current: WorkInfo?) {
    val active: Boolean get() = current != null && !current.state.isFinished
    val running: Boolean get() = current?.state == WorkInfo.State.RUNNING
    val percent: Int get() = current?.progress?.getInt(MapDownloadWorker.PERCENT, 0) ?: 0
    val stats: MapDownloadStats?
        get() {
            if (!running) return null
            val data = current?.progress ?: return null
            val bytes = data.getLong(MapDownloadWorker.BYTES, 0)
            if (bytes <= 0) return null
            return MapDownloadStats(
                bytes, data.getLong(MapDownloadWorker.TOTAL, 0), data.getLong(MapDownloadWorker.RATE, 0)
            )
        }
}

@Composable
internal fun rememberMapInstallStatus(): MapInstallStatus {
    val context = LocalContext.current
    val work by remember(context) {
        WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(MapDownloadWorker.NAME)
    }.collectAsStateWithLifecycle(initialValue = null)
    val current = work?.firstOrNull { !it.state.isFinished } ?: work?.firstOrNull()
    return MapInstallStatus(work != null, current)
}

@Composable
internal fun MapInstallPanel(modifier: Modifier = Modifier) {
    val s = LocalStrings.current
    val status = rememberMapInstallStatus()
    Box(modifier, contentAlignment = Alignment.Center) {
        Card(Modifier.widthIn(max = 360.dp).padding(horizontal = 12.dp)) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(s.offlineMapTitle, style = MaterialTheme.typography.titleMedium)
                if (status.active) {
                    if ((status.stats?.total ?: 0) > 0) {
                        LinearProgressIndicator(progress = { status.percent / 100f })
                        Text("${status.percent}%")
                    } else {
                        LinearProgressIndicator()
                    }
                }
                MapInstallControls(status)
            }
        }
    }
}

@Composable
internal fun MapInstallControls(
    status: MapInstallStatus,
    autoStart: Boolean = false,
    mapReady: Boolean = false,
    onBackground: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val manager = remember(context) { WorkManager.getInstance(context) }
    val current = status.current
    val active = status.active
    var wifiOnly by rememberSaveable { mutableStateOf(true) }
    var enqueueFailed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val s = LocalStrings.current
    var askedForNotifications by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    fun requestNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && !askedForNotifications &&
            !PyrTransitNotifications.canPostNotifications(context)
        ) {
            askedForNotifications = true
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    fun start(background: Boolean, useMobile: Boolean = false) {
        scope.launch {
            if (!active || useMobile) {
                enqueueFailed = suspendRunCatching {
                    val operation = MapDownloadWorker.enqueue(
                        manager, wifiOnly = wifiOnly && !useMobile, replace = useMobile
                    )
                    withContext(Dispatchers.IO) { operation.result.get() }
                }.isFailure
                if (enqueueFailed) return@launch
                if (!autoStart) requestNotifications()
            }
            if (background) onBackground?.invoke()
        }
    }
    // Не возобновляем вручную приостановленную задачу при пересоздании экрана.
    val shouldStart = autoStart && status.loaded && !enqueueFailed &&
        (current == null || current.state == WorkInfo.State.SUCCEEDED)
    LaunchedEffect(shouldStart) {
        if (shouldStart) start(background = false)
    }
    if (!status.loaded || shouldStart) return
    if (active) {
        if (current?.state == WorkInfo.State.ENQUEUED) {
            Text(s.mapQueued)
            if (MapDownloadWorker.WIFI in current.tags) {
                Text(s.onlyWifiMap)
                OutlinedButton(onClick = { start(background = false, useMobile = true) }) {
                    Text(s.mapMobileOnce)
                }
            }
        } else if (status.running && !mapReady) {
            Text(status.stats?.let { s.mapTransferDetails(it) } ?: s.mapPreparing)
        } else if (status.running && mapReady) {
            Text(s.mapExtras, style = MaterialTheme.typography.bodySmall)
        }
    } else {
        val failed = enqueueFailed || current?.state == WorkInfo.State.FAILED
        Text(when {
            failed -> if (mapReady) s.mapExtrasFailed else s.mapDownloadFailed
            current?.state == WorkInfo.State.CANCELLED -> s.mapPaused
            mapReady -> s.setupExtras
            else -> s.mapNeeded
        })
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = wifiOnly, onCheckedChange = { wifiOnly = it })
            Text(s.onlyWifiMap)
        }
        OutlinedButton(onClick = { start(false) }) {
            Text(when {
                failed -> s.retry
                current?.state == WorkInfo.State.CANCELLED -> s.resumeMap
                mapReady -> s.setupLoading
                else -> s.downloadMap
            })
        }
    }
    if (onBackground != null) {
        Button(onClick = { start(true) }, modifier = Modifier.fillMaxWidth()) {
            Text(if (active) s.continueBackground else s.mapBackground)
        }
    }
    if (active && !mapReady) {
        TextButton(onClick = {
            current?.let { MapDownloadControl.action(context, it.id, pause = true).send() }
        }) {
            Text(s.pauseMap)
        }
    }
}
