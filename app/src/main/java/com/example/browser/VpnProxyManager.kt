package com.example.browser

import android.content.Context
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.Socket
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class VpnProxyManager(private val appContext: Context) {

    private val random = SecureRandom()

    private val directoryHttpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun isProxyOverrideSupported(): Boolean {
        return try {
            WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)
        } catch (_: Throwable) {
            false
        }
    }

    suspend fun applyProxyOverride(server: VpnServerEndpoint): Result<Unit> {
        val validationError = validateServerEndpoint(server.protocol, server.host, server.port)
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }
        val proxyRule = "${server.protocol.scheme}://${server.host.trim()}:${server.port}"
        return withContext(Dispatchers.Main) {
            runCatching {
                suspendCancellableCoroutine<Unit> { cont ->
                    try {
                        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                            val config = ProxyConfig.Builder()
                                .addProxyRule(proxyRule)
                                .addBypassRule("localhost")
                                .addBypassRule("127.0.0.1")
                                .addBypassRule("<local>")
                                .build()
                            ProxyController.getInstance().setProxyOverride(
                                config,
                                ContextCompat.getMainExecutor(appContext)
                            ) {
                                if (cont.isActive) cont.resume(Unit)
                            }
                        } else if (cont.isActive) {
                            cont.resumeWithException(
                                IllegalStateException("This device's Android WebView does not support ProxyController overrides.")
                            )
                        }
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            }
        }
    }

    suspend fun clearProxyOverride(): Result<Unit> {
        return withContext(Dispatchers.Main) {
            runCatching {
                if (!WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                    return@runCatching
                }
                suspendCancellableCoroutine<Unit> { cont ->
                    try {
                        ProxyController.getInstance().clearProxyOverride(
                            ContextCompat.getMainExecutor(appContext)
                        ) {
                            if (cont.isActive) cont.resume(Unit)
                        }
                    } catch (e: Throwable) {
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }
            }
        }
    }

    suspend fun probeTcpLatencyMs(host: String, port: Int, timeoutMs: Int = 2500): Int? =
        withContext(Dispatchers.IO) {
            if (validateServerEndpoint(VpnProtocol.HTTP, host, port) != null) return@withContext null
            val startNs = System.nanoTime()
            try {
                Socket().use { socket ->
                    socket.connect(InetSocketAddress(host.trim(), port), timeoutMs)
                }
                val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).toInt().coerceAtLeast(1)
                elapsedMs
            } catch (_: Exception) {
                null
            }
        }

    suspend fun verifyPublicIpAndCountry(server: VpnServerEndpoint?): Pair<String, String>? =
        withContext(Dispatchers.IO) {
            try {
                val builder = OkHttpClient.Builder()
                    .connectTimeout(6, TimeUnit.SECONDS)
                    .readTimeout(6, TimeUnit.SECONDS)
                    .callTimeout(9, TimeUnit.SECONDS)

                if (server != null) {
                    val javaProxyType = when (server.protocol) {
                        VpnProtocol.SOCKS5 -> Proxy.Type.SOCKS
                        VpnProtocol.HTTP, VpnProtocol.HTTPS -> Proxy.Type.HTTP
                    }
                    builder.proxy(Proxy(javaProxyType, InetSocketAddress(server.host.trim(), server.port)))
                    if (server.username.isNotBlank() && javaProxyType == Proxy.Type.HTTP) {
                        val basic = Credentials.basic(server.username, server.password)
                        builder.proxyAuthenticator { _, response ->
                            if (response.request.header("Proxy-Authorization") != null) {
                                null
                            } else {
                                response.request.newBuilder()
                                    .header("Proxy-Authorization", basic)
                                    .build()
                            }
                        }
                    }
                }

                val client = builder.build()
                val req = Request.Builder()
                    .url(IP_VERIFY_URL)
                    .header("User-Agent", DESKTOP_CHROME_UA)
                    .header("Accept", "application/json")
                    .build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext null
                    val body = resp.body?.string().orEmpty()
                    val json = JSONObject(body)
                    if (!json.optBoolean("success", true)) return@withContext null
                    val ip = json.optString("ip", "").trim()
                    val country = json.optString("country", "").trim()
                    val code = json.optString("country_code", "").trim().uppercase(Locale.US)
                    if (ip.isBlank()) return@withContext null
                    val label = when {
                        country.isNotBlank() && code.isNotBlank() -> "$country ($code)"
                        country.isNotBlank() -> country
                        code.isNotBlank() -> countryNameForCode(code)
                        else -> "Verified"
                    }
                    ip to label
                }
            } catch (e: Exception) {
                Log.d(TAG, "IP verification failed: ${e.message}")
                null
            }
        }

    suspend fun fetchLiveDirectoryServers(): Result<List<VpnServerEndpoint>> =
        withContext(Dispatchers.IO) {
            val geonode = runCatching { fetchFromGeoNode() }.getOrNull().orEmpty()
            if (geonode.isNotEmpty()) {
                return@withContext Result.success(curateDirectoryServers(geonode))
            }
            val proxyScrape = runCatching { fetchFromProxyScrape() }.getOrNull().orEmpty()
            if (proxyScrape.isNotEmpty()) {
                return@withContext Result.success(curateDirectoryServers(proxyScrape))
            }
            Result.failure(
                IllegalStateException("Unable to reach live proxy directories. Check internet or add a custom country server.")
            )
        }

    private fun fetchFromGeoNode(): List<VpnServerEndpoint> {
        val req = Request.Builder()
            .url(GEONODE_API_URL)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Accept", "application/json")
            .build()

        directoryHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("GeoNode HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val root = JSONObject(body)
            val data = root.optJSONArray("data") ?: return emptyList()
            val results = mutableListOf<VpnServerEndpoint>()
            for (i in 0 until data.length()) {
                val obj = data.optJSONObject(i) ?: continue
                val ip = obj.optString("ip", "").trim()
                val port = obj.optString("port", "").toIntOrNull() ?: obj.optInt("port", -1)
                val countryCode = obj.optString("country", "").trim().uppercase(Locale.US)
                val city = obj.optString("city", "").trim()
                val latency = obj.optDouble("latency", -1.0).toInt().takeIf { it > 0 }
                val protoArray = obj.optJSONArray("protocols")
                val protocol = pickPreferredProtocol(protoArray) ?: continue

                if (countryCode.length != 2) continue
                if (validateServerEndpoint(protocol, ip, port) != null) continue

                val countryName = countryNameForCode(countryCode)
                results += VpnServerEndpoint(
                    id = "dir_${protocol.scheme}_${ip}_$port",
                    countryCode = countryCode,
                    countryName = countryName,
                    city = city,
                    label = if (city.isNotBlank()) "$countryName — $city" else countryName,
                    protocol = protocol,
                    host = ip,
                    port = port,
                    latencyMs = latency,
                    isCustom = false
                )
            }
            return results
        }
    }

    private fun fetchFromProxyScrape(): List<VpnServerEndpoint> {
        val req = Request.Builder()
            .url(PROXYSCRAPE_API_URL)
            .header("User-Agent", DESKTOP_CHROME_UA)
            .header("Accept", "application/json")
            .build()

        directoryHttpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("ProxyScrape HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val root = JSONObject(body)
            val proxies = root.optJSONArray("proxies") ?: return emptyList()
            val results = mutableListOf<VpnServerEndpoint>()
            for (i in 0 until proxies.length()) {
                val obj = proxies.optJSONObject(i) ?: continue
                val ip = obj.optString("ip", "").trim()
                val port = obj.optInt("port", -1)
                val protoRaw = obj.optString("protocol", "http").trim().lowercase(Locale.US)
                val protocol = when (protoRaw) {
                    "https" -> VpnProtocol.HTTPS
                    "socks5" -> VpnProtocol.SOCKS5
                    "http" -> VpnProtocol.HTTP
                    else -> continue
                }
                val ipData = obj.optJSONObject("ip_data")
                val countryCode = ipData?.optString("countryCode", "").orEmpty().trim().uppercase(Locale.US)
                val city = ipData?.optString("city", "").orEmpty().trim()
                val latency = obj.optDouble("timeout", -1.0).toInt().takeIf { it > 0 }

                if (countryCode.length != 2) continue
                if (validateServerEndpoint(protocol, ip, port) != null) continue

                val countryName = countryNameForCode(countryCode)
                results += VpnServerEndpoint(
                    id = "dir_${protocol.scheme}_${ip}_$port",
                    countryCode = countryCode,
                    countryName = countryName,
                    city = city,
                    label = if (city.isNotBlank()) "$countryName — $city" else countryName,
                    protocol = protocol,
                    host = ip,
                    port = port,
                    latencyMs = latency,
                    isCustom = false
                )
            }
            return results
        }
    }

    private fun pickPreferredProtocol(protoArray: JSONArray?): VpnProtocol? {
        if (protoArray == null || protoArray.length() == 0) return null
        val set = mutableSetOf<String>()
        for (i in 0 until protoArray.length()) {
            set += protoArray.optString(i, "").trim().lowercase(Locale.US)
        }
        return when {
            "https" in set -> VpnProtocol.HTTPS
            "http" in set -> VpnProtocol.HTTP
            "socks5" in set -> VpnProtocol.SOCKS5
            else -> null
        }
    }

    private fun curateDirectoryServers(raw: List<VpnServerEndpoint>): List<VpnServerEndpoint> {
        val unique = LinkedHashMap<String, VpnServerEndpoint>()
        for (srv in raw) {
            val key = "${srv.protocol.scheme}:${srv.host}:${srv.port}"
            if (!unique.containsKey(key)) unique[key] = srv
        }
        return unique.values
            .groupBy { it.countryCode }
            .flatMap { (_, list) ->
                list.sortedWith(
                    compareBy<VpnServerEndpoint>(
                        { if (it.protocol == VpnProtocol.HTTPS) 0 else if (it.protocol == VpnProtocol.HTTP) 1 else 2 },
                        { it.latencyMs ?: 9999 }
                    )
                ).take(4)
            }
            .sortedWith(compareBy<VpnServerEndpoint>({ it.countryName }, { it.latencyMs ?: 9999 }))
    }

    fun pickRandomDifferentCountry(
        servers: List<VpnServerEndpoint>,
        currentCountryCode: String?
    ): String? {
        val distinctCountries = servers
            .map { it.countryCode.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .distinct()
        if (distinctCountries.isEmpty()) return null
        val cur = currentCountryCode?.trim()?.uppercase(Locale.US)
        val candidates = if (distinctCountries.size > 1 && !cur.isNullOrBlank()) {
            distinctCountries.filter { it != cur }
        } else {
            distinctCountries
        }
        return candidates[random.nextInt(candidates.size)]
    }

    companion object {
        private const val TAG = "VpnProxyManager"
        private const val GEONODE_API_URL =
            "https://proxylist.geonode.com/api/proxy-list?limit=150&page=1&sort_by=lastChecked&sort_type=desc&protocols=http%2Chttps%2Csocks5"
        private const val PROXYSCRAPE_API_URL =
            "https://api.proxyscrape.com/v4/free-proxy-list/get?request=display_proxies&proxy_format=protocolipport&format=json&timeout=5000"
        private const val IP_VERIFY_URL = "https://ipwho.is/"
        private const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

        fun countryNameForCode(code: String): String {
            val clean = code.trim().uppercase(Locale.US)
            if (clean.length != 2) return clean.ifBlank { "Global" }
            return try {
                Locale.Builder().setRegion(clean).build().getDisplayCountry(Locale.ENGLISH)
                    .ifBlank { clean }
            } catch (_: Exception) {
                clean
            }
        }

        fun validateServerEndpoint(
            @Suppress("UNUSED_PARAMETER") protocol: VpnProtocol,
            host: String,
            port: Int
        ): String? {
            val trimmed = host.trim()
            if (trimmed.isBlank()) return "Proxy host is required."
            if (port !in 1..65535) return "Port must be between 1 and 65535."
            if (trimmed.length > 253) return "Proxy host is too long."
            if (trimmed.any { it.isWhitespace() || it in "@/?#\\'\"" || it.code < 32 }) {
                return "Proxy host contains invalid characters."
            }
            if (trimmed.contains("://")) return "Enter only the hostname or IP address (without scheme)."

            val lower = trimmed.lowercase(Locale.US).removePrefix("[").removeSuffix("]")
            if (lower == "localhost" || lower.endsWith(".localhost") ||
                lower.endsWith(".local") || lower.endsWith(".internal")
            ) {
                return "Local and internal hosts are blocked for security."
            }

            if (lower == "::" || lower == "::1" || lower.startsWith("fe80:") ||
                lower.startsWith("fc") || lower.startsWith("fd")
            ) {
                return "Loopback and private IPv6 hosts are blocked."
            }

            val ipv4Parts = lower.split('.')
            if (ipv4Parts.size == 4 && ipv4Parts.all { p -> p.isNotEmpty() && p.all { it.isDigit() } }) {
                val octets = ipv4Parts.mapNotNull { it.toIntOrNull() }
                if (octets.size != 4 || octets.any { it !in 0..255 }) {
                    return "Invalid IPv4 address."
                }
                val a = octets[0]
                val b = octets[1]
                val isBlocked =
                    a == 0 ||
                        a == 10 ||
                        a == 127 ||
                        (a == 169 && b == 254) ||
                        (a == 172 && b in 16..31) ||
                        (a == 192 && b == 168) ||
                        (a == 100 && b in 64..127) ||
                        a >= 224
                if (isBlocked) {
                    return "Loopback, private LAN, and link-local IPs are blocked."
                }
            }
            return null
        }

        fun serializeCustomServers(servers: List<VpnServerEndpoint>): String {
            val arr = JSONArray()
            servers.filter { it.isCustom }.forEach { srv ->
                arr.put(
                    JSONObject().apply {
                        put("id", srv.id)
                        put("countryCode", srv.countryCode)
                        put("countryName", srv.countryName)
                        put("city", srv.city)
                        put("label", srv.label)
                        put("protocol", srv.protocol.scheme)
                        put("host", srv.host)
                        put("port", srv.port)
                        put("username", srv.username)
                        put("password", srv.password)
                    }
                )
            }
            return arr.toString()
        }

        fun parseCustomServers(json: String): List<VpnServerEndpoint> {
            if (json.isBlank()) return emptyList()
            return try {
                val arr = JSONArray(json)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.optJSONObject(i) ?: continue
                        val protocol = VpnProtocol.fromWire(obj.optString("protocol", "http"))
                        val host = obj.optString("host", "").trim()
                        val port = obj.optInt("port", -1)
                        if (validateServerEndpoint(protocol, host, port) != null) continue
                        val code = obj.optString("countryCode", "US").trim().uppercase(Locale.US).take(2).ifBlank { "US" }
                        val countryName = obj.optString("countryName", "").ifBlank { countryNameForCode(code) }
                        add(
                            VpnServerEndpoint(
                                id = obj.optString("id", "custom_${host}_$port"),
                                countryCode = code,
                                countryName = countryName,
                                city = obj.optString("city", ""),
                                label = obj.optString("label", countryName).ifBlank { countryName },
                                protocol = protocol,
                                host = host,
                                port = port,
                                username = obj.optString("username", ""),
                                password = obj.optString("password", ""),
                                isCustom = true
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
}
