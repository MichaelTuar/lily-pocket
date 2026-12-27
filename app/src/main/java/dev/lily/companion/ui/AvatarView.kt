package dev.lily.companion.ui

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.webkit.WebViewAssetLoader
import java.io.File

/** The avatar panel's backdrop style (mirrors the prototype's enum from ChatViewModel). */
enum class AvatarBackdrop { GRADIENT, TRANSPARENT, SCRIM }

/**
 * The 3D avatar panel.
 *
 * A WebView renders the VRM with three.js + three-vrm, all bundled under assets/avatar.
 * WebGL is the only realistic way to draw a skinned, morphing, MToon-shaded character on
 * Android without shipping a full engine; the page is local and makes no network calls,
 * and the app still has no INTERNET permission.
 *
 * The model itself is not in the APK. It is streamed to the page through
 * [WebViewAssetLoader] from app-private storage, which keeps the page on a normal https
 * origin (ES modules and WebGL behave) without granting the WebView file-system access.
 *
 * Kotlin pushes only one bit of state, [speaking]; the page owns the mouth animation and
 * the idle motion, so a reply does not need a message per syllable.
 */
@SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
@Composable
fun AvatarPanel(
    speaking: Boolean,
    mood: String = "relaxed",
    pose: String = "stand",
    orbiting: Boolean = false,
    avatarFile: File? = null,
    avatarReloadToken: Int = 0,
    backgroundPhoto: String? = null,
    lightScale: Float = 1f,
    freeWill: Boolean = false,
    fpsCap: Int = 0,
    active: Boolean = true,
    backdrop: AvatarBackdrop = AvatarBackdrop.GRADIENT,
    fps: Int = 0,
    panX: Float = 0f,
    panY: Float = 0f,
    zoom: Float = 1f,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val handler = remember { Handler(Looper.getMainLooper()) }
    val holder = remember { arrayOfNulls<WebView>(1) }
    var ready by remember { mutableStateOf(false) }

    // Read inside the lifecycle observer without restarting it on every toggle.
    val activeNow by rememberUpdatedState(active)

    // The model handler reads this at request time, so a freshly downloaded
    // avatar is served on the next page load without rebuilding the WebView.
    val avatarFileNow by rememberUpdatedState(avatarFile)

    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> if (activeNow) holder[0]?.onResume()
                Lifecycle.Event.ON_PAUSE -> holder[0]?.onPause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    key("lily-avatar") {
        AndroidView(
            modifier = modifier,
            factory = { ctx ->
                val assets = WebViewAssetLoader.Builder()
                    .addPathHandler(
                        "/assets/",
                        object : WebViewAssetLoader.PathHandler {
                            /**
                             * ES modules are refused unless the response is served with a
                             * JavaScript MIME type, and the platform's MimeTypeMap varies
                             * by OEM. Mapping explicitly removes that uncertainty; the log
                             * line makes a missing file obvious.
                             */
                            override fun handle(path: String): WebResourceResponse? {
                                val name = path.trimStart('/')
                                if (name.isEmpty()) return null
                                return try {
                                    val stream = ctx.assets.open(name)
                                    val mime = mimeFor(name)
                                    Log.i(TAG, "asset $name ($mime)")
                                    WebResourceResponse(
                                        mime,
                                        if (mime.startsWith("text/")) "utf-8" else null,
                                        200,
                                        "OK",
                                        mapOf("Cache-Control" to "no-store"),
                                        stream,
                                    )
                                } catch (e: Exception) {
                                    Log.i(TAG, "asset missing: $name (${e.message})")
                                    null
                                }
                            }
                        },
                    )
                    .addPathHandler(
                        "/avatar/",
                        object : WebViewAssetLoader.PathHandler {
                            override fun handle(path: String): WebResourceResponse? {
                                // Background photos/GIFs from app-private storage
                                // (filesDir/backgrounds). Strict filename — the cage
                                // holds: no traversal, image MIME types only.
                                if (path.startsWith("background/")) {
                                    val name = path.removePrefix("background/")
                                    if (name.isEmpty() || !Regex("^[A-Za-z0-9_.\\-]+$").matches(name)) return null
                                    val file = File(ctx.filesDir, "backgrounds/$name")
                                    if (!file.exists()) return null
                                    val mime = mimeFor(name)
                                    if (!mime.startsWith("image/")) return null
                                    return WebResourceResponse(
                                        mime, null, 200, "OK",
                                        mapOf("Cache-Control" to "no-store"),
                                        file.inputStream(),
                                    )
                                }
                                if (path != "model.vrm") return null
                                // The chosen avatar (downloaded from the PC, cached in
                                // app-private storage) or the bundled Lily fallback.
                                val chosen = avatarFileNow
                                return try {
                                    val stream: java.io.InputStream
                                    val len: Long?
                                    if (chosen != null && chosen.exists() && chosen.length() > 0L) {
                                        stream = chosen.inputStream()
                                        len = chosen.length()
                                        Log.i(TAG, "avatar file: ${chosen.name}")
                                    } else {
                                        stream = ctx.assets.open("lily.vrm")
                                        len = runCatching {
                                            ctx.assets.openFd("lily.vrm").use { it.length }
                                        }.getOrNull()
                                    }
                                    val headers = mutableMapOf("Cache-Control" to "no-store")
                                    if (len != null && len > 0L) headers["Content-Length"] = len.toString()
                                    WebResourceResponse("model/gltf-binary", null, 200, "OK", headers, stream)
                                } catch (e: Exception) {
                                    Log.w(TAG, "bundled avatar missing", e)
                                    null
                                }
                            }
                        },
                    )
                    .build()

                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    setBackgroundColor(android.graphics.Color.TRANSPARENT)
                    overScrollMode = View.OVER_SCROLL_NEVER
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    setOnLongClickListener { true }

                    settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        allowFileAccess = false
                        allowContentAccess = false
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        mediaPlaybackRequiresUserGesture = false
                        setSupportZoom(false)
                        builtInZoomControls = false
                        displayZoomControls = false
                        textZoom = 100
                    }

                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView, url: String) {
                            Log.i(TAG, "page finished: $url")
                        }

                        override fun onReceivedError(
                            view: WebView,
                            request: WebResourceRequest,
                            error: android.webkit.WebResourceError,
                        ) {
                            if (request.isForMainFrame) {
                                Log.i(TAG, "page error: ${error.errorCode} ${error.description}")
                            }
                        }

                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? =
                            assets.shouldInterceptRequest(request.url)

                        /**
                         * A WebView renderer can be killed by the system when GPU memory
                         * runs out. Returning true keeps that from taking the chat down
                         * with it; the panel simply goes blank until it is reopened.
                         */
                        override fun onRenderProcessGone(
                            view: WebView,
                            detail: RenderProcessGoneDetail,
                        ): Boolean {
                            Log.i(TAG, "avatar renderer died (crashed=${detail.didCrash()})")
                            (view.parent as? ViewGroup)?.removeView(view)
                            view.destroy()
                            holder[0] = null
                            ready = false
                            return true
                        }
                    }

                    webChromeClient = object : android.webkit.WebChromeClient() {
                        override fun onConsoleMessage(msg: android.webkit.ConsoleMessage): Boolean {
                            Log.i(TAG, "console ${msg.messageLevel()}: ${msg.message()} (${msg.sourceId()}:${msg.lineNumber()})")
                            return true
                        }
                    }

                    addJavascriptInterface(
                        Bridge(handler) { kind, text ->
                            when (kind) {
                                "ready" -> {
                                    ready = true
                                    Log.i(TAG, "ready $text")
                                }
                                "failed" -> {
                                    ready = false
                                    Log.i(TAG, "failed $text")
                                }
                                else -> Log.i(TAG, text)
                            }
                        },
                        "Android",
                    )

                    // Remote debugging for the page, but only in a debuggable build.
                    val debuggable =
                        (ctx.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0
                    if (debuggable) WebView.setWebContentsDebuggingEnabled(true)

                    loadUrl("https://$ASSET_HOST/assets/avatar/index.html")
                }.also { holder[0] = it }
            },
        )
    }

    LaunchedEffect(ready, speaking) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript(
            "window.lily && window.lily.setSpeaking(${if (speaking) "true" else "false"})",
            null,
        )
    }

    // Mood → face: push the emotional baseline/reaction to the page. The renderer owns
    // how it looks; Kotlin only says which mood, and a mood this VRM lacks is skipped.
    LaunchedEffect(ready, mood) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript("window.lily && window.lily.setMood('${mood}')", null)
    }

    // Pose → body: the page eases her into the new pose (~1.6 s settle); Kotlin
    // only names it. An unknown pose falls back to 'stand' inside the page.
    LaunchedEffect(ready, pose) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript("window.lily && window.lily.setPose('$pose')", null)
    }

    // Free Will mode: declared AFTER the pose effect so a restored session lands
    // on the saved pose first, then hands the wheel to her lazy drift schedule.
    LaunchedEffect(ready, freeWill) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript(
            "window.lily && window.lily.setFreeWill(${if (freeWill) "true" else "false"})",
            null,
        )
    }

    // Performance cap: 0 = the display's own rate; 30/60 throttle the render loop
    // (app.js logs the real fps every 5 s — the numbers are the proof).
    LaunchedEffect(ready, fpsCap) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript("window.lily && window.lily.setFps($fpsCap)", null)
    }

    // Orbiting mode: the menu toggle decides whether drags turn her. Off = the
    // page ignores avatar gestures entirely (no accidental spins in a pocket).
    LaunchedEffect(ready, orbiting) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript(
            "window.lily && window.lily.setOrbiting(${if (orbiting) "true" else "false"})",
            null,
        )
    }

    // Backdrop, frame cap and manual framing are page settings; changing any of them must
    // not reload the VRM. A background photo (or GIF — CSS animates it natively) rides
    // this same channel: 'photo' + the filename the handler serves.
    LaunchedEffect(ready, backdrop, backgroundPhoto) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        val photo = backgroundPhoto?.replace("'", "")?.replace("\"", "")?.replace("/", "")
        val js = if (!photo.isNullOrEmpty()) {
            "window.lily && window.lily.setBackdrop('photo', '$photo')"
        } else {
            "window.lily && window.lily.setBackdrop('${backdrop.name.lowercase()}')"
        }
        web.evaluateJavascript(js, null)
    }

    // A newly picked avatar: reload the page so the model handler serves the new
    // file. The token increments on every pick (even a re-download of the same
    // name), so the effect always fires when something actually changed.
    LaunchedEffect(avatarReloadToken) {
        val web = holder[0] ?: return@LaunchedEffect
        if (avatarReloadToken > 0 && ready) {
            Log.i(TAG, "avatar changed — reloading page (token $avatarReloadToken)")
            ready = false
            web.loadUrl("https://$ASSET_HOST/assets/avatar/index.html?v=$avatarReloadToken")
        }
    }

    // Her lighting: the settings slider scales the scene lights (app.js) so a
    // moody background photo/GIF can sit behind her without an immersion break.
    LaunchedEffect(ready, lightScale) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript("window.lily && window.lily.setLightScale($lightScale)", null)
    }

    LaunchedEffect(ready, fps) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript("window.lily && window.lily.setFps($fps)", null)
    }

    LaunchedEffect(ready, panX, panY, zoom) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        web.evaluateJavascript("window.lily && window.lily.setView($panX, $panY, $zoom)", null)
    }

    // The transcript covers the panel rather than replacing it, so pausing the page is
    // what keeps a covered avatar from burning GPU time. Hiding the view as well lets the
    // conversation's wallpaper show through the transcript instead of the WebView's own
    // background.
    LaunchedEffect(ready, active) {
        val web = holder[0] ?: return@LaunchedEffect
        if (!ready) return@LaunchedEffect
        if (active) {
            web.visibility = View.VISIBLE
            web.onResume()
            web.evaluateJavascript("window.lily && window.lily.setPaused(false)", null)
        } else {
            web.onPause()
            web.visibility = View.INVISIBLE
            web.evaluateJavascript("window.lily && window.lily.setPaused(true)", null)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            holder[0]?.let { web ->
                runCatching { web.loadUrl("about:blank") }
                runCatching { web.removeJavascriptInterface("Android") }
                runCatching { web.destroy() }
            }
            holder[0] = null
        }
    }
}

/** Receives the page's status messages; always hops to the main thread. */
class Bridge(
    private val handler: Handler,
    private val onEvent: (kind: String, text: String) -> Unit,
) {
    @JavascriptInterface
    fun log(message: String) = post("log", message)

    @JavascriptInterface
    fun ready(payload: String) = post("ready", payload)

    @JavascriptInterface
    fun failed(message: String) = post("failed", message)

    private fun post(kind: String, text: String) {
        handler.post { onEvent(kind, text) }
    }
}

private const val TAG = "LilyAvatar"
private const val ASSET_HOST = "appassets.androidplatform.net"

private fun mimeFor(path: String): String = when {
    path.endsWith(".html") -> "text/html"
    path.endsWith(".js") -> "text/javascript"
    path.endsWith(".css") -> "text/css"
    path.endsWith(".json") -> "application/json"
    path.endsWith(".wasm") -> "application/wasm"
    path.endsWith(".png") -> "image/png"
    path.endsWith(".jpg") || path.endsWith(".jpeg") -> "image/jpeg"
    path.endsWith(".gif") -> "image/gif"
    path.endsWith(".webp") -> "image/webp"
    path.endsWith(".vrm") || path.endsWith(".glb") -> "model/gltf-binary"
    else -> "application/octet-stream"
}
