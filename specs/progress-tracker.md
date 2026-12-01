# LanDropX — Implementation Progress Tracker

## Current State
- **Active Phase:** Phase 3 Verified Green in CI — Awaiting confirmation for **Phase 4**
- **Last Updated:** 2026-12-01
- **Status Summary:** Phase 3 persistent `TrustedDeviceRepository` + SHA-256 auth-proof handshake, passive auto-discovery on permitted launch, offline `CameraX` + `zxing:core` QR scanner with manual IP fallback, pure-Kotlin `SmartTextDetector` (OTP/Phone/URL), Smart Text View pill chips + Paste + peer sync, and JVM unit tests implemented (`770f38a`). GitHub Actions run `46651046006` passed (`testDebugUnitTest`, `lintDebug`, `assembleDebug`).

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
- [ ] Profile memory/GC churn & Compose recomposition on large multi-file / `.apk` transfers; tune adaptive buffer thresholds
- [ ] Harden and test complete Fallback Matrix (mDNS blocked -> UDP -> manual IP; port conflict auto-shift; Hotspot mode; denied permissions)
- [ ] Implement `AdSlotProvider` with `NoOpAdSlotProvider` fallback + quiet Transfer Complete ad card (below `Send More` / `Done`, `>= 120s` & transfer-count cooldown, `0.dp` collapse offline)
- [ ] Finalize Play Store release checks (`network_security_config.xml`, R8 keep rules for `zxing`/UI/ads, privacy/data-safety audit, signed `.aab` CI verification)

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
