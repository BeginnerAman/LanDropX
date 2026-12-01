# LanDropX v2 — Project Overview

## §1. Product Identity & Core Mission
- **App Name:** `LanDropX`
- **Architecture:** Clean-slate v2, single-module (`:app`), offline-first Android application.
- **Mission:** Ultra-fast, zero-bloat local Wi-Fi file and `.apk` transfer utility engineered for Google Play Store distribution and built via GitHub Actions cloud CI.
- **Zero-Taam-Jhaam Principle:** Both devices need only **Wi-Fi ON** on the same local network or mobile hotspot. Zero user accounts, zero internet requirement, zero cloud relays, zero clutter.

## §2. Target Environment & Distribution
- **Platform:** Android phones and Wi-Fi-only tablets (`minSdk = 26`, `compileSdk = 35`, `targetSdk = 35`).
- **Build & CI:** GitHub Actions cloud CI (`ubuntu-latest`) for unit tests, Android Lint, debug builds, and signed R8 `.aab` / `.apk` releases.
- **Distribution:** Google Play Store compliant (strictly scoped permissions, zero `MANAGE_EXTERNAL_STORAGE`, zero `QUERY_ALL_PACKAGES`, optional camera hardware declaration).

## §3. Core Capabilities & Supported Payloads
- **Supported Payloads:**
  - Installed user apps (`.apk` base APK extracted from `ApplicationInfo.sourceDir` using Play-Store-safe `<queries>` launcher intent discovery — never `QUERY_ALL_PACKAGES`).
  - Arbitrary `.apk` files, photos, videos, documents, archives (`.zip`, `.7z`, etc.), and large multi-file batches via Storage Access Framework (`ACTION_OPEN_DOCUMENT` with multi-select) / system Photo Picker.
- **Split-APK Note:** When inspecting installed apps, detect split APKs (`splitSourceDirs`); export base APK when standalone, or surface clear user notice / bundle export guidance rather than silently producing an un-installable partial APK.

## §4. Connection Model & Broken-Camera Role Swap
- **Default QR Flow:**
  - **Sender** hosts a local TCP socket and displays a high-contrast QR code (`ip`, `port`, `pin`, `hostRole=SENDER`).
  - **Receiver** scans the QR code and connects immediately.
- **One-Tap Broken-Camera Role Swap (Mandatory):**
  - Both Send and Receive connection screens expose a prominent **"Camera issue? Switch to QR / Scan"** toggle.
  - If either device has a broken/missing camera, denied camera permission, or tablet hardware limitation, that device switches to **displaying the QR code** (`hostRole=RECEIVER` or `hostRole=SENDER`) while the working-camera device **scans it**.
  - **Immutable Transfer Direction:** Swapping who hosts the QR/TCP listener NEVER flips who sends files and who receives files.
- **Manual IP + PIN Fallback:** Both screens provide a clean local `IP:Port` + `PIN` fallback when neither camera is usable.

## §5. Speed, Reliability & UX Guarantees
- **Speed:** Kernel zero-copy via `FileChannel.transferTo()`, automatic fallback to pooled direct `ByteBuffer` adaptive chunking (`64 KB–256 KB`), and multi-stream pipelining (`2–4` persistent TCP streams) for small-file batches.
- **Reliability:** Pre-transfer storage validation (`StatFs`), true byte-level pause/resume via `.part` / `MediaStore` pending state, `CRC32` integrity verification before finalization, foreground `dataSync` service with bounded wake lock, live queue add/skip, and instant socket-closing **Cancel**.
- **Feather-Light UI & Monetization:** GPU-lightweight Dark Liquid Glass UI, 60/120fps scroll performance (`@Immutable` row models, stable `key`/`contentType`, async downsampled `Dispatchers.IO` icon/thumbnail `LruCache`, zero-allocation list items), 100% custom Lucide vector icons (`ic_lucide_*.xml`), zero emojis, zero live `Modifier.blur()`, opaque readable modals, and a single quiet ad slot strictly on **Transfer Complete** (Phase 4 only, offline-collapsing to `0.dp`).

## §6. Zero-Install Laptop Browser Mode & Uncluttered Smart Text (Phase 6)
- **Uncluttered Home Layout:** Home keeps **Send** and **Receive** as the two dominant hero cards above a slim two-tile utility row for **Laptop** (`ic_lucide_laptop`) and **Smart Text** (`ic_lucide_message_square_text`), leaving the Top Bar strictly for `LanDropX` and the full unclipped **Wi-Fi Status Pill**.
- **Zero-Install Laptop Browser Mode:** Lightweight custom coroutine HTTP/1.1 server bound to active local Wi-Fi/Hotspot IPv4 (`8080`, auto-stepping `8081..8099`) serving a zero-CDN self-contained Dark Liquid Glass web UI (`assets/web/index.html`) with inline Lucide SVGs. Phone displays local URL + Copy + `Scan Laptop QR`; when pairing/approval is used, the QR renders offline on the **Laptop browser screen** so the **Phone camera** scans it (never requiring a laptop webcam). Supports streaming **Send to Phone** uploads (zero whole-file RAM buffering, instant working **Cancel**) and **Receive from Phone** 1-click downloads with HTTP `Range` (`206`) support.
- **Uncluttered Smart Text (Mobile-to-Mobile + Laptop + Active Transfer):** Bidirectional Phone-to-Phone TCP pairing (`Show QR` / `Scan Phone` / `Manual IP & PIN` via `0x50 TEXT_SYNC`, usable standalone OR during active file transfers) plus Laptop HTTP `/api/text` (`<= 16 KB`), paired with pure-Kotlin ReDoS-safe regex detection surfacing compact pills *only* when entities are present: **OTP** (`Copy OTP`), **Phone Number** (`Call` via `ACTION_DIAL`), and **HTTP/HTTPS URL** (`Open Link` via `ACTION_VIEW`). Plain text renders **zero** extra chips.

## §7. Explicit Non-Goals (Out of Scope)
- Cloud storage sync, accounts, login/registration, analytics bloat, or social sharing feeds.
- Bluetooth file transfer or complex Wi-Fi Direct group negotiation hacks (pure TCP + lightweight local HTTP/1.1 over Wi-Fi/Hotspot LAN).
- Multi-module Gradle architecture, heavy DI frameworks, Ktor/Netty HTTP servers, CDN web dependencies, ML/NLP entity SDKs, reflection JSON serializers, bloated icon packs, or `CALL_PHONE` permission.
