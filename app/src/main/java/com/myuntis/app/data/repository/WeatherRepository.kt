package com.myuntis.app.data.repository

import com.google.gson.Gson
import com.google.gson.JsonParser
import com.myuntis.app.data.local.DataStoreManager
import com.myuntis.app.data.network.UntisApiHelper
import com.myuntis.app.data.network.UntisApiService
import com.myuntis.app.domain.model.WeatherCondition
import com.myuntis.app.domain.model.WeatherSnapshot
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

data class WeatherUiState(
    val isLoading: Boolean = false,
    val snapshot: WeatherSnapshot? = null,
    val resolvedLocation: String = "",
    val error: String? = null
)

private data class CachedSchoolWeather(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val locationName: String = "",
    val resolvedAddress: String = "",
    val snapshot: WeatherSnapshot? = null
)

object SchoolLocationParser {
    private val POSTAL_CITY_REGEX = Regex("""\b\d{4,5}\s+([A-Za-zÀ-ÖØ-öø-ÿ][A-Za-zÀ-ÖØ-öø-ÿ\-\s/]{1,40})""")
    private val POSTAL_ONLY_REGEX = Regex("""\b(\d{4,5})\b""")
    private val LEADING_POSTAL_REGEX = Regex("""^\d{4,5}\s+""")
    private val SCHOOL_PREFIX_REGEX = Regex("""^(lbs|htl|hak|hlw|gym|bg|brg|borg|nms|ms|rs|gs|vs|bbs|bbz|fos|bs|os|iss|igs|gesamtschule|realschule|gymnasium)[\-\s_]+""", RegexOption.IGNORE_CASE)

    /**
     * Extracts geocoding-friendly place queries (city, town, postal code)
     * from WebUntis school address, display name, and login slug.
     */
    fun extractQueries(
        address: String,
        schoolName: String,
        schoolLogin: String
    ): List<String> {
        val result = LinkedHashSet<String>()
        val cleanAddr = address.replace('\n', ',').replace(';', ',').trim()

        // 1. "<PLZ> <Stadt>" matches
        POSTAL_CITY_REGEX.findAll(cleanAddr).forEach { match ->
            val cityPart = match.groupValues[1]
                .substringBefore(',')
                .trim()
                .trimEnd('-', '/', '.')
            if (cityPart.length >= 2) {
                result.add(cityPart)
            }
        }

        // 2. Comma segments (usually last or second-to-last segment is city or country)
        val segments = cleanAddr.split(',')
            .map { it.trim() }
            .filter { it.isNotBlank() }
        for (seg in segments.asReversed()) {
            val withoutPostal = seg.replace(LEADING_POSTAL_REGEX, "").trim()
            val hasHouseNumber = withoutPostal.any { it.isDigit() }
            if (withoutPostal.length >= 2 && !hasHouseNumber && !withoutPostal.equals("Deutschland", true) &&
                !withoutPostal.equals("Österreich", true) && !withoutPostal.equals("Italien", true) &&
                !withoutPostal.equals("Italia", true) && !withoutPostal.equals("Schweiz", true)
            ) {
                result.add(withoutPostal)
            }
        }

        // 3. Postal code fallback
        POSTAL_ONLY_REGEX.findAll(cleanAddr).forEach { m ->
            result.add(m.groupValues[1])
        }

        // 4. Last meaningful word of school displayName (e.g. "BBZ Ch. J. Tschuggmall Brixen")
        val cleanName = schoolName.trim()
        if (cleanName.isNotBlank()) {
            val lastToken = cleanName.split(Regex("""[\s,/\-]+"""))
                .lastOrNull { it.length >= 3 && it.none { c -> c.isDigit() } }
            if (!lastToken.isNullOrBlank()) result.add(lastToken)
            result.add(cleanName)
        }

        // 5. Login slug fallback (e.g. "lbs-brixen" -> "brixen")
        val slugClean = schoolLogin.trim().replace(SCHOOL_PREFIX_REGEX, "")
            .replace('-', ' ')
            .replace('_', ' ')
            .trim()
        if (slugClean.length >= 2) result.add(slugClean)

        return result.filter { it.length >= 2 }
    }
}

object WeatherCodeMapper {
    fun fromWmoCode(code: Int): WeatherCondition = when (code) {
        0 -> WeatherCondition.CLEAR
        1, 2, 3 -> WeatherCondition.CLOUDY
        45, 48 -> WeatherCondition.FOG
        51, 53, 55, 56, 57, 61, 63, 65, 66, 67, 80, 81, 82 -> WeatherCondition.RAIN
        71, 73, 75, 77, 85, 86 -> WeatherCondition.SNOW
        95, 96, 99 -> WeatherCondition.STORM
        else -> WeatherCondition.CLOUDY
    }
}

@Singleton
class WeatherRepository @Inject constructor(
    private val apiService: UntisApiService,
    private val dataStore: DataStoreManager
) {
    private val gson = Gson()
    private val mutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _weatherState = MutableStateFlow(WeatherUiState())
    val weatherState: StateFlow<WeatherUiState> = _weatherState.asStateFlow()

    init {
        scope.launch {
            combine(
                dataStore.personalizationSettings,
                dataStore.activeAccountId,
                dataStore.accounts,
                dataStore.loginCredentials
            ) { personalization, activeId, accounts, creds ->
                val acc = accounts.firstOrNull { it.id == activeId }
                Triple(personalization.weatherEnabled || personalization.duckEnabled, acc, creds)
            }.distinctUntilChanged().collect { (enabled, acc, creds) ->
                if (!enabled) {
                    _weatherState.value = WeatherUiState()
                    return@collect
                }
                val schoolLogin = acc?.school?.ifBlank { creds.school } ?: creds.school
                val server = acc?.server?.ifBlank { creds.server } ?: creds.server
                if (schoolLogin.isBlank() && server.isBlank()) return@collect
                loadWeatherForSchool(
                    accountId = acc?.id,
                    schoolLogin = schoolLogin,
                    server = server,
                    schoolName = acc?.schoolName.orEmpty(),
                    schoolAddress = acc?.safeSchoolAddress.orEmpty(),
                    force = false
                )
            }
        }
    }

    fun refreshWeather() {
        scope.launch {
            val personalization = dataStore.personalizationSettings.first()
            if (!personalization.weatherEnabled && !personalization.duckEnabled) return@launch
            val activeId = dataStore.activeAccountId.first()
            val acc = dataStore.accounts.first().firstOrNull { it.id == activeId }
            val creds = dataStore.loginCredentials.first()
            loadWeatherForSchool(
                accountId = acc?.id,
                schoolLogin = acc?.school?.ifBlank { creds.school } ?: creds.school,
                server = acc?.server?.ifBlank { creds.server } ?: creds.server,
                schoolName = acc?.schoolName.orEmpty(),
                schoolAddress = acc?.safeSchoolAddress.orEmpty(),
                force = true
            )
        }
    }

    private suspend fun loadWeatherForSchool(
        accountId: String?,
        schoolLogin: String,
        server: String,
        schoolName: String,
        schoolAddress: String,
        force: Boolean
    ) {
        mutex.withLock {
            val schoolKey = buildSchoolKey(server, schoolLogin)
            val cached = dataStore.loadSchoolWeatherCacheRaw(schoolKey)?.let { raw ->
                runCatching { gson.fromJson(raw, CachedSchoolWeather::class.java) }.getOrNull()
            }

            if (cached?.snapshot != null) {
                _weatherState.update {
                    it.copy(
                        snapshot = cached.snapshot,
                        resolvedLocation = cached.locationName.ifBlank { cached.resolvedAddress },
                        error = null
                    )
                }
                val age = System.currentTimeMillis() - cached.snapshot.updatedAtMs
                if (!force && age in 0 until WEATHER_CACHE_MAX_AGE_MS) {
                    return
                }
            }

            _weatherState.update { it.copy(isLoading = true, error = null) }

            try {
                var resolvedAddress = schoolAddress.ifBlank { cached?.resolvedAddress.orEmpty() }
                if (resolvedAddress.isBlank()) {
                    resolvedAddress = fetchSchoolAddressFromSearch(schoolLogin, server, schoolName).orEmpty()
                    if (resolvedAddress.isNotBlank() && accountId != null) {
                        dataStore.updateAccountSchoolAddress(accountId, resolvedAddress)
                    }
                }

                var lat = cached?.latitude ?: 0.0
                var lon = cached?.longitude ?: 0.0
                var locationName = cached?.locationName.orEmpty()

                if ((lat == 0.0 && lon == 0.0) || locationName.isBlank()) {
                    val queries = SchoolLocationParser.extractQueries(
                        address = resolvedAddress,
                        schoolName = schoolName,
                        schoolLogin = schoolLogin
                    )
                    val geo = geocodeFirstMatch(queries)
                    if (geo == null) {
                        _weatherState.update {
                            it.copy(
                                isLoading = false,
                                resolvedLocation = resolvedAddress.ifBlank { schoolName },
                                error = "Schulort konnte nicht lokalisiert werden."
                            )
                        }
                        return
                    }
                    lat = geo.latitude
                    lon = geo.longitude
                    locationName = geo.name
                }

                val snapshot = fetchCurrentWeather(lat, lon, locationName)
                if (snapshot == null) {
                    _weatherState.update {
                        it.copy(
                            isLoading = false,
                            resolvedLocation = locationName,
                            error = "Wetterdaten derzeit nicht erreichbar."
                        )
                    }
                    return
                }

                val updatedCache = CachedSchoolWeather(
                    latitude = lat,
                    longitude = lon,
                    locationName = locationName,
                    resolvedAddress = resolvedAddress,
                    snapshot = snapshot
                )
                dataStore.saveSchoolWeatherCacheRaw(schoolKey, gson.toJson(updatedCache))
                _weatherState.value = WeatherUiState(
                    isLoading = false,
                    snapshot = snapshot,
                    resolvedLocation = locationName,
                    error = null
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _weatherState.update {
                    it.copy(
                        isLoading = false,
                        error = "Wetterdienst nicht erreichbar."
                    )
                }
            }
        }
    }

    private suspend fun fetchSchoolAddressFromSearch(
        schoolLogin: String,
        server: String,
        schoolName: String
    ): String? {
        val searchQueries = listOfNotNull(
            schoolName.takeIf { it.isNotBlank() },
            schoolLogin.takeIf { it.isNotBlank() }
        ).distinct()
        for (q in searchQueries) {
            val resp = runCatching {
                apiService.searchSchools(
                    UntisApiHelper.buildSchoolSearchUrl(),
                    UntisApiHelper.buildSchoolSearchRequest(q)
                )
            }.getOrNull() ?: continue
            val schools = resp.takeIf { it.isSuccessful }?.body()?.result?.schools.orEmpty()
            val match = schools.firstOrNull {
                it.loginName.equals(schoolLogin, ignoreCase = true) ||
                    it.server.equals(server, ignoreCase = true)
            } ?: schools.firstOrNull()
            val addr = match?.address?.trim()
            if (!addr.isNullOrBlank()) return addr
        }
        return null
    }

    private data class GeoMatch(val latitude: Double, val longitude: Double, val name: String)

    private suspend fun geocodeFirstMatch(queries: List<String>): GeoMatch? {
        for (q in queries) {
            val encoded = URLEncoder.encode(q, "UTF-8")
            val url = "https://geocoding-api.open-meteo.com/v1/search?name=$encoded&count=3&language=de&format=json"
            val resp = runCatching { apiService.getRawJson(url) }.getOrNull() ?: continue
            if (!resp.isSuccessful) continue
            val raw = runCatching { resp.body()?.string() }.getOrNull().orEmpty()
            if (raw.isBlank()) continue
            val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: continue
            val results = root.getAsJsonArray("results") ?: continue
            val first = results.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
            val lat = first.get("latitude")?.takeIf { it.isJsonPrimitive }?.asDouble ?: continue
            val lon = first.get("longitude")?.takeIf { it.isJsonPrimitive }?.asDouble ?: continue
            val name = first.get("name")?.takeIf { it.isJsonPrimitive }?.asString?.trim()
                ?.takeIf { it.isNotBlank() } ?: q
            return GeoMatch(lat, lon, name)
        }
        return null
    }

    private suspend fun fetchCurrentWeather(
        lat: Double,
        lon: Double,
        locationName: String
    ): WeatherSnapshot? {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=$lat&longitude=$lon" +
            "&current=temperature_2m,weather_code,is_day&timezone=auto"
        val resp = runCatching { apiService.getRawJson(url) }.getOrNull() ?: return null
        if (!resp.isSuccessful) return null
        val raw = runCatching { resp.body()?.string() }.getOrNull().orEmpty()
        if (raw.isBlank()) return null
        val root = runCatching { JsonParser.parseString(raw).asJsonObject }.getOrNull() ?: return null
        val current = root.getAsJsonObject("current") ?: return null
        val temp = current.get("temperature_2m")?.takeIf { it.isJsonPrimitive }?.asDouble ?: return null
        val code = current.get("weather_code")?.takeIf { it.isJsonPrimitive }?.asInt ?: 0
        val isDayInt = current.get("is_day")?.takeIf { it.isJsonPrimitive }?.asInt ?: 1
        return WeatherSnapshot(
            condition = WeatherCodeMapper.fromWmoCode(code),
            temperatureC = temp,
            isDay = isDayInt == 1,
            locationName = locationName,
            weatherCode = code,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    private fun buildSchoolKey(server: String, schoolLogin: String): String =
        "${server.trim().lowercase()}_${schoolLogin.trim().lowercase()}"
            .replace(Regex("[^a-z0-9_\\-]"), "_")

    companion object {
        private const val WEATHER_CACHE_MAX_AGE_MS = 20 * 60 * 1000L
    }
}
