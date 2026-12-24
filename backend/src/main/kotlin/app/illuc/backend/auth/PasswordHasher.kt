package app.illuc.backend.auth

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

class PasswordHasher(
    private val iterations: Int = DEFAULT_ITERATIONS,
) {
    private val secureRandom = SecureRandom()
    private val dummyHash: String by lazy { hash("illuc-dummy-timing-password") }

    fun hash(password: String): String {
        val salt = ByteArray(SALT_BYTES)
        secureRandom.nextBytes(salt)
        val derived = deriveKey(password, salt, iterations)
        val encoder = Base64.getUrlEncoder().withoutPadding()
        return "$ALGORITHM_PREFIX\$$iterations\$${encoder.encodeToString(salt)}\$${encoder.encodeToString(derived)}"
    }

    fun verify(password: String, storedHash: String): Boolean {
        val parts = storedHash.split('$')
        if (parts.size != 4 || parts[0] != ALGORITHM_PREFIX) {
            return false
        }
        val storedIterations = parts[1].toIntOrNull() ?: return false
        if (storedIterations < MIN_VERIFY_ITERATIONS || storedIterations > MAX_VERIFY_ITERATIONS) {
            return false
        }
        val decoder = Base64.getUrlDecoder()
        val salt = runCatching { decoder.decode(parts[2]) }.getOrNull() ?: return false
        val expected = runCatching { decoder.decode(parts[3]) }.getOrNull() ?: return false
        if (salt.isEmpty() || expected.isEmpty()) {
            return false
        }
        val actual = deriveKey(password, salt, storedIterations, expected.size * 8)
        return MessageDigest.isEqual(expected, actual)
    }

    /**
     * Performs a full key derivation against a dummy hash so unknown-username
     * login attempts take comparable time to wrong-password attempts.
     */
    fun verifyDummy(password: String) {
        verify(password, dummyHash)
    }

    private fun deriveKey(
        password: String,
        salt: ByteArray,
        iterations: Int,
        keyLengthBits: Int = KEY_BYTES * 8,
    ): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, keyLengthBits)
        return try {
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    companion object {
        const val DEFAULT_ITERATIONS = 310_000
        private const val MIN_VERIFY_ITERATIONS = 1_000
        private const val MAX_VERIFY_ITERATIONS = 5_000_000
        private const val SALT_BYTES = 16
        private const val KEY_BYTES = 32
        private const val ALGORITHM_PREFIX = "pbkdf2_sha256"
    }
}
