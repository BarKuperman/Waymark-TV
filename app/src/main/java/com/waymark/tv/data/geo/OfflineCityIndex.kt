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
