package com.example.crypto

import com.example.browser.VaultCredential
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class PasswordStrengthTier(val label: String) {
    STRONG("Strong"),
    FAIR("Fair"),
    WEAK("Weak")
}

data class PasswordAuditFinding(
    val credential: VaultCredential,
    val strengthScore: Int,
    val entropyBits: Double,
    val tier: PasswordStrengthTier,
    val isWeak: Boolean,
    val isReused: Boolean,
    val reuseCount: Int,
    val reusedWithSites: List<String>,
    val isOfflineCompromised: Boolean,
    val hibpBreachCount: Int?,
    val reasons: List<String>
) {
    val isCompromised: Boolean
        get() = isOfflineCompromised || (hibpBreachCount ?: 0) > 0

    val hasIssue: Boolean
        get() = isCompromised || isReused || isWeak

    val riskRank: Int
        get() = when {
            isCompromised -> 0
            isReused -> 1
            isWeak -> 2
            tier == PasswordStrengthTier.FAIR -> 3
            else -> 4
        }
}

data class VaultSecurityAuditReport(
    val overallScore: Int,
    val ratingLabel: String,
    val totalCount: Int,
    val strongCount: Int,
    val fairCount: Int,
    val weakCount: Int,
    val reusedCount: Int,
    val reusedGroupCount: Int,
    val compromisedCount: Int,
    val issueCount: Int,
    val hibpChecked: Boolean,
    val findings: List<PasswordAuditFinding>
)

/**
 * On-device Password Vault Security Auditor with optional privacy-preserving
 * Have I Been Pwned (HIBP) k-anonymity range lookup.
 *
 * Offline checks run strictly in memory on decrypted credentials.
 * Live breach lookup computes SHA-1 locally and transmits ONLY the first 5 hex
 * characters to `api.pwnedpasswords.com/range/{prefix}` with `Add-Padding: true`.
 */
object PasswordSecurityAuditor {

    private val hibpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val KEYBOARD_WALKS = listOf(
        "qwertyuiop", "asdfghjkl", "zxcvbnm",
        "1234567890", "0987654321",
        "qazwsxedc", "1qaz2wsx", "1q2w3e4r",
        "zaq12wsx", "poiuytrewq", "lkjhgfdsa", "mnbvcxz"
    )

    // Curated offline list of the most frequently breached/leaked passwords.
    private val COMMON_BREACHED_PASSWORDS: Set<String> = setOf(
        "123456", "123456789", "12345678", "12345", "1234567", "1234567890",
        "1234", "123123", "111111", "000000", "654321", "987654321", "112233",
        "666666", "888888", "7777777", "121212", "555555", "123321", "11111111",
        "password", "password1", "password123", "passw0rd", "p@ssw0rd", "p@ssword",
        "qwerty", "qwerty123", "qwertyuiop", "abc123", "abcdef", "asdfgh", "zxcvbnm",
        "iloveyou", "admin", "admin123", "administrator", "root", "toor", "guest",
        "welcome", "welcome1", "welcome123", "letmein", "monkey", "dragon",
        "baseball", "football", "soccer", "basketball", "hockey", "batman",
        "superman", "starwars", "pokemon", "master", "shadow", "sunshine",
        "princess", "charlie", "michael", "jessica", "ashley", "daniel",
        "jennifer", "joshua", "matthew", "andrew", "nicole", "amanda",
        "trustno1", "freedom", "whatever", "computer", "internet", "security",
        "secret", "secret123", "login", "test", "test123", "testing", "sample",
        "demo", "changeme", "default", "temp", "temp123", "zaq1zaq1",
        "1q2w3e4r", "1qaz2wsx", "qazwsx", "asdf1234", "qwer1234", "abcd1234",
        "abc12345", "a1b2c3d4", "pass123", "pass1234", "user", "user123",
        "love", "lovely", "angel", "killer", "hacker", "hunter", "matrix",
        "summer", "winter", "spring", "autumn", "monday", "friday", "january",
        "chocolate", "coffee", "banana", "orange", "purple", "silver", "golden",
        "flower", "butterfly", "rainbow", "forever", "nothing", "something",
        "google", "facebook", "instagram", "netflix", "amazon", "apple", "windows",
        "android", "github", "discord", "spotify", "twitter", "linkedin", "paypal",
        "123qwe", "qwe123", "qweasd", "asdasd", "zxcvbn", "0123456789", "999999",
        "2020", "2021", "2022", "2023", "2024", "2025", "2026"
    )

    fun analyzeVault(
        credentials: List<VaultCredential>,
        hibpBreachCounts: Map<String, Int> = emptyMap()
    ): VaultSecurityAuditReport {
        if (credentials.isEmpty()) {
            return VaultSecurityAuditReport(
                overallScore = 100,
                ratingLabel = "Empty",
                totalCount = 0,
                strongCount = 0,
                fairCount = 0,
                weakCount = 0,
                reusedCount = 0,
                reusedGroupCount = 0,
                compromisedCount = 0,
                issueCount = 0,
                hibpChecked = hibpBreachCounts.isNotEmpty(),
                findings = emptyList()
            )
        }

        // Group exact non-blank passwords to detect reuse across logins.
        val passwordGroups = credentials
            .filter { it.password.isNotEmpty() }
            .groupBy { it.password }

        val reusedGroupCount = passwordGroups.values.count { it.size > 1 }
        val hibpChecked = hibpBreachCounts.isNotEmpty()

        val findings = credentials.map { cred ->
            val group = passwordGroups[cred.password].orEmpty()
            val reuseCount = group.size
            val isReused = reuseCount > 1
            val reusedWithSites = if (isReused) {
                group.filter { it.id != cred.id }
                    .map { it.siteName.ifBlank { it.siteUrl.ifBlank { "Another login" } } }
                    .distinct()
                    .take(3)
            } else {
                emptyList()
            }

            val hibpCount = hibpBreachCounts[cred.id]
            evaluateSingleCredential(
                credential = cred,
                reuseCount = reuseCount,
                reusedWithSites = reusedWithSites,
                hibpBreachCount = hibpCount
            )
        }.sortedWith(
            compareBy<PasswordAuditFinding> { it.riskRank }
                .thenBy { it.strengthScore }
                .thenBy { it.credential.siteName.lowercase(Locale.ROOT) }
        )

        val strongCount = findings.count { it.tier == PasswordStrengthTier.STRONG }
        val fairCount = findings.count { it.tier == PasswordStrengthTier.FAIR }
        val weakCount = findings.count { it.isWeak }
        val reusedCount = findings.count { it.isReused }
        val compromisedCount = findings.count { it.isCompromised }
        val issueCount = findings.count { it.hasIssue }

        val avgStrength = findings.map { it.strengthScore }.average()
        val total = findings.size.toDouble()
        val compromisedPenalty = (compromisedCount / total) * 45.0
        val reusePenalty = (reusedCount / total) * 25.0
        val weakPenalty = (weakCount / total) * 15.0
        val overallScore = (avgStrength - compromisedPenalty - reusePenalty - weakPenalty)
            .roundToInt()
            .coerceIn(0, 100)

        val ratingLabel = when {
            overallScore >= 85 && compromisedCount == 0 -> "Excellent"
            overallScore >= 70 && compromisedCount == 0 -> "Good"
            overallScore >= 50 -> "Fair"
            else -> "At Risk"
        }

        return VaultSecurityAuditReport(
            overallScore = overallScore,
            ratingLabel = ratingLabel,
            totalCount = credentials.size,
            strongCount = strongCount,
            fairCount = fairCount,
            weakCount = weakCount,
            reusedCount = reusedCount,
            reusedGroupCount = reusedGroupCount,
            compromisedCount = compromisedCount,
            issueCount = issueCount,
            hibpChecked = hibpChecked,
            findings = findings
        )
    }

    private fun evaluateSingleCredential(
        credential: VaultCredential,
        reuseCount: Int,
        reusedWithSites: List<String>,
        hibpBreachCount: Int?
    ): PasswordAuditFinding {
        val pw = credential.password
        val len = pw.length
        val reasons = mutableListOf<String>()

        val hasLower = pw.any { it.isLowerCase() }
        val hasUpper = pw.any { it.isUpperCase() }
        val hasDigit = pw.any { it.isDigit() }
        val hasSymbol = pw.any { !it.isLetterOrDigit() }
        val hasNonAscii = pw.any { it.code > 127 }
        val distinctChars = pw.toSet().size

        var charset = 0
        if (hasLower) charset += 26
        if (hasUpper) charset += 26
        if (hasDigit) charset += 10
        if (hasSymbol) charset += 33
        if (hasNonAscii) charset += 64

        val rawEntropy = if (len > 0 && charset > 0) len * log2(charset.toDouble()) else 0.0
        val uniqueRatio = if (len > 0) distinctChars.toDouble() / len.toDouble() else 0.0

        val isOfflineCompromised = isCommonBreachedPassword(pw)
        val hasKeyboardWalk = containsKeyboardWalk(pw)
        val hasSequential = containsSequentialRun(pw)
        val hasRepeated = containsRepeatedRun(pw)
        val containsContextToken = containsUsernameOrSite(pw, credential.username, credential.siteName, credential.siteUrl)

        var effectiveEntropy = rawEntropy
        if (uniqueRatio < 0.5 && len > 0) effectiveEntropy *= 0.65
        if (hasKeyboardWalk) effectiveEntropy -= 16.0
        if (hasSequential) effectiveEntropy -= 14.0
        if (hasRepeated) effectiveEntropy -= 12.0
        if (containsContextToken) effectiveEntropy -= 16.0
        if (isOfflineCompromised) effectiveEntropy = min(effectiveEntropy, 18.0)
        effectiveEntropy = max(0.0, effectiveEntropy)

        var score = 0
        score += when {
            len >= 18 -> 40
            len >= 14 -> 34
            len >= 12 -> 28
            len >= 10 -> 20
            len >= 8 -> 12
            len >= 6 -> 6
            else -> 0
        }
        val classCount = listOf(hasLower, hasUpper, hasDigit, hasSymbol).count { it }
        score += classCount * 10 // up to 40
        score += when {
            effectiveEntropy >= 80.0 -> 20
            effectiveEntropy >= 60.0 -> 15
            effectiveEntropy >= 45.0 -> 9
            effectiveEntropy >= 30.0 -> 4
            else -> 0
        }

        if (len < 8) {
            reasons += "Too short ($len chars)"
            score -= 18
        } else if (len < 12) {
            reasons += "Short ($len chars — aim for 12+)"
            score -= 6
        }

        if (classCount <= 1 && len > 0) {
            reasons += "Single character type"
            score -= 18
        } else if (classCount == 2 && len < 14) {
            reasons += "Mix uppercase, numbers & symbols"
            score -= 8
        }

        if (hasKeyboardWalk) {
            reasons += "Keyboard pattern detected"
            score -= 18
        }
        if (hasSequential) {
            reasons += "Sequential characters"
            score -= 14
        }
        if (hasRepeated) {
            reasons += "Repeated characters"
            score -= 12
        }
        if (containsContextToken) {
            reasons += "Contains username or site name"
            score -= 16
        }

        val liveBreach = (hibpBreachCount ?: 0) > 0
        if (liveBreach) {
            reasons.add(0, "Exposed in ${formatCount(hibpBreachCount ?: 0)} breaches")
            score = min(score, 15)
        } else if (isOfflineCompromised) {
            reasons.add(0, "Common leaked password")
            score = min(score, 18)
        }

        if (reuseCount > 1) {
            reasons.add(
                if (liveBreach || isOfflineCompromised) 1 else 0,
                "Reused across $reuseCount logins"
            )
        }

        score = score.coerceIn(0, 100)

        val tier = when {
            score >= 75 -> PasswordStrengthTier.STRONG
            score >= 50 -> PasswordStrengthTier.FAIR
            else -> PasswordStrengthTier.WEAK
        }

        val isWeak = tier == PasswordStrengthTier.WEAK || len < 8

        return PasswordAuditFinding(
            credential = credential,
            strengthScore = score,
            entropyBits = effectiveEntropy,
            tier = tier,
            isWeak = isWeak,
            isReused = reuseCount > 1,
            reuseCount = reuseCount,
            reusedWithSites = reusedWithSites,
            isOfflineCompromised = isOfflineCompromised,
            hibpBreachCount = hibpBreachCount,
            reasons = reasons.distinct()
        )
    }

    /**
     * Privacy-preserving live breach check via Have I Been Pwned k-anonymity API.
     * Computes SHA-1 locally and only sends the 5-character hash prefix.
     */
    suspend fun checkHibpBreaches(
        credentials: List<VaultCredential>
    ): Result<Map<String, Int>> = withContext(Dispatchers.IO) {
        runCatching {
            if (credentials.isEmpty()) return@runCatching emptyMap()

            val hashById = credentials.associate { cred ->
                cred.id to sha1HexUpper(cred.password)
            }

            val uniquePrefixes = hashById.values
                .map { it.substring(0, 5) }
                .distinct()

            val prefixMaps = HashMap<String, Map<String, Int>>(uniquePrefixes.size)
            for (prefix in uniquePrefixes) {
                val request = Request.Builder()
                    .url("https://api.pwnedpasswords.com/range/$prefix")
                    .header("Add-Padding", "true")
                    .header("User-Agent", "VeloBrowser-SecurityAudit/1.0")
                    .get()
                    .build()

                hibpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HIBP lookup returned HTTP ${response.code}")
                    }
                    val body = response.body?.string().orEmpty()
                    val suffixCounts = HashMap<String, Int>()
                    body.lineSequence().forEach { rawLine ->
                        val line = rawLine.trim()
                        val colonIdx = line.indexOf(':')
                        if (colonIdx > 0 && colonIdx < line.length - 1) {
                            val suffix = line.substring(0, colonIdx).uppercase(Locale.ROOT)
                            val count = line.substring(colonIdx + 1).toIntOrNull() ?: 0
                            if (count > 0) {
                                suffixCounts[suffix] = count
                            }
                        }
                    }
                    prefixMaps[prefix] = suffixCounts
                }
            }

            hashById.mapValues { (_, fullHash) ->
                val prefix = fullHash.substring(0, 5)
                val suffix = fullHash.substring(5)
                prefixMaps[prefix]?.get(suffix) ?: 0
            }
        }
    }

    private fun isCommonBreachedPassword(password: String): Boolean {
        val lower = password.trim().lowercase(Locale.ROOT)
        if (lower.isEmpty()) return false
        if (lower in COMMON_BREACHED_PASSWORDS) return true

        // Strip common trailing digits/symbols (e.g. "Password2024!" -> "password")
        val stripped = lower.trimEnd { it.isDigit() || !it.isLetterOrDigit() }
        if (stripped.length >= 5 && stripped in COMMON_BREACHED_PASSWORDS) return true

        // Simple leetspeak normalization (p@ssw0rd -> password)
        val unleet = lower
            .replace('@', 'a')
            .replace('0', 'o')
            .replace('1', 'i')
            .replace('3', 'e')
            .replace('$', 's')
            .replace('!', 'i')
        if (unleet in COMMON_BREACHED_PASSWORDS) return true
        val unleetStripped = unleet.trimEnd { it.isDigit() || !it.isLetterOrDigit() }
        return unleetStripped.length >= 5 && unleetStripped in COMMON_BREACHED_PASSWORDS
    }

    private fun containsKeyboardWalk(password: String): Boolean {
        val lower = password.lowercase(Locale.ROOT)
        if (lower.length < 4) return false
        for (walk in KEYBOARD_WALKS) {
            for (i in 0..walk.length - 4) {
                val slice = walk.substring(i, i + 4)
                if (lower.contains(slice)) return true
            }
        }
        return false
    }

    private fun containsSequentialRun(password: String): Boolean {
        val lower = password.lowercase(Locale.ROOT)
        if (lower.length < 4) return false
        var asc = 1
        var desc = 1
        for (i in 1 until lower.length) {
            val prev = lower[i - 1]
            val curr = lower[i]
            if (prev.isLetterOrDigit() && curr.isLetterOrDigit()) {
                if (curr.code == prev.code + 1) {
                    asc++
                    desc = 1
                } else if (curr.code == prev.code - 1) {
                    desc++
                    asc = 1
                } else {
                    asc = 1
                    desc = 1
                }
                if (asc >= 4 || desc >= 4) return true
            } else {
                asc = 1
                desc = 1
            }
        }
        return false
    }

    private fun containsRepeatedRun(password: String): Boolean {
        if (password.length < 4) return false
        var run = 1
        for (i in 1 until password.length) {
            if (password[i] == password[i - 1]) {
                run++
                if (run >= 4) return true
            } else {
                run = 1
            }
        }
        return false
    }

    private fun containsUsernameOrSite(
        password: String,
        username: String,
        siteName: String,
        siteUrl: String
    ): Boolean {
        val lowerPw = password.lowercase(Locale.ROOT)
        val tokens = mutableListOf<String>()

        val userPart = username.substringBefore('@').lowercase(Locale.ROOT)
        if (userPart.length >= 4) tokens += userPart

        val cleanSite = siteName.lowercase(Locale.ROOT).replace(Regex("[^a-z0-9]"), "")
        if (cleanSite.length >= 4) tokens += cleanSite

        val host = siteUrl.lowercase(Locale.ROOT)
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore('/')
            .substringBefore('.')
        if (host.length >= 4) tokens += host

        return tokens.any { token -> lowerPw.contains(token) }
    }

    private fun sha1HexUpper(value: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format(Locale.ROOT, "%02X", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    private fun formatCount(count: Int): String {
        return when {
            count >= 1_000_000 -> String.format(Locale.ROOT, "%.1fM", count / 1_000_000.0)
            count >= 1_000 -> String.format(Locale.ROOT, "%.1fK", count / 1_000.0)
            else -> count.toString()
        }
    }
}
