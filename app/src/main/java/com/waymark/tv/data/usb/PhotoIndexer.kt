package com.waymark.tv.data.usb

import com.waymark.tv.data.db.PhotoDao
import com.waymark.tv.data.db.PhotoEntity
import com.waymark.tv.data.exif.ExifMetadataReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

data class ScanStatus(
    val isScanning: Boolean = false,
    val scannedCount: Int = 0,
    val totalFound: Int = 0,
    val activeFolder: String? = null,
    val errorMessage: String? = null
)

class PhotoIndexer(
    private val photoDao: PhotoDao
) {
    private val mutex = Mutex()
    private val _status = MutableStateFlow(ScanStatus())
    val status: StateFlow<ScanStatus> = _status.asStateFlow()

    suspend fun indexFolder(rootPath: String): Int = mutex.withLock {
        withContext(Dispatchers.IO) {
            val root = File(rootPath)
            if (!root.exists() || !root.isDirectory || !root.canRead()) {
                _status.value = ScanStatus(
                    isScanning = false,
                    activeFolder = rootPath,
                    errorMessage = "Folder not accessible: $rootPath"
                )
                return@withContext 0
            }

            _status.value = ScanStatus(isScanning = true, activeFolder = rootPath)

            val discoveredFiles = collectPhotoFiles(root)
            val discoveredByPath = discoveredFiles.associateBy { it.absolutePath }

            val existing = photoDao.getAll().associateBy { it.path }

            // Remove stale entries (deleted files or files outside newly chosen folder)
            val stalePaths = existing.keys.filter { it !in discoveredByPath }
            if (stalePaths.isNotEmpty()) {
                stalePaths.chunked(500).forEach { chunk ->
                    photoDao.deleteByPaths(chunk)
                }
            }

            // Identify new, modified, or pre-migration (missing rawDeviceModel) files
            val toScan = discoveredFiles.filter { file ->
                val prev = existing[file.absolutePath]
                prev == null ||
                    prev.fileSize != file.length() ||
                    prev.lastModified != file.lastModified() ||
                    (prev.rawDeviceModel == null && prev.deviceName != null)
            }

            val total = discoveredFiles.size
            var processed = total - toScan.size
            _status.value = ScanStatus(
                isScanning = true,
                scannedCount = processed,
                totalFound = total,
                activeFolder = rootPath
            )

            val batch = ArrayList<PhotoEntity>(100)
            for (file in toScan) {
                val entity = ExifMetadataReader.read(file)
                if (entity != null) {
                    // Preserve lastShownAt and manualLocation if file was updated in place
                    val prev = existing[file.absolutePath]
                    batch.add(
                        entity.copy(
                            lastShownAt = prev?.lastShownAt ?: 0L,
                            manualLocation = prev?.manualLocation
                        )
                    )
                }
                processed++
                if (batch.size >= 80) {
                    photoDao.upsertAll(batch)
                    batch.clear()
                    _status.value = ScanStatus(
                        isScanning = true,
                        scannedCount = processed,
                        totalFound = total,
                        activeFolder = rootPath
                    )
                }
            }

            if (batch.isNotEmpty()) {
                photoDao.upsertAll(batch)
                batch.clear()
            }

            _status.value = ScanStatus(
                isScanning = false,
                scannedCount = total,
                totalFound = total,
                activeFolder = rootPath
            )

            total
        }
    }

    private fun collectPhotoFiles(root: File): List<File> {
        val result = ArrayList<File>(1200)
        val stack = ArrayDeque<File>()
        stack.add(root)

        while (stack.isNotEmpty()) {
            val current = stack.removeLast()
            val children = current.listFiles() ?: continue
            for (child in children) {
                if (UsbVolumeScanner.shouldIgnoreName(child.name)) continue
                if (child.isDirectory) {
                    stack.add(child)
                } else if (UsbVolumeScanner.isSupportedPhotoFile(child)) {
                    result.add(child)
                }
            }
        }
        return result
    }
}
