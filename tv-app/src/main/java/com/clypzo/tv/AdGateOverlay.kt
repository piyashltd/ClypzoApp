package com.clypzo.tv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.InetAddress

/**
 * Remote-controlled Adsterra Direct Link gate (configured via `ads` in
 * `tv-sections.json`, loaded by [TvConfigLoader]).
 *
 * - `enabled`: turn ads on/off remotely without an app update.
 * - `directLink`: Adsterra Direct Link URL.
 * - `delaySeconds`: countdown seconds before auto-opening the content page.
 * - `cooldownSeconds`: optional minimum gap between ads (0 = every click).
 */
internal object AdGateController {
    private var lastShownAtMs: Long = 0L

    fun shouldShow(ads: AdConfig, safeMode: Boolean): Boolean {
        if (safeMode || !ads.enabled) return false
        val link = ads.directLink.trim()
        if (link.isBlank() || link.contains("YOUR_ADSTERRA_DIRECT_LINK_HERE")) return false
        if (!link.startsWith("http://", ignoreCase = true) &&
            !link.startsWith("https://", ignoreCase = true)
        ) {
            return false
        }
        if (ads.cooldownSeconds > 0L) {
            val elapsedMs = System.currentTimeMillis() - lastShownAtMs
            if (elapsedMs < ads.cooldownSeconds * 1_000L) return false
        }
        return true
    }

    fun markShown() {
        lastShownAtMs = System.currentTimeMillis()
    }
}

/**
 * Pre-warmed, reusable WebView pool for Android TV.
 *
 * Creating the first WebView on Android TV initializes the Chromium
 * engine and can take 1.5-2.5s. Warming it up once in the background
 * after splash + pre-resolving the Adsterra host DNS removes that
 * cold-start lag, and reusing the same WebView across poster clicks
 * keeps subsequent loads instant.
 */
@SuppressLint("SetJavaScriptEnabled")
internal object AdWebViewPool {
    private var cachedWebView: WebView? = null
    private var unsupported: Boolean = false
    private var lastDnsHost: String? = null

    /**
     * Call on the main thread after splash (when ads are enabled).
     * Pre-resolves the direct-link DNS on IO and initializes one
     * reusable WebView instance ready for instant attachment.
     */
    suspend fun warmUp(context: Context, ads: AdConfig, safeMode: Boolean) {
        if (unsupported || safeMode || !ads.enabled) return
        val link = ads.directLink.trim()
        if (link.isBlank() || link.contains("YOUR_ADSTERRA_DIRECT_LINK_HERE")) return

        // 1. Pre-resolve DNS on background thread so the first click skips DNS wait.
        val host = runCatching { Uri.parse(link).host }.getOrNull()
        if (!host.isNullOrBlank() && host != lastDnsHost) {
            lastDnsHost = host
            withContext(Dispatchers.IO) {
                runCatching { InetAddress.getAllByName(host) }
            }
        }

        // 2. Warm up Chromium WebView engine on the main thread.
        if (cachedWebView == null && !unsupported) {
            withContext(Dispatchers.Main) {
                if (cachedWebView == null && !unsupported) {
                    cachedWebView = createConfiguredWebView(context.applicationContext)
                }
            }
        }
    }

    fun acquire(context: Context): WebView? {
        if (unsupported) return null
        val existing = cachedWebView
        if (existing != null) {
            cachedWebView = null
            (existing.parent as? ViewGroup)?.removeView(existing)
            return existing
        }
        return createConfiguredWebView(context.applicationContext)
    }

    fun release(webView: WebView?) {
        if (webView == null) return
        runCatching {
            webView.stopLoading()
            webView.webViewClient = WebViewClient()
            webView.webChromeClient = WebChromeClient()
            webView.loadUrl("about:blank")
            webView.clearHistory()
            (webView.parent as? ViewGroup)?.removeView(webView)
            if (cachedWebView == null) {
                cachedWebView = webView
            } else {
                webView.destroy()
            }
        }.onFailure {
            runCatching { webView.destroy() }
        }
    }

    private fun createConfiguredWebView(appContext: Context): WebView? =
        runCatching {
            WebView(appContext).apply {
                setBackgroundColor(AndroidColor.BLACK)
                setLayerType(View.LAYER_TYPE_HARDWARE, null)
                isFocusable = false
                isFocusableInTouchMode = false
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false)
                }
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = true
                    databaseEnabled = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    mediaPlaybackRequiresUserGesture = true
                    javaScriptCanOpenWindowsAutomatically = false
                    setSupportMultipleWindows(false)
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }
                runCatching {
                    val cookies = CookieManager.getInstance()
                    cookies.setAcceptCookie(true)
                    cookies.setAcceptThirdPartyCookies(this, true)
                }
            }
        }.getOrElse {
            unsupported = true
            null
        }
}

/**
 * Full-screen in-app WebView overlay for Adsterra Direct Link.
 *
 * - Acquires the pre-warmed [AdWebViewPool] WebView for instant startup.
 * - Blocks intent:// / market:// redirects so ERR_UNKNOWN_URL_SCHEME never shows.
 * - Counts down [delaySeconds] and automatically calls [onComplete].
 * - Traps D-pad keys while visible; Back cancels and restores focus.
 * - Returns the WebView to [AdWebViewPool] on close so next clicks stay fast.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AdGateOverlay(
    url: String,
    accent: Color,
    delaySeconds: Int = 5,
    onCancel: () -> Unit,
    onComplete: () -> Unit,
) {
    val latestOnComplete by rememberUpdatedState(onComplete)
    val latestOnCancel by rememberUpdatedState(onCancel)

    var remaining by remember(url, delaySeconds) {
        mutableIntStateOf(delaySeconds.coerceAtLeast(1))
    }
    var webViewFailed by remember { mutableStateOf(false) }
    var pageStarted by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    val trapFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { restoreFocus(trapFocus) }

    // If WebView could not be created on this TV box, skip directly to content.
    LaunchedEffect(webViewFailed) {
        if (webViewFailed) latestOnComplete()
    }

    // Countdown -> auto-open content page.
    LaunchedEffect(url, delaySeconds) {
        val total = delaySeconds.coerceAtLeast(1)
        for (sec in total downTo 1) {
            remaining = sec
            delay(1_000L)
        }
        latestOnComplete()
    }

    DisposableEffect(Unit) {
        onDispose {
            AdWebViewPool.release(webViewRef)
            webViewRef = null
        }
    }

    BackHandler { latestOnCancel() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                when (event.key) {
                    Key.DirectionUp, Key.DirectionDown,
                    Key.DirectionLeft, Key.DirectionRight,
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> true
                    else -> false
                }
            }
            .focusRequester(trapFocus)
            .focusable(),
    ) {
        if (!webViewFailed) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val wv = AdWebViewPool.acquire(ctx)
                    if (wv == null) {
                        webViewFailed = true
                        View(ctx)
                    } else {
                        wv.webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                if (newProgress >= 20) pageStarted = true
                            }

                            override fun onCreateWindow(
                                view: WebView?,
                                isDialog: Boolean,
                                isUserGesture: Boolean,
                                resultMsg: android.os.Message?,
                            ): Boolean = false
                        }
                        wv.webViewClient = object : WebViewClient() {
                            override fun onPageStarted(
                                view: WebView?,
                                loadedUrl: String?,
                                favicon: android.graphics.Bitmap?,
                            ) {
                                if (loadedUrl != "about:blank") {
                                    pageStarted = true
                                }
                            }

                            override fun onPageCommitVisible(view: WebView?, loadedUrl: String?) {
                                if (loadedUrl != "about:blank") {
                                    pageStarted = true
                                }
                            }

                            override fun shouldOverrideUrlLoading(
                                view: WebView?,
                                request: WebResourceRequest?,
                            ): Boolean {
                                val target = request?.url?.toString().orEmpty()
                                val isHttp = target.startsWith("http://", ignoreCase = true) ||
                                    target.startsWith("https://", ignoreCase = true)
                                return !isHttp
                            }
                        }
                        wv.loadUrl(url)
                        webViewRef = wv
                        wv
                    }
                },
            )
        }

        if (!pageStarted) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                TvLoading()
            }
        }

        // Top-right countdown badge
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 24.dp, end = 28.dp)
                .background(Color(0xD90B0E14), RoundedCornerShape(presetCorner(24.dp)))
                .border(1.dp, accent.copy(alpha = 0.55f), RoundedCornerShape(presetCorner(24.dp)))
                .padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(Modifier.size(8.dp).background(accent, CircleShape))
            Spacer(Modifier.width(10.dp))
            Text(
                text = "Ad  •  Opening in ${remaining}s",
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}
