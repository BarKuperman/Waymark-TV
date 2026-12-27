package com.waymark.tv

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.waymark.tv.data.db.WaymarkDatabase
import com.waymark.tv.data.geo.AndroidGeocoderProvider
import com.waymark.tv.data.geo.LocationTagRepository
import com.waymark.tv.data.geo.NominatimClient
import com.waymark.tv.data.geo.OfflineCityIndex
import com.waymark.tv.data.geo.PhotonPlaceSearcher
import com.waymark.tv.data.geo.RoomGeoCacheStorage
import com.waymark.tv.data.geo.ThreeTierGeocoder
import com.waymark.tv.data.prefs.WaymarkPreferences
import com.waymark.tv.data.usb.PhotoIndexer
import com.waymark.tv.data.usb.UsbVolumeScanner
import com.waymark.tv.playback.DecodedSlide
import com.waymark.tv.playback.SlideshowController

class AppContainer(private val appContext: Context) {
    val database: WaymarkDatabase by lazy { WaymarkDatabase.getInstance(appContext) }
    val preferences: WaymarkPreferences by lazy { WaymarkPreferences(appContext) }
    val usbVolumeScanner: UsbVolumeScanner by lazy { UsbVolumeScanner(appContext) }
    val photoIndexer: PhotoIndexer by lazy { PhotoIndexer(database.photoDao()) }

    val offlineCityIndex: OfflineCityIndex by lazy { OfflineCityIndex(appContext) }

    val geocoder: ThreeTierGeocoder by lazy {
        ThreeTierGeocoder(
            cache = RoomGeoCacheStorage(database.geoCacheDao()),
            primaryOnline = AndroidGeocoderProvider(appContext),
            secondaryOnline = NominatimClient(),
            offlineFallback = offlineCityIndex,
            isNetworkAvailable = { checkNetworkAvailable(appContext) }
        )
    }

    val locationTagRepository: LocationTagRepository by lazy {
        LocationTagRepository(
            photoDao = database.photoDao(),
            geoCacheDao = database.geoCacheDao(),
            photonSearcher = PhotonPlaceSearcher(),
            offlineCityIndex = offlineCityIndex,
            isNetworkAvailable = { checkNetworkAvailable(appContext) }
        )
    }

    fun createSlideshowController(
        targetWidth: Int,
        targetHeight: Int,
        onDecodedSlideReady: (DecodedSlide) -> Unit
    ): SlideshowController {
        return SlideshowController(
            photoDao = database.photoDao(),
            usbVolumeScanner = usbVolumeScanner,
            photoIndexer = photoIndexer,
            geocoder = geocoder,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            onDecodedSlideReady = onDecodedSlideReady
        )
    }

    private fun checkNetworkAvailable(context: Context): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}

class WaymarkApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    companion object {
        fun containerOf(context: Context): AppContainer {
            return (context.applicationContext as WaymarkApp).container
        }
    }
}
