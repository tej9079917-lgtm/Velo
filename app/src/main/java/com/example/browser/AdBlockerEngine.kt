package com.example.browser

import android.webkit.WebResourceResponse
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap

data class BlockDecision(
    val blocked: Boolean,
    val reason: String
)

/**
 * High-speed, low-allocation integrated Ad & Tracker Blocker for WebView.
 * Uses zero-allocation URL host parsing, pre-allocated BlockDecision singletons,
 * case-insensitive substring matching, and a bounded concurrent decision cache.
 */
object AdBlockerEngine {

    private const val MAX_CACHE_ENTRIES = 2048

    private val EMPTY_BYTES = ByteArray(0)

    private val DECISION_SHIELD_OFF = BlockDecision(false, "Shield off")
    private val DECISION_ALLOWLISTED = BlockDecision(false, "Site allowlisted")
    private val DECISION_NO_HOST = BlockDecision(false, "No host")
    private val DECISION_CUSTOM_RULE = BlockDecision(true, "Custom rule")
    private val DECISION_AD_SCRIPT_PATH = BlockDecision(true, "Ad script path")
    private val DECISION_FIRST_PARTY = BlockDecision(false, "First-party")
    private val DECISION_TRACKER_DOMAIN = BlockDecision(true, "Tracker domain")
    private val DECISION_TELEMETRY_HOST = BlockDecision(true, "Telemetry host")
    private val DECISION_TRACKING_PIXEL = BlockDecision(true, "Tracking pixel")
    private val DECISION_ALLOWED = BlockDecision(false, "Allowed")

    private val allowlistedHosts = ConcurrentHashMap.newKeySet<String>()
    private val customBlockedHosts = ConcurrentHashMap.newKeySet<String>()
    private val hostDecisionCache = ConcurrentHashMap<String, BlockDecision>(256)

    private val blockedDomainSuffixes: Set<String> = hashSetOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "googletagservices.com",
        "adservice.google.com",
        "pagead2.googlesyndication.com",
        "adnxs.com",
        "adsrvr.org",
        "advertising.com",
        "amazon-adsystem.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "criteo.net",
        "pubmatic.com",
        "rubiconproject.com",
        "openx.net",
        "casalemedia.com",
        "indexww.com",
        "scorecardresearch.com",
        "quantserve.com",
        "moatads.com",
        "doubleverify.com",
        "adsafeprotected.com",
        "smartadserver.com",
        "yieldmo.com",
        "sharethrough.com",
        "spotxchange.com",
        "teads.tv",
        "mgid.com",
        "revcontent.com",
        "zergnet.com",
        "bidswitch.net",
        "bluekai.com",
        "krxd.net",
        "exelator.com",
        "demdex.net",
        "omtrdc.net",
        "2o7.net",
        "hotjar.com",
        "fullstory.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "branch.io",
        "appsflyer.com",
        "adjust.com",
        "chartbeat.com",
        "chartbeat.net",
        "newrelic.com",
        "nr-data.net",
        "bugsnag.com",
        "clarity.ms",
        "bat.bing.com",
        "ads.twitter.com",
        "ads-twitter.com",
        "analytics.twitter.com",
        "ads.linkedin.com",
        "px.ads.linkedin.com",
        "snap.licdn.com",
        "connect.facebook.net",
        "an.facebook.com",
        "pixel.facebook.com",
        "ads.tiktok.com",
        "analytics.tiktok.com",
        "ads.reddit.com",
        "events.redditmedia.com",
        "ads.yahoo.com",
        "analytics.yahoo.com",
        "gemini.yahoo.com",
        "popads.net",
        "popcash.net",
        "propellerads.com",
        "adsterra.com",
        "adcolony.com",
        "unityads.unity3d.com",
        "applovin.com",
        "vungle.com",
        "inmobi.com",
        "mopub.com",
        "flurry.com",
        "tapjoy.com",
        "medialytics.com",
        "mediavine.com",
        "adthrive.com",
        "ezoic.net",
        "buysellads.com",
        "carbonads.net",
        "srv.carbonads.net",
        "adroll.com",
        "perfectaudience.com",
        "mathtag.com",
        "rlcdn.com",
        "crwdcntrl.net",
        "eyeota.net",
        "tapad.com",
        "liveramp.com",
        "id5-sync.com"
    )

    private val blockedHostPrefixes: Array<String> = arrayOf(
        "ads.",
        "ad.",
        "adserver.",
        "adservice.",
        "analytics.",
        "tracker.",
        "tracking.",
        "telemetry.",
        "metrics.",
        "pixel.",
        "beacon.",
        "banners."
    )

    private val blockedPathPatterns: Array<String> = arrayOf(
        "/pagead/",
        "/ads/js/",
        "/adservice/",
        "/gpt/pubads",
        "/adsbygoogle",
        "/tr/?id=",
        "/collect?v=",
        "/beacon.js",
        "/prebid"
    )

    fun setCustomBlockedHosts(hosts: Set<String>) {
        customBlockedHosts.clear()
        hosts.forEach { h ->
            val n = normalizeHost(h)
            if (n.isNotBlank()) customBlockedHosts.add(n)
        }
        hostDecisionCache.clear()
    }

    fun isCustomBlockedHost(host: String): Boolean {
        val n = normalizeHost(host)
        return n.isNotBlank() && customBlockedHosts.contains(n)
    }

    fun toggleSiteAllowlist(host: String): Boolean {
        val normalized = normalizeHost(host)
        if (normalized.isBlank()) return false
        val added = if (allowlistedHosts.contains(normalized)) {
            allowlistedHosts.remove(normalized)
            false
        } else {
            allowlistedHosts.add(normalized)
            true
        }
        hostDecisionCache.clear()
        return added
    }

    fun isSiteAllowlisted(host: String): Boolean {
        val normalized = normalizeHost(host)
        return normalized.isNotBlank() && allowlistedHosts.contains(normalized)
    }

    fun shouldBlock(requestUrl: String, pageHost: String, adBlockEnabled: Boolean): Boolean {
        return evaluateRequest(requestUrl, pageHost, adBlockEnabled).blocked
    }

    fun evaluateRequest(requestUrl: String, pageHost: String, adBlockEnabled: Boolean): BlockDecision {
        if (!adBlockEnabled) return DECISION_SHIELD_OFF
        val normalizedPageHost = normalizeHost(pageHost)
        if (normalizedPageHost.isNotEmpty() && allowlistedHosts.contains(normalizedPageHost)) {
            return DECISION_ALLOWLISTED
        }

        val reqHost = extractHostFast(requestUrl)
        if (reqHost.isEmpty()) return DECISION_NO_HOST

        val isFirstParty = reqHost == normalizedPageHost
        val cacheKey = if (isFirstParty) "1|$reqHost" else "3|$reqHost"
        val hostLevelDecision = hostDecisionCache[cacheKey] ?: run {
            val computed = when {
                customBlockedHosts.isNotEmpty() && matchesHostSet(reqHost, customBlockedHosts) -> DECISION_CUSTOM_RULE
                !isFirstParty && matchesHostSet(reqHost, blockedDomainSuffixes) -> DECISION_TRACKER_DOMAIN
                !isFirstParty && matchesBlockedPrefix(reqHost) -> DECISION_TELEMETRY_HOST
                else -> if (isFirstParty) DECISION_FIRST_PARTY else DECISION_ALLOWED
            }
            if (hostDecisionCache.size >= MAX_CACHE_ENTRIES) {
                hostDecisionCache.clear()
            }
            hostDecisionCache[cacheKey] = computed
            computed
        }

        if (hostLevelDecision.blocked) {
            return hostLevelDecision
        }

        // Fast path-pattern scan without allocating a lowercased copy of the entire URL
        val schemeEnd = requestUrl.indexOf("://")
        val pathStart = if (schemeEnd >= 0) {
            requestUrl.indexOf('/', startIndex = schemeEnd + 3)
        } else {
            requestUrl.indexOf('/')
        }
        if (pathStart >= 0 && containsBlockedPathPattern(requestUrl, pathStart)) {
            return if (isFirstParty) DECISION_AD_SCRIPT_PATH else DECISION_TRACKING_PIXEL
        }

        return hostLevelDecision
    }

    fun createEmptyBlockedResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            ByteArrayInputStream(EMPTY_BYTES)
        )
    }

    const val COSMETIC_AD_CLEANUP_JS: String = """
        (function() {
            if (document.getElementById('velo-adblock-style')) return;
            var style = document.createElement('style');
            style.id = 'velo-adblock-style';
            style.textContent = [
                'ins.adsbygoogle',
                '[id^="google_ads_iframe"]',
                '[id*="div-gpt-ad"]',
                '.ad-container',
                '.ad-banner',
                '.ad-slot',
                '.sponsored-ad',
                '[data-ad-slot]',
                'iframe[src*="doubleclick.net"]',
                'iframe[src*="googlesyndication.com"]'
            ].join(',') + ' { display: none !important; visibility: hidden !important; height: 0 !important; }';
            (document.head || document.documentElement).appendChild(style);
        })();
    """

    const val DARK_WEB_PAGE_ENABLE_JS: String = """
        (function() {
            if (document.getElementById('velo-dark-reader')) return;
            var style = document.createElement('style');
            style.id = 'velo-dark-reader';
            style.textContent = 'html { filter: invert(0.92) hue-rotate(180deg) !important; background: #0b0f14 !important; } ' +
                'img, video, picture, canvas, svg, [style*="background-image"] { filter: invert(1) hue-rotate(180deg) !important; }';
            (document.head || document.documentElement).appendChild(style);
        })();
    """

    const val DARK_WEB_PAGE_DISABLE_JS: String = """
        (function() {
            var el = document.getElementById('velo-dark-reader');
            if (el) el.remove();
        })();
    """

    private fun extractHostFast(url: String): String {
        val schemeEnd = url.indexOf("://")
        val start = if (schemeEnd >= 0) schemeEnd + 3 else 0
        if (start >= url.length) return ""
        var end = url.length
        for (i in start until url.length) {
            val ch = url[i]
            if (ch == '/' || ch == '?' || ch == '#' || ch == ':') {
                end = i
                break
            }
        }
        if (end <= start) return ""
        val atIdx = url.lastIndexOf('@', startIndex = end - 1)
        val hostStart = if (atIdx >= start) atIdx + 1 else start
        if (hostStart >= end) return ""
        val raw = url.substring(hostStart, end)
        return normalizeHost(raw)
    }

    private fun matchesBlockedPrefix(host: String): Boolean {
        for (i in blockedHostPrefixes.indices) {
            if (host.startsWith(blockedHostPrefixes[i])) return true
        }
        return false
    }

    private fun containsBlockedPathPattern(url: String, pathStart: Int): Boolean {
        for (i in blockedPathPatterns.indices) {
            if (url.indexOf(blockedPathPatterns[i], startIndex = pathStart, ignoreCase = true) >= 0) {
                return true
            }
        }
        return false
    }

    private fun matchesHostSet(host: String, domainSet: Set<String>): Boolean {
        if (domainSet.contains(host)) return true
        var dotIndex = host.indexOf('.')
        while (dotIndex != -1) {
            val parent = host.substring(dotIndex + 1)
            if (domainSet.contains(parent)) return true
            dotIndex = host.indexOf('.', dotIndex + 1)
        }
        return false
    }

    private fun normalizeHost(host: String): String {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) return ""
        val lower = trimmed.lowercase()
        return if (lower.startsWith("www.")) lower.substring(4) else lower
    }
}
