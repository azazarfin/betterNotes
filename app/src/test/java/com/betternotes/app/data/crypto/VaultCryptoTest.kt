package com.betternotes.app.data.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class VaultCryptoTest {

    @Test
    fun createVaultEncryptAndDecryptWithOwnerPassword() {
        val bundle = VaultCrypto.createNewVaultBundle("MySecretPass123!", iterations = 10_000)

        // Password unwraps the exact same Master Vault Key
        val unwrapped = VaultCrypto.unwrapVaultKeyWithPassword(
            password = "MySecretPass123!",
            saltBase64 = bundle.kdfSaltBase64,
            iterations = bundle.kdfIterations,
            encryptedVaultKeyBase64 = bundle.encryptedVaultKeyBase64,
            vaultKeyIvBase64 = bundle.vaultKeyIvBase64
        )
        assertArrayEquals(bundle.vaultKey, unwrapped)

        // Encrypt & decrypt note JSON payload
        val plaintext = """{"title":"Private Diary","blocks":[{"type":"paragraph","text":"Only I can read this"}]}"""
        val blob = VaultCrypto.encryptString(plaintext, unwrapped, aad = "betternotes:note:abc")
        assertNotEquals(plaintext, blob.ciphertextBase64)

        val decrypted = VaultCrypto.decryptString(blob.ciphertextBase64, blob.ivBase64, unwrapped, aad = "betternotes:note:abc")
        assertEquals(plaintext, decrypted)
    }

    @Test
    fun wrongPasswordAndTamperedAadFailDecryption() {
        val bundle = VaultCrypto.createNewVaultBundle("CorrectHorseBattery", iterations = 10_000)

        try {
            VaultCrypto.unwrapVaultKeyWithPassword(
                password = "WrongPassword!",
                saltBase64 = bundle.kdfSaltBase64,
                iterations = bundle.kdfIterations,
                encryptedVaultKeyBase64 = bundle.encryptedVaultKeyBase64,
                vaultKeyIvBase64 = bundle.vaultKeyIvBase64
            )
            fail("Expected AEADBadTagException for wrong password")
        } catch (_: Exception) {
            // Expected
        }

        val blob = VaultCrypto.encryptString("Top secret", bundle.vaultKey, aad = "note:1")
        try {
            VaultCrypto.decryptString(blob.ciphertextBase64, blob.ivBase64, bundle.vaultKey, aad = "note:2")
            fail("Expected failure on tampered AAD")
        } catch (_: Exception) {
            // Expected
        }
    }

    @Test
    fun recoveryKeyUnwrapsVaultWhenPasswordIsForgotten() {
        val bundle = VaultCrypto.createNewVaultBundle("OldPassword123", iterations = 10_000)
        assertTrue(bundle.recoveryKeyFormatted.split("-").size == 8)

        // Simulate user typing lowercase with spaces instead of hyphens
        val messyUserInput = bundle.recoveryKeyFormatted.lowercase().replace("-", " ")
        val (recoveredMvk, verifier) = VaultCrypto.unwrapVaultKeyWithRecoveryKey(
            recoveryKey = messyUserInput,
            saltBase64 = bundle.kdfSaltBase64,
            recoveryEncryptedVaultKeyBase64 = bundle.recoveryEncryptedVaultKeyBase64,
            recoveryKeyIvBase64 = bundle.recoveryKeyIvBase64
        )
        assertArrayEquals(bundle.vaultKey, recoveredMvk)
        assertEquals(bundle.recoveryVerifierBase64, verifier)
    }
}
