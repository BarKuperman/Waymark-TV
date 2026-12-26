package com.waymark.tv.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.waymarkDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "waymark_settings"
)

enum class PortraitMode(val displayName: String, val description: String) {
    SIDE_BY_SIDE(
        displayName = "Side-by-Side Pair",
        description = "Pair two vertical photos side-by-side"
    ),
    BLURRED_BACKGROUND(
        displayName = "Blurred Backdrop",
        description = "Center photo over a soft blurred background"
    ),
    BLACK_BARS(
        displayName = "Clean Black Bars",
        description = "Center photo with classic letterbox framing"
    )
}

enum class ShuffleMode(val displayName: String, val description: String) {
    UNIFORM(
        displayName = "Uniform",
        description = "Equal probability across every photo in the library"
    ),
    BALANCED_BY_YEAR(
        displayName = "Balanced by Year",
        description = "Gives each year fairer screen time so big years don't dominate"
    ),
    FAVOR_RECENT(
        displayName = "Favor Recent",
        description = "Shows newer years more frequently while still mixing in older memories"
    )
}

data class WaymarkSettings(
    val selectedFolderPath: String? = null,
    val slideDurationSeconds: Int = 20,
    val kenBurnsEnabled: Boolean = true,
    val shuffleMode: ShuffleMode = ShuffleMode.UNIFORM,
    val portraitMode: PortraitMode = PortraitMode.SIDE_BY_SIDE,
    val preferSameTripPairing: Boolean = true,
    val showLocation: Boolean = true,
    val showDate: Boolean = true,
    val showDeviceName: Boolean = true,
    val useCustomDeviceLabels: Boolean = true,
    val customDeviceAliases: Map<String, String> = emptyMap(),
    val showClock: Boolean = true,
    val use24HourClock: Boolean = true
) {
    companion object {
        val DURATION_OPTIONS = listOf(10, 15, 20, 30, 45, 60)
    }
}

class WaymarkPreferences(private val context: Context) {

    private object Keys {
        val SELECTED_FOLDER = stringPreferencesKey("selected_folder_path")
        val SLIDE_DURATION = intPreferencesKey("slide_duration_seconds")
        val KEN_BURNS = booleanPreferencesKey("ken_burns_enabled")
        val SHUFFLE_MODE = stringPreferencesKey("shuffle_mode")
        val PORTRAIT_MODE = stringPreferencesKey("portrait_mode")
        val SAME_TRIP_PAIRING = booleanPreferencesKey("prefer_same_trip_pairing")
        val SHOW_LOCATION = booleanPreferencesKey("show_location")
        val SHOW_DATE = booleanPreferencesKey("show_date")
        val SHOW_DEVICE_NAME = booleanPreferencesKey("show_device_name")
        val USE_CUSTOM_DEVICE_LABELS = booleanPreferencesKey("use_custom_device_labels")
        val CUSTOM_DEVICE_ALIASES_JSON = stringPreferencesKey("custom_device_aliases_json")
        val SHOW_CLOCK = booleanPreferencesKey("show_clock")
        val USE_24H_CLOCK = booleanPreferencesKey("use_24h_clock")
    }

    val settings: Flow<WaymarkSettings> = context.waymarkDataStore.data.map { prefs ->
        val portraitMode = prefs[Keys.PORTRAIT_MODE]
            ?.let { raw -> PortraitMode.entries.firstOrNull { it.name == raw } }
            ?: PortraitMode.SIDE_BY_SIDE
        val shuffleMode = prefs[Keys.SHUFFLE_MODE]
            ?.let { raw -> ShuffleMode.entries.firstOrNull { it.name == raw } }
            ?: ShuffleMode.UNIFORM
        val aliases = decodeAliasesMap(prefs[Keys.CUSTOM_DEVICE_ALIASES_JSON])

        WaymarkSettings(
            selectedFolderPath = prefs[Keys.SELECTED_FOLDER],
            slideDurationSeconds = prefs[Keys.SLIDE_DURATION] ?: 20,
            kenBurnsEnabled = prefs[Keys.KEN_BURNS] ?: true,
            shuffleMode = shuffleMode,
            portraitMode = portraitMode,
            preferSameTripPairing = prefs[Keys.SAME_TRIP_PAIRING] ?: true,
            showLocation = prefs[Keys.SHOW_LOCATION] ?: true,
            showDate = prefs[Keys.SHOW_DATE] ?: true,
            showDeviceName = prefs[Keys.SHOW_DEVICE_NAME] ?: true,
            useCustomDeviceLabels = prefs[Keys.USE_CUSTOM_DEVICE_LABELS] ?: true,
            customDeviceAliases = aliases,
            showClock = prefs[Keys.SHOW_CLOCK] ?: true,
            use24HourClock = prefs[Keys.USE_24H_CLOCK] ?: true
        )
    }

    suspend fun setSelectedFolderPath(path: String?) {
        context.waymarkDataStore.edit { prefs ->
            if (path.isNullOrBlank()) prefs.remove(Keys.SELECTED_FOLDER)
            else prefs[Keys.SELECTED_FOLDER] = path
        }
    }

    suspend fun setSlideDurationSeconds(seconds: Int) {
        context.waymarkDataStore.edit { it[Keys.SLIDE_DURATION] = seconds.coerceIn(5, 300) }
    }

    suspend fun setKenBurnsEnabled(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.KEN_BURNS] = enabled }
    }

    suspend fun setShuffleMode(mode: ShuffleMode) {
        context.waymarkDataStore.edit { it[Keys.SHUFFLE_MODE] = mode.name }
    }

    suspend fun setPortraitMode(mode: PortraitMode) {
        context.waymarkDataStore.edit { it[Keys.PORTRAIT_MODE] = mode.name }
    }

    suspend fun setPreferSameTripPairing(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.SAME_TRIP_PAIRING] = enabled }
    }

    suspend fun setShowLocation(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.SHOW_LOCATION] = enabled }
    }

    suspend fun setShowDate(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.SHOW_DATE] = enabled }
    }

    suspend fun setShowDeviceName(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.SHOW_DEVICE_NAME] = enabled }
    }

    suspend fun setUseCustomDeviceLabels(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.USE_CUSTOM_DEVICE_LABELS] = enabled }
    }

    suspend fun setCustomDeviceAlias(deviceKey: String, customLabel: String) {
        val normalizedKey = deviceKey.trim().lowercase()
        val trimmedLabel = customLabel.trim()
        if (normalizedKey.isEmpty()) return
        context.waymarkDataStore.edit { prefs ->
            val current = decodeAliasesMap(prefs[Keys.CUSTOM_DEVICE_ALIASES_JSON]).toMutableMap()
            if (trimmedLabel.isEmpty()) {
                current.remove(normalizedKey)
            } else {
                current[normalizedKey] = trimmedLabel
            }
            prefs[Keys.CUSTOM_DEVICE_ALIASES_JSON] = encodeAliasesMap(current)
        }
    }

    suspend fun clearCustomDeviceAlias(deviceKey: String) {
        setCustomDeviceAlias(deviceKey, "")
    }

    suspend fun clearAllCustomDeviceAliases() {
        context.waymarkDataStore.edit { it.remove(Keys.CUSTOM_DEVICE_ALIASES_JSON) }
    }

    suspend fun setShowClock(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.SHOW_CLOCK] = enabled }
    }

    suspend fun setUse24HourClock(enabled: Boolean) {
        context.waymarkDataStore.edit { it[Keys.USE_24H_CLOCK] = enabled }
    }

    companion object {
        private fun decodeAliasesMap(rawJson: String?): Map<String, String> {
            if (rawJson.isNullOrBlank()) return emptyMap()
            return runCatching {
                val obj = JSONObject(rawJson)
                val map = LinkedHashMap<String, String>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    val v = obj.optString(k).trim()
                    if (v.isNotEmpty()) map[k.trim().lowercase()] = v
                }
                map
            }.getOrDefault(emptyMap())
        }

        private fun encodeAliasesMap(map: Map<String, String>): String {
            val obj = JSONObject()
            for ((k, v) in map) {
                obj.put(k, v)
            }
            return obj.toString()
        }
    }
}
