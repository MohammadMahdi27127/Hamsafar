package app.hamsafar.android.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Android Keystore-backed [SecureTokenStore].
 *
 * Access/refresh tokens are sealed with an AES-256-GCM key that never
 * leaves the Android Keystore; only the ciphertext (prefix IV length + IV +
 * ciphertext) is written to app-private SharedPreferences. Nothing is
 * logged and no token is ever written in plaintext. The provisional token
 * format/policy is owned by the backend (B-12 open); this store treats
 * tokens as opaque strings.
 */
class KeystoreSecureTokenStore(
    context: Context,
    preferencesName: String = "hamsafar_secure_tokens",
    private val keyAlias: String = "hamsafar_token_vault_key",
) : SecureTokenStore {

    private val preferences = context.applicationContext
        .getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
    private val lock = Any()

    override suspend fun loadAccessToken(): String? =
        withContext(Dispatchers.IO) { load(KEY_ACCESS_TOKEN) }

    override suspend fun storeAccessToken(token: String) {
        withContext(Dispatchers.IO) { save(KEY_ACCESS_TOKEN, token) }
    }

    override suspend fun loadRefreshToken(): String? =
        withContext(Dispatchers.IO) { load(KEY_REFRESH_TOKEN) }

    override suspend fun storeRefreshToken(token: String) {
        withContext(Dispatchers.IO) { save(KEY_REFRESH_TOKEN, token) }
    }

    override suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                preferences.edit().clear().apply()
            }
        }
    }

    private fun save(key: String, value: String) {
        synchronized(lock) {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val blob = byteArrayOf(iv.size.toByte()) + iv + ciphertext
            val encoded = Base64.encodeToString(blob, Base64.NO_WRAP)
            preferences.edit().putString(key, encoded).apply()
        }
    }

    private fun load(key: String): String? {
        val encoded = synchronized(lock) { preferences.getString(key, null) } ?: return null
        return try {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.isEmpty()) return null
            val ivLength = blob[0].toInt() and 0xFF
            if (ivLength <= 0 || blob.size <= 1 + ivLength) return null
            val iv = blob.copyOfRange(1, 1 + ivLength)
            val ciphertext = blob.copyOfRange(1 + ivLength, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (error: Exception) {
            null
        }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (keyStore.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        generator.init(
            KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private companion object {
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
    }
}
