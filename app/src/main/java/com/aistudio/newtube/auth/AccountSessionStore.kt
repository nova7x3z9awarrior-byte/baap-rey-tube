package com.aistudio.newtube.auth

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
data class AccountSession(
    val accountId: String,
    val channelName: String,
    val handle: String = "",
    val avatarUrl: String = "",
    val accessToken: String,
    val refreshToken: String,
    val expiresAtEpochMs: Long,
    val clientId: String = "",
    val clientSecret: String = "",
    val authEndpointFlavor: String = "YOUTUBE_TV",
    val updatedAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class PendingDeviceAuth(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val qrActivationUrl: String,
    val clientId: String,
    val clientSecret: String,
    val authFlavor: String,
    val expiresAtEpochMs: Long,
    val intervalSeconds: Int,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class PendingPkceAuth(
    val clientId: String,
    val codeVerifier: String,
    val state: String,
    val redirectUri: String,
    val createdAtEpochMs: Long = System.currentTimeMillis()
)

@Serializable
data class AccountStoreSnapshot(
    val accounts: List<AccountSession> = emptyList(),
    val activeAccountId: String? = null,
    val deviceId: String = "",
    val customClientId: String = "",
    val customClientSecret: String = "",
    val pendingDeviceAuth: PendingDeviceAuth? = null,
    val pendingPkceAuth: PendingPkceAuth? = null
)

/**
 * Stores YouTube OAuth account tokens, pending device-code/PKCE auth state, and device identity
 * encrypted via Android Keystore AES-256-GCM.
 */
class AccountSessionStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Synchronized
    fun loadSnapshot(): AccountStoreSnapshot {
        val raw = prefs.getString(KEY_PAYLOAD, null) ?: return AccountStoreSnapshot()
        return runCatching {
            val decrypted = decrypt(raw)
            json.decodeFromString<AccountStoreSnapshot>(decrypted)
        }.getOrElse {
            AccountStoreSnapshot()
        }
    }

    @Synchronized
    fun saveSnapshot(snapshot: AccountStoreSnapshot) {
        val encoded = json.encodeToString(snapshot)
        val encrypted = encrypt(encoded)
        prefs.edit().putString(KEY_PAYLOAD, encrypted).apply()
    }

    @Synchronized
    fun savePendingDeviceAuth(pending: PendingDeviceAuth?) {
        val current = loadSnapshot()
        saveSnapshot(current.copy(pendingDeviceAuth = pending))
    }

    @Synchronized
    fun loadPendingDeviceAuth(): PendingDeviceAuth? = loadSnapshot().pendingDeviceAuth

    @Synchronized
    fun savePendingPkceAuth(pending: PendingPkceAuth?) {
        val current = loadSnapshot()
        saveSnapshot(current.copy(pendingPkceAuth = pending))
    }

    @Synchronized
    fun loadPendingPkceAuth(): PendingPkceAuth? = loadSnapshot().pendingPkceAuth

    @Synchronized
    fun getOrCreateDeviceId(): String {
        val current = loadSnapshot()
        if (current.deviceId.isNotBlank()) return current.deviceId
        val generated = UUID.randomUUID().toString()
        saveSnapshot(current.copy(deviceId = generated))
        return generated
    }

    @Synchronized
    fun clearAll() {
        prefs.edit().remove(KEY_PAYLOAD).apply()
    }

    private fun isRobolectricEnvironment(): Boolean {
        return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plainText: String): String {
        return try {
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
            val ivB64 = Base64.encodeToString(iv, Base64.NO_WRAP)
            val dataB64 = Base64.encodeToString(cipherText, Base64.NO_WRAP)
            "$ENC_PREFIX$ivB64:$dataB64"
        } catch (t: Throwable) {
            if (!isRobolectricEnvironment()) {
                throw SecurityException("Android Keystore encryption unavailable on device", t)
            }
            "$PLAIN_FALLBACK_PREFIX${Base64.encodeToString(plainText.toByteArray(StandardCharsets.UTF_8), Base64.NO_WRAP)}"
        }
    }

    private fun decrypt(stored: String): String {
        if (stored.startsWith(ENC_PREFIX)) {
            val payload = stored.removePrefix(ENC_PREFIX)
            val sep = payload.indexOf(':')
            if (sep <= 0) error("Invalid encrypted payload")
            val iv = Base64.decode(payload.substring(0, sep), Base64.NO_WRAP)
            val cipherBytes = Base64.decode(payload.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
            return String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        }
        if (stored.startsWith(PLAIN_FALLBACK_PREFIX)) {
            if (!isRobolectricEnvironment()) {
                throw SecurityException("Plaintext session fallback is prohibited outside Robolectric")
            }
            val raw = stored.removePrefix(PLAIN_FALLBACK_PREFIX)
            return String(Base64.decode(raw, Base64.NO_WRAP), StandardCharsets.UTF_8)
        }
        error("Unsupported storage format")
    }

    companion object {
        private const val PREFS_NAME = "suii_tube_secure_accounts"
        private const val KEY_PAYLOAD = "encrypted_snapshot_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "suii_tube_account_aes_key"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val ENC_PREFIX = "enc_v1:"
        private const val PLAIN_FALLBACK_PREFIX = "tst_v1:"
    }
}
