package com.waymark.tv.data.exif

import com.waymark.tv.data.geo.OverridesStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeviceNameFormatterTest {

    @Test
    fun `decodes generic hardware model codes cleanly without personal names`() {
        assertEquals("Pixel 7 Pro", DeviceNameFormatter.format("Google", "Pixel 7 Pro"))
        assertEquals("OnePlus 7T", DeviceNameFormatter.format("OnePlus", "HD1900"))
        assertEquals("OnePlus 7T", DeviceNameFormatter.format("OnePlus", "HD1905"))
        assertEquals("OnePlus 8T", DeviceNameFormatter.format("OnePlus", "KB2005"))
        assertEquals("Galaxy S22+", DeviceNameFormatter.format("samsung", "SM-S906E"))
        assertEquals("Nikon COOLPIX P950", DeviceNameFormatter.format("NIKON CORPORATION", "COOLPIX P950"))
        assertEquals("Galaxy S24+", DeviceNameFormatter.format("samsung", "Galaxy S24+"))
        assertEquals("LG G3", DeviceNameFormatter.format("LG Electronics", "LG-D855"))
        assertEquals("LG G6", DeviceNameFormatter.format("LG Electronics", "LG-H870"))
        assertEquals("Galaxy S24 Ultra", DeviceNameFormatter.format("samsung", "SM-S928B"))
        assertEquals("Galaxy W", DeviceNameFormatter.format("SAMSUNG", "GT-I8150T"))
        assertEquals("Xiaomi Redmi Note 4", DeviceNameFormatter.format("Xiaomi", "Redmi Note 4"))
        assertEquals("iPhone 16", DeviceNameFormatter.format("Apple", "iPhone 16"))
        assertEquals("Sony A7 IV", DeviceNameFormatter.format("SONY", "ILCE-7M4"))
        assertEquals("Canon EOS R6", DeviceNameFormatter.format("Canon", "Canon EOS R6"))
    }

    @Test
    fun `resolves distinct USB aliases for same-model hardware variants via rawModel`() {
        val store = OverridesStore.parseJson(
            """
            {
              "devices": {
                "HD1900": "Alice - OnePlus 7T",
                "HD1905": "Bob - OnePlus 7T",
                "Pixel 7 Pro": "Alice - Pixel 7 Pro"
              }
            }
            """.trimIndent()
        )

        val alicePhone = DeviceNameFormatter.resolveDisplayName(
            rawModel = "HD1900",
            storedDeviceName = "OnePlus 7T",
            useCustomLabels = true,
            settingsAliases = emptyMap(),
            usbAliases = store.deviceAliases
        )
        val bobPhone = DeviceNameFormatter.resolveDisplayName(
            rawModel = "HD1905",
            storedDeviceName = "OnePlus 7T",
            useCustomLabels = true,
            settingsAliases = emptyMap(),
            usbAliases = store.deviceAliases
        )
        assertEquals("Alice - OnePlus 7T", alicePhone)
        assertEquals("Bob - OnePlus 7T", bobPhone)
    }

    @Test
    fun `TV Settings overrides USB file, and useCustomLabels=false falls back to generic model`() {
        val usbAliases = mapOf("pixel 7 pro" to "USB Name - Pixel 7 Pro")
        val tvAliases = mapOf("pixel 7 pro" to "TV Name - Pixel 7 Pro")

        assertEquals(
            "TV Name - Pixel 7 Pro",
            DeviceNameFormatter.resolveDisplayName(
                rawModel = "Pixel 7 Pro",
                storedDeviceName = "Pixel 7 Pro",
                useCustomLabels = true,
                settingsAliases = tvAliases,
                usbAliases = usbAliases
            )
        )

        assertEquals(
            "Pixel 7 Pro",
            DeviceNameFormatter.resolveDisplayName(
                rawModel = "Pixel 7 Pro",
                storedDeviceName = "Pixel 7 Pro",
                useCustomLabels = false,
                settingsAliases = tvAliases,
                usbAliases = usbAliases
            )
        )
    }

    @Test
    fun `handles null, blank, unknown, and trailing NUL bytes gracefully`() {
        assertNull(DeviceNameFormatter.format(null, null))
        assertNull(DeviceNameFormatter.format("  ", "unknown"))
        assertEquals("iPhone 14", DeviceNameFormatter.format("Apple\u0000", "iPhone 14\u0000 "))
        assertEquals("Nikon", DeviceNameFormatter.format("NIKON CORPORATION", null))
    }
}
