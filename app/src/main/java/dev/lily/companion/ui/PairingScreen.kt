package dev.lily.companion.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.lily.companion.data.LilyApi
import dev.lily.companion.data.LilyPairing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

/**
 * First-run pairing (SECURITY-REVIEW F1 solved): the APK contains NO personal
 * data. The user enters their own PC's home-Wi-Fi IP, pairing token and public
 * certificate once. The certificate is picked with the system file picker and
 * pinned for every HTTPS request (see LilyPairing.kt). Nothing here is logged.
 */
@Composable
fun PairingScreen(onPaired: () -> Unit, onOpenOfflineGames: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = remember { LilyPairing.snapshot(context) }

    var token by remember { mutableStateOf(initial.token) }
    var lanIp by remember { mutableStateOf(initial.lanIp) }
    var cert by remember { mutableStateOf(initial.cert) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    val pickCert = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            status = null
            val bytes = withContext(Dispatchers.IO) {
                runCatching {
                    val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
                    input.use { src ->
                        val out = ByteArrayOutputStream()
                        val buf = ByteArray(8192)
                        var total = 0
                        while (true) {
                            val n = src.read(buf)
                            if (n <= 0) break
                            total += n
                            if (total > 64 * 1024) return@runCatching null // a cert is tiny
                            out.write(buf, 0, n)
                        }
                        out.toByteArray()
                    }
                }.getOrNull()
            }
            if (bytes == null || bytes.isEmpty()) {
                status = "Couldn't read that file. Pick lily-cert.pem or lily-cert.der from your PC's tunnel\\tls folder."
                return@launch
            }
            val (info, err) = withContext(Dispatchers.Default) { LilyPairing.parseCertificate(bytes) }
            if (info != null) {
                cert = info
                status = null
            } else {
                status = err ?: "That file is not a certificate."
            }
        }
    }

    fun connect() {
        if (busy) return
        val tok = token.trim()
        val ip = lanIp.trim()
        if (!LilyPairing.isValidToken(tok)) {
            status = "The pairing token is 24 letters/numbers (0-9, a-f) from tunnel\\pairing-token.txt on your PC."
            return
        }
        if (ip.isNotEmpty() && !LilyPairing.isValidIpv4(ip)) {
            status = "Enter your PC's home Wi-Fi IP like 192.168.1.50 (numbers and dots only), or leave it blank for WireGuard only."
            return
        }
        val chosen = cert
        if (chosen == null) {
            status = "Choose your PC's public certificate file first (lily-cert.pem or lily-cert.der)."
            return
        }
        busy = true
        status = null
        scope.launch {
            LilyPairing.save(context, tok, ip, chosen.der)
            LilyApi.onPairingChanged()
            when (val r = LilyApi.verifyPairing()) {
                is LilyApi.PairingResult.Ok -> {
                    LilyPairing.setVerified(context, true)
                    busy = false
                    onPaired()
                }
                LilyApi.PairingResult.WrongToken -> {
                    busy = false
                    status = "Your PC refused that pairing token (401). Check tunnel\\pairing-token.txt on your PC and try again."
                }
                is LilyApi.PairingResult.TlsError -> {
                    busy = false
                    status = "The certificate didn't match that address. Check the IP and make sure you picked the certificate from THIS PC (or re-run setup-lily.bat on the PC if its IP changed)."
                }
                LilyApi.PairingResult.Unreachable -> {
                    busy = false
                    status = "Couldn't reach your PC. Is \"Start Lily Phone\" running on the PC? Same Wi-Fi? If you only use WireGuard, turn the tunnel on."
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Connect to your PC",
            fontSize = 26.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "Lily Pocket is the phone half of Lily Desktop, and it talks only to your own PC. Nothing is pre-set in this app - enter your PC's details once and they stay on this phone.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(4.dp))

        OutlinedTextField(
            value = lanIp,
            onValueChange = { lanIp = it.trim().take(15) },
            label = { Text("PC home-Wi-Fi IP (LAN IP)") },
            placeholder = { Text("192.168.1.50") },
            supportingText = { Text("Optional - leave blank if you only connect over WireGuard.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        OutlinedTextField(
            value = token,
            onValueChange = { token = it.trim().take(24) },
            label = { Text("Pairing token") },
            supportingText = { Text("24 hex characters from lily-desktop\\tunnel\\pairing-token.txt on your PC.") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Text(
            text = "PC certificate",
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        TextButton(onClick = { pickCert.launch(arrayOf("*/*")) }, enabled = !busy) {
            Text(if (cert == null) "Choose certificate file…" else "Choose a different certificate…")
        }
        val c = cert
        if (c != null) {
            Text(
                text = "Certificate ready - valid until ${c.validUntil}",
                fontSize = 13.sp,
                color = Color(0xFF52B788),
            )
            Text(
                text = "SHA-256: ${c.fingerprint}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                text = "Pick lily-cert.pem (or lily-cert.der) from lily-desktop\\tunnel\\tls on your PC. It is the public half - the private key never leaves your PC.",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        val msg = status
        if (msg != null) {
            Text(text = msg, fontSize = 13.sp, color = Color(0xFFDD6B5F))
        }

        Spacer(Modifier.height(2.dp))
        Button(onClick = { connect() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (busy) "Checking your PC…" else "Connect")
        }

        Spacer(Modifier.height(2.dp))
        TextButton(onClick = onOpenOfflineGames, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Play Lily's Game Night offline (no PC needed)")
        }

        Spacer(Modifier.height(2.dp))
        Text(
            text = "The app trusts only the certificate you choose here and refuses any other - even one signed by a public authority. Everything on the wire is HTTPS on port 3443; nothing is sent to the cloud.",
            fontSize = 11.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
