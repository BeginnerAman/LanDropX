# LanDropX v2 — AI Workflow & Token-Discipline Rules

## §1. Core Operating Rules
1. **Spec-First Discipline:** Do NOT invent dependencies, permissions, screens, or protocol changes outside `specs/`. If a requirement truly conflicts with Android platform rules, update the relevant spec first and note why in `specs/progress-tracker.md`.
2. **Strict Phase Isolation:** Implement ONLY the active phase in `specs/progress-tracker.md`. Do not pre-build Phase 4 ads in Phase 1 or Phase 3 pipelining in Phase 2 unless creating minimal clean interfaces explicitly required by the current phase.
3. **Surgical Context Reads:** NEVER load all 6 spec files wholesale during coding turns. Locate section headers with `rg -n "^## " specs/` and read ONLY the sections listed in the **Token-Saving Read Matrix** (`§2`) via `StartLine`/`EndLine`.
4. **Source Reading Discipline:** Search codebase with `rg -n` before opening files; read only relevant line windows (`<= 150` lines per read). Never re-read unchanged files in the same turn.
5. **No Unverified Claims:** Only report tests, lint, or builds as passing if executed after the final edit with observed pass output. Note CI-only verification explicitly if local Android SDK is absent.

## §2. Token-Saving Read Matrix (Mandatory Pre-Coding Filter)
Before starting work on any phase, read **ONLY** the mapped sections below and **SKIP** all unlisted sections:

| Phase | Read ONLY These Spec Sections | Explicitly SKIP |
| :--- | :--- | :--- |
| **Phase 1**<br>Skeleton, CI, Wi-Fi Engine & Home UI Shell | • `specs/progress-tracker.md` (Phase 1 + Active Status)<br>• `specs/code-standards.md`: `§1`, `§2`, `§3`, `§4`, `§5` (Phase 1)<br>• `specs/architecture.md`: `§1`, `§2` (`§2.1`–`§2.4`)<br>• `specs/ui-context.md`: `§1`, `§2`, `§3.1` | • `project-overview.md` (all)<br>• `architecture.md`: `§3`–`§6`<br>• `ui-context.md`: `§3.2`–`§3.5` |
| **Phase 2**<br>Payload Picker, QR + Role Swap, Zero-Copy/Fallback & Cancel | • `specs/progress-tracker.md` (Phase 2 + File Registry)<br>• `specs/project-overview.md`: `§3`, `§4`<br>• `specs/architecture.md`: `§3`, `§4.1`, `§5.4` (Cancel)<br>• `specs/code-standards.md`: `§1.2`, `§3`, `§5` (Phase 2)<br>• `specs/ui-context.md`: `§2.2`, `§3.2`, `§3.3`, `§3.4` | • `architecture.md`: `§2`, `§4.2`, `§5.1`–`§5.3`, `§6`<br>• `code-standards.md`: `§4`<br>• `ui-context.md`: `§3.1`, `§3.5` |
| **Phase 3**<br>Pause/Resume, Multi-Stream, CRC32, Storage Check & Queue | • `specs/progress-tracker.md` (Phase 3 + File Registry)<br>• `specs/architecture.md`: `§4.2`, `§5` (`§5.1`–`§5.4`)<br>• `specs/code-standards.md`: `§3`, `§5` (Phase 3)<br>• `specs/ui-context.md`: `§2.2`, `§3.4` | • `project-overview.md` (all)<br>• `architecture.md`: `§2`, `§3`, `§6`<br>• `code-standards.md`: `§1`, `§2`, `§4`<br>• `ui-context.md`: `§1`, `§3.1`–`§3.3`, `§3.5` |
| **Phase 4**<br>Foreground Service, 1-Tap Actions, Quiet Ad Slot & Release | • `specs/progress-tracker.md` (Phase 4 + File Registry)<br>• `specs/architecture.md`: `§6`<br>• `specs/code-standards.md`: `§1.1` (Ads), `§2`, `§4` (Release), `§5` (Phase 4)<br>• `specs/ui-context.md`: `§3.5` | • `project-overview.md` (all)<br>• `architecture.md`: `§2`–`§5`<br>• `ui-context.md`: `§3.1`–`§3.4` |
| **Phase 5**<br>Feather-Light Scroll & Zero-Lag UI Optimization | • `specs/progress-tracker.md` (Phase 5 + File Registry)<br>• `specs/architecture.md`: `§7`<br>• `specs/code-standards.md`: `§1.2`, `§3`, `§5` (Phase 5)<br>• `specs/ui-context.md`: `§2.3`, `§3.2`, `§3.4`, `§3.5` | • `project-overview.md` (all)<br>• `architecture.md`: `§2`–`§6`, `§8`–`§9`<br>• `ui-context.md`: `§3.1`, `§3.3`, `§3.6`–`§3.7` |
| **Phase 6**<br>Zero-Install Laptop Browser Mode & Uncluttered Smart Text | • `specs/progress-tracker.md` (Phase 6 + File Registry)<br>• `specs/project-overview.md`: `§6`<br>• `specs/architecture.md`: `§1`, `§8`–`§9`<br>• `specs/code-standards.md`: `§1.2`, `§2`, `§3`, `§5` (Phase 6)<br>• `specs/ui-context.md`: `§2.1`, `§3.1`, `§3.6`, `§3.7` | • `architecture.md`: `§2`–`§7` (except `0x50` frame check)<br>• `ui-context.md`: `§3.2`–`§3.5` |

## §3. Mandatory End-of-Turn Protocol
At the end of **EVERY** coding turn (before replying to the user), the agent MUST update `specs/progress-tracker.md`:
1. Update checkbox states (`[x]` / `[-]`) for completed or in-progress deliverables.
2. Update the **Current Active Phase** and **Next Action** header fields.
3. Append a concise row to **Session Execution Log** (`Date/Turn`, `Phase`, `Summary of Changes`, `Tests/Checks Run`).
4. Add/update any new key files in the **Implemented File Registry** so future turns do not waste tokens searching the tree.

## §4. Non-Negotiable Anti-Regression Guardrails
Verify these invariants are never broken across edits:
- [ ] **Offline Transfer Purity:** `LocalNetworkMonitor` NEVER requires `NET_CAPABILITY_INTERNET` or `NET_CAPABILITY_VALIDATED`. (In Phase 4, ONLY `AdSlotController` checks internet availability separately.)
- [ ] **Tablet Wi-Fi Detection:** IPv4 enumeration inspects all `isUp && !isLoopback` RFC 1918 interfaces — never hardcoded to `wlan0` only.
- [ ] **3-State Accuracy:** Wi-Fi radio ON without router/hotspot emits `WifiOnNoNetwork` (*"Wi-Fi On · Connect to a network"*), never *"Wi-Fi Off"*.
- [ ] **Role-Swap Direction Lock:** Broken-camera QR/Scan toggle only swaps listener vs connector; `SENDER` always sends and `RECEIVER` always receives.
- [ ] **Zero Whole-File RAM Buffering:** `.readBytes()` and full-file `ByteArrayOutputStream` never appear in transfer code.
- [ ] **Instant Cancel Unblocking:** Cancel cancels coroutine `Job` AND invokes `SocketRegistry.closeAllImmediately()` so blocking I/O terminates in `< 50 ms`.
- [ ] **UI Discipline:** Zero emojis anywhere; 100% `ic_lucide_*.xml` vectors; zero `Modifier.blur()`; modal scrim `>= 0.72f` + surface `#111827` (`0.96f–0.98f`); `tnum` + `maxLines = 1` + `softWrap = false` on transfer metrics.
- [ ] **Ad Quarantine:** Zero ad SDK calls or UI slots outside `TransferCompleteScreen`, `>= 24.dp` below primary buttons, and `0.dp` collapse when offline or under cooldown.
- [ ] **Phases 1–4 Engine Preservation (Phase 5 & 6 Guardrail):** Phase 5 and Phase 6 MUST NOT break, slow down, or alter existing verified Phone-to-Phone **Zero-Copy (`FileChannel.transferTo`)**, **Byte-Level Pause/Resume (`.part` offsets)**, **QR Camera-Broken Role Swap**, **`CRC32` Integrity**, **Instant Socket-Close Cancel**, or **Reactive Wi-Fi/Tablet Detection**.
- [ ] **Phase 5 Scroll & Icon Discipline:** Zero synchronous `PackageManager.getApplicationIcon` or thumbnail decoding on Main thread or during scroll; every `LazyColumn`/`LazyRow` declares stable `key` + `contentType`, `@Immutable` pre-formatted row models, hoisted `Brush`/`Shape`/`TextStyle`/`Modifier` chains, and flat low-overdraw glass rows.
- [ ] **Phase 6 Laptop & Smart Text Discipline:** Custom coroutine HTTP/1.1 only (`8080..8099`, zero Ktor/Netty), zero-CDN `assets/web/index.html` with Laptop-screen QR (Phone camera scans — never laptop webcam), streaming multipart upload (zero `.readBytes()`, instant Cancel), HTTP `Range` (`206`) download, ReDoS-safe local regex Smart Text (`<= 16 KB`, zero chips on plain text, `ACTION_DIAL` only — never `CALL_PHONE`), and minimal Home UI (Send/Receive heroes + Top Bar Laptop pill + slim Smart Text bar).
