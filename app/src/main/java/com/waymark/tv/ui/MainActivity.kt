package com.waymark.tv.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.waymark.tv.ui.screens.DeviceLabelsScreen
import com.waymark.tv.ui.screens.FolderPickerScreen
import com.waymark.tv.ui.screens.HomeScreen
import com.waymark.tv.ui.screens.SettingsScreen
import com.waymark.tv.ui.screens.StandaloneSlideshowScreen
import com.waymark.tv.ui.theme.WaymarkTheme

private enum class WaymarkRoute {
    HOME,
    SLIDESHOW,
    SETTINGS,
    DEVICE_LABELS,
    FOLDER_PICKER
}

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var currentRoute by mutableStateOf(WaymarkRoute.HOME)

    private val legacyPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        viewModel.refreshSystemState()
        viewModel.rescanActiveFolder()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (intent?.getBooleanExtra(EXTRA_OPEN_SETTINGS, false) == true) {
            currentRoute = WaymarkRoute.SETTINGS
        }

        setContent {
            WaymarkTheme {
                val state by viewModel.uiState.collectAsState()

                BackHandler(enabled = currentRoute != WaymarkRoute.HOME) {
                    currentRoute = if (currentRoute == WaymarkRoute.DEVICE_LABELS ||
                        currentRoute == WaymarkRoute.FOLDER_PICKER
                    ) {
                        WaymarkRoute.SETTINGS
                    } else {
                        WaymarkRoute.HOME
                    }
                }

                when (currentRoute) {
                    WaymarkRoute.HOME -> HomeScreen(
                        state = state,
                        onStartSlideshow = { currentRoute = WaymarkRoute.SLIDESHOW },
                        onOpenSettings = { currentRoute = WaymarkRoute.SETTINGS },
                        onOpenDeviceLabels = { currentRoute = WaymarkRoute.DEVICE_LABELS },
                        onRescanUsb = { viewModel.rescanActiveFolder() },
                        onRequestStoragePermission = { requestStorageAccess() }
                    )

                    WaymarkRoute.SLIDESHOW -> StandaloneSlideshowScreen(
                        settings = state.settings,
                        viewModel = viewModel,
                        onOpenFullSettings = { currentRoute = WaymarkRoute.SETTINGS },
                        onExit = { currentRoute = WaymarkRoute.HOME }
                    )

                    WaymarkRoute.SETTINGS -> SettingsScreen(
                        state = state,
                        viewModel = viewModel,
                        onOpenDeviceLabels = { currentRoute = WaymarkRoute.DEVICE_LABELS },
                        onOpenFolderPicker = { currentRoute = WaymarkRoute.FOLDER_PICKER },
                        onBack = { currentRoute = WaymarkRoute.HOME }
                    )

                    WaymarkRoute.DEVICE_LABELS -> DeviceLabelsScreen(
                        state = state,
                        viewModel = viewModel,
                        onBack = { currentRoute = WaymarkRoute.SETTINGS }
                    )

                    WaymarkRoute.FOLDER_PICKER -> FolderPickerScreen(
                        state = state,
                        viewModel = viewModel,
                        onFolderConfirmed = { path ->
                            viewModel.selectFolder(path)
                            currentRoute = WaymarkRoute.SETTINGS
                        },
                        onBack = { currentRoute = WaymarkRoute.SETTINGS }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_OPEN_SETTINGS, false)) {
            currentRoute = WaymarkRoute.SETTINGS
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshSystemState()
    }

    private fun requestStorageAccess() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            val intent = runCatching {
                Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:$packageName")
                }
            }.getOrElse {
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            }

            val launched = runCatching {
                startActivity(intent)
                true
            }.getOrDefault(false)

            if (launched) return
        }

        val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        legacyPermissionLauncher.launch(permission)
    }

    companion object {
        const val EXTRA_OPEN_SETTINGS = "open_settings"
    }
}
