# WireGuard — the zero-trust tunnel (design story + build log)

> **Setting this up on your own PC and phone?** Follow the friendly step-by-step in
> **[WIREGUARD-SETUP.md](WIREGUARD-SETUP.md)** and run `lily-desktop\wireguard-setup.bat`.
> It makes fresh keys, both QR codes (Home = same Wi-Fi, Away = cellular), the
> Private-profile firewall rules, and the PC tunnel service for you, then opens the QR page
> in your browser. This file is the design reasoning and the build history.

This guide made Lily reachable **from anywhere**, encrypted — the "never trust the
network" endgame. It was built and verified on 2026-12-24 (see the progress log below).
On 2026-12-25, decision D19 put **HTTPS with a pinned self-signed certificate** on top:
both doors — the WireGuard tunnel and the home-Wi-Fi fallback — are now HTTPS on port
**3443**, never plaintext. WireGuard remains the preferred path (green light); the
home-Wi-Fi fallback is the encrypted yellow light.

---

## The shape of it

```
  PHONE (anywhere)                 TUNNEL                PC (home)
  WireGuard app  ═══ encrypted ═══ 10.66.0.2 ↔ 10.66.0.1 ═══ HTTPS :3443 (pinned cert + token)
  10.66.0.2                                10.66.0.1
```

- The PC gets a WireGuard interface with a private tunnel IP (**10.66.0.1**).
- The phone gets one too (**10.66.0.2**).
- They exchange public keys; each adds the other as a peer.
- The phone's app then talks to **`https://10.66.0.1:3443`** — the same backend, but the
  traffic rides the WireGuard tunnel *and* is wrapped in TLS with the pinned Lily
  certificate (double-encrypted on this path).
- **No port is forwarded to the internet.** WireGuard ignores any packet that isn't
  cryptographically addressed to it — a door that doesn't exist until you knock with
  the right key.

---

## What you need

1. **WireGuard on the PC** — install from <https://www.wireguard.com/install/> (Windows).
2. **WireGuard on the phone** — the official app from the Play Store.
3. ~10 minutes and both devices handy.
4. For the app: the HTTPS certificate from `lily-desktop/scripts/generate-tls-cert.ps1`
   (D19 — see the desktop README/INSTALL phone section), plus phone mode running.

> Note: the helper (`wireguard-setup.bat`, D20) generates fresh WireGuard keys locally
> with `C:\Program Files\WireGuard\wg.exe` and draws the QR codes locally with a vendored
> MIT QR library. For Lily's HTTPS certificate, **no openssl is needed** —
> `generate-tls-cert.ps1` uses PowerShell's built-in PKI cmdlets (see D19 in
> `SECURITY-DECISIONS.md`).

---

## Step-by-step (together, in the morning)

### 1. Make the keys (both devices)
Open WireGuard on the PC and phone. Each "add tunnel" generates a keypair. Copy down:
- PC **public key**
- Phone **public key**
- (Private keys stay on each device — never shared.)

### 2. PC tunnel config
In the WireGuard app on the PC (or `wg0.conf`), something like:
```ini
[Interface]
PrivateKey = <PC_PRIVATE_KEY>
Address = 10.66.0.1/24
ListenPort = 51820

[Peer]
# Phone
PublicKey = <PHONE_PUBLIC_KEY>
AllowedIPs = 10.66.0.2/32
```

### 3. Phone tunnel config
In the WireGuard app on the phone:
```ini
[Interface]
PrivateKey = <PHONE_PRIVATE_KEY>
Address = 10.66.0.2/24

[Peer]
# PC
PublicKey = <PC_PUBLIC_KEY>
AllowedIPs = 10.66.0.1/32
Endpoint = <PC_REACHABLE_ADDRESS>:51820   # see "the away problem" below
PersistentKeepalive = 25
```

### 4. Connect + verify
- Activate both tunnels.
- From the phone (on LTE, WiFi off), `ping 10.66.0.1` — if it answers, the tunnel is up.

### 5. Point the app at the tunnel
No code edit is needed: the tunnel door is fixed at `https://10.66.0.1:3443`
(`LilyConfig.TUNNEL_BASE_URL`, decision D19 — HTTPS on port 3443). On Lily Pocket's
pairing screen (first run, or menu → Connection → Pairing…) enter the PC's LAN IP, the
token from `lily-desktop\tunnel\pairing-token.txt`, and the public certificate
`lily-desktop\tunnel\tls\lily-cert.pem`. The 30-second health check probes the
WireGuard tunnel door first (green light) and falls back to the home-LAN door only when
the tunnel isn't answering (yellow light) — so with the tunnel on every request rides
the tunnel, at home **and** away, with HTTPS inside it.

> **D19 update:** the backend's plain HTTP now listens on **127.0.0.1:3001 only** (the
> desktop). Phone mode (`start-lily-phone.ps1`) also opens **HTTPS on `0.0.0.0:3443`**
> using the self-signed certificate in `lily-desktop/tunnel/tls/`. The phone's
> network-security config disables cleartext everywhere and trusts **no default CA**;
> every request pins the single certificate the user imported at pairing, so it rejects
> any other server certificate. Loopback stays exempt from the token, the phone
> (10.66.0.2) is "remote," and the token gate still applies to both phone doors. If the
> certificate is missing or broken, phone mode exits instead of falling back to plaintext.

---

## ⚠️ The one hard part: "the away problem"

At **home**, the phone and PC are on the same network — the tunnel is trivial (Endpoint =
the PC's LAN IP). The real question is **away from home** (LTE/5G): the phone must reach
the PC's `ListenPort` (51820/UDP) across the internet, but the PC sits behind a home
router. Three ways to solve it, in order of preference:

| Option | How | Privacy | Effort |
|---|---|---|---|
| **A. Public IP + port-forward** | If the home connection has a public IP, forward UDP 51820 to the PC. WireGuard still ignores unauthenticated packets. | High (no third party) | Low *if* you have a public IP |
| **B. Self-hosted relay (VPS)** | A tiny cheap VPS runs a WireGuard relay; phone and PC both connect out to it. The VPS forwards bytes but **cannot read them** (E2E encrypted). | High (VPS sees only ciphertext) | Medium |
| **C. Tailscale/ZeroTier** | WireGuard-based, handles NAT traversal for you. Easiest, but uses a third-party coordination server (traffic is still E2E encrypted). | Medium (trust the coordinator) | Low |

**Most home connections are behind CGNAT (no public IP)** — so Option A may not be
available. That makes **B (self-hosted relay)** the privacy-preserving "works anywhere"
answer, or **C** if convenience wins. We'll pick together in the morning based on what
your internet actually gives us. The app code is identical either way — only the
`Endpoint` and tunnel addresses change.

### ✅ VERDICT (2026-12-23): Option A is confirmed — the internet gives us a real public IP

From the modem's gateway page tonight (DOCSIS cable) — *exact addresses redacted from
this public copy*:
- **WAN IP `<home WAN IP>` = exactly what the internet sees** (api.ipify.org agreed) → no
  CGNAT → direct port-forward (UDP 51820 → the PC), zero third parties. The purest
  tunnel on the table.
- Real IPv6 as well (`<delegated IPv6 prefix>`) — a future bonus path, not needed
  for the plan.

Two checklist items the modem facts created:
1. **DHCP reservation for the PC on the router** — the IPv4 lease is ~1 day, and the
   port-forward points at 192.168.1.50. One checkbox; do it before forwarding.
2. **The IP-rotation plan** — Rogers residential IPs are typically *dynamic* despite
   feeling static. When the IP rotates, the phone's `Endpoint` goes stale. Options,
   decided together at build time: (a) free DDNS hostname + tiny PC-side updater
   (convenient; the DDNS provider learns your IP↔name mapping — a small, honest trust),
   (b) manual re-check when it breaks (pure; annoying), (c) Option B relay (most private
   "works anywhere"; medium effort).

The "is WireGuard a single point of failure?" question — answered in full in
`SECURITY-REVIEW.md` §5: **the tunnel fails dark, not open.** An availability SPOF,
never a confidentiality SPOF.

### Progress log
- **2026-12-24: HOME TUNNEL BUILT + VERIFIED.** Adapter `lily-pc` up at 10.66.0.1,
  phone tunnel "Lily" active, ping 3/3 both directions, and app-level HTTP proven
  through the tunnel (401 no-token / **200 + health JSON with token**). One gotcha
  recorded for the future: Windows Firewall rules scoped with `-InterfaceAlias` do not
  match Wintun traffic — marking the adapter **Private** and relying on the
  profile-scoped LAN rule is what worked.
- Remaining: static UDP 51820 forward (router port-forwarding, NOT triggering — the PC
  is a passive listener and never knocks first), remote-QR LTE test, then point the app
  at the tunnel.
- **2026-12-24 (later): REMOTE PATH VERIFIED over real cellular** — Wi-Fi confirmed off
  (route table `rmnet_data0`, `wifi_on=0`); authenticated request through the tunnel →
  **200 + health JSON** from the phone across the public internet via the UDP 51820
  forward. App flipped to the tunnel address. **The tunnel is DONE — home and away both
  proven. Lily answers from anywhere.** Remaining future item: the IP-rotation plan
  (DDNS vs manual re-check) for when the home IP changes.
- **2026-12-25 late: HTTPS ON BOTH DOORS (D19) — F5 resolved.** Plain HTTP moved to
  loopback-only `127.0.0.1:3001`; phone mode opens HTTPS on `0.0.0.0:3443` with a pinned
  self-signed certificate (RSA-2048/SHA-256, 10 years, SANs `10.66.0.1`, `192.168.1.50`,
  `127.0.0.1`, `localhost`). `BASE_URL = https://10.66.0.1:3443`,
  `LAN_BASE_URL = https://192.168.1.50:3443`; `network_security_config.xml` blocks
  cleartext everywhere and trusts only `@raw/lily_cert`; firewall rule for TCP 3443
  Private only. Live proof: phone `curl` → 401 with the public cert, TLS failure without
  it, connection refused on plaintext :3001; owner's eyes test: WireGuard off → **yellow**
  + chat works, WireGuard on → **green** + chat works. Security suite now 76/76. Full
  detail: `SECURITY-REVIEW.md` §8 and `SECURITY-DECISIONS.md` D19.
- **2026-12-27 late: pairing screen + universal APK (F1 solved).** The token, PC LAN IP
  and certificate are no longer compiled in: every build is the same APK, and the user
  enters them once on the pairing screen and imports the PC's public certificate (pinned
  at runtime with hostname verification on). If the LAN IP changes, re-run
  `generate-tls-cert.ps1 -Force` and pick the new certificate in the app — no rebuild.
  Full detail: `SECURITY-REVIEW.md` §8.16.

---

## Why this is worth the trouble

It's the whole philosophy in one diagram: **the network is assumed hostile, so we never
send a byte over it that isn't encrypted and cryptographically addressed to a machine you
own.** No open doors. No middleman who can read. The NetNavi reaches you from anywhere —
and nobody else's Net comes along.

*Built and verified 2026-12-24; hardened with HTTPS on both doors (D19) 2026-12-25.* 🛡️
