package com.waymark.tv.data.exif

/**
 * Formats raw EXIF Make + Model tags into clean, universal camera/phone names.
 * Contains only generic hardware model decoding — personalized owner labels live
 * in `waymark_overrides.json` on the USB drive and/or TV Settings DataStore.
 */
object DeviceNameFormatter {

    private val generalModelAliasMap: Map<String, String> = mapOf(
        // OnePlus
        "HD1900" to "OnePlus 7T",
        "HD1905" to "OnePlus 7T",
        "HD1901" to "OnePlus 7T",
        "HD1903" to "OnePlus 7T",
        "ONEPLUS HD1900" to "OnePlus 7T",
        "ONEPLUS HD1905" to "OnePlus 7T",
        "KB2005" to "OnePlus 8T",
        "KB2003" to "OnePlus 8T",
        "KB2001" to "OnePlus 8T",
        "KB2000" to "OnePlus 8T",
        "ONEPLUS KB2005" to "OnePlus 8T",
        // LG
        "LG-D855" to "LG G3",
        "LG ELECTRONICS LG-D855" to "LG G3",
        "LG-H870" to "LG G6",
        "LG ELECTRONICS LG-H870" to "LG G6",
        // Samsung legacy
        "GT-I8150T" to "Galaxy W",
        "GT-I8150" to "Galaxy W",
        "SAMSUNG GT-I8150T" to "Galaxy W",
        // Sony cameras
        "ILCE-7M4" to "Sony A7 IV",
        "ILCE-7M3" to "Sony A7 III",
        "ILCE-7RM5" to "Sony A7R V",
        "ILCE-7RM4" to "Sony A7R IV",
        "ILCE-7C" to "Sony A7C",
        "ILCE-7CM2" to "Sony A7C II",
        "ILCE-6700" to "Sony A6700",
        "ILCE-6400" to "Sony A6400",
        "DSC-RX100M7" to "Sony RX100 VII",
        "ZV-E10" to "Sony ZV-E10"
    )

    private val samsungPrefixMap: List<Pair<String, String>> = listOf(
        "SM-S948" to "Galaxy S26 Ultra",
        "SM-S946" to "Galaxy S26+",
        "SM-S941" to "Galaxy S26",
        "SM-S938" to "Galaxy S25 Ultra",
        "SM-S936" to "Galaxy S25+",
        "SM-S931" to "Galaxy S25",
        "SM-S928" to "Galaxy S24 Ultra",
        "SM-S926" to "Galaxy S24+",
        "SM-S921" to "Galaxy S24",
        "SM-S721" to "Galaxy S24 FE",
        "SM-S918" to "Galaxy S23 Ultra",
        "SM-S916" to "Galaxy S23+",
        "SM-S911" to "Galaxy S23",
        "SM-S711" to "Galaxy S23 FE",
        "SM-S908" to "Galaxy S22 Ultra",
        "SM-S906" to "Galaxy S22+",
        "SM-S901" to "Galaxy S22",
        "SM-G998" to "Galaxy S21 Ultra",
        "SM-G996" to "Galaxy S21+",
        "SM-G991" to "Galaxy S21",
        "SM-G990" to "Galaxy S21 FE",
        "SM-G988" to "Galaxy S20 Ultra",
        "SM-G986" to "Galaxy S20+",
        "SM-G981" to "Galaxy S20",
        "SM-G980" to "Galaxy S20",
        "SM-G781" to "Galaxy S20 FE",
        "SM-G780" to "Galaxy S20 FE",
        "SM-F966" to "Galaxy Z Fold7",
        "SM-F956" to "Galaxy Z Fold6",
        "SM-F946" to "Galaxy Z Fold5",
        "SM-F936" to "Galaxy Z Fold4",
        "SM-F766" to "Galaxy Z Flip7",
        "SM-F741" to "Galaxy Z Flip6",
        "SM-F731" to "Galaxy Z Flip5",
        "SM-F721" to "Galaxy Z Flip4",
        "SM-N986" to "Galaxy Note20 Ultra",
        "SM-N985" to "Galaxy Note20 Ultra",
        "SM-N981" to "Galaxy Note20",
        "SM-A556" to "Galaxy A55",
        "SM-A546" to "Galaxy A54",
        "SM-A536" to "Galaxy A53",
        "SM-A528" to "Galaxy A52s",
        "SM-A525" to "Galaxy A52",
        "SM-A356" to "Galaxy A35",
        "SM-A346" to "Galaxy A34"
    )

    private val brandNormalization: Map<String, String> = mapOf(
        "SAMSUNG" to "Samsung",
        "SONY" to "Sony",
        "NIKON CORPORATION" to "Nikon",
        "FUJIFILM" to "Fujifilm",
        "OLYMPUS CORPORATION" to "Olympus",
        "OLYMPUS IMAGING CORP." to "Olympus",
        "OM DIGITAL SOLUTIONS" to "OM System",
        "PANASONIC" to "Panasonic",
        "LEICA CAMERA AG" to "Leica",
        "RICOH IMAGING COMPANY, LTD." to "Ricoh",
        "HASSELBLAD" to "Hasselblad",
        "XIAOMI" to "Xiaomi",
        "ONEPLUS" to "OnePlus",
        "LG ELECTRONICS" to "LG",
        "HUAWEI" to "Huawei",
        "MOTOROLA" to "Motorola",
        "DJI" to "DJI",
        "GOPRO" to "GoPro"
    )

    private val selfSufficientModelPrefixes = listOf(
        "iPhone", "iPad", "Pixel", "Galaxy", "HERO", "Osmo", "Mavic", "Mini "
    )

    fun cleanRawModel(rawModel: String?): String? = clean(rawModel)

    fun format(rawMake: String?, rawModel: String?): String? {
        val make = clean(rawMake)
        val model = clean(rawModel)

        if (model.isNullOrEmpty() && make.isNullOrEmpty()) return null
        if (model.isNullOrEmpty()) return normalizeBrand(make!!)

        val upperModel = model.uppercase()

        // 1. Check general known model aliases (OnePlus, LG, Sony, etc.)
        generalModelAliasMap[upperModel]?.let { return it }

        // 2. Check Samsung SM-* marketing table
        if (upperModel.startsWith("SM-")) {
            samsungPrefixMap.firstOrNull { (prefix, _) -> upperModel.startsWith(prefix) }
                ?.let { return it.second }
        }

        // 3. Self-sufficient model names (iPhone, Pixel, Galaxy, etc.)
        if (selfSufficientModelPrefixes.any { model.startsWith(it, ignoreCase = true) }) {
            return model
        }

        if (make.isNullOrEmpty()) return model

        val normalizedMake = normalizeBrand(make)

        // 4. Avoid duplicating brand if model already starts with make (e.g. "Canon EOS R6")
        if (model.startsWith(normalizedMake, ignoreCase = true) ||
            model.startsWith(make, ignoreCase = true)
        ) {
            return model
        }

        // 5. Special case: Apple / Google models with clean names
        if (normalizedMake.equals("Apple", ignoreCase = true) ||
            normalizedMake.equals("Google", ignoreCase = true)
        ) {
            return model
        }

        return "$normalizedMake $model"
    }

    /**
     * Normalizes a previously stored device string into its clean generic hardware name
     * (e.g. "OnePlus HD1900" -> "OnePlus 7T") without applying any hardcoded personal names.
     */
    fun normalizeGenericName(storedName: String?): String? {
        val cleaned = clean(storedName) ?: return null
        return generalModelAliasMap[cleaned.uppercase()] ?: cleaned
    }

    /**
     * Resolves the final display name for a photo using:
     *  1. Per-file/folder override (if set)
     *  2. TV Settings custom label (when [useCustomLabels] is enabled)
     *  3. USB `waymark_overrides.json` device alias (when [useCustomLabels] is enabled)
     *  4. Generic cleaned hardware name
     *
     * Matching checks [rawModel] first (so e.g. HD1900 and HD1905 can map to different people),
     * then [storedDeviceName], then the generic normalized name.
     */
    fun resolveDisplayName(
        rawModel: String?,
        storedDeviceName: String?,
        useCustomLabels: Boolean,
        settingsAliases: Map<String, String>,
        usbAliases: Map<String, String>
    ): String? {
        val generic = normalizeGenericName(storedDeviceName) ?: format(null, rawModel)
        if (!useCustomLabels) return generic

        val candidateKeys = buildList {
            clean(rawModel)?.let { add(it.lowercase()) }
            clean(storedDeviceName)?.let { add(it.lowercase()) }
            generic?.let { add(it.lowercase()) }
        }

        for (key in candidateKeys) {
            settingsAliases[key]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        for (key in candidateKeys) {
            usbAliases[key]?.takeIf { it.isNotBlank() }?.let { return it }
        }
        return generic
    }

    private fun normalizeBrand(make: String): String {
        return brandNormalization[make.uppercase()] ?: make
    }

    private fun clean(value: String?): String? {
        return value
            ?.replace("\u0000", "")
            ?.trim()
            ?.replace(Regex("\\s+"), " ")
            ?.takeIf { it.isNotEmpty() && !it.equals("unknown", ignoreCase = true) }
    }
}
