package com.clypzo.tv

import android.annotation.SuppressLint
import android.graphics.Color as AndroidColor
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
import kotlinx.coroutines.delay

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
 * Full-screen in-app WebView overlay for Adsterra Direct Link.
 *
 * - Loads [url] inside a TV-safe WebView (blocks intent:// / market:// redirects
 *   so ERR_UNKNOWN_URL_SCHEME never breaks the screen).
 * - Counts down [delaySeconds] and automatically calls [onComplete] so the
 *   content/details page opens right away.
 * - Traps D-pad keys while visible so focus cannot move the page underneath.
 * - Pressing Back cancels the ad and returns focus to the poster card.
 * - If a low-end TV box lacks WebView support, falls back cleanly to [onComplete]
 *   without crashing.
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

    // 5-second countdown -> auto-open content page.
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
            runCatching {
                webViewRef?.apply {
                    stopLoading()
                    loadUrl("about:blank")
                    clearHistory()
                    removeAllViews()
                    destroy()
                }
            }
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
                    runCatching {
                        WebView(ctx).apply {
                            setBackgroundColor(AndroidColor.BLACK)
                            isFocusable = false
                            isFocusableInTouchMode = false
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                mediaPlaybackRequiresUserGesture = true
                                javaScriptCanOpenWindowsAutomatically = false
                                setSupportMultipleWindows(false)
                                mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: android.os.Message?,
                                ): Boolean = false
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(
                                    view: WebView?,
                                    loadedUrl: String?,
                                    favicon: android.graphics.Bitmap?,
                                ) {
                                    pageStarted = true
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val target = request?.url?.toString().orEmpty()
                                    val isHttp = target.startsWith("http://", ignoreCase = true) ||
                                        target.startsWith("https://", ignoreCase = true)
                                    // Allow normal web redirects inside WebView; block intent://,
                                    // market://, tel:, etc. so TV never shows an error page.
                                    return !isHttp
                                }
                            }
                            loadUrl(url)
                            webViewRef = this
                        }
                    }.getOrElse {
                        webViewFailed = true
                        android.view.View(ctx)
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
