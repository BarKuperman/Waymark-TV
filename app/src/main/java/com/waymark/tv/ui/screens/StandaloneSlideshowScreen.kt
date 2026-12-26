package com.waymark.tv.ui.screens

import android.app.Activity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.waymark.tv.WaymarkApp
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.playback.SlideshowUiState
import com.waymark.tv.render.WaymarkPhotoSurfaceView
import com.waymark.tv.ui.MainViewModel
import com.waymark.tv.ui.overlay.QuickSettingsSheet
import com.waymark.tv.ui.overlay.SlideshowOverlay

/**
 * Full-screen interactive 4K slideshow hosted inside MainActivity.
 *
 * Remote controls:
 *  - DPAD_RIGHT : Next slide
 *  - DPAD_LEFT  : Previous slide
 *  - DPAD_CENTER / ENTER / MEDIA_PLAY_PAUSE : Pause / Resume
 *  - DPAD_UP    : Toggle filename & GPS details line
 *  - DPAD_DOWN  : Open live Quick Settings drawer
 *  - BACK       : Close Quick Settings (if open) or return to Home Dashboard
 */
@Composable
fun StandaloneSlideshowScreen(
    settings: WaymarkSettings,
    viewModel: MainViewModel,
    onOpenFullSettings: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusRequester = remember { FocusRequester() }
    var showDebugInfo by remember { mutableStateOf(false) }
    var showQuickSettings by remember { mutableStateOf(false) }
    var started by remember { mutableStateOf(false) }

    val surfaceView = remember { WaymarkPhotoSurfaceView(context) }
    val controller = remember(surfaceView) {
        WaymarkApp.containerOf(context).createSlideshowController(
            targetWidth = surfaceView.physicalWidth,
            targetHeight = surfaceView.physicalHeight,
            onDecodedSlideReady = { decoded -> surfaceView.showSlide(decoded) }
        )
    }

    val uiState by controller.uiState.collectAsState(initial = SlideshowUiState())

    BackHandler {
        if (showQuickSettings) {
            showQuickSettings = false
        } else {
            onExit()
        }
    }

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        surfaceView.onResume()
        onDispose {
            controller.stop()
            surfaceView.releaseGlResources()
            surfaceView.onPause()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(settings) {
        surfaceView.setSlideDurationSeconds(settings.slideDurationSeconds)
        if (!started) {
            started = true
            controller.start(scope, settings)
        } else {
            controller.updateSettings(settings)
        }
    }

    LaunchedEffect(showQuickSettings) {
        if (!showQuickSettings) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (showQuickSettings) return@onPreviewKeyEvent false
                if (keyEvent.nativeKeyEvent.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (keyEvent.nativeKeyEvent.keyCode) {
                    KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        controller.nextNow()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_LEFT -> {
                        controller.previousNow()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER,
                    KeyEvent.KEYCODE_ENTER,
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                        val paused = controller.togglePause()
                        surfaceView.setPaused(paused)
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        showDebugInfo = !showDebugInfo
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN -> {
                        showQuickSettings = true
                        true
                    }
                    KeyEvent.KEYCODE_BACK -> {
                        onExit()
                        true
                    }
                    else -> false
                }
            }
    ) {
        AndroidView(
            factory = { surfaceView },
            modifier = Modifier.fillMaxSize()
        )

        SlideshowOverlay(
            uiState = uiState,
            settings = settings,
            showInteractiveHints = true,
            showDebugInfo = showDebugInfo
        )

        if (showQuickSettings) {
            QuickSettingsSheet(
                settings = settings,
                onSlideDurationChange = { viewModel.setSlideDurationSeconds(it) },
                onShuffleModeChange = { viewModel.setShuffleMode(it) },
                onPortraitModeChange = { viewModel.setPortraitMode(it) },
                onKenBurnsToggle = { viewModel.setKenBurnsEnabled(it) },
                onShowLocationToggle = { viewModel.setShowLocation(it) },
                onShowDateToggle = { viewModel.setShowDate(it) },
                onShowDeviceNameToggle = { viewModel.setShowDeviceName(it) },
                onUseCustomLabelsToggle = { viewModel.setUseCustomDeviceLabels(it) },
                onShowClockToggle = { viewModel.setShowClock(it) },
                onOpenFullSettings = {
                    showQuickSettings = false
                    onOpenFullSettings()
                },
                onClose = { showQuickSettings = false }
            )
        }
    }
}
