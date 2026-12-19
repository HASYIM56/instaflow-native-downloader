package com.instaflow.hasyim56.core.security

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.instaflow.hasyim56.core.logging.InstaFlowLog
import java.security.InvalidKeyException
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

enum class BiometricStatus {
    READY,
    NONE_ENROLLED,
    NO_HARDWARE,
    HW_UNAVAILABLE,
    SECURITY_UPDATE_REQUIRED,
    UNAVAILABLE
}

data class BiometricCapability(
    val strongStatus: BiometricStatus,
    val deviceCredentialAvailable: Boolean
) {
    val canUseBiometric: Boolean
        get() = strongStatus == BiometricStatus.READY

    val canAuthenticateAny: Boolean
        get() = canUseBiometric || deviceCredentialAvailable
}

class BiometricChallenge(
    val id: String = UUID.randomUUID().toString(),
    val nonce: ByteArray,
    val issuedAtMs: Long,
    val expiresAtMs: Long
) {
    private val consumed = AtomicBoolean(false)

    val isConsumed: Boolean
        get() = consumed.get()

    fun tryConsume(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (nowMs > expiresAtMs) return false
        return consumed.compareAndSet(false, true)
    }
}

/**
 * Pure cryptographic verification helper kept separate from Android framework calls
 * so challenge generation, replay protection, and ECDSA verification remain 100% unit-testable.
 */
object BiometricCryptoVerifier {
    const val SIGNATURE_ALGORITHM = "SHA256withECDSA"
    const val DEFAULT_CHALLENGE_TTL_MS = 60_000L
    const val CHALLENGE_NONCE_BYTES = 32

    private val secureRandom = SecureRandom()

    fun generateChallenge(
        ttlMs: Long = DEFAULT_CHALLENGE_TTL_MS,
        nowMs: Long = System.currentTimeMillis()
    ): BiometricChallenge {
        val nonce = ByteArray(CHALLENGE_NONCE_BYTES)
        secureRandom.nextBytes(nonce)
        return BiometricChallenge(
            nonce = nonce,
            issuedAtMs = nowMs,
            expiresAtMs = nowMs + ttlMs.coerceAtLeast(1_000L)
        )
    }

    fun verifySignedChallenge(
        publicKey: PublicKey,
        challenge: BiometricChallenge,
        signatureBytes: ByteArray,
        nowMs: Long = System.currentTimeMillis()
    ): Result<Unit> {
        if (nowMs > challenge.expiresAtMs) {
            return Result.failure(IllegalStateException("Sesi verifikasi sidik jari kedaluwarsa"))
        }
        if (!challenge.tryConsume(nowMs)) {
            return Result.failure(IllegalStateException("Nonce verifikasi sudah digunakan (replay ditolak)"))
        }
        if (signatureBytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("Tanda tangan kriptografi kosong"))
        }
        return runCatching {
            val verifier = Signature.getInstance(SIGNATURE_ALGORITHM)
            verifier.initVerify(publicKey)
            verifier.update(challenge.nonce)
            check(verifier.verify(signatureBytes)) {
                "Tanda tangan kriptografi sidik jari tidak valid"
            }
        }
    }

    fun mapBiometricManagerResult(code: Int): BiometricStatus {
        return when (code) {
            BiometricManager.BIOMETRIC_SUCCESS -> BiometricStatus.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricStatus.NONE_ENROLLED
            BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> BiometricStatus.NO_HARDWARE
            BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> BiometricStatus.HW_UNAVAILABLE
            BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> BiometricStatus.SECURITY_UPDATE_REQUIRED
            else -> BiometricStatus.UNAVAILABLE
        }
    }
}

/**
 * Hardware-backed Biometric authentication manager using AndroidX BiometricPrompt + AndroidKeyStore
 * ECDSA P-256 (SHA256withECDSA) with userAuthenticationRequired(true) and anti-replay challenge signing.
 * Raw biometric templates never leave hardware TEE/StrongBox.
 */
@Singleton
class BiometricAuthManager @Inject constructor() {

    companion object {
        private const val TAG = "BiometricAuthManager"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "instaflow_biometric_ec_v1"
        private const val EC_CURVE = "secp256r1"
    }

    private val activePromptInFlight = AtomicBoolean(false)

    fun checkCapability(context: Context): BiometricCapability {
        val manager = BiometricManager.from(context)
        val strongCode = manager.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        val strongStatus = BiometricCryptoVerifier.mapBiometricManagerResult(strongCode)

        val deviceCredentialAvailable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            manager.canAuthenticate(BiometricManager.Authenticators.DEVICE_CREDENTIAL) ==
                BiometricManager.BIOMETRIC_SUCCESS
        } else {
            val kg = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            kg?.isDeviceSecure == true
        }

        return BiometricCapability(
            strongStatus = strongStatus,
            deviceCredentialAvailable = deviceCredentialAvailable
        )
    }

    fun isBiometricAvailable(context: Context): Boolean = checkCapability(context).canAuthenticateAny

    fun isStrongBiometricReady(context: Context): Boolean = checkCapability(context).canUseBiometric

    fun statusMessage(capability: BiometricCapability): String {
        return when (capability.strongStatus) {
            BiometricStatus.READY -> "Verifikasi sidik jari perangkat keras aktif"
            BiometricStatus.NONE_ENROLLED -> if (capability.deviceCredentialAvailable) {
                "Belum ada sidik jari terdaftar di perangkat"
            } else {
                "Aktifkan kunci layar atau sidik jari di Pengaturan Android"
            }
            BiometricStatus.NO_HARDWARE -> "Sensor sidik jari tidak tersedia di perangkat ini"
            BiometricStatus.HW_UNAVAILABLE -> "Sensor sidik jari sedang tidak tersedia"
            BiometricStatus.SECURITY_UPDATE_REQUIRED -> "Pembaruan keamanan sistem diperlukan untuk biometrik"
            BiometricStatus.UNAVAILABLE -> "Autentikasi biometrik tidak tersedia"
        }
    }

    /**
     * Authenticates app access using BIOMETRIC_STRONG + CryptoObject(SHA256withECDSA) when ready,
     * with controlled fallback to device credential (PIN/Pattern/Password) if hardware fingerprint is unavailable.
     */
    fun authenticate(
        activity: FragmentActivity,
        title: String = "Verifikasi Sidik Jari",
        subtitle: String = "Gunakan sidik jari Anda untuk membuka InstaFlow",
        allowDeviceCredentialFallback: Boolean = true,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val capability = checkCapability(activity)
        when {
            capability.canUseBiometric -> {
                authenticateStrongCryptographic(
                    activity = activity,
                    title = title,
                    subtitle = subtitle,
                    negativeButtonText = if (allowDeviceCredentialFallback && capability.deviceCredentialAvailable) {
                        "Gunakan PIN"
                    } else {
                        "Batal"
                    },
                    onNegativeFallback = if (allowDeviceCredentialFallback && capability.deviceCredentialAvailable) {
                        {
                            authenticateWithDeviceCredential(
                                activity = activity,
                                title = title,
                                subtitle = "Verifikasi menggunakan PIN, pola, atau sandi perangkat",
                                onSuccess = onSuccess,
                                onError = onError
                            )
                        }
                    } else {
                        null
                    },
                    onSuccess = onSuccess,
                    onError = onError
                )
            }
            allowDeviceCredentialFallback && capability.deviceCredentialAvailable -> {
                authenticateWithDeviceCredential(
                    activity = activity,
                    title = title,
                    subtitle = "Verifikasi menggunakan PIN, pola, atau sandi perangkat",
                    onSuccess = onSuccess,
                    onError = onError
                )
            }
            else -> onError(statusMessage(capability))
        }
    }

    /**
     * Enforces direct fingerprint verification BEFORE enabling or disabling Biometric App Lock in Settings.
     */
    fun authenticateForSettingsToggle(
        activity: FragmentActivity,
        enabling: Boolean,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val capability = checkCapability(activity)
        val title = if (enabling) "Aktifkan Kunci Sidik Jari" else "Nonaktifkan Kunci Sidik Jari"
        val subtitle = if (enabling) {
            "Tempelkan sidik jari Anda untuk mengaktifkan keamanan"
        } else {
            "Konfirmasi sidik jari Anda untuk menonaktifkan keamanan"
        }

        if (capability.canUseBiometric) {
            authenticateStrongCryptographic(
                activity = activity,
                title = title,
                subtitle = subtitle,
                negativeButtonText = "Batal",
                onNegativeFallback = null,
                onSuccess = onSuccess,
                onError = onError
            )
        } else if (!enabling && capability.deviceCredentialAvailable) {
            // Allow turning OFF if user removed enrolled fingerprints at OS level so Settings never traps them
            authenticateWithDeviceCredential(
                activity = activity,
                title = title,
                subtitle = "Sensor sidik jari tidak siap; konfirmasi dengan kunci layar perangkat",
                onSuccess = onSuccess,
                onError = onError
            )
        } else {
            onError(statusMessage(capability))
        }
    }

    fun authenticateWithDeviceCredential(
        activity: FragmentActivity,
        title: String = "Verifikasi Kunci Perangkat",
        subtitle: String = "Masukkan PIN, pola, atau sandi perangkat Anda",
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val capability = checkCapability(activity)
        if (!capability.deviceCredentialAvailable) {
            onError("PIN atau kunci layar perangkat belum dikonfigurasi")
            return
        }
        if (!activePromptInFlight.compareAndSet(false, true)) {
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    activePromptInFlight.set(false)
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    activePromptInFlight.set(false)
                    onError(mapPromptError(errorCode, errString))
                }

                override fun onAuthenticationFailed() {
                    onError("Verifikasi perangkat tidak cocok")
                }
            }
        )

        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(authenticators)
            .build()

        runCatching { prompt.authenticate(info) }
            .onFailure {
                activePromptInFlight.set(false)
                InstaFlowLog.e(TAG, "Device credential prompt failed", it)
                onError(it.localizedMessage ?: "Gagal membuka verifikasi perangkat")
            }
    }

    /**
     * Exports the current device public key (X.509 SPKI Base64) for optional Golang backend registration.
     */
    fun getPublicKeySpkiBase64(): String? {
        return runCatching {
            ensureSigningKeyPair()
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val cert = keyStore.getCertificate(KEY_ALIAS) ?: return null
            Base64.encodeToString(cert.publicKey.encoded, Base64.NO_WRAP)
        }.onFailure {
            InstaFlowLog.w(TAG, "Failed exporting SPKI public key: ${it.message}")
        }.getOrNull()
    }

    private fun authenticateStrongCryptographic(
        activity: FragmentActivity,
        title: String,
        subtitle: String,
        negativeButtonText: String,
        onNegativeFallback: (() -> Unit)?,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        if (!activePromptInFlight.compareAndSet(false, true)) {
            return
        }

        val challenge = BiometricCryptoVerifier.generateChallenge()
        val initResult = initSigningSignatureWithRecovery()
        val signature = initResult.getOrNull()
        val publicKey = getKeystorePublicKey()

        if (signature == null || publicKey == null) {
            activePromptInFlight.set(false)
            val err = initResult.exceptionOrNull()
            InstaFlowLog.e(TAG, "Hardware KeyStore signature initialization failed", err)
            if (onNegativeFallback != null) {
                onNegativeFallback()
            } else {
                onError("Kunci kriptografi sidik jari tidak tersedia di perangkat")
            }
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                activePromptInFlight.set(false)
                val unlockedSignature = result.cryptoObject?.signature
                if (unlockedSignature == null) {
                    InstaFlowLog.e(TAG, "Authentication succeeded without unlocked CryptoObject signature")
                    onError("Verifikasi kriptografi biometrik gagal")
                    return
                }

                val signedOutcome = runCatching {
                    unlockedSignature.update(challenge.nonce)
                    unlockedSignature.sign()
                }
                val signedBytes = signedOutcome.getOrNull()
                if (signedBytes == null) {
                    InstaFlowLog.e(TAG, "Failed signing challenge after biometric unlock", signedOutcome.exceptionOrNull())
                    onError("Gagal menandatangani challenge sidik jari")
                    return
                }

                val verified = BiometricCryptoVerifier.verifySignedChallenge(
                    publicKey = publicKey,
                    challenge = challenge,
                    signatureBytes = signedBytes
                )
                if (verified.isSuccess) {
                    onSuccess()
                } else {
                    InstaFlowLog.e(TAG, "Cryptographic verification failed", verified.exceptionOrNull())
                    onError(verified.exceptionOrNull()?.message ?: "Verifikasi tanda tangan sidik jari gagal")
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                activePromptInFlight.set(false)
                if (errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON && onNegativeFallback != null) {
                    onNegativeFallback()
                    return
                }
                if ((errorCode == BiometricPrompt.ERROR_LOCKOUT ||
                        errorCode == BiometricPrompt.ERROR_LOCKOUT_PERMANENT) &&
                    onNegativeFallback != null
                ) {
                    onError(mapPromptError(errorCode, errString))
                    return
                }
                onError(mapPromptError(errorCode, errString))
            }

            override fun onAuthenticationFailed() {
                // System keeps prompt open for next attempt; keep in-flight flag true until final result/error.
                onError("Sidik jari tidak cocok, silakan coba lagi")
            }
        }

        val prompt = BiometricPrompt(activity, executor, callback)
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
            .setNegativeButtonText(negativeButtonText)
            .setConfirmationRequired(false)
            .build()

        runCatching {
            prompt.authenticate(info, BiometricPrompt.CryptoObject(signature))
        }.onFailure {
            activePromptInFlight.set(false)
            InstaFlowLog.e(TAG, "BiometricPrompt.authenticate threw exception", it)
            onError(it.localizedMessage ?: "Gagal memulai dialog sidik jari")
        }
    }

    private fun initSigningSignatureWithRecovery(): Result<Signature> {
        return runCatching {
            ensureSigningKeyPair()
            createInitializedSignature()
        }.recoverCatching { firstError ->
            if (firstError is KeyPermanentlyInvalidatedException || firstError is InvalidKeyException) {
                InstaFlowLog.w(TAG, "Biometric key invalidated (new enrollment or reset); regenerating KeyStore EC key")
                recreateSigningKeyPair()
                createInitializedSignature()
            } else {
                throw firstError
            }
        }
    }

    private fun createInitializedSignature(): Signature {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val privateKey = keyStore.getKey(KEY_ALIAS, null) as? PrivateKey
            ?: throw IllegalStateException("AndroidKeyStore private key missing for $KEY_ALIAS")
        return Signature.getInstance(BiometricCryptoVerifier.SIGNATURE_ALGORITHM).apply {
            initSign(privateKey)
        }
    }

    private fun getKeystorePublicKey(): PublicKey? {
        return runCatching {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            keyStore.getCertificate(KEY_ALIAS)?.publicKey
        }.getOrNull()
    }

    private fun ensureSigningKeyPair() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            generateSigningKeyPair()
        }
    }

    private fun recreateSigningKeyPair() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
        generateSigningKeyPair()
    }

    private fun generateSigningKeyPair() {
        val generator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE
        )
        val builder = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
        )
            .setAlgorithmParameterSpec(ECGenParameterSpec(EC_CURVE))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
        } else {
            @Suppress("DEPRECATION")
            builder.setUserAuthenticationValidityDurationSeconds(-1)
        }

        generator.initialize(builder.build())
        generator.generateKeyPair()
    }

    private fun mapPromptError(errorCode: Int, errString: CharSequence): String {
        return when (errorCode) {
            BiometricPrompt.ERROR_USER_CANCELED,
            BiometricPrompt.ERROR_CANCELED,
            BiometricPrompt.ERROR_NEGATIVE_BUTTON -> "Verifikasi sidik jari dibatalkan"
            BiometricPrompt.ERROR_LOCKOUT -> "Terlalu banyak percobaan gagal. Tunggu 30 detik atau gunakan PIN perangkat"
            BiometricPrompt.ERROR_LOCKOUT_PERMANENT -> "Sensor sidik jari terkunci sementara. Gunakan PIN atau pola perangkat"
            BiometricPrompt.ERROR_NO_BIOMETRICS -> "Belum ada sidik jari terdaftar di perangkat ini"
            BiometricPrompt.ERROR_HW_NOT_PRESENT,
            BiometricPrompt.ERROR_HW_UNAVAILABLE -> "Sensor sidik jari tidak tersedia saat ini"
            BiometricPrompt.ERROR_TIMEOUT -> "Waktu verifikasi sidik jari habis, ketuk ikon untuk mencoba lagi"
            else -> errString.toString().ifBlank { "Verifikasi biometrik gagal" }
        }
    }
}
