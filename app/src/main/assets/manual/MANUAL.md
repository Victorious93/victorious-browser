# Victorious Browser — In-App Manual

Last updated: 2026-11-09. Authorized-testing use only. This manual is the single
source of truth for the in-app Help / Manual screen: the app bundles this file as
an asset and renders it, so the on-device help and this document never drift.

## About & Safety

Victorious Browser is a fleet security / recon browser for the Victorious fleet.
Use it **only against systems you own or are explicitly authorized to test.**

- **Authorized use only.** Every offensive / testing tool here (Scanner, Fuzz,
  Templates, Metasploit console, injection tools) is for the owner's own assets
  or engagements with written permission. Unauthorized scanning or access is
  illegal in most jurisdictions.
- **Scope gating.** Active Scanner, Fuzz and Template runs are gated on a shared
  in-scope host allowlist (`ScannerConfig`). They never run on ordinary browsing
  traffic, require an explicit in-scope target host, and require an explicit Run.
- **Off by default.** The intercepting proxy, active scanning, Net ID / spoofing
  overrides, fleet export, Metasploit RPC, Anti-Phish detection, and external
  fleet control are all **off** until you turn them on.
- **External control off by default.** The fleet bridge accepts remote control
  only from the paired controller app and only when you enable external control
  on the Fleet Control screen. Reads may proceed; actions may not.
- **Secrets stay on device.** Exports and evidence strip cookies, passwords,
  proxy credentials, tokens and certs. Only public CA certificates are ever
  exported — never a private key.
- **Branding.** Dark charcoal UI with the neon cyan (`#00E5FF`) → magenta (`#FF2BD6`, fleet brand) ring. Background charcoal; accent cyan `#00E5FF`.
- **Browser-first.** The app opens straight into the tabbed browser. There is no separate home screen as the start destination. Every fleet tool (panels, proxy/HTTP history, recon, Deep Research, OSINT, scanner, fuzz, Metasploit, Net ID, WireGuard, Headscale, sandboxes, extensions, scripts, anti-phish, certs, evidence, export, help) is reachable from inside the browser via the brand-ring **Fleet tools** sheet, the new-tab page chips, or ⋮ → **Fleet tools…**. Tool screens open as overlays; Back returns to the live browser (tabs stay alive).

## Browser & Tabs

**What it does.** A tabbed browsing shell built on the system WebView (no bundled
Chromium). Each tab keeps its own live WebView across switches.

**How to use.** The app starts on the browser. A fresh tab shows a neon **new-tab page** (fleet tool chips + tip) instead of loading example.com; type in the address bar to leave it. Type in the address bar: anything that looks like a URL is opened,
anything else is searched with your chosen **search engine** (DuckDuckGo by default;
change it under ⋮ → Search engine). While typing, suggestions come from open tabs,
bookmarks and history (picking an open tab switches to it). Go, Back, Forward and
Reload (which becomes **Stop** while a page loads). The tab strip switches/closes
tabs; the **tab-count** square opens the tab switcher (grid with favicon, title and
URL; New tab, Close others, Close all). Long-press a link for Open, New tab,
Background tab, **Preview link · embed · recon**, Copy, Share, Bookmark and Download.

Tap the **brand ring** next to the address bar (or ⋮ → **Fleet tools…**) for the
Tools sheet — every former launcher destination. The **⋮ menu** holds New tab,
**New private tab**, Reopen closed tab, Close other tabs, Tabs, History, Bookmarks,
Downloads, Find in page (next/previous match), Share/Copy link, Desktop site,
Reader, Night, Zoom, Fire, Privacy and Search engine. **Recon tools ▸** opens a second page: Proxy
history, **Send to repeater** (seeds Modify / Replay from the latest capture for
this origin), **Cookie jar** (per-URL CookieManager inspector: edit / delete /
export JSON, JWT decode-not-verify), **Web storage** (localStorage / sessionStorage
for the current origin, with the same JWT decode), **Console** (WebView
`console.*` + main-frame load errors), **Clear site data** (cookies + web storage
for this origin only), Anti-Phish, Inject (one-off JS or raw HTML), URL tools
(encode/decode, query view, shortener, URLhaus / VirusTotal with your own keys, stored encrypted),
Screenshot → evidence, Certificate info, per-site Extensions toggle, Extensions,
User scripts and Fleet panels. History (max 500 entries) and bookmarks are stored
on the device and can be searched and deleted. Downloads go through Android's
DownloadManager and are listed under Downloads. Opening any fleet tool from the Tools sheet or this menu **keeps the live WebViews composed**
underneath so a round-trip does not destroy tab state. System Back from a tool returns to the browser.

**Private tabs.** A magenta **P** badge / **PRIVATE** chip marks them. They skip
browsing-history writes and are never written to the tab session. When the WebView
Profile API is available they share an isolated `incognito` profile (cookies and
storage); closing the last private tab deletes that profile. Without multi-profile
support they still skip history/restore but share the default cookie jar — use
**Sandboxes** for named isolation on those devices.

**Session restore.** Non-private open tabs (URL + title, max 20) are saved and
reloaded after the app process is killed. JS heap and the back-forward list are
not restored; each tab loads its last URL fresh.

**Everyday comfort features.**
- **Pull-to-refresh.** Drag down from the top of any loaded web page to reload it
  with a neon cyan spinner. Pull-to-refresh only activates when the page is
  scrolled to the very top and skips the blank / new-tab screen so scrolling
  inside a page is never interrupted.
- **Bottom address bar.** Open **⋮ → Address bar: top / bottom** to move the
  address bar, suggestions, Find in page, progress bar, and navigation buttons
  to the bottom of the screen for one-handed reach. The choice is saved across
  restarts (defaults to top).
- **Tab groups.** Open the tab switcher (the tab-count square or **⋮ → Tabs…**)
  and tap **＋ Group** to create a named group with a neon accent color. Tap
  **+ Group** on any normal tab to move it into a group, **Ungroup** to remove
  it, **Edit** to rename or recolor a group, or tap a group header to collapse
  and expand it. Deleting a group keeps its tabs open as ungrouped tabs. Tab
  groups are saved with your normal tab session; private tabs stay separate and
  are never grouped.
- **Lock private tabs.** Turn on **⋮ → Lock private tabs** (also under
  **Privacy protections…**) to protect private tabs behind your phone's
  fingerprint or screen lock. Private tabs automatically re-lock whenever you
  leave or background the app. If your device has no fingerprint or screen lock
  set up, the lock screen explains how to set one or turn the option off instead
  of crashing.
- **Passwords (local encrypted vault).** Open **⋮ → Passwords** to view, search,
  add, edit, or delete saved logins, toggle **Offer to save passwords**, and
  manage sites in **Never save for these sites**. Saved logins are encrypted on
  your device with Android Keystore AES-256-GCM and matched strictly by exact
  site origin (`https://` sites and local/private/mesh `http://` panels only —
  never public `http://` sites and never in private tabs). When you sign in on a
  normal tab, a banner asks whether to save or update the password; when saved
  logins exist for the current site, tap the **Fill login** chip to fill them.
  Android system autofill services (such as Bitwarden, 1Password, or Google
  Password Manager) are also enabled on the browser view.
- **Bookmark HTML import & export.** Open **⋮ → Bookmarks** and tap **Import
  HTML** to load standard Netscape Bookmark HTML files exported from Chrome,
  Firefox, Brave, or Edge (duplicates and unsafe non-web links are skipped,
  with a 5 MB file limit), or tap **Export HTML** to save your bookmarks as a
  standard HTML file.

**Backup & restore.** Open **⋮ → Backup & restore**.
- **Back up.** Tick what to include: **Bookmarks**, **Browser settings** (search
  engine, privacy protections, Encrypted DNS, ad-blocking settings, custom filter
  list addresses and the per-site ad-block allowlist — not the downloaded filter
  lists themselves), **Fleet panels**, **Site permissions & fireproof sites**, and
  **User scripts** (including the userscript extensions from the Extensions
  manager), and **Reading list** (the saved page addresses, titles and read
  state — not the offline copies of pages). **Browsing history** is optional
  and unticked by default.
  **Saved passwords** is unticked by default; including it asks
  for your fingerprint or screen lock first, and is refused if the phone has no
  screen lock. Choose a passphrase of at least 8 characters and type it twice,
  then tap **Create backup file** and pick where to save the `.vbbackup` file.
- The whole file is encrypted with your passphrase (AES-256-GCM, key stretched
  with PBKDF2-HMAC-SHA256 at 310,000 rounds). There is no unencrypted export and
  no way to recover a forgotten passphrase.
- **Never included:** cookies, intercepted proxy traffic (the proxy's HTTP
  history), the proxy inspection certificate's private key, and fleet pairing or
  trust details.
- **Restore.** Switch to **Restore**, tap **Choose backup file**, and enter the
  passphrase. The app shows how many items each part holds. For each part choose
  **Merge** (keep what you have and add what is new, skipping duplicates) or
  **Replace** (remove what you have first), then tap **Restore selected**. For
  **Browser settings**, Merge keeps the settings already on this phone,
  including which built-in ad-block lists are on, and only adds custom filter
  list addresses that are missing; Replace uses the settings from the backup. If a
  restore fails part-way, the previous data is put back. A wrong passphrase, a
  damaged file, or a backup made by a newer app version is reported clearly and
  nothing is changed.
- The backup format is versioned and holds optional parts, so later features
  can be added; older app versions skip parts they do not know.
- **Live search suggestions (opt-in).** Off by default so keystrokes are never
  sent to a search engine without your choice. Turn it on in **⋮ → Search
  suggestions: off / on** or inside **⋮ → Search engine**. Even when enabled,
  suggestions are never fetched in private tabs, for custom search engines, or
  when your input looks like a URL, IP address, email/credentials, bang
  command, or local/private/mesh host. Local open-tab, bookmark, and history
  suggestions always work offline.
- **Voice search.** Tap the **microphone** icon in the address bar (or
  **⋮ → Voice search**) to speak a search query using your phone's built-in
  speech recognizer. If no speech recognizer is installed on the device, the
  browser shows a clear message instead of crashing.
- **Built-in QR code scanner.** Tap the **QR** icon in the address bar (or
  **⋮ → Scan QR code**) to scan QR codes offline with your camera (CameraX +
  ZXing, no Google Play Services required). The scanner never auto-opens a
  link: it pauses on decode and shows the exact text with **Open**, **Check
  link**, **Copy**, and **Scan again** for `http(s)` links, **Search** /
  **Copy** for plain text, and a safety block (Copy / Scan again only) for
  unsafe schemes such as `javascript:`, `data:`, `file:`, or `intent:`.
- **Built-in PDF viewer.** Open local PDFs from **⋮ → Open PDF…** or tap a PDF
  link on the web to choose **View PDF** (or **Download**). Renders pages
  offline with Android's built-in `PdfRenderer` inside a dark-neon viewer with
  page navigation, jump-to-page, zoom controls, and a 25 MB remote download cap
  (temporary remote cache files are deleted automatically when you close the
  viewer; password-protected or damaged PDFs show a clear message instead of
  crashing).
- **Page translation (privacy-guarded).** Open **⋮ → Translate page** to pick a
  target language and translate public `http(s)` pages via Google Translate Web
  (in the current tab or a new tab, with a clear notice that the public URL is
  sent to Google Translate). Local, private LAN, and Tailscale/mesh URLs are
  strictly blocked from external URL translation; for any page (including local
  or mesh pages), you can copy extracted visible text or translate it via your
  own optional self-hosted LibreTranslate server (off by default).
- **Encrypted DNS (DNS-over-HTTPS / DoH).** Open **⋮ → Encrypted DNS** to
  choose **System DNS** (default), **Cloudflare**, **Quad9**, **AdGuard DNS**,
  or a **Custom HTTPS** RFC 8484 endpoint, and run a live **Test DoH** lookup.
  When the built-in local proxy is ON, proxied WebView traffic resolves public
  hostnames over DoH while bypassing loopback, literal IPs, local suffixes, and
  mesh hosts so fleet panels keep working. When the proxy is OFF, Android
  WebView uses Android's system Private DNS (linked directly from the sheet).

**Recon chips.** **PROXY** appears while the intercepting proxy runs (tap it for
history). The transport chip shows **HTTP · plain** for unencrypted pages or
**TLS · issuer** with the certificate WebView reported (tap it for details). With
the proxy on, that is the proxy's inspection certificate, not the origin's. A
magenta **JS N** chip appears when this tab has console errors (tap for the
console). There is deliberately no lock icon: the chip reports what was seen, not
a verdict.

**Limitations.** Downloads are fetched by DownloadManager directly and do not
pass through the proxy. blob: and data: downloads are not supported. Session
restore reloads URLs only (not JS heap / history list). CookieManager does not
expose HttpOnly / Secure / SameSite flags — the jar shows name=value for cookies
that would be sent on a request. Clear site data does not wipe Cache / IndexedDB /
service workers. HAR export of proxy history is **secret-stripped** (no
cookies/Authorization, no bodies). The on-device JSON export still keeps full
captures for local analysis.

**Safety.** The Inject tool deliberately does not sanitize HTML — it is for
testing how your own pages handle untrusted markup. User scripts are scoped to
host patterns. Reader output is sanitized before re-rendering.

## Reading list & offline pages

Save pages to read later, even without a connection.

- **Save for offline** (⋮ menu) saves the page you are on to this phone. It keeps
  the full page and, when the page has an article, a plain text copy made with
  the same extraction as reader mode. One page's copy can be up to 25 MB; bigger
  pages are not saved. Saving a page also puts it on the reading list.
- **Add to reading list** (⋮ menu, or long-press a link) saves the page address
  and title for later. Turn on **Also save an offline copy when adding** in the
  reading list to also keep an offline copy of the current page.
- **Reading list** (⋮ menu, or the **Reading list** chip on the new-tab page)
  shows your saved pages. Use **Unread**, **Read** and **All** to filter, and the
  search box to find a page. Tap a page to open it (the offline copy if there is
  one, otherwise online). The **⋮** on each page offers **Open online**,
  **Open offline copy**, **Mark as read** / **Mark as unread**, **Share** and
  **Delete**.
- An offline copy opens in a new tab with an **Offline copy** chip next to the
  address bar. JavaScript is turned off while you view it. Following a link to a
  web page leaves the offline copy and loads that page normally.
- The bottom of the reading list shows how much space offline copies use, and
  **Delete all offline copies** removes them. The list entries stay.
  **Delete all** removes the whole reading list and its offline copies, after
  asking you to confirm.
- The app's own pages (such as the new-tab page) and pages that are not normal
  web pages can't be saved. Saving and adding to the reading list are also
  turned off in private tabs, so private browsing leaves nothing saved.
- The reading list and offline copies stay on this phone. **Backup & restore**
  can include the reading list entries (addresses, titles and read state), but
  never the saved offline copies themselves.

## Screenshots

⋮ → **Screenshot** takes a picture of the page.

- **Visible area** captures just what is on screen. **Full page** captures the
  whole scrollable page from top to bottom.
- Very long pages are shrunk so the picture stays within a safe size (at most
  20,000 pixels tall). The preview tells you when that happened.
- While a full page is captured, a progress box shows how far it is. Tap
  **Cancel** to stop; the page goes back to where you were.
- After capture, a preview opens. Drag the cyan handle at the top and the
  magenta handle at the bottom to crop, or tap **Reset crop**.
- **Save to gallery** puts the picture in Pictures/Victorious Browser.
  **Share** sends it to another app. **Discard** throws it away. Nothing is
  saved until you pick Save or Share.
- Small pictures are saved as PNG; very tall or very large ones as JPEG.
  File names include the site and the time, for example
  `victorious-example.com-20261227-184000-full.jpg`.
- In a private tab the app asks "This is a private tab — save a screenshot
  anyway?" before saving or sharing.
- Screenshot is not available on a blank page or the new-tab page.
- On Android 8 and 9, saving to the gallery asks for the storage permission.
  Android 10 and newer need no permission.
- The older **Screenshot → evidence** item (⋮ → Recon tools) still saves the
  visible area straight into the evidence logger.

## Download safety scan

Check downloaded files for signs of malware.

- **Automatic check.** When **Scan downloads automatically** is on (the default),
  each download started from the browser is checked on this phone shortly after it
  finishes, while the browser is open. This check works offline and sends nothing.
- **Check by hand.** Open **Downloads** (⋮ menu). Each finished download shows
  **Scan**, or its last result with **Details**. **Scan a file…** (in Downloads, or
  ⋮ → **Scan a file**) lets you pick any file on the phone.
- **What the phone checks:** the file's real type from its content compared with
  its name (for example a `.pdf` that is really an Android app or a Windows
  program), names with a hidden second extension (like `invoice.pdf.exe`), and
  risky types such as Android apps (APK), Android code (DEX), Linux and Windows
  programs, and scripts. ZIP-type archives are looked through without unpacking
  them to storage, with limits so a huge or booby-trapped archive can't fill the
  phone. For an APK it shows the package name, version, permission count with
  sensitive permissions marked, and the signer certificate SHA-256.
- **Online fingerprint checks** are **off** by default. When you turn them on,
  only the file's SHA-256 fingerprint is sent, never the file itself, to
  MalwareBazaar (abuse.ch) and, if you saved your own VirusTotal key in **Check
  link**, to VirusTotal. MalwareBazaar needs a free abuse.ch Auth-Key from
  auth.abuse.ch; it is the same key Check link uses for URLhaus and is stored
  encrypted. Without a key, only the checks on the phone run. Downloads from
  private tabs are never checked online automatically; tap **Scan** to do that.
- **Result.** One verdict: **Clean** (nothing found, and an online check found
  nothing against it), **Unknown** (nothing found on the phone, but nothing
  confirms it is safe), **Suspicious**, or **Known malware**. Each reason says
  where it came from. You can copy the SHA-256, **Keep** the file, **Delete file**,
  or **Share hash**. If an automatic check finds a Suspicious or Known malware
  file, a notification warns you (if notifications are allowed).
- If the phone is offline, online checks say **Couldn't check online** and the
  checks on the phone still work. No check can promise a file is safe.

## Search settings

Find any setting, screen or fleet tool quickly.

- Open **⋮ → Search settings**, or open **Fleet tools** and use the **Search
  settings** box at the top.
- Type a few letters. Results update as you type. Everyday words work too: "ads"
  finds **Ad blocking**, "dns" finds **Encrypted DNS**, and "backup", "password",
  "cookie" and "proxy" find their screens.
- The best matches come first: exact and starting title matches, then keyword
  matches, then description matches. Capital letters and accents do not matter,
  and one typo in a longer word is forgiven (for example "passwrod").
- Tap a result to open it. Where possible, the setting scrolls into view and
  pulses briefly in cyan.
- Settings that normally live only in the ⋮ menu (Desktop site, Reader mode,
  Night mode, Address bar position, Text size, Search suggestions and Lock
  private tabs) open in a small **Display & page settings** sheet.
- If nothing matches, the list says **No matching settings**.
- Search runs on the phone only and works offline.

## Sandboxes

**What it does.** Named, isolated browsing containers backed by the WebView
Profile API — each sandbox has its own cookies, storage and permissions.

**How to use.** Open **Sandboxes** from Fleet tools, pick or name a sandbox, and
open a browser tab inside it. Long-press a link inside a sandbox browser for the same
**Preview link · embed · recon** option as the main browser. A profile is assigned once at WebView creation and
cannot be reassigned mid-session, so choose the sandbox when opening the tab.

**Safety.** On WebViews without multi-profile support everything falls back to one
shared profile (no isolation, no crash). This is the least device-verified feature.

## Intercepting Proxy (Network / History)

**What it does.** On-device HTTP(S) inspection of this app's own WebView traffic —
a localhost socket proxy (LittleProxy on `127.0.0.1`, default port 8888), **not**
an Android VpnService. A BouncyCastle local root CA mints per-host leaf certs.
Each install generates its own root on first use; this app accepts its leaf certs
only while the proxy is running and only for the host each one names.

**How to use.** Open **Network** from the launcher or browser chrome. Toggle the
inspection proxy and intercept on. Browse; the history lists method, URL, host,
status, sizes, headers, request + response bodies, broken-out cookies, and decoded
(not verified) JWTs. Search and filter by method / status / host / content-type.
Clear, Export JSON (full local capture), **Export HAR** (HAR 1.2 with cookies /
Authorization / tokens stripped and bodies omitted), or Modify / Replay an
exchange. From the browser, **Send to repeater** jumps here with the latest
same-origin capture already loaded in the editor.

**Modify-and-replay (Burp-lite).** Intercept in-flight requests, edit method / URL
/ headers / body, then Forward or Drop; or replay any history entry through the
proxy.

**Safety.** Scoped to first-party traffic on your own devices. JWT signatures are
never verified (labelled `decoded-not-verified`). The content blocker records
blocked requests as `BLOCKED` rather than hiding them.

## Recon Workbench

**What it does.** Offline recon utilities — encoders/decoders, hashers and hash
identifier, and URL tools. All pure, local computation; no network.

**How to use.** Open **Recon** from the launcher. Pick a sub-tool, paste input,
read the result. Pivot into OSINT from here.

**Safety.** Entirely offline and non-intrusive.

## OSINT & Dork Builder

**What it does.** Compose Google-dork queries from operators / templates and open
them against Google / DuckDuckGo / Bing; pivot links for public OSINT sources
(crt.sh, DNS, reverse-IP, Wayback, Shodan, Censys, WHOIS, VirusTotal, GitHub /
Google dorks, username / email lookups); and a passive tech fingerprint over
already-captured responses.

**How to use.** Open **OSINT** from the launcher or Recon. Build a dork and open it
in a tab, or tap an OSINT source pivot. The fingerprint tab reads exchanges you
already captured — it does not fetch anything new.

**Safety.** Queries open in the browser for you to review; nothing is automated
against a target. Fingerprinting is passive over existing captures only.

## Deep Research (OSINT hub)

**What it does.** One place for open-source research, opened from **Fleet tools → Deep Research**.
It has seven tabs:

- **Dorks.** Fill in a target domain and/or keyword, then add operator chips: `site:`,
  `inurl:`, `intitle:`, `intext:`, `filetype:`, `ext:`, `before:`/`after:` (YYYY, YYYY-MM or
  YYYY-MM-DD), `"exact"`, `-exclude`, `OR`, and free text. The **dork library** has about
  30 recon templates in groups: exposed files, login pages, directory listings,
  config/backup, errors, docs and people, subdomains, code and paste sites, cameras and
  devices, and cloud storage. You can run a query on Google, Bing, DuckDuckGo or a custom
  engine (`https://…%s`). Queries you like can be saved as ★ favorites.
- **Phone.** Parsed offline with libphonenumber. It shows whether the number is valid,
  its country and region, its location, the original carrier (numbers can be ported to
  another carrier), the line type, time zones, and the E.164, international and
  national formats. There are also one-tap public pivots: search-engine queries,
  wa.me and t.me links, and searches of reverse-lookup sites.
- **Email.** Runs a syntax check, then looks up the domain's MX, SPF and DMARC records
  through Cloudflare DNS-over-HTTPS. It flags disposable domains from a small bundled
  list, which you can refresh from the public-domain disposable-email-domains list. It
  also checks whether a Gravatar avatar exists, and has search pivots. A **Have I Been
  Pwned** breach check is available only if you paste your own HIBP API key. The key is
  encrypted with an Android Keystore key and stays on the phone.
- **Username.** A Sherlock-style check across a bundled starter list of about 28
  sites. You can also tap **Load full Sherlock list** to fetch Sherlock's `data.json`
  at that moment. It sends at most 4 requests at a time, with a short pause between
  them. Each site gets one of four results: *found*, *not found*, *unknown* (rate
  limit, login wall, captcha, server error or unclear answer) or *skipped* (the
  username format isn't allowed on that site). Results open as background tabs.
- **Domain / IP.** DNS records (A, AAAA, CNAME, MX, NS, TXT, CAA, SOA, or PTR for an
  IP) through Cloudflare or Google DoH. RDAP (the structured WHOIS) through rdap.org.
  Certificate-transparency subdomains from crt.sh. Pivots for reverse IP, Shodan,
  Censys, ipinfo, AbuseIPDB, VirusTotal, Wayback, urlscan and more. Two buttons hand
  off to other tools: **Stage for fleet export** and **Open scanner** (which copies the
  target URL first). No automatic IP geolocation is fetched; use the ipinfo pivot.
- **Image (reverse image search).** There are three ways to bring in an image: pick
  one from the device, paste an image URL, or long-press an image in any tab and choose
  **Reverse image search**. With a URL, Google Lens, Bing Visual Search, Yandex
  Images, TinEye or your custom engine (`https://…{url}`) opens on its public
  search-by-URL page. With a local file, the engine's own upload page opens in a tab:
  tap its upload button and choose the file. The app never uploads anything itself and
  never calls private APIs. Metadata is read on the phone: dimensions, type, file size,
  MD5, SHA-256, a perceptual dHash, and EXIF (camera, timestamps, GPS, with a map
  link). You can **Copy EXIF** or **Save to case**. Face-recognition services are not
  included.
- **Case.** A research notebook with cases, targets, notes and timestamped entries.
  You can export a case as Markdown or JSON (share sheet), send it to **Evidence** (it
  is added as a note to the active evidence case), or stage its targets for **Fleet
  export**.

**Network.** Every lookup uses the app's bounded HTTP fetcher: http(s) only, at most
5 redirects, size caps (64 KB for DNS, 512 KB for RDAP, 4 MB for crt.sh, 20 MB for
images), an overall timeout, and no cookies. Lookups go through the local
inspection proxy when it is running, so they also show up in HTTP history. No API keys
ship with the app.

**Safety.** Use this only for authorized security research or your own data. It uses
public sources only and never bypasses logins, paywalls, captchas or site terms.
Nothing is saved unless you tap **Save to case**. Images handed over from a **private
tab** are searched in a private tab, and nothing about them is fetched or saved until
you tap a button. Results from public sources can be stale or wrong. Carrier data,
"found" usernames and breach hits are leads to check, not proof.

## Scanner (Burp-lite)

**What it does.** A web-testing toolset: sitemap/crawler (site tree from captured
history plus a bounded, scope-gated same-origin crawl), an opt-in active scanner
(reflected XSS, error/boolean/time-based SQLi, SSRF indicators per insertion
point), a header fuzzer, a CL.TE / TE.CL request-smuggling heuristic probe
(detection only), and a bring-your-own OOB collaborator client (no bundled
server).

**How to use.** Open **Scanner** from the launcher. Add an in-scope target host,
choose checks, and press Run. Send findings to the fleet export sink.

**Safety.** All intrusive actions are **off by default**, require an explicit
in-scope host and an explicit Run, and never run on browsing traffic. Pure
detection logic is unit-tested.

## Fuzz, Templates & Wordlists

**What it does.** An ffuf-style directory/endpoint brute-forcer (FUZZ-marker or
append mode, wordlist + extensions, concurrency cap, status/size/word/line
filters, live dedup'd results with pause/stop); a Nuclei-**compatible-subset**
template scanner (hand-rolled minimal YAML; id/info/requests/matchers where
matchers are status|word|regex|size over body|header|status with and|or — NOT full
Nuclei: no DSL, extractors, workflows, payloads or variables); and a SecLists-style
wordlist library (import from file/paste/URL, store/list/preview/delete; small
curated starter lists bundled, full SecLists NOT bundled).

**How to use.** Open **Fuzz** from the launcher. Pick a wordlist (or import one),
set the target and markers/filters, and Run. Load or paste templates for the
template scanner.

**Safety.** Both runners are **scope-gated** on the shared `ScannerConfig`
allowlist: off by default, explicit in-scope host + explicit Run required, never on
browsing traffic, with default/max concurrency caps. Pure logic is unit-tested.

## Net ID / Spoof

**What it does.** Upstream proxy chaining (HTTP / SOCKS5), HTML5 geolocation
override, per-session UA presets, and optional fingerprint-surface shims
(platform, languages, hardwareConcurrency, screen, timezone offset, WebGL
vendor/renderer).

**How to use.** Open **Net ID / Spoof** from the launcher. Enable only the
overrides you need for a session.

**Safety.** All overrides are **off by default**. **MAC spoofing is intentionally
not implemented** — a normal Android app cannot change the Wi-Fi MAC; the UI shows
randomized-MAC status read-only and documents the limit. HTTPS-type upstream is
stored but mapped to HTTP CONNECT (see UI note).

## Fleet Export

**What it does.** Push captured endpoints / recon / scanner findings to other
fleet tools via a generic sink: an HTTP POST of normalized JSON to a
user-configured local/mesh endpoint, or a share-sheet / clipboard fallback.

**How to use.** Open **Export** from the launcher (or "Send to fleet" on Network /
Scanner screens). Configure the sink URL + optional bearer token, preview the
dry-run JSON, then send.

**Pentest-Swarm-AI.** Set the endpoint to the Pentest-Swarm-AI server address plus
`/api/v1/fleet/exports` (for example `http://127.0.0.1:PORT/api/v1/fleet/exports`)
and put that server's API key in the bearer token field. A successful send shows
`Sent (HTTP 201)` with the stored export id; a wrong or missing key shows `HTTP 401`.
HackerAI-Commander has no HTTP receiver for this export yet.

**Safety.** Secret stripping drops cookies, Authorization / Proxy-Authorization,
API keys and any password/token/secret/session/cert/key-like field before export —
**no secrets ever leave the device.** Off by default and empty until configured;
the endpoint URL and token are entered by you, not bundled.

## Metasploit Console

**What it does.** A client for the Metasploit RPC API (MessagePack over HTTP, the
`msgrpc` interface): auth.login/logout, console.create/read/write/destroy,
session.list and a generic call. MessagePack is hand-rolled (no dependency added).

**How to use.** Open **Metasploit** from the launcher. Enter your own MSF host /
port / SSL / user / pass and press Connect, then use the interactive console and
session list.

**Safety.** Off / empty by default; nothing connects without your creds and an
explicit Connect. The permissive TLS trust is scoped to this client for your own
MSF host's self-signed cert only.

## Certs (Inspection CA)

**What it does.** Export the local inspection root CA (the BouncyCastle CA the
proxy uses) to Downloads as `.pem` and `.crt`/DER, show its SHA-256 fingerprint,
launch the guided OS install flow, and optionally regenerate the root.

**How to use.** Open **Certs** from the launcher. Export or view the fingerprint;
use the guided install for your own device; regenerate only when needed.

**Safety.** Only the **public** certificate is ever exported — never the private
key. Android cannot silently install a user CA, and modern apps do not trust
user-installed CAs. The root is unique to this install (no shared key ships in the
app), and this browser accepts it for its own traffic only while the proxy runs.
Regenerating takes effect on the next proxy start and invalidates any previously
exported/installed copy.

## Evidence

**What it does.** Capture recon evidence into timestamped **cases** (one folder per
case, JSON index): WebView screenshots (the per-page "Shot" toolbar action),
secret-stripped request/response exchanges, scanner findings and notes. Export a
case as a ZIP (screenshots + Markdown & HTML report + index.json) to Downloads.

**How to use.** Open **Evidence** from the launcher, or tap **Shot** in the browser
chrome to capture the current page into the active case. Export the case when done.

**Safety.** Exchanges are secret-stripped (no cookies/auth/proxy-creds/tokens/
certs). Screenshots draw this app's own WebView to a bitmap — no MediaProjection,
no camera permission.

## Check link (URL checker)

**What it does.** Shows where a link really goes before you open it, and gives one plain
verdict: **Looks safe**, **Caution** or **Dangerous**, with the reasons listed.

**Where to find it.**

- **Fleet tools → Check link** (also a quick chip on the new-tab page).
- **⋮ menu → Check this link** checks the page you are on.
- **Long-press a link → Check link.**
- **Share from any app → Check link.** This is a second entry in Android's share sheet. It
  takes the first link in the shared text (defanged `hxxp://evil[.]com` links and bare
  `bit.ly/abc` links work too). It only handles shared text; it is never offered as a
  browser or for opening links, so normal browsing is unchanged.

**Offline checks (run at once, nothing leaves the phone).** Fake addresses before an `@`
(`https://paypal.com@evil.example`), raw and disguised IP addresses (`3232235521`,
`0xC0A80001`), punycode and lookalike letters (the real ASCII name is always shown next to
how it looks), mixed alphabets, typosquats of known brands (the Anti-Phish known-good list),
suspicious endings, deep or odd host names, unusual ports, very long or %-scrambled links,
backslash tricks, links that forward to another site through a `url=`-style parameter,
risky downloads (.apk, .exe and similar), local/private addresses, and script or `data:`
links. Common shorteners are recognized so you know to expand them.

**Online checks (only when you tap Run online checks).** The screen lists every service a
check will contact before you tap. Nothing else leaves the phone.

- **Expand the link.** Redirects are followed one hop at a time with HEAD (GET only when a
  server refuses HEAD, or to spot a page-level meta-refresh redirect; at most 64 KB is read).
  No page is rendered, no scripts run, no cookies are sent. Up to 10 redirects and 20 seconds.
  A public link that redirects into a private or local address is not followed. You get the
  full chain and the final address.
- **Certificate.** Issuer, validity dates, whether it matches the site, self-signed, and
  whether Android trusts it. Read with a one-off connection that changes nothing global and
  does not touch the inspection proxy's trust. It connects directly, so you see the site's
  real certificate.
- **Domain and server.** Domain age and registrar (RDAP via rdap.org), DNS records and server
  IP (Cloudflare DNS-over-HTTPS), and the country the IP block is registered to (RDAP). That
  country is the registry's, not always where the server physically sits.
- **Reputation.** PhishTank (free, no key; can be turned off). URLhaus, Google Safe Browsing
  and VirusTotal run only if you add your own free key under **Settings**. Keys are stored
  encrypted (Android Keystore), like the Have I Been Pwned key, and sent only to their own
  service. VirusTotal submits the link to VirusTotal. "Not listed" only means a list doesn't
  know the link yet.
- **Headers.** A security-header checklist (HSTS, CSP, clickjacking protection,
  X-Content-Type-Options, Referrer-Policy, Permissions-Policy, COOP), version leaks, cookie
  flags, and detected tech (best guesses).

When the inspection proxy is on, the online lookups go through it and show in proxy history
(the certificate read still connects directly).

**Preview (optional, off by default).** **Text only** shows the final page's words and links.
**Static view** shows the downloaded page in a locked-down viewer: JavaScript off, every
network and file request blocked (no images, scripts or cookies), no storage, links disabled.
It downloads the page once (up to 512 KB) and contacts only that site.

**History.** Checks are saved on this phone only (up to 200). Delete one with the bin icon or
**Clear all**. Checks started from a private tab are never saved. **Share report** sends a
plain summary with the links defanged so they can't be tapped by accident.

**Limits.** [Certain] The verdict is a guide, not a guarantee. A brand-new scam can look
clean, and a safe site can trip a rule. [Certain] This feature has unit tests but has not been
tried on a real device yet.

## Lookup & Reverse Lookup

**What it does.** Looks up a phone number, street address or ZIP code, email address, IP address, or domain. The type is detected automatically from what you type, share, or highlight, and you can pick the type yourself with the chips.

**Where to find it.**

- **Fleet tools → Lookup & Reverse Lookup.**
- **⋮ menu → Look up & reverse lookup** opens it with the current page's address.
- **Share from any app → Look up in Victorious.**
- **Highlight text in any app → Look up in Victorious** (in the text-selection menu).

**Offline checks (shown at once, nothing leaves the phone).**

- Phone: E.164, international and national formats, country calling code and region, location, line type, original carrier hint, time zones, and US/Canada notes such as toll-free (800, 888, 877, 866, 855, 844, 833), premium 900, 555 and special-use area codes.
- IP: IPv4/IPv6 and whether it is public, private, loopback, link-local, shared/CGNAT (also used by Tailscale), documentation, multicast or reserved.
- Email: syntax, domain, disposable-domain check, free-mail and role-address hints.
- Address / ZIP: US ZIP / ZIP+4, state, and street-address format.

**Online checks (only when you tap Look up online).** The screen lists what will be contacted before you tap.

- IP: public registration from rdap.org (network name, range, handle, country, contacts, abuse contact) and reverse DNS through Cloudflare DNS-over-HTTPS. Private addresses are not sent.
- Domain: A, AAAA, MX, TXT and NS records through Cloudflare DNS-over-HTTPS, plus registrar, registration and expiry dates, status and nameservers from rdap.org.
- Email: MX, SPF and DMARC records of the email's domain. Only the domain is sent.
- Address / ZIP: OpenStreetMap Nominatim search, with the normalized address, parts, coordinates and a map link.

**Shortcuts.** Buttons open public lookup pages (for example Melissa Lookups, ICANN Lookup, crt.sh, ARIN, BGPView, AbuseIPDB, Have I Been Pwned) in a **private tab**, with the query safely encoded. The app never logs in to those sites or gets around captchas.

**History** is saved on the phone only and can be deleted one by one or cleared. Lookups started from a private tab are not saved.

**Settings.** You can optionally save your own Melissa (or compatible) API key. It is encrypted on the phone, shown only masked (for example ••••1234), never logged, and off by default. All free checks work without any key.

## VictorLinux PC

Tools → **VictorLinux PC** pairs this phone with your VictorLinux PC's inference gateway and shows what it is running. It works only with a PC you add; nothing is discovered on the network and nothing is sent until you save a PC.

1. On the PC, open Control Center → **Remote access**, turn it on and create a key.
2. In the app, enter the PC's address (its network, VPN or mesh address, like `192.168.1.50` or `https://pc.mesh:8080`). The app uses `https` and port 8080 unless you type others. `127.0.0.1` and `localhost` are the phone; tick **This is a tunnel on this phone** only if you run `adb reverse` or an SSH forward.
3. Paste the key. It is encrypted with a key kept in the Android Keystore and only the encrypted copy is saved. It is never exported, shown, logged or put in HTTP history.
4. Pin the PC's certificate: paste the SHA-256 fingerprint from `victor-tls-cert` on the PC, or tap **Get fingerprint from the PC**, compare every pair with the PC, and tap **They match**.
5. Tap **Save PC**, then **Check PC**.

**Check PC** asks the PC for its read-only report (`GET /victor/companion`). The first good check pins the PC's id. The card then shows one of: **Connected** (host name and running model, or "No model running"), **Offline**, **Tunnel down**, **Bad key**, **Wrong host or certificate problem**, **A different PC answered** (offers **This is a new PC** or **Wrong address**), **Model changed** (offers **Use this model**) or **Unsupported report**.

- The key goes only to the exact saved address and port, over this feature's own pinned connection. It never uses the inspection proxy, never follows a redirect and never changes how the browser or the system trusts certificates.
- A certificate is accepted only if it matches the pin and names the saved address (for a tunnel, the pin alone).
- **Trusted private link with no TLS** allows plain `http` for a mesh or VPN you trust. Your key and replies are then not encrypted.
- **Remove** deletes the key, its Keystore key, the pin and the pinned id from the phone. Nothing changes on the PC.
- **Widget:** long-press your home screen → Widgets → Victorious Browser → **VictorLinux PC**. It shows the last Check PC result and how long ago it ran; tap it to open VictorLinux PC and check again. The widget never connects to the PC itself and holds no key.
- Chat with the PC's model is not built yet.

[Certain] Address, pin and status rules are unit-tested. [Guessing] Not tried against a real VictorLinux PC or on a phone yet.

## Anti-Phish (Defensive)

**What it does.** In-app phishing-awareness training (red-flag cards + a
brand-neutral quiz) and a **passive** page analyzer that scores navigations for
lookalike/typosquat domains, punycode/IDN homoglyphs, mixed-script labels,
suspicious TLDs, structural host oddities, passwords on non-HTTPS, credential forms
on IP-literal hosts, cross-domain form actions, hidden credential fields, and
title/brand mismatches vs a user-editable known-good list.

**How to use.** Open **Anti-Phish** from the launcher. Work through the training and
quiz. Enable the passive analyzer to get an advisory banner at score ≥ 40 on
navigations; dismiss or report from the banner. Export the report log as JSON.

**Safety.** Detection is **off by default** and **non-blocking** (navigation is
never stopped). It is **not** a credential harvester, page-clone wizard, capture
server, or browser-hooking tool. The report log stores host + score + reasons only
— no query strings, secrets or credentials.

## Fleet Bridge v1 / Remote Control

**What it does.** A bound Messenger service lets the owner's own controller app
(`ai.droidcommand.app`) drive this browser as an `EXTERNAL_NODE`. Wire is
newline-delimited JSON; protocol major 1, minor 1.

**Security model.**
- Caller identity via `Message.sendingUid`, cert-pinned to the controller package
  (`ControllerAllowlist`), DEBUG + RELEASE pins.
- External control switch is **OFF by default** (Fleet Control screen). Actions
  (`remote.command`, `macro.*`, `config.*`) and all legacy ops are rejected with
  `not_paired` when off; reads (`capabilities.get`, `node.status.get`) may proceed.
- v1 replay/expiry: reject when `now > timestampMs + ttlMs`; reject reused nonces;
  ttl clamped to 300000 ms.

**Frozen v1 ops.**

| op | kind | remoteAllowed | requiresConfirm |
|---|---|---|---|
| capabilities.get | read | true | false |
| remote.command | action | false | false |
| macro.step | action | false | false |
| macro.run | action | false | false |
| node.status.get | read | true | false |
| config.export | action | false | false |
| config.import | action | false | true |

**How to use.** Open **Control** from the launcher to toggle external control,
approve/reject a pending `config.import`, and read the node id + pinned controller
info.

**Safety.** `config.export` is preferences-only and refuses cookies / passwords /
proxy creds / certs; `config.import` needs on-device approval and **never**
auto-enables external control. Error categories: `invalid_parameters`,
`not_paired`, `not_found`, `proxy_error`, `internal`, `requires_confirm`.

**Blocker and sandbox ops.** The controller can also read the tracker & ad blocker
state (`browser.blocker.status`) and turn it on or off (`browser.blocker.set`),
list sandboxes (`browser.sandbox.list`), and open a URL inside a sandbox
(`browser.sandbox.open`). Deleting a sandbox (`browser.sandbox.delete`) also
deletes its cookies and storage, so it always asks for your approval first with
the same Approve/Reject prompt as page clicks. Private-tab and embed-viewer
profiles are never listed or opened through the bridge.

## Fleet Panels & Mesh

**What it does.** **Fleet panels** (Fleet tools → Fleet panels) lists the owner's own locally-hosted / fleet web
dashboards and opens them in the WebView. Mesh-flagged panels resolve and probe
over Victorious Mesh before opening (this app holds no VpnService).

**How to use.** Add / edit / delete panels from Fleet panels. Tap a panel to open
it; mesh panels run a reachability check first and show an actionable dialog
(Retry / Open Victorious Mesh) if the tunnel is down. Tap **Pin** to pin a panel as
a chrome-less Lite App.

**Mesh settings.** Tap **Mesh settings** on the Fleet Panels screen to edit:
mesh IP ranges (CIDR, defaults `100.64.0.0/10` and `fd7a:115c:a1e0::/48`), your
Headscale `base_domain` for MagicDNS names (blank = unset; `*.ts.net` is not
used), and **Use Victorious Mesh bridge** (off by default). The mesh app is
`com.victorious.mesh`. The status line shows the bridge state, e.g.
"mesh bridge: not authorized yet — using passive detection" until Victorious Mesh
adds this browser to its allowlist; mesh panels keep working via passive VPN
detection either way. The bridge is read-only (`mesh.status`, `mesh.ip`) and your
mesh IP is never logged, saved, or included in config exports.

**Safety.** Reachability probing only — routing is provided by the Victorious Mesh
app when its tunnel is up. No credentials or private IPs are seeded; defaults use
placeholder `127.0.0.1` addresses.


## Extensions (Userscript Engine)

Victorious ships a **WebView-native userscript engine**, not a Chrome/Firefox
extension host. A system WebView has **no WebExtension API**, so `.crx` / `.xpi`
packages cannot run here. What we do support is Greasemonkey / Tampermonkey-style
**userscript logic** injected into pages.

### What it can do
- Parse `==UserScript==` metadata (`@name`, `@namespace`, `@version`,
  `@description`, `@match` / `@include` / `@exclude`, `@run-at`, `@grant`,
  `@require`, `@icon`).
- Match pages with Chrome-style `@match` patterns and `@include`/`@exclude` globs
  (or `/regex/` forms).
- Inject matching scripts at `document-start` (via `onPageStarted`, best-effort —
  not guaranteed before the page's own scripts), `document-end`, or
  `document-idle` (via `onPageFinished`; idle is deferred with `setTimeout`).
- Minimal GM shim: `GM_getValue` / `GM_setValue` / `GM_deleteValue` /
  `GM_listValues` (backed by app storage through a scoped JS bridge),
  `GM_addStyle`, `GM_log`, `GM_info`, `unsafeWindow` (= `window`).

### What is stubbed / not supported
- **No `.crx` / `.xpi` / real WebExtensions.**
- `@require` is recorded but **never fetched** (no remote code loading).
- `GM_xmlhttpRequest` is stubbed (logs + `onerror`) — no cross-origin XHR.
- `GM_openInTab`, `GM_setClipboard`, `GM_registerMenuCommand`, `GM_notification`
  are best-effort or no-ops.
- There is **no userscript sandbox** beyond ordinary page JS; `unsafeWindow` is
  just `window`.

### Manager UI
Open **Extensions** from the Fleet panel (Browse group) or the browser **Exts**
button. Import by pasting a `.user.js` or picking a local file (≤ 2 MB).
Enable / disable / delete; parsed metadata is shown. Three tiny self-authored
starter scripts ship under `assets/userscripts/` (dark mode, storage viewer,
show-all-links). Per-page: the **Exts on/off** chip pauses all extensions for
the active tab's host without uninstalling them.

The older **Scripts** button (host-pattern-only, no metadata block) remains for
simple one-off snippets; prefer **Extensions** for real userscripts.

### Userscripts manager (⋮ → Userscripts)

The userscript engine above is managed from **⋮ → Userscripts** (also Fleet tools →
Userscripts).

- **Add**: **Paste code**, **From link** (an `https://` link to a `.user.js`, up to
  1 MB; only https links, and redirects to non-https links are refused), or
  **Load .user.js** from a file. The `==UserScript==` header is read for
  `@name`, `@namespace`, `@version`, `@description`, `@match`, `@include`,
  `@exclude` and `@run-at`.
- **Edit**, turn on/off, and delete each script from its row. Tap a row for details.
- **New scripts start turned off.** Turn a script on yourself after you have read it.
- **Warning**: scripts can read and change the pages they run on. Only add scripts
  you trust.
- **Private tabs**: scripts never run in private tabs unless you turn on
  **Allow in private tabs** for that script.
- Scripts never run on `file://` pages, the new-tab page, or other app pages.
- **⋮ → Userscripts on this site: N running** shows how many scripts run on the
  current site. Tap it to turn userscripts off for that site, and tap again to
  turn them back on.
- On WebViews that support it, `document-start` scripts run before the page's own
  scripts. On older WebViews they run shortly after the page starts loading.
- The small built-in script helpers are `GM_addStyle`, `GM_getValue`,
  `GM_setValue`, `GM_deleteValue`, `GM_listValues`, `GM_log` and `GM_info`.
  There is no `GM_xmlhttpRequest` network access, and scripts get no access to
  proxy history, saved passwords, or fleet commands.
- Scripts are stored only on this phone, in a simple JSON file that a future
  backup feature can include.


### Userscript editor and starter scripts

- **New script** (⋮ → Userscripts) offers starter scripts: **Blank**, **Hide elements by
  CSS**, **Auto-click a button**, **Dark mode for a site**, **Remove sticky headers** and
  **Log page requests to console**. Each starter uses the placeholder site
  `example.invalid` in its `@match` line. Change it to the site you want. A new script
  is saved turned off, and it is not saved if another script already has the same
  `@name` and `@namespace`.
- **Edit** on a script row opens the full-screen editor:
  - Monospace code with line numbers. Long lines scroll sideways.
  - Pressing Enter keeps the indent of the line above, and adds one more level after
    `{`. **Tab** (the toolbar button or a keyboard Tab) inserts two spaces, or indents
    every selected line.
  - **Undo** and **Redo**.
  - **Find** opens find and replace: previous / next match, **Replace**,
    **Replace all**, and **Aa match case**.
  - **Go to line** jumps to a line number.
  - Keywords, text in quotes, comments and `@` header lines are coloured. Colouring
    turns off for scripts over about 100 KB so typing stays smooth.
- **Checks** shows a live check of the `==UserScript==` header with line numbers:
  missing `@name`, no `@match` / `@include`, badly written `@match` patterns,
  `@grant` values this app does not support, `@require` and `@resource` (not
  supported, ignored), repeated keys, and a `@match` that still has the placeholder
  site. Tap a line to jump to it.
- **Test URL**: type a web address to see whether the script would run there and which
  `@match` or `@include` rule matched, or which exclude rule blocked it. App pages,
  files and other non-web addresses always say it would not run. The on/off switch,
  private tabs and per-site pause are not counted.
- **Save** keeps the script. Going back with unsaved changes asks **Save**,
  **Discard** or **Keep editing**.


## Link preview, embeds & embed recon

**What it does.** Everything runs on the device; there is no preview server.
- **Rich link preview card**: title, description, site name, image and the final URL
  after redirects, read from Open Graph, Twitter Card and oEmbed metadata, with
  `<title>` / favicon / URL fallbacks.
- **Embed recon**: final URL, HTTP status, Content-Type, X-Frame-Options, CSP
  `frame-ancestors` (plus Report-Only, shown as not enforced) and a verdict:
  **Embeddable**, **Conditional** (only listed origins, or obsolete ALLOW-FROM),
  **Not embeddable** (`'none'`, `'self'`, DENY, SAMEORIGIN, conflicting values) or
  **Unknown** (fetch failed, timed out, or a non-2xx status). An enforced CSP
  `frame-ancestors` overrides X-Frame-Options, like current browsers. A
  `<meta http-equiv=Content-Security-Policy>` in the HTML body is reported as an
  **informational** note only — browsers do **not** enforce `frame-ancestors` (or
  framing rules) from meta CSP; response headers remain authoritative.
- **Copy as embed**: Markdown `[title](url)`, HTML `<a href>`, an HTML `<iframe>`
  (only when the verdict is Embeddable; otherwise you get a plain link and the
  reason the iframe was left out), and the provider's oEmbed HTML when one exists.
  Titles and URLs are escaped so a hostile page title cannot break out of the snippet.
  oEmbed HTML is copied exactly as the provider sent it and is untrusted.
- **Sandboxed embedded viewer** (*View embedded*): plays oEmbed players (for example
  YouTube or Vimeo) or frames a page that recon reports as embeddable. If a page is
  not embeddable, the viewer says why and offers **Open as a normal tab** instead.

**How to use.** Long-press a link → **Preview link · embed · recon**, or open
⋮ → Recon tools ▸ **Link preview & embed recon** for the current page. You can type
another URL into the sheet and tap *Check URL*. Sharing text that contains link(s) into Victorious Browser (Android share sheet →
Victorious Browser) opens the preview sheet when there is one http(s) link, or a
**picker** listing every safe http(s) link when there are several (nothing is
fetched until you pick one; *Copy all* is available). Opening an http(s) link with
Victorious Browser opens it in a new tab.

**Privacy and network.** Only `http` and `https` URLs are fetched. `javascript:`,
`data:`, `file:`, `content:`, `intent:` and every other scheme are refused, including
on redirects and in page metadata. Each fetch is bounded: at most 5 redirects, a 15 s
overall deadline, 512 KB of page, 64 KB of oEmbed JSON and 1 MB of image (SVG is never
rendered). Fetches send no cookies and use no HTTP cache. When the intercepting proxy is
on they go through it, so they also appear in Proxy history. Force HTTPS and
Strip link tracking are applied to the first URL and every redirect. GPC sends
`Sec-GPC: 1`. With tracker protection on, preview images on listed tracker hosts are
skipped. Previews are cached in memory only (32 entries, 8 MB, 30 minutes).
**In a private tab nothing is fetched until you tap *Load preview*,** and
private-tab previews are never cached.

**Viewer isolation.** The viewer is a separate WebView with no JavaScript bridge,
no user scripts, extensions or privacy/spoof injectors, no file or content access,
no geolocation, every permission request denied, third-party cookies off, and no
pop-up windows. When the WebView Profile API is available it uses its own
`embed-viewer` profile, and that profile's cookies and storage are wiped when the
viewer closes. The badge shows **ISOLATED PROFILE** or **SHARED PROFILE**. Remote
content only runs inside a sandboxed iframe in a wrapper page that has no script
and a strict CSP. A provider `<iframe>` keeps its own origin. Any other oEmbed HTML
runs in an opaque-origin `srcdoc` sandbox (no cookies or storage, inline scripts
blocked). Both wrapper iframes carry `allow="fullscreen"` / `allowfullscreen` so a
player's fullscreen control is honored via WebChromeClient custom view (system bars
hidden; Back or the player exit leaves fullscreen). Any attempt to navigate the
viewer itself is cancelled and offered as *Open in tab*. Fullscreen grants no extra
privileges (still no bridges, no file access, same sandbox).

**Honest limits.**
- Verdicts are **technical signals only**, based on the headers this device saw on one
  fetch. They are **not legal permission** to embed and say nothing about terms of
  service or copyright. *Embeddable* does not guarantee playback: providers can still
  refuse because of referrer, cookies, region, per-video settings or JavaScript
  frame-busting.
- Recon fetches without cookies, so pages that vary by login or region may send
  different headers to the WebView. Meta CSP `frame-ancestors` is noted but not
  treated as enforcement (per spec). JavaScript frame-busting is not evaluated.
- Some sites serve Open Graph tags only to known crawler user agents, or put them
  beyond the first 512 KB. Built-in oEmbed endpoints cover YouTube and Vimeo;
  other providers need a discovery `<link>`.
- Without multi-profile WebView support the viewer shares the default profile
  (third-party cookies are still off). Some providers (YouTube/Vimeo) may still
  refuse in-iframe playback or fullscreen for policy/referrer reasons — that is on
  the provider, not missing wiring. This has not been verified on a physical device.


### Sites just work (Round 1)

Everyday site features that used to silently fail now work inside the tabbed browser:

- **File uploads.** `<input type=file>` and "Attach photo" buttons open the system picker (single or multiple, honouring the page's `accept` types). Works in private tabs too. Chosen files are handed straight to the page; nothing is uploaded by the browser itself.
- **Fullscreen video.** HTML5 video fullscreen covers the browser chrome, enters immersive mode, and Back exits. Optional Picture-in-Picture when you leave the app while a video is fullscreen (Android 8+).
- **Links to other apps.** `mailto:`, `tel:`, `sms:`, `geo:`, `market:`, and `intent:` links open the matching app. Unknown custom schemes show an **Open in app?** confirmation — they are never auto-launched. `javascript:`, `file:`, `content:`, `data:`, `about:` and `blob:` from pages are blocked.
- **Pop-ups / `target=_blank`.** A pop-up that comes from a user tap opens as a real new tab (with `window.opener` for OAuth). A pop-up the page fires on its own is blocked and shows a **Pop-up blocked** chip: Allow once / Always for this site / Keep blocked. Per-site pop-up policy lives in Site settings.
- **Camera, microphone, location.** When a page asks, you get **Allow once / Always / Block**. Always/Block are remembered per site (never on private tabs). Android runtime permissions are requested only when needed.
- **Site settings.** Reachable from the address-bar SITE / TLS chip, ⋮ → Site settings…, or Fleet tools → Site settings. Controls camera, mic, location, pop-ups (Ask/Allow/Block) and JavaScript on/off, plus Clear for this site.
- **Renderer crash recovery.** If a tab's WebView renderer dies, that tab shows **This page crashed — Reload** and the rest of the app keeps running.

## Privacy protections & Fire

Privacy features inspired by privacy-first mobile browsers, in Victorious neon. **Every toggle is OFF by default** because for recon, trackers, raw URLs, and referrers are often the signal. Open **⋮ → Privacy protections…** or tap the **shield** next to the address bar.

**What it does**
- **Fire** (flame button / ⋮ → Fire…): a confirm sheet with *Burn this tab* (that site's cookies, storage, and history, then the tab closes) or *Close all tabs & burn everywhere* (all tabs, including private ones, cookies, site storage, cache, HTTP auth, history, geolocation grants, saved tab session). Optional *Keep history* / *Keep cookies & site data*. It **never** touches bookmarks, downloads, proxy history/HAR/CaptureStore, extensions, or fireproofed sites' first-party cookies and storage.
- **Fireproof sites**: ⋮ → *Fireproof this site*, the shield sheet, or the manager in Privacy protections. Subdomains of a fireproofed site are covered too.
- **Tracker & ad loading protection**: blocks *third-party* requests to a bundled, hand-curated host list (advertising, analytics, social, session replay, cryptomining). There are per-site exceptions ("Protections on this site" in the shield sheet). It works with the proxy on or off. Blocked requests are **still recorded** in Proxy history, marked blocked.
- **Privacy Dashboard** (shield): per page, it shows trackers blocked or seen, categories, domains, HTTPS upgrades, tracking params stripped, and cookie pop-ups handled, plus a session total.
- **Force HTTPS**: upgrades http→https for typed and clicked top-level navigations. It skips IPs, localhost, single-label/LAN names (.local/.lan/.internal/.home/.test/.onion/.ts.net), and custom ports, and falls back to http if the upgraded load fails.
- **Global Privacy Control**: sends `Sec-GPC: 1` and sets `navigator.globalPrivacyControl = true`.
- **Strip link tracking**: removes utm_*, fbclid, gclid, msclkid, mc_eid, and similar parameters from top-level navigations.
- **Trim referrer**: same-site navigations keep the full referrer, cross-site ones send origin only, and https→http sends none. A strict-origin-when-cross-origin policy is also injected for subresources.
- **Cookie pop-up protection (lite)**: `userscripts/cookie-popups.user.js` clicks "Reject" on common consent managers or hides the banner.
- **Clear on exit**: runs Fire (everywhere, fireproof respected) when the app goes to the background or closes.
- **Search**: DuckDuckGo is the default engine. Bangs work in the address bar: `!g`, `!w`, `!b`, `!ddg`, `!gh`, `!yt` (e.g. `!w kotlin` or `kotlin !w`).

**Honest limits**
- The bundled tracker list is small (~120 hosts), not a full blocklist. First-party and CNAME-cloaked trackers are not caught. You can add hosts from your own https URL (see *Tracker list update* below). The first-party/third-party comparison uses the bundled Public Suffix List (snapshot taken when the app was built; it is not auto-updated), so `a.github.io` and `b.github.io` count as different sites.
- The GPC header, Referer, param stripping, and HTTPS upgrade apply only to top-level GET navigations the browser issues or re-issues. They don't apply to POST forms, redirects, or subresources (WebView limits). The JS GPC flag applies to every page.
- Cookie pop-up handling is heuristic. It won't reach cross-origin iframes and doesn't speak the TCF API. Some banners will remain, and some sites may break. Turn it off per need.
- Fireproofed cookies are preserved by re-writing them. HttpOnly and original expiry attributes are lost (they are re-set as Path=/, 1-year, Secure on https). Cache clearing is always global.
- Clear on exit can't run if Android kills the process outright. Tabs close the next time the browser screen is shown.
- Not included: email protection, AI chat, app-level tracking protection VPN, sync.

**Ad & tracker blocking (filter lists, opt-in).** Open **⋮ → Ad blocking** (or **⋮ → Privacy protections… → Ad & tracker blocking…**) to turn on filter-list blocking. It is **OFF by default**, and no filter lists are bundled in the APK or downloaded until you opt in.
- **Built-in presets:** EasyList (ads) and EasyPrivacy (trackers), downloaded directly from `easylist.to` over `https://` on your device under their publishers' licenses, plus optional custom `https://` filter-list URLs (up to 10 MB per list; cross-scheme redirects rejected).
- **Updates:** Lists auto-refresh at most every 4–7 days (respecting the list's `! Expires:` header) when the app opens and ad blocking is ON. Tap **Update now** to refresh manually. If an update fails, the last good copy is kept. Zero background network runs while ad blocking is OFF.
- **Per-site allowlist & shield chip:** When ad blocking is on, a compact neon `ADS <count>` chip in the address bar shows how many subresource requests were blocked on the current page (tap it to open Ad blocking). Use **Turn off ad blocking for this site** in the menu or sheet to allowlist a site. Private tabs use the same blocking without persisting per-site stats.
- **Fleet & navigation safety:** Top-level page navigations are never blocked by filter lists, and loopback, private LAN (RFC1918), Tailscale/Headscale mesh (`100.64.0.0/10`), single-label, `.local`, `.internal`, and `.ts.net` hosts are automatically bypassed so fleet panels keep working whether the local proxy is on or off.
**Hide an element & My rules.** **⋮ → Hide an element** (also the **Hide an element** button in **⋮ → Ad blocking**) starts picking on the current web page. Tap something on the page: it gets a neon cyan outline and a bar at the bottom shows the rule selector for it. **Bigger** selects the surrounding element, **Smaller** goes back down, **Preview** outlines everything that selector matches, and **Cancel** (or Back) leaves without changing anything. **Hide on this site** saves a rule like `example.com##.banner` to **My rules** and hides the element right away. Picking is not available on the app's own pages or non-web pages, and ends if the page changes.

**My rules** (in **⋮ → Ad blocking**) is a text box for your own Adblock Plus-style rules, one per line: block rules such as `||ads.example^`, exceptions such as `@@||example.com^`, and hide rules such as `example.com##.banner`. Lines starting with `!` are comments. While you type, it shows how many lines are valid and invalid, with the line numbers of invalid lines. Invalid lines are kept when you save but are not applied. The limit is 2,000 lines or 256 KB. My rules work whenever ad blocking is on, even if no downloaded list is enabled. Backup & restore includes My rules in the Browser settings part: Merge adds backup lines that are not already there, and Replace overwrites your rules with the backup.

**Tracker list update (optional).** Privacy protections → *Tracker list update*. Enter an `https://` URL (no default is shipped, nothing is fetched until you tap *Update now*). The file is JSON, at most 512 KB:

```json
{"version": 3,
 "advertising": ["ads.example.net"],
 "analytics": [], "social": [], "session_replay": [], "cryptomining": []}
```

Entries must be plain hostnames. Public suffixes such as `com` or `co.uk` are rejected, invalid entries are skipped and counted, and an update can only ADD hosts to the bundled list. *Remove update* returns to the bundled list.

**Plain-http safety.** The browser itself still loads http pages (recon needs that). But the app's own calls that carry secrets or evidence (fleet export, Headscale API key, msfrpcd without SSL) refuse plain `http://` to anything except loopback, private LAN, Tailscale/CGNAT, `.local`/`.lan`/`.ts.net` style names and single-label hosts. Use https for public hosts. msfrpcd with SSL still accepts its self-signed certificate without verification, so use it only on a network you trust.



## UI / Navigation (Neon Design System)

The launcher (`FleetPanelScreen`) is a grouped dashboard with a brand-ring hero:
Browse, Recon, Offense / Testing, Net ID, Fleet, Defense, plus a **Help / Manual**
tile that opens this manual. A branded Home surface offers the ring, a
search-or-URL quick-open bar and quick actions. Every tool screen shares
`NeonToolHeader`/`ToolScaffold` (ring accent + gradient title + back + actions).
This Help screen itself uses the same neon system and the cyan→magenta BrandRing.
