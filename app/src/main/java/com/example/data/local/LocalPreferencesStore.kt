package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.browser.BrowserSettings
import com.example.browser.SearchEngine
import com.example.browser.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.veloDataStore by preferencesDataStore(name = "velo_browser_prefs")

data class SecretVaultConfig(
    val saltBase64: String,
    val verifierCiphertext: String,
    val verifierIv: String,
    val iterations: Int
)

data class BiometricWrappedKey(
    val ciphertextBase64: String,
    val ivBase64: String
)

class LocalPreferencesStore(private val context: Context) {

    companion object {
        private val KEY_THEME = stringPreferencesKey("theme_mode")
        private val KEY_ADBLOCK = booleanPreferencesKey("ad_block_enabled")
        private val KEY_HTTPS_ONLY = booleanPreferencesKey("https_only_enabled")
        private val KEY_DARK_PAGES = booleanPreferencesKey("dark_web_pages_enabled")
        private val KEY_NOTIFICATIONS = booleanPreferencesKey("notifications_enabled")
        private val KEY_SEARCH_ENGINE = stringPreferencesKey("search_engine")
        private val KEY_TRACKERS_BLOCKED = longPreferencesKey("trackers_blocked_total")
        private val KEY_CUSTOM_BLOCKED_HOSTS = stringSetPreferencesKey("custom_blocked_hosts")
        private val KEY_FOCUS_BLOCKLIST = stringSetPreferencesKey("focus_blocklist")
        private val KEY_TRANSLATE_LANGUAGE = stringPreferencesKey("preferred_translate_language")

        // Secret Media Vault PBKDF2 verifier metadata (secret code is NEVER stored in plaintext)
        private val KEY_SECRET_VAULT_SALT = stringPreferencesKey("secret_vault_salt")
        private val KEY_SECRET_VAULT_VERIFIER = stringPreferencesKey("secret_vault_verifier")
        private val KEY_SECRET_VAULT_IV = stringPreferencesKey("secret_vault_iv")
        private val KEY_SECRET_VAULT_ITER = intPreferencesKey("secret_vault_iter")

        // Biometric / Device Credential hardware-wrapped Vault Master Key (never plaintext)
        private val KEY_VAULT_BIO_CIPHERTEXT = stringPreferencesKey("vault_bio_wrapped_key")
        private val KEY_VAULT_BIO_IV = stringPreferencesKey("vault_bio_wrapped_iv")

        // Password Vault Auto-Lock preferences
        private val KEY_VAULT_AUTOLOCK_MIN = intPreferencesKey("vault_autolock_minutes")
        private val KEY_VAULT_LOCK_ON_BG = booleanPreferencesKey("vault_lock_on_background")

        // In-Browser Country VPN & Location Rotation Buffer preferences
        private val KEY_VPN_BUFFER_MIN = intPreferencesKey("vpn_rotation_buffer_minutes")
        private val KEY_VPN_CUSTOM_SERVERS_JSON = stringPreferencesKey("vpn_custom_servers_json")

        const val DEFAULT_TRANSLATE_LANGUAGE = "en"
        const val DEFAULT_VAULT_AUTOLOCK_MINUTES = 5

        val DEFAULT_FOCUS_DOMAINS: Set<String> = setOf(
            "x.com",
            "twitter.com",
            "instagram.com",
            "tiktok.com",
            "reddit.com",
            "facebook.com",
            "youtube.com"
        )
    }

    val settingsFlow: Flow<BrowserSettings> = context.veloDataStore.data.map { prefs ->
        BrowserSettings(
            themeMode = ThemeMode.fromWire(prefs[KEY_THEME]),
            adBlockEnabled = prefs[KEY_ADBLOCK] ?: true,
            httpsOnlyEnabled = prefs[KEY_HTTPS_ONLY] ?: true,
            darkWebPagesEnabled = prefs[KEY_DARK_PAGES] ?: false,
            notificationsEnabled = prefs[KEY_NOTIFICATIONS] ?: true,
            searchEngine = SearchEngine.fromWire(prefs[KEY_SEARCH_ENGINE]),
            trackersBlockedTotal = prefs[KEY_TRACKERS_BLOCKED] ?: 0L
        )
    }

    val customBlockedHostsFlow: Flow<Set<String>> = context.veloDataStore.data.map { prefs ->
        prefs[KEY_CUSTOM_BLOCKED_HOSTS] ?: emptySet()
    }

    val focusBlocklistFlow: Flow<Set<String>> = context.veloDataStore.data.map { prefs ->
        prefs[KEY_FOCUS_BLOCKLIST] ?: DEFAULT_FOCUS_DOMAINS
    }

    val preferredTranslateLanguageFlow: Flow<String> = context.veloDataStore.data.map { prefs ->
        prefs[KEY_TRANSLATE_LANGUAGE] ?: DEFAULT_TRANSLATE_LANGUAGE
    }

    val secretVaultConfigFlow: Flow<SecretVaultConfig?> = context.veloDataStore.data.map { prefs ->
        val salt = prefs[KEY_SECRET_VAULT_SALT]
        val verifier = prefs[KEY_SECRET_VAULT_VERIFIER]
        val iv = prefs[KEY_SECRET_VAULT_IV]
        val iter = prefs[KEY_SECRET_VAULT_ITER]
        if (!salt.isNullOrBlank() && !verifier.isNullOrBlank() && !iv.isNullOrBlank() && iter != null && iter > 0) {
            SecretVaultConfig(salt, verifier, iv, iter)
        } else {
            null
        }
    }

    val biometricWrappedKeyFlow: Flow<BiometricWrappedKey?> = context.veloDataStore.data.map { prefs ->
        val ct = prefs[KEY_VAULT_BIO_CIPHERTEXT]
        val iv = prefs[KEY_VAULT_BIO_IV]
        if (!ct.isNullOrBlank() && !iv.isNullOrBlank()) {
            BiometricWrappedKey(ct, iv)
        } else {
            null
        }
    }

    val vaultAutoLockMinutesFlow: Flow<Int> = context.veloDataStore.data.map { prefs ->
        val raw = prefs[KEY_VAULT_AUTOLOCK_MIN] ?: DEFAULT_VAULT_AUTOLOCK_MINUTES
        if (raw in setOf(0, 1, 5, 15, 30)) raw else DEFAULT_VAULT_AUTOLOCK_MINUTES
    }

    val vaultLockOnBackgroundFlow: Flow<Boolean> = context.veloDataStore.data.map { prefs ->
        prefs[KEY_VAULT_LOCK_ON_BG] ?: true
    }

    val vpnRotationBufferMinutesFlow: Flow<Int> = context.veloDataStore.data.map { prefs ->
        val raw = prefs[KEY_VPN_BUFFER_MIN] ?: 0
        if (raw in setOf(0, 1, 3, 5, 10, 15, 30)) raw else 0
    }

    val vpnCustomServersJsonFlow: Flow<String> = context.veloDataStore.data.map { prefs ->
        prefs[KEY_VPN_CUSTOM_SERVERS_JSON] ?: "[]"
    }

    suspend fun setVaultAutoLockMinutes(minutes: Int) {
        val safe = if (minutes in setOf(0, 1, 5, 15, 30)) minutes else DEFAULT_VAULT_AUTOLOCK_MINUTES
        context.veloDataStore.edit { prefs ->
            prefs[KEY_VAULT_AUTOLOCK_MIN] = safe
        }
    }

    suspend fun setVaultLockOnBackground(enabled: Boolean) {
        context.veloDataStore.edit { prefs ->
            prefs[KEY_VAULT_LOCK_ON_BG] = enabled
        }
    }

    suspend fun setVpnRotationBufferMinutes(minutes: Int) {
        val safe = if (minutes in setOf(0, 1, 3, 5, 10, 15, 30)) minutes else 0
        context.veloDataStore.edit { prefs ->
            prefs[KEY_VPN_BUFFER_MIN] = safe
        }
    }

    suspend fun saveVpnCustomServersJson(json: String) {
        context.veloDataStore.edit { prefs ->
            prefs[KEY_VPN_CUSTOM_SERVERS_JSON] = json
        }
    }

    suspend fun saveBiometricWrappedKey(ciphertextBase64: String, ivBase64: String) {
        context.veloDataStore.edit { prefs ->
            prefs[KEY_VAULT_BIO_CIPHERTEXT] = ciphertextBase64
            prefs[KEY_VAULT_BIO_IV] = ivBase64
        }
    }

    suspend fun clearBiometricWrappedKey() {
        context.veloDataStore.edit { prefs ->
            prefs.remove(KEY_VAULT_BIO_CIPHERTEXT)
            prefs.remove(KEY_VAULT_BIO_IV)
        }
    }

    suspend fun saveSecretVaultConfig(config: SecretVaultConfig) {
        context.veloDataStore.edit { prefs ->
            prefs[KEY_SECRET_VAULT_SALT] = config.saltBase64
            prefs[KEY_SECRET_VAULT_VERIFIER] = config.verifierCiphertext
            prefs[KEY_SECRET_VAULT_IV] = config.verifierIv
            prefs[KEY_SECRET_VAULT_ITER] = config.iterations
        }
    }

    suspend fun clearSecretVaultConfig() {
        context.veloDataStore.edit { prefs ->
            prefs.remove(KEY_SECRET_VAULT_SALT)
            prefs.remove(KEY_SECRET_VAULT_VERIFIER)
            prefs.remove(KEY_SECRET_VAULT_IV)
            prefs.remove(KEY_SECRET_VAULT_ITER)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.veloDataStore.edit { it[KEY_THEME] = mode.name }
    }

    suspend fun setAdBlockEnabled(enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_ADBLOCK] = enabled }
    }

    suspend fun setHttpsOnlyEnabled(enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_HTTPS_ONLY] = enabled }
    }

    suspend fun setDarkWebPagesEnabled(enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_DARK_PAGES] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.veloDataStore.edit { it[KEY_NOTIFICATIONS] = enabled }
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.veloDataStore.edit { it[KEY_SEARCH_ENGINE] = engine.name }
    }

    suspend fun incrementTrackersBlocked(delta: Long) {
        if (delta <= 0L) return
        context.veloDataStore.edit { prefs ->
            val current = prefs[KEY_TRACKERS_BLOCKED] ?: 0L
            prefs[KEY_TRACKERS_BLOCKED] = current + delta
        }
    }

    suspend fun setCustomBlockedHost(host: String, blocked: Boolean) {
        val clean = host.trim().lowercase().removePrefix("www.")
        if (clean.isBlank()) return
        context.veloDataStore.edit { prefs ->
            val updated = (prefs[KEY_CUSTOM_BLOCKED_HOSTS] ?: emptySet()).toMutableSet()
            if (blocked) updated.add(clean) else updated.remove(clean)
            prefs[KEY_CUSTOM_BLOCKED_HOSTS] = updated
        }
    }

    suspend fun addFocusDomain(domain: String) {
        val clean = domain.trim().lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .removePrefix("www.")
            .substringBefore("/")
        if (clean.isBlank()) return
        context.veloDataStore.edit { prefs ->
            val updated = (prefs[KEY_FOCUS_BLOCKLIST] ?: DEFAULT_FOCUS_DOMAINS).toMutableSet()
            updated.add(clean)
            prefs[KEY_FOCUS_BLOCKLIST] = updated
        }
    }

    suspend fun removeFocusDomain(domain: String) {
        context.veloDataStore.edit { prefs ->
            val updated = (prefs[KEY_FOCUS_BLOCKLIST] ?: DEFAULT_FOCUS_DOMAINS).toMutableSet()
            updated.remove(domain)
            prefs[KEY_FOCUS_BLOCKLIST] = updated
        }
    }

    suspend fun setPreferredTranslateLanguage(languageCode: String) {
        val clean = languageCode.trim().lowercase().ifBlank { DEFAULT_TRANSLATE_LANGUAGE }
        context.veloDataStore.edit { prefs ->
            prefs[KEY_TRANSLATE_LANGUAGE] = clean
        }
    }
}
