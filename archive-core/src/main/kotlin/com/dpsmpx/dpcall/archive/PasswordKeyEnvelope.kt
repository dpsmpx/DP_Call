// SPDX-License-Identifier: GPL-3.0-only
package com.dpsmpx.dpcall.archive

import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/** Version 1: 16-byte salt, 12-byte nonce, 32-byte AES data key + 16-byte tag.
 * A password protects the data key only; audio/metadata encryption uses that data key.
 * Fixed KDF parameters avoid attacker-controlled cost; caller should rate-limit attempts. */
object PasswordKeyEnvelope {
    private const val SALT = 16
    private const val NONCE = 12
    private const val KEY = 32
    private const val TAG = 16
    private const val ITERATIONS = 600_000
    private val random = SecureRandom()
    private val aad = "DPCall:archive-password-key:v1".toByteArray(Charsets.UTF_8)
    const val ENVELOPE_SIZE = 1 + SALT + NONCE + KEY + TAG

    fun wrap(password: CharArray, dataKey: ByteArray): ByteArray {
        require(password.size in 8..256 && dataKey.size == KEY)
        val salt = ByteArray(SALT).also(random::nextBytes)
        val nonce = ByteArray(NONCE).also(random::nextBytes)
        return byteArrayOf(1) + salt + nonce + crypt(Cipher.ENCRYPT_MODE, password, salt, nonce, dataKey)
    }

    fun unwrap(password: CharArray, envelope: ByteArray): ByteArray {
        require(password.size in 8..256 && envelope.size == ENVELOPE_SIZE && envelope[0] == 1.toByte())
        val salt = envelope.copyOfRange(1, 1 + SALT)
        val nonce = envelope.copyOfRange(1 + SALT, 1 + SALT + NONCE)
        return crypt(Cipher.DECRYPT_MODE, password, salt, nonce, envelope.copyOfRange(1 + SALT + NONCE, envelope.size))
    }

    private fun crypt(mode: Int, password: CharArray, salt: ByteArray, nonce: ByteArray, data: ByteArray): ByteArray {
        val spec = PBEKeySpec(password, salt, ITERATIONS, 256)
        val raw = try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
            finally { spec.clearPassword() }
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(mode, SecretKeySpec(raw, "AES"), GCMParameterSpec(128, nonce))
            cipher.updateAAD(aad)
            return cipher.doFinal(data)
        } finally { raw.fill(0) }
    }
}
