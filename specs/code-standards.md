# LanDropX — Code Standards & Engineering Constraints

## 1. Kotlin, SDK & Gradle Standards
- **Language:** Kotlin (official Kotlin coding conventions, explicit visibility on public APIs, immutable `val` by default).
- **SDK Targets (`gradle/libs.versions.toml`):**
  - `minSdk = 26` (Android 8.0)
  - `compileSdk = 35` (Android 15)
  - `targetSdk = 35` (Verify Play Store annual targetSdk policy before release)
  - `jvmTarget = "17"`
- **APK Size Optimization (`release` buildType):**
  - `isMinifyEnabled = true`
  - `isShrinkResources = true`
  - Enable `android.nonTransitiveRClass=true` and `android.enableR8.fullMode=true` (via `gradle.properties`).
  - Strip duplicate `META-INF/{AL2.0,LGPL2.1,DEPENDENCIES}` in `packaging.resources.excludes`.

## 2. Dependency Policy (Zero-Bloat Gate)
### Approved Libraries
- `androidx.core:core-ktx`, `androidx.activity:activity-compose`, `androidx.lifecycle:lifecycle-runtime-ktx`, `androidx.lifecycle:lifecycle-viewmodel-compose`
- Minimal Jetpack Compose BOM (`compose.ui`, `compose.foundation`, `compose.material3`)
- `org.jetbrains.kotlinx:kotlinx-coroutines-android`
- `com.google.zxing:core` (QR code encoding/decoding core only)
- Optional Phase 3/4 QR scan: `androidx.camera:camera-{core,camera2,lifecycle,view}` (only if camera scan enabled)
- Optional Phase 4 Ad slot: Google Mobile Ads SDK isolated behind `AdSlotProvider`
- Test: `junit:junit`, `org.jetbrains.kotlinx:kotlinx-coroutines-test`

### Strictly Banned Libraries
- `material-icons-extended` (use custom Lucide vector drawables only)
- Heavy networking/server stacks: Ktor Server, Netty, NanoHTTPD, Retrofit, OkHttp
- Reflection JSON/DI frameworks: Gson, Moshi, Jackson, Dagger, Hilt, Koin
- Image loading bloat: Glide, Fresco, Picasso (use native `BitmapFactory`/`ThumbnailUtils` with bounded `inSampleSize`)
- RxJava / Guava / ML Kit / TensorFlow Lite

## 3. Memory, Streaming & I/O Rules
1. **Zero Whole-File Memory Buffering:** `File.readBytes()`, `InputStream.readBytes()`, and `ByteArrayOutputStream` for file payloads are **banned**.
2. **Bounded Chunk Buffers:** Allocate fixed chunk buffers (`64 KB`–`256 KB`) per active transfer stream; reuse the buffer across loop iterations.
3. **Resource Closing:** Wrap every `Socket`, `ServerSocket`, `InputStream`, `OutputStream`, `Cursor`, and `ParcelFileDescriptor` in `.use { ... }`.
4. **Atomic / Clean Partial Cleanup:**
   - Write incoming files to `.part` or `MediaStore` `IS_PENDING = 1`.
   - On cancellation or exception, delete incomplete `.part` / pending `MediaStore` row inside `finally`, then rethrow `CancellationException`.
5. **Main Thread Protection:** All file, socket, `PackageManager`, and bitmap decode calls MUST run on `Dispatchers.IO` or `Dispatchers.Default`.

## 4. Concurrency, Power & Network Hygiene
- Use structured concurrency (`CoroutineScope(SupervisorJob() + Dispatchers.IO)` owned by Service/ViewModel); **never** use `GlobalScope`.
- Acquire `WifiManager.MulticastLock` *only* during active discovery and release in `finally`.
- If `PowerManager.PARTIAL_WAKE_LOCK` is held during large background transfers, always pass a bounded timeout and release immediately when the transfer ends.
- Set explicit socket timeouts (`soTimeout`, `connectTimeout`) so dead peers fail cleanly within seconds instead of leaking threads.
- **No Unbounded Loops:** Throttle UI progress emissions (`>= 150 ms` interval or `>= 512 KB` delta) so Compose UI never drops frames on low-end CPUs.

## 5. Security, Path Safety & Smart Text Guardrails
- **Path Traversal Prevention:** Sanitize every incoming filename from Phone-to-Phone or Laptop Upload before writing (`substringAfterLast('/')`, `substringAfterLast('\\')`, strip `..`, null bytes, control chars, enforce safe fallback name like `file_<timestamp>`).
- **Header & Text Bounds:**
  - Maximum control JSON frame size: `64 KB`.
  - Maximum HTTP request header size: `16 KB`.
  - Maximum smart-text message length: `16 KB` (`16_384` chars).
- **ReDoS-Safe Regexes:** All Smart Text regexes must avoid nested quantifiers (`(a+)+`), run on pre-bounded strings (`<= 16 KB`), and be pure Kotlin with unit tests covering adversarial inputs.
- **Safe Intents:**
  - Detected Phone Numbers MUST launch `Intent(Intent.ACTION_DIAL)` (never `ACTION_CALL` — avoids `CALL_PHONE` dangerous permission).
  - Detected URLs MUST validate `http`/`https` scheme before `Intent(Intent.ACTION_VIEW)` (block `javascript:`, `file:`, `intent:` schemes).

## 6. Play Store & Runtime Permission Compliance
- **Banned Permissions:** NEVER declare `MANAGE_EXTERNAL_STORAGE` or `QUERY_ALL_PACKAGES`.
- **Approved Manifest Permissions:**
  - `INTERNET` (required by Android OS to open local `ServerSocket`/Wi-Fi sockets)
  - `ACCESS_NETWORK_STATE`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE`
  - `NEARBY_WIFI_DEVICES` (`android:usesPermissionFlags="neverForLocation"`, API 33+)
  - `ACCESS_COARSE_LOCATION` & `ACCESS_FINE_LOCATION` (`android:maxSdkVersion="32"`, requested *only* when user starts Phone-to-Phone discovery on API <= 32, with manual IP fallback if denied)
  - `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK` (bounded partial wake lock during active transfers)
  - `POST_NOTIFICATIONS` (API 33+, requested when starting transfer/server)
  - `WRITE_EXTERNAL_STORAGE` (`android:maxSdkVersion="28"`)
  - Optional `CAMERA` (requested *only* if user taps QR Scanner, with immediate IP/PIN fallback if denied)
- **APK Sharing Compliance:** Use `<queries>` for `ACTION_MAIN` + `CATEGORY_LAUNCHER` to list shareable user apps, plus SAF `.apk` document picker fallback.
- **Contextual Prompts Only:** Never request runtime permissions on cold app launch; request only when the user invokes the feature needing it.

## 7. Pure Engine Boundary & Testing Gate
- Files in `com.landropx.engine.*` MUST NOT import `android.*` or `androidx.*` (enables instant JVM unit testing in CI without Robolectric).
- Required JVM unit tests per feature:
  - Protocol frame serialization/deserialization & corruption/size-limit rejection
  - Chunked stream copy & cancellation cleanup
  - Multipart HTTP boundary parser (chunked splits across boundaries, path traversal sanitization)
  - Smart Text regex detector (OTP, Phone, URL, normal non-matching prose, edge cases)
  - Trusted Device matching & serialization
- Every phase must maintain green `./gradlew testDebugUnitTest lintDebug assembleDebug` in CI.
