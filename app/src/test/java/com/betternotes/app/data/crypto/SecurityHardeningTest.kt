package com.betternotes.app.data.crypto

import com.betternotes.app.domain.io.WebImageDownloader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.InetAddress

class SecurityHardeningTest {

    @Test
    fun kdfIterationBoundsRejectDowngradeAndDosValues() {
        assertEquals(310_000, VaultCrypto.validateServerKdfIterations(310_000))
        assertEquals(VaultCrypto.MIN_KDF_ITERATIONS, VaultCrypto.validateServerKdfIterations(VaultCrypto.MIN_KDF_ITERATIONS))
        assertEquals(VaultCrypto.MAX_KDF_ITERATIONS, VaultCrypto.validateServerKdfIterations(VaultCrypto.MAX_KDF_ITERATIONS))

        val invalidValues = listOf(-1, 0, 1, 1_000, 99_999, 2_000_001, Int.MAX_VALUE)
        for (bad in invalidValues) {
            try {
                VaultCrypto.validateServerKdfIterations(bad)
                fail("Expected IllegalArgumentException for kdfIterations=$bad")
            } catch (_: IllegalArgumentException) {
                // Expected
            }
        }
    }

    @Test
    fun ssrfFilterBlocksLoopbackPrivateLinkLocalAndCgnatAddresses() {
        val blockedIps = listOf(
            "127.0.0.1",
            "127.0.1.1",
            "10.0.0.1",
            "10.0.2.2",
            "172.16.0.1",
            "192.168.1.1",
            "192.168.240.1",
            "169.254.169.254",
            "100.64.0.1",
            "0.0.0.0",
            "224.0.0.1",
            "::1",
            "fe80::1",
            "fc00::1",
            "fd12:3456:789a::1"
        )
        for (ip in blockedIps) {
            val addr = InetAddress.getByName(ip)
            assertTrue("Expected $ip to be blocked", WebImageDownloader.isDisallowedAddress(addr))
        }

        val allowedIps = listOf(
            "8.8.8.8",
            "1.1.1.1",
            "104.18.32.7",
            "2606:4700:4700::1111"
        )
        for (ip in allowedIps) {
            val addr = InetAddress.getByName(ip)
            assertFalse("Expected public IP $ip to be allowed", WebImageDownloader.isDisallowedAddress(addr))
        }
    }
}
