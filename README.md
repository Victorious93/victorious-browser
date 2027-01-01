<div align="center">

<img src="docs/assets/banner.png" alt="Victorious Browser — Part of the Victorious Framework fleet" width="1280" />

# Victorious Browser

**Fleet security / recon browser with web interception.**

Works on its own; fleet integration (droidcommand-AI) is optional

<p>
  <img src="https://img.shields.io/badge/Release-no_release_yet-FF2BD6?style=flat-square&labelColor=0B0F1A" alt="No release yet" />
  <a href="https://github.com/Victorious93/victorious-browser/actions/workflows/android.yml"><img src="https://img.shields.io/github/actions/workflow/status/Victorious93/victorious-browser/android.yml?style=flat-square&label=CI&labelColor=0B0F1A&color=00E5FF" alt="CI" /></a>
  <a href="https://victorious-framework.pages.dev"><img src="https://img.shields.io/badge/Fleet-Victorious_Framework-FF2BD6?style=flat-square&labelColor=0B0F1A" alt="Victorious Framework fleet" /></a>
</p>

</div>

## Features

- Opens straight into a browser-first homepage with the owner-supplied Victorious artwork, six accessible everyday shortcuts (Bookmarks, Favorites, History, Downloads, Reading list, Share) and a single Fleet tools workspace. The compact address field stays one line; the main navigation stays at the bottom, with contextual status chips separately scrollable. All Fleet tools remain in the existing tools sheet and overflow menu. DuckDuckGo is the fresh-install default; existing search preferences are unchanged.
- **Favorites:** pin a saved page from Bookmarks, open its filtered list from the homepage, and unpin without deleting the bookmark. Encrypted backup/restore preserves the pin; standard HTML import/export continues to exchange links without pin metadata. Homepage Share opens a saved-link picker and passes only the link you select to the Android chooser. No internal sentinel, automatic share or background network request.
- Tabs, tab groups, address bar (top or bottom), pull-to-refresh, history, bookmarks with HTML import/export, downloads, find-in-page, custom search engine, Desktop site, reader mode, sandboxes, and link previews with a sandboxed viewer.
- Everyday tools: encrypted password vault with save/fill prompts, lock for private tabs, opt-in live search suggestions, voice search, built-in QR scanner, built-in PDF viewer, privacy-guarded page translation, and DNS-over-HTTPS.
- Sites just work: file uploads, fullscreen video with Picture-in-Picture, and `mailto` / `tel` / `sms` / `geo` (and related) link handling.
- On-device intercepting proxy for this app's own WebView traffic (LittleProxy on localhost, local inspection CA): HTTP history, modify-and-replay, cookies, JWT decode, console, storage, and HAR export.
- Check link: see where a link goes before you open it. Expands short links and redirect chains without loading the page, spots lookalike and disguised addresses offline, reads the certificate, domain age, DNS and free reputation lists (PhishTank; URLhaus, Google Safe Browsing and VirusTotal with your own keys), and gives one verdict: Looks safe, Caution or Dangerous. Works from the share sheet ("Check link"), long-press, the ⋮ menu, and Fleet tools. History stays on the phone.
- Lookup & Reverse Lookup: phone, address/ZIP, email, IP and domain lookups with automatic type detection, free offline and user-triggered online checks (RDAP, DNS-over-HTTPS, OpenStreetMap Nominatim), and shortcuts to public lookup sites that open in a private tab. Works from Fleet tools, the ⋮ menu, the share sheet and the text-highlight menu ("Look up in Victorious"). An optional personal API key is stored encrypted and off by default.
- Deep Research OSINT hub: dork composer, phone / email / username / domain-IP lookups, reverse image search, and a case notebook. Public sources only.
- Opt-in privacy protections, including Fire, Fireproof, Privacy Dashboard, and runtime-downloaded Ad & tracker filter-list blocking (EasyList, EasyPrivacy, and custom `https://` lists; off by default, never bundled in the APK).
- Backup & restore (**⋮ → Backup & restore**): save bookmarks, browser settings (including ad-block settings, custom list addresses, and My rules), fleet panels, site permissions, fireproof sites, user scripts, the reading list (entries only, not offline copies), optionally browsing history, and optionally saved passwords into one passphrase-locked `.vbbackup` file, and restore it later with Merge or Replace for each part.
- Reading list and offline pages: ⋮ → **Save for offline** keeps the current page on the phone (full page archive plus a text copy from reader mode when the page has an article; 25 MB limit per page). ⋮ → **Add to reading list**, or long-press a link → **Add to reading list**, saves a page for later, with an optional "also save an offline copy" switch. The **Reading list** (⋮ menu or homepage) has Unread / Read / All filters, search, and a menu per page to open online, open the offline copy, mark read or unread, share, or delete. Offline copies open in a tab marked **Offline copy** with JavaScript turned off. The list shows storage used and can delete all offline copies. The app's own pages and non-web pages are never saved, and saving is turned off in private tabs. Backup & restore can include the reading list entries (not the offline copies). Everything stays on the phone.
- Screenshots (**⋮ → Screenshot**): take a picture of the **Visible area** or the **Full page** (the whole scrollable page). A preview lets you crop the top and bottom with two handles, then **Save to gallery** (Pictures/Victorious Browser), **Share**, or **Discard**. Very long pages are shrunk to a safe size, and full-page capture shows progress and can be cancelled. Nothing is saved until you choose. In private tabs the app asks before saving or sharing. Not available on a blank or new-tab page.
- Download safety scan: finished downloads are checked on the phone for disguised names, mismatched file types and risky content (apps, programs, scripts, archives holding them; APKs show package, version, permissions and signer). Optional online checks send only the SHA-256 fingerprint to MalwareBazaar (free abuse.ch Auth-Key) and VirusTotal (your own key), off by default and never automatic for private-tab downloads. Results show Clean, Unknown, Suspicious or Known malware, with Keep, Delete file and Share hash. Also ⋮ → **Scan a file**.
- Userscript editor: **New script** in ⋮ → Userscripts starts from a starter (Blank, Hide elements by CSS, Auto-click a button, Dark mode for a site, Remove sticky headers, Log page requests to console), and **Edit** opens a full-screen code editor with line numbers, auto-indent, Tab for two spaces, find and replace, undo/redo, go to line, and colour highlighting. A header check lists problems with line numbers, and **Test URL** shows whether the script would run on a web address and which rule matched. Leaving with unsaved changes asks first.
- Settings search: **⋮ → Search settings**, or the search box at the top of **Fleet tools**, finds settings, screens and fleet tools as you type (for example "ads" finds Ad blocking, "dns" finds Encrypted DNS). Results are ranked by title, then keywords, then description, ignore case and accents, and allow one typo in longer words. Tapping a result opens it, and where possible the setting pulses briefly in cyan. Works offline.
- Hide an element and My rules (ad blocking): **⋮ → Hide an element**, or **Hide an element** in **⋮ → Ad blocking**, lets you tap something on a web page, make the selection bigger or smaller, preview it, and choose **Hide on this site**. That saves a rule such as `example.com##.banner` under **My rules** in the Ad blocking sheet. My rules is a text box for your own Adblock Plus-style rules (block rules, `@@` exceptions, and `##` hide rules) with a live count of valid and invalid lines; it holds up to 2,000 lines / 256 KB, works whenever ad blocking is on even with no downloaded list, and is included in Backup & restore (Merge adds missing lines, Replace overwrites).
- Mesh reachability: resolve and probe mesh-flagged fleet panels before opening them.
- VictorLinux PC (Fleet tools): pair with your VictorLinux PC's gateway using its key and a pinned certificate, then Check PC to see whether it is connected and which model it runs. A home-screen widget shows the last result. The key is stored encrypted, sent only to the saved address and never exported. Chat is not built yet.
- Optional fleet control bridge (`EXTERNAL_NODE` in the droidcommand-AI protocol). External control is off by default; the browser's core features work without it.
- Also in the Fleet tools menu: recon workbench, scanner, fuzz/templates, Net ID / spoof, defensive anti-phish, userscripts (⋮ → Userscripts: paste, import from an `https://` link, edit, turn on/off, delete; new scripts start off and stay out of private tabs unless allowed; not Chrome / `.crx` extensions), inspection-CA helper, evidence logger, fleet export, and a Metasploit RPC console.

Package id: `com.victorious.browser`.

## Screenshots

No screenshots are in the repository yet.

## Install / download

No signed release yet.

A debug **test build** for trying the app on a phone is on the [Releases page](https://github.com/Victorious93/victorious-browser/releases) as a pre-release. It is signed with this repo's debug key, not a release key, and has not been tested on a phone. To install it, download the APK, open it, and allow installs from that source if Android asks.

Debug builds can also be assembled from source (below). These are not finished software.

## Build from source

Requirements: JDK 17+, Android SDK (compile/target SDK 35, minSdk 26).

```bash
./gradlew assembleDebug
```

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`

Debug builds use this repo's fixed, committed debug keystore so fleet installs update cleanly over prior builds. Release keys are never committed; they live only in CI secrets.

## Making a release

Actions → **Release (production-signed, draft)** → Run workflow on `main` with a tag such as `v0.2.0`. It needs the repository secrets `RELEASE_KEYSTORE_B64` (base64 of the release keystore), `RELEASE_KEYSTORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD`, refuses an unsigned or debug-signed APK, and creates a **draft** GitHub release with the APK and `SHA256SUMS`. Publish the draft to make it public; the fleet feed then lists it within about an hour. Not run yet: no release key is configured.

## Manual

How-to: [docs/MANUAL.md](docs/MANUAL.md)

The same manual is searchable in the in-app Help screen.

## Victorious fleet

Victorious Browser is part of the [Victorious Framework](https://victorious-framework.pages.dev), a family of Android and PC tools by Victorious. **It works standalone; fleet integrations are optional.** Related: [droidcommand-AI](https://github.com/Victorious93/droidcommand-AI), [victorious-mesh](https://github.com/Victorious93/victorious-mesh). The roster is in [victorious-fleet](https://github.com/Victorious93/victorious-fleet) and live status is in [fleet-manifest](https://github.com/Victorious93/fleet-manifest).

## Contributing

Issues and pull requests are welcome. Please describe what you changed and why, and keep documentation accurate to the code — do not invent features, builds, or test results.

## License

This repository does not include a `LICENSE` file.

Third-party open-source licenses and attributions (LittleProxy and Netty under Apache-2.0, Bouncy Castle under the Bouncy Castle Licence, AndroidX, and others) are listed in [NOTICE](NOTICE). Optional ad/tracker filter lists (EasyList, EasyPrivacy, and user custom URLs) are **not** bundled or distributed with this app; they are downloaded directly from their publishers at runtime under their own licenses.

## Security checks

`.github/workflows/security-scan.yml` scans for committed secrets (gitleaks, full git history) and known-vulnerable dependencies (osv-scanner, plus direct Gradle dependencies) on every pull request, on pushes to `main` and weekly. It is report-only: findings show as warnings and in the run summary, with secret values redacted, and never block a merge.

The first scan flagged a high-severity BouncyCastle advisory (fixed in 1.85), so BouncyCastle (`bcprov-jdk18on` and `bcpkix-jdk18on`) was raised from 1.81.1 to 1.87.
