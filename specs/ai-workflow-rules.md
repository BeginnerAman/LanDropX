# LanDropX — AI Workflow & Token-Saving Rules

## 1. Strict Phase-by-Phase Execution
- Development MUST proceed sequentially according to `specs/progress-tracker.md`:
  - **Phase 0:** Specifications Complete
  - **Phase 1:** Project Skeleton, GitHub Actions Build Workflow & Dark Liquid Glass App Shell
  - **Phase 2:** Core Local Transfer Engine (Phone-to-Phone + Laptop Browser HTTP Server)
  - **Phase 3:** Trusted Device Auto-Reconnect & Smart Text Actions (OTP/Call/Link)
  - **Phase 4:** Performance Tuning, Graceful Fallbacks, Non-Intrusive Ad Slots & Play Store Polish
- **Hard Boundary Rule:** NEVER implement code or dependencies belonging to a later phase while working on the current phase. Wait for user confirmation before crossing major phase boundaries unless explicitly instructed to continue.

## 2. Token-Saving Context Loading Protocol
Future coding turns MUST NOT read all specification files or scan the whole codebase unnecessarily. Load **only** what the active phase requires:

| Active Phase | Required Specs to Read | Skip Reading |
|---|---|---|
| **Any Turn (Start)** | `specs/progress-tracker.md` | — |
| **Phase 1** | `architecture.md` (§1–2, §5), `code-standards.md` (§1–2, §6), `ui-context.md` | `project-overview.md`, HTTP/protocol details |
| **Phase 2** | `architecture.md` (§3–4), `code-standards.md` (§3–5, §7), `ui-context.md` (§4.2–4.4) | `project-overview.md`, Ad/SmartText specs |
| **Phase 3** | `project-overview.md` (§3.3–3.4), `architecture.md` (§3.2), `code-standards.md` (§5, §7), `ui-context.md` (§4.1, §4.5) | HTTP multipart details |
| **Phase 4** | `architecture.md` (§4–5), `code-standards.md` (§1, §4, §6), `ui-context.md` (§5) | Completed engine internals unless optimizing |

- **Targeted Code Reads:** Search symbols first (`rg`), then read specific line ranges (`<= 150` lines) instead of dumping entire files.

## 3. Memory & Continuity Rule (`progress-tracker.md`)
At the end of **every** completed task or coding turn:
1. Update `specs/progress-tracker.md`:
   - Mark finished checklist items `[x]`.
   - Update `Active Phase` and `Current Status` summary (1–2 lines).
   - Append concise entries to `Decision Log` only when an architectural choice, fallback, or workaround is introduced.
2. Never leave completed work untracked in chat history alone.

## 4. Non-Negotiable Architecture & UX Guardrails
Before finalizing any turn's edits, verify against these invariants:
- [ ] **Zero Emojis:** No Unicode emojis anywhere in Compose strings, notifications, web UI HTML, or logs exposed to users. Use Lucide icons exclusively.
- [ ] **Zero Ads in Transfer Flow:** Active Transfer, Home Hub, Laptop Browser Sheet, and Smart Text View MUST contain zero ads. Only Transfer Complete may host a single quiet ad slot below action buttons (wired in Phase 4).
- [ ] **Zero Whole-File RAM Buffering:** No `.readBytes()` or unbounded buffers on file streams or HTTP uploads.
- [ ] **Play Store Safety:** No `MANAGE_EXTERNAL_STORAGE`, no `QUERY_ALL_PACKAGES`, no `ACTION_CALL`, no cold-launch permission prompts.
- [ ] **Offline First:** Laptop web UI (`assets/web/index.html`) uses zero external CDNs, fonts, or scripts.

## 5. Cloud Build & Verification Discipline
- This project targets **GitHub Actions cloud builds** (`ubuntu-latest`) rather than requiring a heavy local Android Studio installation.
- In every coding turn:
  - If Gradle / Android SDK is available locally, run `./gradlew testDebugUnitTest lintDebug assembleDebug` and report exact observed output.
  - If local environment lacks Android SDK / Gradle runtime, explicitly verify Kotlin/Gradle syntax, imports, resource XML validity, and pure-JVM checks if available, and clearly state: *"Deferred full Android Gradle build/lint to GitHub Actions CI"* — **never fabricate test or build passes**.
