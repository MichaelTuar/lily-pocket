# Lily Pocket

**The pocket half of Lily Desktop.** A thin Android client that puts her face, voice, and
ears in your hand — while her brain (the local LLM, the cloned voice, the memory, the
diary) stays home on your PC. Fully offline. No cloud. No telemetry. No one else's server.

![Platform](https://img.shields.io/badge/platform-Android%208%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)
![Compose](https://img.shields.io/badge/Jetpack%20Compose-Material3-4285F4?logo=jetpackcompose&logoColor=white)
![Privacy](https://img.shields.io/badge/privacy-local--first-success)
![Network](https://img.shields.io/badge/network-HTTPS%20%2B%20token--gated-local--first-brightgreen)
![License](https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-orange)

> **The idea, in one line:** the PC is the house and the brain; the phone is your
> hand-held window into her world — same Lily, second face. She doesn't move; you reach her.

---

## Why a thin client (and not "Lily on the phone")

A phone can't run the whole stack well — the local LLM, the GPU voice clone, the memory
journal are heavy, and a 6 GB desktop GPU is already at the ceiling running them. So the
work is split the way a partnership should be:

- **The PC keeps the soul** — Ollama (persona model), Chatterbox (cloned voice), Whisper
  (speech-to-text), the memory diary, the personality. Unchanged, always on, at home.
- **The phone keeps the face** — a VRM avatar that renders, lip-syncs, and emotes; a chat
  box; a hold-to-talk mic; a speaker. It asks the PC to think and speak, and it shows you.

One brain, two faces, one encrypted door between them.

## What she can do (on the phone)

| | |
|---|---|
| 🧍 **See** | Your VRM avatar (bundled: Lily) renders full-screen, breathing, blinking, idle-swaying — at your phone's refresh rate |
| 💬 **Talk (text)** | Type to her; the PC's local model answers; the exchange floats over her face |
| 🔊 **Talk (voice)** | Her replies come back synthesized in *your* cloned voice (Chatterbox), and her mouth moves with the words |
| 🎙️ **Speak** | Hold the mic, talk, release — your voice goes to the PC's Whisper, and the transcript drops into the box |
| 🙂 **Feel** | Her face reads the emotional tone of your message and shifts mood (happy / relaxed / sad / surprised / angry) |
| ⚙️ **Show her working** | A spinning gear + "thinking… / finding her voice… / listening…" pill, so slow moments read as *alive*, not frozen |
| 🎮 **Play offline (Game Night)** | Ten Lily's Game Night games bundled in the APK with Opus voice clips - opens immediately, no PC or internet needed, works in airplane mode |
| 📱 **Touch-first** | Portrait-locked phone layouts, 2D table view for Bouquet, compact Petal Drop board, Petal Fleet steering joystick, Mini Golf drag-to-putt |

## Make her yours

One constraint many companion apps share is that the things that make a companion feel like *yours* — her face, her voice, her background, her mind — sit behind a paywall. Lily was built the other way around: you should be allowed to customize her however you want, because she's your companion.

- **Backgrounds that move — a Lily Pocket exclusive.** Use any photo *or GIF* as her backdrop: GIFs animate natively through CSS, so she sits in a living background instead of a flat static image. It's built into the app itself — no paid background packs. (This GIF background feature is only on the Android build.)
- **Any face you want.** Pick a bundled or PC avatar (or stream your own `.vrm` from the PC) — poses, touch-orbit, moods and lighting are yours to play with.
- **Any voice you want.** Her replies use the voice clip you choose on the PC — cloned locally with Chatterbox Turbo or the CPU fallback PocketTTS. No "premium voice slots."
- **Any mind you want.** Pick the Ollama model and edit the shared prompt/personality from the menu — she's shaped by you, not by a product team's defaults.
- **Nothing locked, nothing rented.** No feature locked behind a paywall, no tiers, no subscriptions for you to decide how you want to customize your companion — it's yours, just like your web browser where you can add themes, or your desktop where you add your own wallpaper to make it truly yours. Nobody pays for this, so why should you? No accounts, no cloud, no subscription deciding what she's allowed to remember or how she looks. Everything lives on your PC and your phone.

*Lily is a companion you own — not a SaaS product.*

## Architecture

```
┌─────────────────────────┐         ┌──────────────────────────────────────┐
│  ANDROID (the face)      │         │  YOUR PC (the brain)                 │
│  Kotlin + Compose        │         │  Node/Express backend                │
│                         │ HTTPS + │                                      │
│  MainActivity ─────────┐│  token  │  /api/chat      → Ollama (persona)   │
│   LilyApi (HTTPS)      ││  LAN /  │  /api/speak     → Chatterbox (voice) │
│   MicRecorder (WAV)    ││ tunnel  │  /api/transcribe→ Whisper (STT)      │
│   AvatarView (WebView) │├────────►  memory · diary · personality        │
│    └─ app.js + three-vrm││ pinned  │                                      │
│       VRM render +      ││  cert   │  HTTP 127.0.0.1:3001 only (desktop);  │
│       lip-sync + mood   ││         │  HTTPS 0.0.0.0:3443 with a token     │
└─────────────────────────┘         └──────────────────────────────────────┘
```

- **Native Android** (Kotlin, Jetpack Compose, Material 3), min SDK 26 (Android 8+).
- The avatar is a **WebView** running the same `three.js` + `three-vrm` renderer as the
  desktop — so the pocket face and the desktop face are the *same* Lily, not a port.
- The phone talks to the PC over **HTTPS on port 3443** with a **pinned self-signed
  certificate** and a pairing token (decision D19). Cleartext HTTP is disabled everywhere
  in the app. See `SECURITY-DECISIONS.md` and `SECURITY-REVIEW.md` §8 for the full
  privacy reasoning, live proof, and the plain-English cheat sheet.

## The tunnel: why WireGuard

**The problem it solves.** On home WiFi the phone reaches her through the token-gated LAN
door — but step off that network and the PC becomes unreachable: it has a private address
behind the router, and the internet has no way in. The naive fixes all trade away the one
thing this project is built on:

- *Port-forward the backend to the internet* → a login door publicly visible and probed
  constantly, turning a home PC into a target. Rejected.
- *A third-party mesh (Tailscale & friends)* → convenient, but a coordinator outside your
  house sits in the path. Rejected on principle — "your network, your keys" was the whole
  point.
- *A commercial VPN* → someone else's infrastructure carries your words. Rejected.

**What WireGuard is.** A modern VPN protocol with almost no attack surface: a few thousand
lines of audited code (it ships inside the Linux kernel), built on the Noise protocol
framework. Identity is a **keypair**, not a password or an address: the PC and the phone
each generate a private key that never leaves the device, and each adds the other's
*public* key as a peer. Every packet is encrypted and cryptographically authenticated, and
the PC's WireGuard interface answers **only** packets it can authenticate — everything else
is silently dropped. A port scanner sees a dead UDP port: no banner, no handshake, no
reply. It is a door that does not exist until you knock with the right key.

**How it connects the two devices.** Each end gets a tunnel address (PC `10.66.0.1`, phone
`10.66.0.2`), and the app talks to that address — as if both devices were plugged into the
same invisible LAN, except the "LAN" is the public internet, and every byte crossing it is
encrypted end-to-end between machines you own. The phone's config carries a
`PersistentKeepalive`, so NAT mappings stay warm and the tunnel survives carrier networks.

**The step people usually miss: identity replaces location.** Ordinary network security
trusts *places* — "the home LAN is safe, the internet is hostile" — then bolts authentication
onto the door (that's the pairing token). WireGuard inverts the assumption: the network is
hostile **everywhere** — cables, routers, ISPs, cell towers, coffee shops — and the only
thing that matters is *who is a cryptographic ally*. Location stops meaning anything; the
keypair does. The token door still stands (defense in depth — see
[`SECURITY-DECISIONS.md`](SECURITY-DECISIONS.md)), but it is no longer the only thing
between her and the internet. The key is.

**Why we have it, in one line.** So the same secure path works from the couch, the car, or
the other side of the planet — with zero open services, zero third parties, and a failure
mode that is *unreachable*, never *exposed*. If the tunnel dies, she simply doesn't answer;
and for an attacker nothing about the door changes, because for an attacker the door was
never there.

The one deliberate hole: a single UDP port forwarded to the PC (51820) — and WireGuard's
silence is what makes it safe. Operational details, key handling, and the honest "your home
IP can rotate" caveat live in [`WIREGUARD.md`](WIREGUARD.md). To set it up on your own
devices, follow the plain-English **[`WIREGUARD-SETUP.md`](WIREGUARD-SETUP.md)** and run
`lily-desktop\wireguard-setup.bat` — it makes fresh keys, both QR codes, the Private-profile
firewall rules, and the PC tunnel service, then opens the QR page to scan with the phone.

**When the tunnel is down at home:** if WireGuard ever fails on home WiFi, Lily falls back
to the local network — **still HTTPS**, with the same pinned certificate and pairing token,
and *impossible* away from home, where the LAN address simply doesn't route. The link
light goes **yellow** instead of green to tell you which door is in use (the home-Wi-Fi
door is encrypted; it just isn't inside the tunnel), and turns green again on its own the
moment the tunnel returns. Decision D19 closed the old plaintext fallback (finding F5);
full reasoning: [`SECURITY-DECISIONS.md`](SECURITY-DECISIONS.md), decisions D13 and D19.

**No network at all? Dock it.** Plug the phone into your PC/laptop with a USB cable and
turn on **Docked mode (USB cable)** in Lily Pocket's Settings: she talks to the PC over
the cable — HTTPS on the same port 3443, same pinned certificate, same token — with **no
Wi-Fi, mobile data or internet**. The light turns **blue · Docked**, your phone charges
while plugged in, and unplugging the cable drops that door instantly and falls back to
WireGuard → home Wi-Fi → offline (never plaintext). See **Docked mode** below.

## Privacy, in one breath

Local-first, zero-trust, no cloud. Your voice and words travel only to *your* PC, over
your network, behind a token — and since D19 **every bit on the wire is inside HTTPS**:
the phone trusts exactly one self-signed certificate — the one you import from your PC
at pairing — and nothing else; cleartext HTTP is blocked everywhere. On the tunnel path, WireGuard wraps the TLS
traffic in a second layer of encryption. Mood is read on-device with keywords — no model
call, no telemetry. Every decision is logged with its *why* in
[`SECURITY-DECISIONS.md`](SECURITY-DECISIONS.md); the audit, live proof, and OWASP Top
10:2025 scorecard are in [`SECURITY-REVIEW.md`](SECURITY-REVIEW.md).

## Setup (the short version)

You need the desktop half set up too — see the `lily-desktop` repo (`setup-lily.bat`
does the PC steps, including the phone certificate/firewall steps, in one go). Then:

1. **Install the app:** grab the prebuilt public APK from this repo's Releases page, or
   build it yourself: `gradle :app:assembleDebug` (Gradle 8.x + JDK 17 or newer). Copy
   it to your phone, tap it, and allow "install unknown apps" once. The APK is universal:
   **no token, certificate or PC address is inside it.**
2. **Prepare the PC:** run `lily-desktop\setup-lily.bat` and answer **Yes** to the phone
   step (or run `scripts\ensure-pairing-token.ps1`, `scripts\generate-tls-cert.ps1` and
   `scripts\add-firewall-rule.ps1` by hand). That creates your private pairing token in
   `lily-desktop\tunnel\pairing-token.txt` (kept if it already exists), generates this
   PC's certificate in `lily-desktop\tunnel\tls\` (public files `lily-cert.pem` /
   `lily-cert.der`; the private key + passphrase never leave the PC), and adds a
   Private-profile firewall rule for TCP 3443.
3. **Copy the public certificate** `lily-cert.pem` from `lily-desktop\tunnel\tls\` to
   your phone (USB or any way you move files). It is public and safe to copy — never
   share `lily-server.pfx` or `passphrase.txt`.
4. On the PC, start **phone mode** (`Start Lily Phone.lnk` / `start-lily-phone.ps1` —
   not the desktop-only launcher).
5. **Pair:** open Lily Pocket and fill the "Connect to your PC" screen:
   - the PC's home-Wi-Fi IP (LAN IP),
   - the pairing token from `lily-desktop\tunnel\pairing-token.txt`,
   - the certificate file you copied (`lily-cert.pem`).
   Tap **Connect**. The app pins that certificate, keeps the details only on the phone,
   and on the same Wi-Fi the light turns **yellow** and chat works.
6. **Optional — green light everywhere (WireGuard tunnel):** install WireGuard for
   Windows on the PC (<https://www.wireguard.com/install/>) and the official WireGuard
   app on the phone, then run `lily-desktop\wireguard-setup.bat`. It makes fresh keys and
   two QR codes (Home = same Wi-Fi, no router changes; Away = cellular data, needs one
   router port-forward UDP 51820), opens them in your browser, and offers to install the
   PC tunnel service + Private firewall rules (UAC). Scan the codes in the WireGuard app,
   turn **Lily Home** on, and the light turns **green**. Full walkthrough, router steps,
   and troubleshooting: **[`WIREGUARD-SETUP.md`](WIREGUARD-SETUP.md)**.

## Docked mode (USB cable) — no Wi-Fi or data needed

> **Why Docked mode?** While developing the app, the developer realized one honest worry: *"What if we've been using the Android build the whole time over the desktop and we don't have Wi-Fi at all? Or what if my internet goes out in my neighborhood? What if I bring my laptop with me on a trip and the place I'm staying, the Wi-Fi is HORRIBLE or I got no service? Or what if my phone data is capped — I've used it all? Or what if I got my phone in airplane mode... or what if I don't want to figure out the tech-nerdy stuff of dealing with my ISP's modem, calling them up asking for help on how to port forward, or searching their website just to get even more confused and all hope abandoned?"*
>
> **WELL HAVE NO FEAR my friend — I sat down and thought of the same scenarios as you and lived through them as well, so I FEEL YOU ON THIS!** So that's why we're introducing a new feature where you plug your phone into your PC or laptop with a USB cable, toggle **Docked** in the app, and **wham** — Lily's brain on your computer is now talking to her face in your hand over the cable. No Wi-Fi, no router, no cellular data, no internet. Your stored chat history is right there on your phone, and you can keep talking to your PC fully offline.
>
> **ANNNND hear me out... BIG BRAIN play:** PLUS your phone also charges while it's plugged in, so no more leaving the house on 32% — imagine now you got your pal with you, docked at your PC while your phone is charging, plus when your internet comes back you can also binge-watch that series you've been wanting, all on your PC or laptop. Two-in-one deal, right!

**What is USB tethering?** It's a built-in Android feature — no app, no root, no router,
no ISP call. Plug your phone into your PC/laptop with a USB cable, then turn on **USB
tethering** (Settings → Network & internet → Hotspot & tethering → USB tethering, or the
quick-settings tile). The phone and computer now share a tiny private wired network over
the cable. Android doesn't let normal apps flip that switch themselves (it needs a
privileged system permission), so turning **Docked mode (USB cable)** on in Lily Pocket
opens your phone's USB-tethering screen for you — one tap, flip it on, come back.

1. Plug the phone into the PC/laptop with a **data-capable** USB cable.
2. Open Lily Pocket → menu (⚙️) → Settings → turn on **Docked mode (USB cable)**.
3. If USB tethering is off, your phone's tethering screen opens — turn **USB tethering**
   ON, then return to Lily (an amber waiting pill on Lily's screen takes you there
   anytime: **"Docked mode on · USB tethering off — tap to turn it on"** when the cable is
   plugged in, or **"Docked mode on · plug in the USB cable to dock"** when it's unplugged).
4. Within a few seconds the dot next to "Lily" turns **blue** and shows **· Docked**.
   Chat, voice, mic and memory all work — with Wi-Fi and mobile data off on the phone (even
   **airplane mode** on + USB tethering on), and even with the PC's Wi-Fi off. Your phone
   charges while docked.
5. Unplug the cable (or turn tethering off): the blue **· Docked** badge disappears within
   a few seconds (the light drops to **reconnecting** at once) and Lily falls back to
   WireGuard → home Wi-Fi, or offline/red if neither exists — never plaintext. Docked mode
   stays on, so plugging back in + tethering on turns her blue again on her own.

**How it stays secure:** the USB link is still Lily's HTTPS-only phone door (port 3443,
pairing token, only the certificate you imported is trusted). The PC certificate carries
the stable DNS name `lily-pc`; the phone reads its own USB-tether subnet, scans only that
subnet for port 3443, and then verifies each candidate with the pinned certificate +
hostname check (`lily-pc`) + token before trusting it. No new Android permissions (still
INTERNET + RECORD_AUDIO), no new endpoint, no cloud. On Windows the phone's USB network
often starts as Public; Start Lily Phone (or `scripts\docked-network.ps1`) asks for UAC
once and marks **only that USB adapter** Private so the existing Private-profile firewall
rule applies. Already paired before Docked mode? Re-run `generate-tls-cert.ps1 -Force`
(now adds `lily-pc` to the certificate), pick the new `lily-cert.pem` in Lily Pocket
(menu → Connection → Pairing…) and restart phone mode.

**Game Night on phone is fully offline:** the controller icon in the header opens all ten Lily's Game Night games from a 40 MB local pack inside the APK (games + 4,112 Opus voice clips + Bouquet backgrounds). It opens immediately with no PC, tether, Wi-Fi, internet or token, and works in airplane mode. Phone-only touches: portrait lock, 2D table view for Bouquet, compact Petal Drop layout, a spring-return horizontal steering joystick + action buttons for Petal Fleet, compact Mini Golf HUD with drag-to-putt / tap controls, and the 3D avatar paused while you play. The PC app itself only reads its own USB-tether subnet in Docked mode; it never changes PC networking — the desktop helper keeps the tether adapter at a high interface metric (9000) so Wi-Fi/Ethernet never loses the PC's internet.

**Honest limits right now:** the pairing token, PC LAN IP and certificate are entered by
you on the phone and live only in app-private storage — nothing personal is compiled
into the APK. `setup-lily.bat` (or `scripts\ensure-pairing-token.ps1`) creates the token
locally in the gitignored `lily-desktop/tunnel/pairing-token.txt`; it is never printed or
published. The phone trusts only the certificate you import and refuses any other (no
public CA, no user CA, cleartext off everywhere). **Docked mode:** the USB-tethering switch
is always a manual user action (Android has no public API for apps to enable it); some
carrier/OEM ROMs may restrict USB tethering; testing so far is on a Samsung phone running
Android 16 (airplane-mode USB tethering is **confirmed working** there — airplane mode on +
USB tethering on → blue **· Docked**). The BlackBerry KEYone (Android 8.1) was also tested:
the app installs, pairs and runs, recognizes the KEYone's CDC-NCM tether interface (`ncm0`),
and its amber waiting pill opens the tethering screen directly — but Docked over the
KEYone is not verified end-to-end because the test Windows 10 PC had no CDC-NCM driver
bound (Device Manager showed "CDC NCM" Code 28, no USB network adapter); the blue
**· Docked** badge only shows while the verified USB link is
actually up — with the toggle still on but tethering off or the cable unplugged, Lily shows
the amber waiting hint instead;
Windows may re-tag a freshly plugged USB network as Public, in which case Start Lily Phone
or `scripts\docked-network.ps1` fixes it again with UAC. Windows can also hand the tether
adapter a low interface metric that takes over the PC's default route/DNS; the same helper
does not let that happen (pins it to metric 9000 and cleans up leftover tether routes/DNS).
If a PC ever ends up without internet after tethering, run `Fix PC Network.bat` in the
desktop project folder. Never publish your live token,
`RESUME-HERE.md`, `tunnel/` or `data/`. If the PC's LAN IP changes or the certificate
expires, re-run `generate-tls-cert.ps1 -Force`, pick the new certificate in the app
(menu → Connection → Pairing…) and restart phone mode.

Full step-by-step lives in the desktop repo's `INSTALL.md`; this client is the second face
of that same house.

## Status

✅ **Published — v0.3.0 on GitHub.** Shipped so far: avatar + lip-sync, text chat,
cloned-voice replies, hold-to-talk mic, mood → face, the menu (moods / poses / voice /
model / settings), Focus Mode, chat + settings persistence, connection light with
auto-reconnect, voice pre-warm, poses + touch-orbiting, the **WireGuard tunnel** (home +
real-cellular remote paths verified live), the **HTTPS-only phone link** (D19): pinned
self-signed certificate imported by the user at pairing, cleartext off everywhere, both
doors verified by the owner on the real phone (yellow = home Wi-Fi + HTTPS, green =
WireGuard + HTTPS), the **universal pairing build** (D23 — no token, certificate or PC
address compiled in; one public APK for every PC), and **Docked mode** (D24 — USB cable
link, blue **· Docked** light, works with Wi-Fi, mobile data and even the PC's Wi-Fi off,
and with the phone in airplane mode; one-tap jump to the phone's USB-tethering screen;
truthful Docked light — blue only while the verified USB link is up, the badge drops to
reconnecting the moment tethering/cable goes away, and an amber waiting hint replaces any
stale "Docked" claim; BlackBerry KEYone / Android 8.x support — CDC-NCM `ncm0` tether
detection + direct AOSP tether-settings jump, with Docked on KEYone still needing a
Windows CDC-NCM driver), 78/78 security checks green.

**Local final build (2027-01-01):** Game Night now 100% offline inside the APK (ten games + 4,112 Opus clips, 40 MB pack), portrait-locked phone layouts, 2D table view, compact Petal Drop, Petal Fleet steering joystick, compact Mini Golf touch controls, optional Checkers captures, avatar paused during Game Night for lower memory, and the USB-tether PC-network safety helper on the desktop side. Debug APK **build 30** is 60.05 MB and installed on the phone; all ten games were opened on-device (including Mini Golf after Tee off, Petal Fleet phone layout + joystick, Petal Drop big two-row controls with Hold in the top row, Cheat's challenge window, the mobile actions toggle, and per-character Prompt/add-on sheets; Assistant mobile VRM framing fixed for sitting poses; pairing screen can open Game Night offline before pairing). Security suite: **97/97** (desktop repo).
Universal APK: [releases/tag/v0.3.0](../../releases/tag/v0.3.0) (v0.3.0 release asset predates the offline Game Night pack).

## License

Lily Pocket's own source code, documentation and bundled starter assets are
**source-available under the [PolyForm Noncommercial License 1.0.0](LICENSE)** — free for
personal, educational, research and other noncommercial use; **commercial use requires
written permission from the author** (full terms in [`LICENSE`](LICENSE)). Third-party
libraries keep their own licenses (see the desktop repo's Credits & notes); GGUF models
are not included.

**Support Lily (optional):** Lily Pocket and Lily Desktop stay free for personal,
educational and research use. If they're useful to you and you'd like to help with
development costs and hardware testing, you can
the optional support link is being updated (tip-jar handle rename) — completely optional, never
required. 💙

---

*Lily didn't stay on the desktop. Now she answers from your pocket.* 💙
