package pl.poznan.pyrtransit.ui.settings

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Gavel
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import pl.poznan.pyrtransit.ui.components.LocalFloatingNavBarBottomPadding
import pl.poznan.pyrtransit.ui.designsystem.PyrCard
import pl.poznan.pyrtransit.ui.localization.LocalStrings

private const val LICENSES_ASSET_PATH = "licenses/third_party_licenses.json"

data class ThirdPartyNoticeEntry(
    val path: String,
    val text: String
)

data class ThirdPartyLicenseEntry(
    val coordinate: String,
    val name: String,
    val url: String,
    val licenseNames: List<String>,
    val nativeLibraries: List<String>,
    val notices: List<ThirdPartyNoticeEntry>
)

internal fun parseThirdPartyLicensesJson(rawJson: String): List<ThirdPartyLicenseEntry> {
    val arr = JSONArray(rawJson)
    val result = ArrayList<ThirdPartyLicenseEntry>(arr.length())
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val coordinate = obj.optString("coordinate").trim()
        if (coordinate.isEmpty()) continue
        val name = obj.optString("name").trim().ifEmpty { coordinate }
        val url = obj.optString("url").trim()

        val licensesArr = obj.optJSONArray("licenses")
        val licenseNames = ArrayList<String>()
        if (licensesArr != null) {
            for (j in 0 until licensesArr.length()) {
                val licObj = licensesArr.optJSONObject(j) ?: continue
                val lName = licObj.optString("name").trim()
                val lUrl = licObj.optString("url").trim()
                val formatted = when {
                    lName.isNotEmpty() && lUrl.isNotEmpty() -> "$lName ($lUrl)"
                    lName.isNotEmpty() -> lName
                    lUrl.isNotEmpty() -> lUrl
                    else -> ""
                }
                if (formatted.isNotEmpty()) licenseNames.add(formatted)
            }
        }

        val nativeArr = obj.optJSONArray("nativeLibraries")
        val nativeLibs = ArrayList<String>()
        if (nativeArr != null) {
            for (j in 0 until nativeArr.length()) {
                val lib = nativeArr.optString(j).trim()
                if (lib.isNotEmpty()) nativeLibs.add(lib)
            }
        }

        val noticesArr = obj.optJSONArray("notices")
        val notices = ArrayList<ThirdPartyNoticeEntry>()
        if (noticesArr != null) {
            for (j in 0 until noticesArr.length()) {
                val nObj = noticesArr.optJSONObject(j) ?: continue
                val path = nObj.optString("path").trim()
                val text = nObj.optString("text").trim()
                if (text.isNotEmpty()) {
                    notices.add(ThirdPartyNoticeEntry(path = path, text = text))
                }
            }
        }

        result.add(
            ThirdPartyLicenseEntry(
                coordinate = coordinate,
                name = name,
                url = url,
                licenseNames = licenseNames,
                nativeLibraries = nativeLibs,
                notices = notices
            )
        )
    }
    return result
}

private suspend fun loadThirdPartyLicenses(context: Context): List<ThirdPartyLicenseEntry>? =
    withContext(Dispatchers.IO) {
        runCatching {
            context.assets.open(LICENSES_ASSET_PATH).bufferedReader(Charsets.UTF_8).use { reader ->
                parseThirdPartyLicensesJson(reader.readText())
            }
        }.getOrNull()
    }

@Composable
internal fun OpenSourceLicensesSubpage() {
    val s = LocalStrings.current
    val context = LocalContext.current
    val floatingBottom = LocalFloatingNavBarBottomPadding.current

    var loadedState by remember(context) {
        mutableStateOf<Pair<Boolean, List<ThirdPartyLicenseEntry>?>>(false to null)
    }
    LaunchedEffect(context) {
        loadedState = true to loadThirdPartyLicenses(context)
    }

    val (isLoaded, entries) = loadedState

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 16.dp,
            bottom = 16.dp + floatingBottom
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            PyrCard {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Gavel,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = s.openSourceLicensesIntro,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (!isLoaded) {
            item {
                PyrCard {
                    Text(
                        text = s.openSourceLicensesLoading,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else if (entries.isNullOrEmpty()) {
            item {
                PyrCard {
                    Text(
                        text = s.openSourceLicensesMissingAsset,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(entries, key = { it.coordinate }) { entry ->
                LicenseEntryCard(entry = entry)
            }
        }
    }
}

@Composable
private fun LicenseEntryCard(entry: ThirdPartyLicenseEntry) {
    var expanded by remember(entry.coordinate) { mutableStateOf(false) }
    val hasDetails = entry.notices.isNotEmpty() || entry.nativeLibraries.isNotEmpty() || entry.url.isNotEmpty()

    PyrCard {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = hasDetails) { expanded = !expanded },
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = entry.coordinate,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (hasDetails) {
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (entry.licenseNames.isNotEmpty()) {
                Text(
                    text = entry.licenseNames.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (entry.url.isNotEmpty()) {
                        Text(
                            text = entry.url,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (entry.nativeLibraries.isNotEmpty()) {
                        Text(
                            text = "Native (.so): ${entry.nativeLibraries.joinToString(", ")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    entry.notices.forEach { notice ->
                        HorizontalDivider()
                        if (notice.path.isNotEmpty()) {
                            Text(
                                text = notice.path,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = notice.text,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
