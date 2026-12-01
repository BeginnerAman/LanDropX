# LanDropX v2 — UI/UX & Visual Context

## §1. Aesthetic & Performance: GPU-Lightweight Dark Liquid Glass
- **Theme Mode:** Dark-first single cohesive theme (no light-mode clutter).
- **Color Tokens:**
  - `CanvasBg`: `#0B0F17` (deep obsidian background with subtle static radial gradient accents — **zero live `Modifier.blur()`**).
  - `GlassSurface`: `#121826` at `0.82f` alpha + `1.dp` border `#FFFFFF` at `0.12f` alpha.
  - `GlassElevated`: `#182235` at `0.88f` alpha + `1.dp` border `#38BDF8` at `0.24f` alpha.
  - `ModalScrim`: `Color.Black.copy(alpha = 0.76f)` (strictly `>= 0.72f`).
  - `ModalSurface`: `#111827` at `0.97f` alpha (strictly `0.96f–0.98f`) + `1.dp` border `#FFFFFF` at `0.14f` alpha.
  - `AccentPrimary`: `#38BDF8` (Electric Cyan)
  - `AccentSuccess`: `#34D399` (Emerald)
  - `AccentWarning`: `#FBBF24` (Amber)
  - `AccentDanger`: `#FB7185` (Rose)
  - `TextPrimary`: `#F8FAFC`, `TextSecondary`: `#94A3B8`, `TextMuted`: `#64748B`.
- **Corner Radii:** Cards `20.dp`, Buttons `14.dp`, Pills `999.dp`, Modals `24.dp`.

## §2. Strict Icon, Copy & Modal Readability Rules
### §2.1 100% Custom Lucide Vector Icons (Zero Emojis)
- **Zero Emojis:** Emojis are strictly prohibited in all screens, buttons, pills, error messages, and notifications.
- **Icon Asset Naming:** `res/drawable/ic_lucide_<name>.xml` (`24dp` viewport, `strokeWidth="2"`, `strokeLineCap="round"`, `strokeLineJoin="round"`).
- **Required Icon Set:**
  - Navigation/Actions: `ic_lucide_send`, `ic_lucide_download`, `ic_lucide_arrow_left`, `ic_lucide_x`, `ic_lucide_plus`, `ic_lucide_skip_forward`, `ic_lucide_pause`, `ic_lucide_play`, `ic_lucide_copy`, `ic_lucide_check`
  - Connectivity/QR: `ic_lucide_wifi`, `ic_lucide_wifi_off`, `ic_lucide_qr_code`, `ic_lucide_scan_line`, `ic_lucide_refresh_cw`, `ic_lucide_keyboard`
  - Payloads/Status: `ic_lucide_package`, `ic_lucide_image`, `ic_lucide_video`, `ic_lucide_file_text`, `ic_lucide_archive`, `ic_lucide_folder_open`, `ic_lucide_check_circle`, `ic_lucide_alert_triangle`, `ic_lucide_shield_check`.

### §2.2 Strict Modal Readability Rule
- All confirmation dialogs, Wi-Fi prompts, insufficient-storage alerts, and manual IP/PIN dialogs MUST wrap content in `ModalScrim` (`>= 0.72f` black) and `ModalSurface` (`#111827` at `0.96f–0.98f` alpha) so underlying screen text NEVER bleeds through.

## §3. Screen-by-Screen Specification (Minimal 4-Screen Flow)
### §3.1 Screen 1 — Home Screen
- **Top Bar:** `LanDropX` wordmark (left) + Live Wi-Fi Status Pill (right):
  - `Ready`: `ic_lucide_wifi` (Emerald) + `Wi-Fi Ready · <IP>`
  - `WifiOnNoNetwork`: `ic_lucide_wifi` (Amber) + `Wi-Fi On · Connect to a network`
  - `Off`: `ic_lucide_wifi_off` (Rose) + `Wi-Fi Off`
- **Main Content:** **ONLY two large liquid glass cards** (`Send` with `ic_lucide_send` + `"Apps, photos, videos & files"`; `Receive` with `ic_lucide_download` + `"Scan QR or open receiver"`). No extra tabs, history clutter, or banners.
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
- **Quiet Non-Intrusive Ad Slot (Phase 4 ONLY):**
  - Strictly placed BELOW primary actions with `Spacer(Modifier.height(24.dp))` (`>= 24.dp` separation).
  - **Eligibility Rules:** Only visible when ALL are true:
    1. `completedTransferCount >= 2`
    2. `elapsedSecondsSinceLastAd >= 120`
    3. Device has active internet-capable connectivity (`NET_CAPABILITY_VALIDATED`) AND ad loaded cleanly.
  - Otherwise MUST collapse to **`0.dp` height** (`AnimatedVisibility` / omitted layout — never reserve empty card space!).
