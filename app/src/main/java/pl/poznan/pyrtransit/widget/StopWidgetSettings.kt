package pl.poznan.pyrtransit.widget

import android.appwidget.AppWidgetManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import pl.poznan.pyrtransit.PyrTransitApp
import pl.poznan.pyrtransit.R
import pl.poznan.pyrtransit.core.coroutines.suspendRunCatching
import pl.poznan.pyrtransit.domain.model.StopGroup
import pl.poznan.pyrtransit.ui.theme.PyrTransitTheme

class StopWidgetSettings : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val id = intent.getIntExtra(ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        val prefs = widgetPrefs(id)
        val graph = (application as PyrTransitApp).container.transitGraphRepository
        setContent {
            var query by rememberSaveable { mutableStateOf(prefs.getString("name", "").orEmpty()) }
            var stop by rememberSaveable { mutableStateOf(prefs.getString("stop", null)) }
            var line by rememberSaveable { mutableStateOf(prefs.getString("line", "").orEmpty()) }
            var walk by rememberSaveable { mutableStateOf(prefs.getInt("walk", 0).toString()) }
            var matches by remember { mutableStateOf<List<StopGroup>>(emptyList()) }
            var loading by remember { mutableStateOf(false) }
            var missing by remember { mutableStateOf(false) }
            LaunchedEffect(query, stop) {
                matches = emptyList()
                loading = stop == null
                if (stop != null) return@LaunchedEffect
                delay(200)
                val result = suspendRunCatching {
                    graph.ensureLoadedForToday()?.let { graph.searchStopGroups(query, limit = 40) }
                }.getOrNull()
                missing = result == null
                matches = result.orEmpty()
                loading = false
            }
            PyrTransitTheme {
                Surface(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.safeDrawingPadding().imePadding().padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(stringResource(R.string.widget_stop), style = MaterialTheme.typography.headlineSmall)
                        OutlinedTextField(
                            value = query,
                            onValueChange = { query = it; stop = null },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text(stringResource(R.string.widget_search)) },
                            singleLine = true
                        )
                        when {
                            loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                            stop == null && matches.isEmpty() ->
                                Text(stringResource(if (missing) R.string.widget_missing else R.string.widget_none))
                            stop == null -> LazyColumn {
                                items(matches) { group ->
                                    ListItem(
                                        headlineContent = { Text(group.displayName) },
                                        supportingContent = { Text(group.lines.joinToString(" · "), maxLines = 1) },
                                        modifier = Modifier.clickable {
                                            query = group.displayName
                                            stop = group.primaryStopId
                                        }
                                    )
                                }
                            }
                            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                item {
                                    OutlinedTextField(
                                        value = line,
                                        onValueChange = { line = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        label = { Text(stringResource(R.string.widget_line)) },
                                        singleLine = true
                                    )
                                }
                                item {
                                    OutlinedTextField(
                                        value = walk,
                                        onValueChange = { if (it.all(Char::isDigit) && it.length <= 2) walk = it },
                                        modifier = Modifier.fillMaxWidth(),
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        label = { Text(stringResource(R.string.widget_walk)) },
                                        singleLine = true
                                    )
                                }
                                item {
                                    Button(
                                        onClick = {
                                            prefs.edit().putString("stop", stop).putString("name", query)
                                                .putString("line", line.trim()).putInt("walk", walk.toIntOrNull() ?: 0)
                                                .apply()
                                            StopWidget.refresh(this@StopWidgetSettings, id)
                                            finish()
                                        },
                                        modifier = Modifier.fillMaxWidth()
                                    ) { Text(stringResource(R.string.widget_save)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
