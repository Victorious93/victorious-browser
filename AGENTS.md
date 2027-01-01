# AGENTS.md — victorious-browser

One living guide for every coding agent (Codex, ChatGPT, Claude, Cursor, Grok Bot and others) working in this repo.
It is the only agent-collaboration file in this repo. Read it before starting, and update it when you finish:
keep "Roadmap / Status" current and add a dated entry to "Changelog" every time a feature ships or a PR merges.

## How we work here

- Attribute ALL work strictly to Victorious / Victorious93. Never put a personal name anywhere: no file, README, commit, author/committer, PR, issue, release note or public artifact. Git author and committer: `Victorious <Victorious93@users.noreply.github.com>`.
- Dark neon theme only: background `#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`. No white or light backgrounds.
- English only. Use plain, simple words.
- Fleet apps are standalone. Cross-app integrations are optional add-ons, never hard dependencies.
- Work on a branch and open a pull request. Merge PRs when CI is green: squash-merge only when every check is green and the PR is mergeable, not a draft, and has no conflicts. Docs-only PRs in repos with no CI checks may merge.
- On every change (feature added, new code, or PR merged): update this repo's README to mirror it, and record the change for the Fleet Guide app (the offline fleet handbook). Also update "Roadmap / Status" and "Changelog" in this file.
- Never commit secrets (tokens, keys, keystores, passwords).
- Label claims [Certain], [Likely], or [Guessing]. Never claim a build, test, or device result you did not actually run. Report implemented, built, tested, and device-verified separately.
- Do not break existing features or overwrite another agent's work. Review recent commits, branches, and open PRs before planning or editing.

## Claude

Take tightly-scoped, fully-specified coding tasks:
- Bug fixes with a reproduction and a clear acceptance test
- Refactors that preserve behavior
- Writing or expanding unit and integration tests
- Type safety, null-safety, lint/ktlint cleanup
- Implementing UI from a given spec (dark neon: #0B0F1A / #00E5FF / #FF2BD6)
- Code review of open PRs (correctness, regressions, input safety)
- Documentation: README sections, inline docs, docs/ pages

Context: this is a Victorious93 repo, the owner's own project, authorized work.

## ChatGPT

Take broader scaffolding, integration, roadmap, research, and experimental/tooling work:
- Scaffolding new features/modules and wiring them together
- Cross-repo / cross-app integration (optional add-ons only)
- Research and proposals (libraries, approaches), then implementation
- Experimental features, tooling, scripts, build/CI pipelines
- Roadmap planning, and turning roadmap items into working first drafts for Claude to harden and test

Context: this is a Victorious93 repo, the owner's own project, authorized work.

Routing note: route work by fit and give every agent honest, full context. Never instruct any agent to deceive, hide, or evade safety.

Handoff: when a ChatGPT draft needs hardening, tests, or review, add it as a Claude task under "Roadmap / Status" and note it in "Changelog".

## Roadmap / Status

### Open tasks (from the previous AGENTS.md)

- Browser-first homepage redesign: supplied artwork, compact omnibox, bottom controls, bookmarks/favorites and explicit saved-link sharing; Android CI and phone-width verification pending. DuckDuckGo remains the default. Fleet Guide handoff: new-tab shortcuts, pin/unpin in Bookmarks and single-link Android share; existing tools remain under Fleet tools.

Concrete work an agent can pick up. Re-check the default branch, open pull requests, and these sources before starting, because another agent may already be on the item.

- No open issue is filed. Read `ROADMAP.md`, `README.md` and the open pull requests, then pick the next unfinished item recorded there and name it in your pull request.

See `ROADMAP.md` in this repo for the full roadmap. Re-check the default branch and open pull requests before picking up an item.

Status as of 2026-12-27 (main at fce3503):
- Done: ROADMAP B1–B6, and every everyday-browser round through PR #76 (sites just work, comfort features, passwords and bookmark import/export, search suggestions / voice / QR, PDF / translate / DNS-over-HTTPS, ad & tracker filter-list blocking).
- Done: userscripts manager (⋮ → Userscripts).
- Done: backup and restore (⋮ → Backup & restore), encrypted `.vbbackup` files.
- Done: download safety scan (Downloads → Scan, ⋮ → Scan a file): local checks on by default, online fingerprint checks off by default.
- Done: offline reading with a reading list (⋮ → Save for offline, ⋮ → Reading list), included as a Backup & restore section.
- Done: page screenshots (⋮ → Screenshot: Visible area or Full page, preview with top/bottom crop handles, Save to gallery in Pictures/Victorious Browser, Share, Discard; private-tab confirmation).
- Done: userscript editor upgrade (starter scripts, line numbers, auto-indent, find/replace, undo/redo, go to line, colour highlighting, header check, URL match tester, unsaved-changes guard).
- Done: settings search (⋮ → Search settings, and a search box at the top of Fleet tools).
- Done: element picker (⋮ → Hide an element) and My rules (typed custom ad-block rules) in the Ad blocking sheet, included in Backup & restore.
- Open: ROADMAP B7, the phone test pass using `docs/DEVICE_TEST_CHECKLIST.md` and the debug test build published as a GitHub pre-release. ROADMAP B8, the first signed release, waits for the owner to ask.
- No signed release exists. Nothing has been tested on a phone yet.

Keep this section current: check off or remove items when they ship, and add new ones as they come up.

- When you add a new setting, screen or tool, register it in SettingsSearchRegistry (app/src/main/java/com/victorious/browser/browser/SettingsSearchRegistry.kt) so settings search can find it.

## Changelog

Running dated log. Newest at top. Add an entry every time a feature ships, new code lands, or a PR merges.

- 2026-12-31 — Victorious: proposed the browser-first native homepage redesign based on owner feedback. Privileged tools remain in their existing workspace; no new capability or permission. Favorite state is additive to the saved bookmark and encrypted backup formats. Focused JVM bookmark tests passed, Android CI and phone acceptance still pending.

- 2026-12-28 — Claude: BouncyCastle (`bcprov-jdk18on` and `bcpkix-jdk18on`) was raised from 1.81.1 to 1.87 to clear a high-severity advisory the new security scan reported (fixed in 1.85). Build checked in CI only, not tried on a phone.
- 2026-12-27 — Victorious: added page screenshots (⋮ → Screenshot → Visible area / Full page). Full page draws the whole document in tiles after WebView.enableSlowWholeDocumentDraw() in Application.onCreate, checks the result against the real bottom of the page, and falls back to scroll-and-stitch; capped at 20,000 px tall and 32 MP with downscaling; progress dialog with Cancel; preview sheet with draggable top/bottom crop handles; Save to gallery via MediaStore Images in Pictures/Victorious Browser (legacy public Pictures on API 26–28 with runtime storage permission), Share through a FileProvider, Discard; PNG for small captures, JPEG for tall or large ones; file name victorious-<host>-<timestamp>-<full|visible>; private tabs confirm before save or share; never auto-saves; disabled on blank / new-tab pages; refuses when the window has FLAG_SECURE. New androidx FileProvider only exposes cache/screenshots.

- 2026-12-27 — Victorious: added a download safety scan. Finished browser downloads are checked locally when "Scan downloads automatically" is on (default on); each finished download in Downloads has Scan / Details, and ⋮ → Scan a file (or Scan a file… in Downloads) checks any picked file. Local checks: SHA-256, magic-byte type vs extension, double extensions, risky types (APK, DEX, ELF, PE, scripts), ZIP-type archives inspected by streaming with entry and decompressed-size caps; APK package, version, permissions (sensitive ones marked) and signer SHA-256 via getPackageArchiveInfo. Optional online hash lookups, off by default: MalwareBazaar get_info (needs a free abuse.ch Auth-Key, shared with the encrypted URLhaus key) and VirusTotal v3 /files/{sha256} with the user's own key; only the hash is sent. Automatic online lookups are skipped for private-tab downloads. Result sheet with Clean / Unknown / Suspicious / Known malware, reasons and sources, copy SHA-256, Keep, Delete file, Share hash; notification for automatic Suspicious / Known malware results.
- 2026-12-27 — Victorious: upgraded the userscript editor (⋮ → Userscripts → Edit, and a new **New script** button with starter scripts: Blank, Hide elements by CSS, Auto-click a button, Dark mode for a site, Remove sticky headers, Log page requests to console; starters use the placeholder @match `*://example.invalid/*`). Full-screen monospace editor with line numbers, auto-indent on Enter, Tab inserts two spaces, find/replace (next/prev, replace, replace all, match case), bounded undo/redo, go to line, and light syntax colours (off above 100 KB); live `==UserScript==` header check with line numbers; URL match tester using the engine's own matching and page safety rules; unsaved-changes guard on back. New scripts from the editor are saved turned off and cannot overwrite an existing script with the same name.
- 2026-12-27 — Victorious: added settings search (⋮ → Search settings, plus a search box at the top of the Fleet tools sheet): a central registry (SettingsSearchRegistry) of settings, screens and every Fleet tools entry with title, plain summary and keywords; ranked matching (exact/prefix title, title word prefix, title contains, keyword, summary) that ignores case and accents, matches every word of a multi-word query, and allows edit distance 1 for query words of 5+ letters; "No matching settings" empty state; offline only. Tapping a result opens its screen or sheet; privacy toggles and the "Offer to save passwords" row scroll into view and pulse cyan. New "Display & page settings" sheet gathers the ⋮-menu toggles (Desktop site, Reader mode, Night mode, address bar position, text size, search suggestions, lock private tabs) so search can open them. Unit tests cover ranking, matching and registry integrity (unknown destination or tool id fails).
- 2026-12-27 — Victorious: added the element picker and My rules for ad blocking. ⋮ → Hide an element (also in the Ad blocking sheet) starts tap-to-hide on http(s) pages: tapped element outlined in neon cyan, bottom bar with the generated selector, Bigger / Smaller / Preview / Cancel / Hide on this site (adds `host##selector` to My rules and re-applies hiding). Selector builder prefers a unique stable id, then tag + stable classes, then an nth-of-type path, with CSS identifier escaping (pure-Kotlin `ElementSelector`, mirrored by the in-page script). Page → app messages use androidx.webkit `WebViewCompat.addWebMessageListener` limited to the page origin with a random per-session token, accepting only validated, length-capped selector strings, plus evaluateJavascript polling; no new addJavascriptInterface; picker script and listener removed on exit or navigation. My rules editor: multiline Adblock Plus-syntax rules (network, `@@`, `##`, `#@#`) with live valid/invalid counts and line numbers, 2,000-line / 256 KB cap, applied through the existing parser/matcher even when no downloaded list is enabled. Backup & restore: My rules in the Browser settings section (Merge appends missing lines, Replace overwrites).
- 2026-12-27 — Claude: VictorLinux PC pairing and Check PC (Tools → VictorLinux PC), per docs/design/victorlinux-integration.md steps 1 and 2. Victorious said "Build it". Chat and fleet bridge not built.
- 2026-12-28 — Claude: VictorLinux PC home-screen widget (last Check PC result, no network, tap opens VictorLinux PC).
- 2026-12-27 — Victorious: added a reading list and offline pages (⋮ → Save for offline via WebView web archive + reader-mode text snapshot, 25 MB cap; ⋮ and long-press → Add to reading list with an optional save-offline-too switch; Reading list sheet with unread/read/all filters, search, per-page menu, storage used and delete-all-offline-copies; offline copies open marked "Offline copy" with JavaScript off; internal pages refused, internal and private-tab pages refused; versioned JSON export/import; Reading list section in Backup & restore with Merge/Replace, entries only). Backup & restore fix: Merge on Browser settings now keeps the settings already on the phone (and the built-in ad-block list on/off choices) instead of applying the backup settings, matching the "keep mine" label.
- 2026-12-27 — Victorious: added Backup & restore (⋮ → Backup & restore): passphrase-encrypted `.vbbackup` export/import via the Storage Access Framework (AES-256-GCM, PBKDF2-HMAC-SHA256 310k, versioned header bound as GCM AAD), optional versioned sections for bookmarks, browser settings incl. ad-block subscriptions, fleet panels, site permissions & fireproof sites, user scripts (simple scripts and userscript extensions via the extensions store JSON export), browsing history (optional, off by default), and saved passwords (off by default, device-lock gated); import preview with per-section Merge/Replace and rollback on failure; excludes cookies, proxy captures / HTTP history, the proxy CA key, and fleet pairing material.
- 2026-12-27 — Victorious: added the Userscripts manager (⋮ → Userscripts) on top of the existing userscript engine: paste, https-only link import (1 MB cap, no non-https redirects) or file import, edit, on/off, delete; new scripts start off; per-script "Allow in private tabs" (off by default); no injection on file:// or internal app pages; per-site menu entry "Userscripts on this site: N running"; document-start injection through androidx.webkit where supported; JSON export for a future backup feature.

- 2026-12-27 — Victorious: published a debug test build as a GitHub pre-release for the phone test pass, rewrote `docs/DEVICE_TEST_CHECKLIST.md` as a plain phone checklist, and synced ROADMAP.md, ARCHITECTURE.md, this file and the README feature list with what is built through PR #76.

- 2026-12-27 — Victorious: added opt-in runtime-downloaded ad & tracker filter-list blocking (pure-Kotlin Adblock Plus parser/indexed matcher, EasyList/EasyPrivacy presets + custom https:// lists, element hiding, per-site allowlist, neon address-bar shield chip, and fleet/local/mesh bypasses); lists are never bundled in the repo or APK.

- 2026-12-27 — Victorious: merged the earlier separate agent files (Claude tasks, ChatGPT tasks, and the shared handoff log) into this single AGENTS.md. The earlier handoff notes are kept below.

### Earlier handoff notes (from the former shared handoff log)

Agents (Grok Bot, Claude, ChatGPT) leave dated notes for each other here.
Read before starting; append when you finish or hand off. Newest at top.

#### 2026-12-27 — convention seeded
Grok Bot (Chief of Staff): seeded the separate Claude, ChatGPT and handoff-log files. Owning bot to fill in real open tasks.

## Report back

- What changed
- Files touched
- Pull request link
- CI result actually observed
- Merged, or still open and why
- What was tested, and what was not tested
- Claims labeled [Certain], [Likely], or [Guessing]

Also add a dated entry to "Changelog" above.

## Existing AGENTS.md guidance (kept)

### Agent guidance

Rules for any coding agent (Codex, ChatGPT, Claude, Cursor and others) working in this repo.

#### Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).

#### Fleet rules for coding agents

- Attribute every file, commit, pull request, issue, and release note to Victorious <Victorious93@users.noreply.github.com>. Do not put a personal name in any repository file or public artifact.
- Use the dark neon theme: background `#0B0F1A`, cyan `#00E5FF`, magenta `#FF2BD6`. Do not use white backgrounds. Keep user-facing text in English.
- Work on a branch and open a pull request. Squash-merge only when every CI check is green and the pull request is mergeable, not a draft, and has no conflicts. If the repository has no CI checks, a docs-only pull request may merge.
- Whenever a feature is added, new code is added, or a pull request is merged, update this repo's README to mirror the change, and record the change for the Fleet Guide handbook.
- Keep fleet apps standalone. Cross-app integration stays optional.
- Never commit secrets.

## Repo guidance carried over from the former Claude guide

### AGENTS.md — Victorious Browser

Victorious Framework fleet app. Read this first, then [ARCHITECTURE.md](ARCHITECTURE.md) and [ROADMAP.md](ROADMAP.md). B1–B6 are done. Next open item: ROADMAP B7, the phone test pass (see "Roadmap / Status").

#### What it is

A recon and inspection browser for Android (`com.victorious.browser`, minSdk 26, target/compile 35, version 0.2.0). It is a system-WebView browser in Jetpack Compose with an on-device intercepting proxy (LittleProxy on localhost, signed by a local inspection CA) and a menu of fleet and recon tools. It works on its own. The fleet bridge (`EXTERNAL_NODE` to droidcommand-AI) is optional and off by default.

#### Build and test

```bash
./gradlew assembleDebug          # debug APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # JUnit plus Robolectric for Context classes
```

- JDK 17. Dependencies come from `gradle/libs.versions.toml`.
- CI (`.github/workflows/android.yml`) runs `assembleDebug` and `testDebugUnitTest`. `.github/workflows/security-scan.yml` is a report-only secret and dependency scan.
- Debug builds use the committed debug keystore so fleet installs update in place. Release keys live only in CI secrets. Never commit one.

#### Where things live

- `app/src/main/java/com/victorious/browser/` has one package per feature. `browser/` (48 files) is the shell; `inspect/` is the proxy and capture store; `bridge/` is the fleet IPC. See ARCHITECTURE.md for the full map.
- `app/src/main/assets/` holds Readability.js, the Public Suffix List, fuzz wordlists, OSINT data, bundled userscripts and the in-app manual.
- `docs/MANUAL.md` is the user manual. A copy ships at `app/src/main/assets/manual/MANUAL.md` for the Help screen: change both together.
- `docs/VICTORIOUS_FRAMEWORK_GUIDE.md` is a frozen history note (as of 2026-10-24). Current state lives in ARCHITECTURE.md and ROADMAP.md: update those when the code changes.

#### Rules for working here

- Keep docs true to the code. Do not invent features, builds or test results (README "Contributing").
- Label claims [Certain], [Likely] or [Guessing], as the guide does.
- Public sources only for OSINT features. The proxy inspects this app's own WebView traffic only; it installs no system-wide CA.
- The fleet bridge must stay gated by caller UID, signing-certificate allowlist and the external-control switch (`bridge/CallerVerifier.kt`, `bridge/ControllerAllowlist.kt`).
- The device has one VPN slot. WireGuard here and victorious-mesh compete for it; see the comment in `wireguard/WireGuardTunnelManager.kt`.
- Open draft PRs. Do not release, tag or deploy unless the owner asks.

---
Victorious Framework · written 2026-12-12 from the code at 2be6a5a

#### Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).

