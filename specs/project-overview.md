# LanDropX — Project Overview

## 1. Product Vision
**LanDropX** is an offline-first, ultra-fast local network file, `.apk`, and smart-text transfer Android application. It is engineered for minimal APK footprint, low RAM/battery load on entry-level devices, zero-install cross-platform sharing with laptops, cloud builds via GitHub Actions, and Google Play Store distribution.

## 2. Target Platform & Distribution
- **Client App:** Native Android (`minSdk = 26`, `targetSdk = 35`)
- **Laptop/Desktop Support:** Zero-install web client via any modern desktop or mobile browser
- **Build Environment:** GitHub Actions cloud runners (`.apk` for testing, signed `.aab` for Play Store)
- **Distribution:** Google Play Store (privacy-first, local-only data flow)

## 3. Core Capabilities

### 3.1 Phone-to-Phone Offline Transfer
- Transfers files directly over local Wi-Fi LAN or mobile hotspot with **zero internet requirement**.
- Supported payloads:
  - `.apk` files and user-installed app packages (via safe launcher-intent queries or file picker)
  - Photos, videos, documents, folders/multi-file batches, and archives (`.zip`, `.rar`, `.7z`, etc.)
  - Quick text messages and notes
- Streamed, chunked I/O prevents out-of-memory spikes even on multi-gigabyte video or `.apk` transfers.

### 3.2 Phone <-> Laptop (Zero-Install Browser Mode)
- Phone hosts a lightweight embedded local HTTP/1.1 web server (`http://<Local-IP>:<Port>`).
- Laptop connects via any browser by scanning a QR code or entering the local URL.
- Supports bidirectional transfer:
  - **Phone -> Laptop:** Browse and download shared files/`.apk` items with HTTP range support.
  - **Laptop -> Phone:** Drag-and-drop or select files to upload directly to Phone storage (`Downloads/LanDropX`).
  - **Text Sync:** Send/receive quick text snippets between phone and laptop browser.
- **Zero software installation** required on Windows, macOS, or Linux laptops.

### 3.3 Frictionless Auto-Reconnect
- First-time pairing exchanges and persists a random local `deviceId`, display name, and shared pairing token in local trusted-device storage.
- On subsequent connections over the same Wi-Fi router or mobile hotspot, devices auto-discover and reconnect in one tap (or automatically when enabled) without re-scanning QR codes.

### 3.4 Smart Text Actions (Offline, Rule-Based)
- Pure local regex/rule-based parser (zero ML models, zero cloud APIs, negligible CPU/RAM cost).
- Automatically detects actionable entities inside shared text notes:
  - **OTP Codes** -> `Copy OTP` pill action
  - **Phone Numbers** -> `Call` pill action (opens system Dialer via `ACTION_DIAL`)
  - **URLs / Links** -> `Open Link` pill action (opens default browser via `ACTION_VIEW`)
- Plain text without detected entities stays clean with zero extraneous chips.

## 4. Non-Functional Priorities
1. **Minimal APK Size & Low Hardware Load:** Avoid bloated libraries/frameworks; keep idle RAM, storage, and GPU overdraw minimal for older/low-end phones.
2. **Adaptive Speed:** Utilize maximum available local Wi-Fi link speed (`2.4 GHz`, `5 GHz`, `Wi-Fi 6`) with adaptive buffer sizing.
3. **Graceful Fallbacks:** Discovery, band, port, or permission failures automatically degrade to working local alternatives (UDP beacon, manual IP:Port, hotspot browser mode) with clear status feedback—never crash or dead-end.
4. **Offline Privacy:** Core file/text transfer never leaves the local network; zero telemetry or cloud relay servers.
5. **Respectful Monetization:** Single quiet, non-blocking ad slot strictly on the Transfer Complete screen (below action buttons) with cooldown caps; zero ads during active transfers.

## 5. Explicit Non-Goals
- User accounts, login flows, or cloud storage/relay servers.
- Heavy AI/LLM/NLP models for text parsing.
- Broad Play-Store-restricted permissions (`MANAGE_EXTERNAL_STORAGE`, `QUERY_ALL_PACKAGES`).
- Multi-platform native desktop binaries (replaced by Zero-Install Browser Mode).
