# LanDropX v2 — UI/UX & Visual Context

## §1. Aesthetic & Performance: Matte Dark Utility (Zero Gradient Clutter)
- **Theme Mode:** Dark-first single cohesive matte theme (no light-mode clutter, zero radial/color-blob gradients, zero live `Modifier.blur()`).
- **Color Tokens:**
  - `CanvasBg`: `#0A0D12` (pure solid matte charcoal-black — zero neon/radial gradient accents).
  - `GlassSurface`: `#131720` solid opaque surface + `1.dp` neutral hairline border `#FFFFFF` at `0.07f` alpha.
  - `GlassElevated`: `#191F2B` solid elevated surface + `1.dp` neutral hairline border `#FFFFFF` at `0.11f` alpha.
  - `ModalScrim`: `Color.Black.copy(alpha = 0.78f)` (strictly `>= 0.72f`).
  - `ModalSurface`: `#12161F` solid opaque (`0.98f` alpha) + `1.dp` border `#FFFFFF` at `0.12f` alpha.
  - `AccentPrimary`: `#38BDF8` (Electric Cyan — reserved strictly for primary CTAs, progress bars, active states & focus rings; never blanket card borders)
  - `AccentSuccess`: `#34D399` (Emerald)
  - `AccentWarning`: `#FBBF24` (Amber)
  - `AccentDanger`: `#FB7185` (Rose)
  - `TextPrimary`: `#F8FAFC`, `TextSecondary`: `#94A3B8`, `TextMuted`: `#64748B`.
- **Corner Radii:** Cards `18.dp`, Buttons `12.dp`, Pills `999.dp`, Modals `22.dp`.

## §2. Strict Icon, Copy & Modal Readability Rules
### §2.1 100% Custom Lucide Vector Icons (Zero Emojis)
- **Zero Emojis:** Emojis are strictly prohibited in all screens, buttons, pills, error messages, and notifications.
- **Icon Asset Naming:** `res/drawable/ic_lucide_<name>.xml` (`24dp` viewport, `strokeWidth="2"`, `strokeLineCap="round"`, `strokeLineJoin="round"`).
- **Required Icon Set:**
  - Navigation/Actions: `ic_lucide_send`, `ic_lucide_download`, `ic_lucide_arrow_left`, `ic_lucide_x`, `ic_lucide_plus`, `ic_lucide_skip_forward`, `ic_lucide_pause`, `ic_lucide_play`, `ic_lucide_copy`, `ic_lucide_check`
  - Connectivity/QR & Devices: `ic_lucide_wifi`, `ic_lucide_wifi_off`, `ic_lucide_qr_code`, `ic_lucide_scan_line`, `ic_lucide_refresh_cw`, `ic_lucide_keyboard`, `ic_lucide_laptop`
  - Payloads/Status & Smart Text: `ic_lucide_package`, `ic_lucide_image`, `ic_lucide_video`, `ic_lucide_file_text`, `ic_lucide_archive`, `ic_lucide_folder_open`, `ic_lucide_check_circle`, `ic_lucide_alert_triangle`, `ic_lucide_shield_check`, `ic_lucide_message_square_text`, `ic_lucide_phone`, `ic_lucide_external_link`.

### §2.2 Strict Modal Readability Rule
- All confirmation dialogs, Wi-Fi prompts, insufficient-storage alerts, and manual IP/PIN dialogs MUST wrap content in `ModalScrim` (`>= 0.72f` black) and `ModalSurface` (`#111827` at `0.96f–0.98f` alpha) so underlying screen text NEVER bleeds through.

### §2.3 Feather-Light Scroll & Zero-Lag List Rules (Phase 5)
- **Target Lists:** **Transfer Complete file list**, **Installed App (`.apk`) picker list**, and **File/Queue list** across Picker and Active Transfer.
- **Stable Keys & Immutable Models:** Every `LazyColumn` / `LazyRow` item MUST declare a stable `key = { ... }` and `contentType = { ... }`. Every row UI state class MUST be annotated `@Immutable` with pre-formatted size/status strings and tabular numerals (`tnum`) so scrolling allocates zero formatting objects.
- **Zero Main-Thread Icon/Thumbnail Decoding:** `PackageManager.getApplicationIcon` and media thumbnails MUST NEVER decode synchronously during composition or scroll. Load asynchronously on `Dispatchers.IO`, downsampled to exact display `px` size (e.g., `48.dp`), and store in a bounded in-memory `LruCache` so scrolling back and forth is instant with flat placeholder fallback.
- **Zero Per-Item Allocations & Flat Overdraw:** Hoist `Brush`, `RoundedCornerShape`, `TextStyle`, and `Modifier` chains outside item composables. Avoid per-item elevation shadows, complex multi-layer gradients, or overlapping alpha layers inside scrolling rows — render flat, crisp dark glass rows (`1.dp` border + single alpha fill).

## §3. Screen-by-Screen Specification (Minimal Uncluttered Flow)
### §3.1 Screen 1 — Home Screen
- **Top Bar:** `LanDropX` wordmark (left) + full unclipped Live Wi-Fi Status Pill (right):
  - `Ready`: `ic_lucide_wifi` (Emerald) + `Wi-Fi Ready · <IP>`
  - `WifiOnNoNetwork`: `ic_lucide_wifi` (Amber) + `Wi-Fi On · Connect to a network`
  - `Off`: `ic_lucide_wifi_off` (Rose) + `Wi-Fi Off`
- **Main Content:** **Send** and **Receive** remain the two dominant hero Liquid Glass cards (`Send` with `ic_lucide_send` + `"Apps, photos, videos & files"`; `Receive` with `ic_lucide_download` + `"Scan QR or open receiver"`), followed by a compact, balanced 2-tile utility row tucked quietly below (`Laptop` with `ic_lucide_laptop` + `"Browser Sync"` and `Smart Text` with `ic_lucide_message_square_text` + `"Phone & PC Notes"`). Keep Home completely free of tabs, history clutter, or ad banners, and never crowd the Top Bar Wi-Fi pill.
- **Gating Behavior:**
  - Tapping Send/Receive when `Off`: opens opaque **Turn On Wi-Fi** modal (`Settings.Panel.ACTION_WIFI` / `ACTION_WIFI_SETTINGS`) and auto-proceeds once ready.
  - Tapping Send/Receive when `WifiOnNoNetwork`: opens opaque **Connect to a Wi-Fi or Hotspot** modal with quick Wi-Fi Settings button.

### §3.2 Sender Payload Sheet / Step (Triggered by Home -> Send)
- Clean two-tab selector: **Apps (.apk)** (searchable installed launcher apps with app icon + APK size) and **Files & Media** (triggers SAF multi-select picker / Photo Picker).
- Sticky bottom bar showing selected count + total MB/GB + **Generate QR & Send** button.

### §3.3 Screen 2 — Connect Screen (QR / Scan + Broken-Camera Role Swap)
- **Header:** Back button + clear role badge (`Sending X files (Y MB)` or `Ready to Receive`).
- **Primary Mode (Default):**
  - **Sender:** Displays crisp white-backed QR code (`>= 220.dp` with `16.dp` quiet zone inside dark glass card) + readable `IP:Port` & 6-digit `PIN` chip.
  - **Receiver:** Displays CameraX live viewfinder with clean cyan corner brackets.
- **Mandatory One-Tap Role Swap Toggle (Both Send & Receive):**
  - Prominent button directly below QR/Scanner:
    - On Scanner view: **"Camera issue? Switch to QR"** (`ic_lucide_qr_code`)
    - On QR view: **"Can't scan? Switch to Scan"** (`ic_lucide_scan_line`)
  - Tapping swaps QR <-> Scanner instantly while displaying clear subtitle: *"Transfer direction stays unchanged (You are still Sending / Receiving)"*.
  - If `CAMERA` permission is denied, replace viewfinder cleanly with an inline card offering **Grant Camera** and primary **Switch to QR Mode**.
- **Manual IP/PIN Fallback:** Secondary pill button **"Enter IP / PIN manually"** opening opaque modal for host IP + PIN entry.

### §3.4 Screen 3 — Active Transfer Screen (100% Focus, Zero Ads)
**Strict Layout Rules (Non-Negotiable):**
- Every numeric counter (sizes, `MB/s`, ETA, file index, `%`) MUST use `fontFeatureSettings = "tnum"`, `maxLines = 1`, `softWrap = false`.
- **Zero overlap and zero mid-word wrapping** at `320dp` width and up.
- **Mandatory Vertical Row Stack:**
  1. **Session Header Row:** Peer label (`Sending to ...` / `Receiving from ...`) + batch counter pill (`3 / 12`, `tnum`).
  2. **Current File & Progress Card:**
     - Row A: File category Lucide icon + filename (`maxLines = 1, overflow = TextOverflow.Ellipsis`) + percent (`64%`, `tnum`).
     - Row B: Smooth `LinearProgressIndicator` (`8.dp` height, rounded ends).
     - Row C (Transferred Size): Single dedicated row — e.g. `412.5 MB / 1.24 GB` (`tnum`, `maxLines = 1`, `softWrap = false`).
     - Row D (Speed + Remaining Time): Two spaced items in `Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween)` — Left: `48.2 MB/s` (`tnum`, `maxLines = 1`), Right: `18s left` (`tnum`, `maxLines = 1`).
  3. **Live Queue List:** Compact card showing upcoming/completed items with per-item **Skip** (`ic_lucide_skip_forward`) on queued/active items + **Add Files** (`ic_lucide_plus`, Sender side).
  4. **Primary Controls Row (Bottom Sticky):**
     - **Pause / Resume** button (`ic_lucide_pause` / `ic_lucide_play`, `weight(1f)`, `minHeight = 52.dp`).
     - **Cancel** button (`ic_lucide_x`, Rose accent, `weight(1f)`, `minHeight = 52.dp`) — immediately stops job + closes sockets + cleans incomplete files.

### §3.5 Screen 4 — Transfer Complete Screen + Quiet Ad Slot
- **Summary Card:** `ic_lucide_check_circle` (or warning icon if partial/skipped/cancelled), total files transferred, total size, average speed (`MB/s`), elapsed duration (`tnum`).
- **1-Tap Contextual Action List (Receiver):**
  - `.apk` files -> **Install APK** button (`ic_lucide_package`)
  - Media/Documents -> **Open** button (`ic_lucide_folder_open`)
- **Primary Actions Row:** **Send More** / **Receive Again** + **Done** (navigates to Home).
- **Lightweight Transferred File List (Phase 5):** Render transferred items lazily with compact `@Immutable` rows, stable keys, pre-formatted sizes/labels, hoisted borders/modifiers, and async cached icons/thumbnails so scrolling 50–500 transferred files remains effortless at 60/120fps.
- **Quiet Non-Intrusive Ad Slot (Phase 4 ONLY):**
  - Strictly placed BELOW primary actions with `Spacer(Modifier.height(24.dp))` (`>= 24.dp` separation).
  - **Eligibility Rules:** Only visible when ALL are true:
    1. `completedTransferCount >= 2`
    2. `elapsedSecondsSinceLastAd >= 120`
    3. Device has active internet-capable connectivity (`NET_CAPABILITY_VALIDATED`) AND ad loaded cleanly.
  - Otherwise MUST collapse to **`0.dp` height** (`AnimatedVisibility` / omitted layout — never reserve empty card space!).

### §3.6 Screen 5 — Zero-Install Laptop Browser Mode (Phase 6)
- **Phone Control Screen:** Accessed from Top Bar **Laptop Mode** pill (`ic_lucide_laptop`). Displays active local Wi-Fi/Hotspot server address (`http://<ip>:<port>`), `Copy` button (`ic_lucide_copy`), `Scan Laptop QR` button (`ic_lucide_scan_line`) to scan offline pairing QRs generated on the **Laptop browser screen** (phone camera scans — never laptop webcam), phone-offered files list (`Add Files` / clear) for laptop downloads, live upload/download progress card with `tnum` metrics, and instant working **Cancel**.
- **Built-In Laptop Web UI (`assets/web/index.html`):** Zero-CDN self-contained Dark Liquid Glass page matching LanDropX styling with inline Lucide SVGs. Unified single-screen layout supporting:
  - **Send to Phone:** Drag-and-drop / file picker streaming upload directly to storage with live progress bar and instant **Cancel**.
  - **Receive from Phone:** 1-click file download cards backed by HTTP `Range` (`206`) support.
  - **Pairing QR & Smart Text:** Offline SVG/Canvas pairing QR when approval is needed, plus synchronized Smart Text quick note box (`/api/text`).

### §3.7 Screen 6 — Uncluttered Smart Text (Phase 6)
- **Access & Layout:** Opened from the **Smart Text** utility tile below Home hero cards (`ic_lucide_message_square_text`), or inline via the compact **Text** modal during active file transfers. Includes a clean **Phone-to-Phone Pairing** bar (`Show QR` / `Scan Phone` / `Manual IP & PIN` via `0x50 TEXT_SYNC` for standalone bidirectional mobile-to-mobile notes), Dark Liquid Glass text composer (`<= 16 KB` counter), `Send / Sync` button, and recent synced snippets list (`LazyColumn` with stable keys).
- **Zero-Clutter Action Pills:** Plain text entries render **zero** extra chips. Only when offline local regex detection matches an entity do compact tinted pills appear inline below that snippet:
  - **OTP Detected:** `Copy OTP` pill (`ic_lucide_copy`)
  - **Phone Number Detected:** `Call` pill (`ic_lucide_phone`, `Intent.ACTION_DIAL`)
  - **HTTP/HTTPS URL Detected:** `Open Link` pill (`ic_lucide_external_link`, `Intent.ACTION_VIEW`)
