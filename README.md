# Waymark

**Waymark** is a free, open-source 4K photo screensaver and slideshow app for **Android TV** and **Google TV**.

Plug a USB flash drive with your photos into your TV box and turn your living-room TV into a crisp, minimal photo frame — no cloud accounts, no compression, and no subscriptions.

## What It Does

- **Sharp 4K photos:** Displays your original photos from a USB drive at your TV's full resolution instead of compressed cloud thumbnails.
- **Automatic photo locations:** Reads each photo's GPS data and shows the city and country in English (works offline too, with a built-in worldwide cities list).
- **Clean, toggleable overlays:** Show or hide **Location**, **Date**, **Camera / Phone Name**, and a subtle **Clock** — each independently toggleable from your TV.
- **Custom family device labels:** Turn cryptic phone names into friendly labels like `Alex - Pixel 8 Pro` via a simple file on your USB drive or right from TV Settings.
- **Smart portrait pairing:** Automatically pairs two vertical photos side-by-side (preferring photos from the same trip), or lets you switch to blurred backgrounds or black bars.
- **Smooth motion & shuffle:** Subtle Ken Burns drift, smooth crossfades, and no-repeat shuffling (**Uniform**, **Balanced by Year**, or **Favor Recent**).
- **Screen burn-in protection:** Gently shifts text overlays over time to keep OLED and QLED TVs safe.

## Remote Controls

Works the same way in both **Screensaver Mode** and the **App**:

- **◀ / ▶** — Previous / Next photo
- **OK / Play-Pause** — Pause or resume
- **▲ Up** — Show or hide filename & GPS info
- **▼ Down** — Open **Quick Settings** right over the photo (tag a photo's location — or all untagged photos from the same day — or change speed, shuffle, layout, and overlays live)
- **Back** — Close Quick Settings, or exit the screensaver

## Quick Setup

### 1. Prepare your USB drive
1. Format a USB stick as **FAT32**.
2. Copy your photos onto it (subfolders are scanned automatically).
3. *(Optional)* Add a `waymark_overrides.json` file to the USB root to customize device names or add locations for photos without GPS (see [`waymark_overrides.example.json`](waymark_overrides.example.json)):

```json
{
  "devices": {
    "Pixel 8 Pro": "Alex - Pixel 8 Pro",
    "iPhone 15 Pro": "Sam - iPhone 15 Pro"
  },
  "folders": {
    "Old Scans": {
      "location": "Rome, Italy"
    }
  }
}
```

### 2. Install on Android TV
Download the latest APK from **Releases**, or build it yourself (requires **JDK 17+** and the **Android SDK**):

```bash
./gradlew assembleRelease   # ~3 MB minified release APK
# or ./gradlew assembleDebug for local debugging
```

Enable **Developer Options → USB / Network Debugging** on your Android TV box, then install and set Waymark as your screensaver via ADB:

```bash
adb connect <TV_IP>:5555
adb install -r -g app/build/outputs/apk/release/app-release.apk
adb shell appops set com.waymark.tv MANAGE_EXTERNAL_STORAGE allow
adb shell settings put secure screensaver_components com.waymark.tv/.dream.WaymarkDreamService
adb shell settings put secure screensaver_enabled 1
```

To switch back to your TV's default screensaver anytime:

```bash
adb shell settings delete screensaver_components
```

## Credits

- Offline city names derived from [GeoNames](https://www.geonames.org/) (`cities15000`, CC BY 4.0).
- Online location fallback powered by [OpenStreetMap Nominatim](https://nominatim.org/).
