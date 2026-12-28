package app.hamsafar.android.core.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.AEADBadTagException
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
 * ciphertext) is written to app-private SharedPreferences using synchronous
 * [SharedPreferences.Editor.commit] so persistence is durable before callers
 * publish authenticated state or survive process death.
 *
 * - Missing key in preferences returns `null` (no credentials stored).
 * - Present-but-undecryptable blobs or Keystore failures throw
 *   [SecureStorageException] with a safe [SecureStorageErrorReason] instead
 *   of silently returning `null` or falling back to plaintext.
 * - Existing valid encrypted data and Keystore aliases are NEVER wiped or
 *   regenerated automatically on read errors.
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

    override suspend fun storeTokenPair(accessToken: String, refreshToken: String) {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val key = getOrCreateKey()
                val encryptedAccess = encryptValue(key, accessToken)
                val encryptedRefresh = encryptValue(key, refreshToken)
                val committed = preferences.edit()
                    .putString(KEY_ACCESS_TOKEN, encryptedAccess)
                    .putString(KEY_REFRESH_TOKEN, encryptedRefresh)
                    .commit()
                if (!committed) {
                    Log.w(TAG, "token_pair_write_failed reason=commit_false")
                    throw SecureStorageException(
                        SecureStorageErrorReason.WRITE_FAILED,
                        "Failed to commit encrypted token pair.",
                    )
                }
            }
        }
    }

    override suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            synchronized(lock) {
                val committed = preferences.edit().clear().commit()
                if (!committed) {
                    Log.w(TAG, "token_clear_failed reason=commit_false")
                    throw SecureStorageException(
                        SecureStorageErrorReason.CLEAR_FAILED,
                        "Failed to clear encrypted token storage.",
                    )
                }
            }
        }
    }

    private fun save(key: String, value: String) {
        synchronized(lock) {
            val secretKey = getOrCreateKey()
            val encoded = encryptValue(secretKey, value)
            val committed = preferences.edit().putString(key, encoded).commit()
            if (!committed) {
                Log.w(TAG, "token_write_failed key=$key reason=commit_false")
                throw SecureStorageException(
                    SecureStorageErrorReason.WRITE_FAILED,
                    "Failed to commit encrypted token.",
                )
            }
        }
    }

    private fun encryptValue(secretKey: SecretKey, value: String): String {
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, secretKey)
            val iv = cipher.iv
            val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val blob = byteArrayOf(iv.size.toByte()) + iv + ciphertext
            Base64.encodeToString(blob, Base64.NO_WRAP)
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(TAG, "token_encrypt_failed reason=keystore_key_invalidated")
            throw SecureStorageException(
                SecureStorageErrorReason.KEYSTORE_KEY_INVALIDATED,
                "Keystore encryption key was permanently invalidated.",
                e,
            )
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "token_encrypt_failed reason=keystore_error type=${e.javaClass.simpleName}")
            throw SecureStorageException(
                SecureStorageErrorReason.KEYSTORE_ERROR,
                "Keystore encryption failed.",
                e,
            )
        }
    }

    private fun load(key: String): String? {
        val encoded = try {
            synchronized(lock) { preferences.getString(key, null) }
        } catch (e: ClassCastException) {
            Log.w(TAG, "token_read_failed key=$key reason=corrupt_data type=ClassCastException")
            throw SecureStorageException(
                SecureStorageErrorReason.CORRUPT_DATA,
                "Stored token entry has an invalid type.",
                e,
            )
        } catch (e: Exception) {
            Log.w(TAG, "token_read_failed key=$key reason=read_failed type=${e.javaClass.simpleName}")
            throw SecureStorageException(
                SecureStorageErrorReason.READ_FAILED,
                "Failed to read encrypted token entry.",
                e,
            )
        } ?: return null

        return try {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.isEmpty()) {
                Log.w(TAG, "token_read_failed key=$key reason=corrupt_data detail=empty_blob")
                throw SecureStorageException(
                    SecureStorageErrorReason.CORRUPT_DATA,
                    "Stored encrypted token blob is empty.",
                )
            }
            val ivLength = blob[0].toInt() and 0xFF
            if (ivLength <= 0 || blob.size <= 1 + ivLength) {
                Log.w(TAG, "token_read_failed key=$key reason=corrupt_data detail=invalid_iv_length")
                throw SecureStorageException(
                    SecureStorageErrorReason.CORRUPT_DATA,
                    "Stored encrypted token blob has an invalid IV length.",
                )
            }
            val iv = blob.copyOfRange(1, 1 + ivLength)
            val ciphertext = blob.copyOfRange(1 + ivLength, blob.size)
            val existingKey = getExistingKey() ?: run {
                Log.w(TAG, "token_read_failed key=$key reason=keystore_key_invalidated detail=missing_key")
                throw SecureStorageException(
                    SecureStorageErrorReason.KEYSTORE_KEY_INVALIDATED,
                    "Keystore key required to decrypt stored token is missing.",
                )
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, existingKey, GCMParameterSpec(TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: SecureStorageException) {
            throw e
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "token_read_failed key=$key reason=corrupt_data type=IllegalArgumentException")
            throw SecureStorageException(
                SecureStorageErrorReason.CORRUPT_DATA,
                "Stored encrypted token encoding is corrupt.",
                e,
            )
        } catch (e: KeyPermanentlyInvalidatedException) {
            Log.w(TAG, "token_read_failed key=$key reason=keystore_key_invalidated")
            throw SecureStorageException(
                SecureStorageErrorReason.KEYSTORE_KEY_INVALIDATED,
                "Keystore key was permanently invalidated.",
                e,
            )
        } catch (e: AEADBadTagException) {
            Log.w(TAG, "token_read_failed key=$key reason=decrypt_failed type=AEADBadTagException")
            throw SecureStorageException(
                SecureStorageErrorReason.DECRYPT_FAILED,
                "Encrypted token authentication tag check failed.",
                e,
            )
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "token_read_failed key=$key reason=keystore_error type=${e.javaClass.simpleName}")
            throw SecureStorageException(
                SecureStorageErrorReason.KEYSTORE_ERROR,
                "Keystore decryption failed.",
                e,
            )
        } catch (e: Exception) {
            Log.w(TAG, "token_read_failed key=$key reason=read_failed type=${e.javaClass.simpleName}")
            throw SecureStorageException(
                SecureStorageErrorReason.READ_FAILED,
                "Unexpected token decryption failure.",
                e,
            )
        }
    }

    @Synchronized
    private fun getExistingKey(): SecretKey? {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            keyStore.getKey(keyAlias, null) as? SecretKey
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "keystore_lookup_failed reason=keystore_error type=${e.javaClass.simpleName}")
            throw SecureStorageException(
                SecureStorageErrorReason.KEYSTORE_ERROR,
                "Unable to access Android Keystore.",
                e,
            )
        }
    }

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        getExistingKey()?.let { return it }
        return try {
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
            generator.generateKey()
        } catch (e: GeneralSecurityException) {
            Log.w(TAG, "keystore_create_failed reason=keystore_error type=${e.javaClass.simpleName}")
            throw SecureStorageException(
                SecureStorageErrorReason.KEYSTORE_ERROR,
                "Unable to create Android Keystore key.",
                e,
            )
        }
    }

    private companion object {
        const val TAG = "HamsafarSecureStore"
        const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
        const val KEY_ACCESS_TOKEN = "access_token"
        const val KEY_REFRESH_TOKEN = "refresh_token"
    }
}
