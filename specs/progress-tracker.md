# LanDropX v2 — Progress Tracker

**Current Status:** `All Phases Complete (Phase 0–6) — Verified & Ready for On-Device Testing`  
**Active Phase:** `Phase 6 + Mobile-to-Mobile Smart Text Complete (CI 46726219866 · 62 tests passed)`  
**Last Updated:** `2026-12-02`

---

## Phase Overview
| Phase | Scope | Status | Exit Gate |
| :--- | :--- | :--- | :--- |
| **Phase 0** | Clean-slate architectural & UX specifications | `[x] Complete` | All 6 `specs/*.md` files written |
| **Phase 1** | Skeleton, GitHub Actions CI, Reactive Wi-Fi Engine & Dark Liquid Glass Home UI | `[x] Complete` | `testDebugUnitTest`, `lintDebug`, `assembleDebug` pass |
| **Phase 2** | Payload Picker, QR + Broken-Camera Role Swap, Zero-Copy/Fallback Transfer & Working Cancel | `[x] Complete` | Loopback transfer + cancel + role-swap tests pass |
| **Phase 3** | Byte-Level Pause/Resume, Multi-Stream Pipelining, CRC32, Storage Pre-Check & Live Queue | `[x] Complete` | Resume, CRC32, storage check & queue tests pass |
| **Phase 4** | Foreground Speed Lock, 1-Tap Install/Open, Quiet Ad Slot & Play Store R8 Release | `[x] Complete` | Release `.aab`/`.apk` builds cleanly via CI + Phase 4 tests pass |
| **Phase 5** | Feather-Light Scroll & Zero-Lag UI Optimization (Lists, Async Icons & Zero-Alloc Rows) | `[x] Complete` | Zero Main-thread icon decode, `@Immutable` + `key`/`contentType` on all lists, zero Phase 1–4 regressions + CI green |
| **Phase 6** | Zero-Install Laptop Browser Mode & Uncluttered Smart Text (LAN HTTP/1.1 + Regex Pills) | `[x] Complete` | Custom HTTP/1.1 + zero-CDN web UI + streaming upload/`Range` 206 + Smart Text TCP/HTTP + ReDoS-safe pills + CI green |

---

## Phase 0: Specifications Complete
- [x] `specs/project-overview.md`
- [x] `specs/architecture.md`
- [x] `specs/code-standards.md`
- [x] `specs/ai-workflow-rules.md`
- [x] `specs/ui-context.md`
- [x] `specs/progress-tracker.md`

---

## Phase 1: Project Skeleton, GitHub Actions CI, Reactive Wi-Fi Engine & Dark Liquid Glass UI Shell
- [x] Gradle config (`gradle-wrapper.properties`, `libs.versions.toml`), Kotlin 2.1.0 + single `:app` module (`minSdk=26`, `compileSdk=35`, `targetSdk=35`) with minimal dependencies only.
- [x] `AndroidManifest.xml` with Play-Store-safe permissions, optional `hardware.camera required="false"`, and `<queries>` launcher intent.
- [x] `.github/workflows/ci.yml` (`testDebugUnitTest`, `lintDebug`, `assembleDebug`).
- [x] `LocalNetworkMonitor` (`NetworkCallback` w/o internet capability + `WIFI_STATE_CHANGED_ACTION` + `ON_RESUME` re-probe) & tablet-safe RFC 1918 IPv4 resolver (`Off`, `WifiOnNoNetwork`, `Ready`).
- [x] Dark Liquid Glass theme (`#0B0F17`, opaque modal scrim/surface, zero `Modifier.blur()`), custom `ic_lucide_*.xml` vectors (zero emojis), Home Screen (status pill + Send/Receive cards), and One-Tap Wi-Fi Enable modal.
- [x] JVM unit tests (`LocalNetworkResolverTest`, `HomeViewModelTest`) and CI verification (`testDebugUnitTest`, `lintDebug`, `assembleDebug`).

## Phase 2: QR Connection with Broken-Camera Role Swap + Zero-Copy / Fallback Transfer Engine & Working Cancel
- [x] Sender payload picker: Installed Apps (`.apk` via `<queries>`) + multi-file SAF/Photo Picker.
- [x] QR codec (`ldx://v2?...` via `zxing:core`), CameraX + ZXing live scanner, mandatory **"Camera issue? Switch to QR / Scan"** toggle preserving Sender/Receiver roles, and Manual IP/PIN modal.
- [x] Length-prefixed binary control protocol + role-decoupled `HELLO` handshake.
- [x] `ZeroCopySender` (`FileChannel.transferTo()` bounded slices) + automatic fallback to pooled direct `ByteBuffer` adaptive chunking (`64 KB–256 KB`).
- [x] Active Transfer Screen (`tnum`, single-line metric rows, zero overlap) + `SocketRegistry` instant Cancel (cancels `Job` + closes raw sockets + cleans incomplete files).
- [x] JVM unit tests for QR codec, role-swap handshake, loopback zero-copy + fallback transfer, and instant socket-close cancel.

## Phase 3: Byte-Level Pause/Resume, Multi-Stream Pipelining, CRC32 Integrity, Storage Pre-Check & Live Queue Controls
- [x] `StorageSpaceChecker` (`StatFs` pre-transfer check + upfront insufficient-storage alert).
- [x] `.part` / `MediaStore` (`IS_PENDING = 1`) target writer + `ResumeJournal` + reconnect `resumeOffsets` byte-level seek & resume.
- [x] `CRC32` verification prior to `.part` rename / `IS_PENDING = 0` finalization + corruption guard.
- [x] `MultiStreamCoordinator` (`2–4` persistent TCP sockets pipelining small/large files without per-file handshake stalls).
- [x] Live `QUEUE_ADD` and `QUEUE_SKIP` controls in Active Transfer UI without dropping sockets.
- [x] JVM unit tests for resume offset accuracy, CRC32 mismatch rejection, storage rejection, pipelining, and live queue add/skip.

## Phase 4: Background Speed Lock, 1-Tap Post-Receive Actions (Install/Open), Quiet Ad Slot & Play Store Release Polish
- [x] `TransferForegroundService` (`dataSync`) + bounded `PARTIAL_WAKE_LOCK` + throttled progress notification + working Cancel `PendingIntent`.
- [x] Transfer Complete Screen + 1-tap **Install APK** (`canRequestPackageInstalls()` flow) & **Open** (`Intent.ACTION_VIEW`) contextual actions.
- [x] `AdSlotController` strictly on Transfer Complete (`>= 24.dp` below primary buttons, `>= 2` transfers, `>= 120s` cooldown, `0.dp` collapse offline).
- [x] R8 full-mode ProGuard rules + `.github/workflows/release.yml` (`.aab` + `.apk` CI release).
- [x] JVM unit tests for wake-lock release, notification throttling, and ad cooldown/offline collapse.

## Phase 5: Feather-Light Scroll & Zero-Lag UI Optimization
- [x] `@Immutable` pre-formatted UI list models across **Transfer Complete file list**, **Installed App (`.apk`) picker list**, and **File/Queue lists**.
- [x] Stable `key = { ... }` and `contentType = { ... }` on every `LazyColumn` / `LazyRow` item.
- [x] Bounded `AppIconLruCache` + async `Dispatchers.IO` icon & media thumbnail decoding downsampled to exact display `px` (e.g., `40.dp`) — zero synchronous `PackageManager.getApplicationIcon` or thumbnail decoding during scroll/composition.
- [x] Hoisted `Brush`, `RoundedCornerShape`, `TextStyle`, and `Modifier` chains outside item composables; flat low-overdraw dark glass rows (`1.dp` border + single alpha fill).
- [x] Lazy-rendered Transfer Complete file list optimized for smooth 60/120fps scrolling across 50–500 transferred items (eliminated nested `verticalScroll` + `LazyColumn`).
- [x] JVM unit tests (`app/src/test/`) + **Anti-Regression Verification** proving Zero-Copy, Byte-Level Pause/Resume, QR Role Swap, CRC32, Instant Cancel, and Reactive Wi-Fi/Tablet Detection remain intact.

## Phase 6: Zero-Install Laptop Browser Mode & Uncluttered Smart Text
- [x] Minimal Home Screen updates: compact Top Bar **Laptop Mode** pill toggle (`ic_lucide_laptop`) + slim quiet **Smart Text** bar (`ic_lucide_message_square_text`) below **Send** and **Receive** hero cards.
- [x] Custom coroutine `LocalHttpServer` bound to local Wi-Fi/Hotspot IPv4 (`8080`, auto-stepping `8081..8099`) with socket tracking for instant Cancel/stop shutdown.
- [x] Zero-CDN self-contained Dark Liquid Glass web UI (`assets/web/index.html`) with inline Lucide SVGs and offline **Laptop-screen QR** renderer (`Scan Laptop QR` from Phone camera — never laptop webcam).
- [x] Unified Laptop Send & Receive: streaming `POST /api/upload` multipart writer directly to storage (zero whole-file RAM buffering, instant working Cancel) and `GET /api/download/{id}` with HTTP `Range` (`206 Partial Content`) support.
- [x] Uncluttered **Smart Text** (`SmartTextSyncManager` + `WireProtocol` `0x50 TEXT_SYNC` + `/api/text`, bounded `<= 16 KB`): ReDoS-safe pure-Kotlin regex entity detector showing `Copy OTP`, `Call` (`ACTION_DIAL`, never `CALL_PHONE`), or `Open Link` (`ACTION_VIEW`) pills *only* when detected (zero chips on plain text).
- [x] JVM unit tests (`app/src/test/`) for HTTP port stepping, streaming multipart upload + Cancel cleanup, HTTP `Range` 206 downloads, `/api/text` & `0x50 TEXT_SYNC` sync, ReDoS-safe regex entity detection, and full **Anti-Regression Verification** across Phases 1–4.

---

## Implemented File Registry
| Component / Area | File Path | Added In |
| :--- | :--- | :--- |
| Specifications | `specs/project-overview.md`, `specs/architecture.md`, `specs/code-standards.md`, `specs/ai-workflow-rules.md`, `specs/ui-context.md`, `specs/progress-tracker.md` | Phase 0 |
| Build & Cloud CI | `.gitignore`, `gradle.properties`, `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `app/build.gradle.kts`, `app/proguard-rules.pro`, `.github/workflows/ci.yml` | Phase 1 |
| Manifest & Resources | `app/src/main/AndroidManifest.xml`, `app/src/main/res/values/strings.xml`, `app/src/main/res/values/themes.xml`, `app/src/main/res/mipmap-anydpi-v26/*`, `app/src/main/res/drawable/ic_launcher_*.xml`, `app/src/main/res/drawable/ic_lucide_*.xml` | Phase 1 |
| Common & DI | `app/src/main/java/com/landropx/app/core/common/DispatcherProvider.kt`, `app/src/main/java/com/landropx/app/di/AppContainer.kt`, `app/src/main/java/com/landropx/app/LanDropXApp.kt` | Phase 1 |
| Network Engine | `app/src/main/java/com/landropx/app/core/network/LocalNetworkState.kt`, `LocalNetworkResolver.kt`, `LocalNetworkMonitor.kt`, `WifiSettingsLauncher.kt` | Phase 1 |
| Liquid Glass UI & Home | `app/src/main/java/com/landropx/app/ui/theme/{Color,Type,Theme}.kt`, `app/src/main/java/com/landropx/app/ui/components/{LiquidGlassBackground,GlassCard,StatusPill,OpaqueModalDialog}.kt`, `app/src/main/java/com/landropx/app/ui/screens/home/{HomeViewModel,HomeScreen}.kt`, `app/src/main/java/com/landropx/app/MainActivity.kt` | Phase 1 |
| Unit Tests (Phase 1) | `app/src/test/java/com/landropx/app/core/network/LocalNetworkResolverTest.kt`, `app/src/test/java/com/landropx/app/ui/screens/home/HomeViewModelTest.kt` | Phase 1 |
| Storage & Payloads | `app/src/main/java/com/landropx/app/core/storage/{TransferPayload,InstalledAppsRepository,FileUriResolver,TargetFileWriter}.kt` | Phase 2 |
| Protocol & Handshake | `app/src/main/java/com/landropx/app/core/protocol/{QrPairingCodec,QrBitmapGenerator,WireProtocol,HandshakeCoordinator}.kt` | Phase 2 |
| Transfer Engine | `app/src/main/java/com/landropx/app/core/transfer/{SocketRegistry,AdaptiveChunkSizer,TransferFormatters,TransferSessionModels,ZeroCopyFileTransfer,TransferEngine}.kt` | Phase 2 |
| Picker, Connect & Transfer UI | `ui/screens/picker/*`, `ui/screens/connect/{QrScannerView,ConnectViewModel,ConnectScreen}.kt`, `ui/screens/transfer/ActiveTransferScreen.kt`, `ui/screens/complete/TransferOutcomeScreen.kt`, `ui/navigation/LanDropXAppRoot.kt` | Phase 2 |
| Unit Tests (Phase 2) | `QrPairingCodecTest.kt`, `WireProtocolTest.kt`, `HandshakeCoordinatorTest.kt`, `AdaptiveChunkSizerTest.kt`, `TransferEngineLoopbackTest.kt`, `ConnectViewModelTest.kt`, `PayloadCategoryClassifierTest.kt` | Phase 2 |
| Phase 3 Core & Storage | `StorageSpaceChecker.kt`, `ResumeJournal.kt`, `Crc32Calculator.kt`, `TargetFileWriter.kt` (resume + prefix CRC), `TransferEngine.kt` (multi-stream + queue + pause) | Phase 3 |
| Phase 3 UI & Icons | `ActiveTransferScreen.kt` (Pause/Resume, Add Files, Skip), `TransferOutcomeScreen.kt` (InsufficientStorage), `ic_lucide_{pause,play,plus,skip_forward}.xml` | Phase 3 |
| Unit Tests (Phase 3) | `StorageSpaceCheckerTest.kt`, `ResumeJournalTest.kt`, `TransferEnginePhase3Test.kt` (+ expanded `WireProtocolTest.kt`, `AdaptiveChunkSizerTest.kt`) | Phase 3 |
| Phase 4 Service & Actions | `service/{NotificationThrottlePolicy,WakeLockGuard,TransferForegroundService}.kt`, `core/storage/ReceivedActionLauncher.kt`, `res/xml/file_paths.xml`, `ic_lucide_folder_open.xml` | Phase 4 |
| Phase 4 Ads, Outcome & CI | `ui/ads/{AdCooldownPolicy,AdSlotController}.kt`, `ui/screens/complete/TransferOutcomeScreen.kt`, `.github/workflows/release.yml`, `app/proguard-rules.pro` | Phase 4 |
| Unit Tests (Phase 4) | `NotificationThrottlePolicyTest.kt`, `WakeLockGuardTest.kt`, `AdCooldownPolicyTest.kt` | Phase 4 |
| Phase 5 Scroll & Icon Cache | `core/storage/AppIconLruCache.kt` (`IconDownsampler`), `ui/components/FlatGlassListRow.kt`, updated `InstalledAppsRepository.kt`, `PayloadPickerViewModel.kt`, `PayloadPickerScreen.kt`, `ActiveTransferScreen.kt`, `TransferOutcomeScreen.kt`, `GlassCard.kt`, `TransferSessionModels.kt`, `TransferPayload.kt` | Phase 5 |
| Unit Tests (Phase 5) | `IconDownsamplerTest.kt`, `PayloadPickerViewModelTest.kt`, `TransferOutcomeMapperTest.kt` | Phase 5 |
| Phase 6 Laptop & Smart Text | `core/http/{HttpRangeParser,WebPairingQrCodec,MultipartStreamParser,LocalHttpServer}.kt`, `assets/web/index.html`, `core/smarttext/{SmartTextEntityDetector,SmartTextSyncManager,SmartTextPeerSession}.kt`, updated `WireProtocol.kt` (`0x50 TEXT_SYNC`), `TransferEngine.kt`, `ui/screens/laptop/*`, `ui/screens/smarttext/*`, `HomeScreen.kt`, `HomeViewModel.kt`, `ActiveTransferScreen.kt`, `LanDropXAppRoot.kt`, `AppContainer.kt`, `ic_lucide_{laptop,message_square_text,phone,external_link}.xml` | Phase 6 |
| Unit Tests (Phase 6) | `SmartTextEntityDetectorTest.kt`, `SmartTextPeerSessionTest.kt`, `HttpRangeAndQrTest.kt`, `LocalHttpServerIntegrationTest.kt`, `WireProtocolTextSyncTest.kt` | Phase 6 |

---

## Session Execution Log
| Date / Turn | Phase | Summary of Changes | Checks / Verification |
| :--- | :--- | :--- | :--- |
| `2026-12-01` | Phase 0 | Authored all 6 clean-slate v2 specification documents under `specs/`. | Verified only `specs/*.md` created; zero application code written. |
| `2026-12-01` | Phase 1 | Built clean-slate v2 `:app` skeleton, GitHub Actions CI (`ci.yml`), Play-Store-safe manifest, offline-first `LocalNetworkResolver` & `LocalNetworkMonitor`, Dark Liquid Glass theme/components/Lucide icons, `HomeScreen` + `HomeViewModel`, and unit tests. | GitHub Actions run `46698808330` green (`testDebugUnitTest`, `lintDebug`, `assembleDebug` — `BUILD SUCCESSFUL`). |
| `2026-12-01` | Phase 2 | Implemented payload picker (installed APKs + SAF/Media), `ldx://v2` QR codec + CameraX/ZXing scanner + broken-camera role swap + manual fallback, binary framing, role-decoupled `HandshakeCoordinator`, `ZeroCopyFileTransfer` + direct `ByteBuffer` fallback, `ActiveTransferScreen`, `SocketRegistry` instant Cancel, and Phase 2 unit tests. | GitHub Actions run `46703361146` green (`testDebugUnitTest`, `lintDebug`, `assembleDebug` — `BUILD SUCCESSFUL`). |
| `2026-12-01` | Phase 3 | Implemented `StorageSpaceChecker`, atomic `ResumeJournal`, seekable `.part` / `MediaStore` resume, `CRC32` prefix + stream verification, 2–4 stream pipelining, Pause/Resume + live `QUEUE_ADD`/`QUEUE_SKIP`, Active Transfer UI controls, and Phase 3 test suites. | GitHub Actions run `46705765256` green (`testDebugUnitTest`, `lintDebug`, `assembleDebug` — `BUILD SUCCESSFUL`). |
| `2026-12-01` | Phase 4 | Implemented `TransferForegroundService` (`dataSync`) + `WakeLockGuard` + `NotificationThrottlePolicy`, `ReceivedActionLauncher` (1-tap Install APK / Open), `AdCooldownPolicy` + offline-collapsing `AdMobAdSlotController`, R8 rules, `release.yml`, and Phase 4 unit tests. | Debug CI `46708128715` (`testDebugUnitTest`, `lintDebug`, `assembleDebug`) & Release R8 CI `46708140061` (`testReleaseUnitTest`, `bundleRelease`, `assembleRelease`) both green. |
| `2026-12-01` | Bugfix | Fixed multi-stream per-file progress tracking in `TransferEngine` (`selectPrimaryDisplayItem`) so completed parallel files never leave the active file progress card stuck at 100%; added live `%` on active queue rows and parallel progress regression tests. | GitHub Actions run `46713535403` green (`testDebugUnitTest`, `lintDebug`, `assembleDebug`); APK downloaded to `Downloads`. |
| `2026-12-01` | Spec Update (Phases 5–6) | Updated all 6 `specs/*.md` files (`project-overview.md`, `architecture.md`, `code-standards.md`, `ui-context.md`, `ai-workflow-rules.md`, `progress-tracker.md`) to specify **Phase 5 (Feather-Light Scroll & Async Icon/Thumbnail Optimization)**, **Phase 6 (Zero-Install Laptop Browser Mode & Uncluttered Smart Text)**, Token-Saving Read Matrix entries, and Phase 1–4 anti-regression guardrails. | Zero source/Gradle/manifest files modified (spec-only turn). Awaiting user confirmation to begin Phase 5. |
| `2026-12-02` | Phase 5 | Implemented `AppIconLruCache` + `IconDownsampler` (exact display-px async icon & media thumbnail decoding on `Dispatchers.IO`), `FlatGlassListRow` zero-overdraw row component, `@Immutable` pre-formatted list models, `key` + `contentType` + hoisted shapes/callbacks across `PayloadPickerScreen`, `ActiveTransferScreen`, and `TransferOutcomeScreen` (removed nested scroll), hardened `SocketRegistry.markCancelled()` + `TransferEngine.cancelTransfer()` state ordering, and added Phase 5 unit tests. | GitHub Actions run `46719240750` green (`testDebugUnitTest`: `49 tests, 0 failures`, `lintDebug`, `assembleDebug`). |
| `2026-12-02` | Phase 6 | Implemented `LocalHttpServer` (`8080..8099` port auto-stepping), zero-RAM `MultipartStreamParser`, HTTP `Range` (`206`) downloads, zero-CDN `assets/web/index.html` with offline ISO-18004 QR SVG encoder, Phone-camera `Scan Laptop QR` (`WebPairingQrCodec`), `SmartTextEntityDetector` (ReDoS-safe OTP/Phone/URL regexes) + `SmartTextSyncManager` (`<= 16 KB` over `/api/text` and TCP `0x50 TEXT_SYNC`), uncluttered Home bar + `LaptopModeScreen` + `SmartTextScreen`, and Phase 6 tests. | GitHub Actions run `46722797829` green (`testDebugUnitTest`: `60 tests, 0 failures`, `lintDebug`, `assembleDebug`). |
| `2026-12-02` | UX Fix + Mobile Smart Text | Restored pure `LanDropX` + full unclipped `StatusPill` in `HomeScreen` Top Bar by placing **Laptop** and **Smart Text** in a compact 2-tile row below **Send** & **Receive**; added standalone bidirectional Phone-to-Phone `SmartTextPeerSession` (`Show QR` / `Scan QR` / `IP & PIN` inside `SmartTextScreen`) plus live `Text` modal inside `ActiveTransferScreen`, `SmartTextPeerSessionTest`, and `HomeViewModelTest.onLaptopTapped`. | GitHub Actions run `46726219866` green (`testDebugUnitTest`: `62 tests, 0 failures`, `lintDebug`, `assembleDebug`); APK saved to `Downloads`. |

---

## Phase 7: Matte Dark Professional UI/UX Declutter (Zero Backend Changes)
- [x] `specs/ui-context.md` aligned to solid matte dark palette (zero radial gradients, subtle neutral hairlines).
- [x] **Theme & Core Surface Components:** `Color.kt`, `themes.xml`, `LiquidGlassBackground.kt` (solid matte `#0A0D12`), `GlassCard.kt`, `FlatGlassListRow.kt`, `StatusPill.kt`, `OpaqueModalDialog.kt`.
- [x] **Home Screen Polish:** Compact status dot pill in header, calm solid hero cards (Send & Receive prominent), clean `"More tools"` section with uncluttered Laptop & Smart Text utility rows, subtle local IP footer.
- [x] **Smart Text Declutter:** Replace 3 crammed pairing buttons & 3 stacked bordered boxes with a slim single-line connection bar + `"Connect"` modal (QR / Scan / Manual IP).
- [x] **Laptop Mode Progressive Disclosure:** Clean URL + inline Copy card, prominent `Scan QR` only when `Require QR approval` is ON, compact settings toggle row, concise copy.
- [x] **Active Transfer Declutter:** Queue header slimmed to `Queue (N)` + `Text` & `+ Add` only (removed dev jargon badges `Zero-Copy`, `Buffered`, `streams` from main row).
- [x] **Connect & Payload Picker Polish:** Side-by-side swap/manual action pills + auto-resetting `"Copied"` feedback on Connect; search clear button + crisp short labels (`Files`, `Photos & Videos`, `Continue`) on Payload Picker.
- [x] **Transitions & Web UI CSS:** Smooth `AnimatedContent` route transitions in `LanDropXAppRoot.kt` + matte solid dark CSS in `assets/web/index.html` (zero radial gradients, zero JS/API logic changes).
- [x] **Verification & Cloud Build:** Verified zero backend files modified, pushed `d04cb02` to GitHub `main`, CI run `50576669063` green (`testDebugUnitTest`, `lintDebug`, `assembleDebug`).

---

## Phase 8: Active Transfer Add-Files Crash Fix & Professional Empty States
- [x] Fix `NetworkOnMainThreadException` crash when adding files mid-transfer (`withContext(dispatchers.io)` on `addFilesToActiveQueue` & `sendControlFrameOrThrow`, safe IO/cancellation handling, `dispatchChannel` close race guard, `handleLocalSkipEffects` moved to IO scope).
- [x] Add JVM regression tests verifying `addFilesToActiveQueue` dispatches onto `dispatchers.io` and never throws uncaught errors on finished/disconnected sessions.
- [x] Add reusable `EmptyStateView` component (`ui/components/EmptyStateView.kt`) matching the matte dark theme.
- [x] Replace raw unaligned empty-state texts in `PayloadPickerScreen` (Files tab — fixing `"Pick documents, archives..."` + hiding empty state during `isResolvingUris`; Apps tab — search-aware empty state), `SmartTextScreen`, and `LaptopModeScreen`.
- [x] Push to GitHub `main` (`c4b4c4f`), verified green CI (`50580818479` · `testDebugUnitTest`, `lintDebug`, `assembleDebug`).

---

## Phase 9: Unified Calm Tinted Primary Buttons (No Solid Neon Glare)
- [x] Created shared `TintedActionDefaults` (`ui/components/TintedActionDefaults.kt`) matching the calm Smart Text `"Connect"` button style (`AccentPrimarySubtle` fill + `1.dp` `AccentPrimary @ 35%` border + `AccentPrimary` text/icon).
- [x] Apply `TintedActionDefaults` across all 13 solid `#38BDF8` Compose buttons (`HomeScreen`, `PayloadPickerScreen`, `ConnectScreen`, `ActiveTransferScreen`, `TransferOutcomeScreen`, `LaptopModeScreen`, `SmartTextScreen`).
- [x] Soften solid amber `Allow` pill in `LaptopModeScreen.kt` to `AccentWarningSubtle` + hairline border.
- [x] Update Laptop Web UI `.btn` in `assets/web/index.html` to matching soft tinted style.
- [x] Push to GitHub `main` (`ee1f740`), verified green CI (`50585263213` · `testDebugUnitTest`, `lintDebug`, `assembleDebug`).

---

## Phase 10: Smooth Capsule Progress Bars & Clear Queue Skip Icon
- [x] Created reusable `TransferProgressBar` & `IndeterminateTransferProgressBar` (`ui/components/TransferProgressBar.kt`) with `6.dp` capsule, smooth `animateFloatAsState` (120ms), subtle `White @ 8%` track, and zero Material 3 trailing stop dot/gap.
- [x] Update `ActiveTransferScreen.kt`: align main progress bar & `%` to overall batch progress (matching size text below), add `3.dp` mini per-file bar on active queue rows, and replace confusing `ic_lucide_skip_forward` (`▶|`) with clear `ic_lucide_x`.
- [x] Update `LaptopModeScreen.kt` (smooth bar + real indeterminate when size unknown) and `assets/web/index.html` (`6px` sleek bar with smooth easing).
- [x] Push to GitHub `main` (`ce568d0`), verified green CI (`50587566526` · `testDebugUnitTest`, `lintDebug`, `assembleDebug`).

---

## Phase 11: R8 Release APK Packaging & GitHub Release (`v2.0.0`)
- [x] Added opt-in `LANDROPX_ALLOW_DEBUG_SIGNING` fallback in `app/build.gradle.kts` (uses release keystore whenever `KEYSTORE_BASE64` secret is set; falls back to debug key only when explicitly enabled for sideload builds).
- [x] Updated `.github/workflows/release.yml` to rename artifacts to `LanDropX-v2.0.0.apk` / `LanDropX-v2.0.0.aab` and publish directly to GitHub Releases on `v*` tag push.
- [ ] Push `main` + `v2.0.0` tag, verify green `release.yml` run, and share direct `LanDropX-v2.0.0.apk` download link.
