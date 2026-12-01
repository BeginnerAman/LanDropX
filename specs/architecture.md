# LanDropX v2 — System Architecture

## §1. Package Structure (`:app` Single Module)
Root package: `com.landropx.app`
- `core/network/` — `LocalNetworkMonitor`, `LocalNetworkState`, RFC 1918 interface enumerator, band/link speed detector.
- `core/protocol/` — QR payload codec, control frame encoder/decoder (incl. additive `0x50 TEXT_SYNC` in Phase 6), session handshake & role-swap negotiation, manifest & resume schemas.
- `core/transfer/` — `TransferEngine`, `ZeroCopySender`, `AdaptiveChunkCopier`, `MultiStreamCoordinator`, `SocketRegistry`, `Crc32Calculator`, `TransferSessionState`.
- `core/storage/` — `StorageSpaceChecker`, `MediaStoreTargetWriter`, `LegacyFileTargetWriter`, `ResumeJournal`, `InstalledAppsRepository`, `FileUriResolver`, `AppIconLruCache` (Phase 5).
- `core/http/` — Custom coroutine HTTP/1.1 LAN server (`LocalHttpServer`), `MultipartStreamParser`, HTTP `Range` (`206`) responder, laptop QR pairing token guard (Phase 6).
- `core/smarttext/` — `SmartTextEntityDetector` (ReDoS-safe regexes), `SmartTextSyncManager` (<= 16 KB TCP + `/api/text` state) (Phase 6).
- `service/` — `TransferForegroundService` (`dataSync`), wake-lock guard, throttled notification controller, Cancel `PendingIntent` receiver.
- `ui/` — `theme/`, `components/` (Liquid Glass cards, Lucide icons, opaque modals, async icon/thumbnail loaders), `screens/` (`home`, `picker`, `connect`, `transfer`, `complete`, `laptop`, `smarttext`), `ads/` (`AdSlotController`, Phase 4).
- `di/` — Lightweight manual `AppContainer` + `ViewModelProvider.Factory` (zero Hilt/Dagger).

## §2. Offline-First Wi-Fi & Tablet Detection Engine
### §2.1 Strict Offline Capability Rules
- **NEVER** include `NetworkCapabilities.NET_CAPABILITY_INTERNET` or `NET_CAPABILITY_VALIDATED` in any `NetworkRequest` or connectivity check.
- Local routers without WAN and mobile hotspots with no cellular data MUST still transition to `READY`.

### §2.2 Multi-OEM & Tablet-Safe IP Enumeration
- Enumerate `NetworkInterface.getNetworkInterfaces()` filtering only:
  - `iface.isUp && !iface.isLoopback`
  - `Inet4Address` only (`!addr.isLoopbackAddress && !addr.isLinkLocalAddress`)
  - RFC 1918 private IPv4 ranges only:
    - `10.0.0.0/8` (`b0 == 10`)
    - `172.16.0.0/12` (`b0 == 172 && b1 in 16..31`)
    - `192.168.0.0/16` (`b0 == 192 && b1 == 168`)
- **Do NOT** reject interfaces by hard-filtering only `"wlan0"`. Wi-Fi-only tablets, Chromebooks, and OEM hotspots use `wlan*`, `swlan*`, `ap*`, `wifi*`, `eth*`.
- **Interface Priority Tie-Breaker (when >1 RFC 1918 IPv4 exists):**
  1. Prefer physical WLAN/AP interfaces (`wlan`, `swlan`, `ap`, `wifi`) over Ethernet/bridge (`eth`, `rndis`), and always deprioritize virtual tunnels (`tun`, `tap`, `ppp`, `dummy`, `rmnet`).
  2. Never discard a valid non-tunnel RFC 1918 IP just because the name is unfamiliar.

### §2.3 Reactive State Machine (`StateFlow<LocalNetworkState>`)
Combine three triggers into a conflated debounced (`~100 ms`) probe flow:
1. `ConnectivityManager.NetworkCallback` registered with `NetworkRequest.Builder().addTransportType(TRANSPORT_WIFI).build()` (and `onAvailable`, `onLost`, `onLinkPropertiesChanged`, `onCapabilitiesChanged`).
2. `BroadcastReceiver` listening to `WifiManager.WIFI_STATE_CHANGED_ACTION` and `"android.net.wifi.WIFI_AP_STATE_CHANGED"`.
3. Explicit `reprobe()` invoked on `Lifecycle.Event.ON_RESUME` (and after returning from System Wi-Fi panel).

**Three Explicit States:**
```kotlin
sealed interface LocalNetworkState {
    data object Off : LocalNetworkState
    data class WifiOnNoNetwork(val reason: String? = null) : LocalNetworkState
    data class Ready(
        val ipv4: String,
        val interfaceName: String,
        val frequencyMhz: Int?, // null if unavailable
        val linkSpeedMbps: Int?
    ) : LocalNetworkState
}
```
- **Resolution Logic:**
  1. Probe local RFC 1918 IPv4 addresses first. If a valid local IPv4 exists -> emit `Ready` (handles hotspots/tethered links even if STA `wifiState` reports disabled).
  2. Otherwise check `WifiManager.wifiState`:
     - If `WIFI_STATE_ENABLED` or `WIFI_STATE_ENABLING` -> emit `WifiOnNoNetwork` (*"Wi-Fi On · Connect to a network"* — NEVER falsely report *"Wi-Fi Off"*).
     - Otherwise -> emit `Off`.

### §2.4 One-Tap Wi-Fi Enable Flow
- Tapping **Send** or **Receive** when `LocalNetworkState.Off` displays an opaque modal with **Turn On Wi-Fi**:
  - API 29+: `Intent(Settings.Panel.ACTION_WIFI)`
  - API 26–28: `Intent(Settings.ACTION_WIFI_SETTINGS)`
- Because `ON_RESUME` + `NetworkCallback` re-probe automatically, returning with Wi-Fi connected transitions immediately without manual refresh.

## §3. Wire Protocol & Role-Swap Handshake
### §3.1 QR Payload & Manual Fallback Format
Compact URI format (`zxing:core` ErrorCorrection `M`):
`ldx://v2?ip=<ipv4>&port=<port>&pin=<6char>&hostRole=<S|R>`
- `hostRole=S` -> TCP listener owns `SENDER` transfer role (default flow).
- `hostRole=R` -> TCP listener owns `RECEIVER` transfer role (broken-camera swap on Receiver, or Sender-scanning mode).
- **Manual Fallback:** Displays host `ip`, `port`, and `pin`; peer enters `ip[:port]` + `pin`. Default port range: ephemeral bind with `49200` preferred (`ServerSocket(49200)` fallback `ServerSocket(0)`).

### §3.2 Role-Decoupled TCP Handshake
1. **Listener (`Host`):** Opens `ServerSocket` (`SO_REUSEADDR = true`, `receiveBufferSize` tuned) and advertises QR / IP+PIN.
2. **Connector (`Client`):** Connects primary control `Socket` (`tcpNoDelay = true`, `connectTimeout = 5000ms`), sends `HELLO(protocol=2, pin, peerTransferRole, maxStreams, deviceName)`.
3. **Listener Validates:** Verifies `pin` (constant-time comparison) and verifies complementary transfer roles (`SENDER` <-> `RECEIVER`). Replies `HELLO_ACK(accepted, sessionId, dataPort, negotiatedStreams, chunkBytes)`.
4. Regardless of which peer listened vs connected, control & data roles lock cleanly to `SENDER` and `RECEIVER`.

### §3.3 Control Framing
Length-prefixed binary frames over control socket (`[4B length][1B frameType][payload bytes]`):
- `0x01 HELLO` / `0x02 HELLO_ACK` / `0x03 AUTH_ERROR`
- `0x10 MANIFEST_OFFER` (list of `{fileId, name, mime, sizeBytes, category}`)
- `0x11 MANIFEST_RESPONSE` (`accepted`, `insufficientStorage{required, available}`, `resumeOffsets: Map<fileId, Long>`)
- `0x20 FILE_START` / `0x21 FILE_CRC_TRAILER` / `0x22 FILE_ACK`
- `0x30 QUEUE_ADD` / `0x31 QUEUE_SKIP`
- `0x40 TRANSFER_PAUSE` / `0x41 TRANSFER_RESUME` / `0x42 TRANSFER_CANCEL` / `0x43 SESSION_COMPLETE`

## §4. High-Speed Data Transfer Engine
### §4.1 Zero-Copy Primary + Adaptive Fallback
- **Sender Path Selection per File:**
  1. Attempt direct `FileChannel`: obtain `ParcelFileDescriptor` (`"r"`) or `FileInputStream(file).channel`. Verify seekable regular file (`channel.size() >= 0` and test/guard against pipe/virtual FDs).
  2. **Zero-Copy Loop:** Use `FileChannel.transferTo(position, min(remaining, 2MB), socketChannel)` in bounded slices so progress updates stay fluid and pause/cancel react immediately.
  3. **Automatic Fallback:** If `transferTo` throws `IOException`/`NonReadableChannelException`/`IllegalArgumentException` (e.g., virtual SAF provider, cloud/encrypted document provider, `EINVAL`/`ESPIPE`) or returns `<= 0` prematurely, seamlessly switch that file stream to **reusable direct `ByteBuffer`** (`ByteBuffer.allocateDirect(chunkBytes)`) reading from `ContentResolver.openInputStream(uri)`.
- **Adaptive Chunk Sizing:**
  - `64 KB` (`65_536`): `ActivityManager.isLowRamDevice` OR total RAM `< 3 GB` OR Wi-Fi frequency `< 3000 MHz` (`2.4 GHz`).
  - `128 KB` (`131_072`): Unknown band / default safe high-speed size.
  - `256 KB` (`262_144`): `frequency >= 4900 MHz` (`5 GHz` / `6 GHz` / Wi-Fi 6) AND sufficient RAM (`>= 3 GB`).
- **Hard Rule:** Whole-file buffering (`.readBytes()`, full-file `ByteArrayOutputStream`) is strictly prohibited.

### §4.2 Multi-Stream Pipelining
- **Persistent Sockets:** Control socket + `N` persistent data TCP connections (`N = 2` on 2.4 GHz / low-RAM; `N = 3..4` on 5 GHz+ for multi-file queues; `N = 1` when only 1 file).
- **Zero Per-File Handshake Stall:** Sender pulls next `QueuedFile` from a `Channel<QueuedFile>` and streams `[FILE_HEADER_MAGIC][fileId][offset][payloadLength][payloadBytes][CRC32]` back-to-back over each persistent data `SocketChannel`.
- **Small-File Saturation:** 500 small photos stream continuously across `N` open sockets without waiting for control round-trips between files; `FILE_ACK` flows asynchronously back over the control socket.

## §5. Byte-Level Pause/Resume, CRC32 & Storage Safety
### §5.1 Pre-Transfer Storage Check
- Upon `MANIFEST_OFFER`, Receiver sums `remainingBytes = sum(file.sizeBytes - resumeOffset)` across all files.
- Queries `StatFs(targetRootPath).availableBytes`.
- Reserves safety margin `max(16 MB, totalBytes * 1%)`.
- If `availableBytes < remainingBytes + safetyMargin`: Receiver replies `insufficientStorage` and presents a clear upfront alert (`Required vs Available`); transfer never starts partway to disk-full failure.

### §5.2 `.part` / `MediaStore` Pending Tracking & Exact Byte Resume
- **API 29+ (`MediaStore` Pending):** Insert row with `IS_PENDING = 1` in `MediaStore.Images`, `MediaStore.Video`, or `MediaStore.Downloads` (`RelativePath = <Category>/LanDropX`). Open seekable `ParcelFileDescriptor("rw")` -> `FileChannel`, seek directly to `receivedOffset`, write incoming bytes.
- **API 26–28 (Legacy Public Storage):** Write to `<PublicDir>/LanDropX/.<name>.<fileId>.part` via `RandomAccessFile` / `FileChannel` (`rw`), seek to `receivedOffset`, atomically rename `.part` to final filename on completion.
- **Resume Metadata Journal:** Lightweight atomic JSON index in `filesDir/resume_journal/<sessionFingerprint>.json` mapping `fileKey (name + size + category)` -> `{targetUriOrPath, receivedBytes}`. Flushed periodically (every `1 MB` or on pause/disconnect).
- **Reconnect Exchange:** Receiver sends `resumeOffsets` in `MANIFEST_RESPONSE`; Sender seeks `FileChannel.position(receivedOffset)` (or `skipNBytes` on sequential fallback stream) and sends only `[receivedOffset .. sizeBytes)`. Zero duplicate files, zero restart.

### §5.3 Fast `CRC32` Integrity Check
- Sender computes `java.util.zip.CRC32` over the full source file (`[0..sizeBytes)`) while streaming (or via a single fast read pass on resume prefix `[0..receivedOffset)` if using `transferTo`). Note: When using `FileChannel.transferTo()`, to compute `CRC32` without breaking zero-copy speed on the socket, Sender either:
  - Computes `CRC32` via a mapped/direct `256 KB` sequential pass or parallel read-ahead on `Dispatchers.IO` ONLY when file size is reasonable, OR uses `ByteBuffer` direct read + socket write when CPU CRC is cheaper than double disk I/O!
  - **Architecture Decision:** Keep `FileChannel.transferTo()` purely zero-copy for high-throughput transfer while computing `CRC32` on Sender efficiently (for files `<= 64 MB`, single fast `256 KB` direct-buffer read updates `CRC32` + writes socket or parallel hash; for large files `> 64 MB`, stream via direct `ByteBuffer` OR parallel pre-hash `CRC32` from storage cache while `transferTo` runs, benchmarked to keep zero whole-file RAM). On Receiver, stream-hash existing `[0..receivedOffset)` bytes via `256 KB` direct buffer on resume, update `CRC32` on incoming chunks, and compare against Sender's `CRC32` before flipping `IS_PENDING = 0` / renaming `.part`.
- Mismatch behavior: Mark file `CORRUPT_CHECKSUM`, delete invalid `.part` / pending entry, surface retry option.

### §5.4 Live Queue Control & Instant Working Cancel
- **Live Queue:**
  - `QUEUE_ADD`: Sender adds files -> sends incremental manifest -> Receiver runs incremental `StatFs` check -> appends to active queue without closing sockets.
  - `QUEUE_SKIP(fileId)`: Either side marks `fileId` skipped -> active stream immediately stops reading/writing that `fileId` (or closes/resets stream if mid-file, deletes its `.part`), advances to next item without dropping session.
- **Instant Working Cancel Sequence:**
  1. Set atomic `sessionCancelled = true`.
  2. Emit best-effort `TRANSFER_CANCEL` (`<= 100 ms` timeout, never blocks UI).
  3. Call `sessionJob.cancel()`.
  4. **Call `socketRegistry.closeAllImmediately()`** — closes every active `Socket`, `SocketChannel`, and `ServerSocket`, causing any blocked I/O (`read`, `write`, `transferTo`, `accept`) to throw `IOException` and unwind immediately (`< 50 ms`).
  5. **Cleanup Rule:** If **Cancelled**, delete incomplete `.part` / `IS_PENDING = 1` entries and clear resume journal for cancelled files. If **Paused** (or unexpected Wi-Fi drop), **preserve** `.part` / `IS_PENDING = 1` bytes and update resume journal for seamless resume.
  6. Stop `TransferForegroundService` and reset UI state immediately.

## §6. Background Execution & Post-Transfer Actions
- **`TransferForegroundService`:**
  - `foregroundServiceType="dataSync"`.
  - Acquires `PARTIAL_WAKE_LOCK` (`LanDropX:TransferLock`) with bounded timeout (`30 min` max, renewed per active progress window, always released in `finally`/`onDestroy`).
  - Throttled notification updates (`>= 400 ms` interval) showing file progress, speed (`MB/s`), and a direct **Cancel** `PendingIntent` action (`ACTION_CANCEL_TRANSFER`) handled by the service even if UI is backgrounded/destroyed.
- **1-Tap Post-Receive Actions:**
  - `.apk` files: Check `packageManager.canRequestPackageInstalls()` (API 26+); launch `Intent.ACTION_INSTALL_PACKAGE` / `ACTION_VIEW` (`application/vnd.android.package-archive`) with `FLAG_GRANT_READ_URI_PERMISSION`.
  - Media/Docs: Launch `Intent.ACTION_VIEW` with item `Uri` + MIME type + `FLAG_GRANT_READ_URI_PERMISSION` inside `try/catch (ActivityNotFoundException)` fallback toast/banner.

## §7. Phase 5 — Feather-Light Scroll & Async Icon/Thumbnail Architecture
- **Immutable Pre-Formatted List Models:** All scrolling row models across the **Installed App (`.apk`) picker**, **File/Queue list**, and **Transfer Complete file list** MUST be annotated `@Immutable`, carry stable IDs (`packageName`, `itemId`, `uriString`), and pre-compute formatted display strings (byte size labels, badges, MIME labels) outside Compose item slots so scroll passes perform zero string-formatting allocations.
- **Bounded Async Icon & Thumbnail Cache (`AppIconLruCache`):**
  - Maintain a thread-safe bounded `android.util.LruCache<String, ImageBitmap>` keyed by `"<id>@<targetPx>"` sized for lightweight footprint (e.g., max ~4–6 MB or ~120 entries at exact `48.dp` display pixel dimensions).
  - Decode `PackageManager.getApplicationIcon()` and media thumbnails (`ContentResolver.loadThumbnail` / downsampled `BitmapFactory`) strictly on `Dispatchers.IO`, downsampled to target `px` before wrapping as `ImageBitmap`.
  - Composables observe cached `ImageBitmap?` asynchronously via `produceState` / `LaunchedEffect(key)` with an instant flat placeholder vector — NEVER block Main thread or decode bitmaps synchronously during composition/scroll.
- **List Stability & Zero-Regression Boundary:** Every `LazyColumn` / `LazyRow` uses explicit `key` and `contentType`. Phase 5 touches UI row models, Compose lists, and async icon/thumbnail caching only — `TransferEngine`, `WireProtocol`, `.part` resume, and `ZeroCopySender` remain untouched.

## §8. Phase 6A — Zero-Install Laptop Browser HTTP/1.1 Engine
- **Lightweight Coroutine HTTP/1.1 Server (`LocalHttpServer`):**
  - Pure Kotlin `ServerSocket` + coroutine per-connection dispatcher (`Dispatchers.IO`) using `SocketRegistry`-style active socket tracking so stopping the server or tapping **Cancel** closes all active client sockets immediately (zero Ktor/Netty).
  - Binds to local Wi-Fi/Hotspot LAN on port `8080` with deterministic auto-stepping across `8081..8099` if occupied; advertised URL uses active RFC 1918 IPv4 from `LocalNetworkMonitor`.
- **Zero-CDN Self-Contained Web App (`assets/web/index.html`):**
  - Served at `GET /` as a single self-contained Dark Liquid Glass HTML/CSS/JS document with inline Lucide SVGs and zero external network/CDN calls.
  - Embeds a lightweight pure-JS offline QR matrix renderer so when session pairing/approval is needed, the QR code displays directly on the **Laptop browser screen** for the **Phone camera** to scan (never requiring a laptop webcam).
- **Phone-Scan Pairing & Approval Flow:**
  - Laptop browser requests or displays a short-lived local pairing token/QR (`landropx-web://pair?ip=...&port=...&token=...`) when approval mode is active. Phone's `Scan Laptop QR` action validates the token locally to mark that browser session approved (also supporting direct URL + optional one-tap on-screen Allow prompt).
- **Unified Laptop Endpoints:**
  - `GET /` -> `assets/web/index.html` (`Content-Type: text/html; charset=utf-8`).
  - `GET /api/info` -> Lightweight JSON describing device model/name, active upload/download status, shared download catalog, and storage availability.
  - `POST /api/upload` (**Send to Phone**): Streaming `MultipartStreamParser` scans multipart boundaries directly from buffered `InputStream` using a reusable `64 KB` buffer (zero whole-file RAM buffering) and writes sequentially into `MediaStoreTargetWriter` / `LegacyFileTargetWriter` `.part` targets before finalizing cleanly. Canceling on Phone or aborting in browser triggers immediate socket closure and `.part` cleanup.
  - `GET /api/files` & `GET /api/download/{id}` (**Receive from Phone**): Lists phone-offered files and serves file bytes via zero-copy/channel or buffered streaming with full `Accept-Ranges: bytes` and HTTP `206 Partial Content` (`Content-Range: bytes start-end/total`) support so laptop browsers pause/resume downloads reliably.

## §9. Phase 6B — Uncluttered Smart Text Sync & ReDoS-Safe Regex
- **Dual Local Sync Path (`SmartTextSyncManager`):**
  - Keeps latest shared text snippets in memory (`StateFlow`, strictly bounded `<= 16 KB` UTF-8 per entry; oversized payloads rejected cleanly).
  - **Phone-to-Phone TCP:** Uses an additive `WireProtocol` control frame (`0x50 TEXT_SYNC`) without disrupting active or future file transfers.
  - **Laptop Browser HTTP:** Exposes `GET /api/text` (current note JSON) and `POST /api/text` (updates note, returns `413` above `16 KB`).
- **Pure-Kotlin ReDoS-Safe Detector (`SmartTextEntityDetector`):**
  - Runs offline in pure Kotlin with simple, linear-time regex patterns (no nested quantifiers, bounded input `<= 16 KB`, zero ML/AI dependencies):
    - **OTP:** Word-bounded `4–8` digit verification codes matched only with clear OTP/code context or short standalone code tokens (avoiding false positives on dates/prices/long tracking IDs) -> `Copy OTP` pill.
    - **Phone Number:** Dialable phone patterns (`7–15` digits, optional leading `+` and simple separators) -> `Call` pill opening `Intent(Intent.ACTION_DIAL, Uri.parse("tel:<sanitized>"))` (NEVER `ACTION_CALL`).
    - **HTTP/HTTPS URL:** Bounded `https?://[^\s<>"']+` (trimmed trailing punctuation) -> `Open Link` pill opening `Intent(Intent.ACTION_VIEW, Uri.parse(url))` inside `runCatching`.
  - **Strict No-Clutter Rule:** Plain text with no detected entities produces an empty pill list and renders **zero** action chips.
