package dev.lily.companion

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import org.json.JSONArray
import org.json.JSONObject
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.lily.companion.data.LilyApi
import dev.lily.companion.data.LilyPairing
import dev.lily.companion.data.LilyStore
import dev.lily.companion.data.UsbDock
import dev.lily.companion.ui.AvatarBackdrop
import dev.lily.companion.voice.MicRecorder
import dev.lily.companion.ui.AvatarPanel
import dev.lily.companion.ui.LilyMenuSheet
import dev.lily.companion.ui.GameNightOverlay
import dev.lily.companion.ui.PairingScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import android.util.Base64
import kotlin.random.Random

/**
 * Milestone 3b — the voice.
 *
 * Lily stays full-screen; the conversation floats over the bottom. When she replies,
 * the phone fetches the synthesized WAV from the PC, plays it, and flips the
 * `speaking` bit for the duration — which is all the renderer needs to animate her
 * mouth (the viseme clock lives in app.js, proven in Milestone 2). Text in, voice out,
 * lips moving: she talks to you from your pocket.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // No personal data is compiled in (F1 solved): the PC address, pairing
        // token and PC certificate come from the pairing screen and live only in
        // app-private preferences. Load them before anything can make a request.
        LilyPairing.load(applicationContext)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    LilyRoot()
                }
            }
        }
    }
}

/**
 * First-run pairing gate: until a pairing is saved and has answered the PC's
 * health check over pinned TLS, show the pairing screen. Once paired, the
 * normal avatar screen runs; "Connection -> Pairing..." in the menu comes back
 * here (the saved values are prefilled).
 */
@Composable
private fun LilyRoot() {
    val context = LocalContext.current
    var paired by remember { mutableStateOf(LilyPairing.isVerified()) }
    // Game Night is bundled in the APK and needs no PC, so it must also be reachable before pairing.
    var offlineGamesFromPairing by remember { mutableStateOf(false) }
    if (!paired) {
        if (offlineGamesFromPairing) {
            GameNightOverlay(onClose = { offlineGamesFromPairing = false })
        } else {
            PairingScreen(
                onPaired = { paired = true; offlineGamesFromPairing = false },
                onOpenOfflineGames = { offlineGamesFromPairing = true },
            )
        }
    } else {
        LilyPocketScreen(onChangePairing = {
            LilyApi.onPairingChanged()
            paired = false
        })
    }
}

// --- Attachment constants (the "+" button — parity with the desktop's chat.js) ---
private const val DEFAULT_ATTACH_REQUEST = "Please take a look at the attached file and share your thoughts."
private const val MAX_ATT_BYTES = 25 * 1024 * 1024 // per file (desktop parity)
private const val MAX_ATT_COUNT = 6                // per message (desktop parity)
private const val MAX_ATT_PIXELS = 1600            // photos are downscaled to this

/** One picked file in wire form: name + MIME + base64 bytes. Images are already
 *  downscaled/re-encoded JPEG (isImage=true → they ride the images channel). */
private data class PendingAtt(
    val id: String,
    val name: String,
    val mime: String,
    val base64: String,
    val isImage: Boolean,
)

/** Docs the "+" button offers: text-ish, PDF, Word, ODT, RTF, HTML, JSON/XML, images. */
private val ATTACH_MIME_TYPES = arrayOf(
    "text/*", "application/pdf",
    "application/vnd.openxmlformats-officedocument.wordprocessingml.document", // docx
    "application/vnd.oasis.opendocument.text",                                  // odt
    "application/rtf", "text/rtf", "text/html", "application/xhtml+xml",
    "application/json", "application/xml", "image/*",
)

/**
 * Read a picked URI into wire form — the phone half of the desktop's attachment
 * flow. Photos: decode, downscale to ≤1600 px, re-encode JPEG q90 (parity with
 * the desktop's canvas pre-conversion, so even a 12 MP photo rides as a few
 * hundred KB). Everything else: raw bytes. Size-capped at 25 MB with a streaming
 * counter (OpenableColumns.SIZE can lie). Returns null on any failure — the
 * caller shows a friendly note. Bytes only, never paths; never logged (F2).
 */
private fun readAttachment(context: android.content.Context, uri: android.net.Uri): PendingAtt? {
    val cr = context.contentResolver
    var displayName = "file"
    var tooBig = false
    runCatching {
        cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (nameIdx >= 0 && !c.isNull(nameIdx)) {
                    val n = c.getString(nameIdx)
                    if (!n.isNullOrBlank()) displayName = n
                }
                val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                if (sizeIdx >= 0 && !c.isNull(sizeIdx) && c.getLong(sizeIdx) > MAX_ATT_BYTES) tooBig = true
            }
        }
    }
    if (tooBig) return null
    val mime = runCatching { cr.getType(uri) }.getOrNull() ?: "application/octet-stream"
    val bytes = runCatching {
        val input = cr.openInputStream(uri) ?: return@runCatching null
        input.use { src ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            var total = 0
            while (true) {
                val n = src.read(buf)
                if (n <= 0) break
                total += n
                if (total > MAX_ATT_BYTES) return@runCatching null // streaming cap — SIZE can lie
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    }.getOrNull() ?: return null
    if (bytes.isEmpty()) return null
    if (mime.startsWith("image/")) {
        // Downscale + re-encode (parity with the desktop's canvas pre-conversion).
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val largest = maxOf(bounds.outWidth, bounds.outHeight, 1)
        var sample = 1
        while (largest / (sample * 2) >= MAX_ATT_PIXELS) sample *= 2
        val decoded = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null // HEIC on old Android, corrupt file, etc.
        val scale = minOf(1f, MAX_ATT_PIXELS.toFloat() / maxOf(decoded.width, decoded.height, 1))
        val outBmp = if (scale < 1f) {
            Bitmap.createScaledBitmap(
                decoded,
                (decoded.width * scale).toInt().coerceAtLeast(1),
                (decoded.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        } else decoded
        val out = ByteArrayOutputStream()
        if (!outBmp.compress(Bitmap.CompressFormat.JPEG, 90, out)) return null
        return PendingAtt(
            id = "att-" + System.currentTimeMillis().toString(36),
            name = displayName,
            mime = "image/jpeg",
            base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP),
            isImage = true,
        )
    }
    return PendingAtt(
        id = "att-" + System.currentTimeMillis().toString(36),
        name = displayName,
        mime = mime,
        base64 = Base64.encodeToString(bytes, Base64.NO_WRAP),
        isImage = false,
    )
}

private data class Line(val fromUser: Boolean, val text: String)

/**
 * Open the phone's USB-tethering settings screen (best effort across OEMs).
 * Android does not let normal apps switch USB tethering on themselves (that
 * needs the privileged TETHER_PRIVILEGED permission), so Docked mode deep-links
 * the user straight to the tethering screen instead of making them hunt for it.
 * No extra permission is requested; the user still flips the switch themselves.
 */
private fun openTetherSettings(context: Context) {
    val intents = listOf(
        Intent("android.settings.TETHER_SETTINGS"),
        // Android 8.x (e.g. BlackBerry KEYone): no TETHER_SETTINGS action; try the
        // AOSP TetherSettings screen directly (if the OEM doesn't export it,
        // startActivity throws and we fall through to the Network dashboard).
        Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings"),
        Intent(Settings.ACTION_WIRELESS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (i in intents) {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { context.startActivity(i) }.isSuccess) return
    }
}

/**
 * True when the phone is on external power (USB cable plugged into a PC/charger,
 * or AC/wireless charging). No permission needed: the sticky battery broadcast is
 * readable by any app and only used to word the Docked waiting hint correctly
 * ("plug in the USB cable" vs "turn on USB tethering").
 */
private fun isPowerPlugged(context: Context): Boolean {
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    return (battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0) != 0
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LilyPocketScreen(onChangePairing: () -> Unit) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // Cast: which friend the phone is talking to (null = follow whoever is active on the PC).
    var activeChar by remember { mutableStateOf(LilyStore.loadCharacter(context)) }
    var castList by remember {
        mutableStateOf(
            runCatching {
                val raw = LilyStore.loadCast(context)
                if (raw.isNullOrBlank()) emptyList()
                else {
                    val arr = JSONArray(raw)
                    (0 until arr.length()).mapNotNull { i ->
                        val o = arr.optJSONObject(i) ?: return@mapNotNull null
                        val id = o.optString("id", "")
                        if (id.isEmpty()) return@mapNotNull null
                        LilyApi.CastCharacter(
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
                }
            }.getOrDefault(emptyList())
        )
    }
    var castOpen by remember { mutableStateOf(false) }
    // Game Night (phone side): controller icon -> the PC's Desktop games -> WebView player.
    var gameNightOpen by remember { mutableStateOf(false) }
    // The conversation survives app restarts: loaded from app-private storage on launch (D12) - per friend.
    var lines by remember { mutableStateOf(LilyStore.loadLines(context, activeChar ?: "lily").map { Line(it.first, it.second) }) }
    var draft by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var speaking by remember { mutableStateOf(false) }
    var synthesizing by remember { mutableStateOf(false) } // true while the PC generates her voice
    var mood by remember { mutableStateOf("relaxed") }      // her face mirrors the emotional tone
    var pose by remember { mutableStateOf(LilyStore.loadPose(context)) } // her posture, persisted
    var orbiting by remember { mutableStateOf(LilyStore.loadOrbiting(context)) } // drag-to-turn mode
    var freeWill by remember { mutableStateOf(LilyStore.loadFreeWill(context)) } // she picks her own poses
    var lastChatAt by remember { mutableStateOf(System.currentTimeMillis()) } // the soul's 2-minute breathing room
    var fpsCap by remember { mutableStateOf(LilyStore.loadFpsCap(context)) } // 0 = the display's own rate
    var ritualNotice by remember { mutableStateOf<String?>(null) } // greeting / clock nudge text (desktop parity)
    val appStartMs = remember { System.currentTimeMillis() }
    var greetedThisLaunch by remember { mutableStateOf(false) }
    var stretchNudgeGiven by remember { mutableStateOf(false) }
    var lateNightNudgeDay by remember { mutableStateOf("") }

    // --- Persona: one personality file on the PC that every path honors ---------
    // The Prompt box (top of Settings) edits data/persona.json via the backend:
    // the desktop chat window gets it through /api/chat, the pet window through
    // llama.js reading the same file. Empty prompt = current behavior (the
    // model's own persona governs). Content is never logged (F2).
    //
    // Persistence fix: the phone caches the last-known values in its app-private
    // prefs and paints them on launch, so the box and the lit style chip are never
    // blank while the link is still coming up. The PC stays the source of truth:
    // every load refreshes the cache, and style choices save to the PC on tap.
    val personaChar0 = activeChar ?: "lily"
    var personaPrompt by remember { mutableStateOf(LilyStore.loadPersonaPrompt(context, personaChar0)) }
    var personaTemp by remember { mutableStateOf(LilyStore.loadPersonaTemp(context, personaChar0)) } // "Imagination" slider
    var personaCtx by remember { mutableStateOf(LilyStore.loadPersonaCtx(context, personaChar0)) }   // "Memory span": 2048/4096/8192
    var personaExample by remember { mutableStateOf("") }
    var personaStatus by remember { mutableStateOf<String?>(null) }
    var personaBusy by remember { mutableStateOf(false) }
    // The prompt last known to be on the PC (loaded or saved). Compared with the box
    // to tell an unsaved draft apart from the shared copy, so a refresh never eats typing.
    var syncedPrompt by remember { mutableStateOf(LilyStore.loadSyncedPrompt(context, personaChar0)) }
    var personaSynced by remember { mutableStateOf(LilyStore.loadPersonaSynced(context, personaChar0)) }
    var stylePending by remember { mutableStateOf(LilyStore.loadStylePending(context, personaChar0)) }
    var roleplayActions by remember { mutableStateOf(LilyStore.loadFreeActions(context, personaChar0)) }
    val personaMutex = remember { Mutex() }
    val personaRefreshMutex = remember { Mutex() }
    // User vibe slots: two saved imagination values (tap = apply if saved,
    // tap = save if empty; -1f = empty). The user's own one-tap moods.
    var userVibe0 by remember { mutableStateOf(LilyStore.loadUserVibe(context, 0)) }
    var userVibe1 by remember { mutableStateOf(LilyStore.loadUserVibe(context, 1)) }
    var userVibe0Ctx by remember { mutableStateOf(LilyStore.loadUserVibeCtx(context, 0)) }
    var userVibe1Ctx by remember { mutableStateOf(LilyStore.loadUserVibeCtx(context, 1)) }
    // Radio group: which chip is lit - a preset's name | "v0" | "v1" | "" (custom mix).
    // One at a time, by user request; dragging the slider clears the light.
    var activeChip by remember { mutableStateOf(LilyStore.loadActiveChip(context, personaChar0) ?: "") }

    LaunchedEffect(personaPrompt, activeChar) { LilyStore.savePersonaPrompt(context, personaPrompt, activeChar ?: "lily") }
    LaunchedEffect(personaTemp, activeChar) { LilyStore.savePersonaTemp(context, personaTemp, activeChar ?: "lily") }
    LaunchedEffect(personaCtx, activeChar) { LilyStore.savePersonaCtx(context, personaCtx, activeChar ?: "lily") }
    // (The lit chip is saved explicitly by the handlers below, never on first
    // composition - otherwise an untouched launch would erase "never chosen" and
    // stop a matching preset from lighting up on the first PC load.)

    fun chipForValue(temp: Float): String = when {
        temp in 0.18f..0.22f -> "Direct"
        temp in 0.38f..0.42f -> "Focused & calm"
        temp in 0.78f..0.82f -> "Cozy & grounded"
        temp in 0.98f..1.02f -> "Playful"
        temp in 1.18f..1.22f -> "Dreaming aloud"
        userVibe0 > 0f && Math.abs(temp - userVibe0) <= 0.02f -> "v0"
        userVibe1 > 0f && Math.abs(temp - userVibe1) <= 0.02f -> "v1"
        else -> ""
    }

    // Pull the shared persona from the PC. Safe on every connect / menu open: it
    // never overwrites an unsaved prompt draft, and it pushes a pending style
    // change to the PC instead of throwing it away.
    suspend fun refreshPersona(forChar: String? = null) = personaRefreshMutex.withLock {
        val ck = forChar ?: activeChar ?: "lily"
        val p = LilyApi.getPersona(ck) ?: return@withLock
        // The user may have switched friend while this was in flight - never apply a stale sheet.
        if ((activeChar ?: "lily") != ck) return@withLock
        val pcPrompt = p.optString("prompt", "")
        val pcTemp = p.optDouble("temperature", 0.78).toFloat()
        val pcCtx = p.optInt("numCtx", 4096).let { if (it in listOf(2048, 4096, 8192)) it else 4096 }
        personaExample = p.optString("example", "")
        val draftEdited = personaPrompt.trim() != syncedPrompt
        if (!draftEdited) personaPrompt = pcPrompt
        syncedPrompt = pcPrompt
        LilyStore.saveSyncedPrompt(context, pcPrompt, ck)
        personaSynced = true
        LilyStore.savePersonaSynced(context, true, ck)
        if (stylePending) {
            // Local style (preset/vibe/slider) is newer than the PC copy: push it
            // with the PC's own prompt so the shared text is never clobbered.
            val ok = personaMutex.withLock {
                LilyApi.savePersona(pcPrompt, personaTemp.toDouble(), personaCtx, ck)
            }
            if (ok) {
                if ((activeChar ?: "lily") == ck) stylePending = false
                LilyStore.saveStylePending(context, false, ck)
            }
        } else {
            val persistedChip = LilyStore.loadActiveChip(context, ck)
            val sameAsLocal = Math.abs(pcTemp - personaTemp) <= 0.02f && pcCtx == personaCtx
            val chip = if (sameAsLocal && persistedChip != null) persistedChip else chipForValue(pcTemp)
            personaTemp = pcTemp
            personaCtx = pcCtx
            activeChip = chip
            LilyStore.savePersonaTemp(context, pcTemp, ck)
            LilyStore.savePersonaCtx(context, pcCtx, ck)
            LilyStore.saveActiveChip(context, chip, ck)
        }
    }

    // Persist a style choice on the phone immediately, then push it to the shared
    // persona file on the PC (tap = saved; no extra trip to the Save button).
    fun pushStyle(chip: String, temp: Float, ctx: Int) {
        val ck = activeChar ?: "lily"
        personaTemp = temp
        personaCtx = ctx
        activeChip = chip
        LilyStore.saveActiveChip(context, chip, ck)
        stylePending = true
        LilyStore.saveStylePending(context, true, ck)
        if (!personaSynced) return // the first successful load will push it with the PC's prompt
        scope.launch {
            val ok = personaMutex.withLock {
                LilyApi.savePersona(syncedPrompt, temp.toDouble(), ctx, ck)
            }
            if (ok) {
                LilyStore.savePersonaSynced(context, true, ck)
                if ((activeChar ?: "lily") == ck) {
                    personaSynced = true
                    if (personaTemp == temp && personaCtx == ctx) {
                        stylePending = false
                        LilyStore.saveStylePending(context, false, ck)
                    }
                }
            }
        }
    }

    val onSavePersona: () -> Unit = {
        scope.launch {
            personaBusy = true
            personaStatus = null
            val ck = activeChar ?: "lily"
            val sentPrompt = personaPrompt.trim()
            val sentTemp = personaTemp
            val sentCtx = personaCtx
            val ok = personaMutex.withLock {
                LilyApi.savePersona(sentPrompt, sentTemp.toDouble(), sentCtx, ck)
            }
            personaBusy = false
            if (ok) {
                LilyStore.saveSyncedPrompt(context, sentPrompt, ck)
                LilyStore.savePersonaSynced(context, true, ck)
                LilyStore.saveStylePending(context, false, ck)
                if ((activeChar ?: "lily") == ck) {
                    personaPrompt = sentPrompt
                    syncedPrompt = sentPrompt
                    personaSynced = true
                    stylePending = false
                    personaStatus = "Saved - this is who they are now."
                }
            } else {
                if ((activeChar ?: "lily") == ck) personaStatus = "Could not reach the PC - try again."
            }
        }
    }

    // --- Attachments: the "+" button (the desktop's chat "+" ported) -------------
    // Docs/PDFs ride as base64 to the backend's extractor (pure-Node formats);
    // photos are downscaled to JPEG here and ride the existing images channel.
    // Bytes only, never paths; contents never logged (F2). Toggle in Settings.
    var attachEnabled by remember { mutableStateOf(LilyStore.loadAttach(context)) }
    LaunchedEffect(attachEnabled) { LilyStore.saveAttach(context, attachEnabled) }
    var pendingAttachments by remember { mutableStateOf(listOf<PendingAtt>()) }
    var attaching by remember { mutableStateOf(false) }
    var attNote by remember { mutableStateOf<String?>(null) }

    val docPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            if (pendingAttachments.size >= MAX_ATT_COUNT) {
                attNote = "Six files max per message."
                return@launch
            }
            attaching = true
            attNote = "Reading…"
            val att = withContext(Dispatchers.IO) { runCatching { readAttachment(context, uri) }.getOrNull() }
            attaching = false
            attNote = null
            if (att == null) attNote = "That file could not be read (max 25 MB per file)."
            else pendingAttachments = pendingAttachments + att
        }
    }

    // --- Clipboard (Remind-Me): the shared notes panel under the chat -----------
    // data/clipboard.json on the PC — written here, written by chat ("remind me
    // about…" → the backend captures [NOTE: ...]), and read back into every chat
    // prompt ("what's on today's agenda?"). Never logged (F2).
    var clipboardOpen by remember { mutableStateOf(false) }
    var clipboardNotes by remember { mutableStateOf(listOf<String>()) }
    var clipboardDraft by remember { mutableStateOf("") }
    var clipboardBusy by remember { mutableStateOf(false) }
    // Refresh on open and again whenever a reply lands (a chat-captured note
    // changes the count on the strip).
    LaunchedEffect(clipboardOpen, busy) {
        if (clipboardOpen || !busy) {
            val loaded = LilyApi.getClipboard()
            if (loaded != null) clipboardNotes = loaded
        }
    }
    fun saveClipboardList(updated: List<String>) {
        clipboardNotes = updated
        scope.launch {
            clipboardBusy = true
            LilyApi.saveClipboard(updated)
            clipboardBusy = false
        }
    }
    // The link state (D13 + Docked): UNKNOWN=checking, USB=blue (Docked - USB cable,
    // zero network), TUNNEL=green (WireGuard + TLS), LAN=yellow (home fallback),
    // OFFLINE=red. Polled every 30s; the light never lies.
    var connection by remember { mutableStateOf(LilyApi.ConnectionMode.UNKNOWN) }
    // Docked mode (USB cable) toggle - off by default, remembered across launches.
    var docked by remember { mutableStateOf(LilyStore.loadDocked(context)) }
    LaunchedEffect(docked) { LilyStore.saveDocked(context, docked) }
    // Docked UI truthfulness (v0.3.1): tetherUp / powerPlugged drive the waiting hint;
    // resumeTick re-checks the moment the user returns to Lily (e.g. from Settings or a
    // reopen), so the blue Docked badge can never outlive the cable.
    var tetherUp by remember { mutableStateOf(UsbDock.isTetherUp()) }
    var powerPlugged by remember { mutableStateOf(isPowerPlugged(context)) }
    var resumeTick by remember { mutableStateOf(0) }
    val dockLifecycle = LocalLifecycleOwner.current
    DisposableEffect(dockLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        dockLifecycle.lifecycle.addObserver(observer)
        onDispose { dockLifecycle.lifecycle.removeObserver(observer) }
    }

    // Keep a live read on the bridge to the PC: poll health every 30s so the link light
    // is honest and a network blip recovers on its own, no lifting a finger required.
    // Also runs immediately whenever the app resumes or Docked is toggled, so returning
    // to Lily never shows a stale door.
    LaunchedEffect(resumeTick, docked) {
        while (true) {
            connection = LilyApi.health()
            delay(30_000)
        }
    }

    // Docked mode (USB): while the toggle is on, watch for the phone's USB-tether
    // network. When it appears, sweep that subnet for port 3443 and validate the
    // laptop with the pinned certificate ("lily-pc") + token; only then open the
    // Docked door. Unplugging the cable / turning tethering off removes the tether
    // interface -> the door is cleared immediately, the light drops to "reconnecting"
    // at once (never a stale blue Docked claim), and the health poll falls back to the
    // normal encrypted doors (never plaintext). If the laptop IP changes while still
    // tethered, the stale door is dropped and rediscovered.
    LaunchedEffect(docked, resumeTick) {
        if (!docked) {
            tetherUp = UsbDock.isTetherUp()
            powerPlugged = isPowerPlugged(context)
            if (LilyPairing.usbIp().isNotEmpty() || LilyApi.connectionMode == LilyApi.ConnectionMode.USB) {
                LilyApi.onUsbDoorCleared()
                connection = LilyApi.ConnectionMode.OFFLINE
                connection = LilyApi.health()
            }
            return@LaunchedEffect
        }
        while (true) {
            val haveUsb = LilyPairing.usbIp().isNotEmpty()
            val tether = UsbDock.isTetherUp()
            tetherUp = tether
            powerPlugged = isPowerPlugged(context)
            if (!tether) {
                if (haveUsb || connection == LilyApi.ConnectionMode.USB) {
                    // Unplugged / tethering off: end the Docked claim NOW, then probe
                    // WireGuard / home Wi-Fi (or stay offline/red) via health().
                    LilyApi.onUsbDoorCleared()
                    connection = LilyApi.ConnectionMode.OFFLINE
                    connection = LilyApi.health()
                }
            } else {
                val usbUp = connection == LilyApi.ConnectionMode.USB
                if (!haveUsb || (!usbUp && connection != LilyApi.ConnectionMode.UNKNOWN)) {
                    if (haveUsb) LilyPairing.setUsbDoor(null)
                    val candidates = UsbDock.findCandidates(LilyConfig.PORT)
                    var found: String? = null
                    for (ip in candidates) {
                        if (LilyApi.probeUsb(ip)) {
                            found = ip
                            break
                        }
                    }
                    if (found != null) {
                        LilyPairing.setUsbDoor(found)
                        connection = LilyApi.health()
                    }
                }
            }
            delay(4000)
        }
    }

    // Pre-warm the PC's voice worker whenever a door comes up - at launch, after a
    // reconnect, after a backend restart, or after failing over to the LAN - so the
    // first spoken reply never pays the ~1-minute cold GPU load. Fire-and-forget.
    LaunchedEffect(connection) {
        if (connection == LilyApi.ConnectionMode.TUNNEL || connection == LilyApi.ConnectionMode.LAN || connection == LilyApi.ConnectionMode.USB) {
            LilyApi.warm()
        }
    }

    // Load the shared persona once the link is up (and on every reconnect). The old
    // one-shot load at composition gave up forever after a slow start - the reason
    // the Prompt box looked like it never saved and the style chip went dark.
    LaunchedEffect(connection) {
        if (connection == LilyApi.ConnectionMode.TUNNEL || connection == LilyApi.ConnectionMode.LAN || connection == LilyApi.ConnectionMode.USB) {
            refreshPersona()
        }
    }

    // The menu (Mood / Voice / Settings) and its state.
    var menuOpen by remember { mutableStateOf(false) }
    var voices by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var selectedVoice by remember { mutableStateOf(LilyStore.loadVoice(context)) }
    var speakReplies by remember { mutableStateOf(LilyStore.loadSpeak(context)) }
    var moodAuto by remember { mutableStateOf(LilyStore.loadMoodAuto(context)) }
    var focusActive by remember { mutableStateOf(false) }
    var focusLeft by remember { mutableStateOf(0) }
    var chatOpen by remember { mutableStateOf(false) } // history is a toggle, not always-on screen real estate
    var selectedModel by remember { mutableStateOf(LilyStore.loadModel(context, LilyConfig.MODEL)) } // which persona the phone talks to
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    // The avatar picker: "" = bundled Lily; otherwise a filename cached in app-private
    // storage (downloaded from the PC through the same token-gated door).
    var avatars by remember { mutableStateOf<List<String>>(emptyList()) }
    var selectedAvatar by remember { mutableStateOf(LilyStore.loadAvatar(context)) }
    var avatarBusy by remember { mutableStateOf(false) }
    var avatarReloadToken by remember { mutableStateOf(0) }
    val avatarFile = remember(selectedAvatar) {
        if (selectedAvatar.isEmpty()) null else File(context.filesDir, "avatars/$selectedAvatar")
    }
    LaunchedEffect(selectedAvatar) { LilyStore.saveAvatar(context, selectedAvatar) }

    // Background photo/GIF: picked from the gallery, copied to app-private storage,
    // served to the page by the /avatar/background handler. GIFs animate for free (CSS).
    var backgroundPhoto by remember { mutableStateOf(LilyStore.loadBackground(context).ifEmpty { null }) }
    // Her lighting: the settings slider scales the scene lights (dimmer = she sits
    // inside a moody background instead of pasted on top of it).
    var lightScale by remember { mutableStateOf(LilyStore.loadLightScale(context)) }
    val bgPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val name = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                    val mime = context.contentResolver.getType(uri) ?: "image/jpeg"
                    val ext = when (mime) {
                        "image/gif" -> ".gif"
                        "image/webp" -> ".webp"
                        "image/png" -> ".png"
                        else -> ".jpg"
                    }
                    val fileName = "photo$ext"
                    val dir = File(context.filesDir, "backgrounds")
                    dir.mkdirs()
                    val dest = File(dir, fileName)
                    val input = context.contentResolver.openInputStream(uri) ?: return@runCatching null
                    input.use { src -> dest.outputStream().use { dst -> src.copyTo(dst) } }
                    fileName
                }.getOrNull()
            }
            if (name != null) {
                backgroundPhoto = name
                LilyStore.saveBackground(context, name)
            }
        }
    }

    // Refresh the voice + model + avatar lists each time the menu opens, so they reflect the PC.
    LaunchedEffect(menuOpen) { if (menuOpen) { voices = LilyApi.voices(); models = LilyApi.models(); avatars = LilyApi.avatars() } }
    // Opening Settings also re-reads the persona, so a change made on the desktop
    // (or a save that failed while offline) shows up without restarting the app.
    LaunchedEffect(menuOpen) { if (menuOpen) refreshPersona() }

    fun chooseAvatar(name: String) {
        if (avatarBusy || name == selectedAvatar) return
        if (name.isEmpty()) {
            selectedAvatar = "" // bundled Lily
            avatarReloadToken++
            return
        }
        avatarBusy = true
        scope.launch {
            val dir = File(context.filesDir, "avatars")
            val cached = File(dir, name)
            val file = if (cached.exists() && cached.length() > 0L) cached
            else LilyApi.downloadAvatar(name, dir)
            if (file != null) {
                selectedAvatar = name
                avatarReloadToken++
            }
            avatarBusy = false
        }
    }

    // --- Cast: switch friend from the phone (the ‹ next to the name opens the picker) ---
    fun pickCharacter(c: LilyApi.CastCharacter) {
        castOpen = false
        if (c.id == (activeChar ?: "")) return
        val prev = activeChar
        if (prev != null) LilyStore.saveLines(context, lines.map { it.fromUser to it.text }, prev)
        activeChar = c.id
        LilyStore.saveCharacter(context, c.id)
        lines = LilyStore.loadLines(context, c.id).map { Line(it.first, it.second) }
        // Each friend has their own add-on prompt / style on the PC and in the phone cache:
        // switch to their cached sheet immediately (blank if they have no add-on yet), then
        // refresh from the PC so the previous friend's words never carry over.
        val ck = c.id
        personaPrompt = LilyStore.loadPersonaPrompt(context, ck)
        syncedPrompt = LilyStore.loadSyncedPrompt(context, ck)
        personaTemp = LilyStore.loadPersonaTemp(context, ck)
        personaCtx = LilyStore.loadPersonaCtx(context, ck)
        activeChip = LilyStore.loadActiveChip(context, ck) ?: ""
        personaSynced = LilyStore.loadPersonaSynced(context, ck)
        stylePending = LilyStore.loadStylePending(context, ck)
        roleplayActions = LilyStore.loadFreeActions(context, ck)
        personaStatus = null
        // Each friend brings their own default voice + avatar when the PC knows them.
        if (!c.voice.isNullOrBlank()) selectedVoice = c.voice
        if (!c.avatar.isNullOrBlank()) chooseAvatar(c.avatar)
        scope.launch { refreshPersona(ck) }
    }
    // Cache the roster on the phone so the picker still lists the friends while the PC reconnects.
    fun cacheCast(list: List<LilyApi.CastCharacter>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { c ->
                arr.put(
                    JSONObject()
                        .put("id", c.id).put("name", c.name).put("color", c.color)
                        .put("flower", c.flower).put("tagline", c.tagline)
                        .put("voice", c.voice ?: JSONObject.NULL)
                        .put("avatar", c.avatar ?: JSONObject.NULL)
                        .put("custom", c.custom)
                )
            }
            LilyStore.saveCast(context, arr.toString())
        }
    }
    // First connect: load the roster and adopt the friend who is active on the PC
    // (unless this phone already chose someone).
    LaunchedEffect(connection) {
        if (connection == LilyApi.ConnectionMode.TUNNEL || connection == LilyApi.ConnectionMode.LAN || connection == LilyApi.ConnectionMode.USB) {
            val info = LilyApi.characters()
            if (info != null) {
                castList = info.characters
                cacheCast(info.characters)
                val cur = activeChar
                if (cur == null || info.characters.none { it.id == cur }) {
                    val pick = info.characters.firstOrNull { it.id == info.active } ?: info.characters.firstOrNull()
                    if (pick != null) pickCharacter(pick)
                }
            }
        }
    }
    // Every time the picker opens, refresh the roster so a friend added on the PC shows up.
    // If this phone was on a friend the PC no longer offers (e.g. one hidden until their model exists),
    // fall back to the PC's active friend so nothing stale is left selected.
    LaunchedEffect(castOpen) {
        if (castOpen) {
            val info = LilyApi.characters()
            if (info != null) {
                castList = info.characters
                cacheCast(info.characters)
                val cur = activeChar
                if (cur == null || info.characters.none { it.id == cur }) {
                    val pick = info.characters.firstOrNull { it.id == info.active } ?: info.characters.firstOrNull()
                    if (pick != null) pickCharacter(pick)
                }
            }
        }
    }

    // Persist everything worth remembering: the conversation (capped, app-private) and
    // the menu settings, so a restart or a crash never loses her memory or your choices.
    LaunchedEffect(lines) { LilyStore.saveLines(context, lines.map { it.fromUser to it.text }, activeChar ?: "lily") }
    LaunchedEffect(selectedVoice, selectedModel, speakReplies, moodAuto) {
        LilyStore.saveSettings(context, selectedVoice, selectedModel, speakReplies, moodAuto)
    }
    LaunchedEffect(pose) { LilyStore.savePose(context, pose) }
    LaunchedEffect(orbiting) { LilyStore.saveOrbiting(context, orbiting) }
    LaunchedEffect(freeWill) { LilyStore.saveFreeWill(context, freeWill) }
    LaunchedEffect(fpsCap) { LilyStore.saveFpsCap(context, fpsCap) }
    LaunchedEffect(lightScale) { LilyStore.saveLightScale(context, lightScale) }

    // Held in an array (not Compose state) so swapping the player never recomposes the UI.
    val player = remember { arrayOfNulls<MediaPlayer>(1) }
    val listState = rememberLazyListState()

    // Milestone 3c: hold-to-talk mic. The phone is the ear; the PC's Whisper hears.
    val micRecorder = remember { MicRecorder() }
    var listening by remember { mutableStateOf(false) }
    var transcribing by remember { mutableStateOf(false) }
    var micNote by remember { mutableStateOf<String?>(null) }
    // Mic modes (desktop parity — chat.js MIC_MODES button/ptt + sendNow): tap vs
    // hold, and whether a finished transcription sends straight away or lands in
    // the input box for editing. Defaults preserve the original behavior.
    var micMode by remember { mutableStateOf(LilyStore.loadMicMode(context)) }
    var sendNow by remember { mutableStateOf(LilyStore.loadSendNow(context)) }
    LaunchedEffect(micMode) { LilyStore.saveMicMode(context, micMode) }
    LaunchedEffect(sendNow) { LilyStore.saveSendNow(context, sendNow) }
    val micGranted = ContextCompat.checkSelfPermission(
        context, Manifest.permission.RECORD_AUDIO
    ) == PackageManager.PERMISSION_GRANTED
    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        micNote = if (granted) "Hold the mic to talk" else "Microphone permission denied"
    }

    // Release the player + mic when the screen goes away — no leaked audio, no hot mic.
    DisposableEffect(Unit) {
        onDispose {
            player[0]?.release()
            player[0] = null
            micRecorder.destroy()
        }
    }

    fun stopSpeech() {
        player[0]?.let { mp ->
            runCatching {
                mp.setOnCompletionListener(null)
                mp.stop()
                mp.release()
            }
        }
        player[0] = null
        speaking = false
    }

    /** Once the voice is done, give the brain its turn again (desktop parity: /api/chat/warm). */
    fun warmBrainSoon() {
        scope.launch {
            delay(1_200)
            LilyApi.chatWarm(selectedModel, activeChar, freeActions = roleplayActions)
        }
    }

    /** Ask the PC to synthesize [text], then play it and animate her mouth while it plays. */
    fun speakReply(text: String) {
        if (!speakReplies) return // muted — she answers in text only
        scope.launch {
            stopSpeech() // interrupt anything still talking
            val wav = LilyApi.speak(text, selectedVoice ?: LilyConfig.VOICE)
            synthesizing = false
            if (wav != null && wav.isNotEmpty()) {
                val file = withContext(Dispatchers.IO) {
                    val f = File(context.cacheDir, "lily_reply.wav")
                    f.outputStream().use { it.write(wav) }
                    f
                }
                val mp = MediaPlayer.create(context, Uri.fromFile(file))
                if (mp != null) {
                    player[0] = mp
                    mp.setOnCompletionListener { done ->
                        speaking = false
                        runCatching { done.release() }
                        player[0] = null
                        warmBrainSoon() // voice finished -> reload the LLM while the user reads/types
                    }
                    speaking = true
                    mp.start()
                } else {
                    warmBrainSoon()
                }
            } else {
                warmBrainSoon() // synthesis failed after the eviction - warm the brain back anyway
            }
        }
    }

    /** Desktop parity for announcements: show the text briefly and speak it in her
     *  voice (respects the mute toggle; waits instead of talking over a reply). */
    fun announceRitual(text: String) {
        ritualNotice = text
        scope.launch {
            delay(10_000)
            if (ritualNotice == text) ritualNotice = null
        }
        if (!speakReplies) return
        scope.launch {
            var waited = 0
            while ((busy || speaking) && waited < 10) {
                delay(1_500)
                waited++
            }
            if (!busy && !speaking) speakReply(text)
        }
    }

    // Greeting ritual (desktop parity): one line 12s after launch — time-of-day
    // flavour, a reunion line after a day or more away, and a fresh memory fact
    // woven in only when it reads naturally. Clock-driven nudges follow below.
    LaunchedEffect(Unit) {
        delay(12_000)
        if (!greetedThisLaunch) {
            greetedThisLaunch = true
            val now = System.currentTimeMillis()
            val last = LilyStore.loadLastChatAt(context)
            val gapH = if (last > 0L) (now - last) / 3_600_000.0 else -1.0
            val fact = if (gapH < 20.0) LilyApi.freshFact() else ""
            val g = composeGreeting(gapH, fact, hourOfDay(now))
            if (g.reunion) mood = "happy"
            announceRitual(g.text)
        }
    }

    // Clock nudges (desktop parity): stretch reminder once per launch after two
    // hours open; late-night line once per calendar day between midnight and 5am.
    val ritualLifecycle = LocalLifecycleOwner.current
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            try {
                if (ritualLifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    val now = System.currentTimeMillis()
                    if (!stretchNudgeGiven && now - appStartMs >= 2 * 3_600_000L) {
                        stretchNudgeGiven = true
                        announceRitual(STRETCH_NUDGE)
                    }
                    if (hourOfDay(now) < 5) {
                        val dayKey = localDayKey(now)
                        if (lateNightNudgeDay != dayKey) {
                            lateNightNudgeDay = dayKey
                            announceRitual(LATE_NIGHT_NUDGE)
                        }
                    }
                }
            } catch (e: Exception) { /* nudges are best-effort */ }
        }
    }

    /** The one door every message goes through: typed, attached, or spoken. */
    fun dispatchMessage(msg: String, atts: List<PendingAtt>) {
        if (busy || msg.isEmpty()) return
        busy = true
        chatOpen = true // reveal the conversation so the reply is seen
        lastChatAt = System.currentTimeMillis() // the soul's 2-minute breathing room
        LilyStore.saveLastChatAt(context, lastChatAt)
        if (moodAuto) mood = inferMood(msg) // her face reads the emotional tone of what you said
        lines = lines + Line(fromUser = true, text = msg + atts.joinToString("") { "\n📎 " + it.name })
        scope.launch {
            val images = atts.filter { it.isImage }.map { it.base64 }
            val docs = atts.filter { !it.isImage }.map { LilyApi.Attachment(it.name, it.mime, it.base64) }
            // Tell the PC which voice engine follows: a Chatterbox reply lets the LLM
            // leave VRAM the moment it finishes (the PC evicts it before speaking), so
            // voice + text take turns on a 6 GB card instead of spilling to shared memory.
            val voiceEngine = if (speakReplies) LilyConfig.ENGINE else "off"
            when (val result = LilyApi.chat(msg, selectedModel, images, docs, activeChar, engine = voiceEngine, freeActions = roleplayActions)) {
                is LilyApi.ChatResult.Ok -> {
                    lines = lines + Line(fromUser = false, text = result.reply)
                    LilyStore.saveLastChatAt(context, System.currentTimeMillis())
                    synthesizing = true
                    speakReply(result.reply)
                }
                is LilyApi.ChatResult.Err -> {
                    lines = lines + Line(fromUser = false, text = "(${result.message})")
                }
            }
            busy = false
        }
    }

    fun send() {
        val msg = draft.trim()
        val atts = pendingAttachments
        if (busy || attaching || (msg.isEmpty() && atts.isEmpty())) return
        draft = ""
        pendingAttachments = emptyList()
        attNote = null
        dispatchMessage(msg.ifEmpty { DEFAULT_ATTACH_REQUEST }, atts)
    }

    /** "Send immediately": a finished transcription goes straight out — with one
     *  courtesy: if she's mid-reply, the words land in the input box instead of
     *  being lost (the desktop's sendNow, minus the footgun). */
    fun sendVoiceNow(text: String) {
        val msg = text.trim()
        if (msg.isEmpty()) return
        if (busy) { draft = text; return }
        dispatchMessage(msg, emptyList())
    }

    fun startListening() {
        if (!micGranted) {
            // First tap only asks; the user holds the mic themselves to actually record.
            micPermission.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (micRecorder.start()) {
            listening = true
            micNote = null
        } else {
            micNote = "Couldn't start the mic"
        }
    }

    fun stopListening() {
        if (!listening) return
        listening = false
        scope.launch {
            val wav = micRecorder.stop()
            if (wav != null) {
                transcribing = true
                val text = LilyApi.transcribe(wav)
                transcribing = false
                if (text != null) {
                    micNote = null
                    if (sendNow) sendVoiceNow(text) else draft = text
                } else {
                    micNote = if (micMode == "tap") "Didn't catch that — tap the mic and speak"
                    else "Didn't catch that — hold the mic and speak"
                }
            } else {
                micNote = null
            }
        }
    }

    // --- Soul ("Her own thoughts"): the desktop's "soul" package, ported ------
    // When the toggle is on, the phone quietly asks the backend every ~75-150s
    // whether she has anything spontaneous to say. The BACKEND owns the
    // guardrails (the shared cooldown file, quiet hours 00:00-05:00, caps, SKIP);
    // the phone adds its own courtesies: never mid-reply, never mid-think, never
    // during a focus session, never within 2 min of a message, never backgrounded,
    // never offline. A line arrives as her chat message, spoken in her voice when
    // the room is quiet. Content never touches the logs — only the kind does.
    var soul by remember { mutableStateOf(LilyStore.loadSoul(context)) }
    LaunchedEffect(soul) { LilyStore.saveSoul(context, soul) }
    val soulLifecycle = LocalLifecycleOwner.current
    LaunchedEffect(soul) {
        if (!soul) return@LaunchedEffect
        // A lazy first beat — she was mid-thought when the mode switched on
        // (the desktop's rule) — then a jittered 75-150s rhythm.
        delay(20_000 + Random.nextLong(0, 20_000))
        while (soul) {
            if (soulLifecycle.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                !busy && !speaking && !focusActive &&
                LilyApi.connectionMode != LilyApi.ConnectionMode.OFFLINE &&
                System.currentTimeMillis() - lastChatAt > 120_000
            ) {
                // Her last few exchanges, labeled like the desktop's ambient prompt.
                val recent = lines.takeLast(6).joinToString("\n") {
                    (if (it.fromUser) "User: " else "Lily: ") + it.text
                }.take(1200)
                val r = LilyApi.soulPoll(selectedModel, recent, mood, activeChar)
                if (r != null) {
                    val kind = r.optString("kind", "spontaneous")
                    val text = r.optString("text", "").trim()
                    if (text.isNotEmpty()) {
                        Log.i("LilySoul", "soul line received ($kind)")
                        lines = lines + Line(fromUser = false, text = text)
                        lastChatAt = System.currentTimeMillis()
                        LilyStore.saveLastChatAt(context, lastChatAt)
                        if (speakReplies && !speaking) speakReply(text)
                    } else {
                        Log.i("LilySoul", "soul: empty line")
                    }
                } else {
                    Log.i("LilySoul", "soul: nothing due")
                }
            }
            delay(75_000 + Random.nextLong(0, 75_000))
        }
    }

    // Focus Mode: a 25-minute pomodoro. Lily calls the start and the break out loud.
    LaunchedEffect(focusActive) {
        if (focusActive) {
            focusLeft = 25 * 60
            speakReply("Focus time. Let's get it done.")
            while (focusLeft > 0) {
                delay(1000)
                focusLeft--
            }
            speakReply("Focus complete. Take a break — you earned it.")
            focusActive = false
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AvatarPanel(
            speaking = speaking,
            mood = mood,
            pose = pose,
            orbiting = orbiting,
            avatarFile = avatarFile,
            avatarReloadToken = avatarReloadToken,
            backgroundPhoto = backgroundPhoto,
            lightScale = lightScale,
            freeWill = freeWill,
            fpsCap = fpsCap,
            active = !gameNightOpen,
            backdrop = AvatarBackdrop.GRADIENT,
            modifier = Modifier.fillMaxSize(),
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // ‹ brings back the cast picker ("Who are you talking to?") — same as the desktop header.
            Text(
                text = "‹",
                color = Color(0xFFE6EDF7),
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { castOpen = true }
                    .padding(horizontal = 8.dp),
            )
            Spacer(Modifier.width(2.dp))
            // Live link light (D13 + Docked): BLUE = Docked (USB cable, zero network),
            // GREEN = tunnel (encrypted), YELLOW = LAN fallback (home only, token-gated),
            // RED = unreachable, GREY = checking. The color is the honest signal; the
            // docs carry the detail.
            val dot = when (connection) {
                LilyApi.ConnectionMode.USB -> Color(0xFF4DA3FF)
                LilyApi.ConnectionMode.TUNNEL -> Color(0xFF52B788)
                LilyApi.ConnectionMode.LAN -> Color(0xFFE8B04B)
                LilyApi.ConnectionMode.OFFLINE -> Color(0xFFDD6B5F)
                LilyApi.ConnectionMode.UNKNOWN -> Color(0xFF9E9E9E)
            }
            Box(modifier = Modifier.size(9.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(8.dp))
            Text(
                text = castList.firstOrNull { it.id == (activeChar ?: "") }?.name ?: "Lily",
                color = Color(0xFFE6EDF7),
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (connection == LilyApi.ConnectionMode.USB) {
                Spacer(Modifier.width(8.dp))
                Text(text = "· Docked", color = Color(0xFF4DA3FF), fontSize = 12.sp)
            } else if (connection == LilyApi.ConnectionMode.OFFLINE) {
                Spacer(Modifier.width(8.dp))
                Text(text = "· reconnecting", color = Color(0xFFDD6B5F), fontSize = 12.sp)
            }
        }

        // Docked waiting hint (v0.3.1): the toggle is on but the USB-tether link is
        // down (cable unplugged or tethering off). This is a waiting/action prompt,
        // NOT a connection claim - the blue "· Docked" label only appears when the
        // USB door actually answered. Tapping opens the phone's tethering screen.
        val dockedHint = docked && !tetherUp && connection != LilyApi.ConnectionMode.USB
        if (dockedHint) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 44.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .clickable { openTetherSettings(context) }
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (powerPlugged) "Docked mode on · USB tethering off — tap to turn it on"
                           else "Docked mode on · plug in the USB cable to dock",
                    color = Color(0xFFE8B04B),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Focus Mode timer pill (top, under the title) with ±5-minute nudges.
        if (focusActive) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = if (dockedHint) 82.dp else 44.dp)
                    .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = "⏱", fontSize = 14.sp)
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "%d:%02d".format(focusLeft / 60, focusLeft % 60),
                    color = Color(0xFFE6EDF7),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                TextButton(onClick = { focusLeft = (focusLeft - 300).coerceAtLeast(0) }) {
                    Text("−5", fontSize = 13.sp)
                }
                TextButton(onClick = { focusLeft += 300 }) {
                    Text("+5", fontSize = 13.sp)
                }
            }
        }

        // Top-right controls (below the status bar): menu gear + chat-history toggle.
        Column(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 2.dp, end = 4.dp),
            horizontalAlignment = Alignment.End,
        ) {
            IconButton(onClick = { menuOpen = true }) {
                Text(text = "⚙️", fontSize = 22.sp)
            }
            IconButton(onClick = { chatOpen = !chatOpen }) {
                Text(text = "💬", fontSize = 20.sp)
            }
            IconButton(onClick = { clipboardOpen = !clipboardOpen }) {
                ClipboardGlyph(active = clipboardOpen)
            }
            // Game Night — ten offline games bundled in the app (controller icon).
            IconButton(onClick = { gameNightOpen = true }) {
                GamepadGlyph()
            }
        }

        // The menu (Mood / Voice / Settings) — a bottom sheet over the avatar.
        LilyMenuSheet(
            showSheet = menuOpen,
            mood = mood,
            onMood = { mood = it },
            selectedPose = pose,
            onPose = { pose = it; freeWill = false }, // explicit intent always wins
            freeWill = freeWill,
            onFreeWill = { freeWill = it },
            fpsCap = fpsCap,
            onFpsCap = { fpsCap = it },
            personaPrompt = personaPrompt,
            onPersonaPrompt = { personaPrompt = it },
            roleplayActions = roleplayActions,
            onRoleplayActions = { v ->
                roleplayActions = v
                LilyStore.saveFreeActions(context, v, activeChar ?: "lily")
            },
            personaTemp = personaTemp,
            onPersonaTemp = {
                personaTemp = it
                activeChip = "" // dragging = custom mix
                LilyStore.saveActiveChip(context, "", activeChar ?: "lily")
            },
            onPersonaTempFinished = { pushStyle("", personaTemp, personaCtx) },
            personaCtx = personaCtx,
            onPersonaCtx = { v -> pushStyle(activeChip, personaTemp, v) },
            personaExample = personaExample,
            personaBusy = personaBusy,
            personaStatus = personaStatus,
            onSavePersona = onSavePersona,
            attachEnabled = attachEnabled,
            onAttachEnabled = { attachEnabled = it },
            micMode = micMode,
            onMicMode = { micMode = it },
            sendNow = sendNow,
            onSendNow = { sendNow = it },
            userVibe0 = userVibe0,
            userVibe1 = userVibe1,
            activeChip = activeChip,
            onPresetSelect = { label, temp -> pushStyle(label, temp, personaCtx) },
            onVibeApply = { slot, v ->
                if (v > 0f) {
                    val ctx = if (slot == 0) userVibe0Ctx else userVibe1Ctx
                    pushStyle(if (slot == 0) "v0" else "v1", v, ctx)
                }
            },
            onVibeSave = { slot ->
                val v = personaTemp
                val c = personaCtx
                if (slot == 0) {
                    LilyStore.saveUserVibe(context, 0, v); userVibe0 = v
                    LilyStore.saveUserVibeCtx(context, 0, c); userVibe0Ctx = c
                } else {
                    LilyStore.saveUserVibe(context, 1, v); userVibe1 = v
                    LilyStore.saveUserVibeCtx(context, 1, c); userVibe1Ctx = c
                }
                pushStyle(if (slot == 0) "v0" else "v1", v, c)
            },
            clipboardCount = clipboardNotes.size,
            onOpenClipboard = { menuOpen = false; clipboardOpen = true },
            orbiting = orbiting,
            onOrbiting = { orbiting = it },
            voices = voices,
            selectedVoice = selectedVoice,
            onVoice = { selectedVoice = it },
            speakReplies = speakReplies,
            onSpeakReplies = { speakReplies = it },
            moodAuto = moodAuto,
            onMoodAuto = { moodAuto = it },
            focusActive = focusActive,
            onFocusToggle = { focusActive = it },
            soul = soul,
            onSoul = { soul = it },
            models = models,
            selectedModel = selectedModel,
            onModel = { selectedModel = it },
            avatars = avatars,
            selectedAvatar = selectedAvatar,
            avatarBusy = avatarBusy,
            onAvatar = { chooseAvatar(it) },
            backgroundSet = backgroundPhoto != null,
            onPickBackground = { bgPicker.launch(arrayOf("image/*")) },
            onClearBackground = {
                backgroundPhoto = null
                LilyStore.saveBackground(context, "")
            },
            lightScale = lightScale,
            onLightScale = { lightScale = it },
            onClearChat = {
                lines = emptyList()
                LilyStore.clearLines(context, activeChar ?: "lily")
                chatOpen = false
            },
            docked = docked,
            onDocked = { on ->
                docked = on
                // Turning Docked on without USB tethering? Jump straight to the
                // phone's tethering screen instead of making the user find it.
                if (on && !UsbDock.isTetherUp()) {
                    menuOpen = false
                    openTetherSettings(context)
                }
            },
            onChangePairing = {
                menuOpen = false
                stopSpeech()
                onChangePairing()
            },
            onDismiss = { menuOpen = false },
        )

        if (castOpen) {
            AlertDialog(
                onDismissRequest = { castOpen = false },
                confirmButton = { TextButton(onClick = { castOpen = false }) { Text("Close") } },
                title = { Text("Who are you talking to?") },
                text = {
                    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                        if (castList.isEmpty()) {
                            Text(text = "No friends found — is your PC reachable?", fontSize = 13.sp, color = Color(0xFFB8AAD6))
                        }
                        castList.forEach { c ->
                            val isActive = c.id == (activeChar ?: "")
                            val dotColor = runCatching { Color(android.graphics.Color.parseColor(c.color)) }.getOrDefault(Color(0xFF8B5CD6))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { pickCharacter(c) }
                                    .padding(horizontal = 6.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(dotColor))
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(text = c.name, fontWeight = if (isActive) FontWeight.Bold else FontWeight.Medium, fontSize = 15.sp, color = Color(0xFF1B1530))
                                    if (c.tagline.isNotBlank()) Text(text = c.tagline, fontSize = 12.sp, color = Color(0xFF6B5B8C))
                                }
                                if (isActive) Text(text = "✓", color = Color(0xFF1E9E6A), fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            }
                        }
                    }
                },
            )
        }

        // The chat + input bar hide while the menu is open, so the sheet's bottom
        // (Settings) is never covered by the always-on input row.
        if (!menuOpen) {
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxSize()
                // Lift the input above the gesture nav bar, and ride it up over the
                // keyboard when it opens — the same insets the prototype used.
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.Bottom,
        ) {
            if (chatOpen && lines.isNotEmpty()) {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        // Shrink the history first when the keyboard is up, so the
                        // clipboard panel and the input bar always stay above it.
                        .weight(1f, fill = false)
                        .heightIn(max = 320.dp)
                        .background(Color.Black.copy(alpha = 0.4f))
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(lines) { line ->
                        AnimatedVisibility(
                            visible = true,
                            enter = fadeIn() + slideInVertically { it / 2 },
                        ) {
                            LineBubble(line)
                        }
                    }
                }
                LaunchedEffect(lines.size) {
                    if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
                }
            }

            val pillText = when {
                busy -> "Thinking…"
                synthesizing -> "Finding their voice…"
                transcribing -> "Listening…"
                else -> null
            }
            AnimatedVisibility(
                visible = pillText != null,
                enter = fadeIn() + slideInVertically { it },
                exit = fadeOut() + slideOutVertically { it },
            ) {
                if (pillText != null) ThinkingPill(pillText)
            }
            micNote?.let { note ->
                Text(
                    text = note,
                    color = Color(0xFF9FB0CC),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            ritualNotice?.let { note ->
                Text(
                    text = note,
                    color = Color(0xFFE6EDF7),
                    fontSize = 13.sp,
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 4.dp)
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            attNote?.let { note ->
                Text(
                    text = note,
                    color = Color(0xFF9FB0CC),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
                )
            }
            if (attachEnabled && pendingAttachments.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    pendingAttachments.forEach { att ->
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = Color.White.copy(alpha = 0.12f),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 12.dp, end = 4.dp),
                            ) {
                                Text(
                                    text = (if (att.isImage) "🖼 " else "📎 ") + att.name,
                                    fontSize = 12.sp,
                                    color = Color(0xFFE0E0E0),
                                    maxLines = 1,
                                )
                                TextButton(
                                    onClick = { pendingAttachments = pendingAttachments.filterNot { it.id == att.id } },
                                    enabled = !busy && !attaching,
                                ) {
                                    Text("×", color = Color(0xFFDD6B5F))
                                }
                            }
                        }
                    }
                }
            }

            // Remind-Me clipboard panel: opens from the top-right clipboard icon
            // (or the menu's Clipboard entry).
            if (clipboardOpen) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .background(Color(0xFF141A24), RoundedCornerShape(16.dp))
                        .padding(12.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "📋 Clipboard",
                            color = Color(0xFFE0E0E0),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { clipboardOpen = false }) {
                            Text("Close", color = Color(0xFF9FB0CC), fontSize = 12.sp)
                        }
                    }
                    if (clipboardNotes.isEmpty()) {
                        Text(
                            text = "Nothing here yet, add a note below or ask them to remind you",
                            color = Color(0xFF9FB0CC),
                            fontSize = 12.sp,
                        )
                    } else {
                        // Bound the notes list and let it scroll, so many notes cannot
                        // push the "Add a note…" row down behind the keyboard.
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 160.dp)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            clipboardNotes.forEach { note ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "• $note",
                                        color = Color(0xFFE0E0E0),
                                        fontSize = 13.sp,
                                        modifier = Modifier.weight(1f),
                                    )
                                    TextButton(
                                        onClick = { saveClipboardList(clipboardNotes - note) },
                                        enabled = !clipboardBusy,
                                    ) {
                                        Text("×", color = Color(0xFFDD6B5F))
                                    }
                                }
                            }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = clipboardDraft,
                            onValueChange = { clipboardDraft = it },
                            placeholder = { Text("Add a note…", fontSize = 13.sp) },
                            modifier = Modifier.weight(1f),
                            singleLine = true,
                            enabled = !clipboardBusy,
                            shape = RoundedCornerShape(14.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Black,
                                unfocusedContainerColor = Color.Black,
                                focusedTextColor = Color(0xFFE0E0E0),
                                unfocusedTextColor = Color(0xFFE0E0E0),
                                focusedPlaceholderColor = Color(0xFF9E9E9E),
                                unfocusedPlaceholderColor = Color(0xFF9E9E9E),
                                cursorColor = Color(0xFFE0E0E0),
                            ),
                        )
                        Spacer(Modifier.width(6.dp))
                        Button(
                            onClick = {
                                val note = clipboardDraft.trim()
                                if (note.isNotEmpty()) {
                                    saveClipboardList((listOf(note) + clipboardNotes).take(100))
                                    clipboardDraft = ""
                                }
                            },
                            enabled = !clipboardBusy && clipboardDraft.isNotBlank(),
                        ) {
                            Text("Add")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (attachEnabled) {
                    IconButton(
                        onClick = { docPicker.launch(ATTACH_MIME_TYPES) },
                        enabled = !busy && !attaching && pendingAttachments.size < MAX_ATT_COUNT,
                    ) {
                        Text("+", fontSize = 24.sp, color = Color(0xFFE0E0E0))
                    }
                    Spacer(Modifier.width(4.dp))
                }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Message") },
                    enabled = !busy,
                    maxLines = 3,
                    shape = RoundedCornerShape(20.dp),
                    // Black box, light-gray text — high contrast so what you type/say
                    // is actually readable against the dark avatar behind it.
                    colors = TextFieldDefaults.colors(
                        focusedContainerColor = Color.Black,
                        unfocusedContainerColor = Color.Black,
                        disabledContainerColor = Color(0xFF121212),
                        focusedTextColor = Color(0xFFE0E0E0),
                        unfocusedTextColor = Color(0xFFE0E0E0),
                        disabledTextColor = Color(0xFF8A8A8A),
                        focusedPlaceholderColor = Color(0xFF9E9E9E),
                        unfocusedPlaceholderColor = Color(0xFF9E9E9E),
                        cursorColor = Color(0xFFE0E0E0),
                        focusedIndicatorColor = Color(0xFF4A5568),
                        unfocusedIndicatorColor = Color(0xFF2D3748),
                        disabledIndicatorColor = Color.Transparent,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                MicButton(
                    listening = listening,
                    enabled = !busy && !transcribing,
                    tapMode = micMode == "tap",
                    onStart = { startListening() },
                    onStop = { stopListening() },
                )
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = { send() },
                    enabled = !busy && !attaching && (draft.isNotBlank() || pendingAttachments.isNotEmpty()),
                ) {
                    Text(if (busy) "…" else "Send")
                }
            }
        }
        }

        if (gameNightOpen) {
            GameNightOverlay(onClose = { gameNightOpen = false })
        }
    }
}

@Composable
private fun LineBubble(line: Line) {
    val bg = if (line.fromUser) Color(0xFF3A5A8C) else Color(0xFF2A2F3A)
    Box(
        modifier = Modifier.fillMaxWidth(),
        contentAlignment = if (line.fromUser) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Text(
            text = line.text,
            color = Color.White,
            fontSize = 14.sp,
            modifier = Modifier
                .background(bg, RoundedCornerShape(14.dp))
                .padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

/** A small floating pill: gear + status text, shown while Lily thinks or finds her voice. */
@Composable
private fun ThinkingPill(text: String) {
    // The gear spins forever while she works — motion reads as "alive," stillness as "frozen."
    val rotation by rememberInfiniteTransition(label = "gear")
        .animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart,
            ),
            label = "gearSpin",
        )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
    ) {
        Row(
            modifier = Modifier
                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(20.dp))
                .padding(horizontal = 14.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "⚙️",
                fontSize = 15.sp,
                modifier = Modifier.graphicsLayer { rotationZ = rotation },
            )
            Spacer(Modifier.width(8.dp))
            Text(text = text, color = Color(0xFFE6EDF7), fontSize = 13.sp)
        }
    }
}

/** Round mic button. Hold mode: press to record, release to send it to Whisper.
 *  Tap mode: one tap starts, one tap stops. The glyph is drawn (no emoji, no
 *  icon pack — the zero-dependency grain of the whole app) and the button
 *  breathes softly while listening. */
@Composable
private fun MicButton(
    listening: Boolean,
    enabled: Boolean,
    tapMode: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val pulseScale = if (listening) {
        val transition = rememberInfiniteTransition(label = "micPulse")
        transition.animateFloat(
            initialValue = 1f,
            targetValue = 1.07f,
            animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
            label = "micScale",
        ).value
    } else 1f
    Box(
        modifier = Modifier
            .size(48.dp)
            .graphicsLayer { scaleX = pulseScale; scaleY = pulseScale }
            .clip(CircleShape)
            .background(
                if (listening) MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
                else Color.White.copy(alpha = 0.12f)
            )
            .pointerInput(enabled, tapMode) {
                if (!enabled) return@pointerInput
                if (tapMode) {
                    detectTapGestures { if (listening) onStop() else onStart() }
                } else {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        onStart()
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        var pressed = true
                        while (pressed) {
                            val event = awaitPointerEvent()
                            pressed = event.changes.any { it.pressed }
                        }
                        onStop()
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        MicGlyph(listening = listening)
    }
}

/** A drawn microphone: capsule, cradle arc, stem, base. Soft red while listening. */
@Composable
private fun MicGlyph(listening: Boolean) {
    val c = if (listening) Color(0xFFFF8A80) else Color(0xFFE0E0E0)
    Canvas(modifier = Modifier.size(24.dp)) {
        val w = size.width
        val h = size.height
        val s = 1.8f.dp.toPx()
        // Capsule
        drawRoundRect(
            color = c,
            topLeft = Offset(w * 0.37f, h * 0.04f),
            size = Size(w * 0.26f, h * 0.50f),
            cornerRadius = CornerRadius(w * 0.13f),
        )
        // Cradle arc (the U under the capsule)
        drawArc(
            color = c,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = Offset(w * 0.20f, h * 0.24f),
            size = Size(w * 0.60f, h * 0.50f),
            style = Stroke(s),
        )
        // Stem + base
        drawLine(c, Offset(w * 0.5f, h * 0.74f), Offset(w * 0.5f, h * 0.90f), s)
        drawLine(c, Offset(w * 0.33f, h * 0.92f), Offset(w * 0.67f, h * 0.92f), s)
    }
}

/**
 * The remind-me clipboard glyph: a white outlined clipboard (board, clip tab,
 * two note lines) — the same drawn-glyph approach as the mic, tuned to sit
 * beside the top-right ⚙️ and 💬 icons. Tints to the theme accent while its
 * panel is open.
 */
@Composable
private fun ClipboardGlyph(active: Boolean) {
    val c = if (active) MaterialTheme.colorScheme.primary else Color(0xFFE6EDF7)
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val s = 1.6f.dp.toPx()
        // Board outline
        drawRoundRect(
            color = c,
            topLeft = Offset(w * 0.14f, h * 0.20f),
            size = Size(w * 0.72f, h * 0.72f),
            cornerRadius = CornerRadius(w * 0.10f),
            style = Stroke(s),
        )
        // Clip tab
        drawRoundRect(
            color = c,
            topLeft = Offset(w * 0.32f, h * 0.08f),
            size = Size(w * 0.36f, h * 0.22f),
            cornerRadius = CornerRadius(h * 0.07f),
            style = Stroke(s),
        )
        // Two note lines
        drawLine(c, Offset(w * 0.30f, h * 0.50f), Offset(w * 0.70f, h * 0.50f), s)
        drawLine(c, Offset(w * 0.30f, h * 0.66f), Offset(w * 0.62f, h * 0.66f), s)
    }
}

/**
 * Mood → face, phone-side. Reads the emotional tone of your message with simple keyword
 * heuristics — the same zero-model-call approach the desktop uses — and maps it to a mood
 * the avatar can wear. Crude by design; it's a first pass, tunable once you've seen her
 * react. Stronger signals are checked before "happy" so e.g. "not bad" doesn't read as joy.
 */
private fun inferMood(text: String): String {
    val t = text.lowercase()
    return when {
        t.containsAny("wow", "whoa", "omg", "no way", "surpris", "unexpected", "what the", "holy") -> "surprised"
        t.containsAny("angry", "hate", "annoying", "frustrat", "furious", "pissed", "damn", "crap", "stupid", "mad at", "so mad") -> "angry"
        t.containsAny("sad", "tired", "exhaust", "depress", "unhappy", "lonely", "hurt", "crying", "awful", "terrible", "struggl", "stuck", "miss you", "bad day", "rough day", "burnt out", "burned out") -> "sad"
        t.containsAny("happy", "glad", "love", "awesome", "great", "lol", "haha", "excit", "amazing", "yay", "fun", "perfect", "thank", "proud", "wonderful", "beautiful") -> "happy"
        else -> "relaxed"
    }
}

private fun String.containsAny(vararg keys: String): Boolean = keys.any { this.contains(it) }


/** Little controller glyph for the Game Night button in the header. */
@Composable
private fun GamepadGlyph() {
    val c = Color(0xFFE6EDF7)
    Canvas(modifier = Modifier.size(22.dp)) {
        val w = size.width
        val h = size.height
        val s = 1.6f.dp.toPx()
        drawRoundRect(
            color = c,
            topLeft = Offset(w * 0.03f, h * 0.27f),
            size = Size(w * 0.94f, h * 0.48f),
            cornerRadius = CornerRadius(w * 0.23f),
            style = Stroke(s),
        )
        drawLine(c, Offset(w * 0.245f, h * 0.41f), Offset(w * 0.245f, h * 0.61f), s)
        drawLine(c, Offset(w * 0.155f, h * 0.51f), Offset(w * 0.335f, h * 0.51f), s)
        drawCircle(c, radius = w * 0.048f, center = Offset(w * 0.70f, h * 0.45f))
        drawCircle(c, radius = w * 0.048f, center = Offset(w * 0.80f, h * 0.57f))
    }
}
