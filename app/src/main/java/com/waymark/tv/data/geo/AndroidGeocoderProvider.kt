package com.waymark.tv.data.geo

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Primary online reverse-geocoder using Android's built-in Geocoder (Google Play Services
 * on certified Android TV devices), forced to Locale.ENGLISH.
 */
class AndroidGeocoderProvider(
    private val context: Context,
    private val timeoutMs: Long = 4_000L
) : ReverseGeocodeProvider {

    override suspend fun reverseGeocode(latitude: Double, longitude: Double): String? {
        if (!Geocoder.isPresent()) return null

        val address = withTimeoutOrNull(timeoutMs) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val geocoder = Geocoder(context, Locale.ENGLISH)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        suspendCancellableCoroutine<Address?> { cont ->
                            geocoder.getFromLocation(
                                latitude,
                                longitude,
                                1,
                                object : Geocoder.GeocodeListener {
                                    override fun onGeocode(addresses: MutableList<Address>) {
                                        if (cont.isActive) cont.resume(addresses.firstOrNull())
                                    }

                                    override fun onError(errorMessage: String?) {
                                        if (cont.isActive) cont.resume(null)
                                    }
                                }
                            )
                        }
                    } else {
                        @Suppress("DEPRECATION")
                        geocoder.getFromLocation(latitude, longitude, 1)?.firstOrNull()
                    }
                }.getOrNull()
            }
        } ?: return null

        val city = address.locality
            ?: address.subAdminArea
            ?: address.featureName?.takeIf { !it.matches(Regex("^\\d+.*")) }
        val region = address.adminArea
        val country = address.countryName
        return PlaceNameFormatter.format(city, region, country)
    }
}
