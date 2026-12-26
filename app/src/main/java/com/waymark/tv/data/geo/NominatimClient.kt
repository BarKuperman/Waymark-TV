package com.waymark.tv.data.geo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

interface ReverseGeocodeProvider {
    suspend fun reverseGeocode(latitude: Double, longitude: Double): String?
}

object PlaceNameFormatter {
    fun format(city: String?, region: String?, country: String?): String? {
        val primary = city?.trim()?.takeIf { it.isNotEmpty() }
            ?: region?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCountry = country?.trim()?.takeIf { it.isNotEmpty() }

        return when {
            primary != null && cleanCountry != null -> {
                if (primary.equals(cleanCountry, ignoreCase = true)) primary
                else "$primary, $cleanCountry"
            }
            primary != null -> primary
            cleanCountry != null -> cleanCountry
            else -> null
        }
    }
}

/**
 * Free OpenStreetMap Nominatim reverse-geocoding fallback (English-only).
 * Enforces >= 1.1s spacing between requests to comply with Nominatim usage policy.
 */
class NominatimClient(
    private val minIntervalMs: Long = 1_100L,
    private val connectTimeoutMs: Int = 5_000,
    private val readTimeoutMs: Int = 5_000
) : ReverseGeocodeProvider {

    private val rateLimitMutex = Mutex()
    private var lastRequestAtMs = 0L

    override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? {
        return withContext(Dispatchers.IO) {
            rateLimitMutex.withLock {
                val now = System.currentTimeMillis()
                val waitMs = (lastRequestAtMs + minIntervalMs) - now
                if (waitMs > 0) delay(waitMs)
                lastRequestAtMs = System.currentTimeMillis()
            }

            runCatching {
                val urlStr = String.format(
                    Locale.US,
                    "https://nominatim.openstreetmap.org/reverse?format=jsonv2&lat=%.5f&lon=%.5f&zoom=10&accept-language=en",
                    latitude,
                    longitude
                )
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("User-Agent", "WaymarkTV/1.0 (Android TV Photo Frame)")
                    setRequestProperty("Accept-Language", "en")
                    setRequestProperty("Accept", "application/json")
                }

                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching null
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    parseNominatimJson(body)
                } finally {
                    conn.disconnect()
                }
            }.getOrNull()
        }
    }

    companion object {
        internal fun parseNominatimJson(jsonBody: String): String? {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return null
            val addr = root.optJSONObject("address") ?: return null
            val city = addr.optString("city").takeIf { it.isNotBlank() }
                ?: addr.optString("town").takeIf { it.isNotBlank() }
                ?: addr.optString("village").takeIf { it.isNotBlank() }
                ?: addr.optString("municipality").takeIf { it.isNotBlank() }
                ?: addr.optString("county").takeIf { it.isNotBlank() }
            val region = addr.optString("state").takeIf { it.isNotBlank() }
                ?: addr.optString("region").takeIf { it.isNotBlank() }
            val country = addr.optString("country").takeIf { it.isNotBlank() }
            return PlaceNameFormatter.format(city, region, country)
        }
    }
}
