package com.waymark.tv.ui

import android.app.Application
import android.provider.Settings
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.waymark.tv.WaymarkApp
import com.waymark.tv.data.db.DeviceSummaryProjection
import com.waymark.tv.data.db.LibraryStats
import com.waymark.tv.data.exif.DeviceNameFormatter
import com.waymark.tv.data.geo.OverridesStore
import com.waymark.tv.data.prefs.PortraitMode
import com.waymark.tv.data.prefs.ShuffleMode
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.data.usb.ScanStatus
import com.waymark.tv.data.usb.StorageRoot
import com.waymark.tv.playback.PhotoDecoder
import com.waymark.tv.render.WaymarkPhotoSurfaceView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class GeoWarmupProgress(
    val isRunning: Boolean = false,
    val done: Int = 0,
    val total: Int = 0
)

enum class DeviceLabelSource(val badge: String) {
    TV_SETTINGS("TV Override"),
    USB_FILE("USB File"),
    DEFAULT("Default")
}

data class DeviceLabelItem(
    val lookupKey: String,
    val subtitle: String,
    val genericName: String,
    val resolvedLabel: String,
    val source: DeviceLabelSource,
    val photoCount: Int
)

data class MainUiState(
    val settings: WaymarkSettings = WaymarkSettings(),
    val stats: LibraryStats = LibraryStats(),
    val scanStatus: ScanStatus = ScanStatus(),
    val storageRoots: List<StorageRoot> = emptyList(),
    val hasStorageAccess: Boolean = false,
    val isWaymarkActiveScreensaver: Boolean = false,
    val displayResolutionLabel: String = "4K",
    val geoWarmup: GeoWarmupProgress = GeoWarmupProgress(),
    val statusBanner: String? = null,
    val usbOverridesPath: String? = null,
    val usbDeviceRuleCount: Int = 0,
    val deviceLabels: List<DeviceLabelItem> = emptyList(),
    val ambientBackdrop: ImageBitmap? = null
) {
    val effectiveFolderPath: String?
        get() = settings.selectedFolderPath
            ?: storageRoots.firstOrNull { it.isRemovable }?.path
            ?: storageRoots.firstOrNull()?.path
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val container = WaymarkApp.containerOf(application)
    private val prefs = container.preferences
    private val db = container.database
    private val scanner = container.usbVolumeScanner
    private val indexer = container.photoIndexer

    private val hasAccessFlow = MutableStateFlow(scanner.hasStorageAccess())
    private val activeDreamFlow = MutableStateFlow(checkIsActiveScreensaver())
    private val geoWarmupFlow = MutableStateFlow(GeoWarmupProgress())
    private val statusBannerFlow = MutableStateFlow<String?>(null)
    private val usbOverridesFlow = MutableStateFlow(OverridesStore())
    private val ambientBackdropFlow = MutableStateFlow<ImageBitmap?>(null)

    private val displayLabel: String = run {
        val (w, h) = WaymarkPhotoSurfaceView.resolvePhysicalDisplayResolution(application)
        if (w >= 3840) "Native 4K · $w×$h" else "${h}p · $w×$h"
    }

    private val statsFlow = combine(
        db.photoDao().observeTotalCount(),
        db.photoDao().observeGpsCount(),
        db.photoDao().observePortraitCount(),
        db.geoCacheDao().observeCount()
    ) { total, gps, portraits, cached ->
        LibraryStats(
            totalPhotos = total,
            photosWithGps = gps,
            portraitCount = portraits,
            cachedLocations = cached
        )
    }

    val uiState: StateFlow<MainUiState> = combine(
        combine(
            prefs.settings,
            statsFlow,
            indexer.status,
            scanner.observeUsbEvents()
        ) { settings, stats, scan, roots ->
            Quad(settings, stats, scan, roots)
        },
        combine(
            hasAccessFlow,
            activeDreamFlow,
            geoWarmupFlow,
            statusBannerFlow
        ) { access, activeDream, warmup, banner ->
            Quad(access, activeDream, warmup, banner)
        },
        combine(
            db.photoDao().observeDeviceSummaries(),
            usbOverridesFlow,
            ambientBackdropFlow
        ) { summaries, overrides, backdrop ->
            Triple(summaries, overrides, backdrop)
        }
    ) { left, right, (deviceSummaries, overrides, backdrop) ->
        val settings = left.first
        val items = buildDeviceLabelItems(deviceSummaries, settings, overrides)
        MainUiState(
            settings = settings,
            stats = left.second,
            scanStatus = left.third,
            storageRoots = left.fourth,
            hasStorageAccess = right.first,
            isWaymarkActiveScreensaver = right.second,
            displayResolutionLabel = displayLabel,
            geoWarmup = right.third,
            statusBanner = right.fourth,
            usbOverridesPath = overrides.loadedFromPath,
            usbDeviceRuleCount = overrides.deviceAliases.size,
            deviceLabels = items,
            ambientBackdrop = backdrop
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MainUiState(displayResolutionLabel = displayLabel)
    )

    init {
        refreshSystemState()
        viewModelScope.launch {
            if (scanner.hasStorageAccess()) {
                val currentSettings = prefs.settings.first()
                val usbRoot = scanner.getPreferredUsbRoot()?.path
                val folder = currentSettings.selectedFolderPath ?: usbRoot
                if (folder != null) {
                    reloadUsbOverrides(folder, usbRoot)
                    indexer.indexFolder(folder)
                    loadAmbientBackdropIfNeeded()
                }
            }
        }
    }

    private fun loadAmbientBackdropIfNeeded() {
        if (ambientBackdropFlow.value != null) return
        viewModelScope.launch(Dispatchers.IO) {
            val candidates = db.photoDao().getAll().filter { !it.isPortrait }
                .ifEmpty { db.photoDao().getAll() }
            val pick = candidates.shuffled().firstOrNull { File(it.path).exists() } ?: return@launch
            val small = PhotoDecoder.decodeBounded(File(pick.path), 480, 270) ?: return@launch
            val blurred = PhotoDecoder.createBlurredBackdrop(small)
            if (small !== blurred && !small.isRecycled) small.recycle()
            ambientBackdropFlow.value = blurred.asImageBitmap()
        }
    }

    fun refreshSystemState() {
        hasAccessFlow.value = scanner.hasStorageAccess()
        activeDreamFlow.value = checkIsActiveScreensaver()
    }

    fun reloadUsbOverrides(
        folderOverride: String? = uiState.value.effectiveFolderPath,
        volumeRootOverride: String? = scanner.getPreferredUsbRoot()?.path
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val loaded = OverridesStore.loadFromFolder(folderOverride, volumeRootOverride)
            usbOverridesFlow.value = loaded
        }
    }

    fun rescanActiveFolder() {
        viewModelScope.launch {
            refreshSystemState()
            val folder = uiState.value.effectiveFolderPath
            if (folder == null) {
                statusBannerFlow.value = "No USB storage detected. Plug in a FAT32 USB drive."
                return@launch
            }
            statusBannerFlow.value = null
            reloadUsbOverrides(folder, scanner.getPreferredUsbRoot()?.path)
            val count = indexer.indexFolder(folder)
            statusBannerFlow.value = "Indexed $count photos from $folder"
        }
    }

    fun selectFolder(path: String) {
        viewModelScope.launch {
            prefs.setSelectedFolderPath(path)
            reloadUsbOverrides(path, scanner.getPreferredUsbRoot()?.path)
            val count = indexer.indexFolder(path)
            statusBannerFlow.value = "Selected $path ($count photos)"
        }
    }

    fun setSlideDurationSeconds(seconds: Int) {
        viewModelScope.launch { prefs.setSlideDurationSeconds(seconds) }
    }

    fun setKenBurnsEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.setKenBurnsEnabled(enabled) }
    }

    fun setShuffleMode(mode: ShuffleMode) {
        viewModelScope.launch { prefs.setShuffleMode(mode) }
    }

    fun setPortraitMode(mode: PortraitMode) {
        viewModelScope.launch { prefs.setPortraitMode(mode) }
    }

    fun setPreferSameTripPairing(enabled: Boolean) {
        viewModelScope.launch { prefs.setPreferSameTripPairing(enabled) }
    }

    fun setShowLocation(enabled: Boolean) {
        viewModelScope.launch { prefs.setShowLocation(enabled) }
    }

    fun setShowDate(enabled: Boolean) {
        viewModelScope.launch { prefs.setShowDate(enabled) }
    }

    fun setShowDeviceName(enabled: Boolean) {
        viewModelScope.launch { prefs.setShowDeviceName(enabled) }
    }

    fun setUseCustomDeviceLabels(enabled: Boolean) {
        viewModelScope.launch { prefs.setUseCustomDeviceLabels(enabled) }
    }

    fun setCustomDeviceAlias(deviceKey: String, label: String) {
        viewModelScope.launch { prefs.setCustomDeviceAlias(deviceKey, label) }
    }

    fun clearCustomDeviceAlias(deviceKey: String) {
        viewModelScope.launch { prefs.clearCustomDeviceAlias(deviceKey) }
    }

    fun clearAllCustomDeviceAliases() {
        viewModelScope.launch {
            prefs.clearAllCustomDeviceAliases()
            statusBannerFlow.value = "Cleared TV device overrides (reverted to USB file / defaults)."
        }
    }

    fun setShowClock(enabled: Boolean) {
        viewModelScope.launch { prefs.setShowClock(enabled) }
    }

    fun setUse24HourClock(enabled: Boolean) {
        viewModelScope.launch { prefs.setUse24HourClock(enabled) }
    }

    fun preResolveAllLocations() {
        if (geoWarmupFlow.value.isRunning) return
        viewModelScope.launch(Dispatchers.IO) {
            val points = db.photoDao().getDistinctGeoPoints()
            if (points.isEmpty()) {
                statusBannerFlow.value = "No geotagged photos found to pre-resolve."
                return@launch
            }
            geoWarmupFlow.value = GeoWarmupProgress(isRunning = true, done = 0, total = points.size)
            container.geocoder.preResolveAll(points) { done, total ->
                geoWarmupFlow.value = GeoWarmupProgress(
                    isRunning = done < total,
                    done = done,
                    total = total
                )
            }
            statusBannerFlow.value = "Cached ${points.size} unique locations for instant playback."
        }
    }

    fun clearGeoCache() {
        viewModelScope.launch(Dispatchers.IO) {
            db.geoCacheDao().clearAll()
            statusBannerFlow.value = "Location cache cleared."
        }
    }

    fun resetShuffleCycle() {
        viewModelScope.launch(Dispatchers.IO) {
            db.photoDao().resetAllShown()
            statusBannerFlow.value = "Shuffle cycle reset for all photos."
        }
    }

    fun listSubdirectories(path: String) = scanner.listSubdirectories(path)

    private fun buildDeviceLabelItems(
        summaries: List<DeviceSummaryProjection>,
        settings: WaymarkSettings,
        overrides: OverridesStore
    ): List<DeviceLabelItem> {
        // Merge rows that share the same effective lookup key
        val grouped = LinkedHashMap<String, DeviceLabelItem>()
        for (row in summaries) {
            val primaryKey = (row.rawDeviceModel ?: row.deviceName)?.trim()?.takeIf { it.isNotEmpty() }
                ?: continue
            val lowerKey = primaryKey.lowercase()
            val generic = DeviceNameFormatter.normalizeGenericName(row.deviceName)
                ?: DeviceNameFormatter.format(null, row.rawDeviceModel)
                ?: primaryKey

            val candidateKeys = buildList {
                row.rawDeviceModel?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
                row.deviceName?.trim()?.takeIf { it.isNotEmpty() }?.let { add(it.lowercase()) }
                add(generic.lowercase())
            }

            val tvHit = candidateKeys.firstNotNullOfOrNull { settings.customDeviceAliases[it] }
            val usbHit = candidateKeys.firstNotNullOfOrNull { overrides.deviceAliases[it] }

            val (resolved, source) = when {
                !settings.useCustomDeviceLabels -> generic to DeviceLabelSource.DEFAULT
                tvHit != null -> tvHit to DeviceLabelSource.TV_SETTINGS
                usbHit != null -> usbHit to DeviceLabelSource.USB_FILE
                else -> generic to DeviceLabelSource.DEFAULT
            }

            val subtitle = if (!row.rawDeviceModel.isNullOrBlank() &&
                !row.rawDeviceModel.equals(generic, ignoreCase = true)
            ) {
                "${row.rawDeviceModel} · $generic"
            } else {
                generic
            }

            val existing = grouped[lowerKey]
            if (existing == null) {
                grouped[lowerKey] = DeviceLabelItem(
                    lookupKey = primaryKey,
                    subtitle = subtitle,
                    genericName = generic,
                    resolvedLabel = resolved,
                    source = source,
                    photoCount = row.photoCount
                )
            } else {
                grouped[lowerKey] = existing.copy(photoCount = existing.photoCount + row.photoCount)
            }
        }
        return grouped.values.sortedByDescending { it.photoCount }
    }

    private fun checkIsActiveScreensaver(): Boolean {
        val active = runCatching {
            Settings.Secure.getString(
                getApplication<Application>().contentResolver,
                "screensaver_components"
            )
        }.getOrNull().orEmpty()
        return active.contains("com.waymark.tv")
    }

    private data class Quad<A, B, C, D>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D
    )
}
