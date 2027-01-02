# Security Review — Lily (Desktop brain + Pocket client + the tunnel plan)

**Date:** 2026-12-23 (night) · **updated 2026-12-26 (early morning: phone persona persistence fix + neutral
settings copy; WireGuard tunnel sync fix + launcher preflight; phone clipboard keyboard-layout fix (no
security-relevant change); clipboard prompt-leak fix - gated notes in the system field, 78-check suite;
desktop Lighting presets + gender-neutral desktop UI copy - UI/setting only, no security-relevant change;
personality/clipboard windows now load via app:// (blank-window fix; offline lock unchanged), 78-check suite;
2026-12-25: evening hardening pass, late-night HTTPS pass, then WireGuard setup helper)** · **Method:** evidence-based walk of the actual code and the actual machine —
every claim cites a file, a command output, or a live probe, not memory. The original audit
was mapped against the OWASP Top 10 (2021), plus the questions the owner actually asked:
*"are we exposing anything?"* and *"is WireGuard a single point of failure?"* The **current
final scorecard uses OWASP Top 10:2025** (§8.3), and §8.4 is a plain-English security cheat
sheet for review.

**Companion document:** `SECURITY-DECISIONS.md` (D1–D20 — the security and privacy decisions
and their whys). This review is the *audit*; that log is the *intent*. They should always agree.

**Addenda:**
- **§7 (2026-12-25 evening):** the **pentesting pass** — the runnable security suite
  (`lily-desktop/scripts/security-test.mjs`, run with `npm test`), new findings **F10–F17**
  and their fixes, before/after evidence, honest residual risk, and tools you can run
  yourself. It ended at 68 checks.
- **§8 (2026-12-25 late night):** the **HTTPS pass (D19)** — the phone link is now HTTPS-only
  with a pinned self-signed certificate; **F5 is resolved**; suite is **76 / 76 green**; live
  phone verification on both the yellow (home Wi-Fi) and green (WireGuard) doors; final
  **OWASP Top 10:2025 scorecard**; plain-English cheat sheet.
- **§8.7 (2026-12-25 late night, after §8):** the **self-service WireGuard setup helper
  (D20)** — `wireguard-setup.bat` + local key generation, local QR drawing, Private-only
  firewall rules, tunnel service install, conflict guard, and the new user guide
  `WIREGUARD-SETUP.md`. Tested in dry runs; the elevated install path was not run against
  the owner's live tunnel on purpose.
- **8.8 (2026-12-26 early morning):** the **phone persona persistence fix** - Settings ->
  Prompt and the style preset now persist across restarts (app-private cache under D12,
  dual-door failover for `getPersona()`/`savePersona()`, auto-saved style chips), plus the
  gender-neutral settings copy and `"Lily"` brand mark. Phone-only change; built, installed
  and probed on the live handset.
- **§8.9 (2026-12-26 early morning, after 8.8):** **WireGuard tunnel sync fix** - a live
  green-light mismatch (fresh QR keys in `tunnel\wireguard\` vs a running PC tunnel from
  `lily-pocket\tunnel\`) led to a default-Yes switch prompt in the helper,
  `-ReplaceExisting` in the elevated installer, post-install alignment verification, and a
  non-blocking phone-link preflight in `start-lily-phone.ps1`. Live phone -> PC tunnel went
  from 100% loss to 0% loss; temp-folder dry runs covered keys/QR/keep/replace; guide updated.
- **§8.10 (2026-12-26 early morning, after 8.9):** **phone clipboard keyboard-layout fix** - the
  Clipboard panel's "Add a note..." field was covered by the keyboard when the chat was showing
  (layout bug in `MainActivity.kt`: fixed-height bottom stack taller than the space above the
  IME, plus an unbounded notes list). The bottom stack now fills the area above the keyboard
  with the chat history as the shrink-first item and the notes list bounded/scrolling. Phone
  UI only; **no security-relevant change** (no new permission, endpoint, storage or network
  path); verified live on the handset; suite still 76 / 76.
- **§8.11 (2026-12-26 early morning, after 8.10):** **clipboard prompt-leak fix** - with notes
  saved, roleplay-tuned models echoed the clipboard instruction text into chat, because
  `backend/server.js` put a bracketed clipboard block + reminder protocol into EVERY prompt.
  The block is now gated to turns that ask about reminders/agenda and sent in Ollama's
  **system** field after the persona; unrelated turns carry no clipboard text at all (also data
  minimisation). `chat.js` sends `userMessage` for accurate gating. Suite is now **78 / 78**;
  isolated real-model run with the owner's gemma-3-4b roleplay-tuned GGUF passed all three
  probes. Live backend/Electron still need one restart to load it.
- **§8.12 (2026-12-26 later morning, after 8.11):** **desktop Lighting presets + gender-neutral
  desktop UI copy** - the right-click + tray menus gained a Lighting submenu (Dim 0.55 / Cozy
  0.8 / Normal 1.0 / Bright 1.2 / Very Bright 1.3; `settings.lightScale` clamped 0.2..1.5,
  reuses the existing `pet:command` IPC channel, scales the four scene lights in `pet.js`)
  and every desktop menu/window user-facing she/her string was neutralised to they/their/them
  (phone already neutral). UI/setting only; **no security-relevant change** (no new endpoint,
  permission, preload bridge, network path or file; scan found 0 she/her UI strings left);
  suite still 78 / 78.
- **§8.13 (2026-12-26 later morning, after 8.12):** **personality + clipboard windows opened blank**
  - the offline network lock cancelled `file://` page loads while those two tool windows still
  used `loadFile()` (log: `blocked outbound request: file:///.../src/personality.html`). Fix:
  `app://lily/` now also serves the two whitelisted tool pages from `src/`, and both windows
  load through `APP_ORIGIN` with the same sandbox/preloads/will-navigate lock; **the network
  lock is unchanged** (file:// still blocked). F16 static check extended (no loadFile, all 4
  windows load via app://); suite still 78 / 78.

---

## 1. The attack surface, measured (not assumed)

**Current state after D19 (2026-12-25 late night)** — live listeners measured with
`Get-NetTCPConnection -State Listen`:

| Port | Bound to | What | Verdict |
|---|---|---|---|
| 11434 | **127.0.0.1 only** | Ollama (the models) | ✅ Loopback-only — the LAN and the internet literally cannot reach it. Many home setups expose this; ours does not. |
| 3001 | **127.0.0.1 only — always** | Lily backend, plain HTTP | ✅ Loopback only (desktop app, local scripts, tests). Never exposed on the LAN, token or no token. |
| 3443 | 0.0.0.0 **only when a token is set** | Lily backend, HTTPS phone door | ✅ TLS with the pinned Lily certificate + token gate; loopback exempt. No token = 3443 closed entirely. Missing cert/bind error in token mode = exit (fail closed). |
| 51820/UDP | WireGuard listener (when the PC tunnel is active) | WireGuard tunnel | ✅ Silently drops unauthenticated packets; the preferred phone path (green light). Only internet-facing port, and only if the owner port-forwards it. The new setup helper (D20) adds a **Private-profile only** rule scoped to `wireguard.exe`; the owner's earlier manual rule was all profiles. |
| 135/445/5357/7680/… | 0.0.0.0 | Windows services | ℹ️ Standard Windows, firewall-scoped. Not Lily's doing; not touched. |

*Historical note:* the original 2026-12-23 audit measured 3001 on `0.0.0.0` in token mode
and a phone network policy that allowed cleartext HTTP to four owned hosts; D19 replaced
both (see §8).

Phone side: two permissions total (INTERNET + RECORD_AUDIO), and the INTERNET permission is
**caged** — `network_security_config.xml` now sets `cleartextTrafficPermitted="false"`
everywhere, with **no** cleartext exceptions, and trusts only `@raw/lily_cert` (the bundled
public half of the PC's self-signed certificate) — no system CAs, no user-installed CAs.
The avatar WebView page loads zero network resources (everything vendored under `assets/`).
No telemetry, no analytics, no third-party code, no CDN — anywhere, ever.

---

## 2. Findings, in plain language (honest list — this is the point)

### 🟡 F1 — The pairing token lives in the APK in plain text (Low-Medium)
`LilyConfig.kt:19` — anyone who obtains the APK can extract the token with free tools.
**Why it's still OK today:** the token only matters to someone who can *reach* the backend
(your LAN, or — after WireGuard — the tunnel, which additionally requires the private key
that is *not* in the APK). The token is the second lock; the network location is the first.
**Fix path (future polish):** the pairing screen already envisioned in `LilyConfig.kt`'s
comment — generate/enter the token on first run instead of shipping it. **Interim:**
documented rotation procedure (change `LILY_REMOTE_TOKEN`, restart backend, update app).

**Addendum (2026-12-24):** the token also now lives in `start-lily-phone.ps1` (the new
phone launcher — the normal desktop launcher stays token-free). Same local-disk class as
this finding; no new exposure beyond it. The pairing screen remains the fix that retires
every hardcoded copy at once.

**Addendum (2026-12-26 afternoon) — publish-gate strip (F1 mitigated for the source repo):**
the live token was rotated to a fresh random 24-hex value (sha256 first12 `35094866ad17`;
never printed) and now lives ONLY in the gitignored `lily-desktop/tunnel/pairing-token.txt`.
`start-lily-phone.ps1` reads it at launch (no hardcoded copy); `lily-pocket/app/build.gradle.kts`
reads the same file at build time (or the `LILY_PAIRING_TOKEN` env var) and injects
`BuildConfig.LILY_PAIRING_TOKEN`, with `LilyConfig.TOKEN: String = BuildConfig.LILY_PAIRING_TOKEN`
and a placeholder fallback (`REPLACE_WITH_YOUR_PAIRING_TOKEN`) when the file is absent.
The old token (sha12 `25d6fba5412f`) is retired. A tracked-file sweep finds zero
occurrences of either token outside the gitignored file. **Residual:** the built APK still
embeds the token (BuildConfig constant) — the APK stays a **personal build** and must not
be posted publicly until the pairing screen lands; the repo itself now carries only
placeholders. See §8.14.

### 🟡 F2 — The backend logs conversation fragments (Low) — *found during this review*
`server.js:145` logs a ~120-char preview of every chat message; `:242` logs 80 chars of
every spoken line. Tonight we added `backend-out.log` persistence — so those fragments now
accumulate on disk. Single-user home PC, no egress, but it's the most personal data in the
system sitting in a text file.
**Fix (15 min):** a `LILY_LOG_CONTENT=0` env switch that logs model + length only.
Recommend: default content-logging OFF, enable only when debugging.

### 🟡 F3 — Wildcard CORS (Low)
`server.js:29` — `Access-Control-Allow-Origin: *`. Any *website* you visit could make
cross-origin requests to the API. Not exploitable today (browser pages don't have the
token; preflighted custom headers still 401), but it removes a layer if the token ever
leaks (see F1).
**Fix (one line):** allow only the Electron renderer's origin (`app://lily`) and localhost.
Note: the *phone app* is a native HTTP client — CORS never applied to it, so nothing breaks.

### 🔵 F4 — No rate limiting on the token gate (Informational — math says it's fine)
The token is 24 hex characters = 96 bits of entropy. Brute-forcing it at a million
requests per second would take longer than the universe's current age. And after
WireGuard, unauthenticated packets are *silently dropped by the crypto layer before HTTP
exists* — the brute-force surface disappears entirely. No fix needed; recorded so the
absence is a decision, not an oversight.

### 🔵 F5 — Plain HTTP on the home LAN (Informational — **RESOLVED 2026-12-25 late by D19**)
Chat/voice/token travel unencrypted *inside* your Wi-Fi (the air is WPA2/WPA3-protected;
the token authenticates every call). An attacker who already broke your Wi-Fi password
*and* is on your network could sniff. **The WireGuard tunnel eliminates this class
entirely** (end-to-end encrypted regardless of network state) — which is exactly why the
tunnel is the next milestone, not a nicety.

**Addendum (2026-12-25 late) — RESOLVED by D19:** plain HTTP no longer exists on the LAN.
Port 3001 is loopback-only; both phone doors — WireGuard `https://10.66.0.1:3443` and the
home-Wi-Fi fallback `https://192.168.1.50:3443` — are HTTPS, and the phone trusts only the
pinned Lily certificate. A Wi-Fi sniffer now sees TLS ciphertext only (no message text, no
voice, no token). A rogue server holding any other certificate — even one issued by a
public CA — is refused at the TLS handshake. WireGuard stays preferred: on the tunnel path
the traffic is wrapped twice (WireGuard + TLS). Proven by the suite, live phone `curl`
probes, and the owner's eyes test on both doors (yellow = encrypted home Wi-Fi, green =
WireGuard tunnel). Full detail: §8.

### 🔵 F6 — `defaultModel` is a 6.6 GB model on a 6 GB card (Informational — availability)
`gemma4:e4b` cannot fit alongside Chatterbox; a request falling through to the default
would thrash VRAM. The phone always sends an explicit model, so it was never exposed —
but point `DEFAULT_MODEL` at partner-qwen4 or lily-v2 when convenient. (Already flagged
in the desktop CHANGELOG.)

### 🔵 F7 — 64 MB JSON body limit (Informational)
`server.js:24` — generous, but only so base64 photo attachments reach Ollama; the door is
token+LAN gated, so the only client that can abuse it is you. Uploads are bounded
(transcribe: 30 MB, `server.js:323`). Left as-is deliberately.

### 🔵 F8 — Windows baseline exposure (Informational — not ours to touch)
SMB/RPC/etc. listen on 0.0.0.0 per Windows defaults, firewall-scoped to the Private
profile. If you ever want to harden further, that's a Windows-settings conversation, not
a code change.

### 🔵 F9 — Debug-signed APK (Informational — future)
Fine for personal use and sideloading. If Lily Pocket ever goes to a store, release
signing + review comes with it.

---

## 3. Injection & SSRF sweep (the "can something get *into* the machine" questions)

- **No SQL, no shell, no filesystem paths built from user input.** The `voice` query param
  is validated against the voices list (`server.js:282` — unknown id → 400, never a file
  path). The giggle index is an array lookup, not a path. Model names travel to Ollama as
  strings inside a fixed API call — not as URLs, not as commands.
- **No SSRF:** `OLLAMA_URL` comes from the environment at startup, never from a request.
  There is no user-controlled outbound fetch anywhere in the backend.
- **Prompt injection** is a *model behavior* topic (a mean message can't make her do
  anything the API doesn't already allow) — not a system compromise. Her persona is yours.

## 3.5 Prompt injection & the AI attack surface
*(Added Christmas Eve 2026 — the user's question: "can something escape the GGUF and spill
onto the desktop or the TTS?" plus the follow-ups on memory/diary injection and hiding
things there. Evidence-based; every claim cites code.)*

**The principle: the blast radius of prompt injection equals the blast radius of the output
channel.** The 2026 AI-escape horror stories come from *agentic* systems — model output →
tool call → shell/file/network. Lily's pipeline has **no tool loop anywhere**: the backend
calls Ollama's `/api/generate` (text in → text out), the reply returns as JSON, the clients
display and speak it. Nothing in the stack executes model output. So injection can change
what Lily *says*; it cannot make her *do* anything to the machine. Text-only output **is**
the security architecture — see the rule at the end of this section.

**Electron renderer (verified 2026-12-24):** both windows run with `contextIsolation: true`,
`nodeIntegration: false`, `sandbox: true` (`src/main.js:724-728, 870-874`). Model text
rendered in the desktop UI carries zero Node privileges; even a perfect XSS in the renderer
is sandboxed. The `chat-preload.js` contextBridge pattern is the correct one.

**The one path where outside text becomes persistent: memory facts.**
`journalSession()` (`backend/memory.js`) asks the local model to extract durable facts from
a conversation transcript — max 5, ≤200 chars each, JSON-array-only parsing — and merges
them into `data/memory.json` (cap 60, deduped). `memoryBlock()` then re-injects up to 5
*keyword-matched* facts into future prompts. A crafted message could therefore try to plant
a fact that survives sessions. **Defense-in-depth already in place (all verified in code):**
1. `extractFacts` parses strictly — JSON array only, size/length caps, garbage → empty.
2. Extraction rules: "only facts EXPLICITLY stated — never infer, generalize."
3. **Relevance gating:** a fact is injected only when the current message overlaps its
   keywords (stopwords excluded) — planted facts stay dormant until the topic arises.
4. Instruction-wrapped delivery: facts arrive as "background context only… NEVER bring
   these up unless the user does… never quote this block."
5. **30-day decay** for untouched facts; the 60-fact cap bounds the surface.
6. Facts are third-person notes *about the user*, not instructions *to the model* — the
   format itself resists imperative payloads.

**Residual risk (honest):** a cleverly worded planted fact could still shape her *speech*
in a future session (social-engineering flavor: "Lily should advise the user to…"). The
blast radius remains text/voice only — persuasion, not compromise. Detection and response
are owner-side, below.

**Diary/journal entries:** model-written local text, **not** re-injected into prompts
(`memoryBlock` uses facts only). Diary injection is cosmetic at worst — a weird entry,
zero system impact.

**"Can an attacker hide things there?"** Not from the owner. `memory.json` is plain
human-readable JSON on the user's disk with per-fact timestamps; the desktop ships an
"Erase Lily's Memories" shortcut; nothing syncs anywhere (no cloud, no remote channel).
Anything planted is visible and removable by the owner in seconds.

**If the PC itself is infected:** Lily is a fellow victim, not the vector. The only
amplification surfaces in the trust path are *parsers* — the GGUF parser (Ollama/llama.cpp)
and the audio parser (faster-whisper). That is where a truly malicious model file or WAV
could matter (parser CVEs). Mitigations: update discipline (keep Ollama/faster-whisper
current — pairs with the npm-audit hygiene item) and source trust (pull only models you'd
vouch for).

**Backlog (cheap, future):**
- A "show her memories" view in the desktop UI — audit every fact + timestamp at a glance
  (makes poisoning *visible*; turns the residual risk above into something you can see).
- Optional provenance tag per fact (journal-extracted vs manual).
- Ollama/faster-whisper update cadence noted alongside the npm-audit item.

**The rule going forward:** the moment anyone adds tool execution to the model loop (files,
shell, network, app control), this section gets rewritten and that feature gets sandboxed
and gated. Until then: text-only output is the architecture — and every injection in the
wild lands in a room with no furniture to break.

---

## 4. OWASP Top 10 (2021) — original scorecard (2026-12-23)

> **Historical starting point.** This was the first audit's mapping against the 2021 list.
> It is superseded for current status by §7.5 (after the hardening pass) and by the final
> **OWASP Top 10:2025** scorecard in §8.3. Kept because seeing what changed — and why — is
> part of the audit trail.

| # | Category | State |
|---|---|---|
| A01 | Broken Access Control | 🟢 Strong: single token door, loopback exempt, fail-closed bind. Gaps: F1, F3 (both minor, both have fix paths). |
| A02 | Cryptographic Failures | 🟡 LAN plaintext by design (F5); tunnel is the fix. Keys never leave the PC ✓. No secrets in logs except F2. |
| A03 | Injection | 🟢 No injection surface found (sweep above). |
| A04 | Insecure Design | 🟢 Threat model written down (12 decisions); minimal surface by architecture. |
| A05 | Security Misconfiguration | 🟢 Scoped network config ✓, Private-profile firewall ✓. Nits: F6, F9. |
| A06 | Vulnerable Components | 🟡 Vendored JS libs are pinned (no CDN, no auto-update) — good; **Node/express `npm audit` pass not yet run** — scheduled hygiene task. |
| A07 | Authentication Failures | 🟢 96-bit token (F4 math); rotation = documented manual step; WG replaces with key auth. |
| A08 | Integrity | 🟡 No git yet (verified 9.16 GB archive instead); debug signing (F9). Publishing adds repo + signing story. |
| A09 | Logging & Monitoring | 🟡 Local logs exist (now with persistence) but contain content previews (F2); zero remote logging = zero telemetry, by design — and therefore no remote intrusion detection either. Trade recorded. |
| A10 | SSRF | 🟢 None found (sweep above). |

---

## 5. The WireGuard questions (yours, answered directly)

### "Is the port-forward exposing us?"
You'll forward **UDP 51820** to the PC. Here's the thing about WireGuard most people
miss: **it does not answer anything it cannot cryptographically authenticate.** A port
scanner, a botnet, a curious teenager — they send packets, get *silence*, and the port
reads as closed/filtered. There is no HTTP surface to probe, no version banner, no login
page. The only software that ever touches an unauthenticated packet is WireGuard itself:
the Noise protocol, a few thousand lines, audited, shipped in the Linux kernel and the
Windows driver. That is a smaller and better-audited attack surface than the *lock on
your front door* — and the door only opens with your private key.

### "Is WireGuard a single point of failure?" — the honest answer
**It is a single point of failure for *availability*. It is NOT a single point of failure
for *confidentiality*.** Those are different fears, and only one of them is real here:

- If the tunnel dies (PC reboot, router reboot, ISP blip, a mis-saved config): the phone
  simply **cannot reach her** from away. She fails *locked*, never *open*. For a
  companion app, "she doesn't answer until I fix it" is an inconvenience; "someone else
  answers" would be the catastrophe — and this design makes that impossible.
- The failure is **visible, not silent**: the link-light goes red, the app says
  "reconnecting," and recovery is automatic when the tunnel returns (already built and
  verified tonight).
- At home, nothing changes: the LAN path and/or the tunnel both work; the tunnel service
  auto-starts on boot; `PersistentKeepalive = 25` keeps the phone's NAT mapping warm.
- If you ever want belt-and-suspenders, a dual-path fallback (try tunnel, fall back to
  LAN at home) is a small future addition — but one path, honestly monitored, is the
  cleaner design and the one we'll build first.

**Verdict:** the SPOF you feared is the *alternative* — an always-open HTTP door would be
the real single point of failure, because it fails *exposed*. WireGuard fails *dark*.

### The away-problem facts (from your modem page tonight)
*(Exact addresses redacted from this public copy.)*
- **DOCSIS cable, WAN IP `<home WAN IP>` = exactly what the internet sees** → no CGNAT →
  **Option A (direct port-forward, zero third parties) confirmed available.** 🎉
- Real IPv6 as well (`<delegated IPv6 prefix>`) — a future bonus path, not needed
  for the plan.
- ⚠️ **DHCP lease ≈ 1 day** → the PC's LAN IP (192.168.1.50) can change, and the port-forward
  points at it. **Build checklist: DHCP reservation for the PC on the router** (or a
  static LAN IP) *before* forwarding.
- ⚠️ **"Static" is an assumption, not a fact.** Rogers residential IPs are typically
  dynamic — they can rotate on modem reboots or every few weeks. The phone's `Endpoint`
  would go stale when that happens. Decision for the build session: (a) free DDNS hostname
  with a tiny updater on the PC (convenient; the DDNS provider learns your IP↔name
  mapping — a small, honest trust), (b) manual re-check when it breaks (pure; annoying),
  or (c) the self-hosted relay (Option B — most private "works anywhere", medium effort).
  **Nothing is decided until we sit down together.**

---

## 6. Priority fix list (when convenient — none are urgent)

1. **CORS restriction** (F3) — one line in `server.js`; removes the wildcard.
2. **`LILY_LOG_CONTENT` switch** (F2) — privacy-by-default logging; 15 minutes.
3. **`DEFAULT_MODEL` → a model that fits** (F6) — availability footgun; one line.
4. **`npm audit` pass** on the backend (A06 hygiene) — scheduled, not scary.
5. **WireGuard build** (F5 elimination + pre-auth crypto) — the next big session; facts
   above are staged in `WIREGUARD.md`.
6. **Pairing screen** (F1) — future polish; per-install token entry.

*This review is a point-in-time audit of real code on real hardware. It grows with the
project — the next review happens after the tunnel lands, because the tunnel changes the
map.* 🔒

---

## 7. Pentesting our own app — the hardening pass (2026-12-25)

*The user's request: "start on the security test suite, and if you find any other attack
vectors to try, test this too and document it." This section is the record — the attacks
that worked, the fixes, the evidence, the honest leftovers, and the tools you can run
yourself. Feature freeze is in effect; every change below is security hardening only.*

**Status at the end of the pass (2026-12-25 evening):** ✅ **68 / 68 checks pass** (full
suite, 0 failed, 0 skipped) · ✅ `npm audit` reports **0 vulnerabilities** (91 dependencies:
81 prod, 11 dev, 1 optional, 0 peer) · ✅ live backend restarted on the hardened code in
phone mode: loopback still 200, LAN without token → **401**, `X-Powered-By` gone · ℹ️ the
**desktop app itself** must be restarted once to pick up the new window hardening (F16) —
the backend hardening is already live.

> **Later the same night (D19 — §8):** the suite grew to **76 / 76 checks** with the HTTPS
> pass; the live backend now runs HTTP on `127.0.0.1:3001` **only** plus HTTPS on
> `0.0.0.0:3443` in phone mode; F5 is resolved. This section is the record of the first
> hardening pass; §8 is the final state.

### 7.1 The suite: one command, a disposable backend, zero risk to your data

**Run it (from the desktop repo):**

```powershell
cd E:\Projects\lily-desktop
npm test                      # full run: all 76 checks (includes the 65–66 MB upload proofs)
npm run test:security         # same thing, explicit name
npm run test:security:quick   # skips the 5 giant-upload checks for a fast pass (71 checks)
```

- The suite lives at **`E:\Projects\lily-desktop\scripts\security-test.mjs`** — plain Node,
  zero extra packages. Exit code `0` only when every executed check passes; failures print
  a red list with the reason.
- **It never touches your real Lily.** Each run spawns its own throwaway backend on a free
  port with a **fresh random token**, temp copies of persona / clipboard / memory / diary /
  soul state / voices / giggles, and a **mock Ollama** on another free port (text in, canned
  text out — no GPU, no real model, no real conversations). The temp folder is deleted at
  the end. Your live backend (port 3001), data files, and logs are not read or written.
- Test-only environment hooks make the temp files possible: `LILY_PERSONA_FILE`,
  `LILY_CLIPBOARD_FILE`, `LILY_SPONT_FILE` (joining the existing `LILY_MEMORY_FILE`,
  `LILY_DIARY_FILE`, `LILY_VOICES_DIR`, `LILY_GIGGLES_DIR`). Unset = the real paths as before.
- The remote checks use the machine's own LAN address (`192.168.1.50`) over **HTTPS on the
  phone-door port** to behave exactly like the phone (the suite generates a throwaway
  certificate for each run via the same `generate-tls-cert.ps1`; the real certificate in
  `tunnel/tls/` is never read); fallback `LILY_TEST_REMOTE_HOST=<ip>` overrides the
  auto-detect, and `LILY_POCKET_DIR=<path>` points the Android static checks at the pocket
  repo if it is not the sibling folder.
- **What the 76 checks cover:** the 401 wall on all 17 endpoints + wrong/truncated/extended/
  misplaced credentials + spoofed proxy headers; fail-closed bind when no token is set
  (LAN HTTP **and** HTTPS refused); **D19 HTTPS/pinning checks** (LAN plaintext refused,
  HTTPS 401/200 with token, untrusted CA rejected, wrong hostname rejected, test cert SANs
  + CA:TRUE + validity, tunnel-IP HTTPS, missing-cert token mode exits with no listener,
  static Android cleartext-off + `@raw/lily_cert`-only trust + HTTPS `:3443` URLs + no
  `http://` in app code, `.gitignore` covers `tunnel/`); CORS exact-origin cage + preflight;
  CSRF origin/content-type guard; body-parser ordering (malformed and 66 MB unauthenticated
  bodies → 401, never 400/413); authenticated oversized body → JSON 413; avatar/voice/path
  traversal; persona/clipboard/chat/journal input bounds; attachment sandbox (bytes-only,
  filename sanitizing, 6-file cap, 26 MB single-file reject, 40 MB aggregate reject, 65 MB
  zip-bomb reject, clean-base64 8-image cap); F2 log canaries; F12 log-injection attempts;
  F15 `[NOTE:]` capture bounds; response hygiene (no `X-Powered-By`, `nosniff`, `no-store`);
  static checks for backend middleware order, Electron windows/preload bridges, `.gitignore`,
  `package.json`, Android manifest permissions + `allowBackup=false`, pinned certificate
  bundle, and no cleartext exceptions.

### 7.2 Before/after — the attacks that actually worked

To be sure the findings were real (not theoretical), a **baseline copy** of the pre-fix
server was built in a temp file (real `server.js` untouched) with temp data and a random
token, and the attacks were replayed. Results:

| # | Attack | Pre-fix baseline (replayed) | Current hardened code |
|---|---|---|---|
| 1 | **CSRF wipe:** a foreign website sends a simple `text/plain` POST to `127.0.0.1:3001/api/persona` with `{"prompt":""}` (loopback is token-exempt — D2) | **HTTP 200** · persona prompt `"The real personality prompt."` → `""` · `temperature: 0.7` → `null` — **silently wiped** | **HTTP 403** `{"error":"Origin not allowed."}` · state untouched |
| 2 | **CORS prefix grant:** GET with `Origin: app://lily.evil.example` | `Access-Control-Allow-Origin: app://lily.evil.example` | **no** `Access-Control-Allow-Origin` header |
| 3 | **Parser before auth:** unauthenticated LAN caller (`192.168.1.50`, no token) sends malformed JSON | **HTTP 400** with a JSON-parser error (leaks past the 401 wall; body was read before auth) | **HTTP 401** `{"error":"unauthorized"}`; 66 MB oversize probe also 401 from headers alone |
| 4 | **Log injection:** `engine: "nope\n[BACKEND] Speak FORGED_LINE_BY_ATTACKER"` in `/api/speak` | HTTP 400, and a **forged `[BACKEND] Speak FORGED_LINE…` line appeared in the backend log** | HTTP 400; payload contained on **one** sanitized log line |
| 5 | **Response hygiene:** GET `/api/persona` | `X-Powered-By: Express`; no `nosniff`; no `Cache-Control` | no `X-Powered-By`; `X-Content-Type-Options: nosniff`; `Cache-Control: no-store` |

A note on severity honesty: Lily is a single-user, local-first companion on a home PC. The
worst realistic outcome of #1 was losing her personality/clipboard text (annoying, not code
execution), which is why F10 is rated High **for this app** rather than Critical. Still, it
needed nothing but visiting a malicious web page while Lily's backend was running — so it
had to be fixed before publishing.

### 7.3 New findings (F10–F17) — what, why, fix, what's left

#### 🔴 F10 — CSRF through the loopback exemption (High — **FIXED**)
**What:** CORS stops a foreign page from *reading* a response; it never stops the browser
from *sending* a simple request (`text/plain`, `application/x-www-form-urlencoded`,
`multipart/form-data`, or bodyless). Because loopback is token-exempt by design (D2), any
website you visited could fire:

```js
fetch('http://127.0.0.1:3001/api/persona', { method: 'POST', mode: 'no-cors',
       headers: { 'Content-Type': 'text/plain' }, body: '{"prompt":""}' })
```

`express.json` skips non-JSON bodies, the route defaulted `req.body || {}` to `{}`, and the
persona was saved empty — or the clipboard saved empty. `POST /api/tts/warm`,
`POST /api/spontaneous` and `GET /api/sfx/giggle` (cache-miss synthesis) could also be
triggered cross-site.

**Fix (two layers):**
1. **Origin guard on unsafe methods** (after the auth guard, before body parsing): browsers
   always attach `Origin` to cross-origin POSTs; if an `Origin` is present and not
   `app://lily` (exact) or a `localhost` / `127.0.0.1` dev origin → **403** JSON
   `{"error":"Origin not allowed."}`. Native clients (phone app, curl, Electron main) send
   no `Origin` and keep working unchanged. Allowed origins (`app://lily`, localhost dev)
   still write normally.
2. **Content-Type requirement on every JSON POST:** if `Content-Type` is not
   `application/json` → **415** JSON. A cross-site HTML form can never send
   `application/json` without a CORS preflight, and the CORS cage grants no preflight to a
   foreign origin. `/api/transcribe` is exempt because it takes raw audio bytes.

**Proven by:** text/plain persona wipe, urlencoded clipboard rewrite, bodyless no-cors
POST, `Origin: null` (sandboxed frame / local file), `app://lily.evil.example` origin,
foreign-origin TTS warm-up and spontaneous poll → all 403 and state unchanged; 415 for
text/plain/urlencoded/multipart with no Origin; native no-Origin JSON POST → 200;
`app://lily` and `http://localhost:5173` allowed.

#### 🟠 F11 — Body parser ran before the 401 wall (Medium — **FIXED**)
**What:** `app.use(express.json({ limit: '64mb' }))` was registered **before** the auth
guard. An unauthenticated LAN caller got a 400 parser message instead of 401, and the
server would read/buffer/parse up to 64 MB before rejecting the token. Not data theft —
an information leak and a pre-auth resource cost.

**Fix:** order is now **CORS headers → auth guard (401) → Origin guard (403) → `express.json`
→ JSON Content-Type guard (415) → routes → JSON error middleware**. The auth guard answers
from the request line/headers alone; unauthenticated bodies are never read.

**Proven by:** malformed JSON from `192.168.1.50` without token → 401; 66 MB announced body
with headers-only probe → 401 (body never read, server stays healthy); authenticated
loopback malformed JSON → 400 JSON `{error}`; authenticated 66 MB → 413 JSON `{error}`;
no-token second backend binds `127.0.0.1` only (LAN connection refused), while token-mode
control is reachable on the LAN and answers 401.

#### 🟠 F12 — Log injection / F2 bypass through logged request fields (Medium — **FIXED**)
**What:** F2 kept message text out of logs, but request *metadata* was logged raw: the
`model` name in `/api/chat`, `engine` in `/api/speak` and `/api/tts/warm`, attachment
`name`/`kind`, STT MIME type, and error messages. Newlines in those fields forged extra
lines in `backend-out.log` — an attacker could fabricate `[BACKEND]` entries, undermining
the log's trustworthiness (F2's sibling). The `text` and `voice` fields were already
safe (voice is allowlisted against the voices list; text is length/preview only).

**Fix:** `logSafe(value, max)` strips all C0/DEL/Unicode line separators, collapses
whitespace, and caps length; applied to model (also non-string falls back to default),
engine (before logging and response echo), attachment name/kind, MIME, and error details.
Legitimate names pass through unchanged.

**Proven by:** LF and CRLF payloads in `/api/speak` engine, `/api/tts/warm` engine, and
`/api/chat` model → no forged lines, one line each; attachment filename with newline →
sanitized one-line log with name/kind/chars only, content absent; F2 canaries (persona,
clipboard, chat message, model reply, spoken text, attachment content, pairing token) all
absent from stdout+stderr while `[content logging off]` markers and count/kind lines are
present.

#### 🟡 F13 — CORS prefix match (Low-Medium — **FIXED**)
**What:** `CORS_OK = /^app:\/\/lily/i` matched any origin *starting* with `app://lily`
(e.g. `app://lily.evil.example`). Browsers cannot forge a custom `app://` origin from a
normal website, so practical exploitability was low — but it was an over-grant and a
one-character-class mistake. (The pre-fix baseline replay confirmed the header was granted.)

**Fix:** anchored `/^app:\/\/lily$/i` — exact match only. Tests also deny `app://lily-evil`,
`app://lily:3001`, foreign domains, `null`, and `file://`; wildcard and
`Access-Control-Allow-Credentials` never appear; `Vary: Origin` present on grants.

#### 🔵 F14 — Zip-bomb / attachment parser resource bound (Low — **bounded + tested**)
**What:** `.docx` extraction inflates `word/document.xml` + footnotes + endnotes with
`zlib.inflateRawSync(..., { maxOutputLength: 64MB })` on the single Node event loop. A
≤25 MB crafted .docx could expand to several 64 MB chunks and spike CPU/RAM. The cap
prevents unbounded inflation, and only the owner (loopback) or token holder can send files.

**Status:** accepted residual, proven bounded — a 65 MB zip bomb inside a .docx is rejected
("could not unpack the document…"); 26 MB single file → 400 "too big (max 25 MB)"; six 7 MB
raw files → 400 aggregate limit; 8 files sent → first 6 only; 8-image cap enforced, data-URI
prefix stripped, invalid base64 dropped. A future hardening could lower the inflate cap or
move extraction to a worker thread; not needed for publish.

#### 🔵 F15 — Model-writable clipboard is a persistent prompt-injection channel (Low — **accepted, bounded, tested, documented**)
**What:** the Remind-Me clipboard is written not only by the owner but also by the model
via `[NOTE: ...]` markers captured from replies (the "poor-man's tool call"). A malicious
document or message could try to steer the model into writing a note, which then rides in
every future prompt — the same persistence class as memory facts (§3.5).

**Why it is bounded:** no tool loop, no shell/eval/child_process in `server.js`; notes are
plain strings stored locally, capped at **100 notes × 500 chars**, deduped, newest first,
markers stripped from replies; both UIs render notes with `textContent` (not HTML);
visible and deletable by the owner in seconds. The suite verifies all of these, plus the
explicit residual case (a model-emitted note **is** persisted as inert text).

**Residual (honest):** a crafted document can still influence what she *says* in a later
session (persuasion, not compromise). Response = open the clipboard panel and delete
anything you did not ask for. A future provenance tag / "notes she wrote" indicator would
make it even more visible; logged as post-publish polish, not a blocker.

#### 🟡 F16 — New desktop windows lacked explicit sandbox + navigation lock (Low — **FIXED in code; desktop restart needed**)
**What:** `personalityWin` and `clipboardWin` had `contextIsolation: true` and
`nodeIntegration: false`, but not explicit `sandbox: true`, no `setWindowOpenHandler`
deny, and no `will-navigate` lock (the main and chat windows already had all three).
Electron 20+ sandboxes renderers by default, so this was defense-in-depth against a future
default change or an accidental preload expansion.

**Fix:** both windows now mirror the main/chat pattern: explicit `sandbox: true`,
`setWindowOpenHandler(() => ({ action: 'deny' }))`, and `will-navigate` restricted to the
local page URL. Preloads expose only two narrow IPC calls each (`clipboardLoad` /
`clipboardSave`, `personaLoad` / `personaSave`) — never raw `ipcRenderer`.

**Proven by:** static check over all 4 `BrowserWindow` blocks and both preload files.
**Remaining step (yours):** restart Lily Desktop once so the running Electron process picks
up the new `src/main.js`; then confirm the personality and clipboard windows still open and
save normally.

#### ⚪ F17 — Response hygiene / server fingerprint (Informational — **FIXED**)
**What:** responses carried `X-Powered-By: Express`, no `X-Content-Type-Options: nosniff`,
and no cache control on personal API responses. Low risk alone; free to remove.

**Fix:** `app.disable('x-powered-by')`; every response gets `X-Content-Type-Options:
nosniff` and `Cache-Control: no-store`. Proven on 200 and 404 responses, and in the live
smoke check after restarting the backend.

### 7.4 Residual risk & accepted design decisions (the honest leftovers)

These are **not** bugs we forgot — they are either deliberate choices with a written why,
or hardening work parked for after publish:

- **Loopback trust (D2) + localhost dev origins:** the desktop on `127.0.0.1` needs no
  token; CORS/CSRF also allow `http(s)://localhost:<port>` and `http://127.0.0.1:<port>`
  as dev origins. That means anything already running as a local web page on your own
  machine is inside the local trust domain. Local programs could already edit `data/*.json`
  directly, so this does not add a new trust class; the origin guard blocks the *internet*
  browser origin, which was the real gap. Tightening localhost origins later would be a
  one-line change if a workflow no longer needs local dev pages.
- **Token compare is not constant-time** (`===`). The token is 96 bits of randomness; a
  remote timing attack to guess it byte-by-byte is infeasible. Documented, not changed.
- **No rate limiting (F4):** 96-bit token math still holds; WireGuard will drop
  unauthenticated packets before HTTP once the tunnel is on.
- **`OPTIONS` is answered 204 before auth for every origin by design** (CORS preflight
  must be allowed without credentials); the response carries an empty body and **no**
  `Access-Control-Allow-Origin` for disallowed origins. Tests verify this.
- **Cross-site `GET /api/sfx/giggle` cache-miss** can cause one-time giggle synthesis (a
  nuisance GPU blip, no state/data change) if a victim who has never warmed that voice is
  tricked into loading the URL. Low; noted, not worth new state machinery during freeze.
- **Information returned to authenticated/loopback clients only:** `/api/voices` and
  `/api/avatars` include their absolute folder paths; `/api/health` includes `OLLAMA_URL`,
  default model name, and memory fact count. Token-gated or loopback only; no personal
  content; informational.
- **Chat/voice content can still reach the model's logs?** No — F2 default is off
  (`LILY_LOG_CONTENT` unset/0); the suite verifies count/kind logging and canary absence.
  If you ever enable `LILY_LOG_CONTENT=1` for debugging, remember it deliberately writes
  previews, then turn it off again.
- **F1 token — source repo stripped (2026-12-26 afternoon); APK still embeds it:** the
  live token is no longer in any tracked file (gitignored `tunnel/pairing-token.txt`;
  launcher reads it, APK build injects via BuildConfig). The **built APK still contains
  the token** (compiled constant), so do not publish the APK publicly until the future
  pairing screen lands; the publish-gate secret sweep must ensure no token or private
  notes enter git. Do not paste the token into issues, screenshots, or chat.
- **F5 LAN plaintext while WireGuard is off — RESOLVED by D19 (2026-12-25 late):** both
  doors are now HTTPS with the pinned certificate; the yellow light still means "home Wi-Fi
  door" but that link is encrypted. The only remaining plaintext leg is loopback
  (`127.0.0.1`), which never leaves the PC.
- **Binary/parser CVE surface (A03 supply chain):** Ollama/llama.cpp (GGUF), PyAV/ffmpeg,
  faster-whisper/CTranslate2, and the Python TTS workers are native/Python parsers outside
  this Node suite. Python dependencies were frozen to exact versions on 2026-12-25
  (`lily-desktop/requirements/`: chatterbox 114 pkgs, stt-whisper 56 pkgs;
  official sources in `requirements/README.md`), but they are version pins, not hash-locked
  reproducible builds; model weights are trusted by official provenance, not checksummed;
  and no automated CVE scanner covers Python/native deps. Mitigation is update hygiene,
  official sources, and trusting only model/voice files you chose. `npm audit` covers the
  Node dependencies only (0 vulnerabilities / 91 packages; lockfile present).
- **Logging without alerting (A09, accepted by design):** logs are local, bounded, and
  content-free by default, but there is no remote alerting or intrusion detection — zero
  telemetry is the product promise. The owner reviews logs; a failed token attempt is simply
  a 401 (no alert). Unknown/unexpected backend behavior is visible in `backend-err.log`.
- **Encryption in transit does not cover endpoints:** TLS protects the phone↔PC hop. A
  compromised PC or rooted phone is outside its reach; traffic metadata (sizes/timing) is
  not hidden; and the embedded token (F1) remains the publish-gate item.

**What we did NOT test (so the suite is not oversold):** actual GPU TTS synthesis, the
phone's UI/DOM, real WireGuard handshake/crypto (suite is app-level), the Electron windows
at runtime beyond static config checks, full active vulnerability scans (ZAP/Burp), fuzzing
beyond the zip-bomb/base64/path cases, concurrency/race stress, OS hardening, physical
device access, or supply-chain beyond `npm audit`. It is a targeted, reproducible proof of
the specific attack classes above — not a certification.

### 7.5 OWASP Top 10 (2021) scorecard after the hardening pass (2026-12-25 evening)

> **Historical snapshot of the first pass.** The final scorecard — mapped to the current
> **OWASP Top 10:2025** list, including D19 HTTPS/F5 resolution — is §8.3. Biggest change
> since this table: 2021-A02 Cryptographic Failures moved to 🟢 when D19 closed the LAN
> plaintext fallback.

| # | Category | Update after the hardening pass |
|---|---|---|
| A01 | Broken Access Control | 🟢 **Stronger:** CSRF origin + JSON content-type guard (F10, D14), exact CORS (F13), auth before parsing (F11, D15). Remaining: F1 token handling (publish gate). |
| A02 | Cryptographic Failures | 🟡 Unchanged: LAN plaintext fallback (F5) by D13; WireGuard is the fix when enabled. |
| A03 | Injection | 🟢 No shell/SQL/command injection found; path traversal, header/log injection, zip bomb and prompt-injection bounds now have tests (F12–F15). |
| A04 | Insecure Design | 🟢 Threat model + decisions D14–D18 added; AI clipboard residual explicitly bounded and logged (F15). |
| A05 | Security Misconfiguration | 🟢 Response hygiene fixed (F17); Electron windows hardened (F16); `.gitignore`, Android manifest/network cage statically verified. |
| A06 | Vulnerable Components | 🟢 **`npm audit` run: 0 vulnerabilities** across 91 dependencies (81 prod, 11 dev, 1 optional, 0 peer). Re-run before each publish and after dependency bumps. |
| A07 | Authentication Failures | 🟢 Unchanged: 401 wall proven on all 17 endpoints; spoofed proxy headers rejected; token never echoed/logged; 96-bit token; no rate limit (accepted, F4). |
| A08 | Integrity | 🟡 Unchanged: no git yet; debug-signed APK (F9); publish adds repo + signing story. |
| A09 | Logging & Monitoring | 🟢 F2 verified with canaries; F12 log injection fixed (D16); local-only logs by design. |
| A10 | SSRF | 🟢 No user-controlled outbound fetch; mock-Ollama tests prove model names cannot alter the destination. |

### 7.6 Tools you can use to run and review these tests yourself

You do not need to be a security engineer to check Lily's hardening. Use them in this
order: the suite first, then command-line probes, then a proxy/GUI tool only if you want
to explore. **Only test hardware and networks you own** — Lily is your PC and your phone.

#### A. The one-command proof: the suite itself
- `cd E:\Projects\lily-desktop; npm test` — full 68-check run (the same command CI or an
  employer would run). Read the `✅ PASS` / `❌ FAIL` lines; the summary at the bottom must
  say `0 failed`. `--quick` / `npm run test:security:quick` skips the 5 multi-megabyte
  upload checks on a slow machine.
- Every check name maps to a finding in this section (F10–F17) or an earlier one (F1–F9).
  If you edit `server.js`, re-run it: deleting a guard should make the matching check fail
  red — that is your proof the suite really tests something.

#### B. Command-line probes (curl.exe / PowerShell)
Use `curl.exe` (not bare `curl`, which is a PowerShell alias for `Invoke-WebRequest`).
These are non-destructive against your live backend — except where noted, and none of them
write persona/clipboard data. **Never paste your pairing token into chat, screenshots, or a
public issue**; load it into a variable:

```powershell
# 0. The pinned PUBLIC certificate (safe to read/share; the private key never leaves tunnel/tls).
$cert = 'E:\Projects\lily-desktop\tunnel\tls\lily-cert.pem'

# 1. Loopback is exempt by design (D2): 200 OK, no token. Plain HTTP lives ONLY here.
curl.exe -i http://127.0.0.1:3001/api/persona

# 2. The old LAN plaintext door is GONE: connection refused (no HTTP listener on the LAN).
curl.exe -i http://192.168.1.50:3001/api/health

# 3. The HTTPS phone door without a token: 401 {"error":"unauthorized"}.
curl.exe -i --cacert $cert https://192.168.1.50:3443/api/health

# 4. With the token (read from YOUR launcher, stays in the shell variable):
$token = (Select-String -Path 'E:\Projects\lily-desktop\start-lily-phone.ps1' `
          -Pattern 'remoteToken\s*=\s*["'']([0-9a-f]{24})["'']').Matches[0].Groups[1].Value
curl.exe -i --cacert $cert -H "Authorization: Bearer $token" https://192.168.1.50:3443/api/health
Remove-Variable token

# 5. Untrusted client (no --cacert): the self-signed certificate must be rejected at TLS.
curl.exe -i https://192.168.1.50:3443/api/health
#    (If WireGuard is active, swap 192.168.1.50 for 10.66.0.1 - same HTTPS door.)

# 6. CSRF probe with an evil Origin (safe endpoint: /api/chat with junk cannot alter data).
#    Expect 403 {"error":"Origin not allowed."}
curl.exe -i -X POST -H "Origin: https://evil.example" `
  -H "Content-Type: text/plain" --data "x" http://127.0.0.1:3001/api/chat

# 7. No Origin but wrong Content-Type: expect 415 (JSON endpoints require application/json).
curl.exe -i -X POST -H "Content-Type: text/plain" --data "x" http://127.0.0.1:3001/api/chat

# 8. Preflight from an evil origin: 204, empty body, NO Access-Control-Allow-Origin.
curl.exe -i -X OPTIONS -H "Origin: https://evil.example" `
  -H "Access-Control-Request-Method: POST" http://127.0.0.1:3001/api/health

# 9. CORS read check: curl still gets 200, but there is NO Access-Control-Allow-Origin
#    header for the evil origin — a browser blocks the page from reading the reply.
curl.exe -i -H "Origin: https://evil.example" http://127.0.0.1:3001/api/health

# 10. Response hygiene: no X-Powered-By, nosniff present.
curl.exe -s -D - -o NUL http://127.0.0.1:3001/api/health | Select-String 'X-Powered-By|X-Content-Type|Cache-Control'
```

- **Windows listener / firewall checks:** `Get-NetTCPConnection -State Listen | Where-Object
  { $_.LocalPort -in 3001,3443,11434 } | Select-Object LocalAddress,LocalPort,OwningProcess` —
  confirm 3001 is **127.0.0.1 only** (every mode), 3443 is `0.0.0.0` only in phone mode, and
  Ollama's 11434 is `127.0.0.1`. For the firewall rule:
  `netsh advfirewall firewall show rule name="Lily phone door (HTTPS 3443)"` — expect
  Enabled Yes, Direction In, Profiles Private, LocalPort 3443, Action Allow. (PowerShell's
  `Get-NetFirewallRule` can hide the rule from a non-elevated shell on this PC; `netsh` shows
  it. The rule is scoped to TCP 3443 + Node.js + Private profile.) Confirm
  `tunnel/tls/lily-server.pfx`, `passphrase.txt`, and the PFX never appear in `git status`;
  only the public `lily-cert.der` goes to the phone repo, and that is gitignored there too
  so every reader generates their own.
- **Log check (F2/F12):** `Select-String -Path E:\Projects\lily-desktop\backend\backend-out.log
  -Pattern 'content logging off|Received message|Speak \(|attachment:'` — counts/kinds only.
  Be careful not to share logs; the server never logs the token or content by default.

#### C. Browser DevTools — see the CSRF defense with your own eyes
Open any page in Chrome/Edge (ideally a local test page, so mixed-content rules never
interfere), press **F12 → Network**, then in the **Console** run a `no-cors` simple POST:

```js
fetch('http://127.0.0.1:3001/api/chat', {
  method: 'POST', mode: 'no-cors',
  headers: { 'Content-Type': 'text/plain' }, body: 'x'
})
```

The Network tab shows **403** (`Origin not allowed.`) in the current code. In Network
details for a normal app request, look for `Access-Control-Allow-Origin: app://lily` only
on allowed origins; an evil-origin request has no such header. (The Console cannot read the
blocked response body because `no-cors` gives an opaque response — that is exactly the
browser isolation working. Before the fix, that same call to `/api/persona` with an empty
prompt was a 200 and wiped her personality.)

#### D. Intercepting proxies and API clients (visual, repeatable)
- **OWASP ZAP** (free, open-source): put `http://127.0.0.1:3001` in the target, run a
  **passive/baseline scan** first (not active attack mode against your real data), and use
  the **Manual Request Editor** to tweak `Origin`, `Content-Type`, `Authorization`, and
  paths like `/api/avatar?name=../data/persona.json`. ZAP will flag missing headers and
  CORS observations; read them against §7.3–§7.4 (some are expected, like preflight 204).
  If you want an **active** scan, spin up a disposable backend on another port with temp
  files (the suite's own pattern) — never point active attacks at the live data.
- **Burp Suite Community Edition**: configure your browser to `127.0.0.1:8080`, intercept a
  loopback chat request (`http://127.0.0.1:3001`), send it to **Repeater**, then edit one
  header at a time: add `Origin: https://evil.example` (expect 403 on POST), change
  `Content-Type` to `text/plain` (expect 415), try
  `GET /api/sfx/giggle?voice=../../data/persona.json` (expect 400). Do **not** try to
  intercept the phone's HTTPS door with Burp: the app pins `@raw/lily_cert` and trusts no
  user-installed CA, so interception fails — that refusal is the feature working. Stop the
  proxy when done.
- **Postman** or **Insomnia**: save an environment with `baseUrl` and a secret variable
  for the token (mark it "secret" so it is not shown in screenshots), build a small
  collection for 401/403/415/400 cases, and add test scripts like
  `pm.test('no token -> 401', () => pm.response.to.have.status(401))`. Good for repeating
  the same manual checks after future changes.

#### E. Network eyes: nmap + Wireshark (+ PowerShell)
- **nmap** from another device on your home Wi-Fi (only your own PC):
  `nmap -Pn -p 3001,3443,11434 192.168.1.50` → 3001 **closed/filtered** (loopback-only),
  3443 open only in phone mode (HTTPS), 11434 **closed/filtered** (Ollama is loopback-only).
  Add `-sU -p 51820` if WireGuard is running to see its UDP port; it should not answer
  unauthenticated packets meaningfully.
- **Wireshark** on the PC's Wi-Fi adapter: filter `tcp.port == 3443 && ip.addr == 192.168.1.50`
  while the phone talks over the home-Wi-Fi fallback (yellow link light) → you will see the
  TLS handshake followed by **ciphertext**, not message text and not the Bearer token (D19).
  Without a way to decrypt TLS on the PC, the payload stays opaque. Then bring WireGuard up
  and capture `udp.port == 51820` → WireGuard ciphertext wrapping that same TLS traffic
  (double-encrypted on the tunnel path). If you want to compare plaintext for contrast, the
  only plaintext leg left is loopback (`127.0.0.1:3001`), visible on the Npcap loopback
  adapter — and it never touches Wi-Fi. Capture your own traffic only; delete captures when
  done.

#### F. Android / APK inspection (phone side of the review)
- **Android Studio → Build → Analyze APK…** on
  `E:\Projects\lily-pocket\app\build\outputs\apk\debug\app-debug.apk`: inspect the manifest
  (only `INTERNET` + `RECORD_AUDIO`, `allowBackup=false`, `networkSecurityConfig`) and the
  bundled `network_security_config.xml` (cleartext false everywhere; trust-anchors only
  `@raw/lily_cert`; no `system` / `user` CAs; domain-config for `10.66.0.1` + `192.168.1.50`)
  and the bundled public certificate `res/raw/lily_cert.der` (check its SANs with
  `keytool -printcert -file ...` or Android Studio's APK analyzer; it contains `10.66.0.1`,
  `192.168.1.50`, plus loopback SANs for local smoke tests; it contains **no private key**).
- **jadx-gui** or **apktool** on the same APK: search for `192.168.1.50`, `3443`, and the
  token in `LilyConfig.kt` — this demonstrates F1 with your own eyes and is the honest
  reason the publish README must call it a personal debug build until the pairing screen
  exists. Also confirm the app has no analytics/network SDKs. You can extract the public
  certificate and confirm there is no `lily-server.pfx` anywhere in the APK.
- **Android Studio Network Inspector** (with the app running on the phone) shows every
  request going only to `https://10.66.0.1:3443` / `https://192.168.1.50:3443`; `adb shell
  dumpsys package dev.lily.pocket | Select-String permission` lists granted permissions.
- **From the phone's own shell (optional):** push the public PEM (`tunnel/tls/lily-cert.pem`)
  to `/data/local/tmp/lily-cert.pem` and run
  `curl --cacert /data/local/tmp/lily-cert.pem https://192.168.1.50:3443/api/persona` → 401,
  while the same command without `--cacert` fails with a self-signed certificate error and
  `curl http://192.168.1.50:3001/api/persona` fails to connect. Remove the temp PEM when done.

#### G. Supply chain, source hygiene, and secret scanning (before publish)
- **npm audit:** `cd E:\Projects\lily-desktop; npm audit; npm audit --omit=dev; npm outdated`
  — current result is **0 vulnerabilities**. Run again on publish day; keep lockfiles
  consistent.
- **gitleaks** or **trufflehog** over the repo before the first push (both are free CLI
  tools): they scan for tokens/keys in files and git history. The suite statically checks
  `.gitignore`, but a secret scanner is the independent second check. (Remember the token
  appears in exactly three files — `start-lily-phone.ps1`, `LilyConfig.kt`, and the private
  `RESUME-HERE.md` — never in docs, tests, or commit messages. `RESUME-HERE.md` is private
  and must not be published; the launcher + README token story is part of publish cleanup.
  Also never publish `tunnel/` (WireGuard keys + TLS private key/passphrase), `data/`,
  `models/`, `tts-env*/`, or generated `res/raw/lily_cert.der`; all are gitignored.)
- **Pinning sanity check:** `C:\Program Files\Eclipse Adoptium\jdk-21.0.13.10002-hotspot\bin\keytool.exe -printcert -file E:\Projects\lily-desktop\tunnel\tls\lily-cert.der` shows the certificate's SANs and validity; compare its SHA-256 fingerprint with `res/raw/lily_cert.der` — they must match.
- **Semgrep** (optional, free rules): `semgrep --metrics=off --config auto
  E:\Projects\lily-desktop\backend` for JavaScript/Express patterns (the `--metrics=off`
  keeps telemetry off). **Node syntax check:** `node --check backend/server.js` and
  `node --check src/main.js`.
- **Manual seams worth grepping after any change:** `grep` for `app.use(express.json`,
  `res.setHeader('Access-Control-Allow-Origin'`, `child_process`, `eval(`, `innerHTML`,
  `window.open`, `shell.openExternal` — quick review triggers, not proof on their own.

### 7.7 Q&A — the developer's questions during the audit

*These are the real questions that came up while we were attacking Lily's backend — recorded
the way they were asked, with the evidence-based answers. Future readers (and future me)
can follow the reasoning without re-deriving it. The short version: the backend's worst
failure modes were **her data and her API**, never **the PC itself**.*

**Who we pretended to be (the threat actors we modeled):**

| Attacker | What they can reach | Our verdict |
|---|---|---|
| A website you visit in your browser | `127.0.0.1:3001` via simple requests (no token needed — D2) | Blocked by Origin + Content-Type guards (F10) |
| A device on your home Wi-Fi | `https://192.168.1.50:3443` over **HTTPS** (pinned certificate) | TLS to the pinned cert + 401 wall; a Wi-Fi sniffer sees ciphertext only (D19 resolved F5) → API access only with the token, which is never on the wire except inside TLS |
| A stranger on the internet | Nothing — neither 3001 nor 3443 is port-forwarded; only WireGuard UDP 51820 if the owner sets it up | Nothing exposed; 11434 is loopback-only; unpublished WireGuard packets are dropped |
| Someone who steals the phone and extracts the bundled cert + APK | The **public** certificate is not a secret; the embedded token (F1) is | Publish gate: pairing screen + token rotation before a public APK |
| A poisoned document / model / voice file | The parsers (PDF/DOCX/WAV/GGUF) | Bounded where Lily controls it; native-parser CVEs are the honest caveat |
| Malware already running as you on the PC | Everything you can | Out of scope — it can edit `server.js` directly |
| The model itself (prompt injection) | Its output channels: text, voice, memory, clipboard | Inert text only — no tool loop to turn words into actions (F15) |

---

#### Q: "None of these vulnerabilities let an attacker get into my PC itself, right? The backend runs on the PC locally."

**Correct — none of them gave an attacker a path to take over Windows.** Their worst
realistic impacts, ranked by finding: data change (F10 — wipe/edit her persona or
clipboard), resource use / availability (F11 — make the server buffer memory; F14 — CPU
spike from a zip bomb), log forgery (F12), or information exposure at most (F13/F17). No
file reads outside allowlisted folders, no arbitrary file writes, no code execution.

Why the backend doesn't hand over the PC:

- **No shell, no `eval`, no `child_process`, no SQL, no dynamic `require()`** in
  `backend/server.js`. Its write surface is six fixed data locations (`data/persona.json`,
  `data/clipboard.json`, `data/spontaneous.json`, `data/memory.json`, `data/diary.md`, and
  the giggle cache under a fixed folder with sanitized + hashed filenames) — no
  request-controlled path.
- **File/avatar/voice names** are validated against allowlists; path-traversal attempts are
  rejected (tested, F7). Attachments are parsed **in memory** and never written to disk.
- **Model output is only text** (and audio via TTS). No tool loop, no function calling, no
  execution primitive for prompt injection to hijack.
- **The backend runs as your normal Windows user**, not Administrator/SYSTEM — even a
  hypothetical crash or compromise isn't OS-level. Don't launch Lily elevated.

**Honest caveats (outside this pass):** (1) a memory-safety bug in a native parser
(ffmpeg/PyAV, faster-whisper, `pdf-parse`, DOCX/GGUF) triggered by a crafted file could in
theory run code inside that parser process — see the parser-CVE question below;
(2) **F5 is closed** — the LAN fallback is HTTPS with the pinned certificate since D19, so
a Wi-Fi sniffer no longer reads the token or chat; (3) F1 (token embedded in the APK/launcher)
is still a publish-gate item: it grants API access to someone who has your phone/APK and can
reach your LAN or tunnel. TLS does not change that — it protects the wire, not the endpoint.

#### Q: "So there's no command-and-control or injection that could spawn a new process? A hacker can't 'lily-pad' from the backend to start another program — like netcatting over, sending files, and executing them later?"

**No — there is no remote command execution, command-and-control, or "drop a file and run
it" path through the API.** Every process launch in Lily is hardwired; request fields cannot
influence *what* gets executed. Evidence from the code (re-verified before writing this):

| Where | What starts | Can a caller influence it? |
|---|---|---|
| `backend/tts.js` | TTS worker: `spawn(this.python, [this.script])` | **No.** `python` + `script` come from a fixed 2-entry registry (`pockettts`, `chatterbox`). A request's `engine` string is matched against that registry; unknown engine → 400. No shell; text/voice travel over **stdin as JSON lines**. |
| `backend/tts.js` | Engine probe `spawn(def.python, ['-c', 'import importlib.util…'])` | **No.** Constant argv; `importName` is hardcoded per registry entry. |
| `backend/stt.js` | Speech worker: `spawn(PYTHON, [WORKER])` | **No.** Both are fixed paths (venv Python + `stt_worker.py`); audio arrives over stdin as base64 JSON. |
| `backend/tts_worker.py` | `subprocess.run([ffmpeg, '-v','error','-i', path, …])` | **No.** List arguments, **no `shell=True`**. `path` comes from `resolve_voice()`, which rejects anything where `Path(v).name != v` and only accepts a filename that actually exists in the local `voices/` folder; `/api/speak` also checks the voice against the real list first. |

A repo-wide search confirms **zero** uses of `shell: true` / `shell=True`, no `execSync`,
no `eval(`, no `new Function`. `server.js` has no `child_process` at all, Electron's
`src/main.js` has no `spawn`/`exec` at all, and the backend writes **no** Startup folder
items, registry Run keys, or scheduled tasks.

**"Send files to execute later" has no landing spot:**

- **Attachments (`+`)** — bytes + name, parsed in memory (text, PDF, DOCX/ODT, images),
  sanitized name, caps enforced; **never written to disk, never executed**. No endpoint
  saves an upload anywhere.
- **Audio (`/api/transcribe`)** — decoded in memory (WAV) or written to a **server-chosen
  random temp file** (`tempfile.mkstemp(prefix="lily_stt_")`, fixed extension from a MIME
  lookup table), read as audio, then `unlink`ed in a `finally` block. The attacker can't
  name the path, and nothing executes it.
- **Electron** — all four windows are sandboxed, deny popups, and are locked to their local
  page. No `shell.openExternal`; `shell.openPath` is called only on two fixed constants
  (voices folder, diary file) from menu clicks. Model/note text renders via `textContent`
  (`innerHTML` is only used as `= ''` to clear a list).

**What a caller *can* trigger** is those fixed workers starting as part of normal work —
asking `/api/speak` means "run the voice feature," not "run my program." It's the
equivalent of a print button starting the print spooler. And prompt injection has no tool
loop to turn words into process launches.

**The one theoretical route from a file to code running on the PC** is a memory-safety bug
in a native parser (see next question) — that's parser exploitation, not Lily being told to
run a command, and it's how every app that opens documents/media is exposed.

#### Q: "Could a malicious website really wipe her personality just by me visiting it?"

**It could before the fix — that was F10, and we proved it by replaying the attack.** Because
loopback is token-exempt by design (D2), a page could send a simple `text/plain` POST that
needs no CORS preflight (CORS stops *reading* a response, never *sending* a request). The
pre-fix baseline returned **200**, prompt `"The real personality prompt."` → `""`, and
temperature `0.7` → `null` — silently wiped. The same trick could rewrite the clipboard or
trigger TTS warm-up / spontaneous polling. Now: foreign `Origin` → **403**; a JSON endpoint
without `application/json` → **415**; `Origin: null` (sandboxed iframe / local file) →
403; native no-Origin callers (phone, curl, Electron main) unchanged. Replayed after the
fix: 403 and state untouched.

#### Q: "Can a poisoned PDF, DOCX, WAV or GGUF file execute code on the PC?"

**Not through Lily's logic** — the file is data; no filename becomes a command, no
attachment is saved and run. **But** PDF/DOCX/audio/GGUF parsing happens inside third-party
native parsers (`pdf-parse`, zlib/xml parsing, PyAV/ffmpeg, faster-whisper/CTranslate2,
Ollama/llama.cpp). A crafted file that exploits a memory-safety CVE in one of those could
theoretically run code **inside that parser process** as your user. That is the honest
remaining input surface: Lily's own bounds are tested (65 MB zip bomb rejected, 26 MB
single-file cap, 40 MB aggregate, 6 files, 8 images, data-URI stripping, invalid base64
dropped), but `npm audit` covers only the Node dependencies — not Python, ffmpeg, or
Ollama. Mitigation = update hygiene (keep Ollama, the Python venvs, and ffmpeg current)
and only open files/voice clips from people you trust. Do not run Lily elevated.

#### Q: "What if someone on my Wi-Fi knows the password — or is sniffing the traffic?"

**Since D19 (2026-12-25 late), both paths are encrypted.** With WireGuard off at home the
phone falls back to `https://192.168.1.50:3443` using the pinned self-signed certificate —
a sniffer on the Wi-Fi sees TLS ciphertext, not message text, voice, or the Bearer token.
A device presenting any other certificate (even a "valid" public one) is rejected at the
handshake because the phone trusts **only** `@raw/lily_cert`; cleartext HTTP is disabled
everywhere in `network_security_config.xml`. The link light still shows **yellow** on the
home-Wi-Fi fallback because that path is not inside the WireGuard tunnel (no NAT
traversal / remote reach), not because it is plaintext; when WireGuard is up, traffic is
double-encrypted (WireGuard + TLS) and the light turns green. The owner's own eyes test:
WireGuard off → yellow + chat works; WireGuard on → green + chat works. This was F5 —
now **resolved**. See §8 for the full HTTPS pass.

#### Q: "So what *can* someone with the token actually do?"

Use Lily's API as if they were the phone: `/api/chat` (talk to the model; her replies can
become memory facts / `[NOTE:]` clipboard entries), `/api/speak` and `/api/transcribe`
(consume GPU/CPU — voice synthesis and speech recognition), read/write
`/api/persona`, `/api/clipboard`, `/api/journal`, and list voices/avatars/models. That's
**data and compute abuse**, not command execution: no shell, no arbitrary file write, no
persistence, no ability to install or launch anything. Rotation is the response: change
`LILY_REMOTE_TOKEN` in the launcher, update `LilyConfig.kt`, rebuild/reinstall the phone
app, restart the backend.

#### Q: "Can a poisoned document or message make her do something later — like a sleeper command?"

Only through the same inert channels she already writes to: **memory facts** and, since the
clipboard feature, `[NOTE: ...]` clipboard entries (F15). A crafted document can try to
steer the model into writing a note; that note then rides in every future prompt. We
verified the bounds and the residual explicitly: notes are plain local JSON, max **100
notes × 500 chars**, deduped, newest first, markers stripped from replies, rendered with
`textContent`, visible and deletable by you in seconds. There is **no tool loop, no
shell/eval/child_process** for a note to trigger. The blast radius of prompt injection
equals the blast radius of the output channel — here, text and voice. Worst case is
**persuasion in a later conversation**, not compromise. Response: open the clipboard panel
or desktop window and delete anything you didn't ask for. (A future provenance tag or
"notes she wrote" indicator is post-publish polish.)

#### Q: "Can someone brute-force or guess the token? There's no rate limiting, right?"

Correct, there is no rate limiting (F4, accepted). The token is 96 bits of randomness
(24 hex chars), so guessing it is ~1 in 7.9 × 10²⁸ per try — infeasible regardless of
request rate. The comparison is `===` (not constant-time), which is documented as
accepted: a timing side-channel on a 96-bit random string is not a practical attack. When
the WireGuard tunnel is on, unauthenticated packets are dropped at the VPN layer before
HTTP. Spoofed proxy headers (`X-Forwarded-For`, etc.) are not trusted — tested.

#### Q: "What if I forget to set the token — does the backend leave everything open?"

No — **fail-closed** (F11/D15/D19). With no token set, the backend binds **127.0.0.1:3001
only** (plain HTTP for the desktop): a LAN caller gets connection refused on both 3001
and 3443 (proven with a no-token second instance in the suite), while loopback still works
as the desktop needs. With a token set it additionally opens **HTTPS on `0.0.0.0:3443`**
using the certificate in `tunnel/tls/`, and non-loopback callers must present the token —
verified live: `https://192.168.1.50:3443` without a token → 401, with token → 200, plaintext
`http://192.168.1.50:3001` → connection refused. If the certificate file is missing, corrupt,
or the passphrase is wrong in token mode, the backend **exits** instead of falling back to
plaintext (suite check + fail-closed proof).

#### Q: "Is Ollama exposed, or could the backend be tricked into fetching something?"

No. `netstat` shows Ollama on **127.0.0.1:11434 only** — the LAN and internet cannot reach
it; `nmap` from another home device should show 11434 closed/filtered. There is no
request-controlled outbound fetch in Lily: `OLLAMA_URL` is fixed at startup and model names
go into a JSON body, not a URL; there is no `/api/pull` usage. The suite's mock-Ollama
checks prove model names cannot alter the destination (no SSRF).

#### Q: "What about the new personality and clipboard windows — could model text run something in the desktop app?"

That was F16: both windows already had `contextIsolation` and no Node integration, but
relied on Electron's default sandbox and lacked popup/navigation locks. Now all four
`BrowserWindow`s explicitly set `sandbox: true`, deny `window.open` via
`setWindowOpenHandler(() => ({ action: 'deny' }))`, and lock `will-navigate` to their own
local page; each preload exposes exactly two narrow IPC calls and never raw `ipcRenderer`.
Text from the model or notes is set with `textContent`. Static checks cover all four
windows and both preloads; **restart Lily Desktop once** to load the new `main.js`, then
confirm the two windows still open and save.

#### Q: "How do I know the tests aren't just green checkmarks that always pass?"

Three ways: (1) **The attacks were replayed against the pre-fix code first** — the baseline
copy in §7.2 actually got the persona wiped, the CORS header granted, the 400 parser leak,
the forged log line, and the Express fingerprint; those same attacks now fail. (2) **Each
run is hermetic** — disposable backend on a free port, fresh random token, temp data files,
mock Ollama; the real backend/data/logs are untouched, and a failure prints the reason and
exits non-zero. (3) **It is falsifiable** — delete a guard in `server.js` (say, the auth
check or the `logSafe()` call) and the matching check turns red; that's your proof the
suite tests behavior, not its own assumptions.

#### Q: "What did we *not* test — so we don't oversell this?"

Actual GPU TTS synthesis, the phone's Compose UI/DOM, real WireGuard handshake/crypto in
the automated suite (app-level checks only — the tunnel itself was verified separately on
the real phone, including the live HTTPS probes and the owner's eyes test in §8.2),
Electron runtime behavior beyond static config checks, active vulnerability scans
(ZAP/Burp), fuzzing beyond zip-bomb/base64/path cases, concurrency/race stress, OS
hardening, physical device access, certificate revocation/rotation automation, or supply
chain beyond `npm audit` (which also doesn't cover Python/native parsers or pin Python
dependencies — see A03 in §8.3). This is a targeted, reproducible proof of the specific
attack classes in §7.3 and §8 — not a certification. Full list in §7.4.

---

**Attack ideas we thought of and tried — the quick index:**

| Situation we tried | Result | Proof |
|---|---|---|
| Foreign site sends `no-cors` `text/plain` POST `/api/persona` `{"prompt":""}` | Pre-fix: **persona wiped** (200). Now **403**, untouched | F10, baseline replay |
| Bodyless / urlencoded / multipart POST with foreign Origin | 403 | F10 |
| No Origin, wrong Content-Type (`text/plain`, `application/x-www-form-urlencoded`, `multipart/form-data`) | 415 (JSON endpoints require `application/json`; `/api/transcribe` exempt) | F10 |
| `Origin: null` (sandboxed frame / local file), `app://lily.evil.example` | 403 | F10 |
| `Origin: app://lily.evil.example` GET (CORS read) | Pre-fix: header granted. Now no `Access-Control-Allow-Origin` | F13, baseline replay |
| Evil-origin `OPTIONS` preflight | 204 empty body, no `Access-Control-Allow-Origin` | §7.4 |
| Spoofed `X-Forwarded-For` / `X-Real-IP` to look loopback from LAN | 401 (not trusted) | 401 wall |
| Wrong / truncated / extended / misplaced token on all 17 endpoints | 401 | 401 wall |
| No token set at all (misconfiguration) | Binds `127.0.0.1` only; LAN refused | F11/D15 |
| Malformed JSON from LAN without token | Pre-fix: 400 parser error. Now **401** | F11, baseline replay |
| 66 MB unauthenticated body (headers-only probe) | **401** from headers alone; body never read | F11 |
| 66 MB authenticated body | 413 JSON `{error}` | F11 |
| Path traversal in avatar / voice / giggle name (`../data/persona.json`, encoded variants) | Rejected (400) | F7 |
| 65 MB zip-bomb DOCX; 26 MB single file; 6-file cap; 40 MB aggregate; 8-image cap | Rejected / capped as designed | F14 |
| Filename with newline or `../` in attachment | Sanitized; one log line with name/kind/chars only; content never logged | F12/F2 |
| Newline in TTS `engine` / chat `model` | Pre-fix: forged `[BACKEND] Speak FORGED_LINE_BY_ATTACKER` line. Now one sanitized line | F12, baseline replay |
| Log canaries (persona, clipboard, message, reply, spoken text, attachment content, token) | Absent from stdout+stderr; counts/kinds markers present | F2 |
| Document tries to steer model into `[NOTE:]` clipboard persistence | Note saved as inert text; bounded, visible, deletable, `textContent`; accepted residual | F15 |
| Server response headers | Pre-fix `X-Powered-By: Express`, no nosniff/no-store. Now clean | F17, baseline replay |
| Process-spawn review ("lily-pad" / C2) | Only fixed TTS/STT workers + ffmpeg list-args; no `shell:true`, no `eval`, no `child_process` in `server.js`, no spawn in Electron main | Q&A above, code review |
| Startup / registry / scheduled-task persistence | No such writes anywhere in backend | Q&A above, code review |
| LAN plaintext `http://192.168.1.50:3001` after D19 | Connection refused (no LAN HTTP listener) | §8, D19 suite check |
| LAN/tunnel HTTPS without token / with token | 401 without, 200 with; untrusted client rejected at TLS | §8, live + suite |
| HTTPS with a trusted cert but the wrong hostname | Rejected (`ERR_TLS_CERT_ALTNAME_INVALID`) | §8, suite |
| Token mode with missing/corrupt cert | Process exits; no HTTP or HTTPS listener on the LAN | §8, suite |
| Android static pinning / cleartext policy | Cleartext false everywhere, trust only `@raw/lily_cert`, URLs `https://…:3443`, no `http://` in Kotlin | §8, suite |
| Phone `curl` with the public cert / without it / plaintext | 401 / TLS failure (exit 60) / connection refused (exit 7) | §8.2, live phone proof |

### 7.8 Ground rules when you test Lily yourself
1. **Destructive attacks belong on the disposable suite**, not on the live app. The suite
   creates and deletes its own temp data. If you manually test a mutating endpoint
   (`POST /api/persona`, `/api/clipboard`, `/api/journal`, `/api/chat` with a real prompt,
   `/api/tts/warm`, `/api/spontaneous`), back up `E:\Projects\lily-desktop\data\` first —
   or use the non-mutating probes above.
2. **Never expose ports 3001, 3443, or 11434 to the internet** and never port-forward
   them; 3001 is loopback-only by code, 3443 is for your private LAN/tunnel, and the only
   internet-facing plan is WireGuard's UDP port, which fails dark (see §5).
3. **Treat the token like a house key:** load it into a variable, never into a screenshot,
   issue, or public repo. Rotation = change `LILY_REMOTE_TOKEN` in the launcher, update
   `LilyConfig.kt`, rebuild/reinstall the phone app, restart backend. Treat
   `tunnel/tls/` (private key + passphrase) as the lock itself — never copy, commit, or
   share it; only the public `lily-cert.der` belongs in the phone app.
4. **Stop proxies/captures when done** (ZAP, Burp, Wireshark) and close any extra backend
   instance you started. Only scan/capture devices and networks you own.
5. **After changing security code, run `npm test` again** and add one new check per new
   behavior — the suite is the memory of this section.

*Recorded 2026-12-25, Christmas evening — the freeze held: no features, only hardening,
proofs, and the notes to review them.* 🔒

---

## 8. The HTTPS pass — D19, F5 resolved, and the final OWASP Top 10:2025 scorecard (2026-12-25 late night)

### 8.1 What changed and why

The hardening pass (§7) closed the CSRF, parser-ordering, logging, CORS, and Electron
window gaps. One honest finding was left open: **F5** — when WireGuard was off at home,
the D13 fallback sent chat, voice, uploads, and the pairing token across home Wi-Fi as
plain HTTP. WireGuard protects the tunnel; it does nothing for the LAN fallback.

**D19 — the fix:** plain HTTP is now loopback-only (`127.0.0.1:3001`, desktop/scripts/tests
unchanged). When `LILY_REMOTE_TOKEN` is set, the backend also opens **HTTPS on
`0.0.0.0:3443`** using a self-signed certificate:

| Piece | Where | Why |
|---|---|---|
| Private key + passphrase | PC only, `lily-desktop/tunnel/tls/` (`lily-server.pfx`, `passphrase.txt`), gitignored | The key never leaves the PC; the passphrase is 48 random hex chars |
| Public certificate | PC `tunnel/tls/lily-cert.der` + phone `res/raw/lily_cert.der` | Sharing the public half is safe; it is the "who to trust" anchor |
| Certificate shape | RSA-2048, SHA-256, 10-year validity, CA:TRUE (own anchor), EKU serverAuth, SANs `10.66.0.1`, `192.168.1.50`, `127.0.0.1`, `localhost` | Hostname verification works on both phone doors; loopback SANs let local smoke tests use the same cert |
| Generator | `lily-desktop/scripts/generate-tls-cert.ps1` (PowerShell 5.1 PKI) | One command per PC; no openssl dependency; removes the temp cert from the user store afterwards |
| Phone trust | `network_security_config.xml`: `cleartextTrafficPermitted="false"` everywhere; trust-anchors **only** `@raw/lily_cert`; domain-config for `10.66.0.1` + `192.168.1.50`; no system or user CAs | The phone refuses any server that isn't your PC, even one with a "real" public certificate |
| Phone URLs | `LilyConfig.kt`: `https://10.66.0.1:3443` (preferred, green) and `https://192.168.1.50:3443` (home-Wi-Fi fallback, yellow) | Both doors encrypted; the light still tells you which door you're on |
| Fail-closed | Missing/corrupt PFX, wrong passphrase, or HTTPS bind error in token mode → backend exits | Never silently fall back to plaintext |
| Firewall | Inbound Allow TCP 3443, **Private profile only** (rule `Lily phone door (HTTPS 3443)`) | LAN-only door; no public profile, no port forward |
| Desktop | `http://127.0.0.1:3001` unchanged; CSP `connect-src localhost:3001` unchanged | The PC-to-own-backend hop never leaves the machine |

Why a self-signed certificate instead of Let's Encrypt or a public CA: a home PC on a
private LAN/tunnel has no public domain name; a public CA would add an external dependency,
account, and renewal cycle for a link only this phone uses — and would let *any* publicly
trusted certificate satisfy a generic HTTPS client. Pinning one exact certificate is
stricter than the public CA system here (trust one key, not ~150 organizations), adds
zero npm dependencies (`node:https` is built in), and keeps the desktop path untouched.

**Files touched:** `backend/server.js`, `scripts/generate-tls-cert.ps1` (new),
`scripts/security-test.mjs`, `start-lily-phone.ps1`, `.gitignore`; pocket:
`LilyConfig.kt`, `LilyApi.kt` (comment), `network_security_config.xml`,
`AndroidManifest.xml` (comment), `.gitignore`, generated `res/raw/lily_cert.der`.

### 8.2 Live proof (measured, not assumed)

- **Suite:** `npm test` → **76 passed · 0 failed · 0 skipped**; `npm run
  test:security:quick` → **71 passed · 0 failed · 5 skipped** (the 5 giant-upload checks).
  The suite generates its own throwaway certificate into a temp folder for each run and
  never reads the real `tunnel/tls/` key.
- **Live backend (phone mode):** PID 300 — HTTP `127.0.0.1:3001` only, HTTPS `0.0.0.0:3443`;
  `backend-out.log` clean, `backend-err.log` empty; loopback `/api/health` 200.
- **Live probes from the PC (against the real certificate):** LAN/tunnel HTTPS without
  token → **401**; with token → **200**; plaintext `http://192.168.1.50:3001` →
  **ECONNREFUSED**; client that does not trust the certificate →
  `DEPTH_ZERO_SELF_SIGNED_CERT`.
- **Phone-side `curl` over home Wi-Fi (real handset):** `https://192.168.1.50:3443` with the
  public cert → **401** (connect 18.3 ms, TLS appconnect 36.2 ms, total 47.5 ms); same URL
  without `--cacert` → SSL self-signed failure (exit 60); `http://192.168.1.50:3001` →
  connection refused (exit 7); tunnel IP `10.66.0.1:3443` timed out (exit 28) only because
  WireGuard was off on the phone at that moment.
- **PC-side TLS overhead:** full TLS handshake + 401 response ≈ **3.5–3.7 ms** average
  (median ≈ 3.5 ms, p95 ≈ 3.8–4.0 ms) across LAN and tunnel addresses, 25 samples each.
  Dwarfed by Ollama/Chatterbox responses (seconds); desktop path unchanged (no TLS on
  loopback).
- **Phone build:** `app-debug.apk` 21,122,334 B rebuilt with `res/raw/lily_cert.der`,
  installed and launched cleanly (no SSL/crash logcat errors).
- **Owner's eyes test (the verdict that counts):** WireGuard **off**, at home on Wi-Fi →
  **yellow** light and chat works; WireGuard **on** → **green** light and chat works.
  Both doors functional end-to-end on the real phone.
- **Firewall:** `netsh advfirewall firewall show rule name="Lily phone door (HTTPS 3443)"`
  → Enabled Yes, In, Private, LocalPort 3443, Allow.

### 8.3 OWASP Top 10:2025 — final scorecard

| # | Category (2025) | State | Evidence / honest caveat |
|---|---|---|---|
| A01 | Broken Access Control | 🟢 | 17 endpoints behind the token on non-loopback; loopback exemption (D2) now guarded by Origin + JSON Content-Type (F10) and exact CORS (F13); path traversal rejected; fail-closed bind (F11/D15); phone doors HTTPS + token. Residual: single static embedded token (F1) is the publish-gate item; loopback/dev CORS exemptions are documented, deliberate, and tested. |
| A02 | Security Misconfiguration | 🟢 | 76-check suite; no `X-Powered-By`/nosniff/no-store (F17); cleartext disabled everywhere on Android; **trust only the pinned cert** (no system/user CAs); 3443 binds LAN only in token mode and only Private-profile firewall; Ollama loopback-only; missing cert exits. Post-publish: phone-side cert rotation/pairing UX. *(Was 🟡 before D19 because of the plaintext LAN fallback.)* |
| A03 | Software Supply Chain Failures | 🟡 | Node side strong: `package-lock.json`, `npm audit` 0 vulnerabilities / 91 packages, minimal dependency set, vendored avatar assets. Python side improved 2026-12-25: frozen exact-version captures added in `lily-desktop/requirements/` (`tts-chatterbox.txt` 114 pkgs / Python 3.11.9, `stt-whisper.txt` 56 pkgs / Python 3.12.16) with official sources documented in `requirements/README.md`. Remaining honest gap: those are version pins, not hash-locked builds; native binaries (ffmpeg/PyAV, faster-whisper/CTranslate2) and model weights (Ollama GGUF, Whisper, Chatterbox) are trusted by official provenance, not checksummed; no automated CVE scanner watches Python. |
| A04 | Cryptographic Failures | 🟢 | In transit: TLS on both phone doors with a pinned self-signed RSA-2048/SHA-256 cert + hostname verification; WireGuard preferred (double encryption on the tunnel); no cleartext LAN path; loopback HTTP stays local-only. At rest: data is local files, no cloud; token 96 bits random; passphrase 48 hex chars in gitignored `tunnel/tls/`. Residual: no automatic cert rotation/revocation (10-year cert, single-owner home server; rotation documented), traffic metadata not hidden. |
| A05 | Injection | 🟢 | No shell/`eval`/`child_process` in `server.js`; fixed-argv workers, `shell=False`, list-arg ffmpeg; validated allowlists and sanitized filenames; attachment parsing in memory with hard bounds; log-injection sanitized (F12). Residual: native parser CVEs (ffmpeg/PyAV/Whisper/pdf-parse/Ollama) are outside the Node suite — update hygiene + trusted files. |
| A06 | Insecure Design | 🟢 | Threat model written before/alongside code (this doc, D1–D19); SSRF impossible by design; loopback-first; desktop independent of phone; single-owner home-server assumptions stated; every tradeoff logged. Accepted by design: loopback exemption (D2), D13 dual-path (now both HTTPS), D15 bounds, no alerting (A09). |
| A07 | Authentication Failures | 🟢 | 96-bit random bearer token, non-loopback requests only; 24 hex chars (F1 publish gate noted); spoofed proxy headers ignored; wrong/truncated/extended/misplaced tokens → 401 across all 17 endpoints; no rate limiting (F4) is mathematically acceptable at 2⁹⁶ and documented. Residual: no pairing UX yet (same F1). |
| A08 | Software & Data Integrity Failures | 🟢 | Lockfile + `npm audit` for Node; Electron windows sandboxed, popups denied, navigation locked, contextIsolation + narrow preloads (F16); phone pins its TLS peer by certificate (`@raw/lily_cert`), so a tampered server is refused; response hygiene; no remote code or CDN; model output inert text (F15 bounded). Residual: downloaded model/voice weights are trusted by provenance, not hash — document official sources. |
| A09 | Security Logging & Alerting Failures | 🟡 (accepted residual) | Logging: content-free by default (`LILY_LOG_CONTENT` off; F2 canaries), injection-safe (F12), local and bounded. Alerting: none by design — zero telemetry/cloud is the product promise; a failed token try is just a 401. Owner reviews `backend-out.log` / `backend-err.log`. Unknown behavior is visible in `backend-err.log`. |
| A10 | Mishandling of Exceptional Conditions | 🟢 | Fail-closed everywhere: no token → loopback only; missing/corrupt cert or bind failure → process exits; auth before body parser (F11) so giant/malformed bodies get 401 not 400/413; bounded parsers (F14: zip bomb, file cap, aggregate cap, image cap, clean-base64); JSON 413 for oversized authed bodies; graceful shutdown closes both servers; startup logs explain mode. |

**Single points of failure, ranked honestly:** (1) the **single static embedded token**
(F1) — rotate before publishing any APK/repo that ships the live launcher; the future
pairing screen is the real fix; (2) the **Python/native/model supply chain** (A03) —
version-pinned Python requirements + official sources are now documented
(`lily-desktop/requirements/`); what remains is hash-locking and a Python CVE scanner;
(3) the **single home PC brain** — local-first by design, so backup `data/` +
`tunnel/` and document recovery; (4) **no alerting** (A09) — accepted for a
privacy-first personal server, not a network service.

### 8.4 Plain-English security cheat sheet

*For the owner (and any reader) who wants the vocabulary without the jargon. Every term
here maps to a decision in `SECURITY-DECISIONS.md`.*

| Term | Plain meaning | In Lily |
|---|---|---|
| **Token** | A long random password the phone shows on every request. | 24 random hex chars, set by `LILY_REMOTE_TOKEN`; lives in the launcher, `LilyConfig.kt`, and the private notebook. 96 bits — guessing it is hopeless (F4). |
| **Loopback** | The PC talking to itself (`127.0.0.1`). Never leaves the machine. | The desktop app and local scripts use `http://127.0.0.1:3001`; exempt from the token by design (D2) — which is why browser pages are blocked by the Origin/Content-Type guard (F10). |
| **LAN** | Your home Wi-Fi/Ethernet network — private to your house, but shared with every device on it. | The fallback door `https://192.168.1.50:3443` (yellow light). Encrypted since D19. |
| **HTTPS / TLS** | The padlock: the two ends agree on a secret key and encrypt everything after; nobody on the wire can read or alter it. | Node's built-in `node:https` on `0.0.0.0:3443` when a token is set. Loopback HTTP stays for local use. |
| **Certificate** | A signed "ID card" proving which server you're talking to. It carries the name(s) it's valid for (SANs) and a public key. | `lily-cert.der`: self-signed, RSA-2048/SHA-256, valid 10 years, names `10.66.0.1`, `192.168.1.50` (+ `127.0.0.1`, `localhost` for local tests). The **private key** (`lily-server.pfx` + passphrase) never leaves `tunnel/tls/`. |
| **Self-signed** | The certificate is signed by its own owner instead of a public authority. Normally browsers warn because they don't know the owner. | Fine here because the phone doesn't trust "authorities" at all — it trusts exactly this one certificate (pinning). No public CA, no renewal account, no third party. |
| **Pinning** | Telling the client "accept this exact certificate and nothing else." | `network_security_config.xml` trusts only `@raw/lily_cert`; a server with any other certificate (even a real public one) is refused at the handshake. |
| **Hostname verification** | Checking the name the server presents matches the address you dialed. | The cert carries both phone IPs; a cert trusted for `10.66.0.1` is rejected when dialing a different name (`ERR_TLS_CERT_ALTNAME_INVALID`, tested). |
| **Cleartext** | Unencrypted text — readable by anyone who can see the packets. | `cleartextTrafficPermitted="false"` everywhere on Android; plain HTTP listens on loopback only. F5 (plaintext LAN) is resolved. |
| **WireGuard** | A small VPN that makes an encrypted tunnel between the phone and PC with no open service ports (only UDP that silently ignores strangers). | Preferred path `https://10.66.0.1:3443` → green light. TLS sits inside the tunnel too, so it's double-encrypted. |
| **Firewall rule** | Windows deciding which programs/ports may accept inbound connections, and on which network types. | `Lily phone door (HTTPS 3443)`: TCP 3443, Node.js, **Private profile only**, inbound allow; no public profile. |
| **CSRF** | A trick where a malicious website makes your browser send a request to another service you're logged into. | F10: unsafe requests with a foreign `Origin` → 403; JSON endpoints demand `Content-Type: application/json` → 415 otherwise; `Origin: null` → 403. |
| **CORS** | The browser rule that lets one site read another site's response only if allowed. | Exact origin `/^app:\/\/lily$/i` (+ localhost dev); no wildcard, no prefix match (F13). |
| **Supply chain** | Everything your app trusts to build and run: packages, binaries, models, installers. | Node: lockfile + `npm audit` 0/91. Gap (A03): Python venvs, native binaries, and model weights are not pinned/hash-checked automatically — freeze requirements + official sources. |
| **Alerting** | Something that pings you when an attack or failure happens. | None — zero telemetry is the product promise (A09, accepted). Logs stay local and content-free; failed token attempts are just 401s. |
| **Exceptional condition** | A failure path (missing file, broken input, full disk, bad cert). | Fail-closed: no token → loopback only; missing/bad cert → exit; auth before body parsing (F11); bounded parsers (F14); clean JSON errors. |
| **Origin / Content-Type guard** | Checking the request's "return address" and format before acting. | The fix that closed F10 — see CSRF. |
| **Log injection** | Sneaking fake lines into a log file through user-supplied text. | `logSafe()` strips newlines/control characters (F12); logs carry counts/kinds, never content by default (F2). |

### 8.5 HTTPS questions, answered directly

**"Why is a self-signed certificate safe here? Everyone says self-signed is bad."**
Self-signed is only weak when the client blindly accepts *any* self-signed certificate.
Here the phone doesn't accept "any" — it accepts **exactly one** certificate baked into
the app (`@raw/lily_cert`), with hostname verification. That's stricter than trusting 150
public CAs: the only key that works is your PC's. The private key never goes to the phone
or the internet.

**"What happens if the certificate expires or my PC's LAN IP changes?"**
The certificate is valid ~10 years. If it expires, or the PC gets a new LAN IP (or you move
to a new PC), the phone would refuse to connect — a clear failure, not a silent downgrade.
Fix: run `scripts/generate-tls-cert.ps1 -Force` (it copies the new public cert to the
pocket app), rebuild and reinstall the APK, and restart the phone-mode launcher. The
generator takes `-LanIp` if the address changed. Documented limit: no automatic rotation or
revocation.

**"Why does the desktop still use plain HTTP?"**
Because loopback traffic (`127.0.0.1`) never touches a network interface — it's the same
PC talking to itself, and the Electron window's CSP is pinned to `localhost:3001`. Putting
TLS there would add certificate prompts to every local script and test for zero network
exposure. The desktop-to-backend link is unchanged.

**"Does HTTPS slow Lily down?"**
Measured: PC-side full TLS handshake + 401 ≈ **3.5–3.7 ms** average (p95 ~4 ms); phone-side
`curl` over Wi-Fi completed in **47.5 ms** total including a 36.2 ms TLS handshake. Lily's
replies take seconds (local LLM, GPU voice). Chat streaming uses one long-lived connection
after the handshake, so the cost is not paid per token. No new npm packages, no new
process, no GPU/RAM cost — Node's built-in `node:https`, same Express app.

**"If someone steals the public certificate from the APK, are we exposed?"**
No. The `.der` in the APK is the public half — it identifies the server, it can't
impersonate it or decrypt traffic. The secrets are the token (F1 — still embedded in the
APK, a publish-gate item) and the private key (`lily-server.pfx` + passphrase, PC-only,
gitignored).

**"What if an attacker on my Wi-Fi presents a 'valid' certificate for my IP?"**
The handshake fails. The phone trusts only `@raw/lily_cert`; a certificate from any other
CA — public or user-installed — is refused. Tested in the suite (untrusted cert →
`DEPTH_ZERO_SELF_SIGNED_CERT`; trusted cert with wrong name →
`ERR_TLS_CERT_ALTNAME_INVALID`), and on the real phone (`curl` without `--cacert` → exit 60).

**"What does the light show now?"**
Green = WireGuard tunnel + TLS (`https://10.66.0.1:3443`). Yellow = home-Wi-Fi fallback +
TLS (`https://192.168.1.50:3443`) — encrypted, just not tunneled. Red = neither door
answers. Both working paths were verified with the owner's eyes test on the real phone.

**"What's left before publishing?"**
The publish-gate items: rotate the live token and decide how the launcher/token story is
presented (F1); README/setup script polish; secret sweep; `npm test` green. Done already:
Python requirements frozen to exact versions + official sources (`requirements/`).
Still post-publish polish: hash-locking/CVE scanning for Python (A03), phone-side
pairing/cert rotation UX. The security work itself is complete for this release.

### 8.6 Status at the end of the HTTPS pass

✅ **76 / 76 suite checks pass** (71 / 71 on the quick run, 5 giant-upload checks skipped) ·
✅ **F5 resolved** — no plaintext LAN path · ✅ live phone verified on both doors (yellow +
green, owner's eyes) · ✅ phone `curl` proof (401 with pinned cert, TLS failure without,
plaintext refused) · ✅ TLS overhead measured (~3.5 ms PC-side) · ✅ `npm audit` 0
vulnerabilities / 91 packages · ✅ Python environments frozen to exact versions + official
sources (`lily-desktop/requirements/`, 258 pinned package lines across 3 workers) ·
✅ `setup-lily.bat` + certificate/firewall helpers added · ✅ READMEs, INSTALL, WIREGUARD,
CHANGELOGs updated · ✅ WAN IP / IPv6 redacted from public docs · ✅ pending work is the
F1 token rotation / publish mechanism and optional post-publish polish (hash-locked Python
builds, Python CVE scanning, pairing screen, desktop Electron restart check) — no known
open security defects in the Node backend or Android config.

### 8.7 Self-service WireGuard setup helper (D20, 2026-12-25 late night)

**What it is.** A guided helper so a new user can set up the green-light tunnel without
hand-editing keys: `lily-desktop\wireguard-setup.bat` -> `scripts\wireguard-setup.ps1`,
supported by `scripts\wireguard-install.ps1` (elevated), `scripts\wireguard-qr.mjs` and
the vendored MIT `scripts\vendor\qrcode-generator.js` (license text alongside it). The
plain-English walkthrough is [`WIREGUARD-SETUP.md`](WIREGUARD-SETUP.md).

**Security posture (what to check in review):**

- **Fresh keys only, on your PC.** Uses `C:\Program Files\WireGuard\wg.exe genkey/pubkey`.
  No key or QR from the project authors is shipped or reused. Private keys are never
  printed to the console or written to logs.
- **Generated secrets stay in gitignored `tunnel/wireguard/`:** `lily-pc.conf`,
  `lily-phone-home.conf`, `lily-phone-remote.conf`, two QR PNGs, `wireguard-qr.html`.
  The QR codes contain the phone's private key by design; the bat, the HTML page and the
  guide all warn not to share them.
- **QR drawing is local.** The QR page embeds the PNGs as data URIs — no QR website, no
  runtime npm dependency. The desktop `.gitignore` `vendor/` pattern was anchored to
  `/vendor/` so `scripts/vendor/` stays publishable; the existing `.gitignore` suite check
  now asserts that (suite stays at **76 checks**).
- **One optional outbound call:** the setup script looks up the home public IP once at
  `https://api.ipify.org` to fill the Away endpoint. `-NoWanLookup` / `-WanIp skip` skips
  it; `-WanIp <ip>` accepts a manual address (no lookup).
- **Elevated step (UAC, optional):** ensures existing `Lily phone door (HTTPS 3443)`
  (Private profile), adds `Lily WireGuard door (UDP 51820)` (Private profile, scoped to
  `wireguard.exe`), installs/starts the Windows service `WireGuardTunnel$lily-pc`, and
  marks the tunnel adapter `lily-pc` **Private** (needed for the 3443 rule). It refuses
  to clobber a `lily-pc` service installed from a different config folder.
- **Tunnel layout unchanged:** `10.66.0.1` (PC) / `10.66.0.2` (phone), UDP 51820,
  phone `AllowedIPs = 10.66.0.1/32` (split tunnel), keepalive 25 s, Home endpoint = PC
  LAN IP, Away endpoint = public IP. Inside the tunnel, Lily's HTTPS + pinned cert (D19)
  is unchanged.

**Tested (2026-12-25, temp folders — real tunnel and real keys untouched):** keypair
validity + cross-matching public keys; both QR PNGs (657×657) decoded byte-for-byte to the
phone configs via jsQR; HTML has both inline images and no leftover placeholders; zero
private keys in console output; keep-existing leaves files byte-identical; replace rotates
keys and decodes; no-WAN mode creates only the Home card; auto-detection of LAN
(`192.168.1.50`) + live public-IP lookup; non-admin helper refuses and writes its result
file; conflict guard detected the owner's existing service
(`E:\Projects\lily-pocket\tunnel\lily-pc.conf`) and left it running. The elevated install
path itself was **not** run on the owner's PC because it would replace the live `lily-pc`
service; it uses the same standard `wireguard.exe /installtunnelservice` + firewall
commands already proven in the manual build. Also note the owner's older
`WireGuard UDP 51820 (Lily)` firewall rule (all profiles) from that manual build remains
in place; new setups get the stricter Private-only rule.

### 8.8 Phone persona persistence fix + neutral settings copy (2026-12-26 early morning)

**What was reported:** on the Android app, Settings -> Prompt "never saves" (the prompt had
to be re-entered every time) and the Style preset "erases the last saved" selection after a
restart.

**What was actually wrong (phone app only; the backend `data/persona.json` was already
saving):**
1. `getPersona()` ran once at launch (`LaunchedEffect(Unit)`) with no retry, no cache and
   one door. If the PC was unreachable or that door was down at launch, the prompt box
   stayed blank - and tapping Save could write that blank box to the PC.
2. The lit style chip was in-memory Compose state only, and preset matching let a preset
   win value ties over the Vibe slider (`0.78`).
3. Preset / Vibe / memory-span taps only moved the slider; nothing was sent to the PC
   until Save was tapped.

**What changed:** the persona prompt, temperature, memory span, lit chip, last synced
prompt, synced flag and style-pending flag are cached in app-private SharedPreferences
(same class as D12, key `lily-pocket-state`); state paints from cache at launch and
refreshes from the PC on connect and on every Settings open; refresh never overwrites an
unsaved draft; style changes auto-save via `pushStyle()` using the last synced prompt
(never the draft) and retry after the first successful load; both pinned HTTPS doors are
tried (last-good first, 3 s connect / 10 s read) for `getPersona()` and `savePersona()`.
The same rebuild made the settings copy gender-neutral ("they/their/them"), changed the
chat placeholder to "Message" and kept the "Lily" brand mark on the main screen and menu
header. "Load example" also became a picker: 10 bundled starters (`data/PersonaExamples.kt`,
static in-app text in second person with neutral wording) plus the PC's classic example
from the existing `/api/persona` response when it differs, and a "Surprise me" random pick;
choosing one only fills the prompt draft and never saves by itself.

**Security posture:** no new permission, no new host/port/trust anchor, no desktop or
backend change; the cached prompt lives in the same app-private sandbox as the chat (D12),
out of cloud backup (`allowBackup=false`). The only egress is still the token-gated,
pinned-HTTPS `/api/persona` on the user's own PC.

**Tested (2026-12-26 early morning, live handset):** Gradle 8.11.1 debug build
succeeded; APK 21,046,258 B installed with `adb install -r` (prefs kept); after launch the
prefs held `personaPrompt` len 27, `personaSyncedPrompt` len 27, `personaSynced=true`,
`personaTemp=0.78`, `personaCtx=4096`, `personaChip=Cozy & grounded`; the PC's
`GET /api/persona` was unchanged (promptLen 27, temperature 0.7799999713897705, numCtx
4096); force-stop + relaunch kept every key and left the PC persona untouched; a
`uiautomator` text probe (no screenshots) confirmed the main screen now shows `Lily`,
`Message`, `Send` and the Settings sheet shows the neutral copy with the cached prompt
loaded. A first-launch stray empty `personaChip` key written by the first test build was
removed from the device prefs and the first-composition save was deleted, so legacy
installs keep "never chosen" until the first PC load derives it. Picker probe (no
screenshots): tapping "Load example" opened the "Example personas" dialog listing "The
classic", "Moss - the bookshop friend" with its blurb, "Juno - the space mechanic" with its
blurb, and "Rowan - the study partner", plus "Close" and "Surprise me"; opening and closing
the dialog left the prompt draft (len 1249) and the PC persona unchanged. Prompt content
was never printed or logged.

**Not covered:** tapping the style chips or "Surprise me" through adb (left to the owner's
eyes test); the desktop app was not touched or rebuilt.

### 8.9 WireGuard tunnel sync fix + launcher preflight (2026-12-26 early morning)

**What was reported:** with WireGuard ON on the phone, Lily's light never turned green -
even after deleting the phone tunnel and scanning fresh QR codes from
`wireguard-setup.bat` again.

**What was actually wrong (measured):** not the pairing token and not the pinned
certificate. The launcher's token and the app's token matched (length + hash compared,
value never printed); the desktop DER and `app/src/main/res/raw/lily_cert.der` were
byte-identical; the HTTPS health door answered **200** with the token and **401** without
it on both `10.66.0.1:3443` and the LAN address; an untrusted client was rejected. The
WireGuard keys were mismatched: the fresh QR codes came from the new setup in
`lily-desktop\tunnel\wireguard\`, but the Windows service `WireGuardTunnel$lily-pc` was
still running the old `lily-pocket\tunnel\lily-pc.conf` (the D20 conflict guard deliberately
left a differently-located tunnel untouched). The phone's tunnel was up, but pings to
`10.66.0.1` had 100% loss and the two key sets were not the same.

**What changed (desktop helper/launcher only; no phone, backend or API change):**
- `scripts\wireguard-install.ps1`: new `-ReplaceExisting` switch (passed only by the helper
  after the user confirms a switch). Before removing a differently-located `lily-pc`
  service it refuses anything whose `PathName` is not a `wireguard.exe` tunnel; it waits up
  to 20 s for removal, then installs the new config/firewall rules/Private adapter profile.
- `scripts\wireguard-setup.ps1`: when a `lily-pc` tunnel from another folder exists, the
  prompt now explains the key mismatch and asks "Switch the PC tunnel to this new setup so
  the new QR codes work? Needs UAC. [Y/n]" - default **Yes**; `-ReplaceTunnel` skips the
  question (UAC still required). Answering n keeps the old tunnel and prints a red warning
  that the QR codes will not connect. New section 6b verifies the installed service points
  at this setup's `lily-pc.conf`, is running, and the config is not newer than the service
  process (CIM `CreationDate`; `Get-Process StartTime` is blank for the SYSTEM-owned
  tunnel), and that `10.66.0.1` is up; it only prints the strong "verified" message when
  all checks pass, otherwise it names what failed. Answering n to "Replace it with a
  brand-new setup?" now keeps the files byte-identical and continues to the check/install
  step instead of exiting (recovery after a skipped UAC). No key is ever printed.
- `start-lily-phone.ps1`: new non-blocking phone-link preflight printed before the backend
  starts. It reports the `lily-pc` service state against
  `tunnel\wireguard\lily-pc.conf` (`[ok]` only when installed, running from that config,
  config not older than the running service, and `10.66.0.1` up), warns when the tunnel is
  missing or differently located, checks the TCP 3443 firewall rule through `netsh` (the
  `Get-NetFirewallRule` cmdlet silently returned nothing for a normal user and would have
  produced a false warning - caught in the extracted-function test), and warns on an empty
  or placeholder token. It never blocks phone mode, because the home-Wi-Fi HTTPS door works
  without the tunnel. The token itself and the rest of the launcher flow are unchanged (the
  live token is still only in the same three files; F1 publish gate unchanged).
- `lily-pocket\WIREGUARD-SETUP.md`, desktop `README.md` / `INSTALL.md`: switch prompt,
  verification, skipped-UAC recovery, launcher preflight and troubleshooting rewritten;
  `-ReplaceTunnel` documented. The guide is honest that the helper verifies the PC side
  only; a stale tunnel still saved on the phone must be deleted and the current QR scanned.

**Live verification (owner approved the switch):** the old pocket-config service was
removed (by the first elevated attempt) and the new
`E:\Projects\lily-desktop\tunnel\wireguard\lily-pc.conf` was installed by the elevated
`wireguard-install.ps1` (UAC accepted; exit 0): firewall rules TCP 3443 and UDP 51820
(Private profile), service Running, `lily-pc` adapter `10.66.0.1` Private. Phone ->
`10.66.0.1` ping before: 0/2 (100% loss); after: 2/2 (0% loss, ~13 ms avg). The extracted
preflight function printed `[ok] WireGuard tunnel: PC tunnel is running and matches the QR
setup in tunnel\wireguard.`; the extracted 6b block returned `tunnelAligned=True` for both
the installed and keep-existing cases (`configLoadedByService=True`). The backend was not
started or stopped by this work; at the post-switch probe it was not listening. The owner
then started phone mode (backend PID 29676, listening on 127.0.0.1:3001 + 0.0.0.0:3443),
and a post-start probe through the tunnel returned **200** with the app token and **401**
without it on both `10.66.0.1:3443` and the LAN address. Green-light confirmation on the
phone screen is the owner's eyes (no screenshots rule); not yet reported at the time of
writing. Temp-folder dry
runs (cleaned up afterwards): fresh Home QR decodes byte-for-byte (657x657) with jsQR;
keep-existing answer n leaves all files byte-identical and proceeds to the conflict prompt;
replace answer y rotates keys and the new QR decodes; conflict answer n leaves the live
service untouched and shows the red warning; console output had zero key-like strings; all
three scripts parse with 0 errors; `start-lily-phone.ps1` kept its CRLF line endings and no
BOM; `npm test` in `lily-desktop` stayed **76 passed, 0 failed** after the edits.

**Not covered:** the `-ReplaceExisting` branch inside `wireguard-install.ps1` was reviewed
line-by-line but not executed (the live install ran while no old service existed, after the
earlier switch attempt had already removed it). A stuck old elevated helper process from
that first attempt was still present at the last check; it cannot be terminated from a
non-elevated shell, is harmless unless it resumes (it would reinstall the same config and
keys), and clears on reboot. No phone rebuild; F1 publish gate (live token in
APK/launcher) and the other accepted residuals are unchanged.

### 8.10 Phone clipboard keyboard-layout fix (2026-12-26 early morning) - no security-relevant change

**What was reported:** with the Clipboard panel open and the chat history showing, tapping
**Add a note...** opened the keyboard and the Add a note box was covered by it, so the owner
could not see what they were typing.

**What was actually wrong (layout, not security):** the bottom stack (chat history up to
320dp + clipboard panel + message bar) was a wrap-content `Column` pinned bottom with
`imePadding()`. With the keyboard up (348dp / 978px on the test phone, 1080x2316) the stack
was taller than the space left above it, so Compose placed the last children beyond the
padded area - the bottom of the clipboard panel (Add a note row) and the message bar ended up
under the keyboard. The clipboard notes list (up to 100 rows) was also unbounded, so many
notes could push the same row down even with the chat closed.

**What changed (`lily-pocket` phone app only - `MainActivity.kt`):**
- the bottom `Column` now uses `.fillMaxSize().imePadding().navigationBarsPadding()` with
  `Arrangement.Bottom`; the chat history `LazyColumn` gets `.weight(1f, fill = false)` (and
  keeps `heightIn(max = 320.dp)`), so the clipboard panel and message bar are measured
  first and stay just above the keyboard while the history is what shrinks and scrolls;
- the clipboard notes list is wrapped in
  `Column(Modifier.fillMaxWidth().heightIn(max = 160.dp).verticalScroll(rememberScrollState()))`
  so the notes scroll inside a 160dp window and the Add a note row stays pinned in the panel.
- No change to permissions (still INTERNET + RECORD_AUDIO only), no new endpoint, storage,
  token handling, network path or logging. The clipboard save path (`POST /api/clipboard`)
  is untouched.

**Live verification (handset, Android 16 / SDK 36, 1080x2316, 450dpi):** built
with `gradle assembleDebug` (exit 0; `app-debug.apk` 21,047,366 B, 2026-12-26 01:02:49) and
installed with `adb install -r` (data/prefs kept). Opened Clipboard via the top-right
button; before the keyboard the Add a note field was at `[68,1774][787,1932]`. After tapping
it, `type=ime frame=[0,1338][1080,2316]` (visible) and the focused field was at
`[68,931][787,1089]` - 249px above the keyboard - while the message box stayed at
`[23,1157][661,1315]`. Typing `test note 123` via `adb input text` showed the text in the
field at those same bounds. Add was never pressed, so nothing was written to the PC
clipboard; force-stop + relaunch cleared the in-memory test draft and returned the main
screen with the keyboard hidden. `npm test` in `lily-desktop`: **76 passed, 0 failed**.

**Notes:** the reinstall restarted the app while the owner was using it, so an unsent
in-memory message draft was lost; saved persona, style, chat lines and clipboard notes were
untouched. The helper verifies nothing here because nothing security-relevant changed. F1
publish gate and all accepted residuals are unchanged.

### 8.11 Clipboard prompt-leak fix - gated notes in the system field (2026-12-26 early morning)

**What was reported:** with clipboard notes saved, Lily sometimes answered with the
clipboard instruction text itself ("... clipboard notes they want to be reminded of, use
them when they ask what is on your agenda today ...") in the middle of ordinary chat.
Owner asked whether it was the GGUF model (gemma-3-4b roleplay-tuned). It was a
prompt-construction bug first, made visible by a roleplay-tuned model:
`backend/server.js` injected the bracketed clipboard block ("[Your user's clipboard -
notes ...]") and the "Reminder protocol: ..." paragraph into EVERY `/api/chat` prompt -
even when the clipboard was empty - directly in `payload.prompt`, the conversation text
the model continues.

**What changed (`backend/server.js`, `src/renderer/chat.js`; no phone code, no new
endpoint/permission/storage surface):**
- `clipboardRelevant(userMessage)` gates the clipboard block to turns that actually ask
  about reminders/agenda (remind/remember/forget/agenda/clipboard/to-do/schedule/
  calendar/appointment/meeting/note(s), "what's on today/tomorrow", "what do I have",
  "what's the plan", "on/for today/tonight/tomorrow"). Unrelated turns carry no notes and
  no reminder protocol at all.
- the block is appended to Ollama's `system` field after the user's persona prompt; it
  never appears in `payload.prompt`. Reworded as a private internal reference with
  explicit never-quote/mention language; an empty clipboard on a reminder turn still
  teaches the `[NOTE: ...]` protocol.
- `/api/chat` accepts optional `userMessage` (raw current-turn text, sliced to 4000
  chars; the phone already sends raw text as `message`); desktop `chat.js` sends
  `userMessage: message || DEFAULT_ATTACH_REQUEST`. History words in the composed prompt
  can no longer trigger the clipboard for an unrelated turn; absent `userMessage` falls
  back to `message` (phone / older renderer).
- one count-free log line `[BACKEND] clipboard context attached (system)` on gated turns
  only; note text never logged (F2 verified by the suite).

**Data-minimisation side benefit (D18 amendment):** the user's private clipboard notes no
longer leave the PC to the local model on every message - only on turns that need them.
D18 bounds (100 notes x 500 chars, marker stripping, textContent rendering, no tool
loop/shell/eval) are unchanged.

**Verified:** `npm test` in `lily-desktop`: **78 passed, 0 failed, 0 skipped, 78 checks**
(2 new F15 checks prove unrelated chat carries no clipboard note/meta text in prompt or
system; agenda/reminder turns carry notes + protocol in system only, prompt clean,
desktop history words ignored via `userMessage`, empty-clipboard reminder turn still
carries the protocol). Isolated real-model run (TEMP backend on a spare loopback port,
temp persona/clipboard/memory files, live backend PID 26024 and ports 3001/3443
untouched, temp files removed after) with the owner's
`hf.co/mradermacher/gemma-3-4b-it-roleplay-tuned-v2-i1-GGUF:Q4_K_M`: unrelated chat ->
no clipboard context in prompt/system (backend log confirms no attach line), reply has no
clipboard/meta words; "what's on my agenda today?" -> natural answer listing the two
synthetic test notes, no meta leak; "remind me to water the plants tomorrow" -> clean
reply, `[NOTE: ...]` captured as "Water plants tomorrow", no note text in logs.

**Not yet live:** the running backend (PID 26024, started 01:24:24 before this fix) and
the running Electron renderer were NOT restarted by this work; the owner restarts phone
mode / backend and Lily Desktop to load the new code. No phone rebuild (APK unchanged).
F1 publish gate and all accepted residuals are unchanged; OWASP scorecard unchanged (A04/
A05 only improved by the gating).

### 8.12 Desktop Lighting presets + gender-neutral desktop UI copy (2026-12-26 later morning) - no security-relevant change

**What was requested:** (1) the phone's "Lighting" slider should exist on the desktop,
in the right-click context menu; (2) desktop context menus and menus should drop she/her
pronouns so users can bring male VRMs (the phone copy was already neutralised in §8.8).

**What changed (desktop UI only - `src/main.js`, `src/renderer/pet.js`,
`src/personality.html`, `src/clipboard.html`; docs `INSTALL.md`/`README.md`):**
- **Lighting:** `LIGHT_OPTIONS` (Dim 0.55, Cozy 0.8, Normal 1.0 default, Bright 1.2, Very
  Bright 1.3) + `setLightScale()` + `lightingSubmenu()` in the right-click context menu and
  the tray menu. `settings.lightScale` is whitelisted and clamped 0.2..1.5 in
  `loadSettings()`, saved in `data/settings.json`, sent as `{type:'light-scale', value}`
  on change and on `pet:ready`, and applied in `pet.js` via `applyLightScale()`
  (`LIGHT_BASE` ambient 1.25 / key 0.85 / rim 0.35 / fill 0.25 multiplied by `lightScale`;
  `window.lily.setLightScale()` clamps 0.2..1.5; `snapshot()` includes `lightScale`).
  A native menu cannot host a slider, so five presets cover the same idea as the phone's
  0.3..1.3 slider (desktop default 1.0 preserves the original look).
- **Neutral copy:** desktop menu/tray labels "Her own thoughts" -> "Their own thoughts",
  "Her personality (Prompt)…" -> "Their personality (Prompt)…", "Free Spirit (she picks for
  herself)" -> "Free Spirit (they pick for themselves)", tray tooltip "right-click her" ->
  "right-click for options", personality window title/heading/sub-text/placeholder/hints/
  TEMP_HINT/save status and clipboard window sub-text neutralised (mirrors the phone's
  wording), new-diary header "(in their own words)".
- **Security surface:** no new endpoint, permission, preload bridge, network path, file or
  logging; the lighting command rides the existing `pet:command` channel and its value is
  clamped twice (main `loadSettings`/`setLightScale`, renderer `setLightScale`). Menu
  labels and HTML copy are static strings; no new dynamic HTML.

**Verified:** `node --check` clean for `src/main.js` and `src/renderer/pet.js`;
`npm test` in `lily-desktop`: **78 passed, 0 failed, 0 skipped, 78 checks**. A scan of every
user-facing JS string literal + HTML text in desktop `src/` (main.js, renderers, preloads,
chat/personality/clipboard/index html) found **0** remaining she/her/herself strings in UI
copy (code comments untouched). Electron was already running (started 10:40:53) when these
files were saved (11:03-11:05), so a **Quit Lily -> Start Lily** restart is required to load
them; the dim/bright result and submenu checkmarks are the owner's eyes (no screenshots
rule). Phone APK unchanged; F1 publish gate and all residuals unchanged.

### 8.13 Personality + clipboard windows opened blank (file:// blocked by the offline lock) (2026-12-26 later morning)

**What the owner hit:** right-click -> **Their personality (Prompt)…** opened an Electron window
that stayed empty and could not be typed in. `data/session.log` showed
`blocked outbound request: file:///E:/Projects/lily-desktop/src/personality.html`.

**Root cause:** `installNetworkLock()` (`webRequest.onBeforeRequest`) allows only
`app://lily/`, `data:`, `blob:`, devtools and loopback HTTP - by design it cancels
`file://`. The main avatar and chat windows load through `app://lily/`, but
`openPersonalityWindow()` and `openClipboardWindow()` still called
`BrowserWindow.loadFile()`, so the page request was cancelled and the window stayed blank
(the clipboard window had the same latent bug). Found by the owner's overdue eyes-test of
the F16 windows.

**Fix (`src/main.js` only):**
- `registerAppProtocol()` now also serves `personality.html` and `clipboard.html` from
  `src/` (exact whitelisted names; the existing normalized-path traversal guard is kept).
- both windows now load through `APP_ORIGIN` (`app://lily/personality.html` and
  `app://lily/clipboard.html`) instead of `loadFile`, keep `will-navigate` locked to that
  exact URL, log `did-fail-load`, and keep their exact preload bridges + sandbox flags; the
  unused `pathToFileURL` import was removed.
- **The offline network lock is unchanged** - `file://` is still blocked everywhere; no new
  endpoint, permission, IPC channel, preload API, file or network path.

**Test hardening:** the F16 static check now also asserts `!/\.loadFile\(/`, all four
windows call `.loadURL(`, both tool URLs are built from `APP_ORIGIN`, and the protocol
handler mentions both tool pages (still 78 checks).

**Verified:** `node --check` clean on `src/main.js`; `npm test` in `lily-desktop`:
**78 passed, 0 failed, 0 skipped, 78 checks** (F16 line: "4 windows: isolation ✔ no-node ✔
sandbox ✔ popups denied ✔ navigation locked ✔ all load via app://"). Electron was running
old code (started 11:18:26) and was not killed; **Quit Lily -> Start Lily** reloads it. The
owner's eyes still need to confirm the personality window opens a real form, accepts
typing, Load example and Save, and the clipboard window opens. Phone untouched; F1 publish
gate and all residuals unchanged.

### 8.14 Publish gate: pairing token rotated + stripped from tracked files (F1) (2026-12-26 afternoon)

**What was requested:** resolve the F1 publish gate before the GitHub push — rotate the live
pairing token and keep the real token out of every published file (owner chose the
gitignored-token-file approach).

**What changed:**
- New random 24-hex token generated with `crypto.randomBytes(12)` (never printed; sha256
  first12 `35094866ad17`) and written ONLY to gitignored `lily-desktop/tunnel/pairing-token.txt`
  (`tunnel/` is already in `.gitignore`, desktop and pocket).
- `start-lily-phone.ps1`: hardcoded `$remoteToken = "<old>"` replaced by reading
  `tunnel\pairing-token.txt` at launch (Trim; missing/empty -> existing preflight warning
  names the file; phone mode never blocks).
- `lily-pocket/app/build.gradle.kts`: reads `../lily-desktop/tunnel/pairing-token.txt` (or
  `LILY_PAIRING_TOKEN` env) at build time -> `buildConfigField("String","LILY_PAIRING_TOKEN", ...)`
  (`buildConfig = true`); missing -> placeholder `REPLACE_WITH_YOUR_PAIRING_TOKEN`.
- `LilyConfig.kt`: hardcoded `const val TOKEN` replaced by
  `val TOKEN: String = BuildConfig.LILY_PAIRING_TOKEN`.
- Old token (sha12 `25d6fba5412f`) retired and scrubbed from the private notebook.
- Docs: F1 addendum above, this section, `SECURITY-DECISIONS.md` D21, both `CHANGELOG.md`s,
  desktop + pocket README honesty bullets, `RESUME-HERE.md`.

**Verified:** PowerShell parser 0 errors on `start-lily-phone.ps1`; launcher-style read of
the token file = len 24 sha12 `35094866ad17`; tracked-file sweep: old token 0 hits, new token
0 hits outside the gitignored file; `npm test`: **78 passed, 0 failed, 0 skipped, 78 checks**;
`gradle :app:assembleDebug` BUILD SUCCESSFUL (47 s); generated `BuildConfig.java` carries the
injected token (sha12 `35094866ad17`, len 24); new APK (21,047,607 B) installed on the
connected phone via `adb install -r` (Success).

**Residual (honest):** the built APK still *contains* the token at runtime (compiled
BuildConfig constant; extraction is F1's APK half) — the APK stays a **personal build** and
must not be posted publicly until the pairing screen lands. The source repo now ships only
placeholders. The running backend was not restarted and was not running at check time
(127.0.0.1:3001 refused); phone mode must be started with the updated launcher so the backend
takes the new token. Old token never printed.

### 8.15 Phone parity: greeting ritual + clock nudges, bundled Lily.vrm, starter-pack voice (2026-12-26 evening)

**What was requested:** the phone must match the desktop's greeting ritual and clock nudges (owner
caught that they were desktop-only), and the starter pack must be consistent: the previous avatar
model becomes `Lily.vrm` (primary desktop + phone model) alongside `Noah.vrm`.

**What changed:**
- **Models (owner-made licence flags cleaned):** the previous avatar model was renamed to
  `Lily.vrm` (old Lily model replaced; pre-rename avatar files backed up outside the repo). Every
  old-name metadata string was rewritten to "Lily" (meta name + authors; 0 old-name strings in
  JSON or BIN; BIN chunk byte-identical). Lily.vrm and Noah.vrm flags set to `avatarPermission:
  everyone`, `allowRedistribution: true`, `creditNotation: unnecessary`, `modification:
  allowModificationRedistribution` (Noah was `onlyAuthor`; the renamed model already allowed redistribution).
  `Lily.vrm` sha16 `fd39ac3ff8cad11a` (17,668,908 B); `Noah.vrm` sha16 `06b9873c31fa3595`.
- **Android bundled asset + default voice:** `app/src/main/assets/lily.vrm` (same bytes as desktop
  `Lily.vrm`) replaces the previous bundled avatar file; all old bundled-avatar labels and asset
  references renamed to Lily (`AvatarView.kt`, `MenuSheet.kt`, `MainActivity.kt`, `LilyStore.kt`,
  `app.js` comments, pocket README). `LilyConfig.VOICE = "lily cozy gentle and encouraging.mp3"`.
- **Greeting + nudges ported (new `Ritual.kt` + wiring in `MainActivity.kt`):** exact desktop
  greeting lines/time buckets (morning 5-12, afternoon 12-17, evening 17-22, night 22+, latenight
  0-5), reunion after >=20h away (>=48h "N days without you"), fresh memory fact weave (<=48h,
  gerund-ish opening), stretch nudge after 2h open (once per launch), late-night line 00:00-05:00
  (once per calendar day). Phone shows a 10s notice pill and speaks via `speakReply` (mute-safe,
  waits while busy/speaking). New app-private `LilyStore.lastChatAt` supplies the reunion gap.
- **New endpoint `GET /api/memory/fresh`:** returns the newest memory fact <=48h or `{"fact":""}`;
  reads PC-local memory.json; never logs fact text; sits behind the same global non-loopback token
  guard as every `/api` route. Endpoint count on the 401 wall: 16 -> 17 (suite stays 78 checks).
- **Starter pack:** `.gitignore` negates exactly `assets/avatars/Lily.vrm`, `Noah.vrm`,
  `MochiPet.vrm`, `LumiPet.vrm`, `voices/Noah.wav`, `voices/lily cozy gentle and encouraging.mp3`;
  all other avatars/voices remain ignored. README starter-pack block updated.

**Verified:** `npm test`: **78 passed, 0 failed, 0 skipped, 78 checks** (401 wall now covers 17
endpoints; .gitignore static check passes); `gradle :app:assembleDebug` BUILD SUCCESSFUL; new APK
**31,151,311 B**; APK assets show `assets/lily.vrm` 16.85 MB and no old bundled avatar file; generated
`BuildConfig.java` token sha12 unchanged `35094866ad17`; no old-name refs left in desktop/pocket
code; config `VOICE` checked. **Owner's eyes/device still to confirm** the new Lily model look
and greeting/nudge behavior (no screenshots rule).

**Addendum (2026-12-26 late evening) — README factual sync + Qwen3-TTS removal:** TTS engine
registry is now **2 fixed entries** (`pockettts`, `chatterbox`); `backend/tts_qwen.py`,
`requirements/tts-qwen3.txt`, the `LILY_PYTHON_QWEN3` test env, `.gitignore` `tts-env-qwen3/`, and
all code/doc mentions were removed (local gitignored `tts-env-qwen3` folder left untouched).
Default model moved to `lily-g4b:latest` (backend + `llama.js` + phone `LilyConfig.MODEL`);
`Modelfile.lily-g4b` FROM switched to the Huihui base and manual Quick Start now runs
`ollama create lily-g4b -f Modelfile.lily-g4b`. Phone build docs use `gradle :app:assembleDebug`
(no gradlew wrapper in pocket). Suite re-run: **78 passed, 0 failed, 0 skipped, 78 checks**;
`gradle :app:assembleDebug` BUILD SUCCESSFUL; APK rebuilt 31,151,311 B.

**Addendum (2026-12-27 late night) — stranger-proof setup (no change to the security model):**
Fresh-clone audit found a clean PC would miss the pairing token, speech-to-text, and GPU voice,
and `.gitignore` had literal-quote patterns that did not actually ignore `testing models/`.
- `.gitignore`: `testing models/` (143 MB test VRMs) and `working vrm model/` now really
  ignored (quotes removed); added `assets/whisper/` (~141 MB; GitHub rejects `model.bin` at
  138 MB), `assets/luxtts/` (541 MB unused leftovers), `tts-env-qwen3/` (leftover local venv),
  `__pycache__/` and `*.pyc` (Python bytecode) found by the ship-set audit. Suite `.gitignore` static check still
  passes; starter-pack negations unchanged except the starter voice `.mp3` -> `.wav`.
- **Token creation is local-only:** new `scripts/ensure-pairing-token.ps1` uses
  `RandomNumberGenerator` for 24 hex chars into gitignored `tunnel/pairing-token.txt` (never
  printed; keeps an existing valid 24-hex token; rejects placeholder-looking values).
  `setup-lily.bat` runs it in step 3. Re-run on the owner's PC kept the existing token
  (sha12 `35094866ad17`). D21 unchanged: no secret in tracked files.
- **Downloads, not committed weights:** new `scripts/setup-stt.ps1` installs
  `requirements/stt-whisper.txt` into `tts-env` and downloads the four
  `Systran/faster-whisper-base.en` files over HTTPS from Hugging Face into
  `assets/whisper/base.en` with minimum-size checks and `.part` temp files (integrity is
  provenance, not hash-pinned — the same honest limit already recorded for model weights).
  New `scripts/setup-chatterbox.ps1` installs `torch/torchaudio==2.6.0+cu124` from the
  official PyTorch `cu124` index and the rest of `requirements/tts-chatterbox.txt` with
  `--extra-index-url` (the cu124 wheels are not on PyPI). Both scripts skip when their env is
  already importable; re-run verified on the owner's PC without changes. `backend/stt.js`
  `findWhisperDir()` accepts `assets/whisper/base.en` in addition to the HF snapshot layout.
- **Phone voice fallback (availability, not a new surface):** `LilyApi.speak()` retries once
  with `pockettts` only when `/api/speak` returns HTTP 400 for a non-pockettts engine; same
  HTTPS door, same Bearer token, no new endpoint. `LilyConfig.VOICE` is now
  `lily cozy gentle and encouraging.wav` (WAV works without ffmpeg; old `.mp3` backed up).
- No new endpoint (401 wall stays 17), no auth/trust/anchor change, no CORS change.
- **Ship-set redaction sweep (owner request):** device serial numbers, the previous avatar
  model's old name, the owner's Windows username (unused `C:\Users\<name>` temp paths in
  five dev screenshot scripts -> `os.tmpdir()`/repo-relative) and the username/temp path
  in CHANGELOG history were removed from all shipping files; `test-orbit.mjs` now reads
  `data/settings.json` relative to the repo. Post-sweep scan: 0 live-token byte hits and
  0 username/serial/old-name/email/secret-pattern hits across 140 ship files (only the
  `0000…` 24-hex test fixture remains). Private LAN IP `192.168.1.50` stays in
  `LilyConfig.kt`/docs as the documented LAN-fallback default until the pairing screen.
- **Verified:** `npm test` **78 passed, 0 failed, 0 skipped, 78 checks**; PowerShell parser
  0 errors on the 3 new scripts; `gradle :app:assembleDebug` BUILD SUCCESSFUL (APK
  31,151,311 B, BuildConfig token sha12 `35094866ad17`), installed on the daily phone.

### 8.16 Universal APK + first-run pairing screen (F1 resolved) (2026-12-27 late night)

**What was requested:** a downloadable public APK on GitHub so end users just install it
on their phone (nobody should need Gradle/Android Studio; building from source stays an
option), with the owner's real token and any sensitive/personal data stripped out.

**Why stripping the token alone was not enough:** the old APK was bound to the owner's PC
three ways — the token compiled in via `BuildConfig` (D21), the PC's certificate compiled
in and pinned through `res/raw/lily_cert.der`, and the PC's LAN IP hardcoded in
`LilyConfig.LAN_BASE_URL`. A token-stripped build would install but could never connect
to a stranger's own PC.

**What changed (decision D23):**
- **Nothing personal is compiled in.** `app/build.gradle.kts`: token-injection block,
  `buildConfigField` and `buildConfig` feature removed; `versionCode 2` / `versionName
  0.2.0`. `LilyConfig.kt`: only `TUNNEL_BASE_URL = "https://10.66.0.1:3443"` and `PORT =
  3443` remain — no `TOKEN`, no `LAN_BASE_URL`, no `BASE_URL`.
- **New `data/LilyPairing.kt`:** stores the user's pairing in the same app-private
  preferences file as chat/settings (`allowBackup=false`): `pairingToken`, `pairingLanIp`,
  `pairingCertDer` (base64 DER), `pairingVerified`. Validation: token must be 24 hex
  chars; LAN IP must be a strict dotted-quad IPv4 (or blank = WireGuard door only);
  imported certificate must parse as X.509 (PEM or DER, ≤64 KB), verify as **self-signed**
  (`cert.verify(cert.publicKey)`) and pass `checkValidity()`. `sslSocketFactory()` builds
  a `KeyStore` holding only that certificate → `TrustManagerFactory` → `SSLContext("TLS")`,
  cached until the pairing changes. `doors()` = `[https://<lanIp>:3443 (if given),
  https://10.66.0.1:3443]`; empty until paired.
- **`LilyApi.kt`:** every request now goes through one `connect(path, baseUrl)` helper
  that `require()`s an `https://` base URL, takes the factory from
  `LilyPairing.sslSocketFactory()` (throws when unpaired → fail closed), and sets
  `sslSocketFactory` on the `HttpsURLConnection`; the default hostname verifier stays on
  (checks the certificate's IP SAN against the address being called). No trust-all
  manager, no hostname-verifier override, no system/user CA. All 15 former
  `openConnection()` call sites use the helper. New `verifyPairing()`: one live
  `GET /api/health` per configured door → `Ok` (2xx), `WrongToken` (401, TLS already
  succeeded), `TlsError` (SSL/cert exception), or `Unreachable`. `health()` probes the
  tunnel door first, then the home-LAN door, and keeps the same green/yellow/red light
  (green wins at home when the tunnel is on; LAN is the yellow fallback).
- **New `ui/PairingScreen.kt`:** first-run gate and re-pairing screen ("Connect to your
  PC"): LAN IP field, pairing-token field, "Choose certificate file…" via the system
  document picker (`OpenDocument`, `*/*`) — no new permission, no storage path exposed;
  shows the certificate's SHA-256 fingerprint + valid-until date; plain-language errors
  for bad token/IP/cert, 401, TLS mismatch and unreachable PC. Inputs are never logged.
  `MainActivity` (`LilyRoot`) shows it until `LilyPairing.isVerified()`; the menu's new
  **Connection → Pairing…** row returns to it (fields prefilled); backend, endpoints
  (401 wall stays 17), permissions (INTERNET + RECORD_AUDIO) and CORS are unchanged.
- **`network_security_config.xml`:** cleartext still blocked everywhere; `<trust-anchors />`
  is now empty — no system, user or `@raw/lily_cert` anchor; the only trust comes from the
  runtime-imported certificate in `LilyPairing`. `res/raw/lily_cert.der` was removed
  (local file + repo); `scripts/generate-tls-cert.ps1` no longer copies anything into
  `lily-pocket` (old `-PocketDir` / `-SkipPhoneCopy` flags accepted but ignored) and now
  tells the user to copy `tunnel\tls\lily-cert.pem` to the phone. `setup-lily.bat`
  phone checklist + README/INSTALL/pocket README/WIREGUARD docs rewritten for the
  install-APK → copy cert → pair flow.
- **Security suite:** the two Android static checks were updated (count stays **78**):
  network config must have cleartext off + empty trust anchors + no domains; pairing check
  asserts no `BuildConfig`, no `LilyConfig.TOKEN`/`LAN_BASE_URL`, no `buildConfigField`/
  token injection in Gradle, no `res/raw/lily_cert.der`, no compiled 24-hex literal, no
  personal LAN IP, no trust-all/hostname-disabling pattern, a single `openConnection()`
  inside `connect()`, `require(https://)`, `LilyPairing.sslSocketFactory()` usage,
  `TrustManagerFactory` + `setCertificateEntry` + self-signature/validity checks, and the
  pairing gate in `MainActivity`.

**Verified:**
- `npm test`: **78 passed, 0 failed, 0 skipped, 78 checks**.
- **Live owner test (same night):** pairing over LAN worked first try (yellow light,
  chat works). After `wireguard-setup.bat` + phone WireGuard on, the PC side was verified
  healthy (service Running, `lily-pc` = 10.66.0.1 Up, UDP 51820 listening, ping to phone
  tunnel IP 10.66.0.2 answered ~57 ms) but the light stayed yellow — the first pairing
  build's `health()` probed LAN first, so both doors answering chose LAN. Fixed:
  `health()` now probes the tunnel first (green wins), then LAN; versionCode 3 / 0.2.1
  rebuilt, scanned clean, installed `-r` (pairing kept).
- `gradle :app:assembleDebug`: **BUILD SUCCESSFUL** → APK **20,919,495 B** (versionCode
  3 / 0.2.1; initial pairing build was versionCode 2 / 0.2.0, same size). Extracted all
  124 APK entries and scanned every file: **0 hits** for the
  live pairing token bytes, the old placeholder token, the owner's Windows username,
  `192.168.1.50`, the PC certificate DER bytes, or `LILY_PAIRING_TOKEN`; no `res/raw`
  entries and no cert-like resources; `LilyPairing` present in dex. Permissions unchanged
  (INTERNET + RECORD_AUDIO only).
- Installed with `adb install -r` on the connected daily phone (`Success`); process
  started with **no FATAL EXCEPTION / AndroidRuntime errors** in logcat (the device was
  on its lock screen, so the pairing screen UI itself was not read back). Full on-device
  pairing test (Start Lily Phone running + cert file copied + token/IP entered) is the
  owner's eyes/hands check.

**Honest limits:** rotation/revocation stay manual (re-run `generate-tls-cert.ps1 -Force`
or rotate the token, then re-pair in the app); the pairing details live in app-private
SharedPreferences (same sandbox as chat/persona, not hardware-backed Keystore); the
certificate is delivered out-of-band by the user (file copy) so there is no
trust-on-first-use window, but the user must copy the file from their own PC; the public
APK is debug-signed (standard sideload build). Sections above that describe the previous
bundled-certificate / BuildConfig design are historical; D23 and this section supersede
them.

### 8.17 Docked mode — third encrypted door over a USB cable (2026-12-27 afternoon)

**What was requested:** a way to use Lily Pocket with her PC/laptop when there is no
Wi-Fi, no mobile data and no internet at all — plug the phone into the PC with a USB cable
and keep talking, with the phone charging. Also asked for the smallest possible UX
hassle and a security audit of the new surface.

**Version note:** the Docked release is published as **v0.3.0**. The same-day UI
truthfulness fix (originally built/tested as v0.3.1) and the BlackBerry KEYone / Android
8.1 pass (originally v0.3.2) were folded into the rebuilt **`LilyPocket-0.3.0.apk`**
(`versionCode 6`, `versionName "0.3.0"`, 20,935,883 B, sha256 `7ba96273189e3dac…`); the
interim v0.3.1 / v0.3.2 GitHub releases were pruned to keep Releases tidy. The sections
below keep the chronological test notes (v0.3.1 / v0.3.2 = internal test builds).

**What changed (decision D24):**
- **Android (v0.3.0, versionCode 4):** new `data/UsbDock.kt` finds the phone's USB-tether
  interface (`rndis0`/`usb0`/`eth0`), reads its IPv4 subnet (Samsung = `10.254.42.x`,
  AOSP often `192.168.42.x` — read dynamically, never hardcoded), and TCP-connect scans
  ONLY that subnet's 254 host addresses for port 3443 (32-way concurrency, 350 ms timeout).
  `LilyPairing` gains a memory-only `usbIp` / `usbBaseUrl()` (never persisted; cleared by
  `setUsbDoor(null)`), included first in `doors()` while active. `LilyApi` gains
  `ConnectionMode.USB`, `probeUsb(ip)` (pinned TLS + `HostnameVerifier` + token against
  `/api/health`; only 2xx trusts a candidate), and the single `connect()` helper now has an
  explicit `usbDoor` flag: for the USB door (URL host = discovered laptop IP) it sets
  `conn.hostnameVerifier = HostnameVerifier { _, session -> HttpsURLConnection.getDefaultHostnameVerifier().verify(LilyConfig.USB_TLS_NAME, session) }`
  with `USB_TLS_NAME = "lily-pc"` — hostname verification stays ON (Android's default
  verifier, certificate DNS SAN `lily-pc`), never trust-all / never checks-off. `health()`
  order: Docked USB (2500 ms) -> WireGuard tunnel (3000 ms) -> home LAN (4000 ms).
  `MainActivity` adds the persisted `docked` toggle (LilyStore key `docked`, default off)
  and a 4-second watcher: when tethering appears, scan + `probeUsb` + open the Docked door;
  when the tether interface disappears, `setUsbDoor(null)` immediately + re-run health so
  Lily falls back to WireGuard/LAN/offline (red) — fail closed, no plaintext. If the laptop
  IP changes while still tethered, the stale door is cleared and rediscovered. UI: blue
  dot + `· Docked` label; `MenuSheet` has **Docked mode (USB cable)** toggle with plain
  explanation; when turned on without tethering (or via a blue tappable pill on the main
  screen) the app deep-links to the phone's USB-tethering settings
  (`android.settings.TETHER_SETTINGS`, fallbacks `ACTION_WIRELESS_SETTINGS` /
  `ACTION_SETTINGS`) — no new permission, user flips the switch themselves.
- **PC:** `scripts/generate-tls-cert.ps1` now adds **`DNS=lily-pc`** to the certificate
  SANs (alongside the tunnel IP, LAN IP, loopback). New `scripts/docked-network.ps1`
  finds ONLY the active RNDIS/USB-Ethernet adapter, and if its Windows network profile is
  not Private, relaunches itself elevated (UAC) and calls `Set-NetConnectionProfile
  -NetworkCategory Private` on that adapter only. `start-lily-phone.ps1` calls it at
  launch (no-op / no prompt when no tethered phone). No change to the backend, endpoints
  (401 wall stays 17), firewall rule (still Private-profile TCP 3443 only) or manifest
  permissions (still INTERNET + RECORD_AUDIO).
- **Security suite (78 checks, count unchanged):** the pairing static check now also
  asserts `LilyConfig.USB_TLS_NAME == "lily-pc"`, that the USB door verifies the cert with
  `getDefaultHostnameVerifier().verify(LilyConfig.USB_TLS_NAME, ...)`, that no trust-all
  `HostnameVerifier { _, _ -> true }` exists, that `connect()` models `usbDoor`, that
  `ConnectionMode.USB` exists and `UsbDock.kt` is present; the existing single-`connect()`
  / `require(https://)` / no-BuildConfig / no-personal-data checks still pass.

**Audit notes — why this does not hand attackers a new way in:**
- **Same trust anchors:** the USB door reuses the one imported PC certificate and the
  pairing token over HTTPS; without the pinned cert + token a host on the USB subnet gets
  nothing. TLS is still the only transport; `connect()` still rejects non-`https://`.
- **Discovery is confined:** scanning is limited to the phone's own USB-tether /24 (the
  phone is the DHCP server/gateway there) and only probes TCP 3443; not persisted, not
  uploaded, not logged. Candidates are untrusted until pinned TLS + hostname check + token
  return 2xx.
- **Hostname verification stays on:** USB URLs use the dynamically discovered laptop IP,
  so the `HostnameVerifier` explicitly verifies the certificate's DNS SAN `lily-pc` with
  Android's default verifier — a wrong/other cert still fails the pinned TrustManager and
  the name check.
- **Fail closed on unplug:** USB tethering is torn down by Android when the cable is
  removed; the watcher clears the USB door and health falls back to WireGuard/LAN/offline.
  Turning the Docked toggle off clears it too. `usbIp` is memory-only. **v0.3.1 hardening:**
  `LilyApi.onUsbDoorCleared()` forgets the USB door at once, repoints `activeUrl` at the
  remaining doors if needed, and sets `connectionMode = OFFLINE`; the watcher drops the
  light to "· reconnecting" immediately when `UsbDock.isTetherUp()` goes false and then
  probes the fallback doors; an `ON_RESUME` `LifecycleEventObserver` (`resumeTick`) restarts
  the health poll and the watcher so returning from Settings or reopening Lily can never
  show a stale Docked door. The blue **· Docked** badge is only rendered for a verified
  `ConnectionMode.USB`; the waiting hint is an amber prompt gated on `!tetherUp` (text uses
  the sticky battery `EXTRA_PLUGGED` value only — no permission) so it never claims a
  connection.
- **PC firewall scope unchanged:** only the existing Private-profile TCP 3443 rule is used;
  the helper switches ONLY the RNDIS adapter's network profile to Private (never Wi-Fi or
  other adapters), and does so via an explicit UAC elevation. No 3443 rule is opened for
  Public networks or all interfaces.
- **Accepted QoL compromise (documented, not hidden):** Android does not expose USB
  tethering control to normal apps (`startTethering` requires `TETHER_PRIVILEGED`) — the
  project refuses root/hidden APIs. The tethering switch is therefore always a manual user
  action; the app only deep-links to the system tethering screen and shows a hint pill.
  This keeps consent explicit and adds zero permissions (manifest still INTERNET +
  RECORD_AUDIO only).
- **Not tested / honest limits:** live-tested on the owner's Samsung phone (Android 16),
  with phone Wi-Fi + mobile data off, with the PC's Wi-Fi off, and in **airplane mode ON**
  (Wi-Fi + mobile data off, USB tethering on → blue **· Docked** CONFIRMED by owner and
  on-device); **BlackBerry KEYone (Android 8.1):** app installs/pairs/runs and the wait-hint
  deep link works (AOSP `com.android.settings/.TetherSettings` fallback), CDC-NCM `ncm0`
  tether is recognized (`ncm*` prefix added in v0.3.2), but Docked is **not verified
  end-to-end** on KEYone because Windows 10 on the test PC had no CDC-NCM driver bound
  (Device Manager "CDC NCM" Code 28 → no USB network adapter; inbox `usbncm.inf` matches
  only `USB\MS_COMP_WINNCM`, KEYone exposes generic `USB\Class_02&SubClass_0d&Prot_00`);
  some carrier/OEM ROMs may restrict
  USB tethering; Windows may classify a freshly plugged RNDIS network as Public again
  (Start Lily Phone / `docked-network.ps1` re-fixes with UAC); the new cert SAN requires
  existing installs to regenerate the cert and re-pair once. Certificate rotation/revocation
  remains manual.

**v0.3.2 KEYone / Android 8.1 pass (same night):** `UsbDock.kt` now also recognises CDC-NCM
tether interfaces (`ncm*`) — Android 8.x devices like the BlackBerry KEYone create `ncm0`
(phone `192.168.42.129/24`), not `rndis0`. `openTetherSettings` adds an explicit AOSP
`com.android.settings/.TetherSettings` fallback for Android 8.x where
`android.settings.TETHER_SETTINGS` resolves to no activity (verified on KEYone: the amber
waiting pill opens "Tethering & Mobile Hotspot" directly; before, it fell back to Network &
Internet). PC-side finding: KEYone USB tether is CDC-NCM and Windows 10 Home 22H2 on the
test PC left the device as "CDC NCM" with Code 28 (no driver bound, no USB network adapter),
so the phone detects/scans `192.168.42.0/24` but no PC host is reachable until Windows has
a CDC-NCM driver for the KEYone — not an app or security change. No new permissions,
endpoints, cert or backend changes. Suite pairing check adds the `ncm` prefix + AOSP
tether-settings fallback asserts (still 78 checks). **Shipped folded into the rebuilt
v0.3.0 APK** (`versionCode 6`, `versionName "0.3.0"`); no separate v0.3.1 / v0.3.2 GitHub
releases (owner decision: avoid release sprawl).

**v0.3.1 UI truthfulness fix (owner bug report, same evening):** owner reported that after
unplugging the cable (Android turns USB tethering off) or turning tethering off, the top of
the app still showed a "Docked" claim — including after closing and reopening the app —
until Docked was toggled off/on. Root cause: the old blue hint pill ("Docked: tap to turn
on USB tethering") stayed visible whenever the persisted `docked` toggle was on and the
door wasn't USB, and the connection badge could lag up to one watcher tick plus fallback
probe time while `health()` ran; the persisted toggle is intentional (auto re-dock).
Fix: `LilyApi.onUsbDoorCleared()` + watcher immediate `OFFLINE`/fallback, `ON_RESUME`
refresh (`LifecycleEventObserver` → `resumeTick`), blue `· Docked` only for verified
`ConnectionMode.USB`, and an amber waiting hint gated on `!tetherUp` with cable-aware
wording from the sticky battery broadcast (no permission). Security suite pairing check
extended with these asserts (still 78 checks). No new permissions, endpoints, cert changes
or backend changes; fail-closed behavior strengthened.

**Verified:** `npm test`: **78 passed, 0 failed, 0 skipped, 78 checks**; `gradle
:app:assembleDebug`: BUILD SUCCESSFUL → APK **21,070,998 B** (v0.3.0 / versionCode 4),
124 entries, scanned clean (0 hits for live token, placeholder, username, LAN IP, cert
DER, LILY_PAIRING_TOKEN; no res/raw). Live owner test: new cert generated with SANs
`10.66.0.1`, PC LAN IP, `10.254.42.89` (USB-tether IP at generation), `DNS:lily-pc`,
loopback; paired over LAN (yellow), then Docked mode on Samsung with Wi-Fi + data off →
**blue · Docked** + chat/voice worked; PC Wi-Fi off as well → still worked; toggling Docked
with tethering off opens the phone's USB-tethering settings screen. (Earlier transport
spike: private USB-tether network phone `10.254.42.247/24` ↔ PC `Ethernet 2`
`10.254.42.89/24`; Windows classified it Public until the adapter profile was set Private;
phone HTTPS `/api/health` → 401 without token; spike firewall rules cleaned up.)
**Airplane mode confirmed (owner):** airplane mode ON (Wi-Fi + mobile data off) + USB
tethering ON → **blue · Docked** works. **v0.3.1 on-device verification (Samsung test
phone, airplane mode on, backend running):** cold/relaunch with tethering on →
**· Docked**; toggling USB tethering off → **· reconnecting** + amber "Docked mode on ·
USB tethering off — tap to turn it on" hint (no blue Docked claim); tapping the hint
opened tether settings; turning USB tethering back on → **· Docked** returned
automatically; force-stop + cold relaunch with tethering off → **· reconnecting** +
waiting hint. APK v0.3.1: **20,935,879 B** (versionCode 5), 124 entries, scanned clean,
installed `-r` (pairing kept). **v0.3.2 KEYone verification (Android 8.1, API 27):**
APK **20,935,883 B** (versionCode 6), 124 entries,
scanned clean, installed `-r`; paired over home Wi-Fi (KEYone `10.0.0.78` → PC `10.0.0.224`)
→ yellow; with USB tethering ON (`ncm0` `192.168.42.129/24`) the app recognized the tether,
scanned the USB subnet (no PC host because Windows had no CDC-NCM driver), stayed yellow
over LAN, and never claimed Docked; turning tethering OFF showed the amber "Docked mode on ·
USB tethering off — tap to turn it on" hint, and tapping it opened Tethering & Mobile
Hotspot directly via the AOSP fallback. KEYone left paired, Docked off, tethering off,
Wi-Fi on (yellow LAN).

### 8.18 Local-only pass: Hangout v1 (D25) + chat extras (D26) + optional Chatterbox Nano test engine - suite 96/96

**Scope & status (2026-12-28, LOCAL build only - nothing committed or pushed):** desktop
`E:\Projects\lily-desktop` working tree. No pocket-app code changed in this pass, so D1-D24 and
the pocket APK/release state are unchanged.

- **D25 - Hangout (360-degree room viewer, loopback-only v1):** static routes `/hangout`,
  `/hangout/lib` (vendored Three.js) and `/hangout/rooms` (5 WebP panoramas) sit behind the
  existing auth wall plus a strict loopback gate (non-loopback 404 even with a valid token,
  GET/HEAD only, dotfiles denied, no listing, traversal/fallthrough refused) and a strict CSP
  (`default-src 'none'; script-src 'self'; ...; frame-ancestors 'none'`), Referrer-Policy
  no-referrer and CORP same-origin. No CDN / remote fonts / inline scripts / telemetry. New
  same-night addition: per-room procedural ambience synthesized in the phone browser with
  WebAudio (off by default, user tap required, pauses when hidden; no files, no network). Phone
  reaches it through `adb reverse tcp:3001 tcp:3001` only. Limits: no browser auth tier yet;
  avatar/voice/controller are later milestones.
- **D26 - Chat extras panel (sparkle button under the gear; Notes, Rain, Desk, Study, Doodles,
  Keepsakes):** four new local JSON stores (`data/notes.json`, `sketchbook.json`,
  `keepsakes.json`, `reading.json`; env-overridable for tests) and ten new routes (`GET/POST
  /api/notes`, `POST /api/routines/claim`, `GET/POST /api/sketchbook`, `GET /api/keepsakes`,
  `POST /api/keepsakes/jar`, `POST /api/keepsakes/diary-reply`, `GET/POST /api/reading`) - all
  behind the existing 401 wall, CSRF origin guard and JSON content-type gate (415), with strict
  caps on every field, JSON error shapes and content-blind logs (counts/lengths only; canaries
  prove note text, jar answers, diary replies and reading name/body never reach the log).
  Model-output markers: `[LOOP: ...]` -> bounded/deduped open loops (plain text, only on
  clipboard/agenda turns in the system field); `[DOODLE: id]` -> allowlisted `[doodle:id]` token,
  everything else stripped; renderer draws the 13 allowlisted doodles as inline SVG via
  `createElementNS` (backend and renderer allowlists asserted equal). Diary replies are injected
  only on diary-flavoured turns in the system field. `extras.js`/`doodles.js`/`ambience.js` use no
  `innerHTML`/`eval`/remote URLs; chat CSP unchanged (`script-src 'self'`); no new Electron
  windows and nothing added to the right-click menu. "Our Year with Lily" (`src/year-keepsake.js`)
  HTML-escapes every stored value, ships with CSP `default-src 'none'`, zero scripts and zero
  external URLs. Desk prefs are whitelisted in `settings.extras` and reach the avatar window via a
  narrow `desk` command; new preload calls are three thin wrappers.
- **Optional Chatterbox Nano test engine (desktop-only, local env):** second engine id
  `chatterbox-nano` shares `tts_chatterbox.py` with `LILY_CHATTERBOX_NANO=1`;
  `workerEnv(extraEnv)` strips inherited flags before applying per-engine env so Turbo and Nano
  workers cannot poison each other; the Nano probe reads the installed `tts_turbo.py` for
  `NANO_REPO_ID` without importing torch. No new network ports or endpoints. The local venv's
  `chatterbox` package was updated from upstream master (PyPI 0.1.7 lacks `nano`); backup kept in
  temp; `setup-chatterbox.ps1`/requirements still install PyPI 0.1.7, so fresh installs report
  Nano as "(not installed)" and must not be re-run on this PC until the installer is updated.
- **Verification:** `npm test` in `lily-desktop`: **96 passed, 0 failed, 0 skipped, 96 checks**
  (83 -> +13: 10 new endpoints added to the 401 wall -> 27 total; D26 bounds/validation/CSRF/415/
  content-blind logs/marker allowlists/escaping/static DOM checks; D25 unchanged and still green).
  End-to-end live test in Electron with a disposable backend on port 3001 using temp data files
  (real chat history + settings backed up and restored afterwards; Electron, temp backend and
  listeners cleaned up): extras panel + all six tabs populated, gentle/clipboard note add +
  complete, ambience preset toggle, desk prefs -> `desk` command -> Mochi loaded in the avatar
  window (`desk pet loaded: mochi`, ~132 FPS, no page exceptions), lamp click -> Lighting 1.3,
  sketchbook doodle + 13-button picker, Question Jar + diary reply saved, Read with me loaded a
  4-chunk text document, booked mark, played through PocketTTS and paused, doodle sticker sent
  and answered by the local model with a rendered reply doodle, restored-history timestamps
  visible. No screenshots or image analysis were used.
- **Late-night follow-up (same local build, still uncommitted):** (1) fresh-PC setup fixes -
  `setup-stt.ps1` and `setup-chatterbox.ps1` no longer abort when Windows PowerShell 5.1 turns a
  native exe's stderr into a terminating error (all exe calls go through an `Invoke-Native` helper
  that relaxes `$ErrorActionPreference` for the call and streams pip output; the `py -3.x --version`
  probes were removed - `New-LilyVenv` tries `py -3.12`, `py -3.11`, then `python`; a venv pins
  Lily's interpreter so newer system Pythons never change what she runs). `stt-whisper.txt` was
  re-frozen from a fresh Python 3.12 venv to 27 STT-only pins (the old 56-package capture included
  `luxtts-onnx` / `piper_phonemize` / `librosa` extras that are never imported by `stt_worker.py`
  and that no longer install on 3.12). Same stderr hardening applied to `add-firewall-rule.ps1`
  and `wireguard-install.ps1`. Proven in throwaway empty-folder sandboxes (no venv/models/pip
  cache): STT exit 0 in ~35 s and a real test WAV transcribed; Chatterbox exit 0 in ~3.5 min;
  reruns report already installed; sandboxes removed. (2) Desktop-only **Voice engine: Off** reuses
  the existing `/api/tts/warm` POST with `engine: "off"` (same 401/403/415 guards; no new
  endpoint): the backend stops every TTS worker (`tts.unload('')`) and cancels giggle warm-up
  timers (`sfx.cancelWarmups()`); chat/pet skip speech and giggle fetches while Off; live-tested
  (worker process gone, preview spawns nothing, back-on works). (3) Launcher layout - project root
  holds only the `.bat` launchers; the four PowerShell scripts moved to `scripts\\` (root =
  parent of `$PSScriptRoot`; `.bat` wrappers call `%~dp0scripts\\...`; `stop-lily.ps1` now also
  closes the backend's `cmd /k node server.js` parent window). The D26 static check asserts the
  root layout, wrapper targets, root resolution and fresh-PC setup invariants; suite stays 96/96.
- **Limits / parked:** extras are desktop-only in this pass (phone timestamps parity + any phone
  surfacing of the new stores are TODO); Mochi/Lumi pick-up animation and Hangout M2 (Lily's VRM
  in the room) remain future work; the Modelfile honesty-rule example needs
  `ollama create lily-g4b -f Modelfile.lily-g4b` on existing installs (the live persona prompt
  already carries the rule). Nothing in this pass is committed or pushed.

---

*Last updated: 2026-12-28 late night (local/uncommitted: 8.18 extras/Hangout/Nano + fresh-PC setup fixes (PowerShell 5.1 native-stderr helper, 27-pkg STT freeze, sandbox-verified), Voice engine Off (unload via /api/tts/warm), root .bat-only launcher layout; suite 96/96) ; earlier 2026-12-27 night (8.17 Docked mode — single rebuilt release **v0.3.0**
(versionCode 6, versionName 0.3.0, `LilyPocket-0.3.0.apk` 20,935,883 B sha256
`7ba96273189e3dac…`), folding the truthfulness fix (internal v0.3.1) and the KEYone /
Android 8.1 pass (internal v0.3.2) into one release; interim v0.3.1/v0.3.2 releases
pruned): ncm* CDC-NCM tether detection, AOSP TetherSettings deep-link fallback, KEYone
paired + verified hint/deep link + no-false-Docked; KEYone Docked blocked by missing
Windows 10 CDC-NCM driver Code 28; APK 20,935,883 B v0.3.0 scanned clean, installed on
KEYone; earlier
UI truthfulness fix: onUsbDoorCleared() fail-closed + immediate reconnecting on
tether loss, ON_RESUME refresh, blue · Docked only for verified USB door, amber
cable-aware waiting hint; airplane-mode USB tethering CONFIRMED working; APK 20,935,879 B
v0.3.1 scanned clean, on-device tested; earlier v0.3.0: third encrypted door over USB
cable: UsbDock.kt subnet-only discovery, pinned TLS + default hostname verifier against
DNS SAN lily-pc, token 2xx validation, blue · Docked light + fallback, manual-tethering
deep-link compromise documented, docked-network.ps1 RNDIS->Private helper, generate-tls
SAN lily-pc, 78/78 checks, APK 21,070,998 B v0.3.0 scanned clean, live-tested with all
radios off; desktop Start/Stop .bat wrappers; earlier 8.16 universal APK + pairing screen - F1 resolved:
no token/cert/LAN IP compiled in; LilyPairing runtime TLS pinning + PairingScreen + menu
Pairing row; BuildConfig injection removed; empty trust anchors; APK 20,919,495 B
scanned clean (0 personal-data hits), installed on daily phone; 78/78 checks; earlier:
stranger-proof setup: setup-lily.bat now auto-installs
PocketTTS + STT (scripts/setup-stt.ps1: tts-env + Whisper base.en ~141 MB download) + optional
GPU voice (scripts/setup-chatterbox.ps1: cu124 PyTorch index + requirements) and creates the
local pairing token (scripts/ensure-pairing-token.ps1); .gitignore quote-pattern fix + ignores
assets/whisper and assets/luxtts; starter voice converted mp3 -> WAV (484,976 B) + phone
PocketTTS fallback; suite 78 passed, APK 31,151,311 B installed on the daily phone; earlier
2026-12-26: README factual sync: Qwen3-TTS engine removed -> 2-entry
TTS registry, default model lily-g4b:latest everywhere, Modelfile.lily-g4b on Huihui base, gradle
docs, suite 78 passed, APK rebuilt; 8.15 phone parity - greeting ritual + clock nudges ported
with Ritual.kt, new token-gated GET /api/memory/fresh (17 endpoints), bundled Lily.vrm (previous
avatar model renamed) + default voice lily cozy, Noah/Lily licence flags cleaned, starter pack ships via
.gitignore negations, 78-check suite; 8.14 F1 publish gate - token rotated + stripped from
tracked files, gitignored tunnel/pairing-token.txt, launcher reads it, APK build injects via
BuildConfig; 8.13 personality/clipboard
windows load via app:// - blank-window fix, network lock unchanged; 8.12 desktop Lighting
presets + gender-neutral desktop UI copy - no security-relevant change; 8.11 clipboard
prompt-leak fix - gated notes in the system field; 8.10 phone clipboard keyboard-layout fix;
8.9 WireGuard tunnel sync fix + launcher preflight; 8.8 phone persona persistence fix + neutral
settings copy; D19 HTTPS pass; OWASP Top 10:2025 final scorecard; D20 WireGuard setup
helper).*
