package com.waymark.tv.data.geo

import com.waymark.tv.data.db.GeoCacheDao
import com.waymark.tv.data.db.PhotoDao
import com.waymark.tv.data.db.PhotoEntity
import com.waymark.tv.data.exif.GeoKeyFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar
import java.util.TimeZone

data class LocationSuggestion(
    val label: String,
    val badge: String,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class TagContext(
    val targetPhoto: PhotoEntity,
    val currentLocation: String?,
    val hasManualTag: Boolean,
    /** All untagged photos taken on the same local calendar day (including target if untagged). */
    val sameDayUntaggedPhotos: List<PhotoEntity>,
    val suggestions: List<LocationSuggestion>
)

data class TagSaveResult(
    val updatedCount: Int,
    val updatedPaths: Set<String>,
    val appliedLocation: String?,
    val appliedLatitude: Double?,
    val appliedLongitude: Double?,
    val savedToUsb: Boolean
)

data class PlaceSearchOutcome(
    val results: List<PlaceSearchResult>,
    val usedOnline: Boolean
)

/**
 * Coordinates smart 1-click location suggestions, online Photon + offline city search,
 * same-day batch scope, and dual Room + USB `waymark_overrides.json` persistence (including GPS coords).
 */
class LocationTagRepository(
    private val photoDao: PhotoDao,
    private val geoCacheDao: GeoCacheDao,
    private val photonSearcher: PhotonPlaceSearcher,
    private val offlineCityIndex: OfflineCityIndex,
    private val isNetworkAvailable: () -> Boolean
) {

    suspend fun buildTagContext(
        photoPath: String,
        currentResolvedLocation: String?,
        pairedPartnerLocation: String?,
        pairedPartnerLat: Double?,
        pairedPartnerLon: Double?,
        overridesStore: OverridesStore
    ): TagContext? = withContext(Dispatchers.IO) {
        val photo = photoDao.getByPath(photoPath) ?: return@withContext null
        val fileOverride = overridesStore.resolve(photo.fileName, photo.folderName)
        val hasManualTag = !photo.manualLocation.isNullOrBlank() || !fileOverride?.location.isNullOrBlank()

        val takenAt = photo.takenAtEpochMs
        val sameDayUntagged = if (takenAt != null && takenAt > 0L) {
            val (dayStart, dayEnd) = localDayBounds(takenAt)
            val untagged = photoDao.getUntaggedPhotosInRange(dayStart, dayEnd)
            if (untagged.any { it.path == photo.path }) untagged else listOf(photo) + untagged
        } else {
            listOf(photo)
        }

        val suggestions = buildRankedSuggestions(
            takenAtEpochMs = takenAt,
            pairedPartnerLocation = pairedPartnerLocation,
            pairedPartnerLat = pairedPartnerLat,
            pairedPartnerLon = pairedPartnerLon
        )

        TagContext(
            targetPhoto = photo,
            currentLocation = currentResolvedLocation,
            hasManualTag = hasManualTag,
            sameDayUntaggedPhotos = sameDayUntagged,
            suggestions = suggestions
        )
    }

    /**
     * Searches OpenStreetMap Photon online first (finds national parks, beaches, landmarks,
     * villages, and cities + real GPS coords), falling back seamlessly to the bundled
     * 31,871-city offline index whenever offline or if online search returns nothing.
     */
    suspend fun searchPlaces(query: String, limit: Int = 8): PlaceSearchOutcome {
        val trimmed = query.trim()
        if (trimmed.length < 2) return PlaceSearchOutcome(emptyList(), usedOnline = false)

        if (isNetworkAvailable()) {
            val online = photonSearcher.search(trimmed, limit)
            if (online.isNotEmpty()) {
                return PlaceSearchOutcome(online, usedOnline = true)
            }
        }

        val offline = offlineCityIndex.searchPlaces(trimmed, limit)
        return PlaceSearchOutcome(offline, usedOnline = false)
    }

    suspend fun applyTag(
        photosToTag: List<PhotoEntity>,
        location: String?,
        latitude: Double? = null,
        longitude: Double? = null,
        preferredOverridesPath: String?,
        activeFolderPath: String?,
        usbRootPath: String?
    ): TagSaveResult = withContext(Dispatchers.IO) {
        val trimmed = location?.trim()?.takeIf { it.isNotEmpty() }
        val validCoords = latitude != null && longitude != null &&
            GeoKeyFormatter.isValidCoordinate(latitude, longitude)
        val safeLat = if (trimmed != null && validCoords) latitude else null
        val safeLon = if (trimmed != null && validCoords) longitude else null
        val safeGeoKey = if (safeLat != null && safeLon != null) {
            GeoKeyFormatter.toKey(safeLat, safeLon)
        } else null

        val uniquePhotos = photosToTag.distinctBy { it.path }
        val paths = uniquePhotos.map { it.path }

        // 1. Always persist to local Room database (fills missing GPS without overwriting real EXIF GPS)
        if (paths.isNotEmpty()) {
            paths.chunked(500).forEach { chunk ->
                if (trimmed != null && safeLat != null && safeLon != null) {
                    photoDao.updateManualLocationWithCoords(
                        paths = chunk,
                        location = trimmed,
                        latitude = safeLat,
                        longitude = safeLon,
                        geoKey = safeGeoKey
                    )
                } else {
                    photoDao.updateManualLocation(chunk, trimmed)
                }
            }
        }

        // 2. Mirror atomically to USB waymark_overrides.json (preserving devices & folders)
        val usbTarget = resolveOverridesTargetFile(
            preferredOverridesPath = preferredOverridesPath,
            activeFolderPath = activeFolderPath,
            usbRootPath = usbRootPath
        )
        val savedToUsb = if (usbTarget != null && uniquePhotos.isNotEmpty()) {
            val fileUpdates = uniquePhotos.associate {
                it.fileName to FileLocationUpdate(
                    location = trimmed,
                    latitude = safeLat,
                    longitude = safeLon
                )
            }
            OverridesStore.upsertFileLocationEntries(usbTarget, fileUpdates)
        } else {
            false
        }

        TagSaveResult(
            updatedCount = paths.size,
            updatedPaths = paths.toSet(),
            appliedLocation = trimmed,
            appliedLatitude = safeLat,
            appliedLongitude = safeLon,
            savedToUsb = savedToUsb
        )
    }

    private suspend fun buildRankedSuggestions(
        takenAtEpochMs: Long?,
        pairedPartnerLocation: String?,
        pairedPartnerLat: Double?,
        pairedPartnerLon: Double?
    ): List<LocationSuggestion> {
        val seen = LinkedHashSet<String>()
        val result = ArrayList<LocationSuggestion>(12)

        fun addOne(label: String?, badge: String, lat: Double? = null, lon: Double? = null) {
            val clean = label?.trim()?.takeIf { it.isNotEmpty() } ?: return
            if (seen.add(clean.lowercase())) {
                result.add(LocationSuggestion(label = clean, badge = badge, latitude = lat, longitude = lon))
            }
        }

        // 1. Paired partner photo's location (instant 1-click for paired portraits!)
        addOne(pairedPartnerLocation, "Paired photo", pairedPartnerLat, pairedPartnerLon)

        // 2. Same-day geotagged places from user's own library
        if (takenAtEpochMs != null && takenAtEpochMs > 0L) {
            val (dayStart, dayEnd) = localDayBounds(takenAtEpochMs)
            val sameDayKeys = photoDao.getNearbyGeoKeys(dayStart, dayEnd)
            if (sameDayKeys.isNotEmpty()) {
                geoCacheDao.getDisplayNamesByKeys(sameDayKeys).forEach { addOne(it, "Same day") }
            }

            // 3. Nearby trip (±3 days) geotagged places
            val threeDaysMs = 3L * 24L * 60L * 60L * 1000L
            val tripKeys = photoDao.getNearbyGeoKeys(
                takenAtEpochMs - threeDaysMs,
                takenAtEpochMs + threeDaysMs
            )
            if (tripKeys.isNotEmpty()) {
                geoCacheDao.getDisplayNamesByKeys(tripKeys).forEach { addOne(it, "±3 days") }
            }
        }

        // 4. Previously used manual tags + top cached places
        photoDao.getDistinctManualLocations().forEach { addOne(it, "Recent") }
        geoCacheDao.getRecentDisplayNames(limit = 12).forEach { addOne(it, "Recent") }

        return result.take(10)
    }

    private fun resolveOverridesTargetFile(
        preferredOverridesPath: String?,
        activeFolderPath: String?,
        usbRootPath: String?
    ): File? {
        if (!preferredOverridesPath.isNullOrBlank()) {
            return File(preferredOverridesPath)
        }
        val dir = usbRootPath?.takeIf { it.isNotBlank() }
            ?: activeFolderPath?.takeIf { it.isNotBlank() }
            ?: return null
        return File(dir, OverridesStore.OVERRIDES_FILE_NAME)
    }

    companion object {
        fun localDayBounds(
            epochMs: Long,
            timeZone: TimeZone = TimeZone.getDefault()
        ): Pair<Long, Long> {
            val cal = Calendar.getInstance(timeZone).apply {
                timeInMillis = epochMs
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val start = cal.timeInMillis
            cal.set(Calendar.HOUR_OF_DAY, 23)
            cal.set(Calendar.MINUTE, 59)
            cal.set(Calendar.SECOND, 59)
            cal.set(Calendar.MILLISECOND, 999)
            val end = cal.timeInMillis
            return start to end
        }
    }
}
