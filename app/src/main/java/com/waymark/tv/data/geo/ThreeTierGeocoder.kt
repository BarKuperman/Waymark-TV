package com.waymark.tv.data.geo

import com.waymark.tv.data.db.GeoCacheDao
import com.waymark.tv.data.db.GeoCacheEntity
import com.waymark.tv.data.db.GeoPointProjection
import com.waymark.tv.data.exif.GeoKeyFormatter
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

interface GeoCacheStorage {
    suspend fun get(geoKey: String): GeoCacheEntity?
    suspend fun upsert(entry: GeoCacheEntity)
}

class RoomGeoCacheStorage(private val dao: GeoCacheDao) : GeoCacheStorage {
    override suspend fun get(geoKey: String): GeoCacheEntity? = dao.get(geoKey)
    override suspend fun upsert(entry: GeoCacheEntity) = dao.upsert(entry)
}

/**
 * 3-tier English-only reverse-geocoding pipeline:
 *  1. Local Room cache (0 ms, offline, bucketed to ~1.1 km grid cells)
 *  2. Online lookup: Android Geocoder (Google Play Services) -> OpenStreetMap Nominatim fallback
 *  3. Bundled offline cities index (instant fallback if TV is offline; refined once back online)
 */
class ThreeTierGeocoder(
    private val cache: GeoCacheStorage,
    private val primaryOnline: ReverseGeocodeProvider,
    private val secondaryOnline: ReverseGeocodeProvider,
    private val offlineFallback: ReverseGeocodeProvider,
    private val isNetworkAvailable: () -> Boolean,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val keyLocks = ConcurrentHashMap<String, Mutex>()

    suspend fun resolve(latitude: Double, longitude: Double): String? {
        if (!GeoKeyFormatter.isValidCoordinate(latitude, longitude)) return null
        val geoKey = GeoKeyFormatter.toKey(latitude, longitude)

        val lock = keyLocks.computeIfAbsent(geoKey) { Mutex() }
        return lock.withLock {
            // Tier 1: Local Room cache
            val cached = cache.get(geoKey)
            if (cached != null && (!cached.isApproximate || !isNetworkAvailable())) {
                return@withLock cached.displayName
            }

            // Tier 2: On-TV Online Reverse Geocoding (Android Geocoder -> Nominatim)
            if (isNetworkAvailable()) {
                val onlineName = primaryOnline.reverseGeocode(latitude, longitude)
                    ?: secondaryOnline.reverseGeocode(latitude, longitude)

                if (!onlineName.isNullOrBlank()) {
                    cache.upsert(
                        GeoCacheEntity(
                            geoKey = geoKey,
                            displayName = onlineName,
                            isApproximate = false,
                            updatedAt = clockMs()
                        )
                    )
                    return@withLock onlineName
                }
            }

            // If we already had an approximate cached value, keep returning it
            if (cached != null) return@withLock cached.displayName

            // Tier 3: Bundled Offline Cities Fallback
            val offlineName = offlineFallback.reverseGeocode(latitude, longitude)
            if (!offlineName.isNullOrBlank()) {
                cache.upsert(
                    GeoCacheEntity(
                        geoKey = geoKey,
                        displayName = offlineName,
                        isApproximate = true,
                        updatedAt = clockMs()
                    )
                )
                return@withLock offlineName
            }

            null
        }
    }

    suspend fun preResolveAll(
        points: List<GeoPointProjection>,
        onProgress: (done: Int, total: Int) -> Unit
    ) {
        val total = points.size
        onProgress(0, total)
        points.forEachIndexed { index, point ->
            resolve(point.latitude, point.longitude)
            onProgress(index + 1, total)
        }
    }
}
