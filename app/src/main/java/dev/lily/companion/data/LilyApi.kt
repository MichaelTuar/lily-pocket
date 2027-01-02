package dev.lily.companion.data

import android.util.Log
import dev.lily.companion.LilyConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.cert.CertificateException
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLException

/**
 * The thin line to the PC's brain - two encrypted doors (D13 + D19), pinned to
 * the certificate the user imported during pairing (F1 solved):
 *
 *   - WireGuard tunnel ([LilyConfig.TUNNEL_BASE_URL]): preferred. WireGuard
 *     wraps TLS, so the tunnel path is double-encrypted and works anywhere the
 *     tunnel is up.
 *   - Home-LAN fallback (https://<the PC's LAN IP the user entered>:3443): used
 *     when the tunnel is off AT HOME. It is HTTPS too, with the same pinned
 *     certificate - chat, voice, uploads and the pairing token are never
 *     plaintext on Wi-Fi. On cellular it doesn't route, so away from home the
 *     tunnel is geometrically the only path.
 *
 * Every connection goes through [connect], which sets an SSLContext that trusts
 * ONLY the stored PC certificate (LilyPairing.sslSocketFactory()). Hostname
 * verification stays on (default verifier, checks the certificate's IP SAN). No
 * system or user CA is trusted; there is no compiled-in certificate or token.
 * If the certificate fails to verify (wrong PC, changed address, expired, a
 * man-in-the-middle) the request fails closed: the light goes red, never a
 * plaintext retry and never a hop to another trust anchor.
 * The link light tells the truth about which door is open:
 * green = tunnel, yellow = encrypted LAN fallback, red = unreachable.
 *
 * Every call carries the pairing token the user entered (the desktop app, on
 * loopback, is exempt server-side). Built on HttpURLConnection/HttpsURLConnection
 * + coroutines - no networking dependency to chase.
 */
object LilyApi {

    private const val TAG = "LilyApi"

    /** Which door is open right now. Drives the link light; logged for the record. */
    enum class ConnectionMode { UNKNOWN, TUNNEL, LAN, USB, OFFLINE }

    @Volatile
    var connectionMode = ConnectionMode.UNKNOWN
        private set

    /** The URL in use - the LAN door when it answers, the tunnel when it doesn't. */
    @Volatile
    private var activeUrl: String = LilyConfig.TUNNEL_BASE_URL

    private fun setMode(mode: ConnectionMode) {
        if (connectionMode != mode) {
            Log.i(TAG, "connection: $mode")
            connectionMode = mode
        }
    }

    /** A door answered: it becomes the active URL, and the mode tells the light. */
    private fun noteSuccess(url: String) {
        activeUrl = url
        setMode(when {
            url == LilyConfig.TUNNEL_BASE_URL -> ConnectionMode.TUNNEL
            url == LilyPairing.usbBaseUrl() -> ConnectionMode.USB
            else -> ConnectionMode.LAN
        })
    }

    /** The active door didn't answer: aim at the other one for next time. */
    private fun noteFailure() {
        val doors = LilyPairing.doors()
        if (doors.size > 1) {
            activeUrl = if (activeUrl == doors[0]) doors[1] else doors[0]
        }
    }

    /**
     * Open an HTTPS connection to [path] on [baseUrl] and pin it to the stored
     * PC certificate. Refuses anything that is not https:// and throws if the
     * app is not paired (no trust anchor -> no connection, fail closed).
     */
    private fun connect(path: String, baseUrl: String = activeUrl, usbDoor: Boolean = false): HttpURLConnection {
        require(baseUrl.startsWith("https://")) { "Only https:// is allowed" }
        val factory = LilyPairing.sslSocketFactory()
            ?: throw IllegalStateException("Not paired")
        val conn = URL("$baseUrl$path").openConnection() as HttpURLConnection
        if (conn is HttpsURLConnection) {
            conn.sslSocketFactory = factory
            // Hostname verification stays ON (Android's default verifier).
            // Normal doors verify the certificate's IP SAN for the URL host.
            // Docked (USB): the URL uses the laptop's discovered USB-tether IP, so
            // the same default verifier checks the certificate against the stable
            // DNS name "lily-pc" instead. Never trust-all / never checks-off.
            if (usbDoor || (LilyPairing.usbBaseUrl() != null && baseUrl == LilyPairing.usbBaseUrl())) {
                conn.hostnameVerifier = HostnameVerifier { _, session ->
                    HttpsURLConnection.getDefaultHostnameVerifier().verify(LilyConfig.USB_TLS_NAME, session)
                }
            }
        }
        return conn
    }

    /** Forget which door last answered (call after the pairing changes). */
    fun onPairingChanged() {
        activeUrl = LilyPairing.doors().firstOrNull() ?: LilyConfig.TUNNEL_BASE_URL
        setMode(ConnectionMode.UNKNOWN)
    }

    /**
     * Docked (USB) door is gone (cable unplugged / USB tethering turned off):
     * forget the laptop address immediately, stop claiming the USB door, and aim
     * the next request at the remaining encrypted doors. Fail closed - the light
     * drops to reconnecting until [health] proves a real door is up again.
     */
    fun onUsbDoorCleared() {
        val hadUsb = LilyPairing.usbIp().isNotEmpty() || connectionMode == ConnectionMode.USB
        LilyPairing.setUsbDoor(null)
        if (hadUsb) {
            if (!LilyPairing.doors().contains(activeUrl)) {
                activeUrl = LilyPairing.doors().firstOrNull() ?: LilyConfig.TUNNEL_BASE_URL
            }
            setMode(ConnectionMode.OFFLINE)
        }
    }

    /** Probe a door's health quickly; true only if the backend answers 2xx. */
    private fun probe(url: String, connectMs: Int): Boolean {
        var conn: HttpURLConnection? = null
        try {
            conn = connect("/api/health", url).apply {
                requestMethod = "GET"
                connectTimeout = connectMs
                readTimeout = 4000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            return conn.responseCode in 200..299
        } catch (e: Exception) {
            return false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Which door is open? Order: Docked USB (blue light - cable only, zero network),
     * then the WireGuard tunnel (green, double-encrypted), then the home-LAN door
     * (yellow fallback). The best available door wins. Sets the active URL + mode;
     * the link light reads [connectionMode].
     */
    suspend fun health(): ConnectionMode = withContext(Dispatchers.IO) {
        val doors = LilyPairing.doors()
        if (doors.isEmpty()) {
            setMode(ConnectionMode.OFFLINE)
            return@withContext connectionMode
        }
        val usb = LilyPairing.usbBaseUrl()
        val ordered = ArrayList<String>(3)
        if (usb != null && doors.contains(usb)) ordered.add(usb)
        ordered.add(LilyConfig.TUNNEL_BASE_URL)
        doors.filter { it != LilyConfig.TUNNEL_BASE_URL && it != usb }.forEach { ordered.add(it) }
        var up = false
        for (url in ordered) {
            val timeout = when {
                url == usb -> 2500
                url == LilyConfig.TUNNEL_BASE_URL -> 3000
                else -> 4000
            }
            if (probe(url, timeout)) {
                noteSuccess(url)
                up = true
                break
            }
        }
        if (!up) setMode(ConnectionMode.OFFLINE)
        connectionMode
    }

    /**
     * Docked (USB) discovery validation: try one candidate laptop IP with the
     * pinned certificate, the "lily-pc" hostname check and the pairing token.
     * Only a 2xx health answer proves this host is the paired PC; an open port
     * or a 401 is never trusted.
     */
    suspend fun probeUsb(ip: String): Boolean = withContext(Dispatchers.IO) {
        if (!LilyPairing.isValidIpv4(ip)) return@withContext false
        var conn: HttpURLConnection? = null
        try {
            conn = connect("/api/health", "https://${ip.trim()}:${LilyConfig.PORT}", usbDoor = true).apply {
                requestMethod = "GET"
                connectTimeout = 2500
                readTimeout = 4000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            conn.responseCode in 200..299
        } catch (e: Exception) {
            false
        } finally {
            conn?.disconnect()
        }
    }

    /** Result of the pairing screen's live connection test. */
    sealed class PairingResult {
        data class Ok(val url: String, val mode: ConnectionMode) : PairingResult()
        object WrongToken : PairingResult()
        object Unreachable : PairingResult()
        data class TlsError(val detail: String) : PairingResult()
    }

    /**
     * Pairing check: after the user saves their PC address, token and imported
     * certificate, try each configured door once. 2xx = paired; 401 = the
     * certificate matched but the token is wrong; a TLS exception = certificate
     * or address mismatch; anything else = PC unreachable.
     */
    suspend fun verifyPairing(): PairingResult = withContext(Dispatchers.IO) {
        val doors = LilyPairing.doors()
        if (doors.isEmpty()) return@withContext PairingResult.Unreachable
        var tlsDetail: String? = null
        for (url in doors) {
            var conn: HttpURLConnection? = null
            try {
                conn = connect("/api/health", url).apply {
                    requestMethod = "GET"
                    connectTimeout = 4000
                    readTimeout = 6000
                    setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    noteSuccess(url)
                    return@withContext PairingResult.Ok(url, connectionMode)
                }
                if (code == 401) return@withContext PairingResult.WrongToken
            } catch (e: Exception) {
                if (isTlsError(e)) tlsDetail = e.message ?: e.javaClass.simpleName
            } finally {
                conn?.disconnect()
            }
        }
        if (tlsDetail != null) PairingResult.TlsError(tlsDetail) else PairingResult.Unreachable
    }

    private fun isTlsError(e: Throwable): Boolean {
        var c: Throwable? = e
        while (c != null) {
            if (c is SSLException || c is CertificateException) return true
            c = c.cause
        }
        return false
    }

    sealed class ChatResult {
        data class Ok(val reply: String, val model: String) : ChatResult()
        data class Err(val message: String) : ChatResult()
    }

    /** One attachment for the "+" button: name, MIME type, base64 bytes. */
    data class Attachment(val name: String, val mime: String, val data: String)

    /** One friend in the cast roster (GET /api/characters). */
    data class CastCharacter(
        val id: String,
        val name: String,
        val color: String,
        val flower: String,
        val tagline: String,
        val voice: String?,
        val avatar: String?,
        val custom: Boolean,
    )
    data class CastInfo(val active: String, val characters: List<CastCharacter>)

    /** The friends you can talk to: the built-in cast + any user-added friends. */
    suspend fun characters(): CastInfo? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/characters").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 8000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val arr = json.optJSONArray("characters") ?: org.json.JSONArray()
                val list = (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id", "")
                    if (id.isEmpty()) return@mapNotNull null
                    CastCharacter(
                        id = id,
                        name = o.optString("name", id),
                        color = o.optString("color", "#8b5cd6"),
                        flower = o.optString("flower", "star"),
                        tagline = o.optString("tagline", ""),
                        voice = if (o.isNull("voice")) null else o.optString("voice", "").ifEmpty { null },
                        avatar = if (o.isNull("avatar")) null else o.optString("avatar", "").ifEmpty { null },
                        custom = o.optBoolean("custom", false),
                    )
                }
                CastInfo(active = json.optString("active", "lily"), characters = list)
            } else null
        } catch (e: Exception) {
            noteFailure()
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Ask the PC's Lily for a reply. Returns her text, or a human-readable failure. */
    suspend fun chat(
        message: String,
        model: String = LilyConfig.MODEL,
        images: List<String> = emptyList(),
        attachments: List<Attachment> = emptyList(),
        character: String? = null,
        engine: String = LilyConfig.ENGINE,
        freeActions: Boolean = false,
    ): ChatResult =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            val url = activeUrl
            try {
                conn = connect("/api/chat").apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 4000  // short fuse on a dead door; failover is quick
                    readTimeout = 120000   // Ollama can think; be patient with it
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                }
                val body = JSONObject()
                    .put("message", message)
                    .put("model", model)
                if (engine.isNotBlank()) body.put("engine", engine)
                if (!character.isNullOrBlank()) body.put("character", character)
                if (freeActions) body.put("freeActions", true)
                if (images.isNotEmpty()) {
                    val arr = org.json.JSONArray()
                    images.forEach { arr.put(it) }
                    body.put("images", arr)
                }
                if (attachments.isNotEmpty()) {
                    val arr = org.json.JSONArray()
                    attachments.forEach {
                        arr.put(JSONObject().put("name", it.name).put("type", it.mime).put("data", it.data))
                    }
                    body.put("attachments", arr)
                }
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }

                val code = conn.responseCode
                noteSuccess(url) // the door answered (any HTTP code = reachable)
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() } ?: ""

                return@withContext when {
                    code in 200..299 -> {
                        val json = JSONObject(text)
                        val reply = json.optString("reply", "").trim()
                        if (reply.isNotEmpty()) {
                            ChatResult.Ok(reply, json.optString("modelUsed", model))
                        } else {
                            ChatResult.Err("No reply came back.")
                        }
                    }
                    else -> ChatResult.Err("PC returned $code".let { if (text.isBlank()) it else "$it: ${text.take(160)}" })
                }
            } catch (e: Exception) {
                noteFailure()
                ChatResult.Err("Can't reach your PC — ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                conn?.disconnect()
            }
        }

    /**
     * Desktop parity for the 6 GB VRAM hand-off: once a GPU-voice reply has been
     * spoken, ask the PC to reload the LLM in the background while the user reads
     * or types (the PC skips it when free VRAM is low or a model is already loaded).
     * Fire-and-forget: warming never affects the chat itself.
     */
    suspend fun chatWarm(
        model: String = LilyConfig.MODEL,
        character: String? = null,
        freeActions: Boolean = false,
    ) {
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            val url = activeUrl
            try {
                conn = connect("/api/chat/warm").apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 4000
                    readTimeout = 8000
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                }
                val body = JSONObject().put("model", model)
                if (!character.isNullOrBlank()) body.put("character", character)
                if (freeActions) body.put("freeActions", true)
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }
                conn.responseCode
                noteSuccess(url)
            } catch (e: Exception) {
                // best-effort only
            } finally {
                conn?.disconnect()
            }
        }
    }

    /**
     * Fetch synthesized WAV audio for [text] from the PC (Milestone 3b).
     * Returns the raw bytes, or null if the PC could not be reached / synthesis failed.
     */
    suspend fun speak(
        text: String,
        voice: String = LilyConfig.VOICE,
        engine: String = LilyConfig.ENGINE,
    ): ByteArray? =
        withContext(Dispatchers.IO) {
            val first = postSpeak(text, voice, engine)
            // A fresh setup always installs the CPU voice (PocketTTS); the GPU
            // Chatterbox engine is optional. If the PC answers "engine not
            // installed" (HTTP 400), retry once with PocketTTS so phone replies
            // still have a voice out of the box.
            if (first.second == 400 && engine != "pockettts") {
                postSpeak(text, voice, "pockettts").first
            } else {
                first.first
            }
        }

    /** POST /api/speak once. Returns (audio bytes or null, HTTP code or 0 if unreachable). */
    private fun postSpeak(text: String, voice: String, engine: String): Pair<ByteArray?, Int> {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/speak").apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 4000
                readTimeout = 120000 // synthesis can take a moment on first call
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val body = JSONObject()
                .put("text", text)
                .put("voice", voice)
                .put("engine", engine)
                .toString()
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body) }
            val code = conn.responseCode
            noteSuccess(url)
            val bytes = if (code in 200..299) conn.inputStream.use { it.readBytes() } else null
            return Pair(bytes, code)
        } catch (e: Exception) {
            noteFailure()
            return Pair(null, 0)
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Ask the PC to pre-load its voice worker (fire-and-forget). Chatterbox takes
     * up to ~a minute to load onto the GPU from cold; doing that at app launch or
     * reconnect means the first spoken reply is already fast. Same token-gated
     * door as everything else — no new network path (see SECURITY-DECISIONS.md).
     */
    suspend fun warm(): Boolean = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/tts/warm").apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 4000
                readTimeout = 120000 // the worker may block until it is loaded; that is fine
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val body = JSONObject().put("engine", LilyConfig.ENGINE).toString()
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body) }
            val ok = conn.responseCode in 200..299
            if (ok) noteSuccess(url)
            ok
        } catch (e: Exception) {
            noteFailure()
            false
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Send a WAV recording to the PC's Whisper (/api/transcribe) and get back text.
     * The phone is the ear; the PC does the hearing. Null on any failure.
     */
    suspend fun transcribe(wav: ByteArray): String? =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            val url = activeUrl
            try {
                conn = connect("/api/transcribe").apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 4000
                    readTimeout = 60000 // Whisper on the PC can take a moment
                    setRequestProperty("Content-Type", "audio/wav")
                    setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                }
                conn.outputStream.use { it.write(wav) }
                val code = conn.responseCode
                noteSuccess(url)
                if (code in 200..299) {
                    val json = conn.inputStream.bufferedReader().use { it.readText() }
                    JSONObject(json).optString("text", "").trim().ifEmpty { null }
                } else {
                    null
                }
            } catch (e: Exception) {
                noteFailure()
                null
            } finally {
                conn?.disconnect()
            }
        }

    /** The voice clips the PC offers, as (id, display name) pairs. */
    suspend fun voices(): List<Pair<String, String>> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/voices").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 6000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(json).getJSONArray("voices")
                (0 until arr.length()).map {
                    val v = arr.getJSONObject(it)
                    val id = v.optString("id")
                    id to v.optString("name", id)
                }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            noteFailure()
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    /** The Ollama persona models the PC offers, for the menu's model picker. */
    suspend fun models(): List<String> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/models").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 8000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(json).getJSONArray("models")
                (0 until arr.length()).map { arr.getString(it) }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            noteFailure()
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    /** The VRM avatars the PC offers (its avatars folder), for the menu's avatar picker. */
    suspend fun avatars(): List<String> = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/avatars").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 6000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                val json = conn.inputStream.bufferedReader().use { it.readText() }
                val arr = JSONObject(json).getJSONArray("avatars")
                (0 until arr.length()).map { arr.getString(it) }
            } else {
                emptyList()
            }
        } catch (e: Exception) {
            noteFailure()
            emptyList()
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Download an avatar VRM from the PC into app-private storage, atomically:
     * stream to a temp file, sanity-check the size, then rename. Files stream —
     * a 30 MB VRM never sits whole in memory. Returns the cached file, or null.
     */
    suspend fun downloadAvatar(name: String, destDir: File): File? = withContext(Dispatchers.IO) {
        // Strict name: plain filename, .vrm only, no traversal. The cage holds both ways.
        val safe = name.replace("/", "").replace("\\", "").replace("..", "").trim()
        if (safe.isEmpty() || !safe.endsWith(".vrm", ignoreCase = true)) return@withContext null
        val dest = File(destDir, safe)
        val tmp = File(destDir, "$safe.tmp")
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            destDir.mkdirs()
            conn = connect("/api/avatar?name=" + URLEncoder.encode(safe, "UTF-8")).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 120000 // big VRM files on a slow day
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            if (conn.responseCode !in 200..299) return@withContext null
            noteSuccess(url)
            conn.inputStream.use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (tmp.length() < 1024L) { tmp.delete(); return@withContext null } // a VRM is never 1 KB
            if (dest.exists()) dest.delete()
            if (tmp.renameTo(dest)) dest else { tmp.delete(); null }
        } catch (e: Exception) {
            noteFailure()
            runCatching { tmp.delete() }
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * One "soul" poll: ask the PC if Lily has anything spontaneous to say — a
     * rare memory follow-up or an ambient musing. The BACKEND owns the guardrails
     * (the same cooldown file the desktop scheduler uses), so the two devices can
     * never double-talk her. Returns the JSON when she has a line (with kind +
     * text), or null when nothing is due / the PC is unreachable.
     */
    suspend fun soulPoll(model: String, recent: String, mood: String, character: String? = null): JSONObject? =
        withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            val url = activeUrl
            try {
                conn = connect("/api/spontaneous").apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 8000
                    readTimeout = 100000 // she may need a model load to murmur
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                }
                val soulBody = JSONObject()
                    .put("model", model)
                    .put("recent", recent)
                    .put("mood", mood)
                if (!character.isNullOrBlank()) soulBody.put("character", character)
                val body = soulBody.toString()
                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body) }
                val code = conn.responseCode
                noteSuccess(url)
                if (code in 200..299) {
                    val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                    if (json.optBoolean("ok")) json else null
                } else {
                    null
                }
            } catch (e: Exception) {
                noteFailure()
                null
            } finally {
                conn?.disconnect()
            }
        }

    /** The configured encrypted doors, the one that last answered first. */
    private fun doorOrder(): List<String> {
        val doors = LilyPairing.doors()
        return if (doors.size <= 1 || activeUrl == doors[0]) doors else doors.reversed()
    }

    /**
     * Persona: read the shared personality file from the PC (GET /api/persona).
     * Tries both pinned-cert doors so a phone at home (LAN fallback, tunnel off)
     * and away (tunnel on) both get the saved personality on the first try,
     * instead of failing against whichever door happened to be remembered.
     */
    suspend fun getPersona(character: String? = null): JSONObject? = withContext(Dispatchers.IO) {
        val path = if (character.isNullOrBlank()) "/api/persona" else "/api/persona?character=" + URLEncoder.encode(character, "UTF-8")
        for (url in doorOrder()) {
            var conn: HttpURLConnection? = null
            try {
                conn = connect(path).apply {
                    requestMethod = "GET"
                    connectTimeout = 3000
                    readTimeout = 10000
                    setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                }
                val code = conn.responseCode
                if (code in 200..299) {
                    noteSuccess(url)
                    return@withContext JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                }
            } catch (e: Exception) {
                // this door did not answer - try the other one
            } finally {
                conn?.disconnect()
            }
        }
        null
    }

    /**
     * Persona: save the personality (POST /api/persona). True when the PC accepted it.
     * The write is idempotent, so a failed door falls through to the other one
     * rather than making the user wait for the next health poll.
     */
    suspend fun savePersona(prompt: String, temperature: Double?, numCtx: Int?, character: String? = null): Boolean =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("prompt", prompt)
            if (temperature != null) body.put("temperature", temperature)
            if (numCtx != null) body.put("numCtx", numCtx)
            if (!character.isNullOrBlank()) body.put("character", character)
            val payload = body.toString()
            for (url in doorOrder()) {
                var conn: HttpURLConnection? = null
                try {
                    conn = connect("/api/persona").apply {
                        requestMethod = "POST"
                        doOutput = true
                        connectTimeout = 3000
                        readTimeout = 10000
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                    }
                    OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(payload) }
                    val code = conn.responseCode
                    if (code in 200..299) {
                        noteSuccess(url)
                        return@withContext true
                    }
                } catch (e: Exception) {
                    // this door did not answer - try the other one
                } finally {
                    conn?.disconnect()
                }
            }
            false
        }

    /** Fresh memory fact (<=48h old) for the greeting ritual, or "" when none (GET /api/memory/fresh). */
    suspend fun freshFact(): String = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/memory/fresh").apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).optString("fact", "")
            } else ""
        } catch (e: Exception) {
            noteFailure()
            ""
        } finally {
            conn?.disconnect()
        }
    }

    /** Clipboard (Remind-Me): the shared notes list on the PC (GET /api/clipboard). */
    suspend fun getClipboard(): List<String>? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/clipboard").apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val arr = json.optJSONArray("notes") ?: return@withContext emptyList()
                (0 until arr.length()).map { arr.optString(it, "") }.filter { it.isNotEmpty() }
            } else null
        } catch (e: Exception) {
            noteFailure()
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Clipboard: save the whole notes list (POST /api/clipboard). */
    suspend fun saveClipboard(notes: List<String>): Boolean = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/clipboard").apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 8000
                readTimeout = 15000
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val arr = org.json.JSONArray()
            notes.forEach { arr.put(it) }
            val body = JSONObject().put("notes", arr)
            OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }
            val code = conn.responseCode
            noteSuccess(url)
            code in 200..299
        } catch (e: Exception) {
            noteFailure()
            false
        } finally {
            conn?.disconnect()
        }
    }

    /** One game from the PC's Desktop Game Night folder (GET /api/games). */
    data class GameInfo(val id: String, val label: String, val file: String)

    /** The game files the PC can serve right now (only files that exist on its Desktop). */
    suspend fun games(): List<GameInfo>? = withContext(Dispatchers.IO) {
        var conn: HttpURLConnection? = null
        val url = activeUrl
        try {
            conn = connect("/api/games").apply {
                requestMethod = "GET"
                connectTimeout = 4000
                readTimeout = 8000
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
            }
            val code = conn.responseCode
            noteSuccess(url)
            if (code in 200..299) {
                val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                val arr = json.optJSONArray("games") ?: org.json.JSONArray()
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val id = o.optString("id", "")
                    val file = o.optString("file", "")
                    if (id.isEmpty() || file.isEmpty()) return@mapNotNull null
                    GameInfo(id = id, label = o.optString("label", id), file = file)
                }
            } else null
        } catch (e: Exception) {
            noteFailure()
            null
        } finally {
            conn?.disconnect()
        }
    }


    /** One response fetched for the Game Night WebView proxy. */
    data class GameResource(val status: Int, val mime: String?, val bytes: ByteArray)

    /** Fetch a /games/... resource from the PC over the pinned TLS door.
     *  Called on the WebView's background intercept thread; null when unreachable. */
    fun fetchGameResource(encodedPath: String): GameResource? {
        var conn: HttpURLConnection? = null
        val base = activeUrl
        return try {
            conn = connect(encodedPath, base).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 25000
                instanceFollowRedirects = false
                setRequestProperty("Authorization", "Bearer ${LilyPairing.authToken}")
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val bytes = stream?.use { it.readBytes() } ?: ByteArray(0)
            if (code in 200..299) noteSuccess(base)
            GameResource(code, conn.contentType, bytes)
        } catch (e: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    /** Base URL of the PC's /games door (used to keep the WebView on our own pages). */
    fun gameBaseUrl(): String = activeUrl.trimEnd('/') + "/games/"

    /** Full URL for a game page. The ?token= on this one request sets the HttpOnly
     *  game cookie so the page's relative voiceclips/ asset requests are authorized. */
    fun gameUrl(file: String): String =
        gameBaseUrl() + URLEncoder.encode(file, "UTF-8").replace("+", "%20") +
            "?token=" + URLEncoder.encode(LilyPairing.authToken, "UTF-8")
}
