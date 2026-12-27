package com.waymark.tv.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PhotoDao {
    @Query("SELECT * FROM photos")
    suspend fun getAll(): List<PhotoEntity>

    @Query("SELECT * FROM photos WHERE path = :path LIMIT 1")
    suspend fun getByPath(path: String): PhotoEntity?

    @Query("SELECT * FROM photos")
    fun observeAll(): Flow<List<PhotoEntity>>

    @Query("SELECT COUNT(*) FROM photos")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE latitude IS NOT NULL AND longitude IS NOT NULL")
    fun observeGpsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM photos WHERE isPortrait = 1")
    fun observePortraitCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(photos: List<PhotoEntity>)

    @Query("DELETE FROM photos WHERE path IN (:paths)")
    suspend fun deleteByPaths(paths: List<String>)

    @Query("DELETE FROM photos")
    suspend fun clearAll()

    @Query("UPDATE photos SET lastShownAt = :shownAt WHERE path IN (:paths)")
    suspend fun markShown(paths: List<String>, shownAt: Long)

    @Query("UPDATE photos SET lastShownAt = 0")
    suspend fun resetAllShown()

    @Query("UPDATE photos SET manualLocation = :location WHERE path IN (:paths)")
    suspend fun updateManualLocation(paths: List<String>, location: String?)

    @Query(
        """
        UPDATE photos
        SET manualLocation = :location,
            latitude = COALESCE(latitude, :latitude),
            longitude = COALESCE(longitude, :longitude),
            geoKey = COALESCE(geoKey, :geoKey)
        WHERE path IN (:paths)
        """
    )
    suspend fun updateManualLocationWithCoords(
        paths: List<String>,
        location: String?,
        latitude: Double?,
        longitude: Double?,
        geoKey: String?
    )

    @Query(
        """
        SELECT * FROM photos
        WHERE takenAtEpochMs IS NOT NULL
          AND takenAtEpochMs >= :startEpochMs
          AND takenAtEpochMs <= :endEpochMs
          AND latitude IS NULL
          AND (manualLocation IS NULL OR manualLocation = '')
        """
    )
    suspend fun getUntaggedPhotosInRange(startEpochMs: Long, endEpochMs: Long): List<PhotoEntity>

    @Query(
        """
        SELECT DISTINCT geoKey FROM photos
        WHERE geoKey IS NOT NULL
          AND takenAtEpochMs IS NOT NULL
          AND takenAtEpochMs >= :startEpochMs
          AND takenAtEpochMs <= :endEpochMs
        """
    )
    suspend fun getNearbyGeoKeys(startEpochMs: Long, endEpochMs: Long): List<String>

    @Query(
        """
        SELECT DISTINCT manualLocation FROM photos
        WHERE manualLocation IS NOT NULL AND manualLocation != ''
        ORDER BY manualLocation ASC
        """
    )
    suspend fun getDistinctManualLocations(): List<String>

    @Query(
        """
        SELECT geoKey, AVG(latitude) AS latitude, AVG(longitude) AS longitude
        FROM photos
        WHERE geoKey IS NOT NULL AND latitude IS NOT NULL AND longitude IS NOT NULL
        GROUP BY geoKey
        """
    )
    suspend fun getDistinctGeoPoints(): List<GeoPointProjection>

    @Query(
        """
        SELECT rawDeviceModel, deviceName, COUNT(*) AS photoCount
        FROM photos
        WHERE rawDeviceModel IS NOT NULL OR deviceName IS NOT NULL
        GROUP BY rawDeviceModel, deviceName
        ORDER BY photoCount DESC
        """
    )
    fun observeDeviceSummaries(): Flow<List<DeviceSummaryProjection>>
}

@Dao
interface GeoCacheDao {
    @Query("SELECT * FROM geo_cache WHERE geoKey = :geoKey LIMIT 1")
    suspend fun get(geoKey: String): GeoCacheEntity?

    @Query("SELECT * FROM geo_cache")
    suspend fun getAll(): List<GeoCacheEntity>

    @Query("SELECT DISTINCT displayName FROM geo_cache WHERE geoKey IN (:geoKeys)")
    suspend fun getDisplayNamesByKeys(geoKeys: List<String>): List<String>

    @Query("SELECT DISTINCT displayName FROM geo_cache ORDER BY updatedAt DESC LIMIT :limit")
    suspend fun getRecentDisplayNames(limit: Int): List<String>

    @Query("SELECT COUNT(*) FROM geo_cache")
    fun observeCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: GeoCacheEntity)

    @Query("DELETE FROM geo_cache")
    suspend fun clearAll()
}
