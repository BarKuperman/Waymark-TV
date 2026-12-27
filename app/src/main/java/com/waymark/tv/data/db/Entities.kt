package com.waymark.tv.data.db

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "photos",
    indices = [
        Index(value = ["geoKey"]),
        Index(value = ["isPortrait"]),
        Index(value = ["lastShownAt"])
    ]
)
data class PhotoEntity(
    @PrimaryKey val path: String,
    val fileName: String,
    val folderName: String,
    val fileSize: Long,
    val lastModified: Long,
    val width: Int,
    val height: Int,
    val isPortrait: Boolean,
    val takenAtEpochMs: Long?,
    /** Exact raw EXIF latitude preserved for v2 corner mini-map support. */
    val latitude: Double?,
    /** Exact raw EXIF longitude preserved for v2 corner mini-map support. */
    val longitude: Double?,
    /** Grid-quantized coordinate key (~1.1 km precision) for shared geocache lookup. */
    val geoKey: String?,
    /** Raw cleaned EXIF model code (e.g. "HD1900", "SM-S906E") for unambiguous alias matching. */
    val rawDeviceModel: String? = null,
    /** Normalized generic camera/phone name from EXIF Make + Model. */
    val deviceName: String?,
    /** Optional manually tagged location (mirrored to USB waymark_overrides.json). */
    val manualLocation: String? = null,
    val lastShownAt: Long = 0L
)

data class DeviceSummaryProjection(
    val rawDeviceModel: String?,
    val deviceName: String?,
    val photoCount: Int
)

@Entity(tableName = "geo_cache")
data class GeoCacheEntity(
    @PrimaryKey val geoKey: String,
    val displayName: String,
    val isApproximate: Boolean,
    val updatedAt: Long
)

data class GeoPointProjection(
    val geoKey: String,
    val latitude: Double,
    val longitude: Double
)

data class LibraryStats(
    val totalPhotos: Int = 0,
    val photosWithGps: Int = 0,
    val portraitCount: Int = 0,
    val cachedLocations: Int = 0
)
