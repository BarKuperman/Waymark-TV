package com.waymark.tv.data.geo

import org.json.JSONObject
import java.io.File

data class MetadataOverride(
    val location: String? = null,
    val dateLabel: String? = null,
    val deviceName: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null
)

data class FileLocationUpdate(
    val location: String?,
    val latitude: Double? = null,
    val longitude: Double? = null
)

/**
 * Optional reader for `waymark_overrides.json` placed in the active photo folder or USB drive root.
 * Keeps personal device labels and manual location overrides completely outside app source code.
 *
 * Schema:
 * {
 *   "devices": {
 *     "Pixel 8 Pro": "Alex - Pixel 8 Pro",
 *     "ILCE-7M4": "Camera - Sony A7 IV"
 *   },
 *   "files": {
 *     "IMG_0042.JPG": { "location": "Kyoto, Japan", "date": "Aug 2024", "device": "Camera" }
 *   },
 *   "folders": {
 *     "Tuscany 2024": { "location": "Tuscany, Italy" }
 *   }
 * }
 */
class OverridesStore(
    val fileOverrides: Map<String, MetadataOverride> = emptyMap(),
    val folderOverrides: Map<String, MetadataOverride> = emptyMap(),
    val deviceAliases: Map<String, String> = emptyMap(),
    val loadedFromPath: String? = null
) {
    fun resolve(fileName: String, folderName: String): MetadataOverride? {
        val byFile = fileOverrides[fileName.lowercase()]
        val byFolder = folderOverrides[folderName.lowercase()]
        if (byFile == null && byFolder == null) return null
        return MetadataOverride(
            location = byFile?.location ?: byFolder?.location,
            dateLabel = byFile?.dateLabel ?: byFolder?.dateLabel,
            deviceName = byFile?.deviceName ?: byFolder?.deviceName,
            latitude = byFile?.latitude ?: byFolder?.latitude,
            longitude = byFile?.longitude ?: byFolder?.longitude
        )
    }

    fun resolveDeviceAlias(deviceKey: String?): String? {
        val key = deviceKey?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
        return deviceAliases[key]
    }

    companion object {
        const val OVERRIDES_FILE_NAME = "waymark_overrides.json"

        /**
         * Searches for `waymark_overrides.json` in [folderPath] first, then walks up parent
         * directories to [volumeRootPath] (so placing the file either at the USB root or inside
         * a subfolder like `/Photos` always works).
         */
        fun loadFromFolder(folderPath: String?, volumeRootPath: String? = null): OverridesStore {
            val candidates = linkedSetOf<File>()
            if (!folderPath.isNullOrBlank()) {
                var dir: File? = File(folderPath)
                var depth = 0
                while (dir != null && depth < 6) {
                    candidates.add(File(dir, OVERRIDES_FILE_NAME))
                    if (volumeRootPath != null && dir.absolutePath == volumeRootPath) break
                    dir = dir.parentFile
                    depth++
                }
            }
            if (!volumeRootPath.isNullOrBlank()) {
                candidates.add(File(volumeRootPath, OVERRIDES_FILE_NAME))
            }

            for (file in candidates) {
                if (file.exists() && file.isFile && file.canRead()) {
                    val parsed = runCatching {
                        parseJson(file.readText(Charsets.UTF_8), file.absolutePath)
                    }.getOrNull()
                    if (parsed != null) return parsed
                }
            }
            return OverridesStore()
        }

        internal fun parseJson(raw: String, sourcePath: String? = null): OverridesStore {
            val root = JSONObject(raw)
            val filesMap = parseSection(root.optJSONObject("files"))
            val foldersMap = parseSection(root.optJSONObject("folders"))
            val devicesMap = parseDeviceSection(root.optJSONObject("devices"))
            return OverridesStore(
                fileOverrides = filesMap,
                folderOverrides = foldersMap,
                deviceAliases = devicesMap,
                loadedFromPath = sourcePath
            )
        }

        private fun parseSection(obj: JSONObject?): Map<String, MetadataOverride> {
            if (obj == null) return emptyMap()
            val map = HashMap<String, MetadataOverride>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val item = obj.optJSONObject(key) ?: continue
                map[key.lowercase()] = MetadataOverride(
                    location = item.optString("location").takeIf { it.isNotBlank() },
                    dateLabel = item.optString("date").takeIf { it.isNotBlank() },
                    deviceName = item.optString("device").takeIf { it.isNotBlank() },
                    latitude = if (item.has("lat")) item.optDouble("lat").takeIf { !it.isNaN() } else null,
                    longitude = if (item.has("lon")) item.optDouble("lon").takeIf { !it.isNaN() } else null
                )
            }
            return map
        }

        private fun parseDeviceSection(obj: JSONObject?): Map<String, String> {
            if (obj == null) return emptyMap()
            val map = HashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optString(key).trim()
                if (value.isNotEmpty()) {
                    map[key.trim().lowercase()] = value
                }
            }
            return map
        }

        /**
         * Atomically updates `"files"[fileName]["location"]` in [targetFile] while preserving
         * all existing `"devices"`, `"folders"`, and unrelated file metadata untouched.
         * Passing `null` or blank clears the location override for that file.
         *
         * Returns `true` if successfully written to USB, `false` if storage is read-only/unavailable.
         */
        fun upsertFileLocations(targetFile: File, updates: Map<String, String?>): Boolean {
            return upsertFileLocationEntries(
                targetFile = targetFile,
                updates = updates.mapValues { FileLocationUpdate(it.value) }
            )
        }

        fun upsertFileLocationEntries(
            targetFile: File,
            updates: Map<String, FileLocationUpdate>
        ): Boolean {
            if (updates.isEmpty()) return true
            return runCatching {
                val parent = targetFile.parentFile ?: return@runCatching false
                if (!parent.exists() || !parent.canWrite()) return@runCatching false

                val root = if (targetFile.exists() && targetFile.isFile && targetFile.canRead()) {
                    runCatching { JSONObject(targetFile.readText(Charsets.UTF_8)) }
                        .getOrDefault(JSONObject())
                } else {
                    JSONObject()
                }

                val filesObj = root.optJSONObject("files") ?: JSONObject().also {
                    root.put("files", it)
                }

                val existingKeyByLower = HashMap<String, String>()
                val existingKeys = filesObj.keys()
                while (existingKeys.hasNext()) {
                    val k = existingKeys.next()
                    existingKeyByLower[k.lowercase()] = k
                }

                for ((fileName, update) in updates) {
                    val cleanName = fileName.trim()
                    if (cleanName.isEmpty()) continue
                    val canonicalKey = existingKeyByLower[cleanName.lowercase()] ?: cleanName
                    val trimmedLoc = update.location?.trim()?.takeIf { it.isNotEmpty() }

                    val entry = filesObj.optJSONObject(canonicalKey) ?: JSONObject()
                    if (trimmedLoc != null) {
                        entry.put("location", trimmedLoc)
                        if (update.latitude != null && update.longitude != null) {
                            entry.put("lat", update.latitude)
                            entry.put("lon", update.longitude)
                        }
                        filesObj.put(canonicalKey, entry)
                        existingKeyByLower[cleanName.lowercase()] = canonicalKey
                    } else {
                        entry.remove("location")
                        entry.remove("lat")
                        entry.remove("lon")
                        if (entry.length() == 0) {
                            filesObj.remove(canonicalKey)
                            existingKeyByLower.remove(cleanName.lowercase())
                        } else {
                            filesObj.put(canonicalKey, entry)
                        }
                    }
                }

                val serialized = root.toString(2) + "\n"
                val tmpFile = File(parent, "${targetFile.name}.tmp")
                tmpFile.writeText(serialized, Charsets.UTF_8)
                val renamed = if (targetFile.exists()) {
                    tmpFile.renameTo(targetFile) || run {
                        targetFile.writeText(serialized, Charsets.UTF_8)
                        tmpFile.delete()
                        true
                    }
                } else {
                    tmpFile.renameTo(targetFile) || run {
                        targetFile.writeText(serialized, Charsets.UTF_8)
                        tmpFile.delete()
                        true
                    }
                }
                renamed
            }.getOrDefault(false)
        }
    }
}
