package com.theprotector.mt5.security

import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Offline salted PBKDF2-HMAC-SHA256 hashing and verification for App Lock PIN & Pattern.
 * Plaintext PINs and patterns are never persisted.
 */
object AppLockCrypto {
    private const val ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val ITERATIONS = 12_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    const val MIN_PIN_LENGTH = 4
    const val MAX_PIN_LENGTH = 6
    const val MIN_PATTERN_DOTS = 4
    const val MAX_FAILED_ATTEMPTS = 5
    const val LOCKOUT_DURATION_MS = 30_000L

    private val secureRandom = SecureRandom()

    fun isValidPin(pin: String): Boolean {
        return pin.length in MIN_PIN_LENGTH..MAX_PIN_LENGTH && pin.all { it in '0'..'9' }
    }

    fun isValidPattern(dots: List<Int>): Boolean {
        return dots.size >= MIN_PATTERN_DOTS &&
            dots.distinct().size == dots.size &&
            dots.all { it in 0..8 }
    }

    fun patternToKey(dots: List<Int>): String = dots.joinToString("-")

    fun hashSecret(raw: String): String {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val derived = pbkdf2(raw.toCharArray(), salt)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hashB64 = Base64.encodeToString(derived, Base64.NO_WRAP)
        return "$saltB64:$hashB64"
    }

    fun verifySecret(raw: String, stored: String): Boolean {
        if (raw.isEmpty() || stored.isBlank()) return false
        val parts = stored.split(":")
        if (parts.size != 2) return false
        return try {
            val salt = Base64.decode(parts[0], Base64.NO_WRAP)
            val expected = Base64.decode(parts[1], Base64.NO_WRAP)
            val actual = pbkdf2(raw.toCharArray(), salt)
            MessageDigest.isEqual(expected, actual)
        } catch (_: Exception) {
            false
        }
    }

    private fun pbkdf2(chars: CharArray, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(chars, salt, ITERATIONS, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
