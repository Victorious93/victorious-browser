# Roadmap — Victorious Browser

Victorious Framework · 2026-12-12, status refreshed 2026-12-27 from main at fce3503. Ordered by risk first. One PR per item. No signed release without the owner's word.

| # | Item | Why | Done when |
|---|---|---|---|
| B1 ✅ done | Per-install inspection CA | The baked root key ships in every APK and is trusted for all hosts (ARCHITECTURE §5.1). | Each install makes its own root on first run, `inspect_ca.p12` leaves assets, and the baked root is no longer a trust anchor. [Guessing] Two ways to get the WebView to trust the new root: `src="user"` in the network security config plus a guided install of that root, or `onReceivedSslError` accepting only chains signed by it. Decide in the PR. |
| B2 ✅ done | Run unit tests in CI | 114 test files never run on PRs. | `android.yml` runs `testDebugUnitTest` and is green. |
| B3 ✅ done | Fix regenerate flow | Regenerating breaks interception (guide §9). | Falls out of B1: the regenerated root becomes the trusted one. |
| B4 ✅ done | Resync the living guide | §§1–8 predate most features. | Guide matches ARCHITECTURE.md, or is cut down to a history note pointing at it. |
| B5 ✅ done | Confirm the fleet export contract | `HttpFleetSink` sends to an unconfirmed endpoint shape. | Path, headers and body match a receiver in HackerAI-Commander or Pentest-Swarm-AI, with a test. Done: Pentest-Swarm-AI `POST /api/v1/fleet/exports` verified from its source at `b4e7fd5` (Bearer token, schema v1 body, `201` with `id`, `source`, `schemaVersion`, `receivedAt`, `counts`). The export screen hint now shows `/api/v1/fleet/exports`, and `HttpFleetSinkTest` covers the `201` and `401` replies on loopback. HackerAI-Commander (`4e0059b`) still has no HTTP receiver for this export. Not tested against a live Pentest-Swarm-AI server or on a phone. |
| B6 ✅ done | Robolectric for Context classes | `BridgeDispatcher`, `CallerVerifier`, `LocalProxyService` have no tests. | Bridge auth and `proxy.status` covered by Robolectric tests. |
| B7 | Device pass | Most features are unverified on a device. | `docs/DEVICE_TEST_CHECKLIST.md` run on a real phone and results recorded. A debug test build for this pass is published as a GitHub pre-release (see README "Install / download"). Not run on a phone yet. |
| B8 | First release | README says no release yet. | Signed release from CI, only when the owner asks. |

Later (from guide §7): per-panel overrides, WireGuard split tunneling and stats, Headscale ACLs and routes. VictorLinux PC: pairing and Check PC built 2026-12-27 (`docs/design/victorlinux-integration.md` steps 1 and 2); home-screen status widget built (shows the last Check PC result); next chat; fleet bridge status only with Fleet Orchestrator sign-off.

Done from the Later list: bridge ops for blocker and sandboxes (`browser.blocker.status`, `browser.blocker.set`, `browser.sandbox.list`, `browser.sandbox.open`, owner-confirmed `browser.sandbox.delete`). Not device-tested.

## Everyday browser rounds (all merged)

These rounds were built after the B-list and are all on main. None has been tested on a phone yet.

| Round | Item | PR |
|---|---|---|
| ✅ done | Sites just work: file uploads, fullscreen video and Picture-in-Picture, links to other apps, pop-ups, camera/mic/location prompts, site settings, crash recovery | #46, #48 |
| ✅ done | Everyday comfort: pull-to-refresh, bottom address bar, tab groups, lock private tabs | #66 |
| ✅ done | Encrypted password vault with save/fill prompts; bookmark HTML import and export | #67 |
| ✅ done | Opt-in live search suggestions, voice search, built-in QR scanner | #68 |
| ✅ done | Built-in PDF viewer, privacy-guarded page translation, DNS-over-HTTPS | #69 |
| ✅ done | Opt-in ad & tracker blocking from filter lists downloaded on the phone at runtime | #76 |

Userscripts improvements, offline reading with a reading list, and backup and restore are done.

Still open: B7 (phone test pass) and B8 (first signed release, only when the owner asks).

## Browser-first interface refresh (2026-12-31)

- [ ] B9 — Native homepage redesign with the supplied Victorious artwork; compact one-line address field, bottom toolbar and separate scrolling status indicators; direct Bookmarks, Favorites, History, Downloads, Reading list and Share. Favorites are explicit bookmark pins, preserve legacy data and encrypted backups. Homepage sharing requires choosing a valid saved web link; never sends automatically. DuckDuckGo remains the fresh-install default. Keep the existing tools sheet, private-tab policy, and optional settings unchanged. Android build/unit CI and phone-width/large-font acceptance pending.
