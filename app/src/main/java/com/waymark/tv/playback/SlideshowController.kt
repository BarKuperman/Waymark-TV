package com.waymark.tv.playback

import com.waymark.tv.data.db.PhotoDao
import com.waymark.tv.data.db.PhotoEntity
import com.waymark.tv.data.exif.DeviceNameFormatter
import com.waymark.tv.data.geo.OverridesStore
import com.waymark.tv.data.geo.ThreeTierGeocoder
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.data.usb.PhotoIndexer
import com.waymark.tv.data.usb.UsbVolumeScanner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.concurrent.atomic.AtomicLong

data class SlideshowUiState(
    val currentSlide: ResolvedSlide? = null,
    val isLoading: Boolean = true,
    val isPaused: Boolean = false,
    val emptyMessage: String? = null,
    val totalPhotos: Int = 0
)

class SlideshowController(
    private val photoDao: PhotoDao,
    private val usbVolumeScanner: UsbVolumeScanner,
    private val photoIndexer: PhotoIndexer,
    private val geocoder: ThreeTierGeocoder,
    private val targetWidth: Int,
    private val targetHeight: Int,
    private val onDecodedSlideReady: (DecodedSlide) -> Unit
) {
    private val _uiState = MutableStateFlow(SlideshowUiState())
    val uiState: StateFlow<SlideshowUiState> = _uiState.asStateFlow()

    private val slideCounter = AtomicLong(1L)
    private val elapsedMsSinceSlide = AtomicLong(0L)
    private val advanceMutex = Mutex()
    private val prefetchedMutex = Mutex()
    private var prefetchedSlide: Slide? = null
    private var prefetchedDecoded: DecodedSlide? = null

    private var deck: SlideDeckEngine? = null
    private var activePhotos: List<PhotoEntity> = emptyList()
    private var activeSlide: Slide? = null
    private var activeFolderPath: String? = null
    private var activeUsbRootPath: String? = null
    @Volatile
    private var isMenuOpen: Boolean = false
    private var overridesStore: OverridesStore = OverridesStore()
    private var activeSettings: WaymarkSettings = WaymarkSettings()

    val currentOverridesStore: OverridesStore get() = overridesStore
    val currentFolderPath: String? get() = activeFolderPath
    val currentUsbRootPath: String? get() = activeUsbRootPath
    private var playbackJob: Job? = null
    private var prefetchJob: Job? = null
    private var controllerScope: CoroutineScope? = null

    fun start(scope: CoroutineScope, settings: WaymarkSettings) {
        stop()
        controllerScope = scope
        activeSettings = settings

        playbackJob = scope.launch(Dispatchers.Default) {
            _uiState.value = SlideshowUiState(isLoading = true)

            val folder = resolveActiveFolder(settings)
            if (folder == null) {
                _uiState.value = SlideshowUiState(
                    isLoading = false,
                    emptyMessage = "No USB drive detected. Plug in your FAT32 USB stick and open Waymark."
                )
                return@launch
            }

            activeFolderPath = folder
            activeUsbRootPath = usbVolumeScanner.getPreferredUsbRoot()?.path
            overridesStore = OverridesStore.loadFromFolder(
                folderPath = folder,
                volumeRootPath = activeUsbRootPath
            )

            var photos = photoDao.getAll().filter { File(it.path).exists() }
            if (photos.isEmpty()) {
                photoIndexer.indexFolder(folder)
                photos = photoDao.getAll().filter { File(it.path).exists() }
            }

            if (photos.isEmpty()) {
                _uiState.value = SlideshowUiState(
                    isLoading = false,
                    emptyMessage = "No photos found in $folder"
                )
                return@launch
            }

            activePhotos = photos
            deck = SlideDeckEngine(
                photos = photos,
                portraitMode = settings.portraitMode,
                preferSameTripPairing = settings.preferSameTripPairing,
                shuffleMode = settings.shuffleMode
            )

            _uiState.value = SlideshowUiState(
                isLoading = false,
                isPaused = false,
                totalPhotos = photos.size
            )

            advanceInternal(forward = true)

            // Main playback timer loop
            val tickMs = 250L
            elapsedMsSinceSlide.set(0L)
            while (isActive) {
                delay(tickMs)
                if (_uiState.value.isPaused || isMenuOpen) continue
                val elapsed = elapsedMsSinceSlide.addAndGet(tickMs)
                if (elapsed >= activeSettings.slideDurationSeconds * 1000L) {
                    elapsedMsSinceSlide.set(0L)
                    advanceInternal(forward = true)
                }
            }
        }
    }

    /**
     * Applies settings changes live without interrupting the currently visible photo.
     * Rebuilds the upcoming deck only if deck-shaping options (portrait mode / shuffle style) changed,
     * and refreshes the current slide's device labels immediately when custom label toggles change.
     */
    fun updateSettings(newSettings: WaymarkSettings) {
        val prev = activeSettings
        activeSettings = newSettings

        val deckChanged = prev.portraitMode != newSettings.portraitMode ||
            prev.shuffleMode != newSettings.shuffleMode ||
            prev.preferSameTripPairing != newSettings.preferSameTripPairing

        val renderOrDeckChanged = deckChanged || prev.kenBurnsEnabled != newSettings.kenBurnsEnabled
        val labelsChanged = prev.useCustomDeviceLabels != newSettings.useCustomDeviceLabels ||
            prev.customDeviceAliases != newSettings.customDeviceAliases

        val scope = controllerScope ?: return
        scope.launch(Dispatchers.Default) {
            if (deckChanged && activePhotos.isNotEmpty()) {
                val refreshedPhotos = runCatching {
                    photoDao.getAll().filter { File(it.path).exists() }
                }.getOrDefault(activePhotos)
                if (refreshedPhotos.isNotEmpty()) {
                    activePhotos = refreshedPhotos
                }
                deck = SlideDeckEngine(
                    photos = activePhotos,
                    portraitMode = newSettings.portraitMode,
                    preferSameTripPairing = newSettings.preferSameTripPairing,
                    shuffleMode = newSettings.shuffleMode
                )
            }

            if (renderOrDeckChanged) {
                prefetchedMutex.withLock {
                    prefetchedDecoded?.recycleAll()
                    prefetchedDecoded = null
                    prefetchedSlide = null
                }
                schedulePrefetch()
            }

            if (labelsChanged) {
                val current = activeSlide
                if (current != null) {
                    val resolved = resolveSlideMetadata(current)
                    _uiState.value = _uiState.value.copy(currentSlide = resolved)
                }
            }
        }
    }

    /**
     * Auto-pauses the automatic slide advance timer while Quick Settings or Tag Location
     * is open, without changing the user's manual pause toggle state.
     */
    fun setMenuOpen(open: Boolean) {
        isMenuOpen = open
        if (!open) {
            // Give the user breathing room after closing a menu
            elapsedMsSinceSlide.set(0L)
        }
    }

    /**
     * Refreshes the in-memory overrides, photo entities, and active HUD immediately after
     * tagging one or more photos — without interrupting or reloading the 4K OpenGL texture.
     */
    fun onLocationTagged(updatedPaths: Set<String>, newLocation: String?) {
        val scope = controllerScope ?: return
        scope.launch(Dispatchers.IO) {
            overridesStore = OverridesStore.loadFromFolder(
                folderPath = activeFolderPath,
                volumeRootPath = activeUsbRootPath
            )
            if (updatedPaths.isNotEmpty()) {
                activePhotos = activePhotos.map { entity ->
                    if (entity.path in updatedPaths) entity.copy(manualLocation = newLocation)
                    else entity
                }
            }
            val current = activeSlide
            if (current != null) {
                val updatedSlide = when (current) {
                    is Slide.Single -> if (current.photo.path in updatedPaths) {
                        Slide.Single(current.photo.copy(manualLocation = newLocation))
                    } else current
                    is Slide.Paired -> Slide.Paired(
                        left = if (current.left.path in updatedPaths) {
                            current.left.copy(manualLocation = newLocation)
                        } else current.left,
                        right = if (current.right.path in updatedPaths) {
                            current.right.copy(manualLocation = newLocation)
                        } else current.right
                    )
                }
                activeSlide = updatedSlide
                val resolved = resolveSlideMetadata(updatedSlide)
                _uiState.value = _uiState.value.copy(currentSlide = resolved)
            }
        }
    }

    fun nextNow() {
        val scope = controllerScope ?: return
        elapsedMsSinceSlide.set(0L)
        scope.launch(Dispatchers.Default) {
            advanceInternal(forward = true)
        }
    }

    fun previousNow() {
        val scope = controllerScope ?: return
        elapsedMsSinceSlide.set(0L)
        scope.launch(Dispatchers.Default) {
            advanceInternal(forward = false)
        }
    }

    fun togglePause(): Boolean {
        val nextPaused = !_uiState.value.isPaused
        _uiState.value = _uiState.value.copy(isPaused = nextPaused)
        return nextPaused
    }

    fun stop() {
        playbackJob?.cancel()
        playbackJob = null
        prefetchJob?.cancel()
        prefetchJob = null
        controllerScope = null
        prefetchedDecoded?.recycleAll()
        prefetchedDecoded = null
        prefetchedSlide = null
    }

    private suspend fun advanceInternal(forward: Boolean) = advanceMutex.withLock {
        val currentDeck = deck ?: return@withLock
        val slide = if (forward) currentDeck.nextSlide() else currentDeck.previousSlide()
        if (slide == null) return@withLock
        elapsedMsSinceSlide.set(0L)

        // Use prefetched bitmap if it matches, otherwise decode immediately
        val decoded: DecodedSlide? = prefetchedMutex.withLock {
            if (prefetchedSlide == slide && prefetchedDecoded != null) {
                val hit = prefetchedDecoded
                prefetchedDecoded = null
                prefetchedSlide = null
                hit
            } else {
                null
            }
        } ?: PhotoDecoder.decodeSlide(
            slide = slide,
            slideKey = slideCounter.getAndIncrement(),
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            portraitMode = activeSettings.portraitMode,
            kenBurnsEnabled = activeSettings.kenBurnsEnabled
        )

        if (decoded == null) return@withLock

        // Resolve location/date/device labels (typically an instant cache hit thanks to prefetch)
        activeSlide = slide
        val resolved = resolveSlideMetadata(slide)

        // Emit frame + HUD together
        onDecodedSlideReady(decoded)
        _uiState.value = _uiState.value.copy(
            currentSlide = resolved,
            isLoading = false,
            emptyMessage = null
        )

        // Persist shown timestamp so no-repeat shuffle survives restarts
        runCatching {
            photoDao.markShown(slide.photoPaths, System.currentTimeMillis())
        }

        // Kick off background prefetch for next slide's 4K bitmap + next 3 slides' GPS locations
        schedulePrefetch()
    }

    private fun schedulePrefetch() {
        val scope = controllerScope ?: return
        val currentDeck = deck ?: return
        prefetchJob?.cancel()
        prefetchJob = scope.launch(Dispatchers.IO) {
            val upcoming = currentDeck.peekUpcoming(3)
            if (upcoming.isEmpty()) return@launch

            // 1. Pre-resolve GPS for next 3 slides
            for (slide in upcoming) {
                when (slide) {
                    is Slide.Single -> preResolvePhoto(slide.photo)
                    is Slide.Paired -> {
                        preResolvePhoto(slide.left)
                        preResolvePhoto(slide.right)
                    }
                }
            }

            // 2. Pre-decode the immediate next slide bitmap
            val nextSlide = upcoming.first()
            val alreadyCached = prefetchedMutex.withLock { prefetchedSlide == nextSlide && prefetchedDecoded != null }
            if (!alreadyCached) {
                val decoded = PhotoDecoder.decodeSlide(
                    slide = nextSlide,
                    slideKey = slideCounter.getAndIncrement(),
                    targetWidth = targetWidth,
                    targetHeight = targetHeight,
                    portraitMode = activeSettings.portraitMode,
                    kenBurnsEnabled = activeSettings.kenBurnsEnabled
                )
                if (decoded != null) {
                    prefetchedMutex.withLock {
                        prefetchedDecoded?.recycleAll()
                        prefetchedSlide = nextSlide
                        prefetchedDecoded = decoded
                    }
                }
            }
        }
    }

    private suspend fun preResolvePhoto(photo: PhotoEntity) {
        val lat = photo.latitude ?: return
        val lon = photo.longitude ?: return
        geocoder.resolve(lat, lon)
    }

    private suspend fun resolveSlideMetadata(slide: Slide): ResolvedSlide {
        return when (slide) {
            is Slide.Single -> ResolvedSlide.Single(resolvePhotoInfo(slide.photo))
            is Slide.Paired -> ResolvedSlide.Paired(
                left = resolvePhotoInfo(slide.left),
                right = resolvePhotoInfo(slide.right)
            )
        }
    }

    private suspend fun resolvePhotoInfo(photo: PhotoEntity): PhotoDisplayInfo {
        val override = overridesStore.resolve(photo.fileName, photo.folderName)
        val location = override?.location
            ?: photo.manualLocation?.takeIf { it.isNotBlank() }
            ?: run {
                val lat = photo.latitude
                val lon = photo.longitude
                if (lat != null && lon != null) geocoder.resolve(lat, lon) else null
            }
        val dateLabel = override?.dateLabel ?: PhotoDisplayInfo.formatDate(photo.takenAtEpochMs)
        val deviceName = override?.deviceName ?: DeviceNameFormatter.resolveDisplayName(
            rawModel = photo.rawDeviceModel,
            storedDeviceName = photo.deviceName,
            useCustomLabels = activeSettings.useCustomDeviceLabels,
            settingsAliases = activeSettings.customDeviceAliases,
            usbAliases = overridesStore.deviceAliases
        )

        return PhotoDisplayInfo(
            path = photo.path,
            fileName = photo.fileName,
            folderName = photo.folderName,
            isPortrait = photo.isPortrait,
            takenAtEpochMs = photo.takenAtEpochMs,
            dateLabel = dateLabel,
            locationLabel = location,
            deviceName = deviceName,
            latitude = photo.latitude ?: override?.latitude,
            longitude = photo.longitude ?: override?.longitude
        )
    }

    private fun resolveActiveFolder(settings: WaymarkSettings): String? {
        val chosen = settings.selectedFolderPath
        if (!chosen.isNullOrBlank() && File(chosen).let { it.exists() && it.isDirectory && it.canRead() }) {
            return chosen
        }
        return usbVolumeScanner.getPreferredUsbRoot()?.path
    }
}
