package dev.lily.companion.ui

import androidx.compose.foundation.layout.width
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.geometry.Offset
import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.net.URLEncoder
import android.graphics.Color as AndroidColor
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.lily.companion.data.LilyApi
import dev.lily.companion.data.LilyPairing

private val GAME_ICONS = mapOf(
    "bouquet" to "💐",
    "petal-drop" to "🌸",
    "minigolf" to "⛳",
    "pool" to "🎱",
    "bingo" to "🎫",
    "chess" to "♟️",
    "checkers" to "⚪",
    "petal-four" to "🌺",
    "cheat" to "🃏",
    "petal-fleet" to "🏎️",
)

/** The ten games bundled inside the APK (assets/games/...) — always offline, no PC needed. */
private val LOCAL_GAMES: List<LilyApi.GameInfo> = listOf(
    LilyApi.GameInfo("bouquet", "Bouquet", "Bouquet - Lily's Game Night.html"),
    LilyApi.GameInfo("petal-drop", "Petal Drop", "Assistant.exe - Petal Drop - Lily's Game Night.html"),
    LilyApi.GameInfo("minigolf", "Mini Golf", "Mini Golf - Lily's Game Night.html"),
    LilyApi.GameInfo("pool", "Pool", "Pool - Lily's Game Night.html"),
    LilyApi.GameInfo("bingo", "Bingo", "Bingo - Lily's Game Night.html"),
    LilyApi.GameInfo("chess", "Chess", "Chess - Lily's Game Night.html"),
    LilyApi.GameInfo("checkers", "Checkers", "Checkers - Lily's Game Night.html"),
    LilyApi.GameInfo("petal-four", "Petal Four", "Petal Four - Lily's Game Night.html"),
    LilyApi.GameInfo("cheat", "Cheat", "Cheat - Lily's Game Night.html"),
    LilyApi.GameInfo("petal-fleet", "Petal Fleet", "Petal Fleet - Lily's Game Night.html"),
)

/**
 * Game Night (phone side): ten games bundled in the app, played fully offline in a
 * locked-down WebView. No PC, no internet, no token — everything (HTML, voice clips,
 * backgrounds) loads from local APK assets through the fake appassets origin.
 * Touch plays the table games natively; Petal Fleet gets an on-screen pad.
 */
@Composable
fun GameNightOverlay(onClose: () -> Unit) {
    var selected by remember { mutableStateOf<LilyApi.GameInfo?>(null) }
    BackHandler {
        if (selected != null) selected = null else onClose()
    }
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF0E0C18)).systemBarsPadding()) {
        val cur = selected
        if (cur == null) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onClose) { Text("‹ Back", color = Color(0xFFE6EDF7), fontSize = 17.sp) }
                    Text("🎮  Game Night", color = Color(0xFFE6EDF7), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                }
                Text(
                    "Ten games bundled for offline play — no PC or internet needed. Touch controls adapt to each game.",
                    fontSize = 12.sp,
                    color = Color(0xFFB8AAD6),
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                )
                LazyVerticalGrid(
                    columns = GridCells.Fixed(2),
                    modifier = Modifier.fillMaxSize().padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(LOCAL_GAMES) { g -> GameCard(g) { selected = g } }
                }
            }
        } else {
            GamePlayer(cur, onExit = { selected = null })
        }
    }
}

@Composable
private fun GameCard(g: LilyApi.GameInfo, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .height(112.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF1B1830))
            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(12.dp),
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(GAME_ICONS[g.id] ?: "🎮", fontSize = 30.sp)
            Spacer(Modifier.weight(1f))
            Text(g.label, color = Color(0xFFF2F5FC), fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Text("Tap to play", color = Color(0xFF9C8FC0), fontSize = 11.sp)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun GamePlayer(g: LilyApi.GameInfo, onExit: () -> Unit) {
    val webRef = remember { mutableStateOf<WebView?>(null) }
    var fleetRacing by remember(g.id) { mutableStateOf(false) }
    val localBase = remember(g.id) { "https://appassets.androidplatform.net/game/" }
    val url = remember(g.id) {
        localBase + URLEncoder.encode(g.file, "UTF-8").replace("+", "%20")
    }
    // Petal Fleet's touch pad only appears once the race is actually running (not on setup/garage screens).
    val padHandler = remember(g.id) { android.os.Handler(android.os.Looper.getMainLooper()) }
    val padPoll = remember(g.id) {
        object : Runnable {
            override fun run() {
                if (g.id != "petal-fleet") return
                try {
                    webRef.value?.evaluateJavascript("(function(){try{return (window.PetalFleet&&PetalFleet.getState)?PetalFleet.getState().screen:'setup'}catch(e){return 'setup'}})()") { r ->
                        fleetRacing = r?.trim()?.trim('"') == "race"
                    }
                } catch (e: Exception) {
                }
                padHandler.postDelayed(this, 350)
            }
        }
    }
    DisposableEffect(g.id) {
        if (g.id == "petal-fleet") padHandler.postDelayed(padPoll, 600)
        onDispose {
            padHandler.removeCallbacks(padPoll)
            try {
                webRef.value?.stopLoading()
                webRef.value?.destroy()
            } catch (e: Exception) {
            }
            webRef.value = null
        }
    }
    Box(modifier = Modifier.fillMaxSize().background(Color(0xFF12101A))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebView(ctx).apply {
                    setBackgroundColor(AndroidColor.parseColor("#12101A"))
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.mediaPlaybackRequiresUserGesture = false
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    settings.builtInZoomControls = false
                    settings.displayZoomControls = false
                    settings.setSupportZoom(false)
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    settings.cacheMode = WebSettings.LOAD_NO_CACHE
                    overScrollMode = android.view.View.OVER_SCROLL_NEVER
                    webViewClient = object : WebViewClient() {

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val u = request?.url?.toString() ?: return true
                            return !u.startsWith(localBase)
                        }

                        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                            val u = request?.url ?: return null
                            // Only our own fake local origin exists here. Everything the games
                            // need (HTML, Opus voice clips, backgrounds) is bundled in the APK
                            // under assets/games/ — read locally, never touched the network.
                            if (u.host != LOCAL_GAME_HOST) return blockedResponse()
                            val path = u.encodedPath ?: return blockedResponse()
                            if (!path.startsWith("/game/")) return blockedResponse()
                            val rel = Uri.decode(path.removePrefix("/game/"))
                            if (rel.isEmpty() || rel.startsWith("/") || rel.contains("..")) return blockedResponse()
                            val assetPath = "games/" + rel
                            val bytes = try {
                                ctx.assets.open(assetPath).use { it.readBytes() }
                            } catch (e: Exception) {
                                return notFoundResponse()
                            }
                            val mime = guessMime(rel)
                            val encoding = if (mime.startsWith("text/")) "utf-8" else null
                            val headers = mutableMapOf(
                                "Cache-Control" to "no-store",
                                "Accept-Ranges" to "bytes",
                            )
                            // Small Range support so <audio> can seek/stream reliably.
                            val range = request.requestHeaders?.entries?.firstOrNull { it.key.equals("Range", true) }?.value
                            if (range != null && range.startsWith("bytes=")) {
                                val spec = range.removePrefix("bytes=").substringBefore(',')
                                val a = spec.substringBefore('-').trim()
                                val b = spec.substringAfter('-', "").trim()
                                val total = bytes.size
                                if (a.isEmpty() && b.isEmpty()) return blockedResponse()
                                var start = if (a.isEmpty()) (total - (b.toIntOrNull() ?: 0)).coerceAtLeast(0) else (a.toIntOrNull() ?: return blockedResponse())
                                var end = if (a.isEmpty()) total - 1 else (b.toIntOrNull() ?: (total - 1))
                                start = start.coerceIn(0, total - 1)
                                end = end.coerceIn(start, total - 1)
                                val part = bytes.copyOfRange(start, end + 1)
                                headers["Content-Range"] = "bytes $start-$end/$total"
                                headers["Content-Length"] = part.size.toString()
                                return WebResourceResponse(mime, encoding, 206, "Partial Content", headers, ByteArrayInputStream(part))
                            }
                            headers["Content-Length"] = bytes.size.toString()
                            return WebResourceResponse(mime, encoding, 200, "OK", headers, ByteArrayInputStream(bytes))
                        }
                    }
                    webChromeClient = WebChromeClient()
                    loadUrl(url)
                    webRef.value = this
                }
            },
        )
        if (g.id == "petal-fleet" && fleetRacing) PetalFleetTouchPad(webRef)
        // Exit chip (top-left) — Game Night's own back button (system back works too).
        Box(modifier = Modifier.fillMaxSize().padding(8.dp), contentAlignment = Alignment.TopStart) {
            Text(
                "✕  " + g.label,
                color = Color(0xFFF2F5FC),
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color(0xB3000000))
                    .clickable { onExit() }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

private const val LOCAL_GAME_HOST = "appassets.androidplatform.net"

private fun blockedResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(ByteArray(0)))

private fun notFoundResponse(): WebResourceResponse =
    WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(ByteArray(0)))

private fun guessMime(path: String): String = when {
    path.endsWith(".html") -> "text/html"
    path.endsWith(".ogg") || path.endsWith(".opus") -> "audio/ogg"
    path.endsWith(".wav") -> "audio/wav"
    path.endsWith(".webp") -> "image/webp"
    path.endsWith(".png") -> "image/png"
    path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
    path.endsWith(".gif") -> "image/gif"
    path.endsWith(".svg") -> "image/svg+xml"
    path.endsWith(".css") -> "text/css"
    path.endsWith(".js") -> "text/javascript"
    else -> "application/octet-stream"
}

private fun sendKey(web: WebView?, code: String, down: Boolean) {
    if (web == null) return
    val type = if (down) "keydown" else "keyup"
    val js = "(function(){var e=new KeyboardEvent('$type',{code:'$code',key:'$code',bubbles:true,cancelable:true});window.dispatchEvent(e);})()"
    try {
        web.evaluateJavascript(js, null)
    } catch (e: Exception) {
    }
}

/**
 * Petal Fleet is the one game that is keyboard-first (the others already use touch
 * pointer events or on-screen buttons). This pad dispatches the same key events the
 * desktop keyboard sends: steer left/right, gas/brake, items 1/2/3, reset, camera, pause.
 */
@Composable
private fun PetalFleetTouchPad(webRef: State<WebView?>) {
    Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
        SteerJoystick(webRef, modifier = Modifier.align(Alignment.BottomStart).padding(bottom = 18.dp))
        Column(
            modifier = Modifier.align(Alignment.BottomEnd).padding(bottom = 18.dp),
            horizontalAlignment = Alignment.End,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TapKeyButton("↺", "KeyR", webRef)
                TapKeyButton("📷", "KeyC", webRef)
                TapKeyButton("⏸", "KeyP", webRef)
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TapKeyButton("🚀", "Digit1", webRef)
                TapKeyButton("🛡", "Digit2", webRef)
                TapKeyButton("⚡", "Digit3", webRef)
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                HoldKeyButton("▼", "KeyS", webRef, 56)
                HoldKeyButton("▲", "KeyW", webRef, 72)
            }
        }
    }
}

/** Horizontal steering joystick: drag left/right to hold A/D; springs back to centre on release. */
@Composable
private fun SteerJoystick(webRef: State<WebView?>, modifier: Modifier = Modifier) {
    var knob by remember { mutableStateOf(0f) }
    val maxTravelPx = with(LocalDensity.current) { 60.dp.toPx() }
    Box(
        modifier = modifier
            .width(190.dp)
            .height(78.dp)
            .clip(RoundedCornerShape(39.dp))
            .background(Color(0x881B1830))
            .border(1.5.dp, Color(0x55FFFFFF), RoundedCornerShape(39.dp))
            .pointerInput(webRef) {
                var activeDir: String? = null
                fun steerTo(x: Float, w: Float) {
                    val cx = w / 2f
                    val dx = ((x - cx) / (w * 0.34f)).coerceIn(-1f, 1f)
                    knob = dx
                    val dir = when {
                        dx < -0.28f -> "KeyA"
                        dx > 0.28f -> "KeyD"
                        else -> null
                    }
                    if (dir != activeDir) {
                        activeDir?.let { sendKey(webRef.value, it, false) }
                        activeDir = dir
                        dir?.let { sendKey(webRef.value, it, true) }
                    }
                }
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    steerTo(down.position.x, size.width.toFloat())
                    try {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            steerTo(ch.position.x, size.width.toFloat())
                            if (!ch.pressed) break
                            ch.consume()
                        }
                    } finally {
                        activeDir?.let { sendKey(webRef.value, it, false) }
                        activeDir = null
                        knob = 0f
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text("◀", color = Color(0x99F2F5FC), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterStart).padding(start = 16.dp))
        Text("▶", color = Color(0x99F2F5FC), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.CenterEnd).padding(end = 16.dp))
        Box(
            modifier = Modifier
                .offset { IntOffset((knob * maxTravelPx).roundToInt(), 0) }
                .size(58.dp)
                .clip(CircleShape)
                .background(if (knob == 0f) Color(0xB01B1830) else Color(0xCC8B5CD6))
                .border(1.5.dp, Color(0x88FFFFFF), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text("↔", color = Color(0xFFF2F5FC), fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun HoldKeyButton(label: String, code: String, webRef: State<WebView?>, size: Int) {
    var pressed by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(if (pressed) Color(0xCC8B5CD6) else Color(0x881B1830))
            .border(1.5.dp, Color(0x55FFFFFF), CircleShape)
            .pointerInput(code) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    sendKey(webRef.value, code, true)
                    try {
                        waitForUpOrCancellation()
                    } finally {
                        pressed = false
                        sendKey(webRef.value, code, false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(0xFFF2F5FC), fontSize = if (size >= 70) 19.sp else 15.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun TapKeyButton(label: String, code: String, webRef: State<WebView?>) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color(0xAA1B1830))
            .border(1.dp, Color(0x55FFFFFF), CircleShape)
            .clickable {
                sendKey(webRef.value, code, true)
                sendKey(webRef.value, code, false)
            }
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Color(0xFFF2F5FC), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}
