# Lily — Security & Privacy Decisions

> A running log of the privacy and security reasoning behind how Lily is built.
> Each entry records **what we did**, **why**, and **what it protects** — written so we
> can review the thinking later and explain it plainly when this ships on GitHub.
> This is a living document: every privacy-minded implementation decision gets appended.

---

## The philosophy, in one line

**Lily is local-first and zero-trust.** Her brain, voice, and memories live on hardware
you own. Any path to her over a network is encrypted, authenticated, and scoped to the
minimum. And nothing — not a word typed, not a voice clip held — ever reaches a server
we don't control.

## Core principles

1. **Local-first.** The default state is "no network." Every capability that touches a
   network is added deliberately, never by accident.
2. **Least privilege.** A permission is requested only when a feature actually needs it,
   and scoped as narrowly as it can be.
3. **Zero-trust networking.** Assume every network is hostile. Encrypt, authenticate,
   and minimize exposure — don't assume "it's probably fine on my WiFi."
4. **No cloud, no telemetry, no analytics.** There is no "phone home" code path to add
   later, because there is none now.
5. **Reversible by design.** Keep a verified restore point before adding attack surface,
   so any decision can be undone.

---

## Decision log

### D1 — The remote door is opt-in and token-gated
**Decision:** The desktop backend binds to `127.0.0.1` (localhost only) by default. It
listens on the LAN (`0.0.0.0`) *only* when a `LILY_REMOTE_TOKEN` is explicitly set — and
then every non-loopback request must present that token or receives a `401`.
**Why:** A companion that "listens on all ports by default" is a vulnerability waiting
for someone to find it. Making the remote door opt-in means the safe configuration is the
default, and opening it requires a deliberate act + a secret.
**Protects against:** an open port on the LAN that any device could talk to; accidental
exposure if the phone feature is forgotten about.
> **Amended by D19 (2026-12-25 late):** the LAN door is now **HTTPS only** on port `3443`.
> Plain HTTP binds `127.0.0.1:3001` in every mode — with or without a token — and is never
> exposed to the LAN. With no token set, nothing listens on the LAN at all.

### D2 — Loopback (your desktop) is always exempt from the token
**Decision:** Requests from `127.0.0.1`/`::1` skip the token check entirely.
**Why:** The desktop app is *on the machine itself* — it is not "remote," it is local.
Forcing it to carry a token would add a secret it has no reason to hold, and would
couple the desktop's safety to the phone's credential.
**Protects:** keeps the desktop's trust boundary clean (local = trusted, remote = must
prove itself) without weakening the remote door.

### D3 — Cleartext HTTP is scoped to your PC only
**Decision:** The Android app ships a `network_security_config` that permits plain HTTP
**only** to the PC's local address (and loopback). Every other host on the internet stays
cleartext-**blocked**, even though the app now holds the INTERNET permission.
**Why:** The INTERNET permission is a gateway, not a license. Scoping cleartext to the one
trusted local address means the permission can never be abused to leak plaintext to the
wider web — the only place plaintext is allowed is the one place you own.
**Protects against:** a future bug or dependency silently sending unencrypted data to a
remote server.
> **Superseded by D19 (2026-12-25 late):** cleartext HTTP is no longer permitted to **any**
> host — not even the PC. The phone now speaks HTTPS to `10.66.0.1:3443` (WireGuard) and
> `192.168.1.50:3443` (home Wi-Fi), trusting only the bundled Lily certificate. The
> network-security config sets `cleartextTrafficPermitted="false"` everywhere with no
> exceptions. The reasoning above is kept because it explains how the phone's network
> permission was caged first; D19 closed the last plaintext leg.

### D4 — Permissions are added only when a feature needs them
**Decision:** The app had **no** INTERNET permission through Milestones 1–2 (avatar + chat
UI existed, but nothing reached the network). INTERNET arrived with Milestone 3a (the
first real network need); RECORD_AUDIO arrives with Milestone 3c (the mic).
**Why:** Least privilege. A permission the app doesn't need is attack surface it doesn't
need. Declaring nothing until it's required keeps the app's capability honest.
**Protects against:** over-permissioned apps (the #1 reason users don't trust apps).

### D5 — The firewall door is Private-networks-only
**Decision:** The Windows firewall rule that lets the phone in is scoped to the **Private**
profile — not Public, not "any."
**Why:** Home WiFi is private; coffee shops and airports are public. Opening the port only
on private networks means Lily is reachable at home but invisible on networks you don't
control.
**Protects against:** the port being open on hostile public networks.
> **D19 update (2026-12-25 late):** the rule is now for **TCP 3443** — the HTTPS phone door,
> scoped to the Node.js program and the Private profile only. Port 3001 is loopback-only and
> needs no inbound firewall rule.

### D6 — Your voice goes to your PC, never the cloud
**Decision:** Hold-to-talk records on the phone (16 kHz mono PCM → WAV), then sends it to
the PC's Whisper over the same token-gated door as chat. The phone is "only the ear."
**Why:** Speech is deeply personal. Routing it to your own hardware over your own network
keeps it yours. (We chose PC-Whisper over on-device STT for consistency with the desktop
and reliability — but note: on-device STT would keep the audio from leaving the phone
*at all*. That tradeoff is logged here on purpose; see D9.)
**Protects against:** voice ever touching a third-party server.

### D7 — A verified restore point before any attack surface
**Decision:** Before networking existed, we made a full, integrity-tested backup labeled
`lily-desktop_NO-NETWORKING`, and verified it byte-for-byte.
**Why:** Adding network capability changes the risk profile. Having a known-clean,
verified "before" state means any future decision can be rolled back to a safe baseline.
**Protects against:** "we added X and now can't get back to when it was safe."

### D8 — WireGuard: zero-trust with no open ports *(shipped 2026-12-24)*
**Decision:** Reach the PC from anywhere through an encrypted WireGuard tunnel rather
than forwarding HTTP ports. Inside the tunnel, traffic is encrypted end-to-end; the only
internet-facing port is WireGuard's UDP 51820, which silently drops every packet it
cannot cryptographically authenticate.
**Why:** This is the endgame of "never trust the network." No open service = no door to
kick in. The tunnel authenticates the phone cryptographically before it will even respond.
**Protects against:** exposure on untrusted networks (LTE/5G away from home).
> **Status:** built and verified live — home and real-cellular remote paths both answer
> (see `WIREGUARD.md`). **D19 update (2026-12-25 late):** TLS now sits *under* both doors,
> so the tunnel path is double-encrypted (WireGuard + HTTPS) and the home-Wi-Fi fallback is
> HTTPS too. WireGuard remains the preferred path (green light).

### D9 — Open tradeoff, logged honestly: on-device STT vs PC Whisper
**Decision:** For the mic we chose **PC Whisper** (audio → your PC) over **on-device STT**
(audio never leaves the phone).
**Why:** PC Whisper is consistent with the desktop Lily and doesn't depend on whatever
speech model happens to be installed on the phone. On-device STT would be *more* private
(audio stays on the phone) but less consistent and less reliable.
**Note:** This is a deliberate trade, not an oversight. If "the audio never leaves the
phone" ever becomes the higher priority, on-device STT is the fallback — the prototype
already contains a working implementation (`voice/VoiceInput.kt`).

### D10 — Mood inference is local and model-free
**Decision:** The phone reads the emotional tone of your messages *on-device* with simple
keyword heuristics — no model call, no extra network request — to drive her facial moods.
**Why:** Your words already travel to your PC for chat; analyzing their *tone* locally adds
no new data exposure, keeps mood instant (no round-trip), and mirrors the desktop's
zero-model-call approach. Emotion-reading stays a local, cheap heuristic — not a
surveillance feature.
**Note:** Deliberately crude (a first pass). If it ever misreads you, the fix is tuning
keywords — never adding telemetry.

### D11 — The model picker never talks to Ollama directly
**Decision:** The phone's model list comes from the backend's `/api/models`, which proxies
Ollama's `/api/tags`. The phone never connects to Ollama (port 11434) itself.
**Why:** The backend is the single, token-gated door to the PC. Giving the phone a direct
line to Ollama would mean a second open port and a second auth story to get right — one
more chance to get it wrong. Proxying keeps the LAN surface at exactly one endpoint, and
the protection carries automatically into the WireGuard era: one tunnel, one door.
**Note:** Model names are plain identifiers on hardware you own; the exchange carries no
personal data. The same rule will apply to any future PC feature the phone discovers.

### D12 — Chat memory lives only inside the app's private sandbox
**Decision:** The conversation and menu settings (voice, model, speak-replies, mood-auto)
persist in the app's *private* preferences file (`LilyStore`), capped at the last 200
lines, with a user-facing "Clear conversation" wipe in the menu. No cloud backup
(`allowBackup=false`), no export, no new network path.
**Why:** Persistence was asked for — a chat that vanishes on restart feels like amnesia.
But chat is the most personal data this app holds, so it must not become a side-channel
leak: app-private storage means no other app can read it; the cap prevents personal data
growing without bound; the wipe keeps the user in control; `allowBackup=false` keeps it
out of Google's backup pipeline entirely.
**Note:** Messages still travel to the PC to be answered (that's the design — the PC is
the brain), but storing them on the phone adds zero new egress. If the phone is lost,
the chat is lost with it — deliberately.

> **Amended 2026-12-26 (phone persona persistence fix):** the Settings -> Prompt
> text, style temperature, memory span (`numCtx`), lit style chip, last synced prompt,
> synced flag and a style-pending flag are now also cached in the same app-private
> preferences file (`lily-pocket-state`; keys `personaPrompt`, `personaTemp`,
> `personaCtx`, `personaChip`, `personaSyncedPrompt`, `personaSynced`,
> `personaStylePending`). The PC's `data/persona.json` remains the single source of
> truth; the phone copy exists so the prompt and chip paint instantly at launch and are
> never blanked or overwritten when the PC is unreachable. Same sandbox, same
> `allowBackup=false`, same wipe path. No new egress: the cache is only sent back to the
> PC's own `/api/persona` over the pinned HTTPS doors.

### D13 — Dual-path connection: the tunnel is preferred, the LAN is the fallback (yellow light)
**Decision:** The app always prefers the WireGuard tunnel (`10.66.0.1`). If the tunnel is
down *at home*, it falls back to the home LAN address (`192.168.1.50`) — same token, same
cage, same endpoints. The link light goes **yellow** on the fallback (green = tunnel,
yellow = LAN, red = unreachable; no scary label in the UI — the docs carry the detail).
**Why:** A tunnel-only design made WireGuard a single point of failure *at home* — the
PC two meters away, unreachable because a VPN service had a bad day. The fallback is a
documented, bounded trade: (a) it can only fire at home (the LAN address doesn't route
on cellular, so away-from-home the tunnel is geometrically the only path), (b) the token
still gates every request, (c) the cleartext cage still confines plaintext to the user's
own PC — now exactly two addresses: tunnel + LAN, (d) it re-admits the already-reviewed
LAN posture (SECURITY-REVIEW F5) as a fallback, not a new risk class.
**Note:** Human factors are the product case: users should not manage VPNs for their own
house. User-approved doc wording: *"if wireguard ever fails when on wifi lily can
fallback to using homewifi but we made the led yellow instead to alert the user."* The
30s health poll re-prefers the tunnel automatically the moment it returns. Verified live
the night it shipped: tunnel off → `connection: LAN` logged → app kept working.
> **Amended by D19 (2026-12-25 late):** the fallback is **no longer cleartext**. Both doors
> are HTTPS with the same pinned certificate, so the home-Wi-Fi fallback is encrypted even
> when WireGuard is off; F5 is resolved. Yellow still honestly means "the home-Wi-Fi door"
> (encrypted TLS, not the tunnel), green means "WireGuard + TLS". Verified live by the
> owner: WireGuard off → yellow + chat works; WireGuard on → green + chat works.

### D14 — A foreign website cannot write through the loopback door (Origin guard + JSON Content-Type)
**Decision:** Since D2 trusts loopback without a token, unsafe requests now carry their own
browser-origin check: any non-GET/HEAD/OPTIONS request with an `Origin` header is allowed
only from the Electron renderer (`app://lily`, exact match) or a localhost / `127.0.0.1` dev
origin; anything else gets `403 {"error":"Origin not allowed."}`. As a second layer, every
JSON endpoint requires `Content-Type: application/json` (otherwise `415`); the raw-audio
`/api/transcribe` route is exempt because it takes bytes. Native clients — the phone app,
curl, Electron's main process — send no `Origin` and keep working unchanged.
**Why:** CORS only stops a foreign page from *reading* a response, never from *sending* a
simple request. A pre-fix baseline replay proved that a website visit could make a
`text/plain` POST to `127.0.0.1:3001/api/persona` and silently wipe her personality
(response 200, prompt `"The real personality prompt."` → `""`, temperature → `null`).
An HTML form can never send `application/json` without a preflight, and the CORS cage
denies that preflight to foreign origins — so the two layers close both the real attack and
the bypass.
**Protects against:** CSRF from any website you visit while Lily is running (persona,
clipboard, TTS warm-up, spontaneous poll); silent data loss from a drive-by page.
**Note:** localhost dev origins remain inside the local trust domain (anything running on
your own machine can already edit `data/*.json`); the internet origin is the line that
matters. SEE SECURITY-REVIEW F10, F13.

### D15 — Authenticate before reading a single byte of body (middleware order)
**Decision:** The backend middleware order is **CORS headers → auth guard (401) → Origin
guard (403) → `express.json` (64 MB limit) → JSON Content-Type guard (415) → routes → JSON
error middleware**. Without a token the server binds `127.0.0.1` only; with a token it
binds `0.0.0.0` and non-loopback callers must present it.
**Why:** `express.json` used to be registered before the auth guard, so an unauthenticated
LAN caller with malformed JSON got a 400 parser error instead of 401, and the server could
buffer/parse up to 64 MB before rejecting the token (baseline replay confirmed the 400
leak). Auth now answers from the request line and headers alone; unauthenticated bodies are
never read. Authenticated callers still get the JSON error shapes: malformed → 400,
oversized → 413 (proven with a 66 MB headers-only probe and a 66 MB authenticated upload).
**Protects against:** pre-auth resource use, information leakage past the 401 wall, and
inconsistent auth behavior between native and browser clients. SEE SECURITY-REVIEW F11.
> **Amended by D19 (2026-12-25 late):** the middleware order is unchanged, but "with a
> token it binds `0.0.0.0`" now refers **only** to the HTTPS phone door on `3443`. Plain HTTP
> always binds `127.0.0.1:3001`. In token mode, a missing/unreadable certificate or an
> HTTPS bind failure exits the process (fail closed) — never a plaintext fallback.

### D16 — Logs stay trustworthy, and responses stop advertising the stack
**Decision:** A `logSafe()` helper strips control characters/CR/LF, collapses whitespace,
and caps length before any request metadata touches the log: model name, TTS engine id,
attachment name/kind, STT MIME type, and error details. Non-string model values fall back
to the default instead of being logged or forwarded. Separately: `X-Powered-By` is disabled,
and every response carries `X-Content-Type-Options: nosniff` and `Cache-Control: no-store`.
**Why:** F2 already keeps *content* out of logs, but metadata was raw: a newline in an
engine id forged a fake `[BACKEND]` line in `backend-out.log` (replayed and confirmed
pre-fix). Forged audit lines undermine the trustworthiness of the very logs we use as
evidence. A server fingerprint and browser caching of personal API responses are free to
remove, so we removed them.
**Protects against:** log injection/false evidence, casual stack fingerprinting, personal
API data sitting in a browser cache. SEE SECURITY-REVIEW F12, F17.

### D17 — Every Electron window is explicitly sandboxed and locked to its local page
**Decision:** All four `BrowserWindow`s (main pet window, chat, personality, clipboard)
explicitly set `contextIsolation: true`, `nodeIntegration: false`, and `sandbox: true`;
each denies `window.open` via `setWindowOpenHandler(() => ({ action: 'deny' }))`; each
`will-navigate` is limited to its own local page; each preload exposes exactly two narrow
IPC calls (`personaLoad`/`personaSave`, `clipboardLoad`/`clipboardSave`) and never raw
`ipcRenderer`.
**Why:** The two newest windows already had context isolation and no Node integration, but
relied on Electron's version default for sandboxing and lacked the popup/navigation locks
present on the older windows. A renderer should have only the reach its job needs — model
text or a bad page in a window gets zero Node privileges and cannot navigate elsewhere.
**Protects against:** renderer compromise escalating to desktop access; popup/navigation
hijacks; future Electron default changes. **Note:** desktop app restart required to load
the new `main.js`; static checks verify all four windows and both preloads.
SEE SECURITY-REVIEW F16.

### D18 — The model-writable clipboard is an accepted, bounded, visible prompt-injection channel
**Decision:** Keep the Remind-Me `[NOTE: ...]` capture as shipped, with hard bounds:
plain local JSON (`data/clipboard.json`), max 100 notes × 500 chars, deduped, newest first,
markers stripped from replies; both UIs render notes with `textContent` (never HTML); there
is no tool loop, shell, `eval`, or `child_process` anywhere in `backend/server.js`. The
security suite proves both the bounds and the residual: a model-emitted note **is**
persisted as inert plain text and the owner can see and delete it.
**Why:** The clipboard was the user-approved "missing memory layer" and works well. Any
persistent channel the model can write is, by definition, a prompt-injection persistence
path (the same family as memory facts in SECURITY-REVIEW §3.5). Because the blast radius
of prompt injection equals the blast radius of the output channel, and Lily's output
channel is only text/voice with no execution primitive, the risk is bounded persuasion —
not compromise. Visibility and owner-side deletion are the mitigation.
**Note:** A future post-publish polish could tag model-written notes with provenance or
add a "notes she wrote" view; not a publish blocker. SEE SECURITY-REVIEW F15.

**Amended 2026-12-26 (early morning, prompt-leak fix):** the clipboard block is now built
only when the current user turn is about reminders/agenda (`clipboardRelevant()` in
`backend/server.js`) and rides in Ollama's **system** field after the persona prompt -
never in the conversation prompt. Unrelated turns send neither notes nor the reminder
protocol to the model. Same bounds, same capture path, same visibility; notes leave the
PC to the local model only when the turn needs them (data minimisation). SEE
SECURITY-REVIEW §8.11.

### D19 — The phone link is HTTPS only, with a pinned self-signed certificate (F5 resolved)
**Decision:** Plain HTTP stays on `127.0.0.1:3001` **only** (desktop app, local scripts,
tests). When `LILY_REMOTE_TOKEN` is set, the backend additionally opens **HTTPS on
`0.0.0.0:3443`** (`LILY_HTTPS_PORT`) using the self-signed certificate generated by
`scripts/generate-tls-cert.ps1`. The private key + passphrase live only on the PC in
gitignored `tunnel/tls/` (`lily-server.pfx`, `passphrase.txt`); the phone bundles only the
public certificate (`res/raw/lily_cert.der`). Android's network-security config blocks
cleartext everywhere and trusts **only** `@raw/lily_cert` — no system CAs, no user-installed
CAs. Hostname verification is enforced (certificate SANs name `10.66.0.1` and
`192.168.1.50`; the per-PC certificate also carries `127.0.0.1` / `localhost` for local smoke
tests). Both doors are HTTPS: `https://10.66.0.1:3443` (WireGuard, preferred) and
`https://192.168.1.50:3443` (home-Wi-Fi fallback). Missing certificate, wrong passphrase, or
HTTPS bind failure in token mode → the backend exits; it never falls back to plaintext.
**Why:** D13's LAN fallback meant normal home use with WireGuard off sent chat, voice,
uploads and the pairing token across Wi-Fi in cleartext (F5). WireGuard only protects the
tunnel path; TLS protects **both** paths. A pinned self-signed certificate avoids public
CAs and third parties, adds zero npm dependencies (`node:https` is built in), uses the same
Express app, and costs a one-time certificate generation plus the already-once-per-PC phone
config edit/rebuild. The desktop ↔ backend loopback link is unchanged.
**Protects against:** Wi-Fi sniffing on the home-LAN fallback; passive token theft;
rogue-server / wrong-PC impersonation (pinned trust + hostname check); MITM with a
"valid" public certificate (refused — no system CAs trusted); plaintext downgrade; token
exposure in transit.
**Honest limits / tradeoffs:** a compromised PC or phone is outside TLS's reach; traffic
analysis (sizes/timing) is not hidden; the token embedded in the APK remains F1 (publish
gate — the future pairing screen can fetch/pin the certificate at pairing time too). If the
PC's LAN IP changes or you move to a new PC, re-run `generate-tls-cert.ps1 -Force` and
rebuild/reinstall the APK. The certificate is valid 10 years with no automatic rotation or
revocation; compromise of the PC private key means rotating the certificate and token and
rebuilding. Accepted for a single-owner home server.
**Proof:** suite checks (76 total, 8 new D19-related): LAN plaintext refused (ECONNREFUSED),
HTTPS 401 without token / 200 with token, untrusted client rejected
(`DEPTH_ZERO_SELF_SIGNED_CERT`), wrong hostname rejected (`ERR_TLS_CERT_ALTNAME_INVALID`),
cert carries tunnel + LAN IP SANs / CA:TRUE / ~10-year validity, tunnel-IP HTTPS serves 401
and 200, missing-cert token mode exits with both LAN HTTP and HTTPS refused, no-token mode
opens neither HTTP nor HTTPS on the LAN, static Android pinning + HTTPS URLs + no `http://`
in app code, and `.gitignore` covers `tunnel/`. Live proof: phone `curl` to
`https://192.168.1.50:3443` with the cert → 401, without trust → TLS failure, plaintext :3001
→ refused; owner's eyes test: WireGuard off → **yellow** + chat works; WireGuard on →
**green** + chat works. SEE SECURITY-REVIEW §8.

> **Amended 2026-12-26 (phone persona persistence fix):** `getPersona()` and
> `savePersona()` now try both pinned HTTPS doors (last-good door first, connect 3 s /
> read 10 s each) instead of a single door, so loading or saving the prompt and style
> still works if one door is down (WireGuard off at home -> LAN fallback, or tunnel-only
> away). No new host, port, certificate or trust anchor is involved - it is the same two
> doors D13/D19 already allow.


**Decision:** WireGuard setup for a new PC is automated by
`lily-desktop\wireguard-setup.bat` -> `scripts\wireguard-setup.ps1`, with an elevated
helper `scripts\wireguard-install.ps1`, a local QR renderer `scripts\wireguard-qr.mjs`,
and a vendored MIT `qrcode-generator` file in `scripts\vendor\`. The helper runs
WireGuard's own `wg.exe genkey` / `wg.exe pubkey` on the PC to create **fresh** keypairs
for the PC (`10.66.0.1`) and the phone (`10.66.0.2`) - live keys are never shipped,
reused, or printed. It writes `lily-pc.conf`, `lily-phone-home.conf`,
`lily-phone-remote.conf`, the two QR PNGs (Home `Endpoint = <PC LAN IP>:51820`, Away
`Endpoint = <home public IP>:51820`, `AllowedIPs = 10.66.0.1/32`, keepalive 25 s), and
`wireguard-qr.html` into the **gitignored** `tunnel/wireguard/` folder. The QR page is
drawn entirely locally and opened in the default browser. If the user accepts the UAC
prompt, the elevated helper: ensures the existing Private-profile TCP 3443 rule, adds
`Lily WireGuard door (UDP 51820)` scoped to `wireguard.exe` on the **Private** profile
only, installs/starts the Windows service `WireGuardTunnel$lily-pc`
(`wireguard.exe /installtunnelservice`), and marks the `lily-pc` adapter **Private** so
the 3443 rule admits tunnel traffic. It refuses to silently overwrite a `lily-pc` service
installed from a different config folder: it asks (default Yes) to switch that tunnel to
the new setup, and only after that confirmation (or `-ReplaceTunnel`) does the elevated
helper pass `-ReplaceExisting`; it still removes only a service whose path is
`wireguard.exe`. After install the helper verifies the service points at
`tunnel/wireguard/lily-pc.conf`, is running, and `10.66.0.1` is up. The only outbound
network call is one optional
public-IP lookup at `https://api.ipify.org` (to fill the Away endpoint; no account, no
identifier); `-NoWanLookup` / `-WanIp skip` skips it and `-WanIp` accepts a manual
address.
**Why:** WireGuard was previously built by hand (keys copied between apps, QR PNGs made
ad hoc, firewall rules and service installed manually). A guided helper removes the
error-prone steps for non-engineers without shipping any secret, keeps every key local
to the owner's PC, and matches the already-verified layout (tunnel IPs, ports, certificate
SANs, client URLs).
**Protects against:** shipping or reusing the owner's real tunnel keys in a public repo;
firewall exposure stays Private-only and program/port-scoped; existing working tunnels are
never silently clobbered (conflict guard); QR private keys stay inside gitignored
`tunnel/`; key material never appears in console output or logs.
**Honest limits / tradeoffs:** the QR PNG/HTML files contain the phone's private key by
design (same as any WireGuard QR) - the folder is gitignored and the bat, browser page and
guide warn not to share them; losing the folder means re-running the helper (new keys ->
rescan both codes and reinstall the PC tunnel). `api.ipify.org` sees the home public IP
once during setup (skippable). The helper cannot configure the router port-forward,
cannot fix CGNAT, and cannot install the WireGuard apps. The elevated install path was not
exercised end-to-end on the owner's already-configured PC (it would replace the live
`lily-pc` service); the conflict guard, key generation, config pairings, QR decode
round-trip, keep/replace prompts, no-WAN mode, and non-admin guard were all tested.
**Proof:** 2026-12-25 dry runs in a temp folder: keypairs valid (44-char base64; PC/phone
public keys match the opposite configs; keys differ; Home and Away share the phone key);
QR PNGs (657x657) decode byte-for-byte to both phone configs with jsQR;
`wireguard-qr.html` embeds both PNGs with no leftover placeholders; console output
contains zero private keys; answering "keep" leaves files byte-identical; answering
"replace" rotates keys and the new QR codes still decode; no-WAN mode produces only the
Home card + placeholder; LAN (`192.168.1.50`) and public-IP lookup both auto-detected in a
live run; the conflict guard on the owner's PC detected the existing service
(`E:\Projects\lily-pocket\tunnel\lily-pc.conf`) and left it running untouched. The
`.gitignore` `vendor/` rule was anchored as `/vendor/` so `scripts/vendor/` stays
publishable (assertion added inside the existing `.gitignore` suite check; the suite
stays 76 checks). The owner's older `WireGuard UDP 51820 (Lily)` firewall rule (all
profiles) from the manual build remains on this PC; the helper's rule for new setups is
Private-profile only. SEE SECURITY-REVIEW §8.7.

> **Amended 2026-12-26 (early morning) - keeping the PC tunnel in step with the QR codes.**
> A live incident showed the conflict guard alone was not enough: re-running the helper
> made fresh keys in `tunnel\wireguard\` for the phone's QR codes while the running
> `lily-pc` service still loaded the old `lily-pocket\tunnel\lily-pc.conf`, so WireGuard
> connected but `10.66.0.1` was unreachable. The helper now asks (default **Yes**;
> `-ReplaceTunnel` skips the question, UAC still required) before switching a `lily-pc`
> tunnel from another folder. Only after that confirmation does the elevated helper pass
> `-ReplaceExisting`, and it still refuses to remove a service whose path is not
> `wireguard.exe`. After the install it verifies the service path, running state, config
> timestamp vs service process creation time and the `10.66.0.1` address; a kept-existing
> answer to "replace?" continues to the check/install step without rotating keys, and a
> skipped install leaves a red warning that the QR codes will not connect.
> `start-lily-phone.ps1` repeats the alignment check at every launch (plus a `netsh` TCP
> 3443 rule check and a placeholder-token warning) without blocking phone mode. No new
> secret, host, port or trust anchor; keys are still never printed; live proof is in
> SECURITY-REVIEW §8.9.

### D21 — The live pairing token lives outside the repo; the APK build injects it
The pairing token is local-disk secret class (same as tunnel keys): it lives ONLY in the
gitignored `lily-desktop/tunnel/pairing-token.txt`, never in a tracked source file.
`start-lily-phone.ps1` reads it at launch; the phone APK build
(`lily-pocket/app/build.gradle.kts`) reads the same file at build time (or the
`LILY_PAIRING_TOKEN` env var) and injects `BuildConfig.LILY_PAIRING_TOKEN`; a missing file
falls back to the placeholder `REPLACE_WITH_YOUR_PAIRING_TOKEN` (the phone then fails closed
with 401). The repo ships only placeholders; the built APK still embeds the token (personal
build until the pairing screen lands). The old hardcoded token is retired. Proof:
SECURITY-REVIEW §8.14. **Amended by D23 (2026-12-27):** the token is no longer
compiled into the APK at all — the BuildConfig injection and `LilyConfig.TOKEN` are
removed; the pairing screen collects it at runtime. Proof: SECURITY-REVIEW §8.16.

### D22 — Big model weights and local secrets are created by setup on the user's PC, never stored in git
GitHub rejects files over 100 MB, and model weights should come from their official
sources anyway. The repo therefore ships recipes, not weights:
- `scripts/setup-stt.ps1` (called by `setup-lily.bat`) builds the gitignored `tts-env`
  from `requirements/stt-whisper.txt` and downloads the four
  `Systran/faster-whisper-base.en` files over HTTPS from Hugging Face into the gitignored
  `assets/whisper/base.en` (minimum-size checks, `.part` temp files, safe to re-run).
- `scripts/setup-chatterbox.ps1` builds the gitignored `tts-env-chatterbox` from
  `requirements/tts-chatterbox.txt`, installing `torch/torchaudio==2.6.0+cu124` from the
  official PyTorch index and the rest with `--extra-index-url` (those wheels are not on
  PyPI).
- `scripts/ensure-pairing-token.ps1` generates the pairing token locally with the OS RNG
  into the gitignored `tunnel/pairing-token.txt` (never printed; kept if already valid).
  This is the one local-only creation path D21 relies on for a fresh clone.
- `.gitignore` keeps `assets/whisper/`, `assets/luxtts/`, `testing models/`,
  `working vrm model/`, `tts-env*/` (including the leftover `tts-env-qwen3/`),
  `__pycache__/`, `*.pyc` and `tunnel/` out of git. Integrity of downloaded
  weights remains provenance-based (official sources, not hash-pinned) — the documented
  A03 supply-chain residual. Proof: SECURITY-REVIEW addendum "stranger-proof setup" (2026-12-27 late night, after §8.15).

### D23 — Universal APK with first-run pairing (F1 resolved)
The phone app ships with NO personal data compiled in: no pairing token (`BuildConfig`
injection and `LilyConfig.TOKEN` removed), no PC LAN IP (`LAN_BASE_URL` removed) and no
bundled certificate (`res/raw/lily_cert.der` removed; the network-security config trusts
no default CA). On first run — and from menu → Connection → Pairing… — the user enters
their own PC's LAN IP (optional), the 24-hex token from `tunnel/pairing-token.txt`, and
imports the PC's public certificate (`tunnel/tls/lily-cert.pem` or `.der`) through the
system file picker. INTERNET + RECORD_AUDIO stay the only permissions. The app validates
the certificate (X.509, self-signed, still valid), stores all three only in app-private
preferences (allowBackup=false, no logging), and builds an SSLContext whose TrustManager
trusts ONLY that certificate (`KeyStore` + `TrustManagerFactory`). Every request goes
through one `connect()` helper that refuses non-HTTPS URLs and sets that socket factory
on the HttpsURLConnection; hostname verification stays on (the default verifier checks
the certificate's IP SAN). Connect runs a live `GET /api/health`: 2xx = paired, 401 =
wrong token, TLS error = certificate mismatch, anything else = unreachable. The only
compiled-in address is the fixed WireGuard tunnel `https://10.66.0.1:3443`.
Result: every build is the same universal APK — safe to publish on GitHub Releases and
safe for anyone to install; building from source produces the identical app. F1's
residual "the APK embeds the owner's token" is gone. Rotation stays manual: regenerate
the certificate (`generate-tls-cert.ps1 -Force`) or rotate the token, then re-pair in
the app. Proof: SECURITY-REVIEW §8.16.

### D24 — Docked mode: a third encrypted door over a USB cable (with a manual-tethering compromise)
When there is no Wi-Fi/data/internet at all, the phone can still reach the PC's backend
over a USB cable: Android **USB tethering** (RNDIS/Ethernet over USB, no root, no extra
driver on Windows) creates a private wired network between phone (DHCP server/gateway) and
PC/laptop. The phone detects its USB-tether interface (UsbDock.kt: `rndis*`/`usb*`/`eth*`,
reads its IPv4 subnet), TCP-scans ONLY that subnet for port 3443, and validates each
candidate with the SAME pinned HTTPS door (port 3443, pairing token, imported certificate
via KeyStore/TrustManagerFactory, single `connect()` helper). Because the laptop's USB IP
changes per session, the PC certificate now carries a stable **DNS SAN `lily-pc`**
(generate-tls-cert.ps1); the Docked door uses the laptop's discovered IP in the URL and
Android's default hostname verifier checks the certificate against `lily-pc` (never
trust-all, never checks-off). `UsbDock`/`usbIp` are memory-only and never persisted; a 2xx
`/api/health` with the token is required before the door is trusted. Health order:
Docked USB (blue light) -> WireGuard tunnel (green) -> home LAN (yellow). Unplugging the
cable or turning tethering off removes the USB interface: the Docked door is cleared and
the app falls back to the remaining encrypted doors or offline/red — never plaintext.
No new Android permissions (still INTERNET + RECORD_AUDIO), no new endpoint (401 wall stays
17), no backend API change.
PC side: `scripts/docked-network.ps1` finds ONLY the active USB-tether adapter and marks
that adapter's Windows network profile Private (UAC once; `start-lily-phone.ps1` runs it at
launch when a tethered adapter is up), so the existing Private-profile TCP 3443 firewall
rule applies without opening 3443 on any other network.
**Accepted QoL compromise:** Android has no public API for normal apps to enable USB
tethering (`startTethering` needs the privileged TETHER_PRIVILEGED permission), and this
project will not use root or hidden APIs. So the tethering switch stays a manual, explicit
user action: turning Docked on in the app (or tapping the amber waiting pill — see UI
truthfulness below) deep-links to the phone's USB-tethering settings screen
(`android.settings.TETHER_SETTINGS`, with OEM fallbacks); the user flips USB tethering on
themselves. We also do not auto-scan anything outside the phone's own USB-tether /24 and
never send scan results anywhere. **UI truthfulness (v0.3.1, owner bug report):** the blue
"· Docked" badge only renders while the verified USB door answered; when tethering drops
or the cable is unplugged, `LilyApi.onUsbDoorCleared()` clears the USB door, resets
`activeUrl` if needed and sets OFFLINE, the watcher drops the light to "· reconnecting" at
once then probes fallback doors, and an `ON_RESUME` refresh restarts the health poll /
watcher so reopening Lily never shows a stale door. With Docked still on but tethering off
/ cable out, an amber waiting hint (gated on `!tetherUp`; wording from the sticky battery
broadcast, no permission) replaces the old blue "Docked" pill. Limits: tested on one
Samsung phone (Android 16); airplane-mode USB tethering **confirmed working** (airplane
mode on + USB tethering on → blue · Docked); BlackBerry KEYone (Android 8.1) tested
(folded into the rebuilt v0.3.0 APK — versionCode 6, versionName 0.3.0): app installs/pairs/runs, its CDC-NCM tether interface (`ncm0`) is now recognized
(`ncm*` prefix), and the amber waiting pill opens the tethering screen directly via an
AOSP `com.android.settings/.TetherSettings` fallback; Docked on KEYone is not verified
end-to-end because Windows 10 on the test PC had no CDC-NCM driver bound (Device Manager
"CDC NCM" Code 28, no network adapter); carrier/OEM tethering restrictions may apply;
Windows may re-tag a fresh RNDIS network Public (re-run helper or Start Lily Phone).
Proof: SECURITY-REVIEW §8.17.

---

### D25 - Hangout v1 is loopback-only: static files on the USB bridge, no LAN/Hangout tier yet

**Context (2026-12-28, local/uncommitted):** a local 360-degree room viewer for the phone +
Cardboard headset is served by the desktop backend at `/hangout` and opened on the phone over USB
with `adb reverse tcp:3001 tcp:3001` (localhost is a secure context for gyro/mic and nothing is
exposed on Wi-Fi/LAN).

**Decision:** Hangout is **loopback-only by construction**. The existing remote auth guard already
answers 401 to non-loopback callers without the token; `hangoutLoopbackOnly` then returns 404 to
any non-loopback client even WITH a valid token, and allows only GET/HEAD. A token-holding phone
in phone mode therefore cannot reach Hangout over WireGuard or the home-Wi-Fi door until a proper
browser auth + certificate-trust design exists (see Lily-Hangout ROADMAP "Future tiers").

- **Allowlist:** only exact static roots are mounted: `/hangout` -> `src/hangout/` (index.html,
  hangout.js, hangout.css), `/hangout/lib` -> `assets/avatar/lib/` (vendored Three.js; read-only),
  `/hangout/rooms` -> `assets/hangout/rooms/` (five WebP panoramas). Dotfiles denied, no directory
  listing, traversal/fallthrough outside the root refused; never exposes `data/`, `tunnel/`,
  `models/`, `voices/`.
- **Headers:** CSP `default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline';
  img-src 'self' data: blob:; media-src 'self' blob:; connect-src 'self'; object-src 'none';
  base-uri 'none'; frame-ancestors 'none'`, `Referrer-Policy: no-referrer`,
  `Cross-Origin-Resource-Policy: same-origin` on the page/assets. No CDN, no remote fonts, no
  inline scripts, no telemetry. Room ambience is synthesized live with WebAudio (no audio files,
  no network); it stays off until the user taps the Ambience button.
- **Limits:** no auth tier in v1; M1 shows the rooms + look controls + ambience only (Lily's VRM,
  voice and controller input are M2+). The page is reachable only from the PC itself or through
  an explicit USB `adb reverse`.
- **Proof:** security-test D25 checks (remote `/hangout*` -> 401; token-holding LAN client -> 404;
  loopback -> 200 with CSP; exact file allowlist + traversal/dotfiles/POST refused; Hangout source
  has no remote URLs; server.js keeps the loopback gate + CSP) and SECURITY-REVIEW section 8.18.

---

### D26 - Chat extras stay local, bounded, content-blind, and behind the same guards

**Context (2026-12-28, local/uncommitted):** the chat window's new extras panel (sparkle button
under the settings gear) adds sticky notes + open loops + daily routines, Lily's sketchbook
doodles + doodle picker, keepsakes (Question Jar, replies to her diary, "Our Year with Lily"),
"Read with me" (document + bookmark) and message timestamps. All of it is optional local data.

**Decision:** every new store lives in `data/` (gitignored) as small JSON files, each with an
env override so the test suite only ever touches temp files: `notes.json` (`LILY_NOTES_FILE`:
gentle notes, open loops, routine flags, done log), `sketchbook.json` (`LILY_SKETCH_FILE`:
allowlisted doodle id + caption), `keepsakes.json` (`LILY_KEEPSAKES_FILE`: jar answers + diary
replies), `reading.json` (`LILY_READING_FILE`: one document + bookmark). Every route inherits the
existing auth wall, CSRF origin guard and JSON content-type gate; all inputs are validated and
capped; logs carry counts/lengths only (F2: never note text, jar answers, diary replies, document
name or body).

- **Caps:** gentle notes max 40 x 200 chars; open loops max 40 x 200 chars, deduped against open
  loops; draft clipboard notes keep the existing 100 x 500; sketchbook max 120, caption max 140,
  id must be in the backend allowlist (13 ids); Question Jar one answer/day (editable), max 1000
  chars, max 400 days; diary replies keyed by strict `YYYY-MM-DD` date (no path-like keys), max
  1500 chars, max 800 entries; reading document max 400,000 chars, name max 200 chars, bookmark
  clamped to the document's chunk count.
- **Model-output surface (same pattern as D18/F15):** `[LOOP: ...]` in a model reply becomes an
  open loop (plain text, stripped from the reply, bounded, injected into the system field only on
  clipboard/agenda-relevant turns). `[DOODLE: id]` becomes a plain `[doodle:id]` token only when
  `id` is in the allowlist; anything else (including hostile markup or unknown ids) is stripped.
  The renderer never treats a doodle as markup: it draws one of 13 fixed procedural SVG shapes
  with `document.createElementNS` from its own table, and the test suite asserts the backend and
  renderer allowlists stay identical. Diary replies are injected only on diary-flavoured turns in
  the system field, never in the chat prompt. Residual, documented: these are text-only, bounded,
  visible prompt-injection channels exactly like the model-writable clipboard.
- **Renderer defense:** `extras.js`, `doodles.js` and `ambience.js` use DOM APIs + `textContent`
  only (no `innerHTML`, no `eval`/`new Function`, no remote URLs); the chat CSP is unchanged
  (`script-src 'self'`); the extras live inside the chat panel - no new desktop windows and
  nothing added to the right-click menu.
- **"Our Year with Lily" keepsake:** built in the main process (`src/year-keepsake.js`) from the
  local data files into one self-contained HTML file (`data/our-year-YYYY.html`); every stored
  string is HTML-escaped, the page carries CSP `default-src 'none'`, no scripts and no external
  URLs; it is opened with the default viewer like Open Diary.
- **Desk prefs:** `settings.extras` (`deskProps`, `pets`, `parallelPlay`) is whitelisted by
  `normalizeExtras()`; only known prop ids / booleans reach the avatar window through a `desk`
  command. Chat-exposed preload calls are narrow wrappers (`getExtrasPrefs`, `setExtrasPrefs`,
  `makeYearKeepsake`); no raw IPC is exposed.
- **Limits:** some extras are desktop-only (desk props/roommates, Our Year, file extraction for
  Read with me); phone-side timestamps parity is not done yet; the notes tray shows clipboard
  notes inside the chat window by design (local visible layer, toggleable).
- **Proof:** security-test D26 checks (401 wall on all 27 endpoints; bounds/strict validation;
  CSRF 403 + 415 on all six new write routes; content-blind logs; marker allowlists; year-keepsake
  XSS escaping; static DOM-safe checks) and SECURITY-REVIEW section 8.18.

---

## What "done" looks like for privacy

- The app requests the fewest permissions it can get away with.
- Every network path is encrypted, authenticated, and scoped to a local/owned destination.
- There is no code path — present or future — that sends your data to a server you don't control.
- Every decision above is written down, with its why, so it can be reviewed and explained.

*Last updated: 2026-12-28 night (local/uncommitted: D25 Hangout loopback-only v1 + CSP/allowlist, D26 chat extras stores bounded/CSRF-guarded/content-blind + allowlisted doodles, suite 96 checks) ; earlier 2026-12-27 night (D24 - Docked mode shipped as ONE rebuilt release v0.3.0, versionCode 6, versionName 0.3.0, LilyPocket-0.3.0.apk 20,935,883 B sha256 7ba96273189e3dac... folding the truthfulness fix + KEYone/Android 8.1 pass; interim v0.3.1/v0.3.2 releases pruned: CDC-NCM ncm* tether detection, AOSP TetherSettings deep-link fallback, KEYone paired + hint/deep-link/no-false-Docked verified, KEYone Docked blocked by Windows 10 CDC-NCM driver Code 28; APK scanned clean, installed on KEYone; earlier UI truthfulness fix: onUsbDoorCleared() fail-closed + immediate reconnecting on tether loss, ON_RESUME refresh, blue · Docked only for verified USB door, amber cable-aware waiting hint; airplane-mode USB tethering CONFIRMED working; APK 20,935,879 B scanned clean, on-device tested; earlier v0.3.0 - third encrypted door over USB tethering (blue light); USB-subnet-only scan + pinned cert + default hostname verifier against DNS SAN lily-pc (cert regenerated) + token 2xx before trust; memory-only usbIp; fail-closed fallback to WireGuard/LAN/offline; docked-network.ps1 marks only the RNDIS adapter Private via UAC; no new permissions/endpoints; accepted QoL compromise = manual tethering switch + deep-link to TetherSettings, no root/privileged API/trust-all; live-tested Samsung Android 16 with phone Wi-Fi/data off and PC Wi-Fi off; KEYone untested - SECURITY-REVIEW §8.17; desktop v1.1.0, 78/78 checks; earlier D23 - universal APK + first-run pairing screen (F1 resolved): no token, certificate or PC LAN IP compiled in; user imports the PC's public cert and enters IP + token once; runtime-pinned TLS with hostname verification on, empty default trust anchors; D21 BuildConfig injection removed - SECURITY-REVIEW §8.16; 78/78 checks, APK 20,919,495 B scanned clean; D22 - model weights (Whisper base.en, cu124 PyTorch, chatterbox packages) and the pairing token are created locally by setup-lily.bat helper scripts, never stored in git; .gitignore quote-pattern fix + assets/whisper + assets/luxtts ignored; starter voice now WAV; phone PocketTTS fallback; SECURITY-REVIEW addendum 2026-12-27 late night; 78/78 checks, APK rebuilt + installed; earlier 2026-12-26 evening: phone parity: greeting/nudges ported via Ritual.kt; new token-gated GET /api/memory/fresh (17 endpoints on 401 wall); bundled Lily.vrm (previous avatar model renamed, owner licence flags cleaned) + default voice lily cozy; starter pack ships via .gitignore negations - SECURITY-REVIEW §8.15; D21 F1 publish-gate strip - token rotated + moved to gitignored tunnel/pairing-token.txt; launcher reads it, APK build injects via BuildConfig, repo ships placeholders only - SECURITY-REVIEW §8.14; personality/clipboard windows now served via app:// instead of blocked file:// - bug fix, offline network lock unchanged, no decision changed; desktop Lighting presets + gender-neutral desktop UI copy - UI/setting only, no decision changed; clipboard prompt-leak fix - clipboard notes gated to relevant turns and moved into the model's system field, D18 note, no decision changed; phone clipboard keyboard-layout fix - UI-only, no decision changed; phone persona persistence fix - D12 cache amendment + D19 dual-door note; D20 amendment - tunnel switch + verification + launcher preflight after the live key-mismatch fix; D19 HTTPS phone link; F5 resolved; D20 self-service WireGuard setup helper; D1/D3/D5/D8/D13/D15 amended; hardening pass D14-D18 and dual-path D13 remain). This log grows with the project.*
