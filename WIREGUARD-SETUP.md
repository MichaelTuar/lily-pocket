# WireGuard setup guide - Lily Pocket to Lily Desktop

This is the friendly, step-by-step guide for connecting **Lily Pocket** (your phone) to
**Lily Desktop** (your PC) over a private **WireGuard** tunnel - at home on Wi-Fi and,
after one router step, anywhere on cellular data.

- Want the design and security reasoning instead? See [`WIREGUARD.md`](WIREGUARD.md) and
  decisions D13, D19, D20 in [`SECURITY-DECISIONS.md`](SECURITY-DECISIONS.md).
- New to the words? There is a plain-English glossary in
  [`SECURITY-REVIEW.md`](SECURITY-REVIEW.md) section 8.4.

---

## What you will end up with

In the WireGuard app on your phone you will have two tunnels, and in Lily Pocket the link
light turns **green**:

| Tunnel in WireGuard | Use it when | What it needs |
|---|---|---|
| **Lily Home** | Your phone is on the **same Wi-Fi** as your PC | Nothing extra - no router changes |
| **Lily Away** | You are on **cellular data** or any other Wi-Fi, away from home | One port-forward in your router (UDP 51820) + a home internet connection with a real public IP |

- **Green light** = WireGuard tunnel + HTTPS with Lily's pinned certificate (double
  encrypted on this path).
- **Yellow light** = home Wi-Fi fallback, still HTTPS (encrypted), used when WireGuard
  is off. You do **not** need the tunnel just to use Lily at home.
- **Red light** = neither door answered (usually: phone mode is not running on the PC).

**What WireGuard is, in three sentences.** It is a small VPN that makes one encrypted
tunnel between two devices you own - your phone and your PC - with no account, no cloud,
and no third party. Each end has a keypair; every packet is encrypted and only the other
device can read it. Strangers who knock on the tunnel's port get no reply at all - it is
a door that does not exist until you knock with the right key.

The tunnel is **split**: only Lily's private tunnel address (`10.66.0.1`) goes through
it. Your normal browsing and apps stay on your normal connection. And because of D19,
Lily's own traffic inside the tunnel is **still HTTPS** with the certificate only your
phone trusts.

---

## What you need (checklist)

- [ ] **Windows 10 or 11** with Lily Desktop working (see the `lily-desktop` repo README
      and `INSTALL.md`).
- [ ] **Phone mode set up on the PC**: run `lily-desktop\setup-lily.bat` and answer **Yes**
      to the phone step. That makes your HTTPS certificate and adds the Private-profile
      firewall rule for TCP 3443.
- [ ] **Lily Pocket installed** on an Android phone (built from the `lily-pocket` repo -
      see its README).
- [ ] **WireGuard for Windows** on the PC - official site:
      <https://www.wireguard.com/install/>. Install it and open it once.
- [ ] **WireGuard on your phone** - the official app from the Play Store, published by
      "WireGuard Development Team" (package `com.wireguard.android`). Free, open source,
      no account.
- [ ] Both devices on the **same Wi-Fi** for the first test.
- [ ] For **Lily Away** only: access to your router's admin page (usually at
      `http://10.0.0.1`, or whatever is printed on the router sticker).

---

## Part 1 - Run the helper on the PC (about two minutes)

In your `lily-desktop` folder, double-click **`wireguard-setup.bat`**.

It walks through everything on the PC:

1. **Checks** Node.js and WireGuard for Windows (if WireGuard is missing it points you to
   the official download above and stops - nothing is broken).
2. **Makes fresh keys** just for this PC and this phone, using WireGuard's own `wg.exe`.
   Keys are created on the PC, never printed on screen, and never uploaded.
3. **Detects this PC's home-network address** (for example `192.168.1.50`) and shows it.
4. **Looks up your public (internet) address once**, through `api.ipify.org`, so it can
   build the Away QR code. This is the helper's only network call. (If you are offline it
   simply skips the Away QR; the Home QR still works.)
5. **Writes the tunnel files** into `lily-desktop\tunnel\wireguard\` - a **gitignored**
   folder that stays on your PC. It never touches `lily-pocket` or the internet again.
6. **Opens `wireguard-qr.html` in your browser** - one page with the two QR codes:
   **Lily Home** (green card) and **Lily Away** (blue card).
7. **Offers to install the PC tunnel** - answer **Yes** and approve the Windows
   Administrator (UAC) prompt. This is the same kind of prompt as `setup-lily.bat`'s phone
   step. It does three things:
   - adds/checks two **Private-profile only** firewall rules: TCP 3443 (the HTTPS phone
     door) and UDP 51820 restricted to `wireguard.exe`;
   - installs the Windows service `WireGuardTunnel$lily-pc`, so the PC tunnel starts
     automatically at boot;
   - marks the tunnel adapter `lily-pc` (`10.66.0.1`) as a **Private** network, which is
     what lets the TCP 3443 rule admit Lily's traffic over the tunnel.
8. **Keeps the PC tunnel and the QR codes in sync.** If this PC already has a `lily-pc`
   tunnel from a different folder, its old keys will not match the new QR codes. The helper
   notices that and asks **"Switch the PC tunnel to this new setup so the new QR codes
   work?"** - press **Enter** (the default is **Yes**) and approve UAC. It replaces the old
   `lily-pc` tunnel with the new setup. At the end it **verifies** that the running tunnel
   points at `tunnel\wireguard\lily-pc.conf` and that `10.66.0.1` is up. If anything did
   not line up, it says exactly what to do next instead of leaving you guessing.

**What the helper creates in `tunnel\wireguard\`:**

| File | What it is |
|---|---|
| `lily-pc.conf` | This PC's tunnel config (contains the PC's private key) |
| `lily-phone-home.conf` | Phone config for home Wi-Fi - placed in the Lily Home QR |
| `lily-phone-remote.conf` | Phone config for cellular / away - placed in the Lily Away QR |
| `lily-phone-home-qr.png` / `lily-phone-remote-qr.png` | The QR code images |
| `wireguard-qr.html` | Both QR codes on one page, opened in your browser |

> **Keep this folder private.** The configs and QR codes contain private keys. Do not
> share screenshots of the QR page, the PNG files, or the folder. `tunnel/` is already in
> `.gitignore`, so it will not be published with the desktop repo.

**If you skipped the install question or cancelled UAC:** the new QR codes will not connect
yet. Run `wireguard-setup.bat` again and answer **Yes** to the install/switch questions.
When it asks "Replace it with a brand-new setup?", answer **n** to keep your existing keys
and QR codes - the helper will still go on to install (or switch) the PC tunnel for you.
If it asks to switch an old `lily-pc` tunnel, press **Enter** (Yes). Or do it by hand:
open WireGuard for Windows, remove any old `lily-pc` tunnel, choose **Add Tunnel**, pick
`lily-desktop\tunnel\wireguard\lily-pc.conf`, and click **Activate**.

---

## Part 2 - Install WireGuard on your phone

1. Open the **Play Store** on your phone and install **WireGuard** by *WireGuard
   Development Team* (the official app).
2. Open the WireGuard app. You will see an empty tunnel list and a blue **+** button.
3. Tap **+** -> **Create from QR code**. Allow the camera permission while using the app.
4. Point the camera at the **Lily Home** QR code on your PC screen (the green card in
   `wireguard-qr.html`).
5. The app shows a tunnel setup screen. Name it **Lily Home**, tap **Create** / **Save**,
   and leave the switch **off** for now.
6. Tap **+** again -> **Create from QR code**, and scan the **Lily Away** QR code (the blue
   card). Name it **Lily Away** and save it. (If the helper could not make an Away QR, the
   page explains how to get it later.)
7. Done - both tunnels now live in the app. **Use only one at a time**: Android allows one
   active VPN, and both Lily tunnels use the same phone tunnel address. If you use another
   VPN app, turn it off before turning on a Lily tunnel.

> If the camera will not open: phone **Settings** -> **Apps** -> **WireGuard** ->
> **Permissions** -> allow **Camera**. You can also zoom the browser page on the PC to
> make the QR bigger.

---

## Part 3 - First test on home Wi-Fi (green light at home)

1. On the **PC**, start **phone mode** - double-click **`Start Lily Phone.lnk`** (or run
   `start-lily-phone.ps1`). The desktop-only `Start Lily` launcher does not open the
   phone door. Before it starts the backend, it prints a short phone-link check: is the
   PC tunnel installed and running from `tunnel\wireguard\`? If not, it tells you to run
   `wireguard-setup.bat` again - follow that hint. (It still launches, because the
   encrypted home Wi-Fi door works without the tunnel.)
2. On the **phone**, connect to the **same Wi-Fi** as the PC.
3. In the WireGuard app, turn **Lily Home** on with its switch. Wait a few seconds - it
   should show connected / a recent handshake.
4. Open **Lily Pocket**. The light should be **green** and chat works.

**If you turn WireGuard off at home,** Lily still works - the light turns **yellow** and
the app uses the encrypted home Wi-Fi door (`https://<your PC's LAN IP>:3443`). That is
the safe fallback, not a failure. Green just means the tunnel is carrying the traffic.

---

## Part 4 - Use Lily away from home (cellular data)

Away from home, your phone has to reach your PC across the internet. Your PC sits behind
your router, so the router needs **one door** open for WireGuard: **UDP port 51820**. This
is the only part the helper cannot do for you, because every router's menu is different.

### Step 1 - Give the PC a fixed home address

The port-forward has to point at your PC's home-network IP (for example `192.168.1.50`,
printed by the helper in Part 1). Home routers rent these addresses by DHCP and can
change them. In your router's admin page, find **DHCP Reservation** / **Static Lease** /
**Bind IP to MAC** and reserve that address for the PC. (Skip this and the Away tunnel
may work today and stop the next time the lease moves.)

### Step 2 - Forward UDP 51820 to the PC

1. Open a browser and go to your router's admin address (often `http://10.0.0.1` - check
   the sticker on the router; the admin password is usually on the sticker too).
2. Find the **Port Forwarding** section. It may be called *Port Forwarding*, *Virtual
   Server*, or *NAT Forwarding*.
3. Create one rule:

   | Field | Value |
   |---|---|
   | Name / Service | `Lily WireGuard` |
   | Protocol | **UDP** (not TCP) |
   | External / Public port | `51820` (or range `51820-51820`) |
   | Internal / Private port | `51820` |
   | Internal / Device / LAN IP | your PC's home-network IP (e.g. `192.168.1.50`) |
   | Enable | Yes / ticked |

4. Save / Apply. If the router asks to reboot, let it.
5. If the router offers both IPv4 and IPv6 forwarding, set up the IPv4 rule - the Away QR
   uses an IPv4 address.

### Step 3 - Make sure you are not behind CGNAT

Compare the **public IP** the helper printed in Part 1 with the **WAN / Internet address**
shown on your router's status page:

- **They match** -> you have your own public IP; port-forwarding will work.
- **They differ** (for example the router's WAN IP is `100.64.x.x`, or a private
  `192.168.x.x`/`10.x.x.x` address) -> your internet provider shares one public address
  among many customers ("CGNAT") or you have two routers stacked ("double NAT"). A
  port-forward on your router cannot open a door that the provider's shared address never
  forwards. Options: call your provider and ask for a public IP, put their modem in bridge
  mode, or use a relay - see the options table in [`WIREGUARD.md`](WIREGUARD.md).

### Step 4 - Check the Windows side

The helper already added the firewall rule `Lily WireGuard door (UDP 51820)` for
`wireguard.exe` on the **Private** network profile. Confirm your home Wi-Fi is set to
**Private** on Windows: **Settings** -> **Network & internet** -> **Wi-Fi** -> your
network -> **Private network**. (Home networks almost always are.)

### Step 5 - Test on cellular data

1. On the phone, turn **Wi-Fi OFF** and make sure cellular data is on.
2. In the WireGuard app, turn **Lily Home** off, then turn **Lily Away** on. It should
   show connected / a recent handshake.
3. Open **Lily Pocket** - the light should be **green** and chat should work.

### If your home internet address changes later

Home internet providers give out addresses that can change (after a modem reboot, or
every few weeks). The sign: **Lily Home works, Lily Away stops connecting**. Fix it by
running `wireguard-setup.bat` again: answer **y** to replace the setup (it makes new keys
and new QR codes), answer **Yes** to install the PC tunnel again, then in WireGuard on
your phone delete the two old Lily tunnels and scan the two new QR codes. (Both are
re-scanned because the keys rotate together.)

---

## Part 5 - Day-to-day use

| Where you are | What to do on the phone | Light |
|---|---|---|
| Home, same Wi-Fi as the PC | Turn **Lily Home** on in WireGuard (or leave WireGuard off - the fallback works) | Green with tunnel, yellow without |
| Away from home, cellular data | Turn **Lily Away** on in WireGuard | Green |
| Not using Lily | Turn the Lily tunnel off in WireGuard | - |

- **One tunnel at a time.** Turn Lily Home off before turning Lily Away on (or the
  reverse).
- **Battery:** the phone tunnel sends a tiny keepalive every 25 seconds while it is on.
  Turn it off when you are not using Lily.
- **PC must be on** (and phone mode running) for the phone to reach Lily, whether you use
  the tunnel or the Wi-Fi fallback.

---

## Part 6 - Troubleshooting

**WireGuard on the phone says "no handshake" / never connects on home Wi-Fi**
- Is the PC on, awake, and running **phone mode** (`Start Lily Phone.lnk`)?
- Look at the **phone-link check** that `Start Lily Phone` prints: if the PC tunnel is
  missing, stopped, or from a different folder, run `wireguard-setup.bat` and answer
  **Yes** (press Enter) to the switch/install questions.
- Is the phone really on the same Wi-Fi as the PC?
- Did the PC's home-network IP change? Run `wireguard-setup.bat` again to make fresh QR
  codes (and update your router's port-forward if you use Away).

**WireGuard connects at home but "no handshake" on cellular data (Lily Away)**
- The router port-forward is missing or wrong: protocol must be **UDP**, external and
  internal port **51820**, internal IP = the PC's current home-network IP. Do Step 2 again.
- You may be behind CGNAT / double NAT (Part 4, Step 3).
- Your home public IP changed (see "If your home internet address changes later").
- Your home Wi-Fi network is set to **Public** on Windows, so the UDP 51820 firewall rule
  does not apply - set it to Private.
- Another VPN app is active on the phone - Android only allows one at a time.

**The tunnel shows connected, but Lily's light is yellow or red**
- **Yellow** means the phone fell back to the home Wi-Fi door - it is not using the
  tunnel, and the PC's HTTPS door is not answering. Check that phone mode is running on
  the PC (`Start Lily Phone.lnk`, not the desktop-only launcher).
- **Red** means neither door answered. Start phone mode on the PC and check the firewall
  rule: `netsh advfirewall firewall show rule name="Lily phone door (HTTPS 3443)"` (the
  helper adds it).
- If you generated a new HTTPS certificate or rebuilt the PC's address, open Lily
  Pocket → menu → Connection → Pairing…, enter the new PC LAN IP and pick the new
  `lily-cert.pem`, then tap Connect (no rebuild needed).
- If you ran `wireguard-setup.bat` again and got **new keys**, you must also have
  answered **Yes** to the install question (PC side) and scanned the new QR codes (phone
  side). Old QR codes stop working with new keys. `Start Lily Phone` also warns you at
  launch if the PC tunnel is older than the setup in `tunnel\wireguard\`.

**The QR code will not scan**
- Make the browser page bigger (Ctrl + plus) or open the PNG files
  (`lily-phone-home-qr.png`, `lily-phone-remote-qr.png`) directly; turn the screen
  brightness up; hold the phone steady and fill the camera frame with the code.
- Allow camera permission for WireGuard in Android settings.
- Never type the config by hand - always scan the QR or import the `.conf` file.

**The helper asks: "Switch the PC tunnel to this new setup?"**
- This PC already has a `lily-pc` tunnel from another folder. Its keys do not match the
  new QR codes. Press **Enter** (Yes) to switch it - the helper removes the old `lily-pc`
  tunnel and installs the new one under the same UAC click. Answer **n** only if you
  intend to keep using the old QR codes with the old tunnel (the helper will warn you
  loudly that the new QR codes will not connect).
- If you answer **n** and change your mind later, just run `wireguard-setup.bat` again:
  keep the existing setup files when asked, then say **Yes** to switching the tunnel.

**I lost the QR page or PNG files**
- They live in `lily-desktop\tunnel\wireguard\` (open `wireguard-qr.html`). If the whole
  folder was deleted, run `wireguard-setup.bat` again: it makes new keys and QR codes,
  answer **Yes** to install/switch, then scan the new codes. The helper verifies that the
  running PC tunnel matches the new setup at the end.

**I want to check the firewall rules**
- In a normal terminal:
  `netsh advfirewall firewall show rule name="Lily phone door (HTTPS 3443)"`
  and `netsh advfirewall firewall show rule name="Lily WireGuard door (UDP 51820)"`.
  Both should be enabled, inbound, allow, on the Private profile.

---

## Part 7 - Privacy and security notes

- **Fresh keys every time.** The helper generates new keys on your PC with `wg.exe`. It
  never reuses keys from this guide's authors and never prints private keys to the screen.
- **Nothing is uploaded.** Making keys, configs, QR codes, and the QR page all happen
  locally. The only network call is one lookup of your public IP at `api.ipify.org` so
  the Away QR has the right address. (If you prefer, pass `-NoWanLookup` or `-WanIp skip`
  to skip it and make only the Home QR.)
- **QR codes are sensitive.** A scanned QR contains the phone's private key. Keep the
  PNG files, the QR page, and `tunnel\wireguard\` to yourself; they are covered by
  `.gitignore` and are not part of any public repo.
- **No third party in the path.** There is no WireGuard account, no cloud relay, and no
  telemetry. The tunnel runs directly between your phone and your PC.
- **Two layers on the tunnel.** Inside WireGuard, Lily still speaks HTTPS with the pinned
  self-signed certificate and the pairing token (decision D19). The tunnel does not
  replace HTTPS - it wraps it.
- **Only Lily's tunnel address is routed.** `AllowedIPs` is just `10.66.0.1/32`, so
  ordinary phone traffic never goes through your home PC.
- **Strangers see a silent port.** UDP 51820 ignores packets that are not
  cryptographically addressed to the tunnel. The firewall rule is Private-profile only
  and scoped to `wireguard.exe`.
- **Local QR drawing only.** QR images are rendered by a vendored copy of the
  MIT-licensed `qrcode-generator` library in
  `lily-desktop\scripts\vendor\` - no external QR website is involved.

---

## Part 8 - Manual reference and removing everything

**Useful paths and names**

| Thing | Value |
|---|---|
| Helper | `lily-desktop\wireguard-setup.bat` |
| Generated files | `lily-desktop\tunnel\wireguard\` (gitignored) |
| PC tunnel config | `lily-desktop\tunnel\wireguard\lily-pc.conf` |
| PC tunnel service | `WireGuardTunnel$lily-pc` (set to start automatically) |
| PC tunnel adapter / address | `lily-pc` / `10.66.0.1` |
| Phone tunnel address | `10.66.0.2` |
| Lily app's tunnel door | `https://10.66.0.1:3443` |
| Firewall rules | `Lily phone door (HTTPS 3443)` and `Lily WireGuard door (UDP 51820)` |
| Router step (Away only) | Forward **UDP 51820** to the PC's home-network IP |

**Helper options** (for running it from PowerShell:
`powershell -NoProfile -ExecutionPolicy Bypass -File ".\scripts\wireguard-setup.ps1" <flags>`):

- `-OutDir <path>` - write the generated files somewhere else
- `-LanIp <ip>` - override the auto-detected home-network IP
- `-WanIp <ip>` - set the public IP yourself (skips the one-time lookup); `-WanIp skip`
  makes only the Home QR
- `-Force` - replace an existing setup without asking
- `-NoInstall` - only write files and QR codes; skip the UAC install step
- `-NoOpen` - do not open the QR page in the browser
- `-NoWanLookup` - do not look up the public IP (Home QR only)
- `-ReplaceTunnel` - switch an existing `lily-pc` tunnel from another folder without
  the switch question (still needs the UAC Yes)

**If you re-run the helper:** if a setup already exists it asks before replacing, because
new keys make the old QR codes stop working. Answer **n** to keep the existing keys and QR
codes - the helper still checks/installs the PC tunnel so both sides match. Answer **y**
to make fresh keys (then scan the new QR codes; old ones stop working).

**To remove the tunnel**

1. Phone: open WireGuard and delete the **Lily Home** and **Lily Away** tunnels.
2. PC: open WireGuard for Windows and delete the `lily-pc` tunnel, or in an
   Administrator PowerShell run:
   `"C:\Program Files\WireGuard\wireguard.exe" /uninstalltunnelservice lily-pc`
3. Optional firewall cleanup (Administrator PowerShell):
   `Remove-NetFirewallRule -DisplayName "Lily WireGuard door (UDP 51820)"`
   and, if you are also done with phone mode,
   `Remove-NetFirewallRule -DisplayName "Lily phone door (HTTPS 3443)"`.
4. Optional file cleanup: delete `lily-desktop\tunnel\wireguard\` (keys + QR codes).

---

## Honest limits

- The helper does **not** install WireGuard itself, install the phone app, scan QR codes,
  or change your router. It cannot fix CGNAT or an ISP that blocks port-forwarding.
- It is written for **Windows 10/11** (PowerShell 5.1) and **Android** (Lily Pocket's
  platform). The WireGuard phone app also exists on other platforms, but this guide does
  not cover them.
- Lily Pocket is a **universal app** (finding F1 solved): the PC's LAN IP, pairing token
  and public certificate are entered once on its pairing screen and nothing personal is
  compiled into the APK. The tunnel address `https://10.66.0.1:3443` is always the same,
  so the helper's tunnel works with it directly; the home Wi-Fi address and certificate
  come from `lily-desktop\setup-lily.bat` (phone step). Copy `lily-cert.pem` to the phone
  for pairing.
- The helper verifies the PC side (service + config + tunnel address) and `Start Lily
  Phone` checks it again at launch; it cannot inspect your phone. If you scanned an older
  QR code, delete that tunnel in the WireGuard app and scan the current one from
  `wireguard-qr.html`.
- The setup helper uses standard WireGuard commands; the exact service-install path can
  differ slightly between WireGuard for Windows releases. If the service does not start,
  open WireGuard on the PC once (it finishes its driver setup) and run the helper again,
  or add `lily-pc.conf` through the WireGuard app's **Add Tunnel** button.

---

*Want the whole story? [README.md](README.md) for the app, [WIREGUARD.md](WIREGUARD.md)
for the tunnel design and build log, [SECURITY-REVIEW.md](SECURITY-REVIEW.md) for the
audit.*
