# Architecture — Victorious Browser

Victorious Framework · written 2026-12-12 from the code at 2be6a5a. Labels: [Certain] read in the code, [Likely] strong inference, [Guessing] assumption.

## 1. Shape

[Certain] One Gradle module, `:app`, package `com.victorious.browser`. A single-activity Compose app (`MainActivity`, `VictoriousApp`) hosting the system WebView, with about 25 feature packages and 114 unit-test files under `app/src/test`. No instrumented tests. No Robolectric, so classes that take a `Context` are not unit-tested.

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
| `browser/` | Shell: tabs, chrome, settings, night mode, downloads, file chooser, PiP, link-scheme handling |
| `inspect/` | Local intercepting proxy (`LocalProxyService`, `LocalMitmManager`, `LocalCertificateAuthority`), `CaptureStore`, intercept gate, modify-and-replay, curl/HAR export, `ContentBlocker` |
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
| `evidence/`, `export/` | Evidence logger and report; fleet export to clipboard, intent or HTTP sink |
| `wireguard/`, `headscale/` | WireGuard tunnel (GoBackend) and Headscale API client |
| `help/`, `home/`, `ui/` | In-app manual, new-tab page, theme and shared UI |

## 3. Surfaces that reach outside the app

[Certain]
- **Launcher and links:** `MainActivity` is exported for MAIN, http/https VIEW and text/plain SEND.
- **Fleet bridge:** `FleetBridgeService` is exported (action `com.victorious.browser.action.BRIDGE`). Each call is checked by `Message.sendingUid` → package → signing-certificate allowlist, and external control is off by default. Ops include `capabilities.get`, `remote.command`, `macro.step`/`macro.run`, `node.status.get`, `config.export`/`config.import`, `browser.open_url`, `browser.panel.list`/`open`, `browser.proxy.set`/`status`, `browser.recon.summary`, `browser.tab.list`, `browser.page.read`/`navigate`/`scroll`/`back`, and owner-confirmed `browser.page.click`/`type`/`submit`.
- **Proxy:** LittleProxy binds `127.0.0.1` with `withAllowLocalOnly(true)`; the WebView is pointed at it through `androidx.webkit.ProxyController`.
- **Outbound:** OSINT lookups, URL shortener, virus-scan backends (only when a key is set), Headscale API, Metasploit RPC, HTTP fleet export (plain http only to private, loopback or mesh hosts per `EndpointSecurity`).
- **VPN:** WireGuard through `com.wireguard.android:tunnel`. [Likely] its VpnService comes from the library's merged manifest, since this app's manifest declares none.

## 4. Trust and the inspection CA

[Certain] `assets/inspect_ca.p12` holds the baked root certificate and its private key, opened with the password `"inspect"` that is written in code (`LocalProxyService`, `LocalMitmManager`, `LocalCaProvider`). `res/xml/network_security_config.xml` trusts `@raw/inspect_root` for every host, app-wide, alongside the system CAs. Cleartext is allowed app-wide.

[Certain] "Regenerate root" in `certmgr/` writes a new root to app files and the proxy signs with it, but the trust anchor is compiled in, so the WebView keeps trusting only the baked root. Guide §9 documents that this breaks interception until you revert.

## 5. Known gaps

1. **[Certain] Same CA private key in every install.** The baked root key ships inside every APK and this app trusts that root for all hosts, whether the proxy is on or not. [Likely] Anyone who unpacks an APK can issue certificates this browser accepts for any site, so a network attacker could read or change its HTTPS traffic. Regenerating does not help, because the baked anchor stays trusted. See ROADMAP B1.
2. **[Certain] CI does not run the unit tests.** Only `assembleDebug` runs.
3. **[Certain] No on-device or instrumented verification** for most features (guide §6).
4. **[Certain] The living guide is stale** for everything after 2026-10-23.
5. **[Certain]** `export/HttpFleetSink.kt` notes that the receiving contract in HackerAI-Commander and Pentest-Swarm-AI is not confirmed.
6. **[Certain]** `ContentBlocker` uses a sample list unless the optional tracker-list update (PR #52) is turned on.
