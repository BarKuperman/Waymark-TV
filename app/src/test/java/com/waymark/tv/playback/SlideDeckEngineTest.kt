package com.waymark.tv.playback

import com.waymark.tv.data.db.PhotoEntity
import com.waymark.tv.data.prefs.PortraitMode
import com.waymark.tv.data.prefs.ShuffleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.GregorianCalendar
import kotlin.random.Random

class SlideDeckEngineTest {

    private fun epochForYear(year: Int, month: Int = 6, day: Int = 15): Long {
        return GregorianCalendar(year, month - 1, day, 12, 0, 0).timeInMillis
    }

    private fun photo(
        id: Int,
        isPortrait: Boolean = false,
        takenAtMs: Long? = null,
        lat: Double? = null,
        lon: Double? = null
    ) = PhotoEntity(
        path = "/usb/photo_$id.jpg",
        fileName = "photo_$id.jpg",
        folderName = "usb",
        fileSize = 1024L,
        lastModified = 1000L,
        width = if (isPortrait) 3000 else 4000,
        height = if (isPortrait) 4000 else 3000,
        isPortrait = isPortrait,
        takenAtEpochMs = takenAtMs,
        latitude = lat,
        longitude = lon,
        geoKey = null,
        deviceName = null
    )

    @Test
    fun `cycles through all 1137 photos with zero repeats across every ShuffleMode`() {
        val years = listOf(2014, 2018, 2020, 2021, 2021, 2021, 2023, 2024, 2025, 2026)
        val photos = (1..1137).map { idx ->
            photo(
                id = idx,
                isPortrait = idx % 3 == 0,
                takenAtMs = epochForYear(years[idx % years.size])
            )
        }

        for (mode in ShuffleMode.entries) {
            val engine = SlideDeckEngine(
                photos = photos,
                portraitMode = PortraitMode.SIDE_BY_SIDE,
                preferSameTripPairing = false,
                shuffleMode = mode,
                random = Random(42)
            )

            val seen = mutableSetOf<String>()
            while (seen.size < photos.size) {
                val slide = engine.nextSlide()!!
                for (path in slide.photoPaths) {
                    assertTrue("Repeated photo in $mode before full cycle: $path", seen.add(path))
                }
            }
            assertEquals("Expected all 1137 photos in $mode", 1137, seen.size)
        }
    }

    @Test
    fun `BALANCED_BY_YEAR gives underrepresented years equal turns early in the deck`() {
        val photos = mutableListOf<PhotoEntity>()
        // 300 photos in 2021, 50 photos in 2024, 50 photos in 2026
        var id = 1
        repeat(300) { photos.add(photo(id++, takenAtMs = epochForYear(2021))) }
        repeat(50) { photos.add(photo(id++, takenAtMs = epochForYear(2024))) }
        repeat(50) { photos.add(photo(id++, takenAtMs = epochForYear(2026))) }

        val engine = SlideDeckEngine(
            photos = photos,
            portraitMode = PortraitMode.BLACK_BARS,
            shuffleMode = ShuffleMode.BALANCED_BY_YEAR,
            random = Random(123)
        )

        val first90Years = (1..90).map {
            val s = engine.nextSlide() as Slide.Single
            Calendar.getInstance().apply { timeInMillis = s.photo.takenAtEpochMs!! }.get(Calendar.YEAR)
        }
        val count2021 = first90Years.count { it == 2021 }
        val count2024 = first90Years.count { it == 2024 }
        val count2026 = first90Years.count { it == 2026 }

        // Each of the 3 years should get exactly 30 turns in the first 90 slides
        assertEquals(30, count2021)
        assertEquals(30, count2024)
        assertEquals(30, count2026)
    }

    @Test
    fun `FAVOR_RECENT surfaces newer years significantly more often early in the deck`() {
        val photos = mutableListOf<PhotoEntity>()
        var id = 1
        repeat(200) { photos.add(photo(id++, takenAtMs = epochForYear(2019))) }
        repeat(200) { photos.add(photo(id++, takenAtMs = epochForYear(2026))) }

        val engine = SlideDeckEngine(
            photos = photos,
            portraitMode = PortraitMode.BLACK_BARS,
            shuffleMode = ShuffleMode.FAVOR_RECENT,
            random = Random(77)
        )

        val first100 = (1..100).map {
            val s = engine.nextSlide() as Slide.Single
            Calendar.getInstance().apply { timeInMillis = s.photo.takenAtEpochMs!! }.get(Calendar.YEAR)
        }
        val count2026 = first100.count { it == 2026 }
        assertTrue("Expected >= 75 of first 100 photos to be from 2026, got $count2026", count2026 >= 75)
    }

    @Test
    fun `prefers pairing two portrait photos from the same trip`() {
        val dayMs = 24L * 60L * 60L * 1000L
        val japanTripDay1 = 1_700_000_000_000L
        val italyTripDay1 = japanTripDay1 + 90L * dayMs

        val photos = listOf(
            photo(1, isPortrait = true, takenAtMs = japanTripDay1, lat = 35.01, lon = 135.76),
            photo(2, isPortrait = true, takenAtMs = italyTripDay1, lat = 41.90, lon = 12.49),
            photo(3, isPortrait = true, takenAtMs = japanTripDay1 + 2L * dayMs, lat = 35.02, lon = 135.77),
            photo(4, isPortrait = true, takenAtMs = italyTripDay1 + 1L * dayMs, lat = 41.91, lon = 12.50)
        )

        val engine = SlideDeckEngine(
            photos = photos,
            portraitMode = PortraitMode.SIDE_BY_SIDE,
            preferSameTripPairing = true,
            random = Random(7)
        )

        val slide1 = engine.nextSlide() as Slide.Paired
        val slide2 = engine.nextSlide() as Slide.Paired

        val pair1Ids = setOf(slide1.left.fileName, slide1.right.fileName)
        val pair2Ids = setOf(slide2.left.fileName, slide2.right.fileName)

        val japanPair = setOf("photo_1.jpg", "photo_3.jpg")
        val italyPair = setOf("photo_2.jpg", "photo_4.jpg")
        assertTrue(
            "Expected Japan portraits paired together and Italy portraits paired together, got $pair1Ids and $pair2Ids",
            (pair1Ids == japanPair && pair2Ids == italyPair) ||
                (pair1Ids == italyPair && pair2Ids == japanPair)
        )
    }

    @Test
    fun `odd leftover portrait falls back gracefully to Single slide`() {
        val photos = listOf(
            photo(1, isPortrait = true),
            photo(2, isPortrait = true),
            photo(3, isPortrait = true)
        )
        val engine = SlideDeckEngine(
            photos = photos,
            portraitMode = PortraitMode.SIDE_BY_SIDE,
            preferSameTripPairing = false,
            random = Random(1)
        )

        val first = engine.nextSlide()
        val second = engine.nextSlide()
        assertTrue(first is Slide.Paired)
        assertTrue(second is Slide.Single)
    }

    @Test
    fun `previousSlide steps backward cleanly through history`() {
        val photos = (1..5).map { photo(it, isPortrait = false) }
        val engine = SlideDeckEngine(
            photos = photos,
            portraitMode = PortraitMode.BLACK_BARS,
            random = Random(99)
        )

        val s1 = engine.nextSlide()
        val s2 = engine.nextSlide()
        val s3 = engine.nextSlide()

        assertEquals(s2, engine.previousSlide())
        assertEquals(s1, engine.previousSlide())
        assertEquals(s2, engine.nextSlide())
        assertEquals(s3, engine.nextSlide())
    }
}
