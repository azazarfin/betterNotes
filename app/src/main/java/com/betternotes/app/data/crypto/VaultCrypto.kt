package com.betternotes.app.data.crypto

import java.nio.charset.StandardCharsets
import java.security.SecureRandom
import java.util.Arrays
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class EncryptedBlob(
    val ciphertextBase64: String,
    val ivBase64: String
)

data class DerivedPasswordKeys(
    val authKeyBase64: String,
    val wrapKey: ByteArray
)

data class DerivedRecoveryKeys(
    val recoveryVerifierBase64: String,
    val recoveryWrapKey: ByteArray
)

data class NewVaultBundle(
    val vaultKey: ByteArray,
    val kdfSaltBase64: String,
    val kdfIterations: Int,
    val authKeyBase64: String,
    val encryptedVaultKeyBase64: String,
    val vaultKeyIvBase64: String,
    val recoveryKeyFormatted: String,
    val recoveryEncryptedVaultKeyBase64: String,
    val recoveryKeyIvBase64: String,
    val recoveryVerifierBase64: String
)

/**
 * Zero-knowledge client-side cryptography for BetterNotes.
 *
 * - Passwords and encryption keys never leave the device.
 * - Master Vault Key (MVK) is a random 256-bit AES key wrapped twice:
 *     1) by a key derived from the owner's password (PBKDF2-HMAC-SHA256, 310,000 iterations)
 *     2) by a key derived from a human-friendly one-time Recovery Key
 * - Every note and folder payload is individually encrypted using AES-256-GCM with a unique
 *   96-bit IV and Associated Authenticated Data (AAD).
 */
object VaultCrypto {
    const val DEFAULT_KDF_ITERATIONS = 310_000
    const val RECOVERY_KDF_ITERATIONS = 150_000
    const val MIN_KDF_ITERATIONS = 100_000
    const val MAX_KDF_ITERATIONS = 2_000_000
    const val MIN_NEW_PASSWORD_LENGTH = 10
    private const val AES_KEY_BYTES = 32
    private const val GCM_IV_BYTES = 12
    private const val GCM_TAG_BITS = 128
    private const val SALT_BYTES = 16

    // 32-character unambiguous alphabet (no 0, 1, I, O)
    private const val RECOVERY_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private val secureRandom = SecureRandom()

    fun validateServerKdfIterations(iterations: Int): Int {
        require(iterations in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
            "Server returned unsafe encryption parameters (KDF iterations: $iterations)."
        }
        return iterations
    }

    fun generateSaltBase64(): String {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        return Base64.getEncoder().encodeToString(salt)
    }

    fun generateRandomKey(): ByteArray {
        val key = ByteArray(AES_KEY_BYTES)
        secureRandom.nextBytes(key)
        return key
    }

    fun generateRecoveryKey(): String {
        val chars = CharArray(32) {
            RECOVERY_ALPHABET[secureRandom.nextInt(RECOVERY_ALPHABET.length)]
        }
        return try {
            (0 until 32 step 4).joinToString("-") { idx ->
                String(chars, idx, 4)
            }
        } finally {
            Arrays.fill(chars, '\u0000')
        }
    }

    fun normalizeRecoveryKey(raw: String): String =
        raw.uppercase()
            .replace("-", "")
            .replace(" ", "")
            .replace("\n", "")
            .trim()

    fun derivePasswordKeys(
        password: String,
        saltBase64: String,
        iterations: Int = DEFAULT_KDF_ITERATIONS
    ): DerivedPasswordKeys {
        require(iterations in 1..MAX_KDF_ITERATIONS) { "Invalid KDF iteration count." }
        val salt = Base64.getDecoder().decode(saltBase64)
        val master = pbkdf2(password, salt, iterations)
        return try {
            val authKey = hmacSha256(master, "betternotes-auth-v1")
            val wrapKey = hmacSha256(master, "betternotes-wrap-v1")
            val authKeyB64 = try {
                Base64.getEncoder().encodeToString(authKey)
            } finally {
                Arrays.fill(authKey, 0.toByte())
            }
            DerivedPasswordKeys(
                authKeyBase64 = authKeyB64,
                wrapKey = wrapKey
            )
        } finally {
            Arrays.fill(master, 0.toByte())
        }
    }

    fun deriveRecoveryKeys(
        recoveryKey: String,
        saltBase64: String
    ): DerivedRecoveryKeys {
        val normalized = normalizeRecoveryKey(recoveryKey)
        val salt = Base64.getDecoder().decode(saltBase64)
        val master = pbkdf2(normalized, salt, RECOVERY_KDF_ITERATIONS)
        return try {
            val verifier = hmacSha256(master, "betternotes-recovery-auth-v1")
            val wrapKey = hmacSha256(master, "betternotes-recovery-wrap-v1")
            val verifierB64 = try {
                Base64.getEncoder().encodeToString(verifier)
            } finally {
                Arrays.fill(verifier, 0.toByte())
            }
            DerivedRecoveryKeys(
                recoveryVerifierBase64 = verifierB64,
                recoveryWrapKey = wrapKey
            )
        } finally {
            Arrays.fill(master, 0.toByte())
        }
    }

    fun createNewVaultBundle(
        password: String,
        iterations: Int = DEFAULT_KDF_ITERATIONS
    ): NewVaultBundle {
        val vaultKey = generateRandomKey()
        val saltBase64 = generateSaltBase64()
        val recoveryKey = generateRecoveryKey()

        val passwordKeys = derivePasswordKeys(password, saltBase64, iterations)
        val recoveryKeys = deriveRecoveryKeys(recoveryKey, saltBase64)
        return try {
            val wrappedByPassword = encryptBytes(vaultKey, passwordKeys.wrapKey, "vault-key-password")
            val wrappedByRecovery = encryptBytes(vaultKey, recoveryKeys.recoveryWrapKey, "vault-key-recovery")

            NewVaultBundle(
                vaultKey = vaultKey,
                kdfSaltBase64 = saltBase64,
                kdfIterations = iterations,
                authKeyBase64 = passwordKeys.authKeyBase64,
                encryptedVaultKeyBase64 = wrappedByPassword.ciphertextBase64,
                vaultKeyIvBase64 = wrappedByPassword.ivBase64,
                recoveryKeyFormatted = recoveryKey,
                recoveryEncryptedVaultKeyBase64 = wrappedByRecovery.ciphertextBase64,
                recoveryKeyIvBase64 = wrappedByRecovery.ivBase64,
                recoveryVerifierBase64 = recoveryKeys.recoveryVerifierBase64
            )
        } finally {
            Arrays.fill(passwordKeys.wrapKey, 0.toByte())
            Arrays.fill(recoveryKeys.recoveryWrapKey, 0.toByte())
        }
    }

    fun unwrapVaultKeyWithPassword(
        password: String,
        saltBase64: String,
        iterations: Int,
        encryptedVaultKeyBase64: String,
        vaultKeyIvBase64: String
    ): ByteArray {
        val keys = derivePasswordKeys(password, saltBase64, iterations)
        return try {
            decryptBytes(
                ciphertextBase64 = encryptedVaultKeyBase64,
                ivBase64 = vaultKeyIvBase64,
                key = keys.wrapKey,
                aad = "vault-key-password"
            )
        } finally {
            Arrays.fill(keys.wrapKey, 0.toByte())
        }
    }

    fun unwrapVaultKeyWithRecoveryKey(
        recoveryKey: String,
        saltBase64: String,
        recoveryEncryptedVaultKeyBase64: String,
        recoveryKeyIvBase64: String
    ): Pair<ByteArray, String> {
        val keys = deriveRecoveryKeys(recoveryKey, saltBase64)
        return try {
            val mvk = decryptBytes(
                ciphertextBase64 = recoveryEncryptedVaultKeyBase64,
                ivBase64 = recoveryKeyIvBase64,
                key = keys.recoveryWrapKey,
                aad = "vault-key-recovery"
            )
            mvk to keys.recoveryVerifierBase64
        } finally {
            Arrays.fill(keys.recoveryWrapKey, 0.toByte())
        }
    }

    fun encryptString(plaintext: String, key: ByteArray, aad: String = ""): EncryptedBlob =
        encryptBytes(plaintext.toByteArray(StandardCharsets.UTF_8), key, aad)

    fun decryptString(ciphertextBase64: String, ivBase64: String, key: ByteArray, aad: String = ""): String =
        String(decryptBytes(ciphertextBase64, ivBase64, key, aad), StandardCharsets.UTF_8)

    fun encryptBytes(plainBytes: ByteArray, key: ByteArray, aad: String = ""): EncryptedBlob {
        val iv = ByteArray(GCM_IV_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(key, "AES")
        cipher.init(Cipher.ENCRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        }
        val encrypted = cipher.doFinal(plainBytes)
        return EncryptedBlob(
            ciphertextBase64 = Base64.getEncoder().encodeToString(encrypted),
            ivBase64 = Base64.getEncoder().encodeToString(iv)
        )
    }

    fun decryptBytes(
        ciphertextBase64: String,
        ivBase64: String,
        key: ByteArray,
        aad: String = ""
    ): ByteArray {
        val cipherBytes = Base64.getDecoder().decode(ciphertextBase64)
        val iv = Base64.getDecoder().decode(ivBase64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        val keySpec = SecretKeySpec(key, "AES")
        cipher.init(Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(GCM_TAG_BITS, iv))
        if (aad.isNotEmpty()) {
            cipher.updateAAD(aad.toByteArray(StandardCharsets.UTF_8))
        }
        return cipher.doFinal(cipherBytes)
    }

    private fun pbkdf2(secret: String, salt: ByteArray, iterations: Int): ByteArray {
        val chars = secret.toCharArray()
        val spec = PBEKeySpec(chars, salt, iterations, AES_KEY_BYTES * 8)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
            Arrays.fill(chars, '\u0000')
        }
    }

    private fun hmacSha256(key: ByteArray, message: String): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        return mac.doFinal(message.toByteArray(StandardCharsets.UTF_8))
    }
}
