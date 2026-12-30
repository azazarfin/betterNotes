package com.betternotes.app.data.crypto

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.core.content.edit
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore manager with strictly separated keys:
 * 1) [DEVICE_KEYSTORE_ALIAS]: protects local-only ("Skip") notes and session tokens at rest.
 * 2) [BIOMETRIC_KEYSTORE_ALIAS]: user-authentication-required key bound to BiometricPrompt.CryptoObject
 *    (strong biometrics only) so the wrapped Master Vault Key cannot be decrypted without hardware auth.
 */
class DeviceKeyStoreManager(context: Context) {
    private val prefs by lazy {
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getOrCreateDeviceOnlyKey(): ByteArray {
        val wrapped = prefs.getString(KEY_DEVICE_WRAPPED, null)
        val iv = prefs.getString(KEY_DEVICE_IV, null)
        if (wrapped != null && iv != null) {
            // Never silently overwrite an existing wrapped device key on transient Keystore errors;
            // doing so would permanently brick decryption of all local-only notes.
            return unwrapWithDeviceKeystore(wrapped, iv)
        }
        return createAndStoreDeviceKey()
    }

    private fun createAndStoreDeviceKey(): ByteArray {
        val rawKey = VaultCrypto.generateRandomKey()
        val blob = wrapWithDeviceKeystore(rawKey)
        prefs.edit {
            putString(KEY_DEVICE_WRAPPED, blob.ciphertextBase64)
            putString(KEY_DEVICE_IV, blob.ivBase64)
        }
        return rawKey
    }

    /**
     * Encrypts small local secrets (e.g. cloud session/refresh tokens) using the device Keystore key
     * so they never sit in plaintext in DataStore.
     */
    fun encryptLocalSecret(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        val blob = wrapWithDeviceKeystore(plaintext.toByteArray(StandardCharsets.UTF_8))
        return "$SECRET_PREFIX${blob.ivBase64}:${blob.ciphertextBase64}"
    }

    /**
     * Decrypts a secret produced by [encryptLocalSecret]. Returns legacy unprefixed plaintext as-is
     * so existing installs upgrade seamlessly without forcing sign-out.
     */
    fun decryptLocalSecret(stored: String): String {
        if (stored.isEmpty()) return ""
        if (!stored.startsWith(SECRET_PREFIX)) return stored
        val payload = stored.removePrefix(SECRET_PREFIX)
        val sep = payload.indexOf(':')
        if (sep <= 0 || sep >= payload.lastIndex) return ""
        val iv = payload.substring(0, sep)
        val ct = payload.substring(sep + 1)
        return runCatching {
            String(unwrapWithDeviceKeystore(ct, iv), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    fun isEncryptedLocalSecret(stored: String): Boolean = stored.startsWith(SECRET_PREFIX)

    /**
     * Prepares an AES-256-GCM ENCRYPT cipher backed by a biometric-auth-required Keystore key
     * for [androidx.biometric.BiometricPrompt.CryptoObject].
     */
    fun createBiometricEncryptCipher(): Cipher {
        val secretKey = recreateBiometricKeystoreAesKey()
        return Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, secretKey)
        }
    }

    /**
     * Prepares an AES-256-GCM DECRYPT cipher backed by the biometric-auth-required Keystore key
     * for [androidx.biometric.BiometricPrompt.CryptoObject]. Returns null if no v2 biometric key
     * is enrolled or if new biometrics invalidated the key.
     */
    fun createBiometricDecryptCipher(): Cipher? {
        val ivB64 = prefs.getString(KEY_BIO_VAULT_IV_V2, null) ?: return null
        if (!prefs.contains(KEY_BIO_VAULT_WRAPPED_V2)) return null
        val secretKey = getExistingBiometricKeystoreAesKey() ?: run {
            clearBiometricVaultKey()
            return null
        }
        return try {
            val iv = Base64.getDecoder().decode(ivB64)
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            clearBiometricVaultKey()
            null
        } catch (_: Exception) {
            null
        }
    }

    fun saveBiometricVaultKey(vaultKey: ByteArray, authenticatedCipher: Cipher) {
        val encrypted = authenticatedCipher.doFinal(vaultKey)
        val iv = authenticatedCipher.iv
        prefs.edit {
            putString(KEY_BIO_VAULT_WRAPPED_V2, Base64.getEncoder().encodeToString(encrypted))
            putString(KEY_BIO_VAULT_IV_V2, Base64.getEncoder().encodeToString(iv))
            // Purge any legacy v1 unauthenticated biometric wrap
            remove(KEY_BIO_VAULT_WRAPPED_LEGACY)
            remove(KEY_BIO_VAULT_IV_LEGACY)
        }
    }

    fun loadBiometricVaultKey(authenticatedCipher: Cipher): ByteArray? {
        val wrapped = prefs.getString(KEY_BIO_VAULT_WRAPPED_V2, null) ?: return null
        return runCatching {
            authenticatedCipher.doFinal(Base64.getDecoder().decode(wrapped))
        }.getOrNull()
    }

    fun hasBiometricVaultKey(): Boolean {
        // Drop legacy v1 unauthenticated biometric wrap if present
        if (prefs.contains(KEY_BIO_VAULT_WRAPPED_LEGACY)) {
            prefs.edit {
                remove(KEY_BIO_VAULT_WRAPPED_LEGACY)
                remove(KEY_BIO_VAULT_IV_LEGACY)
            }
        }
        return prefs.contains(KEY_BIO_VAULT_WRAPPED_V2) &&
            prefs.contains(KEY_BIO_VAULT_IV_V2) &&
            getExistingBiometricKeystoreAesKey() != null
    }

    fun clearBiometricVaultKey() {
        prefs.edit {
            remove(KEY_BIO_VAULT_WRAPPED_V2)
            remove(KEY_BIO_VAULT_IV_V2)
            remove(KEY_BIO_VAULT_WRAPPED_LEGACY)
            remove(KEY_BIO_VAULT_IV_LEGACY)
        }
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            if (ks.containsAlias(BIOMETRIC_KEYSTORE_ALIAS)) {
                ks.deleteEntry(BIOMETRIC_KEYSTORE_ALIAS)
            }
        }
    }

    private fun getOrCreateDeviceKeystoreAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(DEVICE_KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            DEVICE_KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun getExistingBiometricKeystoreAesKey(): SecretKey? = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(BIOMETRIC_KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }.getOrNull()

    private fun recreateBiometricKeystoreAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (ks.containsAlias(BIOMETRIC_KEYSTORE_ALIAS)) {
            ks.deleteEntry(BIOMETRIC_KEYSTORE_ALIAS)
        }
        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val builder = KeyGenParameterSpec.Builder(
            BIOMETRIC_KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }
        keyGen.init(builder.build())
        return keyGen.generateKey()
    }

    private fun wrapWithDeviceKeystore(rawBytes: ByteArray): EncryptedBlob {
        val secretKey = getOrCreateDeviceKeystoreAesKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(rawBytes)
        return EncryptedBlob(
            ciphertextBase64 = Base64.getEncoder().encodeToString(encrypted),
            ivBase64 = Base64.getEncoder().encodeToString(cipher.iv)
        )
    }

    private fun unwrapWithDeviceKeystore(ciphertextBase64: String, ivBase64: String): ByteArray {
        val secretKey = getOrCreateDeviceKeystoreAesKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = Base64.getDecoder().decode(ivBase64)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(Base64.getDecoder().decode(ciphertextBase64))
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val DEVICE_KEYSTORE_ALIAS = "BetterNotesDeviceMasterKeyV1"
        private const val BIOMETRIC_KEYSTORE_ALIAS = "BetterNotesBiometricVaultKeyV2"
        private const val PREFS_NAME = "betternotes_keystore_vault"
        private const val KEY_DEVICE_WRAPPED = "device_key_wrapped"
        private const val KEY_DEVICE_IV = "device_key_iv"
        private const val KEY_BIO_VAULT_WRAPPED_LEGACY = "bio_vault_wrapped"
        private const val KEY_BIO_VAULT_IV_LEGACY = "bio_vault_iv"
        private const val KEY_BIO_VAULT_WRAPPED_V2 = "bio_vault_wrapped_v2"
        private const val KEY_BIO_VAULT_IV_V2 = "bio_vault_iv_v2"
        private const val SECRET_PREFIX = "ks1:"
    }
}
