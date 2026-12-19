package com.instaflow.hasyim56

import androidx.biometric.BiometricManager
import com.instaflow.hasyim56.core.security.BiometricCapability
import com.instaflow.hasyim56.core.security.BiometricCryptoVerifier
import com.instaflow.hasyim56.core.security.BiometricStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.ECGenParameterSpec

class BiometricAuthManagerTest {

    private fun generateEcP256KeyPair() =
        KeyPairGenerator.getInstance("EC").apply {
            initialize(ECGenParameterSpec("secp256r1"))
        }.generateKeyPair()

    @Test
    fun `valid ECDSA challenge signature verifies cleanly and blocks replay`() {
        val keyPair = generateEcP256KeyPair()
        val now = 1_000_000L
        val challenge = BiometricCryptoVerifier.generateChallenge(ttlMs = 60_000L, nowMs = now)

        val signer = Signature.getInstance(BiometricCryptoVerifier.SIGNATURE_ALGORITHM).apply {
            initSign(keyPair.private)
            update(challenge.nonce)
        }
        val signature = signer.sign()

        val first = BiometricCryptoVerifier.verifySignedChallenge(
            publicKey = keyPair.public,
            challenge = challenge,
            signatureBytes = signature,
            nowMs = now + 500L
        )
        assertTrue(first.isSuccess)
        assertTrue(challenge.isConsumed)

        // Single-use nonce must fail on replay attempt
        val replay = BiometricCryptoVerifier.verifySignedChallenge(
            publicKey = keyPair.public,
            challenge = challenge,
            signatureBytes = signature,
            nowMs = now + 600L
        )
        assertTrue(replay.isFailure)
    }

    @Test
    fun `expired challenge and tampered signature are rejected`() {
        val keyPair = generateEcP256KeyPair()
        val otherKeyPair = generateEcP256KeyPair()
        val now = 2_000_000L

        val expiredChallenge = BiometricCryptoVerifier.generateChallenge(ttlMs = 10_000L, nowMs = now)
        val sig = Signature.getInstance(BiometricCryptoVerifier.SIGNATURE_ALGORITHM).apply {
            initSign(keyPair.private)
            update(expiredChallenge.nonce)
        }.sign()

        val expiredRes = BiometricCryptoVerifier.verifySignedChallenge(
            publicKey = keyPair.public,
            challenge = expiredChallenge,
            signatureBytes = sig,
            nowMs = now + 15_000L
        )
        assertTrue(expiredRes.isFailure)

        val validChallenge = BiometricCryptoVerifier.generateChallenge(ttlMs = 60_000L, nowMs = now)
        val wrongKeySig = Signature.getInstance(BiometricCryptoVerifier.SIGNATURE_ALGORITHM).apply {
            initSign(otherKeyPair.private)
            update(validChallenge.nonce)
        }.sign()

        val wrongKeyRes = BiometricCryptoVerifier.verifySignedChallenge(
            publicKey = keyPair.public,
            challenge = validChallenge,
            signatureBytes = wrongKeySig,
            nowMs = now + 100L
        )
        assertTrue(wrongKeyRes.isFailure)
    }

    @Test
    fun `challenges produce unique 32 byte nonces`() {
        val c1 = BiometricCryptoVerifier.generateChallenge()
        val c2 = BiometricCryptoVerifier.generateChallenge()
        assertEquals(32, c1.nonce.size)
        assertEquals(32, c2.nonce.size)
        assertNotEquals(c1.id, c2.id)
        assertFalse(c1.nonce.contentEquals(c2.nonce))
    }

    @Test
    fun `biometric manager result mapping covers all hardware states`() {
        assertEquals(
            BiometricStatus.READY,
            BiometricCryptoVerifier.mapBiometricManagerResult(BiometricManager.BIOMETRIC_SUCCESS)
        )
        assertEquals(
            BiometricStatus.NONE_ENROLLED,
            BiometricCryptoVerifier.mapBiometricManagerResult(BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED)
        )
        assertEquals(
            BiometricStatus.NO_HARDWARE,
            BiometricCryptoVerifier.mapBiometricManagerResult(BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE)
        )
        assertEquals(
            BiometricStatus.HW_UNAVAILABLE,
            BiometricCryptoVerifier.mapBiometricManagerResult(BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE)
        )
        assertEquals(
            BiometricStatus.SECURITY_UPDATE_REQUIRED,
            BiometricCryptoVerifier.mapBiometricManagerResult(BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED)
        )

        val fallbackOnly = BiometricCapability(
            strongStatus = BiometricStatus.NONE_ENROLLED,
            deviceCredentialAvailable = true
        )
        assertFalse(fallbackOnly.canUseBiometric)
        assertTrue(fallbackOnly.canAuthenticateAny)
    }
}
