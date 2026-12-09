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
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Provides:
 * - ECDH (secp256r1) keypair generation & shared-secret derivation
 * - AES-256-GCM end-to-end encryption/decryption for partner push payloads
 * - High-entropy channel ID generation for serverless internet relays (e.g. ntfy.sh)
 */
object EncryptedAlertCrypto {
    private const val GCM_IV_LENGTH = 12
    private const val GCM_TAG_BITS = 128
    private const val SALT_LENGTH = 16
    private const val PBKDF2_ITERATIONS = 10_000
    private val secureRandom = SecureRandom()

    data class EcKeyPairBase64(val publicKeyBase64: String, val privateKeyBase64: String)

    fun generateEcKeyPair(): EcKeyPairBase64 {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"), secureRandom)
        val pair = kpg.generateKeyPair()
        val enc = Base64.getEncoder()
        return EcKeyPairBase64(
            publicKeyBase64 = enc.encodeToString(pair.public.encoded),
            privateKeyBase64 = enc.encodeToString(pair.private.encoded),
        )
    }

    /** Derives a 256-bit AES key (Base64) from our private key and the partner's public key. */
    fun deriveSharedAesKeyBase64(privateKeyBase64: String, peerPublicKeyBase64: String): String {
        val dec = Base64.getDecoder()
        val kf = KeyFactory.getInstance("EC")
        val privKey = kf.generatePrivate(PKCS8EncodedKeySpec(dec.decode(privateKeyBase64.trim())))
        val pubKey = kf.generatePublic(X509EncodedKeySpec(dec.decode(peerPublicKeyBase64.trim())))

        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privKey)
        agreement.doPhase(pubKey, true)
        val rawSecret = agreement.generateSecret()
        val aesKey = MessageDigest.getInstance("SHA-256").digest(rawSecret)
        return Base64.getEncoder().encodeToString(aesKey)
    }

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

    /** Encrypts [plainBytes] with [password] using PBKDF2WithHmacSHA256 + AES-256-GCM. */
    fun encryptBytesWithPassword(plainBytes: ByteArray, password: String): ByteArray {
        val salt = ByteArray(SALT_LENGTH).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(GCM_IV_LENGTH).also { secureRandom.nextBytes(it) }
        val key = derivePasswordKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plainBytes)
        return ByteBuffer.allocate(salt.size + iv.size + ciphertext.size)
            .put(salt)
            .put(iv)
            .put(ciphertext)
            .array()
    }

    fun decryptBytesWithPassword(encryptedBytes: ByteArray, password: String): ByteArray {
        require(encryptedBytes.size > SALT_LENGTH + GCM_IV_LENGTH) { "Invalid backup payload" }
        val salt = encryptedBytes.copyOfRange(0, SALT_LENGTH)
        val iv = encryptedBytes.copyOfRange(SALT_LENGTH, SALT_LENGTH + GCM_IV_LENGTH)
        val ciphertext = encryptedBytes.copyOfRange(SALT_LENGTH + GCM_IV_LENGTH, encryptedBytes.size)
        val key = derivePasswordKey(password, salt)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun derivePasswordKey(password: String, salt: ByteArray): SecretKeySpec {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        return SecretKeySpec(factory.generateSecret(spec).encoded, "AES")
    }
}
