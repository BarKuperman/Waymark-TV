package com.waymark.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Surface
import com.waymark.tv.ui.DeviceLabelItem
import com.waymark.tv.ui.DeviceLabelSource
import com.waymark.tv.ui.MainUiState
import com.waymark.tv.ui.MainViewModel
import com.waymark.tv.ui.theme.WaymarkColors

/**
 * Alpine Ice 2-column Device Labels Manager calibrated to 960x540dp.
 * Automatically lists every camera/phone detected in your indexed USB library.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun DeviceLabelsScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    onBack: () -> Unit
) {
    var editingItem by remember { mutableStateOf<DeviceLabelItem?>(null) }
    var draftLabel by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(WaymarkColors.Background)
            .padding(horizontal = 36.dp, vertical = 26.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Device Labels",
                    color = WaymarkColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (state.usbOverridesPath != null) {
                        "Loaded from ${state.usbOverridesPath} (${state.usbDeviceRuleCount} rules) · Press OK on any card to edit"
                    } else {
                        "Every detected device appears below · Press OK on any card to personalize"
                    },
                    color = WaymarkColors.TextSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallActionButton(
                    label = "↻ Reload USB",
                    onClick = { viewModel.reloadUsbOverrides() }
                )
                if (state.settings.customDeviceAliases.isNotEmpty()) {
                    SmallActionButton(
                        label = "Clear TV Edits",
                        onClick = { viewModel.clearAllCustomDeviceAliases() }
                    )
                }
                SmallActionButton(label = "← Back", onClick = onBack)
            }
        }

        Spacer(Modifier.height(16.dp))

        if (state.deviceLabels.isEmpty()) {
            Text(
                text = "No camera/phone metadata found yet. Plug in your USB drive and run Rescan USB.",
                color = WaymarkColors.TextSecondary,
                fontSize = 14.sp,
                modifier = Modifier.padding(top = 24.dp)
            )
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(state.deviceLabels, key = { it.lookupKey.lowercase() }) { item ->
                    val (badgeLabel, badgeColor) = when (item.source) {
                        DeviceLabelSource.TV_SETTINGS -> "TV" to WaymarkColors.Accent
                        DeviceLabelSource.USB_FILE -> "USB" to WaymarkColors.Success
                        DeviceLabelSource.DEFAULT -> "Default" to WaymarkColors.TextSecondary
                    }

                    Surface(
                        onClick = {
                            editingItem = item
                            draftLabel = item.resolvedLabel
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(12.dp)),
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
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.resolvedLabel,
                                    color = WaymarkColors.TextPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = "${item.subtitle} · ${item.photoCount} photos",
                                    color = WaymarkColors.TextSecondary,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                            Box(
                                modifier = Modifier
                                    .background(badgeColor.copy(alpha = 0.16f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 9.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = badgeLabel,
                                    color = badgeColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val target = editingItem
    if (target != null) {
        AlertDialog(
            onDismissRequest = { editingItem = null },
            containerColor = WaymarkColors.Surface,
            titleContentColor = WaymarkColors.TextPrimary,
            textContentColor = WaymarkColors.TextSecondary,
            title = {
                Text(
                    text = "Edit Device Label",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "EXIF key: ${target.lookupKey} (${target.photoCount} photos)",
                        fontSize = 12.5.sp,
                        color = WaymarkColors.TextSecondary
                    )
                    OutlinedTextField(
                        value = draftLabel,
                        onValueChange = { draftLabel = it },
                        singleLine = true,
                        label = { Text("Display label (e.g. Owner - Model)") },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = WaymarkColors.TextPrimary,
                            unfocusedTextColor = WaymarkColors.TextPrimary,
                            focusedLabelColor = WaymarkColors.Accent,
                            unfocusedLabelColor = WaymarkColors.TextSecondary,
                            focusedBorderColor = WaymarkColors.Accent,
                            unfocusedBorderColor = WaymarkColors.BorderSubtle
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.setCustomDeviceAlias(target.lookupKey, draftLabel)
                        editingItem = null
                    }
                ) {
                    Text("Save", color = WaymarkColors.Accent, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                Row {
                    if (target.source == DeviceLabelSource.TV_SETTINGS) {
                        TextButton(
                            onClick = {
                                viewModel.clearCustomDeviceAlias(target.lookupKey)
                                editingItem = null
                            }
                        ) {
                            Text("Reset", color = WaymarkColors.Warning)
                        }
                    }
                    TextButton(onClick = { editingItem = null }) {
                        Text("Cancel", color = WaymarkColors.TextSecondary)
                    }
                }
            }
        )
    }
}
