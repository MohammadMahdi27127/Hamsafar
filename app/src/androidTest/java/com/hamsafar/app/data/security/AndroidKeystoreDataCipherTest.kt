package com.hamsafar.app.data.security

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AndroidKeystoreDataCipherTest {
    @Test
    fun encryptsAndDecryptsUsingAssociatedData() {
        val cipher = AndroidKeystoreDataCipher("hamsafar.test.${System.currentTimeMillis()}")
        val original = "این متن محرمانه است"
        val encrypted = cipher.encrypt(original, "test:record:1")

        assertNotEquals(original, encrypted.ciphertext)
        assertEquals(original, cipher.decrypt(encrypted, "test:record:1"))
    }

    @Test
    fun associatedDataPreventsCiphertextBeingMovedBetweenRecords() {
        val cipher = AndroidKeystoreDataCipher("hamsafar.test.aad.${System.currentTimeMillis()}")
        val encrypted = cipher.encrypt("private message", "record-A")
        var rejected = false

        try {
            cipher.decrypt(encrypted, "record-B")
        } catch (_: Exception) {
            rejected = true
        }

        assertEquals(true, rejected)
    }
}
