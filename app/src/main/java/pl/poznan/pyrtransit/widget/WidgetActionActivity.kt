package pl.poznan.pyrtransit.widget

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import pl.poznan.pyrtransit.PyrTransitApp
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.core.time.TransitTime
import pl.poznan.pyrtransit.data.location.StrictLocationResult
import pl.poznan.pyrtransit.ui.theme.PyrTransitTheme

class WidgetActionActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(ID, -1)
        val kind = panel(id) ?: return finish()
        val prefs = widgetPrefs(id)
        setContent {
            PyrTransitTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Text(stringResource(kind.label), style = MaterialTheme.typography.headlineSmall)
                        when (kind) {
                            Panel.LINES -> {
                                var lines by rememberSaveable { mutableStateOf(prefs.getString("lines", "").orEmpty()) }
                                OutlinedTextField(
                                    value = lines,
                                    onValueChange = { lines = it },
                                    label = { Text(stringResource(R.string.widget_input)) },
                                    placeholder = { Text("6, 12, 174") },
                                    singleLine = true
                                )
                                Button(enabled = lineNumbers(lines).isNotEmpty(), onClick = {
                                    prefs.edit().putString("lines", lineNumbers(lines).joinToString(", ")).apply()
                                    queueDashboard(id)
                                    finish()
                                }) { Text(stringResource(R.string.widget_save)) }
                            }
                            Panel.TICKET -> {
                                Text(stringResource(R.string.widget_timer))
                                for (minutes in listOf(15, 45, 90, 1440, 0)) {
                                    Button(
                                        modifier = Modifier.fillMaxWidth(),
                                        onClick = {
                                            startTicket(id, minutes)
                                            finish()
                                        }
                                    ) {
                                        Text(when (minutes) {
                                            0 -> stringResource(R.string.widget_clear)
                                            1440 -> "24 h"
                                            else -> "$minutes " + stringResource(R.string.widget_min)
                                        })
                                    }
                                }
                            }
                            Panel.COMMUTE -> {
                                var arrival by rememberSaveable { mutableIntStateOf(prefs.getInt("arrival", 32400)) }
                                var buffer by rememberSaveable { mutableStateOf(prefs.getInt("buffer", 5).toString()) }
                                var weekdays by rememberSaveable { mutableStateOf(prefs.getBoolean("weekdays", true)) }
                                Text(stringResource(R.string.widget_homework))
                                OutlinedButton(onClick = {
                                    TimePickerDialog(this@WidgetActionActivity, { _, h, m ->
                                        arrival = h * 3600 + m * 60
                                    }, arrival / 3600, arrival / 60 % 60, true).show()
                                }) {
                                    Text(stringResource(R.string.widget_arrival) + " " + TransitTime.formatClockHm(arrival))
                                }
                                OutlinedTextField(
                                    value = buffer,
                                    onValueChange = { if (it.length <= 2 && it.all(Char::isDigit)) buffer = it },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    label = { Text(stringResource(R.string.widget_buffer)) }
                                )
                                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                                    Switch(checked = weekdays, onCheckedChange = { weekdays = it })
                                    Spacer(Modifier.width(10.dp))
                                    Text(stringResource(if (weekdays) R.string.widget_week else R.string.widget_daily))
                                }
                                Button(onClick = {
                                    prefs.edit().putInt("arrival", arrival).putInt("buffer", buffer.toIntOrNull() ?: 0)
                                        .putBoolean("weekdays", weekdays).apply()
                                    queueDashboard(id)
                                    finish()
                                }) { Text(stringResource(R.string.widget_save)) }
                            }
                            else -> locationPanel(id, kind)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun locationPanel(id: Int, kind: Panel) {
        val app = application as PyrTransitApp
        val gps = app.container.locationProvider
        var attempt by remember { mutableIntStateOf(1) }
        var loading by remember { mutableStateOf(true) }
        var result by remember { mutableStateOf<Card?>(null) }
        val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (gps.hasLocationPermission()) attempt++ else loading = false
        }
        LaunchedEffect(attempt) {
            loading = true
            if (!gps.hasLocationPermission()) {
                permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                return@LaunchedEffect
            }
            result = suspendRunCatching {
                val fix = (gps.getStrictCurrentLocation() as? StrictLocationResult.Success)?.location
                    ?: return@suspendRunCatching null
                val card = app.calculatePanel(id, kind, fix)
                if (kind != Panel.AROUND) {
                    app.showPanel(id, kind, card)
                    finish()
                }
                card
            }.getOrNull()
            loading = false
        }
        if (loading) {
            LinearProgressIndicator()
            Text(stringResource(R.string.widget_loading))
        } else {
            result?.rows?.forEach { Text(it, style = MaterialTheme.typography.titleMedium) }
            Button(onClick = {
                if (!gps.isLocationEnabled()) startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                else attempt++
            }) { Text(stringResource(R.string.widget_gps)) }
        }
    }
}
