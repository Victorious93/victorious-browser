# Roadmap — Victorious Browser

Victorious Framework · 2026-12-12. Ordered by risk first. One PR per item. Draft PRs only; no release without the owner's word.

| # | Item | Why | Done when |
|---|---|---|---|
| B1 ✅ done | Per-install inspection CA | The baked root key ships in every APK and is trusted for all hosts (ARCHITECTURE §5.1). | Each install makes its own root on first run, `inspect_ca.p12` leaves assets, and the baked root is no longer a trust anchor. [Guessing] Two ways to get the WebView to trust the new root: `src="user"` in the network security config plus a guided install of that root, or `onReceivedSslError` accepting only chains signed by it. Decide in the PR. |
| B2 ✅ done | Run unit tests in CI | 114 test files never run on PRs. | `android.yml` runs `testDebugUnitTest` and is green. |
| B3 ✅ done | Fix regenerate flow | Regenerating breaks interception (guide §9). | Falls out of B1: the regenerated root becomes the trusted one. |
| B4 ✅ done | Resync the living guide | §§1–8 predate most features. | Guide matches ARCHITECTURE.md, or is cut down to a history note pointing at it. |
| B5 | Confirm the fleet export contract | `HttpFleetSink` sends to an unconfirmed endpoint shape. | Path, headers and body match a receiver in HackerAI-Commander or Pentest-Swarm-AI, with a test. |
| B6 ✅ done | Robolectric for Context classes | `BridgeDispatcher`, `CallerVerifier`, `LocalProxyService` have no tests. | Bridge auth and `proxy.status` covered by Robolectric tests. |
| B7 | Device pass | Most features are unverified on a device. | `docs/DEVICE_TEST_CHECKLIST.md` run on a real phone and results recorded. |
| B8 | First release | README says no release yet. | Signed release from CI, only when the owner asks. |

Later (from guide §7): bridge ops for blocker and sandboxes, per-panel overrides, WireGuard split tunneling and stats, Headscale ACLs and routes, VictorLinux PC integration (`docs/design/victorlinux-integration.md`).

## Victorious Continuity

Planned under the [shared fleet roadmap](https://github.com/Victorious93/fleet-manifest/blob/main/ROADMAP.md#victorious-continuity). Phase numbers follow the fleet plan.

- [ ] **Phase 3.** Extend the [VictorLinux integration plan](docs/design/victorlinux-integration.md) with an explicit handoff of one HTTP(S) tab and optional supported playback position. Preview the URL and destination. Exclude private tabs, cookies, credentials and session storage. Keep existing implementation approval gates.
- [ ] **Phase 6.** Provide a shortcut to the paired VictorLinux dashboard with a separate read-only session. Test expired links, invalid schemes, unsupported seeking and revocation. A failed handoff must leave the original tab intact.
