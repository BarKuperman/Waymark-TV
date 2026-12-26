package com.waymark.tv.data.usb

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import androidx.core.content.ContextCompat
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.io.File

data class StorageRoot(
    val label: String,
    val path: String,
    val isRemovable: Boolean
)

class UsbVolumeScanner(private val context: Context) {

    fun hasStorageAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager() ||
                hasLegacyMediaPermission()
        } else {
            hasLegacyMediaPermission()
        }
    }

    private fun hasLegacyMediaPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_IMAGES
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun getStorageRoots(): List<StorageRoot> {
        val roots = linkedMapOf<String, StorageRoot>()
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager

        for (volume in storageManager.storageVolumes) {
            if (volume.state != Environment.MEDIA_MOUNTED &&
                volume.state != Environment.MEDIA_MOUNTED_READ_ONLY
            ) continue

            val dir = resolveVolumeDirectory(volume) ?: continue
            if (!dir.exists() || !dir.isDirectory) continue

            val label = volume.getDescription(context)?.takeIf { it.isNotBlank() }
                ?: if (volume.isRemovable) "USB Drive (${dir.name})" else "Internal Storage"

            roots[dir.absolutePath] = StorageRoot(
                label = label,
                path = dir.absolutePath,
                isRemovable = volume.isRemovable
            )
        }

        // Fallback scan of /storage/* for TV boxes that don't expose volume.directory cleanly
        val storageDir = File("/storage")
        storageDir.listFiles()?.forEach { child ->
            if (child.isDirectory &&
                child.name != "emulated" &&
                child.name != "self" &&
                child.canRead() &&
                !roots.containsKey(child.absolutePath)
            ) {
                roots[child.absolutePath] = StorageRoot(
                    label = "USB Drive (${child.name})",
                    path = child.absolutePath,
                    isRemovable = true
                )
            }
        }

        // Removable USB drives first, then internal storage
        return roots.values.sortedWith(
            compareByDescending<StorageRoot> { it.isRemovable }.thenBy { it.label }
        )
    }

    fun getPreferredUsbRoot(): StorageRoot? {
        val all = getStorageRoots()
        return all.firstOrNull { it.isRemovable } ?: all.firstOrNull()
    }

    fun listSubdirectories(directoryPath: String): List<File> {
        val dir = File(directoryPath)
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return emptyList()
        return dir.listFiles()
            ?.filter { it.isDirectory && !shouldIgnoreName(it.name) }
            ?.sortedBy { it.name.lowercase() }
            ?: emptyList()
    }

    fun observeUsbEvents(): Flow<List<StorageRoot>> = callbackFlow {
        trySend(getStorageRoots())

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                trySend(getStorageRoots())
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addDataScheme("file")
        }

        ContextCompat.registerReceiver(
            context,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )

        awaitClose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    private fun resolveVolumeDirectory(volume: StorageVolume): File? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return volume.directory
        }
        if (volume.isPrimary) {
            @Suppress("DEPRECATION")
            return Environment.getExternalStorageDirectory()
        }
        val uuid = volume.uuid
        if (!uuid.isNullOrBlank()) {
            val candidate = File("/storage/$uuid")
            if (candidate.exists()) return candidate
        }
        return runCatching {
            val method = StorageVolume::class.java.getMethod("getPathFile")
            method.invoke(volume) as? File
        }.getOrNull()
    }

    companion object {
        private val SUPPORTED_EXTENSIONS = setOf("jpg", "jpeg", "heic", "heif", "png", "webp")
        private val IGNORED_DIR_NAMES = setOf(
            "System Volume Information",
            "LOST.DIR",
            "\$RECYCLE.BIN",
            "Android"
        )

        fun isSupportedPhotoFile(file: File): Boolean {
            if (!file.isFile) return false
            val name = file.name
            if (shouldIgnoreName(name)) return false
            val ext = file.extension.lowercase()
            return ext in SUPPORTED_EXTENSIONS
        }

        fun shouldIgnoreName(name: String): Boolean {
            return name.startsWith(".") || name in IGNORED_DIR_NAMES
        }
    }
}
