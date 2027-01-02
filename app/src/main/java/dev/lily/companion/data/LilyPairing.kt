package dev.lily.companion.data

import android.content.Context
import android.util.Base64
import dev.lily.companion.LilyConfig
import java.io.ByteArrayInputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Locale
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory

/**
 * Pairing (SECURITY-REVIEW F1 solved): the public APK ships with NO personal
 * data compiled in. On first launch the user enters their own PC's details:
 *
 *   - the PC's home-Wi-Fi IP (optional - only the WireGuard door is tried when
 *     left blank),
 *   - the 24-hex pairing token from lily-desktop\tunnel\pairing-token.txt,
 *   - the PC's public certificate (tunnel\tls\lily-cert.pem or lily-cert.der),
 *     picked through the system file picker (no extra permission needed).
 *
 * All three live only in this app's PRIVATE preferences (allowBackup=false).
 * HTTPS requests trust ONLY that imported certificate: LilyApi sets a custom
 * SSLContext built from it on every HttpsURLConnection, and hostname
 * verification stays on (the default verifier checks the certificate's IP SAN
 * against the address being called). No system or user CA is trusted.
 * D19's two encrypted doors (tunnel + LAN) are unchanged.
 */
object LilyPairing {
    private const val PREFS = "lily-pocket-state"
    private const val K_TOKEN = "pairingToken"
    private const val K_LAN_IP = "pairingLanIp"
    private const val K_CERT = "pairingCertDer" // base64 of the DER public certificate
    private const val K_VERIFIED = "pairingVerified"
    private const val MAX_CERT_BYTES = 64 * 1024

    @Volatile private var token: String = ""
    @Volatile private var lanIp: String = ""
    @Volatile private var usbIp: String = "" // Docked (USB) laptop address; memory-only, rediscovered
    @Volatile private var certDer: ByteArray? = null
    @Volatile private var verified: Boolean = false
    @Volatile private var cachedContext: SSLContext? = null
    @Volatile private var cachedDer: ByteArray? = null

    data class CertInfo(
        val der: ByteArray,
        val fingerprint: String,
        val subject: String,
        val validUntil: String,
    )

    data class Snapshot(val token: String, val lanIp: String, val cert: CertInfo?)

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Load saved pairing into memory (called from MainActivity.onCreate). */
    fun load(context: Context) {
        val p = prefs(context)
        token = p.getString(K_TOKEN, "") ?: ""
        lanIp = p.getString(K_LAN_IP, "") ?: ""
        val b64 = p.getString(K_CERT, "") ?: ""
        certDer = if (b64.isEmpty()) null else runCatching { Base64.decode(b64, Base64.NO_WRAP) }.getOrNull()
        verified = p.getBoolean(K_VERIFIED, false) && isConfigured()
    }

    /** Save the entered pairing (not yet verified - the screen runs the live check next). */
    fun save(context: Context, newToken: String, newLanIp: String, newCertDer: ByteArray?) {
        val b64 = if (newCertDer == null) "" else Base64.encodeToString(newCertDer, Base64.NO_WRAP)
        prefs(context).edit()
            .putString(K_TOKEN, newToken)
            .putString(K_LAN_IP, newLanIp)
            .putString(K_CERT, b64)
            .putBoolean(K_VERIFIED, false)
            .apply()
        token = newToken
        lanIp = newLanIp
        certDer = newCertDer?.copyOf()
        verified = false
        cachedContext = null
        cachedDer = null
    }

    /** True only after a pairing was saved AND the PC answered 2xx over pinned TLS. */
    fun setVerified(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(K_VERIFIED, value).apply()
        verified = value && isConfigured()
    }

    fun isVerified(): Boolean = verified

    fun isConfigured(): Boolean = token.isNotEmpty() && certDer != null

    val authToken: String get() = token

    /** The pinned PC certificate (DER) - used to validate the Game Night WebView's TLS. */
    fun certDerOrNull(): ByteArray? = certDer?.copyOf()

    /** Current values for the pairing screen (prefill on re-pairing). */
    fun snapshot(context: Context): Snapshot {
        val info = certDer?.let { parseCertificate(it, alreadyDer = true).first }
        return Snapshot(token, lanIp, info)
    }

    /**
     * Docked (USB) door: set after the phone discovers the laptop on its USB-tether
     * subnet (UsbDock + LilyApi.probeUsb verified it with the pinned cert + token).
     * Memory-only - never persisted, so a reboot always rediscovers. Null/blank clears it.
     */
    fun setUsbDoor(ip: String?) {
        usbIp = if (ip != null && isValidIpv4(ip)) ip.trim() else ""
    }

    fun usbIp(): String = usbIp

    fun usbBaseUrl(): String? = if (usbIp.isEmpty()) null else "https://$usbIp:${LilyConfig.PORT}"

    /**
     * Candidate base URLs: the Docked (USB) door when active (first - zero-network
     * cable link), the home-LAN door when a LAN IP was entered, then the fixed
     * WireGuard tunnel door. Empty until paired. The 30-second health poll orders
     * them USB -> tunnel -> LAN so the best available light wins.
     */
    fun doors(): List<String> {
        if (!isConfigured()) return emptyList()
        val list = ArrayList<String>(3)
        usbBaseUrl()?.let { list.add(it) }
        if (lanIp.isNotEmpty()) list.add("https://$lanIp:${LilyConfig.PORT}")
        list.add(LilyConfig.TUNNEL_BASE_URL)
        return list
    }

    /**
     * SSLSocketFactory that trusts ONLY the stored PC certificate. Cached until
     * the pairing changes. Null if there is no usable certificate.
     */
    fun sslSocketFactory(): SSLSocketFactory? {
        val der = certDer ?: return null
        val cached = cachedContext
        val cachedBytes = cachedDer
        if (cached != null && cachedBytes != null && cachedBytes.contentEquals(der)) {
            return cached.socketFactory
        }
        synchronized(this) {
            val again = cachedContext
            val againBytes = cachedDer
            if (again != null && againBytes != null && againBytes.contentEquals(der)) {
                return again.socketFactory
            }
            return runCatching {
                val cert = CertificateFactory.getInstance("X.509")
                    .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
                val ks = KeyStore.getInstance(KeyStore.getDefaultType())
                ks.load(null, null)
                ks.setCertificateEntry("lily-pc", cert)
                val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                tmf.init(ks)
                val ctx = SSLContext.getInstance("TLS")
                ctx.init(null, tmf.trustManagers, null)
                cachedDer = der.copyOf()
                cachedContext = ctx
                ctx.socketFactory
            }.getOrNull()
        }
    }

    /** A pairing token is the 24-hex value from tunnel\pairing-token.txt. */
    fun isValidToken(value: String): Boolean =
        Regex("^[0-9a-fA-F]{24}$").matches(value.trim())

    /** Strict dotted-quad IPv4 (no hostnames, no letters, no leading zeros). */
    fun isValidIpv4(value: String): Boolean {
        val parts = value.trim().split(".")
        if (parts.size != 4) return false
        if (value.trim() == "0.0.0.0") return false
        return parts.all { p ->
            p.isNotEmpty() && p.length <= 3 && p.all { it in '0'..'9' } &&
                (p == "0" || !p.startsWith("0")) && p.toInt() in 0..255
        }
    }

    /**
     * Parse a user-picked certificate file (PEM text or raw DER). The file must
     * be the PC's own self-signed certificate and still valid. Returns
     * (CertInfo, null) on success, or (null, plain-language reason) on failure.
     */
    fun parseCertificate(bytes: ByteArray, alreadyDer: Boolean = false): Pair<CertInfo?, String?> {
        if (bytes.isEmpty()) return Pair(null, "That file is empty.")
        if (bytes.size > MAX_CERT_BYTES) return Pair(null, "That file is too large to be a certificate.")
        val der = if (alreadyDer) bytes else runCatching { toDer(bytes) }.getOrNull()
            ?: return Pair(null, "That file is not a certificate (.pem or .der).")
        val cert = runCatching {
            CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(der)) as X509Certificate
        }.getOrNull() ?: return Pair(null, "That file is not a certificate (.pem or .der).")
        // Must be self-signed (the PC's own certificate, made by generate-tls-cert.ps1).
        val selfSigned = runCatching { cert.verify(cert.publicKey); true }.getOrDefault(false)
        if (!selfSigned) return Pair(null, "That certificate is not the PC's self-signed Lily certificate.")
        val expired = runCatching { cert.checkValidity(); false }.getOrDefault(true)
        if (expired) return Pair(null, "That certificate has expired - run setup-lily.bat again on the PC.")
        val digest = MessageDigest.getInstance("SHA-256").digest(der)
        val fp = digest.joinToString(":") { b ->
            (b.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase(Locale.US)
        }
        val until = runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(cert.notAfter)
        }.getOrDefault("?")
        return Pair(CertInfo(der, fp, cert.subjectX500Principal.name, until), null)
    }

    private fun toDer(bytes: ByteArray): ByteArray {
        val text = String(bytes, Charsets.US_ASCII)
        if (text.contains("-----BEGIN CERTIFICATE-----")) {
            val b64 = text.substringAfter("-----BEGIN CERTIFICATE-----")
                .substringBefore("-----END CERTIFICATE-----")
                .replace(Regex("\\s+"), "")
            return Base64.decode(b64, Base64.DEFAULT)
        }
        return bytes
    }
}
