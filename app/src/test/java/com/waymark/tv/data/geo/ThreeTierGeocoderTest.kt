package com.waymark.tv.data.geo

import com.waymark.tv.data.db.GeoCacheEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class ThreeTierGeocoderTest {

    private class InMemoryGeoCache : GeoCacheStorage {
        val map = mutableMapOf<String, GeoCacheEntity>()
        override suspend fun get(geoKey: String): GeoCacheEntity? = map[geoKey]
        override suspend fun upsert(entry: GeoCacheEntity) {
            map[entry.geoKey] = entry
        }
    }

    @Test
    fun `uses cache hit on second call for nearby coordinates in same grid cell`() = runTest {
        val cache = InMemoryGeoCache()
        var primaryCalls = 0
        val geocoder = ThreeTierGeocoder(
            cache = cache,
            primaryOnline = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String {
                    primaryCalls++
                    return "Kyoto, Japan"
                }
            },
            secondaryOnline = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? = null
            },
            offlineFallback = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? = null
            },
            isNetworkAvailable = { true }
        )

        assertEquals("Kyoto, Japan", geocoder.resolve(35.0116, 135.7681))
        assertEquals("Kyoto, Japan", geocoder.resolve(35.0120, 135.7684))
        assertEquals(1, primaryCalls)
    }

    @Test
    fun `falls back from primary online to secondary online, then offline when disconnected`() = runTest {
        val cache = InMemoryGeoCache()
        var online = false

        val offlineTsv = "32.0853\t34.7818\tTel Aviv\tIsrael\n35.0116\t135.7681\tKyoto\tJapan\n"
        val offlineIndex = OfflineCityIndex { ByteArrayInputStream(offlineTsv.toByteArray()) }

        val geocoder = ThreeTierGeocoder(
            cache = cache,
            primaryOnline = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? = null
            },
            secondaryOnline = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String = "Jaffa, Israel"
            },
            offlineFallback = offlineIndex,
            isNetworkAvailable = { online }
        )

        // Offline first -> resolves from offline index and caches as approximate
        assertEquals("Tel Aviv, Israel", geocoder.resolve(32.054, 34.752))
        assertEquals(true, cache.map["32.05,34.75"]?.isApproximate)

        // Back online -> refines approximate entry using secondary Nominatim fallback
        online = true
        assertEquals("Jaffa, Israel", geocoder.resolve(32.054, 34.752))
        assertEquals(false, cache.map["32.05,34.75"]?.isApproximate)
    }

    @Test
    fun `rejects Null Island 0,0 coordinates`() = runTest {
        val cache = InMemoryGeoCache()
        val geocoder = ThreeTierGeocoder(
            cache = cache,
            primaryOnline = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double) = "Invalid"
            },
            secondaryOnline = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? = null
            },
            offlineFallback = object : ReverseGeocodeProvider {
                override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? = null
            },
            isNetworkAvailable = { true }
        )
        assertNull(geocoder.resolve(0.0, 0.0))
    }

    @Test
    fun `formats PlaceNameFormatter without duplicating city-states`() {
        assertEquals("Singapore", PlaceNameFormatter.format("Singapore", null, "Singapore"))
        assertEquals("Kyoto, Japan", PlaceNameFormatter.format("Kyoto", "Kyoto Prefecture", "Japan"))
        assertEquals("Tuscany, Italy", PlaceNameFormatter.format(null, "Tuscany", "Italy"))
    }

    @Test
    fun `bundled worldwide offline cities index resolves Tel Aviv, Kyoto, Rome, and New York`() = runTest {
        val assetFile = java.io.File("src/main/assets/cities_en.tsv")
        org.junit.Assert.assertTrue("cities_en.tsv should exist", assetFile.exists())
        val index = OfflineCityIndex { assetFile.inputStream() }
        assertEquals("Tel Aviv, Israel", index.findNearest(32.0853, 34.7818))
        assertEquals("Kyoto, Japan", index.findNearest(35.0116, 135.7681))
        assertEquals("Rome, Italy", index.findNearest(41.9028, 12.4964))
        assertEquals("New York City, United States", index.findNearest(40.7128, -74.0060))
    }
}
