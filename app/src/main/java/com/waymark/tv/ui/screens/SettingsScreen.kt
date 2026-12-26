package com.waymark.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.waymark.tv.data.prefs.PortraitMode
import com.waymark.tv.data.prefs.ShuffleMode
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.ui.MainUiState
import com.waymark.tv.ui.MainViewModel
import com.waymark.tv.ui.theme.WaymarkColors
import com.waymark.tv.ui.theme.WaymarkPillSwitch

private enum class SettingsCategory(val title: String) {
    PLAYBACK("Playback & Motion"),
    OVERLAYS("Overlays & HUD"),
    USB_DEVICES("USB & Devices"),
    CACHE_SYSTEM("Cache & Screensaver")
}

/**
 * Alpine Ice Two-Pane Settings screen calibrated to 960x540dp safe zones.
 * Left rail switches categories; right pane displays 4-5 airy rows with zero clipping.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun SettingsScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    onOpenDeviceLabels: () -> Unit,
    onOpenFolderPicker: () -> Unit,
    onBack: () -> Unit
) {
    val settings = state.settings
    var selectedCategory by remember { mutableStateOf(SettingsCategory.PLAYBACK) }
    val firstCategoryFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        runCatching { firstCategoryFocus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaymarkColors.Background)
            .padding(horizontal = 36.dp, vertical = 26.dp)
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = "Settings",
                    color = WaymarkColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "Applies immediately to both slideshow and system screensaver",
                    color = WaymarkColors.TextSecondary,
                    fontSize = 12.sp
                )
            }
            SmallActionButton(label = "← Back", onClick = onBack)
        }

        Spacer(Modifier.height(18.dp))

        // Two-Pane Split
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            // Left Category Rail (210dp)
            Column(
                modifier = Modifier
                    .width(210.dp)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SettingsCategory.entries.forEachIndexed { idx, cat ->
                    val isSelected = cat == selectedCategory
                    Surface(
                        onClick = { selectedCategory = cat },
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(if (idx == 0) Modifier.focusRequester(firstCategoryFocus) else Modifier)
                            .onFocusChanged { if (it.isFocused) selectedCategory = cat },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = if (isSelected) WaymarkColors.AccentSoft else Color.Transparent,
                            focusedContainerColor = WaymarkColors.AccentSoft,
                            contentColor = if (isSelected) WaymarkColors.Accent else WaymarkColors.TextSecondary,
                            focusedContentColor = WaymarkColors.Accent
                        ),
                        border = ClickableSurfaceDefaults.border(
                            border = if (isSelected) {
                                Border(BorderStroke(1.dp, WaymarkColors.Accent.copy(alpha = 0.6f)))
                            } else {
                                Border.None
                            },
                            focusedBorder = Border(BorderStroke(1.5.dp, WaymarkColors.Accent))
                        )
                    ) {
                        Text(
                            text = cat.title,
                            fontSize = 13.5.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                        )
                    }
                }
            }

            // Right Detail Pane
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                contentPadding = PaddingValues(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (selectedCategory) {
                    SettingsCategory.PLAYBACK -> {
                        item {
                            val options = WaymarkSettings.DURATION_OPTIONS
                            val nextDuration = options[(options.indexOf(settings.slideDurationSeconds) + 1) % options.size]
                            SettingChoiceRow(
                                title = "Slide Duration",
                                subtitle = "How long each slide stays visible",
                                valueLabel = "${settings.slideDurationSeconds} seconds",
                                onClick = { viewModel.setSlideDurationSeconds(nextDuration) }
                            )
                        }
                        item {
                            val modes = ShuffleMode.entries
                            val nextMode = modes[(modes.indexOf(settings.shuffleMode) + 1) % modes.size]
                            SettingChoiceRow(
                                title = "Shuffle Style",
                                subtitle = settings.shuffleMode.description,
                                valueLabel = settings.shuffleMode.displayName,
                                onClick = { viewModel.setShuffleMode(nextMode) }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Ken Burns Drift",
                                subtitle = "Subtle 60fps zoom and pan on the 4K canvas",
                                checked = settings.kenBurnsEnabled,
                                onToggle = { viewModel.setKenBurnsEnabled(!settings.kenBurnsEnabled) }
                            )
                        }
                        item {
                            val modes = PortraitMode.entries
                            val nextMode = modes[(modes.indexOf(settings.portraitMode) + 1) % modes.size]
                            SettingChoiceRow(
                                title = "Portrait Layout",
                                subtitle = settings.portraitMode.description,
                                valueLabel = settings.portraitMode.displayName,
                                onClick = { viewModel.setPortraitMode(nextMode) }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Prefer Same-Trip Pairing",
                                subtitle = "Pair vertical photos taken within ±7 days or 50 km",
                                checked = settings.preferSameTripPairing,
                                onToggle = { viewModel.setPreferSameTripPairing(!settings.preferSameTripPairing) }
                            )
                        }
                    }

                    SettingsCategory.OVERLAYS -> {
                        item {
                            SettingToggleRow(
                                title = "Location (English)",
                                subtitle = "City & country from EXIF GPS (cached locally)",
                                checked = settings.showLocation,
                                onToggle = { viewModel.setShowLocation(!settings.showLocation) }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Photo Date",
                                subtitle = "Capture date from EXIF metadata (e.g. Sep 21, 2026)",
                                checked = settings.showDate,
                                onToggle = { viewModel.setShowDate(!settings.showDate) }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Device / Camera Name",
                                subtitle = "Show camera or family member label",
                                checked = settings.showDeviceName,
                                onToggle = { viewModel.setShowDeviceName(!settings.showDeviceName) }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "Top-Right Clock",
                                subtitle = "Lightweight tabular clock with burn-in pixel shift",
                                checked = settings.showClock,
                                onToggle = { viewModel.setShowClock(!settings.showClock) }
                            )
                        }
                        item {
                            SettingToggleRow(
                                title = "24-Hour Clock",
                                subtitle = if (settings.use24HourClock) "Format: 16:12" else "Format: 4:12 PM",
                                checked = settings.use24HourClock,
                                onToggle = { viewModel.setUse24HourClock(!settings.use24HourClock) }
                            )
                        }
                    }

                    SettingsCategory.USB_DEVICES -> {
                        item {
                            SettingToggleRow(
                                title = "Use Custom Device Labels",
                                subtitle = "Apply names from USB waymark_overrides.json & TV overrides",
                                checked = settings.useCustomDeviceLabels,
                                onToggle = { viewModel.setUseCustomDeviceLabels(!settings.useCustomDeviceLabels) }
                            )
                        }
                        item {
                            SettingChoiceRow(
                                title = "Manage Device Labels",
                                subtitle = if (state.usbOverridesPath != null) {
                                    "${state.usbDeviceRuleCount} rules loaded from ${state.usbOverridesPath}"
                                } else {
                                    "View all detected cameras/phones and rename them on TV"
                                },
                                valueLabel = "Open →",
                                onClick = onOpenDeviceLabels
                            )
                        }
                        item {
                            SettingChoiceRow(
                                title = "Photo Folder",
                                subtitle = state.effectiveFolderPath ?: "Auto-detect removable USB drive",
                                valueLabel = "Change",
                                onClick = onOpenFolderPicker
                            )
                        }
                        item {
                            SettingChoiceRow(
                                title = "Rescan USB Drive",
                                subtitle = "${state.stats.totalPhotos} photos indexed · ${state.stats.photosWithGps} with GPS",
                                valueLabel = if (state.scanStatus.isScanning) {
                                    "${state.scanStatus.scannedCount}/${state.scanStatus.totalFound}"
                                } else {
                                    "Rescan"
                                },
                                onClick = { viewModel.rescanActiveFolder() }
                            )
                        }
                    }

                    SettingsCategory.CACHE_SYSTEM -> {
                        item {
                            val warmup = state.geoWarmup
                            SettingChoiceRow(
                                title = "Pre-resolve All Locations",
                                subtitle = if (warmup.isRunning) {
                                    "Resolving unique GPS cells (${warmup.done} / ${warmup.total})..."
                                } else {
                                    "Warm local cache upfront (${state.stats.cachedLocations} places saved)"
                                },
                                valueLabel = if (warmup.isRunning) "${warmup.done}/${warmup.total}" else "Run",
                                onClick = { viewModel.preResolveAllLocations() }
                            )
                        }
                        item {
                            SettingChoiceRow(
                                title = "Reset Shuffle Cycle",
                                subtitle = "Mark all ${state.stats.totalPhotos} photos unshown and reshuffle",
                                valueLabel = "Reset",
                                onClick = { viewModel.resetShuffleCycle() }
                            )
                        }
                        item {
                            SettingChoiceRow(
                                title = "Clear Location Cache",
                                subtitle = "Force fresh English reverse-geocoding lookups on next display",
                                valueLabel = "Clear",
                                onClick = { viewModel.clearGeoCache() }
                            )
                        }
                        item {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(WaymarkColors.SurfaceGlass)
                                    .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(14.dp))
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Android TV Screensaver Status",
                                        color = WaymarkColors.TextPrimary,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = if (state.isWaymarkActiveScreensaver) "Active ✓" else "Not Set",
                                        color = if (state.isWaymarkActiveScreensaver) {
                                            WaymarkColors.Success
                                        } else {
                                            WaymarkColors.Warning
                                        },
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = if (state.isWaymarkActiveScreensaver) {
                                        "com.waymark.tv/.dream.WaymarkDreamService"
                                    } else {
                                        "adb shell settings put secure screensaver_components com.waymark.tv/.dream.WaymarkDreamService"
                                    },
                                    color = WaymarkColors.TextMuted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = WaymarkColors.SurfaceGlass,
            focusedContainerColor = WaymarkColors.SurfaceElevated
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
            focusedBorder = Border(BorderStroke(1.5.dp, WaymarkColors.Accent))
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = WaymarkColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = WaymarkColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(16.dp))
            WaymarkPillSwitch(checked = checked)
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun SettingChoiceRow(
    title: String,
    subtitle: String,
    valueLabel: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(14.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = WaymarkColors.SurfaceGlass,
            focusedContainerColor = WaymarkColors.SurfaceElevated
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
            focusedBorder = Border(BorderStroke(1.5.dp, WaymarkColors.Accent))
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 13.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = WaymarkColors.TextPrimary,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    color = WaymarkColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(16.dp))
            Text(
                text = valueLabel,
                color = WaymarkColors.Accent,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
internal fun SmallActionButton(label: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = WaymarkColors.SurfaceGlass,
            focusedContainerColor = WaymarkColors.Accent,
            contentColor = WaymarkColors.TextPrimary,
            focusedContentColor = WaymarkColors.AccentText
        ),
        border = ClickableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
            focusedBorder = Border(BorderStroke(2.dp, Color.White))
        )
    ) {
        Text(
            text = label,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp)
        )
    }
}
