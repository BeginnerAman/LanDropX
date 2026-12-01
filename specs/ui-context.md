# LanDropX — UI Context, Visual System & Ad Psychology

## 1. Visual Aesthetic: Dark Liquid Glass (GPU-Lightweight)
- **Design Goal:** Translucent frosted dark glass aesthetic with smooth depth and zero GPU stutter on low-end / older Android devices.
- **Color Palette Tokens:**
  - `BgCanvas`: `#0B0F17` (deep dark slate primary background)
  - `BgElevated`: `#111827` (sheet / drawer base)
  - `GlassSurface`: `#14FFFFFF` (8% white translucent fill) / `#0DFFFFFF` (5% resting card)
  - `GlassBorder`: `#24FFFFFF` (subtle `1.dp` hairline border; top-edge specular gradient `#33FFFFFF` -> `#0DFFFFFF`)
  - `TextPrimary`: `#F8FAFC`
  - `TextSecondary`: `#94A3B8`
  - `AccentPrimary`: `#38BDF8` (Electric Cyan — Send, active links, progress fill)
  - `AccentSuccess`: `#34D399` (Emerald — Connected, Ready, Transfer Complete)
  - `AccentWarning`: `#FBBF24` (Amber — Hotspot/Fallback notice)
  - `AccentDanger`: `#F87171` (Coral Red — Cancel / Error)
- **Low-End Device GPU Rules:**
  - **NEVER** apply real-time `Modifier.blur()` or `RenderEffect` over scrolling lists, progress indicators, or dynamic surfaces.
  - Simulate liquid-glass depth purely using layered low-alpha gradients, crisp `1.dp` hairline borders, and static low-opacity ambient radial washes (`alpha <= 0.14`) on the root canvas.
  - Use `fontFeatureSettings = "tnum"` (tabular numerals) for speeds (`MB/s`), percentages, file sizes, and timers to eliminate layout jitter.

## 2. Strict Iconography Rule (Zero Emojis)
- **100% Lucide Vector Icons:** All icons across Android (`res/drawable/ic_lucide_*.xml`, `24dp`, `strokeWidth = 1.8–2.0`) and Laptop Web UI (inline 24x24 Lucide SVG paths) MUST use Lucide icons.
- **ZERO Emojis:** Never render Unicode emojis anywhere in screens, buttons, chips, file lists, notifications, empty states, or web UI.
- **Core Lucide Icon Mapping:**
  - Send: `send` | Receive: `download` | Laptop Browser: `laptop` | Network/Wi-Fi: `wifi` / `wifi-off`
  - QR: `qr-code` | Copy: `copy` | Copied/Success: `check` | Cancel/Close: `x`
  - Trusted Device: `smartphone` | Smart Text: `message-square-text` | Refresh: `refresh-cw`
  - File Types: `package` (`.apk`), `image`, `video`, `file-archive`, `file-text`, `file`
  - Smart Text Chips: `copy` (`Copy OTP`), `phone` (`Call`), `external-link` (`Open Link`)
  - Status/Security: `shield-check`, `alert-triangle`

## 3. Core Screen Specifications (Android)

### 3.1 Home / Hub Screen
- **Top Bar:** `LanDropX` brand title + compact local network status badge (`wifi` icon + e.g. `Wi-Fi 5 GHz · Ready` or `Hotspot · Local`) + **Laptop Mode** pill toggle (`laptop` icon).
- **Primary Action Hero:** Two large balanced frosted glass cards:
  - **Send** (`send` icon, cyan accent rim) -> opens picker (Files, Photos/Videos, Installed `.apk` / APK Files, or Quick Text).
  - **Receive** (`download` icon, emerald accent rim) -> opens Receive listening state (auto-discoverable + QR/PIN fallback).
- **Trusted / Recent Devices Strip:** Horizontal scrollable frosted chips (`smartphone` icon, device name, subtle emerald dot when auto-discovered nearby). Tap once to reconnect and start sending without re-scanning.
- **Smart Text Entry Card / Bar:** Compact glass card (`message-square-text` icon) showing latest snippet preview or opening the Smart Text View.

### 3.2 Laptop Browser Drawer / Bottom Sheet & Web UI
- **Android Sheet / Card:**
  - Server status indicator (`Active · Local Only`) + Start/Stop toggle (`wifi` / `x`)
  - Large, high-contrast bound URL (`http://192.168.x.x:8080`) + 1-tap **Copy URL** button (`copy` -> `check` confirmation) + bookmark hint (*"Open this URL in your laptop browser — bookmark it for 1-click access"*)
  - **Scan Laptop QR to Pair** button (`qr-code` icon — launches Phone's offline CameraX/ZXing scanner) + **Add Files** picker + fallback manual 4-digit PIN pill
  - **No phone-side QR code** is shown for the laptop webcam.
- **Laptop Browser Web UI (`assets/web/index.html`):**
  - Self-contained single-file HTML/CSS/JS mirroring `#0B0F17` Dark Liquid Glass cards, embedded pure-JS offline SVG QR generator, and inline Lucide SVGs (zero external CDNs).
  - **Laptop-Side QR Pairing:** Renders an offline scannable SVG QR code on the laptop screen (`landropx://lt?t=...&s=...`) when unpaired, auto-unlocking the moment the phone scans it (with fallback 4-digit PIN input).
  - **Zero-Friction Unified View:** Once paired, shows **Send to Phone** (drag-and-drop / click upload), **Receive from Phone** (1-click shared file & APK downloads), and **Smart Text Sync** immediately on the same single screen.

### 3.3 Active Transfer Screen
- **100% Distraction-Free Focus:**
  - Header: Target/Source device name + connection mode pill (`5 GHz Direct` / `2.4 GHz` / `Hotspot` / `Browser`).
  - Payload card: File-type Lucide icon + active filename + queue counter (`File 2 of 6`).
  - Progress zone: Smooth linear/rounded progress bar (`0%–100%`), dedicated single-line `Transferred` row below progress bar, and balanced 2-column `Speed` / `Remaining` row (`maxLines = 1, softWrap = false`, `tnum` tabular numerals).
  - Bottom action: Clear **Cancel** button (`x` icon) supporting both Phone-to-Phone TCP and Laptop HTTP transfers.
- **Modal Dialog Surface Rule:** All modal dialogs (`WifiRequiredDialog`) use a strong dark scrim (`Black @ 74%`) and an opaque elevated surface (`#111827 @ 97%`, `1.dp` `#2AFFFFFF` border, `24.dp` radius) so background content never bleeds through.
- **HARD RULE:** **ZERO ads, zero banners, zero promotional cards** anywhere on this screen.

### 3.4 Transfer Complete Screen
- Hero confirmation: Emerald glass ring with `check` icon + `Transfer Complete` title (or `Transfer Partial` / `Cancelled` state if interrupted).
- Compact summary card: Files transferred count, total size, elapsed duration, average speed (`MB/s`). Optional contextual shortcut (e.g., `View in Downloads` or `Install APK` prompt if single `.apk` received).
- **Primary Actions:** Generously spaced **Send More** (primary cyan glass button) and **Done** (secondary glass button) with clear vertical breathing room (`>= 24.dp` gap below buttons).
- **Single Quiet Ad Slot (Phase 4 Only):** Positioned strictly *below* the primary buttons (`>= 24.dp` separation), styled as a muted frosted card (`Sponsored` micro-label), collapsing to `0.dp` height when offline, disabled, or cooldown-capped.

### 3.5 Smart Text View
- Clean chronological feed of shared text notes in frosted glass cards + bottom quick-compose bar (Paste + Send).
- **Conditional Pill Chips Rule:**
  - Run local Smart Text detector on each note.
  - Render compact pill chips *only* when corresponding entities exist:
    - OTP detected -> **`Copy OTP`** (`copy` icon)
    - Phone number detected -> **`Call`** (`phone` icon, launches Dialer)
    - `http`/`https` URL detected -> **`Open Link`** (`external-link` icon, launches Browser)
  - Plain notes without OTP/phone/URL render **zero** entity chips (no visual clutter).

## 4. Non-Intrusive Ad Psychology & Guardrails
1. **Single Allowed Surface:** Transfer Complete screen *only*, strictly below **Send More** and **Done**.
2. **Never Interrupt Flows:** Zero full-screen interstitials during Send, Receive, Active Transfer, multi-file queue batches, or Smart Text interactions.
3. **Cooldown & Frequency Caps:**
   - Enforce minimum cooldown (`>= 120 seconds` between impressions) AND minimum completed transfer interval (`>= 2` completions before first ad in a fresh install/session).
   - Zero ads during initial user onboarding or single-session quick-text transfers.
4. **Offline-First Grace:** No network error spinners, no empty reserved boxes when offline; slot smoothly occupies `0.dp`.
