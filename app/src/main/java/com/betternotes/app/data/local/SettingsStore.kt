package com.betternotes.app.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.betternotes.app.BuildConfig
import com.betternotes.app.data.crypto.DeviceKeyStoreManager
import com.betternotes.app.domain.model.SyncBackendType
import com.betternotes.app.domain.model.ThemePreference
import com.betternotes.app.domain.model.WebImagePastePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "betternotes_settings")

enum class AuthMode {
    UNSET,
    DEVICE_ONLY,
    ACCOUNT
}

data class AccountVaultMeta(
    val userId: String,
    val email: String,
    val sessionToken: String,
    val refreshToken: String = "",
    val kdfSalt: String,
    val kdfIterations: Int,
    val encryptedVaultKey: String,
    val vaultKeyIv: String,
    val recoveryEncryptedVaultKey: String,
    val recoveryKeyIv: String
)

data class ReadingSettings(
    val warmth: Float = 0.55f,          // 0f (crisp ivory) .. 1f (rich parchment)
    val textScale: Float = 1.0f,        // 0.85f .. 1.40f
    val textureEnabled: Boolean = true,
    val textureIntensity: Float = 0.55f // 0.15f .. 1.0f
) {
    val isDefault: Boolean
        get() = kotlin.math.abs(warmth - 0.55f) < 0.02f &&
            kotlin.math.abs(textScale - 1.0f) < 0.02f &&
            textureEnabled &&
            kotlin.math.abs(textureIntensity - 0.55f) < 0.02f
}

data class AppSettings(
    val authMode: AuthMode = AuthMode.UNSET,
    val accountMeta: AccountVaultMeta? = null,
    val biometricEnabled: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val syncBackendType: SyncBackendType = SyncBackendType.SELF_HOSTED,
    val selfHostedUrl: String = DEFAULT_SELF_HOSTED_URL,
    val supabaseUrl: String = "",
    val supabaseAnonKey: String = "",
    val lastSyncTime: Long = 0L,
    val showKeyboardCueHint: Boolean = true,
    val readingSettings: ReadingSettings = ReadingSettings(),
    val webImagePastePreference: WebImagePastePreference = WebImagePastePreference.ASK
) {
    companion object {
        // Injected at build time from BETTERNOTES_SYNC_URL (CI secret/var) or local.properties (betternotes.syncUrl).
        // Defaults to empty string in open-source builds so private domains are never hardcoded in source control.
        val DEFAULT_SELF_HOSTED_URL: String
            get() = BuildConfig.DEFAULT_SYNC_URL
    }
}

class SettingsStore(
    private val context: Context,
    private val keyStoreManager: DeviceKeyStoreManager
) {
    val settingsFlow: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        val mode = prefs[KEY_AUTH_MODE]?.let { runCatching { AuthMode.valueOf(it) }.getOrNull() }
            ?: AuthMode.UNSET
        val userId = prefs[KEY_USER_ID]
        val email = prefs[KEY_EMAIL]
        val storedToken = prefs[KEY_SESSION_TOKEN]
        val token = storedToken?.let { keyStoreManager.decryptLocalSecret(it) }
        val refreshToken = prefs[KEY_REFRESH_TOKEN]?.let { keyStoreManager.decryptLocalSecret(it) }.orEmpty()
        val salt = prefs[KEY_KDF_SALT]
        val iterations = prefs[KEY_KDF_ITERATIONS] ?: 310_000
        val encKey = prefs[KEY_ENC_VAULT_KEY]
        val keyIv = prefs[KEY_VAULT_KEY_IV]
        val recEncKey = prefs[KEY_REC_ENC_VAULT_KEY] ?: ""
        val recIv = prefs[KEY_REC_KEY_IV] ?: ""

        val accountMeta = if (
            mode == AuthMode.ACCOUNT &&
            !userId.isNullOrBlank() &&
            !email.isNullOrBlank() &&
            !token.isNullOrBlank() &&
            !salt.isNullOrBlank() &&
            !encKey.isNullOrBlank() &&
            !keyIv.isNullOrBlank()
        ) {
            AccountVaultMeta(
                userId = userId,
                email = email,
                sessionToken = token,
                refreshToken = refreshToken,
                kdfSalt = salt,
                kdfIterations = iterations,
                encryptedVaultKey = encKey,
                vaultKeyIv = keyIv,
                recoveryEncryptedVaultKey = recEncKey,
                recoveryKeyIv = recIv
            )
        } else {
            null
        }

        AppSettings(
            authMode = mode,
            accountMeta = accountMeta,
            biometricEnabled = prefs[KEY_BIOMETRIC_ENABLED] ?: false,
            themePreference = prefs[KEY_THEME]?.let {
                runCatching { ThemePreference.valueOf(it) }.getOrNull()
            } ?: ThemePreference.SYSTEM,
            syncBackendType = prefs[KEY_SYNC_BACKEND]?.let {
                runCatching { SyncBackendType.valueOf(it) }.getOrNull()
            } ?: SyncBackendType.SELF_HOSTED,
            selfHostedUrl = prefs[KEY_SELF_HOSTED_URL] ?: AppSettings.DEFAULT_SELF_HOSTED_URL,
            supabaseUrl = prefs[KEY_SUPABASE_URL] ?: "",
            supabaseAnonKey = prefs[KEY_SUPABASE_ANON_KEY] ?: "",
            lastSyncTime = prefs[KEY_LAST_SYNC_TIME] ?: 0L,
            showKeyboardCueHint = prefs[KEY_SHOW_CUE_HINT] ?: true,
            readingSettings = ReadingSettings(
                warmth = (prefs[KEY_READING_WARMTH] ?: 0.55f).coerceIn(0f, 1f),
                textScale = (prefs[KEY_READING_TEXT_SCALE] ?: 1.0f).coerceIn(0.85f, 1.40f),
                textureEnabled = prefs[KEY_READING_TEXTURE_ENABLED] ?: true,
                textureIntensity = (prefs[KEY_READING_TEXTURE_INTENSITY] ?: 0.55f).coerceIn(0.15f, 1.0f)
            ),
            webImagePastePreference = prefs[KEY_WEB_IMAGE_PASTE_PREF]?.let {
                runCatching { WebImagePastePreference.valueOf(it) }.getOrNull()
            } ?: WebImagePastePreference.ASK
        )
    }

    suspend fun current(): AppSettings = settingsFlow.first()

    /**
     * Migrates any pre-hardening plaintext session token in DataStore to Keystore-wrapped storage.
     */
    suspend fun migratePlaintextTokensIfNeeded() {
        context.dataStore.edit { prefs ->
            val rawToken = prefs[KEY_SESSION_TOKEN]
            if (!rawToken.isNullOrBlank() && !keyStoreManager.isEncryptedLocalSecret(rawToken)) {
                prefs[KEY_SESSION_TOKEN] = keyStoreManager.encryptLocalSecret(rawToken)
            }
            val rawRefresh = prefs[KEY_REFRESH_TOKEN]
            if (!rawRefresh.isNullOrBlank() && !keyStoreManager.isEncryptedLocalSecret(rawRefresh)) {
                prefs[KEY_REFRESH_TOKEN] = keyStoreManager.encryptLocalSecret(rawRefresh)
            }
        }
    }

    suspend fun setDeviceOnlyMode() {
        context.dataStore.edit { prefs ->
            prefs[KEY_AUTH_MODE] = AuthMode.DEVICE_ONLY.name
        }
    }

    suspend fun saveAccountSession(meta: AccountVaultMeta) {
        val encToken = keyStoreManager.encryptLocalSecret(meta.sessionToken)
        val encRefresh = if (meta.refreshToken.isNotBlank()) {
            keyStoreManager.encryptLocalSecret(meta.refreshToken)
        } else ""
        context.dataStore.edit { prefs ->
            prefs[KEY_AUTH_MODE] = AuthMode.ACCOUNT.name
            prefs[KEY_USER_ID] = meta.userId
            prefs[KEY_EMAIL] = meta.email
            prefs[KEY_SESSION_TOKEN] = encToken
            if (encRefresh.isNotBlank()) {
                prefs[KEY_REFRESH_TOKEN] = encRefresh
            } else {
                prefs.remove(KEY_REFRESH_TOKEN)
            }
            prefs[KEY_KDF_SALT] = meta.kdfSalt
            prefs[KEY_KDF_ITERATIONS] = meta.kdfIterations
            prefs[KEY_ENC_VAULT_KEY] = meta.encryptedVaultKey
            prefs[KEY_VAULT_KEY_IV] = meta.vaultKeyIv
            prefs[KEY_REC_ENC_VAULT_KEY] = meta.recoveryEncryptedVaultKey
            prefs[KEY_REC_KEY_IV] = meta.recoveryKeyIv
        }
    }

    suspend fun updateSessionTokens(sessionToken: String, refreshToken: String) {
        val encToken = keyStoreManager.encryptLocalSecret(sessionToken)
        val encRefresh = if (refreshToken.isNotBlank()) {
            keyStoreManager.encryptLocalSecret(refreshToken)
        } else ""
        context.dataStore.edit { prefs ->
            prefs[KEY_SESSION_TOKEN] = encToken
            if (encRefresh.isNotBlank()) {
                prefs[KEY_REFRESH_TOKEN] = encRefresh
            }
        }
    }

    suspend fun clearAccountToWelcome() {
        context.dataStore.edit { prefs ->
            prefs[KEY_AUTH_MODE] = AuthMode.UNSET.name
            prefs.remove(KEY_USER_ID)
            prefs.remove(KEY_EMAIL)
            prefs.remove(KEY_SESSION_TOKEN)
            prefs.remove(KEY_REFRESH_TOKEN)
            prefs.remove(KEY_KDF_SALT)
            prefs.remove(KEY_KDF_ITERATIONS)
            prefs.remove(KEY_ENC_VAULT_KEY)
            prefs.remove(KEY_VAULT_KEY_IV)
            prefs.remove(KEY_REC_ENC_VAULT_KEY)
            prefs.remove(KEY_REC_KEY_IV)
            prefs[KEY_BIOMETRIC_ENABLED] = false
            prefs[KEY_LAST_SYNC_TIME] = 0L
        }
    }

    suspend fun setBiometricEnabled(enabled: Boolean) {
        context.dataStore.edit { prefs ->
            prefs[KEY_BIOMETRIC_ENABLED] = enabled
        }
    }

    suspend fun setThemePreference(pref: ThemePreference) {
        context.dataStore.edit { prefs ->
            prefs[KEY_THEME] = pref.name
        }
    }

    suspend fun setSyncBackendConfig(
        backendType: SyncBackendType,
        selfHostedUrl: String,
        supabaseUrl: String,
        supabaseAnonKey: String
    ) {
        context.dataStore.edit { prefs ->
            prefs[KEY_SYNC_BACKEND] = backendType.name
            prefs[KEY_SELF_HOSTED_URL] = selfHostedUrl.trim().trimEnd('/')
            prefs[KEY_SUPABASE_URL] = supabaseUrl.trim().trimEnd('/')
            prefs[KEY_SUPABASE_ANON_KEY] = supabaseAnonKey.trim()
        }
    }

    suspend fun setLastSyncTime(timeMs: Long) {
        context.dataStore.edit { prefs ->
            prefs[KEY_LAST_SYNC_TIME] = timeMs
        }
    }

    suspend fun dismissKeyboardCueHint() {
        context.dataStore.edit { prefs ->
            prefs[KEY_SHOW_CUE_HINT] = false
        }
    }

    suspend fun setReadingSettings(reading: ReadingSettings) {
        context.dataStore.edit { prefs ->
            prefs[KEY_READING_WARMTH] = reading.warmth.coerceIn(0f, 1f)
            prefs[KEY_READING_TEXT_SCALE] = reading.textScale.coerceIn(0.85f, 1.40f)
            prefs[KEY_READING_TEXTURE_ENABLED] = reading.textureEnabled
            prefs[KEY_READING_TEXTURE_INTENSITY] = reading.textureIntensity.coerceIn(0.15f, 1.0f)
        }
    }

    suspend fun setWebImagePastePreference(pref: WebImagePastePreference) {
        context.dataStore.edit { prefs ->
            prefs[KEY_WEB_IMAGE_PASTE_PREF] = pref.name
        }
    }

    companion object {
        private val KEY_AUTH_MODE = stringPreferencesKey("auth_mode")
        private val KEY_USER_ID = stringPreferencesKey("user_id")
        private val KEY_EMAIL = stringPreferencesKey("email")
        private val KEY_SESSION_TOKEN = stringPreferencesKey("session_token")
        private val KEY_REFRESH_TOKEN = stringPreferencesKey("refresh_token")
        private val KEY_KDF_SALT = stringPreferencesKey("kdf_salt")
        private val KEY_KDF_ITERATIONS = intPreferencesKey("kdf_iterations")
        private val KEY_ENC_VAULT_KEY = stringPreferencesKey("enc_vault_key")
        private val KEY_VAULT_KEY_IV = stringPreferencesKey("vault_key_iv")
        private val KEY_REC_ENC_VAULT_KEY = stringPreferencesKey("rec_enc_vault_key")
        private val KEY_REC_KEY_IV = stringPreferencesKey("rec_key_iv")
        private val KEY_BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
        private val KEY_THEME = stringPreferencesKey("theme_preference")
        private val KEY_SYNC_BACKEND = stringPreferencesKey("sync_backend_type")
        private val KEY_SELF_HOSTED_URL = stringPreferencesKey("self_hosted_url")
        private val KEY_SUPABASE_URL = stringPreferencesKey("supabase_url")
        private val KEY_SUPABASE_ANON_KEY = stringPreferencesKey("supabase_anon_key")
        private val KEY_LAST_SYNC_TIME = longPreferencesKey("last_sync_time")
        private val KEY_SHOW_CUE_HINT = booleanPreferencesKey("show_keyboard_cue_hint")
        private val KEY_READING_WARMTH = floatPreferencesKey("reading_warmth")
        private val KEY_READING_TEXT_SCALE = floatPreferencesKey("reading_text_scale")
        private val KEY_READING_TEXTURE_ENABLED = booleanPreferencesKey("reading_texture_enabled")
        private val KEY_READING_TEXTURE_INTENSITY = floatPreferencesKey("reading_texture_intensity")
        private val KEY_WEB_IMAGE_PASTE_PREF = stringPreferencesKey("web_image_paste_pref")
    }
}
