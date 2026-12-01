# LanDropX — Implementation Progress Tracker

## Current State
- **Active Phase:** Phase 4 Complete — All Phases (0–4) Verified Green in CI
- **Last Updated:** 2026-12-01
- **Status Summary:** Phase 4 `AdaptiveBufferAdvisor`, `tcpNoDelay` socket tuning, smooth animated progress, hardened Fallback Matrix UX, `AdCooldownPolicy` + `GuardedAdSlotProvider` (`0.dp` offline/capped collapse), hardened R8 rules, and `specs/play-store-release.md` completed (`af25bf4`). GitHub Actions run `46652871799` passed both `Test, Lint & Debug APK` and R8-minified `Build Play Store AAB & Release APK` (`landropx-release-bundle` = `5,535,216` bytes containing `.aab` + `.apk`). Signed release ready once GitHub keystore secrets are added.

---

## Phase 0: Specifications Complete
- [x] Create `specs/project-overview.md` (vision, phone/laptop/auto-reconnect/smart-text capabilities, non-goals)
- [x] Create `specs/architecture.md` (lean stack, pure Kotlin engine, TCP protocol, HTTP server, fallbacks, GitHub Actions CI)
- [x] Create `specs/code-standards.md` (minSdk/targetSdk, dependency allowlist/banlist, zero-RAM streaming, Play Store rules, testing gate)
- [x] Create `specs/ai-workflow-rules.md` (strict phase gate, token-saving read matrix, continuity & verification rules)
- [x] Create `specs/ui-context.md` (Dark Liquid Glass tokens, Lucide zero-emoji policy, 5 screens, non-intrusive ad psychology)
- [x] Create `specs/progress-tracker.md` (phase checklists, decision log, session handoff)

---

## Phase 1: Project Skeleton, GitHub Actions Build Workflow & Dark Liquid Glass App Shell
- [x] Initialize Gradle Kotlin DSL skeleton (`settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`)
- [x] Configure `app/build.gradle.kts` (`minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`, Compose, R8 release shrinking) & `proguard-rules.pro`
- [x] Create Play-Store-compliant `AndroidManifest.xml` (safe `<queries>` for launcher APKs, `FOREGROUND_SERVICE_DATA_SYNC`, `neverForLocation` on `NEARBY_WIFI_DEVICES`, no `MANAGE_EXTERNAL_STORAGE` / `QUERY_ALL_PACKAGES`)
- [x] Add `.github/workflows/android-ci.yml` (PR/push unit tests + lint + debug APK; release tag/dispatch signed AAB + APK)
- [x] Add Lucide vector icon drawables (`res/drawable/ic_lucide_*.xml`, zero emojis)
- [x] Implement `AppContainer` DI skeleton & package layout (`engine/`, `platform/`, `data/`, `ui/`)
- [x] Implement Dark Liquid Glass theme (`Color`, `Theme`, `GlassCard`, `StatusPill`, GPU-lightweight modifiers)
- [x] Build skeleton screens + navigation: Home Hub, Laptop Browser Sheet, Active Transfer, Transfer Complete, Smart Text View
- [x] Verify CI build green on GitHub Actions (`46644941832`: `testDebugUnitTest`, `lintDebug`, `assembleDebug` passed on `BeginnerAman/LanDropX`)

---

## Phase 2: Core Local Transfer Engine (Phone-to-Phone + Laptop Browser HTTP Server)
- [x] Implement `engine/protocol` pure-Kotlin framed TCP protocol (`ControlHeader` + `8-byte` length streamed file chunks + progress throttler)
- [x] Implement `platform/network` local IPv4 binder, `Network.bindSocket` cellular bypass prevention, and `WifiInfo` band/speed adaptive chunk sizing (`64 KB`–`256 KB`)
- [x] Implement `platform/discovery` NSD (`_landropx._tcp.`) + UDP broadcast beacon fallback (`47821`) + manual IP/PIN & QR URI support
- [x] Implement `platform/storage` SAF/Photo Picker input streams, launcher-query APK exporter, and `MediaStore` `Downloads/LanDropX` pending writer with atomic cancel cleanup
- [x] Implement `TransferForegroundService` (`dataSync` type, progress notification, `MulticastLock` lifecycle hygiene)
- [x] Implement `engine/http` + `platform/server` custom coroutine HTTP/1.1 server (`GET /`, `/api/files`, `/api/download/{id}` with `Range` 206, streaming `POST /api/upload` multipart parser, `/api/text`)
- [x] Build zero-CDN Dark Liquid Glass Laptop Web UI (`assets/web/index.html`) + QR bitmap generator (`zxing:core`)
- [x] Wire Home Hub Send/Receive, Laptop Browser Sheet, Active Transfer, and Transfer Complete screens to live engine `StateFlow`
- [x] Write JVM unit tests (framing, chunk streaming, cancellation cleanup, HTTP multipart boundary splitting, filename path-traversal sanitization) & verify green CI (`46647137252`)

---

## Phase 3: Trusted Device Auto-Reconnect & Smart Text Actions (OTP/Call/Link)
- [x] Implement `data/TrustedDeviceRepository` (persistent random `deviceId`, display name, auth token, last-seen metadata)
- [x] Implement pairing handshake + verification + one-tap auto-reconnect chip strip on Home Hub (no re-scanning on returning network)
- [x] Optional contextual offline QR scanner (`CameraX` + `zxing:core` with immediate manual IP/PIN fallback if camera permission denied)
- [x] Implement pure-Kotlin `engine/smarttext` rule-based detector (ReDoS-safe regexes for OTP, Phone Number, HTTP/HTTPS URL, bounded `16 KB` input)
- [x] Wire Smart Text synchronization over both Phone-to-Phone TCP and Laptop HTTP `/api/text`
- [x] Build Smart Text View conditional pill chips (`Copy OTP`, `Call` via `ACTION_DIAL`, `Open Link` via `ACTION_VIEW`) with zero clutter on plain messages
- [x] Write comprehensive JVM unit tests for Smart Text detection (OTP variants, international/local phone formats, URLs, non-matching prose, adversarial inputs) and Trusted Device matching & verify green CI (`46651046006`)

---

## Phase 4: Performance Tuning, Graceful Fallbacks, Non-Intrusive Ad Slots & Play Store Polish
- [x] Tune adaptive buffer thresholds (`AdaptiveBufferAdvisor`: `64 KB`–`256 KB` + low-RAM clamp), `tcpNoDelay`, and smooth animated Compose progress (`ActiveTransferScreen`)
- [x] Harden Fallback Matrix UX (NSD -> `UDP_FALLBACK` promotion on UDP beacon -> `MANUAL_ONLY` tip, offline Wi-Fi/Hotspot prompt, port auto-shift, denied permission fallbacks)
- [x] Implement `GuardedAdSlotProvider` + `AdCooldownPolicy` (`>= 120s` & `>= 2` clean transfer completions, `0.dp` collapse offline/uncapped, `NoOpAdBannerAdapter` default)
- [x] Finalize Play Store release checks (`proguard-rules.pro`, `specs/play-store-release.md`, R8-minified `.aab` + `.apk` verified via CI run `46652871799`; add keystore secrets for Play Store upload signing)

---

## Decision Log
| Date | Decision | Rationale |
|---|---|---|
| 2026-12-01 | Single `:app` module with strict `engine/` (pure Kotlin) vs `platform/`/`ui/` package separation | Faster GitHub Actions CI builds, smaller APK, pure JVM unit testing without Robolectric |
| 2026-12-01 | Custom Coroutine `ServerSocket` HTTP/1.1 + `org.json` instead of Ktor/Netty/Gson | Saves several MB of APK size, eliminates reflection R8 bugs, gives exact streaming multipart disk-write control |
| 2026-12-01 | Custom Lucide vector drawables only (`res/drawable/ic_lucide_*.xml`), zero `material-icons-extended`, zero emojis | Meets strict UI rule and prevents 10+ MB icon library bloat |
| 2026-12-01 | Avoid `QUERY_ALL_PACKAGES` & `MANAGE_EXTERNAL_STORAGE`; use `<queries>` launcher intent + SAF + `MediaStore` | Required for clean Google Play Store approval |
| 2026-12-01 | GPU-light Dark Liquid Glass via alpha fills + hairline gradients (no live `Modifier.blur`) | Prevents frame drops on low-end / older Android GPUs |
| 2026-12-01 | CI provisions Gradle `8.11.1` via `gradle/actions/setup-gradle@v4` (`validate-wrappers: false`) | Avoids committing binary `gradle-wrapper.jar` while keeping `gradle-wrapper.properties` synced for AGP `8.9.2` + Kotlin `2.1.0` |
| 2026-12-01 | Pure-Kotlin `MiniJson` inside `engine/util` instead of Android `org.json` inside `engine/` | Avoids `org.json not mocked` errors in JVM unit tests with zero external dependencies |
| 2026-12-01 | Offline QR scanner via `CameraX 1.4.2` + `zxing:core` + `hardware.camera required="false"` | 100% offline scan without Google Play Services module download; safe Play Store tablet compatibility |
| 2026-12-01 | `GuardedAdSlotProvider` + `AdBannerAdapter` plug-in boundary instead of bundling AdMob SDK without an App ID | Prevents AdMob cold-start crashes and avoids unnecessary `AD_ID` / SDK bloat until real AdMob App ID is configured |
| 2026-12-01 | Reactive `LocalNetworkManager` (`TRANSPORT_WIFI` NetworkCallback, `RECEIVER_EXPORTED` Wi-Fi/AP broadcasts, `ON_RESUME` probe) + in-app `Settings.Panel.ACTION_WIFI` prompt | Fixes offline Wi-Fi/Hotspot detection without requiring `NET_CAPABILITY_INTERNET` and auto-resumes user flows |
| 2026-12-01 | Laptop-side offline JS QR generator + phone camera scan (`POST /api/pair/request`, `GET /api/pair/status`) + unified single-screen web UI | Replaces impractical laptop-webcam QR scanning with natural phone-scans-laptop QR pairing and 1-click unified transfers |
| 2026-12-01 | Cancel HTTP upload/download via tracked `Job` + client `Socket` close + `MultipartStreamParser` `shouldCancel` & `finally` abort | Ensures Cancel Transfer stops browser uploads/downloads immediately and deletes `.part` / `MediaStore IS_PENDING` files |
| 2026-12-01 | RFC1918-validated non-cellular interface fallback (`LocalNetworkManager`) + `TETHER_SETTINGS` `resolveActivity` tablet check + opaque modal dialog (`#111827` 0.97 alpha, `0.74f` scrim) | Fixes Wi-Fi-only tablet detection, hides unsupported Hotspot Settings, stops background text bleed-through, and keeps metrics single-line |
| 2026-12-01 | Byte-offset TCP resume (`ControlMessage.Accept.resumeOffsets` + `pauseForResume` / `ResumableSendSession`), `PeerActionDialog` on tap/hold, and auto-cleared outbound queue | Fixes Trusted Device re-sending completed files, enables true byte-offset resume on unexpected disconnects, and gives clear Remove Device UI |
| 2026-12-01 | `WifiManager.WifiLock` (`FULL_LOW_LATENCY`/`FULL_HIGH_PERF`), 2 MB TCP socket buffers pre-bind/connect, 256–512 KB stream buffers, pipelined ACKs & 8 MB UI progress delta | Maximizes 5 GHz / Wi-Fi 6 / Hotspot transfer speeds while keeping low-RAM clamp (`64 KB`) and smooth UI responsiveness |
| 2026-12-01 | Wi-Fi Direct (`WifiP2pManager`) discovery, `_landropx._tcp` DNS-SD TXT & automatic P2P group connection with UDP client-to-GO beacon | Enables zero-router, zero-hotspot Phone-to-Phone transfers when both devices simply have Wi-Fi ON |

---

## Post-Phase 4 Device Testing Fixes
- [x] Fix offline-first Wi-Fi & Hotspot readiness (`NetworkStateEvaluator` ignoring `NET_CAPABILITY_INTERNET`/`VALIDATED`, `ConnectivityManager` LinkProperties + `NetworkInterface` enumeration)
- [x] Add real-time network monitors (`TRANSPORT_WIFI` `NetworkCallback`, `RECEIVER_EXPORTED` `WIFI_STATE_CHANGED`/`WIFI_AP_STATE_CHANGED` receiver, `ON_RESUME` re-probe)
- [x] Add one-tap in-app `WifiRequiredDialog` (`Settings.Panel.ACTION_WIFI` on API 29+, Hotspot Settings fallback) with auto-dismiss & auto-proceed
- [x] Replace phone-side Laptop QR with large URL + bookmark hint + `Scan Laptop QR to Pair`, and embed pure-JS offline QR SVG generator + unified Send/Receive screen in `assets/web/index.html`
- [x] Update `specs/ui-context.md` (§3.2) and add `NetworkStateEvaluatorTest` + `LaptopPairingManagerTest` (with real ZXing decode verification)
- [x] Fix `Cancel Transfer` for active Laptop HTTP Server uploads/downloads (`LaptopHttpServer`, `MultipartStreamParser`, `TransferCoordinator`) with immediate UI transition & partial file cleanup
- [x] Fix `ActiveTransferScreen` metrics layout (dedicated `Transferred` row + non-wrapping `Speed`/`Remaining` row with `maxLines = 1, softWrap = false`)
- [x] Harden `WifiRequiredDialog` modal readability (`0.74f` black scrim + `0.97f` alpha `#111827` elevated surface with `1.dp` `#2AFFFFFF` border)
- [x] Fix Wi-Fi-only tablet LAN detection (any active non-cellular RFC1918 interface + Ethernet/LinkProperties fallback, distinct `Wi-Fi On · Connect to a network` state, hide unsupported `Hotspot Settings`) & expand unit tests
- [x] Fix `WifiRequiredDialog` title truncation, add `PeerActionDialog` (Hold for Remove Device / Send / Resume), clear completed queue & support true byte-offset resume on interrupted transfers
- [x] Tune transfer engine speed (`WifiLock`, 2 MB TCP buffers pre-bind/connect, 256–512 KB chunk/storage buffers, pipelined `FileAck`s, throttled UI recompositions) & verify in CI
- [x] Add full **Wi-Fi Direct (`WifiDirectManager`)** Phone-to-Phone mode (zero router, zero hotspot — both phones only need Wi-Fi ON; `p2pAddress` saved in `TrustedDeviceRecord`; Laptop Mode gates cleanly on local Wi-Fi IP)
