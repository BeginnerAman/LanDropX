# LanDropX v2 — Code, Stack & CI Standards

## §1. Lean Tech Stack (Minimum APK Size)
### §1.1 Allowed Dependencies
- **Language & Async:** Kotlin 2.x, `kotlinx-coroutines-android`, `kotlinx-coroutines-core`.
- **UI (Minimal Compose BOM):** `androidx.compose.ui:ui`, `foundation`, `material3`, `ui-tooling-preview`, `androidx.activity:activity-compose`, `androidx.lifecycle:lifecycle-runtime-compose`, `lifecycle-viewmodel-compose`.
- **AndroidX Core:** `androidx.core:core-ktx`, `androidx.documentfile:documentfile` (optional minimal if needed, prefer direct `ContentResolver` + `DocumentsContract`).
- **QR & Camera (Minimal):**
  - `com.google.zxing:core` (QR encoding + decoding).
  - Minimal CameraX (`camera-core`, `camera-camera2`, `camera-lifecycle`, `camera-view`) with `<uses-feature android:name="android.hardware.camera" android:required="false" />`.
- **Ads (Phase 4 ONLY):** Official Google Mobile Ads SDK isolated behind `AdSlotController` interface; zero initialization or network call prior to Phase 4 or when offline.

### §1.2 Strictly Banned Dependencies & APIs
- **Banned Libraries:** `material-icons-extended`, `Ktor`, `Netty`, `OkHttp`/`Retrofit`, `Gson`, `Moshi`, `Hilt`/`Dagger`, `Koin`, `Glide`/`Coil` (use lightweight bounded native `LruCache` + async `Bitmap` downsampling on `Dispatchers.IO`), `ML Kit` barcode/entity extraction SDKs or heavy NLP libraries, external web CDNs (`assets/web/index.html` must remain 100% offline/zero-CDN), `RxJava`.
- **Banned APIs:**
  - `InputStream.readBytes()`, `File.readBytes()`, `ByteArrayOutputStream` for transfer file payloads.
  - `GlobalScope`, `runBlocking` on Main thread, `Thread.sleep()`.
  - `Modifier.blur()` in Compose.
  - Hardcoding `"wlan0"` as the only valid local Wi-Fi interface.
  - Requiring `NET_CAPABILITY_INTERNET` or `NET_CAPABILITY_VALIDATED`.
  - Emojis anywhere in UI strings, logs visible to user, or notification text.

## §2. SDK, R8 & Play Store Manifest Rules
- **SDK Levels:** `minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`.
- **Release Optimization:**
  - `isMinifyEnabled = true`, `isShrinkResources = true` with `proguard-android-optimize.txt` + app keep rules for CameraX/ZXing/AdMob (Phase 4).
  - Output `.aab` (Play Store) and `.apk` (direct sideload/CI verification).
- **Manifest Permissions (Minimal & Contextual):**
  - Normal: `INTERNET`, `ACCESS_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `WAKE_LOCK`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`.
  - Runtime (Contextual only):
    - `CAMERA`: Requested ONLY when Camera Scanner mode is active; denial offers instant 1-tap **"Switch to QR"** swap.
    - `POST_NOTIFICATIONS` (API 33+): Requested contextually before starting transfer service; transfer still functions if denied.
    - `WRITE_EXTERNAL_STORAGE` (`android:maxSdkVersion="28"`): Only on Android 8–9 for saving to public Downloads/Media folders.
  - **Banned Permissions:** `MANAGE_EXTERNAL_STORAGE`, `QUERY_ALL_PACKAGES`, `CALL_PHONE` (Smart Text uses `Intent.ACTION_DIAL` only), `ACCESS_FINE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`, `READ_MEDIA_IMAGES`/`VIDEO`/`AUDIO` (use System Photo Picker / SAF `ACTION_OPEN_DOCUMENT` instead — zero broad media permissions required!).
  - **APK Install:** `REQUEST_INSTALL_PACKAGES` (paired with Play Store App Permission Declaration for device-to-device file/APK transfer app; user-triggered 1-tap install only).
- **Installed Apps Discovery (`<queries>`):**
  ```xml
  <queries>
      <intent>
          <action android:name="android.intent.action.MAIN" />
          <category android:name="android.intent.category.LAUNCHER" />
      </intent>
  </queries>
  ```
- **Hardware Feature Declarations:**
  - `<uses-feature android:name="android.hardware.camera" android:required="false" />`
  - `<uses-feature android:name="android.hardware.camera.autofocus" android:required="false" />`
  - `<uses-feature android:name="android.hardware.wifi" android:required="true" />`

## §3. Kotlin, Concurrency & Resource Hygiene Standards
- **Dispatcher Injection:** Every repository, engine, and ViewModel accepts explicit `DispatcherProvider` (`io`, `default`, `main`) so JVM unit tests run deterministically with `StandardTestDispatcher` / `UnconfinedTestDispatcher`.
- **Socket & Channel Ownership:** All open `Socket`, `ServerSocket`, `SocketChannel`, `FileChannel`, and `ParcelFileDescriptor` instances MUST be registered in `SocketRegistry` on creation and removed in `finally`. Closing `SocketRegistry` interrupts all blocking transfers synchronously.
- **Locale-Invariant Formatting:** Always pass `Locale.US` when formatting protocol numbers, speeds, and file sizes (`String.format(Locale.US, "%.1f MB/s", ...)`).
- **Zero-Crash Guardrails:** Wrap `ContentResolver`, `PackageManager`, `StatFs`, and `Intent` launches in defensive `runCatching` / explicit error states surfaced cleanly in UI (never uncaught `SecurityException` or `ActivityNotFoundException`).
- **Immutability:** UI state models and scrolling list row models MUST be immutable `@Immutable` / `data class` / `sealed interface` exposed via `StateFlow` with pre-formatted display labels.
- **Feather-Light Compose List Rules (Phase 5):** Every `LazyColumn`/`LazyRow` MUST define stable `key` + `contentType`; hoist `Brush`, `RoundedCornerShape`, `TextStyle`, and static `Modifier` chains outside item composables; NEVER decode `PackageManager.getApplicationIcon` or media thumbnails on Main thread or synchronously in composition (decode async on `Dispatchers.IO`, downsample to target `px`, cache in bounded `LruCache`).
- **HTTP Streaming & ReDoS Safety (Phase 6):** Laptop HTTP uploads MUST stream directly via reusable buffers (`.readBytes()` banned across HTTP too) and abort cleanly on socket-close Cancel; Smart Text regexes MUST be linear/ReDoS-safe and bounded to `<= 16 KB`.

## §4. GitHub Actions Cloud CI Standards
- **Workflow 1: `.github/workflows/ci.yml`** (on `push` and `pull_request`):
  - Runner: `ubuntu-latest`, JDK 17 (`temurin`), `gradle/actions/setup-gradle@v4` (`gradle-version: '8.11.1'`).
  - Steps: `gradle testDebugUnitTest lintDebug assembleDebug --no-daemon --stacktrace`.
  - Fail fast on any compiler warning treated carefully, lint error, or failing test; upload `app/build/outputs/apk/debug/` and test/lint HTML artifacts.
- **Workflow 2: `.github/workflows/release.yml`** (on `v*` tag push or `workflow_dispatch`):
  - Decodes keystore secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`) when configured, runs `gradle testReleaseUnitTest bundleRelease assembleRelease --no-daemon --stacktrace`, and uploads `.aab` and `.apk` artifacts.

## §5. Mandatory Automated Testing Scope
Every phase must include JVM unit tests (`app/src/test/`) verifying:
- **Phase 1:** RFC 1918 IP filter & tablet interface priority, 3-state `LocalNetworkState` transitions (`Off` / `WifiOnNoNetwork` / `Ready`).
- **Phase 2:** QR URI encode/decode, broken-camera role swap invariants (`SENDER` <-> `RECEIVER` preserved), protocol frame serialization, loopback socket zero-copy + fallback transfer, and instant socket-close Cancel latency & cleanup.
- **Phase 3:** Byte-level `.part` resume offset exchange, multi-stream pipelining across multiple files, `CRC32` match/mismatch handling, `StatFs` storage pre-check rejection, and live `QUEUE_ADD` / `QUEUE_SKIP` without session drop.
- **Phase 4:** Throttled notification cadence, wake-lock release guarantees, ad cooldown (`>= 2` transfers, `>= 120s`) & offline `0.dp` collapse logic.
- **Phase 5:** `@Immutable` pre-formatted list model mapping, bounded `AppIconLruCache` eviction/hit invariants & target-`px` downsampling math, plus zero regressions across Phase 1–4 suites.
- **Phase 6:** `LocalHttpServer` port auto-stepping (`8080..8099`), offline `GET /` / `/api/info` / `/api/text` roundtrip (`<= 16 KB` cap + `413` guard), streaming `POST /api/upload` multipart parsing & Cancel cleanup, `GET /api/download/{id}` HTTP `Range` (`206`) byte streaming, `0x50 TEXT_SYNC` TCP frame codec, and `SmartTextEntityDetector` OTP/Phone/URL extraction vs plain-text zero-chip cases.
