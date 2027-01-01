package app.hamsafar.android.feature.voice

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * App-private AES-GCM storage for a local speaker profile. The value is never
 * exposed to a transport and raw enrollment samples are not retained here.
 */
class KeystoreVoiceProfileStore(
    context: Context,
    private val alias: String = "hamsafar_voice_profile_key",
    private val ownerKeyProvider: () -> String? = { null },
) : VoiceProfileStore {
    private val prefs = context.applicationContext.getSharedPreferences(
        "hamsafar_voice_profile", Context.MODE_PRIVATE,
    )

    override suspend fun loadEncryptedProfile(): ByteArray? = withContext(Dispatchers.IO) {
        synchronized(PROFILE_LOCK) {
            val encoded = prefs.getString(profileKey(), null) ?: return@synchronized null
            decrypt(encoded)
        }
    }

    override suspend fun saveEncryptedProfile(profile: ByteArray) = withContext(Dispatchers.IO) {
        require(profile.isNotEmpty()) { "voice profile must not be empty" }
        synchronized(PROFILE_LOCK) {
            check(prefs.edit().putString(profileKey(), encrypt(profile)).commit())
        }
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        synchronized(PROFILE_LOCK) {
            check(prefs.edit().remove(profileKey()).commit())
        }
    }

    private fun profileKey(): String {
        val owner = ownerKeyProvider()?.trim().takeUnless { it.isNullOrBlank() } ?: "preauth"
        val digest = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray(Charsets.UTF_8))
        return KEY_PROFILE + "_" + digest.joinToString("") { "%02x".format(it) }
    }

    private fun encrypt(value: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val encrypted = cipher.doFinal(value)
        return Base64.encodeToString(byteArrayOf(iv.size.toByte()) + iv + encrypted, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): ByteArray {
        val blob = Base64.decode(encoded, Base64.NO_WRAP)
        require(blob.size > 13) { "corrupt voice profile" }
        val ivLength = blob[0].toInt() and 0xff
        require(ivLength in 12..16 && blob.size > ivLength + 1) { "corrupt voice profile" }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(
            Cipher.DECRYPT_MODE,
            keyForRead(),
            GCMParameterSpec(TAG_BITS, blob.copyOfRange(1, ivLength + 1)),
        )
        return cipher.doFinal(blob.copyOfRange(ivLength + 1, blob.size))
    }

    private fun key(): SecretKey {
        val existing = keyForRead()
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setUserAuthenticationRequired(false)
                .build(),
        )
        return generator.generateKey()
    }

    private fun keyForRead(): SecretKey? {
        val store = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        return (store.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
    }

    private companion object {
        val PROFILE_LOCK = Any()
        const val KEY_PROFILE = "encrypted_profile"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val TAG_BITS = 128
    }
}
