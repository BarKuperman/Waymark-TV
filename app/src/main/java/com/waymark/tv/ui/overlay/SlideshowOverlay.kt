package com.waymark.tv.ui.overlay

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.playback.PhotoDisplayInfo
import com.waymark.tv.playback.ResolvedSlide
import com.waymark.tv.playback.SlideshowUiState
import com.waymark.tv.ui.theme.WaymarkColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Refined editorial living-room HUD layered transparently over the 4K OpenGL photo surface.
 * Calibrated to 960x540dp safe zones with burn-in pixel shift and v2 corner mini-map slot.
 */
@Composable
fun SlideshowOverlay(
    uiState: SlideshowUiState,
    settings: WaymarkSettings,
    showInteractiveHints: Boolean,
    showDebugInfo: Boolean = false,
    miniMapSlot: (@Composable (latitude: Double, longitude: Double) -> Unit)? = null
) {
    var tickCounter by remember { mutableLongStateOf(0L) }
    var clockText by remember { mutableStateOf(formatClock(settings.use24HourClock)) }

    LaunchedEffect(settings.use24HourClock) {
        while (true) {
            clockText = formatClock(settings.use24HourClock)
            tickCounter++
            delay(15_000L)
        }
    }

    val phaseRad = (tickCounter % 40) * (2.0 * Math.PI / 40.0)
    val shiftX = (sin(phaseRad) * 9.0).roundToInt()
    val shiftY = (cos(phaseRad) * 6.0).roundToInt()

    Box(modifier = Modifier.fillMaxSize()) {
        if (uiState.isLoading && uiState.currentSlide == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = WaymarkColors.Accent, strokeWidth = 2.5.dp)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = "Loading Waymark library...",
                        color = WaymarkColors.TextPrimary,
                        fontSize = 18.sp
                    )
                }
            }
        } else if (uiState.emptyMessage != null && uiState.currentSlide == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xCC0A0C10)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = uiState.emptyMessage,
                    color = WaymarkColors.TextPrimary,
                    fontSize = 18.sp,
                    modifier = Modifier.padding(44.dp)
                )
            }
        }

        // Subtle Top-Right Clock (38sp light tabular)
        if (settings.showClock) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 26.dp, end = 38.dp)
                    .offset { IntOffset(shiftX, shiftY) }
            ) {
                Text(
                    text = clockText,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.90f),
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Light,
                        letterSpacing = 0.8.sp,
                        fontFeatureSettings = "tnum",
                        shadow = softShadow
                    )
                )
            }
        }

        // Paused Indicator Pill
        if (showInteractiveHints && uiState.isPaused) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(top = 28.dp, start = 38.dp)
                    .background(WaymarkColors.GlassPanel, RoundedCornerShape(999.dp))
                    .padding(horizontal = 15.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Pause,
                    contentDescription = "Paused",
                    tint = WaymarkColors.Accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = "Paused  ·  ◀ Prev  ·  OK Resume  ·  Next ▶  ·  ▼ Settings",
                    color = WaymarkColors.TextPrimary,
                    fontSize = 12.5.sp
                )
            }
        }

        // Bottom Vignette + Editorial Metadata
        val slide = uiState.currentSlide
        val anyBottomEnabled = settings.showLocation || settings.showDate || settings.showDeviceName
        if (slide != null && (anyBottomEnabled || showDebugInfo)) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(165.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color(0x38000000),
                                Color(0x9E000000)
                            )
                        )
                    )
            )

            AnimatedContent(
                targetState = slide,
                transitionSpec = {
                    fadeIn(animationSpec = tween(650)) togetherWith fadeOut(animationSpec = tween(450))
                },
                label = "WaymarkCaptionFade",
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 38.dp, vertical = 28.dp)
                    .offset { IntOffset(shiftX, shiftY) }
            ) { resolved ->
                when (resolved) {
                    is ResolvedSlide.Single -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            PhotoCaptionBlock(
                                photo = resolved.photo,
                                settings = settings,
                                compact = false,
                                showDebugInfo = showDebugInfo,
                                alignment = Alignment.Start,
                                modifier = Modifier.weight(1f, fill = false)
                            )

                            val lat = resolved.photo.latitude
                            val lon = resolved.photo.longitude
                            if (miniMapSlot != null && lat != null && lon != null) {
                                Spacer(Modifier.width(24.dp))
                                miniMapSlot(lat, lon)
                            }
                        }
                    }

                    is ResolvedSlide.Paired -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            PhotoCaptionBlock(
                                photo = resolved.left,
                                settings = settings,
                                compact = true,
                                showDebugInfo = showDebugInfo,
                                alignment = Alignment.Start,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(36.dp))
                            PhotoCaptionBlock(
                                photo = resolved.right,
                                settings = settings,
                                compact = true,
                                showDebugInfo = showDebugInfo,
                                alignment = Alignment.End,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PhotoCaptionBlock(
    photo: PhotoDisplayInfo,
    settings: WaymarkSettings,
    compact: Boolean,
    showDebugInfo: Boolean,
    alignment: Alignment.Horizontal,
    modifier: Modifier = Modifier
) {
    val locationText = if (settings.showLocation) photo.locationLabel else null
    val dateText = if (settings.showDate) photo.dateLabel else null
    val deviceText = if (settings.showDeviceName) photo.deviceName else null

    if (locationText == null && dateText == null && deviceText == null && !showDebugInfo) {
        return
    }

    Column(
        modifier = modifier,
        horizontalAlignment = alignment
    ) {
        if (!locationText.isNullOrBlank()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Rounded.LocationOn,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(if (compact) 16.dp else 20.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = locationText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(
                        color = Color.White.copy(alpha = 0.96f),
                        fontSize = if (compact) 19.sp else 24.sp,
                        fontWeight = FontWeight.Medium,
                        shadow = softShadow
                    )
                )
            }
        }

        if (dateText != null || deviceText != null) {
            if (!locationText.isNullOrBlank()) Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (dateText != null) {
                    Text(
                        text = dateText,
                        maxLines = 1,
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = if (compact) 13.sp else 14.5.sp,
                            fontWeight = FontWeight.Normal,
                            shadow = softShadow
                        )
                    )
                }
                if (dateText != null && deviceText != null) {
                    Text(
                        text = "  ·  ",
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.50f),
                            fontSize = if (compact) 13.sp else 14.5.sp,
                            shadow = softShadow
                        )
                    )
                }
                if (deviceText != null) {
                    Icon(
                        imageVector = Icons.Rounded.CameraAlt,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.70f),
                        modifier = Modifier.size(if (compact) 12.dp else 13.5.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = deviceText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = if (compact) 13.sp else 14.5.sp,
                            fontWeight = FontWeight.Normal,
                            shadow = softShadow
                        )
                    )
                }
            }
        }

        if (showDebugInfo) {
            Spacer(Modifier.height(5.dp))
            val coords = if (photo.latitude != null && photo.longitude != null) {
                String.format(Locale.US, " (%.4f, %.4f)", photo.latitude, photo.longitude)
            } else ""
            Text(
                text = "${photo.folderName}/${photo.fileName}$coords",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(
                    color = WaymarkColors.Accent.copy(alpha = 0.92f),
                    fontSize = 11.5.sp,
                    shadow = softShadow
                )
            )
        }
    }
}

private val softShadow = Shadow(
    color = Color(0xBF000000),
    offset = Offset(0f, 2f),
    blurRadius = 10f
)

private fun formatClock(use24Hour: Boolean): String {
    val pattern = if (use24Hour) "HH:mm" else "h:mm a"
    return SimpleDateFormat(pattern, Locale.ENGLISH).format(Date())
}
