package com.waymark.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.waymark.tv.ui.MainUiState
import com.waymark.tv.ui.theme.WaymarkColors

/**
 * Alpine Ice — Gallery Dark Home Hub calibrated strictly to 960x540dp Android TV safe zones.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun HomeScreen(
    state: MainUiState,
    onStartSlideshow: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenDeviceLabels: () -> Unit,
    onRescanUsb: () -> Unit,
    onRequestStoragePermission: () -> Unit
) {
    val startFocusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { startFocusRequester.requestFocus() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WaymarkColors.Background)
    ) {
        // 1. Ambient blurred library photo backdrop (or atmospheric Alpine gradient fallback)
        if (state.ambientBackdrop != null) {
            Image(
                bitmap = state.ambientBackdrop,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            colors = listOf(
                                Color(0xFF0A0F18),
                                Color(0xFF142436),
                                Color(0xFF090B0E)
                            )
                        )
                    )
            )
        }

        // Dark editorial scrim keeping text razor-sharp
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(
                            Color(0xEB080A0D),
                            Color(0xB8080A0D),
                            Color(0xCC080A0D)
                        )
                    )
                )
        )

        // 2. Main Safe-Zone Layout (30dp vertical, 40dp horizontal inside 960x540dp)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 40.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top Quiet Status Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(WaymarkColors.AccentSoft)
                            .border(1.dp, WaymarkColors.Accent, RoundedCornerShape(8.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = WaymarkColors.Accent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Waymark",
                        color = WaymarkColors.TextPrimary,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.scanStatus.isScanning) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(WaymarkColors.AccentSoft)
                                .padding(horizontal = 12.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(12.dp),
                                strokeWidth = 1.8.dp,
                                color = WaymarkColors.Accent
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = "Scanning ${state.scanStatus.scannedCount}/${state.scanStatus.totalFound}",
                                color = WaymarkColors.Accent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }

                    QuietPill(
                        text = state.displayResolutionLabel,
                        textColor = Color(0xD4FFFFFF),
                        bgColor = Color(0x14FFFFFF)
                    )

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(
                                if (state.isWaymarkActiveScreensaver) {
                                    WaymarkColors.SuccessSoft
                                } else {
                                    WaymarkColors.Warning.copy(alpha = 0.16f)
                                }
                            )
                            .padding(horizontal = 11.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(
                                    if (state.isWaymarkActiveScreensaver) {
                                        WaymarkColors.Success
                                    } else {
                                        WaymarkColors.Warning
                                    }
                                )
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (state.isWaymarkActiveScreensaver) {
                                "Screensaver Active"
                            } else {
                                "Screensaver Not Set"
                            },
                            color = if (state.isWaymarkActiveScreensaver) {
                                WaymarkColors.Success
                            } else {
                                WaymarkColors.Warning
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            // Middle Split Hero (fits cleanly in ~340dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(34.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left Hero Column
                Column(
                    modifier = Modifier.weight(1.22f),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column {
                        Text(
                            text = "USB PHOTO GALLERY",
                            color = WaymarkColors.Accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.6.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Your memories,\nin true 4K.",
                            color = WaymarkColors.TextPrimary,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 41.sp
                        )
                        Spacer(Modifier.height(10.dp))
                        val folderName = state.effectiveFolderPath?.substringAfterLast('/') ?: "USB drive"
                        Text(
                            text = if (state.stats.totalPhotos > 0) {
                                "${state.stats.totalPhotos} photos indexed from /$folderName · ${state.stats.photosWithGps} geotagged · ${state.stats.portraitCount} portraits"
                            } else {
                                "Plug in a FAT32 USB stick and select Rescan to index your photos"
                            },
                            color = WaymarkColors.TextSecondary,
                            fontSize = 13.5.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Primary & Secondary Pill Buttons
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            onClick = onStartSlideshow,
                            modifier = Modifier.focusRequester(startFocusRequester),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = WaymarkColors.Accent,
                                contentColor = WaymarkColors.AccentText,
                                focusedContainerColor = Color.White,
                                focusedContentColor = WaymarkColors.AccentText
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.5.dp, WaymarkColors.Accent))
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(19.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Start Slideshow",
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        GlassPillButton(label = "Settings", onClick = onOpenSettings)
                        GlassPillButton(label = "Devices", onClick = onOpenDeviceLabels)
                        GlassPillButton(
                            label = "Rescan",
                            icon = Icons.Rounded.Refresh,
                            onClick = onRescanUsb
                        )
                    }

                    if (!state.hasStorageAccess) {
                        Surface(
                            onClick = onRequestStoragePermission,
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = WaymarkColors.Warning.copy(alpha = 0.20f),
                                focusedContainerColor = WaymarkColors.Warning,
                                contentColor = WaymarkColors.TextPrimary,
                                focusedContentColor = WaymarkColors.AccentText
                            ),
                            border = ClickableSurfaceDefaults.border(
                                focusedBorder = Border(BorderStroke(2.dp, Color.White))
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Warning,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "Grant USB Storage Permission",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    } else if (!state.statusBanner.isNullOrBlank()) {
                        Text(
                            text = state.statusBanner,
                            color = WaymarkColors.Accent,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                // Right Frosted Configuration Card (strictly compact, zero overflow)
                Column(
                    modifier = Modifier
                        .weight(0.86f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(WaymarkColors.GlassPanel)
                        .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(18.dp))
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 6.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Active Configuration",
                            color = WaymarkColors.TextPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        val hasUsb = state.storageRoots.any { it.isRemovable }
                        Text(
                            text = if (hasUsb) "USB Connected" else "No USB",
                            color = if (hasUsb) WaymarkColors.Accent else WaymarkColors.Warning,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp)
                            .background(WaymarkColors.Divider)
                    )

                    ConfigRow(
                        label = "Folder",
                        value = state.effectiveFolderPath?.removePrefix("/storage/") ?: "Not set"
                    )
                    ConfigRow(
                        label = "Slide Pacing",
                        value = "${state.settings.slideDurationSeconds}s · Ken Burns ${if (state.settings.kenBurnsEnabled) "On" else "Off"}"
                    )
                    ConfigRow(
                        label = "Shuffle Style",
                        value = state.settings.shuffleMode.displayName
                    )
                    ConfigRow(
                        label = "Portraits",
                        value = state.settings.portraitMode.displayName
                    )
                    ConfigRow(
                        label = "Device Labels",
                        value = when {
                            !state.settings.useCustomDeviceLabels -> "Standard model names"
                            state.usbOverridesPath != null -> "USB file · ${state.usbDeviceRuleCount} rules"
                            state.settings.customDeviceAliases.isNotEmpty() -> "TV overrides · ${state.settings.customDeviceAliases.size}"
                            else -> "Default names"
                        },
                        valueColor = if (state.settings.useCustomDeviceLabels && state.usbOverridesPath != null) {
                            WaymarkColors.Success
                        } else {
                            WaymarkColors.TextPrimary
                        }
                    )
                    ConfigRow(
                        label = "Cached Places",
                        value = "${state.stats.cachedLocations} locations ready"
                    )
                }
            }

            // Quiet Bottom Remote Hint
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "During slideshow:  ◀ ▶ Skip  ·  OK Pause  ·  ▲ Info  ·  ▼ Quick Settings",
                    color = WaymarkColors.TextMuted,
                    fontSize = 12.sp
                )
                Text(
                    text = "Waymark v1.0",
                    color = WaymarkColors.TextMuted,
                    fontSize = 12.sp
                )
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun GlassPillButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = WaymarkColors.SurfaceGlass,
            contentColor = WaymarkColors.TextPrimary,
            focusedContainerColor = WaymarkColors.SurfaceElevated,
            focusedContentColor = Color.White
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
            focusedBorder = Border(BorderStroke(2.dp, WaymarkColors.Accent))
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
            }
            Text(
                text = label,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun QuietPill(text: String, textColor: Color, bgColor: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bgColor)
            .padding(horizontal = 11.dp, vertical = 5.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun ConfigRow(
    label: String,
    value: String,
    valueColor: Color = WaymarkColors.TextPrimary
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = WaymarkColors.TextSecondary,
            fontSize = 12.5.sp
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = value,
            color = valueColor,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
