package com.waymark.tv.data.geo

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class PlaceSearchResult(
    val displayName: String,
    val subtitle: String,
    val category: String,
    val latitude: Double?,
    val longitude: Double?,
    val fromOnline: Boolean
)

/**
 * Fast, free OpenStreetMap autocomplete search powered by Photon (https://photon.komoot.io).
 * Finds cities, villages, national parks, landmarks, beaches, and islands worldwide along
 * with their exact GPS coordinates (no API key required).
 */
class PhotonPlaceSearcher(
    private val connectTimeoutMs: Int = 4_000,
    private val readTimeoutMs: Int = 4_000
) {
    suspend fun search(query: String, limit: Int = 8): List<PlaceSearchResult> =
        withContext(Dispatchers.IO) {
            val cleaned = query.trim()
            if (cleaned.length < 2) return@withContext emptyList()

            runCatching {
                val encoded = URLEncoder.encode(cleaned, "UTF-8")
                val urlStr = "https://photon.komoot.io/api/?q=$encoded&lang=en&limit=${(limit * 2).coerceAtMost(20)}"
                val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = connectTimeoutMs
                    readTimeout = readTimeoutMs
                    setRequestProperty("User-Agent", "WaymarkTV/1.0 (Android TV Photo Frame)")
                    setRequestProperty("Accept", "application/json")
                }

                try {
                    if (conn.responseCode != HttpURLConnection.HTTP_OK) return@runCatching emptyList()
                    val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    parsePhotonJson(body, limit)
                } finally {
                    conn.disconnect()
                }
            }.getOrDefault(emptyList())
        }

    companion object {
        internal fun parsePhotonJson(jsonBody: String, limit: Int = 8): List<PlaceSearchResult> {
            val root = runCatching { JSONObject(jsonBody) }.getOrNull() ?: return emptyList()
            val features = root.optJSONArray("features") ?: return emptyList()

            val seen = LinkedHashSet<String>()
            val results = ArrayList<PlaceSearchResult>(limit)

            for (i in 0 until features.length()) {
                val feature = features.optJSONObject(i) ?: continue
                val props = feature.optJSONObject("properties") ?: continue
                val geom = feature.optJSONObject("geometry")
                val coords = geom?.optJSONArray("coordinates")
                val lon = coords?.optDouble(0)?.takeIf { !it.isNaN() }
                val lat = coords?.optDouble(1)?.takeIf { !it.isNaN() }

                val name = props.optString("name").trim().takeIf { it.isNotEmpty() }
                val city = props.optString("city").trim().takeIf { it.isNotEmpty() }
                val state = props.optString("state").trim().takeIf { it.isNotEmpty() }
                val country = props.optString("country").trim().takeIf { it.isNotEmpty() }
                val osmValue = props.optString("osm_value").trim()
                val osmKey = props.optString("osm_key").trim()
                val type = props.optString("type").trim()

                val primary = name ?: city ?: state ?: continue
                val displayName = PlaceNameFormatter.format(primary, null, country) ?: primary
                if (!seen.add(displayName.lowercase())) continue

                val category = formatCategory(osmKey, osmValue, type)
                val subtitleParts = listOfNotNull(
                    city?.takeIf { !it.equals(primary, ignoreCase = true) },
                    state?.takeIf { !it.equals(primary, ignoreCase = true) && !it.equals(city, ignoreCase = true) },
                    category
                )
                val subtitle = subtitleParts.joinToString(" · ").ifEmpty { country.orEmpty() }

                results.add(
                    PlaceSearchResult(
                        displayName = displayName,
                        subtitle = subtitle,
                        category = category,
                        latitude = lat,
                        longitude = lon,
                        fromOnline = true
                    )
                )
                if (results.size >= limit) break
            }
            return results
        }

        private fun formatCategory(osmKey: String, osmValue: String, type: String): String {
            return when {
                osmValue.equals("national_park", ignoreCase = true) -> "National Park"
                osmValue.equals("nature_reserve", ignoreCase = true) -> "Nature Reserve"
                osmValue.equals("beach", ignoreCase = true) -> "Beach"
                osmValue.equals("peak", ignoreCase = true) || osmValue.equals("mountain", ignoreCase = true) -> "Mountain"
                osmValue.equals("island", ignoreCase = true) -> "Island"
                osmValue.equals("water", ignoreCase = true) || osmValue.equals("lake", ignoreCase = true) -> "Lake"
                osmValue.equals("city", ignoreCase = true) -> "City"
                osmValue.equals("town", ignoreCase = true) -> "Town"
                osmValue.equals("village", ignoreCase = true) || osmValue.equals("hamlet", ignoreCase = true) -> "Village"
                osmKey.equals("historic", ignoreCase = true) || osmKey.equals("tourism", ignoreCase = true) -> "Landmark"
                osmKey.equals("natural", ignoreCase = true) -> "Nature"
                type.equals("city", ignoreCase = true) -> "City"
                type.equals("locality", ignoreCase = true) -> "Area"
                type.equals("district", ignoreCase = true) -> "District"
                type.equals("state", ignoreCase = true) -> "Region"
                type.equals("country", ignoreCase = true) -> "Country"
                else -> "Place"
            }
        }
    }
}
