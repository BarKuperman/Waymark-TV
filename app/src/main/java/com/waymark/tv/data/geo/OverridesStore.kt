package com.waymark.tv.data.geo

import org.json.JSONObject
import java.io.File

data class MetadataOverride(
    val location: String? = null,
    val dateLabel: String? = null,
    val deviceName: String? = null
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
            deviceName = byFile?.deviceName ?: byFolder?.deviceName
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
                    deviceName = item.optString("device").takeIf { it.isNotBlank() }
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
    }
}
