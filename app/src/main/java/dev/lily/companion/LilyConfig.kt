package dev.lily.companion

/**
 * Fixed, non-personal settings for Lily Pocket.
 *
 * The details that belong to one PC - its pairing token, its home-Wi-Fi IP and
 * its public certificate - are NOT compiled into the app. Each user enters them
 * once on the pairing screen; they live only in app-private storage (see
 * LilyPairing.kt). That keeps every build identical and safe to publish
 * (SECURITY-REVIEW F1 solved: no token, cert or address in the APK).
 *
 * Decision D19: the phone only ever speaks HTTPS on port 3443 and trusts ONLY
 * the certificate the user imported. No cleartext, no public CA.
 *
 * Two encrypted doors (unchanged):
 *   - WireGuard tunnel (TUNNEL_BASE_URL): preferred. WireGuard wraps TLS, so
 *     the tunnel path is double-encrypted and works anywhere the tunnel is up.
 *   - Home-LAN fallback: https://<the PC's LAN IP the user entered>:3443, used
 *     when the tunnel is off AT HOME. It is HTTPS too, with the same pinned
 *     certificate. On cellular it doesn't route, so away from home the tunnel
 *     is geometrically the only path.
 */
object LilyConfig {
    // Lily's WireGuard tunnel address - the zero-trust door (WireGuard + TLS).
    // Fixed by the WireGuard setup helper (the PC side is always 10.66.0.1).
    const val TUNNEL_BASE_URL = "https://10.66.0.1:3443"
    const val PORT = 3443

    // Docked (USB) mode: the phone connects to the laptop's USB-tether IP (it
    // changes per session), but verifies the certificate against this stable
    // DNS name using Android's default hostname verifier. The PC certificate
    // carries it as a DNS SAN in addition to the IP SANs.
    const val USB_TLS_NAME = "lily-pc"

    // The persona the phone talks to. lily-qwen35 is the starter persona built by
    // setup-lily.bat and the manual Quick start; the desktop's own model dropdown
    // can stay on whatever it likes - each client names its own model per request.
    // (The currently installed pocket APK still sends lily-g4b:latest, which stays
    // installed on the PC as the rollback model until the next APK rebuild.)
    const val MODEL = "lily-qwen35:latest"

    // Milestone 3b: how the PC speaks her replies. Chatterbox = GPU, the rich voice
    // you generated in VoiceBox. It competes with Ollama for VRAM on a 6 GB card, and
    // the FIRST call after idle is slow (~77s) while the GPU worker loads - after that
    // the worker stays warm and it's quick. The "finding her voice" indicator covers
    // the wait. (pockettts = CPU fallback if VRAM ever bites.)
    const val VOICE = "lily cozy gentle and encouraging.wav"
    const val ENGINE = "chatterbox"
}
