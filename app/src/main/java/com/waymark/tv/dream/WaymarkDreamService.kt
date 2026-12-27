package com.waymark.tv.dream

import android.content.Intent
import android.graphics.Color
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.waymark.tv.WaymarkApp
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.playback.SlideshowController
import com.waymark.tv.render.WaymarkPhotoSurfaceView
import com.waymark.tv.ui.MainActivity
import com.waymark.tv.ui.overlay.LocationTagSheet
import com.waymark.tv.ui.overlay.QuickSettingsSheet
import com.waymark.tv.ui.overlay.SlideshowOverlay
import com.waymark.tv.ui.overlay.TagSheetBackDelegate
import com.waymark.tv.ui.theme.WaymarkColors
import com.waymark.tv.ui.theme.WaymarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

private enum class DreamOverlayMode {
    NONE,
    QUICK_SETTINGS,
    TAG_LOCATION
}

/**
 * Android TV System Screensaver (DreamService).
 *
 * Remote controls while dreaming:
 *  - DPAD_LEFT / DPAD_RIGHT : Previous / Next photo
 *  - DPAD_CENTER / ENTER / PLAY_PAUSE : Pause / Resume
 *  - DPAD_UP : Toggle filename & GPS details
 *  - DPAD_DOWN : Open Quick Settings & Tag Location drawer live over the current photo
 *  - BACK / HOME (when drawer closed) : Exit screensaver immediately
 */
class WaymarkDreamService : DreamService() {

    private var lifecycleOwner: DreamLifecycleOwner? = null
    private var dreamScope: CoroutineScope? = null
    private var surfaceView: WaymarkPhotoSurfaceView? = null
    private var controller: SlideshowController? = null
    private val settingsFlow = MutableStateFlow(WaymarkSettings())
    private val showDebugInfoFlow = MutableStateFlow(false)
    private val overlayModeFlow = MutableStateFlow(DreamOverlayMode.NONE)
    private val toastMessageFlow = MutableStateFlow<String?>(null)
    private val tagBackDelegate = TagSheetBackDelegate()

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = true

        // Allow Android TV's on-screen keyboard (IME) to show when typing in LocationTagSheet
        window?.clearFlags(
            WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        )
        window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN)

        val owner = DreamLifecycleOwner().also {
            it.performCreate()
            lifecycleOwner = it
        }

        window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(owner)
            decor.setViewTreeViewModelStoreOwner(owner)
            decor.setViewTreeSavedStateRegistryOwner(owner)
        }

        val container = WaymarkApp.containerOf(this)
        val prefs = container.preferences
        val tagRepository = container.locationTagRepository
        val photoSurface = WaymarkPhotoSurfaceView(this).also { surfaceView = it }

        val slideshowController = container.createSlideshowController(
            targetWidth = photoSurface.physicalWidth,
            targetHeight = photoSurface.physicalHeight,
            onDecodedSlideReady = { decoded -> photoSurface.showSlide(decoded) }
        ).also { controller = it }

        val composeOverlay = ComposeView(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setContent {
                WaymarkTheme {
                    val uiState by slideshowController.uiState.collectAsState()
                    val settings by settingsFlow.collectAsState()
                    val showDebugInfo by showDebugInfoFlow.collectAsState()
                    val overlayMode by overlayModeFlow.collectAsState()
                    val toastMsg by toastMessageFlow.collectAsState()

                    LaunchedEffect(overlayMode) {
                        slideshowController.setMenuOpen(overlayMode != DreamOverlayMode.NONE)
                    }

                    LaunchedEffect(toastMsg) {
                        if (toastMsg != null) {
                            delay(3_500L)
                            toastMessageFlow.value = null
                        }
                    }

                    Box(modifier = Modifier.fillMaxSize()) {
                        SlideshowOverlay(
                            uiState = uiState,
                            settings = settings,
                            showInteractiveHints = true,
                            showDebugInfo = showDebugInfo
                        )

                        if (toastMsg != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopCenter)
                                    .padding(top = 24.dp)
                                    .background(WaymarkColors.GlassPanel, RoundedCornerShape(999.dp))
                                    .padding(horizontal = 18.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = toastMsg!!,
                                    color = WaymarkColors.Success,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        when (overlayMode) {
                            DreamOverlayMode.NONE -> Unit

                            DreamOverlayMode.QUICK_SETTINGS -> QuickSettingsSheet(
                                settings = settings,
                                currentSlide = uiState.currentSlide,
                                onOpenTagLocation = {
                                    if (uiState.currentSlide != null) {
                                        overlayModeFlow.value = DreamOverlayMode.TAG_LOCATION
                                    }
                                },
                                onSlideDurationChange = { sec ->
                                    dreamScope?.launch { prefs.setSlideDurationSeconds(sec) }
                                },
                                onShuffleModeChange = { mode ->
                                    dreamScope?.launch { prefs.setShuffleMode(mode) }
                                },
                                onPortraitModeChange = { mode ->
                                    dreamScope?.launch { prefs.setPortraitMode(mode) }
                                },
                                onKenBurnsToggle = { enabled ->
                                    dreamScope?.launch { prefs.setKenBurnsEnabled(enabled) }
                                },
                                onShowLocationToggle = { enabled ->
                                    dreamScope?.launch { prefs.setShowLocation(enabled) }
                                },
                                onShowDateToggle = { enabled ->
                                    dreamScope?.launch { prefs.setShowDate(enabled) }
                                },
                                onShowDeviceNameToggle = { enabled ->
                                    dreamScope?.launch { prefs.setShowDeviceName(enabled) }
                                },
                                onUseCustomLabelsToggle = { enabled ->
                                    dreamScope?.launch { prefs.setUseCustomDeviceLabels(enabled) }
                                },
                                onShowClockToggle = { enabled ->
                                    dreamScope?.launch { prefs.setShowClock(enabled) }
                                },
                                onOpenFullSettings = {
                                    overlayModeFlow.value = DreamOverlayMode.NONE
                                    val intent = Intent(this@WaymarkDreamService, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                                    }
                                    runCatching { startActivity(intent) }
                                    finish()
                                },
                                onClose = { overlayModeFlow.value = DreamOverlayMode.NONE }
                            )

                            DreamOverlayMode.TAG_LOCATION -> {
                                val activeSlide = uiState.currentSlide
                                if (activeSlide != null) {
                                    LocationTagSheet(
                                        slide = activeSlide,
                                        controller = slideshowController,
                                        repository = tagRepository,
                                        backDelegate = tagBackDelegate,
                                        onTagApplied = { result ->
                                            overlayModeFlow.value = DreamOverlayMode.NONE
                                            val where = if (result.savedToUsb) "Saved to USB + TV" else "Saved on TV"
                                            toastMessageFlow.value = if (result.appliedLocation != null) {
                                                val plural = if (result.updatedCount == 1) "photo" else "photos"
                                                "Tagged ${result.updatedCount} $plural → ${result.appliedLocation} · $where"
                                            } else {
                                                "Manual location tag removed · $where"
                                            }
                                        },
                                        onBack = { overlayModeFlow.value = DreamOverlayMode.QUICK_SETTINGS }
                                    )
                                } else {
                                    overlayModeFlow.value = DreamOverlayMode.QUICK_SETTINGS
                                }
                            }
                        }
                    }
                }
            }
        }

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            addView(photoSurface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(composeOverlay, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        }

        setContentView(root)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val mode = overlayModeFlow.value

        // When Quick Settings or Tag Location is open, delegate D-pad & typing to Compose;
        // Back steps out cleanly without exiting the screensaver.
        if (mode != DreamOverlayMode.NONE) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (mode == DreamOverlayMode.TAG_LOCATION) {
                        val consumedBySubStep = tagBackDelegate.handleBack?.invoke() == true
                        if (!consumedBySubStep) {
                            overlayModeFlow.value = DreamOverlayMode.QUICK_SETTINGS
                        }
                    } else {
                        overlayModeFlow.value = DreamOverlayMode.NONE
                    }
                }
                return true
            }
            return super.dispatchKeyEvent(event)
        }

        val isHandledMediaKey = code == KeyEvent.KEYCODE_DPAD_RIGHT ||
            code == KeyEvent.KEYCODE_DPAD_LEFT ||
            code == KeyEvent.KEYCODE_DPAD_CENTER ||
            code == KeyEvent.KEYCODE_ENTER ||
            code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            code == KeyEvent.KEYCODE_DPAD_UP ||
            code == KeyEvent.KEYCODE_DPAD_DOWN

        if (isHandledMediaKey) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                when (code) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> controller?.nextNow()
                    KeyEvent.KEYCODE_DPAD_LEFT -> controller?.previousNow()
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        val paused = controller?.togglePause() ?: false
                        surfaceView?.setPaused(paused)
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        showDebugInfoFlow.value = !showDebugInfoFlow.value
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        overlayModeFlow.value = DreamOverlayMode.QUICK_SETTINGS
                    }
                }
            }
            return true
        }

        if (code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            return super.dispatchKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN) {
            finish()
        }
        return true
    }

    override fun onDreamingStarted() {
        super.onDreamingStarted()
        lifecycleOwner?.performStartAndResume()
        surfaceView?.onResume()

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        dreamScope = scope

        val container = WaymarkApp.containerOf(this)
        var started = false
        scope.launch {
            container.preferences.settings.collect { settings ->
                settingsFlow.value = settings
                surfaceView?.setSlideDurationSeconds(settings.slideDurationSeconds)
                if (!started) {
                    started = true
                    controller?.start(scope, settings)
                } else {
                    controller?.updateSettings(settings)
                }
            }
        }
    }

    override fun onDreamingStopped() {
        overlayModeFlow.value = DreamOverlayMode.NONE
        controller?.stop()
        surfaceView?.releaseGlResources()
        surfaceView?.onPause()
        dreamScope?.cancel()
        dreamScope = null
        lifecycleOwner?.performPauseAndStop()
        super.onDreamingStopped()
    }

    override fun onDetachedFromWindow() {
        controller?.stop()
        controller = null
        surfaceView?.releaseGlResources()
        surfaceView = null
        dreamScope?.cancel()
        dreamScope = null
        lifecycleOwner?.performDestroy()
        lifecycleOwner = null
        super.onDetachedFromWindow()
    }
}
