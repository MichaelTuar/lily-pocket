# Changelog — Lily Pocket

A running record of the Android thin client. Newest at the top. The desktop half (the
brain) has its own changelog in `lily-desktop`.

## 2027-01-01 (final) - Game Night 100% offline in the APK + phone polish + Petal Fleet joystick (v0.4.0)

- **Game Night is now always offline, bundled in the APK:** all ten games, 4,112 referenced voice clips converted WAV -> Opus OGG (32 kbps mono 24 kHz, 35.89 MB, 0 failures), the ten phone HTML copies (`.wav` -> `.ogg`) and four Bouquet backgrounds make a **40.31 MB / 4,126-file pack** in `app/src/main/assets/games/`. It opens immediately from the controller icon - no PC, no tether, no Wi-Fi, no internet, no token, no download step - and plays in airplane mode.
- **`GameNight.kt` is local-only:** hardcoded `LOCAL_GAMES` (ten games), no `/api/games` fetch, no network/loading/refresh state. `GamePlayer` serves bundled `assets/games/...` through a fake local origin (`https://appassets.androidplatform.net/game/...`) intercepted in `shouldInterceptRequest` with Range support, `Cache-Control: no-store` and `LOAD_NO_CACHE`.
- **Phone UX:** portrait locked in the manifest; WebView zoom disabled and overscroll never; page-level horizontal page swipe locked on every game (Bouquet hand-card horizontal scroll stays inside the hand); 2D table view forced for phone Bouquet (toggle hidden; persisted 3D/POV no longer blanks the mobile board); all ten games checked at 374x779 with `scrollWidth <= 374` and 0 console errors.
- **Petal Drop compact phone layout:** six rival mini-boards in one row at the top, own board 188x451 + compact 66 px HUD, status line and seven touch buttons visible without scrolling.
- **Petal Fleet mobile controls:** horizontal **steering joystick** (drag left/right holds A/D, springs back to centre on release) with gas/brake, items, reset, camera and pause buttons; the touch pad now renders only when a race is active.
- **Mini Golf on phone:** compact HUD and scorecard CSS (`#lily-minigolf-phone`), smaller top chrome, touch drag/tap instructions; synthetic touch drag verified (aim -> moving, stroke counted).
- **Performance:** `AvatarPanel(active = !gameNightOpen)` pauses/hides the 3D avatar WebView during Game Night (Bouquet PSS ~475-560 MB vs ~926 MB, idle CPU low); phone CSS disables the full-screen rain animation and modal blur in Game Night.
- **Checkers optional captures in the offline pack:** both jumps and simple steps are legal for you and the AI; multi-jump continuation kept once a chain starts.
- **USB tethering PC-network safety (desktop side, paired):** `Start Lily Phone.bat` now runs the hardened `docked-network.ps1` (tether adapter metric 9000, leftover route/DNS cleanup) and a hidden `docked-watch.ps1`; `Fix PC Network.bat` rescues a PC stuck after tethering. The phone app itself only reads its own tether subnet - it never changes PC networking.
- **Verified:** ten phone games headless start with 0 console errors; airplane-mode on-device grid/Bouquet/Cheat/Petal Fleet/Petal Drop checks; APK build 23 59.75 MB built (last installed on device: build 21; 22/23 pending phone reconnect); security suite 97/97. `versionCode 6` / `versionName "0.3.0"` unchanged at build 27 time; bumped to **versionCode 7 / versionName "0.4.0"** for the final release.
- **Final on-device pass (later 2027-01-01):** APK **build 27** (60.05 MB) installed on the phone; all ten games opened and rendered (Bouquet, Petal Drop, Mini Golf, Pool, Bingo, Chess, Checkers, Petal Four, Cheat, Petal Fleet) with start screens screenshot-checked. Mini Golf now renders the course/HUD/scorecard after Tee off (fixed real-WebView `100vh = 0` collapse with `#lily-minigolf-size` explicit pixel-height script). Petal Fleet phone layout fits 384x748 with zero overflow (2x3 panes 367x350, hotbar below board, compact HUD, keyboard hint/HTML arrow controls hidden, topbar hidden during race, scroll/drag lock, toast 10.5 px) and Kotlin joystick + smaller action buttons. Petal Drop controls are big two-row targets with **Hold swapped into the top row** and rotate buttons moved to the bottom row next to Drop; holding left/right/down repeats smoothly via pointer `heldActs`; topbar hides while playing and the board shifts up (374x779 fits with no scroll). Header subtitle updated to "A Lily's Game Night falling block battle hosted by the Assistant, plant flowers, clear lines bury your friends". Bouquet subtitle trimmed to "A Lily's Game Night card game". Cheat's human challenge window verified on-device over CDP (Cheat! enabled after a friend's play while another friend is next; challenge accepted). Assistant mobile VRM framed by bounding-box centre with 1.85x extent so the chibi no longer fills the screen. Temporary WebView debugging line removed before build 26/27; network/debug forward cleaned. `versionCode 6` / `versionName "0.3.0"` unchanged.
- **Per-character Prompt/add-on on mobile fixed (2027-01-01 final):** the phone used to cache `personaPrompt` / sync / style / chip / pending flags under single global SharedPreferences keys, so switching friends carried the previous friend's custom prompt over. `LilyStore` now stores all persona/add-on keys **per character** (`personaPrompt:<id>`, `personaTemp:<id>`, `personaCtx:<id>`, `personaChip:<id>`, `personaSyncedPrompt:<id>`, `personaSynced:<id>`, `personaStylePending:<id>`, `freeActions:<id>`, with legacy un-suffixed keys read as Lily's cache so existing installs keep her add-on). `pickCharacter` resets all persona state to the new friend's cached sheet (blank if none) before `refreshPersona(ck)`; refresh/save/style calls use the explicit character key and ignore stale in-flight responses if the user switched again. Each friend now behaves like desktop: baked sheet + clean add-on sheet.
- **"Let character use *actions* on their own" toggle on mobile (2027-01-01 final):** added under the Prompt box in mobile Settings (desktop label renamed from "Let Lily..." to "Let character..."). Stored per character via `LilyStore.loadFreeActions/saveFreeActions`; passed to `LilyApi.chat(freeActions=...)` (new `freeActions` body flag) and `LilyApi.chatWarm(..., freeActions=...)`; `MainActivity` resets it on friend switch. Off by default, matching desktop.
- **Assistant floating in sit/seiza fixed (2027-01-01 final):** the chibi Assistant uses a center-based camera (`avatarCenterY`, extent 1.85) that previously followed the pose head-drop at full 1.85x (`poseY * avatarExtentMul`), pushing the camera target too low so he floated/clipped in sitting poses. Camera target now follows `poseY * 0.35`, keeping him grounded through stand/sit/seiza (verified Electron pose renders at 374x779: antenna/head no longer clipped, sitting/seiza body framed in lower half like the cast). APK **build 29** installed (60.05 MB).
- **Phone voice/brain hand-off parity (confirmed, no code change needed):** the phone uses the same voice-engine hand-off as desktop — replies request the active voice engine, and when voice playback finishes the app lets the PC prepare the brain again in the background (implementation details stay private). `Start Lily Phone.bat` launches the same backend as `Start Lily.bat` (phone mode only adds `LILY_REMOTE_TOKEN`).

- **Fresh-install offline Game Night access fixed (build 30):** a clean install opens on the pairing screen, which previously had no way into Game Night before pairing. `PairingScreen` now has **"Play Lily's Game Night offline (no PC needed)"** wired through `LilyRoot` to open the bundled `GameNightOverlay` directly (back returns to pairing). Verified by clean uninstall/install of the clean-source APK: first launch pairing screen -> offline button -> all ten games grid -> airplane mode on -> Mini Golf Tee off rendered, no PC/network/token. Final APK **build 30** (60.05 MB) installed over restored owner data.
- **Norton quarantine handling for STT setup:** setup-lily.bat + README/INSTALL now explain how to restore `setup-stt.ps1` from Norton Quarantine and skip STT safely (text + CPU voice still work); missing-script branch verified in clean-room setup.

## 2027-01-01 - Cast picker on the phone + < back arrow (local WIP, not pushed)

- **< button in the header** (left of the friend's name) opens **"Who are you talking to?"**:
  the cast roster fetched from the PC (`GET /api/characters`) - colour dot, tagline and a check
  on the active friend, including custom friends added on the desktop.
- **Picking a friend switches everything:** that friend's saved chat thread on the phone
  (`lines:<id>`), their default voice, their avatar (downloaded from the PC) and their persona.
  Each friend keeps their own thread on the phone, so switching back restores it.
- **Follows the desktop automatically:** on first connect - or whenever the phone's chosen
  friend disappears from the PC roster (e.g. a friend hidden until their model exists) - the
  phone adopts whichever friend is active on the PC.
- **Roster cache:** the last roster is stored in app preferences so the picker still lists
  your friends while the phone is reconnecting.
- **Requests carry the character:** chat, persona load/save and soul polls send the active
  `character` id, so replies, add-ons and musings always belong to the chosen friend.
- **Reply flow parity:** chat requests include the active voice engine, and once a reply's
  audio finishes the app asks the PC to reload the brain in the background (same hand-off as
  the desktop; details private).

## 2026-12-27 - Docked mode (USB cable) v0.3.0: third encrypted door, blue · Docked light, truthfulness fix, airplane-mode confirmed, KEYone/Android 8.1 pass

- **Docked mode (decision D24, SECURITY-REVIEW §8.17):** plug the phone into the PC/laptop
  with a USB cable, turn on **USB tethering**, toggle **Docked mode (USB cable)** in
  Settings — Lily talks to the PC over the cable with **no Wi-Fi, mobile data or internet**
  (works even with the PC's Wi-Fi off, and in airplane mode); phone charges while docked.
  `versionCode 6` / `versionName "0.3.0"`.
- **New `data/UsbDock.kt`:** detects the phone's USB-tether interface (`rndis*`/`usb*`/
  `ncm*`/`eth*`; Samsung/Pixel `rndis0`, Android 8.x CDC-NCM devices like the BlackBerry
  KEYone `ncm0`), reads its IPv4 subnet dynamically (Samsung = `10.254.42.x`, others may be
  `192.168.42.x`), TCP-scans ONLY that subnet for port 3443 (254 hosts, 32-way, 350 ms),
  returns candidates (untrusted until validated).
- **Pairing/TLS:** `LilyConfig.USB_TLS_NAME = "lily-pc"`; `LilyPairing` keeps a memory-only
  `usbIp` + `usbBaseUrl()` (first in `doors()` while active; never persisted);
  `LilyApi` adds `ConnectionMode.USB`, `probeUsb(ip)` (pinned TLS + `HostnameVerifier` +
  token against `/api/health`, 2xx required), `onUsbDoorCleared()` (forgets the USB door,
  repoints `activeUrl` at the remaining encrypted doors, sets OFFLINE — fail closed) and a
  `usbDoor` flag in the single `connect()` helper that verifies the cert against `lily-pc`
  with Android's **default** hostname verifier (never trust-all / checks-off). Health
  order: USB (blue) -> tunnel (green) -> LAN (yellow). `LilyPairing`/`LilyApi` still use
  the imported cert only.
- **Docked watcher + UI truthfulness (owner bug report, folded into this release):** 4 s
  loop while Docked is on — tether up -> discover + probe + open door; the instant
  `UsbDock.isTetherUp()` goes false (unplug / tethering off) -> `onUsbDoorCleared()`, light
  drops to **OFFLINE** ("· reconnecting") at once, then `health()` falls back to
  WireGuard / home Wi-Fi / offline (never plaintext; stale door cleared if laptop IP
  changes). `LifecycleEventObserver` (`resumeTick`) restarts the 30 s health poll + 4 s
  watcher on every `ON_RESUME`, so returning from Settings or reopening Lily never shows a
  stale door; toggling Docked off does the same. Blue **· Docked** only renders for a
  verified `ConnectionMode.USB`; with Docked still on but tether off / cable unplugged, an
  amber waiting hint (gated on `!tetherUp`; wording from sticky battery `EXTRA_PLUGGED`,
  no permission) replaces the old blue pill: "Docked mode on · USB tethering off — tap to
  turn it on" (cable plugged) or "Docked mode on · plug in the USB cable to dock"
  (unplugged). Tapping opens the phone's USB-tethering screen.
- **UX (manual tethering compromise):** Android can't enable USB tethering from a normal
  app (privileged `TETHER_PRIVILEGED`), and we use no root/hidden APIs. Turning **Docked
  mode (USB cable)** on without tethering opens the phone's USB-tethering screen:
  `android.settings.TETHER_SETTINGS` first, then the AOSP `com.android.settings/.TetherSettings`
  activity for Android 8.x where TETHER_SETTINGS resolves to nothing (verified on KEYone:
  amber pill opens Tethering & Mobile Hotspot directly), then `ACTION_WIRELESS_SETTINGS` /
  `ACTION_SETTINGS`. Settings helper text notes unplugging drops the blue light at once and
  Docked mode stays on so she re-docks automatically next time. No new permissions —
  manifest stays INTERNET + RECORD_AUDIO only.
- **Airplane mode CONFIRMED:** owner tested with the phone in airplane mode ON (Wi-Fi +
  mobile data off) + USB tethering ON + Docked mode ON -> **blue · Docked** worked.
- **BlackBerry KEYone (Android 8.1, API 27) tested on real hardware:** app installs, pairs
  over home Wi-Fi (yellow light) and runs; `ncm0` tether is recognized; amber waiting pill
  + direct tether-settings jump work; with Wi-Fi on + tethering on (`ncm0`) + Docked on it
  scans `192.168.42.0/24`, finds no PC host, stays yellow over LAN and never claims Docked.
  **Windows-side limit (not app-fixable):** KEYone's USB tether is CDC-NCM; the test
  Windows 10 Home 22H2 PC showed the device as "CDC NCM" **Code 28** (no driver bound, no
  USB network adapter — inbox `usbncm.inf` matches only `USB\MS_COMP_WINNCM`, KEYone
  exposes generic `USB\Class_02&SubClass_0d&Prot_00`), so Docked on KEYone is not verified
  end-to-end until Windows binds a CDC-NCM driver. The Samsung daily phone remains the
  verified Docked device.
- **Version note:** this release is **v0.3.0**. The same-day truthfulness fix (tested as
  internal build v0.3.1) and the KEYone/Android 8.1 pass (tested as internal build v0.3.2)
  were folded into the rebuilt **`LilyPocket-0.3.0.apk`** (`versionCode 6`,
  `versionName "0.3.0"`); the interim v0.3.1 / v0.3.2 GitHub releases were pruned to keep
  the Releases page tidy.
- **Docs:** README (Docked mode section with owner's "Why Docked mode?" copy + "What is
  USB tethering?" + how-to + honest limits; blue door; status v0.3.0), SECURITY-DECISIONS
  D24 + footer, SECURITY-REVIEW §8.17 + footer, this file, desktop README/INSTALL/
  CHANGELOG/scripts.
- **Verified:** `npm test` **78 passed, 0 failed, 0 skipped, 78 checks** (static checks:
  USB_TLS_NAME/hostname verifier/no trust-all/ConnectionMode.USB/UsbDock.kt/
  onUsbDoorCleared()/watcher clears on tether loss/tetherUp waiting hint/ON_RESUME refresh/
  `ncm` prefix/AOSP tether-settings fallback); `gradle :app:assembleDebug` BUILD SUCCESSFUL
  -> APK **20,935,883 B**, 124 entries, scanned clean (0 personal-data hits, no res/raw).
  Live owner tests on Samsung (Android 16): paired yellow over LAN with new cert; Docked
  mode blue + chat/voice worked with phone Wi-Fi + data off, with PC Wi-Fi off, and in
  airplane mode; unplug/tethering off -> "· reconnecting" + amber waiting hint (never
  stale "Docked"); tap pill opens tether settings; tethering back on -> blue automatically;
  force-stop + cold relaunch with tethering off -> reconnecting + waiting hint. KEYone
  tests as above. Windows may re-tag RNDIS Public on replug -> `docked-network.ps1` /
  Start Lily Phone fixes with UAC.

## 2026-12-27 (late night, 2) - Universal pairing build (F1 resolved): no token/cert/LAN IP compiled in; first-run pairing screen; public APK safe to ship

- **Removed all PC-bound data from the APK:** `app/build.gradle.kts` no longer reads
  `../lily-desktop/tunnel/pairing-token.txt` or emits `BuildConfig.LILY_PAIRING_TOKEN`
  (`buildConfig` feature off; `versionCode 2`, `versionName 0.2.0`); `LilyConfig.kt` keeps
  only `TUNNEL_BASE_URL` (`https://10.66.0.1:3443`), `PORT = 3443`, `MODEL`, `VOICE`,
  `ENGINE` - no `TOKEN`, no `LAN_BASE_URL`; `res/raw/lily_cert.der` deleted;
  `network_security_config.xml` keeps cleartext off with empty `<trust-anchors />` (no
  system, user or bundled CA).
- **New `data/LilyPairing.kt`:** stores the user's pairing in app-private preferences
  (`pairingToken`, `pairingLanIp`, `pairingCertDer`, `pairingVerified`; allowBackup=false);
  validates 24-hex token, strict IPv4 LAN IP (optional - blank = WireGuard door only),
  and certificate (PEM or DER <=64 KB, X.509, self-signed via `cert.verify(cert.publicKey)`,
  `checkValidity()`); builds an `SSLContext` from a KeyStore holding ONLY the imported
  certificate; `doors()` = LAN first (when given) then tunnel.
- **New `ui/PairingScreen.kt` + `MainActivity` gate (`LilyRoot`):** "Connect to your PC"
  on first run and via menu -> Connection -> Pairing...; system file picker for
  `lily-cert.pem`/`.der` (no new permission); shows SHA-256 fingerprint + valid-until;
  "Connect" saves then runs live `LilyApi.verifyPairing()` (`/api/health` -> Ok /
  WrongToken 401 / TlsError / Unreachable) with plain error messages. Inputs never logged.
- **`data/LilyApi.kt`:** all 15 request sites now go through one `connect()` helper:
  `require(baseUrl.startsWith("https://"))`, `sslSocketFactory = LilyPairing.sslSocketFactory()`,
  hostname verification left ON; `authToken` comes from the pairing; `health()` /
  `doorOrder()` use `pairing.doors()`. No trust-all manager, no default CA, no hardcoded
  token/IP. New `PairingResult` + `verifyPairing()` live check; backend unchanged.
- **Docs:** README (privacy, setup, honest limits, status), `WIREGUARD.md`,
  `WIREGUARD-SETUP.md`, this file; desktop README / INSTALL / `setup-lily.bat` /
  `generate-tls-cert.ps1` / `SECURITY-REVIEW.md` §8.16 / `SECURITY-DECISIONS.md` D23.
- **Verified:** `npm test` **78 passed, 0 failed, 0 skipped, 78 checks** (Android static
  checks rewritten: empty trust anchors, no BuildConfig token, single pinned
  `openConnection()`, pairing gate); `gradle :app:assembleDebug` BUILD SUCCESSFUL -> APK
  **20,919,495 B**; extracted 124 APK entries: 0 hits for live token / placeholder /
  username / the former LAN IP / `192.168.1.50` (example) / cert DER /
  `LILY_PAIRING_TOKEN`, no `res/raw` entries; the owner's LAN IP was also redacted from
  every public doc to the example `192.168.1.50`. `adb install -r` on the connected daily
  phone -> Success; started once with no crash logs. On-device pairing with the PC (Start
  Lily Phone running) is the owner's check.
- **v0.2.1 fix (live test, same night):** pairing over LAN worked first try. With the
  WireGuard tunnel on, the PC side was healthy (service Running, 10.66.0.1 Up, UDP 51820
  listening, ping to phone 10.66.0.2 answered) but the light stayed yellow because
  `LilyApi.health()` probed the LAN door first. Now `health()` probes the **tunnel first**
  (green wins), then the home-LAN door (yellow fallback); `doorOrder()`/`doors()` still
  serve pairing/failover LAN-first. `versionCode 3` / `versionName 0.2.1`; APK rebuilt
  **20,919,495 B**, re-scanned clean (0 personal-data hits, 124 entries), installed `-r`
  on the daily phone (pairing kept). `WIREGUARD.md` wording updated.
- **Project license chosen (owner):** added **`LICENSE`** — PolyForm Noncommercial License
  1.0.0 (`Required Notice: Copyright (c) 2026 the Lily Pocket authors`; canonical text
  from polyformproject.org). Source-available for personal, educational, research and
  other noncommercial use; commercial use requires written permission from the author.
  README gets a license badge + a `## License` section (third-party libraries keep their
  own licenses).
- **README "Make her yours" section (owner request):** added a customization/philosophy
  block after "What she can do": animated photo/GIF backgrounds called out as a **Lily
  Pocket exclusive** (built into the app, not a paid pack), any face/voice/model/persona,
  and the "Nothing locked, nothing rented" no-paywall/no-tiers statement.
- **Optional tip jar (owner):** added `.github/FUNDING.yml` (handle now redacted for privacy)
  for the GitHub Sponsor button + one optional **"Support Lily"** line at the bottom of
  README (free stays free; no tiers/rewards).
- **README wording cleanup (post-publish):** removed third-party franchise terms from this
  standalone repo's README (tagline now "your hand-held window into her world"; footer now
  starts with "Lily didn't stay on the desktop"); status updated from pre-publish to
  **Published - v0.2.1** with the Release link. Desktop README keeps its credited
  fan-inspiration story + Capcom non-affiliation note.

## 2026-12-27 (late night) - Out-of-box phone voice: PocketTTS automatic fallback, WAV default voice, setup creates the pairing token + installs STT/GPU voice

- **Phone voice works on a fresh PC:** `LilyApi.speak()` now posts through a new private
  `postSpeak()` helper returning `(audio, httpCode)`; if the requested engine (Chatterbox,
  the preferred GPU engine) answers HTTP 400 ("not installed"), it retries **once** with
  `pockettts` (the CPU engine `setup-lily.bat` always installs). Network failures are not
  retried (single `noteFailure()`), so no extra traffic on an unreachable PC.
- **Default voice is now WAV:** `LilyConfig.VOICE = "lily cozy gentle and encouraging.wav"`
  (same clip as before, converted to 24 kHz mono 16-bit PCM). PocketTTS cannot decode MP3
  without ffmpeg, so the old `.mp3` default failed on a clean PC; `.wav` works with the
  Python packages setup installs.
- **Pairing token on a fresh PC:** desktop `scripts\ensure-pairing-token.ps1` (run by
  `setup-lily.bat` step 3) creates `lily-desktop\tunnel\pairing-token.txt`; `app/build.gradle.kts`
  reads it at build time into `BuildConfig.LILY_PAIRING_TOKEN` (placeholder only if absent).
  Desktop setup also now installs speech-to-text (`scripts\setup-stt.ps1`) and optionally
  the GPU voice (`scripts\setup-chatterbox.ps1`).
- **README updates:** Setup steps 1–2 now describe token auto-creation + build-time token
  injection (no source edit), the honest-limits note mentions the locally created token,
  and Status reads 78/78 security checks.
- **Verified:** `gradle :app:assembleDebug` BUILD SUCCESSFUL — APK **31,151,311 B**
  (BuildConfig token sha12 unchanged `35094866ad17`); `adb install -r` on the connected daily
  phone → **Success**; desktop `npm test`: **78 passed, 0 failed, 0 skipped,
  78 checks**. Owner's own phone/desktop saved voice may still name the old `.mp3` — re-pick
  "lily cozy gentle and encouraging" once if replies come back silent.
- **Publish-hygiene redaction sweep (owner request, 2026-12-27):** device serial numbers
  and the previous avatar model's old name removed from this CHANGELOG and
  `SECURITY-REVIEW.md`; `SECURITY-DECISIONS.md` footer reworded. Post-sweep scan of the
  36-file ship set: 0 live-token, username, serial, old-name or email hits.

## 2026-12-26 (late evening) - Phone default model lily-g4b:latest, gradle build docs, Qwen3-TTS removed from docs/tests, README factual sync

- `LilyConfig.MODEL = "lily-g4b:latest"` (was `partner-qwen4:latest`) — matches the persona model
  built by `setup-lily.bat` and the README manual Quick Start; backend + `src/llama.js` defaults
  also moved to `lily-g4b:latest`.
- Phone build instruction in pocket README now says `gradle :app:assembleDebug` (Gradle 8.x + JDK 17
  or newer) because this repo has no `gradlew` wrapper; desktop README/INSTALL/setup-lily.bat phone
  checklist updated to match (and the checklist now names `tunnel\pairing-token.txt`).
- Qwen3-TTS engine removed from the desktop code/docs per owner choice; pocket `SECURITY-REVIEW.md`
  references scrubbed (2-entry TTS registry: pockettts + chatterbox). Suite still 78 checks.
- **Verified:** `npm test` in lily-desktop: **78 passed, 0 failed, 0 skipped, 78 checks**;
  `gradle :app:assembleDebug` BUILD SUCCESSFUL — APK rebuilt 31,151,311 B (BuildConfig token sha12
  unchanged `35094866ad17`, VOICE still `lily cozy gentle and encouraging.mp3`).
- **Docs:** this file, desktop `CHANGELOG.md`, `SECURITY-REVIEW.md`, `SECURITY-DECISIONS.md`,
  both READMEs, `RESUME-HERE.md`.

## 2026-12-26 (evening) - Bundled model becomes Lily (renamed previous model), default voice lily cozy, greeting ritual + clock nudges ported from desktop

- **Bundled avatar:** the previous bundled avatar file replaced by **`assets/lily.vrm`** (16.85 MB; same
  bytes as the new desktop `Lily.vrm`, which is the owner's previous avatar model with its old name
  references renamed to Lily and permissive owner-made license flags). Code/comments/labels updated: `AvatarView.kt`
  (`assets.open("lily.vrm")`), `MenuSheet.kt` ("Bundled — Lily" / "Bundled Lily stays the fallback."),
  `MainActivity.kt`, `LilyStore.kt`, `app.js` comments, pocket README.
- **Default voice:** `LilyConfig.VOICE = "lily cozy gentle and encouraging.mp3"` (was a different private voice clip).
- **Greeting ritual + clock nudges (parity with desktop `src/main.js`):** new `Ritual.kt` (exact desktop
  greeting lines/buckets, reunion >=20h / >=48h days line, fresh-fact weave, stretch nudge after 2h open,
  late-night line 00:00-05:00 once per calendar day). `MainActivity.kt` fires the greeting 12s after launch
  (uses new `LilyStore.lastChatAt` for the reunion gap, fetches `LilyApi.freshFact()`), runs the once-a-minute
  nudge loop while RESUMED, shows a 10s notice pill and speaks via `speakReply` (mute-safe, waits while busy).
- **Backend:** new token-gated `GET /api/memory/fresh` in `lily-desktop/backend/server.js` returns the newest
  memory fact <=48h or `{"fact":""}` (never logged; 17 endpoints on the 401 wall now; suite still 78 checks).
- **Verified:** `gradle :app:assembleDebug` BUILD SUCCESSFUL; APK **31,151,311 B**; APK assets contain
  `assets/lily.vrm` 16.85 MB and no old bundled avatar file; BuildConfig token sha12 unchanged `35094866ad17`.
  Install on connected KEYone: see RESUME-HERE. Owner's eyes/device still to confirm the new Lily look and
  greeting/nudge behavior.
- **Docs:** desktop `CHANGELOG.md`, this file, `SECURITY-REVIEW.md` §8.15 + footer, `SECURITY-DECISIONS.md`
  footer, READMEs, `RESUME-HERE.md`.

## 2026-12-26 (afternoon) - Publish gate (F1): pairing token rotated + stripped; APK build injects from gitignored file

- **What changed:** the live pairing token is no longer hardcoded in `LilyConfig.kt` (old token
  sha12 `25d6fba5412f` retired). A fresh random 24-hex token (never printed; sha256 first12
  `35094866ad17`) lives ONLY in gitignored `lily-desktop\tunnel\pairing-token.txt`.
- `app/build.gradle.kts`: reads `../lily-desktop/tunnel/pairing-token.txt` (or
  `LILY_PAIRING_TOKEN` env) at build time and injects `BuildConfig.LILY_PAIRING_TOKEN`
  (`buildConfig = true`); absent -> placeholder `REPLACE_WITH_YOUR_PAIRING_TOKEN` (phone fails
  closed with 401). `LilyConfig.TOKEN` is now `val TOKEN: String = BuildConfig.LILY_PAIRING_TOKEN`.
- **Verified:** `gradle :app:assembleDebug` BUILD SUCCESSFUL; generated `BuildConfig.java`
  carries the injected token (sha12 `35094866ad17`, len 24); new APK 21,047,607 B installed on
  the connected KEYone (BBB100-1, Android 8.1.0); token sweep: old token 0 hits, new token 0
  hits outside the gitignored file; desktop `npm test`: **78 passed, 0 failed, 0 skipped, 78
  checks**. Backend not running at check time (not started by us); phone mode needs the owner
  to start `Start Lily Phone` (reads the new token) and the daily phone needs the new APK
  installed when connected. Residual F1: the built APK still embeds the token -> personal build;
  do not publish the APK publicly until the pairing screen lands.
- **Docs:** `SECURITY-REVIEW.md` F1 addendum + §8.14, `SECURITY-DECISIONS.md` D21,
  `CHANGELOG.md` (desktop + this), both READMEs' honesty bullets, `RESUME-HERE.md`.

## 2026-12-26 (early morning) - Clipboard notes no longer leak into chat (PC backend fix; no phone rebuild)

- **What the owner hit:** with clipboard notes saved, Lily sometimes replied with the
  clipboard instruction text itself instead of a natural answer, breaking immersion.
- **Cause (PC backend prompt, not the phone app and not just the GGUF model):**
  `lily-desktop/backend/server.js` injected a bracketed clipboard block plus the
  "Reminder protocol" paragraph into every `/api/chat` prompt - even with an empty
  clipboard - and roleplay-tuned local models can continue bracketed prompt text aloud.
- **Fix (PC side only - `backend/server.js` + desktop `src/renderer/chat.js`):** the
  clipboard block is built only when the current user message is about
  reminders/agenda, and it rides in Ollama's system field (after the persona) instead of
  the chat prompt. Unrelated chats carry no clipboard notes and no reminder protocol at
  all. The desktop chat renderer sends `userMessage` (raw current-turn text) so history
  words cannot trigger it; the phone's existing raw `message` path works unchanged.
- **Verified:** `npm test` in `lily-desktop`: **78 passed, 0 failed** (2 new checks); an
  isolated temp-backend run with the owner's gemma-3-4b roleplay-tuned GGUF: unrelated
  chat -> no clipboard context attached; "what's on my agenda today?" -> natural answer
  from the notes with no meta leak; "remind me to water the plants tomorrow" -> clean
  reply + note captured. No phone rebuild; APK unchanged (21,047,366 B). The live
  backend still needs one restart to load the new `server.js`.
- **Docs:** desktop `CHANGELOG.md`, this file, `SECURITY-REVIEW.md` §8.11,
  `SECURITY-DECISIONS.md` D18 note + footer, `RESUME-HERE.md`.

## 2026-12-26 (early morning) - Clipboard "Add a note" box stays visible above the keyboard (phone rebuild + install)

- **What the owner hit:** with the Clipboard panel open (top-right clipboard icon) and the chat
  history showing, tapping **Add a note...** opened the keyboard and the clipboard box slid
  behind it - you could not see what you were typing.
- **Root cause (layout, phone app only):** the bottom stack (chat history + clipboard panel +
  message bar) was a wrap-content Column pinned to the bottom with `imePadding()`. The chat
  history can take up to 320dp; once the keyboard opened (~348dp on the test phone), the fixed
  content was taller than the space left above the keyboard. Compose places the last children
  beyond the padded area, so the bottom of the clipboard panel (the Add a note field) and the
  message bar ended up under the keyboard. The notes list was also unbounded (up to 100 notes
  stacked), so many notes could push the field down even without the chat.
- **Fix (`MainActivity.kt` only; no API, storage, permission or backend change):**
  - the bottom Column now fills the area above the keyboard/nav bar
    (`fillMaxSize().imePadding().navigationBarsPadding()`, `Arrangement.Bottom`), and the chat
    history is the first thing to shrink when space is tight
    (`weight(1f, fill = false)` with the existing 320dp cap). The clipboard panel and the
    message bar are measured first, so they stay just above the keyboard; the history scrolls
    in whatever room is left.
  - the clipboard notes list is bounded at 160dp and scrolls
    (`heightIn(max = 160.dp).verticalScroll(rememberScrollState())`), so many notes cannot
    push "Add a note..." down again.
- **Verified live on the handset (Android 16, 1080x2316, keyboard top y=1338):** opened
  Clipboard, tapped **Add a note...**: the field got focus at bounds `[68,931][787,1089]`
  (249 px above the keyboard), typed test text "test note 123" was visible in it, and the
  message box stayed visible at `[23,1157][661,1315]`. The top-right clipboard button still
  opens the panel (tap at `[1001,418]`) even though the bottom stack now fills the screen.
  Test text was never sent to the PC (Add was not pressed); a clean relaunch returned the
  main screen with keyboard hidden and no test draft.
- **Build:** `app-debug.apk` 21,047,366 B, 2026-12-26 01:02:49, Gradle exit 0, installed with
  `adb install -r` (data/prefs kept). `npm test` in `lily-desktop`: **76 passed, 0 failed**.
  Note: the reinstall restarted the app while the owner was using it, so an unsent in-memory
  message draft was lost; saved persona/style/clipboard data were untouched.
- **Docs:** this file, `RESUME-HERE.md` (new current addendum), `SECURITY-REVIEW.md` (§8.10 -
  explicitly no security-relevant change), `SECURITY-DECISIONS.md` footer note.

## 2026-12-26 (early morning) - WireGuard green-light key mismatch fixed; helper + launcher now stay in sync (guide update, no phone rebuild)

- **What was wrong (diagnosis; no phone code change):** the phone's WireGuard tunnel was
  up, but Lily's light never went green - even after deleting the phone tunnel and
  scanning fresh QR codes from the helper again. Not the token or the certificate: the
  app token matched `start-lily-phone.ps1`, both copies of the pinned certificate were
  byte-identical, and the HTTPS door answered 200 with the token and 401 without it on
  `10.66.0.1:3443` and the LAN address. The mismatch was **WireGuard keys**: re-running
  `lily-desktop\wireguard-setup.bat` made a fresh set in `lily-desktop\tunnel\wireguard\`
  (the QR codes the phone scanned), while the PC's `WireGuardTunnel$lily-pc` service was
  still running the older config in `lily-pocket\tunnel\lily-pc.conf`. The helper's
  conflict guard left that service alone by design, so the phone's tunnel was up but
  `10.66.0.1` had 100% ping loss.
- **Fix (desktop scripts + this repo's guide; phone app untouched):**
  - `wireguard-install.ps1`: new `-ReplaceExisting` switch (plus a guard that the existing
    service really is a `wireguard.exe` tunnel) so a user-confirmed switch can replace a
    `lily-pc` service from another folder.
  - `wireguard-setup.ps1`: asks (default **Yes**) "Switch the PC tunnel to this new setup
    so the new QR codes work? Needs UAC. [Y/n]" when a differently-located tunnel is
    found; answering n keeps it and warns in red. New final check verifies the installed
    service points at `tunnel\wireguard\lily-pc.conf`, is running, and has `10.66.0.1`
    up before saying the QR codes match. Keeping existing setup files after a skipped-UAC
    run now continues to the install/verify step instead of exiting, without rotating keys.
  - `start-lily-phone.ps1`: prints a phone-link preflight before starting the backend -
    checks the PC tunnel is installed, running from `tunnel\wireguard\lily-pc.conf`, not
    older than its config, with `10.66.0.1` up; checks the TCP 3443 firewall rule (via
    unelevated `netsh`) and placeholder tokens; gives a one-line fix hint when anything
    is out of sync. It never blocks launching (the home-Wi-Fi fallback still works).
- **`WIREGUARD-SETUP.md` updated:** Part 1 step 8 (switch + verify), skipped-UAC
  recovery, Part 3 launcher check, troubleshooting rewritten for the switch prompt,
  `-ReplaceTunnel` helper option, re-run guidance, and an honest note that the helper
  verifies the PC side only (delete a stale phone tunnel and rescan the current QR if you
  scanned an old code).
- **Verified live (2026-12-26 early morning):** with the owner's OK the PC service was
  switched to `lily-desktop\tunnel\wireguard\lily-pc.conf` (service Running, path matches,
  adapter `lily-pc` `10.66.0.1` Private, TCP 3443 + UDP 51820 Private rules). Phone ->
  PC tunnel: 100% loss before, 2/2 replies (0% loss) after. Preflight probe: `[ok]
  WireGuard tunnel: PC tunnel is running and matches the QR setup in tunnel\wireguard.`
  Temp-folder dry runs (cleaned up): QR decodes byte-for-byte with jsQR, keep-existing
  leaves files identical, replace rotates keys and decodes, conflict answer n leaves the
  live service untouched, zero key-like strings in console output, 0 PowerShell parse
  errors. The owner then started phone mode (backend PID 29676, listeners 3001 + 3443) and
  a post-start probe through the tunnel returned 200 with the app token and 401 without it
  on both `10.66.0.1:3443` and the LAN address; green-light confirmation on the phone is
  pending the owner's eyes. No phone rebuild; APK unchanged (21,046,258 B).
- **Docs:** desktop `CHANGELOG.md`, `README.md`, `INSTALL.md`; this file;
  `SECURITY-DECISIONS.md` D20 amendment + footer; `SECURITY-REVIEW.md` 8.9 + header/
  addenda/footer; `RESUME-HERE.md` current addendum.

## 2026-12-26 (early morning) - Persona prompt + style persist across restarts; example persona picker; neutral settings copy + "Lily" brand mark (phone rebuild)

- **Prompt loss fixed - Settings -> Prompt now keeps what you saved.** Three phone-side
  defects were behind the report: (1) persona loaded once at launch with no retry, no cache
  and one door, so a brief network race left the box blank and Save could write that blank
  over the PC's prompt; (2) the lit style chip lived in memory only, and value-derived
  preset matching let "Cozy & grounded" win ties over the Vibe slider; (3) preset, Vibe and
  memory-span taps only moved the slider and did not reach the PC until Save was tapped.
- **What changed (phone app only; no desktop, backend or API change):**
  - `data/LilyStore.kt`: app-private SharedPreferences cache (same D12 sandbox) for
    `personaPrompt`, `personaTemp`, `personaCtx`, `personaChip`, `personaSyncedPrompt`,
    `personaSynced`, `personaStylePending`. The PC's `data/persona.json` stays the single
    source of truth.
  - `data/LilyApi.kt`: `doorOrder()` (last-good door first) and `getPersona()` /
    `savePersona()` now fail over across both pinned-cert HTTPS doors (connect 3 s / read
    10 s each, success noted on first 2xx).
  - `MainActivity.kt`: state paints from cache at launch; `refreshPersona()` runs on
    connect (TUNNEL/LAN) and on every Settings open; refresh never overwrites an unsaved
    prompt draft; `pushStyle()` auto-saves style changes (preset chip, Vibe apply/save,
    memory span, slider release) using the last synced prompt, never the draft; a pending
    style is pushed after the first successful load; a persisted chip wins over value-derived
    matching when local temp/ctx match the PC; legacy installs derive the chip from temp on
    first PC load; the chip is saved explicitly by handlers, never on first composition.
  - `ui/MenuSheet.kt`: slider release saves, preset chips call `onPresetSelect(label, temp)`,
    helper text explains that taps save to the PC right away and stay lit after a restart.
- **"Load example" is now a picker of starters + a random one (owner suggestion, same
  rebuild):** new `data/PersonaExamples.kt` bundles 10 ready-made personas written in
  second person with neutral they/them wording so they suit any avatar: Moss (bookshop
  friend), Juno (space mechanic), Rowan (study partner), Pip (hype friend), Wren (late-night
  listener), Ember (curious explainer), Sage (gentle coach), Mica (storyteller), a minimal
  few-lines example, and a fill-in-the-blanks template. The PC's own classic example from
  `/api/persona` is added as "The classic" when it differs. `MenuSheet.kt` shows an
  "Example personas" dialog with each starter's title and a one-line "what it teaches"
  blurb; tapping one fills the prompt box as a draft only (never auto-saved), **Surprise
  me** loads a random starter that differs from what is already in the box, and the
  bundled starters work even when the PC is unreachable. A helper line under Load example /
  Save explains the draft-then-Save flow.
- **Neutral copy + brand mark (same rebuild):** the menu header and the main-screen top row
  read "Lily" (main screen: "Lily" beside the link light). Settings copy is gender-neutral:
  "They also read your tone automatically...", "Their own thoughts", "Lighting", "Speak
  replies aloud", "Match their face to your tone", "Their face", "Chat lives on this phone
  only", prompt placeholder "Who are they? Write their personality here...", "Leave it empty
  and the model's built-in voice answers." Main screen: placeholder "Message", statuses
  "Thinking...", "Finding their voice...", "Listening...", "Saved - this is who they are
  now.", empty clipboard note "Nothing here yet, add a note below or ask them to remind you".
  `LilyApi` error is "No reply came back." Left unchanged on purpose: internal soul-prompt
  speaker label `"Lily: "` (model context only, desktop parity), app name/package/internal
  identifiers, comments, docs.
- **Built + installed:** Gradle 8.11.1 `assembleDebug` BUILD SUCCESSFUL;
  `app/build/outputs/apk/debug/app-debug.apk` 21,046,258 B (2026-12-26 00:30:57, final build
  with the picker), installed on the daily phone with `adb install -r` (prefs kept). Prefs
  probe on the persistence build: `personaPrompt` len 27, `personaSyncedPrompt` len 27,
  `personaSynced=true`, `personaTemp=0.78`, `personaCtx=4096`, `personaChip=Cozy &
  grounded`; force-stop + relaunch kept all keys; PC `GET /api/persona` stayed promptLen 27,
  temperature 0.7799999713897705, numCtx 4096. Picker probe via `uiautomator` (no
  screenshots): tapping Load example opened "Example personas" listing "The classic", "Moss -
  the bookshop friend" (+ blurb), "Juno - the space mechanic" (+ blurb), "Rowan - the study
  partner", with "Close" and "Surprise me"; the prompt draft length (1249) and the PC persona
  were unchanged by opening/closing the dialog. Prompt content never printed. Chip taps and
  "Surprise me" taps via adb not automated - owner eyes test.
- **Docs:** `SECURITY-DECISIONS.md` D12 amendment + D19 note + footer; `SECURITY-REVIEW.md`
  8.8 + header/addenda/footer; `RESUME-HERE.md` addendum. Still publish-gate (unchanged):
  F1 live token in `LilyConfig.kt` / `start-lily-phone.ps1`.

## 2026-12-25 (late night) — WireGuard setup guide + QR helper (D20) · no phone rebuild needed

- **New plain-English guide — [`WIREGUARD-SETUP.md`](WIREGUARD-SETUP.md):** walks a
  non-engineer from zero to a green light: what WireGuard is (three sentences), a
  checklist, Part 1 run `lily-desktop\wireguard-setup.bat` on the PC (fresh keys, QR
  codes, QR page in browser, optional UAC install of the PC tunnel + Private firewall
  rules), Part 2 install the official WireGuard app on Android and scan the two QR
  codes, Part 3 first test on home Wi-Fi (green with tunnel, yellow fallback), Part 4
  cellular/Away (DHCP reservation, router **UDP 51820** port-forward to the PC, CGNAT
  check vs the router's WAN IP, dynamic WAN IP note), Part 5 daily use (one tunnel at a
  time), Part 6 troubleshooting, Part 7 privacy/security notes, Part 8 manual reference
  / helper flags / uninstall, honest limits.
- **No Android code changed** — no APK rebuild needed. The app already points at
  `https://10.66.0.1:3443` (tunnel) and `https://192.168.1.50:3443` (LAN fallback).
- **Links:** `README.md` (WireGuard paragraph + optional step 6 in Quick start) and
  `WIREGUARD.md` (top pointer to the guide; note that keys and QR codes come from the
  helper) now point to `WIREGUARD-SETUP.md`.
- **Security log updated:** `SECURITY-DECISIONS.md` **D20** (self-service WireGuard
  helper: fresh keys via `wg.exe`, gitignored `tunnel/wireguard/` output, Private-only
  UDP 51820 rule scoped to `wireguard.exe`, one optional `api.ipify.org` lookup, no
  secrets printed, conflict guard for an existing `lily-pc` service, vendored MIT QR
  library) + footer; `SECURITY-REVIEW.md` §8.7 (what it is, security posture, what was
  tested, what was not run on the owner's PC), header/addenda/companion range, and the
  port-table row for 51820/UDP.
- **Live tunnel/keys untouched:** all helper tests ran in temp folders with fake or
  auto-detected addresses; the owner's live `E:\Projects\lily-pocket\tunnel\` files and
  `WireGuardTunnel$lily-pc` service were never modified.
- **Still publish-gate (unchanged):** F1 — live token embedded in `LilyConfig.kt` /
  `start-lily-phone.ps1`; never publish `RESUME-HERE.md`, `tunnel/`, `data/`, or
  generated WireGuard configs/QRs.

## 2026-12-25 (late night) — 🔒 HTTPS-only phone link (D19) · F5 resolved · phone rebuilt

- **HTTPS replaces the plaintext LAN fallback (D19; resolves F5).**
  - `LilyConfig.kt`: `BASE_URL = "https://10.66.0.1:3443"` (WireGuard, green) and
    `LAN_BASE_URL = "https://192.168.1.50:3443"` (home Wi-Fi fallback, yellow). Both
    doors are now HTTPS + token; no plaintext path exists.
  - `network_security_config.xml` rewritten: `cleartextTrafficPermitted="false"`
    everywhere (no exceptions); trust-anchors **only** `@raw/lily_cert` (no system
    CAs, no user-installed CAs); domain-config for `10.66.0.1` and `192.168.1.50`.
  - `res/raw/lily_cert.der`: the **public** half of the PC's self-signed
    certificate (RSA-2048/SHA-256, SANs `10.66.0.1` + `192.168.1.50` + loopback for
    local smoke tests). Public cert only — no private key ever enters the repo or
    APK. Gitignored: each reader generates their own via
    `lily-desktop/scripts/generate-tls-cert.ps1`.
  - `LilyApi.kt` / `AndroidManifest.xml`: comments updated; app logic unchanged.
- **APK rebuilt + installed:** `app-debug.apk` 21,122,334 B, includes
  `res/raw/lily_cert.der`; clean launch, no SSL/crash logcat errors.
- **Live phone proof (home Wi-Fi, real handset):** `curl` to
  `https://192.168.1.50:3443` with the public cert → 401 (connect 18.3 ms, TLS 36.2 ms,
  total 47.5 ms); without `--cacert` → SSL self-signed failure (exit 60); plaintext
  `http://192.168.1.50:3001` → connection refused (exit 7).
- **Owner's eyes test passed:** WireGuard **off** → yellow light + chat works;
  WireGuard **on** → green light + chat works. Both doors verified end-to-end.
- **Docs updated:** `SECURITY-REVIEW.md` §8 (HTTPS pass, live proof, OWASP Top
  10:2025 final scorecard, plain-English cheat sheet, HTTPS Q&A) and
  `SECURITY-DECISIONS.md` D19 (+ amendments to D1/D3/D5/D8/D13/D15);
  `lily-desktop/scripts/security-test.mjs` is now **76 checks** (76 / 76 green, 71
  on the quick run) and generates a throwaway cert per run.
- **Still publish-gate (unchanged):** F1 — the live token is embedded in
  `LilyConfig.kt`; rotate it and decide the launcher/README story before publishing.
  Never publish `RESUME-HERE.md`, `tunnel/`, `data/`, or the generated cert.

## 2026-12-25 (evening) — security hardening pass (F10–F17) · freeze holds · no phone rebuild needed

- **No phone code changed in this pass** — the Android thin client binary is
  untouched (last build still the clipboard-icon build, APK 19:53 / PID 13249).
  The feature freeze holds; this was the security adversary pass on the PC
  backend + desktop shell, plus the shared docs.
- **Suite now covers the phone's static cage too:** `lily-desktop/scripts/security-test.mjs`
  (`npm test`, 68 checks, disposable backend + mock Ollama) verifies the Android
  manifest asks for exactly `INTERNET` + `RECORD_AUDIO`, `allowBackup="false"`,
  the network-security-config is wired, and cleartext is blocked everywhere
  except the four owned hosts (`10.66.0.1`, `192.168.1.50`, `localhost`,
  `127.0.0.1`). Set `LILY_POCKET_DIR` if the pocket repo is not a sibling folder.
- **Shared docs updated (this repo):** `SECURITY-REVIEW.md` §7 "Pentesting our
  own app" — new findings F10–F17, baseline before/after evidence, residual
  risks, OWASP scorecard update, and the tools you can run yourself (suite,
  curl, DevTools, ZAP/Burp, Postman, nmap/Wireshark, jadx/Android Studio,
  npm audit/gitleaks/Semgrep). `SECURITY-DECISIONS.md` gains D14–D18.
- **Phone-relevant fixes live on the PC backend:** CSRF origin + JSON
  Content-Type guard, auth before body parsing, exact CORS, log-field
  sanitizing, response hygiene; desktop personality/clipboard windows now
  explicitly sandboxed (restart desktop once to load).
- **New finding F15 (accepted + bounded):** the model-writable Remind-Me
  clipboard (`[NOTE: ...]`) is a persistent prompt-injection channel — text/
  voice only, no tool loop, 100 notes × 500 chars, visible and deletable by you
  in the phone panel or desktop window, rendered as plain text. Documented with
  tests; no app change.
- **F1 still open (publish gate):** the pairing token is hardcoded in
  `LilyConfig.kt` (and the launcher); README must be honest or the future
  pairing screen retires it. Do not publish the current token.
- Full detail: `lily-desktop/CHANGELOG.md` same date + `SECURITY-REVIEW.md` §7.

## 2026-12-25 (evening) — the Remind-Me clipboard (THE LAST FEATURE → freeze)

- **📋 Clipboard on the phone** — a slim "📋 Clipboard · N notes" strip sits
  above the message box; tapping it opens the panel: your notes list, an add
  field, × remove. Also reachable from the menu (new Clipboard section →
  "Open the remind-me clipboard"). Notes live on the PC (`data/clipboard.json`)
  — never logged (F2: counts only), never uploaded.
- **Chat reads it** — every /api/chat prompt now carries the notes as a block
  (the memoryBlock precedent): "what's on today's agenda?" / "anything to
  remind me today?" just works — she reads your clipboard like you do.
- **Chat writes it** — a poor-man's tool call in the soul-composer grain: the
  prompt teaches "remind me about X → end with [NOTE: X]"; the backend strips
  the marker from her reply (never seen by the user), stores the note, and
  the strip count refreshes after the reply. Model fumble → type it in the
  panel (graceful fallback).
- Shared with the desktop via the same file — the desktop clipboard window
  (menu → "Remind-me clipboard…") edits the same notes over an fs-based IPC
  bridge (no backend needed).
- Built + installed + verified: APK 19:53, PID 12605, clean launch; backend
  PID 27004; endpoints proven (GET/POST round-trip). **User's word: this is
  the last feature — freeze after this.**
- **❄️ FEATURE FREEZE DECLARED (~19:58):** user confirmed the clipboard works
  and called the feature set done — the build is CLOSED. What follows is only
  the publish track (security suite → setup script → README → publish).
- Same evening: the clipboard icon moved to the top-right column under the
  message icon (third in the ⚙️/💬 stack) — a DRAWN white clipboard glyph,
  theme-tinted while its panel is open, no text label, bottom strip removed.
  The menu's Clipboard entry still opens the same panel.

## 2026-12-25 (Christmas morning) — the mic feature: tap or hold, and the drawn mic

- **Mic modes (the last feature build)** — Settings → Voice: **"Tap to speak"**
  (one tap starts, one tap stops) vs **"Hold to speak"** (the original
  press-and-hold). Desktop parity: chat.js already had MIC_MODES
  ['button','open','ptt'] — the phone ports the button/ptt pair. **"Send
  immediately"** toggle: a finished transcription goes straight out (the
  desktop's sendNow) — with one courtesy the desktop doesn't have: if she's
  mid-reply, the words land in the input box instead of being lost. Defaults
  preserve the original behavior; both persist.
- **The drawn mic** — the 🎤 emoji is retired. The glyph is now Canvas-drawn
  (capsule, cradle arc, stem, base): no icon pack, no dependency — the
  zero-dependency grain of the whole app — soft red while listening, and the
  button breathes (a 1.07× pulse) so the mic feels alive like everything else.
- **One door for every message** — typed, attached, and spoken messages now all
  flow through `dispatchMessage()`: same mood inference, same bubble treatment
  (📎 names), same soul breathing-room stamp. Refactor, not rewrite.
- **Imagination copy, rewritten for humans** — "What this slider changes is how
  freely she words things. Steady: ask the same question twice and she answers
  the same calm, precise way every time… Dreamy: she takes more risks —
  unexpected words, metaphors, playful tangents… Not sure? Cozy & Grounded is
  the tested sweet spot." (The old copy described a vibe; this one describes
  behavior — user feedback: "even I'm clueless what this does.")
- Built + installed + clean launch (morning): PID 22843, bundled avatar ready, fps
  116.9 (Full). One compile typo on the first attempt (a stray argument in the
  glyph's base line) — fixed in 30 seconds, exactly as the notebook documented.

## 2026-12-25 (Christmas morning) — the Prompt box + the "+" button → feature freeze

- **Prompt box (Settings, very top)** — her personality, typed not compiled.
  One file on the PC (`data/persona.json`) every path honors: the phone and the
  desktop chat window through `/api/chat`, the desktop pet window through
  `llama.js` — one soul, one personality, every face. "Load example" fills the
  box with the canonical Lily persona; empty box = today's behavior, untouched.
  Never logged (F2), never uploaded.
- **Plain-English controls (the vocabulary decision)** — **Imagination**
  (Steady ↔ Dreamy) instead of "temperature"; **Memory span** (Quick/Normal/Long
  picker) instead of "num_ctx" — a picker, not a slider, because that knob moves
  VRAM; **Style presets** (Cozy & grounded / Playful & wild / Focused & calm) as
  one-tap bundles. `min_p`/`repeat_penalty` are never shown (sane fixed
  defaults). Rationale (user's, for the README): raw parameter names are
  implementation details leaking into the product surface — they require
  understanding LLM sampling to name your own companion. Users know the feeling
  they want; the app knows the decimal. Same principle as "Her own thoughts":
  labels are part of the product. An "Advanced" disclosure (publish day) keeps
  the real names available for tinkerers — simplification never means hiding
  the machinery from those who seek it.
- **"+" button (Settings toggle, default on)** — the desktop's attachment system
  ported: docs/PDFs/Word/photos picked beside "Message Lily…", chips above the
  input, six files max, 25 MB per file. Photos are downscaled to ≤1600 px JPEG
  on the phone and ride the existing images channel (vision-model routing
  included); documents go to the backend's extractor (a re-export of the
  desktop's `attachments.js` — no drift) with the verbatim anti-injection
  preamble + `<<<FILE CONTENT>>>` fencing, so both devices compose identical
  prompts. Bytes only, never paths; file contents never logged (F2). Express's
  HTML-413 trap fixed with a JSON error middleware; aggregate size guard added.
- **Performance setting verified** — 30/60/Full chips; the renderer logs real
  fps every 5 s (`fps 118.7` uncapped on the S908W; `/30` when capped).
- **KEYone verdict: IT WORKS.** The 2017 BlackBerry (BBB100-1) runs the app —
  "not the best but that's okay," exactly as the thin-client design predicted.
  "Runs on a 2017 BlackBerry" is now a fact, not a hope. (The Performance
  setting is that device's best friend.)
- UX fix same morning: the long persona explanation moved below the controls —
  Imagination/Memory/presets now sit within reach of the Prompt box.

## 2026-12-24 (soul night, part 2) — the desk-companion cadence

- **Retune (user call):** "45–120 min apart" made the feature feel useless — she
  now thinks aloud every **5–10 min** (max 24/day, SKIP backoff 10–20 min). The
  numbers live in the shared backend endpoint (`/api/spontaneous`) and the desktop
  scheduler mirrors them; the phone just polls. Menu hint reworded to match the
  rhythm ("like a companion thinking aloud beside you").
- **Desktop parity (user call):** same cadence, the "Her own thoughts" label on
  both desktop menus, and the F2 log-content gate extended to the desktop
  scheduler — one soul, one schedule, across both devices.
- First murmur of the night landed 20:43 (cooldown file = receipt); its words were
  lost to the wording-rebuild restart and were never logged — F2 by design.
- **Reading pose removed (user verdict: "not good at all"):** chip gone from the
  Pose menu, rig function + camera framing + aliases gone from app.js; Free Will
  drift excludes it automatically (POSE_KEYS drives the drift). Six poses remain;
  a stale 'reading' command falls back to stand via canonicalPose.

## 2026-12-24 (soul night) — Her own thoughts: she shares what's on her mind

- **The soul, ported** — the desktop's spontaneous-speech package, now shared across
  devices. New toggle in the menu (section renamed **FOCUS → MODE**): rarely she
  follows up on something you told her, or shares a thought genuinely on her mind,
  grounded in your last few exchanges, in your selected persona's voice. Her lines
  arrive as chat messages and speak aloud when the room is quiet.
- **The backend owns the guardrails** (`POST /api/spontaneous`): the SAME cooldown
  file the desktop scheduler uses (`data/spontaneous.json`), so desktop and phone
  can never double-talk her — one soul, one schedule. Memory follow-ups ~once a
  day (eligible facts 12 h–10 days old, never retried); musings 45–120 min apart,
  max 4/day, quiet hours 00:00–05:00; the model may always SKIP — she doesn't fill
  space for the sake of it. Model default: partner-qwen4 (never the gemma4-e4b
  trap, SECURITY-REVIEW F6).
- **The phone adds courtesies**: never mid-reply, mid-think, mid-focus-session,
  backgrounded, offline, or within 2 min of your message; jittered 75–150 s poll
  rhythm. Logs carry the kind only, never content (F2 privacy default applies).
- **Wording matters** (user's call, and right): the first draft's "she speaks
  first" / "silence is a feature" framed her quietness as a system property —
  management-speak about a person. Renamed to **"Her own thoughts"**, and the hint
  now says the quiet between you is *comfortable, not empty*. Same mechanism,
  opposite feeling: she isn't muzzled; she isn't chatter for chatter's sake.
  This instinct feeds directly into the README voice for the publish.

## 2026-12-24 (after Act 3) — Free Will: she chooses her own poses

- **"Free Will" chip in the Pose section** — the desktop's Free Spirit, ported: on a
  lazy random schedule (**25–95s gaps — the desktop's exact cadence**) she drifts to a
  random pose that isn't her current one, and the cross-fade does the rest. Two
  desktop rules carried over verbatim: **explicit intent always wins** (choosing any
  pose retires the mode) and **no mood flickers** (a random expression on a random
  pose read as a glitch, not aliveness — the desktop learned this the hard way). The
  ambient layer keeps her hands and face occupied between drifts; she's never frozen.
- Persists across restarts like everything else; the launch log proves the channel
  order (saved pose restored first, then the mode handed to her).
- Same session: **Act 3 (the gaze) was built, seen, and REMOVED by the user's verdict**
  — see RESUME-HERE. The **soul / speaks-first** feature is logged for a later build
  with a full sketch (shared cooldowns so desktop and phone never double-yap,
  SKIP-allowed prompts, sane default model instead of the gemma4-e4b trap).

## 2026-12-24 (Act 2 — the renderer pass) — three more poses + she's ALIVE

- **Seven poses now** — **Seiza** (kneeling, hands on thighs), **Casual Lean** (hip-heavy
  contrapposto), and **Reading** (floor-seated with an invisible book) join Stand, Sit,
  Think, and Lounge. Ported from the desktop rig verbatim — same IK, same aim directions,
  same proportions math — with camera framing auto-computed from each posed skeleton
  (the floor poses pull back a touch). Rig measurements in logcat confirmed the geometry
  on the bundled avatar on the first build.
- **The ambient idle layer (tier 1)** — the desktop's "living in the room" system,
  adapted to the phone's frame loop: standing **weight shifts, crossed arms, hand on a
  random hip**; sitting **foot-dangle with cycling patterns** + a **posture slump
  (20–30 s) with sit-up resets**; lounging **lazy air kicks + cat stretch** (with a soft
  mouth yawn); and **slow idle glances** away-and-back every 25–70 s — skipped while
  she's talking or while you're turning her head, so nothing ever fights you. Same
  idle→in→active→out machine, same activity pools and weights as the desktop, activity
  poses (cross / hip / cat stretch) precomputed once per VRM as IK deltas.
- **Verified live on first launch:** all 7 poses measured sane on the bundled avatar; the lounge
  scheduler picked `kicks` ~5 s after ready (logged); her persisted pose loaded; her
  arms still auto-mirror correctly.
- Act 3 (the gaze that finds you — tier 2) is queued: first pass ships, then tuning
  rounds with the user's eyes.
- **"Her lighting" slider (user request, same night)** — the bright key light was
  breaking immersion against a moody background GIF (she read as pasted-on, not
  placed-in). Settings now carries a 🌑→☀️ slider (0.3–1.3, 0.05 steps) scaling both
  scene lights; **new default 0.85** — dimmed a touch out of the box, as asked.
  Persists like everything else; verified clean on first launch.

## 2026-12-24 (Act 1 of the five-feature session) — dual path, avatar picker, background picker

- **Dual-path connection (D13)** — the app prefers the WireGuard tunnel and falls back to
  the home LAN when the tunnel is down *at home* (same token, same cage, impossible on
  cellular). Link light: green = tunnel, **yellow = LAN fallback**, red = unreachable,
  grey = checking — no label, the docs carry the detail. Verified live the night it
  shipped: tunnel off → `connection: LAN` logged → the app kept working on its own.
  The 30s health poll re-prefers the tunnel automatically when it returns.
- **Avatar picker** — the menu now lists the PC's avatars folder (14 VRMs at launch)
  through new token-gated backend
  routes (`/api/avatars`, `/api/avatar?name=`). Selections stream to app-private storage
  (atomic temp→rename, no full-file buffering) and the page reloads onto the new face.
  The bundled avatar stays the fallback. Security probes all pass: path traversal → 400, wrong
  extension → 400, no/wrong token via LAN → 401, legit → 200 + `model/gltf-binary`.
- **Background picker + GIFs** — choose any photo (or **GIF — CSS animates those
  natively**, zero animation code) from the gallery; it's copied to app-private storage,
  served through the WebView asset handler behind a dark wash so her face and the UI stay
  readable over any picture. New MIME mappings (.gif/.webp). Persists like everything else.
- **The cleartext cage now covers exactly your PC's two addresses** — tunnel (10.66.0.1)
  + LAN fallback (192.168.1.50) + loopback for USB testing. Everything else stays blocked.

## 2026-12-24 — The tunnel landed: Lily answers from anywhere 🌍

- **`BASE_URL` is now the tunnel address** — `http://10.66.0.1:3001`. The app doesn't
  care whether it's on the couch or on a continent anymore: same encrypted door, same
  token, same endpoints. The old home-LAN address is retired from the app.
- **The cleartext cage got tighter** — `network_security_config` now permits plaintext
  to the tunnel address + loopback only (USB testing); the home-LAN domain was removed.
  Defense in depth beneath WireGuard: even a misconfigured tunnel couldn't make the app
  speak plaintext to anything but your PC.
- **Remote path verified over REAL cellular** — Wi-Fi off (route table: `rmnet_data0`,
  `wifi_on=0`), authenticated HTTP through the tunnel returned **200 + health JSON**
  from the phone, across the public internet, via the router's UDP 51820 forward. The
  home path was verified earlier the same day (401 no-token / 200 with-token through
  `tun0`). Both legs proven.
- **Firewall lesson logged:** interface-scoped Windows Firewall rules don't match Wintun
  traffic — marking the adapter **Private** and relying on the profile-scoped rule is
  what works. (Recorded so future-us doesn't fight Wintun twice.)
- **Daily use:** at home → activate the "Lily" (home) tunnel; away → activate the remote
  tunnel. The link light tells the truth either way. Future decision, logged not
  scheduled: the IP-rotation plan (DDNS vs manual re-check) for when the home IP changes.

## 2026-12-23 (night) — she can sit down: the pose system arrives

- **Pose system (minimal subset)** - the desktop's pose rig, ported to the phone
  renderer: **Stand, Sit (chair), Think (hand at chin, head tilted)**. Same proven
  mechanism as desktop: rest-pose capture from whatever VRM is loaded, avatar-space IK
  (analytic two-bone arms, aimed segments), per-pose quaternion snapshots, and the ~1.6s
  cross-fade so she settles into a pose the way a person does. New **POSE** section in
  the menu; your choice persists like voice and model.
- **The camera follows her** - each pose records how far her head drops (measured from
  the posed skeleton at build time), so Sit keeps her centered instead of floating under
  a standing frame, with a slight pull-back so thighs read in frame.
- **She stays alive in every pose** - the head/chest idle sway composes *on top of* the
  pose instead of fighting it; blinks and lip-sync are untouched.
- **Defensive by construction** - if the rig ever fails to build on an unusual model, she
  falls back to exactly her pre-pose behavior, logged, never a crash.
- APK built clean (21:50). **User-verified same night: "poses are working perfect"** -
  Stand/Sit/Think all good, and the chosen pose survives a full app restart. Rig
  measurements confirmed the geometry before the eyes did: sit hands at knees / feet on
  floor, think hand exactly at chin height.
- **Lounge + touch-orbit (same night, second pass)** - the user's all-time-favorite pose
  arrives with the desktop's projection camera solver: it projects every posed joint plus
  hair/clothing volume and solves for the closest full-body fit. On the portrait screen
  the horizontal spread dominates (solver: dist 3.22 vs ~1.9 standing), so lounge-Lily
  reads smaller than standing by design; crop-tightening is a logged, one-knob tune if
  the eyes say so. Geometry verified from the numbers: hands exactly at chin (0.145),
  legs kicked up behind (feet at 0.407).
- **Orbiting mode** - a menu toggle under Pose (off by default, so a pocket never spins
  her by accident). On: drag her body to turn the whole model around the vertical axis
  (a screen width = a half turn); drag near her face to turn/tilt her **head** within
  human neck limits (±72° yaw, ~35° up / ~40° down - the desktop's values). Both angles
  ease at the desktop's rate and persist across restarts, as does the toggle itself.
  This is the phone's answer to fixed-camera framing - and to skirt angles on any
  character: user-side control until model-side fixes land.
- **Lounge zoom, tuned by the user's eye (two rounds)** - the first full-body fit read
  too zoomed out on a portrait screen (dist 3.22), so the solver now fits horizontally
  to the UPPER body only (kicked-up legs may fall out of frame - the standing frame's
  "crop the legs, never the crown" philosophy), and the `LOUNGE_ZOOM` knob was pulled
  to 0.8 on the user's call. The journey: 3.22 → 2.84 → **2.27**, final verdict:
  *"exactly the right ratio... okay this good"* — verified.
- Still not ported (by choice): Free-Spirit drift and the other floor poses
  (seiza / reading / journaling).

## 2026-12-23 (evening) — memory that survives, and the persona swap proven

- **Chat persistence (D12)** - the conversation and your menu choices (voice, model,
  speak-replies, mood-auto) now save to the app's *private* storage and survive restarts
  and crashes. Capped at the last 200 lines so it can't bloat. New **Clear conversation**
  button in Settings wipes it for good. Nothing new leaves the phone, and it's excluded
  from cloud backups.
- **Persona swap verified end-to-end** - backend test: chatting with
  `model=lily-g4b:latest` returns `modelUsed: lily-g4b:latest` and a reply in that
  persona's own voice. The phone's Model picker feeds straight into it.
- **Backend now logs** - stdout/stderr captured to `backend-out.log` / `backend-err.log`
  next to `server.js`, so a future crash has a witness. (It went down once midday; it's
  back up, token door verified over the LAN path — the same route the phone uses.)
- **Voice pre-warm** - the app now asks the PC to load its voice worker at launch and
  again after every reconnect, through the same token-gated `/api/tts/warm` door (no new
  network path). Measured today: a cold worker took 13s+ per line (up to ~77s from
  fully cold, slower with VRAM contention); warm it's ~5s. The midday backend death is
  what made replies drag - pre-warm means the first spoken reply never pays that cost
  again, even across a backend restart.
- **WireGuard: parked on purpose.** The tunnel build pauses here by choice; when it
  resumes, the first session is a full security review of the whole path (OWASP-style
  walk-through), then the install finishes. Keys, configs, and the phone QR are staged
  and untouched in `tunnel/` (git-ignored — private keys never ship).

## 2026-12-23 (morning test fixes) — what her hands found

First real-world workout on the phone surfaced five bugs plus one feature request. All
fixed; the last round is built and staged (phone was charging, so deploy is next session).

**Round 1 — shipped on-device:**
- **Status-bar clearance** - the link light / name and the top-right icons now sit below
  the punch-hole camera and battery icons (`statusBarsPadding`), so nothing clips.
- **Menu scroll bounded** - the sheet's scroll area is capped at ~82% of the screen and
  clears the gesture nav bar, so the bottom options are reachable.
- **Focus ±5** - the timer pill grew −5 / +5 minute buttons, as suggested in testing.
- **Chat history is a toggle** - a 💬 icon under the gear shows/hides it; history is hidden
  by default (clean avatar view) and auto-opens when you send, so the reply is seen.
- **Rotation persistence** - the Activity now handles `orientation|screenSize` itself
  (`configChanges`), so Android no longer destroys and rebuilds the screen on rotate:
  the chat survives rotation instead of vanishing. (Landscape *framing* of the avatar is
  still a separate question - portrait-lock vs. tune-together, still open.)

**Round 2 — deployed 11:25, user-verified:** menu reachability, model list, focus ±5 all
confirmed working on-device.
- **Input bar no longer covers the menu** - the real cause of "can't reach the bottom of
  Settings": the always-on message/mic/Send row was drawn on top of the sheet. Now the
  whole bottom column hides while the menu is open and returns when it closes (the
  user's diagnosis, confirmed and shipped).
- **Model picker** - the menu gained a **Model** section (like the desktop's GGUF
  dropdown): the backend proxies Ollama's `/api/tags` at `/api/models` (staying the single
  token-gated door - the phone never talks to Ollama directly), and chat now passes the
  chosen persona. Verified live: partner-qwen4, lily-g4b, and 8 more list on the PC.

## 2026-12-23 (overnight build) — the menu, Focus, an icon, and the tunnel plan

A big night of laying bricks. All of it compiles clean; deploy + runtime test together in
the morning (the phone was off the cable overnight, so nothing is installed yet).

- **The menu** - a gear options icon (top-right) opens a bottom sheet with the clear
  categories: **Mood** (wear a face by hand), **Voice** (pick which clip the PC speaks
  with, listed live from the PC), and **Settings** (speak-replies on/off, and whether her
  face follows your tone automatically). Built as a custom overlay (dimmed scrim + sliding
  panel) instead of the experimental Material3 sheet API, so it behaves the same everywhere.
- **Focus Mode** - a 25-minute pomodoro, toggled from the menu. A timer pill counts down
  at the top and Lily calls the start and the break out loud, in her own voice.
- **A real icon** - the default Android robot is gone. A hand-built vector lily (warm cream
  petals + a gold heart on deep indigo), shipped as an adaptive icon so it shapes to any
  launcher. (The AI image generator was unavailable tonight - a credential error - so this
  is a clean, deterministic first pass; refine together if you want a different look.)
- **Connection status + auto-reconnect** - a live link light beside her name (green = PC
  reachable, red = lost), a health poll every 30s, and a "reconnecting" hint so a network
  blip recovers on its own.
- **WIREGUARD.md** - the full morning setup guide for the zero-trust tunnel: keys, both
  devices' configs, the one-line app switch, and an honest breakdown of "the away problem"
  (public IP vs self-hosted relay vs Tailscale) so we choose together once we know your
  internet. Built and tested together - the one hill I die on.
- **Docs** - README.md, this CHANGELOG, and SECURITY-DECISIONS.md (now 10 decisions deep).

### Still ahead (deliberately not tonight)
- **Pose** - porting the desktop's full pose system into the phone renderer is a big lift;
  the thinking is scaffolded, but the build deserves daylight and your eyes on it.
- **WireGuard** - guide staged; the real tunnel needs both devices and us, in the morning.

## 2026-12-23 — Milestone 3c: the soul (mic + mood)

- **Hold-to-talk mic** - hold the 🎤, speak, release. Records 16 kHz mono PCM on the
  phone, wraps it in WAV, ships it to the PC's Whisper (`/api/transcribe`), and the
  transcript lands in the text box. The phone is the ear; the PC does the hearing.
  - `RECORD_AUDIO` permission added (requested on first hold, never before).
  - `MicRecorder` (AudioRecord + WAV header) and `LilyApi.transcribe`.
- **Mood → face** - her expressions now react to the emotional tone of your message.
  - `app.js` gained a `setMood` channel (additive — lip-sync/blinks untouched): maps
    happy / relaxed / sad / angry / surprised / neutral to whatever the VRM ships, with a
    warm "relaxed" baseline on load.
    - `AvatarView` pushes the mood to the page; `MainActivity.inferMood()` reads your
      message's tone with on-device keyword heuristics (zero model calls).
- **Readable text box** - black field, light-gray text (was low-contrast on the dark UI).

## 2026-12-23 — Milestone 3b: the voice + motion

- **Cloned-voice replies** - after each reply the PC synthesizes it (Chatterbox, the
  partner voice clip) and streams the WAV back; the phone plays it and flips the
  `speaking` bit so her mouth animates with the words.
- **Spinning gear + motion** - the "thinking / finding her voice / listening" pill fades
  and slides, the gear rotates while she works, and message bubbles float up as they
  arrive. Slow moments read as *alive*, not frozen.

## 2026-12-22 — Milestone 3a: the handshake

- **Text chat over the LAN** - the phone talks to the PC's backend (Ollama persona model)
  over the home network, gated by a pairing token. Avatar full-screen, chat floating over
  the bottom, input lifted above the gesture bar + keyboard.
- **Bundled avatar** - the bundled avatar ships in the APK and streams to the renderer at
  `/avatar/model.vrm` (Milestone 3 will stream it from the PC instead).

## 2026-12-22 — Milestone 2: the face

- **VRM renders on the phone** - ported the prototype's `AvatarView` (WebView + three.js +
  three-vrm). The bundled avatar loads, breathes, blinks, idle-sways, and lip-syncs off a `speaking`
  bit. ~118 fps on the S22 Ultra.

## 2026-12-22 — Milestone 1: the pipeline

- **Proof it builds** - a minimal Compose app, Gradle 9.6 / AGP 8.7.3 / Kotlin 2.0.21,
  installed and launched on the S22 Ultra. De-risked the whole toolchain before real code.

---

*Next: the menu, auto-reconnect, a custom icon — then the WireGuard tunnel (together).*
