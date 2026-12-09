/*
 * This file is part of Lux Alarm, authored by Daniel Salmun.
 *
 * Lux Alarm is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * Lux Alarm is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Lux Alarm.  If not, see <https://www.gnu.org/licenses/>.
 */
package com.dsalmun.luxalarm

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides AES-256-GCM end-to-end encryption for accountability partner push payloads
 * using a shared 256-bit pairing key, plus high-entropy channel ID generation for
 * serverless internet relays (e.g. ntfy.sh).
 */
object EncryptedAlertCrypto {
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private val secureRandom = SecureRandom()

    fun generatePairingKeyBase64(): String {
        val key = ByteArray(32)
        secureRandom.nextBytes(key)
        return Base64.getEncoder().encodeToString(key)
    }

    fun generateSecureTopicId(): String {
        val bytes = ByteArray(16)
        secureRandom.nextBytes(bytes)
        return "luxalarm-" + bytes.joinToString("") { "%02x".format(it) }
    }

    fun encryptPayload(plaintextJson: String, keyBase64: String): String {
        val keyBytes = Base64.getDecoder().decode(keyBase64.trim())
        require(keyBytes.size == 32) { "Pairing key must be 256-bit (32 bytes)" }
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        val ciphertext = cipher.doFinal(plaintextJson.toByteArray(Charsets.UTF_8))
        val combined = ByteBuffer.allocate(iv.size + ciphertext.size).put(iv).put(ciphertext).array()
        return Base64.getEncoder().encodeToString(combined)
    }

    fun decryptPayload(encodedBase64: String, keyBase64: String): String {
        val keyBytes = Base64.getDecoder().decode(keyBase64.trim())
        val combined = Base64.getDecoder().decode(encodedBase64.trim())
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH)
        val ciphertext = combined.copyOfRange(GCM_IV_LENGTH, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyBytes, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv),
        )
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }
}
