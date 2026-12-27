package com.waymark.tv.ui.screens

import android.app.Activity
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.waymark.tv.WaymarkApp
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.playback.SlideshowUiState
import com.waymark.tv.render.WaymarkPhotoSurfaceView
import com.waymark.tv.ui.MainViewModel
import com.waymark.tv.ui.overlay.LocationTagSheet
import com.waymark.tv.ui.overlay.QuickSettingsSheet
import com.waymark.tv.ui.overlay.SlideshowOverlay
import com.waymark.tv.ui.theme.WaymarkColors
import kotlinx.coroutines.delay

private enum class SlideshowOverlayMode {
    NONE,
    QUICK_SETTINGS,
    TAG_LOCATION
}

/**
 * Full-screen interactive 4K slideshow hosted inside MainActivity.
 *
 * Remote controls:
 *  - DPAD_RIGHT : Next slide
 *  - DPAD_LEFT  : Previous slide
 *  - DPAD_CENTER / ENTER / MEDIA_PLAY_PAUSE : Pause / Resume
 *  - DPAD_UP    : Toggle filename & GPS details line
 *  - DPAD_DOWN  : Open live Quick Settings & Tag Location drawer (auto-pauses timer)
 *  - BACK       : Step out of Tag Location / Quick Settings or return to Home Dashboard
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
    var overlayMode by remember { mutableStateOf(SlideshowOverlayMode.NONE) }
    var toastMessage by remember { mutableStateOf<String?>(null) }
    var started by remember { mutableStateOf(false) }

    val container = remember { WaymarkApp.containerOf(context) }
    val surfaceView = remember { WaymarkPhotoSurfaceView(context) }
    val controller = remember(surfaceView) {
        container.createSlideshowController(
            targetWidth = surfaceView.physicalWidth,
            targetHeight = surfaceView.physicalHeight,
            onDecodedSlideReady = { decoded -> surfaceView.showSlide(decoded) }
        )
    }

    val uiState by controller.uiState.collectAsState(initial = SlideshowUiState())

    BackHandler {
        when (overlayMode) {
            SlideshowOverlayMode.TAG_LOCATION -> overlayMode = SlideshowOverlayMode.QUICK_SETTINGS
            SlideshowOverlayMode.QUICK_SETTINGS -> overlayMode = SlideshowOverlayMode.NONE
            SlideshowOverlayMode.NONE -> onExit()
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

    LaunchedEffect(overlayMode) {
        controller.setMenuOpen(overlayMode != SlideshowOverlayMode.NONE)
        if (overlayMode == SlideshowOverlayMode.NONE) {
            runCatching { focusRequester.requestFocus() }
        }
    }

    LaunchedEffect(toastMessage) {
        if (toastMessage != null) {
            delay(3_500L)
            toastMessage = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .focusRequester(focusRequester)
            .focusable()
            .onPreviewKeyEvent { keyEvent ->
                if (overlayMode != SlideshowOverlayMode.NONE) return@onPreviewKeyEvent false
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
                        overlayMode = SlideshowOverlayMode.QUICK_SETTINGS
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

        if (toastMessage != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .background(WaymarkColors.GlassPanel, RoundedCornerShape(999.dp))
                    .padding(horizontal = 18.dp, vertical = 8.dp)
            ) {
                Text(
                    text = toastMessage!!,
                    color = WaymarkColors.Success,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        when (overlayMode) {
            SlideshowOverlayMode.NONE -> Unit

            SlideshowOverlayMode.QUICK_SETTINGS -> QuickSettingsSheet(
                settings = settings,
                currentSlide = uiState.currentSlide,
                onOpenTagLocation = {
                    if (uiState.currentSlide != null) {
                        overlayMode = SlideshowOverlayMode.TAG_LOCATION
                    }
                },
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
                    overlayMode = SlideshowOverlayMode.NONE
                    onOpenFullSettings()
                },
                onClose = { overlayMode = SlideshowOverlayMode.NONE }
            )

            SlideshowOverlayMode.TAG_LOCATION -> {
                val activeSlide = uiState.currentSlide
                if (activeSlide != null) {
                    LocationTagSheet(
                        slide = activeSlide,
                        controller = controller,
                        repository = container.locationTagRepository,
                        onTagApplied = { result ->
                            overlayMode = SlideshowOverlayMode.NONE
                            val where = if (result.savedToUsb) "Saved to USB + TV" else "Saved on TV"
                            toastMessage = if (result.appliedLocation != null) {
                                val plural = if (result.updatedCount == 1) "photo" else "photos"
                                "Tagged ${result.updatedCount} $plural → ${result.appliedLocation} · $where"
                            } else {
                                "Manual location tag removed · $where"
                            }
                        },
                        onBack = { overlayMode = SlideshowOverlayMode.QUICK_SETTINGS }
                    )
                } else {
                    overlayMode = SlideshowOverlayMode.QUICK_SETTINGS
                }
            }
        }
    }
}
