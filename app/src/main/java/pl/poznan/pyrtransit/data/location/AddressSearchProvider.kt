package pl.poznan.pyrtransit.data.location

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import pl.poznan.pyrtransit.data.local.navigation.GeocodedAddressDao
import pl.poznan.pyrtransit.data.local.navigation.GeocodedAddressEntity
import pl.poznan.pyrtransit.domain.model.AddressResult
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Быстрый поиск адресов, улиц, домов и мест (POI) в Познани и агломерации (Зоны A–D):
 * 0. Мгновенный in-memory + локальный SQLite FTS5 (`poznan_addresses.db`) + локальный Room-кэш
 *    ранее геокодированных адресов (`geocoded_address_cache`).
 * 1. Онлайн-резерв (Photon -> Nominatim -> Android Geocoder) с жёстким общим таймаутом 1500 мс
 *    и автоматическим сохранением найденных координат в локальную БД.
 * В офлайн-режиме безопасно возвращает локальные совпадения без ошибок.
 */
class AddressSearchProvider(
    private val context: Context,
    baseHttpClient: OkHttpClient,
    private val offlineAddressDatabase: OfflineAddressDatabase,
    private val geocodedAddressDao: GeocodedAddressDao? = null
) {
    private val httpClient: OkHttpClient = baseHttpClient.newBuilder()
        .connectTimeout(1200, TimeUnit.MILLISECONDS)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .callTimeout(ONLINE_GEOCODER_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        .build()

    private val cache = ConcurrentHashMap<String, List<AddressResult>>()

    fun clearCache() {
        cache.clear()
    }

    suspend fun searchAddresses(query: String, limit: Int = 6): List<AddressResult> =
        withContext(Dispatchers.IO) {
            val trimmed = query.trim()
            if (trimmed.length < 2) return@withContext emptyList()

            val normalizedQuery = trimmed.lowercase(Locale.ROOT)
            val cacheKey = "$normalizedQuery|$limit"
            cache[cacheKey]?.let { return@withContext it }

            // 1. Офлайн полнотекстовый поиск по SQLite FTS5 (мгновенно, без сети, с нормализацией диакритиков)
            val fromOffline = offlineAddressDatabase.search(trimmed, limit)
            if (fromOffline.size >= limit || (fromOffline.isNotEmpty() && trimmed.length < 3)) {
                cacheResult(cacheKey, fromOffline)
                return@withContext fromOffline
            }

            // 2. Локальный Room-кэш ранее геокодированных текстовых адресов (0 мс сети)
            val fromLocalCache = runCatching {
                geocodedAddressDao?.getByQuery(normalizedQuery, limit).orEmpty().mapIndexed { idx, row ->
                    AddressResult(
                        id = "dbgeo_${idx}_${row.latitude}_${row.longitude}",
                        displayName = row.displayName,
                        subtitle = row.subtitle,
                        latitude = row.latitude,
                        longitude = row.longitude,
                        isPoi = row.isPoi
                    )
                }
            }.getOrDefault(emptyList())

            val localMerged = (fromOffline + fromLocalCache)
                .distinctBy { "${it.displayName.lowercase()}|${it.subtitle.lowercase()}" }
                .take(limit)
            if (fromLocalCache.isNotEmpty() || trimmed.length < 3) {
                if (localMerged.isNotEmpty()) {
                    cacheResult(cacheKey, localMerged)
                }
                return@withContext localMerged
            }

            // 3. Онлайн-резерв с жёстким общим таймаутом не более 1500 мс (никогда не блокирует цепочку)
            val onlineResults = withTimeoutOrNull(ONLINE_GEOCODER_TIMEOUT_MS) {
                queryPhoton(trimmed, limit)
                    .ifEmpty { queryNominatim(trimmed, limit) }
                    .ifEmpty { queryAndroidGeocoder(trimmed, limit) }
            }.orEmpty()

            if (onlineResults.isNotEmpty() && geocodedAddressDao != null) {
                val nowMs = System.currentTimeMillis()
                runCatching {
                    geocodedAddressDao.upsertAll(
                        onlineResults.map { addr ->
                            GeocodedAddressEntity(
                                normalizedQuery = normalizedQuery,
                                displayName = addr.displayName,
                                subtitle = addr.subtitle,
                                latitude = addr.latitude,
                                longitude = addr.longitude,
                                isPoi = addr.isPoi,
                                cachedAtMs = nowMs
                            )
                        }
                    )
                }
            }

            val merged = (localMerged + onlineResults)
                .distinctBy { "${it.displayName.lowercase()}|${it.subtitle.lowercase()}" }
                .take(limit)

            if (merged.isNotEmpty()) {
                cacheResult(cacheKey, merged)
            }
            merged
        }

    private fun cacheResult(key: String, results: List<AddressResult>) {
        if (cache.size > 150) cache.clear()
        cache[key] = results
    }

    private suspend fun executeHttpGetBody(request: Request): String? =
        suspendCancellableCoroutine { cont ->
            val call = httpClient.newCall(request)
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val body = runCatching {
                        response.use { resp ->
                            if (!resp.isSuccessful) null else resp.body?.string()
                        }
                    }.getOrNull()
                    if (cont.isActive) cont.resume(body)
                }
            })
        }

    /**
     * Photon (Komoot) — лучший бесплатный автокомплит по адресам OSM с приоритетом Познани и агломерации.
     */
    private suspend fun queryPhoton(query: String, limit: Int): List<AddressResult> {
        val encoded = Uri.encode(query)
        val url = "https://photon.komoot.io/api/" +
            "?q=$encoded" +
            "&lat=$POZNAN_CENTER_LAT&lon=$POZNAN_CENTER_LON" +
            "&bbox=$POZNAN_MIN_LON,$POZNAN_MIN_LAT,$POZNAN_MAX_LON,$POZNAN_MAX_LAT" +
            "&limit=$limit"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PyrTransit/1.0 (+https://github.com/gomania6/pyrtransit)")
            .header("Accept", "application/json")
            .build()

        val body = executeHttpGetBody(request) ?: return emptyList()
        return runCatching {
            val features = JSONObject(body).optJSONArray("features") ?: return@runCatching emptyList()
            val results = ArrayList<AddressResult>(features.length())

            for (i in 0 until features.length()) {
                val feat = features.optJSONObject(i) ?: continue
                val coords = feat.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
                if (coords.length() < 2) continue
                val lon = coords.optDouble(0, Double.NaN)
                val lat = coords.optDouble(1, Double.NaN)
                if (lat.isNaN() || lon.isNaN()) continue
                if (lat !in POZNAN_MIN_LAT..POZNAN_MAX_LAT || lon !in POZNAN_MIN_LON..POZNAN_MAX_LON) continue

                val props = feat.optJSONObject("properties") ?: continue
                val name = props.optString("name").trim()
                val street = props.optString("street").trim()
                val house = props.optString("housenumber").trim()
                val district = props.optString("district").trim()
                val city = props.optString("city").trim()
                    .ifEmpty { props.optString("town").trim() }
                    .ifEmpty { props.optString("village").trim() }
                    .ifEmpty { props.optString("locality").trim() }

                val streetWithHouse = listOf(street, house)
                    .filter { it.isNotEmpty() }
                    .joinToString(" ")

                val title = when {
                    name.isNotEmpty() && streetWithHouse.isNotEmpty() && !name.equals(street, ignoreCase = true) ->
                        "$name ($streetWithHouse)"
                    streetWithHouse.isNotEmpty() -> streetWithHouse
                    name.isNotEmpty() -> name
                    else -> continue
                }

                val subtitle = listOf(district, city)
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString(", ")
                    .ifEmpty { "Poznań" }

                results.add(
                    AddressResult(
                        id = "ph_${i}_${lat}_${lon}",
                        displayName = title,
                        subtitle = subtitle,
                        latitude = lat,
                        longitude = lon
                    )
                )
            }

            results.distinctBy { "${it.displayName.lowercase()}|${it.subtitle.lowercase()}" }
        }.getOrDefault(emptyList())
    }

    private suspend fun queryNominatim(query: String, limit: Int): List<AddressResult> {
        val encoded = Uri.encode(query)
        val url = "https://nominatim.openstreetmap.org/search" +
            "?q=$encoded&format=json&addressdetails=1&limit=$limit" +
            "&bounded=1&viewbox=$POZNAN_MIN_LON,$POZNAN_MAX_LAT,$POZNAN_MAX_LON,$POZNAN_MIN_LAT"

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "PyrTransit/1.0 (+https://github.com/gomania6/pyrtransit)")
            .header("Accept", "application/json")
            .build()

        val body = executeHttpGetBody(request) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(body)
            val results = ArrayList<AddressResult>(arr.length())

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val lat = obj.optString("lat").toDoubleOrNull() ?: continue
                val lon = obj.optString("lon").toDoubleOrNull() ?: continue
                if (lat !in POZNAN_MIN_LAT..POZNAN_MAX_LAT || lon !in POZNAN_MIN_LON..POZNAN_MAX_LON) continue

                val addrObj = obj.optJSONObject("address")
                val road = addrObj?.optString("road").orEmpty().trim()
                val house = addrObj?.optString("house_number").orEmpty().trim()
                val city = addrObj?.optString("city").orEmpty().trim()
                    .ifEmpty { addrObj?.optString("town").orEmpty().trim() }
                    .ifEmpty { addrObj?.optString("village").orEmpty().trim() }
                    .ifEmpty { "Poznań" }
                val suburb = addrObj?.optString("suburb").orEmpty().trim()

                val title = if (road.isNotEmpty()) {
                    listOf(road, house).filter { it.isNotEmpty() }.joinToString(" ")
                } else {
                    obj.optString("display_name").substringBefore(",").trim()
                }
                if (title.isEmpty()) continue
                val subtitle = listOf(suburb, city)
                    .filter { it.isNotEmpty() }
                    .distinct()
                    .joinToString(", ")

                results.add(
                    AddressResult(
                        id = "nom_${i}_${lat}_${lon}",
                        displayName = title,
                        subtitle = subtitle,
                        latitude = lat,
                        longitude = lon
                    )
                )
            }

            results.distinctBy { "${it.displayName.lowercase()}|${it.subtitle.lowercase()}" }
        }.getOrDefault(emptyList())
    }

    @Suppress("DEPRECATION")
    private suspend fun queryAndroidGeocoder(query: String, limit: Int): List<AddressResult> {
        if (!Geocoder.isPresent()) return emptyList()
        val geocoder = Geocoder(context, Locale("pl", "PL"))

        return withTimeoutOrNull(ONLINE_GEOCODER_TIMEOUT_MS) {
            try {
                val rawAddresses: List<Address> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocationName(
                            query,
                            limit,
                            POZNAN_MIN_LAT,
                            POZNAN_MIN_LON,
                            POZNAN_MAX_LAT,
                            POZNAN_MAX_LON,
                            object : Geocoder.GeocodeListener {
                                override fun onGeocode(addresses: MutableList<Address>) {
                                    if (cont.isActive) cont.resume(addresses)
                                }

                                override fun onError(errorMessage: String?) {
                                    if (cont.isActive) cont.resume(emptyList())
                                }
                            }
                        )
                    }
                } else {
                    geocoder.getFromLocationName(
                        query,
                        limit,
                        POZNAN_MIN_LAT,
                        POZNAN_MIN_LON,
                        POZNAN_MAX_LAT,
                        POZNAN_MAX_LON
                    ).orEmpty()
                }

                rawAddresses.mapIndexedNotNull { idx, addr ->
                    val lat = addr.latitude
                    val lon = addr.longitude
                    if (lat !in POZNAN_MIN_LAT..POZNAN_MAX_LAT || lon !in POZNAN_MIN_LON..POZNAN_MAX_LON) {
                        return@mapIndexedNotNull null
                    }
                    val street = listOfNotNull(addr.thoroughfare, addr.subThoroughfare)
                        .joinToString(" ")
                        .trim()
                    val title = street.ifEmpty {
                        addr.featureName ?: addr.getAddressLine(0)?.substringBefore(",") ?: return@mapIndexedNotNull null
                    }
                    val subtitle = listOfNotNull(addr.subLocality, addr.locality)
                        .distinct()
                        .joinToString(", ")
                        .ifEmpty { "Poznań" }
                    AddressResult(
                        id = "geo_${idx}_${lat}_${lon}",
                        displayName = title,
                        subtitle = subtitle,
                        latitude = lat,
                        longitude = lon
                    )
                }.distinctBy { "${it.displayName.lowercase()}|${it.subtitle.lowercase()}" }
            } catch (_: Exception) {
                emptyList()
            }
        } ?: emptyList()
    }

    companion object {
        const val ONLINE_GEOCODER_TIMEOUT_MS = 1_500L
        private const val POZNAN_CENTER_LAT = 52.4064
        private const val POZNAN_CENTER_LON = 16.9252
        private const val POZNAN_MIN_LAT = 52.15
        private const val POZNAN_MAX_LAT = 52.62
        private const val POZNAN_MIN_LON = 16.45
        private const val POZNAN_MAX_LON = 17.35
    }
}
