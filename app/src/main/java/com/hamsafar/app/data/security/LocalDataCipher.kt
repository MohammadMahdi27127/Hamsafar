package com.hamsafar.app.data.security

data class CipherPayload(
    val ciphertext: String,
    val iv: String
)

interface LocalDataCipher {
    fun encrypt(plainText: String, associatedData: String): CipherPayload
    fun decrypt(payload: CipherPayload, associatedData: String): String
}
