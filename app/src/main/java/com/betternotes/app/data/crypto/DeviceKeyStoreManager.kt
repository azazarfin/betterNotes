package com.betternotes.app.data.crypto

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore manager used for:
 * 1) Protecting local-only ("Skip") notes at rest on the device.
 * 2) Storing an encrypted copy of the user's Master Vault Key (MVK) when
 *    fingerprint / biometric quick-unlock is enabled.
 */
class DeviceKeyStoreManager(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOrCreateDeviceOnlyKey(): ByteArray {
        val wrapped = prefs.getString(KEY_DEVICE_WRAPPED, null)
        val iv = prefs.getString(KEY_DEVICE_IV, null)
        if (wrapped != null && iv != null) {
            return runCatching { unwrapWithKeystore(wrapped, iv) }.getOrElse {
                createAndStoreDeviceKey()
            }
        }
        return createAndStoreDeviceKey()
    }

    private fun createAndStoreDeviceKey(): ByteArray {
        val rawKey = VaultCrypto.generateRandomKey()
        val blob = wrapWithKeystore(rawKey)
        prefs.edit()
            .putString(KEY_DEVICE_WRAPPED, blob.ciphertextBase64)
            .putString(KEY_DEVICE_IV, blob.ivBase64)
            .apply()
        return rawKey
    }

    fun saveBiometricVaultKey(vaultKey: ByteArray) {
        val blob = wrapWithKeystore(vaultKey)
        prefs.edit()
            .putString(KEY_BIO_VAULT_WRAPPED, blob.ciphertextBase64)
            .putString(KEY_BIO_VAULT_IV, blob.ivBase64)
            .apply()
    }

    fun loadBiometricVaultKey(): ByteArray? {
        val wrapped = prefs.getString(KEY_BIO_VAULT_WRAPPED, null) ?: return null
        val iv = prefs.getString(KEY_BIO_VAULT_IV, null) ?: return null
        return runCatching { unwrapWithKeystore(wrapped, iv) }.getOrNull()
    }

    fun hasBiometricVaultKey(): Boolean =
        prefs.contains(KEY_BIO_VAULT_WRAPPED) && prefs.contains(KEY_BIO_VAULT_IV)

    fun clearBiometricVaultKey() {
        prefs.edit()
            .remove(KEY_BIO_VAULT_WRAPPED)
            .remove(KEY_BIO_VAULT_IV)
            .apply()
    }

    private fun getOrCreateKeystoreAesKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getEntry(KEYSTORE_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun wrapWithKeystore(rawBytes: ByteArray): EncryptedBlob {
        val secretKey = getOrCreateKeystoreAesKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val encrypted = cipher.doFinal(rawBytes)
        return EncryptedBlob(
            ciphertextBase64 = Base64.getEncoder().encodeToString(encrypted),
            ivBase64 = Base64.getEncoder().encodeToString(cipher.iv)
        )
    }

    private fun unwrapWithKeystore(ciphertextBase64: String, ivBase64: String): ByteArray {
        val secretKey = getOrCreateKeystoreAesKey()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val iv = Base64.getDecoder().decode(ivBase64)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, GCMParameterSpec(128, iv))
        return cipher.doFinal(Base64.getDecoder().decode(ciphertextBase64))
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "BetterNotesDeviceMasterKeyV1"
        private const val PREFS_NAME = "betternotes_keystore_vault"
        private const val KEY_DEVICE_WRAPPED = "device_key_wrapped"
        private const val KEY_DEVICE_IV = "device_key_iv"
        private const val KEY_BIO_VAULT_WRAPPED = "bio_vault_wrapped"
        private const val KEY_BIO_VAULT_IV = "bio_vault_iv"
    }
}
