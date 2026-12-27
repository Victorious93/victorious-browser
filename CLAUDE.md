# CLAUDE.md — Victorious Browser

Victorious Framework fleet app. Read this first, then [ARCHITECTURE.md](ARCHITECTURE.md) and [ROADMAP.md](ROADMAP.md). Next build item: ROADMAP B1.

## What it is

A recon and inspection browser for Android (`com.victorious.browser`, minSdk 26, target/compile 35, version 0.2.0). It is a system-WebView browser in Jetpack Compose with an on-device intercepting proxy (LittleProxy on localhost, signed by a local inspection CA) and a menu of fleet and recon tools. It works on its own. The fleet bridge (`EXTERNAL_NODE` to droidcommand-AI) is optional and off by default.

## Build and test

```bash
./gradlew assembleDebug          # debug APK: app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # plain JUnit, no Robolectric
```

- JDK 17. Dependencies come from `gradle/libs.versions.toml`.
- CI (`.github/workflows/android.yml`) only runs `assembleDebug`. It does not run the unit tests, so a green check says nothing about them. Run them yourself before you push.
- Debug builds use the committed debug keystore so fleet installs update in place. Release keys live only in CI secrets. Never commit one.

## Where things live

- `app/src/main/java/com/victorious/browser/` has one package per feature. `browser/` (43 files) is the shell; `inspect/` is the proxy and capture store; `bridge/` is the fleet IPC. See ARCHITECTURE.md for the full map.
- `app/src/main/assets/` holds Readability.js, the Public Suffix List, fuzz wordlists, OSINT data, bundled userscripts and the in-app manual.
- `docs/MANUAL.md` is the user manual. A copy ships at `app/src/main/assets/manual/MANUAL.md` for the Help screen: change both together.
- `docs/VICTORIOUS_FRAMEWORK_GUIDE.md` is a frozen history note (as of 2026-10-24). Current state lives in ARCHITECTURE.md and ROADMAP.md: update those when the code changes.

## Rules for working here

- Keep docs true to the code. Do not invent features, builds or test results (README "Contributing").
- Label claims [Certain], [Likely] or [Guessing], as the guide does.
- Public sources only for OSINT features. The proxy inspects this app's own WebView traffic only; it installs no system-wide CA.
- The fleet bridge must stay gated by caller UID, signing-certificate allowlist and the external-control switch (`bridge/CallerVerifier.kt`, `bridge/ControllerAllowlist.kt`).
- The device has one VPN slot. WireGuard here and victorious-mesh compete for it; see the comment in `wireguard/WireGuardTunnelManager.kt`.
- Open draft PRs. Do not release, tag or deploy unless the owner asks.

---
Victorious Framework · written 2026-12-12 from the code at 2be6a5a

## Standing documentation rule

Whenever you add a feature, add new code, or merge a PR that changes behavior in this repo, you MUST:

1. Update this repo's README to mirror the change, so a reader knows what the project does now.
2. Record the change for the Fleet Guide handbook (the offline fleet to-do manual maintained by the Fleet Guide bot), so the handbook stays current.

Shared fleet standard: [victorious-fleet CLAUDE.md](https://github.com/Victorious93/victorious-fleet/blob/main/CLAUDE.md) and [fleet-manifest ROADMAP.md](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md).
