# Architecture — Victorious Browser

Victorious Framework · written 2026-12-12 from the code at 2be6a5a; §§1, 2, 4 and 5 resynced 2026-12-22 with the code at f232721 (ROADMAP B4); status counts and §2 refreshed 2026-12-27 from main at fce3503. Labels: [Certain] read in the code, [Likely] strong inference, [Guessing] assumption.

## 1. Shape

[Certain] One Gradle module, `:app`, package `com.victorious.browser`. A single-activity Compose app (`MainActivity`, `VictoriousApp`) hosting the system WebView, with 29 feature packages and 150 unit-test files under `app/src/test`. Robolectric covers the Context classes (`BridgeDispatcher`, `CallerVerifier`, `FleetBridgeService`, `LocalProxyService`, page control). No instrumented tests.

```
MainActivity (Compose)
  └─ browser/        tabs, address bar, history, bookmarks, downloads, settings, WebView client
       ├─ inspect/   LittleProxy on 127.0.0.1 → capture store, intercept, replay, HAR, blocker
       │     └─ netid/  optional upstream chained proxy, UA / geo spoofing
       ├─ panels/    fleet panels + mesh reachability (victorious-mesh)
       ├─ tool screens (menu): recon, scanner, fuzz, osint, msf, antiphish, evidence, export, ...
       └─ liteapp/   LiteAppActivity: chrome-less panel per task
FleetBridgeService (bridge/)  ← droidcommand-AI controller, Messenger IPC, EXTERNAL_NODE
```

## 2. Packages

| Package | Role |
|---|---|
| `browser/` | Shell: tabs, tab groups, chrome, settings, night mode, downloads, file chooser, PiP, link-scheme handling; plus passwords (`PasswordVault`), PDF viewer, page translation, DNS-over-HTTPS, voice search, QR scanner, search suggestions, bookmark HTML import/export |
| `inspect/` | Local intercepting proxy (`LocalProxyService`, `LocalMitmManager`, `LocalCertificateAuthority`), `CaptureStore`, intercept gate, modify-and-replay, curl/HAR export, `ContentBlocker` |
| `browser/privacy/` | Privacy protections, Fire, tracker blocking, and opt-in ad & tracker filter-list blocking (`AdblockFilterParser`, `AdblockMatcher`, `AdblockListManager`); lists are downloaded at runtime, never bundled |
| `certmgr/` | Inspection CA: regenerate, revert, export, install helper |
| `netid/` | Upstream chained proxy, user-agent fingerprint, geo spoof, MAC status |
| `bridge/` | `FleetBridgeService`, `BridgeDispatcher`, `CallerVerifier`, `ControllerAllowlist` |
| `panels/` | Fleet panel launcher, `MeshBridgeClient`, mesh resolution and reachability probes |
| `liteapp/` | Pinned-shortcut panels in their own task |
| `sandbox/` | WebView profiles (`androidx.webkit` multi-profile) |
| `userscript/`, `webext/` | Document-start userscripts and a userscript extension engine with a GM shim (not Chrome `.crx`) |
| `reader/` | Readability.js reader mode with a sanitizer pass |
| `linkembed/` | Link previews and a sandboxed embed viewer |
| `recon/`, `urltools/`, `inject/` | Encoders, hashes, URL tools, injection helpers |
| `scanner/`, `fuzz/` | Active scanner, header fuzzer, insertion points, collaborator polling; fuzz templates and wordlists |
| `osint/` | Deep Research hub: dorks, phone, email, username, domain/IP, reverse image search, case notebook |
| `msf/` | Metasploit RPC console (MessagePack client) |
| `antiphish/` | Domain and form analysis, warning banner, report log |
| `linkcheck/` | Link check: certificate, header and domain findings for one URL, with a report and history |
| `lookup/` | Lookup and reverse lookup for phone, address, email, IP and domain (#59) |
| `evidence/`, `export/` | Evidence logger and report; fleet export to clipboard, intent or HTTP sink |
| `wireguard/`, `headscale/` | WireGuard tunnel (GoBackend) and Headscale API client |
| `victorlinux/` | VictorLinux PC pairing: address rules, Keystore-wrapped key, per-connection pinned TLS (`PinnedTrustManager`), `GET /victor/companion` and the status states; `VictorLinuxPcWidget` shows the last result from the non-secret `victorlinux_status` cache |
| `help/`, `home/`, `ui/` | In-app manual, new-tab page, theme and shared UI |

## 3. Surfaces that reach outside the app

[Certain]
- **Launcher and links:** `MainActivity` is exported for MAIN, http/https VIEW and text/plain SEND.
- **Fleet bridge:** `FleetBridgeService` is exported (action `com.victorious.browser.action.BRIDGE`). Each call is checked by `Message.sendingUid` → package → signing-certificate allowlist, and external control is off by default. Ops include `capabilities.get`, `remote.command`, `macro.step`/`macro.run`, `node.status.get`, `config.export`/`config.import`, `browser.open_url`, `browser.panel.list`/`open`, `browser.proxy.set`/`status`, `browser.recon.summary`, `browser.tab.list`, `browser.page.read`/`navigate`/`scroll`/`back`, and owner-confirmed `browser.page.click`/`type`/`submit`. Additive blocker/sandbox ops: `browser.blocker.status`/`set` (the Privacy protections tracker & ad blocker; `set` takes `enabled:bool`, no confirmation, like `browser.proxy.set`), `browser.sandbox.list`, `browser.sandbox.open` (`sandboxId`, optional http(s) `url`, default `https://example.com`), and owner-confirmed `browser.sandbox.delete` (`sandboxId`, `confirmId?`; deletes the sandbox with its cookies and storage through the same `PageActionGate` Approve/Reject prompt, 120 s TTL, single use, bound to that sandbox). Sandbox list/open/delete hide the default profile and the internal `incognito` and `embed-viewer` profiles. The new ops reject unknown parameters with `invalid_parameters`; unknown sandbox ids return `not_found`. See `bridge/SandboxBridgeAccess.kt`.
- **Proxy:** LittleProxy binds `127.0.0.1` with `withAllowLocalOnly(true)`; the WebView is pointed at it through `androidx.webkit.ProxyController`.
- **Outbound:** OSINT lookups, URL shortener, virus-scan backends (only when a key is set), Headscale API, the saved VictorLinux PC (`GET /victor/companion` only, to the exact saved origin, pinned TLS, no proxy, no redirects), Metasploit RPC, HTTP fleet export (plain http only to private, loopback or mesh hosts per `EndpointSecurity`).
- **VPN:** WireGuard through `com.wireguard.android:tunnel`. [Likely] its VpnService comes from the library's merged manifest, since this app's manifest declares none.

## 4. Trust and the inspection CA

[Certain] Each install makes its own root on first use and keeps it in app-private storage (`filesDir/certmgr/regen_ca.p12`, `certmgr/LocalCaProvider`). The old baked `assets/inspect_ca.p12` is gone and nothing trusts it (ROADMAP B1). The keystore password `"inspect"` is still written in code; it only satisfies PKCS12, since the file is app-private.

[Certain] `res/xml/network_security_config.xml` trusts system CAs only. The per-install root is not a trust anchor: `inspect/InspectionTrust` accepts its leaf certificates in code, only while the local proxy is running, only for the host each leaf names, and only for the WebViews and the app's own proxied HTTP calls. Cleartext is still allowed app-wide, because the browser opens http:// sites.

[Certain] "Regenerate root" in `certmgr/` replaces that same file, so the regenerated root becomes the one in use (ROADMAP B3).

## 5. Known gaps

1. ~~Same CA private key in every install.~~ Fixed by B1 (§4).
2. ~~CI does not run the unit tests.~~ Fixed by B2: `android.yml` runs `assembleDebug` and `testDebugUnitTest`.
3. **[Certain] No on-device or instrumented verification** for most features (ROADMAP B7, `docs/DEVICE_TEST_CHECKLIST.md`).
4. ~~The living guide is stale.~~ Resolved by B4: `docs/VICTORIOUS_FRAMEWORK_GUIDE.md` is now a history note that points here and to ROADMAP.md.
5. **[Certain]** Fleet export contract (ROADMAP B5, done). Pentest-Swarm-AI receives this export at `POST /api/v1/fleet/exports`, verified from its source at `b4e7fd5`: it accepts `Authorization: Bearer <token>` (or `X-API-Key`) and the schema v1 JSON body (`source`, `schemaVersion: 1`, `exportedAt` as Unix epoch milliseconds, `targets`, `endpoints` with a string `params` map, optional `headers` and nullable `statusCode`, `findings`, `counts`), and answers `201 Created` with `{ id, source, schemaVersion, receivedAt, counts }`. A missing or wrong key gets `401` with `{ "error": { "code": "UNAUTHORIZED", ... } }`. `HttpFleetSinkTest` checks this against a loopback stand-in. HackerAI-Commander (`4e0059b`) still has no HTTP receiver for this export. Not tested against a live Pentest-Swarm-AI server. The sink never follows redirects (so the bearer token and payload are not replayed elsewhere) and reads at most 4 KB of any response.
6. **[Certain]** `ContentBlocker` uses a sample list unless the optional tracker-list update (PR #52) is turned on. Separately, opt-in filter-list ad blocking (PR #76) downloads EasyList and EasyPrivacy at runtime.
7. **[Certain]** No signed release exists yet (ROADMAP B8). A debug test build is published as a GitHub pre-release for the phone test pass.
