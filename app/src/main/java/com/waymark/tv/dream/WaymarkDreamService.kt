package com.waymark.tv.dream

import android.content.Intent
import android.graphics.Color
import android.service.dreams.DreamService
import android.view.KeyEvent
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.waymark.tv.WaymarkApp
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.playback.SlideshowController
import com.waymark.tv.render.WaymarkPhotoSurfaceView
import com.waymark.tv.ui.MainActivity
import com.waymark.tv.ui.overlay.QuickSettingsSheet
import com.waymark.tv.ui.overlay.SlideshowOverlay
import com.waymark.tv.ui.theme.WaymarkTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * Android TV System Screensaver (DreamService).
 *
 * Remote controls while dreaming:
 *  - DPAD_LEFT / DPAD_RIGHT : Previous / Next photo
 *  - DPAD_CENTER / ENTER / PLAY_PAUSE : Pause / Resume
 *  - DPAD_UP : Toggle filename & GPS details
 *  - DPAD_DOWN : Open Quick Settings drawer live over the current photo
 *  - BACK / HOME (when drawer closed) : Exit screensaver immediately
 */
class WaymarkDreamService : DreamService() {

    private var lifecycleOwner: DreamLifecycleOwner? = null
    private var dreamScope: CoroutineScope? = null
    private var surfaceView: WaymarkPhotoSurfaceView? = null
    private var controller: SlideshowController? = null
    private val settingsFlow = MutableStateFlow(WaymarkSettings())
    private val showDebugInfoFlow = MutableStateFlow(false)
    private val showQuickSettingsFlow = MutableStateFlow(false)

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        isInteractive = true
        isFullscreen = true
        isScreenBright = true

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
                    val showQuickSettings by showQuickSettingsFlow.collectAsState()

                    Box(modifier = Modifier.fillMaxSize()) {
                        SlideshowOverlay(
                            uiState = uiState,
                            settings = settings,
                            showInteractiveHints = true,
                            showDebugInfo = showDebugInfo
                        )

                        if (showQuickSettings) {
                            QuickSettingsSheet(
                                settings = settings,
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
                                    showQuickSettingsFlow.value = false
                                    val intent = Intent(this@WaymarkDreamService, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        putExtra(MainActivity.EXTRA_OPEN_SETTINGS, true)
                                    }
                                    runCatching { startActivity(intent) }
                                    finish()
                                },
                                onClose = { showQuickSettingsFlow.value = false }
                            )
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

        // When Quick Settings drawer is open, let Compose handle D-pad navigation & OK;
        // Back/Escape closes the drawer without exiting the screensaver.
        if (showQuickSettingsFlow.value) {
            if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_DOWN) {
                    showQuickSettingsFlow.value = false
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
                        showQuickSettingsFlow.value = true
                    }
                }
            }
            return true
        }

        // Let volume buttons adjust TV audio without exiting the screensaver
        if (code == KeyEvent.KEYCODE_VOLUME_UP ||
            code == KeyEvent.KEYCODE_VOLUME_DOWN ||
            code == KeyEvent.KEYCODE_VOLUME_MUTE
        ) {
            return super.dispatchKeyEvent(event)
        }

        // Any other button (Back, Home, Menu, Channel, etc.) exits the screensaver immediately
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
        showQuickSettingsFlow.value = false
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
