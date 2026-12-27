# AGENTS.md — Waymark-TV

Guidance for AI coding agents working on **Waymark**, a native **4K Android TV** USB photo screensaver (`DreamService`) and standalone gallery app built with Kotlin, OpenGL ES 2.0, Jetpack Compose for TV, Room, and DataStore.

---

## Project Overview & Tech Stack

- **Package / App ID:** `com.waymark.tv`
- **Targets:** `minSdk = 28` (Android TV 9+), `targetSdk = 35`, `compileSdk = 36`
- **Build Toolchain:** Gradle 8.11.1 (wrapper), AGP 8.9.1, Kotlin 2.1.10, KSP, JDK 17 or JDK 21
- **UI:** Jetpack Compose (`androidx.tv:tv-material:1.0.0` + Material 3) using the **Alpine Ice / Gallery Dark** design system (`WaymarkTheme.kt`)
- **Rendering:** Hardware-accelerated OpenGL ES 2.0 `GLSurfaceView` (`WaymarkPhotoSurfaceView` + `WaymarkGlRenderer`)
- **Storage:** Room SQLite (`WaymarkDatabase`, currently schema v3) + DataStore Preferences (`WaymarkPreferences`) + external USB `waymark_overrides.json`

---

## Directory Structure

```text
app/src/main/
├── assets/
│   └── cities_en.tsv                  # 31,871-city worldwide offline fallback (GeoNames cities15000, excl. PPLX)
├── java/com/waymark/tv/
│   ├── WaymarkApp.kt                  # Manual DI AppContainer (DB, Prefs, Scanner, Indexer, Geocoder, TagRepo)
│   ├── data/
│   │   ├── db/                        # Entities.kt, Daos.kt, WaymarkDatabase.kt (v3 + non-destructive migrations)
│   │   ├── exif/                      # ExifMetadataReader.kt, DeviceNameFormatter.kt (generic hardware decoding only)
│   │   ├── geo/                       # ThreeTierGeocoder.kt, AndroidGeocoderProvider.kt, NominatimClient.kt,
│   │   │                              # PhotonPlaceSearcher.kt, OfflineCityIndex.kt, OverridesStore.kt, LocationTagRepository.kt
│   │   ├── prefs/                     # WaymarkPreferences.kt (WaymarkSettings, PortraitMode, ShuffleMode)
│   │   └── usb/                       # UsbVolumeScanner.kt, PhotoIndexer.kt
│   ├── dream/                         # WaymarkDreamService.kt, DreamLifecycleOwner.kt
│   ├── playback/                      # SlideModels.kt, SlideDeckEngine.kt, PhotoDecoder.kt, SlideshowController.kt
│   ├── render/                        # PhotoTransformMath.kt, WaymarkGlRenderer.kt, WaymarkPhotoSurfaceView.kt
│   └── ui/
│       ├── MainActivity.kt            # Leanback TV entry point & route navigation
│       ├── MainViewModel.kt           # Dashboard, settings, USB & device label state
│       ├── theme/WaymarkTheme.kt      # Alpine Ice color tokens & WaymarkPillSwitch
│       ├── overlay/                   # SlideshowOverlay.kt, QuickSettingsSheet.kt, LocationTagSheet.kt
│       └── screens/                   # HomeScreen.kt, SettingsScreen.kt, DeviceLabelsScreen.kt,
│                                      # FolderPickerScreen.kt, StandaloneSlideshowScreen.kt
└── res/xml/waymark_dream_info.xml     # DreamService metadata pointing settingsActivity to MainActivity
app/src/test/java/com/waymark/tv/      # JVM unit tests (EXIF, Deck, Geocoder, Tagging, Transform Math)
.github/workflows/release.yml          # Tag (`v*`) & manual workflow_dispatch release APK publisher
```

---

## Build, Test & Release Commands

Always run unit tests and verify compilation before finishing any code change:

```bash
# Run all JVM unit tests
./gradlew testDebugUnitTest

# Build unminified debug APK (~55 MB)
./gradlew assembleDebug

# Build R8-minified, resource-shrunk release APK (~3 MB) + run lintVitalRelease
./gradlew assembleRelease
```

On Windows PowerShell, use `.\gradlew.bat` and ensure `JAVA_HOME` points to JDK 17 or JDK 21 (do **not** hardcode machine-specific paths in `gradle.properties`).

### Release Signing
- `app/build.gradle.kts` automatically signs `release` with a real keystore when `KEYSTORE_PATH`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, and `KEY_PASSWORD` environment variables are provided (used by `.github/workflows/release.yml` via GitHub Secrets), and falls back cleanly to the standard debug keystore otherwise.
- Never commit `*.jks`, `*.keystore`, `local.properties`, `*.apk`, or personal `waymark_overrides.json` files (all listed in `.gitignore`).

### Sideloading to Android TV via ADB
```bash
adb connect <TV_IP>:5555
adb install -r -g app/build/outputs/apk/release/app-release.apk
adb shell appops set com.waymark.tv MANAGE_EXTERNAL_STORAGE allow
adb shell settings put secure screensaver_components com.waymark.tv/.dream.WaymarkDreamService
adb shell settings put secure screensaver_enabled 1
```

---

## Critical Engineering Invariants & Android TV Gotchas

### 1. True Native 4K Rendering & Low-RAM Safety
- **Do not replace `WaymarkPhotoSurfaceView` with Compose `Image`:** Many Android TV devices cap the Window/Compose UI layer at 1080p. `WaymarkPhotoSurfaceView` calls `holder.setFixedSize(physicalWidth, physicalHeight)` from `display.mode` so photos render directly at `3840×2160` via `SurfaceFlinger`.
- **2GB RAM TV-box budget:** Always decode photos bounded to display slot dimensions (`3840×2160` single, `1920×2160` per half of paired portraits) using `ImageDecoder.ALLOCATOR_SOFTWARE` (required for `GLUtils.texImage2D`). Immediately call `bitmap.recycle()` after GPU upload and delete outgoing GL textures once crossfades finish.

### 2. Android TV `960 × 540 dp` UI & D-Pad Navigation Rules
- Android TV 16:9 displays typically render Compose inside **`960 × 540 dp`** (`1920×1080` at `320 dpi`). Keep all screens inside safe margins (~`36 dp` horizontal, `26 dp` vertical) and use scrollable lists/grids (`LazyColumn`, `LazyVerticalGrid`, `LazyRow`) so nothing clips vertically.
- **No bouncy 1.1× focus zoom in tight panels:** `androidx.tv.material3.Surface` scales to `1.1f` on focus by default, which clips borders inside drawers and horizontal rows. Explicitly pass `scale = ClickableSurfaceDefaults.scale(focusedScale = 1.0f)` inside panels, lists, and chips.
- **Always match `androidx.tv.material3` `Text`/`Icon` inside TV `Surface`:** `androidx.tv.material3.Surface` updates `androidx.tv.material3.LocalContentColor`, not `androidx.compose.material3.LocalContentColor`. Using Compose Material 3 `Text`/`Icon` inside TV `Surface` without an explicit `color`/`tint` silently renders black text on dark surfaces. Use `androidx.tv.material3.Text` and `androidx.tv.material3.Icon` inside TV surfaces, and keep both Material 3 and TV Material 3 dark schemes wrapped in `WaymarkTheme`.
- **Fill height inside fixed-height TV `Surface` buttons:** `androidx.tv.material3.Surface` aligns its content to `TopStart` without propagating min height to smaller children. Whenever a TV `Surface` has a fixed `.height(...)`, add `.fillMaxHeight()` (or `.fillMaxSize()`) on its inner `Row`/`Column`/`Box` so button labels and icons stay vertically centered instead of shifting to the top edge.
- **Use `WaymarkPillSwitch`** (slim `38×22 dp`) instead of Material3 `Switch` in compact panels.
- **Prevent `OutlinedTextField` D-pad focus traps:** On Android TV, Material3 text fields swallow `KEYCODE_DPAD_DOWN` unless intercepted. Always attach `.onPreviewKeyEvent` to route `DPAD_DOWN` / `DPAD_RIGHT` explicitly and hide/show the IME via `LocalSoftwareKeyboardController`.
- **Avoid stray corner Back buttons in overlay sheets:** Physical TV remotes always have a Back button; stray top-right Back buttons hijack `DPAD_UP` navigation. Rely on `BackHandler` (in Activities) and `TagSheetBackDelegate` (in `DreamService`).
- **Keep focus stable during async refreshes:** Never unmount a focused `LazyRow`/`LazyColumn` to show a spinner while reloading data; update items in place.

### 3. Jetpack Compose & IME inside `DreamService`
- `DreamService` is not a `ComponentActivity`. Always attach `DreamLifecycleOwner` (`LifecycleOwner`, `ViewModelStoreOwner`, `SavedStateRegistryOwner`) to both `window.decorView` and `ComposeView`.
- Clear `WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM` and `FLAG_NOT_FOCUSABLE` on the Dream window in `onAttachedToWindow()` so Android TV's on-screen keyboard can appear over the screensaver during location search.
- In `WaymarkDreamService.dispatchKeyEvent`, consume **both** `ACTION_DOWN` and `ACTION_UP` for handled keys; letting an unhandled `ACTION_UP` fall through can dismiss the DreamService.
- Auto-pause the slideshow advance timer via `controller.setMenuOpen(true)` whenever `QuickSettingsSheet` or `LocationTagSheet` is open, without toggling the user's manual pause state.

### 4. USB Storage, `waymark_overrides.json` & Privacy
- **Do not rely on `ACTION_OPEN_DOCUMENT_TREE`:** Many Android TV builds omit `DocumentsUI`. Use `UsbVolumeScanner` (`StorageManager` + `MANAGE_EXTERNAL_STORAGE`) and the built-in D-pad `FolderPickerScreen`.
- **Zero personal data in source code:** Keep personal names, owner-to-device mappings, local paths, and personal photo overrides strictly out of the repository. `DeviceNameFormatter` must only contain generic hardware model decoding; personalized labels belong in `waymark_overrides.json` on the USB drive or TV DataStore.
- **Atomic JSON updates:** Always write location tags via `OverridesStore.upsertFileLocationEntries(...)` so `"devices"`, `"folders"`, and unrelated `"files"` fields are preserved and read-only USB drives fail gracefully (`false`) without crashing.

### 5. Database Migrations & Extensibility
- Any schema change to `PhotoEntity` or `GeoCacheEntity` **must** add a non-destructive `Migration` in `WaymarkDatabase.kt` so existing users never lose their `geo_cache`, `lastShownAt` shuffle progress, or `manualLocation` tags.
- `PhotoIndexer` must preserve `lastShownAt` and `manualLocation` whenever re-indexing modified or migrated files.
- Preserve exact raw `latitude` and `longitude` across `PhotoEntity`, `MetadataOverride`, and `PhotoDisplayInfo`, and keep `SlideshowOverlay`'s `miniMapSlot` composable hook intact for future mini-map support.

---

## Testing Expectations

- Add unit tests under `app/src/test/java/com/waymark/tv/` for pure logic (EXIF parsing/formatting, shuffle & portrait pairing, geocoding fallback chains, Photon/Overrides JSON parsing & writing, OpenGL transform math).
- `app/build.gradle.kts` includes `testImplementation("org.json:json:20240303")` so `org.json.JSONObject` works in JVM unit tests without Robolectric.
- Verify real-asset tests against `app/src/main/assets/cities_en.tsv` when changing offline city lookup or search behavior.
