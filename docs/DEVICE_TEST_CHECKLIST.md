# Phone test checklist

Use this list to try Victorious Browser on a real phone (Android 8.0 or newer).
Nothing here has been checked on a phone yet: the automatic checks only build the app and run
computer tests. Tick each box that works, and write down anything that fails.

**Phone:** ____________  **Android version:** ____________  **Date:** ____________

## Get the test build
- [ ] Download the test build from the repo's Releases page (look for "Test build", marked Pre-release). It is a debug build for testing, not a signed release.
- [ ] Open the downloaded file. If Android asks, allow installs from this source ("Install unknown apps").
- [ ] The app installs and opens. A later test build should install over this one without uninstalling.

## Basics
- [ ] The app opens straight into the browser, with the dark navy look and the supplied Victorious artwork.
- [ ] Open an https page and an http page. Back, Forward, Reload/Stop work.
- [ ] Open several tabs, switch between them with the tab-count square, close tabs, and use Reopen closed tab and Close other tabs.
- [ ] Open a private tab (magenta P / PRIVATE badge). It does not show up in History.
- [ ] Close the app fully and reopen it. Normal tabs come back; private tabs do not.
- [ ] On a narrow phone and with large text, search remains one line, scrolling home tiles stay reachable, and the bottom toolbar stays usable; status indicators scroll separately.
- [ ] Home Bookmarks, Favorites, History, Downloads and Reading list open their own sections; Fleet tools still opens the existing tool catalog.
- [ ] Pin a synthetic saved link via Bookmarks → Favorite; it appears in Favorites after restart. Unfavorite removes the pin without removing the bookmark. Back up and restore bookmarks; existing links and pin state survive.
- [ ] Home Share displays a list of saved web links; choose one, inspect Android’s chooser, then cancel. No link is shared without selection. Blank home never shares the internal URL.
- [ ] Bookmarks, History, Downloads and Find in page work.
- [ ] Long-press a link: the link menu appears (Open, New tab, Copy, Share, Check link, and so on).
- [ ] Fresh install defaults to DuckDuckGo. Then change the search engine (⋮ → Search engine) and search from the address bar.
- [ ] Night mode, Reader mode, Desktop site and Zoom work.
- [ ] Tap a file upload button on a site: the file picker opens.
- [ ] Play a video fullscreen; leave the app and Picture-in-Picture works.
- [ ] Tap a mailto:, tel: or sms: link: the matching app opens.
- [ ] A pop-up from a tap opens as a new tab; a pop-up the page opens by itself is blocked.

## Comfort features
- [ ] Pull down from the top of a page: it reloads with a cyan spinner.
- [ ] ⋮ → Address bar: top / bottom moves the address bar to the bottom, and it stays there after a restart.
- [ ] In the tab switcher, make a tab group, move tabs in and out, rename or recolor it, and collapse it.
- [ ] ⋮ → Lock private tabs: opening private tabs asks for fingerprint or screen lock, and they lock again after leaving the app.

## Passwords and bookmarks
- [ ] Sign in on a normal https site: a banner offers to save the password.
- [ ] Come back to that site: the Fill login chip fills the saved login.
- [ ] ⋮ → Passwords: view, search, add, edit and delete a saved login; add a site to "Never save".
- [ ] No save offer appears in private tabs or on public http sites.
- [ ] ⋮ → Bookmarks → Import HTML loads a bookmark file from Chrome, Firefox, Brave or Edge.
- [ ] ⋮ → Bookmarks → Export HTML saves a bookmark file that another browser can read.

## Search, voice and QR
- [ ] Search suggestions are off by default. Turn them on (⋮ → Search suggestions) and suggestions from the search engine appear while typing.
- [ ] With suggestions on, nothing is fetched while typing in a private tab or when the text looks like a web address.
- [ ] Tap the microphone in the address bar and say a search. If the phone has no speech recognizer, a clear message appears.
- [ ] Tap the QR icon and scan a QR code with a link. It shows the text and waits; it does not open the link by itself. Open, Check link and Copy work.
- [ ] Scan a QR code with an unsafe link (for example javascript:): only Copy and Scan again are offered.

## PDF, translate and encrypted DNS
- [ ] ⋮ → Open PDF… opens a PDF from the phone. Page buttons, jump to page and zoom work.
- [ ] Tap a PDF link on the web: View PDF or Download is offered.
- [ ] A password-protected or broken PDF shows a message instead of crashing.
- [ ] ⋮ → Translate page translates a public page and shows the notice that the address is sent to Google Translate.
- [ ] Translate page does not send a local, home-network or mesh page address to Google.
- [ ] ⋮ → Encrypted DNS: pick Cloudflare, Quad9, AdGuard or a custom https address, and Test DoH succeeds.
- [ ] With encrypted DNS on and the proxy on, normal sites load and local / fleet panels still open.

## Privacy and ad blocking
- [ ] ⋮ → Privacy protections…: turn on tracker blocking, load a page with ads or trackers, and the Privacy Dashboard counts them.
- [ ] Fire burns the current tab or everything, and keeps fireproofed sites signed in.
- [ ] Force HTTPS, Global Privacy Control, Strip link tracking and Trim referrer can be turned on and off.
- [ ] Tracker list update: a valid https list adds hosts; an http link or bad file shows an error; Remove update resets.
- [ ] ⋮ → Ad blocking is off by default. Turn it on: the EasyList and EasyPrivacy lists download.
- [ ] Visit a news site with ads: ads are hidden and the neon ADS count chip in the address bar goes up.
- [ ] Turn off ad blocking for one site: ads show on that site only.
- [ ] Update now refreshes the lists. Turning ad blocking off stops downloads.
- [ ] With ad blocking on, the page you open is never blocked, and local, home-network and mesh fleet panels still open.

## Fleet panels and mesh
- [ ] Fleet tools → Fleet panels lists panels. Add, edit and delete a panel.
- [ ] Open a local panel (for example a tool on this phone or home network).
- [ ] Open a mesh panel with the Victorious Mesh tunnel on: it opens.
- [ ] Open a mesh panel with the tunnel off: a message offers Retry / Open Victorious Mesh.
- [ ] Pin a panel as a Lite App on the home screen and open it.
- [ ] Mesh settings: change ranges or base domain and save.

## Intercepting proxy
- [ ] Start the intercepting proxy. The PROXY chip appears.
- [ ] Browse: Proxy history shows the requests from this browser.
- [ ] Modify and replay a request.
- [ ] Cookie jar, Web storage, Console and Send to repeater work.
- [ ] Export history as HAR.
- [ ] Certs (Inspection CA): export and regenerate the root; interception still works after regenerating.

## Check link and Lookup
- [ ] ⋮ → Check link, or share a link to "Check link": it shows Looks safe, Caution or Dangerous with reasons.
- [ ] A short link is expanded to show where it really goes.
- [ ] Lookup & Reverse Lookup: look up a phone number, address, email, IP and domain; the type is detected.
- [ ] Share text or highlight text and choose "Look up in Victorious": Lookup opens with that text.

## Other fleet tools
- [ ] Recon workbench: encode, decode and hash text.
- [ ] Scanner, Fuzz / Templates, URL tools and Inject open and run on a test page you own.
- [ ] Deep Research (OSINT hub) opens and builds a search.
- [ ] Anti-Phish scores a page.
- [ ] Extensions: enable a starter userscript and see it on a page; the Exts on/off chip pauses it.
- [ ] Sandboxes: create, switch and delete a sandbox; signing in to a site in one does not sign in the other.
- [ ] Evidence logger saves a screenshot or note.
- [ ] Net ID / Spoof: change the user agent and see it on a page.
- [ ] WireGuard: import a profile, accept the VPN prompt, connect and disconnect. Note what happens to the Victorious Mesh VPN.
- [ ] Headscale: list nodes on a real server. A public http:// server address is refused.
- [ ] Metasploit console connects to a real msfrpcd on the home network.
- [ ] Fleet export sends to a receiver on the home network; plain http to a public host is refused.
- [ ] Help opens the manual and search works.

## Userscripts
- [ ] ⋮ → Userscripts opens the userscripts manager.
- [ ] On a fresh install, the starter scripts are listed and start turned off.
- [ ] Add script: paste a script, save it, and it is listed but starts turned off.
- [ ] Import a script from an https link, and load one from a file. An http link is refused with a message.
- [ ] Edit a script, turn it on and off, and delete it.
- [ ] Turn a script on and open a matching site: the script runs, and the menu shows how many userscripts are running on this site.
- [ ] In a private tab, scripts do not run unless you allowed them there.

## Offline pages and reading list
- [ ] ⋮ → Save for offline saves the current page and shows a "Saved for offline" message.
- [ ] ⋮ → Add to reading list, and long-press a link → Add to reading list, both add the page.
- [ ] ⋮ → Reading list: Unread and Read filters and search work.
- [ ] Open a saved offline copy from the reading list: it opens in a tab marked "Offline copy", even with the network off.
- [ ] The reading list shows how much storage offline copies use. Delete all offline copies removes the copies but keeps the list entries.
- [ ] A private tab cannot save a page for offline or add it to the reading list.
- [ ] A page bigger than 25 MB shows a "too big" message instead of being saved.

## Backup and restore
- [ ] ⋮ → Backup & restore → Back up: choose sections, set a passphrase, and save a .vbbackup file.
- [ ] Browsing history and saved passwords are not ticked by default. Ticking saved passwords asks for your fingerprint or screen lock.
- [ ] Restore: open the .vbbackup file and enter the passphrase. A preview shows what is inside.
- [ ] A wrong passphrase shows an error and changes nothing.
- [ ] For each section, choose Merge (keep mine, add new) or Replace, then restore, and check the result.
- [ ] The reading list and userscripts come back from a backup that included them.

## Done
- [ ] Every box above is ticked or marked as skipped on purpose, and problems are written down.
