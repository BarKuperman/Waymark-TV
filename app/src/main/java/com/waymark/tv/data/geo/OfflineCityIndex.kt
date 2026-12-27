package com.waymark.tv.data.geo

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Compact, zero-network offline reverse-geocoder backed by assets/cities_en.tsv.
 * Format per line: <lat>\t<lon>\t<city>\t<country>
 */
class OfflineCityIndex(
    private val streamOpener: () -> InputStream?
) : ReverseGeocodeProvider {

    constructor(context: Context, assetName: String = "cities_en.tsv") : this(
        streamOpener = {
            try {
                context.assets.open(assetName)
            } catch (_: Exception) {
                null
            }
        }
    )

    private val loadMutex = Mutex()
    @Volatile
    private var loaded = false
    private var lats = FloatArray(0)
    private var lons = FloatArray(0)
    private var labels = emptyArray<String>()

    override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? {
        return findNearest(latitude, longitude, maxDistanceKm = 60.0)
    }

    suspend fun findNearest(
        latitude: Double,
        longitude: Double,
        maxDistanceKm: Double = 60.0
    ): String? {
        ensureLoaded()
        if (lats.isEmpty()) return null

        val cosLat = cos(Math.toRadians(latitude))
        var bestIdx = -1
        var bestApproxSq = Double.MAX_VALUE

        val targetLat = latitude
        val targetLon = longitude

        for (i in lats.indices) {
            val dLat = targetLat - lats[i]
            val dLon = (targetLon - lons[i]) * cosLat
            val approxSq = dLat * dLat + dLon * dLon
            if (approxSq < bestApproxSq) {
                bestApproxSq = approxSq
                bestIdx = i
            }
        }

        if (bestIdx < 0) return null

        val exactKm = haversineKm(
            targetLat,
            targetLon,
            lats[bestIdx].toDouble(),
            lons[bestIdx].toDouble()
        )
        return if (exactKm <= maxDistanceKm) labels[bestIdx] else null
    }

    /**
     * Fast case-insensitive autocomplete search across all loaded cities (~31,871 entries).
     * Ranks prefix matches first, followed by substring matches, deduplicated and capped at [limit].
     */
    suspend fun search(query: String, limit: Int = 12): List<String> {
        return searchPlaces(query, limit).map { it.displayName }
    }

    /**
     * Same fast offline search returning [PlaceSearchResult] with real city coordinates.
     */
    suspend fun searchPlaces(query: String, limit: Int = 8): List<PlaceSearchResult> {
        val cleaned = query.trim()
        if (cleaned.length < 2 || limit <= 0) return emptyList()
        ensureLoaded()
        if (labels.isEmpty()) return emptyList()

        val prefixMatches = LinkedHashMap<String, PlaceSearchResult>(limit)
        val containsMatches = LinkedHashMap<String, PlaceSearchResult>(limit)

        for (i in labels.indices) {
            val label = labels[i]
            val key = label.lowercase()
            if (label.startsWith(cleaned, ignoreCase = true)) {
                if (key !in prefixMatches) {
                    prefixMatches[key] = PlaceSearchResult(
                        displayName = label,
                        subtitle = "Offline city index",
                        category = "City",
                        latitude = lats[i].toDouble(),
                        longitude = lons[i].toDouble(),
                        fromOnline = false
                    )
                }
                if (prefixMatches.size >= limit) break
            } else if (containsMatches.size < limit && label.contains(cleaned, ignoreCase = true)) {
                if (key !in containsMatches && key !in prefixMatches) {
                    containsMatches[key] = PlaceSearchResult(
                        displayName = label,
                        subtitle = "Offline city index",
                        category = "City",
                        latitude = lats[i].toDouble(),
                        longitude = lons[i].toDouble(),
                        fromOnline = false
                    )
                }
            }
        }

        val combined = ArrayList<PlaceSearchResult>(limit)
        combined.addAll(prefixMatches.values)
        for ((k, item) in containsMatches) {
            if (combined.size >= limit) break
            if (k !in prefixMatches) combined.add(item)
        }
        return combined
    }

    private suspend fun ensureLoaded() {
        if (loaded) return
        loadMutex.withLock {
            if (loaded) return
            withContext(Dispatchers.IO) {
                val latList = ArrayList<Float>(36_000)
                val lonList = ArrayList<Float>(36_000)
                val labelList = ArrayList<String>(36_000)

                streamOpener()?.use { stream ->
                    BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).useLines { lines ->
                        for (line in lines) {
                            if (line.isBlank() || line.startsWith("#")) continue
                            val parts = line.split('\t')
                            if (parts.size < 4) continue
                            val lat = parts[0].toFloatOrNull() ?: continue
                            val lon = parts[1].toFloatOrNull() ?: continue
                            val label = PlaceNameFormatter.format(parts[2], null, parts[3]) ?: continue
                            latList.add(lat)
                            lonList.add(lon)
                            labelList.add(label)
                        }
                    }
                }

                lats = latList.toFloatArray()
                lons = lonList.toFloatArray()
                labels = labelList.toTypedArray()
                loaded = true
            }
        }
    }

    companion object {
        private const val EARTH_RADIUS_KM = 6371.0

        fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dLat = Math.toRadians(lat2 - lat1)
            val dLon = Math.toRadians(lon2 - lon1)
            val a = sin(dLat / 2).pow(2) +
                cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
            return 2.0 * EARTH_RADIUS_KM * asin(sqrt(a.coerceIn(0.0, 1.0)))
        }
    }
}
