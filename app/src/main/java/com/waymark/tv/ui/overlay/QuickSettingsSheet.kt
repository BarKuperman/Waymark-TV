package com.waymark.tv.ui.overlay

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLocationAlt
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.waymark.tv.data.prefs.PortraitMode
import com.waymark.tv.data.prefs.ShuffleMode
import com.waymark.tv.data.prefs.WaymarkSettings
import com.waymark.tv.playback.ResolvedSlide
import com.waymark.tv.ui.theme.WaymarkColors
import com.waymark.tv.ui.theme.WaymarkPillSwitch

/**
 * Compact 316dp floating Alpine Ice glass island triggered by pressing DPAD_DOWN during
 * either the system screensaver or standalone slideshow.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun QuickSettingsSheet(
    settings: WaymarkSettings,
    currentSlide: ResolvedSlide?,
    onOpenTagLocation: () -> Unit,
    onSlideDurationChange: (Int) -> Unit,
    onShuffleModeChange: (ShuffleMode) -> Unit,
    onPortraitModeChange: (PortraitMode) -> Unit,
    onKenBurnsToggle: (Boolean) -> Unit,
    onShowLocationToggle: (Boolean) -> Unit,
    onShowDateToggle: (Boolean) -> Unit,
    onShowDeviceNameToggle: (Boolean) -> Unit,
    onUseCustomLabelsToggle: (Boolean) -> Unit,
    onShowClockToggle: (Boolean) -> Unit,
    onOpenFullSettings: () -> Unit,
    onClose: () -> Unit
) {
    val firstItemFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { firstItemFocus.requestFocus() }
    }

    val missingLocation = remember(currentSlide) {
        when (currentSlide) {
            is ResolvedSlide.Single -> currentSlide.photo.locationLabel.isNullOrBlank()
            is ResolvedSlide.Paired -> currentSlide.left.locationLabel.isNullOrBlank() ||
                currentSlide.right.locationLabel.isNullOrBlank()
            null -> false
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        Color(0x2E080A0D),
                        Color(0xA6080A0D)
                    )
                )
            )
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = 18.dp, end = 18.dp, bottom = 18.dp)
                .fillMaxHeight()
                .width(316.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(WaymarkColors.GlassPanel)
                .border(1.dp, WaymarkColors.BorderSubtle, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 15.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Quick Settings",
                        color = WaymarkColors.TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Paused while open · Back to resume",
                        color = WaymarkColors.TextSecondary,
                        fontSize = 11.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(WaymarkColors.AccentSoft)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = "▼",
                        color = WaymarkColors.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Scrollable middle list guarantees zero clipping at 540dp even with Tag Location CTA
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                if (currentSlide != null) {
                    item(key = "tag_location") {
                        Surface(
                            onClick = onOpenTagLocation,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp)
                                .focusRequester(firstItemFocus),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                            shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = WaymarkColors.AccentSoft,
                                focusedContainerColor = WaymarkColors.Accent,
                                contentColor = WaymarkColors.Accent,
                                focusedContentColor = WaymarkColors.AccentText
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, WaymarkColors.Accent.copy(alpha = 0.55f))),
                                focusedBorder = Border(BorderStroke(2.dp, Color.White))
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.AddLocationAlt,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(7.dp))
                                    Text(
                                        text = "Tag Photo Location",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Text(
                                    text = if (missingLocation) "Add +" else "Edit",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                item(key = "duration") {
                    val durations = WaymarkSettings.DURATION_OPTIONS
                    val nextDur = durations[(durations.indexOf(settings.slideDurationSeconds) + 1) % durations.size]
                    QuickChoiceRow(
                        title = "Slide Duration",
                        value = "${settings.slideDurationSeconds}s",
                        onClick = { onSlideDurationChange(nextDur) },
                        modifier = if (currentSlide == null) Modifier.focusRequester(firstItemFocus) else Modifier
                    )
                }

                item(key = "shuffle") {
                    val shuffles = ShuffleMode.entries
                    val nextShuffle = shuffles[(shuffles.indexOf(settings.shuffleMode) + 1) % shuffles.size]
                    QuickChoiceRow(
                        title = "Shuffle Style",
                        value = settings.shuffleMode.displayName,
                        onClick = { onShuffleModeChange(nextShuffle) }
                    )
                }

                item(key = "portraits") {
                    val portraits = PortraitMode.entries
                    val nextPortrait = portraits[(portraits.indexOf(settings.portraitMode) + 1) % portraits.size]
                    QuickChoiceRow(
                        title = "Portraits",
                        value = when (settings.portraitMode) {
                            PortraitMode.SIDE_BY_SIDE -> "Side-by-Side"
                            PortraitMode.BLURRED_BACKGROUND -> "Blurred"
                            PortraitMode.BLACK_BARS -> "Black Bars"
                        },
                        onClick = { onPortraitModeChange(nextPortrait) }
                    )
                }

                item(key = "ken_burns") {
                    QuickToggleRow(
                        title = "Ken Burns Drift",
                        checked = settings.kenBurnsEnabled,
                        onToggle = { onKenBurnsToggle(!settings.kenBurnsEnabled) }
                    )
                }

                item(key = "divider") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp, horizontal = 4.dp)
                            .height(1.dp)
                            .background(WaymarkColors.Divider)
                    )
                }

                item(key = "loc") {
                    QuickToggleRow(
                        title = "Location",
                        checked = settings.showLocation,
                        onToggle = { onShowLocationToggle(!settings.showLocation) }
                    )
                }

                item(key = "date") {
                    QuickToggleRow(
                        title = "Photo Date",
                        checked = settings.showDate,
                        onToggle = { onShowDateToggle(!settings.showDate) }
                    )
                }

                item(key = "device") {
                    QuickToggleRow(
                        title = "Device Name",
                        checked = settings.showDeviceName,
                        onToggle = { onShowDeviceNameToggle(!settings.showDeviceName) }
                    )
                }

                item(key = "custom_labels") {
                    QuickToggleRow(
                        title = "Custom Labels",
                        checked = settings.useCustomDeviceLabels,
                        onToggle = { onUseCustomLabelsToggle(!settings.useCustomDeviceLabels) }
                    )
                }

                item(key = "clock") {
                    QuickToggleRow(
                        title = "Clock",
                        checked = settings.showClock,
                        onToggle = { onShowClockToggle(!settings.showClock) }
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Bottom Full Settings CTA
            Surface(
                onClick = onOpenFullSettings,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(35.dp),
                scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
                shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
                colors = ClickableSurfaceDefaults.colors(
                    containerColor = Color(0x14FFFFFF),
                    focusedContainerColor = WaymarkColors.Accent,
                    contentColor = WaymarkColors.TextPrimary,
                    focusedContentColor = WaymarkColors.AccentText
                ),
                border = ClickableSurfaceDefaults.border(
                    border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
                    focusedBorder = Border(BorderStroke(2.dp, Color.White))
                )
            ) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Open Full Settings →",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun QuickChoiceRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .fillMaxWidth()
            .height(34.dp),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x0BFFFFFF),
            focusedContainerColor = Color(0x30FFFFFF)
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, WaymarkColors.Accent))
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = WaymarkColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = value,
                color = WaymarkColors.Accent,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
private fun QuickToggleRow(
    title: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        onClick = onToggle,
        modifier = Modifier
            .fillMaxWidth()
            .height(33.dp),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(10.dp)),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color(0x0BFFFFFF),
            focusedContainerColor = Color(0x30FFFFFF)
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = Border(BorderStroke(2.dp, WaymarkColors.Accent))
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = WaymarkColors.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
            WaymarkPillSwitch(checked = checked)
        }
    }
}
