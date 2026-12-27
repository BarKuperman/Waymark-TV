package com.waymark.tv.data.geo

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.GregorianCalendar
import java.util.TimeZone

class LocationTaggingTest {

    @Test
    fun `upsertFileLocations preserves devices, folders, and other file metadata`() {
        val tempDir = Files.createTempDirectory("waymark_overrides_test").toFile()
        try {
            val file = File(tempDir, OverridesStore.OVERRIDES_FILE_NAME)
            file.writeText(
                """
                {
                  "devices": {
                    "Pixel 8 Pro": "Alex - Pixel 8 Pro"
                  },
                  "folders": {
                    "Old Scans": {
                      "location": "Rome, Italy"
                    }
                  },
                  "files": {
                    "IMG_001.JPG": {
                      "date": "May 2024",
                      "device": "Camera"
                    }
                  }
                }
                """.trimIndent()
            )

            // Add location to existing file (different casing) + brand new file
            val ok = OverridesStore.upsertFileLocations(
                targetFile = file,
                updates = mapOf(
                    "img_001.jpg" to "Kyoto, Japan",
                    "IMG_002.JPG" to "Osaka, Japan"
                )
            )
            assertTrue(ok)

            val reloaded = OverridesStore.loadFromFolder(tempDir.absolutePath)
            assertEquals("Alex - Pixel 8 Pro", reloaded.resolveDeviceAlias("Pixel 8 Pro"))
            assertEquals("Rome, Italy", reloaded.resolve("any.jpg", "Old Scans")?.location)

            val f1 = reloaded.resolve("IMG_001.JPG", "root")
            assertEquals("Kyoto, Japan", f1?.location)
            assertEquals("May 2024", f1?.dateLabel)
            assertEquals("Camera", f1?.deviceName)

            val f2 = reloaded.resolve("IMG_002.JPG", "root")
            assertEquals("Osaka, Japan", f2?.location)

            // Clear location on IMG_001 (keeps date/device) and IMG_002 (removes empty entry)
            assertTrue(
                OverridesStore.upsertFileLocations(
                    targetFile = file,
                    updates = mapOf(
                        "IMG_001.JPG" to null,
                        "IMG_002.JPG" to null
                    )
                )
            )
            val afterClear = OverridesStore.loadFromFolder(tempDir.absolutePath)
            val f1Cleared = afterClear.resolve("IMG_001.JPG", "root")
            assertNull(f1Cleared?.location)
            assertEquals("May 2024", f1Cleared?.dateLabel)
            assertNull(afterClear.resolve("IMG_002.JPG", "root"))
            assertEquals("Alex - Pixel 8 Pro", afterClear.resolveDeviceAlias("Pixel 8 Pro"))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `upsertFileLocations returns false gracefully for missing directory`() {
        val impossible = File("non_existent_waymark_dir_xyz/waymark_overrides.json")
        assertFalse(OverridesStore.upsertFileLocations(impossible, mapOf("a.jpg" to "Paris, France")))
    }

    @Test
    fun `offline city index search returns fast prefix-ranked matches`() = runTest {
        val assetFile = File("src/main/assets/cities_en.tsv")
        assertTrue("cities_en.tsv should exist", assetFile.exists())
        val index = OfflineCityIndex { assetFile.inputStream() }

        val kyoto = index.search("kyot", limit = 5)
        assertTrue("Expected Kyoto, Japan in $kyoto", kyoto.firstOrNull() == "Kyoto, Japan")

        val telAviv = index.search("tel av", limit = 5)
        assertTrue("Expected Tel Aviv, Israel in $telAviv", telAviv.contains("Tel Aviv, Israel"))

        val shortQuery = index.search("a", limit = 5)
        assertTrue("Single-char query should return empty", shortQuery.isEmpty())
    }

    @Test
    fun `localDayBounds spans exact midnight to end of day`() {
        val tz = TimeZone.getTimeZone("UTC")
        val midday = GregorianCalendar(tz).apply {
            set(2025, 9, 14, 15, 30, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis

        val (start, end) = LocationTagRepository.localDayBounds(midday, tz)
        assertEquals(86_399_999L, end - start)
        assertTrue(midday in start..end)
    }

    @Test
    fun `parses Photon GeoJSON landmarks, parks, and coordinates cleanly`() {
        val sample = """
            {
              "features": [
                {
                  "geometry": { "coordinates": [35.3536, 31.3156], "type": "Point" },
                  "properties": {
                    "name": "Masada",
                    "state": "Southern District",
                    "country": "Israel",
                    "osm_key": "historic",
                    "osm_value": "archaeological_site"
                  }
                },
                {
                  "geometry": { "coordinates": [-109.5925, 38.7331], "type": "Point" },
                  "properties": {
                    "name": "Arches National Park",
                    "state": "Utah",
                    "country": "United States",
                    "osm_key": "boundary",
                    "osm_value": "national_park"
                  }
                }
              ]
            }
        """.trimIndent()

        val parsed = PhotonPlaceSearcher.parsePhotonJson(sample, limit = 8)
        assertEquals(2, parsed.size)
        assertEquals("Masada, Israel", parsed[0].displayName)
        assertEquals("Landmark", parsed[0].category)
        assertEquals(31.3156, parsed[0].latitude!!, 1e-4)
        assertEquals(35.3536, parsed[0].longitude!!, 1e-4)

        assertEquals("Arches National Park, United States", parsed[1].displayName)
        assertEquals("National Park", parsed[1].category)
    }

    @Test
    fun `upsertFileLocationEntries saves and reads back GPS lat and lon`() {
        val tempDir = Files.createTempDirectory("waymark_coords_test").toFile()
        try {
            val file = File(tempDir, OverridesStore.OVERRIDES_FILE_NAME)
            val ok = OverridesStore.upsertFileLocationEntries(
                targetFile = file,
                updates = mapOf(
                    "IMG_500.JPG" to FileLocationUpdate(
                        location = "Masada, Israel",
                        latitude = 31.3156,
                        longitude = 35.3536
                    )
                )
            )
            assertTrue(ok)
            val loaded = OverridesStore.loadFromFolder(tempDir.absolutePath)
            val entry = loaded.resolve("IMG_500.JPG", "root")
            assertEquals("Masada, Israel", entry?.location)
            assertEquals(31.3156, entry?.latitude!!, 1e-4)
            assertEquals(35.3536, entry.longitude!!, 1e-4)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
