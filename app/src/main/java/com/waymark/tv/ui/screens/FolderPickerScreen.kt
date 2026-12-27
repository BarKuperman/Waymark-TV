package com.waymark.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.ExperimentalTvMaterial3Api
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.waymark.tv.ui.MainUiState
import com.waymark.tv.ui.MainViewModel
import com.waymark.tv.ui.theme.WaymarkColors
import java.io.File

/**
 * Built-in D-pad USB drive and directory picker styled in Alpine Ice Gallery Dark.
 */
@OptIn(ExperimentalTvMaterial3Api::class)
@Composable
fun FolderPickerScreen(
    state: MainUiState,
    viewModel: MainViewModel,
    onFolderConfirmed: (String) -> Unit,
    onBack: () -> Unit
) {
    var currentPath by remember { mutableStateOf<String?>(null) }
    val subdirs = remember(currentPath) {
        currentPath?.let { viewModel.listSubdirectories(it) } ?: emptyList()
    }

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
            Column {
                Text(
                    text = "Choose Photo Folder",
                    color = WaymarkColors.TextPrimary,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = currentPath ?: "Select a mounted USB drive or storage volume",
                    color = WaymarkColors.TextSecondary,
                    fontSize = 12.5.sp
                )
            }
            SmallActionButton(label = "← Back", onClick = onBack)
        }

        Spacer(Modifier.height(16.dp))

        if (currentPath == null) {
            if (state.storageRoots.isEmpty()) {
                Text(
                    text = "No storage volumes detected. Plug in a FAT32 USB flash drive and grant storage permission.",
                    color = WaymarkColors.Warning,
                    fontSize = 14.5.sp,
                    modifier = Modifier.padding(top = 20.dp)
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(state.storageRoots, key = { it.path }) { root ->
                        Surface(
                            onClick = { currentPath = root.path },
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
                                    .padding(horizontal = 18.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Usb,
                                    contentDescription = null,
                                    tint = if (root.isRemovable) WaymarkColors.Accent else WaymarkColors.TextSecondary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = root.label,
                                        color = WaymarkColors.TextPrimary,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = root.path,
                                        color = WaymarkColors.TextSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                                if (root.isRemovable) {
                                    Text(
                                        text = "USB",
                                        color = WaymarkColors.Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        } else {
            val active = currentPath!!
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = { onFolderConfirmed(active) },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = WaymarkColors.Accent,
                        focusedContainerColor = Color.White,
                        contentColor = WaymarkColors.AccentText,
                        focusedContentColor = WaymarkColors.AccentText
                    ),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(2.dp, WaymarkColors.Accent))
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Use This Folder", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Surface(
                    onClick = {
                        val isRoot = state.storageRoots.any { it.path == active }
                        currentPath = if (isRoot) null else File(active).parent
                    },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(999.dp)),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = WaymarkColors.SurfaceGlass,
                        contentColor = WaymarkColors.TextPrimary,
                        focusedContainerColor = WaymarkColors.SurfaceElevated,
                        focusedContentColor = Color.White
                    ),
                    border = ClickableSurfaceDefaults.border(
                        border = Border(BorderStroke(1.dp, WaymarkColors.BorderSubtle)),
                        focusedBorder = Border(BorderStroke(1.5.dp, WaymarkColors.Accent))
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.ArrowUpward,
                            contentDescription = null,
                            tint = WaymarkColors.TextPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Up One Level", color = WaymarkColors.TextPrimary, fontSize = 13.5.sp)
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            if (subdirs.isEmpty()) {
                Text(
                    text = "No subfolders here. Select \"Use This Folder\" to index all photos in $active.",
                    color = WaymarkColors.TextSecondary,
                    fontSize = 13.5.sp
                )
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(subdirs, key = { it.absolutePath }) { dir ->
                        Surface(
                            onClick = { currentPath = dir.absolutePath },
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
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = WaymarkColors.Accent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(12.dp))
                                Text(
                                    text = dir.name,
                                    color = WaymarkColors.TextPrimary,
                                    fontSize = 14.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
