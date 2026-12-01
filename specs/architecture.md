# LanDropX — System Architecture

## 1. Architectural Principles
- **Single-Module, Strict Layer Separation:** Keep one Gradle `:app` module for fast cloud CI builds and minimal APK overhead, enforced via clean package boundaries:
  - `engine/` — Pure Kotlin (zero `android.*` imports) protocol framing, chunked streaming, multipart parser, smart-text regex parser, and state machines. Fully JVM unit-testable.
  - `platform/` — Android-specific network binding, NSD/UDP discovery, `WifiInfo` link-speed reader, `MediaStore`/SAF storage I/O, Foreground Service, and optional Ad slot wrapper.
  - `data/` — Local `TrustedDeviceRepository` (`SharedPreferences` + atomic JSON) and ephemeral transfer/text history state.
  - `ui/` — Jetpack Compose screens, Dark Liquid Glass components, ViewModels, and Lucide vector assets.
- **Manual Lightweight DI (`AppContainer`):** Single constructor-injected dependency graph initialized in `Application`; avoids Dagger/Hilt annotation-processing build overhead and APK bloat.

## 2. Lean Technology Stack
| Layer | Choice | Rationale |
|---|---|---|
| Language | Kotlin + Coroutines (`StateFlow`/`SharedFlow`) | Native async, small footprint, zero RxJava bloat |
| UI | Jetpack Compose (minimal BOM: `ui`, `foundation`, `material3`) | Reactive state, clean Liquid Glass theming, R8 tree-shaking |
| Icons | Custom Lucide Vector Drawables (`res/drawable/ic_lucide_*.xml`) | < 30 KB total; avoids 10+ MB `material-icons-extended` |
| Serialization | Built-in `org.json` | 0 KB dependency overhead, no reflection ProGuard risks |
| QR Generation | `com.google.zxing:core` (QR encoder only) | Tiny post-R8 size; 100% offline QR matrix generation |
| QR Scan (Optional) | CameraX minimal (`core`, `camera2`, `lifecycle`, `view`) + `zxing:core` | 100% offline scan without Google Play Services runtime download |
| HTTP Server | Custom Coroutine `ServerSocket` HTTP/1.1 handler | 0 KB third-party server bloat; exact streaming disk upload control |
| Build & CI | Gradle Version Catalog + GitHub Actions (`ubuntu-latest`) | Zero local setup; automated debug APK + signed release AAB |

## 3. Core Subsystems

### 3.1 Network Binding & Adaptive Link Engine (`platform/network`)
- **Active Local Interface Resolution:** Enumerates non-loopback local IPv4 addresses (`192.168.x.x`, `10.x.x.x`, `172.16–31.x.x`), prioritizing active Wi-Fi or SoftAP/Hotspot interfaces.
- **Prevent Cellular Hijacking:** When Wi-Fi has no internet, Android routes generic sockets over cellular unless bound. All outbound discovery/transfer sockets bind explicitly via `ConnectivityManager` active `Network.bindSocket(socket)` (when Wi-Fi `Network` is present) or local interface `InetAddress`.
- **Adaptive Band & Buffer Tuning:**
  - Inspects `WifiInfo` (`NetworkCapabilities.transportInfo` on API 29+, `WifiManager` fallback) for frequency band (`2.4 GHz`, `5 GHz`, `6 GHz / Wi-Fi 6`) and link speed (`Mbps`).
  - Adapts chunk size & socket buffer hints (`SO_SNDBUF`/`SO_RCVBUF`):
    - Low-RAM device (`ActivityManager.isLowRamDevice`) or `2.4 GHz` (`<= 150 Mbps`): `64 KB` stream chunks.
    - `5 GHz` / `Wi-Fi 6` (`> 150 Mbps`) with normal heap: `256 KB` stream chunks.
  - Hotspot AP mode (where `WifiInfo` link speed is unavailable): defaults to `128 KB` adaptive chunking and displays `Hotspot Mode` badge.

### 3.2 Dual-Layer Local Discovery & Pairing (`platform/discovery`)
1. **Primary — mDNS / NSD:** Registers and browses `_landropx._tcp.` via `NsdManager`. TXT record broadcasts `deviceId` (truncated/hashed hint), `name`, `port`, and `proto=1`.
2. **Fallback — UDP Beacon:** Lightweight UDP broadcast on port `47821` (periodic pulse only while Receive/Hub screen is active; `MulticastLock` acquired only during active scan and always released in `finally`). Resolves OEM hotspots that block mDNS multicast.
3. **Manual Fallback:** Displays local `IP:Port` + 4-digit session PIN and QR URI (`landropx://pair?ip=<ip>&port=<port>&id=<deviceId>&pin=<pin>`).
4. **Auto-Reconnect Flow:**
   - First pairing exchanges `{ deviceId, deviceName, authToken }` over handshake and saves to `TrustedDeviceRepository`.
   - Returning trusted device matching `deviceId` + HMAC/token proof highlights as `Trusted · Ready` in Home Hub for one-tap reconnect without re-scanning QR or re-entering PIN.

### 3.3 Phone-to-Phone Binary/Framed TCP Protocol (`engine/protocol`)
- Runs on ephemeral or default transfer TCP port (`47822`, auto-stepping on bind conflict).
- Frame structure (length-prefixed stream so large payloads never buffer in RAM):
  1. **Control JSON Header** (`[4-byte uint32 length][UTF-8 JSON]`): handshake, file manifest (`files: [{id, name, size, mime, sha256?}]`), text note, accept/reject response, cancel signal.
  2. **Raw File Stream** (`[8-byte uint64 byteSize][raw chunk stream]`): written sequentially directly from `InputStream` -> `OutputStream` using fixed reusable `ByteArray(chunkSize)` buffer.
  3. **Completion / Ack Frame**: per-file completion confirmation before moving to next queued file.
- **Throughput Telemetry:** Throttled progress emitter (`every 150 ms` or `512 KB`) updates UI `StateFlow` with rolling `MB/s` and ETA without causing Compose recomposition storms.

### 3.4 Laptop Browser Embedded HTTP/1.1 Server (`engine/http` + `platform/server`)
- Single-port `ServerSocket` (default `8080`; auto-falls back `8081..8099` if occupied).
- Bound strictly to resolved local Wi-Fi/Hotspot IPv4 address.
- **Security Gate:** Optional 4-digit PIN or URL session token (`/s/<token>/` or `X-LanDropX-Pin`) + on-device prompt for first browser client upload/download if "Require Approval" is enabled.
- **Routes:**
  - `GET /` -> Serves bundled `assets/web/index.html` (self-contained dark frosted HTML/CSS/JS, inline Lucide SVGs, zero external requests).
  - `GET /api/status` -> JSON `{ deviceName, appVersion, pinRequired, sharedCount }`.
  - `GET /api/files` -> JSON list of phone-shared files and exported APKs (`id`, `name`, `size`, `type`).
  - `GET /api/download/{id}` -> Streamed response with `Content-Length`, `Content-Disposition: attachment`, and `206 Partial Content` (`Range: bytes=start-end`) support.
  - `POST /api/upload` -> Streaming `multipart/form-data` boundary parser reading socket chunks (`64 KB`) straight to a temp file / `MediaStore` pending URI—never holds upload payload in RAM.
  - `GET /api/text` & `POST /api/text` -> Fetches recent shared text / posts text from laptop to Phone Smart Text View.

### 3.5 Foreground Service & Storage Pipeline (`platform/service`, `platform/storage`)
- Active Phone-to-Phone transfers and Browser Server run inside `TransferForegroundService` (`foregroundServiceType="dataSync"`).
- **Storage In (Receive / Upload):**
  - API 29+: Writes directly into `MediaStore.Downloads` (`REL_PATH = "Download/LanDropX"`) with `IS_PENDING = 1`, flipping to `0` upon verified completion; incomplete `.part` / pending entries are deleted on cancel/failure.
  - API 26–28: Writes into `Environment.getExternalStoragePublicDirectory(DIRECTORY_DOWNLOADS)/LanDropX` with atomic `.part` -> final filename rename (after runtime `WRITE_EXTERNAL_STORAGE` grant, falling back to app-private external downloads if denied).
- **Storage Out (Send / Share):**
  - Files picked via Storage Access Framework (`ActivityResultContracts.OpenMultipleDocuments`) or Android Photo Picker — streams directly via `ContentResolver.openInputStream(uri)`.
  - Installed `.apk` sharing: queries launcher apps via Play-Store-safe `<queries>` launcher intent (no `QUERY_ALL_PACKAGES`), reads `ApplicationInfo.publicSourceDir` read-only via `FileInputStream` (works for non-restricted installed user APKs), or falls back to SAF `.apk` file picker.

## 4. Graceful Fallback Matrix
| Failure Scenario | Automatic Fallback | User Feedback |
|---|---|---|
| mDNS (`NsdManager`) blocked on router/hotspot | Switch to UDP broadcast beacon (`47821`) | Subtle status: `Using local broadcast discovery` |
| UDP & mDNS both blocked (AP isolation) | Display local `IP:Port` + QR + manual entry | Banner with `Connect via IP` & `Browser Mode` tip |
| Default HTTP port `8080` busy | Auto-bind next open port `8081..8099` | UI displays actual bound URL |
| Camera permission denied for QR scan | Hide camera preview; show `Enter IP / PIN` & `Nearby` list | Inline action to grant permission or connect manually |
| Wi-Fi off / Hotspot active (`WifiInfo` null) | Enumerate `ap*`/`wlan*` interface IP, `128 KB` chunking | Badge shows `Hotspot · Ready` |
| External storage write denied (API 26–28) | Save to app-scoped `Downloads/LanDropX` | Clear notice with file location |
| Ad SDK offline or capped | Collapse ad container to `0.dp` | Zero placeholder gap or error |

## 5. Cloud Build & Play Store Pipeline (`.github/workflows/android-ci.yml`)
- **On Push / PR (`main`, `dev`):**
  1. Checkout -> Setup JDK 17 -> Setup Gradle cache
  2. Run `./gradlew testDebugUnitTest` (pure JVM engine + smart-text + HTTP parser tests)
  3. Run `./gradlew lintDebug` (Android Lint & resource/permission checks)
  4. Run `./gradlew assembleDebug` -> upload `app-debug.apk` artifact
- **On Release Tag (`v*`) or Manual `workflow_dispatch`:**
  1. Decode keystore from GitHub Secrets (`KEYSTORE_BASE64`)
  2. Run `./gradlew bundleRelease assembleRelease` (R8 minified + resource-shrunk)
  3. Clean ephemeral keystore file (`always()`)
  4. Upload `app-release.aab` (for Google Play Console) and `app-release.apk` artifacts.
