package com.example.browser

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.PermissionRequest
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.os.Message
import androidx.annotation.Keep
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withScale
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

data class TabWebCallbacks(
    val onPageStarted: (tabId: String, url: String) -> Unit,
    val onPageFinished: (tabId: String, url: String, title: String, canGoBack: Boolean, canGoForward: Boolean) -> Unit,
    val onProgressChanged: (tabId: String, progress: Int) -> Unit,
    val onTitleReceived: (tabId: String, title: String) -> Unit,
    val onTrackerBlocked: (tabId: String, host: String) -> Unit,
    val onInsecureHttpIntercepted: (tabId: String, originalHttpUrl: String) -> Unit,
    val onNetworkRequestLogged: (NetworkRequestLog) -> Unit,
    val onFocusDistractionBlocked: (tabId: String, host: String) -> Unit,
    val onVideoDetected: (tabId: String, media: DetectedVideoMedia) -> Unit = { _, _ -> },
    val onImagesDetected: (tabId: String, images: List<DetectedImageMedia>) -> Unit = { _, _ -> },
    val onDownloadRequested: (
        tabId: String,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String,
        referer: String?
    ) -> Unit = { _, _, _, _, _, _ -> },
    val onInlineDataDownload: (
        fileName: String,
        mimeType: String,
        base64Data: String
    ) -> Unit = { _, _, _ -> },
    val onImageLongPressed: (
        imageUrl: String,
        referer: String?
    ) -> Unit = { _, _ -> },
    val onWebMediaPlaybackStarted: (tabId: String) -> Unit = {},
    val onShowFileChooser: (
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams?
    ) -> Boolean = { cb, _ ->
        cb.onReceiveValue(null)
        false
    }
)

/**
 * Manages live Android WebView instances per browser tab (including simultaneous Split-Screen panes).
 * Supports Ad & Tracker blocking, live Network Request inspection, Focus distraction blocking,
 * Find-in-Page, Reader Mode DOM extraction, and Web Clipper text capture.
 */
class WebViewTabManager(
    private val context: Context,
    private val callbacks: TabWebCallbacks
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val webViews = ConcurrentHashMap<String, WebView>()
    private val currentHosts = ConcurrentHashMap<String, String>()
    private val lastActiveAt = ConcurrentHashMap<String, Long>()
    private val httpBypassUrls = ConcurrentHashMap.newKeySet<String>()
    private val mutedTabIds = ConcurrentHashMap.newKeySet<String>()
    private val tabZoomLevels = ConcurrentHashMap<String, Int>()
    private val tabUserAgents = ConcurrentHashMap<String, UserAgentMode>()
    private val lastNonGoogleUrls = ConcurrentHashMap<String, String>()
    private val lastOAuthStartUrls = ConcurrentHashMap<String, String>()

    private val pendingLogs = ConcurrentLinkedQueue<NetworkRequestLog>()
    private val pendingBlockedEvents = ConcurrentLinkedQueue<Pair<String, String>>()
    private val pendingVideoEvents = ConcurrentLinkedQueue<Pair<String, DetectedVideoMedia>>()
    private val flushScheduled = AtomicBoolean(false)

    private val flushTelemetryRunnable: Runnable = Runnable {
        flushScheduled.set(false)
        var processed = 0
        while (processed < 64) {
            val log = pendingLogs.poll() ?: break
            callbacks.onNetworkRequestLogged(log)
            processed++
        }
        while (true) {
            val blocked = pendingBlockedEvents.poll() ?: break
            callbacks.onTrackerBlocked(blocked.first, blocked.second)
        }
        while (true) {
            val video = pendingVideoEvents.poll() ?: break
            callbacks.onVideoDetected(video.first, video.second)
        }
        if (pendingLogs.isNotEmpty() && flushScheduled.compareAndSet(false, true)) {
            mainHandler.postDelayed(flushTelemetryRunnable, TELEMETRY_BATCH_MS)
        }
    }

    private fun scheduleTelemetryFlush() {
        if (flushScheduled.compareAndSet(false, true)) {
            mainHandler.postDelayed(flushTelemetryRunnable, TELEMETRY_BATCH_MS)
        }
    }

    @Volatile
    var adBlockEnabled: Boolean = true

    @Volatile
    var httpsOnlyEnabled: Boolean = true

    @Volatile
    var darkWebPagesEnabled: Boolean = false

    @Volatile
    var focusModeActive: Boolean = false

    @Volatile
    var focusBlocklist: Set<String> = emptySet()

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(tab: BrowserTab, autoLoadIfHibernated: Boolean = true): WebView {
        lastActiveAt[tab.id] = System.currentTimeMillis()
        val existing = webViews[tab.id]
        if (existing != null) return existing
        val created = createConfiguredWebView(tab)
        val previous = webViews.putIfAbsent(tab.id, created)
        if (previous != null) {
            created.destroy()
            return previous
        }
        if (autoLoadIfHibernated &&
            (tab.url.startsWith("http://", ignoreCase = true) || tab.url.startsWith("https://", ignoreCase = true))
        ) {
            currentHosts[tab.id] = tab.url.toUri().host.orEmpty()
            applyAuthCompatibilityForUrl(created, tab, tab.url)
            created.loadUrl(tab.url)
        }
        return created
    }

    /**
     * Pauses background WebViews to reduce CPU/battery usage and hibernates oldest inactive
     * non-pinned WebViews beyond MAX_LIVE_WEBVIEWS while keeping their tab metadata intact.
     */
    fun syncTabLifecycle(
        visibleTabIds: Set<String>,
        protectedTabIds: Set<String>
    ) {
        val now = System.currentTimeMillis()
        visibleTabIds.forEach { id -> lastActiveAt[id] = now }

        webViews.forEach { (tabId, wv) ->
            if (tabId in visibleTabIds) {
                wv.onResume()
            } else if (tabId !in protectedTabIds) {
                wv.onPause()
            }
        }

        if (webViews.size > MAX_LIVE_WEBVIEWS) {
            val candidates = webViews.keys
                .filter { it !in visibleTabIds && it !in protectedTabIds }
                .sortedBy { lastActiveAt[it] ?: 0L }
            val excess = webViews.size - MAX_LIVE_WEBVIEWS
            candidates.take(excess).forEach { evictId ->
                hibernateTab(evictId)
            }
        }
    }

    private fun hibernateTab(tabId: String) {
        webViews.remove(tabId)?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            wv.stopLoading()
            wv.onPause()
            wv.destroy()
        }
        lastActiveAt.remove(tabId)
    }

    fun pauseForAppBackground(keepAudioAlive: Boolean) {
        if (keepAudioAlive) return
        webViews.values.forEach { it.onPause() }
    }

    fun resumeVisibleTabs(visibleTabIds: Set<String>) {
        visibleTabIds.forEach { id ->
            webViews[id]?.onResume()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createConfiguredWebView(tab: BrowserTab): WebView {
        val wv = WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                javaScriptCanOpenWindowsAutomatically = true
                setSupportMultipleWindows(true)
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                builtInZoomControls = true
                displayZoomControls = false
                setSupportZoom(true)
                mediaPlaybackRequiresUserGesture = false
                userAgentString = sanitizeAndroidWebViewUa(userAgentString)
                if (tab.isPrivate) {
                    domStorageEnabled = false
                    cacheMode = WebSettings.LOAD_NO_CACHE
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                        @Suppress("DEPRECATION")
                        saveFormData = false
                    }
                } else {
                    domStorageEnabled = true
                    cacheMode = WebSettings.LOAD_DEFAULT
                }
            }

            if (tab.isPrivate) {
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, false)
            } else {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    callbacks.onProgressChanged(tab.id, newProgress)
                }

                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) {
                        callbacks.onTitleReceived(tab.id, title)
                    }
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    val parentWebView = view ?: return false
                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                    val tempWebView = WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.userAgentString = sanitizeAndroidWebViewUa(parentWebView.settings.userAgentString)
                        if (!tab.isPrivate) {
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        }
                    }
                    tempWebView.webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            popupView: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val popupUri = request?.url ?: return true
                            val popupScheme = popupUri.scheme?.lowercase()
                            if (popupScheme == "http" || popupScheme == "https") {
                                val targetUrl = popupUri.toString()
                                trackOAuthOriginUrl(tab.id, targetUrl)
                                applyAuthCompatibilityForUrl(parentWebView, tab, targetUrl)
                                parentWebView.loadUrl(targetUrl)
                            }
                            popupView?.destroy()
                            return true
                        }
                    }
                    transport.webView = tempWebView
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    val req = request ?: return
                    val originScheme = req.origin?.scheme?.lowercase()
                    if (originScheme != "https") {
                        req.deny()
                        return
                    }
                    // Grant EME/Protected Media ID on HTTPS origins (required for Spotify Web playback)
                    val allowed = req.resources.filter { res ->
                        res == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                    }.toTypedArray()
                    if (allowed.isNotEmpty()) {
                        req.grant(allowed)
                    } else {
                        req.deny()
                    }
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    val cb = filePathCallback ?: return false
                    return callbacks.onShowFileChooser(cb, fileChooserParams)
                }
            }

            // Minimal, non-privileged bridge strictly for blob: download handoff
            addJavascriptInterface(
                VeloBlobDownloadBridge { fileName, mimeType, base64Data ->
                    mainHandler.post {
                        callbacks.onInlineDataDownload(fileName, mimeType, base64Data)
                    }
                },
                BLOB_BRIDGE_NAME
            )

            // Minimal playback-state bridge so WebView HTML5 <video>/<audio> coordinates with native players
            addJavascriptInterface(
                VeloMediaPlaybackBridge {
                    mainHandler.post {
                        callbacks.onWebMediaPlaybackStarted(tab.id)
                    }
                },
                MEDIA_BRIDGE_NAME
            )

            // Universal WebView Download Listener (handles HTTP/HTTPS, blob:, and data: downloads)
            setDownloadListener { downloadUrl, userAgent, contentDisposition, mimetype, _ ->
                val raw = downloadUrl?.trim().orEmpty()
                if (raw.isEmpty()) return@setDownloadListener
                val safeMime = mimetype.orEmpty()
                val safeDisposition = contentDisposition.orEmpty()
                val safeUa = userAgent.orEmpty().ifBlank { settings.userAgentString.orEmpty() }
                val referer = this.url

                when {
                    raw.startsWith("data:", ignoreCase = true) -> {
                        val header = raw.substringAfter("data:").substringBefore(",", "")
                        val inferredMime = header.substringBefore(";").ifBlank { safeMime.ifBlank { "application/octet-stream" } }
                        val payload = raw.substringAfter(",", "")
                        val guessed = try {
                            URLUtil.guessFileName("velo_download", safeDisposition, inferredMime)
                        } catch (_: Exception) {
                            "velo_download"
                        }
                        if (payload.isNotBlank()) {
                            callbacks.onInlineDataDownload(guessed, inferredMime, payload)
                        }
                    }

                    raw.startsWith("blob:", ignoreCase = true) -> {
                        val guessed = try {
                            URLUtil.guessFileName("velo_blob", safeDisposition, safeMime)
                        } catch (_: Exception) {
                            "velo_download"
                        }
                        val quotedUrl = JSONObject.quote(raw)
                        val quotedName = JSONObject.quote(guessed)
                        val quotedMime = JSONObject.quote(safeMime)
                        val blobFetchJs = """
                            (function() {
                                fetch($quotedUrl)
                                    .then(function(r) { return r.blob(); })
                                    .then(function(blob) {
                                        var reader = new FileReader();
                                        reader.onloadend = function() {
                                            if (reader.result && window.$BLOB_BRIDGE_NAME) {
                                                window.$BLOB_BRIDGE_NAME.onBlobReady($quotedName, blob.type || $quotedMime || 'application/octet-stream', String(reader.result));
                                            }
                                        };
                                        reader.readAsDataURL(blob);
                                    })
                                    .catch(function(){});
                            })();
                        """.trimIndent()
                        evaluateJavascript(blobFetchJs, null)
                    }

                    raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> {
                        callbacks.onDownloadRequested(tab.id, raw, safeUa, safeDisposition, safeMime, referer)
                    }
                }
            }

            // Long-press on webpage images -> prompt to download or open in Velo Image Viewer
            setOnLongClickListener {
                val hit = hitTestResult
                val extra = hit.extra?.trim().orEmpty()
                val isImage = hit.type == WebView.HitTestResult.IMAGE_TYPE ||
                    hit.type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE
                if (isImage && (extra.startsWith("http://", ignoreCase = true) ||
                        extra.startsWith("https://", ignoreCase = true) ||
                        extra.startsWith("data:image/", ignoreCase = true))
                ) {
                    callbacks.onImageLongPressed(extra, this.url)
                    true
                } else {
                    false
                }
            }

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase() ?: return true
                    if (scheme != "http" && scheme != "https" && scheme != "about") {
                        return true
                    }
                    val host = (uri.host ?: "").lowercase().removePrefix("www.")
                    if (isHostBlockedByFocus(host)) {
                        callbacks.onFocusDistractionBlocked(tab.id, host)
                        return true
                    }
                    if (scheme == "http" && httpsOnlyEnabled && !httpBypassUrls.contains(uri.toString())) {
                        callbacks.onInsecureHttpIntercepted(tab.id, uri.toString())
                        return true
                    }
                    // Direct downloadable file links: hand off cleanly to Velo Downloader so files never stall in WebView
                    val pathLower = uri.path?.lowercase().orEmpty()
                    val matchedDownloadMime = DIRECT_DOWNLOAD_EXTENSIONS.entries.firstOrNull { (ext, _) ->
                        pathLower.endsWith(ext)
                    }?.value
                    if ((scheme == "http" || scheme == "https") && matchedDownloadMime != null) {
                        callbacks.onDownloadRequested(
                            tab.id,
                            uri.toString(),
                            view?.settings?.userAgentString.orEmpty(),
                            "",
                            matchedDownloadMime,
                            view?.url
                        )
                        return true
                    }
                    // Domain-scoped Google/GitHub OAuth compatibility: update UA + 3P cookies before request fires
                    if (view != null && (scheme == "http" || scheme == "https")) {
                        val targetUrl = uri.toString()
                        val uaChanged = applyAuthCompatibilityForUrl(view, tab, targetUrl)
                        if (uaChanged && request.isForMainFrame) {
                            view.loadUrl(targetUrl)
                            return true
                        }
                    }
                    return false
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    if (request.isForMainFrame) return null
                    val pageHost = currentHosts[tab.id].orEmpty()
                    val reqHost = request.url?.host.orEmpty()
                    if (isGoogleAuthHost(pageHost) ||
                        isGoogleAuthHost(reqHost) ||
                        isOAuthCookieFlowHost(pageHost) ||
                        isOAuthCookieFlowHost(reqHost)
                    ) {
                        return super.shouldInterceptRequest(view, request)
                    }
                    val decision = AdBlockerEngine.evaluateRequest(reqUrl, pageHost, adBlockEnabled)
                    val resType = classifyResourceType(reqUrl)

                    if (pendingLogs.size < 180) {
                        pendingLogs.offer(
                            NetworkRequestLog(
                                tabId = tab.id,
                                host = reqHost.ifBlank { "unknown" },
                                url = reqUrl,
                                resourceType = resType,
                                wasBlocked = decision.blocked,
                                reason = decision.reason
                            )
                        )
                    }
                    if (decision.blocked) {
                        pendingBlockedEvents.offer(tab.id to reqHost)
                    } else {
                        detectVideoFromRequestUrl(reqUrl, tab.title)?.let { media ->
                            pendingVideoEvents.offer(tab.id to media)
                        }
                    }
                    scheduleTelemetryFlush()

                    return if (decision.blocked) {
                        AdBlockerEngine.createEmptyBlockedResponse()
                    } else {
                        super.shouldInterceptRequest(view, request)
                    }
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                    super.onPageStarted(view, url, favicon)
                    val safeUrl = url.orEmpty()
                    currentHosts[tab.id] = safeUrl.toUri().host.orEmpty()
                    trackOAuthOriginUrl(tab.id, safeUrl)
                    callbacks.onPageStarted(tab.id, safeUrl)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    val safeUrl = url.orEmpty()
                    currentHosts[tab.id] = safeUrl.toUri().host.orEmpty()
                    if (view != null && (safeUrl.startsWith("http://") || safeUrl.startsWith("https://"))) {
                        if (adBlockEnabled) {
                            view.evaluateJavascript(AdBlockerEngine.COSMETIC_AD_CLEANUP_JS, null)
                        }
                        WebAppService.getEnhancementScriptForUrl(safeUrl)?.let { appScript ->
                            view.evaluateJavascript(appScript, null)
                        }
                        applyDarkPageStyle(view, darkWebPagesEnabled)
                        if (mutedTabIds.contains(tab.id)) {
                            applyTabMuteJs(view, true)
                        }
                        injectWebMediaCoordinatorJs(view)
                        val desiredZoom = tabZoomLevels[tab.id] ?: 100
                        if (view.settings.textZoom != desiredZoom) {
                            view.settings.textZoom = desiredZoom
                        }
                        scanPageForVideos(tab.id)
                    }
                    callbacks.onPageFinished(
                        tab.id,
                        safeUrl,
                        view?.title.orEmpty().ifBlank { safeUrl.toUri().host ?: safeUrl },
                        view?.canGoBack() == true,
                        view?.canGoForward() == true
                    )
                }
            }
        }
        return wv
    }

    fun isHostBlockedByFocus(rawHost: String): Boolean {
        if (!focusModeActive || focusBlocklist.isEmpty()) return false
        val host = rawHost.trim().lowercase().removePrefix("www.")
        if (host.isBlank()) return false
        return focusBlocklist.any { blocked ->
            host == blocked || host.endsWith(".$blocked")
        }
    }

    fun loadUrl(tab: BrowserTab, url: String, bypassHttpsCheck: Boolean = false): Boolean {
        val host = url.toUri().host.orEmpty().lowercase().removePrefix("www.")
        if (isHostBlockedByFocus(host)) {
            callbacks.onFocusDistractionBlocked(tab.id, host)
            return false
        }
        val wv = getOrCreateWebView(tab, autoLoadIfHibernated = false)
        if (bypassHttpsCheck) {
            httpBypassUrls.add(url)
        }
        applyAuthCompatibilityForUrl(wv, tab, url)
        currentHosts[tab.id] = host
        wv.loadUrl(url)
        return true
    }

    private fun trackOAuthOriginUrl(tabId: String, rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (!trimmed.startsWith("https://", ignoreCase = true)) return
        if (isGoogleSignInRejectedUrl(trimmed)) return
        val uri = try {
            trimmed.toUri()
        } catch (_: Exception) {
            return
        }
        val host = uri.host.orEmpty().lowercase()
        val path = uri.path.orEmpty().lowercase()
        if (isGoogleAuthHost(host)) {
            if (path.contains("/oauth2") ||
                path.contains("/signin") ||
                path.contains("/accountchooser") ||
                path.contains("/o/oauth2")
            ) {
                lastOAuthStartUrls[tabId] = trimmed
            }
        } else if (host.isNotBlank()) {
            lastNonGoogleUrls[tabId] = trimmed
        }
    }

    fun getBestFallbackAuthUrl(tabId: String, currentUrl: String): String {
        val cur = currentUrl.trim()
        if (cur.startsWith("https://", ignoreCase = true) && !isGoogleSignInRejectedUrl(cur)) {
            return cur
        }
        val savedOrigin = lastNonGoogleUrls[tabId]?.trim().orEmpty()
        if (savedOrigin.startsWith("https://", ignoreCase = true) && !isGoogleSignInRejectedUrl(savedOrigin)) {
            return savedOrigin
        }
        val savedOAuth = lastOAuthStartUrls[tabId]?.trim().orEmpty()
        if (savedOAuth.startsWith("https://", ignoreCase = true) && !isGoogleSignInRejectedUrl(savedOAuth)) {
            return savedOAuth
        }
        if (cur.startsWith("https://", ignoreCase = true)) {
            try {
                val uri = cur.toUri()
                val continueParam = uri.getQueryParameter("continue") ?: uri.getQueryParameter("redirect_uri")
                if (!continueParam.isNullOrBlank() &&
                    continueParam.startsWith("https://", ignoreCase = true) &&
                    !isGoogleSignInRejectedUrl(continueParam)
                ) {
                    return continueParam
                }
            } catch (_: Exception) {
            }
        }
        return "https://accounts.google.com/AccountChooser"
    }

    private fun applyAuthCompatibilityForUrl(wv: WebView, tab: BrowserTab, url: String): Boolean {
        trackOAuthOriginUrl(tab.id, url)
        val host = try {
            url.toUri().host.orEmpty().lowercase().removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
        val manualMode = tabUserAgents[tab.id] ?: if (tab.isDesktopMode) UserAgentMode.DESKTOP else UserAgentMode.DEFAULT
        val targetUa = when {
            // Keep authentic Chromium/Chrome UA aligned with Blink/V8 engine on Google Auth (never spoof Firefox)
            isGoogleAuthHost(host) -> if (tab.isDesktopMode || manualMode == UserAgentMode.DESKTOP) {
                DESKTOP_CHROME_UA
            } else {
                safeDefaultUserAgent()
            }
            else -> WebAppService.requiredUserAgentForUrl(url, tab.isDesktopMode)
                ?: resolveUserAgentString(manualMode)
                ?: safeDefaultUserAgent()
        }
        val uaChanged = wv.settings.userAgentString != targetUa
        if (uaChanged) {
            wv.settings.userAgentString = targetUa
        }
        // Enable 3rd-party cookies across all non-private tabs so Google Identity Services & OAuth work on every website
        if (!tab.isPrivate) {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
        }
        return uaChanged
    }

    private fun safeDefaultUserAgent(): String {
        val raw = try {
            WebSettings.getDefaultUserAgent(context)
        } catch (_: Throwable) {
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        }
        return sanitizeAndroidWebViewUa(raw)
    }

    fun retryGoogleAuthInCompatMode(tab: BrowserTab) {
        val wv = webViews[tab.id] ?: return
        wv.settings.userAgentString = if (tab.isDesktopMode) DESKTOP_CHROME_UA else safeDefaultUserAgent()
        if (!tab.isPrivate) {
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(wv, true)
            CookieManager.getInstance().flush()
        }
        val retryUrl = lastOAuthStartUrls[tab.id] ?: lastNonGoogleUrls[tab.id]
        when {
            !retryUrl.isNullOrBlank() && retryUrl.startsWith("https://", ignoreCase = true) -> {
                wv.loadUrl(retryUrl)
            }
            wv.canGoBack() -> wv.goBack()
            else -> wv.loadUrl("https://accounts.google.com/AccountChooser")
        }
    }

    fun loadOfflineHtml(tab: BrowserTab, baseUrl: String, html: String) {
        val wv = getOrCreateWebView(tab, autoLoadIfHibernated = false)
        currentHosts[tab.id] = baseUrl.toUri().host.orEmpty()
        wv.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
    }

    fun applyDesktopMode(tabId: String, desktop: Boolean) {
        setTabUserAgent(tabId, if (desktop) UserAgentMode.DESKTOP else UserAgentMode.DEFAULT)
    }

    fun setTabUserAgent(tabId: String, mode: UserAgentMode) {
        tabUserAgents[tabId] = mode
        val wv = webViews[tabId] ?: return
        wv.settings.userAgentString = resolveUserAgentString(mode) ?: safeDefaultUserAgent()
        wv.settings.useWideViewPort = true
        wv.settings.loadWithOverviewMode = true
        if (!wv.url.isNullOrBlank()) {
            wv.reload()
        }
    }

    private fun resolveUserAgentString(mode: UserAgentMode): String? = when (mode) {
        UserAgentMode.DEFAULT -> null
        UserAgentMode.DESKTOP -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        UserAgentMode.MOBILE -> "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        UserAgentMode.IPHONE -> "Mozilla/5.0 (iPhone; CPU iPhone OS 17_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.6 Mobile/15E148 Safari/604.1"
        UserAgentMode.FIREFOX -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:133.0) Gecko/20100101 Firefox/133.0"
    }

    fun setTabZoom(tabId: String, zoomPercent: Int) {
        val clamped = zoomPercent.coerceIn(50, 200)
        tabZoomLevels[tabId] = clamped
        webViews[tabId]?.settings?.textZoom = clamped
    }

    fun setTabMuted(tabId: String, muted: Boolean) {
        if (muted) mutedTabIds.add(tabId) else mutedTabIds.remove(tabId)
        webViews[tabId]?.let { applyTabMuteJs(it, muted) }
    }

    private fun applyTabMuteJs(webView: WebView, muted: Boolean) {
        val flag = if (muted) "true" else "false"
        val js = """
            (function() {
                window.__veloTabMuted = $flag;
                function syncMedia() {
                    var els = document.querySelectorAll('video, audio');
                    for (var i = 0; i < els.length; i++) {
                        try { els[i].muted = !!window.__veloTabMuted; } catch (e) {}
                    }
                }
                syncMedia();
                if (!window.__veloMuteObserver && window.MutationObserver && document.documentElement) {
                    window.__veloMuteObserver = new MutationObserver(function() {
                        if (window.__veloTabMuted) syncMedia();
                    });
                    window.__veloMuteObserver.observe(document.documentElement, { childList: true, subtree: true });
                }
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    private fun injectWebMediaCoordinatorJs(webView: WebView) {
        val js = """
            (function() {
                if (window.__veloMediaHooked) return;
                window.__veloMediaHooked = true;
                var lastNotify = 0;
                function notifyPlay(ev) {
                    var el = ev && ev.target;
                    if (!el) return;
                    var tag = (el.tagName || '').toUpperCase();
                    if (tag !== 'VIDEO' && tag !== 'AUDIO') return;
                    if (el.muted || el.volume === 0) return;
                    var now = Date.now();
                    if (now - lastNotify < 450) return;
                    lastNotify = now;
                    try {
                        if (window.$MEDIA_BRIDGE_NAME) {
                            window.$MEDIA_BRIDGE_NAME.onMediaPlaying();
                        }
                    } catch (e) {}
                }
                document.addEventListener('play', notifyPlay, true);
                document.addEventListener('playing', notifyPlay, true);
            })();
        """.trimIndent()
        webView.evaluateJavascript(js, null)
    }

    /**
     * Pauses all active HTML5 <video> and <audio> elements across live WebView tabs
     * so webpage media never clashes with Velo's Video Player, Music Player, Floating PiP, or TTS.
     */
    fun pauseAllWebMedia(exceptTabId: String? = null) {
        val pauseJs = """
            (function() {
                try {
                    var els = document.querySelectorAll('video, audio');
                    for (var i = 0; i < els.length; i++) {
                        try { if (!els[i].paused) els[i].pause(); } catch (e) {}
                    }
                    var frames = document.querySelectorAll('iframe');
                    for (var f = 0; f < frames.length; f++) {
                        try {
                            var doc = frames[f].contentDocument;
                            if (!doc) continue;
                            var sub = doc.querySelectorAll('video, audio');
                            for (var j = 0; j < sub.length; j++) {
                                try { if (!sub[j].paused) sub[j].pause(); } catch (e) {}
                            }
                        } catch (e) {}
                    }
                } catch (e) {}
            })();
        """.trimIndent()
        mainHandler.post {
            webViews.forEach { (tabId, wv) ->
                if (tabId != exceptTabId) {
                    try {
                        wv.evaluateJavascript(pauseJs, null)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
    }

    /**
     * Captures a visible viewport or full-page scrolled Bitmap of the active tab's WebView.
     * Must be invoked on Main thread (handled safely via callback).
     */
    fun captureWebViewScreenshot(
        tabId: String,
        fullPage: Boolean,
        onCaptured: (Bitmap?) -> Unit
    ) {
        val wv = webViews[tabId]
        if (wv == null || wv.width <= 0 || wv.height <= 0) {
            onCaptured(null)
            return
        }
        mainHandler.post {
            try {
                val width = wv.width.coerceAtLeast(360)
                if (!fullPage) {
                    val height = wv.height.coerceAtLeast(360)
                    val bmp = createBitmap(width, height)
                    val canvas = android.graphics.Canvas(bmp)
                    canvas.drawColor(android.graphics.Color.WHITE)
                    canvas.translate(-wv.scrollX.toFloat(), -wv.scrollY.toFloat())
                    wv.draw(canvas)
                    onCaptured(bmp)
                } else {
                    val density = wv.resources.displayMetrics.density
                    val rawContentHeight = (wv.contentHeight * density).toInt().coerceAtLeast(wv.height)
                    val cappedHeight = rawContentHeight.coerceIn(wv.height, 9600)
                    val scale = if (width > 1200) 1200f / width.toFloat() else 1f
                    val outW = (width * scale).toInt().coerceAtLeast(320)
                    val outH = (cappedHeight * scale).toInt().coerceAtLeast(320)
                    val bmp = createBitmap(outW, outH)
                    val canvas = android.graphics.Canvas(bmp)
                    canvas.drawColor(android.graphics.Color.WHITE)
                    val origScrollX = wv.scrollX
                    val origScrollY = wv.scrollY
                    canvas.withScale(x = scale, y = scale) {
                        wv.scrollTo(0, 0)
                        wv.draw(this)
                    }
                    wv.scrollTo(origScrollX, origScrollY)
                    onCaptured(bmp)
                }
            } catch (_: Throwable) {
                onCaptured(null)
            }
        }
    }

    fun clearSiteData(originUrl: String?, clearAll: Boolean, onDone: (String) -> Unit) {
        val cm = CookieManager.getInstance()
        if (clearAll || originUrl.isNullOrBlank()) {
            cm.removeAllCookies {
                cm.flush()
            }
            WebStorage.getInstance().deleteAllData()
            webViews.values.forEach { wv ->
                wv.clearCache(true)
                wv.clearFormData()
            }
            onDone("Cleared all cookies, site storage, and browser cache.")
        } else {
            val uri = try { originUrl.toUri() } catch (_: Exception) { null }
            val host = uri?.host.orEmpty()
            val scheme = uri?.scheme ?: "https"
            val origin = if (host.isNotBlank()) "$scheme://$host" else originUrl
            if (host.isNotBlank()) {
                val existing = cm.getCookie(origin).orEmpty()
                existing.split(";").forEach { pair ->
                    val name = pair.substringBefore("=").trim()
                    if (name.isNotBlank()) {
                        cm.setCookie(origin, "$name=; Max-Age=0; Path=/")
                        cm.setCookie(origin, "$name=; Expires=Thu, 01 Jan 1970 00:00:00 GMT; Path=/")
                    }
                }
                cm.flush()
                WebStorage.getInstance().deleteOrigin(origin)
            }
            webViews.values.forEach { wv ->
                if (wv.url?.toUri()?.host == host) {
                    wv.evaluateJavascript(
                        "(function(){try{localStorage.clear();sessionStorage.clear();}catch(e){}})();",
                        null
                    )
                    wv.clearCache(false)
                }
            }
            onDone("Cleared cookies & site storage for ${host.ifBlank { origin }}.")
        }
    }

    fun applyDarkPagesToAll(enabled: Boolean) {
        darkWebPagesEnabled = enabled
        webViews.values.forEach { wv ->
            applyDarkPageStyle(wv, enabled)
        }
    }

    private fun applyDarkPageStyle(webView: WebView, enabled: Boolean) {
        webView.evaluateJavascript(
            if (enabled) AdBlockerEngine.DARK_WEB_PAGE_ENABLE_JS else AdBlockerEngine.DARK_WEB_PAGE_DISABLE_JS,
            null
        )
    }

    // --- FIND IN PAGE ---

    fun findInPage(tabId: String, query: String, onResults: (activeMatch: Int, totalMatches: Int) -> Unit) {
        val wv = webViews[tabId] ?: return
        if (query.isBlank()) {
            wv.clearMatches()
            onResults(0, 0)
            return
        }
        wv.setFindListener { activeMatchOrdinal, numberOfMatches, _ ->
            val displayActive = if (numberOfMatches > 0) activeMatchOrdinal + 1 else 0
            onResults(displayActive, numberOfMatches)
        }
        wv.findAllAsync(query)
    }

    fun findNext(tabId: String, forward: Boolean) {
        webViews[tabId]?.findNext(forward)
    }

    fun clearFindMatches(tabId: String) {
        webViews[tabId]?.clearMatches()
    }

    // --- READER MODE DOM EXTRACTION ---

    fun extractReadableArticle(tabId: String, fallbackUrl: String, fallbackTitle: String, onExtracted: (ReaderArticle) -> Unit) {
        val wv = webViews[tabId]
        val host = fallbackUrl.toUri().host.orEmpty().removePrefix("www.")
        if (wv == null) {
            onExtracted(
                ReaderArticle(
                    title = fallbackTitle.ifBlank { host },
                    host = host,
                    url = fallbackUrl,
                    paragraphs = listOf("Open a web article first to use Reader Mode."),
                    readingMinutes = 1
                )
            )
            return
        }
        val js = """
            (function() {
                var title = document.title || '';
                var root = document.querySelector('article') || document.querySelector('main') || document.body;
                var nodes = root ? root.querySelectorAll('h1, h2, h3, p, li, blockquote') : [];
                var out = [];
                for (var i = 0; i < nodes.length && out.length < 180; i++) {
                    var t = (nodes[i].innerText || '').replace(/\s+/g, ' ').trim();
                    if (t.length >= 28) out.push(t);
                }
                if (out.length === 0 && document.body) {
                    var raw = (document.body.innerText || '').split(/\n+/).map(function(s){return s.trim();}).filter(function(s){return s.length >= 24;});
                    out = raw.slice(0, 120);
                }
                return JSON.stringify({ title: title, paragraphs: out });
            })();
        """.trimIndent()

        wv.evaluateJavascript(js) { rawResult ->
            try {
                val decoded = JSONTokenerUnwrap(rawResult)
                val obj = JSONObject(decoded)
                val title = obj.optString("title", "").ifBlank { fallbackTitle.ifBlank { host } }
                val arr: JSONArray = obj.optJSONArray("paragraphs") ?: JSONArray()
                val paras = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val p = arr.optString(i).trim()
                    if (p.isNotBlank()) paras.add(p)
                }
                val finalParas = if (paras.isEmpty()) {
                    listOf("No structured article paragraphs were detected on this page.")
                } else {
                    paras
                }
                val wordCount = finalParas.sumOf { it.split(Regex("\\s+")).size }
                val minutes = max(1, wordCount / 210)
                onExtracted(
                    ReaderArticle(
                        title = title,
                        host = host,
                        url = fallbackUrl,
                        paragraphs = finalParas,
                        readingMinutes = minutes
                    )
                )
            } catch (_: Exception) {
                onExtracted(
                    ReaderArticle(
                        title = fallbackTitle.ifBlank { host },
                        host = host,
                        url = fallbackUrl,
                        paragraphs = listOf("Unable to extract readable text from this page."),
                        readingMinutes = 1
                    )
                )
            }
        }
    }

    // --- WEB CLIPPER SELECTION EXTRACTION ---

    fun extractClipSnippet(tabId: String, onResult: (selectedOrSummary: String) -> Unit) {
        val wv = webViews[tabId]
        if (wv == null) {
            onResult("")
            return
        }
        val js = """
            (function() {
                var sel = window.getSelection ? window.getSelection().toString().trim() : '';
                if (sel && sel.length > 0) return sel.slice(0, 1200);
                var meta = document.querySelector('meta[name="description"]');
                if (meta && meta.content) return meta.content.trim().slice(0, 600);
                var p = document.querySelector('article p, main p, p');
                return p ? (p.innerText || '').trim().slice(0, 600) : '';
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { rawResult ->
            onResult(JSONTokenerUnwrap(rawResult))
        }
    }

    private fun JSONTokenerUnwrap(rawJsReturn: String?): String {
        if (rawJsReturn.isNullOrBlank() || rawJsReturn == "null") return ""
        return try {
            JSONObject("{\"v\":$rawJsReturn}").optString("v", "")
        } catch (_: Exception) {
            rawJsReturn.trim('"')
        }
    }

    private fun classifyResourceType(url: String): String {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".js") -> "SCRIPT"
            path.endsWith(".css") -> "STYLE"
            path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                path.endsWith(".webp") || path.endsWith(".gif") || path.endsWith(".svg") -> "IMAGE"
            path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") -> "FONT"
            path.contains("/api/") || path.endsWith(".json") -> "XHR"
            else -> "SUB"
        }
    }

    // --- PLAYABLE VIDEO DETECTOR & WEBVIEW ACCESSOR ---

    fun getWebView(tabId: String): WebView? = webViews[tabId]

    fun scanPageForVideos(tabId: String) {
        val wv = webViews[tabId] ?: return
        val fallbackTitle = wv.title.orEmpty()
        val js = """
            (function() {
                var results = [];
                var seen = {};
                function pushUrl(u, q, playing, isAudio, titleHint, mimeHint) {
                    if (!u || seen[u]) return;
                    if (u.indexOf('http://') !== 0 && u.indexOf('https://') !== 0) return;
                    seen[u] = true;
                    results.push({
                        url: u,
                        quality: q || (isAudio ? 'Audio' : 'Auto'),
                        playing: !!playing,
                        isAudio: !!isAudio,
                        title: (titleHint || '').trim().slice(0, 80),
                        mime: (mimeHint || '').trim()
                    });
                }
                function scanDoc(doc) {
                    if (!doc) return;
                    var videos = doc.querySelectorAll('video');
                    for (var i = 0; i < videos.length; i++) {
                        var v = videos[i];
                        var h = v.videoHeight || 0;
                        var q = h >= 2160 ? '4K' : (h >= 1440 ? '1440p' : (h >= 1080 ? '1080p' : (h >= 720 ? '720p' : (h >= 480 ? '480p' : (h > 0 ? (h + 'p') : 'Auto')))));
                        var playing = !v.paused && !v.ended && v.readyState > 1;
                        var tHint = v.getAttribute('title') || v.getAttribute('aria-label') || doc.title || '';
                        if (v.currentSrc) pushUrl(v.currentSrc, q, playing, false, tHint, '');
                        if (v.src) pushUrl(v.src, q, playing, false, tHint, '');
                        var sources = v.querySelectorAll('source');
                        for (var j = 0; j < sources.length; j++) {
                            var s = sources[j];
                            var label = s.getAttribute('label') || s.getAttribute('size') || q;
                            if (s.src) pushUrl(s.src, label, playing, false, tHint, s.type || '');
                        }
                    }
                    var audios = doc.querySelectorAll('audio');
                    for (var aIdx = 0; aIdx < audios.length; aIdx++) {
                        var a = audios[aIdx];
                        var aPlaying = !a.paused && !a.ended && a.readyState > 1;
                        var aHint = a.getAttribute('title') || a.getAttribute('aria-label') || doc.title || 'Page Audio';
                        if (a.currentSrc) pushUrl(a.currentSrc, 'Audio', aPlaying, true, aHint, '');
                        if (a.src) pushUrl(a.src, 'Audio', aPlaying, true, aHint, '');
                        var aSources = a.querySelectorAll('source');
                        for (var aj = 0; aj < aSources.length; aj++) {
                            var asrc = aSources[aj];
                            if (asrc.src) pushUrl(asrc.src, 'Audio', aPlaying, true, aHint, asrc.type || '');
                        }
                    }
                    var links = doc.querySelectorAll('a[href]');
                    for (var l = 0; l < links.length && results.length < 25; l++) {
                        var href = links[l].href || '';
                        var lowH = href.toLowerCase().split('?')[0].split('#')[0];
                        if (/\.(mp4|m4v|m4p|mov|qt|mkv|webm|avi|wmv|asf|mpg|mpeg|m2v|mts|m2ts|ts|vob|mxf|flv|f4v|swf|3gp|3g2|ogv|rm|amv|yuv|m3u8|mpd)$/.test(lowH)) {
                            pushUrl(href, 'HD', false, false, links[l].textContent || doc.title || '', '');
                        } else if (/\.(mp3|m4a|aac|wav|ogg|flac|opus)$/.test(lowH)) {
                            pushUrl(href, 'Audio', false, true, links[l].textContent || doc.title || '', '');
                        }
                    }
                    var metas = doc.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"]');
                    for (var m = 0; m < metas.length; m++) {
                        var c = metas[m].getAttribute('content');
                        if (c) pushUrl(c, 'HD', false, false, doc.title || '', '');
                    }
                }
                scanDoc(document);
                try {
                    var frames = document.querySelectorAll('iframe');
                    for (var f = 0; f < frames.length; f++) {
                        try { scanDoc(frames[f].contentDocument); } catch (e) {}
                    }
                } catch (e) {}
                try {
                    if (window.performance && performance.getEntriesByType) {
                        var entries = performance.getEntriesByType('resource') || [];
                        for (var k = 0; k < entries.length; k++) {
                            var name = (entries[k] && entries[k].name) ? String(entries[k].name) : '';
                            var low = name.toLowerCase().split('?')[0];
                            if (/\.(mp4|m4v|m4p|mov|qt|mkv|webm|avi|wmv|asf|mpg|mpeg|m2v|mts|m2ts|ts|vob|mxf|flv|f4v|swf|3gp|3g2|ogv|rm|amv|yuv|m3u8|mpd)$/.test(low) || name.toLowerCase().indexOf('mime=video') !== -1) {
                                pushUrl(name, 'Stream', true, false, document.title || '', '');
                            } else if (/\.(mp3|m4a|aac|ogg|wav|flac|opus)$/.test(low) || name.toLowerCase().indexOf('mime=audio') !== -1) {
                                pushUrl(name, 'Audio', true, true, document.title || '', '');
                            }
                        }
                    }
                } catch (e) {}
                return JSON.stringify({ title: document.title || '', items: results.slice(0, 25) });
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { rawResult ->
            try {
                val decoded = JSONTokenerUnwrap(rawResult)
                if (decoded.isBlank()) return@evaluateJavascript
                val obj = JSONObject(decoded)
                val pageTitle = obj.optString("title", "").ifBlank { fallbackTitle }
                val arr = obj.optJSONArray("items") ?: return@evaluateJavascript
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val mediaUrl = item.optString("url", "")
                    if ((mediaUrl.startsWith("http://") || mediaUrl.startsWith("https://")) &&
                        !com.example.media.VideoDownloadEngine.isRestrictedVideoHost(mediaUrl)
                    ) {
                        val isAudio = item.optBoolean("isAudio", false)
                        val quality = item.optString("quality", if (isAudio) "Audio" else "Auto").ifBlank { if (isAudio) "Audio" else "Auto" }
                        val playing = item.optBoolean("playing", false)
                        val mimeHint = item.optString("mime", "")
                        val (fmt, inferredMime, ext) = com.example.media.VideoDownloadEngine.inferFormatAndMime(mediaUrl, mimeHint)
                        val itemTitle = item.optString("title", "").ifBlank { pageTitle }.ifBlank {
                            com.example.media.VideoDownloadEngine.deriveTitleFromUrl(mediaUrl)
                        }
                        val derivedFileName = "${itemTitle.take(48)}.$ext"
                        callbacks.onVideoDetected(
                            tabId,
                            DetectedVideoMedia(
                                url = mediaUrl,
                                title = itemTitle,
                                formatLabel = fmt,
                                qualityLabel = quality,
                                fileName = derivedFileName,
                                mimeType = inferredMime,
                                isAudio = isAudio || inferredMime.startsWith("audio/"),
                                isPlaying = playing
                            )
                        )
                    }
                }
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Checks if an HTML5 <video> is actively playing in the specified tab and pauses it while returning
     * its stream URL, title, and current timestamp so Velo can seamlessly pop it into floating PiP.
     */
    fun capturePlayingWebVideoForPip(
        tabId: String,
        onResult: (url: String?, title: String, positionMs: Int) -> Unit
    ) {
        val wv = webViews[tabId]
        if (wv == null) {
            onResult(null, "", 0)
            return
        }
        val js = """
            (function() {
                var vids = document.querySelectorAll('video');
                for (var i = 0; i < vids.length; i++) {
                    var v = vids[i];
                    if (!v.paused && !v.ended && v.readyState >= 2) {
                        var src = v.currentSrc || v.src || '';
                        if (src && (src.indexOf('http://') === 0 || src.indexOf('https://') === 0)) {
                            var pos = Math.floor((v.currentTime || 0) * 1000);
                            try { v.pause(); } catch (e) {}
                            return JSON.stringify({ url: src, title: document.title || 'Web Video', positionMs: pos });
                        }
                    }
                }
                return JSON.stringify({ url: '', title: '', positionMs: 0 });
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { raw ->
            try {
                val obj = JSONObject(JSONTokenerUnwrap(raw))
                val url = obj.optString("url", "").takeIf { it.isNotBlank() }
                val title = obj.optString("title", "Web Video")
                val pos = obj.optInt("positionMs", 0).coerceAtLeast(0)
                onResult(url, title, pos)
            } catch (_: Exception) {
                onResult(null, "", 0)
            }
        }
    }

    fun scanPageForImages(tabId: String) {
        val wv = webViews[tabId] ?: return
        val fallbackTitle = wv.title.orEmpty()
        val js = """
            (function() {
                var results = [];
                var seen = {};
                function resolveUrl(u) {
                    if (!u) return '';
                    u = u.trim();
                    if (u.indexOf('data:image/') === 0) return u;
                    try { return new URL(u, document.baseURI).href; } catch (e) { return u; }
                }
                function bestFromSrcset(srcset) {
                    if (!srcset) return '';
                    var parts = srcset.split(',');
                    var bestUrl = '';
                    var bestScore = -1;
                    for (var i = 0; i < parts.length; i++) {
                        var seg = parts[i].trim().split(/\s+/);
                        if (!seg[0]) continue;
                        var score = 1;
                        if (seg[1]) {
                            var num = parseFloat(seg[1]);
                            if (!isNaN(num)) score = seg[1].indexOf('x') !== -1 ? num * 1000 : num;
                        }
                        if (score >= bestScore) {
                            bestScore = score;
                            bestUrl = seg[0];
                        }
                    }
                    return bestUrl;
                }
                function pushImg(rawUrl, alt, w, h) {
                    var abs = resolveUrl(rawUrl);
                    if (!abs || seen[abs]) return;
                    if (abs.indexOf('http://') !== 0 && abs.indexOf('https://') !== 0 && abs.indexOf('data:image/') !== 0) return;
                    if (abs.indexOf('data:image/') === 0 && abs.length < 400) return;
                    seen[abs] = true;
                    results.push({ url: abs, alt: (alt || '').trim().slice(0, 60), w: w || 0, h: h || 0 });
                }
                var ogImg = document.querySelector('meta[property="og:image"], meta[name="twitter:image"]');
                if (ogImg && ogImg.content) pushImg(ogImg.content, document.title || 'Featured Image', 0, 0);

                var imgs = document.querySelectorAll('img');
                for (var i = 0; i < imgs.length && results.length < 40; i++) {
                    var img = imgs[i];
                    var w = img.naturalWidth || img.width || 0;
                    var h = img.naturalHeight || img.height || 0;
                    if ((w > 0 && w < 48) || (h > 0 && h < 48)) continue;
                    var fullCandidate = img.getAttribute('data-original') ||
                        img.getAttribute('data-full-url') ||
                        img.getAttribute('data-large-file') ||
                        img.getAttribute('data-hires') ||
                        bestFromSrcset(img.getAttribute('srcset')) ||
                        img.getAttribute('data-src') ||
                        img.currentSrc ||
                        img.src;
                    var parentLink = img.closest ? img.closest('a[href]') : null;
                    if (parentLink && parentLink.href) {
                        var hrefLow = parentLink.href.toLowerCase().split('?')[0];
                        if (hrefLow.endsWith('.jpg') || hrefLow.endsWith('.jpeg') || hrefLow.endsWith('.png') || hrefLow.endsWith('.webp')) {
                            fullCandidate = parentLink.href;
                        }
                    }
                    pushImg(fullCandidate, img.alt || img.title || '', w, h);
                }

                var sources = document.querySelectorAll('picture source[srcset]');
                for (var s = 0; s < sources.length && results.length < 45; s++) {
                    var best = bestFromSrcset(sources[s].getAttribute('srcset'));
                    if (best) pushImg(best, document.title || 'Web Image', 0, 0);
                }

                return JSON.stringify({ title: document.title || '', items: results.slice(0, 40) });
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { rawResult ->
            try {
                val decoded = JSONTokenerUnwrap(rawResult)
                if (decoded.isBlank()) return@evaluateJavascript
                val obj = JSONObject(decoded)
                val pageTitle = obj.optString("title", "").ifBlank { fallbackTitle }
                val arr = obj.optJSONArray("items") ?: return@evaluateJavascript
                val detected = mutableListOf<DetectedImageMedia>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val imgUrl = item.optString("url", "")
                    if (imgUrl.isBlank()) continue
                    val alt = item.optString("alt", "").ifBlank {
                        if (imgUrl.startsWith("data:")) "Inline Image ${i + 1}"
                        else imgUrl.toUri().lastPathSegment?.substringBeforeLast('.')?.take(36)
                            ?.ifBlank { pageTitle.ifBlank { "Image ${i + 1}" } }
                            ?: "Image ${i + 1}"
                    }
                    val w = item.optInt("w", 0)
                    val h = item.optInt("h", 0)
                    val fmt = detectImageFormatLabel(imgUrl)
                    detected.add(
                        DetectedImageMedia(
                            url = imgUrl,
                            title = alt,
                            width = w,
                            height = h,
                            formatLabel = fmt
                        )
                    )
                }
                callbacks.onImagesDetected(tabId, detected)
            } catch (_: Exception) {
            }
        }
    }

    private fun detectImageFormatLabel(url: String): String {
        val low = url.substringBefore('?').lowercase()
        return when {
            low.endsWith(".png") || low.startsWith("data:image/png") -> "PNG"
            low.endsWith(".webp") || low.startsWith("data:image/webp") -> "WEBP"
            low.endsWith(".gif") || low.startsWith("data:image/gif") -> "GIF"
            low.endsWith(".svg") || low.startsWith("data:image/svg") -> "SVG"
            low.endsWith(".jpg") || low.endsWith(".jpeg") || low.startsWith("data:image/jpeg") -> "JPG"
            else -> "IMG"
        }
    }

    private fun detectVideoFromRequestUrl(url: String, pageTitle: String): DetectedVideoMedia? {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return null
        }
        if (com.example.media.VideoDownloadEngine.isRestrictedVideoHost(url)) {
            return null
        }
        val lower = url.lowercase()
        val path = lower.substringBefore('?').substringBefore('#')
        val isVideo = com.example.media.VideoFormatRegistry.isVideoSource(url)
        val isAudio = !isVideo && (
            path.endsWith(".mp3") ||
                path.endsWith(".m4a") ||
                path.endsWith(".aac") ||
                path.endsWith(".ogg") ||
                path.endsWith(".wav") ||
                path.endsWith(".flac") ||
                path.endsWith(".opus") ||
                lower.contains("mime=audio")
            )
        if (!isVideo && !isAudio) return null
        val (fmt, mime, ext) = com.example.media.VideoDownloadEngine.inferFormatAndMime(url, "")
        val quality = when {
            isAudio -> fmt
            lower.contains("2160") || lower.contains("4k") -> "4K"
            lower.contains("1440") -> "1440p"
            lower.contains("1080") -> "1080p"
            lower.contains("720") -> "720p"
            lower.contains("480") -> "480p"
            lower.contains("360") -> "360p"
            else -> "HD"
        }
        val cleanTitle = pageTitle.ifBlank { com.example.media.VideoDownloadEngine.deriveTitleFromUrl(url) }
        return DetectedVideoMedia(
            url = url,
            title = cleanTitle,
            formatLabel = fmt,
            qualityLabel = quality,
            fileName = "${cleanTitle.take(48)}.$ext",
            mimeType = mime,
            isAudio = isAudio,
            isPlaying = true
        )
    }

    private fun detectFormatLabel(url: String): String {
        return com.example.media.VideoDownloadEngine.inferFormatAndMime(url, "").first
    }

    fun goBack(tabId: String): Boolean {
        val wv = webViews[tabId] ?: return false
        return if (wv.canGoBack()) {
            wv.goBack()
            true
        } else {
            false
        }
    }

    fun goForward(tabId: String) {
        val wv = webViews[tabId] ?: return
        if (wv.canGoForward()) wv.goForward()
    }

    fun reload(tabId: String) {
        webViews[tabId]?.reload()
    }

    fun stopLoading(tabId: String) {
        webViews[tabId]?.stopLoading()
    }

    fun autofillCredentials(tabId: String, username: String, password: String) {
        val wv = webViews[tabId] ?: return
        val safeUser = JSONObject.quote(username)
        val safePass = JSONObject.quote(password)
        val js = """
            (function() {
                var u = $safeUser;
                var p = $safePass;
                var passInputs = document.querySelectorAll('input[type="password"]');
                var userInputs = document.querySelectorAll('input[type="email"], input[type="text"], input[name*="user"], input[name*="login"], input[name*="email"]');
                function setNativeValue(el, val) {
                    if (!el) return;
                    el.focus();
                    el.value = val;
                    el.dispatchEvent(new Event('input', { bubbles: true }));
                    el.dispatchEvent(new Event('change', { bubbles: true }));
                }
                if (userInputs.length > 0) setNativeValue(userInputs[0], u);
                if (passInputs.length > 0) setNativeValue(passInputs[0], p);
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
    }

    // --- GEMINI AI INLINE WEBPAGE TRANSLATION DOM BRIDGE ---

    fun extractTranslatableSegments(tabId: String, onResult: (segmentsJson: String) -> Unit) {
        val wv = webViews[tabId]
        if (wv == null) {
            onResult("[]")
            return
        }
        val js = """
            (function() {
                try {
                    if (window.__veloTrNodes && window.__veloTrOrig) {
                        for (var r = 0; r < window.__veloTrNodes.length; r++) {
                            var prevNode = window.__veloTrNodes[r];
                            if (prevNode && prevNode.isConnected && typeof window.__veloTrOrig[r] === 'string') {
                                prevNode.nodeValue = window.__veloTrOrig[r];
                            }
                        }
                    }
                    var skipTags = {
                        SCRIPT: 1, STYLE: 1, NOSCRIPT: 1, CODE: 1, PRE: 1,
                        TEXTAREA: 1, INPUT: 1, SELECT: 1, OPTION: 1, SVG: 1,
                        CANVAS: 1, IFRAME: 1, KBD: 1, SAMP: 1, VAR: 1
                    };
                    var nodes = [];
                    var orig = [];
                    var lead = [];
                    var trail = [];
                    var payload = [];
                    var root = document.body || document.documentElement;
                    if (!root) return '[]';
                    var walker = document.createTreeWalker(root, NodeFilter.SHOW_TEXT, null);
                    var n;
                    while ((n = walker.nextNode()) && payload.length < 120) {
                        var parent = n.parentElement;
                        if (!parent) continue;
                        if (skipTags[parent.tagName]) continue;
                        if (parent.closest && parent.closest('[translate="no"], .notranslate, code, pre, svg')) continue;
                        var raw = n.nodeValue || '';
                        var trimmed = raw.replace(/\s+/g, ' ').trim();
                        if (trimmed.length < 2 || trimmed.length > 600) continue;
                        if (/^[\d\s.,:%+\-\/${'$'}€£¥•·|()\[\]{}]+$/.test(trimmed)) continue;
                        try {
                            var style = window.getComputedStyle(parent);
                            if (style && (style.display === 'none' || style.visibility === 'hidden')) continue;
                        } catch (e) {}
                        var mLead = raw.match(/^\s*/);
                        var mTrail = raw.match(/\s*$/);
                        var idx = nodes.length;
                        nodes.push(n);
                        orig.push(raw);
                        lead.push(mLead ? mLead[0] : '');
                        trail.push(mTrail ? mTrail[0] : '');
                        payload.push({ id: idx, text: trimmed });
                    }
                    window.__veloTrNodes = nodes;
                    window.__veloTrOrig = orig;
                    window.__veloTrLead = lead;
                    window.__veloTrTrail = trail;
                    window.__veloTrTrans = {};
                    return JSON.stringify(payload);
                } catch (err) {
                    return '[]';
                }
            })();
        """.trimIndent()
        wv.evaluateJavascript(js) { raw ->
            val unwrapped = JSONTokenerUnwrap(raw)
            onResult(if (unwrapped.startsWith("[")) unwrapped else "[]")
        }
    }

    fun applyTranslatedSegments(tabId: String, translationsJson: String) {
        val wv = webViews[tabId] ?: return
        val quoted = JSONObject.quote(translationsJson)
        val js = """
            (function() {
                try {
                    var map = JSON.parse($quoted);
                    var nodes = window.__veloTrNodes || [];
                    var lead = window.__veloTrLead || [];
                    var trail = window.__veloTrTrail || [];
                    window.__veloTrTrans = window.__veloTrTrans || {};
                    Object.keys(map).forEach(function(k) {
                        var idx = parseInt(k, 10);
                        var translated = map[k];
                        if (!isNaN(idx) && nodes[idx] && typeof translated === 'string' && translated.length > 0) {
                            var full = (lead[idx] || '') + translated + (trail[idx] || '');
                            window.__veloTrTrans[idx] = full;
                            if (nodes[idx].isConnected) {
                                nodes[idx].nodeValue = full;
                            }
                        }
                    });
                } catch (e) {}
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
    }

    fun setInlineTranslationDisplay(tabId: String, showTranslated: Boolean) {
        val wv = webViews[tabId] ?: return
        val flag = if (showTranslated) "true" else "false"
        val js = """
            (function() {
                try {
                    var nodes = window.__veloTrNodes || [];
                    var orig = window.__veloTrOrig || [];
                    var trans = window.__veloTrTrans || {};
                    var showTr = $flag;
                    for (var i = 0; i < nodes.length; i++) {
                        var node = nodes[i];
                        if (!node || !node.isConnected) continue;
                        if (showTr && typeof trans[i] === 'string') {
                            node.nodeValue = trans[i];
                        } else if (!showTr && typeof orig[i] === 'string') {
                            node.nodeValue = orig[i];
                        }
                    }
                } catch (e) {}
            })();
        """.trimIndent()
        wv.evaluateJavascript(js, null)
    }

    fun destroyTab(tabId: String, wasPrivate: Boolean) {
        webViews.remove(tabId)?.let { wv ->
            (wv.parent as? ViewGroup)?.removeView(wv)
            if (wasPrivate) {
                wv.clearCache(true)
                wv.clearHistory()
                wv.clearFormData()
            }
            wv.destroy()
        }
        currentHosts.remove(tabId)
        lastActiveAt.remove(tabId)
        mutedTabIds.remove(tabId)
        tabZoomLevels.remove(tabId)
        tabUserAgents.remove(tabId)
        lastNonGoogleUrls.remove(tabId)
        lastOAuthStartUrls.remove(tabId)
    }

    fun wipePrivateSessionData(privateTabIds: List<String>) {
        privateTabIds.forEach { destroyTab(it, wasPrivate = true) }
        CookieManager.getInstance().removeSessionCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
    }

    fun destroyAll() {
        mainHandler.removeCallbacks(flushTelemetryRunnable)
        pendingLogs.clear()
        pendingBlockedEvents.clear()
        pendingVideoEvents.clear()
        val keys = webViews.keys.toList()
        keys.forEach { destroyTab(it, wasPrivate = false) }
        currentHosts.clear()
        lastActiveAt.clear()
        httpBypassUrls.clear()
        lastNonGoogleUrls.clear()
        lastOAuthStartUrls.clear()
    }

    @Keep
    private class VeloBlobDownloadBridge(
        private val onReady: (fileName: String, mimeType: String, base64Data: String) -> Unit
    ) {
        @JavascriptInterface
        fun onBlobReady(fileName: String?, mimeType: String?, dataUrl: String?) {
            val payload = dataUrl?.trim().orEmpty()
            if (payload.isBlank() || payload.length > MAX_BRIDGE_CHARS) return
            onReady(
                fileName?.trim().orEmpty().ifBlank { "velo_download" },
                mimeType?.trim().orEmpty().ifBlank { "application/octet-stream" },
                payload
            )
        }
    }

    @Keep
    private class VeloMediaPlaybackBridge(
        private val onPlaying: () -> Unit
    ) {
        @JavascriptInterface
        fun onMediaPlaying() {
            onPlaying()
        }
    }

    companion object {
        private const val BLOB_BRIDGE_NAME = "VeloBlobBridge"
        private const val MEDIA_BRIDGE_NAME = "VeloMediaBridge"
        private const val MAX_BRIDGE_CHARS = 40 * 1024 * 1024
        private const val MAX_LIVE_WEBVIEWS = 6
        private const val TELEMETRY_BATCH_MS = 60L
        private const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun sanitizeAndroidWebViewUa(rawUa: String?): String {
            val base = rawUa.orEmpty().trim()
            if (base.isBlank()) {
                return "Mozilla/5.0 (Linux; Android 14; Pixel 8 Pro) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
            }
            return base
                .replace("; wv)", ")")
                .replace(Regex("""\bVersion/\d+(\.\d+)*\s*"""), "")
                .replace(Regex("""\s{2,}"""), " ")
                .trim()
        }

        fun isGoogleAuthHost(rawHost: String): Boolean {
            val host = rawHost.trim().lowercase().removePrefix("www.")
            if (host.isBlank()) return false
            return host == "accounts.google.com" ||
                host.startsWith("accounts.google.") ||
                host == "accounts.youtube.com" ||
                host == "oauth2.googleapis.com" ||
                host == "myaccount.google.com" ||
                host == "gsi.google.com" ||
                host == "apis.google.com" ||
                host == "identitytoolkit.googleapis.com" ||
                host == "securetoken.googleapis.com"
        }

        fun isOAuthCookieFlowHost(rawHost: String): Boolean {
            val host = rawHost.trim().lowercase().removePrefix("www.")
            if (host.isBlank()) return false
            return isGoogleAuthHost(host) ||
                host == "google.com" ||
                host.endsWith(".google.com") ||
                host == "gstatic.com" ||
                host.endsWith(".gstatic.com") ||
                host == "googleusercontent.com" ||
                host.endsWith(".googleusercontent.com") ||
                host == "googleapis.com" ||
                host.endsWith(".googleapis.com") ||
                host == "recaptcha.net" ||
                host.endsWith(".recaptcha.net") ||
                host == "hcaptcha.com" ||
                host.endsWith(".hcaptcha.com") ||
                host == "challenges.cloudflare.com" ||
                host == "turnstile.cloudflare.com" ||
                host == "login.microsoftonline.com" ||
                host == "appleid.apple.com"
        }

        fun isGoogleSignInRejectedUrl(rawUrl: String?): Boolean {
            val url = rawUrl.orEmpty().trim()
            if (!url.startsWith("https://", ignoreCase = true)) return false
            return try {
                val uri = url.toUri()
                val host = uri.host.orEmpty().lowercase()
                val path = uri.path.orEmpty().lowercase()
                val query = uri.query.orEmpty().lowercase()
                isGoogleAuthHost(host) && (
                    path.contains("/signin/rejected") ||
                        path.contains("/rejected") ||
                        path.contains("/disabled") ||
                        path.contains("disallowed_useragent") ||
                        query.contains("disallowed_useragent") ||
                        query.contains("error=disallowed_useragent")
                    )
            } catch (_: Exception) {
                false
            }
        }

        private val DIRECT_DOWNLOAD_EXTENSIONS = mapOf(
            ".pdf" to "application/pdf",
            ".zip" to "application/zip",
            ".rar" to "application/vnd.rar",
            ".7z" to "application/x-7z-compressed",
            ".tar" to "application/x-tar",
            ".gz" to "application/gzip",
            ".apk" to "application/vnd.android.package-archive",
            ".docx" to "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            ".doc" to "application/msword",
            ".xlsx" to "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            ".xls" to "application/vnd.ms-excel",
            ".pptx" to "application/vnd.openxmlformats-officedocument.presentationml.presentation",
            ".ppt" to "application/vnd.ms-powerpoint",
            ".epub" to "application/epub+zip",
            ".mp3" to "audio/mpeg",
            ".m4a" to "audio/mp4",
            ".wav" to "audio/wav",
            ".flac" to "audio/flac",
            ".ogg" to "audio/ogg",
            ".aac" to "audio/aac",
            ".csv" to "text/csv"
        )
    }
}
