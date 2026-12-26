package com.waymark.tv.data.exif

import android.graphics.BitmapFactory
import androidx.exifinterface.media.ExifInterface
import com.waymark.tv.data.db.PhotoEntity
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

object GeoKeyFormatter {
    /**
     * Rounds coordinates to 2 decimal places (~1.1 km grid) so nearby photos
     * share a single cached reverse-geocoding lookup.
     */
    fun toKey(latitude: Double, longitude: Double): String {
        return String.format(Locale.US, "%.2f,%.2f", latitude, longitude)
    }

    fun isValidCoordinate(latitude: Double, longitude: Double): Boolean {
        if (latitude.isNaN() || longitude.isNaN()) return false
        if (latitude < -90.0 || latitude > 90.0 || longitude < -180.0 || longitude > 180.0) return false
        // Reject Null Island (0, 0) written by broken EXIF writers
        if (abs(latitude) < 0.0001 && abs(longitude) < 0.0001) return false
        return true
    }
}

object ExifMetadataReader {

    private val exifDatePatterns = listOf(
        "yyyy:MM:dd HH:mm:ss",
        "yyyy-MM-dd HH:mm:ss",
        "yyyy:MM:dd"
    )

    fun read(file: File): PhotoEntity? {
        if (!file.exists() || !file.isFile || !file.canRead()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(file.absolutePath, bounds) }

        var rawWidth = bounds.outWidth
        var rawHeight = bounds.outHeight
        var orientation = ExifInterface.ORIENTATION_NORMAL
        var takenAt: Long? = null
        var lat: Double? = null
        var lon: Double? = null
        var rawDeviceModel: String? = null
        var deviceName: String? = null

        runCatching {
            val exif = ExifInterface(file)
            orientation = exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )

            // Fallback dimensions from EXIF if BitmapFactory couldn't inspect HEIC bounds on older devices
            if (rawWidth <= 0 || rawHeight <= 0) {
                rawWidth = exif.getAttributeInt(ExifInterface.TAG_IMAGE_WIDTH, 0)
                rawHeight = exif.getAttributeInt(ExifInterface.TAG_IMAGE_LENGTH, 0)
            }

            val dateStr = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            takenAt = parseExifDate(dateStr)

            val latLong = exif.latLong
            if (latLong != null && GeoKeyFormatter.isValidCoordinate(latLong[0], latLong[1])) {
                lat = latLong[0]
                lon = latLong[1]
            }

            val make = exif.getAttribute(ExifInterface.TAG_MAKE)
            val model = exif.getAttribute(ExifInterface.TAG_MODEL)
            rawDeviceModel = DeviceNameFormatter.cleanRawModel(model)
            deviceName = DeviceNameFormatter.format(make, model)
        }

        val swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE

        val finalWidth = if (swapped) rawHeight else rawWidth
        val finalHeight = if (swapped) rawWidth else rawHeight
        val isPortrait = finalHeight > finalWidth && finalWidth > 0

        val geoKey = if (lat != null && lon != null) {
            GeoKeyFormatter.toKey(lat!!, lon!!)
        } else null

        return PhotoEntity(
            path = file.absolutePath,
            fileName = file.name,
            folderName = file.parentFile?.name.orEmpty(),
            fileSize = file.length(),
            lastModified = file.lastModified(),
            width = finalWidth.coerceAtLeast(0),
            height = finalHeight.coerceAtLeast(0),
            isPortrait = isPortrait,
            takenAtEpochMs = takenAt,
            latitude = lat,
            longitude = lon,
            geoKey = geoKey,
            rawDeviceModel = rawDeviceModel,
            deviceName = deviceName
        )
    }

    internal fun parseExifDate(raw: String?): Long? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() && !it.startsWith("0000") } ?: return null
        for (pattern in exifDatePatterns) {
            val parser = SimpleDateFormat(pattern, Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getDefault()
            }
            val parsed = runCatching { parser.parse(cleaned)?.time }.getOrNull()
            if (parsed != null && parsed > 0L) return parsed
        }
        return null
    }
}
